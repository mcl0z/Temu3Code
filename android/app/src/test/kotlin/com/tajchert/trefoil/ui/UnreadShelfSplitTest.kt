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
}
