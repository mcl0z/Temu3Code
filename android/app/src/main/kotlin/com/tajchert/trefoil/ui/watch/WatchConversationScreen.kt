package com.tajchert.trefoil.ui.watch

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
import androidx.compose.ui.graphics.SolidColor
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
 * Watch-specific chrome overrides injected into the untouched native [Conversation] screen via
 * [LocalWatchConversationChrome]. When non-null, [Conversation] keeps 100% of its phone timeline
 * rendering intact (streaming, live work/thinking/tools/subagents, folded turns, RequestCard,
 * HtmlRender, history paging, scroll-to-bottom) and swaps ONLY the top header and bottom dock
 * for round-watch-safe compact bars.
 */
@Immutable
internal data class WatchConversationChrome(
    val onOpenReply: () -> Unit,
    val onOpenModelPicker: () -> Unit,
    val onOpenThreadInfo: () -> Unit,
    val onBack: () -> Unit,
)

internal val LocalWatchConversationChrome = staticCompositionLocalOf<WatchConversationChrome?> { null }

/**
 * Watch conversation screen: directly delegates to the full native [Conversation] composable so
 * every bit of phone timeline rendering is preserved untouched, while replacing only the header
 * and bottom composer dock via [LocalWatchConversationChrome].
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
    val chrome = remember(onOpenReply, onOpenModelPicker, onOpenThreadInfo, onBack) {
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
 * Ultra-compact single-row conversation header tailored for round & square watch screens.
 * Keeps horizontal chord insets safe on circular dials so back arrow and title never clip.
 */
@Composable
internal fun WatchCompactChatHeader(
    title: String,
    working: Boolean,
    startingLabel: String?,
    onBack: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .background(c.bg)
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
            }
            HorizontalDivider(color = c.line.copy(alpha = 0.65f))
        }
    }
}

/**
 * Ultra-compact single-row bottom input/action bar tailored for round & square watch screens.
 * Replaces the tall phone composer + todo + quick-phrase strips so the native timeline keeps
 * maximum height, while every button keeps a full 32dp+ hit target inside the bottom circular chord.
 */
@Composable
internal fun WatchCompactChatBottomBar(
    draftText: String,
    canSend: Boolean,
    working: Boolean,
    stopPending: Boolean,
    hasModels: Boolean,
    onStop: () -> Unit,
    onOpenReply: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenThreadInfo: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .background(c.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
    ) {
        val sidePad = if (env.isRound) maxOf(28.dp, maxWidth * 0.16f) else 8.dp
        val bottomPad = if (env.isRound) 10.dp else 5.dp
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(color = c.line.copy(alpha = 0.65f))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = sidePad, end = sidePad, top = 5.dp, bottom = bottomPad),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Compact reply pill — taps open the spacious full-screen WatchReplyScreen.
                Surface(
                    onClick = onOpenReply,
                    enabled = canSend,
                    shape = RoundedCornerShape(16.dp),
                    color = if (canSend) c.s2 else c.s1,
                    border = BorderStroke(1.dp, if (draftText.isNotBlank()) c.accent.copy(alpha = 0.7f) else c.line),
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp),
                ) {
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            TfIcons.Edit,
                            contentDescription = tr("Reply", "回复"),
                            modifier = Modifier.size(13.dp),
                            tint = if (draftText.isNotBlank()) c.accent else c.muted,
                        )
                        Text(
                            text = draftText.trim().ifBlank { tr("Reply…", "回复…") },
                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                            color = if (draftText.isNotBlank()) c.text else c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (working) {
                    // Prominent circular Stop button while generating.
                    Surface(
                        onClick = onStop,
                        enabled = !stopPending,
                        shape = CircleShape,
                        color = c.red.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, c.red.copy(alpha = 0.65f)),
                        modifier = Modifier.size(32.dp),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (stopPending) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 1.8.dp,
                                    color = c.red,
                                )
                            } else {
                                Icon(
                                    TfIcons.Stop,
                                    contentDescription = tr("Stop", "停止"),
                                    modifier = Modifier.size(14.dp),
                                    tint = c.red,
                                )
                            }
                        }
                    }
                } else if (hasModels) {
                    // Quick model switcher when idle.
                    Surface(
                        onClick = onOpenModelPicker,
                        shape = CircleShape,
                        color = c.s2,
                        border = BorderStroke(1.dp, c.line),
                        modifier = Modifier.size(32.dp),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                TfIcons.Sparkle,
                                contentDescription = tr("Model", "模型"),
                                modifier = Modifier.size(14.dp),
                                tint = c.accent,
                            )
                        }
                    }
                }

                // Thread details / runtime mode / actions page.
                Surface(
                    onClick = onOpenThreadInfo,
                    shape = CircleShape,
                    color = c.s2,
                    border = BorderStroke(1.dp, c.line),
                    modifier = Modifier.size(32.dp),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            TfIcons.More,
                            contentDescription = tr("Details", "详情"),
                            modifier = Modifier.size(15.dp),
                            tint = c.text,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dedicated full-screen watch reply screen: spacious un-squished keyboard input + big Send button
 * + vertical full-width quick-phrase buttons (never truncated horizontally on round screens).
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
