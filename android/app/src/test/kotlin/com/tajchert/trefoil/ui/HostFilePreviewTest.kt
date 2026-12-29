package com.tajchert.trefoil.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.tajchert.trefoil.core.model.SavedEnvironment
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostFilePreviewTest {
    @get:Rule val compose = createComposeRule()
    private val env = SavedEnvironment("e", "Build host", "https://example.invalid", "")

    @Test fun explicitFileLinkConfirmsBeforeReadingAndDropsContentOnSwitch() {
        val thread = mutableStateOf("one")
        val calls = mutableListOf<Triple<String, String, String>>()
        compose.setContent {
            TrefoilTheme {
                val ui = FileDownloadUi(env.id, thread.value, true, previewHostText = { e, t, path ->
                    calls += Triple(e, t, path)
                    "plain **text**"
                })
                val links = rememberConversationFileLinks(null, ui, env, thread.value, true)
                CompositionLocalProvider(LocalFileLinks provides links) {
                    Text(rememberInline("[点击查看本机保存的随机密码](file:///private/test%20note.txt)"))
                }
            }
        }
        fun open() = compose.onNodeWithText("点击查看本机保存的随机密码").performTouchInput { click(center) }
        open()
        compose.onNodeWithText("/private/test note.txt").assertIsDisplayed()
        assertTrue(calls.isEmpty())
        compose.onNodeWithTag("host-file-close").performClick()
        assertTrue(calls.isEmpty())
        open()
        compose.onNodeWithTag("host-file-confirm").performClick()
        compose.onNodeWithText("plain **text**").assertIsDisplayed()
        assertEquals(listOf(Triple("e", "one", "/private/test note.txt")), calls)
        compose.runOnIdle { thread.value = "two" }
        compose.onNodeWithText("plain **text**").assertDoesNotExist()
        open()
        compose.onNodeWithTag("host-file-confirm").performClick()
        compose.onNodeWithText("plain **text**").assertIsDisplayed()
        assertEquals(Triple("e", "two", "/private/test note.txt"), calls.last())
    }

    @Test fun workspaceWinsAndFailuresStayInTheDialog() {
        var opened: String? = null
        var calls = 0
        compose.setContent {
            TrefoilTheme {
                val workspace = rememberFileLinks("/repo", emptyList(), {}, { opened = it })
                val ui = FileDownloadUi(env.id, "one", true, previewHostText = { _, _, _ ->
                    calls++
                    if (calls == 1) error("sensitive error details")
                    "retry worked"
                })
                val links = rememberConversationFileLinks(workspace, ui, env, "one", true)
                CompositionLocalProvider(LocalFileLinks provides links) {
                    androidx.compose.foundation.layout.Column {
                        Text(rememberInline("[Workspace file](/repo/src/a.txt)"))
                        Text(rememberInline("[Other file](/tmp/a.txt)"))
                        Text(rememberInline("`Not a link`"))
                    }
                }
            }
        }
        compose.onNodeWithText("Workspace file").performTouchInput { click(center) }
        compose.runOnIdle { assertEquals("src/a.txt", opened) }
        compose.onNodeWithText("Not a link").performTouchInput { click(center) }
        compose.onNodeWithTag("host-file-confirm").assertDoesNotExist()
        compose.onNodeWithText("Other file").performTouchInput { click(center) }
        compose.onNodeWithTag("host-file-confirm").performClick()
        compose.onNodeWithText("sensitive error details", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("host-file-confirm").performClick()
        compose.onNodeWithText("retry worked").assertIsDisplayed()
        assertEquals(2, calls)
    }
}
