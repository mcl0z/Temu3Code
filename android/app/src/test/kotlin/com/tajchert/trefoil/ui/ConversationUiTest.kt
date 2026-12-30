package com.tajchert.trefoil.ui

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import com.tajchert.trefoil.core.session.ComposerDraft
import com.tajchert.trefoil.core.session.ComposerDraftKey
import com.tajchert.trefoil.ui.settings.AppLanguageMode
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.junit4.createComposeRule
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.ThreadSearchHit
import java.time.Instant
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConversationUiTest {
    @get:Rule val compose = createComposeRule()

    private fun clickLabeled(label: String) = SemanticsMatcher("onClickLabel == $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }

    @Test fun artifactBadgeIsPresentWhileTimelineIsDeferred() {
        val sliding = mutableStateOf(true)
        val state = ClientState(selectedThreadId = "fixture", messages = listOf(
            ConversationMessage("a", "assistant", "Download /build/app.apk"),
            ConversationMessage("b", "assistant", "Download /build/app.apk and /build/other.zip"),
        ))
        compose.setContent {
            CompositionLocalProvider(LocalDeferConversationTimeline provides sliding.value) {
                MaterialTheme { Conversation(state, {}, {}, { _, _, _ -> }) }
            }
        }
        val button = compose.onNodeWithTag("conversation-artifacts-button")
        button.assertIsDisplayed().assert(hasContentDescription("2", substring = true))
        val before = button.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { sliding.value = false }
        button.assertIsDisplayed().assert(hasContentDescription("2", substring = true))
        assertEquals(before, button.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun failedCommandStaysCollapsedUntilTheEntryIsOpened() {
        val activity = mutableStateOf(ToolActivity("command", "Run", kind = "command_execution", status = "running", input = "check"))
        compose.setContent { MaterialTheme { WorkGroup(listOf(activity.value), live = true) } }
        compose.runOnIdle { activity.value = activity.value.copy(status = "completed", output = "failure output", exitCode = 2) }
        compose.onNodeWithText("failure output").assertDoesNotExist()
        compose.onNode(clickLabeled("Expand details")).performClick()
        compose.onNodeWithText("failure output").assertIsDisplayed()
        compose.onNodeWithText("exit 2").assertIsDisplayed()
    }

    @Test fun liveRunningEntryShowsTheLiveLabelAndHidesOnceTheRunIsNotLive() {
        val running = ToolActivity("command", "Run", kind = "command_execution", status = "running", input = "check")
        val live = mutableStateOf(true)
        compose.setContent { MaterialTheme { WorkGroup(listOf(running), live = live.value) } }
        compose.onNodeWithText(liveWorkLabel(running)).assertExists()
        compose.runOnIdle { live.value = false }
        compose.onNodeWithText(liveWorkLabel(running)).assertDoesNotExist()
    }

    @Test fun commandRowShowsItsLabelAndOpensTheFullCommand() {
        val read = ToolActivity("one", "Run", kind = "command_execution", status = "completed", input = "cd /x && cat notes.md", exitCode = 1)
        compose.setContent { MaterialTheme { WorkGroup(listOf(read)) } }
        compose.onNode(hasContentDescription("Ran cat, tool call failed")).assertExists()
        compose.onNode(clickLabeled("Expand details")).performClick()
        compose.onNodeWithText("$ cd /x && cat notes.md").assertIsDisplayed()
    }

    @Test fun runningCommandInAnOpenLiveGroupDoesNotReadAsDone() {
        val done = ToolActivity("one", "Run", kind = "command_execution", status = "completed", input = "make", exitCode = 0)
        val running = ToolActivity("two", "Run", kind = "command_execution", status = "running", input = "ls")
        compose.setContent { MaterialTheme { WorkGroup(listOf(done, running), live = true, initiallyExpanded = true) } }
        compose.onAllNodesWithText("Running ls").assertCountEquals(2)
        compose.onNodeWithText("Ran ls").assertDoesNotExist()
    }

    @Test fun failedGroupHeaderHasNoAutoExpansionAndDescribesTheFailure() {
        val first = ToolActivity("one", "Run", kind = "command_execution", status = "completed", input = "first", output = "first output", exitCode = 1)
        val second = ToolActivity("two", "Run", kind = "command_execution", status = "completed", input = "second", output = "second output", exitCode = 1)
        compose.setContent { MaterialTheme { WorkGroup(listOf(first, second)) } }
        compose.onNode(hasContentDescription("tool call failed", substring = true)).assertExists()
        compose.onNodeWithText("first output").assertDoesNotExist()
        compose.onNode(clickLabeled("Expand work details")).performClick()
        compose.onNodeWithText("first output").assertDoesNotExist()
        compose.onAllNodes(clickLabeled("Expand details")).assertCountEquals(2)
    }

    @Test fun staleRunningGroupSignalsUnknownOutcomeOnTheCollapsedHeader() {
        val done = ToolActivity("one", "Run", kind = "command_execution", status = "completed", input = "first", exitCode = 0)
        val stale = ToolActivity("two", "Run", kind = "command_execution", status = "running", input = "second")
        compose.setContent { MaterialTheme { WorkGroup(listOf(done, stale)) } }
        compose.onNodeWithText("Ran 2 commands · outcome unknown").assertExists()
        compose.onNode(hasContentDescription("Ran 2 commands, outcome unknown")).assertExists()
    }

    @Test fun liveRunningGroupHasNoUnknownOutcomeSignal() {
        val done = ToolActivity("one", "Run", kind = "command_execution", status = "completed", input = "first", exitCode = 0)
        val running = ToolActivity("two", "Run", kind = "command_execution", status = "running", input = "second")
        compose.setContent { MaterialTheme { WorkGroup(listOf(done, running), live = true) } }
        compose.onNode(hasContentDescription("outcome unknown", substring = true)).assertDoesNotExist()
        compose.onNodeWithText("outcome unknown", substring = true).assertDoesNotExist()
    }

    @Test fun staleRunningSingleEntryStillSignalsUnknownOutcome() {
        val stale = ToolActivity("two", "Run", kind = "command_execution", status = "running", input = "second")
        compose.setContent { MaterialTheme { WorkGroup(listOf(stale)) } }
        compose.onNodeWithText("· outcome unknown").assertExists()
    }

    @Test fun expandableRowsAnnounceStateAndKeepDiffStatsInTheirDescription() {
        val edit = ToolActivity("edit", "File change", kind = "file_change", status = "completed", fileName = "a.kt", diffStr = "--- a\n+++ b\n+one\n+two\n-three")
        compose.setContent { MaterialTheme { WorkGroup(listOf(edit)) } }
        val row = hasContentDescription("Changed 1 file, +2 −1")
        compose.onNode(row).assertExists()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).assertExists()
        compose.onNode(clickLabeled("Expand details")).performClick()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded")).assertExists()
        compose.onNode(row).assertExists()
    }

    @Test fun groupHeaderAnnouncesExpandedState() {
        val first = ToolActivity("one", "Run", kind = "command_execution", status = "completed", input = "first", exitCode = 0)
        val second = ToolActivity("two", "Run", kind = "command_execution", status = "completed", input = "second", exitCode = 0)
        compose.setContent { MaterialTheme { WorkGroup(listOf(first, second)) } }
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).assertExists()
        compose.onNode(clickLabeled("Expand work details")).performClick()
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).assertCountEquals(2)
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded")).assertExists()
    }

    @Test fun rowsWithoutDetailAnnounceNoState() {
        val plain = ToolActivity("plain", "Run", kind = "command_execution", status = "completed", exitCode = 0)
        compose.setContent { MaterialTheme { WorkGroup(listOf(plain)) } }
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).assertCountEquals(0)
    }

    @Test fun entryDescriptionCombinesFailureStaleAndStats() {
        assertNull(entryDescription("Ran a", false, false, null))
        assertEquals("Ran a, tool call failed", entryDescription("Ran a", true, false, null))
        assertEquals("Ran a, outcome unknown", entryDescription("Ran a", false, true, null))
        assertEquals("a.kt, +3 −1", entryDescription("a.kt", false, false, 3 to 1))
        assertEquals("a.kt, tool call failed, outcome unknown, +3 −1", entryDescription("a.kt", true, true, 3 to 1))
    }

    @Test fun runningEntryThatCompletesReplacesItsCachedLabel() {
        val activity = mutableStateOf(ToolActivity("p", "mcp__t3-code__html_preview", kind = "dynamic_tool", status = "running"))
        compose.setContent { MaterialTheme { WorkGroup(listOf(activity.value), live = true) } }
        compose.onNodeWithText("Previewing an HTML page").assertExists()
        compose.runOnIdle { activity.value = activity.value.copy(status = "completed") }
        compose.onNodeWithText("Previewing an HTML page").assertDoesNotExist()
        compose.onNodeWithText("Previewed an HTML page").assertExists()
        compose.runOnIdle { activity.value = activity.value.copy(output = """{"isError":true}""") }
        compose.onNodeWithText("Previewed an HTML page").assertDoesNotExist()
        compose.onNodeWithText("Failed to preview an HTML page").assertExists()
        compose.onNode(hasContentDescription("Failed to preview an HTML page, tool call failed")).assertExists()
    }

    @Test fun rosterOnlyAgentRendersInlineAndOpensSheetUntilItSettles() {
        val agent = Subagent("a", "fixture", status = "running", driver = "codex", title = "Explore code")
        val state = mutableStateOf(ClientState(selectedThreadId = "fixture", subagents = listOf(agent)))
        var opened = false
        compose.setContent { MaterialTheme { Conversation(state.value, {}, {}, { _, _, _ -> }, onOpenAgents = { opened = true }) } }
        compose.onNode(clickLabeled("Open Explore code")).performClick()
        compose.runOnIdle { assertTrue(opened); state.value = state.value.copy(subagents = listOf(agent.copy(status = "completed"))) }
        compose.onNodeWithTag("subagent-row-a").assertDoesNotExist()
    }

    @Test fun activeTurnShowsWorkingHeaderInlineAgentAndWaitingRowInsteadOfWorkingFooter() {
        val agent = Subagent("s", "fixture", runId = "run", status = "running", driver = "claudeAgent", title = "Investigate crash", childThreadId = "child",
            progress = "Running ./gradlew lint")
        val state = ClientState(selectedThreadId = "fixture", activeRunId = "run", subagents = listOf(agent),
            messages = listOf(ConversationMessage("u", "user", "Why does lint crash?", ordinal = 1, runId = "run")),
            activities = listOf(ToolActivity("item", "Subagent", kind = "subagent", status = "running", runId = "run", ordinal = 2, subagentId = "s")))
        var openedThread: String? = null
        compose.setContent { MaterialTheme { Conversation(state, {}, {}, { _, _, _ -> }, onOpenThread = { openedThread = it }) } }
        compose.onNodeWithTag("working-header").assertExists()
        compose.onNodeWithText("Running gradlew").assertExists()
        compose.onNodeWithText("Waiting on a subagent").assertExists()
        compose.onNode(hasText("1 subagent")).assertDoesNotExist()
        compose.onNode(clickLabeled("Open Investigate crash")).performClick()
        compose.runOnIdle { assertEquals("child", openedThread) }
    }

    @Test fun draftWaitsForNewServerMessageAndNeverResendsOnReconnection() {
        val state = mutableStateOf(ClientState(selectedThreadId = "fixture", canWrite = true, connection = ConnectionStatus.Connected,
            messages = listOf(ConversationMessage("old", "user", "Hello"))))
        val sends = mutableListOf<String>()
        compose.setContent { MaterialTheme { Conversation(state.value, { sends += it }, {}, { _, _, _ -> }) } }
        compose.onNodeWithText("Reply…").performTextInput("Hello")
        compose.onNodeWithContentDescription("Send message").performClick()
        compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
        compose.runOnIdle { state.value = state.value.copy(connection = ConnectionStatus.Disconnected, canWrite = false) }
        compose.runOnIdle { state.value = state.value.copy(connection = ConnectionStatus.Connected, canWrite = true) }
        compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(listOf("Hello"), sends)
            state.value = state.value.copy(messages = state.value.messages + ConversationMessage("new", "user", "Hello"))
        }
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    @Test fun backArrowBadgesOtherWaitingThreadsAndNamesThemForAccessibility() {
        val count = mutableStateOf(2)
        compose.setContent { MaterialTheme { Conversation(ClientState(selectedThreadId = "fixture"), {}, {}, { _, _, _ -> }, onBack = {}, otherNeedsYou = count.value) } }
        compose.onNodeWithContentDescription("Back to threads, 2 threads need you").assertExists()
        count.value = 0
        compose.onNodeWithContentDescription("Back to threads").assertExists()
        compose.onNodeWithContentDescription("Back to threads, 2 threads need you").assertDoesNotExist()
    }

    @Test fun noBackArrowMeansNoBadgeOnWideLayouts() {
        compose.setContent { MaterialTheme { Conversation(ClientState(selectedThreadId = "fixture"), {}, {}, { _, _, _ -> }, onBack = null, otherNeedsYou = 2) } }
        compose.onNodeWithContentDescription("Back to threads, 2 threads need you").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back to threads").assertDoesNotExist()
    }

    @Test fun disconnectedConversationDisablesApprovalAndSendButRetainsDraftEditing() {
        compose.setContent { MaterialTheme { Conversation(ClientState(selectedThreadId = "fixture", requests = listOf(RuntimeRequest("approval", "Run fixture command"))), {}, {}, { _, _, _ -> }) } }
        compose.onNodeWithText("Reply…").performTextInput("Draft")
        compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
        compose.onNodeWithText("Allow").assertIsNotEnabled()
        compose.onNodeWithText("Deny").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).assertTextEquals("Draft")
    }

    @Test fun pendingQuestionsAreAnsweredInAskQuestionCardAndLeaveComposerIntact() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val request = RuntimeRequest("ask", "Before I tag", questions = listOf(Question("name", "Release name?"), Question("branch", "Which branch?", options = listOf("main", "dev"))))
            val requests = mutableStateOf(listOf(request))
            val sent = mutableListOf<String>()
            val answers = mutableListOf<Triple<String, Map<String, List<String>>, Map<String, String>>>()
            compose.setContent {
                CompositionLocalProvider(LocalPendingAnswerUi provides PendingAnswerUi(onAnswer = { id, chosen, typed -> answers += Triple(id, chosen, typed) })) {
                    MaterialTheme {
                        Conversation(ClientState(selectedThreadId = "fixture", canWrite = true, connection = ConnectionStatus.Connected, requests = requests.value),
                            { sent += it }, {}, { _, _, _ -> })
                    }
                }
            }
            // Normal composer stays available without being hijacked.
            compose.onNodeWithText("Reply…").assertExists()
            compose.onNodeWithText("Next").assertIsNotEnabled()
            compose.onNodeWithText("Your answer").performTextInput(" Trefoil 1.0 ")
            compose.onNodeWithText("Next").assertIsEnabled().performClick()
            compose.onNodeWithText("Submit").assertIsNotEnabled()
            compose.onNodeWithText("dev").performClick()
            compose.onNodeWithText("Submit").assertIsEnabled().performClick()
            assertEquals(listOf(Triple("ask", mapOf("branch" to listOf("dev")), mapOf("name" to "Trefoil 1.0"))), answers)
            assertTrue(sent.isEmpty())
            // Held: a second tap sends nothing more.
            compose.onNodeWithText("Submit").assertIsNotEnabled()
            requests.value = emptyList()
            compose.onNodeWithText("Reply…").assertExists()
            compose.onNodeWithContentDescription("Send message").assertExists()
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun quickRepliesSendOnceThroughTheAnswerPathAndLeaveOtherApprovalsAlone() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val choice = RuntimeRequest("pick", "Which suite?", questions = listOf(Question("q", "Pick one", options = listOf("Unit", "All"))))
            val approval = RuntimeRequest("approval", "Run fixture command")
            val pending = mutableStateOf(emptySet<String>())
            val answers = mutableListOf<Pair<String, Map<String, List<String>>>>()
            val responds = mutableListOf<String>()
            compose.setContent {
                CompositionLocalProvider(LocalPendingAnswerUi provides PendingAnswerUi(
                    onAnswer = { id, chosen, _ -> answers += id to chosen },
                    pendingIds = pending.value,
                )) {
                    MaterialTheme {
                        Conversation(ClientState(selectedThreadId = "fixture", canRead = true, canWrite = true, connection = ConnectionStatus.Connected, requests = listOf(choice, approval)),
                            {}, {}, { id, _, _ -> responds += id })
                    }
                }
            }
            // Choices are inline in the timeline, so the later approval can push them off screen.
            val timeline = compose.onNodeWithTag("conversation-timeline")
            timeline.performScrollToNode(hasText("Unit"))
            compose.onNodeWithText("Unit").performClick()
            compose.onNodeWithText("All").performClick()
            assertEquals(listOf("pick" to mapOf("q" to listOf("Unit"))), answers)
            assertTrue(responds.isEmpty())
            // The view model takes the hold over; the unrelated approval stays usable.
            pending.value = setOf("pick")
            compose.onNodeWithText("All").assertIsNotEnabled()
            timeline.performScrollToNode(hasText("Allow once"))
            compose.onNodeWithText("Allow once").assertIsEnabled()
            // A failure frees it at once.
            pending.value = emptySet()
            timeline.performScrollToNode(hasText("All"))
            compose.onNodeWithText("All").assertIsEnabled().performClick()
            assertEquals("All", answers.last().second["q"]?.single())
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun completedResponseDisclosureKeepsFinalAnswerAndRevealsIntermediateWork() {
        val state = ClientState(selectedThreadId = "fixture", messages = listOf(
            ConversationMessage("c", "assistant", "Checking the fixture", runId = "r", ordinal = 0),
            ConversationMessage("a", "assistant", "The result is ready", runId = "r", ordinal = 2)),
            activities = listOf(ToolActivity("t", "Read file", "fixture.txt", status = "completed", runId = "r", ordinal = 1)))
        compose.setContent { MaterialTheme { Conversation(state, {}, {}, { _, _, _ -> }) } }
        compose.onNodeWithText("The result is ready").assertExists()
        compose.onNodeWithText("Checking the fixture").assertDoesNotExist()
        compose.onNodeWithContentDescription("Expand completed work").performClick()
        compose.onNodeWithText("Checking the fixture").assertExists()
        compose.onNodeWithText(singleWorkLabel(ToolActivity("t", "Read file", "fixture.txt", status = "completed", runId = "r", ordinal = 1))).assertExists()
        compose.onNodeWithContentDescription("Collapse completed work").performClick()
        compose.onNodeWithText("Checking the fixture").assertDoesNotExist()
        compose.onNodeWithText("The result is ready").assertExists()
    }

    @Test fun failedCommandShowsItsInputOutputAndExitCodeOnceOpened() {
        compose.setContent { MaterialTheme { Conversation(ClientState(selectedThreadId = "fixture", activities = listOf(
            ToolActivity("command", "Run checks", kind = "command_execution", status = "completed", input = "./fixture-check", output = "Fixture failed", exitCode = 2))), {}, {}, { _, _, _ -> }) } }
        compose.onNodeWithText("$ ./fixture-check").assertDoesNotExist()
        compose.onNode(clickLabeled("Expand details")).performClick()
        compose.onNodeWithText("$ ./fixture-check").assertExists()
        compose.onNodeWithText("Fixture failed").assertExists()
        compose.onNodeWithText("exit 2").assertExists()
        compose.onNodeWithContentDescription("Copy activity").assertExists()
    }

    @Test fun omittedOutputLoadsOnlyOnExplicitConnectedRequest() {
        val state = mutableStateOf(ClientState(selectedThreadId = "fixture", canWrite = false, canRead = false, connection = ConnectionStatus.Connected,
            activities = listOf(ToolActivity("command", "Run checks", kind = "command_execution", status = "completed", input = "./fixture-check", outputOmitted = true))))
        val loads = mutableListOf<String>()
        compose.setContent { MaterialTheme { Conversation(state.value, {}, {}, { _, _, _ -> }, onLoadActivity = { loads += it }) } }
        compose.onNode(clickLabeled("Expand details")).performClick()
        // Connected but the projection is stale (not readable): no detail read.
        compose.onNodeWithText("Load output").assertIsNotEnabled()
        compose.runOnIdle { assertTrue(loads.isEmpty()); state.value = state.value.copy(canRead = true) }
        compose.onNodeWithText("Load output").performClick()
        compose.runOnIdle {
            assertEquals(listOf("command"), loads)
            state.value = state.value.copy(activities = state.value.activities.map { it.copy(outputOmitted = false, output = "Hydrated fixture") })
        }
        compose.onNodeWithText("Hydrated fixture").assertExists()
        compose.onNodeWithText("Load output").assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(connection = ConnectionStatus.Disconnected, canWrite = false, activities = state.value.activities.map { it.copy(outputOmitted = true, output = null) }) }
        compose.onNodeWithText("Load output").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(listOf("command"), loads) }
    }

    @Test fun structuredCommandDetailsDoNotRepeatTheLegacyAggregate() {
        compose.setContent { MaterialTheme { Conversation(ClientState(selectedThreadId = "fixture", activities = listOf(
            ToolActivity("command", "Run checks", detail = "./fixture-check\n\nfixture-output", kind = "command_execution", status = "completed", input = "./fixture-check", output = "fixture-output", exitCode = 0))), {}, {}, { _, _, _ -> }) } }
        compose.onNode(clickLabeled("Expand details")).performClick()
        compose.onAllNodesWithText("fixture-output", substring = true).assertCountEquals(1)
        compose.onNodeWithText("$ ./fixture-check").assertExists()
        compose.onNodeWithText("exit 0").assertDoesNotExist()
    }

    @Config(qualifiers = "w400dp-h860dp")
    @Test fun requestsRemainVisibleBesideCompletedWork() {
        compose.setContent { MaterialTheme { Conversation(ClientState(selectedThreadId = "fixture", canWrite = true,
            messages = listOf(ConversationMessage("a", "assistant", "Ready", runId = "r", ordinal = 1)),
            activities = listOf(ToolActivity("t", "Read file", status = "completed", runId = "r", ordinal = 0)),
            requests = listOf(RuntimeRequest("approval", "Review the next command"))), {}, {}, { _, _, _ -> }) } }
        val timeline = compose.onNodeWithTag("conversation-timeline")
        timeline.performScrollToNode(clickLabeled("Expand completed work"))
        compose.onNode(clickLabeled("Expand completed work")).assertExists()
        timeline.performScrollToNode(hasText("Review the next command"))
        compose.onNodeWithText("Review the next command").assertExists()
        timeline.performScrollToNode(hasText("Allow once"))
        compose.onNodeWithText("Allow once").assertIsEnabled()
    }

    @Test fun navigatingAwayRestoresDraftAndExpandedWorkWithinTheThreadStateProvider() {
        val selected = mutableStateOf("a")
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            MaterialTheme {
                holder.SaveableStateProvider(selected.value) {
                    Conversation(ClientState(selectedThreadId = selected.value,
                        activities = listOf(ToolActivity("tool", "Read file", status = "completed", output = "fixture output"))), {}, {}, { _, _, _ -> })
                }
            }
        }
        compose.onNodeWithText("Reply…").performTextInput("Keep my draft")
        compose.onNode(clickLabeled("Expand details")).performClick()
        compose.runOnIdle { selected.value = "b" }
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.onNodeWithText("fixture output").assertDoesNotExist()
        compose.runOnIdle { selected.value = "a" }
        compose.onNode(hasSetTextAction()).assertTextEquals("Keep my draft")
        compose.onNodeWithText("fixture output").assertExists()
    }

    @Test fun activityDetailsAreCollapsedUntilExpanded() {
        compose.setContent { MaterialTheme { Conversation(ClientState(selectedThreadId = "fixture", activities = listOf(ToolActivity("read", "Read file", status = "completed", output = "fixture output"))), {}, {}, { _, _, _ -> }) } }
        compose.onNodeWithText("fixture output").assertDoesNotExist()
        compose.onNode(clickLabeled("Expand details")).performClick()
        compose.onNodeWithText("fixture output").assertExists()
    }

    @Test fun activityWithoutDetailHasNoExpandControl() {
        val empty = ToolActivity("empty", "Read file", status = "completed")
        compose.setContent { MaterialTheme { WorkGroup(listOf(empty)) } }
        compose.onNodeWithText(singleWorkLabel(empty)).assertExists()
        compose.onNode(clickLabeled("Expand details")).assertDoesNotExist()
    }

    @Test fun completedCommandsStartCollapsedAndExpandOnClick() {
        val first = ToolActivity("one", "Run", kind = "command_execution", status = "completed", input = "first", output = "first output")
        val second = ToolActivity("two", "Run", kind = "command_execution", status = "completed", input = "second", output = "second output")
        compose.setContent { MaterialTheme { WorkGroup(listOf(first, second)) } }
        compose.onNodeWithText(workEntryLabel(first)).assertDoesNotExist()
        compose.onNode(clickLabeled("Expand work details")).performClick()
        compose.onNodeWithText(workEntryLabel(first)).assertExists()
        compose.onNodeWithText(workEntryLabel(second)).assertExists()
        compose.onNodeWithText("first output").assertDoesNotExist()
        compose.onAllNodes(clickLabeled("Expand details"))[0].performClick()
        compose.onNodeWithText("first output").assertExists()
    }

    private val longThread = ClientState(selectedThreadId = "fixture", canWrite = true, connection = ConnectionStatus.Connected,
        messages = (1..30).map { ConversationMessage("m$it", if (it % 2 == 0) "assistant" else "user", "Fixture message $it") })

    /** Shrinking the host stands in for the keyboard opening: both reduce the list viewport (Robolectric windows are 470dp tall). */
    private fun shrinkableConversation(): androidx.compose.runtime.MutableState<Int> {
        val height = mutableStateOf(460)
        compose.setContent { TrefoilTheme { Box(Modifier.width(390.dp).height(height.value.dp)) { Conversation(longThread, {}, {}, { _, _, _ -> }) } } }
        return height
    }

    private fun scrollRange() = compose.onNodeWithTag("conversation-timeline").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
    private fun atEnd() = scrollRange().let { it.value() >= it.maxValue() }

    @Test fun slideKeepsComposerAndLatestMessageAnchored() {
        val sliding = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalDeferConversationTimeline provides sliding.value) {
                TrefoilTheme {
                    Box(Modifier.width(390.dp).height(460.dp)) {
                        Conversation(longThread, {}, {}, { _, _, _ -> })
                    }
                }
            }
        }
        val capsule = compose.onNodeWithTag("composer-capsule", useUnmergedTree = true)
        val latest = compose.onNodeWithText("Fixture message 30")
        val templates = compose.onNodeWithTag("prompt-template-chips-row")
        val initialTemplates = templates.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val initialCapsule = capsule.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val initialMessage = latest.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { sliding.value = false }
        repeat(6) { frame ->
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            assertEquals("templates frame $frame", initialTemplates, templates.fetchSemanticsNode().boundsInRoot)
            assertEquals("composer frame $frame", initialCapsule, capsule.fetchSemanticsNode().boundsInRoot)
            assertEquals("message frame $frame", initialMessage, latest.fetchSemanticsNode().boundsInRoot)
        }
        compose.mainClock.autoAdvance = true
        compose.onNode(hasSetTextAction()).assertExists()
        assertTrue(atEnd())
    }

    @Test fun openingChatKeepsTallAnswerAtEndThroughPreviewAndHydration() {
        val sliding = mutableStateOf(true)
        val report = "Details about the fixture.\n\n".repeat(24) +
            "| Name | Result |\n| --- | --- |\n| First | Ready |\n| Second | Ready |\n\n" +
            "Download /build/example.apk\n\nEnd of report"
        fun snapshot(body: String) = longThread.copy(
            messages = longThread.messages.dropLast(1) + longThread.messages.last().copy(text = body),
        )
        val state = mutableStateOf(snapshot(report))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ThreadTitleHost(singlePane = true) {
                CompositionLocalProvider(LocalDeferConversationTimeline provides sliding.value) {
                    TrefoilTheme {
                        Box(Modifier.width(390.dp).height(460.dp)) {
                            Conversation(state.value, {}, {}, { _, _, _ -> })
                        }
                    }
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        val end = compose.onNodeWithText("End of report")
        val baseline = end.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("first frame", atEnd())
        fun checkFrames(phase: String) {
            repeat(8) { frame ->
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                assertEquals("$phase frame $frame", baseline, end.fetchSemanticsNode().boundsInRoot)
                assertTrue("$phase frame $frame", atEnd())
            }
        }
        compose.runOnUiThread { sliding.value = false }
        checkFrames("settle")
        compose.runOnUiThread { state.value = snapshot("Earlier paragraph.\n\n".repeat(10) + report) }
        checkFrames("hydrate")
        compose.mainClock.autoAdvance = true

        compose.onNodeWithTag("conversation-timeline").performTouchInput { swipeDown(startY = top + 50f, endY = bottom - 50f) }
        compose.waitForIdle()
        assertFalse(atEnd())
        compose.runOnIdle { state.value = snapshot(report + "\n\nAdditional content") }
        compose.waitForIdle()
        assertFalse("refresh must not pull a reader out of history", atEnd())
    }

    @Test fun openingChatKeepsBothSidesOfTheReplyGapAnchoredWhenRewindBecomesAvailable() {
        val messages = longThread.messages.mapIndexed { index, message ->
            if (index < 28) message else message.copy(runId = "turn", createdAt = "2026-01-01T12:34:00Z")
        }
        val cached = longThread.copy(messages = messages, canRead = false, canWrite = false, shellLoaded = true, shellLive = true)
        val state = mutableStateOf(cached)
        val sliding = mutableStateOf(true)
        val extras = ConversationExtrasUi(
            resolveRollbackTarget = { com.tajchert.trefoil.core.session.resolveRollbackTarget(messages, emptyList(), it) },
            onRollbackCheckpoint = { _, _ -> Result.success(Unit) },
        )
        compose.setContent {
            CompositionLocalProvider(LocalDeferConversationTimeline provides sliding.value, LocalConversationExtras provides extras) {
                TrefoilTheme {
                    Box(Modifier.width(390.dp).height(460.dp)) {
                        Conversation(state.value, {}, {}, { _, _, _ -> })
                    }
                }
            }
        }
        val prompt = compose.onNodeWithText("Fixture message 29")
        val reply = compose.onNodeWithText("Fixture message 30")
        val rewind = compose.onNodeWithTag("rewind-message-m29")
        val promptBefore = prompt.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val replyBefore = reply.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        rewind.assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        fun checkFrames(phase: String) {
            repeat(5) { frame ->
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                val promptNow = prompt.fetchSemanticsNode().boundsInRoot
                val replyNow = reply.fetchSemanticsNode().boundsInRoot
                assertEquals("$phase gap frame $frame", replyBefore.top - promptBefore.bottom, replyNow.top - promptNow.bottom, 0.5f)
                assertEquals("$phase prompt frame $frame", promptBefore, promptNow)
                assertEquals("$phase reply frame $frame", replyBefore, replyNow)
            }
        }
        compose.runOnUiThread { sliding.value = false }
        checkFrames("full history")
        compose.runOnUiThread { state.value = cached.copy(canRead = true, canWrite = true) }
        checkFrames("writable")
        rewind.assertIsDisplayed()
        compose.runOnUiThread { state.value = state.value.copy(busy = true) }
        checkFrames("busy")
        rewind.assertDoesNotExist()
        compose.mainClock.autoAdvance = true
    }

    @Test fun openingChatKeepsThePromptTicksWhenLongToolCommentaryIsFolded() {
        val sliding = mutableStateOf(true)
        val state = longThread.copy(
            messages = longThread.messages.mapIndexed { i, m -> m.copy(ordinal = i) } +
                ConversationMessage("prompt", "user", "Last prompt", runId = "r", ordinal = 30) +
                (31..49).map { ConversationMessage("c$it", "assistant", "Step $it", runId = "r", ordinal = it) } +
                ConversationMessage("final", "assistant", "Final reply", runId = "r", ordinal = 51),
            activities = listOf(ToolActivity("tool", "Read", status = "completed", runId = "r", ordinal = 50)),
        )
        compose.setContent {
            CompositionLocalProvider(LocalDeferConversationTimeline provides sliding.value) {
                TrefoilTheme {
                    Box(Modifier.width(390.dp).height(460.dp)) {
                        Conversation(state, {}, {}, { _, _, _ -> })
                    }
                }
            }
        }
        val prompt = compose.onNodeWithText("Last prompt")
        val reply = compose.onNodeWithText("Final reply")
        val promptBefore = prompt.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val replyBefore = reply.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { sliding.value = false }
        compose.waitForIdle()
        assertEquals(promptBefore, prompt.fetchSemanticsNode().boundsInRoot)
        assertEquals(replyBefore, reply.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun syncingOnlyChangesTheHeaderAndKeepsTheLatestMessageAnchored() {
        val syncing = longThread.copy(shellLoaded = true, shellLive = true, canRead = false, canWrite = false)
        val live = syncing.copy(canRead = true, canWrite = true)
        val state = mutableStateOf(syncing)
        val templates = PromptTemplatesUi(templates = listOf(PromptTemplate("sample", "Example", "Test", sendImmediately = true)))
        compose.setContent {
            CompositionLocalProvider(LocalPromptTemplates provides templates) {
                TrefoilTheme {
                    Box(Modifier.width(390.dp).height(460.dp)) {
                        Conversation(state.value, {}, {}, { _, _, _ -> })
                    }
                }
            }
        }
        val capsule = compose.onNodeWithTag("composer-capsule", useUnmergedTree = true)
        val latest = compose.onNodeWithText("Fixture message 30")
        val chip = compose.onNodeWithTag("prompt-template-chip:sample")
        val status = compose.onNodeWithTag("conversation-header-syncing")
        val before = listOf(capsule, latest, chip).map { it.assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        val header = status.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(header.bottom < before[1].top)
        chip.assertIsNotEnabled()
        compose.mainClock.autoAdvance = false
        for (next in listOf(live, syncing.copy(connection = ConnectionStatus.Reconnecting), syncing, live)) {
            compose.runOnUiThread { state.value = next }
            repeat(6) { frame ->
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                compose.onNodeWithTag("composer-syncing-notice").assertDoesNotExist()
                compose.onNodeWithTag("composer-connecting-notice").assertDoesNotExist()
                assertEquals("frame $frame", before, listOf(capsule, latest, chip).map { it.fetchSemanticsNode().boundsInRoot })
            }
            if (next.canWrite) {
                status.assertDoesNotExist()
                chip.assertIsEnabled()
            } else {
                status.assertIsDisplayed()
                chip.assertIsNotEnabled()
            }
        }
        compose.mainClock.autoAdvance = true
    }

    @Test fun keyboardAndRowChangesDoNotPutTheTimelineInTitleLookahead() {
        val height = mutableStateOf(340)
        val rising = mutableStateOf(false)
        val generation = mutableStateOf(0)
        var normalMeasures = 0
        var predictiveMeasures = 0
        val viewport = Modifier.followOpeningKeyboard({ rising.value }, { true })
        val probe = Modifier.layout { measurable, constraints ->
            if (isLookingAhead) predictiveMeasures++ else normalMeasures++
            val child = measurable.measure(constraints)
            layout(child.width, child.height) { child.placeRelative(0, 0) }
        }
        compose.setContent {
            ThreadTitleHost(singlePane = true) {
                val list = rememberLazyListState(initialFirstVisibleItemIndex = 79)
                Box(Modifier.width(300.dp).height(height.value.dp).then(viewport), propagateMinConstraints = true) {
                    val batch = generation.value
                    LazyColumn(state = list) {
                        items(80, key = { if (it < 79) "$batch:$it" else "last" }) {
                            Box(probe.height(if ((it + batch) % 2 == 0) 44.dp else 72.dp).width(280.dp))
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        for (h in listOf(305, 270, 231, 200, 340, 290, 245, 200, 340)) {
            compose.runOnIdle {
                rising.value = h in 201..339
                height.value = h
                generation.value++
            }
        }
        compose.runOnIdle {
            assertTrue(normalMeasures > 0)
            assertEquals("a title transition must never give recycled message rows a second placement pass", 0, predictiveMeasures)
        }
    }

    @Test fun keyboardRiseMovesAPinnedViewportWithoutRemeasuringItsContents() {
        val height = mutableStateOf(420)
        val rising = mutableStateOf(false)
        val pinned = mutableStateOf(true)
        var measures = 0
        val viewport = Modifier.followOpeningKeyboard({ rising.value }, { pinned.value })
        val content = Modifier.layout { measurable, constraints ->
            measures++
            val child = measurable.measure(constraints)
            layout(child.width, child.height) { child.placeRelative(0, 0) }
        }
        compose.setContent {
            Box(Modifier.width(300.dp).height(height.value.dp).testTag("viewport").then(viewport), propagateMinConstraints = true) {
                Box(content) {
                    Box(Modifier.align(androidx.compose.ui.Alignment.BottomStart).width(40.dp).height(30.dp).testTag("tail"))
                }
            }
        }
        fun checkBottom() {
            val bottom = compose.onNodeWithTag("viewport").fetchSemanticsNode().boundsInRoot.bottom
            assertEquals(bottom, compose.onNodeWithTag("tail").fetchSemanticsNode().boundsInRoot.bottom, 0.5f)
        }
        checkBottom()
        val before = measures
        for (step in 1..12) {
            compose.runOnIdle { rising.value = true; height.value = 420 - step * 10 }
            checkBottom()
        }
        assertEquals("only placement changes during IME motion", before, measures)
        compose.runOnIdle { rising.value = false }
        checkBottom()
        assertEquals("measure once at final height", before + 1, measures)
        compose.runOnIdle { rising.value = true; pinned.value = false; height.value = 260 }
        checkBottom()
        assertEquals("readers must get a normal viewport", before + 2, measures)
    }

    @Test fun keyboardRiseSettleDoesNotFlashLazyColumnForOneFrame() {
        val height = mutableStateOf(600)
        val rising = mutableStateOf(false)
        lateinit var list: androidx.compose.foundation.lazy.LazyListState
        compose.setContent {
            list = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = 39)
            val viewport = androidx.compose.runtime.remember(list) {
                Modifier.followOpeningKeyboard(
                    opening = { rising.value },
                    pinned = { androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { list.canScrollBackward && !list.canScrollForward } },
                    onSettleShrink = { shrinkPx -> alignLazyListToShrinkBottom(list, shrinkPx) },
                )
            }
            Box(Modifier.width(300.dp).height(height.value.dp).testTag("viewport").then(viewport), propagateMinConstraints = true) {
                androidx.compose.foundation.lazy.LazyColumn(
                    state = list,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 72.dp, bottom = 18.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                ) {
                    items(40) { idx ->
                        Box(Modifier.width(280.dp).height(48.dp).testTag("item-$idx"))
                    }
                }
            }
        }
        compose.waitForIdle()
        val bottomPadPx = with(compose.density) { 18.dp.toPx() }
        fun tailBottom() = compose.onNodeWithTag("item-39").fetchSemanticsNode().boundsInRoot.bottom
        fun viewportBottom() = compose.onNodeWithTag("viewport").fetchSemanticsNode().boundsInRoot.bottom
        assertEquals(viewportBottom() - bottomPadPx, tailBottom(), 1.5f)

        // Simulate IME rising across several frames without any bottom-follow effect running.
        for (step in 1..10) {
            compose.runOnIdle {
                rising.value = true
                height.value = 600 - step * 25
            }
            assertEquals("step $step must stay pinned", viewportBottom() - bottomPadPx, tailBottom(), 1.5f)
        }
        // Final frame: IME finishes opening (rising -> false) and viewport settles at 350dp.
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { rising.value = false }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(
            "tail must not jump downward on the settle frame when followOpeningKeyboard releases height",
            viewportBottom() - bottomPadPx,
            tailBottom(),
            1.5f,
        )
        compose.mainClock.autoAdvance = true
    }

    @Test fun keyboardOpeningKeepsLatestMessageVisibleWhenFollowingTheBottom() {
        val height = shrinkableConversation()
        compose.waitForIdle()
        assertTrue(atEnd())
        compose.onNodeWithText("Reply…").performClick()
        compose.runOnIdle { height.value = 300 }
        compose.waitForIdle()
        assertTrue("list should stay pinned to the latest message", atEnd())
        compose.onNodeWithText("Fixture message 30").assertIsDisplayed()
        compose.onNodeWithText("Latest").assertDoesNotExist()
    }

    @Test fun keyboardOpeningKeepsScrolledPositionWhenReadingHistory() {
        val height = shrinkableConversation()
        compose.onNodeWithTag("conversation-timeline").performTouchInput { swipeDown(startY = top + 50f, endY = bottom - 50f) }
        compose.waitForIdle()
        assertFalse(atEnd())
        val before = scrollRange().value()
        compose.onNodeWithText("Reply…").performClick()
        compose.runOnIdle { height.value = 300 }
        compose.waitForIdle()
        assertEquals(before, scrollRange().value())
        compose.onNodeWithText("Latest").assertIsDisplayed()
    }

    @Test fun stopStaysEnabledThroughBriefRefreshGapsButNotThroughOutages() {
        val live = ClientState(selectedThreadId = "fixture", canWrite = true, canRead = true, canWriteThreads = true, connection = ConnectionStatus.Connected,
            activeRunId = "run", canStop = true, messages = listOf(ConversationMessage("m", "assistant", "Working")))
        val state = mutableStateOf(live)
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { Conversation(state.value, {}, {}, { _, _, _ -> }) } }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription("Stop").assertIsEnabled()
        // An agent event: the projection refetches for a moment while the connection stays healthy.
        state.value = live.copy(canWrite = false, canRead = false); compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithContentDescription("Stop").assertIsEnabled()
        compose.onNodeWithText("Read only · reconnect to continue").assertDoesNotExist()
        state.value = live; compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithContentDescription("Stop").assertIsEnabled()
        // A refresh that never lands eventually reads as stale.
        state.value = live.copy(canWrite = false, canRead = false); compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithContentDescription("Stop").assertIsNotEnabled()
        // A real outage disables immediately.
        state.value = live; compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithContentDescription("Stop").assertIsEnabled()
        state.value = live.copy(canWrite = false, canRead = false, canWriteThreads = false, connection = ConnectionStatus.Reconnecting); compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription("Stop").assertIsNotEnabled()
    }

    @Test fun htmlRenderEntryReachesCardAsOwnRow() {
        val render = HtmlRenderReference("attachment-1", "Chart", 300)
        val state = ClientState(
            connection = ConnectionStatus.Connected, canWrite = true,
            projects = listOf(Project("p", "backend")), threads = listOf(ThreadSummary("t", "p", "Thread")), selectedThreadId = "t",
            messages = listOf(ConversationMessage("u", "user", "Draw", runId = "r", ordinal = 0), ConversationMessage("a", "assistant", "Done", runId = "r", ordinal = 3)),
            activities = listOf(
                ToolActivity("t1", "Read", kind = "file_read", status = "completed", runId = "r", ordinal = 1),
                ToolActivity("h", "mcp__t3-code__html_render", kind = "dynamic_tool", status = "completed", runId = "r", ordinal = 2, htmlRender = render)),
            runs = listOf(ConversationRun("r", "completed", completedAt = "2026-11-06T10:00:00Z")))
        compose.setContent { TrefoilTheme(darkTheme = true) { Box(Modifier.width(390.dp).height(844.dp)) { Conversation(state, {}, {}, { _, _, _ -> }, onBack = {}) } } }
        compose.onNodeWithTag("html-render:h").assertExists()
        compose.onAllNodesWithTag("html-render:h").assertCountEquals(1)
    }

    private val runningThread get() = ClientState(selectedThreadId = "fixture", canWrite = true, connection = ConnectionStatus.Connected, activeRunId = "run", canStop = true,
        environment = SavedEnvironment("env", "Env", "https://e.test", "t"),
        messages = listOf(ConversationMessage("old", "user", "Start", runId = "run")))

    private class Sent { val submissions = mutableListOf<Pair<ComposerSubmission, FollowUpMode?>>() }

    @Test fun queuedFollowUpClearsTheConfirmationWaitWithoutATimelineMessage() {
        val state = mutableStateOf(runningThread.copy(canSteer = true))
        val sent = Sent()
        compose.setContent { MaterialTheme { Conversation(state.value, {}, {}, { _, _, _ -> }, submitMessage = { s, m -> sent.submissions += s to m }) } }
        compose.onNodeWithText("Steer or queue a message…").performTextInput("Then open the PR.")
        compose.onNodeWithContentDescription("Steer message").performClick()
        // Optimistic bubble enters the list immediately while the composer clears without a confirmation banner.
        compose.onNodeWithText("Waiting for server confirmation…").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.onNodeWithTag("optimistic-user-message").assertExists()
        compose.onNodeWithTag("msg-delivery-sending", useUnmergedTree = true).assertExists()
        compose.runOnIdle {
            assertEquals(listOf("Then open the PR." to FollowUpMode.Steer), sent.submissions.map { it.first.text to it.second })
            state.value = state.value.copy(queuedMessages = listOf(QueuedMessage("q", "qm", "Then open the PR.")))
        }
        compose.onNodeWithTag("optimistic-user-message").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    @Test fun anOlderIdenticalQueuedMessageMovingIntoTheTimelineDoesNotConfirmANewSend() {
        val older = QueuedMessage("q0", "qm0", "again")
        val state = mutableStateOf(runningThread.copy(queuedMessages = listOf(older)))
        compose.setContent { MaterialTheme { Conversation(state.value, {}, {}, { _, _, _ -> }, submitMessage = { _, _ -> }) } }
        compose.onNodeWithText("Queue a message…").performTextInput("again")
        compose.onNodeWithContentDescription("Queue message").performClick()
        compose.runOnIdle { state.value = state.value.copy(queuedMessages = emptyList(), messages = state.value.messages + ConversationMessage("qm0", "user", "again")) }
        compose.onNodeWithTag("optimistic-user-message").assertExists()
    }

    private fun submitAndCapture(outcomes: androidx.compose.runtime.MutableState<Map<String, SendOutcome>>, consumed: MutableList<String> = mutableListOf(), sent: Sent = Sent(), state: ClientState = runningThread, text: String = "later"): Sent {
        compose.setContent { MaterialTheme { Conversation(state, {}, {}, { _, _, _ -> }, submitMessage = { s, m -> sent.submissions += s to m },
            sendOutcomes = outcomes.value, onConsumeSendOutcome = { consumed += it }) } }
        compose.onNodeWithText("Queue a message…").performTextInput(text)
        compose.onNodeWithContentDescription("Queue message").performClick()
        return sent
    }

    @Test fun anAcceptedOutcomeForTheSubmissionClearsTheWaitAndIsConsumed() {
        val outcomes = mutableStateOf<Map<String, SendOutcome>>(emptyMap()); val consumed = mutableListOf<String>()
        val sent = submitAndCapture(outcomes, consumed)
        compose.onNodeWithTag("optimistic-user-message").assertExists()
        compose.runOnIdle { outcomes.value = mapOf(sent.submissions.single().first.id to SendOutcome.Accepted) }
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        // An acknowledgement can precede the server row. Keep the bubble until that row
        // arrives or the three-second grace period ends, without touching the new draft.
        compose.onNodeWithTag("optimistic-user-message").assertExists()
        compose.mainClock.advanceTimeBy(3_100L)
        compose.onNodeWithTag("optimistic-user-message").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.runOnIdle { assertEquals(listOf(sent.submissions.single().first.id), consumed) }
    }

    @Test fun anotherSubmissionsOutcomeNeverSettlesThisOne() {
        val outcomes = mutableStateOf<Map<String, SendOutcome>>(emptyMap())
        submitAndCapture(outcomes)
        compose.runOnIdle { outcomes.value = mapOf("env:other:x" to SendOutcome.Accepted, "env:other:y" to SendOutcome.Failed) }
        compose.onNodeWithTag("optimistic-user-message").assertExists()
    }

    @Test fun aFailedOutcomeFreesTheComposerAndKeepsTheText() {
        val outcomes = mutableStateOf<Map<String, SendOutcome>>(emptyMap())
        val sent = submitAndCapture(outcomes)
        compose.runOnIdle { outcomes.value = mapOf(sent.submissions.single().first.id to SendOutcome.Failed) }
        compose.onNodeWithTag("optimistic-user-message").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("later")))
    }

    @Test fun anOutcomeThatArrivedWhileTheComposerWasGoneSettlesItOnReturn() {
        val outcomes = mutableStateOf<Map<String, SendOutcome>>(emptyMap())
        val restoration = androidx.compose.ui.test.junit4.StateRestorationTester(compose)
        val sent = Sent()
        restoration.setContent { MaterialTheme { Conversation(runningThread, {}, {}, { _, _, _ -> }, submitMessage = { s, m -> sent.submissions += s to m }, sendOutcomes = outcomes.value) } }
        compose.onNodeWithText("Queue a message…").performTextInput("later")
        compose.onNodeWithContentDescription("Queue message").performClick()
        compose.onNodeWithTag("optimistic-user-message").assertExists()
        compose.runOnIdle { outcomes.value = mapOf(sent.submissions.single().first.id to SendOutcome.Failed) }
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("optimistic-user-message").assertDoesNotExist()
    }

    @Test fun typingAfterSubmitKeepsTheTextWhenTheSendIsAccepted() {
        val outcomes = mutableStateOf<Map<String, SendOutcome>>(emptyMap())
        val sent = submitAndCapture(outcomes)
        compose.onNode(hasSetTextAction()).performTextInput("and more")
        compose.runOnIdle { outcomes.value = mapOf(sent.submissions.single().first.id to SendOutcome.Accepted) }
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("and more")))
        // An acknowledgement can precede the server row. Keep the bubble until that row
        // arrives or the three-second grace period ends, without touching the new draft.
        compose.onNodeWithTag("optimistic-user-message").assertExists()
        compose.mainClock.advanceTimeBy(3_100L)
        compose.onNodeWithTag("optimistic-user-message").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("and more")))
    }

    @Test fun anotherClientsIdenticalQueuedMessageDoesNotDiscardTheSubmissionSoALaterFailureRestoresTheText() {
        val outcomes = mutableStateOf<Map<String, SendOutcome>>(emptyMap())
        val state = mutableStateOf(runningThread)
        val sent = Sent()
        compose.setContent { MaterialTheme { Conversation(state.value, {}, {}, { _, _, _ -> }, submitMessage = { s, m -> sent.submissions += s to m }, sendOutcomes = outcomes.value) } }
        compose.onNodeWithText("Queue a message…").performTextInput("later")
        compose.onNodeWithContentDescription("Queue message").performClick()
        // Someone else queued the same text: the projection looks like a confirmation and frees the composer.
        compose.runOnIdle { state.value = state.value.copy(queuedMessages = listOf(QueuedMessage("other", "other-msg", "later"))) }
        compose.onNodeWithTag("optimistic-user-message").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        // Our own send then fails: the text comes back.
        compose.runOnIdle { outcomes.value = mapOf(sent.submissions.single().first.id to SendOutcome.Failed) }
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("later")))
    }

    @Test fun aFailureNeverOverwritesTextTheUserTypedAfterAPrematureConfirmation() {
        val outcomes = mutableStateOf<Map<String, SendOutcome>>(emptyMap())
        val state = mutableStateOf(runningThread)
        val sent = Sent()
        compose.setContent { MaterialTheme { Conversation(state.value, {}, {}, { _, _, _ -> }, submitMessage = { s, m -> sent.submissions += s to m }, sendOutcomes = outcomes.value) } }
        compose.onNodeWithText("Queue a message…").performTextInput("later")
        compose.onNodeWithContentDescription("Queue message").performClick()
        compose.runOnIdle { state.value = state.value.copy(queuedMessages = listOf(QueuedMessage("other", "other-msg", "later"))) }
        compose.onNode(hasSetTextAction()).performTextInput("something new")
        compose.runOnIdle { outcomes.value = mapOf(sent.submissions.single().first.id to SendOutcome.Failed) }
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("something new")))
    }

    @Test fun heldQueueWithNoRowsStillOffersResume() {
        var resumed = 0
        val state = runningThread.copy(queueHeld = true, queuedMessages = emptyList())
        compose.setContent { MaterialTheme { Conversation(state, {}, {}, { _, _, _ -> }, onResumeQueue = { resumed++ }) } }
        compose.onNodeWithText("Queue paused").assertExists()
        compose.onNodeWithText("Resume").performClick()
        compose.runOnIdle { assertEquals(1, resumed) }
    }

    @Test fun noStripWhenNothingIsQueuedOrHeld() {
        compose.setContent { MaterialTheme { Conversation(runningThread, {}, {}, { _, _, _ -> }) } }
        compose.onNodeWithTag("queued-strip").assertDoesNotExist()
    }

    @Test fun queueControlsAreDisabledWhileAQueueOperationIsInFlight() {
        val state = runningThread.copy(canSteer = true, queueHeld = true, queuedMessages = listOf(QueuedMessage("q1", "m1", "First", canSendNow = true)))
        val busy = mutableStateOf(emptySet<String>())
        compose.setContent { MaterialTheme { Conversation(state, {}, {}, { _, _, _ -> }, queueOperationKeys = busy.value) } }
        compose.onNodeWithText("Resume").assertIsEnabled()
        compose.runOnIdle { busy.value = setOf(stopKey("env", "fixture")) }
        compose.onNodeWithText("Resume").assertIsNotEnabled()
        compose.onNodeWithText("Send now").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Remove queued message").assertIsNotEnabled()
        compose.runOnIdle { busy.value = emptySet() }
        compose.onNodeWithText("Resume").assertIsEnabled()
    }

    @Test fun aLongQueueIsCappedAndScrollsSoTheComposerStaysOnScreen() {
        val rows = (1..8).map { QueuedMessage("q$it", "m$it", "Queued $it", canSendNow = true) }
        compose.setContent { MaterialTheme { Conversation(runningThread.copy(canSteer = true, queuedMessages = rows), {}, {}, { _, _, _ -> }) } }
        val density = compose.density
        val strip = compose.onNodeWithTag("queued-strip").fetchSemanticsNode().size.height
        assertTrue("strip $strip px stays within the cap plus chrome", strip <= with(density) { (QUEUE_STRIP_MAX_HEIGHT + 24.dp).roundToPx() })
        compose.onNodeWithText("Steer or queue a message…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Stop").assertIsDisplayed()
    }


    @Test fun submissionCarriesTheEnvironmentAndThreadItWasMadeFor() {
        val outcomes = mutableStateOf<Map<String, SendOutcome>>(emptyMap())
        val sent = submitAndCapture(outcomes)
        val submission = sent.submissions.single().first
        assertEquals("env", submission.environmentId); assertEquals("fixture", submission.threadId)
        assertTrue(submission.id.startsWith("env:fixture:"))
    }

    @Test fun longPressOffersQueueAlongsideTheSteerDefault() {
        val sent = Sent()
        compose.setContent { MaterialTheme { Conversation(runningThread.copy(canSteer = true), {}, {}, { _, _, _ -> }, submitMessage = { s, m -> sent.submissions += s to m }) } }
        compose.onNodeWithText("Steer or queue a message…").performTextInput("later")
        compose.onNodeWithContentDescription("Steer message").performTouchInput { longClick() }
        compose.onNodeWithText("Redirect the running turn now").assertExists()
        compose.onNodeWithText("Queue message").performClick()
        compose.runOnIdle { assertEquals(listOf<FollowUpMode?>(FollowUpMode.Queue), sent.submissions.map { it.second }) }
    }

    @Test fun theMenuClosesWhenTheRunEnds() {
        val state = mutableStateOf(runningThread.copy(canSteer = true))
        compose.setContent { MaterialTheme { Conversation(state.value, {}, {}, { _, _, _ -> }, submitMessage = { _, _ -> }) } }
        compose.onNodeWithText("Steer or queue a message…").performTextInput("later")
        compose.onNodeWithContentDescription("Steer message").performTouchInput { longClick() }
        compose.onNodeWithText("Redirect the running turn now").assertExists()
        compose.runOnIdle { state.value = state.value.copy(activeRunId = null, canStop = false, canSteer = false) }
        compose.onNodeWithText("Redirect the running turn now").assertDoesNotExist()
        compose.onNodeWithContentDescription("Send message").assertExists()
    }

    @Test fun queuedStripRoutesSendNowAndRemoveAndResume() {
        val steered = mutableListOf<String>(); val cancelled = mutableListOf<String>(); var resumed = 0
        val state = runningThread.copy(canSteer = true, queueHeld = true, queuedMessages = listOf(QueuedMessage("q1", "m1", "First", canSendNow = true), QueuedMessage("q2", "m2", "Second", canSendNow = true)))
        compose.setContent { MaterialTheme { Conversation(state, {}, {}, { _, _, _ -> }, onSteerQueued = { steered += it }, onCancelQueued = { cancelled += it }, onResumeQueue = { resumed++ }) } }
        compose.onNodeWithText("Queue paused").assertExists()
        compose.onNodeWithText("Resume").performClick()
        compose.onAllNodesWithText("Send now")[1].performClick()
        compose.onAllNodesWithContentDescription("Remove queued message")[0].performClick()
        compose.runOnIdle { assertEquals(1, resumed); assertEquals(listOf("q2"), steered); assertEquals(listOf("q1"), cancelled) }
    }

    @Test fun sendNowFollowsEachRowsEligibilityNotTheRunsSteerability() {
        val state = runningThread.copy(canSteer = true, queuedMessages = listOf(
            QueuedMessage("q1", "m1", "First", canSendNow = false), QueuedMessage("q2", "m2", "Second", canSendNow = true)))
        compose.setContent { MaterialTheme { Conversation(state, {}, {}, { _, _, _ -> }) } }
        compose.onAllNodesWithText("Send now")[0].assertIsNotEnabled()
        compose.onAllNodesWithText("Send now")[1].assertIsEnabled()
        compose.onNodeWithText("Queue paused").assertDoesNotExist()
    }

    @Test fun anIneligibleRowStaysDisabledEvenWhenWritesAreOn() {
        val state = runningThread.copy(canSteer = true, queuedMessages = listOf(QueuedMessage("q1", "m1", "First")))
        compose.setContent { MaterialTheme { Conversation(state, {}, {}, { _, _, _ -> }) } }
        compose.onNodeWithText("Send now").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Remove queued message").assertIsEnabled()
    }

    @Test fun aSubmissionRestoredAfterProcessDeathIsSettledAsFailedAndKeepsItsText() {
        val restoration = androidx.compose.ui.test.junit4.StateRestorationTester(compose)
        val inFlight = mutableStateOf(emptySet<String>())
        val sent = Sent()
        restoration.setContent { MaterialTheme { Conversation(runningThread, {}, {}, { _, _, _ -> }, submitMessage = { s, m -> sent.submissions += s to m }, sendsInFlight = inFlight.value) } }
        compose.onNodeWithText("Queue a message…").performTextInput("later")
        compose.onNodeWithContentDescription("Queue message").performClick()
        compose.onNodeWithTag("optimistic-user-message").assertExists()
        // The fresh process knows neither an outcome nor an in-flight record for the restored id.
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("optimistic-user-message").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("later")))
        compose.onNodeWithContentDescription("Queue message").assertIsEnabled()
    }

    @Test fun aRestoredSubmissionThatIsStillInFlightKeepsWaiting() {
        val restoration = androidx.compose.ui.test.junit4.StateRestorationTester(compose)
        val inFlight = mutableStateOf(emptySet<String>())
        val sent = Sent()
        restoration.setContent { MaterialTheme { Conversation(runningThread, {}, {}, { _, _, _ -> }, submitMessage = { s, m -> sent.submissions += s to m }, sendsInFlight = inFlight.value) } }
        compose.onNodeWithText("Queue a message…").performTextInput("later")
        compose.onNodeWithContentDescription("Queue message").performClick()
        compose.runOnIdle { inFlight.value = setOf(sent.submissions.single().first.id) }
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("optimistic-user-message").assertExists()
    }

    @Test fun auxiliaryStopButtonRemainsClickableWhileTypingInRunningThread() {
        var stops = 0
        compose.setContent { MaterialTheme { Conversation(runningThread, {}, { stops++ }, { _, _, _ -> }) } }
        compose.onNodeWithTag("composer-auxiliary-stop").assertDoesNotExist()
        compose.onNodeWithText("Queue a message…").performTextInput("draft follow up")
        compose.onNodeWithTag("composer-auxiliary-stop").assertExists().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, stops) }
    }

    @Test fun assistantDeliverablesStayHiddenUntilActiveTurnEnds() {
        val runningState = runningThread.copy(
            runs = listOf(ConversationRun("run", "running", turnEnded = false)),
            messages = listOf(
                ConversationMessage("u1", "user", "Build apk", runId = "run", ordinal = 0),
                ConversationMessage("a1", "assistant", "Done: `/fixture/temu3code-release.apk`", runId = "run", ordinal = 1, streaming = false),
            ),
        )
        val state = mutableStateOf(runningState)
        compose.setContent { TrefoilTheme { Conversation(state.value, {}, {}, { _, _, _ -> }) } }
        compose.onNodeWithText("temu3code-release.apk").assertDoesNotExist()
        compose.runOnIdle {
            state.value = runningState.copy(
                activeRunId = null,
                canStop = false,
                runs = listOf(ConversationRun("run", "completed", turnEnded = true)),
            )
        }
        compose.onNodeWithText("temu3code-release.apk").assertExists()
    }

    @Test fun queueActionsFollowTheRawWriteStateNotTheGracePeriod() {
        val live = runningThread.copy(canSteer = true, canRead = true, canWriteThreads = true, queueHeld = true, queuedMessages = listOf(QueuedMessage("q1", "m1", "First", canSendNow = true)))
        val state = mutableStateOf(live)
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { Conversation(state.value, {}, {}, { _, _, _ -> }) } }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Resume").assertIsEnabled()
        state.value = live.copy(canWrite = false, canRead = false); compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("Resume").assertIsNotEnabled()
        compose.onNodeWithText("Send now").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Remove queued message").assertIsNotEnabled()
    }

    @Test fun stopIsDisabledWhileThisThreadsStopIsInFlight() {
        val state = mutableStateOf(runningThread)
        var stops = 0
        val pending = mutableStateOf(emptySet<String>())
        compose.setContent { MaterialTheme { Conversation(state.value, {}, { stops++ }, { _, _, _ -> }, stopPendingKeys = pending.value) } }
        compose.onNodeWithContentDescription("Stop").assertIsEnabled()
        compose.runOnIdle { pending.value = setOf(stopKey("env", "fixture")) }
        compose.onNodeWithContentDescription("Stop").assertIsNotEnabled()
        compose.runOnIdle { pending.value = setOf(stopKey("env", "other")) }
        compose.onNodeWithContentDescription("Stop").assertIsEnabled()
        compose.onNodeWithContentDescription("Stop").performClick()
        compose.runOnIdle { assertEquals(1, stops) }
    }

    /** Regression: a launched draft's composer kept its submission, so the project's next draft waited forever and refused to send. */
    @Test fun aSecondDraftInTheSameProjectStartsWithAFreshComposer() {
        val base = ClientState(connection = ConnectionStatus.Connected, canWrite = true, environment = SavedEnvironment("env", "Env", "https://e.test", "t"),
            projects = listOf(Project("p", "backend")), models = listOf(ModelOption("codex", "gpt-a", "Model A")))
        val first = ThreadDraft("p", base.models[0])
        val draft = mutableStateOf<ThreadDraft?>(first)
        val state = mutableStateOf(base)
        val sends = mutableListOf<String>()
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            MaterialTheme {
                val d = draft.value
                holder.SaveableStateProvider("env:${if (d != null) draftComposerKey(d) else state.value.selectedThreadId}") {
                    Conversation(state.value, { sends += it }, {}, { _, _, _ -> }, draft = d)
                }
            }
        }
        compose.onNodeWithText("What should the agent do?").performTextInput("First task")
        compose.onNodeWithContentDescription("Send message").performClick()
        compose.onNodeWithTag("optimistic-user-message").assertExists()
        // The launch is accepted: the draft clears and its thread opens, so the draft composer never sees the message.
        compose.runOnIdle {
            draft.value = null
            state.value = base.copy(threads = listOf(ThreadSummary(first.threadId, "p", "First")), selectedThreadId = first.threadId,
                messages = listOf(ConversationMessage("m1", "user", "First task")))
        }
        compose.runOnIdle { draft.value = ThreadDraft("p", base.models[0]); state.value = base }
        compose.onNodeWithTag("optimistic-user-message").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.onNodeWithText("What should the agent do?").performTextInput("Second task")
        compose.onNodeWithContentDescription("Send message").performClick()
        compose.runOnIdle { assertEquals(listOf("First task", "Second task"), sends) }
    }

    @Test fun phoneUserBubbleShrinkWrapsShortMessagesAndCapsLongOnes() {
        val longText = "This is a deliberately long message that must wrap across multiple lines. ".repeat(12)
        compose.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Column(Modifier.width(360.dp)) {
                    MessageRow(ConversationMessage("short", "user", "Hi"), stacked = false, showMetadata = false)
                    MessageRow(ConversationMessage("long", "user", longText), stacked = false, showMetadata = false)
                }
            }
        }
        val bubbles = compose.onAllNodesWithTag("user-message-bubble")
        bubbles.assertCountEquals(2)
        val shortWidth = bubbles[0].getUnclippedBoundsInRoot().width
        val longWidth = bubbles[1].getUnclippedBoundsInRoot().width
        // Short message shrink-wraps well below the 86% cap (~309.6dp on 360dp).
        assertTrue("Expected short bubble to shrink-wrap, was $shortWidth", shortWidth < 150.dp)
        // Long message wraps at ~86% of 360dp (~309.6dp) instead of filling 100%.
        assertTrue("Expected long bubble wider than short, was $longWidth vs $shortWidth", longWidth > 250.dp)
        assertTrue("Expected long bubble capped at 86%, was $longWidth", longWidth <= 312.dp)
    }

    @Test fun assistantActionBarShowsForkButtonAndPassesRunId() {
        val forkedRunIds = mutableListOf<String?>()
        val state = ClientState(
            connection = ConnectionStatus.Connected,
            canWrite = true,
            threads = listOf(ThreadSummary("t1", "p", "Main thread", latestUserMessageAt = "2026-12-14T10:00:00Z")),
            selectedThreadId = "t1",
            messages = listOf(
                ConversationMessage("u1", "user", "Build a feature", runId = "run-7"),
                ConversationMessage("a1", "assistant", "Done building the feature.", runId = "run-7"),
                ConversationMessage("a2", "assistant", "Legacy answer without run id.", runId = null),
            ),
        )
        compose.setContent {
            CompositionLocalProvider(
                LocalConversationExtras provides ConversationExtrasUi(
                    onForkThread = { runId ->
                        forkedRunIds += runId
                        Result.success("forked-thread")
                    },
                ),
            ) {
                MaterialTheme {
                    Conversation(state, {}, {}, { _, _, _ -> })
                }
            }
        }
        compose.onNodeWithTag("fork-message-a1", useUnmergedTree = true).assertExists().performClick()
        compose.onNodeWithTag("fork-message-a2", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("run-7"), forkedRunIds) }
    }

    @Test fun assistantActionBarHidesForkButtonWhenNotWritable() {
        val state = ClientState(
            connection = ConnectionStatus.Connected,
            canWrite = false,
            threads = listOf(ThreadSummary("t1", "p", "Main thread")),
            selectedThreadId = "t1",
            messages = listOf(
                ConversationMessage("a1", "assistant", "Done.", runId = "run-7"),
            ),
        )
        compose.setContent {
            CompositionLocalProvider(
                LocalConversationExtras provides ConversationExtrasUi(
                    onForkThread = { Result.success("forked-thread") },
                ),
            ) {
                MaterialTheme {
                    Conversation(state, {}, {}, { _, _, _ -> })
                }
            }
        }
        compose.onNodeWithTag("fork-message-a1", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun composerShowsContextWindowRingAndOpensDetailDialogWithCompact() {
        val sent = mutableListOf<String>()
        val state = ClientState(
            connection = ConnectionStatus.Connected,
            canWrite = true,
            threads = listOf(ThreadSummary("t1", "p", "Main thread")),
            selectedThreadId = "t1",
            messages = listOf(ConversationMessage("u1", "user", "Hi")),
            contextWindow = ContextWindowUsage(
                usedTokens = 84_000L,
                maxTokens = 200_000L,
                remainingTokens = 116_000L,
                usedPercentage = 42f,
                remainingPercentage = 58f,
                inputTokens = 80_000L,
                cachedInputTokens = 60_000L,
                outputTokens = 4_000L,
                autoCompactThreshold = 160_000L,
            ),
        )
        compose.setContent {
            MaterialTheme {
                Conversation(state, { sent += it }, {}, { _, _, _ -> })
            }
        }
        // Header leading split-pill segment renders the context ring; tapping opens the detail sheet/popover & compacts.
        compose.onNodeWithTag("header-context-ring", useUnmergedTree = true).assertExists().performClick()
        compose.onNodeWithTag("context-window-detail-dialog", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("84k / 200k", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("context-window-compact-button", useUnmergedTree = true).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("/compact"), sent) }
    }

    @Test fun composerHidesContextWindowRingWhenUnavailable() {
        val state = ClientState(
            connection = ConnectionStatus.Connected,
            canWrite = true,
            threads = listOf(ThreadSummary("t1", "p", "Main thread")),
            selectedThreadId = "t1",
            contextWindow = null,
        )
        compose.setContent {
            MaterialTheme {
                Conversation(state, {}, {}, { _, _, _ -> })
            }
        }
        compose.onNodeWithTag("header-context-ring", useUnmergedTree = true).assertDoesNotExist()
    }

    private class ReplyDraft(initial: String) {
        var stored: String = initial
        fun ui() = ComposerDraftUi(
            get = { key -> ComposerDraft(key, stored, updatedAtMillis = 1L) },
            updateText = { _, text -> stored = text },
            loaded = true,
        )
    }

    private fun asking(vararg questions: Question) = ClientState(
        selectedThreadId = "fixture",
        canWrite = true,
        connection = ConnectionStatus.Connected,
        environment = SavedEnvironment("env", "Env", "https://e.test", "t"),
        requests = listOf(RuntimeRequest("ask", "Question", questions = questions.toList())),
    )

    @Test fun aCodexQuestionShowsWithoutItsMarkersAndCopiesAsWritten() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val text = "I recommend weekly.\n:::question_for_user{recommend=1}\n\nHow often?\n\n:::"
            var clipboard: androidx.compose.ui.platform.ClipboardManager? = null
            compose.setContent {
                clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                MaterialTheme {
                    Conversation(
                        ClientState(
                            selectedThreadId = "fixture",
                            messages = listOf(ConversationMessage("a", "assistant", text, ordinal = 0)),
                        ),
                        {},
                        {},
                        { _, _, _ -> },
                    )
                }
            }
            compose.onNodeWithText("How often?", substring = true).assertExists()
            compose.onAllNodesWithText(":::", substring = true).assertCountEquals(0)
            compose.onNodeWithContentDescription("Copy response").performClick()
            compose.runOnIdle { assertEquals(text, clipboard?.getText()?.text) }
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun expiredOutputSaysSoWithoutALoadButton() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val loads = mutableListOf<String>()
            compose.setContent {
                MaterialTheme {
                    Conversation(
                        ClientState(
                            selectedThreadId = "fixture",
                            canRead = true,
                            connection = ConnectionStatus.Connected,
                            activities = listOf(
                                ToolActivity(
                                    "tool",
                                    "Search",
                                    kind = "dynamic_tool",
                                    status = "completed",
                                    input = "fixture query",
                                    outputOmitted = true,
                                    outputExpired = true,
                                ),
                            ),
                        ),
                        {},
                        {},
                        { _, _, _ -> },
                        onLoadActivity = { loads += it },
                    )
                }
            }
            compose.onNode(clickLabeled("Expand details")).performClick()
            compose.onNodeWithText("fixture query").assertExists()
            compose.onNodeWithText("Output is no longer available.").assertExists()
            compose.onNodeWithText("Reload").assertDoesNotExist()
            compose.runOnIdle { assertTrue(loads.isEmpty()) }
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun expiredOutputNextToAShortenedBodySaysOnlyTheFullOneIsGone() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            compose.setContent {
                MaterialTheme {
                    Conversation(
                        ClientState(
                            selectedThreadId = "fixture",
                            canRead = true,
                            connection = ConnectionStatus.Connected,
                            activities = listOf(
                                ToolActivity(
                                    "tool",
                                    "Search",
                                    kind = "dynamic_tool",
                                    status = "completed",
                                    input = "fixture query",
                                    output = "short body",
                                    outputExpired = true,
                                ),
                            ),
                        ),
                        {},
                        {},
                        { _, _, _ -> },
                    )
                }
            }
            compose.onNode(clickLabeled("Expand details")).performClick()
            compose.onNodeWithText("short body").assertExists()
            compose.onNodeWithText("Full output is no longer available.").assertExists()
            compose.onNodeWithText("Reload").assertDoesNotExist()
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun aQuestionThatClosesUnansweredReturnsItsTypedAnswersOnce() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val draft = ReplyDraft("Unsent reply")
            val open = asking(Question("name", "Name?"), Question("note", "Note?"))
            val state = mutableStateOf(open)
            compose.setContent { MaterialTheme { Conversation(state.value, {}, {}, { _, _, _ -> }, composerDrafts = draft.ui()) } }
            compose.onNodeWithTag("ask-question-custom-input").performTextInput(" Trefoil ")
            compose.onNodeWithText("Next question").performClick()
            compose.onNodeWithTag("ask-question-custom-input").performTextInput("ship it")
            // Missing from the list is not closed: the thread may be loading.
            compose.runOnIdle { state.value = open.copy(requests = emptyList()) }
            compose.runOnIdle { assertEquals("Unsent reply", draft.stored); state.value = open }
            compose.runOnIdle { state.value = open.copy(requests = emptyList(), unansweredRequestIds = setOf("ask", "older")) }
            compose.onNode(hasSetTextAction()).assertTextContains("Unsent reply\n\nTrefoil\n\nship it")
            compose.runOnIdle { assertEquals("Unsent reply\n\nTrefoil\n\nship it", draft.stored) }
            // A reload repeats the closed request.
            compose.runOnIdle { state.value = open.copy(requests = emptyList()) }
            compose.runOnIdle { state.value = open.copy(requests = emptyList(), unansweredRequestIds = setOf("ask")) }
            compose.runOnIdle { assertEquals("Unsent reply\n\nTrefoil\n\nship it", draft.stored) }
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun anAnswerSentToAQuestionThatClosedUnansweredComesBack() = assertEquals("Trefoil", draftAfterSentAnswer(unanswered = setOf("ask")))
    @Test fun anAnsweredQuestionLeavesTheDraftAlone() = assertEquals("", draftAfterSentAnswer(unanswered = emptySet()))
    private fun draftAfterSentAnswer(unanswered: Set<String>): String {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val draft = ReplyDraft("")
            val answers = mutableListOf<Map<String, String>>()
            val state = mutableStateOf(asking(Question("name", "Name?")))
            compose.setContent {
                CompositionLocalProvider(LocalPendingAnswerUi provides PendingAnswerUi(onAnswer = { _, _, typed -> answers += typed })) {
                    MaterialTheme { Conversation(state.value, {}, {}, { _, _, _ -> }, composerDrafts = draft.ui()) }
                }
            }
            compose.onNodeWithTag("ask-question-custom-input").performTextInput("Trefoil")
            compose.onNodeWithText("Submit answer").performClick()
            compose.runOnIdle {
                assertEquals(listOf(mapOf("name" to "Trefoil")), answers)
                state.value = state.value.copy(requests = emptyList(), unansweredRequestIds = unanswered)
            }
            return compose.runOnIdle { draft.stored }
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun anotherThreadsTypedAnswerStaysPutWhenThisOnesQuestionCloses() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val drafts = mutableStateMapOf<ComposerDraftKey, String>()
            val ui = ComposerDraftUi(
                get = { key -> drafts[key]?.let { ComposerDraft(key, it, updatedAtMillis = 1L) } },
                updateText = { key, text -> drafts[key] = text },
                loaded = true,
            )
            val first = asking(Question("name", "Name?"))
            val second = first.copy(selectedThreadId = "other", requests = emptyList())
            val state = mutableStateOf(first)
            compose.setContent {
                MaterialTheme {
                    val holder = rememberSaveableStateHolder()
                    holder.SaveableStateProvider(state.value.selectedThreadId!!) {
                        Conversation(state.value, {}, {}, { _, _, _ -> }, composerDrafts = ui)
                    }
                }
            }
            compose.onNodeWithTag("ask-question-custom-input").performTextInput("Trefoil")
            compose.runOnIdle { state.value = second.copy(unansweredRequestIds = setOf("else")) }
            compose.runOnIdle { assertTrue(drafts.values.all { it.isEmpty() }); state.value = first.copy(requests = emptyList(), unansweredRequestIds = setOf("ask")) }
            compose.runOnIdle {
                assertEquals("Trefoil", drafts[ComposerDraftKey.Reply("env", "fixture")])
                assertTrue(drafts[ComposerDraftKey.Reply("env", "other")].isNullOrEmpty())
            }
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun commandBridgeOpensFindBarAndHighlightsActiveMessage() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val triggers = ConversationCommandTriggers()
            val state = ClientState(
                environment = SavedEnvironment("env", "Fixture", "https://example.test", "fixture"),
                selectedThreadId = "t1",
                threads = listOf(ThreadSummary("t1", "p1", "Search thread")),
                projects = listOf(Project("p1", "Trefoil")),
                messages = listOf(
                    ConversationMessage("m1", "user", "First hello message", ordinal = 1),
                    ConversationMessage("m2", "assistant", "Second needle response", ordinal = 2),
                ),
            )
            compose.setContent {
                CompositionLocalProvider(LocalConversationCommandTriggers provides triggers) {
                    MaterialTheme { Conversation(state, {}, {}, { _, _, _ -> }) }
                }
            }
            compose.onNodeWithTag("thread-find-bar").assertDoesNotExist()
            compose.runOnIdle { triggers.requestOpenFind() }
            compose.onNodeWithTag("thread-find-bar").assertIsDisplayed()
            compose.onNodeWithTag("thread-find-input").performTextInput("needle")
            compose.waitUntil(timeoutMillis = 3_000L) {
                compose.onAllNodesWithTag("thread-find-hit-0").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("thread-find-hit-0").assertIsDisplayed()
            compose.onNodeWithTag("search-active-message-m2").assertExists()
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun findBarAutoLoadsEarlierHistoryWhenRemoteHitNotYetLoaded() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val triggers = ConversationCommandTriggers()
            var loadEarlierCalls = 0
            val messages = mutableStateOf(
                listOf(ConversationMessage("m2", "assistant", "Recent message", ordinal = 2)),
            )
            val history = mutableStateOf(
                ThreadHistoryState(threadId = "t1", supported = true, hasMore = true, load = HistoryLoadState.Idle),
            )
            val extras = ConversationExtrasUi(
                onSearchThreadMessages = { _, _ ->
                    listOf(ThreadSearchHit(messageId = "m1", snippet = "Older archived match", role = "user"))
                },
            )
            compose.setContent {
                val state = ClientState(
                    environment = SavedEnvironment("env", "Fixture", "https://example.test", "fixture"),
                    selectedThreadId = "t1",
                    threads = listOf(ThreadSummary("t1", "p1", "Paged thread")),
                    projects = listOf(Project("p1", "Trefoil")),
                    messages = messages.value,
                )
                CompositionLocalProvider(
                    LocalConversationCommandTriggers provides triggers,
                    LocalConversationExtras provides extras,
                ) {
                    MaterialTheme {
                        Conversation(
                            state,
                            {},
                            {},
                            { _, _, _ -> },
                            history = history.value,
                            onLoadEarlierHistory = {
                                loadEarlierCalls++
                                messages.value = listOf(
                                    ConversationMessage("m1", "user", "Older archived match", ordinal = 1),
                                ) + messages.value
                                history.value = history.value.copy(hasMore = false)
                            },
                        )
                    }
                }
            }
            compose.runOnIdle { triggers.requestOpenFind() }
            compose.onNodeWithTag("thread-find-input").performTextInput("archived")
            compose.waitUntil(timeoutMillis = 3_000L) {
                loadEarlierCalls > 0 && compose.onAllNodesWithTag("search-active-message-m1").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(1, loadEarlierCalls)
            compose.onNodeWithTag("search-active-message-m1").assertExists()
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun readOnlyInspectorBarDisplaysSubagentModelWhenProvided() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            compose.setContent {
                MaterialTheme {
                    ReadOnlyInspectorBar(
                        text = "Read-only here",
                        agent = InspectorBarAgent(modelLine = "Sonnet · High", driver = "claudeAgent", status = "Working"),
                    )
                }
            }
            compose.onNodeWithTag("inspector-readonly-bar").assertIsDisplayed()
            compose.onNodeWithText("Sonnet · High").assertIsDisplayed()
            compose.onNodeWithText("Working · Read-only here").assertIsDisplayed()
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun threadMarkdownExportBuildsCleanDocumentAndSafeEmojiFileName() {
        val thread = ThreadSummary(
            id = "t1",
            projectId = "p1",
            title = "Release / Plan: 🚀" + "🔥".repeat(50),
            branch = "feat/v0.41",
            model = "claude-sonnet-4-5",
            providerInstanceId = "inst-claude",
        )
        val state = ClientState(
            selectedThreadId = "t1",
            threads = listOf(thread),
            projects = listOf(Project("p1", "Temu3Code")),
            models = listOf(ModelOption("inst-claude", "claude-sonnet-4-5", "Claude Sonnet 4.5")),
            messages = listOf(
                ConversationMessage("u1", "user", "Please inspect build.gradle", ordinal = 1, runId = "r1"),
                ConversationMessage("empty", "assistant", "   ", ordinal = 2, runId = "r1"),
                ConversationMessage("a1", "assistant", "Found issue:\n```kotlin\nval x = 1", ordinal = 3, runId = "r1"),
            ),
            activities = listOf(
                ToolActivity("act1", "Run", kind = "command_execution", status = "completed", input = "./gradlew test", runId = "r1", exitCode = 0),
            ),
        )
        val exported = buildThreadMarkdownExport(
            state = state,
            thread = thread,
            isChinese = false,
            exportedAt = Instant.parse("2026-12-24T12:00:00Z"),
        )
        assertTrue(exported.suggestedFileName.endsWith(".md"))
        assertFalse(exported.suggestedFileName.contains('/'))
        assertFalse(exported.suggestedFileName.contains(':'))
        // Ensure takeSafeUtf16 did not leave a dangling high surrogate before ".md".
        val base = exported.suggestedFileName.removeSuffix(".md")
        assertFalse(base.last().isHighSurrogate())
        assertTrue(exported.content.contains("- **Project**: Temu3Code"))
        assertTrue(exported.content.contains("- **Branch**: `feat/v0.41`"))
        assertTrue(exported.content.contains("## User"))
        assertTrue(exported.content.contains("## Assistant"))
        assertTrue(exported.content.contains("Please inspect build.gradle"))
        assertTrue(exported.content.contains("```kotlin\nval x = 1\n```"))
        assertTrue(exported.content.contains("Command: `./gradlew test`"))
    }

    @Test fun anUnreadableThreadShowsTheServersReasonAndRetries() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val reason = "Thread fixture has an unreadable event"
            val failed = ClientState(
                selectedThreadId = "fixture",
                canWriteThreads = true,
                connection = ConnectionStatus.Connected,
                threadError = reason,
            )
            val state = mutableStateOf(failed)
            var retries = 0
            compose.setContent {
                MaterialTheme {
                    Conversation(state.value, {}, {}, { _, _, _ -> }, onRetryThread = { retries++ })
                }
            }
            compose.onNodeWithText("Couldn't load this conversation").assertIsDisplayed()
            compose.onNodeWithText("Nothing here yet").assertDoesNotExist()
            compose.onNodeWithText("Read only · reconnect to continue").assertDoesNotExist()
            compose.onNodeWithText(reason).assertIsDisplayed()
            compose.onNodeWithText("Retry").performClick()
            // Rows it already had stay below the reason.
            state.value = failed.copy(messages = listOf(ConversationMessage("m", "assistant", "Earlier answer")))
            compose.onNodeWithText("Earlier answer").assertIsDisplayed()
            compose.onNodeWithText(reason).assertIsDisplayed()
            compose.onNodeWithText("Retry").performClick()
            compose.runOnIdle { assertEquals(2, retries) }
        } finally {
            appLanguageOverride = prevLang
        }
    }

    @Test fun userDeliveryBadgesLabelSteeredCancelledAndNotSentMessages() {
        val prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
        try {
            val state = ClientState(
                selectedThreadId = "fixture",
                canRead = true,
                canWrite = true,
                connection = ConnectionStatus.Connected,
                messages = listOf(
                    ConversationMessage("s1", "user", "Adjust plan", inputIntent = "steer", itemStatus = "completed", ordinal = 1),
                    ConversationMessage("s2", "user", "Stopped steer", inputIntent = "steer", itemStatus = "cancelled", ordinal = 2),
                    ConversationMessage("f1", "user", "Failed send", itemStatus = "failed", ordinal = 3),
                ),
            )
            compose.setContent { MaterialTheme { Conversation(state, {}, {}, { _, _, _ -> }) } }
            compose.onNodeWithContentDescription("Steered the active turn").assertExists()
            compose.onNodeWithContentDescription("Stopped before the agent confirmed reading this. It may not have been delivered.").assertExists()
            compose.onNodeWithContentDescription("Not sent").assertExists()
        } finally {
            appLanguageOverride = prevLang
        }
    }
}
