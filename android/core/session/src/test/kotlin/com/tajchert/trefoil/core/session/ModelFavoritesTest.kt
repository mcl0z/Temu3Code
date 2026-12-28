package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class ModelFavoritesTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(120)

    private class Request(val ws: WebSocket, val id: String, val payload: JsonObject)

    private class Fixture : AutoCloseable {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val client = T3Client(scope)
        val server = MockWebServer()
        @Volatile var permissions = """["orchestration:read","orchestration:operate","settings:write"]"""
        @Volatile var hostCaps = "{}"
        @Volatile var providerAuth = "{}"
        @Volatile var projects = "[]"
        /** The first config snapshot's `settings`. */
        @Volatile var settings = """{"favorites":[{"provider":"codex","model":"sol"}],"providerModelPreferences":{"codex":{"hiddenModels":["luna"],"modelOrder":["sol"]}}}"""
        val configStream = Channel<Pair<WebSocket, String>>(Channel.UNLIMITED)
        val configPayloads = Channel<JsonObject>(Channel.UNLIMITED)
        private val configStreams = java.util.concurrent.ConcurrentHashMap<String, WebSocket>()
        /** Config stream events sent in the first snapshot's chunk, each with a leading comma. */
        @Volatile var afterSnapshot: String? = null
        val updates = Channel<Request>(Channel.UNLIMITED)
        val acks = Channel<String>(Channel.UNLIMITED)
        val interrupts = Channel<String>(Channel.UNLIMITED)
        val reads = Channel<Pair<String, Request>>(Channel.UNLIMITED)
        init {
            server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when {
                    request.path == "/.well-known/t3/environment" -> json("""{"environmentId":"env","orchestrationProtocolVersion":2}""")
                    request.path == "/api/auth/session" -> json("""{"authenticated":true,"permissions":$permissions}""")
                    request.path == "/api/auth/websocket-ticket/rpc" -> json("""{"ticket":"rpc"}""")
                    request.path.orEmpty().startsWith("/ws?") -> MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
                        override fun onMessage(webSocket: WebSocket, text: String) {
                            val frame = EffectRpc.decode(text).single()
                            // The first snapshot's ack hands the stream to the test, so its own acks count only its events.
                            if (frame.string("_tag") == "Ack") { val acked = frame.string("requestId"); configStreams.remove(acked)?.let { configStream.trySend(it to acked) } ?: acks.trySend(acked); return }
                            if (frame.string("_tag") == "Interrupt") interrupts.trySend(frame.string("requestId"))
                            if (frame.string("_tag") != "Request") return
                            val id = frame.string("id")
                            when (frame.string("tag")) {
                                "server.getConfig" -> complete(webSocket, id, config())
                                // The first snapshot is the connection's config; the test sends later events on the stream.
                                "subscribeServerConfig" -> {
                                    configPayloads.trySend(frame.obj("payload"))
                                    configStreams[id] = webSocket
                                    chunk(webSocket, id, """{"version":1,"type":"snapshot","config":${config()}}${afterSnapshot.orEmpty()}""")
                                }
                                "server.probe", "server.searchAcpRegistry", "server.prepareAcpRegistryAgent",
                                "server.acceptAcpRegistryUrlAuth", "server.uninstallAcpRegistryManagedBinary",
                                "server.listAcpRegistrySessions", "server.importAcpRegistrySession", "server.deleteAcpRegistrySession",
                                "server.listAcpRegistryProviders", "server.setAcpRegistryProvider", "server.disableAcpRegistryProvider",
                                "server.logoutAcpRegistry", "server.getResourceTelemetryHistory", "server.getProcessResourceHistory",
                                "server.getWrappedHistory", "server.retryResourceTelemetry", "server.signalProcess",
                                "server.checkSecretSource", "server.checkOtlpEndpoint", "server.setTelemetryTier",
                                "server.reportClientError", "server.prepareTriage", "server.upsertKeybinding", "server.removeKeybinding",
                                "server.updateServer", "server.commitDesktopUpdate",
                                "server.getProviderRuntimeModeLimits", "server.listTextGeneratorModels",
                                "server.reclaimDatabaseSpace", "server.getSettings", "server.getDatabaseStorage", "server.getStorageCleanupReport",
                                "server.getProcessDiagnostics", "server.getTraceDiagnostics", "server.refreshUsageRates" ->
                                    reads.trySend(frame.string("tag") to Request(webSocket, id, frame.obj("payload")))
                                "server.updateSettings" -> updates.trySend(Request(webSocket, id, frame.obj("payload")))
                                "orchestration.subscribeShell" -> chunk(webSocket, id, """{"kind":"snapshot","snapshot":{"projects":$projects,"threads":[]}},{"kind":"synchronized"}""")
                            }
                        }
                    })
                    else -> MockResponse().setResponseCode(404)
                }
            }
            server.start()
        }
        fun config() = """{"environment":{"serverVersion":"1.0.0","capabilities":$hostCaps},"providers":[{"instanceId":"codex","driver":"codex","auth":$providerAuth,"enabled":true,"models":[
            {"slug":"sol","name":"GPT-6.2-Sol","shortName":"Sol","isDefault":true,"badge":"new"},{"slug":"luna","name":"GPT-6-Luna","isLegacy":true}]}],"settings":$settings}""".replace("\n", "")
        suspend fun connect() {
            client.connect(SavedEnvironment("env", "Fixture", server.url("/").toString(), "bearer-secret"))
            withTimeout(30_000) { client.state.first { it.canWriteThreads } }
        }
        override fun close() { client.close(); scope.cancel(); server.shutdown() }
        companion object {
            fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
            fun complete(ws: WebSocket, id: String, value: String) { ws.send("""{"_tag":"Exit","requestId":"$id","exit":{"_tag":"Success","value":$value}}""") }
            fun reject(ws: WebSocket, id: String) { ws.send("""{"_tag":"Exit","requestId":"$id","exit":{"_tag":"Failure","cause":[{"_tag":"Fail","error":{"_tag":"ServerSettingsError"}}]}}""") }
            fun chunk(ws: WebSocket, id: String, value: String) { ws.send("""{"_tag":"Chunk","requestId":"$id","values":[$value]}""") }
        }
    }

    private suspend fun <T> Fixture.exchange(tool: ServerTool<T>, response: String, checkPayload: (JsonObject) -> Unit = {}): T =
        withTimeout(10_000) {
            val pending = async { client.runTool("env",tool) }
            val (tag,request) = reads.receive()
            assertEquals(tool.method,tag)
            checkPayload(request.payload)
            Fixture.complete(request.ws,request.id,response)
            pending.await()
        }

    @Test fun toolsRejectStaleHostsAndMissingScopesBeforeSending() = runBlocking {
        Fixture().use { f ->
            f.connect()
            for (tool in listOf(ServerTools.wrapped(),ServerTools.retry(),ServerTools.checkSecret("vault","key"),
                ServerTools.sessions("codex","missing",null),ServerTools.logout("codex"),ServerTools.stage("1.1.0"))) {
                assertTrue(runCatching { f.client.runTool("env",tool) }.isFailure)
            }
            assertTrue(runCatching { f.client.runTool("other",ServerTools.probe()) }.isFailure)
            assertTrue(f.reads.tryReceive().isFailure)
        }
    }

    @Test fun registryWireRoundTripPreservesCursorsAndScopesSessionWrites() = runBlocking {
        Fixture().use { f ->
            f.permissions = """["orchestration:read","orchestration:operate","providers:manage"]"""
            f.projects = """[{"id":"p","title":"Project","workspaceRoot":"/project"}]"""
            f.providerAuth = """{"action":{"url":"https://fixture.invalid/","elicitationId":"ticket"}}"""
            f.connect()
            val agent = f.exchange(ServerTools.search("sample"),"""{"agents":[{"id":"sample","name":"Sample","version":"1","distribution":"binary","integrity":"sha256"}]}""").single()
            assertEquals("1",f.exchange(ServerTools.prepare(agent),"""{"agentId":"sample","version":"1","prepared":true}"""))
            assertTrue(f.exchange(ServerTools.uninstall(agent),"""{"agentId":"sample","removed":true}"""))
            val login = checkNotNull(f.client.pendingLogin("env","codex"))
            assertTrue(f.exchange(ServerTools.accept(login),"""{"accepted":true}""") { assertEquals("ticket",it.string("elicitationId")) })
            val page = f.exchange(ServerTools.sessions("codex","p"," 1 "),"""{"sessions":[{"sessionId":"s","title":"S","importedThreadId":null}],"nextCursor":null,"longNextCursor":" 2 ","canLoad":true,"canDelete":true}""") {
                assertEquals(" 1 ",it["cursor"]?.jsonPrimitive?.content)
            }
            assertEquals(" 2 ",page.cursor)
            val row = page.rows.single()
            assertEquals("thread",f.exchange(ServerTools.importSession("codex","p",row),"""{"threadId":"thread","imported":true}"""))
            assertTrue(runCatching { ServerTools.deleteSession("codex","p",row.copy(linked=true)) }.isFailure)
            assertTrue(f.exchange(ServerTools.deleteSession("codex","p",row),"""{"deleted":true}""") {
                assertEquals(setOf("instanceId","projectId","sessionId"),it.keys)
            })
            val provider = f.exchange(ServerTools.providers("codex","p"),"""{"providers":[{"providerId":"test","supported":["test"],"required":false,"current":null}]}""").single()
            assertTrue(runCatching { ServerTools.configure("codex","p",provider,"test","http://fixture.invalid","example") }.isFailure)
            assertTrue(f.exchange(ServerTools.configure("codex","p",provider,"test","https://fixture.invalid",""),"""{"configured":true}""") { assertFalse("headers" in it) })
            assertTrue(f.exchange(ServerTools.disable("codex","p",provider),"""{"disabled":true}"""))
            assertTrue(f.exchange(ServerTools.logout("codex"),"""{"loggedOut":true}"""))
        }
    }

    @Test fun historyAndMaintenanceNeverSignalAReusedPidOrReplayDesktopCommit() = runBlocking {
        Fixture().use { f ->
            f.permissions = """["orchestration:read","orchestration:operate","diagnostics:read","environment:maintain"]"""
            f.hostCaps = """{"serverSelfUpdate":"desktop-managed","desktopAppUpdate":true}"""
            f.connect()
            assertNull(f.exchange(ServerTools.probe(),"{}") { assertTrue(it.isEmpty()) })
            for (process in listOf(true,false)) {
                val history = f.exchange(ServerTools.history(process,60),"""{"retainedSampleCount":7,"buckets":[{"maxCpuPercent":145,"maxRssBytes":12}]}""") {
                    assertEquals(3600000,it.getValue("windowMs").jsonPrimitive.int)
                }
                assertEquals(145.0,history.cpuPeak!!,0.001)
            }
            assertTrue(f.exchange(ServerTools.retry(),"""{"accepted":true}"""))
            assertEquals(1,f.exchange(ServerTools.wrapped(),"""{"models":[],"threads":["private"],"turns":[],"prompts":[],"tasks":[]}""").threads)
            val child = ProcessTarget(20,42,"worker",500)
            for (start in listOf(50,42)) withTimeout(10000) {
                val result = async { runCatching { f.client.runTool("env",ServerTools.signal(child,false)) } }
                val (tag,check) = f.reads.receive()
                assertEquals("server.getProcessDiagnostics",tag)
                Fixture.complete(check.ws,check.id,"""{"serverPid":10,"processes":[{"pid":20,"startTimeMs":$start,"depth":1,"rssBytes":500}]}""")
                if (start != 42) assertTrue(result.await().isFailure) else {
                    val (action,request) = f.reads.receive()
                    assertEquals("server.signalProcess",action)
                    assertEquals(42,request.payload.getValue("startTimeMs").jsonPrimitive.int)
                    Fixture.complete(request.ws,request.id,"""{"pid":20,"signal":"SIGINT","signaled":true}""")
                    assertTrue(result.await().getOrThrow())
                }
            }
            val stage = f.exchange(ServerTools.stage("1.1.0"),"""{"method":"desktop-app","targetVersion":"1.1.0","desktopUpdateToken":"test-token"}""") {
                assertEquals(JsonPrimitive(true),it["stageOnly"])
            }
            val commit = ServerTools.commit(stage)
            assertTrue(f.exchange(commit,"""{"targetVersion":"1.1.0"}""") { assertEquals("test-token",it.string("requestId")) })
            assertTrue(runCatching { f.client.runTool("env",commit) }.isFailure)
            assertTrue(f.reads.tryReceive().isFailure)
        }
    }

    @Test fun reconnectInvalidatesPendingDesktopRestart() = runBlocking {
        Fixture().use { f ->
            f.permissions = """["orchestration:read","orchestration:operate","environment:maintain"]"""
            f.hostCaps = """{"serverSelfUpdate":"desktop-managed","desktopAppUpdate":true}"""
            f.connect()
            val stage = f.exchange(ServerTools.stage("1.1.0"),"""{"method":"desktop-app","targetVersion":"1.1.0","desktopUpdateToken":"expire-me"}""")
            f.client.disconnect()
            f.connect()
            assertTrue(runCatching { f.client.runTool("env",ServerTools.commit(stage)) }.isFailure)
            assertTrue(f.reads.tryReceive().isFailure)
        }
    }

    @Test fun configurationRejectsEmbeddedCredentialsAndKeepsSecretsOutOfLabels() {
        for (url in listOf("https://user:password@example.org","https://example.org/?key=value","file:///tmp","https://host/#key","bad url")) {
            assertNull(ServerTools.validEndpoint(url))
        }
        val request = ServerTools.configure("codex","p",AcpProvider("id",listOf("api"),false,false),
            "api","https://fixture.invalid","fixture-bearer")
        assertFalse(request.toString().contains("fixture-bearer"))
        assertEquals("Bearer fixture-bearer",request.payload.getValue("headers").jsonObject.string("Authorization"))
    }

    @Test fun advancedEditsReadAgainAndCheckTheReturnedValue() = runBlocking {
        Fixture().use { f ->
            f.connect()
            suspend fun reply(name: String) {
                val (tag, req) = f.reads.receive()
                assertEquals("server.getSettings", tag)
                Fixture.complete(req.ws, req.id, """{"environmentName":"$name"}""")
            }
            val loaded = async { f.client.readAdvanced("env", HostField.Name) }
            reply("Old")
            val first = loaded.await()
            val save = async { f.client.saveAdvanced(first.prepare("New")) }
            reply("Old")
            val req = f.updates.receive()
            assertEquals("""{"patch":{"environmentName":"New"}}""", req.payload.toString())
            Fixture.complete(req.ws, req.id, """{"environmentName":"New"}""")
            val next = save.await()
            assertEquals("New", next.initial())
            val stale = async { runCatching { f.client.saveAdvanced(first.prepare("Stale")) } }
            reply("New")
            assertTrue(stale.await().isFailure)
            assertTrue(f.updates.tryReceive().isFailure)
            val ignored = async { runCatching { f.client.saveAdvanced(next.prepare("Ignored")) } }
            reply("New")
            val second = f.updates.receive()
            Fixture.complete(second.ws, second.id, """{"environmentName":"New"}""")
            assertTrue(ignored.await().isFailure)
            f.client.disconnect()
            f.connect()
            assertTrue(runCatching { f.client.saveAdvanced(next.prepare("Old session")) }.isFailure)
            assertTrue(f.reads.tryReceive().isFailure)
        }
    }

    @Test fun diagnosticInputsProjectOnlyExplicitFields() = runBlocking {
        Fixture().use { f ->
            f.permissions = """["orchestration:read","orchestration:operate","settings:write","providers:manage"]"""
            f.connect()
            assertFalse(f.exchange(ServerTools.checkSecret("vault","key"),"""{"_tag":"Failed","detail":"private"}""") { assertEquals(setOf("source"),it.keys) })
            assertEquals("Accepted",f.exchange(ServerTools.checkEndpoint("logs","https://fixture.invalid"),"""{"_tag":"Accepted","latencyMs":15}"""))
            assertEquals("off",f.exchange(ServerTools.telemetry("minimal"),"""{"effectiveTier":"off","configuredTier":"minimal"}""").effective)
            assertEquals("review",f.exchange(ServerTools.triage(false),"""{"prompt":"review"}"""))
            assertTrue(f.exchange(ServerTools.desktopError("IllegalStateException"),"true") { assertEquals(setOf("runtime","source","errorTag"),it.keys) })
            for (remove in listOf(false,true)) {
                assertEquals(0,f.exchange(ServerTools.binding("chat.new","mod+n","",remove),"""{"keybindings":[],"issues":[]}""") {
                    assertEquals(setOf("key","command"),it.keys)
                })
            }
        }
    }

    private val sol = ModelKey("codex", "sol")
    private val luna = ModelKey("codex", "luna")

    @Test fun modeLimitsUseOnlyTheLiveProjectFolderAndProvider() = runBlocking {
        Fixture().use { f ->
            f.projects = """[{"id":"p","title":"Project","workspaceRoot":"/repo with spaces"}]"""
            f.connect()
            val target = ProjectRuntimeTarget("env", "p", "codex", "/repo with spaces")
            assertEquals(target, f.client.state.value.projectRuntimeTarget("p"))
            assertNull(f.client.state.value.projectRuntimeTarget("missing"))
            for (invalid in listOf(target.copy(environmentId = "other"), target.copy(cwd = "/other"), target.copy(instanceId = "other"))) {
                assertTrue(runCatching { f.client.providerRuntimeModeLimits(invalid) }.isFailure)
            }
            assertTrue(f.reads.tryReceive().isFailure)
            val limits = async { f.client.providerRuntimeModeLimits(target) }
            val (tag, request) = withTimeout(10_000) { f.reads.receive() }
            assertEquals("server.getProviderRuntimeModeLimits", tag)
            assertEquals(buildJsonObject { put("instanceId", "codex"); put("cwd", "/repo with spaces") }, request.payload)
            Fixture.complete(request.ws, request.id, """{"limits":[{"mode":"auto","reason":"managed-settings"},{"mode":"full-access","reason":"future"},{"mode":"future","reason":"settings"}]}""")
            assertEquals(mapOf(RuntimeMode.Auto to RuntimeModeLimitReason.Managed), limits.await())
        }
    }

    @Test fun generatorDiscoveryUsesOnlyTheSavedIdAndAnExplicitRefresh() = runBlocking {
        Fixture().use { f ->
            f.settings = """{"textGenerators":{"author":{"label":"Author","apiKey":"fixture-only","baseUrl":"https://stub.invalid"},"off":{"enabled":false}}}"""
            f.connect()
            val generators = f.client.state.value.serverSettings.textGenerators
            assertEquals(mapOf("author" to TextGenerator("Author", true), "off" to TextGenerator("off", false)), generators)
            assertTrue(runCatching { f.client.listTextGeneratorModels("env", "missing", false) }.isFailure)
            assertTrue(runCatching { f.client.listTextGeneratorModels("env", "off", false) }.isFailure)
            assertTrue(runCatching { f.client.listTextGeneratorModels("other", "author", false) }.isFailure)
            assertTrue(f.reads.tryReceive().isFailure)
            val load = async { f.client.listTextGeneratorModels("env", "author", false) }
            val (method, request) = f.reads.receive()
            assertEquals("server.listTextGeneratorModels", method)
            assertEquals(buildJsonObject { put("id", "author") }, request.payload)
            Fixture.complete(request.ws, request.id, """{"models":[{"id":"alpha","name":"Alpha"},{"id":"alpha"},{"id":"  "},{"id":123}]}""")
            assertEquals(listOf(ModelOption("author", "alpha", "Alpha")), load.await())
            val refresh = async { f.client.listTextGeneratorModels("env", "author", true) }
            val (_, again) = f.reads.receive()
            assertEquals(buildJsonObject { put("id", "author"); put("refresh", true) }, again.payload)
            Fixture.complete(again.ws, again.id, """{"models":[]}""")
            assertTrue(refresh.await().isEmpty())
            // Do not expose a late result if another client removes the generator mid-request.
            val stale = async { runCatching { f.client.listTextGeneratorModels("env", "author", true) } }
            val (_, inFlight) = f.reads.receive()
            val (ws, id) = f.configStream.receive()
            Fixture.chunk(ws, id, """{"version":1,"type":"settingsUpdated","payload":{"settings":{"textGenerators":{}}}}""")
            withTimeout(10_000) { f.client.state.first { it.serverSettings.textGenerators.isEmpty() } }
            Fixture.complete(inFlight.ws, inFlight.id, """{"models":[{"id":"old","name":"Old"}]}""")
            assertTrue(stale.await().isFailure)
            assertTrue(f.updates.tryReceive().isFailure)
        }
    }

    @Test fun textGeneratorDiscoveryRequiresSettingsWrite() = runBlocking {
        Fixture().use { f ->
            f.permissions = """["orchestration:read","orchestration:operate","diagnostics:read"]"""
            f.settings = """{"textGenerators":{"author":{"enabled":true}}}"""
            f.connect()
            assertTrue(runCatching { f.client.listTextGeneratorModels("env", "author", false) }.isFailure)
            assertTrue(f.reads.tryReceive().isFailure)
        }
    }

    @Test fun reclaimChecksTheLiveCapabilityAndCannotQueueAnotherRestart() = runBlocking {
        withTimeout(20_000) {
            Fixture().use { f ->
                f.permissions = """["orchestration:read","orchestration:operate","environment:maintain"]"""
                f.connect()
                val pending = async { f.client.reclaimDatabaseSpace("env") }
                val (method, request) = f.reads.receive()
                assertEquals("server.getDatabaseStorage", method)
                assertTrue(runCatching { f.client.reclaimDatabaseSpace("env") }.isFailure)
                Fixture.chunk(request.ws, request.id, """{"databaseBytes":1024,"reclaimableBytes":512,"incrementalVacuumEnabled":true,"canReclaimIncremental":true}""")
                val (tag, write) = f.reads.receive()
                assertEquals("server.reclaimDatabaseSpace", tag)
                assertTrue(write.payload.isEmpty())
                Fixture.complete(write.ws, write.id, "null")
                pending.await()
                assertTrue(f.reads.tryReceive().isFailure)
            }
        }
    }

    @Test fun storageStreamsTakeOneSnapshotAndInterruptEvenWhenEmpty() = runBlocking {
        Fixture().use { f ->
            f.connect()
            val database = async { f.client.readDatabaseSpace("env") }
            val (method, request) = f.reads.receive()
            assertEquals("server.getDatabaseStorage", method)
            assertTrue(request.payload.isEmpty())
            Fixture.chunk(request.ws, request.id, """{"databaseBytes":1024,"reclaimableBytes":512,"incrementalVacuumEnabled":true}""")
            assertEquals(DatabaseSpace(1024, 512, true), database.await())
            assertEquals(request.id, f.interrupts.receive())
            val cleanup = async { f.client.readCleanupSummary("env") }
            val (reportMethod, report) = f.reads.receive()
            assertEquals("server.getStorageCleanupReport", reportMethod)
            Fixture.chunk(report.ws, report.id, "null")
            assertNull(cleanup.await())
            assertEquals(report.id, f.interrupts.receive())
            assertTrue(runCatching { f.client.loadDiagnostics("env") }.isFailure)
            assertTrue(runCatching { f.client.loadTraceDiagnostics("env") }.isFailure)
            assertTrue(runCatching { f.client.readDatabaseSpace("other") }.isFailure)
            assertTrue(runCatching { f.client.reclaimDatabaseSpace("env") }.isFailure)
            assertTrue(f.reads.tryReceive().isFailure)
        }
    }

    @Test fun diagnosticsAndRateRefreshAreScopedUnaryReads() = runBlocking {
        Fixture().use { f ->
            f.permissions = """["orchestration:read","orchestration:operate","diagnostics:read"]"""
            f.connect()
            val diagnostics = async { f.client.loadDiagnostics("env") }
            val (method, request) = f.reads.receive()
            assertEquals("server.getProcessDiagnostics", method)
            assertTrue(request.payload.isEmpty())
            Fixture.complete(request.ws, request.id, """{"processCount":3,"totalCpuPercent":120.0,"totalRssBytes":500}""")
            assertEquals(3, diagnostics.await().processCount)
            assertTrue(runCatching { f.client.loadTraceDiagnostics("other") }.isFailure)
            assertTrue(f.reads.tryReceive().isFailure)
            val traces = async { f.client.loadTraceDiagnostics("env") }
            val (traceMethod, traceRequest) = f.reads.receive()
            assertEquals("server.getTraceDiagnostics", traceMethod)
            assertTrue(traceRequest.payload.isEmpty())
            Fixture.complete(traceRequest.ws, traceRequest.id,
                """{"recordCount":8,"failureCount":1,"interruptionCount":2,"slowSpanCount":3,"slowSpanThresholdMs":400,"parseErrorCount":0}""")
            assertEquals(ServerTraceDiagnostics.Summary(8, 1, 2, 3, 400, 0, false, null), traces.await())
            val rates = async { f.client.refreshUsageRates("env") }
            val (rateMethod, rateRequest) = f.reads.receive()
            assertEquals("server.refreshUsageRates", rateMethod)
            assertTrue(rateRequest.payload.isEmpty())
            Fixture.complete(rateRequest.ws, rateRequest.id, """{"status":"fresh","knownModels":52,"fetchedAt":null}""")
            assertEquals(UsagePriceStatus("fresh", 52, null), rates.await())
        }
    }

    @Test fun fullSnapshotCanClearTheInheritedEnvironmentWhileAPartialWritePreservesIt() = runBlocking {
        withTimeout(10_000) {
            Fixture().use { f ->
                f.settings = """{"defaultThreadEnvMode":"worktree","responseStreamingMode":"paragraph"}"""
                f.connect()
                assertEquals(ThreadEnvMode.Worktree, f.client.state.value.defaultThreadEnvMode)
                val pending = async { f.client.updateServerSettings(mapOf("responseStreamingMode" to "turn")) }
                val write = f.updates.receive()
                Fixture.complete(write.ws, write.id, """{"responseStreamingMode":"turn","defaultThreadEnvMode":"worktree"}""")
                pending.await()
                assertEquals(ThreadEnvMode.Worktree, f.client.state.value.defaultThreadEnvMode)
                val (ws, id) = f.configStream.receive()
                Fixture.chunk(ws, id, """{"version":1,"type":"settingsUpdated","payload":{"settings":{"responseStreamingMode":"turn"}}}""")
                f.client.state.first { it.defaultThreadEnvMode == null }
                assertEquals("turn", f.client.state.value.serverSettings.responseStreamingMode)
            }
        }
    }

    @Test fun orderingOneProviderUsesTheAtomicPatchAndKeepsHiddenModels() = runBlocking {
        Fixture().use { f ->
            f.connect()
            val pending = async { f.client.updateServerSettings(mapOf("setProviderModelOrder" to
                mapOf("provider" to "codex", "modelOrder" to listOf("luna", "sol")))) }
            val update = withTimeout(5_000) { f.updates.receive() }
            assertEquals("""{"setProviderModelOrder":{"provider":"codex","modelOrder":["luna","sol"]}}""", update.payload["patch"].toString())
            Fixture.complete(update.ws, update.id, """{"providerModelPreferences":{"codex":{"hiddenModels":["luna"],"modelOrder":["luna","sol"]}}}""")
            pending.await()
            val preferences = f.client.state.value.modelPreferences
            assertEquals(listOf("luna", "sol"), preferences.modelOrder["codex"])
            assertEquals(setOf("luna"), preferences.hiddenModels["codex"])
            assertTrue(preferences.favorites.isNotEmpty())
        }
    }

    @Test fun changingProjectDefaultPreservesLiveOverridesAndOtherProjects() = runBlocking {
        Fixture().use { f ->
            f.connect()
            val pending = async { f.client.updateServerSettings(mapOf("projectSettingsOverrides" to
                mapOf("p" to mapOf("defaultModelSelection" to null)))) }
            val (method, request) = f.reads.receive()
            assertEquals("server.getSettings", method)
            Fixture.complete(request.ws, request.id, """{"projectSettingsOverrides":{"p":{"future":true,"defaultModelSelection":null},"q":{"defaultModelSelection":null}}}""")
            val update = f.updates.receive()
            assertEquals("""{"projectSettingsOverrides":{"p":{"future":true}}}""", update.payload["patch"].toString())
            Fixture.complete(update.ws, update.id, """{"projectSettingsOverrides":{"p":{"future":true},"q":{"defaultModelSelection":null}}}""")
            pending.await()
            assertEquals(setOf("q"), f.client.state.value.serverSettings.automaticModelProjects)
        }
    }

    private fun favorites(f: Fixture) = f.client.state.value.modelPreferences.favorites

    @Test fun parsesCatalogMetadataAndPreferencesAndTheConfigStreamKeepsThemCurrent() = runBlocking {
        Fixture().use { f ->
            f.connect()
            val state = f.client.state.value
            val model = state.models.first { it.model == "sol" }
            assertEquals("Sol", model.shortName); assertTrue(model.isDefault); assertEquals("new", model.badge)
            assertTrue(state.models.first { it.model == "luna" }.isLegacy)
            assertEquals(ModelPreferences(listOf(sol), mapOf("codex" to setOf("luna")), mapOf("codex" to listOf("sol")), synced = true), state.modelPreferences)
            assertTrue(state.canWriteSettings)
            val (ws, id) = withTimeout(30_000) { f.configStream.receive() }
            suspend fun event(json: String) { Fixture.chunk(ws, id, json); withTimeout(30_000) { while (f.acks.receive() != id) {} } }
            // A settings update with favourites replaces them and keeps the unreported model preferences.
            event("""{"version":1,"type":"settingsUpdated","payload":{"settings":{"favorites":[{"provider":"codex","model":"luna"}]}}}""")
            assertEquals(listOf(luna), favorites(f))
            assertEquals(mapOf("codex" to setOf("luna")), f.client.state.value.modelPreferences.hiddenModels)
            // An update without the key keeps them; a snapshot carries the whole settings.
            event("""{"version":1,"type":"settingsUpdated","payload":{"settings":{"enablePreviewTunnel":true}}}""")
            assertEquals(listOf(luna), favorites(f))
            event("""{"version":1,"type":"snapshot","config":{"settings":{"favorites":[],"providerModelPreferences":{}}}}""")
            assertEquals(ModelPreferences(synced = true), f.client.state.value.modelPreferences)
            f.client.disconnect()
            assertEquals(ModelPreferences(), f.client.state.value.modelPreferences)
            assertFalse(f.client.state.value.canWriteSettings)
        }
    }

    @Test fun olderServersAndSessionsWithoutTheScopeCannotChangeFavourites() = runBlocking {
        Fixture().use { f ->
            f.permissions = """["orchestration:read","orchestration:operate"]"""
            f.connect()
            assertFalse(f.client.state.value.canWriteSettings)
            assertTrue(runCatching { f.client.setModelFavorite(luna, true) }.isFailure)
            assertEquals(listOf(sol), favorites(f))
            f.client.disconnect()
            f.permissions = """["orchestration:read","orchestration:operate","settings:write"]"""
            f.settings = """{"defaultRuntimeMode":"auto"}"""
            f.connect()
            assertTrue(f.client.state.value.canWriteSettings)
            assertEquals(ModelPreferences(), f.client.state.value.modelPreferences)
            assertTrue(runCatching { f.client.setModelFavorite(luna, true) }.isFailure)
            assertTrue(f.updates.tryReceive().isFailure)
        }
    }

    @Test fun showsAChangeAtOnceConfirmsItsKeyAndRevertsOnlyAFailedChange() = runBlocking {
        Fixture().use { f ->
            f.connect()
            val star = async { f.client.setModelFavorite(luna, true) }
            val request = withTimeout(30_000) { f.updates.receive() }
            assertEquals(Json.parseToJsonElement("""{"patch":{"setModelFavorites":[{"provider":"codex","model":"luna","favorite":true}]}}"""), request.payload)
            assertEquals(listOf(sol, luna), favorites(f))
            // An unstar while the star is in flight shows on top of it; its rejection reverts only itself.
            val unstar = async { runCatching { f.client.setModelFavorite(sol, false) } }
            val second = withTimeout(30_000) { f.updates.receive() }
            assertEquals(listOf(luna), favorites(f))
            Fixture.reject(second.ws, second.id)
            assertTrue(unstar.await().isFailure)
            assertEquals(listOf(sol, luna), favorites(f))
            assertTrue(f.client.state.value.canWriteSettings)
            // The reply confirms its own key only: its whole-settings snapshot may be older than the config stream.
            Fixture.complete(request.ws, request.id, """{"favorites":[{"provider":"codex","model":"luna"}],"enablePreviewTunnel":true}""")
            star.await()
            assertEquals(listOf(sol, luna), favorites(f))
            // A disconnect before the reply drops the change; nothing is resent on the next connection.
            val lost = async { runCatching { f.client.setModelFavorite(sol, false) } }
            withTimeout(30_000) { f.updates.receive() }
            assertEquals(listOf(luna), favorites(f))
            f.client.disconnect()
            assertTrue(lost.await().isFailure)
            f.connect()
            assertEquals(listOf(sol), favorites(f))
            delay(100); assertTrue(f.updates.tryReceive().isFailure)
        }
    }

    @Test fun theFirstConfigIsTheSlimStreamSnapshotAndNotAFullGetConfig() = runBlocking {
        Fixture().use { f ->
            f.connect()
            val payload = withTimeout(30_000) { f.configPayloads.receive() }
            assertEquals(SERVER_CONFIG_SUBSCRIPTION_INPUT, payload)
            assertFalse("omitProviders is never sent", "omitProviders" in payload)
            assertEquals(listOf("sol", "luna"), f.client.state.value.models.map { it.model })
        }
    }

    @Test fun eventsRightAfterTheFirstSnapshotApplyOnTopOfItOnceConnected() = runBlocking {
        Fixture().use { f ->
            f.afterSnapshot = """,{"version":1,"type":"settingsUpdated","payload":{"settings":{"favorites":[{"provider":"codex","model":"luna"}]}}}"""
            f.connect()
            withTimeout(30_000) { f.client.state.first { it.modelPreferences.favorites == listOf(luna) } }
            assertEquals(mapOf("codex" to setOf("luna")), f.client.state.value.modelPreferences.hiddenModels)
        }
    }

    @Test fun providerStatusesAndDeltasKeepModelsAndUsageLimitsCurrent() = runBlocking {
        Fixture().use { f ->
            f.connect()
            val (ws, id) = withTimeout(30_000) { f.configStream.receive() }
            suspend fun event(json: String) { Fixture.chunk(ws, id, json); withTimeout(30_000) { while (f.acks.receive() != id) {} } }
            // A delta without `models` keeps the held ones; the provider's other fields are new.
            event("""{"version":1,"type":"providerStatusDeltas","payload":{"providers":[{"instanceId":"codex","driver":"codex","enabled":true,"displayName":"Codex Pro"}]}}""")
            assertEquals(listOf("sol", "luna"), f.client.state.value.models.map { it.model })
            assertEquals("Codex Pro", f.client.state.value.providers.single().displayName)
            // A delta with `models` replaces them; a provider never held without them is dropped.
            event("""{"version":1,"type":"providerStatusDeltas","payload":{"providers":[{"instanceId":"codex","driver":"codex","enabled":true,"models":[{"slug":"sol","name":"GPT-6.2-Sol (new)"}]},{"instanceId":"claude","driver":"claudeAgent","enabled":true}]}}""")
            assertEquals(listOf("GPT-6.2-Sol (new)"), f.client.state.value.models.map { it.label })
            assertEquals(listOf("codex"), f.client.state.value.providers.map { it.instanceId })
            // An older server's full list replaces everything, and is the base of the next delta.
            event("""{"version":1,"type":"providerStatuses","payload":{"providers":[{"instanceId":"claude","driver":"claudeAgent","enabled":true,"models":[{"slug":"opus","name":"Opus"}]}]}}""")
            event("""{"version":1,"type":"providerStatusDeltas","payload":{"providers":[{"instanceId":"claude","driver":"claudeAgent","enabled":false}]}}""")
            assertTrue("A disabled provider offers no models", f.client.state.value.models.isEmpty())
            assertEquals(listOf(false), f.client.state.value.providers.map { it.enabled })
            assertEquals(ConnectionStatus.Connected, f.client.state.value.connection)
        }
    }

    @Test fun providerUpdatesThatOnlyMoveCheckTimesKeepTheCatalogInstance() = runBlocking {
        Fixture().use { f ->
            f.connect()
            val (ws, id) = withTimeout(30_000) { f.configStream.receive() }
            suspend fun event(json: String) { Fixture.chunk(ws, id, json); withTimeout(30_000) { while (f.acks.receive() != id) {} } }
            fun providers(checkedAt: String, name: String = "Opus") = """{"version":1,"type":"providerStatuses","payload":{"providers":[{"instanceId":"claude","driver":"claudeAgent","enabled":true,"checkedAt":"$checkedAt","models":[{"slug":"opus","name":"$name"}]}]}}"""
            event(providers("2026-12-18T10:00:00Z"))
            val models = f.client.state.value.models; val instances = f.client.state.value.providers
            assertEquals(listOf("opus"), models.map { it.model })
            // T3 9e33bae4: a status refresh that only moves check stamps changes nothing a reader sees.
            event(providers("2026-12-18T10:05:00Z"))
            assertSame(models, f.client.state.value.models)
            assertSame(instances, f.client.state.value.providers)
            // A real catalog change still rebuilds it.
            event(providers("2026-12-18T10:06:00Z", name = "Opus 5.5"))
            assertEquals(listOf("Opus 5.5"), f.client.state.value.models.map { it.label })
        }
    }

    @Test fun withoutCheckTimesStripsOnlyCheckStamps() {
        val provider = Json.parseToJsonElement("""{"instanceId":"a","checkedAt":"t1","usageLimits":{"checkedAt":"t1","windows":[1]},"versionAdvisory":{"checkedAt":"t1","latest":"2"},"models":[]}""").jsonObject
        val stripped = withoutCheckTimes(listOf(provider)).single()
        assertNull(stripped["checkedAt"]); assertNull(stripped.obj("usageLimits")["checkedAt"]); assertNull(stripped.obj("versionAdvisory")["checkedAt"])
        assertEquals("2", stripped.obj("versionAdvisory").string("latest"))
        assertEquals(stripped, withoutCheckTimes(listOf(Json.parseToJsonElement(provider.toString().replace("t1", "t2")).jsonObject)).single())
    }
}
