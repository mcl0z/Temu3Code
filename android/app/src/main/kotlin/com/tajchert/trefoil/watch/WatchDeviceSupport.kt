package com.tajchert.trefoil.watch

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tajchert.trefoil.ui.settings.WatchUiMode
import com.tajchert.trefoil.ui.watch.LocalWatchRotaryBottomEdge
import com.tajchert.trefoil.ui.watch.LocalWatchRotaryDelta
import com.tajchert.trefoil.ui.watch.LocalWatchRotaryFocusEpoch
import com.tajchert.trefoil.ui.watch.LocalWatchRotaryPaused
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

internal fun isWatchHardware(context: Context): Boolean {
    val pm = context.packageManager
    if (pm.hasSystemFeature(PackageManager.FEATURE_WATCH)) return true
    val config = context.resources.configuration
    val uiModeType = config.uiMode and Configuration.UI_MODE_TYPE_MASK
    if (uiModeType == Configuration.UI_MODE_TYPE_WATCH) return true
    val smallestDp = config.smallestScreenWidthDp
    return smallestDp in 1..255
}

internal fun isRoundWatchScreen(context: Context): Boolean =
    context.resources.configuration.isScreenRound

internal fun shouldUseWatchUi(context: Context, mode: WatchUiMode): Boolean = when (mode) {
    WatchUiMode.Watch -> true
    WatchUiMode.Standard -> false
    WatchUiMode.Auto -> isWatchHardware(context)
}

internal object WatchRotaryBridge {
    fun ScrollableState.rotaryModifier(): Modifier = Modifier.androidWatchRotaryScroll(this)
}

/**
 * Attaches native Wear OS rotary crown/bezel scrolling to any Compose [ScrollableState],
 * automatically reclaiming focus after returning from another app, screen wake, route pop,
 * or full-screen overlay dismissal.
 */
internal fun Modifier.androidWatchRotaryScroll(scrollableState: ScrollableState): Modifier = composed {
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val onRotaryDelta by rememberUpdatedState(LocalWatchRotaryDelta.current)
    val onRotaryBottomEdge by rememberUpdatedState(LocalWatchRotaryBottomEdge.current)
    val focusEpoch = LocalWatchRotaryFocusEpoch.current
    val rotaryPaused = LocalWatchRotaryPaused.current
    val currentRotaryPaused by rememberUpdatedState(rotaryPaused)
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val currentWindowFocused by rememberUpdatedState(windowFocused)
    val lifecycleOwner = LocalLifecycleOwner.current
    // Plain mutable ref & buffered signal avoid recomposing the host list on focus or resume events.
    val focusHolder = remember { BooleanArray(1) }
    val resumeSignals = remember {
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeSignals.tryEmit(Unit)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(focusRequester) {
        resumeSignals.collect {
            if (!focusHolder[0] && currentWindowFocused && !currentRotaryPaused) {
                withFrameNanos { }
                if (!focusHolder[0] && currentWindowFocused && !currentRotaryPaused) {
                    runCatching { focusRequester.requestFocus() }
                }
                delay(240L)
                if (!focusHolder[0] && currentWindowFocused && !currentRotaryPaused) {
                    runCatching { focusRequester.requestFocus() }
                }
            }
        }
    }

    LaunchedEffect(windowFocused, focusEpoch, rotaryPaused) {
        if (!focusHolder[0] && windowFocused && !rotaryPaused) {
            withFrameNanos { }
            if (!focusHolder[0] && windowFocused && !rotaryPaused) {
                runCatching { focusRequester.requestFocus() }
            }
            delay(240L)
            if (!focusHolder[0] && windowFocused && !rotaryPaused) {
                runCatching { focusRequester.requestFocus() }
            }
        }
    }

    this
        .onFocusChanged { focusHolder[0] = it.hasFocus }
        .pointerInput(focusRequester) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    if (!currentRotaryPaused && !focusHolder[0] && event.changes.any { it.pressed && !it.isConsumed }) {
                        runCatching { focusRequester.requestFocus() }
                    }
                }
            }
        }
        .onRotaryScrollEvent { event ->
            if (currentRotaryPaused) return@onRotaryScrollEvent false
            val delta = event.verticalScrollPixels
            val canScrollInDirection = if (delta > 0f) scrollableState.canScrollForward else scrollableState.canScrollBackward
            val wasAtBottom = delta > 0f && !scrollableState.canScrollForward
            // Synchronous dispatchRawDelta avoids per-tick coroutine scheduling jitter during heavy recompositions (e.g. file downloads).
            val consumed = scrollableState.dispatchRawDelta(delta)
            onRotaryDelta?.invoke(delta)
            if (wasAtBottom || (delta > 0f && !scrollableState.canScrollForward && consumed <= 0.5f)) {
                onRotaryBottomEdge?.invoke()
            } else if (consumed == 0f && delta != 0f && canScrollInDirection) {
                scope.launch {
                    scrollableState.scrollBy(delta)
                }
            }
            true
        }
        .focusRequester(focusRequester)
        .focusable()
}
