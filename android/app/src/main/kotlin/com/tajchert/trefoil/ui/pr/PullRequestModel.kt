package com.tajchert.trefoil.ui.pr

import androidx.compose.runtime.Immutable
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.DiffDocument
import com.tajchert.trefoil.core.model.DiffFile
import com.tajchert.trefoil.core.model.DiffRow
import com.tajchert.trefoil.core.model.PendingPrAction
import com.tajchert.trefoil.core.model.PrAction
import com.tajchert.trefoil.core.model.PrActionKind
import com.tajchert.trefoil.core.model.PrActionOutcome
import com.tajchert.trefoil.core.model.PrActor
import com.tajchert.trefoil.core.model.PrCheck
import com.tajchert.trefoil.core.model.PrCheckStatus
import com.tajchert.trefoil.core.model.PrChecksState
import com.tajchert.trefoil.core.model.PrMergeMethod
import com.tajchert.trefoil.core.model.PrMergeQueue
import com.tajchert.trefoil.core.model.PrMergeQueueState
import com.tajchert.trefoil.core.model.PrMergeability
import com.tajchert.trefoil.core.model.PrPanelState
import com.tajchert.trefoil.core.model.PrReviewDecision
import com.tajchert.trefoil.core.model.PrState
import com.tajchert.trefoil.core.model.PrUnavailableReason
import com.tajchert.trefoil.core.model.ThreadPullRequest
import com.tajchert.trefoil.ui.l10n

/*
 * Pure presentation models of the pull request panel and header chip. Everything here is derived from session state, so the UI stays
 * stateless and testable. Pull request titles, branches, bodies and check text are repository content: never log them.
 */

/** What the chip and the Overview call a pull request: open, draft, merged or closed. */
internal enum class PrDisplayState {
    Open, Draft, Merged, Closed;
    val label: String get() = when (this) {
        Open -> l10n("Open", "开放")
        Draft -> l10n("Draft", "草稿")
        Merged -> l10n("Merged", "已合并")
        Closed -> l10n("Closed", "已关闭")
    }
}

internal fun prDisplayState(state: PrState, isDraft: Boolean): PrDisplayState = when (state) {
    PrState.Merged -> PrDisplayState.Merged
    PrState.Closed -> PrDisplayState.Closed
    PrState.Open -> if (isDraft) PrDisplayState.Draft else PrDisplayState.Open
}

/** Roll-up of the checks for the chip dot and the Overview line. [None] means nothing is known (no dot). */
internal enum class PrChecksTone {
    None, Passing, Failing, Pending;
    val label: String get() = when (this) {
        None -> l10n("No checks reported", "暂无检查项报告")
        Passing -> l10n("Checks passing", "检查项通过")
        Failing -> l10n("Checks failing", "检查项失败")
        Pending -> l10n("Checks pending", "检查项等待中")
    }
}

/** Severity of one check for ordering: failing ones first, then pending, then the rest. Lower is more urgent. */
internal fun checkRank(status: PrCheckStatus): Int = when (status) {
    PrCheckStatus.Failure -> 0
    PrCheckStatus.ActionRequired -> 1
    PrCheckStatus.Cancelled -> 2
    PrCheckStatus.Pending -> 3
    PrCheckStatus.Success -> 4
    PrCheckStatus.Skipped -> 5
    PrCheckStatus.Neutral -> 6
}

/** A check that makes the roll-up fail. */
internal fun PrCheckStatus.isFailing(): Boolean = checkRank(this) <= 2

/** Checks in display order: failing first, then pending, then passing; required ones lead their group. Stable otherwise. */
internal fun orderChecks(checks: List<PrCheck>): List<PrCheck> =
    checks.filter { !it.placeholder }.sortedWith(compareBy<PrCheck>({ checkRank(it.status) }, { !it.required }))

/**
 * The roll-up: from the real checks when there are any, otherwise from the link snapshot's state. Placeholder checks (the host could
 * not list them) are never counted as passing.
 */
internal fun checksTone(snapshot: PrChecksState?, checks: List<PrCheck>?): PrChecksTone {
    val real = checks.orEmpty().filter { !it.placeholder }
    if (real.isNotEmpty()) return when {
        real.any { it.status.isFailing() } -> PrChecksTone.Failing
        real.any { it.status == PrCheckStatus.Pending } -> PrChecksTone.Pending
        else -> PrChecksTone.Passing
    }
    return when (snapshot) {
        PrChecksState.Failing -> PrChecksTone.Failing
        PrChecksState.Pending -> PrChecksTone.Pending
        PrChecksState.Passing -> PrChecksTone.Passing
        null -> PrChecksTone.None
    }
}

/** "2 failing · 1 pending · 5 passing"; null when there is nothing to count. */
internal fun checksSummary(checks: List<PrCheck>): String? {
    val real = checks.filter { !it.placeholder }
    if (real.isEmpty()) return null
    val failing = real.count { it.status.isFailing() }
    val pending = real.count { it.status == PrCheckStatus.Pending }
    val passing = real.size - failing - pending
    return listOfNotNull(
        l10n("$failing failing", "$failing 项失败").takeIf { failing > 0 },
        l10n("$pending pending", "$pending 项等待中").takeIf { pending > 0 },
        l10n("$passing passing", "$passing 项通过").takeIf { passing > 0 },
    ).joinToString(" · ")
}

/** The panel's status word for one check, also its accessibility text. */
internal fun checkStatusLabel(status: PrCheckStatus): String = when (status) {
    PrCheckStatus.Success -> l10n("Passed", "已通过")
    PrCheckStatus.Failure -> l10n("Failed", "失败")
    PrCheckStatus.Pending -> l10n("Running", "运行中")
    PrCheckStatus.ActionRequired -> l10n("Action required", "需要处理")
    PrCheckStatus.Cancelled -> l10n("Cancelled", "已取消")
    PrCheckStatus.Skipped -> l10n("Skipped", "已跳过")
    PrCheckStatus.Neutral -> l10n("Neutral", "中性")
}

/** The header chip: state, checks dot, number. [extra] counts further linked pull requests behind this one. */
internal data class PrChipModel(val number: Int, val state: PrDisplayState?, val checks: PrChecksTone, val extra: Int, val description: String)

/** The chip's model for the first of [links]; [panel] (when the caller has it) refines the snapshot with fresher detail and checks. */
internal fun prChipModel(links: List<ThreadPullRequest>, panel: PrPanelState? = null): PrChipModel? {
    val link = links.firstOrNull() ?: return null
    val state = panel?.detail?.let { prDisplayState(it.state, it.isDraft) } ?: (panel?.snapshot ?: link.snapshot)?.let { prDisplayState(it.state, it.isDraft) }
    val checks = checksTone((panel?.snapshot ?: link.snapshot)?.checksState, panel?.visibleChecks)
    val extra = links.size - 1
    val description = buildString {
        append(l10n("Pull request #${link.key.number}", "拉取请求 #${link.key.number}"))
        if (state != null) append(l10n(", ${state.label.lowercase()}", "，${state.label}"))
        if (checks != PrChecksTone.None) append(l10n(", ${checks.label.lowercase()}", "，${checks.label}"))
        if (extra > 0) append(l10n(", and $extra more", "，另有 $extra 个"))
    }
    return PrChipModel(link.key.number, state, checks, extra, description)
}

/** What the Overview shows, from the panel's detail when it has arrived, otherwise from the thread link's snapshot. */
internal data class PrOverview(
    val title: String,
    val state: PrDisplayState,
    val headRef: String,
    val baseRef: String,
    val author: String?,
    val mergeability: PrMergeability?,
    val rebaseRequired: Boolean,
    val behindBy: Int?,
    val reviewDecision: PrReviewDecision?,
    val additions: Int?,
    val deletions: Int?,
    val changedFiles: Int?,
    val updatedAt: String?,
    /** True while only the link snapshot is known (no `detail` yet). */
    val fromSnapshot: Boolean,
)

internal fun PrActor.displayName(): String = login.takeIf { it.isNotBlank() } ?: name.orEmpty()

internal fun prOverview(link: ThreadPullRequest?, panel: PrPanelState): PrOverview? {
    val detail = panel.detail
    val snapshot = panel.snapshot ?: link?.snapshot
    if (detail != null) return PrOverview(
        title = detail.title, state = prDisplayState(detail.state, detail.isDraft), headRef = detail.headRef, baseRef = detail.baseRef,
        author = (detail.author ?: snapshot?.author)?.displayName()?.takeIf { it.isNotBlank() },
        mergeability = detail.mergeability, rebaseRequired = detail.rebaseRequired, behindBy = detail.behindBy,
        reviewDecision = detail.reviewDecision ?: snapshot?.reviewDecision,
        additions = detail.additions, deletions = detail.deletions, changedFiles = detail.changedFiles,
        updatedAt = detail.updatedAt ?: snapshot?.updatedAt, fromSnapshot = false,
    )
    if (snapshot == null) return null
    return PrOverview(
        title = snapshot.title, state = prDisplayState(snapshot.state, snapshot.isDraft), headRef = snapshot.headRef, baseRef = snapshot.baseRef,
        author = snapshot.author?.displayName()?.takeIf { it.isNotBlank() }, mergeability = snapshot.mergeability,
        rebaseRequired = snapshot.rebaseRequired, behindBy = null, reviewDecision = snapshot.reviewDecision,
        additions = snapshot.additions, deletions = snapshot.deletions, changedFiles = snapshot.changedFiles,
        updatedAt = snapshot.updatedAt, fromSnapshot = true,
    )
}

internal fun mergeabilityLabel(mergeability: PrMergeability?, rebaseRequired: Boolean, behindBy: Int?, baseRef: String): String? {
    val behind = behindBy?.takeIf { it > 0 }?.let {
        if (it == 1) l10n("1 commit behind $baseRef", "落后 $baseRef 1 个提交")
        else l10n("$it commits behind $baseRef", "落后 $baseRef $it 个提交")
    }
    val core = when (mergeability) {
        PrMergeability.Mergeable -> l10n("No conflicts", "无冲突")
        PrMergeability.Conflicting -> l10n("Has merge conflicts", "存在合并冲突")
        PrMergeability.Unknown, null -> null
    }
    return listOfNotNull(core, behind, l10n("Rebase required", "需要变基").takeIf { rebaseRequired }).joinToString(" · ").takeIf { it.isNotEmpty() }
}

internal fun reviewDecisionLabel(decision: PrReviewDecision): String = when (decision) {
    PrReviewDecision.Approved -> l10n("Approved", "已批准")
    PrReviewDecision.ChangesRequested -> l10n("Changes requested", "请求修改")
    PrReviewDecision.ReviewRequired -> l10n("Review required", "等待审查")
}

/** Friendly body of the panel when `pullRequests.detail` fails with `PullRequestUnavailableError`; carries no server text. */
internal fun unavailableMessage(reason: PrUnavailableReason): Pair<String, String> = when (reason) {
    PrUnavailableReason.CliMissing ->
        l10n("GitHub CLI not found", "未找到 GitHub CLI") to l10n("The machine running T3 has no GitHub CLI (gh). Install it there to see pull requests here.", "运行 T3 的设备上未安装 GitHub CLI（gh）。请在那里安装后再查看拉取请求。")
    PrUnavailableReason.CliUnauthenticated ->
        l10n("GitHub CLI is not signed in", "GitHub CLI 未登录") to l10n("The GitHub CLI on the machine running T3 is not signed in. Run gh auth login there, then open this panel again.", "运行 T3 的设备上的 GitHub CLI 尚未登录。请在那里执行 gh auth login，然后重新打开此面板。")
    PrUnavailableReason.ProviderUnsupported ->
        l10n("Pull requests are not available for this project", "此项目不支持拉取请求") to l10n("This project's code host is not supported. Pull requests work for GitHub projects.", "暂不支持此项目的代码托管平台。拉取请求目前仅支持 GitHub 项目。")
    PrUnavailableReason.RepositoryWithoutProject ->
        l10n("Repository not set up as a project", "代码库尚未配置为项目") to l10n("The machine running T3 has no project for this pull request's repository.", "运行 T3 的设备上尚未添加此拉取请求所在代码库对应的项目。")
    PrUnavailableReason.Other ->
        l10n("Pull request unavailable", "拉取请求暂不可用") to l10n("The server could not read this pull request right now.", "服务器当前无法读取此拉取请求。")
}

/** "5 min ago" style age; [nowMillis] is injected. */
internal fun agoLabel(thenMillis: Long, nowMillis: Long): String {
    val seconds = ((nowMillis - thenMillis) / 1000).coerceAtLeast(0)
    return when {
        seconds < 45 -> l10n("just now", "刚刚")
        seconds < 90 -> l10n("1 min ago", "1 分钟前")
        seconds < 45 * 60 -> l10n("${(seconds + 30) / 60} min ago", "${(seconds + 30) / 60} 分钟前")
        seconds < 90 * 60 -> l10n("1 hour ago", "1 小时前")
        seconds < 36 * 3600 -> l10n("${(seconds + 1800) / 3600} hours ago", "${(seconds + 1800) / 3600} 小时前")
        else -> l10n("${(seconds + 43_200) / 86_400} days ago", "${(seconds + 43_200) / 86_400} 天前")
    }
}

/** "Last updated 5 min ago" while the panel is not live (offline, reconnecting) and a read ever succeeded; null otherwise. */
internal fun lastUpdatedLabel(panel: PrPanelState, live: Boolean, nowMillis: Long): String? {
    if (live) return null
    val at = panel.lastUpdatedMillis ?: return null
    val ago = agoLabel(at, nowMillis)
    return l10n("Last updated $ago", "上次更新：$ago")
}

/** The merge method's picker label. */
internal fun mergeMethodLabel(method: PrMergeMethod): String = when (method) {
    PrMergeMethod.Merge -> l10n("Create a merge commit", "创建合并提交")
    PrMergeMethod.Squash -> l10n("Squash and merge", "压缩并合并")
    PrMergeMethod.Rebase -> l10n("Rebase and merge", "变基并合并")
    PrMergeMethod.FastForward -> l10n("Fast-forward", "快进合并")
}

/** The method the picker starts on: squash when offered, otherwise the first the server allows. */
internal fun defaultMergeMethod(methods: List<PrMergeMethod>): PrMergeMethod? =
    methods.firstOrNull { it == PrMergeMethod.Squash } ?: methods.firstOrNull()

/** Largest comment the host accepts. */
internal const val PR_COMMENT_MAX_CHARS = 65_536

/** True when [body] may be sent: not blank and within 1..[PR_COMMENT_MAX_CHARS]. */
internal fun isValidComment(body: String): Boolean = body.isNotBlank() && body.length <= PR_COMMENT_MAX_CHARS

/** The buttons of the Actions section, each enabled only by the session's own rule ([PrPanelState.canRun] / [PrPanelState.canComment]). */
@Immutable
internal data class PrActionsModel(
    val merge: Boolean = false,
    val updateBranch: Boolean = false,
    val ready: Boolean = false,
    val draft: Boolean = false,
    val comment: Boolean = false,
    val mergeMethods: List<PrMergeMethod> = emptyList(),
    /** Whether the Ready (true) or Convert to draft (false) button is the relevant one for this pull request. */
    val showReady: Boolean = false,
    /** Why every button is off, in plain words; null when something is enabled. */
    val disabledReason: String? = null,
    /** Why Merge in particular is off while the host offers it; null otherwise. */
    val mergeBlockedReason: String? = null,
    val baseRef: String? = null,
    val number: Int? = null,
) {
    val anyEnabled: Boolean get() = merge || updateBranch || ready || draft || comment
}

/** Maps the panel and the client state onto the buttons. Nothing here decides on its own: it forwards `canRun` / `canComment`. */
internal fun prActionsModel(panel: PrPanelState, client: ClientState, number: Int? = null): PrActionsModel {
    val detail = panel.detail
    val merge = panel.canRun(PrAction.Merge, client)
    val update = panel.canRun(PrAction.UpdateBranch, client)
    val ready = panel.canRun(PrAction.Ready, client)
    val draft = panel.canRun(PrAction.Draft, client)
    val comment = panel.canComment(client)
    val any = merge || update || ready || draft || comment
    val mergeBlocked = if (detail != null && panel.actionsEnabled(client) && detail.state == PrState.Open && PrAction.Merge in detail.actions &&
        !detail.isDraft && detail.mergeability != PrMergeability.Conflicting && detail.unresolvedThreadsBlockMerge
    ) l10n("Resolve all threads before merging.", "合并前请先解决所有讨论串。") else null
    return PrActionsModel(
        merge = merge, updateBranch = update, ready = ready, draft = draft, comment = comment,
        mergeMethods = detail?.mergeMethods.orEmpty(), showReady = detail?.isDraft == true,
        disabledReason = if (any || mergeBlocked != null) null else actionsDisabledReason(panel, client),
        mergeBlockedReason = mergeBlocked,
        baseRef = detail?.baseRef, number = number,
    )
}

/** Plain-words reason that no action is available, most fundamental cause first; never blank. */
internal fun actionsDisabledReason(panel: PrPanelState, client: ClientState): String {
    val detail = panel.detail
    return when {
        client.connection != ConnectionStatus.Connected -> l10n("You are offline. Actions are unavailable until the connection is back.", "当前处于离线状态，恢复连接前操作不可用。")
        !client.pullRequestsSupported -> l10n("This server does not support pull request actions.", "此服务器不支持拉取请求操作。")
        !client.canWrite -> l10n("This session is read-only, so pull request actions are unavailable.", "此会话为只读模式，拉取请求操作不可用。")
        !client.canWriteSourceControl -> l10n("Your account on this server cannot change source control, so pull request actions are unavailable.", "你在此服务器上的账号无权修改源代码管理，拉取请求操作不可用。")
        panel.pendingAction?.blocksActions == true -> l10n("Another action on this pull request is still in progress.", "此拉取请求的另一项操作仍在进行中。")
        detail == null -> l10n("Actions become available once the pull request has loaded.", "拉取请求加载完成后即可进行操作。")
        detail.state == PrState.Merged -> l10n("This pull request is already merged.", "此拉取请求已合并。")
        detail.state == PrState.Closed -> l10n("This pull request is closed.", "此拉取请求已关闭。")
        else -> l10n("The host does not allow any action on this pull request for your account.", "代码托管平台不允许你的账号对此拉取请求执行任何操作。")
    }
}

/** What to show for the pull request's pending mutation (null: nothing). [progress] draws a spinner; [error] uses the error colour. */
internal data class PrPendingText(val text: String, val progress: Boolean, val error: Boolean)

internal fun actionKindLabel(kind: PrActionKind): String = when (kind) {
    PrActionKind.Merge -> l10n("Merging", "正在合并")
    PrActionKind.UpdateBranch -> l10n("Updating branch", "正在更新分支")
    PrActionKind.Ready -> l10n("Marking ready for review", "正在标记为可审查")
    PrActionKind.Draft -> l10n("Converting to draft", "正在转为草稿")
    PrActionKind.Comment -> l10n("Posting comment", "正在发布评论")
}

internal fun pendingText(pending: PendingPrAction?): PrPendingText? = when (val outcome = pending?.outcome) {
    null, PrActionOutcome.Done -> null
    PrActionOutcome.Sending -> PrPendingText("${actionKindLabel(pending.kind)}…", progress = true, error = false)
    PrActionOutcome.Unknown ->
        if (pending.kind == PrActionKind.Comment) PrPendingText(l10n("Comment may have posted – check the pull request before sending again.", "评论可能已发布，请在重新发送前先检查该拉取请求。"), progress = false, error = true)
        else PrPendingText(l10n("Outcome unknown – checking…", "结果未知，正在确认…"), progress = true, error = true)
    is PrActionOutcome.Rejected -> PrPendingText(outcome.message.takeIf { it.isNotBlank() } ?: l10n("The server rejected this action.", "服务器拒绝了此操作。"), progress = false, error = true)
}

/** Only web links leave the app. */
internal fun isOpenableUrl(url: String?): Boolean = url != null && (url.startsWith("https://") || url.startsWith("http://"))

/**
 * Joins one diff [page] after [base] into a single document the viewer can show: file indexes, row indexes and row ids of the page are
 * shifted past [base]'s. Each page is parsed on its own, so its numbering starts at zero.
 */
internal fun appendDiffPage(base: DiffDocument?, page: DiffDocument): DiffDocument {
    if (base == null || (base.files.isEmpty() && base.rows.isEmpty())) return page.copy(truncated = page.truncated || base?.truncated == true)
    val fileShift = base.files.size
    val rowShift = base.rows.size
    val idShift = (base.rows.lastOrNull()?.id ?: -1L) + 1L
    val rows = page.rows.map { row ->
        val file = if (row.fileIndex >= 0) row.fileIndex + fileShift else row.fileIndex
        when (row) {
            is DiffRow.FileHeader -> row.copy(id = row.id + idShift, fileIndex = file)
            is DiffRow.Hunk -> row.copy(id = row.id + idShift, fileIndex = file)
            is DiffRow.Line -> row.copy(id = row.id + idShift, fileIndex = file)
            is DiffRow.Notice -> row.copy(id = row.id + idShift, fileIndex = file)
        }
    }
    val files = page.files.map { f: DiffFile ->
        f.copy(index = f.index + fileShift, firstRowIndex = f.firstRowIndex + rowShift, endRowIndex = f.endRowIndex + rowShift)
    }
    return DiffDocument(
        files = base.files + files, rows = base.rows + rows,
        truncated = base.truncated || page.truncated, rowCapHit = base.rowCapHit || page.rowCapHit,
    )
}

/** "Queued (#2, waiting)": the merge queue position and what it is waiting for (T3 Code's wording). */
internal fun mergeQueueLabel(queue: PrMergeQueue): String {
    val state = when (queue.state) {
        PrMergeQueueState.Locked -> l10n("locked", "已锁定")
        PrMergeQueueState.Mergeable -> l10n("ready to merge", "可合并")
        PrMergeQueueState.Queued -> l10n("waiting", "等待中")
        PrMergeQueueState.Unmergeable -> l10n("cannot merge", "无法合并")
        PrMergeQueueState.AwaitingChecks -> l10n("awaiting checks", "等待检查")
    }
    return l10n("Queued (#${queue.position}, $state)", "队列中（#${queue.position}，$state）")
}
