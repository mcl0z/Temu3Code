package com.tajchert.trefoil.ui.ports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.PortForward
import com.tajchert.trefoil.core.model.PortForwardError
import com.tajchert.trefoil.core.model.PortForwardStatus
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.AdaptiveSpec
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.tr

/**
 * Full-pane list of the dev servers T3 found on the connected machine, with forward state and the Open,
 * Open in browser and Stop forward actions. Stateless apart from the manual-port dialog. [hosted] drops the back arrow and
 * leaves Back to the host (a navigation rail or a side panel is beside it).
 */
@Composable
fun PortsScreen(state: PortsUiState, actions: PortsActions, modifier: Modifier = Modifier, hosted: Boolean = false) {
    var manualDialog by rememberSaveable { mutableStateOf(false) }
    PortsList(state, actions, modifier, hosted = hosted, onManual = { manualDialog = true })
    if (manualDialog) ForwardPortDialog(onDismiss = { manualDialog = false }, onConfirm = { port -> manualDialog = false; actions.onForwardManual(port) })
}

/** Cards per row for a list [widthDp] wide: one below 600dp (today's column), two from 600 to 839, then as many 280dp columns as fit. */
internal fun portGridColumns(widthDp: Float): Int = when {
    widthDp < AdaptiveSpec.MediumMinWidth -> 1
    widthDp < AdaptiveSpec.ExpandedMinWidth -> 2
    else -> ((widthDp - 2 * GRID_PADDING_DP + GRID_GAP_DP) / (GRID_MIN_COLUMN_DP + GRID_GAP_DP)).toInt().coerceAtLeast(2)
}

private const val GRID_PADDING_DP = 14f
private const val GRID_GAP_DP = 10f
private const val GRID_MIN_COLUMN_DP = 280f

/**
 * The list with its header. [selectedPort] marks the row whose forward is open in the detail pane (null: nothing is selectable).
 * [showTitle] false leaves only the status line, for a host that already names the pane. [embedded] drops the header row and its
 * divider altogether (the docked side panel's tab bar replaces them). The manual-port dialog belongs to the caller.
 * [takesBack] false while a page is open beside the list: Back belongs to the page first (history, then close), whichever of the two
 * was composed last.
 */
@Composable
internal fun PortsList(
    state: PortsUiState, actions: PortsActions, modifier: Modifier = Modifier, hosted: Boolean = false, showTitle: Boolean = true,
    selectedPort: Int? = null, takesBack: Boolean = true, embedded: Boolean = false, onManual: () -> Unit,
) {
    val c = Tf.colors
    val compactHeight = LocalCompactHeight.current
    PlatformBackHandler(enabled = !hosted && takesBack, onBack = actions.onBack)
    Column(modifier.fillMaxSize().background(c.screenBg)) {
        // [embedded]: the docked side panel's tab bar already names the list and carries the forward action, so no header row.
        if (!embedded) Row(
            Modifier.fillMaxWidth().heightIn(min = if (compactHeight) 48.dp else 64.dp).padding(start = if (hosted) 12.dp else 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!hosted) TfIconButton(TfIcons.Back, tr("Back to conversations", "返回对话列表"), actions.onBack, iconSize = 22.dp, tint = c.text)
            val subtitle = if (state.live || !state.supported) tr("Listening on the connected machine", "正在监听已连接设备") else tr("Scanning the connected machine…", "正在扫描已连接设备…")
            if (showTitle) Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(tr("Dev servers", "开发服务"), style = TrefoilType.rowTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = TrefoilType.meta, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else Text(subtitle, Modifier.weight(1f).padding(start = 4.dp), style = TrefoilType.meta, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.supported) TfIconButton(TfIcons.Plus, tr("Forward a port…", "转发端口…"), onManual, enabled = state.canForward, iconSize = 22.dp, tint = if (state.canForward) c.text else c.muted)
        }
        if (!embedded) HorizontalDivider(color = c.line)
        state.stoppedNotice?.let { message -> StoppedNotice(message, actions.onDismissStoppedNotice) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) { PortsBody(state, actions, selectedPort, portGridColumns(maxWidth.value), onManual) }
    }
}

/** One thing in the list, so the single column and the grid draw the same content. */
private sealed interface Entry {
    val key: String
    data class Notice(val message: String, override val key: String) : Entry
    data class Section(val label: String, val topPadding: Int, override val key: String) : Entry
    data class Card(val row: PortRow) : Entry { override val key get() = "port:${row.port}" }
    data object Manual : Entry { override val key get() = "manual" }
}

@Composable
private fun PortsBody(state: PortsUiState, actions: PortsActions, selectedPort: Int?, columns: Int, onManual: () -> Unit) {
    val rows = portRows(state)
    when {
        !state.supported -> PortsEmptyState(TfIcons.Alert, tr("Port forwarding is not available", "不支持端口转发"), tr("This T3 server is too old to list dev servers or forward ports. Update T3 Code on the machine, then reconnect.", "此 T3 服务端版本过旧，无法列出开发服务或转发端口。请更新设备上的 T3 Code 后重连。"))
        rows.isEmpty() && state.tunnelsDisabled -> PortsEmptyState(TfIcons.Lock, tr("Tunnels are turned off", "隧道功能已关闭"), tr("Turn on browser tunnels in T3 Code settings on the machine to open its dev servers here.", "请在设备的 T3 Code 设置中开启浏览器隧道，以在此打开其开发服务。"))
        rows.isEmpty() -> PortsEmptyState(
            icon = TfIcons.Globe,
            title = if (state.live) tr("No dev servers yet", "暂无开发服务") else tr("Looking for dev servers…", "正在查找开发服务…"),
            body = if (state.live) tr("Start a dev server in a terminal or ask an agent to run one. It shows up here when it starts listening.", "在终端启动开发服务或让代理运行后，监听中的服务会自动显示在此处。") else null,
            loading = !state.live,
        ) { if (state.canForward) OutlinedButton(onClick = onManual) { Text(tr("Forward a port…", "转发端口…")) } }
        else -> {
            val mine = rows.filter { it.inSelectedThread }
            val others = rows.filterNot { it.inSelectedThread }
            val disabledNotice = tr("Turn on browser tunnels in T3 Code settings on the machine to open its dev servers here.", "请在设备的 T3 Code 设置中开启浏览器隧道，以在此打开其开发服务。")
            val readOnlyNotice = tr("Opening a server needs write access to this machine.", "打开服务需要该设备的写入权限。")
            val thisThreadSection = tr("This conversation", "当前对话")
            val otherSection = tr("On this machine", "当前设备")
            val entries = buildList {
                if (state.tunnelsDisabled) add(Entry.Notice(disabledNotice, "notice:disabled"))
                else if (!state.canWrite) add(Entry.Notice(readOnlyNotice, "notice:read-only"))
                if (mine.isNotEmpty()) {
                    add(Entry.Section(thisThreadSection, 4, "section:thread"))
                    mine.forEach { add(Entry.Card(it)) }
                }
                if (others.isNotEmpty()) {
                    if (mine.isNotEmpty()) add(Entry.Section(otherSection, 12, "section:other"))
                    others.forEach { add(Entry.Card(it)) }
                }
                if (state.canForward) add(Entry.Manual)
            }
            if (columns <= 1) LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(entries, key = { it.key }) { EntryContent(it, state, actions, selectedPort, fillWidth = true, onManual) }
            } else LazyVerticalGrid(
                GridCells.Fixed(columns), Modifier.fillMaxSize(), contentPadding = PaddingValues(GRID_PADDING_DP.dp),
                horizontalArrangement = Arrangement.spacedBy(GRID_GAP_DP.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(entries, key = { it.key }, span = { if (it is Entry.Card) GridItemSpan(1) else GridItemSpan(maxLineSpan) }) {
                    EntryContent(it, state, actions, selectedPort, fillWidth = false, onManual)
                }
            }
        }
    }
}

@Composable
private fun EntryContent(entry: Entry, state: PortsUiState, actions: PortsActions, selectedPort: Int?, fillWidth: Boolean, onManual: () -> Unit) {
    when (entry) {
        is Entry.Notice -> Notice(entry.message)
        is Entry.Section -> SectionLabel(entry.label, Modifier.padding(start = 4.dp, top = entry.topPadding.dp))
        is Entry.Card -> PortRowCard(entry.row, state, actions, selectedPort)
        Entry.Manual -> OutlinedButton(onClick = onManual, if (fillWidth) Modifier.fillMaxWidth().padding(top = 6.dp) else Modifier.padding(top = 6.dp)) {
            Icon(TfIcons.Plus, null, Modifier.size(16.dp))
            Text(tr("Forward a port…", "转发端口…"), Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun Notice(message: String) {
    val c = Tf.colors
    Surface(shape = RoundedCornerShape(12.dp), color = c.amberSoft, contentColor = c.amber) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(TfIcons.Alert, null, Modifier.size(18.dp))
            Text(message, style = TrefoilType.meta, color = c.amber)
        }
    }
}

@Composable
private fun StoppedNotice(message: String, onDismiss: () -> Unit) {
    val c = Tf.colors
    Surface(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), shape = RoundedCornerShape(12.dp), color = c.amberSoft, contentColor = c.amber) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(TfIcons.Alert, null, Modifier.size(18.dp))
            Text(message, Modifier.weight(1f).padding(vertical = 6.dp), style = TrefoilType.meta, color = c.amber)
            TextButton(onClick = onDismiss) { Text(tr("Dismiss", "关闭"), color = c.amber) }
        }
    }
}

@Composable
internal fun PortsEmptyState(
    icon: ImageVector,
    title: String,
    body: String?,
    loading: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val c = Tf.colors
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(56.dp).background(c.s2, CircleShape), contentAlignment = Alignment.Center) {
            if (loading) Md3MorphingLoadingIndicator(size = 24.dp, color = c.accent)
            else Icon(icon, null, Modifier.size(26.dp), tint = c.muted)
        }
        Text(title, Modifier.padding(top = 16.dp), style = TrefoilType.rowTitle, color = c.text, textAlign = TextAlign.Center)
        if (body != null) Text(body, Modifier.padding(top = 8.dp), style = TrefoilType.preview, color = c.muted, textAlign = TextAlign.Center)
        if (action != null) Box(Modifier.padding(top = 20.dp)) { action() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PortRowCard(row: PortRow, state: PortsUiState, actions: PortsActions, selectedPort: Int?) {
    val c = Tf.colors
    val forward = row.forward
    val selected = selectedPort != null && row.port == selectedPort
    Surface(
        if (selectedPort != null) Modifier.semantics { this.selected = selected } else Modifier,
        // Selected like the Machines list's card: same fill, 2dp accent outline (the Open pill is c.s2, so a c.s2 fill swallowed it).
        shape = RoundedCornerShape(16.dp), color = c.s1, border = if (selected) BorderStroke(2.dp, c.accent) else BorderStroke(1.dp, c.line),
    ) {
        Box {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(":${row.port}", style = TrefoilType.rowTitle.copy(fontFamily = TrefoilType.mono.fontFamily), color = c.text, maxLines = 1)
                    Text(
                        row.server?.processName?.takeIf { it.isNotBlank() }
                            ?: if (row.server == null) tr("Manual forward", "手动转发") else tr("Unknown process", "未知进程"),
                        Modifier.weight(1f), style = TrefoilType.meta, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                ownerLabel(row, state)?.let { Text(it, style = TrefoilType.meta, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                ForwardStateLine(forward)
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    FilledTonalButton(onClick = { actions.onOpenInApp(row.port) }, enabled = state.canForward, contentPadding = BUTTON_PADDING) {
                        Text(tr("Open", "打开"))
                    }
                    OutlinedButton(onClick = { actions.onOpenExternal(row.port) }, enabled = state.canForward, contentPadding = BUTTON_PADDING) {
                        Text(tr("Open in browser", "在浏览器中打开"))
                    }
                    if (forward != null) TextButton(onClick = { actions.onStopForward(row.port) }, contentPadding = BUTTON_PADDING) {
                        Text(tr("Stop forward", "停止转发"))
                    }
                }
            }
        }
    }
}

private val BUTTON_PADDING = PaddingValues(horizontal = 14.dp, vertical = 0.dp)

/** "Agent · title" or "Terminal · title"; the bare kind when the thread title is unknown; null for no owner. */
@Composable
private fun ownerLabel(row: PortRow, state: PortsUiState): String? {
    val title = row.ownerThreadId?.let { state.threadTitles[it] }?.takeIf { it.isNotBlank() }
    return when (row.ownerKind) {
        PortOwnerKind.Agent -> if (title != null) tr("Agent · $title", "代理 · $title") else tr("Agent", "代理")
        PortOwnerKind.Terminal -> if (title != null) tr("Terminal · $title", "终端 · $title") else tr("Terminal", "终端")
        PortOwnerKind.None -> null
    }
}

@Composable
private fun ForwardStateLine(forward: PortForward?) {
    val c = Tf.colors
    val error = forward?.error?.messageText()
    val local = forward?.localPort ?: forward?.remotePort
    val (color: Color, text: String) = when {
        forward == null -> c.muted to tr("Not forwarded", "未转发")
        forward.status == PortForwardStatus.Starting -> c.blue to tr("Starting forward…", "正在建立转发…")
        forward.status == PortForwardStatus.Failed -> {
            val reason = error ?: PortForwardError.Unreachable.messageText()
            c.red to tr("Forward failed · $reason", "转发失败 · $reason")
        }
        error != null -> c.amber to tr("Forwarded to localhost:${local!!} · $error", "已转发至 localhost:$local · $error")
        forward.activeConnections > 0 -> c.green to tr("Forwarded to localhost:${local!!} · ${forward.activeConnections} open", "已转发至 localhost:$local · ${forward.activeConnections} 个连接")
        else -> c.green to tr("Forwarded to localhost:${local!!}", "已转发至 localhost:$local")
    }
    val isLiveCountLine = forward != null && forward.status != PortForwardStatus.Failed && forward.status != PortForwardStatus.Starting && error == null
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.padding(top = 6.dp).size(8.dp).background(color, CircleShape))
        if (isLiveCountLine) {
            RollingNumericText(text, style = TrefoilType.meta, color = color, overflow = TextOverflow.Ellipsis, allowTrailingEllipsis = true)
        } else {
            Text(text, style = TrefoilType.meta, color = if (forward == null) c.muted else color, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

internal fun PortForwardError.messageText(): String = when (this) {
    PortForwardError.TunnelDisabled -> l10n("Tunnels are turned off on this T3 server.", "此 T3 服务端未开启隧道功能。")
    PortForwardError.PortRefused -> l10n("Nothing is listening on that port, or T3 reserves it.", "该端口未在监听，或已被 T3 保留。")
    PortForwardError.ServerOutdated -> l10n("This T3 server is too old for port forwarding.", "此 T3 服务端版本过旧，不支持端口转发。")
    PortForwardError.Unauthorized -> l10n("Not authorized to open tunnels. Reconnect this machine.", "无权开启隧道，请重新连接此设备。")
    PortForwardError.Unreachable -> l10n("Could not reach the server. Check the connection.", "无法连接到服务端，请检查网络。")
    PortForwardError.LocalBindFailed -> l10n("No free port on this device to forward to.", "本机暂无可用端口用于转发。")
}

@Composable
internal fun ForwardPortDialog(onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val c = Tf.colors
    var text by rememberSaveable { mutableStateOf("") }
    val port = parsePortInput(text)
    val invalid = text.isNotBlank() && port == null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.sheet,
        shape = RoundedCornerShape(28.dp),
        title = { Text(tr("Forward a port", "转发端口")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Enter a port on the connected machine that discovery missed.", "输入已连接设备上未被自动发现的端口号。"), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text, onValueChange = { text = it.filter { ch -> ch in '0'..'9' }.take(5) },
                    label = { Text(tr("Port (1–65535)", "端口（1–65535）")) }, singleLine = true, isError = invalid,
                    supportingText = if (invalid) ({ Text(tr("Enter a number from 1 to 65535.", "请输入 1 到 65535 之间的数字。")) }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (port != null) onConfirm(port) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { if (port != null) onConfirm(port) }, enabled = port != null) { Text(tr("Forward", "开始转发")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "取消")) } },
    )
}
