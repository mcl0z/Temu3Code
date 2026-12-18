package com.tajchert.trefoil.ui.settings

import com.tajchert.trefoil.core.model.ArchivedLoadStatus
import com.tajchert.trefoil.core.model.ArchivedThreadsState
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.InboxMachineSnapshot
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArchivedThreadsSettingsTest {
    private val envA = SavedEnvironment(id = "env-a", name = "MacBook", baseUrl = "https://a.local", accessToken = "tok-a")
    private val envB = SavedEnvironment(id = "env-b", name = "WinPC", baseUrl = "https://b.local", accessToken = "tok-b")

    @Test
    fun collectsAcrossMachinesExcludesSubagentsAndGroupsByProject() {
        val state = ClientState(
            environment = envA,
            connection = ConnectionStatus.Connected,
            canWriteThreads = true,
            projects = listOf(Project("p1", "Temu3Code", "/work/t3")),
            archived = ArchivedThreadsState(
                status = ArchivedLoadStatus.Loaded,
                threads = listOf(
                    ThreadSummary("t1", "p1", "Fix table layout", archived = true, archivedAt = "2026-12-18T10:00:00Z"),
                    ThreadSummary(
                        id = "t-sub",
                        projectId = "p1",
                        title = "Hidden subagent",
                        archived = true,
                        archivedAt = "2026-12-18T11:00:00Z",
                        parentThreadId = "t1",
                        relationshipToParent = "subagent",
                    ),
                ),
                projects = listOf(Project("p1", "Temu3Code", "/work/t3")),
            ),
        )
        val aggregation = InboxAggregationResult(
            snapshots = listOf(
                InboxMachineSnapshot(
                    environmentId = envB.id,
                    environmentName = envB.name,
                    isCurrent = false,
                    isSsh = false,
                    projects = listOf(Project("p2", "InspectD", "C:\\")),
                    threads = emptyList(),
                    syncedAtMillis = 1L,
                    isLive = true,
                    archivedThreads = listOf(
                        ThreadSummary("t2", "p2", "Inspect D Drive", archived = true, archivedAt = "2026-12-18T11:30:00Z"),
                    ),
                    archivedProjects = listOf(Project("p2", "InspectD", "C:\\")),
                    archivedStatus = ArchivedLoadStatus.Loaded,
                ),
            ),
        )

        val entries = collectArchivedSettingsEntries(state, aggregation)
        assertEquals(listOf("env-b:t2", "env-a:t1"), entries.map { it.stableKey })

        val allGroups = filterAndGroupArchivedEntries(entries, machineIdFilter = null, query = "", untitledProjectLabel = "General")
        assertEquals(2, allGroups.size)
        assertEquals("InspectD", allGroups[0].title)
        assertEquals("WinPC", allGroups[0].environmentName)
        assertEquals("Temu3Code", allGroups[1].title)
        assertEquals("MacBook", allGroups[1].environmentName)

        val filtered = filterAndGroupArchivedEntries(entries, machineIdFilter = envA.id, query = "table", untitledProjectLabel = "General")
        assertEquals(1, filtered.size)
        assertEquals("Temu3Code", filtered.single().title)
        assertNull(filtered.single().environmentName)
        assertEquals(listOf("t1"), filtered.single().entries.map { it.thread.id })
    }
}
