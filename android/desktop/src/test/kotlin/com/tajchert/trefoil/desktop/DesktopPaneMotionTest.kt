package com.tajchert.trefoil.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.LocalHostAnimationsPaused
import com.tajchert.trefoil.ui.TrefoilTheme
import com.tajchert.trefoil.ui.adaptive.TfTwoPane
import com.tajchert.trefoil.ui.adaptive.TwoPaneState
import com.tajchert.trefoil.ui.adaptive.WindowSpec
import com.tajchert.trefoil.ui.adaptive.resolvePanes
import com.tajchert.trefoil.ui.adaptive.shellPolicy
import com.tajchert.trefoil.ui.recedingPage
import com.tajchert.trefoil.ui.shell.DesktopWindowChrome
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import com.tajchert.trefoil.ui.shell.ShellPanes
import com.tajchert.trefoil.ui.shell.ThreadContextSidebarWidth
import com.tajchert.trefoil.ui.watch.ConversationChromeScaffold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class DesktopPaneMotionTest {
    private val frameStepNs = 16_000_000L

    @Test
    fun twoPaneCollapseAndExpandKeepEndMeasurementsBounded() {
        val state = TwoPaneState(startWidth = 300.dp, collapsed = false)
        var endMeasureCount = 0
        val endWidths = mutableListOf<Int>()
        val endLeftPositions = mutableListOf<Float>()
        val scene = ImageComposeScene(width = 1200, height = 800, density = Density(1f)) {
            CompositionLocalProvider(
                LocalDesktopWindowChrome provides DesktopWindowChrome(isWindows = true),
                LocalHostAnimationsPaused provides false,
            ) {
                TrefoilTheme {
                    TfTwoPane(
                        state = state,
                        defaultStartWidth = 300.dp,
                        start = { Box(Modifier.fillMaxSize()) },
                        end = {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .layout { measurable, constraints ->
                                        endMeasureCount++
                                        endWidths += constraints.maxWidth
                                        val placeable = measurable.measure(constraints)
                                        layout(placeable.width, placeable.height) {
                                            placeable.placeRelative(0, 0)
                                        }
                                    }
                                    .onGloballyPositioned { coords ->
                                        endLeftPositions += coords.positionInRoot().x
                                    },
                            )
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        var nowNs = 1_000_000_000L
        fun frame() {
            nowNs += frameStepNs
            Snapshot.sendApplyNotifications()
            scene.render(nowNs).close()
        }
        try {
            repeat(3) { frame() }
            assertEquals(900, endWidths.last())
            assertEquals(300f, endLeftPositions.last(), 0.5f)

            // Collapse: 300 -> 0
            endMeasureCount = 0
            endWidths.clear()
            endLeftPositions.clear()
            state.collapsed = true
            repeat(25) { frame() }
            val collapseDistinct = endLeftPositions.map { it.toInt() }.distinct()
            assertTrue("Expected intermediate collapse frames, got $collapseDistinct", collapseDistinct.size >= 3)
            assertTrue("Expected end pane to move left to 0 during collapse, got ${endLeftPositions.first()} -> ${endLeftPositions.last()}", endLeftPositions.first() > endLeftPositions.last())
            assertEquals(0f, endLeftPositions.last(), 0.5f)
            assertEquals(1200, endWidths.last())
            assertTrue("Expected end pane measured <= 3 times during collapse, got $endMeasureCount (frames=${collapseDistinct.size})", endMeasureCount <= 3)

            // Expand: 0 -> 300
            endMeasureCount = 0
            endWidths.clear()
            endLeftPositions.clear()
            state.collapsed = false
            repeat(25) { frame() }
            val expandDistinct = endLeftPositions.map { it.toInt() }.distinct()
            assertTrue("Expected intermediate expand frames, got $expandDistinct", expandDistinct.size >= 3)
            assertTrue("Expected end pane to move right to 300 during expand, got ${endLeftPositions.first()} -> ${endLeftPositions.last()}", endLeftPositions.first() < endLeftPositions.last())
            assertEquals(300f, endLeftPositions.last(), 0.5f)
            assertEquals(900, endWidths.last())
            assertTrue("Expected end pane measured <= 3 times during expand, got $endMeasureCount (frames=${expandDistinct.size})", endMeasureCount <= 3)
        } finally {
            scene.close()
        }
    }

    @Test
    fun shellPanesRightPanelOpenAndCloseDoNotRemeasureMainEveryFrame() {
        val windowWidth = 1280f
        val windowHeight = 800f
        val policy = shellPolicy(WindowSpec(windowWidth, windowHeight)).copy(rail = false)
        val listState = TwoPaneState(startWidth = policy.defaultListWidth.dp, collapsed = false)
        val sidePanelOpen = mutableStateOf(false)
        var detailMeasureCount = 0
        var panelMeasureCount = 0
        val detailWidths = mutableListOf<Int>()
        val panelLeftPositions = mutableListOf<Float>()
        val scene = ImageComposeScene(width = windowWidth.toInt(), height = windowHeight.toInt(), density = Density(1f)) {
            CompositionLocalProvider(
                LocalDesktopWindowChrome provides DesktopWindowChrome(isWindows = true),
                LocalHostAnimationsPaused provides false,
            ) {
                TrefoilTheme {
                    val panes = resolvePanes(policy, listState.startWidth.value, listState.collapsed, sidePanelOpen.value)
                    ShellPanes(
                        policy = policy,
                        panes = panes,
                        listState = listState,
                        banner = {},
                        list = { Box(Modifier.fillMaxSize()) },
                        detail = {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .layout { measurable, constraints ->
                                        detailMeasureCount++
                                        detailWidths += constraints.maxWidth
                                        val placeable = measurable.measure(constraints)
                                        layout(placeable.width, placeable.height) {
                                            placeable.placeRelative(0, 0)
                                        }
                                    },
                            )
                        },
                        sidePanel = if (sidePanelOpen.value) {
                            {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .layout { measurable, constraints ->
                                            panelMeasureCount++
                                            val placeable = measurable.measure(constraints)
                                            layout(placeable.width, placeable.height) {
                                                placeable.placeRelative(0, 0)
                                            }
                                        }
                                        .onGloballyPositioned { coords ->
                                            panelLeftPositions += coords.positionInRoot().x
                                        },
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        }
        var nowNs = 1_000_000_000L
        fun frame() {
            nowNs += frameStepNs
            Snapshot.sendApplyNotifications()
            scene.render(nowNs).close()
        }
        try {
            repeat(3) { frame() }
            val closedDetailWidth = detailWidths.last()
            assertEquals(windowWidth.toInt() - policy.defaultListWidth.toInt(), closedDetailWidth)

            // Open right side panel
            detailMeasureCount = 0
            panelMeasureCount = 0
            detailWidths.clear()
            panelLeftPositions.clear()
            sidePanelOpen.value = true
            repeat(45) { frame() }
            val openDistinct = panelLeftPositions.map { it.toInt() }.distinct()
            assertTrue("Expected intermediate panel open positions, got $openDistinct", openDistinct.size >= 3)
            assertTrue("Expected panel to slide in from trailing edge, got ${panelLeftPositions.first()} -> ${panelLeftPositions.last()}", panelLeftPositions.first() > panelLeftPositions.last())
            val openDetailWidth = detailWidths.last()
            assertTrue("Expected detail width to shrink after panel settles: $closedDetailWidth -> $openDetailWidth", openDetailWidth < closedDetailWidth)
            assertTrue("Expected detail measured <= 3 times during panel open, got $detailMeasureCount (frames=${openDistinct.size})", detailMeasureCount <= 3)
            assertTrue("Expected panel measured <= 2 times during panel open, got $panelMeasureCount", panelMeasureCount <= 2)

            // Close right side panel
            detailMeasureCount = 0
            panelMeasureCount = 0
            detailWidths.clear()
            panelLeftPositions.clear()
            sidePanelOpen.value = false
            repeat(30) { frame() }
            val closeDistinct = panelLeftPositions.map { it.toInt() }.distinct()
            assertTrue("Expected intermediate panel close positions, got $closeDistinct", closeDistinct.size >= 3)
            assertTrue("Expected panel to slide out toward trailing edge, got ${panelLeftPositions.first()} -> ${panelLeftPositions.last()}", panelLeftPositions.first() < panelLeftPositions.last())
            assertEquals(closedDetailWidth, detailWidths.last())
            assertTrue("Expected detail measured <= 3 times during panel close, got $detailMeasureCount (frames=${closeDistinct.size})", detailMeasureCount <= 3)
        } finally {
            scene.close()
        }
    }

    @Test
    fun contextSidebarMovesWithoutReflowingTheTimelineAtIntermediateWidths() {
        val open = mutableStateOf(false)
        val widths = mutableListOf<Int>()
        val positions = mutableListOf<Float>()
        val scene = ImageComposeScene(width = 1200, height = 800, density = Density(1f)) {
            TrefoilTheme {
                ConversationChromeScaffold(
                    watchChrome = null, title = "Fixture", working = false, startingLabel = null,
                    forceShowBottomDock = false, phoneHeader = {}, bottomDock = { _, _ -> },
                    timeline = { modifier ->
                        Box(modifier.onGloballyPositioned { widths += it.size.width })
                    },
                    trailingSidebar = if (open.value) ({
                        Box(Modifier.fillMaxSize().onGloballyPositioned { positions += it.positionInRoot().x })
                    }) else null,
                )
            }
        }
        var time = 0L
        fun frames(count: Int) = repeat(count) {
            Snapshot.sendApplyNotifications()
            time += frameStepNs
            scene.render(time).close()
        }
        try {
            frames(2)
            open.value = true
            frames(55)
            val narrowed = 1200 - ThreadContextSidebarWidth.value.toInt()
            assertEquals(narrowed, widths.last())
            assertTrue("Sidebar should slide in", positions.distinct().size > 2)
            open.value = false
            frames(4)
            open.value = true
            frames(4)
            open.value = false
            frames(55)
            assertEquals(1200, widths.last())
            assertEquals(setOf(1200, narrowed), widths.toSet())
        } finally {
            scene.close()
        }
    }

    @Test
    fun recedingPageScalesAndRestoresWithoutErrors() {
        val progress = mutableFloatStateOf(0f)
        val scene = ImageComposeScene(width = 400, height = 400, density = Density(1f)) {
            Box(
                Modifier
                    .size(200.dp)
                    .recedingPage { progress.floatValue }
                    .testTag("receding"),
            )
        }
        var nowNs = 1_000_000_000L
        fun frame(p: Float): Float {
            progress.floatValue = p
            nowNs += frameStepNs
            Snapshot.sendApplyNotifications()
            scene.render(nowNs).close()
            return scene.semanticsOwners
                .flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
                .first { it.config.getOrNull(SemanticsProperties.TestTag) == "receding" }
                .boundsInRoot.height
        }
        try {
            val resting = frame(0f)
            assertEquals(200f, resting, 0.5f)
            val tiny = frame(0.0005f)
            assertTrue("Expected tiny progress to stay near resting size, got $tiny", tiny in 199f..200.5f)
            val mid = frame(0.5f)
            assertTrue("Expected recessed page height < resting: $mid vs $resting", mid < resting)
            val full = frame(1f)
            assertTrue("Expected full recessed height < mid: $full vs $mid", full < mid)
            assertEquals(resting, frame(0f), 0.5f)
        } finally {
            scene.close()
        }
    }
}
