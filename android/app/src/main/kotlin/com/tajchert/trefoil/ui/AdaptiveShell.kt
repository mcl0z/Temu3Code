package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import kotlinx.coroutines.delay

/** App-level destinations reachable from the list header / rail settings menu. Null hides an entry. */
@Immutable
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
    /** The pull request list (search, paste a link): a dialog over the shell, not a destination; null hides the entry. */
    val onPullRequests: (() -> Unit)? = null,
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
    /** Opens the per-device settings for what swiping a thread row does; null hides the entry. */
    val onSwipeActions: (() -> Unit)? = null,
    /** Desktop builds omit Android-only background service and notification toggles. */
    val isDesktop: Boolean = false,
)

/** Live states (Online … Failed) describe the active connection; the rest come from background probes. */
internal enum class MachineStatus(val label: String) {
    Online("Connected"), Connecting("Connecting"), Offline("Offline"), Failed("Connection error"),
    Reachable("Online"), Checking("Checking"), Unreachable("Unreachable"), ServerError("Returned an error"), AuthFailed("Sign-in rejected"),
    NeedsAttention("Needs attention"), Unknown("Not checked");
    /** Amber spinner instead of a dot while work is in flight. */
    val inProgress: Boolean get() = this == Connecting || this == Checking
    /** Localized label matching the active UI language while preserving [label] for callers/tests. */
    fun localizedLabel(): String = when (this) {
        Online -> l10n("Connected", "已连接")
        Connecting -> l10n("Connecting", "连接中")
        Offline -> l10n("Offline", "离线")
        Failed -> l10n("Connection error", "连接错误")
        Reachable -> l10n("Online", "在线")
        Checking -> l10n("Checking", "检查中")
        Unreachable -> l10n("Unreachable", "不可达")
        ServerError -> l10n("Returned an error", "返回错误")
        AuthFailed -> l10n("Sign-in rejected", "登录被拒绝")
        NeedsAttention -> l10n("Needs attention", "需要注意")
        Unknown -> l10n("Not checked", "未检查")
    }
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
    MachineProbe.ServerError -> MachineStatus.ServerError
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
    MachineStatus.Failed, MachineStatus.Unreachable, MachineStatus.ServerError, MachineStatus.AuthFailed, MachineStatus.NeedsAttention -> c.red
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
    ShellMenuButtonImpl(
        state = state,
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
    ShellMenuButtonImpl(
        state = null,
        busy = busy,
        actions = actions,
        tint = tint,
        buttonSize = buttonSize,
        onSelectThreads = onSelectThreads,
        selectLabel = selectLabel,
    )
}

@Composable
private fun ShellMenuButtonImpl(
    state: ClientState?,
    busy: Boolean,
    actions: ShellActions,
    tint: Color,
    buttonSize: Dp,
    onSelectThreads: (() -> Unit)?,
    selectLabel: String,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TfIconButton(TfIcons.More, tr("More", "更多"), { open = true }, Modifier.size(buttonSize), iconSize = 22.dp, tint = tint, tooltip = tr("App menu", "应用菜单"))
        TfDropdownMenu(open, { open = false }) {
            if (onSelectThreads != null) {
                DropdownMenuItem(
                    text = { Text(selectLabel) },
                    leadingIcon = { Icon(TfIcons.Checklist, null, Modifier.size(20.dp)) },
                    onClick = { open = false; onSelectThreads() },
                )
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
            ShellMenuItemsImpl(state = state, busy = busy, actions = actions) { open = false }
        }
    }
}

/** Items of the overflow menu; split out so previews can render them without a popup window. */
@Composable
internal fun ColumnScope.ShellMenuItems(state: ClientState, actions: ShellActions, close: () -> Unit) {
    ShellMenuItemsImpl(state = state, busy = state.busy, actions = actions, close = close)
}

@Composable
internal fun ColumnScope.ShellMenuItems(busy: Boolean, actions: ShellActions, close: () -> Unit) {
    ShellMenuItemsImpl(state = null, busy = busy, actions = actions, close = close)
}

@Composable
private fun ColumnScope.ShellMenuItemsImpl(state: ClientState?, busy: Boolean, actions: ShellActions, close: () -> Unit) {
    val appUpdate = LocalAppUpdateUi.current
    if (appUpdate != null && appUpdate.state.hasAppUpdate) {
        val latestTag = appUpdate.state.latestRelease?.tagName.orEmpty()
        DropdownMenuItem(
            text = {
                Text(
                    tr("Update available ($latestTag)", "发现新版本 ($latestTag)"),
                    color = Tf.colors.blue,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            },
            leadingIcon = { Icon(TfIcons.Refresh, null, Modifier.size(20.dp), tint = Tf.colors.blue) },
            onClick = { close(); appUpdate.onOpenModal() },
        )
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
    }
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
    if (actions.onPullRequests != null) DropdownMenuItem(text = { Text(tr("Pull requests", "拉取请求")) }, enabled = !busy,
        leadingIcon = { Icon(TfIcons.Branch, null, Modifier.size(20.dp)) }, onClick = { close(); actions.onPullRequests.invoke() })
    if (actions.onUsage != null) DropdownMenuItem(text = { Text(tr("Limits & usage", "额度与用量")) },
        leadingIcon = { Icon(TfIcons.Gauge, null, Modifier.size(20.dp)) }, onClick = { close(); actions.onUsage.invoke() })
    if (actions.onSettings != null) DropdownMenuItem(text = { Text(tr("Settings", "设置")) },
        leadingIcon = { Icon(TfIcons.Settings, null, Modifier.size(20.dp)) }, onClick = { close(); actions.onSettings.invoke() })
    if (appUpdate != null && !appUpdate.state.hasAppUpdate) DropdownMenuItem(
        text = { Text(tr("Release notes & updates", "更新与版本公告")) },
        leadingIcon = { Icon(TfIcons.Refresh, null, Modifier.size(20.dp)) },
        onClick = { close(); appUpdate.onOpenHistory() },
    )
    DropdownMenuItem(text = { Text(tr("Machines", "设备列表")) }, leadingIcon = { Icon(TfIcons.Desktop, null, Modifier.size(20.dp)) },
        onClick = { close(); actions.onMachines() })
    DropdownMenuItem(text = { Text(tr("Connect machine", "连接新设备")) }, enabled = !busy, leadingIcon = { Icon(TfIcons.Plus, null, Modifier.size(20.dp)) },
        onClick = { close(); actions.onConnectMachine() })
    if (state != null) McpSettingsMenuItem(state, close)
    if (actions.onSwipeActions != null) DropdownMenuItem(text = { Text(tr("Swipe actions…", "滑动操作…")) },
        leadingIcon = { Icon(TfIcons.Settings, null, Modifier.size(20.dp)) }, onClick = { close(); actions.onSwipeActions.invoke() })
    val showKeepConnected = !actions.isDesktop && actions.onKeepConnectedChange != null
    val showAgentNotifications = actions.onAgentNotificationsChange != null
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
    /**
     * Suppresses the banner for pure in-progress Connecting/Reconnecting states when the hosting chrome
     * (e.g. ThreadList's single-machine or multi-machine capsules) already shows an inline connecting animation.
     */
    suppressConnecting: Boolean = false,
    /** Optional machine name badge shown when multiple machines are saved so offline/error notices stay unambiguous. */
    machineBadge: String? = null,
) {
    val rejected = signInRejection != null && pairAgain != null && state.environment != null && state.connection != ConnectionStatus.Connected
    if (rejected && (state.error == null || state.error == signInRejection)) {
        SignInRejectedBanner(signInRejection, state.busy, pairAgain, modifier, machineBadge = machineBadge)
        return
    }
    val failed = state.error != null
    val connected = state.connection == ConnectionStatus.Connected
    val connecting = state.connection == ConnectionStatus.Connecting || state.connection == ConnectionStatus.Reconnecting
    var delayed by remember(state.environment?.id, connecting) { mutableStateOf(false) }
    LaunchedEffect(state.environment?.id, connecting) {
        if (connecting && !suppressConnecting) { delay(1_500); delayed = true }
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
    if (suppressConnecting && !failed && !rejected && connecting) return
    if (connected && dismissedNotice) return
    if (!failed && (connected || state.environment == null || (connecting && !delayed))) return
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val tone = if (failed && !connected) c.red else c.amber
    val shape = RoundedCornerShape(12.dp)
    val baseBg = tone.copy(alpha = if (c.isDark) 0.11f else 0.08f).compositeOver(c.s1)
    val sweep = rememberSyncPillSweepState(active = connecting && !failed, animationsOff = animationsOff)
    val message = state.error ?: when {
        state.connection == ConnectionStatus.Reconnecting -> tr("Reconnecting…", "正在重连…")
        state.connection == ConnectionStatus.Connecting -> tr("Connecting…", "正在连接…")
        else -> tr("Offline. Drafts stay here.", "当前离线，草稿已保留在本地。")
    }
    val showReconnectAction = !connected && state.environment != null && (!connecting || failed)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(shape)
            .background(baseBg, shape)
            .then(
                if (sweep != null) {
                    Modifier.drawSyncPillSweep(sweep = sweep, accent = tone, cornerRadius = 12.dp)
                } else {
                    Modifier.border(1.dp, tone.copy(alpha = 0.34f), shape)
                },
            )
            .heightIn(min = 40.dp)
            .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
            .testTag("connection-banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (connecting) {
            Md3MorphingLoadingIndicator(size = 15.dp, color = tone)
        } else {
            StatusDot(tone, size = 7.dp)
        }
        if (!machineBadge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(tone.copy(alpha = if (c.isDark) 0.18f else 0.14f))
                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    machineBadge,
                    style = TrefoilType.meta.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = tone,
                    maxLines = 1,
                )
            }
        }
        Text(
            message,
            Modifier.weight(1f),
            style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
            color = c.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (connected && failed) {
            BannerActionPill(
                label = tr("Dismiss", "知道了"),
                tone = tone,
                enabled = true,
                onClick = { dismissedNotice = true },
            )
        } else if (showReconnectAction) {
            BannerActionPill(
                label = tr("Reconnect", "重新连接"),
                tone = tone,
                enabled = failed || (!connecting && !state.busy),
                onClick = reconnect,
            )
        } else if (!rejected) {
            // Keep identical vertical height between connecting (no button) and error (with action pill) so transitions never jump.
            Box(
                modifier = Modifier
                    .width(0.dp)
                    .padding(vertical = 3.dp)
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    " ",
                    color = Color.Transparent,
                    fontFamily = TrefoilType.uiFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 1,
                )
            }
        }
        if (rejected) PairAgainButton(state.busy, pairAgain)
    }
}

@Composable
private fun BannerActionPill(
    label: String,
    tone: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(tone.copy(alpha = if (enabled) 0.16f else 0.08f), shape)
            .border(1.dp, tone.copy(alpha = if (enabled) 0.36f else 0.16f), shape)
            .focusRing(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .handPointer(enabled)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (enabled) tone else tone.copy(alpha = 0.45f),
            fontFamily = TrefoilType.uiFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun PairAgainButton(busy: Boolean, pairAgain: () -> Unit) =
    BannerActionPill(
        label = tr("Pair again", "重新配对"),
        tone = Tf.colors.red,
        enabled = !busy,
        onClick = pairAgain,
    )

@Composable
private fun SignInRejectedBanner(
    reason: String,
    busy: Boolean,
    pairAgain: () -> Unit,
    modifier: Modifier = Modifier,
    machineBadge: String? = null,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(12.dp)
    val background = c.red.copy(alpha = if (c.isDark) 0.13f else 0.08f).compositeOver(c.s1)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(shape)
            .background(background, shape)
            .border(1.dp, c.red.copy(alpha = 0.36f), shape)
            .heightIn(min = 38.dp)
            .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
            .testTag("connection-banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusDot(c.red, size = 7.dp)
        if (!machineBadge.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = c.red.copy(alpha = if (c.isDark) 0.18f else 0.14f),
            ) {
                Text(
                    machineBadge,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                    style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = c.red,
                    maxLines = 1,
                )
            }
        }
        Text(
            reason,
            Modifier.weight(1f),
            style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
            color = c.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        PairAgainButton(busy, pairAgain)
    }
}
