package com.tajchert.trefoil.ui.watch

import com.tajchert.trefoil.core.model.*

/**
 * Lightweight in-memory snapshot cache for the Watch UI so home lists and recently opened
 * conversations render immediately during watch wake-up, reconnects, or rapid back/forth jumps
 * without flashing empty screens while fresh server data arrives.
 */
internal class WatchStateCache(
    private val maxCachedThreads: Int = 20,
) {
    private data class HomeSnapshot(
        val threads: List<ThreadSummary>,
        val projects: List<Project>,
        val models: List<ModelOption>,
        val providers: List<ProviderInstance>,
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

    fun record(state: ClientState) {
        val envId = state.environment?.id ?: return
        val prevHome = homeByEnv[envId]
        val nextThreads = if (state.threads.isNotEmpty()) state.threads else prevHome?.threads.orEmpty()
        val nextProjects = if (state.projects.isNotEmpty()) state.projects else prevHome?.projects.orEmpty()
        val nextModels = if (state.models.isNotEmpty()) state.models else prevHome?.models.orEmpty()
        val nextProviders = if (state.providers.isNotEmpty()) state.providers else prevHome?.providers.orEmpty()
        if (nextThreads.isNotEmpty() || nextProjects.isNotEmpty() || nextModels.isNotEmpty()) {
            homeByEnv[envId] = HomeSnapshot(
                threads = nextThreads,
                projects = nextProjects,
                models = nextModels,
                providers = nextProviders,
            )
        }

        val tid = state.selectedThreadId
        if (!tid.isNullOrBlank() && (state.messages.isNotEmpty() || state.activities.isNotEmpty())) {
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
    }

    /** Applies cached home list & active conversation timeline whenever live data is temporarily empty. */
    fun merge(state: ClientState, activeThreadId: String?): ClientState {
        val envId = state.environment?.id ?: return state
        val home = homeByEnv[envId]
        var merged = state
        if (home != null) {
            if (merged.threads.isEmpty() && home.threads.isNotEmpty()) merged = merged.copy(threads = home.threads)
            if (merged.projects.isEmpty() && home.projects.isNotEmpty()) merged = merged.copy(projects = home.projects)
            if (merged.models.isEmpty() && home.models.isNotEmpty()) merged = merged.copy(models = home.models)
            if (merged.providers.isEmpty() && home.providers.isNotEmpty()) merged = merged.copy(providers = home.providers)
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
