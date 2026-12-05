package com.tajchert.trefoil.ui

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
        assertNotEquals(EnterTransition.None, threadPush.targetContentEnter)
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
