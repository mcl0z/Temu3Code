package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.InboxMachineSnapshot
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.SshHostKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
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
) {
    private val lock = Any()
    private val refreshSemaphore = Semaphore(INBOX_MAX_CONCURRENT_REFRESHES)

    private var savedEnvironments: List<SavedEnvironment> = emptyList()
    private var liveState: ClientState = ClientState()
    private var visible: Boolean = false

    private val cachedShells = mutableMapOf<String, CachedShell>()
    private val lastAttemptAt = mutableMapOf<String, Long>()
    private val refreshingIds = mutableSetOf<String>()
    private val machineErrors = mutableMapOf<String, String>()
    private val activeRefreshJobs = mutableMapOf<String, Job>()
    private var cacheLoadJob: Job? = null

    private val _result = MutableStateFlow(InboxAggregationResult())
    val result: StateFlow<InboxAggregationResult> = _result.asStateFlow()

    private val _isRefreshingAny = MutableStateFlow(false)
    val isRefreshingAny: StateFlow<Boolean> = _isRefreshingAny.asStateFlow()

    /** Feeds the latest live [ClientState] into the inbox (current machine stays real-time). */
    fun onClientState(state: ClientState) {
        synchronized(lock) {
            liveState = state
        }
        recompute()
    }

    /** Feeds the saved machines list and warms their local [ShellCacheStore] entries with 0 network. */
    fun onEnvironmentsChanged(environments: List<SavedEnvironment>) {
        val validIds = environments.mapTo(HashSet()) { it.id }
        val toCancel = mutableListOf<Job>()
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
        }
        toCancel.forEach { it.cancel() }
        recompute()
        loadCachesFromDisk(environments)
    }

    /** Called by InboxScreen's DisposableEffect; triggers throttled auto-refresh only while visible. */
    fun setVisible(isVisible: Boolean) {
        val toCancel = mutableListOf<Job>()
        val targets = mutableListOf<SavedEnvironment>()
        synchronized(lock) {
            if (visible == isVisible) return
            visible = isVisible
            if (!isVisible) {
                toCancel += activeRefreshJobs.values
                activeRefreshJobs.clear()
                refreshingIds.clear()
            } else {
                val now = clockMillis()
                val currentId = liveState.environment?.id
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
        // Re-read disk caches first (fast, 0 network) in case another session updated them.
        loadCachesFromDisk(synchronized(lock) { savedEnvironments })
        targets.forEach { env -> launchShortRefresh(env, manual = false) }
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
        cacheLoadJob?.cancel()
        cacheLoadJob = scope.launch(Dispatchers.IO) {
            val loaded = mutableMapOf<String, CachedShell>()
            for (env in environments) {
                val cached = runCatching { shellCache.read(env.id) }.getOrNull()
                if (cached != null) loaded[env.id] = cached
            }
            synchronized(lock) {
                for ((id, shell) in loaded) {
                    val existing = cachedShells[id]
                    if (existing == null || shell.savedAtMillis >= existing.savedAtMillis) {
                        cachedShells[id] = shell
                    }
                }
            }
            recompute()
        }
    }

    private fun launchShortRefresh(environment: SavedEnvironment, manual: Boolean) {
        synchronized(lock) {
            if (activeRefreshJobs[environment.id]?.isActive == true) return
            if (!manual && !visible) return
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
        }
        recompute()

        val job = scope.launch(Dispatchers.IO) {
            try {
                refreshSemaphore.withPermit {
                    fetchOneMachineShell(environment)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(lock) {
                    machineErrors[environment.id] = e.message?.take(120) ?: "Refresh failed"
                }
            } finally {
                synchronized(lock) {
                    refreshingIds.remove(environment.id)
                    if (activeRefreshJobs[environment.id]?.isActive != true) {
                        activeRefreshJobs.remove(environment.id)
                    }
                }
                recompute()
            }
        }
        synchronized(lock) {
            activeRefreshJobs[environment.id] = job
        }
    }

    private suspend fun fetchOneMachineShell(environment: SavedEnvironment) {
        val connectionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = createShortClient(connectionScope)
        var sshEndpoint: InboxSshEndpoint? = null
        try {
            val endpointEnv = if (environment.ssh == null) {
                environment
            } else {
                val opener = openSshTunnel
                    ?: throw IllegalStateException("SSH manual refresh is unavailable on this platform.")
                val keys = readHostKeys()
                val opened = withTimeout(SSH_CONNECT_TIMEOUT_MS) { opener(environment, keys) }
                sshEndpoint = opened
                environment.copy(baseUrl = opened.baseUrl)
            }

            withTimeout(CONNECT_TIMEOUT_MS) {
                client.connect(endpointEnv)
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
            val cached = client.shellCacheEntry(environment.id, now) ?: CachedShell(
                environmentId = environment.id,
                projects = snapshotState.projects,
                threads = snapshotState.threads,
                cursor = null,
                savedAtMillis = now,
            )

            // Persist updated shell snapshot back to local encrypted cache.
            val ticket = shellCache.ticket(environment.id)
            runCatching { shellCache.write(cached, ticket) }

            synchronized(lock) {
                cachedShells[environment.id] = cached
                machineErrors.remove(environment.id)
                lastAttemptAt[environment.id] = now
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    client.disconnect()
                } catch (_: Exception) {
                } finally {
                    runCatching { client.close() }
                    runCatching { sshEndpoint?.close?.invoke() }
                    connectionScope.cancel()
                }
            }
        }
    }

    private fun recompute() {
        val snapshots: List<InboxMachineSnapshot>
        val anyRefreshing: Boolean
        synchronized(lock) {
            val state = liveState
            val currentEnv = state.environment
            val machines = buildList {
                addAll(savedEnvironments)
                if (currentEnv != null && none { it.id == currentEnv.id }) {
                    add(0, currentEnv)
                }
            }
            val now = clockMillis()
            snapshots = machines.map { env ->
                val isCurrent = env.id == currentEnv?.id
                val cached = cachedShells[env.id]
                if (isCurrent) {
                    val live = state.connection == ConnectionStatus.Connected && (state.shellLive || state.shellLoaded)
                    val projects = if (state.projects.isNotEmpty() || state.shellLoaded) state.projects else cached?.projects.orEmpty()
                    val threads = if (state.threads.isNotEmpty() || state.shellLoaded) state.threads else cached?.threads.orEmpty()
                    InboxMachineSnapshot(
                        environmentId = env.id,
                        environmentName = env.name,
                        isCurrent = true,
                        isSsh = env.ssh != null,
                        projects = projects,
                        threads = threads,
                        syncedAtMillis = if (live) now else cached?.savedAtMillis,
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
        _isRefreshingAny.value = anyRefreshing
        _result.value = aggregateInbox(snapshots, nowMillis = clockMillis())
    }

    companion object {
        private const val SSH_CONNECT_TIMEOUT_MS = 20_000L
        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val REFRESH_TIMEOUT_MS = 12_000L
    }
}
