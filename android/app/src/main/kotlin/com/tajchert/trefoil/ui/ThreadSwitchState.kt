package com.tajchert.trefoil.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.ConversationRun
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.ToolActivity
import com.tajchert.trefoil.core.session.sharesRowsExcept
import com.tajchert.trefoil.core.session.withRowUpdate

/**
 * Compose compares remember keys structurally. A token usually changes only the last row, so
 * comparing two snapshots walks the entire history at each call site. Session projections
 * are immutable. Use their identity for pure, per-snapshot computations only.
 */
internal class TimelineSnapshotKey(private val snapshot: Any) {
    override fun equals(other: Any?): Boolean = other is TimelineSnapshotKey && snapshot === other.snapshot
    override fun hashCode(): Int = System.identityHashCode(snapshot)
}

/** Callback holders only need the latest immutable projection, including a replaced transcript. */
@Composable
internal fun rememberLatestClientState(state: ClientState): State<ClientState> =
    remember { mutableStateOf(state, referentialEqualityPolicy()) }.also { it.value = state }

/**
 * The folded timeline of each recently shown thread, one entry per thread, reused while its inputs are the same instances.
 * The session keeps a revisited thread's rows as the same instances, so switching back reuses its fold instead of
 * rebuilding it on the main thread; a streaming delta only replaces its own thread's entry. The budget mirrors the
 * session's thread cache (`ThreadProjectionCache`: [maxThreads] threads and [maxRows] rows, least recently shown evicted
 * first), so a thread the session no longer keeps is not kept here either. Memory only; the shell provides one per
 * environment ([LocalTimelineFoldMemo]), so nothing outlives an environment switch. Thread-safe so a slide-in transition
 * can prewarm folds on `Dispatchers.Default` and hand off O(1) cache hits to the main thread on the settle frame.
 */
internal class TimelineFoldMemo(private val maxThreads: Int = 12, private val maxRows: Int = 6_000) {
    private class Entry(
        val messages: List<ConversationMessage>, val activities: List<ToolActivity>, val activeRunId: String?,
        val runs: List<ConversationRun>, val activeSubagentIds: Set<String>, val groupUngroupedActivities: Boolean,
        val isChinese: Boolean,
        val hasMoreHistory: Boolean,
        val folded: List<ConversationEntry>,
    ) {
        val rows get() = messages.size + activities.size
    }
    private val lock = Any()
    private val threads = linkedMapOf<String, Entry>() // least recently shown first

    val threadIds: Set<String> get() = synchronized(lock) { threads.keys.toSet() }

    private fun Entry.matches(
        messages: List<ConversationMessage>,
        activities: List<ToolActivity>,
        activeRunId: String?,
        runs: List<ConversationRun>,
        activeSubagentIds: Set<String>,
        groupUngroupedActivities: Boolean,
        isChinese: Boolean,
        hasMoreHistory: Boolean,
    ): Boolean =
        this.messages === messages && this.activities === activities && this.runs === runs &&
            this.activeRunId == activeRunId && this.activeSubagentIds == activeSubagentIds &&
            this.groupUngroupedActivities == groupUngroupedActivities &&
            this.isChinese == isChinese &&
            this.hasMoreHistory == hasMoreHistory

    /** Only reuse a fold when both messages and the visible tool activity snapshot still match. */
    fun peekForSlide(
        threadId: String?,
        messages: List<ConversationMessage>,
        activities: List<ToolActivity>,
        activeRunId: String?,
        runs: List<ConversationRun>,
        subagents: List<Subagent>,
        groupUngroupedActivities: Boolean,
        isChinese: Boolean,
        hasMoreHistory: Boolean = false,
    ): List<ConversationEntry>? {
        if (threadId == null) return null
        val activeSubagentIds = if (subagents.isEmpty()) emptySet() else subagents.asSequence().filter { it.isActive }.map { it.id }.toSet()
        return synchronized(lock) {
            val existing = threads[threadId] ?: return@synchronized null
            existing.folded.takeIf {
                existing.matches(messages, activities, activeRunId, runs, activeSubagentIds, groupUngroupedActivities, isChinese, hasMoreHistory)
            }
        }
    }

    /**
     * Computes and caches the folded timeline on a background dispatcher (e.g. `Dispatchers.Default`)
     * while the conversation is sliding in, so the first settled main-thread frame hits O(1).
     */
    fun prewarm(
        threadId: String?,
        messages: List<ConversationMessage>,
        activities: List<ToolActivity>,
        activeRunId: String?,
        runs: List<ConversationRun>,
        subagents: List<Subagent> = emptyList(),
        groupUngroupedActivities: Boolean = false,
        isChinese: Boolean = isChineseLocale(),
        hasMoreHistory: Boolean = false,
    ) {
        if (threadId == null) return
        fold(threadId, messages, activities, activeRunId, runs, subagents, groupUngroupedActivities, isChinese, hasMoreHistory)
    }

    fun fold(
        threadId: String?, messages: List<ConversationMessage>, activities: List<ToolActivity>,
        activeRunId: String?, runs: List<ConversationRun>, subagents: List<Subagent> = emptyList(),
        groupUngroupedActivities: Boolean = false,
        isChinese: Boolean = isChineseLocale(),
        hasMoreHistory: Boolean = false,
    ): List<ConversationEntry> {
        if (threadId == null) return foldConversationTimeline(
            conversationTimeline(messages, activities, groupUngroupedActivities),
            activeRunId,
            runs,
            subagents,
            hasMoreHistory,
        )
        val activeSubagentIds = subagents.asSequence().filter { it.isActive }.map { it.id }.toSet()
        val prev = synchronized(lock) {
            val existing = threads[threadId]
            if (existing != null && existing.matches(messages, activities, activeRunId, runs, activeSubagentIds, groupUngroupedActivities, isChinese, hasMoreHistory)) {
                threads.remove(threadId)
                threads[threadId] = existing
                return existing.folded
            }
            existing
        }
        val fastTailFolded = if (prev != null && prev.groupUngroupedActivities == groupUngroupedActivities && prev.isChinese == isChinese && prev.hasMoreHistory == hasMoreHistory) {
            fastPatchStreamingTail(prev, messages, activities, activeRunId, runs, activeSubagentIds)
                ?: fastPatchStreamingActivity(prev, messages, activities, activeRunId, runs, activeSubagentIds)
        } else null
        val computed = fastTailFolded ?: foldConversationTimeline(
            conversationTimeline(messages, activities, groupUngroupedActivities),
            activeRunId,
            runs,
            subagents,
            hasMoreHistory,
        )
        val entry = Entry(
            messages, activities, activeRunId, runs, activeSubagentIds, groupUngroupedActivities, isChinese,
            hasMoreHistory, computed,
        )
        return synchronized(lock) {
            val latest = threads[threadId]
            if (latest != null && latest.matches(messages, activities, activeRunId, runs, activeSubagentIds, groupUngroupedActivities, isChinese, hasMoreHistory)) {
                threads.remove(threadId)
                threads[threadId] = latest
                return@synchronized latest.folded
            }
            threads.remove(threadId)
            threads[threadId] = entry
            var rows = threads.values.sumOf { it.rows }
            while (threads.size > 1 && (threads.size > maxThreads || rows > maxRows)) {
                val eldest = threads.keys.first()
                rows -= threads.remove(eldest)!!.rows
            }
            entry.folded
        }
    }

    /**
     * Fast path for streaming token deltas: when only the trailing streaming assistant message's
     * text/content changed and all earlier messages, activities, runs, and active subagents are
     * identical, patch the trailing [ConversationEntry.Message] in place instead of rebuilding and
     * re-folding the entire thread timeline on every delta.
     */
    private fun fastPatchStreamingTail(
        prev: Entry,
        messages: List<ConversationMessage>,
        activities: List<ToolActivity>,
        activeRunId: String?,
        runs: List<ConversationRun>,
        activeSubagentIds: Set<String>,
    ): List<ConversationEntry>? {
        if (prev.activities !== activities || prev.runs !== runs ||
            prev.activeRunId != activeRunId || prev.activeSubagentIds != activeSubagentIds
        ) return null
        if (messages.isEmpty() || messages.size != prev.messages.size) return null
        val lastIdx = messages.lastIndex
        val prevLast = prev.messages[lastIdx]
        val nextLast = messages[lastIdx]
        if (prevLast.id != nextLast.id ||
            prevLast.role != "assistant" || nextLast.role != "assistant" ||
            !prevLast.streaming || !nextLast.streaming ||
            prevLast.runId != nextLast.runId ||
            prevLast.ordinal != nextLast.ordinal ||
            prevLast.createdAt != nextLast.createdAt
        ) return null
        if (prev.folded.isEmpty()) return null
        val prevFoldedLast = prev.folded.lastOrNull() as? ConversationEntry.Message ?: return null
        if (prevFoldedLast.message.id != nextLast.id) return null
        if (!messages.sharesRowsExcept(prev.messages, lastIdx)) {
            for (i in 0 until lastIdx) {
                if (prev.messages[i] !== messages[i]) return null
            }
        }
        return prev.folded.withRowUpdate(prev.folded.lastIndex, prevFoldedLast.copy(message = nextLast))
    }

    /**
     * Fast path for streaming tool activity deltas: when only a single active [ToolActivity]'s
     * mutable output/progress/timestamp fields changed while all structural keys and timeline
     * inputs are unchanged, patch its top-level [ConversationEntry.Activities] entry in place.
     */
    private fun fastPatchStreamingActivity(
        prev: Entry,
        messages: List<ConversationMessage>,
        activities: List<ToolActivity>,
        activeRunId: String?,
        runs: List<ConversationRun>,
        activeSubagentIds: Set<String>,
    ): List<ConversationEntry>? {
        if (prev.messages !== messages || prev.runs !== runs ||
            prev.activeRunId != activeRunId || prev.activeSubagentIds != activeSubagentIds
        ) return null
        if (activities.isEmpty() || activities.size != prev.activities.size) return null
        var changedIdx = -1
        for (i in activities.indices) {
            if (prev.activities[i] !== activities[i]) {
                if (changedIdx >= 0) return null
                changedIdx = i
            }
        }
        if (changedIdx < 0) return null
        val prevAct = prev.activities[changedIdx]
        val nextAct = activities[changedIdx]
        if (prevAct == nextAct) return prev.folded
        if (!nextAct.isRunning && (activeRunId == null || nextAct.runId != activeRunId)) return null
        if (prevAct.htmlRender != null || nextAct.htmlRender != null) return null
        if (prevAct.id != nextAct.id ||
            prevAct.kind != nextAct.kind ||
            prevAct.runId != nextAct.runId ||
            prevAct.runAttemptId != nextAct.runAttemptId ||
            prevAct.providerTurnId != nextAct.providerTurnId ||
            prevAct.parentItemId != nextAct.parentItemId ||
            prevAct.ordinal != nextAct.ordinal ||
            prevAct.status != nextAct.status ||
            prevAct.subagentId != nextAct.subagentId ||
            prevAct.standalone != nextAct.standalone ||
            prevAct.handoffRequest != nextAct.handoffRequest ||
            prevAct.secretRequest != nextAct.secretRequest ||
            prevAct.linkRequest != nextAct.linkRequest ||
            prevAct.feedbackRequest != nextAct.feedbackRequest ||
            prevAct.answeredUserInput != nextAct.answeredUserInput ||
            prevAct.todoList != nextAct.todoList ||
            prevAct.structuredFailure != nextAct.structuredFailure ||
            prevAct.compactionInfo != nextAct.compactionInfo ||
            prevAct.contextHandoff != nextAct.contextHandoff ||
            prevAct.threadJump != nextAct.threadJump ||
            prevAct.htmlRender != nextAct.htmlRender ||
            prevAct.mcpSignIn != nextAct.mcpSignIn ||
            prevAct.startedAt != nextAct.startedAt ||
            prevAct.completedAt != nextAct.completedAt ||
            prevAct.title != nextAct.title ||
            prevAct.needsAttention != nextAct.needsAttention ||
            prevAct.displayFailure != nextAct.displayFailure
        ) return null
        var targetEntryIdx = -1
        var targetInnerIdx = -1
        for (entryIdx in prev.folded.indices) {
            val entry = prev.folded[entryIdx]
            if (entry is ConversationEntry.Activities) {
                val innerIdx = entry.activities.indexOfFirst { it.id == nextAct.id }
                if (innerIdx >= 0) {
                    if (targetEntryIdx >= 0) return null
                    targetEntryIdx = entryIdx
                    targetInnerIdx = innerIdx
                }
            } else if (entry is ConversationEntry.Work && entry.containsActivityId(nextAct.id)) {
                return null
            }
        }
        if (targetEntryIdx < 0) return null
        val targetEntry = prev.folded[targetEntryIdx] as ConversationEntry.Activities
        val nextGroupActivities = ArrayList(targetEntry.activities).apply {
            this[targetInnerIdx] = nextAct
        }
        return prev.folded.withRowUpdate(targetEntryIdx, targetEntry.copy(activities = nextGroupActivities))
    }

    private fun ConversationEntry.Work.containsActivityId(id: String): Boolean =
        entries.any { child ->
            when (child) {
                is ConversationEntry.Activities -> child.activities.any { it.id == id }
                is ConversationEntry.HtmlRender -> child.activity.id == id
                is ConversationEntry.Work -> child.containsActivityId(id)
                is ConversationEntry.Message -> false
            }
        }
}

internal val LocalTimelineFoldMemo = staticCompositionLocalOf<TimelineFoldMemo?> { null }

internal const val SLIDE_PREVIEW_TURNS = 4
private const val SLIDE_PREVIEW_SHORT_MESSAGES = 16
private const val SLIDE_PREVIEW_SHORT_ACTIVITIES = 48
private const val SLIDE_PREVIEW_MIN_TAIL_MESSAGES = 10
private const val SLIDE_PREVIEW_FALLBACK_ACTIVITIES = 36

/** Keep complete turns for both the preview rows and their timestamps, ticks and attachments. */
internal fun slidePreviewMessages(messages: List<ConversationMessage>): List<ConversationMessage> {
    if (messages.size <= SLIDE_PREVIEW_SHORT_MESSAGES) return messages
    var userTurns = 0
    var msgStart = messages.size
    var idx = messages.lastIndex
    while (idx >= 0) {
        val m = messages[idx]
        val keptCount = messages.size - idx
        if (m.role == "user") {
            // Keep stacked consecutive user prompts together as one turn boundary.
            val prevIsUser = idx > 0 && messages[idx - 1].role == "user"
            if (!prevIsUser) {
                userTurns++
                msgStart = idx
                if (userTurns >= SLIDE_PREVIEW_TURNS && keptCount >= SLIDE_PREVIEW_MIN_TAIL_MESSAGES) break
            }
        }
        msgStart = idx
        idx--
    }
    return if (msgStart == 0) messages else messages.subList(msgStart, messages.size)
}

/** Activities already use the same docked and superseded plan filtering as the settled timeline. */
internal fun foldSlidePreviewTimeline(
    foldMemo: TimelineFoldMemo?,
    threadId: String?,
    messages: List<ConversationMessage>,
    activities: List<ToolActivity>,
    activeRunId: String?,
    runs: List<ConversationRun>,
    subagents: List<Subagent>,
    groupUngroupedActivities: Boolean = false,
    tailMessages: List<ConversationMessage> = slidePreviewMessages(messages),
    isChinese: Boolean = isChineseLocale(),
    hasMoreHistory: Boolean = false,
): List<ConversationEntry> {
    if (messages.isEmpty() && activities.isEmpty()) return emptyList()
    foldMemo?.peekForSlide(threadId, messages, activities, activeRunId, runs, subagents, groupUngroupedActivities, isChinese, hasMoreHistory)?.let {
        return it
    }
    if (messages.size <= SLIDE_PREVIEW_SHORT_MESSAGES && activities.size <= SLIDE_PREVIEW_SHORT_ACTIVITIES) {
        return foldConversationTimeline(
            conversationTimeline(messages, activities, groupUngroupedActivities),
            activeRunId,
            runs,
            subagents,
            hasMoreHistory,
        )
    }
    val tailRunIds = HashSet<String>(8)
    var minOrdinal: Int? = null
    for (i in tailMessages.indices) {
        val m = tailMessages[i]
        m.runId?.let(tailRunIds::add)
        val ord = m.ordinal
        if (ord != null && (minOrdinal == null || ord < minOrdinal)) {
            minOrdinal = ord
        }
    }
    activeRunId?.let(tailRunIds::add)
    val tailActivities = if (activities.isEmpty()) {
        emptyList()
    } else if (tailRunIds.isEmpty() && minOrdinal == null) {
        val start = (activities.size - SLIDE_PREVIEW_FALLBACK_ACTIVITIES).coerceAtLeast(0)
        activities.subList(start, activities.size)
    } else {
        val picked = ArrayList<ToolActivity>(32)
        val floorOrdinal = minOrdinal
        for (i in activities.indices) {
            val a = activities[i]
            val inTailRun = a.runId != null && a.runId in tailRunIds
            val actOrd = a.ordinal
            val afterFloor = floorOrdinal != null && actOrd != null && actOrd >= floorOrdinal
            if (inTailRun || afterFloor) {
                picked.add(a)
            }
        }
        picked
    }
    val tailRuns = if (tailRunIds.isEmpty() || runs.size <= 12) runs else runs.filter { it.id in tailRunIds }
    return foldConversationTimeline(
        conversationTimeline(tailMessages, tailActivities, groupUngroupedActivities),
        activeRunId,
        tailRuns,
        subagents,
        hasMoreHistory,
    )
}

// Markdown rows can span multiple screens. Bound prefetch by viewport distance, not a fixed row count.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun timelineListState(index: Int, offset: Int, behindFraction: Float = 0.15f): LazyListState = LazyListState(
    LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = behindFraction), index, offset,
)

/**
 * Saves a conversation's scroll position with its thread. Restored while the conversation follows its end ([followEnd]
 * returns the end index), it starts at the end, since the turn window restarts at the latest turns and the saved index
 * may no longer point there; otherwise the reader's position comes back as it was.
 */
internal fun followingListSaver(followEnd: () -> Int?): Saver<LazyListState, *> = listSaver(
    save = { listOf(it.firstVisibleItemIndex, it.firstVisibleItemScrollOffset) },
    restore = { saved -> followEnd()?.let { timelineListState(it, Int.MAX_VALUE / 2) } ?: timelineListState(saved[0], saved[1]) },
)

/** Lets LazyColumn reuse a row's layout only for a row of the same kind. */
internal fun timelineContentType(entry: ConversationEntry): Int = when (entry) {
    is ConversationEntry.Message -> if (entry.message.role == "user") 0 else 1
    is ConversationEntry.Work -> 2
    is ConversationEntry.Activities -> if (entry.isSubagentGroup) 4 else 3
    is ConversationEntry.HtmlRender -> 5
}

/**
 * O(1) three-point reference guard for streaming tail-only list updates:
 * returns true when [prev] and [next] have identical non-zero sizes and share exact object identity (`===`)
 * at the first, middle, and second-to-last elements (skipping only the trailing element).
 */
internal fun <T> isSameListPrefixByThreePointSample(prev: List<T>, next: List<T>): Boolean {
    val size = next.size
    if (size == 0 || prev.size != size) return false
    if (size == 1) return true
    val prefixLast = size - 2
    if (prev[0] !== next[0]) return false
    if (prefixLast > 0 && prev[prefixLast] !== next[prefixLast]) return false
    val mid = prefixLast / 2
    if (mid > 0 && mid < prefixLast && prev[mid] !== next[mid]) return false
    return true
}

/**
 * O(1) guard returning true when [prev] and [next] share the same prefix (3-point identity sample)
 * and only the trailing streaming assistant message's body/text updated while its structural identity stayed identical.
 */
internal fun isStreamingAssistantTailTextOnlyChange(
    prev: List<ConversationMessage>,
    next: List<ConversationMessage>,
): Boolean {
    if (!isSameListPrefixByThreePointSample(prev, next)) return false
    val prevLast = prev.last()
    val nextLast = next.last()
    if (prevLast === nextLast) return false
    return prevLast.id == nextLast.id &&
        prevLast.role == "assistant" &&
        nextLast.role == "assistant" &&
        prevLast.streaming &&
        nextLast.streaming &&
        prevLast.runId == nextLast.runId &&
        prevLast.ordinal == nextLast.ordinal
}

/**
 * O(1) guard returning true when [prev] and [next] share the same prefix (3-point identity sample)
 * and only the trailing streaming assistant [ConversationEntry.Message] updated in place.
 */
internal fun isStreamingAssistantEntryTailOnlyChange(
    prev: List<ConversationEntry>,
    next: List<ConversationEntry>,
): Boolean {
    if (!isSameListPrefixByThreePointSample(prev, next)) return false
    val prevLast = prev.last() as? ConversationEntry.Message ?: return false
    val nextLast = next.last() as? ConversationEntry.Message ?: return false
    if (prevLast === nextLast) return false
    return prevLast.message.id == nextLast.message.id &&
        prevLast.message.role == "assistant" &&
        nextLast.message.role == "assistant" &&
        prevLast.message.streaming &&
        nextLast.message.streaming &&
        prevLast.message.runId == nextLast.message.runId &&
        prevLast.message.ordinal == nextLast.message.ordinal
}

/**
 * Ids of the top-level message rows that show their metadata: a user message ending a run of user messages, and the last
 * settled assistant message of each response that is not still in progress. Replies with no run, as in imported threads,
 * answer the user message above them (T3 `terminalAnswerIds`); async notes are not answers. [runlessWorkActive]: the
 * thread works without a run, so those replies are still in progress.
 */
internal fun messageMetadataIds(
    entries: List<ConversationEntry>,
    messages: List<ConversationMessage>,
    activeRunId: String?,
    runlessWorkActive: Boolean = false,
): Set<String> {
    val lastByResponse = HashMap<String, String>()
    var runlessKey = "runless"
    messages.forEach {
        if (it.role == "user") runlessKey = "runless:${it.id}"
        else if (it.role == "assistant" && !it.asyncDelivery) lastByResponse[it.runId ?: runlessKey] = it.id
    }
    val answers = lastByResponse.values.toHashSet()
    return buildSet {
        entries.forEachIndexed { index, entry ->
            val message = (entry as? ConversationEntry.Message)?.message ?: return@forEachIndexed
            val show = if (message.role == "user") (entries.getOrNull(index + 1) as? ConversationEntry.Message)?.message?.role != "user"
            else !message.streaming && (if (message.runId == null) !runlessWorkActive else message.runId != activeRunId) &&
                message.id in answers
            if (show) add(message.id)
        }
    }
}

/**
 * Per-thread in-memory UI state preserved across in-place conversation switches without tearing down
 * and recreating the composition tree via a per-thread SaveableStateProvider.
 */
@Stable
internal class ConversationSlotState(initialText: String) {
    val textHolder: ComposerTextHolder = ComposerTextHolder(initialText)
    val editedState: MutableState<Boolean> = mutableStateOf(false)
    val sideNoticeState: MutableState<String?> = mutableStateOf(null)
    val submittedState: MutableState<String?> = mutableStateOf(null)
    val submittedAtState: MutableState<String?> = mutableStateOf(null)
    val submittedFreshContextState: MutableState<Boolean> = mutableStateOf(false)
    val idsAtSendState: MutableState<ArrayList<String>> = mutableStateOf(arrayListOf())
    val submissionIdState: MutableState<String?> = mutableStateOf(null)
    val revisionAtSendState: MutableState<Int> = mutableIntStateOf(0)
    val sentTextState: MutableState<String> = mutableStateOf("")
    val submittedStartsTurnState: MutableState<Boolean> = mutableStateOf(true)
    val sideSubmittedState: MutableState<Boolean> = mutableStateOf(false)
    val sideRevisionState: MutableState<Int> = mutableIntStateOf(0)
    val followingState: MutableState<Boolean> = mutableStateOf(true)
    var scrollIndex: Int = 0
    var scrollOffset: Int = 0
    var hasSavedScroll: Boolean = false
    var warmListState: LazyListState? = null
    fun getOrCreateWarmListState(initialIndex: Int, initialOffset: Int): LazyListState {
        warmListState?.let { return it }
        // Desktop wheel reversals can reuse recent Markdown and code rows without more prefetch ahead.
        return timelineListState(initialIndex, initialOffset, behindFraction = 0.75f).also { warmListState = it }
    }
    var caretStart: Int = -1
    var caretEnd: Int = -1
    val answerController: PendingAnswerController = PendingAnswerController()
    val userMessagesFingerprintMemo: UserMessagesFingerprintMemo by lazy(LazyThreadSafetyMode.NONE) { UserMessagesFingerprintMemo() }
    val turnCountMemo: TurnCountMemo by lazy(LazyThreadSafetyMode.NONE) { TurnCountMemo() }
    val liveTimelineIndexMemo: LiveTimelineIndexMemo by lazy(LazyThreadSafetyMode.NONE) { LiveTimelineIndexMemo() }
    val timelineWindowMemo: TimelineWindowMemo by lazy(LazyThreadSafetyMode.NONE) { TimelineWindowMemo() }
    val activeRunStartOrdinalMemo: ActiveRunStartOrdinalMemo by lazy(LazyThreadSafetyMode.NONE) { ActiveRunStartOrdinalMemo() }
    val messageMetadataIdsMemo: MessageMetadataIdsMemo by lazy(LazyThreadSafetyMode.NONE) { MessageMetadataIdsMemo() }
    val assistantTurnArtifactMemo: AssistantTurnArtifactMemo by lazy(LazyThreadSafetyMode.NONE) { AssistantTurnArtifactMemo() }
    val userMessageDeliveryStatusMemo: UserMessageDeliveryStatusMemo by lazy(LazyThreadSafetyMode.NONE) { UserMessageDeliveryStatusMemo() }
    val shownBeforeSliceMemo: TimelineSliceMemo by lazy(LazyThreadSafetyMode.NONE) { TimelineSliceMemo() }
    val shownAfterSliceMemo: TimelineSliceMemo by lazy(LazyThreadSafetyMode.NONE) { TimelineSliceMemo() }
    val beforeTopSpacingsMemo: TimelineTopSpacingsMemo by lazy(LazyThreadSafetyMode.NONE) { TimelineTopSpacingsMemo() }
    val afterTopSpacingsMemo: TimelineTopSpacingsMemo by lazy(LazyThreadSafetyMode.NONE) { TimelineTopSpacingsMemo() }
    val assistantMessageCountMemo: AssistantMessageCountMemo by lazy(LazyThreadSafetyMode.NONE) { AssistantMessageCountMemo() }
    val uniqueKeysBeforeMemo: BeforeTimelineUniqueKeysMemo by lazy(LazyThreadSafetyMode.NONE) { BeforeTimelineUniqueKeysMemo() }
    val uniqueKeysTailMemo: TimelineUniqueKeysTailMemo by lazy(LazyThreadSafetyMode.NONE) { TimelineUniqueKeysTailMemo() }
}

internal class ConversationSlotMemory(private val maxEntries: Int = 48) {
    private val entries = LinkedHashMap<String, ConversationSlotState>(16, 0.75f, true)

    fun getOrCreate(key: String, initialText: () -> String): ConversationSlotState {
        val existing = entries[key]
        if (existing != null) return existing
        val created = ConversationSlotState(initialText())
        entries[key] = created
        if (entries.size > maxEntries) {
            val eldest = entries.keys.firstOrNull()
            if (eldest != null && eldest != key) entries.remove(eldest)
        }
        return created
    }

    fun getOrNull(key: String): ConversationSlotState? = entries[key]
}

internal val LocalConversationSlotMemory = staticCompositionLocalOf<ConversationSlotMemory?> { null }
// An outgoing desktop page can remain composed during a parent/child transition.
internal val LocalDesktopInputRoute = staticCompositionLocalOf<State<ConversationRouteKey>?> { null }
