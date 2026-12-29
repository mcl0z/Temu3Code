package com.tajchert.trefoil.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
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
    private val guard = ForkGuard()
    private val folderDrop = ComposerFolderDrop()
    private var stored = ""

    private fun show(initial: ClientState, draft: ThreadDraft? = null) {
        state = initial
        compose.setContent { Content(draft) }
    }

    @androidx.compose.runtime.Composable
    private fun Content(draft: ThreadDraft? = null) {
        val forkState by guard.state.collectAsState()
        val forkUi = ForkUi(
            state = forkState,
            start = { target, point -> if (guard.begin(target, point.messageId)) forked += target to point },
        )
        CompositionLocalProvider(
            LocalForkUi provides forkUi,
            LocalComposerFolderDrop provides folderDrop,
            LocalConversationExtras provides ConversationExtrasUi(onForkThread = { Result.success("fork") }),
        ) {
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
                    onForkFromPoint = forkUi.start,
                    composerDrafts = ComposerDraftUi(updateText = { _, text -> stored = text }),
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

    @Test fun folderDropUsesLiveEditorAndPersistsOnlyForMatchingConversation() {
        show(base)
        field().performTextInput("look")
        compose.runOnIdle {
            assertFalse(folderDrop.insert("other", "p", "wrong"))
            assertFalse(folderDrop.insert("env", "other", "wrong"))
            assertTrue(folderDrop.insert("env", "p", "\"C:\\My Folder\""))
            assertEquals("look \"C:\\My Folder\"", stored)
        }
        field().assertTextContains("look \"C:\\My Folder\"")
        field().performTextInput("!")
        compose.runOnIdle { assertTrue(stored.contains("\"C:\\My Folder\"")) }
    }

    @Test fun folderDropTargetsOnlyTheCurrentNewThreadDraft() {
        val draft = ThreadDraft("proj", ModelOption("instance", "model"))
        show(base, draft)
        compose.runOnIdle {
            assertFalse(folderDrop.insert("env", "p", "wrong"))
            assertTrue(folderDrop.insert("env", draftComposerKey(draft), "/folder"))
            assertEquals("/folder", stored)
        }
        field().assertTextContains("/folder")
    }

    @Test fun providerChildDoesNotFallBackToLegacyRunFork() {
        val withRun = forkable.copy(messages = base.messages.map { it.copy(runId = "r1") })
        show(withRun.copy(threads = listOf(base.threads.single().copy(
            parentThreadId = "parent", relationshipToParent = "subagent", creationSource = "provider",
        ))))
        compose.onNodeWithText("Done").assertExists()
        compose.onNodeWithTag("fork-reply-button:a1").assertDoesNotExist()
        compose.onNodeWithTag("fork-message-a1").assertDoesNotExist()
        state = withRun.copy(forkPoint = null)
        compose.onNodeWithTag("fork-message-a1").assertExists()
    }

    @Test fun forkFromReplyRunsWhenIdleAndWaitsWhileARunIsActive() {
        show(forkable)
        compose.onNodeWithTag("fork-reply-button:a1").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(listOf(ThreadTarget("env", "p") to ThreadForkPoint("p", "r1", "a1")), forked)
        }
        button("Forking conversation…").assertIsNotEnabled()
        compose.runOnIdle {
            assertFalse(guard.begin())
            guard.finish()
        }
        compose.onNodeWithTag("fork-reply-button:a1").assertIsEnabled()
        // The reply has no run, so as in T3 it keeps its actions while a run is active; forking waits.
        val blocked = forkable.copy(activeRunId = "r2", queueHeld = true)
        state = blocked
        count("Resume thread", 0)
        compose.onNodeWithText("Resume").assertIsNotEnabled()
        compose.onNodeWithTag("fork-reply-button:a1").assertIsNotEnabled()
        assertFalse(forkAvailable(blocked, isDraft = false))
    }
}
