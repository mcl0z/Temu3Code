package com.tajchert.trefoil.ui.adaptive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.tajchert.trefoil.ui.LocalUnscaledDensity
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TfMotion
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.platform.platformFullScreenDialogProperties
import com.tajchert.trefoil.ui.rememberAnimationsOff
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.launch

/** Width of a modal side sheet on a flat window. */
internal const val SideSheetWidthDp = 360f

/**
 * Width of a modal side sheet in a window [windowWidthDp] wide. On a vertical fold that separates or is half-open the sheet takes
 * exactly the end-side screen half (LTR: right of the hinge, RTL: left of it) so it never straddles the hinge; otherwise it is
 * [desiredDp] wide, never wider than the window.
 */
internal fun sideSheetWidth(windowWidthDp: Float, fold: Fold?, rtl: Boolean, desiredDp: Float = SideSheetWidthDp): Float {
    if (fold != null && fold.orientation == FoldOrientation.Vertical && (fold.separating || fold.halfOpened)) {
        val half = if (rtl) fold.start else windowWidthDp - fold.end
        if (half > 0f) return minOf(half, windowWidthDp)
    }
    return minOf(desiredDp, windowWidthDp)
}

/**
 * A modal sheet on the end edge: its own window with a scrim, [SideSheetWidthDp] wide ([sideSheetWidth] on a fold), 28dp radius on the
 * two start corners. Slides in from the end edge unless animations are off. Dismisses on scrim tap, Back, Escape and the Close
 * button, which also takes the initial focus so keyboard and TalkBack users start inside the sheet. [title] is the pane title
 * TalkBack announces when it opens. [content] brings its own heading; the Close button sits over the top end corner.
 */
@Composable
internal fun TfModalSideSheet(onDismiss: () -> Unit, title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = Tf.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val window = windowSizeDp()
    val currentDensity = LocalDensity.current
    val unscaledDensity = LocalUnscaledDensity.current ?: currentDensity
    val zoomScale = if (currentDensity.density > 0f) unscaledDensity.density / currentDensity.density else 1f
    val scaledFold = LocalFold.current?.let { fold ->
        if (zoomScale == 1f) fold else fold.copy(start = fold.start * zoomScale, end = fold.end * zoomScale)
    }
    val width = sideSheetWidth(window.width.value * zoomScale, scaledFold, rtl).dp
    val panelWidthPx = with(currentDensity) { width.toPx() }
    val animationsOff = rememberAnimationsOff()
    val scope = rememberCoroutineScope()
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val progress = remember { Animatable(if (animationsOff) 1f else 0f) }
    var dismissing by remember { mutableStateOf(false) }
    var dismissToken by remember { mutableIntStateOf(0) }
    val exitSpring = remember { spring<Float>(dampingRatio = 0.94f, stiffness = 620f) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(animationsOff) {
        if (dismissing) return@LaunchedEffect
        if (animationsOff) {
            progress.snapTo(1f)
        } else {
            progress.animateTo(1f, TfMotion.TelegramSheetSpring)
        }
    }
    fun dismissAnimated() {
        if (dismissing) return
        dismissing = true
        val token = ++dismissToken
        if (animationsOff) {
            try {
                latestOnDismiss()
            } finally {
                if (token == dismissToken) dismissing = false
            }
            return
        }
        scope.launch {
            try {
                progress.animateTo(0f, exitSpring)
                if (token == dismissToken) {
                    latestOnDismiss()
                }
            } finally {
                if (token == dismissToken) dismissing = false
            }
        }
    }
    Dialog(onDismissRequest = ::dismissAnimated, properties = platformFullScreenDialogProperties()) {
        PlatformBackHandler(enabled = !dismissing, onBack = ::dismissAnimated)
        Box(
            Modifier.fillMaxSize()
                .drawBehind {
                    val alpha = progress.value.coerceIn(0f, 1f)
                    if (alpha > 0.001f) {
                        drawRect(c.scrim.copy(alpha = c.scrim.alpha * alpha))
                    }
                }
                // pointerInput, not clickable: a clickable merges the whole sheet into one accessibility node. Only taps outside
                // the sheet's own span dismiss; taps on the sheet are left to its content.
                .pointerInput(rtl, width) {
                    val sheetPx = width.toPx()
                    detectTapGestures { tap -> if (if (rtl) tap.x > sheetPx else tap.x < size.width - sheetPx) dismissAnimated() }
                }
                .onPreviewKeyEvent { if (it.key == Key.Escape && it.type == KeyEventType.KeyUp) { dismissAnimated(); true } else false },
        ) {
            Surface(
                modifier
                    .align(Alignment.CenterEnd)
                    .width(width)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val slideWidth = if (size.width > 0f) size.width else panelWidthPx
                        val sign = if (rtl) -1f else 1f
                        translationX = sign * (1f - progress.value) * slideWidth
                    }
                    .semantics { paneTitle = title; isTraversalGroup = true },
                shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp),
                color = c.sheet,
                contentColor = c.text,
                tonalElevation = 0.dp,
            ) {
                Box(Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Vertical + WindowInsetsSides.End))) {
                    content()
                    // TfIconButton hands its modifier to the button inside its tooltip box, so the alignment goes on a wrapper.
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp)) {
                        TfIconButton(icon = TfIcons.Close, label = tr("Close", "关闭"), onClick = ::dismissAnimated, modifier = Modifier.size(48.dp).focusRequester(focus))
                    }
                }
            }
        }
    }
}
