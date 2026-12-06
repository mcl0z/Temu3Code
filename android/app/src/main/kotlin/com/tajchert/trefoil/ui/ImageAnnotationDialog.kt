package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.platformFullScreenDialogProperties
import com.tajchert.trefoil.ui.platform.platformRenderAnnotatedImage
import com.tajchert.trefoil.ui.platform.rememberPlatformLocalImageBitmap
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class ImageAnnotationTool { Brush, Arrow, Rect }

internal data class NormPoint(val x: Float, val y: Float)

internal data class ImageAnnotationStroke(
    val tool: ImageAnnotationTool,
    val colorArgb: Long,
    val widthFraction: Float,
    val points: List<NormPoint>,
)

internal data class FittedImageRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    val isValid: Boolean get() = width > 0f && height > 0f
}

internal data class ArrowHeadGeometry(
    val shaftEndX: Float,
    val shaftEndY: Float,
    val leftX: Float,
    val leftY: Float,
    val rightX: Float,
    val rightY: Float,
)

internal val ANNOTATION_PALETTE: List<Long> = listOf(
    0xFFFF3B30L, // Red
    0xFFFFD60AL, // Yellow
    0xFF34C759L, // Green
    0xFF0A84FFL, // Blue
    0xFFFFFFFFL, // White
)

internal const val ANNOTATION_WIDTH_THIN: Float = 0.0055f
internal const val ANNOTATION_WIDTH_THICK: Float = 0.0115f

/** Computes the centered aspect-fit rectangle of an image inside a container without stretching. */
internal fun computeFittedImageRect(
    containerWidth: Float,
    containerHeight: Float,
    imageWidth: Int,
    imageHeight: Int,
): FittedImageRect {
    if (containerWidth <= 0f || containerHeight <= 0f || imageWidth <= 0 || imageHeight <= 0) {
        return FittedImageRect(0f, 0f, 0f, 0f)
    }
    val scale = min(containerWidth / imageWidth.toFloat(), containerHeight / imageHeight.toFloat())
    val fittedW = imageWidth * scale
    val fittedH = imageHeight * scale
    return FittedImageRect(
        left = (containerWidth - fittedW) / 2f,
        top = (containerHeight - fittedH) / 2f,
        width = fittedW,
        height = fittedH,
    )
}

internal fun isInsideImageRect(x: Float, y: Float, rect: FittedImageRect): Boolean =
    rect.isValid && x >= rect.left && x <= rect.right && y >= rect.top && y <= rect.bottom

internal fun clampToNormPoint(x: Float, y: Float, rect: FittedImageRect): NormPoint {
    if (!rect.isValid) return NormPoint(0f, 0f)
    return NormPoint(
        x = ((x - rect.left) / rect.width).coerceIn(0f, 1f),
        y = ((y - rect.top) / rect.height).coerceIn(0f, 1f),
    )
}

/** Shared arrowhead geometry used by the live Compose Canvas, Android Canvas, and Desktop Graphics2D. */
internal fun computeArrowHeadPoints(
    startX: Float,
    startY: Float,
    endX: Float,
    endY: Float,
    strokeWidthPx: Float,
): ArrowHeadGeometry? {
    val dx = endX - startX
    val dy = endY - startY
    val length = hypot(dx, dy)
    if (length < 2f) return null
    val headLength = (strokeWidthPx * 4.2f).coerceIn(10f, maxOf(10f, length * 0.45f))
    val angle = atan2(dy, dx)
    val wingSpread = 0.48f // ~27.5 deg
    val leftX = endX - headLength * cos(angle - wingSpread)
    val leftY = endY - headLength * sin(angle - wingSpread)
    val rightX = endX - headLength * cos(angle + wingSpread)
    val rightY = endY - headLength * sin(angle + wingSpread)
    val shaftInset = headLength * 0.65f
    val shaftEndX = endX - shaftInset * cos(angle)
    val shaftEndY = endY - shaftInset * sin(angle)
    return ArrowHeadGeometry(shaftEndX, shaftEndY, leftX, leftY, rightX, rightY)
}

@Composable
internal fun ImageAnnotationDialog(
    uriString: String,
    fileName: String,
    onDismiss: () -> Unit,
    onSaved: (newPath: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val bitmap = rememberPlatformLocalImageBitmap(uriString, maxEdgePx = 2048)
    var loadTimedOut by remember(uriString) { mutableStateOf(false) }
    LaunchedEffect(uriString, bitmap) {
        if (bitmap != null) {
            loadTimedOut = false
        } else {
            loadTimedOut = false
            delay(3000L)
            loadTimedOut = true
        }
    }

    var selectedTool by remember { mutableStateOf(ImageAnnotationTool.Brush) }
    var selectedColor by remember { mutableStateOf(ANNOTATION_PALETTE.first()) }
    var thickStroke by remember { mutableStateOf(false) }
    var strokes by remember(uriString) { mutableStateOf<List<ImageAnnotationStroke>>(emptyList()) }
    var activeStroke by remember(uriString) { mutableStateOf<ImageAnnotationStroke?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    val widthFraction = if (thickStroke) ANNOTATION_WIDTH_THICK else ANNOTATION_WIDTH_THIN

    fun handleDone() {
        if (saving) return
        if (strokes.isEmpty()) {
            onDismiss()
            return
        }
        saving = true
        saveError = null
        scope.launch {
            platformRenderAnnotatedImage(uriString, strokes)
                .onSuccess { newPath ->
                    saving = false
                    onSaved(newPath)
                }
                .onFailure { err ->
                    saving = false
                    saveError = err.message?.takeIf { it.isNotBlank() }
                        ?: l10n("Could not save annotated image.", "保存标注图片失败。")
                }
        }
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = platformFullScreenDialogProperties(),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("image-annotation-dialog"),
            color = Color(0xFF0E1014),
            contentColor = Color.White,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding(),
            ) {
                AnnotationTopBar(
                    fileName = fileName,
                    canUndo = strokes.isNotEmpty() && !saving,
                    canClear = strokes.isNotEmpty() && !saving,
                    saving = saving,
                    canFinish = !saving && (strokes.isEmpty() || bitmap != null),
                    onCancel = { if (!saving) onDismiss() },
                    onUndo = {
                        if (strokes.isNotEmpty()) {
                            strokes = strokes.dropLast(1)
                            saveError = null
                        }
                    },
                    onClear = {
                        strokes = emptyList()
                        activeStroke = null
                        saveError = null
                    },
                    onDone = ::handleDone,
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                if (saveError != null) {
                    AnnotationErrorBanner(
                        message = saveError!!,
                        onDismiss = { saveError = null },
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (bitmap == null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (!loadTimedOut) {
                                WorkingSpinner(size = 22.dp)
                                Text(
                                    tr("Loading image…", "正在加载图片…"),
                                    style = TrefoilType.meta,
                                    color = Color.White.copy(alpha = 0.72f),
                                )
                            } else {
                                Icon(TfIcons.Alert, null, Modifier.size(24.dp), tint = Tf.colors.red)
                                Text(
                                    tr("Could not load image", "无法加载图片"),
                                    style = TrefoilType.meta,
                                    color = Color.White.copy(alpha = 0.8f),
                                )
                            }
                        }
                    } else {
                        AnnotationCanvasStage(
                            bitmap = bitmap,
                            strokes = strokes,
                            activeStroke = activeStroke,
                            tool = selectedTool,
                            colorArgb = selectedColor,
                            widthFraction = widthFraction,
                            enabled = !saving,
                            onActiveStrokeChange = { activeStroke = it },
                            onCommitStroke = { stroke ->
                                activeStroke = null
                                strokes = strokes + stroke
                                saveError = null
                            },
                        )
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                AnnotationBottomToolbar(
                    selectedTool = selectedTool,
                    selectedColor = selectedColor,
                    thickStroke = thickStroke,
                    enabled = !saving,
                    onSelectTool = { selectedTool = it },
                    onSelectColor = { selectedColor = it },
                    onSelectThick = { thickStroke = it },
                )
            }
        }
    }
}

@Composable
private fun AnnotationTopBar(
    fileName: String,
    canUndo: Boolean,
    canClear: Boolean,
    saving: Boolean,
    canFinish: Boolean,
    onCancel: () -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onDone: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TextButton(
            onClick = onCancel,
            enabled = !saving,
            colors = ButtonDefaults.textButtonColors(contentColor = Color.White.copy(alpha = 0.86f)),
        ) {
            Text(tr("Cancel", "取消"))
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp),
        ) {
            Text(
                tr("Annotate image", "标注图片"),
                style = TrefoilType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (fileName.isNotBlank()) {
                Text(
                    fileName,
                    style = TrefoilType.meta.copy(fontSize = 11.sp),
                    color = Color.White.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TfIconButton(
            icon = Icons.Default.Undo,
            label = tr("Undo", "撤销"),
            onClick = onUndo,
            modifier = Modifier.size(40.dp).testTag("annotation-undo"),
            enabled = canUndo,
            iconSize = 20.dp,
            tint = if (canUndo) Color.White else Color.White.copy(alpha = 0.35f),
            tooltip = tr("Undo", "撤销"),
        )
        TfIconButton(
            icon = TfIcons.Trash,
            label = tr("Clear all", "清空"),
            onClick = onClear,
            modifier = Modifier.size(40.dp).testTag("annotation-clear"),
            enabled = canClear,
            iconSize = 18.dp,
            tint = if (canClear) Color.White else Color.White.copy(alpha = 0.35f),
            tooltip = tr("Clear all", "清空"),
        )
        Button(
            onClick = onDone,
            enabled = canFinish,
            modifier = Modifier.testTag("annotation-done"),
            shape = RoundedCornerShape(18.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Tf.colors.accent,
                contentColor = Tf.colors.onAccent,
            ),
        ) {
            if (saving) {
                WorkingSpinner(size = 14.dp, color = Tf.colors.onAccent)
                Spacer(Modifier.width(6.dp))
                Text(tr("Saving…", "保存中…"), style = TrefoilType.meta.copy(color = Tf.colors.onAccent))
            } else {
                Text(tr("Done", "完成"), style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold, color = Tf.colors.onAccent))
            }
        }
    }
}

@Composable
private fun AnnotationErrorBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Tf.colors.red.copy(alpha = 0.22f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(TfIcons.Alert, null, Modifier.size(16.dp), tint = Tf.colors.red)
        Text(
            message,
            modifier = Modifier.weight(1f),
            style = TrefoilType.meta,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        TfIconButton(
            icon = TfIcons.Close,
            label = tr("Dismiss error", "关闭错误提示"),
            onClick = onDismiss,
            modifier = Modifier.size(28.dp),
            iconSize = 14.dp,
            tint = Color.White.copy(alpha = 0.8f),
        )
    }
}

@Composable
private fun AnnotationCanvasStage(
    bitmap: ImageBitmap,
    strokes: List<ImageAnnotationStroke>,
    activeStroke: ImageAnnotationStroke?,
    tool: ImageAnnotationTool,
    colorArgb: Long,
    widthFraction: Float,
    enabled: Boolean,
    onActiveStrokeChange: (ImageAnnotationStroke?) -> Unit,
    onCommitStroke: (ImageAnnotationStroke) -> Unit,
) {
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val fittedRect = remember(containerSize, bitmap.width, bitmap.height) {
        computeFittedImageRect(
            containerWidth = containerSize.width.toFloat(),
            containerHeight = containerSize.height.toFloat(),
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
        )
    }
    val currentRect by rememberUpdatedState(fittedRect)
    val currentTool by rememberUpdatedState(tool)
    val currentColor by rememberUpdatedState(colorArgb)
    val currentWidth by rememberUpdatedState(widthFraction)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnActive by rememberUpdatedState(onActiveStrokeChange)
    val currentOnCommit by rememberUpdatedState(onCommitStroke)

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val rect = currentRect
                    if (!currentEnabled || !isInsideImageRect(down.position.x, down.position.y, rect)) {
                        return@awaitEachGesture
                    }
                    down.consume()
                    val startPt = clampToNormPoint(down.position.x, down.position.y, rect)
                    val activeTool = currentTool
                    val activeColor = currentColor
                    val activeWidth = currentWidth
                    var points = mutableListOf(startPt)
                    var working = ImageAnnotationStroke(activeTool, activeColor, activeWidth, points.toList())
                    currentOnActive(working)

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull() ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        val nextPt = clampToNormPoint(change.position.x, change.position.y, rect)
                        change.consume()
                        when (activeTool) {
                            ImageAnnotationTool.Brush -> {
                                val prev = points.last()
                                if (hypot(nextPt.x - prev.x, nextPt.y - prev.y) >= 0.002f) {
                                    points.add(nextPt)
                                    working = working.copy(points = points.toList())
                                    currentOnActive(working)
                                }
                            }
                            ImageAnnotationTool.Arrow, ImageAnnotationTool.Rect -> {
                                points = mutableListOf(startPt, nextPt)
                                working = working.copy(points = points.toList())
                                currentOnActive(working)
                            }
                        }
                    }

                    val valid = when (activeTool) {
                        ImageAnnotationTool.Brush -> working.points.isNotEmpty()
                        ImageAnnotationTool.Arrow, ImageAnnotationTool.Rect ->
                            working.points.size >= 2 &&
                                hypot(working.points.last().x - working.points.first().x, working.points.last().y - working.points.first().y) >= 0.005f
                    }
                    if (valid) {
                        currentOnCommit(working)
                    } else {
                        currentOnActive(null)
                    }
                }
            },
    ) {
        if (!fittedRect.isValid) return@Canvas
        drawImage(
            image = bitmap,
            dstOffset = IntOffset(fittedRect.left.roundToInt(), fittedRect.top.roundToInt()),
            dstSize = IntSize(fittedRect.width.roundToInt().coerceAtLeast(1), fittedRect.height.roundToInt().coerceAtLeast(1)),
        )
        strokes.forEach { drawAnnotationStroke(it, fittedRect) }
        activeStroke?.let { drawAnnotationStroke(it, fittedRect) }
    }
}

private fun DrawScope.drawAnnotationStroke(
    stroke: ImageAnnotationStroke,
    rect: FittedImageRect,
) {
    if (stroke.points.isEmpty() || !rect.isValid) return
    val color = Color(stroke.colorArgb.toInt())
    val strokePx = (stroke.widthFraction * min(rect.width, rect.height)).coerceAtLeast(2f)
    fun toOffset(p: NormPoint): Offset = Offset(
        x = rect.left + p.x * rect.width,
        y = rect.top + p.y * rect.height,
    )
    when (stroke.tool) {
        ImageAnnotationTool.Brush -> {
            if (stroke.points.size == 1) {
                drawCircle(color = color, radius = strokePx / 2f, center = toOffset(stroke.points.first()))
            } else {
                val path = Path()
                val first = toOffset(stroke.points.first())
                path.moveTo(first.x, first.y)
                for (i in 1 until stroke.points.size) {
                    val pt = toOffset(stroke.points[i])
                    path.lineTo(pt.x, pt.y)
                }
                drawPath(
                    path = path,
                    color = color,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
        ImageAnnotationTool.Arrow -> {
            if (stroke.points.size < 2) return
            val start = toOffset(stroke.points.first())
            val end = toOffset(stroke.points.last())
            val head = computeArrowHeadPoints(start.x, start.y, end.x, end.y, strokePx) ?: return
            drawLine(
                color = color,
                start = start,
                end = Offset(head.shaftEndX, head.shaftEndY),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
            val tri = Path().apply {
                moveTo(end.x, end.y)
                lineTo(head.leftX, head.leftY)
                lineTo(head.rightX, head.rightY)
                close()
            }
            drawPath(path = tri, color = color, style = Fill)
        }
        ImageAnnotationTool.Rect -> {
            if (stroke.points.size < 2) return
            val a = toOffset(stroke.points.first())
            val b = toOffset(stroke.points.last())
            val left = minOf(a.x, b.x)
            val top = minOf(a.y, b.y)
            val width = kotlin.math.abs(b.x - a.x)
            val height = kotlin.math.abs(b.y - a.y)
            if (width >= 1f || height >= 1f) {
                drawRect(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(width, height),
                    style = Stroke(width = strokePx, join = StrokeJoin.Round),
                )
            }
        }
    }
}

@Composable
private fun AnnotationBottomToolbar(
    selectedTool: ImageAnnotationTool,
    selectedColor: Long,
    thickStroke: Boolean,
    enabled: Boolean,
    onSelectTool: (ImageAnnotationTool) -> Unit,
    onSelectColor: (Long) -> Unit,
    onSelectThick: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF15181F))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                AnnotationToolChip(
                    icon = Icons.Default.Brush,
                    label = tr("Brush", "画笔"),
                    selected = selectedTool == ImageAnnotationTool.Brush,
                    enabled = enabled,
                    onClick = { onSelectTool(ImageAnnotationTool.Brush) },
                )
                AnnotationToolChip(
                    icon = Icons.Default.NorthEast,
                    label = tr("Arrow", "箭头"),
                    selected = selectedTool == ImageAnnotationTool.Arrow,
                    enabled = enabled,
                    onClick = { onSelectTool(ImageAnnotationTool.Arrow) },
                )
                AnnotationToolChip(
                    icon = Icons.Default.CropSquare,
                    label = tr("Rect", "矩形"),
                    selected = selectedTool == ImageAnnotationTool.Rect,
                    enabled = enabled,
                    onClick = { onSelectTool(ImageAnnotationTool.Rect) },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                AnnotationWidthChip(
                    label = tr("Thin", "细"),
                    dotDiameter = 6.dp,
                    selected = !thickStroke,
                    enabled = enabled,
                    onClick = { onSelectThick(false) },
                )
                AnnotationWidthChip(
                    label = tr("Thick", "粗"),
                    dotDiameter = 11.dp,
                    selected = thickStroke,
                    enabled = enabled,
                    onClick = { onSelectThick(true) },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val colorNames = listOf(
                tr("Red", "红色"),
                tr("Yellow", "黄色"),
                tr("Green", "绿色"),
                tr("Blue", "蓝色"),
                tr("White", "白色"),
            )
            ANNOTATION_PALETTE.forEachIndexed { idx, argb ->
                val isSelected = selectedColor == argb
                val swatchColor = Color(argb.toInt())
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) Color.White else Color.White.copy(alpha = 0.25f),
                            shape = CircleShape,
                        )
                        .padding(3.dp)
                        .clip(CircleShape)
                        .background(swatchColor)
                        .handPointer(enabled)
                        .clickable(enabled = enabled, role = Role.RadioButton) { onSelectColor(argb) }
                        .semantics { contentDescription = colorNames[idx] },
                )
            }
        }
    }
}

@Composable
private fun AnnotationToolChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = if (selected) Tf.colors.accent else Color.White.copy(alpha = 0.08f),
        contentColor = if (selected) Tf.colors.onAccent else Color.White,
        border = if (selected) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = Modifier.handPointer(enabled),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, null, Modifier.size(15.dp))
            Text(label, style = TrefoilType.meta.copy(fontSize = 12.sp, color = if (selected) Tf.colors.onAccent else Color.White))
        }
    }
}

@Composable
private fun AnnotationWidthChip(
    label: String,
    dotDiameter: androidx.compose.ui.unit.Dp,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = if (selected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
        contentColor = Color.White,
        border = BorderStroke(1.dp, if (selected) Color.White.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.14f)),
        modifier = Modifier.handPointer(enabled),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(dotDiameter)
                    .clip(CircleShape)
                    .background(Color.White),
            )
            Text(label, style = TrefoilType.meta.copy(fontSize = 12.sp, color = Color.White))
        }
    }
}
