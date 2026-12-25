package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.ConversationRun
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.ToolActivity
import org.junit.Assert.*
import org.junit.Test

class LiveTurnPresentationTest {
    private fun user(id: String, ordinal: Int, runId: String? = null) = ConversationMessage(id, "user", "prompt", ordinal = ordinal, runId = runId)
    private fun assistant(id: String, ordinal: Int, runId: String, streaming: Boolean = false) = ConversationMessage(id, "assistant", "reply", ordinal = ordinal, runId = runId, streaming = streaming)
    private fun command(id: String, ordinal: Int, runId: String, status: String = "completed") =
        ToolActivity(id, "Run", kind = "command_execution", status = status, input = "./gradlew test", runId = runId, ordinal = ordinal)
    private fun agentItem(id: String, ordinal: Int, runId: String, subagentId: String?, status: String = "running") =
        ToolActivity(id, "Subagent", kind = "subagent", status = status, runId = runId, ordinal = ordinal, subagentId = subagentId)
    private fun agent(id: String, status: String, runId: String = "r2") = Subagent(id, "thread", runId = runId, status = status, driver = "codex", title = "Agent $id")
    private fun timeline(messages: List<ConversationMessage>, activities: List<ToolActivity>, activeRunId: String? = null, runs: List<ConversationRun> = emptyList()) =
        foldConversationTimeline(conversationTimeline(messages, activities), activeRunId, runs)

    @Test fun workingHeaderGoesRightAfterTheLatestPromptOrAtTheTop() {
        val settled = listOf(ConversationRun("r1", "completed", startedAt = "2026-01-01T10:00:00Z", completedAt = "2026-01-01T10:01:00Z"))
        val entries = timeline(listOf(user("u1", 1, "r1"), assistant("a1", 3, "r1"), user("u2", 4, "r2"), assistant("a2", 6, "r2")),
            listOf(command("c1", 2, "r1"), command("c2", 5, "r2", "running")), activeRunId = "r2", runs = settled)
        val index = activeTurnHeaderIndex(entries, "r2")!!
        assertEquals("message:u2", entries[index - 1].key)
        assertEquals("activity:c2", entries[index].key)
        assertNull(activeTurnHeaderIndex(entries, null))
        assertEquals(0, activeTurnHeaderIndex(timeline(emptyList(), listOf(command("c", 1, "r2"))), "r2"))
        assertEquals(0, activeTurnHeaderIndex(emptyList(), "r2"))
    }

    @Test fun headerKeyMatchesTheFoldKeySoASettlingTurnSwapsInPlace() {
        val entries = timeline(listOf(user("u", 1, "r"), assistant("a", 3, "r")), listOf(command("c", 2, "r")),
            runs = listOf(ConversationRun("r", "completed", startedAt = "2026-01-01T10:00:00Z", completedAt = "2026-01-01T10:00:30Z")))
        val fold = entries.single { it is ConversationEntry.Work }
        assertEquals(workingHeaderKey("r"), fold.key)
        assertEquals(1, entries.indexOf(fold))
    }

    @Test fun thinkingShowsOnlyWhileActiveIdleAndNotAlreadyShowingLiveWork() {
        val idleTail = timeline(listOf(user("u", 1, "r"), assistant("a", 3, "r")), listOf(command("c", 2, "r")), activeRunId = "r")
        assertEquals("Thinking", thinkingRowLabel(idleTail, "r", emptyList(), streaming = false, hasRequests = false))
        assertNull(thinkingRowLabel(idleTail, null, emptyList(), streaming = false, hasRequests = false))
        assertNull(thinkingRowLabel(idleTail, "r", emptyList(), streaming = true, hasRequests = false))
        assertNull(thinkingRowLabel(idleTail, "r", emptyList(), streaming = false, hasRequests = true))
        val liveTail = timeline(listOf(user("u", 1, "r")), listOf(command("c", 2, "r", "running")), activeRunId = "r")
        assertNull(thinkingRowLabel(liveTail, "r", emptyList(), streaming = false, hasRequests = false))
        // A running item of another (stale) run is not a live row of this turn.
        val staleTail = timeline(listOf(user("u", 1, "r")), listOf(command("c", 2, "old", "running")), activeRunId = "r")
        assertEquals("Thinking", thinkingRowLabel(staleTail, "r", emptyList(), streaming = false, hasRequests = false))
        // Reasoning without text is not rendered, so it is not a live row either.
        val blankThought = timeline(listOf(user("u", 1, "r")), listOf(ToolActivity("t", "Reasoning", kind = "reasoning", status = "running", runId = "r", ordinal = 2)), activeRunId = "r")
        assertEquals("Thinking", thinkingRowLabel(blankThought, "r", emptyList(), streaming = false, hasRequests = false))
        assertEquals("Thinking", thinkingRowLabel(emptyList(), "r", emptyList(), streaming = false, hasRequests = false))
    }

    @Test fun liveSubagentsAtTheRunTailSayWaiting() {
        val agents = listOf(agent("s1", "running"), agent("s2", "running"), agent("s3", "completed"))
        val tail = timeline(listOf(user("u", 1, "r2")), listOf(agentItem("i1", 2, "r2", "s1"), agentItem("i2", 3, "r2", "s2"), agentItem("i3", 4, "r2", "s3")), activeRunId = "r2")
        assertEquals("Waiting on 2 subagents", thinkingRowLabel(tail, "r2", agents, streaming = false, hasRequests = false))
        val one = timeline(listOf(user("u", 1, "r2")), listOf(agentItem("i1", 2, "r2", "s1")), activeRunId = "r2")
        assertEquals("Waiting on a subagent", thinkingRowLabel(one, "r2", agents, streaming = false, hasRequests = false))
        // The live record wins over the item's own status; a finished agent leaves the turn thinking.
        assertEquals("Thinking", thinkingRowLabel(one, "r2", listOf(agent("s1", "completed")), streaming = false, hasRequests = false))
        val afterWork = timeline(listOf(user("u", 1, "r2")), listOf(agentItem("i1", 2, "r2", "s1"), command("c", 3, "r2")), activeRunId = "r2")
        assertEquals("Thinking", thinkingRowLabel(afterWork, "r2", agents, streaming = false, hasRequests = false))
    }

    @Test fun subagentItemsLinkToTheirRecordOrFallBackToTheItem() {
        val record = agent("s1", "running")
        assertSame(record, subagentForActivity(agentItem("i", 1, "r2", "s1"), listOf(record)))
        val fallback = subagentForActivity(
            agentItem("i", 1, "r2", "missing", status = "completed").copy(
                title = "Explore code",
                output = "Found 3 bugs",
                subagentDriver = "claudeAgent",
                subagentChildThreadId = "child-9",
                startedAt = "2026-01-01T10:00:00Z",
                updatedAt = "2026-01-01T10:00:15Z",
            ),
            emptyList(),
        )
        assertEquals("missing", fallback.id)
        assertEquals("Explore code", subagentRowTitle(fallback))
        assertEquals("completed", fallback.status)
        assertEquals("Found 3 bugs", fallback.result)
        assertNull(fallback.progress)
        assertEquals("claudeAgent", fallback.driver)
        assertEquals("child-9", fallback.childThreadId)
        assertEquals("2026-01-01T10:00:15Z", fallback.updatedAt)
        val runningFallback = subagentForActivity(
            agentItem("i", 1, "r2", "live", status = "running").copy(output = "Scanning files"),
            emptyList(),
        )
        assertEquals("Scanning files", runningFallback.progress)
        assertNull(runningFallback.result)
        assertEquals("Subagent", subagentRowTitle(subagentForActivity(agentItem("i", 1, "r2", null).copy(title = "subagent"), emptyList())))
        // Follow-up items for the same agent render one row.
        assertEquals(listOf("s1"), subagentsForGroup(listOf(agentItem("a", 1, "r2", "s1"), agentItem("b", 2, "r2", "s1")), listOf(record)).map { it.id })
    }

    @Test fun rosterAgentsWithoutInlineItemsBecomeOrphanRowsOnlyDuringActiveTurnBeforeReply() {
        val agents = listOf(
            agent("inline", "running", runId = "r2"),
            agent("roster", "running", runId = "r2"),
            agent("done", "completed", runId = "r2"),
            agent("earlier-running", "running", runId = "r1"),
        )
        val roster = subagentRoster(
            listOf(
                ConversationRun("r1", "completed", ordinal = 1, startedAt = "2026-01-01T09:59:00Z"),
                ConversationRun("r2", "running", ordinal = 2, startedAt = "2026-01-01T10:00:00Z"),
            ),
            agents,
        )
        val entries = timeline(listOf(user("u", 1, "r2")), listOf(agentItem("i", 2, "r2", "inline")), activeRunId = "r2")
        // Only active agents of the current active run that are missing from the timeline become orphans.
        assertEquals(listOf("roster"), orphanSubagents(entries, roster, activeRunId = "r2").map { it.id })
        // When there is no active run, never drag subagents below the timeline.
        assertTrue(orphanSubagents(entries, roster, activeRunId = null).isEmpty())
        assertTrue(orphanSubagents(entries, null, activeRunId = "r2").isEmpty())

        // Once the active turn already has an assistant reply after the turn header, stop appending orphan rows at the bottom.
        val replied = timeline(listOf(user("u", 1, "r2"), assistant("a", 3, "r2")), listOf(agentItem("i", 2, "r2", "inline")), activeRunId = "r2")
        assertTrue(orphanSubagents(replied, roster, activeRunId = "r2").isEmpty())

        // Folded ConversationEntry.Work groups are scanned recursively so folded inline subagents are never duplicated as orphans.
        val foldedEntries = listOf(
            ConversationEntry.Message(user("u0", 0, "r1")),
            ConversationEntry.Work(
                "r1",
                listOf(
                    ConversationEntry.Activities(
                        listOf(
                            agentItem("i-folded-1", 1, "r1", "inline", status = "completed"),
                            agentItem("i-folded-2", 2, "r1", "roster", status = "completed"),
                        ),
                    ),
                ),
                "Worked",
            ),
            ConversationEntry.Message(user("u2", 3, "r2")),
        )
        assertTrue(orphanSubagents(foldedEntries, roster, activeRunId = "r2").isEmpty())
    }

    @Test fun subagentRowShowsActivityStatusAndElapsedLikeT3() {
        val now = java.time.Instant.parse("2026-01-01T10:00:43Z").toEpochMilli()
        val running = subagentTimelineRow(agent("s", "running").copy(progress = "Running cd /repo && ./gradlew lint", startedAt = "2026-01-01T10:00:00Z", childThreadId = "child"), now)
        assertEquals("Running gradlew", running.detail)
        assertEquals("Running", running.statusLabel)
        assertTrue(running.showStatus)
        assertEquals("43s", running.elapsed)
        assertEquals("child", running.openThreadId)
        assertEquals(SubagentTone.Working, running.tone)
        val quiet = subagentTimelineRow(agent("s", "pending"), now)
        assertNull(quiet.detail)
        assertFalse(quiet.showStatus) // the status fills the second line instead
        assertEquals("Queued", quiet.statusLabel)
        assertNull(quiet.elapsed)
        assertNull(quiet.openThreadId)
        val failed = subagentTimelineRow(agent("s", "failed").copy(result = "Build failed", startedAt = "2026-01-01T10:00:00Z", completedAt = "2026-01-01T10:02:05Z"), now)
        assertTrue(failed.failed)
        assertTrue(failed.showStatus)
        assertEquals("Build failed", failed.detail)
        assertEquals("2m 05s", failed.elapsed)
        val completedWithDetail = subagentTimelineRow(agent("s", "completed").copy(result = "All checks passed"), now)
        assertEquals("All checks passed", completedWithDetail.detail)
        assertTrue(completedWithDetail.showStatus)
        assertEquals("Stopped", subagentTimelineStatusLabel("interrupted"))
        assertEquals("Idle · resumable", subagentTimelineStatusLabel("idle"))
    }

    @Test fun subagentRowLeadsWithTheModelAndDropsRunningAndCompleted() {
        val now = java.time.Instant.parse("2026-01-01T10:00:43Z").toEpochMilli()
        fun row(status: String, progress: String? = null, result: String? = null) = subagentTimelineRow(
            agent("s", status).copy(
                model = "claude-sonnet-5-6",
                progress = progress,
                result = result,
                startedAt = "2026-01-01T10:00:00Z",
                completedAt = "2026-01-01T10:00:43Z",
            ),
            now,
        )
        val running = row("running", progress = "Running cd /repo && python3 bench.py")
        assertEquals("Sonnet 5.6", running.modelLine)
        assertEquals("Running python3", running.activity)
        assertFalse(running.showStatus)
        assertNull(row("running").activity)
        // Any other status says so at the trailing edge, or it would look like a running agent.
        for (status in listOf("pending", "waiting", "idle")) {
            val other = row(status, progress = "Reading")
            assertEquals("Reading", other.activity)
            assertTrue(status, other.showStatus)
            assertNull(status, row(status).activity)
            assertTrue(status, row(status).showStatus)
        }
        val done = row("completed", result = "All good")
        assertNull(done.activity)
        assertFalse(done.showStatus)
        val failed = row("failed", result = "No build slot")
        assertEquals("No build slot", failed.activity)
        assertTrue(failed.showStatus)
        val stopped = row("interrupted")
        assertNull(stopped.activity)
        assertTrue(stopped.showStatus)
        // The status stays in words for screen readers, with the model.
        assertEquals("Agent s, Completed, 43s, Sonnet 5.6, All good", done.accessibilityLabel)
        assertEquals("Agent s, Running, 43s, Sonnet 5.6, Running python3", running.accessibilityLabel)
    }

    @Test fun subagentRowShowStatusRemainsLocaleIndependent() {
        val original = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.SIMPLIFIED_CHINESE)
            val running = subagentTimelineRow(agent("s", "running").copy(model = "claude-sonnet-5-6"), 0L)
            val waiting = subagentTimelineRow(agent("s", "waiting").copy(model = "claude-sonnet-5-6"), 0L)
            val queued = subagentTimelineRow(agent("s", "pending").copy(model = "claude-sonnet-5-6"), 0L)
            val completed = subagentTimelineRow(agent("s", "completed").copy(model = "claude-sonnet-5-6"), 0L)
            assertFalse(running.showStatus)
            assertTrue(waiting.showStatus)
            assertTrue(queued.showStatus)
            assertFalse(completed.showStatus)
        } finally {
            java.util.Locale.setDefault(original)
        }
    }

    @Test fun subagentRowWithoutAModelKeepsStatusAsBefore() {
        val done = subagentTimelineRow(agent("s", "completed").copy(result = "All good"), 0L)
        assertNull(done.modelLine)
        assertEquals("All good", done.activity)
        assertTrue(done.showStatus)
        assertEquals("Completed", subagentTimelineRow(agent("s", "completed"), 0L).activity)
    }

    @Test fun rawCommandsInProgressTextAreShortened() {
        fun detail(progress: String) = subagentTimelineRow(agent("s", "running").copy(progress = progress), 0L).detail
        assertEquals("Running python3", detail("Running S=/tmp/x; cd \$S && python3 a.py"))
        assertEquals("Running ls", detail("Running zsh -lc 'ls -la'"))
        assertEquals("Running gradlew", detail("Running ./gradlew test"))
        assertEquals("Running command", detail("Running cd /home/dev/project"))
        assertEquals("Running the unit tests", detail("Running the unit tests"))
        assertEquals("Reading ui/ThreadList.kt", detail("Reading ui/ThreadList.kt"))
    }

    @Test fun onlyLiveProgressIsShortened() {
        val text = "Running ./gradlew lint failed: 3 errors"
        fun detail(status: String, progress: String? = null, result: String? = null) =
            subagentTimelineRow(agent("s", status).copy(progress = progress, result = result), 0L).detail
        assertEquals(text, detail("failed", result = text))
        assertEquals(text, detail("completed", result = text))
        assertEquals(text, detail("failed", progress = text))
        assertEquals(text, detail("running", result = text))
    }

    @Test fun timersFollowT3Formats() {
        assertEquals("0s", workingTimerLabel(-5))
        assertEquals("59s", workingTimerLabel(59_999))
        assertEquals("1m 11s", workingTimerLabel(71_400))
        assertEquals("1h 2m 3s", workingTimerLabel(3_723_000))
        assertEquals("43s", formatAgentElapsed(43_900))
        assertEquals("2m 05s", formatAgentElapsed(125_000))
        assertEquals("1h 02m", formatAgentElapsed(3_723_000))
    }

    @Test fun layoutCombinesHeaderOrphansAndThinking() {
        val agents = listOf(agent("roster", "running"))
        val roster = subagentRoster(listOf(ConversationRun("r2", "running")), agents)
        val entries = timeline(listOf(user("u", 1, "r2")), emptyList(), activeRunId = "r2")
        val layout = liveTurnLayout(entries, "r2", roster, agents, streaming = false, hasRequests = false)
        assertEquals(1, layout.headerIndex)
        assertEquals(listOf("roster"), layout.orphanSubagents.map { it.id })
        assertEquals("Thinking", layout.thinkingLabel)
        val idle = liveTurnLayout(entries, null, null, emptyList(), streaming = false, hasRequests = false)
        assertEquals(LiveTurnLayout(null, emptyList(), null), idle)
    }

    @Test fun providerNativeSubagentWorkDetectsRunningActivityWithoutActiveRun() {
        assertFalse(hasActiveProviderSubagentWork(listOf(command("c1", 1, "r1", "completed")), emptyList()))
        assertTrue(hasActiveProviderSubagentWork(listOf(command("c1", 1, "r1", "running")), emptyList()))
        assertTrue(hasActiveProviderSubagentWork(emptyList(), listOf(assistant("a1", 1, "r1", streaming = true))))
    }

    @Test fun userMessageFormattingCleansSystemEnvelopesWithoutTouchingNormalOrCodeMessages() {
        val sysMsg = ConversationMessage(
            id = "m1",
            role = "user",
            text = "The following is a <SYSTEM_MESSAGE> not actually sent by the user.\n<SYSTEM_MESSAGE>\n[Message] timestamp=2026-12-06T08:19:26Z sender=parent content=Fix subagent status\n</SYSTEM_MESSAGE>",
        )
        val formattedSys = formatUserMessageForDisplay(sysMsg)
        assertTrue(formattedSys.isSystemEnvelope)
        assertEquals("Fix subagent status", formattedSys.text)

        val taskNotif = ConversationMessage(
            id = "m2",
            role = "user",
            text = "<task-notification><summary>Build finished</summary><result>APK ready</result></task-notification>",
        )
        val formattedNotif = formatUserMessageForDisplay(taskNotif)
        assertTrue(formattedNotif.isSystemEnvelope)
        assertEquals("Build finished\n\nAPK ready", formattedNotif.text)

        val workflow = ConversationMessage(id = "m3", role = "user", text = "export const meta = {}", workflowScript = true)
        val formattedWorkflow = formatUserMessageForDisplay(workflow)
        assertTrue(formattedWorkflow.isWorkflowScript)
        assertFalse(formattedWorkflow.isSystemEnvelope)

        val codeBlock = ConversationMessage(id = "m4", role = "user", text = "```xml\n<SYSTEM_MESSAGE>example</SYSTEM_MESSAGE>\n```")
        val formattedCode = formatUserMessageForDisplay(codeBlock)
        assertFalse(formattedCode.isSystemEnvelope)
        assertEquals(codeBlock.text, formattedCode.text)
    }

    @Test fun steerUserMessageDoesNotMoveActiveTurnHeaderAndReanchorsBeforeLatePersistedReply() {
        val entries = conversationTimeline(
            messages = listOf(
                ConversationMessage("u1", "user", "Start task", ordinal = 1, runId = "r1", createdAt = "2026-12-17T10:25:00Z"),
                ConversationMessage("a1", "assistant", "Inspecting logs", ordinal = 2, runId = "r1", createdAt = "2026-12-17T10:26:30Z"),
                ConversationMessage("a2", "assistant", "Unpublishing right away", ordinal = 5, runId = "r1", createdAt = "2026-12-17T10:26:49.550Z"),
                ConversationMessage("u2", "user", "Unpublish it first", ordinal = 6, runId = "r1", inputIntent = "steer", createdAt = "2026-12-17T10:26:45.000Z"),
                ConversationMessage("a3", "assistant", "Checking browser", ordinal = 8, runId = "r1", createdAt = "2026-12-17T10:26:55.000Z"),
            ),
            activities = listOf(
                ToolActivity("t1", "Read", kind = "file_read", status = "completed", runId = "r1", ordinal = 3, startedAt = "2026-12-17T10:26:42Z"),
                ToolActivity("t2", "Reasoning", kind = "reasoning", status = "completed", detail = "Switching to unpublish", runId = "r1", ordinal = 4, startedAt = "2026-12-17T10:26:48Z"),
                ToolActivity("t3", "Tool search", kind = "dynamic_tool", status = "completed", runId = "r1", ordinal = 7, startedAt = "2026-12-17T10:26:50Z"),
            ),
        )
        // Steer u2 re-anchors ahead of t2 (reasoning) and a2 (reply) that began after u2.createdAt, while staying after t1.
        assertEquals(
            listOf("message:u1", "message:a1", "activity:t1", "message:u2", "activity:t2", "message:a2", "activity:t3", "message:a3"),
            entries.map { it.key },
        )
        // Active turn header stays anchored after the original user prompt u1, never jumping below steer u2.
        val headerIndex = activeTurnHeaderIndex(entries, "r1")!!
        assertEquals("message:u1", entries[headerIndex - 1].key)
        assertEquals("message:a1", entries[headerIndex].key)
    }
}
