package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.InboxMachineSyncState
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.ThreadSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class UnreadShelfSplitTest {

    private fun thread(id: String) = ThreadSummary(id = id, projectId = "p1", title = "Thread $id")

    @Test
    fun splitsUnreadIntoDedicatedSectionBetweenWorkingAndRecent() {
        val sections = listOf(
            ThreadSection("Needs you", listOf(thread("n1"))),
            ThreadSection("Working", listOf(thread("w1"))),
            ThreadSection("Recent", listOf(thread("r-unread"), thread("r-read"))),
            ThreadSection("Settled", listOf(thread("s1")), folded = true),
        )

        val split = splitUnreadFromRecentSections(sections, unreadIds = setOf("r-unread"))
        assertEquals(listOf("Needs you", "Working", "Unread", "Recent", "Settled"), split.map { it.title })
        assertEquals(listOf("r-unread"), split[2].threads.map { it.id })
        assertEquals(listOf("r-read"), split[3].threads.map { it.id })
    }

    @Test
    fun omitsEmptyRecentWhenAllRecentThreadsAreUnreadAndNoOpsWhenNoneUnread() {
        val sections = listOf(
            ThreadSection("Working", listOf(thread("w1"))),
            ThreadSection("Recent", listOf(thread("r1"), thread("r2"))),
        )

        val allUnread = splitUnreadFromRecentSections(sections, unreadIds = setOf("r1", "r2"))
        assertEquals(listOf("Working", "Unread"), allUnread.map { it.title })
        assertEquals(listOf("r1", "r2"), allUnread[1].threads.map { it.id })

        val noneUnread = splitUnreadFromRecentSections(sections, unreadIds = emptySet())
        assertEquals(listOf("Working", "Recent"), noneUnread.map { it.title })
    }

    @Test
    fun splitsUnreadEntriesInMultiMachineScopedSections() {
        val p1 = Project("p1", "Repo")
        val e1 = ScopedThreadEntry("env-a", "Mac", true, false, InboxMachineSyncState.Live, thread("t1"), p1)
        val e2 = ScopedThreadEntry("env-b", "VPS", false, false, InboxMachineSyncState.Live, thread("t2"), p1)
        val w1 = ScopedThreadEntry("env-a", "Mac", true, false, InboxMachineSyncState.Live, thread("tw"), p1)
        val sections = listOf(
            ScopedThreadSection("Working", listOf(w1)),
            ScopedThreadSection("Recent", listOf(e1, e2)),
        )

        val split = splitUnreadFromScopedSections(sections, unreadKeys = setOf(e2.stableKey))
        assertEquals(listOf("Working", "Unread", "Recent"), split.map { it.title })
        assertEquals(listOf(e2.stableKey), split[1].entries.map { it.stableKey })
        assertEquals(listOf(e1.stableKey), split[2].entries.map { it.stableKey })
    }

    @Test
    fun clickingUnreadThreadsPromotesThemSequentiallyToTopOfRecent() {
        val tRecentNewest = ThreadSummary(id = "r-new", projectId = "p1", title = "Newest", updatedAt = "2026-12-18T10:05:00Z")
        val tRecentOlder = ThreadSummary(id = "r-old", projectId = "p1", title = "Older", updatedAt = "2026-12-18T10:00:00Z")
        val tUnreadA = ThreadSummary(id = "u-a", projectId = "p1", title = "Unread A", updatedAt = "2026-12-18T09:50:00Z")
        val tUnreadB = ThreadSummary(id = "u-b", projectId = "p1", title = "Unread B", updatedAt = "2026-12-18T09:40:00Z")
        val sections = listOf(
            ThreadSection("Working", listOf(thread("w1"))),
            ThreadSection("Recent", listOf(tRecentNewest, tRecentOlder, tUnreadA, tUnreadB)),
        )
        val envId = "env-mac"
        val floor = maxRecentSortMillis(sections[1].threads)

        // Click Unread A first (even when client clock is behind server clock): lands at Recent[0].
        val promoA = nextRecentPromotionOrder(
            nowMillis = parseThreadTimestampMillis("2026-12-18T10:02:00Z"),
            existingMaxPromotion = 0L,
            floorMillis = floor,
        )
        val promotionsAfterA = mapOf(threadReadKey(envId, "u-a") to promoA)
        val splitAfterA = splitUnreadFromRecentSections(
            sections = sections,
            unreadIds = setOf("u-b"),
            environmentId = envId,
            recentPromotions = promotionsAfterA,
        )
        assertEquals(listOf("u-b"), splitAfterA.first { it.title == "Unread" }.threads.map { it.id })
        assertEquals(
            listOf("u-a", "r-new", "r-old"),
            splitAfterA.first { it.title == "Recent" }.threads.map { it.id },
        )

        // Click Unread B next: B lands at Recent[0], A shifts smoothly to Recent[1].
        val promoB = nextRecentPromotionOrder(
            nowMillis = parseThreadTimestampMillis("2026-12-18T10:02:00Z"),
            existingMaxPromotion = promoA,
            floorMillis = floor,
        )
        val promotionsAfterB = promotionsAfterA + (threadReadKey(envId, "u-b") to promoB)
        val splitAfterB = splitUnreadFromRecentSections(
            sections = sections,
            unreadIds = emptySet(),
            environmentId = envId,
            recentPromotions = promotionsAfterB,
        )
        assertEquals(listOf("Working", "Recent"), splitAfterB.map { it.title })
        assertEquals(
            listOf("u-b", "u-a", "r-new", "r-old"),
            splitAfterB.first { it.title == "Recent" }.threads.map { it.id },
        )

        // A genuinely newer thread update still rises naturally above older promotions.
        val tFresh = ThreadSummary(id = "r-fresh", projectId = "p1", title = "Fresh", updatedAt = "2026-12-18T10:20:00Z")
        val withFresh = listOf(ThreadSection("Recent", listOf(tFresh, tRecentNewest, tRecentOlder, tUnreadA, tUnreadB)))
        val splitWithFresh = splitUnreadFromRecentSections(
            sections = withFresh,
            unreadIds = emptySet(),
            environmentId = envId,
            recentPromotions = promotionsAfterB,
        )
        assertEquals(
            listOf("r-fresh", "u-b", "u-a", "r-new", "r-old"),
            splitWithFresh.single().threads.map { it.id },
        )
    }

    @Test
    fun multiMachineScopedRecentHonorsUnreadPromotionOrder() {
        val p1 = Project("p1", "Repo")
        val eNew = ScopedThreadEntry("env-a", "Mac", true, false, InboxMachineSyncState.Live, ThreadSummary(id = "r1", projectId = "p1", title = "R1", updatedAt = "2026-12-18T10:05:00Z"), p1)
        val eU1 = ScopedThreadEntry("env-b", "VPS", false, false, InboxMachineSyncState.Live, ThreadSummary(id = "u1", projectId = "p1", title = "U1", updatedAt = "2026-12-18T09:50:00Z"), p1)
        val eU2 = ScopedThreadEntry("env-a", "Mac", true, false, InboxMachineSyncState.Live, ThreadSummary(id = "u2", projectId = "p1", title = "U2", updatedAt = "2026-12-18T09:40:00Z"), p1)
        val sections = listOf(ScopedThreadSection("Recent", listOf(eNew, eU1, eU2)))
        val floor = threadRecentSortMillis(eNew.thread)
        val p1Rank = nextRecentPromotionOrder(0L, 0L, floor)
        val p2Rank = nextRecentPromotionOrder(0L, p1Rank, floor)

        val split = splitUnreadFromScopedSections(
            sections = sections,
            unreadKeys = emptySet(),
            recentPromotions = mapOf(eU1.stableKey to p1Rank, eU2.stableKey to p2Rank),
        )
        assertEquals(
            listOf(eU2.stableKey, eU1.stableKey, eNew.stableKey),
            split.single().entries.map { it.stableKey },
        )
    }
}
