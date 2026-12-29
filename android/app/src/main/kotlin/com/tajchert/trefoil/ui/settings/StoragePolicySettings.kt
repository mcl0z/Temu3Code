package com.tajchert.trefoil.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.StorageRetentionRule
import com.tajchert.trefoil.core.model.WorktreeCleanupTrigger
import com.tajchert.trefoil.core.model.WorktreeKeepWhen
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.tr

private data class CleanupChange(val summary: String, val patch: Map<String, Any?>)

@Composable
internal fun StoragePolicySettings(state: ClientState, actions: SettingsActions) {
    if (!state.shellLive || state.connection != ConnectionStatus.Connected || !state.storageCleanupSupported) return
    val policy = state.serverSettings.storageCleanup
    val days = policy.days.filterKeys { it != StorageRetentionRule.SettledWorktrees || state.settledWorktreeCleanupSupported }
    val keep = policy.keepWhen.takeIf { state.storageCleanupRunSupported }
    if (days.isEmpty() && policy.triggers.isEmpty() && keep == null) return

    // Drop drafts and confirmations when the active host, permissions, capabilities or rules change.
    val enabled = state.canWriteSettings
    key(state.environment?.id, enabled, policy, state.storageCleanupRunSupported, state.settledWorktreeCleanupSupported) {
        var pending by remember { mutableStateOf<CleanupChange?>(null) }
        val warning = tr(
            "Saving a rule can start cleanup immediately. Deleted files cannot be restored.",
            "保存规则可能立即触发清理。已删除的文件无法恢复。",
        )
        SectionLabel(tr("Automatic cleanup", "自动清理"))
        SettingsCard {
            Text(
                tr("Machine defaults. Projects can override worktree rules.", "以下是当前设备的全局设置。各项目可以单独覆盖工作树规则。"),
                style = TrefoilType.meta, color = Tf.colors.muted,
            )
            if (enabled) Text(warning, style = TrefoilType.meta, color = Tf.colors.amber)
            for ((rule, value) in days) {
                key(rule) {
                    RetentionDays(rule, value, enabled) { summary, next ->
                        pending = CleanupChange(summary, policy.retentionPatch(rule, next))
                    }
                }
            }
            val on = tr("On", "开启")
            val off = tr("Off", "关闭")
            for ((trigger, value) in policy.triggers) {
                val (title, description) = when (trigger) {
                    WorktreeCleanupTrigger.ThreadDeleted ->
                        tr("Delete with thread", "删除对话时清理") to
                            tr("Remove unused worktrees when active or archived threads are deleted.", "删除活跃或已归档的对话时，移除不再使用的工作树。")
                    WorktreeCleanupTrigger.PullRequestMerged ->
                        tr("Delete merged worktrees", "清理已合并的工作树") to
                            tr("Requires a merged PR and all commits in the default branch.", "仅在 PR 已合并且所有提交都已进入默认分支时移除。")
                    WorktreeCleanupTrigger.Unchanged ->
                        tr("Delete unchanged worktrees", "清理无新提交的工作树") to
                            tr("Remove worktrees with no commits beyond the default branch.", "移除相对默认分支没有额外提交的工作树。")
                }
                SettingsSwitchRow(title, description, value, enabled) { next ->
                    pending = CleanupChange("$title · ${if (next) on else off}", policy.triggerPatch(trigger, next))
                }
            }
            if (keep != null) {
                HorizontalDivider(color = Tf.colors.line)
                val title = tr("Keep worktrees with", "保留包含以下内容的工作树")
                Text(title, style = TrefoilType.rowTitle, color = Tf.colors.text)
                val choices = listOf(
                    WorktreeKeepWhen.AnyLocalFiles to tr("Any local files", "任何本地文件"),
                    WorktreeKeepWhen.UncommittedChanges to tr("Uncommitted changes", "未提交的更改"),
                    WorktreeKeepWhen.TrackedChanges to tr("Tracked edits", "已跟踪文件的更改"),
                )
                val details = mapOf(
                    WorktreeKeepWhen.AnyLocalFiles to tr(
                        "Includes ignored files. Only node_modules is removed from kept worktrees.",
                        "包括被忽略的文件。保留的工作树仅清理 node_modules。",
                    ),
                    WorktreeKeepWhen.UncommittedChanges to tr(
                        "Edits and untracked files protect worktrees. Ignored files like .env can be deleted. Kept worktrees can lose packages and build caches.",
                        "保留有修改或未跟踪文件的工作树。被忽略的文件（如 .env）可能被删除。保留的工作树仍会清理依赖和构建缓存。",
                    ),
                    WorktreeKeepWhen.TrackedChanges to tr(
                        "Untracked and ignored files, including .env, can be deleted. Kept worktrees can lose packages and build caches.",
                        "未跟踪和被忽略的文件（含 .env）可能被删除。保留的工作树仍会清理依赖和构建缓存。",
                    ),
                )
                SettingsSegmentedSelector(choices, keep, { next ->
                    if (next != keep) pending = CleanupChange(
                        "$title · ${choices.first { it.first == next }.second}\n${details.getValue(next)}",
                        policy.protectionPatch(next),
                    )
                }, enabled = enabled)
                Text(details.getValue(keep), style = TrefoilType.meta, color = Tf.colors.amber)
            }
        }
        pending?.let { change ->
            AlertDialog(
                onDismissRequest = { pending = null },
                title = { Text(tr("Save cleanup rule?", "保存清理规则？")) },
                text = { Text("${change.summary}\n\n$warning") },
                confirmButton = {
                    Button(onClick = {
                        pending = null
                        actions.onUpdateServerSettings(change.patch)
                    }, enabled = enabled) { Text(tr("Save", "保存")) }
                },
                dismissButton = { TextButton(onClick = { pending = null }) { Text(tr("Cancel", "取消")) } },
            )
        }
    }
}

@Composable
private fun RetentionDays(
    rule: StorageRetentionRule,
    saved: Int?,
    enabled: Boolean,
    onSave: (String, Int?) -> Unit,
) {
    val (label, description) = when (rule) {
        StorageRetentionRule.Logs -> tr("Rotated logs", "轮转日志") to tr("Current logs are kept.", "保留当前日志。")
        StorageRetentionRule.BrowserArtifacts -> tr("Browser artifacts", "浏览器产物") to
            tr("Links to removed captures will stop working.", "已删除的浏览器截图和录制文件将无法再通过链接打开。")
        StorageRetentionRule.InactiveWorktrees -> tr("Inactive worktrees", "不活跃的工作树") to
            tr("Count from the last thread activity. Branches and history are kept.", "按对话最后活动时间计算。保留分支和对话记录。")
        StorageRetentionRule.SettledWorktrees -> tr("Settled worktrees", "已完结对话的工作树") to
            tr("Count from settlement. 0 removes at the next cleanup. Branches and history are kept.", "从对话完结时起算。填 0 表示下次清理时移除。保留分支和对话记录。")
    }
    val original = saved?.toString().orEmpty()
    var draft by remember(original) { mutableStateOf(original) }
    val number = draft.toIntOrNull()
    val valid = draft.isEmpty() || (number != null && number in rule.range)
    val range = "${rule.range.first}–${rule.range.last}"
    val summary = if (draft.isEmpty()) tr("Off", "关闭") else tr("$number days", "$number 天")
    OutlinedTextField(
        value = draft, onValueChange = { draft = it },
        label = { Text(tr("$label (days)", "$label（天）")) },
        placeholder = { Text(tr("Off", "关闭")) },
        supportingText = { Text(tr("$range days, blank to disable. $description", "$range 天，留空关闭。$description")) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, isError = !valid,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Tf.colors.text, unfocusedTextColor = Tf.colors.text,
            focusedBorderColor = Tf.colors.accent, unfocusedBorderColor = Tf.colors.line,
            focusedLabelColor = Tf.colors.accent, unfocusedLabelColor = Tf.colors.muted,
        ),
    )
    if (enabled && draft != original) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { draft = original }) { Text(tr("Cancel", "取消")) }
            Button(onClick = { onSave("$label · $summary", number) }, enabled = valid && number != saved) {
                Text(if (draft.isEmpty()) tr("Disable", "关闭规则") else tr("Save", "保存"))
            }
        }
    }
}
