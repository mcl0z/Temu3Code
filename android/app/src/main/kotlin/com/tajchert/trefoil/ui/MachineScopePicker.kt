package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.InboxMachineStatus
import com.tajchert.trefoil.core.model.InboxMachineSyncState
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.inbox.InboxUi

/**
 * Anchored multi-select machine picker inspired by T3 Code desktop's multi-environment sidebar.
 * Allows selecting 1..N saved machines to aggregate into a single unified thread list without
 * closing the popover after each checkbox toggle.
 */
@Composable
internal fun MachineScopePickerMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    currentEnvironment: SavedEnvironment?,
    inboxUi: InboxUi,
    effectiveScopeIds: Set<String>,
    onManageMachines: () -> Unit,
) {
    val c = Tf.colors
    val saved = inboxUi.savedEnvironments
    val statusById = remember(inboxUi.aggregation.machines) {
        inboxUi.aggregation.machines.associateBy { it.environmentId }
    }
    val orderedMachines = remember(saved, currentEnvironment) {
        buildList {
            if (currentEnvironment != null) {
                add(saved.firstOrNull { it.id == currentEnvironment.id } ?: currentEnvironment)
            }
            for (env in saved) {
                if (env.id != currentEnvironment?.id) add(env)
            }
        }
    }
    val allSelected = orderedMachines.size > 1 && orderedMachines.all { it.id in effectiveScopeIds }

    TfDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .widthIn(min = 264.dp, max = 330.dp)
            .testTag("machine-scope-picker-menu"),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    tr("Machines in list", "聚合设备会话"),
                    style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                    color = c.text,
                )
                Text(
                    tr("Check multiple machines to combine threads", "勾选多台设备将它们的会话汇总在同一列表"),
                    style = TrefoilType.meta.copy(fontSize = 11.sp),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (orderedMachines.size > 1) {
                TextButton(
                    onClick = {
                        if (allSelected) {
                            val onlyCurrent = currentEnvironment?.id?.let(::setOf)
                                ?: setOf(orderedMachines.first().id)
                            inboxUi.onSetScopedMachines(onlyCurrent)
                        } else {
                            inboxUi.onSetScopedMachines(orderedMachines.mapTo(LinkedHashSet()) { it.id })
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 28.dp),
                ) {
                    Text(
                        if (allSelected) tr("Current only", "仅当前") else tr("Select all", "全选"),
                        style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = c.accent,
                    )
                }
            }
        }
        HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 4.dp))

        orderedMachines.forEach { env ->
            val checked = env.id in effectiveScopeIds
            val canUncheck = !checked || effectiveScopeIds.size > 1
            val isCurrent = env.id == currentEnvironment?.id
            val status = statusById[env.id]
            val syncState = status?.syncState
            val isRefreshing = syncState == InboxMachineSyncState.Refreshing
            val statusColor = machineSyncDotColor(syncState, isCurrent, c)
            val statusText = when {
                isCurrent && syncState == InboxMachineSyncState.Live -> tr("Current · Live", "当前 · 实时")
                isCurrent -> tr("Current", "当前主设备")
                syncState == InboxMachineSyncState.Live -> tr("Connected · Live", "已连接 · 实时")
                syncState == InboxMachineSyncState.Refreshing -> tr("Syncing…", "正在同步…")
                syncState == InboxMachineSyncState.Synced -> tr("Synced", "已同步")
                syncState == InboxMachineSyncState.Error -> status.errorMessage?.take(28) ?: tr("Offline", "离线")
                env.ssh != null -> tr("SSH · tap refresh", "SSH · 点击右侧刷新")
                status?.lastSyncedAtMillis != null -> tr("Cached", "本地缓存")
                else -> tr("Not synced yet", "待连接")
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("machine-scope-item-${env.id}")
                    .semantics {
                        role = Role.Checkbox
                        selected = checked
                    }
                    .handPointer(canUncheck)
                    .clickable(enabled = canUncheck) {
                        val next = toggleScopedMachineId(
                            currentScopeIds = effectiveScopeIds,
                            targetEnvironmentId = env.id,
                            fallbackEnvironmentId = currentEnvironment?.id,
                        )
                        inboxUi.onSetScopedMachines(next)
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .then(
                            if (checked) Modifier.background(c.accent)
                            else Modifier.border(1.5.dp, c.muted.copy(alpha = 0.65f), RoundedCornerShape(5.dp)),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        Icon(TfIcons.Check, null, Modifier.size(13.dp), tint = c.onAccent)
                    }
                }

                Icon(
                    imageVector = if (env.ssh != null) TfIcons.Terminal else TfIcons.Server,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = if (checked) c.text else c.muted,
                )

                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            env.name,
                            style = TrefoilType.meta.copy(
                                fontWeight = if (checked || isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                fontSize = 13.5.sp,
                            ),
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (syncState == InboxMachineSyncState.Refreshing) {
                            Md3MorphingLoadingIndicator(size = 11.dp, color = c.accent)
                        } else {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(statusColor))
                        }
                    }
                    Text(
                        statusText,
                        style = TrefoilType.meta.copy(fontSize = 11.sp),
                        color = when (syncState) {
                            InboxMachineSyncState.Error -> c.red
                            InboxMachineSyncState.Refreshing -> c.accent
                            else -> c.muted
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val needsYou = status?.needsYouCount ?: 0
                if (needsYou > 0) {
                    Surface(shape = RoundedCornerShape(999.dp), color = c.amberSoft) {
                        Text(
                            if (needsYou > 99) "99+" else needsYou.toString(),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            style = TrefoilType.mono.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = c.amber,
                        )
                    }
                }

                if (isRefreshing) {
                    Md3MorphingLoadingIndicator(size = 15.dp, color = c.accent)
                } else {
                    IconButton(
                        onClick = { inboxUi.onRefreshMachine(env.id) },
                        modifier = Modifier.size(28.dp).testTag("machine-scope-refresh-${env.id}"),
                    ) {
                        Icon(
                            TfIcons.Refresh,
                            contentDescription = tr("Refresh ${env.name}", "刷新 ${env.name}"),
                            modifier = Modifier.size(15.dp),
                            tint = c.muted,
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .handPointer()
                .clickable {
                    onDismiss()
                    onManageMachines()
                }
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(TfIcons.Server, null, Modifier.size(15.dp), tint = c.muted)
            Text(
                tr("Manage machines…", "管理全部设备…"),
                style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                color = c.text,
                modifier = Modifier.weight(1f),
            )
            Icon(TfIcons.ChevronRight, null, Modifier.size(15.dp), tint = c.muted)
        }
    }
}

/**
 * Draw-phase-only animation state for machine capsules that are actively syncing:
 * a soft diagonal sheen sweep across the pill plus a gently breathing accent border.
 */
@Stable
internal class SyncPillSweepState(
    val progress: State<Float>?,
    val pulse: State<Float>?,
)

@Composable
internal fun rememberSyncPillSweepState(
    active: Boolean,
    animationsOff: Boolean = rememberAnimationsOff(),
): SyncPillSweepState? {
    if (!active) return null
    if (animationsOff) return remember { SyncPillSweepState(null, null) }
    val transition = rememberInfiniteTransition(label = "machine-sync-pill-sweep")
    val progress = transition.animateFloat(
        initialValue = -0.55f,
        targetValue = 1.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sweep-progress",
    )
    val pulse = transition.animateFloat(
        initialValue = 0.38f,
        targetValue = 0.88f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "border-pulse",
    )
    return remember(progress, pulse) { SyncPillSweepState(progress, pulse) }
}

internal fun Modifier.drawSyncPillSweep(
    sweep: SyncPillSweepState?,
    accent: Color,
    cornerRadius: Dp,
): Modifier {
    if (sweep == null) return this
    return this.drawWithCache {
        val radiusPx = minOf(cornerRadius.toPx(), size.height / 2f)
        val corner = CornerRadius(radiusPx, radiusPx)
        val borderStroke = Stroke(width = 1.dp.toPx())
        val bandHalf = (size.width * 0.34f).coerceAtLeast(28.dp.toPx())
        val slant = size.height * 0.45f
        val sweepWidth = bandHalf * 2f + slant
        val sweepSize = Size(sweepWidth, size.height)
        val pillPath = Path()
        val roundRect = RoundRect(Rect(Offset.Zero, size), corner)
        val sweepBrush = Brush.linearGradient(
            colorStops = arrayOf(
                0f to Color.Transparent,
                0.5f to accent.copy(alpha = 0.24f),
                1f to Color.Transparent,
            ),
            start = Offset.Zero,
            end = Offset(sweepWidth, size.height),
        )
        onDrawWithContent {
            val pulse = sweep.pulse?.value ?: 0.65f
            val progress = sweep.progress?.value
            // Subtle ambient tint behind content
            drawRoundRect(
                color = accent.copy(alpha = 0.08f + 0.06f * pulse),
                cornerRadius = corner,
            )
            // Diagonal flowing sheen sweep across the pill (skipped cleanly when reduced motion is enabled)
            if (progress != null && size.width > 0f && size.height > 0f) {
                val centerX = size.width * progress
                pillPath.reset()
                pillPath.addRoundRect(roundRect)
                clipPath(pillPath) {
                    translate(left = centerX - bandHalf) {
                        drawRect(brush = sweepBrush, size = sweepSize)
                    }
                }
            }
            drawContent()
            // Soft breathing accent outline
            drawRoundRect(
                color = accent.copy(alpha = 0.34f + 0.44f * pulse),
                cornerRadius = corner,
                style = borderStroke,
            )
        }
    }
}

/**
 * Compact status strip shown under the filter chips when multiple machines are selected.
 * Displays each selected machine's individual sync animation and allows one-tap refresh or returning to single-machine view.
 */
@Composable
internal fun MultiMachineScopeStrip(
    machines: List<InboxMachineStatus>,
    onRefreshMachine: (String) -> Unit,
    onOpenPicker: () -> Unit,
    onResetToCurrent: () -> Unit,
    tabletChrome: Boolean = false,
    currentSyncShortLabel: String? = null,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val scroll = rememberScrollState()
    val anyRefreshing = remember(machines) { machines.any { it.syncState == InboxMachineSyncState.Refreshing } }
    val sharedSweep = rememberSyncPillSweepState(active = anyRefreshing, animationsOff = animationsOff)
    val sharedSpinnerAngle = rememberSharedWorkingSpinnerAngle(active = anyRefreshing)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .padding(
                start = if (tabletChrome) 8.dp else 16.dp,
                end = if (tabletChrome) 8.dp else 16.dp,
                bottom = 6.dp,
            )
            .testTag("multi-machine-scope-strip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        machines.forEach { machine ->
            val dotColor = machineSyncDotColor(machine.syncState, machine.isCurrent, c)
            val refreshing = machine.syncState == InboxMachineSyncState.Refreshing
            val machineSyncLabel = if (machine.isCurrent && !currentSyncShortLabel.isNullOrBlank()) {
                currentSyncShortLabel
            } else {
                tr("Syncing", "同步中")
            }
            val sweep = if (refreshing) sharedSweep else null
            val syncStateDesc = when (machine.syncState) {
                InboxMachineSyncState.Refreshing -> tr("Syncing", "正在同步")
                InboxMachineSyncState.Error -> tr("Sync error", "同步失败")
                InboxMachineSyncState.Live -> tr("Connected", "已连接")
                InboxMachineSyncState.Synced -> tr("Synced", "已同步")
                InboxMachineSyncState.Cached -> tr("Cached", "缓存")
            }
            Surface(
                onClick = { onRefreshMachine(machine.environmentId) },
                shape = RoundedCornerShape(999.dp),
                color = c.s2,
                border = if (refreshing) {
                    null
                } else {
                    BorderStroke(
                        1.dp,
                        if (machine.syncState == InboxMachineSyncState.Error) c.red.copy(alpha = 0.5f) else c.line,
                    )
                },
                modifier = Modifier
                    .focusRing(RoundedCornerShape(999.dp))
                    .handPointer()
                    .testTag("machine-chip-${machine.environmentId}")
                    .semantics {
                        stateDescription = "${machine.environmentName}: $syncStateDesc"
                    },
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .drawSyncPillSweep(sweep = sweep, accent = c.accent, cornerRadius = 999.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    AnimatedContent(
                        targetState = refreshing,
                        transitionSpec = {
                            if (animationsOff) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                (fadeIn(tween(160)) + scaleIn(tween(180), initialScale = 0.72f)) togetherWith
                                    (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.72f))
                            }
                        },
                        label = "machine-chip-indicator-${machine.environmentId}",
                    ) { isSyncing ->
                        if (isSyncing) {
                            Md3MorphingLoadingIndicator(
                                size = 12.dp,
                                color = c.accent,
                                sharedPhase = sharedSpinnerAngle,
                                modifier = Modifier.testTag("machine-chip-syncing-${machine.environmentId}"),
                            )
                        } else {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                        }
                    }
                    Icon(
                        imageVector = if (machine.isSsh) TfIcons.Terminal else TfIcons.Server,
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = if (refreshing) c.accent.copy(alpha = 0.9f) else c.muted,
                    )
                    Text(
                        machine.environmentName,
                        style = TrefoilType.meta.copy(
                            fontSize = 11.5.sp,
                            fontWeight = if (refreshing) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = c.text,
                        maxLines = 1,
                    )
                    AnimatedVisibility(
                        visible = refreshing,
                        enter = if (animationsOff) EnterTransition.None else expandHorizontally(tween(180)) + fadeIn(tween(160)),
                        exit = if (animationsOff) ExitTransition.None else shrinkHorizontally(tween(140)) + fadeOut(tween(110)),
                        label = "machine-chip-sync-label-${machine.environmentId}",
                    ) {
                        Text(
                            machineSyncLabel,
                            style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                            color = c.accent,
                            maxLines = 1,
                        )
                    }
                    if (!refreshing && machine.syncState == InboxMachineSyncState.Error) {
                        Text(
                            tr("Retry", "重试"),
                            style = TrefoilType.meta.copy(fontSize = 11.sp),
                            color = c.red,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Surface(
            onClick = onResetToCurrent,
            shape = RoundedCornerShape(999.dp),
            color = Color.Transparent,
            border = BorderStroke(1.dp, c.line),
            modifier = Modifier.focusRing(RoundedCornerShape(999.dp)).handPointer(),
        ) {
            Row(
                Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(TfIcons.Close, null, Modifier.size(11.dp), tint = c.muted)
                Text(
                    tr("Single", "仅单机"),
                    style = TrefoilType.meta.copy(fontSize = 11.sp),
                    color = c.muted,
                )
            }
        }
    }
}

/**
 * Quiet, zero-rest-footprint desktop strip that appears beneath the compact search bar ONLY while one or more
 * selected machines are actively syncing, showing exactly which machine(s) are syncing without misleading globally.
 */
@Composable
internal fun DesktopSyncingMachinesStrip(
    machines: List<InboxMachineStatus>,
    onRefreshMachine: (String) -> Unit,
    onOpenPicker: () -> Unit,
    currentSyncShortLabel: String? = null,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val syncingMachines = remember(machines) {
        machines.filter { it.syncState == InboxMachineSyncState.Refreshing }
    }
    AnimatedVisibility(
        visible = syncingMachines.isNotEmpty(),
        enter = if (animationsOff) EnterTransition.None else expandVertically(tween(180)) + fadeIn(tween(160)),
        exit = if (animationsOff) ExitTransition.None else shrinkVertically(tween(150)) + fadeOut(tween(120)),
        label = "desktop-syncing-machines-strip",
    ) {
        val scroll = rememberScrollState()
        val sharedSweep = rememberSyncPillSweepState(active = true, animationsOff = animationsOff)
        val sharedSpinnerAngle = rememberSharedWorkingSpinnerAngle(active = true)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scroll)
                .padding(start = 10.dp, end = 10.dp, bottom = 6.dp)
                .testTag("desktop-syncing-machines-strip"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            syncingMachines.forEach { machine ->
                Surface(
                    onClick = { onRefreshMachine(machine.environmentId) },
                    shape = RoundedCornerShape(999.dp),
                    color = c.s2,
                    modifier = Modifier
                        .focusRing(RoundedCornerShape(999.dp))
                        .handPointer()
                        .testTag("machine-chip-${machine.environmentId}"),
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .drawSyncPillSweep(sweep = sharedSweep, accent = c.accent, cornerRadius = 999.dp)
                            .padding(horizontal = 8.dp, vertical = 3.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Md3MorphingLoadingIndicator(
                            size = 11.dp,
                            color = c.accent,
                            sharedPhase = sharedSpinnerAngle,
                            modifier = Modifier.testTag("machine-chip-syncing-${machine.environmentId}"),
                        )
                        Icon(
                            imageVector = if (machine.isSsh) TfIcons.Terminal else TfIcons.Server,
                            contentDescription = null,
                            modifier = Modifier.size(11.dp),
                            tint = c.accent.copy(alpha = 0.9f),
                        )
                        Text(
                            machine.environmentName,
                            style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = c.text,
                            maxLines = 1,
                        )
                        Text(
                            if (machine.isCurrent && !currentSyncShortLabel.isNullOrBlank()) currentSyncShortLabel else tr("Syncing", "同步中"),
                            style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                            color = c.accent,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** Inline machine icon + label inside each thread row when multiple machines are merged (mirrors T3 Code SidebarThreadRow). */
@Composable
internal fun ThreadRowMachineBadge(
    environmentName: String,
    isSsh: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = c.s2.copy(alpha = 0.78f),
        border = BorderStroke(0.75.dp, c.line.copy(alpha = 0.75f)),
        modifier = modifier.widthIn(max = 96.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = if (isSsh) TfIcons.Terminal else TfIcons.Server,
                contentDescription = null,
                modifier = Modifier.size(11.dp),
                tint = c.muted,
            )
            Text(
                environmentName,
                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = c.muted,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun machineSyncDotColor(
    syncState: InboxMachineSyncState?,
    isCurrent: Boolean,
    c: TrefoilColors,
): Color = when (syncState) {
    InboxMachineSyncState.Live -> c.green
    InboxMachineSyncState.Synced -> c.green.copy(alpha = 0.85f)
    InboxMachineSyncState.Refreshing -> c.blue
    InboxMachineSyncState.Error -> c.red
    InboxMachineSyncState.Cached -> if (isCurrent) c.amber else c.muted.copy(alpha = 0.75f)
    null -> if (isCurrent) c.green else c.muted.copy(alpha = 0.55f)
}
