/* Pull request list layout adapted from T3 Code mobile `features/pull-requests` (MIT) @ 53262fd9d93.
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.PrBrowseFailure
import com.tajchert.trefoil.core.model.PrInvolvement
import com.tajchert.trefoil.core.model.PrLink
import com.tajchert.trefoil.core.model.PrListEntry
import com.tajchert.trefoil.core.model.PrListState
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.ui.LocalFixedClock
import com.tajchert.trefoil.ui.Md3ContainedLoadingIndicator
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfChip
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.WorkingSpinner
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import com.tajchert.trefoil.ui.platform.collectAsPlatformState
import com.tajchert.trefoil.ui.tr

/**
 * The pull request list of the connected machine, as a full-screen dialog with two screens: the searchable list and one
 * pull request's panel (the same panel a thread's link opens). Reads only; opening a pull request or pasting its link
 * never writes anything.
 */

/**
 * The few [ClientState] fields a pull request panel opened from the list reads (machine, connection, write and pull
 * request capabilities), so the list host recomposes when they change, not on every streamed frame of the open thread.
 */
internal fun pullRequestPaneClient(state: ClientState) = ClientState(
    environment = state.environment,
    connection = state.connection,
    canWrite = state.canWrite,
    pullRequestsSupported = state.pullRequestsSupported,
    pullRequestChecksSupported = state.pullRequestChecksSupported,
    canWriteSourceControl = state.canWriteSourceControl,
)

@Composable
internal fun PullRequestListHost(
    controller: PullRequestListController,
    projects: List<Project>,
    connected: Boolean,
    /** What the opened pull request's panel reads, from [pullRequestPaneClient]. */
    paneClient: ClientState,
    ui: PullRequestUi,
    onClose: () -> Unit,
) {
    // Not closed on dispose: a rotation recreates this host, and the coordinator keeps the controller until the user closes it.
    LaunchedEffect(controller) { controller.start() }
    val list by controller.state.collectAsPlatformState()
    val opened = list.opened
    Dialog(
        onDismissRequest = { if (opened != null) controller.closeOpened() else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = Tf.colors.screenBg, contentColor = Tf.colors.text) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                if (opened == null) {
                    PullRequestListScreen(
                        list = list,
                        projects = projects,
                        connected = connected,
                        onClose = onClose,
                        onRefresh = controller::refresh,
                        onSearch = controller::setSearch,
                        onState = controller::setState,
                        onInvolvement = controller::setInvolvement,
                        onProject = controller::setProject,
                        onOpen = controller::open,
                        onOpenLink = controller::openPastedLink,
                        onLoadMore = controller::loadMore,
                        onRetryMore = controller::retryMore,
                    )
                } else {
                    PullRequestPanel(
                        paneClient,
                        ui,
                        onClose = controller::closeOpened,
                        Modifier.weight(1f),
                        links = listOf(opened),
                        saveKey = opened.key,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ColumnScope.PullRequestListScreen(
    list: PrListUiState,
    projects: List<Project>,
    connected: Boolean,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onSearch: (String) -> Unit,
    onState: (PrListState) -> Unit,
    onInvolvement: (PrInvolvement) -> Unit,
    onProject: (String?) -> Unit,
    onOpen: (PrListEntry) -> Unit,
    onOpenLink: () -> Unit,
    onLoadMore: () -> Unit,
    onRetryMore: () -> Unit,
) {
    val c = Tf.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).background(c.s1).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TfIconButton(
            TfIcons.Close,
            tr("Close pull requests", "关闭拉取请求列表"),
            onClose,
            tint = c.text,
            tooltip = tr("Close", "关闭"),
        )
        Row(
            Modifier.weight(1f).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                tr("Pull requests", "拉取请求"),
                style = TrefoilType.rowTitle,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (list.loaded && list.entries.isNotEmpty()) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.s2)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    RollingNumberText(
                        value = list.entries.size,
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                }
            }
        }
        TfIconButton(
            TfIcons.Refresh,
            tr("Refresh pull requests", "刷新拉取请求"),
            onRefresh,
            enabled = connected,
            tint = c.text,
            tooltip = tr("Refresh", "刷新"),
        )
    }
    HorizontalDivider(color = c.line.copy(alpha = 0.7f))
    if (!connected) Notice(
        tr("Offline. Reconnect to see pull requests.", "当前离线，重新连接后可查看拉取请求。"),
        Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp),
    )
    SearchField(list.text, onSearch)
    FilterRows(list, projects, onState, onInvolvement, onProject)
    val link = list.pastedLink
    if (link != null) {
        OpenLinkRow(link, list.openingLink, connected, onOpenLink)
        list.linkError?.let {
            Text(
                it,
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = TrefoilType.meta,
                color = c.red,
            )
        }
    }
    val failure = list.failure
    when {
        failure != null && list.entries.isEmpty() -> FailureBody(
            list.failureMessage ?: PullRequestListController.failureText(failure),
            failure,
            connected,
            onRefresh,
            // Why no host answered, when the server said.
            notes = list.providers.mapNotNull(::providerNote) + list.errors.map { "${it.projectTitle}: ${it.message.take(160)}" },
        )
        !list.loaded && list.entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Md3ContainedLoadingIndicator()
                Text(tr("Loading pull requests…", "正在加载拉取请求…"), style = TrefoilType.meta, color = c.muted)
            }
        }
        list.loaded && list.entries.isEmpty() && list.errors.isEmpty() -> EmptyBody(list)
        else -> RowsList(list, onOpen, onLoadMore, onRetryMore, failure, connected, onRefresh)
    }
}

@Composable
private fun RowsList(
    list: PrListUiState,
    onOpen: (PrListEntry) -> Unit,
    onLoadMore: () -> Unit,
    onRetryMore: () -> Unit,
    failure: PrBrowseFailure?,
    connected: Boolean,
    onRefresh: () -> Unit,
) {
    val c = Tf.colors
    val fixedClock = LocalFixedClock.current
    val minuteClock = remember(fixedClock) { mutableLongStateOf(fixedClock ?: System.currentTimeMillis()) }
    PlatformForegroundEffect(fixedClock) {
        if (fixedClock != null) {
            minuteClock.longValue = fixedClock
            return@PlatformForegroundEffect
        }
        while (coroutineContext.isActive) {
            val current = System.currentTimeMillis()
            minuteClock.longValue = current
            delay((60_000L - Math.floorMod(current, 60_000L)).coerceAtLeast(1L))
        }
    }
    val now = fixedClock ?: minuteClock.longValue
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (failure != null) item(key = "failure", contentType = "failure") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = c.s1,
                border = BorderStroke(0.5.dp, c.red.copy(alpha = 0.35f)),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        list.failureMessage ?: PullRequestListController.failureText(failure),
                        Modifier.weight(1f),
                        style = TrefoilType.meta,
                        color = c.red,
                    )
                    if (failure != PrBrowseFailure.Offline && failure != PrBrowseFailure.NotSupported) {
                        TextButton(onClick = onRefresh, enabled = connected) {
                            Text(tr("Retry", "重试"), color = c.accent)
                        }
                    }
                }
            }
        }
        if (list.loading) item(key = "loading", contentType = "loading") { LoadingRow() }
        // One project failing never hides the others' rows.
        items(list.errors, key = { "error-" + it.projectId }, contentType = { "error" }) { error ->
            Notice("${error.projectTitle}: ${error.message.take(160)}")
        }
        items(list.entries, key = { it.key.toString() }, contentType = { "pr-entry" }) { entry ->
            EntryRow(entry, now, onClick = { onOpen(entry) })
        }
        if (list.truncated) item(key = "truncated", contentType = "notice") {
            Notice(
                tr(
                    "Only the most recent pull requests are listed. Search to narrow them.",
                    "仅列出最近的拉取请求，请使用搜索缩小范围。",
                ),
            )
        }
        if (list.loadingMore) item(key = "loading-more", contentType = "loading") { LoadingRow() }
        list.moreFailure?.let { message ->
            item(key = "more-failure", contentType = "failure") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = c.s1,
                    border = BorderStroke(0.5.dp, c.red.copy(alpha = 0.35f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(message, Modifier.weight(1f), style = TrefoilType.meta, color = c.red)
                        TextButton(onClick = onRetryMore, enabled = connected) {
                            Text(tr("Retry", "重试"), color = c.accent)
                        }
                    }
                }
            }
        }
        if (list.canLoadMore) item(key = "load-more", contentType = "load-more") {
            TextButton(
                onClick = onLoadMore,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                enabled = connected,
            ) {
                Text(tr("Load more", "加载更多"), color = c.accent)
            }
        }
    }
}

@Composable
private fun EntryRow(entry: PrListEntry, nowMillis: Long, onClick: () -> Unit) {
    val c = Tf.colors
    val display = prDisplayState(entry.state, entry.isDraft)
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = c.s1,
        border = BorderStroke(0.5.dp, c.line.copy(alpha = 0.55f)),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .focusRing(shape)
                .handPointer()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                entry.title,
                style = TrefoilType.rowTitle,
                color = c.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatePill(display)
                Text(
                    "#${entry.key.number}",
                    style = TrefoilType.mono.copy(fontFeatureSettings = "tnum"),
                    color = c.muted,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    entry.key.repository,
                    Modifier.weight(1f, fill = false),
                    style = TrefoilType.meta,
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tone = checksTone(entry.checksState, null)
                if (tone != PrChecksTone.None) ChecksDot(tone)
                val updatedAtMillis = remember(entry.updatedAt) {
                    runCatching { java.time.Instant.parse(entry.updatedAt).toEpochMilli() }.getOrNull()
                }
                val age = remember(updatedAtMillis, nowMillis) { updatedAtMillis?.let { agoLabel(it, nowMillis) } }
                val meta = listOfNotNull(
                    entry.author?.login,
                    age,
                    entry.reviewDecision?.let { reviewDecisionLabel(it) },
                    tr("Review requested", "请求审查").takeIf { entry.viewerReviewRequested },
                ).joinToString(" · ")
                Text(
                    meta,
                    style = TrefoilType.meta,
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** "5 min ago" for an ISO timestamp; null when it cannot be read. */
internal fun listAgeLabel(updatedAt: String, nowMillis: Long): String? =
    runCatching { java.time.Instant.parse(updatedAt).toEpochMilli() }.getOrNull()?.let { agoLabel(it, nowMillis) }

@Composable
private fun OpenLinkRow(link: PrLink, opening: Boolean, connected: Boolean, onOpen: () -> Unit) {
    val c = Tf.colors
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = shape,
        color = c.s2,
        border = BorderStroke(0.5.dp, c.accent.copy(alpha = 0.4f)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .focusRing(shape)
                .handPointer(connected && !opening)
                .clickable(enabled = connected && !opening, onClick = onOpen)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(TfIcons.Link, null, Modifier.size(20.dp), tint = c.accent)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        tr("Open pull request", "打开拉取请求"),
                        style = TrefoilType.preview,
                        color = c.text,
                        maxLines = 1,
                    )
                    RollingNumberText(
                        value = link.number,
                        prefix = "#",
                        style = TrefoilType.mono,
                        color = c.accent,
                    )
                    Text(
                        link.repository,
                        Modifier.weight(1f, fill = false),
                        style = TrefoilType.preview,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // The host on its own line, so a look-alike link shows where it really points.
                Text(
                    link.host,
                    style = TrefoilType.meta,
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (opening) WorkingSpinner(size = 16.dp, color = c.accent)
        }
    }
}

@Composable
private fun FilterRows(
    list: PrListUiState,
    projects: List<Project>,
    onState: (PrListState) -> Unit,
    onInvolvement: (PrInvolvement) -> Unit,
    onProject: (String?) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PrListState.entries.forEach { s ->
            TfChip(prListStateLabelTr(s), onClick = { onState(s) }, selected = list.query.state == s, dense = true)
        }
        Box(
            Modifier
                .size(1.dp, 20.dp)
                .background(Tf.colors.line)
                .align(Alignment.CenterVertically),
        )
        PrInvolvement.entries.forEach { i ->
            TfChip(prInvolvementLabelTr(i), onClick = { onInvolvement(i) }, selected = list.query.involvement == i, dense = true)
        }
    }
    val titled = projects.filter { !it.isScratch }
    if (titled.size > 1) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TfChip(
                tr("All projects", "全部项目"),
                onClick = { onProject(null) },
                selected = list.query.projectId == null,
                dense = true,
            )
            titled.forEach { p ->
                TfChip(p.title, onClick = { onProject(p.id) }, selected = list.query.projectId == p.id, dense = true)
            }
        }
    }
}

@Composable
private fun prListStateLabelTr(state: PrListState): String = when (state) {
    PrListState.Open -> tr("Open", "开放")
    PrListState.Closed -> tr("Closed", "已关闭")
    PrListState.Merged -> tr("Merged", "已合并")
    PrListState.All -> tr("All", "全部")
}

@Composable
private fun prInvolvementLabelTr(involvement: PrInvolvement): String = when (involvement) {
    PrInvolvement.All -> tr("Everyone", "所有人")
    PrInvolvement.Reviewing -> tr("Reviewing", "待我审查")
    PrInvolvement.Authored -> tr("Mine", "我创建的")
}

internal fun PrListState.label(): String = when (this) {
    PrListState.Open -> l10n("Open", "开放")
    PrListState.Closed -> l10n("Closed", "已关闭")
    PrListState.Merged -> l10n("Merged", "已合并")
    PrListState.All -> l10n("All", "全部")
}

internal fun PrInvolvement.label(): String = when (this) {
    PrInvolvement.All -> l10n("Everyone", "所有人")
    PrInvolvement.Reviewing -> l10n("Reviewing", "待我审查")
    PrInvolvement.Authored -> l10n("Mine", "我创建的")
}

@Composable
private fun SearchField(text: String, onText: (String) -> Unit) {
    val c = Tf.colors
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(22.dp),
        color = c.s2,
        border = BorderStroke(0.5.dp, c.line.copy(alpha = 0.6f)),
    ) {
        Row(
            Modifier.fillMaxWidth().height(44.dp).padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(TfIcons.Search, null, Modifier.size(18.dp), tint = c.muted)
            Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                BasicTextField(
                    text,
                    onText,
                    Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = TrefoilType.preview.copy(color = c.text, fontSize = 15.sp),
                    cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    decorationBox = { inner ->
                        if (text.isEmpty()) {
                            Text(
                                tr("Search or paste a pull request link", "搜索或粘贴拉取请求链接"),
                                style = TrefoilType.preview.copy(fontSize = 15.sp),
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    },
                )
            }
            if (text.isNotEmpty()) {
                TfIconButton(
                    TfIcons.Close,
                    tr("Clear search", "清空搜索"),
                    { onText("") },
                    iconSize = 18.dp,
                    tint = c.muted,
                    tooltip = tr("Clear", "清空"),
                )
            }
        }
    }
}

@Composable
private fun FailureBody(
    message: String,
    failure: PrBrowseFailure,
    connected: Boolean,
    onRetry: () -> Unit,
    notes: List<String>,
) {
    val c = Tf.colors
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, style = TrefoilType.preview, color = c.muted, textAlign = TextAlign.Center)
        notes.take(8).forEach {
            Text(it, Modifier.padding(top = 8.dp), style = TrefoilType.meta, color = c.muted, textAlign = TextAlign.Center)
        }
        if (failure != PrBrowseFailure.Offline && failure != PrBrowseFailure.NotSupported && failure != PrBrowseFailure.NoProject) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onRetry, enabled = connected) {
                Text(tr("Retry", "重试"), color = c.accent)
            }
        }
    }
}

@Composable
private fun EmptyBody(list: PrListUiState) {
    val searching = list.query.search.isNotBlank()
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
            if (searching) tr("No pull requests match.", "没有匹配的拉取请求。") else tr("No pull requests here.", "这里暂无拉取请求。"),
            style = TrefoilType.preview,
            color = Tf.colors.muted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LoadingRow() {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        WorkingSpinner(size = 16.dp, color = Tf.colors.accent)
        Text(tr("Loading…", "正在加载…"), style = TrefoilType.meta, color = Tf.colors.muted)
    }
}

@Composable
private fun Notice(text: String, modifier: Modifier = Modifier) {
    val c = Tf.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = c.amberSoft,
        border = BorderStroke(0.5.dp, c.amber.copy(alpha = 0.28f)),
    ) {
        Text(
            text,
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            style = TrefoilType.meta,
            color = c.text,
        )
    }
}
