package com.tajchert.trefoil.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Alignment
import kotlin.math.roundToInt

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

// Material 3 emphasized decelerate / accelerate curves for responsive start and silkier settle.
internal val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
internal val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

private const val PUSH_DURATION_MS = 260
private const val POP_DURATION_MS = 240
private const val LATERAL_FADE_IN_MS = 200
private const val LATERAL_FADE_IN_DELAY_MS = 24
private const val LATERAL_SCALE_IN_MS = 230
private const val LATERAL_FADE_OUT_MS = 110
private const val TAB_FADE_IN_MS = 170
private const val TAB_FADE_OUT_MS = 95
private const val THREAD_SLIDE_DURATION_MS = 230
private const val THREAD_SLIDE_PARALLAX_FRACTION = 0.22f
private const val SIDE_PANEL_EXPAND_MS = 220
private const val SIDE_PANEL_SHRINK_MS = 190
private const val BACKGROUND_SLIDE_FRACTION = 0.20f
private const val BACKGROUND_DIM_ALPHA = 0.78f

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

/** Builds the Compose [ContentTransform] for [motion], collapsing to an instant swap when [animationsOff] is true. */
internal fun contentTransformFor(motion: TransitionMotion, animationsOff: Boolean): ContentTransform {
    if (animationsOff || motion == TransitionMotion.None) {
        return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    }
    return when (motion) {
        TransitionMotion.None -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
        TransitionMotion.Push -> ContentTransform(
            targetContentEnter = slideInHorizontally(TfMotion.SpatialIntOffsetSpring) { it },
            initialContentExit = slideOutHorizontally(TfMotion.SpatialIntOffsetSpring) { -(it * BACKGROUND_SLIDE_FRACTION).roundToInt() } +
                scaleOut(TfMotion.DepthScaleSpring, targetScale = 0.97f) +
                fadeOut(tween(PUSH_DURATION_MS, easing = EmphasizedDecelerate), targetAlpha = BACKGROUND_DIM_ALPHA),
            targetContentZIndex = 1f,
            sizeTransform = null,
        )
        TransitionMotion.Pop -> ContentTransform(
            targetContentEnter = slideInHorizontally(TfMotion.SpatialIntOffsetSpring) { -(it * BACKGROUND_SLIDE_FRACTION).roundToInt() } +
                scaleIn(TfMotion.DepthScaleSpring, initialScale = 0.97f) +
                fadeIn(tween(POP_DURATION_MS, easing = EmphasizedDecelerate), initialAlpha = BACKGROUND_DIM_ALPHA),
            initialContentExit = slideOutHorizontally(TfMotion.SpatialIntOffsetSpring) { it },
            targetContentZIndex = -1f,
            sizeTransform = null,
        )
        TransitionMotion.Lateral -> ContentTransform(
            targetContentEnter = fadeIn(tween(LATERAL_FADE_IN_MS, delayMillis = LATERAL_FADE_IN_DELAY_MS, easing = EmphasizedDecelerate)) +
                scaleIn(TfMotion.RevealSpring, initialScale = 0.975f),
            initialContentExit = fadeOut(tween(LATERAL_FADE_OUT_MS, easing = EmphasizedAccelerate)),
            targetContentZIndex = 0f,
            sizeTransform = null,
        )
    }
}

/** Lightweight crossfade with spring lift for switching tabs inside the docked side panel. */
internal fun sidePanelTabTransform(animationsOff: Boolean): ContentTransform {
    if (animationsOff) return EnterTransition.None togetherWith ExitTransition.None
    return ContentTransform(
        targetContentEnter = fadeIn(tween(TAB_FADE_IN_MS, easing = EmphasizedDecelerate)) +
            scaleIn(TfMotion.RevealSpring, initialScale = 0.985f) +
            slideInVertically(TfMotion.SpatialIntOffsetSpring) { (it / 48).coerceIn(0, 10) },
        initialContentExit = fadeOut(tween(TAB_FADE_OUT_MS, easing = EmphasizedAccelerate)),
        sizeTransform = null,
    )
}

/** 220ms horizontal push/pop transition for entering a subagent/side thread and returning to its parent. */
internal fun threadTransitionTransform(motion: TransitionMotion, animationsOff: Boolean): ContentTransform {
    if (animationsOff || motion == TransitionMotion.None) {
        return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    }
    return when (motion) {
        TransitionMotion.None -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
        TransitionMotion.Push -> ContentTransform(
            targetContentEnter = slideInHorizontally(TfMotion.SpatialIntOffsetSpring) { it },
            initialContentExit = slideOutHorizontally(TfMotion.SpatialIntOffsetSpring) { -(it * THREAD_SLIDE_PARALLAX_FRACTION).roundToInt() } +
                scaleOut(TfMotion.DepthScaleSpring, targetScale = 0.975f) +
                fadeOut(tween(THREAD_SLIDE_DURATION_MS, easing = EmphasizedDecelerate), targetAlpha = BACKGROUND_DIM_ALPHA),
            targetContentZIndex = 1f,
            sizeTransform = null,
        )
        TransitionMotion.Pop -> ContentTransform(
            targetContentEnter = slideInHorizontally(TfMotion.SpatialIntOffsetSpring) { -(it * THREAD_SLIDE_PARALLAX_FRACTION).roundToInt() } +
                scaleIn(TfMotion.DepthScaleSpring, initialScale = 0.975f) +
                fadeIn(tween(THREAD_SLIDE_DURATION_MS, easing = EmphasizedDecelerate), initialAlpha = BACKGROUND_DIM_ALPHA),
            initialContentExit = slideOutHorizontally(TfMotion.SpatialIntOffsetSpring) { it },
            targetContentZIndex = -1f,
            sizeTransform = null,
        )
        TransitionMotion.Lateral -> ContentTransform(
            targetContentEnter = fadeIn(tween(TAB_FADE_IN_MS, easing = EmphasizedDecelerate)),
            initialContentExit = fadeOut(tween(TAB_FADE_OUT_MS, easing = EmphasizedAccelerate)),
            targetContentZIndex = 0f,
            sizeTransform = null,
        )
    }
}

/** Horizontal reveal when docking the right-hand side panel beside the conversation. */
internal fun sidePanelExpandEnter(animationsOff: Boolean): EnterTransition =
    if (animationsOff) EnterTransition.None
    else expandHorizontally(TfMotion.SpatialIntSizeSpring, expandFrom = Alignment.Start) +
        fadeIn(tween(SIDE_PANEL_EXPAND_MS, easing = FastOutSlowInEasing))

/** Horizontal collapse when closing the right-hand side panel. */
internal fun sidePanelShrinkExit(animationsOff: Boolean): ExitTransition =
    if (animationsOff) ExitTransition.None
    else shrinkHorizontally(tween(SIDE_PANEL_SHRINK_MS, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Start) +
        fadeOut(tween(160, easing = FastOutSlowInEasing))
