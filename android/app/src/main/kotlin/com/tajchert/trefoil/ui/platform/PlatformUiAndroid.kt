package com.tajchert.trefoil.ui.platform

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.content.res.Configuration
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.tajchert.trefoil.R
import com.tajchert.trefoil.ui.shareText
import java.io.File
import java.io.FileInputStream
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

internal fun platformElapsedRealtime(): Long = SystemClock.elapsedRealtime()

@Composable
internal fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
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
internal fun platformReducedMotion(): Boolean {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
            .getOrDefault(false)
    }
}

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

@Composable
internal fun rememberPlatformLocalImageThumbnail(uriString: String, isImage: Boolean, maxEdgePx: Int = 96): ImageBitmap? {
    if (!isImage) return null
    val context = LocalContext.current
    var bitmap by remember(uriString) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uriString) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val openStream: () -> java.io.InputStream? = if (uriString.startsWith("/")) {
                    { File(uriString).takeIf { it.isFile }?.let(::FileInputStream) }
                } else {
                    { context.contentResolver.openInputStream(Uri.parse(uriString)) }
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                openStream()?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdgePx) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                openStream()?.use { BitmapFactory.decodeStream(it, null, opts) }?.asImageBitmap()
            }.getOrNull()
        }
    }
    return bitmap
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
    Font(R.font.inter, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.inter, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.inter, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.inter, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

internal fun platformMonoFontFamily(): FontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.jetbrains_mono, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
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
