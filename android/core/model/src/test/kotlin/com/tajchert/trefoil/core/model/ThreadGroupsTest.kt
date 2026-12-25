package com.tajchert.trefoil.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadGroupsTest {
    @Test fun adjacentGroupMembersKeepsGroupsTogetherAtFirstMembersPosition() {
        val ungrouped = listOf(
            ThreadSummary("u1", "p", "Ungrouped 1"),
            ThreadSummary("u2", "p", "Ungrouped 2"),
        )
        assertSame(ungrouped, adjacentGroupMembers(ungrouped))

        val g1 = ThreadGroup("g1", "Launch")
        val g2 = ThreadGroup("g2", "Cleanup")
        val rows = listOf(
            ThreadSummary("a", "p", "A"),
            ThreadSummary("b1", "p", "B1", group = g1),
            ThreadSummary("c", "p", "C"),
            ThreadSummary("d1", "p", "D1", group = g2),
            ThreadSummary("b2", "p", "B2", group = g1),
            ThreadSummary("d2", "p", "D2", group = g2),
            ThreadSummary("b3", "p", "B3", group = g1),
        )
        assertEquals(
            listOf("a", "b1", "b2", "b3", "c", "d1", "d2"),
            adjacentGroupMembers(rows).map { it.id },
        )
    }

    @Test fun threadGroupRowsComputesHeadingAndLastFlagByIdentity() {
        val g1 = ThreadGroup("g1", "Cross-machine")
        val first = ThreadSummary("same-id", "p1", "Local", group = g1)
        val second = ThreadSummary("same-id", "p1", "Local", group = g1)
        val plain = ThreadSummary("plain", "p1", "Plain")

        val outlines = threadGroupRows(listOf(plain, first, second))
        assertNull(outlines[plain])
        assertEquals(
            ThreadGroupRow("g1", "Cross-machine  ·  2", isLast = false, groupName = "Cross-machine", memberCount = 2, icon = null),
            outlines[first],
        )
        assertEquals(
            ThreadGroupRow("g1", heading = null, isLast = true, groupName = "Cross-machine", memberCount = 2, icon = null),
            outlines[second],
        )
        assertTrue(threadGroupRows(listOf(plain)).isEmpty())
    }

    @Test fun threadGroupRowsPicksRepresentativeIconAndPropagatesToEveryMember() {
        val icon = ThreadGroupIcon(kind = "lucide", name = "rocket", color = "blue")
        val noIcon = ThreadGroup("g1", "Release")
        val withIcon = ThreadGroup("g1", "Release", icon = icon)
        val first = ThreadSummary("t1", "p1", "First", group = noIcon)
        val second = ThreadSummary("t2", "p1", "Second", group = withIcon)

        val outlines = threadGroupRows(listOf(first, second))
        assertEquals(icon, outlines[first]?.icon)
        assertEquals(icon, outlines[second]?.icon)
        assertEquals("Release", outlines[first]?.groupName)
        assertEquals(2, outlines[first]?.memberCount)
    }

    @Test fun threadGroupNameDoesNotSplitSurrogatePairsAtLimit() {
        val name = threadGroupName("a".repeat(79) + "\uD83D\uDE80")!!
        assertEquals(79, name.length)
        assertFalse(name.last().isHighSurrogate())
    }
}
