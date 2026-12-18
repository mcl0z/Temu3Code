package com.tajchert.trefoil.core.model

/** Grouping buckets shown in the cross-machine Inbox screen. */
enum class InboxBucket {
    NeedsYou,
    Working,
    RecentlyCompleted,
}

/** Filter chips at the top of the Inbox screen. */
enum class InboxFilter {
    All,
    NeedsYou,
    Working,
    RecentlyCompleted,
}

/** Quick action label presented on the trailing edge of an inbox row. */
enum class InboxActionKind {
    Approve,
    Answer,
    Open,
}

/** Sync freshness of a single saved machine shown in the Inbox machine strip. */
enum class InboxMachineSyncState {
    Live,
    Synced,
    Cached,
    Refreshing,
    Error,
}

/**
 * Lightweight summary row for the cross-machine Inbox.
 * Intentionally carries no message bodies — only shell-level summary fields.
 */
data class InboxEntry(
    val environmentId: String,
    val environmentName: String,
    val threadId: String,
    val title: String,
    val projectName: String,
    val subtitle: String,
    val bucket: InboxBucket,
    val actionKind: InboxActionKind,
    val timestampMillis: Long,
    val workStartedAtMillis: Long? = null,
    val unread: Boolean = false,
    val isCached: Boolean = false,
    val cachedAtMillis: Long? = null,
    val isSsh: Boolean = false,
) {
    val stableKey: String get() = "$environmentId:$threadId"
}

/** Per-machine status card shown in the Inbox machine strip. */
data class InboxMachineStatus(
    val environmentId: String,
    val environmentName: String,
    val isCurrent: Boolean,
    val isSsh: Boolean,
    val syncState: InboxMachineSyncState,
    val entryCount: Int,
    val needsYouCount: Int,
    val lastSyncedAtMillis: Long?,
    val errorMessage: String? = null,
)

/** Raw per-machine shell input consumed by the pure inbox aggregator. */
data class InboxMachineSnapshot(
    val environmentId: String,
    val environmentName: String,
    val isCurrent: Boolean,
    val isSsh: Boolean,
    val projects: List<Project>,
    val threads: List<ThreadSummary>,
    val syncedAtMillis: Long?,
    val isLive: Boolean,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val providers: List<ProviderInstance> = emptyList(),
    val archivedThreads: List<ThreadSummary> = emptyList(),
    val archivedProjects: List<Project> = emptyList(),
    val archivedStatus: ArchivedLoadStatus = ArchivedLoadStatus.Idle,
    val archivedError: String? = null,
)

/** Aggregated cross-machine inbox state produced purely from machine shell snapshots. */
data class InboxAggregationResult(
    val entries: List<InboxEntry> = emptyList(),
    val machines: List<InboxMachineStatus> = emptyList(),
    val counts: Map<InboxFilter, Int> = emptyMap(),
    val snapshots: List<InboxMachineSnapshot> = emptyList(),
) {
    val totalNeedsYou: Int get() = counts[InboxFilter.NeedsYou] ?: 0
    val totalWorking: Int get() = counts[InboxFilter.Working] ?: 0
    val totalRecentlyCompleted: Int get() = counts[InboxFilter.RecentlyCompleted] ?: 0
    val totalAll: Int get() = counts[InboxFilter.All] ?: 0

    fun entriesFor(filter: InboxFilter, machineId: String? = null): List<InboxEntry> = entries.filter { entry ->
        (machineId == null || entry.environmentId == machineId) && when (filter) {
            InboxFilter.All -> true
            InboxFilter.NeedsYou -> entry.bucket == InboxBucket.NeedsYou
            InboxFilter.Working -> entry.bucket == InboxBucket.Working
            InboxFilter.RecentlyCompleted -> entry.bucket == InboxBucket.RecentlyCompleted
        }
    }
}
