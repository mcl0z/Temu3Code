/* Context window usage derivation adapted from T3 Code `contextWindow.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ContextWindowUsage
import com.tajchert.trefoil.core.protocol.objects
import com.tajchert.trefoil.core.protocol.string
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Formats a token count the same way as T3 Code Web (`formatContextWindowTokens`):
 * `0`, `850`, `3.4k`, `84k`, `1.2m`.
 */
fun formatContextWindowTokens(value: Long?): String {
    if (value == null || value <= 0L) return "0"
    if (value < 1_000L) return value.toString()
    if (value < 10_000L) {
        val scaled = String.format(Locale.US, "%.1f", value / 1_000.0).removeSuffix(".0")
        return "${scaled}k"
    }
    if (value < 999_500L) {
        return "${(value / 1_000.0).roundToLong()}k"
    }
    val scaled = String.format(Locale.US, "%.1f", value / 1_000_000.0).removeSuffix(".0")
    return "${scaled}m"
}

/**
 * Derives the latest context window snapshot from a thread projection JSON object:
 * prefers post-compaction token counts when newer than the latest turn report, otherwise
 * the latest `providerTurns[].tokenUsage` (or forked transfer `sourceTokenUsage`), then
 * `providerThreads[].contextUsage`, then any remaining compaction item.
 */
internal fun deriveContextWindowUsage(projection: JsonObject): ContextWindowUsage? {
    val thread = projection.objOrNull("thread") ?: return null
    val activeProviderThreadId = thread.nonBlankString("activeProviderThreadId")
    val providerThreads = projection.objects("providerThreads")
    val activeProviderThread = activeProviderThreadId?.let { id ->
        providerThreads.firstOrNull { it.string("id") == id }
    }

    val liveUsage = latestProviderTurnTokenUsage(projection, thread, activeProviderThread)
    val providerContextUsage = activeProviderThread?.objOrNull("contextUsage")
    val providerUpdatedAt = activeProviderThread?.nonBlankString("updatedAt")
    val usageUpdatedAt = liveUsage?.nonBlankString("updatedAt")
        ?: if (providerContextUsage != null) providerUpdatedAt else null

    val turnItems = projection.objects("turnItems")
    val latestCompletedCompaction = turnItems.lastOrNull { item ->
        item.string("type") == "compaction" &&
            item.string("status") == "completed" &&
            !isRetiredProviderThreadItem(item, activeProviderThreadId)
    }

    if (latestCompletedCompaction != null) {
        val compactedAt = latestCompletedCompaction.nonBlankString("completedAt")
            ?: latestCompletedCompaction.nonBlankString("updatedAt")
        val compactedEpoch = parseEpochMillis(compactedAt)
        val usageEpoch = parseEpochMillis(usageUpdatedAt)
        if (usageEpoch == null || (compactedEpoch != null && compactedEpoch > usageEpoch)) {
            val fallbackMax = liveUsage?.positiveLong("maxTokens")
                ?: providerContextUsage?.positiveLong("maxTokens")
            return compactionSnapshot(latestCompletedCompaction, fallbackMax, compactedAt)
        }
    }

    if (liveUsage != null) {
        val usedTokens = liveUsage.nonNegativeLong("usedTokens")
        if (usedTokens != null) {
            return buildUsageSnapshot(
                usedTokens = usedTokens,
                maxTokens = liveUsage.positiveLong("maxTokens"),
                inputTokens = liveUsage.nonNegativeLong("inputTokens"),
                cachedInputTokens = liveUsage.nonNegativeLong("cachedInputTokens"),
                outputTokens = liveUsage.nonNegativeLong("outputTokens"),
                reasoningOutputTokens = liveUsage.nonNegativeLong("reasoningOutputTokens"),
                autoCompactThreshold = liveUsage.positiveLong("autoCompactThreshold"),
                updatedAt = liveUsage.nonBlankString("updatedAt"),
            )
        }
    }

    if (providerContextUsage != null) {
        val usedTokens = providerContextUsage.nonNegativeLong("usedTokens")
        if (usedTokens != null) {
            return buildUsageSnapshot(
                usedTokens = usedTokens,
                maxTokens = providerContextUsage.positiveLong("maxTokens"),
                inputTokens = providerContextUsage.nonNegativeLong("inputTokens"),
                cachedInputTokens = providerContextUsage.nonNegativeLong("cachedInputTokens"),
                outputTokens = providerContextUsage.nonNegativeLong("outputTokens"),
                reasoningOutputTokens = providerContextUsage.nonNegativeLong("reasoningOutputTokens"),
                autoCompactThreshold = providerContextUsage.positiveLong("autoCompactThreshold"),
                updatedAt = providerUpdatedAt,
            )
        }
    }

    for (i in turnItems.lastIndex downTo 0) {
        val item = turnItems[i]
        if (item.string("type") != "compaction" || isRetiredProviderThreadItem(item, activeProviderThreadId)) {
            continue
        }
        val at = item.nonBlankString("startedAt") ?: item.nonBlankString("updatedAt")
        val snap = compactionSnapshot(item, null, at)
        if (snap != null) return snap
    }

    return null
}

private fun latestProviderTurnTokenUsage(
    projection: JsonObject,
    thread: JsonObject,
    activeProviderThread: JsonObject?,
): JsonObject? {
    val activeProviderThreadId = activeProviderThread?.nonBlankString("id")
    var latest: JsonObject? = null
    var latestEpoch = Long.MIN_VALUE

    for (turn in projection.objects("providerTurns")) {
        val usage = turn.objOrNull("tokenUsage") ?: continue
        if (activeProviderThreadId != null && turn.string("providerThreadId") != activeProviderThreadId) {
            continue
        }
        val epoch = parseEpochMillis(usage.nonBlankString("updatedAt")) ?: Long.MIN_VALUE
        if (latest == null || epoch >= latestEpoch) {
            latest = usage
            latestEpoch = epoch
        }
    }
    if (latest != null || activeProviderThread?.objOrNull("contextUsage") != null) return latest

    val forkedFrom = thread.objOrNull("forkedFrom") ?: return null
    if (forkedFrom.string("type") != "run") return null
    val targetThreadId = thread.nonBlankString("id") ?: return null
    val sourceThreadId = forkedFrom.nonBlankString("threadId") ?: return null
    val sourceRunId = forkedFrom.nonBlankString("runId") ?: return null
    val selectedInstanceId = thread.objOrNull("modelSelection")?.nonBlankString("instanceId")

    return projection.objects("contextTransfers").firstOrNull { transfer ->
        transfer.string("type") == "fork" &&
            transfer.string("targetThreadId") == targetThreadId &&
            transfer.string("sourceThreadId") == sourceThreadId &&
            transfer.objOrNull("sourcePoint")?.string("runId") == sourceRunId &&
            (selectedInstanceId == null || transfer.nonBlankString("sourceProviderInstanceId") == selectedInstanceId) &&
            (transfer.string("status") == "pending" || transfer.objOrNull("resolution")?.string("strategy") == "native_fork")
    }?.objOrNull("sourceTokenUsage")
}

private fun isRetiredProviderThreadItem(item: JsonObject, activeProviderThreadId: String?): Boolean {
    if (activeProviderThreadId == null) return false
    val itemProviderThreadId = item.nonBlankString("providerThreadId") ?: return false
    return itemProviderThreadId != activeProviderThreadId
}

private fun compactionSnapshot(
    item: JsonObject,
    maxTokens: Long?,
    updatedAt: String?,
): ContextWindowUsage? {
    val usedTokens = item.nonNegativeLong("afterTokenCount") ?: return null
    return buildUsageSnapshot(
        usedTokens = usedTokens,
        maxTokens = maxTokens,
        inputTokens = null,
        cachedInputTokens = null,
        outputTokens = null,
        reasoningOutputTokens = null,
        autoCompactThreshold = null,
        updatedAt = updatedAt,
    )
}

private fun buildUsageSnapshot(
    usedTokens: Long,
    maxTokens: Long?,
    inputTokens: Long?,
    cachedInputTokens: Long?,
    outputTokens: Long?,
    reasoningOutputTokens: Long?,
    autoCompactThreshold: Long?,
    updatedAt: String?,
): ContextWindowUsage {
    val validMax = maxTokens?.takeIf { it > 0L }
    val clampedUsed = max(0L, usedTokens)
    val usedPct = validMax?.let { max ->
        min(100f, ((clampedUsed.toDouble() / max.toDouble()) * 100.0).toFloat())
    }
    val remainingTokens = validMax?.let { max(0L, it - clampedUsed) }
    val remainingPct = usedPct?.let { max(0f, 100f - it) }
    return ContextWindowUsage(
        usedTokens = clampedUsed,
        maxTokens = validMax,
        remainingTokens = remainingTokens,
        usedPercentage = usedPct,
        remainingPercentage = remainingPct,
        inputTokens = inputTokens,
        cachedInputTokens = cachedInputTokens,
        outputTokens = outputTokens,
        reasoningOutputTokens = reasoningOutputTokens,
        autoCompactThreshold = autoCompactThreshold,
        updatedAt = updatedAt,
    )
}

private fun parseEpochMillis(iso: String?): Long? =
    iso?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

private fun JsonObject.objOrNull(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.nonBlankString(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.nonNegativeLong(key: String): Long? {
    val p = this[key] as? JsonPrimitive ?: return null
    if (p is JsonNull || p.isString) return null
    val v = p.longOrNull ?: p.doubleOrNull?.takeIf { it.isFinite() }?.roundToLong() ?: return null
    return v.takeIf { it >= 0L }
}

private fun JsonObject.positiveLong(key: String): Long? = nonNegativeLong(key)?.takeIf { it > 0L }
