package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ThreadForkPoint
import com.tajchert.trefoil.core.model.ThreadTarget
import com.tajchert.trefoil.core.model.isProviderNativeSubagentThread
import com.tajchert.trefoil.core.model.workBlocksFork
import com.tajchert.trefoil.ui.adaptive.TfTooltip
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

/** The thread a fork created, and where it was asked for. */
data class ForkCreated(val environmentId: String, val sourceThreadId: String, val threadId: String)

/**
 * `/fork`: whether one is being sent (one at a time) and the last thread it created, until a conversation consumes it.
 * [left]: the conversation that asked was left before the fork was ready, so its thread is not opened.
 */
data class ForkState(val inFlight: Boolean = false, val created: ForkCreated? = null, val left: Boolean = false) {
    /** No other fork starts until the last one has ended and its thread was consumed. */
    val busy: Boolean get() = inFlight || created != null
}

/** What the conversation needs to fork its thread; [start] takes the thread and reply as they were shown. Failures are shown as the app's notice. */
data class ForkUi(
    val state: ForkState = ForkState(),
    val start: (ThreadTarget, ThreadForkPoint) -> Unit = { _, _ -> },
    val consume: () -> Unit = {},
    val leave: () -> Unit = {},
)

/** CompositionLocal exposing the current [ForkUi] to composer menus and timeline actions. */
val LocalForkUi = compositionLocalOf { ForkUi() }

/** Whether the selected thread can be forked now: writable and not at work, with a completed reply to fork from, and not an agent-run child. */
internal fun forkAvailable(state: ClientState, isDraft: Boolean): Boolean =
    !isDraft && state.canWrite && !state.busy && state.forkPoint?.let { !state.workBlocksFork(it) } == true &&
        state.threads.find { it.id == state.selectedThreadId }?.isProviderNativeSubagentThread() != true

/** The fork button of the reply [messageId], the only one a fork can start from; null where nothing can be forked. */
@Immutable
internal data class ForkReply(val messageId: String, val enabled: Boolean, val onFork: () -> Unit)

internal val LocalForkReply = compositionLocalOf<ForkReply?> { null }

/** Compact, wallpaper-friendly action button placed on the latest forkable assistant reply. */
@Composable
internal fun ForkReplyButton(
    reply: ForkReply,
    modifier: Modifier = Modifier,
    inFlight: Boolean = false,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val enabled = reply.enabled && !inFlight
    val shape = RoundedCornerShape(10.dp)
    val label = if (inFlight) {
        tr("Forking conversation…", "正在分叉对话…")
    } else {
        tr("Fork from this reply", "从此回复分叉")
    }
    TfTooltip(label) {
        Surface(
            onClick = reply.onFork,
            enabled = enabled,
            shape = shape,
            color = if (c.hasBackdrop) c.s2.copy(alpha = 0.65f) else Color.Transparent,
            contentColor = if (enabled) c.muted else c.muted.copy(alpha = 0.45f),
            modifier = modifier
                .tactileSpringPress(enabled = enabled, pressedScale = 0.92f)
                .focusRing(shape)
                .handPointer(enabled)
                .semantics { contentDescription = label }
                .testTag("fork-reply-button:${reply.messageId}"),
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 28.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (inFlight) {
                    Md3MorphingLoadingIndicator(
                        size = 13.dp,
                        color = c.accent,
                        animated = !animationsOff,
                    )
                } else {
                    Icon(
                        imageVector = TfIcons.Fork,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = if (inFlight) tr("Forking…", "分叉中…") else tr("Fork", "分叉"),
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Animated status bar shown while a fork request is in flight or has just completed.
 * Designed to stay translucent and legible over custom wallpapers.
 */
@Composable
internal fun ForkStatusBanner(
    state: ForkState,
    modifier: Modifier = Modifier,
    onOpenCreated: ((ForkCreated) -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val visible = state.inFlight || state.created != null
    val enter = if (animationsOff) {
        EnterTransition.None
    } else {
        expandVertically(TfMotion.ComposerStageSizeSpring) + fadeIn(TfMotion.EffectsFastSpring)
    }
    val exit = if (animationsOff) {
        ExitTransition.None
    } else {
        shrinkVertically(TfMotion.ComposerStageSizeSpring) + fadeOut(TfMotion.EffectsFastSpring)
    }

    AnimatedVisibility(
        visible = visible,
        enter = enter,
        exit = exit,
        modifier = modifier,
    ) {
        val created = state.created
        val shape = RoundedCornerShape(16.dp)
        val bg = c.s2.copy(alpha = if (c.hasBackdrop) 0.86f else 1f)
        Surface(
            shape = shape,
            color = bg,
            contentColor = c.text,
            border = BorderStroke(0.5.dp, if (created != null) c.accent.copy(alpha = 0.4f) else c.line.copy(alpha = 0.7f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("fork-status-banner"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(c.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.inFlight) {
                        Md3MorphingLoadingIndicator(
                            size = 15.dp,
                            color = c.accent,
                            animated = !animationsOff,
                        )
                    } else {
                        Icon(
                            imageVector = TfIcons.Fork,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = c.accent,
                        )
                    }
                }
                Text(
                    text = if (state.inFlight) {
                        tr("Forking conversation…", "正在分叉对话…")
                    } else {
                        tr("Forked into a new thread.", "已分叉为新对话。")
                    },
                    modifier = Modifier
                        .weight(1f)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (created != null && onOpenCreated != null) {
                    val actionShape = RoundedCornerShape(10.dp)
                    Surface(
                        onClick = { onOpenCreated(created) },
                        shape = actionShape,
                        color = c.accent,
                        contentColor = c.onAccent,
                        modifier = Modifier
                            .tactileSpringPress(pressedScale = 0.95f)
                            .focusRing(actionShape)
                            .handPointer(),
                    ) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 30.dp)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr("Open", "打开"),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (onDismiss != null && !state.inFlight) {
                    val closeShape = RoundedCornerShape(10.dp)
                    Surface(
                        onClick = onDismiss,
                        shape = closeShape,
                        color = Color.Transparent,
                        contentColor = c.muted,
                        modifier = Modifier
                            .tactileSpringPress(pressedScale = 0.92f)
                            .focusRing(closeShape)
                            .handPointer()
                            .semantics { contentDescription = l10n("Dismiss", "关闭") },
                    ) {
                        Box(
                            modifier = Modifier.size(28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = TfIcons.Close,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
