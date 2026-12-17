package com.tajchert.trefoil.ui.watch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.screens.*

/**
 * Dedicated Watch browser catalog & live remote control screen.
 * - Lists every browser tab and remote screen grouped by its owning thread.
 * - Tapping any browser opens the live interactive StreamWebView directly on the watch dial,
 *   with a clean floating top bar for Back / Refresh / Close.
 */
@Composable
internal fun WatchBrowserScreen(
    state: ClientState,
    viewerState: ScreenViewerState,
    focusThreadId: String?,
    onRefreshScreens: () -> Unit,
    onOpenScreen: (ScreenTarget) -> Unit,
    onCloseScreen: () -> Unit,
    isScreenAccessCurrent: (ScreenAccess) -> Boolean,
    onOpenThread: (String) -> Unit,
    onBack: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current

    LaunchedEffect(state.environment?.id, state.connection, viewerState.target) {
        if (viewerState.target == null && state.connection == ConnectionStatus.Connected && (state.canRead || state.canWrite)) {
            onRefreshScreens()
        }
    }

    val activeTarget = viewerState.target
    if (activeTarget != null) {
        WatchLiveBrowserViewer(
            state = state,
            viewerState = viewerState,
            target = activeTarget,
            isScreenAccessCurrent = isScreenAccessCurrent,
            onReload = { onOpenScreen(activeTarget) },
            onClose = onCloseScreen,
        )
        return
    }

    val listState = rememberLazyListState()
    val groups = remember(state.screens, state.threads, state.projects, focusThreadId) {
        groupScreensByThread(
            catalog = state.screens,
            threads = state.threads,
            projects = state.projects,
            currentThreadId = focusThreadId,
        )
    }
    val totalCount = remember(groups) { groups.sumOf { it.totalCount } }

    WatchPageScaffold(
        title = tr("Browser control", "浏览器控制"),
        subtitle = if (totalCount > 0) tr("$totalCount active", "$totalCount 个活跃画面") else state.environment?.name,
        statusDotColor = if (totalCount > 0) c.blue else c.muted,
        onBack = onBack,
        listState = listState,
        itemSpacing = 8.dp,
    ) {
        if (groups.isEmpty()) {
            item(key = "watch-browser-empty") {
                WatchCenteredNotice(
                    title = tr("No active browsers", "暂无活跃浏览器"),
                    body = tr("When an agent opens a browser or preview tab, it appears here grouped by thread.", "当代理打开浏览器或预览页时，会按会话分类显示在这里。"),
                    actionLabel = tr("Refresh", "刷新列表"),
                    onAction = onRefreshScreens,
                )
            }
        } else {
            groups.forEach { group ->
                item(key = "watch-browser-group:${group.threadId}") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 1.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenThread(group.threadId) }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = if (group.isCurrentThread) tr("Current · ${group.threadTitle}", "当前会话 · ${group.threadTitle}") else group.threadTitle,
                            style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = if (group.isCurrentThread) c.accent else c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(TfIcons.ChevronRight, null, Modifier.size(12.dp), tint = c.muted)
                    }
                }
                items(group.browsers, key = { "watch-b:${it.threadId}:${it.tabId}" }) { browser ->
                    val phase = browserLivePhase(browser)
                    val phaseColor = phase.color(c)
                    val host = shortBrowserHost(browser.url, browser.title)
                    Surface(
                        onClick = { onOpenScreen(browser) },
                        shape = RoundedCornerShape(18.dp),
                        color = c.s1,
                        border = BorderStroke(1.dp, if (phase == BrowserLivePhase.Loading || phase == BrowserLivePhase.Active) phaseColor.copy(alpha = 0.45f) else c.line),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(phaseColor.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(TfIcons.Screens, null, Modifier.size(14.dp), tint = phaseColor)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = browser.title.ifBlank { host },
                                    style = TrefoilType.rowTitle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                    color = c.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(Modifier.size(6.dp).background(phaseColor, CircleShape))
                                    Text(
                                        text = "${phase.label()} · $host",
                                        style = TrefoilType.meta.copy(fontSize = 10.sp),
                                        color = c.muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                items(group.devices, key = { "watch-d:${it.threadId}:${it.hostId}:${it.deviceId}" }) { device ->
                    WatchActionPill(
                        label = device.name.ifBlank { tr("Device screen", "设备画面") },
                        subtitle = tr("Interactive screen", "可交互远程画面"),
                        icon = TfIcons.Screens,
                        onClick = { onOpenScreen(device) },
                    )
                }
            }
            item(key = "watch-browser-refresh") {
                WatchActionPill(
                    label = tr("Refresh browsers", "刷新浏览器状态"),
                    icon = TfIcons.Refresh,
                    onClick = onRefreshScreens,
                )
            }
        }
    }
}

@Composable
private fun WatchLiveBrowserViewer(
    state: ClientState,
    viewerState: ScreenViewerState,
    target: ScreenTarget,
    isScreenAccessCurrent: (ScreenAccess) -> Boolean,
    onReload: () -> Unit,
    onClose: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val access = viewerState.access
    val environment = state.environment
    val connected = state.connection == ConnectionStatus.Connected &&
        environment != null &&
        environment.id == viewerState.environmentId &&
        (access == null || isScreenAccessCurrent(access))
    val title = when (target) {
        is ScreenTarget.Browser -> shortBrowserHost(target.url, target.title)
        is ScreenTarget.Device -> target.name.ifBlank { tr("Screen", "画面") }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = c.bg,
        contentColor = c.text,
    ) {
        Box(Modifier.fillMaxSize()) {
            when {
                viewerState.loading -> {
                    Column(
                        Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = c.accent)
                        Text(tr("Connecting browser…", "正在连接浏览器画面…"), style = TrefoilType.meta, color = c.muted)
                    }
                }
                viewerState.error != null -> {
                    Column(
                        Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(viewerState.error, style = TrefoilType.meta, color = c.red)
                        WatchActionPill(label = tr("Retry", "重试"), icon = TfIcons.Refresh, onClick = onReload)
                    }
                }
                access != null && environment != null && env.screenStreamContent != null -> {
                    env.screenStreamContent.invoke(
                        target,
                        access,
                        environment,
                        connected,
                        Modifier.fillMaxSize(),
                    )
                }
                else -> {
                    Column(
                        Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(tr("Live stream unavailable", "当前环境暂不支持实时流"), style = TrefoilType.meta, color = c.muted)
                    }
                }
            }

            // Floating compact top bar over the live stream (uses cached watch screen metrics & bezel-safe padding)
            val screenW = LocalWatchScreenMetrics.current.widthDp
            val sidePad = if (env.isRound) maxOf(24.dp, screenW * 0.13f) else 8.dp
            val topScrim = remember(c.bg) {
                Brush.verticalGradient(
                    colors = listOf(c.bg.copy(alpha = 0.94f), c.bg.copy(alpha = 0.65f), Color.Transparent),
                )
            }
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(topScrim)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Main).changes.forEach { it.consume() }
                            }
                        }
                    }
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = sidePad, end = sidePad, top = if (env.isRound) 18.dp else 4.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .tactileSpringPress(pressedScale = 0.90f)
                            .clip(CircleShape)
                            .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .background(c.s2.copy(alpha = 0.9f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(TfIcons.Back, tr("Back", "返回"), Modifier.size(14.dp), tint = c.text)
                        }
                    }
                    Text(
                        text = title,
                        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier
                            .size(36.dp)
                            .tactileSpringPress(pressedScale = 0.90f)
                            .clip(CircleShape)
                            .clickable(onClick = onReload),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .background(c.s2.copy(alpha = 0.9f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(TfIcons.Refresh, tr("Reload", "刷新"), Modifier.size(13.dp), tint = c.text)
                        }
                    }
                }
            }
        }
    }
}
