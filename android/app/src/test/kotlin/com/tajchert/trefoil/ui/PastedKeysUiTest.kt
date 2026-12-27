package com.tajchert.trefoil.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.settings.AppLanguageMode
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp")
class PastedKeysUiTest {
    @get:Rule val compose = createComposeRule()

    private var prevLang: AppLanguageMode = AppLanguageMode.System

    @Before fun setEnglish() {
        prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
    }

    @After fun restoreLanguage() {
        appLanguageOverride = prevLang
    }

    private val key = "ghp_" + "aB3dEF5gH7jK9mN1pQ2rS4tU6vW8xY0zA".repeat(2).take(36)
    private val secret = SecretRequest(itemId = "s", threadId = "t", label = "Example API key", status = SecretRequestStatus.Pending)

    private var offer by mutableStateOf<PastedKeyOffer?>(null)
    private var canStore by mutableStateOf(true)
    private var saves = 0
    private val drafts = mutableListOf<String>()
    private var text by mutableStateOf("")
    private val sent = mutableListOf<String>()

    private fun ui(target: ThreadTarget? = null) = PastedKeysUi(
        canStore = canStore,
        blockedReason = if (canStore) null else "Reconnect to save privately.",
        offer = offer,
        target = target,
        onOffer = { offer = it },
        onSave = { saves++ },
        onTake = { taken -> (offer === taken).also { if (it) offer = null } },
    )

    private fun row(request: SecretRequest, ordinal: Int) =
        ToolActivity(request.itemId, "Secret", kind = "secret_request", status = "completed", ordinal = ordinal, secretRequest = request)

    private fun state(vararg activities: ToolActivity) = ClientState(
        selectedThreadId = "t",
        canRead = true,
        canWrite = true,
        canWriteThreads = true,
        connection = ConnectionStatus.Connected,
        activities = activities.toList(),
        threads = listOf(ThreadSummary("t", "p", "T")),
    )

    private fun composer(start: String = "", state: ClientState = state()) {
        text = start
        compose.setContent {
            CompositionLocalProvider(LocalPastedKeys provides ui()) {
                MaterialTheme {
                    ConversationComposer(
                        state = state,
                        draft = null,
                        fullText = text,
                        onFullText = { drafts += it; text = it },
                        waiting = false,
                        stopPending = false,
                        onSetRuntimeMode = {},
                        onSetModel = {},
                        onSetModelOption = { _, _ -> },
                        stop = {},
                        onSend = { sent += text },
                        onCancelQueued = {},
                        onSteerQueued = {},
                        onResumeQueue = {},
                    )
                }
            }
        }
    }

    private fun conversation(state: ClientState) = compose.setContent {
        CompositionLocalProvider(LocalPastedKeys provides ui()) {
            MaterialTheme { Conversation(state, { sent += it }, {}, { _, _, _ -> }) }
        }
    }

    private fun field() = compose.onNode(hasSetTextAction())

    @Test fun aPastedKeyWaitsOutsideTheDraftUntilItIsSavedOrKeptAsText() {
        composer("")
        field().performTextInput(key)
        compose.onNodeWithTag("pasted-key-card").assertIsDisplayed()
        compose.runOnIdle {
            assertNotNull(offer)
            assertTrue("Raw key must not reach persisted draft", drafts.none { key in it })
        }
        compose.onNodeWithText("Save privately").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, saves) }
        compose.onNodeWithText("Paste as text").performClick()
        compose.onNodeWithTag("pasted-key-card").assertDoesNotExist()
        compose.runOnIdle {
            assertNull(offer)
            assertTrue(text.contains(key))
        }
    }

    @Test fun aPendingSecretCardOlderThanTheTurnWindowStaysVisibleAtTheEnd() {
        val messages = List(60) {
            ConversationMessage("m$it", if (it % 2 == 0) "user" else "assistant", "Words $it", ordinal = it + 2)
        }
        conversation(state(row(secret, ordinal = 1)).copy(messages = messages))
        compose.onNodeWithTag("secret-request:s").assertIsDisplayed()
    }

    @Test fun aPendingSecretCardRemainsAtTheEndAfterNewerRepliesArrive() {
        val messages = List(20) {
            ConversationMessage("m$it", "assistant", "Line $it\n\nmore\n\nmore", ordinal = it + 2)
        }
        conversation(state(row(secret, ordinal = 1)).copy(messages = messages))
        compose.onNodeWithTag("secret-request:s").assertIsDisplayed()
        // Scrolling up moves it off-screen; scrolling back to the end brings it back.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onAllNodesWithTag("secret-request:s").assertCountEquals(0)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("secret-request:s"))
        compose.onNodeWithTag("secret-request:s").assertIsDisplayed()
    }
}
