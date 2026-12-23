package com.tajchert.trefoil.watch

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.Display
import android.view.Window
import kotlin.math.abs
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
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

internal const val WATCH_HIGH_REFRESH_THRESHOLD_HZ = 61f

internal enum class WatchRefreshMode {
    SystemDefault,
    HighRefresh,
    StandardSaver,
}

internal data class WatchDisplayMode(
    val modeId: Int,
    val physicalWidth: Int,
    val physicalHeight: Int,
    val refreshRate: Float,
    val alternativeRefreshRates: List<Float> = emptyList(),
)

internal data class WatchHighRefreshSpec(
    val maxRefreshRateHz: Float = 60f,
    val preferredModeId: Int = 0,
    val preferredRefreshRateHz: Float = 0f,
    val standardModeId: Int = 0,
    val standardRefreshRateHz: Float = 0f,
) {
    val supported: Boolean get() = maxRefreshRateHz > WATCH_HIGH_REFRESH_THRESHOLD_HZ
}

internal fun resolveWatchHighRefreshSpec(
    modes: List<WatchDisplayMode>,
    currentMode: WatchDisplayMode?,
): WatchHighRefreshSpec {
    if (currentMode == null) return WatchHighRefreshSpec()
    val sameResolution = modes.filter {
        it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight
    }.ifEmpty { listOf(currentMode) }
    val bestHighMode = sameResolution.maxByOrNull { it.refreshRate }
    val bestAltHz = currentMode.alternativeRefreshRates.maxOrNull() ?: 0f
    val maxHz = maxOf(currentMode.refreshRate, bestHighMode?.refreshRate ?: 0f, bestAltHz)
    if (maxHz <= WATCH_HIGH_REFRESH_THRESHOLD_HZ) {
        return WatchHighRefreshSpec(maxRefreshRateHz = maxHz.coerceAtLeast(60f))
    }
    val seamlessAltRates = currentMode.alternativeRefreshRates
    val isSeamlessMode: (WatchDisplayMode?) -> Boolean = { candidate ->
        candidate != null && (
            candidate.modeId == currentMode.modeId ||
                seamlessAltRates.any { abs(it - candidate.refreshRate) < 1f }
            )
    }
    // Only request a concrete Display.Mode id when it is proven seamless with the current mode;
    // otherwise rely on preferredRefreshRate alone so non-seamless watch panels never stall or flicker.
    val preferredModeId = if (bestHighMode != null &&
        bestHighMode.refreshRate > WATCH_HIGH_REFRESH_THRESHOLD_HZ &&
        isSeamlessMode(bestHighMode)
    ) {
        bestHighMode.modeId
    } else {
        0
    }
    val standardMode = sameResolution
        .filter { it.refreshRate <= WATCH_HIGH_REFRESH_THRESHOLD_HZ }
        .maxByOrNull { it.refreshRate }
    val standardAltHz = seamlessAltRates
        .filter { it <= WATCH_HIGH_REFRESH_THRESHOLD_HZ }
        .maxOrNull()
    val standardHz = standardMode?.refreshRate ?: standardAltHz ?: 60f
    val standardModeId = if (isSeamlessMode(standardMode)) standardMode?.modeId ?: 0 else 0
    return WatchHighRefreshSpec(
        maxRefreshRateHz = maxHz,
        preferredModeId = preferredModeId,
        preferredRefreshRateHz = maxHz,
        standardModeId = standardModeId,
        standardRefreshRateHz = standardHz,
    )
}

@Suppress("DEPRECATION")
internal fun queryWatchHighRefreshSpec(activity: Activity): WatchHighRefreshSpec = runCatching {
    val display: Display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        activity.display
    } else {
        activity.windowManager?.defaultDisplay
    } ?: return WatchHighRefreshSpec()
    fun Display.Mode.toWatchMode(): WatchDisplayMode = WatchDisplayMode(
        modeId = modeId,
        physicalWidth = physicalWidth,
        physicalHeight = physicalHeight,
        refreshRate = refreshRate,
        alternativeRefreshRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alternativeRefreshRates.toList()
        } else {
            emptyList()
        },
    )
    val current = display.mode?.toWatchMode()
    val supported = display.supportedModes?.map { it.toWatchMode() }.orEmpty()
    resolveWatchHighRefreshSpec(supported, current)
}.getOrDefault(WatchHighRefreshSpec())

internal fun applyWatchWindowRefreshRate(
    window: Window,
    spec: WatchHighRefreshSpec,
    mode: WatchRefreshMode,
) {
    runCatching {
        val targetModeId: Int
        val targetHz: Float
        when {
            !spec.supported || mode == WatchRefreshMode.SystemDefault -> {
                targetModeId = 0
                targetHz = 0f
            }
            mode == WatchRefreshMode.HighRefresh -> {
                targetModeId = spec.preferredModeId
                targetHz = spec.preferredRefreshRateHz
            }
            else -> {
                targetModeId = spec.standardModeId
                targetHz = spec.standardRefreshRateHz
            }
        }
        val lp = window.attributes
        if (lp.preferredDisplayModeId != targetModeId || abs(lp.preferredRefreshRate - targetHz) > 0.1f) {
            lp.preferredDisplayModeId = targetModeId
            lp.preferredRefreshRate = targetHz
            window.attributes = lp
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val standardSaver = mode == WatchRefreshMode.StandardSaver
            window.setFrameRateBoostOnTouchEnabled(!standardSaver)
            window.setFrameRatePowerSavingsBalanced(standardSaver)
        }
    }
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
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val hostView = LocalView.current
    val isEditingOrImeOpen: () -> Boolean = remember(density, imeInsets, hostView) {
        {
            imeInsets.getBottom(density) > 0 || runCatching {
                hostView.onCheckIsTextEditor() || hostView.findFocus()?.onCheckIsTextEditor() == true
            }.getOrDefault(false)
        }
    }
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
            if (!focusHolder[0] && currentWindowFocused && !currentRotaryPaused && !isEditingOrImeOpen()) {
                withFrameNanos { }
                if (!focusHolder[0] && currentWindowFocused && !currentRotaryPaused && !isEditingOrImeOpen()) {
                    runCatching { focusRequester.requestFocus() }
                }
                delay(240L)
                if (!focusHolder[0] && currentWindowFocused && !currentRotaryPaused && !isEditingOrImeOpen()) {
                    runCatching { focusRequester.requestFocus() }
                }
            }
        }
    }

    LaunchedEffect(windowFocused, focusEpoch, rotaryPaused) {
        if (!focusHolder[0] && windowFocused && !rotaryPaused && !isEditingOrImeOpen()) {
            withFrameNanos { }
            if (!focusHolder[0] && windowFocused && !rotaryPaused && !isEditingOrImeOpen()) {
                runCatching { focusRequester.requestFocus() }
            }
            delay(240L)
            if (!focusHolder[0] && windowFocused && !rotaryPaused && !isEditingOrImeOpen()) {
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
                    if (!currentRotaryPaused && !focusHolder[0] && !isEditingOrImeOpen() && event.changes.any { it.pressed && !it.isConsumed }) {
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
