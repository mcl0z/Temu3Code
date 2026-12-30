package com.tajchert.trefoil.desktop

import java.awt.Component
import java.awt.Container
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.jetbrains.skiko.SkiaLayer
import org.jetbrains.skiko.SkikoRenderDelegate

internal const val SAMPLE_SECONDS = 10L
private const val MAX_ACTIVE_NS = 250_000_000L
private const val PRESENTMON_SHA256 = "809c339627136cb618b1c702a330045614d90bed42a9a4c74f0d817d8142845a"

/** The window is demand-driven. Keep long gaps separate so idle time doesn't dominate the percentiles. */
internal class FrameIntervals {
    val active = ArrayList<Long>()
    var gaps = 0
        private set

    fun add(ns: Long) {
        if (ns > MAX_ACTIVE_NS) gaps++ else if (ns > 0) active.add(ns)
    }
}

internal class DrawProbe : MouseAdapter() {
    val intervals = FrameIntervals()
    private var previous: Long? = null
    private var release: Long? = null
    var longestClickNs = 0L
        private set

    override fun mouseReleased(e: MouseEvent) { release = System.nanoTime() }

    fun drawn(now: Long) {
        previous?.let { intervals.add(now - it) }
        previous = now
        release?.let { longestClickNs = maxOf(longestClickNs, now - it) }
        release = null
    }

    // Both installation and removal run on the window's event thread. The delegate is
    // called even for a cached layer's opacity change, which a root draw modifier can miss.
    fun attach(root: Container): () -> Unit {
        val layer = findLayer(root) ?: return {}
        val delegate = layer.renderDelegate ?: return {}
        val observer = SkikoRenderDelegate { canvas, width, height, time ->
            delegate.onRender(canvas, width, height, time)
            drawn(System.nanoTime())
        }
        layer.renderDelegate = observer
        layer.addMouseListener(this)
        return {
            layer.removeMouseListener(this)
            if (layer.renderDelegate === observer) layer.renderDelegate = delegate
        }
    }

    private fun findLayer(component: Component): SkiaLayer? = when (component) {
        is SkiaLayer -> component
        is Container -> component.components.firstNotNullOfOrNull(::findLayer)
        else -> null
    }
}

/** Only parse our process's numeric data. Popups may have their own, unrelated swap chain. */
internal fun parsePresentedFrames(lines: Sequence<String>, pid: Long): FrameIntervals? {
    var process = -1
    var chain = -1
    var duration = -1
    val streams = mutableMapOf<String, FrameIntervals>()
    val expectedPid = pid.toString()
    for (line in lines) {
        val row = line.split(',')
        if (duration < 0) {
            process = row.indexOf("ProcessID")
            chain = row.indexOf("SwapChainAddress")
            if (process >= 0 && chain >= 0) duration = row.indexOf("DisplayedTime")
            continue
        }
        if (row.getOrNull(process) != expectedPid) continue
        val ms = row.getOrNull(duration)?.toDoubleOrNull() ?: continue
        if (!ms.isFinite() || ms <= 0.0) continue
        val key = row.getOrNull(chain) ?: continue
        streams.getOrPut(key, ::FrameIntervals).add((ms * 1e6).toLong())
    }
    return streams.values.maxByOrNull { it.active.size }
}

/** No elevation, capture files, or downloads. A missing tool or unavailable ETW leaves the draw probe intact. */
internal suspend fun samplePresentedFrames(): FrameIntervals? = withContext(Dispatchers.IO) {
    val dir = System.getProperty("compose.application.resources.dir") ?: return@withContext null
    val exe = File(dir, "PresentMon.exe")
    try {
        if (!exe.isFile || exe.length() != 980320L) return@withContext null
        val hash = MessageDigest.getInstance("SHA-256").digest(exe.readBytes())
        if (HexFormat.of().formatHex(hash) != PRESENTMON_SHA256) return@withContext null
        val pid = ProcessHandle.current().pid()
        val session = "Temu3Code-$pid-${System.nanoTime()}"
        ensureActive()
        val process = ProcessBuilder(
            exe.absolutePath, "--process_id", pid.toString(), "--session_name", session,
            "--output_stdout", "--no_console_stats", "--no_track_input", "--no_track_gpu",
            "--timed", SAMPLE_SECONDS.toString(), "--terminate_after_timed", "--terminate_on_proc_exit",
        ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            val data = async {
                try {
                    process.inputStream.bufferedReader().useLines { parsePresentedFrames(it, pid) }
                } catch (_: java.io.IOException) {
                    null // Window closed or trace permission denied.
                }
            }
            withTimeoutOrNull((SAMPLE_SECONDS + 3) * 1000) {
                while (process.isAlive) delay(100)
                if (process.exitValue() == 0) data.await() else null
            }
        } finally {
            if (process.isAlive) stopTrace(exe, session, process)
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }
}

// Killing a recorder alone can leave its Windows ETW session alive. Stop only
// this sample's uniquely named session. Runs on Dispatchers.IO even on cancel.
private fun stopTrace(exe: File, session: String, recorder: Process) {
    try {
        val stop = ProcessBuilder(exe.absolutePath, "--session_name", session, "--terminate_existing_session")
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        if (!stop.waitFor(1, TimeUnit.SECONDS)) stop.destroyForcibly()
    } finally {
        if (!recorder.waitFor(500, TimeUnit.MILLISECONDS)) recorder.destroyForcibly()
    }
}
