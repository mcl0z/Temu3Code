package com.tajchert.trefoil.ui.watch

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ScreenAccess
import com.tajchert.trefoil.core.model.ScreenTarget
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.ui.EmphasizedDecelerate
import com.tajchert.trefoil.ui.Md3ContainedLoadingIndicator
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.WorkingSpinner
import com.tajchert.trefoil.ui.rememberAnimationsOff
import com.tajchert.trefoil.ui.tactileSpringPress
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
    val maxRefreshRateHz: Float = 60f,
    val rotaryScroll: (ScrollableState) -> Modifier = { Modifier },
    /** Optional Android StreamWebView renderer injected by MainActivity so WatchBrowserScreen stays 100% KMP-safe. */
    val screenStreamContent: (@Composable (
        target: ScreenTarget,
        access: ScreenAccess,
        environment: SavedEnvironment,
        connected: Boolean,
        modifier: Modifier,
    ) -> Unit)? = null,
)

val LocalWatchEnv = staticCompositionLocalOf { WatchEnv() }

/** Optional observer invoked with raw Wear OS rotary crown vertical scroll deltas (in pixels). */
val LocalWatchRotaryDelta = compositionLocalOf<((Float) -> Unit)?> { null }

/** Optional observer invoked when rotary crown scrolls forward while already at the bottom edge. */
val LocalWatchRotaryBottomEdge = compositionLocalOf<(() -> Unit)?> { null }

/** Incremented on route pop or overlay dismissal so the active watch scrollable reliably reclaims rotary focus. */
val LocalWatchRotaryFocusEpoch = compositionLocalOf { 0 }

/** True while a full-screen watch overlay covers the underlying scrollable, pausing its rotary focus claims. */
val LocalWatchRotaryPaused = compositionLocalOf { false }

/**
 * Cached watch viewport dimensions measured once at [WatchApp] root so child scaffolds and
 * floating headers use lightweight [Box] layouts instead of expensive per-screen SubcomposeLayout.
 */
@Immutable
internal data class WatchScreenMetrics(
    val widthDp: Dp = 220.dp,
    val heightDp: Dp = 220.dp,
)

internal val LocalWatchScreenMetrics = staticCompositionLocalOf { WatchScreenMetrics() }

/** Resolves the provider driver string for rendering [com.tajchert.trefoil.ui.ProviderMark] on models. */
internal fun resolveDriverForModel(model: ModelOption?, providers: List<ProviderInstance>): String {
    if (model == null) return ""
    val fromProvider = providers.firstOrNull { it.instanceId == model.instanceId }?.driver
    if (!fromProvider.isNullOrBlank()) return fromProvider
    val slug = (model.subProvider ?: model.model).lowercase()
    return when {
        "claude" in slug || "anthropic" in slug -> "claudeAgent"
        "gemini" in slug || "google" in slug -> "antigravity"
        "gpt" in slug || "codex" in slug || "openai" in slug -> "codex"
        "cursor" in slug -> "cursor"
        else -> model.instanceId
    }
}

/** Resolves the provider driver string for rendering [com.tajchert.trefoil.ui.ProviderMark] on thread cards. */
internal fun resolveDriverForThread(thread: ThreadSummary, providers: List<ProviderInstance>): String? {
    val instanceId = thread.modelInstanceId ?: thread.providerInstanceId
    if (!instanceId.isNullOrBlank()) {
        providers.firstOrNull { it.instanceId == instanceId }?.driver?.takeIf { it.isNotBlank() }?.let { return it }
    }
    val m = thread.model?.lowercase().orEmpty()
    if (m.isBlank()) return null
    return when {
        "claude" in m || "opus" in m || "sonnet" in m || "haiku" in m -> "claudeAgent"
        "gemini" in m -> "antigravity"
        "gpt" in m || "codex" in m || "o3" in m || "o4" in m -> "codex"
        "cursor" in m -> "cursor"
        else -> instanceId
    }
}

/** Focused single-purpose pages tailored for small watch screens. */
internal sealed interface WatchRoute {
    data object Home : WatchRoute
    data class Thread(val threadId: String) : WatchRoute
    data class Request(val threadId: String, val requestId: String) : WatchRoute
    data class Reply(val threadId: String) : WatchRoute
    data class ThreadInfo(val threadId: String) : WatchRoute
    data class ModelPicker(val threadId: String) : WatchRoute
    data class RuntimeModePicker(val threadId: String) : WatchRoute
    data class Browser(val threadId: String? = null) : WatchRoute
    data object NewThread : WatchRoute
    data object Machines : WatchRoute
    data object Usage : WatchRoute
    data object FontSettings : WatchRoute
    data object Ssh : WatchRoute
}

/**
 * Chord-geometry safe horizontal inset for a round watch face at [verticalEdgeDistanceDp] from
 * the top or bottom bezel edge: `r - sqrt(r^2 - (r - y)^2) + 4dp`.
 */
internal fun watchRoundHorizontalInset(screenDiameterDp: Dp, verticalEdgeDistanceDp: Dp): Dp {
    val r = (screenDiameterDp.value / 2f).coerceAtLeast(1f)
    val y = verticalEdgeDistanceDp.value.coerceIn(0f, r)
    val dy = r - y
    val chordHalf = kotlin.math.sqrt((r * r - dy * dy).coerceAtLeast(0f))
    return ((r - chordHalf) + 4f).coerceAtLeast(8f).dp
}

@Composable
internal fun watchHorizontalPadding(isRound: Boolean, widthDp: Dp = 220.dp): Dp =
    if (isRound) maxOf(22.dp, widthDp * 0.12f) else 10.dp

@Composable
internal fun watchBottomScrollPadding(isRound: Boolean, heightDp: Dp = 220.dp): Dp =
    if (isRound) maxOf(60.dp, heightDp * 0.28f) else 24.dp

/** Live HH:mm clock string aligned precisely to minute boundaries to minimize wakeups and recompositions. */
@Composable
internal fun rememberWatchClockText(): String {
    val formatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    var text by remember { mutableStateOf(LocalTime.now().format(formatter)) }
    PlatformForegroundEffect(Unit) {
        while (isActive) {
            val now = LocalTime.now()
            text = now.format(formatter)
            val remainingMs = ((60 - now.second) * 1000L - (now.nano / 1_000_000L)).coerceIn(1_000L, 60_000L)
            delay(remainingMs)
        }
    }
    return text
}

/**
 * Isolated leaf clock composable so minute ticks recompose ONLY this tiny Text node instead of
 * invalidating entire watch pages or conversation timelines.
 */
@Composable
internal fun WatchClockText(
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val clock = rememberWatchClockText()
    RollingNumericText(
        text = clock,
        style = style,
        color = color,
        modifier = modifier,
    )
}

/**
 * Root container for each watch sub-page: puts the clock, back button, and title directly as the
 * first item inside the scrollable [LazyColumn], so both touch scrolling and Wear OS rotary crown
 * scrolling move the header off-screen 1:1 with the list.
 */
@Composable
internal fun WatchPageScaffold(
    title: String,
    subtitle: String? = null,
    statusDotColor: Color? = null,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    itemSpacing: Dp = 8.dp,
    content: LazyListScope.() -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val metrics = LocalWatchScreenMetrics.current
    val screenW = metrics.widthDp
    val screenH = metrics.heightDp
    val hPad = watchHorizontalPadding(env.isRound, screenW)
    val headerExtraSidePad = if (env.isRound) 10.dp else 0.dp
    val topPad = if (env.isRound) maxOf(18.dp, screenH * 0.08f) else 6.dp
    val bottomPad = watchBottomScrollPadding(env.isRound, screenH)
    val contentPadding = remember(hPad, topPad, bottomPad) {
        PaddingValues(start = hPad, end = hPad, top = topPad, bottom = bottomPad)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(c.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 360.dp)
                .then(env.rotaryScroll(listState)),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(itemSpacing),
        ) {
            item(key = "watch-scaffold-header", contentType = "watch-header") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = headerExtraSidePad),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (env.isRound) {
                        WatchClockText(
                            style = TrefoilType.meta.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                            color = c.muted,
                        )
                        Spacer(Modifier.height(3.dp))
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (onBack != null) {
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .tactileSpringPress(pressedScale = 0.92f)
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
                            val sub = subtitle?.takeIf { it.isNotBlank() }
                            if (!sub.isNullOrBlank()) {
                                RollingNumericText(
                                    text = sub,
                                    style = TrefoilType.meta.copy(fontSize = 10.sp),
                                    color = c.muted,
                                    overflow = TextOverflow.Ellipsis,
                                    allowTrailingEllipsis = true,
                                )
                            } else if (!env.isRound && (onBack == null || trailing != null)) {
                                WatchClockText(
                                    style = TrefoilType.meta.copy(fontSize = 10.sp),
                                    color = c.muted,
                                )
                            }
                        }
                        if (trailing != null) {
                            trailing()
                        } else if (!env.isRound && onBack != null) {
                            WatchClockText(
                                style = TrefoilType.meta.copy(fontSize = 11.sp),
                                color = c.muted,
                            )
                        }
                    }
                }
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
    val animationsOff = rememberAnimationsOff()
    val colorSpec = remember(animationsOff) {
        if (animationsOff) snap<Color>() else tween<Color>(160, easing = EmphasizedDecelerate)
    }
    val rawBg = containerColor ?: c.s2
    val rawFg = contentColor ?: c.text
    val targetBg = if (enabled) rawBg else rawBg.copy(alpha = 0.5f)
    val targetFg = if (enabled) rawFg else c.muted
    val animatedBg by animateColorAsState(targetBg, animationSpec = colorSpec, label = "watchPillBg")
    val animatedFg by animateColorAsState(targetFg, animationSpec = colorSpec, label = "watchPillFg")
    val animatedBorder by animateColorAsState(borderColor ?: Color.Transparent, animationSpec = colorSpec, label = "watchPillBorder")
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(22.dp),
        color = animatedBg,
        contentColor = animatedFg,
        border = if (borderColor != null || animatedBorder.alpha > 0.01f) BorderStroke(1.dp, animatedBorder) else null,
        modifier = modifier.fillMaxWidth().heightIn(min = 44.dp).tactileSpringPress(enabled = enabled, pressedScale = 0.95f),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(17.dp), tint = animatedFg)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = TrefoilType.rowTitle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    color = animatedFg,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = TrefoilType.meta.copy(fontSize = 11.sp),
                        color = if (enabled) animatedFg.copy(alpha = 0.72f) else c.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Pill-shaped full-width watch toggle row with whole-row tap target and spring feedback. */
@Composable
internal fun WatchTogglePill(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    highlightColor: Color? = null,
    enabled: Boolean = true,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val colorSpec = remember(animationsOff) {
        if (animationsOff) snap<Color>() else tween<Color>(160, easing = EmphasizedDecelerate)
    }
    val activeAccent = highlightColor ?: c.accent
    val rawBg = if (checked) activeAccent.copy(alpha = 0.16f) else c.s2
    val rawFg = if (checked) activeAccent else c.text
    val targetBg = if (enabled) rawBg else rawBg.copy(alpha = 0.5f)
    val targetFg = if (enabled) rawFg else c.muted
    val targetBorder = if (checked && enabled) activeAccent.copy(alpha = 0.55f) else Color.Transparent
    val animatedBg by animateColorAsState(targetBg, animationSpec = colorSpec, label = "watchToggleBg")
    val animatedFg by animateColorAsState(targetFg, animationSpec = colorSpec, label = "watchToggleFg")
    val animatedBorder by animateColorAsState(targetBorder, animationSpec = colorSpec, label = "watchToggleBorder")
    Surface(
        onClick = { onCheckedChange(!checked) },
        enabled = enabled,
        shape = RoundedCornerShape(22.dp),
        color = animatedBg,
        contentColor = animatedFg,
        border = if (animatedBorder.alpha > 0.01f) BorderStroke(1.dp, animatedBorder) else null,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .tactileSpringPress(enabled = enabled, pressedScale = 0.96f)
            .semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
            },
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(17.dp), tint = animatedFg)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = TrefoilType.rowTitle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    color = if (enabled) c.text else c.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                        color = if (checked && enabled) animatedFg.copy(alpha = 0.9f) else c.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                modifier = Modifier.scale(0.82f),
            )
        }
    }
}

/** Compact metric chip for top filter/summary row on watch (no invisible 48dp Material3 padding bloat). */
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
    val animationsOff = rememberAnimationsOff()
    val colorSpec = remember(animationsOff) {
        if (animationsOff) snap<Color>() else tween<Color>(160, easing = EmphasizedDecelerate)
    }
    val chipBg by animateColorAsState(
        targetValue = if (selected) dotColor.copy(alpha = 0.22f) else c.s2,
        animationSpec = colorSpec,
        label = "watchChipBg",
    )
    val chipBorder by animateColorAsState(
        targetValue = if (selected) dotColor else c.line.copy(alpha = 0.7f),
        animationSpec = colorSpec,
        label = "watchChipBorder",
    )
    val chipText by animateColorAsState(
        targetValue = if (selected) dotColor else c.text,
        animationSpec = colorSpec,
        label = "watchChipText",
    )
    val chipStyle = remember(TrefoilType.meta, selected) {
        TrefoilType.meta.copy(
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            fontFeatureSettings = "tnum",
        )
    }
    Surface(
        modifier = modifier
            .heightIn(min = 28.dp)
            .tactileSpringPress(pressedScale = 0.94f)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = chipBg,
        border = BorderStroke(1.dp, chipBorder),
    ) {
        Row(
            Modifier.padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(6.dp).background(dotColor, CircleShape))
            Spacer(Modifier.width(4.dp))
            RollingNumericText(
                text = if (count != null) "$label $count" else label,
                style = chipStyle,
                color = chipText,
                overflow = TextOverflow.Ellipsis,
                allowTrailingEllipsis = true,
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
    showSpinner: Boolean = false,
) {
    val c = Tf.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showSpinner) {
            Md3ContainedLoadingIndicator(
                containerSize = 34.dp,
                indicatorSize = 20.dp,
                containerColor = c.accent.copy(alpha = 0.16f),
                indicatorColor = c.accent,
            )
        }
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
