package com.tajchert.trefoil.ui.htmlrender

import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.serialization.json.*

// All traffic is intercepted. A document cannot opt out of these response headers with its own markup.
private const val DESKTOP_CSP = HTML_RENDER_CSP + "; default-src 'none'; base-uri 'none'; " +
    "script-src 'unsafe-inline' data: blob: https:; style-src 'unsafe-inline' data: https:; " +
    "img-src https: data: blob:; media-src https: data: blob:; font-src https: data:"

// The measurement runs in an isolated world. Page scripts have no binding into the application.
private const val MEASURE = """
    document.addEventListener("DOMContentLoaded", () => {
        const root = document.documentElement;
        let previous = 0;
        function report() {
            const h = Math.ceil(root.scrollHeight > root.clientHeight ? root.scrollHeight : root.getBoundingClientRect().height);
            if (h > 0 && h !== previous) { previous = h; reportPreviewHeight(String(h)); }
        }
        const observer = new ResizeObserver(report);
        observer.observe(root);
        if (document.body) observer.observe(document.body);
        window.addEventListener("load", report);
        report();
    }, {once: true});
"""

internal data class PreviewSize(val width: Int, val height: Int, val scale: Float = 1f)

internal class DesktopPreviewPage(
    private val html: String,
    private val theme: HtmlRenderTheme,
    private val network: HtmlRenderNetworkAccess,
    private val mermaid: Boolean = false,
) {
    val viewport = MutableStateFlow<PreviewSize?>(null)
    val input = Channel<JsonObject>(64)
    private val policy = HtmlRenderPolicy(htmlRenderDocumentUrl(), network)
    private val fetches = network.fetcher?.let(::HtmlRenderFetchSession)
    private val requests = Semaphore(12)
    private val served = java.util.concurrent.atomic.AtomicBoolean()

    // Only the first main document can be served, never a link, redirect or a second frame.
    private fun resource(params: JsonObject): HtmlRenderResource? {
        val request = params.getValue("request").jsonObject
        val url = request.str("url")
        val method = request.str("method")
        if (params.str("resourceType") == "Document") {
            if (!policy.allowsMainFrame(url, method, "redirectedRequestId" in params) || !served.compareAndSet(false, true)) return null
            return HtmlRenderResource(200, "OK", "text/html", "UTF-8", mapOf(
                "Content-Type" to "text/html; charset=utf-8",
                "Cache-Control" to "no-store",
                "Referrer-Policy" to "no-referrer",
                "X-DNS-Prefetch-Control" to "off",
                "Content-Security-Policy" to DESKTOP_CSP,
                "Permissions-Policy" to "camera=(), microphone=(), geolocation=(), display-capture=(), usb=(), payment=()",
            ), htmlRenderDocument(html, scripted = false, theme))
        }
        if (mermaid && method == "GET" && url == policy.origin + "/mermaid.min.js") {
            val bundle = javaClass.getResourceAsStream("/mermaid/mermaid.min.js")?.use { it.readBytes() } ?: return null
            return HtmlRenderResource(200, "OK", "application/javascript", "UTF-8",
                mapOf("Content-Type" to "application/javascript", "Cache-Control" to "no-store"), bundle)
        }
        if (fetches == null || !policy.allowsSubresource(url, method) || !policy.allowsFetch(url)) return null
        val headers = request["headers"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty()
        return fetches.fetch(url, headers, policy::allowsFetch).takeIf { policy.allowsFetch(url) }
    }

    private suspend fun serve(pipe: PreviewPipe, session: String, params: JsonObject) {
        val id = params.str("requestId")
        val response = resource(params)
        if (response == null) {
            pipe.call("Fetch.failRequest", buildJsonObject {
                put("requestId", id)
                put("errorReason", "BlockedByClient")
            }, session)
        } else {
            pipe.call("Fetch.fulfillRequest", buildJsonObject {
                put("requestId", id)
                put("responseCode", response.status)
                put("responseHeaders", buildJsonArray {
                    response.headers.forEach { (name, value) ->
                        add(buildJsonObject { put("name", name); put("value", value) })
                    }
                })
            }, session, responseBody = response.body)
        }
    }

    @OptIn(FlowPreview::class)
    suspend fun render(onHeight: suspend (Float) -> Unit, onFrame: suspend (ByteArray) -> Unit) {
        try {
            DesktopPreviewBrowser.use { pipe ->
                pipe.page { session, events ->
                    suspend fun send(method: String, build: JsonObjectBuilder.() -> Unit = {}) =
                        pipe.call(method, buildJsonObject(build), session)
                    suspend fun resize(size: PreviewSize) {
                        send("Emulation.setDeviceMetricsOverride") {
                            put("width", size.width)
                            put("height", size.height)
                            put("deviceScaleFactor", size.scale)
                            put("mobile", false)
                        }
                    }
                    send("Page.enable")
                    send("Runtime.enable")
                    send("Page.setInterceptFileChooserDialog") { put("enabled", true); put("cancel", true) }
                    send("Page.addScriptToEvaluateOnNewDocument") { put("source", HTML_RENDER_NO_RTC_SCRIPT) }
                    send("Runtime.addBinding") {
                        put("name", "reportPreviewHeight")
                        put("executionContextName", "preview-layout")
                    }
                    send("Page.addScriptToEvaluateOnNewDocument") {
                        put("worldName", "preview-layout")
                        put("source", MEASURE)
                    }
                    send("Emulation.setEmulatedMedia") {
                        put("features", buildJsonArray {
                            add(buildJsonObject { put("name", "prefers-color-scheme"); put("value", theme.appearance) })
                        })
                    }
                    val background = theme.backgroundArgb
                    send("Emulation.setDefaultBackgroundColorOverride") {
                        put("color", buildJsonObject {
                            put("r", background shr 16 and 255)
                            put("g", background shr 8 and 255)
                            put("b", background and 255)
                            put("a", 1)
                        })
                    }
                    // No page request is ever continued via the browser's own network stack.
                    send("Fetch.enable")
                    send("Network.emulateNetworkConditions") {
                        put("offline", true)
                        put("latency", 0)
                        put("downloadThroughput", -1)
                        put("uploadThroughput", -1)
                    }
                    val initial = checkNotNull(viewport.value)
                    resize(initial)
                    coroutineScope {
                        val committed = CompletableDeferred<Unit>()
                        val loaded = CompletableDeferred<Unit>()
                        val ready = CompletableDeferred<Unit>()
                        val refresh = Channel<Unit>(Channel.CONFLATED)
                        val frameLock = Mutex()
                        // A screenshot can temporarily override and restore device metrics. Its
                        // command must finish before another viewport change is sent.
                        val metricsLock = Mutex()
                        var frameNumber = 0L
                        suspend fun display(data: JsonObject) {
                            onFrame(Base64.getDecoder().decode(data.str("data")))
                            frameNumber++
                            ready.complete(Unit)
                        }
                        // Chromium can drop the final frame of a resize or click while earlier
                        // frames are being encoded. Request one settled image only if no newer
                        // live frame arrived. Static pages need no periodic polling.
                        launch {
                            refresh.receiveAsFlow().debounce(60).collect {
                                val seen = frameLock.withLock { frameNumber }
                                delay(100)
                                if (frameLock.withLock { seen == frameNumber }) {
                                    metricsLock.withLock {
                                        val still = try {
                                            send("Page.captureScreenshot") { put("format", "png") }
                                        } catch (_: IOException) {
                                            // The live stream may still be healthy during a renderer swap.
                                            return@withLock
                                        }
                                        frameLock.withLock { if (seen == frameNumber) display(still) }
                                    }
                                }
                            }
                        }
                        launch {
                            for (event in events) {
                                val params = event["params"]?.jsonObject ?: continue
                                when (event.str("method")) {
                                    "Fetch.requestPaused" -> {
                                        if (!requests.tryAcquire()) {
                                            send("Fetch.failRequest") {
                                                put("requestId", params.str("requestId"))
                                                put("errorReason", "BlockedByClient")
                                            }
                                        } else launch {
                                            try { serve(pipe, session, params) } finally { requests.release() }
                                        }
                                    }
                                    "Page.frameNavigated" -> {
                                        val frame = params.getValue("frame").jsonObject
                                        if (frame.str("url").substringBefore('#') == policy.documentUrl && "parentId" !in frame) {
                                            committed.complete(Unit)
                                        }
                                    }
                                    "Page.loadEventFired" -> if (committed.isCompleted) {
                                        loaded.complete(Unit)
                                        refresh.trySend(Unit)
                                    }
                                    "Runtime.bindingCalled" -> if (params.str("name") == "reportPreviewHeight") {
                                        htmlRenderReportedHeight(params.str("payload"))?.let { onHeight(it) }
                                    }
                                    "Page.screencastFrame" -> {
                                        val frameId = params.getValue("sessionId")
                                        frameLock.withLock { display(params) }
                                        send("Page.screencastFrameAck") { put("sessionId", frameId) }
                                    }
                                    "Page.javascriptDialogOpening" -> send("Page.handleJavaScriptDialog") { put("accept", false) }
                                    "Inspector.targetCrashed", "Inspector.detached" -> throw IOException("Preview closed")
                                }
                            }
                        }
                        if (fetches != null) launch {
                            try {
                                network.currentChanges.collect { if (!it) fetches.cancelInFlight() }
                                awaitCancellation()
                            } finally {
                                fetches.close()
                            }
                        }
                        val nav = send("Page.navigate") { put("url", policy.documentUrl + htmlRenderThemeFragment(theme)) }
                        check("errorText" !in nav)
                        // navigate returns before Chromium swaps the old about:blank renderer for this one.
                        if (withTimeoutOrNull(10_000) { committed.await() } == null) throw IOException("No preview document")
                        // Avoid streaming an intermediate layout while the load handler is changing it.
                        // Don't hold back a usable page for a slow remote image.
                        withTimeoutOrNull(450) { loaded.await() }
                        send("Page.startScreencast") { put("format", "png"); put("maxFramesInFlight", 2) }
                        refresh.trySend(Unit)
                        if (withTimeoutOrNull(12_000) { ready.await() } == null) throw IOException("No preview frame")
                        launch {
                            var previous = initial
                            viewport.debounce(60).collect { size ->
                                if (size != null && previous != size) {
                                    metricsLock.withLock { resize(size) }
                                    previous = size
                                    refresh.trySend(Unit)
                                }
                            }
                        }
                        for (event in input) {
                            val params = event.getValue("params").jsonObject
                            pipe.call(event.str("method"), params, session)
                            if (params.str("type") != "mouseMoved") refresh.trySend(Unit)
                        }
                    }
                }
            }
        } finally {
            input.cancel()
            fetches?.close()
        }
    }
}
