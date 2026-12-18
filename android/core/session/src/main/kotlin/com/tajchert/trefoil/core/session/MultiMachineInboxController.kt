package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.EnvironmentRoute
import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.InboxMachineSnapshot
import com.tajchert.trefoil.core.model.RouteKind
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.SshHostKey
import com.tajchert.trefoil.core.model.candidateRoutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Opened short-lived SSH tunnel endpoint for manual inbox refresh. */
data class InboxSshEndpoint(
    val baseUrl: String,
    val close: () -> Unit,
)

/**
 * Pure JVM cross-machine Inbox coordinator shared by Android (`TrefoilViewModel`) and Desktop (`DesktopAppModel`).
 *
 * Performance guarantees:
 * 1. First render reads only local [ShellCacheStore] + live [ClientState] (0 network).
 * 2. Automatic refreshes run ONLY while the Inbox screen is visible (`setVisible(true)`),
 *    throttled to >= 60s per machine, concurrency <= 2, and strictly skip SSH machines.
 * 3. Each refresh opens a short-lived [T3Client], fetches one shell snapshot, persists it back
 *    to [ShellCacheStore], and immediately disconnects/closes.
 * 4. SSH machines refresh only on explicit user click (`refreshMachine(envId)`).
 */
class MultiMachineInboxController(
    private val scope: CoroutineScope,
    private val shellCache: ShellCacheStore,
    private val createShortClient: (CoroutineScope) -> T3Client,
    private val readHostKeys: suspend () -> List<SshHostKey> = { emptyList() },
    private val openSshTunnel: (suspend (SavedEnvironment, List<SshHostKey>) -> InboxSshEndpoint)? = null,
    private val onRefreshCurrent: () -> Unit = {},
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val resolveRoutes: (SavedEnvironment) -> List<EnvironmentRoute> = { it.candidateRoutes() },
) {
    private val lock = Any()
    private val refreshSemaphore = Semaphore(INBOX_MAX_CONCURRENT_REFRESHES)

    private var savedEnvironments: List<SavedEnvironment> = emptyList()
    private var liveState: ClientState = ClientState()
    private var lastLiveProjection: LiveInboxProjection? = null
    private var lastLiveSyncedAtMillis: Long? = null
    private var lastLiveEnvironmentId: String? = null
    private var visible: Boolean = false
    private var scopedMachineIds: Set<String> = emptySet()

    private data class LiveInboxProjection(
        val environmentId: String?,
        val environmentName: String?,
        val connection: ConnectionStatus,
        val shellLive: Boolean,
        val shellLoaded: Boolean,
        val busy: Boolean,
        val error: String?,
        val projects: List<com.tajchert.trefoil.core.model.Project>,
        val threads: List<com.tajchert.trefoil.core.model.ThreadSummary>,
    )

    private fun ClientState.toInboxProjection(): LiveInboxProjection = LiveInboxProjection(
        environmentId = environment?.id,
        environmentName = environment?.name,
        connection = connection,
        shellLive = shellLive,
        shellLoaded = shellLoaded,
        busy = busy,
        error = error,
        projects = projects,
        threads = threads,
    )

    private val cachedShells = mutableMapOf<String, CachedShell>()
    private val lastAttemptAt = mutableMapOf<String, Long>()
    private val refreshingIds = mutableSetOf<String>()
    private val machineErrors = mutableMapOf<String, String>()
    private val activeRefreshJobs = mutableMapOf<String, Job>()
    private var cacheLoadJob: Job? = null
    private var snapshotSeq = 0L
    private var publishedSeq = 0L

    private val _result = MutableStateFlow(InboxAggregationResult())
    val result: StateFlow<InboxAggregationResult> = _result.asStateFlow()

    private val _isRefreshingAny = MutableStateFlow(false)
    val isRefreshingAny: StateFlow<Boolean> = _isRefreshingAny.asStateFlow()

    /** Feeds the latest live [ClientState] into the inbox (current machine stays real-time). */
    fun onClientState(state: ClientState) {
        val nextProjection = state.toInboxProjection()
        val changed = synchronized(lock) {
            liveState = state
            if (lastLiveProjection == nextProjection) {
                false
            } else {
                lastLiveProjection = nextProjection
                true
            }
        }
        if (changed) {
            recompute()
        }
    }

    /** Feeds the saved machines list and warms their local [ShellCacheStore] entries with 0 network. */
    fun onEnvironmentsChanged(environments: List<SavedEnvironment>) {
        val validIds = environments.mapTo(HashSet()) { it.id }
        val toCancel = mutableListOf<Job>()
        val scopeRefreshTargets = mutableListOf<SavedEnvironment>()
        synchronized(lock) {
            savedEnvironments = environments
            cachedShells.keys.retainAll(validIds)
            lastAttemptAt.keys.retainAll(validIds)
            machineErrors.keys.retainAll(validIds)
            activeRefreshJobs.entries.removeAll { (id, job) ->
                if (id !in validIds) {
                    toCancel += job
                    refreshingIds.remove(id)
                    true
                } else {
                    false
                }
            }
            val currentId = liveState.environment?.id
            val now = clockMillis()
            if (visible || scopedMachineIds.any { it != currentId && it in validIds }) {
                for (env in environments) {
                    if (!visible && env.id !in scopedMachineIds) continue
                    if (shouldAutoRefreshInboxMachine(
                            isCurrent = env.id == currentId,
                            isSsh = env.ssh != null,
                            lastAttemptAtMillis = lastAttemptAt[env.id],
                            nowMillis = now,
                        )
                    ) {
                        scopeRefreshTargets += env
                    }
                }
            }
        }
        toCancel.forEach { it.cancel() }
        recompute()
        loadCachesFromDisk(environments)
        scopeRefreshTargets.forEach { env -> launchShortRefresh(env, manual = false) }
    }

    /** Called by InboxScreen's DisposableEffect; triggers throttled auto-refresh only while visible. */
    fun setVisible(isVisible: Boolean) {
        val toCancel = mutableListOf<Job>()
        val targets = mutableListOf<SavedEnvironment>()
        val keepScopeActive: Boolean
        synchronized(lock) {
            if (visible == isVisible) return
            visible = isVisible
            val currentId = liveState.environment?.id
            keepScopeActive = scopedMachineIds.any { it != currentId && savedEnvironments.any { env -> env.id == it } }
            if (!isVisible && !keepScopeActive) {
                toCancel += activeRefreshJobs.values
                activeRefreshJobs.clear()
                refreshingIds.clear()
            } else if (isVisible) {
                val now = clockMillis()
                for (env in savedEnvironments) {
                    if (shouldAutoRefreshInboxMachine(
                            isCurrent = env.id == currentId,
                            isSsh = env.ssh != null,
                            lastAttemptAtMillis = lastAttemptAt[env.id],
                            nowMillis = now,
                        )
                    ) {
                        targets += env
                    }
                }
            }
        }
        toCancel.forEach { it.cancel() }
        if (!isVisible) {
            recompute()
            return
        }
        recompute(refreshLiveTimestamp = true)
        // Re-read disk caches first (fast, 0 network) in case another session updated them.
        loadCachesFromDisk(synchronized(lock) { savedEnvironments })
        targets.forEach { env -> launchShortRefresh(env, manual = false) }
    }

    /**
     * Configures the multi-machine scope selected in the main thread list.
     * When non-current machines are included, loads their disk caches immediately and performs
     * throttled background shell refreshes (skipping SSH unless triggered manually).
     */
    fun setScopedMachineIds(ids: Set<String>) {
        val toCancel = mutableListOf<Job>()
        val targets = mutableListOf<SavedEnvironment>()
        val shouldLoadCaches: Boolean
        synchronized(lock) {
            if (scopedMachineIds == ids) return
            scopedMachineIds = ids
            val currentId = liveState.environment?.id
            val now = clockMillis()
            val activeIds = if (visible) savedEnvironments.mapTo(HashSet()) { it.id } else ids
            activeRefreshJobs.entries.removeAll { (envId, job) ->
                if (envId !in activeIds) {
                    toCancel += job
                    refreshingIds.remove(envId)
                    true
                } else {
                    false
                }
            }
            shouldLoadCaches = ids.any { it != currentId }
            if (shouldLoadCaches) {
                for (env in savedEnvironments) {
                    if (env.id !in ids) continue
                    if (shouldAutoRefreshInboxMachine(
                            isCurrent = env.id == currentId,
                            isSsh = env.ssh != null,
                            lastAttemptAtMillis = lastAttemptAt[env.id],
                            nowMillis = now,
                        )
                    ) {
                        targets += env
                    }
                }
            }
        }
        toCancel.forEach { it.cancel() }
        recompute()
        if (shouldLoadCaches) {
            loadCachesFromDisk(synchronized(lock) { savedEnvironments })
            targets.forEach { env -> launchShortRefresh(env, manual = false) }
        }
    }

    /** Manually refreshes a specific set of scoped machines (used by pull-to-refresh in multi-machine list). */
    fun refreshMachines(environmentIds: Set<String>, includeSsh: Boolean = false) {
        val currentId: String?
        val targets: List<SavedEnvironment>
        synchronized(lock) {
            currentId = liveState.environment?.id
            targets = savedEnvironments.filter { env ->
                env.id in environmentIds && env.id != currentId && (includeSsh || env.ssh == null)
            }
        }
        if (currentId != null && (environmentIds.isEmpty() || currentId in environmentIds)) {
            onRefreshCurrent()
        }
        targets.forEach { env -> launchShortRefresh(env, manual = true) }
    }

    /** Manually refreshes one specific machine (supports SSH machines as well). */
    fun refreshMachine(environmentId: String) {
        val currentId: String?
        val env: SavedEnvironment?
        synchronized(lock) {
            currentId = liveState.environment?.id
            env = savedEnvironments.firstOrNull { it.id == environmentId }
        }
        if (environmentId == currentId) {
            onRefreshCurrent()
            return
        }
        if (env != null) {
            launchShortRefresh(env, manual = true)
        }
    }

    /**
     * Manual "Refresh all" action: refreshes the current machine and all non-SSH saved machines
     * (respecting concurrency <= 2). SSH machines remain manual per-card to avoid unwanted tunnel churn.
     */
    fun refreshAll() {
        val currentId: String?
        val nonSshOthers: List<SavedEnvironment>
        synchronized(lock) {
            currentId = liveState.environment?.id
            nonSshOthers = savedEnvironments.filter { it.id != currentId && it.ssh == null }
        }
        if (currentId != null) {
            onRefreshCurrent()
        }
        nonSshOthers.forEach { env -> launchShortRefresh(env, manual = true) }
    }

    fun close() {
        val jobs = synchronized(lock) {
            visible = false
            val all = activeRefreshJobs.values.toList() + listOfNotNull(cacheLoadJob)
            activeRefreshJobs.clear()
            refreshingIds.clear()
            cacheLoadJob = null
            all
        }
        jobs.forEach { it.cancel() }
    }

    private fun loadCachesFromDisk(environments: List<SavedEnvironment>) {
        val oldJob: Job?
        val nextJob = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            val loaded = mutableMapOf<String, CachedShell>()
            for (env in environments) {
                val cached = try {
                    shellCache.read(env.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (cached != null) loaded[env.id] = cached
            }
            synchronized(lock) {
                val validIds = savedEnvironments.mapTo(HashSet()) { it.id }
                for ((id, shell) in loaded) {
                    if (id !in validIds) continue
                    val existing = cachedShells[id]
                    if (existing == null || shell.savedAtMillis >= existing.savedAtMillis) {
                        cachedShells[id] = shell
                    }
                }
            }
            recompute()
        }
        synchronized(lock) {
            oldJob = cacheLoadJob
            cacheLoadJob = nextJob
        }
        oldJob?.cancel()
        nextJob.start()
    }

    private fun launchShortRefresh(environment: SavedEnvironment, manual: Boolean) {
        val job = synchronized(lock) {
            if (activeRefreshJobs[environment.id]?.isActive == true) return
            if (!manual && !visible && environment.id !in scopedMachineIds) return
            if (savedEnvironments.none { it.id == environment.id }) return
            val now = clockMillis()
            if (!manual && !shouldAutoRefreshInboxMachine(
                    isCurrent = environment.id == liveState.environment?.id,
                    isSsh = environment.ssh != null,
                    lastAttemptAtMillis = lastAttemptAt[environment.id],
                    nowMillis = now,
                )
            ) {
                return
            }
            lastAttemptAt[environment.id] = now
            refreshingIds += environment.id
            machineErrors.remove(environment.id)
            scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                try {
                    refreshSemaphore.withPermit {
                        fetchOneMachineShell(environment)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    synchronized(lock) {
                        if (savedEnvironments.any { it.id == environment.id }) {
                            machineErrors[environment.id] = e.message?.take(120) ?: "Refresh failed"
                        }
                    }
                } finally {
                    val self = coroutineContext[Job]
                    synchronized(lock) {
                        if (activeRefreshJobs[environment.id] === self) {
                            activeRefreshJobs.remove(environment.id)
                            refreshingIds.remove(environment.id)
                        } else if (activeRefreshJobs[environment.id]?.isActive != true) {
                            refreshingIds.remove(environment.id)
                        }
                    }
                    recompute()
                }
            }.also { activeRefreshJobs[environment.id] = it }
        }
        recompute()
        job.start()
    }

    private suspend fun fetchOneMachineShell(environment: SavedEnvironment) {
        val plan = resolveRoutes(environment)
        val cached = if (environment.ssh == null) {
            val directRoutes = plan.filter { it.kind != RouteKind.Ssh }
            fetchShellOverDirectRoutes(environment, directRoutes)
        } else {
            val sshIndex = plan.indexOfFirst { it.kind == RouteKind.Ssh }
            val beforeSsh = if (sshIndex >= 0) {
                plan.subList(0, sshIndex).filter { it.kind != RouteKind.Ssh }
            } else {
                plan.filter { it.kind != RouteKind.Ssh }
            }
            val afterSsh = if (sshIndex >= 0 && sshIndex + 1 < plan.size) {
                plan.subList(sshIndex + 1, plan.size).filter { it.kind != RouteKind.Ssh }
            } else {
                emptyList()
            }
            val attempts = buildList<suspend () -> CachedShell> {
                if (beforeSsh.isNotEmpty()) {
                    add { fetchShellOverDirectRoutes(environment, beforeSsh) }
                }
                add { fetchShellOverSsh(environment) }
                if (afterSsh.isNotEmpty()) {
                    add { fetchShellOverDirectRoutes(environment, afterSsh) }
                }
            }
            var result: CachedShell? = null
            var lastError: Exception? = null
            for (attempt in attempts) {
                try {
                    result = attempt()
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
            }
            result ?: throw (lastError ?: IllegalStateException("Could not connect"))
        }

        // Verify the environment is still saved before persisting to disk or memory.
        val stillSavedBeforeWrite = synchronized(lock) { savedEnvironments.any { it.id == environment.id } }
        if (!stillSavedBeforeWrite) return

        // Persist updated shell snapshot back to local encrypted cache.
        val ticket = shellCache.ticket(environment.id)
        try {
            shellCache.write(cached, ticket)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        synchronized(lock) {
            if (savedEnvironments.any { it.id == environment.id }) {
                cachedShells[environment.id] = cached
                machineErrors.remove(environment.id)
                lastAttemptAt[environment.id] = cached.savedAtMillis
            }
        }
    }

    private suspend fun fetchShellOverDirectRoutes(
        environment: SavedEnvironment,
        routes: List<EnvironmentRoute>,
    ): CachedShell = runShortClientAttempt(environment) { client ->
        if (routes.isNotEmpty()) {
            client.connect(environment, routes)
        } else {
            client.connect(environment)
        }
    }

    private suspend fun fetchShellOverSsh(environment: SavedEnvironment): CachedShell {
        val opener = openSshTunnel
            ?: throw IllegalStateException("SSH manual refresh is unavailable on this platform.")
        val keys = readHostKeys()
        val opened = withTimeout(SSH_CONNECT_TIMEOUT_MS) { opener(environment, keys) }
        try {
            val endpointEnv = environment.copy(baseUrl = opened.baseUrl)
            return runShortClientAttempt(environment) { client ->
                client.connect(endpointEnv)
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { opened.close() }
            }
        }
    }

    private suspend fun runShortClientAttempt(
        environment: SavedEnvironment,
        connectAction: suspend (T3Client) -> Unit,
    ): CachedShell {
        val connectionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = createShortClient(connectionScope)
        try {
            withTimeout(CONNECT_TIMEOUT_MS) {
                connectAction(client)
                val finalState = client.state.first {
                    it.connection == ConnectionStatus.Connected ||
                        it.connection == ConnectionStatus.Disconnected ||
                        it.connection == ConnectionStatus.Error
                }
                if (finalState.connection != ConnectionStatus.Connected) {
                    throw IllegalStateException(finalState.error ?: "Could not connect")
                }
            }

            withTimeout(REFRESH_TIMEOUT_MS) {
                client.refreshThreads()
            }

            val now = clockMillis()
            val snapshotState = client.state.value
            return client.shellCacheEntry(environment.id, now) ?: CachedShell(
                environmentId = environment.id,
                projects = snapshotState.projects,
                threads = snapshotState.threads,
                cursor = null,
                savedAtMillis = now,
            )
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    client.disconnect()
                } catch (_: Exception) {
                } finally {
                    runCatching { client.close() }
                    connectionScope.cancel()
                }
            }
        }
    }

    private fun recompute(refreshLiveTimestamp: Boolean = false) {
        val seq: Long
        val snapshots: List<InboxMachineSnapshot>
        val anyRefreshing: Boolean
        val now = clockMillis()
        synchronized(lock) {
            seq = ++snapshotSeq
            val state = liveState
            val currentEnv = state.environment
            val machines = buildList {
                addAll(savedEnvironments)
                if (currentEnv != null && none { it.id == currentEnv.id }) {
                    add(0, currentEnv)
                }
            }
            if (currentEnv?.id != lastLiveEnvironmentId) {
                lastLiveEnvironmentId = currentEnv?.id
                lastLiveSyncedAtMillis = null
            }
            snapshots = machines.map { env ->
                val isCurrent = env.id == currentEnv?.id
                val cached = cachedShells[env.id]
                if (isCurrent) {
                    val live = state.connection == ConnectionStatus.Connected && (state.shellLive || state.shellLoaded)
                    val projects = if (state.projects.isNotEmpty() || state.shellLoaded) state.projects else cached?.projects.orEmpty()
                    val threads = if (state.threads.isNotEmpty() || state.shellLoaded) state.threads else cached?.threads.orEmpty()
                    val syncedAt = if (live) {
                        if (visible || refreshLiveTimestamp || lastLiveSyncedAtMillis == null) {
                            lastLiveSyncedAtMillis = now
                        }
                        lastLiveSyncedAtMillis
                    } else {
                        lastLiveSyncedAtMillis = null
                        cached?.savedAtMillis
                    }
                    InboxMachineSnapshot(
                        environmentId = env.id,
                        environmentName = env.name,
                        isCurrent = true,
                        isSsh = env.ssh != null,
                        projects = projects,
                        threads = threads,
                        syncedAtMillis = syncedAt,
                        isLive = live,
                        isRefreshing = state.busy || state.connection == ConnectionStatus.Connecting || state.connection == ConnectionStatus.Reconnecting,
                        errorMessage = state.error,
                    )
                } else {
                    InboxMachineSnapshot(
                        environmentId = env.id,
                        environmentName = env.name,
                        isCurrent = false,
                        isSsh = env.ssh != null,
                        projects = cached?.projects.orEmpty(),
                        threads = cached?.threads.orEmpty(),
                        syncedAtMillis = cached?.savedAtMillis,
                        isLive = false,
                        isRefreshing = env.id in refreshingIds,
                        errorMessage = machineErrors[env.id],
                    )
                }
            }
            anyRefreshing = refreshingIds.isNotEmpty()
        }
        val aggregated = aggregateInbox(snapshots, nowMillis = now)
        synchronized(lock) {
            if (seq > publishedSeq) {
                publishedSeq = seq
                _isRefreshingAny.value = anyRefreshing
                _result.value = aggregated
            }
        }
    }

    companion object {
        private const val SSH_CONNECT_TIMEOUT_MS = 20_000L
        private const val CONNECT_TIMEOUT_MS = 18_000L
        private const val REFRESH_TIMEOUT_MS = 12_000L
    }
}
