package com.tajchert.trefoil.ui.htmlrender

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.platform.platformOpenLocalHtml
import com.tajchert.trefoil.ui.tr
import java.awt.event.KeyEvent as AwtKey
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.jetbrains.skia.Image

@Composable
internal fun HtmlRenderWebView(
    html: String,
    attachmentId: String,
    theme: HtmlRenderTheme,
    network: HtmlRenderNetworkAccess,
    fullScreen: Boolean,
    onContentHeight: (Float) -> Unit,
    onFailure: () -> Unit,
    modifier: Modifier = Modifier,
    networkKey: String? = null,
) {
    DesktopPageSurface(html, attachmentId, theme, network, fullScreen, onContentHeight, modifier, networkKey) {
        platformOpenLocalHtml("preview", html)
    }
}

/** Draw in the Compose layer, so clipping, scrolling, overlays and window scaling all stay in sync. */
@Composable
internal fun DesktopPageSurface(
    html: String,
    attachmentId: String,
    theme: HtmlRenderTheme,
    network: HtmlRenderNetworkAccess,
    fullScreen: Boolean,
    onContentHeight: (Float) -> Unit,
    modifier: Modifier,
    networkKey: String? = null,
    mermaid: Boolean = false,
    openExternal: () -> Boolean,
) {
    val density = LocalDensity.current.density
    val height by rememberUpdatedState(onContentHeight)
    val active = LocalPreviewVisible.current
    var visible by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf<PreviewSize?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val page = remember(html, attachmentId, network, networkKey, theme, active, visible, attempt) {
        if (active && visible) DesktopPreviewPage(html, theme, network, mermaid) else null
    }
    val pixels = remember(page) { mutableStateOf<ImageBitmap?>(null) }
    var loaded by remember(page) { mutableStateOf(false) }
    var failed by remember(page) { mutableStateOf(false) }
    var externalError by remember(page) { mutableStateOf(false) }
    val viewport = size
    SideEffect { page?.viewport?.value = viewport }
    LaunchedEffect(page) {
        if (page == null) return@LaunchedEffect
        // Do not launch a browser for a row that only flashed past during a fling.
        if (!fullScreen) delay(120)
        try {
            page.render(
                onHeight = { if (!fullScreen) withContext(Dispatchers.Main) { height(it) } },
                onFrame = { png ->
                    val bitmap = Image.makeFromEncoded(png).use { it.toComposeImageBitmap() }
                    withContext(Dispatchers.Main) {
                        pixels.value = bitmap
                        loaded = true
                    }
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val focus = remember(page) { FocusRequester() }
    Box(
        modifier.fillMaxSize().clipToBounds().background(Tf.colors.bg)
            .onGloballyPositioned { layout ->
                val inWindow = !layout.boundsInWindow().isEmpty
                visible = inWindow
                if (inWindow) {
                    val width = (layout.size.width / density).roundToInt().coerceIn(1, 4096)
                    val heightPx = (layout.size.height / density).roundToInt().coerceIn(1, 4096)
                    size = PreviewSize(width, heightPx, minOf(density, 2f, 3072f / maxOf(width, heightPx)))
                }
            }
            .then(if (page != null && loaded && !failed) Modifier
                .testTag("desktop-html-content")
                .previewInput(page, focus, fullScreen, density)
                .drawBehind {
                    pixels.value?.let { drawImage(it, dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt())) }
                } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (failed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (externalError) tr("Could not open the browser", "无法打开浏览器")
                    else tr("Preview unavailable. Check Edge or Chrome.", "内嵌预览不可用，请检查 Edge 或 Chrome。"),
                    style = TrefoilType.meta, color = Tf.colors.muted,
                )
                Row {
                    TextButton(onClick = { attempt++ }) { Text(tr("Retry", "重试")) }
                    TextButton(onClick = { externalError = !openExternal() }) { Text(tr("Open in browser", "在浏览器中打开")) }
                }
            }
        } else if (!loaded && active && visible) {
            Md3MorphingLoadingIndicator(size = 20.dp)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.previewInput(page: DesktopPreviewPage, focus: FocusRequester, fullScreen: Boolean, density: Float): Modifier {
    fun dispatch(method: String, params: JsonObjectBuilder.() -> Unit) {
        page.input.trySend(buildJsonObject { put("method", method); put("params", buildJsonObject(params)) })
    }
    fun PointerEvent.mouse(type: String) {
        val change = changes.firstOrNull() ?: return
        if (type == "mouseWheel" && !fullScreen) return // Inline scrolling belongs to the timeline.
        if (type == "mousePressed") focus.requestFocus()
        dispatch("Input.dispatchMouseEvent") {
            put("type", type)
            put("x", change.position.x / density)
            put("y", change.position.y / density)
            put("buttons", if (buttons.isPrimaryPressed) 1 else 0)
            if (type == "mouseWheel") {
                put("deltaY", change.scrollDelta.y * 64)
                put("deltaX", change.scrollDelta.x * 64)
            } else if (type != "mouseMoved") {
                put("button", "left")
                put("clickCount", 1)
            }
        }
        if (type != "mouseMoved") change.consume()
    }
    return focusRequester(focus).onPreviewKeyEvent { event ->
        if (event.key == Key.Escape) return@onPreviewKeyEvent false
        // Compose Desktop wraps AWT events. Typed characters arrive separately from key presses.
        if (event.type == KeyEventType.Unknown) {
            val text = event.utf16CodePoint.toChar()
            if (text != AwtKey.CHAR_UNDEFINED && !text.isISOControl()) {
                dispatch("Input.insertText") { put("text", text.toString()) }
            }
        } else dispatch("Input.dispatchKeyEvent") {
            val code = event.key.nativeKeyCode
            val virtualKey = when (code) {
                AwtKey.VK_ENTER -> 13
                AwtKey.VK_DELETE -> 46
                else -> code
            }
            val keyName = when (code) {
                AwtKey.VK_LEFT -> "ArrowLeft"
                AwtKey.VK_RIGHT -> "ArrowRight"
                AwtKey.VK_UP -> "ArrowUp"
                AwtKey.VK_DOWN -> "ArrowDown"
                AwtKey.VK_BACK_SPACE -> "Backspace"
                AwtKey.VK_SPACE -> " "
                else -> AwtKey.getKeyText(code)
            }
            put("type", if (event.type == KeyEventType.KeyUp) "keyUp" else "rawKeyDown")
            put("windowsVirtualKeyCode", virtualKey)
            put("key", keyName)
            put("modifiers", (if (event.isAltPressed) 1 else 0) or (if (event.isCtrlPressed) 2 else 0) or
                (if (event.isMetaPressed) 4 else 0) or (if (event.isShiftPressed) 8 else 0))
        }
        true
    }.focusable()
        .onPointerEvent(PointerEventType.Press) { if (it.buttons.isPrimaryPressed) it.mouse("mousePressed") }
        .onPointerEvent(PointerEventType.Release) { if (it.button == PointerButton.Primary) it.mouse("mouseReleased") }
        .onPointerEvent(PointerEventType.Move) { it.mouse("mouseMoved") }
        .onPointerEvent(PointerEventType.Scroll) { it.mouse("mouseWheel") }
}
