package com.tajchert.trefoil.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.settings.AppLanguageMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Resume in the empty composer's button, `/fork`, and the reply's fork button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ResumeForkUiTest {
    @get:Rule val compose = createComposeRule()

    private var prevLang: AppLanguageMode = AppLanguageMode.System

    @Before fun setEnglish() {
        prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
    }

    @After fun restoreLanguage() {
        appLanguageOverride = prevLang
    }

    private val base = ClientState(
        environment = SavedEnvironment("env", "Env", "https://e.test", "t"),
        connection = ConnectionStatus.Connected,
        selectedThreadId = "p",
        canRead = true,
        canWrite = true,
        canWriteThreads = true,
        threads = listOf(ThreadSummary("p", "proj", "Parent")),
        messages = listOf(
            ConversationMessage("u1", "user", "Hello"),
            ConversationMessage("a1", "assistant", "Done"),
        ),
    )
    private val stopped = base.copy(runResume = RunResume("r1"))
    private val forkable = base.copy(forkPoint = ThreadForkPoint("p", "r1", "a1"))
    private val sent = mutableListOf<String>()
    private val resumes = mutableListOf<Pair<ThreadTarget, String>>()
    private val forked = mutableListOf<Pair<ThreadTarget, ThreadForkPoint>>()
    private var resumeKeys by mutableStateOf(emptySet<String>())
    private var state by mutableStateOf(base)
    private var forkState by mutableStateOf(ForkState())

    private fun show(initial: ClientState, draft: ThreadDraft? = null) {
        state = initial
        compose.setContent { Content(draft) }
    }

    @androidx.compose.runtime.Composable
    private fun Content(draft: ThreadDraft? = null) {
        val forkUi = ForkUi(
            state = forkState,
            start = { target, point -> forked += target to point; forkState = ForkState(inFlight = true) },
            consume = { forkState = forkState.copy(created = null) },
            leave = { forkState = forkState.copy(left = true) },
        )
        CompositionLocalProvider(LocalForkUi provides forkUi) {
            MaterialTheme {
                Conversation(
                    rawState = state,
                    send = { sent += it },
                    interrupt = {},
                    respond = { _, _, _ -> },
                    draft = draft,
                    submitMessage = { s, _ -> sent += s.text },
                    queueOperationKeys = resumeKeys,
                    resumeOperationKeys = resumeKeys,
                    onResumeThread = { target, run -> resumes += target to run },
                    onForkFromPoint = { target, point -> forked += target to point },
                )
            }
        }
    }

    private fun field() = compose.onNode(hasSetTextAction())
    private fun button(label: String) = compose.onNodeWithContentDescription(label)
    private fun count(label: String, expected: Int) = compose.onAllNodesWithContentDescription(label).assertCountEquals(expected)

    @Test fun anEmptyComposerResumesAStoppedRunAndTypingSendsInstead() {
        show(stopped)
        button("Resume thread").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(listOf(ThreadTarget("env", "p") to "r1"), resumes)
            assertTrue(sent.isEmpty())
        }
        field().performTextInput("next")
        count("Resume thread", 0)
        button("Send message").performClick()
        compose.runOnIdle {
            assertEquals(listOf("next"), sent)
            assertEquals(1, resumes.size)
        }
    }

    @Test fun resumeIsDisabledOfflineAndAbsentWhileARequestWaitsOrNothingStopped() {
        show(stopped.copy(canWrite = false, connection = ConnectionStatus.Disconnected))
        button("Resume thread").assertIsNotEnabled()
        state = stopped.copy(runResume = RunResume("r1", blocked = true))
        count("Resume thread", 0)
        state = base
        count("Resume thread", 0)
        state = stopped.copy(canStop = true)
        count("Resume thread", 0)
        count("Stop", 1)
    }

    @Test fun forkFromReplyRunsWhenIdleAndWaitsWhileARunIsActive() {
        show(forkable)
        compose.onNodeWithTag("fork-reply-button:a1").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(listOf(ThreadTarget("env", "p") to ThreadForkPoint("p", "r1", "a1")), forked)
        }
        // The reply has no run, so as in T3 it keeps its actions while a run is active; forking waits.
        val blocked = forkable.copy(activeRunId = "r2", queueHeld = true)
        state = blocked
        count("Resume thread", 0)
        compose.onNodeWithText("Resume").assertIsNotEnabled()
        compose.onNodeWithTag("fork-reply-button:a1").assertIsNotEnabled()
        assertFalse(forkAvailable(blocked, isDraft = false))
    }
}
