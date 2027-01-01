package com.tajchert.trefoil.desktop

import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.ui.isHtmlDocument
import com.tajchert.trefoil.ui.buildMermaidHtml
import com.tajchert.trefoil.ui.htmlrender.*
import com.tajchert.trefoil.ui.resolveTrefoilColors
import com.tajchert.trefoil.ui.settings.AppColorPalette
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

class DesktopPreviewPageTest {
    private val colors = resolveTrefoilColors(AppColorPalette.Trefoil, false)
    private val theme = htmlRenderTheme(colors)

    @Test fun recognizesHtmlArtifactsWithoutTreatingOtherTextAsAPage() {
        assertTrue(RemoteFileReference(fileName = "demo.HTM").isHtmlDocument())
        assertTrue(RemoteFileReference(fileName = "demo.HTML").isHtmlDocument())
        assertTrue(RemoteFileReference(fileName = "demo", mimeType = "text/html; charset=UTF-8").isHtmlDocument())
        assertFalse(RemoteFileReference(fileName = "demo.html.txt", mimeType = "text/plain").isHtmlDocument())
    }

    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun composeShowsThePageAtItsCurrentWidthAndDropsItOnThreadSwitch() {
        assumeNotNull(installedPreviewBrowser())
        var wide by mutableStateOf(false)
        var active by mutableStateOf(true)
        val html = """
            <style>body{background:#ff0000}@media(min-width:350px){body{background:#00ff00}}</style>
            <body style="height:100%" onclick="document.querySelector('input').focus();this.style.background='#ff0000'">
            <input oninput="if (this.value === '测') document.body.style.background='#ffff00'">
        """.trimIndent()
        val scene = ImageComposeScene(500, 300) {
            CompositionLocalProvider(LocalPreviewVisible provides active) {
                HtmlRenderWebView(
                    html, "same-id", theme, HtmlRenderNetworkAccess.Offline, false, {}, {},
                    Modifier.size(if (wide) 410.dp else 300.dp, 240.dp),
                )
            }
        }
        fun checkPixel(red: Boolean, green: Boolean) {
            val deadline = System.nanoTime() + 12_000_000_000
            var last = ""
            while (System.nanoTime() < deadline) {
                Snapshot.sendApplyNotifications()
                val color = scene.render(System.nanoTime()).use { it.toComposeImageBitmap().toPixelMap()[70, 60] }
                last = color.toString()
                if ((color.red > .93f) == red && (color.green > .93f) == green) return
                Thread.sleep(25)
            }
            fail("Preview did not reach the expected color (wide=$wide active=$active, last=$last)")
        }
        try {
            checkPixel(true, false)
            repeat(3) {
                wide = true
                checkPixel(false, true)
                wide = false
                checkPixel(true, false)
            }
            wide = true
            checkPixel(false, true)
            for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
                scene.sendPointerEvent(type, Offset(70f, 60f), button = PointerButton.Primary)
            }
            checkPixel(true, false)
            scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, '测'.code))
            checkPixel(true, true)
            active = false
            checkPixel(false, false)
        } finally {
            scene.close()
        }
    }

    @Test fun rendersOfflineHtmlWithScriptClickResizeAndHeightReporting() {
        assumeNotNull(installedPreviewBrowser())
        runBlocking {
            val page = DesktopPreviewPage("""
                <!doctype html><style>body {margin:0;height:355px;background:#aa0000}</style>
                <body><script>
                let isolated = false;
                try { localStorage.setItem('test','value'); } catch(e) { isolated = true; }
                if (isolated && !window.RTCPeerConnection && !window.WebTransport &&
                    !window.reportPreviewHeight && location.hash.startsWith('#t3-theme=')) {
                   document.body.style.background = '#008800';
                   document.body.onclick = () => document.body.style.background = '#0000cc';
                }
                </script></body>
            """.trimIndent(), theme, HtmlRenderNetworkAccess.Offline)
            val frames = Channel<Pair<Int, Int>>(Channel.CONFLATED)
            val heights = Channel<Float>(Channel.CONFLATED)
            page.viewport.value = PreviewSize(320, 240)
            val job = launch {
                page.render({ heights.send(it) }) {
                    val image = ImageIO.read(ByteArrayInputStream(it))
                    frames.send(image.width to (image.getRGB(25, 25) and 0xffffff))
                }
            }
            suspend fun awaitPixel(width: Int, color: Int) {
                var last: Pair<Int, Int>? = null
                val found = withTimeoutOrNull(15_000) {
                    do { last = frames.receive() } while (last != (width to color))
                    true
                }
                assertTrue("Wanted $width x $color, got $last", found == true)
            }
            try {
                awaitPixel(320, 0x008800)
                assertEquals(355f, withTimeoutOrNull(3_000) { heights.receive() })
                for (type in listOf("mousePressed", "mouseReleased")) {
                    page.input.send(buildJsonObject {
                        put("method", "Input.dispatchMouseEvent")
                        put("params", buildJsonObject {
                            put("type", type)
                            put("button", "left")
                            put("clickCount", 1)
                            put("x", 25)
                            put("y", 25)
                        })
                    })
                }
                awaitPixel(320, 0x0000cc)
                page.viewport.value = PreviewSize(440, 240)
                awaitPixel(440, 0x0000cc)
            } finally {
                job.cancelAndJoin()
            }
        }
    }

    @Test fun simultaneousDocumentsOnlyUseTheirOwnResourcePolicy() {
        assumeNotNull(installedPreviewBrowser())
        val received = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val fake = OkHttpClient.Builder().addInterceptor { chain ->
            received.add(chain.request().url.host)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "text/css")
                .body("body {background: #0033aa !important}".toResponseBody()).build()
        }.build()
        val doc = """<!doctype html>
            <style>body {background:#ff0000}</style>
            <link rel="stylesheet" href="https://host.example/secret.css">
            <link rel="stylesheet" href="https://assets.example/colors.css">
            <body><script>window.onload = () => document.body.style.background='#006600'</script></body>
        """.trimIndent()
        runBlocking {
            suspend fun checkPage(connected: Boolean) {
                val network = HtmlRenderNetworkAccess(
                    environmentHosts = { setOf("host.example") },
                    isCurrent = { connected },
                    fetcher = HtmlRenderSubresourceFetcher(fake),
                )
                val page = DesktopPreviewPage(doc, theme, network)
                page.viewport.value = PreviewSize(320, 220)
                val expected = if (connected) 0x0033aa else 0x006600
                val displayed = CompletableDeferred<Boolean>()
                val frames = java.util.concurrent.ConcurrentLinkedQueue<Int>()
                val job = launch {
                    page.render({}) { bytes ->
                        val image = ImageIO.read(ByteArrayInputStream(bytes))
                        val pixel = image.getRGB(10, 10) and 0xffffff
                        frames.add(pixel)
                        if (pixel == expected) displayed.complete(true)
                    }
                }
                try {
                    val passed = withTimeoutOrNull(15_000) { displayed.await() }
                    assertTrue("connected=$connected, colors=${frames.map { it.toString(16) }}, resources=$received", passed == true)
                } finally {
                    job.cancelAndJoin()
                }
            }
            repeat(2) {
                coroutineScope {
                    launch { checkPage(true) }
                    launch { checkPage(false) }
                }
            }
        }
        assertEquals(List(2) { "assets.example" }, received.toList())
    }

    @Test fun rendersBundledMermaidOffline() {
        assumeNotNull(installedPreviewBrowser())
        runBlocking {
            val doc = buildMermaidHtml("graph TD\nA-->B\nB-->C\nC-->D", false, colors, "mermaid.min.js")
            val page = DesktopPreviewPage(doc, theme, HtmlRenderNetworkAccess.Offline, mermaid = true)
            page.viewport.value = PreviewSize(420, 100)
            val height = CompletableDeferred<Float>()
            val job = launch {
                page.render({ if (it > 240) height.complete(it) }) {}
            }
            try {
                assertNotNull("Diagram should grow to fit four nodes", withTimeoutOrNull(15_000) { height.await() })
            } finally {
                job.cancelAndJoin()
            }
        }
    }
}
