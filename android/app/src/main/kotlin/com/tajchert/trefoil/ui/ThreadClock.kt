package com.tajchert.trefoil.ui

import androidx.compose.runtime.*
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/** A frozen wall clock for previews and screenshot tests; null (the default) reads real time. */
internal val LocalFixedClock = staticCompositionLocalOf<Long?> { null }

/** Detail routes stop clock work while backgrounded; returning immediately reads wall time. */
@Composable
internal fun rememberThreadWorkClock(ticking: Boolean): Long {
    LocalFixedClock.current?.let { return it }
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    PlatformForegroundEffect(ticking) {
        do {
            val now = System.currentTimeMillis()
            clock = now
            if (!ticking) awaitCancellation()
            delay(nextThreadClockDelay(now, true, emptyList()))
        } while (coroutineContext.isActive)
    }
    return clock
}
