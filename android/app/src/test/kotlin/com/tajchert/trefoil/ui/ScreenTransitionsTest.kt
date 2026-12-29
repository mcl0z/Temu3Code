package com.tajchert.trefoil.ui

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp")
class ScreenTransitionsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val environment = SavedEnvironment("fixture", "Fixture", "https://fixture.invalid", "fixture")
    private val thread = ThreadSummary("t1", "p1", "Transition thread")
    private val baseState = ClientState(
        environment = environment,
        connection = ConnectionStatus.Connected,
        canRead = true,
        canWrite = true,
        projects = listOf(Project("p1", "Project")),
        threads = listOf(thread),
        selectedThreadId = "t1",
        messages = listOf(ConversationMessage("m1", "assistant", "Hello from conversation")),
    )

    @Test fun resolveSecondaryRouteFollowsPriorityOrder() {
        assertEquals(SecondaryRoute.Usage, resolveSecondaryRoute(showUsage = true, machines = true, showDevServers = true, showIssues = true, showScreens = true))
        assertEquals(SecondaryRoute.Machines, resolveSecondaryRoute(showUsage = false, machines = true, showDevServers = true, showIssues = true, showScreens = true))
        assertEquals(SecondaryRoute.DevServers, resolveSecondaryRoute(showUsage = false, machines = false, showDevServers = true, showIssues = true, showScreens = true))
        assertEquals(SecondaryRoute.Issues, resolveSecondaryRoute(showUsage = false, machines = false, showDevServers = false, showIssues = true, showScreens = true))
        assertEquals(SecondaryRoute.Screens, resolveSecondaryRoute(showUsage = false, machines = false, showDevServers = false, showIssues = false, showScreens = true))
        assertNull(resolveSecondaryRoute(showUsage = false, machines = false, showDevServers = false, showIssues = false, showScreens = false))
    }

    @Test fun fullscreenScreensOnPhoneKeepsSameRouteKey() {
        val windowed = resolveShellRoute(
            issuesTwoPane = false, secondaryRoute = SecondaryRoute.Screens, split = false,
            fullscreenViewer = false, changesRoute = false, twoPane = false, showConversation = false,
        )
        val fullscreen = resolveShellRoute(
            issuesTwoPane = false, secondaryRoute = SecondaryRoute.Screens, split = false,
            fullscreenViewer = true, changesRoute = false, twoPane = false, showConversation = false,
        )
        assertEquals(ShellRoute.Secondary(SecondaryRoute.Screens), windowed)
        assertEquals(windowed, fullscreen)
    }

    @Test fun movableSurfaceHandoffsSkipOverlappingTransitions() {
        assertTrue(sharesMovableSurface(ShellRoute.TwoPane, ShellRoute.Secondary(SecondaryRoute.Screens)))
        assertTrue(sharesMovableSurface(ShellRoute.Secondary(SecondaryRoute.DevServers), ShellRoute.TwoPane))
        assertTrue(sharesMovableSurface(ShellRoute.SecondarySplit(SecondaryRoute.Screens), ShellRoute.Secondary(SecondaryRoute.Screens)))
        assertFalse(sharesMovableSurface(ShellRoute.TwoPane, ShellRoute.Secondary(SecondaryRoute.Usage)))
        assertFalse(sharesMovableSurface(ShellRoute.ThreadList, ShellRoute.Secondary(SecondaryRoute.Screens)))

        assertEquals(TransitionMotion.None, shellTransitionMotion(ShellRoute.TwoPane, ShellRoute.Secondary(SecondaryRoute.Screens), besideRail = true))
        assertEquals(TransitionMotion.None, shellTransitionMotion(ShellRoute.SecondarySplit(SecondaryRoute.Screens), ShellRoute.Secondary(SecondaryRoute.Screens), besideRail = false))
    }

    @Test fun onlyTheParentRecedesInBothDirections() {
        val list = ShellRoute.ThreadList
        val conversation = ShellRoute.Conversation
        val settings = ShellRoute.Secondary(SecondaryRoute.Settings)
        val usage = ShellRoute.Secondary(SecondaryRoute.Usage)
        fun layer(from: ShellRoute, to: ShellRoute, page: ShellRoute) =
            pageLayer(from, to, page, shellTransitionMotion(from, to, besideRail = false))
        for ((parent, child) in listOf(list to conversation, conversation to ShellRoute.Changes, conversation to settings)) {
            assertEquals(PageLayer.Behind, layer(parent, child, parent))
            assertEquals(PageLayer.Front, layer(parent, child, child))
            assertEquals(PageLayer.Behind, layer(child, parent, parent))
            assertEquals(PageLayer.Front, layer(child, parent, child))
        }
        assertEquals(PageLayer.Stationary, layer(conversation, settings, list))
        assertEquals(PageLayer.Stationary, layer(settings, usage, usage))
        assertEquals(PageLayer.Stationary, layer(list, list, list))
    }

    @Test fun motionClassificationDistinguishesPushPopAndLateral() {
        assertEquals(TransitionMotion.Push, shellTransitionMotion(ShellRoute.ThreadList, ShellRoute.Conversation, besideRail = false))
        assertEquals(TransitionMotion.Pop, shellTransitionMotion(ShellRoute.Conversation, ShellRoute.ThreadList, besideRail = false))
        assertEquals(TransitionMotion.Push, shellTransitionMotion(ShellRoute.Conversation, ShellRoute.Changes, besideRail = false))
        assertEquals(TransitionMotion.Pop, shellTransitionMotion(ShellRoute.Changes, ShellRoute.Conversation, besideRail = false))

        // Phone without rail: secondary destinations push over Threads and pop back.
        assertEquals(TransitionMotion.Push, shellTransitionMotion(ShellRoute.ThreadList, ShellRoute.Secondary(SecondaryRoute.Usage), besideRail = false))
        assertEquals(TransitionMotion.Pop, shellTransitionMotion(ShellRoute.Secondary(SecondaryRoute.Usage), ShellRoute.ThreadList, besideRail = false))

        // Wide window with rail: top-level destinations switch laterally.
        assertEquals(TransitionMotion.Lateral, shellTransitionMotion(ShellRoute.TwoPane, ShellRoute.Secondary(SecondaryRoute.Usage), besideRail = true))
        assertEquals(TransitionMotion.Lateral, shellTransitionMotion(ShellRoute.Secondary(SecondaryRoute.Usage), ShellRoute.Secondary(SecondaryRoute.Machines), besideRail = true))
        assertEquals(TransitionMotion.None, shellTransitionMotion(ShellRoute.ThreadList, ShellRoute.ThreadList, besideRail = false))
    }

    @Test fun animationsOffDisablesAllTransitions() {
        for (motion in TransitionMotion.entries) {
            val transform = contentTransformFor(motion, animationsOff = true)
            assertEquals(EnterTransition.None, transform.targetContentEnter)
            assertEquals(ExitTransition.None, transform.initialContentExit)
        }
        val tabTransform = sidePanelTabTransform(animationsOff = true)
        assertEquals(EnterTransition.None, tabTransform.targetContentEnter)
        assertEquals(ExitTransition.None, tabTransform.initialContentExit)

        val push = contentTransformFor(TransitionMotion.Push, animationsOff = false)
        val pop = contentTransformFor(TransitionMotion.Pop, animationsOff = false)
        assertNotEquals(EnterTransition.None, push.targetContentEnter)
        assertEquals(1f, push.targetContentZIndex)
        assertEquals(0f, pop.targetContentZIndex)

        val threadDisabled = threadTransitionTransform(TransitionMotion.Push, animationsOff = true)
        assertEquals(EnterTransition.None, threadDisabled.targetContentEnter)
        assertEquals(ExitTransition.None, threadDisabled.initialContentExit)
        assertEquals(EnterTransition.None, sidePanelExpandEnter(animationsOff = true))
        assertEquals(ExitTransition.None, sidePanelShrinkExit(animationsOff = true))

        val threadPush = threadTransitionTransform(TransitionMotion.Push, animationsOff = false)
        val threadPop = threadTransitionTransform(TransitionMotion.Pop, animationsOff = false)
        // The page layer handles translation without AnimatedContent placing the list every frame.
        assertEquals(EnterTransition.None, threadPush.targetContentEnter)
        assertEquals(ExitTransition.None, threadPop.initialContentExit)
        assertEquals(1f, threadPush.targetContentZIndex)
        assertEquals(0f, threadPop.targetContentZIndex)
        assertNotEquals(EnterTransition.None, sidePanelExpandEnter(animationsOff = false))
        assertNotEquals(ExitTransition.None, sidePanelShrinkExit(animationsOff = false))
    }

    @Test fun threadTransitionMotionFollowsParentChildHierarchy() {
        val parent = ConversationRouteKey("env", "parent", null)
        val child = ConversationRouteKey("env", "child", null)
        val sibling = ConversationRouteKey("env", "sibling", null)
        val other = ConversationRouteKey("env", "other", null)
        val parentLookup: (String) -> String? = { id -> if (id == "child" || id == "sibling") "parent" else null }

        assertEquals(TransitionMotion.Push, threadTransitionMotion(parent, child, parentLookup))
        assertEquals(TransitionMotion.Pop, threadTransitionMotion(child, parent, parentLookup))
        assertEquals(TransitionMotion.Lateral, threadTransitionMotion(child, sibling, parentLookup))
        assertEquals(TransitionMotion.None, threadTransitionMotion(parent, other, parentLookup))
        assertEquals(TransitionMotion.None, threadTransitionMotion(parent, parent, parentLookup))
        assertEquals(TransitionMotion.None, threadTransitionMotion(parent, child.copy(environmentId = "other-env"), parentLookup))
        // Fallback pushedChild hint enables Push even before the threads projection includes parentThreadId.
        assertEquals(TransitionMotion.Push, threadTransitionMotion(parent, other, parentLookup, pushedChild = "parent" to "other"))
    }

    @Test fun phoneNavigatesBetweenListAndConversationWithTransitions() {
        val state = mutableStateOf(baseState.copy(selectedThreadId = null))
        compose.setContent {
            TrefoilApp(
                state.value, listOf(environment), { _, _, _ -> }, {},
                { id -> state.value = baseState.copy(selectedThreadId = id) },
                {}, {}, { _, _, _ -> }, null, {}, {}, {}, {}, {}, {}, {},
            )
        }

        compose.onNodeWithText("Transition thread").performClick()
        compose.onNodeWithText("Hello from conversation").assertExists()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Hello from conversation").assertDoesNotExist()
        compose.onNodeWithText("Transition thread").assertExists()
    }

    @Test fun preRegisteredThreadTitleTravelsBothWays() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val opened = mutableStateOf(false)
        var sharedScope: ThreadTitleOverlay? = null
        compose.setContent {
            ThreadTitleHost(singlePane = true) { shared ->
                sharedScope = shared
                AnimatedContent(targetState = opened.value) { chat ->
                    val visibility = threadSlideVisibility()
                    val links = androidx.compose.runtime.remember(shared, chat, visibility) {
                        ThreadTitleLinks(shared!!, ConversationRouteKey("env", "selected", null), chat, visibility)
                    }
                    CompositionLocalProvider(LocalThreadTitleLinks provides links) {
                        Box(Modifier.size(300.dp).then(links.trackPage)) {
                            androidx.compose.material3.Text(
                                "Selected thread",
                                Modifier.offset(y = if (chat) 10.dp else 180.dp)
                                    .travelWithThread("env", "selected").size(if (chat) 180.dp else 120.dp, 32.dp),
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        for (open in listOf(true, false)) {
            compose.mainClock.autoAdvance = false
            compose.runOnUiThread { opened.value = open }
            var travelling = false
            repeat(8) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                travelling = travelling || sharedScope!!.isTransitionActive
            }
            assertTrue("shared title opening=$open", travelling)
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertFalse("release the title layers after the slide", sharedScope!!.isTransitionActive)
        }
    }

    @Test fun phoneChatSlidesHorizontallyWithoutMovingTheDockVertically() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val state = mutableStateOf(baseState.copy(selectedThreadId = null))
        compose.setContent {
            TrefoilApp(
                state.value, listOf(environment), { _, _, _ -> }, {},
                { id -> state.value = baseState.copy(selectedThreadId = id) },
                {}, {}, { _, _, _ -> }, null, {}, {}, {}, {}, {}, {}, {},
            )
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Transition thread").performClick()
        val dock = compose.onNodeWithTag("composer-capsule", useUnmergedTree = true)
        fun sample() = dock.fetchSemanticsNode().boundsInRoot
        fun advance(frames: Int) {
            repeat(frames) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
            }
        }
        advance(7)
        val entering = sample()
        advance(6)
        val halfway = sample()
        advance(13)
        val settled = sample()
        assertTrue("forward slide: $entering, $halfway, $settled", entering.left > halfway.left && halfway.left > settled.left)
        for (bounds in listOf(entering, halfway)) {
            assertEquals(settled.top, bounds.top, 1f)
            assertEquals(settled.bottom, bounds.bottom, 1f)
        }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        advance(7)
        val leaving = sample()
        assertTrue("reverse slide: $leaving", leaving.left > settled.left)
        assertEquals(settled.top, leaving.top, 1f)
        compose.mainClock.autoAdvance = true
        dock.assertDoesNotExist()
    }

    @Test fun parentAndSubagentTravelInBothDirectionsWithoutMovingTheReplyVertically() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val child = ThreadSummary("child", thread.projectId, "Child agent", parentThreadId = thread.id,
            relationshipToParent = "subagent", creationSource = "provider")
        val parent = baseState.copy(threads = listOf(thread, child))
        val state = mutableStateOf(parent)
        compose.setContent {
            TrefoilApp(
                state.value, listOf(environment), { _, _, _ -> }, {}, { state.value = parent },
                {}, {}, { _, _, _ -> }, null, {}, {}, {}, {}, {}, {}, {},
                start = ShellStart(showThread = true),
            )
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        val answer = compose.onNodeWithText("Child response")
        fun sample(frames: Int): androidx.compose.ui.geometry.Offset {
            repeat(frames) { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle() }
            return answer.fetchSemanticsNode().positionInRoot
        }
        compose.runOnUiThread {
            state.value = parent.copy(selectedThreadId = child.id,
                messages = listOf(ConversationMessage("c1", "assistant", "Child response")))
        }
        val entering = sample(5)
        val moving = sample(6)
        val landed = sample(16)
        assertTrue("push $entering $moving $landed", entering.x > moving.x && moving.x > landed.x)
        assertEquals(landed.y, entering.y, 1f)
        compose.runOnUiThread { state.value = parent }
        val leaving = sample(7)
        assertTrue("pop $leaving", leaving.x > landed.x)
        assertEquals(landed.y, leaving.y, 1f)
        compose.mainClock.autoAdvance = true
        answer.assertDoesNotExist()
        compose.onNodeWithText("Hello from conversation").assertExists()
    }

    @Test fun openingAnotherChatDuringBackStartsAtTheEdge() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        exerciseInterruptedOpen(delayed = false)
    }

    @Test fun delayedSelectionDoesNotFlashThePreviousChatOrDropBackToTheList() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        exerciseInterruptedOpen(delayed = true)
    }

    private fun exerciseInterruptedOpen(delayed: Boolean) {
        val other = ThreadSummary("t2", "p1", "Next chat")
        val state = mutableStateOf(baseState.copy(threads = listOf(thread, other), selectedThreadId = null))
        fun selectChat(id: String) {
            state.value = state.value.copy(
                selectedThreadId = id,
                messages = listOf(ConversationMessage("reply-$id", "assistant", "Answer for $id")),
            )
        }
        compose.setContent {
            TrefoilApp(
                state.value, listOf(environment), { _, _, _ -> }, {},
                { id -> if (!delayed || id != "t2") selectChat(id) },
                {}, {}, { _, _, _ -> }, null, {}, {}, {}, {}, {}, {}, {},
            )
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        fun advance(frames: Int) {
            repeat(frames) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
            }
        }
        val dock = compose.onNodeWithTag("composer-capsule", useUnmergedTree = true)
        fun left() = dock.fetchSemanticsNode().positionInRoot.x
        compose.onNodeWithText("Transition thread").performClick()
        advance(9)
        compose.onNodeWithText("Answer for t1").assertExists()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        advance(4)
        compose.onNodeWithText("Next chat").performClick()
        advance(2)
        val start = left()
        val width = compose.activity.resources.displayMetrics.widthPixels
        assertTrue("new page inherited previous position: $start of $width", start > width * 0.85f)
        if (delayed) {
            compose.onNodeWithText("Answer for t1").assertDoesNotExist()
            compose.runOnUiThread { state.value = state.value.copy(selectedThreadId = null, messages = emptyList()) }
            advance(4)
            dock.assertExists()
            compose.onNodeWithText("Answer for t1").assertDoesNotExist()
            compose.runOnUiThread { selectChat("t2") }
        }
        advance(6)
        compose.onNodeWithText("Answer for t1").assertDoesNotExist()
        compose.onNodeWithText("Answer for t2").assertExists()
        assertTrue(left() < start)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Answer for t2").assertExists()
    }

    @Test fun phoneTransitionsWorkWithAnimationsDisabled() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val state = mutableStateOf(baseState.copy(selectedThreadId = null))
        compose.setContent {
            TrefoilApp(
                state.value, listOf(environment), { _, _, _ -> }, {},
                { id -> state.value = baseState.copy(selectedThreadId = id) },
                {}, {}, { _, _, _ -> }, null, {}, {}, {}, {}, {}, {}, {},
            )
        }

        compose.onNodeWithText("Transition thread").performClick()
        compose.onNodeWithText("Hello from conversation").assertExists()
    }
}
