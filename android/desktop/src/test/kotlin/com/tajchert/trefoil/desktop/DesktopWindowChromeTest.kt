package com.tajchert.trefoil.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.ui.TrefoilTheme
import com.tajchert.trefoil.ui.platform.DesktopWindowMetrics
import com.tajchert.trefoil.ui.platform.LocalDesktopWindowMetrics
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.SettingsActions
import com.tajchert.trefoil.ui.settings.SettingsScreen
import com.tajchert.trefoil.ui.shell.DesktopWindowChrome
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class DesktopWindowChromeTest {
    @Test fun frameStatsSeparateLongFramesFromUiQueueWaits() {
        assertEquals(null, summarizeFrames(emptyList(), 0L))
        assertEquals(FrameSample(16, 16, 16, 2), summarizeFrames(listOf(16L), 2L))
        val intervals = listOf(180L, 37L) + List(18) { 8L }
        assertEquals(FrameSample(8, 37, 180, 59), summarizeFrames(intervals, 59L))
    }

    @Test fun navigatingUpdatesToolbarWithoutRecomposingUnrelatedContent() {
        val chrome = mutableStateOf(DesktopWindowChrome(isWindows = true))
        val metrics = mutableStateOf(DesktopWindowMetrics())
        var layoutUpdates = 0
        var toolbarUpdates = 0
        val layout: @Composable () -> Unit = {
            val width = LocalDesktopWindowMetrics.current.widthDp
            SideEffect {
                assertEquals(metrics.value.widthDp, width)
                layoutUpdates++
            }
        }
        var contentUpdates = 0
        val toolbar: @Composable () -> Unit = {
            val canGoBack = LocalDesktopWindowChrome.current!!.canGoBack
            SideEffect {
                assertEquals(chrome.value.canGoBack, canGoBack)
                toolbarUpdates++
            }
        }
        val content: @Composable () -> Unit = { SideEffect { contentUpdates++ } }
        val scene = ImageComposeScene(width = 32, height = 32) {
            CompositionLocalProvider(
                LocalDesktopWindowChrome provides chrome.value,
                LocalDesktopWindowMetrics provides metrics.value,
            ) {
                layout()
                toolbar()
                content()
            }
        }
        try {
            scene.render().close()
            assertEquals(1, contentUpdates)
            repeat(20) {
                chrome.value = chrome.value.copy(canGoBack = !chrome.value.canGoBack)
                scene.render().close()
            }
            assertEquals(1, layoutUpdates)
            repeat(20) {
                metrics.value = metrics.value.copy(widthDp = metrics.value.widthDp + 1)
                scene.render().close()
            }
            assertEquals(21, layoutUpdates)
            assertEquals(21, toolbarUpdates)
            assertEquals(1, contentUpdates)
        } finally {
            scene.close()
        }
    }

    @Test fun wideSettingsSidebarKeepsSearchFieldCompactAndShowsSectionTabs() {
        val scene = ImageComposeScene(width = 1280, height = 840) {
            CompositionLocalProvider(
                LocalDesktopWindowChrome provides DesktopWindowChrome(isWindows = true),
                LocalDesktopWindowMetrics provides DesktopWindowMetrics(widthDp = 1280, heightDp = 840),
            ) {
                TrefoilTheme {
                    SettingsScreen(
                        state = ClientState(),
                        appearance = ClientAppearanceSettings(),
                        actions = SettingsActions(isDesktop = true),
                        onBack = {},
                    )
                }
            }
        }
        try {
            scene.render().close()
            fun collect(node: SemanticsNode, out: MutableList<SemanticsNode>) {
                out.add(node)
                node.children.forEach { collect(it, out) }
            }
            val nodes = mutableListOf<SemanticsNode>()
            scene.semanticsOwners.forEach { collect(it.unmergedRootSemanticsNode, nodes) }
            val tabs = nodes.filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab && it.boundsInRoot.height > 1f }
            assertTrue("Expected sidebar section tabs to be visible, found ${tabs.size}", tabs.size >= 3)
            val editable = nodes.firstOrNull { SemanticsProperties.EditableText in it.config }
            assertTrue("Expected settings search field to stay compact, got ${editable?.boundsInRoot}", editable != null && editable.boundsInRoot.height in 1f..64f)
        } finally {
            scene.close()
        }
    }
}
