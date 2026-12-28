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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.tajchert.trefoil.core.model.*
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
class ModelDefaultsSettingsTest {
    @get:Rule val compose = createComposeRule()
    private val previousLanguage = appLanguageOverride
    private val writes = mutableListOf<Map<String, Any?>>()
    private val settings = ServerSettingsState(
        reportedKeys = setOf("defaultModelSelection", "fallbackModelSelection", "projectSettingsOverrides"),
        fallbackModelSelection = ModelDefault("agent", "beta"),
    )
    private var state by mutableStateOf(
        ClientState(
            environment = SavedEnvironment("env", "Test", "https://fixture.invalid", "fixture"),
            connection = ConnectionStatus.Connected, canWriteSettings = true, shellLive = true,
            projects = listOf(Project("a", "Alpha project"), Project("b", "Beta project")),
            models = listOf(ModelOption("agent", "alpha"), ModelOption("agent", "beta")),
            projectDefaults = mapOf("b" to NewThreadDefaults(model = ModelDefault("agent", "alpha"))),
            serverSettings = settings,
        ),
    )

    @Before fun setEnglish() { appLanguageOverride = AppLanguageMode.English }
    @After fun restoreLanguage() { appLanguageOverride = previousLanguage }

    private fun show(actions: SettingsActions = SettingsActions(onUpdateServerSettings = { writes += it })) {
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ModelDefaultsSettings(state, actions, enabled = true)
                }
            }
        }
    }

    @Test fun unavailableControlsStayDisabledAndResetTouchesOnlyFallback() {
        show()
        compose.onNodeWithText("New conversations").assertIsEnabled()
        compose.onNodeWithText("Review guides").assertIsNotEnabled()
        compose.onNodeWithText("Reset").performClick()
        compose.runOnIdle {
            assertEquals(listOf(mapOf("fallbackModelSelection" to null)), writes)
            state = state.copy(canWriteSettings = false)
        }
        compose.onNodeWithText("Reset").assertIsNotEnabled()
        compose.onNodeWithText("New conversations").assertIsNotEnabled()
    }

    @Test fun projectChoiceSendsOnlyTheSelectedProjectField() {
        show()
        compose.onNodeWithText("Choose a project").performScrollTo().performClick()
        compose.onNodeWithText("Beta project").performClick()
        compose.onNodeWithText("Worktree").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(
                listOf(mapOf("projectSettingsOverrides" to mapOf("b" to mapOf("defaultThreadEnvMode" to "worktree")))),
                writes,
            )
        }
    }

    @Test fun openedPermissionMenuQueriesTheProjectProviderAndKeepsLimitedModesSelectable() {
        state = state.copy(
            projects = listOf(Project("b", "Beta project", "/repo")),
            models = listOf(ModelOption("first", "default"), ModelOption("agent", "alpha")),
        )
        val queries = mutableListOf<ProjectRuntimeTarget>()
        show(SettingsActions(
            onRuntimeModeLimits = { target ->
                queries += target
                mapOf(RuntimeMode.FullAccess to RuntimeModeLimitReason.Project)
            },
            onUpdateServerSettings = { writes += it },
        ))
        compose.onNodeWithText("Choose a project").performScrollTo().performClick()
        compose.onNodeWithText("Beta project").performClick()
        compose.runOnIdle { assertEquals(0, queries.size) }
        compose.onNodeWithText("Runtime permission").performScrollTo().performClick()
        compose.onNodeWithText("Unavailable under project settings").assertIsEnabled()
        compose.onNodeWithText("Full access").performClick()
        compose.runOnIdle {
            assertEquals(listOf(ProjectRuntimeTarget("env", "b", "agent", "/repo")), queries)
            assertEquals(listOf(projectDefaultChange("b", "defaultRuntimeMode", "full-access")), writes)
        }
    }

    @Test fun generatorDiscoveryIsManualAndOnlyFeedsWritingPickersOnThisMachine() {
        state = state.copy(
            models = emptyList(),
            serverSettings = settings.copy(
                reportedKeys = settings.reportedKeys + setOf("textGenerationModelSelection", "sourceControlWriterModelSelection", "reviewGuideModelSelection"),
                textGenerators = mapOf("writer" to TextGenerator("Writer", true)),
            ),
        )
        val calls = mutableListOf<Triple<String, String, Boolean>>()
        show(SettingsActions(onListTextGeneratorModels = { env, id, refresh ->
            calls += Triple(env, id, refresh)
            listOf(ModelOption("writer", "one", "One"))
        }))
        compose.onNodeWithText("Text generation").assertIsNotEnabled()
        compose.onNodeWithText("Load models").performScrollTo().performClick()
        compose.onNodeWithText("Text generation").assertIsEnabled()
        compose.onNodeWithText("Commit and PR writing").assertIsEnabled()
        compose.onNodeWithText("Review guides").assertIsNotEnabled()
        compose.onNodeWithText("New conversations").assertIsNotEnabled()
        compose.onNodeWithText("Refresh").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf(Triple("env", "writer", false), Triple("env", "writer", true)), calls)
            state = state.copy(environment = state.environment?.copy(id = "other"))
        }
        compose.onNodeWithText("Text generation").assertIsNotEnabled()
        compose.onNodeWithText("Load models").assertIsEnabled()
    }
}

class ModelDefaultsPatchTest {
    @Test fun modeLookupRequiresALiveMachineProjectDirectoryAndEffectiveModel() {
        val client = ClientState(
            connection = ConnectionStatus.Connected, shellLive = true,
            environment = SavedEnvironment("env", "Test", "https://fixture.invalid", "fixture"),
            projects = listOf(Project("p", "Project", "/project")), models = listOf(ModelOption("agent", "test")),
        )
        assertEquals(ProjectRuntimeTarget("env", "p", "agent", "/project"), client.projectRuntimeTarget("p"))
        listOf(
            client.copy(shellLive = false), client.copy(environment = null), client.copy(models = emptyList()),
            client.copy(projects = listOf(Project("p", "Missing directory", " "))),
            client.copy(connection = ConnectionStatus.Reconnecting),
        ).forEach { assertEquals(null, it.projectRuntimeTarget("p")) }
    }

    @Test fun onlyEnabledGeneratorsCanWriteAndShadowedAgentsRemainAvailableForReviews() {
        val agents = listOf(
            ProviderInstance("shadow", "codex"), ProviderInstance("off", "claudeAgent"),
            ProviderInstance("text", "custom", investigatesCheckout = false),
            ProviderInstance("unsupported", "custom", supportsTextGeneration = false),
        )
        val models = agents.map { ModelOption(it.instanceId, "agent") }
        val settings = ServerSettingsState(
            textGenerators = mapOf("shadow" to TextGenerator("Writer", true), "off" to TextGenerator("Off", false)),
            textGenerationModelSelection = ModelDefault("shadow", "saved"),
            sourceControlWriterModelSelection = ModelDefault("shadow", "saved"),
        )
        val discovered = ModelOption("shadow", "new")
        val choices = writingChoices(agents, models, settings, mapOf("shadow" to listOf(discovered)))
        assertEquals(listOf(models[2], discovered, ModelOption("shadow", "saved")), choices.models)
        assertEquals(listOf(models[0], models[1]), choices.reviewModels)
        assertEquals("Writer", choices.providers.single { it.instanceId == "shadow" }.displayName)
    }

    @Test fun optionsCarryExplicitBooleansAndReasoningWithoutStaleModelOptions() {
        val selected = ModelDefault("agent", "alpha", mapOf("effort" to "high", "fastMode" to false))
        assertEquals(
            mapOf(
                "instanceId" to "agent", "model" to "alpha",
                "options" to listOf(mapOf("id" to "effort", "value" to "high"), mapOf("id" to "fastMode", "value" to false)),
            ),
            selected.settingsValue(),
        )
        assertEquals(emptyList<Any>(), ModelDefault("agent", "beta").settingsValue()["options"])
    }

    @Test fun clearOverrideIsScopedToOneField() {
        assertEquals(
            mapOf("projectSettingsOverrides" to mapOf("p" to mapOf("defaultModelSelection" to null))),
            projectDefaultChange("p", "defaultModelSelection", null),
        )
    }
}
