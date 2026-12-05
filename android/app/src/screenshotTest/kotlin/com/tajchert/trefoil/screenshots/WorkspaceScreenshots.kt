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
import com.tajchert.trefoil.WorkspaceCheck
import com.tajchert.trefoil.WorkspaceMissing
import com.tajchert.trefoil.WorkspaceMoveMode
import com.tajchert.trefoil.WorkspaceMoveSheet
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.ui.Conversation
import com.tajchert.trefoil.ui.LocalFixedClock
import com.tajchert.trefoil.ui.MissingWorkspaceCard
import com.tajchert.trefoil.ui.ThreadWorkspaceContent
import com.tajchert.trefoil.ui.ThreadWorkspaceUi

private val fx = ConversationFixtures

@Composable
private fun Frame(dark: Boolean = false, content: @Composable () -> Unit) {
    PinnedTheme(darkTheme = dark) {
        CompositionLocalProvider(LocalFixedClock provides fx.now) {
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) { content() }
        }
    }
}

private val scratch = Project("p-scratch", "Scratch", "/home/dev/.t3/scratch", isScratch = true)
private val projects = ScreenshotFixtures.projects + scratch
private val missing = WorkspaceMissing(ScreenshotFixtures.workstation.id, fx.thread.id, "/home/dev/trefoil", canChangeProject = true, check = WorkspaceCheck.Missing)

/** The recovery card: still missing (all actions), checking on a worktree (no project change), and a check that could not run. */
@Composable
private fun Cards(dark: Boolean) = Frame(dark) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MissingWorkspaceCard(missing, ThreadWorkspaceUi(missing = missing, canMove = true))
        val worktree = missing.copy(path = "/home/dev/trefoil/.t3/worktrees/feat-previews", canChangeProject = false, check = WorkspaceCheck.Checking)
        MissingWorkspaceCard(worktree, ThreadWorkspaceUi(missing = worktree, canMove = true))
        val failed = missing.copy(check = WorkspaceCheck.Failed)
        MissingWorkspaceCard(failed, ThreadWorkspaceUi(missing = failed, canMove = false))
    }
}

@PreviewTest
@Preview(showBackground = true, widthDp = 400)
@Composable
fun Workspace_Cards_Light() = Cards(false)

@PreviewTest
@Preview(showBackground = true, widthDp = 400, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun Workspace_Cards_Dark() = Cards(true)

/** "Change project…": the thread's own project marked current, another project, and Scratch, after a refusal. */
@Composable
private fun Sheets(dark: Boolean) = Frame(dark) {
    Column {
        ThreadWorkspaceContent(projects, fx.thread, WorkspaceMoveSheet("s1", "env", fx.thread.id, WorkspaceMoveMode.Project, error = "This thread has unfinished work. Stop it before changing the project."),
            ThreadWorkspaceUi(canMove = true))
        HorizontalDivider()
        ThreadWorkspaceContent(projects, fx.thread, WorkspaceMoveSheet("s2", "env", fx.thread.id, WorkspaceMoveMode.Scratch), ThreadWorkspaceUi(canMove = true))
        HorizontalDivider()
        ThreadWorkspaceContent(projects, fx.thread, WorkspaceMoveSheet("s3", "env", fx.thread.id, WorkspaceMoveMode.Scratch,
            error = "The project change may or may not have happened. Check the thread's project before trying again.", settled = true), ThreadWorkspaceUi(canMove = true))
    }
}

@PreviewTest
@Preview(showBackground = true, widthDp = 400, heightDp = 1000)
@Composable
fun Workspace_Sheet_Light() = Sheets(false)

@PreviewTest
@Preview(showBackground = true, widthDp = 400, heightDp = 1000, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun Workspace_Sheet_Dark() = Sheets(true)

/** The thread screen: the card above a composer whose sends are held. */
@Composable
private fun Screen(dark: Boolean) = Frame(dark) {
    Conversation(fx.chatState().copy(projects = projects), send = {}, interrupt = {}, respond = { _, _, _ -> }, onBack = {}, onOpenAgents = null,
        workspace = ThreadWorkspaceUi(missing = missing, canMove = true))
}

@PreviewTest
@Preview(showBackground = true, widthDp = 400, heightDp = 720)
@Composable
fun Workspace_Screen_Light() = Screen(false)

@PreviewTest
@Preview(showBackground = true, widthDp = 400, heightDp = 720, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun Workspace_Screen_Dark() = Screen(true)
