package com.tajchert.trefoil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import kotlinx.coroutines.delay

/** App-level destinations reachable from the list header / rail settings menu. Null hides an entry. */
internal data class ShellActions(
    val onMachines: () -> Unit,
    val onConnectMachine: () -> Unit,
    val onScreens: (() -> Unit)? = null,
    /** Dev servers and port forwarding; null hides the entry (not connected, or the server does not support it). */
    val onDevServers: (() -> Unit)? = null,
    val onUsage: (() -> Unit)? = null,
    val onSettings: (() -> Unit)? = null,
    /** Cross-project issue list; null hides the entry (not connected, or the server has no issue support). */
    val onIssues: (() -> Unit)? = null,
    val onDisconnect: (() -> Unit)? = null,
    /** Opt-in foreground service that keeps the connection alive in the background; null hides the entry. */
    val keepConnected: Boolean = false,
    val onKeepConnectedChange: ((Boolean) -> Unit)? = null,
    /** Local notifications about agent activity while in the background; null hides the entry. */
    val agentNotifications: Boolean = false,
    val onAgentNotificationsChange: ((Boolean) -> Unit)? = null,
    /** "Only when a thread needs me": finished-turn alerts stay quiet. Shown under the notifications entry while that is on. */
    val agentNotificationsOnlyWhenNeeded: Boolean = false,
    val onAgentNotificationsOnlyWhenNeededChange: ((Boolean) -> Unit)? = null,
    /**
     * "Dock beside thread": moves the open in-app browser from the Servers destination into the side panel's Preview tab in one state
     * change (destination Threads and tab Preview together), keeping the page. Null without dev servers. Windows too narrow to dock show
     * the Preview tab as the Servers destination, so the call is harmless there; callers offer it only where the panel docks (840dp+).
     */
    val onDockBrowserBesideThread: (() -> Unit)? = null,
    /** The user's order of the header's limit rings (provider instance ids and optional custom per-ring slots, outermost first). */
    val limitOrder: List<String> = emptyList(),
    /** Persists updates to [limitOrder] (used by the header concentric-rings picker). */
    val onLimitOrderChange: ((List<String>) -> Unit)? = null,
    /** Updates a thread group's name and optional icon across live members. */
    val onUpdateThreadGroup: ((groupId: String, name: String, icon: ThreadGroupIcon?) -> Unit)? = null,
    /** Multi-machine inbox destination; null hides the entry. */
    val onInbox: (() -> Unit)? = null,
    val inboxNeedsYou: Int = 0,
    /** Desktop builds omit Android-only background service and notification toggles. */
    val isDesktop: Boolean = false,
)

/** Live states (Online … Failed) describe the active connection; the rest come from background probes. */
internal enum class MachineStatus(val label: String) {
    Online("Connected"), Connecting("Connecting"), Offline("Offline"), Failed("Connection error"),
    Reachable("Online"), Checking("Checking"), Unreachable("Unreachable"), AuthFailed("Sign-in rejected"),
    NeedsAttention("Needs attention"), Unknown("Not checked");
    /** Amber spinner instead of a dot while work is in flight. */
    val inProgress: Boolean get() = this == Connecting || this == Checking
}

internal fun machineStatus(
    environment: SavedEnvironment?,
    busy: Boolean,
    connection: ConnectionStatus,
): MachineStatus = when {
    environment == null -> MachineStatus.Offline
    busy || connection == ConnectionStatus.Connecting || connection == ConnectionStatus.Reconnecting -> MachineStatus.Connecting
    connection == ConnectionStatus.Error -> MachineStatus.Failed
    connection == ConnectionStatus.Connected -> MachineStatus.Online
    else -> MachineStatus.Offline
}

internal fun machineStatus(state: ClientState): MachineStatus =
    machineStatus(state.environment, state.busy, state.connection)

internal fun MachineProbe.status(): MachineStatus = when (this) {
    MachineProbe.Unknown -> MachineStatus.Unknown
    MachineProbe.Checking -> MachineStatus.Checking
    MachineProbe.Online -> MachineStatus.Reachable
    MachineProbe.Unreachable -> MachineStatus.Unreachable
    MachineProbe.AuthFailed -> MachineStatus.AuthFailed
    MachineProbe.NeedsAttention -> MachineStatus.NeedsAttention
}

/**
 * Status of any saved machine: the current one follows the live connection while it is in use;
 * otherwise (including the current machine after a disconnect) the latest background probe.
 */
internal fun machineStatus(environment: SavedEnvironment, state: ClientState, probes: Map<String, MachineProbe>): MachineStatus =
    if (environment.id == state.environment?.id && (state.busy || state.connection != ConnectionStatus.Disconnected)) machineStatus(state)
    else (probes[environment.id] ?: MachineProbe.Unknown).status()

internal fun MachineStatus.color(c: TrefoilColors): Color = when (this) {
    MachineStatus.Online, MachineStatus.Reachable -> c.green
    MachineStatus.Connecting, MachineStatus.Checking -> c.amber
    MachineStatus.Failed, MachineStatus.Unreachable, MachineStatus.AuthFailed, MachineStatus.NeedsAttention -> c.red
    MachineStatus.Offline, MachineStatus.Unknown -> c.muted
}

/** Status dot, or an amber spinner while connecting or checking. */
@Composable
internal fun MachineStatusIndicator(status: MachineStatus, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 8.dp) {
    val c = Tf.colors
    if (status.inProgress) WorkingSpinner(modifier, size = size * 1.6f, color = status.color(c)) else StatusDot(status.color(c), modifier, size = size)
}

/** Overflow (⋮) button with the app menu (screen sessions, limits & usage, machines, connect, disconnect). */
@Composable
internal fun ShellMenuButton(
    state: ClientState,
    actions: ShellActions,
    tint: Color,
    buttonSize: Dp = 48.dp,
    onSelectThreads: (() -> Unit)? = null,
    selectLabel: String = tr("Select threads", "批量选择"),
) {
    ShellMenuButton(
        busy = state.busy,
        actions = actions,
        tint = tint,
        buttonSize = buttonSize,
        onSelectThreads = onSelectThreads,
        selectLabel = selectLabel,
    )
}

@Composable
internal fun ShellMenuButton(
    busy: Boolean,
    actions: ShellActions,
    tint: Color,
    buttonSize: Dp = 48.dp,
    onSelectThreads: (() -> Unit)? = null,
    selectLabel: String = tr("Select threads", "批量选择"),
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TfIconButton(TfIcons.More, tr("More", "更多"), { open = true }, Modifier.size(buttonSize), iconSize = 22.dp, tint = tint, tooltip = tr("App menu", "应用菜单"))
        DropdownMenu(open, { open = false }) {
            if (onSelectThreads != null) {
                DropdownMenuItem(
                    text = { Text(selectLabel) },
                    leadingIcon = { Icon(TfIcons.Checklist, null, Modifier.size(20.dp)) },
                    onClick = { open = false; onSelectThreads() },
                )
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
            ShellMenuItems(busy, actions) { open = false }
        }
    }
}

/** Items of the overflow menu; split out so previews can render them without a popup window. */
@Composable
internal fun ColumnScope.ShellMenuItems(state: ClientState, actions: ShellActions, close: () -> Unit) {
    ShellMenuItems(busy = state.busy, actions = actions, close = close)
}

@Composable
internal fun ColumnScope.ShellMenuItems(busy: Boolean, actions: ShellActions, close: () -> Unit) {
    if (actions.onInbox != null) DropdownMenuItem(text = { Text(tr("Inbox", "收件箱")) },
        leadingIcon = { Icon(TfIcons.Inbox, null, Modifier.size(20.dp)) },
        trailingIcon = if (actions.inboxNeedsYou > 0) ({ Text(actions.inboxNeedsYou.toString(), style = TrefoilType.meta, color = Tf.colors.amber) }) else null,
        onClick = { close(); actions.onInbox.invoke() })
    if (actions.onScreens != null) DropdownMenuItem(text = { Text(tr("Screen sessions", "屏幕会话")) }, enabled = !busy,
        leadingIcon = { Icon(TfIcons.Screens, null, Modifier.size(20.dp)) }, onClick = { close(); actions.onScreens.invoke() })
    if (actions.onDevServers != null) DropdownMenuItem(text = { Text(tr("Dev servers", "开发服务")) }, enabled = !busy,
        leadingIcon = { Icon(TfIcons.Globe, null, Modifier.size(20.dp)) }, onClick = { close(); actions.onDevServers.invoke() })
    if (actions.onIssues != null) DropdownMenuItem(text = { Text(tr("Issues", "议题")) }, enabled = !busy,
        leadingIcon = { Icon(TfIcons.Issues, null, Modifier.size(20.dp)) }, onClick = { close(); actions.onIssues.invoke() })
    if (actions.onUsage != null) DropdownMenuItem(text = { Text(tr("Limits & usage", "额度与用量")) },
        leadingIcon = { Icon(TfIcons.Gauge, null, Modifier.size(20.dp)) }, onClick = { close(); actions.onUsage.invoke() })
    if (actions.onSettings != null) DropdownMenuItem(text = { Text(tr("Settings", "设置")) },
        leadingIcon = { Icon(TfIcons.Settings, null, Modifier.size(20.dp)) }, onClick = { close(); actions.onSettings.invoke() })
    DropdownMenuItem(text = { Text(tr("Machines", "设备列表")) }, leadingIcon = { Icon(TfIcons.Desktop, null, Modifier.size(20.dp)) },
        onClick = { close(); actions.onMachines() })
    DropdownMenuItem(text = { Text(tr("Connect machine", "连接新设备")) }, enabled = !busy, leadingIcon = { Icon(TfIcons.Plus, null, Modifier.size(20.dp)) },
        onClick = { close(); actions.onConnectMachine() })
    val showKeepConnected = !actions.isDesktop && actions.onKeepConnectedChange != null
    val showAgentNotifications = !actions.isDesktop && actions.onAgentNotificationsChange != null
    if (showKeepConnected || showAgentNotifications) HorizontalDivider(Modifier.padding(vertical = 4.dp))
    if (showKeepConnected) DropdownMenuItem(text = { Text(tr("Keep connected in background", "后台保持连接")) },
        trailingIcon = { Checkbox(checked = actions.keepConnected, onCheckedChange = null) },
        onClick = { close(); actions.onKeepConnectedChange?.invoke(!actions.keepConnected) })
    if (showAgentNotifications) DropdownMenuItem(text = { Text(tr("Notify about agent activity", "开启代理通知")) },
        trailingIcon = { Checkbox(checked = actions.agentNotifications, onCheckedChange = null) },
        onClick = { close(); actions.onAgentNotificationsChange?.invoke(!actions.agentNotifications) })
    if (showAgentNotifications && actions.onAgentNotificationsOnlyWhenNeededChange != null && actions.agentNotifications) DropdownMenuItem(
        text = { Text(tr("Only when a thread needs me", "仅在需要我处理时提醒")) },
        trailingIcon = { Checkbox(checked = actions.agentNotificationsOnlyWhenNeeded, onCheckedChange = null) },
        onClick = { close(); actions.onAgentNotificationsOnlyWhenNeededChange.invoke(!actions.agentNotificationsOnlyWhenNeeded) })
    if (actions.onDisconnect != null) DropdownMenuItem(text = { Text(tr("Disconnect machine", "断开设备连接")) },
        leadingIcon = { Icon(TfIcons.Disconnect, null, Modifier.size(20.dp)) }, onClick = { close(); actions.onDisconnect.invoke() })
}

/**
 * Slim connection notice under the list header: amber while connecting/offline, red on errors. With [signInRejection]
 * (the host's reason for rejecting the current machine's sign-in) and [pairAgain] it stays red with that reason and a
 * Pair again action until the machine connects or pairs again, instead of following each attempt: nothing reconnects
 * such a machine on its own. A later attempt that fails for another reason shows its own error with Reconnect, and Pair
 * again stays.
 */
@Composable
internal fun ConnectionBanner(
    state: ClientState,
    reconnect: () -> Unit,
    modifier: Modifier = Modifier,
    signInRejection: String? = null,
    pairAgain: (() -> Unit)? = null,
) {
    val rejected = signInRejection != null && pairAgain != null && state.environment != null && state.connection != ConnectionStatus.Connected
    if (rejected && (state.error == null || state.error == signInRejection)) {
        SignInRejectedBanner(signInRejection, state.busy, pairAgain, modifier)
        return
    }
    val failed = state.error != null
    val connected = state.connection == ConnectionStatus.Connected
    val connecting = state.connection == ConnectionStatus.Connecting || state.connection == ConnectionStatus.Reconnecting
    var delayed by remember(state.environment?.id, connecting) { mutableStateOf(false) }
    LaunchedEffect(state.environment?.id, connecting) {
        if (connecting) { delay(1_500); delayed = true }
    }
    // Transient action notices (e.g. "The thread changed; try again") while the socket itself is still Connected
    // should not sit permanently as a scary red reconnect banner.
    var dismissedNotice by remember(state.error, connected) { mutableStateOf(false) }
    LaunchedEffect(state.error, connected) {
        if (connected && state.error != null) {
            delay(4_500)
            dismissedNotice = true
        }
    }
    if (connected && dismissedNotice) return
    if (!failed && (connected || state.environment == null || (connecting && !delayed))) return
    val c = Tf.colors
    val tone = if (failed && !connected) c.red else c.amber
    val background = if (failed && !connected) c.red.copy(alpha = if (c.isDark) .16f else .10f).compositeOver(c.bg) else c.amberSoft
    val message = state.error ?: when {
        state.connection == ConnectionStatus.Reconnecting -> tr("Reconnecting…", "正在重连…")
        state.connection == ConnectionStatus.Connecting -> tr("Connecting…", "正在连接…")
        else -> tr("Offline. Drafts stay here.", "当前离线，草稿已保留在本地。")
    }
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).background(background, RoundedCornerShape(12.dp))
        .heightIn(min = 48.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (connecting) WorkingSpinner(size = 16.dp, color = tone) else StatusDot(tone)
        Text(message, Modifier.weight(1f).padding(vertical = 8.dp), style = TrefoilType.meta, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (connected && failed) {
            TextButton(
                onClick = { dismissedNotice = true },
                colors = ButtonDefaults.textButtonColors(contentColor = tone),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) { Text(tr("Dismiss", "知道了"), fontFamily = TrefoilType.uiFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
        } else if (state.environment != null) {
            TextButton(onClick = reconnect, enabled = !connecting && !state.busy, colors = ButtonDefaults.textButtonColors(contentColor = tone),
                contentPadding = PaddingValues(horizontal = 12.dp)) { Text(tr("Reconnect", "重新连接"), fontFamily = TrefoilType.uiFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
        }
        if (rejected) PairAgainButton(state.busy, pairAgain)
    }
}

@Composable
private fun PairAgainButton(busy: Boolean, pairAgain: () -> Unit) =
    TextButton(
        onClick = pairAgain,
        enabled = !busy,
        colors = ButtonDefaults.textButtonColors(contentColor = Tf.colors.red),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) { Text(tr("Pair again", "重新配对"), fontFamily = TrefoilType.uiFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }

@Composable
private fun SignInRejectedBanner(reason: String, busy: Boolean, pairAgain: () -> Unit, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val background = c.red.copy(alpha = if (c.isDark) .16f else .10f).compositeOver(c.bg)
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).background(background, RoundedCornerShape(12.dp))
            .heightIn(min = 48.dp).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatusDot(c.red)
        Text(reason, Modifier.weight(1f).padding(vertical = 8.dp), style = TrefoilType.meta, color = c.text)
        PairAgainButton(busy, pairAgain)
    }
}
