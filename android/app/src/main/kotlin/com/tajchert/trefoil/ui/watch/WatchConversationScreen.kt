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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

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
    private val chrome: WatchConversationChrome,
) : NestedScrollConnection {
    private var accumulatedY = 0f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        val totalY = consumed.y + available.y
        if (totalY == 0f) return Offset.Zero
        accumulatedY = if ((accumulatedY > 0f) == (totalY > 0f)) accumulatedY + totalY else totalY
        if (!chrome.barsVisible && accumulatedY >= showThresholdPx) {
            accumulatedY = 0f
            chrome.barsVisible = true
        } else if (chrome.barsVisible && accumulatedY <= -hideThresholdPx) {
            accumulatedY = 0f
            chrome.barsVisible = false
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

    val scrollConnection = remember(density, watchChrome) {
        WatchChromeScrollConnection(
            showThresholdPx = with(density) { 18.dp.toPx() },
            hideThresholdPx = with(density) { 14.dp.toPx() },
            chrome = watchChrome,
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
            // 100% untouched native phone timeline rendering filling the full watch dial
            timeline(Modifier.fillMaxSize().nestedScroll(scrollConnection))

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

            // Bottom status-only bar (clean, ultra-compact, never crowds the round screen)
            WatchBottomStatusBar(
                modifier = Modifier.align(Alignment.BottomCenter),
                statusKind = effectiveKind,
                statusText = topStatusText,
                dotColor = statusColor,
                canWrite = watchChrome.canWrite,
                stopPending = watchChrome.stopPending,
                onStop = watchChrome.onStop,
                onOpenReply = watchChrome.onOpenReply,
            )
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
 * Minimal bottom status-only indicator for the Watch conversation screen.
 * Keeps the circular bottom arc clean while giving one-tap Stop when running or Reply when idle.
 */
@Composable
private fun WatchBottomStatusBar(
    modifier: Modifier = Modifier,
    statusKind: WatchChatStatusKind,
    statusText: String,
    dotColor: Color,
    canWrite: Boolean,
    stopPending: Boolean,
    onStop: () -> Unit,
    onOpenReply: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, c.bg.copy(alpha = 0.80f), c.bg.copy(alpha = 0.96f)),
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(top = 10.dp, bottom = if (env.isRound) 8.dp else 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        val isWorking = statusKind == WatchChatStatusKind.Working
        val clickable = when {
            isWorking -> !stopPending
            canWrite -> true
            else -> false
        }
        Surface(
            onClick = { if (isWorking) onStop() else if (canWrite) onOpenReply() },
            enabled = clickable,
            shape = RoundedCornerShape(14.dp),
            color = c.s2.copy(alpha = 0.92f),
            border = BorderStroke(
                width = 1.dp,
                color = when (statusKind) {
                    WatchChatStatusKind.NeedsApproval, WatchChatStatusKind.NeedsQuestion -> c.amber.copy(alpha = 0.55f)
                    WatchChatStatusKind.Working -> c.blue.copy(alpha = 0.50f)
                    WatchChatStatusKind.Disconnected -> c.red.copy(alpha = 0.50f)
                    WatchChatStatusKind.Idle -> c.line
                },
            ),
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (isWorking) {
                    if (stopPending) {
                        CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = c.red)
                    } else {
                        Icon(TfIcons.Stop, tr("Stop", "停止"), Modifier.size(10.dp), tint = c.red)
                    }
                    Text(
                        text = if (stopPending) tr("Stopping…", "正在停止…") else tr("$statusText · Stop", "$statusText · 停止"),
                        style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                        color = c.text,
                        maxLines = 1,
                    )
                } else {
                    Box(Modifier.size(6.dp).background(dotColor, CircleShape))
                    Text(
                        text = when (statusKind) {
                            WatchChatStatusKind.NeedsApproval -> tr("Awaiting approval", "等待审批确认")
                            WatchChatStatusKind.NeedsQuestion -> tr("Awaiting answer", "等待回答提问")
                            WatchChatStatusKind.Disconnected -> tr("Disconnected", "设备未连接")
                            WatchChatStatusKind.Idle -> if (canWrite) tr("Ready · Reply", "就绪 · 回复") else tr("Ready", "就绪")
                            WatchChatStatusKind.Working -> statusText
                        },
                        style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                        color = if (statusKind == WatchChatStatusKind.Idle) c.muted else dotColor,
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
 * Dedicated full-screen watch reply screen (spacious input + vertical quick phrases).
 */
@Composable
internal fun WatchReplyScreen(
    state: ClientState,
    threadId: String,
    onBack: () -> Unit,
    onSend: (String) -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val listState = rememberLazyListState()
    val templates = LocalPromptTemplates.current.templates
    val thread = remember(state.threads, threadId) { state.threads.firstOrNull { it.id == threadId } }
    var text by rememberSaveable(threadId) { mutableStateOf("") }
    val canSend = state.connection == ConnectionStatus.Connected && state.canWrite

    WatchPageScaffold(
        title = tr("Reply", "回复"),
        subtitle = thread?.title?.takeIf { it.isNotBlank() },
        onBack = onBack,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(env.rotaryScroll(listState)),
            contentPadding = PaddingValues(
                start = watchHorizontalPadding(env.isRound),
                end = watchHorizontalPadding(env.isRound),
                top = 4.dp,
                bottom = watchBottomScrollPadding(env.isRound),
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                            enabled = canSend,
                            maxLines = 4,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, color = c.text),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            item(key = "reply-send") {
                WatchActionPill(
                    label = tr("Send", "发送"),
                    icon = TfIcons.Send,
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    enabled = canSend && text.isNotBlank(),
                    onClick = {
                        val trimmed = text.trim()
                        if (trimmed.isNotEmpty()) {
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
                        enabled = canSend,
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
}
