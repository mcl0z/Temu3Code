package com.tajchert.trefoil.ui.watch

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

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
    val animationsOff = rememberAnimationsOff()
    val density = LocalDensity.current
    val strokePx = remember(density) { with(density) { 2.dp.toPx() } }
    val ringStroke = remember(strokePx) { Stroke(width = strokePx, cap = StrokeCap.Round) }
    val targetSweep = (percent.coerceIn(0, 100) / 100f) * 360f
    val sweep = animateFloatAsState(
        targetValue = targetSweep,
        animationSpec = if (animationsOff) snap() else TfMotion.SpatialSpring,
        label = "watchQuotaRingSweep",
    )
    Canvas(modifier.size(size)) {
        val inset = strokePx / 2f
        val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
        drawArc(
            color = track,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = ringStroke,
        )
        val sweepDeg = sweep.value
        if (sweepDeg > 0f) {
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = sweepDeg,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = ringStroke,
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
    val animationsOff = rememberAnimationsOff()
    val animatedShare = animateFloatAsState(
        targetValue = share.coerceIn(0f, 1f),
        animationSpec = if (animationsOff) snap() else TfMotion.SpatialSpring,
        label = "watchQuotaBarShare",
    )
    Canvas(modifier.fillMaxWidth().height(height)) {
        val radius = CornerRadius(height.toPx() / 2f)
        drawRoundRect(track, cornerRadius = radius)
        val clamped = animatedShare.value.coerceIn(0f, 1f)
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
    val animationsOff = rememberAnimationsOff()
    val listState = rememberLazyListState()
    val offlineNotice = usageOfflineNotice(state.connection, state.canReadUsage)
    val offline = offlineNotice != null

    LaunchedEffect(state.connection, state.canReadUsage) {
        if (!offline) onOpenUsage()
    }

    // Isolated minute clock aligned to minute boundaries so parent WatchUsageScreen never recomposes on ticks.
    val minuteClock = remember { mutableLongStateOf(System.currentTimeMillis()) }
    PlatformForegroundEffect(Unit) {
        while (isActive) {
            val currentMs = System.currentTimeMillis()
            minuteClock.longValue = currentMs
            val remainingMs = (60_000L - Math.floorMod(currentMs, 60_000L)).coerceIn(1_000L, 60_000L)
            delay(remainingMs)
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
    val limitArcs = rememberLimitArcs(state.providers, currentOrder)
    val shownArcs = remember(limitArcs) { shownLimitArcs(limitArcs) }
    val customRings = remember(currentOrder) { hasCustomLimitRings(currentOrder) }
    val tightestWindow = remember(visibleProviders) {
        visibleProviders.flatMap { it.usageLimits?.windows.orEmpty() }.minByOrNull { it.remainingPercent }
    }
    val tightest = tightestWindow?.remainingPercent ?: remember(state.providers) { watchOverallTightestPercent(state.providers) }
    val snapshotNow = remember(visibleProviders) { System.currentTimeMillis() }
    val ringSlots = remember(state.providers, currentOrder, snapshotNow) {
        effectiveLimitRingSlots(state.providers, currentOrder, snapshotNow)
    }
    val ringOptions = remember(state.providers, currentOrder, snapshotNow) {
        availableLimitRingOptions(state.providers, currentOrder, snapshotNow)
    }
    var configuringRings by remember { mutableStateOf(false) }
    var selectedRingIndex by remember { mutableIntStateOf(0) }
    val headerDotColor = tightestWindow?.let { limitPace(it, snapshotNow).color(c) }
        ?: tightest?.let { watchLimitTint(it, c) }
        ?: c.muted
    val showPerProviderCheckedAgo = remember(visibleProviders) {
        usageFreshness(visibleProviders.mapNotNull { it.usageLimits }, snapshotNow) == UsageFreshness.PerProvider
    }
    val itemFadeInSpec = remember(animationsOff) {
        if (animationsOff) null else tween<Float>(durationMillis = 170, easing = EmphasizedDecelerate)
    }
    val itemFadeOutSpec = remember(animationsOff) {
        if (animationsOff) null else tween<Float>(durationMillis = 130, easing = EmphasizedAccelerate)
    }
    val itemPlacementSpec = remember(animationsOff) {
        if (animationsOff) null else TfMotion.SpatialIntOffsetSpring
    }

    val sharedSpinnerAngle = rememberSharedWorkingSpinnerAngle(!offline && usage.limitsRefreshing)
    CompositionLocalProvider(LocalSharedWorkingSpinnerAngle provides sharedSpinnerAngle) {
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
                        .tactileSpringPress(enabled = !usage.limitsRefreshing, pressedScale = 0.90f)
                        .clip(CircleShape)
                        .background(c.s2)
                        .clickable(enabled = !usage.limitsRefreshing, onClick = onRefreshUsage),
                    contentAlignment = Alignment.Center,
                ) {
                    if (usage.limitsRefreshing) {
                        WorkingSpinner(size = 13.dp, animated = !animationsOff)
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
            if (shownArcs.isNotEmpty() || ringOptions.isNotEmpty()) {
                item(key = "wu-rings-hero", contentType = "rings-hero") {
                    WatchLimitRingsHeroCard(
                        shownArcs = shownArcs,
                        slots = ringSlots,
                        options = ringOptions,
                        custom = customRings,
                        configuring = configuringRings,
                        selectedRingIndex = selectedRingIndex,
                        canConfigure = onLimitOrderChange != null && ringOptions.isNotEmpty(),
                        onToggleConfigure = {
                            configuringRings = !configuringRings
                            if (configuringRings) selectedRingIndex = selectedRingIndex.coerceIn(0, MaxLimitRings - 1)
                        },
                        onSelectRing = { selectedRingIndex = it.coerceIn(0, MaxLimitRings - 1) },
                        onPickOption = { chosen ->
                            val nextSlots = assignLimitRingSlot(ringSlots, selectedRingIndex, chosen)
                            val updated = withCustomLimitRingSlots(currentOrder, nextSlots)
                            pendingOrder = updated
                            onLimitOrderChange?.invoke(updated)
                        },
                        onResetAuto = {
                            val updated = withCustomLimitRingSlots(currentOrder, null)
                            pendingOrder = updated
                            onLimitOrderChange?.invoke(updated)
                        },
                    )
                }
            }
            itemsIndexed(visibleProviders, key = { _, it -> "wu-prov:${it.instanceId}" }, contentType = { _, _ -> "limit-card" }) { index, provider ->
                WatchProviderLimitCard(
                    provider = provider,
                    showCheckedAgo = showPerProviderCheckedAgo,
                    minuteClock = minuteClock,
                    orderIndex = index,
                    reorderable = reorderable,
                    canMoveUp = reorderable && index > 0,
                    canMoveDown = reorderable && index < visibleProviders.lastIndex,
                    modifier = Modifier.animateItem(
                        fadeInSpec = itemFadeInSpec,
                        placementSpec = itemPlacementSpec,
                        fadeOutSpec = itemFadeOutSpec,
                    ),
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

            if (!showPerProviderCheckedAgo) {
                item(key = "wu-freshness", contentType = "note") {
                    WatchSharedUsageFreshnessNote(
                        providers = visibleProviders,
                        minuteClock = minuteClock,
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
}

@Composable
private fun WatchSharedUsageFreshnessNote(
    providers: List<ProviderInstance>,
    minuteClock: State<Long>,
) {
    val c = Tf.colors
    val now = minuteClock.value
    val shared = remember(providers, now) {
        usageFreshness(providers.mapNotNull { it.usageLimits }, now) as? UsageFreshness.Shared
    }
    if (shared != null) {
        RollingNumericText(
            text = shared.text,
            style = TrefoilType.meta.copy(fontSize = 10.sp),
            color = c.muted,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun WatchProviderCheckedAgoNote(
    checkedAt: String,
    minuteClock: State<Long>,
) {
    val c = Tf.colors
    val now = minuteClock.value
    val ago = remember(checkedAt, now) { checkedAt?.let { usageCheckedAgo(it, now) } }
    if (ago != null) {
        RollingNumericText(
            text = ago,
            style = TrefoilType.meta.copy(fontSize = 9.5.sp),
            color = c.muted,
        )
    }
}

@Composable
private fun WatchProviderLimitCard(
    provider: ProviderInstance,
    showCheckedAgo: Boolean,
    minuteClock: State<Long>,
    orderIndex: Int = 0,
    reorderable: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    modifier: Modifier = Modifier,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
) {
    val c = Tf.colors
    val limits = provider.usageLimits ?: return
    val tightestWindow = remember(limits) { limits.windows.minByOrNull { it.remainingPercent } }
    val lowest = tightestWindow?.remainingPercent
    val snapshotNow = remember(limits) { System.currentTimeMillis() }
    val cardPace = tightestWindow?.let { limitPace(it, snapshotNow) }
    val borderTint = when (cardPace) {
        LimitPace.Reached -> c.red.copy(alpha = 0.55f)
        LimitPace.TooFast -> c.amber.copy(alpha = 0.5f)
        LimitPace.OnPace, null -> c.line
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = c.s1,
        border = BorderStroke(1.dp, borderTint),
        modifier = modifier.fillMaxWidth(),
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
                    RollingNumberText(
                        value = lowest,
                        suffix = "%",
                        style = TrefoilType.meta.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = tint,
                    )
                }
            }

            limits.windows.forEach { window ->
                WatchLimitWindowRow(window = window, minuteClock = minuteClock)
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
                WatchProviderCheckedAgoNote(
                    checkedAt = limits.checkedAt,
                    minuteClock = minuteClock,
                )
            }

            if (reorderable) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    RollingNumberText(
                        value = orderIndex + 1,
                        prefix = "#",
                        style = TrefoilType.meta.copy(fontSize = 10.sp),
                        color = c.muted,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier
                                .size(32.dp)
                                .tactileSpringPress(enabled = canMoveUp, pressedScale = 0.90f)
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
                                .tactileSpringPress(enabled = canMoveDown, pressedScale = 0.90f)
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
    minuteClock: State<Long>,
) {
    val c = Tf.colors
    val now = minuteClock.value
    val remaining = window.remainingPercent
    val tint = limitPace(window, now).color(c)
    val reached = usageLimitReached(window)
    val remainingLabel = usageRemainingLabel(window)
    val tick = if (reached) null else usageElapsedShare(window, now)?.let { (1.0 - it).toFloat() }
    val detailLine = remember(window, now, reached) {
        if (reached) {
            usageResetLabel(window, now)
        } else {
            listOfNotNull(usagePace(window, now), formatUsageReset(window, now))
                .joinToString(" · ")
                .takeIf { it.isNotEmpty() }
        }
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
            RollingNumericText(
                text = remainingLabel,
                style = TrefoilType.meta.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = tint,
            )
        }
        WatchQuotaBar(
            share = if (reached) 1f else remaining / 100f,
            color = tint,
            tick = tick,
            height = 5.dp,
        )
        if (!detailLine.isNullOrBlank()) {
            RollingNumericText(
                text = detailLine,
                style = TrefoilType.meta.copy(fontSize = 9.5.sp),
                color = if (reached) c.text.copy(alpha = 0.85f) else c.muted,
                overflow = TextOverflow.Ellipsis,
                allowTrailingEllipsis = true,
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
            .tactileSpringPress(enabled = onOpenUsage != null, pressedScale = 0.96f)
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
                        RollingNumericText(
                            text = if (reached) tr("0% · full", "0%") else "$remaining%",
                            style = TrefoilType.meta.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = tint,
                        )
                        if (!reset.isNullOrBlank()) {
                            RollingNumericText(
                                text = "· $reset",
                                style = TrefoilType.meta.copy(fontSize = 9.5.sp),
                                color = c.muted,
                                overflow = TextOverflow.Ellipsis,
                                allowTrailingEllipsis = true,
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

/**
 * Watch-native concentric rings summary card (matching mobile's [LimitRings]) with optional inline
 * per-ring selector designed for round screens and rotary scrolling.
 */
@Composable
private fun WatchLimitRingsHeroCard(
    shownArcs: List<LimitArc>,
    slots: List<LimitRingSlot>,
    options: List<LimitRingOption>,
    custom: Boolean,
    configuring: Boolean,
    selectedRingIndex: Int,
    canConfigure: Boolean,
    onToggleConfigure: () -> Unit,
    onSelectRing: (Int) -> Unit,
    onPickOption: (LimitRingSlot?) -> Unit,
    onResetAuto: () -> Unit,
) {
    val c = Tf.colors
    val maxSlots = minOf(MaxLimitRings, maxOf(slots.size + 1, options.size.coerceAtLeast(1)))
    val activeSlot = slots.getOrNull(selectedRingIndex)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, if (configuring) c.accent.copy(alpha = 0.55f) else c.line),
        modifier = Modifier.fillMaxWidth().testTag("watch-limit-rings-card"),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(74.dp)
                    .background(c.s2, CircleShape)
                    .border(1.dp, c.line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (shownArcs.isEmpty()) {
                    Icon(TfIcons.Gauge, null, Modifier.size(26.dp), tint = c.muted)
                } else {
                    LimitRings(
                        arcs = shownArcs,
                        sizeDp = 62.dp,
                        highlightIndex = if (configuring) selectedRingIndex else null,
                    )
                }
            }

            if (shownArcs.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    shownArcs.forEachIndexed { index, arc ->
                        val arcColor = arc.pace.color(c)
                        val highlighted = !configuring || selectedRingIndex == index
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .then(
                                    if (canConfigure) {
                                        Modifier.clickable {
                                            if (!configuring) onToggleConfigure()
                                            onSelectRing(index)
                                        }
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (highlighted) arcColor else arcColor.copy(alpha = 0.35f)),
                            )
                            Text(
                                text = arc.label,
                                style = TrefoilType.meta.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = if (highlighted) FontWeight.Medium else FontWeight.Normal,
                                ),
                                color = if (highlighted) c.text else c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${arc.remainingPercent}%",
                                style = TrefoilType.meta.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (highlighted) arcColor else arcColor.copy(alpha = 0.45f),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (canConfigure) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (configuring) c.accent.copy(alpha = 0.18f) else c.s2,
                        border = BorderStroke(1.dp, if (configuring) c.accent.copy(alpha = 0.55f) else c.line),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onToggleConfigure),
                    ) {
                        Text(
                            text = if (configuring) tr("Done", "完成") else tr("Customize rings", "自选同心圆"),
                            style = TrefoilType.meta.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                            color = if (configuring) c.accent else c.text,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    if (custom) {
                        Surface(
                            shape = CircleShape,
                            color = c.s2,
                            border = BorderStroke(1.dp, c.line),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onResetAuto),
                        ) {
                            Text(
                                text = tr("Auto", "自动"),
                                style = TrefoilType.meta.copy(fontSize = 10.sp),
                                color = c.muted,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                if (configuring) {
                    HorizontalDivider(color = c.line.copy(alpha = 0.7f))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        for (ringIndex in 0 until maxSlots) {
                            val selected = ringIndex == selectedRingIndex
                            Surface(
                                shape = CircleShape,
                                color = if (selected) c.accent else c.s2,
                                border = BorderStroke(1.dp, if (selected) c.accent else c.line),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onSelectRing(ringIndex) },
                            ) {
                                Text(
                                    text = limitRingShortLabel(ringIndex),
                                    style = TrefoilType.meta.copy(
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (selected) c.onAccent else c.text,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        options.forEach { option ->
                            val isSelected = activeSlot == option.slot
                            val assignedElsewhere = slots.indexOf(option.slot).takeIf { it >= 0 && it != selectedRingIndex }
                            val optColor = option.arc.pace.color(c)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) c.accent.copy(alpha = 0.16f) else c.s2,
                                border = BorderStroke(1.dp, if (isSelected) c.accent.copy(alpha = 0.65f) else Color.Transparent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPickOption(option.slot) },
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(optColor))
                                    Text(
                                        text = limitRingOptionTitle(option),
                                        style = TrefoilType.meta.copy(
                                            fontSize = 10.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                        color = if (isSelected) c.text else c.text.copy(alpha = 0.9f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = if (assignedElsewhere != null) {
                                            "#${assignedElsewhere + 1}"
                                        } else {
                                            "${option.arc.remainingPercent}%"
                                        },
                                        style = TrefoilType.meta.copy(
                                            fontSize = 9.5.sp,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = if (assignedElsewhere != null) c.muted else optColor,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        if (activeSlot != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = c.s2,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPickOption(null) },
                            ) {
                                Text(
                                    text = tr("Hide this ring", "隐藏此圈"),
                                    style = TrefoilType.meta.copy(fontSize = 10.sp),
                                    color = c.red,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
