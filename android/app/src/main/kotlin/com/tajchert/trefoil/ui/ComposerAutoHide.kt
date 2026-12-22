package com.tajchert.trefoil.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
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

private val USER_SEND_OFFSET_Y_DP = 26.dp
private val USER_SEND_OFFSET_X_DP = 10.dp
private const val USER_SEND_START_SCALE = 0.86f
private const val USER_SEND_FADE_MS = 150
private val USER_SEND_SPRING = spring<Float>(dampingRatio = 0.78f, stiffness = 450f)
private val ASSISTANT_REPLY_OFFSET_Y_DP = 10.dp
private const val ASSISTANT_REPLY_DURATION_MS = 180

/**
 * GPU-layer entrance for freshly appended timeline messages:
 * - [MessageEntranceStyle.UserSend]: lively spring toss from the bottom-right composer corner.
 * - [MessageEntranceStyle.AssistantReply]: calm lift and fade-in as the assistant begins replying.
 *
 * Always keeps a single stable outer [Box] slot so transitioning from animating to settled
 * (style -> null) never unmounts/remounts [content] and causes a visible flicker.
 */
@Composable
internal fun SentMessageReveal(
    style: MessageEntranceStyle?,
    reducedMotion: Boolean,
    onRevealed: (() -> Unit)? = null,
    initialProgress: Float = 0f,
    initialAlpha: Float = 0f,
    initialVelocity: Float = 0f,
    onProgressUpdate: ((progress: Float, alpha: Float, velocity: Float) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val activeStyle = if (reducedMotion) null else style
    val startProgress = initialProgress.coerceIn(0f, 1f)
    val startAlpha = initialAlpha.coerceIn(0f, 1f)
    var settled by remember { mutableStateOf(activeStyle == null || (startProgress >= 0.995f && startAlpha >= 0.995f)) }
    val latestOnRevealed by rememberUpdatedState(onRevealed)
    val latestOnProgressUpdate by rememberUpdatedState(onProgressUpdate)

    if (style != null && (reducedMotion || settled) && onRevealed != null) {
        SideEffect { latestOnRevealed?.invoke() }
    }

    val animateNow = activeStyle != null && !settled
    val progress = remember { Animatable(if (animateNow) startProgress else 1f) }
    val alpha = remember { Animatable(if (animateNow) startAlpha else 1f) }

    LaunchedEffect(activeStyle) {
        if (activeStyle == null || settled) return@LaunchedEffect
        val fadeRemainingMs = when (activeStyle) {
            MessageEntranceStyle.UserSend -> ((1f - alpha.value.coerceIn(0f, 1f)) * USER_SEND_FADE_MS).toInt().coerceAtLeast(32)
            MessageEntranceStyle.AssistantReply -> ((1f - alpha.value.coerceIn(0f, 1f)) * ASSISTANT_REPLY_DURATION_MS).toInt().coerceAtLeast(32)
        }
        val handoffVelocity = initialVelocity.coerceIn(-4f, 16f)
        coroutineScope {
            when (activeStyle) {
                MessageEntranceStyle.UserSend -> {
                    launch {
                        progress.animateTo(
                            targetValue = 1f,
                            animationSpec = USER_SEND_SPRING,
                            initialVelocity = handoffVelocity,
                        ) {
                            latestOnProgressUpdate?.invoke(value, alpha.value, velocity)
                        }
                    }
                    launch {
                        alpha.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(fadeRemainingMs, easing = ComposerEmphasizedDecelerate),
                        ) {
                            latestOnProgressUpdate?.invoke(progress.value, value, progress.velocity)
                        }
                    }
                }
                MessageEntranceStyle.AssistantReply -> {
                    launch {
                        progress.animateTo(
                            targetValue = 1f,
                            animationSpec = TfMotion.RevealSpring,
                        ) {
                            latestOnProgressUpdate?.invoke(value, alpha.value, velocity)
                        }
                    }
                    launch {
                        alpha.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(fadeRemainingMs, easing = ComposerEmphasizedDecelerate),
                        ) {
                            latestOnProgressUpdate?.invoke(progress.value, value, progress.velocity)
                        }
                    }
                }
            }
        }
        latestOnProgressUpdate?.invoke(1f, 1f, 0f)
        settled = true
        latestOnRevealed?.invoke()
    }

    val density = LocalDensity.current
    val revealModifier = if (animateNow) {
        val userOffsetY = with(density) { USER_SEND_OFFSET_Y_DP.toPx() }
        val userOffsetX = with(density) { USER_SEND_OFFSET_X_DP.toPx() }
        val replyOffsetY = with(density) { ASSISTANT_REPLY_OFFSET_Y_DP.toPx() }
        Modifier.graphicsLayer {
            val p = progress.value
            val a = alpha.value
            when (activeStyle) {
                MessageEntranceStyle.UserSend -> {
                    translationY = (1f - p) * userOffsetY
                    translationX = (1f - p) * userOffsetX
                    val s = USER_SEND_START_SCALE + (1f - USER_SEND_START_SCALE) * p
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.95f, 1f)
                }
                MessageEntranceStyle.AssistantReply -> {
                    translationY = (1f - p) * replyOffsetY
                    val s = 0.985f + 0.015f * p
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.12f, 0f)
                }
            }
            this.alpha = a
        }
    } else {
        Modifier
    }

    Box(revealModifier) {
        content()
    }
}
