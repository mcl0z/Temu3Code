/* Conversation layout adapted from T3 Code's ThreadFeed (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.isRewindableUserMessage
import com.tajchert.trefoil.core.session.sharesRowsExcept
import com.tajchert.trefoil.ui.diff.LocalChangesEntry
import com.tajchert.trefoil.ui.diff.OpenInChangesButton
import com.tajchert.trefoil.ui.adaptive.LazySelectionContainer
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.TfTooltip
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.platform.rememberPlatformSaveMarkdown
import com.tajchert.trefoil.ui.platform.rememberPlatformShareTextWithTitle
import kotlinx.coroutines.delay

/* ---------- Messages ---------- */

/**
 * Telegram-style delivery status for user messages:
 * - [SentToServer] (single check): stored on T3 server/backend, waiting for the model to receive/read it.
 * - [ReceivedByModel] (double check): delivered to and acknowledged/read by the model.
 */
internal enum class UserMessageDeliveryStatus {
    Sending,
    SentToServer,
    ReceivedByModel,
}

private val PENDING_RUN_STATUSES = setOf("queued", "preparing", "starting")

internal fun resolveUserMessageDeliveryStatuses(
    messages: List<ConversationMessage>,
    runs: List<ConversationRun>,
    activeRunId: String? = null,
    activities: List<ToolActivity> = emptyList(),
): Map<String, UserMessageDeliveryStatus> {
    if (messages.isEmpty()) return emptyMap()
    val runById = if (runs.isEmpty()) emptyMap() else runs.associateBy { it.id }
    val runByUserMsgId = if (runs.isEmpty()) emptyMap() else buildMap(runs.size) {
        for (run in runs) {
            val uid = run.userMessageId
            if (uid != null && uid !in this) put(uid, run)
        }
    }
    var maxActiveModelOrdinal = Int.MIN_VALUE
    var lastNonUserMsgIdx = -1
    if (activeRunId != null) {
        for (i in messages.indices) {
            val msg = messages[i]
            if (msg.role != "user") {
                lastNonUserMsgIdx = i
                if (msg.runId == activeRunId || msg.runId == null) {
                    val ord = msg.ordinal
                    if (ord != null && ord > maxActiveModelOrdinal) maxActiveModelOrdinal = ord
                }
            }
        }
        for (activity in activities) {
            if ((activity.runId == activeRunId || activity.runId == null) &&
                activity.kind != "user_message" &&
                activity.kind != "notification"
            ) {
                val ord = activity.ordinal
                if (ord != null && ord > maxActiveModelOrdinal) maxActiveModelOrdinal = ord
            }
        }
    }
    return buildMap {
        for (i in messages.indices) {
            val message = messages[i]
            if (message.role != "user") continue
            val status = when {
                message.status == "pending" || message.status == "waiting" -> UserMessageDeliveryStatus.SentToServer
                message.inputIntent == "queued_turn" && message.status != "completed" -> UserMessageDeliveryStatus.SentToServer
                else -> {
                    val run = message.runId?.let { runById[it] } ?: runByUserMsgId[message.id]
                    if (run != null && (run.status in PENDING_RUN_STATUSES || run.providerStarting)) {
                        UserMessageDeliveryStatus.SentToServer
                    } else if (activeRunId != null && (message.runId == activeRunId || run?.id == activeRunId)) {
                        val msgOrdinal = message.ordinal
                        val hasModelResponseAfter = if (msgOrdinal != null) {
                            maxActiveModelOrdinal > msgOrdinal
                        } else {
                            lastNonUserMsgIdx > i
                        }
                        if (hasModelResponseAfter) UserMessageDeliveryStatus.ReceivedByModel else UserMessageDeliveryStatus.SentToServer
                    } else {
                        UserMessageDeliveryStatus.ReceivedByModel
                    }
                }
            }
            put(message.id, status)
        }
    }
}

/**
 * Session-scoped memo around [resolveUserMessageDeliveryStatuses] that short-circuits trailing non-user
 * streaming text deltas and preserves the exact `Map` reference (`===`) whenever resolved statuses do not change.
 */
internal class UserMessageDeliveryStatusMemo {
    private var lastMessages: List<ConversationMessage> = emptyList()
    private var lastRuns: List<ConversationRun> = emptyList()
    private var lastActiveRunId: String? = null
    private var lastActivities: List<ToolActivity> = emptyList()
    private var lastResult: Map<String, UserMessageDeliveryStatus> = emptyMap()
    private var initialized: Boolean = false

    fun resolve(
        messages: List<ConversationMessage>,
        runs: List<ConversationRun>,
        activeRunId: String? = null,
        activities: List<ToolActivity> = emptyList(),
    ): Map<String, UserMessageDeliveryStatus> {
        if (initialized && canReuseForStreamingTail(messages, runs, activeRunId, activities)) {
            lastMessages = messages
            return lastResult
        }
        val computed = resolveUserMessageDeliveryStatuses(
            messages = messages,
            runs = runs,
            activeRunId = activeRunId,
            activities = activities,
        )
        val stable = if (initialized && computed == lastResult) lastResult else computed
        initialized = true
        lastMessages = messages
        lastRuns = runs
        lastActiveRunId = activeRunId
        lastActivities = activities
        lastResult = stable
        return stable
    }

    private fun canReuseForStreamingTail(
        messages: List<ConversationMessage>,
        runs: List<ConversationRun>,
        activeRunId: String?,
        activities: List<ToolActivity>,
    ): Boolean {
        if (runs !== lastRuns || activeRunId != lastActiveRunId || activities !== lastActivities) return false
        val prev = lastMessages
        if (messages === prev) return true
        val size = messages.size
        if (size == 0 || size != prev.size) return false
        val lastCurr = messages[size - 1]
        val lastPrev = prev[size - 1]
        if (lastCurr !== lastPrev) {
            if (lastCurr.role == "user" || lastPrev.role == "user") return false
            if (lastCurr.runId != lastPrev.runId || lastCurr.ordinal != lastPrev.ordinal) return false
        }
        if (messages.sharesRowsExcept(prev, size - 1)) return true
        for (i in (size - 2) downTo 0) {
            if (messages[i] !== prev[i]) return false
        }
        return true
    }
}

internal fun resolveUserMessageDeliveryStatus(
    message: ConversationMessage,
    runs: List<ConversationRun>,
    activeRunId: String? = null,
    messages: List<ConversationMessage> = emptyList(),
    activities: List<ToolActivity> = emptyList(),
): UserMessageDeliveryStatus {
    if (message.status == "pending" || message.status == "waiting") {
        return UserMessageDeliveryStatus.SentToServer
    }
    if (message.inputIntent == "queued_turn" && message.status != "completed") {
        return UserMessageDeliveryStatus.SentToServer
    }
    val run = runs.firstOrNull { candidate ->
        (message.runId != null && candidate.id == message.runId) ||
            candidate.userMessageId == message.id
    }
    if (run != null && (run.status in PENDING_RUN_STATUSES || run.providerStarting)) {
        return UserMessageDeliveryStatus.SentToServer
    }
    // While the message's run is still active (e.g. mid-turn steer on Antigravity/Codex where the server
    // does not emit `steer.updated("pending")`, or initial prompt waiting for the first model step),
    // keep single check until the model actually emits a response/activity ordered AFTER this user message.
    val isInActiveRun = activeRunId != null && (message.runId == activeRunId || run?.id == activeRunId)
    if (isInActiveRun) {
        val msgOrdinal = message.ordinal
        val hasModelResponseAfter = if (msgOrdinal != null) {
            messages.any { candidate ->
                candidate.role != "user" &&
                    (candidate.runId == activeRunId || candidate.runId == null) &&
                    (candidate.ordinal ?: Int.MIN_VALUE) > msgOrdinal
            } || activities.any { activity ->
                (activity.runId == activeRunId || activity.runId == null) &&
                    activity.kind != "user_message" &&
                    activity.kind != "notification" &&
                    (activity.ordinal ?: Int.MIN_VALUE) > msgOrdinal
            }
        } else {
            val idx = messages.indexOfFirst { it.id == message.id }
            idx >= 0 && messages.drop(idx + 1).any { it.role != "user" }
        }
        if (!hasModelResponseAfter) {
            return UserMessageDeliveryStatus.SentToServer
        }
    }
    return UserMessageDeliveryStatus.ReceivedByModel
}

@Composable
internal fun TelegramDeliveryTicks(
    status: UserMessageDeliveryStatus,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val sending = status == UserMessageDeliveryStatus.Sending
    val delivered = status == UserMessageDeliveryStatus.ReceivedByModel
    val tint = when (status) {
        UserMessageDeliveryStatus.Sending -> c.muted.copy(alpha = 0.78f)
        UserMessageDeliveryStatus.SentToServer -> c.muted.copy(alpha = 0.85f)
        UserMessageDeliveryStatus.ReceivedByModel -> c.blue
    }
    val description = when (status) {
        UserMessageDeliveryStatus.Sending -> tr("Sending to server…", "正在发送至服务端…")
        UserMessageDeliveryStatus.SentToServer -> tr("Sent to T3 server, waiting for model", "已发送到 T3 服务端，等待模型读取")
        UserMessageDeliveryStatus.ReceivedByModel -> tr("Delivered to model", "已送达模型，模型已知晓")
    }
    val tag = when (status) {
        UserMessageDeliveryStatus.Sending -> "msg-delivery-sending"
        UserMessageDeliveryStatus.SentToServer -> "msg-delivery-single-check"
        UserMessageDeliveryStatus.ReceivedByModel -> "msg-delivery-double-check"
    }
    val density = LocalDensity.current
    val stroke = remember(density) {
        Stroke(width = with(density) { 1.45.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val firstPath = remember { Path() }
    val secondPath = remember { Path() }
    TfTooltip(description) {
        Canvas(
            modifier = modifier
                .size(width = if (delivered) 18.dp else 13.dp, height = 11.dp)
                .testTag(tag)
                .semantics { contentDescription = description },
        ) {
            val h = size.height
            if (sending) {
                val r = minOf(size.width, h) * 0.44f
                val cx = size.width * 0.5f
                val cy = h * 0.52f
                drawCircle(color = tint, radius = r, center = androidx.compose.ui.geometry.Offset(cx, cy), style = stroke)
                firstPath.reset()
                firstPath.moveTo(cx, cy - r * 0.52f)
                firstPath.lineTo(cx, cy)
                firstPath.lineTo(cx + r * 0.48f, cy + r * 0.24f)
                drawPath(firstPath, color = tint, style = stroke)
            } else if (!delivered) {
                firstPath.reset()
                firstPath.moveTo(size.width * 0.14f, h * 0.56f)
                firstPath.lineTo(size.width * 0.42f, h * 0.84f)
                firstPath.lineTo(size.width * 0.88f, h * 0.20f)
                drawPath(firstPath, color = tint, style = stroke)
            } else {
                firstPath.reset()
                firstPath.moveTo(size.width * 0.08f, h * 0.56f)
                firstPath.lineTo(size.width * 0.29f, h * 0.84f)
                firstPath.lineTo(size.width * 0.64f, h * 0.20f)
                secondPath.reset()
                secondPath.moveTo(size.width * 0.42f, h * 0.66f)
                secondPath.lineTo(size.width * 0.55f, h * 0.84f)
                secondPath.lineTo(size.width * 0.92f, h * 0.20f)
                drawPath(firstPath, color = tint, style = stroke)
                drawPath(secondPath, color = tint, style = stroke)
            }
        }
    }
}

@Composable
internal fun MessageRow(
    message: ConversationMessage,
    stacked: Boolean,
    showMetadata: Boolean,
    showStreamingIndicator: Boolean = true,
    deliveryStatus: UserMessageDeliveryStatus? = null,
    shareTitle: String? = null,
    deferArtifacts: Boolean = false,
    overrideArtifactFiles: List<RemoteFileReference>? = null,
    freshAssistantEntrance: Boolean = false,
    continuesSteer: Boolean = false,
) {
    val c = Tf.colors
    val user = message.role == "user"
    // What is drawn; Copy and Share keep the message as written.
    val shownText = remember(message.text, user) { if (user) message.text else blankCodexQuestionFences(message.text) }
    val clipboard = LocalClipboardManager.current
    val layout = LocalConversationLayout.current
    // Both phone and wide columns shrink-wrap user bubbles up to their cap at the column's end; files sit under it (user) or at prose width.
    val cardWidth = if (!layout.wide) Modifier.fillMaxWidth(if (user) .86f else 1f) else Modifier.widthIn(max = (if (user) layout.bubbleMax else layout.proseMax).dp).fillMaxWidth()
    val needsInlineImageExclusion = !user && !message.streaming && !deferArtifacts && overrideArtifactFiles == null && message.text.contains("![")
    val inlineImagePaths = remember(if (needsInlineImageExclusion) message.text else "", needsInlineImageExclusion) {
        if (needsInlineImageExclusion) inlineMarkdownImagePaths(message.text) else emptySet()
    }
    val searchHighlight = LocalActiveThreadSearchHighlight.current
    val isActiveSearchMatch = searchHighlight != null && searchHighlight.activeMessageId == message.id
    val rowHighlightModifier = if (isActiveSearchMatch) {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.accentSoft.copy(alpha = 0.52f))
            .border(1.dp, c.accent, RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("search-active-message-${message.id}")
    } else {
        Modifier.fillMaxWidth()
    }
    Column(rowHighlightModifier, horizontalAlignment = if (user) Alignment.End else Alignment.Start) {
        if (user && message.freshContext) {
            FreshSessionDividerRow(Modifier.padding(bottom = 10.dp))
        }
        if (user) {
            val displayUser = remember(message.text, message.workflowScript) { formatUserMessageForDisplay(message) }
            if (displayUser.isWorkflowScript) {
                WorkflowScriptMessageBubble(
                    messageId = message.id,
                    script = displayUser.text,
                    modifier = if (layout.wide) Modifier.widthIn(max = layout.bubbleMax.dp) else Modifier.maxWidthFraction(.86f),
                )
            } else if (displayUser.text.isNotBlank()) {
                UserMessageBubble(
                    messageId = message.id,
                    displayUser = displayUser,
                    modifier = if (layout.wide) Modifier.widthIn(max = layout.bubbleMax.dp) else Modifier.maxWidthFraction(.86f),
                )
            }
        } else {
            MarkdownContent(
                text = shownText,
                modifier = Modifier.fillMaxWidth(),
                streaming = message.streaming,
                streamingId = message.id,
                freshEntrance = freshAssistantEntrance,
            )
        }
        MessageFileCards(
            message = message,
            modifier = cardWidth,
            excludePaths = inlineImagePaths,
            excludePathsResolved = true,
            defer = deferArtifacts,
            overrideFiles = overrideArtifactFiles,
        )
        val delivery = if (user) userMessageDelivery(message.inputIntent, message.itemStatus, continuesSteer) else null
        delivery?.let { DeliveryBadge(it) }
        val seenStreaming = remember(message.id) { booleanArrayOf(message.streaming) }
        if (message.streaming) {
            seenStreaming[0] = true
        }
        if (message.streaming && showStreamingIndicator) {
            val animationsOff = rememberAnimationsOff()
            LiveStatusShimmerRow(
                snapshot = LiveStatusSnapshot(label = tr("Writing…", "正在回复…")),
                modifier = Modifier.padding(top = 10.dp),
                style = TrefoilType.meta,
                baseColor = c.blue,
                leading = { WorkingSpinner(size = 14.dp, animated = !animationsOff) },
            )
        } else if (!message.streaming && (showMetadata || (user && deliveryStatus != null))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (user && showMetadata) {
                    val onRewind = LocalMessageRewind.current
                    val extras = LocalConversationExtras.current
                    val rollbackResolver = extras.resolveRollbackTarget
                    val rewindSlot = Modifier.size(44.dp)
                    val candidate = extras.onRollbackCheckpoint != null && rollbackResolver != null &&
                        !message.runId.isNullOrBlank() && isRewindableUserMessage(message)
                    val rewindableIds = LocalRewindableMessageIds.current ?: extras.rewindableMessageIds
                    val available = if (rewindableIds != null) {
                        candidate && onRewind != null && message.id in rewindableIds
                    } else {
                        // Fallback for unit tests rendering MessageRow without session-level batching.
                        var legacyAvailable by remember(message, rollbackResolver, onRewind) { mutableStateOf(false) }
                        if (candidate && onRewind != null && rollbackResolver != null) {
                            LaunchedEffect(message, rollbackResolver, onRewind) {
                                legacyAvailable = withContext(Dispatchers.Default) { rollbackResolver(message) != null }
                            }
                        }
                        legacyAvailable
                    }
                    if (available && onRewind != null) {
                        TfIconButton(
                            Icons.Default.History,
                            tr("Rewind and edit", "回滚并编辑"),
                            { onRewind(message) },
                            rewindSlot.testTag("rewind-message-${message.id}"),
                            iconSize = 15.dp,
                            tint = c.muted,
                            tooltip = tr("Rewind and edit", "回滚并编辑"),
                        )
                    } else if (candidate) {
                        // Restoring write access must not resize the metadata row between prompt and reply.
                        Spacer(rewindSlot)
                    }
                }
                val timestampFormat = LocalTimestampFormat.current
                val time = remember(message.updatedAt, message.createdAt, timestampFormat, showMetadata) {
                    if (showMetadata) messageTime(message.updatedAt ?: message.createdAt, timestampFormat) else null
                }
                time?.let { Text((if (!user) "T3 · " else "") + it, Modifier.padding(top = 6.dp, end = if (user) 4.dp else 0.dp), style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.muted) }
                if (user && deliveryStatus != null) {
                    TelegramDeliveryTicks(
                        status = deliveryStatus,
                        modifier = Modifier.padding(top = 6.dp, end = 4.dp),
                    )
                }
                // Wide column: with no timestamp in front, pull the 48dp button left so its glyph lines up with the prose edge (the hit area keeps its size).
                if (!user && showMetadata) {
                    val resolvedShareTitle = remember(shareTitle, message.text) {
                        shareTitle?.takeIf { it.isNotBlank() } ?: deriveShareTitle(message.text)
                    }
                    AssistantMessageActionBar(
                        message = message,
                        suggestedTitle = resolvedShareTitle,
                        offsetForWide = layout.wide && time == null,
                        animateReveal = seenStreaming[0],
                    )
                }
            }
        }
    }
}

@Composable
private fun DeliveryBadge(delivery: UserDelivery) {
    val c = Tf.colors
    val style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium)
    Row(
        Modifier
            .padding(top = 6.dp, end = 4.dp)
            .clearAndSetSemantics { contentDescription = delivery.description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!delivery.problem) {
            Text(delivery.label, style = style, color = c.muted)
        } else {
            if (delivery.steer) Text(tr("Steer ·", "转向引导 ·"), style = style, color = c.muted)
            Text(delivery.label, style = style, color = c.red)
        }
    }
}

private fun deriveShareTitle(markdown: String): String? =
    markdown.lineSequence()
        .map { it.trim().trimStart('#', '-', '*', '>', ' ') }
        .firstOrNull { it.isNotBlank() }
        ?.take(48)

@Composable
private fun AssistantMessageActionBar(
    message: ConversationMessage,
    suggestedTitle: String?,
    offsetForWide: Boolean,
    animateReveal: Boolean = false,
) {
    val c = Tf.colors
    val isDesktop = LocalDesktopWindowChrome.current != null
    val clipboard = LocalClipboardManager.current
    val saveMarkdown = rememberPlatformSaveMarkdown()
    val shareWithTitle = rememberPlatformShareTextWithTitle()
    var copied by remember(message.id) { mutableStateOf(false) }
    var copyAnimated by remember(message.id) { mutableStateOf(false) }
    var shared by remember(message.id) { mutableStateOf(false) }
    var shareMenuOpen by remember(message.id) { mutableStateOf(false) }

    if (copied) {
        LaunchedEffect(Unit) {
            delay(1500L)
            copied = false
        }
    }
    if (shared) {
        LaunchedEffect(Unit) {
            delay(1500L)
            shared = false
        }
    }

    val animationsOff = rememberAnimationsOff()
    val shouldReveal = animateReveal && !animationsOff
    val revealModifier = if (shouldReveal) {
        val revealProgress = remember(message.id) { Animatable(0f) }
        val revealOffsetPx = with(LocalDensity.current) { 5.dp.toPx() }
        LaunchedEffect(message.id) {
            if (revealProgress.value < 1f) {
                revealProgress.animateTo(1f, tween(durationMillis = 180, easing = ComposerEmphasizedDecelerate))
            }
        }
        Modifier.graphicsLayer {
            val p = revealProgress.value
            alpha = p
            translationY = (1f - p) * revealOffsetPx
        }
    } else {
        Modifier
    }
    val copyLabel = tr("Copy response", "复制回复")
    val copyTooltip = if (copied) tr("Copied", "已复制") else copyLabel
    val copyTint = if (copyAnimated) {
        val animatedTint by animateColorAsState(
            targetValue = if (copied) c.green else c.muted,
            animationSpec = tween(durationMillis = if (animationsOff) 0 else 160, easing = ComposerEmphasizedDecelerate),
            label = "assistant-copy-tint",
        )
        animatedTint
    } else {
        c.muted
    }

    val copyContent: @Composable () -> Unit = {
        if (copyAnimated) {
            AnimatedContent(
                targetState = copied,
                transitionSpec = {
                    if (animationsOff) {
                        EnterTransition.None togetherWith ExitTransition.None using null
                    } else {
                        (fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)) +
                            scaleIn(tween(150, easing = ComposerEmphasizedDecelerate), initialScale = 0.72f)) togetherWith
                            (fadeOut(tween(100)) + scaleOut(tween(100), targetScale = 0.72f)) using null
                    }
                },
                label = "assistant-copy-icon",
            ) { isCopied ->
                Icon(
                    imageVector = if (isCopied) TfIcons.Check else Icons.Default.ContentCopy,
                    contentDescription = copyLabel,
                    modifier = Modifier.size(15.dp),
                    tint = copyTint,
                )
            }
        } else {
            Icon(
                imageVector = Icons.Default.ContentCopy,
                contentDescription = copyLabel,
                modifier = Modifier.size(15.dp),
                tint = copyTint,
            )
        }
    }
    val onCopy: () -> Unit = {
        clipboard.setText(AnnotatedString(message.text))
        copyAnimated = true
        copied = true
    }

    Box(
        (if (offsetForWide) Modifier.offset(x = (-16).dp) else Modifier).then(revealModifier),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TfTooltip(copyTooltip) {
                if (isDesktop) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .handPointer()
                            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onCopy),
                        contentAlignment = Alignment.Center,
                    ) {
                        copyContent()
                    }
                } else {
                    IconButton(
                        onClick = onCopy,
                        modifier = Modifier.handPointer(),
                    ) {
                        copyContent()
                    }
                }
            }
            if (message.text.isNotBlank()) {
                Box {
                    AssistantActionIconButton(
                        isDesktop = isDesktop,
                        icon = if (shared) TfIcons.Check else Icons.Default.Share,
                        label = tr("Share response", "分享回复"),
                        onClick = {
                            if (saveMarkdown == null) {
                                shareWithTitle(message.text, suggestedTitle)
                            } else {
                                shareMenuOpen = true
                            }
                        },
                        iconSize = 15.dp,
                        tint = if (shared) c.green else c.muted,
                        tooltip = tr("Share response", "分享回复"),
                    )
                    if (saveMarkdown != null && shareMenuOpen) {
                        TfDropdownMenu(
                            expanded = true,
                            onDismissRequest = { shareMenuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(tr("Save as .md file", "保存为 .md 文件")) },
                                leadingIcon = { Icon(TfIcons.File, null, Modifier.size(16.dp), tint = c.muted) },
                                onClick = {
                                    shareMenuOpen = false
                                    if (saveMarkdown(message.text, suggestedTitle)) {
                                        shared = true
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(tr("Copy Markdown", "复制 Markdown")) },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp), tint = c.muted) },
                                onClick = {
                                    shareMenuOpen = false
                                    clipboard.setText(AnnotatedString(message.text))
                                    shared = true
                                },
                            )
                        }
                    }
                }
            }
            val onCite = LocalAssistantCiting.current.onCite
            if (onCite != null && message.text.isNotBlank()) {
                AssistantActionIconButton(
                    isDesktop = isDesktop,
                    icon = TfIcons.Quote,
                    label = tr("Cite part of this response", "引用此回复片段"),
                    onClick = { onCite(message) },
                    iconSize = 15.dp,
                    tint = c.muted,
                )
            }
            val forkReply = LocalForkReply.current?.takeIf { it.messageId == message.id }
            if (forkReply != null && !message.streaming) {
                ForkReplyButton(reply = forkReply)
            } else {
                val forking = LocalAssistantForking.current
                val forkRunId = message.runId?.trim()?.takeIf { it.isNotEmpty() }
                if (forking.onForkFromRun != null && forkRunId != null && !message.streaming) {
                    val isThisForking = forking.busyRunId == forkRunId
                    val anyForking = forking.busyRunId != null || LocalForkUi.current.state.busy
                    if (isThisForking) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("fork-message-busy-${message.id}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            WorkingSpinner(size = 14.dp, color = c.accent)
                        }
                    } else {
                        AssistantActionIconButton(
                            isDesktop = isDesktop,
                            icon = TfIcons.Fork,
                            label = tr("Fork from this response", "从此处分叉会话"),
                            onClick = { forking.onForkFromRun.invoke(forkRunId) },
                            enabled = !anyForking,
                            iconSize = 15.dp,
                            tint = if (anyForking) c.muted.copy(alpha = 0.4f) else c.muted,
                            tooltip = tr("Fork from this response", "从此处分叉会话"),
                            modifier = Modifier.testTag("fork-message-${message.id}"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantActionIconButton(
    isDesktop: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified,
    iconSize: Dp = 15.dp,
    tooltip: String = label,
) {
    if (!isDesktop) {
        TfIconButton(
            icon = icon,
            label = label,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            tint = tint,
            iconSize = iconSize,
            tooltip = tooltip,
        )
        return
    }
    TfTooltip(tooltip) {
        Box(
            modifier = modifier
                .size(36.dp)
                .clip(CircleShape)
                .handPointer(enabled)
                .clickable(
                    enabled = enabled,
                    interactionSource = null,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(iconSize),
                tint = tint,
            )
        }
    }
}

private val messageTimeFormatterSystem: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val messageTimeFormatter24: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val messageTimeFormatter12: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")

private fun messageTime(
    value: String?,
    format: com.tajchert.trefoil.ui.settings.TimestampFormatMode = com.tajchert.trefoil.ui.settings.TimestampFormatMode.System,
): String? {
    val instant = timelineInstant(value) ?: return null
    val formatter = when (format) {
        com.tajchert.trefoil.ui.settings.TimestampFormatMode.System -> messageTimeFormatterSystem
        com.tajchert.trefoil.ui.settings.TimestampFormatMode.H24 -> messageTimeFormatter24
        com.tajchert.trefoil.ui.settings.TimestampFormatMode.H12 -> messageTimeFormatter12
    }
    return formatter.withZone(ZoneId.systemDefault()).format(instant)
}

/** Caps maximum width to [fraction] of the incoming maxWidth while letting the child shrink-wrap narrower content. */
private fun Modifier.maxWidthFraction(fraction: Float): Modifier = layout { measurable, constraints ->
    val maxWidth = if (constraints.hasBoundedWidth) (constraints.maxWidth * fraction).roundToInt() else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = minOf(constraints.minWidth, maxWidth), maxWidth = maxWidth))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

/* ---------- Work log: flat, muted rows (after T3 Code's TimelineWorkGroupRows) ---------- */

private class CachedWorkRowStyle(
    val meta: androidx.compose.ui.text.TextStyle,
    val style: androidx.compose.ui.text.TextStyle,
)

@Volatile
private var workRowTextCache: CachedWorkRowStyle? = null

internal val WorkRowText: androidx.compose.ui.text.TextStyle
    get() {
        val meta = TrefoilType.meta
        val cached = workRowTextCache
        if (cached != null && (cached.meta === meta || cached.meta == meta)) {
            return cached.style
        }
        return meta.copy(fontSize = 14.sp, fontWeight = FontWeight.Normal).also { style ->
            workRowTextCache = CachedWorkRowStyle(meta, style)
        }
    }

internal fun WorkIcon.toImageVector(): ImageVector = when (this) {
    WorkIcon.Read -> TfIcons.Eye
    WorkIcon.Edit -> TfIcons.SquarePen
    WorkIcon.Command -> TfIcons.Terminal
    WorkIcon.CodeSearch -> TfIcons.Search
    WorkIcon.WebSearch -> TfIcons.Globe
    WorkIcon.Browser -> TfIcons.Browser
    WorkIcon.Device -> TfIcons.Smartphone
    WorkIcon.Agent -> TfIcons.Bot
    WorkIcon.Html -> TfIcons.Code
    WorkIcon.PullRequest -> TfIcons.PullRequest
    WorkIcon.Todo -> TfIcons.Checklist
    WorkIcon.Notice -> TfIcons.Bolt
    WorkIcon.Stop -> TfIcons.Stop
    WorkIcon.Other -> TfIcons.Wrench
    WorkIcon.Mixed -> TfIcons.Hammer
    WorkIcon.Reasoning -> TfIcons.Reasoning
    WorkIcon.Error -> TfIcons.CircleAlert
}

private val WorkIcon.vector: ImageVector get() = toImageVector()

@Composable
private fun RotatingChevron(
    expanded: Boolean,
    contentDescription: String?,
    size: androidx.compose.ui.unit.Dp = 14.dp,
    tint: Color = Tf.colors.muted,
) {
    val animationsOff = rememberAnimationsOff()
    val angleState = animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate),
        label = "disclosure-chevron",
    )
    Icon(
        TfIcons.ChevronRight,
        contentDescription = contentDescription,
        modifier = Modifier.size(size).graphicsLayer { rotationZ = angleState.value },
        tint = tint,
    )
}

/** Tracks current disclosure nesting depth so nested tree guides adapt spacing and visual weight cleanly. */
internal val LocalBranchDepth = compositionLocalOf { 0 }

internal data class BranchGuideMetrics(
    val railX: Dp,
    val hookEndX: Dp,
    val contentStart: Dp,
    val cornerRadius: Dp,
    val strokeWidth: Dp,
    val guideAlpha: Float,
)

internal fun branchGuideMetrics(
    depth: Int,
    railX: Dp = 8.dp,
    compact: Boolean = false,
): BranchGuideMetrics {
    val clamped = depth.coerceAtLeast(0)
    val effectiveRailX = if (compact) minOf(railX, 6.dp) else railX
    val hookLength = when {
        compact -> 6.dp
        clamped == 0 -> 10.dp
        clamped == 1 -> 8.dp
        else -> 6.dp
    }
    val gapAfterHook = when {
        compact -> 4.dp
        clamped == 0 -> 6.dp
        clamped == 1 -> 5.dp
        else -> 4.dp
    }
    val rawStart = effectiveRailX + hookLength + gapAfterHook
    val contentStart = when {
        compact -> rawStart
        clamped == 0 -> maxOf(24.dp, rawStart)
        clamped == 1 -> maxOf(20.dp, rawStart)
        else -> maxOf(16.dp, rawStart)
    }
    val cornerRadius = when {
        compact -> 5.dp
        clamped == 0 -> 6.dp
        else -> 5.dp
    }
    val strokeWidth = if (clamped == 0) 1.25.dp else 1.1.dp
    val alpha = when (clamped) {
        0 -> 0.38f
        1 -> 0.30f
        2 -> 0.24f
        else -> 0.19f
    }
    return BranchGuideMetrics(
        railX = effectiveRailX,
        hookEndX = effectiveRailX + hookLength,
        contentStart = contentStart,
        cornerRadius = cornerRadius,
        strokeWidth = strokeWidth,
        guideAlpha = alpha,
    )
}

/**
 * Unified rounded `╰─` tree-branch container for expandable disclosure sections.
 * Automatically reads [LocalBranchDepth] and provides `depth + 1` to children so arbitrary nesting
 * (e.g. CompletedWork -> WorkGroup -> WorkEntry -> Raw JSON) keeps aligned rails and comfortable width.
 */
@Composable
internal fun NestedTreeBranch(
    modifier: Modifier = Modifier,
    railX: Dp = 8.dp,
    topPadding: Dp = 2.dp,
    bottomPadding: Dp = 4.dp,
    endOffsetFromBottom: Dp = 12.dp,
    verticalSpacing: Dp = 0.dp,
    compact: Boolean = false,
    animateSize: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tf.colors
    val depth = LocalBranchDepth.current
    val animationsOff = rememberAnimationsOff()
    val metrics = remember(depth, railX, compact) { branchGuideMetrics(depth, railX, compact) }
    val guideColor = c.muted.copy(alpha = metrics.guideAlpha)
    val arrangement = if (verticalSpacing > 0.dp) Arrangement.spacedBy(verticalSpacing) else Arrangement.Top
    CompositionLocalProvider(LocalBranchDepth provides (depth + 1)) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .then(
                    if (animateSize && !animationsOff) {
                        Modifier.animateContentSize(TfMotion.SpatialIntSizeSpring)
                    } else {
                        Modifier
                    },
                )
                .drawWithCache {
                    val railXPx = metrics.railX.toPx()
                    val endXPx = metrics.hookEndX.toPx()
                    val endOffsetPx = endOffsetFromBottom.toPx()
                    val minEndY = (metrics.cornerRadius.toPx() + 2.dp.toPx()).coerceAtMost(size.height)
                    val endY = (size.height - endOffsetPx).coerceIn(minEndY, size.height)
                    val radius = minOf(
                        metrics.cornerRadius.toPx(),
                        endY,
                        (endXPx - railXPx).coerceAtLeast(0f),
                    )
                    val path = Path().apply {
                        moveTo(railXPx, 0f)
                        lineTo(railXPx, (endY - radius).coerceAtLeast(0f))
                        quadraticTo(railXPx, endY, railXPx + radius, endY)
                        lineTo(endXPx, endY)
                    }
                    val stroke = Stroke(
                        width = metrics.strokeWidth.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    )
                    onDrawBehind {
                        drawPath(path = path, color = guideColor, style = stroke)
                    }
                }
                .padding(start = metrics.contentStart, top = topPadding, bottom = bottomPadding),
            verticalArrangement = arrangement,
            content = content,
        )
    }
}

@Composable
private fun DisclosureAnimatedContent(
    visible: Boolean,
    expandFrom: Alignment.Vertical = Alignment.Top,
    content: @Composable () -> Unit,
) {
    val animationsOff = rememberAnimationsOff()
    AnimatedVisibility(
        visible = visible,
        enter = if (animationsOff) EnterTransition.None else expandVertically(TfMotion.SpatialIntSizeSpring, expandFrom = expandFrom) + fadeIn(TfMotion.ComposerStageFloatSpring),
        exit = if (animationsOff) ExitTransition.None else shrinkVertically(TfMotion.SpatialIntSizeSpring, shrinkTowards = expandFrom) + fadeOut(tween(90)),
    ) {
        content()
    }
}

/** One 26dp row: icon (or spinner) + single-line label + optional trailing content + small chevron when it toggles something. */
@Composable
private fun WorkRow(
    icon: ImageVector, iconTint: Color, label: String, labelColor: Color, expanded: Boolean?, onClick: (() -> Unit)?, onClickLabel: String,
    spinner: Boolean = false, description: String? = null, wrapLabel: Boolean = false, labelWeight: FontWeight? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val c = Tf.colors
    val stateDesc = if (expanded == true) tr("Expanded", "已展开") else tr("Collapsed", "已折叠")
    Row(Modifier.fillMaxWidth().heightIn(min = 30.dp)
        .then(if (onClick != null) Modifier.focusRing().handPointer().clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = onClick) else Modifier)
        .then(if (description != null || (expanded != null && onClick != null)) Modifier.semantics(mergeDescendants = true) {
            description?.let { contentDescription = it }
            if (expanded != null && onClick != null) stateDescription = stateDesc
        } else Modifier)
        .padding(vertical = 4.dp), verticalAlignment = if (wrapLabel) Alignment.Top else Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val style = if (labelWeight != null) WorkRowText.copy(fontWeight = labelWeight) else WorkRowText
        if (spinner && !wrapLabel) {
            val animationsOff = rememberAnimationsOff()
            LiveStatusShimmerRow(
                snapshot = LiveStatusSnapshot(label = label, icon = icon),
                modifier = Modifier.weight(1f, fill = false),
                style = style,
                baseColor = labelColor,
                leading = { WorkingSpinner(size = 16.dp, animated = !animationsOff) },
            )
        } else {
            // A wrapped label's icon centres on its first line (18sp line height) rather than the whole block.
            val iconModifier = if (wrapLabel) Modifier.padding(top = 1.dp).size(16.dp) else Modifier.size(16.dp)
            if (spinner) WorkingSpinner(size = 16.dp, animated = !rememberAnimationsOff()) else Icon(icon, null, iconModifier, tint = iconTint)
            // Wrapped labels are notices: the whole text is the content, so it stays selectable (e.g. a login command to copy).
            if (wrapLabel) LazySelectionContainer(Modifier.weight(1f, fill = false)) { Text(label, style = style, color = labelColor) }
            else Text(label, Modifier.weight(1f, fill = false), style = style, color = labelColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
        if (expanded != null) RotatingChevron(expanded = expanded, contentDescription = null, size = 14.dp, tint = c.muted)
    }
}

/** "Worked for 42s": a quiet fold row with a divider beneath; expanded it reveals the run's messages and work groups inline. */
@Composable
internal fun CompletedWork(
    work: ConversationEntry.Work, canLoadActivity: Boolean, onLoadActivity: (String) -> Unit, initiallyExpanded: Boolean = false,
    subagents: List<Subagent> = emptyList(), onOpenThread: ((String) -> Unit)? = null, onOpenAgents: (() -> Unit)? = null,
    models: List<ModelOption> = emptyList(),
) {
    var expanded by rememberSaveable(work.key) { mutableStateOf(initiallyExpanded) }
    val c = Tf.colors
    val toggleLabel = if (expanded) tr("Collapse completed work", "折叠已完成工作") else tr("Expand completed work", "展开已完成工作")
    val stateDesc = if (expanded) tr("Expanded", "已展开") else tr("Collapsed", "已折叠")
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).focusRing().handPointer().clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
            .semantics { stateDescription = stateDesc }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RollingNumericText(
                text = work.label,
                modifier = Modifier.weight(1f, fill = false),
                style = WorkRowText,
                color = c.muted,
                overflow = TextOverflow.Ellipsis,
                allowTrailingEllipsis = true,
            )
            RotatingChevron(expanded = expanded, contentDescription = toggleLabel, size = 14.dp, tint = c.muted)
        }
        HorizontalDivider(color = c.line)
        DisclosureAnimatedContent(visible = expanded) {
            NestedTreeBranch(
                modifier = Modifier.testTag("completed-work-branch"),
                railX = 6.dp,
                topPadding = 10.dp,
                bottomPadding = 6.dp,
                endOffsetFromBottom = 14.dp,
                verticalSpacing = 6.dp,
            ) {
                work.entries.forEachIndexed { index, entry ->
                    val prev = work.entries.getOrNull(index - 1)
                    val extraTop = if (prev != null && (prev is ConversationEntry.Message || entry is ConversationEntry.Message)) 10.dp else 0.dp
                    key(entry.key) {
                        Box(if (extraTop > 0.dp) Modifier.padding(top = extraTop) else Modifier) {
                            when (entry) {
                                is ConversationEntry.Message -> MessageRow(entry.message, false, false)
                                is ConversationEntry.Activities -> if (entry.isSubagentGroup) SubagentActivityRows(entry.activities, subagents, onOpenThread, onOpenAgents, models)
                                    else WorkGroup(entry.activities, live = false, canLoadActivity = canLoadActivity, onLoadActivity = onLoadActivity)
                                is ConversationEntry.HtmlRender, is ConversationEntry.Work -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class LiveBranchStage { Settled, HeaderLive, BranchExpanded }

/**
 * A run of consecutive activities. Zero visible entries render nothing, one renders as a single entry row, two or more get a
 * summary header that toggles the entry rows. [live] means the group belongs to the active run. Failures stay subtle: no
 * auto-expansion, and headers carry no failure visual (only the accessibility description).
 */
@Composable
internal fun WorkGroup(
    activities: List<ToolActivity>,
    live: Boolean = false,
    canLoadActivity: Boolean = false,
    onLoadActivity: (String) -> Unit = {},
    initiallyExpanded: Boolean = false,
    isTrailingLiveGroup: Boolean = live,
) {
    val visible = remember(activities) { activities.filter { it.visibleInGroup() } }
    if (visible.isEmpty()) return
    val c = Tf.colors
    val images = remember(activities) { viewedImages(activities) }
    val animateEntrance = live && !rememberAnimationsOff()
    val workGroupThreadScope = LocalActiveThreadId.current.orEmpty()
    val workGroupEntranceKey = remember(workGroupThreadScope, activities.first().id) {
        "work-group:$workGroupThreadScope:${activities.first().id}"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .riseFromBottomEntrance(
                enabled = animateEntrance,
                offsetDp = 14.dp,
                durationMs = 180,
                entranceKey = workGroupEntranceKey,
            ),
    ) {
        if (visible.size == 1) WorkEntry(visible.single(), single = true, live = live, canLoadActivity = canLoadActivity, onLoadActivity = onLoadActivity, initiallyExpanded = initiallyExpanded)
        else {
            val isChinese = isChineseLocale()
            val animationsOff = rememberAnimationsOff()
            val summary = remember(visible, isChinese) { summarizeWorkGroup(visible) }
            var expanded by rememberSaveable(activities.first().id) { mutableStateOf(initiallyExpanded) }
            val running = if (live) visible.lastOrNull { it.isRunning } else null
            val hasRunning = running != null
            val wantBranch = live && isTrailingLiveGroup && hasRunning
            // Three-stage choreography so the static summary header and the branch preview NEVER overlap:
            //   1) Resuming (Settled -> HeaderLive -> BranchExpanded): switch header away from the static count
            //      summary to the live step first (140ms), then smoothly expand the branch upward beneath it.
            //   2) Settling (BranchExpanded -> HeaderLive -> Settled): briefly debounce consecutive inter-tool gaps
            //      (220ms while still trailing), collapse the branch completely first (190ms > 170ms shrink), and
            //      only then switch the header back to the static count summary.
            // Keyed on booleans (not the changing `ToolActivity` instance) so streaming tool deltas never cancel
            // or short-circuit an in-flight transition.
            val everLive = remember(activities.first().id) { booleanArrayOf(live || hasRunning) }
            if (live || hasRunning) everLive[0] = true
            val effectiveRunning: ToolActivity?
            val isBranchExpandedStage: Boolean
            if (!animationsOff && everLive[0]) {
                var heldRunning by remember(activities.first().id) { mutableStateOf(running) }
                if (running != null) {
                    heldRunning = running
                }
                var branchStage by remember(activities.first().id) {
                    mutableStateOf(if (wantBranch) LiveBranchStage.BranchExpanded else LiveBranchStage.Settled)
                }
                val stageTimer = remember(activities.first().id) { Animatable(0f) }
                LaunchedEffect(live, isTrailingLiveGroup, hasRunning, animationsOff) {
                    suspend fun awaitFrames(durationMs: Int) {
                        stageTimer.snapTo(0f)
                        stageTimer.animateTo(1f, tween(durationMs, easing = LinearEasing))
                    }
                    if (wantBranch) {
                        when (branchStage) {
                            LiveBranchStage.Settled -> {
                                branchStage = LiveBranchStage.HeaderLive
                                awaitFrames(140)
                                branchStage = LiveBranchStage.BranchExpanded
                            }
                            LiveBranchStage.HeaderLive -> {
                                awaitFrames(140)
                                branchStage = LiveBranchStage.BranchExpanded
                            }
                            LiveBranchStage.BranchExpanded -> Unit
                        }
                    } else {
                        when (branchStage) {
                            LiveBranchStage.BranchExpanded -> {
                                // Only hold across brief inter-tool gaps while this group is still the trailing live group.
                                if (live && isTrailingLiveGroup) {
                                    awaitFrames(220)
                                }
                                branchStage = LiveBranchStage.HeaderLive
                                awaitFrames(190)
                                heldRunning = null
                                branchStage = LiveBranchStage.Settled
                            }
                            LiveBranchStage.HeaderLive -> {
                                awaitFrames(190)
                                heldRunning = null
                                branchStage = LiveBranchStage.Settled
                            }
                            LiveBranchStage.Settled -> {
                                heldRunning = null
                            }
                        }
                    }
                }
                effectiveRunning = when {
                    !live && branchStage == LiveBranchStage.Settled -> null
                    branchStage == LiveBranchStage.Settled -> running
                    else -> running ?: heldRunning
                }
                isBranchExpandedStage = branchStage == LiveBranchStage.BranchExpanded
            } else {
                effectiveRunning = running
                isBranchExpandedStage = wantBranch
            }
            // A running entry outside the live run has an unknown outcome; the header must say so even while the group is collapsed.
            val stale = remember(visible, live) { !live && visible.any { it.isRunning } }
            val base = effectiveRunning?.let(::liveWorkLabel) ?: summary.label
            val unknownOutcome = tr("outcome unknown", "结果未知")
            val label = if (stale) "$base · $unknownOutcome" else base
            val groupStats = remember(visible) { workGroupFileChangeStats(visible) }
            val branchLines = remember(visible, isBranchExpandedStage, isChinese) {
                if (isBranchExpandedStage) summarizeWorkGroupBranch(visible) else emptyList()
            }
            // Hard invariant: never display the live branch while the header shows the static count summary.
            val showLiveBranch = isBranchExpandedStage && effectiveRunning != null && !expanded && branchLines.isNotEmpty()
            val showHeaderStats = !expanded && !showLiveBranch && effectiveRunning == null && groupStats != null
            val description = listOfNotNull(
                if (summary.hasFailure) tr("tool call failed", "工具调用失败") else null,
                if (stale) unknownOutcome else null,
                if (showHeaderStats) "+${groupStats.first} −${groupStats.second}" else null,
            )
            val branchSnapshot = remember(activities.first().id) {
                object { var lines: List<WorkGroupBranchLine> = branchLines }
            }
            if (branchLines.isNotEmpty()) branchSnapshot.lines = branchLines
            WorkRow(
                summary.icon.vector,
                c.muted.copy(alpha = .7f),
                label,
                c.muted,
                expanded,
                { expanded = !expanded },
                if (expanded) tr("Collapse work details", "折叠工作详情") else tr("Expand work details", "展开工作详情"),
                spinner = effectiveRunning != null,
                description = if (description.isEmpty()) null else (listOf(base) + description).joinToString(tr(", ", "，")),
            ) {
                if (showHeaderStats) {
                    RollingNumberText(value = groupStats.first, style = TrefoilType.mono, color = c.green, prefix = "+")
                    RollingNumberText(value = groupStats.second, style = TrefoilType.mono, color = c.red, prefix = "−")
                }
            }
            DisclosureAnimatedContent(visible = showLiveBranch, expandFrom = Alignment.Bottom) {
                val shownLines = branchLines.ifEmpty { branchSnapshot.lines }
                if (shownLines.isNotEmpty()) {
                    WorkGroupLiveBranch(
                        lines = shownLines,
                        onExpand = { expanded = true },
                    )
                }
            }
            DisclosureAnimatedContent(visible = expanded) {
                NestedTreeBranch(
                    modifier = Modifier.testTag("work-group-expanded-branch"),
                    railX = 8.dp,
                    topPadding = 2.dp,
                    bottomPadding = 4.dp,
                    endOffsetFromBottom = 15.dp,
                ) {
                    visible.forEach { activity -> key(activity.id) { WorkEntry(activity, single = false, live = live, canLoadActivity = canLoadActivity, onLoadActivity = onLoadActivity) } }
                }
            }
        }
        if (images.isNotEmpty()) LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 24.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(items = images, key = { it.identity }, contentType = { "work-group-image" }) { reference ->
                Box(Modifier.width(160.dp)) { InlineOrCard(reference) }
            }
        }
    }
}

/**
 * Compact categorized branch summary rendered beneath a collapsed live [WorkGroup]:
 * delegates the rounded `╰─` guide to [NestedTreeBranch] (scaling end-anchor with `sp` font metrics)
 * and renders icon + Apple-style rolling counters aligned cleanly with the header label.
 */
@Composable
private fun WorkGroupLiveBranch(
    lines: List<WorkGroupBranchLine>,
    onExpand: () -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val iconColor = c.muted.copy(alpha = 0.74f)
    val lineColor = c.muted.copy(alpha = 0.86f)
    val expandLabel = tr("Expand work details", "展开工作详情")
    val lineStyle = remember(TrefoilType.meta) {
        TrefoilType.meta.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
    }
    val statStyle = remember(TrefoilType.mono) {
        TrefoilType.mono.copy(fontSize = 11.5.sp, lineHeight = 16.sp)
    }
    val previewMonoStyle = remember(TrefoilType.mono) {
        TrefoilType.mono.copy(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
    }
    val previewMetaStyle = remember(TrefoilType.meta) {
        TrefoilType.meta.copy(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
    }
    val density = LocalDensity.current
    val lastLineMidOffset = with(density) { 8.sp.toDp() } + 4.dp
    NestedTreeBranch(
        modifier = Modifier
            .testTag("work-group-live-branch")
            .focusRing()
            .handPointer()
            .clickable(role = Role.Button, onClickLabel = expandLabel, onClick = onExpand),
        railX = 8.dp,
        topPadding = 1.dp,
        bottomPadding = 4.dp,
        endOffsetFromBottom = lastLineMidOffset,
        verticalSpacing = 3.dp,
        animateSize = false,
    ) {
        lines.forEach { item ->
            key(item.key) {
                WorkGroupBranchRow(
                    item = item,
                    animationsOff = animationsOff,
                    iconColor = iconColor,
                    lineColor = lineColor,
                    lineStyle = lineStyle,
                    statStyle = statStyle,
                    previewMonoStyle = previewMonoStyle,
                    previewMetaStyle = previewMetaStyle,
                )
            }
        }
    }
}

@Composable
private fun WorkGroupBranchRow(
    item: WorkGroupBranchLine,
    animationsOff: Boolean,
    iconColor: Color,
    lineColor: Color,
    lineStyle: androidx.compose.ui.text.TextStyle,
    statStyle: androidx.compose.ui.text.TextStyle,
    previewMonoStyle: androidx.compose.ui.text.TextStyle,
    previewMetaStyle: androidx.compose.ui.text.TextStyle,
) {
    val c = Tf.colors
    val entranceProgress = remember { Animatable(if (animationsOff) 1f else 0f) }
    LaunchedEffect(animationsOff) {
        if (animationsOff) {
            entranceProgress.snapTo(1f)
        } else if (entranceProgress.value < 1f) {
            entranceProgress.animateTo(1f, tween(180, easing = ComposerEmphasizedDecelerate))
        }
    }
    val density = LocalDensity.current
    val slideOffsetPx = with(density) { 4.dp.toPx() }
    val rowTint = if (item.failedCount > 0) c.red.copy(alpha = 0.72f) else iconColor
    val hasPreviews = item.recentItems.isNotEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = entranceProgress.value
                alpha = p
                translationY = (1f - p) * -slideOffsetPx
            }
            .semantics(mergeDescendants = true) {
                contentDescription = buildString {
                    append(item.text)
                    if (item.addedLines > 0) append(" +${item.addedLines}")
                    if (item.removedLines > 0) append(" -${item.removedLines}")
                    if (item.failedCount > 0) append(" (${item.failedCount} failed)")
                }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = item.icon.vector,
            contentDescription = null,
            modifier = Modifier.size(12.5.dp),
            tint = rowTint,
        )
        Row(
            modifier = if (hasPreviews) Modifier else Modifier.weight(1f, fill = false),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item.count != null) {
                if (item.prefix.isNotEmpty()) {
                    Text(
                        text = item.prefix,
                        style = lineStyle,
                        color = lineColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (hasPreviews) Modifier else Modifier.weight(1f, fill = false),
                    )
                }
                RollingNumberText(
                    value = item.count,
                    style = lineStyle,
                    color = lineColor,
                )
                if (item.suffix.isNotEmpty()) {
                    Text(
                        text = item.suffix,
                        style = lineStyle,
                        color = lineColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = item.prefix,
                    style = lineStyle,
                    color = lineColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (item.addedLines > 0 || item.removedLines > 0) {
            RollingNumberText(
                value = item.addedLines,
                style = statStyle,
                color = c.green,
                prefix = "+",
            )
            RollingNumberText(
                value = item.removedLines,
                style = statStyle,
                color = c.red,
                prefix = "−",
            )
        }
        if (item.failedCount > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "· ",
                    style = lineStyle,
                    color = c.red.copy(alpha = 0.82f),
                    maxLines = 1,
                )
                RollingNumberText(
                    value = item.failedCount,
                    style = lineStyle,
                    color = c.red.copy(alpha = 0.82f),
                )
                Text(
                    text = tr(" failed", " 失败"),
                    style = lineStyle,
                    color = c.red.copy(alpha = 0.82f),
                    maxLines = 1,
                )
            }
        }
        if (hasPreviews) {
            val useMono = item.icon != WorkIcon.Reasoning && item.icon != WorkIcon.Agent
            BranchPreviewTicker(
                items = item.recentItems,
                animationsOff = animationsOff,
                style = if (useMono) previewMonoStyle else previewMetaStyle,
                chipMaxWidth = if (useMono) 112.dp else 164.dp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private class BranchTickerSlot(
    val item: WorkGroupBranchPreviewItem,
    targetIndex: Int,
    exiting: Boolean,
    val animateEnter: Boolean,
    initialX: Float,
) {
    var targetIndex by mutableIntStateOf(targetIndex)
    var exiting by mutableStateOf(exiting)
    // Non-snapshot layout targets so measuring in Layout never writes snapshot state and triggers secondary recomposition.
    @Volatile var targetX: Float = 0f
    @Volatile var xInitialized: Boolean = false
    val xAnim = Animatable(initialX)
    val alphaAnim = Animatable(if (animateEnter) 0f else 1f)
    val scaleAnim = Animatable(if (animateEnter) 0.92f else 1f)
}

/**
 * Live trailing ticker for a collapsed [WorkGroupBranchRow]:
 * renders clean comma-separated text (no pill background) where newly arriving items slide in from
 * the leading edge, older items glide right with fading recency tiers, and displaced items fade out.
 */
@Composable
private fun BranchPreviewTicker(
    items: List<WorkGroupBranchPreviewItem>,
    animationsOff: Boolean,
    style: androidx.compose.ui.text.TextStyle,
    chipMaxWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val density = LocalDensity.current
    val gapPx = with(density) { 4.dp.toPx() }
    val enterShiftPx = with(density) { 10.dp.toPx() }
    val exitShiftPx = with(density) { 14.dp.toPx() }
    val minVisibleWidthPx = with(density) { 28.dp.toPx() }
    val fadeEdgePx = with(density) { 18.dp.toPx() }

    var animatedSlots by remember {
        mutableStateOf(
            items.mapIndexed { idx, item ->
                BranchTickerSlot(item = item, targetIndex = idx, exiting = false, animateEnter = false, initialX = 0f)
            },
        )
    }

    // Reconcile active vs. displaced slots outside composition to avoid mutating snapshot state during composition.
    LaunchedEffect(items, animationsOff) {
        if (animationsOff) {
            animatedSlots = items.mapIndexed { idx, item ->
                BranchTickerSlot(item = item, targetIndex = idx, exiting = false, animateEnter = false, initialX = 0f)
            }
            return@LaunchedEffect
        }
        val currentSlots = animatedSlots
        val alreadySynced = currentSlots.size == items.size && currentSlots.indices.all { i ->
            val slot = currentSlots[i]
            !slot.exiting && slot.item.id == items[i].id && slot.item.label == items[i].label
        }
        if (alreadySynced) return@LaunchedEffect

        val incomingIndexById = HashMap<String, Int>(items.size * 2)
        items.forEachIndexed { idx, item -> incomingIndexById[item.id] = idx }

        val existingById = HashMap<String, BranchTickerSlot>(currentSlots.size * 2)
        for (slot in currentSlots) existingById[slot.item.id] = slot

        val nextOrder = ArrayList<BranchTickerSlot>(items.size + 2)
        items.forEachIndexed { idx, item ->
            val reused = existingById[item.id]
            if (reused != null && reused.item.label == item.label) {
                reused.targetIndex = idx
                reused.exiting = false
                nextOrder.add(reused)
            } else {
                nextOrder.add(
                    BranchTickerSlot(
                        item = item,
                        targetIndex = idx,
                        exiting = false,
                        animateEnter = true,
                        initialX = -enterShiftPx,
                    ),
                )
            }
        }
        var exitingKept = 0
        for (slot in currentSlots) {
            if (slot.item.id !in incomingIndexById && exitingKept < 2) {
                slot.exiting = true
                nextOrder.add(slot)
                exitingKept++
            }
        }
        animatedSlots = nextOrder
    }

    val displaySlots = if (animationsOff) {
        remember(items) {
            items.mapIndexed { idx, item ->
                BranchTickerSlot(item = item, targetIndex = idx, exiting = false, animateEnter = false, initialX = 0f)
            }
        }
    } else {
        animatedSlots
    }

    val overflowRef = remember { booleanArrayOf(false) }
    val layoutTargetSignals = remember { Channel<Unit>(Channel.CONFLATED) }

    // Drive enter/shift/exit animations per slot in LaunchedEffect without writing snapshot state during measure.
    LaunchedEffect(displaySlots, animationsOff) {
        fun syncSlotAnimations() {
            for (slot in displaySlots) {
                if (animationsOff) {
                    launch {
                        slot.xAnim.snapTo(slot.targetX)
                        slot.alphaAnim.snapTo(1f)
                        slot.scaleAnim.snapTo(1f)
                    }
                } else if (slot.exiting) {
                    launch {
                        val slideJob = launch {
                            slot.xAnim.animateTo(
                                targetValue = slot.xAnim.value + exitShiftPx,
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                            )
                        }
                        slot.alphaAnim.animateTo(0f, tween(durationMillis = 160, easing = FastOutSlowInEasing))
                        slideJob.join()
                        animatedSlots = animatedSlots.filterNot { it === slot }
                    }
                } else if (slot.xInitialized) {
                    val destX = slot.targetX
                    if (!slot.animateEnter && slot.xAnim.value == 0f && destX != 0f && slot.alphaAnim.value == 1f) {
                        launch { slot.xAnim.snapTo(destX) }
                    } else if (slot.xAnim.targetValue != destX) {
                        launch {
                            slot.xAnim.animateTo(destX, spring(dampingRatio = 0.84f, stiffness = 520f))
                        }
                    }
                    if (slot.alphaAnim.targetValue < 1f) {
                        launch {
                            slot.alphaAnim.animateTo(1f, tween(durationMillis = 190, easing = ComposerEmphasizedDecelerate))
                        }
                    }
                    if (slot.scaleAnim.targetValue < 1f) {
                        launch {
                            slot.scaleAnim.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 560f))
                        }
                    }
                }
            }
        }
        syncSlotAnimations()
        for (signal in layoutTargetSignals) {
            syncSlotAnimations()
        }
    }

    val useSolidScrim = !c.hasBackdrop && c.bg.alpha >= 1f
    val scrimColor = c.bg
    val scrimTransparent = remember(scrimColor) { scrimColor.copy(alpha = 0f) }
    val contentModifier = modifier
        .padding(start = 2.dp)
        .clipToBounds()
        .then(
            if (useSolidScrim) {
                Modifier.drawWithCache {
                    val w = size.width
                    val fadeBrush = if (w > fadeEdgePx) {
                        Brush.horizontalGradient(
                            colors = listOf(scrimTransparent, scrimColor),
                            startX = w - fadeEdgePx,
                            endX = w,
                        )
                    } else {
                        null
                    }
                    onDrawWithContent {
                        drawContent()
                        if (overflowRef[0] && fadeBrush != null) {
                            drawRect(
                                brush = fadeBrush,
                                topLeft = Offset(size.width - fadeEdgePx, 0f),
                                size = Size(fadeEdgePx, size.height),
                            )
                        }
                    }
                }
            } else {
                Modifier
                    .graphicsLayer {
                        compositingStrategy = if (overflowRef[0]) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                    }
                    .drawWithCache {
                        val w = size.width
                        val fadeBrush = if (w > fadeEdgePx) {
                            Brush.horizontalGradient(
                                colors = listOf(Color.Black, Color.Transparent),
                                startX = w - fadeEdgePx,
                                endX = w,
                            )
                        } else {
                            null
                        }
                        onDrawWithContent {
                            drawContent()
                            if (overflowRef[0] && fadeBrush != null) {
                                drawRect(
                                    brush = fadeBrush,
                                    topLeft = Offset(size.width - fadeEdgePx, 0f),
                                    size = Size(fadeEdgePx, size.height),
                                    blendMode = BlendMode.DstIn,
                                )
                            }
                        }
                    }
            },
        )

    val activeCount = items.size
    Layout(
        modifier = contentModifier,
        content = {
            for (slot in displaySlots) {
                key(slot.item.id) {
                    val tierAlpha = when (slot.targetIndex) {
                        0 -> 0.72f
                        1 -> 0.50f
                        else -> 0.34f
                    }
                    val animatedTierAlphaState = animateFloatAsState(
                        targetValue = tierAlpha,
                        animationSpec = if (animationsOff) tween(0) else tween(200, easing = FastOutSlowInEasing),
                        label = "branchPreviewTierAlpha",
                    )
                    val showComma = !slot.exiting && slot.targetIndex < activeCount - 1
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = slot.item.label,
                            style = style,
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = chipMaxWidth)
                                .graphicsLayer { alpha = animatedTierAlphaState.value },
                        )
                        if (showComma) {
                            Text(
                                text = ",",
                                style = style,
                                color = c.muted,
                                maxLines = 1,
                                modifier = Modifier.graphicsLayer { alpha = animatedTierAlphaState.value * 0.75f },
                            )
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val availableWidth = constraints.maxWidth
        if (availableWidth < minVisibleWidthPx.roundToInt() || measurables.isEmpty()) {
            overflowRef[0] = false
            return@Layout layout(0, 0) {}
        }
        val childConstraints = Constraints(
            minWidth = 0,
            maxWidth = availableWidth,
            minHeight = 0,
            maxHeight = constraints.maxHeight,
        )
        val placeables = measurables.map { it.measure(childConstraints) }
        val maxH = placeables.maxOfOrNull { it.height } ?: 0
        val count = minOf(placeables.size, displaySlots.size)

        // Compute target X for active slots in newest-first order without mutating snapshot state.
        var cursorX = 0f
        var layoutChanged = false
        for (i in 0 until count) {
            val slot = displaySlots[i]
            val p = placeables[i]
            if (!slot.exiting) {
                val nextX = cursorX
                if (!slot.xInitialized || slot.targetX != nextX) {
                    slot.targetX = nextX
                    slot.xInitialized = true
                    layoutChanged = true
                }
                cursorX += p.width + gapPx
            }
        }
        if (layoutChanged) {
            layoutTargetSignals.trySend(Unit)
        }
        val activeContentWidth = if (cursorX > 0f) cursorX - gapPx else 0f
        overflowRef[0] = activeContentWidth > availableWidth.toFloat() + 1f

        layout(availableWidth, maxH) {
            for (i in 0 until count) {
                val slot = displaySlots[i]
                val p = placeables[i]
                val y = (maxH - p.height) / 2
                val x = when {
                    animationsOff -> slot.targetX
                    !slot.animateEnter && slot.xAnim.value == 0f && slot.targetX > 0f -> slot.targetX
                    else -> slot.xAnim.value
                }
                val a = if (animationsOff) 1f else slot.alphaAnim.value
                val s = if (animationsOff) 1f else slot.scaleAnim.value
                if (a <= 0.01f || x >= availableWidth.toFloat()) continue
                if (animationsOff || (a >= 0.999f && s >= 0.999f)) {
                    p.placeRelative(x.roundToInt(), y)
                } else {
                    p.placeWithLayer(x.roundToInt(), y) {
                        alpha = a
                        scaleX = s
                        scaleY = s
                    }
                }
            }
        }
    }
}

/** One entry row; expands to its flat detail when it has any. Failed entries tint their icon faintly red, `error` items are prominent. */
@Composable
private fun WorkEntry(activity: ToolActivity, single: Boolean, live: Boolean, canLoadActivity: Boolean, onLoadActivity: (String) -> Unit, initiallyExpanded: Boolean = false) {
    val c = Tf.colors
    val severe = activity.severeFailure
    // T3 `system_notice`: the row is the whole message, wrapped, so it never expands to repeat itself.
    val notice = activity.kind == "system_notice"
    val warning = activity.isWarningNotice
    val running = live && activity.isRunning
    val stale = !live && activity.isRunning
    val streams = activity.kind == "command_execution" && activity.isRunning && LocalCommandOutputConversation.current != null
    val activeThreadId = LocalActiveThreadId.current ?: activity.sourceThreadId
    val canStreamCommand = running && activity.kind == "command_execution" &&
        LocalConversationExtras.current.observeCommandOutput != null && activeThreadId != null
    val changes = if (activity.hasFileChange) LocalChangesEntry.current else null
    val changeTurn = activity.runId?.let { changes?.turnsByRun?.get(it) }
    val hasDetail = !notice && (changeTurn != null || streams || canStreamCommand || activity.hasExpandableDetail())
    var expanded by rememberSaveable(activity.id) { mutableStateOf(initiallyExpanded) }
    val presentation = remember(activity, running, single, isChineseLocale()) {
        resolveWorkEntryPresentation(activity, running, single)
    }
    val label = presentation.label
    val failed = presentation.failed
    val icon = presentation.icon
    val stats = remember(activity, failed, icon) {
        if (icon == WorkIcon.Edit || activity.hasFileChange) fileChangeStats(activity) else null
    }
    // T3 `mcpSignIn` notice: with `providers:manage`, the row opens the sign-in until it is signed in, then reads "Signed in".
    val mcp = LocalMcpSignIn.current
    val mcpConversation = mcp.conversationThreadId
    val mcpTarget = activity.mcpSignIn?.takeIf { notice && mcp.canSignIn && mcpConversation != null }
    val mcpSignedIn = mcpTarget != null && mcp.isSignedIn(mcpTarget, activity.updatedAt)
    val opensSignIn = mcpTarget != null && !mcpSignedIn
    val baseDescription = if (warning) tr("Warning: $label", "警告：$label") else entryDescription(label, failed, stale, stats)
    val proposedPlanUi = LocalProposedPlanUi.current
    if (activity.kind == "proposed_plan" && activity.reasoningText.isNotBlank()) {
        ProposedPlanActionCard(
            planMarkdown = activity.reasoningText,
            actionable = proposedPlanUi.actionable && !running,
            busy = proposedPlanUi.busy,
            onApproveAndImplement = { proposedPlanUi.onApprove(activity.id, activity.reasoningText) },
            onRevise = proposedPlanUi.onRevise,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        return
    }
    Column(Modifier.fillMaxWidth()) {
        WorkRow(if (severe || warning) TfIcons.Alert else if (notice) TfIcons.Bolt else icon.vector,
            if (severe) c.red else if (warning) c.amber else if (failed) c.red.copy(alpha = .4f) else c.muted.copy(alpha = if (stale) .45f else .7f),
            label, if (severe) c.red else if (warning) c.amber else c.muted, if (hasDetail) expanded else null,
            if (opensSignIn) ({ mcp.onSignIn(mcpTarget!!, mcpConversation!!) }) else if (hasDetail) ({ expanded = !expanded }) else null,
            if (opensSignIn) tr("Sign in to ${mcpTarget!!.server}", "登录 ${mcpTarget!!.server}") else if (expanded) tr("Collapse details", "折叠详情") else tr("Expand details", "展开详情"), spinner = running,
            description = if (mcpTarget != null) "${baseDescription ?: label}${tr(", ", "，")}${if (mcpSignedIn) tr("signed in", "已登录") else tr("sign-in needed", "需要登录")}" else baseDescription,
            wrapLabel = notice, labelWeight = if (warning) FontWeight.Medium else null) {
            if (mcpTarget != null && mcpSignedIn) {
                Icon(TfIcons.Check, null, Modifier.size(14.dp), tint = c.muted)
                Text(tr("Signed in", "已登录"), style = WorkRowText, color = c.muted, maxLines = 1)
            } else if (mcpTarget != null) Text(tr("Sign in", "登录"), style = WorkRowText.copy(fontWeight = FontWeight.SemiBold), color = c.accent, maxLines = 1)
            if (stale) Text("· ${tr("outcome unknown", "结果未知")}", style = WorkRowText, color = c.muted.copy(alpha = .7f), maxLines = 1)
            stats?.let { (added, removed) ->
                RollingNumberText(value = added, style = TrefoilType.mono, color = c.green, prefix = "+")
                RollingNumberText(value = removed, style = TrefoilType.mono, color = c.red, prefix = "−")
            }
        }
        DisclosureAnimatedContent(visible = expanded && hasDetail) {
            // With checkpoints the turn's diff has its own screen: the row keeps its +/- and opens Changes instead of dumping the raw diff.
            val watchMode = com.tajchert.trefoil.ui.watch.LocalWatchEnv.current.isWatchHardware
            if (watchMode) {
                if (changes != null && changeTurn != null) {
                    Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OpenInChangesButton({ changes.openTurn(changeTurn) })
                        activity.failure?.takeIf { it.isNotBlank() }?.let { err ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = c.red.copy(alpha = 0.10f),
                                border = BorderStroke(1.dp, c.red.copy(alpha = 0.30f)),
                                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                            ) {
                                LazySelectionContainer {
                                    Text(
                                        text = err,
                                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                                        color = c.red,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }
                } else WorkEntryDetail(activity, live = live, canLoadActivity = canLoadActivity, onLoadActivity = onLoadActivity)
            } else {
                NestedTreeBranch(
                    modifier = Modifier.testTag("work-entry-detail-branch"),
                    railX = 8.dp,
                    topPadding = 2.dp,
                    bottomPadding = 6.dp,
                    endOffsetFromBottom = 14.dp,
                ) {
                    if (changes != null && changeTurn != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OpenInChangesButton({ changes.openTurn(changeTurn) })
                            activity.failure?.takeIf { it.isNotBlank() }?.let { err ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = c.red.copy(alpha = 0.10f),
                                    border = BorderStroke(1.dp, c.red.copy(alpha = 0.30f)),
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                                ) {
                                    LazySelectionContainer {
                                        Text(
                                            text = err,
                                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                                            color = c.red,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        )
                                    }
                                }
                            }
                        }
                    } else WorkEntryDetail(activity, live = live, canLoadActivity = canLoadActivity, onLoadActivity = onLoadActivity)
                }
            }
        }
    }
}

/** Announced text for a row whose visual extras (failure tint, stale caption, diff counts) would otherwise be replaced by a bare label. */
internal fun entryDescription(label: String, failed: Boolean, stale: Boolean, stats: Pair<Int, Int>?): String? {
    val parts = listOfNotNull(
        if (failed) l10n("tool call failed", "工具调用失败") else null,
        if (stale) l10n("outcome unknown", "结果未知") else null,
        stats?.let { (added, removed) -> "+$added −$removed" },
    )
    return if (parts.isEmpty()) null else (listOf(label) + parts).joinToString(l10n(", ", "，"))
}

/** Some providers return a patch or a before/after pair on a generic tool call. */
internal val ToolActivity.hasFileChange: Boolean get() =
    kind == "file_change" || !diffStr.isNullOrBlank() || (oldStr != null && newStr != null && oldStr != newStr)

/** Detail worth expanding an entry for. Images are not part of it: they render once under the group. */
internal fun ToolActivity.hasExpandableDetail(): Boolean {
    if (isRedundantOrInlineInterruptDetail()) return false
    return !input.isNullOrBlank() ||
        !output.isNullOrBlank() ||
        !diffStr.isNullOrBlank() ||
        !oldStr.isNullOrBlank() ||
        !newStr.isNullOrBlank() ||
        !searchResults.isNullOrBlank() ||
        !failureText.isNullOrBlank() ||
        images.isNotEmpty() ||
        (detail.isNotBlank() && !((kind == "checkpoint" || title.equals("checkpoint", true)) && detail.trim().equals("completed", true))) ||
        outputOmitted || detailsOmitted || detailTruncated || outputExpired || outputTruncated || (exitCode != null && exitCode != 0)
}

@Composable
private fun WorkEntryDetail(activity: ToolActivity, live: Boolean = false, canLoadActivity: Boolean, onLoadActivity: (String) -> Unit) {
    val useLegacyCommandStream = activity.kind == "command_execution" &&
        live &&
        activity.isRunning &&
        LocalCommandOutputStream.current == null &&
        LocalCommandOutputConversation.current == null &&
        LocalConversationExtras.current.observeCommandOutput != null
    when {
        activity.kind == "command_execution" && !useLegacyCommandStream ->
            CommandWorkEntryDetail(activity, canLoadActivity = canLoadActivity, onLoadActivity = onLoadActivity)
        activity.providerRetry != null ->
            ProviderRetryDetail(activity)
        else ->
            ToolActivityDetailCard(
                activity = activity,
                live = live,
                canLoadActivity = canLoadActivity,
                onLoadActivity = onLoadActivity,
            )
    }
}

@Composable
private fun CommandWorkEntryDetail(
    activity: ToolActivity,
    canLoadActivity: Boolean,
    onLoadActivity: (String) -> Unit,
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val live = activity.shownLiveOutput(rememberLiveCommandOutput(activity).value)
    val output = if (live != null) live.text.takeIf { it.isNotBlank() } else activity.output
    val scroll = rememberScrollState()
    FollowScrollEnd(scroll, enabled = live != null)
    val structured = listOfNotNull(
        activity.input,
        output,
        activity.diffStr,
        activity.oldStr,
        activity.newStr,
        activity.searchResults,
        activity.failureText,
    ).filter { it.isNotBlank() }
    val fallback = activity.detail.takeIf { it.isNotBlank() && structured.isEmpty() }
    val copyText = (structured + listOfNotNull(fallback)).distinct().joinToString("\n\n")
    val code = TrefoilType.code.copy(fontSize = 12.sp, lineHeight = 17.sp)
    val inNestedBranch = LocalBranchDepth.current > 0
    Column(Modifier.fillMaxWidth().padding(start = if (inNestedBranch) 0.dp else 24.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(
                Modifier.weight(1f).heightIn(max = 240.dp).verticalScroll(scroll).padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                activity.fileName?.takeIf { it.isNotBlank() }?.let {
                    LazySelectionContainer { Text(it, style = TrefoilType.mono, color = c.muted) }
                }
                LazySelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        activity.input?.takeIf { it.isNotBlank() }?.let { Text("$ $it", style = code) }
                        if (live?.tailCut == true) {
                            Text(tr("Earlier output not shown", "更早输出未显示"), style = MaterialTheme.typography.bodySmall, color = c.muted)
                        }
                        val details = listOfNotNull(
                            output,
                            activity.diffStr,
                            activity.oldStr?.takeIf { activity.diffStr == null }?.let { "${tr("Before", "修改前")}\n$it" },
                            activity.newStr?.takeIf { activity.diffStr == null }?.let { "${tr("After", "修改后")}\n$it" },
                            activity.searchResults,
                            fallback,
                        ).distinct()
                        details.forEach { Text(it, style = code, color = c.muted) }
                        activity.failureText?.takeIf { it.isNotBlank() && it !in details }?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (activity.providerRetry != null && !activity.severeFailure) c.muted else c.red,
                            )
                        }
                        activity.exitCode?.takeIf { it != 0 }?.let { Text("exit $it", style = code, color = c.red) }
                    }
                }
            }
            if (copyText.isNotBlank()) {
                TfIconButton(
                    Icons.Default.ContentCopy,
                    tr("Copy activity", "复制活动"),
                    { clipboard.setText(AnnotatedString(copyText)) },
                    Modifier.size(32.dp),
                    iconSize = 14.dp,
                    tint = c.muted,
                )
            }
        }
        if (live?.outputTruncated ?: activity.outputTruncated) {
            CommandOutputNotice(if (live != null) live.savedOutputPath else activity.savedOutputPath)
        }
        // A shortened body can outlive the full one, so say which of the two is gone.
        val shortened = listOf(output, activity.diffStr, activity.newStr, activity.searchResults).any { !it.isNullOrBlank() }
        if (activity.outputExpired) {
            Text(
                if (shortened) tr("Full output is no longer available.", "完整输出已过期，无法再加载。")
                else tr("Output is no longer available.", "输出已过期，无法再加载。"),
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
        }
        // Live output stands in for the stored one, unless the command ended and only its tail (or no last frame) got here.
        else if (live != null && (activity.isRunning || !live.running && !live.tailCut)) Unit
        else if (activity.outputOmitted || activity.detailsOmitted || activity.detailTruncated) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        activity.detailsOmitted -> tr("File details are not included in this snapshot.", "此快照未包含完整文件详情。")
                        activity.detailTruncated -> tr("Full text is not included in this snapshot.", "此快照未包含完整内容。")
                        else -> tr("Output is not included in this snapshot.", "此快照未包含完整输出。")
                    },
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                )
                TextButton(onClick = { onLoadActivity(activity.id) }, enabled = canLoadActivity) {
                    Text(
                        when {
                            activity.detailsOmitted -> tr("Load details", "加载详情")
                            activity.detailTruncated -> tr("Load full text", "加载全文")
                            else -> tr("Load output", "加载输出")
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProviderRetryDetail(activity: ToolActivity) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val text = activity.failureText?.takeIf { it.isNotBlank() } ?: activity.detail.takeIf { it.isNotBlank() } ?: return
    val inNestedBranch = LocalBranchDepth.current > 0
    Row(
        Modifier.fillMaxWidth().padding(start = if (inNestedBranch) 0.dp else 24.dp, top = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        LazySelectionContainer(Modifier.weight(1f)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (!activity.severeFailure) c.muted else c.red,
            )
        }
        TfIconButton(
            Icons.Default.ContentCopy,
            tr("Copy activity", "复制活动"),
            { clipboard.setText(AnnotatedString(text)) },
            Modifier.size(32.dp),
            iconSize = 14.dp,
            tint = c.muted,
        )
    }
}

/** Added/removed line counts from a unified diff, or null when there is no valid diff to count. */
internal fun diffStats(diff: String?): Pair<Int, Int>? =
    com.tajchert.trefoil.core.model.parseUnifiedDiffLineCounts(diff)

internal fun activityHeadline(activity: ToolActivity): String {
    if (activity.kind == "dynamic_tool") when {
        activity.title.endsWith("html_render") -> return if (activity.isRunning) l10n("Rendering HTML", "正在渲染 HTML") else l10n("Rendered HTML", "已渲染 HTML")
        activity.title.endsWith("html_preview") -> return if (activity.isRunning) l10n("Previewing HTML", "正在预览 HTML") else l10n("Previewed HTML", "已预览 HTML")
    }
    if (activity.title.replace(' ', '_') != activity.kind) return activity.title
    return when (activity.kind) {
        "reasoning" -> if (activity.isRunning) l10n("Thinking", "思考中") else l10n("Thought", "已思考")
        "command_execution" -> l10n("Run command", "执行命令")
        "file_change" -> l10n("File changes", "文件更改")
        "file_search" -> l10n("Search files", "搜索文件")
        "web_search" -> l10n("Search the web", "搜索网页")
        else -> activity.title.replaceFirstChar { it.uppercase() }
    }
}
/* ---------- Pending requests ---------- */

/** A single-question, single-choice request maps onto quick-reply chips above the composer. */
internal fun RuntimeRequest.quickReplyQuestion(): Question? =
    questions.singleOrNull()?.takeIf { canApprove && it.options.isNotEmpty() && !it.multiple }

// Allow, Deny and Submit are a Material Surface with onClick: it already reaches a 48dp touch area around the 40dp pill (touchBoundsInRoot),
// and a disabled one does not respond, so a wide pane needs no wrapper here.
@Composable
internal fun TfButton(label: String, onClick: () -> Unit, enabled: Boolean, primary: Boolean, modifier: Modifier = Modifier) {
    val c = Tf.colors
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(20.dp), color = if (primary) c.accent else c.s2, contentColor = if (primary) c.onAccent else c.text,
        modifier = modifier.alpha(if (enabled) 1f else .4f).focusRing(RoundedCornerShape(20.dp)).handPointer(enabled).semantics { role = Role.Button }) {
        Box(Modifier.height(40.dp).padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/**
 * A pending request. Approvals use [EnhancedApprovalCard]. Questions show their options as chips; typed answers come from
 * the composer (see [AnswerComposerMode]), so the card shows them under their question. [draft] is hoisted to the
 * conversation, which shares it with the composer and the quick replies; [answering] marks the request the composer
 * answers, whose active question gets the amber dot and whose other questions become active when tapped.
 */
@Composable
internal fun RequestCard(
    request: RuntimeRequest,
    enabled: Boolean,
    draft: PendingAnswerDraft = PendingAnswerDraft(),
    onDraft: ((PendingAnswerDraft) -> PendingAnswerDraft) -> Unit = {},
    onSubmit: () -> Unit = {},
    answering: Boolean = false,
    respond: (String, String, Map<String, List<String>>) -> Unit,
    onAnswer: ((String, Map<String, List<String>>, Map<String, String>) -> Unit)? = null,
) {
    if (request.questions.isNotEmpty() && request.canApprove) {
        val pendingAnswerUi = LocalPendingAnswerUi.current
        AskQuestionCard(
            request = request,
            enabled = enabled && request.id !in pendingAnswerUi.pendingIds,
            respond = respond,
            onAnswer = onAnswer ?: pendingAnswerUi.onAnswer,
            draft = draft,
            onDraft = onDraft,
        )
        return
    }
    val extras = LocalConversationExtras.current
    EnhancedApprovalCard(
        request = request,
        enabled = enabled,
        onRespond = { decision, feedback ->
            val withFeedback = extras.onRespondWithFeedback
            if (feedback != null && withFeedback != null) {
                withFeedback(request.id, decision, emptyMap(), feedback)
            } else {
                respond(request.id, decision, emptyMap())
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PendingAnswerRequestCard(
    request: RuntimeRequest,
    enabled: Boolean,
    draft: PendingAnswerDraft,
    onDraft: ((PendingAnswerDraft) -> PendingAnswerDraft) -> Unit,
    onSubmit: () -> Unit,
    answering: Boolean,
) {
    val c = Tf.colors
    val extras = LocalConversationExtras.current
    val quickReply = request.quickReplyQuestion()
    val activeIndex = draft.activeIndex(request)
    val border = if (LocalConversationLayout.current.wide && request.canApprove) {
        BorderStroke(1.5.dp, c.amber.copy(alpha = .45f))
    } else {
        BorderStroke(1.dp, c.line)
    }
    val answerQuestionLabel = tr("Answer this question", "回答此问题")
    val answeringDesc = tr("Answering", "正在回答")
    val answeredDesc = tr("Answered", "已回答")
    val notAnsweredDesc = tr("Not answered", "未回答")
    Surface(
        Modifier.fillMaxWidth().testTag("ask-question-card"),
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        contentColor = c.text,
        border = border,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("NEEDS YOU", "需要处理"), style = TrefoilType.section, color = c.amber)
                    if (request.title.isNotBlank()) {
                        Text(request.title, style = MaterialTheme.typography.titleMedium, color = c.text)
                    }
                    if (request.detail.isNotBlank()) {
                        Text(request.detail, style = MaterialTheme.typography.bodySmall, color = c.muted)
                    }
                }
                if (request.dismissible && extras.onDismissUserInput != null) {
                    TextButton(
                        onClick = { extras.onDismissUserInput.invoke(request.id) },
                        enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(tr("Dismiss", "忽略"), style = TrefoilType.meta, color = c.muted)
                    }
                }
            }
            request.questions.forEachIndexed { index, question ->
                val active = answering && index == activeIndex
                val selectable = answering && request.questions.size > 1 && !active
                Row(
                    Modifier.fillMaxWidth()
                        .then(
                            if (selectable) Modifier.focusRing().handPointer().clickable(
                                enabled = enabled,
                                role = Role.Button,
                                onClickLabel = answerQuestionLabel,
                            ) { onDraft { it.withActive(request, index) } }
                            else Modifier
                        )
                        .semantics(mergeDescendants = true) {
                            if (answering && request.questions.size > 1) {
                                stateDescription = if (active) answeringDesc else if (draft.isAnswered(question)) answeredDesc else notAnsweredDesc
                            }
                        },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    StatusDot(if (!answering || active) c.amber else c.muted.copy(alpha = .5f), Modifier.padding(top = 8.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        question.header?.takeIf { it.isNotBlank() && it != question.title }?.let { header ->
                            Text(header, style = TrefoilType.meta, color = c.muted)
                        }
                        Text(question.title, style = TrefoilType.message, color = if (!answering || active) c.text else c.muted)
                        draft.usableCustom(question)?.let { typed ->
                            Text(
                                tr("Your answer: $typed", "你的回答：$typed"),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.muted,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (question.id != quickReply?.id && question.options.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        question.options.forEach { option ->
                            // Choosing an option makes its question the active one, so the composer's Next/Answer follows the tap.
                            TfChip(
                                label = option,
                                onClick = {
                                    onDraft {
                                        it.toggled(question, option).let { next ->
                                            if (answering) next.withActive(request, index) else next
                                        }
                                    }
                                },
                                selected = draft.isChosen(question, option),
                                enabled = enabled,
                            )
                        }
                    }
                    val chosenDetails = question.optionDetails.filter { opt ->
                        opt.description != null && draft.isChosen(question, opt.label)
                    }
                    if (chosenDetails.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            chosenDetails.forEach { opt ->
                                Text(
                                    "${opt.label}: ${opt.description}",
                                    style = TrefoilType.meta,
                                    color = c.muted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            // The request the composer answers sends from the composer's Next/Answer; the card keeps Submit only for the others.
            if (quickReply == null && !answering) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TfButton(
                        if (request.questions.size == 1) tr("Submit answer", "提交回答") else tr("Submit answers", "提交回答"),
                        onSubmit,
                        enabled && draft.canSubmit(request),
                        primary = true,
                    )
                }
            }
        }
    }
}

/** Quick replies strip disabled in Temu3Code because AskQuestionCard already shows full vertical option cards. */
@Composable
internal fun QuickReplies(
    requests: List<RuntimeRequest>,
    enabled: (RuntimeRequest) -> Boolean,
    onChoose: (RuntimeRequest, Question, String) -> Unit,
) {
    return
}

/** Legacy overload kept for screenshot fixtures and standalone callers. */
@Composable
internal fun QuickReplies(requests: List<RuntimeRequest>, enabled: Boolean, respond: (String, String, Map<String, List<String>>) -> Unit) =
    QuickReplies(requests, enabled = { enabled }) { request, question, option ->
        respond(request.id, "accept", mapOf(question.id to listOf(option)))
    }

internal data class DisplayUserMessage(
    val text: String,
    val isSystemEnvelope: Boolean = false,
    val isWorkflowScript: Boolean = false,
)

private val SYSTEM_MESSAGE_ENVELOPE = Regex(
    "^(?:The following is a <SYSTEM_MESSAGE>[^\\n]*(?:\\n+It is provided by the system[^\\n]*)?\\s*)?<SYSTEM_MESSAGE>\\s*([\\s\\S]*?)\\s*</SYSTEM_MESSAGE>\\s*$",
    RegexOption.IGNORE_CASE,
)
private val TASK_NOTIFICATION_ENVELOPE = Regex(
    "^<task-notification>\\s*([\\s\\S]*?)\\s*</task-notification>\\s*$",
    RegexOption.IGNORE_CASE,
)
private val USER_REQUEST_ENVELOPE = Regex(
    "^<USER_REQUEST>\\s*([\\s\\S]*?)\\s*</USER_REQUEST>\\s*$",
    RegexOption.IGNORE_CASE,
)
private val SYSTEM_MESSAGE_HEADER = Regex(
    "^\\[Message\\]\\s+(?:(?:timestamp|sender|priority|from|to|id)=\\S+\\s+)*content=",
    RegexOption.IGNORE_CASE,
)
private val TASK_SUMMARY_TAG = Regex("<summary>\\s*([\\s\\S]*?)\\s*</summary>", RegexOption.IGNORE_CASE)
private val TASK_RESULT_TAG = Regex("<result>\\s*([\\s\\S]*?)\\s*</result>", RegexOption.IGNORE_CASE)
private val TASK_INNER_TAG = Regex("</?(?:task-id|status|summary|result|output-file|subagent|message)(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE)

/**
 * Formats user-role messages that carry explicit system/subagent wrappers (`<SYSTEM_MESSAGE>`, `<task-notification>`,
 * `<USER_REQUEST>`, `[Message] timestamp=... content=`) or `workflowScript` metadata into clean display text without
 * disturbing normal user prompts or fenced code blocks.
 */
internal fun formatUserMessageForDisplay(message: ConversationMessage): DisplayUserMessage {
    if (message.workflowScript == true) {
        return DisplayUserMessage(text = message.text, isSystemEnvelope = false, isWorkflowScript = true)
    }
    val trimmed = message.text.trim()
    if (trimmed.isEmpty() || trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
        return DisplayUserMessage(text = message.text)
    }
    val first = trimmed[0]
    if (first != '<' && first != '[' &&
        !((first == 'T' || first == 't') && trimmed.startsWith("The following is a <SYSTEM_MESSAGE>", ignoreCase = true))
    ) {
        return DisplayUserMessage(text = message.text)
    }
    SYSTEM_MESSAGE_ENVELOPE.matchEntire(trimmed)?.let { match ->
        val body = match.groupValues[1].trim().replace(SYSTEM_MESSAGE_HEADER, "").trim()
        if (body.isNotEmpty()) return DisplayUserMessage(text = body, isSystemEnvelope = true)
    }
    TASK_NOTIFICATION_ENVELOPE.matchEntire(trimmed)?.let { match ->
        val inner = match.groupValues[1]
        val summary = TASK_SUMMARY_TAG.find(inner)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        val result = TASK_RESULT_TAG.find(inner)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        val formatted = listOfNotNull(summary, result).distinct().joinToString("\n\n")
            .ifBlank { inner.replace(TASK_INNER_TAG, " ").trim() }
        if (formatted.isNotEmpty()) return DisplayUserMessage(text = formatted, isSystemEnvelope = true)
    }
    USER_REQUEST_ENVELOPE.matchEntire(trimmed)?.let { match ->
        val body = match.groupValues[1].trim()
        if (body.isNotEmpty()) return DisplayUserMessage(text = body, isSystemEnvelope = false)
    }
    if (SYSTEM_MESSAGE_HEADER.containsMatchIn(trimmed)) {
        val body = trimmed.replace(SYSTEM_MESSAGE_HEADER, "").trim()
        if (body.isNotEmpty()) return DisplayUserMessage(text = body, isSystemEnvelope = true)
    }
    return DisplayUserMessage(text = message.text)
}

@Composable
private fun WorkflowScriptMessageBubble(
    messageId: String,
    script: String,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    var expanded by rememberSaveable("workflow-script:$messageId") { mutableStateOf(false) }
    val toggleLabel = if (expanded) tr("Hide workflow script", "收起工作流脚本") else tr("Show workflow script", "展开工作流脚本")
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.s2,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
        modifier = modifier.testTag("workflow-script-bubble"),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .focusRing(RoundedCornerShape(16.dp))
                    .handPointer()
                    .clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(TfIcons.Terminal, contentDescription = null, modifier = Modifier.size(15.dp), tint = c.muted)
                Text(
                    text = tr("Workflow script", "工作流脚本"),
                    modifier = Modifier.weight(1f),
                    style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                RotatingChevron(expanded = expanded, contentDescription = null, size = 15.dp, tint = c.muted)
            }
            DisclosureAnimatedContent(visible = expanded && script.isNotBlank()) {
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = c.line)
                    LazySelectionContainer {
                        Text(
                            text = script,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            style = TrefoilType.mono,
                            color = c.text,
                        )
                    }
                }
            }
        }
    }
}

private data class CollapsedUserMessageSummary(
    val collapsible: Boolean,
    val referenceLabel: String?,
    val preview: String,
    val lineCount: Int,
    val previewFromCitation: Boolean = false,
)

private const val LONG_USER_MESSAGE_CHARS = 220
private const val LONG_USER_MESSAGE_LINES = 5
private const val SYSTEM_USER_MESSAGE_CHARS = 100
private const val SYSTEM_USER_MESSAGE_LINES = 3
private const val REFERENCED_USER_MESSAGE_CHARS = 120
private val WHITESPACE_COLLAPSE_REGEX = Regex("\\s+")

private fun summarizeCollapsibleUserMessage(
    displayUser: DisplayUserMessage,
    citations: List<AssistantCitationMatch>,
): CollapsedUserMessageSummary {
    val contextMatches = collectContextLinkMatches(displayUser.text)
    val referenceLabel = contextMatches.firstOrNull()?.label?.trim()?.takeIf { it.isNotEmpty() }
    val stripped = buildString(displayUser.text.length) {
        val excluded = buildList {
            contextMatches.forEach { add(it.start until it.end) }
            citations.forEach { add(it.start until it.end) }
        }.sortedBy { it.first }
        var cursor = 0
        for (range in excluded) {
            if (range.first > cursor) append(displayUser.text, cursor, range.first)
            if (range.last + 1 > cursor) cursor = range.last + 1
        }
        if (cursor < displayUser.text.length) append(displayUser.text, cursor, displayUser.text.length)
    }.trim()
    val citationComment = citations.firstOrNull()?.citation?.comment?.trim().orEmpty()
    val citationQuote = citations.firstOrNull()?.citation?.text?.trim().orEmpty()
    val previewFromCitation = stripped.isBlank() && citationComment.isBlank() && citationQuote.isNotBlank()
    val effectiveText = stripped
        .ifBlank { citationComment }
        .ifBlank { citationQuote }
        .ifBlank { referenceLabel.orEmpty() }
    val lines = effectiveText.lines()
    val lineCount = lines.size
    val charCount = effectiveText.length
    val collapsible = charCount >= LONG_USER_MESSAGE_CHARS ||
        lineCount >= LONG_USER_MESSAGE_LINES ||
        (displayUser.isSystemEnvelope && (charCount >= SYSTEM_USER_MESSAGE_CHARS || lineCount >= SYSTEM_USER_MESSAGE_LINES)) ||
        (referenceLabel != null && charCount >= REFERENCED_USER_MESSAGE_CHARS)
    val preview = lines
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(3)
        .joinToString(" ")
        .replace(WHITESPACE_COLLAPSE_REGEX, " ")
        .take(180)
    return CollapsedUserMessageSummary(
        collapsible = collapsible,
        referenceLabel = referenceLabel,
        preview = preview,
        lineCount = lineCount,
        previewFromCitation = previewFromCitation,
    )
}

@Composable
private fun UserMessageBubble(
    messageId: String,
    displayUser: DisplayUserMessage,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    // A message that quotes an assistant response shows the quote as a block, never the raw `t3-citation://` link.
    val citations = remember(displayUser.text) { collectAssistantCitations(displayUser.text) }
    val summary = remember(displayUser, citations) { summarizeCollapsibleUserMessage(displayUser, citations) }

    if (!summary.collapsible) {
        Surface(
            shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
            color = c.s2,
            contentColor = c.text,
            modifier = modifier.testTag("user-message-bubble"),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (displayUser.isSystemEnvelope) {
                    SystemEnvelopeTag()
                }
                LazySelectionContainer {
                    // A thread reference shows as a chip with its label, never the `t3-context:` link (see UserWords).
                    if (citations.isEmpty()) UserWords(displayUser.text, Modifier)
                    else CitedUserText(displayUser.text, citations, Modifier)
                }
            }
        }
        return
    }

    var expanded by rememberSaveable("user-message-expanded:$messageId") { mutableStateOf(false) }
    var expandToggled by remember(messageId) { mutableStateOf(false) }
    val bubbleShape = if (expanded) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp) else RoundedCornerShape(20.dp)
    val toggleLabel = if (expanded) tr("Collapse message", "收起长消息") else tr("Expand message", "展开长消息")

    val animationsOff = rememberAnimationsOff()
    Surface(
        shape = bubbleShape,
        color = c.s2,
        contentColor = c.text,
        modifier = modifier
            .then(
                if (animationsOff || !expandToggled) Modifier
                else Modifier.animateContentSize(animationSpec = TfMotion.ComposerStageSizeSpring),
            )
            .testTag("user-message-bubble"),
    ) {
        if (!expanded) {
            val hasReference = !summary.referenceLabel.isNullOrBlank()
            Row(
                modifier = Modifier
                    .clip(bubbleShape)
                    .focusRing(bubbleShape)
                    .handPointer()
                    .clickable(role = Role.Button, onClickLabel = toggleLabel) {
                        expandToggled = true
                        expanded = true
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (displayUser.isSystemEnvelope || hasReference) {
                    Icon(
                        imageVector = if (displayUser.isSystemEnvelope) TfIcons.Agents else TfIcons.Link,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = c.muted,
                    )
                }
                if (hasReference) {
                    Text(
                        text = summary.referenceLabel.orEmpty(),
                        modifier = Modifier.weight(0.45f, fill = false),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (summary.preview.isNotBlank()) {
                    if (summary.previewFromCitation) {
                        Row(
                            modifier = Modifier.weight(1f, fill = false).height(IntrinsicSize.Min),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .background(c.accent, RoundedCornerShape(2.dp)),
                            )
                            Text(
                                text = summary.preview,
                                style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                                color = c.muted,
                                maxLines = if (hasReference) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Text(
                            text = summary.preview,
                            modifier = Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.text,
                            maxLines = if (hasReference) 1 else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    imageVector = TfIcons.ChevronDown,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = c.muted,
                )
            }
        } else {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val headerShape = RoundedCornerShape(10.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(headerShape)
                        .focusRing(headerShape)
                        .handPointer()
                        .clickable(role = Role.Button, onClickLabel = toggleLabel) {
                        expandToggled = true
                        expanded = false
                    }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (displayUser.isSystemEnvelope) {
                        SystemEnvelopeTag(Modifier.weight(1f))
                    } else {
                        Text(
                            text = if (summary.lineCount > 1) {
                                tr("${summary.lineCount} lines", "${summary.lineCount} 行")
                            } else {
                                tr("Long message", "长消息")
                            },
                            modifier = Modifier.weight(1f),
                            style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            color = c.muted,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = tr("Collapse", "收起"),
                        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        color = c.muted,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = TfIcons.ChevronDown,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp).rotate(180f),
                        tint = c.muted,
                    )
                }
                LazySelectionContainer {
                    if (citations.isEmpty()) UserWords(displayUser.text, Modifier)
                    else CitedUserText(displayUser.text, citations, Modifier)
                }
            }
        }
    }
}

@Composable
private fun SystemEnvelopeTag(modifier: Modifier = Modifier) {
    val c = Tf.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(TfIcons.Agents, contentDescription = null, modifier = Modifier.size(13.dp), tint = c.muted)
        Text(
            text = tr("System message", "系统消息"),
            style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
            color = c.muted,
            maxLines = 1,
        )
    }
}
