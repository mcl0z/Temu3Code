package com.tajchert.trefoil.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ServerSettingsState
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.tr

private val ClientState.liveSettings get() = shellLive && connection == ConnectionStatus.Connected

private fun SettingsActions.set(name: String, value: Any?) = onUpdateServerSettings(mapOf(name to value))

@Composable
private fun Caption(label: String) {
    Text(label, style = TrefoilType.rowTitle, color = Tf.colors.text)
}

@Composable
private fun Note(text: String) {
    Text(text, style = TrefoilType.meta, color = Tf.colors.muted)
}

@Composable
internal fun ServerTextSetting(
    label: String, value: String, enabled: Boolean, singleLine: Boolean = false,
    range: IntRange? = null, save: (String) -> Unit,
) {
    var draft by remember(value) { mutableStateOf(value) }
    val valid = range == null || draft.trim().toIntOrNull()?.let { it in range } == true
    OutlinedTextField(
        value = draft, onValueChange = { draft = it }, label = { Text(label) },
        modifier = Modifier.fillMaxWidth(), enabled = enabled, singleLine = singleLine,
        minLines = if (singleLine) 1 else 2, maxLines = if (singleLine) 1 else 6,
        isError = !valid,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Tf.colors.text, unfocusedTextColor = Tf.colors.text,
            focusedBorderColor = Tf.colors.accent, unfocusedBorderColor = Tf.colors.line,
            focusedLabelColor = Tf.colors.accent, unfocusedLabelColor = Tf.colors.muted,
        ),
    )
    if (draft.trim() != value) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
            if (!valid && range != null) Note("${range.first} – ${range.last}")
            TextButton(onClick = { draft = value }) { Text(tr("Cancel", "取消")) }
            Button(onClick = { save(draft.trim()) }, enabled = enabled && valid) { Text(tr("Save", "保存")) }
        }
    }
}

internal fun ServerSettingsState.idlePatch(mode: String): Map<String, Any?> = when {
    "idleCompaction" in reportedKeys -> mapOf("idleCompaction" to mode)
    legacyIdleModeString -> mapOf("compactIdleThreads" to mode)
    else -> mapOf("compactIdleThreads" to (mode == "beforeCacheExpires"))
}

@Composable
internal fun ConversationPolicySettings(state: ClientState, actions: SettingsActions) {
    val s = state.serverSettings
    val keys = s.reportedKeys
    val enabled = state.liveSettings && state.canWriteSettings
    if (keys.none { it in setOf("responseStreamingMode", "idleCompaction", "compactIdleThreads", "threadGroupsEnabled", "sidebarAutoSettleAfterDays") }) return
    SectionLabel(tr("Responses & organization", "回复与对话整理"))
    SettingsCard {
        if ("responseStreamingMode" in keys) {
            Caption(tr("Show responses", "回复显示时机"))
            SettingsSegmentedSelector(
                listOf("paragraph" to tr("After each paragraph", "逐段显示"), "turn" to tr("At end of turn", "整轮结束后")),
                s.responseStreamingMode, { actions.set("responseStreamingMode", it) }, enabled = enabled,
            )
        }
        if ("idleCompaction" in keys || "compactIdleThreads" in keys) {
            Caption(tr("Compact idle threads", "空闲对话压缩时机"))
            val choices = buildList {
                add("onReturn" to tr("On return", "返回时"))
                add("beforeCacheExpires" to tr("Before expiry", "缓存过期前"))
                if ("idleCompaction" in keys || s.legacyIdleModeString) add("off" to tr("Never", "关闭"))
            }
            SettingsSegmentedSelector(choices, s.idleCompaction, { actions.onUpdateServerSettings(s.idlePatch(it)) }, enabled = enabled)
        }
        if (state.threadGroupsSupported && "threadGroupsEnabled" in keys) {
            SettingsSwitchRow(tr("Thread groups", "对话分组"), tr("Turning this off hides groups and keeps their membership.", "关闭后隐藏分组，保留原有分组关系。"),
                state.threadGroupsEnabled, enabled) { actions.set("threadGroupsEnabled", it) }
        }
        if ("sidebarAutoSettleAfterDays" in keys) {
            val days = s.sidebarAutoSettleAfterDays
            SettingsSwitchRow(tr("Auto-settle inactive threads", "自动收拢不活跃对话"),
                tr("Move inactive threads out of the active list.", "将长时间不活跃的对话移出活跃列表。"), days != null, enabled) {
                actions.set("sidebarAutoSettleAfterDays", if (it) 7 else null)
            }
            if (days != null) {
                ServerTextSetting(tr("Days of inactivity", "不活跃天数"), days.toString(), enabled, true, 1..90) {
                    actions.set("sidebarAutoSettleAfterDays", it.toInt())
                }
                if ("sidebarAutoSettleKeepPullRequests" in keys) {
                    SettingsSwitchRow(tr("Keep threads with open PRs", "保留有未关闭 PR 的对话"), checked = s.sidebarAutoSettleKeepPullRequests, enabled = enabled) {
                        actions.set("sidebarAutoSettleKeepPullRequests", it)
                    }
                }
            }
        }
    }
}

@Composable
internal fun GitPreferences(state: ClientState, actions: SettingsActions, enabled: Boolean) {
    val s = state.serverSettings
    val keys = s.reportedKeys
    if (keys.any { it in setOf("addProjectBaseDirectory", "ghqCloneLayout", "defaultAutoPull", "worktreesDirectory", "worktreeSubmodules") }) {
        SectionLabel(tr("Project paths on the server", "服务端项目路径"))
        SettingsCard {
            if ("addProjectBaseDirectory" in keys) {
                ServerTextSetting(tr("New project base directory", "新项目根目录"), s.addProjectBaseDirectory, enabled, true) {
                    actions.set("addProjectBaseDirectory", it)
                }
            }
            if ("ghqCloneLayout" in keys) {
                SettingsSwitchRow(tr("Group clones by host and owner", "按主机和所有者组织仓库"), "host / owner / repository", s.ghqCloneLayout, enabled) {
                    actions.set("ghqCloneLayout", it)
                }
            }
            if ("defaultAutoPull" in keys) {
                SettingsSwitchRow(tr("Auto-pull by default", "默认自动拉取代码"), checked = s.defaultAutoPull, enabled = enabled) {
                    actions.set("defaultAutoPull", it)
                }
            }
            if ("worktreesDirectory" in keys) {
                ServerTextSetting(tr("Worktree directory", "工作树目录"), s.worktreesDirectory, enabled, true) {
                    actions.set("worktreesDirectory", it)
                }
            }
            if ("worktreeSubmodules" in keys) {
                Caption(tr("Worktree submodules", "工作树子模块"))
                SettingsSegmentedSelector(
                    listOf(null to tr("Inherit", "继承"), "recursive" to tr("Recursive", "递归"),
                        "top-level" to tr("Top level", "仅顶层"), "none" to tr("None", "不拉取")),
                    s.worktreeSubmodules, { actions.set("worktreeSubmodules", it) }, enabled = enabled,
                )
            }
        }
    }
    SectionLabel(tr("Branch naming", "分支命名"))
    SettingsCard {
        if ("branchNamingMode" in keys) {
            SettingsSegmentedSelector(
                listOf("static" to tr("Fixed prefix", "固定前缀"), "semantic" to tr("Semantic", "语义化"), "custom" to tr("Custom", "自定义")),
                s.branchNamingMode, { actions.set("branchNamingMode", it) }, enabled = enabled,
            )
        }
        if (s.branchNamingMode == "static" || "branchNamingMode" !in keys) {
            ServerTextSetting(tr("Branch name prefix", "分支名前缀"), s.branchNamePrefix, enabled && "branchNamePrefix" in keys, true) { actions.set("branchNamePrefix", it) }
        } else if (s.branchNamingMode == "custom" && "branchNameInstructions" in keys) {
            ServerTextSetting(tr("Branch naming instructions", "分支命名指令"), s.branchNameInstructions, enabled) { actions.set("branchNameInstructions", it) }
        }
    }
    if ("sourceControlWritingStyle" in keys || "reviewGuidesEnabled" in keys) {
        SectionLabel(tr("Commits and pull requests", "提交与拉取请求"))
        SettingsCard {
            if ("sourceControlWritingStyle" in keys) {
                fun style(field: String, value: Any) = actions.set("sourceControlWritingStyle", mapOf(field to value))
                Caption(tr("Writing style", "文案风格"))
                SettingsSegmentedSelector(
                    listOf("repo_conventions" to tr("Repository", "跟随仓库"),
                        "conventional_commits" to tr("Conventional", "约定式提交"), "custom" to tr("Custom", "自定义")),
                    s.sourceControlWritingMode, { style("mode", it) }, enabled = enabled,
                )
                if (s.sourceControlWritingMode == "custom") {
                    ServerTextSetting(tr("Writing instructions", "文案生成指令"), s.sourceControlCustomInstructions, enabled) { style("customInstructions", it) }
                }
                SettingsSwitchRow(tr("Follow PR templates", "遵循 PR 模板"), checked = s.followChangeRequestTemplates, enabled = enabled) {
                    style("followChangeRequestTemplates", it)
                }
            }
            if ("reviewGuidesEnabled" in keys) {
                SettingsSwitchRow(tr("Generate review guides", "生成代码审查指南"), checked = s.reviewGuidesEnabled, enabled = enabled) { actions.set("reviewGuidesEnabled", it) }
                if (s.reviewGuidesEnabled && "reviewGuideInstructions" in keys) {
                    ServerTextSetting(tr("Review guide instructions", "审查指南指令"), s.reviewGuideInstructions, enabled) { actions.set("reviewGuideInstructions", it) }
                }
            }
        }
    }
}

@Composable
internal fun BackgroundSettings(state: ClientState, actions: SettingsActions) {
    val s = state.serverSettings
    val keys = s.reportedKeys
    val enabled = state.liveSettings && state.canWriteSettings
    if (!state.liveSettings || keys.isEmpty()) {
        Note(tr("Connect to a machine to inspect its settings.", "连接设备后可查看该服务端的设置。"))
        return
    }
    val background = keys.any { it in setOf("backgroundActivity", "backgroundActivityProfile", "autoUpdateProviders", "workflowsEnabled") }
    val access = keys.any { it in setOf("agentFeedback", "enableAgentBrowserAccess", "enableDeviceSupport", "enableAgentDeviceAccess", "requireConnectDeviceApproval") }
    if (!background && !access) {
        Note(tr("This server does not report background or agent settings.", "此服务端未提供后台活动或代理工具设置。"))
    }
    if (background) {
        SectionLabel(tr("Background activity", "后台活动"))
        SettingsCard {
            if ("backgroundActivity" in keys || "backgroundActivityProfile" in keys) {
                Caption(tr("Activity profile", "后台活动模式"))
                if (s.backgroundActivityProfile == "custom") {
                    Note(tr("A custom schedule is active. Choosing a preset replaces custom intervals.", "正在使用自定义间隔，选择预设将替换自定义间隔。"))
                }
                SettingsSegmentedSelector(
                    listOf("balanced" to tr("Balanced", "均衡"), "performance" to tr("Performance", "性能"), "battery-saver" to tr("Battery saver", "节能")),
                    s.backgroundActivityProfile, { profile ->
                        if ("backgroundActivity" in keys) actions.set("backgroundActivity", mapOf("schemaVersion" to 1, "profile" to profile, "overrides" to emptyMap<String, Any>()))
                        else actions.set("backgroundActivityProfile", profile)
                    }, enabled = enabled,
                )
            }
            if ("autoUpdateProviders" in keys) {
                SettingsSwitchRow(tr("Auto-update providers", "自动更新供应商"), tr("Install agent updates on this machine automatically.", "允许服务端自动安装代理更新。"),
                    s.autoUpdateProviders, state.canManageProviders) { actions.set("autoUpdateProviders", it) }
            }
            if ("workflowsEnabled" in keys) {
                SettingsSwitchRow(tr("Workflows", "工作流"), tr("Run workflows from this machine’s T3 workflows folder.", "允许运行此设备 T3 工作流目录中的任务。"),
                    s.workflowsEnabled, enabled) { actions.set("workflowsEnabled", it) }
                if (s.workflowsEnabled && "workflowSkippedRunsKept" in keys) {
                    ServerTextSetting(tr("Skipped runs to retain per workflow", "每个工作流保留的跳过记录数"), s.workflowSkippedRunsKept.toString(), enabled, true, 0..10000) {
                        actions.set("workflowSkippedRunsKept", it.toInt())
                    }
                    Note(tr("Older skipped runs are deleted.", "超出数量的旧跳过记录会被删除。"))
                }
            }
        }
    }
    if (access) {
        SectionLabel(tr("Agent tools & access", "代理工具与访问"))
        SettingsCard {
            if ("agentFeedback" in keys) {
                Caption(tr("Agent feedback reports", "代理反馈报告"))
                SettingsSegmentedSelector(
                    listOf("off" to tr("Off", "关闭"), "on-request" to tr("On request", "按需"), "auto" to tr("Automatic", "自动")),
                    s.agentFeedbackMode, { actions.set("agentFeedback", mapOf("mode" to it)) }, enabled = enabled,
                )
            }
            if ("enableAgentBrowserAccess" in keys) {
                SettingsSwitchRow(tr("Agent browser access", "允许代理访问浏览器"), checked = s.enableAgentBrowserAccess, enabled = enabled) {
                    actions.set("enableAgentBrowserAccess", it)
                }
            }
            if ("enableDeviceSupport" in keys) {
                SettingsSwitchRow(tr("Device support", "设备支持"), tr("Enables the device panel on supported T3 clients.", "在支持此功能的 T3 客户端启用设备面板。"),
                    s.enableDeviceSupport, enabled) { actions.set("enableDeviceSupport", it) }
            }
            if ("enableAgentDeviceAccess" in keys) {
                SettingsSwitchRow(tr("Agent device access", "允许代理访问设备"), tr("Allow agents to control connected devices.", "允许代理控制已连接的设备。"),
                    s.enableAgentDeviceAccess, enabled) { actions.set("enableAgentDeviceAccess", it) }
            }
            if ("requireConnectDeviceApproval" in keys) {
                SettingsSwitchRow(tr("Approve new T3 Connect devices", "新设备连接需审批"), tr("An existing trusted device must approve each new device.", "新设备需要已受信任的设备批准。"),
                    s.requireConnectDeviceApproval, state.canWriteAccess) { actions.set("requireConnectDeviceApproval", it) }
            }
        }
    }
}

@Composable
internal fun UsageRetentionSettings(state: ClientState, actions: SettingsActions) {
    val s = state.serverSettings
    if ("usageHistoryRetentionDays" !in s.reportedKeys) return
    val enabled = state.liveSettings && state.canWriteSettings
    SectionLabel(tr("Usage history", "用量历史"))
    SettingsCard {
        SettingsSwitchRow(tr("Keep usage history indefinitely", "永久保留用量历史"),
            tr("A shorter retention period can delete older usage records.", "缩短保留期限可能删除旧的用量记录。"),
            s.usageHistoryRetentionDays == null, enabled) { actions.set("usageHistoryRetentionDays", if (it) "unlimited" else 92) }
        s.usageHistoryRetentionDays?.let { days ->
            ServerTextSetting(tr("Retention in days", "保留天数"), days.toString(), enabled, true, 1..Int.MAX_VALUE) {
                actions.set("usageHistoryRetentionDays", it.toInt())
            }
        }
    }
}
