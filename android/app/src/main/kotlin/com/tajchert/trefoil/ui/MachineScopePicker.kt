package com.tajchert.trefoil.ui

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .widthIn(min = 264.dp, max = 330.dp)
            .background(c.sheet)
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
                    modifier = Modifier.height(28.dp),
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
                syncState == InboxMachineSyncState.Refreshing -> tr("Connecting…", "连接中…")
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
                        Box(Modifier.size(6.dp).clip(CircleShape).background(statusColor))
                    }
                    Text(
                        statusText,
                        style = TrefoilType.meta.copy(fontSize = 11.sp),
                        color = if (syncState == InboxMachineSyncState.Error) c.red else c.muted,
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
                } else if (!isCurrent) {
                    IconButton(
                        onClick = { inboxUi.onRefreshMachine(env.id) },
                        modifier = Modifier.size(28.dp),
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
 * Compact status strip shown under the filter chips when multiple machines are selected.
 * Displays each selected machine's sync state and allows one-tap refresh or returning to single-machine view.
 */
@Composable
internal fun MultiMachineScopeStrip(
    machines: List<InboxMachineStatus>,
    onRefreshMachine: (String) -> Unit,
    onOpenPicker: () -> Unit,
    onResetToCurrent: () -> Unit,
    tabletChrome: Boolean = false,
) {
    val c = Tf.colors
    val scroll = rememberScrollState()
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
            Surface(
                onClick = {
                    if (!machine.isCurrent) onRefreshMachine(machine.environmentId) else onOpenPicker()
                },
                shape = RoundedCornerShape(999.dp),
                color = c.s2,
                border = BorderStroke(
                    1.dp,
                    if (machine.syncState == InboxMachineSyncState.Error) c.red.copy(alpha = 0.5f) else c.line,
                ),
                modifier = Modifier.focusRing(RoundedCornerShape(999.dp)).handPointer(),
            ) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (refreshing) {
                        Md3MorphingLoadingIndicator(size = 11.dp, color = c.accent)
                    } else {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                    }
                    Icon(
                        imageVector = if (machine.isSsh) TfIcons.Terminal else TfIcons.Server,
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = c.muted,
                    )
                    Text(
                        machine.environmentName,
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                        color = c.text,
                        maxLines = 1,
                    )
                    if (machine.syncState == InboxMachineSyncState.Error) {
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
        modifier = modifier,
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
