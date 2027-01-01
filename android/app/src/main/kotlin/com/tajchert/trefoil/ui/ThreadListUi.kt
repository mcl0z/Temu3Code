/* Presentation adapted from T3 Code mobile threadListV2 (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import com.tajchert.trefoil.ui.settings.LocalClientAppearance
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.tajchert.trefoil.ui.shell.RegisterShortcut
import com.tajchert.trefoil.ui.shell.ShortcutId
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.adaptive.ThreadListChrome
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import com.tajchert.trefoil.ui.inbox.LocalInboxUi
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.ComposerDraft
import com.tajchert.trefoil.core.session.ComposerDraftKey
import com.tajchert.trefoil.core.session.ThreadWrite
import com.tajchert.trefoil.core.session.canSnoozeThread
import com.tajchert.trefoil.core.session.hasContent
import com.tajchert.trefoil.core.session.isIndefiniteSnooze
import com.tajchert.trefoil.core.session.joinThreadGroupWrites
import com.tajchert.trefoil.core.session.leaveThreadGroupWrites
import com.tajchert.trefoil.core.session.renameThreadGroupWrites
import com.tajchert.trefoil.core.session.threadGroupMembers
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    val status = threadIndicatorStatus(thread)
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
    val hasChildRequests = threads.any {
        it.parentThreadId != null && (it.sideChat || it.relationshipToParent == "subagent") &&
            (it.pendingRequestKind != null || it.backgroundWorkNeedsUserAction)
    }
    val active = if (hasChildRequests) {
        threads.filter { !it.archived && it.archivedAt == null && it.deletedAt == null }.distinctBy { it.id }
    } else emptyList()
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
    val seenIds = HashSet<String>(threads.size)
    return threads.mapNotNull {
        if (it.deletedAt != null || it.relationshipToParent == "subagent" || it.sideChat ||
            it.workflowStep || it.id in movedCopies || !seenIds.add(it.id)) return@mapNotNull null
        val request = requests[it.id] ?: it.pendingChildRequestKind
        if (request == it.pendingChildRequestKind) it else it.copy(pendingChildRequestKind = request)
    }
}

internal fun parsedTimestamp(value: String?): Long? = runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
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
    if (thread.pendingGuestMessageCount > 0) return false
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

internal fun threadShelves(
    threads: List<ThreadSummary>,
    now: Long = System.currentTimeMillis(),
    alreadyNormalized: Boolean = false,
    parseEpoch: ((String?) -> Long?)? = null,
): List<ThreadShelf> {
    val localCache = if (parseEpoch == null) HashMap<String, Long?>() else null
    fun parseCached(value: String?): Long? {
        if (value == null) return null
        if (parseEpoch != null) return parseEpoch(value)
        val cache = localCache!!
        val hit = cache[value]
        if (hit != null || cache.containsKey(value)) return hit
        val parsed = parsedTimestamp(value)
        cache[value] = parsed
        return parsed
    }
    fun tsCached(value: String?): Long = parseCached(value) ?: 0L

    val rowsToGroup = if (alreadyNormalized) threads else threadListRows(threads)
    val groups = rowsToGroup.groupBy {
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

private fun threadIndicatorStatus(thread: ThreadSummary): String =
    (if (thread.completionHeldBackgroundWork && thread.status != "failed") "idle" else thread.activityRunStatus ?: thread.status).lowercase(Locale.ROOT)

// Also used on worker threads. Avoid creating localized indicator labels just to test membership.
internal fun threadNeedsYou(thread: ThreadSummary): Boolean {
    if (thread.pendingRequestKind != null || thread.pendingChildRequestKind != null || thread.backgroundWorkNeedsUserAction) return true
    val status = threadIndicatorStatus(thread)
    return status.contains("approval") || status in AwaitingInputStatuses
}

private fun normalizeThreadSectionGroups(rows: List<ThreadSummary>): List<ThreadSummary> {
    if (rows.size <= 2) return rows
    var grouped = 0
    for (i in rows.indices) {
        if (rows[i].group != null && ++grouped > 1) return adjacentGroupMembers(rows)
    }
    return rows
}

private fun filterOpenThreads(rows: List<ThreadSummary>, excludedIds: Set<String>): List<ThreadSummary> {
    if (rows.isEmpty()) return emptyList()
    if (excludedIds.isEmpty()) return normalizeThreadSectionGroups(rows)
    var excludedCount = 0
    for (i in rows.indices) {
        if (rows[i].id in excludedIds) excludedCount++
    }
    if (excludedCount == 0) return normalizeThreadSectionGroups(rows)
    if (excludedCount == rows.size) return emptyList()
    val filtered = ArrayList<ThreadSummary>(rows.size - excludedCount)
    for (i in rows.indices) {
        val row = rows[i]
        if (row.id !in excludedIds) filtered.add(row)
    }
    return normalizeThreadSectionGroups(filtered)
}

/**
 * Maps T3's shelves onto the design's grouping without changing membership rules: open threads that need a
 * reply are pulled up into "Needs you"; the inbox shelf ("Threads") is presented as "Recent"; Settled and
 * Archived fold into expandable rows. Settled and snoozed threads are never pulled up.
 */
internal fun threadSections(shelves: List<ThreadShelf>, filter: ThreadFilter = ThreadFilter.All): List<ThreadSection> {
    var pinned: List<ThreadSummary> = emptyList()
    var working: List<ThreadSummary> = emptyList()
    var inbox: List<ThreadSummary> = emptyList()
    var snoozed: List<ThreadSummary> = emptyList()
    var settled: List<ThreadSummary> = emptyList()
    var archived: List<ThreadSummary> = emptyList()
    for (i in shelves.indices) {
        val s = shelves[i]
        when (s.title) {
            "Pinned" -> pinned = s.threads
            "Working" -> working = s.threads
            "Threads" -> inbox = s.threads
            "Snoozed" -> snoozed = s.threads
            "Settled" -> settled = s.threads
            "Archived" -> archived = s.threads
        }
    }

    var rawNeeds: MutableList<ThreadSummary>? = null
    fun collectNeedsFrom(rows: List<ThreadSummary>) {
        for (i in rows.indices) {
            val row = rows[i]
            if (threadNeedsYou(row)) {
                (rawNeeds ?: ArrayList<ThreadSummary>().also { rawNeeds = it }).add(row)
            }
        }
    }
    collectNeedsFrom(pinned)
    collectNeedsFrom(inbox)
    collectNeedsFrom(working)

    val needs = rawNeeds?.let(::normalizeThreadSectionGroups) ?: emptyList()

    return when (filter) {
        ThreadFilter.NeedsYou -> {
            if (needs.isEmpty()) emptyList() else listOf(ThreadSection("Needs you", needs))
        }
        ThreadFilter.Working -> {
            val needIds: Set<String> = if (needs.isEmpty()) emptySet() else needs.mapTo(HashSet(needs.size * 2)) { it.id }
            val openPinned = filterOpenThreads(pinned, needIds)
            val openWorking = filterOpenThreads(working, needIds)
            val workingRows = ArrayList<ThreadSummary>(openPinned.size + openWorking.size)
            for (i in openPinned.indices) {
                val row = openPinned[i]
                if (threadIsWorking(row)) workingRows.add(row)
            }
            for (i in openWorking.indices) {
                val row = openWorking[i]
                if (threadIsWorking(row)) workingRows.add(row)
            }
            val normalized = normalizeThreadSectionGroups(workingRows)
            if (normalized.isEmpty()) emptyList() else listOf(ThreadSection("Working", normalized))
        }
        ThreadFilter.All -> {
            val needIds: HashSet<String>?
            val needsGroupIds: HashSet<String>?
            if (needs.isEmpty()) {
                needIds = null
                needsGroupIds = null
            } else {
                val ids = HashSet<String>(needs.size * 2)
                var groupIds: HashSet<String>? = null
                for (i in needs.indices) {
                    val row = needs[i]
                    ids.add(row.id)
                    val gid = row.group?.id
                    if (gid != null) {
                        (groupIds ?: HashSet<String>().also { groupIds = it }).add(gid)
                    }
                }
                needIds = ids
                needsGroupIds = groupIds
            }

            val allNeeds: List<ThreadSummary>
            val allNeedIds: Set<String>
            if (needIds == null) {
                allNeeds = emptyList()
                allNeedIds = emptySet()
            } else if (needsGroupIds == null) {
                allNeeds = needs
                allNeedIds = needIds
            } else {
                val expandedNeeds = ArrayList<ThreadSummary>(needs.size + 4)
                val expandedIds = HashSet<String>(needIds.size * 2)
                fun collectGroupNeedsFrom(rows: List<ThreadSummary>) {
                    for (i in rows.indices) {
                        val row = rows[i]
                        if (row.id in needIds || row.group?.id in needsGroupIds) {
                            expandedNeeds.add(row)
                            expandedIds.add(row.id)
                        }
                    }
                }
                collectGroupNeedsFrom(pinned)
                collectGroupNeedsFrom(inbox)
                collectGroupNeedsFrom(working)
                allNeeds = normalizeThreadSectionGroups(expandedNeeds)
                allNeedIds = expandedIds
            }

            val result = ArrayList<ThreadSection>(7)
            fun addIfNotEmpty(title: String, rows: List<ThreadSummary>, folded: Boolean = false) {
                if (rows.isNotEmpty()) result.add(ThreadSection(title, rows, folded = folded))
            }
            addIfNotEmpty("Needs you", allNeeds)
            addIfNotEmpty("Pinned", filterOpenThreads(pinned, allNeedIds))
            addIfNotEmpty("Working", filterOpenThreads(working, allNeedIds))
            addIfNotEmpty("Recent", filterOpenThreads(inbox, allNeedIds))
            addIfNotEmpty("Snoozed", snoozed)
            addIfNotEmpty("Settled", settled, folded = true)
            addIfNotEmpty("Archived", archived, folded = true)
            result
        }
    }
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

private val defaultExpanded = listOf("Drafts", "Needs you", "Pinned", "Working", "Unread", "Recent")

/**
 * Splits unread completed threads out of the "Recent" shelf into a dedicated "Unread" section
 * placed directly between "Working" and "Recent". Preserves all other sections and omits empty shelves.
 */
internal fun splitUnreadFromRecentSections(
    sections: List<ThreadSection>,
    unreadIds: Set<String>,
    environmentId: String? = null,
    recentPromotions: Map<String, Long> = emptyMap(),
): List<ThreadSection> {
    val hasPromotions = !environmentId.isNullOrBlank() && recentPromotions.isNotEmpty()
    if (unreadIds.isEmpty() && !hasPromotions) return sections
    val out = ArrayList<ThreadSection>(sections.size + 1)
    for (section in sections) {
        if (section.title != "Recent" || section.folded) {
            out.add(section)
            continue
        }
        val unread = ArrayList<ThreadSummary>()
        val read = ArrayList<ThreadSummary>()
        for (thread in section.threads) {
            if (thread.id in unreadIds) unread.add(thread) else read.add(thread)
        }
        if (unread.isNotEmpty()) out.add(ThreadSection("Unread", normalizeThreadSectionGroups(unread)))
        if (read.isNotEmpty()) {
            val orderedRead = if (hasPromotions) {
                orderRecentEntriesWithPromotions(
                    items = read,
                    recentPromotions = recentPromotions,
                    keyOf = { threadReadKey(environmentId!!, it.id) },
                    activityMillisOf = ::threadRecentSortMillis,
                )
            } else read
            out.add(section.copy(threads = normalizeThreadSectionGroups(orderedRead)))
        }
    }
    return out
}

/** Multi-machine equivalent of [splitUnreadFromRecentSections], matching entries by [ScopedThreadEntry.stableKey]. */
internal fun splitUnreadFromScopedSections(
    sections: List<ScopedThreadSection>,
    unreadKeys: Set<String>,
    recentPromotions: Map<String, Long> = emptyMap(),
): List<ScopedThreadSection> {
    if (unreadKeys.isEmpty() && recentPromotions.isEmpty()) return sections
    val out = ArrayList<ScopedThreadSection>(sections.size + 1)
    for (section in sections) {
        if (section.title != "Recent" || section.folded) {
            out.add(section)
            continue
        }
        val unread = ArrayList<ScopedThreadEntry>()
        val read = ArrayList<ScopedThreadEntry>()
        for (entry in section.entries) {
            if (entry.stableKey in unreadKeys) unread.add(entry) else read.add(entry)
        }
        if (unread.isNotEmpty()) out.add(ScopedThreadSection("Unread", unread))
        if (read.isNotEmpty()) {
            val orderedRead = orderRecentEntriesWithPromotions(
                items = read,
                recentPromotions = recentPromotions,
                keyOf = { it.stableKey },
                activityMillisOf = { threadRecentSortMillis(it.thread) },
            )
            out.add(section.copy(entries = orderedRead))
        }
    }
    return out
}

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

@Immutable
internal class ActiveRouteSlice private constructor(
    private val raw: Any,
    val renderViaText: @Composable () -> String,
    val renderIcon: @Composable (tint: Color) -> Unit,
) {
    override fun equals(other: Any?): Boolean = other is ActiveRouteSlice && raw == other.raw
    override fun hashCode(): Int = raw.hashCode()
    override fun toString(): String = raw.toString()

    companion object {
        fun from(state: ClientState): ActiveRouteSlice? = state.activeRoute?.let { r ->
            ActiveRouteSlice(
                raw = r,
                renderViaText = { tr("via ${routeKindLabel(r.kind)}", "通过 ${routeKindLabel(r.kind)}") },
                renderIcon = { tint -> Icon(routeKindIcon(r.kind), null, Modifier.size(14.dp), tint = tint) },
            )
        }
    }
}

/**
 * Narrow immutable slice of [ClientState] containing only list-level fields read by [ThreadList], [ThreadListHeader],
 * [MachinePill], [HostPressureHostItem] and [ShellMenuButton], isolating the list from detail-pane streaming updates.
 */
@Immutable
internal data class ThreadListStateSlice(
    val environment: SavedEnvironment?,
    val connection: ConnectionStatus,
    val activeRoute: ActiveRouteSlice?,
    val busy: Boolean,
    val shellLoaded: Boolean,
    val shellLive: Boolean,
    val threads: List<ThreadSummary>,
    val projects: List<Project>,
    val hasModels: Boolean,
    val providers: List<ProviderInstance>,
    val olderSettled: OlderSettledThreads?,
    val archived: ArchivedThreadsState = ArchivedThreadsState(),
    val canLaunchThreads: Boolean,
    val canWriteThreads: Boolean,
    val threadActionsConfigured: Boolean,
    val sidebarThreadGroupTint: Boolean,
    val hostPressure: HostPressure?,
    val rowProviders: List<ProviderInstance> = stableProvidersForChrome(providers),
    val updatesAvailable: Int = 0,
    val threadGroupsEnabled: Boolean = false,
) {
    fun hasShellRows(): Boolean = shellLoaded || threads.isNotEmpty()

    fun toThreadRowEnv(): ThreadRowEnv = ThreadRowEnv(
        environmentId = environment?.id,
        connection = connection,
        canWriteThreads = canWriteThreads,
        busy = busy,
        threadActionsConfigured = threadActionsConfigured,
        providers = rowProviders,
        sidebarThreadGroupTint = sidebarThreadGroupTint,
        hostPressure = null,
    )

    companion object {
        fun from(state: ClientState): ThreadListStateSlice = ThreadListStateSlice(
            environment = state.environment,
            connection = state.connection,
            activeRoute = ActiveRouteSlice.from(state),
            busy = state.busy,
            shellLoaded = state.shellLoaded,
            shellLive = state.shellLive,
            threads = state.threads,
            projects = state.projects,
            hasModels = state.models.isNotEmpty(),
            providers = state.providers,
            olderSettled = state.olderSettled,
            archived = state.archived,
            canLaunchThreads = state.canLaunchThreads,
            canWriteThreads = state.canWriteThreads,
            threadActionsConfigured = state.threadActionsConfigured,
            sidebarThreadGroupTint = state.serverSettings.sidebarThreadGroupTint,
            hostPressure = state.hostPressure,
            rowProviders = stableProvidersForChrome(state.providers),
            threadGroupsEnabled = state.threadGroupsEnabled,
        )
    }
}

/**
 * The machine has no shell snapshot yet ([ClientState.shellLoaded]) while a connection is being made or is live: the
 * list shows placeholder rows, never "no threads", until the first snapshot arrives.
 */
internal fun threadListLoading(state: ClientState): Boolean = !state.hasShellRows() &&
    state.connection in ActiveConnections

internal fun threadListLoading(slice: ThreadListStateSlice): Boolean = !slice.hasShellRows() &&
    slice.connection in ActiveConnections

/**
 * Rows on screen are not live yet: kept from an earlier connection or restored from the on-device cache while the
 * connection is made, or resuming before its `synchronized` marker. The list shows them under the progress bar.
 */
internal fun threadListUpdating(state: ClientState): Boolean = state.shellLoaded && !state.shellLive && state.threads.isNotEmpty() &&
    state.connection in ActiveConnections

internal fun threadListUpdating(slice: ThreadListStateSlice): Boolean = slice.shellLoaded && !slice.shellLive && slice.threads.isNotEmpty() &&
    slice.connection in ActiveConnections

/** "No threads" is a fact only about a loaded shell; while it is loading or never loaded the list stays blank. */
internal fun threadListShowsEmpty(state: ClientState): Boolean = state.hasShellRows() && !state.busy

internal fun threadListShowsEmpty(slice: ThreadListStateSlice): Boolean = slice.hasShellRows() && !slice.busy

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

internal fun threadListSyncing(slice: ThreadListStateSlice, isRefreshing: Boolean = false): Boolean =
    isRefreshing ||
        slice.busy ||
        threadListLoading(slice) ||
        threadListUpdating(slice) ||
        slice.connection == ConnectionStatus.Connecting ||
        slice.connection == ConnectionStatus.Reconnecting ||
        (slice.connection == ConnectionStatus.Connected && slice.shellLoaded && !slice.shellLive)

internal fun threadListSyncLabel(state: ClientState, isRefreshing: Boolean = false): String = when {
    state.connection == ConnectionStatus.Connecting -> l10n("Connecting & syncing…", "正在连接并同步…")
    state.connection == ConnectionStatus.Reconnecting -> l10n("Reconnecting & syncing…", "正在重连并同步…")
    state.threads.isNotEmpty() && state.shellLoaded && !state.shellLive -> l10n("Syncing latest status…", "正在同步最新状态…")
    isRefreshing -> l10n("Syncing…", "正在同步…")
    else -> l10n("Syncing threads…", "正在同步会话…")
}

internal fun threadListSyncShortLabel(slice: ThreadListStateSlice): String = when (slice.connection) {
    ConnectionStatus.Connecting -> l10n("Connecting", "连接中")
    ConnectionStatus.Reconnecting -> l10n("Reconnecting", "重连中")
    else -> l10n("Syncing", "同步中")
}

internal fun threadListSyncLabel(slice: ThreadListStateSlice, isRefreshing: Boolean = false): String = when {
    slice.connection == ConnectionStatus.Connecting -> l10n("Connecting & syncing…", "正在连接并同步…")
    slice.connection == ConnectionStatus.Reconnecting -> l10n("Reconnecting & syncing…", "正在重连并同步…")
    slice.threads.isNotEmpty() && slice.shellLoaded && !slice.shellLive -> l10n("Syncing latest status…", "正在同步最新状态…")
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
    val eligible = if (selectableIds is Set<String>) selectableIds else selectableIds.toSet()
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

private fun isBulkSelectableThread(thread: ThreadSummary): Boolean =
    thread.deletedAt == null &&
        !thread.archived &&
        thread.archivedAt == null &&
        thread.relationshipToParent != "subagent" &&
        !thread.sideChat &&
        !thread.workflowStep

private fun collectBulkSelectableThreadIdSet(threads: List<ThreadSummary>): Set<String> {
    if (threads.isEmpty()) return emptySet()
    val out = LinkedHashSet<String>(threads.size)
    for (i in threads.indices) {
        val thread = threads[i]
        if (isBulkSelectableThread(thread)) out.add(thread.id)
    }
    return if (out.isEmpty()) emptySet() else out
}

/**
 * Visible main threads eligible for bulk selection: excludes subagents, side chats, deleted, and archived threads.
 */
internal fun bulkSelectableThreadIds(threads: List<ThreadSummary>): List<String> =
    collectBulkSelectableThreadIdSet(threads).toList()

/** Pin all if any selected thread is unpinned; unpin all only when every selected thread is already pinned. */
internal fun bulkPinAction(selected: List<ThreadSummary>): ThreadAction =
    if (selected.isNotEmpty() && selected.all { it.pinnedAt != null }) ThreadAction.Unpin else ThreadAction.Pin

/**
 * Threads list: header (machine pill or machine title on the rail layout), inline search, filter chips,
 * grouped rows and the New action. [selectedId] highlights a row only where the detail pane is visible.
 */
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
    onLoadArchived: (force: Boolean, includePooled: Boolean) -> Unit = { _, _ -> },
    swipes: SwipeActions = SwipeActions(),
    /** Bulk and group changes from the selection bar and the group headings; when null, falls back to [onAction] for action writes. */
    onWrite: ((List<ThreadWrite>) -> Unit)? = null,
    /** Optional persisted recent searches state; falls back to an in-memory per-machine history when null. */
    recentSearches: RecentSearchesUi? = null,
    /** Threads selected when first composed, useful for tests and screenshots. */
    initialSelection: List<String> = emptyList(),
    /** True in single-pane layouts where tapping a thread immediately slides the list off-screen. */
    exitsOnSelect: Boolean = false,
) {
    val hasModels = state.models.isNotEmpty()
    val sidebarThreadGroupTint = state.serverSettings.sidebarThreadGroupTint
    val updatesAvailable = currentMachineUpdateCount(state)
    val slice = remember(
        state.environment,
        state.connection,
        state.activeRoute,
        state.busy,
        state.shellLoaded,
        state.shellLive,
        state.threads,
        state.projects,
        hasModels,
        state.providers,
        state.olderSettled,
        state.archived,
        state.canLaunchThreads,
        state.canWriteThreads,
        state.threadActionsConfigured,
        sidebarThreadGroupTint,
        state.hostPressure,
        state.threadGroupsEnabled,
        updatesAvailable,
    ) {
        ThreadListStateSlice.from(state).copy(updatesAvailable = updatesAvailable)
    }
    val latestMenuState by rememberUpdatedState(state)
    val readMenuState = remember { { latestMenuState } }
    ThreadList(
        slice = slice,
        readMenuState = readMenuState,
        select = select,
        create = create,
        onAction = onAction,
        selection = rememberUpdatedState(selectedId),
        shell = shell,
        banner = banner,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        composerDrafts = composerDrafts,
        onOpenDraft = onOpenDraft,
        onDiscardDraft = onDiscardDraft,
        chrome = chrome,
        onLoadOlder = onLoadOlder,
        onLoadArchived = onLoadArchived,
        swipes = swipes,
        onWrite = onWrite,
        recentSearches = recentSearches,
        initialSelection = initialSelection,
        exitsOnSelect = exitsOnSelect,
    )
}

private fun threadActionWrites(
    environmentId: String,
    threads: List<ThreadSummary>,
    action: ThreadAction,
    value: String? = null,
): List<ThreadWrite> = threads.map { ThreadWrite.Action(ThreadTarget(environmentId, it.id), action, value) }

private const val MAX_THREAD_LIST_EPOCH_CACHE = 2048

/**
 * Pure Kotlin bounded cache hoisted above [ThreadList] (via [LocalThreadListDerivedCache]) so narrow-screen
 * back navigation into the thread list reuses parsed ISO timestamps and heavy list derivations on frame 1.
 */
internal class ThreadListDerivedCache {
    private val epochCache = HashMap<String, Long?>()

    fun parseEpoch(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val hit = epochCache[value]
        if (hit != null || epochCache.containsKey(value)) return hit
        if (epochCache.size >= MAX_THREAD_LIST_EPOCH_CACHE) epochCache.clear()
        val parsed = parsedTimestamp(value)
        epochCache[value] = parsed
        return parsed
    }

    private var lastProjectsIn: List<Project>? = null
    private var lastProjectsById: Map<String, Project> = emptyMap()

    fun projectsById(projects: List<Project>): Map<String, Project> {
        if (lastProjectsIn === projects || lastProjectsIn == projects) return lastProjectsById
        val next = projects.associateBy { it.id }
        lastProjectsIn = projects
        lastProjectsById = next
        return next
    }

    private var lastListedThreadsIn: List<ThreadSummary>? = null
    private var lastListedEnvId: String? = null
    private var lastListedRows: List<ThreadSummary> = emptyList()

    fun listedRows(threads: List<ThreadSummary>, envId: String?, compute: () -> List<ThreadSummary>): List<ThreadSummary> {
        if (lastListedEnvId == envId && (lastListedThreadsIn === threads || lastListedThreadsIn == threads)) {
            return lastListedRows
        }
        val next = compute()
        lastListedThreadsIn = threads
        lastListedEnvId = envId
        lastListedRows = next
        return next
    }

    private var lastSnoozeFiltered: List<ThreadSummary>? = null
    private var lastSnoozeDeadlines: List<Long> = emptyList()

    fun snoozeDeadlines(filtered: List<ThreadSummary>, compute: () -> List<Long>): List<Long> {
        if (lastSnoozeFiltered === filtered || lastSnoozeFiltered == filtered) return lastSnoozeDeadlines
        val next = compute()
        lastSnoozeFiltered = filtered
        lastSnoozeDeadlines = next
        return next
    }

    private var lastShelvesFiltered: List<ThreadSummary>? = null
    private var lastShelvesFixedClock: Long? = Long.MIN_VALUE
    private var lastShelvesSnoozeTick: Int = -1
    private var lastShelvesIsChinese: Boolean = false
    private var lastShelvesNextSnoozeExpiryMillis: Long = 0L
    private var lastShelves: List<ThreadShelf> = emptyList()

    fun shelves(
        filtered: List<ThreadSummary>,
        fixedClock: Long?,
        snoozeTick: Int,
        isChinese: Boolean,
        nowMillis: Long,
        compute: () -> List<ThreadShelf>,
    ): List<ThreadShelf> {
        val snoozeExpired = lastShelvesNextSnoozeExpiryMillis > 0L && nowMillis >= lastShelvesNextSnoozeExpiryMillis
        if ((lastShelvesFiltered === filtered || lastShelvesFiltered == filtered) &&
            lastShelvesFixedClock == fixedClock &&
            lastShelvesSnoozeTick == snoozeTick &&
            lastShelvesIsChinese == isChinese &&
            !snoozeExpired
        ) {
            return lastShelves
        }
        val next = compute()
        var earliestExpiry = Long.MAX_VALUE
        for (i in filtered.indices) {
            val raw = filtered[i].snoozedUntil ?: continue
            if (isIndefiniteSnooze(raw)) continue
            val ts = parseEpoch(raw) ?: continue
            if (ts > nowMillis && ts < earliestExpiry) {
                earliestExpiry = ts
            }
        }
        lastShelvesFiltered = filtered
        lastShelvesFixedClock = fixedClock
        lastShelvesSnoozeTick = snoozeTick
        lastShelvesIsChinese = isChinese
        lastShelvesNextSnoozeExpiryMillis = if (earliestExpiry == Long.MAX_VALUE) 0L else earliestExpiry
        lastShelves = next
        return next
    }

    private var lastFloorSection: ThreadSection? = null
    private var lastFloorMillis: Long = 0L

    fun singleRecentFloorMillis(recentSection: ThreadSection?): Long {
        if ((recentSection === lastFloorSection || recentSection == lastFloorSection) && recentSection != null) return lastFloorMillis
        val threads = recentSection?.threads ?: return 0L.also { lastFloorSection = null; lastFloorMillis = 0L }
        var maxTs = 0L
        for (i in threads.indices) {
            val t = threads[i]
            val ts = maxOf(parseEpoch(t.updatedAt) ?: 0L, parseEpoch(t.latestRunCompletedAt) ?: 0L, parseEpoch(t.createdAt) ?: 0L)
            if (ts > maxTs) maxTs = ts
        }
        lastFloorSection = recentSection
        lastFloorMillis = maxTs
        return maxTs
    }

    private var lastDisplaySectionsIn: List<ThreadSection>? = null
    private var lastDisplayUnreadIds: Set<String>? = null
    private var lastDisplayEnvId: String? = null
    private var lastDisplayPromotions: Map<String, Long>? = null
    private var lastDisplayIsChinese: Boolean = false
    private var lastDisplaySections: List<ThreadSection> = emptyList()

    fun displaySections(
        sections: List<ThreadSection>,
        recentUnreadIds: Set<String>,
        envId: String?,
        recentPromotions: Map<String, Long>,
        isChinese: Boolean,
        compute: () -> List<ThreadSection>,
    ): List<ThreadSection> {
        if ((lastDisplaySectionsIn === sections || lastDisplaySectionsIn == sections) &&
            (lastDisplayUnreadIds === recentUnreadIds || lastDisplayUnreadIds == recentUnreadIds) &&
            lastDisplayEnvId == envId &&
            (lastDisplayPromotions === recentPromotions || lastDisplayPromotions == recentPromotions) &&
            lastDisplayIsChinese == isChinese
        ) {
            return lastDisplaySections
        }
        val next = compute()
        lastDisplaySectionsIn = sections
        lastDisplayUnreadIds = recentUnreadIds
        lastDisplayEnvId = envId
        lastDisplayPromotions = recentPromotions
        lastDisplayIsChinese = isChinese
        lastDisplaySections = next
        return next
    }

    private var lastOutlinesIn: List<ThreadSection>? = null
    private var lastSectionOutlines: Map<String, Map<ThreadSummary, ThreadGroupRow>> = emptyMap()

    fun sectionOutlines(
        displaySections: List<ThreadSection>,
        compute: () -> Map<String, Map<ThreadSummary, ThreadGroupRow>>,
    ): Map<String, Map<ThreadSummary, ThreadGroupRow>> {
        if (lastOutlinesIn === displaySections || lastOutlinesIn == displaySections) return lastSectionOutlines
        val next = compute()
        lastOutlinesIn = displaySections
        lastSectionOutlines = next
        return next
    }

    private var lastGroupMembersIn: List<ThreadSection>? = null
    private var lastGroupMembers: Map<String, Map<String, List<ThreadSummary>>> = emptyMap()

    fun sectionGroupMembers(
        displaySections: List<ThreadSection>,
        compute: () -> Map<String, Map<String, List<ThreadSummary>>>,
    ): Map<String, Map<String, List<ThreadSummary>>> {
        if (lastGroupMembersIn === displaySections || lastGroupMembersIn == displaySections) return lastGroupMembers
        val next = compute()
        lastGroupMembersIn = displaySections
        lastGroupMembers = next
        return next
    }

    private var lastMultiDisplayIn: List<ScopedThreadSection>? = null
    private var lastMultiDisplayUnreadKeys: Set<String>? = null
    private var lastMultiDisplayPromotions: Map<String, Long>? = null
    private var lastMultiDisplayIsChinese: Boolean = false
    private var lastMultiDisplaySections: List<ScopedThreadSection> = emptyList()

    fun multiDisplaySections(
        sections: List<ScopedThreadSection>?,
        unreadKeys: Set<String>,
        recentPromotions: Map<String, Long>,
        isChinese: Boolean,
        compute: () -> List<ScopedThreadSection>,
    ): List<ScopedThreadSection> {
        if ((lastMultiDisplayIn === sections || lastMultiDisplayIn == sections) &&
            (lastMultiDisplayUnreadKeys === unreadKeys || lastMultiDisplayUnreadKeys == unreadKeys) &&
            (lastMultiDisplayPromotions === recentPromotions || lastMultiDisplayPromotions == recentPromotions) &&
            lastMultiDisplayIsChinese == isChinese
        ) {
            return lastMultiDisplaySections
        }
        val next = compute()
        lastMultiDisplayIn = sections
        lastMultiDisplayUnreadKeys = unreadKeys
        lastMultiDisplayPromotions = recentPromotions
        lastMultiDisplayIsChinese = isChinese
        lastMultiDisplaySections = next
        return next
    }

    private var lastMultiOutlinesIn: List<ScopedThreadSection>? = null
    private var lastMultiOutlines: Map<String, java.util.IdentityHashMap<ScopedThreadEntry, ThreadGroupRow>> = emptyMap()

    fun multiSectionOutlines(
        multiDisplaySections: List<ScopedThreadSection>,
        compute: () -> Map<String, java.util.IdentityHashMap<ScopedThreadEntry, ThreadGroupRow>>,
    ): Map<String, java.util.IdentityHashMap<ScopedThreadEntry, ThreadGroupRow>> {
        if (lastMultiOutlinesIn === multiDisplaySections || lastMultiOutlinesIn == multiDisplaySections) return lastMultiOutlines
        val next = compute()
        lastMultiOutlinesIn = multiDisplaySections
        lastMultiOutlines = next
        return next
    }

    private var lastMultiEnvId: String? = null
    private var lastMultiEnvName: String? = null
    private var lastMultiEnvSsh: Any? = null
    private var lastMultiConnection: ConnectionStatus? = null
    private var lastMultiShellLive: Boolean = false
    private var lastMultiShellLoaded: Boolean = false
    private var lastMultiProjectsIn: List<Project>? = null
    private var lastMultiThreadsIn: List<ThreadSummary>? = null
    private var lastMultiRowProvidersIn: List<ProviderInstance>? = null
    private var lastMultiScopeIds: Set<String>? = null
    private var lastMultiSavedEnvs: List<SavedEnvironment>? = null
    private var lastMultiAggregation: InboxAggregationResult? = null
    private var lastMultiSelectedProjectKey: String? = null
    private var lastMultiQuery: String? = null
    private var lastMultiFilter: ThreadFilter? = null
    private var lastMultiFixedClock: Long? = Long.MIN_VALUE
    private var lastMultiSnoozeTick: Int = -1
    private var lastMultiRefreshing: Boolean = false
    private var lastMultiSyncing: Boolean = false
    private var lastMultiIsChinese: Boolean = false
    private var lastMultiNextSnoozeExpiryMillis: Long = 0L
    private var lastMultiMerged: MultiMachineMergedList? = null

    fun multiMerge(
        currentEnvironment: SavedEnvironment?,
        currentConnection: ConnectionStatus,
        currentShellLive: Boolean,
        currentShellLoaded: Boolean,
        currentProjects: List<Project>,
        currentThreads: List<ThreadSummary>,
        currentRowProviders: List<ProviderInstance>,
        effectiveScopeIds: Set<String>,
        savedEnvironments: List<SavedEnvironment>,
        aggregation: InboxAggregationResult,
        selectedProjectKey: String?,
        query: String,
        filter: ThreadFilter,
        fixedClock: Long?,
        snoozeTick: Int,
        currentRefreshing: Boolean,
        currentSyncing: Boolean,
        isChinese: Boolean,
        nowMillis: Long,
        compute: () -> MultiMachineMergedList,
    ): MultiMachineMergedList {
        val snoozeExpired = lastMultiNextSnoozeExpiryMillis > 0L && nowMillis >= lastMultiNextSnoozeExpiryMillis
        val cached = lastMultiMerged
        if (cached != null &&
            !snoozeExpired &&
            lastMultiEnvId == currentEnvironment?.id &&
            lastMultiEnvName == currentEnvironment?.name &&
            lastMultiEnvSsh == currentEnvironment?.ssh &&
            lastMultiConnection == currentConnection &&
            lastMultiShellLive == currentShellLive &&
            lastMultiShellLoaded == currentShellLoaded &&
            (lastMultiProjectsIn === currentProjects || lastMultiProjectsIn == currentProjects) &&
            (lastMultiThreadsIn === currentThreads || lastMultiThreadsIn == currentThreads) &&
            (lastMultiRowProvidersIn === currentRowProviders || lastMultiRowProvidersIn == currentRowProviders) &&
            (lastMultiScopeIds === effectiveScopeIds || lastMultiScopeIds == effectiveScopeIds) &&
            (lastMultiSavedEnvs === savedEnvironments || lastMultiSavedEnvs == savedEnvironments) &&
            (lastMultiAggregation === aggregation || lastMultiAggregation == aggregation) &&
            lastMultiSelectedProjectKey == selectedProjectKey &&
            lastMultiQuery == query &&
            lastMultiFilter == filter &&
            lastMultiFixedClock == fixedClock &&
            lastMultiSnoozeTick == snoozeTick &&
            lastMultiRefreshing == currentRefreshing &&
            lastMultiSyncing == currentSyncing &&
            lastMultiIsChinese == isChinese
        ) {
            return cached
        }
        val next = compute()
        var earliestExpiry = Long.MAX_VALUE
        for (sec in next.sections) {
            for (entry in sec.entries) {
                val raw = entry.thread.snoozedUntil ?: continue
                if (isIndefiniteSnooze(raw)) continue
                val ts = parseEpoch(raw) ?: continue
                if (ts > nowMillis && ts < earliestExpiry) earliestExpiry = ts
            }
        }
        lastMultiEnvId = currentEnvironment?.id
        lastMultiEnvName = currentEnvironment?.name
        lastMultiEnvSsh = currentEnvironment?.ssh
        lastMultiConnection = currentConnection
        lastMultiShellLive = currentShellLive
        lastMultiShellLoaded = currentShellLoaded
        lastMultiProjectsIn = currentProjects
        lastMultiThreadsIn = currentThreads
        lastMultiRowProvidersIn = currentRowProviders
        lastMultiScopeIds = effectiveScopeIds
        lastMultiSavedEnvs = savedEnvironments
        lastMultiAggregation = aggregation
        lastMultiSelectedProjectKey = selectedProjectKey
        lastMultiQuery = query
        lastMultiFilter = filter
        lastMultiFixedClock = fixedClock
        lastMultiSnoozeTick = snoozeTick
        lastMultiRefreshing = currentRefreshing
        lastMultiSyncing = currentSyncing
        lastMultiIsChinese = isChinese
        lastMultiNextSnoozeExpiryMillis = if (earliestExpiry == Long.MAX_VALUE) 0L else earliestExpiry
        lastMultiMerged = next
        return next
    }

    private var lastDeadlineVisible: List<ThreadSummary>? = null
    private var lastDeadlineMulti: List<ScopedThreadSection>? = null
    private var lastDeadlineExpanded: Collection<String>? = null
    private var lastDeadlineForceExpanded: Boolean = false
    private var lastDeadlineConnection: ConnectionStatus? = null
    private var lastDeadlineFixedClock: Long? = Long.MIN_VALUE
    private var lastDeadlineSnoozeTick: Int = -1
    private var lastDeadlineMillis: Long = 0L

    fun activeSecondDeadlineMillis(
        visibleThreads: List<ThreadSummary>,
        multiDisplaySections: List<ScopedThreadSection>,
        expanded: Collection<String>,
        forceExpanded: Boolean,
        connection: ConnectionStatus,
        fixedClock: Long?,
        snoozeTick: Int,
        nowMillis: Long,
        compute: () -> Long,
    ): Long {
        if ((lastDeadlineVisible === visibleThreads || lastDeadlineVisible == visibleThreads) &&
            (lastDeadlineMulti === multiDisplaySections || lastDeadlineMulti == multiDisplaySections) &&
            (lastDeadlineExpanded === expanded || lastDeadlineExpanded == expanded) &&
            lastDeadlineForceExpanded == forceExpanded &&
            lastDeadlineConnection == connection &&
            lastDeadlineFixedClock == fixedClock &&
            lastDeadlineSnoozeTick == snoozeTick &&
            !(lastDeadlineMillis > 0L && nowMillis >= lastDeadlineMillis)
        ) {
            return lastDeadlineMillis
        }
        val next = compute()
        lastDeadlineVisible = visibleThreads
        lastDeadlineMulti = multiDisplaySections
        lastDeadlineExpanded = expanded
        lastDeadlineForceExpanded = forceExpanded
        lastDeadlineConnection = connection
        lastDeadlineFixedClock = fixedClock
        lastDeadlineSnoozeTick = snoozeTick
        lastDeadlineMillis = next
        return next
    }
}

private data class PendingExitReadAction(
    val envId: String,
    val thread: ThreadSummary,
    val unread: Boolean,
    val floorMillis: Long,
)

internal val LocalThreadListDerivedCache = staticCompositionLocalOf<ThreadListDerivedCache?> { null }

// Keep selection out of the LazyColumn content lambda. Only the old and new rows
// need to recompose when the detail pane changes to another conversation.
@Composable
private fun State<String?>.isSelectedThread(threadId: String): Boolean =
    remember(this, threadId) { derivedStateOf { value == threadId } }.value

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThreadList(
    slice: ThreadListStateSlice,
    readMenuState: () -> ClientState,
    select: (String) -> Unit,
    create: () -> Unit,
    onAction: (ThreadTarget, ThreadAction, String?) -> Unit = { _, _, _ -> },
    selection: State<String?>,
    shell: ShellActions? = null,
    banner: @Composable () -> Unit = {},
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    composerDrafts: ComposerDraftUi = ComposerDraftUi(),
    onOpenDraft: (String) -> Unit = {},
    onDiscardDraft: (ComposerDraft) -> Unit = {},
    chrome: ThreadListChrome = ThreadListChrome(),
    onLoadOlder: (String?) -> Unit = {},
    onLoadArchived: (force: Boolean, includePooled: Boolean) -> Unit = { _, _ -> },
    swipes: SwipeActions = SwipeActions(),
    onWrite: ((List<ThreadWrite>) -> Unit)? = null,
    recentSearches: RecentSearchesUi? = null,
    initialSelection: List<String> = emptyList(),
    exitsOnSelect: Boolean = false,
    listStateKey: String? = slice.environment?.id,
    scopePickerState: MutableState<Boolean> = remember { mutableStateOf(false) },
) {
    LocalRecompositionProbe.current?.invoke("ThreadList")
    val envId = slice.environment?.id
    val isChinese = isChineseLocale()
    val derivedCache = LocalThreadListDerivedCache.current ?: remember(envId) { ThreadListDerivedCache() }
    val inboxUi = LocalInboxUi.current
    val effectiveScopeIds = remember(inboxUi.savedEnvironments, envId, inboxUi.scopedMachineIds) {
        resolveEffectiveScopedMachineIds(inboxUi.savedEnvironments, envId, inboxUi.scopedMachineIds)
    }
    val multiMachineMode = isMultiMachineScopeActive(effectiveScopeIds, envId)
    var scopePickerOpen by scopePickerState
    var scopedProjectKey by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable(listStateKey) { mutableStateOf("") }
    var searching by rememberSaveable(listStateKey) { mutableStateOf(false) }
    val fallbackRecents = rememberRecentSearches(envId)
    LaunchedEffect(searching, fallbackRecents, recentSearches == null) {
        if (searching && recentSearches == null) fallbackRecents.load()
    }
    val activeRecentQueries = recentSearches?.queries ?: fallbackRecents.queries
    val rememberSearch: (String) -> Unit = { text ->
        if (text.isNotBlank()) {
            if (recentSearches != null) recentSearches.onRemember?.invoke(text)
            else fallbackRecents.remember(text)
        }
    }
    val removeRecentSearch: ((String) -> Unit)? = if (recentSearches != null) recentSearches.onRemove else fallbackRecents::remove
    val clearRecentSearches: () -> Unit = recentSearches?.onClear ?: fallbackRecents::clear
    // Ctrl+K / Ctrl+F: the Search button's state change, then the query field takes focus (an open field is just focused, not closed).
    val searchFocus = remember { FocusRequester() }
    // A rail or drawer also occurs on Android. Only a desktop window hosts the persistent search field.
    val isTabletChrome = chrome != ThreadListChrome()
    val desktopSidebar = isTabletChrome && LocalDesktopWindowChrome.current != null
    RegisterShortcut(ShortcutId.SearchThreads) {
        if (searching || query.isNotEmpty() || desktopSidebar) runCatching { searchFocus.requestFocus() } else searching = true
    }
    var projectId by rememberSaveable(envId) { mutableStateOf<String?>(null) }
    var filter by rememberSaveable(listStateKey) { mutableStateOf(ThreadFilter.All) }
    var groupByProjectFolder by rememberSaveable(listStateKey) { mutableStateOf(false) }
    var collapsedProjectKeys by rememberSaveable(listStateKey) { mutableStateOf(emptyList<String>()) }
    val projects = remember(slice.projects, derivedCache) { derivedCache.projectsById(slice.projects) }
    LaunchedEffect(projects, projectId) { if (projectId != null && projectId !in projects) projectId = null }
    val listed = if (multiMachineMode) {
        emptyList()
    } else {
        remember(slice.threads, envId, derivedCache) {
            derivedCache.listedRows(slice.threads, envId) { threadListRows(slice.threads, envId) }
        }
    }
    val inProject = if (multiMachineMode) {
        emptyList()
    } else {
        remember(listed, projectId) {
            if (projectId == null) listed else listed.filter { it.projectId == projectId }
        }
    }
    var effectiveQuery by remember(listStateKey) { mutableStateOf(query.trim()) }
    LaunchedEffect(query) {
        val next = query.trim()
        if (next.isEmpty()) {
            effectiveQuery = ""
        } else {
            delay(120L)
            effectiveQuery = next
        }
    }
    val trimmedQuery = effectiveQuery
    val filtered = if (multiMachineMode) {
        emptyList()
    } else {
        remember(trimmedQuery, inProject, projects) {
            if (trimmedQuery.isEmpty()) inProject
            else inProject.filter { thread ->
                thread.title.contains(trimmedQuery, ignoreCase = true) ||
                    thread.latestMessage.contains(trimmedQuery, ignoreCase = true) ||
                    projects[thread.projectId]?.title?.contains(trimmedQuery, ignoreCase = true) == true ||
                    thread.branch?.contains(trimmedQuery, ignoreCase = true) == true
            }
        }
    }
    var expanded by rememberSaveable(listStateKey) { mutableStateOf(defaultExpanded) }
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
    val snoozeDeadlines = if (multiMachineMode) {
        emptyList()
    } else {
        remember(filtered, derivedCache) {
            derivedCache.snoozeDeadlines(filtered) {
                filtered.mapNotNull { thread ->
                    thread.snoozedUntil?.takeUnless(::isIndefiniteSnooze)?.let(derivedCache::parseEpoch)
                }.sorted()
            }
        }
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
    val shelves = if (multiMachineMode) {
        emptyList()
    } else {
        remember(filtered, fixedClock, snoozeTick, isChinese, derivedCache) {
            val now = fixedClock ?: System.currentTimeMillis()
            derivedCache.shelves(filtered, fixedClock, snoozeTick, isChinese, now) {
                threadShelves(
                    filtered,
                    now,
                    alreadyNormalized = true,
                    parseEpoch = derivedCache::parseEpoch,
                )
            }
        }
    }
    val older = slice.olderSettled
    val rawSections = if (multiMachineMode) {
        emptyList()
    } else {
        remember(shelves, filter) { threadSections(shelves, filter) }
    }
    val sections = if (multiMachineMode) {
        emptyList()
    } else {
        remember(rawSections, older, projectId, slice.threads, filter, trimmedQuery) {
            olderSettledSections(rawSections, older, projectId, slice.threads, filter, trimmedQuery)
        }
    }
    val olderUnloaded = if (multiMachineMode) 0 else remember(older, projectId, slice.threads) { older?.unloaded(projectId, slice.threads) ?: 0 }
    // Held rows below the frontier are not listed yet but belong to the shelf's count (a search lists them).
    val olderHidden = if (multiMachineMode) 0 else remember(older, projectId, slice.threads, trimmedQuery) { if (trimmedQuery.isEmpty()) older?.hidden(projectId, slice.threads) ?: 0 else 0 }
    // Drafts belong to "All": the Needs you and Working chips are about threads.
    // Keyed on the new-thread drafts only (equal maps): typing a reply does not rebuild the shelf.
    val newThreadDrafts = remember(composerDrafts.drafts) { composerDrafts.drafts.filterKeys { it is ComposerDraftKey.NewThread } }
    val draftRows = if (multiMachineMode) {
        emptyList()
    } else {
        remember(newThreadDrafts, envId, projects, projectId, trimmedQuery, filter) {
            if (filter == ThreadFilter.All) threadDraftRows(newThreadDrafts, envId, projects, projectId, trimmedQuery) else emptyList()
        }
    }
    val replyDraftsByThreadId: Map<String, ComposerDraft> = remember(composerDrafts.drafts, envId) {
        if (composerDrafts.drafts.isEmpty()) {
            emptyMap()
        } else {
            val targetEnvId = envId.orEmpty()
            buildMap {
                for ((key, draft) in composerDrafts.drafts) {
                    if (key is ComposerDraftKey.Reply && key.environmentId == targetEnvId && draft.hasContent()) {
                        put(key.threadId, draft)
                    }
                }
            }
        }
    }
    // "All" also counts older settled threads still on the server (slim shells); the shelves hold only loaded rows.
    val counts = if (multiMachineMode) {
        emptyMap()
    } else {
        remember(shelves, olderUnloaded, trimmedQuery) {
            threadFilterCounts(shelves).let { if (olderUnloaded > 0 && trimmedQuery.isEmpty()) it + (ThreadFilter.All to it.getValue(ThreadFilter.All) + olderUnloaded) else it }
        }
    }
    val currentEnvName = slice.environment?.name
    val currentEnvSsh = slice.environment?.ssh
    val currentSyncing = if (multiMachineMode) threadListSyncing(slice, isRefreshing) else false
    // Isolate background multi-machine Inbox refreshes from single-machine Home so background machine
    // polling/streaming never forces single-machine ThreadList to re-evaluate multiModel keys.
    val multiModel = if (!multiMachineMode) {
        null
    } else {
        remember(
            envId,
            currentEnvName,
            currentEnvSsh,
            slice.connection,
            slice.shellLive,
            slice.shellLoaded,
            slice.projects,
            slice.threads,
            slice.rowProviders,
            effectiveScopeIds,
            inboxUi.savedEnvironments,
            inboxUi.aggregation,
            scopedProjectKey,
            trimmedQuery,
            filter,
            fixedClock,
            snoozeTick,
            isRefreshing,
            currentSyncing,
            isChinese,
            derivedCache,
        ) {
            val now = fixedClock ?: System.currentTimeMillis()
            derivedCache.multiMerge(
                currentEnvironment = slice.environment,
                currentConnection = slice.connection,
                currentShellLive = slice.shellLive,
                currentShellLoaded = slice.shellLoaded,
                currentProjects = slice.projects,
                currentThreads = slice.threads,
                currentRowProviders = slice.rowProviders,
                effectiveScopeIds = effectiveScopeIds,
                savedEnvironments = inboxUi.savedEnvironments,
                aggregation = inboxUi.aggregation,
                selectedProjectKey = scopedProjectKey,
                query = trimmedQuery,
                filter = filter,
                fixedClock = fixedClock,
                snoozeTick = snoozeTick,
                currentRefreshing = isRefreshing,
                currentSyncing = currentSyncing,
                isChinese = isChinese,
                nowMillis = now,
            ) {
                mergeMultiMachineThreads(
                    currentEnvironment = slice.environment,
                    currentConnection = slice.connection,
                    currentShellLive = slice.shellLive,
                    currentShellLoaded = slice.shellLoaded,
                    currentProjects = slice.projects,
                    currentThreads = slice.threads,
                    currentRowProviders = slice.rowProviders,
                    effectiveScopeIds = effectiveScopeIds,
                    savedEnvironments = inboxUi.savedEnvironments,
                    aggregation = inboxUi.aggregation,
                    selectedProjectKey = scopedProjectKey,
                    query = trimmedQuery,
                    filter = filter,
                    nowMillis = now,
                    currentRefreshing = isRefreshing,
                    currentSyncing = currentSyncing,
                    preferCurrentMachine = !desktopSidebar,
                    resolveShelves = { rows ->
                        derivedCache.shelves(rows, fixedClock, snoozeTick, isChinese, now) {
                            threadShelves(rows, now, alreadyNormalized = true, parseEpoch = derivedCache::parseEpoch)
                        }
                    },
                )
            }
        }
    }
    LaunchedEffect(multiModel?.projects, scopedProjectKey) {
        val list = multiModel?.projects ?: return@LaunchedEffect
        if (scopedProjectKey != null && list.none { it.key == scopedProjectKey }) {
            scopedProjectKey = null
        }
    }
    val readUi = LocalThreadReadUi.current
    val recentSection = if (multiMachineMode) null else remember(sections) { sections.firstOrNull { it.title == "Recent" } }
    val recentUnreadIds = if (multiMachineMode) {
        emptySet()
    } else {
        remember(recentSection, envId, readUi.readWatermarks, fixedClock) {
            val now = fixedClock ?: System.currentTimeMillis()
            recentSection?.threads
                ?.filter { isThreadUnreadInRecent(envId, it, readUi.readWatermarks, now) }
                ?.mapTo(HashSet()) { it.id }
                ?: emptySet()
        }
    }
    val recentUnreadCount = recentUnreadIds.size
    val singleRecentFloorMillis = if (multiMachineMode) {
        0L
    } else {
        remember(recentSection, derivedCache) {
            derivedCache.singleRecentFloorMillis(recentSection)
        }
    }
    val displaySections = if (multiMachineMode) {
        emptyList()
    } else {
        remember(sections, recentUnreadIds, envId, readUi.recentPromotions, isChinese, derivedCache) {
            derivedCache.displaySections(sections, recentUnreadIds, envId, readUi.recentPromotions, isChinese) {
                splitUnreadFromRecentSections(sections, recentUnreadIds, envId, readUi.recentPromotions)
            }
        }
    }
    val displayCounts = multiModel?.counts ?: counts
    val forceExpanded = trimmedQuery.isNotEmpty() || filter != ThreadFilter.All
    val visibleThreads = if (multiMachineMode) {
        emptyList()
    } else {
        remember(displaySections, expanded, forceExpanded) {
            var singleOpen: List<ThreadSummary>? = null
            var totalSize = 0
            var openSections = 0
            for (i in displaySections.indices) {
                val section = displaySections[i]
                if ((forceExpanded || section.title in expanded) && section.threads.isNotEmpty()) {
                    openSections++
                    singleOpen = section.threads
                    totalSize += section.threads.size
                }
            }
            when (openSections) {
                0 -> emptyList()
                1 -> singleOpen!!
                else -> ArrayList<ThreadSummary>(totalSize).also { out ->
                    for (i in displaySections.indices) {
                        val section = displaySections[i]
                        if ((forceExpanded || section.title in expanded) && section.threads.isNotEmpty()) {
                            out.addAll(section.threads)
                        }
                    }
                }
            }
        }
    }
    val selectableIdSet = remember(visibleThreads, multiMachineMode) {
        if (multiMachineMode) emptySet() else collectBulkSelectableThreadIdSet(visibleThreads)
    }
    val canBulkSelect = !multiMachineMode &&
        slice.connection == ConnectionStatus.Connected &&
        slice.canWriteThreads &&
        slice.environment != null &&
        selectableIdSet.isNotEmpty()
    var bulkSelection by remember(envId) {
        mutableStateOf(
            if (initialSelection.isEmpty()) BulkSelectionState()
            else BulkSelectionState(active = true, selectedIds = initialSelection.toSet()),
        )
    }
    LaunchedEffect(selectableIdSet, canBulkSelect) {
        val reconciled = bulkSelection.reconcile(selectableIdSet, canBulkSelect)
        if (reconciled != bulkSelection) bulkSelection = reconciled
    }
    val listInteractable = isTabletChrome || selection.value == null
    PlatformBackHandler(enabled = listInteractable && bulkSelection.active) { bulkSelection = bulkSelection.exit() }
    PlatformBackHandler(
        enabled = listInteractable && !bulkSelection.active && !desktopSidebar && (searching || query.isNotEmpty()),
    ) {
        query = ""
        searching = false
    }
    val selectedThreads = remember(visibleThreads, bulkSelection.selectedIds) {
        if (bulkSelection.selectedIds.isEmpty()) emptyList()
        else visibleThreads.filter { it.id in bulkSelection.selectedIds }
    }
    val allSelected = selectableIdSet.isNotEmpty() && selectableIdSet.all { it in bulkSelection.selectedIds }
    val bulk = remember(selectedThreads) { com.tajchert.trefoil.ui.bulkSelection(selectedThreads) }
    val writable = slice.canWriteThreads && slice.connection == ConnectionStatus.Connected && !slice.busy
    val groupsWritable = writable && slice.threadGroupsEnabled
    var bulkSnoozing by rememberSaveable(envId) { mutableStateOf(false) }
    var addingToGroup by rememberSaveable(envId) { mutableStateOf(false) }
    var renamingGroup by rememberSaveable(envId) { mutableStateOf<String?>(null) }
    var ungrouping by rememberSaveable(envId) { mutableStateOf<String?>(null) }
    var snoozingGroup by rememberSaveable(envId) { mutableStateOf(emptyList<String>()) }
    var snoozingGroupId by rememberSaveable(envId) { mutableStateOf("") }
    var snoozeBlocked by rememberSaveable(envId) { mutableStateOf<String?>(null) }
    val latestOnWrite = rememberUpdatedState(onWrite)
    fun dispatchWrites(writes: List<ThreadWrite>) {
        bulkSelection = bulkSelection.exit()
        if (writes.isEmpty()) return
        val writer = latestOnWrite.value
        if (writer != null) {
            writer(writes)
        } else {
            writes.forEach { w ->
                if (w is ThreadWrite.Action) onAction(w.target, w.action, w.value)
            }
        }
    }
    // Creating a thread depends on the shell; users can choose any working directory even before any project exists.
    val canCreate = slice.canLaunchThreads && slice.hasModels
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val compactHeight = LocalCompactHeight.current
    val sectionOutlines = if (multiMachineMode) {
        emptyMap()
    } else {
        remember(displaySections, derivedCache) {
            derivedCache.sectionOutlines(displaySections) {
                buildMap(displaySections.size) {
                    for (section in displaySections) {
                        if (section.threads.isNotEmpty()) {
                            put(section.title, threadGroupRows(section.threads))
                        }
                    }
                }
            }
        }
    }
    val sectionGroupMembersById = if (multiMachineMode) {
        emptyMap()
    } else {
        remember(displaySections, derivedCache) {
            derivedCache.sectionGroupMembers(displaySections) {
                buildMap<String, Map<String, List<ThreadSummary>>>(displaySections.size) {
                    for (section in displaySections) {
                        if (section.threads.isEmpty()) continue
                        var grouped: HashMap<String, ArrayList<ThreadSummary>>? = null
                        for (thread in section.threads) {
                            val gid = thread.group?.id ?: continue
                            val map = grouped ?: HashMap<String, ArrayList<ThreadSummary>>().also { grouped = it }
                            map.getOrPut(gid) { ArrayList() }.add(thread)
                        }
                        grouped?.let { put(section.title, it) }
                    }
                }
            }
        }
    }
    val multiRecentUnreadKeys = remember(multiModel?.sections, readUi.readWatermarks, fixedClock) {
        val recent = multiModel?.sections?.firstOrNull { it.title == "Recent" } ?: return@remember emptySet<String>()
        val now = fixedClock ?: System.currentTimeMillis()
        recent.entries
            .filter { isThreadUnreadInRecent(it.environmentId, it.thread, readUi.readWatermarks, now) }
            .mapTo(HashSet()) { it.stableKey }
    }
    val multiRecentFloorMillis = remember(multiModel?.sections) {
        val entries = multiModel?.sections?.firstOrNull { it.title == "Recent" }?.entries.orEmpty()
        var maxTs = 0L
        for (i in entries.indices) {
            val ts = threadRecentSortMillis(entries[i].thread)
            if (ts > maxTs) maxTs = ts
        }
        maxTs
    }
    val multiDisplaySections = remember(multiModel?.sections, multiRecentUnreadKeys, readUi.recentPromotions, isChinese, derivedCache) {
        derivedCache.multiDisplaySections(multiModel?.sections, multiRecentUnreadKeys, readUi.recentPromotions, isChinese) {
            val secs = multiModel?.sections ?: return@multiDisplaySections emptyList<ScopedThreadSection>()
            splitUnreadFromScopedSections(secs, multiRecentUnreadKeys, readUi.recentPromotions)
        }
    }
    val archivedShelfOpen = "Archived" in expanded
    val archivedProjectsMap = remember(projects, slice.archived.projects) {
        if (slice.archived.projects.isEmpty()) projects
        else projects + slice.archived.projects.associateBy { it.id }
    }
    val singleArchivedThreads = remember(archivedShelfOpen, slice.archived.threads, projectId, trimmedQuery, archivedProjectsMap) {
        if (!archivedShelfOpen) emptyList()
        else slice.archived.threads.filter { thread ->
            thread.deletedAt == null &&
                !(thread.parentThreadId != null && (thread.relationshipToParent == "subagent" || thread.sideChat)) &&
                (projectId == null || thread.projectId == projectId) &&
                (trimmedQuery.isEmpty() ||
                    thread.title.contains(trimmedQuery, ignoreCase = true) ||
                    thread.latestMessage.contains(trimmedQuery, ignoreCase = true) ||
                    archivedProjectsMap[thread.projectId]?.title?.contains(trimmedQuery, ignoreCase = true) == true ||
                    thread.branch?.contains(trimmedQuery, ignoreCase = true) == true)
        }.distinctBy { it.id }
    }
    val singleArchivedCount = remember(archivedShelfOpen, singleArchivedThreads, slice.archived.threads, projectId, trimmedQuery, archivedProjectsMap) {
        if (archivedShelfOpen) singleArchivedThreads.size
        else if (slice.archived.threads.isEmpty()) 0
        else {
            val seen = HashSet<String>(slice.archived.threads.size)
            var count = 0
            for (thread in slice.archived.threads) {
                if (thread.deletedAt != null) continue
                if (thread.parentThreadId != null && (thread.relationshipToParent == "subagent" || thread.sideChat)) continue
                if (projectId != null && thread.projectId != projectId) continue
                if (trimmedQuery.isNotEmpty() &&
                    !thread.title.contains(trimmedQuery, ignoreCase = true) &&
                    !thread.latestMessage.contains(trimmedQuery, ignoreCase = true) &&
                    archivedProjectsMap[thread.projectId]?.title?.contains(trimmedQuery, ignoreCase = true) != true &&
                    thread.branch?.contains(trimmedQuery, ignoreCase = true) != true
                ) continue
                if (seen.add(thread.id)) count++
            }
            count
        }
    }
    val showSingleOnDemandArchived = !multiMachineMode &&
        filter == ThreadFilter.All &&
        slice.environment != null &&
        slice.connection == ConnectionStatus.Connected &&
        slice.shellLoaded &&
        displaySections.none { it.title == "Archived" }
    val multiArchivedEntries = remember(
        multiMachineMode,
        archivedShelfOpen,
        effectiveScopeIds,
        envId,
        slice.environment,
        slice.archived,
        slice.projects,
        slice.rowProviders,
        inboxUi.aggregation.snapshots,
        scopedProjectKey,
        trimmedQuery,
    ) {
        if (!multiMachineMode || !archivedShelfOpen) emptyList()
        else {
            val out = ArrayList<ScopedThreadEntry>()
            val seenMachines = HashSet<String>()
            fun append(
                machineId: String,
                machineName: String,
                isCurrent: Boolean,
                isSsh: Boolean,
                syncState: InboxMachineSyncState,
                threads: List<ThreadSummary>,
                machineProjects: List<Project>,
                machineProviders: List<ProviderInstance>,
            ) {
                if (!seenMachines.add(machineId)) return
                val projMap = machineProjects.associateBy { it.id }
                val seenIds = HashSet<String>(threads.size)
                for (thread in threads) {
                    if (thread.deletedAt != null || !seenIds.add(thread.id)) continue
                    if (thread.parentThreadId != null && (thread.relationshipToParent == "subagent" || thread.sideChat)) continue
                    if (scopedProjectKey != null && scopedKey(machineId, thread.projectId) != scopedProjectKey) continue
                    val proj = projMap[thread.projectId]
                    if (trimmedQuery.isNotEmpty() &&
                        !thread.title.contains(trimmedQuery, ignoreCase = true) &&
                        !thread.latestMessage.contains(trimmedQuery, ignoreCase = true) &&
                        proj?.title?.contains(trimmedQuery, ignoreCase = true) != true &&
                        thread.branch?.contains(trimmedQuery, ignoreCase = true) != true &&
                        !machineName.contains(trimmedQuery, ignoreCase = true)
                    ) continue
                    out += ScopedThreadEntry(
                        environmentId = machineId,
                        environmentName = machineName,
                        isCurrentMachine = isCurrent,
                        isSsh = isSsh,
                        syncState = syncState,
                        thread = if (thread.archived) thread else thread.copy(archived = true),
                        project = proj,
                        providers = machineProviders,
                    )
                }
            }
            if (envId != null && envId in effectiveScopeIds) {
                val env = slice.environment
                append(
                    machineId = envId,
                    machineName = env?.name ?: envId,
                    isCurrent = true,
                    isSsh = env?.ssh != null,
                    syncState = if (slice.connection == ConnectionStatus.Connected && (slice.shellLive || slice.shellLoaded)) InboxMachineSyncState.Live else InboxMachineSyncState.Cached,
                    threads = slice.archived.threads,
                    machineProjects = (slice.projects + slice.archived.projects).distinctBy { it.id },
                    machineProviders = slice.rowProviders,
                )
            }
            for (snap in inboxUi.aggregation.snapshots) {
                if (snap.environmentId !in effectiveScopeIds || snap.environmentId in seenMachines) continue
                append(
                    machineId = snap.environmentId,
                    machineName = snap.environmentName,
                    isCurrent = false,
                    isSsh = snap.isSsh,
                    syncState = if (snap.isLive) InboxMachineSyncState.Live else InboxMachineSyncState.Cached,
                    threads = snap.archivedThreads,
                    machineProjects = (snap.projects + snap.archivedProjects).distinctBy { it.id },
                    machineProviders = cachedStableProvidersForChrome(snap.environmentId, snap.providers),
                )
            }
            out.sortedWith(
                compareByDescending<ScopedThreadEntry> {
                    it.thread.archivedAt ?: it.thread.updatedAt ?: it.thread.createdAt ?: ""
                }.thenBy { it.stableKey },
            )
        }
    }
    val showMultiOnDemandArchived = multiMachineMode &&
        filter == ThreadFilter.All &&
        multiModel != null &&
        multiDisplaySections.none { it.title == "Archived" }
    val multiArchivedLoading = multiMachineMode && (
        (envId != null && envId in effectiveScopeIds && slice.archived.status == ArchivedLoadStatus.Loading) ||
            inboxUi.aggregation.snapshots.any { it.environmentId in effectiveScopeIds && it.archivedStatus == ArchivedLoadStatus.Loading }
        )
    val multiArchivedAnyLoaded = multiMachineMode && (
        (envId != null && envId in effectiveScopeIds && slice.archived.status == ArchivedLoadStatus.Loaded) ||
            inboxUi.aggregation.snapshots.any { it.environmentId in effectiveScopeIds && it.archivedStatus == ArchivedLoadStatus.Loaded }
        )
    val multiArchivedAnyIdle = multiMachineMode && (
        (envId != null && envId in effectiveScopeIds && slice.connection == ConnectionStatus.Connected && slice.shellLoaded && slice.archived.status == ArchivedLoadStatus.Idle) ||
            inboxUi.aggregation.snapshots.any { it.environmentId in effectiveScopeIds && it.isLive && it.archivedStatus == ArchivedLoadStatus.Idle }
        )
    LaunchedEffect(showSingleOnDemandArchived, archivedShelfOpen, slice.archived.status) {
        if (showSingleOnDemandArchived && archivedShelfOpen && slice.archived.status == ArchivedLoadStatus.Idle) {
            onLoadArchived(false, false)
        }
    }
    LaunchedEffect(showMultiOnDemandArchived, archivedShelfOpen, multiArchivedAnyIdle) {
        if (showMultiOnDemandArchived && archivedShelfOpen && multiArchivedAnyIdle) {
            onLoadArchived(false, true)
        }
    }

    val multiSectionOutlines = remember(multiDisplaySections, derivedCache) {
        derivedCache.multiSectionOutlines(multiDisplaySections) {
            buildMap(multiDisplaySections.size) {
                for (sec in multiDisplaySections) {
                    if (sec.entries.isNotEmpty()) {
                        put(sec.title, scopedThreadGroupRows(sec.entries))
                    }
                }
            }
        }
    }
    var editingGroup by remember(envId) { mutableStateOf<ThreadGroupRow?>(null) }
    val onUpdateGroup = shell?.onUpdateThreadGroup
    val hasActiveSpinner = remember(visibleThreads, slice.connection, multiModel) {
        if (multiModel != null) {
            multiModel.sections.any { sec ->
                sec.entries.any { entry ->
                    val conn = if (entry.isCurrentMachine) slice.connection else ConnectionStatus.Connected
                    val mark = threadRowMark(entry.thread, conn)
                    mark == RowMark.Working || mark == RowMark.Waiting
                }
            }
        } else {
            visibleThreads.any { thread ->
                val mark = threadRowMark(thread, slice.connection)
                mark == RowMark.Working || mark == RowMark.Waiting
            }
        }
    }
    val sharedSpinnerAngle = rememberSharedWorkingSpinnerAngle(hasActiveSpinner)
    val activeSecondDeadlineMillis = remember(
        visibleThreads,
        multiDisplaySections,
        expanded,
        forceExpanded,
        slice.connection,
        fixedClock,
        snoozeTick,
        derivedCache,
    ) {
        if (fixedClock != null) return@remember 0L
        val now = System.currentTimeMillis()
        derivedCache.activeSecondDeadlineMillis(
            visibleThreads = visibleThreads,
            multiDisplaySections = multiDisplaySections,
            expanded = expanded,
            forceExpanded = forceExpanded,
            connection = slice.connection,
            fixedClock = fixedClock,
            snoozeTick = snoozeTick,
            nowMillis = now,
        ) {
            var maxDeadline = 0L
            fun inspect(environmentId: String?, thread: ThreadSummary, connection: ConnectionStatus) {
                val kind = threadIndicator(thread, connection).kind
                if (kind != "working" && kind != "waiting") return
                val anchor = if (kind == "working") {
                    if (thread.activityRunStartedAtPresent) {
                        derivedCache.parseEpoch(thread.activityRunStartedAt)
                    } else if (thread.latestRunCompletedAt == null && thread.latestRunId != null && thread.latestRunId == thread.activeRunId) {
                        derivedCache.parseEpoch(thread.latestRunStartedAt) ?: derivedCache.parseEpoch(thread.latestRunRequestedAt)
                    } else {
                        null
                    }
                } else {
                    derivedCache.parseEpoch(thread.latestRunCompletedAt)
                }
                if (anchor != null) {
                    val start = liveWorkStarts.localStart(
                        environmentId, thread.id, if (kind == "working") thread.activeRunId else null, anchor, now,
                    )
                    val deadline = start + 60_000L
                    if (deadline > now && deadline > maxDeadline) {
                        maxDeadline = deadline
                    }
                }
            }
            if (multiDisplaySections.isNotEmpty()) {
                for (sec in multiDisplaySections) {
                    if (!forceExpanded && sec.title !in expanded) continue
                    for (entry in sec.entries) {
                        val conn = if (entry.isCurrentMachine) slice.connection else ConnectionStatus.Connected
                        inspect(entry.environmentId, entry.thread, conn)
                    }
                }
            } else {
                for (thread in visibleThreads) {
                    inspect(slice.environment?.id, thread, slice.connection)
                }
            }
            maxDeadline
        }
    }
    val hasActiveSecondClock = fixedClock == null && activeSecondDeadlineMillis > 0L
    val sharedSecondClock = remember(hasActiveSecondClock) {
        if (hasActiveSecondClock) mutableLongStateOf(System.currentTimeMillis()) else null
    }
    PlatformForegroundEffect(activeSecondDeadlineMillis, fixedClock) {
        val clock = sharedSecondClock ?: return@PlatformForegroundEffect
        if (fixedClock != null || activeSecondDeadlineMillis <= 0L) return@PlatformForegroundEffect
        while (coroutineContext.isActive) {
            val current = System.currentTimeMillis()
            clock.longValue = current
            if (current >= activeSecondDeadlineMillis) break
            delay((1_000L - Math.floorMod(current, 1_000L)).coerceAtLeast(1L))
        }
    }
    val rowEnv = remember(
        envId,
        slice.connection,
        slice.canWriteThreads,
        slice.busy,
        slice.threadActionsConfigured,
        slice.rowProviders,
        slice.sidebarThreadGroupTint,
    ) {
        slice.toThreadRowEnv()
    }
    val pressureNoteByThreadId: Map<String, String> = remember(slice.connection, slice.hostPressure) {
        val pressure = slice.hostPressure
        if (slice.connection != ConnectionStatus.Connected || pressure == null) {
            emptyMap()
        } else if (pressure.memory != HostPressureLevel.Severe && pressure.cpu != HostPressureLevel.Severe) {
            emptyMap()
        } else if (pressure.heaviestAgents.isEmpty()) {
            emptyMap()
        } else {
            buildMap(pressure.heaviestAgents.size) {
                for (agent in pressure.heaviestAgents) {
                    val tid = agent.threadId ?: continue
                    if (tid !in this) {
                        put(tid, hostPressureThreadNote(pressure, agent))
                    }
                }
            }
        }
    }
    // A merged row has no swipe actions. Its menu reads the current permissions when opened
    // and only a group heading needs write access in its visible content.
    val scopedRowEnv = remember(rowEnv, desktopSidebar, multiMachineMode) {
        if (desktopSidebar && multiMachineMode) {
            rowEnv.copy(canWriteThreads = false, busy = false, threadActionsConfigured = false, hostPressure = null)
        } else rowEnv
    }
    val multiRowEnvs = remember(multiDisplaySections, scopedRowEnv, slice.sidebarThreadGroupTint) {
        if (multiDisplaySections.isEmpty()) emptyMap()
        else {
            val map = HashMap<String, ThreadRowEnv>()
            for (sec in multiDisplaySections) {
                for (entry in sec.entries) {
                    if (entry.environmentId in map) continue
                    map[entry.environmentId] = if (entry.isCurrentMachine) {
                        scopedRowEnv
                    } else {
                        val entryConnection = when (entry.syncState) {
                            InboxMachineSyncState.Live, InboxMachineSyncState.Synced -> ConnectionStatus.Connected
                            InboxMachineSyncState.Refreshing -> ConnectionStatus.Connecting
                            InboxMachineSyncState.Cached, InboxMachineSyncState.Error -> ConnectionStatus.Disconnected
                        }
                        ThreadRowEnv(
                            environmentId = entry.environmentId,
                            connection = entryConnection,
                            canWriteThreads = false,
                            busy = false,
                            threadActionsConfigured = false,
                            providers = entry.providers,
                            sidebarThreadGroupTint = slice.sidebarThreadGroupTint,
                            hostPressure = null,
                        )
                    }
                }
            }
            map
        }
    }
    val multiArchivedRowEnvs = remember(archivedShelfOpen, multiArchivedEntries, scopedRowEnv, slice.sidebarThreadGroupTint) {
        if (!archivedShelfOpen || multiArchivedEntries.isEmpty()) emptyMap()
        else {
            val map = HashMap<String, ThreadRowEnv>()
            for (entry in multiArchivedEntries) {
                if (entry.environmentId in map) continue
                map[entry.environmentId] = if (entry.isCurrentMachine) {
                    scopedRowEnv
                } else {
                    val entryConnection = if (entry.syncState == InboxMachineSyncState.Live) ConnectionStatus.Connected else ConnectionStatus.Disconnected
                    ThreadRowEnv(
                        environmentId = entry.environmentId,
                        connection = entryConnection,
                        canWriteThreads = false,
                        busy = false,
                        threadActionsConfigured = false,
                        providers = entry.providers,
                        sidebarThreadGroupTint = slice.sidebarThreadGroupTint,
                        hostPressure = null,
                    )
                }
            }
            map
        }
    }
    val latestForceExpanded = rememberUpdatedState(forceExpanded)
    val onToggleSection: (String) -> Unit = remember(listStateKey) {
        { title: String ->
            if (!latestForceExpanded.value) {
                expanded = if (title in expanded) expanded - title else expanded + title
            }
        }
    }
    val latestBulkSelection = rememberUpdatedState(bulkSelection)
    val latestSelectableIdSet = rememberUpdatedState(selectableIdSet)
    val latestSelect = rememberUpdatedState(select)
    val latestQuery = rememberUpdatedState(query)
    val latestRememberSearch = rememberUpdatedState(rememberSearch)
    val latestReadUi = rememberUpdatedState(readUi)
    val latestEnvId = rememberUpdatedState(envId)
    val latestRecentUnreadIds = rememberUpdatedState(recentUnreadIds)
    val latestSingleRecentFloor = rememberUpdatedState(singleRecentFloorMillis)
    val latestExpanded = rememberUpdatedState(expanded)
    val latestOnToggleSection = rememberUpdatedState(onToggleSection)
    val latestAnimationsOff = rememberUpdatedState(animationsOff)
    val latestOnAction = rememberUpdatedState(onAction)
    val latestOnUpdateGroup = rememberUpdatedState(onUpdateGroup)
    val latestMultiRecentUnreadKeys = rememberUpdatedState(multiRecentUnreadKeys)
    val latestMultiRecentFloor = rememberUpdatedState(multiRecentFloorMillis)
    val latestInboxUi = rememberUpdatedState(inboxUi)
    val latestSliceThreads = rememberUpdatedState(slice.threads)
    val stableDispatchWrites: (List<ThreadWrite>) -> Unit = remember {
        { writes ->
            bulkSelection = latestBulkSelection.value.exit()
            if (writes.isNotEmpty()) {
                val writer = latestOnWrite.value
                if (writer != null) {
                    writer(writes)
                } else {
                    writes.forEach { w ->
                        if (w is ThreadWrite.Action) latestOnAction.value(w.target, w.action, w.value)
                    }
                }
            }
        }
    }
    var movedFromUnreadKey by remember { mutableStateOf<String?>(null) }
    var movedFromUnreadNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(movedFromUnreadKey, movedFromUnreadNonce) {
        if (movedFromUnreadKey != null) {
            delay(680L)
            movedFromUnreadKey = null
        }
    }
    val latestExitsOnSelect = rememberUpdatedState(exitsOnSelect)
    val exitReadScope = rememberCoroutineScope()
    val pendingExitReadRef = remember { arrayOfNulls<PendingExitReadAction>(1) }
    val flushPendingExitRead: () -> Unit = remember {
        {
            val pending = pendingExitReadRef[0]
            if (pending != null) {
                pendingExitReadRef[0] = null
                if (pending.unread) {
                    latestReadUi.value.onPromoteUnreadToRecent(
                        pending.envId,
                        pending.thread.id,
                        threadReadMarkTimestamp(pending.thread),
                        pending.floorMillis,
                    )
                } else {
                    latestReadUi.value.onMarkRead(
                        pending.envId,
                        pending.thread.id,
                        threadReadMarkTimestamp(pending.thread),
                    )
                }
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { flushPendingExitRead() }
    }
    fun promoteUnreadEntry(targetEnvId: String, thread: ThreadSummary, floorMillis: Long) {
        if ("Recent" !in latestExpanded.value) {
            latestOnToggleSection.value("Recent")
        }
        if (!latestAnimationsOff.value) {
            movedFromUnreadKey = threadReadKey(targetEnvId, thread.id)
            movedFromUnreadNonce++
        }
        latestReadUi.value.onPromoteUnreadToRecent(targetEnvId, thread.id, threadReadMarkTimestamp(thread), floorMillis)
    }
    val onRowClick = remember {
        { thread: ThreadSummary ->
            val currentBulk = latestBulkSelection.value
            if (currentBulk.active) {
                bulkSelection = currentBulk.toggle(thread.id, latestSelectableIdSet.value)
            } else if (latestExitsOnSelect.value) {
                // Single-pane exit: defer unread promotion / read watermark write until the list leaves
                // composition (or past the push spring) so frame 0 never re-sorts or jumps rows mid-slide.
                val currentEnvId = latestEnvId.value
                if (currentEnvId != null) {
                    val isUnread = thread.id in latestRecentUnreadIds.value
                    pendingExitReadRef[0] = PendingExitReadAction(
                        envId = currentEnvId,
                        thread = thread,
                        unread = isUnread,
                        floorMillis = latestSingleRecentFloor.value,
                    )
                    exitReadScope.launch {
                        delay(380L)
                        flushPendingExitRead()
                    }
                }
                latestRememberSearch.value(latestQuery.value)
                latestSelect.value(thread.id)
            } else {
                val currentEnvId = latestEnvId.value
                if (currentEnvId != null) {
                    if (thread.id in latestRecentUnreadIds.value) {
                        promoteUnreadEntry(currentEnvId, thread, latestSingleRecentFloor.value)
                    } else {
                        latestReadUi.value.onMarkRead(currentEnvId, thread.id, threadReadMarkTimestamp(thread))
                    }
                }
                latestRememberSearch.value(latestQuery.value)
                latestSelect.value(thread.id)
            }
        }
    }
    val onRowMarkRead = remember {
        { thread: ThreadSummary ->
            val currentEnvId = latestEnvId.value
            if (currentEnvId != null) {
                if (thread.id in latestRecentUnreadIds.value) {
                    promoteUnreadEntry(currentEnvId, thread, latestSingleRecentFloor.value)
                } else {
                    latestReadUi.value.onMarkRead(currentEnvId, thread.id, threadReadMarkTimestamp(thread))
                }
            }
        }
    }
    val onMultiRowClick = remember {
        { targetEnvId: String?, thread: ThreadSummary ->
            if (targetEnvId != null) {
                val key = scopedKey(targetEnvId, thread.id)
                if (latestExitsOnSelect.value) {
                    val isUnread = key in latestMultiRecentUnreadKeys.value
                    pendingExitReadRef[0] = PendingExitReadAction(
                        envId = targetEnvId,
                        thread = thread,
                        unread = isUnread,
                        floorMillis = latestMultiRecentFloor.value,
                    )
                    exitReadScope.launch {
                        delay(380L)
                        flushPendingExitRead()
                    }
                } else if (key in latestMultiRecentUnreadKeys.value) {
                    promoteUnreadEntry(targetEnvId, thread, latestMultiRecentFloor.value)
                } else {
                    latestReadUi.value.onMarkRead(targetEnvId, thread.id, threadReadMarkTimestamp(thread))
                }
                if (targetEnvId == latestEnvId.value) {
                    latestRememberSearch.value(latestQuery.value)
                    latestSelect.value(thread.id)
                } else {
                    latestInboxUi.value.onOpenEntry(targetEnvId, thread.id)
                }
            }
        }
    }
    val onMultiRowMarkRead = remember {
        { targetEnvId: String?, thread: ThreadSummary ->
            if (targetEnvId != null) {
                val key = scopedKey(targetEnvId, thread.id)
                if (key in latestMultiRecentUnreadKeys.value) {
                    promoteUnreadEntry(targetEnvId, thread, latestMultiRecentFloor.value)
                } else {
                    latestReadUi.value.onMarkRead(targetEnvId, thread.id, threadReadMarkTimestamp(thread))
                }
            }
        }
    }
    val onMultiArchivedRowClick = remember {
        { targetEnvId: String?, thread: ThreadSummary ->
            if (targetEnvId != null) {
                if (targetEnvId == latestEnvId.value) {
                    latestRememberSearch.value(latestQuery.value)
                latestSelect.value(thread.id)
                } else {
                    latestInboxUi.value.onOpenEntry(targetEnvId, thread.id)
                }
            }
        }
    }
    val noOpThreadSelect = remember { { _: ThreadSummary -> } }
    val onRowAction = remember {
        { target: ThreadTarget, action: ThreadAction, value: String? ->
            // Guard against cross-machine write misrouting: only forward actions for the active primary environment.
            val currentEnvId = latestEnvId.value
            if (currentEnvId != null && target.environmentId == currentEnvId) {
                latestOnAction.value(target, action, value)
            }
        }
    }
    val onRowEditGroup = remember(envId) {
        { group: ThreadGroupRow ->
            if (latestOnUpdateGroup.value != null) {
                editingGroup = group
            }
        }
    }
    val itemFadeInSpec = remember(animationsOff) {
        if (animationsOff) null else tween<Float>(durationMillis = 150, easing = ComposerEmphasizedDecelerate)
    }
    val itemFadeOutSpec = remember(animationsOff) {
        if (animationsOff) null else tween<Float>(durationMillis = 110, easing = ComposerEmphasizedAccelerate)
    }
    val filterEpochKey = remember(listStateKey, filter, projectId, scopedProjectKey, effectiveScopeIds, groupByProjectFolder) { Any() }
    var settledFilterEpochKey by remember { mutableStateOf(filterEpochKey) }
    LaunchedEffect(filterEpochKey) {
        if (settledFilterEpochKey !== filterEpochKey) {
            withFrameNanos { }
            withFrameNanos { }
            settledFilterEpochKey = filterEpochKey
        }
    }
    val suppressPlacementSpring = settledFilterEpochKey !== filterEpochKey
    val itemPlacementSpec = remember(animationsOff, suppressPlacementSpring) {
        if (animationsOff || suppressPlacementSpring) null else TfMotion.TelegramListPlacementSpring
    }
    // A rail beside the list already has the New action, so the list shows neither a FAB nor a button.
    val railBeside = chrome.railPresent
    val singleSyncing = multiModel == null && threadListSyncing(slice, isRefreshing)
    val singleSyncShortLabel = if (singleSyncing) threadListSyncShortLabel(slice) else null
    CompositionLocalProvider(
        LocalThreadRowStyles provides rememberThreadRowStyles(),
        LocalSharedWorkingSpinnerAngle provides sharedSpinnerAngle,
        LocalSharedSecondClock provides sharedSecondClock,
    ) {
    Column(Modifier.fillMaxSize().background(c.screenBg)) {
        AnimatedContent(
            targetState = bulkSelection.active,
            transitionSpec = {
                if (animationsOff) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)) togetherWith
                        fadeOut(tween(110, easing = ComposerEmphasizedAccelerate))
                }
            },
            label = "threadListHeader",
        ) { selectionActive ->
            if (selectionActive) {
                ThreadSelectionHeader(
                    count = selectedThreads.size,
                    allSelected = allSelected,
                    compactHeight = compactHeight,
                    onClose = { bulkSelection = bulkSelection.exit() },
                    onToggleAll = { bulkSelection = bulkSelection.toggleSelectAll(selectableIdSet) },
                ) {
                    SelectionMore(
                        state = readMenuState(),
                        chosen = selectedThreads,
                        groupsWritable = groupsWritable,
                        onAction = { target, action, value ->
                            bulkSelection = bulkSelection.exit()
                            onAction(target, action, value)
                        },
                        onAddToGroup = { addingToGroup = true },
                        onRemoveFromGroup = { dispatchWrites(leaveThreadGroupWrites(envId.orEmpty(), selectedThreads)) },
                    )
                }
            } else if (desktopSidebar) {
                DesktopThreadListChrome(
                    slice = slice,
                    shell = shell,
                    chrome = chrome,
                    compactHeight = compactHeight,
                    query = query,
                    onQuery = { query = it },
                    searchFocus = searchFocus,
                    filter = filter,
                    counts = displayCounts,
                    projects = slice.projects,
                    project = projects[projectId],
                    onFilter = { filter = it },
                    onProject = { projectId = it },
                    scopedProjects = multiModel?.projects,
                    selectedScopedProjectKey = scopedProjectKey,
                    onScopedProject = if (multiModel != null) ({ scopedProjectKey = it }) else null,
                    scopePickerExpanded = scopePickerOpen,
                    onScopePickerExpandedChange = { scopePickerOpen = it },
                    onStartSelection = if (canBulkSelect) ({ bulkSelection = bulkSelection.enter() }) else null,
                    onResetToSingleMachine = if (multiModel != null) ({
                        val onlyCurrent = envId?.let(::setOf).orEmpty()
                        inboxUi.onSetScopedMachines(onlyCurrent)
                        scopedProjectKey = null
                    }) else null,
                    singleSyncing = singleSyncing,
                    singleSyncShortLabel = singleSyncShortLabel,
                    canCreate = canCreate,
                    onCreate = create,
                    groupByProjectFolder = groupByProjectFolder,
                    onToggleGroupByProjectFolder = { groupByProjectFolder = !groupByProjectFolder },
                )
            } else {
                ThreadListHeader(
                    slice,
                    shell,
                    onSearch = { if (searching || query.isNotEmpty()) { rememberSearch(query); searching = false; query = "" } else searching = true },
                    chrome = chrome,
                    compactHeight = compactHeight,
                    onStartSelection = if (canBulkSelect) ({ bulkSelection = bulkSelection.enter() }) else null,
                    scopePickerExpanded = scopePickerOpen,
                    onScopePickerExpandedChange = { scopePickerOpen = it },
                    singleSyncing = singleSyncing,
                    singleSyncShortLabel = singleSyncShortLabel,
                )
            }
        }
        banner()
        if (!desktopSidebar) {
            AnimatedVisibility(
                visible = searching || query.isNotEmpty(),
                enter = if (animationsOff) EnterTransition.None
                else expandVertically(
                    animationSpec = TfMotion.SpatialIntSizeSpring,
                    expandFrom = Alignment.Top,
                ) + fadeIn(tween(160)),
                exit = if (animationsOff) ExitTransition.None
                else shrinkVertically(
                    animationSpec = tween(140, easing = ComposerEmphasizedAccelerate),
                    shrinkTowards = Alignment.Top,
                ) + fadeOut(tween(110, easing = ComposerEmphasizedAccelerate)),
            ) {
                Box(Modifier.focusRequester(searchFocus).focusGroup()) {
                    ThreadSearchField(query, { query = it }, onSubmit = { rememberSearch(query) }) {
                        rememberSearch(query)
                        query = ""
                        searching = false
                    }
                }
            }
            if (!bulkSelection.active) {
                ThreadFilterChips(
                    filter = filter,
                    counts = displayCounts,
                    projects = slice.projects,
                    project = projects[projectId],
                    onFilter = { filter = it },
                    onProject = { projectId = it },
                    tabletChrome = isTabletChrome,
                    groupByProjectFolder = groupByProjectFolder,
                    onToggleGroupByProjectFolder = if (isTabletChrome) ({ groupByProjectFolder = !groupByProjectFolder }) else null,
                    scopedProjects = multiModel?.projects,
                    selectedScopedProjectKey = scopedProjectKey,
                    onScopedProject = if (multiModel != null) ({ scopedProjectKey = it }) else null,
                )
            }
        }
        if (bulkSelection.active) {
            ThreadSelectionActions(
                selection = bulk,
                writable = writable,
                configured = writable && slice.threadActionsConfigured,
                onSettle = {
                    val currentEnvId = envId.orEmpty()
                    if (bulk.unsettles) dispatchWrites(threadActionWrites(currentEnvId, bulk.unsettle, ThreadAction.Unsettle))
                    else dispatchWrites(threadActionWrites(currentEnvId, bulk.settle, ThreadAction.Settle))
                },
                onSnooze = {
                    if (bulk.wakes) dispatchWrites(threadActionWrites(envId.orEmpty(), bulk.wake, ThreadAction.Wake))
                    else bulkSnoozing = true
                },
            )
        }
        if (multiModel != null) {
            val currentMachineShortLabel = threadListSyncShortLabel(slice)
            if (!desktopSidebar) {
                MultiMachineScopeStrip(
                    machines = multiModel.scopedMachines,
                    onRefreshMachine = inboxUi.onRefreshMachine,
                    onOpenPicker = { scopePickerOpen = true },
                    onResetToCurrent = {
                        val onlyCurrent = envId?.let(::setOf).orEmpty()
                        inboxUi.onSetScopedMachines(onlyCurrent)
                        scopedProjectKey = null
                    },
                    tabletChrome = isTabletChrome,
                    currentSyncShortLabel = currentMachineShortLabel,
                )
            } else {
                // A pending open already has a spinner on the clicked row. Inserting a second
                // indicator above the list would shift the whole viewport during the handshake.
                val openingMachine = inboxUi.openingEnvironmentId.takeIf { inboxUi.openingThreadId != null }
                val stripMachines = remember(multiModel.scopedMachines, openingMachine) {
                    if (openingMachine == null) multiModel.scopedMachines
                    else multiModel.scopedMachines.filterNot { it.environmentId == openingMachine }
                }
                DesktopSyncingMachinesStrip(
                    machines = stripMachines,
                    onRefreshMachine = inboxUi.onRefreshMachine,
                    onOpenPicker = { scopePickerOpen = true },
                    currentSyncShortLabel = currentMachineShortLabel,
                )
            }
            inboxUi.openError?.let { err ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.red.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, c.red.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = if (isTabletChrome) 8.dp else 12.dp, vertical = 4.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(err, style = TrefoilType.meta, color = c.red, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = inboxUi.onDismissOpenError, modifier = Modifier.size(28.dp)) {
                            Icon(TfIcons.Close, tr("Dismiss", "关闭"), Modifier.size(15.dp), tint = c.red)
                        }
                    }
                }
            }
        }
        // A loaded, empty snapshot is already usable while the live subscription catches up.
        // During a handoff the cache can be empty before the machine sends its first live snapshot.
        val awaitingSnapshot = slice.environment != null && !slice.shellLive && slice.connection in ActiveConnections
        val loading = singleSyncing && slice.threads.isEmpty() && (awaitingSnapshot || !threadListShowsEmpty(slice))
        val pullState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                if (multiModel != null) {
                    onRefresh()
                    inboxUi.onRefreshScoped(effectiveScopeIds)
                } else {
                    onRefresh()
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = pullState,
            indicator = {
                Md3PullToRefreshIndicator(
                    isRefreshing = isRefreshing,
                    state = pullState,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
        ) {
            val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val targetListBottomPadding = when {
                bulkSelection.active -> bottomInset + 16.dp
                else -> bottomInset + if (railBeside) 24.dp else 96.dp
            }
            val listBottomPaddingState = if (animationsOff) {
                rememberUpdatedState(targetListBottomPadding)
            } else {
                animateDpAsState(
                    targetValue = targetListBottomPadding,
                    animationSpec = tween(180, easing = ComposerEmphasizedDecelerate),
                    label = "listBottomPadding",
                )
            }
            val projectTreeMode = isTabletChrome && groupByProjectFolder
            val canEditGroups = onUpdateGroup != null
            val toggleProjectKey: (String) -> Unit = { key ->
                collapsedProjectKeys = if (key in collapsedProjectKeys) collapsedProjectKeys - key else collapsedProjectKeys + key
            }
            // Prefetch a few compact rows using spare frame time. Keep recently passed rows for reversals.
            @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
            val homeList = rememberLazyListState(cacheWindow = remember {
                LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 0.25f)
            })
            val isHomeListScrolling = remember(homeList) { { homeList.isScrollInProgress } }
            val hoverGate = remember(homeList) { ThreadListHoverGate() }
            CompositionLocalProvider(
                LocalThreadListScrolling provides isHomeListScrolling,
                LocalThreadListHoverGate provides hoverGate,
            ) {
            LazyColumn(Modifier.fillMaxSize().trackThreadListHoverGate(hoverGate), state = homeList) {
                if (searching && query.isBlank() && activeRecentQueries.isNotEmpty() && !bulkSelection.active) {
                    item(key = "recent-searches", contentType = "recents") {
                        RecentSearchList(
                            queries = activeRecentQueries,
                            pick = { picked ->
                                query = picked
                                recentSearches?.onPick?.invoke(picked)
                            },
                            clear = clearRecentSearches,
                            onRemove = removeRecentSearch,
                        )
                    }
                }
                if (multiModel != null) {
                    if (multiModel.sections.isEmpty()) {
                        if (multiModel.anyRefreshing && multiModel.totalListedCount == 0) {
                            item(key = "multi-loading", contentType = "loading") { ThreadListLoading() }
                        } else {
                            item(key = "multi-empty", contentType = "empty") {
                                ThreadListEmpty(searching = trimmedQuery.isNotEmpty() || filter != ThreadFilter.All || scopedProjectKey != null)
                            }
                        }
                    }
                    if (projectTreeMode) {
                        val groupedByProject = buildMap<String, MutableList<ScopedThreadEntry>> {
                            for (section in multiDisplaySections) {
                                if (section.title == "Archived" && !forceExpanded) continue
                                for (entry in section.entries) {
                                    getOrPut(entry.scopedProjectKey) { ArrayList() }.add(entry)
                                }
                            }
                        }
                        groupedByProject.forEach { (pKey, entries) ->
                            val first = entries.first()
                            val open = forceExpanded || pKey !in collapsedProjectKeys
                            val dotColor = projectAggregateDotColor(
                                entries = entries,
                                currentConnection = slice.connection,
                                unreadKeys = multiRecentUnreadKeys,
                                c = c,
                            )
                            val folderTitle = first.project?.title?.takeIf { it.isNotBlank() } ?: l10n("Unassigned", "未分组")
                            item(key = "multi-project:$pKey", contentType = "project-folder") {
                                ProjectFolderHeader(
                                    title = folderTitle,
                                    machineSuffix = first.environmentName,
                                    count = entries.size,
                                    open = open,
                                    dot = dotColor,
                                    enabled = !forceExpanded,
                                    onToggle = { toggleProjectKey(pKey) },
                                    onCreate = if (canCreate) create else null,
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = itemFadeInSpec,
                                        placementSpec = itemPlacementSpec,
                                        fadeOutSpec = itemFadeOutSpec,
                                    ),
                                )
                            }
                            if (open) {
                                items(entries, key = { "scoped-proj:${it.stableKey}" }, contentType = { "thread" }) { entry ->
                                    val isCurrent = entry.isCurrentMachine
                                    val entryEnv = multiRowEnvs[entry.environmentId] ?: rowEnv
                                    val rowUnread = entry.stableKey in multiRecentUnreadKeys
                                    val isJustMoved = !animationsOff && movedFromUnreadKey == entry.stableKey
                                    val isSwitching = (desktopSidebar || !isCurrent) &&
                                        inboxUi.openingEnvironmentId == entry.environmentId &&
                                        inboxUi.openingThreadId == entry.thread.id
                                    ThreadRowItem(
                                        env = entryEnv,
                                        thread = entry.thread,
                                        project = entry.project,
                                        minuteClock = sharedMinuteClock,
                                        selected = isCurrent && selection.isSelectedThread(entry.thread.id),
                                        onAction = onRowAction,
                                        readMenuState = readMenuState,
                                        replyDraft = if (isCurrent) replyDraftsByThreadId[entry.thread.id] else null,
                                        tabletChrome = isTabletChrome,
                                        outline = null,
                                        selectionMode = false,
                                        checked = false,
                                        selectable = false,
                                        unread = rowUnread,
                                        inRecentShelf = false,
                                        justMovedToRecent = isJustMoved,
                                        canMarkRead = rowUnread,
                                        onMarkRead = null,
                                        onMarkReadInEnv = onMultiRowMarkRead,
                                        canEditGroup = false,
                                        onEditGroup = null,
                                        machineBadgeName = entry.environmentName,
                                        machineBadgeIsSsh = entry.isSsh,
                                        machineSwitching = isSwitching,
                                        actionsMenuEnabled = isCurrent,
                                        pressureNote = if (isCurrent) pressureNoteByThreadId[entry.thread.id] else null,
                                        modifier = Modifier
                                            .zIndex(if (isJustMoved) 1f else 0f)
                                            .animateItem(
                                                fadeInSpec = itemFadeInSpec,
                                                placementSpec = itemPlacementSpec,
                                                fadeOutSpec = itemFadeOutSpec,
                                            ),
                                        onSelect = noOpThreadSelect,
                                        onSelectInEnv = onMultiRowClick,
                                    )
                                }
                            }
                        }
                    } else multiDisplaySections.forEach { section ->
                        val open = forceExpanded || section.title in expanded
                        val isUnreadSection = section.title == "Unread"
                        val isRecentSection = section.title == "Recent"
                        val sectionUnreadCount = if (isUnreadSection) section.entries.size else 0
                        item(key = "multi-shelf:${section.title}", contentType = "shelf") {
                            val toggle = remember(section.title, onToggleSection) { { onToggleSection(section.title) } }
                            val shelfModifier = Modifier.animateItem(
                                fadeInSpec = itemFadeInSpec,
                                placementSpec = itemPlacementSpec,
                                fadeOutSpec = itemFadeOutSpec,
                            )
                            if (section.folded) {
                                FoldedShelfRow(
                                    title = section.title,
                                    count = section.entries.size,
                                    open = open,
                                    toggle = toggle,
                                    enabled = !forceExpanded,
                                    modifier = shelfModifier,
                                )
                            } else {
                                ShelfLabel(
                                    title = section.title,
                                    count = section.entries.size,
                                    open = open,
                                    dot = when (section.title) {
                                        "Needs you" -> c.amber
                                        "Unread" -> c.accent
                                        else -> null
                                    },
                                    unreadCount = sectionUnreadCount,
                                    enabled = !forceExpanded,
                                    modifier = shelfModifier,
                                    toggle = toggle,
                                )
                            }
                        }
                        if (open) {
                            val outlines = multiSectionOutlines[section.title]
                            items(section.entries, key = { "scoped:${it.stableKey}" }, contentType = { "thread" }) { entry ->
                                val isCurrent = entry.isCurrentMachine
                                val outline = outlines?.get(entry)
                                val currentHeading = isCurrent && outline?.heading != null
                                val entryEnv = if (currentHeading) rowEnv else multiRowEnvs[entry.environmentId] ?: rowEnv
                                val rowUnread = isUnreadSection || (isRecentSection && entry.stableKey in multiRecentUnreadKeys)
                                val isJustMoved = !animationsOff && movedFromUnreadKey == entry.stableKey
                                val isSwitching = (desktopSidebar || !isCurrent) &&
                                    inboxUi.openingEnvironmentId == entry.environmentId &&
                                    inboxUi.openingThreadId == entry.thread.id
                                ThreadRowItem(
                                    env = entryEnv,
                                    thread = entry.thread,
                                    project = entry.project,
                                    minuteClock = sharedMinuteClock,
                                    selected = isCurrent && selection.isSelectedThread(entry.thread.id),
                                    onAction = onRowAction,
                                    readMenuState = readMenuState,
                                    replyDraft = if (isCurrent) replyDraftsByThreadId[entry.thread.id] else null,
                                    tabletChrome = isTabletChrome,
                                    outline = outline,
                                    selectionMode = false,
                                    checked = false,
                                    selectable = false,
                                    unread = rowUnread,
                                    inRecentShelf = isRecentSection || isUnreadSection,
                                    justMovedToRecent = isJustMoved,
                                    canMarkRead = rowUnread,
                                    onMarkRead = null,
                                    onMarkReadInEnv = onMultiRowMarkRead,
                                    canEditGroup = currentHeading && canEditGroups,
                                    onEditGroup = if (currentHeading) onRowEditGroup else null,
                                    machineBadgeName = entry.environmentName,
                                    machineBadgeIsSsh = entry.isSsh,
                                    machineSwitching = isSwitching,
                                    actionsMenuEnabled = isCurrent,
                                    pressureNote = if (isCurrent) pressureNoteByThreadId[entry.thread.id] else null,
                                    modifier = Modifier
                                        .zIndex(if (isJustMoved) 1f else 0f)
                                        .animateItem(
                                            fadeInSpec = itemFadeInSpec,
                                            placementSpec = itemPlacementSpec,
                                            fadeOutSpec = itemFadeOutSpec,
                                        ),
                                    onSelect = noOpThreadSelect,
                                    onSelectInEnv = onMultiRowClick,
                                )
                            }
                        }
                    }
                    if (showMultiOnDemandArchived) {
                        val archivedOpen = archivedShelfOpen
                        val toggleArchived = {
                            val opening = "Archived" !in expanded
                            expanded = if (opening) expanded + "Archived" else expanded - "Archived"
                            if (opening && multiArchivedAnyIdle) onLoadArchived(false, true)
                        }
                        item(key = "multi-shelf:Archived-ondemand", contentType = "shelf") {
                            FoldedShelfRow(
                                title = "Archived",
                                count = if (archivedOpen && (multiArchivedAnyLoaded || multiArchivedEntries.isNotEmpty())) multiArchivedEntries.size else null,
                                open = archivedOpen,
                                loading = multiArchivedLoading && !archivedOpen,
                                toggle = toggleArchived,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = itemFadeInSpec,
                                    placementSpec = itemPlacementSpec,
                                    fadeOutSpec = itemFadeOutSpec,
                                ),
                            )
                        }
                        if (archivedOpen) {
                            if (multiArchivedEntries.isEmpty()) {
                                item(key = "multi-archived-status", contentType = "older") {
                                    ArchivedShelfStatusRow(
                                        loading = multiArchivedLoading,
                                        error = slice.archived.error,
                                        empty = true,
                                        filtered = trimmedQuery.isNotEmpty() || scopedProjectKey != null,
                                        onRefresh = { onLoadArchived(true, true) },
                                    )
                                }
                            } else {
                                items(multiArchivedEntries, key = { "scoped-archived:${it.stableKey}" }, contentType = { "thread" }) { entry ->
                                    val isCurrent = entry.isCurrentMachine
                                    val entryEnv = multiArchivedRowEnvs[entry.environmentId] ?: rowEnv
                                    val isSwitching = (desktopSidebar || !isCurrent) &&
                                        inboxUi.openingEnvironmentId == entry.environmentId &&
                                        inboxUi.openingThreadId == entry.thread.id
                                    ThreadRowItem(
                                        env = entryEnv,
                                        thread = entry.thread,
                                        project = entry.project,
                                        minuteClock = sharedMinuteClock,
                                        selected = isCurrent && selection.isSelectedThread(entry.thread.id),
                                        onAction = onRowAction,
                                        readMenuState = readMenuState,
                                        replyDraft = null,
                                        tabletChrome = isTabletChrome,
                                        outline = null,
                                        selectionMode = false,
                                        checked = false,
                                        selectable = false,
                                        unread = false,
                                        inRecentShelf = false,
                                        canMarkRead = false,
                                        onMarkRead = null,
                                        canEditGroup = false,
                                        onEditGroup = null,
                                        machineBadgeName = entry.environmentName,
                                        machineBadgeIsSsh = entry.isSsh,
                                        machineSwitching = isSwitching,
                                        actionsMenuEnabled = isCurrent,
                                        pressureNote = if (isCurrent) pressureNoteByThreadId[entry.thread.id] else null,
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = itemFadeInSpec,
                                            placementSpec = itemPlacementSpec,
                                            fadeOutSpec = itemFadeOutSpec,
                                        ),
                                        onSelect = noOpThreadSelect,
                                        onSelectInEnv = onMultiArchivedRowClick,
                                    )
                                }
                            }
                        }
                    }
                } else {
                if (sections.isEmpty() && draftRows.isEmpty()) {
                    if (loading) {
                        item(key = "loading", contentType = "loading") { ThreadListLoading() }
                    } else if (slice.environment != null && slice.connection != ConnectionStatus.Connected && slice.threads.isEmpty()) {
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
                    } else if (threadListShowsEmpty(slice)) {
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
                            onToggleSection("Drafts")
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
                if (projectTreeMode) {
                    val groupedByProject = buildMap<String, MutableList<ThreadSummary>> {
                        for (section in displaySections) {
                            if (section.title == "Archived" && !forceExpanded) continue
                            for (thread in section.threads) {
                                getOrPut(thread.projectId) { ArrayList() }.add(thread)
                            }
                        }
                    }
                    groupedByProject.forEach { (pId, threadsInProject) ->
                        val open = forceExpanded || pId !in collapsedProjectKeys
                        val proj = projects[pId]
                        val folderTitle = proj?.title?.takeIf { it.isNotBlank() } ?: l10n("Unassigned", "未分组")
                        val dotColor = singleProjectAggregateDotColor(
                            threads = threadsInProject,
                            connection = slice.connection,
                            unreadIds = recentUnreadIds,
                            c = c,
                        )
                        item(key = "project:$pId", contentType = "project-folder") {
                            ProjectFolderHeader(
                                title = folderTitle,
                                machineSuffix = null,
                                count = threadsInProject.size,
                                open = open,
                                dot = dotColor,
                                enabled = !forceExpanded,
                                onToggle = { toggleProjectKey(pId) },
                                onCreate = if (canCreate) create else null,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = itemFadeInSpec,
                                    placementSpec = itemPlacementSpec,
                                    fadeOutSpec = itemFadeOutSpec,
                                ),
                            )
                        }
                        if (open) {
                            items(threadsInProject, key = { "proj-thread:${it.id}" }, contentType = { "thread" }) { thread ->
                                val rowSelectable = thread.id in selectableIdSet
                                val rowUnread = thread.id in recentUnreadIds
                                val isJustMoved = !animationsOff && envId != null && movedFromUnreadKey == threadReadKey(envId, thread.id)
                                val onLongPressSelect: (() -> Unit)? = if (canBulkSelect && rowSelectable && !bulkSelection.active) {
                                    remember(thread.id) {
                                        {
                                            bulkSelection = latestBulkSelection.value.enter().toggle(thread.id, latestSelectableIdSet.value)
                                        }
                                    }
                                } else {
                                    null
                                }
                                ThreadRowItem(
                                    env = rowEnv,
                                    thread = thread,
                                    project = proj,
                                    minuteClock = sharedMinuteClock,
                                    selected = selection.isSelectedThread(thread.id),
                                    onAction = onRowAction,
                                    readMenuState = readMenuState,
                                    replyDraft = replyDraftsByThreadId[thread.id],
                                    tabletChrome = isTabletChrome,
                                    outline = null,
                                    selectionMode = bulkSelection.active,
                                    checked = thread.id in bulkSelection.selectedIds,
                                    selectable = rowSelectable,
                                    unread = rowUnread,
                                    inRecentShelf = false,
                                    justMovedToRecent = isJustMoved,
                                    canMarkRead = rowUnread && envId != null,
                                    onMarkRead = onRowMarkRead,
                                    canEditGroup = false,
                                    onEditGroup = null,
                                    swipes = swipes,
                                    groupMenu = null,
                                    onLongPressSelect = onLongPressSelect,
                                    pressureNote = pressureNoteByThreadId[thread.id],
                                    modifier = Modifier
                                        .zIndex(if (isJustMoved) 1f else 0f)
                                        .animateItem(
                                            fadeInSpec = itemFadeInSpec,
                                            placementSpec = itemPlacementSpec,
                                            fadeOutSpec = itemFadeOutSpec,
                                        ),
                                    onSelect = onRowClick,
                                )
                            }
                        }
                    }
                } else displaySections.forEach { section ->
                    val open = forceExpanded || section.title in expanded
                    val isUnreadSection = section.title == "Unread"
                    val isRecentSection = section.title == "Recent"
                    val sectionUnreadCount = if (isUnreadSection) recentUnreadCount else 0
                    item(key = "shelf:${section.title}", contentType = "shelf") {
                        val toggle = remember(section.title, onToggleSection) { { onToggleSection(section.title) } }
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
                                dot = when (section.title) {
                                    "Needs you" -> c.amber
                                    "Unread" -> c.accent
                                    else -> null
                                },
                                unreadCount = sectionUnreadCount,
                                enabled = !forceExpanded,
                                modifier = shelfModifier,
                                toggle = toggle,
                            )
                        }
                    }
                    if (open) {
                        val outlines = sectionOutlines[section.title].orEmpty()
                        val groupMembersById = sectionGroupMembersById[section.title]
                        items(section.threads, key = { "thread:${it.id}" }, contentType = { "thread" }) { thread ->
                            val rowSelectable = thread.id in selectableIdSet
                            val rowUnread = isUnreadSection || (isRecentSection && thread.id in recentUnreadIds)
                            val isJustMoved = !animationsOff && envId != null && movedFromUnreadKey == threadReadKey(envId, thread.id)
                            val outline = outlines[thread]
                            val heading = outline?.heading
                            val groupMenu: (@Composable () -> Unit)? =
                                if (outline == null || heading == null || bulkSelection.active || !slice.threadGroupsEnabled) {
                                    null
                                } else {
                                    val groupMembers = groupMembersById?.get(outline.groupId).orEmpty()
                                    val sectionTitle = section.title
                                    val headingName = thread.group?.name.orEmpty()
                                    val actionsConfigured = slice.threadActionsConfigured
                                    remember(
                                        sectionTitle,
                                        outline,
                                        headingName,
                                        groupMembers,
                                        envId,
                                        groupsWritable,
                                        canEditGroups,
                                        actionsConfigured,
                                    ) {
                                        @Composable {
                                            val menuEnv = envId.orEmpty()
                                            ThreadGroupMenu(
                                                heading = headingName,
                                                enabled = groupsWritable,
                                                onRename = { renamingGroup = outline.groupId },
                                                onUngroup = { ungrouping = outline.groupId },
                                                onEdit = if (canEditGroups) ({ onRowEditGroup(outline) }) else null,
                                                actions = groupHeadingMenu(sectionTitle, groupMembers),
                                                configured = groupsWritable && actionsConfigured,
                                                onPin = { stableDispatchWrites(groupPinWrites(menuEnv, sectionTitle, outline.groupId, groupMembers, latestSliceThreads.value)) },
                                                onSettle = { stableDispatchWrites(groupSettleWrites(menuEnv, sectionTitle, groupMembers)) },
                                                onSnooze = {
                                                    if (sectionTitle == "Snoozed") {
                                                        stableDispatchWrites(threadActionWrites(menuEnv, groupMembers, ThreadAction.Wake))
                                                    } else {
                                                        snoozingGroupId = outline.groupId
                                                        snoozingGroup = groupMembers.map { it.id }
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            val onLongPressSelect: (() -> Unit)? = if (canBulkSelect && rowSelectable && !bulkSelection.active) {
                                remember(thread.id) {
                                    {
                                        bulkSelection = latestBulkSelection.value.enter().toggle(thread.id, latestSelectableIdSet.value)
                                    }
                                }
                            } else {
                                null
                            }
                            ThreadRowItem(
                                env = rowEnv,
                                thread = thread,
                                project = projects[thread.projectId],
                                minuteClock = sharedMinuteClock,
                                selected = selection.isSelectedThread(thread.id),
                                onAction = onRowAction,
                                readMenuState = readMenuState,
                                replyDraft = replyDraftsByThreadId[thread.id],
                                tabletChrome = isTabletChrome,
                                outline = outline,
                                selectionMode = bulkSelection.active,
                                checked = thread.id in bulkSelection.selectedIds,
                                selectable = rowSelectable,
                                unread = rowUnread,
                                inRecentShelf = isRecentSection || isUnreadSection,
                                justMovedToRecent = isJustMoved,
                                canMarkRead = rowUnread && envId != null,
                                onMarkRead = onRowMarkRead,
                                canEditGroup = canEditGroups,
                                onEditGroup = onRowEditGroup,
                                swipes = swipes,
                                groupMenu = groupMenu,
                                onLongPressSelect = onLongPressSelect,
                                pressureNote = pressureNoteByThreadId[thread.id],
                                modifier = Modifier
                                    .zIndex(if (isJustMoved) 1f else 0f)
                                    .animateItem(
                                        fadeInSpec = itemFadeInSpec,
                                        placementSpec = itemPlacementSpec,
                                        fadeOutSpec = itemFadeOutSpec,
                                    ),
                                onSelect = onRowClick,
                            )
                        }
                        if (section.title == "Settled" && older != null && older.canLoadMore(projectId, slice.threads)) {
                            item(key = "older:${projectId.orEmpty()}", contentType = "older") {
                                LoadOlderThreadsRow(
                                    unloaded = olderUnloaded,
                                    status = older.pages[projectId]?.status ?: OlderSettledStatus.Ready,
                                    enabled = slice.connection == ConnectionStatus.Connected,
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
                if (showSingleOnDemandArchived) {
                    val archivedOpen = archivedShelfOpen
                    val archivedLoading = slice.archived.status == ArchivedLoadStatus.Loading
                    val archivedLoaded = slice.archived.status == ArchivedLoadStatus.Loaded
                    val toggleArchived = {
                        val opening = "Archived" !in expanded
                        expanded = if (opening) expanded + "Archived" else expanded - "Archived"
                        if (opening && slice.archived.status == ArchivedLoadStatus.Idle) {
                            onLoadArchived(false, false)
                        }
                    }
                    item(key = "shelf:Archived-ondemand", contentType = "shelf") {
                        FoldedShelfRow(
                            title = "Archived",
                            count = if (archivedLoaded || singleArchivedCount > 0) singleArchivedCount else null,
                            open = archivedOpen,
                            loading = archivedLoading && !archivedOpen,
                            toggle = toggleArchived,
                            modifier = Modifier.animateItem(
                                fadeInSpec = itemFadeInSpec,
                                placementSpec = itemPlacementSpec,
                                fadeOutSpec = itemFadeOutSpec,
                            ),
                        )
                    }
                    if (archivedOpen) {
                        if (singleArchivedThreads.isEmpty()) {
                            item(key = "archived-status", contentType = "older") {
                                ArchivedShelfStatusRow(
                                    loading = archivedLoading,
                                    error = slice.archived.error,
                                    empty = true,
                                    filtered = trimmedQuery.isNotEmpty() || projectId != null,
                                    onRefresh = { onLoadArchived(true, false) },
                                )
                            }
                        } else {
                            items(singleArchivedThreads, key = { "archived-thread:${it.id}" }, contentType = { "thread" }) { thread ->
                                ThreadRowItem(
                                    env = rowEnv,
                                    thread = thread,
                                    project = archivedProjectsMap[thread.projectId],
                                    minuteClock = sharedMinuteClock,
                                    selected = selection.isSelectedThread(thread.id),
                                    onAction = onRowAction,
                                    readMenuState = readMenuState,
                                    replyDraft = null,
                                    tabletChrome = isTabletChrome,
                                    outline = null,
                                    selectionMode = false,
                                    checked = false,
                                    selectable = false,
                                    unread = false,
                                    inRecentShelf = false,
                                    canMarkRead = false,
                                    onMarkRead = onRowMarkRead,
                                    canEditGroup = false,
                                    onEditGroup = null,
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = itemFadeInSpec,
                                        placementSpec = itemPlacementSpec,
                                        fadeOutSpec = itemFadeOutSpec,
                                    ),
                                    onSelect = onRowClick,
                                )
                            }
                        }
                    }
                }
                }
                item(key = "bottom-spacer", contentType = "spacer") {
                    ThreadListBottomSpacer(heightState = listBottomPaddingState)
                }
            }
            }
            // The FAB sits at the end; the pill leaves room for it and for the system bars.
            androidx.compose.animation.AnimatedVisibility(
                visible = !bulkSelection.active && slice.hostPressure != null && slice.connection == ConnectionStatus.Connected,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = if (railBeside) 16.dp else 88.dp, bottom = 16.dp)
                    .avoidSnackbar(),
                enter = if (animationsOff) EnterTransition.None
                else slideInVertically(TfMotion.SpatialIntOffsetSpring) { it / 2 } + fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)),
                exit = if (animationsOff) ExitTransition.None
                else slideOutVertically(tween(130, easing = ComposerEmphasizedAccelerate)) { it / 2 } + fadeOut(tween(110, easing = ComposerEmphasizedAccelerate)),
            ) {
                HostPressureHostItem(slice, readMenuState, sharedMinuteClock, select)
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
                    else fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)) + scaleIn(TfMotion.SpatialSpring, initialScale = 0.85f),
                    exit = if (animationsOff) ExitTransition.None
                    else fadeOut(tween(110, easing = ComposerEmphasizedAccelerate)) + scaleOut(tween(120, easing = ComposerEmphasizedAccelerate), targetScale = 0.85f),
                ) {
                    NewThreadFab(canCreate, create)
                }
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
            tintEnabled = LocalClientAppearance.current.sidebarThreadGroupTint ?: slice.sidebarThreadGroupTint,
            onDismiss = { editingGroup = null },
            onSave = { groupId, name, icon -> onUpdateGroup(groupId, name, icon) },
        )
    }
    val dialogEnv = envId
    if (dialogEnv != null) {
        if (bulkSnoozing) {
            val picked = bulk.snooze.mapTo(HashSet()) { it.id }
            SnoozeDialog(
                heading = if (bulk.snooze.size == 1) tr("Snooze 1 thread", "延后 1 个对话") else tr("Snooze ${bulk.snooze.size} threads", "延后 ${bulk.snooze.size} 个对话"),
                enabled = writable && slice.threadActionsConfigured && bulk.snooze.isNotEmpty(),
                onDismiss = { bulkSnoozing = false },
            ) { until ->
                // The date and time pickers call this long after the dialog closed: resolve the picked ids against the live state now.
                val nowState = readMenuState()
                if (nowState.environment?.id == dialogEnv) {
                    dispatchWrites(threadActionWrites(dialogEnv, nowState.threads.filter { it.id in picked }, ThreadAction.Snooze, until))
                }
            }
        }
        if (snoozingGroup.isNotEmpty()) {
            val picked = snoozingGroup.toSet()
            SnoozeDialog(
                heading = tr("Snooze group", "稍后提醒分组"),
                enabled = writable && slice.threadActionsConfigured,
                onDismiss = { snoozingGroup = emptyList() },
            ) { until ->
                val nowState = readMenuState()
                if (nowState.environment?.id != dialogEnv) return@SnoozeDialog
                val members = groupSnoozeMembers(nowState.threads, dialogEnv, snoozingGroupId, picked)
                val blocked = groupSnoozeBlocked(members)
                if (blocked != null) snoozeBlocked = blocked
                else dispatchWrites(threadActionWrites(dialogEnv, members, ThreadAction.Snooze, until))
            }
        }
        snoozeBlocked?.let { reason ->
            GroupSnoozeBlockedDialog(reason = reason) { snoozeBlocked = null }
        }
        if (addingToGroup) {
            AddToGroupDialog(
                groups = listedThreadGroups(slice.threads),
                enabled = groupsWritable && selectedThreads.isNotEmpty(),
                onDismiss = { addingToGroup = false },
                onPick = { group ->
                    addingToGroup = false
                    dispatchWrites(joinThreadGroupWrites(dialogEnv, selectedThreads, group))
                },
            )
        }
        val renamed = renamingGroup?.let { groupId -> threadGroupMembers(slice.threads, groupId).firstOrNull()?.group }
        if (renamed != null) {
            RenameGroupDialog(
                current = renamed.name,
                enabled = groupsWritable,
                onDismiss = { renamingGroup = null },
            ) { name ->
                renamingGroup = null
                dispatchWrites(renameThreadGroupWrites(dialogEnv, slice.threads, renamed.id, name))
            }
        }
        val ungrouped = ungrouping?.let { groupId -> threadGroupMembers(slice.threads, groupId) }.orEmpty()
        ungrouped.firstOrNull()?.group?.let { group ->
            UngroupDialog(
                name = group.name,
                count = ungrouped.size,
                enabled = groupsWritable,
                onDismiss = { ungrouping = null },
            ) {
                ungrouping = null
                dispatchWrites(leaveThreadGroupWrites(dialogEnv, ungrouped))
            }
        }
    }
    }
}

@Composable
private fun ThreadListBottomSpacer(heightState: State<Dp>) {
    Box(
        Modifier.layout { measurable, constraints ->
            val px = heightState.value.roundToPx().coerceAtLeast(0)
            val placeable = measurable.measure(constraints.copy(minHeight = px, maxHeight = px))
            layout(placeable.width, px) { placeable.place(0, 0) }
        },
    )
}

private fun projectAggregateDotColor(
    entries: List<ScopedThreadEntry>,
    currentConnection: ConnectionStatus,
    unreadKeys: Set<String>,
    c: TrefoilColors,
): Color? {
    var hasWorking = false
    var hasUnread = false
    for (entry in entries) {
        val conn = if (entry.isCurrentMachine) currentConnection else ConnectionStatus.Connected
        val kind = threadIndicator(entry.thread, conn).kind
        if (kind in NeedsYouIndicatorKinds) return c.amber
        if (kind == "working" || kind == "waiting") hasWorking = true
        if (entry.stableKey in unreadKeys || entry.thread.hasUnseenCompletion()) hasUnread = true
    }
    return when {
        hasWorking -> c.blue
        hasUnread -> c.accent
        else -> null
    }
}

private fun singleProjectAggregateDotColor(
    threads: List<ThreadSummary>,
    connection: ConnectionStatus,
    unreadIds: Set<String>,
    c: TrefoilColors,
): Color? {
    var hasWorking = false
    var hasUnread = false
    for (thread in threads) {
        val kind = threadIndicator(thread, connection).kind
        if (kind in NeedsYouIndicatorKinds) return c.amber
        if (kind == "working" || kind == "waiting") hasWorking = true
        if (thread.id in unreadIds || thread.hasUnseenCompletion()) hasUnread = true
    }
    return when {
        hasWorking -> c.blue
        hasUnread -> c.accent
        else -> null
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
    justMovedToRecent: Boolean = false,
    canMarkRead: Boolean = false,
    onMarkRead: ((ThreadSummary) -> Unit)? = null,
    onMarkReadInEnv: ((environmentId: String?, thread: ThreadSummary) -> Unit)? = null,
    canEditGroup: Boolean = false,
    onEditGroup: ((ThreadGroupRow) -> Unit)? = null,
    machineBadgeName: String? = null,
    machineBadgeIsSsh: Boolean = false,
    machineSwitching: Boolean = false,
    actionsMenuEnabled: Boolean? = null,
    swipes: SwipeActions = SwipeActions(),
    groupMenu: (@Composable () -> Unit)? = null,
    onLongPressSelect: (() -> Unit)? = null,
    pressureNote: String? = null,
    modifier: Modifier = Modifier,
    onSelect: (ThreadSummary) -> Unit,
    onSelectInEnv: ((environmentId: String?, thread: ThreadSummary) -> Unit)? = null,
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
        justMovedToRecent = justMovedToRecent,
        canMarkRead = canMarkRead,
        onMarkRead = onMarkRead,
        onMarkReadInEnv = onMarkReadInEnv,
        canEditGroup = canEditGroup,
        onEditGroup = onEditGroup,
        machineBadgeName = machineBadgeName,
        machineBadgeIsSsh = machineBadgeIsSsh,
        machineSwitching = machineSwitching,
        desktopRow = tabletChrome && LocalDesktopWindowChrome.current != null,
        actionsMenuEnabled = actionsMenuEnabled?.let { rememberUpdatedState(it) },
        swipes = swipes,
        groupMenu = groupMenu,
        onLongPressSelect = onLongPressSelect,
        pressureNote = pressureNote,
        modifier = modifier,
        onSelect = onSelect,
        onSelectInEnv = onSelectInEnv,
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
private fun HostPressureHostItem(
    slice: ThreadListStateSlice,
    readState: () -> ClientState,
    minuteClock: State<Long>,
    onOpenThread: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (slice.hostPressure == null || slice.connection != ConnectionStatus.Connected) return
    val fixedClock = LocalFixedClock.current
    val now = fixedClock ?: minuteClock.value
    val hostState = remember(slice) { Snapshot.withoutReadObservation(readState) }
    HostPressureHost(hostState, now, onOpenThread, modifier)
}
