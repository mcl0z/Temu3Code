package com.tajchert.trefoil.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ContextWindowUsage
import com.tajchert.trefoil.core.model.ThreadDraft
import com.tajchert.trefoil.core.session.formatContextWindowTokens
import com.tajchert.trefoil.ui.adaptive.TfTooltip
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.usesDialog
import com.tajchert.trefoil.ui.adaptive.windowSizeDp
import java.text.NumberFormat
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal enum class ContextWindowTone { Normal, Warning, Critical }

internal fun contextWindowTone(usedPercentage: Float?): ContextWindowTone = when {
    usedPercentage == null -> ContextWindowTone.Normal
    usedPercentage >= 90f -> ContextWindowTone.Critical
    usedPercentage >= 75f -> ContextWindowTone.Warning
    else -> ContextWindowTone.Normal
}

internal fun contextWindowSummaryLabel(usage: ContextWindowUsage): String =
    usage.usedPercentage?.let { "${it.roundToInt().coerceIn(0, 100)}%" }
        ?: formatContextWindowTokens(usage.usedTokens)

internal fun contextWindowRingCenterLabel(usage: ContextWindowUsage): String =
    usage.usedPercentage?.let { it.roundToInt().coerceIn(0, 100).toString() }
        ?: formatContextWindowTokens(usage.usedTokens)

internal fun contextWindowCompactAvailable(
    state: ClientState,
    draft: ThreadDraft?,
    waiting: Boolean,
    compacting: Boolean,
): Boolean =
    draft == null &&
        state.connection == ConnectionStatus.Connected &&
        state.canWrite &&
        !state.busy &&
        !waiting &&
        !compacting &&
        state.activeRunId == null &&
        state.messages.isNotEmpty()

/**
 * Leading split-pill segment in the conversation header's top-right action bar: renders a crisp
 * circular context progress dial with the integer usage percentage centered inside (e.g. `77`),
 * matching the surrounding split action pills (`[ (77) | 📄 | ⋮ ]`).
 */
@Composable
internal fun HeaderContextRingSegment(
    usage: ContextWindowUsage,
    pillHeight: Dp,
    shape: Shape,
    active: Boolean,
    pillBg: Color,
    activePillBg: Color,
    pillBorder: BorderStroke,
    activePillBorder: BorderStroke,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val tone = contextWindowTone(usage.usedPercentage)
    val ringColor = when (tone) {
        ContextWindowTone.Normal -> c.accent
        ContextWindowTone.Warning -> c.amber
        ContextWindowTone.Critical -> c.red
    }
    val textColor = when {
        tone == ContextWindowTone.Critical -> c.red
        active -> c.accent
        else -> c.text
    }
    val summary = contextWindowSummaryLabel(usage)
    val centerText = contextWindowRingCenterLabel(usage)
    val usedFormatted = formatContextWindowTokens(usage.usedTokens)
    val maxFormatted = usage.maxTokens?.let(::formatContextWindowTokens)
    val tooltipText = if (maxFormatted != null && usage.usedPercentage != null) {
        tr(
            "Context: $summary ($usedFormatted / $maxFormatted)",
            "上下文：$summary（$usedFormatted / $maxFormatted）",
        )
    } else {
        tr(
            "Context: $usedFormatted tokens",
            "上下文：已用 $usedFormatted tokens",
        )
    }
    val targetFraction = (usage.usedPercentage?.div(100f) ?: 0.35f).coerceIn(0f, 1f)
    val animationsOff = rememberAnimationsOff()
    val animatedFractionState = if (animationsOff) {
        rememberUpdatedState(targetFraction)
    } else {
        animateFloatAsState(
            targetValue = targetFraction,
            animationSpec = TfMotion.EffectsFastSpring,
            label = "header-context-ring-progress",
        )
    }
    val trackColor = c.line.copy(alpha = 0.88f)
    val indeterminate = usage.usedPercentage == null
    val dialDiameter = if (pillHeight <= 36.dp) 23.dp else 26.dp
    val numberFontSize = when {
        centerText.length >= 4 -> 7.8.sp
        centerText.length == 3 -> 8.6.sp
        else -> 9.8.sp
    }

    TfTooltip(tooltipText) {
        Surface(
            modifier = modifier
                .size(pillHeight)
                .testTag("header-context-ring")
                .semantics {
                    contentDescription = tooltipText
                    role = Role.Button
                }
                .tactileSpringPress(pressedScale = 0.92f)
                .focusRing(shape)
                .handPointer()
                .clip(shape)
                .clickable(role = Role.Button, onClick = onClick),
            shape = shape,
            color = if (active) activePillBg else pillBg,
            border = if (active) activePillBorder else pillBorder,
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(dialDiameter), contentAlignment = Alignment.Center) {
                    Spacer(
                        Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val strokePx = 2.3.dp.toPx()
                                val inset = strokePx / 2f
                                val arcSize = Size(size.width - strokePx, size.height - strokePx)
                                val topLeft = Offset(inset, inset)
                                val arcStroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                                onDrawBehind {
                                    drawArc(
                                        color = trackColor,
                                        startAngle = 0f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = arcStroke,
                                    )
                                    val frac = animatedFractionState.value.coerceIn(0f, 1f)
                                    val sweep = if (indeterminate) 110f else (frac * 360f).coerceAtLeast(if (frac > 0f) 14f else 0f)
                                    if (sweep > 0f) {
                                        drawArc(
                                            color = ringColor,
                                            startAngle = -90f,
                                            sweepAngle = sweep,
                                            useCenter = false,
                                            topLeft = topLeft,
                                            size = arcSize,
                                            style = arcStroke,
                                        )
                                    }
                                }
                            },
                    )
                    RollingNumericText(
                        text = centerText,
                        style = TrefoilType.meta.copy(
                            fontSize = numberFontSize,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = textColor,
                    )
                }
            }
        }
    }
}

/**
 * Anchors the desktop/wide context window popover directly below its header ring button (or flips
 * above when triggered from a bottom bar such as [ThreadContextSidebar]), clamping inside the window
 * margins and reporting the exact horizontal anchor pivot so the spring scale originates at the ring.
 */
private class ContextAnchoredPopoverPositionProvider(
    private val gapPx: Int,
    private val marginPx: Int,
    private val onPlacementResolved: (opensAbove: Boolean, pivotX: Float) -> Unit = { _, _ -> },
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
        // Center-align or right-align near the trailing header cluster, clamped safely inside window margins.
        val anchorCenterX = (anchorBounds.left + anchorBounds.right) / 2
        val preferredX = anchorCenterX - (popupContentSize.width * 3) / 4
        val x = preferredX.coerceIn(marginPx, maxX)

        val spaceBelow = windowSize.height - anchorBounds.bottom - gapPx - marginPx
        val spaceAbove = anchorBounds.top - gapPx - marginPx
        // Header trigger prefers opening downward; bottom-docked trigger flips upward automatically.
        val opensAbove = spaceBelow < popupContentSize.height && spaceAbove > spaceBelow
        val preferredY = if (opensAbove) {
            anchorBounds.top - gapPx - popupContentSize.height
        } else {
            anchorBounds.bottom + gapPx
        }
        val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
        val y = preferredY.coerceIn(marginPx, maxY)

        val pivotX = if (popupContentSize.width > 0) {
            ((anchorCenterX - x).toFloat() / popupContentSize.width.toFloat()).coerceIn(0.12f, 0.92f)
        } else {
            0.75f
        }
        onPlacementResolved(opensAbove, pivotX)
        return IntOffset(x, y)
    }
}

/**
 * Adaptive context window detail surface:
 * - Phone (< 600dp): `ModalBottomSheet` matching `ThreadAgentsSheet` (`28.dp` top corners, `c.s3` drag handle, grouped cards).
 * - Desktop / wide (>= 600dp): anchored spring `Popup` positioned directly at the trigger ring button, matching `ModelPickerSheet`.
 *
 * Place inside the same anchor `Box` as the trigger button so the desktop `Popup` resolves the exact trigger bounds.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContextWindowDetailOverlay(
    usage: ContextWindowUsage,
    canCompact: Boolean,
    compacting: Boolean,
    onCompact: () -> Unit,
    onDismiss: () -> Unit,
    modelLabel: String? = null,
) {
    val c = Tf.colors
    val window = windowSizeDp()
    val usePopover = usesDialog(window.width.value)
    val animationsOff = rememberAnimationsOff()
    val scope = rememberCoroutineScope()
    val latestDismiss by rememberUpdatedState(onDismiss)

    if (usePopover) {
        val density = LocalDensity.current
        val progress = remember { Animatable(if (animationsOff) 1f else 0f) }
        var dismissing by remember { mutableStateOf(false) }
        val exitSpring = remember { spring<Float>(dampingRatio = 0.94f, stiffness = 620f) }
        val placement = remember {
            object {
                var opensAbove: Boolean = false
                var pivotX: Float = 0.78f
            }
        }
        LaunchedEffect(animationsOff) {
            if (dismissing) return@LaunchedEffect
            if (animationsOff) {
                progress.snapTo(1f)
            } else {
                progress.animateTo(1f, TfMotion.TelegramSheetSpring)
            }
        }
        fun dismissPopover() {
            if (dismissing) return
            dismissing = true
            if (animationsOff) {
                latestDismiss()
                return
            }
            scope.launch {
                progress.animateTo(0f, exitSpring)
                latestDismiss()
            }
        }
        val positionProvider = remember(density) {
            ContextAnchoredPopoverPositionProvider(
                gapPx = with(density) { 8.dp.roundToPx() },
                marginPx = with(density) { 12.dp.roundToPx() },
                onPlacementResolved = { above, px ->
                    placement.opensAbove = above
                    placement.pivotX = px
                },
            )
        }
        val maxW = minOf(352.dp, (window.width - 24.dp).coerceAtLeast(280.dp))
        val maxH = minOf(480.dp, (window.height * 0.78f).coerceAtLeast(280.dp))
        val shiftPx = with(density) { 10.dp.toPx() }
        Popup(
            popupPositionProvider = positionProvider,
            onDismissRequest = ::dismissPopover,
            properties = PopupProperties(focusable = true),
        ) {
            Surface(
                modifier = Modifier
                    .width(maxW)
                    .heightIn(max = maxH)
                    .graphicsLayer {
                        val p = progress.value
                        val clamped = p.coerceIn(0f, 1f)
                        val s = 0.92f + 0.08f * p
                        this.alpha = clamped
                        this.scaleX = s
                        this.scaleY = s
                        this.translationY = (1f - p) * if (placement.opensAbove) shiftPx else -shiftPx
                        this.transformOrigin = TransformOrigin(placement.pivotX, if (placement.opensAbove) 1f else 0f)
                    }
                    .onPreviewKeyEvent {
                        if (it.key == Key.Escape && it.type == KeyEventType.KeyUp) {
                            dismissPopover()
                            true
                        } else {
                            false
                        }
                    },
                shape = RoundedCornerShape(18.dp),
                color = c.sheet,
                contentColor = c.text,
                border = BorderStroke(1.dp, c.line),
                shadowElevation = 12.dp,
                tonalElevation = 0.dp,
            ) {
                ContextWindowDetailContent(
                    usage = usage,
                    canCompact = canCompact,
                    compacting = compacting,
                    modelLabel = modelLabel,
                    popoverMode = true,
                    onCompact = {
                        dismissPopover()
                        onCompact()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }
        return
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.sheet,
        contentColor = c.text,
        scrimColor = c.scrim,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        contentWindowInsets = { WindowInsets(0) },
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .size(36.dp, 4.dp)
                    .background(c.s3, RoundedCornerShape(2.dp)),
            )
        },
    ) {
        ContextWindowDetailContent(
            usage = usage,
            canCompact = canCompact,
            compacting = compacting,
            modelLabel = modelLabel,
            popoverMode = false,
            onCompact = {
                onDismiss()
                onCompact()
            },
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 20.dp),
        )
    }
}

@Composable
internal fun ContextWindowDetailDialog(
    usage: ContextWindowUsage,
    canCompact: Boolean,
    compacting: Boolean,
    onCompact: () -> Unit,
    onDismiss: () -> Unit,
    modelLabel: String? = null,
) {
    ContextWindowDetailOverlay(
        usage = usage,
        canCompact = canCompact,
        compacting = compacting,
        onCompact = onCompact,
        onDismiss = onDismiss,
        modelLabel = modelLabel,
    )
}

@Composable
private fun ContextWindowDetailContent(
    usage: ContextWindowUsage,
    canCompact: Boolean,
    compacting: Boolean,
    modelLabel: String?,
    popoverMode: Boolean,
    onCompact: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val tone = contextWindowTone(usage.usedPercentage)
    val accentColor = when (tone) {
        ContextWindowTone.Normal -> c.accent
        ContextWindowTone.Warning -> c.amber
        ContextWindowTone.Critical -> c.red
    }
    val badgeBg = when (tone) {
        ContextWindowTone.Normal -> c.accentSoft
        ContextWindowTone.Warning -> c.amberSoft
        ContextWindowTone.Critical -> c.red.copy(alpha = 0.14f)
    }
    val formatter = remember { NumberFormat.getIntegerInstance() }
    val pctRounded = usage.usedPercentage?.roundToInt()?.coerceIn(0, 100)
    val usedShort = formatContextWindowTokens(usage.usedTokens)
    val maxShort = usage.maxTokens?.let(::formatContextWindowTokens)
    val remainingShort = usage.remainingTokens?.let(::formatContextWindowTokens)
    val threshold = usage.autoCompactThreshold
    val thresholdFraction = if (threshold != null && usage.maxTokens != null && usage.maxTokens!! > 0L && threshold < usage.maxTokens!!) {
        (threshold.toFloat() / usage.maxTokens!!.toFloat()).coerceIn(0.05f, 0.98f)
    } else null

    val animationsOff = rememberAnimationsOff()
    val targetFraction = (usage.usedPercentage?.div(100f) ?: 0.35f).coerceIn(0f, 1f)
    val animatedFractionState = if (animationsOff) {
        rememberUpdatedState(targetFraction)
    } else {
        animateFloatAsState(
            targetValue = targetFraction,
            animationSpec = TfMotion.EffectsFastSpring,
            label = "context-detail-ring",
        )
    }

    Column(
        modifier = modifier.testTag("context-window-detail-dialog"),
        verticalArrangement = Arrangement.spacedBy(if (popoverMode) 12.dp else 14.dp),
    ) {
        // Heading row matching ThreadAgentsSheet (phone sheet) and ModelPicker (desktop popover).
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tr("Context window", "上下文窗口"),
                    style = if (popoverMode) {
                        TrefoilType.rowTitle.copy(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        MaterialTheme.typography.headlineSmall
                    },
                    color = c.text,
                )
                if (!modelLabel.isNullOrBlank()) {
                    Text(
                        text = modelLabel,
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (pctRounded != null) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeBg,
                ) {
                    RollingNumericText(
                        text = tr("$pctRounded% used", "已用 $pctRounded%"),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // Hero overview card (`c.s1` rounded container matching subagent list cards).
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val trackColor = c.line.copy(alpha = 0.88f)
                    val indeterminate = usage.usedPercentage == null
                    Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                        Spacer(
                            Modifier
                                .fillMaxSize()
                                .drawWithCache {
                                    val strokePx = 3.6.dp.toPx()
                                    val inset = strokePx / 2f
                                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                                    val topLeft = Offset(inset, inset)
                                    val arcStroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                                    onDrawBehind {
                                        drawArc(
                                            color = trackColor,
                                            startAngle = 0f,
                                            sweepAngle = 360f,
                                            useCenter = false,
                                            topLeft = topLeft,
                                            size = arcSize,
                                            style = arcStroke,
                                        )
                                        val frac = animatedFractionState.value.coerceIn(0f, 1f)
                                        val sweep = if (indeterminate) 110f else (frac * 360f).coerceAtLeast(if (frac > 0f) 14f else 0f)
                                        if (sweep > 0f) {
                                            drawArc(
                                                color = accentColor,
                                                startAngle = -90f,
                                                sweepAngle = sweep,
                                                useCenter = false,
                                                topLeft = topLeft,
                                                size = arcSize,
                                                style = arcStroke,
                                            )
                                        }
                                    }
                                },
                        )
                        RollingNumericText(
                            text = contextWindowRingCenterLabel(usage),
                            style = TrefoilType.meta.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (tone == ContextWindowTone.Critical) c.red else c.text,
                        )
                    }

                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        RollingNumericText(
                            text = if (maxShort != null) "$usedShort / $maxShort" else tr("$usedShort tokens", "$usedShort tokens"),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = if (popoverMode) 19.sp else 21.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = c.text,
                        )
                        val detailLine = buildString {
                            append(formatter.format(usage.usedTokens))
                            if (usage.maxTokens != null) {
                                append(" / ")
                                append(formatter.format(usage.maxTokens))
                            }
                            append(" tokens")
                            if (remainingShort != null) {
                                append(" · ")
                                append(tr("$remainingShort left", "剩余 $remainingShort"))
                            }
                        }
                        Text(
                            text = detailLine,
                            style = TrefoilType.meta.copy(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                            color = c.muted,
                        )
                    }
                }

                if (usage.usedPercentage != null) {
                    ContextProgressBar(
                        fraction = animatedFractionState.value.coerceIn(0f, 1f),
                        thresholdFraction = thresholdFraction,
                        trackColor = c.s2,
                        fillColor = accentColor,
                        tickColor = c.muted,
                    )
                }

                if (threshold != null && threshold > 0L) {
                    val thresholdShort = formatContextWindowTokens(threshold)
                    Text(
                        text = tr(
                            "Auto-compaction threshold: ~$thresholdShort tokens",
                            "自动压缩阈值：约 $thresholdShort tokens",
                        ),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                        color = c.muted,
                    )
                }
            }
        }

        // Subagent-list-style grouped token breakdown rows.
        val breakdown = buildList {
            usage.inputTokens?.let { add(Triple(c.accent, tr("Input tokens", "输入 Tokens"), formatter.format(it))) }
            usage.cachedInputTokens?.let { cached ->
                val cacheLabel = usage.inputTokens?.takeIf { it > 0L }?.let { totalIn ->
                    val hit = ((cached.toDouble() / totalIn.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
                    "${formatter.format(cached)} ($hit%)"
                } ?: formatter.format(cached)
                add(Triple(c.green, tr("Cached input", "缓存命中"), cacheLabel))
            }
            usage.outputTokens?.let { add(Triple(c.blue, tr("Output tokens", "输出 Tokens"), formatter.format(it))) }
            usage.reasoningOutputTokens?.takeIf { it > 0L }?.let {
                add(Triple(c.amber, tr("Reasoning output", "思考输出"), formatter.format(it)))
            }
            usage.remainingTokens?.let {
                add(Triple(c.muted, tr("Remaining window", "剩余可用容量"), formatter.format(it)))
            }
        }
        if (breakdown.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = c.s1,
                contentColor = c.text,
                border = BorderStroke(1.dp, c.line),
            ) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    breakdown.forEachIndexed { idx, (dotColor, label, value) ->
                        if (idx > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 32.dp, end = 14.dp),
                                thickness = 0.5.dp,
                                color = c.line.copy(alpha = 0.6f),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(7.dp)
                                        .background(dotColor, CircleShape),
                                )
                                Text(
                                    text = label,
                                    style = TrefoilType.meta.copy(fontSize = 13.sp),
                                    color = c.muted,
                                )
                            }
                            RollingNumericText(
                                text = value,
                                style = TrefoilType.meta.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = c.text,
                            )
                        }
                    }
                }
            }
        }

        FilledTonalButton(
            onClick = onCompact,
            enabled = canCompact,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = c.accentSoft,
                contentColor = c.accent,
                disabledContainerColor = c.s2,
                disabledContentColor = c.muted,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .tactileSpringPress(enabled = canCompact, pressedScale = 0.97f)
                .handPointer(canCompact)
                .testTag("context-window-compact-button"),
        ) {
            if (compacting) {
                Md3MorphingLoadingIndicator(
                    size = 15.dp,
                    color = c.accent,
                    animated = !animationsOff,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = tr("Compacting…", "正在压缩上下文…"),
                    style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                )
            } else {
                Text(
                    text = tr("Compact context (/compact)", "压缩上下文 (/compact)"),
                    style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                )
            }
        }
    }
}

@Composable
private fun ContextProgressBar(
    fraction: Float,
    thresholdFraction: Float?,
    trackColor: Color,
    fillColor: Color,
    tickColor: Color,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val barHeight = 6.dp.toPx()
        val topY = (size.height - barHeight) / 2f
        val radius = CornerRadius(barHeight / 2f, barHeight / 2f)
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, topY),
            size = Size(size.width, barHeight),
            cornerRadius = radius,
        )
        val fillWidth = (size.width * fraction.coerceIn(0f, 1f)).coerceAtLeast(if (fraction > 0f) barHeight else 0f)
        if (fillWidth > 0f) {
            drawRoundRect(
                color = fillColor,
                topLeft = Offset(0f, topY),
                size = Size(fillWidth, barHeight),
                cornerRadius = radius,
            )
        }
        if (thresholdFraction != null) {
            val tickX = size.width * thresholdFraction
            drawLine(
                color = tickColor,
                start = Offset(tickX, 0f),
                end = Offset(tickX, size.height),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}
