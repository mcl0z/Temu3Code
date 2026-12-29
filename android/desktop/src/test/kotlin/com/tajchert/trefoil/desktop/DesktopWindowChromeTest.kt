package com.tajchert.trefoil.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import com.tajchert.trefoil.ui.platform.DesktopWindowMetrics
import com.tajchert.trefoil.ui.platform.LocalDesktopWindowMetrics
import com.tajchert.trefoil.ui.shell.DesktopWindowChrome
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import org.junit.Assert.assertEquals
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
}
