package com.tajchert.trefoil

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.EnvironmentRoute
import com.tajchert.trefoil.core.model.PeerLinkAccess
import com.tajchert.trefoil.core.model.PeerLinkCreateRequest
import com.tajchert.trefoil.core.model.PeerLinkRemoveResult
import com.tajchert.trefoil.core.model.PeerLinkStatus
import com.tajchert.trefoil.core.model.PeerLinkSummary
import com.tajchert.trefoil.core.model.PeerPairingCodeUnavailable
import com.tajchert.trefoil.core.model.RouteKind
import com.tajchert.trefoil.core.model.RouteSource
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.TrefoilClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerLinksControllerTest {

    private class FakePeerClient(initial: ClientState) : TrefoilClient {
        val mutableState = MutableStateFlow(initial)
        override val state: StateFlow<ClientState> = mutableState
        val listedLinks = mutableListOf<PeerLinkSummary>()
        val createdRequests = mutableListOf<PeerLinkCreateRequest>()
        val removedIds = mutableListOf<String>()
        var mintCodeHandler: (PeerLinkAccess) -> String = { "MINTED-CODE-${it.wire}" }
        var createHandler: ((PeerLinkCreateRequest) -> PeerLinkSummary)? = null

        override suspend fun connect(environment: SavedEnvironment) {}
        override suspend fun disconnect() {}
        override suspend fun pair(pairingUrl: String, name: String, allowInsecureHttp: Boolean): SavedEnvironment =
            error("unused")
        override suspend fun selectThread(threadId: String) {}
        override suspend fun sendMessage(text: String) {}
        override suspend fun respond(requestId: String, decision: String, answers: Map<String, List<String>>) {}
        override suspend fun reconnect() {}
        override fun close() {}

        override suspend fun listPeerLinks(): List<PeerLinkSummary> = listedLinks.toList()

        override suspend fun createPeerLink(request: PeerLinkCreateRequest): PeerLinkSummary {
            createdRequests += request
            val created = createHandler?.invoke(request) ?: PeerLinkSummary(
                environmentId = request.expectedEnvironmentId ?: "env-peer",
                label = request.expectedLabel ?: "Peer",
                urls = listOf(request.url) + request.alternateUrls,
                access = request.access,
                status = PeerLinkStatus.Reachable,
            )
            listedLinks.removeAll { it.environmentId == created.environmentId }
            listedLinks += created
            return created
        }

        override suspend fun removePeerLink(environmentId: String): PeerLinkRemoveResult {
            removedIds += environmentId
            val removed = listedLinks.removeAll { it.environmentId == environmentId }
            return PeerLinkRemoveResult(removed = removed, endedThere = true)
        }

        override suspend fun mintPeerPairingCode(access: PeerLinkAccess): String = mintCodeHandler(access)
    }

    private fun connectedState(env: SavedEnvironment, directUrls: List<String> = emptyList()) = ClientState(
        environment = env,
        connection = ConnectionStatus.Connected,
        canReadAccess = true,
        canWriteAccess = true,
        peerLinksSupported = true,
        peerLinkPairingCodesSupported = true,
        directEndpointUrls = directUrls,
    )

    @Test
    fun linkSavedMachineBidirectionalLinksBothHostsAndNotifiesHandoff() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            withTimeout(10_000) {
                val envA = SavedEnvironment(
                    id = "env-a",
                    name = "MacBook",
                    baseUrl = "https://mac.tail.ts.net",
                    accessToken = "tok-a",
                )
                val envB = SavedEnvironment(
                    id = "env-b",
                    name = "WindowsPC",
                    baseUrl = "http://100.80.1.5:3773",
                    accessToken = "tok-b",
                    routes = listOf(EnvironmentRoute(RouteKind.Tailnet, "http://100.80.1.5:3773", RouteSource.Paired)),
                )
                val clientA = FakePeerClient(connectedState(envA, listOf("https://mac.tail.ts.net")))
                val clientB = FakePeerClient(connectedState(envB, listOf("http://100.80.1.5:3773")))
                clientA.mintCodeHandler = { "CODE-FROM-A" }
                clientB.mintCodeHandler = { "CODE-FROM-B" }

                var handoffInvalidations = 0
                val controller = PeerLinksController(
                    scope = scope,
                    client = clientA,
                    withTargetClient = { target, block ->
                        assertEquals("env-b", target.id)
                        block(clientB)
                    },
                    onLinksChanged = { handoffInvalidations++ },
                )
                controller.state.first { it.environmentId == "env-a" }

                controller.linkSavedMachine(envB, PeerLinkAccess.FullAccess, bidirectional = true)
                val ui = controller.state.first { it.banner != null && it.busyTargets.isEmpty() && it.loaded }

                assertEquals(1, clientA.createdRequests.size)
                assertEquals("http://100.80.1.5:3773", clientA.createdRequests[0].url)
                assertEquals("CODE-FROM-B", clientA.createdRequests[0].pairingCode)
                assertEquals("env-b", clientA.createdRequests[0].expectedEnvironmentId)

                assertEquals(1, clientB.createdRequests.size)
                assertEquals("https://mac.tail.ts.net", clientB.createdRequests[0].url)
                assertEquals("CODE-FROM-A", clientB.createdRequests[0].pairingCode)
                assertEquals("env-a", clientB.createdRequests[0].expectedEnvironmentId)

                assertEquals(1, handoffInvalidations)
                assertEquals(1, ui.links.size)
                assertEquals("env-b", ui.links[0].environmentId)
                val banner = ui.banner
                assertNotNull(banner)
                assertFalse(banner!!.isError)
                assertTrue(banner.message.contains("双向打通"))
                // Ensure pairing codes never appear in user banners.
                assertFalse(banner.message.contains("CODE-FROM-A"))
                assertFalse(banner.message.contains("CODE-FROM-B"))
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun mintFailureTriggersManualFallbackSuggestion() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            withTimeout(10_000) {
                val envA = SavedEnvironment(id = "env-a", name = "MacBook", baseUrl = "https://mac.tail.ts.net", accessToken = "tok-a")
                val envB = SavedEnvironment(id = "env-b", name = "OldServer", baseUrl = "https://old.example.com", accessToken = "tok-b")
                val clientA = FakePeerClient(connectedState(envA))
                val clientB = FakePeerClient(connectedState(envB)).apply {
                    mintCodeHandler = { throw PeerPairingCodeUnavailable("Older server unsupported") }
                }
                val controller = PeerLinksController(
                    scope = scope,
                    client = clientA,
                    withTargetClient = { _, block -> block(clientB) },
                )
                controller.state.first { it.environmentId == "env-a" }

                controller.linkSavedMachine(envB, PeerLinkAccess.FullAccess, bidirectional = true)
                val ui = controller.state.first { it.banner != null && it.busyTargets.isEmpty() }

                val banner = ui.banner
                assertNotNull(banner)
                assertTrue(banner!!.isError)
                assertEquals("env-b", banner.fallbackEnvironmentId)
                assertEquals("https://old.example.com", banner.fallbackUrl)
                assertTrue(clientA.createdRequests.isEmpty())
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun manualLinkAndUnlinkUpdateListAndNotify() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            withTimeout(10_000) {
                val envA = SavedEnvironment(id = "env-a", name = "MacBook", baseUrl = "https://mac.tail.ts.net", accessToken = "tok-a")
                val clientA = FakePeerClient(connectedState(envA))
                var changes = 0
                val controller = PeerLinksController(
                    scope = scope,
                    client = clientA,
                    withTargetClient = { _, _ -> },
                    onLinksChanged = { changes++ },
                )
                controller.state.first { it.environmentId == "env-a" }

                var callbackCalled = false
                controller.linkManual(
                    rawUrls = "https://peer.ts.net, http://100.70.1.2:3773",
                    pairingCode = "MANUAL-1234",
                    access = PeerLinkAccess.Auto,
                    expectedEnvironmentId = "env-c",
                    expectedLabel = "LinuxBox",
                    onSuccess = { callbackCalled = true },
                )
                controller.state.first { !it.manualBusy && it.links.size == 1 }

                assertTrue(callbackCalled)
                assertEquals(1, changes)
                assertEquals(listOf("http://100.70.1.2:3773"), clientA.createdRequests[0].alternateUrls)

                controller.unlink("env-c", "LinuxBox")
                controller.state.first { it.busyTargets.isEmpty() && it.links.isEmpty() }

                assertEquals(listOf("env-c"), clientA.removedIds)
                assertEquals(2, changes)
            }
        } finally {
            scope.cancel()
        }
    }
}
