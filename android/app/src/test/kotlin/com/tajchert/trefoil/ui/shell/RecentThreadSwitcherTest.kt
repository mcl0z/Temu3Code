package com.tajchert.trefoil.ui.shell

import com.tajchert.trefoil.core.model.THREAD_GROUP_ICON_COLORS
import com.tajchert.trefoil.core.model.ThreadGroupIcon
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.ui.countMonogramGraphemes
import com.tajchert.trefoil.ui.resolveThreadGroupLucideIcon
import com.tajchert.trefoil.ui.threadGroupColorSpec
import com.tajchert.trefoil.ui.threadGroupIconColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentThreadSwitcherTest {
    private fun thread(
        id: String,
        updatedAt: String? = null,
        archived: Boolean = false,
        relationshipToParent: String? = null,
        sideChat: Boolean = false,
    ) = ThreadSummary(
        id = id,
        projectId = "p1",
        title = "Thread $id",
        updatedAt = updatedAt,
        archived = archived,
        relationshipToParent = relationshipToParent,
        sideChat = sideChat,
    )

    @Test fun recordVisitMovesToFrontAndDeduplicates() {
        var visits = emptyList<String>()
        visits = recordRecentThreadVisit(visits, "t1")
        visits = recordRecentThreadVisit(visits, "t2")
        visits = recordRecentThreadVisit(visits, "t3")
        visits = recordRecentThreadVisit(visits, "t1")
        assertEquals(listOf("t1", "t3", "t2"), visits)
        assertEquals(listOf("t1", "t3", "t2"), recordRecentThreadVisit(visits, "t1"))
        assertEquals(listOf("t1", "t3", "t2"), recordRecentThreadVisit(visits, "  "))
    }

    @Test fun recentThreadOrderPrioritizesVisitsThenActivityAndSkipsHiddenThreads() {
        val threads = listOf(
            thread("t1", updatedAt = "2026-12-01T10:00:00Z"),
            thread("t2", updatedAt = "2026-12-01T09:00:00Z"),
            thread("t3", updatedAt = "2026-12-01T12:00:00Z"),
            thread("archived", updatedAt = "2026-12-01T13:00:00Z", archived = true),
            thread("sub", updatedAt = "2026-12-01T14:00:00Z", relationshipToParent = "subagent"),
            thread("side", updatedAt = "2026-12-01T15:00:00Z", sideChat = true),
        )
        val order = recentThreadOrder(visits = listOf("t2", "missing"), threads = threads, currentThreadId = "t1")
        assertEquals(listOf("t1", "t2", "t3"), order.ids)
        assertEquals(2, order.ownCount)
    }

    @Test fun recentThreadOrderCapsAtTenEntries() {
        val threads = (1..15).map { i ->
            val day = i.toString().padStart(2, '0')
            thread("t$i", updatedAt = "2026-12-${day}T10:00:00Z")
        }
        val order = recentThreadOrder(visits = emptyList(), threads = threads, currentThreadId = "t1")
        assertEquals(RECENT_THREAD_LIMIT, order.ids.size)
        assertEquals("t1", order.ids.first())
        assertEquals(1, order.ownCount)
        assertEquals("t15", order.ids[1])
    }

    @Test fun quickReleaseCommitsPreviousThreadWithoutShowingPopup() {
        val opened = openRecentSwitcher(
            order = listOf("t1", "t2", "t3"),
            backwards = false,
            covered = false,
            ownCount = 3,
        )
        assertNotNull(opened.state)
        assertFalse(opened.state!!.shown)
        assertEquals(1, opened.state!!.highlight)

        val committed = updateRecentSwitcher(opened.state!!, RecentSwitcherEvent.Commit)
        assertNull(committed.state)
        assertEquals("t2", committed.switchTo)
    }

    @Test fun coveredViewHighlightsMostRecentEntryFirst() {
        val single = openRecentSwitcher(order = listOf("t1"), backwards = false, covered = false, ownCount = 1)
        assertNull(single.state)

        val coveredSingle = openRecentSwitcher(order = listOf("t1"), backwards = false, covered = true, ownCount = 1)
        assertNotNull(coveredSingle.state)
        assertEquals(0, coveredSingle.state!!.highlight)

        val committed = updateRecentSwitcher(coveredSingle.state!!, RecentSwitcherEvent.Commit)
        assertEquals("t1", committed.switchTo)
    }

    @Test fun secondTabRevealsOverlayWrapsAroundAndEscapeCancels() {
        val opened = openRecentSwitcher(
            order = listOf("t1", "t2", "t3"),
            backwards = false,
            covered = false,
            ownCount = 2,
        ).state!!
        val stepped = updateRecentSwitcher(opened, RecentSwitcherEvent.Tab(backwards = false)).state!!
        assertTrue(stepped.shown)
        assertEquals(2, stepped.highlight)

        val wrapped = updateRecentSwitcher(stepped, RecentSwitcherEvent.Tab(backwards = false)).state!!
        assertEquals(0, wrapped.highlight)

        val back = updateRecentSwitcher(wrapped, RecentSwitcherEvent.Tab(backwards = true)).state!!
        assertEquals(2, back.highlight)

        val cancelled = updateRecentSwitcher(back, RecentSwitcherEvent.Cancel)
        assertNull(cancelled.state)
        assertNull(cancelled.switchTo)
    }

    @Test fun threadGroupVisualPaletteCoversAll18OfficialColorsAndMonogramLimits() {
        assertEquals(18, THREAD_GROUP_ICON_COLORS.size)
        for (color in THREAD_GROUP_ICON_COLORS) {
            assertNotNull("Missing palette spec for $color", threadGroupColorSpec(color))
        }
        assertNull(threadGroupIconColor(ThreadGroupIcon(kind = "emoji", emoji = "🔥", color = "red")))
        assertEquals("blue", threadGroupIconColor(ThreadGroupIcon(kind = "lucide", name = "rocket", color = "blue")))
        assertEquals(2, countMonogramGraphemes("🚀🔥"))
        assertEquals(3, countMonogramGraphemes("🚀🔥✨"))
        assertEquals(2, countMonogramGraphemes(" AI "))
        assertNotNull(resolveThreadGroupLucideIcon("rocket"))
        assertNotNull(resolveThreadGroupLucideIcon("unknown-fallback"))
    }
}
