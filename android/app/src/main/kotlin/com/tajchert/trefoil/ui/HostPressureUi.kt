/* Presentation adapted from T3 Code mobile `HostPressurePill.tsx` and `ThreadHostPressureIcon.tsx` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import java.util.Locale

/* ---------- Copy ---------- */

/** One title per kind; CPU and storage stalls share "overloaded" (T3 `kindTitle`). */
internal fun hostPressureTitle(kind: HostPressureKind): String = when (kind) {
    HostPressureKind.Memory -> l10n("Memory is slowing agents down", "内存不足导致 Agent 响应变慢")
    HostPressureKind.Disk -> l10n("Almost out of disk space", "磁盘空间即将耗尽")
    HostPressureKind.Cpu, HostPressureKind.Io -> l10n("Machine overloaded", "设备负载过高")
}

/** T3 `kindExplanation`; the disk text leaves out the free space when the host did not report it. */
internal fun hostPressureExplanation(kind: HostPressureKind, pressure: HostPressure?): String = when (kind) {
    HostPressureKind.Memory -> l10n("Agents keep waiting while the system frees up memory, so they may stop responding. Stopping the largest agent helps the rest.", "系统正在持续等待释放内存，Agent 可能会无响应。停止占用最大的 Agent 有助于恢复其余任务。")
    HostPressureKind.Disk -> pressure?.diskFreeBytes?.let { l10n("${formatHostBytes(it)} left where T3 Code keeps its data and worktrees. Agents fail once it is full. Remove worktrees you no longer need.", "T3 Code 存放数据与工作树的磁盘仅剩 ${formatHostBytes(it)}。空间耗尽后 Agent 将运行失败，请清理不再需要的工作树。") }
        ?: l10n("Agents fail once the disk is full. Remove worktrees you no longer need.", "磁盘空间耗尽后 Agent 将运行失败，请清理不再需要的工作树。")
    HostPressureKind.Cpu -> l10n("Work waits for a free CPU most of the time, so agents and builds run slowly.", "任务大部分时间都在等待空闲 CPU，Agent 和构建速度会明显变慢。")
    HostPressureKind.Io -> l10n("Work waits on disk reads and writes most of the time, so agents run slowly.", "任务大部分时间都在等待磁盘读写，Agent 运行速度会明显变慢。")
}

/** Memory or cores, whichever the server ranked the agents by (T3 `hostPressureAgentUsage`). */
internal fun hostPressureAgentUsage(agent: HostPressureAgent, rankedBy: HostPressureKind): String {
    val cores = agent.cpuCores
    if (rankedBy != HostPressureKind.Cpu || cores == null) return formatHostBytes(agent.memoryBytes)
    val text = trimmedNumber(cores)
    return if (cores == 1.0) l10n("$text core", "$text 核") else l10n("$text cores", "$text 核")
}

/** The row icon's text for a thread whose [agent] is among the heaviest while memory or CPU is severe. */
internal fun hostPressureThreadNote(pressure: HostPressure, agent: HostPressureAgent): String {
    val usage = hostPressureAgentUsage(agent, pressure.ranking)
    return if (pressure.ranking == HostPressureKind.Memory) l10n("Using $usage while memory is slowing agents down. Stopping it helps the rest.", "内存不足期间此任务正占用 $usage，停止它有助于缓解其他任务卡顿。")
    else l10n("Using $usage while this machine is overloaded. Stopping it helps the rest.", "设备过载期间此任务正占用 $usage，停止它有助于缓解其他任务卡顿。")
}

private fun trimmedNumber(value: Double): String = String.format(Locale.ROOT, "%.1f", value).removeSuffix(".0")

/**
 * Binary units like T3 mobile's `formatBytes`: "512 MB", "1.5 GB". The unit is chosen after rounding, so a size just under the
 * next unit reads "1 MB", never "1024 KB".
 */
internal fun formatHostBytes(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.coerceAtLeast(0).toDouble()
    var unit = 0
    while (unit < units.lastIndex && (if (unit == 0) value >= 1024 else trimmedNumber(value).toDouble() >= 1024)) { value /= 1024; unit++ }
    return if (unit == 0) "${value.toLong()} B" else "${trimmedNumber(value)} ${units[unit]}"
}

/* ---------- Pill ---------- */

/** Dismissals survive rotation and process recreation of the open screen, not the app: they are not a stored preference. */
@Composable
internal fun rememberHostPressureDismissals(key: Any?): MutableState<List<HostPressureDismissal>> = rememberSaveable(key, saver = listSaver(
    save = { state: MutableState<List<HostPressureDismissal>> -> state.value.map { "${it.kind.name}|${it.since ?: ""}|${it.until ?: ""}" } },
    restore = { saved ->
        mutableStateOf(saved.mapNotNull { entry ->
            val parts = entry.split('|')
            val kind = HostPressureKind.entries.firstOrNull { it.name == parts.getOrNull(0) } ?: return@mapNotNull null
            HostPressureDismissal(kind, parts.getOrNull(1)?.toLongOrNull(), parts.getOrNull(2)?.toLongOrNull())
        })
    })) { mutableStateOf(emptyList()) }

/**
 * Bottom-of-list warning while the connected machine is under severe pressure. Only severe pressure earns it (a machine
 * that is merely busy is working as intended), and only live state: nothing shows without a connection, since the last
 * sample of a dropped one is stale. Hiding covers one episode (`severeSince`), or an hour where the server sends none.
 */
@Composable
internal fun HostPressureHost(state: ClientState, now: Long, onOpenThread: (String) -> Unit, modifier: Modifier = Modifier) {
    val pressure = state.hostPressure?.takeIf { state.connection == ConnectionStatus.Connected } ?: return
    var dismissals by rememberHostPressureDismissals(state.environment?.id)
    val kinds = shownHostPressureKinds(dismissals, pressure, now)
    if (kinds.isEmpty()) return
    HostPressurePill(pressure, kinds, state.threads, onHide = { dismissals = hideHostPressure(dismissals, pressure, kinds, now) },
        onOpenThread = onOpenThread, modifier = modifier)
}

@Composable
internal fun HostPressurePill(pressure: HostPressure, kinds: List<HostPressureKind>, threads: List<ThreadSummary>, onHide: () -> Unit,
                              onOpenThread: (String) -> Unit, modifier: Modifier = Modifier, startExpanded: Boolean = false) {
    val c = Tf.colors
    val shape = RoundedCornerShape(16.dp)
    var expanded by rememberSaveable { mutableStateOf(startExpanded) }
    val title = hostPressureTitle(kinds.first())
    val toggleLabel = if (expanded) tr("Collapse warning", "收起警告") else tr("Show details", "查看详情")
    Surface(modifier, shape = shape, color = c.s1, border = BorderStroke(1.dp, c.amber.copy(alpha = .5f)), shadowElevation = 4.dp) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().focusRing(shape).handPointer()
                .clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
                .semantics { contentDescription = title },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(TfIcons.Alert, null, Modifier.size(18.dp), tint = c.amber)
                Text(title, Modifier.weight(1f), style = TrefoilType.meta, color = c.text, maxLines = if (expanded) 3 else 1, overflow = TextOverflow.Ellipsis)
            }
            if (expanded) Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                kinds.forEachIndexed { index, kind ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        // Overload covers both CPU and storage stalls, which share one title.
                        if (kinds.size > 1 && (index == 0 || hostPressureTitle(kinds[index - 1]) != hostPressureTitle(kind)))
                            Text(hostPressureTitle(kind), style = TrefoilType.meta, color = c.text)
                        Text(hostPressureExplanation(kind, pressure), style = TrefoilType.preview, color = c.muted)
                    }
                }
                pressure.heaviestAgents.forEachIndexed { index, agent ->
                    val thread = agent.threadId?.let { id -> threads.firstOrNull { it.id == id } }
                    HostPressureAgentRow(agent, thread, pressure.ranking, index) { thread?.let { onOpenThread(it.id) } }
                }
                Text(tr("Hide notice", "隐藏提示"), style = TrefoilType.section, color = c.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    HideOption(if (canHideHostPressureUntilClear(pressure)) tr("Until it clears", "直到恢复正常") else tr("For 1 hour", "隐藏 1 小时"), onHide)
                }
            }
        }
    }
}

@Composable
private fun HostPressureAgentRow(agent: HostPressureAgent, thread: ThreadSummary?, rankedBy: HostPressureKind, index: Int, onOpen: () -> Unit) {
    val c = Tf.colors
    val sharedName = tr("${agent.agent} (shared)", "${agent.agent}（共享）")
    val name = thread?.title?.ifBlank { null } ?: if (agent.threadId == null) sharedName else agent.agent
    val usage = hostPressureAgentUsage(agent, rankedBy)
    val openLabel = tr("Open thread", "打开对话")
    val rowDesc = tr("${index + 1}. $name, $usage", "${index + 1}. $name，$usage")
    Row(Modifier.fillMaxWidth().then(if (thread != null) Modifier.focusRing().handPointer().clickable(role = Role.Button, onClickLabel = openLabel, onClick = onOpen) else Modifier)
        .padding(vertical = 4.dp).semantics(mergeDescendants = true) { contentDescription = rowDesc },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${index + 1}", style = TrefoilType.meta, color = c.muted)
        Text(name, Modifier.weight(1f), style = TrefoilType.preview, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        RollingNumericText(text = usage, style = TrefoilType.mono, color = c.muted)
    }
}

@Composable
private fun HideOption(label: String, onClick: () -> Unit) {
    val c = Tf.colors
    Text(label, Modifier.focusRing().handPointer().clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp), style = TrefoilType.meta, color = c.accent)
}

/* ---------- Row icon ---------- */

/** Marks a thread whose agent is among the heaviest while memory or CPU is severe; null when it is not. */
internal fun hostPressureThreadNote(state: ClientState, thread: ThreadSummary): String? {
    if (state.connection != ConnectionStatus.Connected) return null
    val pressure = state.hostPressure ?: return null
    val agent = pressure.culprit(thread.id) ?: return null
    return hostPressureThreadNote(pressure, agent)
}

@Composable
internal fun HostPressureRowIcon(note: String, modifier: Modifier = Modifier) {
    Icon(TfIcons.Alert, note, modifier.size(16.dp), tint = Tf.colors.amber)
}
