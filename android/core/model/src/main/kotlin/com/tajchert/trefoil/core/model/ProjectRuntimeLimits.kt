package com.tajchert.trefoil.core.model

data class ProjectRuntimeTarget(
    val environmentId: String, val projectId: String, val instanceId: String, val cwd: String,
    val forModelPicker: Boolean = false, val threadId: String? = null,
)

enum class RuntimeModeLimitReason(val wire: String) {
    Managed("managed-settings"), User("user-settings"), Project("project-settings"), Settings("settings"),
}

/** Use the same effective provider as a new draft, including project overrides and quota fallback. */
fun ClientState.projectRuntimeTarget(projectId: String): ProjectRuntimeTarget? {
    if (!shellLive || connection != ConnectionStatus.Connected || projectId.isBlank()) return null
    val env = environment?.id?.takeIf { it.isNotBlank() } ?: return null
    val cwd = projects.firstOrNull { it.id == projectId }?.path?.takeIf { it.isNotBlank() } ?: return null
    val instance = newThreadSettings(projectId).model?.instanceId?.takeIf { it.isNotBlank() } ?: return null
    return ProjectRuntimeTarget(env, projectId, instance, cwd)
}

/** Resolve the chosen provider against a live project, including a selected thread's worktree. */
fun ClientState.pickerRuntimeTarget(projectId: String?, instanceId: String?, threadId: String?): ProjectRuntimeTarget? {
    if (!shellLive || connection != ConnectionStatus.Connected || instanceId.isNullOrBlank()) return null
    val env = environment?.id?.takeIf { it.isNotBlank() } ?: return null
    if (models.none { it.instanceId == instanceId }) return null
    val thread = if (threadId == null) null else findThread(threadId)?.takeIf { it.id == selectedThreadId } ?: return null
    val project = findProject(thread?.projectId ?: projectId) ?: return null
    val path = thread?.worktreePath?.takeIf { it.isNotBlank() } ?: project.path.takeIf { it.isNotBlank() } ?: return null
    return ProjectRuntimeTarget(env, project.id, instanceId, path, forModelPicker = true, threadId = threadId)
}

/** Provider restrictions can narrow, but never relax, the managed runtime ceiling. */
fun ClientState.pickerLimits(provider: Map<RuntimeMode, RuntimeModeLimitReason>): Map<RuntimeMode, RuntimeModeLimitReason> {
    val ceiling = maxRuntimeMode ?: return provider
    // T3 providerPolicy.ts orders these from approval-required through full-access.
    return provider + RuntimeMode.entries.filter { it > ceiling }.associateWith { RuntimeModeLimitReason.Managed }
}
