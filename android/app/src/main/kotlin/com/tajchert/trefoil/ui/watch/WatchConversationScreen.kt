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

/**
 * Full-screen round-watch conversation screen:
 * - Uses 100% of the dial height for the scrollable timeline (no fixed top/bottom chrome eating 200dp).
 * - Reuses Temu3Code's native [MessageRow] (streaming, Markdown, inline images), [WorkGroup]
 *   (collapsible tool steps), [RequestCard] (AskQuestionCard & approvals), and live working status.
 * - Places Reply / Quick Phrases, Model Switch, and Thread Details cleanly at the bottom of the
 *   scroll view so every button and every character sits inside the round screen's safe chord.
 */
@Composable
internal fun WatchConversationScreen(
    state: ClientState,
    threadId: String,
    onStop: () -> Unit,
    onRespond: (String, String, Map<String, List<String>>) -> Unit,
    onLoadActivity: (String) -> Unit,
    fileDownloadUi: FileDownloadUi,
    onBack: () -> Unit,
    onOpenReply: () -> Unit,
    onOpenThreadInfo: () -> Unit,
    onOpenModelPicker: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val clock = rememberWatchClockText()
    val listState = rememberLazyListState()

    val thread = remember(state.threads, threadId) { state.threads.firstOrNull { it.id == threadId } }
    val title = thread?.title?.ifBlank { tr("Conversation", "对话") } ?: tr("Conversation", "对话")
    val isWorking = state.activeRunId != null || (thread != null && threadIsWorking(thread))
    val workStartedAt = remember(thread, state.activeRunId, state.runs) {
        thread?.let { threadWorkStartedAt(it)?.let(::validThreadInstant) }
    }
    val canSend = state.connection == ConnectionStatus.Connected && state.canWrite
    val canRead = state.connection == ConnectionStatus.Connected && (state.canRead || state.canWrite)
    val modelLabel = state.selectedModel?.let { it.shortName ?: it.label } ?: tr("Default", "默认")

    val entries = remember(state.messages, state.activities) {
        conversationTimeline(state.messages, state.activities).takeLast(36)
    }
    val pendingRequests = remember(state.requests) { state.requests.filter { it.canApprove } }

    // Scroll to the latest reply / pending request when entering or when new output arrives.
    var initialScrolled by remember(threadId) { mutableStateOf(false) }
    LaunchedEffect(threadId, entries.size, pendingRequests.size) {
        val total = listState.layoutInfo.totalItemsCount
        if (total > 0) {
            if (!initialScrolled) {
                initialScrolled = true
                // Land near the latest message/action area instead of an empty top header.
                runCatching { listState.scrollToItem((total - 2).coerceAtLeast(0)) }
            } else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                if (lastVisible >= total - 4) {
                    runCatching { listState.animateScrollToItem((total - 1).coerceAtLeast(0)) }
                }
            }
        }
    }

    CompositionLocalProvider(
        LocalCompactHeight provides true,
        LocalFileDownloadUi provides fileDownloadUi,
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(c.bg)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)),
        ) {
            val hPad = watchHorizontalPadding(env.isRound, maxWidth)
            val topPad = if (env.isRound) maxOf(22.dp, maxHeight * 0.10f) else 8.dp
            val bottomPad = watchBottomScrollPadding(env.isRound, maxHeight)

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().then(env.rotaryScroll(listState)),
                contentPadding = PaddingValues(
                    start = hPad,
                    end = hPad,
                    top = topPad,
                    bottom = bottomPad,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Scrollable compact header: frees 100% of screen height while reading messages.
                item(key = "watch-chat-header") {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (env.isRound) {
                            Text(clock, style = TrefoilType.meta.copy(fontSize = 10.sp), color = c.muted)
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(c.s2)
                                    .clickable(onClick = onBack),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(TfIcons.Back, tr("Back", "返回"), Modifier.size(15.dp), tint = c.text)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = TrefoilType.rowTitle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                                    color = c.text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isWorking) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        WorkingSpinner(size = 11.dp)
                                        ConversationHeaderWorkLabel(workStartedAt)
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = c.line, modifier = Modifier.padding(top = 2.dp))
                    }
                }

                if (state.busy && entries.isEmpty()) {
                    item(key = "watch-chat-loading") {
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = c.accent, trackColor = c.s2)
                    }
                }

                if (!state.busy && entries.isEmpty() && !isWorking && pendingRequests.isEmpty()) {
                    item(key = "watch-chat-empty") {
                        WatchCenteredNotice(
                            title = tr("No messages yet", "暂无消息"),
                            body = tr("Tap Reply below to send a prompt.", "点击下方「回复」开始对话。"),
                        )
                    }
                }

                items(entries, key = { it.key }) { entry ->
                    when (entry) {
                        is ConversationEntry.Message -> {
                            if (!isCompactionCommandMessage(entry.message)) {
                                MessageRow(
                                    message = entry.message,
                                    stacked = entry.stacked,
                                    showMetadata = false,
                                    showStreamingIndicator = true,
                                )
                            }
                        }
                        is ConversationEntry.Activities -> {
                            WorkGroup(
                                activities = entry.activities,
                                live = isWorking && entry.key == entries.lastOrNull()?.key,
                                canLoadActivity = canRead,
                                onLoadActivity = onLoadActivity,
                                initiallyExpanded = false,
                            )
                        }
                        is ConversationEntry.Work -> {
                            val nestedActivities = remember(entry) {
                                entry.entries.filterIsInstance<ConversationEntry.Activities>().flatMap { it.activities }
                            }
                            if (nestedActivities.isNotEmpty()) {
                                WorkGroup(
                                    activities = nestedActivities,
                                    live = false,
                                    canLoadActivity = canRead,
                                    onLoadActivity = onLoadActivity,
                                    initiallyExpanded = false,
                                )
                            } else {
                                Text(entry.label, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.muted)
                            }
                        }
                        is ConversationEntry.HtmlRender -> {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = c.s1,
                                border = BorderStroke(1.dp, c.line),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = entry.activity.title.ifBlank { tr("HTML preview", "HTML 预览") },
                                    style = TrefoilType.meta.copy(fontSize = 11.sp),
                                    color = c.muted,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                    }
                }

                // Live working indicator at the tail of the timeline
                if (isWorking) {
                    item(key = "watch-live-working") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = c.s1,
                            border = BorderStroke(1.dp, c.blue.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                WorkingSpinner(size = 14.dp)
                                ConversationHeaderWorkLabel(workStartedAt)
                            }
                        }
                    }
                }

                // Native RequestCard (AskQuestionCard vertical options & EnhancedApprovalCard)
                items(pendingRequests, key = { "watch-req:${it.id}" }) { req ->
                    RequestCard(
                        request = req,
                        enabled = canSend,
                        respond = onRespond,
                    )
                }

                // Dedicated bottom action buttons (scroll naturally at the end of the timeline — never squished)
                item(key = "watch-chat-actions") {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        if (isWorking) {
                            WatchActionPill(
                                label = tr("Stop generating", "停止生成"),
                                icon = TfIcons.Stop,
                                containerColor = c.red.copy(alpha = 0.16f),
                                contentColor = c.red,
                                borderColor = c.red.copy(alpha = 0.6f),
                                onClick = onStop,
                            )
                        }
                        WatchActionPill(
                            label = tr("Reply / Quick phrases", "回复 / 快捷短语"),
                            icon = TfIcons.Send,
                            containerColor = c.accent,
                            contentColor = c.onAccent,
                            enabled = canSend,
                            onClick = onOpenReply,
                        )
                        WatchActionPill(
                            label = tr("Switch model", "切换模型"),
                            subtitle = modelLabel,
                            icon = TfIcons.Sparkle,
                            enabled = state.models.isNotEmpty(),
                            onClick = onOpenModelPicker,
                        )
                        WatchActionPill(
                            label = tr("Thread details", "对话详情与操作"),
                            icon = TfIcons.More,
                            onClick = onOpenThreadInfo,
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
