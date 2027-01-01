package com.tajchert.trefoil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimelineFadeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun followingTheLastLineDisablesTheFadeAndScrollingBackRestoresIt() {
        val canScrollForward = mutableStateOf(true)
        compose.setContent {
            Box(Modifier.testTag("timeline").background(Color.Blue)) {
                Box(Modifier.size(40.dp, 100.dp).timelineBottomFade(Color.Transparent) {
                    canScrollForward.value
                }.background(Color.Red))
            }
        }
        fun bottomPixel(): Color {
            val pixels = compose.onNodeWithTag("timeline").captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height - 1]
        }
        assertTrue(bottomPixel().blue > .9f)
        compose.runOnIdle { canScrollForward.value = false }
        assertTrue(bottomPixel().red > .98f)
        compose.runOnIdle { canScrollForward.value = true }
        assertTrue(bottomPixel().blue > .9f)
    }

    @Test fun solidStripMatchesWallpaperMaskWithoutCoveringTheRestOfTheTimeline() {
        compose.setContent {
            Row(Modifier.testTag("fades").background(Color.Blue)) {
                for (background in listOf(Color.Blue, Color.Transparent)) {
                    Box(Modifier.size(40.dp, 100.dp).timelineBottomFade(background).background(Color.Red))
                }
            }
        }
        val pixels = compose.onNodeWithTag("fades").captureToImage().toPixelMap()
        val solid = pixels.width / 4
        val wallpaper = 3 * solid
        assertTrue(pixels[solid, pixels.height * 4 / 5].red > .98f)
        assertTrue(pixels[solid, pixels.height - 1].blue > .9f)
        for (y in 0 until pixels.height) {
            val a = pixels[solid, y]
            val b = pixels[wallpaper, y]
            assertEquals("red at $y", a.red, b.red, .02f)
            assertEquals("blue at $y", a.blue, b.blue, .02f)
        }
    }
}
