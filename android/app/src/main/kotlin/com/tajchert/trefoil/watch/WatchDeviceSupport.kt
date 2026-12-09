package com.tajchert.trefoil.watch

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import com.tajchert.trefoil.ui.settings.WatchUiMode
import com.tajchert.trefoil.ui.watch.LocalWatchRotaryBottomEdge
import com.tajchert.trefoil.ui.watch.LocalWatchRotaryDelta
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

/** Attaches native Wear OS rotary crown/bezel scrolling to any Compose [ScrollableState]. */
internal fun Modifier.androidWatchRotaryScroll(scrollableState: ScrollableState): Modifier = composed {
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val onRotaryDelta by rememberUpdatedState(LocalWatchRotaryDelta.current)
    val onRotaryBottomEdge by rememberUpdatedState(LocalWatchRotaryBottomEdge.current)
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    this
        .onRotaryScrollEvent { event ->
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
