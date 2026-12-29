package com.tajchert.trefoil.ui.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.EmphasizedAccelerate
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfMotion
import com.tajchert.trefoil.ui.adaptive.AdaptiveSpec
import com.tajchert.trefoil.ui.adaptive.HingeAt
import com.tajchert.trefoil.ui.adaptive.PaneWidths
import com.tajchert.trefoil.ui.adaptive.ShellPolicy
import com.tajchert.trefoil.ui.adaptive.TfTwoPane
import com.tajchert.trefoil.ui.adaptive.TwoPaneState
import com.tajchert.trefoil.ui.adaptive.horizontalResizePointer
import com.tajchert.trefoil.ui.adaptive.rememberTwoPaneState
import com.tajchert.trefoil.ui.rememberAnimationsOff
import com.tajchert.trefoil.ui.tr
import kotlin.math.roundToInt

/**
 * The saved list pane state. The width follows the policy default (rotation, fold, unfold) until the user drags the divider;
 * a dragged width is kept and clamped by the new policy. A collapsed list belongs to one machine: it opens again when
 * [environmentId] changes, but survives rotation, folding and process death for the same machine.
 */
@Composable
internal fun rememberShellListState(policy: ShellPolicy, environmentId: String?, collapsed: Boolean = false): TwoPaneState {
    val persistedLeft = LocalDesktopWindowChrome.current?.persistedLeftSidebarWidthDp
    val initialWidth = persistedLeft?.coerceIn(policy.minListWidth, policy.maxListWidth) ?: policy.defaultListWidth
    // A split window honours the flag as full screen, so the start value applies there too.
    val state = rememberTwoPaneState(initialWidth.dp, collapsed && (policy.listCollapsible || policy.splitFold != null))
    var collapsedFor by rememberSaveable { mutableStateOf(environmentId) }
    // A missing environment (before the connection returns after process death) neither resets nor replaces the remembered one.
    if (environmentId != null && collapsedFor != environmentId) { collapsedFor = environmentId; state.collapsed = false }
    var lastDefault by rememberSaveable { mutableFloatStateOf(policy.defaultListWidth) }
    LaunchedEffect(policy.defaultListWidth, persistedLeft) {
        if (persistedLeft == null && state.startWidth.value == lastDefault) state.startWidth = policy.defaultListWidth.dp
        lastDefault = policy.defaultListWidth
    }
    return state
}

/**
 * List and conversation beside each other, sized from [panes] ([com.tajchert.trefoil.ui.adaptive.resolvePanes]).
 *
 * Flat window: one resizable, collapsible divider; [banner] sits once above both panes (the status bar inset is applied here, so the
 * panes' own status bar padding resolves to zero). Split window (a separating or half-opened vertical fold): the list fills the left
 * region, the conversation the right, nothing is drawn under the hinge, the divider is locked and the list cannot be dragged shut; the
 * banner then belongs to the conversation region (the caller draws it there) so it never spans the hinge. Full screen on a split window
 * (`panes.hingeAt` [HingeAt.None]: the list collapsed, no side panel) draws the conversation alone across the hinge, with its own banner.
 */
@Composable
internal fun ShellPanes(
    policy: ShellPolicy, panes: PaneWidths, listState: TwoPaneState, banner: @Composable () -> Unit,
    list: @Composable () -> Unit, detail: @Composable () -> Unit, modifier: Modifier = Modifier, transient: TransientList = TransientList.None,
    /** The docked side panel, drawn after the conversation at `panes.sidePanel`; null when no panel is docked. */
    sidePanel: (@Composable () -> Unit)? = null,
    sidePanelMaximized: Boolean = false,
    onSidePanelMaximizedChange: ((Boolean) -> Unit)? = null,
) {
    // The conversation keeps one composition whether it sits beside the list or beside the panel (a hinge moves it between slots).
    val detailContent = rememberMovable(detail)
    if (policy.splitFold != null && sidePanel != null && panes.hingeAt == HingeAt.BeforeSidePanel) {
        // Book posture with the panel open: conversation in the start region beside the rail, the panel fills the end region.
        val fixed = remember(panes.conversation) { TwoPaneState(panes.conversation.dp) }
        TfTwoPane(fixed, panes.conversation.dp, detailContent, sidePanel, modifier.fillMaxSize(),
            minStartWidth = panes.conversation.dp, maxStartWidth = panes.conversation.dp, collapseBelow = null, locked = true, hingeWidth = panes.hinge.dp,
            minEndWidth = minOf(AdaptiveSpec.TwoPaneEndMinWidth, panes.sidePanel).dp, dividerLabel = "Side panel divider")
        return
    }
    if (policy.splitFold != null && panes.hingeAt == HingeAt.None) {
        // Full screen: the conversation spans the hinge (the list is left out of composition; its saveable state is kept by the caller).
        Box(modifier.fillMaxSize()) { detailContent() }
        return
    }
    if (policy.splitFold != null) {
        val fixed = remember(panes.list) { TwoPaneState(panes.list.dp) }
        TfTwoPane(fixed, panes.list.dp, list, detailContent, modifier.fillMaxSize(),
            minStartWidth = panes.list.dp, maxStartWidth = panes.list.dp, collapseBelow = null, locked = true, hingeWidth = panes.hinge.dp,
            minEndWidth = minOf(AdaptiveSpec.TwoPaneEndMinWidth, panes.conversation).dp, dividerLabel = "Thread list divider")
        return
    }
    // The keyboard layouts are throwaway states: the saved width and collapsed flag are never written, so they return with the keyboard.
    // Both panes stay composed (a hidden pane keeps its state); only their widths and what can take focus change.
    val listOnly = transient == TransientList.ListOnly
    val hiddenState = remember(listState.startWidth) { TwoPaneState(listState.startWidth, collapsed = true) }
    val fullState = remember { TwoPaneState(FullWidth) }
    val shown = when (transient) {
        TransientList.None -> listState
        TransientList.HideList, TransientList.PanelOpen -> hiddenState
        TransientList.ListOnly -> fullState
    }
    val desktopChrome = LocalDesktopWindowChrome.current
    var customSidePanelWidthDp by remember { mutableStateOf(desktopChrome?.persistedRightPanelWidthDp) }
    val animationsOff = rememberAnimationsOff()
    val panelOpen = sidePanel != null
    val latestPanelOpen = rememberUpdatedState(panelOpen)
    // Non-state holder keeps the last rendered panel for exit transitions without writing Compose state during composition.
    val panelSnapshot = remember { SidePanelSnapshotHolder(panes.sidePanel, sidePanel) }
    if (sidePanel != null) {
        if (panes.sidePanel > 0f) panelSnapshot.width = panes.sidePanel
        panelSnapshot.content = sidePanel
    }
    val sidePanelProgress = remember { Animatable(if (panelOpen) 1f else 0f) }
    var panelMounted by remember { mutableStateOf(panelOpen) }
    if (panelOpen && !panelMounted) panelMounted = true
    LaunchedEffect(panelOpen, animationsOff) {
        val target = if (panelOpen) 1f else 0f
        if (animationsOff) {
            sidePanelProgress.snapTo(target)
        } else if (sidePanelProgress.value != target) {
            sidePanelProgress.animateTo(
                targetValue = target,
                animationSpec = if (panelOpen) {
                    TfMotion.TelegramSheetSpring
                } else {
                    tween(durationMillis = SIDE_PANEL_EXIT_MS, easing = EmphasizedAccelerate)
                },
            )
        }
        if (!panelOpen) {
            panelMounted = false
            panelSnapshot.content = null
        }
    }
    val settledOpenState = remember(animationsOff) {
        derivedStateOf {
            latestPanelOpen.value && (animationsOff || (!sidePanelProgress.isRunning && sidePanelProgress.value >= 0.999f))
        }
    }
    val showPanelSlot = if (animationsOff) panelOpen else (panelOpen || panelMounted)
    Column(modifier.fillMaxSize().statusBarsPadding()) {
        banner()
        BoxWithConstraints(Modifier.weight(1f)) {
            val rowTotalWidthDp = maxWidth.value
            val minSideWidthDp = 300f
            val maxDragSideWidthDp = (rowTotalWidthDp - AdaptiveSpec.ConversationMinWidth).coerceAtLeast(minSideWidthDp)
            val maxExpandedSideWidthDp = (rowTotalWidthDp * 0.82f).coerceIn(minSideWidthDp, (rowTotalWidthDp - 80f).coerceAtLeast(minSideWidthDp))
            val defaultSideWidthDp = (if (panes.sidePanel > 0f) panes.sidePanel else panelSnapshot.width).coerceAtLeast(minSideWidthDp)
            val effectiveSideWidthDp = if (sidePanelMaximized) {
                maxExpandedSideWidthDp
            } else {
                (customSidePanelWidthDp ?: defaultSideWidthDp).coerceIn(minSideWidthDp, maxDragSideWidthDp)
            }
            val effectiveMinEndWidth = if (sidePanelMaximized && sidePanel != null) {
                0.dp
            } else {
                when {
                    listOnly -> 0.dp
                    sidePanel != null -> AdaptiveSpec.ConversationMinWidth.dp
                    else -> AdaptiveSpec.TwoPaneEndMinWidth.dp
                }
            }
            val activePanel = sidePanel ?: panelSnapshot.content
            val dockedPanel: (@Composable () -> Unit)? = if (showPanelSlot && activePanel != null && effectiveSideWidthDp > 0f) {
                {
                    Row(
                        if (!panelOpen) {
                            Modifier
                                .fillMaxHeight()
                                .clearAndSetSemantics {}
                                .focusProperties { canFocus = false; onEnter = { cancelFocusChange() } }
                                .focusGroup()
                        } else {
                            Modifier.fillMaxHeight()
                        },
                    ) {
                        SidePanelResizeDivider(
                            currentWidth = effectiveSideWidthDp.dp,
                            defaultWidth = defaultSideWidthDp.dp,
                            minWidth = minSideWidthDp.dp,
                            maxWidth = maxDragSideWidthDp.dp,
                            onDragStart = {
                                if (sidePanelMaximized) {
                                    customSidePanelWidthDp = effectiveSideWidthDp
                                    onSidePanelMaximizedChange?.invoke(false)
                                }
                            },
                            onWidthChange = { w -> customSidePanelWidthDp = w.value },
                            onWidthCommitted = { w ->
                                customSidePanelWidthDp = w.value
                                desktopChrome?.onPersistRightPanelWidthDp?.invoke(w.value)
                            },
                            onResetDefault = {
                                onSidePanelMaximizedChange?.invoke(false)
                                customSidePanelWidthDp = null
                                desktopChrome?.onPersistRightPanelWidthDp?.invoke(defaultSideWidthDp)
                            },
                        )
                        Box(Modifier.width(effectiveSideWidthDp.dp).fillMaxHeight()) { activePanel() }
                    }
                }
            } else {
                null
            }
            SidePanelDockLayout(
                main = {
                    TfTwoPane(
                        state = shown,
                        defaultStartWidth = policy.defaultListWidth.dp,
                        start = list,
                        end = {
                            Box(if (listOnly) Modifier.clearAndSetSemantics {}.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup() else Modifier) { detailContent() }
                        },
                        minStartWidth = policy.minListWidth.dp,
                        maxStartWidth = if (listOnly) FullWidth else policy.maxListWidth.dp,
                        collapseBelow = if (policy.listCollapsible && transient == TransientList.None) AdaptiveSpec.ListCollapseBelow.dp else null,
                        locked = policy.dividerLocked || transient != TransientList.None,
                        showDivider = !listOnly,
                        dividerLabel = tr("Resize thread list", "调整对话列表宽度"),
                        minEndWidth = effectiveMinEndWidth,
                        dividerTraversalIndex = (PaneOrder.List + PaneOrder.Detail) / 2,
                        onWidthCommitted = { width -> desktopChrome?.onPersistLeftSidebarWidthDp?.invoke(width.value) },
                    )
                },
                panel = dockedPanel,
                progress = { if (animationsOff) (if (latestPanelOpen.value) 1f else 0f) else sidePanelProgress.value },
                isSettledOpen = { settledOpenState.value },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun SidePanelResizeDivider(
    currentWidth: Dp,
    defaultWidth: Dp,
    minWidth: Dp,
    maxWidth: Dp,
    onDragStart: () -> Unit,
    onWidthChange: (Dp) -> Unit,
    onWidthCommitted: (Dp) -> Unit,
    onResetDefault: () -> Unit,
) {
    val c = Tf.colors
    val isDesktop = LocalDesktopWindowChrome.current != null
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val dragged by interaction.collectIsDraggedAsState()
    val density = LocalDensity.current
    val latestCurrentWidth by rememberUpdatedState(currentWidth)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnWidthChange by rememberUpdatedState(onWidthChange)
    val latestOnWidthCommitted by rememberUpdatedState(onWidthCommitted)
    val latestOnResetDefault by rememberUpdatedState(onResetDefault)
    var dragWidth by remember { mutableStateOf(currentWidth) }
    val dragState = rememberDraggableState { deltaPx ->
        // Panel sits at the trailing edge: dragging toward start (negative delta in LTR) widens the panel.
        val deltaDp = with(density) { deltaPx.toDp() }
        dragWidth -= deltaDp
        latestOnWidthChange(dragWidth.coerceIn(minWidth, maxWidth))
    }
    val resizeLabel = tr("Resize side panel", "调整右侧面板宽度")
    Box(
        Modifier
            .width(if (isDesktop) 8.dp else 12.dp)
            .fillMaxHeight()
            .semantics { contentDescription = resizeLabel }
            .horizontalResizePointer()
            .hoverable(interaction)
            .pointerInput(defaultWidth, minWidth, maxWidth) {
                detectTapGestures(onDoubleTap = { latestOnResetDefault() })
            }
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                interactionSource = interaction,
                reverseDirection = rtl,
                onDragStarted = {
                    dragWidth = latestCurrentWidth
                    latestOnDragStart()
                },
                onDragStopped = {
                    val clamped = dragWidth.coerceIn(minWidth, maxWidth)
                    latestOnWidthCommitted(clamped)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val active = hovered || dragged
        val lineColor = when {
            dragged -> c.accent
            hovered -> c.muted.copy(alpha = 0.72f)
            else -> c.line
        }
        Box(Modifier.width(if (active) 2.dp else 1.dp).fillMaxHeight().background(lineColor))
    }
}

/** A composable slot that keeps one composition wherever it is called from; the latest [content] is always the one drawn. */
@Composable
internal fun rememberMovable(content: @Composable () -> Unit): @Composable () -> Unit {
    val current by rememberUpdatedState(content)
    return remember { movableContentOf { current() } }
}

/** [rememberMovable] for a surface that takes the modifier of the slot it is drawn in. */
@Composable
internal fun rememberMovableSurface(content: @Composable (Modifier) -> Unit): @Composable (Modifier) -> Unit {
    val current by rememberUpdatedState(content)
    return remember { movableContentOf { modifier: Modifier -> current(modifier) } }
}

/**
 * Slides the docked side panel in and out without resizing [main] on every animation frame.
 * During enter/exit transitions [main] stays locked at the full width while the panel overlays from the trailing edge;
 * [main] commits to `total - panelWidth` only once the open animation has settled.
 */
@Composable
private fun SidePanelDockLayout(
    main: @Composable () -> Unit,
    panel: (@Composable () -> Unit)?,
    progress: () -> Float,
    isSettledOpen: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    Layout(
        content = {
            main()
            if (panel != null) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .graphicsLayer { alpha = progress().coerceIn(0f, 1f) },
                ) {
                    panel()
                }
            }
        },
        modifier = modifier.clipToBounds(),
    ) { measurables, constraints ->
        val total = constraints.maxWidth
        val height = constraints.maxHeight
        val panelPlaceable = if (panel != null) {
            measurables.getOrNull(1)?.measure(
                Constraints(
                    minWidth = 0,
                    maxWidth = total,
                    minHeight = constraints.minHeight,
                    maxHeight = height,
                ),
            )
        } else {
            null
        }
        val panelTotalPx = panelPlaceable?.width ?: 0
        val mainWidth = if (panelPlaceable != null && isSettledOpen()) (total - panelTotalPx).coerceAtLeast(0) else total
        val mainPlaceable = measurables[0].measure(
            Constraints(
                minWidth = mainWidth,
                maxWidth = mainWidth,
                minHeight = constraints.minHeight,
                maxHeight = height,
            ),
        )
        layout(total, height) {
            mainPlaceable.placeRelative(0, 0)
            if (panelPlaceable != null) {
                val clamped = progress().coerceIn(0f, 1f)
                val panelX = total - (panelTotalPx * clamped).roundToInt()
                panelPlaceable.placeRelative(panelX, 0)
            }
        }
    }
}

private class SidePanelSnapshotHolder(
    var width: Float,
    var content: (@Composable () -> Unit)?,
)

private const val SIDE_PANEL_EXIT_MS = 190
private val FullWidth = 10_000.dp
