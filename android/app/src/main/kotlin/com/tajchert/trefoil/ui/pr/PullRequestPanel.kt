package com.tajchert.trefoil.ui.pr

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.ui.platform.collectAsPlatformState
import com.tajchert.trefoil.ui.LocalFixedClock
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.PrAction
import com.tajchert.trefoil.core.model.PrArtifact
import com.tajchert.trefoil.core.model.PrArtifactsPage
import com.tajchert.trefoil.core.model.PrCheck
import com.tajchert.trefoil.core.model.PrCheckStatus
import com.tajchert.trefoil.core.model.PrDiffPage
import com.tajchert.trefoil.core.model.PrFilesViewed
import com.tajchert.trefoil.core.model.PrMergeMethod
import com.tajchert.trefoil.core.model.PrMergeability
import com.tajchert.trefoil.core.model.PrPanelState
import com.tajchert.trefoil.core.model.PullRequestKey
import com.tajchert.trefoil.core.model.ThreadPullRequest
import com.tajchert.trefoil.ui.Md3ContainedLoadingIndicator
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.StatusDot
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfChip
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.WorkingSpinner
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/*
 * Pull request panel of the selected thread: Overview, Checks, Files and Actions. It paints the thread link's snapshot first, then the
 * server's detail, and revalidates through the session. Pull request titles, branches, check text and diffs are repository content:
 * never log them. Every mutation is sent once and never resent; an unknown outcome is shown, not retried.
 */

/** What the app gives the pull request panel and header chip: the session's reads and mutations, by pull request. */
@Immutable
class PullRequestUi(
    /** `TrefoilClient.prPanel`: the panel state of one pull request. Collecting it keeps the refresh stream open. */
    val panel: (PullRequestKey) -> StateFlow<PrPanelState> = { MutableStateFlow(PrPanelState()) },
    /** `TrefoilClient.refreshPullRequest`: prefetch / revalidate; a no-op when not live. */
    val refresh: suspend (PullRequestKey) -> Unit = {},
    val loadDiff: suspend (PullRequestKey, String?) -> PrDiffPage = { _, _ -> error("Pull request diffs are unavailable") },
    /** Fire-and-forget: the session sends it on a scope that outlives the panel; a second call for a busy [PullRequestKey] is dropped. */
    val runAction: (PullRequestKey, PrAction, PrMergeMethod?) -> Unit = { _, _, _ -> },
    val comment: (PullRequestKey, String) -> Unit = { _, _ -> },
    /** Pull requests with a send in flight (disables every action for them, also after the panel is reopened). */
    val busy: StateFlow<Set<PullRequestKey>> = MutableStateFlow(emptySet()),
    /** The last refusal before sending, per pull request. */
    val errors: StateFlow<Map<PullRequestKey, String>> = MutableStateFlow(emptyMap()),
    val dismissError: (PullRequestKey) -> Unit = {},
    /** `pullRequests.filesViewed`; used only when the detail reports `capabilities.viewedFiles`. */
    val loadFilesViewed: suspend (PullRequestKey) -> PrFilesViewed = { PrFilesViewed(emptySet()) },
    /** `pullRequests.setFilesViewed` for one file, sent once. */
    val setFileViewed: suspend (PullRequestKey, String, Boolean) -> Unit = { _, _, _ -> },
    /** Device-local preference: hide viewed files when `capabilities.viewedFiles` is present. */
    val hideViewed: StateFlow<Boolean> = MutableStateFlow(false),
    val onHideViewedChange: (Boolean) -> Unit = {},
    /** `pullRequests.artifacts`: one page (from 1); used only when the detail reports `capabilities.artifacts`. */
    val loadArtifacts: suspend (PullRequestKey, Int, String?) -> PrArtifactsPage = { _, _, _ -> error("Pull request artifacts are unavailable") },
    /** The HTML source of one artifact (`pullRequests.artifacts {html}`): number, `htmlUpdatedAt`, its page and the head SHA. */
    val loadHtmlArtifact: suspend (PullRequestKey, Int, String, Int, String?) -> String = { _, _, _, _, _ -> error("Pull request artifacts are unavailable") },
    /** Optional HTML preview entry point for an artifact (title, raw HTML source). When null, artifacts stay read-only source view. */
    val onPreviewHtml: ((title: String, html: String) -> Unit)? = null,
    /** Unsent comments; the app passes the ViewModel's so they outlive the panel. */
    val commentDrafts: PullRequestCommentDrafts = PullRequestCommentDrafts(),
)

/** Sections of the panel, saved by name. */
internal enum class PrSection {
    Overview, Checks, Files, Artifacts, Actions;
    val label: String get() = when (this) {
        Overview -> l10n("Overview", "概览")
        Checks -> l10n("Checks", "检查项")
        Files -> l10n("Files", "文件")
        Artifacts -> l10n("Artifacts", "产物")
        Actions -> l10n("Actions", "操作")
    }
}

/** The saved section is shared by every link, so a pull request without artifacts shows its overview instead of that tab. */
internal fun shownSection(saved: String, artifactsSupported: Boolean): PrSection =
    PrSection.entries.firstOrNull { it.name == saved && (it != PrSection.Artifacts || artifactsSupported) } ?: PrSection.Overview

/** Everything the stateless panel needs besides the link and the panel state. */
@Immutable
internal data class PrPanelEnv(
    val live: Boolean,
    val nowMillis: Long,
    val actions: PrActionsModel,
    val files: PrFilesState,
    val viewed: PrViewedState = PrViewedState(),
    val hideViewed: Boolean = false,
    /** The session may send viewed marks; otherwise the list is read-only. */
    val canMarkViewed: Boolean = true,
    val viewedListOpen: Boolean = false,
    val artifacts: PrArtifactsState = PrArtifactsState(),
    val checksSupported: Boolean = true,
    val localError: String? = null,
    val busy: Boolean = false,
)

/**
 * Stateful panel for [state]'s selected thread: one pull request at a time, with a small switcher when the thread links several.
 * [onClose] adds a close button (the sheet); null where the side panel has its own.
 */
@Composable
internal fun PullRequestPanel(
    state: ClientState,
    ui: PullRequestUi,
    onClose: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** Defaults to the selected thread's links; the pull request list passes the one it opened. */
    links: List<ThreadPullRequest> = state.threadPullRequests,
    saveKey: Any? = state.selectedThreadId,
) {
    if (links.isEmpty()) { EmptyPanel(modifier); return }
    var selected by rememberSaveable(saveKey) { mutableStateOf(0) }
    val link = links[selected.coerceIn(0, links.lastIndex)]
    val key = link.key
    val environmentId = state.environment?.id
    val flow = remember(ui, environmentId, key) { ui.panel(key) }
    val panel by flow.collectAsPlatformState()
    val live = state.connection == ConnectionStatus.Connected
    // `ui.panel(key)` already reads when live and unwatched, so only a reconnect (not live -> live) revalidates here; the session
    // ignores it while not live.
    val wasLive = remember(ui, environmentId, key) { booleanArrayOf(live) }

    val scope = rememberCoroutineScope()
    val loadDiff = rememberUpdatedState(ui.loadDiff)
    // A new head commit is a new diff: the loaded pages go away with the loader.
    val headSha = panel.detail?.headSha
    val loader = remember(environmentId, key, headSha) { PrFilesLoader(scope) { cursor -> loadDiff.value(key, cursor) } }
    DisposableEffect(loader) { onDispose { loader.cancel() } }
    // After an offline gap the head may have moved while the refreshed detail is still in flight (or failed): the loaded diff pages are
    // then checked against a fresh page one before the next page is appended.
    LaunchedEffect(loader, key, live) {
        if (shouldRefreshOnLive(wasLive[0], live)) {
            loader.markStale()
            try {
                ui.refresh(key)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Panel error state reports refresh failures.
            }
        }
        wasLive[0] = live
    }
    // Viewed marks are the host's state: only a detail that reports `capabilities.viewedFiles` gets them, and a new head starts over.
    val viewedSupported = panel.detail?.viewedFilesStore != null
    val loadViewed = rememberUpdatedState(ui.loadFilesViewed)
    val setViewed = rememberUpdatedState(ui.setFileViewed)
    val viewedLoader = remember(environmentId, key, headSha, viewedSupported) {
        PrViewedLoader(scope, viewedSupported, { loadViewed.value(key) }, { path, viewed -> setViewed.value(key, path, viewed) })
    }
    DisposableEffect(viewedLoader) { onDispose { viewedLoader.cancel() } }
    // Artifacts are the host's, read only for a detail that reports `capabilities.artifacts`; a new head starts over.
    val artifactsSupported = panel.detail?.artifactsSupported == true
    val loadArtifacts = rememberUpdatedState(ui.loadArtifacts)
    val loadHtmlArtifact = rememberUpdatedState(ui.loadHtmlArtifact)
    val artifactsLoader = remember(environmentId, key, headSha, artifactsSupported) {
        PrArtifactsLoader(
            scope, artifactsSupported, { page -> loadArtifacts.value(key, page, headSha) },
            { number, updatedAt, page -> loadHtmlArtifact.value(key, number, updatedAt, page, headSha) },
        )
    }
    DisposableEffect(artifactsLoader) { onDispose { artifactsLoader.cancel() } }
    val hideViewedPref by ui.hideViewed.collectAsPlatformState()
    val hideViewed = viewedSupported && hideViewedPref
    var section by rememberSaveable { mutableStateOf(PrSection.Overview.name) }
    val current = shownSection(section, artifactsSupported)
    val wantsFiles = current == PrSection.Files && panel.detail?.canViewDiff == true
    val wantsArtifacts = current == PrSection.Artifacts && artifactsSupported
    LaunchedEffect(loader, wantsFiles, live) { if (wantsFiles && live) loader.ensure() }
    LaunchedEffect(viewedLoader, wantsFiles, live) { if (wantsFiles && live) viewedLoader.ensure() }
    LaunchedEffect(artifactsLoader, wantsArtifacts, live) { if (wantsArtifacts && live) artifactsLoader.ensure() }
    // Another client may have changed the marks while offline: a reconnect reads them again immediately on Files,
    // or defers until the reader switches back to Files.
    val viewedWasLive = remember(viewedLoader) { booleanArrayOf(live) }
    var pendingReconnectRefresh by remember(viewedLoader) { mutableStateOf(false) }
    LaunchedEffect(viewedLoader, live, wantsFiles) {
        val reconnected = shouldRefreshOnLive(viewedWasLive[0], live)
        viewedWasLive[0] = live
        if (reconnected) {
            if (wantsFiles) {
                pendingReconnectRefresh = false
                viewedLoader.refresh()
            } else {
                pendingReconnectRefresh = true
            }
        } else if (wantsFiles && live && pendingReconnectRefresh) {
            pendingReconnectRefresh = false
            viewedLoader.refresh()
        }
    }

    val busyKeys by ui.busy.collectAsPlatformState()
    val errors by ui.errors.collectAsPlatformState()
    // A refusal is shown while this pull request's panel is open; leaving the panel clears it (a send in flight is not affected).
    DisposableEffect(ui, key) { onDispose { ui.dismissError(key) } }
    val commentDraft = remember(ui, environmentId, key) { ui.commentDrafts.of(environmentId, key) }
    val handlers = remember(ui, key) {
        PrActionHandlers(onRun = { action, method -> ui.runAction(key, action, method) }, onComment = { body -> ui.comment(key, body) })
    }
    val fixedClock = LocalFixedClock.current
    val nowMillis = remember(panel.lastUpdatedMillis, live) { fixedClock ?: System.currentTimeMillis() }
    val actionsModel = remember(
        panel,
        key.number,
        state.connection,
        state.pullRequestsSupported,
        state.canWrite,
        state.canWriteSourceControl,
    ) { prActionsModel(panel, state, key.number) }
    val env = PrPanelEnv(
        live = live, nowMillis = nowMillis, actions = actionsModel, files = loader.state, viewed = viewedLoader.state, hideViewed = hideViewed, canMarkViewed = canMarkViewedFiles(state),
        artifacts = artifactsLoader.state, checksSupported = state.pullRequestChecksSupported, localError = errors[key], busy = key in busyKeys,
    )
    val onRefresh: (() -> Unit)? = remember(ui, key, scope, live) {
        if (live) ({ scope.launch { runCatching { ui.refresh(key) } }; Unit }) else null
    }
    PullRequestPanelContent(
        link = link, panel = panel, env = env, section = current, onSection = { section = it.name }, handlers = handlers,
        onLoadMore = loader::loadMore, onRetryFiles = loader::retry, onToggleViewed = viewedLoader::toggle, onHideViewedChange = ui.onHideViewedChange,
        onArtifactsPage = artifactsLoader::goTo, onToggleArtifact = artifactsLoader::toggle, onRetryArtifacts = artifactsLoader::retry,
        onPreviewHtml = ui.onPreviewHtml, others = links, selectedIndex = selected.coerceIn(0, links.lastIndex),
        onSelectLink = { selected = it }, onClose = onClose, modifier = modifier, onRefresh = onRefresh, commentDraft = commentDraft,
    )
}

@Composable
private fun EmptyPanel(modifier: Modifier) {
    val c = Tf.colors
    Box(modifier.fillMaxSize().background(c.screenBg), contentAlignment = Alignment.Center) {
        Text(tr("This thread has no pull request.", "当前对话没有关联的拉取请求。"), style = TrefoilType.preview, color = c.muted, modifier = Modifier.padding(24.dp), textAlign = TextAlign.Center)
    }
}

/** Phone and narrow windows: the panel as an adaptive sheet (bottom sheet, or a dialog from 600dp). */
@Composable
internal fun PullRequestSheet(state: ClientState, ui: PullRequestUi, dismiss: () -> Unit) {
    val paneClient = remember(
        state.environment,
        state.connection,
        state.canWrite,
        state.pullRequestsSupported,
        state.pullRequestChecksSupported,
        state.canWriteSourceControl,
    ) { pullRequestPaneClient(state) }
    val links = state.threadPullRequests
    val saveKey = state.selectedThreadId
    TfAdaptiveSheet(onDismiss = dismiss, dialogMaxWidth = PR_SHEET_DIALOG_WIDTH, dialogMaxHeight = PR_SHEET_DIALOG_HEIGHT, insetContent = false) {
        PullRequestPanel(
            paneClient,
            ui,
            onClose = dismiss,
            modifier = Modifier.fillMaxHeight(PR_SHEET_FRACTION),
            links = links,
            saveKey = saveKey,
        )
    }
}

private val PR_SHEET_DIALOG_WIDTH = 640.dp
private val PR_SHEET_DIALOG_HEIGHT = 720.dp
private const val PR_SHEET_FRACTION = 0.92f

/**
 * Stateless panel: header, section tabs and the open section. The unavailable state replaces the body. Separate from the sheet chrome so
 * screenshots and tests render it directly.
 */
@Composable
internal fun PullRequestPanelContent(
    link: ThreadPullRequest?, panel: PrPanelState, env: PrPanelEnv, section: PrSection, onSection: (PrSection) -> Unit,
    handlers: PrActionHandlers, onLoadMore: () -> Unit, onRetryFiles: () -> Unit, modifier: Modifier = Modifier,
    onToggleViewed: (String) -> Unit = {}, onHideViewedChange: (Boolean) -> Unit = {},
    onArtifactsPage: (Int) -> Unit = {}, onToggleArtifact: (PrArtifact) -> Unit = {}, onRetryArtifacts: () -> Unit = {},
    onPreviewHtml: ((title: String, html: String) -> Unit)? = null,
    others: List<ThreadPullRequest> = emptyList(), selectedIndex: Int = 0, onSelectLink: (Int) -> Unit = {}, onClose: (() -> Unit)? = null,
    onOpenUrl: (String) -> Unit = {},
    onRefresh: (() -> Unit)? = null,
    commentDraft: PrCommentDraft? = null,
) {
    val c = Tf.colors
    val uriHandler = LocalUriHandler.current
    val open: (String) -> Unit = remember(uriHandler, onOpenUrl) {
        { url -> if (isOpenableUrl(url)) { runCatching { uriHandler.openUri(url) }; onOpenUrl(url) } }
    }
    val overview = prOverview(link, panel)
    val url = panel.detail?.url ?: link?.url
    var wrap by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().background(c.screenBg)) {
        Header(link?.key?.number, overview, url, onClose, onRefresh = onRefresh, refreshing = panel.refreshing) { url?.let(open) }
        if (others.size > 1) LinkSwitcher(others, selectedIndex, onSelectLink)
        val unavailable = panel.unavailableReason
        if (unavailable != null) {
            UnavailableBody(unavailable, Modifier.weight(1f))
        } else if (overview == null) {
            LoadingOrError(panel, env, Modifier.weight(1f), onRetry = onRefresh)
        } else {
            SectionTabs(section, onSection, panel, env)
            HorizontalDivider(color = c.line)
            Notices(panel, env, onRetry = onRefresh)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (section) {
                    PrSection.Overview -> OverviewSection(overview, panel, env, open, onSection)
                    PrSection.Checks -> ChecksSection(panel, env, open)
                    PrSection.Files -> PullRequestFiles(
                        files = env.files, live = env.live, available = panel.detail?.canViewDiff == true, wrap = wrap, onWrapChange = { wrap = it },
                        onLoadMore = onLoadMore, onRetry = onRetryFiles,
                        viewed = env.viewed, hideViewed = env.hideViewed, canMarkViewed = env.canMarkViewed, onHideViewedChange = onHideViewedChange, onToggleViewed = onToggleViewed,
                        initialViewedListOpen = env.viewedListOpen,
                        prKey = link?.key, headSha = panel.detail?.headSha,
                        showOfflineBanner = lastUpdatedLabel(panel, env.live, env.nowMillis) == null,
                    )
                    PrSection.Artifacts -> PullRequestArtifacts(
                        state = env.artifacts,
                        live = env.live,
                        pullRequestUrl = panel.detail?.url ?: link?.url,
                        onPage = onArtifactsPage,
                        onToggle = onToggleArtifact,
                        onRetry = onRetryArtifacts,
                        onOpenUrl = open,
                        onPreviewHtml = onPreviewHtml,
                    )
                    PrSection.Actions -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        PullRequestActionsSection(env.actions, panel.pendingAction, env.localError, env.busy, handlers, prKey = link?.key, draft = commentDraft)
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(
    number: Int?,
    overview: PrOverview?,
    url: String?,
    onClose: (() -> Unit)?,
    onRefresh: (() -> Unit)? = null,
    refreshing: Boolean = false,
    onOpen: () -> Unit,
) {
    val c = Tf.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(overview?.title ?: number?.let { tr("Pull request #$it", "拉取请求 #$it") } ?: tr("Pull request", "拉取请求"), style = TrefoilType.rowTitle, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (overview != null && number != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatePill(overview.state)
                    RollingNumberText(value = number, prefix = "#", style = TrefoilType.mono, color = c.muted)
                }
            }
        }
        if (onRefresh != null) {
            TfIconButton(
                icon = TfIcons.Refresh,
                label = tr("Refresh pull request", "刷新拉取请求"),
                onClick = onRefresh,
                enabled = !refreshing,
                modifier = Modifier.size(48.dp),
                iconSize = 20.dp,
                tooltip = tr("Refresh", "刷新"),
            )
        }
        if (isOpenableUrl(url)) TfIconButton(TfIcons.Link, tr("Open pull request in browser", "在浏览器中打开拉取请求"), onOpen, Modifier.size(48.dp), iconSize = 22.dp, tooltip = tr("Open in browser", "在浏览器中打开"))
        if (onClose != null) TfIconButton(TfIcons.Close, tr("Close pull request", "关闭拉取请求面板"), onClose, Modifier.size(48.dp), iconSize = 22.dp, tooltip = tr("Close", "关闭"))
    }
}

@Composable
private fun prDisplayStateLabelTr(state: PrDisplayState): String = when (state) {
    PrDisplayState.Open -> tr("Open", "开放")
    PrDisplayState.Draft -> tr("Draft", "草稿")
    PrDisplayState.Merged -> tr("Merged", "已合并")
    PrDisplayState.Closed -> tr("Closed", "已关闭")
}

@Composable
private fun prChecksToneLabelTr(tone: PrChecksTone): String = when (tone) {
    PrChecksTone.None -> tr("No checks reported", "暂无检查项报告")
    PrChecksTone.Passing -> tr("Checks passing", "检查项通过")
    PrChecksTone.Failing -> tr("Checks failing", "检查项失败")
    PrChecksTone.Pending -> tr("Checks pending", "检查项等待中")
}

@Composable
private fun prSectionLabelTr(section: PrSection): String = when (section) {
    PrSection.Overview -> tr("Overview", "概览")
    PrSection.Checks -> tr("Checks", "检查项")
    PrSection.Files -> tr("Files", "文件")
    PrSection.Artifacts -> tr("Artifacts", "产物")
    PrSection.Actions -> tr("Actions", "操作")
}

@Composable
internal fun StatePill(state: PrDisplayState, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val tone = prStateColor(state)
    Row(
        modifier.clip(RoundedCornerShape(10.dp)).background(tone.copy(alpha = .16f)).padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        StatusDot(tone, size = 7.dp)
        Text(prDisplayStateLabelTr(state), style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold), color = c.text, maxLines = 1)
    }
}

@Composable
internal fun prStateColor(state: PrDisplayState): androidx.compose.ui.graphics.Color {
    val c = Tf.colors
    return when (state) {
        PrDisplayState.Open -> c.green
        PrDisplayState.Draft -> c.muted
        PrDisplayState.Merged -> c.blue
        PrDisplayState.Closed -> c.red
    }
}

@Composable
private fun LinkSwitcher(links: List<ThreadPullRequest>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        links.forEachIndexed { i, l -> TfChip("#${l.key.number}", onClick = { onSelect(i) }, selected = i == selected, dense = true) }
    }
}

@Composable
private fun SectionTabs(section: PrSection, onSection: (PrSection) -> Unit, panel: PrPanelState, env: PrPanelEnv) {
    val filesCount = panel.detail?.changedFiles
    val checks = remember(panel.visibleChecks) { panel.visibleChecks.count { !it.placeholder } }
    val artifactsCount = env.artifacts.items.size.takeIf { env.artifacts.loaded && it > 0 }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrSection.entries.filter { it != PrSection.Artifacts || panel.detail?.artifactsSupported == true }.forEach { s ->
            val count = when (s) {
                PrSection.Checks -> checks.takeIf { it > 0 }
                PrSection.Files -> filesCount?.takeIf { it > 0 }
                PrSection.Artifacts -> artifactsCount
                else -> null
            }
            TfChip(prSectionLabelTr(s), onClick = { onSection(s) }, selected = s == section, count = count, dense = true)
        }
    }
}

/** Stale, offline and refresh-failure notes above the section. */
@Composable
private fun Notices(panel: PrPanelState, env: PrPanelEnv, onRetry: (() -> Unit)? = null) {
    val c = Tf.colors
    val stale = lastUpdatedLabel(panel, env.live, env.nowMillis)
    val error = panel.error
    if (stale == null && error == null && !panel.refreshing) return
    Row(
        Modifier.fillMaxWidth().background(c.s2).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (stale != null) Text(tr("$stale. Offline: showing the last known state.", "$stale。当前离线：显示上次已知状态。"), style = TrefoilType.meta, color = c.muted)
            if (error != null) Text(tr("Could not refresh: $error", "刷新失败：$error"), style = TrefoilType.meta, color = c.amber)
            if (panel.refreshing && stale == null && error == null) Text(tr("Refreshing…", "正在刷新…"), style = TrefoilType.meta, color = c.muted)
        }
        if (error != null && onRetry != null && env.live) {
            TextButton(onClick = onRetry, enabled = !panel.refreshing) {
                Text(tr("Retry", "重试"), style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold), color = c.accent)
            }
        }
    }
}

@Composable
private fun UnavailableBody(reason: com.tajchert.trefoil.core.model.PrUnavailableReason, modifier: Modifier) {
    val c = Tf.colors
    val (title, body) = unavailableMessage(reason)
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(title, style = TrefoilType.rowTitle, color = c.text, textAlign = TextAlign.Center)
        Spacer(Modifier.size(8.dp))
        Text(body, style = TrefoilType.preview, color = c.muted, textAlign = TextAlign.Center)
    }
}

/** Nothing to paint yet: a spinner while the first read is out, the failure otherwise. */
@Composable
private fun LoadingOrError(panel: PrPanelState, env: PrPanelEnv, modifier: Modifier, onRetry: (() -> Unit)? = null) {
    val c = Tf.colors
    val error = panel.error
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        when {
            error != null -> {
                Text(tr("Could not load the pull request", "无法加载拉取请求"), style = TrefoilType.rowTitle, color = c.text, textAlign = TextAlign.Center)
                Spacer(Modifier.size(8.dp))
                Text(error, style = TrefoilType.preview, color = c.muted, textAlign = TextAlign.Center)
                if (onRetry != null && env.live) {
                    Spacer(Modifier.size(12.dp))
                    TextButton(onClick = onRetry, enabled = !panel.refreshing) {
                        Text(tr("Retry", "重试"), style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold), color = c.accent)
                    }
                }
            }
            !env.live && !panel.answered -> Text(tr("Offline. Reconnect to load this pull request.", "当前离线，重新连接后可加载此拉取请求。"), style = TrefoilType.preview, color = c.muted, textAlign = TextAlign.Center)
            else -> {
                Md3ContainedLoadingIndicator()
                Spacer(Modifier.size(10.dp))
                Text(tr("Loading pull request…", "正在加载拉取请求…"), style = TrefoilType.meta, color = c.muted)
            }
        }
    }
}

@Composable
private fun OverviewSection(overview: PrOverview, panel: PrPanelState, env: PrPanelEnv, open: (String) -> Unit, onSection: (PrSection) -> Unit) {
    val c = Tf.colors
    val tone = checksTone(panel.snapshot?.checksState, panel.visibleChecks)
    val mergeability = mergeabilityLabel(overview.mergeability, overview.rebaseRequired, overview.behindBy, overview.baseRef)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        Fact(tr("Branches", "分支")) {
            Text("${overview.headRef} → ${overview.baseRef}", style = TrefoilType.mono, color = c.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        overview.author?.let { Fact(tr("Author", "作者")) { Text(it, style = TrefoilType.preview, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        if (overview.additions != null || overview.changedFiles != null) Fact(tr("Changes", "变更")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                overview.changedFiles?.let { RollingNumericText(if (it == 1) tr("1 file", "1 个文件") else tr("$it files", "$it 个文件"), style = TrefoilType.meta, color = c.text) }
                overview.additions?.let { RollingNumberText(value = it, prefix = "+", style = TrefoilType.mono, color = c.green) }
                overview.deletions?.let { RollingNumberText(value = it, prefix = "−", style = TrefoilType.mono, color = c.red) }
            }
        }
        if (mergeability != null) Fact(tr("Merge", "合并")) {
            val bad = overview.mergeability == PrMergeability.Conflicting || overview.rebaseRequired
            Text(mergeability, style = TrefoilType.preview, color = if (bad) c.amber else c.text)
        }
        panel.detail?.mergeQueue?.let { queue ->
            Fact(tr("Queue", "队列")) {
                val tone = when (queue.state) {
                    com.tajchert.trefoil.core.model.PrMergeQueueState.Mergeable -> c.green
                    com.tajchert.trefoil.core.model.PrMergeQueueState.Unmergeable -> c.red
                    com.tajchert.trefoil.core.model.PrMergeQueueState.Locked -> c.amber
                    com.tajchert.trefoil.core.model.PrMergeQueueState.AwaitingChecks -> c.amber
                    com.tajchert.trefoil.core.model.PrMergeQueueState.Queued -> c.blue
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(tone.copy(alpha = 0.14f))
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusDot(tone, size = 7.dp)
                    RollingNumericText(mergeQueueLabel(queue), style = TrefoilType.preview, color = c.text)
                }
            }
        }
        overview.reviewDecision?.let { Fact(tr("Review", "审查")) { Text(reviewDecisionLabel(it), style = TrefoilType.preview, color = c.text) } }
        if (tone != PrChecksTone.None) {
            Fact(tr("Checks", "检查项"), onClick = { onSection(PrSection.Checks) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ChecksDot(tone)
                    RollingNumericText(checksSummary(panel.visibleChecks) ?: prChecksToneLabelTr(tone), style = TrefoilType.preview, color = c.text)
                }
            }
        }
        if (overview.fromSnapshot) Text(
            if (env.live) tr("Loading the latest details…", "正在加载最新详情…") else tr("Showing the last known details.", "正显示上次已知详情。"),
            style = TrefoilType.meta, color = c.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        val url = panel.detail?.url
        if (isOpenableUrl(url)) Box(Modifier.fillMaxWidth().padding(16.dp)) {
            OutlinedButton(onClick = { open(url!!) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) { Text(tr("Open on the code host", "在代码托管平台打开")) }
        }
    }
}

@Composable
private fun Fact(label: String, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val c = Tf.colors
    val showLabelDesc = tr("Show $label", "查看$label")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp)
            .then(if (onClick != null) Modifier.focusRing().handPointer().clickable(role = Role.Button, onClickLabel = showLabelDesc, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(label.uppercase(), Modifier.widthIn(min = 88.dp).padding(top = 3.dp, end = 8.dp), style = TrefoilType.section, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
internal fun ChecksDot(tone: PrChecksTone, modifier: Modifier = Modifier) {
    val c = Tf.colors
    when (tone) {
        PrChecksTone.None -> Unit
        PrChecksTone.Passing -> StatusDot(c.green, modifier)
        PrChecksTone.Failing -> StatusDot(c.red, modifier)
        PrChecksTone.Pending -> StatusDot(c.amber, modifier)
    }
}

@Composable
private fun ChecksSection(panel: PrPanelState, env: PrPanelEnv, open: (String) -> Unit) {
    val c = Tf.colors
    val all = panel.visibleChecks
    val ordered = remember(all) { orderChecks(all) }
    val hasPlaceholder = all.any { it.placeholder }
    val summary = checksSummary(all)
    LazyColumn(Modifier.fillMaxSize()) {
        when {
            ordered.isEmpty() -> item(key = "checks-empty") {
                Text(
                    when {
                        hasPlaceholder -> tr("The code host could not list the checks of this pull request.", "代码托管平台未能列出此拉取请求的检查项。")
                        !env.checksSupported && panel.checks == null -> tr("This server does not report checks.", "此服务器未上报检查项。")
                        else -> tr("No checks reported.", "暂无检查项。")
                    },
                    style = TrefoilType.preview, color = c.muted, modifier = Modifier.padding(16.dp),
                )
            }
            else -> {
                if (summary != null) item(key = "checks-summary") {
                    RollingNumericText(summary, modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp), style = TrefoilType.meta, color = c.muted)
                }
                itemsIndexed(ordered, key = { i, check -> "${check.name}:${check.url.orEmpty()}:$i" }) { i, check ->
                    CheckRow(check, open)
                    if (i != ordered.lastIndex) HorizontalDivider(color = c.line, modifier = Modifier.padding(start = 48.dp))
                }
                if (hasPlaceholder) item(key = "checks-placeholder") {
                    Text(tr("Some checks could not be listed by the code host.", "代码托管平台未能列出部分检查项。"), style = TrefoilType.meta, color = c.muted, modifier = Modifier.padding(16.dp))
                }
            }
        }
    }
}

@Composable
private fun CheckRow(check: PrCheck, open: (String) -> Unit) {
    val c = Tf.colors
    val url = check.url?.takeIf { isOpenableUrl(it) }
    val status = checkStatusLabel(check.status)
    val openCheckLabel = tr("Open check details", "查看检查项详情")
    val reqSuffix = if (check.required) tr(", required", "，必需") else ""
    val rowDesc = tr("${check.name}, $status$reqSuffix", "${check.name}，$status$reqSuffix")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .then(if (url != null) Modifier.focusRing().handPointer().clickable(role = Role.Button, onClickLabel = openCheckLabel) { open(url) } else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = rowDesc }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(20.dp).padding(top = 1.dp), contentAlignment = Alignment.Center) { CheckStatusIcon(check.status) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(check.name, style = TrefoilType.preview, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val detail = listOfNotNull(status, tr("Required", "必需").takeIf { check.required }).joinToString(" · ")
            Text(detail, style = TrefoilType.meta, color = c.muted)
            check.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = TrefoilType.meta, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        if (url != null) Icon(TfIcons.Link, null, Modifier.size(16.dp).padding(top = 2.dp), tint = c.muted)
    }
}

@Composable
private fun CheckStatusIcon(status: PrCheckStatus) {
    val c = Tf.colors
    when (status) {
        PrCheckStatus.Success -> Icon(TfIcons.Check, null, Modifier.size(18.dp), tint = c.green)
        PrCheckStatus.Failure -> Icon(TfIcons.Close, null, Modifier.size(18.dp), tint = c.red)
        PrCheckStatus.ActionRequired -> StatusDot(c.amber, size = 10.dp)
        PrCheckStatus.Pending -> WorkingSpinner(size = 16.dp, color = c.amber, animated = !LocalInspectionMode.current)
        PrCheckStatus.Cancelled, PrCheckStatus.Skipped, PrCheckStatus.Neutral -> StatusDot(c.muted, size = 8.dp)
    }
}

/** The header chip's look: state dot, number and a checks dot. Tapping opens the panel. */
@Composable
internal fun PullRequestChipContent(model: PrChipModel, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val shape = RoundedCornerShape(16.dp)
    androidx.compose.material3.Surface(
        onClick = onClick, shape = shape, color = c.s2, contentColor = c.text,
        modifier = modifier.padding(end = 2.dp).focusRing(shape).handPointer().semantics { contentDescription = model.description; role = Role.Button },
    ) {
        Row(Modifier.heightIn(min = 32.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            model.state?.let { StatusDot(prStateColor(it), size = 8.dp) } ?: Icon(TfIcons.Branch, null, Modifier.size(14.dp))
            RollingNumberText(value = model.number, prefix = "#", style = TrefoilType.meta, color = c.text)
            if (model.extra > 0) RollingNumberText(value = model.extra, prefix = "+", style = TrefoilType.meta, color = c.muted)
            ChecksDot(model.checks, Modifier.clip(CircleShape))
        }
    }
}

/**
 * Header chip of the selected thread's pull request. Showing it asks the session to prefetch the pull request once per link (again after
 * a reconnect), so the panel opens already warm.
 */
@Composable
internal fun PullRequestChip(links: List<ThreadPullRequest>, live: Boolean, ui: PullRequestUi, onClick: () -> Unit) {
    val key = links.firstOrNull()?.key
    LaunchedEffect(key, live) {
        if (key != null && live) {
            try {
                ui.refresh(key)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Chip prefetch failures are non-fatal.
            }
        }
    }
    val model = remember(links) { prChipModel(links) } ?: return
    PullRequestChipContent(model, onClick)
}

/** Whether the panel revalidates now: only when the session turns live after the panel was open (a reconnect), not on first entry. */
internal fun shouldRefreshOnLive(wasLive: Boolean, live: Boolean): Boolean = live && !wasLive
