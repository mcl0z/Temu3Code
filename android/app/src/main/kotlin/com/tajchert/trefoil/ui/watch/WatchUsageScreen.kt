package com.tajchert.trefoil.ui.watch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import kotlinx.coroutines.delay

/** Tightest remaining percentage across all windows of a single provider (including model-scoped windows). */
internal fun watchProviderTightestPercent(provider: ProviderInstance): Int? =
    provider.usageLimits?.windows?.minOfOrNull { it.remainingPercent }

/** Overall tightest remaining percentage across enabled providers (falls back to model-scoped windows if no account-wide window exists). */
internal fun watchOverallTightestPercent(providers: List<ProviderInstance>): Int? =
    tightestLimitPercent(providers)
        ?: providers.filter { it.enabled }.mapNotNull(::watchProviderTightestPercent).minOfOrNull { it }

internal fun watchLimitTint(remainingPercent: Int, c: TrefoilColors): Color =
    limitSeverity(remainingPercent).color(c)

private fun watchLocalizedLimitsNotice(limits: ProviderUsageLimits): String? {
    if (limits.needsUsageAccess) {
        return l10n("Allow usage access in Settings to show limits.", "请在 T3 Code 设置中允许用量访问权限以查看额度。")
    }
    return when (limits.unavailableReason) {
        "unsupported" -> limits.unavailableMessage ?: l10n("This account has no subscription limits.", "此账号无订阅额度限制。")
        "probeFailed" -> limits.unavailableMessage ?: l10n("Could not read limits.", "暂时无法读取额度信息。")
        else -> if (limits.windows.isEmpty()) l10n("No limits reported.", "暂无上报的额度数据。") else null
    }
}

/** Compact circular ring gauge showing remaining model quota percentage on Watch home / chips. */
@Composable
internal fun WatchQuotaRingIcon(
    percent: Int,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 13.dp,
) {
    val track = Tf.colors.s3
    val sweep = (percent.coerceIn(0, 100) / 100f) * 360f
    Canvas(modifier.size(size)) {
        val strokePx = 2.dp.toPx()
        val inset = strokePx / 2f
        val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
        drawArc(
            color = track,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
        if (sweep > 0f) {
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun WatchQuotaBar(
    share: Float,
    color: Color,
    modifier: Modifier = Modifier,
    tick: Float? = null,
    height: Dp = 6.dp,
) {
    val track = Tf.colors.s3
    val tickColor = Tf.colors.text.copy(alpha = 0.85f)
    Canvas(modifier.fillMaxWidth().height(height)) {
        val radius = CornerRadius(height.toPx() / 2f)
        drawRoundRect(track, cornerRadius = radius)
        val clamped = share.coerceIn(0f, 1f)
        if (clamped > 0f) {
            drawRoundRect(color, size = Size(size.width * clamped, size.height), cornerRadius = radius)
        }
        tick?.let {
            val x = (size.width * it.coerceIn(0f, 1f)).coerceIn(1.dp.toPx(), (size.width - 1.dp.toPx()).coerceAtLeast(1.dp.toPx()))
            drawLine(tickColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5.dp.toPx())
        }
    }
}

/**
 * Full-screen Watch "Model limits & quota" screen: displays every enabled provider's remaining
 * model/window quota bars, pace hints, and live reset countdowns.
 */
@Composable
internal fun WatchUsageScreen(
    state: ClientState,
    usage: UsageUiState,
    onOpenUsage: () -> Unit,
    onRefreshUsage: () -> Unit,
    onBack: () -> Unit,
    limitOrder: List<String> = emptyList(),
    onLimitOrderChange: ((List<String>) -> Unit)? = null,
) {
    val c = Tf.colors
    val listState = rememberLazyListState()
    val offlineNotice = usageOfflineNotice(state.connection, state.canReadUsage)
    val offline = offlineNotice != null

    LaunchedEffect(state.connection, state.canReadUsage) {
        if (!offline) onOpenUsage()
    }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    PlatformForegroundEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L)
        }
    }

    // Optimistically hold a move until the saved order catches up so rapid taps never snap back.
    var pendingOrder by remember { mutableStateOf<List<String>?>(null) }
    SideEffect { if (pendingOrder == limitOrder) pendingOrder = null }
    val currentOrder = pendingOrder ?: limitOrder
    val visibleProviders = remember(state.providers, currentOrder) {
        orderLimitProviders(state.providers, currentOrder)
    }
    val visibleIds = remember(visibleProviders) { visibleProviders.map { it.instanceId } }
    val reorderable = onLimitOrderChange != null && visibleProviders.size >= 2
    val tightestWindow = remember(visibleProviders) {
        visibleProviders.flatMap { it.usageLimits?.windows.orEmpty() }.minByOrNull { it.remainingPercent }
    }
    val tightest = tightestWindow?.remainingPercent ?: remember(state.providers) { watchOverallTightestPercent(state.providers) }
    val headerDotColor = tightestWindow?.let { limitPace(it, now).color(c) }
        ?: tightest?.let { watchLimitTint(it, c) }
        ?: c.muted
    val freshness = remember(visibleProviders, now) {
        usageFreshness(visibleProviders.mapNotNull { it.usageLimits }, now)
    }

    WatchPageScaffold(
        title = tr("Limits", "模型额度"),
        subtitle = tightest?.let { tr("Lowest $it% left", "最低剩余 $it%") }
            ?: state.environment?.name,
        statusDotColor = headerDotColor,
        onBack = onBack,
        listState = listState,
        itemSpacing = 8.dp,
        trailing = if (!offline) {
            {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(c.s2)
                        .clickable(enabled = !usage.limitsRefreshing, onClick = onRefreshUsage),
                    contentAlignment = Alignment.Center,
                ) {
                    if (usage.limitsRefreshing) {
                        WorkingSpinner(size = 13.dp, animated = !rememberAnimationsOff())
                    } else {
                        Icon(TfIcons.Refresh, tr("Refresh", "刷新"), Modifier.size(14.dp), tint = c.text)
                    }
                }
            }
        } else null,
    ) {
        if (!offline && (usage.limitsRefreshing || usage.refreshing)) {
            item(key = "wu-loading", contentType = "loading") {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(2.dp),
                    color = c.accent,
                    trackColor = c.s2,
                )
            }
        }

        offlineNotice?.let { notice ->
            item(key = "wu-offline", contentType = "note") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.s1,
                    border = BorderStroke(1.dp, c.amber.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = notice,
                        style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                        color = c.amber,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }

        if (!offline) {
            usage.limitsError?.takeIf { it.isNotBlank() }?.let { err ->
                item(key = "wu-error", contentType = "note") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = c.s1,
                        border = BorderStroke(1.dp, c.red.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                            color = c.red,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        if (visibleProviders.isEmpty()) {
            item(key = "wu-empty", contentType = "empty") {
                WatchCenteredNotice(
                    title = if (offline) tr("No cached limits", "暂无缓存额度") else tr("No limits reported", "暂无模型额度数据"),
                    body = if (offline) {
                        tr("Connect to a machine to refresh model quota.", "连接设备后即可获取最新模型剩余额度。")
                    } else {
                        tr("Enabled providers have not reported quota windows yet.", "当前启用的服务商暂未上报额度窗口。")
                    },
                    actionLabel = if (!offline) tr("Refresh", "重新获取") else null,
                    onAction = if (!offline) onRefreshUsage else null,
                )
            }
        } else {
            itemsIndexed(visibleProviders, key = { _, it -> "wu-prov:${it.instanceId}" }, contentType = { _, _ -> "limit-card" }) { index, provider ->
                WatchProviderLimitCard(
                    provider = provider,
                    showCheckedAgo = freshness == UsageFreshness.PerProvider,
                    now = now,
                    orderIndex = index,
                    reorderable = reorderable,
                    canMoveUp = reorderable && index > 0,
                    canMoveDown = reorderable && index < visibleProviders.lastIndex,
                    onMoveUp = {
                        val moved = moveLimitOrder(currentOrder, visibleIds, index, index - 1)
                        pendingOrder = moved
                        onLimitOrderChange?.invoke(moved)
                    },
                    onMoveDown = {
                        val moved = moveLimitOrder(currentOrder, visibleIds, index, index + 1)
                        pendingOrder = moved
                        onLimitOrderChange?.invoke(moved)
                    },
                )
            }

            (freshness as? UsageFreshness.Shared)?.let { shared ->
                item(key = "wu-freshness", contentType = "note") {
                    Text(
                        text = shared.text,
                        style = TrefoilType.meta.copy(fontSize = 10.sp),
                        color = c.muted,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    )
                }
            }
        }

        if (!offline) {
            item(key = "wu-refresh-btn", contentType = "action") {
                WatchActionPill(
                    label = if (usage.limitsRefreshing) tr("Refreshing…", "正在刷新…") else tr("Refresh limits", "刷新模型额度"),
                    icon = TfIcons.Refresh,
                    enabled = !usage.limitsRefreshing,
                    onClick = onRefreshUsage,
                )
            }
        }
    }
}

@Composable
private fun WatchProviderLimitCard(
    provider: ProviderInstance,
    showCheckedAgo: Boolean,
    now: Long,
    orderIndex: Int = 0,
    reorderable: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
) {
    val c = Tf.colors
    val limits = provider.usageLimits ?: return
    val tightestWindow = remember(limits) { limits.windows.minByOrNull { it.remainingPercent } }
    val lowest = tightestWindow?.remainingPercent
    val cardPace = tightestWindow?.let { limitPace(it, now) }
    val borderTint = when (cardPace) {
        LimitPace.Reached -> c.red.copy(alpha = 0.55f)
        LimitPace.TooFast -> c.amber.copy(alpha = 0.5f)
        LimitPace.OnPace, null -> c.line
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = c.s1,
        border = BorderStroke(1.dp, borderTint),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                ProviderMark(provider.driver, null, Modifier.size(16.dp))
                Text(
                    text = provider.displayName?.takeIf { it.isNotBlank() } ?: providerDisplayName(provider),
                    style = TrefoilType.rowTitle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (lowest != null && cardPace != null) {
                    val tint = cardPace.color(c)
                    Text(
                        text = "$lowest%",
                        style = TrefoilType.meta.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = tint,
                        maxLines = 1,
                    )
                }
            }

            limits.windows.forEach { window ->
                WatchLimitWindowRow(window = window, now = now)
            }

            if (limits.windows.isEmpty()) {
                watchLocalizedLimitsNotice(limits)?.let { note ->
                    Text(
                        text = note,
                        style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                        color = c.muted,
                    )
                }
            }

            if (showCheckedAgo) {
                usageCheckedAgo(limits.checkedAt, now)?.let { ago ->
                    Text(
                        text = ago,
                        style = TrefoilType.meta.copy(fontSize = 9.5.sp),
                        color = c.muted,
                    )
                }
            }

            if (reorderable) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "#${orderIndex + 1}",
                        style = TrefoilType.meta.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                        color = c.muted,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable(enabled = canMoveUp, onClick = onMoveUp),
                            shape = CircleShape,
                            color = c.s2,
                            border = BorderStroke(1.dp, if (canMoveUp) c.line else c.line.copy(alpha = 0.4f)),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = TfIcons.ArrowUp,
                                    contentDescription = tr("Move up", "上移"),
                                    modifier = Modifier.size(14.dp),
                                    tint = if (canMoveUp) c.text else c.muted.copy(alpha = 0.4f),
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable(enabled = canMoveDown, onClick = onMoveDown),
                            shape = CircleShape,
                            color = c.s2,
                            border = BorderStroke(1.dp, if (canMoveDown) c.line else c.line.copy(alpha = 0.4f)),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = TfIcons.ArrowDown,
                                    contentDescription = tr("Move down", "下移"),
                                    modifier = Modifier.size(14.dp),
                                    tint = if (canMoveDown) c.text else c.muted.copy(alpha = 0.4f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchLimitWindowRow(
    window: UsageLimitWindow,
    now: Long,
) {
    val c = Tf.colors
    val remaining = window.remainingPercent
    val tint = limitPace(window, now).color(c)
    val reached = usageLimitReached(window)
    val remainingLabel = usageRemainingLabel(window)
    val tick = if (reached) null else usageElapsedShare(window, now)?.let { (1.0 - it).toFloat() }
    val detailLine = if (reached) {
        usageResetLabel(window, now)
    } else {
        listOfNotNull(usagePace(window, now), formatUsageReset(window, now))
            .joinToString(" · ")
            .takeIf { it.isNotEmpty() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = window.label,
                style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                color = c.text.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = remainingLabel,
                style = TrefoilType.meta.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = tint,
                maxLines = 1,
            )
        }
        WatchQuotaBar(
            share = if (reached) 1f else remaining / 100f,
            color = tint,
            tick = tick,
            height = 5.dp,
        )
        if (!detailLine.isNullOrBlank()) {
            Text(
                text = detailLine,
                style = TrefoilType.meta.copy(fontSize = 9.5.sp),
                color = if (reached) c.text.copy(alpha = 0.85f) else c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Compact inline quota strip shown inside [WatchModelPickerScreen] for the active provider so
 * users immediately see remaining model/account quota before switching models.
 */
@Composable
internal fun WatchProviderQuotaStrip(
    provider: ProviderInstance,
    onOpenUsage: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val limits = provider.usageLimits ?: return
    if (limits.windows.isEmpty()) return
    val now = remember(limits.checkedAt) { System.currentTimeMillis() }
    val tightestWindow = remember(limits) { limits.windows.minByOrNull { it.remainingPercent } }
    val stripPace = tightestWindow?.let { limitPace(it, now) } ?: LimitPace.OnPace
    val borderColor = when (stripPace) {
        LimitPace.Reached -> c.red.copy(alpha = 0.55f)
        LimitPace.TooFast -> c.amber.copy(alpha = 0.45f)
        LimitPace.OnPace -> c.line
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .let { if (onOpenUsage != null) it.clickable(onClick = onOpenUsage) else it },
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(TfIcons.Gauge, null, Modifier.size(12.dp), tint = stripPace.color(c))
                Text(
                    text = tr("Quota", "剩余额度"),
                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    modifier = Modifier.weight(1f),
                )
                if (onOpenUsage != null) {
                    Text(
                        text = tr("All", "全部"),
                        style = TrefoilType.meta.copy(fontSize = 10.sp),
                        color = c.muted,
                    )
                    Icon(TfIcons.ChevronRight, null, Modifier.size(12.dp), tint = c.muted)
                }
            }
            limits.windows.forEach { window ->
                val remaining = window.remainingPercent
                val tint = limitPace(window, now).color(c)
                val reached = usageLimitReached(window)
                val reset = formatUsageReset(window, now)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = window.label,
                            style = TrefoilType.meta.copy(fontSize = 10.sp),
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (reached) tr("0% · full", "0%") else "$remaining%",
                            style = TrefoilType.meta.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = tint,
                            maxLines = 1,
                        )
                        if (!reset.isNullOrBlank()) {
                            Text(
                                text = "· $reset",
                                style = TrefoilType.meta.copy(fontSize = 9.5.sp),
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    WatchQuotaBar(
                        share = if (reached) 1f else remaining / 100f,
                        color = tint,
                        height = 4.dp,
                    )
                }
            }
        }
    }
}
