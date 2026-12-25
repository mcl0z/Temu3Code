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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.McpSettingsViewState
import com.tajchert.trefoil.McpSwitchKey
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.handPointer

/** Opens the MCP servers screen; null (previews, screenshots) hides the menu entry. */
internal val LocalMcpSettings = staticCompositionLocalOf<(() -> Unit)?> { null }

/** What the current connection and grants allow. Switches are off whenever the machine's state is not live. */
data class McpSettingsAccess(
    val live: Boolean,
    val canSwitchServers: Boolean,
    val canSwitchAgentServers: Boolean,
)

internal fun mcpSettingsAccess(state: ClientState): McpSettingsAccess =
    McpSettingsAccess(
        live = state.shellLive,
        canSwitchServers = state.shellLive && state.canManageProviders,
        canSwitchAgentServers = state.shellLive && state.canWriteSettings,
    )

internal class McpSettingsActions(
    val onRefresh: () -> Unit,
    val onServer: (name: String, on: Boolean) -> Unit,
    val onAgentServer: (name: String, on: Boolean) -> Unit,
    val onClose: () -> Unit,
    val onEagerServer: ((name: String, eager: Boolean) -> Unit)? = null,
)

/** The app menu's entry; disabled until the machine's state is live. */
@Composable
internal fun McpSettingsMenuItem(state: ClientState, close: () -> Unit) {
    val open = LocalMcpSettings.current ?: return
    if (state.environment == null) return
    DropdownMenuItem(
        text = { Text(tr("MCP servers…", "MCP 服务…")) },
        enabled = state.shellLive,
        leadingIcon = { Icon(TfIcons.Wrench, null, Modifier.size(20.dp)) },
        onClick = {
            close()
            open()
        },
    )
}

/** The MCP servers screen as a sheet (dialog on wide windows). */
@Composable
internal fun McpSettingsSheet(
    view: McpSettingsViewState,
    machine: String,
    access: McpSettingsAccess,
    actions: McpSettingsActions,
) {
    TfAdaptiveSheet(actions.onClose, dialogMaxWidth = 520.dp) {
        McpSettingsContent(
            view = view,
            machine = machine,
            access = access,
            actions = actions,
            modifier = Modifier.verticalScroll(rememberScrollState()),
        )
    }
}

/** Full-screen variant using the active themed [Tf.colors.screenBg]. */
@Composable
internal fun McpSettingsScreen(
    view: McpSettingsViewState,
    machine: String,
    access: McpSettingsAccess,
    actions: McpSettingsActions,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxSize()
            .background(Tf.colors.screenBg),
    ) {
        McpSettingsContent(
            view = view,
            machine = machine,
            access = access,
            actions = actions,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        )
    }
}

/** T3 Code's own MCP servers, then the ones the agents on [machine] configure themselves. */
@Composable
internal fun McpSettingsContent(
    view: McpSettingsViewState,
    machine: String,
    access: McpSettingsAccess,
    actions: McpSettingsActions,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val settings = view.settings
    val enabledT3Count = settings?.servers?.count { it.enabled } ?: 0
    val enabledAgentCount = settings?.agentServers?.count { !it.off } ?: 0

    Column(
        modifier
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
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TfIcons.Wrench, contentDescription = null, Modifier.size(16.dp), tint = c.accent)
                }
                Text(
                    tr("MCP servers", "MCP 服务"),
                    style = MaterialTheme.typography.headlineSmall,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (settings != null && (settings.servers.isNotEmpty() || !settings.agentServers.isNullOrEmpty())) {
                    McpCountPill(enabledT3Count + enabledAgentCount)
                }
            }
            val canRefresh = access.live && !view.loading
            TfIconButton(
                TfIcons.Refresh,
                tr("Refresh", "刷新"),
                actions.onRefresh,
                Modifier.size(48.dp),
                enabled = canRefresh,
                tint = if (canRefresh) c.text else c.muted.copy(alpha = 0.5f),
            )
            TfIconButton(
                TfIcons.Close,
                tr("Close", "关闭"),
                actions.onClose,
                Modifier.size(48.dp),
                tint = c.text,
            )
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                tr("Tools the agents on $machine can call.", "$machine 上的 Agent 可调用的工具服务。"),
                style = TrefoilType.preview,
                color = c.muted,
            )

            AnimatedVisibility(
                visible = view.loading || view.changing != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Md3WavyLinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    color = c.accent,
                    trackColor = c.s2,
                )
            }

            if (!access.live) {
                McpBanner(
                    text = tr(
                        "Offline or out of date. Changes wait for a live connection.",
                        "离线或状态已过期，恢复实时连接后才能修改。",
                    ),
                    tint = c.amber,
                    container = c.amberSoft,
                )
            }

            view.changeError?.let { McpErrorBanner(it) }
            view.loadError?.let { error ->
                McpErrorBanner(error) {
                    TextButton(
                        onClick = actions.onRefresh,
                        enabled = access.live && !view.loading,
                        modifier = Modifier.handPointer(access.live && !view.loading),
                    ) {
                        Text(tr("Try again", "重试"), color = c.red, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (settings == null) {
                if (view.loading) {
                    McpLoadingCard()
                }
                return@Column
            }

            // Section 1: T3 Code's own MCP servers
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                McpSectionHeader(
                    title = "T3 Code",
                    enabledCount = if (settings.servers.isNotEmpty()) enabledT3Count else null,
                    totalCount = settings.servers.size,
                )
                McpCard {
                    if (settings.servers.isEmpty()) {
                        McpEmptyRow(
                            tr(
                                "No MCP servers configured in T3 Code.",
                                "T3 Code 中尚未配置 MCP 服务。",
                            ),
                        )
                    } else {
                        settings.servers.forEachIndexed { index, server ->
                            if (index > 0) HorizontalDivider(color = c.line.copy(alpha = 0.65f))
                            McpRow(
                                name = server.name,
                                detail = listOf(server.summary),
                                on = server.enabled,
                                enabled = access.canSwitchServers && view.changing == null,
                                changing = view.changing == McpSwitchKey(server.name, agent = false),
                                onChange = { actions.onServer(server.name, it) },
                                eager = server.eager,
                                eagerEnabled = access.canSwitchAgentServers && view.changing == null,
                                eagerChanging = view.changing == McpSwitchKey(server.name, agent = false, eager = true),
                                onEagerChange = actions.onEagerServer?.let { cb -> { next -> cb(server.name, next) } },
                            )
                        }
                    }
                }
                if (settings.servers.isNotEmpty() && access.live && !access.canSwitchServers) {
                    McpFootnote(
                        tr(
                            "This connection may not change T3 Code's servers.",
                            "当前连接没有修改 T3 Code MCP 服务的权限。",
                        ),
                    )
                }
                if (settings.servers.any { it.enabled } && settings.agentServers.isNullOrEmpty() && actions.onEagerServer != null) {
                    McpFootnote(
                        tr(
                            "Eager loads tool definitions immediately when a thread starts instead of deferring them for search.",
                            "开启「预热」后，对话启动时即会立即加载该服务的工具定义，而非延迟按需搜索。",
                        ),
                    )
                }
            }

            // Section 2: Agent-configured MCP servers
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val agents = settings.agentServers
                McpSectionHeader(
                    title = tr("From your agents", "来自你的 Agent 配置"),
                    enabledCount = if (!agents.isNullOrEmpty()) enabledAgentCount else null,
                    totalCount = agents?.size ?: 0,
                )
                when {
                    settings.agentServersError != null -> McpErrorBanner(settings.agentServersError!!)
                    agents == null -> McpCard {
                        McpEmptyRow(
                            tr(
                                "This connection may not read the agents' own servers.",
                                "当前连接没有读取 Agent 自带 MCP 服务的权限。",
                            ),
                        )
                    }
                    agents.isEmpty() -> McpCard {
                        McpEmptyRow(
                            tr(
                                "No agent configures a server of its own.",
                                "当前没有 Agent 单独配置 MCP 服务。",
                            ),
                        )
                    }
                    else -> {
                        McpCard {
                            agents.forEachIndexed { index, server ->
                                if (index > 0) HorizontalDivider(color = c.line.copy(alpha = 0.65f))
                                val detail = listOfNotNull(
                                    server.agents
                                        .joinToString { if (it == "claudeAgent") "Claude" else usageProviderLabel(it) }
                                        .takeIf { it.isNotEmpty() },
                                    if (server.addedToT3) {
                                        tr("Added to T3 Code — switch it above", "已添加到 T3 Code，请在上方切换")
                                    } else {
                                        server.summary
                                    },
                                )
                                McpRow(
                                    name = server.name,
                                    detail = detail,
                                    on = !server.off,
                                    enabled = access.canSwitchAgentServers && !server.addedToT3 && view.changing == null,
                                    changing = view.changing == McpSwitchKey(server.name, agent = true),
                                    onChange = { actions.onAgentServer(server.name, it) },
                                    eager = server.eager,
                                    eagerEnabled = access.canSwitchAgentServers && !server.addedToT3 && view.changing == null,
                                    eagerChanging = view.changing == McpSwitchKey(server.name, agent = false, eager = true),
                                    onEagerChange = if (!server.addedToT3) {
                                        actions.onEagerServer?.let { cb -> { next -> cb(server.name, next) } }
                                    } else null,
                                )
                            }
                        }
                        McpFootnote(
                            tr(
                                "Turning one off keeps every agent in T3 Code from loading it. Their config files stay as they are.",
                                "关闭后，T3 Code 中的所有 Agent 都不会再加载该服务；原始配置文件不会被改动。",
                            ),
                        )
                        if (actions.onEagerServer != null) {
                            McpFootnote(
                                tr(
                                    "Eager loads tool definitions immediately when a thread starts instead of deferring them for search.",
                                    "开启「预热」后，对话启动时即会立即加载该服务的工具定义，而非延迟按需搜索。",
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun McpSectionHeader(title: String, enabledCount: Int?, totalCount: Int) {
    val c = Tf.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            style = TrefoilType.section,
            color = c.muted,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (enabledCount != null && totalCount > 0) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                RollingNumberText(
                    value = enabledCount,
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = if (enabledCount > 0) c.accent else c.muted,
                )
                Text(
                    "/$totalCount",
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                    color = c.muted,
                )
            }
        }
    }
}

@Composable
private fun McpCountPill(count: Int) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (count > 0) c.accentSoft else c.s2,
    ) {
        RollingNumberText(
            value = count,
            style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = if (count > 0) c.accent else c.muted,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            contentDescription = tr("$count enabled MCP servers", "已启用 $count 个 MCP 服务"),
        )
    }
}

@Composable
private fun McpCard(content: @Composable () -> Unit) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun McpLoadingCard() {
    val c = Tf.colors
    McpCard {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Md3MorphingLoadingIndicator(size = 20.dp, color = c.accent)
            Text(
                tr("Loading MCP servers…", "正在读取 MCP 服务…"),
                style = TrefoilType.preview,
                color = c.muted,
            )
        }
    }
}

@Composable
private fun McpEmptyRow(text: String) {
    Text(
        text,
        style = TrefoilType.meta,
        color = Tf.colors.muted,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

@Composable
private fun McpRow(
    name: String,
    detail: List<String>,
    on: Boolean,
    enabled: Boolean,
    changing: Boolean,
    onChange: (Boolean) -> Unit,
    eager: Boolean = false,
    eagerEnabled: Boolean = false,
    eagerChanging: Boolean = false,
    onEagerChange: ((Boolean) -> Unit)? = null,
) {
    val c = Tf.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .handPointer(enabled)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (on) c.green else c.muted.copy(alpha = 0.4f)),
                )
                Text(
                    name,
                    style = TrefoilType.rowTitle.copy(fontSize = 15.sp),
                    color = if (enabled || changing) c.text else c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            detail.forEach {
                Text(
                    it,
                    style = TrefoilType.meta,
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (changing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Md3MorphingLoadingIndicator(size = 12.dp, color = c.accent)
                    Text(
                        tr("Saving…", "正在保存…"),
                        style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                        color = c.accent,
                    )
                }
            }
        }
        if (on && onEagerChange != null) {
            McpEagerPill(
                eager = eager,
                enabled = eagerEnabled,
                changing = eagerChanging,
                onToggle = { onEagerChange(!eager) },
            )
        }
        Switch(
            checked = on,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = c.accent,
                checkedThumbColor = c.onAccent,
                uncheckedTrackColor = c.s2,
                uncheckedBorderColor = c.line,
                uncheckedThumbColor = c.muted,
            ),
        )
    }
}

@Composable
private fun McpEagerPill(
    eager: Boolean,
    enabled: Boolean,
    changing: Boolean,
    onToggle: () -> Unit,
) {
    val c = Tf.colors
    val container = if (eager) c.accentSoft else c.s2
    val border = if (eager) c.accent.copy(alpha = 0.55f) else c.line
    val contentColor = if (eager) c.accent else c.muted
    Surface(
        onClick = onToggle,
        enabled = enabled,
        shape = RoundedCornerShape(999.dp),
        color = container,
        border = BorderStroke(1.dp, border),
        modifier = Modifier.handPointer(enabled),
    ) {
        Row(
            Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (changing) {
                Md3MorphingLoadingIndicator(size = 10.dp, color = contentColor)
            } else {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (eager) c.accent else c.muted.copy(alpha = 0.45f)),
                )
            }
            Text(
                tr("Eager", "预热"),
                style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                color = if (enabled || changing) contentColor else contentColor.copy(alpha = 0.55f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun McpFootnote(text: String) {
    Text(
        text,
        style = TrefoilType.meta,
        color = Tf.colors.muted,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun McpBanner(text: String, tint: Color, container: Color) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = container,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(TfIcons.CircleAlert, contentDescription = null, Modifier.size(16.dp), tint = tint)
            Text(text, style = TrefoilType.meta, color = tint, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun McpErrorBanner(text: String, action: (@Composable () -> Unit)? = null) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = c.red.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, c.red.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(TfIcons.CircleAlert, contentDescription = null, Modifier.padding(top = 1.dp).size(16.dp), tint = c.red)
                Text(text, style = TrefoilType.preview, color = c.red, modifier = Modifier.weight(1f))
            }
            if (action != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    action()
                }
            }
        }
    }
}
