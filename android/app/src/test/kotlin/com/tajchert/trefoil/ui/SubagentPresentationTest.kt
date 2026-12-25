package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.*
import org.junit.Assert.*
import org.junit.Test

class SubagentPresentationTest {
    private fun at(sec: Int) = "2026-06-20T00:00:%02d.000Z".format(sec)
    private fun agent(id: String, status: String = "running", runId: String? = "run-1", startedAt: String? = at(0), updatedAt: String? = at(1), workflow: SubagentWorkflow? = null) =
        Subagent(id, "thread-1", runId, "app_owned", "codex", childThreadId = "child-$id", prompt = "Do the thing", title = "Worker", status = status, startedAt = startedAt, updatedAt = updatedAt, workflow = workflow)
    private fun run(id: String, status: String, ordinal: Int = id.removePrefix("run-").toInt(), started: Boolean = true) =
        ConversationRun(id, status, startedAt = if (started) at(0) else null, ordinal = ordinal)
    private val finished = run("run-1", "completed")
    private val active = run("run-1", "running")
    private val wf = SubagentWorkflow()
    private fun ids(r: SubagentRoster?) = r?.subagents?.map { it.id }
    private fun pill(runs: List<ConversationRun>, vararg s: Subagent) = subagentPill(subagentRoster(runs, s.toList()))?.label

    @Test fun emptyListHasNoRoster() { assertNull(subagentRoster(listOf(active), emptyList())); assertNull(subagentPill(null)) }

    @Test fun workflowsStayAfterLaterTurn() {
        for (status in listOf("running", "completed")) {
            val r = subagentRoster(listOf(finished, run("run-2", status)), listOf(
                agent("workflow", "completed", workflow = wf), agent("old", "completed"),
                agent("recent", status, runId = "run-2", updatedAt = at(9))))
            assertEquals(listOf("recent", "workflow"), ids(r))
            assertNotNull(subagentPill(r))
        }
    }

    @Test fun activeRunWinsAndSortsByStart() {
        val r = subagentRoster(listOf(run("run-0", "completed"), active), listOf(
            agent("b", startedAt = at(5)), agent("old", "completed", runId = "run-0"), agent("a", startedAt = at(2))))
        assertEquals("run-1", r?.runId); assertEquals(listOf("a", "b"), ids(r)); assertTrue(r!!.turnActive)
    }

    @Test fun sortTiesBreakById() {
        val r = subagentRoster(listOf(active), listOf(agent("z"), agent("c"), agent("m")))
        assertEquals(listOf("c", "m", "z"), ids(r))
    }

    @Test fun workingAgentsSortBeforeEarlierSettledAgents() {
        val r = subagentRoster(listOf(active), listOf(agent("done", "completed", startedAt = at(0)), agent("z", startedAt = at(5)), agent("a", startedAt = at(5))))
        assertEquals(listOf("a", "z", "done"), ids(r))
    }

    @Test fun fallsBackToMostRecentlyUpdatedRun() {
        val r = subagentRoster(listOf(finished, run("run-2", "completed")), listOf(
            agent("old", "completed", updatedAt = at(1)), agent("recent", "completed", runId = "run-2", updatedAt = at(9))))
        assertEquals("run-2", r?.runId); assertFalse(r!!.turnActive); assertEquals(listOf("recent"), ids(r))
    }

    @Test fun listsEveryLiveAgentFromEarlierTurns() {
        val runs = listOf("run-103", "run-105", "run-107", "run-109").map { run(it, "completed") }
        val r = subagentRoster(runs, listOf(
            agent("settled-103", "completed", "run-103", at(0), at(4)), agent("bg-103", "running", "run-103", at(1), at(5)),
            agent("bg-105", "running", "run-105", at(2), at(6)), agent("bg-107", "running", "run-107", at(3), at(7))))
        assertEquals(listOf("bg-103", "bg-105", "bg-107"), ids(r)); assertEquals("3/3", subagentPill(r)?.label)
    }

    @Test fun activeTurnKeepsEarlierLiveAgent() {
        val r = subagentRoster(listOf(run("run-0", "completed"), active), listOf(
            agent("background", runId = "run-0"), agent("earlier-done", "completed", "run-0"),
            agent("working", startedAt = at(5)), agent("done", "completed", startedAt = at(6))))
        assertEquals(listOf("background", "working", "done"), ids(r)); assertEquals("2/3", subagentPill(r)?.label)
        assertEquals("2 of 3 agents working", subagentPill(r)?.accessibilityLabel)
    }

    @Test fun rolledBackRunsDropTheirAgents() {
        val r = subagentRoster(listOf(run("run-0", "rolled_back"), finished), listOf(agent("rolled-back", runId = "run-0"), agent("live", updatedAt = at(9))))
        assertEquals(listOf("live"), ids(r))
    }

    @Test fun workflowMembersWithoutRunAreListed() {
        val r = subagentRoster(emptyList(), listOf(agent("m0", runId = null, startedAt = at(1)), agent("m1", "completed", null, at(2))))
        assertEquals(listOf("m0", "m1"), ids(r)); assertEquals("1/2", subagentPill(r)?.label)
    }

    @Test fun pillShowsFinishedAgentsWhileLatestTurn() {
        assertEquals("2 done", pill(listOf(finished), agent("a", "completed"), agent("b", "failed")))
        assertEquals("1 agent done", subagentPill(subagentRoster(listOf(finished), listOf(agent("a", "completed"))))?.accessibilityLabel)
        assertEquals("2 agents done", subagentPill(subagentRoster(listOf(finished), listOf(agent("a", "completed"), agent("b", "failed"))))?.accessibilityLabel)
    }

    @Test fun pillHidesAfterLaterTurnRanWithoutAgents() {
        assertNull(pill(listOf(finished, run("run-2", "completed")), agent("a", "completed")))
    }

    @Test fun pillReturnsWhenLaterTurnRolledBackQueuedOrNeverStarted() {
        assertEquals("1 done", pill(listOf(finished, run("run-2", "rolled_back")), agent("a", "completed")))
        assertEquals("1 done", pill(listOf(finished, run("run-2", "queued", started = false)), agent("a", "completed")))
        assertEquals("1 done", pill(listOf(finished, run("run-2", "cancelled", started = false)), agent("a", "completed")))
    }

    @Test fun latestTurnUsesOrdinalNotPosition() {
        assertEquals("1 done", pill(listOf(run("run-1", "completed", ordinal = 3), run("run-2", "completed", ordinal = 2)), agent("a", "completed")))
    }

    @Test fun latestTurnAgentsWinOverLateBackgroundFinish() {
        val r = subagentRoster(listOf(finished, run("run-2", "completed")), listOf(
            agent("late", "completed", updatedAt = at(9)), agent("latest", "completed", "run-2", updatedAt = at(5))))
        assertEquals(listOf("latest"), ids(r)); assertEquals("1 done", subagentPill(r)?.label)
    }

    @Test fun idleCountsInNeitherBucket() {
        val r = subagentRoster(listOf(active), listOf(agent("a", "completed"), agent("b", "idle"), agent("c", "failed")))!!
        assertEquals(0, r.liveCount); assertEquals(2, r.settledCount); assertEquals(3, r.subagents.size)
        assertEquals("1 idle \u00B7 2 done", subagentPill(r)?.label)
        assertEquals("1 idle \u00B7 1 done", pill(listOf(finished), agent("a", "completed"), agent("b", "idle")))
    }

    @Test fun settledWorkflowStaysReachableWithoutSwallowingIdle() {
        val r = subagentRoster(listOf(finished, run("run-2", "completed")), listOf(
            agent("workflow", "completed", workflow = wf), agent("idle", "idle", "run-2", updatedAt = at(9))))
        assertEquals(listOf("idle", "workflow"), ids(r))
        assertEquals(SubagentPill("1 idle \u00B7 1 done", "1 agent idle, 1 done"), subagentPill(r))
    }

    @Test fun rowTitleRules() {
        val base = agent("a")
        assertEquals("Worker", subagentRowTitle(base))
        assertEquals("Explore", subagentRowTitle(base.copy(title = "Subagent: Explore")))
        assertEquals("Code Reviewer", subagentRowTitle(base.copy(title = "/root/team/code_reviewer")))
        assertEquals("Do the thing", subagentRowTitle(base.copy(title = "  ")))
        assertEquals("Subagent", subagentRowTitle(base.copy(title = null, prompt = " ")))
        val long = subagentRowTitle(base.copy(title = null, prompt = "x".repeat(100)))
        assertEquals(80, long.length); assertTrue(long.endsWith("..."))
        assertEquals("x".repeat(80), subagentRowTitle(base.copy(title = null, prompt = "x".repeat(80))))
    }

    @Test fun statusLabelsAndTones() {
        val expected = mapOf("pending" to ("Working" to SubagentTone.Working), "running" to ("Working" to SubagentTone.Working), "waiting" to ("Waiting" to SubagentTone.Working),
            "idle" to ("Idle" to SubagentTone.Stopped), "completed" to ("Completed" to SubagentTone.Completed), "failed" to ("Failed" to SubagentTone.Failed),
            "cancelled" to ("Cancelled" to SubagentTone.Stopped), "interrupted" to ("Interrupted" to SubagentTone.Stopped), "mystery" to ("Stopped" to SubagentTone.Stopped))
        for ((status, want) in expected) { assertEquals(status, want.first, subagentStatusLabel(status)); assertEquals(status, want.second, subagentTone(status)) }
    }

    @Test fun detailPicksResultWhenTerminalAndProgressWhenLive() {
        val a = agent("a", "completed").copy(progress = "step", result = "done")
        assertEquals("done", subagentDetail(a)); assertEquals("step", subagentDetail(a.copy(status = "running")))
        assertEquals("step", subagentDetail(a.copy(result = "  ")))
        assertEquals("done", subagentDetail(a.copy(status = "running", progress = null)))
        assertNull(subagentDetail(a.copy(progress = null, result = null)))
    }

    @Test fun detailCleansMarkdownAndBoilerplate() {
        val a = agent("a", "completed")
        assertEquals("See docs and code", subagentDetail(a.copy(result = "- See [docs](https://x.y/a(b)) and `code`")))
        assertEquals("one two", subagentDetail(a.copy(result = "  one\n\n two  ")))
        assertNull(subagentDetail(a.copy(result = "Child task ended with status failed")))
    }

    @Test fun detailTruncatesAt280() {
        val a = agent("a", "completed")
        assertEquals("y".repeat(280), subagentDetail(a.copy(result = "y".repeat(280))))
        assertEquals("y".repeat(280) + "…", subagentDetail(a.copy(result = "y".repeat(300))))
        val pair = "😀"
        val cut = subagentDetail(a.copy(result = "z".repeat(279) + pair + "tail"))!!
        assertEquals("z".repeat(279) + "…", cut)
    }

    @Test fun elapsedRules() {
        val base = agent("a", "completed").copy(startedAt = at(0), completedAt = at(5))
        assertEquals(5_000L, subagentElapsedMs(base, 99_000_000_000_000))
        assertNull(subagentElapsedMs(base.copy(startedAt = null), 0))
        assertNull(subagentElapsedMs(base.copy(completedAt = null), 0))
        val start = java.time.Instant.parse(at(0)).toEpochMilli()
        assertEquals(7_000L, subagentElapsedMs(base.copy(status = "running", completedAt = null), start + 7_000))
        assertNull(subagentElapsedMs(base.copy(status = "running"), start - 5))
        assertNull(subagentElapsedMs(base.copy(completedAt = at(0)), 0))
        assertNull(subagentElapsedMs(base.copy(startedAt = "garbage"), 0))
    }

    @Test fun durationFormat() {
        assertEquals("0ms", formatSubagentDuration(-1)); assertEquals("1ms", formatSubagentDuration(0)); assertEquals("350ms", formatSubagentDuration(350))
        assertEquals("1.2s", formatSubagentDuration(1_234)); assertEquals("2s", formatSubagentDuration(2_000)); assertEquals("10s", formatSubagentDuration(9_960))
        assertEquals("42s", formatSubagentDuration(42_000)); assertEquals("59s", formatSubagentDuration(58_600)); assertEquals("1m", formatSubagentDuration(59_500))
        assertEquals("1h 2m 3s", formatSubagentDuration(3_723_000)); assertEquals("1h", formatSubagentDuration(3_600_000)); assertEquals("2m 5s", formatSubagentDuration(125_000))
    }

    @Test fun modelLine() {
        val providers = listOf(ProviderInstance("codex", "codex"), ProviderInstance("team", "claudeAgent", "Work"))
        val models = listOf(ModelOption("codex", "gpt-5.4", "GPT-5.4"))
        val a = agent("a").copy(providerInstanceId = "codex", model = "gpt-5.4", selectionInstanceId = "codex", selectionModel = "gpt-5.4", selectionOptions = mapOf("effort" to "high"))
        assertEquals("Codex · GPT-5.4 · High", subagentModelLine(a, providers, models))
        assertEquals("Codex · GPT-5.4", subagentModelLine(a.copy(selectionModel = "other"), providers, models))
        assertEquals("Codex · gpt-5.4 · High", subagentModelLine(a, providers, emptyList()))
        assertEquals("Work · claude-x", subagentModelLine(a.copy(providerInstanceId = null, selectionInstanceId = "team", model = "claude-x", selectionModel = null), providers, models))
        assertEquals("GPT-5.4 · High", subagentModelLine(a.copy(providerInstanceId = null, selectionInstanceId = "codex"), emptyList(), models))
        assertEquals("Codex · GPT-5.4 · Low", subagentModelLine(a.copy(model = null, selectionOptions = mapOf("reasoningEffort" to "low")), providers, models))
        assertNull(subagentModelLine(agent("b"), providers, models))
    }

    @Test fun shortModelNamePrefersTheCatalogForItsInstance() {
        val models = listOf(ModelOption("claudeAgent", "claude-sonnet-5-6", "Claude Sonnet 5.6"), ModelOption("other", "claude-sonnet-5-6", "Proxy Sonnet"))
        assertEquals("Sonnet 5.6", shortModelName("claude-sonnet-5-6", listOf("claudeAgent"), models))
        assertEquals("Proxy Sonnet", shortModelName("claude-sonnet-5-6", listOf("other"), models))
        // The first instance id that lists the model wins; another instance's label is never borrowed.
        assertEquals("Proxy Sonnet", shortModelName("claude-sonnet-5-6", listOf("missing", "other"), models))
        val elsewhere = listOf(ModelOption("other", "claude-opus-5-6", "Proxy Opus"))
        assertEquals("Opus 5.6", shortModelName("claude-opus-5-6", listOf("missing"), elsewhere))
    }

    @Test fun shortModelNameDerivesANameForSlugsMissingFromTheCatalog() {
        fun name(slug: String) = shortModelName(slug, emptyList(), emptyList())
        assertEquals("Sonnet 5.6", name("claude-sonnet-5-6"))
        assertEquals("Haiku 4.5", name("claude-haiku-4-5-20251001"))
        assertEquals("Fable 5", name("claude-fable-5"))
        assertEquals("GPT-6.2 Sol", name("gpt-6.2-sol"))
        assertEquals("GPT-5.2 Codex Mini", name("gpt-5.2-codex-mini"))
        assertEquals("GPT-5", name("gpt-5"))
        assertEquals("Gemini 4 Neon", name("gemini-4-neon"))
        for (unknown in listOf("claude-x", "gpt-oss", "gemini", "sonnet", "vendor/model:free", "claude-sonnet-5-6[1m]")) assertEquals(unknown, name(unknown))
    }

    private val effortModels = listOf(
        ModelOption(
            "claudeAgent",
            "claude-sonnet-5-6",
            "Claude Sonnet 5.6",
            descriptors = listOf(
                ModelOptionDescriptor.Select(
                    "effort",
                    "Effort",
                    choices = listOf(ModelOptionChoice("xhigh", "Extra high")),
                    isReasoning = true,
                ),
            ),
        ),
    )

    @Test fun subagentShortModelLineNamesModelAndEffort() {
        val a = agent("a").copy(
            model = "claude-sonnet-5-6",
            selectionInstanceId = "claudeAgent",
            selectionModel = "claude-sonnet-5-6",
            selectionOptions = mapOf("effort" to "xhigh"),
        )
        assertEquals("Sonnet 5.6 · Extra high", subagentShortModelLine(a, effortModels))
        assertEquals("Sonnet 5.6 · Xhigh", subagentShortModelLine(a, emptyList()))
        assertEquals("Sonnet 5.6 · Medium", subagentShortModelLine(a.copy(selectionOptions = mapOf("reasoningEffort" to "medium")), effortModels))
        assertEquals("Sonnet 5.6", subagentShortModelLine(a.copy(selectionOptions = emptyMap()), effortModels))
        // The selection's effort belongs to another model than the reported one.
        assertEquals("Sonnet 5.6", subagentShortModelLine(a.copy(selectionModel = "claude-opus-5-6"), effortModels))
        assertEquals("Sonnet 5.6", subagentShortModelLine(a.copy(selectionModel = null), effortModels))
        assertEquals("Sonnet 5.6 · Extra high", subagentShortModelLine(a.copy(model = null), effortModels))
        assertNull(subagentShortModelLine(agent("b"), effortModels))
        assertNull(subagentShortModelLine(agent("b").copy(model = " "), effortModels))
    }

    @Test fun threadShortModelLineReadsTheThreadsSelection() {
        val t = ThreadSummary("c", "p", "Child", model = "claude-sonnet-5-6", modelInstanceId = "claudeAgent", modelOptions = mapOf("effort" to "xhigh"))
        assertEquals("Sonnet 5.6 · Extra high", threadShortModelLine(t, effortModels))
        assertEquals("Sonnet 5.6 · Extra high", threadShortModelLine(t.copy(modelInstanceId = null, providerInstanceId = "claudeAgent"), effortModels))
        assertEquals("Sonnet 5.6", threadShortModelLine(t.copy(modelOptions = emptyMap()), effortModels))
        assertNull(threadShortModelLine(t.copy(model = null), effortModels))
        assertNull(threadShortModelLine(t.copy(model = ""), effortModels))
    }

    @Test fun threadDriverResolvesTheSelectedInstanceFirst() {
        val providers = listOf(ProviderInstance("work", "claudeAgent"), ProviderInstance("codex", "codex"))
        val t = ThreadSummary("c", "p", "Child", modelInstanceId = "work", providerInstanceId = "codex")
        assertEquals("claudeAgent", threadProviderDriver(t, providers))
        assertEquals("codex", threadProviderDriver(t.copy(modelInstanceId = "gone"), providers))
        assertEquals("codex", threadProviderDriver(t.copy(modelInstanceId = "codex", providerInstanceId = null), emptyList()))
        assertNull(threadProviderDriver(t.copy(modelInstanceId = "gone", providerInstanceId = null), providers))
    }

    @Test fun workflowSummary() {
        assertNull(subagentWorkflowSummary(agent("a")))
        val w = SubagentWorkflow("w", listOf(SubagentWorkflowAgent(0, "a", "completed"), SubagentWorkflowAgent(1, "b", "running"), SubagentWorkflowAgent(2, "c", "failed")))
        assertEquals("1/3 agents done", subagentWorkflowSummary(agent("w", workflow = w)))
        assertEquals("0/0 agents done", subagentWorkflowSummary(agent("w", workflow = wf)))
    }

    @Test fun openThreadId() {
        assertEquals("child-a", subagentOpenThreadId(agent("a")))
        assertNull(subagentOpenThreadId(agent("a").copy(childThreadId = " ")))
        assertNull(subagentOpenThreadId(agent("a").copy(childThreadId = null, remoteChild = SubagentRemoteChild("env", "t", "Box"))))
    }

    @Test fun idleOnlyRosterShowsIdlePillInsteadOfZeroDone() {
        val agents = (1..4).map { agent("a$it", "idle") }
        val r = subagentRoster(listOf(active), agents)!!
        assertEquals(0, r.liveCount)
        assertEquals(0, r.settledCount)
        assertEquals(SubagentPill("4 idle", "4 agents idle"), subagentPill(r))
    }

    @Test fun localizedSubagentPillLabelHandlesCombinedIdleAndDone() {
        val original = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.US)
            assertEquals("2 idle \u00B7 3 done", localizedSubagentPillLabel("2 idle \u00B7 3 done"))
            java.util.Locale.setDefault(java.util.Locale.SIMPLIFIED_CHINESE)
            assertEquals("2 空闲 \u00B7 3 已完成", localizedSubagentPillLabel("2 idle \u00B7 3 done"))
            assertEquals("4 空闲", localizedSubagentPillLabel("4 idle"))
            assertEquals("5 已完成", localizedSubagentPillLabel("5 done"))
        } finally {
            java.util.Locale.setDefault(original)
        }
    }

    @Test fun activeRunUsesHighestOrdinalNotListOrder() {
        val runs = listOf(
            run("run-2", "running", ordinal = 5),
            run("run-1", "running", ordinal = 2),
        )
        val agents = listOf(
            agent("older-done", "completed", runId = "run-1"),
            agent("newer-done", "completed", runId = "run-2"),
        )
        val r = subagentRoster(runs, agents)!!
        assertEquals("run-2", r.runId)
        assertEquals(listOf("newer-done"), ids(r))
    }

    @Test fun childThreadIsActivelyRunningNeverTreatsIdleAsRunning() {
        fun thread(status: String, activityRunStatus: String? = null) =
            ThreadSummary("c", "p", "Child", status = status, activityRunStatus = activityRunStatus, latestRunId = "r1")
        assertFalse(childThreadIsActivelyRunning(thread("idle")))
        assertFalse(childThreadIsActivelyRunning(thread("completed")))
        assertFalse(childThreadIsActivelyRunning(thread("running", activityRunStatus = "idle")))
        assertTrue(childThreadIsActivelyRunning(thread("running")))
        assertTrue(childThreadIsActivelyRunning(thread("preparing")))
        assertTrue(childThreadIsActivelyRunning(thread("starting")))
        assertTrue(childThreadIsActivelyRunning(thread("waiting")))
        assertTrue(childThreadIsActivelyRunning(thread("idle", activityRunStatus = "running")))
    }

    @Test fun effectiveSubagentsReconcilesWithLiveChildThreadsSafely() {
        val runningChild = ThreadSummary("child-run", "p", "Run", status = "running", activeRunId = "r1")
        val settledIdleChild = ThreadSummary("child-idle", "p", "Idle", status = "idle", latestRunId = "r1", activeRunId = null)
        val freshPendingChild = ThreadSummary("child-fresh", "p", "Fresh", status = "idle", latestRunId = null, activeRunId = null)
        val failedChild = ThreadSummary("child-fail", "p", "Fail", status = "failed", latestRunId = "r1", activeRunId = null)
        val threads = listOf(runningChild, settledIdleChild, freshPendingChild, failedChild)

        val agents = listOf(
            agent("upgrade", "idle").copy(childThreadId = "child-run"),
            agent("settle-idle", "running").copy(childThreadId = "child-idle"),
            agent("keep-pending", "pending").copy(childThreadId = "child-fresh"),
            agent("settle-failed", "running").copy(childThreadId = "child-fail"),
            agent("native-no-child", "running").copy(childThreadId = null),
        )
        val reconciled = effectiveSubagents(agents, threads).associateBy { it.id }
        assertEquals("running", reconciled.getValue("upgrade").status)
        assertEquals("idle", reconciled.getValue("settle-idle").status)
        assertEquals("pending", reconciled.getValue("keep-pending").status)
        assertEquals("failed", reconciled.getValue("settle-failed").status)
        assertEquals("running", reconciled.getValue("native-no-child").status)
    }

    @Test fun detailStripsSystemEnvelopeMarkupAndMetadataHeaders() {
        val a = agent("a", "completed")
        val wrapped = """
            The following is a <SYSTEM_MESSAGE> not actually sent by the user.
            <SYSTEM_MESSAGE>
            [Message] timestamp=2026-12-06T08:19:26Z sender=parent priority=HIGH content=Audit complete: 0 issues found
            </SYSTEM_MESSAGE>
        """.trimIndent()
        assertEquals("Audit complete: 0 issues found", subagentDetail(a.copy(result = wrapped)))
        val taskNotif = "<task-notification><summary>Tests passed</summary><result>All 12 green</result></task-notification>"
        assertEquals("Tests passed All 12 green", subagentDetail(a.copy(result = taskNotif)))
        assertEquals("Check build", subagentDetail(a.copy(result = "<USER_REQUEST>Check build</USER_REQUEST>")))
    }

    @Test fun effectiveSubagentsAndRosterHighlightPendingSecretAndApprovalRequests() {
        val secretChild = ThreadSummary(
            id = "child-secret",
            projectId = "p",
            title = "Deploy worker",
            status = "running",
            activeRunId = "r1",
            pendingRequestId = "secret-req-1",
            pendingRequestKind = "user_input",
            pendingRequestUserOnly = true,
        )
        val linkChild = ThreadSummary(
            id = "child-link",
            projectId = "p",
            title = "Link worker",
            status = "idle",
            latestRunId = "r1",
            pendingRequestId = "link:env-1",
            pendingRequestKind = "user_input",
            pendingRequestUserOnly = true,
        )
        val approvalChild = ThreadSummary(
            id = "child-approval",
            projectId = "p",
            title = "Shell worker",
            status = "running",
            activeRunId = "r2",
            pendingRequestId = "req-cmd-1",
            pendingRequestKind = "command_approval",
        )
        val runningChild = ThreadSummary("child-normal", "p", "Normal", status = "running", activeRunId = "r3")
        val approval = ChildPendingApproval(
            threadId = "child-approval",
            threadTitle = "Shell worker",
            request = RuntimeRequest(id = "req-cmd-1", kind = "command_approval", title = "Run deploy script"),
        )
        val agents = listOf(
            agent("normal", "running", startedAt = at(1)).copy(childThreadId = "child-normal", title = "Normal"),
            agent("secret", "running", startedAt = at(5)).copy(childThreadId = "child-secret", title = "Deploy worker"),
            agent("link", "idle", startedAt = at(6)).copy(childThreadId = "child-link", title = "Link worker"),
            agent("approval", "running", startedAt = at(7)).copy(childThreadId = "child-approval", title = "Shell worker"),
        )
        val reconciled = effectiveSubagents(agents, listOf(secretChild, linkChild, approvalChild, runningChild), listOf(approval))
        val byId = reconciled.associateBy { it.id }

        assertEquals(SubagentPendingRequestKind.Secret, subagentPendingRequest(byId.getValue("secret"))?.kind)
        assertEquals(SubagentTone.NeedsAttention, subagentTone(byId.getValue("secret")))
        assertEquals(SubagentPendingRequestKind.Link, subagentPendingRequest(byId.getValue("link"))?.kind)
        assertEquals(SubagentPendingRequestKind.Approval, subagentPendingRequest(byId.getValue("approval"))?.kind)
        assertEquals("Run deploy script", subagentPendingRequest(byId.getValue("approval"))?.summary)
        assertNull(subagentPendingRequest(byId.getValue("normal")))

        val roster = subagentRoster(listOf(active), reconciled)!!
        assertEquals(3, roster.attentionCount)
        // Pending-request subagents sort ahead of ordinary running ones.
        assertEquals(listOf("secret", "approval", "link", "normal"), roster.subagents.map { it.id })

        val secretOnlyRoster = subagentRoster(listOf(active), listOf(byId.getValue("normal"), byId.getValue("secret")))!!
        val pill = subagentPill(secretOnlyRoster)!!
        assertEquals(1, pill.attentionCount)
        assertTrue(pill.hasSecretRequest)
        assertEquals("1 secret \u00B7 2/2", pill.label)

        val rows = agentRows(secretOnlyRoster, emptyList(), emptyList(), 0L, canWrite = true, threads = listOf(secretChild, runningChild))
        assertEquals(listOf("secret", "normal"), rows.map { it.id })
        assertEquals(SubagentTone.NeedsAttention, rows[0].tone)
        assertEquals(SubagentPendingRequestKind.Secret, rows[0].pendingRequest?.kind)
    }
}
