package com.tajchert.trefoil.ui

import androidx.compose.runtime.compositionLocalOf

/**
 * Known conversation pane width (in dp) supplied by the outer adaptive shell so [Conversation]
 * can compute its responsive layout in a plain `Box` without forcing a nested `BoxWithConstraints`
 * subcomposition on the very first transition frame. `Float.NaN` falls back to `BoxWithConstraints`.
 */
internal val LocalKnownConversationWidthDp = compositionLocalOf { Float.NaN }
