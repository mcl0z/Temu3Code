package com.tajchert.trefoil.ui.htmlrender

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.FrameLayout
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.viewinterop.AndroidView
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilColors
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.buildMermaidHtml
import com.tajchert.trefoil.ui.ports.activeTunnelBrowsers
import com.tajchert.trefoil.ui.tr
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.net.URI

/** Whether this WebView can inject scripts at document start ([HTML_RENDER_NO_RTC_SCRIPT]). */
internal fun htmlRenderSupportsDocumentStart(): Boolean =
    runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)

/**
 * Whether page script may run: only when [install] put [HTML_RENDER_NO_RTC_SCRIPT] in place at document start.
 * An in-document copy of the lockdown can be outrun (a parser-closed comment before it, or a fresh frame realm
 * reached by index), so without document-start support the page is rendered with JavaScript off instead.
 */
internal fun htmlRenderRunsScript(supportsDocumentStart: Boolean, install: () -> Unit): Boolean =
    supportsDocumentStart && runCatching(install).isSuccess

/**
 * Installs [HTML_RENDER_NO_RTC_SCRIPT] at document start for a page origin; false when this WebView cannot, and
 * that page is then static. Robolectric has no WebView features, so JVM tests swap [install] to reach the
 * scripted path.
 */
internal object HtmlRenderDocumentStart {
    val platform: (WebView, String) -> Boolean = { webView, origin ->
        htmlRenderRunsScript(htmlRenderSupportsDocumentStart()) {
            // The sandboxed page and its `srcdoc` frames have opaque origins, which only `*` matches; this
            // WebView never shows anything but the page.
            WebViewCompat.addDocumentStartJavaScript(webView, HTML_RENDER_NO_RTC_SCRIPT, setOf("*"))
        }
    }
    @VisibleForTesting @Volatile var install: (WebView, String) -> Boolean = platform
}

/** Keeps vertical drags with the conversation: the page cannot claim the parent's gestures. */
private class InlineHtmlFrame(context: Context) : FrameLayout(context) {
    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) = Unit
}

private fun deniedResource() = HtmlRenderResource.blocked().toWebResponse()

private fun HtmlRenderResource.toWebResponse() = WebResourceResponse(mimeType, encoding, status, reason, headers, ByteArrayInputStream(body))

/**
 * Cookies are never accepted (as in StreamWebView), so `document.cookie` on a synthetic origin
 * cannot carry state between pages or environments. Cookies from builds before this rule are dropped once;
 * the app has no web login, so nothing else lives in the jar.
 */
private object HtmlRenderCookies {
    @Volatile private var cleared = false
    fun disable(webView: WebView) {
        val cookies = CookieManager.getInstance()
        cookies.setAcceptThirdPartyCookies(webView, false)
        // HtmlRenderPage runs in an opaque sandbox origin; protect active TunnelBrowserSession cookies.
        if (activeTunnelBrowsers.get() > 0) return
        cookies.setAcceptCookie(false)
        if (!cleared) {
            cleared = true
            runCatching { cookies.removeAllCookies(null) }
        }
    }
}

/**
 * DOM storage, Web SQL and Cache Storage are off, but IndexedDB and similar still work per origin, and every
 * WebView session has its own random origin. A released session's origin is deleted. Once per process, every
 * other html render origin left on disk (older builds' shared or per-page origins, sessions lost to process
 * death) is deleted too; a live session's origin is never a leftover, and no new session can reuse an old one.
 */
private object HtmlRenderStorage {
    private val live = HashSet<String>()
    private var swept = false

    @Synchronized fun opened(origin: String) {
        live += origin
        if (swept) return
        swept = true
        runCatching {
            val storage = WebStorage.getInstance()
            storage.getOrigins { origins ->
                origins?.keys?.map { it.toString() }?.filter(::isLeftover)?.forEach { runCatching { storage.deleteOrigin(it) } }
            }
        }
    }

    @Synchronized fun released(origin: String) {
        live -= origin
        runCatching { WebStorage.getInstance().deleteOrigin(origin) }
    }

    @Synchronized private fun isLeftover(origin: String): Boolean {
        val host = runCatching { URI(origin).host }.getOrNull() ?: return false
        return isHtmlRenderHost(HtmlRenderPolicy.normalizeHost(host)) && origin.trimEnd('/') !in live
    }
}

/** One hardened WebView session showing one in-memory page. Not reused: [release] destroys it. */
@SuppressLint("SetJavaScriptEnabled")
internal class HtmlRenderPage(
    context: Context,
    html: String,
    initialTheme: HtmlRenderTheme,
    private val network: HtmlRenderNetworkAccess,
    val fullScreen: Boolean,
    /** False forces a static render, as on a WebView without document-start injection. */
    allowScript: Boolean = true,
    /** Same-origin read-only local assets served from APK assets (e.g. bundled mermaid.min.js). */
    private val localAssets: Map<String, () -> WebResourceResponse?> = emptyMap(),
) {
    val webView = WebView(context)
    val root: View
    /** A fresh random origin for this WebView session. */
    val policy = HtmlRenderPolicy(htmlRenderDocumentUrl(), network)
    var onHeight: (Float) -> Unit = {}
    var onOpenLink: (String) -> Unit = {}
    var onFailure: () -> Unit = {}
    /** JavaScript runs only behind the document-start lockdown; otherwise the page is a static render. */
    val scripted = allowScript && HtmlRenderDocumentStart.install(webView, policy.origin)
    @Volatile private var documentBytes = htmlRenderDocument(html, scripted, initialTheme)
    @Volatile private var active = true
    /** This WebView's remote fetches: bounded, tracked, and cancelled on release or loss of context. */
    private val fetches = network.fetcher?.let(::HtmlRenderFetchSession)
    private val themes = HtmlRenderThemeSync(initialTheme)
    var destroyed = false
        private set

    init {
        webView.tag = this
        webView.isSaveEnabled = false
        webView.setBackgroundColor(initialTheme.backgroundArgb)
        if (!fullScreen) {
            webView.isVerticalScrollBarEnabled = false
            webView.overScrollMode = View.OVER_SCROLL_NEVER
        }
        with(webView.settings) {
            javaScriptEnabled = scripted
            domStorageEnabled = false
            @Suppress("DEPRECATION")
            databaseEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setSupportZoom(fullScreen)
            builtInZoomControls = fullScreen
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            @Suppress("DEPRECATION")
            saveFormData = false
            setGeolocationEnabled(false)
        }
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, false)
        }
        HtmlRenderCookies.disable(webView)
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean = true
            override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) { callback?.invoke(origin, false, false) }
            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean = false
            override fun onShowFileChooser(webView: WebView?, filePathCallback: ValueCallback<Array<Uri>>?, fileChooserParams: FileChooserParams?): Boolean {
                filePathCallback?.onReceiveValue(null)
                return true
            }
        }
        webView.setDownloadListener { _, _, _, _, _ -> /* Pages never trigger downloads or intents. */ }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                if (request != null && active) policy.externalLink(request.url.toString(), request.hasGesture())?.let { url -> webView.post { if (active) onOpenLink(url) } }
                return true
            }
            @Deprecated("Legacy callback remains blocked")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                if (request == null || !active) return deniedResource()
                val url = request.url.toString()
                if (request.isForMainFrame) {
                    return if (policy.allowsMainFrame(url, request.method, request.isRedirect)) {
                        WebResourceResponse("text/html", "UTF-8", 200, "OK", mapOf(
                            "Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff",
                            "Content-Security-Policy" to HTML_RENDER_CSP, "Referrer-Policy" to "no-referrer",
                        ), ByteArrayInputStream(documentBytes))
                    } else deniedResource()
                }
                if (localAssets.isNotEmpty() && request.method.equals("GET", ignoreCase = true) && url.startsWith("${policy.origin}/")) {
                    val assetPath = request.url.path.orEmpty()
                    localAssets[assetPath]?.invoke()?.let { return it }
                }
                if (!policy.allowsSubresource(url, request.method)) return deniedResource()
                if (request.url.scheme?.lowercase() in setOf("data", "blob")) return null
                // Remote GETs never reach the WebView's own network stack: the fetcher re-checks every hop and
                // the connection gate, so a cached page shown offline gets no remote subresources.
                val fetches = fetches ?: return deniedResource()
                if (!policy.allowsFetch(url)) return deniedResource()
                val resource = fetches.fetch(url, request.requestHeaders.orEmpty()) { hop -> active && policy.allowsFetch(hop) }
                return if (active) resource.toWebResponse() else deniedResource()
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                if (!active || !scripted || url?.startsWith(policy.documentUrl) != true) return
                themes.documentFinished()?.let { webView.evaluateJavascript(htmlRenderThemeScript(it), null) }
            }
            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: android.net.http.SslError?) { handler?.cancel() }
            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) fail()
            }
            override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                if (request?.isForMainFrame == true) fail()
            }
            override fun onReceivedHttpAuthRequest(view: WebView?, handler: HttpAuthHandler?, host: String?, realm: String?) { handler?.cancel() }
            override fun onReceivedClientCertRequest(view: WebView?, request: ClientCertRequest?) { request?.cancel() }
            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                // The renderer is gone: this WebView must never be used again.
                release()
                onFailure()
                return true
            }
        }
        if (scripted && !fullScreen) runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                // The sandboxed main frame reports an opaque origin, so the rule is `*` and only the main frame counts.
                WebViewCompat.addWebMessageListener(webView, HTML_RENDER_BRIDGE, setOf("*")) { _, message, _, isMainFrame, _ ->
                    // `data` throws for an ArrayBuffer message, and this callback runs on the main thread.
                    if (active && isMainFrame && message.type == WebMessageCompat.TYPE_STRING) htmlRenderReportedHeight(message.data)?.let { onHeight(it) }
                }
            }
        }
        root = (if (fullScreen) FrameLayout(context) else InlineHtmlFrame(context)).apply {
            tag = this@HtmlRenderPage
            addView(webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        HtmlRenderStorage.opened(policy.origin)
        webView.loadUrl(policy.documentUrl + htmlRenderThemeFragment(initialTheme))
    }

    private fun fail() {
        if (!active) return
        webView.post { if (!destroyed) onFailure() }
    }

    fun applyTheme(next: HtmlRenderTheme) {
        if (!active || next == themes.latest) return
        webView.setBackgroundColor(next.backgroundArgb)
        if (themes.update(next) && scripted) webView.evaluateJavascript(htmlRenderThemeScript(next), null)
    }

    /** The card's environment or thread is no longer the connected selection: drop in-flight fetches. */
    fun connectionLost() { fetches?.cancelInFlight() }

    fun pause() { if (active) webView.onPause() }
    fun resume() { if (active) webView.onResume() }

    fun release() {
        active = false
        fetches?.close()
        documentBytes = byteArrayOf()
        if (destroyed) return
        destroyed = true
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.clearHistory()
        webView.removeAllViews()
        webView.destroy()
        HtmlRenderStorage.released(policy.origin)
    }
}

/**
 * Hosts one [HtmlRenderPage] for [html]. The WebView is destroyed when this leaves composition (including
 * when the timeline row scrolls away) and paused with the lifecycle. Inline pages report their height. Every
 * new WebView gets a fresh random origin; [attachmentId] only keys the WebView, so another page never reuses it.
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
    networkKey: String? = null,
) {
    val uriHandler = LocalUriHandler.current
    val heightCallback by rememberUpdatedState(onContentHeight)
    val failureCallback by rememberUpdatedState(onFailure)
    val holder = remember { arrayOfNulls<HtmlRenderPage>(1) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> holder[0]?.pause()
                Lifecycle.Event.ON_RESUME -> holder[0]?.resume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Losing the connection or thread cancels running subresource fetches; new ones are refused by the gate.
    LaunchedEffect(network) {
        network.currentChanges.collect { current -> if (!current) holder[0]?.connectionLost() }
    }
    key(html, attachmentId, fullScreen, networkKey) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                HtmlRenderPage(context, html, theme, network, fullScreen).also { page ->
                    page.onHeight = { heightCallback(it) }
                    page.onFailure = { failureCallback() }
                    page.onOpenLink = { url -> runCatching { uriHandler.openUri(url) } }
                    holder[0] = page
                }.root
            },
            update = { view -> (view.tag as? HtmlRenderPage)?.applyTheme(theme) },
            onRelease = { view ->
                (view.tag as? HtmlRenderPage)?.release()
                if (holder[0]?.root === view) holder[0] = null
            },
        )
    }
}

private object MermaidAssetCache {
    @Volatile private var cachedBytes: java.lang.ref.SoftReference<ByteArray>? = null

    fun get(context: Context): ByteArray? {
        cachedBytes?.get()?.let { return it }
        return synchronized(this) {
            cachedBytes?.get() ?: runCatching {
                context.applicationContext.assets.open("mermaid/mermaid.min.js").use { it.readBytes() }
            }.getOrNull()?.also { cachedBytes = java.lang.ref.SoftReference(it) }
        }
    }
}

/**
 * Android Mermaid surface: reuses the hardened [HtmlRenderPage] WebView sandbox completely offline,
 * serving `assets/mermaid/mermaid.min.js` on the synthetic session origin with zero network access.
 */
@Composable
internal fun MermaidPlatformSurface(
    source: String,
    dark: Boolean,
    colors: TrefoilColors,
    fullScreen: Boolean,
    onContentHeight: (Float) -> Unit,
    onFailure: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (LocalInspectionMode.current) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(tr("Mermaid diagram preview", "Mermaid 图表预览"), style = TrefoilType.meta, color = Tf.colors.muted)
        }
        return
    }
    val initialColors = remember(source, fullScreen) { colors }
    val html = remember(source, fullScreen, initialColors) {
        buildMermaidHtml(
            source = source,
            dark = initialColors.isDark,
            colors = initialColors,
            scriptSrc = "/mermaid.min.js",
        )
    }
    val theme = remember(colors) { htmlRenderTheme(colors) }
    val heightCallback by rememberUpdatedState(onContentHeight)
    val failureCallback by rememberUpdatedState(onFailure)
    val holder = remember { arrayOfNulls<HtmlRenderPage>(1) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> holder[0]?.pause()
                Lifecycle.Event.ON_RESUME -> holder[0]?.resume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    key(html, fullScreen) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                val appContext = context.applicationContext
                val assetsMap: Map<String, () -> WebResourceResponse?> = mapOf(
                    "/mermaid.min.js" to {
                        MermaidAssetCache.get(appContext)?.let { bytes ->
                            WebResourceResponse(
                                "application/javascript",
                                "UTF-8",
                                200,
                                "OK",
                                mapOf(
                                    "Cache-Control" to "no-store",
                                    "X-Content-Type-Options" to "nosniff",
                                    "Access-Control-Allow-Origin" to "*",
                                ),
                                ByteArrayInputStream(bytes),
                            )
                        }
                    },
                )
                HtmlRenderPage(
                    context = context,
                    html = html,
                    initialTheme = theme,
                    network = HtmlRenderNetworkAccess.Offline,
                    fullScreen = fullScreen,
                    localAssets = assetsMap,
                ).also { page ->
                    page.onHeight = { heightCallback(it) }
                    page.onFailure = { failureCallback() }
                    holder[0] = page
                }.root
            },
            update = { view -> (view.tag as? HtmlRenderPage)?.applyTheme(theme) },
            onRelease = { view ->
                (view.tag as? HtmlRenderPage)?.release()
                if (holder[0]?.root === view) holder[0] = null
            },
        )
    }
}
