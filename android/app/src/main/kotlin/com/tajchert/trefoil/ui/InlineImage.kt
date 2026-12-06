package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.downloads.DownloadKey
import com.tajchert.trefoil.downloads.DownloadStatus
import com.tajchert.trefoil.downloads.InlineImageFetch
import com.tajchert.trefoil.downloads.isInlineImage
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.PlatformLruCache
import com.tajchert.trefoil.ui.platform.platformDecodeImageBitmap
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface ImageLoad {
    data object Loading : ImageLoad
    data object Failed : ImageLoad
    data class TooLarge(val bytes: Long, val allowForce: Boolean) : ImageLoad
    data class Ready(val bitmap: ImageBitmap) : ImageLoad
}

private val INLINE_IMAGE_MAX_HEIGHT = 360.dp
private val markdownImageFileNameRegex = Regex(".+\\.[\\p{L}\\p{N}_-]+")
private val forbiddenImageSegments = setOf("..", ".", "...", "…")
private const val REMOTE_IMAGE_MAX_BYTES = 10 * 1024 * 1024
private const val REMOTE_IMAGE_MAX_EDGE_PX = 1600
private const val REMOTE_IMAGE_CONNECT_TIMEOUT_MS = 8_000
private const val REMOTE_IMAGE_READ_TIMEOUT_MS = 10_000

private val remoteUrlImageCache = PlatformLruCache<String, ImageBitmap>(16 * 1024 * 1024) { _, value ->
    (value.width.toLong() * value.height.toLong() * 4L).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
}

/**
 * Resolves a Markdown image destination (host absolute path or `file://` URI) to a [RemoteFileReference]
 * when it targets a safe absolute raster image file.
 */
internal fun resolveMarkdownImageReference(src: String): RemoteFileReference? {
    val trimmed = src.trim().removeSurrounding("<", ">").trim()
    val rawPath = when {
        trimmed.startsWith("file://", ignoreCase = true) -> trimmed.substring("file://".length)
        else -> trimmed
    }.substringBefore('#').substringBefore('?')
    val decoded = try {
        URLDecoder.decode(rawPath.replace("+", "%2B"), Charsets.UTF_8.name())
    } catch (_: Exception) {
        return null
    }
    if (decoded.length !in 2..1024 || !decoded.startsWith('/') || decoded.startsWith("//") || decoded.endsWith('/')) return null
    if (decoded.any { it.isISOControl() || it in "`$*?<>|;{}\\\"" }) return null
    if (decoded.split('/').any { it in forbiddenImageSegments }) return null
    val name = decoded.substringAfterLast('/')
    if (!markdownImageFileNameRegex.matches(name)) return null
    val reference = RemoteFileReference(path = decoded, fileName = name)
    return reference.takeIf { it.isInlineImage() }
}

/**
 * Renders a Markdown `![alt](src)` image inline at its authored position:
 * - Host absolute paths use [InlineOrCard] (authenticated environment asset download + full screen viewer).
 * - Public http(s) URLs load asynchronously into an inline frame with a clean fallback when unavailable.
 */
@Composable
internal fun MarkdownInlineImage(alt: String, src: String, streaming: Boolean = false, modifier: Modifier = Modifier) {
    val reference = remember(src) { resolveMarkdownImageReference(src) }
    when {
        reference != null -> {
            if (streaming) InlineImageLoading(canDownload = true, modifier = modifier)
            else InlineOrCard(reference, modifier)
        }
        isSafeLink(src) -> {
            if (streaming) InlineImageLoading(canDownload = true, modifier = modifier)
            else RemoteUrlImage(url = src, alt = alt, modifier = modifier)
        }
        else -> Text(alt.ifBlank { src }, modifier, style = TrefoilType.meta, color = Tf.colors.muted)
    }
}

/** Shows image references inline when a loader is available; every other case is the plain download card. */
@Composable
internal fun InlineOrCard(reference: RemoteFileReference, modifier: Modifier = Modifier) {
    val ui = LocalFileDownloadUi.current
    val loader = ui.imageLoader
    val environment = ui.environmentId
    val thread = ui.threadId
    if (loader == null || environment == null || thread == null || !reference.isInlineImage()) {
        DownloadFileCard(reference, modifier); return
    }
    var load by remember(reference.identity, environment, thread) {
        mutableStateOf<ImageLoad>(loader.cached(reference, environment, thread)?.let { ImageLoad.Ready(it) } ?: ImageLoad.Loading)
    }
    var allowOversized by remember(reference.identity, environment, thread) { mutableStateOf(false) }
    var attempt by remember(reference.identity, environment, thread) { mutableIntStateOf(0) }
    // Fetches only while connected; leaving the thread disposes the effect, which cancels the transfer.
    LaunchedEffect(reference.identity, environment, thread, ui.canDownload, attempt, allowOversized) {
        if (load is ImageLoad.Ready || !ui.canDownload) return@LaunchedEffect
        val currentLoad = load
        if (currentLoad is ImageLoad.TooLarge && (!allowOversized || !currentLoad.allowForce)) return@LaunchedEffect
        load = ImageLoad.Loading
        load = when (val result = loader.loadResult(reference, environment, thread, allowOversized = allowOversized)) {
            is InlineImageFetch.Ready -> ImageLoad.Ready(result.bitmap)
            is InlineImageFetch.TooLarge -> ImageLoad.TooLarge(result.bytes, result.allowForce)
            InlineImageFetch.Failed -> ImageLoad.Failed
        }
    }
    when (val current = load) {
        ImageLoad.Failed -> DownloadFileCard(reference, modifier)
        is ImageLoad.TooLarge -> Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DownloadFileCard(reference, Modifier.fillMaxWidth())
            if (current.allowForce && ui.canDownload) {
                val c = Tf.colors
                val buttonShape = RoundedCornerShape(10.dp)
                Surface(
                    onClick = {
                        allowOversized = true
                        load = ImageLoad.Loading
                        attempt++
                    },
                    modifier = Modifier.focusRing(buttonShape).handPointer(),
                    shape = buttonShape,
                    color = c.s1,
                    contentColor = c.accent,
                    border = BorderStroke(1.dp, c.line),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(TfIcons.Eye, null, Modifier.size(15.dp), tint = c.accent)
                        Text(tr("Load preview anyway", "仍然加载预览"), style = TrefoilType.meta, color = c.accent, maxLines = 1)
                    }
                }
            }
        }
        ImageLoad.Loading -> InlineImageLoading(ui.canDownload, modifier)
        is ImageLoad.Ready -> LoadedImageContent(reference, current.bitmap, modifier)
    }
}

@Composable
private fun RemoteUrlImage(url: String, alt: String, modifier: Modifier = Modifier) {
    var load by remember(url) {
        mutableStateOf<ImageLoad>(remoteUrlImageCache.get(url)?.let { ImageLoad.Ready(it) } ?: ImageLoad.Loading)
    }
    LaunchedEffect(url) {
        if (load is ImageLoad.Ready) return@LaunchedEffect
        val bitmap = loadRemoteUrlBitmap(url)
        load = if (bitmap != null) ImageLoad.Ready(bitmap) else ImageLoad.Failed
    }
    when (val current = load) {
        ImageLoad.Loading -> InlineImageLoading(canDownload = true, modifier = modifier)
        ImageLoad.Failed, is ImageLoad.TooLarge -> RemoteImageFallback(url, alt, modifier)
        is ImageLoad.Ready -> RemoteLoadedImageContent(alt.ifBlank { url.substringAfterLast('/').ifBlank { tr("Image", "图片") } }, current.bitmap, modifier)
    }
}

private suspend fun loadRemoteUrlBitmap(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
    remoteUrlImageCache.get(url)?.let { return@withContext it }
    var connection: HttpURLConnection? = null
    try {
        connection = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = REMOTE_IMAGE_CONNECT_TIMEOUT_MS
            readTimeout = REMOTE_IMAGE_READ_TIMEOUT_MS
            setRequestProperty("Accept", "image/*")
        }
        if (connection.responseCode !in 200..299) return@withContext null
        val contentLength = connection.contentLengthLong
        if (contentLength > REMOTE_IMAGE_MAX_BYTES) return@withContext null
        val bytes = connection.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > REMOTE_IMAGE_MAX_BYTES) return@withContext null
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
        val bitmap = platformDecodeImageBitmap(bytes, REMOTE_IMAGE_MAX_EDGE_PX) ?: return@withContext null
        remoteUrlImageCache.put(url, bitmap)
        bitmap
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    } finally {
        connection?.disconnect()
    }
}

@Composable
private fun RemoteImageFallback(url: String, alt: String, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val uri = LocalUriHandler.current
    val label = listOf(tr("Image unavailable", "图片不可用"), alt.trim().takeIf { it.isNotEmpty() }).filterNotNull().joinToString(" · ")
    Surface(
        onClick = { runCatching { uri.openUri(url) } },
        modifier = modifier.focusRing(RoundedCornerShape(12.dp)).handPointer(),
        shape = RoundedCornerShape(12.dp),
        color = c.s1,
        contentColor = c.muted,
        border = BorderStroke(1.dp, c.line),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.BrokenImage, null, Modifier.size(16.dp), tint = c.muted)
            Text(label, style = TrefoilType.meta.copy(fontSize = 12.5.sp), color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RemoteLoadedImageContent(label: String, image: ImageBitmap, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    val ratio = (image.width.toFloat() / image.height).coerceIn(0.4f, 3f)
    val density = LocalDensity.current
    var fullScreen by rememberSaveable(label, image.width, image.height) { mutableStateOf(false) }
    BoxWithConstraints(modifier) {
        val maxW = maxWidth
        // Small icons (e.g. 32px favicons) render near their natural size instead of stretching blurry across the column.
        val naturalW = with(density) { image.width.toDp() }
        val targetW = if (naturalW < 120.dp) naturalW.coerceIn(32.dp, maxW) else minOf(maxW, INLINE_IMAGE_MAX_HEIGHT * ratio)
        val targetH = (targetW / ratio).coerceAtMost(INLINE_IMAGE_MAX_HEIGHT)
        Box(
            Modifier.width(targetW).height(targetH).clip(shape).background(Tf.colors.s1).border(1.dp, Tf.colors.line, shape)
                .clickable(onClickLabel = tr("Open image full screen", "全屏查看图片")) { fullScreen = true }.focusRing().handPointer(),
            contentAlignment = Alignment.Center,
        ) {
            Image(image, label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
    if (fullScreen) FullScreenImage(label, image) { fullScreen = false }
}

/** Stateless placeholder shown while an inline image is fetched. */
@Composable
internal fun InlineImageLoading(canDownload: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().heightIn(max = 200.dp).aspectRatio(1.6f).clip(RoundedCornerShape(14.dp)).background(Tf.colors.s1).border(1.dp, Tf.colors.line, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) { if (canDownload) CircularProgressIndicator(Modifier.size(22.dp), color = Tf.colors.muted, strokeWidth = 2.dp) }
}

/** Stateless loaded image with its download overlay; takes a decoded bitmap so it can be previewed. */
@Composable
internal fun LoadedImageContent(reference: RemoteFileReference, image: ImageBitmap, modifier: Modifier = Modifier) {
    val ui = LocalFileDownloadUi.current
    val shape = RoundedCornerShape(14.dp)
    val ratio = (image.width.toFloat() / image.height).coerceIn(0.5f, 3f)
    var fullScreen by rememberSaveable(reference.identity) { mutableStateOf(false) }
    val key = ui.environmentId?.let { e -> ui.threadId?.let { DownloadKey(e, it, reference.identity) } }
    val state = ui.downloads[key]
    val saved = state?.status == DownloadStatus.Complete
    val saving = state?.status == DownloadStatus.Downloading
    Box(
        modifier
            .widthIn(min = 120.dp, max = INLINE_IMAGE_MAX_HEIGHT * ratio)
            .heightIn(max = INLINE_IMAGE_MAX_HEIGHT)
            .aspectRatio(ratio)
            .clip(shape)
            .background(Tf.colors.s1)
            .border(1.dp, Tf.colors.line, shape)
            .clickable(onClickLabel = tr("Open image full screen", "全屏查看图片")) { fullScreen = true }
            .focusRing()
            .handPointer(),
    ) {
        Image(image, reference.fileName, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)), contentAlignment = Alignment.Center) {
            when {
                saving -> CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                saved -> Icon(Icons.Default.Check, tr("Saved ${reference.fileName} to Downloads", "已将 ${reference.fileName} 保存到下载文件夹"), Modifier.size(18.dp), tint = Color.White)
                else -> TfIconButton(
                    Icons.Default.Download, tr("Download ${reference.fileName}", "下载 ${reference.fileName}"),
                    onClick = { ui.environmentId?.let { e -> ui.threadId?.let { t -> ui.onDownload(e, t, reference) } } },
                    enabled = ui.canDownload && key != null, iconSize = 18.dp, tint = Color.White,
                )
            }
        }
    }
    if (fullScreen) FullScreenImage(reference.fileName, image) { fullScreen = false }
}

@Composable
private fun FullScreenImage(name: String, image: ImageBitmap, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offsetX by remember { mutableFloatStateOf(0f) }
        var offsetY by remember { mutableFloatStateOf(0f) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Image(image, name, Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        if (scale == 1f) { offsetX = 0f; offsetY = 0f } else { offsetX += pan.x; offsetY += pan.y }
                    }
                }
                .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offsetX, translationY = offsetY),
                contentScale = ContentScale.Fit)
            Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)) { TfIconButton(Icons.Default.Close, tr("Close image", "关闭图片"), onClose, tint = Color.White) }
        }
    }
}
