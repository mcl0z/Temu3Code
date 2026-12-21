package com.tajchert.trefoil.readaloud

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the read-aloud button shows: [speakingId] is the message being read, [unavailable] means the device has no working speech engine. */
data class ReadAloudState(val speakingId: String? = null, val unavailable: Boolean = false)

/** The part of a speech engine the controller needs; `AndroidSpeechEngine` (in ReadAloud.kt) is the on-device `TextToSpeech`, tests use a fake. */
interface SpeechEngine {
    /** Longest piece the engine takes in one call. */
    val maxChars: Int
    /** Queues [chunks]; [onFinished] gets true after the last one was spoken, false on an engine error. Never called after [stop] of this speak. */
    fun speak(chunks: List<String>, onFinished: (ok: Boolean) -> Unit)
    fun stop()
    fun shutdown()
}

/**
 * Pure Kotlin controller that reads assistant messages aloud with a local [SpeechEngine]. One message at a time; a second tap
 * on the speaking message stops it. The text is handed to the local engine only: it is never logged, stored or sent anywhere.
 * [engineFactory] is called lazily on the first read so a device that never reads aloud never starts an engine.
 */
class ReadAloudController(private val engineFactory: () -> SpeechEngine?) {
    private val flow = MutableStateFlow(ReadAloudState())
    val state: StateFlow<ReadAloudState> get() = flow
    private var engine: SpeechEngine? = null
    private var session = 0

    /** Starts reading [markdown] as message [id], or stops when [id] is already being read. */
    @Synchronized
    fun toggle(id: String, markdown: String) {
        if (flow.value.speakingId == id) { stop(); return }
        stop()
        val speech = SpeechText.toSpeech(markdown)
        if (speech.isEmpty()) return
        val e = engine ?: engineFactory()?.also { engine = it }
        if (e == null) { flow.value = ReadAloudState(unavailable = true); return }
        val mine = ++session
        flow.value = ReadAloudState(speakingId = id)
        e.speak(SpeechText.chunks(speech, e.maxChars)) { ok -> finished(mine, ok) }
    }

    @Synchronized
    private fun finished(mine: Int, ok: Boolean) {
        if (mine != session) return
        flow.value = if (ok) ReadAloudState() else ReadAloudState(unavailable = true)
        // A failed engine is not kept: the next read starts a fresh one instead of reusing a dead one forever.
        if (!ok) { engine?.shutdown(); engine = null }
    }

    /** Stops any reading now; safe to call at any time (the app going to the background calls it). */
    @Synchronized
    fun stop() {
        if (flow.value.speakingId == null) return
        session++
        engine?.stop()
        flow.value = ReadAloudState(unavailable = flow.value.unavailable)
    }

    /** Releases the engine (the app calls this when it leaves the foreground); the next [toggle] starts a new one. */
    @Synchronized
    fun release() {
        stop()
        engine?.shutdown(); engine = null
    }

    /** Clears the "no speech engine" note once the user has seen it. */
    @Synchronized
    fun clearUnavailable() { if (flow.value.unavailable) flow.value = flow.value.copy(unavailable = false) }
}
