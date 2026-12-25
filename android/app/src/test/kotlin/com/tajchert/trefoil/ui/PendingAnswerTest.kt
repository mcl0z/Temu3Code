package com.tajchert.trefoil.ui

import androidx.compose.runtime.saveable.SaverScope
import com.tajchert.trefoil.core.model.Question
import com.tajchert.trefoil.core.model.RuntimeRequest
import com.tajchert.trefoil.ui.settings.AppLanguageMode
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class PendingAnswerTest {
    private val free = Question("q1", "What should the release be called?")
    private val pick = Question("q2", "Which branch?", options = listOf("main", "dev"))
    private val multi = Question("q3", "Which checks?", options = listOf("lint", "tests", "screens"), multiple = true)
    private val two = RuntimeRequest("r", "Agent question", questions = listOf(free, pick))

    private var savedLanguage: AppLanguageMode = AppLanguageMode.System

    @Before fun setUp() {
        savedLanguage = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
    }

    @After fun tearDown() {
        appLanguageOverride = savedLanguage
    }

    @Test fun answerModeLeavesComposerIntactAndIsAnswerableFiltersRequests() {
        val approval = RuntimeRequest("a", "Run command")
        val unsupported = RuntimeRequest("u", "Elsewhere", questions = listOf(free), canApprove = false)
        assertFalse(approval.isAnswerable())
        assertFalse(unsupported.isAnswerable())
        assertTrue(two.isAnswerable())
        assertNull(answerModeRequest(listOf(approval, unsupported)))
        assertNull(answerModeRequest(listOf(approval, unsupported, two)))
    }

    @Test fun typedTextAnswersTheActiveQuestionAndNextMovesOn() {
        val typed = PendingAnswerDraft().withCustom(free, "  Trefoil 1.0 ")
        assertEquals("  Trefoil 1.0 ", typed.composerText(two))
        assertEquals(AnswerStep.Next(1), typed.step(two))
        assertEquals("Next", answerButtonLabel(two, typed))
        val second = typed.withActive(two, 1)
        assertEquals("", second.composerText(two))
        assertEquals("Answer", answerButtonLabel(two, second))
    }

    @Test fun blankActiveQuestionBlocksUntilAnOptionIsChosen() {
        val onSecond = PendingAnswerDraft().withCustom(free, "Name").withActive(two, 1)
        assertEquals(AnswerStep.Blocked, onSecond.step(two))
        val chosen = onSecond.toggled(pick, "dev")
        assertEquals(AnswerStep.Submit(PendingAnswerPayload(mapOf("q2" to listOf("dev")), mapOf("q1" to "Name"))), chosen.step(two))
    }

    @Test fun customTextIsSentTrimmedAndRawNeverMappedToAnOption() {
        val single = RuntimeRequest("r", "Q", questions = listOf(pick))
        val payload = PendingAnswerDraft().withCustom(pick, " main ").payload(single)
        assertEquals(PendingAnswerPayload(emptyMap(), mapOf("q2" to "main")), payload)
    }

    @Test fun choosingAnOptionClearsTypedTextAndTypingClearsOptions() {
        val typed = PendingAnswerDraft().toggled(multi, "lint").withCustom(multi, "all of them")
        assertTrue(typed.validSelections(multi).isEmpty())
        assertFalse(typed.isChosen(multi, "lint"))
        val chosen = typed.toggled(multi, "tests")
        assertNull(chosen.usableCustom(multi))
        assertEquals(listOf("tests"), chosen.validSelections(multi))
        // Blank text leaves the selection alone.
        assertEquals(listOf("tests"), chosen.withCustom(multi, " ").validSelections(multi))
    }

    @Test fun singleChoiceReplacesAndUntoggles() {
        val draft = PendingAnswerDraft().toggled(pick, "main").toggled(pick, "dev")
        assertEquals(listOf("dev"), draft.validSelections(pick))
        assertTrue(draft.toggled(pick, "dev").validSelections(pick).isEmpty())
        assertEquals(draft, draft.toggled(pick, "unknown"))
    }

    @Test fun customIgnoredWhenNotAllowedOrSelectionsRequired() {
        val noCustom = pick.copy(allowCustomAnswer = false)
        val draft = PendingAnswerDraft().withCustom(noCustom, "other")
        assertNull(draft.usableCustom(noCustom))
        assertEquals("Choose an option above", answerPlaceholder(noCustom))
        val needsTwo = multi.copy(minSelections = 2)
        val typed = PendingAnswerDraft(custom = mapOf("q3" to "anything"))
        assertFalse(typed.isAnswered(needsTwo))
        assertEquals("Choose an option above", answerPlaceholder(needsTwo))
        assertFalse(PendingAnswerDraft().toggled(needsTwo, "lint").isAnswered(needsTwo))
        assertTrue(PendingAnswerDraft().toggled(needsTwo, "lint").toggled(needsTwo, "tests").isAnswered(needsTwo))
    }

    @Test fun placeholders() {
        assertEquals("Type your answer", answerPlaceholder(free))
        assertEquals("Type your own answer, or leave this blank to use the selected option", answerPlaceholder(pick))
    }

    @Test fun optionalQuestionsResolveLikeTheSession() {
        val optionalPick = pick.copy(required = false)
        val optionalMulti = multi.copy(id = "q4", required = false, minSelections = 2)
        val optionalFree = free.copy(id = "q5", required = false)
        val request = RuntimeRequest("r", "Q", questions = listOf(optionalPick, optionalMulti, optionalFree))
        val draft = PendingAnswerDraft()
        assertFalse(draft.isAnswered(optionalPick))
        assertTrue(draft.isAnswered(optionalMulti)) // nothing checked answers []
        assertTrue(draft.isAnswered(optionalFree)) // optional free text answers ""
        assertEquals(AnswerStep.Next(1), draft.step(request))
        // One of two required checks: unanswered, but optional, so it is left out by the session and does not block.
        val partial = draft.toggled(optionalMulti, "lint")
        assertFalse(partial.isAnswered(optionalMulti))
        assertTrue(partial.canSubmit(request))
        assertEquals(PendingAnswerPayload(mapOf("q2" to emptyList(), "q4" to listOf("lint"), "q5" to emptyList()), emptyMap()), partial.payload(request))
    }

    @Test fun requiredMultiSelectNeedsAChoice() {
        assertFalse(PendingAnswerDraft().resolves(multi))
        assertTrue(PendingAnswerDraft().toggled(multi, "lint").resolves(multi))
    }

    @Test fun lastQuestionJumpsBackToAMissingAnswer() {
        val draft = PendingAnswerDraft().toggled(pick, "main").withActive(two, 1)
        assertEquals(AnswerStep.Next(0), draft.step(two))
        assertNull(draft.payload(two))
    }

    @Test fun activeQuestionFollowsItsIdAcrossReorders() {
        val draft = PendingAnswerDraft().withCustom(pick, "dev")
        assertEquals(1, draft.activeIndex(two))
        val reordered = two.copy(questions = listOf(pick, free))
        assertEquals(pick, draft.activeQuestion(reordered))
        // Gone: the first unanswered question.
        assertEquals(free, PendingAnswerDraft(custom = mapOf("q2" to "dev"), activeId = "missing").activeQuestion(reordered))
        assertEquals(free, PendingAnswerDraft().activeQuestion(two))
    }

    @Test fun quickReplyChoiceReplacesTypedTextAndIsReadyToSend() {
        val single = RuntimeRequest("r", "Q", questions = listOf(pick))
        val draft = PendingAnswerDraft().withCustom(pick, "other").chosen(pick, "dev")
        assertEquals(PendingAnswerPayload(mapOf("q2" to listOf("dev")), emptyMap()), draft.payload(single))
        assertEquals(draft, draft.chosen(pick, "unknown"))
    }

    @Test fun draftsSurviveSaveAndRestore() {
        val drafts = mapOf("r" to PendingAnswerDraft(mapOf("q2" to listOf("dev")), mapOf("q1" to "Name"), "q2"), "s" to PendingAnswerDraft())
        val saved = with(PendingAnswerDraftsSaver) { SaverScope { true }.save(drafts) }!!
        assertEquals(drafts, PendingAnswerDraftsSaver.restore(saved))
    }

    @Test fun submitAndSubmitDirectReleaseClaimOnSynchronousFailure() {
        val single = RuntimeRequest("r1", "Q", questions = listOf(pick))
        val controller = PendingAnswerController(mapOf("r1" to PendingAnswerDraft().toggled(pick, "main")))
        assertThrows(IllegalStateException::class.java) {
            controller.submit(single, canSend = true, answersPending = emptySet()) { _, _, _ ->
                throw IllegalStateException("offline")
            }
        }
        assertTrue(controller.canAnswer("r1", canSend = true, answersPending = emptySet()))
        assertFalse("r1" in controller.claimed)
        assertFalse("r1" in controller.submitted)

        assertThrows(IllegalStateException::class.java) {
            controller.submitDirect("r2", mapOf("q2" to listOf("dev")), emptyMap(), canSend = true, answersPending = emptySet()) { _, _, _ ->
                throw IllegalStateException("rejected")
            }
        }
        assertTrue(controller.canAnswer("r2", canSend = true, answersPending = emptySet()))
        assertFalse("r2" in controller.claimed)
    }

    @Test fun expiredClaimReleasesWhenPendingNeverConfirms() {
        var now = 1_000L
        val controller = PendingAnswerController(clockMs = { now })
        controller.submitDirect("r1", mapOf("q2" to listOf("main")), emptyMap(), canSend = true, answersPending = emptySet()) { _, _, _ -> }
        assertFalse(controller.canAnswer("r1", canSend = true, answersPending = emptySet()))
        assertEquals(PENDING_ANSWER_CLAIM_TIMEOUT_MS, controller.nextClaimExpiryDelayMs(nowMs = now))

        now += PENDING_ANSWER_CLAIM_TIMEOUT_MS - 1L
        controller.releaseExpiredClaims(nowMs = now)
        assertFalse(controller.canAnswer("r1", canSend = true, answersPending = emptySet()))

        now += 1L
        controller.releaseExpiredClaims(nowMs = now)
        assertTrue(controller.canAnswer("r1", canSend = true, answersPending = emptySet()))
        assertNull(controller.nextClaimExpiryDelayMs(nowMs = now))
    }

    @Test fun pendingSetTakesOverClaimAndAllowsReattemptAfterServerClearsPending() {
        var now = 5_000L
        val controller = PendingAnswerController(clockMs = { now })
        controller.submitDirect("r1", mapOf("q2" to listOf("main")), emptyMap(), canSend = true, answersPending = emptySet()) { _, _, _ -> }
        controller.onPendingUpdated(setOf("r1"))
        assertFalse("r1" in controller.claimed)
        assertFalse(controller.canAnswer("r1", canSend = true, answersPending = setOf("r1")))
        assertTrue(controller.canAnswer("r1", canSend = true, answersPending = emptySet()))
    }
}
