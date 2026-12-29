package com.tajchert.trefoil.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.foldSearchText
import com.tajchert.trefoil.core.model.pinnedFirst
import com.tajchert.trefoil.ui.ProjectTile
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TfMotion
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.rememberAnimationsOff
import com.tajchert.trefoil.ui.tr
import com.tajchert.trefoil.ui.validThreadInstant
import kotlinx.coroutines.launch

internal enum class CommandPaletteGroup(val order: Int, val defaultLimit: Int) {
    CurrentThread(0, 10),
    Navigation(1, 12),
    Threads(2, 8),
    Projects(3, 6),
    Machines(4, 6),
    ;

    val title: String
        get() = when (this) {
            CurrentThread -> l10n("Current thread", "当前对话")
            Navigation -> l10n("Actions & navigation", "操作与导航")
            Threads -> l10n("Recent threads", "最近对话")
            Projects -> l10n("New thread in project", "按项目新建对话")
            Machines -> l10n("Switch machine", "切换设备")
        }
}

internal data class CommandPaletteItem(
    val id: String,
    val group: CommandPaletteGroup,
    val title: String,
    val subtitle: String? = null,
    val keywords: String = "",
    val icon: ImageVector? = null,
    val projectTileKey: String? = null,
    val shortcutBadge: String? = null,
    val priority: Int = 0,
    val keepOpenForSideChat: Boolean = false,
    val onExecute: () -> Unit,
)

private sealed interface PaletteRow {
    data class Header(val group: CommandPaletteGroup) : PaletteRow
    data class Item(val item: CommandPaletteItem, val flatIndex: Int) : PaletteRow
}

internal class CommandPaletteActions(
    val onFindInConversation: (() -> Unit)? = null,
    val onExportMarkdown: (() -> Unit)? = null,
    val onOpenChanges: (() -> Unit)? = null,
    val onOpenFiles: (() -> Unit)? = null,
    val onOpenPullRequests: (() -> Unit)? = null,
    val onOpenIssues: (() -> Unit)? = null,
    val onStartSideChat: ((String) -> Unit)? = null,
    val onNewThread: (() -> Unit)? = null,
    val onNewThreadInProject: (String) -> Unit = {},
    val onOpenInbox: () -> Unit = {},
    val onOpenScreens: (() -> Unit)? = null,
    val onOpenServers: (() -> Unit)? = null,
    val onOpenUsage: (() -> Unit)? = null,
    val onOpenMcpServers: (() -> Unit)? = null,
    val onOpenSettings: () -> Unit = {},
    val onOpenShortcuts: () -> Unit = {},
    val onSelectThread: (String) -> Unit = {},
    val onSwitchMachine: (SavedEnvironment) -> Unit = {},
)

private const val MAX_SEARCH_RESULTS = 42
private val BOUNDARY_MARKERS = listOf(" ", "-", "_", "/", ".", ":")

/**
 * Mirrors `scoreQueryMatch` + `scoreSubsequenceMatch` from `core/model/ComposerCommands.kt`
 * (which is `internal` to `:core:model`) while reusing public [foldSearchText].
 */
private fun scorePaletteField(
    raw: String,
    query: String,
    exactBase: Int,
    prefixBase: Int,
    boundaryBase: Int,
    includesBase: Int,
    fuzzyBase: Int?,
): Int? {
    if (raw.isEmpty() || query.isEmpty()) return null
    val value = foldSearchText(raw)
    if (value.isEmpty()) return null
    if (value == query) return exactBase
    val penalty = minOf(64, maxOf(0, value.length - query.length))
    if (value.startsWith(query)) return prefixBase + penalty
    BOUNDARY_MARKERS.mapNotNull { marker ->
        value.indexOf(marker + query).takeIf { it >= 0 }?.plus(marker.length)
    }.minOrNull()?.let { return boundaryBase + it * 2 + penalty }
    val idx = value.indexOf(query)
    if (idx >= 0) return includesBase + idx * 2 + penalty
    if (fuzzyBase != null) {
        scorePaletteSubsequence(value, query)?.let { return fuzzyBase + it }
    }
    return null
}

private fun scorePaletteSubsequence(value: String, query: String): Int? {
    var qIdx = 0
    var qCp = query.codePointAt(0)
    var first = -1
    var prev = -1
    var gaps = 0
    var vIdx = 0
    while (vIdx < value.length) {
        val cp = value.codePointAt(vIdx)
        val step = Character.charCount(cp)
        if (cp == qCp) {
            if (first == -1) first = vIdx
            if (prev != -1) gaps += vIdx - prev - 1
            prev = vIdx + step - 1
            qIdx += step
            if (qIdx == query.length) {
                val span = prev - first + 1 - query.length
                return first * 2 + gaps * 3 + span + minOf(64, value.length - query.length)
            }
            qCp = query.codePointAt(qIdx)
        }
        vIdx += step
    }
    return null
}

internal fun scoreCommandPaletteItem(item: CommandPaletteItem, rawQuery: String): Int? {
    val folded = foldSearchText(rawQuery.trim())
    if (folded.isEmpty()) return 0
    val tokens = folded.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return 0
    var total = 0
    for (token in tokens) {
        val titleScore = scorePaletteField(item.title, token, 0, 4, 8, 14, fuzzyBase = 110)
        val subtitleScore = item.subtitle?.let {
            scorePaletteField(it, token, 22, 26, 30, 36, fuzzyBase = 150)
        }
        val keywordScore = scorePaletteField(item.keywords, token, 18, 22, 26, 32, fuzzyBase = 160)
        val best = listOfNotNull(titleScore, subtitleScore, keywordScore).minOrNull() ?: return null
        total += best
    }
    return total + item.group.order
}

private fun threadRecency(thread: ThreadSummary): Long =
    validThreadInstant(thread.updatedAt ?: thread.latestRunCompletedAt ?: thread.createdAt) ?: 0L

internal fun buildCommandPaletteItems(
    state: ClientState,
    savedEnvironments: List<SavedEnvironment>,
    hasActiveThread: Boolean,
    actions: CommandPaletteActions,
    isChinese: Boolean = l10n("0", "1") == "1",
): List<CommandPaletteItem> = buildList {
    fun text(en: String, zh: String): String = if (isChinese) zh else en
    if (hasActiveThread && state.selectedThreadId != null) {
        actions.onFindInConversation?.let { onFind ->
            add(
                CommandPaletteItem(
                    id = "thread:find",
                    group = CommandPaletteGroup.CurrentThread,
                    title = text("Find in conversation", "在对话中查找"),
                    subtitle = text("Search messages in the current thread", "搜索当前对话中的消息内容"),
                    keywords = "find search message grep 搜索 查找 消息",
                    icon = TfIcons.Search,
                    shortcutBadge = shortcutHint(ShortcutId.FindInThread),
                    priority = 0,
                    onExecute = onFind,
                ),
            )
        }
        if (state.messages.isNotEmpty()) {
            actions.onExportMarkdown?.let { onExport ->
                add(
                    CommandPaletteItem(
                        id = "thread:export-md",
                        group = CommandPaletteGroup.CurrentThread,
                        title = text("Export conversation as Markdown", "导出当前对话为 Markdown"),
                        subtitle = text("Save or share the active transcript", "保存或分享当前对话全文"),
                        keywords = "export markdown md save download transcript 导出 下载 保存",
                        icon = TfIcons.File,
                        priority = 1,
                        onExecute = onExport,
                    ),
                )
            }
        }
        actions.onOpenChanges?.let { onChanges ->
            add(
                CommandPaletteItem(
                    id = "thread:changes",
                    group = CommandPaletteGroup.CurrentThread,
                    title = text("View Changes (Diff)", "查看代码变更"),
                    subtitle = text("Inspect file diffs and checkpoints", "查看文件差异与检查点"),
                    keywords = "diff changes git patch review 变更 差异",
                    icon = TfIcons.Changes,
                    priority = 2,
                    onExecute = onChanges,
                ),
            )
        }
        actions.onOpenFiles?.let { onFiles ->
            add(
                CommandPaletteItem(
                    id = "thread:files",
                    group = CommandPaletteGroup.CurrentThread,
                    title = text("Browse Workspace Files", "浏览工作区文件"),
                    subtitle = text("Open files in the current workspace", "打开当前项目工作区中的文件"),
                    keywords = "files browse explorer workspace tree 文件 浏览 目录",
                    icon = TfIcons.Folder,
                    priority = 3,
                    onExecute = onFiles,
                ),
            )
        }
        actions.onOpenPullRequests?.let { onPr ->
            add(
                CommandPaletteItem(
                    id = "thread:prs",
                    group = CommandPaletteGroup.CurrentThread,
                    title = text("View Pull Requests", "查看 Pull Requests"),
                    subtitle = text("Browse pull requests and review status", "查看 PR 列表与审核状态"),
                    keywords = "pr pull request github gitlab review 拉取请求",
                    icon = TfIcons.PullRequest,
                    priority = 4,
                    onExecute = onPr,
                ),
            )
        }
        actions.onOpenIssues?.let { onIssues ->
            add(
                CommandPaletteItem(
                    id = "thread:issues",
                    group = CommandPaletteGroup.CurrentThread,
                    title = text("View Issues", "查看议题"),
                    subtitle = text("Open project issues tracker", "打开项目议题列表"),
                    keywords = "issues bugs tickets tracker 议题",
                    icon = TfIcons.Issues,
                    priority = 5,
                    onExecute = onIssues,
                ),
            )
        }
        if (state.sideChatsSupported && actions.onStartSideChat != null) {
            add(
                CommandPaletteItem(
                    id = "thread:side-chat",
                    group = CommandPaletteGroup.CurrentThread,
                    title = text("New Side Chat", "新建侧边副聊"),
                    subtitle = text("Ask a quick /side question without interrupting", "发起不打断主线的旁支提问"),
                    keywords = "side btw branch chat fork question 副聊 旁支",
                    icon = TfIcons.Fork,
                    priority = 6,
                    keepOpenForSideChat = true,
                    onExecute = {},
                ),
            )
        }
    }

    actions.onNewThread?.let { onNew ->
        add(
            CommandPaletteItem(
                id = "nav:new-thread",
                group = CommandPaletteGroup.Navigation,
                title = text("New conversation", "新建对话"),
                subtitle = text("Start a fresh thread in any project", "在任意项目中发起新对话"),
                keywords = "new create thread conversation chat 新建 创建 对话",
                icon = TfIcons.Plus,
                shortcutBadge = shortcutHint(ShortcutId.NewThread),
                priority = 0,
                onExecute = onNew,
            ),
        )
    }
    add(
        CommandPaletteItem(
            id = "nav:inbox",
            group = CommandPaletteGroup.Navigation,
            title = text("Multi-machine Inbox", "打开收件箱"),
            subtitle = text("Check updates and approvals across machines", "查看跨设备通知与待处理请求"),
            keywords = "inbox notifications approvals multi machine 收件箱 通知 待处理",
            icon = TfIcons.Inbox,
            priority = 1,
            onExecute = actions.onOpenInbox,
        ),
    )
    actions.onOpenScreens?.let { onScreens ->
        add(
            CommandPaletteItem(
                id = "nav:screens",
                group = CommandPaletteGroup.Navigation,
                title = text("Remote Screens", "打开远程屏幕"),
                subtitle = text("Open live browser and desktop streams", "查看远程浏览器与屏幕会话"),
                keywords = "screens remote browser display vnc 屏幕 远程 浏览器",
                icon = TfIcons.Screens,
                shortcutBadge = shortcutHint(ShortcutId.GoScreens),
                priority = 2,
                onExecute = onScreens,
            ),
        )
    }
    actions.onOpenServers?.let { onServers ->
        add(
            CommandPaletteItem(
                id = "nav:servers",
                group = CommandPaletteGroup.Navigation,
                title = text("Port Forwards", "打开端口转发"),
                subtitle = text("Manage dev servers and forwarded previews", "管理开发服务与端口转发"),
                keywords = "ports forwards dev servers localhost preview 端口 转发 服务",
                icon = TfIcons.Globe,
                shortcutBadge = shortcutHint(ShortcutId.GoServers),
                priority = 3,
                onExecute = onServers,
            ),
        )
    }
    actions.onOpenUsage?.let { onUsage ->
        add(
            CommandPaletteItem(
                id = "nav:usage",
                group = CommandPaletteGroup.Navigation,
                title = text("Usage & Limits", "打开用量统计"),
                subtitle = text("View provider quotas and token consumption", "查看额度限制与用量统计"),
                keywords = "usage limits quota tokens cost billing 用量 额度 统计",
                icon = TfIcons.Gauge,
                shortcutBadge = shortcutHint(ShortcutId.GoUsage),
                priority = 4,
                onExecute = onUsage,
            ),
        )
    }
    actions.onOpenMcpServers?.let { onMcp ->
        add(
            CommandPaletteItem(
                id = "nav:mcp",
                group = CommandPaletteGroup.Navigation,
                title = text("MCP Servers", "打开 MCP 服务管理"),
                subtitle = text("Configure Model Context Protocol servers", "管理 MCP 扩展工具与服务"),
                keywords = "mcp server tools plugins protocol 服务 插件 工具",
                icon = TfIcons.Wrench,
                priority = 5,
                onExecute = onMcp,
            ),
        )
    }
    add(
        CommandPaletteItem(
            id = "nav:settings",
            group = CommandPaletteGroup.Navigation,
            title = text("Settings", "打开设置"),
            subtitle = text("Appearance, connections, and preferences", "外观、连接与偏好设置"),
            keywords = "settings preferences theme config 设置 偏好 主题",
            icon = TfIcons.Settings,
            shortcutBadge = shortcutHint(ShortcutId.OpenSettings),
            priority = 6,
            onExecute = actions.onOpenSettings,
        ),
    )
    add(
        CommandPaletteItem(
            id = "nav:shortcuts",
            group = CommandPaletteGroup.Navigation,
            title = text("Keyboard shortcuts", "查看键盘快捷键"),
            subtitle = text("Browse all hotkeys and navigation chords", "查看全部快捷键与操作组合"),
            keywords = "? shortcuts hotkeys keyboard help keymap 快捷键 帮助",
            icon = TfIcons.Key,
            shortcutBadge = shortcutHint(ShortcutId.ShowShortcuts) ?: "?",
            priority = 7,
            onExecute = actions.onOpenShortcuts,
        ),
    )

    val projectsById = state.projects.associateBy { it.id }
    val activeThreads = state.threads
        .filter { it.deletedAt == null && !it.archived && it.archivedAt == null }
        .sortedByDescending(::threadRecency)
    activeThreads.forEachIndexed { idx, thread ->
        val projectTitle = projectsById[thread.projectId]?.title
        val branch = thread.branch?.takeIf { it.isNotBlank() }
        val subtitle = listOfNotNull(projectTitle, branch).joinToString(" · ").takeIf { it.isNotEmpty() }
        val threadTitle = thread.title.ifBlank { text("Untitled conversation", "无标题对话") }
        add(
            CommandPaletteItem(
                id = "thread-jump:${thread.id}",
                group = CommandPaletteGroup.Threads,
                title = threadTitle,
                subtitle = subtitle,
                keywords = listOfNotNull(projectTitle, branch, thread.model, "thread jump 对话").joinToString(" "),
                icon = TfIcons.Threads,
                priority = idx,
                onExecute = { actions.onSelectThread(thread.id) },
            ),
        )
    }

    state.projects.filter { !it.isScratch }.forEachIndexed { idx, project ->
        val name = project.title.ifBlank { project.path.substringAfterLast('/').ifBlank { project.id } }
        add(
            CommandPaletteItem(
                id = "project-new:${project.id}",
                group = CommandPaletteGroup.Projects,
                title = text("New thread in $name", "在 $name 中新建对话"),
                subtitle = project.path.takeIf { it.isNotBlank() },
                keywords = "$name project new create 项目 新建",
                projectTileKey = name,
                priority = idx,
                onExecute = { actions.onNewThreadInProject(project.id) },
            ),
        )
    }

    if (savedEnvironments.size > 1) {
        val currentEnvId = state.environment?.id
        savedEnvironments.pinnedFirst()
            .filter { it.id != currentEnvId }
            .forEachIndexed { idx, env ->
                add(
                    CommandPaletteItem(
                        id = "machine:${env.id}",
                        group = CommandPaletteGroup.Machines,
                        title = text("Switch to ${env.name}", "切换到设备 ${env.name}"),
                        subtitle = if (env.ssh != null) "SSH · ${env.ssh?.host.orEmpty()}" else env.baseUrl,
                        keywords = "${env.name} machine switch environment host 设备 切换 环境",
                        icon = if (env.ssh != null) TfIcons.Laptop else TfIcons.Desktop,
                        priority = idx,
                        onExecute = { actions.onSwitchMachine(env) },
                    ),
                )
            }
    }
}

private val PaletteShape = RoundedCornerShape(18.dp)
private val PaletteRowShape = RoundedCornerShape(11.dp)
private val PaletteKeyCapShape = RoundedCornerShape(5.dp)
private val PaletteExitSpring = spring<Float>(dampingRatio = 0.94f, stiffness = 620f)
private val PaletteHighlightSpring = spring<Color>(dampingRatio = 0.88f, stiffness = 640f)

/**
 * Desktop-style T3 Code `Cmd/Ctrl+K` Command Palette overlay.
 * Shared across Android and Desktop with zero `android.*` dependencies.
 */
@Composable
internal fun CommandPaletteOverlay(
    state: ClientState,
    savedEnvironments: List<SavedEnvironment>,
    hasActiveThread: Boolean,
    actions: CommandPaletteActions,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val scope = rememberCoroutineScope()
    val latestDismiss by rememberUpdatedState(onDismiss)
    val progress = remember { Animatable(if (animationsOff) 1f else 0f) }
    var dismissing by remember { mutableStateOf(false) }

    LaunchedEffect(animationsOff) {
        if (dismissing) return@LaunchedEffect
        if (animationsOff) {
            progress.snapTo(1f)
        } else {
            progress.animateTo(1f, TfMotion.TelegramSheetSpring)
        }
    }

    fun closeAnimated(afterClose: (() -> Unit)? = null) {
        if (dismissing) return
        dismissing = true
        if (animationsOff) {
            latestDismiss()
            afterClose?.invoke()
            return
        }
        scope.launch {
            progress.animateTo(0f, PaletteExitSpring)
            latestDismiss()
            afterClose?.invoke()
        }
    }

    var query by remember { mutableStateOf("") }
    var sideChatMode by remember { mutableStateOf(false) }
    var sideChatQuestion by remember { mutableStateOf("") }
    var highlightedIndex by remember { mutableIntStateOf(0) }

    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()

    val isChinese = tr("0", "1") == "1"
    val allItems = remember(state, savedEnvironments, hasActiveThread, actions, isChinese) {
        buildCommandPaletteItems(
            state = state,
            savedEnvironments = savedEnvironments,
            hasActiveThread = hasActiveThread,
            actions = actions,
            isChinese = isChinese,
        )
    }

    val isSearching = query.isNotBlank()
    val flatItems: List<CommandPaletteItem> = remember(allItems, query) {
        if (!isSearching) {
            CommandPaletteGroup.entries.flatMap { group ->
                allItems
                    .filter { it.group == group }
                    .sortedBy { it.priority }
                    .take(group.defaultLimit)
            }
        } else {
            allItems
                .mapNotNull { item ->
                    scoreCommandPaletteItem(item, query)?.let { score -> item to score }
                }
                .sortedWith(compareBy({ it.second }, { it.first.group.order }, { it.first.priority }))
                .take(MAX_SEARCH_RESULTS)
                .map { it.first }
        }
    }

    val rows: List<PaletteRow> = remember(flatItems, isSearching) {
        if (isSearching) {
            flatItems.mapIndexed { idx, item -> PaletteRow.Item(item, idx) }
        } else {
            buildList {
                var lastGroup: CommandPaletteGroup? = null
                flatItems.forEachIndexed { idx, item ->
                    if (item.group != lastGroup) {
                        add(PaletteRow.Header(item.group))
                        lastGroup = item.group
                    }
                    add(PaletteRow.Item(item, idx))
                }
            }
        }
    }

    val safeHighlight = if (flatItems.isEmpty()) -1 else highlightedIndex.coerceIn(0, flatItems.lastIndex)

    LaunchedEffect(query) {
        highlightedIndex = 0
        if (rows.isNotEmpty()) listState.scrollToItem(0)
    }

    LaunchedEffect(safeHighlight, rows) {
        if (safeHighlight < 0) return@LaunchedEffect
        val rowIndex = rows.indexOfFirst { it is PaletteRow.Item && it.flatIndex == safeHighlight }
        if (rowIndex >= 0) {
            val info = listState.layoutInfo
            val fullyVisible = info.visibleItemsInfo.any {
                it.index == rowIndex &&
                    it.offset >= info.viewportStartOffset &&
                    it.offset + it.size <= info.viewportEndOffset
            }
            if (!fullyVisible) listState.animateScrollToItem(rowIndex)
        }
    }

    LaunchedEffect(sideChatMode) {
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
    }

    fun executeItem(item: CommandPaletteItem) {
        if (item.keepOpenForSideChat && actions.onStartSideChat != null) {
            sideChatMode = true
            sideChatQuestion = ""
            return
        }
        closeAnimated { item.onExecute() }
    }

    fun submitSideChat() {
        val question = sideChatQuestion.trim()
        val start = actions.onStartSideChat ?: return
        if (question.isEmpty()) return
        closeAnimated { start(question) }
    }

    PlatformBackHandler(enabled = true) {
        if (sideChatMode) sideChatMode = false else closeAnimated()
    }

    val handleKeyEvent: (KeyEvent) -> Boolean = { event ->
        if (event.type != KeyEventType.KeyDown) {
            false
        } else {
            val chordId = shortcutFor(event)?.id
            when {
                chordId == ShortcutId.CommandPalette -> {
                    closeAnimated()
                    true
                }
                event.key == Key.Escape -> {
                    if (sideChatMode) sideChatMode = false else closeAnimated()
                    true
                }
                sideChatMode && (event.key == Key.Enter || event.key == Key.NumPadEnter) -> {
                    submitSideChat()
                    true
                }
                !sideChatMode && event.key == Key.DirectionDown -> {
                    if (flatItems.isNotEmpty()) {
                        highlightedIndex = (safeHighlight + 1) % flatItems.size
                    }
                    true
                }
                !sideChatMode && event.key == Key.DirectionUp -> {
                    if (flatItems.isNotEmpty()) {
                        highlightedIndex = if (safeHighlight <= 0) flatItems.lastIndex else safeHighlight - 1
                    }
                    true
                }
                !sideChatMode && (event.key == Key.Enter || event.key == Key.NumPadEnter) -> {
                    flatItems.getOrNull(safeHighlight)?.let(::executeItem)
                    true
                }
                else -> false
            }
        }
    }

    val isDesktop = LocalDesktopWindowChrome.current != null
    val backdropColor = c.scrim.copy(alpha = c.scrim.alpha * if (c.isDark) 0.92f else 0.78f)
    val surfaceColor = c.s2.copy(alpha = if (c.hasBackdrop) 0.92f else 0.97f)
    val borderColor = c.line.copy(alpha = if (c.isDark) 0.92f else 0.85f)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .drawBehind {
                val a = progress.value.coerceIn(0f, 1f)
                if (a > 0f) drawRect(backdropColor.copy(alpha = backdropColor.alpha * a))
            }
            .testTag("command-palette-overlay")
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { closeAnimated() },
            ),
        contentAlignment = Alignment.TopCenter,
    ) {
        val topPadding = (maxHeight * 0.10f).coerceIn(12.dp, 88.dp)
        val maxCardHeight = minOf(460.dp, (maxHeight - topPadding - 16.dp).coerceAtLeast(140.dp))

        Surface(
            modifier = Modifier
                .imePadding()
                .padding(top = topPadding, start = 16.dp, end = 16.dp, bottom = 16.dp)
                .widthIn(min = 280.dp, max = 580.dp)
                .fillMaxWidth()
                .heightIn(max = maxCardHeight)
                .graphicsLayer {
                    val p = progress.value
                    val clamped = p.coerceIn(0f, 1f)
                    val scale = 0.96f + 0.04f * p
                    alpha = clamped
                    scaleX = scale
                    scaleY = scale
                    translationY = (1f - p) * -14.dp.toPx()
                }
                .onPreviewKeyEvent(handleKeyEvent)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = PaletteShape,
            color = surfaceColor,
            contentColor = c.text,
            border = BorderStroke(if (isDesktop) 1.dp else 0.5.dp, borderColor),
            shadowElevation = if (isDesktop) 0.dp else 20.dp,
        ) {
            Column(Modifier.fillMaxWidth()) {
                // Top input header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = if (sideChatMode) TfIcons.Fork else TfIcons.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = if (sideChatMode) c.accent else c.muted,
                    )
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        val activeText = if (sideChatMode) sideChatQuestion else query
                        if (activeText.isEmpty()) {
                            Text(
                                text = if (sideChatMode) {
                                    tr("Ask a side question…", "输入旁支对话问题…")
                                } else {
                                    tr("Type a command, thread, project, or machine…", "输入命令、对话、项目或设备…")
                                },
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                color = c.muted.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = activeText,
                            onValueChange = { value ->
                                if (sideChatMode) sideChatQuestion = value else query = value
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 15.sp,
                                color = c.text,
                            ),
                            cursorBrush = SolidColor(c.accent),
                            keyboardOptions = KeyboardOptions(
                                imeAction = if (sideChatMode) ImeAction.Send else ImeAction.Go,
                            ),
                            keyboardActions = KeyboardActions(
                                onSend = { if (sideChatMode) submitSideChat() },
                                onGo = {
                                    if (!sideChatMode) flatItems.getOrNull(safeHighlight)?.let(::executeItem)
                                },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .testTag("command-palette-input"),
                        )
                    }
                    if (sideChatMode || query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable {
                                    if (sideChatMode) {
                                        if (sideChatQuestion.isNotEmpty()) sideChatQuestion = "" else sideChatMode = false
                                    } else {
                                        query = ""
                                    }
                                }
                                .handPointer(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(TfIcons.Close, tr("Clear", "清除"), Modifier.size(14.dp), tint = c.muted)
                        }
                    } else {
                        PaletteKeyBadge(shortcutHint(ShortcutId.CommandPalette) ?: "⌘K")
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = borderColor)

                if (sideChatMode) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr("New Side Chat", "新建侧边副聊"),
                            style = TrefoilType.rowTitle.copy(fontSize = 14.sp),
                            color = c.text,
                        )
                        Text(
                            text = tr(
                                "Press Enter to launch this side question alongside the active thread without interrupting the main run.",
                                "按回车键在当前对话旁发起独立副聊提问，不会打断主线执行。",
                            ),
                            style = TrefoilType.meta,
                            color = c.muted,
                        )
                    }
                } else if (flatItems.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tr("No matching commands or threads", "未找到匹配的命令、对话或设备"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.muted,
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        itemsIndexed(
                            items = rows,
                            key = { _, row ->
                                when (row) {
                                    is PaletteRow.Header -> "hdr:${row.group.name}"
                                    is PaletteRow.Item -> row.item.id
                                }
                            },
                        ) { _, row ->
                            when (row) {
                                is PaletteRow.Header -> {
                                    Text(
                                        text = row.group.title.uppercase(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 4.dp)
                                            .semantics { heading() },
                                        style = TrefoilType.section.copy(fontSize = 11.sp),
                                        color = c.muted,
                                    )
                                }
                                is PaletteRow.Item -> {
                                    CommandPaletteRow(
                                        item = row.item,
                                        isSelected = row.flatIndex == safeHighlight,
                                        showGroupLabel = isSearching,
                                        onHover = { highlightedIndex = row.flatIndex },
                                        onClick = { executeItem(row.item) },
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = borderColor)

                // Footer keyboard hint bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .background(c.s1.copy(alpha = if (c.isDark) 0.45f else 0.55f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (sideChatMode) {
                        PaletteHintPair("↵", tr("Ask", "发送"))
                        PaletteHintPair("Esc", tr("Back", "返回"))
                    } else {
                        PaletteHintPair("↑↓", tr("Select", "选择"))
                        PaletteHintPair("↵", tr("Run", "执行"))
                        PaletteHintPair("Esc", tr("Close", "关闭"))
                    }
                    Spacer(Modifier.weight(1f))
                    if (!sideChatMode && flatItems.isNotEmpty() && isSearching) {
                        Text(
                            text = l10n("${flatItems.size} results", "${flatItems.size} 项结果"),
                            style = TrefoilType.meta.copy(fontSize = 11.sp),
                            color = c.muted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CommandPaletteRow(
    item: CommandPaletteItem,
    isSelected: Boolean,
    showGroupLabel: Boolean,
    onHover: () -> Unit,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    LaunchedEffect(hovered) {
        if (hovered) onHover()
    }
    val rowBg = animateColorAsState(
        targetValue = if (isSelected) c.accentSoft.copy(alpha = if (c.isDark) 0.85f else 0.92f) else Color.Transparent,
        animationSpec = PaletteHighlightSpring,
        label = "paletteRowBg",
    )
    val titleColor = if (isSelected) c.text else c.text.copy(alpha = 0.94f)
    val iconTint = if (isSelected) c.accent else c.muted

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(PaletteRowShape)
            .drawBehind {
                val bg = rowBg.value
                if (bg.alpha > 0.004f) {
                    drawRoundRect(color = bg, cornerRadius = CornerRadius(11.dp.toPx()))
                }
            }
            .hoverable(interaction)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .handPointer()
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .semantics {
                selected = isSelected
                contentDescription = listOfNotNull(item.title, item.subtitle).joinToString(", ")
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (item.projectTileKey != null) {
            ProjectTile(title = item.projectTileKey, size = 24.dp, key = item.projectTileKey, capFontScale = true)
        } else {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (isSelected) c.accent.copy(alpha = 0.14f) else c.s3.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = item.icon ?: TfIcons.Sparkle,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = iconTint,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 14.sp,
                ),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            item.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                Text(
                    text = sub,
                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showGroupLabel) {
            Text(
                text = item.group.title,
                style = TrefoilType.meta.copy(fontSize = 11.sp),
                color = c.muted.copy(alpha = 0.8f),
                maxLines = 1,
            )
        }
        item.shortcutBadge?.let { badge ->
            PaletteKeyBadge(badge, active = isSelected)
        }
    }
}

@Composable
private fun PaletteHintPair(keys: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        PaletteKeyBadge(keys)
        Text(
            text = label,
            style = TrefoilType.meta.copy(fontSize = 11.sp),
            color = Tf.colors.muted,
        )
    }
}

@Composable
private fun PaletteKeyBadge(text: String, active: Boolean = false) {
    val c = Tf.colors
    Surface(
        shape = PaletteKeyCapShape,
        color = if (active) c.s1.copy(alpha = 0.9f) else c.s3.copy(alpha = 0.72f),
        contentColor = if (active) c.text else c.muted,
        border = BorderStroke(0.5.dp, c.line),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            style = TrefoilType.meta.copy(fontSize = 11.sp, lineHeight = 13.sp),
            maxLines = 1,
        )
    }
}
