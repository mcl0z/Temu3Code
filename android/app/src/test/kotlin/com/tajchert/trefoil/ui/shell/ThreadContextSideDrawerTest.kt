package com.tajchert.trefoil.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ContextWindowUsage
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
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
class ThreadContextSideDrawerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val env = SavedEnvironment("env1", "Mac Studio", "https://fixture.invalid", "env1")
    private val project = Project("p1", "Temu3Code", path = "/Users/mcl/Temu3Code")
    private val thread = ThreadSummary("t1", "p1", "Sidebar Drawer", branch = "main")
    private val state = ClientState(
        environment = env,
        connection = ConnectionStatus.Connected,
        canRead = true,
        canWrite = true,
        projects = listOf(project),
        threads = listOf(thread),
        selectedThreadId = "t1",
        contextWindow = ContextWindowUsage(usedTokens = 128_000L, maxTokens = 1_000_000L, usedPercentage = 12.8f),
    )

    @Test
    fun swipeRightToLeftOpensTwoThirdsDrawerAndScrimTapClosesIt() {
        compose.setContent {
            val drawerState = rememberThreadContextDrawerState()
            ThreadContextSideDrawerHost(
                enabled = true,
                resetKey = "env1:t1",
                drawerState = drawerState,
                state = state,
                thread = thread,
                project = project,
                backParent = null,
                threadServers = emptyList(),
                actions = ThreadContextSidebarActions(),
            ) {
                Box(Modifier.fillMaxSize().testTag("conversation-body")) {
                    Text("Hello chat body")
                }
            }
        }

        // Unmounted at rest for zero idle overhead.
        compose.onNodeWithTag("thread-context-drawer").assertDoesNotExist()

        // A fast short swipe held still before release must settle by distance, not stale speed.
        compose.onNodeWithTag("conversation-body").performTouchInput {
            down(center)
            moveBy(Offset(-width * 0.06f, 0f), delayMillis = 12)
            moveBy(Offset(-width * 0.06f, 0f), delayMillis = 12)
            advanceEventTime(300)
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithTag("thread-context-drawer").assertDoesNotExist()

        val body = compose.onNodeWithTag("conversation-body")
        val resting = body.fetchSemanticsNode().boundsInRoot
        // Swipe right-to-left over the conversation body.
        compose.onNodeWithTag("conversation-body").performTouchInput {
            swipeLeft(startX = right - 40f, endX = left + 40f, durationMillis = 180L)
        }
        compose.waitForIdle()

        // Drawer is open, covers ~2/3 of the 400dp viewport (~266.7dp), and renders desktop sidebar content.
        compose.onNodeWithTag("thread-context-drawer").assertExists()
        compose.onNodeWithText("Mac Studio").assertExists()
        compose.onNodeWithText("Temu3Code").assertExists()
        val bounds = compose.onNodeWithTag("thread-context-drawer").getUnclippedBoundsInRoot()
        val widthDp = bounds.right.value - bounds.left.value
        assertTrue("Drawer width should be ~2/3 of 400dp (actual=$widthDp)", widthDp in 255f..278f)
        assertTrue("Drawer should sit anchored to trailing edge (right=${bounds.right.value})", kotlin.math.abs(bounds.right.value - 400f) < 4f)

        val recessed = body.fetchSemanticsNode().boundsInRoot
        assertTrue("Conversation should recede below the drawer", recessed.top > resting.top && recessed.height < resting.height)

        // Tapping the exposed leading ~1/3 scrim area (x = 40px < 133px) closes and unmounts the drawer.
        compose.onNodeWithTag("thread-context-drawer-scrim").performTouchInput {
            click(Offset(40f, centerY))
        }
        compose.waitForIdle()
        compose.onNodeWithTag("thread-context-drawer").assertDoesNotExist()
        org.junit.Assert.assertEquals(resting, body.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun interruptedSpringYieldsImmediatelyToFingerAndCannotOverwriteRelease() {
        val drawer = ThreadContextDrawerState()
        lateinit var scope: CoroutineScope
        compose.setContent { scope = androidx.compose.runtime.rememberCoroutineScope() }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { scope.launch { drawer.open(animationsOff = false) } }
        compose.mainClock.advanceTimeBy(64)
        var held = 0f
        compose.runOnUiThread {
            val partial = drawer.progress
            assertTrue("Expected an intermediate frame, got $partial", partial > 0f && partial < 1f)
            drawer.dragBy(-partial / 2f)
            held = partial / 2f
            assertEquals(held, drawer.progress, 0.0001f)
            repeat(120) { drawer.dragBy(0.001f); drawer.dragBy(-0.001f) }
            assertTrue(drawer.isDragging)
        }
        compose.mainClock.advanceTimeBy(600)
        compose.runOnUiThread {
            assertEquals(held, drawer.progress, 0.0001f)
            scope.launch { drawer.settle(true, 1200f, 300f, 360f, false) }
        }
        compose.mainClock.advanceTimeBy(700)
        compose.runOnUiThread {
            assertEquals(0f, drawer.progress, 0f)
            assertFalse(drawer.isVisible)
            assertFalse(drawer.isDragging)
        }
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun horizontalScrollableCodeBlockWinsGestureWithoutOpeningDrawer() {
        compose.setContent {
            val drawerState = rememberThreadContextDrawerState()
            ThreadContextSideDrawerHost(
                enabled = true,
                resetKey = "env1:t1",
                drawerState = drawerState,
                state = state,
                thread = thread,
                project = project,
                backParent = null,
                threadServers = emptyList(),
                actions = ThreadContextSidebarActions(),
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .horizontalScroll(rememberScrollState())
                            .testTag("wide-code-block"),
                    ) {
                        Box(Modifier.width(1200.dp).height(120.dp)) {
                            Text("fun veryLongHorizontalCodeLine() = 42")
                        }
                    }
                }
            }
        }

        // Swiping left on a horizontally scrollable code block scrolls the code block and must NOT open the drawer.
        compose.onNodeWithTag("wide-code-block").performTouchInput {
            swipeLeft(startX = right - 40f, endX = left + 60f, durationMillis = 180L)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("thread-context-drawer").assertDoesNotExist()
    }
}
