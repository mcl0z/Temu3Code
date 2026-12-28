package com.tajchert.trefoil.ui.settings

import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.formatHostBytes
import com.tajchert.trefoil.ui.tr
import java.time.Instant
import java.time.format.DateTimeParseException

@Composable
internal fun ServerStorageSettings(state: ClientState, actions: SettingsActions) {
    SectionLabel(tr("Database storage", "数据库存储"))
    SettingsCard {
        ManualServerReport(
            state = state,
            actionLabel = tr("Check database size", "查看数据库占用"),
            load = actions.onReadDatabaseSpace,
            emptyLabel = tr("No database statistics available.", "暂无数据库统计信息。"),
        ) { space ->
            SettingsInfoRow(tr("Database size", "数据库大小"), formatHostBytes(space.bytes))
            SettingsInfoRow(tr("Reclaimable space", "可回收空间"), formatHostBytes(space.reclaimableBytes))
            SettingsInfoRow(
                tr("Incremental vacuum", "增量回收"),
                if (space.incremental) tr("Enabled", "已启用") else tr("Disabled", "已关闭"),
            )
            if (space.canReclaim && space.reclaimableBytes > 0) {
                state.environment?.let { DatabaseReclaimButton(it.id, it.name, actions.onReclaimDatabaseSpace) }
            }
        }
    }
    SectionLabel(tr("Last storage cleanup", "上次存储清理"))
    SettingsCard {
        ManualServerReport(
            state = state,
            actionLabel = tr("View last report", "查看上次清理报告"),
            load = actions.onReadCleanupSummary,
            emptyLabel = tr("No cleanup has been recorded.", "暂无清理记录。"),
        ) { summary ->
            ReportTimestamp(tr("Finished (local time)", "完成时间（本地）"), summary.finishedAt)
            SettingsInfoRow(tr("Removed", "已移除"), summary.removed.toString())
            SettingsInfoRow(tr("Kept", "已保留"), summary.kept.toString())
            SettingsInfoRow(tr("Failed", "失败"), summary.failed.toString())
            SettingsInfoRow(tr("Space freed", "已释放空间"), formatHostBytes(summary.bytesFreed))
        }
    }
    val machine = state.environment
    if (machine != null && state.connection == ConnectionStatus.Connected && state.shellLive && state.storageCleanupRunSupported && state.canWriteSettings) {
        val cleaning = "storage_cleanup" in actions.providerActionBusy
        var confirming by remember(machine.id, cleaning) { mutableStateOf(false) }
        OutlinedButton(onClick = { confirming = true }, enabled = !cleaning) {
            Text(if (cleaning) tr("Cleaning…", "正在清理…") else tr("Run cleanup…", "立即清理…"))
        }
        if (confirming) AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(tr("Run cleanup on ${machine.name}?", "立即清理 ${machine.name} 的存储？")) },
            text = { Text(tr(
                "The server will delete worktrees, logs and browser files matching its current cleanup rules. This cannot be undone.",
                "服务端将按当前清理规则删除符合条件的工作树、日志和浏览器文件，此操作无法撤销。",
            )) },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(tr("Cancel", "取消")) } },
            confirmButton = {
                TextButton(onClick = {
                    if (!confirming) return@TextButton
                    confirming = false
                    actions.onRunStorageCleanup(machine.id)
                }) { Text(tr("Run cleanup", "立即清理")) }
            },
        )
    }
    SectionLabel(tr("Model pricing", "模型费率"))
    SettingsCard {
        Text(
            tr("Refresh the server’s model prices for usage estimates.", "刷新服务端用于估算用量费用的模型费率。"),
            style = TrefoilType.meta,
            color = Tf.colors.muted,
        )
        ManualServerReport(
            state = state,
            actionLabel = tr("Refresh model prices", "刷新模型费率"),
            load = actions.onRefreshUsageRates,
            requiresDiagnostics = true,
        ) { prices ->
            val status = when (prices.status) {
                "fresh" -> tr("Up to date", "已更新")
                "cached" -> tr("Using cached prices", "使用缓存费率")
                "unavailable" -> tr("Unavailable", "暂不可用")
                else -> tr("Unknown", "未知")
            }
            SettingsInfoRow(tr("Status", "状态"), status)
            SettingsInfoRow(tr("Models with prices", "已知费率的模型数"), prices.knownModels.toString())
            ReportTimestamp(tr("Fetched (local time)", "获取时间（本地）"), prices.fetchedAt)
        }
    }
}

@Composable
private fun ReportTimestamp(label: String, timestamp: String?) {
    if (timestamp == null) return
    val instant = try { Instant.parse(timestamp) } catch (_: DateTimeParseException) { return }
    SettingsInfoRow(label, reportTime(instant))
}

private enum class ReclaimStep { Idle, Confirm, Sending, Sent, Unknown }

@Composable
private fun DatabaseReclaimButton(environmentId: String, name: String, reclaim: suspend (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember(environmentId) { mutableStateOf(ReclaimStep.Idle) }
    when (step) {
        ReclaimStep.Idle -> OutlinedButton(onClick = { step = ReclaimStep.Confirm }) {
            Text(tr("Reclaim space…", "回收数据库空间…"))
        }
        ReclaimStep.Confirm -> AlertDialog(
            onDismissRequest = { step = ReclaimStep.Idle },
            title = { Text(tr("Restart $name to reclaim space?", "重启 $name 并回收空间？")) },
            text = { Text(tr(
                "The server will be offline during maintenance. Wait for running tasks to finish first.",
                "维护期间服务端将暂时离线。请先等待正在执行的任务完成。",
            )) },
            dismissButton = { TextButton(onClick = { step = ReclaimStep.Idle }) { Text(tr("Cancel", "取消")) } },
            confirmButton = {
                TextButton(onClick = {
                    if (step != ReclaimStep.Confirm) return@TextButton
                    step = ReclaimStep.Sending
                    scope.launch {
                        step = try {
                            reclaim(environmentId)
                            ReclaimStep.Sent
                        } catch (_: Exception) {
                            currentCoroutineContext().ensureActive()
                            ReclaimStep.Unknown
                        }
                    }
                }) { Text(tr("Restart and reclaim", "重启并回收")) }
            },
        )
        ReclaimStep.Sending -> Text(tr("Requesting maintenance…", "正在请求维护…"))
        ReclaimStep.Sent -> Text(tr("Request accepted. Check storage after reconnecting.", "请求已受理，重新连接后请检查存储。"))
        ReclaimStep.Unknown -> Text(tr("Request unconfirmed. Check the host before retrying.", "请求未确认，请先检查主机状态再重试。"))
    }
}
