package com.tajchert.trefoil.ui.watch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Platform environment hints injected for the Watch UI so shared composables stay 100%
 * Compose Multiplatform compatible while supporting Wear OS round bezels & rotary crowns on Android.
 */
@Immutable
data class WatchEnv(
    val isRound: Boolean = false,
    val isWatchHardware: Boolean = false,
    val rotaryScroll: (ScrollableState) -> Modifier = { Modifier },
)

val LocalWatchEnv = staticCompositionLocalOf { WatchEnv() }

/** Focused single-purpose pages tailored for small watch screens. */
internal sealed interface WatchRoute {
    data object Home : WatchRoute
    data class Thread(val threadId: String) : WatchRoute
    data class Request(val threadId: String, val requestId: String) : WatchRoute
    data class Reply(val threadId: String) : WatchRoute
    data class ThreadInfo(val threadId: String) : WatchRoute
    data class ModelPicker(val threadId: String) : WatchRoute
    data class RuntimeModePicker(val threadId: String) : WatchRoute
    data object NewThread : WatchRoute
    data object Machines : WatchRoute
    data object Ssh : WatchRoute
}

@Composable
internal fun watchHorizontalPadding(isRound: Boolean, widthDp: Dp = 220.dp): Dp =
    if (isRound) maxOf(22.dp, widthDp * 0.12f) else 10.dp

@Composable
internal fun watchBottomScrollPadding(isRound: Boolean, heightDp: Dp = 220.dp): Dp =
    if (isRound) maxOf(60.dp, heightDp * 0.28f) else 24.dp

/** Live HH:mm clock string updating every 15 seconds for watch top chrome. */
@Composable
internal fun rememberWatchClockText(): String {
    val formatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    var text by remember { mutableStateOf(LocalTime.now().format(formatter)) }
    LaunchedEffect(Unit) {
        while (true) {
            text = LocalTime.now().format(formatter)
            delay(15_000L)
        }
    }
    return text
}

/**
 * Root container for each watch page: OLED-friendly background, safe top clock & back bar,
 * and automatic centering/insets for round vs rectangular watch screens.
 */
@Composable
internal fun WatchPageScaffold(
    title: String,
    subtitle: String? = null,
    statusDotColor: Color? = null,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val clock = rememberWatchClockText()
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(c.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)),
        contentAlignment = Alignment.TopCenter,
    ) {
        val screenW = maxWidth
        val screenH = maxHeight
        // On round screens, the top cap narrows sharply: inset the header horizontally and push it slightly down into the wider chord.
        val headerHorizontalPad = if (env.isRound) maxOf(28.dp, screenW * 0.17f) else 10.dp
        val topExtra = if (env.isRound) maxOf(14.dp, screenH * 0.06f) else 4.dp

        // Scroll-coupled collapsible header: scrolls 1:1 upward off-screen with the list instead of pinning at top.
        var headerHeightPx by remember { mutableFloatStateOf(0f) }
        var headerOffsetPx by remember { mutableFloatStateOf(0f) }
        val headerScrollConnection = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    val dy = available.y
                    if (dy < 0f && headerHeightPx > 0f && headerOffsetPx > -headerHeightPx) {
                        val next = (headerOffsetPx + dy).coerceIn(-headerHeightPx, 0f)
                        val consumed = next - headerOffsetPx
                        headerOffsetPx = next
                        return Offset(0f, consumed)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    val dy = available.y
                    if (dy > 0f && headerHeightPx > 0f && headerOffsetPx < 0f) {
                        val next = (headerOffsetPx + dy).coerceIn(-headerHeightPx, 0f)
                        val used = next - headerOffsetPx
                        headerOffsetPx = next
                        return Offset(0f, used)
                    }
                    return Offset.Zero
                }
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .widthIn(max = 360.dp)
                .nestedScroll(headerScrollConnection),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clipToBounds()
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        headerHeightPx = placeable.height.toFloat()
                        val offset = headerOffsetPx.coerceIn(-placeable.height.toFloat(), 0f)
                        val visibleH = (placeable.height + offset.roundToInt()).coerceIn(0, placeable.height)
                        layout(placeable.width, visibleH) {
                            placeable.placeRelative(0, offset.roundToInt())
                        }
                    }
                    .padding(top = topExtra),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (env.isRound) {
                    // Round screen: centered micro-clock on top, then nav + title safely inside the wider chord.
                    Text(
                        text = clock,
                        style = TrefoilType.meta.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                        color = c.muted,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = headerHorizontalPad, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (onBack != null) {
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(c.s2)
                                .clickable(onClick = onBack),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(TfIcons.Back, tr("Back", "返回"), Modifier.size(15.dp), tint = c.text)
                        }
                    }
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = if (onBack == null && trailing == null) Alignment.CenterHorizontally else Alignment.Start,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (statusDotColor != null) {
                                Box(Modifier.size(7.dp).background(statusDotColor, CircleShape))
                            }
                            Text(
                                text = title,
                                style = TrefoilType.rowTitle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val sub = subtitle?.takeIf { it.isNotBlank() } ?: if (env.isRound) null else clock
                        if (!sub.isNullOrBlank()) {
                            Text(
                                text = sub,
                                style = TrefoilType.meta.copy(fontSize = 10.sp),
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (trailing != null) {
                        trailing()
                    } else if (!env.isRound && onBack != null) {
                        Text(
                            text = clock,
                            style = TrefoilType.meta.copy(fontSize = 11.sp),
                            color = c.muted,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            content()
        }
    }
}

/** Pill-shaped full-width watch button with generous 44dp touch target. */
@Composable
internal fun WatchActionPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    borderColor: Color? = null,
    enabled: Boolean = true,
) {
    val c = Tf.colors
    val bg = containerColor ?: c.s2
    val fg = contentColor ?: c.text
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(22.dp),
        color = if (enabled) bg else bg.copy(alpha = 0.5f),
        contentColor = if (enabled) fg else c.muted,
        border = borderColor?.let { BorderStroke(1.dp, it) },
        modifier = modifier.fillMaxWidth().heightIn(min = 44.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(17.dp), tint = if (enabled) fg else c.muted)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = TrefoilType.rowTitle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    color = if (enabled) fg else c.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = TrefoilType.meta.copy(fontSize = 11.sp),
                        color = if (enabled) fg.copy(alpha = 0.72f) else c.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Compact metric chip for top filter/summary row on watch. */
@Composable
internal fun WatchMetricChip(
    label: String,
    count: Int? = null,
    dotColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) dotColor.copy(alpha = 0.22f) else c.s2,
        border = if (selected) BorderStroke(1.dp, dotColor) else null,
        modifier = modifier.heightIn(min = 32.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(6.dp).background(dotColor, CircleShape))
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (count != null) "$label $count" else label,
                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                color = if (selected) dotColor else c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun WatchSectionTitle(text: String, modifier: Modifier = Modifier) {
    val c = Tf.colors
    Text(
        text = text,
        style = TrefoilType.section.copy(fontSize = 11.sp),
        color = c.muted,
        modifier = modifier.fillMaxWidth().padding(start = 6.dp, top = 8.dp, bottom = 2.dp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun WatchCenteredNotice(
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = Tf.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = TrefoilType.rowTitle.copy(fontSize = 14.sp), color = c.text, textAlign = TextAlign.Center)
        Text(body, style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.muted, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            WatchActionPill(
                label = actionLabel,
                onClick = onAction,
                containerColor = c.accent,
                contentColor = c.onAccent,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
