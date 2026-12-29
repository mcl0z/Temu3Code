package com.tajchert.trefoil.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.withRowUpdate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Thread switches lay the timeline out once, at its end, and reuse what the session kept for a revisited thread. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ThreadSwitchTest {
    @get:Rule val compose = createComposeRule()

    private val messages = (0 until 25).flatMap { i ->
        listOf(ConversationMessage("u$i", "user", "Prompt $i", ordinal = i * 2), ConversationMessage("a$i", "assistant", "Answer $i", ordinal = i * 2 + 1))
    }
    private val state = ClientState(
        connection = ConnectionStatus.Connected, canWrite = false, projects = listOf(Project("p", "app")),
        threads = listOf(ThreadSummary("t", "p", "Long thread")), selectedThreadId = "t", messages = messages,
    )

    @Test fun slideUsesCurrentActivitySnapshotEvenWhenMessagesAreUnchanged() {
        val memo = TimelineFoldMemo()
        val turn = listOf(
            ConversationMessage("u", "user", "Prompt", runId = "r", ordinal = 0),
            ConversationMessage("a", "assistant", "Answer", runId = "r", ordinal = 2),
        )
        val stale = memo.fold("t", turn, emptyList(), null, emptyList())
        val activities = listOf(ToolActivity("tool", "command_execution", "ls", runId = "r", ordinal = 1, status = "completed"))
        val preview = foldSlidePreviewTimeline(memo, "t", turn, activities, null, emptyList(), emptyList())
        val settled = memo.fold("t", turn, activities, null, emptyList())
        assertNotEquals(stale, settled)
        assertEquals(settled, preview)
    }

    @Test fun slideKeepsEarlierCompletedPlanBetweenPromptAndReply() {
        val plan = ToolActivity(
            "plan", "todo_list", "Plan", ordinal = 1, status = "completed", runId = "r",
            todoList = TodoListItem("plan", listOf(TodoStep("step", "Read", "completed"))),
        )
        val turns = listOf(
            ConversationMessage("u", "user", "Prompt", ordinal = 0, runId = "r"),
            ConversationMessage("a", "assistant", "Answer", ordinal = 2, runId = "r"),
            ConversationMessage("next", "user", "Next", ordinal = 3),
        )
        val activities = listOf(plan)
        assertNull(resolveDockedTodoActivity(activities, turns, null, emptyList()))
        val preview = foldSlidePreviewTimeline(null, "t", turns, activities, null, emptyList(), emptyList())
        val settled = foldConversationTimeline(conversationTimeline(turns, activities), null, emptyList())
        assertNotEquals(foldConversationTimeline(conversationTimeline(turns, emptyList()), null, emptyList()), settled)
        assertEquals(settled, preview)
    }

    @Test fun cachedRowsAreLaidOutAtTheEndInTheFirstFrame() {
        compose.mainClock.autoAdvance = false
        compose.setContent { TrefoilTheme { Box(Modifier.size(390.dp, 844.dp)) { Conversation(state, send = {}, interrupt = {}, respond = { _, _, _ -> }) } } }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Answer 24").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Prompt 15").fetchSemanticsNodes().isEmpty())
    }

    @Test fun firstRowsOfAnUncachedThreadLandAtTheEndInTheFrameTheyArrive() {
        var shown by mutableStateOf(state.copy(messages = emptyList()))
        compose.mainClock.autoAdvance = false
        compose.setContent { TrefoilTheme { Box(Modifier.size(390.dp, 844.dp)) { Conversation(shown, send = {}, interrupt = {}, respond = { _, _, _ -> }) } } }
        compose.mainClock.advanceTimeByFrame()
        shown = state
        // The first frame that shows any of the rows already shows the end, never the top first.
        var frames = 0
        while (compose.onAllNodes(hasText("Prompt", substring = true)).fetchSemanticsNodes().isEmpty() && frames++ < 10) compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Answer 24").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Prompt 15").fetchSemanticsNodes().isEmpty())
    }

    @Test fun foldMemoKeepsOneFoldPerThreadReusedForIdenticalRowsOnly() {
        val memo = TimelineFoldMemo(maxThreads = 2)
        val first = memo.fold("t", messages, emptyList(), null, emptyList())
        assertSame(first, memo.fold("t", messages, emptyList(), null, emptyList()))
        // Streaming deltas on another thread replace only that thread's entry: switching back still reuses "t"'s fold.
        val other = messages.take(2)
        repeat(5) { memo.fold("o", other.toList(), emptyList(), null, emptyList()) }
        assertEquals(setOf("t", "o"), memo.threadIds)
        assertSame(first, memo.fold("t", messages, emptyList(), null, emptyList()))
        // Equal rows that are not the session's instances are refolded, in place of the old entry.
        val refolded = memo.fold("t", messages.toList(), emptyList(), null, emptyList())
        assertEquals(first, refolded); assertNotSame(first, refolded)
        // Over the thread budget the least recently shown thread ("o") goes; over the row budget all but the newest.
        memo.fold("x", other, emptyList(), null, emptyList())
        assertEquals(setOf("t", "x"), memo.threadIds)
        val small = TimelineFoldMemo(maxRows = 10)
        small.fold("t", messages, emptyList(), null, emptyList()); small.fold("x", other, emptyList(), null, emptyList())
        assertEquals(setOf("x"), small.threadIds)
    }

    @Suppress("UNCHECKED_CAST")
    @Test fun restoredScrollPositionStartsAtTheEndOnlyWhileFollowing() {
        val following = followingListSaver { 40 } as Saver<LazyListState, Any>
        assertEquals(40, following.restore(listOf(3, 120))!!.firstVisibleItemIndex)
        val reading = followingListSaver { null } as Saver<LazyListState, Any>
        val restored = reading.restore(listOf(3, 120))!!
        assertEquals(3, restored.firstVisibleItemIndex)
        assertEquals(120, restored.firstVisibleItemScrollOffset)
    }

    @Test fun messageMetadataMatchesThePerRowRules() {
        val entries = listOf(
            ConversationEntry.Message(ConversationMessage("u1", "user", "a")),
            ConversationEntry.Message(ConversationMessage("u2", "user", "b"), stacked = true),
            ConversationEntry.Message(ConversationMessage("a1", "assistant", "first", runId = "r1")),
            ConversationEntry.Message(ConversationMessage("a2", "assistant", "last", runId = "r1")),
            ConversationEntry.Message(ConversationMessage("u3", "user", "c")),
            ConversationEntry.Message(ConversationMessage("a3", "assistant", "live", runId = "r2")),
            ConversationEntry.Message(ConversationMessage("a4", "assistant", "streaming", runId = "r3", streaming = true)),
        )
        val ids = messageMetadataIds(entries, entries.map { it.message }, activeRunId = "r2")
        assertEquals(setOf("u2", "a2", "u3"), ids)
        assertEquals(setOf("u2", "a2", "u3", "a3"), messageMetadataIds(entries, entries.map { it.message }, activeRunId = null))
    }

    @Test fun contentTypesSeparateRowKinds() {
        val user = ConversationEntry.Message(ConversationMessage("u", "user", "a"))
        val assistant = ConversationEntry.Message(ConversationMessage("a", "assistant", "b"))
        val tool = ConversationEntry.Activities(listOf(ToolActivity("t", "command", "ls")))
        assertEquals(3, setOf(timelineContentType(user), timelineContentType(assistant), timelineContentType(tool)).size)
    }

    @Test fun streamingDeltaDoesNotRepeatedlyCompareTheMessageHistory() {
        val history = List(1_000) { i -> ConversationMessage("row$i", if (i % 2 == 0) "user" else "assistant", "Line $i", ordinal = i) }
        var reads = 0
        val tail = ConversationMessage("live", "assistant", "", ordinal = history.size, runId = "active", streaming = true)
        val rows = object : AbstractList<ConversationMessage>() {
            override val size = history.size + 1
            override fun get(index: Int): ConversationMessage {
                reads++
                return if (index == history.size) tail else history[index]
            }
        }
        fun snapshot(text: String) = rows.withRowUpdate(history.size, tail.copy(text = text))
        val memo = TimelineFoldMemo()
        var shown by mutableStateOf(state.copy(messages = snapshot("First"), activeRunId = "active"),
            androidx.compose.runtime.referentialEqualityPolicy())
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalTimelineFoldMemo provides memo) {
                TrefoilTheme { Conversation(shown, {}, {}, { _, _, _ -> }) }
            }
        }
        compose.waitForIdle()
        compose.runOnIdle {
            reads = 0
            shown = shown.copy(messages = snapshot("First update"))
        }
        compose.waitForIdle()
        compose.onNodeWithText("First update", substring = true).assertExists()
        assertTrue("history row reads per delta: $reads", reads < history.size)
    }

    @Test fun foldMemoFastPatchesStreamingTailPreservingEarlierEntries() {
        val memo = TimelineFoldMemo()
        val u0 = ConversationMessage("u0", "user", "Hello", ordinal = 0)
        val a0 = ConversationMessage("a0", "assistant", "Done", runId = "r0", ordinal = 1)
        val u1 = ConversationMessage("u1", "user", "Stream", ordinal = 2)
        val stream1 = ConversationMessage("a1", "assistant", "Part 1", runId = "r1", ordinal = 3, streaming = true)
        val acts = listOf(ToolActivity("act0", "command_execution", "ls", runId = "r0", status = "completed", ordinal = 1))
        val runs = listOf(ConversationRun("r0", ordinal = 0, status = "completed", completedAt = "2026-12-01T00:00:02Z"))
        val list1 = listOf(u0, a0, u1, stream1)
        val folded1 = memo.fold("t1", list1, acts, activeRunId = "r1", runs = runs)

        val stream2 = stream1.copy(text = "Part 1 + Part 2")
        val list2 = listOf(u0, a0, u1, stream2)
        val folded2 = memo.fold("t1", list2, acts, activeRunId = "r1", runs = runs)

        val expectedFull = foldConversationTimeline(conversationTimeline(list2, acts), activeRunId = "r1", runs = runs)
        assertEquals(expectedFull, folded2)
        // Earlier folded entries keep identical references instead of being reconstructed.
        for (i in 0 until folded1.lastIndex) {
            assertSame("entry $i should be preserved", folded1[i], folded2[i])
        }
        assertEquals("Part 1 + Part 2", folded2.last().message.text)
    }

    private val ConversationEntry.message get() = (this as ConversationEntry.Message).message
}
