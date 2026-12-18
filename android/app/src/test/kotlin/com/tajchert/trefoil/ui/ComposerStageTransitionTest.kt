package com.tajchert.trefoil.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.RuntimeMode
import com.tajchert.trefoil.core.model.SavedEnvironment
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regression suite for the two-stage composer expansion, typing focus, and stage-2 model pill click.
 *
 * Covers the v0.37.30 regression where an outer PointerEventPass.Initial press listener expanded
 * stage 2 on pointer-down before BasicTextField completed focus, causing the field to jump up,
 * drop focus, and collapse back to stage 1 ~240ms later.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w900dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComposerStageTransitionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val environment = SavedEnvironment("env", "DesktopHost", "https://host.invalid", "token")
    private val providers = listOf(
        ProviderInstance(instanceId = "claudeAgent", driver = "claudeAgent", displayName = "Claude", enabled = true),
        ProviderInstance(instanceId = "codex", driver = "codex", displayName = "Codex", enabled = true),
    )
    private val claudeModel = ModelOption(instanceId = "claudeAgent", model = "claude-sonnet-4-6", label = "Claude Sonnet 4.6")
    private val claudeOpus = ModelOption(instanceId = "claudeAgent", model = "claude-opus-4-6", label = "Claude Opus 4.6")
    private val codexModel = ModelOption(instanceId = "codex", model = "gpt-5.4", label = "GPT-5.4")
    private val writable = ClientState(
        environment = environment,
        connection = ConnectionStatus.Connected,
        canWrite = true,
        selectedThreadId = "thread-1",
        selectedRuntimeMode = RuntimeMode.ApprovalRequired,
        selectedModel = claudeModel,
        models = listOf(claudeModel, claudeOpus, codexModel),
        providers = providers,
    )

    @Composable
    private fun Harness(
        widthDp: Int,
        text: String,
        onText: (String) -> Unit,
        onRegisterClearFocus: (() -> Unit) -> Unit = {},
    ) {
        val focusManager = LocalFocusManager.current
        onRegisterClearFocus { focusManager.clearFocus(force = true) }
        TrefoilTheme {
            CompositionLocalProvider(LocalConversationLayout provides conversationLayoutFor(widthDp.toFloat())) {
                Column(Modifier.width(widthDp.dp)) {
                    Button(
                        onClick = { focusManager.clearFocus(force = true) },
                    ) {
                        Text("Outside target")
                    }
                    Box(Modifier.fillMaxWidth()) {
                        ConversationComposer(
                            state = writable,
                            draft = null,
                            fullText = text,
                            onFullText = onText,
                            waiting = false,
                            stopPending = false,
                            onSetRuntimeMode = {},
                            onSetModel = {},
                            onSetModelOption = { _, _ -> },
                            stop = {},
                            onSend = {},
                            onCancelQueued = {},
                            onSteerQueued = {},
                            onResumeQueue = {},
                        )
                    }
                }
            }
        }
    }

    @Test
    fun clickingStageOneFieldStaysExpandedAndAcceptsTypingInWideLayout() {
        var text by mutableStateOf("")
        compose.setContent { Harness(859, text, { text = it }) }
        compose.waitForIdle()

        // Starts collapsed in stage 1 (model pill in bottom toolbar is hidden).
        assertEquals(0, compose.onAllNodesWithContentDescription("Model: Claude Sonnet 4.6").fetchSemanticsNodes().size)

        // Realistic press-hold-release (80ms) must NOT jump away and cancel BasicTextField focus.
        compose.onNode(hasSetTextAction()).performTouchInput {
            down(center)
            advanceEventTime(80)
            up()
        }
        compose.waitForIdle()
        // Wait well past any toolbar hold duration to prove it stays open on real focus.
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.onNodeWithContentDescription("Model: Claude Sonnet 4.6").assertIsDisplayed()

        compose.onNode(hasSetTextAction()).performTextInput("hello desktop")
        compose.waitForIdle()
        assertEquals("hello desktop", text)
    }

    @Test
    fun clickingNearTopEdgeOfStageOneFieldStillFocusesAndExpands() {
        var text by mutableStateOf("")
        compose.setContent { Harness(400, text, { text = it }) }
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).performTouchInput {
            down(Offset(centerX, top + 3f))
            advanceEventTime(60)
            up()
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(450)
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.onNodeWithContentDescription("Model: Claude Sonnet 4.6").assertIsDisplayed()
    }

    @Test
    fun clickingStageTwoModelPillOpensPickerInsteadOfCollapsing() {
        var text by mutableStateOf("")
        var clearFocus: () -> Unit = {}
        compose.setContent { Harness(859, text, { text = it }, onRegisterClearFocus = { clearFocus = it }) }
        compose.waitForIdle()

        // Enter stage 2 by clicking the field.
        compose.onNode(hasSetTextAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Model: Claude Sonnet 4.6").assertIsDisplayed()

        // Press the stage-2 model pill, force focus loss on pointer-down before release (matching
        // Desktop/Android focus clearing), and verify stage 2 stays alive so release still triggers onClick.
        val pill = compose.onNodeWithContentDescription("Model: Claude Sonnet 4.6")
        pill.performTouchInput {
            down(center)
        }
        compose.runOnUiThread { clearFocus() }
        compose.waitForIdle()
        pill.performTouchInput {
            advanceEventTime(60)
            up()
        }
        compose.waitForIdle()

        // Picker must be open (shows sibling model on active provider tab) and stage 2 must remain expanded.
        compose.onNodeWithText("Claude Opus 4.6").assertIsDisplayed()
        compose.onNodeWithContentDescription("Model: Claude Sonnet 4.6").assertIsDisplayed()
    }

    @Test
    fun movingFocusOutsideCollapsesEmptyComposerBackToStageOne() {
        var text by mutableStateOf("")
        compose.setContent { Harness(859, text, { text = it }) }
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Model: Claude Sonnet 4.6").assertIsDisplayed()

        // Clicking outside when text is empty collapses back to stage 1.
        compose.onNodeWithText("Outside target").performClick()
        compose.mainClock.advanceTimeBy(450)
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithContentDescription("Model: Claude Sonnet 4.6").fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("Select model or provider").assertIsDisplayed()
    }
}
