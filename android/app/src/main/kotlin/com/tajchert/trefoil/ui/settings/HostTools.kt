package com.tajchert.trefoil.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.*
import com.tajchert.trefoil.ui.LocalServerUpdate
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.formatHostBytes
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal class HostPanel(val env: SavedEnvironment, val runner: ServerToolRunner, val desktop: Boolean) {
    var errorTag by mutableStateOf<String?>(null)
}

@Composable
internal fun HostTools(state: ClientState, actions: SettingsActions, section: SettingsSection) {
    val env = state.environment
    val runner = actions.serverToolRunner()
    if (env == null || runner == null || state.connection != ConnectionStatus.Connected || !state.shellLive) {
        ToolNote(tr("Connect to a machine first.", "请先连接机器。"))
        return
    }
    val host = LocalServerUpdate.current?.maintenance?.takeIf { it.environmentId == env.id }
    key(env.id, runner, state.canReadUsage, state.canWriteSettings, state.canManageProviders,
        state.canWriteThreads, host?.canMaintain, section) {
        val panel = remember { HostPanel(env, runner, actions.isDesktop) }
        ToolNote(tr("Connected machine", "当前机器") + " · " + env.name)
        when (section) {
            SettingsSection.Registry -> panel.Registry(state)
            SettingsSection.History -> panel.History(state, host?.canMaintain == true)
            SettingsSection.Host -> panel.Management(state, host)
            else -> Unit
        }
        val tag = panel.errorTag
        if (actions.isDesktop && tag != null) {
            SettingsCard {
                ToolNote(tr("Last desktop error type", "最近一次桌面端错误类型") + " · " + tag)
                panel.Run(tr("Report error type", "报告错误类型"), warning = tr(
                    "Send only the desktop runtime, window.error category and $tag to this server. No message or stack trace.",
                    "仅向当前服务端发送桌面端标识、window.error 分类和 $tag，不发送消息或堆栈。",
                ), task = { ServerTools.desktopError(tag) }) { if (it) panel.errorTag = null; resultLabel(it) }
            }
        }
    }
}

@Composable
internal fun ToolNote(text: String) = Text(text, style = TrefoilType.meta, color = Tf.colors.muted)

internal fun resultLabel(ok: Boolean) = if (ok) l10n("Confirmed", "已确认") else l10n("Not applied", "未生效")

@Composable
internal fun ToolField(label: String, value: String, secret: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Tf.colors.text, unfocusedTextColor = Tf.colors.text,
            focusedLabelColor = Tf.colors.accent, unfocusedLabelColor = Tf.colors.muted,
            unfocusedBorderColor = Tf.colors.line, focusedBorderColor = Tf.colors.accent))
}

@Composable
internal fun <T> HostPanel.Run(
    label: String, enabled: Boolean = true, warning: String? = null,
    task: () -> ServerTool<T>, consume: (T) -> String = { l10n("Done", "已完成") },
) {
    val scope = rememberCoroutineScope()
    var confirming by remember(warning, enabled) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    fun execute() {
        if (busy || !enabled) return
        confirming = false
        busy = true
        notice = ""
        scope.launch {
            try {
                val request = try { task() } catch (_: IllegalArgumentException) {
                    notice = l10n("Check the input format.", "请检查输入格式。")
                    return@launch
                }
                val result = runner.runTool(env.id,request)
                currentCoroutineContext().ensureActive()
                notice = consume(result)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                notice = l10n("No confirmation. Check server support, permissions and current status before retrying.",
                    "未收到确认。请检查服务端版本、权限和当前状态后再试。")
            } finally { busy = false }
        }
    }
    OutlinedButton(onClick = { if (warning == null) execute() else confirming = true }, enabled = enabled && !busy) {
        Text(if (busy) tr("Working…", "处理中…") else label)
    }
    if (notice.isNotBlank()) ToolNote(notice)
    if (confirming && warning != null) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(label + " · " + env.name) }, text = { Text(warning) },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text(tr("Cancel", "取消")) } },
        confirmButton = { TextButton(onClick = { if (confirming) execute() }) { Text(tr("Confirm", "确认")) } },
    )
}

@Composable
private fun HostPanel.History(state: ClientState, maintain: Boolean) {
    SectionLabel(tr("Connection", "连接"))
    SettingsCard {
        var start by remember { mutableLongStateOf(0L) }
        Run(tr("Test connection", "检测连接"), task = { start = System.nanoTime(); ServerTools.probe() }) {
            val ms = (System.nanoTime()-start)/1_000_000
            "$ms ms" + (it?.let { time -> " · $time" } ?: "")
        }
    }
    if (!state.canReadUsage) {
        ToolNote(tr("History requires diagnostics:read.", "查看历史需要 diagnostics:read 权限。"))
        return
    }
    SectionLabel(tr("Resource history", "资源历史"))
    SettingsCard {
        var minutes by remember { mutableIntStateOf(60) }
        SettingsSegmentedSelector(listOf(15 to "15 min",60 to "1 h",360 to "6 h"),minutes,{ minutes = it })
        key(minutes) {
            for (process in listOf(false,true)) key(process) {
                var summary by remember { mutableStateOf<ResourceSummary?>(null) }
                Run(if (process) tr("Process history","进程历史") else tr("Host telemetry","主机资源历史"),
                    task = { ServerTools.history(process,minutes) }) { summary = it; "" }
                summary?.let {
                    SettingsInfoRow(tr("Samples","采样数"),it.samples.toString())
                    SettingsInfoRow(tr("Peak CPU","CPU 峰值"),it.cpuPeak?.let { n -> "%.1f%%".format(n) } ?: "—")
                    SettingsInfoRow(tr("Peak memory","内存峰值"),it.memoryPeak?.let(::formatHostBytes) ?: "—")
                }
            }
        }
        if (maintain) Run(tr("Retry resource collection","重试资源采集"),task = { ServerTools.retry() }) { resultLabel(it) }
    }
    SectionLabel(tr("Year in review","年度回顾"))
    SettingsCard {
        var year by remember { mutableStateOf<YearSummary?>(null) }
        Run(tr("Load activity totals","查看年度统计"),task = { ServerTools.wrapped() }) { year = it; "" }
        year?.let {
            SettingsInfoRow(tr("Threads","对话"),it.threads.toString())
            SettingsInfoRow(tr("Prompts","提示词"),it.prompts.toString())
            SettingsInfoRow(tr("Turns","轮次"),it.turns.toString())
            SettingsInfoRow(tr("Delegated tasks","委派任务"),it.tasks.toString())
            SettingsInfoRow(tr("Models","模型"),it.models.toString())
        }
    }
    if (maintain) ProcessControls()
}

@Composable
private fun HostPanel.ProcessControls() {
    SectionLabel(tr("Child processes","子进程管理"))
    SettingsCard {
        var processes by remember { mutableStateOf<List<ProcessTarget>?>(null) }
        var count by remember { mutableIntStateOf(10) }
        Run(tr("List child processes","查询子进程"),task = { ServerTools.processes() }) {
            processes = it; count = 10; l10n("Processes","进程数") + " · " + it.size
        }
        processes?.take(count)?.forEach { p -> key(p.pid,p.started) {
            HorizontalDivider(color = Tf.colors.line)
            SettingsInfoRow(p.name + " · PID " + p.pid,formatHostBytes(p.bytes))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (force in listOf(false,true)) {
                    val signal = if (force) "SIGKILL" else "SIGINT"
                    Column(Modifier.weight(1f)) {
                        Run(signal, p.started > 0, tr("Send $signal to PID ${p.pid}? Unsaved work may be lost.",
                            "向进程 ${p.pid} 发送 $signal？未保存的工作可能丢失。"),
                            { ServerTools.signal(p,force) }) { if (it) processes = null; resultLabel(it) }
                    }
                }
            }
        } }
        if ((processes?.size ?: 0) > count) TextButton(onClick = { count += 10 }) { Text(tr("More","更多")) }
    }
}

@Composable
private fun HostPanel.Management(state: ClientState, host: ServerMaintenance?) {
    if (state.canWriteSettings) {
        SectionLabel(tr("Server keybindings","服务端快捷键"))
        SettingsCard {
            ToolNote(tr("Edits T3 keybindings on the host. Native Temu3Code shortcuts stay local.",
                "修改原版 T3 的快捷键配置。Temu3Code 原生快捷键仍由本机管理。"))
            var command by remember { mutableStateOf("chat.new") }
            var shortcut by remember { mutableStateOf("") }
            var condition by remember { mutableStateOf("") }
            ToolField(tr("Command ID","命令 ID"),command) { command = it }
            ToolField(tr("Shortcut, e.g. mod+n","组合键，如 mod+n"),shortcut) { shortcut = it.take(64) }
            ToolField(tr("When (optional)","生效条件（可选）"),condition) { condition = it.take(256) }
            key(command,shortcut,condition) {
                for (remove in listOf(false,true)) Run(
                    if (remove) tr("Remove binding","移除快捷键") else tr("Save binding","保存快捷键"),
                    shortcut.isNotBlank() && command.isNotBlank(), "$command · $shortcut $condition",
                    { ServerTools.binding(command.trim(),shortcut.trim(),condition.trim(),remove) }
                ) { if (it == 0) resultLabel(true) else l10n("Configuration issues: $it","配置存在 $it 个问题") }
            }
        }
        Telemetry(state)
    }
    if (state.canWriteThreads) {
        SectionLabel(tr("Troubleshooting","故障排查"))
        SettingsCard {
            var prompt by remember { mutableStateOf("") }
            Run(tr("Prepare troubleshooting prompt","生成排查提示词"),warning = tr(
                "Create the diagnostic prompt file on the host. Review it before sharing.",
                "在主机生成诊断提示文件。请检查内容后再分享。"),task = { ServerTools.triage(desktop) }) { prompt = it; "" }
            if (prompt.isNotBlank()) SelectionContainer { ToolNote(prompt) }
        }
    }
    if (host?.desktopAppUpdate == true && host.selfUpdate == ServerSelfUpdateKind.DesktopManaged &&
        host.canMaintain && host.updatesManagedBy == null) DesktopUpdate(host)
    if (!state.canWriteSettings && !state.canWriteThreads) ToolNote(tr("This session has limited access.","当前会话权限受限。"))
}

@Composable
private fun HostPanel.Telemetry(state: ClientState) {
    SectionLabel(tr("Telemetry","遥测"))
    SettingsCard {
        val configured = state.serverSettings.telemetryTier
        if (configured == null) ToolNote(tr("Current level unavailable","未获取到当前级别"))
        var tier by remember(configured) { mutableStateOf(configured ?: "off") }
        SettingsSegmentedSelector(listOf("off" to tr("Off","关闭"),"minimal" to tr("Minimal","最少"),"full" to tr("Full","完整")),tier,{ tier = it })
        ToolNote(tr("Choose a new level. Saving can increase the data sent by this host.",
            "选择要应用的级别。保存可能增加此主机对外发送的数据。"))
        Run(tr("Apply telemetry level","应用遥测级别"),warning = tr("Change this host’s reporting level to $tier?",
            "将此主机的遥测上报级别改为 $tier？"),task = { ServerTools.telemetry(tier) }) {
            l10n("Configured","配置") + " " + it.configured + " · " + l10n("Effective","实际") + " " + it.effective
        }
        var signal by remember { mutableStateOf("traces") }
        var url by remember { mutableStateOf("") }
        SettingsSegmentedSelector(listOf("traces" to tr("Traces","追踪"),"metrics" to tr("Metrics","指标"),"logs" to tr("Logs","日志")),signal,{ signal = it })
        ToolField(tr("OTLP URL without credentials","OTLP 地址（请勿填写凭据）"),url) { url = it }
        val destination = ServerTools.validEndpoint(url.trim())
        if (url.isNotBlank() && destination == null) ToolNote(tr("Use HTTP(S) without credentials, query or fragment.","请填写不含凭据、查询参数或片段的 HTTP(S) 地址。"))
        key(url,signal) {
            Run(tr("Check OTLP endpoint","测试 OTLP 端点"),destination != null,
                tr("Send a $signal check from this host to $destination?","从此主机向 $destination 发送 $signal 检测请求？"),
                { ServerTools.checkEndpoint(signal,url.trim()) }) {
                when (it) { "Accepted" -> l10n("Accepted","已接受"); "Rejected" -> l10n("Rejected","被拒绝"); else -> l10n("Unreachable","无法连接") }
            }
        }
    }
    if (state.canManageProviders) {
        SectionLabel(tr("Secret reference","密钥引用"))
        SettingsCard {
            ToolNote(tr("Use an existing reference, never paste the secret.","仅填写已配置的引用，请勿粘贴密钥值。"))
            var provider by remember { mutableStateOf("") }
            var ref by remember { mutableStateOf("") }
            ToolField(tr("Secret provider ID","密钥服务 ID"),provider) { provider = it }
            ToolField(tr("Reference path","引用路径"),ref, true) { ref = it }
            key(provider,ref) {
                Run(tr("Check reference","检查引用"),provider.isNotBlank() && ref.isNotBlank(),
                    task = { ServerTools.checkSecret(provider.trim(),ref.trim()) }) {
                    if (it) l10n("Resolved","解析成功") else l10n("Cannot resolve","无法解析")
                }
            }
        }
    }
}

@Composable
private fun HostPanel.DesktopUpdate(host: ServerMaintenance) {
    SectionLabel(tr("Original T3 desktop host","原版 T3 桌面宿主"))
    SettingsCard {
        SettingsInfoRow(tr("Current version","当前版本"),host.serverVersion)
        var version by remember { mutableStateOf("") }
        var staged by remember { mutableStateOf<StagedDesktop?>(null) }
        ToolField(tr("Exact target version","目标版本号"),version) { version = it; staged = null }
        key(version) {
            Run(tr("Stage update","准备更新"),version.isNotBlank() && staged == null,
                tr("Download T3 $version on this machine. Older hosts may restart immediately.",
                    "在这台机器下载 T3 $version。旧版宿主可能立即重启。"),
                { ServerTools.stage(version.trim()) }) { staged = it; l10n("Ready","已准备好") }
            staged?.let { pending ->
                Run(tr("Install and restart","安装并重启"),warning = tr("Restart the original desktop host now? All clients will disconnect.",
                    "现在重启原版桌面宿主？所有客户端将断开连接。"),task = { ServerTools.commit(pending) }) {
                    staged = null; resultLabel(it)
                }
            }
        }
    }
}
