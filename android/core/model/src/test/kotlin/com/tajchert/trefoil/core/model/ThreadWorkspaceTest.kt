package com.tajchert.trefoil.core.model

import org.junit.Assert.*
import org.junit.Test

class ThreadWorkspaceTest {
    private val prefix = "This thread's workspace folder no longer exists or is not a directory: "

    @Test fun missingWorkspacePathReadsCurrentAndLegacyMessages() {
        assertEquals("/src/app", missingWorkspacePath("$prefix/src/app"))
        assertEquals("/src/app", missingWorkspacePath("$prefix/src/app. Restore the folder at this path before retrying."))
        assertNull(missingWorkspacePath(null))
        assertNull(missingWorkspacePath("Provider crashed"))
        assertNull("The prefix must start the message", missingWorkspacePath("Error: $prefix/src/app"))
    }

    @Test fun aThreadIsMissingItsWorkspaceOnlyWhenTheErrorNamesItsOwnCwd() {
        val project = Project("p", "P", "/src/app")
        val thread = ThreadSummary("t", "p", "T", lastError = "$prefix/src/app")
        assertEquals("/src/app", thread.missingWorkspace(project))
        assertNull("No project root and no worktree: nothing to compare", thread.missingWorkspace(null))
        assertNull("An earlier workspace's error does not count", thread.copy(lastError = "$prefix/old").missingWorkspace(project))
        assertNull(thread.copy(lastError = null).missingWorkspace(project))
        val worktree = thread.copy(worktreePath = "/wt/feature", lastError = "$prefix/wt/feature")
        assertEquals("/wt/feature", worktree.missingWorkspace(project))
        assertNull("A worktree thread runs in its worktree, not the root", worktree.copy(lastError = "$prefix/src/app").missingWorkspace(project))
        assertEquals("/wt/feature", worktree.workspaceCwd(project))
        assertEquals("/src/app", thread.copy(worktreePath = " ").workspaceCwd(project))
    }

    @Test fun awaitingAdoptionNeedsAMovedFencedNotAdoptedThread() {
        val moved = ThreadSummary("thread:import:abc", "p", "T", linkOrigin = ThreadLinkOrigin("Laptop", access = "operate"))
        assertTrue(moved.isAwaitingAdoption)
        assertTrue("An origin without a recorded access stays fenced", moved.copy(linkOrigin = ThreadLinkOrigin("Laptop")).isAwaitingAdoption)
        assertFalse(moved.copy(linkOrigin = ThreadLinkOrigin("Laptop", access = "full-access")).isAwaitingAdoption)
        assertFalse(moved.copy(linkOrigin = ThreadLinkOrigin("Laptop", access = "operate", adopted = true)).isAwaitingAdoption)
        assertFalse(moved.copy(linkOrigin = null).isAwaitingAdoption)
        assertFalse("Only moved threads", moved.copy(id = "t1").isAwaitingAdoption)
        assertTrue(isMovedThreadId("thread:import:x"))
        assertFalse(isMovedThreadId("thread:x"))
    }
}
