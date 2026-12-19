package com.tajchert.trefoil.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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

@Composable
internal fun ConversationFindBarHost(
    open: Boolean,
    threadId: String?,
    messages: List<ConversationMessage>,
    onScrollToMessage: (String) -> Unit,
    onClose: () -> Unit,
) {
    if (!open) return
    val extras = LocalConversationExtras.current
    var query by rememberSaveable(threadId) { mutableStateOf("") }
    var hits by remember(threadId) { mutableStateOf<List<ThreadSearchHit>>(emptyList()) }
    var index by remember(threadId) { mutableIntStateOf(0) }
    var searching by remember(threadId) { mutableStateOf(false) }

    LaunchedEffect(query, threadId, messages.size) {
        if (query.isBlank()) {
            hits = emptyList()
            index = 0
            searching = false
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

    LaunchedEffect(hits, index) {
        hits.getOrNull(index)?.let { onScrollToMessage(it.messageId) }
    }

    ThreadFindBar(
        query = query,
        onQueryChange = { query = it; index = 0 },
        matchIndex = index,
        matchCount = hits.size,
        searching = searching,
        onPrev = { if (hits.isNotEmpty()) index = (index - 1 + hits.size) % hits.size },
        onNext = { if (hits.isNotEmpty()) index = (index + 1) % hits.size },
        onClose = { query = ""; onClose() },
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
internal fun ReadOnlySubagentStatusText(thread: ThreadSummary, fixedNow: Long? = null) {
    val c = Tf.colors
    val now = fixedNow ?: run {
        val kind = threadIndicator(thread).kind
        val needsTick = (kind == "working" && threadWorkStartedAt(thread) != null) ||
            (kind == "waiting" && validThreadInstant(thread.latestRunCompletedAt) != null)
        if (needsTick) rememberThreadWorkClock(true) else 0L
    }
    val info = listOfNotNull(thread.model?.takeIf { it.isNotBlank() }, threadStatusLabel(thread, now)).joinToString(" · ")
    RollingNumericText(
        text = info,
        style = TrefoilType.meta,
        color = c.muted,
        overflow = TextOverflow.Ellipsis,
        allowTrailingEllipsis = true,
    )
}
