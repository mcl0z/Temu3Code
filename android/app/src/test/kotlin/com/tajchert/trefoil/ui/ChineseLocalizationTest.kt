package com.tajchert.trefoil.ui

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadSummary
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp")
class ChineseLocalizationTest {
    @get:Rule val compose = createComposeRule()
    private val originalLocale = Locale.getDefault()

    @After fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    @Test fun l10nSwitchesBetweenEnglishAndChineseByLocale() {
        Locale.setDefault(Locale.US)
        assertFalse(isChineseLocale())
        assertEquals("Thinking", l10n("Thinking", "思考中"))
        assertEquals("Waiting on a subagent", waitingOnSubagentsLabel(1))
        assertEquals("Reply…", composerPlaceholder(ClientState(connection = ConnectionStatus.Connected, canWrite = true), isDraft = false))

        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        assertTrue(isChineseLocale())
        assertEquals("思考中", l10n("Thinking", "思考中"))
        assertEquals("等待子代理中", waitingOnSubagentsLabel(1))
        assertEquals("回复…", composerPlaceholder(ClientState(connection = ConnectionStatus.Connected, canWrite = true), isDraft = false))
    }

    @Test fun conversationAndLiveStatusRenderChineseUnderZhCnLocale() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val zhConfig = Configuration().apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
        val env = SavedEnvironment("e", "Mac", "https://example.invalid", "e")
        val state = ClientState(
            environment = env,
            connection = ConnectionStatus.Connected,
            canRead = true,
            canWrite = true,
            projects = listOf(Project("p", "Proj")),
            threads = listOf(ThreadSummary("t", "p", "测试对话")),
            selectedThreadId = "t",
            activeRunId = "run-1",
        )
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides zhConfig) {
                TrefoilTheme {
                    Conversation(
                        rawState = state,
                        send = {},
                        interrupt = {},
                        respond = { _, _, _ -> },
                    )
                }
            }
        }
        compose.onNodeWithText("思考中").assertExists()
        compose.onNodeWithText("排队发送消息…").assertExists()
    }
}
