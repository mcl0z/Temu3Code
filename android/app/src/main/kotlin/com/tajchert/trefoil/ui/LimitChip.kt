package com.tajchert.trefoil.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import kotlinx.coroutines.delay

/** The header indicator draws at most this many rings; more would not stay apart at 24dp. */
internal const val MaxLimitRings = 4

/** The rings on screen: the first [MaxLimitRings] arcs in the user's order. */
internal fun shownLimitArcs(arcs: List<LimitArc>): List<LimitArc> = arcs.take(MaxLimitRings)

/** The arc whose number the chip shows: the least left; equal shares go to the outer ring. */
internal fun tightestLimitArc(arcs: List<LimitArc>): LimitArc? = shownLimitArcs(arcs).minByOrNull { it.remainingPercent }

/** "Claude 10% left, too fast; Codex 40% left, on pace"; null without arcs. */
internal fun limitArcsSummary(arcs: List<LimitArc>): String? = shownLimitArcs(arcs).takeIf { it.isNotEmpty() }?.joinToString(l10n("; ", "；")) { arc ->
    if (arc.pace == LimitPace.Reached) "${arc.label} ${limitPaceLabel(arc.pace)}"
    else l10n("${arc.label} ${arc.remainingPercent}% left, ${limitPaceLabel(arc.pace)}", "${arc.label} 剩余 ${arc.remainingPercent}%，${limitPaceLabel(arc.pace)}")
}

internal fun limitArcsDescription(arcs: List<LimitArc>): String =
    limitArcsSummary(arcs)?.let { l10n("Limits and usage, $it", "额度与用量，$it") } ?: l10n("Limits and usage", "额度与用量")

internal fun limitArcsTooltip(arcs: List<LimitArc>): String =
    limitArcsSummary(arcs)?.let { l10n("Limits & usage · $it", "额度与用量 · $it") } ?: l10n("Limits & usage", "额度与用量")

/** How often the pace and the chosen window are taken again while the screen is visible. */
private const val LimitArcsRefreshMillis = 60_000L

/**
 * Arcs for the limit indicators. They are taken again when the provider list or the order changes and once a minute
 * while the screen is in the foreground, so a pace color does not go stale and a window that has reset gives way to
 * the next one. An unchanged result keeps its list instance, so the indicators skip recomposition.
 */
@Composable
internal fun rememberLimitArcs(providers: List<ProviderInstance>, order: List<String>): List<LimitArc> {
    var tick by remember { mutableLongStateOf(0L) }
    PlatformForegroundEffect(Unit) {
        while (true) { tick++; delay(LimitArcsRefreshMillis) }
    }
    val fixedClock = LocalFixedClock.current
    val arcs = remember(providers, order, tick, fixedClock) { limitArcs(providers, order, fixedClock ?: System.currentTimeMillis()) }
    val kept = remember { arrayOf(arcs) }
    if (kept[0] != arcs) kept[0] = arcs
    return kept[0]
}

private val LimitChipPillShape = RoundedCornerShape(16.dp)

@Composable
internal fun rememberLimitArcsTooltip(arcs: List<LimitArc>): String {
    val lang = appLanguageOverride
    return remember(arcs, lang) { limitArcsTooltip(arcs) }
}

/** One ring as drawn: the share left and its pace color. */
@Immutable
internal data class LimitRing(val percent: Int, val color: Color)

/**
 * Thread-list header entry to Limits & usage: one concentric ring per chosen quota (first is outermost) showing the share
 * left in its pace color. Without limit data it is the gauge icon alone.
 * Tap opens Limits & usage; long-press (when [onLongClick] is supplied) opens the per-ring picker directly.
 * The touch target is at least 48dp.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LimitChip(
    arcs: List<LimitArc>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    showPercent: Boolean = false,
) {
    val c = Tf.colors
    val lang = appLanguageOverride
    val haptics = LocalHapticFeedback.current
    val shown = remember(arcs) { shownLimitArcs(arcs) }
    val description = remember(arcs, lang) { limitArcsDescription(arcs) }
    val longClickLabel = if (onLongClick != null) tr("Choose quotas for each ring", "选择每一圈显示的额度") else null
    Box(
        modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .focusRing()
            .handPointer()
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClickLabel = longClickLabel,
                onLongClick = onLongClick?.let { handler ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        handler()
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.height(32.dp).background(c.s2, LimitChipPillShape).padding(horizontal = if (shown.isEmpty()) 9.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (shown.isEmpty()) Icon(TfIcons.Gauge, null, Modifier.size(18.dp), tint = c.muted)
            else {
                LimitRings(shown)
                if (showPercent) {
                    val remaining = tightestLimitArc(shown)?.remainingPercent
                    if (remaining != null) Text("$remaining%", style = TrefoilType.meta, color = c.text, maxLines = 1)
                }
            }
        }
    }
}

/** Stroke and gap (dp) per ring count, so one ring is not hair-thin and four still fit with a hole in the middle. */
private fun ringStroke(count: Int) = when (count) { 1 -> 3.5f; 2 -> 3f; 3 -> 2.5f; else -> 2f }
private fun ringGap(count: Int) = if (count <= 2) 1.5f else 1f
private fun ringsSize(count: Int) = when (count) { 1 -> 20; 2 -> 22; else -> 24 }

/**
 * Degrees to draw for a round-capped arc that should look [sweep] degrees long: each cap adds [capDegrees] past its end,
 * which on a tight inner ring is a large part of the circle. Null when the share is too small to hold two caps.
 */
internal fun roundCapSweep(sweep: Float, capDegrees: Float): Float? = when {
    sweep >= 360f -> 360f
    sweep - 2 * capDegrees > 0f -> sweep - 2 * capDegrees
    else -> null
}

/** The concentric rings for [arcs] (already limited to [shownLimitArcs]), pace-colored; shared by the header chip, rail, and ring picker. */
@Composable
internal fun LimitRings(
    arcs: List<LimitArc>,
    sizeDp: Dp? = null,
    highlightIndex: Int? = null,
) {
    val c = Tf.colors
    val rings = remember(arcs, c) { arcs.map { LimitRing(it.remainingPercent, it.pace.color(c)) } }
    LimitRingsCanvas(rings = rings, sizeDp = sizeDp, highlightIndex = highlightIndex)
}

private class CachedLimitRingGeometry(
    val drawColor: Color,
    val trackColor: Color,
    val topLeft: Offset,
    val arcSize: Size,
    val capDegrees: Float,
    val targetSweep: Float,
    val reached: Boolean,
)

@Composable
private fun LimitRingsCanvas(
    rings: List<LimitRing>,
    sizeDp: Dp? = null,
    highlightIndex: Int? = null,
) {
    val count = rings.size
    val baseSize = ringsSize(count).toFloat()
    val targetSize = sizeDp?.value ?: baseSize
    val scale = (targetSize / baseSize).coerceAtLeast(1f)
    val animationsOff = rememberAnimationsOff()
    val animatedSweeps: List<State<Float>>? = if (animationsOff) {
        null
    } else {
        val list = ArrayList<State<Float>>(MaxLimitRings)
        for (index in 0 until MaxLimitRings) {
            val target = if (index < rings.size) {
                360f * rings[index].percent.coerceIn(0, 100) / 100f
            } else {
                0f
            }
            list.add(
                animateFloatAsState(
                    targetValue = target,
                    animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                    label = "limitRingSweep$index",
                ),
            )
        }
        list
    }
    Spacer(
        Modifier
            .size(targetSize.dp)
            .drawWithCache {
                val width = (ringStroke(count) * scale).dp.toPx()
                val step = width + (ringGap(count) * scale).dp.toPx()
                val roundStroke = Stroke(width = width, cap = StrokeCap.Round)
                val buttStroke = Stroke(width = width, cap = StrokeCap.Butt)
                val geometries = Array(rings.size) { index ->
                    val (percent, color) = rings[index]
                    val dimmed = highlightIndex != null && highlightIndex != index
                    val drawColor = if (dimmed) color.copy(alpha = 0.28f) else color
                    val trackColor = drawColor.copy(alpha = if (dimmed) 0.12f else if (percent <= 0) 0.5f else 0.24f)
                    val inset = width / 2f + index * step
                    val topLeft = Offset(inset, inset)
                    val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                    val capDegrees = if (arcSize.width > 0f) {
                        Math.toDegrees((width / 2.0 / (arcSize.width / 2.0))).toFloat()
                    } else {
                        0f
                    }
                    CachedLimitRingGeometry(
                        drawColor = drawColor,
                        trackColor = trackColor,
                        topLeft = topLeft,
                        arcSize = arcSize,
                        capDegrees = capDegrees,
                        targetSweep = 360f * percent.coerceIn(0, 100) / 100f,
                        reached = percent <= 0,
                    )
                }
                onDrawBehind {
                    for (index in geometries.indices) {
                        val ring = geometries[index]
                        val sweep = (animatedSweeps?.getOrNull(index)?.value ?: ring.targetSweep).coerceIn(0f, 360f)
                        // An empty ring has only its track to carry the color, so that track is stronger.
                        drawArc(ring.trackColor, 0f, 360f, false, ring.topLeft, ring.arcSize, style = roundStroke)
                        val capped = roundCapSweep(sweep, ring.capDegrees)
                        when {
                            // A reached limit keeps a dot at 12 o'clock, so the ring still reads as a ring that ran out.
                            ring.reached && sweep <= 0.1f ->
                                drawArc(ring.drawColor, -90f, 0.1f, false, ring.topLeft, ring.arcSize, style = roundStroke)
                            // The caps are part of the length, so the arc starts and ends where the share does.
                            capped != null ->
                                drawArc(ring.drawColor, if (capped >= 360f) -90f else -90f + ring.capDegrees, capped, false, ring.topLeft, ring.arcSize, style = roundStroke)
                            // Too short for two round caps: a flat sliver of the true length.
                            sweep > 0f ->
                                drawArc(ring.drawColor, -90f, sweep, false, ring.topLeft, ring.arcSize, style = buttStroke)
                            else ->
                                drawArc(ring.drawColor, -90f, 0.1f, false, ring.topLeft, ring.arcSize, style = roundStroke)
                        }
                    }
                }
            },
    )
}

/** Severity of a "% left" value; retained for Watch usage surfaces. */
internal enum class LimitSeverity { Critical, Low, Healthy }

internal fun limitSeverity(remainingPercent: Int): LimitSeverity = when {
    remainingPercent <= 10 -> LimitSeverity.Critical
    remainingPercent <= 30 -> LimitSeverity.Low
    else -> LimitSeverity.Healthy
}

internal fun LimitSeverity.color(c: TrefoilColors): Color = when (this) {
    LimitSeverity.Critical -> c.red
    LimitSeverity.Low -> c.amber
    LimitSeverity.Healthy -> c.green
}

/** Lowest `remainingPercent` over the account-wide windows of all enabled providers; retained for Watch usage surfaces. */
internal fun tightestLimitPercent(providers: List<ProviderInstance>): Int? =
    providers.filter { it.enabled }
        .flatMap { p -> p.usageLimits?.windows.orEmpty().filterNot { isModelScopedWindow(p.driver, it) } }
        .minOfOrNull { it.remainingPercent }
