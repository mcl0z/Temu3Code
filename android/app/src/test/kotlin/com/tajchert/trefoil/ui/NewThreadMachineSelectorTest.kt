package com.tajchert.trefoil.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadDraft
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w900dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NewThreadMachineSelectorTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val mac = SavedEnvironment("env-mac", "Mac mini", "https://mac.invalid", "tok-mac")
    private val vps = SavedEnvironment("env-vps", "VPS Dev", "https://vps.invalid", "tok-vps")
    private val laptop = SavedEnvironment("env-lap", "Laptop", "https://lap.invalid", "tok-lap")
    private val nas = SavedEnvironment("env-nas", "Home NAS", "https://nas.invalid", "tok-nas")

    private val macProject = Project(id = "p-mac", title = "MacApp", path = "/Users/dev/MacApp")
    private val vpsProject = Project(id = "p-vps", title = "VpsApi", path = "/srv/VpsApi")
    private val macModel = ModelOption(instanceId = "claudeAgent", model = "claude-sonnet-4-6", label = "Claude Sonnet 4.6")
    private val vpsModel = ModelOption(instanceId = "codex", model = "gpt-5.4", label = "GPT-5.4")

    private fun stateFor(env: SavedEnvironment, projects: List<Project>, models: List<ModelOption>, status: ConnectionStatus = ConnectionStatus.Connected) =
        ClientState(
            environment = env,
            connection = status,
            canWrite = status == ConnectionStatus.Connected,
            projects = projects,
            models = models,
            selectedModel = models.firstOrNull(),
        )

    @Test
    fun orderedMachinesPutsCurrentThenScopedThenOthers() {
        val ordered = orderedNewThreadMachines(
            savedEnvironments = listOf(nas, laptop, vps, mac),
            currentEnvironment = mac,
            scopedMachineIds = setOf(mac.id, vps.id),
        )
        assertEquals(listOf(mac.id, vps.id, nas.id, laptop.id), ordered.map { it.id })
    }

    @Test
    fun singleMachineHidesTargetMachineSelector() {
        val state = stateFor(mac, listOf(macProject), listOf(macModel))
        compose.setContent {
            TrefoilTheme {
                NewThreadSheetContent(
                    state = state,
                    dismiss = {},
                    start = { _, _ -> },
                    savedEnvironments = listOf(mac),
                    onSwitchMachine = {},
                )
            }
        }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithTag("new-thread-machine-selector").fetchSemanticsNodes().size)
    }

    @Test
    fun switchingMachineClearsOldDirectoryKeepsPromptAndStartsOnNewMachine() {
        val currentState = mutableStateOf(stateFor(mac, listOf(macProject), listOf(macModel)))
        var switchedTo: SavedEnvironment? = null
        var started: Pair<ThreadDraft, String>? = null

        compose.setContent {
            TrefoilTheme {
                NewThreadSheetContent(
                    state = currentState.value,
                    dismiss = {},
                    start = { draft, prompt -> started = draft to prompt },
                    savedEnvironments = listOf(mac, vps),
                    scopedMachineIds = setOf(mac.id, vps.id),
                    onSwitchMachine = { target ->
                        switchedTo = target
                        currentState.value = stateFor(target, emptyList(), emptyList(), status = ConnectionStatus.Connecting)
                    },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("new-thread-machine-selector").assertIsDisplayed()
        compose.onNodeWithText("Multi-machine").assertIsDisplayed()
        compose.onNodeWithTag("new-thread-machine-chip-${mac.id}").assertIsDisplayed()
        compose.onNodeWithTag("new-thread-machine-chip-${vps.id}").assertIsDisplayed()

        // Pick a Mac project and type a prompt before deciding to switch to VPS.
        compose.onNodeWithText("MacApp").performClick()
        compose.onNode(hasSetTextAction() and hasText("What should the agent do?")).performTextInput("deploy vps build")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Start").assertIsEnabled()

        // Switch target machine to VPS: shows connecting placeholder and disables Start until ready.
        compose.onNodeWithTag("new-thread-machine-chip-${vps.id}").performClick()
        compose.waitForIdle()
        assertEquals(vps.id, switchedTo?.id)
        compose.onNodeWithTag("new-thread-machine-switching").assertIsDisplayed()
        compose.onNodeWithContentDescription("Start").assertIsNotEnabled()

        // Finish connecting to VPS: its projects & models appear, old directory is cleared, prompt is preserved.
        currentState.value = stateFor(vps, listOf(vpsProject), listOf(vpsModel), status = ConnectionStatus.Connected)
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithTag("new-thread-machine-switching").fetchSemanticsNodes().size)
        compose.onNodeWithText("VpsApi").assertIsDisplayed()
        compose.onNodeWithContentDescription("Start").assertIsNotEnabled()

        // Pick the VPS project and start the thread: receives VPS project, VPS model, and preserved prompt.
        compose.onNodeWithText("VpsApi").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Start").assertIsEnabled()
        compose.onNodeWithContentDescription("Start").performClick()
        compose.waitForIdle()

        assertEquals(vpsProject.id, started?.first?.projectId)
        assertEquals(vpsModel.model, started?.first?.model?.model)
        assertEquals("deploy vps build", started?.second)
    }

    @Test
    fun fourOrMoreMachinesUseCompactDropdownSelector() {
        val state = stateFor(mac, listOf(macProject), listOf(macModel))
        var switchedTo: SavedEnvironment? = null

        compose.setContent {
            TrefoilTheme {
                NewThreadSheetContent(
                    state = state,
                    dismiss = {},
                    start = { _, _ -> },
                    savedEnvironments = listOf(mac, vps, laptop, nas),
                    onSwitchMachine = { switchedTo = it },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("new-thread-machine-dropdown").assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("new-thread-machine-item-${nas.id}").assertIsDisplayed().performClick()
        compose.waitForIdle()

        assertEquals(nas.id, switchedTo?.id)
    }

    @Test
    fun failedMachineSwitchShowsRetryAndRecoversOnRetry() {
        val currentState = mutableStateOf(stateFor(mac, listOf(macProject), listOf(macModel)))
        var switchCalls = 0

        compose.setContent {
            TrefoilTheme {
                NewThreadSheetContent(
                    state = currentState.value,
                    dismiss = {},
                    start = { _, _ -> },
                    savedEnvironments = listOf(mac, vps),
                    onSwitchMachine = { target ->
                        switchCalls++
                        currentState.value = if (switchCalls == 1) {
                            stateFor(target, emptyList(), emptyList(), status = ConnectionStatus.Disconnected)
                                .copy(error = "Connection timed out")
                        } else {
                            stateFor(target, listOf(vpsProject), listOf(vpsModel), status = ConnectionStatus.Connected)
                        }
                    },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("new-thread-machine-chip-${vps.id}").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Retry connection").assertIsDisplayed().performClick()
        compose.waitForIdle()

        assertEquals(2, switchCalls)
        compose.onNodeWithText("VpsApi").assertIsDisplayed()
    }
}
