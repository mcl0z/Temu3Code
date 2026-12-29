package com.tajchert.trefoil.ui.platform

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.loadXmlImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.tajchert.trefoil.desktop.defaultDesktopDataDir
import com.tajchert.trefoil.ui.CUSTOM_BG_IMAGE_MAX_BYTES
import com.tajchert.trefoil.ui.CUSTOM_BG_IMAGE_MAX_EDGE_PX
import com.tajchert.trefoil.ui.CUSTOM_FONT_MAX_BYTES
import com.tajchert.trefoil.ui.ImageAnnotationStroke
import com.tajchert.trefoil.ui.ImageAnnotationTool
import com.tajchert.trefoil.ui.LocalHostAnimationsPaused
import com.tajchert.trefoil.ui.VARIABLE_FONT_WEIGHT_STOPS
import com.tajchert.trefoil.ui.computeArrowHeadPoints
import com.tajchert.trefoil.ui.formatImportedBackgroundDisplayName
import com.tajchert.trefoil.ui.formatImportedFontDisplayName
import com.tajchert.trefoil.ui.hasSfntFvarTable
import com.tajchert.trefoil.ui.isSupportedFontMagic
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.tr
import java.awt.BasicStroke
import java.awt.Color as AwtColor
import java.awt.Cursor
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Image
import java.awt.RenderingHints
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilenameFilter
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.Rect as SkiaRect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface as SkiaSurface
import org.xml.sax.InputSource

private val processStartNanos = System.nanoTime()

internal fun platformElapsedRealtime(): Long = (System.nanoTime() - processStartNanos) / 1_000_000L

/**
 * LIFO back-press callback stack for Desktop, mirroring Android's `OnBackPressedDispatcher` so
 * `PlatformBackHandler` and `Esc` (`ShortcutId.Dismiss`) unwind overlays, panels, and routes in order.
 */
internal class DesktopBackDispatcher {
    internal class Entry(
        var enabled: Boolean,
        val onBack: () -> Unit,
    )

    private val entries = ArrayDeque<Entry>()

    fun register(entry: Entry) {
        entries.addLast(entry)
    }

    fun unregister(entry: Entry) {
        entries.remove(entry)
    }

    fun dispatch(): Boolean {
        for (index in entries.indices.reversed()) {
            val entry = entries[index]
            if (entry.enabled) {
                entry.onBack()
                return true
            }
        }
        return false
    }
}

internal val LocalDesktopBackDispatcher = staticCompositionLocalOf<DesktopBackDispatcher?> { null }

@Composable
internal fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val dispatcher = LocalDesktopBackDispatcher.current ?: return
    val currentOnBack by rememberUpdatedState(onBack)
    val entry = remember(dispatcher) { DesktopBackDispatcher.Entry(enabled = enabled, onBack = { currentOnBack() }) }
    SideEffect {
        entry.enabled = enabled
    }
    DisposableEffect(dispatcher, entry) {
        dispatcher.register(entry)
        onDispose { dispatcher.unregister(entry) }
    }
}

@Composable
internal fun PlatformPredictiveBackHandler(
    enabled: Boolean = true,
    onProgress: (progress: Float) -> Unit,
    onCancel: () -> Unit,
    onCommit: () -> Unit,
) {
    PlatformBackHandler(enabled = enabled, onBack = onCommit)
}

@Composable
internal fun rememberPlatformBackAction(): (() -> Unit)? {
    val dispatcher = LocalDesktopBackDispatcher.current ?: return null
    return remember(dispatcher) { { dispatcher.dispatch() } }
}

@Composable
internal fun platformIsChineseLocale(): Boolean =
    Locale.getDefault().language.equals("zh", ignoreCase = true)

@Composable
internal fun platformScreenWidthDp(): Int = LocalDesktopWindowMetrics.current.widthDp

@Composable
internal fun platformScreenHeightDp(): Int = LocalDesktopWindowMetrics.current.heightDp

@Composable
internal fun platformHasHardwareKeyboard(): Boolean = true

@Composable
internal fun platformReducedMotion(): Boolean = false

internal fun CompositionLocalConsumerModifierNode.platformIsReducedMotion(): Boolean = false

@Composable
internal fun platformIs24HourFormat(): Boolean = true

internal fun platformBestDateTimePattern(locale: Locale, skeleton: String): String {
    val zh = locale.language.equals("zh", ignoreCase = true)
    return when (skeleton) {
        "EEE" -> if (zh) "E" else "EEE"
        "EEEMMMd" -> if (zh) "M月d日 E" else "EEE, MMM d"
        "MMMd" -> if (zh) "M月d日" else "MMM d"
        "yMMMd" -> if (zh) "yyyy年M月d日" else "MMM d, y"
        "Md" -> if (zh) "M/d" else "M/d"
        "Hm", "jm" -> "HH:mm"
        "MMMdy", "yMMM" -> if (zh) "yyyy年M月" else "MMM y"
        else -> skeleton
    }
}

@Composable
internal fun rememberPlatformShareText(): (String) -> Boolean = remember {
    { text ->
        if (text.isBlank()) false else runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(StringSelection(text), null)
            true
        }.getOrDefault(false)
    }
}

private val MARKDOWN_INVALID_CHARS = Regex("[<>:\"/\\\\|?*\\p{Cntrl}]")
private val MARKDOWN_WHITESPACE = Regex("\\s+")
private val HTML_FILENAME_INVALID_CHARS = Regex("[^a-zA-Z0-9._-]")

private fun sanitizeMarkdownFileName(suggestedTitle: String?): String {
    val cleaned = suggestedTitle.orEmpty()
        .replace(MARKDOWN_INVALID_CHARS, "_")
        .replace(MARKDOWN_WHITESPACE, " ")
        .trim()
        .trim('.')
        .take(60)
        .ifBlank { "response" }
    return if (cleaned.endsWith(".md", ignoreCase = true)) cleaned else "$cleaned.md"
}

/** Optional lightweight UI feedback callback hooked up by the Desktop shell (e.g. notice banner). */
@Volatile
internal var desktopSaveFeedbackHandler: ((String) -> Unit)? = null

private fun activeDesktopFrame(): Frame? =
    Frame.getFrames().firstOrNull { it.isActive } ?: Frame.getFrames().firstOrNull { it.isDisplayable }

@Composable
internal fun rememberPlatformSaveMarkdown(): ((text: String, suggestedTitle: String?) -> Boolean)? {
    val scope = rememberCoroutineScope()
    return remember(scope) {
        { text, suggestedTitle ->
            if (text.isBlank()) {
                false
            } else {
                val defaultName = sanitizeMarkdownFileName(suggestedTitle)
                var chosenFile: File? = null
                val showDialog = Runnable {
                    val owner = activeDesktopFrame()
                    val dialog = FileDialog(owner, l10n("Save Markdown", "保存 Markdown"), FileDialog.SAVE).apply {
                        file = defaultName
                        isVisible = true
                    }
                    val dir = dialog.directory
                    val chosen = dialog.file
                    dialog.dispose()
                    if (!dir.isNullOrBlank() && !chosen.isNullOrBlank()) {
                        val finalName = if (chosen.endsWith(".md", ignoreCase = true)) chosen else "$chosen.md"
                        chosenFile = File(dir, finalName)
                    }
                }
                val dialogOk = runCatching {
                    if (SwingUtilities.isEventDispatchThread()) {
                        showDialog.run()
                    } else {
                        SwingUtilities.invokeAndWait(showDialog)
                    }
                    true
                }.getOrDefault(false)
                val target = if (dialogOk) chosenFile else null
                if (target == null) {
                    false
                } else {
                    scope.launch(Dispatchers.IO) {
                        val written = runCatching {
                            target.writeText(text, Charsets.UTF_8)
                            true
                        }.getOrDefault(false)
                        desktopSaveFeedbackHandler?.invoke(
                            if (written) l10n("Saved Markdown: ${target.name}", "已保存 Markdown：${target.name}")
                            else l10n("Could not save Markdown file.", "保存 Markdown 文件失败。"),
                        )
                    }
                    true
                }
            }
        }
    }
}

@Composable
internal fun rememberPlatformShareTextWithTitle(): (text: String, suggestedTitle: String?) -> Boolean {
    val saveMarkdown = rememberPlatformSaveMarkdown()
    val copyText = rememberPlatformShareText()
    return remember(saveMarkdown, copyText) {
        { text, suggestedTitle ->
            if (text.isBlank()) false
            else saveMarkdown?.invoke(text, suggestedTitle) ?: copyText(text)
        }
    }
}

@Composable
internal fun <T> StateFlow<T>.collectAsPlatformState(): State<T> = collectAsState()

@Composable
internal fun PlatformForegroundEffect(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) {
    val paused = LocalHostAnimationsPaused.current
    LaunchedEffect(*keys, paused) {
        if (!paused) {
            block()
        }
    }
}

internal val PlatformHorizontalResizePointer: PointerIcon =
    PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR))

internal fun platformIsSoftKeyboardKeyEvent(nativeKeyEvent: Any?): Boolean = false

internal fun platformKeyRepeatCount(nativeKeyEvent: Any?): Int = 0

internal fun platformFullScreenDialogProperties(): DialogProperties =
    DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)

internal fun platformDecodeImageBitmap(bytes: ByteArray, maxEdgePx: Int): ImageBitmap? = runCatching {
    SkiaImage.makeFromEncoded(bytes).use { skia ->
        val srcW = skia.width
        val srcH = skia.height
        if (srcW <= 0 || srcH <= 0) return@runCatching null
        val edge = maxOf(srcW, srcH)
        if (maxEdgePx <= 0 || edge <= maxEdgePx) {
            skia.toComposeImageBitmap()
        } else {
            val scale = maxEdgePx.toDouble() / edge.toDouble()
            val targetW = (srcW * scale).toInt().coerceAtLeast(1)
            val targetH = (srcH * scale).toInt().coerceAtLeast(1)
            SkiaSurface.makeRasterN32Premul(targetW, targetH).use { surface ->
                surface.canvas.drawImageRect(
                    image = skia,
                    src = SkiaRect.makeWH(srcW.toFloat(), srcH.toFloat()),
                    dst = SkiaRect.makeWH(targetW.toFloat(), targetH.toFloat()),
                    samplingMode = SamplingMode.MITCHELL,
                    paint = null,
                    strict = true,
                )
                surface.makeImageSnapshot().use { resized ->
                    resized.toComposeImageBitmap()
                }
            }
        }
    }
}.getOrNull()

private fun resolveDesktopFile(uriString: String): File =
    if (uriString.startsWith("file://")) File(URI(uriString)) else File(uriString)

private fun readDesktopBufferedImage(file: File): BufferedImage? {
    ImageIO.read(file)?.let { return it }
    val bytes = file.readBytes()
    val pngBytes = SkiaImage.makeFromEncoded(bytes).use { skia ->
        skia.encodeToData(EncodedImageFormat.PNG)?.use { it.bytes }
    } ?: return null
    return ImageIO.read(ByteArrayInputStream(pngBytes))
}

private fun scaleBufferedImage(src: BufferedImage, maxEdgePx: Int): BufferedImage {
    val edge = maxOf(src.width, src.height)
    val targetW: Int
    val targetH: Int
    if (edge > maxEdgePx) {
        val scale = maxEdgePx.toDouble() / edge.toDouble()
        targetW = (src.width * scale).toInt().coerceAtLeast(1)
        targetH = (src.height * scale).toInt().coerceAtLeast(1)
    } else {
        targetW = src.width
        targetH = src.height
    }
    val out = BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB)
    val g = out.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.drawImage(src, 0, 0, targetW, targetH, null)
    } finally {
        g.dispose()
    }
    return out
}

private const val DESKTOP_THUMBNAIL_CACHE_MAX_ENTRIES = 96
private const val DESKTOP_TEMP_MAX_AGE_MS = 24L * 60L * 60L * 1000L

private val desktopThumbnailCacheLock = Any()
private val desktopThumbnailCache = object : LinkedHashMap<String, ImageBitmap>(DESKTOP_THUMBNAIL_CACHE_MAX_ENTRIES, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
        size > DESKTOP_THUMBNAIL_CACHE_MAX_ENTRIES
}

private fun getCachedDesktopThumbnail(key: String): ImageBitmap? = synchronized(desktopThumbnailCacheLock) {
    desktopThumbnailCache[key]
}

private fun putCachedDesktopThumbnail(key: String, bitmap: ImageBitmap) {
    synchronized(desktopThumbnailCacheLock) {
        desktopThumbnailCache[key] = bitmap
    }
}

private val desktopTempCleaned = AtomicBoolean(false)
private val desktopTempCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private fun desktopTempDir(): File {
    val dir = File(System.getProperty("java.io.tmpdir"), "temu3code-temp")
    if (!dir.exists()) {
        dir.mkdirs()
    }
    if (desktopTempCleaned.compareAndSet(false, true)) {
        desktopTempCleanupScope.launch {
            runCatching {
                val cutoff = System.currentTimeMillis() - DESKTOP_TEMP_MAX_AGE_MS
                dir.listFiles()?.forEach { entry ->
                    if (entry.isFile && entry.lastModified() in 1L until cutoff) {
                        runCatching { entry.delete() }
                    }
                }
            }
        }
    }
    return dir
}

@Composable
internal fun rememberPlatformLocalImageThumbnail(uriString: String, isImage: Boolean, maxEdgePx: Int = 96): ImageBitmap? {
    if (!isImage) return null
    var bitmap by remember(uriString, maxEdgePx) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uriString, maxEdgePx) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val file = resolveDesktopFile(uriString)
                if (!file.isFile || file.length() > 20L * 1024L * 1024L) return@runCatching null
                val cacheKey = "${file.absolutePath}:${file.lastModified()}:$maxEdgePx"
                getCachedDesktopThumbnail(cacheKey)?.let { return@runCatching it }
                val decoded = platformDecodeImageBitmap(file.readBytes(), maxEdgePx) ?: return@runCatching null
                putCachedDesktopThumbnail(cacheKey, decoded)
                decoded
            }.getOrNull()
        }
    }
    return bitmap
}

@Composable
internal fun rememberPlatformLocalImageBitmap(uriString: String, maxEdgePx: Int): ImageBitmap? {
    var bitmap by remember(uriString, maxEdgePx) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uriString, maxEdgePx) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val file = resolveDesktopFile(uriString)
                if (!file.isFile || file.length() > 40L * 1024L * 1024L) return@runCatching null
                platformDecodeImageBitmap(file.readBytes(), maxEdgePx) ?: run {
                    val buffered = ImageIO.read(file) ?: return@run null
                    val scaled = if (maxOf(buffered.width, buffered.height) > maxEdgePx) {
                        scaleBufferedImage(buffered, maxEdgePx)
                    } else {
                        buffered
                    }
                    scaled.toComposeImageBitmap()
                }
            }.getOrNull()
        }
    }
    return bitmap
}

internal suspend fun platformRenderAnnotatedImage(
    sourceUri: String,
    strokes: List<ImageAnnotationStroke>,
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val file = resolveDesktopFile(sourceUri)
        require(file.isFile && file.canRead()) { "Source image file is not readable" }
        val src = readDesktopBufferedImage(file) ?: error("Could not decode source image")
        val canvasImg = scaleBufferedImage(src, maxEdgePx = 2048)
        val width = canvasImg.width.toFloat()
        val height = canvasImg.height.toFloat()
        val minEdge = minOf(width, height)
        val g = canvasImg.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            strokes.forEach { stroke ->
                if (stroke.points.isEmpty()) return@forEach
                val awtColor = AwtColor(stroke.colorArgb.toInt(), true)
                val strokeWidth = (stroke.widthFraction * minEdge).coerceAtLeast(2f)
                g.color = awtColor
                g.stroke = BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                when (stroke.tool) {
                    ImageAnnotationTool.Brush -> {
                        if (stroke.points.size == 1) {
                            val p = stroke.points.first()
                            val r = strokeWidth / 2f
                            g.fill(Ellipse2D.Float(p.x * width - r, p.y * height - r, strokeWidth, strokeWidth))
                        } else {
                            val path = Path2D.Float()
                            val first = stroke.points.first()
                            path.moveTo(first.x * width, first.y * height)
                            for (i in 1 until stroke.points.size) {
                                val p = stroke.points[i]
                                path.lineTo(p.x * width, p.y * height)
                            }
                            g.draw(path)
                        }
                    }
                    ImageAnnotationTool.Arrow -> {
                        if (stroke.points.size < 2) return@forEach
                        val start = stroke.points.first()
                        val end = stroke.points.last()
                        val sx = start.x * width
                        val sy = start.y * height
                        val ex = end.x * width
                        val ey = end.y * height
                        val head = computeArrowHeadPoints(sx, sy, ex, ey, strokeWidth) ?: return@forEach
                        g.draw(Line2D.Float(sx, sy, head.shaftEndX, head.shaftEndY))
                        val tri = Path2D.Float().apply {
                            moveTo(ex, ey)
                            lineTo(head.leftX, head.leftY)
                            lineTo(head.rightX, head.rightY)
                            closePath()
                        }
                        g.fill(tri)
                    }
                    ImageAnnotationTool.Rect -> {
                        if (stroke.points.size < 2) return@forEach
                        val a = stroke.points.first()
                        val b = stroke.points.last()
                        val left = minOf(a.x, b.x) * width
                        val top = minOf(a.y, b.y) * height
                        val rectW = kotlin.math.abs(b.x - a.x) * width
                        val rectH = kotlin.math.abs(b.y - a.y) * height
                        if (rectW >= 1f || rectH >= 1f) {
                            g.draw(Rectangle2D.Float(left, top, rectW, rectH))
                        }
                    }
                }
            }
        } finally {
            g.dispose()
        }
        val outFile = File.createTempFile("trefoil-annotated-", ".png", desktopTempDir())
        if (!ImageIO.write(canvasImg, "png", outFile) || !outFile.isFile || outFile.length() == 0L) {
            error("Failed to write annotated PNG")
        }
        outFile.absolutePath
    }
}

@Composable
internal fun rememberPlatformMultiFilePicker(onPicked: (List<String>) -> Unit): () -> Unit {
    val currentOnPicked by rememberUpdatedState(onPicked)
    return remember {
        {
            SwingUtilities.invokeLater {
                val dialog = FileDialog(activeDesktopFrame(), l10n("Select Files", "选择文件"), FileDialog.LOAD).apply {
                    isMultipleMode = true
                    isVisible = true
                }
                val files = dialog.files?.map { it.absolutePath }.orEmpty()
                dialog.dispose()
                if (files.isNotEmpty()) currentOnPicked(files)
            }
        }
    }
}

private val ICON_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

@Composable
internal fun rememberPlatformSingleImagePicker(onPicked: (String) -> Unit): () -> Unit {
    val currentOnPicked by rememberUpdatedState(onPicked)
    return remember {
        {
            SwingUtilities.invokeLater {
                val dialog = FileDialog(activeDesktopFrame(), l10n("Select Image", "选择图片"), FileDialog.LOAD).apply {
                    isMultipleMode = false
                    filenameFilter = FilenameFilter { _, name ->
                        name.substringAfterLast('.', "").lowercase(Locale.ROOT) in ICON_IMAGE_EXTENSIONS
                    }
                    isVisible = true
                }
                val file = dialog.files?.firstOrNull()
                dialog.dispose()
                if (file != null && file.isFile) currentOnPicked(file.absolutePath)
            }
        }
    }
}

@Composable
internal fun rememberPlatformCameraCapture(onCaptured: (String) -> Unit): (() -> Unit)? = null

/**
 * Reads copied files (`javaFileListFlavor`) or a copied bitmap (`imageFlavor`) from the desktop system clipboard.
 * Returns empty when the clipboard holds only plain text so standard text paste keeps working untouched.
 */
internal fun platformReadClipboardAttachmentPaths(): List<String> = runCatching<List<String>> {
    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
    val contents = clipboard.getContents(null) ?: return@runCatching emptyList()
    if (contents.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
        val raw = contents.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>
        val files = raw.orEmpty()
            .filterIsInstance<File>()
            .filter { it.isFile && it.canRead() }
            .map { it.absolutePath }
        if (files.isNotEmpty()) return@runCatching files
    }
    if (contents.isDataFlavorSupported(DataFlavor.imageFlavor)) {
        val image = contents.getTransferData(DataFlavor.imageFlavor) as? Image ?: return@runCatching emptyList()
        val buffered = toBufferedImage(image) ?: return@runCatching emptyList()
        val out = File.createTempFile("trefoil-clipboard-", ".png", desktopTempDir())
        if (ImageIO.write(buffered, "png", out) && out.isFile && out.length() > 0L) {
            return@runCatching listOf(out.absolutePath)
        }
    }
    emptyList()
}.getOrDefault(emptyList())

private fun toBufferedImage(image: Image): BufferedImage? {
    if (image is BufferedImage) return image
    val width = image.getWidth(null)
    val height = image.getHeight(null)
    if (width <= 0 || height <= 0) return null
    val buffered = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val g = buffered.createGraphics()
    try {
        g.drawImage(image, 0, 0, null)
    } finally {
        g.dispose()
    }
    return buffered
}

@Composable
internal fun rememberPlatformSingleTextFilePicker(
    onReading: (Boolean) -> Unit = {},
    onPicked: (String) -> Unit,
    onError: (String) -> Unit = {},
): () -> Unit {
    val currentOnReading by rememberUpdatedState(onReading)
    val currentOnPicked by rememberUpdatedState(onPicked)
    val currentOnError by rememberUpdatedState(onError)
    return remember {
        {
            currentOnReading(true)
            SwingUtilities.invokeLater {
                val dialog = FileDialog(activeDesktopFrame(), l10n("Select Key File", "选择密钥文件"), FileDialog.LOAD).apply {
                    isMultipleMode = false
                    isVisible = true
                }
                val file = dialog.files?.firstOrNull()
                dialog.dispose()
                currentOnReading(false)
                if (file != null) {
                    runCatching { file.readText() }
                        .onSuccess(currentOnPicked)
                        .onFailure { currentOnError(it.message ?: "Could not read file") }
                }
            }
        }
    }
}

@Composable
internal fun PlatformSnoozeDateTimeDialog(
    initialMillis: Long,
    minMillis: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    var hoursText by remember(initialMillis) { mutableStateOf("1") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Snooze until", "延后提醒")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Hours from now (or pick a preset below):", "输入延后小时数："))
                OutlinedTextField(
                    value = hoursText,
                    onValueChange = { hoursText = it.filter(Char::isDigit).take(3) },
                    singleLine = true,
                    label = { Text(tr("Hours", "小时")) },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val hours = hoursText.toLongOrNull()?.coerceIn(1L, 720L) ?: 1L
                onConfirm(maxOf(minMillis, System.currentTimeMillis() + hours * 3_600_000L))
            }) { Text(tr("Confirm", "确定")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Cancel", "取消")) }
        },
    )
}

private fun loadWindowsSystemChineseSansFamily(): FontFamily? {
    val os = System.getProperty("os.name").orEmpty()
    if (!os.contains("win", ignoreCase = true)) return null
    val winDir = System.getenv("WINDIR")?.takeIf { it.isNotBlank() } ?: "C:\\Windows"
    val fontsDir = File(winDir, "Fonts")
    val light = File(fontsDir, "msyhl.ttc").takeIf { it.isFile && it.canRead() }
        ?: File(fontsDir, "msyhl.ttf").takeIf { it.isFile && it.canRead() }
    val regular = File(fontsDir, "msyh.ttc").takeIf { it.isFile && it.canRead() }
        ?: File(fontsDir, "msyh.ttf").takeIf { it.isFile && it.canRead() }
        ?: return null
    val bold = File(fontsDir, "msyhbd.ttc").takeIf { it.isFile && it.canRead() }
        ?: File(fontsDir, "msyhbd.ttf").takeIf { it.isFile && it.canRead() }
        ?: regular
    return runCatching {
        val fonts = buildList {
            if (light != null) {
                add(Font(light, FontWeight.Light, FontStyle.Normal))
            }
            add(Font(regular, FontWeight.Normal, FontStyle.Normal))
            add(Font(regular, FontWeight.Medium, FontStyle.Normal))
            add(Font(bold, FontWeight.SemiBold, FontStyle.Normal))
            add(Font(bold, FontWeight.Bold, FontStyle.Normal))
            add(Font(bold, FontWeight.ExtraBold, FontStyle.Normal))
        }
        FontFamily(fonts)
    }.getOrNull()
}

private val desktopSystemSansFamily: FontFamily by lazy {
    loadWindowsSystemChineseSansFamily() ?: FontFamily.SansSerif
}

private val desktopInterFamily: FontFamily by lazy {
    // On Windows, bundling Latin-only Inter causes Skia to fall back to mismatched/Japanese CJK glyphs (e.g. 眞)
    // with poor hinting at 100-125% DPI. Prefer native Microsoft YaHei Regular+Bold when present so Chinese + Latin
    // render crisply with proper weights, matching mobile sharpness.
    val winYaHei = if (Locale.getDefault().language.equals("zh", ignoreCase = true)) loadWindowsSystemChineseSansFamily() else null
    winYaHei ?: runCatching {
        FontFamily(
            VARIABLE_FONT_WEIGHT_STOPS.map { weight ->
                Font("font/inter.ttf", FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
            },
        )
    }.getOrDefault(FontFamily.SansSerif)
}

private val desktopMonoFamily: FontFamily by lazy {
    runCatching {
        FontFamily(
            VARIABLE_FONT_WEIGHT_STOPS.map { weight ->
                Font("font/jetbrains_mono.ttf", FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
            },
        )
    }.getOrDefault(FontFamily.Monospace)
}

private val desktopComicFamily: FontFamily by lazy {
    runCatching {
        FontFamily(
            Font("font/comic_neue.ttf", FontWeight.Normal),
            Font("font/comic_neue.ttf", FontWeight.Medium),
            Font("font/comic_neue_bold.ttf", FontWeight.SemiBold),
            Font("font/comic_neue_bold.ttf", FontWeight.Bold),
        )
    }.getOrDefault(FontFamily.Cursive)
}

private val desktopComicBoldFamily: FontFamily by lazy {
    runCatching {
        FontFamily(
            Font("font/comic_neue_bold.ttf", FontWeight.Normal),
            Font("font/comic_neue_bold.ttf", FontWeight.Medium),
            Font("font/comic_neue_bold.ttf", FontWeight.SemiBold),
            Font("font/comic_neue_bold.ttf", FontWeight.Bold),
        )
    }.getOrDefault(FontFamily.Cursive)
}

private val desktopHuninnFamily: FontFamily by lazy {
    runCatching {
        FontFamily(
            Font("font/jf_openhuninn.ttf", FontWeight.Normal),
            Font("font/jf_openhuninn.ttf", FontWeight.Medium),
            Font("font/jf_openhuninn.ttf", FontWeight.SemiBold),
            Font("font/jf_openhuninn.ttf", FontWeight.Bold),
        )
    }.getOrDefault(FontFamily.SansSerif)
}

private val desktopNeoXiHeiFamily: FontFamily by lazy {
    runCatching {
        FontFamily(
            Font("font/lxgw_neo_xihei.ttf", FontWeight.Normal),
            Font("font/lxgw_neo_xihei.ttf", FontWeight.Medium),
            Font("font/lxgw_neo_xihei.ttf", FontWeight.SemiBold),
            Font("font/lxgw_neo_xihei.ttf", FontWeight.Bold),
        )
    }.getOrDefault(FontFamily.SansSerif)
}

internal fun platformSystemSansFontFamily(): FontFamily = desktopSystemSansFamily
internal fun platformInterFontFamily(): FontFamily = desktopInterFamily
internal fun platformMonoFontFamily(): FontFamily = desktopMonoFamily
internal fun platformComicFontFamily(): FontFamily = desktopComicFamily
internal fun platformComicBoldFontFamily(): FontFamily = desktopComicBoldFamily
internal fun platformHuninnFontFamily(): FontFamily = desktopHuninnFamily
internal fun platformNeoXiHeiFontFamily(): FontFamily = desktopNeoXiHeiFamily

private var desktopCustomUiFontFamily by mutableStateOf<FontFamily?>(null)
@Volatile private var desktopCustomUiFontLoaded = false

private fun desktopCustomFontFile(): File =
    File(File(defaultDesktopDataDir(), "custom_fonts"), "ui_custom_font.ttf")

private fun loadDesktopCustomFont(file: File): FontFamily? {
    if (!file.isFile || file.length() <= 4L || file.length() > CUSTOM_FONT_MAX_BYTES) return null
    val header = ByteArray(4)
    val read = runCatching { file.inputStream().use { it.read(header) } }.getOrDefault(0)
    if (read < 4 || !isSupportedFontMagic(header)) return null
    if (hasSfntFvarTable(file)) {
        runCatching {
            FontFamily(
                VARIABLE_FONT_WEIGHT_STOPS.map { weight ->
                    Font(
                        file = file,
                        weight = FontWeight(weight),
                        variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
                    )
                },
            )
        }.getOrNull()?.let { return it }
    }
    return runCatching {
        FontFamily(
            Font(file, FontWeight.Normal),
            Font(file, FontWeight.Medium),
            Font(file, FontWeight.SemiBold),
            Font(file, FontWeight.Bold),
        )
    }.getOrNull()
}

@Composable
internal fun rememberPlatformEnsureCustomFontLoaded() {
    LaunchedEffect(Unit) {
        if (desktopCustomUiFontLoaded) return@LaunchedEffect
        desktopCustomUiFontLoaded = true
        val loaded = withContext(Dispatchers.IO) { loadDesktopCustomFont(desktopCustomFontFile()) }
        if (loaded != null && desktopCustomUiFontFamily == null) {
            desktopCustomUiFontFamily = loaded
        }
    }
}

internal fun platformCustomUiFontFamily(): FontFamily? = desktopCustomUiFontFamily

@Composable
internal fun rememberPlatformCustomFontPicker(onResult: (Result<String>) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val latestOnResult by rememberUpdatedState(onResult)
    return remember(scope) {
        {
            SwingUtilities.invokeLater {
                val dialog = FileDialog(activeDesktopFrame(), l10n("Import Font (.ttf / .otf)", "导入自定义字体 (.ttf / .otf)"), FileDialog.LOAD).apply {
                    filenameFilter = FilenameFilter { _, name ->
                        val lower = name.lowercase(Locale.ROOT)
                        lower.endsWith(".ttf") || lower.endsWith(".otf") || lower.endsWith(".ttc")
                    }
                    isVisible = true
                }
                val dir = dialog.directory
                val fileName = dialog.file
                dialog.dispose()
                if (dir.isNullOrBlank() || fileName.isNullOrBlank()) return@invokeLater
                val src = File(dir, fileName)
                scope.launch {
                    val imported = withContext(Dispatchers.IO) {
                        runCatching {
                            if (!src.isFile) throw IllegalArgumentException(l10n("Selected file does not exist.", "所选文件不存在。"))
                            if (src.length() > CUSTOM_FONT_MAX_BYTES) {
                                throw IllegalArgumentException(l10n("Font file exceeds 48 MB limit.", "字体文件超过 48 MB 上限。"))
                            }
                            val header = ByteArray(4)
                            val read = src.inputStream().use { it.read(header) }
                            if (read < 4 || !isSupportedFontMagic(header)) {
                                throw IllegalArgumentException(l10n("Unsupported font file. Please choose a .ttf, .otf, or .ttc font.", "不支持的字体格式，请选择 .ttf、.otf 或 .ttc 字体文件。"))
                            }
                            val targetDir = File(defaultDesktopDataDir(), "custom_fonts").apply { mkdirs() }
                            val tmp = File(targetDir, "ui_custom_font.tmp")
                            try {
                                src.copyTo(tmp, overwrite = true)
                                val family = loadDesktopCustomFont(tmp)
                                    ?: throw IllegalArgumentException(l10n("Desktop engine could not parse this font file.", "桌面端无法解析该字体文件。"))
                                val dst = desktopCustomFontFile()
                                if (dst.exists()) dst.delete()
                                if (!tmp.renameTo(dst)) {
                                    tmp.copyTo(dst, overwrite = true)
                                    tmp.delete()
                                }
                                val finalFamily = loadDesktopCustomFont(dst) ?: family
                                finalFamily to formatImportedFontDisplayName(src.name)
                            } catch (err: Throwable) {
                                tmp.delete()
                                throw err
                            }
                        }
                    }
                    imported.onSuccess { (family, name) ->
                        desktopCustomUiFontLoaded = true
                        desktopCustomUiFontFamily = family
                        latestOnResult(Result.success(name))
                    }.onFailure { err ->
                        latestOnResult(Result.failure(err))
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberPlatformClearCustomFont(): () -> Unit {
    val scope = rememberCoroutineScope()
    return remember(scope) {
        {
            desktopCustomUiFontLoaded = true
            desktopCustomUiFontFamily = null
            scope.launch(Dispatchers.IO) {
                runCatching { desktopCustomFontFile().delete() }
            }
        }
    }
}

private var desktopCustomBgImage by mutableStateOf<ImageBitmap?>(null)
@Volatile private var desktopCustomBgLoaded = false

private fun desktopCustomBackgroundFile(): File =
    File(File(defaultDesktopDataDir(), "custom_backgrounds"), "app_background.jpg")

private fun loadDesktopCustomBackground(file: File): ImageBitmap? {
    if (!file.isFile || file.length() <= 16L || file.length() > CUSTOM_BG_IMAGE_MAX_BYTES) return null
    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
    return platformDecodeImageBitmap(bytes, CUSTOM_BG_IMAGE_MAX_EDGE_PX)
}

@Composable
internal fun rememberPlatformEnsureCustomBackgroundLoaded() {
    LaunchedEffect(Unit) {
        if (desktopCustomBgLoaded) return@LaunchedEffect
        desktopCustomBgLoaded = true
        val loaded = withContext(Dispatchers.IO) { loadDesktopCustomBackground(desktopCustomBackgroundFile()) }
        if (loaded != null && desktopCustomBgImage == null) {
            desktopCustomBgImage = loaded
        }
    }
}

internal fun platformCustomBackgroundImage(): ImageBitmap? = desktopCustomBgImage

private const val DESKTOP_BLUR_MAX_SHORT_EDGE_PX = 480
private const val DESKTOP_BLUR_CACHE_SLOTS = 2

private val desktopBlurredBgCacheLock = Any()
private val desktopBlurredBgCache = object : LinkedHashMap<Pair<Long, Float>, ImageBitmap>(DESKTOP_BLUR_CACHE_SLOTS + 1, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Long, Float>, ImageBitmap>?): Boolean =
        size > DESKTOP_BLUR_CACHE_SLOTS
}

private fun getCachedBlurredBackground(key: Pair<Long, Float>): ImageBitmap? =
    synchronized(desktopBlurredBgCacheLock) { desktopBlurredBgCache[key] }

private fun putCachedBlurredBackground(key: Pair<Long, Float>, bitmap: ImageBitmap) {
    synchronized(desktopBlurredBgCacheLock) { desktopBlurredBgCache[key] = bitmap }
}

private fun renderDesktopBlurredBackground(
    base: ImageBitmap,
    blurDp: Float,
    densityScale: Float,
): ImageBitmap? = runCatching {
    val srcBitmap = base.asSkiaBitmap()
    val srcW = srcBitmap.width
    val srcH = srcBitmap.height
    if (srcW <= 0 || srcH <= 0) return@runCatching null
    val shortEdge = minOf(srcW, srcH)
    val scale = if (shortEdge > DESKTOP_BLUR_MAX_SHORT_EDGE_PX) {
        DESKTOP_BLUR_MAX_SHORT_EDGE_PX.toFloat() / shortEdge.toFloat()
    } else {
        1f
    }
    val targetW = (srcW * scale).roundToInt().coerceAtLeast(1)
    val targetH = (srcH * scale).roundToInt().coerceAtLeast(1)
    // Scale blur sigma proportionally to downsampled pixel space so visual softness matches full-res.
    val sigma = (blurDp * densityScale.coerceAtLeast(1f) * scale * 0.65f).coerceIn(0.5f, 48f)
    SkiaImage.makeFromBitmap(srcBitmap).use { skiaImg ->
        SkiaSurface.makeRasterN32Premul(targetW, targetH).use { surface ->
            ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP).use { filter ->
                SkiaPaint().use { paint ->
                    paint.imageFilter = filter
                    surface.canvas.drawImageRect(
                        image = skiaImg,
                        src = SkiaRect.makeWH(srcW.toFloat(), srcH.toFloat()),
                        dst = SkiaRect.makeWH(targetW.toFloat(), targetH.toFloat()),
                        samplingMode = SamplingMode.LINEAR,
                        paint = paint,
                        strict = true,
                    )
                }
            }
            surface.makeImageSnapshot().use { it.toComposeImageBitmap() }
        }
    }
}.getOrNull()

internal fun platformSupportsNativeBlur(): Boolean = false

@Composable
internal fun rememberPlatformBlurredBackgroundImage(
    base: ImageBitmap?,
    blurDp: Float,
    revision: Long,
): ImageBitmap? {
    if (base == null || blurDp <= 0.25f) return base
    val density = LocalDensity.current.density
    val quantizedRadius = (blurDp * 2f).roundToInt() / 2f
    val cacheKey = revision to quantizedRadius
    val cached = getCachedBlurredBackground(cacheKey)
    var rendered by remember(base, revision) { mutableStateOf<ImageBitmap?>(cached) }
    if (cached != null) return cached
    LaunchedEffect(base, revision, quantizedRadius, density) {
        getCachedBlurredBackground(cacheKey)?.let {
            rendered = it
            return@LaunchedEffect
        }
        val blurred = withContext(Dispatchers.Default) {
            renderDesktopBlurredBackground(base, quantizedRadius, density)
        }
        if (blurred != null) {
            putCachedBlurredBackground(cacheKey, blurred)
            rendered = blurred
        }
    }
    return rendered ?: base
}

@Composable
internal fun rememberPlatformCustomBackgroundPicker(onResult: (Result<String>) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val latestOnResult by rememberUpdatedState(onResult)
    return remember(scope) {
        {
            SwingUtilities.invokeLater {
                val dialog = FileDialog(
                    activeDesktopFrame(),
                    l10n("Choose Background Image", "选择背景图片"),
                    FileDialog.LOAD,
                ).apply {
                    filenameFilter = FilenameFilter { _, name ->
                        val lower = name.lowercase(Locale.ROOT)
                        lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                            lower.endsWith(".webp") || lower.endsWith(".bmp") || lower.endsWith(".gif")
                    }
                    isVisible = true
                }
                val dir = dialog.directory
                val fileName = dialog.file
                dialog.dispose()
                if (dir.isNullOrBlank() || fileName.isNullOrBlank()) return@invokeLater
                val src = File(dir, fileName)
                scope.launch {
                    val imported = withContext(Dispatchers.IO) {
                        runCatching {
                            if (!src.isFile) throw IllegalArgumentException(l10n("Selected file does not exist.", "所选文件不存在。"))
                            if (src.length() > CUSTOM_BG_IMAGE_MAX_BYTES) {
                                throw IllegalArgumentException(l10n("Image exceeds 32 MB limit.", "图片超过 32 MB 上限。"))
                            }
                            val rawBytes = src.readBytes()
                            val encodedOut: ByteArray = SkiaImage.makeFromEncoded(rawBytes).use { skia ->
                                val srcW = skia.width
                                val srcH = skia.height
                                if (srcW <= 0 || srcH <= 0) {
                                    throw IllegalArgumentException(l10n("Unable to decode selected image.", "无法解析所选图片文件。"))
                                }
                                val edge = maxOf(srcW, srcH)
                                if (edge <= CUSTOM_BG_IMAGE_MAX_EDGE_PX) {
                                    skia.encodeToData(EncodedImageFormat.JPEG, 92)?.use { it.bytes } ?: rawBytes
                                } else {
                                    val scale = CUSTOM_BG_IMAGE_MAX_EDGE_PX.toDouble() / edge.toDouble()
                                    val targetW = (srcW * scale).toInt().coerceAtLeast(1)
                                    val targetH = (srcH * scale).toInt().coerceAtLeast(1)
                                    SkiaSurface.makeRasterN32Premul(targetW, targetH).use { surface ->
                                        surface.canvas.drawImageRect(
                                            image = skia,
                                            src = SkiaRect.makeWH(srcW.toFloat(), srcH.toFloat()),
                                            dst = SkiaRect.makeWH(targetW.toFloat(), targetH.toFloat()),
                                            samplingMode = SamplingMode.MITCHELL,
                                            paint = null,
                                            strict = true,
                                        )
                                        surface.makeImageSnapshot().use { resized ->
                                            resized.encodeToData(EncodedImageFormat.JPEG, 92)?.use { it.bytes }
                                                ?: throw IllegalStateException(l10n("Failed to encode background image.", "保存背景图片失败。"))
                                        }
                                    }
                                }
                            }
                            val bitmap = platformDecodeImageBitmap(encodedOut, CUSTOM_BG_IMAGE_MAX_EDGE_PX)
                                ?: throw IllegalArgumentException(l10n("Unable to decode selected image.", "无法解析所选图片文件。"))
                            val targetDir = File(defaultDesktopDataDir(), "custom_backgrounds").apply { mkdirs() }
                            val tmp = File(targetDir, "app_background.tmp")
                            try {
                                tmp.writeBytes(encodedOut)
                                val dst = desktopCustomBackgroundFile()
                                if (dst.exists()) dst.delete()
                                if (!tmp.renameTo(dst)) {
                                    tmp.copyTo(dst, overwrite = true)
                                    tmp.delete()
                                }
                                bitmap to formatImportedBackgroundDisplayName(src.name)
                            } catch (err: Throwable) {
                                tmp.delete()
                                throw err
                            }
                        }
                    }
                    imported.onSuccess { (bitmap, name) ->
                        desktopCustomBgLoaded = true
                        desktopCustomBgImage = bitmap
                        latestOnResult(Result.success(name))
                    }.onFailure { err ->
                        latestOnResult(Result.failure(err))
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberPlatformClearCustomBackground(): () -> Unit {
    val scope = rememberCoroutineScope()
    return remember(scope) {
        {
            desktopCustomBgLoaded = true
            desktopCustomBgImage = null
            scope.launch(Dispatchers.IO) {
                runCatching { desktopCustomBackgroundFile().delete() }
            }
        }
    }
}

private val desktopProviderBitmapCache = ConcurrentHashMap<String, ImageBitmap>()
private val desktopProviderVectorCache = ConcurrentHashMap<String, ImageVector>()

private fun openDesktopResource(path: String) =
    Thread.currentThread().contextClassLoader?.getResourceAsStream(path)
        ?: object {}.javaClass.classLoader?.getResourceAsStream(path)
        ?: ClassLoader.getSystemResourceAsStream(path)

private fun loadDesktopProviderBitmap(path: String): ImageBitmap? {
    desktopProviderBitmapCache[path]?.let { return it }
    val loaded = runCatching {
        openDesktopResource(path)?.use { stream ->
            SkiaImage.makeFromEncoded(stream.readBytes()).use { it.toComposeImageBitmap() }
        }
    }.onFailure { err ->
        System.err.println("[Trefoil] Failed to load bitmap resource '$path': ${err.message}")
    }.getOrNull() ?: return null
    desktopProviderBitmapCache.putIfAbsent(path, loaded)
    return loaded
}

@Suppress("DEPRECATION")
private fun loadDesktopProviderVector(path: String, density: Density): ImageVector? {
    val cacheKey = "$path@${density.density}"
    desktopProviderVectorCache[cacheKey]?.let { return it }
    val loaded = runCatching {
        openDesktopResource(path)?.use { stream ->
            loadXmlImageVector(InputSource(stream), density)
        }
    }.onFailure { err ->
        System.err.println("[Trefoil] Failed to load vector resource '$path': ${err.message}")
    }.getOrNull() ?: return null
    desktopProviderVectorCache.putIfAbsent(cacheKey, loaded)
    return loaded
}

@Composable
private fun rememberDesktopProviderPainter(resourcePath: String?): Painter? {
    if (resourcePath == null) return null
    if (resourcePath.endsWith(".png", ignoreCase = true)) {
        return remember(resourcePath) { loadDesktopProviderBitmap(resourcePath)?.let(::BitmapPainter) }
    }
    val density = LocalDensity.current
    val vector = remember(resourcePath, density) { loadDesktopProviderVector(resourcePath, density) }
    return vector?.let { rememberVectorPainter(it) }
}

@Composable
internal fun platformProviderColorPainter(driver: String): Painter? {
    val path = when (driver.trim()) {
        "antigravity" -> "drawable-nodpi/ic_provider_antigravity.png"
        "kiro" -> "drawable/ic_provider_kiro_color.xml"
        "muse" -> "drawable/ic_provider_muse_color.xml"
        else -> null
    }
    return rememberDesktopProviderPainter(path)
}

@Composable
internal fun platformProviderMonoPainter(driver: String): Painter? {
    val path = when (driver.trim()) {
        "codex" -> "drawable/ic_provider_codex.xml"
        "claudeAgent", "claude" -> "drawable/ic_provider_claude.xml"
        "cursor" -> "drawable/ic_provider_cursor.xml"
        "grok", "xai" -> "drawable/ic_provider_grok.xml"
        "opencode" -> "drawable/ic_provider_opencode.xml"
        "antigravity" -> "drawable-nodpi/ic_provider_antigravity.png"
        "fx" -> "drawable/ic_provider_fx.xml"
        "kiro" -> "drawable/ic_provider_kiro.xml"
        "muse" -> "drawable/ic_provider_muse.xml"
        "pi" -> "drawable/ic_provider_pi.xml"
        "acpRegistry" -> "drawable/ic_provider_acp_registry.xml"
        else -> null
    }
    return rememberDesktopProviderPainter(path)
}

private fun canOpenExternalUri(): Boolean {
    val os = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
    val hasOsFallback = "mac" in os || "darwin" in os || "win" !in os
    if (hasOsFallback) return true
    return runCatching {
        Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)
    }.getOrDefault(false)
}

private fun openExternalUriSync(parsed: URI): Boolean {
    val openedViaDesktop = runCatching {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(parsed)
            true
        } else false
    }.getOrDefault(false)
    if (openedViaDesktop) return true
    val os = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
    val command = when {
        "mac" in os || "darwin" in os -> listOf("open", parsed.toASCIIString())
        "win" !in os -> listOf("xdg-open", parsed.toASCIIString())
        else -> return false
    }
    return runCatching {
        ProcessBuilder(command)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        true
    }.getOrDefault(false)
}

internal fun platformOpenExternalUrl(url: String): Boolean {
    val parsed = runCatching { URI(url) }.getOrNull() ?: return false
    val scheme = parsed.scheme?.lowercase(Locale.ROOT)
    if (scheme != "http" && scheme != "https" && scheme != "file") return false
    if (!canOpenExternalUri()) return false
    desktopTempCleanupScope.launch {
        openExternalUriSync(parsed)
    }
    return true
}

internal fun platformOpenLocalHtml(title: String, html: String): Boolean {
    if (!canOpenExternalUri()) return false
    val safeName = title.replace(HTML_FILENAME_INVALID_CHARS, "_").take(32).ifBlank { "preview" }
    desktopTempCleanupScope.launch {
        runCatching {
            val temp = File.createTempFile("trefoil-$safeName-", ".html", desktopTempDir())
            temp.writeText(html, Charsets.UTF_8)
            openExternalUriSync(temp.toURI())
        }
    }
    return true
}

@Composable
internal fun rememberImeOpening(): (() -> Boolean)? = null
