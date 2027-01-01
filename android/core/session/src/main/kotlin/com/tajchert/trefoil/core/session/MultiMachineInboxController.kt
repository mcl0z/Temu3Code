package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ArchivedThreadsState
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectFailure
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.EnvironmentRoute
import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.InboxMachineSnapshot
import com.tajchert.trefoil.core.model.PairingException
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.RouteHints
import com.tajchert.trefoil.core.model.RouteKind
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.SshHostKey
import com.tajchert.trefoil.core.model.ThreadAction
import com.tajchert.trefoil.core.model.ThreadTarget
import com.tajchert.trefoil.core.model.TrefoilClient
import com.tajchert.trefoil.core.model.candidateRoutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Opened SSH tunnel endpoint whose lifetime can travel with a [LiveClientHandle]. */
data class InboxSshEndpoint(
    val baseUrl: String,
    val close: () -> Unit,
    val active: StateFlow<Boolean>? = null,
) {
    @Deprecated("Pass active explicitly so tunnel drops are observed.")
    constructor(baseUrl: String, close: () -> Unit) : this(baseUrl = baseUrl, close = close, active = null)
}

/**
 * Owns one persistent [T3Client] together with its dedicated child [CoroutineScope] and optional
 * SSH tunnel so a live connection can hot-swap seamlessly between the active foreground slot and
 * the background multi-machine connection pool without dropping its WebSocket or SSH tunnel.
 */
class LiveClientHandle(
    val client: T3Client,
    val scope: CoroutineScope,
    @Volatile var sshEndpoint: InboxSshEndpoint? = null,
) {
    fun closeSshOnly() {
        val tunnel = sshEndpoint
        sshEndpoint = null
        runCatching { tunnel?.close() }
    }

    fun close() {
        val tunnel = sshEndpoint
        sshEndpoint = null
        runCatching { client.close() }
        runCatching { tunnel?.close() }
        scope.cancel()
    }
}

/**
 * Pure JVM multi-environment connection pool & Inbox coordinator shared by Android
 * (`TrefoilViewModel`) and Desktop (`DesktopAppModel`), modeled after T3 Code's
 * `EnvironmentRegistry` + `EnvironmentShells`.
 *
 * Behavior:
 * 1. First render reads local [ShellCacheStore] + live [ClientState] immediately (0 network).
 * 2. Every non-current machine checked into [scopedMachineIds] maintains its own persistent live
 *    [T3Client] WebSocket session (up to [maxLivePooledMachines]), streaming real-time project &
 *    thread updates straight into the unified thread list with exponential backoff reconnect.
 * 3. Live sessions can move between the foreground active slot and this pool via
 *    [checkoutLiveSession] and [parkLiveSession] with zero reconnect / zero WebSocket drop.
 * 4. Non-scoped machines visible only on the standalone Inbox screen still use throttled short
 *    refreshes to save battery and bandwidth.
 */
class MultiMachineInboxController(
    private val scope: CoroutineScope,
    private val shellCache: ShellCacheStore,
    private val createShortClient: (CoroutineScope) -> T3Client,
    private val readHostKeys: suspend () -> List<SshHostKey> = { emptyList() },
    private val openSshTunnel: (suspend (SavedEnvironment, List<SshHostKey>) -> InboxSshEndpoint)? = null,
    private val canAutoConnectSsh: (SavedEnvironment, List<SshHostKey>) -> Boolean = { _, _ -> false },
    private val onRefreshCurrent: () -> Unit = {},
    private val onRouteHints: (RouteHints) -> Unit = {},
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val resolveRoutes: (SavedEnvironment) -> List<EnvironmentRoute> = { it.candidateRoutes() },
    private val maxLivePooledMachines: Int = MAX_LIVE_POOLED_MACHINES,
    private val isNetworkAvailable: () -> Boolean = { true },
    private val isAuthRejected: (String) -> Boolean = { false },
) {
    private val lock = Any()
    private val controllerJob = SupervisorJob(scope.coroutineContext[Job])
    private val controllerScope = CoroutineScope(scope.coroutineContext + controllerJob)
    @Volatile private var closed: Boolean = false
    private val refreshSemaphore = Semaphore(INBOX_MAX_CONCURRENT_REFRESHES)
    private val pooledConnectSemaphore = Semaphore(MAX_CONCURRENT_POOLED_CONNECTS)

    private var savedEnvironments: List<SavedEnvironment> = emptyList()
    private var liveState: ClientState = ClientState()
    private var currentManualRefreshing: Boolean = false
    private var lastLiveProjection: LiveInboxProjection? = null
    private var lastLiveProvidersRef: List<ProviderInstance>? = null
    private var lastLiveProviderVisualKeys: List<String> = emptyList()
    private var lastLiveSyncedAtMillis: Long? = null
    private var lastLiveEnvironmentId: String? = null
    private var visible: Boolean = false
    private var foregroundActive: Boolean = true
    private var scopedMachineIds: Set<String> = emptySet()
    @Volatile private var primaryTargetEnvironmentId: String? = null
    @Volatile private var primaryConnecting: Boolean = false
    @Volatile private var networkPaused: Boolean = false

    private fun canAttemptNetwork(): Boolean = !networkPaused && isNetworkAvailable()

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
        val providerVisualKeys: List<String>,
        val archived: ArchivedThreadsState,
    )

    private fun buildProviderVisualKeys(providers: List<ProviderInstance>): List<String> =
        if (providers.isEmpty()) emptyList()
        else providers.map { "${it.instanceId}|${it.driver}|${it.displayName}|${it.accentColor}|${it.enabled}" }

    private fun ClientState.toInboxProjection(
        cachedProvidersRef: List<ProviderInstance>?,
        cachedVisualKeys: List<String>,
    ): LiveInboxProjection = LiveInboxProjection(
        environmentId = environment?.id,
        environmentName = environment?.name,
        connection = connection,
        shellLive = shellLive,
        shellLoaded = shellLoaded,
        busy = busy,
        error = error,
        projects = projects,
        threads = threads,
        providerVisualKeys = if (providers === cachedProvidersRef) cachedVisualKeys else buildProviderVisualKeys(providers),
        archived = archived,
    )

    private class PooledLiveSession(
        val environmentId: String,
        @Volatile var environment: SavedEnvironment,
        val handle: LiveClientHandle,
        var collectorJob: Job? = null,
        var routeHintsJob: Job? = null,
        var supervisorJob: Job? = null,
        var wakeJob: Job? = null,
        val wakeChannel: Channel<Unit> = Channel(Channel.CONFLATED),
        @Volatile var lastProjection: LiveInboxProjection? = null,
        @Volatile var lastProvidersRef: List<ProviderInstance>? = null,
        @Volatile var lastProviderVisualKeys: List<String> = emptyList(),
        @Volatile var lastLiveSyncedAtMillis: Long? = null,
        @Volatile var lastCachePersistedAtMillis: Long = 0L,
        @Volatile var lastPersistedProjects: List<com.tajchert.trefoil.core.model.Project>? = null,
        @Volatile var lastPersistedThreads: List<com.tajchert.trefoil.core.model.ThreadSummary>? = null,
        @Volatile var lastPersistedCursor: CachedShellCursor? = null,
        @Volatile var lastWakeRefreshAtMillis: Long = 0L,
        @Volatile var connectingNow: Boolean = false,
        @Volatile var parkedForGate: Boolean = false,
        val checkedOut: AtomicBoolean = AtomicBoolean(false),
    ) {
        fun signalWake() {
            wakeChannel.trySend(Unit)
        }

        fun drainPendingWakes() {
            while (wakeChannel.tryReceive().isSuccess) {
                // Coalesce stale wakes before starting a fresh connect attempt.
            }
        }

        fun detachJobsOnly() {
            collectorJob?.cancel()
            routeHintsJob?.cancel()
            supervisorJob?.cancel()
            wakeJob?.cancel()
            wakeJob = null
            collectorJob = null
            routeHintsJob = null
            supervisorJob = null
        }

        fun closeAll() {
            detachJobsOnly()
            wakeChannel.close()
            handle.close()
        }
    }

    private val cachedShells = mutableMapOf<String, CachedShell>()
    private val lastAttemptAt = mutableMapOf<String, Long>()
    private val refreshingIds = mutableSetOf<String>()
    private val machineErrors = mutableMapOf<String, String>()
    private val activeRefreshJobs = mutableMapOf<String, Job>()
    private val liveSessions = LinkedHashMap<String, PooledLiveSession>()
    private var cacheLoadJob: Job? = null
    private var recomputeThrottleJob: Job? = null
    private val throttledRecomputeChannel = Channel<Unit>(Channel.CONFLATED)
    private val immediateRecomputeChannel = Channel<Unit>(Channel.CONFLATED)
    private var lastRecomputeAtMillis: Long = 0L
    private var pendingForegroundStream: Boolean = false
    private var pendingImmediateRecompute: Boolean = false
    private var snapshotSeq = 0L
    private var publishedSeq = 0L

    private val _result = MutableStateFlow(InboxAggregationResult())
    val result: StateFlow<InboxAggregationResult> = _result.asStateFlow()

    private val _isRefreshingAny = MutableStateFlow(false)
    val isRefreshingAny: StateFlow<Boolean> = _isRefreshingAny.asStateFlow()

    /** Feeds the latest foreground active [ClientState] into the controller (real-time). */
    fun onClientState(state: ClientState) {
        val cachedRef: List<ProviderInstance>?
        val cachedKeys: List<String>
        synchronized(lock) {
            cachedRef = lastLiveProvidersRef
            cachedKeys = lastLiveProviderVisualKeys
        }
        val nextProjection = state.toInboxProjection(cachedRef, cachedKeys)
        val changed: Boolean
        val streamDeltaOnly: Boolean
        val envIdChanged: Boolean
        synchronized(lock) {
            if (state.providers !== lastLiveProvidersRef) {
                lastLiveProvidersRef = state.providers
                lastLiveProviderVisualKeys = nextProjection.providerVisualKeys
            }
            val prevEnvId = liveState.environment?.id
            val prevProjection = lastLiveProjection
            envIdChanged = prevEnvId != state.environment?.id
            if (envIdChanged) rememberHandoffRowsLocked(liveState)
            liveState = state
            if (prevProjection == nextProjection) {
                changed = false
                streamDeltaOnly = false
            } else {
                lastLiveProjection = nextProjection
                changed = true
                streamDeltaOnly = isStreamingDeltaOnly(prevProjection, nextProjection)
            }
        }
        if (envIdChanged) {
            reconcileLivePool()
        }
        if (changed) {
            recomputeOrThrottle(streamDeltaOnly && !envIdChanged, isBackgroundMachine = false)
        }
    }

    // A pool checkout and the foreground publication are separate events. Keep
    // the last live rows through that gap, never restoring an older disk snapshot.
    private fun rememberHandoffRowsLocked(state: ClientState) {
        val id = state.environment?.id ?: return
        if (closed || !state.shellLive || id !in scopedMachineIds || savedEnvironments.none { it.id == id }) return
        cachedShells[id] = CachedShell(id, state.projects, state.threads, cursor = null, savedAtMillis = clockMillis())
    }

    private fun requiresNewTransport(old: SavedEnvironment, new: SavedEnvironment): Boolean =
        old.accessToken != new.accessToken ||
            old.tokenType != new.tokenType ||
            old.baseUrl != new.baseUrl ||
            !new.routes.containsAll(old.routes) ||
            old.ssh != new.ssh ||
            old.allowInsecureHttp != new.allowInsecureHttp

    /** Feeds the saved machines list, warms local caches (0 network), and reconciles live sessions. */
    fun onEnvironmentsChanged(environments: List<SavedEnvironment>) {
        val validIds = environments.mapTo(HashSet()) { it.id }
        val toCancel = mutableListOf<Job>()
        val toRecreate = mutableListOf<PooledLiveSession>()
        val toWake = mutableListOf<PooledLiveSession>()
        val inboxShortTargets = mutableListOf<SavedEnvironment>()
        synchronized(lock) {
            val previousById = savedEnvironments.associateBy { it.id }
            savedEnvironments = environments
            cachedShells.keys.retainAll(validIds)
            lastAttemptAt.keys.retainAll(validIds)
            machineErrors.keys.retainAll(validIds)
            for (env in environments) {
                val prevSaved = previousById[env.id]
                val pooled = liveSessions[env.id]
                val oldForCompare = pooled?.environment ?: prevSaved
                // Newly learned fallback addresses are for the next attempt. Keep a healthy
                // socket, but replace it on revoked routes, credentials or trust changes.
                val replace = oldForCompare != null && requiresNewTransport(oldForCompare, env)
                val configChanged = replace || (oldForCompare != null && oldForCompare.routes != env.routes)
                if (configChanged) {
                    machineErrors.remove(env.id)
                    lastAttemptAt.remove(env.id)
                }
                if (pooled != null) {
                    pooled.environment = env
                    if (configChanged) {
                        val st = pooled.handle.client.state.value
                        if (st.connection == ConnectionStatus.Connected || pooled.connectingNow) {
                            if (replace) {
                                liveSessions.remove(env.id)
                                toRecreate += pooled
                            }
                        } else {
                            pooled.parkedForGate = false
                            toWake += pooled
                        }
                    }
                }
            }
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
            if (visible) {
                for (env in environments) {
                    if (env.id in scopedMachineIds) continue
                    if (shouldAutoRefreshInboxMachine(
                            isCurrent = env.id == currentId,
                            isSsh = env.ssh != null,
                            lastAttemptAtMillis = lastAttemptAt[env.id],
                            nowMillis = now,
                        )
                    ) {
                        inboxShortTargets += env
                    }
                }
            }
        }
        toCancel.forEach { it.cancel() }
        toRecreate.forEach { closeSessionAsync(it) }
        toWake.forEach { it.signalWake() }
        reconcileLivePool()
        recompute()
        loadCachesFromDisk(environments)
        inboxShortTargets.forEach { env -> launchShortRefresh(env, manual = false) }
    }

    /** Called by InboxScreen's DisposableEffect; triggers throttled short refreshes for non-pooled machines. */
    fun setVisible(isVisible: Boolean) {
        val toCancel = mutableListOf<Job>()
        val targets = mutableListOf<SavedEnvironment>()
        synchronized(lock) {
            if (visible == isVisible) return
            visible = isVisible
            val currentId = liveState.environment?.id
            if (!isVisible) {
                activeRefreshJobs.entries.removeAll { (envId, job) ->
                    if (envId !in scopedMachineIds) {
                        toCancel += job
                        refreshingIds.remove(envId)
                        true
                    } else {
                        false
                    }
                }
            } else {
                val now = clockMillis()
                for (env in savedEnvironments) {
                    if (env.id in liveSessions) continue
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
        loadCachesFromDisk(synchronized(lock) { savedEnvironments })
        targets.forEach { env -> launchShortRefresh(env, manual = false) }
    }

    /**
     * Configures the multi-machine scope selected in the main thread list.
     * Immediately establishes persistent live WebSocket sessions for every scoped non-current
     * machine (mirroring T3 Code's multi-environment sidebar) and tears down sessions removed from
     * the scope.
     */
    fun setScopedMachineIds(ids: Set<String>) {
        val toCancel = mutableListOf<Job>()
        val shouldLoadCaches: Boolean
        synchronized(lock) {
            if (scopedMachineIds == ids) return
            scopedMachineIds = ids
            val currentId = liveState.environment?.id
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
        }
        toCancel.forEach { it.cancel() }
        reconcileLivePool()
        recompute()
        if (shouldLoadCaches) {
            loadCachesFromDisk(synchronized(lock) { savedEnvironments })
        }
    }

    /**
     * Atomically checks out a pooled persistent [LiveClientHandle] for [environmentId] so the
     * foreground view model can promote it to the active slot with 0ms handshake and 0 disconnect.
     * When [requireConnected] is true, only an already-[ConnectionStatus.Connected] and idle
     * (`!connectingNow`) session is checked out; otherwise returns null without disturbing it.
     */
    fun checkoutLiveSession(environmentId: String, requireConnected: Boolean = false): LiveClientHandle? {
        val removed = synchronized(lock) {
            val candidate = liveSessions[environmentId] ?: return null
            if (requireConnected &&
                (candidate.handle.client.state.value.connection != ConnectionStatus.Connected || candidate.connectingNow)
            ) {
                return null
            }
            rememberHandoffRowsLocked(candidate.handle.client.state.value)
            candidate.checkedOut.set(true)
            liveSessions.remove(environmentId)
        } ?: return null
        removed.detachJobsOnly()
        removed.handle.client.enableThreadPrefetch = true
        removed.handle.client.setBackgroundPoolMode(false)
        return removed.handle
    }

    /**
     * Parks the previously-active [handle] back into the persistent pool when switching to another
     * machine so its WebSocket & SSH tunnel stay continuously connected and keep pushing real-time
     * list updates. If [environment] is no longer scoped/saved or the app is not in foreground,
     * closes [handle] cleanly.
     */
    fun parkLiveSession(environment: SavedEnvironment, handle: LiveClientHandle) {
        val shouldPool: Boolean
        val displaced: PooledLiveSession?
        val created: PooledLiveSession?
        synchronized(lock) {
            val saved = savedEnvironments.firstOrNull { it.id == environment.id }
            val envIsScoped = environment.id in scopedMachineIds
            val withinCapacity = environment.id in liveSessions || liveSessions.size < maxLivePooledMachines
            shouldPool = !closed && foregroundActive && saved != null && envIsScoped && withinCapacity
            if (shouldPool) {
                displaced = liveSessions.remove(environment.id)
                handle.client.enableThreadPrefetch = false
                handle.client.setBackgroundPoolMode(true)
                handle.client.setAppForeground(false)
                val now = clockMillis()
                val st = handle.client.state.value
                val initialProjection = st.toInboxProjection(null, emptyList())
                val session = PooledLiveSession(
                    environmentId = environment.id,
                    // Use the current vault routes for future retries, never a live SSH loopback address.
                    environment = saved,
                    handle = handle,
                    lastProjection = initialProjection,
                    lastProvidersRef = st.providers,
                    lastProviderVisualKeys = initialProjection.providerVisualKeys,
                    lastLiveSyncedAtMillis = if (st.connection == ConnectionStatus.Connected) now else null,
                )
                liveSessions[environment.id] = session
                machineErrors.remove(environment.id)
                created = session
            } else {
                displaced = null
                created = null
            }
        }
        if (displaced != null) {
            closeSessionAsync(displaced)
        }
        if (created != null) {
            attachPooledSessionJobs(created, connectImmediately = false)
            recompute()
        } else {
            closeHandleAsync(handle)
        }
    }

    /** Returns the latest live [ClientState] snapshot of a pooled machine if currently connected. */
    fun pooledClientState(environmentId: String): ClientState? =
        synchronized(lock) { liveSessions[environmentId]?.handle?.client?.state?.value }

    /** Pauses background live pooled sessions when the app goes idle in background, and resumes on foreground. */
    fun setForegroundActive(active: Boolean) {
        val changed = synchronized(lock) {
            if (foregroundActive == active) false else {
                foregroundActive = active
                true
            }
        }
        // A short background stay may never have disabled the pool, but the network
        // callback may have paused it while the activity was away.
        if (active && (changed || networkPaused)) wakeLiveSessions()
        if (!changed) return
        if (!active) reconcileLivePool()
        recompute()
    }

    /** Records the foreground primary target/pending environment ID so the pool never connects to it. */
    fun setPrimaryTargetEnvironment(environmentId: String?) {
        val changed = synchronized(lock) {
            if (primaryTargetEnvironmentId == environmentId) false else {
                primaryTargetEnvironmentId = environmentId
                true
            }
        }
        if (changed) {
            reconcileLivePool()
        }
    }

    /** Pauses new background pool connection attempts while the primary connection handshake is in flight. */
    fun setPrimaryConnecting(connecting: Boolean) {
        val changed = synchronized(lock) {
            if (primaryConnecting == connecting) false else {
                primaryConnecting = connecting
                true
            }
        }
        if (!changed || connecting) return
        reconcileLivePool()
        if (canAttemptNetwork()) {
            val parked = synchronized(lock) { liveSessions.values.filter { it.parkedForGate } }
            for (session in parked) {
                if (!isAuthRejected(session.environmentId)) {
                    session.parkedForGate = false
                    session.signalWake()
                }
            }
        }
    }

    /** Pauses background pool reconnect spinning while the device has no usable default network. */
    fun onNetworkLost() {
        synchronized(lock) {
            networkPaused = true
        }
    }

    /** Wakes all pooled live sessions on foreground resume or network recovery. */
    fun wakeLiveSessions() {
        val sessions = synchronized(lock) {
            if (closed || !foregroundActive || !isNetworkAvailable()) return
            networkPaused = false
            liveSessions.values.toList()
        }
        // A scope may have been selected while offline. Only probe pre-existing sockets.
        reconcileLivePool()
        val canConnect = canAttemptNetwork() && !primaryConnecting
        val now = clockMillis()
        for (session in sessions) {
            val st = session.handle.client.state.value
            if (st.connection == ConnectionStatus.Connected) {
                val job = synchronized(lock) {
                    if (liveSessions[session.environmentId] !== session ||
                        now - session.lastWakeRefreshAtMillis < WAKE_REFRESH_MIN_INTERVAL_MS ||
                        session.wakeJob?.isActive == true
                    ) return@synchronized null
                    session.lastWakeRefreshAtMillis = now
                    controllerScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                        val alive = runCatching { session.handle.client.verifyResumedLink(3_500L) }.getOrDefault(false)
                        if (alive && !session.checkedOut.get() && synchronized(lock) { liveSessions[session.environmentId] === session }) {
                            runCatching { session.handle.client.resyncThreads() }
                        }
                    }.also { session.wakeJob = it }
                }
                job?.start()
            } else if (canConnect && !session.connectingNow && !isAuthRejected(session.environmentId)) {
                synchronized(lock) {
                    if (liveSessions[session.environmentId] === session) machineErrors.remove(session.environmentId)
                }
                session.parkedForGate = false
                session.signalWake()
            }
        }
    }

    /** Loads archived threads on demand for every live pooled machine (used by multi-machine list & Settings). */
    fun loadArchivedForLivePool(force: Boolean = false) {
        val sessions = synchronized(lock) { if (closed) emptyList() else liveSessions.values.toList() }
        for (session in sessions) {
            val st = session.handle.client.state.value
            if (st.connection == ConnectionStatus.Connected && st.shellLive) {
                controllerScope.launch(Dispatchers.IO) {
                    runCatching { session.handle.client.loadArchivedThreads(force) }
                }
            }
        }
    }

    /** Executes an archive/unarchive/delete action directly against a pooled live machine without swapping focus. */
    suspend fun threadActionOnPooled(target: ThreadTarget, action: ThreadAction, value: String? = null): Boolean {
        val session = synchronized(lock) { liveSessions[target.environmentId] } ?: return false
        session.handle.client.threadAction(target, action, value)
        return true
    }

    fun onCurrentRefreshingChanged(refreshing: Boolean) {
        val changed = synchronized(lock) {
            if (currentManualRefreshing == refreshing) false
            else {
                currentManualRefreshing = refreshing
                true
            }
        }
        if (changed) recompute()
    }

    /** Manually refreshes a specific set of scoped machines (pull-to-refresh in multi-machine list). */
    fun refreshMachines(environmentIds: Set<String>, includeSsh: Boolean = false) {
        val currentId: String?
        val pooledTargets = mutableListOf<PooledLiveSession>()
        val shortTargets = mutableListOf<SavedEnvironment>()
        synchronized(lock) {
            currentId = liveState.environment?.id
            for (env in savedEnvironments) {
                if (env.id !in environmentIds || env.id == currentId) continue
                val pooled = liveSessions[env.id]
                if (pooled != null) {
                    pooledTargets += pooled
                } else if (includeSsh || env.ssh == null) {
                    shortTargets += env
                }
            }
        }
        if (currentId != null && (environmentIds.isEmpty() || currentId in environmentIds)) {
            onRefreshCurrent()
        }
        pooledTargets.forEach { refreshPooledSession(it) }
        shortTargets.forEach { env -> launchShortRefresh(env, manual = true) }
    }

    /** Manually refreshes one specific machine (supports both pooled live sessions and SSH machines). */
    fun refreshMachine(environmentId: String) {
        val currentId: String?
        val env: SavedEnvironment?
        val pooled: PooledLiveSession?
        synchronized(lock) {
            currentId = liveState.environment?.id
            env = savedEnvironments.firstOrNull { it.id == environmentId }
            pooled = liveSessions[environmentId]
        }
        if (environmentId == currentId) {
            onRefreshCurrent()
            return
        }
        if (pooled != null) {
            refreshPooledSession(pooled)
            return
        }
        if (env != null) {
            launchShortRefresh(env, manual = true)
        }
    }

    /**
     * Manual "Refresh all" action: refreshes current machine, all pooled live sessions, and all
     * non-SSH non-pooled saved machines.
     */
    fun refreshAll() {
        val currentId: String?
        val pooledTargets: List<PooledLiveSession>
        val nonSshOthers: List<SavedEnvironment>
        synchronized(lock) {
            currentId = liveState.environment?.id
            pooledTargets = liveSessions.values.toList()
            nonSshOthers = savedEnvironments.filter { it.id != currentId && it.id !in liveSessions && it.ssh == null }
        }
        if (currentId != null) {
            onRefreshCurrent()
        }
        pooledTargets.forEach { refreshPooledSession(it) }
        nonSshOthers.forEach { env -> launchShortRefresh(env, manual = true) }
    }

    fun close() {
        val jobs: List<Job>
        val sessions: List<PooledLiveSession>
        synchronized(lock) {
            closed = true
            visible = false
            jobs = activeRefreshJobs.values.toList() + listOfNotNull(cacheLoadJob, recomputeThrottleJob)
            sessions = liveSessions.values.toList()
            activeRefreshJobs.clear()
            refreshingIds.clear()
            liveSessions.clear()
            cacheLoadJob = null
            recomputeThrottleJob = null
        }
        controllerJob.cancel()
        jobs.forEach { it.cancel() }
        sessions.forEach { closeSessionAsync(it, forceDetached = true) }
    }

    private fun refreshPooledSession(session: PooledLiveSession) {
        val id = session.environmentId
        val st = session.handle.client.state.value
        if (st.connection == ConnectionStatus.Connected) {
            val started = synchronized(lock) {
                if (closed) return@synchronized false
                machineErrors.remove(id)
                if (id in refreshingIds) {
                    false
                } else {
                    refreshingIds.add(id)
                    true
                }
            }
            if (!started) return
            recompute()
            controllerScope.launch(Dispatchers.IO) {
                try {
                    withAttemptTimeout(REFRESH_TIMEOUT_MS) {
                        session.handle.client.refreshThreads()
                    }
                    synchronized(lock) {
                        if (liveSessions[id] === session) {
                            session.lastLiveSyncedAtMillis = clockMillis()
                            machineErrors.remove(id)
                        }
                    }
                    persistPooledShell(session, force = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    synchronized(lock) {
                        if (liveSessions[id] === session) {
                            machineErrors[id] = e.message?.take(120) ?: "Could not refresh"
                        }
                    }
                    session.signalWake()
                } finally {
                    synchronized(lock) { refreshingIds.remove(id) }
                    recompute()
                }
            }
        } else {
            val canWake = synchronized(lock) {
                if (closed || session.checkedOut.get() || liveSessions[id] !== session) return
                machineErrors.remove(id)
                val wakeable = session.supervisorJob?.isActive == true &&
                    canAttemptNetwork() &&
                    !isAuthRejected(id) &&
                    !primaryConnecting
                if (wakeable) {
                    session.parkedForGate = false
                    session.connectingNow = true
                }
                wakeable
            }
            if (!canWake) {
                recompute()
                return
            }
            recompute()
            session.signalWake()
        }
    }

    private fun reconcileLivePool() {
        val toClose = mutableListOf<PooledLiveSession>()
        val toStart = mutableListOf<PooledLiveSession>()
        val allowNewStarts = !closed && canAttemptNetwork() && !primaryConnecting
        synchronized(lock) {
            val currentId = liveState.environment?.id
            val targetId = primaryTargetEnvironmentId
            val envById = savedEnvironments.associateBy { it.id }
            val desiredIds = LinkedHashSet<String>()
            if (!closed && foregroundActive) {
                for (id in scopedMachineIds) {
                    if (id == currentId || id == targetId) continue
                    if (id !in envById) continue
                    if (isAuthRejected(id)) continue
                    if (desiredIds.size >= maxLivePooledMachines) break
                    desiredIds.add(id)
                }
            }
            val iterator = liveSessions.entries.iterator()
            while (iterator.hasNext()) {
                val (id, session) = iterator.next()
                if (id !in desiredIds) {
                    iterator.remove()
                    toClose += session
                } else {
                    envById[id]?.let { session.environment = it }
                }
            }
            if (allowNewStarts) {
                for (id in desiredIds) {
                    if (id in liveSessions) continue
                    val env = envById[id] ?: continue
                    // Cancel any redundant short refresh when promoting this machine to a persistent session.
                    activeRefreshJobs.remove(id)?.cancel()
                    refreshingIds.remove(id)
                    val childScope = CoroutineScope(SupervisorJob(controllerJob) + Dispatchers.IO)
                    val client = createShortClient(childScope).apply {
                        enableThreadPrefetch = false
                        setBackgroundPoolMode(true)
                        setAppForeground(false)
                    }
                    cachedShells[id]?.let { client.restoreShell(it) }
                    val handle = LiveClientHandle(client = client, scope = childScope)
                    val session = PooledLiveSession(
                        environmentId = id,
                        environment = env,
                        handle = handle,
                        connectingNow = true,
                    )
                    liveSessions[id] = session
                    machineErrors.remove(id)
                    toStart += session
                }
            }
        }
        toClose.forEach { closeSessionAsync(it) }
        toStart.forEach { attachPooledSessionJobs(it, connectImmediately = true) }
    }

    private fun attachPooledSessionJobs(session: PooledLiveSession, connectImmediately: Boolean) {
        var oldCollector: Job? = null
        var oldRouteHints: Job? = null
        var oldSupervisor: Job? = null
        val jobs = synchronized(lock) {
            oldCollector = session.collectorJob
            oldRouteHints = session.routeHintsJob
            oldSupervisor = session.supervisorJob
            session.collectorJob = null
            session.routeHintsJob = null
            session.supervisorJob = null
            if (closed || session.checkedOut.get() || liveSessions[session.environmentId] !== session) {
                return@synchronized null
            }
            val collector = controllerScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                session.handle.client.state.collect { st ->
                    val nextProj = st.toInboxProjection(session.lastProvidersRef, session.lastProviderVisualKeys)
                    var streamDeltaOnly = false
                    val shouldRecompute = synchronized(lock) {
                        if (session.checkedOut.get() || liveSessions[session.environmentId] !== session) return@collect
                        if (st.providers !== session.lastProvidersRef) {
                            session.lastProvidersRef = st.providers
                            session.lastProviderVisualKeys = nextProj.providerVisualKeys
                        }
                        val prevProj = session.lastProjection
                        if (prevProj == nextProj) {
                            false
                        } else {
                            session.lastProjection = nextProj
                            streamDeltaOnly = isStreamingDeltaOnly(prevProj, nextProj)
                            val isLive = st.connection == ConnectionStatus.Connected && (st.shellLive || st.shellLoaded)
                            if (isLive) {
                                val prevSyncedAt = session.lastLiveSyncedAtMillis
                                val now = clockMillis()
                                if (prevSyncedAt == null || (now - prevSyncedAt) >= LIVE_TIMESTAMP_GRANULARITY_MS) {
                                    session.lastLiveSyncedAtMillis = now
                                }
                                machineErrors.remove(session.environmentId)
                            } else {
                                session.lastLiveSyncedAtMillis = null
                            }
                            true
                        }
                    }
                    if (shouldRecompute) {
                        recomputeOrThrottle(streamDeltaOnly, isBackgroundMachine = true)
                        if (st.connection == ConnectionStatus.Connected && (st.shellLive || st.shellLoaded)) {
                            persistPooledShell(session, force = false)
                        }
                    }
                }
            }
            val routeHints = controllerScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                session.handle.client.routeHints.collect { hints ->
                    if (!session.checkedOut.get() && synchronized(lock) { liveSessions[session.environmentId] === session }) {
                        onRouteHints(hints)
                    }
                }
            }
            val supervisor = controllerScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                var attempt = 0
                var needConnect = connectImmediately ||
                    session.handle.client.state.value.connection != ConnectionStatus.Connected

                while (isActive) {
                    if (session.checkedOut.get() || synchronized(lock) { closed || liveSessions[session.environmentId] !== session }) break

                    if (needConnect) {
                        if (!canAttemptNetwork() || isAuthRejected(session.environmentId) || primaryConnecting) {
                            session.connectingNow = false
                            session.parkedForGate = true
                            recompute()
                            if (!canAttemptNetwork() || isAuthRejected(session.environmentId) || primaryConnecting) {
                                if (session.wakeChannel.receiveCatching().isClosed) break
                            }
                            session.parkedForGate = false
                            attempt = 0
                            continue
                        }
                        session.parkedForGate = false
                        session.connectingNow = true
                        session.drainPendingWakes()
                        recompute()
                        val outcome = runCatching { connectPooledSessionOnce(session) }
                        session.connectingNow = false
                        if (session.checkedOut.get()) break
                        if (outcome.isFailure) {
                            val err = outcome.exceptionOrNull()
                            // A timed-out nested operation must not cancel this machine's retry loop.
                            if (err is CancellationException) currentCoroutineContext().ensureActive()
                            val authRejected = (err is PairingException && err.failure == ConnectFailure.AuthRejected) ||
                                isAuthRejected(session.environmentId)
                            val sshNeedsLogin = err is SshLoginRequiredException
                            val msg = err?.message?.take(120) ?: "Could not connect"
                            synchronized(lock) {
                                if (!session.checkedOut.get() && liveSessions[session.environmentId] === session) {
                                    machineErrors[session.environmentId] = msg
                                }
                            }
                            recompute()
                            if (authRejected || sshNeedsLogin || !canAttemptNetwork()) {
                                // Do not tight-loop on auth rejection, missing SSH password, or offline state; wait for explicit wake/refresh.
                                session.parkedForGate = !authRejected && !sshNeedsLogin
                                if (authRejected || sshNeedsLogin || !canAttemptNetwork()) {
                                    if (session.wakeChannel.receiveCatching().isClosed) break
                                }
                                session.parkedForGate = false
                                attempt = 0
                                continue
                            }
                            val delayMs = liveReconnectDelayMillis(attempt)
                            attempt++
                            val timer = launch { delay(delayMs) }
                            val channelClosed = try {
                                select<Boolean> {
                                    session.wakeChannel.onReceiveCatching { res ->
                                        if (!res.isClosed) attempt = 0
                                        res.isClosed
                                    }
                                    timer.onJoin { false }
                                }
                            } finally {
                                timer.cancel()
                            }
                            if (channelClosed) break
                            continue
                        }
                        attempt = 0
                        synchronized(lock) {
                            if (!session.checkedOut.get() && liveSessions[session.environmentId] === session) {
                                machineErrors.remove(session.environmentId)
                                session.lastLiveSyncedAtMillis = clockMillis()
                            }
                        }
                        recompute()
                        persistPooledShell(session, force = true)
                    }

                    // Already connected: stay quietly subscribed until socket drops, SSH tunnel drops, or an explicit wake asks to reconnect.
                    val dropJob = launch {
                        session.handle.client.state.first {
                            it.connection == ConnectionStatus.Disconnected || it.connection == ConnectionStatus.Error
                        }
                    }
                    val tunnelActive = session.handle.sshEndpoint?.active
                    val tunnelDropJob = if (tunnelActive != null) {
                        launch { tunnelActive.filter { !it }.first() }
                    } else null
                    var tunnelDropped = false
                    var wakeClosed = false
                    val wokeExplicitly = try {
                        select<Boolean> {
                            dropJob.onJoin { false }
                            if (tunnelDropJob != null) {
                                tunnelDropJob.onJoin {
                                    tunnelDropped = true
                                    false
                                }
                            }
                            session.wakeChannel.onReceiveCatching { res ->
                                if (res.isClosed) {
                                    wakeClosed = true
                                    false
                                } else {
                                    true
                                }
                            }
                        }
                    } finally {
                        dropJob.cancel()
                        tunnelDropJob?.cancel()
                    }
                    if (wakeClosed || session.checkedOut.get() || synchronized(lock) { liveSessions[session.environmentId] !== session }) break
                    if (wokeExplicitly && session.handle.client.state.value.connection == ConnectionStatus.Connected) {
                        needConnect = false
                        continue
                    }
                    // Socket or SSH tunnel dropped: tear down stale tunnel/client and retry with backoff.
                    if (tunnelDropped && !session.checkedOut.get()) {
                        runCatching { session.handle.client.disconnect() }
                    }
                    val authRejected = isAuthRejected(session.environmentId) || (
                        session.handle.client.state.value.error?.contains("expired", ignoreCase = true) == true &&
                            session.handle.client.state.value.error?.contains("pair again", ignoreCase = true) == true
                        )
                    if (!session.checkedOut.get()) {
                        session.handle.closeSshOnly()
                    }
                    recompute()
                    if (authRejected || !canAttemptNetwork()) {
                        session.parkedForGate = !authRejected
                        if (authRejected || !canAttemptNetwork()) {
                            if (session.wakeChannel.receiveCatching().isClosed) break
                        }
                        session.parkedForGate = false
                        attempt = 0
                        needConnect = true
                    } else {
                        val delayMs = liveReconnectDelayMillis(attempt)
                        attempt++
                        val timer = launch { delay(delayMs) }
                        val channelClosed = try {
                            select<Boolean> {
                                session.wakeChannel.onReceiveCatching { res ->
                                    if (!res.isClosed) attempt = 0
                                    res.isClosed
                                }
                                timer.onJoin { false }
                            }
                        } finally {
                            timer.cancel()
                        }
                        if (channelClosed) break
                        needConnect = true
                    }
                }
            }
            session.collectorJob = collector
            session.routeHintsJob = routeHints
            session.supervisorJob = supervisor
            Triple(collector, routeHints, supervisor)
        }
        oldCollector?.cancel()
        oldRouteHints?.cancel()
        oldSupervisor?.cancel()
        if (jobs == null) {
            if (!session.checkedOut.get()) {
                closeHandleAsync(session.handle)
            }
            return
        }
        jobs.first.start()
        jobs.second.start()
        jobs.third.start()
    }

    // Preserve cancellation on checkout/close, but let a route deadline fall through to the next route.
    private suspend fun <T> withAttemptTimeout(timeoutMs: Long, block: suspend () -> T): T {
        try {
            return withTimeout(timeoutMs) { block() }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw java.io.IOException("Machine request timed out", e)
        }
    }

    private class SshLoginRequiredException(message: String) : IllegalStateException(message)

    private suspend fun connectPooledSessionOnce(session: PooledLiveSession) = pooledConnectSemaphore.withPermit {
        val env = session.environment
        val client = session.handle.client
        val plan = resolveRoutes(env)
        val shouldCleanup = { !session.checkedOut.get() }

        if (env.ssh == null) {
            val directRoutes = plan.filter { it.kind != RouteKind.Ssh }
            connectClientWithTimeout(client, shouldCleanup = shouldCleanup) {
                if (directRoutes.isNotEmpty()) client.connect(env, directRoutes) else client.connect(env)
            }
            return@withPermit
        }

        val sshIndex = plan.indexOfFirst { it.kind == RouteKind.Ssh }
        val beforeSsh = if (sshIndex >= 0) plan.subList(0, sshIndex).filter { it.kind != RouteKind.Ssh } else plan.filter { it.kind != RouteKind.Ssh }
        val afterSsh = if (sshIndex >= 0 && sshIndex + 1 < plan.size) plan.subList(sshIndex + 1, plan.size).filter { it.kind != RouteKind.Ssh } else emptyList()

        var lastError: Exception? = null
        if (beforeSsh.isNotEmpty()) {
            try {
                connectClientWithTimeout(client, shouldCleanup = shouldCleanup) { client.connect(env, beforeSsh) }
                return@withPermit
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }

        val opener = openSshTunnel
        val keys = readHostKeys()
        if (opener != null && canAutoConnectSsh(env, keys)) {
            try {
                if (!session.checkedOut.get()) {
                    session.handle.closeSshOnly()
                }
                val opened = withAttemptTimeout(SSH_CONNECT_TIMEOUT_MS) { opener(env, keys) }
                if (session.checkedOut.get()) {
                    withContext(NonCancellable + Dispatchers.IO) { runCatching { opened.close() } }
                    throw CancellationException("Session checked out during SSH open")
                }
                session.handle.sshEndpoint = opened
                try {
                    connectClientWithTimeout(client, shouldCleanup = shouldCleanup) { client.connect(env.copy(baseUrl = opened.baseUrl)) }
                    return@withPermit
                } catch (e: Throwable) {
                    if (!session.checkedOut.get()) {
                        withContext(NonCancellable + Dispatchers.IO) {
                            session.handle.closeSshOnly()
                        }
                    }
                    throw e
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        } else if (afterSsh.isEmpty()) {
            throw SshLoginRequiredException("SSH · Open this machine once to sign in")
        }

        if (afterSsh.isNotEmpty()) {
            try {
                connectClientWithTimeout(client, shouldCleanup = shouldCleanup) { client.connect(env, afterSsh) }
                return@withPermit
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }

        throw (lastError ?: IllegalStateException("Could not connect"))
    }

    private suspend fun connectClientWithTimeout(
        client: T3Client,
        shouldCleanup: () -> Boolean = { true },
        connectAction: suspend () -> Unit,
    ) {
        try {
            withAttemptTimeout(CONNECT_TIMEOUT_MS) {
                connectAction()
                val finalState = client.state.first {
                    it.connection == ConnectionStatus.Connected ||
                        it.connection == ConnectionStatus.Disconnected ||
                        it.connection == ConnectionStatus.Error
                }
                if (finalState.connection != ConnectionStatus.Connected) {
                    throw IllegalStateException(finalState.error ?: "Could not connect")
                }
            }
        } catch (e: Throwable) {
            if (shouldCleanup()) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { client.disconnect() }
                }
            }
            throw e
        }
    }

    private suspend fun persistPooledShell(session: PooledLiveSession, force: Boolean) {
        val now = clockMillis()
        if (!force && (now - session.lastCachePersistedAtMillis) < POOLED_CACHE_PERSIST_INTERVAL_MS) return
        val envId = session.environmentId
        val stillSaved = synchronized(lock) { !closed && savedEnvironments.any { it.id == envId } }
        if (!stillSaved) return
        // Ticket MUST be taken before capturing the snapshot so any delete or newer capture invalidates it.
        val ticket = shellCache.ticket(envId)
        val snapshotState = session.handle.client.state.value
        val cached = session.handle.client.shellCacheEntry(envId, now) ?: CachedShell(
            environmentId = envId,
            projects = snapshotState.projects,
            threads = snapshotState.threads,
            cursor = null,
            savedAtMillis = now,
        )
        if (!force &&
            (cached.projects === session.lastPersistedProjects || cached.projects == session.lastPersistedProjects) &&
            (cached.threads === session.lastPersistedThreads || cached.threads == session.lastPersistedThreads) &&
            cached.cursor == session.lastPersistedCursor
        ) {
            session.lastCachePersistedAtMillis = now
            return
        }
        val stillSavedBeforeWrite = synchronized(lock) { !closed && savedEnvironments.any { it.id == envId } }
        if (!stillSavedBeforeWrite || !shellCache.valid(envId, ticket)) return
        val wrote = try {
            shellCache.write(cached, ticket)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        session.lastCachePersistedAtMillis = now
        if (wrote) {
            session.lastPersistedProjects = cached.projects
            session.lastPersistedThreads = cached.threads
            session.lastPersistedCursor = cached.cursor
        }
        synchronized(lock) {
            if (!closed && savedEnvironments.any { it.id == envId } && shellCache.valid(envId, ticket)) {
                cachedShells[envId] = cached
            }
        }
    }

    private fun closeHandleAsync(handle: LiveClientHandle, forceDetached: Boolean = false) {
        if (!forceDetached && controllerScope.isActive) {
            controllerScope.launch(Dispatchers.IO) {
                runCatching { handle.close() }
            }
        } else {
            handle.scope.cancel()
            cleanupExecutor.execute {
                runCatching { handle.close() }
            }
        }
    }

    private fun closeSessionAsync(session: PooledLiveSession, forceDetached: Boolean = false) {
        session.detachJobsOnly()
        session.wakeChannel.close()
        closeHandleAsync(session.handle, forceDetached = forceDetached)
    }

    private fun loadCachesFromDisk(environments: List<SavedEnvironment>) {
        val toLoad = synchronized(lock) {
            if (closed) return@synchronized emptyList()
            val currentId = liveState.environment?.id
            val currentLive = liveState.connection == ConnectionStatus.Connected &&
                (liveState.shellLive || liveState.shellLoaded)
            val loadAll = visible
            val scoped = scopedMachineIds
            environments.filter { env ->
                if (!loadAll && env.id !in scoped) return@filter false
                if (env.id in cachedShells) return@filter false
                if (env.id == currentId && currentLive) return@filter false
                val pooledState = liveSessions[env.id]?.handle?.client?.state?.value
                val pooledLive = pooledState != null &&
                    pooledState.connection == ConnectionStatus.Connected &&
                    (pooledState.shellLive || pooledState.shellLoaded)
                !pooledLive
            }
        }
        if (toLoad.isEmpty()) return
        val oldJob: Job?
        val nextJob = controllerScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            val loaded = mutableMapOf<String, CachedShell>()
            for (env in toLoad) {
                val cached = try {
                    shellCache.read(env.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (cached != null) loaded[env.id] = cached
            }
            if (loaded.isEmpty()) return@launch
            var anyChanged = false
            val toRestore = ArrayList<Pair<T3Client, CachedShell>>()
            synchronized(lock) {
                val validIds = savedEnvironments.mapTo(HashSet()) { it.id }
                for ((id, shell) in loaded) {
                    if (id !in validIds) continue
                    val existing = cachedShells[id]
                    if (existing == null || shell.savedAtMillis > existing.savedAtMillis) {
                        cachedShells[id] = shell
                        anyChanged = true
                    }
                    val pooledClient = liveSessions[id]?.handle?.client
                    if (pooledClient != null && !pooledClient.state.value.shellLoaded) {
                        toRestore.add(pooledClient to shell)
                        anyChanged = true
                    }
                }
            }
            for ((pooledClient, shell) in toRestore) {
                pooledClient.restoreShell(shell)
            }
            if (anyChanged) {
                recompute()
            }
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
            if (closed) return
            if (environment.id in liveSessions) return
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
            controllerScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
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
        // Take the cache ticket before issuing network fetches so a newer foreground snapshot invalidates a slow reply.
        val ticket = shellCache.ticket(environment.id)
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

        val stillSavedBeforeWrite = synchronized(lock) { savedEnvironments.any { it.id == environment.id } }
        if (!stillSavedBeforeWrite || !shellCache.valid(environment.id, ticket)) return

        try {
            shellCache.write(cached, ticket)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        synchronized(lock) {
            if (savedEnvironments.any { it.id == environment.id } && shellCache.valid(environment.id, ticket)) {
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
            connectClientWithTimeout(client) { connectAction(client) }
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

    private fun isStreamingDeltaOnly(prev: LiveInboxProjection?, next: LiveInboxProjection): Boolean {
        if (prev == null) return false
        if (prev.environmentId != next.environmentId ||
            prev.environmentName != next.environmentName ||
            prev.connection != next.connection ||
            prev.shellLive != next.shellLive ||
            prev.shellLoaded != next.shellLoaded ||
            prev.busy != next.busy ||
            prev.error != next.error ||
            prev.projects != next.projects ||
            prev.providerVisualKeys != next.providerVisualKeys ||
            prev.archived != next.archived ||
            prev.threads.size != next.threads.size
        ) return false
        return !hasUrgentThreadTransition(prev.threads, next.threads)
    }

    private fun hasUrgentThreadTransition(
        prev: List<com.tajchert.trefoil.core.model.ThreadSummary>,
        next: List<com.tajchert.trefoil.core.model.ThreadSummary>,
    ): Boolean {
        if (prev.size != next.size) return true
        var orderChanged = false
        for (i in prev.indices) {
            val a = prev[i]
            val b = next[i]
            if (a === b) continue
            if (a.id != b.id) {
                orderChanged = true
                break
            }
            if (hasUrgentThreadStateChange(a, b)) return true
        }
        if (!orderChanged) return false
        val byId = HashMap<String, com.tajchert.trefoil.core.model.ThreadSummary>(prev.size * 2)
        for (item in prev) byId[item.id] = item
        for (b in next) {
            val a = byId[b.id] ?: return true
            if (a === b) continue
            if (hasUrgentThreadStateChange(a, b)) return true
        }
        return false
    }

    private fun hasUrgentThreadStateChange(
        a: com.tajchert.trefoil.core.model.ThreadSummary,
        b: com.tajchert.trefoil.core.model.ThreadSummary,
    ): Boolean = a.status != b.status ||
        a.pendingRequestKind != b.pendingRequestKind ||
        a.pendingRequestId != b.pendingRequestId ||
        a.pendingRequestBlocking != b.pendingRequestBlocking ||
        a.pendingRequestUserOnly != b.pendingRequestUserOnly ||
        a.hasActionableProposedPlan != b.hasActionableProposedPlan ||
        a.backgroundWorkNeedsUserAction != b.backgroundWorkNeedsUserAction ||
        a.backgroundWorkUserWaitId != b.backgroundWorkUserWaitId ||
        a.lastError != b.lastError ||
        a.latestRunCompletedAt != b.latestRunCompletedAt ||
        a.latestRunStopRequested != b.latestRunStopRequested ||
        a.latestRunId != b.latestRunId ||
        a.activeRunId != b.activeRunId ||
        a.activityRunStatus != b.activityRunStatus ||
        a.archived != b.archived ||
        a.archivedAt != b.archivedAt ||
        a.deletedAt != b.deletedAt ||
        a.settledAt != b.settledAt ||
        a.snoozedUntil != b.snoozedUntil

    private fun recomputeOrThrottle(streamDeltaOnly: Boolean, isBackgroundMachine: Boolean) {
        val shouldThrottle = synchronized(lock) {
            val throttleMs = if (!visible && isBackgroundMachine && !pendingForegroundStream) {
                HIDDEN_STREAM_RECOMPUTE_THROTTLE_MS
            } else {
                STREAM_RECOMPUTE_THROTTLE_MS
            }
            val elapsed = clockMillis() - lastRecomputeAtMillis
            val throttle = streamDeltaOnly && lastRecomputeAtMillis > 0L && elapsed in 0L until throttleMs
            if (!throttle) {
                pendingImmediateRecompute = true
            } else if (!isBackgroundMachine) {
                pendingForegroundStream = true
            }
            throttle
        }
        if (!shouldThrottle) {
            immediateRecomputeChannel.trySend(Unit)
        }
        throttledRecomputeChannel.trySend(Unit)
        synchronized(lock) {
            if (closed || recomputeThrottleJob?.isActive == true || !controllerScope.isActive) return
            recomputeThrottleJob = controllerScope.launch(Dispatchers.Default) {
                for (ignored in throttledRecomputeChannel) {
                    val remaining = synchronized(lock) {
                        if (pendingImmediateRecompute) {
                            0L
                        } else {
                            val throttleMs = if (!visible && !pendingForegroundStream) {
                                HIDDEN_STREAM_RECOMPUTE_THROTTLE_MS
                            } else {
                                STREAM_RECOMPUTE_THROTTLE_MS
                            }
                            val elapsed = clockMillis() - lastRecomputeAtMillis
                            if (elapsed < 0L) 0L else (throttleMs - elapsed).coerceAtLeast(0L)
                        }
                    }
                    if (remaining > 0L) {
                        withTimeoutOrNull(remaining) { immediateRecomputeChannel.receive() }
                    } else {
                        immediateRecomputeChannel.tryReceive()
                    }
                    // Drain any signal already queued before we start recompute(); signals arriving after stay queued.
                    throttledRecomputeChannel.tryReceive()
                    immediateRecomputeChannel.tryReceive()
                    recompute()
                }
            }
        }
    }

    private fun recompute(refreshLiveTimestamp: Boolean = false) {
        val seq: Long
        val now = clockMillis()
        val state: ClientState
        val machines: List<SavedEnvironment>
        val cachedSnapshot: Map<String, CachedShell>
        val pooledSnapshot: Map<String, PooledLiveSession>
        val refreshingSnapshot: Set<String>
        val errorsSnapshot: Map<String, String>
        val currentManual: Boolean
        val isVisible: Boolean
        val liveSyncedAt: Long?
        synchronized(lock) {
            lastRecomputeAtMillis = now
            pendingForegroundStream = false
            pendingImmediateRecompute = false
            seq = ++snapshotSeq
            state = liveState
            val currentEnv = state.environment
            machines = buildList {
                addAll(savedEnvironments)
                if (currentEnv != null && none { it.id == currentEnv.id }) {
                    add(0, currentEnv)
                }
            }
            if (currentEnv?.id != lastLiveEnvironmentId) {
                lastLiveEnvironmentId = currentEnv?.id
                lastLiveSyncedAtMillis = null
            }
            cachedSnapshot = HashMap(cachedShells)
            pooledSnapshot = HashMap(liveSessions)
            refreshingSnapshot = HashSet(refreshingIds)
            errorsSnapshot = HashMap(machineErrors)
            currentManual = currentManualRefreshing
            isVisible = visible
            val live = state.connection == ConnectionStatus.Connected && (state.shellLive || state.shellLoaded)
            liveSyncedAt = if (live) {
                val prev = lastLiveSyncedAtMillis
                if (refreshLiveTimestamp || prev == null || (isVisible && (now - prev) >= LIVE_TIMESTAMP_GRANULARITY_MS)) {
                    lastLiveSyncedAtMillis = now
                }
                lastLiveSyncedAtMillis
            } else {
                lastLiveSyncedAtMillis = null
                null
            }
        }
        val currentEnv = state.environment
        var pooledConnecting = false
        val snapshots = machines.map { env ->
            val isCurrent = env.id == currentEnv?.id
            val cached = cachedSnapshot[env.id]
            val pooled = if (!isCurrent) pooledSnapshot[env.id] else null
            when {
                isCurrent -> {
                    val live = state.connection == ConnectionStatus.Connected && (state.shellLive || state.shellLoaded)
                    val currentSyncing = currentManual ||
                        state.connection == ConnectionStatus.Connecting ||
                        state.connection == ConnectionStatus.Reconnecting ||
                        (state.connection == ConnectionStatus.Connected && state.shellLoaded && !state.shellLive)
                    if (currentSyncing) pooledConnecting = true
                    val projects = if (state.projects.isNotEmpty() || state.shellLoaded) state.projects else cached?.projects.orEmpty()
                    val threads = if (state.threads.isNotEmpty() || state.shellLoaded) state.threads else cached?.threads.orEmpty()
                    val syncedAt = if (live) liveSyncedAt else cached?.savedAtMillis
                    InboxMachineSnapshot(
                        environmentId = env.id,
                        environmentName = env.name,
                        isCurrent = true,
                        isSsh = env.ssh != null,
                        projects = projects,
                        threads = threads,
                        syncedAtMillis = syncedAt,
                        isLive = live,
                        isRefreshing = currentSyncing,
                        errorMessage = state.error,
                        providers = state.providers,
                        archivedThreads = state.archived.threads,
                        archivedProjects = state.archived.projects,
                        archivedStatus = state.archived.status,
                        archivedError = state.archived.error,
                    )
                }
                pooled != null -> {
                    val st = pooled.handle.client.state.value
                    val live = st.connection == ConnectionStatus.Connected && (st.shellLive || st.shellLoaded)
                    val connecting = pooled.connectingNow ||
                        st.connection == ConnectionStatus.Connecting ||
                        st.connection == ConnectionStatus.Reconnecting
                    val refreshing = connecting || env.id in refreshingSnapshot
                    if (refreshing) pooledConnecting = true
                    val projects = if (st.projects.isNotEmpty() || st.shellLoaded) st.projects else cached?.projects.orEmpty()
                    val threads = if (st.threads.isNotEmpty() || st.shellLoaded) st.threads else cached?.threads.orEmpty()
                    val syncedAt = if (live) {
                        if (pooled.lastLiveSyncedAtMillis == null) {
                            pooled.lastLiveSyncedAtMillis = now
                        }
                        pooled.lastLiveSyncedAtMillis
                    } else {
                        pooled.lastLiveSyncedAtMillis = null
                        cached?.savedAtMillis
                    }
                    InboxMachineSnapshot(
                        environmentId = env.id,
                        environmentName = env.name,
                        isCurrent = false,
                        isSsh = env.ssh != null,
                        projects = projects,
                        threads = threads,
                        syncedAtMillis = syncedAt,
                        isLive = live,
                        isRefreshing = refreshing,
                        errorMessage = if (live) null else (errorsSnapshot[env.id] ?: st.error),
                        providers = st.providers,
                        archivedThreads = st.archived.threads,
                        archivedProjects = st.archived.projects,
                        archivedStatus = st.archived.status,
                        archivedError = st.archived.error,
                    )
                }
                else -> {
                    InboxMachineSnapshot(
                        environmentId = env.id,
                        environmentName = env.name,
                        isCurrent = false,
                        isSsh = env.ssh != null,
                        projects = cached?.projects.orEmpty(),
                        threads = cached?.threads.orEmpty(),
                        syncedAtMillis = cached?.savedAtMillis,
                        isLive = false,
                        isRefreshing = env.id in refreshingSnapshot,
                        errorMessage = errorsSnapshot[env.id],
                    )
                }
            }
        }
        val anyRefreshing = refreshingSnapshot.isNotEmpty() || pooledConnecting
        val aggregated = aggregateInbox(snapshots, nowMillis = now)
        synchronized(lock) {
            if (seq > publishedSeq) {
                publishedSeq = seq
                if (_isRefreshingAny.value != anyRefreshing) {
                    _isRefreshingAny.value = anyRefreshing
                }
                if (aggregated != _result.value) {
                    _result.value = aggregated
                }
            }
        }
    }

    /** Returns server-reported `directEndpointUrls` for [environmentId] when its pooled session is connected. */
    fun directEndpointUrls(environmentId: String): List<String> = synchronized(lock) {
        val st = liveSessions[environmentId]?.handle?.client?.state?.value ?: return@synchronized emptyList()
        if (st.connection == ConnectionStatus.Connected) st.directEndpointUrls else emptyList()
    }

    /**
     * Runs [block] against a live [TrefoilClient] connected to [environment].
     * Reuses an already-connected pooled session when available; otherwise establishes a short-lived
     * connection (including automatic SSH tunnel when configured) and tears it down cleanly on exit.
     */
    suspend fun <T> withConnectedClient(
        environment: SavedEnvironment,
        block: suspend (TrefoilClient) -> T,
    ): T {
        val existing = synchronized(lock) {
            val pooled = liveSessions[environment.id]?.handle?.client
            if (pooled?.state?.value?.connection == ConnectionStatus.Connected) pooled else null
        }
        if (existing != null) {
            return block(existing)
        }
        val childScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = createShortClient(childScope)
        val handle = LiveClientHandle(client = client, scope = childScope)
        val tempSession = PooledLiveSession(
            environmentId = environment.id,
            environment = environment,
            handle = handle,
        )
        return try {
            connectPooledSessionOnce(tempSession)
            block(client)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { client.disconnect() }
                runCatching { tempSession.closeAll() }
            }
        }
    }

    companion object {
        const val MAX_LIVE_POOLED_MACHINES = 3
        private const val MAX_CONCURRENT_POOLED_CONNECTS = 2
        private const val WAKE_REFRESH_MIN_INTERVAL_MS = 5_000L
        private const val SSH_CONNECT_TIMEOUT_MS = 20_000L
        private const val CONNECT_TIMEOUT_MS = 18_000L
        private const val REFRESH_TIMEOUT_MS = 12_000L
        private const val POOLED_CACHE_PERSIST_INTERVAL_MS = 15_000L
        private const val STREAM_RECOMPUTE_THROTTLE_MS = 180L
        private const val HIDDEN_STREAM_RECOMPUTE_THROTTLE_MS = 1_000L
        private const val LIVE_TIMESTAMP_GRANULARITY_MS = 60_000L

        private val cleanupExecutor by lazy {
            Executors.newSingleThreadExecutor { task ->
                Thread(task, "trefoil-pool-cleanup").apply { isDaemon = true }
            }
        }

        internal fun liveReconnectDelayMillis(failureCount: Int): Long {
            val step = failureCount.coerceIn(0, 4)
            return minOf(30_000L, 2_000L shl step)
        }
    }
}
