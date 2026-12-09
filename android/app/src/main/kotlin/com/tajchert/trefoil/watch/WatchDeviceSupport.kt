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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.delay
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
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    var hasFocus by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(windowFocused, focusEpoch, rotaryPaused, resumeTick) {
        if (windowFocused && !rotaryPaused) {
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
            delay(240L)
            if (!hasFocus && windowFocused && !rotaryPaused) {
                runCatching { focusRequester.requestFocus() }
            }
        }
    }

    this
        .onFocusChanged { hasFocus = it.isFocused }
        .pointerInput(rotaryPaused) {
            if (rotaryPaused) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (!hasFocus && event.changes.any { it.pressed }) {
                        runCatching { focusRequester.requestFocus() }
                    }
                }
            }
        }
        .onRotaryScrollEvent { event ->
            if (rotaryPaused) return@onRotaryScrollEvent false
            val delta = event.verticalScrollPixels
            val wasAtBottom = delta > 0f && !scrollableState.canScrollForward
            onRotaryDelta?.invoke(delta)
            // Synchronous dispatchRawDelta avoids per-tick coroutine scheduling jitter during heavy recompositions (e.g. file downloads).
            val consumed = scrollableState.dispatchRawDelta(delta)
            if (wasAtBottom || (delta > 0f && !scrollableState.canScrollForward && consumed <= 0.5f)) {
                onRotaryBottomEdge?.invoke()
            } else if (consumed == 0f && delta != 0f) {
                scope.launch {
                    scrollableState.scrollBy(delta)
                }
            }
            true
        }
        .focusRequester(focusRequester)
        .focusable()
}
