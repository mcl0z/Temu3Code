package com.tajchert.trefoil.ui.watch

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import com.tajchert.trefoil.ui.platform.rememberPlatformMultiFilePicker
import com.tajchert.trefoil.ui.shell.ThreadContextSidebarWidth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Immutable
internal data class WatchLiveStatusOverlay(
    val workStartedAt: Long? = null,
    val todoList: TodoListItem? = null,
    val subagentRoster: SubagentRoster? = null,
    val providers: List<ProviderInstance> = emptyList(),
    val models: List<ModelOption> = emptyList(),
    val onOpenSubagentThread: ((String) -> Unit)? = null,
    val onStopSubagent: ((String) -> Unit)? = null,
    val queuedMessages: List<QueuedMessage> = emptyList(),
    val queueHeld: Boolean = false,
    val queueBusy: Boolean = false,
    val canWrite: Boolean = false,
    val onCancelQueued: (String) -> Unit = {},
    val onSteerQueued: (String) -> Unit = {},
    val onReorderQueued: (String, String?) -> Unit = { _, _ -> },
    val onResumeQueue: () -> Unit = {},
    val onEditQueued: ((String, String) -> Unit)? = null,
)

private val LocalWatchLiveStatus = compositionLocalOf { WatchLiveStatusOverlay() }

internal enum class WatchChatStatusKind {
    Idle,
    Syncing,
    Working,
    NeedsApproval,
    NeedsQuestion,
    Disconnected,
}

@Immutable
internal data class WatchChatChromeState(
    val statusKind: WatchChatStatusKind = WatchChatStatusKind.Idle,
    val canWrite: Boolean = false,
    val stopPending: Boolean = false,
    val contextWindow: ContextWindowUsage? = null,
)

private val LocalWatchChatChromeState = compositionLocalOf { WatchChatChromeState() }

/**
 * Watch-specific chrome controller injected into the untouched native [Conversation] screen via
 * [LocalWatchConversationChrome]. Keeps state & overlay layout outside `Conversation()`.
 */
@Stable
internal class WatchConversationChrome(
    val onOpenReply: () -> Unit,
    val onOpenModelPicker: () -> Unit,
    val onOpenThreadInfo: () -> Unit,
    val onBack: () -> Unit,
    val onStop: () -> Unit,
) {
    var barsVisible by mutableStateOf(false)
    var bottomEdgeRevealed by mutableStateOf(false)
    var overlayOpen by mutableStateOf(false)

    fun hideBars() {
        barsVisible = false
    }
}

internal val LocalWatchConversationChrome = staticCompositionLocalOf<WatchConversationChrome?> { null }

/**
 * Scroll gesture detector for Watch conversation chrome:
 * - Normal scrolling (scrolling up through history or down through new messages, touch or rotary)
 *   NEVER pops up the top header bar, and auto-hides it if currently open so reading stays unobstructed.
 * - Top header is opened deliberately by tapping the top status/clock bar (zero accidental triggers).
 * - Reaching the very bottom and overscrolling upward reveals ONLY the compact bottom Reply/Stop pill.
 */
internal class WatchChromeScrollConnection(
    private val hideThresholdPx: Float,
    private val bottomEdgeThresholdPx: Float,
    private val chrome: WatchConversationChrome,
    private val onBottomEdgeReveal: () -> Unit,
    private val onBottomEdgeHide: () -> Unit,
) : NestedScrollConnection {
    private var accumulatedHidePx = 0f
    private var bottomOverscrollPx = 0f

    private fun handleScrollDelta(deltaY: Float) {
        if (deltaY == 0f) return
        accumulatedHidePx += kotlin.math.abs(deltaY)
        if (accumulatedHidePx >= hideThresholdPx) {
            accumulatedHidePx = 0f
            if (chrome.barsVisible) chrome.barsVisible = false
            onBottomEdgeHide()
        }
    }

    /** Rotary crown: never pops top bar; hides open bars/bottom edge when scrolling away. */
    fun onRotaryDelta(verticalScrollPixels: Float) {
        handleScrollDelta(-verticalScrollPixels)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        // Reached the very bottom of the conversation and dragging upward further: pop up ONLY the bottom Reply/Stop pill!
        if (consumed.y == 0f && available.y < -0.5f) {
            accumulatedHidePx = 0f
            bottomOverscrollPx += -available.y
            if (bottomOverscrollPx >= bottomEdgeThresholdPx) {
                bottomOverscrollPx = 0f
                onBottomEdgeReveal()
            }
            return Offset.Zero
        }
        bottomOverscrollPx = 0f
        // Scrolling through history (consumed.y > 0) or downward (consumed.y < 0): never pop top bar, only auto-hide.
        if (consumed.y != 0f) {
            handleScrollDelta(consumed.y)
        }
        return Offset.Zero
    }
}

/**
 * Standalone layout frame used by `Conversation(...)`:
 * - Phone mode (`watchChrome == null`): 100% untouched phone Column layout.
 * - Watch mode: solid OLED theme background (fixes white-on-white bleed), full-screen untouched
 *   phone timeline, top curved-style status + clock pill, minimal bottom status-only pill (no bulky
 *   bottom composer), and swipe-down quick header with Back / Reply / Details.
 */
private class TrailingSidebarHolder(
    var content: (@Composable () -> Unit)? = null,
)

@Composable
internal fun ConversationChromeScaffold(
    watchChrome: WatchConversationChrome?,
    title: String,
    working: Boolean,
    startingLabel: String?,
    forceShowBottomDock: Boolean,
    phoneHeader: @Composable () -> Unit,
    timeline: @Composable (Modifier) -> Unit,
    bottomDock: @Composable (dockVisible: Boolean, onDoneAction: () -> Unit) -> Unit,
    trailingSidebar: (@Composable () -> Unit)? = null,
) {
    if (watchChrome == null) {
        val animationsOff = rememberAnimationsOff()
        val lastSidebar = remember { TrailingSidebarHolder() }
        if (trailingSidebar != null) {
            lastSidebar.content = trailingSidebar
        }
        // The reading column already uses the destination width for its typography and padding.
        // Animate the sidebar over the trailing edge without reflowing the transcript on every frame.
        val reservedWidth = if (trailingSidebar == null) 0.dp else ThreadContextSidebarWidth
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(end = reservedWidth)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    timeline(Modifier.fillMaxSize())
                    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                        phoneHeader()
                    }
                }
                bottomDock(true) {}
            }
            if (animationsOff) {
                if (trailingSidebar != null) {
                    Box(Modifier.align(Alignment.CenterEnd).width(ThreadContextSidebarWidth).fillMaxHeight()) {
                        trailingSidebar()
                    }
                }
            } else {
                AnimatedVisibility(
                    visible = trailingSidebar != null,
                    modifier = Modifier.align(Alignment.CenterEnd),
                    enter = sidePanelExpandEnter(animationsOff),
                    exit = sidePanelShrinkExit(animationsOff),
                    label = "conversationTrailingSidebar",
                ) {
                    val content = trailingSidebar ?: lastSidebar.content
                    if (content != null) {
                        Box(Modifier.width(ThreadContextSidebarWidth).fillMaxHeight()) {
                            content()
                        }
                    }
                }
            }
        }
        return
    }

    val c = Tf.colors
    val density = LocalDensity.current
    val chromeState = LocalWatchChatChromeState.current

    val scrollConnection = remember(density, watchChrome) {
        WatchChromeScrollConnection(
            hideThresholdPx = with(density) { 14.dp.toPx() },
            bottomEdgeThresholdPx = with(density) { 8.dp.toPx() },
            chrome = watchChrome,
            onBottomEdgeReveal = { watchChrome.bottomEdgeRevealed = true },
            onBottomEdgeHide = { watchChrome.bottomEdgeRevealed = false },
        )
    }
    val rotaryDelta = remember(scrollConnection) { { dy: Float -> scrollConnection.onRotaryDelta(dy) } }
    val rotaryBottomEdge = remember(watchChrome) { { watchChrome.bottomEdgeRevealed = true } }
    val timelineModifier = remember(scrollConnection) { Modifier.fillMaxSize().nestedScroll(scrollConnection) }

    val effectiveKind = when {
        chromeState.statusKind == WatchChatStatusKind.NeedsApproval -> WatchChatStatusKind.NeedsApproval
        chromeState.statusKind == WatchChatStatusKind.NeedsQuestion -> WatchChatStatusKind.NeedsQuestion
        chromeState.statusKind == WatchChatStatusKind.Disconnected -> WatchChatStatusKind.Disconnected
        working || chromeState.statusKind == WatchChatStatusKind.Working -> WatchChatStatusKind.Working
        chromeState.statusKind == WatchChatStatusKind.Syncing -> WatchChatStatusKind.Syncing
        else -> WatchChatStatusKind.Idle
    }
    val statusColor = when (effectiveKind) {
        WatchChatStatusKind.Working, WatchChatStatusKind.Syncing -> c.blue
        WatchChatStatusKind.NeedsApproval, WatchChatStatusKind.NeedsQuestion -> c.amber
        WatchChatStatusKind.Disconnected -> c.red
        WatchChatStatusKind.Idle -> c.accent
    }
    val topStatusText = when (effectiveKind) {
        WatchChatStatusKind.NeedsApproval -> tr("Approval", "需要审批")
        WatchChatStatusKind.NeedsQuestion -> tr("Question", "提问")
        WatchChatStatusKind.Working -> startingLabel?.takeIf { it.isNotBlank() } ?: tr("Working", "运行中")
        WatchChatStatusKind.Syncing -> tr("Syncing", "同步中")
        WatchChatStatusKind.Disconnected -> tr("Offline", "未连接")
        WatchChatStatusKind.Idle -> tr("Ready", "就绪")
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = c.bg,
        contentColor = c.text,
    ) {
        Box(Modifier.fillMaxSize()) {
            // 100% untouched native phone timeline rendering filling the full watch dial.
            // Feed both touch nested-scroll and Wear OS rotary crown deltas (including bottom-edge reveal).
            CompositionLocalProvider(
                LocalWatchRotaryDelta provides rotaryDelta,
                LocalWatchRotaryBottomEdge provides rotaryBottomEdge,
            ) {
                WatchRotaryPausedScope(watchChrome = watchChrome) {
                    timeline(timelineModifier)
                }
            }

            WatchTopBarsOverlay(
                watchChrome = watchChrome,
                title = title,
                working = working,
                startingLabel = startingLabel,
                effectiveKind = effectiveKind,
                statusColor = statusColor,
                topStatusText = topStatusText,
            )

            // Isolated leaf host reading LocalWatchLiveStatus so live timer/todo/queue/subagent updates never recompose timeline.
            WatchBottomBarHost(
                watchChrome = watchChrome,
                isWorking = effectiveKind == WatchChatStatusKind.Working,
                forceShowBottomDock = forceShowBottomDock,
            )
        }
    }
}

@Composable
private fun WatchRotaryPausedScope(
    watchChrome: WatchConversationChrome,
    content: @Composable () -> Unit,
) {
    val paused = LocalWatchRotaryPaused.current || watchChrome.overlayOpen
    CompositionLocalProvider(
        LocalWatchRotaryPaused provides paused,
        content = content,
    )
}

@Composable
private fun BoxScope.WatchTopBarsOverlay(
    watchChrome: WatchConversationChrome,
    title: String,
    working: Boolean,
    startingLabel: String?,
    effectiveKind: WatchChatStatusKind,
    statusColor: Color,
    topStatusText: String,
) {
    val onExpandBars = remember(watchChrome) { { watchChrome.barsVisible = true } }
    val onDismissBars = remember(watchChrome) { { watchChrome.hideBars() } }
    val onOpenReply = remember(watchChrome) {
        {
            watchChrome.hideBars()
            watchChrome.onOpenReply()
        }
    }
    val onOpenThreadInfo = remember(watchChrome) {
        {
            watchChrome.hideBars()
            watchChrome.onOpenThreadInfo()
        }
    }

    val animationsOff = rememberAnimationsOff()
    val arcBarEnter = remember(animationsOff) {
        if (animationsOff) EnterTransition.None
        else fadeIn(tween(160, easing = EmphasizedDecelerate)) +
            slideInVertically(TfMotion.SpatialIntOffsetSpring) { -it / 3 }
    }
    val arcBarExit = remember(animationsOff) {
        if (animationsOff) ExitTransition.None
        else fadeOut(tween(120, easing = EmphasizedAccelerate)) +
            slideOutVertically(TfMotion.SpatialIntOffsetSpring) { -it / 3 }
    }
    val headerEnter = remember(animationsOff) {
        if (animationsOff) EnterTransition.None
        else slideInVertically(TfMotion.SpatialIntOffsetSpring) { -it } +
            fadeIn(tween(160, easing = EmphasizedDecelerate))
    }
    val headerExit = remember(animationsOff) {
        if (animationsOff) ExitTransition.None
        else slideOutVertically(TfMotion.SpatialIntOffsetSpring) { -it } +
            fadeOut(tween(120, easing = EmphasizedAccelerate))
    }

    // Top arc-positioned status + clock bar (clock isolated in WatchClockText leaf composable)
    val chromeState = LocalWatchChatChromeState.current
    AnimatedVisibility(
        visible = !watchChrome.barsVisible,
        modifier = Modifier.align(Alignment.TopCenter),
        enter = arcBarEnter,
        exit = arcBarExit,
    ) {
        WatchTopStatusArcBar(
            statusText = topStatusText,
            dotColor = statusColor,
            working = effectiveKind == WatchChatStatusKind.Working,
            syncing = effectiveKind == WatchChatStatusKind.Syncing,
            contextWindow = chromeState.contextWindow,
            onClick = onExpandBars,
        )
    }

    // Swipe-down (or tap top status) compact navigation/action header
    AnimatedVisibility(
        visible = watchChrome.barsVisible,
        modifier = Modifier.align(Alignment.TopCenter),
        enter = headerEnter,
        exit = headerExit,
    ) {
        WatchCompactChatHeader(
            title = title,
            working = working,
            startingLabel = startingLabel,
            canWrite = chromeState.canWrite,
            onBack = watchChrome.onBack,
            onDismiss = onDismissBars,
            onOpenReply = onOpenReply,
            onOpenThreadInfo = onOpenThreadInfo,
        )
    }
}

@Composable
private fun BoxScope.WatchBottomBarHost(
    watchChrome: WatchConversationChrome,
    isWorking: Boolean,
    forceShowBottomDock: Boolean,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val chromeState = LocalWatchChatChromeState.current
    val liveStatus = LocalWatchLiveStatus.current
    val currentLiveStatus by rememberUpdatedState(liveStatus)
    var todoSheetOpen by remember(watchChrome) { mutableStateOf(false) }
    var queueSheetOpen by remember(watchChrome) { mutableStateOf(false) }
    var subagentsSheetOpen by remember(watchChrome) { mutableStateOf(false) }

    val bottomGradient = remember(c.bg) {
        Brush.verticalGradient(
            colors = listOf(Color.Transparent, c.bg.copy(alpha = 0.80f), c.bg.copy(alpha = 0.96f)),
        )
    }

    val showBottomAction = (watchChrome.barsVisible || watchChrome.bottomEdgeRevealed || forceShowBottomDock) &&
        (isWorking || chromeState.canWrite)
    val activeWorkStart = if (isWorking) liveStatus.workStartedAt else null
    val todoList = liveStatus.todoList
    val hasTodo = todoList != null && todoList.steps.isNotEmpty()
    val queuedMessages = liveStatus.queuedMessages
    val hasQueued = queuedMessages.isNotEmpty() || liveStatus.queueHeld
    val subagentRoster = liveStatus.subagentRoster
    val subagentBadge = remember(subagentRoster) { subagentPill(subagentRoster) }
    val showSubagentPill = subagentRoster != null && subagentBadge != null
    val showLivePills = activeWorkStart != null || hasTodo || hasQueued || showSubagentPill

    val pillCount = (if (activeWorkStart != null) 1 else 0) +
        (if (hasQueued) 1 else 0) +
        (if (hasTodo) 1 else 0) +
        (if (showSubagentPill) 1 else 0) +
        (if (showBottomAction && isWorking) 1 else 0) +
        (if (showBottomAction && chromeState.canWrite) 1 else 0)
    val crowded = pillCount >= 3

    LaunchedEffect(todoList == null) {
        if (todoList == null && todoSheetOpen) todoSheetOpen = false
    }
    LaunchedEffect(subagentRoster == null) {
        if (subagentRoster == null && subagentsSheetOpen) subagentsSheetOpen = false
    }

    val anyOverlayOpen = (todoSheetOpen && todoList != null) ||
        queueSheetOpen ||
        (subagentsSheetOpen && subagentRoster != null)
    LaunchedEffect(watchChrome, anyOverlayOpen) {
        watchChrome.overlayOpen = anyOverlayOpen
    }
    DisposableEffect(watchChrome) {
        onDispose { watchChrome.overlayOpen = false }
    }

    val onOpenTodo = remember { { if (currentLiveStatus.todoList != null) todoSheetOpen = true } }
    val onOpenQueue = remember { { queueSheetOpen = true } }
    val onOpenSubagents = remember { { if (currentLiveStatus.subagentRoster != null) subagentsSheetOpen = true } }
    val onStop = remember(watchChrome) {
        {
            watchChrome.bottomEdgeRevealed = false
            watchChrome.onStop()
            watchChrome.hideBars()
        }
    }
    val onOpenReply = remember(watchChrome) {
        {
            watchChrome.bottomEdgeRevealed = false
            watchChrome.hideBars()
            watchChrome.onOpenReply()
        }
    }

    val animationsOff = rememberAnimationsOff()
    val bottomBarEnter = remember(animationsOff) {
        if (animationsOff) EnterTransition.None
        else slideInVertically(TfMotion.SpatialIntOffsetSpring) { it } +
            fadeIn(tween(160, easing = EmphasizedDecelerate))
    }
    val bottomBarExit = remember(animationsOff) {
        if (animationsOff) ExitTransition.None
        else slideOutVertically(TfMotion.SpatialIntOffsetSpring) { it } +
            fadeOut(tween(120, easing = EmphasizedAccelerate))
    }
    val actionPillEnter = remember(animationsOff) {
        if (animationsOff) EnterTransition.None
        else expandHorizontally(TfMotion.SpatialIntSizeSpring, expandFrom = Alignment.End) +
            scaleIn(TfMotion.RevealSpring, initialScale = 0.88f) +
            fadeIn(tween(150, easing = EmphasizedDecelerate))
    }
    val actionPillExit = remember(animationsOff) {
        if (animationsOff) ExitTransition.None
        else shrinkHorizontally(TfMotion.SpatialIntSizeSpring, shrinkTowards = Alignment.End) +
            scaleOut(TfMotion.DepthScaleSpring, targetScale = 0.88f) +
            fadeOut(tween(110, easing = EmphasizedAccelerate))
    }

    AnimatedVisibility(
        visible = showLivePills || showBottomAction,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth(),
        enter = bottomBarEnter,
        exit = bottomBarExit,
    ) {
        val bottomSidePad = if (env.isRound) watchRoundHorizontalInset(LocalWatchScreenMetrics.current.widthDp, 18.dp) else 8.dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(bottomGradient)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(
                    start = bottomSidePad,
                    end = bottomSidePad,
                    top = 8.dp,
                    bottom = if (env.isRound) 10.dp else 6.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (crowded) 4.dp else 5.dp),
            ) {
                if (showLivePills) {
                    WatchBottomLiveProgressPills(
                        workStartedAt = activeWorkStart,
                        todoList = todoList,
                        subagentRoster = subagentRoster,
                        subagentBadge = subagentBadge,
                        queuedCount = queuedMessages.size,
                        queueHeld = liveStatus.queueHeld,
                        crowded = crowded,
                        onOpenTodo = onOpenTodo,
                        onOpenQueue = onOpenQueue,
                        onOpenSubagents = onOpenSubagents,
                    )
                }
                AnimatedVisibility(
                    visible = showBottomAction,
                    enter = actionPillEnter,
                    exit = actionPillExit,
                ) {
                    WatchBottomActionPill(
                        isWorking = isWorking,
                        canWrite = chromeState.canWrite,
                        stopPending = chromeState.stopPending,
                        iconOnlyReply = crowded,
                        onStop = onStop,
                        onOpenReply = onOpenReply,
                    )
                }
            }
        }
    }

    val sheetEnter = remember(animationsOff) {
        if (animationsOff) EnterTransition.None
        else slideInVertically(TfMotion.SpatialIntOffsetSpring) { it / 6 } +
            scaleIn(TfMotion.RevealSpring, initialScale = 0.94f) +
            fadeIn(tween(160, easing = EmphasizedDecelerate))
    }
    val sheetExit = remember(animationsOff) {
        if (animationsOff) ExitTransition.None
        else slideOutVertically(TfMotion.SpatialIntOffsetSpring) { it / 6 } +
            scaleOut(TfMotion.DepthScaleSpring, targetScale = 0.95f) +
            fadeOut(tween(130, easing = EmphasizedAccelerate))
    }

    // Keep last non-null snapshots so AnimatedVisibility exit transitions stay populated instead of flashing blank.
    var lastTodo by remember(watchChrome) { mutableStateOf(todoList) }
    if (todoList != null) lastTodo = todoList
    var lastRoster by remember(watchChrome) { mutableStateOf(subagentRoster) }
    if (subagentRoster != null) lastRoster = subagentRoster

    val closeTodoSheet = remember { { todoSheetOpen = false } }
    val closeSubagentsSheet = remember { { subagentsSheetOpen = false } }
    val closeQueueSheet = remember { { queueSheetOpen = false } }
    val openSubagentThread = remember(liveStatus.onOpenSubagentThread) {
        liveStatus.onOpenSubagentThread?.let { openThread ->
            { childId: String ->
                subagentsSheetOpen = false
                openThread(childId)
            }
        }
    }
    val openReplyFromQueue = remember(watchChrome) {
        {
            queueSheetOpen = false
            watchChrome.hideBars()
            watchChrome.onOpenReply()
        }
    }

    // Watch-friendly full-screen Todo checklist overlay when tapping the `1/5` pill
    PlatformBackHandler(enabled = todoSheetOpen && todoList != null, onBack = closeTodoSheet)
    AnimatedVisibility(
        visible = todoSheetOpen && todoList != null,
        modifier = Modifier.fillMaxSize(),
        enter = sheetEnter,
        exit = sheetExit,
    ) {
        lastTodo?.let { list ->
            WatchTodoChecklistOverlay(
                todoList = list,
                onClose = closeTodoSheet,
            )
        }
    }

    // Watch-friendly full-screen Subagents status overlay when tapping the subagent pill
    PlatformBackHandler(enabled = subagentsSheetOpen && subagentRoster != null, onBack = closeSubagentsSheet)
    AnimatedVisibility(
        visible = subagentsSheetOpen && subagentRoster != null,
        modifier = Modifier.fillMaxSize(),
        enter = sheetEnter,
        exit = sheetExit,
    ) {
        lastRoster?.let { roster ->
            WatchSubagentsOverlay(
                roster = roster,
                providers = liveStatus.providers,
                models = liveStatus.models,
                canWrite = liveStatus.canWrite,
                onOpenSubagentThread = openSubagentThread,
                onStopSubagent = liveStatus.onStopSubagent,
                onClose = closeSubagentsSheet,
            )
        }
    }

    // Watch-friendly full-screen Queued messages manager when tapping the `待发 N` pill
    PlatformBackHandler(enabled = queueSheetOpen, onBack = closeQueueSheet)
    AnimatedVisibility(
        visible = queueSheetOpen,
        modifier = Modifier.fillMaxSize(),
        enter = sheetEnter,
        exit = sheetExit,
    ) {
        WatchQueuedMessagesOverlay(
            queuedMessages = queuedMessages,
            queueHeld = liveStatus.queueHeld,
            canWrite = liveStatus.canWrite,
            queueBusy = liveStatus.queueBusy,
            onCancelQueued = liveStatus.onCancelQueued,
            onSteerQueued = liveStatus.onSteerQueued,
            onReorderQueued = liveStatus.onReorderQueued,
            onResumeQueue = liveStatus.onResumeQueue,
            onEditQueued = liveStatus.onEditQueued,
            onOpenReply = openReplyFromQueue,
            onClose = closeQueueSheet,
        )
    }
}

/**
 * Watch-specific live timer pill: shows full `1m 24s` when spacious, and collapses to the largest
 * unit only (`45s` / `1m` / `2h`) when bottom pills are crowded so circular edges never clip text.
 */
@Composable
private fun WatchWorkTimerPill(
    startedAt: Long,
    maxUnitOnly: Boolean,
) {
    val c = Tf.colors
    val baseMeta = TrefoilType.meta
    val labelStyle = remember(baseMeta) {
        baseMeta.copy(
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum",
        )
    }
    Surface(
        shape = CircleShape,
        color = c.s2,
        border = BorderStroke(1.dp, c.line),
        shadowElevation = 1.dp,
    ) {
        Row(
            Modifier.height(26.dp).padding(horizontal = if (maxUnitOnly) 7.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (maxUnitOnly) 4.dp else 5.dp),
        ) {
            Box(Modifier.size(6.dp).background(c.accent, CircleShape))
            WatchWorkTimerLabel(
                startedAt = startedAt,
                maxUnitOnly = maxUnitOnly,
                style = labelStyle,
                color = c.text.copy(alpha = 0.9f),
            )
        }
    }
}

/** Isolated 1s ticking leaf so timer updates never recompose the surrounding Surface/Row. */
@Composable
private fun WatchWorkTimerLabel(
    startedAt: Long,
    maxUnitOnly: Boolean,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
) {
    var elapsedSec by remember(startedAt) {
        mutableIntStateOf(((System.currentTimeMillis() - startedAt).coerceAtLeast(0L) / 1_000L).toInt())
    }
    PlatformForegroundEffect(startedAt, maxUnitOnly) {
        while (isActive) {
            val sec = ((System.currentTimeMillis() - startedAt).coerceAtLeast(0L) / 1_000L).toInt()
            elapsedSec = sec
            delay(
                if (maxUnitOnly && sec >= 60) {
                    ((60 - (sec % 60)).coerceAtLeast(1)) * 1_000L
                } else {
                    1_000L
                },
            )
        }
    }
    val text = remember(elapsedSec, maxUnitOnly) {
        val h = elapsedSec / 3600
        val m = (elapsedSec % 3600) / 60
        val s = elapsedSec % 60
        if (maxUnitOnly) {
            when {
                h > 0 -> "${h}h"
                m > 0 -> "${m}m"
                else -> "${s}s"
            }
        } else {
            when {
                h > 0 -> "${h}h ${m}m"
                m > 0 -> "${m}m ${s}s"
                else -> "${s}s"
            }
        }
    }
    Text(
        text = text,
        style = style,
        color = color,
        maxLines = 1,
    )
}

/**
 * Curved-bottom-friendly live progress pills mirroring phone's composer border pills:
 * `● 1m` (live ticking work timer), queued pill, `☰ 1/5` (clickable Todo), and clickable Subagents pill.
 */
@Composable
private fun WatchBottomLiveProgressPills(
    workStartedAt: Long?,
    todoList: TodoListItem?,
    subagentRoster: SubagentRoster?,
    subagentBadge: SubagentPill?,
    queuedCount: Int = 0,
    queueHeld: Boolean = false,
    crowded: Boolean = false,
    onOpenTodo: () -> Unit,
    onOpenQueue: () -> Unit = {},
    onOpenSubagents: () -> Unit = {},
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val pillH = 26.dp
    val baseMeta = TrefoilType.meta
    val semiBoldPillStyle = remember(baseMeta) {
        baseMeta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    }
    val mediumPillStyle = remember(baseMeta) {
        baseMeta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (crowded) 4.dp else 5.dp),
    ) {
        if (workStartedAt != null) {
            WatchWorkTimerPill(startedAt = workStartedAt, maxUnitOnly = crowded)
        }
        if (queuedCount > 0 || queueHeld) {
            val badgeColor = if (queueHeld) c.amber else c.accent
            Surface(
                modifier = Modifier
                    .tactileSpringPress(pressedScale = 0.92f)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenQueue),
                shape = CircleShape,
                color = if (queueHeld) c.amber.copy(alpha = 0.16f) else c.s2,
                contentColor = c.text,
                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.65f)),
                shadowElevation = 1.dp,
            ) {
                Row(
                    Modifier.height(pillH).padding(horizontal = if (crowded) 7.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = TfIcons.Queue,
                        contentDescription = tr("Queued messages", "待发送消息"),
                        modifier = Modifier.size(11.dp),
                        tint = badgeColor,
                    )
                    RollingNumericText(
                        text = when {
                            crowded -> queuedCount.toString()
                            queueHeld -> tr("Paused $queuedCount", "暂停 $queuedCount")
                            else -> tr("Queued $queuedCount", "待发 $queuedCount")
                        },
                        style = semiBoldPillStyle,
                        color = badgeColor,
                    )
                }
            }
        }
        if (todoList != null && todoList.steps.isNotEmpty()) {
            val doneCount = remember(todoList.steps) { todoList.steps.count { it.status == "completed" } }
            val totalCount = todoList.steps.size
            val allDone = doneCount == totalCount
            Surface(
                modifier = Modifier
                    .tactileSpringPress(pressedScale = 0.92f)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenTodo),
                shape = CircleShape,
                color = c.s2,
                contentColor = c.text,
                border = BorderStroke(1.dp, if (allDone) c.accent.copy(alpha = 0.6f) else c.line),
                shadowElevation = 1.dp,
            ) {
                Row(
                    Modifier.height(pillH).padding(horizontal = if (crowded) 7.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = if (allDone) TfIcons.Check else TfIcons.Checklist,
                        contentDescription = tr("Todo progress", "任务进度"),
                        modifier = Modifier.size(11.dp),
                        tint = c.accent,
                    )
                    RollingNumericText(
                        text = "$doneCount/$totalCount",
                        style = mediumPillStyle,
                        color = c.text.copy(alpha = 0.9f),
                    )
                }
            }
        }
        if (subagentRoster != null && subagentBadge != null) {
            val liveCount = subagentRoster.liveCount
            val totalCount = subagentRoster.subagents.size
            val attentionCount = subagentBadge.attentionCount
            val needsAttention = attentionCount > 0
            val isLive = liveCount > 0
            val anyFailed = remember(subagentRoster.subagents) { subagentRoster.subagents.any { it.status == "failed" } }
            val tint = when {
                needsAttention -> c.amber
                isLive -> c.blue
                anyFailed -> c.red
                else -> c.accent
            }
            val labelText = when {
                needsAttention && crowded -> if (subagentBadge.hasSecretRequest) tr("Key", "密钥") else "$attentionCount!"
                needsAttention -> localizedSubagentPillLabel(subagentBadge.label)
                isLive && crowded -> if (totalCount == 1) "$liveCount" else "$liveCount/$totalCount"
                isLive -> subagentBadge.label
                crowded -> totalCount.toString()
                else -> localizedSubagentPillLabel(subagentBadge.label)
            }
            Surface(
                modifier = Modifier
                    .tactileSpringPress(pressedScale = 0.92f)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenSubagents),
                shape = CircleShape,
                color = when {
                    needsAttention -> c.amberSoft
                    isLive -> c.blue.copy(alpha = 0.14f)
                    else -> c.s2
                },
                contentColor = tint,
                border = BorderStroke(1.dp, tint.copy(alpha = if (needsAttention || isLive) 0.65f else 0.45f)),
                shadowElevation = 1.dp,
            ) {
                Row(
                    Modifier.height(pillH).padding(horizontal = if (crowded) 7.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (needsAttention) {
                        Icon(
                            imageVector = if (subagentBadge.hasSecretRequest) TfIcons.Lock else TfIcons.Agents,
                            contentDescription = tr("Subagent needs attention", "子代理待处理"),
                            modifier = Modifier.size(11.dp),
                            tint = tint,
                        )
                    } else if (isLive) {
                        WorkingSpinner(size = 9.dp, animated = !animationsOff)
                    } else {
                        Icon(
                            imageVector = TfIcons.Agents,
                            contentDescription = tr("Subagents", "子代理"),
                            modifier = Modifier.size(11.dp),
                            tint = tint,
                        )
                    }
                    RollingNumericText(
                        text = labelText,
                        style = semiBoldPillStyle,
                        color = tint,
                    )
                }
            }
        }
    }
}

/**
 * Watch-friendly full-screen Subagents live status panel shown when tapping the bottom subagent pill.
 */
@Composable
private fun WatchSubagentsOverlay(
    roster: SubagentRoster,
    providers: List<ProviderInstance>,
    models: List<ModelOption>,
    canWrite: Boolean,
    onOpenSubagentThread: ((String) -> Unit)?,
    onStopSubagent: ((String) -> Unit)?,
    onClose: () -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val hasLive = roster.liveCount > 0
    val anyTimedLive = remember(roster.subagents) {
        roster.subagents.any { subagent ->
            val tone = subagentTone(subagent)
            (tone == SubagentTone.Working || tone == SubagentTone.NeedsAttention) &&
                subagent.isActive &&
                validThreadInstant(subagent.startedAt) != null
        }
    }
    val sharedNowMs = remember(anyTimedLive) { mutableLongStateOf(System.currentTimeMillis()) }
    if (anyTimedLive) {
        PlatformForegroundEffect(Unit) {
            while (isActive) {
                sharedNowMs.longValue = System.currentTimeMillis()
                delay(1_000L)
            }
        }
    }
    var stoppingIds by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(roster.subagents) {
        if (stoppingIds.isNotEmpty()) {
            val activeIds = roster.subagents.filter { it.isActive }.mapTo(HashSet()) { it.id }
            val next = stoppingIds.intersect(activeIds)
            if (next.size != stoppingIds.size) stoppingIds = next
        }
    }
    val anyFailed = remember(roster.subagents) { roster.subagents.any { it.status == "failed" } }
    val attentionCount = remember(roster.subagents) { roster.subagents.count { subagentPendingRequest(it) != null } }
    val hasSecret = remember(roster.subagents) { roster.subagents.any { subagentPendingRequest(it)?.isSecret == true } }
    val baseMeta = TrefoilType.meta
    val cardTitleStyle = remember(baseMeta) { baseMeta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold) }
    val cardModelStyle = remember(baseMeta) { baseMeta.copy(fontSize = 10.sp) }
    val cardDetailStyle = remember(baseMeta) { baseMeta.copy(fontSize = 10.5.sp) }
    val subtitle = when {
        attentionCount > 0 && hasSecret -> tr("$attentionCount requesting secret", "$attentionCount 个请求隐私密钥")
        attentionCount > 0 -> tr("$attentionCount need attention", "$attentionCount 个待处理")
        hasLive -> tr("${roster.liveCount}/${roster.subagents.size} running", "${roster.liveCount}/${roster.subagents.size} 运行中")
        else -> subagentPill(roster)?.let { localizedSubagentPillLabel(it.label) }
            ?: tr("${roster.subagents.size} agents", "共 ${roster.subagents.size} 个")
    }
    WatchPageScaffold(
        title = tr("Subagents", "子代理"),
        subtitle = subtitle,
        statusDotColor = when {
            attentionCount > 0 -> c.amber
            hasLive -> c.blue
            anyFailed -> c.red
            else -> c.accent
        },
        onBack = onClose,
        listState = listState,
        itemSpacing = 6.dp,
    ) {
        items(roster.subagents, key = { it.id }, contentType = { "subagent-card" }) { subagent ->
            val pending = remember(subagent) { subagentPendingRequest(subagent) }
            val tone = subagentTone(subagent)
            val accent = when (tone) {
                SubagentTone.Working -> c.blue
                SubagentTone.NeedsAttention -> c.amber
                SubagentTone.Completed -> c.accent
                SubagentTone.Failed -> c.red
                SubagentTone.Stopped -> c.muted
            }
            val title = remember(subagent.id, subagent.title, subagent.prompt) { subagentRowTitle(subagent) }
            val statusLabel = pending?.let { subagentPendingRequestLabel(it.kind) } ?: subagentStatusLabel(subagent.status)
            val workflowText = remember(subagent.workflow) { localizedSubagentWorkflowSummary(subagent) }
            val modelLine = remember(subagent.providerInstanceId, subagent.selectionInstanceId, subagent.model, subagent.selectionModel, subagent.selectionOptions, providers, models) {
                subagentModelLine(subagent, providers, models)
            }
            val detail = remember(subagent.status, subagent.progress, subagent.result, pending) {
                pending?.summary ?: subagentDetail(subagent) ?: pending?.let { subagentPendingRequestHint(it.kind) }
            }
            val openThreadId = remember(subagent.childThreadId) { subagentOpenThreadId(subagent) }
            val canOpen = openThreadId != null && onOpenSubagentThread != null
            val isStopping = subagent.id in stoppingIds && subagent.isActive
            val canStop = subagent.canStop && canWrite && onStopSubagent != null && !isStopping
            val showStop = canStop || isStopping
            val workflowAgents = subagent.workflow?.agents.orEmpty()

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (pending != null) c.amberSoft.copy(alpha = 0.45f) else c.s1,
                border = BorderStroke(
                    1.dp,
                    when (tone) {
                        SubagentTone.Working -> c.blue.copy(alpha = 0.65f)
                        SubagentTone.NeedsAttention -> c.amber.copy(alpha = 0.85f)
                        SubagentTone.Completed -> c.accent.copy(alpha = 0.42f)
                        SubagentTone.Failed -> c.red.copy(alpha = 0.55f)
                        SubagentTone.Stopped -> c.line
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (canOpen) {
                                    Modifier.clickable { onOpenSubagentThread?.invoke(openThreadId!!) }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(
                                start = 10.dp,
                                end = 10.dp,
                                top = 8.dp,
                                bottom = if (workflowAgents.isEmpty()) 8.dp else 5.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            when (tone) {
                                SubagentTone.Working -> WorkingSpinner(size = 11.dp, animated = !animationsOff)
                                SubagentTone.NeedsAttention -> Icon(
                                    if (pending?.isSecret == true) TfIcons.Lock else TfIcons.Agents,
                                    null,
                                    Modifier.size(12.dp),
                                    tint = c.amber,
                                )
                                SubagentTone.Completed -> Icon(TfIcons.Check, null, Modifier.size(12.dp), tint = c.accent)
                                SubagentTone.Failed -> Icon(TfIcons.Close, null, Modifier.size(12.dp), tint = c.red)
                                SubagentTone.Stopped -> Box(Modifier.size(7.dp).background(c.muted.copy(alpha = 0.6f), CircleShape))
                            }
                            Text(
                                text = title,
                                style = cardTitleStyle,
                                color = c.text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (showStop) {
                                WatchCompactStopSubagentButton(
                                    title = title,
                                    stopping = isStopping,
                                    animationsOff = animationsOff,
                                    onStop = {
                                        if (canStop) {
                                            val targetId = subagent.id
                                            stoppingIds = stoppingIds + targetId
                                            onStopSubagent?.invoke(targetId)
                                            scope.launch {
                                                delay(10_000L)
                                                stoppingIds = stoppingIds - targetId
                                            }
                                        }
                                    },
                                )
                            }
                            if (canOpen) {
                                Icon(TfIcons.ChevronRight, null, Modifier.size(13.dp), tint = c.muted)
                            }
                        }
                        WatchSubagentMetaLine(
                            subagent = subagent,
                            statusLabel = statusLabel,
                            workflowText = workflowText,
                            tone = tone,
                            accent = accent,
                            nowMsState = sharedNowMs,
                        )
                        if (!modelLine.isNullOrBlank()) {
                            Text(
                                text = modelLine,
                                style = cardModelStyle,
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!detail.isNullOrBlank()) {
                            Text(
                                text = detail,
                                style = cardDetailStyle,
                                color = c.text.copy(alpha = 0.82f),
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (workflowAgents.isNotEmpty()) {
                        WatchWorkflowMembersTree(
                            agents = workflowAgents,
                            providerInstanceId = subagent.providerInstanceId ?: subagent.selectionInstanceId,
                            models = models,
                            onOpenSubagentThread = onOpenSubagentThread,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Leaf composable for a subagent's live elapsed-time meta line: reads the parent-shared 1s clock
 * so N running subagents share a single coroutine instead of spawning N timers.
 */
@Composable
private fun WatchSubagentMetaLine(
    subagent: Subagent,
    statusLabel: String,
    workflowText: String?,
    tone: SubagentTone,
    accent: Color,
    nowMsState: State<Long>? = null,
) {
    val isLive = (tone == SubagentTone.Working || tone == SubagentTone.NeedsAttention) && subagent.isActive
    val nowMs = if (isLive && nowMsState != null) {
        nowMsState.value
    } else {
        remember(subagent.id) { System.currentTimeMillis() }
    }
    val elapsedText = remember(subagent, nowMs) {
        subagentElapsedMs(subagent, nowMs)?.let(::formatSubagentDuration)
    }
    val metaLine = remember(statusLabel, elapsedText, workflowText) {
        listOfNotNull(statusLabel, elapsedText, workflowText).joinToString(" · ")
    }
    val isEmphasized = tone == SubagentTone.Working || tone == SubagentTone.NeedsAttention
    val baseMeta = TrefoilType.meta
    val metaStyle = remember(baseMeta, isEmphasized) {
        baseMeta.copy(
            fontSize = 10.sp,
            fontWeight = if (isEmphasized) FontWeight.SemiBold else FontWeight.Normal,
            fontFeatureSettings = "tnum",
        )
    }
    if (metaLine.isNotEmpty()) {
        Text(
            text = metaLine,
            style = metaStyle,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Compact red Stop button for Watch subagent cards with a 36dp touch target around a 24dp visual circle.
 */
@Composable
private fun WatchCompactStopSubagentButton(
    title: String,
    stopping: Boolean,
    animationsOff: Boolean = false,
    onStop: () -> Unit,
) {
    val c = Tf.colors
    val label = if (stopping) tr("Stopping $title", "正在停止 $title") else tr("Stop $title", "停止 $title")
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(36.dp)
            .tactileSpringPress(enabled = !stopping, pressedScale = 0.90f)
            .clip(CircleShape)
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .then(
                if (!stopping) {
                    Modifier.clickable(role = Role.Button, onClickLabel = label, onClick = onStop)
                } else {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = {},
                    )
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .background(c.red.copy(alpha = if (stopping) 0.12f else 0.18f), CircleShape)
                .border(1.dp, c.red.copy(alpha = if (stopping) 0.30f else 0.55f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (stopping) {
                WorkingSpinner(size = 10.dp, color = c.red, animated = !animationsOff)
            } else {
                Icon(
                    imageVector = TfIcons.Stop,
                    contentDescription = null,
                    modifier = Modifier.size(10.dp),
                    tint = c.red,
                )
            }
        }
    }
}

/**
 * Compact pure-Compose Canvas tree of workflow member agents nested beneath a workflow card on Watch:
 * draws vertical trunk + rounded-L branches and terminates cleanly at the last member.
 */
@Composable
private fun WatchWorkflowMembersTree(
    agents: List<SubagentWorkflowAgent>,
    providerInstanceId: String?,
    models: List<ModelOption>,
    onOpenSubagentThread: ((String) -> Unit)?,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val activeLineColor = c.blue.copy(alpha = 0.45f)
    val inactiveLineColor = c.line
    val density = LocalDensity.current
    val strokeStyle = remember(density) {
        with(density) { Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round) }
    }
    val lastActiveIndex = remember(agents) {
        agents.indexOfLast { workflowAgentTone(it.state) == SubagentTone.Working }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        agents.forEachIndexed { index, member ->
            val isLast = index == agents.lastIndex
            val tone = workflowAgentTone(member.state)
            val branchActive = tone == SubagentTone.Working
            val nextSiblingsActive = index < lastActiveIndex
            val memberAccent = when (tone) {
                SubagentTone.Working -> c.blue
                SubagentTone.NeedsAttention -> c.amber
                SubagentTone.Completed -> c.accent
                SubagentTone.Failed -> c.red
                SubagentTone.Stopped -> c.muted
            }
            val memberTitle = remember(member.index, member.label) {
                formatSubagentDisplayTitle(member.label.trim().ifEmpty { l10n("Agent ${member.index + 1}", "代理 ${member.index + 1}") })
            }
            val memberStatus = workflowAgentStatusLabel(member.state)
            val memberModel = remember(member.model, providerInstanceId, models) {
                workflowAgentModelLabel(member.model, providerInstanceId, models)
            }
            val memberThreadId = member.childThreadId?.takeIf { it.isNotBlank() }
            val canOpenMember = memberThreadId != null && onOpenSubagentThread != null
            val elbow = remember { Path() }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .then(
                        if (canOpenMember) {
                            Modifier.clickable { onOpenSubagentThread?.invoke(memberThreadId!!) }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val strokePx = strokeStyle.width
                    val parentRawX = 15.dp.toPx()
                    val endRawX = 24.dp.toPx()
                    val nodeY = 12.dp.toPx().coerceAtMost(size.height / 2f)
                    val r = minOf(5.dp.toPx(), (endRawX - parentRawX).coerceAtLeast(0f), nodeY)
                    val isRtl = layoutDirection == LayoutDirection.Rtl
                    fun mapX(rawX: Float): Float = if (isRtl) size.width - rawX else rawX

                    val parentX = mapX(parentRawX)
                    val curveEndX = mapX(parentRawX + r)
                    val endX = mapX(endRawX)

                    if (!isLast) {
                        drawLine(
                            color = if (nextSiblingsActive) activeLineColor else inactiveLineColor,
                            start = Offset(parentX, nodeY),
                            end = Offset(parentX, size.height),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Butt,
                        )
                    }
                    elbow.reset()
                    elbow.moveTo(parentX, 0f)
                    elbow.lineTo(parentX, (nodeY - r).coerceAtLeast(0f))
                    elbow.quadraticTo(parentX, nodeY, curveEndX, nodeY)
                    elbow.lineTo(endX, nodeY)
                    drawPath(
                        path = elbow,
                        color = if (branchActive) activeLineColor else inactiveLineColor,
                        style = strokeStyle,
                    )
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 26.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(Modifier.size(10.dp), contentAlignment = Alignment.Center) {
                        when (tone) {
                            SubagentTone.Working -> WorkingSpinner(size = 8.dp, animated = !animationsOff)
                            SubagentTone.NeedsAttention -> Icon(TfIcons.Lock, null, Modifier.size(9.dp), tint = c.amber)
                            SubagentTone.Completed -> Icon(TfIcons.Check, null, Modifier.size(9.dp), tint = c.accent)
                            SubagentTone.Failed -> Icon(TfIcons.Close, null, Modifier.size(9.dp), tint = c.red)
                            SubagentTone.Stopped -> Box(Modifier.size(5.dp).background(c.muted.copy(alpha = 0.6f), CircleShape))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = memberTitle,
                            style = TrefoilType.meta.copy(
                                fontSize = 10.5.sp,
                                fontWeight = if (branchActive) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val memberMeta = listOfNotNull(
                            memberStatus,
                            memberModel,
                            member.phaseTitle?.trim()?.takeIf { it.isNotEmpty() },
                        ).joinToString(" · ")
                        Text(
                            text = memberMeta,
                            style = TrefoilType.meta.copy(fontSize = 9.5.sp),
                            color = if (branchActive || tone == SubagentTone.Failed) memberAccent else c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (canOpenMember) {
                        Icon(TfIcons.ChevronRight, null, Modifier.size(11.dp), tint = c.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchTodoChecklistOverlay(
    todoList: TodoListItem,
    onClose: () -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val listState = rememberLazyListState()
    val doneCount = remember(todoList.steps) { todoList.steps.count { it.status == "completed" } }
    val baseMeta = TrefoilType.meta
    val stepRunningStyle = remember(baseMeta) { baseMeta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold) }
    val stepNormalStyle = remember(baseMeta) { baseMeta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Normal) }
    WatchPageScaffold(
        title = tr("Tasks", "任务进度"),
        subtitle = "$doneCount/${todoList.steps.size}",
        statusDotColor = if (doneCount == todoList.steps.size) c.accent else c.blue,
        onBack = onClose,
        listState = listState,
        itemSpacing = 6.dp,
    ) {
        items(todoList.steps, key = { it.id }) { step ->
            val isDone = step.status == "completed"
            val isRunning = step.status == "running"
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = c.s1,
                border = BorderStroke(
                    1.dp,
                    when {
                        isRunning -> c.blue.copy(alpha = 0.6f)
                        isDone -> c.accent.copy(alpha = 0.4f)
                        else -> c.line
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    when {
                        isRunning -> WorkingSpinner(size = 12.dp, animated = !animationsOff)
                        isDone -> Icon(TfIcons.Check, null, Modifier.size(13.dp), tint = c.accent)
                        else -> Box(Modifier.size(7.dp).background(c.muted.copy(alpha = 0.5f), CircleShape))
                    }
                    Text(
                        text = step.text,
                        style = if (isRunning) stepRunningStyle else stepNormalStyle,
                        color = if (isDone) c.muted else c.text,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/**
 * Top status + clock indicator positioned cleanly inside the upper circular chord
 * (e.g. `● 需要审批 · 23:29`, `● 提问 · 23:30`, `● 运行中 · 23:26`).
 */
@Composable
private fun WatchTopStatusArcBar(
    statusText: String,
    dotColor: Color,
    working: Boolean,
    syncing: Boolean = false,
    contextWindow: ContextWindowUsage? = null,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val animationsOff = rememberAnimationsOff()
    val screenW = LocalWatchScreenMetrics.current.widthDp
    val hPad = if (env.isRound) watchRoundHorizontalInset(screenW, 20.dp) else 8.dp
    val topGradient = remember(c.bg) {
        Brush.verticalGradient(
            colors = listOf(c.bg.copy(alpha = 0.94f), c.bg.copy(alpha = 0.72f), Color.Transparent),
        )
    }
    val colorSpec = remember(animationsOff) {
        if (animationsOff) snap<Color>() else tween<Color>(180, easing = EmphasizedDecelerate)
    }
    val animatedDotColor = animateColorAsState(dotColor, animationSpec = colorSpec, label = "watchArcDotColor")
    val baseMeta = TrefoilType.meta
    val statusStyle = remember(baseMeta) { baseMeta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
    val sepStyle = remember(baseMeta) { baseMeta.copy(fontSize = 11.sp) }
    val clockStyle = remember(baseMeta) { baseMeta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium) }
    val ctxNormalStyle = remember(baseMeta) { baseMeta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium) }
    val ctxWarnStyle = remember(baseMeta) { baseMeta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(topGradient)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .clickable(onClick = onClick)
            .heightIn(min = if (env.isRound) 34.dp else 28.dp)
            .padding(
                start = hPad,
                end = hPad,
                top = if (env.isRound) 12.dp else 3.dp,
                bottom = 10.dp,
            ),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            when {
                syncing -> Md3MorphingLoadingIndicator(size = 13.dp, color = animatedDotColor.value)
                working -> WorkingSpinner(size = 10.dp, animated = !animationsOff)
                else -> Box(Modifier.size(6.dp).clip(CircleShape).drawBehind { drawRect(animatedDotColor.value) })
            }
            Text(
                text = statusText,
                style = statusStyle,
                color = animatedDotColor.value,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (contextWindow != null) {
                val tone = contextWindowTone(contextWindow.usedPercentage)
                val ctxColor = when (tone) {
                    ContextWindowTone.Normal -> c.muted
                    ContextWindowTone.Warning -> c.amber
                    ContextWindowTone.Critical -> c.red
                }
                Text(
                    text = "·",
                    style = sepStyle,
                    color = c.muted,
                )
                RollingNumericText(
                    text = contextWindowSummaryLabel(contextWindow),
                    style = if (tone == ContextWindowTone.Normal) ctxNormalStyle else ctxWarnStyle,
                    color = ctxColor,
                )
            }
            Text(
                text = "·",
                style = sepStyle,
                color = c.muted,
            )
            WatchClockText(
                style = clockStyle,
                color = c.text.copy(alpha = 0.9f),
            )
        }
    }
}

/**
 * Minimal auto-hiding bottom action pill for Watch conversations.
 * Appears only when revealed via swipe-down / bottom-edge overscroll and hides automatically on scroll-up / crown-down.
 * While working, offers both a compact red Stop circle AND a green Reply pill so users can steer or queue directly.
 */
@Composable
private fun WatchBottomActionPill(
    isWorking: Boolean,
    canWrite: Boolean,
    stopPending: Boolean,
    iconOnlyReply: Boolean = false,
    onStop: () -> Unit,
    onOpenReply: () -> Unit,
) {
    val c = Tf.colors
    val pillH = 26.dp
    val actionTextStyle = remember(TrefoilType.meta) {
        TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (iconOnlyReply) 4.dp else 5.dp),
    ) {
        if (isWorking) {
            Surface(
                modifier = Modifier
                    .tactileSpringPress(enabled = !stopPending, pressedScale = 0.92f)
                    .clip(CircleShape)
                    .clickable(enabled = !stopPending, onClick = onStop),
                shape = CircleShape,
                color = c.red.copy(alpha = 0.22f),
                border = BorderStroke(1.dp, c.red.copy(alpha = 0.65f)),
            ) {
                if (canWrite) {
                    Box(Modifier.size(pillH), contentAlignment = Alignment.Center) {
                        if (stopPending) {
                            CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = c.red)
                        } else {
                            Icon(TfIcons.Stop, tr("Stop", "停止"), Modifier.size(11.dp), tint = c.red)
                        }
                    }
                } else {
                    Row(
                        Modifier.height(pillH).padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (stopPending) {
                            CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = c.red)
                        } else {
                            Icon(TfIcons.Stop, tr("Stop", "停止"), Modifier.size(11.dp), tint = c.red)
                        }
                        Text(
                            text = if (stopPending) tr("Stopping", "停止中") else tr("Stop", "停止"),
                            style = actionTextStyle,
                            color = c.red,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        if (canWrite) {
            Surface(
                modifier = Modifier
                    .tactileSpringPress(pressedScale = 0.92f)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenReply),
                shape = CircleShape,
                color = c.accent,
                contentColor = c.onAccent,
            ) {
                if (iconOnlyReply) {
                    Box(Modifier.size(pillH), contentAlignment = Alignment.Center) {
                        Icon(TfIcons.Edit, tr("Reply", "回复"), Modifier.size(12.dp), tint = c.onAccent)
                    }
                } else {
                    Row(
                        Modifier.height(pillH).padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(TfIcons.Edit, tr("Reply", "回复"), Modifier.size(11.dp), tint = c.onAccent)
                        Text(
                            text = tr("Reply", "回复"),
                            style = actionTextStyle,
                            color = c.onAccent,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full-screen watch queued messages manager shown when tapping the bottom `待发 N` pill.
 */
@Composable
private fun WatchQueuedMessagesOverlay(
    queuedMessages: List<QueuedMessage>,
    queueHeld: Boolean,
    canWrite: Boolean,
    queueBusy: Boolean,
    onCancelQueued: (String) -> Unit,
    onSteerQueued: (String) -> Unit,
    onReorderQueued: (String, String?) -> Unit = { _, _ -> },
    onResumeQueue: () -> Unit,
    onEditQueued: ((String, String) -> Unit)?,
    onOpenReply: () -> Unit,
    onClose: () -> Unit,
) {
    val c = Tf.colors
    val listState = rememberLazyListState()
    WatchPageScaffold(
        title = tr("Queued", "待发送消息"),
        subtitle = if (queueHeld) tr("Paused · ${queuedMessages.size}", "已暂停 · ${queuedMessages.size} 条")
        else tr("${queuedMessages.size} pending", "共 ${queuedMessages.size} 条"),
        statusDotColor = if (queueHeld) c.amber else c.accent,
        onBack = onClose,
        listState = listState,
        itemSpacing = 7.dp,
    ) {
        if (queueHeld) {
            item(key = "queue-held-banner", contentType = "banner") {
                WatchActionPill(
                    label = tr("Resume queue", "恢复待发队列"),
                    subtitle = tr("Paused after interruption", "队列已暂停，点此继续自动发送"),
                    icon = TfIcons.Refresh,
                    containerColor = c.amber.copy(alpha = 0.20f),
                    contentColor = c.amber,
                    borderColor = c.amber.copy(alpha = 0.65f),
                    enabled = canWrite && !queueBusy,
                    onClick = onResumeQueue,
                )
            }
        }
        if (queuedMessages.isEmpty()) {
            item(key = "queue-empty", contentType = "empty") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = c.s1,
                    border = BorderStroke(1.dp, c.line),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = tr("No queued messages right now.", "当前没有待发送消息。"),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                        color = c.muted,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        } else {
            itemsIndexed(queuedMessages, key = { _, it -> it.runId }, contentType = { _, _ -> "queued-card" }) { index, queued ->
                val moves = queuedRunMoves(queuedMessages, index)
                WatchQueuedMessageCard(
                    queued = queued,
                    canWrite = canWrite,
                    queueBusy = queueBusy,
                    moves = moves,
                    onSteerQueued = onSteerQueued,
                    onReorderQueued = onReorderQueued,
                    onCancelQueued = onCancelQueued,
                    onEditQueued = onEditQueued,
                )
            }
        }
        if (canWrite) {
            item(key = "queue-add-more", contentType = "action") {
                WatchActionPill(
                    label = tr("Add message", "继续添加消息"),
                    icon = TfIcons.Plus,
                    containerColor = c.accent.copy(alpha = 0.18f),
                    contentColor = c.accent,
                    borderColor = c.accent.copy(alpha = 0.55f),
                    onClick = onOpenReply,
                )
            }
        }
    }
}

/**
 * Reusable watch card for a single queued follow-up message: displays text plus
 * "Send now" (steer), inline "Edit", and "Remove" actions.
 */
@Composable
private fun WatchQueuedMessageCard(
    queued: QueuedMessage,
    canWrite: Boolean,
    queueBusy: Boolean,
    moves: QueuedMoves = QueuedMoves.None,
    onSteerQueued: (String) -> Unit,
    onReorderQueued: (String, String?) -> Unit = { _, _ -> },
    onCancelQueued: (String) -> Unit,
    onEditQueued: ((String, String) -> Unit)?,
) {
    val c = Tf.colors
    val displayText = remember(queued.text) { assistantCitationsToPlainText(queued.text) }
    var editing by remember(queued.runId) { mutableStateOf(false) }
    var draftText by remember(queued.runId) { mutableStateOf(queued.text) }
    val enabled = canWrite && !queueBusy

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, if (editing) c.accent.copy(alpha = 0.7f) else c.line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (editing) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = c.s2,
                    border = BorderStroke(1.dp, c.accent.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                ) {
                    Box(Modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
                        BasicTextField(
                            value = draftText,
                            onValueChange = { draftText = it },
                            enabled = enabled,
                            maxLines = 4,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, color = c.text),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        modifier = Modifier
                            .height(26.dp)
                            .tactileSpringPress(enabled = enabled && draftText.isNotBlank(), pressedScale = 0.92f)
                            .clip(CircleShape)
                            .clickable(enabled = enabled && draftText.isNotBlank()) {
                                val trimmed = draftText.trim()
                                if (trimmed.isNotEmpty()) {
                                    onEditQueued?.invoke(queued.runId, trimmed)
                                    editing = false
                                }
                            },
                        shape = CircleShape,
                        color = if (enabled && draftText.isNotBlank()) c.accent else c.accent.copy(alpha = 0.45f),
                        contentColor = c.onAccent,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(TfIcons.Check, null, Modifier.size(11.dp), tint = c.onAccent)
                            Text(
                                text = tr("Save", "保存"),
                                style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                color = c.onAccent,
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .height(26.dp)
                            .tactileSpringPress(pressedScale = 0.92f)
                            .clip(CircleShape)
                            .clickable {
                                draftText = queued.text
                                editing = false
                            },
                        shape = CircleShape,
                        color = c.s2,
                        contentColor = c.muted,
                    ) {
                        Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = tr("Cancel", "取消"),
                                style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                                color = c.muted,
                            )
                        }
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = TfIcons.Check,
                        contentDescription = null,
                        modifier = Modifier.padding(top = 2.dp).size(12.dp),
                        tint = c.muted,
                    )
                    Text(
                        text = displayText,
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                        color = c.text,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (moves != QueuedMoves.None) {
                        val upEnabled = enabled && moves.up != null
                        val downEnabled = enabled && moves.down != null
                        Surface(
                            modifier = Modifier
                                .size(32.dp)
                                .tactileSpringPress(enabled = upEnabled, pressedScale = 0.90f)
                                .clip(CircleShape)
                                .clickable(enabled = upEnabled) {
                                    moves.up?.let { onReorderQueued(queued.runId, it.beforeRunId) }
                                },
                            shape = CircleShape,
                            color = c.s2,
                            border = BorderStroke(1.dp, if (upEnabled) c.line else c.line.copy(alpha = 0.4f)),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = TfIcons.ArrowUp,
                                    contentDescription = tr("Move up", "上移"),
                                    modifier = Modifier.size(14.dp),
                                    tint = if (upEnabled) c.text else c.muted.copy(alpha = 0.4f),
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .size(32.dp)
                                .tactileSpringPress(enabled = downEnabled, pressedScale = 0.90f)
                                .clip(CircleShape)
                                .clickable(enabled = downEnabled) {
                                    moves.down?.let { onReorderQueued(queued.runId, it.beforeRunId) }
                                },
                            shape = CircleShape,
                            color = c.s2,
                            border = BorderStroke(1.dp, if (downEnabled) c.line else c.line.copy(alpha = 0.4f)),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = TfIcons.ArrowDown,
                                    contentDescription = tr("Move down", "下移"),
                                    modifier = Modifier.size(14.dp),
                                    tint = if (downEnabled) c.text else c.muted.copy(alpha = 0.4f),
                                )
                            }
                        }
                    }
                    if (queued.canSendNow) {
                        Surface(
                            modifier = Modifier
                                .height(25.dp)
                                .tactileSpringPress(enabled = enabled, pressedScale = 0.92f)
                                .clip(CircleShape)
                                .clickable(enabled = enabled) { onSteerQueued(queued.runId) },
                            shape = CircleShape,
                            color = c.accent.copy(alpha = 0.20f),
                            border = BorderStroke(1.dp, c.accent.copy(alpha = 0.65f)),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(TfIcons.Steer, null, Modifier.size(11.dp), tint = c.accent)
                                Text(
                                    text = tr("Send now", "立即发送"),
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = c.accent,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    if (onEditQueued != null) {
                        Surface(
                            modifier = Modifier
                                .height(25.dp)
                                .tactileSpringPress(enabled = enabled, pressedScale = 0.92f)
                                .clip(CircleShape)
                                .clickable(enabled = enabled) {
                                    draftText = queued.text
                                    editing = true
                                },
                            shape = CircleShape,
                            color = c.s2,
                            border = BorderStroke(1.dp, c.line),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(TfIcons.Edit, null, Modifier.size(11.dp), tint = c.text)
                                Text(
                                    text = tr("Edit", "编辑"),
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                                    color = c.text,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .height(25.dp)
                            .tactileSpringPress(enabled = enabled, pressedScale = 0.92f)
                            .clip(CircleShape)
                            .clickable(enabled = enabled) { onCancelQueued(queued.runId) },
                        shape = CircleShape,
                        color = c.red.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, c.red.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(TfIcons.Close, null, Modifier.size(11.dp), tint = c.red)
                            Text(
                                text = tr("Remove", "移除"),
                                style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                                color = c.red,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Watch conversation screen: directly delegates to the full native [Conversation] composable so
 * every bit of phone timeline rendering is preserved intact on top of a solid theme Surface.
 */
@Composable
internal fun WatchConversationScreen(
    state: ClientState,
    threadId: String,
    draft: ThreadDraft? = null,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onRespond: (String, String, Map<String, List<String>>) -> Unit,
    onLoadActivity: (String) -> Unit,
    fileDownloadUi: FileDownloadUi,
    history: ThreadHistoryState,
    onLoadEarlierHistory: () -> Unit,
    onSetRuntimeMode: (RuntimeMode) -> Unit,
    onSetModel: (ModelOption) -> Unit,
    onSetModelOption: (String, Any) -> Unit,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit,
    sendFailed: Flow<Unit> = emptyFlow(),
    otherNeedsYou: Int = 0,
    composerDrafts: ComposerDraftUi = ComposerDraftUi(),
    composerAttachments: ComposerAttachmentUi = ComposerAttachmentUi(),
    submitMessage: (ComposerSubmission, FollowUpMode?) -> Unit = { s, _ -> onSend(s.text) },
    sendOutcomes: Map<String, SendOutcome> = emptyMap(),
    sendsInFlight: Set<String> = emptySet(),
    onConsumeSendOutcome: (String) -> Unit = {},
    stopPendingKeys: Set<String> = emptySet(),
    queueOperationKeys: Set<String> = emptySet(),
    onCancelQueued: (String) -> Unit = {},
    onSteerQueued: (String) -> Unit = {},
    onReorderQueued: (String, String?) -> Unit = { _, _ -> },
    onResumeQueue: () -> Unit = {},
    promptSuggestions: PromptSuggestionUi = PromptSuggestionUi(),
    onOpenThread: ((String) -> Unit)? = null,
    onBack: () -> Unit,
    onOpenReply: () -> Unit,
    onOpenThreadInfo: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onStopSubagent: ((String) -> Unit)? = null,
) {
    val chrome = remember(threadId, onOpenReply, onOpenModelPicker, onOpenThreadInfo, onBack, onStop) {
        WatchConversationChrome(
            onOpenReply = onOpenReply,
            onOpenModelPicker = onOpenModelPicker,
            onOpenThreadInfo = onOpenThreadInfo,
            onBack = onBack,
            onStop = onStop,
        )
    }

    val thread = remember(state.threads, threadId) { state.threads.firstOrNull { it.id == threadId } }
    val pendingRequest = remember(state.requests) { state.requests.firstOrNull { it.canApprove } }
    val isWorking = state.activeRunId != null || (thread != null && threadIsWorking(thread))
    val isStopPending = stopKey(state.environment?.id, threadId) in stopPendingKeys
    val dockedTodoList = remember(state.activities, state.messages, state.activeRunId, state.runs) {
        resolveDockedTodoActivity(state.activities, state.messages, state.activeRunId, state.runs)?.todoList
    }
    val workStartedAt = remember(thread, state.activeRunId, state.runs) {
        val activeRunStart = state.runs.firstOrNull { it.id == state.activeRunId }?.startedAt?.let(::validThreadInstant)
        activeRunStart ?: thread?.let { threadWorkStartedAt(it)?.let(::validThreadInstant) }
    }
    val subagentRoster = remember(state.subagents, state.threads, state.runs, state.childApprovals) {
        val eff = effectiveSubagents(state.subagents, state.threads, state.childApprovals)
        subagentRoster(state.runs, eff)
    }
    val isArchived = thread != null && (thread.archived || thread.archivedAt != null)
    val activeDraft = draft?.takeIf { it.threadId == threadId }
    val canWrite = !isArchived && state.connection == ConnectionStatus.Connected &&
        (if (activeDraft != null) state.canLaunchThreads else state.canWrite)
    val queueBusy = stopKey(state.environment?.id, threadId) in queueOperationKeys
    val onEditQueued = LocalConversationExtras.current.onEditQueuedMessage
    val liveStatus = remember(
        workStartedAt,
        dockedTodoList,
        subagentRoster,
        state.providers,
        state.models,
        onOpenThread,
        onStopSubagent,
        state.queuedMessages,
        state.queueHeld,
        queueBusy,
        canWrite,
        onCancelQueued,
        onSteerQueued,
        onReorderQueued,
        onResumeQueue,
        onEditQueued,
    ) {
        WatchLiveStatusOverlay(
            workStartedAt = workStartedAt,
            todoList = dockedTodoList,
            subagentRoster = subagentRoster,
            providers = state.providers,
            models = state.models,
            onOpenSubagentThread = onOpenThread,
            onStopSubagent = onStopSubagent,
            queuedMessages = state.queuedMessages,
            queueHeld = state.queueHeld,
            queueBusy = queueBusy,
            canWrite = canWrite,
            onCancelQueued = onCancelQueued,
            onSteerQueued = onSteerQueued,
            onReorderQueued = onReorderQueued,
            onResumeQueue = onResumeQueue,
            onEditQueued = onEditQueued,
        )
    }

    val animationsOff = rememberAnimationsOff()
    val hasRunningTodo = remember(dockedTodoList) {
        dockedTodoList?.steps?.any { it.status == "running" } == true
    }
    val hasLiveSubagent = subagentRoster != null && subagentRoster.liveCount > 0
    val syncingConversation = conversationSyncing(state, isDraft = activeDraft != null)
    val statusKind = when {
        state.connection == ConnectionStatus.Connecting || state.connection == ConnectionStatus.Reconnecting -> WatchChatStatusKind.Syncing
        state.connection != ConnectionStatus.Connected -> WatchChatStatusKind.Disconnected
        pendingRequest != null && pendingRequest.questions.isNotEmpty() -> WatchChatStatusKind.NeedsQuestion
        pendingRequest != null -> WatchChatStatusKind.NeedsApproval
        isWorking -> WatchChatStatusKind.Working
        syncingConversation -> WatchChatStatusKind.Syncing
        else -> WatchChatStatusKind.Idle
    }
    val hasActiveSpinners = !animationsOff && (isWorking || statusKind == WatchChatStatusKind.Syncing || hasRunningTodo || hasLiveSubagent)
    val sharedSpinnerAngle = rememberSharedWorkingSpinnerAngle(hasActiveSpinners)
    val contextWindow = if (activeDraft == null) state.contextWindow else null
    val chromeState = remember(statusKind, canWrite, isStopPending, contextWindow) {
        WatchChatChromeState(
            statusKind = statusKind,
            canWrite = canWrite,
            stopPending = isStopPending,
            contextWindow = contextWindow,
        )
    }

    CompositionLocalProvider(
        LocalWatchConversationChrome provides chrome,
        LocalWatchChatChromeState provides chromeState,
        LocalWatchLiveStatus provides liveStatus,
        LocalSharedWorkingSpinnerAngle provides sharedSpinnerAngle,
        LocalCompactHeight provides true,
    ) {
        Conversation(
            rawState = state,
            send = onSend,
            interrupt = onStop,
            respond = onRespond,
            onLoadActivity = onLoadActivity,
            fileDownloadUi = fileDownloadUi,
            history = history,
            onLoadEarlierHistory = onLoadEarlierHistory,
            draft = activeDraft,
            onSetRuntimeMode = onSetRuntimeMode,
            onSetModel = onSetModel,
            onSetModelOption = onSetModelOption,
            onSetModelFavorite = onSetModelFavorite,
            sendFailed = sendFailed,
            onBack = onBack,
            otherNeedsYou = otherNeedsYou,
            composerDrafts = composerDrafts,
            composerAttachments = composerAttachments,
            submitMessage = submitMessage,
            sendOutcomes = sendOutcomes,
            sendsInFlight = sendsInFlight,
            onConsumeSendOutcome = onConsumeSendOutcome,
            stopPendingKeys = stopPendingKeys,
            queueOperationKeys = queueOperationKeys,
            onCancelQueued = onCancelQueued,
            onSteerQueued = onSteerQueued,
            onReorderQueued = onReorderQueued,
            onResumeQueue = onResumeQueue,
            promptSuggestions = promptSuggestions,
            onOpenThread = onOpenThread,
        )
    }
}

/**
 * Compact floating single-row header for Watch conversations (shown on swipe-down or tapping top status).
 * Keeps circular bezel insets safe and includes Back, Reply, and Details triggers.
 */
@Composable
internal fun WatchCompactChatHeader(
    title: String,
    working: Boolean,
    startingLabel: String?,
    canWrite: Boolean = true,
    onBack: () -> Unit,
    onDismiss: () -> Unit = {},
    onOpenReply: () -> Unit,
    onOpenThreadInfo: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val screenW = LocalWatchScreenMetrics.current.widthDp
    val sidePad = if (env.isRound) watchRoundHorizontalInset(screenW, 28.dp) else 8.dp
    val topPad = if (env.isRound) 22.dp else 4.dp
    Box(
        Modifier
            .fillMaxWidth()
            .background(c.bg.copy(alpha = 0.96f))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = sidePad, end = sidePad, top = topPad, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .size(32.dp)
                        .tactileSpringPress(pressedScale = 0.90f)
                        .clip(CircleShape)
                        .background(c.s2)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TfIcons.Back, tr("Back", "返回"), Modifier.size(15.dp), tint = c.text)
                }
                Text(
                    text = if (working && !startingLabel.isNullOrBlank()) "$title · $startingLabel" else title,
                    style = TrefoilType.rowTitle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable(onClick = onDismiss),
                )
                if (canWrite) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .tactileSpringPress(pressedScale = 0.90f)
                            .clip(CircleShape)
                            .background(c.accent.copy(alpha = 0.20f))
                            .clickable(onClick = onOpenReply),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(TfIcons.Edit, tr("Reply", "回复"), Modifier.size(14.dp), tint = c.accent)
                    }
                }
                Box(
                    Modifier
                        .size(32.dp)
                        .tactileSpringPress(pressedScale = 0.90f)
                        .clip(CircleShape)
                        .background(c.s2)
                        .clickable(onClick = onOpenThreadInfo),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TfIcons.More, tr("Details", "详情"), Modifier.size(14.dp), tint = c.text)
                }
            }
            HorizontalDivider(color = c.line.copy(alpha = 0.65f))
        }
    }
}

/**
 * Dedicated full-screen watch reply screen (spacious input + file/image attachments +
 * Steer vs Queue delivery choice while running + live queued messages manager + vertical quick phrases).
 */
@Composable
internal fun WatchReplyScreen(
    state: ClientState,
    threadId: String,
    draft: ThreadDraft? = null,
    composerAttachments: ComposerAttachmentUi = ComposerAttachmentUi(),
    submitMessage: (ComposerSubmission, FollowUpMode?) -> Unit = { _, _ -> },
    sendOutcomes: Map<String, SendOutcome> = emptyMap(),
    sendsInFlight: Set<String> = emptySet(),
    onConsumeSendOutcome: (String) -> Unit = {},
    sendFailed: Flow<Unit> = emptyFlow(),
    onSendDraftWithAttachments: ((String, List<PendingComposerAttachment>, String?) -> Unit)? = null,
    queueOperationKeys: Set<String> = emptySet(),
    onCancelQueued: (String) -> Unit = {},
    onSteerQueued: (String) -> Unit = {},
    onReorderQueued: (String, String?) -> Unit = { _, _ -> },
    onResumeQueue: () -> Unit = {},
    onBack: () -> Unit,
    onSend: (String) -> Unit,
) {
    val c = Tf.colors
    val listState = rememberLazyListState()
    val templates = LocalPromptTemplates.current.templates
    val isDraft = draft != null
    val thread = remember(state.threads, threadId) { state.threads.firstOrNull { it.id == threadId } }
    val draftProjectTitle = remember(state.projects, draft?.projectId) {
        draft?.projectId?.let { pid -> state.projects.firstOrNull { it.id == pid }?.title }
    }
    var text by rememberSaveable(threadId) { mutableStateOf("") }
    var pendingSubmissionId by rememberSaveable(threadId) { mutableStateOf<String?>(null) }
    var pendingDraftSend by remember(threadId) { mutableStateOf(false) }
    var pendingWasQuickPhrase by remember(threadId) { mutableStateOf(false) }
    var localSendError by remember(threadId) { mutableStateOf<String?>(null) }
    val latestOnBack by rememberUpdatedState(onBack)
    val latestOnConsumeSendOutcome by rememberUpdatedState(onConsumeSendOutcome)
    val latestStateError by rememberUpdatedState(state.error)

    val canSend = state.connection == ConnectionStatus.Connected &&
        (if (isDraft) state.canLaunchThreads else state.canWrite)
    val isRunningFollowUp = !isDraft && state.runningFollowUp(isDraft = false)
    val canSteerNow = isRunningFollowUp && state.canSteer
    val canAttach = !isDraft || onSendDraftWithAttachments != null
    val queueBusy = stopKey(state.environment?.id, threadId) in queueOperationKeys
    val onEditQueued = LocalConversationExtras.current.onEditQueuedMessage
    var quickPhraseQueue by rememberSaveable(threadId) { mutableStateOf(false) }

    val sending = pendingDraftSend ||
        (pendingSubmissionId != null && (pendingSubmissionId in sendsInFlight || pendingSubmissionId !in sendOutcomes))

    LaunchedEffect(pendingSubmissionId, sendOutcomes) {
        val id = pendingSubmissionId ?: return@LaunchedEffect
        val outcome = sendOutcomes[id] ?: return@LaunchedEffect
        latestOnConsumeSendOutcome(id)
        pendingSubmissionId = null
        when (outcome) {
            SendOutcome.Accepted -> {
                if (!pendingWasQuickPhrase) text = ""
                pendingWasQuickPhrase = false
                localSendError = null
                latestOnBack()
            }
            SendOutcome.Failed -> {
                pendingWasQuickPhrase = false
                localSendError = latestStateError?.takeIf { it.isNotBlank() }
                    ?: l10n("Message could not be sent. Please try again.", "消息发送失败，请重试。")
            }
        }
    }

    LaunchedEffect(sendFailed) {
        sendFailed.collect {
            if (pendingDraftSend) {
                pendingDraftSend = false
                pendingWasQuickPhrase = false
                localSendError = latestStateError?.takeIf { it.isNotBlank() }
                    ?: l10n("Message could not be sent. Please try again.", "消息发送失败，请重试。")
            }
        }
    }

    LaunchedEffect(draft, pendingDraftSend) {
        if (pendingDraftSend && draft == null) {
            if (!pendingWasQuickPhrase) text = ""
            pendingDraftSend = false
            pendingWasQuickPhrase = false
            localSendError = null
            latestOnBack()
        }
    }

    val attachmentKey = remember(state.environment?.id, threadId) {
        state.environment?.id?.let { "$it:$threadId" } ?: threadId
    }
    val pendingAttachments = if (canAttach) composerAttachments.pendingForKey(attachmentKey) else emptyList()
    val pickFiles = rememberPlatformMultiFilePicker { uris ->
        if (uris.isNotEmpty()) composerAttachments.onAddUris(attachmentKey, uris)
    }

    fun dispatchMessage(
        rawText: String,
        attachments: List<PendingComposerAttachment>,
        mode: FollowUpMode?,
        isQuickPhrase: Boolean = false,
    ) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        if (sending) return
        localSendError = null
        pendingWasQuickPhrase = isQuickPhrase
        if (isDraft) {
            pendingDraftSend = true
            if (attachments.isNotEmpty() && onSendDraftWithAttachments != null) {
                onSendDraftWithAttachments(trimmed, attachments, attachmentKey)
            } else {
                onSend(trimmed)
            }
        } else {
            val submission = newSubmission(
                state = state.copy(selectedThreadId = threadId),
                text = trimmed,
                attachments = attachments,
                attachmentKey = attachmentKey,
            )
            pendingSubmissionId = submission.id
            submitMessage(submission, mode)
        }
    }

    WatchPageScaffold(
        title = tr("Reply", "回复"),
        subtitle = thread?.title?.takeIf { it.isNotBlank() } ?: draftProjectTitle,
        statusDotColor = when {
            sending -> c.amber
            isRunningFollowUp -> c.blue
            else -> c.accent
        },
        onBack = onBack,
        listState = listState,
        itemSpacing = 8.dp,
    ) {
        if (sending) {
            item(key = "reply-sending-bar", contentType = "progress") {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = c.accent, trackColor = c.s2)
            }
        }
        localSendError?.let { err ->
            item(key = "reply-send-err", contentType = "error") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.red.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, c.red.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        style = TrefoilType.meta.copy(fontSize = 11.sp),
                        color = c.red,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }
        item(key = "reply-input", contentType = "input") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = c.s1,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(
                            text = composerPlaceholder(state, isDraft = isDraft),
                            style = TrefoilType.meta.copy(fontSize = 12.5.sp),
                            color = c.muted,
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = {
                            text = it
                            if (localSendError != null) localSendError = null
                        },
                        enabled = canSend && !sending && !composerAttachments.uploading,
                        maxLines = 4,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, color = c.text),
                        cursorBrush = SolidColor(c.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        if (canAttach) {
            item(key = "reply-attach", contentType = "action") {
                WatchActionPill(
                    label = if (pendingAttachments.isEmpty()) tr("Add attachment", "添加附件 / 图片") else tr("Add more (${pendingAttachments.size})", "继续添加附件（已选 ${pendingAttachments.size}）"),
                    icon = TfIcons.Attach,
                    enabled = canSend && !sending && !composerAttachments.uploading,
                    onClick = pickFiles,
                )
            }
        }
        if (composerAttachments.uploading) {
            val progress = composerAttachments.uploadProgress
            item(key = "reply-upload-progress", contentType = "progress") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.s1,
                    border = BorderStroke(1.dp, c.blue.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        RollingNumericText(
                            text = if (progress != null) tr("Uploading ${progress.fileName} (${progress.percent}%)", "正在上传 ${progress.fileName}（${progress.percent}%）") else tr("Uploading attachments…", "正在上传附件…"),
                            style = TrefoilType.meta.copy(fontSize = 11.sp),
                            color = c.blue,
                            overflow = TextOverflow.Ellipsis,
                            allowTrailingEllipsis = true,
                        )
                        LinearProgressIndicator(
                            progress = { progress?.fraction ?: 0f },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                            color = c.blue,
                            trackColor = c.s2,
                        )
                    }
                }
            }
        }
        composerAttachments.error?.takeIf { it.isNotBlank() }?.let { err ->
            item(key = "reply-attach-err", contentType = "error") {
                Text(err, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.red)
            }
        }
        if (pendingAttachments.isNotEmpty()) {
            items(pendingAttachments, key = { "watch-att:${it.localId}" }, contentType = { "attachment" }) { att ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.s1,
                    border = BorderStroke(1.dp, c.line),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(TfIcons.Attach, null, Modifier.size(13.dp), tint = c.accent)
                        Text(
                            text = att.spec.name,
                            style = TrefoilType.meta.copy(fontSize = 11.sp),
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(c.s2)
                                .clickable(enabled = !sending && !composerAttachments.uploading) {
                                    composerAttachments.onRemove(attachmentKey, att.localId)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(TfIcons.Close, tr("Remove", "移除"), Modifier.size(12.dp), tint = c.muted)
                        }
                    }
                }
            }
        }

        val hasPayload = text.isNotBlank() || pendingAttachments.isNotEmpty()
        val sendEnabled = canSend && !sending && !composerAttachments.uploading && hasPayload
        if (isRunningFollowUp) {
            if (canSteerNow) {
                item(key = "reply-send-steer", contentType = "send") {
                    WatchActionPill(
                        label = when {
                            sending -> tr("Sending…", "发送中…")
                            pendingAttachments.isNotEmpty() -> tr("Send now (${pendingAttachments.size} files)", "直接发送（含 ${pendingAttachments.size} 附件）")
                            else -> tr("Send now (Steer)", "直接发送（转向）")
                        },
                        subtitle = tr("Insert into current run", "立即插入当前运行中"),
                        icon = TfIcons.Steer,
                        containerColor = c.accent,
                        contentColor = c.onAccent,
                        enabled = sendEnabled,
                        onClick = { dispatchMessage(text, pendingAttachments, FollowUpMode.Steer) },
                    )
                }
            }
            item(key = "reply-send-queue", contentType = "send") {
                val primaryQueue = !canSteerNow
                WatchActionPill(
                    label = when {
                        sending -> tr("Sending…", "发送中…")
                        pendingAttachments.isNotEmpty() -> tr("Add to queue (${pendingAttachments.size} files)", "发到待发列表（含 ${pendingAttachments.size} 附件）")
                        else -> tr("Add to queue", "发到待发列表")
                    },
                    subtitle = tr("Send after current turn", "等当前轮次完成后自动发送"),
                    icon = TfIcons.Queue,
                    containerColor = if (primaryQueue) c.accent else c.blue.copy(alpha = 0.20f),
                    contentColor = if (primaryQueue) c.onAccent else c.blue,
                    borderColor = if (primaryQueue) null else c.blue.copy(alpha = 0.6f),
                    enabled = sendEnabled,
                    onClick = { dispatchMessage(text, pendingAttachments, FollowUpMode.Queue) },
                )
            }
        } else {
            item(key = "reply-send", contentType = "send") {
                WatchActionPill(
                    label = when {
                        sending -> tr("Sending…", "发送中…")
                        pendingAttachments.isNotEmpty() -> tr("Send with ${pendingAttachments.size} file(s)", "发送（含 ${pendingAttachments.size} 个附件）")
                        else -> tr("Send", "发送")
                    },
                    icon = TfIcons.Send,
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    enabled = sendEnabled,
                    onClick = { dispatchMessage(text, pendingAttachments, null) },
                )
            }
        }

        if (!isDraft && (state.queuedMessages.isNotEmpty() || state.queueHeld)) {
            item(key = "reply-queued-header", contentType = "section") {
                WatchSectionTitle(
                    if (state.queueHeld) tr("Queued (paused · ${state.queuedMessages.size})", "待发送消息（已暂停 · ${state.queuedMessages.size}）")
                    else tr("Queued (${state.queuedMessages.size})", "待发送消息（${state.queuedMessages.size}）"),
                )
            }
            if (state.queueHeld) {
                item(key = "reply-queued-resume", contentType = "banner") {
                    WatchActionPill(
                        label = tr("Resume queue", "恢复待发队列"),
                        icon = TfIcons.Refresh,
                        containerColor = c.amber.copy(alpha = 0.20f),
                        contentColor = c.amber,
                        borderColor = c.amber.copy(alpha = 0.65f),
                        enabled = canSend && !queueBusy,
                        onClick = onResumeQueue,
                    )
                }
            }
            itemsIndexed(state.queuedMessages, key = { _, it -> "reply-queued:${it.runId}" }, contentType = { _, _ -> "queued-card" }) { index, queued ->
                val moves = queuedRunMoves(state.queuedMessages, index)
                WatchQueuedMessageCard(
                    queued = queued,
                    canWrite = canSend,
                    queueBusy = queueBusy,
                    moves = moves,
                    onSteerQueued = onSteerQueued,
                    onReorderQueued = onReorderQueued,
                    onCancelQueued = onCancelQueued,
                    onEditQueued = onEditQueued,
                )
            }
        }

        if (templates.isNotEmpty()) {
            item(key = "reply-quick-header", contentType = "section") {
                WatchSectionTitle(tr("Quick phrases", "快捷短语"))
            }
            if (isRunningFollowUp && canSteerNow) {
                item(key = "reply-quick-mode", contentType = "toggle") {
                    val animationsOff = rememberAnimationsOff()
                    val colorSpec = remember(animationsOff) {
                        if (animationsOff) snap<Color>() else tween<Color>(160, easing = EmphasizedDecelerate)
                    }
                    val steerSelected = !quickPhraseQueue
                    val steerBg by animateColorAsState(if (steerSelected) c.accent.copy(alpha = 0.22f) else c.s1, colorSpec, label = "watchSteerBg")
                    val steerBorder by animateColorAsState(if (steerSelected) c.accent else c.line, colorSpec, label = "watchSteerBorder")
                    val steerText by animateColorAsState(if (steerSelected) c.accent else c.muted, colorSpec, label = "watchSteerText")
                    val queueBg by animateColorAsState(if (quickPhraseQueue) c.blue.copy(alpha = 0.22f) else c.s1, colorSpec, label = "watchQueueBg")
                    val queueBorder by animateColorAsState(if (quickPhraseQueue) c.blue else c.line, colorSpec, label = "watchQueueBorder")
                    val queueText by animateColorAsState(if (quickPhraseQueue) c.blue else c.muted, colorSpec, label = "watchQueueText")
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Surface(
                            onClick = { quickPhraseQueue = false },
                            shape = CircleShape,
                            color = steerBg,
                            border = BorderStroke(1.dp, steerBorder),
                            modifier = Modifier.weight(1f).tactileSpringPress(pressedScale = 0.94f),
                        ) {
                            Box(Modifier.padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = tr("Direct send", "直发：转向"),
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = if (steerSelected) FontWeight.SemiBold else FontWeight.Normal),
                                    color = steerText,
                                    maxLines = 1,
                                )
                            }
                        }
                        Surface(
                            onClick = { quickPhraseQueue = true },
                            shape = CircleShape,
                            color = queueBg,
                            border = BorderStroke(1.dp, queueBorder),
                            modifier = Modifier.weight(1f).tactileSpringPress(pressedScale = 0.94f),
                        ) {
                            Box(Modifier.padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = tr("To queue", "直发：待发"),
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = if (quickPhraseQueue) FontWeight.SemiBold else FontWeight.Normal),
                                    color = queueText,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
            items(templates, key = { it.id }, contentType = { "quick-phrase" }) { tpl ->
                val quickFollowUp = when {
                    !isRunningFollowUp -> null
                    !canSteerNow || quickPhraseQueue -> FollowUpMode.Queue
                    else -> FollowUpMode.Steer
                }
                WatchActionPill(
                    label = tpl.title,
                    subtitle = if (tpl.sendImmediately) {
                        when (quickFollowUp) {
                            FollowUpMode.Queue -> tr("Queue · ${tpl.body}", "待发 · ${tpl.body}")
                            FollowUpMode.Steer -> tr("Steer · ${tpl.body}", "直发 · ${tpl.body}")
                            null -> tr("Send now · ${tpl.body}", "直发 · ${tpl.body}")
                        }
                    } else tpl.body,
                    icon = if (tpl.sendImmediately) {
                        if (quickFollowUp == FollowUpMode.Queue) TfIcons.Queue else TfIcons.Bolt
                    } else TfIcons.Insert,
                    enabled = canSend && !sending && !composerAttachments.uploading,
                    onClick = {
                        if (tpl.sendImmediately) {
                            dispatchMessage(tpl.body, emptyList(), quickFollowUp, isQuickPhrase = true)
                        } else {
                            text = if (text.isBlank()) tpl.body else "$text\n${tpl.body}"
                        }
                    },
                )
            }
        }
    }
}
