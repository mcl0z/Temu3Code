package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.InboxMachineSnapshot
import com.tajchert.trefoil.core.model.InboxMachineSyncState
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.SshProfile
import com.tajchert.trefoil.core.model.ThreadSummary
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiMachineLivePoolTest {

    internal class InMemoryShellCacheStore : ShellCacheStore {
        private val map = LinkedHashMap<String, CachedShell>()
        private var nextTicket = 0L

        override fun ticket(environmentId: String): ShellCacheTicket =
            ShellCacheTicket(0L, ++nextTicket)

        override fun valid(environmentId: String, ticket: ShellCacheTicket): Boolean = true

        override suspend fun read(environmentId: String): CachedShell? = map[environmentId]

        override suspend fun write(shell: CachedShell, ticket: ShellCacheTicket): Boolean {
            map[shell.environmentId] = shell
            return true
        }

        override suspend fun delete(environmentId: String) {
            map.remove(environmentId)
        }

        override suspend fun retainOnly(environmentIds: Set<String>) {
            map.keys.retainAll(environmentIds)
        }
    }

    @Test
    fun aggregatorMarksPooledLiveNonCurrentMachineAsLiveAndNotCached() {
        val now = Instant.parse("2026-12-18T10:00:00Z").toEpochMilli()
        val mac = InboxMachineSnapshot(
            environmentId = "env-mac",
            environmentName = "Mac mini",
            isCurrent = true,
            isSsh = false,
            projects = listOf(Project("p1", "MacApp")),
            threads = listOf(
                ThreadSummary(
                    id = "t-mac",
                    projectId = "p1",
                    title = "Local work",
                    status = "running",
                    activityRunStatus = "running",
                    activityRunStartedAt = Instant.ofEpochMilli(now - 60_000L).toString(),
                ),
            ),
            syncedAtMillis = now,
            isLive = true,
        )
        val vps = InboxMachineSnapshot(
            environmentId = "env-vps",
            environmentName = "VPS",
            isCurrent = false,
            isSsh = false,
            projects = listOf(Project("p2", "ApiSvc")),
            threads = listOf(
                ThreadSummary(
                    id = "t-vps",
                    projectId = "p2",
                    title = "Live remote build",
                    status = "running",
                    activityRunStatus = "running",
                    activityRunStartedAt = Instant.ofEpochMilli(now - 30_000L).toString(),
                ),
            ),
            syncedAtMillis = now,
            isLive = true,
        )

        val result = aggregateInbox(listOf(mac, vps), nowMillis = now)
        val vpsStatus = result.machines.first { it.environmentId == "env-vps" }
        val vpsEntry = result.entries.first { it.threadId == "t-vps" }

        assertEquals(InboxMachineSyncState.Live, vpsStatus.syncState)
        assertFalse(vpsEntry.isCached)
    }

    @Test
    fun activeClientSlotSwapsSynchronouslyAndKeepsPreviousHandleIntact() {
        val rootScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val slot = ActiveClientSlot(rootScope) { childScope -> T3Client(childScope) }
            val firstHandle = slot.handle
            val secondHandle = slot.newFreshHandle()

            val envB = SavedEnvironment("env-b", "Machine B", "https://b.invalid", "tok-b")
            secondHandle.client.restoreShell(
                CachedShell(
                    environmentId = envB.id,
                    projects = listOf(Project("p-b", "RepoB")),
                    threads = listOf(ThreadSummary(id = "t-b", projectId = "p-b", title = "Remote B")),
                    cursor = null,
                    savedAtMillis = 1234L,
                ),
            )

            val previous = slot.swap(secondHandle)
            assertSame(firstHandle, previous)
            assertSame(secondHandle.client, slot.client)
            assertEquals(slot.client.state.value, slot.state.value)

            previous.close()
            slot.close()
        } finally {
            rootScope.cancel()
        }
    }

    @Test
    fun switchingPrimaryKeepsLiveWorkingRowsUntilThePoolTakesOver() {
        val root = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val controller = MultiMachineInboxController(
            scope = root, shellCache = InMemoryShellCacheStore(),
            createShortClient = { error("No network during handoff") },
            isNetworkAvailable = { false },
        )
        try {
            val a = SavedEnvironment("a", "A", "https://a.invalid", "fixture")
            val b = SavedEnvironment("b", "B", "https://b.invalid", "fixture")
            val running = ThreadSummary("same-id", "project", "Work", status = "running")
            val idle = running.copy(status = "idle")
            val live = ClientState(environment = a, connection = ConnectionStatus.Connected,
                shellLive = true, shellLoaded = true, threads = listOf(running))
            controller.onEnvironmentsChanged(listOf(a, b))
            controller.onClientState(live)
            controller.setScopedMachineIds(setOf(a.id, b.id))
            controller.onClientState(live.copy(environment = b, threads = listOf(idle)))
            controller.onCurrentRefreshingChanged(true)
            val snapshots = controller.result.value.snapshots.associateBy { it.environmentId }
            assertEquals(running, snapshots.getValue(a.id).threads.single())
            assertEquals(idle, snapshots.getValue(b.id).threads.single())
            controller.onClientState(live.copy(threads = listOf(idle)))
            controller.onCurrentRefreshingChanged(false)
            assertEquals(idle, controller.result.value.snapshots.single { it.environmentId == a.id }.threads.single())
        } finally {
            controller.close()
            root.cancel()
        }
    }

    @Test
    fun parkAndCheckoutLiveSessionPreservesHandleWithoutClosingSshTunnel() = runBlocking {
        val rootScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val envA = SavedEnvironment("env-a", "Mac mini", "https://a.invalid", "tok-a")
            val envB = SavedEnvironment("env-b", "VPS", "https://b.invalid", "tok-b")
            val controller = MultiMachineInboxController(
                scope = rootScope,
                shellCache = InMemoryShellCacheStore(),
                createShortClient = { s -> T3Client(s) },
                resolveRoutes = { emptyList() },
            )
            controller.onEnvironmentsChanged(listOf(envA, envB))
            controller.onClientState(
                ClientState(
                    environment = envB,
                    connection = ConnectionStatus.Connected,
                    shellLive = true,
                    shellLoaded = true,
                ),
            )
            controller.setScopedMachineIds(setOf(envA.id, envB.id))

            var tunnelClosed = false
            val childScope = CoroutineScope(SupervisorJob(rootScope.coroutineContext[kotlinx.coroutines.Job]) + Dispatchers.IO)
            val parkedHandle = LiveClientHandle(
                client = T3Client(childScope),
                scope = childScope,
                sshEndpoint = InboxSshEndpoint("http://127.0.0.1:41234") { tunnelClosed = true },
            )

            controller.parkLiveSession(envA, parkedHandle)
            delay(60)

            val checkedOut = controller.checkoutLiveSession(envA.id)
            assertNotNull(checkedOut)
            assertSame(parkedHandle, checkedOut)
            assertFalse("Hot-swapping out of pool must not close SSH tunnel", tunnelClosed)
            assertNull(controller.checkoutLiveSession(envA.id))

            // Unscoping envA closes any newly parked handle cleanly.
            controller.setScopedMachineIds(setOf(envB.id))
            controller.parkLiveSession(envA, checkedOut!!)
            delay(120)
            assertTrue("Unscoped machine handle must close SSH tunnel cleanly", tunnelClosed)
            controller.close()
        } finally {
            rootScope.cancel()
        }
    }

    private val sshMachine = SavedEnvironment(
        "ssh-fixture", "Fixture", "", "fixture",
        ssh = SshProfile("fixture.invalid", username = "fixture", fingerprint = "fixture", keyType = "fixture"),
    )

    @Test fun aTimedOutBackgroundHandshakeRetriesUntilTheMachineIsRemoved() = runBlocking {
        val root = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val attempts = java.util.concurrent.atomic.AtomicInteger()
        val retry = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val controller = MultiMachineInboxController(
            scope = root, shellCache = InMemoryShellCacheStore(), createShortClient = { T3Client(it) },
            resolveRoutes = { emptyList() }, canAutoConnectSsh = { _, _ -> true },
            openSshTunnel = { _, _ ->
                if (attempts.incrementAndGet() == 1) withTimeout(10) { awaitCancellation() }
                retry.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            },
        )
        try {
            controller.onEnvironmentsChanged(listOf(sshMachine))
            controller.setScopedMachineIds(setOf(sshMachine.id))
            withTimeout(6_000) { retry.await() }
            controller.setScopedMachineIds(emptySet())
            withTimeout(2_000) { cancelled.await() }
            assertNull(controller.pooledClientState(sshMachine.id))
            assertEquals(2, attempts.get())
        } finally {
            controller.close()
            root.cancel()
        }
    }

    @Test fun offlineResumeAndBriefBackgroundLossBothRecoverThePool() {
        val root = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val online = java.util.concurrent.atomic.AtomicBoolean(false)
        val controller = MultiMachineInboxController(
            scope = root, shellCache = InMemoryShellCacheStore(), createShortClient = { T3Client(it) },
            resolveRoutes = { emptyList() }, isNetworkAvailable = online::get,
        )
        try {
            controller.onEnvironmentsChanged(listOf(sshMachine))
            controller.onNetworkLost()
            controller.setScopedMachineIds(setOf(sshMachine.id))
            controller.setForegroundActive(false)
            controller.setForegroundActive(true)
            assertNull(controller.pooledClientState(sshMachine.id))
            online.set(true)
            controller.wakeLiveSessions()
            assertNotNull(controller.pooledClientState(sshMachine.id))

            controller.setScopedMachineIds(emptySet())
            online.set(false)
            controller.onNetworkLost()
            controller.setScopedMachineIds(setOf(sshMachine.id))
            online.set(true)
            // Network came back within the grace period, before the app disabled the live pool.
            controller.setForegroundActive(true)
            assertNotNull(controller.pooledClientState(sshMachine.id))
        } finally {
            controller.close()
            root.cancel()
        }
    }

    @Test
    fun liveReconnectDelayUsesBoundedExponentialBackoff() {
        assertEquals(2_000L, MultiMachineInboxController.liveReconnectDelayMillis(0))
        assertEquals(4_000L, MultiMachineInboxController.liveReconnectDelayMillis(1))
        assertEquals(8_000L, MultiMachineInboxController.liveReconnectDelayMillis(2))
        assertEquals(16_000L, MultiMachineInboxController.liveReconnectDelayMillis(3))
        assertEquals(30_000L, MultiMachineInboxController.liveReconnectDelayMillis(4))
        assertEquals(30_000L, MultiMachineInboxController.liveReconnectDelayMillis(20))
    }

    @Test
    fun manualRefreshTracksCurrentMachineAndPooledMachineRefreshingState() = runBlocking {
        val rootScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val envA = SavedEnvironment("env-a", "Mac", "https://a.invalid", "tok-a")
            val envB = SavedEnvironment("env-b", "Local", "https://b.invalid", "tok-b")
            var currentRefreshed = 0
            val controller = MultiMachineInboxController(
                scope = rootScope,
                shellCache = InMemoryShellCacheStore(),
                createShortClient = { s -> T3Client(s) },
                onRefreshCurrent = { currentRefreshed++ },
                resolveRoutes = { emptyList() },
            )
            controller.onEnvironmentsChanged(listOf(envA, envB))
            controller.onClientState(
                ClientState(
                    environment = envA,
                    connection = ConnectionStatus.Connected,
                    shellLive = true,
                    shellLoaded = true,
                ),
            )
            controller.setScopedMachineIds(setOf(envA.id, envB.id))

            // Refreshing the current machine delegates to onRefreshCurrent and reflects Refreshing state.
            controller.refreshMachine(envA.id)
            assertEquals(1, currentRefreshed)
            controller.onCurrentRefreshingChanged(true)
            assertEquals(
                com.tajchert.trefoil.core.model.InboxMachineSyncState.Refreshing,
                controller.result.value.machines.first { it.environmentId == envA.id }.syncState,
            )
            assertTrue(controller.isRefreshingAny.value)

            controller.onCurrentRefreshingChanged(false)
            assertEquals(
                com.tajchert.trefoil.core.model.InboxMachineSyncState.Live,
                controller.result.value.machines.first { it.environmentId == envA.id }.syncState,
            )

            // Refreshing a pooled machine immediately transitions it into Refreshing so UI gives instant feedback.
            controller.refreshMachine(envB.id)
            assertEquals(
                com.tajchert.trefoil.core.model.InboxMachineSyncState.Refreshing,
                controller.result.value.machines.first { it.environmentId == envB.id }.syncState,
            )
            controller.close()
        } finally {
            rootScope.cancel()
        }
    }
}
