/* MCP sign-in flow adapted from T3 Code mobile `McpSignInSheet` and `mcpSignedInAtom` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.McpSignInSheetUi
import com.tajchert.trefoil.ui.McpSignInStep
import com.tajchert.trefoil.ui.McpSignInUi
import com.tajchert.trefoil.ui.mcpSignInKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The sheet open for [target] of [environmentId], from the conversation of [conversationThreadId]; [token] tells its replies from
 * those of an earlier opening, and [challenge] counts the authorization pages started in it.
 */
data class McpSignInSheet(
    val token: Long, val environmentId: String, val target: McpSignInTarget,
    val step: McpSignInStep = McpSignInStep.Open, val busy: Boolean = false, val error: String? = null,
    val conversationThreadId: String = target.threadId, val challenge: Int = 0,
)

/** An authorization page to open for the sheet [token] of [environmentId]. Its [url] carries a challenge: never printed. */
class McpSignInPage(val token: Long, val environmentId: String, val url: String) {
    override fun toString() = "McpSignInPage(token=$token)"
}

/** Remembered sign-ins by environment, then [mcpSignInKey] to `signedInAt` (memory only, like T3), and the open sheet. */
data class McpSignInControllerState(val signedIn: Map<String, Map<String, String>> = emptyMap(), val sheet: McpSignInSheet? = null)

/** T3 `mcpSignInStart.permissionAtom`: `providers:manage` on a live connection. */
internal fun canSignInToMcp(state: ClientState): Boolean =
    state.environment != null && state.connection == ConnectionStatus.Connected && state.canManageProviders

internal fun mcpSignInUi(state: McpSignInControllerState, client: ClientState, controller: McpSignInController): McpSignInUi {
    val environmentId = client.environment?.id
    val sheet = state.sheet?.takeIf { it.environmentId == environmentId }
    return McpSignInUi(
        canSignIn = canSignInToMcp(client),
        signedIn = environmentId?.let { state.signedIn[it] }.orEmpty(),
        sheet = sheet?.let { McpSignInSheetUi(it.token, it.target.server, it.step, it.busy, it.error, it.conversationThreadId, it.challenge) },
        onSignIn = controller::open, onOpenPage = controller::openPage, onFinish = controller::finish, onClose = controller::close,
    )
}

/**
 * Signs the agent's MCP servers in (`provider.mcpSignIn.start` / `.complete`). Each step is sent once through [track] (a counted
 * mutation) and never replayed; a reply arriving after the sheet closed is dropped. An unknown outcome sends the sheet back to
 * "Open sign-in page": starting again reports a sign-in that landed. The authorization page's address goes only to [pageOpens],
 * and neither it nor the pasted address is logged or kept in state.
 */
class McpSignInController(
    private val scope: CoroutineScope,
    private val client: TrefoilClient,
    private val track: suspend (suspend () -> Unit) -> Unit = { it() },
) {
    private val _state = MutableStateFlow(McpSignInControllerState())
    val state: StateFlow<McpSignInControllerState> = _state.asStateFlow()
    private val pages = Channel<McpSignInPage>(Channel.CONFLATED)
    /**
     * Authorization pages to open in the browser. The activity opens only [pageToOpen] of each (a page of a sheet closed or moved
     * to another machine meanwhile is dropped) and reports a page it could not open with [pageOpenFailed].
     */
    val pageOpens: Flow<McpSignInPage> = pages.receiveAsFlow()
    private var tokens = 0L
    /** The open sheet's current authorization page, reopened as is (a new start would orphan the pasted callback). Memory only. */
    @Volatile private var authorization: McpSignInPage? = null

    init {
        scope.launch {
            // Another machine closes the sheet; a reconnect of the same one keeps it (the browser trip often backgrounds the app).
            client.state.map { it.environment?.id }.distinctUntilChanged().collect { environmentId ->
                _state.update { s -> if (s.sheet != null && s.sheet.environmentId != environmentId) s.copy(sheet = null) else s }
            }
        }
    }

    fun open(target: McpSignInTarget, conversationThreadId: String = target.threadId) {
        val current = client.state.value
        val environmentId = current.environment?.id ?: return
        if (!canSignInToMcp(current)) return
        authorization = null
        _state.update { it.copy(sheet = McpSignInSheet(++tokens, environmentId, target, conversationThreadId = conversationThreadId)) }
    }

    fun close() { authorization = null; _state.update { it.copy(sheet = null) } }

    /**
     * "Open sign-in page": reopens the sheet's current authorization page, else starts the sign-in (a new challenge, which clears
     * a pasted address); an already signed-in server closes the sheet, otherwise its page opens.
     */
    fun openPage() {
        val sheet = _state.value.sheet ?: return
        val page = authorization?.takeIf { it.token == sheet.token }
        if (page != null && !sheet.busy) {
            _state.update { s -> s.sheet?.takeIf { it.token == page.token }?.let { s.copy(sheet = it.copy(step = McpSignInStep.Paste, error = null)) } ?: s }
            queuePage(page)
            return
        }
        step { current ->
            val start = client.startMcpSignIn(current.environmentId, current.target)
            val url = start.authorizationUrl
            if (url == null) { signedIn(current, start.signedInAt); StepResult(null) }
            else StepResult(McpSignInStep.Paste, McpSignInPage(current.token, current.environmentId, url))
        }
    }

    /** [page]'s address while its sheet is still open on the connected machine; null drops a page that arrived too late. */
    fun pageToOpen(page: McpSignInPage): String? = page.url.takeIf { pageCurrent(page) }

    private fun pageCurrent(page: McpSignInPage): Boolean {
        val sheet = _state.value.sheet ?: return false
        return sheet.token == page.token && sheet.environmentId == page.environmentId && client.state.value.environment?.id == page.environmentId
    }
    private fun queuePage(page: McpSignInPage) { if (pageCurrent(page)) pages.trySend(page) }

    /** "Finish sign-in" with the address the browser landed on. */
    fun finish(callbackUrl: String) {
        if (callbackUrl.isBlank()) return
        step { sheet -> signedIn(sheet, client.completeMcpSignIn(sheet.environmentId, sheet.target, callbackUrl)); StepResult(null) }
    }

    /** The browser could not show the page: the sheet stays on its first step. */
    fun pageOpenFailed() = _state.update { s ->
        s.sheet?.let { s.copy(sheet = it.copy(step = McpSignInStep.Open, error = "No browser could open the sign-in page.")) } ?: s
    }

    private fun signedIn(sheet: McpSignInSheet, signedInAt: String?) {
        val at = signedInAt ?: java.time.Instant.now().toString()
        _state.update { s ->
            val forEnvironment = s.signedIn[sheet.environmentId].orEmpty() + (mcpSignInKey(sheet.target) to at)
            s.copy(signedIn = s.signedIn + (sheet.environmentId to forEnvironment))
        }
    }

    /** The step after one call: null when the sign-in finished (the sheet closes); [page] is a newly started challenge. */
    private class StepResult(val next: McpSignInStep?, val page: McpSignInPage? = null)

    /**
     * Runs one step of the open sheet. A refusal or unknown outcome drops the current authorization page, so the next "Open sign-in
     * page" starts a new challenge; an unknown outcome also returns to the first step, where starting again reports a landed sign-in.
     */
    private fun step(block: suspend (McpSignInSheet) -> StepResult) {
        val before = _state.value
        val sheet = before.sheet ?: return
        if (sheet.busy || client.state.value.environment?.id != sheet.environmentId) return
        if (!_state.compareAndSet(before, before.copy(sheet = sheet.copy(busy = true, error = null)))) return
        scope.launch {
            var result = StepResult(sheet.step)
            val error = try { track { result = block(sheet) }; null }
            catch (e: CancellationException) { throw e }
            catch (_: UncertainOutcomeException) { result = StepResult(McpSignInStep.Open); "The sign-in outcome is uncertain. Open the sign-in page again to check." }
            catch (e: McpSignInRefused) { e.message ?: "The sign-in failed." }
            catch (e: Exception) { e.message ?: "The sign-in failed." }
            var current = false
            _state.update { s ->
                current = false
                val open = s.sheet?.takeIf { it.token == sheet.token } ?: return@update s
                current = true
                val step = result.next
                when {
                    error == null && step == null -> s.copy(sheet = null)
                    else -> s.copy(sheet = open.copy(busy = false, error = error, step = step ?: open.step,
                        challenge = if (result.page != null) open.challenge + 1 else open.challenge))
                }
            }
            if (!current) return@launch
            if (error != null) authorization = null
            result.page?.let { page -> authorization = page; queuePage(page) }
        }
    }
}
