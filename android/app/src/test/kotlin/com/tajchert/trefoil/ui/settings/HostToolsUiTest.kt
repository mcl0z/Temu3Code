package com.tajchert.trefoil.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.*
import com.tajchert.trefoil.ui.appLanguageOverride
import org.junit.*
import org.junit.Assert.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostToolsUiTest {
    @get:Rule val compose = createComposeRule()
    private val previous = appLanguageOverride
    private val machine = SavedEnvironment("env", "Test", "https://fixture.invalid", "fixture")
    private var state by mutableStateOf(ClientState(
        environment = machine, connection = ConnectionStatus.Connected, shellLive = true, canManageProviders = true,
    ))
    private val requests = mutableListOf<String>()
    private val runner = object : ServerToolRunner {
        @Suppress("UNCHECKED_CAST")
        override suspend fun <T> runTool(environmentId: String, tool: ServerTool<T>): T {
            requests += environmentId
            val reply: Any = if (requests.size == 1) listOf(AcpAgent("demo","Demo","1","binary","sha256")) else "1"
            return reply as T
        }
    }

    @Before fun setup() {
        appLanguageOverride = AppLanguageMode.English
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HostTools(state, SettingsActions(serverToolRunner = { runner }), SettingsSection.Registry)
                }
            }
        }
    }

    @After fun restore() { appLanguageOverride = previous }

    private fun click(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()

    @Test fun preparationRequiresExplicitConfirmation() {
        click("Search registry")
        click("Prepare agent")
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(listOf("env"), requests) }
        click("Prepare agent")
        compose.onNodeWithText("Confirm").performClick()
        compose.onNodeWithText("Prepared version 1").assertExists()
        compose.runOnIdle { assertEquals(listOf("env","env"), requests) }
    }

    @Test fun switchingMachinesDropsPendingConfirmationAndResults() {
        click("Search registry")
        click("Prepare agent")
        compose.runOnIdle { state = state.copy(environment = machine.copy(id = "other")) }
        compose.onNodeWithText("Confirm").assertDoesNotExist()
        compose.onNodeWithText("Prepare agent").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("env"), requests) }
    }

    @Test fun readOnlySearchHidesManagementActions() {
        compose.runOnIdle { state = state.copy(canManageProviders = false) }
        click("Search registry")
        compose.onNodeWithText("Demo").assertExists()
        compose.onNodeWithText("Prepare agent").assertDoesNotExist()
        compose.onNodeWithText("Uninstall managed binary").assertDoesNotExist()
    }
}
