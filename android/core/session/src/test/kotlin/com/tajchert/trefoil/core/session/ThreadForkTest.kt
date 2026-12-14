package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** `forkThread` dispatches `thread.fork` at a specific run or `latest_stable`, waits for the shell row, and never sends `sideChat: true`. */
class ThreadForkTest {
    private enum class Reply { Accept, Reject }

    private class Fixture : AutoCloseable {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val client = T3Client(scope, requestTimeoutMillis = 10_000, sideChatShellWaitMillis = 500)
        val server = MockWebServer()
        val commands = CopyOnWriteArrayList<JsonObject>()
        @Volatile var shellStream: Pair<WebSocket, String>? = null
        @Volatile var forkReply = Reply.Accept
        @Volatile var listFork = true

        init {
            val config = """{"providers":[],"environment":{"capabilities":{}},"settings":{}}"""
            server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when {
                    request.path == "/.well-known/t3/environment" -> json("""{"environmentId":"env","orchestrationProtocolVersion":2}""")
                    request.path == "/api/auth/session" -> json("""{"authenticated":true,"permissions":["orchestration:read","orchestration:operate"]}""")
                    request.path == "/api/auth/websocket-ticket/rpc" -> json("""{"ticket":"rpc"}""")
                    request.path.orEmpty().startsWith("/ws?") -> MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
                        override fun onMessage(webSocket: WebSocket, text: String) {
                            val frame = EffectRpc.decode(text).single()
                            if (frame.string("_tag") != "Request") return
                            val id = frame.string("id")
                            when (frame.string("tag")) {
                                "server.getConfig" -> complete(webSocket, id, config)
                                "subscribeServerConfig" -> chunk(webSocket, id, """{"version":1,"type":"snapshot","config":$config}""")
                                "orchestration.subscribeShell" -> {
                                    shellStream = webSocket to id
                                    chunk(webSocket, id, """{"kind":"snapshot","snapshot":{"snapshotSequence":10,"projects":[{"id":"p","title":"P","workspaceRoot":"/w"}],"threads":[$THREADS]}},{"kind":"synchronized"}""")
                                }
                                "orchestration.subscribeThread" -> {
                                    val threadId = frame.obj("payload").string("threadId")
                                    chunk(webSocket, id, """{"kind":"snapshot","projection":${projection(threadId)}},{"kind":"synchronized"}""")
                                }
                                "orchestration.getThreadProjection" -> complete(webSocket, id, projection(frame.obj("payload").string("threadId")))
                                "orchestration.dispatchCommand" -> {
                                    val command = frame.obj("payload")
                                    commands += command
                                    when (forkReply) {
                                        Reply.Accept -> {
                                            if (command.string("type") == "thread.fork" && listFork) {
                                                val (ws, shell) = shellStream!!
                                                val row = """{"id":"${command.string("targetThreadId")}","projectId":"p","title":"${command.string("title")}","lineage":{"parentThreadId":"${command.string("sourceThreadId")}"}}"""
                                                chunk(ws, shell, """{"kind":"thread.updated","sequence":11,"thread":$row}""")
                                            }
                                            complete(webSocket, id, """{"sequence":11}""")
                                        }
                                        Reply.Reject -> webSocket.send("""{"_tag":"Exit","requestId":"$id","exit":{"_tag":"Failure","cause":[{"_tag":"Fail","error":{"_tag":"OrchestrationDispatchCommandError","message":"Fork rejected"}}]}}""")
                                    }
                                }
                            }
                        }
                    })
                    else -> MockResponse().setResponseCode(404)
                }
            }
            server.start()
        }

        fun projection(threadId: String): String = when (threadId) {
            "empty" -> """{"thread":{"id":"empty"},"messages":[],"runs":[],"turnItems":[],"runtimeRequests":[]}"""
            else -> """{"thread":{"id":"$threadId"},"messages":[{"id":"m1","role":"user","text":"Hi","runId":"run-42"},{"id":"m2","role":"assistant","text":"Hello","runId":"run-42"}],"runs":[],"turnItems":[],"runtimeRequests":[]}"""
        }

        suspend fun connect() {
            client.connect(SavedEnvironment("env", "Fixture", server.url("/").toString(), "bearer-secret"))
            withTimeout(5000) { client.state.first { it.canWriteThreads } }
        }

        suspend fun select(threadId: String = "parent"): ClientState {
            client.selectThread(threadId)
            return withTimeout(5000) { client.state.first { it.selectedThreadId == threadId && it.canWrite } }
        }

        fun commands(type: String) = commands.filter { it.string("type") == type }
        override fun close() { client.close(); scope.cancel(); server.shutdown() }

        companion object {
            const val THREADS = """{"id":"parent","projectId":"p","title":"Parent","latestUserMessageAt":"2026-12-14T10:00:00Z"},""" +
                """{"id":"empty","projectId":"p","title":"Empty"}"""
            fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
            fun complete(ws: WebSocket, id: String, value: String) { ws.send("""{"_tag":"Exit","requestId":"$id","exit":{"_tag":"Success","value":$value}}""") }
            fun chunk(ws: WebSocket, id: String, value: String) { ws.send("""{"_tag":"Chunk","requestId":"$id","values":[$value]}""") }
        }
    }

    private suspend fun failure(block: suspend () -> Unit): Throwable =
        try { block(); fail("Expected a failure"); error("unreachable") } catch (error: Exception) { if (error is CancellationException) throw error; error }

    @Test fun forksAtSpecificRunWithoutSideChatFlag() = runBlocking<Unit> {
        Fixture().use { f ->
            f.connect(); f.select("parent")
            val id = f.client.forkThread(runId = "run-42")
            val fork = f.commands("thread.fork").single()
            assertEquals("parent", fork.string("sourceThreadId"))
            assertEquals(id, fork.string("targetThreadId"))
            assertEquals("Parent fork", fork.string("title"))
            assertEquals(buildJsonObject { put("type", "run"); put("runId", "run-42") }, fork["sourcePoint"])
            assertFalse("Ordinary fork must not set sideChat", "sideChat" in fork)
            assertTrue(f.commands("thread.delete").isEmpty())
            val forked = f.client.state.value.threads.single { it.id == id }
            assertFalse(forked.sideChat)
            assertEquals("Parent fork", forked.title)
        }
    }

    @Test fun forksAtLatestStableWhenRunIdIsNull() = runBlocking<Unit> {
        Fixture().use { f ->
            f.connect(); f.select("parent")
            val id = f.client.forkThread(runId = null)
            val fork = f.commands("thread.fork").single()
            assertEquals(id, fork.string("targetThreadId"))
            assertEquals(buildJsonObject { put("type", "latest_stable") }, fork["sourcePoint"])
            assertFalse("sideChat" in fork)
        }
    }

    @Test fun rejectsLatestStableForkOnEmptyThread() = runBlocking<Unit> {
        Fixture().use { f ->
            f.connect(); f.select("empty")
            val err = failure { f.client.forkThread(runId = null) }
            assertTrue(err.message.orEmpty().contains("first message"))
            assertTrue(f.commands("thread.fork").isEmpty())
        }
    }

    @Test fun failsCleanlyWithoutDeletingWhenShellDoesNotListFork() = runBlocking<Unit> {
        Fixture().use { f ->
            f.listFork = false
            f.connect(); f.select("parent")
            val err = failure { f.client.forkThread(runId = "run-42") }
            assertTrue(err.message.orEmpty().contains("Check the thread list"))
            assertEquals(1, f.commands("thread.fork").size)
            assertTrue("Ordinary forks should not be deleted on shell timeout", f.commands("thread.delete").isEmpty())
        }
    }
}
