package com.tajchert.trefoil.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import org.jetbrains.skia.Image as SkiaImage
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ThreadForkPoint
import com.tajchert.trefoil.core.model.ThreadTarget
import com.tajchert.trefoil.core.model.closesComposer
import com.tajchert.trefoil.core.model.selectedHandoff
import com.tajchert.trefoil.handoffUi
import com.tajchert.trefoil.mcpSignInUi
import com.tajchert.trefoil.pastedKeysBlockedReason
import com.tajchert.trefoil.threadAdoption
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.adaptive.ProvideWindowFold
import com.tajchert.trefoil.ui.addproject.ProjectAddUi
import com.tajchert.trefoil.ui.diff.ChangesUi
import com.tajchert.trefoil.ui.issues.IssuesUi
import com.tajchert.trefoil.ui.platform.DesktopBackDispatcher
import com.tajchert.trefoil.ui.platform.DesktopWindowMetrics
import com.tajchert.trefoil.ui.platform.LocalDesktopBackDispatcher
import com.tajchert.trefoil.ui.platform.LocalDesktopWindowMetrics
import com.tajchert.trefoil.ui.platform.desktopSaveFeedbackHandler
import com.tajchert.trefoil.ui.pr.PullRequestUi
import com.tajchert.trefoil.ui.settings.AppThemeMode
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.SettingsActions
import com.tajchert.trefoil.ui.shell.DesktopWindowChrome
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import java.awt.AWTKeyStroke
import java.awt.CheckboxMenuItem
import java.awt.Color as AwtColor
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Font as AwtFont
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.KeyboardFocusManager
import java.awt.MenuItem
import java.awt.MouseInfo
import java.awt.Point
import java.awt.PopupMenu
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.InputEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.awt.event.WindowStateListener
import java.awt.image.BufferedImage
import java.io.File
import java.util.Properties
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.imageio.ImageIO
import javax.swing.RootPaneContainer
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

private val NoOpBooleanCallback: (Boolean) -> Unit = {}
private val DropOverlayCardShape = RoundedCornerShape(18.dp)
private const val DEFAULT_WINDOW_WIDTH = 1280
private const val DEFAULT_WINDOW_HEIGHT = 840
private const val MIN_WINDOW_WIDTH = 760
private const val MIN_WINDOW_HEIGHT = 540
private const val WINDOW_GEOMETRY_DEBOUNCE_MS = 400L
private const val DESKTOP_TITLE_BAR_HEIGHT_DP = 38f
private const val MAC_TRAFFIC_LIGHT_INSET_DP = 76f
private const val DESKTOP_OVERLAY_PREWARM_DELAY_MS = 800L

private val desktopOverlayClassesPrewarmed = AtomicBoolean(false)
private val DESKTOP_OVERLAY_PREWARM_TOKEN_CLASSES = arrayOf(
    "androidx.compose.material3.tokens.ListTokens",
    "androidx.compose.material3.tokens.MenuTokens",
    "androidx.compose.material3.tokens.ElevationTokens",
    "androidx.compose.material3.tokens.ColorSchemeKeyTokens",
    "androidx.compose.material3.tokens.ShapeKeyTokens",
    "androidx.compose.material3.tokens.TypographyKeyTokens",
)
private val DESKTOP_OVERLAY_PREWARM_CLASSES = arrayOf(
    "androidx.compose.material3.SkikoMenu_skikoKt",
    "androidx.compose.material3.MenuKt",
    "androidx.compose.material3.MenuDefaults",
    "androidx.compose.material3.DropdownMenuPositionProvider",
    "androidx.compose.ui.window.Popup_skikoKt",
    "androidx.compose.ui.window.ComposeSceneLayerMeasurePolicyKt",
    "androidx.compose.ui.scene.CanvasLayersComposeSceneImpl\$AttachedComposeSceneLayer",
    "androidx.compose.ui.layout.EmptyLayout_skikoKt",
    "com.tajchert.trefoil.ui.DesignSystemKt",
    "com.tajchert.trefoil.ui.ThreadListPartsKt",
    "com.tajchert.trefoil.ui.ContextWindowMeterKt",
    "com.tajchert.trefoil.ui.diff.DiffViewerKt",
)

private fun prewarmDesktopOverlayClasses() {
    if (!desktopOverlayClassesPrewarmed.compareAndSet(false, true)) return
    val cl = DesktopAppModel::class.java.classLoader
        ?: Thread.currentThread().contextClassLoader
        ?: return
    for (name in DESKTOP_OVERLAY_PREWARM_TOKEN_CLASSES) {
        runCatching { Class.forName(name, true, cl) }
    }
    for (name in DESKTOP_OVERLAY_PREWARM_CLASSES) {
        runCatching { Class.forName(name, false, cl) }
    }
}

private val IS_MAC_OS: Boolean = System.getProperty("os.name").orEmpty().let {
    it.contains("mac", ignoreCase = true) || it.contains("darwin", ignoreCase = true)
}
private val IS_WINDOWS: Boolean = System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)

private fun isJbrCustomTitleBarAvailable(): Boolean = runCatching {
    val jbrClass = Class.forName("com.jetbrains.JBR")
    val supported = jbrClass.getMethod("isWindowDecorationsSupported").invoke(null) as? Boolean
    supported == true
}.getOrDefault(false)

private fun installJbrCustomTitleBar(window: java.awt.Window, heightDp: Float, isDark: Boolean): Any? = runCatching {
    val jbrClass = Class.forName("com.jetbrains.JBR")
    val decorations = jbrClass.getMethod("getWindowDecorations").invoke(null) ?: return@runCatching null
    val decClass = decorations.javaClass
    val titleBar = runCatching { decClass.getMethod("createCustomTitleBar").invoke(decorations) }
        .getOrElse { decClass.getMethod("newCustomTitleBar").invoke(decorations) }
        ?: return@runCatching null
    val tbClass = titleBar.javaClass
    runCatching { tbClass.getMethod("setHeight", Float::class.javaPrimitiveType).invoke(titleBar, heightDp) }
    runCatching { tbClass.getMethod("putProperty", String::class.java, Any::class.java).invoke(titleBar, "controls.dark", isDark) }
    val setMethod = decClass.methods.firstOrNull { method ->
        method.name == "setCustomTitleBar" && method.parameterCount == 2 &&
            method.parameterTypes[0].isAssignableFrom(window.javaClass)
    } ?: return@runCatching null
    setMethod.invoke(decorations, window, titleBar)
    titleBar
}.getOrNull()

private fun updateJbrTitleBarDarkMode(titleBar: Any?, isDark: Boolean) {
    if (titleBar == null) return
    runCatching {
        titleBar.javaClass.getMethod("putProperty", String::class.java, Any::class.java)
            .invoke(titleBar, "controls.dark", isDark)
    }
}

private fun detectMacFullscreen(window: java.awt.Window, placement: WindowPlacement): Boolean {
    if (placement == WindowPlacement.Fullscreen) return true
    if (!IS_MAC_OS || !window.isShowing) return false
    val gc = window.graphicsConfiguration ?: return false
    val screen = gc.bounds
    val bounds = window.bounds
    return bounds.width >= screen.width &&
        bounds.height >= screen.height &&
        abs(bounds.x - screen.x) <= 2 &&
        abs(bounds.y - screen.y) <= 2 &&
        window.insets.top == 0
}

internal data class ResolvedWindowGeometry(
    val width: Int,
    val height: Int,
    val position: WindowPosition,
    val savedX: Int?,
    val savedY: Int?,
    val maximized: Boolean,
)

private fun resolveInitialWindowGeometry(saved: DesktopWindowGeometry): ResolvedWindowGeometry {
    val usableScreens = runCatching {
        val toolkit = Toolkit.getDefaultToolkit()
        GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { device ->
            val config = device.defaultConfiguration
            val bounds = Rectangle(config.bounds)
            val insets = runCatching { toolkit.getScreenInsets(config) }.getOrNull()
            if (insets != null) {
                bounds.x += insets.left
                bounds.y += insets.top
                bounds.width = (bounds.width - insets.left - insets.right).coerceAtLeast(320)
                bounds.height = (bounds.height - insets.top - insets.bottom).coerceAtLeast(240)
            }
            bounds
        }
    }.getOrDefault(emptyList())

    return resolveWindowGeometry(saved, usableScreens)
}

internal fun resolveWindowGeometry(saved: DesktopWindowGeometry, usableScreens: List<Rectangle>): ResolvedWindowGeometry {
    val rawW = saved.width.coerceAtLeast(MIN_WINDOW_WIDTH)
    val rawH = saved.height.coerceAtLeast(MIN_WINDOW_HEIGHT)

    if (saved.x != null && saved.y != null && usableScreens.isNotEmpty()) {
        val candidate = Rectangle(saved.x, saved.y, rawW, rawH)
        val matchingScreen = usableScreens.firstOrNull { screen ->
            val inter = screen.intersection(candidate)
            !inter.isEmpty && inter.width >= 160 && inter.height >= 100
        }
        if (matchingScreen != null) {
            val clampedW = minOf(rawW, matchingScreen.width)
            val clampedH = minOf(rawH, matchingScreen.height)
            val maxX = (matchingScreen.x + matchingScreen.width - clampedW).coerceAtLeast(matchingScreen.x)
            val maxY = (matchingScreen.y + matchingScreen.height - clampedH).coerceAtLeast(matchingScreen.y)
            val clampedX = saved.x.coerceIn(matchingScreen.x, maxX)
            val clampedY = saved.y.coerceIn(matchingScreen.y, maxY)
            return ResolvedWindowGeometry(
                width = clampedW,
                height = clampedH,
                position = WindowPosition(clampedX.dp, clampedY.dp),
                savedX = clampedX,
                savedY = clampedY,
                maximized = saved.maximized,
            )
        }
        // Saved coordinates are off-screen (e.g. disconnected external monitor): fall back to centered default.
        return ResolvedWindowGeometry(
            width = minOf(DEFAULT_WINDOW_WIDTH, usableScreens.first().width),
            height = minOf(DEFAULT_WINDOW_HEIGHT, usableScreens.first().height),
            position = WindowPosition.Aligned(Alignment.Center),
            savedX = null,
            savedY = null,
            maximized = saved.maximized,
        )
    }

    val primary = usableScreens.firstOrNull()
    val fallbackW = primary?.let { minOf(rawW, it.width) } ?: rawW
    val fallbackH = primary?.let { minOf(rawH, it.height) } ?: rawH
    return ResolvedWindowGeometry(
        width = fallbackW,
        height = fallbackH,
        position = WindowPosition.Aligned(Alignment.Center),
        savedX = null,
        savedY = null,
        maximized = saved.maximized,
    )
}

private fun loadOrRenderTrayIconImage(): Image {
    val resourceImg = runCatching {
        Thread.currentThread().contextClassLoader
            ?.getResourceAsStream("icons/temu3code.png")
            ?.use { ImageIO.read(it) }
    }.getOrNull()
    if (resourceImg != null) return resourceImg
    return renderFallbackTrayIconImage(64)
}

private fun renderFallbackTrayIconImage(size: Int): BufferedImage {
    val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        val pad = (size * 0.06f).toInt().coerceAtLeast(1)
        val boxSize = size - pad * 2
        val arc = (size * 0.28f).toInt()
        g.color = AwtColor(0x16, 0x1B, 0x26)
        g.fillRoundRect(pad, pad, boxSize, boxSize, arc, arc)
        g.color = AwtColor(0x5B, 0x8C, 0xFF)
        g.drawRoundRect(pad, pad, boxSize - 1, boxSize - 1, arc, arc)
        val fontSize = (size * 0.44f).toInt().coerceAtLeast(10)
        g.font = AwtFont(AwtFont.SANS_SERIF, AwtFont.BOLD, fontSize)
        val fm = g.fontMetrics
        val label = "T3"
        val tx = (size - fm.stringWidth(label)) / 2
        val ty = (size - fm.height) / 2 + fm.ascent
        g.color = AwtColor(0xF5, 0xF7, 0xFA)
        g.drawString(label, tx, ty)
    } finally {
        g.dispose()
    }
    return img
}

private fun formatFolderPathForComposer(dir: File): String {
    val path = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
    return if (path.any(Char::isWhitespace)) "\"$path\"" else path
}

private class DesktopAppUpdatePrefsStore(
    private val file: File = File(defaultDesktopDataDir(), "app-updates.properties"),
) : AppUpdatePrefsStore {
    private val lock = Any()

    private fun loadPropsLocked(): Properties {
        val props = Properties()
        if (file.isFile) {
            runCatching { file.inputStream().use(props::load) }
        }
        return props
    }

    private fun savePropsLocked(props: Properties) {
        runCatching {
            file.parentFile?.mkdirs()
            file.outputStream().use { out -> props.store(out, "Temu3Code app update preferences") }
        }
    }

    override fun readSkippedTag(): String? = synchronized(lock) {
        loadPropsLocked().getProperty("skipped_release_tag")?.takeIf { it.isNotBlank() }
    }

    override fun writeSkippedTag(tag: String?) = synchronized(lock) {
        val props = loadPropsLocked()
        if (tag.isNullOrBlank()) props.remove("skipped_release_tag")
        else props.setProperty("skipped_release_tag", tag)
        savePropsLocked(props)
    }

    override fun readLastSeenWhatsNewTag(): String? = synchronized(lock) {
        loadPropsLocked().getProperty("last_seen_whats_new_tag")?.takeIf { it.isNotBlank() }
    }

    override fun writeLastSeenWhatsNewTag(tag: String) = synchronized(lock) {
        val props = loadPropsLocked()
        props.setProperty("last_seen_whats_new_tag", tag)
        savePropsLocked(props)
    }
}

private fun startupRefreshRate(geometry: ResolvedWindowGeometry): Int = runCatching {
    val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
    val screen = if (geometry.savedX != null && geometry.savedY != null) {
        val x = geometry.savedX + geometry.width / 2
        val y = geometry.savedY + geometry.height / 2
        environment.screenDevices.firstOrNull { it.defaultConfiguration.bounds.contains(x, y) }
    } else null
    (screen ?: environment.defaultScreenDevice).displayMode.refreshRate
}.getOrDefault(0)

fun main() {
    System.setProperty("awt.useSystemAAFontSettings", "on")
    System.setProperty("swing.aatext", "true")
    val model = DesktopAppModel()
    val initialGeometry = resolveInitialWindowGeometry(model.loadWindowGeometry())
    val renderConfigStore = DesktopRenderConfigStore()
    // Resolve the actual startup monitor before Compose creates the first Skia layer.
    applyDesktopRenderProperties(
        renderConfigStore.load(), isWindows = IS_WINDOWS,
        refreshHz = if (IS_WINDOWS) startupRefreshRate(initialGeometry) else 0,
    )
    val appUpdateScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val appUpdateHttp = OkHttpClient()
    val appUpdatePlatform = when {
        IS_WINDOWS -> AppUpdatePlatform.Windows
        IS_MAC_OS -> AppUpdatePlatform.MacOs
        else -> AppUpdatePlatform.Linux
    }
    val appUpdateController = AppUpdateController(
        scope = appUpdateScope,
        baseHttp = appUpdateHttp,
        prefs = DesktopAppUpdatePrefsStore(),
        platform = appUpdatePlatform,
    )
    val paneLayoutStore = DesktopPaneLayoutStore()
    val useJbrTitleBar = IS_WINDOWS && isJbrCustomTitleBarAvailable()
    val useUndecoratedWindows = IS_WINDOWS && !useJbrTitleBar
    application {
        val windowState = rememberWindowState(
            placement = if (initialGeometry.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
            position = initialGeometry.position,
            size = DpSize(initialGeometry.width.dp, initialGeometry.height.dp),
        )
        var appIcon by remember { mutableStateOf<Painter?>(null) }
        var isWindowVisible by remember { mutableStateOf(true) }
        var isWindowIconified by remember { mutableStateOf(false) }
        var isWindowFullscreen by remember { mutableStateOf(false) }
        var isWindowMaximized by remember { mutableStateOf(initialGeometry.maximized) }
        var persistedLeftSidebarWidthDp by remember { mutableStateOf(paneLayoutStore.loadLeftSidebarWidthDp()) }
        var persistedRightPanelWidthDp by remember { mutableStateOf(paneLayoutStore.loadRightPanelWidthDp()) }
        var trayIcon by remember { mutableStateOf<TrayIcon?>(null) }
        val isWindowVisibleRef = remember { AtomicBoolean(true) }
        val trayAvailableRef = remember { AtomicBoolean(false) }
        val trayIconRef = remember { AtomicReference<TrayIcon?>(null) }
        val awtWindowRef = remember { AtomicReference<Frame?>(null) }
        val geometryRef = remember {
            AtomicReference(
                DesktopWindowGeometry(
                    width = initialGeometry.width,
                    height = initialGeometry.height,
                    x = initialGeometry.savedX,
                    y = initialGeometry.savedY,
                    maximized = initialGeometry.maximized,
                ),
            )
        }
        val appScope = rememberCoroutineScope()

        fun syncForeground() {
            val frame = awtWindowRef.get()
            val visible = isWindowVisibleRef.get() && (frame?.isShowing == true)
            val iconified = frame != null && (frame.extendedState and Frame.ICONIFIED) != 0
            val focused = frame?.isFocused == true
            model.foreground = visible && !iconified && focused
        }

        fun persistGeometryNow() {
            model.saveWindowGeometry(geometryRef.get())
        }

        fun restoreMainWindow() {
            isWindowVisibleRef.set(true)
            isWindowVisible = true
            SwingUtilities.invokeLater {
                val frame = awtWindowRef.get()
                if (frame != null) {
                    if ((frame.extendedState and Frame.ICONIFIED) != 0) {
                        frame.extendedState = frame.extendedState and Frame.ICONIFIED.inv()
                    }
                    if (!frame.isVisible) {
                        frame.isVisible = true
                    }
                    frame.toFront()
                    frame.requestFocus()
                }
                syncForeground()
            }
        }

        fun quitApplication() {
            persistGeometryNow()
            val icon = trayIconRef.getAndSet(null)
            trayAvailableRef.set(false)
            model.alertSink.detachTrayIcon()
            if (icon != null && runCatching { SystemTray.isSupported() }.getOrDefault(false)) {
                runCatching { SystemTray.getSystemTray().remove(icon) }
            }
            desktopSaveFeedbackHandler = null
            appUpdateScope.cancel()
            model.close()
            paneLayoutStore.flushSync()
            exitApplication()
        }

        LaunchedEffect(Unit) {
            appUpdateController.checkOnLaunch()
            appIcon = withContext(Dispatchers.IO) {
                runCatching {
                    Thread.currentThread().contextClassLoader
                        ?.getResourceAsStream("icons/temu3code.png")
                        ?.use { stream ->
                            SkiaImage.makeFromEncoded(stream.readBytes()).use { img ->
                                BitmapPainter(img.toComposeImageBitmap())
                            }
                        }
                }.getOrNull()
            }
        }

        // Register native system tray icon once for the application lifetime.
        DisposableEffect(model) {
            var installedIcon: TrayIcon? = null
            if (runCatching { SystemTray.isSupported() }.getOrDefault(false)) {
                runCatching {
                    val tray = SystemTray.getSystemTray()
                    val trayImage = loadOrRenderTrayIconImage()
                    val icon = TrayIcon(trayImage, "Temu3Code").apply {
                        isImageAutoSize = true
                    }
                    tray.add(icon)
                    installedIcon = icon
                    trayIconRef.set(icon)
                    trayIcon = icon
                    trayAvailableRef.set(true)
                    model.alertSink.attachTrayIcon(
                        trayIcon = icon,
                        onRestoreWindow = ::restoreMainWindow,
                        onOpenThread = { req -> model.openAlertThread(req.environmentId, req.threadId) },
                    )
                }
            }
            onDispose {
                trayAvailableRef.set(false)
                model.alertSink.detachTrayIcon()
                val icon = installedIcon ?: trayIconRef.getAndSet(null)
                if (icon != null && runCatching { SystemTray.isSupported() }.getOrDefault(false)) {
                    runCatching { SystemTray.getSystemTray().remove(icon) }
                }
                if (trayIconRef.get() === installedIcon) trayIconRef.set(null)
                if (trayIcon === installedIcon) trayIcon = null
            }
        }

        // Keep tray tooltip & popup menu synchronized with multi-machine needs-you status and preferences.
        val traySummary by produceState<DesktopTraySummary?>(null, trayIcon, model) {
            if (trayIcon != null) desktopTrayUpdates(model.state, model.inbox).collect { value = it }
        }
        val trayMinimizeToTray by model.minimizeToTrayOnClose.collectAsState()
        val trayAppearance by model.appearance.collectAsState()
        LaunchedEffect(trayIcon, traySummary, trayMinimizeToTray, trayAppearance.language) {
            val icon = trayIcon ?: return@LaunchedEffect
            val summary = traySummary ?: return@LaunchedEffect
            val needsYouCount = summary.count
            val firstNeedsYouTarget = summary.target
            val tooltip = when {
                needsYouCount > 0 -> "Temu3Code · " + l10n("$needsYouCount Needs You", "$needsYouCount 需要处理")
                summary.connected ->
                    "Temu3Code · " + (summary.name?.takeIf { it.isNotBlank() } ?: l10n("Connected", "已连接"))
                else -> "Temu3Code"
            }
            val showLabel = l10n("Show Window", "显示主窗口")
            val needsYouLabel = if (needsYouCount > 0) {
                l10n("Open Needs-You Thread ($needsYouCount)", "跳转到待处理对话 ($needsYouCount)")
            } else {
                null
            }
            val minimizeLabel = l10n("Minimize to tray on close", "关闭窗口最小化到托盘")
            val quitLabel = l10n("Quit", "退出")

            SwingUtilities.invokeLater {
                if (trayIconRef.get() !== icon) return@invokeLater
                runCatching {
                    icon.toolTip = tooltip
                    val menu = PopupMenu("Temu3Code")
                    menu.add(
                        MenuItem(showLabel).apply {
                            addActionListener { restoreMainWindow() }
                        },
                    )
                    if (needsYouLabel != null && firstNeedsYouTarget != null) {
                        menu.add(
                            MenuItem(needsYouLabel).apply {
                                addActionListener {
                                    restoreMainWindow()
                                    model.openAlertThread(firstNeedsYouTarget.environmentId, firstNeedsYouTarget.threadId)
                                }
                            },
                        )
                    }
                    menu.addSeparator()
                    menu.add(
                        CheckboxMenuItem(minimizeLabel, trayMinimizeToTray).apply {
                            addItemListener {
                                model.setMinimizeToTrayOnClose(state)
                            }
                        },
                    )
                    menu.addSeparator()
                    menu.add(
                        MenuItem(quitLabel).apply {
                            addActionListener {
                                appScope.launch { quitApplication() }
                            }
                        },
                    )
                    icon.popupMenu = menu
                }
            }
        }

        fun requestCloseWindow() {
            if (model.minimizeToTrayOnClose.value && trayAvailableRef.get()) {
                persistGeometryNow()
                isWindowVisibleRef.set(false)
                isWindowVisible = false
                model.foreground = false
            } else {
                quitApplication()
            }
        }

        Window(
            onCloseRequest = ::requestCloseWindow,
            visible = isWindowVisible,
            state = windowState,
            title = "Temu3Code",
            icon = appIcon,
            undecorated = useUndecoratedWindows,
        ) {
            val folderDrop = remember { ComposerFolderDrop() }
            val draggingFilesState = remember { mutableStateOf(false) }
            val threadVisibleOnScreenRef = remember { AtomicBoolean(false) }
            val jbrTitleBarRef = remember { AtomicReference<Any?>(null) }
            val scope = rememberCoroutineScope()

            fun toggleMaximizeWindow() {
                if ((window.extendedState and Frame.MAXIMIZED_BOTH) != 0) {
                    window.extendedState = window.extendedState and Frame.MAXIMIZED_BOTH.inv()
                    isWindowMaximized = false
                } else {
                    window.extendedState = window.extendedState or Frame.MAXIMIZED_BOTH
                    isWindowMaximized = true
                }
            }

            fun minimizeWindow() {
                window.extendedState = window.extendedState or Frame.ICONIFIED
                isWindowIconified = true
                syncForeground()
            }

            // Track window focus/state for real-time foreground awareness, native titlebar integration,
            // animation pausing when iconified/hidden, minimum size, and geometry persistence.
            DisposableEffect(window, model, scope) {
                awtWindowRef.set(window)
                window.minimumSize = Dimension(
                    minOf(MIN_WINDOW_WIDTH, initialGeometry.width),
                    minOf(MIN_WINDOW_HEIGHT, initialGeometry.height),
                )
                desktopSaveFeedbackHandler = { message -> model.showNotice(message) }
                if (IS_MAC_OS) {
                    (window as? RootPaneContainer)?.rootPane?.let { rootPane ->
                        rootPane.putClientProperty("apple.awt.fullWindowContent", true)
                        rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
                        rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
                    }
                } else if (useJbrTitleBar) {
                    val dark = model.appearance.value.themeMode != AppThemeMode.Light
                    jbrTitleBarRef.set(installJbrCustomTitleBar(window, DESKTOP_TITLE_BAR_HEIGHT_DP, dark))
                }
                var saveGeometryJob: Job? = null

                fun syncWindowChromeState() {
                    val maximized = (window.extendedState and Frame.MAXIMIZED_BOTH) != 0
                    val iconified = (window.extendedState and Frame.ICONIFIED) != 0
                    val fullscreen = detectMacFullscreen(window, windowState.placement)
                    if (isWindowMaximized != maximized) isWindowMaximized = maximized
                    if (isWindowIconified != iconified) isWindowIconified = iconified
                    if (isWindowFullscreen != fullscreen) isWindowFullscreen = fullscreen
                }

                fun scheduleGeometrySave() {
                    syncWindowChromeState()
                    val isMaximized = (window.extendedState and Frame.MAXIMIZED_BOTH) != 0
                    val isIconified = (window.extendedState and Frame.ICONIFIED) != 0
                    val prev = geometryRef.get()
                    val next = if (!isMaximized && !isIconified && window.isShowing && window.width >= MIN_WINDOW_WIDTH && window.height >= MIN_WINDOW_HEIGHT) {
                        DesktopWindowGeometry(
                            width = window.width,
                            height = window.height,
                            x = window.x,
                            y = window.y,
                            maximized = false,
                        )
                    } else {
                        prev.copy(maximized = isMaximized)
                    }
                    geometryRef.set(next)
                    saveGeometryJob?.cancel()
                    saveGeometryJob = scope.launch {
                        delay(WINDOW_GEOMETRY_DEBOUNCE_MS)
                        model.saveWindowGeometry(geometryRef.get())
                    }
                }

                val focusListener = object : WindowFocusListener {
                    override fun windowGainedFocus(e: WindowEvent) = syncForeground()
                    override fun windowLostFocus(e: WindowEvent) = syncForeground()
                }
                val stateListener = WindowStateListener {
                    syncWindowChromeState()
                    syncForeground()
                    scheduleGeometrySave()
                }
                val windowListener = object : WindowAdapter() {
                    override fun windowActivated(e: WindowEvent) = syncForeground()
                    override fun windowDeactivated(e: WindowEvent) = syncForeground()
                    override fun windowIconified(e: WindowEvent) {
                        isWindowIconified = true
                        syncForeground()
                    }
                    override fun windowDeiconified(e: WindowEvent) {
                        isWindowIconified = false
                        syncWindowChromeState()
                        syncForeground()
                    }
                }
                val componentListener = object : ComponentAdapter() {
                    override fun componentMoved(e: ComponentEvent) = scheduleGeometrySave()
                    override fun componentResized(e: ComponentEvent) = scheduleGeometrySave()
                    override fun componentShown(e: ComponentEvent) {
                        syncWindowChromeState()
                        syncForeground()
                    }
                    override fun componentHidden(e: ComponentEvent) = syncForeground()
                }

                window.addWindowFocusListener(focusListener)
                window.addWindowStateListener(stateListener)
                window.addWindowListener(windowListener)
                window.addComponentListener(componentListener)
                syncWindowChromeState()
                syncForeground()

                onDispose {
                    saveGeometryJob?.cancel()
                    persistGeometryNow()
                    desktopSaveFeedbackHandler = null
                    jbrTitleBarRef.set(null)
                    window.removeWindowFocusListener(focusListener)
                    window.removeWindowStateListener(stateListener)
                    window.removeWindowListener(windowListener)
                    window.removeComponentListener(componentListener)
                    if (awtWindowRef.get() === window) awtWindowRef.set(null)
                }
            }

            DisposableEffect(window, model, scope, threadVisibleOnScreenRef) {
                val draggingRef = AtomicBoolean(false)
                fun setDragging(active: Boolean) {
                    if (draggingRef.getAndSet(active) != active) {
                        scope.launch { draggingFilesState.value = active }
                    }
                }

                fun canAcceptFileDrop(): Boolean {
                    val currentState = model.state.value
                    if (currentState.busy || model.working.value || model.attachmentUploading.value) return false
                    if (model.sshLogin.value != null || model.sshHostKey.value != null) return false
                    if (currentState.environment == null || currentState.connection != ConnectionStatus.Connected) return false
                    if (model.portForwards.browser.value != null || model.screenSessions.state.value.target != null) return false
                    val currentDraft = model.draft.value
                    if (currentDraft != null) {
                        return currentState.canLaunchThreads
                    }
                    if (!threadVisibleOnScreenRef.get()) return false
                    return currentState.selectedThreadId != null &&
                        currentState.canWrite &&
                        !currentState.selectedHandoff.closesComposer
                }

                val listener = object : DropTargetAdapter() {
                    override fun dragEnter(dtde: DropTargetDragEvent) {
                        if (dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor) && canAcceptFileDrop()) {
                            dtde.acceptDrag(DnDConstants.ACTION_COPY)
                            setDragging(true)
                        } else {
                            dtde.rejectDrag()
                            setDragging(false)
                        }
                    }

                    override fun dragOver(dtde: DropTargetDragEvent) {
                        if (dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor) && canAcceptFileDrop()) {
                            dtde.acceptDrag(DnDConstants.ACTION_COPY)
                            setDragging(true)
                        } else {
                            dtde.rejectDrag()
                            setDragging(false)
                        }
                    }

                    override fun dragExit(dte: DropTargetEvent) {
                        setDragging(false)
                    }

                    override fun drop(dtde: DropTargetDropEvent) {
                        setDragging(false)
                        if (!dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor) || !canAcceptFileDrop()) {
                            dtde.rejectDrop()
                            return
                        }
                        dtde.acceptDrop(DnDConstants.ACTION_COPY)
                        val handled = runCatching {
                            val raw = dtde.transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>
                            val dropped = raw.orEmpty()
                                .filterIsInstance<File>()
                                .filter { it.exists() }
                            val regularFilePaths = dropped
                                .filter { it.isFile }
                                .map { it.absolutePath }
                            val directories = dropped.filter { it.isDirectory }
                            val currentState = model.state.value
                            val currentDraft = model.draft.value
                            val envId = currentState.environment?.id
                            val composerKey = currentDraft?.let { draftComposerKey(it) } ?: currentState.selectedThreadId
                            if (composerKey != null && (regularFilePaths.isNotEmpty() || directories.isNotEmpty()) && canAcceptFileDrop()) {
                                var didSomething = false
                                if (regularFilePaths.isNotEmpty()) {
                                    val attachmentKey = envId?.let { "$it:$composerKey" } ?: composerKey
                                    model.addComposerAttachments(attachmentKey, regularFilePaths)
                                    didSomething = true
                                }
                                if (directories.isNotEmpty() && envId != null) {
                                    val formatted = directories.joinToString(" ") { formatFolderPathForComposer(it) }
                                    if (folderDrop.insert(envId, composerKey, formatted)) {
                                        val noticeText = if (directories.size == 1) {
                                            l10n(
                                                "Inserted folder path into composer: ${directories.first().name}",
                                                "已将目录路径插入输入框：${directories.first().name}",
                                            )
                                        } else {
                                            l10n(
                                                "Inserted ${directories.size} folder paths into composer",
                                                "已将 ${directories.size} 个目录路径插入输入框",
                                            )
                                        }
                                        model.showNotice(noticeText)
                                        didSomething = true
                                    } else {
                                        model.showNotice(l10n("Cannot insert folder paths. Check the active draft and its length.", "无法插入文件夹路径，请检查当前草稿及其长度。"))
                                    }
                                }
                                didSomething
                            } else {
                                false
                            }
                        }.getOrDefault(false)
                        dtde.dropComplete(handled)
                    }
                }
                fun stripCtrlTabTraversal(component: java.awt.Component) {
                    val traversalIds = intArrayOf(
                        KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS,
                        KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS,
                    )
                    for (id in traversalIds) {
                        val current = component.getFocusTraversalKeys(id)
                        val filtered = current.filterNotTo(mutableSetOf<AWTKeyStroke>()) { ks ->
                            (ks.modifiers and InputEvent.CTRL_DOWN_MASK) != 0
                        }
                        if (filtered.size != current.size) {
                            component.setFocusTraversalKeys(id, filtered)
                        }
                    }
                }
                stripCtrlTabTraversal(window)
                stripCtrlTabTraversal(window.contentPane)
                window.dropTarget = DropTarget(window, DnDConstants.ACTION_COPY, listener, true)
                onDispose {
                    draggingRef.set(false)
                    draggingFilesState.value = false
                    window.dropTarget = null
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val widthDp = maxWidth.value.toInt().coerceAtLeast(360)
                val heightDp = maxHeight.value.toInt().coerceAtLeast(480)
                val metrics = remember(widthDp, heightDp) {
                    DesktopWindowMetrics(widthDp = widthDp, heightDp = heightDp)
                }
                val backDispatcher = remember { DesktopBackDispatcher() }
                val appearance by model.appearance.collectAsState()
                val onThreadVisibleChanged = remember(threadVisibleOnScreenRef) {
                    { visible: Boolean -> threadVisibleOnScreenRef.set(visible) }
                }
                val titleBarDragModifier: (Modifier) -> Modifier = remember(window) {
                    { base ->
                        base
                            .pointerInput(window) {
                                detectTapGestures(
                                    onDoubleTap = { toggleMaximizeWindow() },
                                )
                            }
                            .pointerInput(window) {
                                var dragStartPointer: Point? = null
                                var dragStartWindowPos: Point? = null
                                detectDragGestures(
                                    onDragStart = {
                                        val pointer = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull()
                                        if (pointer != null) {
                                            if ((window.extendedState and Frame.MAXIMIZED_BOTH) != 0) {
                                                val maxW = window.width.coerceAtLeast(1)
                                                val relX = ((pointer.x - window.x).toFloat() / maxW.toFloat()).coerceIn(0.1f, 0.9f)
                                                window.extendedState = window.extendedState and Frame.MAXIMIZED_BOTH.inv()
                                                isWindowMaximized = false
                                                val restoredW = window.width.coerceAtLeast(MIN_WINDOW_WIDTH)
                                                val targetX = (pointer.x - (restoredW * relX).toInt())
                                                val targetY = (pointer.y - 18)
                                                if (targetX != window.x || targetY != window.y) {
                                                    window.setLocation(targetX, targetY)
                                                }
                                            }
                                            dragStartPointer = Point(pointer)
                                            dragStartWindowPos = Point(window.x, window.y)
                                        }
                                    },
                                    onDragEnd = {
                                        dragStartPointer = null
                                        dragStartWindowPos = null
                                    },
                                    onDragCancel = {
                                        dragStartPointer = null
                                        dragStartWindowPos = null
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val startPtr = dragStartPointer ?: return@detectDragGestures
                                        val startWin = dragStartWindowPos ?: return@detectDragGestures
                                        val nowPtr = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull() ?: return@detectDragGestures
                                        val targetX = startWin.x + (nowPtr.x - startPtr.x)
                                        val targetY = startWin.y + (nowPtr.y - startPtr.y)
                                        if (targetX != window.x || targetY != window.y) {
                                            window.setLocation(targetX, targetY)
                                        }
                                    },
                                )
                            }
                    }
                }
                val onPersistLeftWidth = remember(paneLayoutStore) {
                    { width: Float ->
                        persistedLeftSidebarWidthDp = width
                        paneLayoutStore.saveLeftSidebarWidthDp(width)
                    }
                }
                val onPersistRightWidth = remember(paneLayoutStore) {
                    { width: Float ->
                        persistedRightPanelWidthDp = width
                        paneLayoutStore.saveRightPanelWidthDp(width)
                    }
                }
                val trafficLightInsetDp = if (IS_MAC_OS && !isWindowFullscreen) MAC_TRAFFIC_LIGHT_INSET_DP else 0f
                val frameDiagnostics = remember(window, scope, renderConfigStore, useJbrTitleBar, useUndecoratedWindows) {
                    DesktopFrameDiagnostics(
                        window = window,
                        scope = scope,
                        renderConfigStore = renderConfigStore,
                        isWindows = IS_WINDOWS,
                        useJbrTitleBar = useJbrTitleBar,
                        useUndecoratedWindows = useUndecoratedWindows,
                    )
                }
                val desktopChrome = remember(
                    frameDiagnostics,
                    isWindowFullscreen,
                    isWindowMaximized,
                    trafficLightInsetDp,
                    titleBarDragModifier,
                    persistedLeftSidebarWidthDp,
                    persistedRightPanelWidthDp,
                ) {
                    DesktopWindowChrome(
                        renderDiagnostics = { frameDiagnostics.Card() },
                        isMacOs = IS_MAC_OS,
                        isWindows = IS_WINDOWS,
                        isFullscreen = isWindowFullscreen,
                        isMaximized = isWindowMaximized,
                        trafficLightInsetDp = trafficLightInsetDp,
                        titleBarHeightDp = DESKTOP_TITLE_BAR_HEIGHT_DP,
                        unifiedSingleSidebar = true,
                        onMinimizeWindow = if (useUndecoratedWindows) ::minimizeWindow else null,
                        onToggleMaximizeWindow = if (useUndecoratedWindows) ::toggleMaximizeWindow else null,
                        onCloseWindow = if (useUndecoratedWindows) ::requestCloseWindow else null,
                        titleBarDragModifier = titleBarDragModifier,
                        persistedLeftSidebarWidthDp = persistedLeftSidebarWidthDp,
                        onPersistLeftSidebarWidthDp = onPersistLeftWidth,
                        persistedRightPanelWidthDp = persistedRightPanelWidthDp,
                        onPersistRightPanelWidthDp = onPersistRightWidth,
                    )
                }
                val hostAnimationsPaused = !isWindowVisible || isWindowIconified
                LaunchedEffect(hostAnimationsPaused) {
                    if (hostAnimationsPaused) frameDiagnostics.cancel()
                }
                CompositionLocalProvider(
                    LocalComposerFolderDrop provides folderDrop,
                    LocalDesktopWindowMetrics provides metrics,
                    LocalDesktopBackDispatcher provides backDispatcher,
                    LocalHostAnimationsPaused provides hostAnimationsPaused,
                    LocalDesktopWindowChrome provides desktopChrome,
                ) {
                    TrefoilTheme(appearance = appearance) {
                        val isDarkTheme = Tf.colors.isDark
                        LaunchedEffect(isDarkTheme) {
                            if (useJbrTitleBar) {
                                updateJbrTitleBarDarkMode(jbrTitleBarRef.get(), isDarkTheme)
                            }
                        }
                        Box(Modifier.fillMaxSize()) {
                            ProvideDesktopLocals(model, appUpdateController) {
                                DesktopAppContent(model, appearance, onThreadVisibleChanged)
                            }
                            DesktopDropFilesHost(draggingFilesState)
                            if (useUndecoratedWindows && !isWindowMaximized && !isWindowFullscreen) {
                                WindowsUndecoratedResizeEdges(window)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopDropFilesHost(
    draggingFilesState: State<Boolean>,
) {
    val animationsOff = rememberAnimationsOff()
    val enterTransition = remember(animationsOff) {
        if (animationsOff) EnterTransition.None
        else fadeIn(tween(140, easing = EmphasizedDecelerate)) +
            scaleIn(TfMotion.RevealSpring, initialScale = 0.96f)
    }
    val exitTransition = remember(animationsOff) {
        if (animationsOff) ExitTransition.None
        else fadeOut(tween(100, easing = EmphasizedAccelerate)) +
            scaleOut(tween(100, easing = EmphasizedAccelerate), targetScale = 0.97f)
    }
    AnimatedVisibility(
        visible = draggingFilesState.value,
        enter = enterTransition,
        exit = exitTransition,
        modifier = Modifier.fillMaxSize(),
    ) {
        DesktopDropFilesOverlay()
    }
}

/**
 * Isolates CompositionLocal-backed StateFlow collections from [DesktopAppContent] so background updates
 * (inbox polling, host resource snapshots, read watermarks, pending answers, etc.) only recompose the
 * leaf composables reading those locals rather than re-evaluating the top-level shell arguments.
 */
@Composable
private fun ProvideDesktopLocals(
    model: DesktopAppModel,
    appUpdateController: AppUpdateController,
    content: @Composable () -> Unit,
) {
    val promptTemplates by model.promptTemplates.collectAsState()
    val promptTemplateChipsVisible by model.promptTemplateChipsVisible.collectAsState()
    val promptTemplatesUi = remember(promptTemplates, promptTemplateChipsVisible, model) {
        PromptTemplatesUi(
            templates = promptTemplates,
            chipsVisible = promptTemplateChipsVisible,
            onSetChipsVisible = model::setPromptTemplateChipsVisible,
            onSave = model::savePromptTemplate,
            onDelete = model::deletePromptTemplate,
            onMove = model::movePromptTemplate,
            onResetDefaults = model::resetPromptTemplates,
        )
    }
    val threadIcons by model.threadIcons.collectAsState()
    val threadIconStore = remember(threadIcons, model) {
        ThreadIconStoreUi(
            icons = threadIcons,
            onSave = model::saveThreadIcon,
            onClear = model::clearThreadIcon,
            onImportImage = model::importThreadIconImage,
        )
    }
    val threadEnvModeUi = remember(model) {
        ThreadEnvModeUi(onSetEnvMode = model::setEnvMode)
    }
    CompositionLocalProvider(
        LocalCommandOutputStream provides model::commandOutput,
        LocalThreadIcons provides threadIconStore,
        LocalPromptTemplates provides promptTemplatesUi,
        LocalThreadEnvModeUi provides threadEnvModeUi,
    ) {
        ProvideDesktopConversationExtras(model) {
            ProvideDynamicDesktopLocals(model, appUpdateController, content)
        }
    }
}

@Composable
private fun ProvideDesktopConversationExtras(
    model: DesktopAppModel,
    content: @Composable () -> Unit,
) {
    val conversationExtrasUi = remember(model) {
        ConversationExtrasUi(
            onSetRuntimeMode = model::setRuntimeMode,
            onSetInteractionMode = model::setInteractionMode,
            onApproveProposedPlan = model::approveProposedPlan,
            onAnswerSecretRequest = model::answerSecretRequest,
            onAnswerLinkRequest = model::answerLinkRequest,
            onAnswerFeedbackRequest = model::answerFeedbackRequest,
            onRespondWithFeedback = model::respondWithFeedback,
            onDismissUserInput = model::dismissUserInput,
            onRespondChildApproval = model::respondChildApproval,
            observeCommandOutput = model::observeCommandOutput,
            onForceStopThread = model::forceStopThread,
            onSetTodoBarTucked = model::setTodoBarTucked,
            resolveRollbackTarget = model::resolveRollbackTarget,
            resolveRewindableMessageIds = model::rewindableUserMessageIds,
            onRollbackCheckpoint = model::rollbackCheckpoint,
            onEditQueuedMessage = model::editQueued,
            onSearchProjectEntries = model::searchProjectEntries,
            onSearchThreadMessages = model::searchThreadMessages,
            onBrowseFilesystem = model::browseFilesystem,
            onEnsureProjectForDirectory = model::ensureProjectForDirectory,
            onRefreshProviderWorkspaceCommands = model::refreshProviderWorkspaceCommands,
            onForkThread = model::forkThread,
            onUnarchiveThread = { target -> model.threadAction(target, com.tajchert.trefoil.core.model.ThreadAction.Unarchive, null) },
        )
    }
    CompositionLocalProvider(LocalConversationExtras provides conversationExtrasUi, content = content)
}

@Composable
private fun ProvideDynamicDesktopLocals(
    model: DesktopAppModel,
    appUpdateController: AppUpdateController,
    content: @Composable () -> Unit,
) {
    val inboxAggregation by model.inbox.collectAsState()
    val inboxRefreshing by model.inboxRefreshing.collectAsState()
    val inboxOpening by model.inboxOpening.collectAsState()
    val inboxOpenError by model.inboxOpenError.collectAsState()
    val savedEnvironments by model.environments.collectAsState()
    val scopedMachineIds by model.scopedMachineIds.collectAsState()
    val inboxUi = remember(
        inboxAggregation,
        inboxRefreshing,
        inboxOpening,
        inboxOpenError,
        savedEnvironments,
        scopedMachineIds,
        model,
    ) {
        com.tajchert.trefoil.ui.inbox.InboxUi(
            aggregation = inboxAggregation,
            isRefreshing = inboxRefreshing,
            onSetVisible = model.inboxController::setVisible,
            onRefreshAll = model.inboxController::refreshAll,
            onRefreshMachine = model.inboxController::refreshMachine,
            onOpenEntry = model::openInboxThread,
            openingEnvironmentId = inboxOpening?.environmentId,
            openingThreadId = inboxOpening?.threadId,
            openError = inboxOpenError,
            onDismissOpenError = model::dismissInboxOpenError,
            savedEnvironments = savedEnvironments,
            scopedMachineIds = scopedMachineIds,
            onSetScopedMachines = model::setScopedMachines,
            onRefreshScoped = model::refreshScopedMachines,
            onConnectMachine = model::selectMachine,
        )
    }
    val hostResources by model.hostResources.collectAsState()
    val pinnedEnvironmentIds by model.pinnedEnvironmentIds.collectAsState()
    val serverUpdateLegacyState by model.serverUpdateLegacy.collectAsState()
    val providerActionBusy by model.providerActionBusy.collectAsState()
    val settingsNotice by model.settingsNotice.collectAsState()
    val machineExtrasUi = remember(hostResources, pinnedEnvironmentIds, serverUpdateLegacyState, providerActionBusy, settingsNotice, model) {
        MachineExtrasUi(
            onRename = model::renameEnvironment,
            hostResources = hostResources,
            onRefreshHostResources = model::refreshHostResources,
            pinnedEnvironmentIds = pinnedEnvironmentIds,
            onTogglePin = model::togglePinEnvironment,
            serverUpdate = serverUpdateLegacyState,
            providerActionBusy = providerActionBusy,
            providerNotice = settingsNotice,
            onCheckServerUpdate = model::checkServerUpdate,
            onApplyServerUpdate = model::applyServerUpdate,
            onRefreshProviders = model::refreshProviders,
            onUpdateProvider = model::updateProvider,
            onUpdateAllProviders = model::updateAllProviders,
        )
    }
    val serverUpdateView by model.serverUpdate.state.collectAsState()
    val serverMaintenance by model.serverMaintenance.collectAsState()
    val serverUpdateUi = remember(serverUpdateView, serverMaintenance, model) {
        ServerUpdateUi(
            view = serverUpdateView,
            maintenance = serverMaintenance,
            actions = ServerUpdateActions(
                onCheck = model.serverUpdate::check,
                onUpdate = model.serverUpdate::update,
                onDismiss = model.serverUpdate::dismiss,
                onReconnect = model::reconnectForServerUpdate,
            ),
        )
    }
    val providerUpdateView by model.providerUpdate.state.collectAsState()
    val providerUpdateUi = remember(providerUpdateView, model) {
        ProviderUpdateUi(
            view = providerUpdateView,
            actions = ProviderUpdateActions(
                onUpdate = model.providerUpdate::update,
                onUpdateAll = model.providerUpdate::updateAll,
                onDismiss = model.providerUpdate::dismiss,
            ),
        )
    }
    val openMcpSettings: () -> Unit = remember(model) { { model.mcpSettings.open() } }
    val pinnedBrowserHeaderThreads by model.pinnedBrowserHeaderThreads.collectAsState()
    val hiddenBrowserHeaderThreads by model.hiddenBrowserHeaderThreads.collectAsState()
    val threadBrowserUi = remember(pinnedBrowserHeaderThreads, hiddenBrowserHeaderThreads, model) {
        com.tajchert.trefoil.ui.screens.ThreadBrowserUi(
            pinnedThreadIds = pinnedBrowserHeaderThreads,
            hiddenThreadIds = hiddenBrowserHeaderThreads,
            onSetHeaderVisible = model::setThreadBrowserHeaderVisible,
            onJumpToThread = model::selectThread,
        )
    }
    val threadReadWatermarks by model.threadReadWatermarks.collectAsState()
    val recentUnreadPromotions by model.recentUnreadPromotions.collectAsState()
    val threadReadUi = remember(threadReadWatermarks, recentUnreadPromotions, model) {
        com.tajchert.trefoil.ui.ThreadReadUi(
            readWatermarks = threadReadWatermarks,
            recentPromotions = recentUnreadPromotions,
            onMarkRead = model::markThreadRead,
            onPromoteUnreadToRecent = model::promoteUnreadToRecent,
        )
    }
    val answersPending by model.answersPending.collectAsState()
    val pendingAnswerUi = remember(answersPending, model) {
        PendingAnswerUi(
            onAnswer = model::answer,
            pendingIds = answersPending,
        )
    }
    val appUpdateState by appUpdateController.state.collectAsState()
    val appUpdateUi = remember(appUpdateState, appUpdateController) {
        AppUpdateUi(
            state = appUpdateState,
            onCheckNow = appUpdateController::checkNow,
            onOpenModal = appUpdateController::openUpdateOrAnnouncementModal,
            onOpenHistory = appUpdateController::openReleaseHistory,
            onDismissModal = appUpdateController::dismissModal,
            onSkipVersion = appUpdateController::skipVersion,
            claimMachinePrompt = appUpdateController.startupMachinePrompt::claim,
        )
    }
    CompositionLocalProvider(
        com.tajchert.trefoil.ui.inbox.LocalInboxUi provides inboxUi,
        LocalMachineExtras provides machineExtrasUi,
        LocalMcpSettings provides openMcpSettings,
        LocalServerUpdate provides serverUpdateUi,
        LocalProviderUpdate provides providerUpdateUi,
        LocalPendingAnswerUi provides pendingAnswerUi,
        com.tajchert.trefoil.ui.screens.LocalThreadBrowserUi provides threadBrowserUi,
        com.tajchert.trefoil.ui.LocalThreadReadUi provides threadReadUi,
        LocalAppUpdateUi provides appUpdateUi,
        content = content,
    )
}

@Composable
private fun DesktopAppContent(
    model: DesktopAppModel,
    appearance: ClientAppearanceSettings,
    onThreadVisibleChanged: (Boolean) -> Unit,
) {
    val state by model.state.collectAsState()
    val screenViewer by model.screenSessions.state.collectAsState()
    val downloads by model.fileDownloads.state.collectAsState()
    val environments by model.environments.collectAsState()
    val draft by model.draft.collectAsState()
    val notice by model.notice.collectAsState()
    val sendOutcomes by model.sendOutcomes.collectAsState()
    val sendsInFlight by model.sendsInFlight.collectAsState()
    val stopPending by model.stopPending.collectAsState()
    val queueOperations by model.queueOperationPending.collectAsState()
    val resumePending by model.resumePending.collectAsState()
    val pastedKeysState by model.pastedKeys.state.collectAsState()
    val authRejected by model.authRejected.collectAsState()
    val actionScope = rememberCoroutineScope()
    val pastedKeysEnvId = state.environment?.id
    val pastedKeysThreadId = state.selectedThreadId
    val hasPastedKeysTarget = pastedKeysEnvId != null && pastedKeysThreadId != null
    val pastedKeysBlocked = pastedKeysBlockedReason(state)
    val pastedKeysOffer = if (hasPastedKeysTarget) {
        pastedKeysState.offers[pastedKeysEnvId]?.get(pastedKeysThreadId)
    } else null
    // Only pin Target when an offer is actually open so switching between idle threads keeps PastedKeysUi stable.
    val pastedKeysBoundTarget = if (pastedKeysOffer != null && pastedKeysEnvId != null && pastedKeysThreadId != null) {
        ThreadTarget(pastedKeysEnvId, pastedKeysThreadId)
    } else null
    val latestPastedKeysEnvId by rememberUpdatedState(pastedKeysEnvId)
    val latestPastedKeysThreadId by rememberUpdatedState(pastedKeysThreadId)
    val pastedKeys = remember(
        pastedKeysBlocked,
        pastedKeysOffer,
        pastedKeysBoundTarget,
        hasPastedKeysTarget,
        model.pastedKeys,
    ) {
        if (!hasPastedKeysTarget) {
            PastedKeysUi(blockedReason = pastedKeysBlocked)
        } else if (pastedKeysBoundTarget != null) {
            val envId = pastedKeysBoundTarget.environmentId
            val tid = pastedKeysBoundTarget.threadId
            PastedKeysUi(
                canStore = pastedKeysBlocked == null,
                blockedReason = pastedKeysBlocked,
                offer = pastedKeysOffer,
                target = pastedKeysBoundTarget,
                onOffer = { model.pastedKeys.offer(envId, tid, it) },
                onSave = { model.pastedKeys.save(envId, tid) },
                onTake = { model.pastedKeys.take(envId, tid, it) },
            )
        } else {
            PastedKeysUi(
                canStore = pastedKeysBlocked == null,
                blockedReason = pastedKeysBlocked,
                offer = null,
                target = null,
                onOffer = { offer ->
                    val envId = latestPastedKeysEnvId ?: return@PastedKeysUi
                    val tid = latestPastedKeysThreadId ?: return@PastedKeysUi
                    model.pastedKeys.offer(envId, tid, offer)
                },
                onSave = {
                    val envId = latestPastedKeysEnvId ?: return@PastedKeysUi
                    val tid = latestPastedKeysThreadId ?: return@PastedKeysUi
                    model.pastedKeys.save(envId, tid)
                },
                onTake = { offer ->
                    val envId = latestPastedKeysEnvId ?: return@PastedKeysUi false
                    val tid = latestPastedKeysThreadId ?: return@PastedKeysUi false
                    model.pastedKeys.take(envId, tid, offer)
                },
            )
        }
    }
    val onResumeThread = remember(model, actionScope) {
        { target: ThreadTarget, runId: String ->
            actionScope.launch { model.resumeThread(target, runId) }
            Unit
        }
    }
    val forkState by model.forkState.collectAsState()
    val onForkFromPoint = remember(model, actionScope) {
        { source: ThreadTarget, point: ThreadForkPoint ->
            actionScope.launch { model.forkThread(source, point) }
            Unit
        }
    }
    val working by model.working.collectAsState()
    val sshHostKey by model.sshHostKey.collectAsState()
    val sshLogin by model.sshLogin.collectAsState()
    val connectionAttempt by model.connectionAttempt.collectAsState()
    val machineProbes by model.machineProbes.collectAsState()
    val usage by model.usage.collectAsState()
    val issueList by model.issues.collectAsState()
    val issueDetail by model.issueDetail.collectAsState()
    val issueLinkPending by model.issueLinkPending.collectAsState()
    val issueStart by model.issueStart.collectAsState()
    val issueLinkNotice by model.issueLinkNotice.collectAsState()
    val hideTestFiles by model.hideTestFiles.collectAsState()
    val limitOrder by model.limitOrder.collectAsState()
    val portBrowser by model.portForwards.browser.collectAsState()
    val stoppedForwards by model.portForwards.stoppedNotices.collectAsState()
    val refreshing by model.isRefreshing.collectAsState()
    val newThreadDrafts by model.newThreadComposerDrafts.collectAsState()
    val replyPreviews by model.replyDraftPreviews.collectAsState()
    val draftsLoaded by model.composerDraftsLoaded.collectAsState()
    val composerAttachmentsMap by model.composerAttachments.collectAsState()
    val attachmentUploading by model.attachmentUploading.collectAsState()
    val attachmentUploadProgress by model.attachmentUploadProgress.collectAsState()
    val attachmentError by model.attachmentError.collectAsState()
    val dismissedSuggestions by model.dismissedPromptSuggestions.collectAsState()
    val sideChatState by model.sideChat.collectAsState()
    val handoffState by model.handoff.state.collectAsState()
    val workspaceMissing by model.workspaceRecovery.state.collectAsState()
    val workspaceMoves by model.workspaceMoves.state.collectAsState()
    val mcpSignInState by model.mcpSignIn.state.collectAsState()
    val mcpSettingsState by model.mcpSettings.state.collectAsState()
    val swipeActions by model.swipeActions.collectAsState()
    val threadWriteReport by model.threadWriteReport.collectAsState()
    val addProjectState by model.addProject.state.collectAsState()
    var threadVisibleOnScreen by remember { mutableStateOf(false) }
    val activeThread = remember(state.selectedThreadId, state.threads) {
        val tid = state.selectedThreadId
        if (tid != null) state.threads.firstOrNull { it.id == tid } else null
    }
    val activeThreadReadAnchor = remember(
        state.environment?.id,
        activeThread?.id,
        activeThread?.latestRunCompletedAt,
        activeThread?.updatedAt,
    ) {
        val envId = state.environment?.id
        val thread = activeThread
        if (envId != null && thread != null) {
            val serverTs = maxOf(
                com.tajchert.trefoil.ui.parseThreadTimestampMillis(thread.latestRunCompletedAt),
                com.tajchert.trefoil.ui.parseThreadTimestampMillis(thread.updatedAt),
            )
            if (serverTs > 0L) Triple(envId, thread.id, serverTs) else null
        } else {
            null
        }
    }
    LaunchedEffect(Unit) {
        delay(DESKTOP_OVERLAY_PREWARM_DELAY_MS)
        withContext(Dispatchers.IO) {
            prewarmDesktopOverlayClasses()
        }
    }
    LaunchedEffect(threadVisibleOnScreen, activeThreadReadAnchor) {
        if (threadVisibleOnScreen && activeThreadReadAnchor != null) {
            kotlinx.coroutines.delay(300L)
            model.markThreadRead(activeThreadReadAnchor.first, activeThreadReadAnchor.second, activeThreadReadAnchor.third)
        }
    }
    val providerActionBusy by model.providerActionBusy.collectAsState()
    val settingsNotice by model.settingsNotice.collectAsState()
    val peerLinksState by model.peerLinks.state.collectAsState()
    val openedThread by model.openedThread.collectAsState()
    val agentNotifications by model.agentNotifications.collectAsState()
    val agentNotificationsOnlyWhenNeeded by model.agentNotificationsOnlyWhenNeeded.collectAsState()
    val minimizeToTrayOnClose by model.minimizeToTrayOnClose.collectAsState()
    val settingsActions = remember(
        hideTestFiles,
        agentNotifications,
        agentNotificationsOnlyWhenNeeded,
        minimizeToTrayOnClose,
        providerActionBusy,
        settingsNotice,
        peerLinksState,
        environments,
        model,
    ) {
        SettingsActions(
            onUpdateAppearance = model::updateAppearance,
            onResetAppearance = model::resetAppearance,
            keepConnected = false,
            onKeepConnectedChange = NoOpBooleanCallback,
            agentNotifications = agentNotifications,
            onAgentNotificationsChange = model::setAgentNotifications,
            agentNotificationsOnlyWhenNeeded = agentNotificationsOnlyWhenNeeded,
            onAgentNotificationsOnlyWhenNeededChange = model::setAgentNotificationsOnlyWhenNeeded,
            minimizeToTrayOnClose = minimizeToTrayOnClose,
            onMinimizeToTrayOnCloseChange = model::setMinimizeToTrayOnClose,
            hideTestFiles = hideTestFiles,
            onHideTestFilesChange = model::setHideTestFiles,
            isDesktop = true,
            onRefreshProviders = model::refreshProviders,
            onUpdateProvider = model::updateProvider,
            onUpdateAllProviders = model::updateAllProviders,
            onUpdateProviderInstance = model::updateProviderInstance,
            onToggleModelFavorite = model::setModelFavorite,
            onToggleModelHidden = model::setModelHidden,
            onUpdateServerSettings = model::updateServerSettings,
            onSetDefaultRuntimeMode = model::setDefaultRuntimeMode,
            onRunStorageCleanup = model::runStorageCleanup,
            serverToolRunner = model::serverToolRunner,
            onLoadDiagnostics = model::loadDiagnostics,
            onListTextGeneratorModels = model::listTextGeneratorModels,
            onRuntimeModeLimits = model::providerRuntimeModeLimits,
            onLoadTraceDiagnostics = model::loadTraceDiagnostics,
            onReadDatabaseSpace = model::readDatabaseSpace,
            onReclaimDatabaseSpace = model::reclaimDatabaseSpace,
            onReadCleanupSummary = model::readCleanupSummary,
            onRefreshUsageRates = model::refreshUsageRates,
            onLoadArchivedThreads = model::loadArchivedThreads,
            onUnarchiveThread = { target -> model.threadAction(target, com.tajchert.trefoil.core.model.ThreadAction.Unarchive, null) },
            onDeleteArchivedThread = { target -> model.threadAction(target, com.tajchert.trefoil.core.model.ThreadAction.Delete, null) },
            peerLinksState = peerLinksState,
            savedEnvironments = environments,
            onRefreshPeerLinks = model.peerLinks::refresh,
            onLinkSavedMachine = model.peerLinks::linkSavedMachine,
            onLinkManualPeer = model.peerLinks::linkManual,
            onUnlinkPeer = model.peerLinks::unlink,
            onClearPeerLinksBanner = model.peerLinks::clearBanner,
            providerActionBusy = providerActionBusy,
            settingsNotice = settingsNotice,
            appVersionLabel = CURRENT_APP_RELEASE_TAG,
        )
    }

    val issuesUi = remember(issueList, issueDetail, issueLinkPending, issueStart, issueLinkNotice, model) {
        IssuesUi(
            issueList, issueDetail, model.issuesController::open, model.issuesController::setQuery, model.issuesController::refresh,
            model.issuesController::loadMore, model.issuesController::retry, model.issueDetailController::open,
            model.issueDetailController::refresh, model.issueDetailController::retry, model.issueDetailController::loadOlderComments,
            model::openIssueThread, model.issuesController::resolveLink, model::linkIssue, model::unlinkIssue, issueLinkPending,
            issueStart, model::startThreadFromIssue, model::replaceIssueStartDraft, model::keepIssueStartDraft, model::cancelIssueStart,
            issueLinkNotice, model::retryIssueLink, model::dismissIssueLinkNotice, onRetryTracker = model.issuesController::retryTracker,
        )
    }
    val changesUi = remember(hideTestFiles, model) { ChangesUi(model::loadTurnDiff, hideTestFiles, model::setHideTestFiles, model.changesScrollMemory) }
    val pullRequestUi = remember(model) {
        PullRequestUi(
            model::prPanel, model::refreshPullRequest, model::loadPullRequestDiff, model::runPullRequestAction, model::commentOnPullRequest,
            model.pullRequestBusy, model.pullRequestErrors, model::dismissPullRequestError,
            loadFilesViewed = model::loadPullRequestFilesViewed, setFileViewed = model::setPullRequestFileViewed,
            hideViewed = model.hideViewedFiles, onHideViewedChange = model::setHideViewedFiles,
            loadArtifacts = model::loadPullRequestArtifacts,
            loadHtmlArtifact = model::loadPullRequestHtmlArtifact,
            commentDrafts = model.pullRequestCommentDrafts,
        )
    }
    val projectAddUi = remember(addProjectState, model) {
        ProjectAddUi(state = addProjectState, actions = model.addProject)
    }
    val machineEdits = remember(model) {
        MachineEdits(
            rename = model::renameEnvironment,
            setPinned = model::setEnvironmentPinned,
        )
    }
    val composerDraftUi = remember(newThreadDrafts, replyPreviews, draftsLoaded, model) {
        ComposerDraftUi(
            newThreadDrafts + replyPreviews, model::composerDraft, model::updateComposerDraft, model::clearComposerDraft,
            model::discardComposerDraft, model::restoreComposerDraft, model::moveComposerDraft, model::updateComposerDraftText, draftsLoaded,
            updateWithEnv = model::updateComposerDraftWithEnv,
        )
    }
    val composerAttachmentUi = remember(composerAttachmentsMap, attachmentUploading, attachmentUploadProgress, attachmentError, model) {
        ComposerAttachmentUi(
            pendingForKey = { key -> composerAttachmentsMap[key].orEmpty() },
            uploading = attachmentUploading,
            uploadProgress = attachmentUploadProgress,
            error = attachmentError,
            onAddUris = model::addComposerAttachments,
            onRemove = model::removeComposerAttachment,
            onClearError = model::clearAttachmentError,
            onReplace = model::replaceComposerAttachment,
        )
    }
    val sideChatUi = remember(sideChatState, model) {
        SideChatUi(sideChatState.inFlight, sideChatState.result, model::startSideChat, model::consumeSideChatResult, model::deleteSideChat)
    }
    val adoption = remember(handoffState, state.environment?.id, state.selectedThreadId, state.selectedHandoff, state.threads) {
        threadAdoption(handoffState, state)
    }
    val environmentIdentities = remember(environments) { environments.associate { it.id to it.name } }
    val handoffUi = remember(handoffState, environmentIdentities, state.threadHandoffSupported, state.canWriteThreads, state.connection, state.shellLive, adoption, model) {
        handoffUi(
            state = handoffState,
            environments = environments,
            client = state,
            controller = model.handoff,
            openThere = model::openHandoffThread,
            machineNames = environmentIdentities,
            adoption = adoption,
        )
    }
    val canMoveWorkspace = remember(
        workspaceMoves,
        state.threadWorkspaceMovesSupported,
        state.connection,
        state.canWriteThreads,
        state.shellLive,
        state.environment?.id,
        state.selectedThreadId,
        state.selectedHandoff,
        state.threads,
    ) {
        workspaceMoves.allows(state)
    }
    val workspaceUi = remember(workspaceMissing, workspaceMoves, canMoveWorkspace, model) {
        ThreadWorkspaceUi(
            workspaceMissing, canMoveWorkspace, workspaceMoves.sheet, workspaceMoves.busy,
            model.workspaceRecovery::checkAgain, model.workspaceMoves::openSheet, model.workspaceMoves::move, model.workspaceMoves::closeSheet,
        )
    }
    val promptSuggestionUi = remember(dismissedSuggestions, model) { PromptSuggestionUi(dismissedSuggestions, model::dismissPromptSuggestion) }
    val mcpSignInUi = remember(mcpSignInState, state.environment?.id, state.connection, state.canManageProviders, model) {
        mcpSignInUi(mcpSignInState, state, model.mcpSignIn)
    }

    val canDownload = state.connection == ConnectionStatus.Connected && (state.canRead || state.canWrite)
    val onDownloadFile = remember(model) {
        { environmentId: String, threadId: String, reference: com.tajchert.trefoil.core.model.RemoteFileReference ->
            model.fileDownloads.download(reference, environmentId, threadId)
        }
    }
    val onCancelDownload = remember(model) {
        { environmentId: String, threadId: String, reference: com.tajchert.trefoil.core.model.RemoteFileReference ->
            model.fileDownloads.cancel(reference, environmentId, threadId)
        }
    }
    val onOpenDownload = remember(model) {
        { file: com.tajchert.trefoil.downloads.CompletedDownload -> model.openDownloaded(file) }
    }
    val onRevealDownload = remember(model) {
        { file: com.tajchert.trefoil.downloads.CompletedDownload -> model.revealDownloaded(file) }
    }
    val fileDownloadUiObj = remember(state.environment?.id, state.selectedThreadId, canDownload, downloads, model) {
        FileDownloadUi(
            state.environment?.id,
            state.selectedThreadId,
            canDownload,
            downloads,
            onDownloadFile,
            onCancelDownload,
            onOpenDownload,
            onRevealDownload,
            onOpenDownload,
            imageLoader = model.fileDownloads.images,
            htmlLoader = model.fileDownloads.htmlRenders,
            previewHostText = model.fileDownloads::previewHostText,
        )
    }
    val mergedState = remember(state, notice, working) {
        val effectiveError = notice ?: state.error
        val effectiveBusy = working || state.busy
        if (effectiveError == state.error && effectiveBusy == state.busy) state
        else state.copy(error = effectiveError, busy = effectiveBusy)
    }
    val onThreadShown = remember(model, onThreadVisibleChanged) {
        { shown: Boolean ->
            threadVisibleOnScreen = shown
            onThreadVisibleChanged(shown)
            model.setThreadShown(shown)
        }
    }

    ProvideWindowFold {
        CompositionLocalProvider(
            LocalMcpSignIn provides mcpSignInUi,
            LocalPastedKeys provides pastedKeys,
            LocalForkUi provides remember(forkState, onForkFromPoint) { ForkUi(forkState, onForkFromPoint) },
        ) {
            TrefoilApp(
                onThreadShown = onThreadShown,
                onHtmlPreviewTheme = model::setHtmlPreviewTheme,
                usageOpenRequest = null,
                pairLinkRequest = null,
                openedThread = openedThread,
                onOpenedThreadShown = model::consumeOpenedThread,
                usage = usage,
                issues = issuesUi,
                onOpenUsage = model.usageController::open,
                onUsageRange = model.usageController::selectRange,
                onRefreshUsage = model.usageController::refresh,
                onRetryUsage = model.usageController::retry,
                onAnswerUsageAccess = model.usageController::answerAccess,
                state = mergedState,
                savedEnvironments = environments,
                onPair = model::pair,
                onConnect = model::selectMachine,
                onSelectThread = model::selectThread,
                onSend = model::send,
                onSubmitMessage = model::submitMessage,
                onConsumeSendOutcome = model::consumeSendOutcome,
                stopPendingKeys = stopPending,
                queueOperationKeys = queueOperations,
                resumeOperationKeys = resumePending,
                onResumeThread = onResumeThread,
                onForkFromPoint = onForkFromPoint,
                sendOutcomes = sendOutcomes,
                sendsInFlight = sendsInFlight,
                authRejected = authRejected,
                onStop = model::stopThread,
                onCancelQueued = model::cancelQueued,
                onSteerQueued = model::steerQueued,
                onReorderQueued = model::reorderQueued,
                onResumeQueue = model::resumeQueue,
                onStopSubagent = model::stopSubagent,
                onOpenInspector = model::openInspector,
                onCloseInspector = model::closeInspector,
                onThreadAction = model::threadAction,
                onLoadOlderThreads = model::loadOlderSettledThreads,
                isRefreshing = refreshing,
                onRefresh = model::refresh,
                composerDrafts = composerDraftUi,
                composerAttachments = composerAttachmentUi,
                onSendWithAttachments = model::sendWithAttachments,
                promptSuggestions = promptSuggestionUi,
                sideChat = sideChatUi,
                handoff = handoffUi,
                workspace = workspaceUi,
                onUndoSettlement = model::undoSettlement,
                onLoadActivity = model::loadActivity,
                history = mergedState.threadHistory,
                onLoadEarlierHistory = model::loadEarlierHistory,
                screenViewer = screenViewer,
                onRefreshScreens = model.screenSessions::refresh,
                onOpenScreen = model.screenSessions::open,
                onCloseScreen = model.screenSessions::close,
                isScreenAccessCurrent = model.screenSessions::isCurrent,
                fileDownloadUi = fileDownloadUiObj,
                portBrowser = portBrowser,
                onOpenPortInApp = model.portForwards::openInApp,
                onOpenPortExternal = model.portForwards::openExternal,
                onStopPortForward = model.portForwards::stop,
                onForwardPort = model.portForwards::forwardManual,
                onClosePortBrowser = model.portForwards::closeBrowser,
                stoppedForwards = stoppedForwards,
                onDismissStoppedForwards = model::dismissStoppedForwards,
                onRespond = model::respond,
                draft = draft,
                sendFailed = model.sendFailed,
                onStartDraft = model::startDraft,
                onCancelDraft = model::cancelDraft,
                onSetRuntimeMode = model::setRuntimeMode,
                onSetModel = model::setModel,
                onSetModelOption = model::setModelOption,
                onSetModelFavorite = model::setModelFavorite,
                onReconnect = model::reconnect,
                onDisconnect = model::disconnect,
                onForget = model::forget,
                onSshConnect = model::connectSsh,
                sshHostKey = sshHostKey,
                onTrustSsh = model::trustSsh,
                onCancelSsh = model::cancelSsh,
                sshLogin = sshLogin,
                connectionAttempt = connectionAttempt,
                onSshKeyPickerActive = NoOpBooleanCallback,
                machineProbes = machineProbes,
                onAllowLocalNetworkHttp = model::allowLocalNetworkHttp,
                keepConnected = false,
                onKeepConnectedChange = NoOpBooleanCallback,
                agentNotifications = agentNotifications,
                onAgentNotificationsChange = model::setAgentNotifications,
                agentNotificationsOnlyWhenNeeded = agentNotificationsOnlyWhenNeeded,
                onAgentNotificationsOnlyWhenNeededChange = model::setAgentNotificationsOnlyWhenNeeded,
                limitOrder = limitOrder,
                onLimitOrderChange = model::setLimitOrder,
                onUpdateThreadGroup = model::updateThreadGroup,
                changes = changesUi,
                pullRequests = pullRequestUi,
                appearance = appearance,
                settingsActions = settingsActions,
                swipeActions = swipeActions,
                onSwipeActionsChange = model::setSwipeActions,
                onThreadWrites = model::writeThreads,
                threadWriteReport = threadWriteReport,
                onDismissThreadWriteReport = model::dismissThreadWriteReport,
                workspaceFiles = model.workspaceFiles,
                pullRequestList = model.pullRequestList,
                projectAdd = projectAddUi,
                machineEdits = machineEdits,
            )
            if (mcpSettingsState.environmentId != null) {
                val mcpMachine = state.environment?.name
                    ?: environments.firstOrNull { it.id == mcpSettingsState.environmentId }?.name
                    ?: ""
                val mcpActions = remember(model) {
                    McpSettingsActions(
                        onRefresh = model.mcpSettings::refresh,
                        onServer = model.mcpSettings::setServer,
                        onAgentServer = model.mcpSettings::setAgentServer,
                        onClose = model.mcpSettings::close,
                        onEagerServer = model.mcpSettings::setServerEager,
                    )
                }
                McpSettingsSheet(
                    view = mcpSettingsState,
                    machine = mcpMachine,
                    access = mcpSettingsAccess(state),
                    actions = mcpActions,
                )
            }
        }
    }
}

@Composable
private fun DesktopDropFilesOverlay() {
    val c = Tf.colors
    val dashColor = remember(c.accent) { c.accent.copy(alpha = 0.72f) }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg.copy(alpha = 0.52f))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = DropOverlayCardShape,
            color = c.sheet.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
            shadowElevation = 6.dp,
            modifier = Modifier
                .clip(DropOverlayCardShape)
                .drawWithContent {
                    drawContent()
                    val strokePx = 1.5.dp.toPx()
                    val radiusPx = 18.dp.toPx()
                    drawRoundRect(
                        color = dashColor,
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(
                            width = strokePx,
                            pathEffect = dashEffect,
                        ),
                    )
                },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 36.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = TfIcons.Attach,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier.size(28.dp),
                )
                Text(
                    text = tr(
                        "Drop files to attach or folders to insert path",
                        "松手添加文件为附件，或插入目录路径",
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                )
            }
        }
    }
}

private enum class ResizeEdge(
    val left: Boolean = false,
    val right: Boolean = false,
    val top: Boolean = false,
    val bottom: Boolean = false,
    val awtCursor: Int,
) {
    Left(left = true, awtCursor = Cursor.W_RESIZE_CURSOR),
    Right(right = true, awtCursor = Cursor.E_RESIZE_CURSOR),
    Top(top = true, awtCursor = Cursor.N_RESIZE_CURSOR),
    Bottom(bottom = true, awtCursor = Cursor.S_RESIZE_CURSOR),
    TopLeft(left = true, top = true, awtCursor = Cursor.NW_RESIZE_CURSOR),
    TopRight(right = true, top = true, awtCursor = Cursor.NE_RESIZE_CURSOR),
    BottomLeft(left = true, bottom = true, awtCursor = Cursor.SW_RESIZE_CURSOR),
    BottomRight(right = true, bottom = true, awtCursor = Cursor.SE_RESIZE_CURSOR),
}

@Composable
private fun BoxScope.WindowsUndecoratedResizeEdges(window: java.awt.Window) {
    val edgeThickness = 5.dp
    val cornerSize = 10.dp

    @Composable
    fun EdgeHandle(edge: ResizeEdge, modifier: Modifier) {
        val pointerIcon = remember(edge) { PointerIcon(Cursor.getPredefinedCursor(edge.awtCursor)) }
        Box(
            modifier
                .pointerHoverIcon(pointerIcon)
                .pointerInput(window, edge) {
                    var startPtr: Point? = null
                    var startBounds: Rectangle? = null
                    detectDragGestures(
                        onDragStart = {
                            startPtr = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull()?.let(::Point)
                            startBounds = Rectangle(window.bounds)
                        },
                        onDragEnd = {
                            startPtr = null
                            startBounds = null
                        },
                        onDragCancel = {
                            startPtr = null
                            startBounds = null
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val ptr0 = startPtr ?: return@detectDragGestures
                            val b0 = startBounds ?: return@detectDragGestures
                            val ptr = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull() ?: return@detectDragGestures
                            val dx = ptr.x - ptr0.x
                            val dy = ptr.y - ptr0.y
                            var x = b0.x
                            var y = b0.y
                            var w = b0.width
                            var h = b0.height
                            if (edge.left) {
                                val nextW = (b0.width - dx).coerceAtLeast(MIN_WINDOW_WIDTH)
                                x = b0.x + (b0.width - nextW)
                                w = nextW
                            }
                            if (edge.right) {
                                w = (b0.width + dx).coerceAtLeast(MIN_WINDOW_WIDTH)
                            }
                            if (edge.top) {
                                val nextH = (b0.height - dy).coerceAtLeast(MIN_WINDOW_HEIGHT)
                                y = b0.y + (b0.height - nextH)
                                h = nextH
                            }
                            if (edge.bottom) {
                                h = (b0.height + dy).coerceAtLeast(MIN_WINDOW_HEIGHT)
                            }
                            if (x != window.x || y != window.y || w != window.width || h != window.height) {
                                window.setBounds(x, y, w, h)
                            }
                        },
                    )
                },
        )
    }

    // 4 straight edges (leaving corner areas for corner handles)
    EdgeHandle(ResizeEdge.Left, Modifier.align(Alignment.CenterStart).width(edgeThickness).fillMaxHeight().padding(vertical = cornerSize))
    EdgeHandle(ResizeEdge.Right, Modifier.align(Alignment.CenterEnd).width(edgeThickness).fillMaxHeight().padding(vertical = cornerSize))
    EdgeHandle(ResizeEdge.Top, Modifier.align(Alignment.TopCenter).fillMaxWidth().height(edgeThickness).padding(horizontal = cornerSize))
    EdgeHandle(ResizeEdge.Bottom, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(edgeThickness).padding(horizontal = cornerSize))
    // 4 corners
    EdgeHandle(ResizeEdge.TopLeft, Modifier.align(Alignment.TopStart).size(cornerSize))
    EdgeHandle(ResizeEdge.TopRight, Modifier.align(Alignment.TopEnd).size(cornerSize))
    EdgeHandle(ResizeEdge.BottomLeft, Modifier.align(Alignment.BottomStart).size(cornerSize))
    EdgeHandle(ResizeEdge.BottomRight, Modifier.align(Alignment.BottomEnd).size(cornerSize))
}
