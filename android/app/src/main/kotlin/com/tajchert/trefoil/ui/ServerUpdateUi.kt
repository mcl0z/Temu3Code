/* Wording adapted from T3 Code mobile `SettingsEnvironmentDetailRouteScreen` and `OutdatedServerUpdateSection` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.AgentUpdateRow
import com.tajchert.trefoil.ServerUpdateViewState
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ServerMaintenance
import com.tajchert.trefoil.core.model.ServerSelfUpdateKind
import com.tajchert.trefoil.core.model.ServerUpdateStage
import com.tajchert.trefoil.core.model.ServerUpdateState
import com.tajchert.trefoil.core.model.manualServerUpdateCommand
import com.tajchert.trefoil.environmentIdOrNull
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.handPointer
import kotlinx.coroutines.delay

/** What the card's buttons do. Sending an update only ever follows the confirmation dialog. */
internal class ServerUpdateActions(
    val onCheck: () -> Unit,
    val onUpdate: () -> Unit,
    val onDismiss: () -> Unit,
    val onReconnect: () -> Unit,
)

/** The controller's state and the connected server's capabilities, for the Machines screen. */
internal data class ServerUpdateUi(
    val view: ServerUpdateViewState,
    val maintenance: ServerMaintenance?,
    val actions: ServerUpdateActions,
)

/** Provided by the app; null (previews, tests) hides every "T3 Code" version entry. */
internal val LocalServerUpdate = staticCompositionLocalOf<ServerUpdateUi?> { null }

internal val DESKTOP_UPDATE_TEXT: String
    get() = l10n(
        "Update the desktop app on this machine.",
        "请在该机器上更新桌面端应用。",
    )

internal val MANUAL_UPDATE_TEXT: String
    get() = l10n(
        "Update and restart T3 Code on this machine.",
        "请在该机器上手动更新并重启 T3 Code。",
    )

internal fun managedUpdatesText(organization: String): String =
    l10n("$organization manages T3 Code updates.", "T3 Code 更新由 $organization 统一管理。")

internal fun serverUpdateStageText(stage: ServerUpdateStage): String = when (stage) {
    ServerUpdateStage.Downloading -> l10n("Downloading update…", "正在下载更新…")
    ServerUpdateStage.Installing -> l10n("Installing update…", "正在安装更新…")
    ServerUpdateStage.Resuming -> l10n("Restarting and reconnecting…", "正在重启并自动重连…")
}

/**
 * The card as the Machines screen uses it: picks the state that belongs to [environment], computes the manual command
 * and is empty unless this machine is the connected one with its capabilities read.
 */
@Composable
internal fun ServerUpdateSection(
    environment: SavedEnvironment,
    live: Boolean,
    ui: ServerUpdateUi,
    modifier: Modifier = Modifier,
) {
    val maintenance = ui.maintenance?.takeIf { it.environmentId == environment.id } ?: return
    val update = ui.view.update.takeIf { it.environmentIdOrNull() == environment.id } ?: ServerUpdateState.Idle
    val target = (update as? ServerUpdateState.Checked)?.check?.targetVersion
    val command = if (
        target != null &&
        !maintenance.canSelfUpdate &&
        maintenance.updatesManagedBy == null &&
        maintenance.selfUpdate != ServerSelfUpdateKind.DesktopManaged
    ) {
        remember(target, maintenance.installation) { manualServerUpdateCommand(target, maintenance.installation) }
    } else {
        null
    }
    ServerUpdateCard(
        machine = environment.name,
        maintenance = maintenance,
        update = update,
        reconnectToFinish = ui.view.reconnectToFinish,
        live = live,
        manualCommand = command,
        actions = ui.actions,
        modifier = modifier,
        otherMachine = ui.view.otherMachine,
    )
}

/** The "T3 Code" card: version, check, and (when the server may update itself) the confirmed update. */
@Composable
internal fun ServerUpdateCard(
    machine: String,
    maintenance: ServerMaintenance,
    update: ServerUpdateState,
    reconnectToFinish: Boolean,
    live: Boolean,
    manualCommand: String?,
    actions: ServerUpdateActions,
    modifier: Modifier = Modifier,
    otherMachine: Boolean = false,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(16.dp)
    var confirming by rememberSaveable { mutableStateOf(false) }
    val running = update is ServerUpdateState.Running
    val busy = running || update is ServerUpdateState.Checking
    val managed = maintenance.updatesManagedBy
    val target = (update as? ServerUpdateState.Checked)?.check?.targetVersion

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = c.s1,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column(Modifier.fillMaxWidth()) {
            // Card header
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TfIcons.Server, contentDescription = null, Modifier.size(15.dp), tint = c.accent)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        "T3 Code",
                        modifier = Modifier.semantics { heading() },
                        style = TrefoilType.section,
                        color = c.muted,
                    )
                    Text(
                        tr("Version ${maintenance.serverVersion}", "版本 ${maintenance.serverVersion}"),
                        style = TrefoilType.rowTitle.copy(fontSize = 15.sp),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (target != null && managed == null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = c.blueSoft,
                    ) {
                        Text(
                            text = tr("Latest $target", "最新 $target"),
                            style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                            color = c.blue,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = c.line.copy(alpha = 0.65f))

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (managed != null) {
                    Text(managedUpdatesText(managed), style = TrefoilType.preview, color = c.muted)
                    return@Column
                }

                when (update) {
                    ServerUpdateState.Idle -> {
                        Text(
                            tr("Check if a newer T3 Code server release is available.", "检查是否有更新的 T3 Code 服务端版本。"),
                            style = TrefoilType.meta,
                            color = c.muted,
                        )
                    }
                    is ServerUpdateState.Checking -> {
                        ServerStatusLine(tr("Checking for updates…", "正在检查更新…"), c.muted, progress = true)
                    }
                    is ServerUpdateState.Checked -> {
                        if (target == null) {
                            ServerStatusLine(tr("You are up to date.", "当前已是最新版本。"), c.green)
                        } else {
                            ServerStatusLine(
                                tr("Version $target is available.", "发现新版本 $target。"),
                                c.text,
                            )
                        }
                    }
                    is ServerUpdateState.Running -> {
                        ServerStatusLine(serverUpdateStageText(update.stage), c.muted, progress = true)
                        if (update.stage == ServerUpdateStage.Resuming) {
                            if (otherMachine) {
                                ServerStatusLine(
                                    tr(
                                        "Another machine is selected. Switch back to $machine to finish the update.",
                                        "当前已切换到其他机器，请切回 $machine 以完成更新验证。",
                                    ),
                                    c.amber,
                                )
                            } else if (reconnectToFinish) {
                                ServerStatusLine(
                                    tr("Reconnect to finish the update.", "请重新连接以完成更新验证。"),
                                    c.amber,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (reconnectToFinish && !otherMachine) {
                                    OutlinedButton(
                                        onClick = actions.onReconnect,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, c.line),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text),
                                        modifier = Modifier.handPointer(),
                                    ) {
                                        Text(tr("Reconnect", "重新连接"))
                                    }
                                }
                                // Stops watching only; the server keeps going and nothing is sent.
                                TextButton(
                                    onClick = actions.onDismiss,
                                    modifier = Modifier.handPointer(),
                                ) {
                                    Text(tr("Stop waiting", "停止等待"), color = c.muted)
                                }
                            }
                        }
                    }
                    is ServerUpdateState.Failed -> ServerStatusLine(update.message, c.red)
                    is ServerUpdateState.Succeeded -> {
                        ServerStatusLine(
                            tr("Updated to ${update.targetVersion}.", "已成功更新至 ${update.targetVersion}。"),
                            c.green,
                        )
                    }
                }

                if (target != null) {
                    when {
                        maintenance.canSelfUpdate -> {
                            Button(
                                onClick = { confirming = true },
                                enabled = live,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.handPointer(live),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = c.accent,
                                    contentColor = c.onAccent,
                                ),
                            ) {
                                Text(
                                    tr("Update to $target", "更新至 $target"),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        maintenance.selfUpdate == ServerSelfUpdateKind.DesktopManaged -> {
                            Text(DESKTOP_UPDATE_TEXT, style = TrefoilType.preview, color = c.muted)
                        }
                        else -> ManualServerUpdateBlock(manualCommand)
                    }
                }

                if (!busy) {
                    val label = when (update) {
                        is ServerUpdateState.Failed -> tr("Check again", "重新检查")
                        else -> tr("Check for updates", "检查更新")
                    }
                    OutlinedButton(
                        onClick = actions.onCheck,
                        enabled = live,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, c.line),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text),
                        modifier = Modifier.handPointer(live),
                    ) {
                        Icon(
                            TfIcons.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = if (live) c.text else c.muted,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(label)
                    }
                }

                if (!live && !busy) {
                    Text(
                        tr(
                            "Offline or out of date. Updates wait for a live connection.",
                            "离线或状态已过期，恢复实时连接后才能更新。",
                        ),
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                }
            }
        }
    }

    val confirmTarget = checkedTarget(update)
    if (confirming && confirmTarget != null) {
        ServerUpdateConfirmDialog(
            machine = machine,
            version = confirmTarget,
            onConfirm = {
                confirming = false
                actions.onUpdate()
            },
            onDismiss = { confirming = false },
        )
    }
}

private fun checkedTarget(update: ServerUpdateState): String? =
    (update as? ServerUpdateState.Checked)?.check?.targetVersion

@Composable
private fun ServerStatusLine(text: String, color: Color, progress: Boolean = false) {
    val c = Tf.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (progress) {
                Md3MorphingLoadingIndicator(size = 14.dp, color = c.accent)
            }
            Text(
                text,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = TrefoilType.preview,
                color = color,
            )
        }
        if (progress) {
            Md3WavyLinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = c.accent,
                trackColor = c.s2,
            )
        }
    }
}

/** The server cannot update itself: the command to run on that machine, selectable and with a Copy button. */
@Composable
private fun ManualServerUpdateBlock(command: String?) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    var copied by remember(command) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2_000L)
            copied = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(MANUAL_UPDATE_TEXT, style = TrefoilType.preview, color = c.muted)
        if (command == null) return@Column
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.s2)
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectionContainer(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(command, style = TrefoilType.mono, color = c.text)
            }
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(command))
                    copied = true
                },
                modifier = Modifier.handPointer(),
            ) {
                Icon(
                    if (copied) TfIcons.Check else TfIcons.Copy,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = if (copied) c.green else c.accent,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    if (copied) tr("Copied", "已复制") else tr("Copy", "复制"),
                    color = if (copied) c.green else c.accent,
                )
            }
        }
    }
}

/** Upstream's confirm alert. The server restarts, so this is always an explicit second step. */
@Composable
internal fun ServerUpdateConfirmDialog(
    machine: String,
    version: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.sheet,
        shape = RoundedCornerShape(28.dp),
        title = { Text(tr("Update $machine?", "更新 $machine？"), color = c.text) },
        text = {
            Text(
                tr(
                    "Install T3 Code $version. The server will restart and reconnect. Running threads may be interrupted.",
                    "将安装 T3 Code $version。服务端会重启并自动重连，运行中的对话可能会短暂中断。",
                ),
                color = c.muted,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(tr("Update", "更新"), color = c.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("Cancel", "取消"), color = c.muted)
            }
        },
    )
}

/** The cards as a sheet (a dialog on wide windows), for the phone's machine menu: the T3 Code card ([ui]) and the agents card ([agents]). */
@Composable
internal fun ServerUpdateDialog(
    environment: SavedEnvironment,
    live: Boolean,
    ui: ServerUpdateUi?,
    agents: ProviderUpdateUi?,
    agentRows: List<AgentUpdateRow>,
    canManageAgents: Boolean,
    onClose: () -> Unit,
) {
    val c = Tf.colors
    val totalUpdates = updatesAvailableCount(environment.id, connected = true, server = ui, agentRows = agentRows)
    TfAdaptiveSheet(onClose, dialogMaxWidth = 520.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, bottom = 22.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .semantics { heading() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        if (agents != null) {
                            tr("Updates on ${environment.name}", "${environment.name} 的更新")
                        } else {
                            tr("T3 Code on ${environment.name}", "${environment.name} 的 T3 Code")
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (totalUpdates > 0) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = c.blueSoft,
                        ) {
                            RollingNumberText(
                                value = totalUpdates,
                                style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                                color = c.blue,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                contentDescription = tr("$totalUpdates updates available", "$totalUpdates 项可用更新"),
                            )
                        }
                    }
                }
                TfIconButton(
                    TfIcons.Close,
                    tr("Close", "关闭"),
                    onClose,
                    Modifier.size(48.dp),
                    tint = c.text,
                )
            }
            Column(
                Modifier
                    .padding(end = 8.dp, top = 6.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (ui != null) ServerUpdateSection(environment, live, ui)
                if (agents != null) AgentUpdatesSection(environment.name, agentRows, live, canManageAgents, agents)
            }
        }
    }
}

/** The machine menu's entry; only for a current, connected machine whose capabilities are read or that has agents to update. */
@Composable
internal fun ServerUpdateMenuItem(agents: Boolean = false, open: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                if (agents) tr("Updates…", "更新…") else tr("T3 Code version…", "T3 Code 版本…"),
            )
        },
        leadingIcon = { Icon(TfIcons.Refresh, null, Modifier.size(20.dp)) },
        onClick = open,
    )
}

/** The card or menu entry shows for [environmentId]: its capabilities are read, or kept through a running update's restart. */
internal fun ServerUpdateUi.appliesTo(environmentId: String): Boolean = maintenance?.environmentId == environmentId

/**
 * How many things can be updated on [environmentId], for the dot on the current machine: T3 Code when a check found a target version and updates
 * are not managed by someone else, plus each agent row that is behind. Zero unless the machine is the connected one.
 */
internal fun updatesAvailableCount(
    environmentId: String?,
    connected: Boolean,
    server: ServerUpdateUi?,
    agentRows: List<AgentUpdateRow>,
): Int {
    if (environmentId == null || !connected) return 0
    val checked = server?.view?.update as? ServerUpdateState.Checked
    val serverUpdate = checked != null &&
        checked.environmentId == environmentId &&
        checked.check.targetVersion != null &&
        server.maintenance?.environmentId == environmentId &&
        server.maintenance.updatesManagedBy == null
    return (if (serverUpdate) 1 else 0) + agentRows.count { it.behind }
}

/** [updatesAvailableCount] for the connected machine in [state], read from the app's update controllers. */
@Composable
internal fun currentMachineUpdateCount(state: ClientState): Int {
    val server = LocalServerUpdate.current
    val agents = LocalProviderUpdate.current
    val id = state.environment?.id
    val connected = state.connection == ConnectionStatus.Connected
    val rows = if (id != null && connected) agents?.rowsFor(id, state.providers).orEmpty() else emptyList()
    return updatesAvailableCount(id, connected, server, rows)
}

/** The blue badge dot of "updates available", ringed with [ring] (the surface behind it) so it reads on top of an avatar or pill. */
@Composable
internal fun UpdateDot(ring: Color, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    Box(
        modifier
            .size(size + 4.dp)
            .background(ring, CircleShape)
            .padding(2.dp)
            .background(Tf.colors.blue, CircleShape),
    )
}

/** The sheet behind "Updates available…": the update cards of the current machine, with the arguments the Machines card passes. */
@Composable
internal fun CurrentMachineUpdateDialog(state: ClientState, onClose: () -> Unit) {
    val environment = state.environment
    val server = environment?.let { env -> LocalServerUpdate.current?.takeIf { it.appliesTo(env.id) } }
    val agents = LocalProviderUpdate.current
    val rows = if (environment != null) agents?.rowsFor(environment.id, state.providers).orEmpty() else emptyList()
    // Nothing to show (disconnected, capabilities gone): tell the host to forget it was open, so it does not pop up again on reconnect.
    if (environment == null || (server == null && rows.isEmpty())) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    ServerUpdateDialog(
        environment = environment,
        live = state.connection == ConnectionStatus.Connected && state.shellLive,
        ui = server,
        agents = agents?.takeIf { rows.isNotEmpty() },
        agentRows = rows,
        canManageAgents = state.canManageProviders,
        onClose = onClose,
    )
}
