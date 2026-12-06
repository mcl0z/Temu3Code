package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.InboxActionKind
import com.tajchert.trefoil.core.model.InboxBucket
import com.tajchert.trefoil.core.model.InboxFilter
import com.tajchert.trefoil.core.model.InboxMachineSnapshot
import com.tajchert.trefoil.core.model.InboxMachineSyncState
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.ThreadSummary
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class InboxAggregatorTest {

    private val nowMillis = Instant.parse("2026-12-05T12:00:00Z").toEpochMilli()

    private fun isoMinusMinutes(minutes: Long): String =
        Instant.ofEpochMilli(nowMillis - minutes * 60_000L).toString()

    @Test
    fun aggregatesAcrossMachinesIntoNeedsYouWorkingAndRecentlyCompleted() {
        val mac = InboxMachineSnapshot(
            environmentId = "env-mac",
            environmentName = "Mac mini",
            isCurrent = true,
            isSsh = false,
            projects = listOf(Project("p1", "trefoil")),
            threads = listOf(
                ThreadSummary(
                    id = "t-approve",
                    projectId = "p1",
                    title = "Release v0.29",
                    pendingRequestKind = "command_approval",
                    pendingRequestCreatedAt = isoMinusMinutes(2),
                    latestMessage = "git push refs/tags/v0.29",
                ),
                ThreadSummary(
                    id = "t-working",
                    projectId = "p1",
                    title = "Inbox UI",
                    status = "running",
                    activityRunStatus = "running",
                    activityRunStartedAt = isoMinusMinutes(3),
                    latestMessage = "Editing InboxScreen.kt",
                ),
                ThreadSummary(
                    id = "t-recent",
                    projectId = "p1",
                    title = "Fix lock bug",
                    status = "completed",
                    latestRunCompletedAt = isoMinusMinutes(60),
                    latestMessage = "14 files changed",
                ),
                ThreadSummary(
                    id = "t-old",
                    projectId = "p1",
                    title = "Ancient thread",
                    status = "completed",
                    latestRunCompletedAt = isoMinusMinutes(60 * 30),
                ),
            ),
            syncedAtMillis = nowMillis,
            isLive = true,
        )

        val linux = InboxMachineSnapshot(
            environmentId = "env-linux",
            environmentName = "Company Linux",
            isCurrent = false,
            isSsh = false,
            projects = listOf(Project("p2", "order-svc")),
            threads = listOf(
                ThreadSummary(
                    id = "t-question",
                    projectId = "p2",
                    title = "Refactor auth",
                    pendingRequestKind = "user_input",
                    pendingRequestCreatedAt = isoMinusMinutes(8),
                    latestMessage = "Keep legacy v1 token?",
                ),
            ),
            syncedAtMillis = nowMillis - 40_000L,
            isLive = false,
        )

        val ssh = InboxMachineSnapshot(
            environmentId = "env-ssh",
            environmentName = "Cloud Server (SSH)",
            isCurrent = false,
            isSsh = true,
            projects = listOf(Project("p3", "infra")),
            threads = listOf(
                ThreadSummary(
                    id = "t-plan",
                    projectId = "p3",
                    title = "Nginx cert renewal",
                    status = "completed",
                    latestRunId = "r1",
                    interactionMode = "plan",
                    hasActionableProposedPlan = true,
                    updatedAt = isoMinusMinutes(14),
                ),
            ),
            syncedAtMillis = nowMillis - 12 * 60_000L,
            isLive = false,
        )

        val result = aggregateInbox(listOf(linux, ssh, mac), nowMillis = nowMillis)

        assertEquals(5, result.totalAll)
        assertEquals(3, result.totalNeedsYou)
        assertEquals(1, result.totalWorking)
        assertEquals(1, result.totalRecentlyCompleted)

        // Current machine always comes first in machine strip.
        assertEquals(listOf("env-mac", "env-linux", "env-ssh"), result.machines.map { it.environmentId })
        assertEquals(InboxMachineSyncState.Live, result.machines[0].syncState)
        assertEquals(InboxMachineSyncState.Synced, result.machines[1].syncState)
        assertEquals(InboxMachineSyncState.Cached, result.machines[2].syncState)

        // NeedsYou entries are ordered newest first with accurate action kinds.
        val needsYou = result.entriesFor(InboxFilter.NeedsYou)
        assertEquals(listOf("t-approve", "t-question", "t-plan"), needsYou.map { it.threadId })
        assertEquals(InboxActionKind.Approve, needsYou[0].actionKind)
        assertEquals(InboxActionKind.Answer, needsYou[1].actionKind)
        assertEquals(InboxActionKind.Open, needsYou[2].actionKind)
        assertFalse(needsYou[0].isCached)
        assertTrue(needsYou[1].isCached)
        assertTrue(needsYou[2].isSsh)

        // Older than 24h is excluded from RecentlyCompleted.
        assertTrue(result.entries.none { it.threadId == "t-old" })
    }

    @Test
    fun deduplicatesSnapshotsAndThreadsAndExcludesHiddenRows() {
        val staleSnapshot = InboxMachineSnapshot(
            environmentId = "env-1",
            environmentName = "Mac",
            isCurrent = false,
            isSsh = false,
            projects = emptyList(),
            threads = listOf(
                ThreadSummary(id = "t1", projectId = "p", title = "Stale", pendingRequestKind = "command_approval", updatedAt = isoMinusMinutes(20)),
            ),
            syncedAtMillis = nowMillis - 10 * 60_000L,
            isLive = false,
        )
        val liveSnapshot = InboxMachineSnapshot(
            environmentId = "env-1",
            environmentName = "Mac",
            isCurrent = true,
            isSsh = false,
            projects = listOf(Project("p", "Temu3Code")),
            threads = listOf(
                ThreadSummary(id = "t1", projectId = "p", title = "Fresh", pendingRequestKind = "command_approval", updatedAt = isoMinusMinutes(1)),
                ThreadSummary(id = "t1", projectId = "p", title = "Duplicate row", pendingRequestKind = "command_approval", updatedAt = isoMinusMinutes(5)),
                ThreadSummary(id = "t-archived", projectId = "p", title = "Archived", archived = true, updatedAt = isoMinusMinutes(2)),
                ThreadSummary(id = "t-deleted", projectId = "p", title = "Deleted", deletedAt = isoMinusMinutes(2), updatedAt = isoMinusMinutes(2)),
                ThreadSummary(id = "t-sub", projectId = "p", title = "Subagent", parentThreadId = "t-parent", relationshipToParent = "subagent", status = "running", pendingRequestKind = "command_approval", updatedAt = isoMinusMinutes(1)),
                ThreadSummary(id = "t-parent", projectId = "p", title = "Parent", status = "running", updatedAt = isoMinusMinutes(3)),
            ),
            syncedAtMillis = nowMillis,
            isLive = true,
        )

        val result = aggregateInbox(listOf(staleSnapshot, liveSnapshot), nowMillis = nowMillis)

        assertEquals(1, result.machines.size)
        assertEquals(2, result.entries.size)
        val byId = result.entries.associateBy { it.threadId }
        assertEquals("Fresh", byId["t1"]?.title)
        // Subagent approval bubbles up to parent thread, making parent NeedsYou while hiding subagent itself.
        assertEquals(InboxBucket.NeedsYou, byId["t-parent"]?.bucket)
        assertEquals(InboxActionKind.Approve, byId["t-parent"]?.actionKind)
        assertNull(byId["t-sub"])
        assertNull(byId["t-archived"])
        assertNull(byId["t-deleted"])
    }

    @Test
    fun autoRefreshRespectsCurrentMachineSshAndSixtySecondThrottle() {
        val now = 1_000_000L
        assertFalse(shouldAutoRefreshInboxMachine(isCurrent = true, isSsh = false, lastAttemptAtMillis = null, nowMillis = now))
        assertFalse(shouldAutoRefreshInboxMachine(isCurrent = false, isSsh = true, lastAttemptAtMillis = null, nowMillis = now))
        assertTrue(shouldAutoRefreshInboxMachine(isCurrent = false, isSsh = false, lastAttemptAtMillis = null, nowMillis = now))
        assertFalse(shouldAutoRefreshInboxMachine(isCurrent = false, isSsh = false, lastAttemptAtMillis = now - 59_999L, nowMillis = now))
        assertTrue(shouldAutoRefreshInboxMachine(isCurrent = false, isSsh = false, lastAttemptAtMillis = now - 60_000L, nowMillis = now))
    }
}
