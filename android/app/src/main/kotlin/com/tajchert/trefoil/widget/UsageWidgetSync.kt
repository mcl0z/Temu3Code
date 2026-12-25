package com.tajchert.trefoil.widget

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.glance.appwidget.GlanceAppWidgetManager
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.security.EnvironmentVault
import com.tajchert.trefoil.watch.isWatchHardware
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import java.util.Collections
import java.util.WeakHashMap

internal const val WIDGET_FETCH_INTERVAL_MS = 10 * 60_000L
/** How long the foreground loop waits before looking for a newly placed widget. */
private const val WIDGET_UNPLACED_CHECK_MS = 5 * 60_000L
private const val WIDGET_MIN_WAIT_MS = 30_000L
/** Provider check times alone move the "limits updated" stamp at most this often. */
internal const val WIDGET_CHECK_BUMP_MS = 5 * 60_000L
/** A fetch the worker runs through the app's own connection must not outlive WorkManager's patience. */
internal const val WIDGET_LIVE_FETCH_TIMEOUT_MS = 60_000L

/**
 * The widget's view of the providers. `checkedAt` moves on every server status check without any limit changing and no widget
 * shows it, so it is blanked: a check-time-only change leaves the projection equal and writes nothing. Freshness advances
 * through [UsageWidgetSync]'s throttled fetch instead.
 */
internal fun widgetProviders(providers: List<ProviderInstance>) = providers.filter { it.enabled }.map {
    UsageWidgetProvider(it.instanceId, it.driver, it.displayName ?: it.driver,
        it.usageLimits?.copy(unavailableMessage = null, checkedAt = ""))
}

/** [checkMoved]: a provider check time moved (not shown, see [widgetProviders]); that alone advances the stamp, at most every [WIDGET_CHECK_BUMP_MS]. */
internal fun mergeWidgetSnapshot(old: UsageWidgetSnapshot?, environment: SavedEnvironment,
    providers: List<UsageWidgetProvider>, now: Long, background: Boolean, checkMoved: Boolean = false): UsageWidgetSnapshot {
    val base = old?.takeIf { it.environmentId == environment.id }
        ?: UsageWidgetSnapshot(environment.id, environment.name, now)
    val changed = base.providers != providers
    val checked = checkMoved && base.limitsUpdatedAtMillis.let { last -> last == null || now - last !in 0 until WIDGET_CHECK_BUMP_MS }
    val next = base.copy(machineName = environment.name, providers = providers, backgroundRefresh = background,
        limitsUpdatedAtMillis = if (changed || checked) now else base.limitsUpdatedAtMillis)
    return if (next != base) next.copy(updatedAtMillis = now) else next
}

internal fun mergeWidgetReport(old: UsageWidgetSnapshot?, report: UsageReport, now: Long): UsageWidgetSnapshot? {
    if (old == null || old.environmentId != report.environmentId) return old
    // Instance ids of access requests are not persisted; only whether any agent still waits.
    val safe = report.copy(sources = report.sources.map { it.copy(message = null) }, accessRequests = emptyList())
    val pending = report.accessRequests.isNotEmpty()
    if (old.reports[report.range] == safe && old.usageAccessPending == pending) return old
    return old.copy(reports = old.reports + (report.range to safe), updatedAtMillis = now, usageAccessPending = pending,
        lastError = null, lastErrorAtMillis = null)
}

internal class WidgetFetchThrottle {
    private val attempts = mutableMapOf<String, Long>()
    /** [force] (a user's refresh) ignores the interval but still records the attempt. */
    fun acquire(id: String, now: Long, force: Boolean = false): Boolean {
        val previous = attempts[id]
        if (!force && previous != null && now - previous in 0 until WIDGET_FETCH_INTERVAL_MS) return false
        attempts[id] = now
        return true
    }
    /** A fetch that never finished (cancelled) must not hold the interval; the next one may start at once. */
    fun release(id: String) { attempts.remove(id) }
    /** Milliseconds until [acquire] would succeed for [id]; 0 when it would now. */
    fun waitMillis(id: String, now: Long): Long {
        val previous = attempts[id] ?: return 0
        return (WIDGET_FETCH_INTERVAL_MS - (now - previous)).coerceIn(0, WIDGET_FETCH_INTERVAL_MS)
    }
}

/**
 * Tracks whether the app currently has a started activity without adding `androidx.lifecycle:lifecycle-process`.
 * Uses `ActivityLifecycleCallbacks` with an initial `ActivityManager.getMyMemoryState` seed so it is also right
 * when [UsageWidgetSync] is created after the first activity started.
 */
internal object UsageWidgetForeground {
    private val lock = Any()
    private var registered = false
    private val startedActivities: MutableSet<Activity> = Collections.newSetFromMap(WeakHashMap())
    private val mutable = MutableStateFlow(false)

    fun observe(context: Context): Flow<Boolean> {
        ensureRegistered(context.applicationContext)
        return mutable.asStateFlow()
    }

    private fun ensureRegistered(appContext: Context) {
        synchronized(lock) {
            if (registered) return
            val info = ActivityManager.RunningAppProcessInfo()
            val initiallyForeground = runCatching {
                ActivityManager.getMyMemoryState(info)
                info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            }.getOrDefault(false)
            mutable.value = initiallyForeground
            val app = appContext as? Application ?: return
            registered = true
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    synchronized(lock) {
                        startedActivities.add(activity)
                        mutable.value = true
                    }
                }
                override fun onActivityStopped(activity: Activity) {
                    synchronized(lock) {
                        if (!activity.isChangingConfigurations) {
                            startedActivities.remove(activity)
                            if (startedActivities.isEmpty()) mutable.value = false
                        }
                    }
                }
                override fun onActivityDestroyed(activity: Activity) {
                    synchronized(lock) {
                        startedActivities.remove(activity)
                    }
                }
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityResumed(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            })
        }
    }
}

/** Placement is checked once per foreground visit, so the periodic job is also enqueued once there, not every minute. */
internal suspend fun refreshWidgetPlacement(context: Context): Boolean {
    if (!usageWidgetsPlaced(context)) return false
    UsageWidgetRefresh.schedulePeriodic(context)
    return true
}

/** Queries the socket directly so worker skip decisions never depend on a delayed flow collector. */
internal object UsageWidgetLiveConnection {
    @Volatile var state: (() -> ClientState)? = null
    /** Reads usage through the app's own connection ([force]: a user's refresh, not the periodic one); null when none is open. */
    @Volatile var refresh: (suspend (force: Boolean) -> Unit)? = null
    fun environmentId(): String? = state?.invoke()?.let {
        it.environment?.id?.takeIf { _ -> it.connection == ConnectionStatus.Connected }
    }
}

internal suspend fun usageWidgetsPlaced(context: Context): Boolean {
    val manager = GlanceAppWidgetManager(context)
    return UsageWidgets.all.any { manager.getGlanceIds(it.javaClass).isNotEmpty() }
}

/** What the widget needs from the client state; equal projections write nothing. [checks] are the provider check times. */
private data class WidgetProjection(
    val environment: SavedEnvironment,
    val providers: List<UsageWidgetProvider>,
    val canReadUsage: Boolean,
    val checks: List<String?>,
)

/** Owns only widget reads; errors never enter the app's error state or disconnect its client. */
class UsageWidgetSync(
    private val context: Context,
    private val scope: CoroutineScope,
    private val client: TrefoilClient,
    private val environments: StateFlow<List<SavedEnvironment>>,
    private val hostKeysProvider: suspend () -> List<SshHostKey> = {
        withContext(Dispatchers.IO) {
            runCatching { EnvironmentVault(context).readHostKeys() }.getOrDefault(emptyList())
        }
    },
) {
    private val store = UsageWidgetStore.get(context)
    private val throttle = WidgetFetchThrottle()
    private val fetching = Mutex()
    private val liveState = { client.state.value }
    private val liveRefresh: suspend (Boolean) -> Unit = { force -> fetch(force) }

    private suspend fun resolveBackgroundRefresh(
        environment: SavedEnvironment,
        existing: UsageWidgetSnapshot? = null,
    ): Boolean {
        val full = environments.value.firstOrNull { it.id == environment.id } ?: environment
        val keys = runCatching { hostKeysProvider() }.getOrDefault(emptyList())
        if (widgetRefreshEligible(full, keys)) return true
        // Preserve an already-valid backgroundRefresh flag if only a credential-stripped copy is available.
        val strippedSsh = full.ssh != null &&
            full.ssh?.password.isNullOrEmpty() &&
            full.ssh?.privateKey.isNullOrEmpty() &&
            environments.value.none { it.id == environment.id }
        return strippedSsh && existing?.environmentId == environment.id && existing.backgroundRefresh
    }

    init {
        UsageWidgetLiveConnection.state = liveState
        UsageWidgetLiveConnection.refresh = liveRefresh
        // Wear OS and devices without launcher app-widget support never host Glance widgets;
        // skipping background collectors avoids per-token provider filtering and periodic IPC polling.
        val widgetsSupported = !isWatchHardware(context) &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_APP_WIDGETS)
        if (widgetsSupported) {
            scope.launch {
                val widgetInputs = client.state
                    .distinctUntilChanged { old, new ->
                        old.environment?.id == new.environment?.id &&
                            old.connection == new.connection &&
                            old.providers === new.providers &&
                            old.canReadUsage == new.canReadUsage
                    }
                    .map { state ->
                        val environment = state.environment?.takeIf { _ -> state.connection == ConnectionStatus.Connected }
                        environment?.let {
                            WidgetProjection(
                                it,
                                widgetProviders(state.providers),
                                state.canReadUsage,
                                state.providers.filter { p -> p.enabled }.map { p -> p.usageLimits?.checkedAt },
                            )
                        }
                    }
                    .distinctUntilChanged()
                combine(widgetInputs, environments) { projection, saved ->
                    projection?.copy(
                        environment = saved.firstOrNull { it.id == projection.environment.id } ?: projection.environment.forStorage(),
                    )
                }.distinctUntilChanged().collect { projection ->
                    if (projection != null) {
                        try {
                            val backgroundRefresh = resolveBackgroundRefresh(projection.environment, store.snapshot.value)
                            store.update {
                                mergeWidgetSnapshot(
                                    it,
                                    projection.environment,
                                    projection.providers,
                                    System.currentTimeMillis(),
                                    backgroundRefresh,
                                    checkMoved = true,
                                )
                            }
                            if (projection.canReadUsage) scope.launch {
                                try { if (usageWidgetsPlaced(context)) fetch() }
                                catch (e: CancellationException) { throw e }
                                catch (_: Exception) { /* Widget failures are isolated from the app connection. */ }
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { /* A later projection can retry storage. */ }
                    }
                }
            }
            scope.launch {
                // Only while the app is on screen. In the background the periodic WorkManager job keeps the widget current: it reads
                // through this client while the connection is open (UsageWidgetLiveConnection.refresh), or opens its own otherwise,
                // so no timer wakes the process here. Each visit checks placement once.
                UsageWidgetForeground.observe(context).collectLatest { foreground ->
                    if (!foreground) return@collectLatest
                    while (true) {
                        // Suspend until a readable connection exists instead of polling for one.
                        client.state.map { it.connection == ConnectionStatus.Connected && it.canReadUsage }.first { it }
                        var wait = WIDGET_UNPLACED_CHECK_MS
                        try {
                            if (refreshWidgetPlacement(context)) {
                                fetch()
                                val id = client.state.value.environment?.id
                                wait = if (id == null) WIDGET_FETCH_INTERVAL_MS
                                else throttle.waitMillis(id, System.currentTimeMillis()).coerceAtLeast(WIDGET_MIN_WAIT_MS)
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { /* Launcher/work scheduling failures must not affect the app. */ }
                        delay(wait)
                    }
                }
            }
        }
    }
    suspend fun report(report: UsageReport) { store.update { mergeWidgetReport(it, report, System.currentTimeMillis()) } }
    suspend fun forget(id: String) { store.update { it?.takeUnless { snapshot -> snapshot.environmentId == id } } }
    fun close() {
        if (UsageWidgetLiveConnection.state === liveState) UsageWidgetLiveConnection.state = null
        if (UsageWidgetLiveConnection.refresh === liveRefresh) UsageWidgetLiveConnection.refresh = null
    }

    private suspend fun fetch(force: Boolean = false) {
        val state = client.state.value
        val environment = state.environment ?: return
        if (state.connection != ConnectionStatus.Connected || !state.canReadUsage ||
            !throttle.acquire(environment.id, System.currentTimeMillis(), force)) return
        try {
            fetching.withLock { read(environment, state) }
        } catch (e: CancellationException) {
            // An interrupted read (scope or worker cancelled, timeout) must not hold the interval against the next one.
            throttle.release(environment.id)
            throw e
        }
    }

    private suspend fun read(environment: SavedEnvironment, state: ClientState) {
        var limitsFailed = false
        var reportsFailed = false
        try { client.refreshUsageLimits(automatic = true) } catch (e: CancellationException) { throw e } catch (_: Exception) { limitsFailed = true }
        val collectedReports = LinkedHashMap<UsageRange, UsageReport>(UsageRange.entries.size)
        val zoneId = ZoneId.systemDefault().id
        for (range in UsageRange.entries) {
            try {
                val provisional = client.usageReport(range, zoneId, false)
                collectedReports[range] = provisional
                if (provisional.refreshing) {
                    collectedReports[range] = client.usageReport(range, zoneId, true)
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { reportsFailed = true }
        }
        // Aggregate all ranges in memory and perform a single batched store.update() to avoid ~50 Glance IPC pushes.
        val latestState = client.state.value
        val activeProviders = if (latestState.environment?.id == environment.id) latestState.providers else state.providers
        val fullEnv = environments.value.firstOrNull { it.id == environment.id } ?: environment
        val backgroundRefresh = resolveBackgroundRefresh(fullEnv, store.snapshot.value)
        val failed = limitsFailed || reportsFailed
        val now = System.currentTimeMillis()
        store.update { old ->
            val currentEnvId = client.state.value.environment?.id
            if (currentEnvId != null && currentEnvId != environment.id) return@update old
            var next: UsageWidgetSnapshot? = mergeWidgetSnapshot(
                old,
                fullEnv.forStorage(),
                widgetProviders(activeProviders),
                now,
                backgroundRefresh,
            )
            for (report in collectedReports.values) {
                next = mergeWidgetReport(next, report, now)
            }
            next?.copy(
                lastError = if (failed) "Could not refresh usage." else null,
                lastErrorAtMillis = if (failed) now else null,
                updatedAtMillis = if (failed && old?.environmentId == environment.id) old.updatedAtMillis else now,
                limitsUpdatedAtMillis = if (limitsFailed) next.limitsUpdatedAtMillis else now,
            )
        }
    }
}
