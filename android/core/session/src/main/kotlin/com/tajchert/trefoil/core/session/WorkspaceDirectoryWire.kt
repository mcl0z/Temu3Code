/* Wire shapes adapted from T3 Code `packages/contracts` (`filesystem.ts`, `project.ts`, `rpc.ts`) (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.protocol.objects
import com.tajchert.trefoil.core.protocol.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

const val FILESYSTEM_BROWSE_METHOD = "filesystem.browse"
const val PROJECTS_MUTATE_METHOD = "projects.mutate"
const val PROJECT_CREATE_MUTATION_TYPE = "project.create"
const val FILESYSTEM_PATH_MAX_LENGTH = 512

/** One subdirectory entry returned by `filesystem.browse`. */
data class FilesystemBrowseEntry(
    val name: String,
    val fullPath: String,
)

/** Directory listing returned by `filesystem.browse`. */
data class FilesystemBrowseResult(
    val parentPath: String,
    val entries: List<FilesystemBrowseEntry>,
)

/** Builds the RPC input for `filesystem.browse`: `{ partialPath, cwd? }`. */
fun filesystemBrowsePayload(partialPath: String, cwd: String? = null): JsonObject {
    val trimmedPath = partialPath.trim().take(FILESYSTEM_PATH_MAX_LENGTH)
    require(trimmedPath.isNotEmpty()) { "partialPath must not be blank" }
    val trimmedCwd = cwd?.trim()?.take(FILESYSTEM_PATH_MAX_LENGTH)?.takeIf { it.isNotEmpty() }
    return buildJsonObject {
        put("partialPath", trimmedPath)
        if (trimmedCwd != null) put("cwd", trimmedCwd)
    }
}

/** Parses `FilesystemBrowseResult` (`{ parentPath, entries: [{ name, fullPath }] }`). */
fun parseFilesystemBrowseResponse(raw: JsonElement): FilesystemBrowseResult {
    val obj = raw as? JsonObject ?: return FilesystemBrowseResult("", emptyList())
    val parentPath = obj.string("parentPath").trim()
    val rawEntries = when (val list = obj["entries"]) {
        is JsonArray -> list.mapNotNull { it as? JsonObject }
        else -> obj.objects("entries")
    }
    val entries = rawEntries.mapNotNull { entry ->
        val name = entry.string("name").trim()
        val fullPath = entry.string("fullPath").trim()
        if (name.isEmpty() || fullPath.isEmpty()) null else FilesystemBrowseEntry(name, fullPath)
    }
    return FilesystemBrowseResult(parentPath = parentPath, entries = entries)
}

/** Builds the `projects.mutate` payload for `project.create`. */
fun projectCreateMutationPayload(
    commandId: String,
    projectId: String,
    title: String,
    workspaceRoot: String,
    createWorkspaceRootIfMissing: Boolean = false,
): JsonObject {
    val cleanCommandId = commandId.trim()
    val cleanProjectId = projectId.trim()
    val cleanRoot = workspaceRoot.trim()
    val cleanTitle = title.trim().ifEmpty { workspaceDirectoryTitle(cleanRoot) }
    require(cleanCommandId.isNotEmpty()) { "commandId must not be blank" }
    require(cleanProjectId.isNotEmpty()) { "projectId must not be blank" }
    require(cleanRoot.isNotEmpty()) { "workspaceRoot must not be blank" }
    return buildJsonObject {
        put("type", PROJECT_CREATE_MUTATION_TYPE)
        put("commandId", cleanCommandId)
        put("projectId", cleanProjectId)
        put("title", cleanTitle)
        put("workspaceRoot", cleanRoot)
        if (createWorkspaceRootIfMissing) put("createWorkspaceRootIfMissing", true)
    }
}

/** Normalizes a workspace directory path for equality comparisons (strips trailing separators except roots). */
fun normalizeWorkspaceDirectoryPath(path: String): String {
    val trimmed = path.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed == "/" || trimmed == "\\" || trimmed == "~") return trimmed
    if (trimmed == "~/" || trimmed == "~\\") return "~"
    // Windows drive roots like "C:\" or "C:/"
    if (trimmed.length == 3 && trimmed[1] == ':' && (trimmed[2] == '\\' || trimmed[2] == '/')) {
        return "${trimmed[0].uppercaseChar()}:${trimmed[2]}"
    }
    val stripped = trimmed.trimEnd('/', '\\')
    return when {
        stripped.isEmpty() -> if (trimmed.startsWith("\\")) "\\" else "/"
        stripped.length == 2 && stripped[1] == ':' -> "${stripped[0].uppercaseChar()}:\\"
        else -> stripped
    }
}

/** True when two workspace directory paths refer to the same directory. */
fun sameWorkspaceDirectory(a: String, b: String): Boolean {
    val na = normalizeWorkspaceDirectoryPath(a)
    val nb = normalizeWorkspaceDirectoryPath(b)
    if (na.isEmpty() || nb.isEmpty()) return false
    val windowsLike = (na.length >= 2 && na[1] == ':') || (nb.length >= 2 && nb[1] == ':') || na.contains('\\') || nb.contains('\\')
    return if (windowsLike) {
        na.replace('/', '\\').equals(nb.replace('/', '\\'), ignoreCase = true)
    } else {
        na == nb
    }
}

/** Derives a human-readable project title from the last segment of [path]. */
fun workspaceDirectoryTitle(path: String): String {
    val normalized = normalizeWorkspaceDirectoryPath(path)
    if (normalized.isEmpty()) return "Workspace"
    val last = normalized.split('/', '\\').lastOrNull { it.isNotEmpty() }
    return last?.takeIf { it != "~" && !it.endsWith(':') } ?: normalized
}

/** Returns the parent directory of [path], or null if [path] is already a filesystem root. */
fun parentDirectoryPath(path: String): String? {
    val normalized = normalizeWorkspaceDirectoryPath(path)
    if (normalized.isEmpty() || normalized == "/" || normalized == "\\" || normalized == "~") return null
    if (normalized.length == 3 && normalized[1] == ':' && (normalized[2] == '\\' || normalized[2] == '/')) return null
    val slashIndex = maxOf(normalized.lastIndexOf('/'), normalized.lastIndexOf('\\'))
    if (slashIndex < 0) return null
    if (slashIndex == 0) return normalized.substring(0, 1)
    val parent = normalized.substring(0, slashIndex)
    return if (parent.length == 2 && parent[1] == ':') "$parent\\" else parent
}

/** Formats a directory path so `filesystem.browse` lists its children rather than its siblings. */
fun directoryBrowsePartialPath(path: String): String {
    val trimmed = path.trim()
    if (trimmed.isEmpty()) return "~/"
    if (trimmed.endsWith('/') || trimmed.endsWith('\\')) return trimmed
    val sep = if (trimmed.contains('\\') && !trimmed.contains('/')) '\\' else '/'
    return "$trimmed$sep"
}
