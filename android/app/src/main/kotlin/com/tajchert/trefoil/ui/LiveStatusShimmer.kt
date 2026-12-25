/* Live status shimmer and wipe transition for active timeline rows. */
package com.tajchert.trefoil.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** 常态流光循环周期（毫秒）。 */
internal const val LIVE_STATUS_SHIMMER_CYCLE_MS = 1_650

/** 状态切换扫光过渡时长（毫秒）：让流光清晰地从左向右划过并带出新状态，避免瞬间跳变。 */
internal const val LIVE_STATUS_WIPE_DURATION_MS = 680

/** 常态循环中光带实际扫过内容的占比，末尾留出短暂停歇以保持自然呼吸节奏。 */
private const val SHIMMER_ACTIVE_FRACTION = 0.80f

/** 活跃工作态行快照：包含展示文案、可选矢量图标，以及可选启动中供应商驱动标识（优先展示供应商 Logo）。 */
@Immutable
internal data class LiveStatusSnapshot(
    val label: String,
    val icon: ImageVector? = null,
    val providerDriver: String? = null,
)

/** 状态流光切换状态机：持有当前态、待擦除旧态、分类键与过渡代数。 */
@Immutable
internal data class LiveStatusTransitionState(
    val current: LiveStatusSnapshot,
    val previous: LiveStatusSnapshot? = null,
    val transitionKey: Any? = current,
    val wipeGeneration: Int = 0,
)

/**
 * 推进流光状态机：
 * - [animationsOff] 为 true 时直接切换至新态，不保留 [LiveStatusTransitionState.previous]；
 * - 若 [nextKey] 与当前 [LiveStatusTransitionState.transitionKey] 一致（例如计时器每秒跳字），
 *   仅刷新显示文案而不触发整行流光擦除；
 * - 否则保留旧快照并递增过渡代数以触发扫光过渡。
 */
internal fun advanceLiveStatusState(
    state: LiveStatusTransitionState,
    next: LiveStatusSnapshot,
    nextKey: Any? = next,
    animationsOff: Boolean = false,
): LiveStatusTransitionState {
    if (next == state.current && nextKey == state.transitionKey) return state
    if (animationsOff) {
        return LiveStatusTransitionState(
            current = next,
            previous = null,
            transitionKey = nextKey,
            wipeGeneration = state.wipeGeneration,
        )
    }
    if (nextKey == state.transitionKey) {
        return state.copy(current = next)
    }
    return LiveStatusTransitionState(
        current = next,
        previous = state.current,
        transitionKey = nextKey,
        wipeGeneration = state.wipeGeneration + 1,
    )
}

/** 仅当完成的代数仍与当前最新过渡一致时，才清空旧态并恢复常态流光。 */
internal fun completeLiveStatusWipe(
    state: LiveStatusTransitionState,
    finishedGeneration: Int,
): LiveStatusTransitionState =
    if (state.wipeGeneration == finishedGeneration && state.previous != null) {
        state.copy(previous = null)
    } else {
        state
    }

/**
 * 提取工作态标题的切换类别键：将所有 `"Working for …"` 归为同一类别，
 * 避免每秒数字递增误触发扫光重切；仅在 `"Working…"` 与 `"Working for …"` 切换时触发擦除。
 */
internal fun workingHeaderTransitionKey(label: String): String =
    if (label.startsWith("Working for ")) "working-for-timer" else label

internal fun shimmerBandWidthPx(contentWidthPx: Float, minBandWidthPx: Float): Float =
    maxOf(contentWidthPx * 0.42f, minBandWidthPx).coerceAtLeast(1f)

internal fun shimmerSweepCenterX(widthPx: Float, bandWidthPx: Float, progress: Float): Float {
    val clamped = progress.coerceIn(0f, 1f)
    val halfBand = bandWidthPx * 0.5f
    return -halfBand + (widthPx + bandWidthPx) * clamped
}

/**
 * 计算流光带当前中心 X；返回 `Float.NaN` 表示处于静默歇息期、尺寸无效或光带完全位于内容边界外。
 * 同时供 [graphicsLayer] 与 [drawWithCache] 在绘制阶段读取，保证动态切换 Offscreen 与 SrcAtop 严格同步。
 */
private fun resolveShimmerSweepProgress(
    widthPx: Float,
    bandWidthPx: Float,
    hasPrevious: Boolean,
    wipeProgress: Float,
    ambientProgress: Float,
): Float {
    if (widthPx <= 0f || bandWidthPx <= 1f) return Float.NaN
    val progress = if (hasPrevious) {
        wipeProgress
    } else {
        if (ambientProgress >= SHIMMER_ACTIVE_FRACTION) return Float.NaN
        (ambientProgress / SHIMMER_ACTIVE_FRACTION).coerceIn(0f, 1f)
    }
    val halfBand = bandWidthPx * 0.5f
    val centerX = shimmerSweepCenterX(widthPx, bandWidthPx, progress)
    return if (centerX + halfBand <= 0f || centerX - halfBand >= widthPx) Float.NaN else progress
}

private fun resolveShimmerOverlayCenterX(
    widthPx: Float,
    bandWidthPx: Float,
    hasPrevious: Boolean,
    wipeProgress: Float,
    ambientProgress: Float,
): Float {
    val progress = resolveShimmerSweepProgress(widthPx, bandWidthPx, hasPrevious, wipeProgress, ambientProgress)
    if (progress.isNaN()) return Float.NaN
    return shimmerSweepCenterX(widthPx, bandWidthPx, progress)
}

private fun canDirectDrawText(
    result: TextLayoutResult?,
    expectedLabel: String,
    baseColor: Color,
): Boolean = result != null &&
    baseColor != Color.Unspecified &&
    result.layoutInput.text.text == expectedLabel &&
    !result.hasVisualOverflow &&
    result.layoutInput.softWrap

internal fun defaultLiveShimmerHighlight(baseColor: Color, colors: TrefoilColors): Color =
    if (baseColor == colors.muted) (if (colors.isDark) Color.White else colors.text)
    else lerp(baseColor, Color.White, if (colors.isDark) 0.85f else 0.72f)

private class ShimmerSharedBounds {
    var widthPx: Float = 0f
}

private class LiveStatusStateHolder(var value: LiveStatusTransitionState)

private class ShimmerTextLayoutHolder {
    var result: TextLayoutResult? = null
    var label: String = ""
}

private fun hasAnyAsciiDigit(text: String): Boolean {
    for (i in 0 until text.length) {
        val ch = text[i]
        if (ch in '0'..'9') return true
    }
    return false
}

/** Optional shared ambient shimmer clock so multiple live rows share one InfiniteTransition. */
internal val LocalSharedLiveStatusShimmerProgress = staticCompositionLocalOf<State<Float>?> { null }

@Composable
internal fun rememberSharedLiveStatusShimmerProgress(active: Boolean): State<Float>? =
    if (active && !rememberAnimationsOff()) {
        rememberInfiniteTransition(label = "shared-live-status-shimmer").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = LIVE_STATUS_SHIMMER_CYCLE_MS, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "shared-live-status-shimmer-progress",
        )
    } else {
        null
    }

/** 纯文本流光组件，支持平滑常态流光与状态变更时的扫光擦除过渡。 */
@Composable
internal fun ShimmerWipeText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = WorkRowText,
    baseColor: Color = Tf.colors.muted,
    highlightColor: Color = defaultLiveShimmerHighlight(baseColor, Tf.colors),
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    enabled: Boolean = true,
    transitionKey: Any? = text,
    rollingNumbers: Boolean = false,
) {
    LiveStatusShimmerRow(
        snapshot = LiveStatusSnapshot(label = text),
        modifier = modifier,
        style = style,
        baseColor = baseColor,
        highlightColor = highlightColor,
        maxLines = maxLines,
        overflow = overflow,
        enabled = enabled,
        transitionKey = transitionKey,
        rollingNumbers = rollingNumbers,
    )
}

/**
 * 图标与文字一体化的状态流光行：
 * - 常态下以约 2000ms 周期从左向右循环扫过柔和流光；
 * - 状态切换时以约 460ms 扫光波前左侧绘制新状态、右侧绘制旧状态，并在离屏合成层用 SrcAtop 精准点亮笔画；
 * - [rememberAnimationsOff] 为 true 或 [enabled] 为 false 时降级为静态渲染，不挂无限动画。
 */
@Composable
internal fun LiveStatusShimmerRow(
    snapshot: LiveStatusSnapshot,
    modifier: Modifier = Modifier,
    style: TextStyle = WorkRowText,
    baseColor: Color = Tf.colors.muted,
    highlightColor: Color = defaultLiveShimmerHighlight(baseColor, Tf.colors),
    iconTint: Color = baseColor,
    iconSize: Dp = 16.dp,
    iconSpacing: Dp = 8.dp,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    enabled: Boolean = true,
    transitionKey: Any? = snapshot,
    rollingNumbers: Boolean = false,
    leading: (@Composable (LiveStatusSnapshot) -> Unit)? = null,
) {
    val animationsOff = rememberAnimationsOff()
    val animate = enabled && !animationsOff

    if (!animate) {
        LiveStatusRowContent(
            snapshot = snapshot,
            modifier = modifier,
            style = style,
            baseColor = baseColor,
            iconTint = iconTint,
            iconSize = iconSize,
            iconSpacing = iconSpacing,
            maxLines = maxLines,
            overflow = overflow,
            rollingNumbers = false,
            leading = leading,
        )
        return
    }

    val stateHolder = remember {
        LiveStatusStateHolder(
            LiveStatusTransitionState(
                current = snapshot,
                previous = null,
                transitionKey = transitionKey,
                wipeGeneration = 0,
            ),
        )
    }
    // Only incremented when a wipe finishes and clears `previous`, avoiding double recomposition on 1Hz timer ticks.
    var wipeFinishedVersion by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION")
    wipeFinishedVersion
    val effectiveState = advanceLiveStatusState(
        state = stateHolder.value,
        next = snapshot,
        nextKey = transitionKey,
        animationsOff = false,
    )
    stateHolder.value = effectiveState

    val wipeAnim = remember { Animatable(1f) }
    val startedGenerationState = remember { mutableIntStateOf(0) }
    LaunchedEffect(effectiveState.wipeGeneration) {
        val gen = effectiveState.wipeGeneration
        if (gen == 0 || effectiveState.previous == null) {
            startedGenerationState.intValue = gen
            wipeAnim.snapTo(1f)
            return@LaunchedEffect
        }
        wipeAnim.snapTo(0f)
        startedGenerationState.intValue = gen
        wipeAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = LIVE_STATUS_WIPE_DURATION_MS, easing = LinearEasing),
        )
        val completed = completeLiveStatusWipe(stateHolder.value, gen)
        if (completed != stateHolder.value) {
            stateHolder.value = completed
            wipeFinishedVersion++
        }
    }

    val sharedAmbient = LocalSharedLiveStatusShimmerProgress.current
    val ambientProgressState: State<Float> = sharedAmbient ?: rememberInfiniteTransition(label = "live-status-shimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = LIVE_STATUS_SHIMMER_CYCLE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "live-status-shimmer-progress",
    )

    val activePrevious = effectiveState.previous
    val hasPrevious = activePrevious != null
    val wipeGeneration = effectiveState.wipeGeneration
    val sharedBounds = remember { ShimmerSharedBounds() }
    val effectiveBaseColor = if (baseColor != Color.Unspecified) baseColor else style.color
    val brushCache = remember(effectiveBaseColor, highlightColor) {
        ShimmerBrushCache(
            colorStops = buildShimmerColorStops(highlightColor),
            directColorStops = if (effectiveBaseColor != Color.Unspecified) {
                buildDirectShimmerColorStops(effectiveBaseColor, highlightColor)
            } else {
                null
            },
        )
    }
    val useDirectTextShimmer = !hasPrevious &&
        leading == null &&
        effectiveState.current.icon == null &&
        (!rollingNumbers || maxLines != 1 || !hasAnyAsciiDigit(effectiveState.current.label))
    if (useDirectTextShimmer) {
        val layoutHolder = remember { ShimmerTextLayoutHolder() }
        val currentLabel = effectiveState.current.label
        Text(
            text = currentLabel,
            modifier = modifier
                .graphicsLayer {
                    val result = layoutHolder.result
                    val canDirect = layoutHolder.label == currentLabel &&
                        canDirectDrawText(result, currentLabel, effectiveBaseColor)
                    if (canDirect || result == null) {
                        compositingStrategy = CompositingStrategy.Auto
                    } else {
                        val band = shimmerBandWidthPx(size.width, 72.dp.toPx())
                        val centerX = resolveShimmerOverlayCenterX(
                            widthPx = size.width,
                            bandWidthPx = band,
                            hasPrevious = false,
                            wipeProgress = 0f,
                            ambientProgress = ambientProgressState.value,
                        )
                        compositingStrategy = if (!centerX.isNaN()) {
                            CompositingStrategy.Offscreen
                        } else {
                            CompositingStrategy.Auto
                        }
                    }
                }
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val minBandWidthPx = 72.dp.toPx()
                    val band = shimmerBandWidthPx(w, minBandWidthPx)
                    onDrawWithContent {
                        val result = layoutHolder.result
                        val hasCurrentResult = result != null && layoutHolder.label == currentLabel
                        if (!hasCurrentResult) {
                            drawContent()
                            return@onDrawWithContent
                        }
                        val sweepProgress = resolveShimmerSweepProgress(
                            widthPx = w,
                            bandWidthPx = band,
                            hasPrevious = false,
                            wipeProgress = 0f,
                            ambientProgress = ambientProgressState.value,
                        )
                        if (sweepProgress.isNaN()) {
                            drawContent()
                            return@onDrawWithContent
                        }
                        if (canDirectDrawText(result, currentLabel, effectiveBaseColor)) {
                            val directBrush = brushCache.getOrCreateDirectBucket(w, band, h, sweepProgress)
                            if (directBrush != null) {
                                // Single-pass drawText with TileMode.Clamp eliminates double-AA thickening and alpha bleed.
                                drawText(textLayoutResult = result!!, brush = directBrush)
                            } else {
                                drawContent()
                            }
                        } else {
                            // Overflowing / non-softWrap text falls back cleanly to Offscreen + SrcAtop.
                            drawContent()
                            val centerX = shimmerSweepCenterX(w, band, sweepProgress)
                            val overlayBrush = brushCache.getOrCreate(band, h)
                            if (overlayBrush != null) {
                                translate(left = centerX) {
                                    drawRect(
                                        brush = overlayBrush,
                                        topLeft = Offset(-centerX, 0f),
                                        size = size,
                                        blendMode = BlendMode.SrcAtop,
                                    )
                                }
                            }
                        }
                    }
                },
            style = style,
            color = baseColor,
            maxLines = maxLines,
            overflow = overflow,
            onTextLayout = { result ->
                layoutHolder.result = result
                layoutHolder.label = currentLabel
            },
        )
        return
    }
    val readWipeProgress: () -> Float = {
        if (hasPrevious && startedGenerationState.intValue != wipeGeneration) 0f else wipeAnim.value
    }

    Layout(
        content = {
            if (activePrevious != null) {
                // 旧状态仅做视觉过渡残影，屏蔽语义避免重复播报或干扰文本断言
                Box(
                    Modifier
                        .clearAndSetSemantics {}
                        .drawWithCache {
                            val minBandWidthPx = 72.dp.toPx()
                            onDrawWithContent {
                                val totalW = sharedBounds.widthPx
                                val band = shimmerBandWidthPx(totalW, minBandWidthPx)
                                val sweepX = shimmerSweepCenterX(totalW, band, readWipeProgress())
                                if (sweepX < totalW) {
                                    clipRect(left = sweepX.coerceIn(0f, size.width)) {
                                        this@onDrawWithContent.drawContent()
                                    }
                                }
                            }
                        },
                ) {
                    LiveStatusRowContent(
                        snapshot = activePrevious,
                        style = style,
                        baseColor = baseColor,
                        iconTint = iconTint,
                        iconSize = iconSize,
                        iconSpacing = iconSpacing,
                        maxLines = maxLines,
                        overflow = overflow,
                        rollingNumbers = false,
                        leading = leading,
                    )
                }
            }
            Box(
                Modifier.drawWithCache {
                    val minBandWidthPx = 72.dp.toPx()
                    onDrawWithContent {
                        if (hasPrevious) {
                            val totalW = sharedBounds.widthPx
                            val band = shimmerBandWidthPx(totalW, minBandWidthPx)
                            val sweepX = shimmerSweepCenterX(totalW, band, readWipeProgress())
                            if (sweepX > 0f) {
                                clipRect(right = sweepX.coerceIn(0f, size.width)) {
                                    this@onDrawWithContent.drawContent()
                                }
                            }
                        } else {
                            drawContent()
                        }
                    }
                },
            ) {
                LiveStatusRowContent(
                    snapshot = effectiveState.current,
                    style = style,
                    baseColor = baseColor,
                    iconTint = iconTint,
                    iconSize = iconSize,
                    iconSpacing = iconSpacing,
                    maxLines = maxLines,
                    overflow = overflow,
                    rollingNumbers = rollingNumbers,
                    leading = leading,
                )
            }
        },
        modifier = modifier
            .graphicsLayer {
                val band = shimmerBandWidthPx(size.width, 72.dp.toPx())
                val centerX = resolveShimmerOverlayCenterX(
                    widthPx = size.width,
                    bandWidthPx = band,
                    hasPrevious = hasPrevious,
                    wipeProgress = if (hasPrevious) readWipeProgress() else 0f,
                    ambientProgress = if (hasPrevious) 0f else ambientProgressState.value,
                )
                compositingStrategy = if (!centerX.isNaN()) {
                    CompositingStrategy.Offscreen
                } else {
                    CompositingStrategy.Auto
                }
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                val minBandWidthPx = 72.dp.toPx()
                val band = shimmerBandWidthPx(w, minBandWidthPx)
                onDrawWithContent {
                    drawContent()
                    val centerX = resolveShimmerOverlayCenterX(
                        widthPx = w,
                        bandWidthPx = band,
                        hasPrevious = hasPrevious,
                        wipeProgress = if (hasPrevious) readWipeProgress() else 0f,
                        ambientProgress = if (hasPrevious) 0f else ambientProgressState.value,
                    )
                    if (centerX.isNaN()) return@onDrawWithContent
                    val brush = brushCache.getOrCreate(band, h)
                    if (brush != null) {
                        translate(left = centerX) {
                            drawRect(
                                brush = brush,
                                topLeft = Offset(-centerX, 0f),
                                size = size,
                                blendMode = BlendMode.SrcAtop,
                            )
                        }
                    }
                }
            },
    ) { measurables, constraints ->
        val prevIndex = if (activePrevious != null && measurables.size > 1) 0 else -1
        val currIndex = if (prevIndex == 0) 1 else 0
        val currPlaceable = measurables[currIndex].measure(constraints)
        val prevPlaceable = if (prevIndex >= 0) measurables[prevIndex].measure(constraints) else null
        val width = maxOf(currPlaceable.width, prevPlaceable?.width ?: 0)
            .coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = maxOf(currPlaceable.height, prevPlaceable?.height ?: 0)
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        sharedBounds.widthPx = width.toFloat()
        layout(width, height) {
            prevPlaceable?.placeRelative(0, (height - prevPlaceable.height) / 2)
            currPlaceable.placeRelative(0, (height - currPlaceable.height) / 2)
        }
    }
}

@Composable
private fun LiveStatusRowContent(
    snapshot: LiveStatusSnapshot,
    modifier: Modifier = Modifier,
    style: TextStyle,
    baseColor: Color,
    iconTint: Color,
    iconSize: Dp,
    iconSpacing: Dp,
    maxLines: Int,
    overflow: TextOverflow,
    rollingNumbers: Boolean = false,
    leading: (@Composable (LiveStatusSnapshot) -> Unit)?,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(iconSpacing),
    ) {
        if (leading != null) {
            leading(snapshot)
        } else if (snapshot.icon != null) {
            Icon(snapshot.icon, null, Modifier.size(iconSize), tint = iconTint)
        }
        if (rollingNumbers && maxLines == 1) {
            RollingNumericText(
                text = snapshot.label,
                style = style,
                color = baseColor,
                overflow = overflow,
                allowTrailingEllipsis = true,
            )
        } else {
            Text(
                text = snapshot.label,
                style = style,
                color = baseColor,
                maxLines = maxLines,
                overflow = overflow,
            )
        }
    }
}

private fun buildShimmerColorStops(highlightColor: Color): Array<Pair<Float, Color>> {
    val peakAlpha = highlightColor.alpha
    return arrayOf(
        0.00f to highlightColor.copy(alpha = 0f),
        0.16f to highlightColor.copy(alpha = peakAlpha * 0.22f),
        0.34f to highlightColor.copy(alpha = peakAlpha * 0.78f),
        0.50f to highlightColor.copy(alpha = peakAlpha),
        0.66f to highlightColor.copy(alpha = peakAlpha * 0.78f),
        0.84f to highlightColor.copy(alpha = peakAlpha * 0.22f),
        1.00f to highlightColor.copy(alpha = 0f),
    )
}

private const val DIRECT_SHIMMER_BUCKETS = 64

private fun buildDirectShimmerColorStops(baseColor: Color, highlightColor: Color): Array<Pair<Float, Color>> {
    val peakAlpha = highlightColor.alpha
    fun mix(factor: Float): Color =
        highlightColor.copy(alpha = (peakAlpha * factor).coerceIn(0f, 1f)).compositeOver(baseColor)
    return arrayOf(
        0.00f to baseColor,
        0.16f to mix(0.22f),
        0.34f to mix(0.78f),
        0.50f to mix(1.00f),
        0.66f to mix(0.78f),
        0.84f to mix(0.22f),
        1.00f to baseColor,
    )
}

private class ShimmerBrushCache(
    private val colorStops: Array<Pair<Float, Color>>,
    private val directColorStops: Array<Pair<Float, Color>>?,
) {
    private var lastBandWidthPx = Float.NaN
    private var lastContentHeightPx = Float.NaN
    private var lastBrush: Brush? = null
    private var directWidthPx = Float.NaN
    private var directBandWidthPx = Float.NaN
    private var directContentHeightPx = Float.NaN
    private val directBuckets = arrayOfNulls<Brush>(DIRECT_SHIMMER_BUCKETS)

    fun getOrCreate(
        bandWidthPx: Float,
        contentHeightPx: Float,
    ): Brush? {
        if (bandWidthPx <= 1f) return null
        val cached = lastBrush
        if (cached != null && bandWidthPx == lastBandWidthPx && contentHeightPx == lastContentHeightPx) {
            return cached
        }
        val halfBand = bandWidthPx * 0.5f
        val endY = contentHeightPx * 0.18f
        return Brush.linearGradient(
            *colorStops,
            start = Offset(-halfBand, 0f),
            end = Offset(halfBand, endY),
        ).also {
            lastBandWidthPx = bandWidthPx
            lastContentHeightPx = contentHeightPx
            lastBrush = it
        }
    }

    fun getOrCreateDirectBucket(
        widthPx: Float,
        bandWidthPx: Float,
        contentHeightPx: Float,
        sweepProgress: Float,
    ): Brush? {
        val stops = directColorStops ?: return null
        if (widthPx <= 0f || bandWidthPx <= 1f) return null
        if (widthPx != directWidthPx || bandWidthPx != directBandWidthPx || contentHeightPx != directContentHeightPx) {
            for (i in 0 until DIRECT_SHIMMER_BUCKETS) directBuckets[i] = null
            directWidthPx = widthPx
            directBandWidthPx = bandWidthPx
            directContentHeightPx = contentHeightPx
        }
        val clamped = sweepProgress.coerceIn(0f, 1f)
        val bucket = (clamped * (DIRECT_SHIMMER_BUCKETS - 1)).roundToInt().coerceIn(0, DIRECT_SHIMMER_BUCKETS - 1)
        directBuckets[bucket]?.let { return it }
        val quantizedProgress = bucket.toFloat() / (DIRECT_SHIMMER_BUCKETS - 1).toFloat()
        val centerX = shimmerSweepCenterX(widthPx, bandWidthPx, quantizedProgress)
        val halfBand = bandWidthPx * 0.5f
        val endY = contentHeightPx * 0.18f
        return Brush.linearGradient(
            *stops,
            start = Offset(centerX - halfBand, 0f),
            end = Offset(centerX + halfBand, endY),
            tileMode = TileMode.Clamp,
        ).also {
            directBuckets[bucket] = it
        }
    }
}
