package com.tajchert.trefoil.ui.watch

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.ui.TrefoilTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WatchKeepAliveSettingsTest {
    @get:Rule val rule = createComposeRule()

    private val sampleEnv = SavedEnvironment(
        id = "env-1",
        name = "Studio Mac",
        baseUrl = "https://studio.example",
        accessToken = "token",
    )

    @Test
    fun togglingKeepAliveShowsLiveStatusAndBatteryOptimizationAction() {
        val keepConnected = mutableStateOf(false)
        val keepAliveActive = mutableStateOf(false)
        val batteryUnrestricted = mutableStateOf(false)
        var batterySettingsClicks = 0

        rule.setContent {
            TrefoilTheme(darkTheme = true) {
                WatchMachinesScreen(
                    state = ClientState(),
                    savedEnvironments = listOf(sampleEnv),
                    onBack = {},
                    onConnect = {},
                    onPair = { _, _, _ -> },
                    onOpenSsh = {},
                    onSwitchToStandardUi = {},
                    keepConnected = keepConnected.value,
                    keepAliveActive = keepAliveActive.value,
                    onKeepConnectedChange = { keepConnected.value = it },
                    agentNotifications = true,
                    onAgentNotificationsChange = {},
                    ignoringBatteryOptimizations = batteryUnrestricted.value,
                    onOpenBatteryOptimizationSettings = { batterySettingsClicks++ },
                )
            }
        }

        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Background keep-alive"))
        val toggle = rule.onNodeWithText("Background keep-alive")
        toggle.assertIsDisplayed()
        toggle.assertIsOff()
        rule.onNodeWithText("Off · May disconnect in background").assertIsDisplayed()
        rule.onNodeWithText("Ignore battery limits").assertDoesNotExist()

        toggle.performClick()
        rule.waitForIdle()
        assertTrue(keepConnected.value)
        toggle.assertIsOn()
        rule.onNodeWithText("Enabled · Starts when connected").assertIsDisplayed()

        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Ignore battery limits"))
        val batteryButton = rule.onNodeWithText("Ignore battery limits")
        batteryButton.assertIsDisplayed()
        batteryButton.performClick()
        assertEquals(1, batterySettingsClicks)

        rule.runOnIdle {
            keepAliveActive.value = true
            batteryUnrestricted.value = true
        }
        rule.waitForIdle()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Active · Keeping connection open"))
        rule.onNodeWithText("Active · Keeping connection open").assertIsDisplayed()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Battery unrestricted"))
        rule.onNodeWithText("Battery unrestricted").assertIsDisplayed()
    }

    @Test
    fun hidesBackgroundSectionWhenCallbacksAreOmitted() {
        rule.setContent {
            TrefoilTheme(darkTheme = true) {
                WatchMachinesScreen(
                    state = ClientState(),
                    savedEnvironments = listOf(sampleEnv),
                    onBack = {},
                    onConnect = {},
                    onPair = { _, _, _ -> },
                    onOpenSsh = {},
                    onSwitchToStandardUi = {},
                )
            }
        }

        rule.onNodeWithText("Background keep-alive").assertDoesNotExist()
        rule.onNodeWithText("Agent alerts").assertDoesNotExist()
    }
}
