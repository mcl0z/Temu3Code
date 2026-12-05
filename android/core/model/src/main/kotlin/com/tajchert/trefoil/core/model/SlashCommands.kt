/* Slash command and skill catalog models adapted from T3 Code packages/contracts/src/server.ts (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

/** One provider-advertised slash command (e.g. `/compact`, `/usage`, `/plan`). */
data class ProviderSlashCommand(
    val name: String,
    val description: String? = null,
    val inputHint: String? = null,
)

/** One provider-advertised skill invocable from the composer (`$skill-name`). */
data class ProviderSkill(
    val name: String,
    val description: String? = null,
    val shortDescription: String? = null,
    val displayName: String? = null,
    val scope: String? = null,
    val userInvocable: Boolean = true,
)

/** Per-workspace slash commands and skills discovered for a provider instance (`ServerProviderWorkspaceSnapshot`). */
data class ProviderWorkspaceCommandSnapshot(
    val cwd: String,
    val checkedAt: String? = null,
    val slashCommands: List<ProviderSlashCommand> = emptyList(),
    val skills: List<ProviderSkill> = emptyList(),
    val slashCommandsPending: Boolean = false,
    val fetchedAtMillis: Long = 0L,
)

/** Slash commands and user-invocable skills advertised by one provider instance. */
data class ProviderCommandCatalog(
    val slashCommands: List<ProviderSlashCommand> = emptyList(),
    val skills: List<ProviderSkill> = emptyList(),
    val workspaceSnapshots: Map<String, ProviderWorkspaceCommandSnapshot> = emptyMap(),
    val workspaceRescannedAt: String? = null,
) {
    /** Finds the workspace snapshot matching [cwd], ignoring trailing path separators and Windows path case. */
    fun snapshotFor(cwd: String?): ProviderWorkspaceCommandSnapshot? {
        val target = cwd?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        workspaceSnapshots[target]?.let { return it }
        val normTarget = normalizeCommandCwd(target)
        return workspaceSnapshots.values.firstOrNull { sameCommandCwd(it.cwd, normTarget) }
    }

    /** Resolves slash commands for [cwd], preferring a matching workspace snapshot over the machine default. */
    fun slashCommandsFor(cwd: String?): List<ProviderSlashCommand> =
        snapshotFor(cwd)?.slashCommands ?: slashCommands

    /** Resolves user-invocable skills for [cwd], preferring a matching workspace snapshot over the machine default. */
    fun skillsFor(cwd: String?): List<ProviderSkill> =
        snapshotFor(cwd)?.skills ?: skills
}

private fun normalizeCommandCwd(path: String): String {
    val trimmed = path.trim()
    if (trimmed == "/" || trimmed == "\\") return trimmed
    return trimmed.trimEnd('/', '\\').ifEmpty { trimmed }
}

private fun sameCommandCwd(a: String, normalizedB: String): Boolean {
    val normA = normalizeCommandCwd(a)
    if (normA == normalizedB) return true
    val windowsLike = normA.contains('\\') || normalizedB.contains('\\') ||
        (normA.length >= 2 && normA[1] == ':') || (normalizedB.length >= 2 && normalizedB[1] == ':')
    return windowsLike && normA.replace('/', '\\').equals(normalizedB.replace('/', '\\'), ignoreCase = true)
}
