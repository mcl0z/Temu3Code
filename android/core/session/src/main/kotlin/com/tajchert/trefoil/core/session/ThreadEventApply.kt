// Adapted from T3 Code (MIT), packages/client-runtime/src/state/orchestrationV2Projection.ts,
// packages/client-runtime/src/state/threads.ts (applyEventsLocked) and packages/shared/src/orchestrationV2Timeline.ts @ bb6bb516b6
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.protocol.ThreadWire
import com.tajchert.trefoil.core.protocol.obj
import com.tajchert.trefoil.core.protocol.objects
import com.tajchert.trefoil.core.protocol.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Applies `orchestration.subscribeThread` items to the selected thread's projection locally (T3
 * `applyOrchestrationV2ProjectionEvent` and `applyOrchestrationV2ThreadTextDelta`), instead of refetching the bounded
 * window for every event. Every function returns the next projection (the same instance when nothing changed), or null
 * when the item cannot be applied exactly: the caller then falls back to the bounded refetch.
 *
 * Trefoil opts into `acceptTextDeltas` and `acceptDedupedBodies` (plus snapshot-only `acceptCompactIds`,
 * `acceptCompactTurnItems` and `acceptPrunedOffWindowMessages`; not `acceptCompactItemBodies`). With deduped bodies the
 * server blanks a `turn-item.updated` or repeated `subagent.updated` body the client already holds, so those payloads
 * are restored from the projection's records first (T3 `latestBodies`). A body that stays blank (its record is missing)
 * returns null, so the refetch repairs it. See protocol/THREAD_PAYLOAD.md.
 */
internal object ThreadEventApply {
    /** T3 `ApplyOrchestrationV2ProjectionEventOptions`: older history exists that the projection does not hold. */
    data class Options(val partialTimeline: Boolean = false, val latestLocalTurnOrdinal: Long? = null)

    private val THREAD_REPLACE = setOf(
        "thread.created", "thread.archived", "thread.unarchived", "thread.deleted", "thread.settled", "thread.unsettled",
        "thread.snoozed", "thread.unsnoozed", "thread.auto-settle-set", "thread.pinned", "thread.unpinned", "thread.pin-reordered",
        "thread.metadata-updated", "thread.runtime-mode-updated", "thread.interaction-mode-updated", "thread.model-selection-updated",
        "thread.provider-switched", "thread.guest-share-updated",
    )
    /** Reordering and PR refreshes keep the orchestrator's activity time, as the server does. */
    private val THREAD_REPLACE_KEEP_ACTIVITY = setOf("thread.active-reordered", "thread.pull-request-synced", "thread.issue-synced")
    /** Visited tracking, tags and tool overrides are not activity: no `updatedAt` bump. */
    private val THREAD_REPLACE_NO_ACTIVITY = setOf("thread.visited", "thread.tags-updated", "thread.tool-overrides-updated", "thread.marked-unread")
    private val UPSERTS = mapOf(
        "node.updated" to "nodes", "runtime-request.updated" to "runtimeRequests", "message.updated" to "messages",
        "plan.updated" to "plans", "checkpoint-scope.created" to "checkpointScopes", "checkpoint.captured" to "checkpoints",
        "context-handoff.updated" to "contextHandoffs", "context-transfer.created" to "contextTransfers",
        "context-transfer.updated" to "contextTransfers", "subagent.updated" to "subagents",
    )
    private val UNFINISHED_RUN_STATUSES = setOf("preparing", "queued", "starting", "running", "waiting")
    private val STREAMED_TEXT_TYPES = setOf("assistant_message", "reasoning", "proposed_plan")

    /**
     * Applies one domain event (`{type, threadId, occurredAt, payload, cleanup?}`). Thread deletion, PR link updates and
     * visit records are left to the refetch (null), as is any event type this client does not know.
     */
    fun applyEvent(projection: JsonObject, event: JsonObject, options: Options = Options()): JsonObject? {
        val threadId = projection.obj("thread").string("id")
        if (threadId.isEmpty()) return null
        val eventThreadId = event.string("threadId")
        // Malformed (no thread id): refetch. Another thread's event leaves this one as is.
        if (eventThreadId.isEmpty()) return null
        if (eventThreadId != threadId) return projection
        val type = event.string("type")
        val payload = event["payload"] as? JsonObject ?: return null
        val occurredAt = event["occurredAt"] ?: return null
        val base = if (event.flagTrue("cleanup")) projection else projection.with("updatedAt", occurredAt)
        return when (type) {
            in THREAD_REPLACE -> if (type == "thread.deleted") null else base.with("thread", payload)
            in THREAD_REPLACE_KEEP_ACTIVITY -> base.with("thread", payload).with("updatedAt", payload["updatedAt"] ?: return null)
            in THREAD_REPLACE_NO_ACTIVITY -> projection.with("thread", payload)
            "run.created", "run.updated" -> {
                // Lifecycle updates carry the run as it was when the turn started; an update without `output` keeps it.
                val known = base.objects("runs").firstOrNull { it.string("id") == payload.string("id") }
                val run = if (payload["output"] == null && known?.get("output") != null) payload.with("output", known.getValue("output")) else payload
                val next = base.with("runs", upsert(base.objects("runs"), run))
                val visible = next.with("visibleTurnItems", JsonArray(activeVisibleTurnItems(next)))
                if (known?.string("status") == "queued" && payload.string("status") != "queued") {
                    visible.with("visibleTurnItems", JsonArray(restoreQueuedUserItems(visible, payload.string("id"))))
                } else visible
            }
            "run.background-work-cancelled" -> base.with("runs", JsonArray(base.objects("runs").map {
                if (it.string("id") == payload.string("runId")) it.with("restartCancelledBackgroundWork", payload["restartCancelledBackgroundWork"] ?: JsonNull) else it
            }))
            "run.output-submitted" -> base.with("runs", JsonArray(base.objects("runs").map {
                if (it.string("id") == payload.string("runId")) it.with("output", payload["output"] ?: JsonNull) else it
            }))
            "run-attempt.created", "run-attempt.updated" -> {
                val next = base.with("attempts", upsert(base.objects("attempts"), payload))
                next.with("visibleTurnItems", JsonArray(activeVisibleTurnItems(next)))
            }
            // Session lifecycle is not activity, as on the server.
            "provider-session.attached", "provider-session.updated" -> projection.with("providerSessions", upsert(projection.objects("providerSessions"), payload))
            "provider-session.detached" -> projection.with("providerSessions",
                JsonArray(projection.objects("providerSessions").filter { it.string("id") != payload.string("providerSessionId") }))
            "provider-thread.updated" -> {
                val thread = base.obj("thread")
                val nextThread = if (payload.string("appThreadId") == thread.string("id") && !isQueuedProviderThreadPlaceholder(payload)) {
                    thread.with("activeProviderThreadId", payload["id"] ?: JsonNull)
                } else thread
                base.with("thread", nextThread).with("providerThreads", upsert(base.objects("providerThreads"), payload))
            }
            "provider-turn.updated" -> base.with("providerTurns", upsert(base.objects("providerTurns"), withPreviousProviderTurnUsage(base.objects("providerTurns"), payload)))
            "turn-item.updated" -> applyTurnItem(projection, base, payload, options)
            "checkpoint.rollback-requested" -> base
            "subagent.updated" -> {
                val known = base.objects("subagents").firstOrNull { it.string("id") == payload.string("id") }
                val restored = ThreadWire.restoreSubagentBodies(payload, known)
                if (ThreadWire.hasUnrestoredBody(restored)) null else base.with("subagents", upsert(base.objects("subagents"), restored))
            }
            in UPSERTS -> base.with(UPSERTS.getValue(type), upsert(base.objects(UPSERTS.getValue(type)), payload))
            else -> null
        }
    }

    private fun applyTurnItem(projection: JsonObject, base: JsonObject, incoming: JsonObject, options: Options): JsonObject? {
        var payload = ThreadWire.restoreTurnItemBodies(incoming, ThreadWire.projectionSource(projection))
        if (ThreadWire.hasUnrestoredBody(payload)) return null
        val id = payload.string("id")
        if (id.isEmpty()) return null
        val turnItems = projection.objects("turnItems")
        val itemIndex = turnItems.indexOfLast { it.string("id") == id }
        val previous = turnItems.getOrNull(itemIndex)
        previous?.get("deferredWork")?.let { payload = payload.with("deferredWork", it) }
        if (payload.string("type") == "reasoning" && payload.flagTrue("textOmitted") && previous?.string("type") == "reasoning" &&
            !previous.flagTrue("textOmitted") && previous.string("text").length > payload.string("text").length &&
            reasoningPreviewMatches(payload.string("text"), previous.string("text"))
        ) {
            // Keep already-streamed text on screen while `textOmitted` marks the final detail for a fetch.
            payload = payload.with("text", JsonPrimitive(previous.string("text")))
        }
        if (options.partialTimeline && itemIndex == -1 && shouldDropMissingPartialTurnItem(projection, payload, options.latestLocalTurnOrdinal)) {
            return projection
        }
        val nextItems = if (itemIndex == -1) turnItems + payload else turnItems.toMutableList().also { it[itemIndex] = payload }
        val next = base.with("turnItems", JsonArray(nextItems))
        // Only interrupt requests can change another item's visibility.
        val visible = if (payload.string("type") == "run_interrupt_request" || previous?.string("type") == "run_interrupt_request") {
            next.with("visibleTurnItems", JsonArray(activeVisibleTurnItems(next)))
        } else next
        val rows = if (isVisible(next, payload)) upsertVisibleTurnItem(visible, payload, options.partialTimeline, options.latestLocalTurnOrdinal)
        else removeVisibleItem(rows(visible), id)
        return next.with("visibleTurnItems", JsonArray(rows))
    }

    /**
     * Applies one `text-delta` item (`{target: message|turn-item|plan, id, offset, chunk, occurredAt, ...}`). Returns null
     * when its base record is missing, not streaming, or its text length differs from `offset`, so the caller resyncs.
     * Collapses updates to `messages`/`plans`, `turnItems`, `visibleTurnItems`, and `updatedAt` into a single shallow
     * [LinkedHashMap] copy of [projection].
     */
    fun applyTextDelta(projection: JsonObject, delta: JsonObject, options: Options = Options()): JsonObject? {
        val id = delta.string("id").ifEmpty { return null }
        val offset = delta.longField("offset") ?: return null
        val chunk = (delta["chunk"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val occurredAt = delta["occurredAt"] ?: return null
        val done = delta.flagTrue("done")
        return when (delta.string("target")) {
            "message" -> {
                val messages = projection["messages"] as? JsonArray ?: return null
                val (index, existing) = findLastById(messages, "id", id) ?: return null
                val existingText = existing.string("text")
                if (!existing.flagTrue("streaming") || existingText.length.toLong() != offset) return null
                val updatedAt = delta["updatedAt"] ?: occurredAt
                val textChanged = chunk.isNotEmpty()
                val updatedAtChanged = existing["updatedAt"] != updatedAt
                val appendedPrimitive = if (textChanged) JsonPrimitive(existingText + chunk) else null
                val message = if (!textChanged && !updatedAtChanged && !done) {
                    existing
                } else {
                    JsonObject(LinkedHashMap(existing).also {
                        if (appendedPrimitive != null) it["text"] = appendedPrimitive
                        if (updatedAtChanged) it["updatedAt"] = updatedAt
                        if (done) it["streaming"] = JsonPrimitive(false)
                    })
                }
                val nextMessages = if (message === existing) null else replaceAt(messages, index, message)
                val mirror = delta.string("mirrorItemId")
                if (mirror.isEmpty()) {
                    return commitTextDeltaProjection(projection, occurredAt, nextMessages = nextMessages)
                }
                applyTurnItemTextDelta(
                    projection, mirror, "assistant_message", id, offset, chunk, occurredAt,
                    delta["mirrorUpdatedAt"] ?: updatedAt, done, options,
                    reusedSourceText = existingText, reusedAppendedPrimitive = appendedPrimitive,
                    extraFieldKey = if (nextMessages != null) "messages" else null,
                    extraFieldValue = nextMessages,
                )
            }
            "turn-item" -> applyTurnItemTextDelta(
                projection, id, null, null, offset, chunk, occurredAt,
                delta["updatedAt"] ?: occurredAt, done, options,
            )
            "plan" -> {
                val plans = projection["plans"] as? JsonArray ?: return null
                val (index, existing) = findLastById(plans, "id", id) ?: return null
                val existingMarkdown = existing.string("markdown")
                if (existing.string("kind") != "proposed_plan" || existing.string("status") !in setOf("draft", "active") ||
                    existingMarkdown.length.toLong() != offset
                ) return null
                val appendedPrimitive = if (chunk.isNotEmpty()) JsonPrimitive(existingMarkdown + chunk) else null
                val nextPlans = if (appendedPrimitive == null) null else replaceAt(plans, index, existing.withReplaced("markdown", appendedPrimitive))
                val mirror = delta.string("mirrorItemId")
                if (mirror.isEmpty()) {
                    return commitTextDeltaProjection(projection, occurredAt, nextPlans = nextPlans)
                }
                applyTurnItemTextDelta(
                    projection, mirror, "proposed_plan", id, offset, chunk, occurredAt,
                    delta["mirrorUpdatedAt"] ?: occurredAt, false, options,
                    reusedSourceText = existingMarkdown, reusedAppendedPrimitive = appendedPrimitive,
                    extraFieldKey = if (nextPlans != null) "plans" else null,
                    extraFieldValue = nextPlans,
                )
            }
            else -> null
        }
    }

    private fun commitTextDeltaProjection(
        projection: JsonObject,
        occurredAt: JsonElement,
        nextMessages: JsonArray? = null,
        nextPlans: JsonArray? = null,
        nextTurnItems: JsonArray? = null,
        nextVisibleTurnItems: JsonArray? = null,
        extraFieldKey: String? = null,
        extraFieldValue: JsonElement? = null,
    ): JsonObject {
        val updatedAtChanged = projection["updatedAt"] != occurredAt
        if (!updatedAtChanged && nextMessages == null && nextPlans == null && nextTurnItems == null &&
            nextVisibleTurnItems == null && extraFieldKey == null
        ) {
            return projection
        }
        return JsonObject(LinkedHashMap(projection).also { map ->
            if (updatedAtChanged) map["updatedAt"] = occurredAt
            if (nextMessages != null) map["messages"] = nextMessages
            if (nextPlans != null) map["plans"] = nextPlans
            if (extraFieldKey != null && extraFieldValue != null) map[extraFieldKey] = extraFieldValue
            if (nextTurnItems != null) map["turnItems"] = nextTurnItems
            if (nextVisibleTurnItems != null) map["visibleTurnItems"] = nextVisibleTurnItems
        })
    }

    private fun applyTurnItemTextDelta(
        projection: JsonObject, id: String, expectedType: String?, expectedRecordId: String?, offset: Long, chunk: String,
        occurredAt: JsonElement, updatedAt: JsonElement, done: Boolean, options: Options,
        reusedSourceText: String? = null, reusedAppendedPrimitive: JsonPrimitive? = null,
        extraFieldKey: String? = null, extraFieldValue: JsonElement? = null,
    ): JsonObject? {
        val turnItems = projection["turnItems"] as? JsonArray ?: return null
        val (index, existing) = findLastById(turnItems, "id", id) ?: return null
        val type = existing.string("type")
        if (type !in STREAMED_TEXT_TYPES) return null
        if (expectedType != null && type != expectedType) return null
        if (expectedType == "assistant_message" && existing.string("messageId") != expectedRecordId) return null
        if (expectedType == "proposed_plan" && existing.string("planId") != expectedRecordId) return null
        if (!existing.flagTrue("streaming") || existing.string("status") != "running") return null
        val field = if (type == "proposed_plan") "markdown" else "text"
        val previousText = existing.string(field)
        if (previousText.length.toLong() != offset) return null
        val textChanged = chunk.isNotEmpty()
        val updatedAtChanged = existing["updatedAt"] != updatedAt
        val itemChanged = textChanged || updatedAtChanged || done
        val item = if (!itemChanged) {
            existing
        } else {
            val newTextPrimitive = if (textChanged) {
                if (reusedAppendedPrimitive != null && (previousText === reusedSourceText || previousText == reusedSourceText)) {
                    reusedAppendedPrimitive
                } else {
                    JsonPrimitive(previousText + chunk)
                }
            } else null
            JsonObject(LinkedHashMap(existing).also {
                if (newTextPrimitive != null) it[field] = newTextPrimitive
                if (updatedAtChanged) it["updatedAt"] = updatedAt
                if (done) {
                    it["status"] = JsonPrimitive("completed")
                    it["streaming"] = JsonPrimitive(false)
                    it["completedAt"] = updatedAt
                }
            })
        }
        val nextTurnItems = if (itemChanged) replaceAt(turnItems, index, item) else null
        val visibleArray = projection["visibleTurnItems"] as? JsonArray
        val existingVisible = findLastById(visibleArray, "sourceItemId", id)
        if (visibleArray != null && existingVisible != null) {
            val (visIndex, prevRow) = existingVisible
            val threadId = item["threadId"] ?: JsonNull
            if (prevRow.string("visibility") == "local" && prevRow["sourceThreadId"] == threadId &&
                prevRow.obj("item").longField("ordinal") == item.longField("ordinal")
            ) {
                val nextVisible = if (!itemChanged && (prevRow["item"] === existing || prevRow["item"] == item)) {
                    null
                } else {
                    val updatedRow = JsonObject(linkedMapOf(
                        "position" to JsonPrimitive(prevRow.position() ?: visIndex),
                        "visibility" to JsonPrimitive("local"),
                        "sourceThreadId" to threadId,
                        "sourceItemId" to JsonPrimitive(id),
                        "item" to item,
                    ))
                    replaceAt(visibleArray, visIndex, updatedRow)
                }
                return commitTextDeltaProjection(
                    projection,
                    occurredAt,
                    nextTurnItems = nextTurnItems,
                    nextVisibleTurnItems = nextVisible,
                    extraFieldKey = extraFieldKey,
                    extraFieldValue = extraFieldValue,
                )
            }
        }
        val intermediate = commitTextDeltaProjection(
            projection,
            occurredAt,
            nextTurnItems = nextTurnItems,
            extraFieldKey = extraFieldKey,
            extraFieldValue = extraFieldValue,
        )
        val rows = if (isVisible(intermediate, item)) upsertVisibleTurnItem(intermediate, item, options.partialTimeline, options.latestLocalTurnOrdinal)
        else removeVisibleItem(rows(intermediate), id)
        return intermediate.with("visibleTurnItems", JsonArray(rows))
    }

    /**
     * Merges adjacent `text-delta` items in [items] starting at [startIndex] when they target the same
     * `(target, id, mirrorItemId)`, have contiguous `offset == prevOffset + prevChunk.length`, and each predecessor
     * has `done != true`. Preserves the first item's `offset` and the last item's metadata.
     */
    fun coalesceTextDeltaRun(
        items: List<JsonObject>,
        startIndex: Int,
        knownSequence: Long?,
    ): Pair<JsonObject, Int> {
        val first = items[startIndex]
        if (startIndex + 1 >= items.size || first.string("kind") != "text-delta" || first.flagTrue("done")) {
            return first to (startIndex + 1)
        }
        val firstSeq = first.longField("sequence") ?: return first to (startIndex + 1)
        if (knownSequence != null && firstSeq <= knownSequence) return first to (startIndex + 1)
        val target = first.string("target").ifEmpty { return first to (startIndex + 1) }
        val id = first.string("id").ifEmpty { return first to (startIndex + 1) }
        val mirror = first.string("mirrorItemId")
        val firstOffset = first.longField("offset") ?: return first to (startIndex + 1)
        val firstChunk = (first["chunk"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return first to (startIndex + 1)
        if (first["occurredAt"] == null) return first to (startIndex + 1)

        var expectedOffset = firstOffset + firstChunk.length.toLong()
        var lastSeq = firstSeq
        var lastItem = first
        var sb: StringBuilder? = null
        var nextIndex = startIndex + 1
        while (nextIndex < items.size) {
            val candidate = items[nextIndex]
            if (candidate.string("kind") != "text-delta") break
            if (candidate.string("target") != target || candidate.string("id") != id || candidate.string("mirrorItemId") != mirror) break
            val candSeq = candidate.longField("sequence") ?: break
            if (candSeq <= lastSeq) break
            val candOffset = candidate.longField("offset") ?: break
            if (candOffset != expectedOffset) break
            val candChunk = (candidate["chunk"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: break
            if (candidate["occurredAt"] == null) break
            val builder = sb ?: StringBuilder(firstChunk.length + candChunk.length + 64).also {
                it.append(firstChunk)
                sb = it
            }
            builder.append(candChunk)
            expectedOffset += candChunk.length.toLong()
            lastSeq = candSeq
            lastItem = candidate
            nextIndex++
            if (candidate.flagTrue("done")) break
        }
        val mergedBuilder = sb ?: return first to (startIndex + 1)
        val mergedMap = LinkedHashMap<String, JsonElement>(lastItem.size + 2)
        mergedMap.putAll(lastItem)
        mergedMap["offset"] = first.getValue("offset")
        mergedMap["chunk"] = JsonPrimitive(mergedBuilder.toString())
        return JsonObject(mergedMap) to nextIndex
    }

    private fun findLastById(array: JsonArray?, idKey: String, id: String): Pair<Int, JsonObject>? {
        if (array == null) return null
        for (i in array.lastIndex downTo 0) {
            val obj = array[i] as? JsonObject ?: continue
            if (obj.string(idKey) == id) return i to obj
        }
        return null
    }

    private fun replaceAt(array: JsonArray, index: Int, replacement: JsonObject): JsonArray {
        val list = ArrayList<JsonElement>(array.size)
        for (i in array.indices) {
            list.add(if (i == index) replacement else array[i])
        }
        return JsonArray(list)
    }

    // --- T3 orchestrationV2Timeline visibility ---------------------------------------------------------------------

    /** T3 `isHeldRun`: a run that started received its queued input, even if recovery cancelled it later. */
    private fun isHeldRun(run: JsonObject): Boolean {
        val status = run.string("status")
        return status == "queued" || status == "cancelled" && run["startedAt"].let { it == null || it is JsonNull }
    }

    /** T3 `isOrchestrationV2TurnItemVisible`. */
    private fun isVisible(projection: JsonObject, item: JsonObject): Boolean {
        val runId = item.nullableString("runId")
        val runs = projection.objects("runs")
        if (runId != null && runs.any { it.string("id") == runId && it.string("status") == "rolled_back" }) return false
        if (item.string("type") == "user_message" && item.string("inputIntent") == "queued_turn" && runId != null &&
            runs.any { it.string("id") == runId && isHeldRun(it) }
        ) return false
        return !isSupersededInterrupt(item, projection.objects("attempts"), projection.objects("turnItems"))
    }

    private fun isSupersededInterrupt(item: JsonObject, attempts: List<JsonObject>, items: List<JsonObject>): Boolean {
        val runId = item.nullableString("runId")
        val nodeId = item.nullableString("nodeId")
        if (item.string("type") != "run_interrupt_result" || runId == null || nodeId == null) return false
        val superseded = attempts.any { it.string("runId") == runId && it.string("rootNodeId") == nodeId && it.string("status") == "superseded" }
        if (!superseded) return false
        // Show paired stop-then-steer results; hide legacy plain-steer results without matching requests.
        return items.none { it.string("type") == "run_interrupt_request" && it.string("status") != "cancelled" && it.string("runId") == runId }
    }

    // --- T3 orchestrationV2Projection helpers -------------------------------------------------------------------------

    private fun rows(projection: JsonObject): List<JsonObject> = projection.objects("visibleTurnItems")

    private fun upsert(items: List<JsonObject>, item: JsonObject): JsonArray {
        val id = item.string("id")
        val index = items.indexOfFirst { it.string("id") == id }
        return JsonArray(if (index == -1) items + item else items.toMutableList().also { it[index] = item })
    }

    private fun removeVisibleItem(rows: List<JsonObject>, sourceItemId: String): List<JsonObject> {
        val index = rows.indexOfFirst { it.string("sourceItemId") == sourceItemId }
        if (index == -1) return rows
        return renumber(rows.filterIndexed { position, _ -> position != index })
    }

    private fun renumber(rows: List<JsonObject>): List<JsonObject> =
        rows.mapIndexed { position, row -> if (row.position() == position) row else row.with("position", JsonPrimitive(position)) }

    private fun activeVisibleTurnItems(projection: JsonObject): List<JsonObject> {
        val rows = rows(projection)
        val kept = rows.filter { it.string("visibility") != "local" || isVisible(projection, it.obj("item")) }
        return if (kept.size == rows.size) rows else renumber(kept)
    }

    private fun oldestLocalTurnOrdinal(rows: List<JsonObject>): Long? =
        rows.filter { it.string("visibility") == "local" }.mapNotNull { it.obj("item").longField("ordinal") }.minOrNull()

    private fun shouldDropMissingPartialTurnItem(projection: JsonObject, item: JsonObject, latestLocalTurnOrdinal: Long?): Boolean {
        val rows = rows(projection)
        if (rows.any { it.string("sourceItemId") == item.string("id") }) return false
        val runId = item.nullableString("runId") ?: return isBelowPartialWindow(rows, item, latestLocalTurnOrdinal)
        // Items of a run that has not finished are new, not unloaded history.
        if (projection.objects("runs").any { it.string("id") == runId && it.string("status") in UNFINISHED_RUN_STATUSES }) return false
        val ordinal = item.longField("ordinal") ?: return false
        if (rows.any { row ->
                val rowItem = row.obj("item")
                row.string("visibility") == "local" && rowItem.string("runId") == runId && (rowItem.longField("ordinal") ?: Long.MAX_VALUE) <= ordinal
            }
        ) return false
        return isBelowPartialWindow(rows, item, latestLocalTurnOrdinal)
    }

    private fun isBelowPartialWindow(rows: List<JsonObject>, item: JsonObject, latestLocalTurnOrdinal: Long?): Boolean {
        val ordinal = item.longField("ordinal") ?: return false
        if (latestLocalTurnOrdinal != null && ordinal <= latestLocalTurnOrdinal) return true
        val oldest = oldestLocalTurnOrdinal(rows)
        return oldest != null && ordinal < oldest
    }

    private fun upsertVisibleTurnItem(projection: JsonObject, item: JsonObject, partialTimeline: Boolean, latestLocalTurnOrdinal: Long?): List<JsonObject> {
        val rows = rows(projection)
        val id = item.string("id")
        val index = rows.indexOfLast { it.string("sourceItemId") == id }
        val threadId = item["threadId"] ?: JsonNull
        val fresh = JsonObject(linkedMapOf(
            "position" to JsonPrimitive(0), "visibility" to JsonPrimitive("local"), "sourceThreadId" to threadId,
            "sourceItemId" to JsonPrimitive(id), "item" to item,
        ))
        val previous = rows.getOrNull(index)
        if (previous != null && previous.string("visibility") == "local" && previous["sourceThreadId"] == threadId) {
            if (previous["item"] == item) return rows
            if (previous.obj("item").longField("ordinal") == item.longField("ordinal")) {
                return rows.toMutableList().also { it[index] = fresh.with("position", JsonPrimitive(previous.position() ?: index)) }
            }
        }
        if (index == -1 && partialTimeline && shouldDropMissingPartialTurnItem(projection, item, latestLocalTurnOrdinal)) return rows
        // The item goes before the first later local row, as if its old row were removed first.
        val ordinal = item.longField("ordinal") ?: Long.MAX_VALUE
        var insertion = rows.size
        for (candidate in rows.indices) {
            val row = rows[candidate]
            if (candidate == index || row.string("visibility") != "local") continue
            val rowOrdinal = row.obj("item").longField("ordinal") ?: Long.MAX_VALUE
            if (rowOrdinal > ordinal || rowOrdinal == ordinal && row.obj("item").string("id") > id) { insertion = candidate; break }
        }
        val updated = ArrayList<JsonObject>(rows.size + 1)
        for (source in rows.indices) {
            if (source == insertion) updated += fresh
            if (source != index) updated += rows[source]
        }
        if (insertion == rows.size) updated += fresh
        return renumber(updated)
    }

    /**
     * A user item retained for a queued run stays hidden until the run leaves the queue, and its update can arrive before
     * or after that run update.
     */
    private fun restoreQueuedUserItems(projection: JsonObject, runId: String): List<JsonObject> {
        var current = projection
        for (item in projection.objects("turnItems")) {
            if (item.string("runId") != runId || item.string("type") != "user_message" || item.string("inputIntent") != "queued_turn") continue
            if (!isVisible(current, item)) continue
            current = current.with("visibleTurnItems", JsonArray(upsertVisibleTurnItem(current, item, false, null)))
        }
        return rows(current)
    }

    private fun reasoningPreviewMatches(preview: String, text: String): Boolean {
        fun collapse(value: String) = value.replace(WHITESPACE_COLLAPSE_REGEX, " ").trim()
        return collapse(text).startsWith(collapse(preview.removeSuffix("…")))
    }

    /** T3 `isQueuedProviderThreadPlaceholder`. */
    private fun isQueuedProviderThreadPlaceholder(thread: JsonObject): Boolean =
        thread.string("status") == "not_loaded" && listOf("firstRunOrdinal", "nativeThreadRef", "providerSessionId").all {
            thread[it].let { value -> value == null || value is JsonNull }
        }

    /** T3 `withPreviousProviderTurnUsage`. */
    private fun withPreviousProviderTurnUsage(turns: List<JsonObject>, next: JsonObject): JsonObject {
        if (next["tokenUsage"] != null) return next
        // OpenCode's final step report omits the context size if the session compacted after that step.
        val completed = next["completedAt"].let { it != null && it !is JsonNull }
        if (next.obj("nativeTurnRef").string("driver") == "opencode" && completed && next["turnTokenUsage"] != null) return next
        val usage = turns.firstOrNull { it.string("id") == next.string("id") }?.get("tokenUsage") ?: return next
        return next.with("tokenUsage", usage)
    }

    private fun JsonObject.with(key: String, value: JsonElement): JsonObject =
        if (this[key] == value) this else JsonObject(LinkedHashMap(this).also { it[key] = value })
    private fun JsonObject.withReplaced(key: String, value: JsonElement): JsonObject =
        JsonObject(LinkedHashMap(this).also { it[key] = value })
    private fun JsonObject.position(): Int? = (this["position"] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.nullableString(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}

private val WHITESPACE_COLLAPSE_REGEX = Regex("[\\s\\p{Z}]+")

internal fun JsonObject.longField(key: String): Long? = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull

/**
 * The sequencing half of T3 `applyEventsLocked` for one thread subscription. [sequence] is the last stream sequence the
 * shown projection reflects; null means unknown (a window read without one), and then nothing applies locally. While a
 * bounded refetch is outstanding, every sequenced item is kept so it can be replayed onto the window it returns.
 * Not thread-safe: the caller holds its lock.
 */
internal class ThreadLiveApply {
    var sequence: Long? = null; private set
    var latestLocalTurnOrdinal: Long? = null; private set
    /** A local apply failed (or the sequence is unknown): only the refetch can repair the projection. */
    var stale = true; private set
    /** Text deltas of this stream that failed to apply locally, each forcing a refetch (T3 `deltaResyncs`). */
    var textDeltaResyncs = 0; private set
    private var fetching = false
    val isFetching: Boolean get() = fetching
    private val pending = ArrayList<JsonObject>()
    private var lost = false
    /** Monotonic counter incremented on every live WS snapshot or applied WS event/delta for this subscription. */
    private var wsMutationSeq = 0L
    /** Monotonic counter incremented on every live WS snapshot for this subscription. */
    private var wsSnapshotSeq = 0L
    private var fetchStartWsMutationSeq = 0L
    private var fetchStartWsSnapshotSeq = 0L

    sealed interface Outcome {
        /** Already reflected (a replayed or overlapping sequence). */
        data object Skip : Outcome
        /** [window] is the held bounded window with the item applied too, when one was passed. */
        data class Applied(val projection: JsonObject, val window: JsonObject?) : Outcome
        /** Fall back to the throttled bounded refetch. */
        data object Refetch : Outcome
    }

    enum class WindowState {
        /** The window plus every replayed item is the stream's current state. */
        Current,
        /** The read reported no sequence: nothing can be replayed (today's refetch-per-event behaviour). */
        Untracked,
        /** A kept item did not fit the window (or items were dropped): read again. */
        Diverged,
        /** A newer live WS snapshot or stream advance already superseded this late HTTP window; drop it without rolling back. */
        Superseded,
    }
    class WindowResult(val projection: JsonObject, val state: WindowState, val shouldApply: Boolean = state != WindowState.Superseded)

    /** A stream snapshot item (`snapshotSequence`, `latestLocalTurnOrdinal`). */
    fun snapshot(item: JsonObject) {
        sequence = item.longField("snapshotSequence"); latestLocalTurnOrdinal = item.longField("latestLocalTurnOrdinal")
        stale = sequence == null
        wsSnapshotSeq++
        wsMutationSeq++
        // A read already under way may predate this snapshot; its window must not count as current.
        if (fetching) { pending.clear(); lost = true }
    }

    /**
     * Applies a sequenced stream item to [projection] (and to the held bounded [window], when given), whose older
     * history is not all held when [partial].
     */
    fun receive(item: JsonObject, projection: JsonObject, window: JsonObject?, partial: Boolean): Outcome =
        receiveInternal(item, projection, window, partial, trackWsMutation = true)

    private fun receiveInternal(
        item: JsonObject,
        projection: JsonObject,
        window: JsonObject?,
        partial: Boolean,
        trackWsMutation: Boolean,
    ): Outcome {
        val seq = item.longField("sequence")
        val known = sequence
        if (seq != null && known != null && seq <= known) return Outcome.Skip
        if (fetching) { if (pending.size < MAX_PENDING) pending += item else lost = true }
        if (seq == null || known == null || stale) { stale = true; return Outcome.Refetch }
        val next = apply(item, projection, partial)
        val nextWindow = window?.let { apply(item, it, true) }
        if (next == null || window != null && nextWindow == null) {
            stale = true
            if (item.string("kind") == "text-delta") textDeltaResyncs++
            return Outcome.Refetch
        }
        sequence = seq
        if (trackWsMutation) wsMutationSeq++
        // T3 raises the partial timeline's watermark as turn items arrive.
        val event = item["event"] as? JsonObject
        if (partial && event?.string("type") == "turn-item.updated") {
            val ordinal = event.obj("payload").longField("ordinal")
            val watermark = latestLocalTurnOrdinal
            if (ordinal != null && (watermark == null || ordinal > watermark)) latestLocalTurnOrdinal = ordinal
        }
        return Outcome.Applied(next, nextWindow)
    }

    /** A bounded refetch starts reading now; items from here on are kept for [window]. */
    fun beginFetch() {
        fetching = true
        pending.clear()
        lost = false
        fetchStartWsMutationSeq = wsMutationSeq
        fetchStartWsSnapshotSeq = wsSnapshotSeq
    }

    /** The refetch failed or was dropped. */
    fun abandonFetch() { fetching = false; pending.clear(); lost = false }

    /**
     * A refetched [window] at [snapshotSequence] (null when the read reported none). Replays the items kept since
     * [beginFetch] that the window predates, and returns the projection to show with its [WindowState].
     * Never rolls back a newer live WS snapshot or stream advance to an older HTTP window.
     */
    fun window(window: JsonObject, snapshotSequence: Long?, latestOrdinal: Long?, partial: Boolean): WindowResult {
        val kept = pending.toList(); val dropped = lost
        val wasFetching = fetching
        val prevSequence = sequence
        val prevOrdinal = latestLocalTurnOrdinal
        val prevStale = stale
        val snapshotArrived = wasFetching && wsSnapshotSeq != fetchStartWsSnapshotSeq
        val wsAdvanced = wasFetching && wsMutationSeq != fetchStartWsMutationSeq
        fetching = false; pending.clear(); lost = false

        val hasOlderExplicitSeq = prevSequence != null && snapshotSequence != null && snapshotSequence < prevSequence
        val hasAtOrBehindExplicitSeq = prevSequence != null && snapshotSequence != null && snapshotSequence <= prevSequence
        if (snapshotArrived) {
            if (!prevStale && (snapshotSequence == null || hasAtOrBehindExplicitSeq)) {
                return WindowResult(window, WindowState.Superseded, shouldApply = false)
            }
            if (hasOlderExplicitSeq) {
                return WindowResult(window, WindowState.Diverged, shouldApply = false)
            }
            if (dropped && snapshotSequence != null) {
                val strictlyNewer = prevSequence == null || snapshotSequence > prevSequence
                if (strictlyNewer) {
                    sequence = snapshotSequence; latestLocalTurnOrdinal = latestOrdinal; stale = true
                    return WindowResult(window, WindowState.Diverged, shouldApply = true)
                }
                return WindowResult(window, WindowState.Diverged, shouldApply = false)
            }
        } else if (wsAdvanced && !prevStale && hasAtOrBehindExplicitSeq) {
            return WindowResult(window, WindowState.Superseded, shouldApply = false)
        } else if (!prevStale && hasOlderExplicitSeq) {
            return WindowResult(window, WindowState.Superseded, shouldApply = false)
        }

        if (snapshotSequence == null) {
            sequence = null; latestLocalTurnOrdinal = latestOrdinal; stale = true
            return WindowResult(window, WindowState.Untracked, shouldApply = true)
        }
        if (dropped) {
            sequence = snapshotSequence; latestLocalTurnOrdinal = latestOrdinal; stale = true
            return WindowResult(window, WindowState.Diverged, shouldApply = true)
        }

        sequence = snapshotSequence; latestLocalTurnOrdinal = latestOrdinal; stale = false
        var current = window
        var i = 0
        while (i < kept.size) {
            val (item, nextIdx) = ThreadEventApply.coalesceTextDeltaRun(kept, i, sequence)
            i = nextIdx
            when (val outcome = receiveInternal(item, current, null, partial, trackWsMutation = false)) {
                Outcome.Skip -> Unit
                is Outcome.Applied -> current = outcome.projection
                Outcome.Refetch -> {
                    val regressed = prevSequence != null && (sequence == null || sequence!! < prevSequence)
                    if (regressed) {
                        sequence = prevSequence; latestLocalTurnOrdinal = prevOrdinal
                    }
                    return WindowResult(current, WindowState.Diverged, shouldApply = !regressed)
                }
            }
        }
        return WindowResult(current, WindowState.Current, shouldApply = true)
    }

    private fun apply(item: JsonObject, projection: JsonObject, partial: Boolean): JsonObject? {
        val options = ThreadEventApply.Options(partial, latestLocalTurnOrdinal)
        return when (item.string("kind")) {
            "event" -> ThreadEventApply.applyEvent(projection, item["event"] as? JsonObject ?: return null, options)
            "text-delta" -> ThreadEventApply.applyTextDelta(projection, item, options)
            else -> null
        }
    }

    private companion object { const val MAX_PENDING = 2_000 }
}
