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

private data class DesktopSample(
    val draws: FrameSample?,
    val displayed: FrameSample?,
    val gaps: Int,
    val uiWait: Long,
    val clickToDraw: Long,
)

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
    private var result by mutableStateOf<DesktopSample?>(null)
    private val measureDisplay = isWindows && isX64()
    private val settingsWriter = Dispatchers.IO.limitedParallelism(1)
    private var job: Job? = null

    fun cancel() = job?.cancel()

    private fun updateRenderConfig(next: DesktopRenderConfig) {
        if (next == renderConfig) return
        renderConfig = next
        scope.launch(settingsWriter) {
            runCatching { renderConfigStore.save(next) }
        }
    }

    private fun sample() {
        if (running) return
        running = true
        result = null
        job = scope.launch(Dispatchers.Swing) {
            val probe = DrawProbe()
            try {
                val display = if (measureDisplay) async { samplePresentedFrames() } else null
                var maxWait = 0L
                val detach = probe.attach(window.contentPane)
                try {
                    // Dispatch a no-op to time the event queue. Never request a frame:
                    // the old frame-clock loop could keep an idle VRR display awake.
                    withTimeoutOrNull(SAMPLE_SECONDS * 1000) {
                        withContext(Dispatchers.Default) {
                            while (isActive) {
                                delay(50)
                                val queued = System.nanoTime()
                                withContext(Dispatchers.Swing) { maxWait = maxOf(maxWait, System.nanoTime() - queued) }
                            }
                        }
                    }
                } finally {
                    detach()
                }
                val presented = display?.await()
                result = DesktopSample(
                    draws = summarizeFrames(probe.intervals.active, maxWait),
                    displayed = presented?.let { summarizeFrames(it.active, maxWait) },
                    gaps = probe.intervals.gaps,
                    uiWait = maxWait,
                    clickToDraw = probe.longestClickNs,
                )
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
                    if (isX64()) RenderBackendOption(
                        label = "OpenGL",
                        selected = renderConfig.renderApi == DesktopRenderApi.OPENGL,
                        onClick = { updateRenderConfig(renderConfig.copy(renderApi = DesktopRenderApi.OPENGL)) },
                    )
                }
                if (isX64() && renderConfig.renderApi == DesktopRenderApi.AUTO) {
                    Text(
                        tr("Auto prefers OpenGL on startup displays at 90 Hz or above.",
                            "自动模式在启动屏幕刷新率达到 90 Hz 时优先使用 OpenGL。"),
                        style = TrefoilType.meta, color = Tf.colors.muted,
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
                    "Switch chats or scroll during the 10-second sample. Gaps over 250 ms are counted separately.",
                    "采样 10 秒，期间可以切换会话或滚动。超过 250 毫秒的绘制间隔单独计数。",
                ),
                style = TrefoilType.meta, color = Tf.colors.muted,
            )
            if (measureDisplay) Text(
                tr("PresentMon measures this app’s displayed frames locally during sampling only.",
                    "仅在采样时用 PresentMon 在本机测量本应用的上屏帧。"),
                style = TrefoilType.meta, color = Tf.colors.muted,
            )
            result?.let { sample ->
                fun ms(ns: Long) = String.format(Locale.getDefault(), "%.1f ms", ns / 1e6)
                if (measureDisplay) {
                    val presented = sample.displayed
                    if (presented != null) {
                        SettingsInfoRow(tr("Display interval · median", "上屏间隔中位数"), ms(presented.median))
                        SettingsInfoRow(tr("Display interval · P95", "上屏间隔 P95"), ms(presented.p95))
                    } else {
                        SettingsInfoRow(tr("Display intervals", "上屏间隔"), tr("Unavailable", "未采集到"))
                    }
                }
                if (sample.draws != null) {
                    SettingsInfoRow(tr("Draw interval · median", "绘制间隔中位数"), ms(sample.draws.median))
                    SettingsInfoRow(tr("Draw interval · P95", "绘制间隔 P95"), ms(sample.draws.p95))
                    SettingsInfoRow(tr("Longest active interval", "最长连续绘制间隔"), ms(sample.draws.longest))
                } else {
                    SettingsInfoRow(tr("Draw intervals", "绘制间隔"), tr("No active frames", "无连续绘制"))
                }
                SettingsInfoRow(tr("Draw gaps over 250 ms", "绘制间隔超过 250 毫秒"), sample.gaps.toString())
                if (sample.clickToDraw > 0) {
                    SettingsInfoRow(tr("Longest release to draw", "松开鼠标到下次绘制最长耗时"), ms(sample.clickToDraw))
                }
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
