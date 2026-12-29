package com.tajchert.trefoil.ui.platform

import android.animation.ValueAnimator
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Build
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.LruCache
import android.content.res.Configuration
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.tajchert.trefoil.R
import com.tajchert.trefoil.ui.CUSTOM_BG_IMAGE_MAX_BYTES
import com.tajchert.trefoil.ui.CUSTOM_BG_IMAGE_MAX_EDGE_PX
import com.tajchert.trefoil.ui.CUSTOM_FONT_MAX_BYTES
import com.tajchert.trefoil.ui.ImageAnnotationStroke
import com.tajchert.trefoil.ui.ImageAnnotationTool
import com.tajchert.trefoil.ui.VARIABLE_FONT_WEIGHT_STOPS
import com.tajchert.trefoil.ui.computeArrowHeadPoints
import com.tajchert.trefoil.ui.formatImportedBackgroundDisplayName
import com.tajchert.trefoil.ui.formatImportedFontDisplayName
import com.tajchert.trefoil.ui.hasSfntFvarTable
import com.tajchert.trefoil.ui.isSupportedFontMagic
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.shareText
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun platformElapsedRealtime(): Long = SystemClock.elapsedRealtime()

/** Read inset progress during layout only. Older Android versions have no reliable target inset. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun rememberImeOpening(): (() -> Boolean)? {
    if (Build.VERSION.SDK_INT < 30) return null
    val ime = WindowInsets.ime
    val target = WindowInsets.imeAnimationTarget
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(ime, target, density) {
        {
            val bottom = ime.getBottom(density)
            bottom > 0 && bottom < target.getBottom(density)
        }
    }
}

@Composable
internal fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}

@Composable
internal fun PlatformPredictiveBackHandler(
    enabled: Boolean = true,
    onProgress: (progress: Float) -> Unit,
    onCancel: () -> Unit,
    onCommit: () -> Unit,
) {
    val currentOnProgress by rememberUpdatedState(onProgress)
    val currentOnCancel by rememberUpdatedState(onCancel)
    val currentOnCommit by rememberUpdatedState(onCommit)
    PredictiveBackHandler(enabled = enabled) { progressFlow ->
        try {
            progressFlow.collect { event ->
                currentOnProgress(event.progress.coerceIn(0f, 1f))
            }
            currentOnCommit()
        } catch (_: CancellationException) {
            currentOnCancel()
        }
    }
}

@Composable
internal fun rememberPlatformBackAction(): (() -> Unit)? {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    return remember(dispatcher) { dispatcher?.let { d -> { d.onBackPressed() } } }
}

@Composable
internal fun platformIsChineseLocale(): Boolean {
    val locales = LocalConfiguration.current.locales
    val locale = if (locales.isEmpty) Locale.getDefault() else locales[0]
    return locale.language.equals("zh", ignoreCase = true)
}

@Composable
internal fun platformScreenWidthDp(): Int = LocalConfiguration.current.screenWidthDp

@Composable
internal fun platformScreenHeightDp(): Int = LocalConfiguration.current.screenHeightDp

@Composable
internal fun platformHasHardwareKeyboard(): Boolean =
    LocalConfiguration.current.keyboard == Configuration.KEYBOARD_QWERTY

@Composable
internal fun platformReducedMotion(): Boolean = !ValueAnimator.areAnimatorsEnabled()

internal fun CompositionLocalConsumerModifierNode.platformIsReducedMotion(): Boolean =
    !ValueAnimator.areAnimatorsEnabled()

@Composable
internal fun platformIs24HourFormat(): Boolean {
    val context = LocalContext.current
    return remember(context) { DateFormat.is24HourFormat(context) }
}

internal fun platformBestDateTimePattern(locale: Locale, skeleton: String): String =
    DateFormat.getBestDateTimePattern(locale, skeleton)

@Composable
internal fun rememberPlatformShareText(): (String) -> Boolean {
    val context = LocalContext.current
    return remember(context) { { text -> shareText(context, text) } }
}

private val ANDROID_MARKDOWN_INVALID_CHARS = Regex("[<>:\"/\\\\|?*\\p{Cntrl}]")
private val ANDROID_MARKDOWN_WHITESPACE = Regex("\\s+")

private fun sanitizeAndroidMarkdownFileName(suggestedTitle: String?): String {
    val cleaned = suggestedTitle.orEmpty()
        .replace(ANDROID_MARKDOWN_INVALID_CHARS, "_")
        .replace(ANDROID_MARKDOWN_WHITESPACE, " ")
        .trim()
        .trim('.')
        .take(60)
        .ifBlank { "response" }
    return if (cleaned.endsWith(".md", ignoreCase = true)) cleaned else "$cleaned.md"
}

@Composable
internal fun rememberPlatformSaveMarkdown(): ((text: String, suggestedTitle: String?) -> Boolean)? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pendingMarkdownRef = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val content = pendingMarkdownRef.getAndSet(null)
        if (uri == null || content == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = context.contentResolver.openOutputStream(uri)
                        ?: error("Could not open output stream")
                    stream.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                    true
                }.getOrDefault(false)
            }
            android.widget.Toast.makeText(
                context,
                if (saved) l10n("Markdown saved", "已保存 Markdown") else l10n("Could not save Markdown", "保存 Markdown 失败"),
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }
    return remember(context, launcher) {
        { text, suggestedTitle ->
            if (text.isBlank()) {
                false
            } else {
                pendingMarkdownRef.set(text)
                try {
                    launcher.launch(sanitizeAndroidMarkdownFileName(suggestedTitle))
                    true
                } catch (_: Exception) {
                    pendingMarkdownRef.set(null)
                    android.widget.Toast.makeText(
                        context,
                        l10n("Could not open file picker", "无法打开文件保存选择器"),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                    false
                }
            }
        }
    }
}

@Composable
internal fun rememberPlatformShareTextWithTitle(): (text: String, suggestedTitle: String?) -> Boolean {
    val context = LocalContext.current
    return remember(context) { { text, suggestedTitle -> shareText(context, text, subject = suggestedTitle) } }
}

@Composable
internal fun <T> StateFlow<T>.collectAsPlatformState(): State<T> = collectAsStateWithLifecycle()

@Composable
internal fun PlatformForegroundEffect(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, *keys) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED, block)
    }
}

internal val PlatformHorizontalResizePointer: PointerIcon =
    PointerIcon(android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW)

internal fun platformIsSoftKeyboardKeyEvent(nativeKeyEvent: Any?): Boolean {
    val event = nativeKeyEvent as? KeyEvent ?: return false
    return event.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD || (event.flags and KeyEvent.FLAG_SOFT_KEYBOARD) != 0
}

internal fun platformKeyRepeatCount(nativeKeyEvent: Any?): Int =
    (nativeKeyEvent as? KeyEvent)?.repeatCount ?: 0

internal fun platformFullScreenDialogProperties(): DialogProperties =
    DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)

internal fun platformDecodeImageBitmap(bytes: ByteArray, maxEdgePx: Int): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdgePx) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val edge = maxOf(decoded.width, decoded.height)
    val scaled = if (edge <= maxEdgePx) decoded else {
        val scale = maxEdgePx.toFloat() / edge
        Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
            .also { if (it !== decoded) decoded.recycle() }
    }
    return scaled.asImageBitmap()
}

@Volatile
private var cachedAndroidAppContext: Context? = null

private fun openAndroidImageStream(context: Context?, uriString: String): java.io.InputStream? =
    if (uriString.startsWith("/")) {
        File(uriString).takeIf { it.isFile }?.let(::FileInputStream)
    } else if (uriString.startsWith("file://")) {
        runCatching { File(java.net.URI(uriString)) }.getOrNull()?.takeIf { it.isFile }?.let(::FileInputStream)
    } else {
        context?.contentResolver?.openInputStream(Uri.parse(uriString))
    }

private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = android.graphics.Matrix()
    when (orientation) {
        android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.setRotate(180f)
            matrix.postScale(-1f, 1f)
        }
        android.media.ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        android.media.ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    val rotated = runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrNull() ?: return bitmap
    if (rotated !== bitmap) bitmap.recycle()
    return rotated
}

private fun decodeScaledAndroidBitmap(context: Context?, uriString: String, maxEdgePx: Int): Bitmap? {
    val orientation = runCatching {
        openAndroidImageStream(context, uriString)?.use { stream ->
            android.media.ExifInterface(stream).getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL,
            )
        }
    }.getOrNull() ?: android.media.ExifInterface.ORIENTATION_NORMAL
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openAndroidImageStream(context, uriString)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdgePx) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = openAndroidImageStream(context, uriString)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
    val oriented = applyExifOrientation(decoded, orientation)
    val edge = maxOf(oriented.width, oriented.height)
    if (edge <= maxEdgePx) return oriented
    val scale = maxEdgePx.toFloat() / edge.toFloat()
    val targetW = (oriented.width * scale).toInt().coerceAtLeast(1)
    val targetH = (oriented.height * scale).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(oriented, targetW, targetH, true).also {
        if (it !== oriented) oriented.recycle()
    }
}

private const val THUMBNAIL_CACHE_MAX_BYTES = 8 * 1024 * 1024
private val androidThumbnailCache = object : LruCache<String, ImageBitmap>(THUMBNAIL_CACHE_MAX_BYTES) {
    override fun sizeOf(key: String, value: ImageBitmap): Int =
        (value.width.toLong() * value.height.toLong() * 4L).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
}

private fun thumbnailCacheKey(uriString: String, maxEdgePx: Int): String {
    val lastModified = when {
        uriString.startsWith("/") -> runCatching { File(uriString).takeIf { it.isFile }?.lastModified() }.getOrNull()
        uriString.startsWith("file://") -> runCatching { File(java.net.URI(uriString)).takeIf { it.isFile }?.lastModified() }.getOrNull()
        else -> null
    } ?: 0L
    return "$uriString|$maxEdgePx|$lastModified"
}

@Composable
internal fun rememberPlatformLocalImageThumbnail(uriString: String, isImage: Boolean, maxEdgePx: Int = 96): ImageBitmap? {
    if (!isImage) return null
    val context = LocalContext.current
    cachedAndroidAppContext = context.applicationContext
    val cacheKey = remember(uriString, maxEdgePx) { thumbnailCacheKey(uriString, maxEdgePx) }
    val cached = remember(cacheKey) { androidThumbnailCache.get(cacheKey) }
    var bitmap by remember(cacheKey) { mutableStateOf(cached) }
    LaunchedEffect(cacheKey) {
        if (cached != null) {
            bitmap = cached
            return@LaunchedEffect
        }
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                decodeScaledAndroidBitmap(context, uriString, maxEdgePx)?.asImageBitmap()
            }.getOrNull()
        }
        if (decoded != null) {
            androidThumbnailCache.put(cacheKey, decoded)
            bitmap = decoded
        }
    }
    return bitmap
}

@Composable
internal fun rememberPlatformLocalImageBitmap(uriString: String, maxEdgePx: Int): ImageBitmap? {
    val context = LocalContext.current
    cachedAndroidAppContext = context.applicationContext
    var bitmap by remember(uriString, maxEdgePx) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uriString, maxEdgePx) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                decodeScaledAndroidBitmap(context, uriString, maxEdgePx)?.asImageBitmap()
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
        val context = cachedAndroidAppContext
        val decoded = decodeScaledAndroidBitmap(context, sourceUri, maxEdgePx = 2048)
            ?: error("Could not decode source image")
        val mutable = if (decoded.isMutable && decoded.config == Bitmap.Config.ARGB_8888) {
            decoded
        } else {
            val copy = decoded.copy(Bitmap.Config.ARGB_8888, true)
                ?: error("Could not allocate editable bitmap")
            decoded.recycle()
            copy
        }
        try {
            val width = mutable.width.toFloat()
            val height = mutable.height.toFloat()
            val minEdge = minOf(width, height)
            val canvas = AndroidCanvas(mutable)
            val strokePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.STROKE
                strokeCap = AndroidPaint.Cap.ROUND
                strokeJoin = AndroidPaint.Join.ROUND
            }
            val fillPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.FILL
            }
            strokes.forEach { stroke ->
                if (stroke.points.isEmpty()) return@forEach
                val argb = stroke.colorArgb.toInt()
                val strokeWidth = (stroke.widthFraction * minEdge).coerceAtLeast(2f)
                strokePaint.color = argb
                strokePaint.strokeWidth = strokeWidth
                fillPaint.color = argb
                when (stroke.tool) {
                    ImageAnnotationTool.Brush -> {
                        if (stroke.points.size == 1) {
                            val p = stroke.points.first()
                            canvas.drawCircle(p.x * width, p.y * height, strokeWidth / 2f, fillPaint)
                        } else {
                            val path = AndroidPath()
                            val first = stroke.points.first()
                            path.moveTo(first.x * width, first.y * height)
                            for (i in 1 until stroke.points.size) {
                                val p = stroke.points[i]
                                path.lineTo(p.x * width, p.y * height)
                            }
                            canvas.drawPath(path, strokePaint)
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
                        canvas.drawLine(sx, sy, head.shaftEndX, head.shaftEndY, strokePaint)
                        val tri = AndroidPath().apply {
                            moveTo(ex, ey)
                            lineTo(head.leftX, head.leftY)
                            lineTo(head.rightX, head.rightY)
                            close()
                        }
                        canvas.drawPath(tri, fillPaint)
                    }
                    ImageAnnotationTool.Rect -> {
                        if (stroke.points.size < 2) return@forEach
                        val a = stroke.points.first()
                        val b = stroke.points.last()
                        val left = minOf(a.x, b.x) * width
                        val top = minOf(a.y, b.y) * height
                        val right = maxOf(a.x, b.x) * width
                        val bottom = maxOf(a.y, b.y) * height
                        if (right - left >= 1f || bottom - top >= 1f) {
                            canvas.drawRect(left, top, right, bottom, strokePaint)
                        }
                    }
                }
            }
            val baseCacheDir = context?.cacheDir ?: File(System.getProperty("java.io.tmpdir").orEmpty())
            val outDir = File(baseCacheDir, "annotated_attachments").apply { mkdirs() }
            val outFile = File(outDir, "${UUID.randomUUID()}.png")
            FileOutputStream(outFile).use { fos ->
                if (!mutable.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                    error("Failed to encode PNG")
                }
            }
            outFile.absolutePath
        } finally {
            mutable.recycle()
        }
    }
}

@Composable
internal fun rememberPlatformMultiFilePicker(onPicked: (List<String>) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) onPicked(uris.map { it.toString() })
    }
    return remember(launcher) { { launcher.launch(arrayOf("*/*")) } }
}

@Composable
internal fun rememberPlatformSingleImagePicker(onPicked: (String) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPicked(uri.toString())
    }
    return remember(launcher) { { launcher.launch(arrayOf("image/*")) } }
}

@Composable
internal fun rememberPlatformCameraCapture(onCaptured: (String) -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val currentOnCaptured by rememberUpdatedState(onCaptured)
    var pendingUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uriString = pendingUriString
        val file = pendingFilePath?.let(::File)
        pendingUriString = null
        pendingFilePath = null
        val hasContent = success && uriString != null && when {
            file != null -> file.isFile && file.length() > 0L
            else -> runCatching {
                context.contentResolver.openAssetFileDescriptor(Uri.parse(uriString), "r")?.use { it.length != 0L } ?: true
            }.getOrDefault(false)
        }
        if (hasContent && uriString != null) {
            currentOnCaptured(uriString)
        } else {
            runCatching { file?.delete() }
        }
    }
    return remember(context, launcher) {
        {
            var createdFile: File? = null
            try {
                val captureDir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
                val shortUuid = UUID.randomUUID().toString().substring(0, 8)
                val photoFile = File(captureDir, "photo-${System.currentTimeMillis()}-$shortUuid.jpg")
                createdFile = photoFile
                val authority = "${context.packageName}.fileprovider"
                val contentUri = FileProvider.getUriForFile(context, authority, photoFile)
                pendingUriString = contentUri.toString()
                pendingFilePath = photoFile.absolutePath
                launcher.launch(contentUri)
            } catch (_: ActivityNotFoundException) {
                pendingUriString = null
                pendingFilePath = null
                runCatching { createdFile?.delete() }
                android.widget.Toast.makeText(
                    context,
                    com.tajchert.trefoil.ui.l10n("No camera app available.", "未找到可用的相机应用。"),
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            } catch (_: Exception) {
                pendingUriString = null
                pendingFilePath = null
                runCatching { createdFile?.delete() }
                android.widget.Toast.makeText(
                    context,
                    com.tajchert.trefoil.ui.l10n("Could not start camera.", "无法启动相机拍照。"),
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
}

/** Reads file paths or an image from the system clipboard on Desktop; Android leaves paste to the IME. */
internal fun platformReadClipboardAttachmentPaths(): List<String> = emptyList()

@Composable
internal fun rememberPlatformSingleTextFilePicker(
    onReading: (Boolean) -> Unit = {},
    onPicked: (String) -> Unit,
    onError: (String) -> Unit = {},
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        onReading(false)
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: error("Could not read file")
        }.onSuccess(onPicked).onFailure { onError(it.message ?: "Could not read file") }
    }
    return remember(launcher) {
        {
            onReading(true)
            launcher.launch(arrayOf("*/*"))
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
    val context = LocalContext.current
    val is24Hour = platformIs24HourFormat()
    DisposableEffect(initialMillis, minMillis) {
        val cal = Calendar.getInstance().apply { timeInMillis = initialMillis }
        var timeDialog: TimePickerDialog? = null
        var dismissed = false
        val dateDialog = DatePickerDialog(
            context,
            { _, year, month, day ->
                cal.set(Calendar.YEAR, year)
                cal.set(Calendar.MONTH, month)
                cal.set(Calendar.DAY_OF_MONTH, day)
                timeDialog = TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        cal.set(Calendar.HOUR_OF_DAY, hour)
                        cal.set(Calendar.MINUTE, minute)
                        cal.set(Calendar.SECOND, 0)
                        cal.set(Calendar.MILLISECOND, 0)
                        dismissed = true
                        onConfirm(cal.timeInMillis)
                    },
                    cal.get(Calendar.HOUR_OF_DAY),
                    cal.get(Calendar.MINUTE),
                    is24Hour,
                ).apply {
                    setOnCancelListener { if (!dismissed) { dismissed = true; onDismiss() } }
                    setOnDismissListener { if (!dismissed) { dismissed = true; onDismiss() } }
                    show()
                }
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH),
        ).apply {
            datePicker.minDate = minMillis
            setOnCancelListener { if (!dismissed) { dismissed = true; onDismiss() } }
            setOnDismissListener { if (timeDialog == null && !dismissed) { dismissed = true; onDismiss() } }
            show()
        }
        onDispose {
            dismissed = true
            timeDialog?.dismiss()
            dateDialog.dismiss()
        }
    }
}

internal fun platformSystemSansFontFamily(): FontFamily = FontFamily.SansSerif

internal fun platformInterFontFamily(): FontFamily = FontFamily(
    VARIABLE_FONT_WEIGHT_STOPS.map { weight ->
        Font(R.font.inter, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    },
)

internal fun platformMonoFontFamily(): FontFamily = FontFamily(
    VARIABLE_FONT_WEIGHT_STOPS.map { weight ->
        Font(R.font.jetbrains_mono, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    },
)

internal fun platformComicFontFamily(): FontFamily = FontFamily(
    Font(R.font.comic_neue, FontWeight.Normal),
    Font(R.font.comic_neue, FontWeight.Medium),
    Font(R.font.comic_neue_bold, FontWeight.SemiBold),
    Font(R.font.comic_neue_bold, FontWeight.Bold),
)

internal fun platformComicBoldFontFamily(): FontFamily = FontFamily(
    Font(R.font.comic_neue_bold, FontWeight.Normal),
    Font(R.font.comic_neue_bold, FontWeight.Medium),
    Font(R.font.comic_neue_bold, FontWeight.SemiBold),
    Font(R.font.comic_neue_bold, FontWeight.Bold),
)

internal fun platformHuninnFontFamily(): FontFamily = FontFamily(
    Font(R.font.jf_openhuninn, FontWeight.Normal),
)

internal fun platformNeoXiHeiFontFamily(): FontFamily = FontFamily(
    Font(R.font.lxgw_neo_xihei, FontWeight.Normal),
)

private var androidCustomUiFontFamily by mutableStateOf<FontFamily?>(null)
@Volatile private var androidCustomUiFontLoaded = false

private fun androidCustomFontFile(context: Context): File =
    File(File(context.applicationContext.filesDir, "custom_fonts"), "ui_custom_font.ttf")

private fun loadAndroidCustomFontFamily(file: File): FontFamily? {
    if (!file.isFile || file.length() <= 4L || file.length() > CUSTOM_FONT_MAX_BYTES) return null
    val baseTypeface = runCatching { Typeface.createFromFile(file) }.getOrNull() ?: return null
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
    return FontFamily(baseTypeface)
}

@Composable
internal fun rememberPlatformEnsureCustomFontLoaded() {
    val context = LocalContext.current
    LaunchedEffect(context) {
        if (androidCustomUiFontLoaded) return@LaunchedEffect
        androidCustomUiFontLoaded = true
        val loaded = withContext(Dispatchers.IO) {
            loadAndroidCustomFontFamily(androidCustomFontFile(context))
        }
        if (loaded != null && androidCustomUiFontFamily == null) {
            androidCustomUiFontFamily = loaded
        }
    }
}

internal fun platformCustomUiFontFamily(): FontFamily? = androidCustomUiFontFamily

@Composable
internal fun rememberPlatformCustomFontPicker(onResult: (Result<String>) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnResult by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    val rawName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    } ?: uri.lastPathSegment
                    val dir = File(context.applicationContext.filesDir, "custom_fonts").apply { mkdirs() }
                    val tmp = File(dir, "ui_custom_font.tmp")
                    try {
                        var total = 0L
                        val header = ByteArray(4)
                        var headerRead = 0
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(tmp).use { output ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    if (headerRead < 4) {
                                        val take = minOf(4 - headerRead, n)
                                        System.arraycopy(buf, 0, header, headerRead, take)
                                        headerRead += take
                                    }
                                    total += n
                                    if (total > CUSTOM_FONT_MAX_BYTES) {
                                        throw IllegalArgumentException(l10n("Font file exceeds 48 MB limit.", "字体文件超过 48 MB 上限。"))
                                    }
                                    output.write(buf, 0, n)
                                }
                            }
                        } ?: throw IllegalStateException(l10n("Unable to read selected file.", "无法读取所选字体文件。"))
                        if (headerRead < 4 || !isSupportedFontMagic(header)) {
                            throw IllegalArgumentException(l10n("Unsupported font file. Please choose a .ttf, .otf, or .ttc font.", "不支持的字体格式，请选择 .ttf、.otf 或 .ttc 字体文件。"))
                        }
                        val typeface = runCatching { Typeface.createFromFile(tmp) }.getOrNull()
                            ?: throw IllegalArgumentException(l10n("Android could not parse this font file.", "系统无法解析该字体文件。"))
                        val dst = androidCustomFontFile(context)
                        if (dst.exists()) dst.delete()
                        if (!tmp.renameTo(dst)) {
                            tmp.copyTo(dst, overwrite = true)
                            tmp.delete()
                        }
                        val family = loadAndroidCustomFontFamily(dst) ?: FontFamily(typeface)
                        family to formatImportedFontDisplayName(rawName)
                    } catch (err: Throwable) {
                        tmp.delete()
                        throw err
                    }
                }
            }
            imported.onSuccess { (family, name) ->
                androidCustomUiFontLoaded = true
                androidCustomUiFontFamily = family
                latestOnResult(Result.success(name))
            }.onFailure { err ->
                latestOnResult(Result.failure(err))
            }
        }
    }
    return {
        launcher.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream", "*/*"))
    }
}

@Composable
internal fun rememberPlatformClearCustomFont(): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return {
        androidCustomUiFontLoaded = true
        androidCustomUiFontFamily = null
        scope.launch(Dispatchers.IO) {
            runCatching { androidCustomFontFile(context).delete() }
        }
    }
}

private var androidCustomBgImage by mutableStateOf<ImageBitmap?>(null)
@Volatile private var androidCustomBgRawBitmap: Bitmap? = null
@Volatile private var androidCustomBgLoaded = false
@Volatile private var androidCustomBgBlurActive = false

private fun androidCustomBackgroundFile(context: Context): File =
    File(File(context.applicationContext.filesDir, "custom_backgrounds"), "app_background.jpg")

private fun androidCustomBgMaxEdgePx(context: Context): Int {
    val dm = context.resources.displayMetrics
    return maxOf(dm.widthPixels, dm.heightPixels).coerceIn(720, CUSTOM_BG_IMAGE_MAX_EDGE_PX)
}

private fun loadAndroidCustomBackgroundBitmap(context: Context, file: File): Bitmap? {
    if (!file.isFile || file.length() <= 16L || file.length() > CUSTOM_BG_IMAGE_MAX_BYTES) return null
    val maxEdgePx = androidCustomBgMaxEdgePx(context)
    return runCatching { decodeScaledAndroidBitmap(null, file.absolutePath, maxEdgePx) }.getOrNull()
}

private fun boxBlurBitmapFast(source: Bitmap, blurDp: Float): Bitmap {
    val maxThumbEdge = 420
    val srcEdge = maxOf(source.width, source.height).coerceAtLeast(1)
    val scale = (maxThumbEdge.toFloat() / srcEdge.toFloat()).coerceAtMost(1f)
    val w = (source.width * scale).toInt().coerceAtLeast(2)
    val h = (source.height * scale).toInt().coerceAtLeast(2)
    val scaled = Bitmap.createScaledBitmap(source, w, h, true)
    val argb = if (scaled.config == Bitmap.Config.ARGB_8888) scaled else {
        scaled.copy(Bitmap.Config.ARGB_8888, true).also {
            if (scaled !== source) scaled.recycle()
        }
    }
    val pixels = IntArray(w * h)
    val temp = IntArray(w * h)
    argb.getPixels(pixels, 0, w, 0, 0, w, h)
    val radius = (blurDp * 0.72f).toInt().coerceIn(1, 22)
    val div = radius * 2 + 1
    repeat(3) {
        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (dx in -radius..radius) {
                val c = pixels[row + dx.coerceIn(0, w - 1)]
                rSum += (c shr 16) and 0xFF
                gSum += (c shr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (x in 0 until w) {
                temp[row + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val outC = pixels[row + (x - radius).coerceIn(0, w - 1)]
                val inC = pixels[row + (x + radius + 1).coerceIn(0, w - 1)]
                rSum += ((inC shr 16) and 0xFF) - ((outC shr 16) and 0xFF)
                gSum += ((inC shr 8) and 0xFF) - ((outC shr 8) and 0xFF)
                bSum += (inC and 0xFF) - (outC and 0xFF)
            }
        }
        // Vertical pass
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (dy in -radius..radius) {
                val c = temp[dy.coerceIn(0, h - 1) * w + x]
                rSum += (c shr 16) and 0xFF
                gSum += (c shr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (y in 0 until h) {
                pixels[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val outC = temp[(y - radius).coerceIn(0, h - 1) * w + x]
                val inC = temp[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                rSum += ((inC shr 16) and 0xFF) - ((outC shr 16) and 0xFF)
                gSum += ((inC shr 8) and 0xFF) - ((outC shr 8) and 0xFF)
                bSum += (inC and 0xFF) - (outC and 0xFF)
            }
        }
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(pixels, 0, w, 0, 0, w, h)
    if (argb !== source) argb.recycle()
    return out
}

@Composable
internal fun rememberPlatformEnsureCustomBackgroundLoaded() {
    val context = LocalContext.current
    LaunchedEffect(context) {
        if (androidCustomBgLoaded) return@LaunchedEffect
        androidCustomBgLoaded = true
        val gen = currentBlurredBgCacheGeneration()
        val loaded = withContext(Dispatchers.IO) {
            loadAndroidCustomBackgroundBitmap(context, androidCustomBackgroundFile(context))
        }
        if (loaded != null && gen == currentBlurredBgCacheGeneration() && (androidCustomBgImage == null || androidCustomBgRawBitmap == null)) {
            androidCustomBgRawBitmap = loaded
            androidCustomBgImage = loaded.asImageBitmap()
        }
    }
}

internal fun platformCustomBackgroundImage(): ImageBitmap? = androidCustomBgImage

// Android always pre-blurs wallpapers off-thread into a cached bitmap to avoid full-screen live RenderEffect cost.
internal fun platformSupportsNativeBlur(): Boolean = false

private const val BLURRED_BG_CACHE_MAX_ENTRIES = 2
private const val BLURRED_BG_DEBOUNCE_MS = 45L
private val androidBlurredBgCacheLock = Any()
private var androidBlurredBgCacheGeneration = 0L
private val androidBlurredBgCache = object : LinkedHashMap<Pair<Long, Int>, ImageBitmap>(4, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Long, Int>, ImageBitmap>?): Boolean =
        size > BLURRED_BG_CACHE_MAX_ENTRIES
}

private fun getCachedBlurredBg(key: Pair<Long, Int>): ImageBitmap? = synchronized(androidBlurredBgCacheLock) {
    androidBlurredBgCache[key]
}

private fun currentBlurredBgCacheGeneration(): Long = synchronized(androidBlurredBgCacheLock) {
    androidBlurredBgCacheGeneration
}

private fun putCachedBlurredBg(key: Pair<Long, Int>, bitmap: ImageBitmap, expectedGeneration: Long) = synchronized(androidBlurredBgCacheLock) {
    if (androidBlurredBgCacheGeneration == expectedGeneration) {
        androidBlurredBgCache[key] = bitmap
    }
}

private fun clearBlurredBgCache() = synchronized(androidBlurredBgCacheLock) {
    androidBlurredBgCacheGeneration++
    androidBlurredBgCache.clear()
}

internal fun clearPlatformImageCaches() {
    androidThumbnailCache.evictAll()
    // When blur rendering is active with a small cached blurred fallback, keep only that MRU
    // blurred bitmap on screen and drop references to the large raw wallpaper so GC can reclaim
    // it safely without crashing an in-flight draw or turning an unblurred wallpaper black.
    val retainedBlurred = synchronized(androidBlurredBgCacheLock) {
        androidBlurredBgCacheGeneration++
        if (androidCustomBgBlurActive) {
            val mru = androidBlurredBgCache.entries.lastOrNull()?.let { it.key to it.value }
            androidBlurredBgCache.clear()
            if (mru != null) {
                androidBlurredBgCache[mru.first] = mru.second
                mru.second
            } else {
                null
            }
        } else {
            androidBlurredBgCache.clear()
            null
        }
    }
    if (retainedBlurred != null) {
        androidCustomBgRawBitmap = null
        androidCustomBgLoaded = false
        androidCustomBgImage = retainedBlurred
    }
}

@Composable
internal fun rememberPlatformBlurredBackgroundImage(
    base: ImageBitmap?,
    blurDp: Float,
    revision: Long,
): ImageBitmap? {
    val context = LocalContext.current
    if (base == null) return null
    if (blurDp <= 0.5f) {
        androidCustomBgBlurActive = false
        LaunchedEffect(context, revision) {
            if (androidCustomBgRawBitmap == null && !androidCustomBgLoaded) {
                androidCustomBgLoaded = true
                val gen = currentBlurredBgCacheGeneration()
                val reloaded = withContext(Dispatchers.IO) {
                    loadAndroidCustomBackgroundBitmap(context, androidCustomBackgroundFile(context))
                }
                if (reloaded != null && gen == currentBlurredBgCacheGeneration()) {
                    androidCustomBgRawBitmap = reloaded
                    androidCustomBgImage = reloaded.asImageBitmap()
                }
            }
        }
        return base
    }
    val quantizedStep = (blurDp * 2f).toInt().coerceIn(1, 64)
    val cacheKey = revision to quantizedStep
    val cached = remember(cacheKey) { getCachedBlurredBg(cacheKey) }
    var blurred by remember(base, revision) { mutableStateOf<ImageBitmap?>(cached ?: base) }
    if (cached != null) {
        androidCustomBgBlurActive = true
        return cached
    }
    LaunchedEffect(cacheKey) {
        getCachedBlurredBg(cacheKey)?.let {
            androidCustomBgBlurActive = true
            blurred = it
            return@LaunchedEffect
        }
        delay(BLURRED_BG_DEBOUNCE_MS)
        getCachedBlurredBg(cacheKey)?.let {
            androidCustomBgBlurActive = true
            blurred = it
            return@LaunchedEffect
        }
        val gen = currentBlurredBgCacheGeneration()
        var raw = androidCustomBgRawBitmap
        var reloadedBitmap: Bitmap? = null
        if ((raw == null || raw.isRecycled) && !androidCustomBgLoaded) {
            androidCustomBgLoaded = true
            val reloaded = withContext(Dispatchers.IO) {
                loadAndroidCustomBackgroundBitmap(context, androidCustomBackgroundFile(context))
            }
            if (reloaded != null && gen == currentBlurredBgCacheGeneration()) {
                androidCustomBgRawBitmap = reloaded
                reloadedBitmap = reloaded
                raw = reloaded
            }
        }
        if (raw == null || raw.isRecycled) {
            blurred = base
            return@LaunchedEffect
        }
        val computed = withContext(Dispatchers.IO) {
            runCatching { boxBlurBitmapFast(raw, quantizedStep / 2f).asImageBitmap() }.getOrNull()
        }
        if (computed != null) {
            putCachedBlurredBg(cacheKey, computed, gen)
            androidCustomBgBlurActive = true
            blurred = computed
        } else {
            blurred = base
        }
        if (reloadedBitmap != null && gen == currentBlurredBgCacheGeneration()) {
            androidCustomBgImage = reloadedBitmap.asImageBitmap()
        }
    }
    return blurred ?: base
}

@Composable
internal fun rememberPlatformCustomBackgroundPicker(onResult: (Result<String>) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnResult by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    val rawName = context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx) && cursor.getLong(sizeIdx) > CUSTOM_BG_IMAGE_MAX_BYTES) {
                                throw IllegalArgumentException(l10n("Image exceeds 32 MB limit.", "图片超过 32 MB 上限。"))
                            }
                            cursor.getString(0)
                        } else null
                    } ?: uri.lastPathSegment
                    val decoded = decodeScaledAndroidBitmap(context, uri.toString(), androidCustomBgMaxEdgePx(context))
                        ?: throw IllegalArgumentException(l10n("Unable to decode selected image.", "无法解析所选图片文件。"))
                    val dir = File(context.applicationContext.filesDir, "custom_backgrounds").apply { mkdirs() }
                    val tmp = File(dir, "app_background.tmp")
                    try {
                        FileOutputStream(tmp).use { output ->
                            val ok = decoded.compress(Bitmap.CompressFormat.JPEG, 92, output)
                            if (!ok) throw IllegalStateException(l10n("Failed to save background image.", "保存背景图片失败。"))
                        }
                        val dst = androidCustomBackgroundFile(context)
                        if (dst.exists()) dst.delete()
                        if (!tmp.renameTo(dst)) {
                            tmp.copyTo(dst, overwrite = true)
                            tmp.delete()
                        }
                        decoded to formatImportedBackgroundDisplayName(rawName)
                    } catch (err: Throwable) {
                        tmp.delete()
                        throw err
                    }
                }
            }
            imported.onSuccess { (bitmap, name) ->
                clearBlurredBgCache()
                androidCustomBgLoaded = true
                androidCustomBgRawBitmap = bitmap
                androidCustomBgImage = bitmap.asImageBitmap()
                latestOnResult(Result.success(name))
            }.onFailure { err ->
                latestOnResult(Result.failure(err))
            }
        }
    }
    return {
        launcher.launch(arrayOf("image/*"))
    }
}

@Composable
internal fun rememberPlatformClearCustomBackground(): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return {
        clearBlurredBgCache()
        androidCustomBgBlurActive = false
        androidCustomBgLoaded = true
        androidCustomBgRawBitmap = null
        androidCustomBgImage = null
        scope.launch(Dispatchers.IO) {
            runCatching { androidCustomBackgroundFile(context).delete() }
        }
    }
}

@Composable
internal fun platformProviderColorPainter(driver: String): Painter? = when (driver) {
    "antigravity" -> painterResource(R.drawable.ic_provider_antigravity)
    "kiro" -> painterResource(R.drawable.ic_provider_kiro_color)
    "muse" -> painterResource(R.drawable.ic_provider_muse_color)
    else -> null
}

@Composable
internal fun platformProviderMonoPainter(driver: String): Painter? = when (driver) {
    "codex" -> painterResource(R.drawable.ic_provider_codex)
    "claudeAgent" -> painterResource(R.drawable.ic_provider_claude)
    "cursor" -> painterResource(R.drawable.ic_provider_cursor)
    "grok", "xai" -> painterResource(R.drawable.ic_provider_grok)
    "opencode" -> painterResource(R.drawable.ic_provider_opencode)
    "antigravity" -> painterResource(R.drawable.ic_provider_antigravity)
    "fx" -> painterResource(R.drawable.ic_provider_fx)
    "kiro" -> painterResource(R.drawable.ic_provider_kiro)
    "muse" -> painterResource(R.drawable.ic_provider_muse)
    "pi" -> painterResource(R.drawable.ic_provider_pi)
    "acpRegistry" -> painterResource(R.drawable.ic_provider_acp_registry)
    else -> null
}
