package com.tajchert.trefoil.ui.htmlrender

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Code
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.HTML_RENDER_MAX_FIT_HEIGHT
import com.tajchert.trefoil.core.model.HTML_RENDER_MIN_HEIGHT
import com.tajchert.trefoil.core.model.isPrivateLanAddress
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.platform.platformOpenLocalHtml
import com.tajchert.trefoil.ui.tr
import java.net.InetAddress
import java.net.URI
import java.security.SecureRandom
import java.util.Locale

internal const val HTML_RENDER_HOST = "html-render.trefoil.invalid"
internal const val HTML_RENDER_BRIDGE = "TrefoilHtmlRender"

/** The synthetic host itself or any subdomain of it. */
internal fun isHtmlRenderHost(normalizedHost: String): Boolean =
    normalizedHost == HTML_RENDER_HOST || normalizedHost.endsWith(".$HTML_RENDER_HOST")

private val HTML_RENDER_SESSION_LABEL = Regex("[0-9a-f]{32}")
private val sessionRandom by lazy { SecureRandom() }

internal fun newHtmlRenderOrigin(): String {
    val bytes = ByteArray(16).also(sessionRandom::nextBytes)
    return "https://${bytes.joinToString("") { "%02x".format(it) }}.$HTML_RENDER_HOST"
}

internal fun htmlRenderDocumentUrl(origin: String = newHtmlRenderOrigin()): String = "$origin/index.html"

internal const val HTML_RENDER_HEIGHT_SCRIPT = ""
internal const val HTML_RENDER_CSP =
    "connect-src https: data: blob:; form-action 'none'; object-src 'none'; " +
        "frame-src 'none'; child-src 'none'; worker-src 'none'; sandbox allow-scripts"
internal const val HTML_RENDER_NO_RTC_SCRIPT = ""

internal fun htmlRenderSupportsDocumentStart(): Boolean = false

internal fun htmlRenderRunsScript(supportsDocumentStart: Boolean, install: () -> Unit): Boolean =
    supportsDocumentStart && runCatching(install).isSuccess

private val CSS_CUSTOM_PROPERTY = Regex("--[A-Za-z0-9_-]+")

internal fun htmlRenderStaticThemeStyle(theme: HtmlRenderTheme): String = buildString {
    append("<style>:root{color-scheme:").append(theme.appearance).append(';')
    theme.variables.forEach { (name, value) ->
        if (name.matches(CSS_CUSTOM_PROPERTY) && value.none { it in "<>{};\\\n\r" }) {
            append(name).append(':').append(value).append(';')
        }
    }
    append("}</style>")
}

internal fun htmlRenderDocument(html: String, scripted: Boolean, theme: HtmlRenderTheme): ByteArray =
    (html + if (scripted) HTML_RENDER_HEIGHT_SCRIPT else htmlRenderStaticThemeStyle(theme)).toByteArray(Charsets.UTF_8)

internal fun htmlRenderReportedHeight(data: String?): Float? =
    data?.takeIf { it.length <= 16 }?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
        ?.coerceIn(HTML_RENDER_MIN_HEIGHT.toFloat(), HTML_RENDER_MAX_FIT_HEIGHT.toFloat())

/**
 * Request policy shared with [HtmlRenderSubresources] to enforce public-only subresource hosts.
 */
internal class HtmlRenderPolicy(val documentUrl: String, private val network: HtmlRenderNetworkAccess) {
    val origin: String = runCatching { URI(documentUrl) }.getOrNull().let { uri ->
        require(
            uri != null && uri.scheme == "https" &&
                uri.host?.substringBefore('.')?.matches(HTML_RENDER_SESSION_LABEL) == true &&
                uri.host.substringAfter('.') == HTML_RENDER_HOST && uri.port == -1 &&
                uri.rawUserInfo == null && uri.rawPath == "/index.html" &&
                uri.rawQuery == null && uri.rawFragment == null,
        ) { "not an html render document" }
        "https://${uri.host}"
    }

    fun allowsMainFrame(url: String, method: String?, redirect: Boolean): Boolean =
        url.substringBefore('#') == documentUrl && method.equals("GET", ignoreCase = true) && !redirect

    fun allowsFetch(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) && allowsSubresource(url, "GET") && network.isCurrent()

    fun allowsSubresource(url: String, method: String?): Boolean {
        if (!method.equals("GET", ignoreCase = true)) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return when (uri.scheme?.lowercase()) {
            "data", "blob" -> true
            "https" -> uri.rawUserInfo == null && uri.host != null && !isBlockedHost(uri.host)
            else -> false
        }
    }

    fun externalLink(url: String, hasGesture: Boolean): String? {
        if (!hasGesture) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
        if (isHtmlRenderHost(normalizeHost(uri.host))) return null
        return url
    }

    fun isBlockedHost(rawHost: String): Boolean {
        val host = normalizeHost(rawHost)
        if (host.isEmpty() || isHtmlRenderHost(host)) return true
        if (network.environmentHosts().any { normalizeHost(it) == host }) return true
        return isNonPublicName(host)
    }

    companion object {
        fun normalizeHost(host: String): String =
            host.trim().lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')

        fun isNonPublicName(rawHost: String): Boolean {
            val host = normalizeHost(rawHost)
            if (host.isEmpty()) return true
            if (host == "localhost" || listOf(".localhost", ".local", ".internal", ".home.arpa").any(host::endsWith)) return true
            if (':' in host) return runCatching { InetAddress.getByName(host) }.getOrNull()?.let(HtmlRenderAddresses::isNonPublic) ?: true
            if ('.' !in host) return true
            val labels = host.split('.')
            val last = labels.last()
            if (last.all(Char::isDigit) || last.startsWith("0x")) {
                if (labels.size != 4 || labels.any { it.isEmpty() || it.length > 3 || !it.all(Char::isDigit) || (it.length > 1 && it[0] == '0') }) return true
                val octets = labels.map { it.toInt() }
                if (octets.any { it > 255 }) return true
                return HtmlRenderAddresses.isNonPublicIpv4(octets) || isPrivateLanAddress(host)
            }
            return false
        }
    }
}

internal class HtmlRenderThemeSync(private val loaded: HtmlRenderTheme) {
    var latest: HtmlRenderTheme = loaded
        private set
    private var documentReady = false

    fun update(next: HtmlRenderTheme): Boolean {
        if (next == latest) return false
        latest = next
        return documentReady
    }

    fun documentFinished(): HtmlRenderTheme? {
        documentReady = true
        return latest.takeIf { it != loaded }
    }
}

// Note: HtmlPreviewThemeEffect is defined in shared HtmlRenderTheme.kt in this package.

/**
 * Desktop replacement for the Android WebView-based HTML render surface.
 * Presents a dark preview card with document metadata and opens the generated HTML in the system browser via [platformOpenLocalHtml].
 */
@Composable
internal fun HtmlRenderWebView(
    html: String,
    attachmentId: String,
    theme: HtmlRenderTheme,
    network: HtmlRenderNetworkAccess,
    fullScreen: Boolean,
    onContentHeight: (Float) -> Unit,
    onFailure: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val heightCallback by rememberUpdatedState(onContentHeight)
    var openError by remember(html, attachmentId) { mutableStateOf(false) }

    LaunchedEffect(html, attachmentId, fullScreen) {
        heightCallback(if (fullScreen) 480f else 208f)
    }

    val byteSize = remember(html) { html.toByteArray(Charsets.UTF_8).size }
    val sizeLabel = remember(byteSize) {
        when {
            byteSize < 1024 -> "$byteSize B"
            byteSize < 1024 * 1024 -> String.format(Locale.ROOT, "%.1f KB", byteSize / 1024.0)
            else -> String.format(Locale.ROOT, "%.1f MB", byteSize / (1024.0 * 1024))
        }
    }
    val docTitle = remember(html) { extractHtmlTitle(html) }

    val cardBg = if (c.isDark) c.s1 else Color(0xFF161919)
    val cardText = if (c.isDark) c.text else Color(0xFFECEFEE)
    val cardMuted = if (c.isDark) c.muted else Color(0xFF9CA4A2)
    val cardLine = if (c.isDark) c.line else Color(0xFF272C2C)
    val badgeBg = if (c.isDark) c.s2 else Color(0xFF1F2323)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (c.isDark) c.bg else Color(0xFF0F1111))
            .padding(if (fullScreen) 24.dp else 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = cardBg,
            contentColor = cardText,
            border = BorderStroke(1.dp, cardLine),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(badgeBg, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Code,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = c.accent,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = docTitle ?: tr("Interactive HTML Preview", "交互式 HTML 预览"),
                            style = TrefoilType.rowTitle,
                            color = cardText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = tr(
                                "HTML document · $sizeLabel · Opens in your browser",
                                "HTML 文档 · $sizeLabel · 可在系统浏览器中完整预览",
                            ),
                            style = TrefoilType.meta,
                            color = cardMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (openError) {
                    Text(
                        text = tr(
                            "Could not launch the system browser for this preview.",
                            "无法打开系统默认浏览器展示该预览。",
                        ),
                        style = TrefoilType.meta,
                        color = c.red,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            val title = docTitle ?: attachmentId.ifBlank { "preview" }
                            openError = !platformOpenLocalHtml(title, html)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.accent,
                            contentColor = c.onAccent,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Open in Browser", "在浏览器中打开"))
                    }
                }
            }
        }
    }
}

private val HTML_TITLE_REGEX = Regex("<title[^>]*>\\s*([^<]{1,120})\\s*</title>", RegexOption.IGNORE_CASE)

private fun extractHtmlTitle(html: String): String? =
    HTML_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
