/* Presentation adapted from T3 Code mobile threadListV2 (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.shell.RegisterShortcut
import com.tajchert.trefoil.ui.shell.ShortcutId
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.adaptive.ThreadListChrome
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.ComposerDraft
import com.tajchert.trefoil.core.session.ComposerDraftKey
import com.tajchert.trefoil.core.session.canSnoozeThread
import com.tajchert.trefoil.core.session.hasContent
import com.tajchert.trefoil.core.session.isIndefiniteSnooze
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.delay
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

internal data class ThreadShelf(val title: String, val threads: List<ThreadSummary>)
internal data class ThreadIndicator(val label: String, val kind: String)

/** Indicator kinds [threadConnectionIndicator] produces. */
internal val ThreadConnectionKinds = setOf("connecting", "reconnecting", "offline")

private val ActiveConnectionStatuses = setOf("preparing", "queued", "starting", "running", "waiting")
private val AwaitingInputStatuses = setOf("waiting_for_input", "awaiting_input")
internal val WorkingRunStatuses = setOf("preparing", "queued", "starting", "running", "waiting", "working", "streaming")
private val ErrorRunStatuses = setOf("failed", "error", "interrupted")
private val LiveSubagentStatuses = setOf("preparing", "starting", "running", "waiting")
private val FailedRunStatuses = setOf("failed", "error")
internal val NeedsYouIndicatorKinds = setOf("attention", "input")
private val ActiveConnections = setOf(ConnectionStatus.Connecting, ConnectionStatus.Reconnecting, ConnectionStatus.Connected)

/**
 * T3 `resolveThreadConnectionStatus`: a thread the agent is still running (or idle on background work holding its
 * completion) shows the environment's connection instead, since its status can no longer be trusted. Null when the
 * connection is live or the thread is not active.
 */
internal fun threadConnectionIndicator(thread: ThreadSummary, connection: ConnectionStatus): ThreadIndicator? {
    val held = thread.completionHeldBackgroundWork && thread.status != "failed"
    val status = (thread.activityRunStatus ?: thread.status).lowercase(Locale.ROOT)
    if (!held && status !in ActiveConnectionStatuses) return null
    return when (connection) {
        ConnectionStatus.Connected -> null
        ConnectionStatus.Connecting -> ThreadIndicator(l10n("Connecting", "连接中"), "connecting")
        ConnectionStatus.Reconnecting -> ThreadIndicator(l10n("Reconnecting", "重连中"), "reconnecting")
        ConnectionStatus.Disconnected, ConnectionStatus.Error -> ThreadIndicator(l10n("Offline", "离线"), "offline")
    }
}

/** [connection] defaults to live, which leaves the indicator on the thread's own status. */
internal fun threadIndicator(thread: ThreadSummary, connection: ConnectionStatus = ConnectionStatus.Connected): ThreadIndicator {
    val own = thread.pendingRequestKind?.lowercase(Locale.ROOT)
    val child = thread.pendingChildRequestKind?.lowercase(Locale.ROOT)
    val status = (if (thread.completionHeldBackgroundWork && thread.status != "failed") "idle" else thread.activityRunStatus ?: thread.status).lowercase(Locale.ROOT)
    val offline = threadConnectionIndicator(thread, connection)
    return when {
        own == "user_input" -> ThreadIndicator(l10n("Needs input", "需要输入"), "input")
        own != null && own != "auth_refresh" -> ThreadIndicator(l10n("Needs approval", "需要批准"), "attention")
        thread.backgroundWorkNeedsUserAction -> ThreadIndicator(l10n("Needs input", "需要输入"), "input")
        child == "user_input" -> ThreadIndicator(l10n("Needs input", "需要输入"), "input")
        child != null && child != "auth_refresh" -> ThreadIndicator(l10n("Needs approval", "需要批准"), "attention")
        own != null || child != null -> ThreadIndicator(l10n("Needs attention", "需要处理"), "attention")
        status.contains("approval") -> ThreadIndicator(l10n("Needs approval", "需要批准"), "attention")
        status in AwaitingInputStatuses -> ThreadIndicator(l10n("Needs input", "需要输入"), "input")
        offline != null -> offline
        thread.blockedOnThreadWait == true -> ThreadIndicator(l10n("Waiting", "等待中"), "waiting")
        status in WorkingRunStatuses -> ThreadIndicator(if (status == "queued") l10n("Queued", "排队中") else l10n("Working", "处理中"), "working")
        status in ErrorRunStatuses -> ThreadIndicator(if (status == "interrupted") l10n("Interrupted", "已中断") else l10n("Failed", "失败"), "error")
        status == "idle" -> ThreadIndicator(l10n("Waiting", "等待中"), "waiting")
        else -> ThreadIndicator(l10n("Ready", "就绪"), "ready")
    }
}
private fun timestamp(value: String?): Long = runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0)
internal fun relativeThreadTimeMillis(timeMillis: Long, now: Long): String {
    if (timeMillis == 0L) return ""
    val minutes = ((now - timeMillis).coerceAtLeast(0) / 60_000)
    return when {
        minutes < 1 -> l10n("now", "刚刚")
        minutes < 60 -> l10n("${minutes}m", "${minutes}分钟前")
        minutes < 1440 -> l10n("${minutes / 60}h", "${minutes / 60}小时前")
        minutes < 10080 -> l10n("${minutes / 1440}d", "${minutes / 1440}天前")
        else -> l10n("${minutes / 10080}w", "${minutes / 10080}周前")
    }
}
internal fun relativeThreadTime(value: String?, now: Long = System.currentTimeMillis()): String =
    relativeThreadTimeMillis(timestamp(value), now)
/**
 * T3 hides child conversations before searching, counting or partitioning its lists, and the copy a moved thread left in
 * [environmentId] once its continuation is listed too (T3 `movedThreadCopyKeys`).
 */
internal fun threadListRows(threads: List<ThreadSummary>, environmentId: String? = null): List<ThreadSummary> {
    val active = threads.filter { !it.archived && it.archivedAt == null && it.deletedAt == null }
    val byId = active.associateBy { it.id }
    val requests = mutableMapOf<String, String>()
    fun flag(id: String, kind: String) { if (requests[id] != "approval") requests[id] = kind }
    active.forEach { child ->
        val parentId = child.parentThreadId ?: return@forEach
        val ownRequest = child.pendingRequestKind?.takeIf { it != "auth_refresh" }?.let {
            if (it == "user_input") "user_input" else "approval"
        }
        if (child.sideChat) {
            val request = ownRequest ?: if (child.backgroundWorkNeedsUserAction) "user_input" else null
            if (request != null) flag(parentId, request)
            return@forEach
        }
        if (child.relationshipToParent != "subagent" || child.isProviderNativeSubagentThread()) return@forEach
        val live = if (child.activityRunStatusPresent) child.activityRunStatus != null
            else child.status in LiveSubagentStatuses
        val liveRequest = if (live) ownRequest else null
        val request = liveRequest ?: if (child.backgroundWorkNeedsUserAction) "user_input" else null
        val rollsUp = when (request) {
            "approval" -> true
            "user_input" -> child.pendingRequestUserOnly || child.backgroundWorkNeedsUserAction
            else -> false
        }
        if (request == null || !rollsUp) return@forEach
        var parent: String? = parentId
        val seen = mutableSetOf(child.id)
        while (parent != null && seen.add(parent)) {
            flag(parent, request)
            val row = byId[parent]
            parent = if (row?.relationshipToParent == "subagent" || row?.sideChat == true) row.parentThreadId else null
        }
    }
    val movedCopies = movedThreadCopyIds(threads, environmentId)
    return threads.filter { it.deletedAt == null && it.relationshipToParent != "subagent" && !it.sideChat && !it.workflowStep && it.id !in movedCopies }.map {
        val request = requests[it.id] ?: it.pendingChildRequestKind
        if (request == it.pendingChildRequestKind) it else it.copy(pendingChildRequestKind = request)
    }
}

private fun parsedTimestamp(value: String?): Long? = runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
private fun newestPendingUserInputAt(
    thread: ThreadSummary,
    parse: (String?) -> Long? = ::parsedTimestamp,
): Long? {
    var newest: Long? = null
    if (thread.pendingRequestKind == "user_input") {
        newest = parse(thread.pendingRequestCreatedAt) ?: return null
    }
    if (thread.backgroundWorkNeedsUserAction && thread.backgroundWorkUserActionAt != null) {
        val marked = parse(thread.backgroundWorkUserActionAt) ?: return null
        if (newest == null || marked > newest) newest = marked
    }
    return newest
}

private fun threadIsSnoozed(
    thread: ThreadSummary,
    now: Long,
    parse: (String?) -> Long? = ::parsedTimestamp,
): Boolean {
    if ((parse(thread.snoozedUntil) ?: return false) <= now) return false
    val request = thread.pendingRequestKind
    if (request != null && request != "user_input") return false
    if (request == "user_input" || thread.backgroundWorkNeedsUserAction) {
        val question = newestPendingUserInputAt(thread, parse)
        val snoozed = parse(thread.snoozedAt)
        if (question == null || snoozed == null || question > snoozed) return false
    }
    if (thread.pendingChildRequestKind != null || thread.pendingGuestMessageCount > 0) return false
    val runtimeStatus = if (thread.completionHeldBackgroundWork && thread.status != "failed") "idle" else thread.activityRunStatus ?: thread.status
    if (runtimeStatus in FailedRunStatuses) {
        val failed = if (thread.latestRunId != null && thread.status == "failed") parse(thread.latestRunCompletedAt) else parse(thread.updatedAt)
        val snoozed = parse(thread.snoozedAt)
        if (snoozed == null || failed != null && failed > snoozed) return false
    }
    return true
}

internal fun threadIsWorking(thread: ThreadSummary): Boolean {
    if (thread.pendingRequestKind != null && thread.pendingRequestKind != "auth_refresh" || thread.backgroundWorkNeedsUserAction || thread.pendingChildRequestKind != null) return false
    val status = if (thread.completionHeldBackgroundWork && thread.status != "failed") "idle" else thread.activityRunStatus ?: thread.status
    val active = status in WorkingRunStatuses
    val idle = status == "idle" && (thread.latestRunId != null || thread.activeProviderThreadId != null || thread.completionHeldBackgroundWork)
    if (!active && !idle) return false
    val terminalRun = thread.latestRunId != null && thread.status !in ActiveConnectionStatuses && thread.activeRunId != thread.latestRunId
    return !(thread.interactionMode == "plan" && thread.hasActionableProposedPlan && terminalRun)
}

private fun threadHasFailure(thread: ThreadSummary): Boolean {
    val status = (if (thread.completionHeldBackgroundWork && thread.status != "failed") "idle" else thread.activityRunStatus ?: thread.status)
        .lowercase(Locale.ROOT)
    return status in FailedRunStatuses
}

private fun threadNeedsGroupAttention(thread: ThreadSummary): Boolean =
    threadNeedsYou(thread) ||
        thread.pendingGuestMessageCount > 0 ||
        threadHasFailure(thread) ||
        (thread.interactionMode == "plan" && thread.hasActionableProposedPlan)

/**
 * Keeps each inbox group in one shelf (T3 `placeInboxGroups`): a pinned member keeps the group in
 * Pinned; otherwise a working member puts it in Working until any member needs attention. Snoozed,
 * settled and archived decisions stay per thread.
 */
private fun placeInboxGroups(groups: MutableMap<String, MutableList<ThreadSummary>>) {
    val pinned = groups["Pinned"] ?: mutableListOf()
    val active = groups["Threads"] ?: mutableListOf()
    val working = groups["Working"] ?: mutableListOf()
    val pinnedGroups = pinned.mapNotNullTo(HashSet()) { it.group?.id }
    val workingGroups = working.mapNotNullTo(HashSet()) { it.group?.id?.takeIf { id -> id !in pinnedGroups } }
    if (pinnedGroups.isEmpty() && workingGroups.isEmpty()) return
    for (thread in active + working) {
        val groupId = thread.group?.id ?: continue
        if (threadNeedsGroupAttention(thread)) workingGroups.remove(groupId)
    }
    val buckets = listOf(pinned, active, working)
    val snapshot = buckets.map { it.toList().also { _ -> it.clear() } }
    snapshot.forEachIndexed { index, rows ->
        for (thread in rows) {
            val id = thread.group?.id
            val target = when {
                id == null -> buckets[index]
                id in pinnedGroups -> pinned
                id in workingGroups -> working
                else -> active
            }
            target.add(thread)
        }
    }
    if (pinned.isNotEmpty()) groups["Pinned"] = pinned else groups.remove("Pinned")
    if (active.isNotEmpty()) groups["Threads"] = active else groups.remove("Threads")
    if (working.isNotEmpty()) groups["Working"] = working else groups.remove("Working")
}

internal fun threadShelves(threads: List<ThreadSummary>, now: Long = System.currentTimeMillis()): List<ThreadShelf> {
    val parsedCache = HashMap<String, Long?>()
    fun parseCached(value: String?): Long? {
        if (value == null) return null
        return parsedCache.getOrPut(value) { parsedTimestamp(value) }
    }
    fun tsCached(value: String?): Long = parseCached(value) ?: 0L

    val groups = threadListRows(threads).groupBy {
        when {
            it.archived || it.archivedAt != null -> "Archived"
            threadIsSnoozed(it, now, ::parseCached) -> "Snoozed"
            it.settledOverride == "settled" -> "Settled"
            it.pinnedAt != null -> "Pinned"
            threadIsWorking(it) -> "Working"
            else -> "Threads"
        }
    }.mapValuesTo(LinkedHashMap()) { it.value.toMutableList() }
    placeInboxGroups(groups)
    return listOf("Pinned", "Threads", "Working", "Snoozed", "Settled", "Archived").mapNotNull { title ->
        val rows = groups[title] ?: return@mapNotNull null
        val sorted = if (title == "Pinned") {
            rows.map { it to tsCached(it.createdAt) }
                .sortedWith(
                    compareBy<Pair<ThreadSummary, Long>> { it.first.pinOrderKey == null }
                        .thenBy { it.first.pinOrderKey.orEmpty() }
                        .thenByDescending { it.second }
                        .thenBy { it.first.id },
                )
                .map { it.first }
        } else {
            rows.map { row ->
                val sortKey = when (title) {
                    "Working" -> maxOf(
                        tsCached(if (row.latestUserAuthoredMessageAtPresent || row.latestUserAuthoredMessageAt != null) row.latestUserAuthoredMessageAt else row.latestRunRequestedAt),
                        tsCached(row.createdAt),
                    )
                    "Settled" -> parseCached(row.settledAt)
                        ?: listOfNotNull(
                            parseCached(row.latestUserMessageAt),
                            parseCached(row.latestRunRequestedAt),
                            parseCached(row.latestRunStartedAt),
                            parseCached(row.latestRunCompletedAt),
                        ).maxOrNull()
                        ?: tsCached(row.updatedAt)
                    "Snoozed" -> -tsCached(row.snoozedUntil)
                    "Threads" -> maxOf(
                        tsCached(row.createdAt),
                        tsCached(row.unsettledAt),
                        tsCached(row.latestRunRequestedAt),
                        tsCached(row.latestRunCompletedAt),
                    )
                    else -> tsCached(row.updatedAt)
                }
                row to sortKey
            }.sortedWith(
                compareByDescending<Pair<ThreadSummary, Long>> { it.second }
                    .thenBy { it.first.id },
            ).map { it.first }
        }
        ThreadShelf(title, adjacentGroupMembers(sorted))
    }
}


/** Chip filters on the thread list. */
internal enum class ThreadFilter { All, NeedsYou, Working }

/** A presentation group of the list. [folded] groups render as a single expandable row (Settled, Archived). */
internal data class ThreadSection(val title: String, val threads: List<ThreadSummary>, val folded: Boolean = false)

internal fun threadNeedsYou(thread: ThreadSummary): Boolean = threadIndicator(thread).kind in NeedsYouIndicatorKinds

/**
 * Maps T3's shelves onto the design's grouping without changing membership rules: open threads that need a
 * reply are pulled up into "Needs you"; the inbox shelf ("Threads") is presented as "Recent"; Settled and
 * Archived fold into expandable rows. Settled and snoozed threads are never pulled up.
 */
internal fun threadSections(shelves: List<ThreadShelf>, filter: ThreadFilter = ThreadFilter.All): List<ThreadSection> {
    val shelf = shelves.associate { it.title to it.threads }
    val pinned = shelf["Pinned"].orEmpty()
    val working = shelf["Working"].orEmpty()
    val inbox = shelf["Threads"].orEmpty()
    val needs = adjacentGroupMembers((pinned + inbox + working).filter(::threadNeedsYou))
    val needIds = needs.mapTo(HashSet()) { it.id }
    val needsGroupIds = needs.mapNotNullTo(HashSet()) { it.group?.id }
    val allNeeds = if (needsGroupIds.isEmpty()) needs else adjacentGroupMembers((pinned + inbox + working).filter { it.id in needIds || it.group?.id in needsGroupIds })
    val allNeedIds = allNeeds.mapTo(HashSet()) { it.id }
    fun open(rows: List<ThreadSummary>, excludedIds: Set<String>) = adjacentGroupMembers(rows.filter { it.id !in excludedIds })
    val sections = when (filter) {
        ThreadFilter.NeedsYou -> listOf(ThreadSection("Needs you", needs))
        ThreadFilter.Working -> listOf(ThreadSection("Working", adjacentGroupMembers((open(pinned, needIds) + open(working, needIds)).filter(::threadIsWorking))))
        ThreadFilter.All -> listOf(
            ThreadSection("Needs you", allNeeds), ThreadSection("Pinned", open(pinned, allNeedIds)), ThreadSection("Working", open(working, allNeedIds)),
            ThreadSection("Recent", open(inbox, allNeedIds)), ThreadSection("Snoozed", shelf["Snoozed"].orEmpty()),
            ThreadSection("Settled", shelf["Settled"].orEmpty(), folded = true), ThreadSection("Archived", shelf["Archived"].orEmpty(), folded = true))
    }
    return sections.filter { it.threads.isNotEmpty() }
}

/**
 * Fits [sections] to a slim shell ([older] non-null): the Settled shelf lists only rows at or above [projectId]'s scope
 * frontier ([OlderSettledThreads.listsSettled]), and stays present while "Load older threads" applies, so the row has a
 * place. A search lists every held match (it reads only rows this client holds; unpaged threads need "Load older
 * threads", which stays offered). Without [older] (servers without `shellOlderSettled`) [sections] are unchanged.
 */
internal fun olderSettledSections(sections: List<ThreadSection>, older: OlderSettledThreads?, projectId: String?, threads: List<ThreadSummary>, filter: ThreadFilter, query: String): List<ThreadSection> {
    if (older == null || filter != ThreadFilter.All) return sections
    val fitted = sections.map { section ->
        if (section.title == "Settled" && query.isBlank()) section.copy(threads = section.threads.filter { older.listsSettled(it, projectId) }) else section
    }
    val more = older.canLoadMore(projectId, threads)
    val withSettled = if (more && fitted.none { it.title == "Settled" }) {
        val at = fitted.indexOfFirst { it.title == "Archived" }.takeIf { it >= 0 } ?: fitted.size
        fitted.toMutableList().apply { add(at, ThreadSection("Settled", emptyList(), folded = true)) }
    } else fitted
    return withSettled.filter { it.threads.isNotEmpty() || (it.title == "Settled" && more) }
}

internal fun threadFilterCounts(shelves: List<ThreadShelf>): Map<ThreadFilter, Int> {
    var allCount = 0
    var pinned: List<ThreadSummary> = emptyList()
    var working: List<ThreadSummary> = emptyList()
    var inbox: List<ThreadSummary> = emptyList()
    for (shelf in shelves) {
        if (shelf.title != "Archived") allCount += shelf.threads.size
        when (shelf.title) {
            "Pinned" -> pinned = shelf.threads
            "Working" -> working = shelf.threads
            "Threads" -> inbox = shelf.threads
        }
    }
    val needIds = HashSet<String>()
    var needsCount = 0
    fun scanNeeds(rows: List<ThreadSummary>) {
        for (thread in rows) {
            if (threadNeedsYou(thread)) {
                needsCount++
                needIds.add(thread.id)
            }
        }
    }
    scanNeeds(pinned)
    scanNeeds(inbox)
    scanNeeds(working)
    var workingCount = 0
    fun scanWorking(rows: List<ThreadSummary>) {
        for (thread in rows) {
            if (thread.id !in needIds && threadIsWorking(thread)) {
                workingCount++
            }
        }
    }
    scanWorking(pinned)
    scanWorking(working)
    return mapOf(
        ThreadFilter.All to allCount,
        ThreadFilter.NeedsYou to needsCount,
        ThreadFilter.Working to workingCount,
    )
}

private val defaultExpanded = listOf("Drafts", "Needs you", "Pinned", "Working", "Recent")

/**
 * Unsent new-thread prompts to list for [environmentId], newest first: only drafts with text whose project is in [projects]
 * (a draft of a missing project stays stored but hidden), narrowed by the project filter and the search query.
 */
internal fun threadDraftRows(drafts: Map<ComposerDraftKey, ComposerDraft>, environmentId: String?, projects: Map<String, Project>, projectId: String?, query: String = ""): List<Pair<ComposerDraft, Project>> {
    val trimmedQuery = query.trim()
    return drafts.values.mapNotNull { draft ->
        val key = draft.key as? ComposerDraftKey.NewThread ?: return@mapNotNull null
        if (key.environmentId != environmentId || !draft.hasContent() || (projectId != null && key.projectId != projectId)) return@mapNotNull null
        val project = projects[key.projectId] ?: return@mapNotNull null
        if (trimmedQuery.isNotEmpty() && !draft.text.contains(trimmedQuery, ignoreCase = true) && !project.title.contains(trimmedQuery, ignoreCase = true)) return@mapNotNull null
        draft to project
    }.sortedByDescending { it.first.updatedAtMillis }
}

/**
 * The machine has no shell snapshot yet ([ClientState.shellLoaded]) while a connection is being made or is live: the
 * list shows placeholder rows, never "no threads", until the first snapshot arrives.
 */
internal fun threadListLoading(state: ClientState): Boolean = !state.hasShellRows() &&
    state.connection in ActiveConnections

/**
 * Rows on screen are not live yet: kept from an earlier connection or restored from the on-device cache while the
 * connection is made, or resuming before its `synchronized` marker. The list shows them under the progress bar.
 */
internal fun threadListUpdating(state: ClientState): Boolean = state.shellLoaded && !state.shellLive && state.threads.isNotEmpty() &&
    state.connection in ActiveConnections

/** "No threads" is a fact only about a loaded shell; while it is loading or never loaded the list stays blank. */
internal fun threadListShowsEmpty(state: ClientState): Boolean = state.hasShellRows() && !state.busy

/**
 * True whenever the thread list is actively connecting, reconnecting, refreshing, or waiting for the
 * machine's live shell snapshot (including when an empty or stale on-device cache is on screen).
 */
internal fun threadListSyncing(state: ClientState, isRefreshing: Boolean = false): Boolean =
    isRefreshing ||
        state.busy ||
        threadListLoading(state) ||
        threadListUpdating(state) ||
        state.connection == ConnectionStatus.Connecting ||
        state.connection == ConnectionStatus.Reconnecting ||
        (state.connection == ConnectionStatus.Connected && state.shellLoaded && !state.shellLive)

internal fun threadListSyncLabel(state: ClientState, isRefreshing: Boolean = false): String = when {
    state.connection == ConnectionStatus.Connecting -> l10n("Connecting & syncing…", "正在连接并同步…")
    state.connection == ConnectionStatus.Reconnecting -> l10n("Reconnecting & syncing…", "正在重连并同步…")
    state.threads.isNotEmpty() && state.shellLoaded && !state.shellLive -> l10n("Syncing latest status…", "正在同步最新状态…")
    isRefreshing -> l10n("Syncing…", "正在同步…")
    else -> l10n("Syncing threads…", "正在同步会话…")
}

/** Rows on screen came from a snapshot, also when a client does not report [ClientState.shellLoaded]. */
private fun ClientState.hasShellRows() = shellLoaded || threads.isNotEmpty()

/** Pure state for multi-selecting visible main threads in [ThreadList]. */
internal data class BulkSelectionState(
    val active: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
)

internal fun BulkSelectionState.enter(): BulkSelectionState = copy(active = true)

internal fun BulkSelectionState.exit(): BulkSelectionState = BulkSelectionState(active = false, selectedIds = emptySet())

internal fun BulkSelectionState.toggle(threadId: String, selectableIds: Set<String>): BulkSelectionState {
    if (!active || threadId !in selectableIds) return this
    val next = if (threadId in selectedIds) selectedIds - threadId else selectedIds + threadId
    return copy(selectedIds = next)
}

internal fun BulkSelectionState.toggleSelectAll(selectableIds: Collection<String>): BulkSelectionState {
    if (!active) return this
    val eligible = selectableIds.toSet()
    val allSelected = eligible.isNotEmpty() && eligible.all { it in selectedIds }
    return copy(selectedIds = if (allSelected) emptySet() else eligible)
}

internal fun BulkSelectionState.reconcile(
    selectableIds: Set<String>,
    canBulkSelect: Boolean,
): BulkSelectionState {
    if (!active) return if (selectedIds.isEmpty()) this else exit()
    if (!canBulkSelect) return exit()
    val retained = selectedIds.filterTo(LinkedHashSet()) { it in selectableIds }
    return if (retained == selectedIds) this else copy(selectedIds = retained)
}

/**
 * Visible main threads eligible for bulk selection: excludes subagents, side chats, deleted, and archived threads.
 */
internal fun bulkSelectableThreadIds(threads: List<ThreadSummary>): List<String> =
    threads.asSequence()
        .filter {
            it.deletedAt == null &&
                !it.archived &&
                it.archivedAt == null &&
                it.relationshipToParent != "subagent" &&
                !it.sideChat &&
                !it.workflowStep
        }
        .map { it.id }
        .distinct()
        .toList()

/** Pin all if any selected thread is unpinned; unpin all only when every selected thread is already pinned. */
internal fun bulkPinAction(selected: List<ThreadSummary>): ThreadAction =
    if (selected.isNotEmpty() && selected.all { it.pinnedAt != null }) ThreadAction.Unpin else ThreadAction.Pin

/**
 * Threads list: header (machine pill or machine title on the rail layout), inline search, filter chips,
 * grouped rows and the New action. [selectedId] highlights a row only where the detail pane is visible.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThreadList(
    state: ClientState, select: (String) -> Unit, create: () -> Unit,
    onAction: (ThreadTarget, ThreadAction, String?) -> Unit = { _, _, _ -> },
    selectedId: String? = null,
    shell: ShellActions? = null,
    banner: @Composable () -> Unit = {},
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    composerDrafts: ComposerDraftUi = ComposerDraftUi(),
    onOpenDraft: (String) -> Unit = {},
    onDiscardDraft: (ComposerDraft) -> Unit = {},
    chrome: ThreadListChrome = ThreadListChrome(),
    onLoadOlder: (String?) -> Unit = {},
) {
    var query by rememberSaveable(state.environment?.id) { mutableStateOf("") }
    var searching by rememberSaveable(state.environment?.id) { mutableStateOf(false) }
    // Ctrl+K / Ctrl+F: the Search button's state change, then the query field takes focus (an open field is just focused, not closed).
    val searchFocus = remember { FocusRequester() }
    RegisterShortcut(ShortcutId.SearchThreads) {
        if (searching || query.isNotEmpty()) runCatching { searchFocus.requestFocus() } else searching = true
    }
    var projectId by rememberSaveable(state.environment?.id) { mutableStateOf<String?>(null) }
    var filter by rememberSaveable(state.environment?.id) { mutableStateOf(ThreadFilter.All) }
    val projects = remember(state.projects) { state.projects.associateBy { it.id } }
    LaunchedEffect(projects, projectId) { if (projectId != null && projectId !in projects) projectId = null }
    val listed = remember(state.threads, state.environment?.id) { threadListRows(state.threads, state.environment?.id) }
    val inProject = remember(listed, projectId) { listed.filter { projectId == null || it.projectId == projectId } }
    val trimmedQuery = query.trim()
    val filtered = remember(trimmedQuery, inProject, projects) {
        if (trimmedQuery.isEmpty()) inProject
        else inProject.filter { thread ->
            thread.title.contains(trimmedQuery, ignoreCase = true) ||
                thread.latestMessage.contains(trimmedQuery, ignoreCase = true) ||
                projects[thread.projectId]?.title?.contains(trimmedQuery, ignoreCase = true) == true ||
                thread.branch?.contains(trimmedQuery, ignoreCase = true) == true
        }
    }
    var expanded by rememberSaveable(state.environment?.id) { mutableStateOf(defaultExpanded) }
    val fixedClock = LocalFixedClock.current
    val sharedMinuteClock = remember(fixedClock) { mutableLongStateOf(fixedClock ?: System.currentTimeMillis()) }
    PlatformForegroundEffect(fixedClock) {
        if (fixedClock != null) {
            sharedMinuteClock.longValue = fixedClock
            return@PlatformForegroundEffect
        }
        while (coroutineContext.isActive) {
            val current = System.currentTimeMillis()
            sharedMinuteClock.longValue = current
            delay((60_000L - Math.floorMod(current, 60_000L)).coerceAtLeast(1L))
        }
    }
    var snoozeTick by remember { mutableIntStateOf(0) }
    val snoozeDeadlines = remember(filtered) {
        filtered.mapNotNull { thread ->
            thread.snoozedUntil?.takeUnless(::isIndefiniteSnooze)?.let(::validThreadInstant)
        }.sorted()
    }
    var lastSnoozeCheckedAt by remember(filtered, fixedClock) {
        mutableLongStateOf(fixedClock ?: System.currentTimeMillis())
    }
    PlatformForegroundEffect(snoozeDeadlines, fixedClock) {
        if (fixedClock != null || snoozeDeadlines.isEmpty()) return@PlatformForegroundEffect
        while (coroutineContext.isActive) {
            val current = System.currentTimeMillis()
            if (snoozeDeadlines.any { it in (lastSnoozeCheckedAt + 1)..current }) {
                lastSnoozeCheckedAt = current
                snoozeTick++
            }
            val nextDeadline = snoozeDeadlines.firstOrNull { it > current } ?: break
            delay((nextDeadline - current).coerceAtLeast(1L))
            val wokeAt = System.currentTimeMillis()
            lastSnoozeCheckedAt = wokeAt
            snoozeTick++
        }
    }
    val shelves = remember(filtered, fixedClock, snoozeTick) {
        threadShelves(filtered, fixedClock ?: System.currentTimeMillis())
    }
    val older = state.olderSettled
    val rawSections = remember(shelves, filter) { threadSections(shelves, filter) }
    val sections = remember(rawSections, older, projectId, state.threads, filter, trimmedQuery) {
        olderSettledSections(rawSections, older, projectId, state.threads, filter, trimmedQuery)
    }
    val olderUnloaded = remember(older, projectId, state.threads) { older?.unloaded(projectId, state.threads) ?: 0 }
    // Held rows below the frontier are not listed yet but belong to the shelf's count (a search lists them).
    val olderHidden = remember(older, projectId, state.threads, trimmedQuery) { if (trimmedQuery.isEmpty()) older?.hidden(projectId, state.threads) ?: 0 else 0 }
    // Drafts belong to "All": the Needs you and Working chips are about threads.
    // Keyed on the new-thread drafts only (equal maps): typing a reply does not rebuild the shelf.
    val newThreadDrafts = remember(composerDrafts.drafts) { composerDrafts.drafts.filterKeys { it is ComposerDraftKey.NewThread } }
    val draftRows = remember(newThreadDrafts, state.environment?.id, projects, projectId, trimmedQuery, filter) {
        if (filter == ThreadFilter.All) threadDraftRows(newThreadDrafts, state.environment?.id, projects, projectId, trimmedQuery) else emptyList()
    }
    // "All" also counts older settled threads still on the server (slim shells); the shelves hold only loaded rows.
    val counts = remember(shelves, olderUnloaded, trimmedQuery) {
        threadFilterCounts(shelves).let { if (olderUnloaded > 0 && trimmedQuery.isEmpty()) it + (ThreadFilter.All to it.getValue(ThreadFilter.All) + olderUnloaded) else it }
    }
    val forceExpanded = trimmedQuery.isNotEmpty() || filter != ThreadFilter.All
    val visibleThreads = remember(sections, expanded, forceExpanded) {
        sections.flatMap { section ->
            val open = forceExpanded || section.title in expanded
            if (open) section.threads else emptyList()
        }
    }
    val visibleSelectableIds = remember(visibleThreads) { bulkSelectableThreadIds(visibleThreads) }
    val selectableIdSet = remember(visibleSelectableIds) { visibleSelectableIds.toSet() }
    val canBulkSelect = state.connection == ConnectionStatus.Connected &&
        state.canWriteThreads &&
        state.environment != null &&
        visibleSelectableIds.isNotEmpty()
    var bulkSelection by remember(state.environment?.id) { mutableStateOf(BulkSelectionState()) }
    LaunchedEffect(selectableIdSet, canBulkSelect) {
        val reconciled = bulkSelection.reconcile(selectableIdSet, canBulkSelect)
        if (reconciled != bulkSelection) bulkSelection = reconciled
    }
    val selectedThreads = remember(visibleThreads, bulkSelection.selectedIds) {
        if (bulkSelection.selectedIds.isEmpty()) emptyList()
        else visibleThreads.filter { it.id in bulkSelection.selectedIds }
    }
    val allSelected = visibleSelectableIds.isNotEmpty() && visibleSelectableIds.all { it in bulkSelection.selectedIds }
    fun executeBulkAction(targets: List<ThreadSummary>, action: ThreadAction, value: String? = null) {
        val envId = state.environment?.id ?: return
        if (targets.isEmpty()) return
        targets.forEach { thread -> onAction(ThreadTarget(envId, thread.id), action, value) }
        bulkSelection = bulkSelection.exit()
    }
    // Creating a thread depends on the shell; users can choose any working directory even before any project exists.
    val canCreate = state.canLaunchThreads && state.models.isNotEmpty()
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val compactHeight = LocalCompactHeight.current
    val readUi = LocalThreadReadUi.current
    val envId = state.environment?.id
    val recentSection = remember(sections) { sections.firstOrNull { it.title == "Recent" } }
    val recentUnreadIds = remember(recentSection, envId, readUi.readWatermarks, fixedClock) {
        val now = fixedClock ?: System.currentTimeMillis()
        recentSection?.threads
            ?.filter { isThreadUnreadInRecent(envId, it, readUi.readWatermarks, now) }
            ?.mapTo(HashSet()) { it.id }
            ?: emptySet()
    }
    val recentUnreadCount = recentUnreadIds.size
    val sectionOutlines = remember(sections, expanded, forceExpanded) {
        buildMap(sections.size) {
            for (section in sections) {
                if (forceExpanded || section.title in expanded) {
                    put(section.title, threadGroupRows(section.threads))
                }
            }
        }
    }
    var editingGroup by remember(state.environment?.id) { mutableStateOf<ThreadGroupRow?>(null) }
    val onUpdateGroup = shell?.onUpdateThreadGroup
    val hasActiveSpinner = remember(visibleThreads, state.connection) {
        visibleThreads.any { thread ->
            val mark = threadRowMark(thread, state.connection)
            mark == RowMark.Working || mark == RowMark.Waiting
        }
    }
    val sharedSpinnerAngle = rememberSharedWorkingSpinnerAngle(hasActiveSpinner)
    val rowEnv = remember(
        state.environment?.id,
        state.connection,
        state.canWriteThreads,
        state.busy,
        state.threadActionsConfigured,
        state.providers,
        state.serverSettings.sidebarThreadGroupTint,
        state.hostPressure,
    ) {
        state.toThreadRowEnv()
    }
    val latestState = rememberUpdatedState(state)
    val readMenuState = remember { { latestState.value } }
    val latestBulkSelection = rememberUpdatedState(bulkSelection)
    val latestSelectableIdSet = rememberUpdatedState(selectableIdSet)
    val latestSelect = rememberUpdatedState(select)
    val latestReadUi = rememberUpdatedState(readUi)
    val latestEnvId = rememberUpdatedState(envId)
    val latestOnAction = rememberUpdatedState(onAction)
    val latestOnUpdateGroup = rememberUpdatedState(onUpdateGroup)
    val onRowClick = remember {
        { thread: ThreadSummary ->
            val currentBulk = latestBulkSelection.value
            if (currentBulk.active) {
                bulkSelection = currentBulk.toggle(thread.id, latestSelectableIdSet.value)
            } else {
                val currentEnvId = latestEnvId.value
                if (currentEnvId != null) {
                    latestReadUi.value.onMarkRead(currentEnvId, thread.id, threadReadMarkTimestamp(thread))
                }
                latestSelect.value(thread.id)
            }
        }
    }
    val onRowMarkRead = remember {
        { thread: ThreadSummary ->
            val currentEnvId = latestEnvId.value
            if (currentEnvId != null) {
                latestReadUi.value.onMarkRead(currentEnvId, thread.id, threadReadMarkTimestamp(thread))
            }
        }
    }
    val onRowAction = remember {
        { target: ThreadTarget, action: ThreadAction, value: String? ->
            latestOnAction.value(target, action, value)
        }
    }
    val onRowEditGroup = remember {
        { group: ThreadGroupRow ->
            if (latestOnUpdateGroup.value != null) {
                editingGroup = group
            }
        }
    }
    val itemFadeInSpec = remember(animationsOff) {
        if (animationsOff) null else tween<Float>(durationMillis = 180, easing = FastOutSlowInEasing)
    }
    val itemFadeOutSpec = remember(animationsOff) {
        if (animationsOff) null else tween<Float>(durationMillis = 140, easing = FastOutSlowInEasing)
    }
    val itemPlacementSpec = remember(animationsOff) {
        if (animationsOff) null else spring<IntOffset>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
            visibilityThreshold = IntOffset.VisibilityThreshold,
        )
    }
    // Preserve last non-empty bulk bar presentation during exit animation so action buttons do not flicker.
    var lastBulkPinAction by remember { mutableStateOf(ThreadAction.Pin) }
    var lastBulkCanSnooze by remember { mutableStateOf(false) }
    val currentPinAction = remember(selectedThreads) { bulkPinAction(selectedThreads) }
    val snoozeableThreads = remember(selectedThreads) { selectedThreads.filter(::canSnoozeThread) }
    if (selectedThreads.isNotEmpty()) {
        lastBulkPinAction = currentPinAction
        lastBulkCanSnooze = snoozeableThreads.isNotEmpty()
    }
    // A rail beside the list already has the New action, so the list shows neither a FAB nor a button.
    val railBeside = chrome.railPresent
    val isTabletChrome = chrome != ThreadListChrome()
    CompositionLocalProvider(LocalSharedWorkingSpinnerAngle provides sharedSpinnerAngle) {
    Column(Modifier.fillMaxSize().background(c.bg)) {
        AnimatedContent(
            targetState = bulkSelection.active,
            transitionSpec = {
                if (animationsOff) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn(tween(160, easing = FastOutSlowInEasing)) togetherWith
                        fadeOut(tween(120, easing = FastOutSlowInEasing))
                }
            },
            label = "threadListHeader",
        ) { selectionActive ->
            if (selectionActive) {
                ThreadBulkSelectionHeader(
                    selectedCount = selectedThreads.size,
                    allSelected = allSelected,
                    onClose = { bulkSelection = bulkSelection.exit() },
                    onToggleSelectAll = { bulkSelection = bulkSelection.toggleSelectAll(visibleSelectableIds) },
                    compactHeight = compactHeight,
                )
            } else {
                ThreadListHeader(
                    state,
                    shell,
                    onSearch = { if (searching || query.isNotEmpty()) { searching = false; query = "" } else searching = true },
                    chrome = chrome,
                    compactHeight = compactHeight,
                    onStartSelection = if (canBulkSelect) ({ bulkSelection = bulkSelection.enter() }) else null,
                )
            }
        }
        banner()
        AnimatedVisibility(
            visible = searching || query.isNotEmpty(),
            enter = if (animationsOff) EnterTransition.None
            else expandVertically(
                animationSpec = tween(200, easing = FastOutSlowInEasing),
                expandFrom = Alignment.Top,
            ) + fadeIn(tween(160)),
            exit = if (animationsOff) ExitTransition.None
            else shrinkVertically(
                animationSpec = tween(160, easing = FastOutSlowInEasing),
                shrinkTowards = Alignment.Top,
            ) + fadeOut(tween(120)),
        ) {
            Box(Modifier.focusRequester(searchFocus).focusGroup()) {
                ThreadSearchField(query, { query = it }) { query = ""; searching = false }
            }
        }
        ThreadFilterChips(filter, counts, state.projects, projects[projectId], { filter = it }, { projectId = it },
            tabletChrome = isTabletChrome)
        val loading = threadListLoading(state)
        val syncing = threadListSyncing(state, isRefreshing)
        val syncLabel = threadListSyncLabel(state, isRefreshing)
        ThreadListSyncBanner(visible = syncing, label = syncLabel)
        PullToRefreshBox(isRefreshing, onRefresh, Modifier.weight(1f).fillMaxWidth()) {
            val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val showBulkBar = bulkSelection.active && selectedThreads.isNotEmpty()
            val targetListBottomPadding = when {
                showBulkBar -> bottomInset + 88.dp
                bulkSelection.active -> bottomInset + 16.dp
                else -> bottomInset + if (railBeside) 24.dp else 96.dp
            }
            val listBottomPadding = if (animationsOff) {
                targetListBottomPadding
            } else {
                animateDpAsState(
                    targetValue = targetListBottomPadding,
                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                    label = "listBottomPadding",
                ).value
            }
            val canEditGroups = onUpdateGroup != null
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = listBottomPadding)) {
                if (sections.isEmpty() && draftRows.isEmpty()) {
                    if (loading || (syncing && state.threads.isEmpty())) {
                        item(key = "loading", contentType = "loading") { ThreadListLoading() }
                    } else if (state.environment != null && state.connection != ConnectionStatus.Connected && state.threads.isEmpty()) {
                        item(key = "offline-empty", contentType = "offline-empty") {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 56.dp).testTag("thread-list-offline-empty"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(TfIcons.WifiOff, null, Modifier.size(32.dp), tint = c.muted)
                                Text(tr("Not connected", "尚未连接"), style = TrefoilType.rowTitle, color = c.text)
                                Text(tr("Reconnect to sync your threads.", "重新连接后将自动同步会话列表。"), style = TrefoilType.preview, color = c.muted)
                            }
                        }
                    } else if (threadListShowsEmpty(state)) {
                        item(key = "empty", contentType = "empty") {
                            ThreadListEmpty(searching = trimmedQuery.isNotEmpty() || filter != ThreadFilter.All || projectId != null)
                        }
                    }
                }
                if (draftRows.isNotEmpty()) {
                    val draftsOpen = forceExpanded || "Drafts" in expanded
                    item(key = "shelf:Drafts", contentType = "shelf") {
                        ShelfLabel(
                            title = "Drafts",
                            count = draftRows.size,
                            open = draftsOpen,
                            dot = null,
                            enabled = !forceExpanded,
                            modifier = Modifier.animateItem(
                                fadeInSpec = itemFadeInSpec,
                                placementSpec = itemPlacementSpec,
                                fadeOutSpec = itemFadeOutSpec,
                            ),
                        ) {
                            if (!forceExpanded) expanded = if ("Drafts" in expanded) expanded - "Drafts" else expanded + "Drafts"
                        }
                    }
                    if (draftsOpen) items(draftRows, key = { (draft, _) -> "draft:${(draft.key as ComposerDraftKey.NewThread).projectId}" }, contentType = { "draft" }) { (draft, project) ->
                        DraftRowItem(
                            draft = draft,
                            project = project,
                            minuteClock = sharedMinuteClock,
                            onOpen = { onOpenDraft(project.id) },
                            tabletChrome = isTabletChrome,
                            modifier = Modifier.animateItem(
                                fadeInSpec = itemFadeInSpec,
                                placementSpec = itemPlacementSpec,
                                fadeOutSpec = itemFadeOutSpec,
                            ),
                        ) { onDiscardDraft(draft) }
                    }
                }
                sections.forEach { section ->
                    val open = forceExpanded || section.title in expanded
                    val toggle = {
                        if (!forceExpanded) {
                            expanded = if (section.title in expanded) expanded - section.title else expanded + section.title
                        }
                    }
                    val isRecentSection = section.title == "Recent"
                    val sectionUnreadCount = if (isRecentSection) recentUnreadCount else 0
                    item(key = "shelf:${section.title}", contentType = "shelf") {
                        val shelfModifier = Modifier.animateItem(
                            fadeInSpec = itemFadeInSpec,
                            placementSpec = itemPlacementSpec,
                            fadeOutSpec = itemFadeOutSpec,
                        )
                        if (section.folded) {
                            FoldedShelfRow(
                                title = section.title,
                                count = section.threads.size + if (section.title == "Settled") olderUnloaded + olderHidden else 0,
                                open = open,
                                toggle = toggle,
                                enabled = !forceExpanded,
                                modifier = shelfModifier,
                            )
                        } else {
                            ShelfLabel(
                                title = section.title,
                                count = section.threads.size,
                                open = open,
                                dot = if (section.title == "Needs you") c.amber else null,
                                unreadCount = sectionUnreadCount,
                                enabled = !forceExpanded,
                                modifier = shelfModifier,
                                toggle = toggle,
                            )
                        }
                    }
                    if (open) {
                        val outlines = sectionOutlines[section.title].orEmpty()
                        items(section.threads, key = { "thread:${it.id}" }, contentType = { "thread" }) { thread ->
                            val rowSelectable = thread.id in selectableIdSet
                            val rowUnread = isRecentSection && thread.id in recentUnreadIds
                            ThreadRowItem(
                                env = rowEnv,
                                thread = thread,
                                project = projects[thread.projectId],
                                minuteClock = sharedMinuteClock,
                                selected = thread.id == selectedId,
                                onAction = onRowAction,
                                readMenuState = readMenuState,
                                replyDraft = composerDrafts.drafts[ComposerDraftKey.Reply(envId.orEmpty(), thread.id)]?.takeIf { it.hasContent() },
                                tabletChrome = isTabletChrome,
                                outline = outlines[thread],
                                selectionMode = bulkSelection.active,
                                checked = thread.id in bulkSelection.selectedIds,
                                selectable = rowSelectable,
                                unread = rowUnread,
                                inRecentShelf = isRecentSection,
                                canMarkRead = rowUnread && envId != null,
                                onMarkRead = onRowMarkRead,
                                canEditGroup = canEditGroups,
                                onEditGroup = onRowEditGroup,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = itemFadeInSpec,
                                    placementSpec = itemPlacementSpec,
                                    fadeOutSpec = itemFadeOutSpec,
                                ),
                                onSelect = onRowClick,
                            )
                        }
                        if (section.title == "Settled" && older != null && older.canLoadMore(projectId, state.threads)) {
                            item(key = "older:${projectId.orEmpty()}", contentType = "older") {
                                LoadOlderThreadsRow(
                                    unloaded = olderUnloaded,
                                    status = older.pages[projectId]?.status ?: OlderSettledStatus.Ready,
                                    enabled = state.connection == ConnectionStatus.Connected,
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = itemFadeInSpec,
                                        placementSpec = itemPlacementSpec,
                                        fadeOutSpec = itemFadeOutSpec,
                                    ),
                                ) { onLoadOlder(projectId) }
                            }
                        }
                    }
                }
            }
            // The FAB sits at the end; the pill leaves room for it and for the system bars.
            androidx.compose.animation.AnimatedVisibility(
                visible = !bulkSelection.active && state.hostPressure != null && state.connection == ConnectionStatus.Connected,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = if (railBeside) 16.dp else 88.dp, bottom = 16.dp)
                    .avoidSnackbar(),
                enter = if (animationsOff) EnterTransition.None
                else slideInVertically(tween(200, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(180)),
                exit = if (animationsOff) ExitTransition.None
                else slideOutVertically(tween(150, easing = FastOutSlowInEasing)) { it / 2 } + fadeOut(tween(130)),
            ) {
                HostPressureHostItem(state, sharedMinuteClock, select)
            }
            if (!railBeside) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = !bulkSelection.active,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 16.dp, bottom = 16.dp)
                        .avoidSnackbar(),
                    enter = if (animationsOff) EnterTransition.None
                    else fadeIn(tween(180)) + scaleIn(tween(180, easing = FastOutSlowInEasing), initialScale = 0.85f),
                    exit = if (animationsOff) ExitTransition.None
                    else fadeOut(tween(140)) + scaleOut(tween(140, easing = FastOutSlowInEasing), targetScale = 0.85f),
                ) {
                    NewThreadFab(canCreate, create)
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showBulkBar,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = if (animationsOff) EnterTransition.None
                else slideInVertically(tween(200, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(160)),
                exit = if (animationsOff) ExitTransition.None
                else slideOutVertically(tween(160, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(120)),
            ) {
                ThreadBulkActionBar(
                    pinAction = if (selectedThreads.isNotEmpty()) currentPinAction else lastBulkPinAction,
                    actionsConfigured = state.threadActionsConfigured,
                    canSnooze = if (selectedThreads.isNotEmpty()) snoozeableThreads.isNotEmpty() else lastBulkCanSnooze,
                    busy = state.busy,
                    onPinToggle = { executeBulkAction(selectedThreads, currentPinAction) },
                    onSnooze = { preset -> executeBulkAction(snoozeableThreads, ThreadAction.Snooze, snoozePresetUntil(preset)) },
                    onSettle = { executeBulkAction(selectedThreads, ThreadAction.Settle) },
                    onArchive = { executeBulkAction(selectedThreads, ThreadAction.Archive) },
                )
            }
        }
    }
    val groupToEdit = editingGroup
    if (groupToEdit != null && onUpdateGroup != null) {
        ThreadGroupEditDialog(
            groupId = groupToEdit.groupId,
            initialName = groupToEdit.groupName,
            memberCount = groupToEdit.memberCount,
            initialIcon = groupToEdit.icon,
            tintEnabled = state.serverSettings.sidebarThreadGroupTint,
            onDismiss = { editingGroup = null },
            onSave = { groupId, name, icon -> onUpdateGroup(groupId, name, icon) },
        )
    }
    }
}

@Composable
private fun ThreadRowItem(
    env: ThreadRowEnv,
    thread: ThreadSummary,
    project: Project?,
    minuteClock: State<Long>,
    selected: Boolean,
    onAction: (ThreadTarget, ThreadAction, String?) -> Unit,
    readMenuState: () -> ClientState,
    replyDraft: ComposerDraft?,
    tabletChrome: Boolean,
    outline: ThreadGroupRow? = null,
    selectionMode: Boolean = false,
    checked: Boolean = false,
    selectable: Boolean = true,
    unread: Boolean = false,
    inRecentShelf: Boolean = false,
    canMarkRead: Boolean = false,
    onMarkRead: ((ThreadSummary) -> Unit)? = null,
    canEditGroup: Boolean = false,
    onEditGroup: ((ThreadGroupRow) -> Unit)? = null,
    modifier: Modifier = Modifier,
    onSelect: (ThreadSummary) -> Unit,
) {
    ThreadRow(
        env = env,
        thread = thread,
        project = project,
        minuteClock = minuteClock,
        selected = selected,
        onAction = onAction,
        readMenuState = readMenuState,
        replyDraft = replyDraft,
        tabletChrome = tabletChrome,
        outline = outline,
        selectionMode = selectionMode,
        checked = checked,
        selectable = selectable,
        unread = unread,
        inRecentShelf = inRecentShelf,
        canMarkRead = canMarkRead,
        onMarkRead = onMarkRead,
        canEditGroup = canEditGroup,
        onEditGroup = onEditGroup,
        modifier = modifier,
        onSelect = onSelect,
    )
}

@Composable
private fun DraftRowItem(
    draft: ComposerDraft,
    project: Project,
    minuteClock: State<Long>,
    onOpen: () -> Unit,
    tabletChrome: Boolean,
    modifier: Modifier = Modifier,
    onDiscard: () -> Unit,
) {
    DraftRowWithClock(
        draft = draft,
        project = project,
        minuteClock = minuteClock,
        onOpen = onOpen,
        tabletChrome = tabletChrome,
        modifier = modifier,
        onDiscard = onDiscard,
    )
}

@Composable
private fun ThreadListSyncBanner(visible: Boolean, label: String) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    AnimatedVisibility(
        visible = visible,
        enter = if (animationsOff) EnterTransition.None else expandVertically(spring(dampingRatio = 0.80f, stiffness = 420f)) + fadeIn(tween(150)),
        exit = if (animationsOff) ExitTransition.None else shrinkVertically(tween(150, easing = FastOutSlowInEasing)) + fadeOut(tween(120)),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .testTag("thread-list-syncing-banner"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = c.accent.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, c.accent.copy(alpha = 0.22f)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Md3MorphingLoadingIndicator(size = 18.dp, color = c.accent)
                    AnimatedContent(
                        targetState = label,
                        transitionSpec = {
                            if (animationsOff) EnterTransition.None togetherWith ExitTransition.None
                            else (fadeIn(tween(180)) + slideInVertically(spring(dampingRatio = 0.82f, stiffness = 460f)) { it / 2 }) togetherWith
                                (fadeOut(tween(120)) + slideOutVertically(tween(140)) { -it / 2 })
                        },
                        label = "thread-list-sync-label",
                    ) { text ->
                        Text(
                            text = text,
                            style = TrefoilType.meta,
                            color = c.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Md3WavyLinearProgressIndicator(
                Modifier.fillMaxWidth(),
                color = c.accent,
                trackColor = c.s2,
                height = 6.dp,
            )
        }
    }
}

@Composable
private fun HostPressureHostItem(
    state: ClientState,
    minuteClock: State<Long>,
    onOpenThread: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.hostPressure == null || state.connection != ConnectionStatus.Connected) return
    val fixedClock = LocalFixedClock.current
    val now = fixedClock ?: minuteClock.value
    HostPressureHost(state, now, onOpenThread, modifier)
}
