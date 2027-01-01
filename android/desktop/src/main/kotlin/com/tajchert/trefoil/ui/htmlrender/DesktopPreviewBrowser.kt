package com.tajchert.trefoil.ui.htmlrender

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import okio.buffer
import okio.source

internal fun installedPreviewBrowser(): File? {
    val paths = when {
        System.getProperty("os.name").startsWith("Windows") ->
            listOf("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA").mapNotNull(System::getenv)
                .flatMap { root ->
                    listOf("Microsoft/Edge/Application/msedge.exe", "Google/Chrome/Application/chrome.exe")
                        .map { File(root, it) }
                }
        System.getProperty("os.name").startsWith("Mac") ->
            listOf("Microsoft Edge", "Google Chrome", "Chromium").map { File("/Applications/$it.app/Contents/MacOS/$it") }
        else -> listOf("/usr/bin/chromium", "/usr/bin/chromium-browser", "/usr/bin/google-chrome", "/usr/bin/microsoft-edge").map(::File)
    }
    return paths.firstOrNull { it.isAbsolute && it.isFile && it.canExecute() }
}

private fun startBrowser(profile: File): Process {
    val browser = installedPreviewBrowser() ?: throw IOException("Missing preview engine")
    val launcher = if (System.getProperty("os.name").startsWith("Windows")) {
        val resources = System.getProperty("compose.application.resources.dir") ?: throw IOException("Missing app resources")
        listOf(File(resources, "Temu3CodePreviewPipe.exe").absolutePath)
    } else {
        // Chromium reads CDP on descriptor 3 and writes on 4. No page content goes through the shell.
        listOf("/bin/sh", "-c", "exec \"\$@\" 3<&0 4>&1 </dev/null >/dev/null", "preview")
    }
    return ProcessBuilder(launcher + listOf(
        browser.absolutePath, "--headless", "--remote-debugging-pipe", "--user-data-dir=${profile.absolutePath}",
        "--no-first-run", "--no-default-browser-check", "--disable-extensions", "--disable-sync",
        "--disable-background-networking", "--disable-component-update", "--disable-default-apps",
        "--disable-breakpad", "--disable-quic", "--host-resolver-rules=MAP * ~NOTFOUND", "--no-proxy-server",
        "--autoplay-policy=user-gesture-required", "--mute-audio", "about:blank",
    )).redirectError(ProcessBuilder.Redirect.DISCARD).start()
}

internal fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()

/** One browser process while previews are visible. Each page has its own disposable private context. */
internal object DesktopPreviewBrowser {
    private val lock = Mutex()
    private class Engine(val pipe: PreviewPipe, var users: Int = 0)
    private var current: Engine? = null

    suspend fun <T> use(block: suspend (PreviewPipe) -> T): T = withContext(Dispatchers.IO) {
        val engine = lock.withLock {
            val live = current?.takeIf { it.pipe.alive } ?: Engine(PreviewPipe.open()).also { current = it }
            live.users++
            live
        }
        try {
            block(engine.pipe)
        } finally {
            withContext(NonCancellable) {
                val last = lock.withLock {
                    // A crashed browser can be replaced before its last page finishes closing.
                    engine.users--
                    if (engine.users == 0 && current === engine) current = null
                    engine.users == 0
                }
                if (last) engine.pipe.close()
            }
        }
    }
}

/** NUL-delimited DevTools messages, over private child-process pipes only. */
internal class PreviewPipe private constructor(private val child: Process, private val profile: File) {
    private val requests = ConcurrentHashMap<Int, CompletableDeferred<JsonObject>>()
    private val ids = AtomicInteger()
    private val writeLock = Mutex()
    private val events = ConcurrentHashMap<String, Channel<JsonObject>>()
    // The UI can exit while the last page is still cancelling in the background.
    private val shutdown = Thread({ finish() }, "temu3-preview-cleanup")
    init { Runtime.getRuntime().addShutdownHook(shutdown) }

    private val reader = CoroutineScope(Dispatchers.IO).launch {
        try {
            child.inputStream.source().buffer().use { source ->
                while (true) {
                    val length = source.indexOf(0, 0, 32L * 1024 * 1024)
                    if (length < 0) break
                    val message = Json.parseToJsonElement(source.readUtf8(length)).jsonObject
                    source.skip(1)
                    val id = message["id"]?.jsonPrimitive?.intOrNull
                    if (id != null) {
                        requests.remove(id)?.complete(message)
                    } else {
                        if (message.str("method") == "Runtime.consoleAPICalled") continue
                        val queue = events[message.str("sessionId")] ?: continue
                        if (!queue.trySend(message).isSuccess) queue.close(IOException("Preview queue full"))
                    }
                }
            }
        } catch (_: Exception) {
            // Never forward browser errors, page text or URLs to the application log.
        } finally {
            val failure = IOException("Preview engine disconnected")
            events.values.forEach { it.close(failure) }
            requests.values.forEach { it.completeExceptionally(failure) }
            child.destroy()
        }
    }
    val alive get() = child.isAlive && reader.isActive

    suspend fun call(
        method: String,
        params: JsonObject = buildJsonObject {},
        session: String? = null,
        responseBody: ByteArray? = null,
    ): JsonObject {
        val id = ids.incrementAndGet()
        val response = CompletableDeferred<JsonObject>()
        requests[id] = response
        try {
            val command = buildJsonObject {
                put("id", id)
                put("method", method)
                if (session != null) put("sessionId", session)
                put("params", params)
            }.toString().toByteArray()
            writeLock.withLock {
                check(alive)
                val output = child.outputStream
                if (responseBody == null) {
                    output.write(command)
                } else {
                    // HTML can reach 50 MiB. Stream base64 without holding another encoded
                    // string, a JSON copy of it and a UTF-8 copy at the same time.
                    require(method == "Fetch.fulfillRequest" && params.isNotEmpty())
                    output.write(command, 0, command.size - 2)
                    output.write(",\"body\":\"".toByteArray())
                    val sink = object : java.io.FilterOutputStream(output) {
                        override fun write(bytes: ByteArray, off: Int, len: Int) = out.write(bytes, off, len)
                        override fun close() = Unit
                    }
                    Base64.getEncoder().wrap(sink).use { it.write(responseBody) }
                    output.write("\"}}".toByteArray())
                }
                output.write(0)
                output.flush()
            }
            val answer = withTimeoutOrNull(10_000) { response.await() } ?: throw IOException("Preview timeout")
            return answer["result"]?.jsonObject ?: throw IOException("Preview operation failed ($method)")
        } finally {
            requests.remove(id)
        }
    }

    suspend fun page(block: suspend (String, Channel<JsonObject>) -> Unit) {
        // Retain the new id even if the row scrolls out while the command is in flight.
        val context = withContext(NonCancellable) {
            call("Target.createBrowserContext", buildJsonObject { put("disposeOnDetach", true) }).str("browserContextId")
        }
        try {
            call("Browser.setDownloadBehavior", buildJsonObject {
                put("behavior", "deny")
                put("browserContextId", context)
            })
            val target = call("Target.createTarget", buildJsonObject {
                put("url", "about:blank")
                put("browserContextId", context)
                put("newWindow", true)
            }).str("targetId")
            val session = call("Target.attachToTarget", buildJsonObject {
                put("targetId", target)
                put("flatten", true)
            }).str("sessionId")
            val inbox = Channel<JsonObject>(128)
            events[session] = inbox
            try {
                block(session, inbox)
            } finally {
                events.remove(session)
                inbox.cancel()
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { call("Target.disposeBrowserContext", buildJsonObject { put("browserContextId", context) }) }
            }
        }
    }

    suspend fun close() {
        if (alive) runCatching { call("Browser.close") }
        runCatching { child.outputStream.close() }
        finish()
        runCatching { Runtime.getRuntime().removeShutdownHook(shutdown) }
    }

    @Synchronized
    private fun finish() {
        if (child.isAlive && !child.waitFor(500, TimeUnit.MILLISECONDS)) {
            child.descendants().forEach { it.destroy() }
            child.destroy()
            if (!child.waitFor(1, TimeUnit.SECONDS)) {
                child.destroyForcibly()
                child.waitFor(1, TimeUnit.SECONDS)
            }
        }
        removeProfile(profile)
    }

    companion object {
        private fun removeProfile(profile: File) {
            // Do not follow Chromium's profile symlinks.
            runCatching {
                Files.walk(profile.toPath()).use { files ->
                    files.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
                }
            }
        }

        fun open(): PreviewPipe {
            val profile = Files.createTempDirectory("temu3-preview-").toFile()
            return try {
                PreviewPipe(startBrowser(profile), profile)
            } catch (e: Exception) {
                removeProfile(profile)
                throw e
            }
        }
    }
}
