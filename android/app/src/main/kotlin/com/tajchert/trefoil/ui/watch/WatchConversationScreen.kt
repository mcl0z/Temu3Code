package com.tajchert.trefoil.ui.watch

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.platform.rememberPlatformMultiFilePicker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@Immutable
internal data class WatchLiveStatusOverlay(
    val workStartedAt: Long? = null,
    val todoList: TodoListItem? = null,
    val liveSubagentCount: Int = 0,
)

private val LocalWatchLiveStatus = compositionLocalOf { WatchLiveStatusOverlay() }

internal enum class WatchChatStatusKind {
    Idle,
    Working,
    NeedsApproval,
    NeedsQuestion,
    Disconnected,
}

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
    var statusKind by mutableStateOf(WatchChatStatusKind.Idle)
    var statusLabel by mutableStateOf("")
    var canWrite by mutableStateOf(false)
    var stopPending by mutableStateOf(false)

    fun hideBars() {
        barsVisible = false
    }
}

internal val LocalWatchConversationChrome = staticCompositionLocalOf<WatchConversationChrome?> { null }

/**
 * Scroll gesture detector for Watch conversation top actions:
 * - Swiping top-to-bottom (finger drags down) reveals the compact top navigation/action bar.
 * - Swiping bottom-to-top (finger drags up) hides it back to pure full-screen reading.
 */
internal class WatchChromeScrollConnection(
    private val showThresholdPx: Float,
    private val hideThresholdPx: Float,
    private val bottomEdgeThresholdPx: Float,
    private val chrome: WatchConversationChrome,
    private val onBottomEdgeReveal: () -> Unit,
    private val onBottomEdgeHide: () -> Unit,
) : NestedScrollConnection {
    private var accumulatedY = 0f
    private var bottomOverscrollPx = 0f

    private fun handleDelta(totalY: Float) {
        if (totalY == 0f) return
        accumulatedY = if ((accumulatedY > 0f) == (totalY > 0f)) accumulatedY + totalY else totalY
        if (!chrome.barsVisible && accumulatedY >= showThresholdPx) {
            accumulatedY = 0f
            bottomOverscrollPx = 0f
            chrome.barsVisible = true
        } else if (accumulatedY <= -hideThresholdPx) {
            accumulatedY = 0f
            if (chrome.barsVisible) chrome.barsVisible = false
            onBottomEdgeHide()
        }
    }

    /** Rotary crown: positive pixels scroll content downward (same as dragging finger up -> hide). */
    fun onRotaryDelta(verticalScrollPixels: Float) {
        handleDelta(-verticalScrollPixels)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        // Reached the very bottom of the conversation and dragging upward further: pop up the bottom Reply/Stop button!
        if (consumed.y == 0f && available.y < -0.5f) {
            bottomOverscrollPx += -available.y
            if (bottomOverscrollPx >= bottomEdgeThresholdPx) {
                bottomOverscrollPx = 0f
                onBottomEdgeReveal()
            }
            return Offset.Zero
        }
        bottomOverscrollPx = 0f
        handleDelta(consumed.y + available.y)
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
) {
    if (watchChrome == null) {
        Column(Modifier.fillMaxSize()) {
            phoneHeader()
            Box(Modifier.weight(1f)) {
                timeline(Modifier.fillMaxSize())
            }
            bottomDock(true) {}
        }
        return
    }

    val c = Tf.colors
    val density = LocalDensity.current
    val clock = rememberWatchClockText()
    val liveStatus = LocalWatchLiveStatus.current
    var bottomEdgeRevealed by remember(watchChrome) { mutableStateOf(false) }
    var todoSheetOpen by remember(watchChrome) { mutableStateOf(false) }

    val scrollConnection = remember(density, watchChrome) {
        WatchChromeScrollConnection(
            showThresholdPx = with(density) { 18.dp.toPx() },
            hideThresholdPx = with(density) { 14.dp.toPx() },
            bottomEdgeThresholdPx = with(density) { 8.dp.toPx() },
            chrome = watchChrome,
            onBottomEdgeReveal = { bottomEdgeRevealed = true },
            onBottomEdgeHide = { bottomEdgeRevealed = false },
        )
    }

    val effectiveKind = when {
        watchChrome.statusKind == WatchChatStatusKind.NeedsApproval -> WatchChatStatusKind.NeedsApproval
        watchChrome.statusKind == WatchChatStatusKind.NeedsQuestion -> WatchChatStatusKind.NeedsQuestion
        watchChrome.statusKind == WatchChatStatusKind.Disconnected -> WatchChatStatusKind.Disconnected
        working || watchChrome.statusKind == WatchChatStatusKind.Working -> WatchChatStatusKind.Working
        else -> WatchChatStatusKind.Idle
    }
    val statusColor = when (effectiveKind) {
        WatchChatStatusKind.Working -> c.blue
        WatchChatStatusKind.NeedsApproval, WatchChatStatusKind.NeedsQuestion -> c.amber
        WatchChatStatusKind.Disconnected -> c.red
        WatchChatStatusKind.Idle -> c.accent
    }
    val topStatusText = when (effectiveKind) {
        WatchChatStatusKind.NeedsApproval -> tr("Approval", "需要审批")
        WatchChatStatusKind.NeedsQuestion -> tr("Question", "提问")
        WatchChatStatusKind.Working -> startingLabel?.takeIf { it.isNotBlank() } ?: tr("Working", "运行中")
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
                LocalWatchRotaryDelta provides { dy -> scrollConnection.onRotaryDelta(dy) },
                LocalWatchRotaryBottomEdge provides { bottomEdgeRevealed = true },
            ) {
                timeline(Modifier.fillMaxSize().nestedScroll(scrollConnection))
            }

            // Top arc-positioned status + clock bar (matches MD3 TimeText status indicator)
            AnimatedVisibility(
                visible = !watchChrome.barsVisible,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                WatchTopStatusArcBar(
                    statusText = topStatusText,
                    clockText = clock,
                    dotColor = statusColor,
                    working = effectiveKind == WatchChatStatusKind.Working,
                    onClick = { watchChrome.barsVisible = true },
                )
            }

            // Swipe-down (or tap top status) compact navigation/action header
            AnimatedVisibility(
                visible = watchChrome.barsVisible,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
            ) {
                WatchCompactChatHeader(
                    title = title,
                    working = working,
                    startingLabel = startingLabel,
                    onBack = watchChrome.onBack,
                    onOpenReply = {
                        watchChrome.hideBars()
                        watchChrome.onOpenReply()
                    },
                    onOpenThreadInfo = {
                        watchChrome.hideBars()
                        watchChrome.onOpenThreadInfo()
                    },
                )
            }

            // Auto-hiding bottom action pill: reveals either on swipe-down OR when reaching the bottom edge
            // of the conversation (via touch or rotary crown), and never duplicates the top status text.
            val showBottomAction = (watchChrome.barsVisible || bottomEdgeRevealed || forceShowBottomDock) &&
                (effectiveKind == WatchChatStatusKind.Working || watchChrome.canWrite)
            // Bottom curved-style live timer (`● 3m 58s`) + Todo progress (`☰ 1/5`) pills when action pill is hidden
            val activeWorkStart = if (effectiveKind == WatchChatStatusKind.Working) liveStatus.workStartedAt else null
            val todoList = liveStatus.todoList
            val showLivePills = !showBottomAction && (activeWorkStart != null || (todoList != null && todoList.steps.isNotEmpty()))
            AnimatedVisibility(
                visible = showLivePills,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                WatchBottomLiveProgressPills(
                    workStartedAt = activeWorkStart,
                    todoList = todoList,
                    liveSubagentCount = liveStatus.liveSubagentCount,
                    onOpenTodo = { if (todoList != null) todoSheetOpen = true },
                )
            }

            // Auto-hiding bottom action pill: reveals either on swipe-down OR when reaching the bottom edge
            // of the conversation (via touch or rotary crown), and never duplicates the top status text.
            AnimatedVisibility(
                visible = showBottomAction,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                WatchBottomActionPill(
                    isWorking = effectiveKind == WatchChatStatusKind.Working,
                    stopPending = watchChrome.stopPending,
                    onStop = {
                        bottomEdgeRevealed = false
                        watchChrome.onStop()
                        watchChrome.hideBars()
                    },
                    onOpenReply = {
                        bottomEdgeRevealed = false
                        watchChrome.hideBars()
                        watchChrome.onOpenReply()
                    },
                )
            }

            // Watch-friendly full-screen Todo checklist overlay when tapping the `1/5` pill
            if (todoSheetOpen && todoList != null) {
                WatchTodoChecklistOverlay(
                    todoList = todoList,
                    onClose = { todoSheetOpen = false },
                )
            }
        }
    }
}

/**
 * Curved-bottom-friendly live progress pills mirroring phone's composer border pills:
 * `● 3m 58s` (live ticking work timer) + `☰ 1/5` (clickable Todo progress pill).
 */
@Composable
private fun WatchBottomLiveProgressPills(
    workStartedAt: Long?,
    todoList: TodoListItem?,
    liveSubagentCount: Int,
    onOpenTodo: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, c.bg.copy(alpha = 0.78f), c.bg.copy(alpha = 0.96f)),
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(top = 8.dp, bottom = if (env.isRound) 9.dp else 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (workStartedAt != null) {
                ComposerWorkTimerPill(startedAt = workStartedAt)
            }
            if (todoList != null && todoList.steps.isNotEmpty()) {
                val doneCount = todoList.steps.count { it.status == "completed" }
                val totalCount = todoList.steps.size
                val allDone = doneCount == totalCount
                Surface(
                    onClick = onOpenTodo,
                    shape = CircleShape,
                    color = c.s2,
                    contentColor = c.text,
                    border = BorderStroke(1.dp, if (allDone) c.accent.copy(alpha = 0.6f) else c.line),
                    shadowElevation = 1.dp,
                ) {
                    Row(
                        Modifier.height(20.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (allDone) TfIcons.Check else TfIcons.Checklist,
                            contentDescription = tr("Todo progress", "任务进度"),
                            modifier = Modifier.size(11.dp),
                            tint = c.accent,
                        )
                        Text(
                            text = "$doneCount/$totalCount",
                            style = TrefoilType.meta.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = c.text.copy(alpha = 0.9f),
                            maxLines = 1,
                        )
                    }
                }
            }
            if (liveSubagentCount > 0) {
                Surface(
                    shape = CircleShape,
                    color = c.s2,
                    border = BorderStroke(1.dp, c.blue.copy(alpha = 0.55f)),
                ) {
                    Row(
                        Modifier.height(20.dp).padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.size(5.dp).background(c.blue, CircleShape))
                        Text(
                            text = liveSubagentCount.toString(),
                            style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                            color = c.blue,
                            maxLines = 1,
                        )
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
    val listState = rememberLazyListState()
    val doneCount = todoList.steps.count { it.status == "completed" }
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
                        isRunning -> WorkingSpinner(size = 12.dp)
                        isDone -> Icon(TfIcons.Check, null, Modifier.size(13.dp), tint = c.accent)
                        else -> Box(Modifier.size(7.dp).background(c.muted.copy(alpha = 0.5f), CircleShape))
                    }
                    Text(
                        text = step.text,
                        style = TrefoilType.meta.copy(
                            fontSize = 11.5.sp,
                            fontWeight = if (isRunning) FontWeight.SemiBold else FontWeight.Normal,
                        ),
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
    clockText: String,
    dotColor: Color,
    working: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(c.bg.copy(alpha = 0.94f), c.bg.copy(alpha = 0.72f), Color.Transparent),
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .clickable(onClick = onClick)
            .padding(top = if (env.isRound) 6.dp else 3.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (working) {
                WorkingSpinner(size = 10.dp)
            } else {
                Box(Modifier.size(6.dp).background(dotColor, CircleShape))
            }
            Text(
                text = statusText,
                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = dotColor,
                maxLines = 1,
            )
            Text(
                text = "·",
                style = TrefoilType.meta.copy(fontSize = 11.sp),
                color = c.muted,
            )
            Text(
                text = clockText,
                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = c.text.copy(alpha = 0.9f),
                maxLines = 1,
            )
        }
    }
}

/**
 * Minimal auto-hiding bottom action pill for Watch conversations.
 * Appears only when revealed via swipe-down / crown-up and hides automatically on scroll-up / crown-down,
 * showing only the pure action (Reply or Stop) without duplicating the top status bar.
 */
@Composable
private fun WatchBottomActionPill(
    isWorking: Boolean,
    stopPending: Boolean,
    onStop: () -> Unit,
    onOpenReply: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, c.bg.copy(alpha = 0.80f), c.bg.copy(alpha = 0.96f)),
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(top = 10.dp, bottom = if (env.isRound) 10.dp else 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (isWorking) {
            Surface(
                onClick = onStop,
                enabled = !stopPending,
                shape = RoundedCornerShape(16.dp),
                color = c.red.copy(alpha = 0.20f),
                border = BorderStroke(1.dp, c.red.copy(alpha = 0.65f)),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (stopPending) {
                        CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.5.dp, color = c.red)
                    } else {
                        Icon(TfIcons.Stop, tr("Stop", "停止"), Modifier.size(11.dp), tint = c.red)
                    }
                    Text(
                        text = if (stopPending) tr("Stopping…", "正在停止…") else tr("Stop", "停止"),
                        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = c.red,
                        maxLines = 1,
                    )
                }
            }
        } else {
            Surface(
                onClick = onOpenReply,
                shape = RoundedCornerShape(16.dp),
                color = c.accent,
                contentColor = c.onAccent,
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(TfIcons.Edit, tr("Reply", "回复"), Modifier.size(11.dp), tint = c.onAccent)
                    Text(
                        text = tr("Reply", "回复"),
                        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = c.onAccent,
                        maxLines = 1,
                    )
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
    onResumeQueue: () -> Unit = {},
    promptSuggestions: PromptSuggestionUi = PromptSuggestionUi(),
    onOpenThread: ((String) -> Unit)? = null,
    onBack: () -> Unit,
    onOpenReply: () -> Unit,
    onOpenThreadInfo: () -> Unit,
    onOpenModelPicker: () -> Unit,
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
    val liveSubagentCount = remember(state.subagents, state.threads, state.runs) {
        val eff = effectiveSubagents(state.subagents, state.threads)
        subagentRoster(state.runs, eff)?.liveCount ?: 0
    }
    val liveStatus = remember(workStartedAt, dockedTodoList, liveSubagentCount) {
        WatchLiveStatusOverlay(
            workStartedAt = workStartedAt,
            todoList = dockedTodoList,
            liveSubagentCount = liveSubagentCount,
        )
    }

    SideEffect {
        chrome.canWrite = state.connection == ConnectionStatus.Connected && state.canWrite
        chrome.stopPending = isStopPending
        chrome.statusKind = when {
            state.connection != ConnectionStatus.Connected -> WatchChatStatusKind.Disconnected
            pendingRequest != null && pendingRequest.questions.isNotEmpty() -> WatchChatStatusKind.NeedsQuestion
            pendingRequest != null -> WatchChatStatusKind.NeedsApproval
            isWorking -> WatchChatStatusKind.Working
            else -> WatchChatStatusKind.Idle
        }
    }

    CompositionLocalProvider(
        LocalWatchConversationChrome provides chrome,
        LocalWatchLiveStatus provides liveStatus,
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
    onBack: () -> Unit,
    onOpenReply: () -> Unit,
    onOpenThreadInfo: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .background(c.bg.copy(alpha = 0.96f))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
    ) {
        val sidePad = if (env.isRound) maxOf(26.dp, maxWidth * 0.16f) else 8.dp
        val topPad = if (env.isRound) 10.dp else 4.dp
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = sidePad, end = sidePad, top = topPad, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(c.s2)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TfIcons.Back, tr("Back", "返回"), Modifier.size(14.dp), tint = c.text)
                }
                Text(
                    text = if (working && !startingLabel.isNullOrBlank()) "$title · $startingLabel" else title,
                    style = TrefoilType.rowTitle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(c.accent.copy(alpha = 0.20f))
                        .clickable(onClick = onOpenReply),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TfIcons.Edit, tr("Reply", "回复"), Modifier.size(13.dp), tint = c.accent)
                }
                Box(
                    Modifier
                        .size(26.dp)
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
 * Dedicated full-screen watch reply screen (spacious input + file/image attachments + vertical quick phrases).
 */
@Composable
internal fun WatchReplyScreen(
    state: ClientState,
    threadId: String,
    composerAttachments: ComposerAttachmentUi = ComposerAttachmentUi(),
    submitMessage: (ComposerSubmission, FollowUpMode?) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    onSend: (String) -> Unit,
) {
    val c = Tf.colors
    val listState = rememberLazyListState()
    val templates = LocalPromptTemplates.current.templates
    val thread = remember(state.threads, threadId) { state.threads.firstOrNull { it.id == threadId } }
    var text by rememberSaveable(threadId) { mutableStateOf("") }
    val canSend = state.connection == ConnectionStatus.Connected && state.canWrite
    val attachmentKey = remember(state.environment?.id, threadId) {
        state.environment?.id?.let { "$it:$threadId" } ?: threadId
    }
    val pendingAttachments = composerAttachments.pendingForKey(attachmentKey)
    val pickFiles = rememberPlatformMultiFilePicker { uris ->
        if (uris.isNotEmpty()) composerAttachments.onAddUris(attachmentKey, uris)
    }

    WatchPageScaffold(
        title = tr("Reply", "回复"),
        subtitle = thread?.title?.takeIf { it.isNotBlank() },
        onBack = onBack,
        listState = listState,
        itemSpacing = 8.dp,
    ) {
        item(key = "reply-input") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = c.s1,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(tr("Type message…", "输入回复内容…"), style = TrefoilType.meta.copy(fontSize = 13.sp), color = c.muted)
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        enabled = canSend && !composerAttachments.uploading,
                        maxLines = 4,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, color = c.text),
                        cursorBrush = SolidColor(c.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        item(key = "reply-attach") {
            WatchActionPill(
                label = if (pendingAttachments.isEmpty()) tr("Add attachment", "添加附件 / 图片") else tr("Add more (${pendingAttachments.size})", "继续添加附件（已选 ${pendingAttachments.size}）"),
                icon = TfIcons.Attach,
                enabled = canSend && !composerAttachments.uploading,
                onClick = pickFiles,
            )
        }
        if (composerAttachments.uploading) {
            val progress = composerAttachments.uploadProgress
            item(key = "reply-upload-progress") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.s1,
                    border = BorderStroke(1.dp, c.blue.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = if (progress != null) tr("Uploading ${progress.fileName} (${progress.percent}%)", "正在上传 ${progress.fileName}（${progress.percent}%）") else tr("Uploading attachments…", "正在上传附件…"),
                            style = TrefoilType.meta.copy(fontSize = 11.sp),
                            color = c.blue,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
            item(key = "reply-attach-err") {
                Text(err, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.red)
            }
        }
        if (pendingAttachments.isNotEmpty()) {
            items(pendingAttachments, key = { "watch-att:${it.localId}" }) { att ->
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
                                .clickable(enabled = !composerAttachments.uploading) {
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
        item(key = "reply-send") {
            val hasPayload = text.isNotBlank() || pendingAttachments.isNotEmpty()
            WatchActionPill(
                label = if (pendingAttachments.isNotEmpty()) tr("Send with ${pendingAttachments.size} file(s)", "发送（含 ${pendingAttachments.size} 个附件）") else tr("Send", "发送"),
                icon = TfIcons.Send,
                containerColor = c.accent,
                contentColor = c.onAccent,
                enabled = canSend && !composerAttachments.uploading && hasPayload,
                onClick = {
                    val trimmed = text.trim()
                    if (pendingAttachments.isNotEmpty()) {
                        val submission = newSubmission(
                            state = state.copy(selectedThreadId = threadId),
                            text = trimmed,
                            attachments = pendingAttachments,
                            attachmentKey = attachmentKey,
                        )
                        submitMessage(submission, null)
                        text = ""
                        onBack()
                    } else if (trimmed.isNotEmpty()) {
                        onSend(trimmed)
                        text = ""
                        onBack()
                    }
                },
            )
        }
        if (templates.isNotEmpty()) {
            item(key = "reply-quick-header") {
                WatchSectionTitle(tr("Quick phrases", "快捷短语"))
            }
            items(templates, key = { it.id }) { tpl ->
                WatchActionPill(
                    label = tpl.title,
                    subtitle = if (tpl.sendImmediately) tr("Send now · ${tpl.body}", "直发 · ${tpl.body}") else tpl.body,
                    icon = if (tpl.sendImmediately) TfIcons.Bolt else TfIcons.Insert,
                    enabled = canSend && !composerAttachments.uploading,
                    onClick = {
                        if (tpl.sendImmediately) {
                            onSend(tpl.body)
                            onBack()
                        } else {
                            text = if (text.isBlank()) tpl.body else "$text\n${tpl.body}"
                        }
                    },
                )
            }
        }
    }
}
