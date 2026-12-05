package com.tajchert.trefoil.ui.adaptive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.tajchert.trefoil.ui.platform.LocalDesktopWindowMetrics

/**
 * Maps a folding feature to a [Fold] in window dp. Bounds and window size are in px, relative to the window.
 * Returns null for features that do not span the window along the hinge or that lie (partly) outside it.
 */
internal fun foldOf(
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
    windowWidthPx: Int,
    windowHeightPx: Int,
    density: Float,
    vertical: Boolean,
    halfOpened: Boolean,
    separating: Boolean,
): Fold? {
    if (density <= 0f || windowWidthPx <= 0 || windowHeightPx <= 0) return null
    if (left < 0 || top < 0 || right > windowWidthPx || bottom > windowHeightPx || right < left || bottom < top) return null
    val spans = if (vertical) top == 0 && bottom == windowHeightPx else left == 0 && right == windowHeightPx
    if (!spans) return null
    val (start, end) = if (vertical) left to right else top to bottom
    return Fold(
        orientation = if (vertical) FoldOrientation.Vertical else FoldOrientation.Horizontal,
        start = start / density,
        end = end / density,
        separating = separating,
        halfOpened = halfOpened,
    )
}

/** Desktop window posture snapshot: wide window spec derived from [LocalDesktopWindowMetrics], never folded. */
@Immutable
internal data class WindowPosture(
    val windowSpec: WindowSpec,
    val fold: Fold? = null,
)

/** Reads [LocalDesktopWindowMetrics] and produces a non-folded desktop [WindowPosture]. */
@Composable
internal fun rememberWindowPosture(): WindowPosture {
    val metrics = LocalDesktopWindowMetrics.current
    return remember(metrics) {
        WindowPosture(
            windowSpec = WindowSpec(
                widthDp = metrics.widthDp.toFloat().coerceAtLeast(1f),
                heightDp = metrics.heightDp.toFloat().coerceAtLeast(1f),
                fold = null,
            ),
            fold = null,
        )
    }
}

/** The fold spanning the current window; always null on Desktop. Provided by [ProvideWindowFold]. */
internal val LocalFold = staticCompositionLocalOf<Fold?> { null }

/** Desktop root provider for [LocalFold]: provides null (no physical hinge on desktop windows). */
@Composable
internal fun ProvideWindowFold(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFold provides null, content = content)
}
