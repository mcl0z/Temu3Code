package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.*
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory

/** Socket transport: the bearer upgrade, idle-only pings, the fast resume check, and pairing refusals. */
class TransportLifecycleTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(120)

    private val descriptor = """{"environmentId":"env-1","label":"Test","orchestrationProtocolVersion":2,"capabilities":{}}"""
    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private class Server(val answerPings: AtomicBoolean = AtomicBoolean(true)) : WebSocketListener() {
        val pings = AtomicInteger()
        @Volatile var socket: WebSocket? = null
        override fun onOpen(webSocket: WebSocket, response: Response) { socket = webSocket }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = EffectRpc.decode(text).single()
            if (frame.string("_tag") == "Ping") { pings.incrementAndGet(); if (answerPings.get()) webSocket.send("""{"_tag":"Pong"}"""); return }
            if (frame.string("_tag") != "Request") return
            val id = frame.string("id")
            when (frame.string("tag")) {
                "server.getConfig" -> webSocket.send("""{"_tag":"Exit","requestId":"$id","exit":{"_tag":"Success","value":{"providers":[]}}}""")
                "subscribeServerConfig" -> webSocket.send("""{"_tag":"Chunk","requestId":"$id","values":[{"version":1,"type":"snapshot","config":{"providers":[]}}]}""")
                "orchestration.subscribeShell" -> webSocket.send("""{"_tag":"Chunk","requestId":"$id","values":[{"kind":"snapshot","snapshot":{"projects":[],"threads":[]}},{"kind":"synchronized"}]}""")
            }
        }
    }

    private suspend fun connected(server: MockWebServer, client: T3Client, listener: Server, upgrade: List<MockResponse> = emptyList()) {
        server.enqueue(json(descriptor)); server.enqueue(json("""{"authenticated":true,"permissions":["orchestration:operate"]}"""))
        upgrade.forEach(server::enqueue)
        server.enqueue(MockResponse().withWebSocketUpgrade(listener))
        client.connect(SavedEnvironment("env-1", "Test", server.url("/").toString(), "bearer-secret"))
        withTimeout(30_000) { client.state.first { it.canWrite } }
    }

    private fun requests(server: MockWebServer) = generateSequence { server.takeRequest(200, TimeUnit.MILLISECONDS) }.toList()

    @Test fun bearerSessionPresentsItsTokenOnTheUpgradeWithoutATicket() = runBlocking {
        val server = MockWebServer(); server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val client = T3Client(scope)
        try {
            connected(server, client, Server())
            val upgrade = requests(server).single { it.path!!.startsWith("/ws?") }
            assertEquals("Bearer bearer-secret", upgrade.getHeader("Authorization"))
            assertFalse(upgrade.path!!.contains("wsTicket"))
            assertFalse(upgrade.path!!.contains("bearer-secret"))
        } finally { client.disconnect(); scope.cancel(); runCatching { server.shutdown() } }
    }

    @Test fun refusedBearerUpgradeFallsBackToATicketOnce() = runBlocking {
        val server = MockWebServer(); server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val client = T3Client(scope)
        try {
            // An older server reads only the ticket: it refuses the bearer upgrade, then the ticketed one opens.
            connected(server, client, Server(), upgrade = listOf(MockResponse().setResponseCode(401), json("""{"ticket":"ticket-1"}""")))
            val all = requests(server)
            val upgrades = all.filter { it.path!!.startsWith("/ws?") }
            assertEquals(2, upgrades.size)
            assertEquals("Bearer bearer-secret", upgrades[0].getHeader("Authorization"))
            assertTrue(upgrades[1].path!!.contains("wsTicket=ticket-1"))
            assertNull("The ticketed upgrade carries no bearer token", upgrades[1].getHeader("Authorization"))
            assertEquals(1, all.count { it.path!!.contains("websocket-ticket") })
            assertEquals(ConnectionStatus.Connected, client.state.value.connection)
        } finally { client.disconnect(); scope.cancel(); runCatching { server.shutdown() } }
    }

    @Test fun pingsGoOutOnlyWhileTheSocketIsIdle() = runBlocking {
        val server = MockWebServer(); server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val client = T3Client(scope, heartbeatIntervalMillis = 100)
        val listener = Server()
        try {
            connected(server, client, listener)
            // Frames arriving faster than the interval prove the socket alive: no pings (T3 f1f5c2b4).
            // (An Exit for a request nobody holds: traffic the client ignores. Pongs do not count as traffic.)
            val streaming = launch(Dispatchers.IO) { while (isActive) { listener.socket!!.send("""{"_tag":"Exit","requestId":"999999","exit":{"_tag":"Success","value":null}}"""); delay(20) } }
            delay(250); listener.pings.set(0)
            delay(600)
            assertEquals(0, listener.pings.get())
            streaming.cancelAndJoin()
            withTimeout(3000) { while (listener.pings.get() == 0) delay(20) }
            // The pong to one ping leaves the next tick idle: an idle socket is pinged every interval, not every other.
            listener.pings.set(0); delay(1_050)
            assertTrue("pinged ${listener.pings.get()} times in ~10 intervals", listener.pings.get() >= 7)
            assertEquals("Answered idle pings keep the session", ConnectionStatus.Connected, client.state.value.connection)
        } finally { client.disconnect(); scope.cancel(); runCatching { server.shutdown() } }
    }

    @Test fun unansweredIdlePingFailsTheSession() = runBlocking {
        val server = MockWebServer(); server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val client = T3Client(scope, heartbeatIntervalMillis = 100)
        val listener = Server(AtomicBoolean(false))
        try {
            connected(server, client, listener)
            withTimeout(3000) { client.state.first { it.connection == ConnectionStatus.Error } }
            assertFalse(client.state.value.canWrite)
            assertTrue(client.state.value.error.orEmpty().contains("timed out"))
        } finally { client.disconnect(); scope.cancel(); runCatching { server.shutdown() } }
    }

    @Test fun resumeCheckPassesWhenTheSocketAnswers() = runBlocking {
        val server = MockWebServer(); server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val client = T3Client(scope)
        try {
            connected(server, client, Server())
            assertTrue(client.verifyResumedLink(5_000))
            assertEquals(ConnectionStatus.Connected, client.state.value.connection)
        } finally { client.disconnect(); scope.cancel(); runCatching { server.shutdown() } }
    }

    // Observe the actual close on the client side. TLS can write a close notification
    // here, even when a connection has been idle since the app entered the background.
    private class ResumeSockets : SocketFactory() {
        @Volatile var idle: Socket? = null
        val idleClosedOn = CompletableDeferred<Thread>()
        override fun createSocket(): Socket = object : Socket() {
            override fun close() {
                if (this === idle) idleClosedOn.complete(Thread.currentThread())
                super.close()
            }
        }
        override fun createSocket(host: String, port: Int) = error("Expected an unconnected socket")
        override fun createSocket(host: InetAddress, port: Int) = error("Expected an unconnected socket")
        override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int) = error("Expected an unconnected socket")
        override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int) = error("Expected an unconnected socket")
    }

    private fun resumeServer(listener: Server, onDescriptor: () -> MockResponse) = MockWebServer().also { server ->
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/.well-known/t3/environment" -> { assertNull(request.getHeader("Authorization")); onDescriptor() }
                request.path == "/api/auth/session" -> json("""{"authenticated":true,"permissions":["orchestration:operate"]}""")
                request.path!!.startsWith("/ws?") -> MockResponse().withWebSocketUpgrade(listener)
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @Test fun cancellingAResumeProbeClosesItOffTheCallerAndKeepsTheSession() = runBlocking {
        val listener = Server(AtomicBoolean(false))
        val stall = AtomicBoolean()
        val probing = CompletableDeferred<Unit>()
        val cancelledOn = CompletableDeferred<Thread>()
        val server = resumeServer(listener) {
            if (stall.get()) {
                probing.complete(Unit)
                MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
            } else json(descriptor)
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val http = OkHttpClient.Builder().eventListener(object : EventListener() {
            override fun canceled(call: Call) {
                if (stall.get() && call.request().url.encodedPath == "/.well-known/t3/environment") {
                    cancelledOn.complete(Thread.currentThread())
                }
            }
        }).build()
        val client = T3Client(scope, http = http)
        try {
            client.connect(SavedEnvironment("env-1", "Test", server.url("/").toString(), "bearer-secret"))
            withTimeout(30_000) { client.state.first { it.canWrite } }
            stall.set(true)
            val probe = async { client.verifyResumedLink(10_000) }
            withTimeout(5_000) { probing.await() }
            val caller = Thread.currentThread()
            probe.cancelAndJoin()
            assertNotSame(caller, withTimeout(2_000) { cancelledOn.await() })
            assertTrue(client.state.value.canWrite)
            listener.answerPings.set(true)
            assertTrue(client.verifyResumedLink(5_000))
        } finally {
            client.close()
            scope.cancel()
            withContext(Dispatchers.IO) { http.connectionPool.evictAll() }
            runCatching { server.shutdown() }
        }
    }

    @Test fun resumeCheckDropsASilentSocketAsSoonAsTheHostAnswers() = runBlocking {
        val descriptorReads = AtomicInteger()
        val server = resumeServer(Server(AtomicBoolean(false))) { descriptorReads.incrementAndGet(); json(descriptor) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sockets = ResumeSockets()
        val http = OkHttpClient.Builder().socketFactory(sockets).build()
        val client = T3Client(scope, http = http)
        try {
            client.connect(SavedEnvironment("env-1", "Test", server.url("/").toString(), "bearer-secret"))
            withTimeout(30_000) { client.state.first { it.canWrite } }
            val warm = http.newBuilder().addNetworkInterceptor { chain ->
                sockets.idle = chain.connection()!!.socket()
                chain.proceed(chain.request())
            }.build()
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(server.url("/.well-known/t3/environment")).build()
                warm.newCall(request).execute().use { it.body!!.string() }
            }
            assertTrue(http.connectionPool.idleConnectionCount() > 0)
            val caller = Thread.currentThread()
            val readsBefore = descriptorReads.get()
            val started = System.nanoTime()
            // The host answers over a fresh connection while the socket stays silent: the socket is dead (T3 91b7eff5).
            assertFalse(client.verifyResumedLink(10_000))
            val took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            assertNotSame("Idle sockets must not close on the resume caller", caller, withTimeout(2_000) { sockets.idleClosedOn.await() })
            assertTrue("Resume check took $took ms", took < 3_000)
            assertEquals(ConnectionStatus.Error, client.state.value.connection)
            assertFalse(client.state.value.canWrite)
            assertTrue("The host was asked over a fresh connection", descriptorReads.get() > readsBefore)
        } finally {
            client.close()
            scope.cancel()
            withContext(Dispatchers.IO) { http.connectionPool.evictAll() }
            runCatching { server.shutdown() }
        }
    }

    @Test fun pairingRefusalNamesBoundCodesOnlyWhenTheHostCanBindThem() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val client = T3Client(scope)
        suspend fun refusal(capabilities: String): String {
            val server = MockWebServer(); server.start()
            try {
                server.enqueue(json("""{"environmentId":"env-1","label":"Test","orchestrationProtocolVersion":2,"capabilities":$capabilities}"""))
                server.enqueue(json("""{"error":"invalid_grant"}""").setResponseCode(401))
                try { client.pair(server.url("/pair#token=bootstrap-secret").toString(), "Phone"); fail("A refused code must fail") }
                catch (error: PairingException) { assertFalse(error.message.orEmpty().contains("bootstrap-secret")); return error.message.orEmpty() }
                error("unreachable")
            } finally { runCatching { server.shutdown() } }
        }
        try {
            // T3 3520bf5c: a code bound to another session key is refused exactly like an unknown one.
            assertEquals(PAIRING_REFUSED_BINDABLE, refusal("""{"sessionKeyPairing":true}"""))
            val plain = refusal("{}")
            assertNotEquals(PAIRING_REFUSED_BINDABLE, plain)
            assertTrue(plain.contains("expired"))
        } finally { client.close(); scope.cancel() }
    }
}
