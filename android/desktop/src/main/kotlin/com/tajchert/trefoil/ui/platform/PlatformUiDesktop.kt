package com.tajchert.trefoil.ui.platform

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerIcon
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
import com.tajchert.trefoil.ui.tr
import java.awt.Cursor
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.image.BufferedImage
import java.io.File
import java.io.FilenameFilter
import java.net.URI
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import org.xml.sax.InputSource

private val processStartNanos = System.nanoTime()

internal fun platformElapsedRealtime(): Long = (System.nanoTime() - processStartNanos) / 1_000_000L

@Composable
internal fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    // Desktop navigation uses Escape key handling in TrefoilApp and window chrome.
}

@Composable
internal fun rememberPlatformBackAction(): (() -> Unit)? = null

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

@Composable
internal fun platformIs24HourFormat(): Boolean = true

internal fun platformBestDateTimePattern(locale: Locale, skeleton: String): String {
    val zh = locale.language.equals("zh", ignoreCase = true)
    return when (skeleton) {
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

@Composable
internal fun <T> StateFlow<T>.collectAsPlatformState(): State<T> = collectAsState()

@Composable
internal fun PlatformForegroundEffect(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) {
    LaunchedEffect(*keys, block = block)
}

internal val PlatformHorizontalResizePointer: PointerIcon =
    PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR))

internal fun platformIsSoftKeyboardKeyEvent(nativeKeyEvent: Any?): Boolean = false

internal fun platformKeyRepeatCount(nativeKeyEvent: Any?): Int = 0

internal fun platformFullScreenDialogProperties(): DialogProperties =
    DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)

internal fun platformDecodeImageBitmap(bytes: ByteArray, maxEdgePx: Int): ImageBitmap? = runCatching {
    val skia = SkiaImage.makeFromEncoded(bytes)
    // Skia decodes directly to GPU-ready ImageBitmap; Compose scales cleanly during draw.
    skia.toComposeImageBitmap()
}.getOrNull()

@Composable
internal fun rememberPlatformLocalImageThumbnail(uriString: String, isImage: Boolean, maxEdgePx: Int = 96): ImageBitmap? {
    if (!isImage) return null
    var bitmap by remember(uriString) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uriString) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val file = if (uriString.startsWith("file://")) File(URI(uriString)) else File(uriString)
                if (!file.isFile || file.length() > 20L * 1024L * 1024L) return@runCatching null
                platformDecodeImageBitmap(file.readBytes(), maxEdgePx)
            }.getOrNull()
        }
    }
    return bitmap
}

@Composable
internal fun rememberPlatformMultiFilePicker(onPicked: (List<String>) -> Unit): () -> Unit {
    val currentOnPicked by rememberUpdatedState(onPicked)
    return remember {
        {
            SwingUtilities.invokeLater {
                val dialog = FileDialog(null as Frame?, "Select Files", FileDialog.LOAD).apply {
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
                val dialog = FileDialog(null as Frame?, "Select Image", FileDialog.LOAD).apply {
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
        val out = File.createTempFile("trefoil-clipboard-", ".png").apply { deleteOnExit() }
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
                val dialog = FileDialog(null as Frame?, "Select Key File", FileDialog.LOAD).apply {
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
    val cal = remember(initialMillis) { Calendar.getInstance().apply { timeInMillis = initialMillis } }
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
    val regular = File(fontsDir, "msyh.ttc").takeIf { it.isFile && it.canRead() }
        ?: File(fontsDir, "msyh.ttf").takeIf { it.isFile && it.canRead() }
        ?: return null
    val bold = File(fontsDir, "msyhbd.ttc").takeIf { it.isFile && it.canRead() }
        ?: File(fontsDir, "msyhbd.ttf").takeIf { it.isFile && it.canRead() }
        ?: regular
    return runCatching {
        FontFamily(
            Font(regular, FontWeight.Normal, FontStyle.Normal),
            Font(regular, FontWeight.Medium, FontStyle.Normal),
            Font(bold, FontWeight.SemiBold, FontStyle.Normal),
            Font(bold, FontWeight.Bold, FontStyle.Normal),
        )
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
            Font("font/inter.ttf", FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
            Font("font/inter.ttf", FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
            Font("font/inter.ttf", FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
            Font("font/inter.ttf", FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
        )
    }.getOrDefault(FontFamily.SansSerif)
}

private val desktopMonoFamily: FontFamily by lazy {
    runCatching {
        FontFamily(
            Font("font/jetbrains_mono.ttf", FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
            Font("font/jetbrains_mono.ttf", FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
            Font("font/jetbrains_mono.ttf", FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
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

internal fun platformSystemSansFontFamily(): FontFamily = desktopSystemSansFamily
internal fun platformInterFontFamily(): FontFamily = desktopInterFamily
internal fun platformMonoFontFamily(): FontFamily = desktopMonoFamily
internal fun platformComicFontFamily(): FontFamily = desktopComicFamily
internal fun platformComicBoldFontFamily(): FontFamily = desktopComicBoldFamily
internal fun platformHuninnFontFamily(): FontFamily = desktopHuninnFamily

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
            SkiaImage.makeFromEncoded(stream.readBytes()).toComposeImageBitmap()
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

internal fun platformOpenExternalUrl(url: String): Boolean = runCatching {
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(URI(url))
        true
    } else false
}.getOrDefault(false)

internal fun platformOpenLocalHtml(title: String, html: String): Boolean = runCatching {
    val safeName = title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(32).ifBlank { "preview" }
    val temp = File.createTempFile("trefoil-$safeName-", ".html")
    temp.deleteOnExit()
    temp.writeText(html)
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(temp.toURI())
        true
    } else false
}.getOrDefault(false)
