package com.tajchert.trefoil.desktop

import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.diff.ChangesUi
import com.tajchert.trefoil.ui.platform.DesktopWindowMetrics
import com.tajchert.trefoil.ui.platform.LocalDesktopWindowMetrics
import com.tajchert.trefoil.ui.settings.SettingsActions
import com.tajchert.trefoil.ui.shell.DesktopWindowChrome
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class DesktopConversationTest {
    private val environment = SavedEnvironment("fixture", "Fixture", "https://fixture.invalid", "fixture")
    private val threads = List(12) { ThreadSummary("t$it", "p", "Fixture chat $it", status = "idle") }
    private var state by mutableStateOf(ClientState(
        environment = environment, connection = ConnectionStatus.Connected, canRead = true, canWrite = true,
        shellLive = true, shellLoaded = true, projects = listOf(Project("p", "Project")), threads = threads,
        selectedThreadId = "t0", messages = listOf(ConversationMessage("m0", "assistant", "Done")),
    ))
    private val counts = mutableMapOf<String, Int>()
    private val loads = mutableListOf<Int>()
    private var update by mutableStateOf(AppUpdateUi(AppUpdateUiState(), {}, {}, {}, {}, {}))
    private val file = "src/ExampleTest.kt"
    private fun patch(path: String, text: String) =
        "diff --git a/$path b/$path\n--- a/$path\n+++ b/$path\n@@ -1 +1 @@\n-oldLine\n+$text\n"
    private var response = patch(file, "newLine")
    private val changes = ChangesUi(hideTests = true, loadTurnDiff = { turn ->
        loads += turn
        UnifiedDiffParser.parse(response)
    })

    private var now = 0L
    private fun ImageComposeScene.frames(count: Int = 10) {
        repeat(count) {
            Snapshot.sendApplyNotifications()
            now += 16_666_667
            render(now).close()
        }
    }

    private var windowFocused = true

    private fun withScene(test: ImageComposeScene.() -> Unit) {
        val saved = listOf(environment)
        val probe: (String) -> Unit = { counts[it] = (counts[it] ?: 0) + 1 }
        val settings = SettingsActions(isDesktop = true)
        val drafts = ComposerDraftUi()
        val scene = ImageComposeScene(1280, 820) {
            val original = LocalWindowInfo.current
            val window = remember(original) {
                object : WindowInfo by original {
                    override val isWindowFocused get() = windowFocused
                }
            }
            CompositionLocalProvider(
                LocalWindowInfo provides window,
                LocalAppUpdateUi provides update,
                LocalDesktopWindowChrome provides DesktopWindowChrome(isWindows = true),
                LocalDesktopWindowMetrics provides DesktopWindowMetrics(widthDp = 1280, heightDp = 820),
                LocalRecompositionProbe provides probe,
            ) {
                TrefoilApp(
                    state, saved, onPair = { _, _, _ -> }, onConnect = {}, onSelectThread = {}, onSend = {},
                    onStop = {}, onRespond = { _, _, _ -> }, draft = null, onStartDraft = {}, onCancelDraft = {},
                    onSetRuntimeMode = {}, onSetModel = {}, onReconnect = {}, onDisconnect = {}, onForget = {},
                    composerDrafts = drafts, settingsActions = settings, changes = changes,
                )
            }
        }
        try {
            scene.frames()
            scene.test()
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.nodes() = buildList {
        fun visit(node: SemanticsNode) {
            add(node)
            node.children.forEach(::visit)
        }
        semanticsOwners.forEach { visit(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.text() = config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
    private fun ImageComposeScene.click(key: String) {
        val target = nodes().first { it.config.getOrNull(SemanticsProperties.TestTag) == key || it.text() == key }
        val action = generateSequence(target) { it.parent }
            .firstNotNullOf { it.config.getOrNull(SemanticsActions.OnClick)?.action }
        assertTrue(action())
        frames(24)
    }

    @Test fun windowsSidebarHasAVisibleNewThreadActionWithoutHover() = withScene {
        state = state.copy(models = listOf(ModelOption("fixture", "test-model")))
        frames()
        val tag = "desktop-new-thread-button"
        val button = nodes().single { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
        assertFalse(button.boundsInRoot.isEmpty)
        assertFalse(button.config.contains(SemanticsProperties.Disabled))
        click(tag)
    }

    @Test fun switchingPeersDetachesTheOldInputSessionAndKeepsDraftsSeparate() = withScene {
        // The other editable field is the sidebar search box.
        fun editor() = nodes().filter { it.config.contains(SemanticsActions.SetText) }
            .maxBy { it.boundsInRoot.center.y }
        fun switch(id: String) {
            state = state.copy(selectedThreadId = id, messages = listOf(ConversationMessage(id, "assistant", "Message $id")))
            frames()
        }
        fun type(text: String) {
            assertTrue(editor().config[SemanticsActions.RequestFocus].action!!.invoke())
            frames()
            assertTrue(editor().config[SemanticsProperties.Focused])
            editor().config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text))
            frames()
            assertEquals(text, editor().config[SemanticsProperties.EditableText].text)
        }
        switch("t1")
        type("draft A")
        val first = editor()
        val lateCommit = first.config[SemanticsActions.SetText].action!!
        state = state.copy(messages = listOf(ConversationMessage("stream", "assistant", "Updating")))
        frames()
        assertEquals(first.id, editor().id)
        assertTrue(editor().config[SemanticsProperties.Focused])
        windowFocused = false
        lateCommit(AnnotatedString("background edit"))
        frames()
        assertEquals("draft A", editor().config[SemanticsProperties.EditableText].text)
        windowFocused = true
        switch("t2")
        assertNotEquals(first.id, editor().id)
        assertFalse(editor().config[SemanticsProperties.Focused])
        type("draft B")
        lateCommit(AnnotatedString("late commit"))
        frames()
        assertEquals("draft B", editor().config[SemanticsProperties.EditableText].text)
        switch("t1")
        lateCommit(AnnotatedString("stale after return"))
        frames()
        assertEquals("draft A", editor().config[SemanticsProperties.EditableText].text)
    }

    @Test fun switchingPeersRebuildsOnlyTheIncomingComposerAndTheTwoSelectedRows() = withScene {
        fun switch(id: String) {
            state = state.copy(selectedThreadId = id, messages = listOf(ConversationMessage(id, "assistant", "Message $id")))
            frames()
        }
        switch("t1") // Enable the back button before observing steady-state switches.
        counts.clear()
        switch("t2")
        assertEquals(1, counts["ConversationComposer"])
        assertEquals(2, counts["ThreadRow"])
        assertNull(counts["ThreadList"])
        assertTrue(nodes().any { it.text().contains("Message t2") })
    }

    @Test fun anUpdateCheckDoesNotRecomposeTheChatAndAllVisibleSidebarRows() = withScene {
        counts.clear()
        update = update.copy(state = update.state.copy(checking = true))
        frames()
        update = update.copy(state = update.state.copy(checking = false))
        frames()
        assertNull(counts["ThreadRow"])
        assertNull(counts["ConversationComposer"])
    }

    @Test fun editOnlyThreadOpensTheSelectedFileEvenAfterAnEmptyTurn() {
        state = state.copy(checkpoints = listOf(
            ThreadCheckpoint("first", 1, CheckpointStatus.Ready, listOf(CheckpointFile(file, "modified", 1, 1))),
            ThreadCheckpoint("next", 2, CheckpointStatus.Ready, emptyList()),
        ))
        withScene {
            click("conversation-artifacts-button")
            assertTrue(loads.isEmpty())
            click(file)
            assertEquals(listOf(1), loads)
            assertTrue(nodes().any { it.text().contains("newLine") })
        }
    }

    @Test fun aMissingRootStillOpensTheExactRepositoryFileWhenTestFilesAreHidden() {
        val first = "a/lib/$file"
        val second = "b/lib/$file"
        response = patch(first, "firstEdit") + patch(second, "secondEdit")
        state = state.copy(
            checkpoints = listOf(ThreadCheckpoint("main", 1, CheckpointStatus.Missing,
                listOf(first, second).map { CheckpointFile(it, "modified", 1, 1) }, hasRepositoryChanges = true)),
            runs = listOf(ConversationRun("r1", "completed", ordinal = 1)),
            activities = listOf(ToolActivity("a", "Edit", kind = "file_change", status = "completed",
                runId = "r1", fileName = second, diffStr = "+secondEdit")),
        )
        withScene {
            click("conversation-artifacts-button")
            assertEquals(1, nodes().count { it.text() == second })
            click(second)
            assertEquals(listOf(1), loads)
            assertTrue(nodes().any { it.text().contains("secondEdit") })
            assertFalse(nodes().any { it.text().contains("firstEdit") })
        }
    }

    @Test fun genericToolsWithPatchesAreListedOnlyWhenTheyFinishSuccessfully() {
        val edit = ToolActivity("ok", "Edit", kind = "tool_call", status = "completed", fileName = "a.kt", oldStr = "old", newStr = "new")
        val patch = ToolActivity("patch", "Apply", kind = "tool_call", status = "completed", diffStr = "+code")
        val activities = listOf(edit, patch) + listOf("running", "cancelled", "failed").map { edit.copy(id = it, status = it) }
        assertEquals(listOf(patch, edit), threadEditTurns(state.copy(activities = activities), null).single().edits)
    }

    @Test fun deliverablesAndToolEditsHaveSeparateTabsAndNoUnrelatedDiffIsFetched() {
        state = state.copy(
            messages = listOf(ConversationMessage("m1", "assistant", "Built `/build/fixture.apk`")),
            checkpoints = listOf(ThreadCheckpoint("c1", 1, CheckpointStatus.Ready, listOf(CheckpointFile(file, "modified", 1, 1)))),
            runs = listOf(ConversationRun("r1", "completed", ordinal = 1), ConversationRun("r2", "completed", ordinal = 2)),
            activities = listOf(
                ToolActivity("a1", "Edit", kind = "file_change", status = "completed", runId = "r1", fileName = file, diffStr = "+covered"),
                ToolActivity("a2", "Edit", kind = "file_change", status = "completed", runId = "r2", fileName = "other.txt", diffStr = "+fallback"),
            ),
        )
        withScene {
            click("conversation-artifacts-button")
            click("switcher-tab-changes")
            assertEquals(1, nodes().count { it.text() == file })
            click("other.txt")
            assertTrue(nodes().any { it.text().contains("fallback") })
            click("switcher-tab-artifacts")
            assertTrue(nodes().any { it.text().contains("fixture.apk") })
            assertTrue(loads.isEmpty())
        }
    }
}
