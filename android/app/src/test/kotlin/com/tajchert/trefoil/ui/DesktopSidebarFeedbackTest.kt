package com.tajchert.trefoil.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.ui.shell.DesktopWindowChrome
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DesktopSidebarFeedbackTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val thread = ThreadSummary("t", "p", "Desktop hover fixture", "completed")
    private val state = ClientState(
        environment = SavedEnvironment("env", "Desktop", "https://example.test", "fixture"),
        connection = ConnectionStatus.Connected,
        canWrite = true,
        canWriteThreads = true,
        threadActionsConfigured = true,
        projects = listOf(Project("p", "Project")),
        threads = listOf(thread),
    )
    private var rowCompositions = 0
    private var selected by mutableStateOf(false)

    private fun showRow() {
        compose.setContent {
            TrefoilTheme {
                CompositionLocalProvider(
                    LocalDesktopWindowChrome provides DesktopWindowChrome(isWindows = true),
                    LocalRecompositionProbe provides { if (it == "ThreadRow") rowCompositions++ },
                ) {
                    Box(Modifier.width(360.dp).background(Tf.colors.bg)) {
                        ThreadRow(
                            state = state, thread = thread, project = state.projects.single(),
                            now = 1_700_000_000_000L, selected = selected, tabletChrome = true,
                            onAction = { _, _, _ -> },
                            select = { selected = true },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun firstHoverFadesInAndOutWithoutRecomposingTheRow() {
        showRow()
        val row = compose.onNode(hasText(thread.title) and hasClickAction())
        fun background() = row.captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }
        val resting = background()
        val before = rowCompositions
        compose.mainClock.autoAdvance = false
        row.performMouseInput { enter(center) }
        compose.mainClock.advanceTimeBy(64)
        val midFade = background()
        compose.mainClock.advanceTimeBy(144)
        val hovered = background()
        assertNotEquals(resting, midFade)
        assertNotEquals(midFade, hovered)
        // Android defers mouse-exit dispatch to a posted event. Let that event and
        // the resulting fade finish before taking the final pixel sample.
        compose.mainClock.autoAdvance = true
        row.performMouseInput { exit(center) }
        compose.waitForIdle()
        assertEquals(resting, background())
        assertEquals(before, rowCompositions)
    }

    @Test fun desktopClickSelectsAndDismissesTheHoverCard() {
        showRow()
        val row = compose.onNode(hasText(thread.title) and hasClickAction())
        row.performMouseInput { enter(center) }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("thread-hover-card").assertExists()
        row.performMouseInput { click() }
        row.assertIsSelected()
        compose.onNodeWithTag("thread-hover-card").assertDoesNotExist()
    }

    @Test fun desktopSecondaryClickKeepsTheThreadMenu() {
        showRow()
        compose.onNodeWithText(thread.title).performMouseInput { rightClick() }
        compose.onNodeWithText(l10n("Copy thread ID", "复制对话 ID")).assertExists()
    }
}
