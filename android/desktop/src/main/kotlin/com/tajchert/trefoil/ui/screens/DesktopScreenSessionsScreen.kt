package com.tajchert.trefoil.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ScreenAccess
import com.tajchert.trefoil.core.model.ScreenCatalog
import com.tajchert.trefoil.core.model.ScreenTarget
import com.tajchert.trefoil.core.session.validateScreenAccess
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.AdaptiveSpec
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.TfTwoPane
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.maxContentWidth
import com.tajchert.trefoil.ui.adaptive.rememberTwoPaneState
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.platform.platformOpenExternalUrl
import com.tajchert.trefoil.ui.shell.PanelActionEffect
import com.tajchert.trefoil.ui.shell.SidePanelHost
import com.tajchert.trefoil.ui.tr
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Desktop screen sessions catalog and viewer. Replaces Android WebView streaming with session inspection and
 * launching the stream URL in the system default browser via [platformOpenExternalUrl].
 */
@Composable
fun ScreenSessionsScreen(
    state: ClientState,
    viewerState: ScreenViewerState,
    fullscreen: Boolean,
    onFullscreen: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (ScreenTarget) -> Unit,
    onClose: () -> Unit,
    onLeave: (() -> Unit)?,
    modifier: Modifier = Modifier,
    isAccessCurrent: (ScreenAccess) -> Boolean = { false },
    panel: SidePanelHost? = null,
    viewerContent: (@Composable (StreamController, (StreamViewerStatus) -> Unit) -> Unit)? = null,
) {
    val target = viewerState.target
    val access = viewerState.access
    val environment = state.environment
    val key = target?.key
    val controller = remember(key) { StreamController() }
    var status by remember(key, access) { mutableStateOf(StreamViewerStatus()) }
    var openedExternally by remember(key, access) { mutableStateOf(false) }
    val transportConnected = state.connection == ConnectionStatus.Connected && state.environment?.id == viewerState.environmentId
    val connected = transportConnected && (access == null || isAccessCurrent(access))
    val ready = connected && access?.interactive == true && status.phase == StreamPhase.Streaming
    val canInput = ready && status.inputConnected

    PlatformBackHandler(enabled = onLeave != null || fullscreen || target != null) {
        when {
            fullscreen -> onFullscreen(false)
            target != null -> onClose()
            else -> onLeave?.invoke()
        }
    }

    LaunchedEffect(state.environment?.id, state.selectedThreadId, state.connection, state.canRead, state.canWrite) {
        if (target == null && connectedForCatalog(state)) onRefresh()
    }

    val c = Tf.colors
    val viewer = ViewerContext(
        target = target,
        access = access,
        environment = environment,
        connected = connected,
        transportConnected = transportConnected,
        ready = ready,
        canInput = canInput,
        status = status,
        openedExternally = openedExternally,
        loading = viewerState.loading,
        error = viewerState.error,
        controller = controller,
        reconnect = { if (target != null) onOpen(target) },
        fullscreen = fullscreen,
        onFullscreen = onFullscreen,
        viewerContent = viewerContent,
        onStatus = { status = it },
        onExternalLaunchChanged = { openedExternally = it },
    )
    val stage = remember { movableContentOf { v: ViewerContext -> ViewerStage(v) } }
    val openFromCatalog: (ScreenTarget) -> Unit = { next ->
        if (next.key != key) {
            if (target != null) onClose()
            onOpen(next)
        }
    }
    val compactHeight = LocalCompactHeight.current

    BoxWithConstraints(modifier.fillMaxSize().background(c.screenBg)) {
        val wide = maxWidth.value >= ListDetailMinWidthDp && panel == null
        val readable = maxWidth.value >= AdaptiveSpec.MediumMinWidth
        if (wide && !fullscreen) {
            ListDetailLayout(state, viewerState.error, viewer, stage, compactHeight, onRefresh, onLeave, openFromCatalog)
        } else {
            SinglePaneLayout(state, viewerState.error, viewer, stage, readable, compactHeight, onRefresh, onOpen, onClose, onLeave, panel)
        }
    }
}

/**
 * Desktop replacement for Android [StreamWebView]. Distinguishes "ready to open in browser" from an active
 * in-app media stream and provides a one-click action to open the stream URL in the system default browser.
 */
@Composable
fun StreamWebView(
    target: ScreenTarget,
    access: ScreenAccess,
    environment: SavedEnvironment,
    connected: Boolean,
    controller: StreamController,
    onStatus: (StreamViewerStatus) -> Unit,
    modifier: Modifier = Modifier,
    onExternalLaunchChanged: (Boolean) -> Unit = {},
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val statusCallback by rememberUpdatedState(onStatus)
    val externalLaunchCallback by rememberUpdatedState(onExternalLaunchChanged)
    val allowed = connected && target == access.target && validateScreenAccess(access, environment)
    var openError by remember(access) { mutableStateOf(false) }
    var launchedExternal by remember(access) { mutableStateOf(false) }
    var copied by remember(access) { mutableStateOf(false) }
    val streamUrl = remember(access) { buildStreamBrowserUrl(access) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    val copyStreamUrl: () -> Unit = {
        clipboard.setText(AnnotatedString(streamUrl))
        copied = true
    }

    val launchInBrowser: () -> Boolean = {
        val ok = platformOpenExternalUrl(streamUrl)
        openError = !ok
        if (ok) {
            launchedExternal = true
            externalLaunchCallback(true)
        }
        ok
    }

    DisposableEffect(controller, streamUrl, allowed) {
        val lease = controller.attach { command ->
            if (!allowed) false
            else if (command == StreamCommand.Reload) {
                launchInBrowser()
                true
            } else {
                false
            }
        }
        onDispose { controller.detach(lease) }
    }

    LaunchedEffect(allowed, access, target) {
        if (allowed) {
            // Desktop does not maintain an embedded media stream; keep phase non-Streaming so UI does not fake a live stream dot.
            statusCallback(
                StreamViewerStatus(
                    phase = StreamPhase.Connecting,
                    inputConnected = false,
                    canOperate = false,
                ),
            )
        } else {
            launchedExternal = false
            externalLaunchCallback(false)
            statusCallback(StreamViewerStatus(phase = StreamPhase.Stopped))
        }
    }

    if (!allowed) return

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(c.screenBg)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier.size(40.dp).background(c.s2, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (target is ScreenTarget.Browser) Icons.Default.Language else Icons.Default.Smartphone,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = c.accent,
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(target.title, style = TrefoilType.rowTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(target.subtitle, style = TrefoilType.meta, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = c.s2,
                    border = BorderStroke(1.dp, c.line),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SelectionContainer(modifier = Modifier.weight(1f)) {
                            Text(
                                text = access.httpBase,
                                modifier = Modifier.padding(vertical = 4.dp),
                                style = TrefoilType.mono,
                                color = c.text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TfIconButton(
                            icon = if (copied) TfIcons.Check else Icons.Default.ContentCopy,
                            label = if (copied) tr("Copied", "已复制") else tr("Copy URL", "复制链接"),
                            onClick = copyStreamUrl,
                            tint = if (copied) c.green else c.muted,
                            iconSize = 18.dp,
                            tooltip = if (copied) tr("Copied", "已复制") else tr("Copy URL", "复制链接"),
                        )
                    }
                }

                Text(
                    text = if (launchedExternal) {
                        tr(
                            "Stream link opened in your system browser. Click below to open it again.",
                            "已在系统默认浏览器中打开串流链接，可随时点击下方按钮再次打开。",
                        )
                    } else {
                        tr(
                            "Ready to open · Desktop launches interactive screen streams in your system browser.",
                            "就绪待打开 · 桌面端将在系统默认浏览器中打开实时屏幕串流。",
                        )
                    },
                    style = TrefoilType.meta,
                    color = c.muted,
                )

                if (openError) {
                    Text(
                        text = tr("Unable to launch the system browser.", "无法拉起系统默认浏览器。"),
                        style = TrefoilType.meta,
                        color = c.red,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = copyStreamUrl) {
                        Icon(
                            imageVector = if (copied) TfIcons.Check else Icons.Default.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (copied) c.green else c.text,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (copied) tr("Copied", "已复制") else tr("Copy URL", "复制链接"),
                            color = if (copied) c.green else c.text,
                        )
                    }
                    Button(
                        onClick = { launchInBrowser() },
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Open Stream in Browser", "在浏览器中打开串流"))
                    }
                }
            }
        }
    }
}

private fun buildStreamBrowserUrl(access: ScreenAccess): String {
    if (access.query.isEmpty()) return access.httpBase
    val sep = if ('?' in access.httpBase) "&" else "?"
    val encodedQuery = access.query.entries.joinToString("&") { (key, value) ->
        "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
    }
    return access.httpBase + sep + encodedQuery
}

private class ViewerContext(
    val target: ScreenTarget?,
    val access: ScreenAccess?,
    val environment: SavedEnvironment?,
    val connected: Boolean,
    val transportConnected: Boolean,
    val ready: Boolean,
    val canInput: Boolean,
    val status: StreamViewerStatus,
    val openedExternally: Boolean,
    val loading: Boolean,
    val error: String?,
    val controller: StreamController,
    val reconnect: () -> Unit,
    val fullscreen: Boolean,
    val onFullscreen: (Boolean) -> Unit,
    val viewerContent: (@Composable (StreamController, (StreamViewerStatus) -> Unit) -> Unit)?,
    val onStatus: (StreamViewerStatus) -> Unit,
    val onExternalLaunchChanged: (Boolean) -> Unit,
) {
    val isDesktopExternalMode: Boolean get() = viewerContent == null
    val isLiveStreaming: Boolean get() = connected && !isDesktopExternalMode && status.phase == StreamPhase.Streaming
    val statusText: String
        get() = when {
            !connected -> l10n("Disconnected", "已断开")
            isDesktopExternalMode -> when {
                loading || access == null -> l10n("Preparing stream link…", "正在准备串流链接…")
                openedExternally -> l10n("Opened in system browser", "已在系统浏览器中打开")
                else -> l10n("Ready · open in browser", "就绪 · 待在浏览器中打开")
            }
            else -> viewerStatusText(connected, canInput, status)
        }
    val canReconnect: Boolean get() = transportConnected && !loading
}

private fun connectedForCatalog(state: ClientState) =
    state.connection == ConnectionStatus.Connected && (state.canRead || state.canWrite)

private val ScreenTarget.key: String
    get() = when (this) {
        is ScreenTarget.Browser -> "browser:$threadId:$tabId"
        is ScreenTarget.Device -> "device:$threadId:$hostId:$deviceId"
    }

private val ScreenTarget.title: String
    get() = when (this) {
        is ScreenTarget.Browser -> title.ifBlank { l10n("Browser", "浏览器") }
        is ScreenTarget.Device -> name.ifBlank { l10n("Device", "设备") }
    }

private val ScreenTarget.subtitle: String
    get() = when (this) {
        is ScreenTarget.Browser -> url
        is ScreenTarget.Device -> "${platform.uppercase(Locale.ROOT)} · $hostId"
    }

@Composable
private fun ViewerStage(v: ViewerContext) {
    val c = Tf.colors
    val target = v.target ?: return
    Box(Modifier.fillMaxSize().background(c.screenBg)) {
        if (v.access != null && v.environment != null) {
            if (v.viewerContent != null) v.viewerContent.invoke(v.controller, v.onStatus)
            else StreamWebView(
                target = target,
                access = v.access,
                environment = v.environment,
                connected = v.connected,
                controller = v.controller,
                onStatus = v.onStatus,
                modifier = Modifier.fillMaxSize(),
                onExternalLaunchChanged = v.onExternalLaunchChanged,
            )
        }
        val error = v.error ?: if (!v.connected) {
            tr("Reconnect to resume this screen.", "重新连接以恢复此屏幕。")
        } else {
            when (v.status.phase) {
                StreamPhase.Error, StreamPhase.Unauthorized, StreamPhase.Gone, StreamPhase.Stopped ->
                    v.status.detail ?: tr("Screen stream stopped. Reconnect to try again.", "屏幕串流已停止，请重新连接再试。")
                else -> null
            }
        }
        if (error != null) {
            Column(Modifier.align(Alignment.Center).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.VideocamOff, null, tint = c.muted)
                Text(error, Modifier.padding(vertical = 12.dp), color = c.text, style = MaterialTheme.typography.bodyMedium)
                Button(onClick = v.reconnect, enabled = v.canReconnect) { Text(tr("Reconnect stream", "重新连接串流")) }
            }
        } else if (v.loading || v.access == null || (!v.isDesktopExternalMode && v.status.phase == StreamPhase.Connecting)) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.size(28.dp))
                Text(tr("Connecting screen…", "正在连接屏幕…"), Modifier.padding(top = 12.dp), color = c.text)
            }
        }
    }
}

@Composable
private fun SinglePaneLayout(
    state: ClientState,
    error: String?,
    v: ViewerContext,
    stage: @Composable (ViewerContext) -> Unit,
    readable: Boolean,
    compactHeight: Boolean,
    onRefresh: () -> Unit,
    onOpen: (ScreenTarget) -> Unit,
    onClose: () -> Unit,
    onLeave: (() -> Unit)?,
    panel: SidePanelHost? = null,
) {
    val c = Tf.colors
    val target = v.target
    val compact = compactHeight && target != null
    val catalogInPanel = panel != null && target == null
    val refreshLabel = tr("Refresh screen sessions", "刷新屏幕会话")
    PanelActionEffect(panel, catalogInPanel, TfIcons.Refresh, refreshLabel, connectedForCatalog(state) && !state.screens.loading, onRefresh)
    Column(Modifier.fillMaxSize()) {
        if (!v.fullscreen && !catalogInPanel) {
            SessionsHeader(
                title = target?.title ?: tr("Screen sessions", "屏幕会话"),
                subtitle = if (compact) v.statusText else target?.subtitle ?: tr("Browser tabs and attached devices", "浏览器标签页与已连接设备"),
                back = if (target != null) BackAction(tr("Back to screen sessions", "返回屏幕会话列表"), onClose)
                else onLeave?.let { BackAction(tr("Back to conversations", "返回对话列表"), it) },
                modifier = if (target == null && readable) Modifier.maxContentWidth(CatalogReadableWidth) else Modifier.fillMaxWidth(),
                minHeight = if (compactHeight || panel != null) ViewerBarCompactHeight else 64.dp,
            ) {
                if (compact && v.access != null) {
                    TfIconButton(Icons.Default.Refresh, tr("Reconnect stream", "重新连接串流"), v.reconnect, enabled = v.canReconnect, tint = c.text)
                }
                if (target != null) {
                    TfIconButton(Icons.Default.Fullscreen, tr("Enter full screen", "进入全屏"), { v.onFullscreen(true) }, enabled = v.access != null, tint = c.text)
                } else {
                    TfIconButton(TfIcons.Refresh, refreshLabel, onRefresh, enabled = connectedForCatalog(state) && !state.screens.loading, iconSize = 22.dp)
                }
            }
            HorizontalDivider(color = c.line)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val threadBrowserUi = LocalThreadBrowserUi.current
            val jumpToThread: ((String) -> Unit)? = threadBrowserUi.onJumpToThread?.let { jump ->
                { tid -> jump(tid); onLeave?.invoke() }
            }
            if (target == null) {
                ScreenCatalogList(
                    state.screens, error, state.selectedThreadId != null, onOpen, Modifier.fillMaxSize(), readable = readable,
                    threads = state.threads, projects = state.projects, currentThreadId = state.selectedThreadId, onJumpToThread = jumpToThread,
                )
            } else {
                Box(Modifier.fillMaxSize()) {
                    stage(v)
                    if (v.fullscreen) {
                        Surface(
                            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                            shape = CircleShape,
                            color = c.s1.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, c.line),
                        ) {
                            TfIconButton(Icons.Default.FullscreenExit, tr("Exit full screen", "退出全屏"), { v.onFullscreen(false) }, tint = c.text)
                        }
                    }
                }
            }
        }
        if (target != null && !v.fullscreen) {
            HorizontalDivider(color = c.line)
            val statusDotColor = when {
                v.isLiveStreaming -> c.green
                v.isDesktopExternalMode && v.connected && v.openedExternally -> c.accent
                else -> c.muted
            }
            Surface(color = c.s1) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(statusDotColor, CircleShape))
                    Text(v.statusText, Modifier.padding(start = 8.dp).weight(1f), style = MaterialTheme.typography.labelSmall, color = c.text)
                    if (v.access != null) {
                        TfIconButton(Icons.Default.Refresh, tr("Reconnect stream", "重新连接串流"), v.reconnect, enabled = v.canReconnect, tint = c.text)
                    }
                }
            }
        }
    }
}

@Composable
private fun ListDetailLayout(
    state: ClientState,
    error: String?,
    v: ViewerContext,
    stage: @Composable (ViewerContext) -> Unit,
    compactHeight: Boolean,
    onRefresh: () -> Unit,
    onLeave: (() -> Unit)?,
    onChoose: (ScreenTarget) -> Unit,
) {
    val c = Tf.colors
    val target = v.target
    val barHeight = if (compactHeight) ViewerBarCompactHeight else ViewerBarHeight
    val paneState = rememberTwoPaneState(CatalogPaneWidth)
    TfTwoPane(
        paneState,
        CatalogPaneWidth,
        start = {
            Column(Modifier.fillMaxSize().background(c.screenBg)) {
                SessionsHeader(
                    tr("Screen sessions", "屏幕会话"),
                    tr("Browser tabs and attached devices", "浏览器标签页与已连接设备"),
                    onLeave?.let { BackAction(tr("Back to conversations", "返回对话列表"), it) },
                    Modifier.fillMaxWidth(),
                    if (compactHeight) ViewerBarCompactHeight else 64.dp,
                ) {
                    TfIconButton(TfIcons.Refresh, tr("Refresh screen sessions", "刷新屏幕会话"), onRefresh, enabled = connectedForCatalog(state) && !state.screens.loading, iconSize = 22.dp)
                }
                HorizontalDivider(color = c.line)
                val threadBrowserUi = LocalThreadBrowserUi.current
                val jumpToThread: ((String) -> Unit)? = threadBrowserUi.onJumpToThread?.let { jump ->
                    { tid -> jump(tid); onLeave?.invoke() }
                }
                ScreenCatalogList(
                    state.screens, error, state.selectedThreadId != null, onChoose, Modifier.weight(1f).fillMaxWidth(), selectedKey = target?.key,
                    threads = state.threads, projects = state.projects, currentThreadId = state.selectedThreadId, onJumpToThread = jumpToThread,
                )
            }
        },
        end = {
            if (target == null) {
                ViewerEmptyState(state.selectedThreadId != null, connectedForCatalog(state) && !state.screens.loading, onRefresh)
            } else {
                Column(Modifier.fillMaxSize()) {
                    ViewerTopBar(v, barHeight)
                    HorizontalDivider(color = c.line)
                    Box(Modifier.weight(1f).fillMaxWidth()) { stage(v) }
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
        minStartWidth = CatalogPaneWidth,
        maxStartWidth = CatalogPaneWidth,
        collapseBelow = null,
        locked = true,
    )
}

private class BackAction(val description: String, val onClick: () -> Unit)

@Composable
private fun SessionsHeader(
    title: String,
    subtitle: String,
    back: BackAction?,
    modifier: Modifier,
    minHeight: Dp = 64.dp,
    trailing: @Composable RowScope.() -> Unit,
) {
    val c = Tf.colors
    Row(modifier.heightIn(min = minHeight).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) TfIconButton(TfIcons.Back, back.description, back.onClick, iconSize = 22.dp, tint = c.text)
        Column(Modifier.weight(1f).padding(start = if (back != null) 4.dp else 12.dp)) {
            Text(title, style = TrefoilType.rowTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = TrefoilType.meta, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@Composable
private fun ViewerTopBar(v: ViewerContext, height: Dp) {
    val c = Tf.colors
    val target = v.target ?: return
    val statusDotColor = when {
        v.isLiveStreaming -> c.green
        v.isDesktopExternalMode && v.connected && v.openedExternally -> c.accent
        else -> c.muted
    }
    Row(
        Modifier.fillMaxWidth().height(height).background(c.s1).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(8.dp).background(statusDotColor, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(target.title, style = TrefoilType.rowTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(v.statusText, style = TrefoilType.meta, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (v.access != null) {
            TfIconButton(Icons.Default.Refresh, tr("Reconnect stream", "重新连接串流"), v.reconnect, enabled = v.canReconnect, tint = c.text)
        }
        TfIconButton(Icons.Default.Fullscreen, tr("Enter full screen", "进入全屏"), { v.onFullscreen(true) }, enabled = v.access != null, tint = c.text)
    }
}

@Composable
private fun ViewerEmptyState(hasThread: Boolean, canRefresh: Boolean, onRefresh: () -> Unit) {
    val c = Tf.colors
    Box(Modifier.fillMaxSize().background(c.screenBg), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 400.dp).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Devices, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Text(
                if (hasThread) tr("Choose a browser tab or device to view its screen.", "选择一个浏览器标签页或设备以查看其屏幕。")
                else tr("No conversation selected", "未选择对话"),
                Modifier.padding(top = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = c.muted,
                textAlign = TextAlign.Center,
            )
            if (hasThread) OutlinedButton(onClick = onRefresh, Modifier.padding(top = 16.dp), enabled = canRefresh) {
                Text(tr("Refresh sessions", "刷新会话"))
            }
        }
    }
}

internal fun screenCatalogColumns(widthDp: Float): Int =
    if (widthDp >= AdaptiveSpec.MediumMinWidth && widthDp < AdaptiveSpec.ExpandedMinWidth) 2 else 1

private val CatalogGridMaxWidth = CatalogReadableWidth

@Composable
internal fun ScreenCatalogList(
    catalog: ScreenCatalog,
    error: String?,
    hasThread: Boolean,
    open: (ScreenTarget) -> Unit,
    modifier: Modifier,
    selectedKey: String? = null,
    readable: Boolean = false,
    threads: List<com.tajchert.trefoil.core.model.ThreadSummary> = emptyList(),
    projects: List<com.tajchert.trefoil.core.model.Project> = emptyList(),
    currentThreadId: String? = null,
    onJumpToThread: ((String) -> Unit)? = null,
) {
    BoxWithConstraints(modifier) {
        val columns = screenCatalogColumns(maxWidth.value)
        val inner = when {
            columns > 1 -> Modifier.maxContentWidth(CatalogGridMaxWidth).fillMaxHeight()
            readable -> Modifier.maxContentWidth(CatalogReadableWidth).fillMaxHeight()
            else -> Modifier.fillMaxSize()
        }
        ScreenCatalogColumn(catalog, error, hasThread, open, inner, selectedKey, columns, threads, projects, currentThreadId, onJumpToThread)
    }
}

@Composable
private fun ScreenCatalogColumn(
    catalog: ScreenCatalog,
    error: String?,
    hasThread: Boolean,
    open: (ScreenTarget) -> Unit,
    modifier: Modifier,
    selectedKey: String?,
    columns: Int,
    threads: List<com.tajchert.trefoil.core.model.ThreadSummary>,
    projects: List<com.tajchert.trefoil.core.model.Project>,
    currentThreadId: String?,
    onJumpToThread: ((String) -> Unit)?,
) {
    val grid = columns > 1
    var currentOnly by rememberSaveable { mutableStateOf(false) }
    val allGroups = remember(catalog, threads, projects, currentThreadId) {
        groupScreensByThread(catalog, threads, projects, currentThreadId)
    }
    val visibleGroups = remember(allGroups, currentOnly) {
        if (currentOnly) allGroups.filter { it.isCurrentThread } else allGroups
    }
    val allCount = remember(allGroups) { allGroups.sumOf { it.totalCount } }
    val currentCount = remember(allGroups) { allGroups.firstOrNull { it.isCurrentThread }?.totalCount ?: 0 }

    LazyColumn(
        modifier,
        contentPadding = if (grid) PaddingValues(horizontal = 20.dp, vertical = 16.dp) else PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(if (grid) 12.dp else 10.dp),
    ) {
        if (catalog.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        (catalog.error ?: error)?.let { message ->
            item { Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        if (currentThreadId != null && allCount > 0) {
            item(key = "catalog-filter") {
                ScreenCatalogFilterBar(
                    currentOnly = currentOnly,
                    onSelectCurrentOnly = { currentOnly = it },
                    allCount = allCount,
                    currentCount = currentCount,
                )
            }
        }
        if (!hasThread && allCount == 0 && !catalog.loading) {
            item {
                Text(
                    tr("Choose a conversation or open a browser in T3 Code to see live tabs here.", "选择一个对话或在 T3 Code 中打开浏览器，即可在此按会话查看实时页面。"),
                    Modifier.padding(vertical = 24.dp),
                )
            }
        }
        if (catalog.loaded && !catalog.loading && visibleGroups.isEmpty() && (hasThread || allCount > 0)) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Devices, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        if (currentOnly && allCount > 0) tr("No browser or device in this thread", "当前会话暂无浏览器或设备")
                        else tr("No screen sessions yet", "暂无屏幕会话"),
                        Modifier.padding(top = 16.dp),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (currentOnly && allCount > 0) tr("Switch to By thread to view $allCount active session(s) in other threads.", "切换到「按会话分类」可查看其他会话中正在运行的 $allCount 个页面。")
                        else tr("Open a browser or attach a device in T3 Code, then refresh here.", "在 T3 Code 中打开浏览器或连接设备后，在此处刷新即可查看。"),
                        Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        visibleGroups.forEach { group ->
            item(key = "group:${group.threadId}") {
                ThreadScreenGroupHeader(group = group, onJumpToThread = onJumpToThread)
            }
            val groupTargets: List<ScreenTarget> = group.browsers + group.devices
            if (!grid) {
                items(groupTargets, key = { "${group.threadId}:${it.key}" }) { target ->
                    ScreenSessionRow(target, open, selectedKey?.let { selected -> selected == target.key }, threadLabel = group.threadTitle)
                }
            } else {
                items(groupTargets.chunked(columns), key = { row -> "${group.threadId}:${row.first().key}" }) { row ->
                    ScreenSessionGridRow(row, columns, open, selectedKey, threadLabel = group.threadTitle)
                }
            }
        }
    }
}

@Composable
private fun ScreenSessionGridRow(row: List<ScreenTarget>, columns: Int, open: (ScreenTarget) -> Unit, selectedKey: String?, threadLabel: String? = null) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        row.forEach {
            ScreenSessionRow(it, open, selectedKey?.let { selected -> selected == it.key }, Modifier.weight(1f).fillMaxHeight(), singleLineSubtitle = true, threadLabel = threadLabel)
        }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun ScreenSessionRow(
    target: ScreenTarget,
    open: (ScreenTarget) -> Unit,
    isSelected: Boolean? = null,
    modifier: Modifier = Modifier,
    singleLineSubtitle: Boolean = false,
    threadLabel: String? = null,
) {
    val c = Tf.colors
    val highlighted = isSelected == true
    Surface(
        onClick = { open(target) },
        modifier = modifier
            .then(if (isSelected == null) Modifier else Modifier.semantics(mergeDescendants = true) { selected = isSelected })
            .focusRing()
            .handPointer(),
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = if (highlighted) BorderStroke(2.dp, c.accent) else BorderStroke(1.dp, c.line),
    ) {
        Box(propagateMinConstraints = true) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.size(40.dp).background(c.s2, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Icon(if (target is ScreenTarget.Browser) Icons.Default.Language else Icons.Default.Smartphone, null, Modifier.size(20.dp), tint = c.text)
                }
                Column(Modifier.weight(1f)) {
                    Text(target.title, style = TrefoilType.rowTitle, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        target.subtitle,
                        style = if (target is ScreenTarget.Browser) TrefoilType.mono else TrefoilType.meta,
                        color = c.muted,
                        maxLines = if (singleLineSubtitle) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (target is ScreenTarget.Browser) BrowserLiveMetaRow(target, threadLabel)
                }
                Icon(TfIcons.ChevronRight, tr("View screen", "查看屏幕"), Modifier.size(20.dp), tint = c.muted)
            }
        }
    }
}

internal fun streamConfiguration(target: ScreenTarget, access: ScreenAccess): JsonObject = buildJsonObject {
    put("access", buildJsonObject {
        put("httpBase", access.httpBase)
        put("wsBase", access.wsBase)
        put("query", buildJsonObject { access.query.forEach { (key, value) -> put(key, value) } })
        put("credentials", false)
    })
    when (target) {
        is ScreenTarget.Browser -> {
            put("threadId", target.threadId)
            put("tabId", target.tabId)
            put("interactive", access.interactive && target.interactive)
            put("background", "#101014")
        }
        is ScreenTarget.Device -> {
            put("platform", target.platform)
            put("deviceId", target.deviceId)
            put("serveSimOnly", target.serveSimOnly)
            put("videoOnly", !access.interactive)
        }
    }
}

internal fun streamCommandScript(target: ScreenTarget, command: StreamCommand): String? {
    if (target is ScreenTarget.Device) {
        val button = when (command) {
            StreamCommand.Home -> "home"
            StreamCommand.Back -> if (target.platform == "android") "back" else return null
            StreamCommand.AppSwitcher -> "appSwitcher"
            StreamCommand.Rotate -> if (target.platform == "ios") "rotate" else return null
            else -> null
        }
        if (button != null) return "if(window.__trefoilCanInput?.())window.T3DeviceStream?.command('$button'); true;"
        if (command is StreamCommand.Text && target.platform == "android" && !target.serveSimOnly &&
            command.value.isNotEmpty() && command.value.toByteArray(Charsets.UTF_8).size <= 18000
        ) {
            val text = JsonPrimitive(command.value).toString()
            return "if(window.__trefoilCanInput?.())window.T3DeviceStream?.text($text); true;"
        }
        return null
    }
    val input = buildJsonObject {
        when (command) {
            StreamCommand.BrowserBack -> { put("type", "history"); put("delta", -1) }
            StreamCommand.BrowserForward -> { put("type", "history"); put("delta", 1) }
            StreamCommand.Reload -> put("type", "reload")
            StreamCommand.TakeControl -> put("type", "takeControl")
            StreamCommand.ReleaseControl -> put("type", "releaseControl")
            is StreamCommand.Text -> {
                if (command.value.length !in 1..65536) return null
                put("type", "text"); put("text", command.value)
            }
            is StreamCommand.Navigate -> {
                val uri = runCatching { URI(command.url) }.getOrNull() ?: return null
                if (uri.scheme !in setOf("https", "http") || uri.host == null || uri.rawUserInfo != null) return null
                put("type", "navigate"); put("url", command.url)
            }
            is StreamCommand.BrowserKey -> {
                if (command.key.length > 64 || command.code.length > 64 || command.keyCode !in 0..255) return null
                val common = buildJsonObject {
                    put("type", "key"); put("key", command.key); put("code", command.code)
                    put("keyCode", command.keyCode); put("modifiers", 0)
                }
                val down = JsonObject(common + ("action" to JsonPrimitive("down")))
                val up = JsonObject(common + ("action" to JsonPrimitive("up")))
                return "if(window.__trefoilCanInput?.()){window.T3PreviewStream?.command($down);window.T3PreviewStream?.command($up);} true;"
            }
            is StreamCommand.Dialog -> {
                if ((command.promptText?.length ?: 0) > 65536) return null
                put("type", "dialog"); put("accept", command.accept); command.promptText?.let { put("promptText", it) }
            }
            else -> return null
        }
    }
    val guard = if (command == StreamCommand.TakeControl) "true" else "window.__trefoilCanInput?.()"
    return "if($guard)window.T3PreviewStream?.command($input); true;"
}
