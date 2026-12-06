/* Pending background work presentation adapted from T3 Code client-runtime state/threadExecution.ts
 * (presentPendingBackgroundWork) and mobile features/threads/ThreadDetailScreen.tsx (background status) (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.PendingBackgroundTask
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.backgroundWorkHoldsCompletion
import com.tajchert.trefoil.core.model.backgroundWorkKind

internal data class BackgroundWorkItemUi(val taskId: String, val kind: String, val label: String, val childThreadId: String?)

/** [waiting] is false when only unawaited commands or monitors run: the thread is done, they just keep going. */
internal data class BackgroundWorkUi(val title: String, val items: List<BackgroundWorkItemUi>, val waiting: Boolean) {
    val accessibilityLabel: String get() = "$title${l10n(": ", "：")}${items.joinToString(l10n(", ", "，")) { it.label }}"
    /** Details opens the Agents sheet, which lists only subagents. */
    val hasSubagents: Boolean get() = items.any { it.kind == "subagent" }
}

private data class BackgroundWorkKind(
    val order: Int,
    val singular: String,
    val plural: String,
    val zhName: String,
    val zhCounter: String,
)

private val BACKGROUND_WORK_KINDS = mapOf(
    "subagent" to BackgroundWorkKind(0, "subagent", "subagents", "子代理", "个"),
    "command" to BackgroundWorkKind(1, "command", "commands", "命令", "条"),
    "monitor" to BackgroundWorkKind(2, "monitor", "monitors", "监视器", "个"),
    "background_task" to BackgroundWorkKind(3, "background task", "background tasks", "后台任务", "个"),
)

private fun kindOf(kind: String) = BACKGROUND_WORK_KINDS.getValue(backgroundWorkKind(kind))

private fun joinWithAnd(parts: List<String>): String =
    if (parts.size <= 1) parts.joinToString("") else "${parts.dropLast(1).joinToString(", ")} and ${parts.last()}"

private fun joinWithZhAnd(parts: List<String>): String =
    if (parts.size <= 1) parts.joinToString("") else "${parts.dropLast(1).joinToString("、")}和${parts.last()}"

/** T3 `presentPendingBackgroundWork`: "Waiting on a subagent", "Waiting · <label>", "Waiting on 3 subagents and 2 commands", or "Running …". */
internal fun presentPendingBackgroundWork(tasks: List<PendingBackgroundTask>): BackgroundWorkUi? {
    if (tasks.isEmpty()) return null
    val waiting = backgroundWorkHoldsCompletion(tasks)
    val items = tasks.map { task ->
        val kind = backgroundWorkKind(task.kind)
        val description = task.description?.trim()
        val label = when {
            description == null -> null
            kind == "subagent" -> formatSubagentDisplayTitle(description).trim()
            kind == "command" || kind == "monitor" -> commandDisplayText(description)
            else -> description
        }
        val names = kindOf(kind)
        BackgroundWorkItemUi(task.taskId, kind, label?.takeIf { it.isNotEmpty() } ?: l10n(names.singular, names.zhName),
            if (kind == "subagent") task.childThreadId else null)
    }.sortedBy { kindOf(it.kind).order }
    val only = items.singleOrNull()
    if (only != null) {
        val names = kindOf(only.kind)
        val fallback = l10n(names.singular, names.zhName)
        val title = if (only.label != fallback) {
            val verb = if (waiting) l10n("Waiting", "等待中") else l10n("Running", "运行中")
            "$verb · ${only.label}"
        } else if (waiting) {
            l10n("Waiting on a ${names.singular}", "等待${names.zhName}中")
        } else {
            l10n("Running a ${names.singular}", "正在运行${names.zhName}")
        }
        return BackgroundWorkUi(title, items, waiting)
    }
    val counts = items.groupingBy { it.kind }.eachCount()
    val enGroups = counts.map { (kind, count) ->
        val names = kindOf(kind)
        "$count ${if (count == 1) names.singular else names.plural}"
    }
    val zhGroups = counts.map { (kind, count) ->
        val names = kindOf(kind)
        "$count ${names.zhCounter}${names.zhName}"
    }
    val enTitle = "${if (waiting) "Waiting on" else "Running"} ${joinWithAnd(enGroups)}"
    val zhTitle = "${if (waiting) "正在等待 " else "正在运行 "}${joinWithZhAnd(zhGroups)}"
    return BackgroundWorkUi(l10n(enTitle, zhTitle), items, waiting)
}

private fun visibleTimelineSubagentIdentifiers(
    entries: List<ConversationEntry>,
    subagents: List<Subagent>,
): Set<String> {
    if (entries.isEmpty()) return emptySet()
    val ids = HashSet<String>()
    for (entry in entries) {
        if (entry is ConversationEntry.Activities && entry.isSubagentGroup) {
            for (activity in entry.activities) {
                ids += activity.id
                activity.subagentId?.let { ids += it }
                activity.subagentChildThreadId?.let { ids += it }
                val matched = subagentForActivity(activity, subagents)
                ids += matched.id
                matched.childThreadId?.let { ids += it }
            }
        }
    }
    return ids
}

/**
 * Shows background work only when the main turn is truly idle (no active run, no streaming reply, no trailing thinking
 * indicator, no pending user request) and suppresses subagent tasks already visible inline in the timeline.
 */
internal fun backgroundWorkStatus(
    tasks: List<PendingBackgroundTask>,
    thinkingLabel: String?,
    hasRequests: Boolean,
    streaming: Boolean = false,
    activeRunId: String? = null,
    visibleEntries: List<ConversationEntry> = emptyList(),
    subagents: List<Subagent> = emptyList(),
): BackgroundWorkUi? {
    if (thinkingLabel != null || hasRequests || streaming || activeRunId != null) return null
    if (tasks.isEmpty()) return null
    val remaining = if (visibleEntries.isEmpty()) tasks else {
        val visibleIds = visibleTimelineSubagentIdentifiers(visibleEntries, subagents)
        if (visibleIds.isEmpty()) tasks else tasks.filterNot { task ->
            backgroundWorkKind(task.kind) == "subagent" &&
                (task.taskId in visibleIds || (task.childThreadId != null && task.childThreadId in visibleIds))
        }
    }
    return presentPendingBackgroundWork(remaining)
}
