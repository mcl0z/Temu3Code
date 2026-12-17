/* Presentation patterns adapted from T3 Code (MIT). See licenses/T3-Code-MIT.txt. */
package com.tajchert.trefoil.ui

import androidx.compose.runtime.Immutable
import com.tajchert.trefoil.core.model.remoteFiles
import com.tajchert.trefoil.core.model.ConversationRun
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.ToolActivity
import java.time.Instant
import java.time.Duration
import kotlin.math.roundToLong

@Immutable
internal sealed interface ConversationEntry {
    val key: String
    @Immutable
    data class Message(val message: ConversationMessage, val stacked: Boolean = false) : ConversationEntry {
        override val key = "message:${message.id}"
    }
    /**
     * A folded run. The first fold of a run is keyed `run:<runId>`, the same key the live "Working for" header uses
     * ([workingHeaderKey]), so a settling turn swaps rows in place instead of jumping. Later parts of a run that a visible
     * entry split apart carry their first entry's key.
     */
    @Immutable
    data class Work(
        val runId: String,
        val entries: List<ConversationEntry>,
        val label: String,
        val part: Int = 0,
        val keyOverride: String? = null,
    ) : ConversationEntry {
        override val key = keyOverride ?: if (part == 0) "run:$runId" else "run:$runId:${entries.first().key}"
    }
    @Immutable
    data class Activities(val activities: List<ToolActivity>) : ConversationEntry {
        override val key = "activity:${activities.first().id}"
    }
    /** An agent HTML render: always visible at its ordinal position, never part of an activity stack or collapsed work. */
    @Immutable
    data class HtmlRender(val activity: ToolActivity) : ConversationEntry {
        override val key = "html-render:${activity.id}"
    }
}

/**
 * Bare `/compact` user messages trigger context compaction and are hidden from normal user message bubbles
 * (matching T3 Code `MessagesTimeline.logic.ts`), while remaining in `state.messages` for live compaction detection.
 */
internal fun isCompactionCommandMessage(message: ConversationMessage): Boolean =
    message.role == "user" &&
        message.attachments.isEmpty() &&
        message.text.trim().equals("/compact", ignoreCase = true)

/** Authoritative turn-item ordinals win; timestamps are only used when that order is unavailable. */
internal fun conversationTimeline(
    messages: List<ConversationMessage>,
    activities: List<ToolActivity>,
    groupUngroupedActivities: Boolean = false,
): List<ConversationEntry> {
    data class Item(val message: ConversationMessage? = null, val activity: ToolActivity? = null) {
        val ordinal = message?.ordinal ?: activity?.ordinal
        // Parsed at most once, and only when a sort or the legacy insertion below compares it.
        val time by lazy(LazyThreadSafetyMode.NONE) { timelineInstant(message?.createdAt ?: activity?.startedAt) }
    }
    // T3 `deriveTimelineEntriesFromVisibleTurnItems` never shows checkpoint items in the timeline.
    // Also hide redundant wrapper tool rows (e.g. `delegate_task` / `invoke_subagent`) when the same run already
    // emits structured `subagent` items, so parallel subagents stay contiguous and collapse into one avatar-stack group.
    val visibleMessages = messages.filterNot(::isCompactionCommandMessage)
    val runsWithSubagents = activities.asSequence()
        .filter { it.kind == "subagent" && it.runId != null }
        .mapNotNull { it.runId }
        .toSet()
    val filteredActivities = activities.filter { activity ->
        if (activity.kind == "checkpoint") return@filter false
        if (activity.runId in runsWithSubagents && isSubagentDelegationTool(activity)) return@filter false
        true
    }
    val all = visibleMessages.map { Item(message = it) } + filteredActivities.map { Item(activity = it) }
    val ordered = if (all.any { it.ordinal != null }) {
        val known = all.filter { it.ordinal != null }.sortedBy { it.ordinal }.toMutableList()
        // A legacy/unmatched row must not discard the authoritative order of other rows.
        all.filter { it.ordinal == null }.forEach { item ->
            val nextByTime = item.time?.let { time -> known.indexOfFirst { it.time != null && it.time!! > time }.takeIf { it >= 0 } }
            val messageIndex = item.message?.let { visibleMessages.indexOf(it) }
            val nextMessage = messageIndex?.let { index -> visibleMessages.drop(index + 1).firstNotNullOfOrNull { message -> known.indexOfFirst { it.message?.id == message.id }.takeIf { it >= 0 } } }
            val previousMessage = messageIndex?.let { index -> visibleMessages.take(index).asReversed().firstNotNullOfOrNull { message -> known.indexOfFirst { it.message?.id == message.id }.takeIf { it >= 0 } } }
            val index = nextByTime ?: nextMessage ?: previousMessage?.plus(1) ?: known.size
            known.add(index, item)
        }
        known
    } else if (all.all { it.time != null }) all.sortedBy { it.time }.toMutableList()
    else all.toMutableList() // Legacy snapshots retain server message order; don't fabricate timestamps.
    // Re-anchor late-persisted steer user messages within the same run: providers can emit the reasoning/reply
    // triggered by an injected steer a few milliseconds before the server appends the steer's user_message row.
    // Moving the steer ahead of strictly-later items of the same run restores causal order without crossing prompts.
    for (i in 1 until ordered.size) {
        val msg = ordered[i].message ?: continue
        if (msg.role != "user" || msg.inputIntent !in steerIntents) continue
        val steerRunId = msg.runId ?: continue
        val steerTime = ordered[i].time ?: continue
        var target = i
        while (target > 0) {
            val prev = ordered[target - 1]
            val prevRunId = prev.message?.runId ?: prev.activity?.runId
            if (prevRunId != steerRunId) break
            if (prev.message?.role == "user") break
            val prevTime = prev.time ?: timelineInstant(prev.message?.updatedAt ?: prev.activity?.updatedAt) ?: break
            if (prevTime > steerTime) target-- else break
        }
        if (target < i) {
            val steerItem = ordered.removeAt(i)
            ordered.add(target, steerItem)
        }
    }
    val result = mutableListOf<ConversationEntry>()
    var pendingActivities: MutableList<ToolActivity>? = null
    fun flushActivities() {
        val current = pendingActivities ?: return
        result += ConversationEntry.Activities(current.toList())
        pendingActivities = null
    }
    for (item in ordered) {
        if (item.message != null) {
            flushActivities()
            val previous = (result.lastOrNull() as? ConversationEntry.Message)?.message
            result += ConversationEntry.Message(item.message, previous?.role == "user" && item.message.role == "user")
        } else if (item.activity?.htmlRender != null) {
            flushActivities()
            result += ConversationEntry.HtmlRender(item.activity)
        } else if (item.activity != null) {
            // T3 groups consecutive work of one run attempt regardless of kind (reasoning, commands, edits, tools together).
            // Provider-native subagent threads omit `runId`, so activities sharing a `providerTurnId` (or any consecutive
            // non-standalone work when [groupUngroupedActivities] is enabled) collapse into the same WorkGroup just like
            // the parent conversation. Messages, HTML renders, standalone kinds (incl. `error`), and subagent boundaries break groups.
            val activity = item.activity
            val current = pendingActivities
            val previousActivity = current?.lastOrNull()
            val sameExecutionGroup = if (previousActivity == null) false else when {
                activity.runId != null || previousActivity.runId != null ->
                    activity.runId != null && previousActivity.runId == activity.runId &&
                        (activity.kind == "subagent" || previousActivity.runAttemptId == activity.runAttemptId)
                activity.providerTurnId != null || previousActivity.providerTurnId != null ->
                    activity.providerTurnId != null && previousActivity.providerTurnId == activity.providerTurnId
                else -> groupUngroupedActivities
            }
            if (current != null && previousActivity != null && !activity.standalone && !previousActivity.standalone &&
                sameExecutionGroup &&
                (previousActivity.kind == "subagent") == (activity.kind == "subagent")) {
                current += activity
            } else {
                flushActivities()
                pendingActivities = mutableListOf(activity)
            }
        }
    }
    flushActivities()
    return result
}

private const val TIMELINE_INSTANT_CACHE_LIMIT = 1_024
private val TIMELINE_INSTANT_CACHE_MISS = Instant.MIN
private val timelineInstantCacheLock = Any()
private val timelineInstantCache = object : LinkedHashMap<String, Instant>(TIMELINE_INSTANT_CACHE_LIMIT, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Instant>?): Boolean =
        size > TIMELINE_INSTANT_CACHE_LIMIT
}

internal fun timelineInstant(value: String?): Instant? {
    if (value.isNullOrEmpty()) return null
    synchronized(timelineInstantCacheLock) {
        timelineInstantCache[value]?.let { cached ->
            return if (cached === TIMELINE_INSTANT_CACHE_MISS) null else cached
        }
    }
    val parsed = runCatching { Instant.parse(value) }.getOrNull()
    synchronized(timelineInstantCacheLock) {
        timelineInstantCache[value] = parsed ?: TIMELINE_INSTANT_CACHE_MISS
    }
    return parsed
}

private val delegationToolPattern = Regex("""(?i)(?:^|[._:/-])(?:delegate_task|invoke_subagent|spawn_agent|subagent_launch)$""")

private fun isSubagentDelegationTool(activity: ToolActivity): Boolean {
    if (activity.kind == "subagent" || activity.standalone || activity.needsAttention) return false
    val title = activity.title.trim()
    return delegationToolPattern.containsMatchIn(title) ||
        title.contains("delegate_task", ignoreCase = true) ||
        title.contains("invoke_subagent", ignoreCase = true)
}

private val attentionStatuses = setOf("error", "failed", "failure", "interrupted", "cancelled", "canceled", "stopped", "declined")
private val runningStatuses = setOf("running", "in_progress", "inProgress", "started", "pending", "waiting", "starting", "preparing")
private val successStatuses = setOf("completed", "succeeded", "success", "done")
private val standaloneKinds = setOf("compaction", "handoff", "notification", "user_input_request", "approval_request", "run_interrupt_request", "run_interrupt_result", "error", "proposed_plan", "system_notice", "fork", "thread_created", "secret_request", "link_request", "feedback_request", "handoff_request", "todo_list")

/** Legacy attention flag (includes interruptions); grouping and folding no longer use it. Prefer [displayFailure]. */
internal val ToolActivity.needsAttention: Boolean get() =
    status in attentionStatuses ||
        (exitCode != null && exitCode != 0) || outputIndicatesFailure == true || !failure.isNullOrBlank()
internal val ToolActivity.isRunning: Boolean get() = status in runningStatuses
internal val ToolActivity.standalone: Boolean get() = kind in standaloneKinds
private val ConversationEntry.runId: String? get() = when (this) {
    is ConversationEntry.Message -> message.runId
    is ConversationEntry.Activities -> activities.first().runId
    is ConversationEntry.HtmlRender -> activity.runId
    is ConversationEntry.Work -> runId
}

private val interruptKinds = setOf("run_interrupt_request", "run_interrupt_result")
private val failedToolStatuses = setOf("error", "failed", "failure", "declined")
private val failedTurnStatuses = setOf("failed", "interrupted", "cancelled", "canceled")

/**
 * Fold settled successful responses (T3 `deriveTurnFolds`), and for settled failed/interrupted/cancelled runs
 * collapse only contiguous completed non-failing tool calls while keeping failures, errors, standalone items,
 * active subagents, and all assistant messages visible.
 */
internal fun foldConversationTimeline(
    entries: List<ConversationEntry>,
    activeRunId: String? = null,
    runs: List<ConversationRun> = emptyList(),
    subagents: List<Subagent> = emptyList(),
): List<ConversationEntry> {
    val activeSubagentIds = subagents.asSequence().filter { it.isActive }.map { it.id }.toSet()
    val runById = runs.associateBy { it.id }
    val entriesByRun = entries.filter { it.runId != null }.groupBy { it.runId!! }
    val finalByRun = HashMap<String, ConversationEntry.Message>()
    val terminalIndex = HashMap<String, Int>()
    for ((index, entry) in entries.withIndex()) {
        if (entry is ConversationEntry.Message && entry.message.role == "assistant") {
            val runId = entry.message.runId
            if (runId != null) {
                finalByRun[runId] = entry
                terminalIndex[runId] = index
            }
        }
    }
    val foldable = entriesByRun.filter { (runId, runEntries) ->
        val run = runById[runId]
        val work = runEntries.filterIsInstance<ConversationEntry.Activities>().flatMap { it.activities }
        val final = finalByRun[runId]
        runId != activeRunId && final != null &&
            runEntries.filterIsInstance<ConversationEntry.Message>().none { it.message.streaming } &&
            work.none { it.isRunning || it.kind in interruptKinds } &&
            // Legacy snapshots lack runs. Settled tool work plus a terminal reply is evidence of success, unless a top-level
            // provider error failed the response.
            (if (run != null) run.status in successStatuses && run.completedAt != null
             else work.isNotEmpty() && work.all { it.status in successStatuses || it.status in failedToolStatuses } &&
                work.none { it.kind == "error" && it.parentItemId == null })
    }.keys
    val failedFoldable = entriesByRun.filter { (runId, runEntries) ->
        val run = runById[runId] ?: return@filter false
        runId != activeRunId &&
            runId !in foldable &&
            run.status in failedTurnStatuses &&
            run.status !in liveRunStatuses &&
            runEntries.filterIsInstance<ConversationEntry.Message>().none { it.message.streaming }
    }.keys
    fun ConversationEntry.Activities.containsActiveSubagent(): Boolean =
        isSubagentGroup && activities.any { it.isRunning || (it.subagentId != null && it.subagentId in activeSubagentIds) }
    fun ToolActivity.isCompletedToolInFailedRun(): Boolean =
        status in successStatuses &&
            !standalone &&
            !needsAttention &&
            !isRunning &&
            kind != "error" &&
            (exitCode == null || exitCode == 0) &&
            outputIndicatesFailure != true &&
            status !in failedToolStatuses &&
            (kind != "subagent" || subagentId == null || subagentId !in activeSubagentIds)
    fun hidden(entry: ConversationEntry): Boolean = entry.runId in foldable && when (entry) {
        // Turn deliverables are consolidated under the final response by `resolveAssistantTurnArtifacts`, so intermediate
        // progress messages that cite file paths fold cleanly into one "Worked for" row (only inline images stay visible).
        is ConversationEntry.Message -> entry.message.role == "assistant" && entry.key != entry.runId?.let { finalByRun[it] }?.key && (!entry.message.text.contains("![") || inlineMarkdownImagePaths(entry.message.text).isEmpty())
        is ConversationEntry.Activities -> entry.activities.none { it.standalone } && !entry.containsActiveSubagent()
        is ConversationEntry.HtmlRender, is ConversationEntry.Work -> false
    }
    fun firstStart(items: List<ConversationEntry>): Instant? = items.firstNotNullOfOrNull {
        when (it) {
            is ConversationEntry.Message -> timelineInstant(it.message.createdAt)
            is ConversationEntry.Activities -> it.activities.firstNotNullOfOrNull { activity -> timelineInstant(activity.startedAt) }
            is ConversationEntry.HtmlRender -> timelineInstant(it.activity.startedAt)
            is ConversationEntry.Work -> null
        }
    }
    fun lastEnd(items: List<ConversationEntry>): Instant? = items.flatMap {
        when (it) {
            is ConversationEntry.Message -> listOfNotNull(timelineInstant(it.message.updatedAt ?: it.message.createdAt))
            is ConversationEntry.Activities -> it.activities.mapNotNull { activity -> timelineInstant(activity.completedAt ?: activity.startedAt) }
            is ConversationEntry.HtmlRender -> listOfNotNull(timelineInstant(it.activity.completedAt ?: it.activity.startedAt))
            is ConversationEntry.Work -> emptyList()
        }
    }.maxOrNull()
    fun workLabel(start: Instant?, end: Instant?): String =
        if (start != null && end != null) "Worked for ${workDuration(Duration.between(start, end).toMillis().coerceAtLeast(0))}" else "Worked"
    fun failedWorkLabel(items: List<ConversationEntry>): String {
        val start = firstStart(items)
        val end = lastEnd(items)
        if (start != null && end != null && end > start) return workLabel(start, end)
        val stepCount = items.filterIsInstance<ConversationEntry.Activities>().sumOf { it.activities.size }
        return if (stepCount > 0) {
            l10n(if (stepCount == 1) "1 completed step" else "$stepCount completed steps", "已完成 $stepCount 个步骤")
        } else {
            "Worked"
        }
    }
    // T3 `deriveTurnFolds` timing. A response starts at a non-steer user message or a notification; the run group created
    // next takes that prompt's time as its start boundary. Group entries are assistant messages and work, never renders.
    fun startsResponse(entry: ConversationEntry) =
        (entry is ConversationEntry.Message && entry.message.role == "user" && entry.message.inputIntent !in steerIntents) ||
            (entry is ConversationEntry.Activities && entry.activities.first().kind == "notification")
    fun isSteer(entry: ConversationEntry) =
        entry is ConversationEntry.Message && entry.message.role == "user" && entry.message.inputIntent in steerIntents
    fun groupRunId(entry: ConversationEntry): String? = when (entry) {
        is ConversationEntry.Message -> entry.message.runId.takeIf { entry.message.role == "assistant" }
        is ConversationEntry.Activities -> entry.activities.first().runId.takeIf { entry.activities.first().kind != "system_notice" }
        is ConversationEntry.HtmlRender, is ConversationEntry.Work -> null
    }
    // T3 `timelineEntryEnd`: a message ends at its last update, a work entry at its creation time (`startedAt ?? updatedAt`;
    // completedAt only for snapshots without either).
    fun ToolActivity.createdAt(): Instant? = timelineInstant(startedAt ?: updatedAt ?: completedAt)
    fun entryStart(entry: ConversationEntry): Instant? = when (entry) {
        is ConversationEntry.Message -> timelineInstant(entry.message.createdAt)
        is ConversationEntry.Activities -> entry.activities.first().createdAt()
        else -> null
    }
    fun entryEnd(entry: ConversationEntry): Instant? = when (entry) {
        is ConversationEntry.Message -> timelineInstant(entry.message.updatedAt ?: entry.message.createdAt)
        is ConversationEntry.Activities -> entry.activities.last().createdAt()
        else -> null
    }
    val startBoundary = mutableMapOf<String, Instant?>()
    val groupEntries = mutableMapOf<String, MutableList<ConversationEntry>>()
    var pendingBoundary: Instant? = null
    for (entry in entries) {
        if (startsResponse(entry)) {
            pendingBoundary = entryStart(entry)
            continue
        }
        if (isSteer(entry)) continue
        val runId = groupRunId(entry) ?: continue
        if (runId !in groupEntries) {
            startBoundary[runId] = pendingBoundary
            pendingBoundary = null
        }
        groupEntries.getOrPut(runId) { mutableListOf() } += entry
    }
    // T3 passes the thread's activity run (`deriveThreadActivityRun`) as `latestRun`: only that run is timed by its own start
    // and completion, every other turn from its prompt to the later of its final reply and its last entry.
    // Live run first, then T3 `presentedLatestRun`: a usage-limited run presented as latest, else `latestUnheldRun`.
    fun newest(candidates: List<ConversationRun>) =
        candidates.withIndex().maxWithOrNull(compareBy({ it.value.ordinal ?: Int.MIN_VALUE }, { it.index }))?.value
    val latestRun = newest(runs.filter { it.status in liveRunStatuses })
        ?: runs.firstOrNull { it.presentedAsLatest }
        ?: newest(runs.filterNot { (it.status == "queued" && it.queueHeld) || outlivedBeforeStart(it, runs) })
    fun label(runId: String): String {
        val run = runById[runId]
        if (run != null && run.id == latestRun?.id) {
            val start = timelineInstant(run.startedAt)
            val end = timelineInstant(run.completedAt)
            if (start != null && end != null) return workLabel(start, end)
        }
        val group = groupEntries[runId].orEmpty()
        val start = startBoundary[runId] ?: group.firstOrNull()?.let(::entryStart)
        val end = listOfNotNull(finalByRun[runId]?.let(::entryEnd), group.lastOrNull()?.let(::entryEnd)).maxOrNull()
        return workLabel(start, end)
    }

    // T3 folds a turn into one row that also hides settled work after the final reply, per entry: failed trailing items stay
    // visible. Standalone kinds keep their own rows, as in T3, where they are not fold-group work (plans, handoffs, resource
    // cards, notices, notifications) or always failures (errors); approval and input requests never become activities here.
    fun trailing(index: Int, entry: ConversationEntry) = index > (entry.runId?.let { terminalIndex[it] } ?: Int.MAX_VALUE)
    val result = mutableListOf<ConversationEntry>()
    var pending = mutableListOf<ConversationEntry>()
    var failedPending = mutableListOf<ConversationEntry>()
    val parts = mutableMapOf<String, Int>()
    val trailingByRun = linkedMapOf<String, MutableList<ConversationEntry>>()
    fun flush() {
        if (pending.isEmpty()) return
        val runId = pending.first().runId!!
        val part = parts[runId] ?: 0
        parts[runId] = part + 1
        result += ConversationEntry.Work(runId, pending.toList(), label(runId), part)
        pending = mutableListOf()
    }
    fun flushFailed() {
        if (failedPending.isEmpty()) return
        val items = failedPending.toList()
        val runId = items.first().runId!!
        val firstKey = items.first().key
        result += ConversationEntry.Work(
            runId = runId,
            entries = items,
            label = failedWorkLabel(items),
            keyOverride = "run-failed-work:$runId:$firstKey",
        )
        failedPending = mutableListOf()
    }
    fun appendFailedRunActivities(entry: ConversationEntry.Activities) {
        val runId = entry.runId ?: return
        if (entry.containsActiveSubagent()) {
            flushFailed()
            result += entry
            return
        }
        val completedChunk = mutableListOf<ToolActivity>()
        val visibleChunk = mutableListOf<ToolActivity>()
        fun emitCompleted() {
            if (completedChunk.isEmpty()) return
            if (failedPending.isNotEmpty() && failedPending.first().runId != runId) flushFailed()
            failedPending += ConversationEntry.Activities(completedChunk.toList())
            completedChunk.clear()
        }
        fun emitVisible() {
            if (visibleChunk.isEmpty()) return
            flushFailed()
            result += ConversationEntry.Activities(visibleChunk.toList())
            visibleChunk.clear()
        }
        for (activity in entry.activities) {
            if (activity.isCompletedToolInFailedRun()) {
                emitVisible()
                completedChunk += activity
            } else {
                emitCompleted()
                visibleChunk += activity
            }
        }
        emitCompleted()
        emitVisible()
    }
    for ((index, entry) in entries.withIndex()) {
        if (hidden(entry)) {
            flushFailed()
            if (trailing(index, entry)) {
                flush()
                val (failed, settled) = (entry as? ConversationEntry.Activities)?.activities.orEmpty().partition { it.displayFailure }
                if (entry !is ConversationEntry.Activities) trailingByRun.getOrPut(entry.runId!!) { mutableListOf() } += entry
                if (settled.isNotEmpty()) trailingByRun.getOrPut(entry.runId!!) { mutableListOf() } += ConversationEntry.Activities(settled)
                if (failed.isNotEmpty()) result += ConversationEntry.Activities(failed)
                continue
            }
            if (pending.isNotEmpty() && pending.first().runId != entry.runId) flush()
            pending += entry
        } else if (entry is ConversationEntry.Activities && entry.runId in failedFoldable) {
            flush()
            appendFailedRunActivities(entry)
        } else {
            flush()
            flushFailed()
            result += entry
        }
    }
    flush()
    flushFailed()
    for ((runId, trailingEntries) in trailingByRun) {
        // The last fold of the turn sits right before its reply, so trailing work extends it and split rows stay apart.
        val last = result.indexOfLast { it is ConversationEntry.Work && it.runId == runId }
        if (last >= 0) {
            val work = result[last] as ConversationEntry.Work
            result[last] = work.copy(entries = work.entries + trailingEntries)
        } else {
            // No earlier fold: T3 anchors the row at the turn's first entry after its prompt.
            val anchor = result.indexOfFirst { it.runId == runId && !(it is ConversationEntry.Message && it.message.role == "user") }
            val work = ConversationEntry.Work(runId, trailingEntries, label(runId))
            if (anchor >= 0) result.add(anchor, work) else result += work
        }
    }
    // A run split by a render or standalone entry labels each row from its own entries.
    val splitRuns = result.filterIsInstance<ConversationEntry.Work>()
        .filter { it.keyOverride == null }
        .groupingBy { it.runId }.eachCount().filterValues { it > 1 }.keys
    if (splitRuns.isEmpty()) return result
    return result.map { entry ->
        if (entry is ConversationEntry.Work && entry.keyOverride == null && entry.runId in splitRuns) {
            // lastEnd falls back to a start time, so a row with no real end would read "Worked for 1ms": show no duration instead.
            val start = firstStart(entry.entries)
            val end = lastEnd(entry.entries)
            entry.copy(label = if (start != null && end != null && end > start) workLabel(start, end) else "Worked")
        } else entry
    }
}

private val liveRunStatuses = setOf("preparing", "starting", "running", "waiting")
internal val steerIntents = setOf("steer", "promoted_queued_to_steer")

/** T3 `latestUnheldRun` skips a run that a steer cancelled before it started. */
private fun outlivedBeforeStart(run: ConversationRun, runs: List<ConversationRun>): Boolean {
    if (run.status != "cancelled" || !run.startedAt.isNullOrBlank()) return false
    val cancelledAt = timelineInstant(run.completedAt) ?: return false
    return runs.any { earlier ->
        (earlier.ordinal ?: 0) < (run.ordinal ?: 0) && earlier.status != "queued" &&
            (timelineInstant(earlier.completedAt)?.let { it >= cancelledAt } ?: true)
    }
}

/** T3 shared/orchestrationTiming `formatDuration`, including its rounding at unit boundaries ("1m 0s"). */
internal fun workDuration(milliseconds: Long): String {
    if (milliseconds < 0) return "0ms"
    val ms = milliseconds
    if (ms < 1000) return "${ms.coerceAtLeast(1)}ms"
    if (ms < 10000) return "${(ms / 100.0).roundToLong() / 10.0}".removeSuffix(".0") + "s"
    val total = (ms / 1000.0).roundToLong()
    if (total < 60) return "${total}s"
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val seconds = total % 60
    return buildList {
        if (hours > 0) add("${hours}h")
        if (minutes > 0) add("${minutes}m")
        if (seconds > 0 || minutes > 0) add("${seconds}s")
    }.joinToString(" ")
}
