/* Rules adapted from T3 Code client-runtime state/models.ts (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.ThreadSummary
import java.time.Instant

private val camelBoundaryRegex = Regex("([a-z])([A-Z])")
private val slugSeparatorRegex = Regex("[_-]+")
private val whitespaceSplitRegex = Regex("\\s+")
private val nonInitialCharsRegex = Regex("[^\\p{L}\\p{N}'’]+")

internal fun validThreadInstant(value: String?): Long? = value?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
internal fun threadWorkStartedAtMillis(thread: ThreadSummary): Long? {
    if (thread.activityRunStartedAtPresent) return validThreadInstant(thread.activityRunStartedAt)
    if (thread.latestRunCompletedAt == null && thread.latestRunId != null && thread.latestRunId == thread.activeRunId) {
        return validThreadInstant(thread.latestRunStartedAt) ?: validThreadInstant(thread.latestRunRequestedAt)
    }
    return null
}
internal fun threadWorkStartedAt(thread: ThreadSummary): String? {
    fun valid(value: String?) = value?.takeIf { validThreadInstant(it) != null }
    if (thread.activityRunStartedAtPresent) return valid(thread.activityRunStartedAt)
    if (thread.latestRunCompletedAt == null && thread.latestRunId != null && thread.latestRunId == thread.activeRunId)
        return valid(thread.latestRunStartedAt) ?: valid(thread.latestRunRequestedAt)
    return null
}
internal fun formatWorkDuration(elapsedMillis: Long): String {
    val seconds = elapsedMillis.coerceAtLeast(0) / 1000
    val minutes = seconds / 60
    return when {
        seconds < 60 -> l10n("${seconds}s", "${seconds}秒")
        minutes < 60 -> l10n("${minutes}m", "${minutes}分")
        else -> l10n("${minutes / 60}h ${minutes % 60}m", "${minutes / 60}小时${minutes % 60}分")
    }
}
internal fun threadStatusLabel(thread: ThreadSummary, now: Long, connection: ConnectionStatus = ConnectionStatus.Connected): String {
    val status = threadIndicator(thread, connection)
    val anchorMillis = when (status.kind) {
        "working" -> threadWorkStartedAtMillis(thread)
        "waiting" -> validThreadInstant(thread.latestRunCompletedAt)
        else -> null
    }
    val elapsed = anchorMillis?.let { " ${formatWorkDuration(now - it)}" }.orEmpty()
    return status.label + elapsed
}
internal fun threadProviders(thread: ThreadSummary, catalog: List<ProviderInstance>): List<ProviderInstance> {
    val currentId = thread.providerInstanceId ?: thread.modelInstanceId ?: return emptyList()
    val current = catalog.firstOrNull { it.instanceId == currentId } ?: return emptyList()
    val previous = thread.providerInstanceHistory.filter { it != currentId }.takeLast(2)
    return if (previous.isEmpty()) listOf(current)
    else previous.mapNotNull { id -> catalog.firstOrNull { it.instanceId == id } } + current
}
internal fun threadProviders(thread: ThreadSummary, catalogById: Map<String, ProviderInstance>): List<ProviderInstance> {
    if (catalogById.isEmpty()) return emptyList()
    val currentId = thread.providerInstanceId ?: thread.modelInstanceId ?: return emptyList()
    val current = catalogById[currentId] ?: return emptyList()
    val previous = thread.providerInstanceHistory.filter { it != currentId }.takeLast(2)
    return if (previous.isEmpty()) listOf(current)
    else previous.mapNotNull { catalogById[it] } + current
}
internal fun providerDisplayName(provider: ProviderInstance): String {
    val kind = when (provider.driver) { "codex" -> "Codex"; "claudeAgent" -> "Claude"; "opencode" -> "OpenCode"; "cursor" -> "Grok Build"; "grok" -> l10n("Grok Build (legacy ACP)", "Grok Build（旧版 ACP）"); "githubCopilot" -> "GitHub Copilot"; else -> humanizeProviderSlug(provider.driver) }
    val supplied = provider.displayName?.trim()?.takeIf { it.isNotEmpty() }
    if (supplied != null && supplied != kind) return supplied
    if (provider.instanceId != provider.driver) return humanizeProviderSlug(provider.instanceId).ifBlank { supplied ?: kind }
    return supplied ?: kind
}
private fun humanizeProviderSlug(value: String): String = value.replace(camelBoundaryRegex, "$1 $2").replace(slugSeparatorRegex, " ").trim()
    .split(whitespaceSplitRegex).joinToString(" ") { it.replaceFirstChar(Char::titlecase) }
internal fun providerInitials(label: String): String {
    val words = label.replace(nonInitialCharsRegex, " ").split(whitespaceSplitRegex)
        .map { it.trim('\'', '’') }.filter { it.isNotEmpty() }
    return if (words.size <= 1) words.firstOrNull().orEmpty().take(2).uppercase(java.util.Locale.ROOT)
    else words.take(2).joinToString("") { it.take(1) }.uppercase(java.util.Locale.ROOT)
}

/** One foreground clock per list; snoozes wake at their deadline, not at the next minute. */
internal fun nextThreadClockDelay(now: Long, liveTiming: Boolean, snoozeDeadlines: List<Long>): Long {
    val interval = if (liveTiming) 1000L else 60_000L
    val boundary = interval - Math.floorMod(now, interval)
    val wake = snoozeDeadlines.filter { it > now }.minOrNull()?.let { it - now } ?: boundary
    return minOf(boundary, wake).coerceAtLeast(1)
}
