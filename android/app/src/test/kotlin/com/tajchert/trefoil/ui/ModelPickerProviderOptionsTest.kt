package com.tajchert.trefoil.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.tajchert.trefoil.core.model.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp")
class ModelPickerProviderOptionsTest {
    @get:Rule val compose = createComposeRule()
    private val tier = ModelOptionDescriptor.Select("serviceTier", "Service Tier", choices = listOf(
        ModelOptionChoice("default", "Standard", isDefault = true),
        ModelOptionChoice("priority", "Fast", description = "2x speed, increased usage"),
        ModelOptionChoice("ultrafast", "Ultrafast"),
    ))
    private val model = ModelOption("codex", "astra", "Astra", descriptors = listOf(
        tier,
        ModelOptionDescriptor.Select("cyberAccessProgram", "Cyber Access", choices = listOf(
            ModelOptionChoice("standard", "Standard", isDefault = true), ModelOptionChoice("other", "Other"),
        )),
        ModelOptionDescriptor.Toggle("preview", "Preview"),
        ModelOptionDescriptor.Select("custom", "Response style", choices = listOf(
            ModelOptionChoice("brief", "Brief"), ModelOptionChoice("prompt", "Prompt only"),
        ), promptInjectedValues = listOf("prompt")),
    ))

    @Test fun phoneShowsAllOptions() = checkOptions()

    @Test @Config(qualifiers = "w840dp-h840dp")
    fun tabletShowsAllOptions() = checkOptions()

    private fun checkOptions() {
        val values = mutableStateOf<ModelOptionValues>(emptyMap())
        compose.setContent {
            TrefoilTheme {
                ModelPickerContent(listOf(model), emptyList(), model, values.value, true, {}, {},
                    { id, value -> values.value = values.value + (id to value) },
                    runtimeMode = RuntimeMode.FullAccess, onSetRuntimeMode = {})
            }
        }
        fun option(id: String) = compose.onNodeWithTag("model-option-$id").performScrollTo().performClick()
        option("serviceTier")
        compose.onNodeWithContentDescription("Service Tier Standard").assertIsSelected()
        compose.onNodeWithText("2x speed, increased usage").assertExists()
        compose.onNodeWithContentDescription("Service Tier Fast").performClick()
        compose.runOnIdle { assertTrue(modelPillLabel(model, values.value).endsWith(" · Fast")) }
        option("cyberAccessProgram")
        compose.onNodeWithContentDescription("Cyber Access Other").performClick()
        option("preview")
        option("custom")
        compose.onNodeWithText("Prompt only").assertDoesNotExist()
        compose.onNodeWithContentDescription("Response style Brief").performClick()
        compose.runOnIdle {
            assertEquals(mapOf("serviceTier" to "priority", "cyberAccessProgram" to "other",
                "preview" to true, "custom" to "brief"), values.value)
        }
        option("serviceTier")
        compose.onNodeWithContentDescription("Service Tier Ultrafast").performClick()
        compose.runOnIdle { assertTrue(modelPillLabel(model, values.value).endsWith(" · Ultrafast")) }
        option("serviceTier")
        compose.onNodeWithContentDescription("Service Tier Standard").performClick()
        compose.runOnIdle { assertNull(model.activeSpeedLabel(values.value)) }
    }

    @Test fun promptControlOnlyRemovesTheCommandPrefixAndNeverEditsBodyText() {
        val injected = model.copy(descriptors = listOf(ModelOptionDescriptor.Select("effort", "Reasoning",
            choices = listOf(ModelOptionChoice("low", "Low")), promptInjectedValues = listOf("ultrathink"))))
        var changed: String? = null
        assertNull(promptOption(model, "ultrathink") { fail() })
        assertNull(promptOption(injected, "ultrathinking") { fail() })
        assertNull(promptOption(injected, "Explain Ultrathink") { fail() }!!.removePrefix)
        assertNull(promptOption(injected, "Ultrathink: explain ultrathink") { fail() }!!.removePrefix)
        promptOption(injected, "Ultrathink:  test") { changed = it }!!.removePrefix!!.invoke()
        assertEquals("test", changed)
    }

    @Test fun providerAndManagedRestrictionsAreVisibleAndDisabled() {
        val state = ClientState(
            environment = SavedEnvironment("env", "Test", "https://fixture.invalid", "t"),
            models = listOf(model), projects = listOf(Project("p", "Example", "/project")),
            threads = listOf(ThreadSummary("t", "p", "Title", worktreePath = "/checkout")),
            selectedThreadId = "t", maxRuntimeMode = RuntimeMode.Auto,
            connection = ConnectionStatus.Connected, shellLive = true,
        )
        val target = state.pickerRuntimeTarget(null, "codex", "t")!!
        assertEquals("/checkout", target.cwd)
        assertNull(state.pickerRuntimeTarget(null, "codex", "other"))
        assertNull(state.pickerRuntimeTarget("p", "other", null))
        val request: suspend (ProjectRuntimeTarget) -> PickerLimits = {
            assertEquals(target, it)
            mapOf(RuntimeMode.Auto to RuntimeModeLimitReason.Project)
        }
        compose.setContent {
            TrefoilTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalPickerRuntimeLimits provides request) {
                    PickerContext(state, model, null, "t", "", {}) {
                        RuntimeOptionControl(model, RuntimeMode.ApprovalRequired, true) { fail() }
                    }
                }
            }
        }
        compose.onNodeWithTag("model-option-runtime").performClick()
        compose.onNodeWithContentDescription("Runtime Full access").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Runtime Auto").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Runtime Supervised").assertIsEnabled()
        compose.onNodeWithText("Unavailable under project settings").assertExists()
        compose.onNodeWithText("Unavailable under managed settings").assertExists()
    }

    @Test fun speedAloneIsShownAndReadOnlyIsRespected() {
        val speedOnly = model.copy(descriptors = listOf(tier))
        assertTrue(hasModelOptions(speedOnly))
        compose.setContent {
            TrefoilTheme {
                ModelPickerContent(listOf(speedOnly), emptyList(), speedOnly, emptyMap(), false, {}, {},
                    { _, _ -> fail("Cannot change settings while read only") })
            }
        }
        compose.onNodeWithTag("model-option-serviceTier").assertIsNotEnabled()
    }
}
