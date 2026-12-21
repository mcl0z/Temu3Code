package com.tajchert.trefoil.readaloud

import android.app.Activity
import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The app's one [ReadAloudController]. Created on the first read, so nothing starts for a user who never taps Read aloud.
 * Reading stops and the engine is released when the app leaves the foreground (not on rotation) and a missing speech engine is reported once with a toast.
 */
object ReadAloud {
    @Volatile private var instance: ReadAloudController? = null

    fun createController(context: Context): ReadAloudController {
        val app = context.applicationContext
        return ReadAloudController { AndroidSpeechEngine(app) }
    }

    fun get(context: Context): ReadAloudController = instance ?: synchronized(this) {
        instance ?: createController(context).also { controller ->
            val app = context.applicationContext as Application
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStopped(activity: Activity) { if (!activity.isChangingConfigurations) controller.release() }
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityResumed(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            })
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
                controller.state.map { it.unavailable }.distinctUntilChanged().collect { unavailable ->
                    if (unavailable) {
                        Toast.makeText(app, unavailableMessage(), Toast.LENGTH_LONG).show()
                        controller.clearUnavailable()
                    }
                }
            }
            instance = controller
        }
    }

    private fun unavailableMessage(locale: Locale = Locale.getDefault()): String =
        if (locale.language.equals("zh", ignoreCase = true)) {
            "朗读不可用：此设备没有可用的语音引擎。"
        } else {
            "Read aloud is not available: this device has no working speech engine."
        }
}

/**
 * `android.speech.tts.TextToSpeech` as a [SpeechEngine]; initialises asynchronously and speaks what was queued once ready.
 * Respects system/text language instead of forcing English, choosing a Chinese locale when the text is primarily Chinese.
 */
class AndroidSpeechEngine(context: Context) : SpeechEngine {
    private val lock = Any()
    private val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener { change -> if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) focusLost() }
        .build()
    private var ready = false
    private var failed = false
    private var pending: (() -> Unit)? = null
    private var onFinished: ((Boolean) -> Unit)? = null
    private var generation = 0
    private var lastIndex = -1
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        val run: (() -> Unit)?
        synchronized(lock) {
            if (status == TextToSpeech.SUCCESS) ready = true else failed = true
            run = pending.takeIf { ready }; pending = null
        }
        if (status != TextToSpeech.SUCCESS) finish(null, false) else run?.invoke()
    }

    override val maxChars: Int get() = runCatching { TextToSpeech.getMaxSpeechInputLength() }.getOrDefault(3900).coerceIn(200, 4000) - 100

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { parse(utteranceId)?.let { (gen, index) -> if (index == synchronized(lock) { lastIndex }) finish(gen, true) } }
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { parse(utteranceId)?.let { finish(it.first, false) } }
            override fun onError(utteranceId: String?, errorCode: Int) { parse(utteranceId)?.let { finish(it.first, false) } }
            // onStop is the answer to stop(): the controller already moved on, so nothing to report.
        })
    }

    private fun parse(id: String?): Pair<Int, Int>? {
        val parts = id?.split(':') ?: return null
        if (parts.size != 2) return null
        return (parts[0].toIntOrNull() ?: return null) to (parts[1].toIntOrNull() ?: return null)
    }

    /** Picks a matching voice locale without forcing English on Chinese content or breaking system defaults. */
    private fun applyPreferredLocale(chunks: List<String>) {
        val sample = chunks.joinToString(" ")
        val systemLocale = Locale.getDefault()
        val candidates = if (SpeechText.isPrimarilyChinese(sample)) {
            buildList {
                if (systemLocale.language.equals("zh", ignoreCase = true)) add(systemLocale)
                add(Locale.SIMPLIFIED_CHINESE)
                add(Locale.TRADITIONAL_CHINESE)
                add(Locale.CHINESE)
            }
        } else {
            // Keep the device default voice unless it is unavailable for synthesis.
            if (isLanguageUsable(systemLocale)) return
            listOf(Locale.getDefault(), Locale.ENGLISH, Locale.US)
        }
        for (locale in candidates) {
            if (isLanguageUsable(locale)) {
                runCatching { tts.language = locale }
                return
            }
        }
    }

    private fun isLanguageUsable(locale: Locale): Boolean =
        runCatching { tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)

    /** Another app took the audio (a call, music): stop reading and end the reading as stopped, not as an error. */
    private fun focusLost() {
        val callback = synchronized(lock) { generation++; pending = null; onFinished.also { onFinished = null } }
        runCatching { tts.stop() }
        callback?.invoke(true)
    }

    private fun abandonFocus() { runCatching { audio?.abandonAudioFocusRequest(focusRequest) } }

    /** Reports to the speak call of [gen] (null: whatever is current) unless it was stopped or replaced. */
    private fun finish(gen: Int?, ok: Boolean) {
        val callback = synchronized(lock) {
            if (gen != null && gen != generation) return
            onFinished.also { onFinished = null }
        }
        abandonFocus()
        callback?.invoke(ok)
    }

    override fun speak(chunks: List<String>, onFinished: (ok: Boolean) -> Unit) {
        val gen: Int
        val run: () -> Unit
        val failedNow: Boolean
        synchronized(lock) {
            gen = ++generation
            this.onFinished = onFinished
            lastIndex = chunks.lastIndex
            failedNow = failed
            run = {
                applyPreferredLocale(chunks)
                for ((i, chunk) in chunks.withIndex()) {
                    if (tts.speak(chunk, TextToSpeech.QUEUE_ADD, null, "$gen:$i") != TextToSpeech.SUCCESS) { finish(gen, false); break }
                }
            }
            if (!ready && !failed) pending = run
        }
        // No focus (a call is active, say): do not talk over it; the reading just ends.
        val manager = audio
        val granted = manager == null || runCatching { manager.requestAudioFocus(focusRequest) }.getOrNull() == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!granted) { finish(gen, true); return }
        if (failedNow) finish(gen, false) else if (synchronized(lock) { ready }) run()
    }

    override fun stop() {
        synchronized(lock) { generation++; onFinished = null; pending = null }
        runCatching { tts.stop() }
        abandonFocus()
    }

    override fun shutdown() {
        stop()
        runCatching { tts.shutdown() }
    }
}
