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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.platform.platformIsReducedMotion
import kotlin.math.abs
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

private fun rectApproximatelyEqual(a: Rect?, b: Rect?): Boolean {
    if (a === b) return true
    if (a == null || b == null) return false
    return abs(a.left - b.left) <= 0.5f &&
        abs(a.top - b.top) <= 0.5f &&
        abs(a.right - b.right) <= 0.5f &&
        abs(a.bottom - b.bottom) <= 0.5f
}

/**
 * Holds relative bounds of pill items inside a horizontal strip so a single shared pill
 * background can glide smoothly with spring physics whenever the selected key changes.
 *
 * Uses a plain [HashMap] rather than Compose snapshot state so item positioning never
 * triggers a second composition pass on the parent strip; only meaningful changes to the
 * currently tracked key notify the attached [DrawModifierNode].
 */
@Stable
internal class SlidingPillIndicatorState<K : Any> {
    private class BoundsEntry(var rect: Rect, var owner: Any?)

    private val boundsByKey = HashMap<K, BoundsEntry>()
    private var trackedKey: K? = null
    private var listener: ((Rect?) -> Unit)? = null
    private var lastNotified: Rect? = null
    private var hasNotified: Boolean = false

    fun record(key: K, rect: Rect) {
        record(key, rect, owner = null)
    }

    internal fun record(key: K, rect: Rect, owner: Any?) {
        val existing = boundsByKey[key]
        val prev = existing?.rect
        if (existing != null) {
            existing.rect = rect
            existing.owner = owner
        } else {
            boundsByKey[key] = BoundsEntry(rect, owner)
        }
        if (key == trackedKey && !rectApproximatelyEqual(prev, rect)) {
            notifyIfChanged(rect)
        }
    }

    fun remove(key: K) {
        remove(key, owner = null)
    }

    internal fun remove(key: K, owner: Any?) {
        val existing = boundsByKey[key] ?: return
        if (owner != null && existing.owner !== owner) return
        boundsByKey.remove(key)
        if (key == trackedKey) {
            notifyIfChanged(null)
        }
    }

    fun boundsFor(key: K?): Rect? = if (key == null) null else boundsByKey[key]?.rect

    internal fun attach(selectedKey: K?, onTargetChanged: (Rect?) -> Unit) {
        trackedKey = selectedKey
        listener = onTargetChanged
        hasNotified = false
        lastNotified = null
        notifyIfChanged(boundsFor(selectedKey))
    }

    internal fun updateSelectedKey(selectedKey: K?) {
        if (trackedKey == selectedKey) return
        trackedKey = selectedKey
        notifyIfChanged(boundsFor(selectedKey))
    }

    internal fun detach(onTargetChanged: (Rect?) -> Unit) {
        if (listener === onTargetChanged) {
            listener = null
            trackedKey = null
            lastNotified = null
            hasNotified = false
        }
    }

    private fun notifyIfChanged(rect: Rect?) {
        if (hasNotified && rectApproximatelyEqual(lastNotified, rect)) return
        hasNotified = true
        lastNotified = rect
        listener?.invoke(rect)
    }
}

@Composable
internal fun <K : Any> rememberSlidingPillIndicatorState(): SlidingPillIndicatorState<K> =
    remember { SlidingPillIndicatorState() }

/** Registers a chip's parent-relative bounds into [state] and cleans up stale entries on detach. */
internal fun <K : Any> Modifier.slidingPillItem(
    state: SlidingPillIndicatorState<K>,
    key: K,
): Modifier = this.then(SlidingPillItemElement(state = state, key = key))

private data class SlidingPillItemElement<K : Any>(
    val state: SlidingPillIndicatorState<K>,
    val key: K,
) : ModifierNodeElement<SlidingPillItemNode<K>>() {
    override fun create(): SlidingPillItemNode<K> = SlidingPillItemNode(state = state, key = key)

    override fun update(node: SlidingPillItemNode<K>) {
        node.update(state = state, key = key)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "slidingPillItem"
        properties["key"] = key
    }
}

private class SlidingPillItemNode<K : Any>(
    private var state: SlidingPillIndicatorState<K>,
    private var key: K,
) : Modifier.Node(), GlobalPositionAwareModifierNode {
    private var lastCoordinates: LayoutCoordinates? = null

    fun update(state: SlidingPillIndicatorState<K>, key: K) {
        if (this.state !== state || this.key != key) {
            this.state.remove(this.key, owner = this)
            this.state = state
            this.key = key
            val coords = lastCoordinates
            if (isAttached && coords != null && coords.isAttached) {
                state.record(key, coords.boundsInParent(), owner = this)
            }
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        lastCoordinates = coordinates
        if (coordinates.isAttached) {
            state.record(key, coordinates.boundsInParent(), owner = this)
        }
    }

    override fun onDetach() {
        lastCoordinates = null
        state.remove(key, owner = this)
    }
}

private val SlidingPillRectSpring: SpringSpec<Rect> = spring(
    dampingRatio = TfMotion.SpatialSpring.dampingRatio,
    stiffness = TfMotion.SpatialSpring.stiffness,
)

/**
 * Draws the shared spring-animated pill background behind the currently selected item in [state].
 * Implemented as a [Modifier.Node] with a single [Rect] [Animatable] plus one alpha [Animatable]
 * read exclusively inside [ContentDrawScope.draw] so layout updates drive the draw phase directly
 * with zero extra composition pass or `LaunchedEffect` restarts.
 */
internal fun <K : Any> Modifier.slidingPillIndicator(
    state: SlidingPillIndicatorState<K>,
    selectedKey: K?,
    color: Color,
    pillHeight: Dp = 36.dp,
): Modifier = this.then(
    SlidingPillIndicatorElement(
        state = state,
        selectedKey = selectedKey,
        color = color,
        pillHeight = pillHeight,
    ),
)

private data class SlidingPillIndicatorElement<K : Any>(
    val state: SlidingPillIndicatorState<K>,
    val selectedKey: K?,
    val color: Color,
    val pillHeight: Dp,
) : ModifierNodeElement<SlidingPillIndicatorNode<K>>() {
    override fun create(): SlidingPillIndicatorNode<K> =
        SlidingPillIndicatorNode(
            state = state,
            selectedKey = selectedKey,
            color = color,
            pillHeight = pillHeight,
        )

    override fun update(node: SlidingPillIndicatorNode<K>) {
        node.update(
            state = state,
            selectedKey = selectedKey,
            color = color,
            pillHeight = pillHeight,
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "slidingPillIndicator"
        properties["selectedKey"] = selectedKey
        properties["color"] = color
        properties["pillHeight"] = pillHeight
    }
}

private class SlidingPillIndicatorNode<K : Any>(
    private var state: SlidingPillIndicatorState<K>,
    private var selectedKey: K?,
    private var color: Color,
    private var pillHeight: Dp,
) : Modifier.Node(),
    DrawModifierNode,
    CompositionLocalConsumerModifierNode {

    private val rectAnim = Animatable<Rect, AnimationVector4D>(Rect.Zero, Rect.VectorConverter)
    private val alphaAnim = Animatable(0f)
    private var initialized: Boolean = false
    private var initialSyncInProgress: Boolean = false
    private var pendingSnapRect: Rect? = null
    private var pendingSnapAlpha: Float? = null
    private var targetVisible: Boolean? = null
    private var rectJob: Job? = null
    private var alphaJob: Job? = null
    private val targetListener: (Rect?) -> Unit = { handleTargetChanged(it) }

    override fun onAttach() {
        targetVisible = null
        initialSyncInProgress = true
        try {
            state.attach(selectedKey, targetListener)
        } finally {
            initialSyncInProgress = false
        }
    }

    fun update(
        state: SlidingPillIndicatorState<K>,
        selectedKey: K?,
        color: Color,
        pillHeight: Dp,
    ) {
        if (this.state !== state) {
            this.state.detach(targetListener)
            this.state = state
            this.selectedKey = selectedKey
            if (isAttached) {
                initialSyncInProgress = true
                try {
                    state.attach(selectedKey, targetListener)
                } finally {
                    initialSyncInProgress = false
                }
            }
        } else if (this.selectedKey != selectedKey) {
            this.selectedKey = selectedKey
            if (isAttached) {
                state.updateSelectedKey(selectedKey)
            }
        }
        if (this.color != color || this.pillHeight != pillHeight) {
            this.color = color
            this.pillHeight = pillHeight
            invalidateDraw()
        }
    }

    override fun onDetach() {
        state.detach(targetListener)
        rectJob?.cancel()
        rectJob = null
        alphaJob?.cancel()
        alphaJob = null
        targetVisible = null
        initialized = false
        initialSyncInProgress = false
        pendingSnapRect = null
        pendingSnapAlpha = null
    }

    private fun isAnimationsOff(): Boolean =
        !isAttached ||
            platformIsReducedMotion() ||
            coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f

    private fun handleTargetChanged(target: Rect?) {
        if (!isAttached) return
        val validTarget = target?.takeIf { it.width > 0.5f && it.height > 0.5f }
        if (target != null && validTarget == null) return
        val animationsOff = isAnimationsOff()
        val visible = validTarget != null
        val targetAlpha = if (visible) 1f else 0f
        val snapAlpha = animationsOff || (visible && initialSyncInProgress)
        if (targetVisible != visible || (snapAlpha && (pendingSnapAlpha ?: alphaAnim.value) != targetAlpha)) {
            targetVisible = visible
            alphaJob?.cancel()
            if (snapAlpha) {
                pendingSnapAlpha = targetAlpha
                invalidateDraw()
                alphaJob = coroutineScope.launch {
                    alphaAnim.snapTo(targetAlpha)
                    if (pendingSnapAlpha == targetAlpha) pendingSnapAlpha = null
                }
            } else {
                pendingSnapAlpha = null
                alphaJob = coroutineScope.launch {
                    alphaAnim.animateTo(targetAlpha, TfMotion.RevealSpring)
                }
            }
        }
        if (validTarget == null) return
        rectJob?.cancel()
        if (animationsOff || !initialized) {
            initialized = true
            pendingSnapRect = validTarget
            invalidateDraw()
            rectJob = coroutineScope.launch {
                rectAnim.snapTo(validTarget)
                if (pendingSnapRect == validTarget) pendingSnapRect = null
            }
        } else {
            pendingSnapRect = null
            rectJob = coroutineScope.launch {
                rectAnim.animateTo(validTarget, SlidingPillRectSpring)
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val rect = pendingSnapRect ?: rectAnim.value
        val width = rect.width
        val measuredHeight = rect.height
        val alpha = pendingSnapAlpha ?: alphaAnim.value
        if (width > 0.5f && measuredHeight > 0.5f && alpha > 0.01f) {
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
        drawContent()
    }
}

/**
 * Bounded LRU set remembering timeline row keys whose one-shot entrance has already been shown
 * (or existed on initial thread mount), preventing `LazyColumn` scroll recycling from re-flashing
 * live rows from `alpha = 0` every time the reader scrolls up and back down.
 */
internal object ShownEntranceKeys {
    private const val MAX_ENTRIES = 512
    private val lock = Any()
    private val keys = LinkedHashSet<String>()

    fun has(key: String): Boolean = synchronized(lock) { key in keys }

    fun mark(key: String) {
        synchronized(lock) {
            if (key in keys) {
                keys.remove(key)
            } else if (keys.size >= MAX_ENTRIES) {
                val eldest = keys.iterator().next()
                keys.remove(eldest)
            }
            keys.add(key)
        }
    }
}

/**
 * Snapshot-free provider returning `false` on a conversation's initial cold-mount frame and `true`
 * on subsequent live updates, so pre-existing working headers / background cards paint steadily in
 * place when opening a thread instead of jumping upward on mount.
 */
internal val LocalConversationEntranceArmed = compositionLocalOf<(() -> Boolean)?> { null }

/**
 * One-shot GPU-layer entrance that lifts genuinely new live rows (thinking status, working header,
 * live tool groups) smoothly upward from below with a gentle fade-in.
 * Skips animation on initial thread mount and across `LazyColumn` scroll-recycle remounts when
 * [entranceKey] has already been seen.
 */
@Composable
internal fun Modifier.riseFromBottomEntrance(
    enabled: Boolean,
    offsetDp: Dp = 14.dp,
    durationMs: Int = 180,
    startScale: Float = 0.985f,
    entranceKey: String? = null,
): Modifier {
    val animationsOff = rememberAnimationsOff()
    val armedProvider = LocalConversationEntranceArmed.current
    val active = remember(entranceKey) {
        if (!enabled || animationsOff) {
            false
        } else {
            val armed = armedProvider?.invoke() ?: true
            if (!armed) {
                if (entranceKey != null) ShownEntranceKeys.mark(entranceKey)
                false
            } else if (entranceKey != null && ShownEntranceKeys.has(entranceKey)) {
                false
            } else {
                if (entranceKey != null) ShownEntranceKeys.mark(entranceKey)
                true
            }
        }
    }
    if (!active || animationsOff) return this
    var settled by remember(entranceKey) { mutableStateOf(false) }
    if (settled) return this
    val progress = remember(entranceKey) { Animatable(0f) }
    val alpha = remember(entranceKey) { Animatable(0.25f) }
    val offsetPx = with(LocalDensity.current) { offsetDp.toPx() }
    LaunchedEffect(entranceKey) {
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
        val offset = (1f - progress.value) * offsetPx
        if (abs(offset) <= 0.5f && alpha.value >= 0.999f) {
            settled = true
        } else {
            progress.snapTo(1f)
            alpha.snapTo(1f)
            settled = true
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
