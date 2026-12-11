/* Subagent roster and row presentation adapted from T3 Code client-runtime
 * (state/threadSubagents.ts, state/subagentDisplay.ts), shared/orchestrationTiming.ts and
 * mobile features/threads (threadAgentsPresentation.ts, subagent-card-presentation.ts) (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ConversationRun
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.isSubagentActiveStatus
import com.tajchert.trefoil.core.model.isSubagentTerminalStatus
import java.util.Locale

/** T3 `deriveThreadTurnSubagents` result: "this turn's agents". */
internal data class SubagentRoster(
    val runId: String?,
    val turnActive: Boolean,
    val latestTurn: Boolean,
    val subagents: List<Subagent>,
    val liveCount: Int,
    val settledCount: Int,
)

/** T3 `resolveSubagentPillSegment`: `"2/5"` while live, else `"5 done"`. */
internal data class SubagentPill(val label: String, val accessibilityLabel: String)

internal enum class SubagentTone { Working, Completed, Failed, Stopped }

private val ACTIVE_RUN_STATUSES = setOf("preparing", "starting", "running", "waiting")
private val CHILD_TERMINAL_STATUSES = setOf("completed", "failed", "cancelled", "interrupted", "error")
private val REASONING_EFFORT_OPTION_IDS = listOf("reasoningEffort", "effort", "reasoning", "variant", "reasoning_effort", "thinking_level")
private const val PROMPT_TITLE_LIMIT = 80
private const val DETAIL_LIMIT = 280

/** Whether a child thread summary itself reports an actively running turn (never treats `idle` as working). */
internal fun childThreadIsActivelyRunning(thread: ThreadSummary): Boolean =
    (thread.activityRunStatus ?: thread.status).lowercase(Locale.ROOT) in ACTIVE_RUN_STATUSES

private fun settledStatusFromChildThread(child: ThreadSummary): String? {
    val raw = (child.activityRunStatus ?: child.status).lowercase(Locale.ROOT)
    return when {
        raw == "error" -> "failed"
        raw in CHILD_TERMINAL_STATUSES -> raw
        raw == "idle" && child.latestRunId != null -> "idle"
        else -> null
    }
}

/**
 * Reconciles parent-projected [subagents] with live child [threads]:
 * - Upgrades non-active subagents to `"running"` only when their child thread is actively running.
 * - Settles stale active subagents when their child thread is explicitly settled/idle with no active run.
 * - Preserves server-reported status verbatim when no local child thread exists (e.g. Antigravity native subagents).
 */
internal fun effectiveSubagents(subagents: List<Subagent>, threads: List<ThreadSummary>): List<Subagent> {
    if (subagents.isEmpty() || threads.isEmpty()) return subagents
    val threadById = threads.associateBy { it.id }
    var changed = false
    val reconciled = subagents.map { subagent ->
        val child = subagent.childThreadId?.let(threadById::get) ?: return@map subagent
        val childRunning = childThreadIsActivelyRunning(child)
        val effectiveStatus = when {
            childRunning && !subagent.isActive -> "running"
            !childRunning && subagent.isActive && child.activeRunId == null && !child.completionHeldBackgroundWork ->
                settledStatusFromChildThread(child) ?: subagent.status
            else -> subagent.status
        }
        if (effectiveStatus == subagent.status) subagent
        else {
            changed = true
            subagent.copy(status = effectiveStatus)
        }
    }
    return if (changed) reconciled else subagents
}

private fun subagentOrderKey(subagent: Subagent): Long = validThreadInstant(subagent.startedAt ?: subagent.updatedAt) ?: 0L

/** Port of `deriveThreadTurnSubagents`; null when the list is empty. */
internal fun subagentRoster(runs: List<ConversationRun>, subagents: List<Subagent>): SubagentRoster? {
    val rolledBack = runs.filter { it.status == "rolled_back" }.map { it.id }.toSet()
    val eligible = subagents.filter { it.runId == null || it.runId !in rolledBack }
    val first = eligible.firstOrNull() ?: return null
    val activeRun = runs.filter { it.status in ACTIVE_RUN_STATUSES }
        .withIndex()
        .maxWithOrNull(compareBy({ it.value.ordinal ?: Int.MIN_VALUE }, { it.index }))
        ?.value
    fun updated(s: Subagent) = validThreadInstant(s.updatedAt) ?: 0L
    val latestUpdated = eligible.fold(first) { latest, s -> if (updated(s) > updated(latest)) s else latest }
    // Ordinal, not list position: a reordered queue can leave runs out of order. Queued and never-started runs replace nothing.
    val latestStartedRun = runs.fold<ConversationRun, ConversationRun?>(null) { latest, run ->
        if (run.startedAt != null && run.id !in rolledBack && (latest == null || (run.ordinal ?: 0) > (latest.ordinal ?: 0))) run else latest
    }
    val latestStartedRunHasAgents = latestStartedRun != null && eligible.any { it.runId == latestStartedRun.id }
    val runId = activeRun?.id ?: if (latestStartedRunHasAgents) latestStartedRun?.id else latestUpdated.runId
    val roster = eligible.filter { it.runId == runId || it.isActive || it.workflow != null }
        .sortedWith(compareBy<Subagent> { !it.isActive }.thenBy { subagentOrderKey(it) }.thenBy { it.id })
    if (roster.isEmpty()) return null
    val live = roster.count { it.isActive }
    val settled = roster.count { !it.isActive && it.isTerminal }
    return SubagentRoster(runId, activeRun != null, runId == null || latestStartedRun == null || runId == latestStartedRun.id, roster, live, settled)
}

/** Port of `resolveSubagentPillSegment`; null when the entry point should be hidden. */
internal fun subagentPill(roster: SubagentRoster?): SubagentPill? {
    if (roster == null) return null
    // Finished agents stay reachable until a later turn replaces them; workflows always stay reachable.
    if (!roster.turnActive && !roster.latestTurn && roster.liveCount == 0 && roster.subagents.none { it.workflow != null }) return null
    val total = roster.subagents.size
    if (roster.liveCount > 0) return SubagentPill("${roster.liveCount}/$total", "${roster.liveCount} of $total agents working")
    val idleCount = roster.subagents.count { it.status == "idle" }
    if (idleCount > 0 && roster.settledCount > 0) {
        return SubagentPill(
            "$idleCount idle \u00B7 ${roster.settledCount} done",
            "$idleCount ${if (idleCount == 1) "agent" else "agents"} idle, ${roster.settledCount} done",
        )
    }
    if (roster.settledCount == 0 && idleCount > 0) {
        return SubagentPill("$idleCount idle", "$idleCount ${if (idleCount == 1) "agent" else "agents"} idle")
    }
    return SubagentPill("${roster.settledCount} done", "${roster.settledCount} ${if (roster.settledCount == 1) "agent" else "agents"} done")
}

/** Localizes the compact pill label (`"4 done"` -> `"4 已完成"`, `"4 idle"` -> `"4 空闲"`, `"2 idle · 1 done"` -> `"2 空闲 · 1 已完成"`). */
internal fun localizedSubagentPillLabel(label: String): String {
    if (" \u00B7 " in label) {
        val zh = label.split(" \u00B7 ").joinToString(" \u00B7 ") { part ->
            when {
                part.endsWith(" done") -> "${part.removeSuffix(" done")} 已完成"
                part.endsWith(" idle") -> "${part.removeSuffix(" idle")} 空闲"
                else -> part
            }
        }
        return l10n(label, zh)
    }
    return when {
        label.endsWith(" done") -> l10n(label, "${label.removeSuffix(" done")} 已完成")
        label.endsWith(" idle") -> l10n(label, "${label.removeSuffix(" idle")} 空闲")
        else -> label
    }
}

private val SUBAGENT_PREFIX = Regex("^Subagent:\\s*", RegexOption.IGNORE_CASE)
private val ROOT_PATH = Regex("^/root/(?:[^/]+/)*([^/]+)/?$")

internal fun formatSubagentDisplayTitle(title: String): String {
    val display = title.replace(SUBAGENT_PREFIX, "")
    val name = ROOT_PATH.find(display)?.groupValues?.get(1) ?: return display
    val words = name.replace(Regex("[_\\s]+"), " ").trim()
        .replace(Regex("(^|\\s)\\S")) { it.value.uppercase() }
    return words.ifEmpty { display }
}

/** `rowTitle` + `formatSubagentDisplayTitle`: title, else prompt (80 chars), else "Subagent". */
internal fun subagentRowTitle(subagent: Subagent): String {
    subagent.title?.trim()?.takeIf { it.isNotEmpty() }?.let { return formatSubagentDisplayTitle(it) }
    val prompt = subagent.prompt.trim()
    if (prompt.isEmpty()) return "Subagent"
    return if (prompt.length > PROMPT_TITLE_LIMIT) prompt.take(PROMPT_TITLE_LIMIT - 3) + "..." else prompt
}

/** Working / Waiting / Idle / Completed / Failed / Cancelled / Interrupted; unknown -> "Stopped". */
internal fun subagentStatusLabel(status: String): String = when (status) {
    "pending", "running" -> l10n("Working", "运行中")
    "waiting" -> l10n("Waiting", "等待中")
    "idle" -> l10n("Idle", "空闲")
    "completed" -> l10n("Completed", "已完成")
    "failed" -> l10n("Failed", "失败")
    "cancelled" -> l10n("Cancelled", "已取消")
    "interrupted" -> l10n("Interrupted", "已中断")
    else -> l10n("Stopped", "已停止")
}

internal fun subagentTone(status: String): SubagentTone = when {
    isSubagentActiveStatus(status) -> SubagentTone.Working
    status == "completed" -> SubagentTone.Completed
    status == "failed" -> SubagentTone.Failed
    else -> SubagentTone.Stopped
}

private val WHITESPACE = Regex("[\\s\\u00A0]+")
private val MD_LINK = Regex("!?\\[([^\\]]+)\\]\\((?:\\\\.|[^\\\\()]|\\((?:\\\\.|[^\\\\()])*\\))*\\)")
private val LIST_BULLET = Regex("^[ \\t]*[-*][ \\t]+", RegexOption.MULTILINE)
private val SYSTEM_ENVELOPE_PREFACE = Regex(
    "^The following is a <SYSTEM_MESSAGE>[^\\n]*(?:\\n+It is provided by the system[^\\n]*)?\\s*",
    RegexOption.IGNORE_CASE,
)
private val MESSAGE_METADATA_HEADER = Regex(
    "^\\[Message\\]\\s+(?:(?:timestamp|sender|priority|from|to|id)=\\S+\\s+)*content=",
    RegexOption.IGNORE_CASE,
)
private val SYSTEM_XML_TAG = Regex(
    "</?(?:SYSTEM_MESSAGE|USER_REQUEST|task-notification|subagent|message|summary|result|status|task-id|output-file)(?:\\s[^>]*)?>",
    RegexOption.IGNORE_CASE,
)

/** Strips common system/subagent XML wrapper tags and `[Message] ... content=` metadata headers for compact previews. */
internal fun stripSubagentEnvelopeMarkup(raw: String): String {
    var text = raw.trim()
    if (text.isEmpty()) return ""
    text = text.replace(SYSTEM_ENVELOPE_PREFACE, "").trimStart()
    text = text.replace(SYSTEM_XML_TAG, " ").trim()
    text = text.replace(MESSAGE_METADATA_HEADER, "").trimStart()
    return text
}

/** T3 `subagentDetailPreview`: result for terminal agents, progress otherwise; whitespace-collapsed, capped at 280 chars. */
private fun subagentDetailPreview(subagent: Subagent): String? {
    val terminal = isSubagentTerminalStatus(subagent.status)
    val preferred = if (terminal) subagent.result else subagent.progress
    val fallback = if (terminal) subagent.progress else subagent.result
    val raw = preferred?.trimStart()?.takeIf { it.isNotEmpty() } ?: fallback?.trimStart() ?: ""
    val detail = stripSubagentEnvelopeMarkup(raw).trimEnd().replace(WHITESPACE, " ")
    if (detail.length <= DETAIL_LIMIT) return detail.ifEmpty { null }
    var end = DETAIL_LIMIT
    if (detail[end - 1].isHighSurrogate() && detail[end].isLowSurrogate()) end -= 1
    return detail.substring(0, end).trimEnd() + "\u2026"
}

/** `subagentDetailPreview` then `subagentCardDetail`; null when nothing to show. */
internal fun subagentDetail(subagent: Subagent): String? {
    val detail = subagentDetailPreview(subagent)
    if (detail.isNullOrEmpty() || Regex("^Child task ended with status\\b", RegexOption.IGNORE_CASE).containsMatchIn(detail)) return null
    return detail.replace(MD_LINK, "\$1").replace("`", "").replace(LIST_BULLET, "").replace(WHITESPACE, " ").trim().ifEmpty { null }
}

/** `deriveSubagentElapsedMs`: null without `startedAt`; live agents run to [now]; 0 -> null. */
internal fun subagentElapsedMs(subagent: Subagent, now: Long): Long? {
    val start = validThreadInstant(subagent.startedAt) ?: return null
    val end = if (subagent.isActive) now else validThreadInstant(subagent.completedAt) ?: return null
    return (end - start).coerceAtLeast(0).takeIf { it > 0 }
}

/** `formatDuration`: `"350ms"`, `"1.2s"`, `"42s"`, `"1h 2m 3s"` style. */
internal fun formatSubagentDuration(elapsedMillis: Long): String {
    if (elapsedMillis < 0) return "0ms"
    if (elapsedMillis < 1_000) return "${maxOf(1L, elapsedMillis)}ms"
    if (elapsedMillis < 10_000) {
        val tenths = Math.round(elapsedMillis / 100.0)
        return if (tenths % 10 == 0L) "${tenths / 10}s" else "${tenths / 10}.${tenths % 10}s"
    }
    // Choose the unit after rounding so 59.5 seconds never renders as "60s".
    val total = Math.round(elapsedMillis / 1_000.0)
    if (total < 60) return "${total}s"
    return listOf(total / 3_600 to "h", total % 3_600 / 60 to "m", total % 60 to "s").filter { it.first > 0 }.joinToString(" ") { "${it.first}${it.second}" }
}

/** "Provider · Model · Effort" with catalog labels; null when nothing is known. */
internal fun subagentModelLine(subagent: Subagent, providers: List<ProviderInstance>, models: List<ModelOption>): String? {
    val provider = listOfNotNull(subagent.providerInstanceId, subagent.selectionInstanceId).firstNotNullOfOrNull { id -> providers.firstOrNull { it.instanceId == id } }
    val selectionModel = subagent.selectionModel?.trim()?.takeIf { it.isNotEmpty() }
    val slug = subagent.model?.trim()?.takeIf { it.isNotEmpty() } ?: selectionModel
    val instanceIds = listOfNotNull(subagent.selectionInstanceId, subagent.providerInstanceId)
    val modelLabel = slug?.let { s -> models.firstOrNull { it.instanceId in instanceIds && it.model == s }?.label?.takeIf { it.isNotBlank() } ?: s }
    // The selection's effort only describes the reported model when both name the same one.
    val effort = if (slug != null && selectionModel == slug) {
        REASONING_EFFORT_OPTION_IDS.firstNotNullOfOrNull { subagent.selectionOptions[it]?.trim()?.takeIf { v -> v.isNotEmpty() } }
            ?.replaceFirstChar { it.uppercase() }
    } else null
    return listOfNotNull(provider?.let(::providerDisplayName), modelLabel, effort).filter { it.isNotEmpty() }.joinToString(" \u00B7 ").ifEmpty { null }
}

/** "k/n agents done" for a workflow coordinator; null for plain subagents. */
internal fun subagentWorkflowSummary(subagent: Subagent): String? {
    val agents = subagent.workflow?.agents ?: return null
    return "${agents.count { it.state == "completed" }}/${agents.size} agents done"
}

/** Localized workflow progress summary for UI rows; null for plain subagents. */
internal fun localizedSubagentWorkflowSummary(subagent: Subagent): String? {
    val agents = subagent.workflow?.agents ?: return null
    val done = agents.count { it.state == "completed" }
    return l10n("$done/${agents.size} agents done", "已完成 $done/${agents.size} 个代理")
}

/** Tone for a workflow member (`queued|running|completed|failed` plus standard subagent statuses). */
internal fun workflowAgentTone(state: String): SubagentTone = when (state.lowercase(Locale.ROOT)) {
    "pending", "running", "waiting" -> SubagentTone.Working
    "completed" -> SubagentTone.Completed
    "failed", "error" -> SubagentTone.Failed
    else -> SubagentTone.Stopped
}

/** Localized status label for a workflow member (`queued` -> Queued / 排队中, else [subagentStatusLabel]). */
internal fun workflowAgentStatusLabel(state: String): String = when (val normalized = state.lowercase(Locale.ROOT)) {
    "queued" -> l10n("Queued", "排队中")
    "error" -> l10n("Failed", "失败")
    else -> subagentStatusLabel(normalized)
}

/** Resolves a workflow member's model slug against catalog [models], falling back to the raw slug. */
internal fun workflowAgentModelLabel(
    model: String?,
    providerInstanceId: String?,
    models: List<ModelOption>,
): String? {
    val slug = model?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val matched = if (providerInstanceId != null) {
        models.firstOrNull { it.instanceId == providerInstanceId && it.model == slug }
            ?: models.firstOrNull { it.model == slug }
    } else {
        models.firstOrNull { it.model == slug }
    }
    return matched?.label?.takeIf { it.isNotBlank() } ?: slug
}

/**
 * The local child thread a row opens, or null when the row is not tappable. Remote tasks
 * (`remoteChild` without `childThreadId`) are never openable in v1.
 */
internal fun subagentOpenThreadId(subagent: Subagent): String? = subagent.childThreadId?.takeIf { it.isNotBlank() }
