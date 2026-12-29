package com.tajchert.trefoil.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier

/**
 * Immersive frameless / hiddenInset desktop window integration contract (modeled after official T3 Code Desktop).
 * Provided by `:desktop` (`Main.kt`) and enriched with navigation history in `TrefoilApp.kt`.
 * Null on Android phones, tablets, foldables, Wear OS, and Android Robolectric shell tests.
 */
@Immutable
data class DesktopWindowChrome(
    val isMacOs: Boolean = false,
    val isWindows: Boolean = false,
    val isFullscreen: Boolean = false,
    val isMaximized: Boolean = false,
    /** Horizontal safe inset (in dp) reserved for macOS traffic lights when not fullscreen (~76dp on macOS, 0dp elsewhere). */
    val trafficLightInsetDp: Float = 0f,
    /** Height of the integrated desktop titlebar strip in dp. */
    val titleBarHeightDp: Float = 38f,
    /** Prefer official T3 Code single-sidebar + compact footer layout instead of the 80dp Android tablet NavigationRail. */
    val unifiedSingleSidebar: Boolean = true,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val onGoBack: (() -> Unit)? = null,
    val onGoForward: (() -> Unit)? = null,
    val onMinimizeWindow: (() -> Unit)? = null,
    val onToggleMaximizeWindow: (() -> Unit)? = null,
    val onCloseWindow: (() -> Unit)? = null,
    /** Modifier transformer applied to drag regions of the integrated top titlebar (move on drag, maximize/restore on double-click). */
    val titleBarDragModifier: (Modifier) -> Modifier = { it },
    /** Persisted left sidebar width in dp (null uses policy default). */
    val persistedLeftSidebarWidthDp: Float? = null,
    val onPersistLeftSidebarWidthDp: ((Float) -> Unit)? = null,
    /** Persisted right side-panel width in dp (null uses policy default). */
    val persistedRightPanelWidthDp: Float? = null,
    val onPersistRightPanelWidthDp: ((Float) -> Unit)? = null,
    val renderDiagnostics: (@Composable () -> Unit)? = null,
)

// History and pane widths change while the window is in use. Only chrome readers
// need to recompose when that happens, not the entire chat and settings tree.
val LocalDesktopWindowChrome = compositionLocalOf<DesktopWindowChrome?> { null }
