package com.tajchert.trefoil.ui.watch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*

private enum class WatchListFilter { All, NeedsYou, Working, Unread, Archived }

/**
 * Watch home screen: shows live connection status, compact summary filters (Needs you, Working,
 * Unread, Archived), provider/model icons on thread cards, browser control shortcut, and quick actions.
 */
@Composable
internal fun WatchThreadListScreen(
    state: ClientState,
    savedEnvironments: List<SavedEnvironment>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenThread: (ThreadSummary) -> Unit,
    onOpenNewThread: () -> Unit,
    onOpenMachines: () -> Unit,
    onOpenSsh: () -> Unit,
    onOpenBrowser: () -> Unit,
) {
    val c = Tf.colors
    val readUi = LocalThreadReadUi.current
    val listState = rememberLazyListState()
    var filter by rememberSaveable { mutableStateOf(WatchListFilter.All) }

    val envId = state.environment?.id
    val rows = remember(state.threads, envId) { threadListRows(state.threads, envId) }
    val archivedRows = remember(state.threads) {
        state.threads
            .filter { it.deletedAt == null && (it.archived || it.archivedAt != null) && !it.sideChat && it.parentThreadId == null }
            .sortedByDescending { it.updatedAt ?: it.createdAt.orEmpty() }
    }
    val projectsById = remember(state.projects) { state.projects.associateBy { it.id } }
    val now = remember { System.currentTimeMillis() }

    val needsThreads = remember(rows) { rows.filter(::threadNeedsYou) }
    val workingThreads = remember(rows) { rows.filter { !threadNeedsYou(it) && threadIsWorking(it) } }
    val pinnedThreads = remember(rows) { rows.filter { !threadNeedsYou(it) && !threadIsWorking(it) && it.pinnedAt != null } }
    val recentThreads = remember(rows) {
        rows.filter { !threadNeedsYou(it) && !threadIsWorking(it) && it.pinnedAt == null }
    }
    val unreadIds = remember(recentThreads, envId, readUi.readWatermarks, now) {
        if (envId == null) emptySet()
        else recentThreads.filter { t ->
            isThreadUnreadInRecent(envId, t, readUi.readWatermarks, now)
        }.mapTo(HashSet()) { it.id }
    }
    val activeBrowserCount = state.screens.effectiveAllBrowsers.size + state.screens.effectiveAllDevices.size

    val statusColor = when (state.connection) {
        ConnectionStatus.Connected -> c.accent
        ConnectionStatus.Connecting, ConnectionStatus.Reconnecting -> c.amber
        ConnectionStatus.Disconnected, ConnectionStatus.Error -> c.red
    }
    val machineTitle = state.environment?.name?.takeIf { it.isNotBlank() } ?: "Temu3Code"
    val subtitleText = when (state.connection) {
        ConnectionStatus.Connected -> if (workingThreads.isNotEmpty()) tr("${workingThreads.size} working", "${workingThreads.size} 个工作中") else null
        ConnectionStatus.Connecting -> tr("Connecting…", "连接中…")
        ConnectionStatus.Reconnecting -> tr("Reconnecting…", "重连中…")
        ConnectionStatus.Disconnected -> tr("Disconnected", "未连接")
        ConnectionStatus.Error -> tr("Connection error", "连接异常")
    }

    val visibleItems: List<Pair<String, List<ThreadSummary>>> = remember(
        filter, needsThreads, pinnedThreads, workingThreads, recentThreads, unreadIds, archivedRows,
    ) {
        when (filter) {
            WatchListFilter.NeedsYou -> listOf(l10n("Needs you", "需要处理") to needsThreads)
            WatchListFilter.Working -> listOf(l10n("Working", "工作中") to workingThreads)
            WatchListFilter.Unread -> listOf(l10n("Unread", "未读") to recentThreads.filter { it.id in unreadIds })
            WatchListFilter.Archived -> listOf(l10n("Archived", "已归档") to archivedRows.take(30))
            WatchListFilter.All -> buildList {
                if (needsThreads.isNotEmpty()) add(l10n("Needs you", "需要处理") to needsThreads)
                if (workingThreads.isNotEmpty()) add(l10n("Working", "工作中") to workingThreads)
                if (pinnedThreads.isNotEmpty()) add(l10n("Pinned", "已置顶") to pinnedThreads)
                if (recentThreads.isNotEmpty()) add(l10n("Recent", "最近") to recentThreads.take(20))
            }
        }.filter { it.second.isNotEmpty() }
    }

    WatchPageScaffold(
        title = machineTitle,
        subtitle = subtitleText,
        statusDotColor = statusColor,
        listState = listState,
        itemSpacing = 7.dp,
        trailing = {
            Surface(
                onClick = onOpenMachines,
                shape = CircleShape,
                color = c.s2,
                modifier = Modifier.size(32.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(TfIcons.Server, tr("Machines & status", "设备与状态"), Modifier.size(16.dp), tint = c.text)
                }
            }
        },
    ) {
        if (state.environment == null && savedEnvironments.isEmpty()) {
            item(key = "watch-connect-notice") {
                WatchCenteredNotice(
                    title = tr("Connect T3 Code", "连接 T3 Code"),
                    body = tr("Connect over SSH or pair with a link directly on your watch.", "直接在手表上通过 SSH 或配对链接连接机器。"),
                    actionLabel = tr("Connect over SSH", "通过 SSH 连接"),
                    onAction = onOpenSsh,
                )
            }
            item(key = "watch-pair-btn") {
                WatchActionPill(
                    label = tr("Pair with link", "配对链接连接"),
                    icon = TfIcons.Link,
                    onClick = onOpenMachines,
                )
            }
            return@WatchPageScaffold
        }

        if (isRefreshing || state.busy) {
            item(key = "watch-loading") {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(2.dp),
                    color = c.accent,
                    trackColor = c.s2,
                )
            }
        }

        // Compact horizontal MD3 filter chips: Needs you / Working / Unread / Archived
        item(key = "watch-metrics") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                WatchMetricChip(
                    label = tr("Need", "待办"),
                    count = needsThreads.size,
                    dotColor = c.amber,
                    selected = filter == WatchListFilter.NeedsYou,
                    onClick = { filter = if (filter == WatchListFilter.NeedsYou) WatchListFilter.All else WatchListFilter.NeedsYou },
                )
                WatchMetricChip(
                    label = tr("Working", "工作中"),
                    count = workingThreads.size,
                    dotColor = c.blue,
                    selected = filter == WatchListFilter.Working,
                    onClick = { filter = if (filter == WatchListFilter.Working) WatchListFilter.All else WatchListFilter.Working },
                )
                WatchMetricChip(
                    label = tr("Unread", "未读"),
                    count = unreadIds.size,
                    dotColor = c.accent,
                    selected = filter == WatchListFilter.Unread,
                    onClick = { filter = if (filter == WatchListFilter.Unread) WatchListFilter.All else WatchListFilter.Unread },
                )
                WatchMetricChip(
                    label = tr("Archived", "归档"),
                    count = archivedRows.size,
                    dotColor = c.muted,
                    selected = filter == WatchListFilter.Archived,
                    onClick = { filter = if (filter == WatchListFilter.Archived) WatchListFilter.All else WatchListFilter.Archived },
                )
            }
        }

        if (visibleItems.isEmpty()) {
            item(key = "watch-empty") {
                WatchCenteredNotice(
                    title = when (filter) {
                        WatchListFilter.All -> tr("No active threads", "暂无对话")
                        WatchListFilter.Archived -> tr("No archived threads", "暂无已归档对话")
                        WatchListFilter.Working -> tr("Nothing running", "暂无工作中任务")
                        else -> tr("All clear", "全部清空")
                    },
                    body = if (filter == WatchListFilter.All) {
                        tr("Start a new thread or switch machine below.", "可在下方新建对话或切换设备。")
                    } else {
                        tr("Tap the filter again to show all threads.", "再次点击筛选可查看全部对话。")
                    },
                    actionLabel = if (filter != WatchListFilter.All) tr("Show all", "查看全部") else null,
                    onAction = if (filter != WatchListFilter.All) ({ filter = WatchListFilter.All }) else null,
                )
            }
        } else {
            visibleItems.forEach { (sectionTitle, threads) ->
                item(key = "watch-sec:$sectionTitle") {
                    WatchSectionTitle(sectionTitle)
                }
                items(threads, key = { "watch-row:$sectionTitle:${it.id}" }) { thread ->
                    val isUnread = thread.id in unreadIds
                    val driver = resolveDriverForThread(thread, state.providers)
                    val threadBrowsers = state.screens.browsersFor(thread.id).size
                    WatchThreadCard(
                        thread = thread,
                        projectTitle = projectsById[thread.projectId]?.title,
                        providerDriver = driver,
                        browserCount = threadBrowsers,
                        connection = state.connection,
                        unread = isUnread,
                        isArchived = filter == WatchListFilter.Archived || thread.archived || thread.archivedAt != null,
                        now = now,
                        onClick = {
                            if (envId != null) readUi.onMarkRead(envId, thread.id, threadReadMarkTimestamp(thread))
                            onOpenThread(thread)
                        },
                    )
                }
            }
        }

        // Bottom quick action buttons
        item(key = "watch-actions-header") {
            WatchSectionTitle(tr("Actions", "快捷操作"))
        }
        if (state.canLaunchThreads && state.models.isNotEmpty()) {
            item(key = "watch-new-thread") {
                WatchActionPill(
                    label = tr("New thread", "新建对话"),
                    icon = TfIcons.Plus,
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    onClick = onOpenNewThread,
                )
            }
        }
        item(key = "watch-browser") {
            WatchActionPill(
                label = tr("Browser control", "浏览器控制"),
                subtitle = if (activeBrowserCount > 0) tr("$activeBrowserCount active screens", "$activeBrowserCount 个活跃页面") else tr("View & control live tabs", "查看并操控远程浏览器"),
                icon = TfIcons.Screens,
                containerColor = if (activeBrowserCount > 0) c.blue.copy(alpha = 0.18f) else c.s2,
                contentColor = if (activeBrowserCount > 0) c.blue else c.text,
                borderColor = if (activeBrowserCount > 0) c.blue.copy(alpha = 0.55f) else null,
                onClick = onOpenBrowser,
            )
        }
        item(key = "watch-machines") {
            val limitPct = remember(state.providers) { tightestLimitPercent(state.providers) }
            val sub = limitPct?.let { tr("Limit $it% left", "剩余额度 $it%") }
                ?: tr("Switch machine & theme", "设备、主题与 SSH 连接")
            WatchActionPill(
                label = tr("Machines & settings", "设备与设置"),
                subtitle = sub,
                icon = TfIcons.Server,
                onClick = onOpenMachines,
            )
        }
        item(key = "watch-refresh") {
            WatchActionPill(
                label = tr("Refresh", "刷新列表"),
                icon = TfIcons.Refresh,
                onClick = onRefresh,
            )
        }
    }
}

@Composable
private fun WatchThreadCard(
    thread: ThreadSummary,
    projectTitle: String?,
    providerDriver: String?,
    browserCount: Int,
    connection: ConnectionStatus,
    unread: Boolean,
    isArchived: Boolean,
    now: Long,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val indicator = threadIndicator(thread, connection)
    val needsYou = indicator.kind in setOf("attention", "input")
    val working = indicator.kind == "working"
    val time = threadRowTime(thread, now, connection)
    val title = thread.title.ifBlank { tr("Untitled thread", "未命名对话") }
    val preview = thread.latestMessage.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }

    val border = when {
        needsYou -> BorderStroke(1.2.dp, c.amber.copy(alpha = 0.72f))
        working -> BorderStroke(1.1.dp, c.blue.copy(alpha = 0.62f))
        unread -> BorderStroke(1.dp, c.accent.copy(alpha = 0.55f))
        else -> BorderStroke(1.dp, c.line)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = c.s1,
        border = border,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (working) {
                    WorkingSpinner(size = 13.dp)
                } else if (needsYou) {
                    Box(Modifier.size(7.dp).background(c.amber, CircleShape))
                } else if (unread) {
                    Box(Modifier.size(7.dp).background(c.accent, CircleShape))
                } else if (!providerDriver.isNullOrBlank()) {
                    ProviderMark(providerDriver, null, Modifier.size(14.dp))
                }
                Text(
                    text = title,
                    style = TrefoilType.rowTitle.copy(
                        fontSize = 13.sp,
                        fontWeight = if (unread || needsYou || working) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = c.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            if (needsYou) {
                Text(
                    text = indicator.label,
                    style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = c.amber,
                    maxLines = 1,
                )
            } else if (working) {
                Text(
                    text = preview ?: tr("Working…", "工作中…"),
                    style = TrefoilType.meta.copy(fontSize = 11.sp),
                    color = c.blue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (!preview.isNullOrBlank()) {
                Text(
                    text = preview,
                    style = TrefoilType.meta.copy(fontSize = 11.sp),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (!providerDriver.isNullOrBlank() && (working || needsYou || unread)) {
                    ProviderMark(providerDriver, null, Modifier.size(11.dp))
                }
                val metaLabel = projectTitle?.takeIf { it.isNotBlank() } ?: thread.model?.takeIf { it.isNotBlank() }
                if (!metaLabel.isNullOrBlank()) {
                    Text(
                        text = metaLabel,
                        style = TrefoilType.meta.copy(fontSize = 10.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (browserCount > 0) {
                    Icon(TfIcons.Screens, null, Modifier.size(11.dp), tint = c.blue)
                }
                Spacer(Modifier.weight(1f))
                if (isArchived) {
                    Text(
                        text = tr("Archived", "已归档"),
                        style = TrefoilType.meta.copy(fontSize = 10.sp),
                        color = c.muted,
                        maxLines = 1,
                    )
                } else if (unread) {
                    Text(
                        text = tr("Unread", "未读"),
                        style = TrefoilType.meta.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = c.accent,
                        maxLines = 1,
                    )
                }
                if (time.isNotEmpty()) {
                    Text(
                        text = time,
                        style = TrefoilType.meta.copy(fontSize = 10.sp),
                        color = if (working) c.blue else c.muted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
