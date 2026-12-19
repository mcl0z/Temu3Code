package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.rememberPlatformLocalImageThumbnail
import com.tajchert.trefoil.ui.platform.rememberPlatformSingleImagePicker
import kotlinx.coroutines.launch

/** Persistent custom avatar/icon specification for one conversation thread. */
@Immutable
sealed interface ThreadIconSpec {
    val circle: Boolean

    @Immutable
    data class TextBadge(
        val text: String,
        val paletteId: String = "emerald",
        override val circle: Boolean = false,
    ) : ThreadIconSpec

    @Immutable
    data class ImageFile(
        val path: String,
        override val circle: Boolean = false,
    ) : ThreadIconSpec
}

internal data class ThreadIconPalette(
    val id: String,
    val labelEn: String,
    val labelZh: String,
    val start: Color,
    val end: Color,
    val foreground: Color = Color.White,
)

internal val THREAD_ICON_PALETTES: List<ThreadIconPalette> = listOf(
    ThreadIconPalette("emerald", "Emerald", "翡翠绿", Color(0xFF1E9E63), Color(0xFF0E6B47)),
    ThreadIconPalette("ocean", "Ocean", "海蓝色", Color(0xFF2B7CE9), Color(0xFF1A4FB8)),
    ThreadIconPalette("violet", "Violet", "紫罗兰", Color(0xFF7C5CFF), Color(0xFF5333D6)),
    ThreadIconPalette("amber", "Amber", "琥珀金", Color(0xFFE89B2D), Color(0xFFC46A15)),
    ThreadIconPalette("coral", "Coral", "珊瑚红", Color(0xFFE85A5A), Color(0xFFB92B3E)),
    ThreadIconPalette("teal", "Teal", "青瓷色", Color(0xFF16A09E), Color(0xFF0D6B73)),
    ThreadIconPalette("rose", "Rose", "玫瑰粉", Color(0xFFE05297), Color(0xFFA6296D)),
    ThreadIconPalette("indigo", "Indigo", "深靛蓝", Color(0xFF4B63E6), Color(0xFF283593)),
    ThreadIconPalette("sunset", "Sunset", "落日橙", Color(0xFFF06B3F), Color(0xFFC73848)),
    ThreadIconPalette("slate", "Slate", "石墨灰", Color(0xFF5A6577), Color(0xFF333B47)),
)

private val ThreadIconPaletteById: Map<String, ThreadIconPalette> =
    THREAD_ICON_PALETTES.associateBy { it.id }

private val ThreadIconPaletteBrushes: Map<String, Brush> =
    THREAD_ICON_PALETTES.associate { it.id to Brush.linearGradient(listOf(it.start, it.end)) }

private val AvatarRoundedShape40 = RoundedCornerShape((40f * 0.28f).dp)
private val AvatarRoundedShape32 = RoundedCornerShape((32f * 0.28f).dp)
private val AvatarRoundedShape68 = RoundedCornerShape((68f * 0.28f).dp)
private val AvatarRoundedShape24 = RoundedCornerShape((24f * 0.28f).dp)
private val IconEditorPreviewShape = RoundedCornerShape(14.dp)
private val IconEditorFieldShape = RoundedCornerShape(12.dp)
private val IconEditorToggleShape = RoundedCornerShape(10.dp)

internal fun threadIconPalette(id: String): ThreadIconPalette =
    ThreadIconPaletteById[id] ?: THREAD_ICON_PALETTES.first()

private fun threadIconPaletteBrush(palette: ThreadIconPalette): Brush =
    ThreadIconPaletteBrushes[palette.id] ?: Brush.linearGradient(listOf(palette.start, palette.end))

@Composable
private fun rememberThreadIconShape(circle: Boolean, size: Dp): Shape = when {
    circle -> CircleShape
    size == 40.dp -> AvatarRoundedShape40
    size == 32.dp -> AvatarRoundedShape32
    size == 68.dp -> AvatarRoundedShape68
    size == 24.dp -> AvatarRoundedShape24
    else -> remember(size) { RoundedCornerShape((size.value * 0.28f).dp) }
}

internal fun threadIconKey(environmentId: String?, threadId: String): String =
    "${environmentId.orEmpty()}:$threadId"

internal fun encodeThreadIconSpec(spec: ThreadIconSpec): String = when (spec) {
    is ThreadIconSpec.TextBadge -> "text|${spec.paletteId}|${if (spec.circle) "1" else "0"}|${spec.text.replace("\n", " ").trim()}"
    is ThreadIconSpec.ImageFile -> "image|${if (spec.circle) "1" else "0"}|${spec.path}"
}

internal fun decodeThreadIconSpec(raw: String): ThreadIconSpec? {
    val parts = raw.split('|', limit = 4)
    return when (parts.firstOrNull()) {
        "text" -> {
            if (parts.size < 4) return null
            val text = parts[3].trim()
            if (text.isEmpty()) return null
            ThreadIconSpec.TextBadge(
                text = text.take(4),
                paletteId = parts[1].ifBlank { "emerald" },
                circle = parts[2] == "1",
            )
        }
        "image" -> {
            val imgParts = raw.split('|', limit = 3)
            if (imgParts.size < 3) return null
            val path = imgParts[2].trim()
            if (path.isEmpty()) return null
            ThreadIconSpec.ImageFile(
                path = path,
                circle = imgParts[1] == "1",
            )
        }
        else -> null
    }
}

@Immutable
data class ThreadIconStoreUi(
    val icons: Map<String, ThreadIconSpec> = emptyMap(),
    val onSave: (environmentId: String?, threadId: String, spec: ThreadIconSpec) -> Unit = { _, _, _ -> },
    val onClear: (environmentId: String?, threadId: String) -> Unit = { _, _ -> },
    val onImportImage: (suspend (sourceUriOrPath: String) -> Result<String>)? = null,
) {
    fun resolve(environmentId: String?, threadId: String?): ThreadIconSpec? {
        if (threadId.isNullOrBlank()) return null
        return icons[threadIconKey(environmentId, threadId)] ?: icons[threadIconKey(null, threadId)]
    }
}

internal val LocalThreadIcons = staticCompositionLocalOf { ThreadIconStoreUi() }

/**
 * Renders a thread's custom icon (text badge or local image) when set, falling back cleanly to [ProjectTile].
 */
@Composable
internal fun ThreadAvatarTile(
    environmentId: String?,
    threadId: String?,
    fallbackTitle: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    key: String = fallbackTitle,
    capFontScale: Boolean = false,
) {
    val custom = LocalThreadIcons.current.resolve(environmentId, threadId)
    if (custom == null) {
        ProjectTile(title = fallbackTitle, modifier = modifier, size = size, key = key, capFontScale = capFontScale)
    } else {
        CustomThreadIconBox(
            spec = custom,
            size = size,
            fallbackTitle = fallbackTitle,
            fallbackKey = key,
            capFontScale = capFontScale,
            modifier = modifier,
        )
    }
}

@Composable
internal fun CustomThreadIconBox(
    spec: ThreadIconSpec,
    size: Dp,
    fallbackTitle: String = "?",
    fallbackKey: String = fallbackTitle,
    capFontScale: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val shape = rememberThreadIconShape(spec.circle, size)
    val density = LocalDensity.current
    when (spec) {
        is ThreadIconSpec.TextBadge -> {
            val palette = remember(spec.paletteId) { threadIconPalette(spec.paletteId) }
            val brush = remember(palette.id) { threadIconPaletteBrush(palette) }
            val badgeMetrics = remember(spec.text) {
                val resolved = spec.text.trim().take(4).ifBlank { "?" }
                val count = resolved.codePointCount(0, resolved.length)
                val ratio = when {
                    count <= 1 -> 0.48f
                    count == 2 -> 0.37f
                    count == 3 -> 0.30f
                    else -> 0.26f
                }
                Triple(resolved, count, ratio)
            }
            val (text, len, baseRatio) = badgeMetrics
            val rawSp = (size.value * baseRatio).coerceAtLeast(8f)
            val fontSize = if (capFontScale) (rawSp / density.fontScale.coerceAtLeast(1f)).sp else rawSp.sp
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(brush),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = text,
                    color = palette.foreground,
                    fontSize = fontSize,
                    lineHeight = (fontSize.value * 1.1f).sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = TrefoilType.uiFontFamily,
                    textAlign = TextAlign.Center,
                    maxLines = if (len >= 4) 2 else 1,
                    softWrap = len >= 4,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }
        is ThreadIconSpec.ImageFile -> {
            val maxEdgePx = with(density) { size.roundToPx().coerceIn(48, 256) }
            val bitmap = rememberPlatformLocalImageThumbnail(uriString = spec.path, isImage = true, maxEdgePx = maxEdgePx)
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = modifier
                        .size(size)
                        .clip(shape)
                        .border(0.5.dp, Tf.colors.line.copy(alpha = 0.6f), shape),
                )
            } else {
                ProjectTile(title = fallbackTitle, modifier = modifier, size = size, key = fallbackKey, capFontScale = capFontScale)
            }
        }
    }
}

/**
 * Dialog to customize a conversation's icon via generated text badge or a local image file.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThreadIconEditorDialog(
    environmentId: String?,
    threadId: String,
    threadTitle: String,
    fallbackProjectTitle: String,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    val store = LocalThreadIcons.current
    val existing = remember(store.icons, environmentId, threadId) { store.resolve(environmentId, threadId) }
    val scope = rememberCoroutineScope()

    var mode by remember(existing) {
        mutableStateOf(if (existing is ThreadIconSpec.ImageFile) 1 else 0)
    }
    var badgeText by remember(existing, threadTitle) {
        mutableStateOf(
            (existing as? ThreadIconSpec.TextBadge)?.text
                ?: threadTitle.trim().take(2).ifBlank { fallbackProjectTitle.take(2) },
        )
    }
    var paletteId by remember(existing) {
        mutableStateOf((existing as? ThreadIconSpec.TextBadge)?.paletteId ?: "emerald")
    }
    var circle by remember(existing) { mutableStateOf(existing?.circle == true) }
    var imagePath by remember(existing) { mutableStateOf((existing as? ThreadIconSpec.ImageFile)?.path.orEmpty()) }
    var manualPath by remember(existing) { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val importFailedMsg = tr("Could not load that image. Choose a PNG, JPG, or WebP file.", "无法读取该图片，请选择有效的 PNG / JPG / WebP 文件。")

    fun importSource(source: String) {
        val trimmed = source.trim().removeSurrounding("\"").removeSurrounding("'")
        if (trimmed.isEmpty()) return
        val importer = store.onImportImage
        if (importer == null) {
            imagePath = trimmed
            error = null
            return
        }
        importing = true
        error = null
        scope.launch {
            val res = importer(trimmed)
            importing = false
            res.onSuccess { savedPath ->
                imagePath = savedPath
                manualPath = ""
                mode = 1
            }.onFailure { failure ->
                error = failure.message?.takeIf { it.isNotBlank() } ?: importFailedMsg
            }
        }
    }

    val pickImage = rememberPlatformSingleImagePicker { picked ->
        importSource(picked)
    }

    val previewSpec: ThreadIconSpec? = when (mode) {
        0 -> badgeText.trim().takeIf { it.isNotEmpty() }?.let { ThreadIconSpec.TextBadge(it.take(4), paletteId, circle) }
        else -> imagePath.trim().takeIf { it.isNotEmpty() }?.let { ThreadIconSpec.ImageFile(it, circle) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.sheet,
        titleContentColor = c.text,
        textContentColor = c.text,
        title = {
            Text(
                text = tr("Conversation icon", "自定义会话图标"),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Live preview
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(IconEditorPreviewShape)
                        .background(c.s1)
                        .border(1.dp, c.line, IconEditorPreviewShape)
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (previewSpec != null) {
                        CustomThreadIconBox(
                            spec = previewSpec,
                            size = 68.dp,
                            fallbackTitle = fallbackProjectTitle,
                        )
                    } else {
                        ProjectTile(title = fallbackProjectTitle, size = 68.dp, key = threadId)
                    }
                }

                // Mode toggle (Text vs Image)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val modes = listOf(
                        0 to tr("Text badge", "文字生成"),
                        1 to tr("Image file", "图片文件"),
                    )
                    modes.forEach { (idx, label) ->
                        val selected = mode == idx
                        Surface(
                            onClick = { mode = idx; error = null },
                            shape = IconEditorToggleShape,
                            color = if (selected) c.accentSoft else c.s2,
                            border = BorderStroke(1.dp, if (selected) c.accent else c.line),
                            modifier = Modifier.weight(1f).handPointer(),
                        ) {
                            Box(
                                modifier = Modifier.height(36.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = TrefoilType.meta.copy(
                                        color = if (selected) c.accent else c.text,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                )
                            }
                        }
                    }
                }

                if (mode == 0) {
                    OutlinedTextField(
                        value = badgeText,
                        onValueChange = { next ->
                            val clean = next.replace("\n", "")
                            badgeText = if (clean.codePointCount(0, clean.length) <= 4) clean else clean.take(4)
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("thread-icon-text-input"),
                        label = { Text(tr("Text (1–4 chars)", "图标文字（1~4 字）")) },
                        placeholder = { Text(tr("e.g. AI, 运维, K8S", "例如：运维、API、星"), color = c.muted.copy(alpha = 0.7f)) },
                        shape = IconEditorFieldShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = c.accent,
                            unfocusedBorderColor = c.line,
                            focusedContainerColor = c.s2,
                            unfocusedContainerColor = c.s2,
                            focusedTextColor = c.text,
                            unfocusedTextColor = c.text,
                            cursorColor = c.accent,
                        ),
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("Color", "配色方案"), style = TrefoilType.meta, color = c.muted)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            THREAD_ICON_PALETTES.forEach { palette ->
                                val selected = palette.id == paletteId
                                val paletteName = tr(palette.labelEn, palette.labelZh)
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(threadIconPaletteBrush(palette))
                                        .then(
                                            if (selected) Modifier.border(2.dp, c.text, CircleShape)
                                            else Modifier.border(1.dp, c.line.copy(alpha = 0.4f), CircleShape),
                                        )
                                        .clickable(role = Role.RadioButton) { paletteId = palette.id }
                                        .handPointer()
                                        .semantics { contentDescription = paletteName },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(TfIcons.Check, null, Modifier.size(15.dp), tint = palette.foreground)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = { pickImage() },
                        enabled = !importing,
                        modifier = Modifier.fillMaxWidth().height(42.dp).handPointer(!importing),
                        shape = IconEditorFieldShape,
                        border = BorderStroke(1.dp, c.line),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text),
                    ) {
                        if (importing) {
                            WorkingSpinner(size = 15.dp, color = c.accent)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Importing image…", "正在处理图片…"))
                        } else {
                            Icon(TfIcons.File, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Choose image file…", "选择本地图片文件…"))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = manualPath,
                            onValueChange = { manualPath = it; if (error != null) error = null },
                            enabled = !importing,
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            placeholder = { Text(tr("Or paste image file path…", "或输入图片文件路径…"), style = MaterialTheme.typography.bodySmall, color = c.muted.copy(alpha = 0.7f)) },
                            shape = IconEditorFieldShape,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = c.accent,
                                unfocusedBorderColor = c.line,
                                focusedContainerColor = c.s2,
                                unfocusedContainerColor = c.s2,
                                focusedTextColor = c.text,
                                unfocusedTextColor = c.text,
                                cursorColor = c.accent,
                            ),
                        )
                        FilledTonalButton(
                            onClick = { importSource(manualPath) },
                            enabled = !importing && manualPath.isNotBlank(),
                            shape = IconEditorToggleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(tr("Load", "加载"), style = TrefoilType.meta)
                        }
                    }

                    if (error != null) {
                        Text(error!!, style = MaterialTheme.typography.bodySmall, color = c.red)
                    }
                }

                // Shape picker
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(tr("Shape", "形状"), style = TrefoilType.meta, color = c.muted, modifier = Modifier.weight(1f))
                    listOf(false to tr("Rounded", "圆角方形"), true to tr("Circle", "圆形")).forEach { (isCircle, label) ->
                        val selected = circle == isCircle
                        Surface(
                            onClick = { circle = isCircle },
                            shape = IconEditorToggleShape,
                            color = if (selected) c.accentSoft else c.s2,
                            border = BorderStroke(1.dp, if (selected) c.accent else c.line),
                            modifier = Modifier.handPointer(),
                        ) {
                            Text(
                                text = label,
                                style = TrefoilType.meta.copy(fontSize = 12.sp, color = if (selected) c.accent else c.text),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("Cancel", "取消"), color = c.muted)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (existing != null) {
                    TextButton(
                        onClick = {
                            store.onClear(environmentId, threadId)
                            onDismiss()
                        },
                    ) {
                        Text(tr("Reset", "恢复默认"), color = c.muted)
                    }
                }
                Button(
                    onClick = {
                        if (previewSpec != null) {
                            store.onSave(environmentId, threadId, previewSpec)
                            onDismiss()
                        }
                    },
                    enabled = previewSpec != null && !importing,
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                ) {
                    Text(tr("Save", "保存"))
                }
            }
        },
    )
}
