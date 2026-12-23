package com.tajchert.trefoil.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.platform.platformIsReducedMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Shared Effect Atlas / MD3 Expressive spring motion specifications.
 * Tuned to feel brisk, tactile, and physically damped without noisy oscillation.
 */
internal object TfMotion {
    /** Fast press-down spec so taps register with zero perceived lag. */
    val PressDownSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.88f,
        stiffness = 1400f,
    )

    /** Playful yet disciplined rebound on pointer release. */
    val TactileSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.58f,
        stiffness = 780f,
    )

    /** Smooth spatial spring for sliding pill indicators, tabs, and position shifts. */
    val SpatialSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.82f,
        stiffness = 540f,
    )

    /** Vertical disclosure and container expansion spring. */
    val SpatialIntSizeSpring: SpringSpec<IntSize> = spring(
        dampingRatio = 0.88f,
        stiffness = 520f,
    )

    /** Navigation & panel slide spring (damped, no dizzying overshoot). */
    val SpatialIntOffsetSpring: SpringSpec<IntOffset> = spring(
        dampingRatio = 0.92f,
        stiffness = 580f,
    )

    /** Gentle lift-and-settle spring for incoming messages and live pills. */
    val RevealSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.82f,
        stiffness = 560f,
    )

    /** Subtle scale spring for depth transitions. */
    val DepthScaleSpring: SpringSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 560f,
    )

    /** Brisk Telegram-style modal sheet / side drawer spring. */
    val TelegramSheetSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.90f,
        stiffness = 560f,
    )

    /** Crisp Telegram-style list reordering placement spring. */
    val TelegramListPlacementSpring: SpringSpec<IntOffset> = spring(
        dampingRatio = 0.88f,
        stiffness = 500f,
        visibilityThreshold = IntOffset.VisibilityThreshold,
    )

    /** Tight Telegram-style outgoing message reveal spring. */
    val TelegramMessageRevealSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.80f,
        stiffness = 560f,
    )

    /** Smooth critically-damped spring for composer stage morphing (corners, padding, opacity). */
    val ComposerStageFloatSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.92f,
        stiffness = 500f,
    )

    /** Smooth critically-damped Dp spring for composer overhang & spacing transitions. */
    val ComposerStageDpSpring: SpringSpec<Dp> = spring(
        dampingRatio = 0.92f,
        stiffness = 500f,
        visibilityThreshold = Dp.VisibilityThreshold,
    )

    /** Smooth critically-damped size spring for composer toolbar & dock expand/collapse. */
    val ComposerStageSizeSpring: SpringSpec<IntSize> = spring(
        dampingRatio = 0.92f,
        stiffness = 480f,
        visibilityThreshold = IntSize.VisibilityThreshold,
    )

    /** M3 Expressive zero-overshoot Effects spring for brisk opacity and color transitions. */
    val EffectsFastSpring: SpringSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 1800f,
    )

    /** M3 Expressive zero-overshoot Effects spring for calm prose/surface fades. */
    val EffectsDefaultSpring: SpringSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 900f,
    )

    /** Official Material 3 Expressive Fast Spatial spring (`damping = 0.6`, `stiffness = 800`). */
    fun <T> md3eFastSpatial(): SpringSpec<T> = spring(dampingRatio = 0.6f, stiffness = 800f)

    /** Official Material 3 Expressive Default Spatial spring (`damping = 0.8`, `stiffness = 380`). */
    fun <T> md3eDefaultSpatial(): SpringSpec<T> = spring(dampingRatio = 0.8f, stiffness = 380f)

    /** Official Material 3 Expressive Fast Effects spring (`damping = 1.0`, `stiffness = 3800`, no overshoot). */
    fun <T> md3eFastEffects(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 3800f)

    /** Official Material 3 Expressive Default Effects spring (`damping = 1.0`, `stiffness = 1600`, no overshoot). */
    fun <T> md3eDefaultEffects(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 1600f)
}

/**
 * Pure GPU-layer tactile press micro-interaction implemented as a lightweight [Modifier.Node]:
 * - Zero `Modifier.composed` subcomposition overhead, zero eager `Animatable` allocation, and zero
 *   resident `graphicsLayer` at rest (`currentScale == 1f` places directly via `placeRelative(0, 0)`).
 * - Compresses smoothly on finger/pointer down and springs back on release or scroll cancellation
 *   without consuming pointer events, leaving `clickable()`, `combinedClickable()`, and scrollable
 *   ancestors 100% unaffected.
 */
internal fun Modifier.tactileSpringPress(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
): Modifier = if (!enabled || pressedScale == 1f) {
    this
} else {
    this.then(TactileSpringPressElement(enabled = true, pressedScale = pressedScale))
}

private data class TactileSpringPressElement(
    val enabled: Boolean,
    val pressedScale: Float,
) : ModifierNodeElement<TactileSpringPressNode>() {
    override fun create(): TactileSpringPressNode =
        TactileSpringPressNode(enabled = enabled, pressedScale = pressedScale)

    override fun update(node: TactileSpringPressNode) {
        node.update(enabled = enabled, pressedScale = pressedScale)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "tactileSpringPress"
        properties["enabled"] = enabled
        properties["pressedScale"] = pressedScale
    }
}

private class TactileSpringPressNode(
    private var enabled: Boolean,
    private var pressedScale: Float,
) : Modifier.Node(),
    PointerInputModifierNode,
    LayoutModifierNode,
    CompositionLocalConsumerModifierNode {

    private var pointerDown: Boolean = false
    private var scaleAnimatable: Animatable<Float, AnimationVector1D>? = null
    private var currentScale: Float by mutableFloatStateOf(1f)
    private var animJob: Job? = null

    fun update(enabled: Boolean, pressedScale: Float) {
        val disabledNow = this.enabled && !enabled
        this.enabled = enabled
        this.pressedScale = pressedScale
        if (disabledNow && (pointerDown || currentScale != 1f)) {
            pointerDown = false
            animateToScale(1f, TfMotion.TactileSpring)
        }
    }

    private fun isAnimationsOff(): Boolean =
        !isAttached ||
            platformIsReducedMotion() ||
            coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        val changes = pointerEvent.changes
        if (changes.isEmpty()) return
        when (pass) {
            PointerEventPass.Main -> {
                if (!pointerDown) {
                    if (!enabled || pressedScale == 1f || isAnimationsOff()) return
                    if (changes.all { !it.previousPressed && it.pressed }) {
                        pointerDown = true
                        animateToScale(pressedScale, TfMotion.PressDownSpring)
                    }
                } else {
                    val allUp = changes.all { !it.pressed }
                    val outOfBounds = !allUp && changes.any { change ->
                        change.pressed && (
                            change.position.x < 0f ||
                                change.position.x > bounds.width ||
                                change.position.y < 0f ||
                                change.position.y > bounds.height
                            )
                    }
                    if (allUp || outOfBounds) {
                        pointerDown = false
                        animateToScale(1f, TfMotion.TactileSpring)
                    }
                }
            }

            PointerEventPass.Final -> {
                if (pointerDown) {
                    val allUp = changes.all { !it.pressed }
                    val isInitialDownBatch = changes.all { !it.previousPressed && it.pressed }
                    val consumedByAncestor = !isInitialDownBatch && changes.any { it.isConsumed }
                    if (allUp || consumedByAncestor) {
                        pointerDown = false
                        animateToScale(1f, TfMotion.TactileSpring)
                    }
                }
            }

            PointerEventPass.Initial -> Unit
        }
    }

    override fun onCancelPointerInput() {
        if (pointerDown) {
            pointerDown = false
            animateToScale(1f, TfMotion.TactileSpring)
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val s = currentScale
            if (s == 1f) {
                placeable.placeRelative(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    scaleX = s
                    scaleY = s
                }
            }
        }
    }

    override fun onDetach() {
        pointerDown = false
        animJob?.cancel()
        animJob = null
        scaleAnimatable = null
        currentScale = 1f
    }

    private fun animateToScale(target: Float, spec: SpringSpec<Float>) {
        if (!isAttached || isAnimationsOff()) {
            animJob?.cancel()
            animJob = null
            scaleAnimatable = null
            currentScale = 1f
            return
        }
        val anim = scaleAnimatable ?: Animatable(currentScale).also { scaleAnimatable = it }
        animJob?.cancel()
        animJob = coroutineScope.launch {
            anim.animateTo(target, spec) {
                currentScale = value
            }
            currentScale = anim.value
        }
    }
}

/**
 * Holds relative bounds of pill items inside a horizontal strip so a single shared pill
 * background can glide smoothly with spring physics whenever the selected key changes.
 */
@Stable
internal class SlidingPillIndicatorState<K : Any> {
    private val boundsByKey = mutableStateMapOf<K, Rect>()

    fun record(key: K, rect: Rect) {
        if (boundsByKey[key] != rect) {
            boundsByKey[key] = rect
        }
    }

    fun boundsFor(key: K?): Rect? = if (key == null) null else boundsByKey[key]
}

@Composable
internal fun <K : Any> rememberSlidingPillIndicatorState(): SlidingPillIndicatorState<K> =
    remember { SlidingPillIndicatorState() }

/** Registers a chip's parent-relative bounds into [state]. */
internal fun <K : Any> Modifier.slidingPillItem(
    state: SlidingPillIndicatorState<K>,
    key: K,
): Modifier = this.onGloballyPositioned { coords ->
    state.record(key, coords.boundsInParent())
}

private val SlidingPillRectSpring: SpringSpec<Rect> = spring(
    dampingRatio = TfMotion.SpatialSpring.dampingRatio,
    stiffness = TfMotion.SpatialSpring.stiffness,
)

/**
 * Draws the shared spring-animated pill background behind the currently selected item in [state].
 * Uses a single [Rect] [Animatable] plus one alpha [Animatable] read exclusively inside
 * [drawBehind] so frames glide on the draw phase without recomposing the parent strip.
 */
internal fun <K : Any> Modifier.slidingPillIndicator(
    state: SlidingPillIndicatorState<K>,
    selectedKey: K?,
    color: Color,
    pillHeight: Dp = 36.dp,
): Modifier = composed {
    val animationsOff = rememberAnimationsOff()
    val target = state.boundsFor(selectedKey)
    val rectAnim = remember { Animatable<Rect, AnimationVector4D>(Rect.Zero, Rect.VectorConverter) }
    val alphaAnim = remember { Animatable(0f) }
    val initialized = remember { booleanArrayOf(false) }

    LaunchedEffect(target, animationsOff) {
        if (target == null) {
            if (animationsOff) {
                alphaAnim.snapTo(0f)
            } else {
                alphaAnim.animateTo(0f, TfMotion.RevealSpring)
            }
            return@LaunchedEffect
        }
        if (animationsOff || !initialized[0]) {
            initialized[0] = true
            rectAnim.snapTo(target)
        } else {
            rectAnim.animateTo(target, SlidingPillRectSpring)
        }
    }

    LaunchedEffect(target != null, animationsOff) {
        val targetAlpha = if (target != null) 1f else 0f
        if (animationsOff) {
            alphaAnim.snapTo(targetAlpha)
        } else {
            alphaAnim.animateTo(targetAlpha, TfMotion.RevealSpring)
        }
    }

    this.drawBehind {
        val rect = rectAnim.value
        val width = rect.width
        val measuredHeight = rect.height
        val alpha = alphaAnim.value
        if (width <= 0.5f || measuredHeight <= 0.5f || alpha <= 0.01f) return@drawBehind
        // Material3 interactive Surfaces inflate touch targets to 48dp; centre the visible pill to its true height.
        val visibleHeight = minOf(measuredHeight, pillHeight.toPx())
        val topOffset = rect.top + (measuredHeight - visibleHeight) * 0.5f
        val corner = visibleHeight / 2f
        drawRoundRect(
            color = color.copy(alpha = color.alpha * alpha),
            topLeft = Offset(rect.left, topOffset),
            size = Size(width, visibleHeight),
            cornerRadius = CornerRadius(corner, corner),
        )
    }
}

/**
 * One-shot GPU-layer entrance that lifts newly mounted live rows (thinking status, working header,
 * live tool groups) smoothly upward from below with a gentle fade-in.
 * Returns the receiver [Modifier] untouched with zero allocations when [enabled] is false.
 */
@Composable
internal fun Modifier.riseFromBottomEntrance(
    enabled: Boolean,
    offsetDp: Dp = 32.dp,
    durationMs: Int = 220,
    startScale: Float = 0.97f,
): Modifier {
    val active = remember { enabled }
    if (!active) return this
    val progress = remember { Animatable(0f) }
    val alpha = remember { Animatable(0f) }
    val offsetPx = with(LocalDensity.current) { offsetDp.toPx() }
    LaunchedEffect(Unit) {
        coroutineScope {
            launch {
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = TfMotion.RevealSpring,
                )
            }
            launch {
                alpha.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = durationMs, easing = ComposerEmphasizedDecelerate),
                )
            }
        }
    }
    return this.graphicsLayer {
        val p = progress.value
        translationY = (1f - p) * offsetPx
        if (startScale < 1f) {
            val s = startScale + (1f - startScale) * p
            scaleX = s
            scaleY = s
            transformOrigin = TransformOrigin(0.5f, 1f)
        }
        this.alpha = alpha.value
    }
}
