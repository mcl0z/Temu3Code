package com.tajchert.trefoil.ui.watch

import androidx.compose.runtime.staticCompositionLocalOf
import com.tajchert.trefoil.core.model.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicReference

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
 * 2. In-memory LRU cache of the last [maxCachedThreads] opened conversations (`messages`, `activities`, `runs`,
 *    model & runtime selection) so jumping back and forth never flashes blank screens.
 */
internal class WatchStateCache(
    private val storage: WatchCacheStorage = WatchCacheStorage(),
    private val maxCachedThreads: Int = 5,
    private val maxMessagesPerThread: Int = 120,
    private val maxActivitiesPerThread: Int = 200,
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

    private data class PendingPersist(
        val sig: String,
        val payload: WatchDiskCachePayload,
    )

    private val homeByEnv = LinkedHashMap<String, HomeSnapshot>()
    private val forgottenEnvIds = HashSet<String>()
    private val threadSnapshots = LinkedHashMap<String, ThreadSnapshot>(maxCachedThreads + 1, 0.75f, true)
    private val diskLoadLock = Any()
    private var diskLoadAttempted: Boolean = false
    private var lastEnvId: String? = null
    private var lastRecordedEnvId: String? = null
    private var lastRecordedThreads: List<ThreadSummary>? = null
    private var lastRecordedProjects: List<Project>? = null
    private var lastRecordedModels: List<ModelOption>? = null
    private var lastRecordedProviders: List<ProviderInstance>? = null
    private var lastRecordedShellAuthoritative: Boolean = false
    private var lastRecordedThreadId: String? = null
    private var lastRecordedMessages: List<ConversationMessage>? = null
    private var lastRecordedActivities: List<ToolActivity>? = null
    private var lastRecordedRuns: List<ConversationRun>? = null
    private var lastRecordedSelectedModel: ModelOption? = null
    private var lastRecordedSelectedModelOptions: ModelOptionValues? = null
    private var lastRecordedSelectedRuntimeMode: RuntimeMode? = null
    @Volatile
    private var lastDiskSignature: String = ""
    @Volatile
    private var lastStagedSig: String = ""
    private val pendingPersist = AtomicReference<PendingPersist?>(null)
    @Volatile
    private var diskLoaded: Boolean = false

    /**
     * Loads persisted home snapshots off the main thread so cold-start first frame never blocks on
     * disk I/O or JSON decoding. Returns true when cached data was populated.
     */
    fun loadFromDiskIfNeeded(): Boolean {
        synchronized(diskLoadLock) {
            if (diskLoadAttempted) return false
            diskLoadAttempted = true
            var populated = false
            val raw = runCatching { storage.readJson() }.getOrNull()
            val payload = if (!raw.isNullOrBlank()) {
                runCatching { json.decodeFromString<WatchDiskCachePayload>(raw) }.getOrNull()
            } else {
                null
            }
            if (payload != null) {
                synchronized(homeByEnv) {
                    if (lastEnvId == null && payload.lastEnvId !in forgottenEnvIds) {
                        lastEnvId = payload.lastEnvId
                    }
                    payload.envs.forEach { (envId, envCache) ->
                        if (envId !in forgottenEnvIds &&
                            !homeByEnv.containsKey(envId) &&
                            (envCache.threads.isNotEmpty() || envCache.projects.isNotEmpty())
                        ) {
                            homeByEnv[envId] = HomeSnapshot(
                                threads = envCache.threads,
                                projects = envCache.projects,
                            )
                            populated = true
                        }
                    }
                }
            }
            val staged = pendingPersist.get()
            if (staged != null) {
                pendingPersist.compareAndSet(staged, staged.copy(payload = buildDiskPayload()))
            }
            diskLoaded = true
            return populated
        }
    }

    /**
     * Records live snapshots into memory with O(1) reference checks (zero JSON serialization on UI thread).
     * Returns a signature string that changes only when disk persistence should be scheduled asynchronously.
     */
    fun record(state: ClientState): String {
        val envId = state.environment?.id ?: return lastStagedSig
        synchronized(homeByEnv) {
            forgottenEnvIds.remove(envId)
            lastEnvId = envId
        }

        val shellAuthoritative = state.shellLive || state.shellLoaded
        val homeChanged = envId != lastRecordedEnvId ||
            state.threads !== lastRecordedThreads ||
            state.projects !== lastRecordedProjects ||
            state.models !== lastRecordedModels ||
            state.providers !== lastRecordedProviders ||
            shellAuthoritative != lastRecordedShellAuthoritative

        if (homeChanged) {
            lastRecordedEnvId = envId
            lastRecordedThreads = state.threads
            lastRecordedProjects = state.projects
            lastRecordedModels = state.models
            lastRecordedProviders = state.providers
            lastRecordedShellAuthoritative = shellAuthoritative

            val prevHome = synchronized(homeByEnv) { homeByEnv[envId] }
            val nextThreads = if (state.threads.isNotEmpty() || shellAuthoritative) state.threads else prevHome?.threads.orEmpty()
            val nextProjects = if (state.projects.isNotEmpty() || shellAuthoritative) state.projects else prevHome?.projects.orEmpty()
            val nextModels = if (state.models.isNotEmpty()) state.models else prevHome?.models.orEmpty()
            val nextProviders = if (state.providers.isNotEmpty()) state.providers else prevHome?.providers.orEmpty()
            if (nextThreads.isNotEmpty() || nextProjects.isNotEmpty() || nextModels.isNotEmpty() || (shellAuthoritative && prevHome != null)) {
                synchronized(homeByEnv) {
                    homeByEnv[envId] = HomeSnapshot(
                        threads = nextThreads,
                        projects = nextProjects,
                        models = nextModels,
                        providers = nextProviders,
                    )
                }
                stagePersistPayloadIfChanged(envId, nextThreads, nextProjects, allowEmpty = shellAuthoritative)
            }
        }

        val tid = state.selectedThreadId
        val threadChanged = tid != lastRecordedThreadId ||
            state.messages !== lastRecordedMessages ||
            state.activities !== lastRecordedActivities ||
            state.runs !== lastRecordedRuns ||
            state.selectedModel != lastRecordedSelectedModel ||
            state.selectedModelOptions != lastRecordedSelectedModelOptions ||
            state.selectedRuntimeMode != lastRecordedSelectedRuntimeMode
        if (threadChanged && !tid.isNullOrBlank()) {
            val key = "$envId:$tid"
            val hasTimeline = state.messages.isNotEmpty() || state.activities.isNotEmpty()
            synchronized(threadSnapshots) {
                val prev = threadSnapshots[key]
                if (hasTimeline || prev != null) {
                    lastRecordedThreadId = tid
                    lastRecordedMessages = state.messages
                    lastRecordedActivities = state.activities
                    lastRecordedRuns = state.runs
                    lastRecordedSelectedModel = state.selectedModel
                    lastRecordedSelectedModelOptions = state.selectedModelOptions
                    lastRecordedSelectedRuntimeMode = state.selectedRuntimeMode
                    val cappedMessages = if (state.messages.size > maxMessagesPerThread) state.messages.takeLast(maxMessagesPerThread) else state.messages
                    val cappedActivities = if (state.activities.size > maxActivitiesPerThread) state.activities.takeLast(maxActivitiesPerThread) else state.activities
                    threadSnapshots[key] = ThreadSnapshot(
                        messages = if (hasTimeline) cappedMessages else prev!!.messages,
                        activities = if (hasTimeline) cappedActivities else prev!!.activities,
                        runs = if (state.runs.isNotEmpty() || hasTimeline) state.runs else prev?.runs.orEmpty(),
                        selectedModel = state.selectedModel ?: prev?.selectedModel,
                        selectedModelOptions = if (state.selectedModelOptions.isNotEmpty() || state.selectedModel != null) {
                            state.selectedModelOptions
                        } else {
                            prev?.selectedModelOptions.orEmpty()
                        },
                        selectedRuntimeMode = state.selectedRuntimeMode ?: prev?.selectedRuntimeMode,
                    )
                    while (threadSnapshots.size > maxCachedThreads) {
                        val eldest = threadSnapshots.entries.iterator().next().key
                        threadSnapshots.remove(eldest)
                    }
                }
            }
        }
        return lastStagedSig
    }

    /** Removes an environment from both memory and persisted disk cache and triggers a disk flush. */
    fun forgetEnvironment(environmentId: String) {
        val removedHome = synchronized(homeByEnv) {
            forgottenEnvIds.add(environmentId)
            val removed = homeByEnv.remove(environmentId) != null
            if (lastEnvId == environmentId) {
                lastEnvId = homeByEnv.keys.firstOrNull()
            }
            removed
        }
        synchronized(threadSnapshots) {
            val prefix = "$environmentId:"
            val iter = threadSnapshots.entries.iterator()
            while (iter.hasNext()) {
                if (iter.next().key.startsWith(prefix)) iter.remove()
            }
        }
        if (lastRecordedEnvId == environmentId) {
            lastRecordedEnvId = null
            lastRecordedThreads = null
            lastRecordedProjects = null
            lastRecordedModels = null
            lastRecordedProviders = null
            lastRecordedShellAuthoritative = false
            lastRecordedThreadId = null
            lastRecordedMessages = null
            lastRecordedActivities = null
            lastRecordedRuns = null
            lastRecordedSelectedModel = null
            lastRecordedSelectedModelOptions = null
            lastRecordedSelectedRuntimeMode = null
        }
        if (removedHome || lastDiskSignature.isNotEmpty()) {
            val remaining = synchronized(homeByEnv) { homeByEnv.keys.joinToString(",") }
            val sig = "forget:$environmentId:$remaining:${lastEnvId.orEmpty()}"
            lastStagedSig = sig
            pendingPersist.set(PendingPersist(sig, buildDiskPayload()))
            if (diskLoaded) {
                flushPendingToDisk()
            }
        }
    }

    private fun buildDiskPayload(): WatchDiskCachePayload = WatchDiskCachePayload(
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

    private fun stagePersistPayloadIfChanged(
        envId: String,
        threads: List<ThreadSummary>,
        projects: List<Project>,
        allowEmpty: Boolean = false,
    ) {
        if (!allowEmpty && threads.isEmpty() && projects.isEmpty()) return
        val topThreads = threads.take(80)
        var hash = 17
        val sampleCount = minOf(topThreads.size, 20)
        for (i in 0 until sampleCount) {
            val t = topThreads[i]
            hash = 31 * hash + t.id.hashCode()
            hash = 31 * hash + t.updatedAt.hashCode()
            hash = 31 * hash + t.status.hashCode()
            hash = 31 * hash + t.pendingRequestKind.hashCode()
        }
        val sig = "$envId:${topThreads.size}:$hash:${projects.size}"
        if (sig == lastDiskSignature || sig == lastStagedSig) return
        lastStagedSig = sig
        pendingPersist.set(PendingPersist(sig, buildDiskPayload()))
    }

    /** Encodes and persists the latest staged payload on a background dispatcher. */
    fun flushPendingToDisk() {
        if (!diskLoaded) return
        val pending = pendingPersist.getAndSet(null) ?: return
        if (pending.sig == lastDiskSignature) return
        val ok = runCatching { storage.writeJson(json.encodeToString(pending.payload)) }.isSuccess
        if (ok) {
            lastDiskSignature = pending.sig
        } else {
            pendingPersist.compareAndSet(null, pending)
        }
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
        val shellAuthoritative = merged.shellLive || merged.shellLoaded
        if (home != null) {
            val needThreads = !shellAuthoritative && merged.threads.isEmpty() && home.threads.isNotEmpty()
            val needProjects = !shellAuthoritative && merged.projects.isEmpty() && home.projects.isNotEmpty()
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
        if (!targetTid.isNullOrBlank()) {
            val switchingThread = activeThreadId != null && merged.selectedThreadId != activeThreadId
            if (switchingThread) {
                val cachedThread = synchronized(threadSnapshots) { threadSnapshots["$envId:$targetTid"] }
                merged = if (cachedThread != null) {
                    merged.copy(
                        selectedThreadId = targetTid,
                        canRead = false,
                        canWrite = false,
                        messages = cachedThread.messages,
                        activities = cachedThread.activities,
                        runs = cachedThread.runs,
                        requests = emptyList(),
                        activeRunId = null,
                        selectedModel = cachedThread.selectedModel ?: merged.selectedModel,
                        selectedModelOptions = cachedThread.selectedModelOptions,
                        selectedRuntimeMode = cachedThread.selectedRuntimeMode ?: merged.selectedRuntimeMode,
                    )
                } else {
                    merged.copy(
                        selectedThreadId = targetTid,
                        canRead = false,
                        canWrite = false,
                        messages = emptyList(),
                        activities = emptyList(),
                        runs = emptyList(),
                        requests = emptyList(),
                        activeRunId = null,
                    )
                }
            } else if (merged.messages.isEmpty() && merged.activities.isEmpty()) {
                val cachedThread = synchronized(threadSnapshots) { threadSnapshots["$envId:$targetTid"] }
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
        }
        return merged
    }
}
