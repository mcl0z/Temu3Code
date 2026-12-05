/* Wire shapes adapted from T3 Code `packages/contracts` (`project.ts`, `rpc.ts`, `orchestrationV2.ts`) (MIT).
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

const val PROJECTS_SEARCH_ENTRIES_METHOD = "projects.searchEntries"
const val PROJECTS_SEARCH_ENTRIES_MAX_LIMIT = 200
const val PROJECTS_SEARCH_ENTRIES_QUERY_MAX_LENGTH = 256
const val QUEUED_RUN_EDIT_COMMAND_TYPE = "queued-run.edit"

/** One workspace file or directory returned by `projects.searchEntries` (`ProjectEntry`). */
data class ProjectEntryMatch(
    val path: String,
    val kind: String,
) {
    val isDirectory: Boolean get() = kind == "directory"
}

/**
 * Builds the RPC payload for `projects.searchEntries` (`ProjectSearchEntriesInput`):
 * `{ cwd, query, limit }`, clamping [limit] to `1..200` and [query] to 256 chars.
 */
fun searchProjectEntriesPayload(cwd: String, query: String, limit: Int = 20): JsonObject {
    val trimmedCwd = cwd.trim()
    require(trimmedCwd.isNotEmpty()) { "cwd must not be blank" }
    return buildJsonObject {
        put("cwd", trimmedCwd)
        put("query", query.trim().take(PROJECTS_SEARCH_ENTRIES_QUERY_MAX_LENGTH))
        put("limit", limit.coerceIn(1, PROJECTS_SEARCH_ENTRIES_MAX_LIMIT))
    }
}

/**
 * Parses a `projects.searchEntries` response (`ProjectSearchEntriesResult`: `{ entries, truncated }`)
 * or raw entry array into [ProjectEntryMatch] items, ignoring blank paths.
 */
fun parseProjectEntriesResponse(raw: JsonElement): List<ProjectEntryMatch> {
    val entryObjects: List<JsonObject> = when (raw) {
        is JsonObject -> raw.objects("entries")
        is JsonArray -> raw.mapNotNull { it as? JsonObject }
        else -> emptyList()
    }
    return entryObjects.mapNotNull { obj ->
        val path = obj.string("path").trim()
        if (path.isEmpty()) return@mapNotNull null
        val kind = when (obj.string("kind").trim()) {
            "directory" -> "directory"
            else -> "file"
        }
        ProjectEntryMatch(path = path, kind = kind)
    }
}

/**
 * Builds the `orchestration.dispatchCommand` payload for editing a queued message (`queued-run.edit`).
 * Note: the server schema expects `runId` (not `queuedRunId`), and omitting `attachments` preserves
 * any existing attachments on the queued run.
 */
fun editQueuedRunCommand(
    threadId: String,
    queuedRunId: String,
    newText: String,
    commandId: String,
): JsonObject {
    require(threadId.isNotBlank()) { "threadId must not be blank" }
    require(queuedRunId.isNotBlank()) { "queuedRunId must not be blank" }
    require(commandId.isNotBlank()) { "commandId must not be blank" }
    return buildJsonObject {
        put("type", QUEUED_RUN_EDIT_COMMAND_TYPE)
        put("commandId", commandId)
        put("threadId", threadId)
        put("runId", queuedRunId)
        put("text", newText)
    }
}
