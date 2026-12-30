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
    // Scan the last 6 entries so a fresh assistant message accompanied by parallel tool activities in the
    // same frame still receives its smooth [MessageEntranceStyle.AssistantReply] entrance.
    var tailStart = (entries.size - 6).coerceAtLeast(0)
    // Never animate older rows revealed above an existing message on a short timeline.
    for (i in entries.lastIndex downTo tailStart) {
        if (entries[i].key in previousKeys && entries[i] is ConversationEntry.Message) {
            tailStart = i + 1
            break
        }
    }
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

private val USER_SEND_OFFSET_Y_DP = 54.dp
private val USER_SEND_OFFSET_X_DP = (-48).dp
private const val USER_SEND_START_SCALE = 0.90f
private const val USER_SEND_START_ALPHA = 0.74f
private val ASSISTANT_REPLY_OFFSET_Y_DP = 5.dp
private const val ASSISTANT_REPLY_DURATION_MS = 200

/**
 * Pure GPU-layer entrance for freshly appended timeline messages:
 * - [MessageEntranceStyle.UserSend]: Claude-style parabolic arc from the lower-left input direction
 *   into the end-aligned bubble slot driven by a single critically-damped spring `progress` (zero
 *   layout callbacks, zero dual-animatable desync), guaranteeing sub-pixel identical continuity when
 *   an optimistic bubble hands off mid-flight to the server-acknowledged message via [initialProgress].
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
    // Historically settled messages never run an entrance reveal; bypass rememberUpdatedState and Box.
    // Once a style is observed, latch true so finishing the reveal never unmounts a streaming subtree.
    val everStyled = remember { booleanArrayOf(style != null) }
    if (style != null) everStyled[0] = true
    if (!everStyled[0]) {
        content()
        return
    }
    val latestOnRevealed by rememberUpdatedState(onRevealed)
    val latestOnProgress by rememberUpdatedState(onProgressChanged)
    val activeStyle = if (reducedMotion) null else style

    val layerModifier = if (activeStyle == null) {
        if (style != null && onRevealed != null) {
            SideEffect { latestOnRevealed?.invoke() }
        }
        Modifier
    } else {
        val density = LocalDensity.current
        val userOffsetY = with(density) { USER_SEND_OFFSET_Y_DP.toPx() }
        val userOffsetX = with(density) { USER_SEND_OFFSET_X_DP.toPx() }
        val replyOffsetY = with(density) { ASSISTANT_REPLY_OFFSET_Y_DP.toPx() }

        val startProgress = initialProgress.coerceIn(0f, 1f)
        val startReplyAlpha = if (startProgress > 0f) (0.35f + 0.65f * startProgress).coerceAtMost(1f) else 0f
        val progress = remember(activeStyle) { Animatable(startProgress) }
        val replyAlpha = remember(activeStyle) { Animatable(startReplyAlpha) }
        var settled by remember(activeStyle) { mutableStateOf(false) }

        DisposableEffect(activeStyle) {
            onDispose { latestOnRevealed?.invoke() }
        }
        LaunchedEffect(activeStyle) {
            try {
                when (activeStyle) {
                    MessageEntranceStyle.UserSend -> {
                        progress.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.94f, stiffness = 290f),
                        ) {
                            latestOnProgress?.invoke(value)
                        }
                    }
                    MessageEntranceStyle.AssistantReply -> {
                        coroutineScope {
                            launch {
                                progress.animateTo(
                                    targetValue = 1f,
                                    animationSpec = TfMotion.RevealSpring,
                                ) {
                                    latestOnProgress?.invoke(value)
                                }
                            }
                            launch {
                                val fadeMs = ((1f - startReplyAlpha) * ASSISTANT_REPLY_DURATION_MS).toInt().coerceAtLeast(60)
                                replyAlpha.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(fadeMs, easing = ComposerEmphasizedDecelerate),
                                )
                            }
                        }
                    }
                }
            } finally {
                settled = true
                latestOnProgress?.invoke(1f)
                latestOnRevealed?.invoke()
            }
        }

        if (settled) {
            Modifier
        } else {
            Modifier.graphicsLayer {
                val p = progress.value.coerceIn(0f, 1f)
                when (activeStyle) {
                    MessageEntranceStyle.UserSend -> {
                        // 1.5-power vertical lead lifts the bubble cleanly above the composer line without
                        // snapping 80% of the distance on frame 1, while horizontal travel glides rightward.
                        val inv = 1f - p
                        val py = 1f - inv * kotlin.math.sqrt(inv)
                        translationY = (1f - py) * userOffsetY
                        translationX = inv * userOffsetX
                        val s = USER_SEND_START_SCALE + (1f - USER_SEND_START_SCALE) * py
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(0.30f + 0.65f * p, 1f)
                        this.alpha = (USER_SEND_START_ALPHA + (1f - USER_SEND_START_ALPHA) * py).coerceIn(0f, 1f)
                    }
                    MessageEntranceStyle.AssistantReply -> {
                        // Calm, zero-scale-distortion micro-lift aligned with Claude/Streamdown prose appearance.
                        translationY = (1f - p) * replyOffsetY
                        this.alpha = replyAlpha.value
                    }
                }
            }
        }
    }

    // Keep an invariant single-Box tree regardless of style/settled transitions so finishing the
    // entrance reveal never unmounts or remounts the streaming message subtree.
    Box(modifier = layerModifier) {
        content()
    }
}
