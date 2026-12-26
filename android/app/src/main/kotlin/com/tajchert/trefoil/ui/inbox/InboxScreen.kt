package com.tajchert.trefoil.ui.inbox

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.InboxActionKind
import com.tajchert.trefoil.core.model.InboxBucket
import com.tajchert.trefoil.core.model.InboxEntry
import com.tajchert.trefoil.core.model.InboxFilter
import com.tajchert.trefoil.core.model.InboxMachineStatus
import com.tajchert.trefoil.core.model.InboxMachineSyncState
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.StatusDot
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfChip
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.WorkingSpinner
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.formatWorkDuration
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.projectPaletteIndex
import com.tajchert.trefoil.ui.rememberThreadWorkClock
import com.tajchert.trefoil.ui.tr
import java.util.Locale

private val machineBadgeDark = listOf(
    0xFF143120 to 0xFF8BE2A5,
    0xFF162848 to 0xFF93B8FF,
    0xFF282040 to 0xFFC2AEFF,
    0xFF332612 to 0xFFF3C35E,
    0xFF103330 to 0xFF72D9C9,
    0xFF381E2C to 0xFFF49FC8,
)

private val machineBadgeLight = listOf(
    0xFFDDF3E4 to 0xFF1A6A35,
    0xFFDFE9FC to 0xFF274FA6,
    0xFFECE6FD to 0xFF5A3DB5,
    0xFFFBEDCC to 0xFF7A5200,
    0xFFD6F2EE to 0xFF0C6A5E,
    0xFFFADFED to 0xFF992A60,
)

/** Route host wrapper keeping `TrefoilApp` free of extra safe-call branches. */
@Composable
internal fun InboxRouteHost(
    inbox: InboxUi,
    state: com.tajchert.trefoil.core.model.ClientState,
    besideRail: Boolean,
    connected: Boolean,
    onOpenLocalThread: (String) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeEnvId = state.environment?.id
    val isLive = state.connection == com.tajchert.trefoil.core.model.ConnectionStatus.Connected
    val latestActiveEnvId = rememberUpdatedState(activeEnvId)
    val latestIsLive = rememberUpdatedState(isLive)
    val latestThreads = rememberUpdatedState(state.threads)
    val latestOnOpenLocalThread = rememberUpdatedState(onOpenLocalThread)
    val latestInbox = rememberUpdatedState(inbox)
    val wrappedOnOpenEntry = remember(inbox) {
        { targetEnvId: String, targetThreadId: String ->
            if (targetEnvId == latestActiveEnvId.value &&
                latestIsLive.value &&
                latestThreads.value.any { it.id == targetThreadId }
            ) {
                latestOnOpenLocalThread.value(targetThreadId)
            } else {
                latestInbox.value.onOpenEntry(targetEnvId, targetThreadId)
            }
        }
    }
    val effectiveInbox = remember(inbox, wrappedOnOpenEntry) {
        inbox.copy(onOpenEntry = wrappedOnOpenEntry)
    }
    InboxScreen(
        inbox = effectiveInbox,
        onBack = if (besideRail) null else onLeave,
        modifier = modifier,
    )
}

/**
 * Cross-machine unified Inbox screen (v0.29 Design 1).
 * Reads local cached shells + live current machine state immediately (0 network on first frame),
 * and triggers throttled short-lived refreshes only while visible.
 */
@Composable
internal fun InboxScreen(
    inbox: InboxUi,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val aggregation = inbox.aggregation
    var filter by rememberSaveable { mutableStateOf(InboxFilter.All) }
    var selectedMachineId by rememberSaveable { mutableStateOf<String?>(null) }

    // Automatically refresh non-current, non-SSH machines ONLY while this screen is visible.
    DisposableEffect(inbox.onSetVisible) {
        inbox.onSetVisible(true)
        onDispose { inbox.onSetVisible(false) }
    }

    // Clear stale machine filter if a machine was forgotten.
    val effectiveSelectedMachineId = selectedMachineId?.takeIf { id ->
        aggregation.machines.any { it.environmentId == id }
    }
    LaunchedEffect(aggregation.machines, selectedMachineId) {
        if (selectedMachineId != null && effectiveSelectedMachineId == null) {
            selectedMachineId = null
        }
    }

    val filteredEntries = remember(aggregation, filter, effectiveSelectedMachineId) {
        aggregation.entriesFor(filter, effectiveSelectedMachineId)
    }
    val needsYou = remember(filteredEntries) { filteredEntries.filter { it.bucket == InboxBucket.NeedsYou } }
    val working = remember(filteredEntries) { filteredEntries.filter { it.bucket == InboxBucket.Working } }
    val recent = remember(filteredEntries) { filteredEntries.filter { it.bucket == InboxBucket.RecentlyCompleted } }

    val baseNowMillis = remember(aggregation) { System.currentTimeMillis() }
    val needsYouTitle = tr("Needs you", "需要你")
    val workingTitle = tr("Working", "运行中")
    val recentTitle = tr("Recently completed", "刚完成")
    val recentHint = tr("(last 24h, unread bold)", "（最近 24 小时，未读加粗）")

    BoxWithConstraints(modifier.fillMaxSize().background(c.screenBg).testTag("inbox-screen")) {
        val wide = maxWidth >= 680.dp
        val horizontalPad = if (wide) 24.dp else 14.dp

        Column(Modifier.fillMaxSize()) {
            InboxHeader(
                machineCount = aggregation.machines.size,
                isRefreshing = inbox.isRefreshing,
                onBack = onBack,
                onRefreshAll = inbox.onRefreshAll,
                wide = wide,
            )

            inbox.openError?.takeIf { it.isNotBlank() }?.let { errorMessage ->
                InboxOpenErrorBanner(
                    message = errorMessage,
                    onDismiss = inbox.onDismissOpenError,
                    modifier = Modifier.padding(horizontal = horizontalPad, vertical = 4.dp),
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = horizontalPad, end = horizontalPad, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.Top,
            ) {
                if (aggregation.machines.isNotEmpty() && wide) {
                    item(key = "machine-strip", contentType = "machine-strip") {
                        Box(Modifier.padding(bottom = 14.dp)) {
                            InboxMachineStrip(
                                machines = aggregation.machines,
                                selectedMachineId = effectiveSelectedMachineId,
                                nowMillis = baseNowMillis,
                                onToggleMachine = { id ->
                                    selectedMachineId = if (effectiveSelectedMachineId == id) null else id
                                },
                                onRefreshMachine = inbox.onRefreshMachine,
                            )
                        }
                    }
                } else if (aggregation.machines.size > 1) {
                    item(key = "machine-strip-compact", contentType = "machine-strip") {
                        Box(Modifier.padding(bottom = 14.dp)) {
                            InboxMachineStrip(
                                machines = aggregation.machines,
                                selectedMachineId = effectiveSelectedMachineId,
                                nowMillis = baseNowMillis,
                                onToggleMachine = { id ->
                                    selectedMachineId = if (effectiveSelectedMachineId == id) null else id
                                },
                                onRefreshMachine = inbox.onRefreshMachine,
                            )
                        }
                    }
                }

                item(key = "filter-chips", contentType = "filter-chips") {
                    Box(Modifier.padding(bottom = 14.dp)) {
                        InboxFilterBar(
                            selected = filter,
                            counts = aggregation.counts,
                            selectedMachine = aggregation.machines.firstOrNull { it.environmentId == effectiveSelectedMachineId },
                            onSelect = { filter = it },
                            onClearMachine = { selectedMachineId = null },
                        )
                    }
                }

                if (filteredEntries.isEmpty()) {
                    item(key = "inbox-empty", contentType = "empty") {
                        InboxEmptyState(
                            hasMachines = aggregation.machines.isNotEmpty(),
                            filtered = filter != InboxFilter.All || effectiveSelectedMachineId != null,
                            onRefreshAll = inbox.onRefreshAll,
                        )
                    }
                } else {
                    if (needsYou.isNotEmpty()) {
                        inboxGroupSection(
                            groupKey = "needs-you",
                            title = needsYouTitle,
                            dotColor = c.amber,
                            hint = null,
                            entries = needsYou,
                            baseNowMillis = baseNowMillis,
                            wide = wide,
                            openingEnvironmentId = inbox.openingEnvironmentId,
                            openingThreadId = inbox.openingThreadId,
                            onOpenEntry = inbox.onOpenEntry,
                            topSpacing = false,
                        )
                    }

                    if (working.isNotEmpty()) {
                        inboxGroupSection(
                            groupKey = "working",
                            title = workingTitle,
                            dotColor = c.green,
                            hint = null,
                            entries = working,
                            baseNowMillis = baseNowMillis,
                            wide = wide,
                            openingEnvironmentId = inbox.openingEnvironmentId,
                            openingThreadId = inbox.openingThreadId,
                            onOpenEntry = inbox.onOpenEntry,
                            topSpacing = needsYou.isNotEmpty(),
                        )
                    }

                    if (recent.isNotEmpty()) {
                        inboxGroupSection(
                            groupKey = "recent",
                            title = recentTitle,
                            dotColor = null,
                            hint = recentHint,
                            entries = recent,
                            baseNowMillis = baseNowMillis,
                            wide = wide,
                            openingEnvironmentId = inbox.openingEnvironmentId,
                            openingThreadId = inbox.openingThreadId,
                            onOpenEntry = inbox.onOpenEntry,
                            topSpacing = needsYou.isNotEmpty() || working.isNotEmpty(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxHeader(
    machineCount: Int,
    isRefreshing: Boolean,
    onBack: (() -> Unit)?,
    onRefreshAll: () -> Unit,
    wide: Boolean,
) {
    val c = Tf.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .padding(
                start = if (onBack != null) 4.dp else if (wide) 24.dp else 14.dp,
                end = if (wide) 24.dp else 14.dp,
                top = 8.dp,
                bottom = 4.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onBack != null) {
            TfIconButton(TfIcons.Back, tr("Back", "返回"), onBack, iconSize = 22.dp, tint = c.text)
        }
        Text(
            tr("Inbox", "收件箱"),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
            color = c.text,
            modifier = Modifier.semantics { heading() },
        )
        if (machineCount > 0) {
            val badgeLabel = if (wide) {
                tr("$machineCount machines", "$machineCount 台机器")
            } else {
                tr("$machineCount", "$machineCount 台")
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = c.s2,
                contentColor = c.muted,
                border = BorderStroke(1.dp, c.line),
            ) {
                RollingNumericText(
                    text = badgeLabel,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Surface(
            onClick = onRefreshAll,
            enabled = !isRefreshing && machineCount > 0,
            shape = RoundedCornerShape(10.dp),
            color = c.s2,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
            modifier = Modifier.focusRing(RoundedCornerShape(10.dp)).handPointer(!isRefreshing && machineCount > 0),
        ) {
            Row(
                Modifier.heightIn(min = 34.dp).padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isRefreshing) {
                    WorkingSpinner(size = 14.dp, color = c.accent)
                } else {
                    Icon(TfIcons.Refresh, null, Modifier.size(14.dp), tint = c.text)
                }
                Text(
                    tr("Refresh all", "刷新全部"),
                    style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                    color = c.text,
                )
            }
        }
    }
}

@Composable
private fun InboxMachineStrip(
    machines: List<InboxMachineStatus>,
    selectedMachineId: String?,
    nowMillis: Long,
    onToggleMachine: (String) -> Unit,
    onRefreshMachine: (String) -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().testTag("inbox-machine-strip"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(machines, key = { it.environmentId }) { machine ->
            InboxMachineCard(
                machine = machine,
                selected = machine.environmentId == selectedMachineId,
                nowMillis = nowMillis,
                onClick = { onToggleMachine(machine.environmentId) },
                onRefresh = { onRefreshMachine(machine.environmentId) },
            )
        }
    }
}

@Composable
private fun InboxMachineCard(
    machine: InboxMachineStatus,
    selected: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
    onRefresh: () -> Unit,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(14.dp)
    val dotColor = when (machine.syncState) {
        InboxMachineSyncState.Live, InboxMachineSyncState.Synced -> c.green
        InboxMachineSyncState.Refreshing -> c.amber
        InboxMachineSyncState.Error -> c.red
        InboxMachineSyncState.Cached -> c.muted
    }
    val statusLine = when (machine.syncState) {
        InboxMachineSyncState.Live -> tr("Live · Connected", "实时 · 当前连接")
        InboxMachineSyncState.Refreshing -> tr("Refreshing…", "刷新中…")
        InboxMachineSyncState.Error -> tr("Refresh failed", "刷新失败")
        InboxMachineSyncState.Synced -> {
            val ago = formatInboxAge(machine.lastSyncedAtMillis, nowMillis)
            if (ago.isNotEmpty()) tr("Synced $ago", "${ago}同步") else tr("Synced", "已同步")
        }
        InboxMachineSyncState.Cached -> {
            val ago = formatInboxAge(machine.lastSyncedAtMillis, nowMillis)
            if (ago.isNotEmpty()) tr("Cached · $ago", "缓存 · $ago") else tr("No cache yet", "暂无缓存")
        }
    }

    Surface(
        onClick = onClick,
        shape = shape,
        color = if (selected) c.s2 else c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, if (selected) c.accent else c.line),
        modifier = Modifier
            .widthIn(min = 180.dp, max = 280.dp)
            .focusRing(shape)
            .handPointer(),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (machine.syncState == InboxMachineSyncState.Refreshing) {
                WorkingSpinner(size = 12.dp, color = c.amber)
            } else {
                StatusDot(dotColor, size = 8.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (machine.isSsh) "${machine.environmentName} (SSH)" else machine.environmentName,
                    style = TrefoilType.preview.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                RollingNumericText(
                    text = statusLine,
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                    color = if (machine.syncState == InboxMachineSyncState.Error) c.red else c.muted,
                    overflow = TextOverflow.Ellipsis,
                    allowTrailingEllipsis = true,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    onClick = onRefresh,
                    enabled = machine.syncState != InboxMachineSyncState.Refreshing,
                    shape = RoundedCornerShape(8.dp),
                    color = c.s2,
                    contentColor = c.text,
                    border = BorderStroke(1.dp, c.line),
                    modifier = Modifier.handPointer(machine.syncState != InboxMachineSyncState.Refreshing),
                ) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            TfIcons.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = if (machine.syncState == InboxMachineSyncState.Refreshing) c.muted else c.text,
                        )
                        Text(
                            tr("Refresh", "刷新"),
                            style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                            color = if (machine.syncState == InboxMachineSyncState.Refreshing) c.muted else c.text,
                        )
                    }
                }
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(c.s2),
                    contentAlignment = Alignment.Center,
                ) {
                    RollingNumberText(
                        value = machine.entryCount,
                        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = c.muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun InboxFilterBar(
    selected: InboxFilter,
    counts: Map<InboxFilter, Int>,
    selectedMachine: InboxMachineStatus?,
    onSelect: (InboxFilter) -> Unit,
    onClearMachine: () -> Unit,
) {
    val c = Tf.colors
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TfChip(
            label = tr("All", "全部"),
            count = counts[InboxFilter.All] ?: 0,
            selected = selected == InboxFilter.All,
            onClick = { onSelect(InboxFilter.All) },
            dense = true,
        )
        TfChip(
            label = tr("Needs you", "需要你"),
            count = counts[InboxFilter.NeedsYou] ?: 0,
            selected = selected == InboxFilter.NeedsYou,
            leading = { StatusDot(c.amber, size = 7.dp) },
            onClick = { onSelect(InboxFilter.NeedsYou) },
            dense = true,
        )
        TfChip(
            label = tr("Working", "运行中"),
            count = counts[InboxFilter.Working] ?: 0,
            selected = selected == InboxFilter.Working,
            leading = { StatusDot(c.green, size = 7.dp) },
            onClick = { onSelect(InboxFilter.Working) },
            dense = true,
        )
        TfChip(
            label = tr("Recently completed", "刚完成"),
            count = counts[InboxFilter.RecentlyCompleted] ?: 0,
            selected = selected == InboxFilter.RecentlyCompleted,
            onClick = { onSelect(InboxFilter.RecentlyCompleted) },
            dense = true,
        )
        if (selectedMachine != null) {
            TfChip(
                label = selectedMachine.environmentName,
                selected = false,
                trailing = { Icon(TfIcons.Close, null, Modifier.size(13.dp)) },
                onClick = onClearMachine,
                dense = true,
            )
        }
    }
}

@Composable
private fun InboxGroupHeader(
    title: String,
    count: Int,
    dotColor: Color?,
    hint: String? = null,
) {
    val c = Tf.colors
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f, fill = false),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (dotColor != null) StatusDot(dotColor)
            RollingNumericText(
                text = "${title.uppercase(Locale.ROOT)} · $count",
                style = TrefoilType.section,
                color = c.muted,
                overflow = TextOverflow.Ellipsis,
                allowTrailingEllipsis = true,
            )
        }
        if (!hint.isNullOrBlank()) {
            Text(
                hint,
                style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                color = c.muted.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun InboxOpenErrorBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    Surface(
        modifier = modifier.fillMaxWidth().testTag("inbox-open-error"),
        shape = RoundedCornerShape(12.dp),
        color = c.red.copy(alpha = 0.12f),
        contentColor = c.red,
        border = BorderStroke(1.dp, c.red.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(TfIcons.Alert, null, Modifier.size(16.dp), tint = c.red)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    tr("Could not open thread", "无法打开对话"),
                    style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = c.red,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    message,
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                    color = c.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TfIconButton(
                TfIcons.Close,
                tr("Dismiss error", "关闭错误提示"),
                onDismiss,
                modifier = Modifier.size(32.dp),
                iconSize = 15.dp,
                tint = c.red,
            )
        }
    }
}

private fun LazyListScope.inboxGroupSection(
    groupKey: String,
    title: String,
    dotColor: Color?,
    hint: String?,
    entries: List<InboxEntry>,
    baseNowMillis: Long,
    wide: Boolean,
    openingEnvironmentId: String?,
    openingThreadId: String?,
    onOpenEntry: (environmentId: String, threadId: String) -> Unit,
    topSpacing: Boolean,
) {
    item(key = "group-$groupKey-header", contentType = "group-header") {
        Box(Modifier.padding(top = if (topSpacing) 16.dp else 0.dp, bottom = 10.dp)) {
            InboxGroupHeader(
                title = title,
                count = entries.size,
                dotColor = dotColor,
                hint = hint,
            )
        }
    }
    itemsIndexed(
        items = entries,
        key = { _, entry -> "entry:$groupKey:${entry.stableKey}" },
        contentType = { _, _ -> "inbox-entry" },
    ) { index, entry ->
        val c = Tf.colors
        val isFirst = index == 0
        val isLast = index == entries.lastIndex
        val shape = when {
            isFirst && isLast -> RoundedCornerShape(16.dp)
            isFirst -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
            isLast -> RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
            else -> RoundedCornerShape(0.dp)
        }
        val borderColor = c.line
        val dividerColor = c.line.copy(alpha = 0.7f)
        val isOpening = openingEnvironmentId == entry.environmentId && openingThreadId == entry.threadId
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(c.s1)
                .drawWithCache {
                    val strokePx = 1.dp.toPx()
                    val half = strokePx / 2f
                    val radius = 16.dp.toPx()
                    val stroke = Stroke(width = strokePx)
                    val cornerSize = Size(radius * 2, radius * 2)
                    val roundRectSize = Size(size.width - strokePx, size.height - strokePx)
                    onDrawWithContent {
                        drawContent()
                        if (isFirst && isLast) {
                            drawRoundRect(
                                color = borderColor,
                                topLeft = Offset(half, half),
                                size = roundRectSize,
                                cornerRadius = CornerRadius(radius, radius),
                                style = stroke,
                            )
                        } else {
                            // Left & right card borders
                            drawLine(borderColor, Offset(half, 0f), Offset(half, size.height), strokeWidth = strokePx)
                            drawLine(borderColor, Offset(size.width - half, 0f), Offset(size.width - half, size.height), strokeWidth = strokePx)
                            if (isFirst) {
                                drawLine(borderColor, Offset(radius, half), Offset(size.width - radius, half), strokeWidth = strokePx)
                                drawArc(borderColor, 180f, 90f, false, Offset(half, half), cornerSize, style = stroke)
                                drawArc(borderColor, 270f, 90f, false, Offset(size.width - radius * 2 - half, half), cornerSize, style = stroke)
                            } else {
                                drawLine(dividerColor, Offset(0f, half), Offset(size.width, half), strokeWidth = strokePx)
                            }
                            if (isLast) {
                                drawLine(borderColor, Offset(radius, size.height - half), Offset(size.width - radius, size.height - half), strokeWidth = strokePx)
                                drawArc(borderColor, 90f, 90f, false, Offset(half, size.height - radius * 2 - half), cornerSize, style = stroke)
                                drawArc(borderColor, 0f, 90f, false, Offset(size.width - radius * 2 - half, size.height - radius * 2 - half), cornerSize, style = stroke)
                            }
                        }
                    }
                },
        ) {
            InboxEntryRow(
                entry = entry,
                baseNowMillis = baseNowMillis,
                wide = wide,
                isOpening = isOpening,
                onClick = { onOpenEntry(entry.environmentId, entry.threadId) },
            )
        }
    }
}

/** Leaf-scoped live clock so only genuinely running rows recompose every second. */
@Composable
private fun RunningDurationText(
    workStartedAtMillis: Long?,
    fallbackTimestampMillis: Long,
    baseNowMillis: Long,
    style: TextStyle,
    color: Color,
    prefix: String = "",
) {
    val active = workStartedAtMillis != null
    val liveNow = if (active) rememberThreadWorkClock(true) else baseNowMillis
    val label = if (workStartedAtMillis != null) {
        formatWorkDuration((liveNow - workStartedAtMillis).coerceAtLeast(0L))
    } else {
        formatInboxShortTime(fallbackTimestampMillis, baseNowMillis)
    }
    if (label.isNotEmpty()) {
        RollingNumericText(
            text = "$prefix$label",
            style = style,
            color = color,
        )
    }
}

@Composable
private fun InboxEntryRow(
    entry: InboxEntry,
    baseNowMillis: Long,
    wide: Boolean,
    isOpening: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val title = entry.title.ifBlank { tr("Untitled thread", "未命名对话") }
    val statusPhrase = when (entry.bucket) {
        InboxBucket.NeedsYou -> when (entry.actionKind) {
            InboxActionKind.Approve -> tr("Waiting approval", "等待审批")
            InboxActionKind.Answer -> tr("Agent question", "代理提问")
            InboxActionKind.Open -> tr("Plan awaiting approval", "计划待批准")
        }
        InboxBucket.Working -> tr("Working", "正在处理")
        InboxBucket.RecentlyCompleted -> tr("Completed", "已完成")
    }
    val subtitleText = remember(entry.projectName, statusPhrase, entry.subtitle, entry.isCached) {
        buildList {
            if (entry.projectName.isNotBlank()) add(entry.projectName)
            add(statusPhrase)
            if (entry.subtitle.isNotBlank()) add(entry.subtitle)
            if (entry.isCached) add(l10n("Cached", "缓存数据"))
        }.joinToString(" · ")
    }
    val staticTimeLabel = if (entry.bucket == InboxBucket.Working) {
        ""
    } else {
        formatInboxShortTime(entry.timestampMillis, baseNowMillis)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isOpening, role = Role.Button, onClick = onClick)
            .handPointer(!isOpening)
            .padding(horizontal = if (wide) 16.dp else 12.dp, vertical = 13.dp)
            .testTag("inbox-entry:${entry.stableKey}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (wide) {
            MachinePillBadge(entry.environmentId, entry.environmentName)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                style = TrefoilType.rowTitle.copy(
                    fontSize = 14.5.sp,
                    fontWeight = if (entry.unread || entry.bucket == InboxBucket.NeedsYou) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!wide) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val (_, fg) = machineBadgeColors(entry.environmentId, c.isDark)
                    Text(
                        entry.environmentName,
                        modifier = Modifier.weight(1f, fill = false),
                        style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                        color = Color(fg),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "· $statusPhrase",
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.bucket == InboxBucket.Working) {
                        RunningDurationText(
                            workStartedAtMillis = entry.workStartedAtMillis,
                            fallbackTimestampMillis = entry.timestampMillis,
                            baseNowMillis = baseNowMillis,
                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                            color = c.muted,
                            prefix = " · ",
                        )
                    } else if (staticTimeLabel.isNotEmpty()) {
                        RollingNumericText(
                            text = " · $staticTimeLabel",
                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                            color = c.muted,
                        )
                    }
                }
            } else {
                Text(
                    subtitleText,
                    style = TrefoilType.meta.copy(fontSize = 12.5.sp),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (isOpening) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WorkingSpinner(size = 14.dp, color = c.accent)
                Text(
                    tr("Opening…", "正在打开…"),
                    style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    color = c.accent,
                    maxLines = 1,
                )
            }
        } else if (entry.bucket == InboxBucket.Working) {
            Box(
                Modifier
                    .width(if (wide) 76.dp else 44.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                c.green.copy(alpha = 0.15f),
                                c.green.copy(alpha = 0.85f),
                                c.green.copy(alpha = 0.15f),
                            ),
                        ),
                    ),
            )
            if (wide) {
                RunningDurationText(
                    workStartedAtMillis = entry.workStartedAtMillis,
                    fallbackTimestampMillis = entry.timestampMillis,
                    baseNowMillis = baseNowMillis,
                    style = TrefoilType.mono.copy(fontSize = 12.sp),
                    color = c.muted,
                )
            }
        } else {
            if (wide && staticTimeLabel.isNotEmpty()) {
                RollingNumericText(
                    text = staticTimeLabel,
                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                    color = c.muted,
                )
            }
            if (entry.bucket == InboxBucket.NeedsYou) {
                InboxActionButton(entry.actionKind, onClick)
            }
        }
    }
}

@Composable
private fun InboxActionButton(kind: InboxActionKind, onClick: () -> Unit) {
    val c = Tf.colors
    val primary = kind == InboxActionKind.Approve
    val label = when (kind) {
        InboxActionKind.Approve -> tr("Approve", "审批")
        InboxActionKind.Answer -> tr("Answer", "回答")
        InboxActionKind.Open -> tr("Open", "打开")
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (primary) c.accent else c.s2,
        contentColor = if (primary) c.onAccent else c.text,
        border = if (primary) null else BorderStroke(1.dp, c.line),
        modifier = Modifier.handPointer(),
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
            color = if (primary) c.onAccent else c.text,
        )
    }
}

@Composable
private fun MachinePillBadge(environmentId: String, name: String) {
    val (bg, fg) = machineBadgeColors(environmentId, Tf.colors.isDark)
    Box(
        Modifier
            .widthIn(min = 72.dp, max = 104.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(bg))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name,
            style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = Color(fg),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun machineBadgeColors(environmentId: String, isDark: Boolean): Pair<Long, Long> {
    val palette = if (isDark) machineBadgeDark else machineBadgeLight
    return palette[projectPaletteIndex(environmentId) % palette.size]
}

@Composable
private fun InboxEmptyState(
    hasMachines: Boolean,
    filtered: Boolean,
    onRefreshAll: () -> Unit,
) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(TfIcons.Inbox, null, Modifier.size(28.dp), tint = c.muted)
            Text(
                when {
                    !hasMachines -> tr("No machines connected yet", "尚未添加任何机器")
                    filtered -> tr("Nothing matches this filter", "当前筛选条件下暂无条目")
                    else -> tr("All caught up across machines", "所有机器都已处理完毕")
                },
                style = TrefoilType.rowTitle,
                color = c.text,
                textAlign = TextAlign.Center,
            )
            Text(
                when {
                    !hasMachines -> tr("Connect a machine to see cross-machine threads here.", "连接一台机器后，即可在此集中查看各机器动态。")
                    else -> tr("Non-current machines load from local cache first and refresh on demand.", "非当前机器默认读取本地缓存秒开，需要时可手动刷新。")
                },
                style = TrefoilType.meta,
                color = c.muted,
                textAlign = TextAlign.Center,
            )
            if (hasMachines && !filtered) {
                Surface(
                    onClick = onRefreshAll,
                    shape = RoundedCornerShape(10.dp),
                    color = c.s2,
                    border = BorderStroke(1.dp, c.line),
                    modifier = Modifier.padding(top = 4.dp).handPointer(),
                ) {
                    Text(
                        tr("Refresh now", "立即刷新"),
                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                        color = c.text,
                    )
                }
            }
        }
    }
}

private fun formatInboxAge(syncedAtMillis: Long?, nowMillis: Long): String {
    if (syncedAtMillis == null || syncedAtMillis <= 0L) return ""
    val diffSec = ((nowMillis - syncedAtMillis).coerceAtLeast(0L) / 1000L)
    return when {
        diffSec < 10 -> l10n("just now", "刚刚")
        diffSec < 60 -> l10n("${diffSec}s ago", "${diffSec} 秒前")
        diffSec < 3600 -> l10n("${diffSec / 60}m ago", "${diffSec / 60} 分钟前")
        diffSec < 86400 -> l10n("${diffSec / 3600}h ago", "${diffSec / 3600} 小时前")
        else -> l10n("${diffSec / 86400}d ago", "${diffSec / 86400} 天前")
    }
}

private fun formatInboxShortTime(timestampMillis: Long, nowMillis: Long): String {
    if (timestampMillis <= 0L) return ""
    val minutes = ((nowMillis - timestampMillis).coerceAtLeast(0L) / 60_000L)
    return when {
        minutes < 1 -> l10n("now", "刚刚")
        minutes < 60 -> l10n("${minutes}m", "${minutes} 分钟")
        minutes < 1440 -> l10n("${minutes / 60}h", "${minutes / 60} 小时")
        else -> l10n("${minutes / 1440}d", "${minutes / 1440} 天")
    }
}
