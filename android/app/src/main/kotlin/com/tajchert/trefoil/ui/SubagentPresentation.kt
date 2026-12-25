/* Subagent roster and row presentation adapted from T3 Code client-runtime
 * (state/threadSubagents.ts, state/subagentDisplay.ts), shared/orchestrationTiming.ts and
 * mobile features/threads (threadAgentsPresentation.ts, subagent-card-presentation.ts) (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ChildPendingApproval
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ConversationRun
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ModelOptionDescriptor
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.isSubagentActiveStatus
import com.tajchert.trefoil.core.model.isSubagentTerminalStatus
import java.util.Locale

/** Category of a user-facing request currently blocking a subagent child thread. */
internal enum class SubagentPendingRequestKind { Secret, Link, Approval, Input }

/** Pending request details surfaced on subagent rows and lists so users know which subagent is asking. */
internal data class SubagentPendingRequest(
    val kind: SubagentPendingRequestKind,
    val summary: String? = null,
) {
    val isSecret: Boolean get() = kind == SubagentPendingRequestKind.Secret
}

/** T3 `deriveThreadTurnSubagents` result: "this turn's agents". */
internal data class SubagentRoster(
    val runId: String?,
    val turnActive: Boolean,
    val latestTurn: Boolean,
    val subagents: List<Subagent>,
    val liveCount: Int,
    val settledCount: Int,
    val attentionCount: Int = 0,
)

/** T3 `resolveSubagentPillSegment`: `"2/5"` while live, else `"5 done"`. */
internal data class SubagentPill(
    val label: String,
    val accessibilityLabel: String,
    val attentionCount: Int = 0,
    val hasSecretRequest: Boolean = false,
)

internal enum class SubagentTone { Working, NeedsAttention, Completed, Failed, Stopped }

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

internal fun classifySubagentPendingRequest(
    pendingRequestKind: String?,
    pendingRequestId: String? = null,
    pendingRequestUserOnly: Boolean = false,
    backgroundWorkNeedsUserAction: Boolean = false,
    summary: String? = null,
): SubagentPendingRequest? {
    val normalizedKind = pendingRequestKind?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() && it != "auth_refresh" }
    val normalizedId = pendingRequestId?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val kind = when {
        normalizedKind == "secret_request" -> SubagentPendingRequestKind.Secret
        normalizedKind == "link_request" -> SubagentPendingRequestKind.Link
        normalizedKind == "user_input" -> when {
            pendingRequestUserOnly -> if ("link" in normalizedId) SubagentPendingRequestKind.Link else SubagentPendingRequestKind.Secret
            else -> SubagentPendingRequestKind.Input
        }
        normalizedKind != null -> SubagentPendingRequestKind.Approval
        backgroundWorkNeedsUserAction -> SubagentPendingRequestKind.Input
        else -> return null
    }
    return SubagentPendingRequest(kind = kind, summary = summary?.trim()?.takeIf { it.isNotEmpty() })
}

internal fun threadPendingRequest(
    thread: ThreadSummary?,
    childApproval: ChildPendingApproval? = null,
    allowWhenSettled: Boolean = false,
): SubagentPendingRequest? {
    val approvalSummary = childApproval?.request?.let { req ->
        req.title.trim().takeIf { it.isNotEmpty() }
            ?: req.detail?.trim()?.takeIf { it.isNotEmpty() }
    }
    if (thread == null) {
        val kind = childApproval?.request?.kind ?: return null
        return classifySubagentPendingRequest(kind, childApproval.request.id, summary = approvalSummary)
    }
    val rawStatus = (thread.activityRunStatus ?: thread.status).lowercase(Locale.ROOT)
    val settled = rawStatus in CHILD_TERMINAL_STATUSES
    val userOnly = thread.pendingRequestUserOnly
    if (settled && !allowWhenSettled && !userOnly && childApproval == null) return null
    val rawKind = thread.pendingRequestKind?.takeIf { it != "auth_refresh" } ?: childApproval?.request?.kind
    val rawId = thread.pendingRequestId ?: childApproval?.request?.id
    return classifySubagentPendingRequest(
        pendingRequestKind = rawKind,
        pendingRequestId = rawId,
        pendingRequestUserOnly = userOnly,
        backgroundWorkNeedsUserAction = thread.backgroundWorkNeedsUserAction,
        summary = approvalSummary,
    )
}

internal fun subagentPendingRequest(subagent: Subagent): SubagentPendingRequest? {
    if (subagent.isTerminal && !subagent.pendingRequestUserOnly) return null
    return classifySubagentPendingRequest(
        pendingRequestKind = subagent.pendingRequestKind,
        pendingRequestId = subagent.pendingRequestId,
        pendingRequestUserOnly = subagent.pendingRequestUserOnly,
        summary = subagent.pendingRequestSummary,
    )
}

internal fun subagentPendingRequestLabel(kind: SubagentPendingRequestKind): String = when (kind) {
    SubagentPendingRequestKind.Secret -> l10n("Needs secret", "请求隐私密钥")
    SubagentPendingRequestKind.Link -> l10n("Link device", "请求配对设备")
    SubagentPendingRequestKind.Approval -> l10n("Needs approval", "待审批")
    SubagentPendingRequestKind.Input -> l10n("Needs input", "待回答")
}

internal fun subagentPendingRequestHint(kind: SubagentPendingRequestKind): String = when (kind) {
    SubagentPendingRequestKind.Secret -> l10n("Waiting for secret · tap to respond", "等待输入隐私密钥 · 点击处理")
    SubagentPendingRequestKind.Link -> l10n("Waiting to link device · tap to respond", "等待配对设备 · 点击处理")
    SubagentPendingRequestKind.Approval -> l10n("Waiting for approval · tap to review", "等待审批 · 点击处理")
    SubagentPendingRequestKind.Input -> l10n("Waiting for your reply · tap to answer", "等待你的回复 · 点击回答")
}

/**
 * Reconciles parent-projected [subagents] with live child [threads] and optional [childApprovals]:
 * - Upgrades non-active subagents to `"running"` only when their child thread is actively running.
 * - Settles stale active subagents when their child thread is explicitly settled/idle with no active run.
 * - Mirrors child thread pending user requests (secrets, device links, approvals, questions) onto the subagent.
 * - Preserves server-reported status verbatim when no local child thread exists (e.g. Antigravity native subagents).
 */
internal fun effectiveSubagents(
    subagents: List<Subagent>,
    threads: List<ThreadSummary>,
    childApprovals: List<ChildPendingApproval> = emptyList(),
): List<Subagent> {
    if (subagents.isEmpty() || (threads.isEmpty() && childApprovals.isEmpty())) return subagents
    val threadById = if (threads.isEmpty()) emptyMap() else threads.associateBy { it.id }
    val approvalByThreadId = if (childApprovals.isEmpty()) emptyMap() else childApprovals.associateBy { it.threadId }
    return effectiveSubagentsIndexed(subagents, threadById, approvalByThreadId)
}

internal fun effectiveSubagentsIndexed(
    subagents: List<Subagent>,
    threadById: Map<String, ThreadSummary>,
    approvalByThreadId: Map<String, ChildPendingApproval>,
): List<Subagent> {
    if (subagents.isEmpty() || (threadById.isEmpty() && approvalByThreadId.isEmpty())) return subagents
    var changed = false
    val reconciled = subagents.map { subagent ->
        val childId = subagent.childThreadId
        val child = childId?.let(threadById::get)
        val approval = childId?.let(approvalByThreadId::get)
        if (child == null && approval == null) return@map subagent
        val childRunning = child != null && childThreadIsActivelyRunning(child)
        val effectiveStatus = when {
            child == null -> subagent.status
            childRunning && !subagent.isActive -> "running"
            !childRunning && subagent.isActive && child.activeRunId == null && !child.completionHeldBackgroundWork ->
                settledStatusFromChildThread(child) ?: subagent.status
            else -> subagent.status
        }
        val allowRequest = !isSubagentTerminalStatus(effectiveStatus) || child?.pendingRequestUserOnly == true || approval != null
        val pendingKind = if (!allowRequest) null else {
            child?.pendingRequestKind?.takeIf { it != "auth_refresh" }
                ?: approval?.request?.kind
                ?: if (child?.backgroundWorkNeedsUserAction == true) "user_input" else null
        }
        val pendingId = if (pendingKind == null) null else child?.pendingRequestId ?: approval?.request?.id
        val pendingUserOnly = pendingKind != null && (child?.pendingRequestUserOnly == true)
        val pendingSummary = if (pendingKind == null) null else approval?.request?.let { req ->
            req.title.trim().takeIf { it.isNotEmpty() }
                ?: req.detail?.trim()?.takeIf { it.isNotEmpty() }
        }
        if (effectiveStatus == subagent.status &&
            pendingId == subagent.pendingRequestId &&
            pendingKind == subagent.pendingRequestKind &&
            pendingUserOnly == subagent.pendingRequestUserOnly &&
            pendingSummary == subagent.pendingRequestSummary
        ) {
            subagent
        } else {
            changed = true
            subagent.copy(
                status = effectiveStatus,
                pendingRequestId = pendingId,
                pendingRequestKind = pendingKind,
                pendingRequestUserOnly = pendingUserOnly,
                pendingRequestSummary = pendingSummary,
            )
        }
    }
    return if (changed) reconciled else subagents
}

private fun subagentOrderKey(subagent: Subagent): Long = validThreadInstant(subagent.startedAt ?: subagent.updatedAt) ?: 0L

/**
 * The ids of the threads listed for the open thread's environment (archived and deleted ones left out), or null while they are not
 * known to be complete: offline or replaying, or a slim shell (which leaves idle subagents out) before the open thread's
 * family was read. T3 `childShellsComplete`.
 */
internal fun completeShellThreadIds(state: ClientState): Set<String>? {
    val open = state.selectedThreadId ?: return null
    if (state.connection != ConnectionStatus.Connected || !state.shellLive) return null
    if (state.familiesRead?.contains(open) == false) return null
    return state.threads.mapNotNullTo(HashSet()) { thread ->
        thread.id.takeIf { !thread.archived && thread.archivedAt == null && thread.deletedAt == null }
    }
}

/** T3 `selectLatestSubagentsByChildThread`: whether [next] replaces [previous] as the row of the child thread both ran in. */
private fun replacesLocal(previous: Subagent, next: Subagent): Boolean {
    fun running(s: Subagent) = s.isActive && s.status != "pending"
    if (running(previous) != running(next)) return running(next)
    return subagentOrderKey(next) >= subagentOrderKey(previous)
}

/** T3 `isPreferredRemoteSubagent`. */
private fun replacesRemote(previous: Subagent, next: Subagent): Boolean {
    fun rank(s: Subagent) = if (!s.isActive) 0 else if (s.status == "pending") 1 else 2
    return compareValuesBy(next, previous, { rank(it) }, { subagentOrderKey(it) }, { validThreadInstant(it.updatedAt) ?: 0L }, { it.id }) >= 0
}

/** T3 `deduplicateSubagentsByThread`: one row per child thread, here or on a linked machine; agents without one all stay. */
private fun onePerChildThread(subagents: List<Subagent>): List<Subagent> {
    val kept = LinkedHashMap<Any, Subagent>()
    subagents.forEachIndexed { index, next ->
        val child = next.childThreadId?.takeIf { it.isNotBlank() }
        val remote = next.remoteChild
        val key: Any = child ?: remote?.let { it.environmentId to it.threadId } ?: index
        val previous = kept[key]
        if (previous == null || (if (child != null) replacesLocal(previous, next) else replacesRemote(previous, next))) kept[key] = next
    }
    return kept.values.toList()
}

/**
 * Port of `deriveThreadTurnSubagents`; null when the list is empty. [shellThreadIds] (see [completeShellThreadIds]) hides
 * settled agents whose child thread was archived or deleted; null hides nothing.
 */
internal fun subagentRoster(runs: List<ConversationRun>, subagents: List<Subagent>, shellThreadIds: Set<String>? = null): SubagentRoster? {
    val rolledBack = runs.filter { it.status == "rolled_back" }.map { it.id }.toSet()
    fun gone(s: Subagent) = shellThreadIds != null && !s.childThreadId.isNullOrBlank() && s.childThreadId !in shellThreadIds && !s.isActive
    val eligible = subagents.filter { (it.runId == null || it.runId !in rolledBack) && !gone(it) }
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
    val roster = onePerChildThread(eligible.filter { it.runId == runId || it.isActive || it.workflow != null || subagentPendingRequest(it) != null })
        .sortedWith(
            compareBy<Subagent> { subagentPendingRequest(it) == null }
                .thenBy { !it.isActive }
                .thenBy { subagentOrderKey(it) }
                .thenBy { it.id },
        )
    if (roster.isEmpty()) return null
    val live = roster.count { it.isActive }
    val settled = roster.count { !it.isActive && it.isTerminal }
    val attention = roster.count { subagentPendingRequest(it) != null }
    return SubagentRoster(runId, activeRun != null, runId == null || latestStartedRun == null || runId == latestStartedRun.id, roster, live, settled, attention)
}

/** Port of `resolveSubagentPillSegment`; null when the entry point should be hidden. */
internal fun subagentPill(roster: SubagentRoster?): SubagentPill? {
    if (roster == null) return null
    val attention = roster.attentionCount.coerceAtLeast(roster.subagents.count { subagentPendingRequest(it) != null })
    // Finished agents stay reachable until a later turn replaces them; workflows and pending requests always stay reachable.
    if (!roster.turnActive && !roster.latestTurn && roster.liveCount == 0 && attention == 0 && roster.subagents.none { it.workflow != null }) return null
    val total = roster.subagents.size
    if (attention > 0) {
        val secretCount = roster.subagents.count { subagentPendingRequest(it)?.isSecret == true }
        val hasSecret = secretCount > 0
        val attentionTag = if (hasSecret && secretCount == attention) "$attention secret" else "$attention needs you"
        val label = if (roster.liveCount > 0) "$attentionTag \u00B7 ${roster.liveCount}/$total" else attentionTag
        val accessibility = if (hasSecret) {
            "$attention ${if (attention == 1) "agent" else "agents"} requesting a secret"
        } else {
            "$attention ${if (attention == 1) "agent" else "agents"} need attention"
        }
        return SubagentPill(label, accessibility, attentionCount = attention, hasSecretRequest = hasSecret)
    }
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

/** Localizes the compact pill label (`"4 done"` -> `"4 已完成"`, `"1 secret · 2/4"` -> `"1 密钥请求 · 2/4"`). */
internal fun localizedSubagentPillLabel(label: String): String {
    fun localizePart(part: String): String = when {
        part.endsWith(" secret") -> "${part.removeSuffix(" secret")} 密钥请求"
        part.endsWith(" needs you") -> "${part.removeSuffix(" needs you")} 待处理"
        part.endsWith(" done") -> "${part.removeSuffix(" done")} 已完成"
        part.endsWith(" idle") -> "${part.removeSuffix(" idle")} 空闲"
        else -> part
    }
    if (" \u00B7 " in label) {
        val zh = label.split(" \u00B7 ").joinToString(" \u00B7 ", transform = ::localizePart)
        return l10n(label, zh)
    }
    val zh = localizePart(label)
    return if (zh == label) label else l10n(label, zh)
}

private val SUBAGENT_PREFIX = Regex("^Subagent:\\s*", RegexOption.IGNORE_CASE)
private val ROOT_PATH = Regex("^/root/(?:[^/]+/)*([^/]+)/?$")
private val SUBAGENT_WORD_SEP = Regex("[_\\s]+")
private val SUBAGENT_WORD_START = Regex("(^|\\s)\\S")
private val CHILD_TASK_ENDED_PREFIX = Regex("^Child task ended with status\\b", RegexOption.IGNORE_CASE)

internal fun formatSubagentDisplayTitle(title: String): String {
    val display = title.replace(SUBAGENT_PREFIX, "")
    val name = ROOT_PATH.find(display)?.groupValues?.get(1) ?: return display
    val words = name.replace(SUBAGENT_WORD_SEP, " ").trim()
        .replace(SUBAGENT_WORD_START) { it.value.uppercase() }
    return words.ifEmpty { display }
}

/** `rowTitle` + `formatSubagentDisplayTitle`: title, else prompt (80 chars), else "Subagent". */
internal fun subagentRowTitle(subagent: Subagent): String {
    subagent.title?.trim()?.takeIf { it.isNotEmpty() }?.let { return formatSubagentDisplayTitle(it) }
    val prompt = subagent.prompt.trim()
    if (prompt.isEmpty()) return l10n("Subagent", "子代理")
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

internal fun subagentTone(subagent: Subagent): SubagentTone =
    if (subagentPendingRequest(subagent) != null) SubagentTone.NeedsAttention else subagentTone(subagent.status)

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
    if (detail.isNullOrEmpty() || CHILD_TASK_ENDED_PREFIX.containsMatchIn(detail)) return null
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

private fun shortLine(slug: String, instanceIds: List<String>, options: Map<String, String>, models: List<ModelOption>): String {
    val name = shortModelName(slug, instanceIds, models)
    val (optionId, value) = REASONING_EFFORT_OPTION_IDS.firstNotNullOfOrNull { id ->
        options[id]?.trim()?.takeIf { it.isNotEmpty() }?.let { id to it }
    } ?: return name
    val choice = (catalogEntry(slug, instanceIds, models)?.descriptor(optionId) as? ModelOptionDescriptor.Select)
        ?.choices?.firstOrNull { it.id == value }
    val effortText = choice?.label?.takeIf { it.isNotBlank() }
        ?: value.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    return "$name \u00B7 $effortText"
}

/** "Model · Effort" for an agent row; null when no model is known. */
internal fun subagentShortModelLine(subagent: Subagent, models: List<ModelOption>): String? {
    val selectionModel = subagent.selectionModel?.trim()?.takeIf { it.isNotEmpty() }
    val slug = subagent.model?.trim()?.takeIf { it.isNotEmpty() } ?: selectionModel ?: return null
    // The selection's effort only describes the reported model when both name the same one.
    val options = if (selectionModel == slug) subagent.selectionOptions else emptyMap()
    return shortLine(slug, listOfNotNull(subagent.selectionInstanceId, subagent.providerInstanceId), options, models)
}

/** "Model · Effort" of a thread's own model selection; null when no model is known. */
internal fun threadShortModelLine(thread: ThreadSummary, models: List<ModelOption>): String? {
    val slug = thread.model?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return shortLine(slug, listOfNotNull(thread.modelInstanceId, thread.providerInstanceId), thread.modelOptions, models)
}

/** The provider mark's driver for [thread]; null when neither instance id resolves. */
internal fun threadProviderDriver(thread: ThreadSummary, providers: List<ProviderInstance>): String? {
    val ids = listOfNotNull(thread.modelInstanceId, thread.providerInstanceId)
    return ids.firstNotNullOfOrNull { id -> providers.firstOrNull { it.instanceId == id }?.driver }
        ?: ids.firstOrNull { hasKnownProviderMark(it) }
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
