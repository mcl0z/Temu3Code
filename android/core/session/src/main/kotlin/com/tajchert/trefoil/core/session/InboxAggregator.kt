package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.InboxActionKind
import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.InboxBucket
import com.tajchert.trefoil.core.model.InboxEntry
import com.tajchert.trefoil.core.model.InboxFilter
import com.tajchert.trefoil.core.model.InboxMachineSnapshot
import com.tajchert.trefoil.core.model.InboxMachineStatus
import com.tajchert.trefoil.core.model.InboxMachineSyncState
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.isProviderNativeSubagentThread
import com.tajchert.trefoil.core.model.movedThreadCopyIds
import java.time.Instant
import java.util.Locale

/** Default lookback window for the "Recently completed" inbox bucket (24 hours). */
const val INBOX_RECENT_WINDOW_MILLIS: Long = 24L * 60L * 60L * 1000L

/** Minimum interval between automatic short-lived refreshes for the same non-current machine. */
const val INBOX_AUTO_REFRESH_INTERVAL_MILLIS: Long = 60_000L

/** Maximum number of concurrent short-lived background inbox refreshes. */
const val INBOX_MAX_CONCURRENT_REFRESHES: Int = 2

/**
 * Decides whether a machine is eligible for an automatic refresh when the Inbox screen becomes visible.
 * - Current machine uses live `ClientState` directly (never spawns a duplicate connection).
 * - SSH machines never auto-refresh (only manual refresh on user click).
 * - Other machines are throttled to at most once every [minIntervalMillis] (default 60s).
 */
fun shouldAutoRefreshInboxMachine(
    isCurrent: Boolean,
    isSsh: Boolean,
    lastAttemptAtMillis: Long?,
    nowMillis: Long,
    minIntervalMillis: Long = INBOX_AUTO_REFRESH_INTERVAL_MILLIS,
): Boolean {
    if (isCurrent || isSsh) return false
    if (lastAttemptAtMillis == null) return true
    return (nowMillis - lastAttemptAtMillis) >= minIntervalMillis
}

/**
 * Pure aggregation, classification, deduplication, and sorting for the cross-machine Inbox.
 * Mirrors `ThreadListUi` / `ThreadAttention` membership rules so NeedsYou counts match the main shell.
 */
fun aggregateInbox(
    snapshots: List<InboxMachineSnapshot>,
    nowMillis: Long = System.currentTimeMillis(),
    recentWindowMillis: Long = INBOX_RECENT_WINDOW_MILLIS,
): InboxAggregationResult {
    if (snapshots.isEmpty()) {
        return InboxAggregationResult(
            counts = mapOf(
                InboxFilter.All to 0,
                InboxFilter.NeedsYou to 0,
                InboxFilter.Working to 0,
                InboxFilter.RecentlyCompleted to 0,
            ),
        )
    }

    // Deduplicate snapshots by environmentId, preferring live/current/newer snapshots.
    val uniqueSnapshots = LinkedHashMap<String, InboxMachineSnapshot>()
    for (snap in snapshots) {
        val existing = uniqueSnapshots[snap.environmentId]
        if (existing == null || snapshotOutranks(snap, existing)) {
            uniqueSnapshots[snap.environmentId] = snap
        }
    }

    val orderedSnapshots = uniqueSnapshots.values.sortedWith(
        compareByDescending<InboxMachineSnapshot> { it.isCurrent },
    )

    val allEntriesByKey = LinkedHashMap<String, InboxEntry>()
    val machineStatuses = mutableListOf<InboxMachineStatus>()
    val parsedCache = HashMap<String, Long?>()
    fun parseIso(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val cached = parsedCache[value]
        if (cached != null || parsedCache.containsKey(value)) return cached
        val parsed = runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
        parsedCache[value] = parsed
        return parsed
    }

    for (snap in orderedSnapshots) {
        val projectTitles = snap.projects.associate { it.id to it.title }
        val normalizedThreads = normalizeTopLevelThreads(snap.threads, snap.environmentId)
        val machineEntries = mutableListOf<InboxEntry>()

        for (thread in normalizedThreads) {
            val entry = classifyThreadForInbox(
                snapshot = snap,
                thread = thread,
                projectName = projectTitles[thread.projectId]?.takeIf { it.isNotBlank() }.orEmpty(),
                nowMillis = nowMillis,
                recentWindowMillis = recentWindowMillis,
                parseIso = ::parseIso,
            ) ?: continue

            val existing = allEntriesByKey[entry.stableKey]
            if (existing == null || entryOutranks(entry, existing)) {
                allEntriesByKey[entry.stableKey] = entry
            }
            machineEntries += entry
        }

        val syncedAt = snap.syncedAtMillis
        val syncState = when {
            snap.isRefreshing -> InboxMachineSyncState.Refreshing
            snap.isLive -> InboxMachineSyncState.Live
            snap.errorMessage != null -> InboxMachineSyncState.Error
            syncedAt != null && !snap.isSsh && (nowMillis - syncedAt) < INBOX_AUTO_REFRESH_INTERVAL_MILLIS * 2 ->
                InboxMachineSyncState.Synced
            else -> InboxMachineSyncState.Cached
        }

        machineStatuses += InboxMachineStatus(
            environmentId = snap.environmentId,
            environmentName = snap.environmentName,
            isCurrent = snap.isCurrent,
            isSsh = snap.isSsh,
            syncState = syncState,
            entryCount = machineEntries.size,
            needsYouCount = machineEntries.count { it.bucket == InboxBucket.NeedsYou },
            lastSyncedAtMillis = snap.syncedAtMillis,
            errorMessage = snap.errorMessage,
        )
    }

    val sortedEntries = allEntriesByKey.values.sortedWith(
        compareBy<InboxEntry> { it.bucket.ordinal }
            .thenByDescending { it.timestampMillis }
            .thenBy { it.environmentId }
            .thenBy { it.threadId },
    )

    val needsYouCount = sortedEntries.count { it.bucket == InboxBucket.NeedsYou }
    val workingCount = sortedEntries.count { it.bucket == InboxBucket.Working }
    val recentCount = sortedEntries.count { it.bucket == InboxBucket.RecentlyCompleted }

    return InboxAggregationResult(
        entries = sortedEntries,
        machines = machineStatuses,
        counts = mapOf(
            InboxFilter.All to sortedEntries.size,
            InboxFilter.NeedsYou to needsYouCount,
            InboxFilter.Working to workingCount,
            InboxFilter.RecentlyCompleted to recentCount,
        ),
        snapshots = orderedSnapshots,
    )
}

private fun snapshotOutranks(candidate: InboxMachineSnapshot, existing: InboxMachineSnapshot): Boolean {
    if (candidate.isCurrent != existing.isCurrent) return candidate.isCurrent
    if (candidate.isLive != existing.isLive) return candidate.isLive
    val candTime = candidate.syncedAtMillis ?: Long.MIN_VALUE
    val existTime = existing.syncedAtMillis ?: Long.MIN_VALUE
    return candTime >= existTime
}

private fun entryOutranks(candidate: InboxEntry, existing: InboxEntry): Boolean {
    if (candidate.isCached != existing.isCached) return !candidate.isCached
    return candidate.timestampMillis >= existing.timestampMillis
}

private val LIVE_SUBAGENT_STATUSES = setOf("preparing", "starting", "running", "waiting")
private val ACTIVE_RUN_STATUSES_INBOX = setOf("preparing", "queued", "starting", "running", "waiting")
private val WORKING_THREAD_STATUSES = setOf("preparing", "queued", "starting", "running", "waiting", "working", "streaming")
private val WAITING_INPUT_STATUSES = setOf("waiting_for_input", "awaiting_input")
private val FAILED_THREAD_STATUSES = setOf("failed", "error")

/**
 * Mirrors `ThreadListUi.threadListRows`: removes deleted threads, subagents, side chats, workflow steps,
 * and handoff moved copies, while bubbling child pending approval/input/background-user-action requests up to parent threads.
 */
private fun normalizeTopLevelThreads(threads: List<ThreadSummary>, environmentId: String): List<ThreadSummary> {
    val active = threads.filter { !it.archived && it.archivedAt == null && it.deletedAt == null }
    val byId = active.associateBy { it.id }
    val childRequests = mutableMapOf<String, String>()
    fun flag(id: String, kind: String) {
        if (childRequests[id] != "approval") childRequests[id] = kind
    }

    active.forEach { child ->
        val parentId = child.parentThreadId ?: return@forEach
        val ownRequest = child.pendingRequestKind?.takeIf { it != "auth_refresh" }?.let {
            if (it == "user_input") "user_input" else "approval"
        }
        if (child.sideChat) {
            val request = ownRequest ?: if (child.backgroundWorkNeedsUserAction) "user_input" else null
            if (request != null) flag(parentId, request)
            return@forEach
        }
        if (child.relationshipToParent != "subagent" || child.isProviderNativeSubagentThread()) {
            return@forEach
        }
        val live = if (child.activityRunStatusPresent) {
            child.activityRunStatus != null
        } else {
            child.status in LIVE_SUBAGENT_STATUSES
        }
        val liveRequest = if (live) ownRequest else null
        val request = liveRequest ?: if (child.backgroundWorkNeedsUserAction) "user_input" else null
        val rollsUp = when (request) {
            "approval" -> true
            "user_input" -> child.pendingRequestUserOnly || child.backgroundWorkNeedsUserAction
            else -> false
        }
        if (request == null || !rollsUp) return@forEach
        var parent: String? = parentId
        val seen = mutableSetOf(child.id)
        while (parent != null && seen.add(parent)) {
            flag(parent, request)
            val row = byId[parent]
            parent = if (row?.relationshipToParent == "subagent" || row?.sideChat == true) row.parentThreadId else null
        }
    }

    val movedCopies = movedThreadCopyIds(threads, environmentId)
    return threads
        .asSequence()
        .filter { it.deletedAt == null && !it.archived && it.archivedAt == null }
        .filter { it.relationshipToParent != "subagent" && !it.sideChat && !it.workflowStep && it.id !in movedCopies }
        .distinctBy { it.id }
        .map { row ->
            val childReq = childRequests[row.id] ?: row.pendingChildRequestKind
            if (childReq == row.pendingChildRequestKind) row else row.copy(pendingChildRequestKind = childReq)
        }
        .toList()
}

private fun classifyThreadForInbox(
    snapshot: InboxMachineSnapshot,
    thread: ThreadSummary,
    projectName: String,
    nowMillis: Long,
    recentWindowMillis: Long,
    parseIso: (String?) -> Long? = ::parseIsoMillis,
): InboxEntry? {
    val settled = thread.settledOverride == "settled"
    val snoozed = isThreadSnoozed(thread, nowMillis, parseIso)
    val needsYouKind = resolveNeedsYouKind(thread)

    if (!settled && !snoozed && needsYouKind != null) {
        val actionKind = when (needsYouKind) {
            NeedsYouKind.Approval -> InboxActionKind.Approve
            NeedsYouKind.Input -> InboxActionKind.Answer
            NeedsYouKind.Plan, NeedsYouKind.Other -> InboxActionKind.Open
        }
        val ts = firstPositiveTimestamp(
            parseIso,
            thread.pendingRequestCreatedAt,
            thread.backgroundWorkUserActionAt,
            thread.updatedAt,
            thread.latestRunCompletedAt,
            thread.latestRunRequestedAt,
            thread.createdAt,
        )
        return InboxEntry(
            environmentId = snapshot.environmentId,
            environmentName = snapshot.environmentName,
            threadId = thread.id,
            title = thread.title,
            projectName = projectName,
            subtitle = thread.latestMessage.trim().take(120),
            bucket = InboxBucket.NeedsYou,
            actionKind = actionKind,
            timestampMillis = ts,
            unread = true,
            isCached = !snapshot.isLive,
            cachedAtMillis = snapshot.syncedAtMillis,
            isSsh = snapshot.isSsh,
        )
    }

    if (!settled && !snoozed && isThreadWorking(thread)) {
        val workStarted = firstPositiveTimestampOrNull(
            parseIso,
            thread.activityRunStartedAt,
            thread.latestRunStartedAt,
            thread.latestRunRequestedAt,
        )
        val ts = workStarted ?: firstPositiveTimestamp(
            parseIso,
            thread.latestUserAuthoredMessageAt,
            thread.updatedAt,
            thread.createdAt,
        )
        return InboxEntry(
            environmentId = snapshot.environmentId,
            environmentName = snapshot.environmentName,
            threadId = thread.id,
            title = thread.title,
            projectName = projectName,
            subtitle = thread.latestMessage.trim().take(120),
            bucket = InboxBucket.Working,
            actionKind = InboxActionKind.Open,
            timestampMillis = ts,
            workStartedAtMillis = workStarted,
            unread = false,
            isCached = !snapshot.isLive,
            cachedAtMillis = snapshot.syncedAtMillis,
            isSsh = snapshot.isSsh,
        )
    }

    // Recently completed: completed or updated within the last 24h (excluding snoozed).
    if (!snoozed) {
        val completedAt = firstPositiveTimestampOrNull(
            parseIso,
            thread.latestRunCompletedAt,
            thread.updatedAt,
            thread.latestUserMessageAt,
            thread.createdAt,
        )
        if (completedAt != null && (nowMillis - completedAt) in 0L..recentWindowMillis) {
            return InboxEntry(
                environmentId = snapshot.environmentId,
                environmentName = snapshot.environmentName,
                threadId = thread.id,
                title = thread.title,
                projectName = projectName,
                subtitle = thread.latestMessage.trim().take(120),
                bucket = InboxBucket.RecentlyCompleted,
                actionKind = InboxActionKind.Open,
                timestampMillis = completedAt,
                unread = !settled,
                isCached = !snapshot.isLive,
                cachedAtMillis = snapshot.syncedAtMillis,
                isSsh = snapshot.isSsh,
            )
        }
    }

    return null
}

private enum class NeedsYouKind { Approval, Input, Plan, Other }

private fun resolveNeedsYouKind(thread: ThreadSummary): NeedsYouKind? {
    val own = thread.pendingRequestKind?.takeIf { it != "auth_refresh" }?.lowercase(Locale.ROOT)
    val child = thread.pendingChildRequestKind?.takeIf { it != "auth_refresh" }?.lowercase(Locale.ROOT)
    val status = (if (thread.completionHeldBackgroundWork && thread.status != "failed") "idle" else thread.activityRunStatus ?: thread.status)
        .lowercase(Locale.ROOT)
    val terminalRun = thread.latestRunId != null &&
        thread.status !in ACTIVE_RUN_STATUSES_INBOX &&
        thread.activeRunId != thread.latestRunId

    return when {
        own != null && (own == "user_input" || own.contains("input")) -> NeedsYouKind.Input
        own != null && own.contains("approval") -> NeedsYouKind.Approval
        own != null -> NeedsYouKind.Other
        thread.backgroundWorkNeedsUserAction -> NeedsYouKind.Input
        child != null && (child == "user_input" || child.contains("input")) -> NeedsYouKind.Input
        child != null && child.contains("approval") -> NeedsYouKind.Approval
        child != null -> NeedsYouKind.Other
        status.contains("approval") -> NeedsYouKind.Approval
        status in WAITING_INPUT_STATUSES -> NeedsYouKind.Input
        thread.interactionMode == "plan" && thread.hasActionableProposedPlan && terminalRun -> NeedsYouKind.Plan
        else -> null
    }
}

private fun isThreadWorking(thread: ThreadSummary): Boolean {
    if (thread.pendingRequestKind != null && thread.pendingRequestKind != "auth_refresh" ||
        thread.backgroundWorkNeedsUserAction ||
        thread.pendingChildRequestKind != null
    ) {
        return false
    }
    val status = (if (thread.completionHeldBackgroundWork && thread.status != "failed") "idle" else thread.activityRunStatus ?: thread.status)
        .lowercase(Locale.ROOT)
    val active = status in WORKING_THREAD_STATUSES
    val idle = status == "idle" && (thread.latestRunId != null || thread.activeProviderThreadId != null || thread.completionHeldBackgroundWork)
    if (!active && !idle) return false
    val terminalRun = thread.latestRunId != null &&
        thread.status !in ACTIVE_RUN_STATUSES_INBOX &&
        thread.activeRunId != thread.latestRunId
    return !(thread.interactionMode == "plan" && thread.hasActionableProposedPlan && terminalRun)
}

private fun newestPendingUserInputAt(
    thread: ThreadSummary,
    parseIso: (String?) -> Long? = ::parseIsoMillis,
): Long? {
    var newest: Long? = null
    if (thread.pendingRequestKind == "user_input") {
        newest = parseIso(thread.pendingRequestCreatedAt) ?: return null
    }
    if (thread.backgroundWorkNeedsUserAction && thread.backgroundWorkUserActionAt != null) {
        val marked = parseIso(thread.backgroundWorkUserActionAt) ?: return null
        if (newest == null || marked > newest) newest = marked
    }
    return newest
}

private fun isThreadSnoozed(
    thread: ThreadSummary,
    nowMillis: Long,
    parseIso: (String?) -> Long? = ::parseIsoMillis,
): Boolean {
    val until = parseIso(thread.snoozedUntil) ?: return false
    if (until <= nowMillis) return false
    val request = thread.pendingRequestKind
    if (request != null && request != "user_input") return false
    if (request == "user_input" || thread.backgroundWorkNeedsUserAction) {
        val question = newestPendingUserInputAt(thread, parseIso)
        val snoozedAt = parseIso(thread.snoozedAt)
        if (question == null || snoozedAt == null || question > snoozedAt) return false
    }
    if (thread.pendingChildRequestKind != null || thread.pendingGuestMessageCount > 0) return false
    val runtimeStatus = if (thread.completionHeldBackgroundWork && thread.status != "failed") "idle" else thread.activityRunStatus ?: thread.status
    if (runtimeStatus in FAILED_THREAD_STATUSES) {
        val failed = if (thread.latestRunId != null && thread.status == "failed") parseIso(thread.latestRunCompletedAt) else parseIso(thread.updatedAt)
        val snoozedAt = parseIso(thread.snoozedAt)
        if (snoozedAt == null || (failed != null && failed > snoozedAt)) return false
    }
    return true
}

private fun parseIsoMillis(value: String?): Long? =
    value?.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

private fun firstPositiveTimestampOrNull(
    parseIso: (String?) -> Long?,
    vararg values: String?,
): Long? = values.firstNotNullOfOrNull { parseIso(it)?.takeIf { ms -> ms > 0L } }

private fun firstPositiveTimestamp(
    parseIso: (String?) -> Long?,
    vararg values: String?,
): Long = firstPositiveTimestampOrNull(parseIso, *values) ?: 0L
