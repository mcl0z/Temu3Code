package com.tajchert.trefoil.ui.shell

import com.tajchert.trefoil.core.model.ContextWindowUsage
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.ui.conversationContentWidthDp
import com.tajchert.trefoil.ui.conversationLayoutFor
import com.tajchert.trefoil.ui.settings.ChatWidthMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadContextSidebarTest {

    @Test
    fun visibilityRequiresWideTwoPaneConnectedWithoutHeavySidePanel() {
        assertTrue(
            shouldShowThreadContextSidebar(
                windowWidthDp = 1280f,
                twoPane = true,
                compactHeight = false,
                splitFold = false,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = false,
                userEnabled = true,
            ),
        )
        // Narrow phone or small tablet hides persistent right context rail.
        assertFalse(
            shouldShowThreadContextSidebar(
                windowWidthDp = 840f,
                twoPane = true,
                compactHeight = false,
                splitFold = false,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = false,
                userEnabled = true,
            ),
        )
        // Yields to heavy docked SidePanel (Changes / Preview / Screens / Agents).
        assertFalse(
            shouldShowThreadContextSidebar(
                windowWidthDp = 1440f,
                twoPane = true,
                compactHeight = false,
                splitFold = false,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = true,
                userEnabled = true,
            ),
        )
        // Respects user toggle.
        assertFalse(
            shouldShowThreadContextSidebar(
                windowWidthDp = 1440f,
                twoPane = true,
                compactHeight = false,
                splitFold = false,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = false,
                userEnabled = false,
            ),
        )
        // Hidden on split fold or compact height.
        assertFalse(
            shouldShowThreadContextSidebar(
                windowWidthDp = 1280f,
                twoPane = true,
                compactHeight = true,
                splitFold = false,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = false,
                userEnabled = true,
            ),
        )
        assertFalse(
            shouldShowThreadContextSidebar(
                windowWidthDp = 1280f,
                twoPane = true,
                compactHeight = false,
                splitFold = true,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = false,
                userEnabled = true,
            ),
        )
    }

    @Test
    fun formatsContextRatioAndProgressFraction() {
        assertEquals("—", formatContextSidebarRatio(null))
        assertEquals(0f, contextSidebarFraction(null), 0.0001f)

        val usage = ContextWindowUsage(usedTokens = 313_000L, maxTokens = 1_000_000L, usedPercentage = 31.3f)
        assertEquals("313k / 1m", formatContextSidebarRatio(usage).lowercase())
        assertEquals(0.313f, contextSidebarFraction(usage), 0.001f)

        val withoutPct = ContextWindowUsage(usedTokens = 250_000L, maxTokens = 500_000L, usedPercentage = null)
        assertEquals(0.5f, contextSidebarFraction(withoutPct), 0.001f)

        val usedOnly = ContextWindowUsage(usedTokens = 12_400L, maxTokens = null, usedPercentage = null)
        assertEquals("12k", formatContextSidebarRatio(usedOnly).lowercase())
        assertEquals(0f, contextSidebarFraction(usedOnly), 0.0001f)
    }

    @Test
    fun subtractingContextSidebarWidthPreservesFullReadingColumnAndAlignsPadding() {
        val totalPaneWidth = 1120f
        val effectiveWidth = conversationContentWidthDp(totalPaneWidth, ThreadContextSidebarWidth.value)
        val expectedEffectiveWidth = totalPaneWidth - ThreadContextSidebarWidth.value
        assertEquals(expectedEffectiveWidth, effectiveWidth, 0.001f)

        val layout = conversationLayoutFor(effectiveWidth, ChatWidthMode.Comfortable)
        assertTrue(layout.wide)
        assertEquals(760f, layout.columnWidth, 0.001f)
        // Real list width minus 2 * contentPadding equals the full 760dp reading column (matching the composer).
        assertEquals((expectedEffectiveWidth - 760f) / 2f, layout.contentPadding, 0.001f)
        assertEquals(760f, effectiveWidth - 2f * layout.contentPadding, 0.001f)

        val fullLayout = conversationLayoutFor(effectiveWidth, ChatWidthMode.Full)
        assertEquals(24f, fullLayout.contentPadding, 0.001f)
        assertEquals(expectedEffectiveWidth - 48f, fullLayout.columnWidth, 0.001f)
    }

    @Test
    fun partitionsRelationsWithWorkingAndNeedsYouAboveCollapsedFinished() {
        val rows = listOf(
            SidebarRelationEntry("1", "Old done", SidebarRelationStatus.Done, false, "t1", null, sortOrderMs = 1_000L),
            SidebarRelationEntry("2", "Working A", SidebarRelationStatus.Working, false, "t2", null, sortOrderMs = 2_000L),
            SidebarRelationEntry("3", "Failed task", SidebarRelationStatus.Error, false, "t3", null, sortOrderMs = 5_000L),
            SidebarRelationEntry("4", "Needs input", SidebarRelationStatus.NeedsYou, false, "t4", null, sortOrderMs = 3_000L),
            SidebarRelationEntry("5", "Working B", SidebarRelationStatus.Working, true, "t5", null, sortOrderMs = 4_000L),
            SidebarRelationEntry("6", "Newest done", SidebarRelationStatus.Done, false, "t6", null, sortOrderMs = 6_000L),
        )
        val partitioned = partitionSidebarRelations(rows)
        assertEquals(listOf("4", "5", "2"), partitioned.active.map { it.key })
        assertEquals(listOf("6", "3", "1"), partitioned.finished.map { it.key })
    }

    @Test
    fun idleSubagentChildThreadMapsToDoneNeverNeedsYou() {
        val idleChild = ThreadSummary(
            id = "c1",
            projectId = "p1",
            title = "Audiobook UX fixes",
            status = "idle",
            parentThreadId = "parent",
            relationshipToParent = "subagent",
            creationSource = "provider",
        )
        assertEquals(SidebarRelationStatus.Done, sidebarRelationStatusFromThread(idleChild))

        val inputChild = idleChild.copy(id = "c2", pendingRequestKind = "user_input")
        assertEquals(SidebarRelationStatus.NeedsYou, sidebarRelationStatusFromThread(inputChild))

        val approvalChild = idleChild.copy(id = "c3", pendingRequestKind = "approval")
        assertEquals(SidebarRelationStatus.NeedsYou, sidebarRelationStatusFromThread(approvalChild))

        val runningChild = idleChild.copy(id = "c4", activityRunStatus = "running")
        assertEquals(SidebarRelationStatus.Working, sidebarRelationStatusFromThread(runningChild))

        val completedSubagentWithStalePending = Subagent(
            id = "s1",
            threadId = "parent",
            childThreadId = "c1",
            status = "completed",
            pendingRequestKind = "approval",
        )
        assertEquals(
            SidebarRelationStatus.Done,
            sidebarRelationStatusFromSubagent(completedSubagentWithStalePending, idleChild),
        )
    }

    @Test
    fun phoneContextDrawerWidthCoversTwoThirdsAndProtectsSmallViewports() {
        // 400dp phone viewport -> ~266.7dp (exact 2/3)
        assertEquals(400f * 2f / 3f, computeContextDrawerWidthDp(400f), 0.1f)
        // 430dp phone viewport -> ~286.7dp (exact 2/3)
        assertEquals(430f * 2f / 3f, computeContextDrawerWidthDp(430f), 0.1f)
        // Narrow 360dp phone enforces readable minimum 260dp while leaving >= 100dp scrim space.
        assertEquals(260f, computeContextDrawerWidthDp(360f), 0.1f)
        // Wide single-pane caps at 360dp.
        assertEquals(360f, computeContextDrawerWidthDp(620f), 0.1f)
    }

    @Test
    fun phoneContextDrawerSettleRespectsFlingVelocityAndThresholds() {
        val fling = 1000f
        // Fast left flick opens even with small travel; fast right flick closes.
        assertTrue(resolveContextDrawerTargetOpen(0.10f, startedOpen = false, velocityXPxPerSec = -1200f, flingThresholdPxPerSec = fling))
        assertFalse(resolveContextDrawerTargetOpen(0.90f, startedOpen = true, velocityXPxPerSec = 1200f, flingThresholdPxPerSec = fling))
        // Slow drag uses asymmetric thresholds (28% to open, 72% to stay open).
        assertFalse(resolveContextDrawerTargetOpen(0.20f, startedOpen = false, velocityXPxPerSec = 0f, flingThresholdPxPerSec = fling))
        assertTrue(resolveContextDrawerTargetOpen(0.32f, startedOpen = false, velocityXPxPerSec = 0f, flingThresholdPxPerSec = fling))
        assertTrue(resolveContextDrawerTargetOpen(0.75f, startedOpen = true, velocityXPxPerSec = 0f, flingThresholdPxPerSec = fling))
        assertFalse(resolveContextDrawerTargetOpen(0.65f, startedOpen = true, velocityXPxPerSec = 0f, flingThresholdPxPerSec = fling))
    }
}
