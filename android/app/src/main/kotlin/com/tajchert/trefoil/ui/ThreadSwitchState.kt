package com.tajchert.trefoil.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.staticCompositionLocalOf
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.ConversationRun
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.ToolActivity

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
    ): Boolean =
        this.messages === messages && this.activities === activities && this.runs === runs &&
            this.activeRunId == activeRunId && this.activeSubagentIds == activeSubagentIds &&
            this.groupUngroupedActivities == groupUngroupedActivities &&
            this.isChinese == isChinese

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
    ) {
        if (threadId == null) return
        fold(threadId, messages, activities, activeRunId, runs, subagents, groupUngroupedActivities, isChinese)
    }

    fun fold(
        threadId: String?, messages: List<ConversationMessage>, activities: List<ToolActivity>,
        activeRunId: String?, runs: List<ConversationRun>, subagents: List<Subagent> = emptyList(),
        groupUngroupedActivities: Boolean = false,
        isChinese: Boolean = isChineseLocale(),
    ): List<ConversationEntry> {
        if (threadId == null) return foldConversationTimeline(
            conversationTimeline(messages, activities, groupUngroupedActivities),
            activeRunId,
            runs,
            subagents,
        )
        val activeSubagentIds = subagents.asSequence().filter { it.isActive }.map { it.id }.toSet()
        val prev = synchronized(lock) {
            val existing = threads[threadId]
            if (existing != null && existing.matches(messages, activities, activeRunId, runs, activeSubagentIds, groupUngroupedActivities, isChinese)) {
                threads.remove(threadId)
                threads[threadId] = existing
                return existing.folded
            }
            existing
        }
        val fastTailFolded = if (prev != null && prev.groupUngroupedActivities == groupUngroupedActivities && prev.isChinese == isChinese) {
            fastPatchStreamingTail(prev, messages, activities, activeRunId, runs, activeSubagentIds)
                ?: fastPatchStreamingActivity(prev, messages, activities, activeRunId, runs, activeSubagentIds)
        } else null
        val computed = fastTailFolded ?: foldConversationTimeline(
            conversationTimeline(messages, activities, groupUngroupedActivities),
            activeRunId,
            runs,
            subagents,
        )
        val entry = Entry(
            messages, activities, activeRunId, runs, activeSubagentIds, groupUngroupedActivities, isChinese,
            computed,
        )
        return synchronized(lock) {
            val latest = threads[threadId]
            if (latest != null && latest.matches(messages, activities, activeRunId, runs, activeSubagentIds, groupUngroupedActivities, isChinese)) {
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
        for (i in 0 until lastIdx) {
            if (prev.messages[i] !== messages[i]) return null
        }
        return ArrayList(prev.folded).apply {
            this[this.lastIndex] = prevFoldedLast.copy(message = nextLast)
        }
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
        return ArrayList(prev.folded).apply {
            this[targetEntryIdx] = targetEntry.copy(activities = nextGroupActivities)
        }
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

/**
 * Saves a conversation's scroll position with its thread. Restored while the conversation follows its end ([followEnd]
 * returns the end index), it starts at the end, since the turn window restarts at the latest turns and the saved index
 * may no longer point there; otherwise the reader's position comes back as it was.
 */
internal fun followingListSaver(followEnd: () -> Int?): Saver<LazyListState, *> = listSaver(
    save = { listOf(it.firstVisibleItemIndex, it.firstVisibleItemScrollOffset) },
    restore = { saved -> followEnd()?.let { LazyListState(it, Int.MAX_VALUE / 2) } ?: LazyListState(saved[0], saved[1]) },
)

/** Lets LazyColumn reuse a row's layout only for a row of the same kind. */
internal fun timelineContentType(entry: ConversationEntry): Int = when (entry) {
    is ConversationEntry.Message -> if (entry.message.role == "user") 0 else 1
    is ConversationEntry.Work -> 2
    is ConversationEntry.Activities -> if (entry.isSubagentGroup) 4 else 3
    is ConversationEntry.HtmlRender -> 5
}

/**
 * Ids of the top-level message rows that show their metadata: a user message ending a run of user messages, and the last
 * settled assistant message of a run that is not the active one.
 */
internal fun messageMetadataIds(entries: List<ConversationEntry>, messages: List<ConversationMessage>, activeRunId: String?): Set<String> {
    val lastAssistantByRun = HashMap<String?, String>()
    messages.forEach { if (it.role == "assistant") lastAssistantByRun[it.runId] = it.id }
    return buildSet {
        entries.forEachIndexed { index, entry ->
            val message = (entry as? ConversationEntry.Message)?.message ?: return@forEachIndexed
            val show = if (message.role == "user") (entries.getOrNull(index + 1) as? ConversationEntry.Message)?.message?.role != "user"
            else !message.streaming && (activeRunId == null || (message.runId != null && message.runId != activeRunId)) &&
                message.id == lastAssistantByRun[message.runId]
            if (show) add(message.id)
        }
    }
}
