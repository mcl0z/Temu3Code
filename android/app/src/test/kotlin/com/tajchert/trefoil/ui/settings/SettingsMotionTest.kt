package com.tajchert.trefoil.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.sharedTitle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.ui.LocalHostAnimationsPaused
import com.tajchert.trefoil.ui.appLanguageOverride
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h780dp")
class SettingsMotionTest {
    @get:Rule val compose = createComposeRule()
    private val previous = appLanguageOverride

    @After fun restoreLanguage() { appLanguageOverride = previous }

    private fun showSettings(paused: Boolean) {
        appLanguageOverride = AppLanguageMode.English
        compose.setContent {
            CompositionLocalProvider(LocalHostAnimationsPaused provides paused) {
                MaterialTheme {
                    SettingsScreen(ClientState(), ClientAppearanceSettings(), SettingsActions(), onBack = {})
                }
            }
        }
    }

    @Test fun shortTitleStartsAtLeadingEdgeWithoutTrailingRowSpace() {
        compose.setContent {
            SharedTransitionLayout {
                AnimatedContent(targetState = false, label = "title-test") { detail ->
                    Row(Modifier.width(300.dp).testTag("row")) {
                        Text(if (detail) "Detail" else "ABC", Modifier.weight(1f)
                            .sharedTitle(this@SharedTransitionLayout, this@AnimatedContent, "test")
                            .testTag("line"))
                    }
                }
            }
        }
        val row = compose.onNodeWithTag("row").fetchSemanticsNode().boundsInRoot
        val line = compose.onNodeWithTag("line").fetchSemanticsNode().boundsInRoot
        assertEquals(row.left, line.left, 1f)
        org.junit.Assert.assertTrue(line.width in 1f..(row.width / 2f))
    }

    @Test fun backRestoresTheScrolledRow() {
        showSettings(false)
        val menu = compose.onNode(hasScrollToIndexAction())
        menu.performScrollToIndex(4)
        val row = compose.onNodeWithText("Resource history")
        row.performScrollTo()
        val top = row.getUnclippedBoundsInRoot().top.value
        row.performClick()
        compose.onNodeWithText("Connect to a machine first.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        row.assertIsDisplayed()
        assertEquals(top, row.getUnclippedBoundsInRoot().top.value, 1f)
    }

    @Test fun pausedMotionHasNoOutgoingMenu() {
        showSettings(true)
        compose.onNodeWithText("General").assertIsDisplayed()
        val start = compose.mainClock.currentTime
        compose.onNodeWithText("General").performClick()
        compose.waitForIdle()
        val elapsed = compose.mainClock.currentTime - start
        compose.onNodeWithText("Theme & backdrop").assertDoesNotExist()
        org.junit.Assert.assertTrue("Paused navigation took $elapsed ms", elapsed < 300)
        compose.onNodeWithText("Interface language").assertExists()
    }
}
