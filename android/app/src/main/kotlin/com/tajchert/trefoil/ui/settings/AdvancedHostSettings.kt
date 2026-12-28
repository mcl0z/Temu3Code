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
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private fun HostField.label() = when (this) {
    HostField.Name -> l10n("Machine name", "机器名称")
    HostField.Icon -> l10n("Machine icon", "机器图标")
    HostField.Sharing -> l10n("Guest sharing", "访客共享")
    HostField.Star -> l10n("Dismiss GitHub star prompt", "隐藏 GitHub 星标提示")
    HostField.Onboarding -> l10n("Device onboarding completed", "设备引导已完成")
    HostField.GitInterval -> l10n("Git fetch interval", "Git 自动抓取间隔")
    HostField.HealthInterval -> l10n("Provider health interval", "供应商健康检查间隔")
    HostField.ToolHistory -> l10n("Delete old tool calls", "删除旧工具调用记录")
    HostField.Cleanup -> l10n("Worktree cleanup", "工作树清理规则")
    HostField.HiddenTags -> l10n("Hidden thread tags", "隐藏的对话标签")
    HostField.HideTagged -> l10n("Hide tagged threads", "隐藏带标签的对话")
    HostField.Snooze -> l10n("Snooze presets", "稍后提醒预设")
    HostField.Speech -> l10n("Speech model ID", "语音模型 ID")
    HostField.Acceleration -> l10n("Speech acceleration", "语音加速")
    HostField.Unload -> l10n("Unload speech model", "语音模型卸载时间")
    HostField.Dictionary -> l10n("Speech dictionary", "语音自定义词典")
    HostField.PostProcess -> l10n("Speech post-processing model", "语音后处理模型")
    HostField.Aliases -> l10n("Model billing aliases", "计费模型别名")
    HostField.Prices -> l10n("Model price overrides", "模型单价覆盖")
    HostField.Limits -> l10n("Usage limit sources", "额度数据源")
    HostField.Secrets -> l10n("Secret providers", "密钥服务")
    HostField.SourceControl -> l10n("Source control hosts", "代码托管服务")
    HostField.Ssh -> l10n("SSH device hosts", "SSH 设备主机")
    HostField.Eas -> l10n("EAS device hosts", "EAS 设备主机")
    HostField.Simlock -> l10n("Simlock device hosts", "Simlock 设备主机")
    HostField.Skills -> l10n("Disabled skills", "已禁用的技能")
    HostField.Dismissed -> l10n("Dismissed MCP sign-ins", "已忽略的 MCP 登录提示")
    HostField.Eager -> l10n("Start MCP with every session", "每次会话启动 MCP")
    HostField.ProjectServer -> l10n("Project MCP server", "项目 MCP 服务")
    HostField.RemoveServer -> l10n("Remove project MCP override", "移除项目 MCP 覆盖")
    HostField.Revoke -> l10n("Revoke saved tool approval", "撤销已保存的工具授权")
    HostField.Migrate -> l10n("Import unmigrated model preferences", "迁移尚未初始化的模型偏好")
    HostField.Remember -> l10n("Remembered tool approvals", "已记住的工具授权")
    HostField.TierDate -> l10n("Last telemetry choice", "遥测级别更新时间")
    HostField.Theme -> l10n("Default theme", "默认主题")
    HostField.ThemeDate -> l10n("Theme updated", "主题更新时间")
    HostField.Appearance -> l10n("Default appearance", "默认外观")
    HostField.AppearanceDate -> l10n("Appearance updated", "外观更新时间")
    HostField.Sidebar -> l10n("Sidebar row layout", "侧栏行布局")
    HostField.SidebarDate -> l10n("Sidebar layout updated", "侧栏布局更新时间")
}

internal fun advancedSearchTerms() = HostField.entries.flatMap { listOf(it.wire, it.label()) }

private fun HostField.example(): String? = when (this) {
    HostField.Cleanup -> """{"mode":"custom","rules":{"worktreeAfterDays":30,"worktreeOnMerge":false}}"""
    HostField.Snooze -> """[{"kind":"after","minutes":60},{"kind":"at","day":"tomorrow","time":"09:00"}]"""
    HostField.Dictionary -> """[{"term":"Kotlin","aliases":["kot lin"]}]"""
    HostField.PostProcess -> """{"instanceId":"codex","model":"model-id"}"""
    HostField.Migrate -> """{"favorites":[{"provider":"codex","model":"model-id"}]}"""
    HostField.Prices -> """{"inputCostPerMillionTokens":1,"outputCostPerMillionTokens":3}"""
    HostField.Limits -> """{"kind":"http","url":"https://example.org/usage","enabled":true,"managementKey":""}"""
    HostField.Secrets -> """{"kind":"provider-kind","label":"Store","config":{}}"""
    HostField.SourceControl -> """{"tokens":{"git.example.org":""}}"""
    HostField.Ssh -> """{"label":"Build","target":"user@host","port":22}"""
    HostField.Eas -> """{"label":"EAS","maxSessionMinutes":30,"idleMinutes":10}"""
    HostField.Simlock -> """{"label":"Simlock","gatewayUrl":"https://example.org","maxLeases":2}"""
    HostField.ProjectServer -> """{"enabled":true,"transport":{"type":"http","url":"https://example.org/mcp"}}"""
    else -> null
}

@Composable
private fun <T> PickValue(label: String, options: List<T>, caption: (T) -> String, select: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text(label) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 340.dp)) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(caption(option)) }, onClick = { open = false; select(option) })
            }
        }
    }
}

@Composable
internal fun AdvancedHostSettings(state: ClientState, actions: SettingsActions, search: String) {
    val env = state.environment
    val runner = actions.serverToolRunner() as? AdvancedSettingsRunner
    if (env == null || runner == null || state.connection != ConnectionStatus.Connected || !state.shellLive) {
        ToolNote(tr("Connect to a machine first.", "请先连接机器。"))
        return
    }
    key(env.id, runner, state.canWriteSettings, state.canManageProviders, search) {
        val options = HostField.entries.filter {
            it.label().contains(search.trim(), true) || it.wire.contains(search.trim(), true)
        }.ifEmpty { HostField.entries }
        var field by remember { mutableStateOf(options.first()) }
        SectionLabel(env.name)
        SettingsCard {
            PickValue(field.label(), options, { it.label() }) { field = it }
            ToolNote(field.wire)
            key(field) {
                var projectId by remember { mutableStateOf<String?>(null) }
                val project = state.projects.firstOrNull { it.id == projectId }
                if (field.input == SettingInput.Project || field == HostField.Cleanup) {
                    var choosing by remember { mutableStateOf(false) }
                    OutlinedButton(onClick = { choosing = true }) {
                        Text(project?.title ?: if (field == HostField.Cleanup) tr("Machine default","机器默认") else tr("Choose project","选择项目"))
                    }
                    if (project != null && field == HostField.Cleanup) TextButton(onClick = { projectId = null }) {
                        Text(tr("Edit machine default", "编辑机器默认值"))
                    }
                    if (choosing) ProjectPicker(state.projects, projectId, { choosing = false }) { projectId = it; choosing = false }
                }
                if ((field.input != SettingInput.Project && projectId == null) || project != null) {
                    key(project?.id) { HostEditor(runner, env, state, field, project) }
                }
            }
        }
    }
}

@Composable
private fun HostEditor(runner: AdvancedSettingsRunner, env: SavedEnvironment, state: ClientState, field: HostField, project: Project?) {
    var data by remember { mutableStateOf<HostSetting?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<HostEdit?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(revision) {
        busy = true
        status = ""
        data = null
        try {
            data = runner.readAdvanced(env.id, field, project?.id)
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            status = l10n("Could not read host settings.", "无法读取主机设置。")
        } finally { busy = false }
    }
    if (field.input == SettingInput.ReadOnly) ToolNote(when (field) {
        HostField.Remember -> tr("Always allow is available only on requests that offer it.", "仅在工具授权请求提供“始终允许”时可以记住授权。")
        HostField.TierDate -> tr("Updated through Host tools → Telemetry.", "通过主机工具中的遥测级别更新。")
        else -> tr("Managed by the original T3 theme tools. Local appearance is independent.", "由原版 T3 主题工具管理。本机外观独立设置。")
    })
    val current = data
    if (current != null && !busy) key(current) {
        if (!current.available) {
            ToolNote(if (field == HostField.Migrate) tr("No pending migration.", "没有待迁移的偏好。")
                else tr("Not reported by this host.", "当前主机未返回此项。"))
        } else if (field.input == SettingInput.ReadOnly) {
            SelectionContainer { ToolNote(current.initial().ifBlank { "—" }) }
        } else {
            HostValueInput(current, state) { text, name, remove ->
                pending = try {
                    current.prepare(text, name, remove).also { require(it.allowed(state)); status = "" }
                } catch (_: Exception) {
                    status = l10n("Check the value, format and permissions.", "请检查内容、格式和权限。")
                    null
                }
            }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (status.isNotBlank()) ToolNote(status)
    TextButton(enabled = !busy, onClick = { revision++ }) { Text(tr("Reload from host", "从主机重新读取")) }
    pending?.let { edit ->
        val target = listOfNotNull(env.name, project?.title, field.label(), edit.entryName.takeIf { it.isNotBlank() }).joinToString(" · ")
        val warning = when (field) {
            HostField.ProjectServer -> tr("A project server can run commands on this host. Only save trusted configurations.", "项目服务可在主机执行命令。请仅保存可信的配置。")
            HostField.Secrets -> tr("Removing a provider also clears references to it.", "移除密钥服务会同时清除引用它的设置。")
            HostField.Sharing -> tr("This affects guest access on the connected machine.", "此项会改变当前机器的访客共享权限。")
            HostField.Cleanup, HostField.ToolHistory -> tr("Cleanup may permanently delete data.", "清理可能永久删除数据。")
            else -> tr("Apply to the connected host?", "应用到当前连接的主机？")
        }
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text(target) }, text = { Text(warning) },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(tr("Cancel", "取消")) } },
            confirmButton = { TextButton(enabled = !busy && edit.allowed(state), onClick = {
                pending = null
                busy = true
                scope.launch {
                    try {
                        data = runner.saveAdvanced(edit)
                        status = l10n("Confirmed by host", "主机已确认")
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        data = null
                        status = l10n("Not confirmed. Reload to check for changes or a policy lock.", "未收到确认，请重新读取并检查并发修改或策略限制。")
                    } finally { busy = false }
                }
            }) { Text(if (edit.removal || field == HostField.Revoke) tr("Remove", "移除") else tr("Confirm", "确认")) } },
        )
    }
}

@Composable
private fun HostValueInput(setting: HostSetting, state: ClientState, submit: (String, String, Boolean) -> Unit) {
    val field = setting.field
    val existingOnly = field == HostField.RemoveServer || field == HostField.Revoke
    val keyed = field.input in setOf(SettingInput.Entry, SettingInput.Project, SettingInput.Device)
    val ids = remember(setting) { setting.ids }
    var name by remember { mutableStateOf("") }
    if (keyed) {
        if (ids.isNotEmpty()) PickValue(name.ifEmpty { tr("Existing entries","已配置条目") }, ids, { it }) { name = it }
        else ToolNote(tr("No existing entries", "暂无已配置条目"))
        if (!existingOnly) ToolField(when (field) {
            HostField.Aliases, HostField.Prices -> tr("Model ID","模型 ID")
            HostField.SourceControl -> tr("Provider kind","服务类型")
            HostField.ProjectServer, HostField.Eager -> tr("MCP server name","MCP 服务名称")
            else -> tr("Entry ID","条目 ID")
        }, name) { name = it.trim() }
    }
    if (!field.writable(state)) {
        ToolNote(tr("Read only", "只读"))
        if (!field.sensitive && !existingOnly) ToolNote(setting.initial(name))
        return
    }
    if (existingOnly) {
        OutlinedButton(enabled = name in ids, onClick = { submit("", name, field == HostField.RemoveServer) }) {
            Text(tr("Remove selected entry", "移除选中条目"))
        }
        return
    }
    if (keyed && name.isBlank()) return
    key(name) {
        val initial = remember { setting.initial(name).ifEmpty { if (field == HostField.Eager) "false" else "" } }
        var value by remember { mutableStateOf(initial) }
        val example = field.example()
        when {
            field.input == SettingInput.Toggle || field == HostField.Eager ->
                SettingsSegmentedSelector(listOf("true" to tr("On","开"), "false" to tr("Off","关")), value, { value = it })
            field.input == SettingInput.Choice -> {
                val defaultLabel = tr("Automatic","自动")
                PickValue(value.ifEmpty { defaultLabel }, field.choices, { it.ifEmpty { defaultLabel } }) { value = it }
            }
            else -> {
                if (field.input == SettingInput.Seconds) ToolNote(tr("Seconds. Saving switches background activity to Custom.", "单位为秒。保存后后台活动切换为自定义。"))
                if (field == HostField.Acceleration) ToolNote("auto · cpu · gpu:<id>")
                if (field == HostField.Name) ToolNote(tr("Clear to use the machine name.", "留空恢复机器名称。"))
                if (field == HostField.Migrate) ToolNote(tr("Only uninitialized favorites or model preferences can be imported.", "仅允许导入尚未初始化的收藏或模型偏好。"))
                val form = example != null && field !in setOf(HostField.ProjectServer, HostField.SourceControl, HostField.Migrate)
                var raw by remember { mutableStateOf(!form) }
                if (form) {
                    TextButton(onClick = { raw = !raw }) { Text(if (raw) tr("Show form", "使用表单") else tr("Edit JSON", "编辑 JSON")) }
                    if (!raw) HostSettingForm(field, value) { value = it }
                }
                if (example != null && raw) {
                    ToolNote(tr("JSON example","JSON 示例"))
                    SelectionContainer { ToolNote(example) }
                    if (field == HostField.Cleanup) ToolNote(tr("Use null to inherit or {\"mode\":\"off\"} to disable.", "填 null 恢复继承，填 {\"mode\":\"off\"} 禁用。"))
                    if (field == HostField.PostProcess) ToolNote(tr("Use null to reset.", "填 null 重置。"))
                }
                if (field.sensitive) ToolNote(tr("Saved credentials are hidden. Check the replacement before applying. Use secret references where supported.", "不显示已保存的凭据。替换前请核对，优先使用密钥引用。"))
                val lines = field.input == SettingInput.Lines
                val label = when {
                    lines -> tr("One per line","每行一项")
                    field == HostField.Aliases -> tr("Bill as model","按此模型计费")
                    example != null -> "JSON"
                    else -> field.label()
                }
                if (!lines && example == null) ToolField(label, value) { value = it }
                else if (raw) {
                    var reveal by remember { mutableStateOf(false) }
                    val masked = field.sensitive && !reveal
                    OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 8,
                        label = { Text(label) }, visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None)
                    if (field.sensitive) TextButton(onClick = { reveal = !reveal }) { Text(if (reveal) tr("Hide input","隐藏输入") else tr("Show input","显示输入")) }
                }
            }
        }
        OutlinedButton(enabled = value != initial && (value.isNotBlank() || field.input in setOf(SettingInput.Text, SettingInput.Lines, SettingInput.Choice)),
            onClick = { submit(value, name, false) }) { Text(tr("Apply change","应用更改")) }
        if (field.writable(state, true) && name in ids && (field.input == SettingInput.Device ||
                field in setOf(HostField.Limits, HostField.Secrets, HostField.Prices, HostField.Aliases))) {
            TextButton(onClick = { submit("", name, true) }) { Text(tr("Remove entry", "移除条目")) }
        }
    }
}
