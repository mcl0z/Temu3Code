package com.tajchert.trefoil.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.session.ServerTraceDiagnostics
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.WorkingSpinner
import com.tajchert.trefoil.ui.formatHostBytes
import com.tajchert.trefoil.ui.tr
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@Composable
internal fun ServerDiagnosticsSettings(state: ClientState, actions: SettingsActions) {
    SectionLabel(tr("Server process diagnostics", "服务端进程诊断"))
    SettingsCard {
        Text(
            tr(
                "Totals for agents, terminals and other processes tracked by the server. CPU usage can exceed 100% across multiple cores.",
                "统计服务端跟踪的智能体、终端等进程的资源用量。多个核心同时工作时，CPU 合计使用率可能超过 100%。",
            ),
            style = TrefoilType.meta,
            color = Tf.colors.muted,
        )
        ManualServerReport(
            state = state,
            requiresDiagnostics = true,
            actionLabel = tr("View diagnostics", "查看诊断"),
            load = actions.onLoadDiagnostics,
        ) { result ->
            SettingsInfoRow(tr("Processes", "进程数"), result.processCount.toString())
            SettingsInfoRow(tr("Total CPU", "CPU 合计"), String.format(Locale.ROOT, "%.1f%%", result.totalCpuPercent))
            SettingsInfoRow(tr("Resident memory", "常驻内存"), formatHostBytes(result.totalRssBytes))
            result.readAt?.let { SettingsInfoRow(tr("Sampled (local time)", "采样时间（本地）"), reportTime(it)) }
        }
    }
    SectionLabel(tr("Server traces", "服务端链路追踪"))
    SettingsCard {
        ManualServerReport(
            state = state,
            requiresDiagnostics = true,
            actionLabel = tr("View trace summary", "查看追踪摘要"),
            load = actions.onLoadTraceDiagnostics,
        ) { result ->
            when (result) {
                ServerTraceDiagnostics.Missing -> Text(
                    tr("No trace file was found.", "暂未找到追踪文件。"),
                    style = TrefoilType.meta,
                    color = Tf.colors.muted,
                )
                ServerTraceDiagnostics.Unreadable -> Text(
                    tr("The server could not read its traces.", "服务端无法读取追踪数据。"),
                    style = TrefoilType.meta,
                    color = Tf.colors.amber,
                )
                is ServerTraceDiagnostics.Summary -> TraceSummary(result)
            }
        }
    }
}

@Composable
private fun TraceSummary(result: ServerTraceDiagnostics.Summary) {
    if (result.partial) {
        Text(
            tr("Some trace files could not be read. Totals are incomplete.", "部分追踪文件无法读取，以下统计不完整。"),
            style = TrefoilType.meta,
            color = Tf.colors.amber,
        )
    }
    SettingsInfoRow(tr("Recorded spans", "追踪记录数"), result.recordCount.toString())
    SettingsInfoRow(tr("Failures", "失败次数"), result.failureCount.toString())
    SettingsInfoRow(tr("Interruptions", "中断次数"), result.interruptionCount.toString())
    SettingsInfoRow(tr("Slow spans", "慢操作次数"), result.slowSpanCount.toString())
    SettingsInfoRow(tr("Slow span threshold", "慢操作阈值"), "${result.slowSpanThresholdMs} ms")
    SettingsInfoRow(tr("Parse errors", "解析错误数"), result.parseErrorCount.toString())
    result.readAt?.let { SettingsInfoRow(tr("Sampled (local time)", "采样时间（本地）"), reportTime(it)) }
}

internal fun reportTime(instant: Instant): String = try {
    instant.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
} catch (_: DateTimeException) {
    "—"
}

private sealed interface ReportState<out T> {
    data object Idle : ReportState<Nothing>
    data object Loading : ReportState<Nothing>
    data object Failed : ReportState<Nothing>
    data class Ready<T>(val value: T?) : ReportState<T>
}

/** A report belongs to this card and machine. Switching machines or losing access cancels its request. */
@Composable
internal fun <T : Any> ManualServerReport(
    state: ClientState,
    actionLabel: String,
    load: suspend (String) -> T?,
    requiresDiagnostics: Boolean = false,
    emptyLabel: String? = null,
    content: @Composable (T) -> Unit,
) {
    val c = Tf.colors
    val envId = state.environment?.id
    if (envId == null || state.connection != ConnectionStatus.Connected || !state.shellLive) {
        Text(tr("Connect to a server to view this report.", "连接服务端后可查看。"), style = TrefoilType.meta, color = c.muted)
        return
    }
    if (requiresDiagnostics && !state.canReadUsage) {
        Text(tr("Requires diagnostics:read permission.", "需要 diagnostics:read 权限。"), style = TrefoilType.meta, color = c.muted)
        return
    }

    key(envId) {
        val scope = rememberCoroutineScope()
        var report by remember { mutableStateOf<ReportState<T>>(ReportState.Idle) }
        when (val current = report) {
            is ReportState.Ready -> {
                val value = current.value
                if (value != null) content(value)
                else Text(emptyLabel ?: tr("No data available.", "暂无数据。"), style = TrefoilType.meta, color = c.muted)
            }
            ReportState.Failed -> Text(
                tr("Could not load this report. Check the connection and server version.", "读取失败，请检查连接和服务端版本。"),
                style = TrefoilType.meta,
                color = c.amber,
            )
            else -> Unit
        }
        OutlinedButton(
            onClick = {
                if (report == ReportState.Loading) return@OutlinedButton
                report = ReportState.Loading
                scope.launch {
                    report = try {
                        ReportState.Ready(load(envId))
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        ReportState.Failed
                    }
                }
            },
            enabled = report != ReportState.Loading,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, c.line),
        ) {
            if (report == ReportState.Loading) {
                WorkingSpinner(size = 14.dp, color = c.accent)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                when (report) {
                    ReportState.Loading -> tr("Loading…", "读取中…")
                    ReportState.Failed -> tr("Retry", "重试")
                    is ReportState.Ready -> tr("Refresh", "刷新")
                    else -> actionLabel
                },
                color = if (report == ReportState.Loading) c.muted else c.text,
            )
        }
    }
}
