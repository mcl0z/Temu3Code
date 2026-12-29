package com.tajchert.trefoil.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.ComposerDraft
import com.tajchert.trefoil.core.session.ComposerDraftKey
import com.tajchert.trefoil.ui.settings.AppLanguageMode
import org.junit.Assert.*
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComposerDraftUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val alpha = Project("p1", "alpha", "/a")
    private val beta = Project("p2", "beta", "/b")
    private fun newThread(env: String, project: String, text: String, at: Long) = ComposerDraft(ComposerDraftKey.NewThread(env, project), text, updatedAtMillis = at)
    private fun byKey(vararg drafts: ComposerDraft) = drafts.associateBy { it.key }

    @Test fun draftRowsShowOnlyThisEnvironmentWithContentAndKnownProjectsNewestFirst() {
        val drafts = byKey(
            newThread("e", "p1", "first", 1), newThread("e", "p2", "second", 2), newThread("e", "gone", "hidden", 3),
            newThread("other", "p1", "elsewhere", 4), newThread("e", "p1x", " ", 5), ComposerDraft(ComposerDraftKey.Reply("e", "t1"), "reply", updatedAtMillis = 6),
        )
        val projects = listOf(alpha, beta).associateBy { it.id }
        assertEquals(listOf("second", "first"), threadDraftRows(drafts, "e", projects, null).map { it.first.text })
        assertEquals(listOf("first"), threadDraftRows(drafts, "e", projects, "p1").map { it.first.text })
        assertEquals(listOf("second"), threadDraftRows(drafts, "e", projects, null, "BET").map { it.first.text })
    }

    @Test fun recentDraftIsTheNewestOneWithAKnownProject() {
        val drafts = byKey(newThread("e", "p1", "old", 1), newThread("e", "p2", "new", 2), newThread("e", "gone", "newest", 3))
        assertEquals("new", recentNewThreadDraft(drafts, "e", listOf(alpha, beta))?.text)
        assertNull(recentNewThreadDraft(drafts, "other", listOf(alpha, beta)))
    }

    @Test fun firstLineSkipsBlankLines() {
        assertEquals("Fix the bug", draftFirstLine(newThread("e", "p1", "\n  Fix the bug  \nmore", 1)))
    }

    @Test fun sheetOpenedFromAProjectPrefillsItsDraftAndWritesThrough() {
        val state = ClientState(environment = SavedEnvironment("e", "E", "https://e.test", "t"), projects = listOf(alpha, beta), models = listOf(ModelOption("codex", "gpt-5")))
        val written = mutableListOf<Pair<ComposerDraftKey, String>>()
        val drafts = byKey(newThread("e", "p2", "resume me", 1))
        val ui = ComposerDraftUi(drafts, update = { key, text, _, _, _, _, _ -> written += key to text })
        compose.setContent { TrefoilTheme { NewThreadSheetContent(state, {}, { _, _ -> }, composerDrafts = ui, openProjectId = "p2") } }
        compose.onNodeWithText("resume me").assertExists()
        assertTrue(written.isEmpty())
        compose.onNodeWithText("resume me").performTextInput("!")
        assertEquals(ComposerDraftKey.NewThread("e", "p2"), written.last().first)
        assertTrue(written.last().second.contains("resume me") && written.last().second.contains("!"))
    }

    @Test fun newThreadWritesTheChosenTierAndLaunchesWithAllOptions() {
        val tier = ModelOptionDescriptor.Select("serviceTier", "Service Tier", choices = listOf(
            ModelOptionChoice("default", "Standard", isDefault = true), ModelOptionChoice("priority", "Fast"),
        ))
        val model = ModelOption("codex", "astra", "Astra", descriptors = listOf(tier, ModelOptionDescriptor.Toggle("preview", "Preview")))
        val state = ClientState(environment = SavedEnvironment("e", "E", "https://e.test", "t"),
            projects = listOf(alpha), models = listOf(model), canWrite = true)
        val saved = newThread("e", "p1", "first prompt", 1).copy(modelInstanceId = "codex", model = "astra", modelOptions = mapOf("preview" to true))
        var written: ModelOptionValues? = null
        var started: ThreadDraft? = null
        val ui = ComposerDraftUi(byKey(saved), updateWithEnv = { _, _, _, _, _, _, _, _, options -> written = options })
        compose.setContent { TrefoilTheme {
            NewThreadSheetContent(state, {}, { draft, _ -> started = draft }, composerDrafts = ui, openProjectId = "p1")
        } }
        compose.onNodeWithContentDescription("Model: Astra").performClick()
        compose.onNodeWithTag("model-option-serviceTier").performClick()
        compose.onNodeWithContentDescription("Service Tier Fast").performClick()
        val expected = mapOf("serviceTier" to "priority", "preview" to true)
        compose.runOnIdle { assertEquals(expected, written) }
        compose.onNode(hasContentDescription("Close") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithContentDescription("Model: Astra · Fast").assertExists()
        compose.onNodeWithContentDescription("Start").performClick()
        compose.runOnIdle { assertEquals(expected, started?.modelOptions) }
    }

    @Test fun workspacePillStartsAtTheServerDefaultAndSavesTheChoice() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val state = ClientState(environment = SavedEnvironment("e", "E", "https://e.test", "t"), projects = listOf(alpha, beta), models = listOf(ModelOption("codex", "gpt-5")), defaultThreadEnvMode = ThreadEnvMode.Worktree)
            val written = mutableListOf<Pair<ComposerDraftKey, String?>>()
            val ui = ComposerDraftUi(emptyMap(), updateWithEnv = { key, _, _, _, _, _, _, envMode, _ -> written += key to envMode })
            compose.setContent { TrefoilTheme { NewThreadSheetContent(state, {}, { _, _ -> }, composerDrafts = ui, openProjectId = "p1") } }
            compose.onNodeWithContentDescription("Workspace: New worktree").performClick()
            compose.onNodeWithText("Current checkout").performClick()
            compose.onNodeWithContentDescription("Workspace: Current checkout").assertExists()
            assertEquals(ComposerDraftKey.NewThread("e", "p1") to "local", written.last())
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun sheetWritesNothingBeforeTheDraftsLoad() {
        val state = ClientState(environment = SavedEnvironment("e", "E", "https://e.test", "t"), projects = listOf(alpha, beta), models = listOf(ModelOption("codex", "gpt-5")))
        val written = mutableListOf<ComposerDraftKey>()
        val ui = ComposerDraftUi(emptyMap(), update = { key, _, _, _, _, _, _ -> written += key }, move = { _, _, _ -> written += ComposerDraftKey.NewThread("moved", ""); true }, loaded = false)
        compose.setContent { TrefoilTheme { NewThreadSheetContent(state, {}, { _, _ -> }, composerDrafts = ui, initiallyCollapsed = false) } }
        compose.onNodeWithText("What should the agent do?").assertIsNotEnabled()
        compose.onNodeWithText("beta").performClick()
        assertTrue(written.isEmpty())
    }

    @Test fun projectChangeCopiesADraftThatExistedBeforeTheSheet() {
        val state = ClientState(environment = SavedEnvironment("e", "E", "https://e.test", "t"), projects = listOf(alpha, beta), models = listOf(ModelOption("codex", "gpt-5")))
        val moves = mutableListOf<Triple<ComposerDraftKey, ComposerDraftKey, Boolean>>()
        val drafts = byKey(newThread("e", "p1", "older prompt", 1))
        val ui = ComposerDraftUi(drafts, move = { from, to, keep -> moves += Triple(from, to, keep); true })
        compose.setContent { TrefoilTheme { NewThreadSheetContent(state, {}, { _, _ -> }, composerDrafts = ui, openProjectId = "p1", initiallyCollapsed = false) } }
        compose.onNodeWithText("beta").performClick()
        assertEquals(listOf(Triple<ComposerDraftKey, ComposerDraftKey, Boolean>(ComposerDraftKey.NewThread("e", "p1"), ComposerDraftKey.NewThread("e", "p2"), true)), moves)
    }
}
