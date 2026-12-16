package com.tajchert.trefoil.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ContextWindowUsage
import com.tajchert.trefoil.core.model.ThreadDraft
import com.tajchert.trefoil.core.session.formatContextWindowTokens
import com.tajchert.trefoil.ui.adaptive.TfTooltip
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import java.text.NumberFormat
import kotlin.math.roundToInt

internal enum class ContextWindowTone { Normal, Warning, Critical }

internal fun contextWindowTone(usedPercentage: Float?): ContextWindowTone = when {
    usedPercentage == null -> ContextWindowTone.Normal
    usedPercentage >= 90f -> ContextWindowTone.Critical
    usedPercentage >= 75f -> ContextWindowTone.Warning
    else -> ContextWindowTone.Normal
}

internal fun contextWindowSummaryLabel(usage: ContextWindowUsage): String =
    usage.usedPercentage?.let { "${it.roundToInt().coerceIn(0, 100)}%" }
        ?: formatContextWindowTokens(usage.usedTokens)

internal fun contextWindowCompactAvailable(
    state: ClientState,
    draft: ThreadDraft?,
    waiting: Boolean,
    compacting: Boolean,
): Boolean =
    draft == null &&
        state.connection == ConnectionStatus.Connected &&
        state.canWrite &&
        !state.busy &&
        !waiting &&
        !compacting &&
        state.activeRunId == null &&
        state.messages.isNotEmpty()

/**
 * Concentric circular context-usage halo wrapped around the primary Send/Stop button in the
 * collapsed single-line composer stage. Saves horizontal toolbar width while keeping live context
 * pressure visible at a glance without intercepting button clicks.
 */
@Composable
internal fun ContextRingHalo(
    usage: ContextWindowUsage?,
    outerSize: Dp,
    strokeWidth: Dp = 2.2.dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val c = Tf.colors
    val tone = contextWindowTone(usage?.usedPercentage)
    val ringColor = when (tone) {
        ContextWindowTone.Normal -> c.accent
        ContextWindowTone.Warning -> c.amber
        ContextWindowTone.Critical -> c.red
    }
    val targetFraction = (usage?.usedPercentage?.div(100f) ?: 0.35f).coerceIn(0f, 1f)
    val animationsOff = rememberAnimationsOff()
    val animatedFractionState = if (animationsOff) {
        rememberUpdatedState(targetFraction)
    } else {
        animateFloatAsState(
            targetValue = targetFraction,
            animationSpec = tween(durationMillis = 260),
            label = "context-window-halo",
        )
    }

    Box(
        modifier = modifier
            .size(outerSize)
            .then(if (usage != null) Modifier.testTag("composer-context-halo") else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (usage != null) {
            val trackColor = c.line.copy(alpha = 0.85f)
            val indeterminate = usage.usedPercentage == null
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val strokePx = strokeWidth.toPx()
                        val inset = strokePx / 2f
                        val arcSize = Size(size.width - strokePx, size.height - strokePx)
                        val topLeft = Offset(inset, inset)
                        val arcStroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                        onDrawBehind {
                            drawArc(
                                color = trackColor,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = arcStroke,
                            )
                            val frac = animatedFractionState.value.coerceIn(0f, 1f)
                            val sweep = if (indeterminate) 110f else (frac * 360f).coerceAtLeast(if (frac > 0f) 14f else 0f)
                            if (sweep > 0f) {
                                drawArc(
                                    color = ringColor,
                                    startAngle = -90f,
                                    sweepAngle = sweep,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = arcStroke,
                                )
                            }
                        }
                    },
            )
        }
        content()
    }
}

/**
 * Circular context-usage dial button placed in the top-right corner of the expanded composer,
 * matching the exact diameter (`44dp` phone / `48dp` desktop) and trailing alignment of the
 * primary Send/Stop button below it.
 */
@Composable
internal fun ComposerContextRingButton(
    usage: ContextWindowUsage,
    buttonSize: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val tone = contextWindowTone(usage.usedPercentage)
    val ringColor = when (tone) {
        ContextWindowTone.Normal -> c.accent
        ContextWindowTone.Warning -> c.amber
        ContextWindowTone.Critical -> c.red
    }
    val containerColor = when (tone) {
        ContextWindowTone.Normal -> c.s2.copy(alpha = 0.65f)
        ContextWindowTone.Warning -> c.amberSoft
        ContextWindowTone.Critical -> c.red.copy(alpha = 0.14f)
    }
    val textColor = when (tone) {
        ContextWindowTone.Normal -> c.text
        ContextWindowTone.Warning -> c.amber
        ContextWindowTone.Critical -> c.red
    }

    val summary = contextWindowSummaryLabel(usage)
    val usedFormatted = formatContextWindowTokens(usage.usedTokens)
    val maxFormatted = usage.maxTokens?.let(::formatContextWindowTokens)
    val tooltipText = if (maxFormatted != null && usage.usedPercentage != null) {
        tr(
            "Context: $summary ($usedFormatted / $maxFormatted) · Click for details",
            "上下文：$summary（$usedFormatted / $maxFormatted）· 点击查看详情",
        )
    } else {
        tr(
            "Context: $usedFormatted tokens · Click for details",
            "上下文：已用 $usedFormatted tokens · 点击查看详情",
        )
    }
    val targetFraction = (usage.usedPercentage?.div(100f) ?: 0.35f).coerceIn(0f, 1f)
    val animationsOff = rememberAnimationsOff()
    val animatedFractionState = if (animationsOff) {
        rememberUpdatedState(targetFraction)
    } else {
        animateFloatAsState(
            targetValue = targetFraction,
            animationSpec = tween(durationMillis = 260),
            label = "context-window-ring",
        )
    }
    val trackColor = c.line.copy(alpha = 0.85f)
    val indeterminate = usage.usedPercentage == null

    TfTooltip(tooltipText) {
        Surface(
            shape = CircleShape,
            color = containerColor,
            modifier = modifier
                .size(buttonSize)
                .clip(CircleShape)
                .semantics {
                    contentDescription = tooltipText
                    role = Role.Button
                }
                .focusRing(CircleShape)
                .handPointer(true)
                .clickable(role = Role.Button, onClick = onClick)
                .testTag("composer-context-ring"),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Spacer(
                    Modifier
                        .fillMaxSize()
                        .padding(2.dp)
                        .drawWithCache {
                            val strokePx = 2.4.dp.toPx()
                            val inset = strokePx / 2f
                            val arcSize = Size(size.width - strokePx, size.height - strokePx)
                            val topLeft = Offset(inset, inset)
                            val arcStroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                            onDrawBehind {
                                drawArc(
                                    color = trackColor,
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = arcStroke,
                                )
                                val frac = animatedFractionState.value.coerceIn(0f, 1f)
                                val sweep = if (indeterminate) 110f else (frac * 360f).coerceAtLeast(if (frac > 0f) 14f else 0f)
                                if (sweep > 0f) {
                                    drawArc(
                                        color = ringColor,
                                        startAngle = -90f,
                                        sweepAngle = sweep,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = arcStroke,
                                    )
                                }
                            }
                        },
                )
                RollingNumericText(
                    text = summary,
                    style = TrefoilType.meta.copy(
                        fontSize = if (buttonSize >= 48.dp) 11.5.sp else 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = textColor,
                )
            }
        }
    }
}

@Composable
internal fun ContextWindowDetailDialog(
    usage: ContextWindowUsage,
    canCompact: Boolean,
    compacting: Boolean,
    onCompact: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    val tone = contextWindowTone(usage.usedPercentage)
    val accentColor = when (tone) {
        ContextWindowTone.Normal -> c.accent
        ContextWindowTone.Warning -> c.amber
        ContextWindowTone.Critical -> c.red
    }
    val badgeBg = when (tone) {
        ContextWindowTone.Normal -> c.accentSoft
        ContextWindowTone.Warning -> c.amberSoft
        ContextWindowTone.Critical -> c.red.copy(alpha = 0.14f)
    }
    val formatter = NumberFormat.getIntegerInstance()
    val pctRounded = usage.usedPercentage?.roundToInt()?.coerceIn(0, 100)
    val usedShort = formatContextWindowTokens(usage.usedTokens)
    val maxShort = usage.maxTokens?.let(::formatContextWindowTokens)
    val remainingShort = usage.remainingTokens?.let(::formatContextWindowTokens)
    val threshold = usage.autoCompactThreshold
    val thresholdFraction = if (threshold != null && usage.maxTokens != null && usage.maxTokens!! > 0L && threshold < usage.maxTokens!!) {
        (threshold.toFloat() / usage.maxTokens!!.toFloat()).coerceIn(0.05f, 0.98f)
    } else null

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.sheet,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr("Context window", "上下文窗口"),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                )
                if (pctRounded != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = badgeBg,
                    ) {
                        RollingNumericText(
                            text = tr("$pctRounded% used", "已用 $pctRounded%"),
                            style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("context-window-detail-dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    RollingNumericText(
                        text = if (maxShort != null) "$usedShort / $maxShort" else tr("$usedShort tokens", "$usedShort tokens"),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = c.text,
                    )
                    val detailLine = buildString {
                        append(formatter.format(usage.usedTokens))
                        if (usage.maxTokens != null) {
                            append(" / ")
                            append(formatter.format(usage.maxTokens))
                        }
                        append(" tokens")
                        if (remainingShort != null) {
                            append(" · ")
                            append(tr("$remainingShort left", "剩余 $remainingShort"))
                        }
                    }
                    Text(
                        text = detailLine,
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                }

                if (usage.usedPercentage != null) {
                    ContextProgressBar(
                        fraction = (usage.usedPercentage!! / 100f).coerceIn(0f, 1f),
                        thresholdFraction = thresholdFraction,
                        trackColor = c.s2,
                        fillColor = accentColor,
                        tickColor = c.muted,
                    )
                }

                if (threshold != null && threshold > 0L) {
                    val thresholdShort = formatContextWindowTokens(threshold)
                    Text(
                        text = tr(
                            "Auto-compaction threshold: ~$thresholdShort tokens",
                            "自动压缩阈值：约 $thresholdShort tokens",
                        ),
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                }

                val breakdown = buildList {
                    usage.inputTokens?.let { add(tr("Input", "输入") to formatter.format(it)) }
                    usage.cachedInputTokens?.let { cached ->
                        val cacheLabel = usage.inputTokens?.takeIf { it > 0L }?.let { totalIn ->
                            val hit = ((cached.toDouble() / totalIn.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
                            "${formatter.format(cached)} ($hit%)"
                        } ?: formatter.format(cached)
                        add(tr("Cached input", "缓存命中") to cacheLabel)
                    }
                    usage.outputTokens?.let { add(tr("Output", "输出") to formatter.format(it)) }
                    usage.reasoningOutputTokens?.takeIf { it > 0L }?.let {
                        add(tr("Reasoning", "思考输出") to formatter.format(it))
                    }
                }
                if (breakdown.isNotEmpty()) {
                    HorizontalDivider(color = c.line)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        breakdown.forEach { (label, value) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(label, style = TrefoilType.meta, color = c.muted)
                                RollingNumericText(
                                    text = value,
                                    style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                                    color = c.text,
                                )
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("Close", "关闭"))
            }
        },
        confirmButton = {
            FilledTonalButton(
                onClick = {
                    onDismiss()
                    onCompact()
                },
                enabled = canCompact,
                modifier = Modifier.testTag("context-window-compact-button"),
            ) {
                Text(
                    if (compacting) tr("Compacting…", "压缩中…")
                    else tr("Compact (/compact)", "压缩上下文 (/compact)"),
                )
            }
        },
    )
}

@Composable
private fun ContextProgressBar(
    fraction: Float,
    thresholdFraction: Float?,
    trackColor: Color,
    fillColor: Color,
    tickColor: Color,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val barHeight = 6.dp.toPx()
        val topY = (size.height - barHeight) / 2f
        val radius = CornerRadius(barHeight / 2f, barHeight / 2f)
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, topY),
            size = Size(size.width, barHeight),
            cornerRadius = radius,
        )
        val fillWidth = (size.width * fraction.coerceIn(0f, 1f)).coerceAtLeast(if (fraction > 0f) barHeight else 0f)
        if (fillWidth > 0f) {
            drawRoundRect(
                color = fillColor,
                topLeft = Offset(0f, topY),
                size = Size(fillWidth, barHeight),
                cornerRadius = radius,
            )
        }
        if (thresholdFraction != null) {
            val tickX = size.width * thresholdFraction
            drawLine(
                color = tickColor,
                start = Offset(tickX, 0f),
                end = Offset(tickX, size.height),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}
