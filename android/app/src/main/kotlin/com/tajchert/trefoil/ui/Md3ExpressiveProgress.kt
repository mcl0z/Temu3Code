package com.tajchert.trefoil.ui

import androidx.compose.animation.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Shape preset approximating Material 3 Expressive's morphing `LoadingIndicator` polygon sequence
 * (SoftBurst -> Cookie9 -> Pentagon -> Pill -> Sunny -> Cookie4 -> Oval).
 */
private data class Md3MorphShape(
    val lobes: Int,
    val amplitude: Float,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val phase: Float = 0f,
    val roundness: Float = 1f,
)

private val Md3ExpressiveShapes = listOf(
    Md3MorphShape(lobes = 10, amplitude = 0.13f, roundness = 0.92f),            // SoftBurst
    Md3MorphShape(lobes = 9, amplitude = 0.10f, roundness = 0.96f),             // Cookie9
    Md3MorphShape(lobes = 5, amplitude = 0.12f, phase = -PI.toFloat() / 2f),    // Rounded Pentagon
    Md3MorphShape(lobes = 2, amplitude = 0.04f, scaleX = 1.06f, scaleY = 0.72f),// Pill
    Md3MorphShape(lobes = 8, amplitude = 0.16f, roundness = 0.90f),             // Sunny
    Md3MorphShape(lobes = 4, amplitude = 0.17f, phase = PI.toFloat() / 4f),     // Cookie4 (Clover)
    Md3MorphShape(lobes = 2, amplitude = 0.02f, scaleX = 1.02f, scaleY = 0.84f),// Soft Oval
)

private const val MORPH_SAMPLES = 48
internal const val MD3_MORPH_STEP_MS = 650
internal val Md3MorphShapeCount: Int = Md3ExpressiveShapes.size

private val PrecomputedMd3Shapes: List<FloatArray> by lazy(LazyThreadSafetyMode.NONE) {
    val step = (2.0 * PI / MORPH_SAMPLES).toFloat()
    Md3ExpressiveShapes.map { shape ->
        FloatArray(MORPH_SAMPLES * 2).also { arr ->
            for (i in 0 until MORPH_SAMPLES) {
                val (x, y) = sampleMorphPoint(shape, i * step)
                arr[i * 2] = x
                arr[i * 2 + 1] = y
            }
        }
    }
}

private fun sampleMorphPoint(shape: Md3MorphShape, theta: Float): Pair<Float, Float> {
    val wave = cos(shape.lobes * (theta + shape.phase))
    // Soften inner valleys slightly so shapes feel plump like MD3 Expressive rounded polygons.
    val shapedWave = if (wave < 0f) wave * shape.roundness else wave
    val r = (1f - shape.amplitude) + shape.amplitude * shapedWave
    return (r * cos(theta) * shape.scaleX) to (r * sin(theta) * shape.scaleY)
}

/** Smooth spring-like overshoot curve used for MD3 Expressive shape transitions. */
private fun expressiveMorphEase(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    if (x <= 0f) return 0f
    if (x >= 1f) return 1f
    // Damped spring feel: brisk rise with subtle playful bounce settling cleanly at 1.0.
    val raw = 1f - exp(-7.0 * x).toFloat() * cos(10.2 * x).toFloat()
    val norm = 1f - exp(-7.0).toFloat() * cos(10.2).toFloat()
    return (raw / norm).coerceIn(0f, 1.08f)
}

private class MorphPathCache {
    var shapeIndex: Int = -1
    var morphProgress: Float = Float.NaN
    var canvasWidth: Float = Float.NaN
    var canvasHeight: Float = Float.NaN
}

private class MorphColorChangeTracker(val initialColor: Color) {
    var hadColorChange: Boolean = false
}

/**
 * Material 3 Expressive shape-morphing loading indicator.
 * Works identically on Android, Wear OS, and Compose Desktop with zero extra dependencies.
 */
@Composable
internal fun Md3MorphingLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    color: Color = Tf.colors.accent,
    animated: Boolean = true,
    sharedPhase: State<Float>? = null,
) {
    val animationsOff = !animated || rememberAnimationsOff()
    val colorTracker = remember { MorphColorChangeTracker(color) }
    val animateColor = !animationsOff && (colorTracker.hadColorChange || color != colorTracker.initialColor)
    SideEffect {
        if (color != colorTracker.initialColor) {
            colorTracker.hadColorChange = true
        }
    }
    val colorAnim = if (animateColor) {
        remember { Animatable(colorTracker.initialColor) }.also { anim ->
            LaunchedEffect(color) {
                anim.animateTo(color, animationSpec = tween(durationMillis = 220))
            }
        }
    } else {
        null
    }
    val shapeCount = Md3MorphShapeCount
    val effectiveSharedPhase = if (animationsOff) null else (sharedPhase ?: LocalSharedWorkingSpinnerAngle.current)
    val cycleState = if (animationsOff) {
        null
    } else {
        effectiveSharedPhase ?: rememberInfiniteTransition(label = "md3-morph").animateFloat(
            initialValue = 0f,
            targetValue = shapeCount.toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = MD3_MORPH_STEP_MS * shapeCount, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "md3-morph-phase",
        )
    }

    val precomputed = PrecomputedMd3Shapes
    val path = remember { Path() }
    val pathCache = remember { MorphPathCache() }
    val interpX = remember { FloatArray(MORPH_SAMPLES) }
    val interpY = remember { FloatArray(MORPH_SAMPLES) }

    Canvas(modifier.size(size)) {
        val rawPhase = cycleState?.value ?: 0f
        val phase = ((rawPhase % shapeCount) + shapeCount) % shapeCount
        val idx = phase.toInt().coerceIn(0, shapeCount - 1)
        val localFraction = (phase - idx).coerceIn(0f, 1f)
        // Morph briskly during the first 72% of each beat, then briefly showcase the settled shape.
        val morphProgress = expressiveMorphEase((localFraction / 0.72f).coerceIn(0f, 1f))

        val canvasWidth = this.size.width
        val canvasHeight = this.size.height
        val cx = canvasWidth / 2f
        val cy = canvasHeight / 2f

        if (pathCache.shapeIndex != idx ||
            pathCache.morphProgress != morphProgress ||
            pathCache.canvasWidth != canvasWidth ||
            pathCache.canvasHeight != canvasHeight
        ) {
            val nextIdx = (idx + 1) % shapeCount
            val from = precomputed[idx]
            val to = precomputed[nextIdx]
            val radius = this.size.minDimension * 0.45f

            for (i in 0 until MORPH_SAMPLES) {
                val fx = from[i * 2]
                val fy = from[i * 2 + 1]
                val tx = to[i * 2]
                val ty = to[i * 2 + 1]
                interpX[i] = cx + (fx + (tx - fx) * morphProgress) * radius
                interpY[i] = cy + (fy + (ty - fy) * morphProgress) * radius
            }

            path.reset()
            val last = MORPH_SAMPLES - 1
            path.moveTo((interpX[last] + interpX[0]) * 0.5f, (interpY[last] + interpY[0]) * 0.5f)
            for (i in 0 until MORPH_SAMPLES) {
                val next = (i + 1) % MORPH_SAMPLES
                val midX = (interpX[i] + interpX[next]) * 0.5f
                val midY = (interpY[i] + interpY[next]) * 0.5f
                path.quadraticTo(interpX[i], interpY[i], midX, midY)
            }
            path.close()

            pathCache.shapeIndex = idx
            pathCache.morphProgress = morphProgress
            pathCache.canvasWidth = canvasWidth
            pathCache.canvasHeight = canvasHeight
        }

        // Signature MD3 Expressive motion: stepped +90 deg quarter-turn per morph plus gentle continuous drift.
        val rotationDeg = if (animationsOff) 0f else (idx + morphProgress) * 90f + phase * (360f / shapeCount) * 0.4f
        rotate(degrees = rotationDeg, pivot = Offset(cx, cy)) {
            drawPath(path = path, color = colorAnim?.value ?: color)
        }
    }
}

/**
 * Material 3 Expressive pull-to-refresh indicator driven by native Material 3 [PullToRefreshState]:
 * springs into view in a circular container as the user pulls, then morphs in the active theme accent color.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Md3PullToRefreshIndicator(
    isRefreshing: Boolean,
    state: PullToRefreshState,
    modifier: Modifier = Modifier,
    threshold: Dp = PullToRefreshDefaults.PositionalThreshold,
) {
    val c = Tf.colors
    val density = LocalDensity.current
    val thresholdPx = with(density) { threshold.toPx() }
    val restingOffsetPx = with(density) { (-44).dp.toPx() }
    val refreshingOffsetPx = with(density) { 12.dp.toPx() }
    val show by remember(isRefreshing, state) {
        derivedStateOf { isRefreshing || state.distanceFraction > 0.01f }
    }
    if (!show) return
    Surface(
        modifier = modifier
            .size(42.dp)
            .graphicsLayer {
                val progress = if (isRefreshing) 1f else state.distanceFraction.coerceIn(0f, 1.35f)
                val scale = if (isRefreshing) 1f else (progress.coerceIn(0f, 1f) * 0.65f + 0.35f)
                this.translationY = if (isRefreshing) {
                    refreshingOffsetPx
                } else {
                    restingOffsetPx + (progress.coerceAtMost(1.25f) * thresholdPx)
                }
                this.scaleX = scale
                this.scaleY = scale
                this.alpha = if (isRefreshing) 1f else (progress * 1.4f).coerceIn(0f, 1f)
            },
        shape = CircleShape,
        color = if (c.isDark) c.s2 else c.sheet,
        contentColor = c.accent,
        border = BorderStroke(1.dp, c.line.copy(alpha = 0.7f)),
        shadowElevation = 4.dp,
        tonalElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Md3MorphingLoadingIndicator(
                size = 24.dp,
                color = c.accent,
                animated = isRefreshing,
            )
        }
    }
}

/**
 * Material 3 Expressive contained morphing loading indicator (soft circular container + morphing indicator),
 * ideal for empty-state syncing placeholders on Phone, Desktop, and Watch.
 */
@Composable
internal fun Md3ContainedLoadingIndicator(
    modifier: Modifier = Modifier,
    containerSize: Dp = 44.dp,
    indicatorSize: Dp = 26.dp,
    containerColor: Color = Tf.colors.accent.copy(alpha = 0.14f),
    indicatorColor: Color = Tf.colors.accent,
) {
    Box(
        modifier = modifier
            .size(containerSize)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Md3MorphingLoadingIndicator(size = indicatorSize, color = indicatorColor)
    }
}

/**
 * Material 3 Expressive wavy indeterminate linear progress bar.
 * Draws a continuously flowing sinusoidal wave segment sliding across a subtle rounded track.
 */
@Composable
internal fun Md3WavyLinearProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = Tf.colors.accent,
    trackColor: Color = Tf.colors.s2,
    height: Dp = 6.dp,
    wavelength: Dp = 18.dp,
    strokeWidth: Dp = 2.4.dp,
) {
    val animationsOff = rememberAnimationsOff()
    val transition = if (animationsOff) null else rememberInfiniteTransition(label = "md3-wavy-linear")
    val waveShift = transition?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "md3-wave-shift",
    )
    val sweepProgress = transition?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1550, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "md3-wave-sweep",
    )
    val cachedWavePath = remember { Path() }

    Spacer(
        modifier
            .fillMaxWidth()
            .height(height)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val cy = h / 2f
                val strokePx = strokeWidth.toPx().coerceAtLeast(1.5f)
                val halfStroke = strokePx / 2f
                val maxX = (w - halfStroke).coerceAtLeast(halfStroke)
                val trackStrokePx = strokePx * 0.72f
                val amp = ((h - strokePx) * 0.42f).coerceAtLeast(0.8f)
                val wlPx = wavelength.toPx().coerceAtLeast(8f)
                val stepPx = maxOf(3f, wlPx / 10f)
                val freq = (2.0 * PI).toFloat() / wlPx
                val waveStroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                // Pre-build a single static sine path spanning [-wavelength, width + wavelength] so each frame does zero sin() or Path work.
                cachedWavePath.reset()
                if (w > 0f && h > 0f) {
                    val pathStart = -wlPx - halfStroke
                    val pathEnd = w + wlPx + halfStroke
                    var x = pathStart
                    var first = true
                    while (x <= pathEnd) {
                        val y = cy + sin(x * freq) * amp
                        if (first) {
                            cachedWavePath.moveTo(x, y)
                            first = false
                        } else {
                            cachedWavePath.lineTo(x, y)
                        }
                        x += stepPx
                    }
                    cachedWavePath.lineTo(pathEnd, cy + sin(pathEnd * freq) * amp)
                }
                onDrawBehind {
                    if (w <= 0f || h <= 0f) return@onDrawBehind

                    // Subtle rounded track
                    drawLine(
                        color = trackColor,
                        start = Offset(halfStroke, cy),
                        end = Offset(maxX, cy),
                        strokeWidth = trackStrokePx,
                        cap = StrokeCap.Round,
                    )

                    val p = sweepProgress?.value ?: 0.35f
                    val phaseFraction = waveShift?.value ?: 0f
                    val shift = phaseFraction * wlPx

                    // Smooth indeterminate head/tail sweep (expressive stretch & compress)
                    val head = if (animationsOff) 0.75f else (p * 1.45f).coerceIn(0f, 1f)
                    val tail = if (animationsOff) 0.25f else ((p - 0.34f) * 1.52f).coerceIn(0f, 1f)
                    val startX = (tail * w).coerceIn(halfStroke, maxX)
                    val endX = (head * w).coerceIn(startX, maxX)

                    if (endX - startX > 2f) {
                        clipRect(
                            left = (startX - halfStroke).coerceAtLeast(0f),
                            top = 0f,
                            right = (endX + halfStroke).coerceAtMost(w),
                            bottom = h,
                        ) {
                            translate(left = shift) {
                                drawPath(
                                    path = cachedWavePath,
                                    color = color,
                                    style = waveStroke,
                                )
                            }
                        }
                    }
                }
            },
    )
}
