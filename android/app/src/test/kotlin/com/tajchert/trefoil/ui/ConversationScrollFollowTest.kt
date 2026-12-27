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

    @Test
    fun smoothBottomFollowGlidesProgressivelyWithoutOvershootAndSnapsCleanly() {
        assertEquals(0f, computeSmoothBottomFollowStep(0f, 1f / 120f), 1e-4f)
        assertEquals(0f, computeSmoothBottomFollowStep(-10f, 1f / 120f), 1e-4f)

        // Sub-epsilon remaining distance snaps cleanly on the final frame.
        assertEquals(1.0f, computeSmoothBottomFollowStep(1.0f, 1f / 120f), 1e-4f)

        // Larger growth (e.g. 72px new wrapped line) glides progressively instead of jumping in one frame.
        val first120Hz = computeSmoothBottomFollowStep(72f, 1f / 120f)
        assertTrue("First 120Hz step should be gentle and non-jumping (got $first120Hz)", first120Hz in 4f..14f)

        // Frame-rate independence: two 120Hz frames cover virtually the same distance as one 60Hz frame.
        var rem120 = 120f
        repeat(2) { rem120 -= computeSmoothBottomFollowStep(rem120, 1f / 120f) }
        val rem60 = 120f - computeSmoothBottomFollowStep(120f, 1f / 60f)
        assertTrue("120Hz and 60Hz glide rates should match (rem120=$rem120, rem60=$rem60)", kotlin.math.abs(rem120 - rem60) < 0.5f)

        // Converges strictly to zero within ~35 frames at 120Hz without ever overshooting.
        var remaining = 180f
        var frames = 0
        while (remaining > 0f && frames < 80) {
            val step = computeSmoothBottomFollowStep(remaining, 1f / 120f)
            assertTrue("Step must stay bounded by remaining", step > 0f && step <= remaining + 1e-4f)
            remaining -= step
            frames++
        }
        assertEquals(0f, remaining, 1e-4f)
        assertTrue("Should settle smoothly in 15..55 frames at 120Hz (frames=$frames)", frames in 15..55)
    }
}
