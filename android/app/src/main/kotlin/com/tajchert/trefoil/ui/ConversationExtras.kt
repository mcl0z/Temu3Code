package com.tajchert.trefoil.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.style.TextOverflow
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.LinkRequestAnswer
import com.tajchert.trefoil.core.model.LiveCommandOutput
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.ProviderWorkspaceCommandSnapshot
import com.tajchert.trefoil.core.model.RuntimeMode
import com.tajchert.trefoil.core.model.SecretRequestAnswer
import com.tajchert.trefoil.core.model.ThreadDraft
import com.tajchert.trefoil.core.model.ThreadSummary
import kotlinx.coroutines.flow.Flow
import com.tajchert.trefoil.core.session.FilesystemBrowseResult
import com.tajchert.trefoil.core.session.ProjectEntryMatch
import com.tajchert.trefoil.core.session.RollbackTarget
import com.tajchert.trefoil.core.session.ThreadSearchHit
import com.tajchert.trefoil.core.session.buildRestoredDraftText
import com.tajchert.trefoil.core.session.searchLocalMessages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Extra conversation-scoped actions wired via CompositionLocal so new features plug in
 * cleanly without breaking existing composable signatures or tests.
 */
data class ConversationExtrasUi(
    val onSetRuntimeMode: ((RuntimeMode) -> Unit)? = null,
    val onSetInteractionMode: ((String) -> Unit)? = null,
    val onApproveProposedPlan: ((planId: String?, planMarkdown: String) -> Unit)? = null,
    val onAnswerSecretRequest: (suspend (threadId: String, turnItemId: String, answer: SecretRequestAnswer) -> Result<Unit>)? = null,
    val onAnswerLinkRequest: (suspend (threadId: String, turnItemId: String, answer: LinkRequestAnswer) -> Result<Unit>)? = null,
    val onAnswerFeedbackRequest: (suspend (threadId: String, turnItemId: String, send: Boolean, includeConversation: Boolean) -> Result<Unit>)? = null,
    val onRespondWithFeedback: ((requestId: String, decision: String, answers: Map<String, List<String>>, feedback: String?) -> Unit)? = null,
    val onDismissUserInput: ((requestId: String) -> Unit)? = null,
    val onRespondChildApproval: (suspend (childThreadId: String, requestId: String, decision: String, feedback: String?) -> Result<Unit>)? = null,
    val observeCommandOutput: ((threadId: String, itemId: String) -> Flow<LiveCommandOutput>)? = null,
    val onForceStopThread: (suspend (threadId: String, runId: String?) -> Result<String>)? = null,
    val onSetTodoBarTucked: ((Boolean) -> Unit)? = null,
    val resolveRollbackTarget: ((ConversationMessage) -> RollbackTarget?)? = null,
    val onRollbackCheckpoint: (suspend (RollbackTarget, Boolean) -> Result<Unit>)? = null,
    val onEditQueuedMessage: ((runId: String, newText: String) -> Unit)? = null,
    val onSearchProjectEntries: (suspend (cwd: String, query: String) -> List<ProjectEntryMatch>)? = null,
    val onSearchThreadMessages: (suspend (threadId: String, query: String) -> List<ThreadSearchHit>)? = null,
    val onBrowseFilesystem: (suspend (partialPath: String, cwd: String?) -> Result<FilesystemBrowseResult>)? = null,
    val onEnsureProjectForDirectory: (suspend (workspaceRoot: String, createIfMissing: Boolean) -> Result<Project>)? = null,
    val onRefreshProviderWorkspaceCommands: (suspend (instanceId: String, cwd: String, fresh: Boolean) -> Result<ProviderWorkspaceCommandSnapshot?>)? = null,
    val onForkThread: (suspend (runId: String?) -> Result<String>)? = null,
    val onUnarchiveThread: ((com.tajchert.trefoil.core.model.ThreadTarget) -> Unit)? = null,
)

internal val LocalConversationExtras = staticCompositionLocalOf { ConversationExtrasUi() }

/** Conversation-scoped fork trigger for completed assistant responses (`thread.fork` from `runId`). */
internal data class AssistantForkingUi(
    val busyRunId: String? = null,
    val onForkFromRun: ((String) -> Unit)? = null,
)

internal val LocalAssistantForking = compositionLocalOf { AssistantForkingUi() }

/**
 * Conversation-scoped callback that opens the rewind/rollback dialog for a user message
 * and restores its text into the composer when rollback succeeds.
 */
internal val LocalMessageRewind = compositionLocalOf<((ConversationMessage) -> Unit)?> { null }

/** Conversation-scoped plan approval trigger for `proposed_plan` items. */
internal data class ProposedPlanUi(
    val actionable: Boolean = false,
    val busy: Boolean = false,
    val onApprove: (planId: String?, planMarkdown: String) -> Unit = { _, _ -> },
    val onRevise: (() -> Unit)? = null,
)

internal val LocalProposedPlanUi = staticCompositionLocalOf { ProposedPlanUi() }

/**
 * Active in-thread search highlight state. `null` whenever in-thread search is closed or the
 * query is blank, keeping zero recomposition overhead during normal streaming turns.
 */
internal data class ThreadSearchHighlight(
    val activeMessageId: String?,
    val query: String,
)

internal val LocalActiveThreadSearchHighlight = compositionLocalOf<ThreadSearchHighlight?> { null }

/**
 * Compact state holder for in-thread search (`findOpen`, refocus pulse, active highlight)
 * so `Conversation()` stays flat for K2 DFA while sharing state with the timeline and header.
 */
@Stable
internal class ConversationFindUiState {
    var open by mutableStateOf(false)
    var focusSignal by mutableIntStateOf(0)
        private set
    var highlight by mutableStateOf<ThreadSearchHighlight?>(null)

    fun openAndFocus() {
        open = true
        focusSignal++
    }

    fun toggle() {
        if (open) {
            close()
        } else {
            openAndFocus()
        }
    }

    fun close() {
        open = false
        highlight = null
    }
}

private const val MAX_AUTO_REMOTE_HISTORY_PAGES = 5
private const val MAX_AUTO_LOCAL_WINDOW_EXPANDS = 12

/**
 * Isolated shell <-> conversation trigger listener so global shortcuts (`Cmd/Ctrl+F`) and the
 * `Cmd/Ctrl+K` Command Palette can open in-thread search or export Markdown without adding
 * branches or effects to `Conversation()`.
 */
@Composable
internal fun ConversationExternalTriggerEffect(
    enabled: Boolean,
    canFind: Boolean,
    canExportMarkdown: Boolean,
    onOpenFind: () -> Unit,
    onExportMarkdown: () -> Unit,
) {
    val triggers = LocalConversationCommandTriggers.current ?: return
    val latestEnabled by rememberUpdatedState(enabled)
    val latestCanFind by rememberUpdatedState(canFind)
    val latestCanExport by rememberUpdatedState(canExportMarkdown)
    val latestOnOpenFind by rememberUpdatedState(onOpenFind)
    val latestOnExport by rememberUpdatedState(onExportMarkdown)

    var lastFindSignal by remember(triggers) { mutableIntStateOf(triggers.openFindSignal) }
    var lastExportSignal by remember(triggers) { mutableIntStateOf(triggers.exportMarkdownSignal) }

    LaunchedEffect(triggers, triggers.openFindSignal) {
        val current = triggers.openFindSignal
        if (current > lastFindSignal) {
            lastFindSignal = current
            if (latestEnabled && latestCanFind) {
                latestOnOpenFind()
            }
        }
    }

    LaunchedEffect(triggers, triggers.exportMarkdownSignal) {
        val current = triggers.exportMarkdownSignal
        if (current > lastExportSignal) {
            lastExportSignal = current
            if (latestEnabled && latestCanExport) {
                latestOnExport()
            }
        }
    }
}

@Composable
internal fun ConversationFindBarHost(
    open: Boolean,
    threadId: String?,
    messages: List<ConversationMessage>,
    onScrollToMessage: (String) -> Unit,
    onClose: () -> Unit,
    focusSignal: Int = 0,
    visibleEntryCount: Int = messages.size,
    hasLocalEarlier: Boolean = false,
    hasMoreHistory: Boolean = false,
    historyLoading: Boolean = false,
    isMessageLoaded: (String) -> Boolean = { true },
    onExpandLocalWindow: (() -> Unit)? = null,
    onLoadEarlierHistory: (() -> Unit)? = null,
    onActiveHighlightChange: ((ThreadSearchHighlight?) -> Unit)? = null,
) {
    val latestHighlightChange by rememberUpdatedState(onActiveHighlightChange)
    val latestIsLoaded by rememberUpdatedState(isMessageLoaded)
    val latestScrollTo by rememberUpdatedState(onScrollToMessage)
    val latestExpandLocal by rememberUpdatedState(onExpandLocalWindow)
    val latestLoadHistory by rememberUpdatedState(onLoadEarlierHistory)

    if (!open) {
        LaunchedEffect(Unit) { latestHighlightChange?.invoke(null) }
        return
    }
    DisposableEffect(Unit) {
        onDispose { latestHighlightChange?.invoke(null) }
    }

    val extras = LocalConversationExtras.current
    var query by rememberSaveable(threadId) { mutableStateOf("") }
    var hits by remember(threadId) { mutableStateOf<List<ThreadSearchHit>>(emptyList()) }
    var index by remember(threadId) { mutableIntStateOf(0) }
    var scrollTrigger by remember(threadId) { mutableIntStateOf(0) }
    var searching by remember(threadId) { mutableStateOf(false) }
    var remotePagesRequested by remember(threadId) { mutableIntStateOf(0) }
    var localExpandsRequested by remember(threadId) { mutableIntStateOf(0) }
    var waitingForEarlierHit by remember(threadId) { mutableStateOf(false) }

    LaunchedEffect(query, threadId, messages.size) {
        if (query.isBlank()) {
            hits = emptyList()
            index = 0
            searching = false
            waitingForEarlierHit = false
            remotePagesRequested = 0
            localExpandsRequested = 0
            return@LaunchedEffect
        }
        searching = true
        delay(180)
        val remote = extras.onSearchThreadMessages
        val found = if (threadId != null && remote != null) {
            runCatching { remote(threadId, query) }.getOrElse { withContext(Dispatchers.Default) { searchLocalMessages(messages, query) } }
        } else {
            withContext(Dispatchers.Default) { searchLocalMessages(messages, query) }
        }
        hits = found
        index = if (found.isEmpty()) 0 else index.coerceIn(0, found.lastIndex)
        searching = false
    }

    val activeHit = hits.getOrNull(index)
    val activeMessageId = activeHit?.messageId

    LaunchedEffect(activeMessageId, query, searching) {
        val trimmed = query.trim()
        latestHighlightChange?.invoke(
            if (trimmed.isNotEmpty() && !searching) ThreadSearchHighlight(activeMessageId, trimmed) else null,
        )
    }

    LaunchedEffect(activeMessageId, scrollTrigger) {
        remotePagesRequested = 0
        localExpandsRequested = 0
        waitingForEarlierHit = false
    }

    LaunchedEffect(activeMessageId, scrollTrigger, messages.size, visibleEntryCount, hasLocalEarlier, hasMoreHistory, historyLoading) {
        val targetId = activeMessageId ?: run {
            waitingForEarlierHit = false
            return@LaunchedEffect
        }
        if (latestIsLoaded(targetId)) {
            waitingForEarlierHit = false
            latestScrollTo(targetId)
            return@LaunchedEffect
        }
        if (hasLocalEarlier && localExpandsRequested < MAX_AUTO_LOCAL_WINDOW_EXPANDS && latestExpandLocal != null) {
            waitingForEarlierHit = true
            localExpandsRequested++
            latestExpandLocal?.invoke()
            return@LaunchedEffect
        }
        if (hasMoreHistory && remotePagesRequested < MAX_AUTO_REMOTE_HISTORY_PAGES && latestLoadHistory != null) {
            waitingForEarlierHit = true
            if (!historyLoading) {
                remotePagesRequested++
                latestLoadHistory?.invoke()
            }
            return@LaunchedEffect
        }
        waitingForEarlierHit = false
    }

    ThreadFindBar(
        query = query,
        onQueryChange = {
            query = it
            index = 0
            scrollTrigger++
            remotePagesRequested = 0
            localExpandsRequested = 0
        },
        matchIndex = index,
        matchCount = hits.size,
        searching = searching,
        onPrev = {
            if (hits.isNotEmpty()) {
                index = (index - 1 + hits.size) % hits.size
                scrollTrigger++
            }
        },
        onNext = {
            if (hits.isNotEmpty()) {
                index = (index + 1) % hits.size
                scrollTrigger++
            }
        },
        onClose = {
            query = ""
            waitingForEarlierHit = false
            latestHighlightChange?.invoke(null)
            onClose()
        },
        hits = hits,
        onSelectHit = { chosen ->
            if (chosen in hits.indices) {
                index = chosen
                scrollTrigger++
            }
        },
        focusSignal = focusSignal,
        loadingEarlierHistory = waitingForEarlierHit && (historyLoading || hasMoreHistory || hasLocalEarlier),
    )
}

@Composable
internal fun ConversationRewindHost(
    message: ConversationMessage?,
    target: RollbackTarget?,
    currentDraft: () -> String,
    onDismiss: () -> Unit,
    onRestored: (String) -> Unit,
) {
    if (message == null || target == null) return
    val extras = LocalConversationExtras.current
    val scope = rememberCoroutineScope()
    var busy by remember(message.id) { mutableStateOf(false) }
    var error by remember(message.id) { mutableStateOf<String?>(null) }

    CheckpointRollbackDialog(
        target = target,
        busy = busy,
        error = error,
        onDismiss = { if (!busy) onDismiss() },
        onConfirm = { restoreFiles ->
            val handler = extras.onRollbackCheckpoint ?: return@CheckpointRollbackDialog
            busy = true
            error = null
            scope.launch {
                val result = handler(target, restoreFiles)
                busy = false
                if (result.isSuccess) {
                    onRestored(buildRestoredDraftText(message, currentDraft()))
                } else {
                    error = result.exceptionOrNull()?.message ?: l10n("Rollback failed. Try again.", "回滚失败，请重试。")
                }
            }
        },
    )
}

@Composable
internal fun ComposerMentionHost(
    trigger: MentionTrigger?,
    projectPath: String,
    threads: List<ThreadSummary>,
    selectedThreadId: String?,
    onSelect: (MentionMenuItem) -> Unit,
    selectedIndex: Int = 0,
    onHoverIndex: ((Int) -> Unit)? = null,
    onItemsChanged: ((List<MentionMenuItem>) -> Unit)? = null,
    projects: List<Project> = emptyList(),
    currentProjectId: String? = null,
) {
    if (trigger == null) {
        LaunchedEffect(Unit) { onItemsChanged?.invoke(emptyList()) }
        return
    }
    val extras = LocalConversationExtras.current
    var debouncedQuery by remember { mutableStateOf(trigger.query) }
    var files by remember { mutableStateOf<List<ProjectEntryMatch>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(trigger.query) {
        if (trigger.query.isEmpty()) {
            debouncedQuery = ""
        } else {
            delay(80)
            debouncedQuery = trigger.query
        }
    }

    LaunchedEffect(debouncedQuery, projectPath) {
        val searcher = extras.onSearchProjectEntries
        if (searcher == null || projectPath.isBlank()) {
            files = emptyList()
            loading = false
            return@LaunchedEffect
        }
        loading = true
        files = runCatching { searcher(projectPath, debouncedQuery) }.getOrDefault(emptyList())
        loading = false
    }

    val projectMap = remember(projects) { projects.associateBy { it.id } }
    val items = remember(debouncedQuery, files, threads, selectedThreadId, currentProjectId, projectMap) {
        buildMentionItems(
            query = debouncedQuery,
            files = files,
            threads = threads,
            currentThreadId = selectedThreadId,
            currentProjectId = currentProjectId,
            projects = projectMap,
        )
    }
    LaunchedEffect(items) { onItemsChanged?.invoke(items) }
    if (items.isNotEmpty() || loading) {
        MentionCompletionMenu(
            items = items,
            loading = loading,
            onSelect = onSelect,
            selectedIndex = selectedIndex,
            onHoverIndex = onHoverIndex,
        )
    }
}

/** Resolves the active project id for the open conversation or new-thread draft. */
internal fun activeComposerProjectId(state: com.tajchert.trefoil.core.model.ClientState, draft: ThreadDraft?): String? =
    draft?.projectId ?: state.threads.firstOrNull { it.id == state.selectedThreadId }?.projectId

/**
 * Isolated leaf text for the conversation header work timer so 1Hz clock ticks only recompose this label,
 * never the surrounding Conversation() screen.
 */
@Composable
internal fun ConversationHeaderWorkLabel(workStartedAt: Long?, startingLabel: String? = null) {
    val c = Tf.colors
    val label = when {
        !startingLabel.isNullOrBlank() && workStartedAt != null -> {
            val clock = rememberThreadWorkClock(true)
            "$startingLabel ${formatWorkDuration(clock - workStartedAt)}"
        }
        !startingLabel.isNullOrBlank() -> startingLabel
        workStartedAt != null -> {
            val clock = rememberThreadWorkClock(true)
            tr("Working", "处理中") + " ${formatWorkDuration(clock - workStartedAt)}"
        }
        else -> tr("Working", "处理中")
    }
    RollingNumericText(
        text = label,
        style = TrefoilType.meta,
        color = c.blue,
        overflow = TextOverflow.Ellipsis,
        allowTrailingEllipsis = true,
    )
}

/**
 * Isolated leaf text for [ReadOnlySubagentBarCard] so active subagent duration ticks recompose only this line.
 */
@Composable
internal fun ReadOnlySubagentStatusText(
    thread: ThreadSummary,
    fixedNow: Long? = null,
    hasModelLine: Boolean = false,
) {
    val c = Tf.colors
    val now = fixedNow ?: run {
        val kind = threadIndicator(thread).kind
        val needsTick = (kind == "working" && threadWorkStartedAt(thread) != null) ||
            (kind == "waiting" && validThreadInstant(thread.latestRunCompletedAt) != null)
        if (needsTick) rememberThreadWorkClock(true) else 0L
    }
    val status = threadStatusLabel(thread, now)
    val info = if (hasModelLine) "$status \u00B7 ${tr("Runs on its own", "独立运行中")}" else status
    Text(
        text = info,
        style = TrefoilType.meta.copy(fontFeatureSettings = "tnum"),
        color = c.muted,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}
