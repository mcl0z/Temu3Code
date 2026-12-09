package com.tajchert.trefoil.ui.watch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*

private enum class WatchListFilter { All, NeedsYou, Working, Unread, Settled, Archived }

/**
 * Watch home screen aligned 1:1 with phone [ThreadListUi] semantics:
 * - Directly reuses native [threadShelves] and [threadSections] (Needs you, Pinned, Working,
 *   Recent with unread group badge, Snoozed, folded Settled, folded Archived).
 * - Renders native [ThreadAvatarTile] + [ProviderMark] model icons + live working indicators.
 * - Includes browser control entry, new thread action, and machines/theme/SSH hub.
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
    onOpenUsage: () -> Unit = {},
    onOpenSsh: () -> Unit,
    onOpenBrowser: () -> Unit,
) {
    val c = Tf.colors
    val readUi = LocalThreadReadUi.current
    val listState = rememberLazyListState()
    var filter by rememberSaveable { mutableStateOf(WatchListFilter.All) }
    var settledExpanded by rememberSaveable { mutableStateOf(false) }
    var archivedExpanded by rememberSaveable { mutableStateOf(false) }

    val envId = state.environment?.id
    val projectsById = remember(state.projects) { state.projects.associateBy { it.id } }
    val providerDriverById = remember(state.providers) {
        buildMap {
            state.providers.forEach { p ->
                if (p.driver.isNotBlank()) put(p.instanceId, p.driver)
            }
        }
    }
    val browserCountByThread = remember(state.screens) {
        buildMap<String, Int> {
            state.screens.effectiveAllBrowsers.forEach { b ->
                val tid = b.threadId
                if (!tid.isNullOrBlank()) put(tid, (get(tid) ?: 0) + 1)
            }
        }
    }
    val activeBrowserCount = remember(state.screens) {
        state.screens.effectiveAllBrowsers.size + state.screens.effectiveAllDevices.size
    }
    val overallLimitPct = remember(state.providers) { watchOverallTightestPercent(state.providers) }
    val now = remember(state.threads.size) { System.currentTimeMillis() }

    // Directly reuse the exact phone-side shelf & section engine in a single memoized pass.
    val derivedShelves = remember(state.threads, envId, now) {
        val shelves = threadShelves(state.threads, now)
        val allSections = threadSections(shelves, ThreadFilter.All)
        val sectionMap = allSections.associateBy { it.title }
        val workingThreads = threadSections(shelves, ThreadFilter.Working).flatMap { it.threads }
        Triple(allSections, sectionMap, workingThreads)
    }
    val allSections = derivedShelves.first
    val sectionMap = derivedShelves.second
    val workingThreads = derivedShelves.third

    val needsThreads = sectionMap["Needs you"]?.threads.orEmpty()
    val recentThreads = sectionMap["Recent"]?.threads.orEmpty()
    val settledThreads = sectionMap["Settled"]?.threads.orEmpty()
    val archivedThreads = sectionMap["Archived"]?.threads.orEmpty()

    val unreadIds = remember(recentThreads, envId, readUi.readWatermarks, now) {
        if (envId == null) emptySet()
        else recentThreads.filter { t ->
            isThreadUnreadInRecent(envId, t, readUi.readWatermarks, now)
        }.mapTo(HashSet()) { it.id }
    }

    val statusColor = when (state.connection) {
        ConnectionStatus.Connected -> c.accent
        ConnectionStatus.Connecting, ConnectionStatus.Reconnecting -> c.amber
        ConnectionStatus.Disconnected, ConnectionStatus.Error -> c.red
    }
    val machineTitle = state.environment?.name?.takeIf { it.isNotBlank() } ?: "Temu3Code"
    val subtitleText = when (state.connection) {
        ConnectionStatus.Connected -> when {
            needsThreads.isNotEmpty() -> tr("${needsThreads.size} need you", "${needsThreads.size} 个待处理")
            workingThreads.isNotEmpty() -> tr("${workingThreads.size} working", "${workingThreads.size} 个工作中")
            else -> null
        }
        ConnectionStatus.Connecting -> tr("Connecting…", "连接中…")
        ConnectionStatus.Reconnecting -> tr("Reconnecting…", "重连中…")
        ConnectionStatus.Disconnected -> tr("Disconnected", "未连接")
        ConnectionStatus.Error -> tr("Connection error", "连接异常")
    }

    val visibleSections: List<ThreadSection> = remember(
        filter, allSections, needsThreads, workingThreads, recentThreads, unreadIds, settledThreads, archivedThreads,
    ) {
        when (filter) {
            WatchListFilter.All -> allSections
            WatchListFilter.NeedsYou -> listOf(ThreadSection("Needs you", needsThreads)).filter { it.threads.isNotEmpty() }
            WatchListFilter.Working -> listOf(ThreadSection("Working", workingThreads)).filter { it.threads.isNotEmpty() }
            WatchListFilter.Unread -> listOf(ThreadSection("Unread", recentThreads.filter { it.id in unreadIds })).filter { it.threads.isNotEmpty() }
            WatchListFilter.Settled -> listOf(ThreadSection("Settled", settledThreads, folded = false)).filter { it.threads.isNotEmpty() }
            WatchListFilter.Archived -> listOf(ThreadSection("Archived", archivedThreads, folded = false)).filter { it.threads.isNotEmpty() }
        }
    }

    val showLoadingBar = isRefreshing || state.busy || threadListUpdating(state)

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
                    Icon(TfIcons.Server, tr("Machines & settings", "设备与设置"), Modifier.size(16.dp), tint = c.text)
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

        if (showLoadingBar) {
            item(key = "watch-loading") {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(2.dp),
                    color = c.accent,
                    trackColor = c.s2,
                )
            }
        }

        // Compact horizontal MD3 filter chips matching phone shelves + live model quota pill
        item(key = "watch-metrics", contentType = "watch-metrics") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (overallLimitPct != null) {
                    val qTint = watchLimitTint(overallLimitPct, c)
                    Surface(
                        modifier = Modifier.clip(CircleShape).clickable(onClick = onOpenUsage),
                        shape = CircleShape,
                        color = if (overallLimitPct <= 30) qTint.copy(alpha = 0.16f) else c.s2,
                        border = BorderStroke(1.dp, qTint.copy(alpha = if (overallLimitPct <= 30) 0.65f else 0.45f)),
                    ) {
                        Row(
                            Modifier.height(28.dp).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            WatchQuotaRingIcon(percent = overallLimitPct, color = qTint, size = 12.dp)
                            Text(
                                text = "$overallLimitPct%",
                                style = TrefoilType.meta.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = qTint,
                                maxLines = 1,
                            )
                        }
                    }
                }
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
                if (settledThreads.isNotEmpty()) {
                    WatchMetricChip(
                        label = tr("Settled", "已结束"),
                        count = settledThreads.size,
                        dotColor = c.muted,
                        selected = filter == WatchListFilter.Settled,
                        onClick = { filter = if (filter == WatchListFilter.Settled) WatchListFilter.All else WatchListFilter.Settled },
                    )
                }
                WatchMetricChip(
                    label = tr("Archived", "归档"),
                    count = archivedThreads.size,
                    dotColor = c.muted,
                    selected = filter == WatchListFilter.Archived,
                    onClick = { filter = if (filter == WatchListFilter.Archived) WatchListFilter.All else WatchListFilter.Archived },
                )
            }
        }

        if (visibleSections.isEmpty()) {
            if (filter == WatchListFilter.All && threadListLoading(state)) {
                item(key = "watch-syncing") {
                    WatchCenteredNotice(
                        title = tr("Syncing threads…", "正在同步对话…"),
                        body = tr("Connecting to ${state.environment?.name ?: "host"}…", "正在连接 ${state.environment?.name ?: "主机"}…"),
                    )
                }
            } else {
                item(key = "watch-empty") {
                    WatchCenteredNotice(
                        title = when (filter) {
                            WatchListFilter.All -> tr("No active threads", "暂无对话")
                            WatchListFilter.Archived -> tr("No archived threads", "暂无已归档对话")
                            WatchListFilter.Settled -> tr("No settled threads", "暂无已结束对话")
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
            }
        } else {
            visibleSections.forEach { section ->
                val isFoldable = section.folded && filter == WatchListFilter.All
                val isExpanded = when (section.title) {
                    "Settled" -> !isFoldable || settledExpanded
                    "Archived" -> !isFoldable || archivedExpanded
                    else -> true
                }
                val displayTitle = watchSectionDisplayTitle(section.title)

                if (isFoldable) {
                    item(key = "watch-fold:${section.title}", contentType = "watch-fold") {
                        Surface(
                            onClick = {
                                if (section.title == "Settled") settledExpanded = !settledExpanded
                                else if (section.title == "Archived") archivedExpanded = !archivedExpanded
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = c.s1,
                            border = BorderStroke(1.dp, c.line),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "$displayTitle (${section.threads.size})",
                                    style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                                    color = c.muted,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = if (isExpanded) TfIcons.ChevronDown else TfIcons.ChevronRight,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = c.muted,
                                )
                            }
                        }
                    }
                } else {
                    item(key = "watch-sec:${section.title}", contentType = "watch-section") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = displayTitle,
                                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = when (section.title) {
                                    "Needs you" -> c.amber
                                    "Working" -> c.blue
                                    else -> c.muted
                                },
                            )
                            if (section.title == "Recent" && unreadIds.isNotEmpty()) {
                                ShelfUnreadBadge(count = unreadIds.size)
                            }
                        }
                    }
                }

                if (isExpanded) {
                    val limit = if (section.title in setOf("Recent", "Settled", "Archived")) 25 else section.threads.size
                    val shownThreads = section.threads.take(limit)
                    items(
                        items = shownThreads,
                        key = { "watch-row:${section.title}:${it.id}" },
                        contentType = { "watch-thread-card" },
                    ) { thread ->
                        val isUnread = thread.id in unreadIds
                        val driver = remember(thread.modelInstanceId, thread.providerInstanceId, thread.model, providerDriverById) {
                            val instanceId = thread.modelInstanceId ?: thread.providerInstanceId
                            instanceId?.let { providerDriverById[it] } ?: resolveDriverForThread(thread, state.providers)
                        }
                        val threadBrowsers = browserCountByThread[thread.id] ?: 0
                        WatchThreadCard(
                            environmentId = envId,
                            thread = thread,
                            projectTitle = projectsById[thread.projectId]?.title,
                            providerDriver = driver,
                            browserCount = threadBrowsers,
                            connection = state.connection,
                            unread = isUnread,
                            isArchived = section.title == "Archived" || thread.archived || thread.archivedAt != null,
                            now = now,
                            onClick = {
                                if (envId != null) readUi.onMarkRead(envId, thread.id, threadReadMarkTimestamp(thread))
                                onOpenThread(thread)
                            },
                        )
                    }
                }
            }
        }

        // Bottom quick action buttons
        item(key = "watch-actions-header", contentType = "watch-section") {
            WatchSectionTitle(tr("Actions", "快捷操作"))
        }
        if (state.canLaunchThreads && state.models.isNotEmpty()) {
            item(key = "watch-new-thread", contentType = "watch-action") {
                WatchActionPill(
                    label = tr("New thread", "新建对话"),
                    icon = TfIcons.Plus,
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    onClick = onOpenNewThread,
                )
            }
        }
        item(key = "watch-browser", contentType = "watch-action") {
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
        item(key = "watch-usage", contentType = "watch-action") {
            val qTint = overallLimitPct?.let { watchLimitTint(it, c) }
            val isWarn = overallLimitPct != null && overallLimitPct <= 30
            WatchActionPill(
                label = tr("Model limits", "模型剩余额度"),
                subtitle = overallLimitPct?.let { tr("Lowest $it% left · Tap for details", "最低剩余 $it% · 点此查看各模型") }
                    ?: tr("Check provider & model quotas", "查看各服务商与模型额度"),
                icon = TfIcons.Gauge,
                containerColor = if (isWarn && qTint != null) qTint.copy(alpha = 0.16f) else null,
                contentColor = if (isWarn && qTint != null) qTint else null,
                borderColor = if (isWarn && qTint != null) qTint.copy(alpha = 0.55f) else null,
                onClick = onOpenUsage,
            )
        }
        item(key = "watch-machines", contentType = "watch-action") {
            val sub = overallLimitPct?.let { tr("Limit $it% left · Machines & theme", "剩余额度 $it% · 设备与主题") }
                ?: tr("Switch machine & theme", "设备、主题与 SSH 连接")
            WatchActionPill(
                label = tr("Machines & settings", "设备与设置"),
                subtitle = sub,
                icon = TfIcons.Server,
                onClick = onOpenMachines,
            )
        }
        item(key = "watch-refresh", contentType = "watch-action") {
            WatchActionPill(
                label = tr("Refresh", "刷新列表"),
                icon = TfIcons.Refresh,
                onClick = onRefresh,
            )
        }
    }
}

private fun watchSectionDisplayTitle(title: String): String = when (title) {
    "Needs you" -> l10n("Needs you", "需要处理")
    "Pinned" -> l10n("Pinned", "已置顶")
    "Working" -> l10n("Working", "工作中")
    "Recent" -> l10n("Recent", "最近")
    "Unread" -> l10n("Unread", "未读")
    "Snoozed" -> l10n("Snoozed", "已推迟")
    "Settled" -> l10n("Settled", "已结束")
    "Archived" -> l10n("Archived", "已归档")
    else -> title
}

@Composable
private fun WatchThreadCard(
    environmentId: String?,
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
    val indicator = remember(thread, connection) { threadIndicator(thread, connection) }
    val needsYou = indicator.kind == "attention" || indicator.kind == "input"
    val working = indicator.kind == "working"
    val time = remember(thread.updatedAt, thread.status, thread.activityRunStatus, now, connection) {
        threadRowTime(thread, now, connection)
    }
    val title = thread.title.ifBlank { tr("Untitled thread", "未命名对话") }
    val preview = remember(thread.latestMessage) {
        thread.latestMessage.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
    }

    val border = remember(needsYou, working, unread, c.amber, c.blue, c.accent, c.line) {
        when {
            needsYou -> BorderStroke(1.2.dp, c.amber.copy(alpha = 0.72f))
            working -> BorderStroke(1.1.dp, c.blue.copy(alpha = 0.62f))
            unread -> BorderStroke(1.dp, c.accent.copy(alpha = 0.55f))
            else -> BorderStroke(1.dp, c.line)
        }
    }
    val titleStyle = remember(unread, needsYou, working, TrefoilType.rowTitle) {
        TrefoilType.rowTitle.copy(
            fontSize = 12.5.sp,
            fontWeight = if (unread || needsYou || working) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
    val previewStyle = remember(needsYou, TrefoilType.meta) {
        TrefoilType.meta.copy(
            fontSize = 10.5.sp,
            fontWeight = if (needsYou) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
    val metaStyle = remember(TrefoilType.meta) {
        TrefoilType.meta.copy(fontSize = 10.sp)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = c.s1,
        border = border,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                val avatarFallback = projectTitle?.takeIf { it.isNotBlank() } ?: title
                ThreadAvatarTile(
                    environmentId = environmentId,
                    threadId = thread.id,
                    fallbackTitle = avatarFallback,
                    size = 20.dp,
                    key = avatarFallback,
                )
                Text(
                    text = title,
                    style = titleStyle,
                    color = c.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (working) {
                    WorkingSpinner(size = 12.dp)
                } else if (needsYou) {
                    Box(Modifier.size(7.dp).background(c.amber, CircleShape))
                } else if (unread) {
                    Box(Modifier.size(7.dp).background(c.accent, CircleShape))
                }
            }
            if (needsYou) {
                Text(
                    text = indicator.label,
                    style = previewStyle,
                    color = c.amber,
                    maxLines = 1,
                )
            } else if (working) {
                Text(
                    text = preview ?: tr("Working…", "工作中…"),
                    style = previewStyle,
                    color = c.blue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (!preview.isNullOrBlank()) {
                Text(
                    text = preview,
                    style = previewStyle,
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
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (!providerDriver.isNullOrBlank()) {
                        ProviderMark(providerDriver, null, Modifier.size(11.dp))
                    }
                    val metaLabel = projectTitle?.takeIf { it.isNotBlank() } ?: thread.model?.takeIf { it.isNotBlank() }
                    if (!metaLabel.isNullOrBlank()) {
                        Text(
                            text = metaLabel,
                            style = metaStyle,
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (browserCount > 0) {
                        Icon(TfIcons.Screens, null, Modifier.size(11.dp), tint = c.blue)
                    }
                }
                if (isArchived) {
                    Text(
                        text = tr("Archived", "已归档"),
                        style = metaStyle,
                        color = c.muted,
                        maxLines = 1,
                    )
                } else if (unread) {
                    Text(
                        text = tr("Unread", "未读"),
                        style = metaStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = c.accent,
                        maxLines = 1,
                    )
                }
                if (time.isNotEmpty()) {
                    Text(
                        text = time,
                        style = metaStyle,
                        color = if (working) c.blue else c.muted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
