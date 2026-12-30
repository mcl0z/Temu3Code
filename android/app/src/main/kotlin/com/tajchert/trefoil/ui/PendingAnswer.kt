/* Answer rules adapted from T3 Code's pendingUserInput (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.tajchert.trefoil.core.model.Question
import com.tajchert.trefoil.core.model.RuntimeRequest
import kotlinx.coroutines.delay

/** Fallback timeout before an unconfirmed local submit claim releases so failed/ignored submits never lock AskQuestionCard. */
internal const val PENDING_ANSWER_CLAIM_TIMEOUT_MS = 3_000L

/**
 * The user's unsent answer to one `user_input` request: chosen option labels and typed (custom) answers per question id,
 * and the id of the question the composer is answering ([activeId]; an id, so a refresh that reorders the questions keeps
 * keystrokes on the same question). Shared by the request card, the quick replies and the composer.
 */
internal data class PendingAnswerDraft(
    val selections: Map<String, List<String>> = emptyMap(),
    val custom: Map<String, String> = emptyMap(),
    val activeId: String? = null,
)

/** Saves every request's draft of a conversation as plain lists, so a rotation or process restore keeps typed answers. */
internal val PendingAnswerDraftsSaver: Saver<Map<String, PendingAnswerDraft>, Any> = Saver(
    save = { drafts ->
        ArrayList(drafts.map { (requestId, draft) ->
            arrayListOf<Any>(requestId, draft.activeId.orEmpty(),
                ArrayList(draft.selections.map { (question, labels) -> arrayListOf(question, ArrayList(labels)) }),
                ArrayList(draft.custom.map { (question, text) -> arrayListOf(question, text) }))
        })
    },
    restore = { saved ->
        @Suppress("UNCHECKED_CAST")
        (saved as List<List<Any>>).associate { entry ->
            val selections = (entry[2] as List<List<Any>>).associate { it[0] as String to (it[1] as List<String>).toList() }
            val custom = (entry[3] as List<List<Any>>).associate { it[0] as String to it[1] as String }
            entry[0] as String to PendingAnswerDraft(selections, custom, (entry[1] as String).ifEmpty { null })
        }
    },
)

/** A request the composer can answer: it asks questions and this client can respond to it. */
internal fun RuntimeRequest.isAnswerable(): Boolean = questions.isNotEmpty() && canApprove

/** Temu3Code answers questions inside AskQuestionCard rather than hijacking the bottom composer. */
internal fun answerModeRequest(requests: List<RuntimeRequest>): RuntimeRequest? = null

/**
 * T3: a required multi-select with a minimum needs checked options; typed text cannot stand in for them. The UI's `required`
 * is true for a missing wire `required` too, so it is stricter than the session here, never looser.
 */
internal val Question.selectionsRequired: Boolean get() = multiple && required && minSelections != null

/** Whether typed text can answer this question at all. */
internal val Question.acceptsCustom: Boolean get() = allowCustomAnswer && !selectionsRequired

/** The typed answer that would be sent for this question (trimmed), or null when there is none or it is not allowed. */
internal fun PendingAnswerDraft.usableCustom(question: Question): String? =
    custom[question.id]?.trim()?.takeIf { it.isNotEmpty() && question.acceptsCustom }

/** The chosen labels that name an offered option, deduplicated, in selection order. */
internal fun PendingAnswerDraft.validSelections(question: Question): List<String> =
    selections[question.id].orEmpty().filter { it in question.options }.distinct()

/**
 * Whether the question has an answer to send (T3 `resolvePendingUserInputAnswer`, as the session's `userInputAnswers`): a usable
 * typed answer; an optional free-text question (sends ""); an optional multi-select with nothing checked (sends []); or enough
 * chosen options (`minSelections ?: 1` for a multi-select).
 */
internal fun PendingAnswerDraft.isAnswered(question: Question): Boolean {
    if (usableCustom(question) != null) return true
    if (!question.required && question.options.isEmpty()) return true
    val chosen = validSelections(question)
    return if (question.multiple) (chosen.isEmpty() && !question.required) || (chosen.isNotEmpty() && chosen.size >= (question.minSelections ?: 1))
        else chosen.isNotEmpty()
}

/** Whether the question lets the user move on: answered, or optional (an unanswered optional question is left out of the answer). */
internal fun PendingAnswerDraft.resolves(question: Question): Boolean = isAnswered(question) || !question.required

/** The index of the question the composer is answering: [PendingAnswerDraft.activeId], or the first unanswered question when it is gone. */
internal fun PendingAnswerDraft.activeIndex(request: RuntimeRequest): Int {
    val byId = request.questions.indexOfFirst { it.id == activeId }
    if (byId >= 0) return byId
    return request.questions.indexOfFirst { !isAnswered(it) }.coerceAtLeast(0)
}

internal fun PendingAnswerDraft.activeQuestion(request: RuntimeRequest): Question? = request.questions.getOrNull(activeIndex(request))

/** Whether every question of the request resolves, so the whole answer can be sent. */
internal fun PendingAnswerDraft.canSubmit(request: RuntimeRequest): Boolean = request.questions.isNotEmpty() && request.questions.all { resolves(it) }

/** The composer text of the active question; it is that question's typed answer. */
internal fun PendingAnswerDraft.composerText(request: RuntimeRequest): String = activeQuestion(request)?.let { custom[it.id] }.orEmpty()

/** Typing a custom answer: a non-blank one clears the question's chosen options (T3 `setPendingUserInputCustomAnswer`). */
internal fun PendingAnswerDraft.withCustom(question: Question, text: String): PendingAnswerDraft {
    if (!question.allowCustomAnswer) return this
    val nextSelections = if (text.isBlank()) selections else selections - question.id
    // Typing pins the question, so answering it never moves the composer to the next unanswered one mid-word.
    return copy(custom = custom + (question.id to text), selections = nextSelections, activeId = question.id)
}

/** Toggling an option clears the question's typed answer (T3 `togglePendingUserInputOptionSelection`). Single choice replaces. */
internal fun PendingAnswerDraft.toggled(question: Question, option: String): PendingAnswerDraft {
    if (option !in question.options) return this
    val current = validSelections(question)
    val next = if (question.multiple) { if (option in current) current - option else current + option }
        else if (option in current) emptyList() else listOf(option)
    return copy(selections = selections + (question.id to next), custom = custom - question.id)
}

/** A quick reply: the single choice [option], replacing any typed answer, ready to send. */
internal fun PendingAnswerDraft.chosen(question: Question, option: String): PendingAnswerDraft =
    if (option !in question.options) this else copy(selections = selections + (question.id to listOf(option)), custom = custom - question.id, activeId = question.id)

/** T3 `displacedCustomAnswer`: the typed answers a change from [before] to [after] dropped (an option was chosen over them), trimmed. */
internal fun displacedCustomAnswers(before: PendingAnswerDraft, after: PendingAnswerDraft): List<String> =
    before.custom.filterKeys { it !in after.custom }.values.map { it.trim() }.filter { it.isNotEmpty() }

/** Shown while a displaced answer waits for room in a full message draft. */
internal fun answerDraftFullNotice(): String =
    l10n("Your typed answer does not fit in this draft. Shorten the draft to add it.", "你输入的回答超出当前草稿长度上限，请缩短草稿后再添加。")

/** T3 `appendUnsentAnswers`: [answers] after the message draft, a blank line apart. */
internal fun appendUnsentAnswers(draftText: String, answers: List<String>): String =
    (listOf(draftText.trimEnd()).filter { it.isNotEmpty() } + answers).joinToString("\n\n")

/** Shows an option as chosen only while no typed answer overrides it. */
internal fun PendingAnswerDraft.isChosen(question: Question, option: String): Boolean =
    usableCustom(question) == null && option in validSelections(question)

internal fun PendingAnswerDraft.withActive(request: RuntimeRequest, index: Int): PendingAnswerDraft = copy(activeId = request.questions.getOrNull(index)?.id ?: activeId)

/** The two maps `answer` takes: chosen labels per question (typed-over questions left out) and trimmed typed answers. */
internal data class PendingAnswerPayload(val answers: Map<String, List<String>>, val customAnswers: Map<String, String>)

/**
 * The answer to send, or null while a question still needs one. A question with a usable typed answer sends it; every other one
 * sends its chosen labels and the session resolves them (an optional question below its minimum is left out there).
 */
internal fun PendingAnswerDraft.payload(request: RuntimeRequest): PendingAnswerPayload? {
    if (!canSubmit(request)) return null
    val answers = LinkedHashMap<String, List<String>>()
    val customAnswers = LinkedHashMap<String, String>()
    request.questions.forEach { question ->
        val typed = usableCustom(question)
        if (typed != null) customAnswers[question.id] = typed
        else answers[question.id] = validSelections(question)
    }
    return PendingAnswerPayload(answers, customAnswers)
}

/** What Send does in answer mode: move to the next question, or send the whole answer from the last one. */
internal sealed interface AnswerStep {
    data object Blocked : AnswerStep
    data class Next(val index: Int) : AnswerStep
    data class Submit(val payload: PendingAnswerPayload) : AnswerStep
}

/**
 * Send in answer mode. The active question must resolve. Before the last question it moves on; on the last one it sends
 * when every question resolves, and otherwise moves to the first question that still needs an answer.
 */
internal fun PendingAnswerDraft.step(request: RuntimeRequest): AnswerStep {
    val question = activeQuestion(request) ?: return AnswerStep.Blocked
    if (!resolves(question)) return AnswerStep.Blocked
    val index = activeIndex(request)
    if (index < request.questions.lastIndex) return AnswerStep.Next(index + 1)
    payload(request)?.let { return AnswerStep.Submit(it) }
    val missing = request.questions.indexOfFirst { !resolves(it) }
    return if (missing >= 0 && missing != index) AnswerStep.Next(missing) else AnswerStep.Blocked
}

/** The composer's primary button label in answer mode: Next until the last question, then Answer. */
internal fun answerButtonLabel(request: RuntimeRequest, draft: PendingAnswerDraft): String =
    if (draft.activeIndex(request) < request.questions.lastIndex) l10n("Next", "下一题") else l10n("Answer", "回答")

/** The composer placeholder in answer mode, after T3's pending-input composer. */
internal fun answerPlaceholder(question: Question): String = when {
    !question.acceptsCustom -> l10n("Choose an option above", "请在上方选择选项")
    question.options.isEmpty() -> l10n("Type your answer", "输入你的回答")
    else -> l10n("Type your own answer, or leave this blank to use the selected option", "输入自定义回答，或留空以使用已选选项")
}

/**
 * The composer while it answers a pending request's question: [placeholder] for the active question, [label] "Next" or
 * "Answer", [canAdvance] whether the active question resolves, [onAdvance] moves on or sends the whole answer.
 */
internal data class AnswerComposerMode(
    val placeholder: String,
    val label: String,
    val fieldEnabled: Boolean,
    val canAdvance: Boolean,
    val onAdvance: () -> Unit,
)

/**
 * Conversation-level callbacks and in-flight state for answering `user_input` requests from the composer.
 * Provided by the shell via [LocalPendingAnswerUi] so `Conversation(...)` stays compact for K2.
 */
internal data class PendingAnswerUi(
    val onAnswer: ((requestId: String, answers: Map<String, List<String>>, customAnswers: Map<String, String>) -> Unit)? = null,
    val pendingIds: Set<String> = emptySet(),
)

internal val LocalPendingAnswerUi = compositionLocalOf { PendingAnswerUi() }

/**
 * Holds per-request answer drafts and double-submit guards for one conversation without adding top-level `var`s
 * inside `Conversation(...)`.
 */
@Stable
internal class PendingAnswerController(
    initialDrafts: Map<String, PendingAnswerDraft> = emptyMap(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    var drafts by mutableStateOf(initialDrafts)
        private set
    var claimed by mutableStateOf<Set<String>>(emptySet())
        private set
    private var claimedAtMs by mutableStateOf<Map<String, Long>>(emptyMap())
    var submitted by mutableStateOf<Set<String>>(emptySet())
        private set

    fun draft(requestId: String): PendingAnswerDraft = drafts[requestId] ?: PendingAnswerDraft()

    fun update(requestId: String, change: (PendingAnswerDraft) -> PendingAnswerDraft) {
        drafts = drafts + (requestId to change(draft(requestId)))
    }

    fun seedInitialAnswers(requests: List<RuntimeRequest>) {
        var next = drafts
        for (request in requests) {
            if (!request.isAnswerable() || request.id in next) continue
            val seeded = request.questions.mapNotNull { q ->
                val initial = q.initialAnswer?.takeIf { it.isNotBlank() && q.acceptsCustom } ?: return@mapNotNull null
                q.id to initial
            }.toMap()
            if (seeded.isNotEmpty()) next = next + (request.id to PendingAnswerDraft(custom = seeded))
        }
        if (next !== drafts) drafts = next
    }

    fun onPendingUpdated(answersPending: Set<String>) {
        if (claimed.any { it in answersPending }) {
            claimed = claimed - answersPending
            claimedAtMs = claimedAtMs - answersPending
        }
    }

    fun releaseClaim(requestId: String) {
        if (requestId in claimed) claimed = claimed - requestId
        if (requestId in claimedAtMs) claimedAtMs = claimedAtMs - requestId
        if (requestId in submitted) submitted = submitted - requestId
    }

    fun nextClaimExpiryDelayMs(
        nowMs: Long = clockMs(),
        timeoutMs: Long = PENDING_ANSWER_CLAIM_TIMEOUT_MS,
        answersPending: Set<String> = emptySet(),
    ): Long? {
        var minRemaining: Long? = null
        for (id in claimed) {
            if (id in answersPending) continue
            val started = claimedAtMs[id] ?: 0L
            val remaining = (timeoutMs - (nowMs - started)).coerceAtLeast(0L)
            if (minRemaining == null || remaining < minRemaining) minRemaining = remaining
        }
        return minRemaining
    }

    fun releaseExpiredClaims(
        nowMs: Long = clockMs(),
        timeoutMs: Long = PENDING_ANSWER_CLAIM_TIMEOUT_MS,
        answersPending: Set<String> = emptySet(),
    ) {
        if (claimed.isEmpty()) return
        val expired = claimed.filterTo(HashSet()) { id ->
            id !in answersPending && (nowMs - (claimedAtMs[id] ?: 0L)) >= timeoutMs
        }
        if (expired.isNotEmpty()) {
            claimed = claimed - expired
            claimedAtMs = claimedAtMs - expired
            submitted = submitted - expired
        }
    }

    private fun claim(requestId: String) {
        claimed = claimed + requestId
        claimedAtMs = claimedAtMs + (requestId to clockMs())
        submitted = submitted + requestId
    }

    /**
     * T3 `unsentCustomAnswers`: a question that closed unanswered gives its typed answers back to the message draft.
     * Removes those drafts first so they are returned once, and runs before [onRequestsUpdated] so an answer sent
     * too late to an unanswered request is returned rather than dropped.
     */
    fun drainUnanswered(unansweredRequestIds: Set<String>): List<String> {
        if (unansweredRequestIds.isEmpty() || drafts.isEmpty()) return emptyList()
        val closed = drafts.filterKeys { it in unansweredRequestIds }
        if (closed.isEmpty()) return emptyList()
        drafts = drafts - closed.keys
        return closed.values.flatMap { displacedCustomAnswers(it, PendingAnswerDraft()) }
    }

    fun onRequestsUpdated(listedRequestIds: Set<String>) {
        val done = submitted.filterTo(HashSet()) { it !in listedRequestIds }
        val staleClaimed = claimed.filterTo(HashSet()) { it !in listedRequestIds }
        val allDone = if (staleClaimed.isEmpty()) done else done + staleClaimed
        if (allDone.isNotEmpty()) {
            drafts = drafts - allDone
            submitted = submitted - allDone
            claimed = claimed - allDone
            claimedAtMs = claimedAtMs - allDone
        }
    }

    fun isAnswering(requestId: String, answersPending: Set<String>): Boolean =
        requestId in answersPending || requestId in claimed

    fun canAnswer(requestId: String, canSend: Boolean, answersPending: Set<String>): Boolean =
        canSend && !isAnswering(requestId, answersPending)

    fun submit(
        request: RuntimeRequest,
        canSend: Boolean,
        answersPending: Set<String>,
        onAnswer: (String, Map<String, List<String>>, Map<String, String>) -> Unit,
    ) {
        if (!canAnswer(request.id, canSend, answersPending)) return
        val payload = draft(request.id).payload(request) ?: return
        claim(request.id)
        try {
            onAnswer(request.id, payload.answers, payload.customAnswers)
        } catch (t: Throwable) {
            releaseClaim(request.id)
            throw t
        }
    }

    fun submitDirect(
        requestId: String,
        answers: Map<String, List<String>>,
        customAnswers: Map<String, String>,
        canSend: Boolean,
        answersPending: Set<String>,
        onAnswer: (String, Map<String, List<String>>, Map<String, String>) -> Unit,
    ) {
        if (!canAnswer(requestId, canSend, answersPending)) return
        claim(requestId)
        try {
            onAnswer(requestId, answers, customAnswers)
        } catch (t: Throwable) {
            releaseClaim(requestId)
            throw t
        }
    }

    fun advance(
        request: RuntimeRequest,
        canSend: Boolean,
        answersPending: Set<String>,
        onAnswer: (String, Map<String, List<String>>, Map<String, String>) -> Unit,
    ) {
        if (!canAnswer(request.id, canSend, answersPending)) return
        when (val step = draft(request.id).step(request)) {
            AnswerStep.Blocked -> Unit
            is AnswerStep.Next -> update(request.id) { it.withActive(request, step.index) }
            is AnswerStep.Submit -> submit(request, canSend, answersPending, onAnswer)
        }
    }

    fun chooseQuickReply(
        request: RuntimeRequest,
        question: Question,
        option: String,
        canSend: Boolean,
        answersPending: Set<String>,
        onAnswer: (String, Map<String, List<String>>, Map<String, String>) -> Unit,
    ) {
        if (!canAnswer(request.id, canSend, answersPending)) return
        update(request.id) { it.chosen(question, option) }
        submit(request, canSend, answersPending, onAnswer)
    }
}

private val PendingAnswerControllerSaver: Saver<PendingAnswerController, Any> = Saver(
    save = { controller -> with(PendingAnswerDraftsSaver) { save(controller.drafts) } },
    restore = { saved -> PendingAnswerController(PendingAnswerDraftsSaver.restore(saved).orEmpty()) },
)

@Composable
internal fun rememberPendingAnswerController(
    environmentId: String?,
    composerKey: String?,
    requests: List<RuntimeRequest>,
    answersPending: Set<String>,
    unansweredRequestIds: Set<String> = emptySet(),
    onReturnedAnswers: (List<String>) -> Unit = {},
    existingController: PendingAnswerController? = null,
): PendingAnswerController {
    val controller = existingController ?: rememberSaveable(environmentId, composerKey, saver = PendingAnswerControllerSaver) {
        PendingAnswerController()
    }
    val latestOnReturnedAnswers by rememberUpdatedState(onReturnedAnswers)
    if (answersPending.isNotEmpty() || controller.claimed.isNotEmpty()) {
        LaunchedEffect(controller, answersPending) { controller.onPendingUpdated(answersPending) }
    }
    if (controller.claimed.isNotEmpty()) {
        LaunchedEffect(controller, controller.claimed, answersPending) {
            while (true) {
                val waitMs = controller.nextClaimExpiryDelayMs(answersPending = answersPending) ?: break
                if (waitMs > 0L) delay(waitMs)
                controller.releaseExpiredClaims(answersPending = answersPending)
            }
        }
    }
    val hasRequestSyncWork = requests.isNotEmpty() || unansweredRequestIds.isNotEmpty() ||
        controller.drafts.isNotEmpty() || controller.claimed.isNotEmpty()
    if (hasRequestSyncWork) {
        val listedRequestIds = remember(requests) { requests.mapTo(HashSet()) { it.id } }
        LaunchedEffect(controller, unansweredRequestIds, listedRequestIds) {
            val returned = controller.drainUnanswered(unansweredRequestIds)
            if (returned.isNotEmpty()) latestOnReturnedAnswers(returned)
            controller.onRequestsUpdated(listedRequestIds)
            controller.seedInitialAnswers(requests)
        }
    }
    return controller
}

internal fun buildAnswerComposerMode(
    request: RuntimeRequest,
    controller: PendingAnswerController,
    canSend: Boolean,
    answersPending: Set<String>,
    onAnswer: (String, Map<String, List<String>>, Map<String, String>) -> Unit,
): AnswerComposerMode? {
    val draftNow = controller.draft(request.id)
    val question = draftNow.activeQuestion(request) ?: return null
    val canAnswerNow = controller.canAnswer(request.id, canSend, answersPending)
    return AnswerComposerMode(
        placeholder = answerPlaceholder(question),
        label = answerButtonLabel(request, draftNow),
        fieldEnabled = canAnswerNow && question.acceptsCustom,
        canAdvance = canAnswerNow && draftNow.resolves(question),
        onAdvance = { controller.advance(request, canSend, answersPending, onAnswer) },
    )
}
