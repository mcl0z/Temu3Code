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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Watch-specific chrome controller injected into the untouched native [Conversation] screen via
 * [LocalWatchConversationChrome]. Keeping state & overlay layout in this small file prevents
 * adding any control-flow branches or local vars inside the giant `Conversation()` composable.
 */
@Stable
internal class WatchConversationChrome(
    val onOpenReply: () -> Unit,
    val onOpenModelPicker: () -> Unit,
    val onOpenThreadInfo: () -> Unit,
    val onBack: () -> Unit,
) {
    var barsVisible by mutableStateOf(false)

    fun hideBars() {
        barsVisible = false
    }
}

internal val LocalWatchConversationChrome = staticCompositionLocalOf<WatchConversationChrome?> { null }

/**
 * Scroll gesture detector for Watch conversation chrome:
 * - Swiping top-to-bottom (finger drags down, positive totalY) reveals the header & native bottom composer.
 * - Swiping bottom-to-top (finger drags up, negative totalY) hides them back to 100% full-screen timeline.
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
 * Small standalone layout frame used by `Conversation(...)` so Watch mode floats the compact
 * header and native bottom composer over the 100% full-screen timeline without adding any
 * extra branches or local mutable vars to `Conversation(...)` (keeps K2 DFA fast and lean).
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
    val watchEnv = LocalWatchEnv.current
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val dockVisible = watchChrome.barsVisible || forceShowBottomDock

    LaunchedEffect(watchChrome.barsVisible) {
        if (!watchChrome.barsVisible) {
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }

    val scrollConnection = remember(density, watchChrome) {
        WatchChromeScrollConnection(
            showThresholdPx = with(density) { 16.dp.toPx() },
            hideThresholdPx = with(density) { 14.dp.toPx() },
            chrome = watchChrome,
        )
    }

    val dismissAfterAction: () -> Unit = {
        watchChrome.hideBars()
        focusManager.clearFocus()
        keyboard?.hide()
    }

    Box(Modifier.fillMaxSize()) {
        timeline(Modifier.fillMaxSize().nestedScroll(scrollConnection))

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
                onOpenThreadInfo = {
                    watchChrome.hideBars()
                    watchChrome.onOpenThreadInfo()
                },
            )
        }

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(if (dockVisible) Modifier.background(c.bg.copy(alpha = 0.96f)) else Modifier)
                .then(if (watchEnv.isRound && dockVisible) Modifier.padding(start = 6.dp, end = 6.dp, bottom = 8.dp) else Modifier),
        ) {
            bottomDock(dockVisible, dismissAfterAction)
        }
    }
}

/**
 * Watch conversation screen: directly delegates to the full native [Conversation] composable so
 * every bit of phone timeline rendering and the native bottom composer are preserved intact.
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
    val chrome = remember(threadId, onOpenReply, onOpenModelPicker, onOpenThreadInfo, onBack) {
        WatchConversationChrome(
            onOpenReply = onOpenReply,
            onOpenModelPicker = onOpenModelPicker,
            onOpenThreadInfo = onOpenThreadInfo,
            onBack = onBack,
        )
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
 * Compact floating single-row header for Watch conversations (shown on swipe-down, hidden on swipe-up).
 * Keeps circular bezel insets safe and includes quick access to Thread Details (model/mode/actions).
 */
@Composable
internal fun WatchCompactChatHeader(
    title: String,
    working: Boolean,
    startingLabel: String?,
    onBack: () -> Unit,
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
        val sidePad = if (env.isRound) maxOf(28.dp, maxWidth * 0.17f) else 8.dp
        val topPad = if (env.isRound) 10.dp else 4.dp
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = sidePad, end = sidePad, top = topPad, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                if (working) {
                    WorkingSpinner(size = 12.dp)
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
 * Dedicated full-screen watch reply screen (optional quick-phrase view).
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
