package com.tajchert.trefoil.ui

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp")
class MotionWorkTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before fun enableAnimations() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        compose.mainClock.autoAdvance = false
    }

    private fun frame() {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    @Test fun movingOneTitleDoesNotRecomposeItsNeighbours() {
        val active = mutableStateOf(false)
        val commits = IntArray(12)
        var overlay: ThreadTitleOverlay? = null
        compose.setContent {
            ThreadTitleHost(singlePane = true) { host ->
                overlay = host
                val key = ConversationRouteKey("env", "2", null)
                val progress = remember { mutableStateOf(0.5f) }
                val links = remember { ThreadTitleLinks(host!!, key, false, progress) }
                val header = remember { ThreadTitleLinks(host!!, key, true, progress) }
                val moving = if (active.value) links else null
                CompositionLocalProvider(LocalThreadTitleLinks provides moving) {
                    Column(links.trackPage) {
                        repeat(commits.size) { i -> TitleRow(i, commits) }
                    }
                }
                CompositionLocalProvider(LocalThreadTitleLinks provides header) {
                    Box(Modifier.then(header.trackPage)) {
                        Box(Modifier.travelWithThread("env", "2").size(20.dp))
                    }
                }
            }
        }
        frame()
        commits.fill(0)
        for (show in listOf(true, false)) {
            compose.runOnUiThread { active.value = show }
            repeat(2) { frame() }
            compose.runOnIdle { assertEquals(show, overlay!!.isTransitionActive) }
        }
        assertEquals("title row recompositions", 0, commits.sum())
    }

    @Composable
    private fun TitleRow(i: Int, commits: IntArray) {
        Box(Modifier.travelWithThread("env", i.toString()).size(20.dp))
        SideEffect { commits[i]++ }
    }

    @Test fun completionMenuTracksImeHeightWithoutRecomposingResults() {
        val keyboard = mutableStateOf(0.dp)
        val ime = object : WindowInsets by WindowInsets(0, 0, 0, 0) {
            override fun getBottom(density: Density): Int = with(density) { keyboard.value.roundToPx() }
        }
        var commits = 0
        compose.setContent {
            Box(Modifier.testTag("results").composerMenuHeight(600.dp, ime).size(320.dp))
            SideEffect { commits++ }
        }
        frame()
        val before = commits
        for (bottom in listOf(0, 80, 230, 260, 380, 250, 80, 0)) {
            compose.runOnUiThread { keyboard.value = bottom.dp }
            frame()
            val expected = with(compose.density) { (450 - bottom).coerceIn(96, 250).dp.roundToPx() }
            assertEquals(expected, compose.onNodeWithTag("results").fetchSemanticsNode().size.height)
        }
        assertEquals(before, commits)
    }

    @Test fun composerPillAnimatesWithoutRecomposingTheField() {
        val active = mutableStateOf(false)
        var commits = 0
        compose.setContent {
            Box(Modifier.testTag("box").composerPillPadding(active.value, false).size(40.dp))
            SideEffect { commits++ }
        }
        fun height() = compose.onNodeWithTag("box").fetchSemanticsNode().size.height
        frame()
        val start = height()
        compose.runOnUiThread { active.value = true }
        repeat(2) { frame() }
        val initialCommits = commits
        val heights = List(20) { frame(); height() }
        assertTrue("must still animate", heights.distinct().size > 1)
        assertEquals(with(compose.density) { 8.dp.roundToPx() }, heights.last() - start)
        assertEquals("composer animation recompositions", 0, commits - initialCommits)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun sharedSpinnerKeepsSizeAndTintLocalAndMovesWithItsClock() {
        val phase = mutableStateOf(0f)
        compose.setContent {
            TrefoilTheme {
                val shared = remember { SharedSpinnerPhase(phase) }
                CompositionLocalProvider(LocalSharedWorkingSpinnerAngle provides shared) {
                    Column(Modifier.background(Color.Black)) {
                        WorkingSpinner(Modifier.testTag("small"), 24.dp, Color.Red)
                        WorkingSpinner(Modifier.testTag("large"), 48.dp, Color.Green)
                        WorkingSpinner(Modifier.testTag("still"), 24.dp, Color.Red, animated = false)
                    }
                }
            }
        }
        frame()
        fun mask(tag: String): List<Boolean> {
            val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            return List(pixels.width * pixels.height) {
                val color = pixels[it % pixels.width, it / pixels.width]
                if (tag == "large") color.green > 0.5f else color.red > 0.5f
            }
        }
        val start = mask("still")
        assertTrue(start.any { it })
        assertEquals(start, mask("small"))
        compose.runOnUiThread { phase.value = 3.1f }
        repeat(2) { frame() }
        val small = mask("small")
        val large = mask("large")
        assertTrue(start != small)
        assertEquals(start, mask("still"))
        assertTrue(large.count { it }.toFloat() / small.count { it } in 3.5f..4.5f)
    }

    @Test fun appendedCodeKeepsOneParagraphThroughoutTheFade() {
        val initial = "val value = "
        val appended = initial + "listOf(1, 2, 3, 4, 5, 6, 7, 8)"
        val code = mutableStateOf(initial)
        compose.setContent {
            TrefoilTheme {
                CodeBlockBody(
                    code.value, "kt", computeCodeCollapsePlan(code.value), expanded = true, onToggleExpanded = {},
                    wrapLines = true, highlightEnabled = false, trackTail = true, tailFadeActive = true,
                )
            }
        }
        frame()
        compose.runOnUiThread {
            code.value = appended
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        repeat(2) { frame() }
        val layouts = List(12) {
            frame()
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(appended).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult]
                .action!!.invoke(results)
            results.single().multiParagraph
        }
        assertEquals("text layouts for a single append", 1, layouts.distinct().size)
    }
}
