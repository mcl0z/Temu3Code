package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.InboxMachineSnapshot
import com.tajchert.trefoil.core.model.InboxMachineSyncState
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationScrollFollowTest {

    @Test
    fun tallSettledTrailingMessageIsNotNearBottomWhenScrolledUp() {
        // Long settled thread: item 18 is a 4000px tall assistant reply, item 19 is the 14dp trailing spacer.
        // Reader scrolled up 1200px into item 18 so item 19 is offscreen below viewport (lastVisibleIndex == 18).
        assertFalse(
            isNearConversationBottom(
                canScrollForward = true,
                totalItemsCount = 20,
                lastVisibleIndex = 18,
                lastVisibleEndOffset = 2000,
                viewportEndOffset = 800,
                thresholdPx = 144,
            ),
        )
    }

    @Test
    fun trailingSpacerBeyondThresholdIsNotNearBottom() {
        assertFalse(
            isNearConversationBottom(
                canScrollForward = true,
                totalItemsCount = 20,
                lastVisibleIndex = 19,
                lastVisibleEndOffset = 1050,
                viewportEndOffset = 800,
                thresholdPx = 144,
            ),
        )
    }

    @Test
    fun trailingSpacerWithinThresholdOrCannotScrollForwardIsNearBottom() {
        assertTrue(
            isNearConversationBottom(
                canScrollForward = true,
                totalItemsCount = 20,
                lastVisibleIndex = 19,
                lastVisibleEndOffset = 840,
                viewportEndOffset = 800,
                thresholdPx = 144,
            ),
        )
        assertTrue(
            isNearConversationBottom(
                canScrollForward = false,
                totalItemsCount = 20,
                lastVisibleIndex = 18,
                lastVisibleEndOffset = 2000,
                viewportEndOffset = 800,
                thresholdPx = 144,
            ),
        )
    }

    @Test
    fun duplicateThreadIdsAreDeduplicatedAcrossSingleAndMultiMachineLists() {
        val dup1 = ThreadSummary(id = "t-dup", projectId = "p1", title = "First", updatedAt = "2026-12-19T10:00:00Z")
        val dup2 = ThreadSummary(id = "t-dup", projectId = "p1", title = "Second", updatedAt = "2026-12-19T09:00:00Z")
        val other = ThreadSummary(id = "t-other", projectId = "p1", title = "Other", updatedAt = "2026-12-19T08:00:00Z")

        val singleRows = threadListRows(listOf(dup1, dup2, other), environmentId = "env-a")
        assertEquals(listOf("t-dup", "t-other"), singleRows.map { it.id })

        val envA = SavedEnvironment(id = "env-a", name = "local", baseUrl = "http://127.0.0.1:3773", accessToken = "tok")
        val envB = SavedEnvironment(id = "env-b", name = "mcl", baseUrl = "http://127.0.0.1:3774", accessToken = "tok")
        val merged = mergeMultiMachineThreads(
            currentSlice = ThreadListStateSlice.from(
                com.tajchert.trefoil.core.model.ClientState(
                    environment = envA,
                    projects = listOf(Project(id = "p1", title = "App", path = "/app")),
                    threads = listOf(dup1, dup2, other),
                ),
            ),
            effectiveScopeIds = setOf("env-a", "env-b"),
            savedEnvironments = listOf(envA, envB),
            aggregation = InboxAggregationResult(
                snapshots = listOf(
                    InboxMachineSnapshot(
                        environmentId = "env-b",
                        environmentName = "mcl",
                        isCurrent = false,
                        isSsh = true,
                        projects = listOf(Project(id = "p1", title = "App", path = "/app")),
                        threads = listOf(dup1, dup2),
                        syncedAtMillis = 1_000L,
                        isLive = true,
                        isRefreshing = false,
                        errorMessage = null,
                    ),
                ),
            ),
            selectedProjectKey = null,
            query = "",
            filter = ThreadFilter.All,
            nowMillis = 2_000L,
            currentRefreshing = false,
        )
        val allKeys = merged.sections.flatMap { sec -> sec.entries.map { it.stableKey } }
        assertEquals(allKeys.distinct(), allKeys)
        assertEquals(3, allKeys.size)
    }
}
