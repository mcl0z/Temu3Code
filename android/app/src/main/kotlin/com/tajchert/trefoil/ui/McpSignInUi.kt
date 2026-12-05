/* MCP sign-in sheet adapted from T3 Code mobile `McpSignInSheet` and `ThreadWorkLog` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.McpSignInTarget
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import java.time.Instant

/** Where the open sheet is: [Open] asks for the sign-in page, [Paste] waits for the address the browser landed on. */
enum class McpSignInStep { Open, Paste }

/**
 * The open MCP sign-in sheet, opened from the conversation of [conversationThreadId]. [token] changes with every opening and
 * [challenge] with every new authorization page, so the field never carries a pasted address over to another challenge.
 */
@Immutable
data class McpSignInSheetUi(
    val token: Long, val server: String, val step: McpSignInStep, val busy: Boolean = false, val error: String? = null,
    val conversationThreadId: String = "", val challenge: Int = 0,
)

/**
 * MCP sign-in for the conversation's `system_notice` rows (T3 `mcpSignIn`). [canSignIn] is `providers:manage` on a live connection;
 * [signedIn] maps [mcpSignInKey] to the `signedInAt` remembered for this environment (memory only). [conversationThreadId] is set by
 * the conversation that hosts the rows ([forConversation]); a sheet opens there and is shown only there.
 */
@Immutable
data class McpSignInUi(
    val canSignIn: Boolean = false,
    val signedIn: Map<String, String> = emptyMap(),
    val sheet: McpSignInSheetUi? = null,
    val conversationThreadId: String? = null,
    val onSignIn: (target: McpSignInTarget, conversationThreadId: String) -> Unit = { _, _ -> },
    val onOpenPage: () -> Unit = {},
    val onFinish: (callbackUrl: String) -> Unit = {},
    val onClose: () -> Unit = {},
)

/**
 * The app-wide sign-in seen from one conversation: null (the read-only inspector, a draft) offers no sign-in and hosts no sheet;
 * otherwise only the sheet opened from [threadId] shows.
 */
fun McpSignInUi.forConversation(threadId: String?): McpSignInUi =
    if (threadId == null) copy(canSignIn = false, sheet = null, conversationThreadId = null)
    else copy(sheet = sheet?.takeIf { it.conversationThreadId == threadId }, conversationThreadId = threadId)

val LocalMcpSignIn = staticCompositionLocalOf { McpSignInUi() }

/** T3 keys a sign-in by thread and server (the provider thread may change between notices). */
fun mcpSignInKey(threadId: String, server: String): String = "$threadId\u0000$server"
fun mcpSignInKey(target: McpSignInTarget): String = mcpSignInKey(target.threadId, target.server)

/**
 * T3 `mcpSignedInAtom`: signed in when a sign-in was remembered at or after the notice's last update, so a newer notice asks
 * again. A notice without a readable time counts as covered by any remembered sign-in.
 */
fun mcpNoticeSignedIn(signedInAt: String?, noticeUpdatedAt: String?): Boolean {
    signedInAt ?: return false
    val notice = noticeUpdatedAt?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return true
    val signed = runCatching { Instant.parse(signedInAt) }.getOrNull() ?: return true
    return !notice.isAfter(signed)
}

fun McpSignInUi.isSignedIn(target: McpSignInTarget, noticeUpdatedAt: String?): Boolean = mcpNoticeSignedIn(signedIn[mcpSignInKey(target)], noticeUpdatedAt)

@Composable
internal fun McpSignInSheet(sheet: McpSignInSheetUi, ui: McpSignInUi) {
    TfAdaptiveSheet(onDismiss = ui.onClose, dialogMaxWidth = 480.dp) { McpSignInContent(sheet, ui) }
}

/** T3 `McpSignInSheet`: open the provider's page, approve in the browser, then paste the address it landed on. */
@Composable
internal fun McpSignInContent(sheet: McpSignInSheetUi, ui: McpSignInUi) {
    val c = Tf.colors
    // Never saved: the address carries an authorization code and must not outlive the sheet in saved state.
    var callback by remember(sheet.token, sheet.challenge) { mutableStateOf("") }
    val pasting = sheet.step == McpSignInStep.Paste
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp).testTag("mcp-sign-in"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Sign in to ${sheet.server}", "登录 ${sheet.server}"), style = MaterialTheme.typography.titleMedium)
        Text(tr("Approve access in your browser. It then opens a page that may not load: copy that page's address and paste it here.", "请在浏览器中批准访问。批准后会打开一个可能无法加载的页面：请复制该页面的网址并粘贴到此处。"),
            style = MaterialTheme.typography.bodySmall, color = c.muted)
        HandoffButton(if (sheet.busy && !pasting) tr("Opening…", "正在打开…") else tr("Open sign-in page", "打开登录页面"), ui.onOpenPage, enabled = ui.canSignIn && !sheet.busy, primary = !pasting)
        if (pasting) {
            OutlinedTextField(callback, { callback = it }, Modifier.fillMaxWidth().testTag("mcp-sign-in-callback"), enabled = !sheet.busy, singleLine = true,
                placeholder = { Text("http://127.0.0.1:…/callback?code=…", color = c.muted) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, autoCorrectEnabled = false))
        }
        sheet.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.red) }
        Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pasting) HandoffButton(if (sheet.busy) tr("Finishing…", "正在完成…") else tr("Finish sign-in", "完成登录"), { ui.onFinish(callback) },
                enabled = ui.canSignIn && !sheet.busy && callback.isNotBlank(), primary = true)
            HandoffButton(tr("Cancel", "取消"), ui.onClose, enabled = true, primary = false)
        }
    }
}
