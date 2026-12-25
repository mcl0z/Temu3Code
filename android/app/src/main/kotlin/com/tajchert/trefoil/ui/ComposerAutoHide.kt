package com.tajchert.trefoil.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Material 3 emphasized curves shared by composer collapse/expand and floating pill motions. */
internal val ComposerEmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
internal val ComposerEmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

/** Distance the user must scroll upward into history before the composer auto-collapses. */
internal val COMPOSER_AUTO_HIDE_COLLAPSE_DP = 36.dp

/** Distance the user must scroll downward toward newer messages before the composer auto-expands. */
internal val COMPOSER_AUTO_HIDE_EXPAND_DP = 28.dp

/** Scroll-driven visibility state for the conversation composer. */
internal data class ComposerAutoHideState(
    val collapsed: Boolean = false,
    val accumulatedDeltaPx: Float = 0f,
)

/** Entrance animation style for newly appended timeline messages. */
internal enum class MessageEntranceStyle { UserSend, AssistantReply }

/**
 * Auto-hiding is only offered when there is scrollable history and no active blocking prompt or queue
 * that needs the user's immediate attention at the bottom of the screen.
 */
internal fun canAutoHideComposer(
    isDraft: Boolean,
    hasEntries: Boolean,
    hasRequests: Boolean,
    hasQueued: Boolean,
    waiting: Boolean,
    readOnly: Boolean,
    handoffClosesComposer: Boolean,
): Boolean = !isDraft && hasEntries && !hasRequests && !hasQueued && !waiting && !readOnly && !handoffClosesComposer

/**
 * Pure state transition driven by vertical scroll deltas from user input:
 * - Positive [consumedY] means the user dragged down to scroll upward into older history.
 * - Negative [totalDownwardY] (consumed + overscroll) means the user dragged up to scroll back toward newer messages.
 */
internal fun stepComposerAutoHide(
    state: ComposerAutoHideState,
    consumedY: Float,
    totalDownwardY: Float,
    collapseThresholdPx: Float,
    expandThresholdPx: Float,
    canCollapse: Boolean,
): ComposerAutoHideState {
    if (!canCollapse) return ComposerAutoHideState(collapsed = false, accumulatedDeltaPx = 0f)
    val delta = when {
        consumedY > 0f -> consumedY
        totalDownwardY < 0f -> totalDownwardY
        else -> return state
    }
    val accumulated = if ((state.accumulatedDeltaPx > 0f) == (delta > 0f)) state.accumulatedDeltaPx + delta else delta
    return when {
        !state.collapsed && accumulated >= collapseThresholdPx -> ComposerAutoHideState(collapsed = true, accumulatedDeltaPx = 0f)
        state.collapsed && accumulated <= -expandThresholdPx -> ComposerAutoHideState(collapsed = false, accumulatedDeltaPx = 0f)
        else -> state.copy(accumulatedDeltaPx = accumulated)
    }
}

/**
 * Scroll-driven auto-hide holder that keeps [accumulatedDeltaPx] off Compose's Snapshot state so
 * every scroll frame updates a plain float field; only an actual flip of [collapsed] triggers
 * recomposition of subscribers.
 */
@Stable
internal class ComposerAutoHideController(initialCollapsed: Boolean = false) {
    var collapsed: Boolean by mutableStateOf(initialCollapsed)
        private set

    internal var accumulatedDeltaPx: Float = 0f
        private set

    fun reset() {
        accumulatedDeltaPx = 0f
        if (collapsed) collapsed = false
    }

    fun step(
        consumedY: Float,
        totalDownwardY: Float,
        collapseThresholdPx: Float,
        expandThresholdPx: Float,
        canCollapse: Boolean,
    ) {
        val current = ComposerAutoHideState(collapsed = collapsed, accumulatedDeltaPx = accumulatedDeltaPx)
        val next = stepComposerAutoHide(
            state = current,
            consumedY = consumedY,
            totalDownwardY = totalDownwardY,
            collapseThresholdPx = collapseThresholdPx,
            expandThresholdPx = expandThresholdPx,
            canCollapse = canCollapse,
        )
        accumulatedDeltaPx = next.accumulatedDeltaPx
        if (next.collapsed != collapsed) {
            collapsed = next.collapsed
        }
    }
}

/**
 * Observes user scroll gestures on the conversation list without consuming any scroll offset.
 * Programmatic scrolls (pagination anchor restores, auto-follow, keyboard resizes) are ignored.
 */
internal class ComposerAutoHideConnection(
    private val collapseThresholdPx: Float,
    private val expandThresholdPx: Float,
    private val canCollapse: () -> Boolean,
    private val controller: ComposerAutoHideController,
) : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        controller.step(
            consumedY = consumed.y,
            totalDownwardY = consumed.y + available.y,
            collapseThresholdPx = collapseThresholdPx,
            expandThresholdPx = expandThresholdPx,
            canCollapse = canCollapse(),
        )
        return Offset.Zero
    }
}

/**
 * Returns keys and entrance styles for newly appended messages near the tail of [entries].
 * Initial thread loads and prepended earlier history are excluded.
 */
internal fun newlyAppendedMessageStyles(
    previousKeys: Set<String>,
    entries: List<ConversationEntry>,
    hadInitialSnapshot: Boolean,
    expectingSend: Boolean,
): Map<String, MessageEntranceStyle> {
    if (!hadInitialSnapshot && !expectingSend) return emptyMap()
    if (entries.isEmpty()) return emptyMap()
    val tailStart = (entries.size - 2).coerceAtLeast(0)
    return buildMap {
        for (i in tailStart until entries.size) {
            val entry = entries[i]
            if (entry is ConversationEntry.Message && entry.key !in previousKeys) {
                when (entry.message.role) {
                    "user" -> put(entry.key, MessageEntranceStyle.UserSend)
                    "assistant" -> if (hadInitialSnapshot) put(entry.key, MessageEntranceStyle.AssistantReply)
                }
            }
        }
    }
}

/** Convenience helper returning newly appended user-message keys. */
internal fun newlySentUserMessageKeys(
    previousKeys: Set<String>,
    entries: List<ConversationEntry>,
    hadInitialSnapshot: Boolean,
    expectingSend: Boolean,
): Set<String> = newlyAppendedMessageStyles(previousKeys, entries, hadInitialSnapshot, expectingSend)
    .filterValues { it == MessageEntranceStyle.UserSend }
    .keys

private val USER_SEND_FALLBACK_OFFSET_Y_DP = 76.dp
private val USER_SEND_MIN_OFFSET_Y_DP = 52.dp
private val USER_SEND_MAX_OFFSET_Y_DP = 460.dp
private val USER_SEND_FALLBACK_OFFSET_X_DP = (-96).dp
private val USER_SEND_MIN_OFFSET_X_DP = (-360).dp
private val USER_SEND_MAX_OFFSET_X_DP = (-16).dp
private const val USER_SEND_START_SCALE = 0.90f
private const val USER_SEND_START_ALPHA = 0.82f
private const val USER_SEND_FADE_MS = 75
private val ASSISTANT_REPLY_OFFSET_Y_DP = 34.dp
private const val ASSISTANT_REPLY_DURATION_MS = 240

/**
 * Snapshot-free coordinate holder tracking the live composer input text start X and surface top Y
 * in root coordinates so a freshly sent user bubble launches straight out of the composer's text
 * field along a Claude-style 2D spring arc without triggering any recompositions on layout passes.
 */
@Stable
internal class ComposerLaunchBoundsHolder {
    var textStartLeftInRootPx: Float = Float.NaN
    var composerTopInRootPx: Float = Float.NaN

    val hasValidBounds: Boolean
        get() = !textStartLeftInRootPx.isNaN() && !composerTopInRootPx.isNaN() && composerTopInRootPx > 0f
}

internal val LocalComposerLaunchBounds = compositionLocalOf<ComposerLaunchBoundsHolder?> { null }

/**
 * GPU-layer entrance for freshly appended timeline messages:
 * - [MessageEntranceStyle.UserSend]: Claude-style 2D decoupled spring launch from the composer's
 *   left text-entry origin upward and rightward into the settled user bubble slot (fast vertical
 *   lift + slightly softer horizontal settle producing a natural parabolic trajectory), supporting
 *   seamless mid-flight handoff via [initialProgress] when an optimistic bubble swaps to server ACK.
 * - [MessageEntranceStyle.AssistantReply]: calm lift and fade-in as the assistant begins replying.
 */
@Composable
internal fun SentMessageReveal(
    style: MessageEntranceStyle?,
    reducedMotion: Boolean,
    onRevealed: (() -> Unit)? = null,
    initialProgress: Float = 0f,
    onProgressChanged: ((Float) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (style == null || reducedMotion) {
        if (style != null && onRevealed != null) {
            SideEffect { onRevealed() }
        }
        content()
        return
    }
    val latestOnRevealed by rememberUpdatedState(onRevealed)
    val latestOnProgress by rememberUpdatedState(onProgressChanged)
    val launchBounds = LocalComposerLaunchBounds.current
    val density = LocalDensity.current
    val fallbackOffsetY = with(density) { USER_SEND_FALLBACK_OFFSET_Y_DP.toPx() }
    val minOffsetY = with(density) { USER_SEND_MIN_OFFSET_Y_DP.toPx() }
    val maxOffsetY = with(density) { USER_SEND_MAX_OFFSET_Y_DP.toPx() }
    val fallbackOffsetX = with(density) { USER_SEND_FALLBACK_OFFSET_X_DP.toPx() }
    val minOffsetX = with(density) { USER_SEND_MIN_OFFSET_X_DP.toPx() }
    val maxOffsetX = with(density) { USER_SEND_MAX_OFFSET_X_DP.toPx() }
    val launchGapY = with(density) { 8.dp.toPx() }
    val replyOffsetY = with(density) { ASSISTANT_REPLY_OFFSET_Y_DP.toPx() }

    val measuredGeometry = remember {
        object {
            var bubbleLeftInRootPx: Float = Float.NaN
            var bubbleTopInRootPx: Float = Float.NaN
            var bubbleHeightPx: Float = 0f
            var lockedOffsetX: Float = Float.NaN
            var lockedOffsetY: Float = Float.NaN
        }
    }

    val startProgress = initialProgress.coerceIn(0f, 1f)
    val startAlpha = when (style) {
        MessageEntranceStyle.UserSend -> (USER_SEND_START_ALPHA + (1f - USER_SEND_START_ALPHA) * startProgress).coerceIn(0f, 1f)
        MessageEntranceStyle.AssistantReply -> if (startProgress > 0f) (0.35f + 0.65f * startProgress).coerceAtMost(1f) else 0f
    }
    val progressY = remember { Animatable(startProgress) }
    val progressX = remember { Animatable(startProgress) }
    val alpha = remember { Animatable(startAlpha) }
    DisposableEffect(Unit) {
        onDispose { latestOnRevealed?.invoke() }
    }
    LaunchedEffect(Unit) {
        try {
            coroutineScope {
                when (style) {
                    MessageEntranceStyle.UserSend -> {
                        // Faster vertical lift clears the collapsing composer immediately, while slightly softer
                        // horizontal spring glides rightward into the end-aligned slot along a smooth arc.
                        launch {
                            progressY.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(dampingRatio = 0.94f, stiffness = 440f),
                            ) {
                                latestOnProgress?.invoke(value)
                            }
                        }
                        launch {
                            progressX.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(dampingRatio = 0.92f, stiffness = 330f),
                            )
                        }
                        launch {
                            val fadeMs = ((1f - startAlpha) / (1f - USER_SEND_START_ALPHA).coerceAtLeast(0.05f) * USER_SEND_FADE_MS)
                                .toInt()
                                .coerceAtLeast(32)
                            alpha.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(fadeMs, easing = ComposerEmphasizedDecelerate),
                            )
                        }
                    }
                    MessageEntranceStyle.AssistantReply -> {
                        launch {
                            progressY.animateTo(
                                targetValue = 1f,
                                animationSpec = TfMotion.RevealSpring,
                            ) {
                                latestOnProgress?.invoke(value)
                            }
                        }
                        launch {
                            val fadeMs = ((1f - startAlpha) * ASSISTANT_REPLY_DURATION_MS).toInt().coerceAtLeast(60)
                            alpha.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(fadeMs, easing = ComposerEmphasizedDecelerate),
                            )
                        }
                    }
                }
            }
        } finally {
            latestOnProgress?.invoke(1f)
            latestOnRevealed?.invoke()
        }
    }
    val placementModifier = if (style == MessageEntranceStyle.UserSend) {
        Modifier.onGloballyPositioned { coords ->
            if (!coords.isAttached) return@onGloballyPositioned
            val pos = coords.positionInRoot()
            measuredGeometry.bubbleLeftInRootPx = pos.x
            measuredGeometry.bubbleTopInRootPx = pos.y
            measuredGeometry.bubbleHeightPx = coords.size.height.toFloat()
            // Lock launch deltas on the first valid layout frame so subsequent keyboard/composer
            // collapse frames do not shift the origin mid-flight.
            if (measuredGeometry.lockedOffsetY.isNaN() && launchBounds != null && launchBounds.hasValidBounds) {
                val rawDx = launchBounds.textStartLeftInRootPx - pos.x
                val rawDy = (launchBounds.composerTopInRootPx - measuredGeometry.bubbleHeightPx - launchGapY) - pos.y
                measuredGeometry.lockedOffsetX = if (rawDx < 0f) rawDx.coerceIn(minOffsetX, maxOffsetX) else 0f
                measuredGeometry.lockedOffsetY = rawDy.coerceIn(minOffsetY, maxOffsetY)
            }
        }
    } else {
        Modifier
    }
    Box(
        placementModifier.graphicsLayer {
            when (style) {
                MessageEntranceStyle.UserSend -> {
                    val py = progressY.value
                    val px = progressX.value
                    val dy = if (!measuredGeometry.lockedOffsetY.isNaN()) measuredGeometry.lockedOffsetY else fallbackOffsetY
                    val dx = if (!measuredGeometry.lockedOffsetX.isNaN()) measuredGeometry.lockedOffsetX else fallbackOffsetX
                    translationY = (1f - py) * dy
                    translationX = (1f - px) * dx
                    val s = USER_SEND_START_SCALE + (1f - USER_SEND_START_SCALE) * py
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.15f + 0.80f * px, 1f)
                }
                MessageEntranceStyle.AssistantReply -> {
                    val py = progressY.value
                    translationY = (1f - py) * replyOffsetY
                    val s = 0.965f + 0.035f * py
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
            }
            this.alpha = alpha.value
        }
    ) {
        content()
    }
}
