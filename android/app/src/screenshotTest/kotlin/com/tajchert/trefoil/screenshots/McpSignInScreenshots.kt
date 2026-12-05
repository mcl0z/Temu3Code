package com.tajchert.trefoil.screenshots

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.tajchert.trefoil.core.model.McpSignInTarget
import com.tajchert.trefoil.core.model.ToolActivity
import com.tajchert.trefoil.ui.LocalFixedClock
import com.tajchert.trefoil.ui.LocalMcpSignIn
import com.tajchert.trefoil.ui.McpSignInContent
import com.tajchert.trefoil.ui.McpSignInSheetUi
import com.tajchert.trefoil.ui.McpSignInStep
import com.tajchert.trefoil.ui.McpSignInUi
import com.tajchert.trefoil.ui.WorkGroup
import com.tajchert.trefoil.ui.mcpSignInKey

private val fx = ConversationFixtures

@Composable
private fun Frame(dark: Boolean = false, content: @Composable () -> Unit) {
    PinnedTheme(darkTheme = dark) {
        CompositionLocalProvider(LocalFixedClock provides fx.now) {
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) { content() }
        }
    }
}

private val linear = McpSignInTarget("thread-1", "provider-thread-1", "linear")
private val github = McpSignInTarget("thread-1", "provider-thread-1", "github")

private fun notice(id: String, target: McpSignInTarget, updatedAt: String) = ToolActivity(id, "MCP server ${target.server} needs you to sign in",
    kind = "system_notice", status = "completed", updatedAt = updatedAt, mcpSignIn = target)

/** Notice rows: one waiting for a sign-in (the row opens the sheet), one signed in after it was posted. */
@Composable
private fun Rows(dark: Boolean) = Frame(dark) {
    val ui = McpSignInUi(canSignIn = true, signedIn = mapOf(mcpSignInKey(github) to "2026-01-01T10:05:00Z"), conversationThreadId = "thread-1")
    CompositionLocalProvider(LocalMcpSignIn provides ui) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WorkGroup(listOf(notice("n-linear", linear, "2026-01-01T10:00:00Z")))
            WorkGroup(listOf(notice("n-github", github, "2026-01-01T10:00:00Z")))
        }
    }
}

@PreviewTest
@Preview(showBackground = true, widthDp = 400)
@Composable
fun McpSignIn_Rows_Light() = Rows(false)

@PreviewTest
@Preview(showBackground = true, widthDp = 400, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun McpSignIn_Rows_Dark() = Rows(true)

/** The sheet: first step, then waiting for the pasted address after a refusal. */
@Composable
private fun Sheets(dark: Boolean) = Frame(dark) {
    val ui = McpSignInUi(canSignIn = true)
    Column {
        McpSignInContent(McpSignInSheetUi(1, "linear", McpSignInStep.Open), ui)
        HorizontalDivider()
        McpSignInContent(McpSignInSheetUi(2, "linear", McpSignInStep.Paste, error = "The authorization code has expired. Open the sign-in page again."), ui)
    }
}

@PreviewTest
@Preview(showBackground = true, widthDp = 400, heightDp = 640)
@Composable
fun McpSignIn_Sheet_Light() = Sheets(false)

@PreviewTest
@Preview(showBackground = true, widthDp = 400, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun McpSignIn_Sheet_Dark() = Sheets(true)
