package com.tajchert.trefoil.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp")
class ComposerAutoHideTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val environment = SavedEnvironment("env", "Fixture", "https://fixture.invalid", "env")
    private val longMessages = (1..24).map { idx ->
        ConversationMessage(
            id = "m$idx",
            role = if (idx % 2 == 1) "user" else "assistant",
            text = "History message #$idx with enough text to occupy multiple lines so the timeline scrolls cleanly.",
        )
    }
    private val baseState = ClientState(
        environment = environment,
        connection = ConnectionStatus.Connected,
        canRead = true,
        canWrite = true,
        projects = listOf(Project("p1", "Project")),
        threads = listOf(ThreadSummary("t1", "p1", "Long thread")),
        selectedThreadId = "t1",
        messages = longMessages,
    )

    @Test fun canAutoHideRespectsBlockingStates() {
        assertTrue(canAutoHideComposer(isDraft = false, hasEntries = true, hasRequests = false, hasQueued = false, waiting = false, readOnly = false, handoffClosesComposer = false))
        assertFalse(canAutoHideComposer(isDraft = true, hasEntries = true, hasRequests = false, hasQueued = false, waiting = false, readOnly = false, handoffClosesComposer = false))
        assertFalse(canAutoHideComposer(isDraft = false, hasEntries = false, hasRequests = false, hasQueued = false, waiting = false, readOnly = false, handoffClosesComposer = false))
        assertFalse(canAutoHideComposer(isDraft = false, hasEntries = true, hasRequests = true, hasQueued = false, waiting = false, readOnly = false, handoffClosesComposer = false))
        assertFalse(canAutoHideComposer(isDraft = false, hasEntries = true, hasRequests = false, hasQueued = true, waiting = false, readOnly = false, handoffClosesComposer = false))
        assertFalse(canAutoHideComposer(isDraft = false, hasEntries = true, hasRequests = false, hasQueued = false, waiting = true, readOnly = false, handoffClosesComposer = false))
        assertFalse(canAutoHideComposer(isDraft = false, hasEntries = true, hasRequests = false, hasQueued = false, waiting = false, readOnly = true, handoffClosesComposer = false))
        assertFalse(canAutoHideComposer(isDraft = false, hasEntries = true, hasRequests = false, hasQueued = false, waiting = false, readOnly = false, handoffClosesComposer = true))
    }

    @Test fun scrollStateMachineCollapsesOnUpwardHistoryAndExpandsOnDownwardScroll() {
        var s = ComposerAutoHideState()
        // Short jitter below threshold does not collapse.
        s = stepComposerAutoHide(s, consumedY = 20f, totalDownwardY = 20f, collapseThresholdPx = 40f, expandThresholdPx = 30f, canCollapse = true)
        assertFalse(s.collapsed)
        // Crossing threshold collapses.
        s = stepComposerAutoHide(s, consumedY = 25f, totalDownwardY = 25f, collapseThresholdPx = 40f, expandThresholdPx = 30f, canCollapse = true)
        assertTrue(s.collapsed)
        // Dragging down toward newer messages (negative delta) expands even on overscroll (consumedY = 0).
        s = stepComposerAutoHide(s, consumedY = 0f, totalDownwardY = -32f, collapseThresholdPx = 40f, expandThresholdPx = 30f, canCollapse = true)
        assertFalse(s.collapsed)
        // Zero consumed upward scroll (unscrollable short list) never collapses.
        s = stepComposerAutoHide(s, consumedY = 0f, totalDownwardY = 120f, collapseThresholdPx = 40f, expandThresholdPx = 30f, canCollapse = true)
        assertFalse(s.collapsed)
        // Blocking condition immediately resets collapsed state.
        val collapsed = ComposerAutoHideState(collapsed = true, accumulatedDeltaPx = 10f)
        assertFalse(stepComposerAutoHide(collapsed, consumedY = 10f, totalDownwardY = 10f, collapseThresholdPx = 40f, expandThresholdPx = 30f, canCollapse = false).collapsed)
    }

    @Test fun newlySentUserMessageKeysIgnoresInitialLoadAndPrependedHistory() {
        val initialEntries = listOf(
            ConversationEntry.Message(ConversationMessage("m1", "user", "hi"), stacked = false),
            ConversationEntry.Message(ConversationMessage("m2", "assistant", "hello"), stacked = false),
        )
        // Initial snapshot with no send in progress: never animate.
        assertEquals(emptySet<String>(), newlySentUserMessageKeys(emptySet(), initialEntries, hadInitialSnapshot = false, expectingSend = false))

        // First message sent in a blank conversation: animate.
        val firstSent = listOf(ConversationEntry.Message(ConversationMessage("m1", "user", "first"), stacked = false))
        assertEquals(setOf("message:m1"), newlySentUserMessageKeys(emptySet(), firstSent, hadInitialSnapshot = false, expectingSend = true))

        // Prepended earlier history stays silent.
        val seen = initialEntries.map { it.key }.toSet()
        val withPrepended = listOf(
            ConversationEntry.Message(ConversationMessage("m0", "user", "older"), stacked = false),
        ) + initialEntries
        assertEquals(emptySet<String>(), newlySentUserMessageKeys(seen, withPrepended, hadInitialSnapshot = true, expectingSend = false))

        // Newly appended user message at the tail animates; assistant reply uses AssistantReply style.
        val withNewUser = initialEntries + ConversationEntry.Message(ConversationMessage("m3", "user", "new msg"), stacked = false)
        assertEquals(setOf("message:m3"), newlySentUserMessageKeys(seen, withNewUser, hadInitialSnapshot = true, expectingSend = false))

        val withNewAssistant = initialEntries + ConversationEntry.Message(ConversationMessage("m4", "assistant", "reply"), stacked = false)
        assertEquals(emptySet<String>(), newlySentUserMessageKeys(seen, withNewAssistant, hadInitialSnapshot = true, expectingSend = false))
        assertEquals(mapOf("message:m4" to MessageEntranceStyle.AssistantReply), newlyAppendedMessageStyles(seen, withNewAssistant, hadInitialSnapshot = true, expectingSend = false))
    }

    @Test fun expandingComposerByScrollingDownDoesNotFocusInputEvenAfterPriorPillTap() {
        val state = mutableStateOf(baseState)
        compose.setContent {
            Conversation(
                rawState = state.value,
                send = {},
                interrupt = {},
                respond = { _, _, _ -> },
            )
        }

        // Scroll up to collapse, tap the pill once (which focuses input), then collapse again.
        compose.onNodeWithTag("conversation-timeline").performTouchInput { swipeDown(startY = centerY, endY = centerY + 180f) }
        compose.onNodeWithTag("expand-composer-pill").performClick()
        compose.onNode(hasSetTextAction()).assertIsFocused()

        compose.onNodeWithTag("conversation-timeline").performTouchInput { swipeDown(startY = centerY, endY = centerY + 180f) }
        compose.onNodeWithTag("expand-composer-pill").assertExists()

        // Swipe up (scroll down toward newer messages) to auto-expand: input must stay unfocused (no keyboard popup).
        compose.onNodeWithTag("conversation-timeline").performTouchInput { swipeUp(startY = centerY, endY = centerY - 180f) }
        compose.onNodeWithTag("expand-composer-pill").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test fun scrollingUpCollapsesComposerAndPillOrDownwardScrollRestoresIt() {
        val state = mutableStateOf(baseState)
        compose.setContent {
            Conversation(
                rawState = state.value,
                send = {},
                interrupt = {},
                respond = { _, _, _ -> },
            )
        }

        // Composer starts visible at the bottom.
        compose.onNodeWithText("Reply…").assertExists()
        compose.onNodeWithTag("expand-composer-pill").assertDoesNotExist()

        // Swipe down on the timeline to scroll upward into earlier history.
        compose.onNodeWithText("History message #24", substring = true).performTouchInput {
            swipeDown(startY = top, endY = bottom + 300f)
        }
        compose.onNodeWithTag("expand-composer-pill").assertExists()
        compose.onNodeWithContentDescription("Send message").assertDoesNotExist()

        // Tapping the pill expands the composer again.
        compose.onNodeWithTag("expand-composer-pill").performClick()
        compose.onNodeWithContentDescription("Send message").assertExists()
        compose.onNodeWithTag("expand-composer-pill").assertDoesNotExist()
    }

    @Test fun tappingExpandPillSlidesLatestPillSmoothlyToCenter() {
        val state = mutableStateOf(baseState)
        compose.setContent {
            Conversation(
                rawState = state.value,
                send = {},
                interrupt = {},
                respond = { _, _, _ -> },
            )
        }

        // Scroll far upward so both "Latest" and "Reply…" pills appear side-by-side at the bottom.
        repeat(3) {
            compose.onAllNodes(hasScrollToIndexAction())[0].performTouchInput {
                swipeDown(startY = top + 20f, endY = bottom - 20f)
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("jump-to-latest-pill").assertExists()
        compose.onNodeWithTag("expand-composer-pill").assertExists()

        val initialLatestCenter = compose.onNodeWithTag("jump-to-latest-pill").getUnclippedBoundsInRoot().let {
            (it.left.value + it.right.value) / 2f
        }
        val initialExpandCenter = compose.onNodeWithTag("expand-composer-pill").getUnclippedBoundsInRoot().let {
            (it.left.value + it.right.value) / 2f
        }
        assertTrue("Latest pill should start left of Reply pill when side-by-side", initialLatestCenter < initialExpandCenter)

        // Tap the Reply pill with manual clock control so we can verify smooth mid-flight motion.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("expand-composer-pill").performClick()
        compose.mainClock.advanceTimeBy(96L)
        val midFlightLatestCenter = compose.onNodeWithTag("jump-to-latest-pill").getUnclippedBoundsInRoot().let {
            (it.left.value + it.right.value) / 2f
        }

        // Finish all animations and verify the Latest pill settles squarely in the horizontal center (~200dp on w400dp).
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val settledLatestCenter = compose.onNodeWithTag("jump-to-latest-pill").getUnclippedBoundsInRoot().let {
            (it.left.value + it.right.value) / 2f
        }
        assertTrue(
            "Latest pill should be gliding smoothly toward center at 96ms (initial=$initialLatestCenter, mid=$midFlightLatestCenter, settled=$settledLatestCenter)",
            midFlightLatestCenter > initialLatestCenter + 3f && midFlightLatestCenter < settledLatestCenter - 3f,
        )
        assertTrue(
            "Latest pill should finish centered near 200dp (actual=$settledLatestCenter)",
            kotlin.math.abs(settledLatestCenter - 200f) < 6f,
        )
    }

    @Test fun sendingMessageAnimatesNewUserBubbleWithoutBreakingComposer() {
        val state = mutableStateOf(baseState)
        compose.setContent {
            Conversation(
                rawState = state.value,
                send = { text ->
                    state.value = state.value.copy(
                        messages = state.value.messages + ConversationMessage("m25", "user", text),
                    )
                },
                interrupt = {},
                respond = { _, _, _ -> },
            )
        }

        compose.onNodeWithText("Reply…").performTextInput("Animate this send")
        compose.onNodeWithContentDescription("Send message").performClick()
        compose.onNodeWithText("Animate this send").assertExists()
    }

    @Test fun autoHideControllerAvoidsRecompositionOnSubThresholdScrollDeltas() {
        val controller = ComposerAutoHideController()
        var recompositions = 0
        compose.setContent {
            val collapsed = controller.collapsed
            recompositions++
            androidx.compose.material3.Text(if (collapsed) "collapsed" else "expanded")
        }
        compose.waitForIdle()
        val baseline = recompositions
        // Sub-threshold deltas mutate only the plain float accumulator and must not recompose readers.
        repeat(6) {
            controller.step(consumedY = 5f, totalDownwardY = 5f, collapseThresholdPx = 50f, expandThresholdPx = 30f, canCollapse = true)
        }
        compose.waitForIdle()
        assertFalse(controller.collapsed)
        assertEquals(baseline, recompositions)
        // Crossing threshold flips collapsed once and triggers exactly one recomposition.
        controller.step(consumedY = 25f, totalDownwardY = 25f, collapseThresholdPx = 50f, expandThresholdPx = 30f, canCollapse = true)
        compose.waitForIdle()
        assertTrue(controller.collapsed)
        assertEquals(baseline + 1, recompositions)
        controller.reset()
        compose.waitForIdle()
        assertFalse(controller.collapsed)
    }
}
