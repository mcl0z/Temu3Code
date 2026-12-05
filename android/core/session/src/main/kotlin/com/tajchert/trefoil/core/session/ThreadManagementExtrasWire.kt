/* Wire shapes adapted from T3 Code `packages/contracts/src/orchestrationV2.ts` and
 * `packages/client-runtime/src/state/threadCommands.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.protocol.objects
import com.tajchert.trefoil.core.protocol.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

const val ORCHESTRATION_SEARCH_THREAD_METHOD = "orchestration.searchThread"
const val THREAD_ARCHIVE_COMMAND_TYPE = "thread.archive"
const val THREAD_UNARCHIVE_COMMAND_TYPE = "thread.unarchive"
const val THREAD_DELETE_COMMAND_TYPE = "thread.delete"
const val THREAD_METADATA_UPDATE_COMMAND_TYPE = "thread.metadata.update"
const val THREAD_FIND_QUERY_MAX_LENGTH = 200
private const val LOCAL_SNIPPET_MAX_CHARS = 160
private const val LOCAL_SNIPPET_LEAD_CHARS = 48

/**
 * Builds the `orchestration.dispatchCommand` payload to regenerate a thread's title via AI:
 * `{ type: "thread.metadata.update", commandId, threadId, regenerateTitle: true }`.
 */
fun regenerateTitleCommand(threadId: String, commandId: String): JsonObject {
    val trimmedThreadId = threadId.trim()
    val trimmedCommandId = commandId.trim()
    require(trimmedThreadId.isNotEmpty()) { "threadId must not be blank" }
    require(trimmedCommandId.isNotEmpty()) { "commandId must not be blank" }
    return buildJsonObject {
        put("type", THREAD_METADATA_UPDATE_COMMAND_TYPE)
        put("commandId", trimmedCommandId)
        put("threadId", trimmedThreadId)
        put("regenerateTitle", true)
    }
}

/**
 * Builds the `orchestration.dispatchCommand` payload to archive a thread:
 * `{ type: "thread.archive", commandId, threadId }`.
 */
fun archiveThreadCommand(threadId: String, commandId: String): JsonObject {
    val trimmedThreadId = threadId.trim()
    val trimmedCommandId = commandId.trim()
    require(trimmedThreadId.isNotEmpty()) { "threadId must not be blank" }
    require(trimmedCommandId.isNotEmpty()) { "commandId must not be blank" }
    return buildJsonObject {
        put("type", THREAD_ARCHIVE_COMMAND_TYPE)
        put("commandId", trimmedCommandId)
        put("threadId", trimmedThreadId)
    }
}

/**
 * Builds the `orchestration.dispatchCommand` payload to unarchive a thread:
 * `{ type: "thread.unarchive", commandId, threadId }`.
 */
fun unarchiveThreadCommand(threadId: String, commandId: String): JsonObject {
    val trimmedThreadId = threadId.trim()
    val trimmedCommandId = commandId.trim()
    require(trimmedThreadId.isNotEmpty()) { "threadId must not be blank" }
    require(trimmedCommandId.isNotEmpty()) { "commandId must not be blank" }
    return buildJsonObject {
        put("type", THREAD_UNARCHIVE_COMMAND_TYPE)
        put("commandId", trimmedCommandId)
        put("threadId", trimmedThreadId)
    }
}

/**
 * Builds the `orchestration.dispatchCommand` payload to permanently delete a thread:
 * `{ type: "thread.delete", commandId, threadId }`.
 */
fun deleteThreadCommand(threadId: String, commandId: String): JsonObject {
    val trimmedThreadId = threadId.trim()
    val trimmedCommandId = commandId.trim()
    require(trimmedThreadId.isNotEmpty()) { "threadId must not be blank" }
    require(trimmedCommandId.isNotEmpty()) { "commandId must not be blank" }
    return buildJsonObject {
        put("type", THREAD_DELETE_COMMAND_TYPE)
        put("commandId", trimmedCommandId)
        put("threadId", trimmedThreadId)
    }
}

/** One matched message inside a thread returned by server search or [searchLocalMessages]. */
data class ThreadSearchHit(
    val messageId: String,
    val snippet: String,
    val role: String = "",
)

/**
 * Builds the `orchestration.searchThread` payload (`OrchestrationV2SearchThreadInput`).
 * The upstream V2 contract accepts `{ threadId, query }` (trimmed, max 200 chars) and optional
 * cursor fields (`index`, `offset`, `start`). [limit] is validated (`>= 1`) and kept in the
 * signature for caller compatibility without emitting unknown fields on the wire.
 */
fun searchThreadPayload(threadId: String, query: String, limit: Int = 50): JsonObject {
    val trimmedThreadId = threadId.trim()
    val trimmedQuery = query.trim().take(THREAD_FIND_QUERY_MAX_LENGTH)
    require(trimmedThreadId.isNotEmpty()) { "threadId must not be blank" }
    require(trimmedQuery.isNotEmpty()) { "query must not be blank" }
    require(limit >= 1) { "limit must be positive" }
    return buildJsonObject {
        put("threadId", trimmedThreadId)
        put("query", trimmedQuery)
    }
}

/**
 * Parses either an `OrchestrationV2SearchThreadResult` (`{ navigation, match, totalMatches, activeIndex }`)
 * or a list-shaped match response (`{ hits }`, `{ matches }`, `{ items }`, or a raw [JsonArray])
 * into deduplicated [ThreadSearchHit] entries.
 */
fun parseSearchThreadResponse(raw: JsonElement): List<ThreadSearchHit> {
    val rawObjects: List<JsonObject> = when (raw) {
        is JsonArray -> raw.mapNotNull { it as? JsonObject }
        is JsonObject -> when {
            raw["hits"] is JsonArray -> raw.objects("hits")
            raw["matches"] is JsonArray -> raw.objects("matches")
            raw["items"] is JsonArray -> raw.objects("items")
            raw["navigation"] is JsonArray -> {
                val nav = raw.objects("navigation")
                if (nav.isNotEmpty()) nav else listOfNotNull(raw["match"] as? JsonObject)
            }
            raw["match"] is JsonObject -> listOf(raw["match"] as JsonObject)
            else -> emptyList()
        }
        else -> emptyList()
    }
    val seenIds = LinkedHashSet<String>()
    val result = ArrayList<ThreadSearchHit>(rawObjects.size)
    for (obj in rawObjects) {
        val messageId = firstNonBlank(obj, "messageId", "entryId", "id") ?: continue
        if (!seenIds.add(messageId)) continue
        val snippet = firstNonBlank(obj, "snippet", "excerpt", "text", "preview").orEmpty()
        val role = firstNonBlank(obj, "role").orEmpty()
        result += ThreadSearchHit(messageId = messageId, snippet = snippet, role = role)
    }
    return result
}

/**
 * Fast offline fallback search over already-loaded [ConversationMessage] items (case-insensitive).
 * Returns one [ThreadSearchHit] per matching message in timeline order with a compact snippet
 * centered around the first match.
 */
fun searchLocalMessages(
    messages: List<ConversationMessage>,
    query: String,
): List<ThreadSearchHit> {
    val needle = query.trim()
    if (needle.isEmpty()) return emptyList()
    return messages.mapNotNull { message ->
        val idx = message.text.indexOf(needle, ignoreCase = true)
        if (idx < 0) return@mapNotNull null
        ThreadSearchHit(
            messageId = message.id,
            snippet = buildMatchSnippet(message.text, idx, needle.length),
            role = message.role,
        )
    }
}

private fun firstNonBlank(obj: JsonObject, vararg keys: String): String? {
    for (key in keys) {
        val value = obj.string(key).trim()
        if (value.isNotEmpty()) return value
    }
    return null
}

private fun buildMatchSnippet(text: String, matchStart: Int, matchLength: Int): String {
    val collapsed = text.replace('\n', ' ').replace('\r', ' ')
    if (collapsed.length <= LOCAL_SNIPPET_MAX_CHARS) return collapsed.trim()
    val windowStart = (matchStart - LOCAL_SNIPPET_LEAD_CHARS).coerceAtLeast(0)
    val windowEnd = (windowStart + LOCAL_SNIPPET_MAX_CHARS)
        .coerceAtLeast((matchStart + matchLength + 16).coerceAtMost(collapsed.length))
        .coerceAtMost(collapsed.length)
    val adjustedStart = (windowEnd - LOCAL_SNIPPET_MAX_CHARS).coerceAtLeast(0)
    val slice = collapsed.substring(adjustedStart, windowEnd).trim()
    val prefix = if (adjustedStart > 0) "…" else ""
    val suffix = if (windowEnd < collapsed.length) "…" else ""
    return "$prefix$slice$suffix"
}
