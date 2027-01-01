package com.tajchert.trefoil.ui.htmlrender

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tajchert.trefoil.core.model.HTML_RENDER_MAX_HEIGHT
import com.tajchert.trefoil.core.model.HtmlRenderReference
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.downloads.HtmlRenderFetch
import com.tajchert.trefoil.ui.LocalFileDownloadUi
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.platform.platformScreenWidthDp
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the inline card shows. [Ready] carries the page; its `toString` never prints content. */
internal sealed interface HtmlRenderState {
    data object Loading : HtmlRenderState
    data object Offline : HtmlRenderState
    data object Failed : HtmlRenderState
    data object TooLarge : HtmlRenderState
    data object TooLargeUnforceable : HtmlRenderState
    class Ready(val html: String) : HtmlRenderState {
        override fun toString() = "Ready(content=***)"
    }
}

internal const val HTML_RENDER_PLACEHOLDER_TAG = "html-render-placeholder"
internal const val HTML_RENDER_WEBVIEW_TAG = "html-render-webview"
private const val MAX_NOT_CURRENT_RETRIES = 2

// Desktop keeps recently visited timelines composed. Parked pages must release their renderer.
internal val LocalPreviewVisible = compositionLocalOf { true }

/**
 * Inline thread row for an agent `html_render` page. Reads environment/thread/loader from LocalFileDownloadUi.
 * Fetches only while connected and on the same environment and thread; cached pages render offline.
 */
@Composable
internal fun HtmlRenderCard(reference: HtmlRenderReference, modifier: Modifier = Modifier) {
    val ui = LocalFileDownloadUi.current
    val loader = ui.htmlLoader
    val environment = ui.environmentId
    val thread = ui.threadId
    fun cachedState(): HtmlRenderState? =
        if (loader == null || environment == null || thread == null) null
        else loader.cached(reference, environment, thread)?.let { HtmlRenderState.Ready(it) }
    var state by remember(reference, environment, thread, loader) {
        mutableStateOf(cachedState() ?: if (ui.canDownload && loader != null) HtmlRenderState.Loading else HtmlRenderState.Offline)
    }
    var attempt by remember(reference, environment, thread, loader) { mutableIntStateOf(0) }
    var failedAttempt by remember(reference, environment, thread, loader) { mutableIntStateOf(-1) }
    var allowOversized by remember(reference, environment, thread, loader) { mutableStateOf(false) }
    // A connection blink shorter than a recomposition can make load() answer NotCurrent while canDownload never changed.
    val canDownloadNow by rememberUpdatedState(ui.canDownload)
    var notCurrentRetries by remember(reference, environment, thread, loader) { mutableIntStateOf(0) }
    // Desktop keeps the previous thread composed, but its page must never use the next thread's loader.
    val visible = LocalPreviewVisible.current
    LaunchedEffect(reference, environment, thread, loader, ui.canDownload, attempt, allowOversized, visible) {
        if (!visible) return@LaunchedEffect
        if (loader == null || environment == null || thread == null) return@LaunchedEffect
        val current = state
        if (current is HtmlRenderState.Ready || current is HtmlRenderState.TooLargeUnforceable) return@LaunchedEffect
        if (current is HtmlRenderState.TooLarge && !allowOversized) return@LaunchedEffect
        if (current is HtmlRenderState.Failed && failedAttempt == attempt) return@LaunchedEffect
        if (!ui.canDownload) { state = cachedState() ?: HtmlRenderState.Offline; return@LaunchedEffect }
        state = HtmlRenderState.Loading
        state = when (val result = loader.load(reference, environment, thread, allowOversized = allowOversized)) {
            is HtmlRenderFetch.Ready -> HtmlRenderState.Ready(result.html)
            HtmlRenderFetch.NotCurrent -> {
                // Rerun once or twice (bounded) if the connection is back; otherwise Offline offers Retry.
                if (canDownloadNow && notCurrentRetries < MAX_NOT_CURRENT_RETRIES) { notCurrentRetries++; attempt++ }
                HtmlRenderState.Offline
            }
            HtmlRenderFetch.TooLarge -> HtmlRenderState.TooLarge
            HtmlRenderFetch.TooLargeUnforceable -> HtmlRenderState.TooLargeUnforceable
            HtmlRenderFetch.Failed -> HtmlRenderState.Failed.also { failedAttempt = attempt }
        }
    }
    // Read live per request: current routes/active base, and whether this environment and thread are still current.
    val network = remember(loader, environment, thread) {
        if (loader != null && environment != null && thread != null) loader.networkAccess(environment, thread) else HtmlRenderNetworkAccess.Offline
    }
    val networkKey = if (loader != null && environment != null && thread != null) "$environment\u0000$thread" else "offline"
    val canRetry = ui.canDownload || cachedState() != null
    HtmlRenderCardContent(
        reference = reference,
        state = state,
        modifier = modifier,
        canRetry = canRetry,
        onRetry = {
            state = cachedState() ?: HtmlRenderState.Loading
            attempt++
        },
        network = network,
        networkKey = networkKey,
        onPageFailure = {
            failedAttempt = attempt
            state = HtmlRenderState.Failed
        },
        onForceLoad = {
            allowOversized = true
            state = HtmlRenderState.Loading
            attempt++
        },
    )
}

/**
 * The measured page height, kept across a lazy-list row leaving and re-entering composition so the list does not
 * jump while the page reports its height again. It is remembered per page ([reference]), so it also survives the
 * page loading again after a cache miss. A height is only reused at the screen width it was measured at: the width
 * is saved with it, because inputs of rememberSaveable are not checked when state is restored after a rotation.
 */
@Composable
internal fun rememberHtmlRenderContentHeight(reference: HtmlRenderReference, width: Int = platformScreenWidthDp()): MutableState<Float?> {
    val saved = rememberSaveable(reference) { mutableStateOf<Pair<Int, Float>?>(null) }
    return remember(saved, width) {
        object : MutableState<Float?> {
            override var value: Float?
                get() = saved.value?.takeIf { it.first == width }?.second
                set(height) { saved.value = height?.let { width to it } }
            override fun component1(): Float? = value
            override fun component2(): (Float?) -> Unit = { value = it }
        }
    }
}

/**
 * Stateless card: header with title and full-screen button, then the page or a state message. In
 * LocalInspectionMode (previews, screenshot tests) the Ready state shows a placeholder instead of a WebView.
 */
@Composable
internal fun HtmlRenderCardContent(
    reference: HtmlRenderReference,
    state: HtmlRenderState,
    modifier: Modifier = Modifier,
    canRetry: Boolean = false,
    onRetry: () -> Unit = {},
    network: HtmlRenderNetworkAccess = HtmlRenderNetworkAccess.Offline,
    onPageFailure: () -> Unit = {},
    onForceLoad: (() -> Unit)? = null,
    networkKey: String? = null,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(14.dp)
    val theme = remember(c) { htmlRenderTheme(c) }
    // Saveable so a rotation does not close the full-screen page.
    var fullScreen by rememberSaveable(reference) { mutableStateOf(false) }
    val ready = state as? HtmlRenderState.Ready
    val expandAction: () -> Unit = { if (ready != null) fullScreen = true }
    val expandLabel = tr("Open “${reference.title}” full screen", "全屏打开“${reference.title}”")
    Surface(modifier.fillMaxWidth(), shape = shape, color = c.s1, contentColor = c.text, border = BorderStroke(1.dp, c.line)) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Code, null, Modifier.size(16.dp), tint = c.muted)
                Text(reference.title, Modifier.weight(1f).padding(horizontal = 8.dp), style = TrefoilType.meta, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TfIconButton(Icons.Default.OpenInFull, expandLabel, expandAction, Modifier.size(40.dp), enabled = ready != null,
                    iconSize = 18.dp, tint = if (ready != null) c.muted else c.muted.copy(alpha = .4f))
            }
            HorizontalDivider(color = c.line)
            BoxWithConstraints(Modifier.fillMaxWidth().background(c.bg)) {
                // Measured at the card's own width (a pane or column, not the screen), so a resized pane never reuses a stale height.
                var contentHeight by rememberHtmlRenderContentHeight(reference, maxWidth.value.toInt())
                val width = maxWidth.value.toInt()
                val scope = rememberCoroutineScope()
                // Monotonic JVM clock (no Android-only clock dependency) so :desktop shares this composable.
                val follower = remember(reference) {
                    HtmlRenderHeightFollower({ System.nanoTime() / 1_000_000L }) { delayMs, action ->
                        val job = scope.launch { delay(delayMs); action() }
                        val cancel = { job.cancel() }
                        cancel
                    }
                }
                val fallback = htmlRenderFrameHeight(reference, maxWidth.value)
                when (state) {
                    is HtmlRenderState.Ready -> {
                        val frame = htmlRenderFrameHeight(reference, maxWidth.value, contentHeight)
                        val inline = minOf(frame, HTML_RENDER_MAX_HEIGHT)
                        Box(Modifier.fillMaxWidth().height(inline.dp)) {
                            if (LocalInspectionMode.current) {
                                Box(Modifier.fillMaxSize().semantics { testTag = HTML_RENDER_PLACEHOLDER_TAG }, contentAlignment = Alignment.Center) {
                                    Text(reference.title, style = TrefoilType.meta, color = c.muted)
                                }
                            } else {
                                HtmlRenderWebView(
                                    html = state.html,
                                    attachmentId = reference.attachmentId,
                                    theme = theme,
                                    network = network,
                                    networkKey = networkKey,
                                    fullScreen = false,
                                    onContentHeight = { follower.report(it, width) { height -> contentHeight = height } },
                                    onFailure = onPageFailure,
                                    modifier = Modifier.fillMaxSize().semantics { testTag = HTML_RENDER_WEBVIEW_TAG },
                                )
                            }
                            if (frame > inline) {
                                Box(
                                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(72.dp)
                                        .background(Brush.verticalGradient(listOf(Color.Transparent, c.bg))),
                                    contentAlignment = Alignment.BottomCenter,
                                ) {
                                    TextButton(onClick = expandAction, Modifier.padding(bottom = 4.dp)) {
                                        Text(
                                            tr("Open full screen", "全屏打开"),
                                            style = TrefoilType.meta,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HtmlRenderState.Loading -> Box(Modifier.fillMaxWidth().height(fallback.dp), contentAlignment = Alignment.Center) {
                        Md3MorphingLoadingIndicator(size = 20.dp)
                    }
                    HtmlRenderState.Offline -> StateMessage(tr("Reconnect to load “${reference.title}”", "重新连接以加载“${reference.title}”")) {
                        if (canRetry) TextButton(onClick = onRetry) { Text(tr("Retry", "重试"), style = TrefoilType.meta) }
                    }
                    HtmlRenderState.TooLarge -> StateMessage(tr("“${reference.title}” is too large to preview", "“${reference.title}” 体积过大，默认未预览")) {
                        if (canRetry && onForceLoad != null) {
                            TextButton(onClick = onForceLoad) { Text(tr("Load preview anyway", "仍然加载预览"), style = TrefoilType.meta) }
                        }
                    }
                    HtmlRenderState.TooLargeUnforceable -> StateMessage(tr("“${reference.title}” exceeds the 50 MB preview limit", "“${reference.title}” 超过 50 MB 预览上限，无法加载"))
                    HtmlRenderState.Failed -> StateMessage(tr("Unable to load “${reference.title}”", "无法加载“${reference.title}”")) {
                        if (canRetry) TextButton(onClick = onRetry) { Text(tr("Retry", "重试"), style = TrefoilType.meta) }
                    }
                }
            }
        }
    }
    if (fullScreen && ready != null && LocalPreviewVisible.current) {
        HtmlRenderFullScreen(reference, ready.html, theme, network, networkKey) { fullScreen = false }
    }
}

@Composable
private fun StateMessage(text: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(text, style = TrefoilType.meta, color = Tf.colors.muted, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        action()
    }
}

/** Full-screen page: scrolls and pinch-zooms. Reuses the bytes the card already holds; never refetches. */
@Composable
private fun HtmlRenderFullScreen(
    reference: HtmlRenderReference,
    html: String,
    theme: HtmlRenderTheme,
    network: HtmlRenderNetworkAccess,
    networkKey: String? = null,
    onClose: () -> Unit,
) {
    HtmlDialog(reference.title, onClose) {
        var failed by remember { mutableStateOf(false) }
        when {
            failed -> StateMessage(tr("Unable to load “${reference.title}”", "无法加载“${reference.title}”"))
            LocalInspectionMode.current -> Box(Modifier.fillMaxSize().semantics { testTag = HTML_RENDER_PLACEHOLDER_TAG })
            else -> HtmlRenderWebView(
                html = html,
                attachmentId = reference.attachmentId,
                theme = theme,
                network = network,
                networkKey = networkKey,
                fullScreen = true,
                onContentHeight = {},
                onFailure = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
internal fun HtmlFilePreview(reference: RemoteFileReference, onClose: () -> Unit) {
    val ui = LocalFileDownloadUi.current
    val environment = ui.environmentId ?: return
    val thread = ui.threadId ?: return
    val loader = ui.htmlLoader ?: return
    var attempt by remember { mutableIntStateOf(0) }
    var page by remember(reference, environment, thread, loader, attempt) { mutableStateOf<HtmlRenderFetch?>(null) }
    LaunchedEffect(reference, environment, thread, loader, attempt) {
        page = loader.loadFile(reference, environment, thread)
    }
    HtmlDialog(reference.fileName, onClose) {
        when (val result = page) {
            null -> Md3MorphingLoadingIndicator(size = 20.dp)
            is HtmlRenderFetch.Ready -> HtmlRenderWebView(
                html = result.html,
                attachmentId = reference.identity,
                theme = htmlRenderTheme(Tf.colors),
                network = HtmlRenderNetworkAccess.Offline,
                networkKey = "$environment\u0000$thread",
                fullScreen = true,
                onContentHeight = {},
                onFailure = { page = HtmlRenderFetch.Failed },
                modifier = Modifier.fillMaxSize(),
            )
            HtmlRenderFetch.TooLarge, HtmlRenderFetch.TooLargeUnforceable ->
                StateMessage(tr("File too large to preview. Download it to open.", "文件过大，请下载后打开。"))
            else -> StateMessage(tr("Could not preview this file.", "无法预览这个文件。")) {
                TextButton(onClick = { attempt++ }) { Text(tr("Retry", "重试")) }
            }
        }
    }
}

@Composable
private fun HtmlDialog(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val c = Tf.colors
        Surface(Modifier.fillMaxSize(), color = c.bg, contentColor = c.text) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).background(c.s1).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TfIconButton(Icons.Default.Close, tr("Close", "关闭"), onClose, tint = c.text)
                    Text(title, Modifier.weight(1f).padding(end = 12.dp), style = TrefoilType.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(color = c.line)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { content() }
            }
        }
    }
}
