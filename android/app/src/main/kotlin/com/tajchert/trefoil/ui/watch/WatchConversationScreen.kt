package com.tajchert.trefoil.ui.watch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Watch conversation screen: directly reuses the full-featured [Conversation] (streaming output,
 * live work status, collapsible tool groups, AskQuestionCard, approvals, Markdown, composer &
 * prompt chips) in compact mode with round-screen safe insets, while offloading thread details,
 * model switching, and runtime mode selection into dedicated watch pages.
 */
@Composable
internal fun WatchConversationScreen(
    state: ClientState,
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
    otherNeedsYou: Int = 0,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenThreadInfo: () -> Unit,
    onOpenModelPicker: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current

    CompositionLocalProvider(LocalCompactHeight provides true) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(c.bg)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)),
        ) {
            // Round watch bezel protection: keep top header buttons and bottom composer inside the visible inscribed chord.
            val hPad = if (env.isRound) maxOf(18.dp, maxWidth * 0.09f) else 0.dp
            val topPad = if (env.isRound) maxOf(20.dp, maxHeight * 0.09f) else 0.dp
            val bottomPad = if (env.isRound) maxOf(22.dp, maxHeight * 0.10f) else 0.dp
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = hPad, end = hPad, top = topPad, bottom = bottomPad),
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
                    onOpenThread = onOpenThread,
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
                    actions = {
                        Surface(
                            onClick = onOpenModelPicker,
                            shape = CircleShape,
                            color = c.s2,
                            modifier = Modifier.padding(end = 3.dp).size(30.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(TfIcons.Sparkle, tr("Switch model", "切换模型"), Modifier.size(15.dp), tint = c.accent)
                            }
                        }
                        Surface(
                            onClick = onOpenThreadInfo,
                            shape = CircleShape,
                            color = c.s2,
                            modifier = Modifier.padding(end = 2.dp).size(30.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(TfIcons.More, tr("Thread details", "对话详情"), Modifier.size(15.dp), tint = c.text)
                            }
                        }
                    },
                )
            }
        }
    }
}
