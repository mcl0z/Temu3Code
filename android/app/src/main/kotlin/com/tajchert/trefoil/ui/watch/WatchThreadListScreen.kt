package com.tajchert.trefoil.ui.watch

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.isIndefiniteSnooze
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private enum class WatchListFilter { All, NeedsYou, Working, Unread, Settled, Archived }

/**
 * Watch home screen styled closely after the phone [ThreadListUi] / [ThreadListParts]:
 * - Top compact pill bar with All / Quota ring / Needs you / Working / Unread / Settled / Archived.
 * - Collapsible shelf headers (`ShelfLabel` style) with unread badge & right-aligned count + chevron.
 * - Clean borderless flat list rows (`ThreadAvatarTile` + title/time + single-line preview +
 *   project/branch/provider mark meta row) separated by subtle indented dividers so 3-4 threads fit
 *   comfortably per screen on round watch dials.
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
    onLoadOlderThreads: (String?) -> Unit = {},
    limitOrder: List<String> = emptyList(),
) {
    val c = Tf.colors
    val readUi = LocalThreadReadUi.current
    val listState = rememberLazyListState()
    var filter by rememberSaveable { mutableStateOf(WatchListFilter.All) }
    var collapsedShelves by rememberSaveable { mutableStateOf(emptyList<String>()) }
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
    val limitArcs = rememberLimitArcs(state.providers, limitOrder)
    val shownLimitArcs = remember(limitArcs) { shownLimitArcs(limitArcs) }
    val tightestLimitArc = remember(shownLimitArcs) { tightestLimitArc(shownLimitArcs) }
    val fixedClock = LocalFixedClock.current
    // Isolated minute clock: parent never reads .longValue so minute ticks only recompose leaf time text nodes.
    val sharedMinuteClock = remember(fixedClock) { mutableLongStateOf(fixedClock ?: System.currentTimeMillis()) }
    PlatformForegroundEffect(fixedClock) {
        if (fixedClock != null) {
            sharedMinuteClock.longValue = fixedClock
            return@PlatformForegroundEffect
        }
        while (isActive) {
            val currentMs = System.currentTimeMillis()
            sharedMinuteClock.longValue = currentMs
            val remainingMs = (60_000L - Math.floorMod(currentMs, 60_000L)).coerceIn(1_000L, 60_000L)
            delay(remainingMs)
        }
    }
    val epochCache = remember {
        object : LinkedHashMap<String, Long>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > 256
        }
    }
    var snoozeTick by remember { mutableIntStateOf(0) }
    val snoozeDeadlines = remember(state.threads) {
        state.threads.mapNotNull { thread ->
            val raw = thread.snoozedUntil?.takeUnless(::isIndefiniteSnooze) ?: return@mapNotNull null
            epochCache[raw] ?: validThreadInstant(raw)?.also { epochCache[raw] = it }
        }.sorted()
    }
    var lastSnoozeCheckedAt by remember(state.threads, fixedClock) {
        mutableLongStateOf(fixedClock ?: System.currentTimeMillis())
    }
    PlatformForegroundEffect(snoozeDeadlines, fixedClock) {
        if (fixedClock != null || snoozeDeadlines.isEmpty()) return@PlatformForegroundEffect
        while (isActive) {
            val currentMs = System.currentTimeMillis()
            if (snoozeDeadlines.any { it in (lastSnoozeCheckedAt + 1)..currentMs }) {
                lastSnoozeCheckedAt = currentMs
                snoozeTick++
            }
            val nextDeadline = snoozeDeadlines.firstOrNull { it > currentMs } ?: break
            delay((nextDeadline - currentMs).coerceAtLeast(1L))
            val wokeAt = System.currentTimeMillis()
            lastSnoozeCheckedAt = wokeAt
            snoozeTick++
        }
    }

    val older = state.olderSettled
    val olderUnloaded = remember(older, state.threads) { older?.unloaded(null, state.threads) ?: 0 }
    val olderHidden = remember(older, state.threads) { older?.hidden(null, state.threads) ?: 0 }
    val olderCanLoadMore = remember(older, state.threads) { older?.canLoadMore(null, state.threads) == true }
    val olderStatus = older?.pages?.get(null)?.status ?: OlderSettledStatus.Ready
    val olderLoadedCount = older?.pages?.get(null)?.loaded ?: 0

    val derivedShelves = remember(state.threads, older, olderCanLoadMore, envId, fixedClock, snoozeTick) {
        val snapshotNow = fixedClock ?: System.currentTimeMillis()
        val shelves = threadShelves(state.threads, snapshotNow)
        val rawAllSections = threadSections(shelves, ThreadFilter.All)
        val allSections = if (older == null) {
            rawAllSections
        } else {
            val fitted = rawAllSections.map { section ->
                if (section.title == "Settled") section.copy(threads = section.threads.filter { older.listsSettled(it, null) }) else section
            }
            val withSettled = if (olderCanLoadMore && fitted.none { it.title == "Settled" }) {
                val at = fitted.indexOfFirst { it.title == "Archived" }.takeIf { it >= 0 } ?: fitted.size
                fitted.toMutableList().apply { add(at, ThreadSection("Settled", emptyList(), folded = true)) }
            } else {
                fitted
            }
            withSettled.filter { it.threads.isNotEmpty() || (it.title == "Settled" && olderCanLoadMore) }
        }
        val sectionMap = allSections.associateBy { it.title }
        val needsChipThreads = threadSections(shelves, ThreadFilter.NeedsYou).flatMap { it.threads }
        val workingThreads = threadSections(shelves, ThreadFilter.Working).flatMap { it.threads }
        WatchDerivedShelves(allSections, sectionMap, needsChipThreads, workingThreads)
    }
    val allSections = derivedShelves.allSections
    val sectionMap = derivedShelves.sectionMap
    val needsThreads = derivedShelves.needsThreads
    val workingThreads = derivedShelves.workingThreads

    val recentThreads = sectionMap["Recent"]?.threads.orEmpty()
    val settledThreads = sectionMap["Settled"]?.threads.orEmpty()
    val archivedThreads = sectionMap["Archived"]?.threads.orEmpty()
    val totalActiveCount = remember(allSections, olderUnloaded, olderHidden) {
        allSections.filterNot { it.title == "Archived" }.sumOf { it.threads.size } + olderUnloaded + olderHidden
    }

    val unreadIds = remember(recentThreads, envId, readUi.readWatermarks, fixedClock) {
        if (envId == null) emptySet()
        else {
            val snapshotNow = fixedClock ?: System.currentTimeMillis()
            recentThreads.filter { t ->
                isThreadUnreadInRecent(envId, t, readUi.readWatermarks, snapshotNow)
            }.mapTo(HashSet()) { it.id }
        }
    }

    val syncing = threadListSyncing(state, isRefreshing)
    val syncLabel = threadListSyncLabel(state, isRefreshing)
    val statusColor = when {
        state.connection == ConnectionStatus.Connecting || state.connection == ConnectionStatus.Reconnecting -> c.amber
        state.connection == ConnectionStatus.Connected && syncing -> c.blue
        state.connection == ConnectionStatus.Connected -> c.accent
        else -> c.red
    }
    val machineTitle = state.environment?.name?.takeIf { it.isNotBlank() } ?: "Temu3Code"
    val subtitleText = when {
        state.connection == ConnectionStatus.Connecting -> tr("Connecting…", "正在连接…")
        state.connection == ConnectionStatus.Reconnecting -> tr("Reconnecting…", "正在重连…")
        syncing -> tr("Syncing…", "正在同步…")
        state.connection == ConnectionStatus.Connected -> when {
            needsThreads.isNotEmpty() -> tr("${needsThreads.size} need you", "${needsThreads.size} 个待处理")
            workingThreads.isNotEmpty() -> tr("${workingThreads.size} working", "${workingThreads.size} 个处理中")
            else -> null
        }
        state.connection == ConnectionStatus.Disconnected -> tr("Disconnected", "未连接")
        else -> tr("Connection error", "连接异常")
    }

    val watchRecentFloorMillis = remember(recentThreads) { maxRecentSortMillis(recentThreads) }
    val allSectionsWithPromotions = remember(allSections, envId, readUi.recentPromotions) {
        if (envId.isNullOrBlank() || readUi.recentPromotions.isEmpty()) allSections
        else allSections.map { section ->
            if (section.title != "Recent" || section.folded) section
            else section.copy(
                threads = orderRecentEntriesWithPromotions(
                    items = section.threads,
                    recentPromotions = readUi.recentPromotions,
                    keyOf = { threadReadKey(envId, it.id) },
                    activityMillisOf = ::threadRecentSortMillis,
                ),
            )
        }
    }

    val visibleSections: List<ThreadSection> = remember(
        filter, allSectionsWithPromotions, needsThreads, workingThreads, recentThreads, unreadIds, settledThreads, archivedThreads, olderCanLoadMore,
    ) {
        when (filter) {
            WatchListFilter.All -> allSectionsWithPromotions
            WatchListFilter.NeedsYou -> listOf(ThreadSection("Needs you", needsThreads)).filter { it.threads.isNotEmpty() }
            WatchListFilter.Working -> listOf(ThreadSection("Working", workingThreads)).filter { it.threads.isNotEmpty() }
            WatchListFilter.Unread -> listOf(ThreadSection("Unread", recentThreads.filter { it.id in unreadIds })).filter { it.threads.isNotEmpty() }
            WatchListFilter.Settled -> listOf(ThreadSection("Settled", settledThreads, folded = false)).filter { it.threads.isNotEmpty() || olderCanLoadMore }
            WatchListFilter.Archived -> listOf(ThreadSection("Archived", archivedThreads, folded = false)).filter { it.threads.isNotEmpty() }
        }
    }

    val showLoadingBar = syncing
    val animationsOff = rememberAnimationsOff()
    val providers = state.providers
    val connection = state.connection

    val shownThreadsBySection = remember(visibleSections, filter, olderLoadedCount) {
        visibleSections.associate { section ->
            val limit = when {
                filter != WatchListFilter.All -> section.threads.size
                section.title == "Settled" && olderLoadedCount > 0 -> section.threads.size
                section.title in CAPPED_WATCH_SECTIONS -> 25
                else -> section.threads.size
            }
            section.title to if (section.threads.size <= limit) section.threads else section.threads.take(limit)
        }
    }
    val outlinesBySection: Map<String, Map<ThreadSummary, ThreadGroupRow>> = remember(
        visibleSections,
        shownThreadsBySection,
        filter,
        collapsedShelves,
        settledExpanded,
        archivedExpanded,
    ) {
        buildMap(visibleSections.size) {
            for (section in visibleSections) {
                val isQuietFolded = section.folded && filter == WatchListFilter.All
                val isOpen = when {
                    isQuietFolded && section.title == "Settled" -> settledExpanded
                    isQuietFolded && section.title == "Archived" -> archivedExpanded
                    filter == WatchListFilter.All -> section.title !in collapsedShelves
                    else -> true
                }
                if (isOpen) {
                    val threads = shownThreadsBySection[section.title].orEmpty()
                    if (threads.isNotEmpty()) put(section.title, threadGroupRows(threads))
                }
            }
        }
    }
    val hasActiveSpinners = remember(
        syncing,
        visibleSections,
        shownThreadsBySection,
        filter,
        collapsedShelves,
        settledExpanded,
        archivedExpanded,
        connection,
        animationsOff,
    ) {
        if (animationsOff) return@remember false
        if (syncing) return@remember true
        visibleSections.any { section ->
            val isQuietFolded = section.folded && filter == WatchListFilter.All
            val isOpen = when {
                isQuietFolded && section.title == "Settled" -> settledExpanded
                isQuietFolded && section.title == "Archived" -> archivedExpanded
                filter == WatchListFilter.All -> section.title !in collapsedShelves
                else -> true
            }
            if (!isOpen) return@any false
            shownThreadsBySection[section.title].orEmpty().any { thread ->
                threadIndicator(thread, connection).kind == "working"
            }
        }
    }

    val baseRowTitle = TrefoilType.rowTitle
    val baseMeta = TrefoilType.meta
    val rowStyles = remember(baseRowTitle, baseMeta) {
        WatchThreadRowStyles(
            heading = baseMeta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
            titleMedium = baseRowTitle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
            titleSemiBold = baseRowTitle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
            preview = baseMeta.copy(fontSize = 10.5.sp),
            previewSemiBold = baseMeta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
            meta = baseMeta.copy(fontSize = 9.8.sp),
            timeNormal = baseMeta.copy(
                fontSize = 9.8.sp,
                fontWeight = FontWeight.Normal,
                fontFeatureSettings = "tnum",
            ),
            timeMedium = baseMeta.copy(
                fontSize = 9.8.sp,
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
        )
    }

    val currentEnvId by rememberUpdatedState(envId)
    val currentReadUi by rememberUpdatedState(readUi)
    val currentUnreadIds by rememberUpdatedState(unreadIds)
    val currentRecentFloor by rememberUpdatedState(watchRecentFloorMillis)
    val currentOnOpenThread by rememberUpdatedState(onOpenThread)
    val onThreadClick = remember {
        { thread: ThreadSummary ->
            val activeEnvId = currentEnvId
            if (activeEnvId != null) {
                if (thread.id in currentUnreadIds) {
                    currentReadUi.onPromoteUnreadToRecent(activeEnvId, thread.id, threadReadMarkTimestamp(thread), currentRecentFloor)
                } else {
                    currentReadUi.onMarkRead(activeEnvId, thread.id, threadReadMarkTimestamp(thread))
                }
            }
            currentOnOpenThread(thread)
        }
    }

    val itemFadeInSpec = remember(animationsOff) {
        if (animationsOff) null else tween<Float>(durationMillis = 170, easing = EmphasizedDecelerate)
    }
    val itemFadeOutSpec = remember(animationsOff) {
        if (animationsOff) null else tween<Float>(durationMillis = 130, easing = EmphasizedAccelerate)
    }
    val itemPlacementSpec = remember(animationsOff) {
        if (animationsOff) null else TfMotion.SpatialIntOffsetSpring
    }
    val chipColorSpec = remember(animationsOff) {
        if (animationsOff) snap<Color>() else tween<Color>(160, easing = EmphasizedDecelerate)
    }

    val sharedSpinnerAngle = rememberSharedWorkingSpinnerAngle(hasActiveSpinners)
    CompositionLocalProvider(LocalSharedWorkingSpinnerAngle provides sharedSpinnerAngle) {
        WatchPageScaffold(
            title = machineTitle,
            subtitle = subtitleText,
            statusDotColor = statusColor,
            listState = listState,
            itemSpacing = 4.dp,
            trailing = {
                Box(
                    Modifier
                        .size(30.dp)
                        .tactileSpringPress(pressedScale = 0.92f)
                        .clip(CircleShape)
                        .background(c.s2)
                        .clickable(onClick = onOpenMachines),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TfIcons.Server, tr("Machines & settings", "设备与设置"), Modifier.size(15.dp), tint = c.text)
                }
            },
        ) {
        if (state.environment == null && savedEnvironments.isEmpty()) {
            item(key = "watch-connect-notice", contentType = "watch-notice") {
                WatchCenteredNotice(
                    title = tr("Connect T3 Code", "连接 T3 Code"),
                    body = tr("Connect over SSH or pair with a link directly on your watch.", "直接在手表上通过 SSH 或配对链接连接机器。"),
                    actionLabel = tr("Connect over SSH", "通过 SSH 连接"),
                    onAction = onOpenSsh,
                )
            }
            item(key = "watch-pair-btn", contentType = "watch-action") {
                WatchActionPill(
                    label = tr("Pair with link", "配对链接连接"),
                    icon = TfIcons.Link,
                    onClick = onOpenMachines,
                )
            }
            return@WatchPageScaffold
        }

        if (showLoadingBar) {
            item(key = "watch-loading", contentType = "watch-loading") {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(3.dp),
                    color = c.blue,
                    trackColor = c.s2,
                )
            }
        }

        // Phone-aligned compact horizontal filter pills (All + live quota + status shelves)
        item(key = "watch-metrics", contentType = "watch-metrics") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 4.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // "All N" inverted pill matching phone's TfChip
                val allSelected = filter == WatchListFilter.All
                val allBg by animateColorAsState(
                    targetValue = if (allSelected) c.text else Color.Transparent,
                    animationSpec = chipColorSpec,
                    label = "watchAllBg",
                )
                val allBorder by animateColorAsState(
                    targetValue = if (allSelected) Color.Transparent else c.line,
                    animationSpec = chipColorSpec,
                    label = "watchAllBorder",
                )
                val allTextColor by animateColorAsState(
                    targetValue = if (allSelected) c.bg else c.text,
                    animationSpec = chipColorSpec,
                    label = "watchAllText",
                )
                val allCountColor by animateColorAsState(
                    targetValue = (if (allSelected) c.bg else c.muted).copy(alpha = 0.85f),
                    animationSpec = chipColorSpec,
                    label = "watchAllCount",
                )
                Surface(
                    modifier = Modifier
                        .heightIn(min = 28.dp)
                        .tactileSpringPress(pressedScale = 0.94f)
                        .clip(CircleShape)
                        .clickable { filter = WatchListFilter.All },
                    shape = CircleShape,
                    color = allBg,
                    border = if (allBorder.alpha > 0.01f) BorderStroke(1.dp, allBorder) else null,
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = tr("All", "全部"),
                            style = TrefoilType.meta.copy(
                                fontSize = 11.sp,
                                fontWeight = if (allSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = allTextColor,
                            maxLines = 1,
                        )
                        if (totalActiveCount > 0) {
                            RollingNumberText(
                                value = totalActiveCount,
                                style = TrefoilType.meta.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = allCountColor,
                            )
                        }
                    }
                }
                if (shownLimitArcs.isNotEmpty() || overallLimitPct != null) {
                    val displayPct = tightestLimitArc?.remainingPercent ?: overallLimitPct ?: 0
                    val qTint = tightestLimitArc?.pace?.color(c) ?: watchLimitTint(displayPct, c)
                    Surface(
                        modifier = Modifier
                            .heightIn(min = 28.dp)
                            .tactileSpringPress(pressedScale = 0.94f)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenUsage),
                        shape = CircleShape,
                        color = if (displayPct <= 30) qTint.copy(alpha = 0.16f) else c.s2,
                        border = BorderStroke(1.dp, qTint.copy(alpha = if (displayPct <= 30) 0.65f else 0.45f)),
                    ) {
                        Row(
                            Modifier.padding(horizontal = if (shownLimitArcs.isNotEmpty()) 7.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (shownLimitArcs.isNotEmpty()) {
                                LimitRings(arcs = shownLimitArcs, sizeDp = 18.dp)
                            } else {
                                WatchQuotaRingIcon(percent = displayPct, color = qTint, size = 12.dp)
                            }
                            RollingNumberText(
                                value = displayPct,
                                suffix = "%",
                                style = TrefoilType.meta.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = qTint,
                            )
                        }
                    }
                }
                WatchMetricChip(
                    label = tr("Need", "需要处理"),
                    count = needsThreads.size,
                    dotColor = c.amber,
                    selected = filter == WatchListFilter.NeedsYou,
                    onClick = { filter = if (filter == WatchListFilter.NeedsYou) WatchListFilter.All else WatchListFilter.NeedsYou },
                )
                WatchMetricChip(
                    label = tr("Working", "处理中"),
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
                if (settledThreads.isNotEmpty() || olderCanLoadMore) {
                    WatchMetricChip(
                        label = tr("Settled", "已结束"),
                        count = settledThreads.size + olderUnloaded + olderHidden,
                        dotColor = c.muted,
                        selected = filter == WatchListFilter.Settled,
                        onClick = { filter = if (filter == WatchListFilter.Settled) WatchListFilter.All else WatchListFilter.Settled },
                    )
                }
                if (archivedThreads.isNotEmpty() || filter == WatchListFilter.Archived) {
                    WatchMetricChip(
                        label = tr("Archived", "归档"),
                        count = archivedThreads.size,
                        dotColor = c.muted,
                        selected = filter == WatchListFilter.Archived,
                        onClick = { filter = if (filter == WatchListFilter.Archived) WatchListFilter.All else WatchListFilter.Archived },
                    )
                }
            }
        }

        if (showLoadingBar && visibleSections.isNotEmpty()) {
            item(key = "watch-syncing-pill", contentType = "watch-syncing-pill") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .testTag("watch-syncing-pill"),
                    shape = RoundedCornerShape(14.dp),
                    color = c.blue.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, c.blue.copy(alpha = 0.28f)),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Md3MorphingLoadingIndicator(size = 14.dp, color = c.blue)
                        Text(
                            text = syncLabel,
                            style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                            color = c.blue,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (visibleSections.isEmpty()) {
            if ((filter == WatchListFilter.All && syncing) || (syncing && state.threads.isEmpty())) {
                item(key = "watch-syncing", contentType = "watch-notice") {
                    WatchCenteredNotice(
                        title = syncLabel,
                        body = tr("Syncing with ${state.environment?.name ?: "host"}…", "正在与 ${state.environment?.name ?: "主机"} 同步…"),
                        showSpinner = true,
                    )
                }
            } else if (state.environment != null && state.connection != ConnectionStatus.Connected && state.threads.isEmpty()) {
                item(key = "watch-offline", contentType = "watch-notice") {
                    WatchCenteredNotice(
                        title = tr("Not connected", "尚未连接"),
                        body = tr("Reconnect to sync threads from ${state.environment?.name ?: "host"}.", "重新连接后将同步 ${state.environment?.name ?: "主机"} 的对话。"),
                    )
                }
            } else {
                item(key = "watch-empty", contentType = "watch-notice") {
                    WatchCenteredNotice(
                        title = when (filter) {
                            WatchListFilter.All -> tr("No active threads", "暂无对话")
                            WatchListFilter.Archived -> tr("No archived threads", "暂无已归档对话")
                            WatchListFilter.Settled -> tr("No settled threads", "暂无已结束对话")
                            WatchListFilter.Working -> tr("Nothing running", "暂无处理中任务")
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
                val isQuietFolded = section.folded && filter == WatchListFilter.All
                val isOpen = when {
                    isQuietFolded && section.title == "Settled" -> settledExpanded
                    isQuietFolded && section.title == "Archived" -> archivedExpanded
                    filter == WatchListFilter.All -> section.title !in collapsedShelves
                    else -> true
                }
                val displayTitle = watchSectionDisplayTitle(section.title)
                val shelfUnread = if (section.title == "Recent") unreadIds.size else 0
                val shelfCount = section.threads.size + if (section.title == "Settled") olderUnloaded + olderHidden else 0

                item(key = "watch-sec:${section.title}", contentType = "watch-section") {
                    WatchPhoneShelfHeader(
                        title = displayTitle,
                        rawTitle = section.title,
                        count = shelfCount,
                        open = isOpen,
                        quietFoldedStyle = isQuietFolded,
                        unreadCount = shelfUnread,
                        toggleEnabled = filter == WatchListFilter.All,
                        animationsOff = animationsOff,
                        modifier = Modifier.animateItem(
                            fadeInSpec = itemFadeInSpec,
                            placementSpec = itemPlacementSpec,
                            fadeOutSpec = itemFadeOutSpec,
                        ),
                        onToggle = {
                            when {
                                isQuietFolded && section.title == "Settled" -> settledExpanded = !settledExpanded
                                isQuietFolded && section.title == "Archived" -> archivedExpanded = !archivedExpanded
                                filter == WatchListFilter.All -> {
                                    collapsedShelves = if (section.title in collapsedShelves) {
                                        collapsedShelves - section.title
                                    } else {
                                        collapsedShelves + section.title
                                    }
                                }
                            }
                        },
                    )
                }

                if (isOpen) {
                    val shownThreads = shownThreadsBySection[section.title].orEmpty()
                    val outlines = outlinesBySection[section.title].orEmpty()
                    itemsIndexed(
                        items = shownThreads,
                        key = { _, it -> "watch-row:${section.title}:${it.id}" },
                        contentType = { _, _ -> "watch-thread-row" },
                    ) { index, thread ->
                        val isUnread = thread.id in unreadIds
                        val driver = remember(thread.modelInstanceId, thread.providerInstanceId, thread.model, providerDriverById, providers) {
                            val instanceId = thread.modelInstanceId ?: thread.providerInstanceId
                            instanceId?.let { providerDriverById[it] } ?: resolveDriverForThread(thread, providers)
                        }
                        val threadBrowsers = browserCountByThread[thread.id] ?: 0
                        val rowOutline = outlines[thread]
                        val nextOutline = shownThreads.getOrNull(index + 1)?.let { outlines[it] }
                        val showDivider = index < shownThreads.lastIndex &&
                            rowOutline?.isLast != true &&
                            nextOutline?.heading == null
                        WatchPhoneStyleThreadRow(
                            environmentId = envId,
                            thread = thread,
                            projectTitle = projectsById[thread.projectId]?.title,
                            providerDriver = driver,
                            browserCount = threadBrowsers,
                            connection = connection,
                            unread = isUnread,
                            isArchived = section.title == "Archived" || thread.archived || thread.archivedAt != null,
                            showBottomDivider = showDivider,
                            outline = rowOutline,
                            minuteClock = sharedMinuteClock,
                            styles = rowStyles,
                            animationsOff = animationsOff,
                            modifier = Modifier.animateItem(
                                fadeInSpec = itemFadeInSpec,
                                placementSpec = itemPlacementSpec,
                                fadeOutSpec = itemFadeOutSpec,
                            ),
                            onThreadClick = onThreadClick,
                        )
                    }
                    if (section.title == "Settled" && olderCanLoadMore && (filter == WatchListFilter.All || filter == WatchListFilter.Settled)) {
                        item(key = "watch-older-settled", contentType = "watch-older") {
                            WatchLoadOlderThreadsPill(
                                unloaded = olderUnloaded,
                                status = olderStatus,
                                enabled = connection == ConnectionStatus.Connected,
                                animationsOff = animationsOff,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = itemFadeInSpec,
                                    placementSpec = itemPlacementSpec,
                                    fadeOutSpec = itemFadeOutSpec,
                                ),
                                onLoadOlder = { onLoadOlderThreads(null) },
                            )
                        }
                    }
                }
            }
        }

        // Bottom quick action buttons
        item(key = "watch-actions-spacer", contentType = "watch-spacer") {
            Spacer(Modifier.height(4.dp))
        }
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
}

private val CAPPED_WATCH_SECTIONS = setOf("Recent", "Settled", "Archived")

@Composable
private fun WatchLoadOlderThreadsPill(
    unloaded: Int,
    status: OlderSettledStatus,
    enabled: Boolean,
    animationsOff: Boolean,
    modifier: Modifier = Modifier,
    onLoadOlder: () -> Unit,
) {
    val c = Tf.colors
    val loading = status == OlderSettledStatus.Loading
    val failed = status == OlderSettledStatus.Failed
    val clickable = enabled && !loading
    val label = when {
        loading -> tr("Loading…", "加载中…")
        failed -> tr("Retry", "重试")
        unloaded > 0 -> tr("Load older ($unloaded)", "加载更早对话 ($unloaded)")
        else -> tr("Load older", "加载更早对话")
    }
    val containerColor = when {
        failed -> c.red.copy(alpha = 0.14f)
        else -> c.s2
    }
    val borderColor = when {
        failed -> c.red.copy(alpha = 0.55f)
        else -> c.line
    }
    val contentColor = when {
        failed -> c.red
        !clickable -> c.muted
        else -> c.text
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp)
            .tactileSpringPress(enabled = clickable, pressedScale = 0.95f)
            .clip(CircleShape)
            .clickable(enabled = clickable, onClick = onLoadOlder),
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                WorkingSpinner(size = 12.dp, animated = !animationsOff)
                Spacer(Modifier.width(6.dp))
            } else if (failed) {
                Icon(TfIcons.Refresh, null, Modifier.size(13.dp), tint = contentColor)
                Spacer(Modifier.width(5.dp))
            }
            RollingNumericText(
                text = label,
                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = contentColor,
                overflow = TextOverflow.Ellipsis,
                allowTrailingEllipsis = true,
            )
        }
    }
}

@Immutable
private data class WatchThreadRowStyles(
    val heading: TextStyle,
    val titleMedium: TextStyle,
    val titleSemiBold: TextStyle,
    val preview: TextStyle,
    val previewSemiBold: TextStyle,
    val meta: TextStyle,
    val timeNormal: TextStyle,
    val timeMedium: TextStyle,
)

private fun firstNonBlankLine(text: String): String? {
    val len = text.length
    var i = 0
    while (i < len) {
        val lineStart = i
        while (i < len && text[i] != '\n' && text[i] != '\r') {
            i++
        }
        var s = lineStart
        while (s < i && text[s].isWhitespace()) s++
        var e = i
        while (e > s && text[e - 1].isWhitespace()) e--
        if (s < e) {
            return if (s == 0 && e == len) text else text.substring(s, e)
        }
        if (i < len) {
            if (text[i] == '\r' && i + 1 < len && text[i + 1] == '\n') i += 2 else i++
        }
    }
    return null
}

private data class WatchDerivedShelves(
    val allSections: List<ThreadSection>,
    val sectionMap: Map<String, ThreadSection>,
    val needsThreads: List<ThreadSummary>,
    val workingThreads: List<ThreadSummary>,
)

private fun watchSectionDisplayTitle(title: String): String = when (title) {
    "Needs you" -> l10n("Needs you", "需要处理")
    "Pinned" -> l10n("Pinned", "已置顶")
    "Working" -> l10n("Working", "处理中")
    "Recent" -> l10n("Recent", "最近")
    "Unread" -> l10n("Unread", "未读")
    "Snoozed" -> l10n("Snoozed", "已推迟")
    "Settled" -> l10n("Settled", "已结束")
    "Archived" -> l10n("Archived", "已归档")
    else -> title
}

/**
 * Phone-style collapsible shelf header mirroring `ShelfLabel` and `FoldedShelfRow`:
 * single-weight start group (dot/icon + title + unread badge) with right-aligned count + chevron.
 */
@Composable
private fun WatchPhoneShelfHeader(
    title: String,
    rawTitle: String,
    count: Int,
    open: Boolean,
    quietFoldedStyle: Boolean,
    unreadCount: Int,
    toggleEnabled: Boolean = true,
    animationsOff: Boolean = false,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    val c = Tf.colors
    val dotColor = when (rawTitle) {
        "Needs you" -> c.amber
        "Working" -> c.blue
        else -> null
    }
    val chevronRotation = animateFloatAsState(
        targetValue = if (open) 90f else 0f,
        animationSpec = if (animationsOff) snap() else TfMotion.SpatialSpring,
        label = "watchShelfChevron",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .tactileSpringPress(enabled = toggleEnabled, pressedScale = 0.97f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = toggleEnabled, onClick = onToggle)
            .padding(horizontal = 4.dp, vertical = if (quietFoldedStyle) 8.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (dotColor != null) {
                Box(Modifier.size(6.dp).background(dotColor, CircleShape))
            }
            Text(
                text = title,
                style = TrefoilType.section.copy(
                    fontSize = 11.sp,
                    fontWeight = if (quietFoldedStyle) FontWeight.Medium else FontWeight.SemiBold,
                ),
                color = dotColor ?: c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (quietFoldedStyle) {
                RollingNumberText(
                    value = count,
                    style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                    color = c.muted.copy(alpha = 0.8f),
                )
            } else if (unreadCount > 0) {
                ShelfUnreadBadge(count = unreadCount)
            }
        }
        if (!quietFoldedStyle && !open) {
            RollingNumberText(
                value = count,
                style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                color = c.muted,
            )
        }
        if (quietFoldedStyle || toggleEnabled) {
            Icon(
                imageVector = TfIcons.ChevronRight,
                contentDescription = null,
                modifier = Modifier
                    .size(13.dp)
                    .graphicsLayer { rotationZ = chevronRotation.value },
                tint = if (quietFoldedStyle || !open) c.muted else c.muted.copy(alpha = 0.55f),
            )
        }
    }
}

@Composable
private fun WatchThreadRowTimeText(
    thread: ThreadSummary,
    connection: ConnectionStatus,
    minuteClock: State<Long>,
    working: Boolean,
    needsYou: Boolean,
    unread: Boolean,
    styles: WatchThreadRowStyles,
) {
    val c = Tf.colors
    val now = minuteClock.value
    val time = remember(thread, now, connection) {
        threadRowTime(thread, now, connection)
    }
    if (time.isNotEmpty()) {
        RollingNumericText(
            text = time,
            style = if (working || needsYou || unread) styles.timeMedium else styles.timeNormal,
            color = when {
                working -> c.blue
                needsYou -> c.amber
                unread -> c.accent
                else -> c.muted
            },
        )
    }
}

/**
 * Clean borderless phone-style thread row tailored for compact watch screens:
 * - Left: 28dp rounded project/thread avatar tile (with a subtle 2.5dp accent edge bar for attention/working/unread).
 * - Top line: single-line title + right-aligned live status indicator & relative timestamp.
 * - Middle line: single-line latest message preview (or amber action-needed label + preview).
 * - Bottom line: project title + git branch + browser indicator, with official [ProviderMark] anchored at end.
 */
@Composable
private fun WatchPhoneStyleThreadRow(
    environmentId: String?,
    thread: ThreadSummary,
    projectTitle: String?,
    providerDriver: String?,
    browserCount: Int,
    connection: ConnectionStatus,
    unread: Boolean,
    isArchived: Boolean,
    showBottomDivider: Boolean,
    outline: ThreadGroupRow? = null,
    minuteClock: State<Long>,
    styles: WatchThreadRowStyles,
    animationsOff: Boolean,
    modifier: Modifier = Modifier,
    onThreadClick: (ThreadSummary) -> Unit,
) {
    val c = Tf.colors
    val indicator = remember(thread, connection) { threadIndicator(thread, connection) }
    val needsYou = indicator.kind == "attention" || indicator.kind == "input"
    val working = indicator.kind == "working"
    val offlineKind = indicator.kind in ThreadConnectionKinds
    val title = thread.title.ifBlank { tr("Untitled thread", "未命名对话") }
    val preview = remember(thread.latestMessage) { firstNonBlankLine(thread.latestMessage) }
    val accentBarColor = when {
        needsYou -> c.amber
        working -> c.blue
        unread -> c.accent
        else -> null
    }
    val titleStyle = if (unread || needsYou || working) styles.titleSemiBold else styles.titleMedium
    val previewStyle = styles.preview
    val metaStyle = styles.meta
    val handleClick = remember(onThreadClick, thread) {
        { onThreadClick(thread) }
    }

    val grouped = outline != null
    val groupColorSpec = remember(outline?.icon) { threadGroupColorSpec(threadGroupIconColor(outline?.icon)) }
    val groupLineColor = remember(c.line, c.isDark, groupColorSpec) {
        groupColorSpec?.line(c.isDark) ?: c.line.copy(alpha = 0.85f)
    }
    val groupLineModifier = remember(grouped, groupLineColor) {
        if (!grouped) {
            Modifier
        } else {
            Modifier.drawWithCache {
                val strokeWidth = 1.dp.toPx()
                val x = 5.dp.toPx() + strokeWidth / 2f
                val start = Offset(x, 0f)
                val end = Offset(x, size.height)
                onDrawBehind {
                    drawLine(
                        color = groupLineColor,
                        start = start,
                        end = end,
                        strokeWidth = strokeWidth,
                    )
                }
            }
        }
    }

    Column(modifier.fillMaxWidth()) {
        outline?.heading?.let { headingText ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 6.dp, top = 5.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (outline.icon != null) {
                    ThreadGroupIconView(icon = outline.icon, size = 14.dp)
                }
                Text(
                    text = headingText,
                    style = styles.heading,
                    color = groupColorSpec?.foreground(c.isDark) ?: c.text.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .then(groupLineModifier)
                .padding(start = if (grouped) 8.dp else 0.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = handleClick),
        ) {
            if (accentBarColor != null) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .padding(vertical = 8.dp)
                        .size(width = 2.5.dp, height = 22.dp)
                        .background(accentBarColor, RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp)),
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = if (accentBarColor != null) 7.dp else 4.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val avatarFallback = projectTitle?.takeIf { it.isNotBlank() } ?: title
                ThreadAvatarTile(
                    environmentId = environmentId,
                    threadId = thread.id,
                    fallbackTitle = avatarFallback,
                    size = 28.dp,
                    key = avatarFallback,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    // Top line: title + live dot/spinner + relative time (mirrors phone ThreadRow)
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = title,
                            style = titleStyle,
                            color = if (isArchived) c.muted else c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            when {
                                working -> WorkingSpinner(size = 10.dp, animated = !animationsOff)
                                needsYou -> Box(Modifier.size(6.dp).background(c.amber, CircleShape))
                                unread -> Box(Modifier.size(6.dp).background(c.accent, CircleShape))
                            }
                            WatchThreadRowTimeText(
                                thread = thread,
                                connection = connection,
                                minuteClock = minuteClock,
                                working = working,
                                needsYou = needsYou,
                                unread = unread,
                                styles = styles,
                            )
                        }
                    }

                    // Middle line: preview / attention status / offline hint
                    when {
                        offlineKind -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(TfIcons.WifiOff, null, Modifier.size(10.dp), tint = c.muted)
                            Text(
                                text = if (preview != null) "${indicator.label} · $preview" else indicator.label,
                                style = previewStyle,
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        needsYou -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = indicator.label,
                                style = styles.previewSemiBold,
                                color = c.amber,
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (preview != null) {
                                Text(
                                    text = " · $preview",
                                    style = previewStyle,
                                    color = c.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                        }
                        preview != null -> Text(
                            text = preview,
                            style = previewStyle,
                            color = if (working) c.blue.copy(alpha = 0.9f) else c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        working -> Text(
                            text = tr("Working…", "处理中…"),
                            style = previewStyle,
                            color = c.blue,
                            maxLines = 1,
                        )
                        indicator.kind == "error" -> Text(
                            text = indicator.label,
                            style = previewStyle,
                            color = c.red,
                            maxLines = 1,
                        )
                    }

                    // Bottom meta line: project + branch + browser icon on start, provider mark at end
                    val metaLabel = projectTitle?.takeIf { it.isNotBlank() }
                    val branch = thread.branch?.takeIf { it.isNotBlank() }
                    if (metaLabel != null || branch != null || browserCount > 0 || !providerDriver.isNullOrBlank() || isArchived) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (metaLabel != null) {
                                    Text(
                                        text = metaLabel,
                                        style = metaStyle,
                                        color = c.muted.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                }
                                if (branch != null) {
                                    Icon(TfIcons.Branch, null, Modifier.size(10.dp), tint = c.muted.copy(alpha = 0.75f))
                                    Text(
                                        text = branch,
                                        style = metaStyle,
                                        color = c.muted.copy(alpha = 0.75f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                }
                                if (browserCount > 0) {
                                    Icon(TfIcons.Screens, null, Modifier.size(10.dp), tint = c.blue)
                                }
                                if (isArchived) {
                                    Text(
                                        text = tr("Archived", "已归档"),
                                        style = metaStyle,
                                        color = c.muted,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (!providerDriver.isNullOrBlank()) {
                                ProviderMark(providerDriver, null, Modifier.size(12.dp))
                            }
                        }
                    }
                }
            }
        }
        if (showBottomDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = if (grouped) 48.dp else 40.dp, end = 4.dp),
                thickness = 0.5.dp,
                color = c.line.copy(alpha = 0.55f),
            )
        }
        if (outline?.isLast == true) {
            Spacer(Modifier.height(3.dp))
        }
    }
}
