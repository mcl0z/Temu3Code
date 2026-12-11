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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.core.model.markdownImageHostPath
import com.tajchert.trefoil.downloads.DownloadKey
import com.tajchert.trefoil.downloads.DownloadStatus
import com.tajchert.trefoil.downloads.InlineImageFetch
import com.tajchert.trefoil.downloads.isInlineImage
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

private sealed interface ImageLoad {
    data object Loading : ImageLoad
    data object Failed : ImageLoad
    data class TooLarge(val bytes: Long, val allowForce: Boolean) : ImageLoad
    data class Ready(val bitmap: ImageBitmap) : ImageLoad
}

private val INLINE_IMAGE_MAX_HEIGHT = 360.dp

/**
 * Resolves a Markdown image destination (host absolute path or `file://` URI) to a [RemoteFileReference]
 * when it targets a safe absolute raster image file.
 */
internal fun resolveMarkdownImageReference(src: String): RemoteFileReference? {
    val path = markdownImageHostPath(src) ?: return null
    val reference = RemoteFileReference(path = path, fileName = path.substringAfterLast('/'))
    return reference.takeIf { it.isInlineImage() }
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
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offsetX
                    translationY = offsetY
                },
                contentScale = ContentScale.Fit)
            Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)) { TfIconButton(Icons.Default.Close, tr("Close image", "关闭图片"), onClose, tint = Color.White) }
        }
    }
}
