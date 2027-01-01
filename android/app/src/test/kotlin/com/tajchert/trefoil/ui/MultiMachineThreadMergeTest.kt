package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.InboxMachineSnapshot
import com.tajchert.trefoil.core.model.InboxMachineSyncState
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadGroup
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.session.aggregateInbox
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.MAX_UI_ZOOM
import com.tajchert.trefoil.ui.settings.MIN_UI_ZOOM
import com.tajchert.trefoil.ui.settings.normalizeUiZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiMachineThreadMergeTest {

    private fun env(id: String, name: String) = SavedEnvironment(
        id = id,
        name = name,
        baseUrl = "https://$id.example.com",
        accessToken = "tok-$id",
    )

    private fun thread(
        id: String,
        title: String,
        projectId: String = "p1",
        updatedAt: String = "2026-12-18T10:00:00Z",
        status: String = "idle",
        pendingRequestKind: String? = null,
        group: ThreadGroup? = null,
    ) = ThreadSummary(
        id = id,
        title = title,
        projectId = projectId,
        updatedAt = updatedAt,
        createdAt = updatedAt,
        status = status,
        pendingRequestKind = pendingRequestKind,
        group = group,
    )

    @Test
    fun resolveAndToggleScopedMachinesAlwaysKeepsAtLeastOneMachine() {
        val envs = listOf(env("mac", "Mac"), env("win", "WinPC"), env("linux", "Server"))
        assertEquals(setOf("mac"), resolveEffectiveScopedMachineIds(envs, "mac", emptySet()))
        assertEquals(setOf("mac", "win"), resolveEffectiveScopedMachineIds(envs, "mac", setOf("mac", "win", "gone")))
        assertTrue(isMultiMachineScopeActive(setOf("mac", "win"), "mac"))
        assertFalse(isMultiMachineScopeActive(setOf("mac"), "mac"))

        val toggledOn = toggleScopedMachineId(setOf("mac"), "win", "mac")
        assertEquals(setOf("mac", "win"), toggledOn)
        val toggledOff = toggleScopedMachineId(toggledOn, "win", "mac")
        assertEquals(setOf("mac"), toggledOff)
        // Cannot uncheck the last remaining machine
        assertEquals(setOf("mac"), toggleScopedMachineId(setOf("mac"), "mac", "mac"))
    }

    @Test
    fun mergesThreadsAcrossMachinesWithoutIdOrGroupCollisionsAndDisambiguatesProjects() {
        val mac = env("mac", "MacMini")
        val win = env("win", "WinBox")
        val sharedProject = Project(id = "proj-1", title = "Temu3Code", path = "/work/Temu3Code")
        val macThread = thread(
            id = "same-id",
            title = "Mac task",
            projectId = "proj-1",
            updatedAt = "2026-12-18T10:05:00Z",
            group = ThreadGroup(id = "grp-1", name = "Release"),
        )
        val winThread = thread(
            id = "same-id",
            title = "Win approval task",
            projectId = "proj-1",
            updatedAt = "2026-12-18T10:06:00Z",
            pendingRequestKind = "approval",
            group = ThreadGroup(id = "grp-1", name = "Release"),
        )

        val agg: InboxAggregationResult = aggregateInbox(
            listOf(
                InboxMachineSnapshot(
                    environmentId = "mac",
                    environmentName = "MacMini",
                    isCurrent = true,
                    isSsh = false,
                    projects = listOf(sharedProject),
                    threads = listOf(macThread),
                    syncedAtMillis = 1_700_000_000_000L,
                    isLive = true,
                ),
                InboxMachineSnapshot(
                    environmentId = "win",
                    environmentName = "WinBox",
                    isCurrent = false,
                    isSsh = false,
                    projects = listOf(sharedProject),
                    threads = listOf(winThread),
                    syncedAtMillis = 1_700_000_000_000L,
                    isLive = false,
                ),
            ),
            nowMillis = 1_700_000_010_000L,
        )

        val slice = ThreadListStateSlice(
            environment = mac,
            connection = ConnectionStatus.Connected,
            activeRoute = null,
            busy = false,
            shellLoaded = true,
            shellLive = true,
            threads = listOf(macThread),
            projects = listOf(sharedProject),
            hasModels = true,
            providers = emptyList(),
            olderSettled = null,
            canLaunchThreads = true,
            canWriteThreads = true,
            threadActionsConfigured = true,
            sidebarThreadGroupTint = false,
            hostPressure = null,
        )

        val merged = mergeMultiMachineThreads(
            currentSlice = slice,
            effectiveScopeIds = setOf("mac", "win"),
            savedEnvironments = listOf(mac, win),
            aggregation = agg,
            selectedProjectKey = null,
            query = "",
            filter = ThreadFilter.All,
            nowMillis = 1_700_000_010_000L,
        )

        assertEquals(2, merged.totalListedCount)
        assertEquals(2, merged.counts[ThreadFilter.All])
        assertEquals(1, merged.counts[ThreadFilter.NeedsYou])
        // Same project title across two machines gets disambiguated with machine names.
        assertEquals(listOf("Temu3Code · MacMini", "Temu3Code · WinBox"), merged.projects.map { it.displayLabel })
        // Searching by machine name matches only that machine's threads.
        val winOnly = mergeMultiMachineThreads(
            currentSlice = slice,
            effectiveScopeIds = setOf("mac", "win"),
            savedEnvironments = listOf(mac, win),
            aggregation = agg,
            selectedProjectKey = null,
            query = "WinBox",
            filter = ThreadFilter.All,
            nowMillis = 1_700_000_010_000L,
        )
        assertEquals(1, winOnly.sections.sumOf { it.entries.size })
        assertEquals("win", winOnly.sections.first().entries.first().environmentId)
        assertEquals(InboxMachineSyncState.Synced, merged.scopedMachines.first { it.environmentId == "win" }.syncState)
    }

    @Test
    fun switchingDesktopPrimaryReusesTheOrderButUpdatesOwnershipAndRealActivity() {
        val machines = listOf(env("win", "Windows"), env("mac", "Mac"))
        val snapshots = machines.map { machine ->
            InboxMachineSnapshot(
                machine.id, machine.name, isCurrent = false, isSsh = false,
                projects = listOf(Project("p1", "Project")),
                threads = listOf(thread("same-id", machine.name), thread("other", "Second")),
                syncedAtMillis = 1000L, isLive = true,
            )
        }
        val cache = ThreadListDerivedCache()
        var sorts = 0
        fun merge(index: Int, rows: List<ThreadSummary> = snapshots[index].threads) = mergeMultiMachineThreads(
            currentEnvironment = machines[index],
            currentConnection = ConnectionStatus.Connected,
            currentShellLive = true,
            currentShellLoaded = true,
            currentProjects = snapshots[index].projects,
            currentThreads = rows,
            currentRowProviders = emptyList(),
            effectiveScopeIds = setOf("mac", "win"),
            savedEnvironments = machines,
            aggregation = aggregateInbox(snapshots, nowMillis = 1000L),
            selectedProjectKey = null,
            query = "",
            filter = ThreadFilter.All,
            nowMillis = 1000L,
            preferCurrentMachine = false,
            resolveShelves = { threads ->
                cache.shelves(threads, null, 0, false, 1000L) {
                    sorts++
                    threadShelves(threads, 1000L, alreadyNormalized = true)
                }
            },
        )
        val first = merge(0)
        val second = merge(1)
        assertEquals(1, sorts)
        assertEquals(first.projects, second.projects)
        assertEquals(listOf("win", "mac"), second.scopedMachines.map { it.environmentId })
        assertEquals(first.sections.flatMap { it.entries }.map { it.stableKey },
            second.sections.flatMap { it.entries }.map { it.stableKey })
        assertEquals("mac", second.scopedMachines.single { it.isCurrent }.environmentId)
        for (entry in second.sections.flatMap { it.entries }) {
            assertEquals(entry.environmentId == "mac", entry.isCurrentMachine)
        }

        val updated = merge(1, snapshots[1].threads.map {
            if (it.id == "same-id") it.copy(pendingRequestKind = "approval") else it
        })
        assertEquals(2, sorts)
        assertEquals(1, updated.counts[ThreadFilter.NeedsYou])
        assertEquals(4, updated.totalListedCount)
    }

    @Test
    fun uiZoomNormalizesSnapsAndRoundTripsWireMap() {
        assertEquals(1.0f, normalizeUiZoom(Float.NaN), 0.001f)
        assertEquals(MIN_UI_ZOOM, normalizeUiZoom(0.2f), 0.001f)
        assertEquals(MAX_UI_ZOOM, normalizeUiZoom(3.0f), 0.001f)
        assertEquals(1.15f, normalizeUiZoom(1.14f), 0.001f)

        val saved = ClientAppearanceSettings(uiZoom = 1.25f)
        val restored = ClientAppearanceSettings.fromWireMap(saved.toWireMap())
        assertEquals(1.25f, restored.uiZoom, 0.001f)
    }
}
