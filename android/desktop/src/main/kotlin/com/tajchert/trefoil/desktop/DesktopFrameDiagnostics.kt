package com.tajchert.trefoil.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.settings.SettingsCard
import com.tajchert.trefoil.ui.settings.SettingsInfoRow
import com.tajchert.trefoil.ui.settings.SettingsSwitchRow
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.*
import kotlinx.coroutines.swing.Swing
import java.util.Locale

/** Compose frame clock intervals, not GPU presentation timestamps. No continuous polling when idle. */
internal data class FrameSample(val median: Long, val p95: Long, val longest: Long, val uiWait: Long)

internal fun summarizeFrames(intervals: List<Long>, uiWait: Long): FrameSample? {
    if (intervals.isEmpty()) return null
    val sorted = intervals.sorted()
    return FrameSample(sorted[(sorted.size - 1) / 2], sorted[(sorted.size * 95 - 1) / 100], sorted.last(), uiWait)
}

/** Owned by the window so the user can leave Settings during the sample. Results stay in memory. */
internal class DesktopFrameDiagnostics(
    private val window: ComposeWindow,
    private val scope: CoroutineScope,
    private val renderConfigStore: DesktopRenderConfigStore = DesktopRenderConfigStore(),
    private val isWindows: Boolean = System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true),
    private val useJbrTitleBar: Boolean = false,
    private val useUndecoratedWindows: Boolean = false,
) {
    private val initialRenderConfig: DesktopRenderConfig = renderConfigStore.load()
    private var renderConfig by mutableStateOf(initialRenderConfig)
    private var running by mutableStateOf(false)
    private var result by mutableStateOf<FrameSample?>(null)
    private var job: Job? = null

    fun cancel() = job?.cancel()

    private fun updateRenderConfig(next: DesktopRenderConfig) {
        if (next == renderConfig) return
        renderConfig = next
        scope.launch(Dispatchers.IO) {
            runCatching { renderConfigStore.save(next) }
        }
    }

    private fun sample() {
        if (running) return
        running = true
        result = null
        job = scope.launch {
            try {
                val intervals = ArrayList<Long>(1500)
                var maxWait = 0L
                withTimeoutOrNull(10_000L) {
                    // Probe queueing separately from frame cadence. Sample on the same AWT
                    // thread as the window, without updating Compose state every frame.
                    launch(Dispatchers.Default) {
                        while (isActive) {
                            delay(50)
                            val queued = System.nanoTime()
                            withContext(Dispatchers.Swing) { maxWait = maxOf(maxWait, System.nanoTime() - queued) }
                        }
                    }
                    var last = withFrameNanos { it }
                    while (isActive) {
                        val now = withFrameNanos { it }
                        if (now > last) intervals.add(now - last)
                        last = now
                    }
                }
                result = summarizeFrames(intervals, maxWait)
            } finally {
                running = false
            }
        }
    }

    @Composable
    fun Card() {
        SectionLabel(tr("Desktop rendering", "桌面渲染"))
        SettingsCard {
            SettingsInfoRow(tr("Renderer", "实际渲染后端"), window.renderApi.name)
            val hz = window.graphicsConfiguration?.device?.displayMode?.refreshRate ?: 0
            if (hz > 0) SettingsInfoRow(tr("Display refresh rate", "屏幕刷新率"), "$hz Hz")
            val frameMode = when {
                isWindows && useJbrTitleBar -> tr("JBR native title bar", "JBR 原生标题栏")
                isWindows && useUndecoratedWindows -> tr("Custom undecorated", "自绘无边框")
                else -> tr("System native frame", "系统原生边框")
            }
            SettingsInfoRow(tr("Window frame", "窗口边框模式"), frameMode)
            if (isWindows) {
                Text(tr("Render backend", "渲染后端"), style = TrefoilType.rowTitle, color = Tf.colors.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RenderBackendOption(
                        label = tr("Auto", "自动"),
                        selected = renderConfig.renderApi == DesktopRenderApi.AUTO,
                        onClick = { updateRenderConfig(renderConfig.copy(renderApi = DesktopRenderApi.AUTO)) },
                    )
                    RenderBackendOption(
                        label = "Direct3D",
                        selected = renderConfig.renderApi == DesktopRenderApi.DIRECT3D,
                        onClick = { updateRenderConfig(renderConfig.copy(renderApi = DesktopRenderApi.DIRECT3D)) },
                    )
                    RenderBackendOption(
                        label = "OpenGL",
                        selected = renderConfig.renderApi == DesktopRenderApi.OPENGL,
                        onClick = { updateRenderConfig(renderConfig.copy(renderApi = DesktopRenderApi.OPENGL)) },
                    )
                }
                SettingsSwitchRow(
                    title = tr("Direct3D live resize sync", "Direct3D 实时缩放同步"),
                    subtitle = tr(
                        "Off by default. Turning this on can reduce visual lag while resizing, or cause stutter on undecorated windows.",
                        "默认关闭。开启后可减少部分显卡缩放闪烁，但在自绘无边框窗口上可能同步重建 swapchain 造成卡顿。",
                    ),
                    checked = renderConfig.d3dSyncLiveResize,
                    onCheckedChange = { enabled ->
                        updateRenderConfig(renderConfig.copy(d3dSyncLiveResize = enabled))
                    },
                )
                if (renderConfig != initialRenderConfig) {
                    Text(
                        tr("Restart the app to apply rendering changes.", "重启应用后生效。"),
                        style = TrefoilType.meta,
                        color = Tf.colors.accent,
                    )
                }
            }
            Text(
                tr(
                    "Start a 10-second sample, switch chats or scroll, then return here. Measures Compose frame intervals and UI queue waits locally.",
                    "开始采样后，在 10 秒内切换会话或滚动，再回这里查看。仅在本机统计 Compose 帧间隔和界面线程排队时间。",
                ),
                style = TrefoilType.meta, color = Tf.colors.muted,
            )
            result?.let { sample ->
                fun ms(ns: Long) = String.format(Locale.getDefault(), "%.1f ms", ns / 1e6)
                SettingsInfoRow(tr("Median frame interval", "帧间隔中位数"), ms(sample.median))
                SettingsInfoRow(tr("95th percentile interval", "帧间隔 P95"), ms(sample.p95))
                SettingsInfoRow(tr("Longest interval", "最长帧间隔"), ms(sample.longest))
                SettingsInfoRow(tr("Longest UI queue wait", "界面线程最长排队"), ms(sample.uiWait))
            }
            OutlinedButton(onClick = ::sample, enabled = !running) {
                Text(if (running) tr("Sampling…", "采样中…") else tr("Sample for 10 seconds", "采样 10 秒"))
            }
        }
    }
}

@Composable
private fun RenderBackendOption(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        FilledTonalButton(onClick = onClick) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick) { Text(label) }
    }
}
