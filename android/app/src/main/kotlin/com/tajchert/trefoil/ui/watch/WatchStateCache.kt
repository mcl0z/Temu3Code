package com.tajchert.trefoil.ui.watch

import androidx.compose.runtime.staticCompositionLocalOf
import com.tajchert.trefoil.core.model.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Platform storage hook for persisting Watch home snapshots (threads & projects) across cold
 * restarts and background kills while keeping `ui/watch` 100% Compose Multiplatform compatible.
 */
data class WatchCacheStorage(
    val readJson: () -> String? = { null },
    val writeJson: (String) -> Unit = {},
)

val LocalWatchCacheStorage = staticCompositionLocalOf { WatchCacheStorage() }

@Serializable
private data class WatchDiskEnvCache(
    val threads: List<ThreadSummary> = emptyList(),
    val projects: List<Project> = emptyList(),
)

@Serializable
private data class WatchDiskCachePayload(
    val version: Int = 1,
    val lastEnvId: String? = null,
    val envs: Map<String, WatchDiskEnvCache> = emptyMap(),
)

/**
 * Two-tier Watch snapshot cache:
 * 1. Disk-persisted home list (`threads` & `projects` per machine) loaded synchronously on cold
 *    start so Watch home opens instantly with cached conversations even offline or after process kill.
 * 2. In-memory LRU cache of the last 20 opened conversations (`messages`, `activities`, `runs`,
 *    model & runtime selection) so jumping back and forth never flashes blank screens.
 */
internal class WatchStateCache(
    private val storage: WatchCacheStorage = WatchCacheStorage(),
    private val maxCachedThreads: Int = 20,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private data class HomeSnapshot(
        val threads: List<ThreadSummary>,
        val projects: List<Project>,
        val models: List<ModelOption> = emptyList(),
        val providers: List<ProviderInstance> = emptyList(),
    )

    private data class ThreadSnapshot(
        val messages: List<ConversationMessage>,
        val activities: List<ToolActivity>,
        val runs: List<ConversationRun>,
        val selectedModel: ModelOption?,
        val selectedModelOptions: ModelOptionValues,
        val selectedRuntimeMode: RuntimeMode?,
    )

    private val homeByEnv = LinkedHashMap<String, HomeSnapshot>()
    private val threadSnapshots = LinkedHashMap<String, ThreadSnapshot>(maxCachedThreads + 1, 0.75f, true)
    private var lastEnvId: String? = null
    private var lastRecordedEnvId: String? = null
    private var lastRecordedThreads: List<ThreadSummary>? = null
    private var lastRecordedProjects: List<Project>? = null
    private var lastRecordedModels: List<ModelOption>? = null
    private var lastRecordedProviders: List<ProviderInstance>? = null
    private var lastRecordedThreadId: String? = null
    private var lastRecordedMessages: List<ConversationMessage>? = null
    private var lastRecordedActivities: List<ToolActivity>? = null
    private var lastDiskSignature: String = ""
    @Volatile
    private var pendingPersistPayload: WatchDiskCachePayload? = null
    @Volatile
    private var pendingPersistSig: String = ""
    @Volatile
    private var diskLoaded: Boolean = false

    /**
     * Loads persisted home snapshots off the main thread so cold-start first frame never blocks on
     * disk I/O or JSON decoding. Returns true when cached data was populated.
     */
    fun loadFromDiskIfNeeded(): Boolean {
        if (diskLoaded) return false
        diskLoaded = true
        val raw = runCatching { storage.readJson() }.getOrNull()
        if (raw.isNullOrBlank()) return false
        val payload = runCatching { json.decodeFromString<WatchDiskCachePayload>(raw) }.getOrNull() ?: return false
        var populated = false
        synchronized(homeByEnv) {
            if (lastEnvId == null) lastEnvId = payload.lastEnvId
            payload.envs.forEach { (envId, envCache) ->
                if (!homeByEnv.containsKey(envId) && (envCache.threads.isNotEmpty() || envCache.projects.isNotEmpty())) {
                    homeByEnv[envId] = HomeSnapshot(
                        threads = envCache.threads,
                        projects = envCache.projects,
                    )
                    populated = true
                }
            }
        }
        return populated
    }

    /**
     * Records live snapshots into memory with O(1) reference checks (zero JSON serialization on UI thread).
     * Returns a signature string that changes only when disk persistence should be scheduled asynchronously.
     */
    fun record(state: ClientState): String {
        val envId = state.environment?.id ?: return pendingPersistSig
        lastEnvId = envId

        val homeChanged = envId != lastRecordedEnvId ||
            state.threads !== lastRecordedThreads ||
            state.projects !== lastRecordedProjects ||
            state.models !== lastRecordedModels ||
            state.providers !== lastRecordedProviders

        if (homeChanged) {
            lastRecordedEnvId = envId
            lastRecordedThreads = state.threads
            lastRecordedProjects = state.projects
            lastRecordedModels = state.models
            lastRecordedProviders = state.providers

            val prevHome = synchronized(homeByEnv) { homeByEnv[envId] }
            val nextThreads = if (state.threads.isNotEmpty()) state.threads else prevHome?.threads.orEmpty()
            val nextProjects = if (state.projects.isNotEmpty()) state.projects else prevHome?.projects.orEmpty()
            val nextModels = if (state.models.isNotEmpty()) state.models else prevHome?.models.orEmpty()
            val nextProviders = if (state.providers.isNotEmpty()) state.providers else prevHome?.providers.orEmpty()
            if (nextThreads.isNotEmpty() || nextProjects.isNotEmpty() || nextModels.isNotEmpty()) {
                synchronized(homeByEnv) {
                    homeByEnv[envId] = HomeSnapshot(
                        threads = nextThreads,
                        projects = nextProjects,
                        models = nextModels,
                        providers = nextProviders,
                    )
                }
                stagePersistPayloadIfChanged(envId, nextThreads, nextProjects)
            }
        }

        val tid = state.selectedThreadId
        val threadChanged = tid != lastRecordedThreadId ||
            state.messages !== lastRecordedMessages ||
            state.activities !== lastRecordedActivities
        if (threadChanged && !tid.isNullOrBlank() && (state.messages.isNotEmpty() || state.activities.isNotEmpty())) {
            lastRecordedThreadId = tid
            lastRecordedMessages = state.messages
            lastRecordedActivities = state.activities
            val key = "$envId:$tid"
            threadSnapshots[key] = ThreadSnapshot(
                messages = state.messages,
                activities = state.activities,
                runs = state.runs,
                selectedModel = state.selectedModel,
                selectedModelOptions = state.selectedModelOptions,
                selectedRuntimeMode = state.selectedRuntimeMode,
            )
            while (threadSnapshots.size > maxCachedThreads) {
                val eldest = threadSnapshots.entries.iterator().next().key
                threadSnapshots.remove(eldest)
            }
        }
        return pendingPersistSig
    }

    private fun stagePersistPayloadIfChanged(envId: String, threads: List<ThreadSummary>, projects: List<Project>) {
        if (threads.isEmpty() && projects.isEmpty()) return
        val topThreads = threads.take(80)
        val sig = "$envId:${topThreads.size}:${topThreads.firstOrNull()?.id}:${topThreads.firstOrNull()?.updatedAt}:${projects.size}"
        if (sig == lastDiskSignature || sig == pendingPersistSig) return
        pendingPersistSig = sig
        pendingPersistPayload = WatchDiskCachePayload(
            version = 1,
            lastEnvId = lastEnvId,
            envs = synchronized(homeByEnv) {
                homeByEnv.entries.take(6).associate { (id, snap) ->
                    id to WatchDiskEnvCache(
                        threads = snap.threads.take(80),
                        projects = snap.projects.take(40),
                    )
                }
            },
        )
    }

    /** Encodes and persists the latest staged payload on a background dispatcher. */
    fun flushPendingToDisk() {
        val payload = pendingPersistPayload ?: return
        val sig = pendingPersistSig
        if (sig == lastDiskSignature) return
        lastDiskSignature = sig
        pendingPersistPayload = null
        runCatching { storage.writeJson(json.encodeToString(payload)) }
    }

    /** Applies cached home list & active conversation timeline whenever live data is temporarily empty. */
    fun merge(
        state: ClientState,
        activeThreadId: String?,
        savedEnvironments: List<SavedEnvironment> = emptyList(),
    ): ClientState {
        val envId = state.environment?.id
            ?: lastEnvId?.takeIf { id -> savedEnvironments.any { it.id == id } }
            ?: savedEnvironments.firstOrNull()?.id
            ?: return state
        val home = synchronized(homeByEnv) { homeByEnv[envId] }
        var merged = state
        if (merged.environment == null) {
            savedEnvironments.firstOrNull { it.id == envId }?.let { merged = merged.copy(environment = it) }
        }
        if (home != null) {
            val needThreads = merged.threads.isEmpty() && home.threads.isNotEmpty()
            val needProjects = merged.projects.isEmpty() && home.projects.isNotEmpty()
            val needModels = merged.models.isEmpty() && home.models.isNotEmpty()
            val needProviders = merged.providers.isEmpty() && home.providers.isNotEmpty()
            if (needThreads || needProjects || needModels || needProviders) {
                merged = merged.copy(
                    threads = if (needThreads) home.threads else merged.threads,
                    projects = if (needProjects) home.projects else merged.projects,
                    models = if (needModels) home.models else merged.models,
                    providers = if (needProviders) home.providers else merged.providers,
                )
            }
        }
        val targetTid = activeThreadId ?: merged.selectedThreadId
        if (!targetTid.isNullOrBlank() && merged.messages.isEmpty() && merged.activities.isEmpty()) {
            val cachedThread = threadSnapshots["$envId:$targetTid"]
            if (cachedThread != null) {
                merged = merged.copy(
                    selectedThreadId = targetTid,
                    messages = cachedThread.messages,
                    activities = cachedThread.activities,
                    runs = if (merged.runs.isEmpty()) cachedThread.runs else merged.runs,
                    selectedModel = merged.selectedModel ?: cachedThread.selectedModel,
                    selectedModelOptions = if (merged.selectedModelOptions.isEmpty()) cachedThread.selectedModelOptions else merged.selectedModelOptions,
                    selectedRuntimeMode = merged.selectedRuntimeMode ?: cachedThread.selectedRuntimeMode,
                )
            }
        }
        return merged
    }
}
