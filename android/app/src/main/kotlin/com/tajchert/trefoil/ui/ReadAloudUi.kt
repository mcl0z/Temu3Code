package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.ui.adaptive.TfIconButton

/**
 * Pure cross-platform read-aloud UI state and callbacks.
 * Platform engines (Android TTS / Desktop TTS) provide an instance through [LocalReadAloudUi]
 * or pass it directly to [ReadAloudButton] and [ReadAloudFloatingBar].
 */
@Immutable
data class ReadAloudUi(
    val speakingId: String? = null,
    val isPaused: Boolean = false,
    val progress: Float = 0f,
    val activeTitle: String? = null,
    val onToggle: (id: String, markdown: String) -> Unit = { _, _ -> },
    val onPauseResume: (() -> Unit)? = null,
    val onStop: (() -> Unit)? = null,
) {
    val isActive: Boolean get() = speakingId != null
}

/** Optional host-supplied read-aloud controller; null hides buttons and floating controls. */
internal val LocalReadAloudUi = compositionLocalOf<ReadAloudUi?> { null }

/** Returns the shared read-aloud state from composition locals (or null when unavailable). */
@Composable
internal fun rememberReadAloud(override: ReadAloudUi? = null): ReadAloudUi? =
    override ?: LocalReadAloudUi.current

/**
 * The Read aloud / Stop reading icon button for an assistant message.
 * Hidden when [ui] is null.
 */
@Composable
internal fun ReadAloudButton(
    messageId: String,
    text: String,
    ui: ReadAloudUi?,
    tint: Color = Tf.colors.muted,
    modifier: Modifier = Modifier,
) {
    ui ?: return
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val speaking = ui.speakingId == messageId
    val targetTint = if (speaking) c.accent else tint
    val resolvedTint = if (animationsOff) targetTint else animateColorAsState(
        targetValue = targetTint,
        animationSpec = tween(160),
        label = "readAloudTint",
    ).value
    if (speaking) {
        TfIconButton(
            icon = TfIcons.Stop,
            label = tr("Stop reading", "停止朗读"),
            onClick = { ui.onToggle(messageId, text) },
            modifier = modifier.tactileSpringPress(pressedScale = 0.90f),
            iconSize = 15.dp,
            tint = resolvedTint,
        )
    } else {
        TfIconButton(
            icon = TfIcons.VolumeUp,
            label = tr("Read aloud", "朗读回复"),
            onClick = { ui.onToggle(messageId, text) },
            modifier = modifier.tactileSpringPress(pressedScale = 0.90f),
            iconSize = 15.dp,
            tint = resolvedTint,
        )
    }
}

private val ReadAloudBarShape = RoundedCornerShape(22.dp)

/**
 * Floating translucent pill bar shown while a message is being read aloud.
 * Uses [Md3MorphingLoadingIndicator] when actively speaking, supports pause/resume & stop,
 * and transitions smoothly with [TfMotion.SpatialIntOffsetSpring].
 */
@Composable
internal fun ReadAloudFloatingBar(
    ui: ReadAloudUi?,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val active = ui != null && ui.isActive
    AnimatedVisibility(
        visible = active,
        modifier = modifier,
        enter = if (animationsOff) EnterTransition.None
        else slideInVertically(TfMotion.SpatialIntOffsetSpring) { it / 2 } + fadeIn(tween(180)),
        exit = if (animationsOff) ExitTransition.None
        else slideOutVertically(TfMotion.SpatialIntOffsetSpring) { it / 2 } + fadeOut(tween(140)),
    ) {
        val current = ui ?: return@AnimatedVisibility
        val clampedProgress = current.progress.coerceIn(0f, 1f)
        val animatedProgress by animateFloatAsState(
            targetValue = clampedProgress,
            animationSpec = if (animationsOff) tween(0) else tween(200),
            label = "readAloudProgress",
        )
        Surface(
            shape = ReadAloudBarShape,
            color = c.sheet,
            contentColor = c.text,
            shadowElevation = 6.dp,
            tonalElevation = 0.dp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = if (clampedProgress > 0f) 6.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .size(30.dp)
                            .background(c.accentSoft, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (current.isPaused) {
                            Icon(TfIcons.VolumeUp, null, Modifier.size(15.dp), tint = c.accent)
                        } else {
                            Md3MorphingLoadingIndicator(size = 18.dp, color = c.accent)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = if (current.isPaused) {
                                tr("Paused", "朗读已暂停")
                            } else {
                                tr("Reading aloud", "正在朗读")
                            },
                            style = TrefoilType.meta.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = c.text,
                            maxLines = 1,
                        )
                        val subtitle = current.activeTitle?.takeIf { it.isNotBlank() }
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (current.onPauseResume != null) {
                        TfIconButton(
                            icon = if (current.isPaused) TfIcons.Play else TfIcons.Pause,
                            label = if (current.isPaused) tr("Resume reading", "继续朗读") else tr("Pause reading", "暂停朗读"),
                            onClick = current.onPauseResume,
                            modifier = Modifier.size(36.dp).tactileSpringPress(pressedScale = 0.90f),
                            iconSize = 17.dp,
                            tint = c.text,
                        )
                    }
                    TfIconButton(
                        icon = TfIcons.Stop,
                        label = tr("Stop reading", "停止朗读"),
                        onClick = {
                            if (current.onStop != null) current.onStop.invoke()
                            else current.speakingId?.let { current.onToggle(it, "") }
                        },
                        modifier = Modifier.size(36.dp).tactileSpringPress(pressedScale = 0.90f),
                        iconSize = 16.dp,
                        tint = c.muted,
                    )
                }
                if (clampedProgress > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .padding(bottom = 8.dp)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(c.s2),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(animatedProgress)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(c.accent),
                        )
                    }
                }
            }
        }
    }
}
