package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import kotlin.math.roundToInt

// Keep the row's weight outside the moving text. Scale the measured line from its
// leading edge instead of centering it in the spare space or reshaping it each frame.
@Composable
internal fun Modifier.sharedTitle(shared: SharedTransitionScope, page: AnimatedVisibilityScope, key: Any): Modifier =
    with(shared) {
        this@sharedTitle.wrapContentWidth(Alignment.Start).sharedBounds(
            rememberSharedContentState(key), page,
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Fit, Alignment.CenterStart),
            boundsTransform = pageElementTravel,
            enter = fadeIn(tween(120, delayMillis = 90)),
            exit = fadeOut(tween(120, delayMillis = 90)),
        )
    }

private val RecedingPageShape = RoundedCornerShape(20.dp)

/** Read progress in the layer so dragging a drawer never remeasures the conversation. */
internal fun Modifier.recedingPage(
    horizontalShiftPx: Float = 0f,
    progress: () -> Float,
): Modifier = recedingPageLayer(horizontalShiftPx = horizontalShiftPx, enableClip = true, progress = progress)

private fun Modifier.recedingPageLayer(
    horizontalShiftPx: Float = 0f,
    enableClip: Boolean = true,
    progress: () -> Float,
): Modifier = graphicsLayer {
    val depth = progress().coerceIn(0f, 1f)
    scaleX = 1f - 0.06f * depth
    scaleY = scaleX
    translationX = horizontalShiftPx * depth
    translationY = minOf(size.height * 0.015f, 12.dp.toPx()) * depth
    cameraDistance = 24f * density
    rotationX = 1.4f * depth
    // Avoid per-frame dynamic blur shadows (expensive on Windows Skia).
    shadowElevation = 0f
    clip = enableClip && depth > 0.001f
    if (clip) shape = RecedingPageShape
}

/** Destinations hosted outside the thread list and conversation. */
internal enum class SecondaryRoute { Inbox, Usage, Machines, DevServers, Issues, Screens, Settings }

/** Top-level shell layout states switched inside [TrefoilApp]'s main content area. */
internal sealed interface ShellRoute {
    data object ThreadList : ShellRoute
    data object Conversation : ShellRoute
    data object Changes : ShellRoute
    data object TwoPane : ShellRoute
    data object IssuesTwoPane : ShellRoute
    data class Secondary(val route: SecondaryRoute) : ShellRoute
    data class SecondarySplit(val route: SecondaryRoute) : ShellRoute
}

/** Motion style chosen between two routes. */
internal enum class TransitionMotion { None, Push, Pop, Lateral }

internal enum class PageLayer { Stationary, Front, Behind }

/** Reversing a push must keep the same physical page on top, even when the target changes mid-slide. */
internal fun <T> pageLayer(from: T, to: T, page: T, motion: TransitionMotion): PageLayer = when {
    from == to || (page != from && page != to) -> PageLayer.Stationary
    motion == TransitionMotion.Push -> if (page == to) PageLayer.Front else PageLayer.Behind
    motion == TransitionMotion.Pop -> if (page == from) PageLayer.Front else PageLayer.Behind
    else -> PageLayer.Stationary
}

@Composable
internal fun AnimatedVisibilityScope.pageSurface(
    layer: PageLayer,
    sharedBackdrop: Boolean,
    background: Modifier = Modifier,
): Modifier {
    if (layer == PageLayer.Stationary || (sharedBackdrop && layer == PageLayer.Front)) return background
    val isDesktop = LocalDesktopWindowChrome.current != null
    val visibility = transition.animateFloat(
        transitionSpec = { TelegramSettleSpring },
        label = "pageVisibility",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    if (transition.currentState == transition.targetState && !transition.isRunning) return background
    return remember(layer, visibility, sharedBackdrop, background, isDesktop) {
        // Both directions use the same mapping. Reversing never inverts the shadow opacity.
        val covered = { (1f - visibility.value).coerceIn(0f, 1f) }
        if (layer == PageLayer.Front) {
            Modifier.then(background).telegramLeadingEdgeShadow { (covered() * 5f).coerceAtMost(1f) }
        } else {
            val surface = Modifier.recedingPageLayer(enableClip = !isDesktop, progress = covered).then(background)
            if (sharedBackdrop) surface else surface.telegramParallaxScrim(covered)
        }
    }
}

// Material 3 emphasized decelerate / accelerate curves for responsive start and silkier settle.
internal val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
internal val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

// Telegram-grade single-clock deceleration curve, critically damped slide spring, and parallax tuning.
internal val TelegramDecelerate = CubicBezierEasing(0.199194729f, 0.010644531f, 0.27920937f, 0.9102539f)
private const val TITLE_TRAVEL_MS = 300
internal val pageElementTravel = BoundsTransform { _, _ -> tween(TITLE_TRAVEL_MS, easing = TelegramDecelerate) }

internal fun isThreadListSlide(from: ShellRoute, to: ShellRoute): Boolean =
    (from == ShellRoute.ThreadList && to == ShellRoute.Conversation) ||
        (from == ShellRoute.Conversation && to == ShellRoute.ThreadList)

/**
 * The home list, parent conversation and child conversation all fill their viewport. Move their recorded layers on the
 * shared title clock instead of placing two lazy lists on every slide frame. The back page
 * retains its depth, without an animated clip, perspective transform or full-screen scrim.
 */
@Composable
internal fun AnimatedVisibilityScope.threadSlideVisibility(): State<Float> = transition.animateFloat(
    transitionSpec = { tween(TITLE_TRAVEL_MS, easing = TelegramDecelerate) },
    label = "threadListSlide",
) { if (it == EnterExitState.Visible) 1f else 0f }

@Composable
internal fun AnimatedVisibilityScope.threadPageSlide(
    front: Boolean,
    sharedBackdrop: Boolean,
    background: Modifier,
    visibility: State<Float> = threadSlideVisibility(),
): Modifier {
    if (transition.currentState == transition.targetState && !transition.isRunning) return background
    val opacity = if (sharedBackdrop) transition.animateFloat(
        transitionSpec = {
            if (targetState == EnterExitState.Visible) {
                tween(BACKDROP_FADE_IN_MS, delayMillis = BACKDROP_FADE_IN_DELAY_MS, easing = TelegramDecelerate)
            } else tween(BACKDROP_FADE_OUT_MS, easing = EmphasizedAccelerate)
        },
        label = "threadListOpacity",
    ) { if (it == EnterExitState.Visible) 1f else 0f } else null
    return remember(front, sharedBackdrop, visibility, background, opacity) {
        Modifier.graphicsLayer {
            val hidden = (1f - visibility.value).coerceIn(0f, 1f)
            if (front) {
                translationX = size.width * hidden * (if (sharedBackdrop) BACKDROP_PUSH_SLIDE_IN_FRACTION else 1f)
            } else {
                translationX = -size.width * hidden * (if (sharedBackdrop) BACKDROP_PUSH_SLIDE_OUT_FRACTION else TelegramParallaxFraction)
                scaleX = 1f - 0.04f * hidden
                scaleY = scaleX
                translationY = minOf(size.height * 0.012f, 8.dp.toPx()) * hidden
            }
            alpha = opacity?.value ?: 1f
        }.then(background)
    }
}

internal val TelegramSlideSpring: SpringSpec<IntOffset> = spring(
    dampingRatio = 0.96f,
    stiffness = 540f,
    visibilityThreshold = IntOffset.VisibilityThreshold,
)
internal val TelegramSettleSpring: SpringSpec<Float> = spring(dampingRatio = 0.96f, stiffness = 540f)
internal val TelegramParallaxFraction = 0.28f
internal const val TELEGRAM_TRANSITION_MS = 235

private const val LATERAL_FADE_IN_MS = 150
private const val LATERAL_FADE_IN_DELAY_MS = 50
private const val LATERAL_FADE_OUT_MS = 80
private const val TAB_FADE_IN_MS = 170
private const val TAB_FADE_OUT_MS = 95
private const val SIDE_PANEL_EXPAND_MS = 220
private const val SIDE_PANEL_SHRINK_MS = 190
private const val TELEGRAM_SHADOW_MAX_ALPHA = 0.18f
private const val TELEGRAM_SCRIM_MAX_ALPHA = 0.16f
private val TelegramLeadingShadowWidth = 12.dp

/** Stable identity of the conversation pane so streaming content updates never retrigger thread transitions. */
internal data class ConversationRouteKey(
    val environmentId: String?,
    val threadId: String?,
    val draftKey: String?,
)

/** Classifies direction when switching threads inside the conversation pane (parent -> child pushes, child -> parent pops). */
internal fun threadTransitionMotion(
    from: ConversationRouteKey,
    to: ConversationRouteKey,
    parentOf: (String) -> String?,
    pushedChild: Pair<String, String>? = null,
): TransitionMotion {
    if (from == to || from.environmentId != to.environmentId) return TransitionMotion.None
    if (from.draftKey != null || to.draftKey != null || from.threadId == null || to.threadId == null) return TransitionMotion.None
    val fromParent = parentOf(from.threadId)
    val toParent = parentOf(to.threadId)
    return when {
        toParent == from.threadId || pushedChild == (from.threadId to to.threadId) -> TransitionMotion.Push
        fromParent == to.threadId -> TransitionMotion.Pop
        fromParent != null && fromParent == toParent -> TransitionMotion.Lateral
        else -> TransitionMotion.None
    }
}

internal fun isSecondaryHosted(
    showInbox: Boolean,
    showUsage: Boolean,
    machines: Boolean,
    browserHosted: Boolean,
    showPorts: Boolean,
    portsAvailable: Boolean,
    showScreens: Boolean,
    showIssues: Boolean,
): Boolean = showInbox || showUsage || machines || browserHosted || (showPorts && portsAvailable) || showScreens || showIssues

internal fun isFullscreenScreenViewer(
    showScreens: Boolean,
    screenFullscreen: Boolean,
    showInbox: Boolean,
    showUsage: Boolean,
    machines: Boolean,
    browserHosted: Boolean,
    showPorts: Boolean,
    portsAvailable: Boolean,
): Boolean = showScreens && screenFullscreen && !showInbox && !showUsage && !machines && !browserHosted && !(showPorts && portsAvailable)

/** Resolves which secondary destination is active, matching the priority order in [TrefoilApp]. */
internal fun resolveSecondaryRoute(
    showUsage: Boolean,
    machines: Boolean,
    showDevServers: Boolean,
    showIssues: Boolean,
    showScreens: Boolean,
    showSettings: Boolean = false,
    showInbox: Boolean = false,
): SecondaryRoute? = when {
    showSettings -> SecondaryRoute.Settings
    showInbox -> SecondaryRoute.Inbox
    showUsage -> SecondaryRoute.Usage
    machines -> SecondaryRoute.Machines
    showDevServers -> SecondaryRoute.DevServers
    showIssues -> SecondaryRoute.Issues
    showScreens -> SecondaryRoute.Screens
    else -> null
}

/** Resolves the top-level shell route for [TrefoilApp]'s content slot. */
internal fun resolveShellRoute(
    issuesTwoPane: Boolean,
    secondaryRoute: SecondaryRoute?,
    split: Boolean,
    fullscreenViewer: Boolean,
    changesRoute: Boolean,
    twoPane: Boolean,
    showConversation: Boolean,
): ShellRoute = when {
    issuesTwoPane -> ShellRoute.IssuesTwoPane
    secondaryRoute != null && split && !fullscreenViewer -> ShellRoute.SecondarySplit(secondaryRoute)
    secondaryRoute != null -> ShellRoute.Secondary(secondaryRoute)
    changesRoute -> ShellRoute.Changes
    twoPane -> ShellRoute.TwoPane
    showConversation -> ShellRoute.Conversation
    else -> ShellRoute.ThreadList
}

private fun ShellRoute.secondaryRouteOrNull(): SecondaryRoute? = when (this) {
    is ShellRoute.Secondary -> route
    is ShellRoute.SecondarySplit -> route
    else -> null
}

private fun SecondaryRoute.isMovableSurface(): Boolean =
    this == SecondaryRoute.Screens || this == SecondaryRoute.DevServers

/**
 * True when [from] and [to] can both mount the same [rememberMovableSurface] (`devServersSurface` or `screensSurface`).
 * Those transitions must swap instantaneously without overlapping frames so Compose transfers the WebView/viewer cleanly.
 */
internal fun sharesMovableSurface(from: ShellRoute, to: ShellRoute): Boolean {
    if (from == to) return false
    val fromSecondary = from.secondaryRouteOrNull()
    val toSecondary = to.secondaryRouteOrNull()
    if (fromSecondary != null && fromSecondary == toSecondary && fromSecondary.isMovableSurface()) return true
    if (from == ShellRoute.TwoPane && toSecondary?.isMovableSurface() == true) return true
    if (to == ShellRoute.TwoPane && fromSecondary?.isMovableSurface() == true) return true
    return false
}

/** Classifies the transition direction between two shell routes. */
internal fun shellTransitionMotion(from: ShellRoute, to: ShellRoute, besideRail: Boolean): TransitionMotion {
    if (from == to || sharesMovableSurface(from, to)) return TransitionMotion.None
    // Hierarchical push/pop inside the phone thread flow.
    if (from == ShellRoute.ThreadList && (to == ShellRoute.Conversation || to == ShellRoute.Changes)) return TransitionMotion.Push
    if ((from == ShellRoute.Conversation || from == ShellRoute.Changes) && to == ShellRoute.ThreadList) return TransitionMotion.Pop
    if (from == ShellRoute.Conversation && to == ShellRoute.Changes) return TransitionMotion.Push
    if (from == ShellRoute.Changes && to == ShellRoute.Conversation) return TransitionMotion.Pop
    // Without a navigation rail, entering a secondary screen from Threads feels like a push; returning feels like a pop.
    if (!besideRail) {
        val fromThreads = from == ShellRoute.ThreadList || from == ShellRoute.Conversation
        val toThreads = to == ShellRoute.ThreadList || to == ShellRoute.Conversation
        if (fromThreads && to.secondaryRouteOrNull() != null) return TransitionMotion.Push
        if (from.secondaryRouteOrNull() != null && toThreads) return TransitionMotion.Pop
    }
    return TransitionMotion.Lateral
}

/** Hierarchical depth of a shell route so pushed pages always paint above their parent during transitions. */
internal fun shellRouteDepth(route: ShellRoute): Float = when (route) {
    ShellRoute.ThreadList, ShellRoute.TwoPane, ShellRoute.IssuesTwoPane -> 0f
    ShellRoute.Conversation -> 1f
    is ShellRoute.Secondary, is ShellRoute.SecondarySplit -> 2f
    ShellRoute.Changes -> 3f
}

private fun telegramSlideSpec(interactive: Boolean): FiniteAnimationSpec<IntOffset> =
    if (interactive) {
        tween(durationMillis = TELEGRAM_TRANSITION_MS, easing = LinearEasing)
    } else {
        TelegramSlideSpring
    }

/** Builds the Compose [ContentTransform] for [motion], collapsing to an instant swap when [animationsOff] is true. */
internal fun contentTransformFor(
    motion: TransitionMotion,
    animationsOff: Boolean,
    sharedBackdrop: Boolean = false,
): ContentTransform =
    contentTransformFor(
        motion = motion,
        animationsOff = animationsOff,
        interactive = false,
        targetZIndexOverride = null,
        sharedBackdrop = sharedBackdrop,
    )

private const val BACKDROP_PUSH_SLIDE_IN_FRACTION = 0.18f
private const val BACKDROP_PUSH_SLIDE_OUT_FRACTION = 0.14f
private const val BACKDROP_FADE_OUT_MS = 110
private const val BACKDROP_FADE_IN_MS = 190
private const val BACKDROP_FADE_IN_DELAY_MS = 45

/**
 * Single-clock Telegram parallax [ContentTransform].
 * When [sharedBackdrop] is true (custom wallpaper mode where routes render over a single stationary
 * root backdrop with transparent `screenBg`), switches to a clean Shared-Axis-X slide + staggered
 * crossfade so the wallpaper never flashes dark under an opaque cover and overlapping text never ghosts.
 * When [interactive] is true (gesture-driven `SeekableTransitionState.seekTo`), uses a linear track so the
 * top page and `-28%` parallax background track the finger 1:1, while release animations apply Telegram damping.
 */
internal fun contentTransformFor(
    motion: TransitionMotion,
    animationsOff: Boolean,
    interactive: Boolean,
    targetZIndexOverride: Float? = null,
    sharedBackdrop: Boolean = false,
): ContentTransform {
    if (animationsOff || motion == TransitionMotion.None) {
        return ContentTransform(EnterTransition.None, ExitTransition.None, targetContentZIndex = targetZIndexOverride ?: 0f, sizeTransform = null)
    }
    val slideSpec = telegramSlideSpec(interactive)
    if (sharedBackdrop) {
        return when (motion) {
            TransitionMotion.None -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
            TransitionMotion.Push -> ContentTransform(
                targetContentEnter = slideInHorizontally(slideSpec) { (it * BACKDROP_PUSH_SLIDE_IN_FRACTION).roundToInt() } +
                    fadeIn(tween(BACKDROP_FADE_IN_MS, delayMillis = BACKDROP_FADE_IN_DELAY_MS, easing = TelegramDecelerate)),
                initialContentExit = slideOutHorizontally(slideSpec) { -(it * BACKDROP_PUSH_SLIDE_OUT_FRACTION).roundToInt() } +
                    fadeOut(tween(BACKDROP_FADE_OUT_MS, easing = EmphasizedAccelerate)),
                targetContentZIndex = targetZIndexOverride ?: 1f,
                sizeTransform = null,
            )
            TransitionMotion.Pop -> ContentTransform(
                targetContentEnter = slideInHorizontally(slideSpec) { -(it * BACKDROP_PUSH_SLIDE_OUT_FRACTION).roundToInt() } +
                    fadeIn(tween(BACKDROP_FADE_IN_MS, delayMillis = BACKDROP_FADE_IN_DELAY_MS, easing = TelegramDecelerate)),
                initialContentExit = slideOutHorizontally(slideSpec) { (it * BACKDROP_PUSH_SLIDE_IN_FRACTION).roundToInt() } +
                    fadeOut(tween(BACKDROP_FADE_OUT_MS, easing = EmphasizedAccelerate)),
                targetContentZIndex = targetZIndexOverride ?: 0f,
                sizeTransform = null,
            )
            TransitionMotion.Lateral -> ContentTransform(
                targetContentEnter = fadeIn(tween(LATERAL_FADE_IN_MS, delayMillis = LATERAL_FADE_IN_DELAY_MS, easing = TelegramDecelerate)) +
                    scaleIn(TfMotion.RevealSpring, initialScale = 0.975f),
                initialContentExit = fadeOut(tween(LATERAL_FADE_OUT_MS, easing = EmphasizedAccelerate)),
                targetContentZIndex = targetZIndexOverride ?: 0f,
                sizeTransform = null,
            )
        }
    }
    return when (motion) {
        TransitionMotion.None -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
        TransitionMotion.Push -> ContentTransform(
            targetContentEnter = slideInHorizontally(slideSpec) { it },
            initialContentExit = slideOutHorizontally(slideSpec) { -(it * TelegramParallaxFraction).roundToInt() },
            targetContentZIndex = targetZIndexOverride ?: 1f,
            sizeTransform = null,
        )
        TransitionMotion.Pop -> ContentTransform(
            targetContentEnter = slideInHorizontally(slideSpec) { -(it * TelegramParallaxFraction).roundToInt() },
            initialContentExit = slideOutHorizontally(slideSpec) { it },
            targetContentZIndex = targetZIndexOverride ?: 0f,
            sizeTransform = null,
        )
        TransitionMotion.Lateral -> ContentTransform(
            targetContentEnter = fadeIn(tween(LATERAL_FADE_IN_MS, delayMillis = LATERAL_FADE_IN_DELAY_MS, easing = TelegramDecelerate)) +
                scaleIn(TfMotion.RevealSpring, initialScale = 0.975f),
            initialContentExit = fadeOut(tween(LATERAL_FADE_OUT_MS, easing = EmphasizedAccelerate)),
            targetContentZIndex = targetZIndexOverride ?: 0f,
            sizeTransform = null,
        )
    }
}

/** Lightweight crossfade with spring lift for switching tabs inside the docked side panel. */
internal fun sidePanelTabTransform(animationsOff: Boolean): ContentTransform {
    if (animationsOff) return EnterTransition.None togetherWith ExitTransition.None
    return ContentTransform(
        targetContentEnter = fadeIn(tween(TAB_FADE_IN_MS, easing = TelegramDecelerate)) +
            scaleIn(TfMotion.RevealSpring, initialScale = 0.985f) +
            slideInVertically(TfMotion.SpatialIntOffsetSpring) { (it / 48).coerceIn(0, 10) },
        initialContentExit = fadeOut(tween(TAB_FADE_OUT_MS, easing = EmphasizedAccelerate)),
        sizeTransform = null,
    )
}

/** Push and pop use [threadPageSlide] for movement. AnimatedContent only orders the surfaces. */
internal fun threadTransitionTransform(
    motion: TransitionMotion,
    animationsOff: Boolean,
): ContentTransform {
    if (!animationsOff && motion == TransitionMotion.Lateral) {
        return ContentTransform(
            targetContentEnter = fadeIn(tween(TAB_FADE_IN_MS, easing = TelegramDecelerate)),
            initialContentExit = fadeOut(tween(TAB_FADE_OUT_MS, easing = EmphasizedAccelerate)),
            sizeTransform = null,
        )
    }
    return ContentTransform(
        EnterTransition.None,
        ExitTransition.None,
        targetContentZIndex = if (!animationsOff && motion == TransitionMotion.Push) 1f else 0f,
        sizeTransform = null,
    )
}

/** Horizontal reveal when docking the right-hand side panel beside the conversation. */
internal fun sidePanelExpandEnter(animationsOff: Boolean): EnterTransition =
    if (animationsOff) EnterTransition.None
    else expandHorizontally(TfMotion.SpatialIntSizeSpring, expandFrom = Alignment.Start) +
        fadeIn(tween(SIDE_PANEL_EXPAND_MS, easing = TelegramDecelerate))

/** Horizontal collapse when closing the right-hand side panel. */
internal fun sidePanelShrinkExit(animationsOff: Boolean): ExitTransition =
    if (animationsOff) ExitTransition.None
    else shrinkHorizontally(tween(SIDE_PANEL_SHRINK_MS, easing = EmphasizedAccelerate), shrinkTowards = Alignment.Start) +
        fadeOut(tween(160, easing = EmphasizedAccelerate))

/**
 * Pure draw-phase soft left-edge drop shadow cast by the sliding top page onto the parallax page underneath.
 * Zero extra layout nodes and skips drawing completely when [alpha] is effectively 0.
 */
internal fun Modifier.telegramLeadingEdgeShadow(alpha: Float): Modifier {
    val clamped = alpha.coerceIn(0f, 1f)
    if (clamped <= 0.001f) return this
    return telegramLeadingEdgeShadow { clamped }
}

private val TelegramShadowColors = listOf(Color.Transparent, Color.Black)

/** Draw-phase variant reading dynamic transition progress without triggering composition or per-frame allocations. */
internal fun Modifier.telegramLeadingEdgeShadow(alphaProvider: () -> Float): Modifier =
    this.drawWithCache {
        val shadowWidth = TelegramLeadingShadowWidth.toPx()
        val brush = Brush.horizontalGradient(
            colors = TelegramShadowColors,
            startX = -shadowWidth,
            endX = 0f,
        )
        onDrawWithContent {
            drawContent()
            val clamped = alphaProvider().coerceIn(0f, 1f)
            if (clamped > 0.001f) {
                drawRect(
                    brush = brush,
                    topLeft = Offset(-shadowWidth, 0f),
                    size = Size(shadowWidth, size.height),
                    alpha = TELEGRAM_SHADOW_MAX_ALPHA * clamped,
                )
            }
        }
    }

/**
 * Pure draw-phase dimming scrim painted over the parallax background page (opaque page stays alpha = 1f,
 * avoiding double-overdraw bleed-through). Skips drawing completely when [alpha] is effectively 0.
 */
internal fun Modifier.telegramParallaxScrim(alpha: Float): Modifier {
    val clamped = alpha.coerceIn(0f, 1f)
    if (clamped <= 0.001f) return this
    return telegramParallaxScrim { clamped }
}

/** Draw-phase variant reading dynamic transition progress without triggering composition. */
internal fun Modifier.telegramParallaxScrim(alphaProvider: () -> Float): Modifier =
    this.drawWithContent {
        drawContent()
        val clamped = alphaProvider().coerceIn(0f, 1f)
        if (clamped > 0.001f) {
            drawRect(color = Color.Black.copy(alpha = TELEGRAM_SCRIM_MAX_ALPHA * clamped))
        }
    }
