/* Group heading actions adapted from T3 Code client-runtime `state/threadListLayout.ts` and `state/threadGroups.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ThreadAction
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.ThreadTarget
import com.tajchert.trefoil.core.session.ThreadWrite
import com.tajchert.trefoil.core.session.canSnoozeThread
import com.tajchert.trefoil.core.session.pinThreadWrites
import com.tajchert.trefoil.core.session.threadGroupMembers
import java.time.Instant

/** The labels of a group heading's Pin, Settle and Snooze items under one shelf; null is not offered. */
internal data class GroupHeadingMenu(val pin: String?, val settle: String?, val snooze: String?)

/** Pinning promotes snoozed and settled threads, so those headings do not offer it; archived threads take no action. */
internal fun groupHeadingMenu(section: String, members: List<ThreadSummary>): GroupHeadingMenu {
    if (section == "Archived") return GroupHeadingMenu(null, null, null)
    return GroupHeadingMenu(
        pin = if (section == "Snoozed" || section == "Settled") null else {
            if (groupUnpins(section, members)) l10n("Unpin group", "取消置顶分组") else l10n("Pin group", "置顶分组")
        },
        settle = if (section == "Settled") l10n("Reopen group", "重新打开分组") else l10n("Settle group", "归结分组"),
        snooze = if (section == "Snoozed") l10n("Wake group", "唤醒分组") else l10n("Snooze group…", "稍后提醒分组…"),
    )
}

/** Under Pinned, or when everything under the heading ("Needs you" pulls pinned rows up) is already pinned. */
private fun groupUnpins(section: String, members: List<ThreadSummary>) = section == "Pinned" || members.all { it.pinnedAt != null }

private fun groupActionWrites(
    environmentId: String,
    threads: List<ThreadSummary>,
    action: ThreadAction,
    value: String? = null,
): List<ThreadWrite> = threads.map { ThreadWrite.Action(ThreadTarget(environmentId, it.id), action, value) }

/** Unpin also reaches pinned members the heading does not show: any of them would bring the group back to Pinned. */
internal fun groupPinWrites(
    environmentId: String,
    section: String,
    groupId: String,
    members: List<ThreadSummary>,
    threads: List<ThreadSummary>,
): List<ThreadWrite> =
    if (groupUnpins(section, members)) groupActionWrites(environmentId, threadGroupMembers(threads, groupId).filter { it.pinnedAt != null }, ThreadAction.Unpin)
    else pinThreadWrites(environmentId, members.filter { it.pinnedAt == null }, threads)

internal fun groupSettleWrites(environmentId: String, section: String, members: List<ThreadSummary>): List<ThreadWrite> =
    groupActionWrites(environmentId, members, if (section == "Settled") ThreadAction.Unsettle else ThreadAction.Settle)

/** Why the group cannot snooze (one blocked thread keeps it together); null when every member can. */
internal fun groupSnoozeBlocked(members: List<ThreadSummary>, now: Instant = Instant.now()): String? {
    val blocked = members.firstOrNull { !canSnoozeThread(it, now) } ?: return null
    return when {
        blocked.pendingChildRequestKind != null || (blocked.pendingRequestKind != null && blocked.pendingRequestKind != "user_input") ->
            l10n(
                "This thread is waiting on you. Respond to the pending request before snoozing it.",
                "该对话正在等待你处理，请先响应待办请求后再稍后提醒。",
            )
        blocked.pendingGuestMessageCount > 0 ->
            l10n(
                "A guest sent this thread a message. Review it before snoozing the thread.",
                "有访客向该对话发送了消息，请先查看后再稍后提醒。",
            )
        else ->
            l10n(
                "This thread is still starting a turn. Try again once it's running.",
                "该对话仍在启动轮次，请等待运行后再试。",
            )
    }
}

/**
 * The members to snooze when the picker is confirmed: of those picked, the ones still in the group and not archived,
 * as list rows, which carry what a child thread is waiting on.
 */
internal fun groupSnoozeMembers(
    threads: List<ThreadSummary>,
    environmentId: String,
    groupId: String,
    ids: Set<String>,
): List<ThreadSummary> =
    threadListRows(threads, environmentId).filter { it.id in ids && it.group?.id == groupId && !it.archived && it.archivedAt == null }
