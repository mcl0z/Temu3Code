/* Artifacts view adapted from T3 Code mobile `PullRequestRouteScreen.tsx` (artifacts section) @ 53262fd9d93 (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.pr

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.PR_ARTIFACT_MARKDOWN_LIMIT
import com.tajchert.trefoil.core.model.PR_ARTIFACT_SOURCE_LIMIT
import com.tajchert.trefoil.core.model.PrArtifact
import com.tajchert.trefoil.core.model.PrArtifactsPage
import com.tajchert.trefoil.core.model.PullRequestBrowseException
import com.tajchert.trefoil.ui.MarkdownContent
import com.tajchert.trefoil.ui.Md3ContainedLoadingIndicator
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.WorkingSpinner
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/*
 * PR artifacts: read-only. Names, authors, markdown and HTML source are repository content and are never logged.
 * HTML artifacts are shown as source text only by default (no un-sandboxed WebView, no script execution), with an
 * optional [onPreviewHtml] callback when the host provides a sandboxed HTML preview viewer.
 * An artifact that carries neither markdown nor HTML opens on the code host.
 */

internal const val PR_ARTIFACTS_FALLBACK_ERROR = "Could not load the artifacts."

internal fun prArtifactsFallbackError(): String =
    l10n(PR_ARTIFACTS_FALLBACK_ERROR, "无法加载产物。")

internal sealed interface PrHtmlSource {
    data object Loading : PrHtmlSource
    data class Loaded(val source: String) : PrHtmlSource
    data class Failed(val message: String) : PrHtmlSource
}

/** One page of artifacts of one pull request, the expanded rows and the HTML sources read so far. [page] is the one shown. */
@Immutable
internal data class PrArtifactsState(
    val supported: Boolean = false,
    val page: Int = 1,
    val items: List<PrArtifact> = emptyList(),
    val hasNextPage: Boolean = false,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val expanded: Set<Int> = emptySet(),
    val html: Map<Int, PrHtmlSource> = emptyMap(),
)

/** `https://host/o/r/pull/N` + `/` + artifact number: where the code host shows an artifact (upstream mobile). */
internal fun artifactUrl(pullRequestUrl: String?, number: Int): String? =
    pullRequestUrl?.trimEnd('/')?.takeIf { isOpenableUrl(it) }?.let { "$it/$number" }

internal fun artifactMeta(item: PrArtifact): String? =
    listOfNotNull(
        item.author?.takeIf { it.isNotBlank() }?.let { l10n("by $it", "由 $it") },
        item.commitSha?.take(7),
    ).joinToString(" · ").takeIf { it.isNotEmpty() }

/** Reads artifact pages through [load] and HTML sources through [loadHtml]; each read runs once and a failure stays on its row or page. */
internal class PrArtifactsLoader(
    private val scope: CoroutineScope,
    supported: Boolean,
    private val load: suspend (page: Int) -> PrArtifactsPage,
    private val loadHtml: suspend (number: Int, updatedAt: String, page: Int) -> String,
) {
    var state by mutableStateOf(PrArtifactsState(supported = supported))
        private set
    private var job: Job? = null
    /** The page last asked for: what [retry] reads again. */
    private var requested = 1
    private val htmlJobs = HashMap<Int, Job>()

    /** Loads the first page once; later calls are no-ops while a page is loaded or loading. */
    fun ensure() {
        if (!state.supported || state.loaded || state.loading) return
        goTo(1)
    }

    /** Reads [page]; the shown page, its rows and its page number stay as they are until the read succeeds. */
    fun goTo(page: Int) {
        if (!state.supported || page < 1) return
        job?.cancel()
        requested = page
        state = state.copy(loading = true, error = null)
        job = scope.launch {
            try {
                val result = load(page)
                htmlJobs.values.forEach { it.cancel() }
                htmlJobs.clear()
                state = state.copy(
                    page = page,
                    items = result.items,
                    hasNextPage = result.hasNextPage,
                    loaded = true,
                    loading = false,
                    expanded = emptySet(),
                    html = emptyMap(),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                state = state.copy(
                    loading = false,
                    error = (failure as? PullRequestBrowseException)?.message ?: prArtifactsFallbackError(),
                )
            }
        }
    }

    fun retry() = goTo(requested)

    /** Opens or closes an expandable row; an HTML row reads its source on first open. */
    fun toggle(item: PrArtifact) {
        if (!item.isExpandable) return
        val opening = item.number !in state.expanded
        state = state.copy(expanded = if (opening) state.expanded + item.number else state.expanded - item.number)
        val updatedAt = item.htmlUpdatedAt ?: return
        if (opening && state.html[item.number] !is PrHtmlSource.Loaded && htmlJobs[item.number]?.isActive != true) {
            state = state.copy(html = state.html + (item.number to PrHtmlSource.Loading))
            val page = state.page
            htmlJobs[item.number] = scope.launch {
                val result = try {
                    PrHtmlSource.Loaded(loadHtml(item.number, updatedAt, page))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    PrHtmlSource.Failed((failure as? PullRequestBrowseException)?.message ?: prArtifactsFallbackError())
                }
                state = state.copy(html = state.html + (item.number to result))
            }
        }
    }

    fun cancel() {
        job?.cancel()
        htmlJobs.values.forEach { it.cancel() }
        htmlJobs.clear()
    }
}

/** The Artifacts tab: cards with an expand chevron (markdown, HTML source) or an open-in-browser action, and Previous/Next paging. */
@Composable
internal fun PullRequestArtifacts(
    state: PrArtifactsState,
    live: Boolean,
    pullRequestUrl: String?,
    onPage: (Int) -> Unit,
    onToggle: (PrArtifact) -> Unit,
    onRetry: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onPreviewHtml: ((title: String, html: String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(c.screenBg),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            state.error != null && !state.loaded -> item(key = "error-initial", contentType = "error") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = c.s1,
                    border = BorderStroke(0.5.dp, c.red.copy(alpha = 0.4f)),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(state.error, style = TrefoilType.preview, color = c.red)
                        if (live) {
                            TextButton(onClick = onRetry) {
                                Text(tr("Retry", "重试"), color = c.accent)
                            }
                        }
                    }
                }
            }
            !state.loaded -> item(key = "loading", contentType = "loading") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = c.s1,
                    border = BorderStroke(0.5.dp, c.line.copy(alpha = 0.6f)),
                ) {
                    if (live) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Md3ContainedLoadingIndicator()
                            Text(
                                tr("Loading artifacts…", "正在加载产物…"),
                                style = TrefoilType.meta,
                                color = c.muted,
                            )
                        }
                    } else {
                        Text(
                            tr("Offline. Reconnect to load artifacts.", "当前离线，重新连接后可加载产物。"),
                            modifier = Modifier.padding(16.dp),
                            style = TrefoilType.meta,
                            color = c.muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            state.items.isEmpty() -> item(key = "empty", contentType = "empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = c.s1,
                    border = BorderStroke(0.5.dp, c.line.copy(alpha = 0.6f)),
                ) {
                    Text(
                        tr("No artifacts on this page.", "当前页暂无产物。"),
                        modifier = Modifier.padding(20.dp),
                        style = TrefoilType.meta,
                        color = c.muted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            else -> {
                item(key = "count-header", contentType = "header") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RollingNumericText(
                            text = if (state.items.size == 1) tr("1 artifact", "1 个产物") else tr("${state.items.size} artifacts", "${state.items.size} 个产物"),
                            style = TrefoilType.meta,
                            color = c.muted,
                        )
                        if (state.loading) {
                            WorkingSpinner(size = 14.dp, color = c.accent)
                        }
                    }
                }
                items(
                    items = state.items,
                    key = { it.number },
                    contentType = { "artifact" },
                ) { item ->
                    ArtifactCard(
                        item = item,
                        expanded = item.number in state.expanded,
                        source = state.html[item.number],
                        pullRequestUrl = pullRequestUrl,
                        onToggle = { onToggle(item) },
                        onOpenUrl = onOpenUrl,
                        onPreviewHtml = onPreviewHtml,
                    )
                }
            }
        }
        if (state.loaded && (state.page > 1 || state.hasNextPage)) {
            item(key = "pager", contentType = "pager") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = c.s1,
                    border = BorderStroke(0.5.dp, c.line.copy(alpha = 0.6f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = { onPage(state.page - 1) },
                            enabled = live && state.page > 1 && !state.loading,
                        ) {
                            Text(
                                tr("Previous", "上一页"),
                                color = if (live && state.page > 1) c.accent else c.muted,
                            )
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            RollingNumericText(
                                text = tr("Page ${state.page}", "第 ${state.page} 页"),
                                style = TrefoilType.meta,
                                color = c.muted,
                            )
                        }
                        TextButton(
                            onClick = { onPage(state.page + 1) },
                            enabled = live && state.hasNextPage && !state.loading,
                        ) {
                            Text(
                                tr("Next", "下一页"),
                                color = if (live && state.hasNextPage) c.accent else c.muted,
                            )
                        }
                    }
                }
            }
        }
        if (state.loaded && state.error != null) {
            item(key = "error-loaded", contentType = "error") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = c.s2,
                    border = BorderStroke(0.5.dp, c.red.copy(alpha = 0.35f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(state.error, Modifier.weight(1f), style = TrefoilType.meta, color = c.red)
                        if (live) {
                            TextButton(onClick = onRetry) {
                                Text(tr("Retry", "重试"), color = c.accent)
                            }
                        }
                    }
                }
            }
        }
        item(key = "bottom-spacer", contentType = "spacer") {
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun ArtifactCard(
    item: PrArtifact,
    expanded: Boolean,
    source: PrHtmlSource?,
    pullRequestUrl: String?,
    onToggle: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onPreviewHtml: ((title: String, html: String) -> Unit)?,
) {
    val c = Tf.colors
    val external = if (item.isExpandable) null else artifactUrl(pullRequestUrl, item.number)
    val action: (() -> Unit)? = when {
        item.isExpandable -> onToggle
        external != null -> ({ onOpenUrl(external) })
        else -> null
    }
    val clickLabel = if (item.isExpandable) {
        if (expanded) tr("Collapse", "收起") else tr("Expand", "展开")
    } else {
        tr("Open on the code host", "在代码托管平台打开")
    }
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = c.s1,
        border = BorderStroke(0.5.dp, c.line.copy(alpha = if (expanded) 0.85f else 0.6f)),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .then(
                        if (action != null) {
                            Modifier.focusRing(shape).handPointer().clickable(
                                role = Role.Button,
                                onClickLabel = clickLabel,
                                onClick = action,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (item.htmlUpdatedAt != null) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(c.accent.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(TfIcons.Code, null, Modifier.size(16.dp), tint = c.accent)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        item.name,
                        style = TrefoilType.rowTitle,
                        color = c.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RollingNumberText(
                            value = item.number,
                            prefix = "#",
                            style = TrefoilType.mono,
                            color = c.muted,
                        )
                        if (item.htmlUpdatedAt != null) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(c.s2)
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    "HTML",
                                    style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                                    color = c.muted,
                                )
                            }
                        }
                        artifactMeta(item)?.let {
                            Text(
                                it,
                                style = TrefoilType.meta,
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                when {
                    item.isExpandable -> Icon(
                        if (expanded) TfIcons.ChevronDown else TfIcons.ChevronRight,
                        null,
                        Modifier.size(18.dp),
                        tint = c.muted,
                    )
                    external != null -> Icon(TfIcons.Link, null, Modifier.size(18.dp), tint = c.muted)
                }
            }
            if (expanded) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        item.markdown != null -> {
                            MarkdownContent(item.markdown!!)
                            if (item.markdownTruncated) {
                                val limitK = PR_ARTIFACT_MARKDOWN_LIMIT / 1000
                                RollingNumericText(
                                    text = tr("Showing the first ${limitK}k characters.", "仅显示前 ${limitK}k 个字符。"),
                                    style = TrefoilType.meta,
                                    color = c.muted,
                                )
                            }
                        }
                        source == null || source is PrHtmlSource.Loading -> Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            WorkingSpinner(size = 16.dp, color = c.accent)
                            Text(tr("Loading HTML source…", "正在加载 HTML 源码…"), style = TrefoilType.meta, color = c.muted)
                        }
                        source is PrHtmlSource.Failed -> Text(source.message, style = TrefoilType.meta, color = c.red)
                        source is PrHtmlSource.Loaded -> {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    tr("HTML source (not rendered)", "HTML 源码（未渲染）"),
                                    style = TrefoilType.meta,
                                    color = c.muted,
                                )
                                if (onPreviewHtml != null) {
                                    Row(
                                        Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(c.accent.copy(alpha = 0.14f))
                                            .focusRing(RoundedCornerShape(10.dp))
                                            .handPointer()
                                            .clickable(
                                                role = Role.Button,
                                                onClickLabel = tr("Preview HTML", "预览 HTML"),
                                            ) { onPreviewHtml(item.name, source.source) }
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(TfIcons.Eye, null, Modifier.size(14.dp), tint = c.accent)
                                        Text(
                                            tr("Preview", "预览"),
                                            style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                                            color = c.accent,
                                        )
                                    }
                                }
                            }
                            Text(
                                source.source.take(PR_ARTIFACT_SOURCE_LIMIT),
                                Modifier
                                    .fillMaxWidth()
                                    .background(c.s2, RoundedCornerShape(10.dp))
                                    .horizontalScroll(rememberScrollState())
                                    .padding(10.dp),
                                style = TrefoilType.mono,
                                color = c.text,
                            )
                            if (source.source.length > PR_ARTIFACT_SOURCE_LIMIT) {
                                val limitK = PR_ARTIFACT_SOURCE_LIMIT / 1000
                                RollingNumericText(
                                    text = tr("Showing the first ${limitK}k characters.", "仅显示前 ${limitK}k 个字符。"),
                                    style = TrefoilType.meta,
                                    color = c.muted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
