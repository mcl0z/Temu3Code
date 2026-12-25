package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.FollowUpMode
import com.tajchert.trefoil.core.model.canResumeThread
import com.tajchert.trefoil.core.model.threadBusy

/** What the composer's primary (trailing) button does for the current text and thread state. */
internal enum class ComposerPrimary {
    Send, Steer, Queue, Stop, Resume;

    val description: String
        get() = when (this) {
            Send -> l10n("Send message", "发送消息")
            Steer -> l10n("Steer message", "转向引导消息")
            Queue -> l10n("Queue message", "排队发送消息")
            Stop -> l10n("Stop", "停止")
            Resume -> l10n("Resume thread", "恢复对话")
        }

    /** The follow-up delivery this action sends with, or null for a plain send / stop / resume. */
    val followUp: FollowUpMode? get() = when (this) { Steer -> FollowUpMode.Steer; Queue -> FollowUpMode.Queue; else -> null }
}

internal data class ComposerButton(val action: ComposerPrimary, val enabled: Boolean) {
    /** Long-press offers both delivery modes, only while a message waiting in the composer can be sent as a follow-up. */
    val offersAlternate: Boolean get() = action == ComposerPrimary.Steer || action == ComposerPrimary.Queue
}

/** The thread is busy, so a message is a follow-up. A new-thread draft never is. */
internal fun ClientState.runningFollowUp(isDraft: Boolean): Boolean = !isDraft && threadBusy

/** How an existing-thread send goes out, checked against the live state at the moment of the tap. */
internal sealed interface SendRoute {
    /** Idle thread: the session starts the run immediately. */
    data object Plain : SendRoute
    data class FollowUp(val mode: FollowUpMode) : SendRoute
    /** The chosen delivery is no longer possible (the run ended, steering is unsupported): nothing is sent. */
    data object Refused : SendRoute
}

/**
 * [requested] is the delivery the user chose, or null for the Send label. A chosen Steer or Queue is never downgraded to
 * an immediate send, and a Steer is refused when the turn no longer accepts it; a plain Send into a busy thread queues.
 */
internal fun routeSend(
    state: ClientState,
    isDraft: Boolean,
    requested: FollowUpMode?,
    compacting: Boolean = false,
): SendRoute {
    val running = state.runningFollowUp(isDraft)
    val canSteerNow = state.canSteer && !compacting
    return when {
        requested == null -> if (running) SendRoute.FollowUp(FollowUpMode.Queue) else SendRoute.Plain
        !running -> SendRoute.Refused
        requested == FollowUpMode.Steer && !canSteerNow -> SendRoute.Refused
        else -> SendRoute.FollowUp(requested)
    }
}

/** The view model's answer for one composer submission. */
enum class SendOutcome { Accepted, Failed }

/** One send from a composer: [id] carries the environment and thread it was made for, so outcomes never settle another send. */
data class ComposerSubmission(
    val id: String,
    val environmentId: String?,
    val threadId: String?,
    val text: String,
    val attachments: List<PendingComposerAttachment> = emptyList(),
    val attachmentKey: String? = null,
    val freshContext: Boolean = false,
)

internal fun newSubmission(
    state: ClientState,
    text: String,
    nonce: String = java.util.UUID.randomUUID().toString(),
    attachments: List<PendingComposerAttachment> = emptyList(),
    attachmentKey: String? = null,
    freshContext: Boolean = false,
): ComposerSubmission =
    ComposerSubmission(
        id = "${state.environment?.id}:${state.selectedThreadId}:$nonce",
        environmentId = state.environment?.id,
        threadId = state.selectedThreadId,
        text = text,
        attachments = attachments,
        attachmentKey = attachmentKey,
        freshContext = freshContext,
    )

/** Key of a thread's per-environment state, such as its Stop in flight. */
internal fun stopKey(environmentId: String?, threadId: String?): String = "$environmentId:$threadId"

/**
 * T3's composer send presentation. Blank text (with no attachments) and something to stop shows Stop (disabled while a stop is
 * [stopPending], like desktop `useStopPhase`); text or attachments while the agent runs steers when the turn accepts it, otherwise queues.
 */
internal fun resolveComposerButton(
    state: ClientState,
    isDraft: Boolean,
    text: String,
    waiting: Boolean,
    stopPending: Boolean,
    hasAttachments: Boolean = false,
    compacting: Boolean = false,
): ComposerButton {
    val canSend = state.canWrite && !state.busy
    val hasContent = text.isNotBlank() || hasAttachments
    val running = state.runningFollowUp(isDraft)
    val canSteerNow = state.canSteer && !compacting
    if (!hasContent && !isDraft && state.canStop) return ComposerButton(ComposerPrimary.Stop, state.canWrite && !stopPending)
    val action = when {
        !running -> ComposerPrimary.Send
        canSteerNow -> ComposerPrimary.Steer
        else -> ComposerPrimary.Queue
    }
    return ComposerButton(action, canSend && hasContent && !waiting)
}

/** What an empty composer's button becomes when T3 can continue the thread's last run, or its queue is paused ([canResumeThread]); null keeps [resolved]. */
internal fun resumeComposerButton(
    resolved: ComposerButton,
    state: ClientState,
    isDraft: Boolean,
    blank: Boolean,
    waiting: Boolean,
    resumeBusy: Boolean,
): ComposerButton? {
    if (isDraft || !blank || waiting || !state.canResumeThread || resolved.action == ComposerPrimary.Stop) return null
    return ComposerButton(ComposerPrimary.Resume, state.canWrite && !resumeBusy)
}

/**
 * Whether an independent Stop button should sit beside Send/Steer/Queue: true whenever the thread has
 * active work that can be stopped while the primary button is occupied by typed text or attachments.
 */
internal fun showsAuxiliaryStopButton(
    state: ClientState,
    isDraft: Boolean,
    primaryAction: ComposerPrimary,
): Boolean = !isDraft && state.canStop && primaryAction != ComposerPrimary.Stop

internal fun composerPlaceholder(
    state: ClientState,
    isDraft: Boolean,
    compacting: Boolean = false,
    uploadingAttachments: Boolean = false,
    awaitingTurnStart: Boolean = false,
    providerStarting: Boolean = false,
): String = when {
    uploadingAttachments -> l10n("Uploading attachments…", "正在处理并上传附件…")
    isDraft -> l10n("What should the agent do?", "需要代理做什么？")
    awaitingTurnStart || providerStarting -> l10n("Queue a message…", "排队发送消息…")
    state.runningFollowUp(isDraft) -> if (state.canSteer && !compacting) {
        l10n("Steer or queue a message…", "转向引导或排队发送消息…")
    } else {
        l10n("Queue a message…", "排队发送消息…")
    }
    else -> l10n("Reply…", "回复…")
}

/**
 * Whether [pending] shows up as a new message or queued message. [idsAtSend] holds every message id and queued message id
 * present at submission, so an older identical message (a queued one moving into the timeline included) never confirms it.
 */
internal fun sendAccepted(pending: String, state: ClientState, idsAtSend: Collection<String>): Boolean {
    val text = pending.trim()
    return state.messages.any { it.role == "user" && it.text.trim() == text && it.id !in idsAtSend } ||
        state.queuedMessages.any { it.text.trim() == text && it.messageId !in idsAtSend }
}
