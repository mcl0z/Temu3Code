package com.tajchert.trefoil.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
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
        dampingRatio = 0.78f,
        stiffness = 460f,
    )

    /** Vertical disclosure and container expansion spring. */
    val SpatialIntSizeSpring: SpringSpec<IntSize> = spring(
        dampingRatio = 0.84f,
        stiffness = 440f,
    )

    /** Navigation & panel slide spring (damped, no dizzying overshoot). */
    val SpatialIntOffsetSpring: SpringSpec<IntOffset> = spring(
        dampingRatio = 0.88f,
        stiffness = 430f,
    )

    /** Gentle lift-and-settle spring for incoming messages and live pills. */
    val RevealSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.80f,
        stiffness = 430f,
    )

    /** Subtle scale spring for depth transitions. */
    val DepthScaleSpring: SpringSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 420f,
    )
}

/**
 * Pure GPU-layer tactile press micro-interaction: compresses smoothly on finger/pointer down
 * and springs back on release or scroll cancellation without consuming pointer events, so
 * clickable(), combinedClickable(), and scrollable ancestors remain 100% unaffected.
 */
internal fun Modifier.tactileSpringPress(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
): Modifier = composed {
    val animationsOff = rememberAnimationsOff()
    if (!enabled || animationsOff) return@composed this
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    this
        .pointerInput(enabled, pressedScale) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                scope.launch {
                    scale.animateTo(pressedScale, TfMotion.PressDownSpring)
                }
                waitForUpOrCancellation()
                scope.launch {
                    scale.animateTo(1f, TfMotion.TactileSpring)
                }
            }
        }
        .graphicsLayer {
            val s = scale.value
            scaleX = s
            scaleY = s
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

/**
 * Draws the shared spring-animated pill background behind the currently selected item in [state].
 * Snaps on first layout (no fly-in from x=0) and glides smoothly across subsequent tab changes.
 */
internal fun <K : Any> Modifier.slidingPillIndicator(
    state: SlidingPillIndicatorState<K>,
    selectedKey: K?,
    color: Color,
    pillHeight: Dp = 36.dp,
): Modifier = composed {
    val animationsOff = rememberAnimationsOff()
    val target = state.boundsFor(selectedKey)
    val hasTarget = target != null
    val rawLeft = target?.left ?: 0f
    val rawTop = target?.top ?: 0f
    val rawWidth = target?.width ?: 0f
    val rawHeight = target?.height ?: 0f

    val initialized = remember { booleanArrayOf(false) }
    val snap = animationsOff || !initialized[0]
    if (hasTarget && !initialized[0]) {
        initialized[0] = true
    }

    val leftState = animateFloatAsState(
        targetValue = rawLeft,
        animationSpec = if (snap) spring(stiffness = Spring.StiffnessHigh) else TfMotion.SpatialSpring,
        label = "slidingPillLeft",
    )
    val topState = animateFloatAsState(
        targetValue = rawTop,
        animationSpec = if (snap) spring(stiffness = Spring.StiffnessHigh) else TfMotion.SpatialSpring,
        label = "slidingPillTop",
    )
    val widthState = animateFloatAsState(
        targetValue = rawWidth,
        animationSpec = if (snap) spring(stiffness = Spring.StiffnessHigh) else TfMotion.SpatialSpring,
        label = "slidingPillWidth",
    )
    val heightState = animateFloatAsState(
        targetValue = rawHeight,
        animationSpec = if (snap) spring(stiffness = Spring.StiffnessHigh) else TfMotion.SpatialSpring,
        label = "slidingPillHeight",
    )
    val alphaState = animateFloatAsState(
        targetValue = if (hasTarget) 1f else 0f,
        animationSpec = if (animationsOff) spring(stiffness = Spring.StiffnessHigh) else TfMotion.RevealSpring,
        label = "slidingPillAlpha",
    )

    this.drawBehind {
        val width = widthState.value
        val measuredHeight = heightState.value
        val alpha = alphaState.value
        if (width <= 0.5f || measuredHeight <= 0.5f || alpha <= 0.01f) return@drawBehind
        // Material3 interactive Surfaces inflate touch targets to 48dp; centre the visible pill to its true height.
        val visibleHeight = minOf(measuredHeight, pillHeight.toPx())
        val topOffset = topState.value + (measuredHeight - visibleHeight) * 0.5f
        val corner = visibleHeight / 2f
        drawRoundRect(
            color = color.copy(alpha = color.alpha * alpha),
            topLeft = Offset(leftState.value, topOffset),
            size = Size(width, visibleHeight),
            cornerRadius = CornerRadius(corner, corner),
        )
    }
}
