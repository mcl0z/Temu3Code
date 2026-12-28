package com.tajchert.trefoil.core.model

data class ProjectRuntimeTarget(val environmentId: String, val projectId: String, val instanceId: String, val cwd: String)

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
