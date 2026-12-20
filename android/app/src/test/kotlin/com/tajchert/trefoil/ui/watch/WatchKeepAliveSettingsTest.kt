package com.tajchert.trefoil.ui.watch

import androidx.compose.runtime.CompositionLocalProvider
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
import com.tajchert.trefoil.watch.WatchDisplayMode
import com.tajchert.trefoil.watch.resolveWatchHighRefreshSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

        rule.onNodeWithText("No background").assertDoesNotExist()
        rule.onNodeWithText("Background keep-alive").assertDoesNotExist()
        rule.onNodeWithText("Agent alerts").assertDoesNotExist()
    }

    @Test
    fun togglingNoBackgroundModeUpdatesStateAndHidesBatteryOptimization() {
        val noBackground = mutableStateOf(false)
        val keepConnected = mutableStateOf(true)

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
                    onKeepConnectedChange = {
                        keepConnected.value = it
                        if (it) noBackground.value = false
                    },
                    noBackgroundMode = noBackground.value,
                    onNoBackgroundModeChange = {
                        noBackground.value = it
                        if (it) keepConnected.value = false
                    },
                    ignoringBatteryOptimizations = false,
                    onOpenBatteryOptimizationSettings = {},
                )
            }
        }

        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("No background"))
        val toggle = rule.onNodeWithText("No background")
        toggle.assertIsDisplayed()
        toggle.assertIsOff()
        rule.onNodeWithText("Off · Stays briefly after leaving").assertIsDisplayed()

        toggle.performClick()
        rule.waitForIdle()
        assertTrue(noBackground.value)
        assertFalse(keepConnected.value)
        toggle.assertIsOn()
        rule.onNodeWithText("Disconnect & exit immediately on sleep").assertIsDisplayed()
        rule.onNodeWithText("Ignore battery limits").assertDoesNotExist()
    }

    @Test
    fun highRefreshToggleShowsOnlyOnHighRefreshDisplays() {
        val highRefreshEnabled = mutableStateOf(true)
        val maxHz = mutableStateOf(60f)

        rule.setContent {
            CompositionLocalProvider(LocalWatchEnv provides WatchEnv(isRound = true, isWatchHardware = true, maxRefreshRateHz = maxHz.value)) {
                TrefoilTheme(darkTheme = true) {
                    WatchMachinesScreen(
                        state = ClientState(),
                        savedEnvironments = listOf(sampleEnv),
                        onBack = {},
                        onConnect = {},
                        onPair = { _, _, _ -> },
                        onOpenSsh = {},
                        onSwitchToStandardUi = {},
                        watchHighRefreshRate = highRefreshEnabled.value,
                        onWatchHighRefreshRateChange = { highRefreshEnabled.value = it },
                    )
                }
            }
        }

        rule.onNodeWithText("High refresh · 120Hz").assertDoesNotExist()

        rule.runOnIdle { maxHz.value = 120f }
        rule.waitForIdle()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("High refresh · 120Hz"))
        val toggle = rule.onNodeWithText("High refresh · 120Hz")
        toggle.assertIsDisplayed()
        toggle.assertIsOn()

        toggle.performClick()
        rule.waitForIdle()
        assertFalse(highRefreshEnabled.value)
        toggle.assertIsOff()
        rule.onNodeWithText("Capped at 60Hz to save extra battery").assertIsDisplayed()
    }

    @Test
    fun resolveWatchHighRefreshSpecSelectsSameResolutionHighestMode() {
        val current = WatchDisplayMode(modeId = 1, physicalWidth = 466, physicalHeight = 466, refreshRate = 60f, alternativeRefreshRates = listOf(90f, 120f))
        val modes = listOf(
            current,
            WatchDisplayMode(modeId = 2, physicalWidth = 466, physicalHeight = 466, refreshRate = 90f),
            WatchDisplayMode(modeId = 3, physicalWidth = 466, physicalHeight = 466, refreshRate = 120f),
            // Different resolution must be ignored even if refresh rate is higher.
            WatchDisplayMode(modeId = 4, physicalWidth = 360, physicalHeight = 360, refreshRate = 144f),
        )
        val spec = resolveWatchHighRefreshSpec(modes, current)
        assertTrue(spec.supported)
        assertEquals(120f, spec.maxRefreshRateHz, 0.01f)
        assertEquals(3, spec.preferredModeId)
        assertEquals(120f, spec.preferredRefreshRateHz, 0.01f)
        assertEquals(1, spec.standardModeId)
        assertEquals(60f, spec.standardRefreshRateHz, 0.01f)

        val nonSeamlessCurrent = WatchDisplayMode(modeId = 1, physicalWidth = 466, physicalHeight = 466, refreshRate = 60f)
        val nonSeamlessSpec = resolveWatchHighRefreshSpec(
            listOf(
                nonSeamlessCurrent,
                WatchDisplayMode(modeId = 2, physicalWidth = 466, physicalHeight = 466, refreshRate = 120f),
            ),
            nonSeamlessCurrent,
        )
        assertTrue(nonSeamlessSpec.supported)
        assertEquals(0, nonSeamlessSpec.preferredModeId)
        assertEquals(120f, nonSeamlessSpec.preferredRefreshRateHz, 0.01f)

        val standardOnly = resolveWatchHighRefreshSpec(
            listOf(WatchDisplayMode(modeId = 1, physicalWidth = 450, physicalHeight = 450, refreshRate = 60f)),
            WatchDisplayMode(modeId = 1, physicalWidth = 450, physicalHeight = 450, refreshRate = 60f),
        )
        assertFalse(standardOnly.supported)
        assertEquals(0, standardOnly.preferredModeId)
    }
}
