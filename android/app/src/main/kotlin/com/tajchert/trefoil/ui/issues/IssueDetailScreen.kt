package com.tajchert.trefoil.ui.issues

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.IssueDetailUiState
import com.tajchert.trefoil.IssueLinkAction
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.MarkdownContent
import com.tajchert.trefoil.ui.Md3ContainedLoadingIndicator
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.Md3WavyLinearProgressIndicator
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.maxContentWidth
import com.tajchert.trefoil.ui.isSafeLink
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.tr
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class IssueDetailActions(
    val onBack: () -> Unit, val onOpenUrl: (String) -> Unit, val onRefresh: () -> Unit, val onRetry: () -> Unit,
    val onLoadOlder: () -> Unit, val onOpenThread: (IssueLinkedThread) -> Unit,
)

/** Zone for the timestamps on this screen; screenshots pin it. */
internal val LocalIssueTimeZone = compositionLocalOf { ZoneId.systemDefault() }

private val ContentMaxWidth = 720.dp
private val TimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** Shown in place of the conversation when the server read the issue but not its comments (`commentsUnavailable`). */
internal const val ISSUE_COMMENTS_UNAVAILABLE = "Comments could not be loaded."

/** One row of the Activity list: comments and timeline events merged by time. */
internal sealed interface IssueActivityItem {
    val id: String
    val createdAt: String
    data class Comment(val comment: IssueComment) : IssueActivityItem {
        override val id get() = "c:" + comment.id
        override val createdAt get() = comment.createdAt
    }
    data class Event(val event: IssueEvent) : IssueActivityItem {
        override val id get() = "e:" + event.id
        override val createdAt get() = event.createdAt
    }
}

/** Comments and events by time, oldest first; equal or unparseable times keep comments before events. */
internal fun issueActivity(detail: IssueDetail): List<IssueActivityItem> =
    (detail.comments.distinctBy { it.id }.map { IssueActivityItem.Comment(it) } + detail.events.distinctBy { it.id }.map { IssueActivityItem.Event(it) })
        .sortedBy { parseIssueInstant(it.createdAt)?.toEpochMilli() ?: Long.MAX_VALUE }

/** ISO-8601 instant with `Z` or a numeric offset (GitLab and self-hosted trackers send offsets); null when unparseable. */
internal fun parseIssueInstant(value: String?): Instant? =
    value?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() }

internal fun issueEventText(event: IssueEvent): String {
    val who = event.actor?.login ?: l10n("Someone", "某人")
    val detail = event.detail?.takeIf { it.isNotBlank() }
    return when (event.kind) {
        IssueEventKind.Closed -> l10n("$who closed this", "$who 关闭了此议题")
        IssueEventKind.Reopened -> l10n("$who reopened this", "$who 重新打开了此议题")
        IssueEventKind.Labeled -> l10n("$who added the label ${detail ?: ""}".trim(), if (detail != null) "$who 添加了标签 $detail" else "$who 添加了标签")
        IssueEventKind.Unlabeled -> l10n("$who removed the label ${detail ?: ""}".trim(), if (detail != null) "$who 移除了标签 $detail" else "$who 移除了标签")
        IssueEventKind.Assigned -> l10n("$who assigned ${detail ?: "this"}", if (detail != null) "$who 指派给了 $detail" else "$who 指派了此议题")
        IssueEventKind.Unassigned -> l10n("$who unassigned ${detail ?: "this"}", if (detail != null) "$who 取消了对 $detail 的指派" else "$who 取消了指派")
        IssueEventKind.Renamed -> l10n("$who renamed this" + (detail?.let { ": $it" } ?: ""), "$who 修改了标题" + (detail?.let { "：$it" } ?: ""))
        IssueEventKind.Referenced -> l10n("$who referenced this" + (detail?.let { ": $it" } ?: ""), "$who 引用了此议题" + (detail?.let { "：$it" } ?: ""))
        IssueEventKind.StateChanged -> l10n("$who changed the state" + (detail?.let { " to $it" } ?: ""), "$who 变更了状态" + (detail?.let { "为 $it" } ?: ""))
    }
}

private fun formatTime(value: String?, zone: ZoneId): String =
    parseIssueInstant(value)?.let { TimeFormat.format(it.atZone(zone)) } ?: ""

/**
 * Stateless issue detail: toolbar, header, labels, assignees, body, Activity (comments and events by time, oldest first),
 * linked pull requests and linked threads. Tracker links open only through [IssueDetailActions.onOpenUrl], and only http(s).
 * [toolbarExtras] sits in the toolbar before Refresh and Open in browser.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IssueDetailContent(
    state: IssueDetailUiState, actions: IssueDetailActions, modifier: Modifier = Modifier,
    toolbarExtras: @Composable RowScope.() -> Unit = {},
) {
    val c = Tf.colors
    val detail = state.detail
    val openUrl: (String) -> Unit = { url -> if (isSafeLink(url)) actions.onOpenUrl(url) }
    val uriHandler = remember(actions) { object : UriHandler { override fun openUri(uri: String) = openUrl(uri) } }
    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
        BoxWithConstraints(modifier.fillMaxSize().background(c.screenBg)) {
            val compactToolbar = maxWidth < 600.dp
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TfIconButton(TfIcons.Back, tr("Back", "返回"), actions.onBack, iconSize = 22.dp, tint = c.text)
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(detail?.summary?.displayKey ?: tr("Issue", "议题"), Modifier.semantics { heading() }, style = TrefoilType.rowTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        detail?.summary?.projectTitle?.takeIf { it.isNotBlank() }?.let { Text(it, style = TrefoilType.meta, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    if (!compactToolbar) toolbarExtras()
                    TfIconButton(TfIcons.Link, tr("Open in browser", "在浏览器中打开"), { detail?.summary?.url?.let(openUrl) }, enabled = detail != null && isSafeLink(detail.summary.url), iconSize = 22.dp, tint = c.text)
                    TfIconButton(TfIcons.Refresh, tr("Refresh", "刷新"), actions.onRefresh, enabled = state.live && detail != null && !state.refreshing, iconSize = 22.dp, tint = c.text)
                }
                if (compactToolbar) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        toolbarExtras()
                    }
                }
                if (state.refreshing || state.loading) Md3WavyLinearProgressIndicator(Modifier.fillMaxWidth(), color = Tf.colors.accent, trackColor = Tf.colors.s2, height = 4.dp)
                HorizontalDivider(color = c.line)
                if (detail == null) DetailPlaceholder(state, actions)
                else DetailBody(state, detail, actions, openUrl)
            }
        }
    }
}

/**
 * Toolbar entry for the thread that is open: "Link" or "Unlink". While a command is [pending] it shows progress and ignores taps.
 * Draws nothing for [IssueLinkAction.None]. Meant for [IssueDetailContent]'s `toolbarExtras`.
 */
@Composable
fun RowScope.IssueLinkToolbarButton(action: IssueLinkAction, pending: Boolean, onLink: () -> Unit, onUnlink: () -> Unit) {
    if (action == IssueLinkAction.None) return
    val c = Tf.colors
    val linking = action == IssueLinkAction.Link
    val description = if (linking) tr("Link to current thread", "关联到当前对话") else tr("Unlink from current thread", "取消与当前对话的关联")
    TextButton(
        onClick = { if (!pending) { if (linking) onLink() else onUnlink() } }, enabled = !pending,
        modifier = Modifier.handPointer(!pending).testTag(if (linking) "issue-link" else "issue-unlink").semantics { contentDescription = description },
        contentPadding = PaddingValues(horizontal = 10.dp),
    ) {
        if (pending) Md3MorphingLoadingIndicator(size = 16.dp)
        else Text(if (linking) tr("Link", "关联") else tr("Unlink", "取消关联"), style = TrefoilType.meta, color = if (linking) c.text else c.red)
    }
}

/**
 * Toolbar entry that starts a thread from the open issue: the New thread sheet opens on the issue's project with the first message
 * prefilled. Meant for [IssueDetailContent]'s `toolbarExtras`; [enabled] follows connection, thread writes and the issue's environment.
 */
@Composable
fun RowScope.IssueStartThreadButton(enabled: Boolean, onStart: () -> Unit) {
    val startDesc = tr("Start thread from this issue", "基于此议题发起对话")
    TextButton(
        onClick = onStart, enabled = enabled,
        modifier = Modifier.handPointer(enabled).testTag("issue-start-thread").semantics { contentDescription = startDesc },
        contentPadding = PaddingValues(horizontal = 10.dp),
    ) { Text(tr("Start thread", "发起对话"), style = TrefoilType.meta, color = if (enabled) Tf.colors.text else Tf.colors.muted, maxLines = 1) }
}

@Composable
private fun DetailPlaceholder(state: IssueDetailUiState, actions: IssueDetailActions) {
    val c = Tf.colors
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        when {
            state.loading -> Md3ContainedLoadingIndicator()
            state.failure != null -> Column(Modifier.maxContentWidth(ContentMaxWidth), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (state.failure == IssueFailure.NotConnected) tr("Connect to view this issue", "连接设备后即可查看此议题") else tr("Issue unavailable", "议题暂不可用"),
                    style = TrefoilType.rowTitle, color = c.text,
                )
                state.failureMessage?.takeIf { state.failure != IssueFailure.NotConnected }?.let { Text(it, style = TrefoilType.preview, color = c.muted) }
                if (state.live && state.failure != IssueFailure.NotSupported) OutlinedButton(actions.onRetry) { Text(tr("Try again", "重试")) }
            }
            else -> Text(tr("No issue selected", "未选择议题"), style = TrefoilType.preview, color = c.muted)
        }
    }
}

@Composable
private fun DetailBody(state: IssueDetailUiState, detail: IssueDetail, actions: IssueDetailActions, openUrl: (String) -> Unit) {
    val c = Tf.colors
    val zone = LocalIssueTimeZone.current
    val summary = detail.summary
    val activity = remember(detail) { issueActivity(detail) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!state.live) item("notlive") { Banner(tr("Not live. Showing the last loaded copy; connect to refresh.", "当前未实时连接，正显示上次加载的副本；连接后可刷新。")) }
        if (state.failure != null) item("failure") {
            Banner(state.failureMessage ?: tr("Could not refresh this issue.", "无法刷新此议题。"), action = if (state.live && state.failure != IssueFailure.NotSupported) tr("Try again", "重试") else null, onAction = actions.onRetry)
        }
        item("header") { Header(summary, zone) }
        if (summary.labels.isNotEmpty()) item("labels") { Labels(summary.labels) }
        if (summary.assignees.isNotEmpty()) item("assignees") {
            Text(tr("Assigned to ", "指派给：") + summary.assignees.joinToString(", ") { it.login }, style = TrefoilType.meta, color = c.muted)
        }
        item("body") {
            if (detail.body.isBlank()) Text(tr("No description provided.", "暂无描述。"), style = TrefoilType.preview, color = c.muted)
            else Box(Modifier.fillMaxWidth()) { MarkdownContent(detail.body) }
        }
        item("activity-title") { Section(tr("ACTIVITY", "动态")) }
        if (detail.commentsCursor != null || state.commentsCapped) item("older") { OlderComments(state, detail, actions, openUrl) }
        if (detail.commentsUnavailable) item("comments-unavailable") { Text(tr(ISSUE_COMMENTS_UNAVAILABLE, "无法加载评论。"), style = TrefoilType.preview, color = c.muted) }
        else if (activity.isEmpty()) item("activity-empty") { Text(tr("No activity yet.", "暂无动态。"), style = TrefoilType.preview, color = c.muted) }
        items(activity, key = { it.id }) { item ->
            when (item) {
                is IssueActivityItem.Comment -> CommentRow(item.comment, zone)
                is IssueActivityItem.Event -> EventRow(item.event, zone, openUrl)
            }
        }
        if (detail.linkedPullRequests.isNotEmpty()) {
            item("prs-title") { Section(tr("LINKED PULL REQUESTS", "关联的拉取请求")) }
            items(detail.linkedPullRequests.distinctBy { it.url }, key = { "pr:" + it.url }) { PullRequestRow(it, openUrl) }
        }
        if (state.linkedThreadsSupported && state.linkedThreads.isNotEmpty()) item("threads") {
            LinkedThreadsSection(state.linkedThreads, actions.onOpenThread)
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, Modifier.semantics { heading() }, style = TrefoilType.section, color = Tf.colors.muted)
}

@Composable
private fun Banner(message: String, action: String? = null, onAction: () -> Unit = {}) {
    val c = Tf.colors
    Row(Modifier.fillMaxWidth().background(c.amberSoft, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f), style = TrefoilType.meta, color = c.text)
        if (action != null) TextButton(onAction) { Text(action) }
    }
}

@Composable
private fun Header(summary: IssueSummary, zone: ZoneId) {
    val c = Tf.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val tint = if (summary.state.open) c.green else c.blue
            val stateDisplay = when (summary.state.name.lowercase()) {
                "open" -> tr(summary.state.name, "进行中")
                "closed" -> tr(summary.state.name, "已关闭")
                else -> summary.state.name
            }
            Row(Modifier.background(tint.copy(alpha = 0.16f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(tint, CircleShape))
                Text(stateDisplay, Modifier.padding(start = 6.dp), style = TrefoilType.meta, color = c.text, maxLines = 1)
            }
            Text(summary.displayKey, style = TrefoilType.mono, color = c.muted, maxLines = 1)
        }
        Text(summary.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = c.text)
        val meta = listOfNotNull(
            summary.author?.let { tr("by ${it.login}", "由 ${it.login}") },
            formatTime(summary.createdAt, zone).takeIf { it.isNotEmpty() }?.let { tr("opened $it", "创建于 $it") },
            formatTime(summary.updatedAt, zone).takeIf { it.isNotEmpty() }?.let { tr("updated $it", "更新于 $it") },
            summary.state.closeReason?.takeIf { !summary.state.open && it.isNotBlank() },
        )
        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = TrefoilType.meta, color = c.muted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Labels(labels: List<IssueLabel>) {
    val c = Tf.colors
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEach { label ->
            Row(Modifier.background(c.s2, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(labelColor(label.color) ?: c.muted, CircleShape))
                Text(label.name, Modifier.padding(start = 6.dp), style = TrefoilType.meta, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** `rrggbb` or `#rrggbb`; anything else is no colour. */
internal fun labelColor(value: String?): Color? {
    val hex = value?.trim()?.removePrefix("#")?.takeIf { it.length == 6 } ?: return null
    val rgb = hex.toLongOrNull(16) ?: return null
    return Color(0xFF000000L or rgb)
}

@Composable
private fun OlderComments(state: IssueDetailUiState, detail: IssueDetail, actions: IssueDetailActions, openUrl: (String) -> Unit) {
    val c = Tf.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (state.commentsCapped) {
            Text(tr("Showing the latest ${detail.comments.size} comments.", "正显示最新的 ${detail.comments.size} 条评论。"), style = TrefoilType.meta, color = c.muted)
            OutlinedButton({ openUrl(detail.summary.url) }, enabled = isSafeLink(detail.summary.url)) {
                Text(tr("Open on ${detail.summary.hostName.ifBlank { "tracker" }}", "在 ${detail.summary.hostName.ifBlank { "议题追踪器" }} 中打开"))
            }
        } else {
            OutlinedButton(actions.onLoadOlder, enabled = state.live && !state.loadingOlder) {
                if (state.loadingOlder) Md3MorphingLoadingIndicator(size = 16.dp)
                else Text(tr("Load older comments", "加载更早的评论"))
            }
            if (!state.live) Text(tr("Not live. Connect to load older comments.", "当前未实时连接，连接后可加载更早的评论。"), style = TrefoilType.meta, color = c.muted)
            state.olderFailure?.let { Text(it, style = TrefoilType.meta, color = c.red) }
        }
    }
}

@Composable
private fun CommentRow(comment: IssueComment, zone: ZoneId) {
    val c = Tf.colors
    val internalDesc = tr("Internal note, hidden from the customer", "内部备注，对客户不可见")
    Column(Modifier.fillMaxWidth().background(c.s1, RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(comment.author?.login ?: tr("Unknown", "未知用户"), style = TrefoilType.meta, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(formatTime(comment.createdAt, zone), style = TrefoilType.meta, color = c.muted, maxLines = 1)
            if (comment.internal) Text(tr("Internal", "内部"), Modifier.background(c.amberSoft, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp)
                .semantics { contentDescription = internalDesc }, style = TrefoilType.meta, color = c.text, maxLines = 1)
        }
        if (comment.body.isBlank()) Text(tr("No content.", "无内容。"), style = TrefoilType.preview, color = c.muted) else MarkdownContent(comment.body)
    }
}

@Composable
private fun EventRow(event: IssueEvent, zone: ZoneId, openUrl: (String) -> Unit) {
    val c = Tf.colors
    val url = event.referenceUrl?.takeIf { isSafeLink(it) }
    Row(
        Modifier.fillMaxWidth().then(if (url != null) Modifier.handPointer(true).clickable(role = Role.Button) { openUrl(url) } else Modifier).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(c.muted, CircleShape))
        Text(issueEventText(event), Modifier.weight(1f), style = TrefoilType.meta, color = if (url != null) c.blue else c.muted)
        Text(formatTime(event.createdAt, zone), style = TrefoilType.meta, color = c.muted, maxLines = 1)
    }
}

@Composable
private fun PullRequestRow(pr: IssueLinkedPr, openUrl: (String) -> Unit) {
    val c = Tf.colors
    val safe = isSafeLink(pr.url)
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (safe) Modifier.handPointer(true).clickable(role = Role.Button) { openUrl(pr.url) } else Modifier)
            .background(c.s1, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(pr.title, style = TrefoilType.preview, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val prState = when (pr.state.lowercase()) {
            "open" -> tr(pr.state.replaceFirstChar { it.uppercase() }, "开放")
            "closed" -> tr(pr.state.replaceFirstChar { it.uppercase() }, "已关闭")
            "merged" -> tr(pr.state.replaceFirstChar { it.uppercase() }, "已合并")
            else -> pr.state.replaceFirstChar { it.uppercase() }
        }.takeIf { it.isNotBlank() }
        val state = listOfNotNull(prState, tr("Draft", "草稿").takeIf { pr.draft }, tr("Closes this issue", "将关闭此议题").takeIf { pr.closesIssue })
        Text(listOf("${pr.repository}#${pr.number}").plus(state).joinToString(" · "), style = TrefoilType.meta, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
