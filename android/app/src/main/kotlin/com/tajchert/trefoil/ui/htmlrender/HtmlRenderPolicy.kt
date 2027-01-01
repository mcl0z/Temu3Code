package com.tajchert.trefoil.ui.htmlrender

import com.tajchert.trefoil.core.model.HTML_RENDER_MAX_FIT_HEIGHT
import com.tajchert.trefoil.core.model.HTML_RENDER_MIN_HEIGHT
import com.tajchert.trefoil.core.model.isPrivateLanAddress
import java.net.InetAddress
import java.net.URI
import java.security.SecureRandom

/**
 * Suffix of the synthetic page origins: `.invalid` never resolves, so nothing here reaches the network. The bare
 * host was the shared origin of builds before per-page origins; its leftover storage is deleted.
 */
internal const val HTML_RENDER_HOST = "html-render.trefoil.invalid"
internal const val HTML_RENDER_BRIDGE = "TrefoilHtmlRender"

/** The synthetic host itself or any subdomain of it. */
internal fun isHtmlRenderHost(normalizedHost: String): Boolean =
    normalizedHost == HTML_RENDER_HOST || normalizedHost.endsWith(".$HTML_RENDER_HOST")

private val HTML_RENDER_SESSION_LABEL = Regex("[0-9a-f]{32}")
private val sessionRandom by lazy { SecureRandom() }

/**
 * `https://<32 random hex>.html-render.trefoil.invalid`: a fresh origin for every WebView session, never derived
 * from ids. Storage, BroadcastChannel and other same-origin state never cross pages or sessions, a new session can
 * never inherit storage left behind by a process death, and the forwarded `Origin` header cannot link views.
 */
internal fun newHtmlRenderOrigin(): String {
    val bytes = ByteArray(16).also(sessionRandom::nextBytes)
    return "https://${bytes.joinToString("") { "%02x".format(it) }}.$HTML_RENDER_HOST"
}

/** `<session origin>/index.html`, without a fragment. */
internal fun htmlRenderDocumentUrl(origin: String = newHtmlRenderOrigin()): String = "$origin/index.html"

/**
 * Reports the page height through the origin-restricted web message listener, with T3's measure: the
 * scroll height when the page overflows, else the root box height, so the frame can shrink as well as grow.
 */
internal const val HTML_RENDER_HEIGHT_SCRIPT = "<script>(function(){var p=window.$HTML_RENDER_BRIDGE,h;if(!p||!p.postMessage)return;" +
    "function z(){var r=document.documentElement,v=Math.ceil(r.scrollHeight>r.clientHeight?r.scrollHeight:r.getBoundingClientRect().height);" +
    "if(!(v>0)||v===h)return;h=v;p.postMessage(String(v));}" +
    "if(window.ResizeObserver){var o=new ResizeObserver(z);o.observe(document.documentElement);if(document.body)o.observe(document.body);}" +
    "document.addEventListener(\"DOMContentLoaded\",z);window.addEventListener(\"load\",z);z();})();</script>"

/**
 * Header CSP on the served document: no WebSockets (`https:` never matches `wss:`), no form posts that would
 * replace the in-memory main frame, no plugins, and no frames or workers, which would bring their own policy
 * (or none) and whose WebSockets and fetches the request interceptor cannot see. Images and scripts from
 * `data:`/`blob:` keep working. Everything else is filtered per request by [HtmlRenderPolicy].
 *
 * `sandbox allow-scripts` gives the document an opaque origin, and every child frame another one. `frame-src`
 * does not stop `about:blank` and `srcdoc` frames, and a fresh frame's window, read by index before any script
 * can be injected into it, still has `RTCPeerConnection` and `WebTransport`; cross-origin, the page cannot
 * reach it. An opaque origin also has no IndexedDB, Cache Storage or cookies, so a page stores nothing.
 */
internal const val HTML_RENDER_CSP = "connect-src https: data: blob:; form-action 'none'; object-src 'none'; " +
    "frame-src 'none'; child-src 'none'; worker-src 'none'; sandbox allow-scripts"

/**
 * Removes WebRTC and WebTransport before any page script runs: ICE sends STUN/TURN to arbitrary (LAN) hosts and
 * WebTransport speaks QUIC, and neither passes `shouldInterceptRequest` or the CSP. Cache Storage (`caches`) goes
 * too: `WebStorage.deleteOrigin` does not clear it, so a released session would leave it on disk. Installed only through
 * document-start injection, which also runs in frames by itself. The globals become undefined and
 * non-configurable, and same-origin iframe windows reached through `contentWindow`/`contentDocument` are locked
 * the same way as a second layer.
 */
internal const val HTML_RENDER_NO_RTC_SCRIPT = "(function(){var n=['RTCPeerConnection','webkitRTCPeerConnection','WebTransport','caches'];" +
    "function l(w){if(w)for(var i=0;i<n.length;i++){try{Object.defineProperty(w,n[i],{value:undefined,writable:false,enumerable:false,configurable:false});}catch(e){}}return w;}" +
    "l(window);var p=window.HTMLIFrameElement&&HTMLIFrameElement.prototype;if(!p)return;" +
    "var w=Object.getOwnPropertyDescriptor(p,'contentWindow'),d=Object.getOwnPropertyDescriptor(p,'contentDocument');" +
    "if(w&&w.get&&w.configurable)Object.defineProperty(p,'contentWindow',{get:function(){return l(w.get.call(this));},enumerable:w.enumerable,configurable:false});" +
    "if(d&&d.get&&d.configurable)Object.defineProperty(p,'contentDocument',{get:function(){var x=d.get.call(this);if(x)l(x.defaultView);return x;},enumerable:d.enumerable,configurable:false});})();"

private val CSS_CUSTOM_PROPERTY = Regex("--[A-Za-z0-9_-]+")

/**
 * The theme for a page without script, where T3's bootstrap cannot read the URL fragment: the variables as a
 * `:root` rule, appended so it wins over the page's own `:root` defaults. Values that could leave the rule are
 * dropped.
 */
internal fun htmlRenderStaticThemeStyle(theme: HtmlRenderTheme): String = buildString {
    append("<style>:root{color-scheme:").append(theme.appearance).append(';')
    theme.variables.forEach { (name, value) ->
        if (name.matches(CSS_CUSTOM_PROPERTY) && value.none { it in "<>{};\\\n\r" }) append(name).append(':').append(value).append(';')
    }
    append("}</style>")
}

/**
 * The served bytes: the agent's (already bootstrapped) document plus, when [scripted], the appended height
 * script, else the static theme rule. Nothing is ever inserted ahead of the page's own markup.
 */
internal fun htmlRenderDocument(html: String, scripted: Boolean, theme: HtmlRenderTheme): ByteArray =
    (html + if (scripted) HTML_RENDER_HEIGHT_SCRIPT else htmlRenderStaticThemeStyle(theme)).toByteArray(Charsets.UTF_8)

/** Parses a height message from the page; anything else is ignored. */
internal fun htmlRenderReportedHeight(data: String?): Float? =
    data?.takeIf { it.length <= 16 }?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
        ?.coerceIn(HTML_RENDER_MIN_HEIGHT.toFloat(), HTML_RENDER_MAX_FIT_HEIGHT.toFloat())

/**
 * Request policy for an agent page. Only the exact in-memory document is served at its session's synthetic
 * origin; no synthetic host (its own or another page's) is ever a subresource or external link.
 * Subresources are GET `https:` to public-looking hosts (plus `data:`/`blob:`); loopback, `localhost`,
 * mDNS, single-label names, private/link-local/CGNAT/ULA literals, and the environment's current hosts are
 * refused. Remote ones are fetched by [HtmlRenderSubresourceFetcher] only while [network] is current, with
 * this policy re-checked on every redirect hop and DNS answers limited to public addresses.
 */
internal class HtmlRenderPolicy(val documentUrl: String, private val network: HtmlRenderNetworkAccess) {
    /** `https://<session>.html-render.trefoil.invalid`, the only origin whose messages this page accepts. */
    val origin: String = runCatching { URI(documentUrl) }.getOrNull().let { uri ->
        require(uri != null && uri.scheme == "https" && uri.host?.substringBefore('.')?.matches(HTML_RENDER_SESSION_LABEL) == true &&
            uri.host.substringAfter('.') == HTML_RENDER_HOST && uri.port == -1 &&
            uri.rawUserInfo == null && uri.rawPath == "/index.html" && uri.rawQuery == null && uri.rawFragment == null) { "not an html render document" }
        "https://${uri.host}"
    }

    /** The WebView passes the loaded URL with its `#t3-theme=` fragment, so the fragment is ignored here. */
    fun allowsMainFrame(url: String, method: String?, redirect: Boolean): Boolean =
        url.substringBefore('#') == documentUrl && method.equals("GET", ignoreCase = true) && !redirect

    /** A remote hop (first request or redirect target) the fetcher may make right now. */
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

    /** The URL to open in the user's browser for a gesture-initiated http(s) navigation, else null. */
    fun externalLink(url: String, hasGesture: Boolean): String? {
        if (!hasGesture) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
        if (isHtmlRenderHost(normalizeHost(uri.host))) return null
        return url
    }

    /** Environment hosts are read live, so a route or active base learned after the page opened is refused. */
    fun isBlockedHost(rawHost: String): Boolean {
        val host = normalizeHost(rawHost)
        if (host.isEmpty() || isHtmlRenderHost(host)) return true
        if (network.environmentHosts().any { normalizeHost(it) == host }) return true
        return isNonPublicName(host)
    }

    companion object {
        fun normalizeHost(host: String): String = host.trim().lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')

        /** Names and literals that are never public, without resolving anything. */
        fun isNonPublicName(rawHost: String): Boolean {
            val host = normalizeHost(rawHost)
            if (host.isEmpty()) return true
            if (host == "localhost" || listOf(".localhost", ".local", ".internal", ".home.arpa").any(host::endsWith)) return true
            if (':' in host) return runCatching { InetAddress.getByName(host) }.getOrNull()?.let(HtmlRenderAddresses::isNonPublic) ?: true
            if ('.' !in host) return true
            val labels = host.split('.')
            val last = labels.last()
            // WHATWG treats a numeric (or hex) last label as IPv4; only plain dotted-quad public literals pass.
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

/**
 * Keeps the page theme in step with the app. The URL fragment carries the theme at load time; a theme that
 * changes before the document finishes loading is posted once it has, instead of to a page not yet there.
 */
internal class HtmlRenderThemeSync(private val loaded: HtmlRenderTheme) {
    var latest: HtmlRenderTheme = loaded
        private set
    private var documentReady = false

    /** Records [next]; true when the live document should receive it now. */
    fun update(next: HtmlRenderTheme): Boolean {
        if (next == latest) return false
        latest = next
        return documentReady
    }

    /** The document finished loading: the theme to post if it differs from the one in the URL fragment. */
    fun documentFinished(): HtmlRenderTheme? {
        documentReady = true
        return latest.takeIf { it != loaded }
    }
}
