package com.tajchert.trefoil.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.DatabaseSpace
import com.tajchert.trefoil.ui.appLanguageOverride
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServerPreferencesUiTest {
    @get:Rule val compose = createComposeRule()
    private val previousLanguage = appLanguageOverride
    private val machine = SavedEnvironment("env", "Test", "https://fixture.invalid", "fixture")
    private var state by mutableStateOf(ClientState(
        environment = machine, connection = ConnectionStatus.Connected, shellLive = true,
        canWriteSettings = true, storageCleanupRunSupported = true,
        serverSettings = ServerSettingsState(reportedKeys = setOf(
            "worktreeSubmodules", "responseStreamingMode", "idleCompaction",
            "sourceControlWritingStyle", "backgroundActivity", "autoUpdateProviders", "requireConnectDeviceApproval",
        )),
    ))

    @Before fun setEnglish() { appLanguageOverride = AppLanguageMode.English }
    @After fun restoreLanguage() { appLanguageOverride = previousLanguage }

    @Test fun gitAndConversationControlsSendOnlyTheFieldChanged() {
        val writes = mutableListOf<Map<String, Any?>>()
        val actions = SettingsActions(onUpdateServerSettings = { writes += it })
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ConversationPolicySettings(state, actions)
                    GitPreferences(state, actions, state.canWriteSettings)
                }
            }
        }
        for (label in listOf("Never", "Top level", "Conventional")) {
            compose.onNodeWithText(label).performScrollTo().performClick()
        }
        compose.runOnIdle {
            assertEquals(listOf(
                mapOf("idleCompaction" to "off"),
                mapOf("worktreeSubmodules" to "top-level"),
                mapOf("sourceControlWritingStyle" to mapOf("mode" to "conventional_commits")),
            ), writes)
            state = state.copy(canWriteSettings = false)
        }
        compose.onNodeWithText("At end of turn").assertIsNotEnabled()
        compose.onNodeWithText("Recursive").assertIsNotEnabled()
    }

    @Test fun settingsWriteDoesNotGrantProviderOrAccessPermissions() {
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) { BackgroundSettings(state, SettingsActions()) }
            }
        }
        compose.onNodeWithText("Battery saver").assertIsEnabled()
        compose.onNodeWithText("Auto-update providers").assertIsNotEnabled()
        compose.onNodeWithText("Approve new T3 Connect devices").assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(canWriteSettings = false, canManageProviders = true, canWriteAccess = true) }
        compose.onNodeWithText("Battery saver").assertIsNotEnabled()
        compose.onNodeWithText("Auto-update providers").assertIsEnabled()
        compose.onNodeWithText("Approve new T3 Connect devices").assertIsEnabled()
    }

    @Test fun providerOrderIsSavedOnlyAfterConfirmation() {
        val changes = mutableListOf<Map<String, Any?>>()
        compose.setContent {
            MaterialTheme {
                ProviderModelOrder("agent", listOf(ModelOption("agent", "a"), ModelOption("agent", "b")),
                    listOf("a", "offline", "b"), SettingsActions(onUpdateServerSettings = { changes += it }))
            }
        }
        compose.onNodeWithText("Model order").performClick()
        compose.onNodeWithContentDescription("Move up b").performClick()
        compose.runOnIdle { assertEquals(emptyList<Any>(), changes) }
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle {
            assertEquals(listOf(mapOf("setProviderModelOrder" to mapOf(
                "provider" to "agent", "modelOrder" to listOf("b", "offline", "a"),
            ))), changes)
        }
    }

    @Test fun maintenanceIsManualAndLosesConfirmationOnMachineChange() {
        val calls = mutableListOf<String>()
        val actions = SettingsActions(
            onReadDatabaseSpace = { calls += "read $it"; DatabaseSpace(800, 200, false, true) },
            onReclaimDatabaseSpace = { calls += "restart $it" },
            onRunStorageCleanup = { calls += "cleanup $it" },
        )
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) { ServerStorageSettings(state, actions) }
            }
        }
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }
        compose.onNodeWithText("Check database size").performClick()
        compose.onNodeWithText("Reclaim space…").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Run cleanup…").performScrollTo().performClick()
        compose.onNodeWithText("Run cleanup").assertIsEnabled()
        compose.runOnIdle { state = state.copy(environment = machine.copy(id = "another")) }
        compose.onNodeWithText("Run cleanup").assertDoesNotExist()
        compose.onNodeWithText("Reclaim space…").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("read env"), calls) }
    }
}
