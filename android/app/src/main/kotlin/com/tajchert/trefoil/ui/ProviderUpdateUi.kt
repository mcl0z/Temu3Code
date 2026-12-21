/* Wording adapted from T3 Code `ProviderInstanceCard` and `ProviderUpdateLaunchNotification.logic.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.AgentRun
import com.tajchert.trefoil.AgentUpdateRow
import com.tajchert.trefoil.ProviderUpdateViewState
import com.tajchert.trefoil.agentUpdateRows
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.resolveRun
import com.tajchert.trefoil.ui.adaptive.handPointer
import kotlinx.coroutines.delay

/** What the agent card's buttons do. Sending an update only ever follows the confirmation dialog. */
internal class ProviderUpdateActions(
    val onUpdate: (instanceId: String) -> Unit,
    val onUpdateAll: (instanceIds: List<String>) -> Unit,
    val onDismiss: (driver: String) -> Unit,
)

/** The controller's state and actions, for the Machines screen. */
internal data class ProviderUpdateUi(val view: ProviderUpdateViewState, val actions: ProviderUpdateActions)

/** Provided by the app; null (previews, tests) hides the agent update card. */
internal val LocalProviderUpdate = staticCompositionLocalOf<ProviderUpdateUi?> { null }

internal val AGENT_PERMISSION_TEXT: String
    get() = l10n(
        "This sign-in cannot update agents on this machine.",
        "当前登录凭证没有更新该机器 Agent 的权限。",
    )

internal val AGENT_UNKNOWN_TEXT: String
    get() = l10n(
        "The update may have started. Check the agent's version before trying again.",
        "更新可能已启动，请先检查该 Agent 的版本后再重试。",
    )

internal val AGENT_UPDATED_TEXT: String
    get() = l10n(
        "New sessions will use the updated agent.",
        "新建对话将使用更新后的 Agent。",
    )

private fun agentVersion(value: String?) = value?.let { if (it.startsWith("v")) it else "v$it" }

/** "Codex v0.45.0 → v0.46.0 available", with whichever versions the server reported. */
internal fun agentAvailableText(row: AgentUpdateRow): String {
    val from = agentVersion(row.currentVersion)
    val to = agentVersion(row.latestVersion)
    return when {
        from != null && to != null -> l10n("${row.name} $from → $to available", "${row.name} 可从 $from 更新至 $to")
        to != null -> l10n("${row.name} $to available", "${row.name} 有新版本 $to 可用")
        else -> l10n("${row.name} update available", "${row.name} 有可用更新")
    }
}

/** The names of [rows], formatted for English ("A", "A and B", "A, B, and C") or Chinese ("A、B、C"). */
internal fun agentNames(rows: List<AgentUpdateRow>): String {
    val names = rows.map { it.name }
    if (isChineseLocale()) return names.joinToString("、")
    return when {
        names.size <= 1 -> names.joinToString("")
        names.size == 2 -> "${names[0]} and ${names[1]}"
        else -> names.dropLast(1).joinToString(", ") + ", and " + names.last()
    }
}

/** The rows the Machines screen shows for [environmentId], from the connected machine's catalog and this app's own sends. */
internal fun ProviderUpdateUi.rowsFor(
    environmentId: String,
    providers: List<ProviderInstance>,
): List<AgentUpdateRow> =
    agentUpdateRows(providers, view.runs.takeIf { view.environmentId == environmentId } ?: emptyMap())

/**
 * The card as the Machines screen uses it; empty unless this is the connected machine and an agent has something to show.
 * [live] is a Connected machine with a live shell; [canManage] is the session's `providers:manage`.
 */
@Composable
internal fun AgentUpdatesSection(
    environmentName: String,
    rows: List<AgentUpdateRow>,
    live: Boolean,
    canManage: Boolean,
    ui: ProviderUpdateUi,
    modifier: Modifier = Modifier,
) {
    if (rows.isEmpty()) return
    AgentUpdatesCard(
        machine = environmentName,
        rows = rows,
        runs = ui.view.runs,
        updatingAll = ui.view.updatingAll,
        live = live,
        canManage = canManage,
        actions = ui.actions,
        modifier = modifier,
    )
}

/** The "Agents" card: one row per agent with its version, status, the confirmed Update button or the manual command, and "Update all". */
@Composable
internal fun AgentUpdatesCard(
    machine: String,
    rows: List<AgentUpdateRow>,
    runs: Map<String, AgentRun>,
    updatingAll: Boolean,
    live: Boolean,
    canManage: Boolean,
    actions: ProviderUpdateActions,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(16.dp)
    var confirming by remember { mutableStateOf<List<String>?>(null) }
    val busy = updatingAll || runs.values.any { it is AgentRun.Sending } || rows.any { it.active }
    val enabled = live && canManage && !busy
    val offerable = rows.filter { it.oneClick }
    val behindCount = rows.count { it.behind }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("agent-update-card"),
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TfIcons.Bot, contentDescription = null, Modifier.size(15.dp), tint = c.accent)
                }
                Text(
                    tr("Agents", "Agent"),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = TrefoilType.section,
                    color = c.muted,
                )
                if (behindCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = c.blueSoft,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            RollingNumberText(
                                value = behindCount,
                                style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                                color = c.blue,
                            )
                            Text(
                                tr("available", "项可更新"),
                                style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                                color = c.blue,
                            )
                        }
                    }
                }
            }

            rows.forEach { row ->
                HorizontalDivider(color = c.line.copy(alpha = 0.65f))
                AgentRow(
                    row = row,
                    run = resolveRun(runs[row.driver], row),
                    enabled = enabled,
                    actions = actions,
                    onUpdate = { confirming = listOf(row.instanceId) },
                )
            }

            if (offerable.size >= 2 || !canManage || (!live && !busy)) {
                HorizontalDivider(color = c.line.copy(alpha = 0.65f))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (offerable.size >= 2) {
                        OutlinedButton(
                            onClick = { confirming = offerable.map { it.instanceId } },
                            enabled = enabled,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, c.line),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text),
                            modifier = Modifier
                                .fillMaxWidth()
                                .handPointer(enabled)
                                .testTag("agent-update-all"),
                        ) {
                            if (updatingAll) {
                                Md3MorphingLoadingIndicator(
                                    size = 16.dp,
                                    color = c.accent,
                                    modifier = Modifier.padding(end = 8.dp),
                                )
                            }
                            Text(
                                if (updatingAll) {
                                    tr("Updating…", "正在更新…")
                                } else {
                                    tr("Update all (${offerable.size})", "全部更新 (${offerable.size})")
                                },
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (!canManage) {
                        Text(AGENT_PERMISSION_TEXT, style = TrefoilType.meta, color = c.muted)
                    } else if (!live && !busy) {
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
    }

    val chosen = confirming?.let { ids -> offerable.filter { it.instanceId in ids } }.orEmpty()
    if (chosen.isNotEmpty()) {
        AgentUpdateConfirmDialog(
            machine = machine,
            rows = chosen,
            onConfirm = {
                confirming = null
                if (chosen.size == 1) {
                    actions.onUpdate(chosen.single().instanceId)
                } else {
                    actions.onUpdateAll(chosen.map { it.instanceId })
                }
            },
            onDismiss = { confirming = null },
        )
    }
}

@Composable
private fun AgentRow(
    row: AgentUpdateRow,
    run: AgentRun?,
    enabled: Boolean,
    actions: ProviderUpdateActions,
    onUpdate: () -> Unit,
) {
    val c = Tf.colors
    var showOutput by rememberSaveable(row.instanceId) { mutableStateOf(false) }
    // This app's own result wins; otherwise what the server reports for the update.
    val failedMessage = (run as? AgentRun.Failed)?.message
        ?: (run as? AgentRun.Unknown)?.let { AGENT_UNKNOWN_TEXT }
        ?: if (run == null && (row.updateStatus == "failed" || row.updateStatus == "unchanged")) {
            row.updateMessage ?: tr("Provider update failed.", "Agent 更新失败。")
        } else {
            null
        }
    val working = run is AgentRun.Sending || row.active
    val latestBadge = agentVersion(row.latestVersion)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("agent-row-${row.instanceId}"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                row.name,
                style = TrefoilType.rowTitle.copy(fontSize = 15.sp),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (row.behind && latestBadge != null && !working && run !is AgentRun.Succeeded) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = c.accentSoft,
                ) {
                    Text(
                        text = tr("Latest $latestBadge", "最新 $latestBadge"),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                        color = c.accent,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }

        when {
            working -> {
                val queued = row.updateStatus == "queued" && run !is AgentRun.Sending
                AgentStatus(
                    text = if (queued) {
                        tr("Waiting to update ${row.name}…", "排队等待更新 ${row.name}…")
                    } else {
                        tr("Updating ${row.name}…", "正在更新 ${row.name}…")
                    },
                    color = c.muted,
                    progress = true,
                )
                row.updateMessage?.takeIf { it.isNotBlank() && row.active }?.let {
                    Text(it, style = TrefoilType.meta, color = c.muted)
                }
            }
            run is AgentRun.Succeeded -> {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        tr("${row.name} updated. $AGENT_UPDATED_TEXT", "${row.name} 已更新。$AGENT_UPDATED_TEXT"),
                        style = TrefoilType.preview,
                        color = c.green,
                        modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    TextButton(
                        onClick = { actions.onDismiss(row.driver) },
                        modifier = Modifier.handPointer(),
                    ) {
                        Text(tr("Dismiss", "忽略"))
                    }
                }
            }
            failedMessage != null -> {
                AgentStatus(failedMessage, c.red)
                if (run is AgentRun.Failed || run is AgentRun.Unknown) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = { actions.onDismiss(row.driver) },
                            modifier = Modifier.handPointer(),
                        ) {
                            Text(tr("Dismiss", "忽略"))
                        }
                    }
                }
            }
            row.behind -> AgentStatus(agentAvailableText(row), c.text)
            else -> AgentStatus(tr("${row.name} is up to date.", "${row.name} 已是最新版本。"), c.muted)
        }

        row.updateOutput?.takeIf { it.isNotBlank() && !row.active && run !is AgentRun.Sending }?.let { output ->
            TextButton(
                onClick = { showOutput = !showOutput },
                modifier = Modifier.handPointer(),
            ) {
                Icon(
                    if (showOutput) TfIcons.ChevronUp else TfIcons.ChevronDown,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(if (showOutput) tr("Hide output", "隐藏输出") else tr("Show output", "查看输出"))
            }
            AnimatedVisibility(
                visible = showOutput,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                SelectionContainer(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.s2)
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                ) {
                    Text(output, style = TrefoilType.mono, color = c.text)
                }
            }
        }

        if (row.behind && run == null && !row.active) {
            if (row.oneClick) {
                Button(
                    onClick = onUpdate,
                    enabled = enabled,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.handPointer(enabled),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = c.accent,
                        contentColor = c.onAccent,
                    ),
                ) {
                    Text(
                        row.latestVersion?.let {
                            tr("Update ${row.name} to ${agentVersion(it)}", "将 ${row.name} 更新至 ${agentVersion(it)}")
                        } ?: tr("Update ${row.name}", "更新 ${row.name}"),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            row.updateCommand?.let { AgentCommand(it, orManual = row.oneClick) }
        }
    }
}

@Composable
private fun AgentStatus(text: String, color: Color, progress: Boolean = false) {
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

/** The command to run on that machine, selectable and with a Copy button (upstream "or, update manually using"). */
@Composable
private fun AgentCommand(command: String, orManual: Boolean) {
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
        Text(
            if (orManual) {
                tr("Or update manually using", "或使用以下命令手动更新")
            } else {
                tr("Update manually on this machine using", "请在该机器上手动执行以下命令更新")
            },
            style = TrefoilType.meta,
            color = c.muted,
        )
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

/** The confirm step before any agent update is sent. One agent names its version; several are listed. */
@Composable
internal fun AgentUpdateConfirmDialog(
    machine: String,
    rows: List<AgentUpdateRow>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    val single = rows.singleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.sheet,
        shape = RoundedCornerShape(28.dp),
        title = {
            Text(
                if (single != null) {
                    tr("Update ${single.name}?", "更新 ${single.name}？")
                } else {
                    tr("Update ${rows.size} agents?", "更新 ${rows.size} 个 Agent？")
                },
                color = c.text,
            )
        },
        text = {
            Text(
                if (single != null) {
                    val ver = agentVersion(single.latestVersion)?.let { " $it" }.orEmpty()
                    tr(
                        "Install ${single.name}$ver on $machine. $AGENT_UPDATED_TEXT",
                        "将在 $machine 上安装 ${single.name}$ver。$AGENT_UPDATED_TEXT",
                    )
                } else {
                    val names = agentNames(rows)
                    tr(
                        "Update $names on $machine, one after the other. New sessions will use the updated agents.",
                        "将在 $machine 上依次更新 $names。新建对话将使用更新后的 Agent。",
                    )
                },
                color = c.muted,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    if (single != null) tr("Update", "更新") else tr("Update all", "全部更新"),
                    color = c.accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("Cancel", "取消"), color = c.muted)
            }
        },
    )
}
