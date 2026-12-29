package com.tajchert.trefoil.desktop

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.awt.ComposeWindow
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.settings.SettingsCard
import com.tajchert.trefoil.ui.settings.SettingsInfoRow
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
internal class DesktopFrameDiagnostics(private val window: ComposeWindow, private val scope: CoroutineScope) {
    private var running by mutableStateOf(false)
    private var result by mutableStateOf<FrameSample?>(null)
    private var job: Job? = null

    fun cancel() = job?.cancel()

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
            val hz = window.graphicsConfiguration.device.displayMode.refreshRate
            if (hz > 0) SettingsInfoRow(tr("Display refresh rate", "屏幕刷新率"), "$hz Hz")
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
