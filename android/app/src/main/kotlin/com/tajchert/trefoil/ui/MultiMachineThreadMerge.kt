package com.tajchert.trefoil.ui

import androidx.compose.runtime.Immutable
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.InboxMachineSnapshot
import com.tajchert.trefoil.core.model.InboxMachineStatus
import com.tajchert.trefoil.core.model.InboxMachineSyncState
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadGroup
import com.tajchert.trefoil.core.model.ThreadGroupRow
import com.tajchert.trefoil.core.model.ThreadSummary
import java.util.IdentityHashMap
import java.util.Locale

private const val SCOPED_KEY_SEPARATOR = "\u0000"

private val stableProvidersLock = Any()

private class CachedMachineProviders(
    val rawRef: List<ProviderInstance>,
    val stable: List<ProviderInstance>,
)

private val stableProvidersCache = HashMap<String, CachedMachineProviders>()

internal fun cachedStableProvidersForChrome(
    environmentId: String,
    providers: List<ProviderInstance>,
): List<ProviderInstance> {
    if (providers.isEmpty()) return emptyList()
    synchronized(stableProvidersLock) {
        val hit = stableProvidersCache[environmentId]
        if (hit != null && hit.rawRef === providers) return hit.stable
        val computed = stableProvidersForChrome(providers)
        if (stableProvidersCache.size > 32) stableProvidersCache.clear()
        stableProvidersCache[environmentId] = CachedMachineProviders(providers, computed)
        return computed
    }
}

internal fun scopedKey(environmentId: String, localId: String): String =
    "$environmentId$SCOPED_KEY_SEPARATOR$localId"

/**
 * Resolves the active set of machine IDs to show in the main thread list.
 * Drops forgotten/removed environments and falls back to [currentEnvironmentId] when empty.
 */
internal fun resolveEffectiveScopedMachineIds(
    savedEnvironments: List<SavedEnvironment>,
    currentEnvironmentId: String?,
    storedScopedIds: Set<String>,
): Set<String> {
    val validIds = buildSet {
        savedEnvironments.forEach { add(it.id) }
        if (currentEnvironmentId != null) add(currentEnvironmentId)
    }
    val filtered = storedScopedIds.filterTo(LinkedHashSet()) { it in validIds }
    if (filtered.isNotEmpty()) return filtered
    return currentEnvironmentId?.let(::setOf).orEmpty()
}

/**
 * True when the main thread list is displaying sessions from more than one machine, or from a
 * machine other than the currently connected primary machine.
 */
internal fun isMultiMachineScopeActive(
    effectiveScopeIds: Set<String>,
    currentEnvironmentId: String?,
): Boolean = effectiveScopeIds.size > 1 ||
    (effectiveScopeIds.isNotEmpty() && effectiveScopeIds.any { it != currentEnvironmentId })

/** Toggles one machine in the multi-machine scope while keeping at least one machine selected. */
internal fun toggleScopedMachineId(
    currentScopeIds: Set<String>,
    targetEnvironmentId: String,
    fallbackEnvironmentId: String?,
): Set<String> {
    val next = LinkedHashSet(currentScopeIds)
    if (targetEnvironmentId in next) {
        if (next.size <= 1) return next // Never leave the thread list completely unscoped.
        next.remove(targetEnvironmentId)
    } else {
        next.add(targetEnvironmentId)
    }
    if (next.isEmpty() && fallbackEnvironmentId != null) {
        next.add(fallbackEnvironmentId)
    }
    return next
}

/** Formats the header pill title for single-machine vs multi-machine scopes (aligned with T3 Code). */
internal fun formatMachineScopePillTitle(
    effectiveScopeIds: Set<String>,
    savedEnvironments: List<SavedEnvironment>,
    currentEnvironment: SavedEnvironment?,
    compact: Boolean = false,
): String {
    if (effectiveScopeIds.isEmpty()) {
        return currentEnvironment?.name ?: l10n("Machines", "设备")
    }
    val envById = savedEnvironments.associateBy { it.id }
    val selectedEnvs = effectiveScopeIds.mapNotNull { id ->
        envById[id] ?: currentEnvironment?.takeIf { it.id == id }
    }
    if (selectedEnvs.isEmpty()) {
        return currentEnvironment?.name ?: l10n("Machines", "设备")
    }
    if (selectedEnvs.size == 1) {
        return selectedEnvs.first().name
    }
    val allSavedSelected = savedEnvironments.size > 1 && savedEnvironments.all { it.id in effectiveScopeIds }
    if (allSavedSelected) {
        return if (compact) {
            l10n("All (${selectedEnvs.size})", "全部 ${selectedEnvs.size} 台")
        } else {
            l10n("All machines (${selectedEnvs.size})", "全部设备 (${selectedEnvs.size})")
        }
    }
    val primary = selectedEnvs.firstOrNull { it.id == currentEnvironment?.id } ?: selectedEnvs.first()
    val extra = selectedEnvs.size - 1
    return "${primary.name} +$extra"
}

/** A single thread row paired with its owning machine metadata for multi-machine aggregation. */
@Immutable
internal data class ScopedThreadEntry(
    val environmentId: String,
    val environmentName: String,
    val isCurrentMachine: Boolean,
    val isSsh: Boolean,
    val syncState: InboxMachineSyncState,
    val thread: ThreadSummary,
    val project: Project?,
    val providers: List<ProviderInstance> = emptyList(),
) {
    val stableKey: String get() = scopedKey(environmentId, thread.id)
    val scopedProjectKey: String get() = scopedKey(environmentId, thread.projectId)
}

/** Project filter option scoped to its machine, disambiguating duplicate names across machines. */
@Immutable
internal data class ScopedProjectChoice(
    val key: String,
    val environmentId: String,
    val environmentName: String,
    val project: Project,
    val displayLabel: String,
)

/** One grouped shelf/section of merged multi-machine threads. */
@Immutable
internal data class ScopedThreadSection(
    val title: String,
    val entries: List<ScopedThreadEntry>,
    val folded: Boolean = false,
)

/** Full aggregated view model produced for multi-machine thread list rendering. */
@Immutable
internal data class MultiMachineMergedList(
    val sections: List<ScopedThreadSection>,
    val counts: Map<ThreadFilter, Int>,
    val projects: List<ScopedProjectChoice>,
    val scopedMachines: List<InboxMachineStatus>,
    val totalListedCount: Int,
    val anyRefreshing: Boolean,
)

/**
 * Merges live primary-machine threads with cached/synced snapshots of every other selected machine,
 * preserving single-machine shelf rules (`Pinned`, `Needs you`, `Working`, `Recent`, `Snoozed`,
 * `Settled`, `Archived`) while preventing any cross-machine thread/project/group ID collisions.
 */
internal fun mergeMultiMachineThreads(
    currentSlice: ThreadListStateSlice,
    effectiveScopeIds: Set<String>,
    savedEnvironments: List<SavedEnvironment>,
    aggregation: InboxAggregationResult,
    selectedProjectKey: String?,
    query: String,
    filter: ThreadFilter,
    nowMillis: Long,
    currentRefreshing: Boolean = false,
    parseEpoch: (String?) -> Long? = ::parsedTimestamp,
): MultiMachineMergedList = mergeMultiMachineThreads(
    currentEnvironment = currentSlice.environment,
    currentConnection = currentSlice.connection,
    currentShellLive = currentSlice.shellLive,
    currentShellLoaded = currentSlice.shellLoaded,
    currentProjects = currentSlice.projects,
    currentThreads = currentSlice.threads,
    currentRowProviders = currentSlice.rowProviders,
    effectiveScopeIds = effectiveScopeIds,
    savedEnvironments = savedEnvironments,
    aggregation = aggregation,
    selectedProjectKey = selectedProjectKey,
    query = query,
    filter = filter,
    nowMillis = nowMillis,
    currentRefreshing = currentRefreshing,
    currentSyncing = threadListSyncing(currentSlice, currentRefreshing),
    parseEpoch = parseEpoch,
)

/**
 * Narrow-dependency overload avoiding capturing the entire [ThreadListStateSlice] (such as hostPressure,
 * olderSettled, or archived state) inside Compose remember/cache keys.
 */
internal fun mergeMultiMachineThreads(
    currentEnvironment: SavedEnvironment?,
    currentConnection: ConnectionStatus,
    currentShellLive: Boolean,
    currentShellLoaded: Boolean,
    currentProjects: List<Project>,
    currentThreads: List<ThreadSummary>,
    currentRowProviders: List<ProviderInstance>,
    effectiveScopeIds: Set<String>,
    savedEnvironments: List<SavedEnvironment>,
    aggregation: InboxAggregationResult,
    selectedProjectKey: String?,
    query: String,
    filter: ThreadFilter,
    nowMillis: Long,
    currentRefreshing: Boolean = false,
    currentSyncing: Boolean = false,
    preferCurrentMachine: Boolean = true,
    resolveShelves: ((List<ThreadSummary>) -> List<ThreadShelf>)? = null,
    parseEpoch: (String?) -> Long? = ::parsedTimestamp,
): MultiMachineMergedList {
    val currentEnvId = currentEnvironment?.id
    val snapshotById = aggregation.snapshots.associateBy { it.environmentId }
    val statusById = aggregation.machines.associateBy { it.environmentId }
    val savedById = savedEnvironments.associateBy { it.id }

    val orderedIds = buildSet {
        if (preferCurrentMachine && currentEnvId != null && currentEnvId in effectiveScopeIds) add(currentEnvId)
        for (env in savedEnvironments) if (env.id in effectiveScopeIds) add(env.id)
        addAll(effectiveScopeIds)
    }

    val allEntries = ArrayList<ScopedThreadEntry>()
    val rawProjects = ArrayList<Triple<String, String, Project>>()
    val scopedStatuses = ArrayList<InboxMachineStatus>(orderedIds.size)

    for (envId in orderedIds) {
        val isCurrent = envId == currentEnvId
        val saved = savedById[envId] ?: currentEnvironment?.takeIf { it.id == envId }
        val snap: InboxMachineSnapshot? = snapshotById[envId]
        val status: InboxMachineStatus? = statusById[envId]
        val envName = saved?.name ?: snap?.environmentName ?: status?.environmentName ?: envId
        val isSsh = saved?.ssh != null || snap?.isSsh == true || status?.isSsh == true
        val syncState = when {
            isCurrent && (currentRefreshing || currentSyncing) ->
                InboxMachineSyncState.Refreshing
            isCurrent && currentConnection == ConnectionStatus.Connected && (currentShellLive || currentShellLoaded) ->
                InboxMachineSyncState.Live
            isCurrent && currentConnection == ConnectionStatus.Error ->
                InboxMachineSyncState.Error
            isCurrent ->
                InboxMachineSyncState.Cached
            status != null -> status.syncState
            snap?.isRefreshing == true -> InboxMachineSyncState.Refreshing
            snap?.errorMessage != null -> InboxMachineSyncState.Error
            else -> InboxMachineSyncState.Cached
        }

        val machineProjects: List<Project> = if (isCurrent) {
            if (currentProjects.isNotEmpty() || currentShellLoaded) currentProjects
            else snap?.projects.orEmpty()
        } else {
            snap?.projects.orEmpty()
        }
        val machineThreads: List<ThreadSummary> = if (isCurrent) {
            if (currentThreads.isNotEmpty() || currentShellLoaded) currentThreads
            else snap?.threads.orEmpty()
        } else {
            snap?.threads.orEmpty()
        }

        val projectsById = machineProjects.associateBy { it.id }
        for (project in machineProjects) {
            rawProjects += Triple(envId, envName, project)
        }

        val machineProviders = if (isCurrent) {
            currentRowProviders
        } else {
            cachedStableProvidersForChrome(envId, snap?.providers.orEmpty())
        }
        // Run top-level normalization strictly within each machine so subagent/side-chat parent links never cross machines.
        val normalized = threadListRows(machineThreads, envId)
        for (thread in normalized) {
            allEntries += ScopedThreadEntry(
                environmentId = envId,
                environmentName = envName,
                isCurrentMachine = isCurrent,
                isSsh = isSsh,
                syncState = syncState,
                thread = thread,
                project = projectsById[thread.projectId],
                providers = machineProviders,
            )
        }

        scopedStatuses += status?.copy(syncState = syncState, isCurrent = isCurrent) ?: InboxMachineStatus(
            environmentId = envId,
            environmentName = envName,
            isCurrent = isCurrent,
            isSsh = isSsh,
            syncState = syncState,
            entryCount = normalized.size,
            needsYouCount = normalized.count(::threadNeedsYou),
            lastSyncedAtMillis = snap?.syncedAtMillis,
            errorMessage = snap?.errorMessage,
        )
    }

    // Disambiguate projects with identical titles across different machines (mirrors T3 Code's cross-environment badges).
    val titleCounts = HashMap<String, Int>()
    for ((_, _, project) in rawProjects) {
        val norm = project.title.trim().lowercase(Locale.ROOT)
        titleCounts[norm] = (titleCounts[norm] ?: 0) + 1
    }
    val projectChoices = rawProjects.map { (envId, envName, project) ->
        val norm = project.title.trim().lowercase(Locale.ROOT)
        val label = if ((titleCounts[norm] ?: 0) > 1) "${project.title} · $envName" else project.title
        ScopedProjectChoice(
            key = scopedKey(envId, project.id),
            environmentId = envId,
            environmentName = envName,
            project = project,
            displayLabel = label,
        )
    }

    val inProject = if (selectedProjectKey == null) {
        allEntries
    } else {
        allEntries.filter { it.scopedProjectKey == selectedProjectKey }
    }

    val trimmedQuery = query.trim()
    val filtered = if (trimmedQuery.isEmpty()) {
        inProject
    } else {
        inProject.filter { entry ->
            entry.thread.title.contains(trimmedQuery, ignoreCase = true) ||
                entry.thread.latestMessage.contains(trimmedQuery, ignoreCase = true) ||
                entry.project?.title?.contains(trimmedQuery, ignoreCase = true) == true ||
                entry.thread.branch?.contains(trimmedQuery, ignoreCase = true) == true ||
                entry.environmentName.contains(trimmedQuery, ignoreCase = true)
        }
    }

    // Build proxy ThreadSummary objects with machine-scoped IDs & group IDs so existing shelf/section/count logic
    // stays 100% shared without cross-machine collisions.
    val entryByProxyId = HashMap<String, ScopedThreadEntry>(filtered.size * 2)
    val proxyThreads = ArrayList<ThreadSummary>(filtered.size)
    for (entry in filtered) {
        val proxyId = scopedKey(entry.environmentId, entry.thread.id)
        if (proxyId in entryByProxyId) continue
        val scopedGroup: ThreadGroup? = entry.thread.group?.let { group ->
            group.copy(id = scopedKey(entry.environmentId, group.id))
        }
        val proxy = entry.thread.copy(id = proxyId, group = scopedGroup)
        entryByProxyId[proxyId] = entry
        proxyThreads += proxy
    }

    // Reuse the sort for unchanged scoped threads, but always bind them to the latest
    // per-machine status, permissions and selection through entryByProxyId below.
    val shelves = resolveShelves?.invoke(proxyThreads)
        ?: threadShelves(proxyThreads, nowMillis, alreadyNormalized = true, parseEpoch = parseEpoch)
    val rawSections = threadSections(shelves, filter)
    val counts = threadFilterCounts(shelves)
    val scopedSections = rawSections.mapNotNull { section ->
        val mapped = section.threads.mapNotNull { proxy -> entryByProxyId[proxy.id] }
        if (mapped.isEmpty()) null else ScopedThreadSection(section.title, mapped, section.folded)
    }

    return MultiMachineMergedList(
        sections = scopedSections,
        counts = counts,
        projects = projectChoices,
        scopedMachines = scopedStatuses,
        totalListedCount = allEntries.size,
        anyRefreshing = scopedStatuses.any { it.syncState == InboxMachineSyncState.Refreshing },
    )
}

/**
 * Computes visual group connector lines within a section while isolating thread group IDs by machine
 * so two machines with the same group ID never merge visually.
 */
internal fun scopedThreadGroupRows(entries: List<ScopedThreadEntry>): IdentityHashMap<ScopedThreadEntry, ThreadGroupRow> {
    val out = IdentityHashMap<ScopedThreadEntry, ThreadGroupRow>()
    if (entries.isEmpty()) return out
    var i = 0
    while (i < entries.size) {
        val entry = entries[i]
        val group = entry.thread.group
        if (group == null) {
            i++
            continue
        }
        val envId = entry.environmentId
        var j = i + 1
        while (j < entries.size && entries[j].environmentId == envId && entries[j].thread.group?.id == group.id) {
            j++
        }
        val runLen = j - i
        if (runLen >= 1) {
            val heading = if (group.name.isNotBlank()) "${group.name}  ·  $runLen" else null
            for (k in i until j) {
                out[entries[k]] = ThreadGroupRow(
                    groupId = group.id,
                    groupName = group.name,
                    memberCount = runLen,
                    icon = group.icon,
                    heading = if (k == i) heading else null,
                    isLast = k == j - 1,
                )
            }
        }
        i = j
    }
    return out
}
