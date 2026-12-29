package com.tajchert.trefoil.ui

import androidx.compose.runtime.*
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import com.tajchert.trefoil.ui.platform.platformElapsedRealtime
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/** A frozen wall clock for previews and screenshot tests; null (the default) reads real time. */
internal val LocalFixedClock = staticCompositionLocalOf<Long?> { null }

/**
 * If the server clock is ahead, count from the first local observation of this run. Retain only
 * those exceptional starts across route changes, including after wall time catches up. Keep this
 * estimate display-only: completed durations and message order must still use server timestamps.
 */
internal class LiveWorkStarts {
    private data class Key(val environmentId: String?, val threadId: String?, val runId: String?, val fallback: Long?)
    private val observed = object : LinkedHashMap<Key, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Long>?): Boolean = size > 256
    }

    @Synchronized
    fun localStart(environmentId: String?, threadId: String?, runId: String?, startedAt: Long, now: Long): Long {
        if (startedAt <= now && observed.isEmpty()) return startedAt
        val key = Key(environmentId, threadId, runId, if (runId == null) startedAt else null)
        observed[key]?.let { return it }
        if (startedAt <= now) return startedAt
        observed[key] = now
        return now
    }
}

internal val liveWorkStarts = LiveWorkStarts()

@Composable
internal fun rememberLiveWorkStart(environmentId: String?, threadId: String?, runId: String?, startedAt: Long?): Long? {
    if (startedAt == null || LocalFixedClock.current != null) return startedAt
    return remember(environmentId, threadId, runId, startedAt) {
        liveWorkStarts.localStart(environmentId, threadId, runId, startedAt, System.currentTimeMillis())
    }
}

/** Live work ticks on elapsed seconds, independent of wall-clock adjustments and subsecond start time. */
@Composable
internal fun rememberThreadWorkClock(ticking: Boolean, startedAt: Long? = null): Long {
    LocalFixedClock.current?.let { return it }
    val offset = remember(startedAt) {
        startedAt?.let { maxOf(it, System.currentTimeMillis()) - platformElapsedRealtime() }
    }
    fun readClock() = if (offset != null) offset + platformElapsedRealtime() else System.currentTimeMillis()
    var clock by remember(ticking, startedAt) { mutableLongStateOf(readClock()) }
    PlatformForegroundEffect(ticking, startedAt) {
        do {
            val now = readClock()
            clock = now
            if (!ticking) awaitCancellation()
            delay(nextThreadClockDelay(now - (startedAt ?: 0L), true, emptyList()))
        } while (coroutineContext.isActive)
    }
    return clock
}

@Composable
internal fun rememberThreadStatusClock(thread: ThreadSummary): Long {
    val anchor = remember(thread) {
        when (threadIndicator(thread).kind) {
            "working" -> threadWorkStartedAtMillis(thread)
            "waiting" -> validThreadInstant(thread.latestRunCompletedAt)
            else -> null
        }
    } ?: return 0L
    return rememberThreadWorkClock(true, anchor)
}
