/* Files browser layout adapted from T3 Code mobile `features/files` (`FilesScreen.tsx`, `FileScreen.tsx`) (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.files

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.tajchert.trefoil.ui.platform.collectAsPlatformState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tajchert.trefoil.core.model.WorkspaceEntry
import com.tajchert.trefoil.core.model.WorkspaceFileKind
import com.tajchert.trefoil.core.model.WorkspaceFilesFailure
import com.tajchert.trefoil.core.model.flattenWorkspaceTree
import com.tajchert.trefoil.core.model.workspaceFileKind
import com.tajchert.trefoil.core.model.workspaceFileMention
import com.tajchert.trefoil.ui.ArtifactsFilesSegmentedBar
import com.tajchert.trefoil.ui.CODE_LINE_HIGHLIGHT_MAX_CHARS
import com.tajchert.trefoil.ui.MarkdownContent
import com.tajchert.trefoil.ui.Md3ContainedLoadingIndicator
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TfMotion
import com.tajchert.trefoil.ui.TrefoilColors
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.highlightCodeLine
import com.tajchert.trefoil.ui.htmlrender.HtmlRenderNetworkAccess
import com.tajchert.trefoil.ui.htmlrender.HtmlRenderWebView
import com.tajchert.trefoil.ui.htmlrender.htmlRenderTheme
import com.tajchert.trefoil.ui.languageFromFilePath
import com.tajchert.trefoil.ui.rememberAnimationsOff
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 源码行数切片超过该字符阈值时切换至后台线程切分，避免首帧主线程卡顿。 */
private const val FILES_CODE_ASYNC_THRESHOLD_CHARS = 40_000

/** 超过该字符数的文件禁用行级语法着色，保持大文件首屏与滚动丝滑。 */
private const val FILES_SYNTAX_HIGHLIGHT_MAX_CHARS = 120_000

/** Markdown 超过该字符数时默认以源码展示（用户仍可手动切换预览），防止超大文档全量组合掉帧。 */
private const val FILES_MARKDOWN_DEFAULT_SOURCE_CHARS = 80_000

/**
 * 单个对话的工作区文件浏览器全屏弹窗：包含目录树/搜索页与文件预览页。
 * 只读访问；[onAddToDraft] 会收到文件的 `@"path"` 引用，由调用方插入输入框草稿。
 */
@Composable
internal fun WorkspaceFilesHost(
    controller: WorkspaceFilesController,
    connected: Boolean,
    workspaceName: String,
    onAddToDraft: (mention: String) -> Unit,
    onClose: () -> Unit,
    artifactCount: Int = 0,
    onSwitchToArtifacts: (() -> Unit)? = null,
    onSwitchToChanges: (() -> Unit)? = null,
) {
    DisposableEffect(controller) {
        controller.start()
        onDispose { controller.close() }
    }
    val tree by controller.tree.collectAsPlatformState()
    val preview by controller.preview.collectAsPlatformState()
    val c = Tf.colors
    Dialog(
        onDismissRequest = { if (preview != null) controller.closeFile() else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = if (c.hasBackdrop) c.sheet else c.bg,
            contentColor = c.text,
        ) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                val open = preview
                if (open == null) {
                    FilesTreeScreen(
                        tree = tree,
                        connected = connected,
                        workspaceName = workspaceName,
                        onClose = onClose,
                        onRefresh = controller::refresh,
                        onQuery = controller::search,
                        onToggle = controller::toggle,
                        onRetry = controller::retry,
                        onOpenFile = controller::openFile,
                        artifactCount = artifactCount,
                        onSwitchToArtifacts = onSwitchToArtifacts,
                        onSwitchToChanges = onSwitchToChanges,
                    )
                } else {
                    FilePreviewScreen(
                        preview = open,
                        connected = connected,
                        onBack = controller::closeFile,
                        onRetry = controller::retryPreview,
                        onAddToDraft = { workspaceFileMention(open.path)?.let(onAddToDraft) },
                        onAddMention = onAddToDraft,
                    )
                }
            }
        }
    }
}

/* ---------- 界面 1：目录树与搜索 ---------- */

@Composable
internal fun ColumnScope.FilesTreeScreen(
    tree: FilesTreeState,
    connected: Boolean,
    workspaceName: String,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onQuery: (String) -> Unit,
    onToggle: (String) -> Unit,
    onRetry: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    artifactCount: Int = 0,
    onSwitchToArtifacts: (() -> Unit)? = null,
    onSwitchToChanges: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val barBg = if (c.hasBackdrop) c.s1.copy(alpha = 0.88f) else c.s1
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).background(barBg).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TfIconButton(TfIcons.Close, tr("Close files", "关闭文件浏览器"), onClose, tint = c.text)
        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            Text(tr("Files", "文件"), style = TrefoilType.rowTitle, color = c.text, maxLines = 1)
            Text(
                workspaceName,
                style = TrefoilType.mono.copy(fontSize = 11.sp),
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TfIconButton(TfIcons.Refresh, tr("Refresh files", "刷新文件"), onRefresh, enabled = connected, tint = if (connected) c.text else c.muted)
    }
    HorizontalDivider(color = c.line.copy(alpha = 0.65f))
    if ((artifactCount > 0 && onSwitchToArtifacts != null) || onSwitchToChanges != null) {
        ArtifactsFilesSegmentedBar(
            filesSelected = true,
            artifactCount = artifactCount,
            onSelectArtifacts = onSwitchToArtifacts,
            onSelectChanges = onSwitchToChanges,
            onSelectFiles = {},
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp),
        )
    }
    if (!connected) NoticeBanner(tr("Offline. Reconnect to browse files.", "当前已离线，重新连接后可浏览文件。"))
    FilesSearchField(tree.query, onQuery)
    val trimmed = tree.query.trim()
    when {
        trimmed.isNotEmpty() -> SearchResults(tree, onOpenFile, onNarrow = onQuery)
        else -> TreeList(tree, onToggle, onRetry, onOpenFile)
    }
}

@Composable
private fun FilesSearchField(query: String, onQuery: (String) -> Unit) {
    val c = Tf.colors
    val fieldBg = if (c.hasBackdrop) c.s2.copy(alpha = 0.88f) else c.s2
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(fieldBg)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(TfIcons.Search, null, Modifier.size(18.dp), tint = c.muted)
        Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = TrefoilType.preview.copy(color = c.text, fontSize = 14.sp),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text(
                            tr("Search files…", "搜索文件…"),
                            style = TrefoilType.preview.copy(fontSize = 14.sp),
                            color = c.muted,
                        )
                    }
                    inner()
                },
            )
        }
        if (query.isNotEmpty()) {
            TfIconButton(TfIcons.Close, tr("Clear search", "清除搜索"), { onQuery("") }, iconSize = 18.dp, tint = c.muted)
        }
    }
}

@Composable
private fun TreeList(
    tree: FilesTreeState,
    onToggle: (String) -> Unit,
    onRetry: (String) -> Unit,
    onOpenFile: (String) -> Unit,
) {
    val c = Tf.colors
    val rows = remember(tree.directories, tree.expanded, tree.loading) {
        flattenWorkspaceTree(tree.directories, tree.expanded, tree.loading)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        tree.errors[""]?.let { failure ->
            item(key = "root-error", contentType = "error") { RetryRow(failure, depth = 0) { onRetry("") } }
        }
        if (tree.errors[""] == null && !tree.rootLoaded) {
            item(key = "root-loading", contentType = "loading") {
                CenteredState(message = tr("Loading workspace files…", "正在加载工作区文件…")) {
                    Md3ContainedLoadingIndicator()
                }
            }
        }
        if (tree.rootLoaded && rows.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                CenteredState(
                    message = tr("This workspace has no files yet.", "当前工作区暂无文件。"),
                ) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(c.s2),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(TfIcons.Folder, null, Modifier.size(22.dp), tint = c.muted)
                    }
                }
            }
        }
        if (tree.rootLoaded && rows.isNotEmpty()) {
            item(key = "tree-count", contentType = "count") {
                CountHeader(
                    count = rows.size,
                    label = tr("items", "项"),
                    truncated = "" in tree.truncated,
                )
            }
        }
        items(rows, key = { it.entry.path }, contentType = { if (it.entry.isDirectory) "dir" else "file" }) { row ->
            EntryRow(
                entry = row.entry,
                depth = row.depth,
                expanded = row.expanded,
                loading = row.loading,
                onClick = { if (row.entry.isDirectory) onToggle(row.entry.path) else onOpenFile(row.entry.path) },
            )
            tree.errors[row.entry.path]?.let { failure ->
                RetryRow(failure, row.depth + 1) { onRetry(row.entry.path) }
            }
            if (row.entry.isDirectory && row.expanded && row.entry.path in tree.truncated) {
                NoticeBanner(tr("Only part of this folder is listed. Search to find a file.", "仅展示该文件夹的部分内容，可通过搜索查找具体文件。"))
            }
        }
        if ("" in tree.truncated) {
            item(key = "truncated", contentType = "notice") {
                NoticeBanner(tr("Only part of this folder is listed. Search to find a file.", "仅展示该文件夹的部分内容，可通过搜索查找具体文件。"))
            }
        }
    }
}

@Composable
private fun SearchResults(
    tree: FilesTreeState,
    onOpenFile: (String) -> Unit,
    onNarrow: (String) -> Unit,
) {
    val c = Tf.colors
    val results = tree.results
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        when {
            tree.searchError != null -> item(key = "error", contentType = "error") {
                NoticeBanner(tree.searchError.userMessage(), isError = true)
            }
            results == null -> item(key = "searching", contentType = "loading") {
                CenteredState(message = tr("Searching workspace…", "正在搜索工作区…")) {
                    Md3ContainedLoadingIndicator()
                }
            }
            results.isEmpty() -> item(key = "none", contentType = "empty") {
                CenteredState(message = tr("No files match your search.", "未找到匹配的文件。")) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(c.s2),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(TfIcons.Search, null, Modifier.size(22.dp), tint = c.muted)
                    }
                }
            }
            else -> {
                item(key = "search-count", contentType = "count") {
                    CountHeader(
                        count = results.size,
                        label = tr("matches", "个匹配"),
                        truncated = tree.resultsTruncated,
                        searching = tree.searching,
                    )
                }
                items(results, key = { it.path }, contentType = { if (it.isDirectory) "dir" else "file" }) { entry ->
                    // 点击搜索结果中的目录可收窄范围到该目录；点击文件则打开预览。
                    EntryRow(
                        entry = entry,
                        depth = 0,
                        expanded = false,
                        loading = false,
                        showParent = true,
                        onClick = { if (entry.isDirectory) onNarrow(entry.path + "/") else onOpenFile(entry.path) },
                    )
                }
                if (tree.resultsTruncated) {
                    item(key = "more", contentType = "notice") {
                        NoticeBanner(
                            tr(
                                "Showing the first $FILES_SEARCH_LIMIT matches. Refine the search.",
                                "仅显示前 $FILES_SEARCH_LIMIT 个匹配项，请进一步缩小关键词。",
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CountHeader(
    count: Int,
    label: String,
    truncated: Boolean = false,
    searching: Boolean = false,
) {
    val c = Tf.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        RollingNumberText(
            value = count,
            style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = c.muted,
        )
        Text(
            text = if (truncated) "$label · ${tr("partial", "部分")}" else label,
            style = TrefoilType.meta.copy(fontSize = 12.sp),
            color = c.muted,
        )
        if (searching) {
            Spacer(Modifier.width(2.dp))
            Md3MorphingLoadingIndicator(size = 13.dp, color = c.accent)
        }
    }
}

@Composable
private fun EntryRow(
    entry: WorkspaceEntry,
    depth: Int,
    expanded: Boolean,
    loading: Boolean,
    showParent: Boolean = false,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val tint = if (entry.ignored) c.muted else c.text
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(12.dp))
            .handPointer()
            .clickable(onClick = onClick)
            .heightIn(min = 46.dp)
            .padding(start = 10.dp + 16.dp * depth.coerceAtMost(6), end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(if (entry.isDirectory) c.accentSoft.copy(alpha = if (entry.ignored) 0.55f else 0.9f) else c.s2.copy(alpha = 0.75f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (entry.isDirectory) TfIcons.Folder else TfIcons.File,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (entry.isDirectory) c.accent else c.muted,
            )
        }
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(
                text = entry.name,
                style = TrefoilType.preview.copy(color = tint, fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showParent && entry.parent.isNotEmpty()) {
                Text(
                    text = entry.parent,
                    style = TrefoilType.mono.copy(fontSize = 11.sp),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when {
            loading -> Md3MorphingLoadingIndicator(size = 16.dp, color = c.accent)
            entry.isDirectory && !showParent -> Icon(
                imageVector = if (expanded) TfIcons.ChevronDown else TfIcons.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = c.muted,
            )
        }
    }
}

@Composable
private fun RetryRow(failure: WorkspaceFilesFailure, depth: Int, onRetry: () -> Unit) {
    val c = Tf.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp + 16.dp * depth.coerceAtMost(6), end = 12.dp, top = 4.dp, bottom = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.red.copy(alpha = 0.10f))
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(failure.userMessage(), Modifier.weight(1f), style = TrefoilType.meta, color = c.red)
        if (failure != WorkspaceFilesFailure.Offline && failure != WorkspaceFilesFailure.NotAllowed) {
            TextButton(onClick = onRetry) {
                Text(tr("Retry", "重试"), color = c.accent, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun NoticeBanner(text: String, isError: Boolean = false) {
    val c = Tf.colors
    val bg = if (isError) c.red.copy(alpha = 0.11f) else c.amberSoft.copy(alpha = 0.85f)
    val fg = if (isError) c.red else c.text
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = TfIcons.Alert,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = if (isError) c.red else c.amber,
        )
        Text(text, style = TrefoilType.meta.copy(fontSize = 12.sp), color = fg)
    }
}

@Composable
private fun CenteredState(
    message: String,
    icon: @Composable (() -> Unit)? = null,
    action: @Composable () -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icon?.invoke()
        Text(
            message,
            style = TrefoilType.meta,
            color = Tf.colors.muted,
            textAlign = TextAlign.Center,
        )
        action()
    }
}

/* ---------- 界面 2：单文件预览 ---------- */

@Composable
internal fun ColumnScope.FilePreviewScreen(
    preview: FilePreviewState,
    connected: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onAddToDraft: () -> Unit,
    onAddMention: ((mention: String) -> Unit)? = null,
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val animationsOff = rememberAnimationsOff()
    val text = preview as? FilePreviewState.Text
    val tooBigToRender = text != null && forcedSource(text.kind, text.content.contents)
    val defaultSourceForLargeMarkdown = text != null &&
        !tooBigToRender &&
        text.kind == WorkspaceFileKind.Markdown &&
        text.content.contents.length > FILES_MARKDOWN_DEFAULT_SOURCE_CHARS
    var source by remember(preview.path, defaultSourceForLargeMarkdown) { mutableStateOf(defaultSourceForLargeMarkdown) }
    var renderFailed by remember(preview.path) { mutableStateOf(false) }
    var copiedLabel by remember(preview.path) { mutableStateOf<String?>(null) }
    var findOpen by remember(preview.path) { mutableStateOf(false) }
    var findQuery by remember(preview.path) { mutableStateOf("") }
    var findMatchCursor by remember(preview.path) { mutableIntStateOf(0) }
    var matchRowCount by remember(preview.path) { mutableIntStateOf(0) }
    var selectionAnchor by remember(preview.path) { mutableStateOf<Int?>(null) }
    var selectionFocus by remember(preview.path) { mutableStateOf<Int?>(null) }
    var shiftPressed by remember { mutableStateOf(false) }
    val findFocusRequester = remember { FocusRequester() }

    val selectedRange: IntRange? = remember(selectionAnchor, selectionFocus) {
        val a = selectionAnchor ?: return@remember null
        val b = selectionFocus ?: a
        minOf(a, b)..maxOf(a, b)
    }

    LaunchedEffect(copiedLabel) {
        if (copiedLabel != null) {
            delay(1600)
            copiedLabel = null
        }
    }
    LaunchedEffect(findOpen) {
        if (findOpen) {
            runCatching { findFocusRequester.requestFocus() }
        }
    }
    val canToggleSource = text != null && !tooBigToRender && (text.kind == WorkspaceFileKind.Markdown || text.kind == WorkspaceFileKind.Html)
    val showingSource = text != null && (
        source ||
            tooBigToRender ||
            renderFailed ||
            (text.kind != WorkspaceFileKind.Markdown && text.kind != WorkspaceFileKind.Html)
        )
    LaunchedEffect(showingSource) {
        if (!showingSource) {
            findOpen = false
            selectionAnchor = null
            selectionFocus = null
        }
    }
    val goNextMatch: () -> Unit = {
        if (matchRowCount > 0) findMatchCursor = (findMatchCursor + 1) % matchRowCount
    }
    val goPrevMatch: () -> Unit = {
        if (matchRowCount > 0) findMatchCursor = (findMatchCursor - 1 + matchRowCount) % matchRowCount
    }
    val closeFind: () -> Unit = {
        findOpen = false
        findQuery = ""
        findMatchCursor = 0
        matchRowCount = 0
    }
    val barBg = if (c.hasBackdrop) c.s1.copy(alpha = 0.88f) else c.s1
    val fileName = preview.path.substringAfterLast('/')
    val parentDir = preview.path.substringBeforeLast('/', "")
    val pathCopiedText = tr("Path copied", "路径已复制")
    val contentCopiedText = tr("Copied", "已复制")
    val tooLargeCopyText = tr("Selection too large to copy", "选中内容过大，无法复制")
    val language = remember(preview.path) { languageFromFilePath(preview.path) }

    Column(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.key == Key.ShiftLeft || event.key == Key.ShiftRight) {
                    shiftPressed = event.type != KeyEventType.KeyUp
                }
                if (event.type == KeyEventType.KeyDown) {
                    if ((event.isMetaPressed || event.isCtrlPressed) && event.key == Key.F && showingSource) {
                        findOpen = true
                        true
                    } else if (event.key == Key.Escape) {
                        when {
                            findOpen -> {
                                closeFind()
                                true
                            }
                            selectedRange != null -> {
                                selectionAnchor = null
                                selectionFocus = null
                                true
                            }
                            else -> false
                        }
                    } else if (findOpen && event.key == Key.DirectionDown) {
                        goNextMatch()
                        true
                    } else if (findOpen && event.key == Key.DirectionUp) {
                        goPrevMatch()
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).background(barBg).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TfIconButton(TfIcons.Back, tr("Back to files", "返回文件列表"), onBack, tint = c.text)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(fileName, style = TrefoilType.rowTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (parentDir.isNotEmpty()) {
                    Text(
                        parentDir,
                        style = TrefoilType.mono.copy(fontSize = 11.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (showingSource) {
                TfIconButton(
                    icon = TfIcons.Search,
                    label = if (findOpen) tr("Close find", "关闭查找") else tr("Find in file", "文件内查找"),
                    onClick = { if (findOpen) closeFind() else findOpen = true },
                    tint = if (findOpen) c.accent else c.text,
                )
            }
            if (canToggleSource) {
                TextButton(onClick = { source = !source; renderFailed = false }) {
                    Text(
                        if (source) tr("Preview", "预览") else tr("Source", "源码"),
                        color = c.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        HorizontalDivider(color = c.line.copy(alpha = 0.65f))
        AnimatedVisibility(
            visible = findOpen && showingSource,
            enter = if (animationsOff) EnterTransition.None else expandVertically(TfMotion.SpatialIntSizeSpring) + fadeIn(TfMotion.EffectsFastSpring),
            exit = if (animationsOff) ExitTransition.None else shrinkVertically(TfMotion.SpatialIntSizeSpring) + fadeOut(TfMotion.EffectsFastSpring),
        ) {
            FileFindBar(
                query = findQuery,
                onQueryChange = { next ->
                    findQuery = next
                    findMatchCursor = 0
                },
                matchCursor = findMatchCursor,
                matchCount = matchRowCount,
                focusRequester = findFocusRequester,
                onPrev = goPrevMatch,
                onNext = goNextMatch,
                onClose = closeFind,
            )
        }
        if (text?.content?.truncated == true) {
            NoticeBanner(tr("This file is truncated. Only the beginning is shown.", "文件较大，仅展示开头部分内容。"))
        }
        if (tooBigToRender) {
            NoticeBanner(tr("This file is too large to render, so it is shown as source.", "文件体积较大，已切换为源码模式展示。"))
        } else if (defaultSourceForLargeMarkdown && source) {
            NoticeBanner(tr("Large Markdown file defaults to source view for smooth scrolling. Tap Preview to render.", "Markdown 文件较大，默认以源码展示以保持流畅；点击右上角“预览”可渲染。"))
        }
        if (renderFailed) {
            NoticeBanner(tr("This page could not be rendered, so it is shown as source.", "该页面无法渲染，已切换为源码模式展示。"))
        }
        copiedLabel?.let { label ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    label,
                    style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = c.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.accentSoft)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (preview) {
                is FilePreviewState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Md3ContainedLoadingIndicator()
                }
                is FilePreviewState.Text -> TextPreview(
                    preview = preview,
                    source = source || tooBigToRender || renderFailed,
                    onRenderFailed = { renderFailed = true },
                    language = language,
                    findQuery = if (findOpen) findQuery else "",
                    activeMatchCursor = findMatchCursor,
                    onMatchCountChanged = { count ->
                        matchRowCount = count
                        if (count == 0) {
                            findMatchCursor = 0
                        } else if (findMatchCursor >= count) {
                            findMatchCursor = 0
                        }
                    },
                    selectedRange = selectedRange,
                    onLineNumberClick = { line ->
                        val anchor = selectionAnchor
                        val focus = selectionFocus ?: anchor
                        when {
                            anchor == null -> {
                                selectionAnchor = line
                                selectionFocus = line
                            }
                            anchor == focus && line == anchor -> {
                                selectionAnchor = null
                                selectionFocus = null
                            }
                            anchor == focus -> {
                                selectionFocus = line
                            }
                            shiftPressed -> {
                                selectionFocus = line
                            }
                            else -> {
                                selectionAnchor = line
                                selectionFocus = line
                            }
                        }
                    },
                )
                is FilePreviewState.Image -> Image(
                    bitmap = preview.bitmap,
                    contentDescription = tr("Image $fileName", "图片 $fileName"),
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    contentScale = ContentScale.Fit,
                )
                is FilePreviewState.Unsupported -> CenteredMessage(
                    tr(
                        "This file type cannot be previewed here. You can still add it to the draft.",
                        "暂不支持在此预览该文件类型，但仍可将其添加到草稿。",
                    ),
                )
                is FilePreviewState.Failed -> CenteredMessage(preview.failure.userMessage()) {
                    if (preview.failure !in setOf(WorkspaceFilesFailure.Binary, WorkspaceFilesFailure.NotAFile, WorkspaceFilesFailure.NotAllowed)) {
                        TextButton(onClick = onRetry, enabled = connected) {
                            Text(tr("Retry", "重试"), color = if (connected) c.accent else c.muted, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            if (text != null && showingSource) {
                var lastRange by remember(preview.path) { mutableStateOf<IntRange?>(null) }
                if (selectedRange != null) lastRange = selectedRange
                val displayRange = selectedRange ?: lastRange
                val canCiteLines = onAddMention != null
                androidx.compose.animation.AnimatedVisibility(
                    visible = selectedRange != null,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 14.dp),
                    enter = if (animationsOff) {
                        EnterTransition.None
                    } else {
                        slideInVertically(TfMotion.SpatialIntOffsetSpring) { it / 2 } + fadeIn(TfMotion.EffectsFastSpring)
                    },
                    exit = if (animationsOff) {
                        ExitTransition.None
                    } else {
                        slideOutVertically(TfMotion.SpatialIntOffsetSpring) { it / 2 } + fadeOut(TfMotion.EffectsFastSpring)
                    },
                ) {
                    if (displayRange != null) {
                        val rangeTag = formatLineRangeTag(displayRange)
                        val copiedRangeText = tr("Copied $rangeTag", "已复制 $rangeTag")
                        SelectedLinesActionPill(
                            rangeTag = rangeTag,
                            enabled = connected,
                            showCite = canCiteLines,
                            onCite = {
                                workspaceFileMention("${preview.path}:$rangeTag")?.let { mention ->
                                    onAddMention?.invoke(mention)
                                }
                            },
                            onCopy = {
                                val snippet = extractSourceLines(text.content.contents, displayRange)
                                if (canCopyContents(snippet)) {
                                    clipboard.setText(AnnotatedString(snippet))
                                    copiedLabel = copiedRangeText
                                } else {
                                    copiedLabel = tooLargeCopyText
                                }
                            },
                            onClear = {
                                selectionAnchor = null
                                selectionFocus = null
                            },
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = c.line.copy(alpha = 0.65f))
        Row(
            Modifier
                .fillMaxWidth()
                .background(barBg)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(preview.path))
                copiedLabel = pathCopiedText
            }) {
                Text(tr("Copy path", "复制路径"), color = c.accent, maxLines = 1)
            }
            if (text != null) {
                val copyable = canCopyContents(text.content.contents)
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(text.content.contents))
                        copiedLabel = contentCopiedText
                    },
                    enabled = copyable,
                ) {
                    Text(
                        if (copyable) tr("Copy", "复制内容") else tr("Too large", "内容过大"),
                        color = if (copyable) c.accent else c.muted,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onAddToDraft,
                enabled = connected,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    disabledContainerColor = c.s3,
                    disabledContentColor = c.muted,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Icon(TfIcons.Insert, null, Modifier.size(16.dp))
                Text(
                    tr("Add to draft", "添加到草稿"),
                    Modifier.padding(start = 6.dp),
                    maxLines = 1,
                    softWrap = false,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun FileFindBar(
    query: String,
    onQueryChange: (String) -> Unit,
    matchCursor: Int,
    matchCount: Int,
    focusRequester: FocusRequester,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val c = Tf.colors
    val barBg = if (c.hasBackdrop) c.s1.copy(alpha = 0.92f) else c.s1
    Column(Modifier.fillMaxWidth().background(barBg)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.s2)
                    .border(0.75.dp, c.line.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(TfIcons.Search, null, Modifier.size(15.dp), tint = c.muted)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                                    if (event.isShiftPressed) onPrev() else onNext()
                                    true
                                } else {
                                    false
                                }
                            },
                        singleLine = true,
                        textStyle = TrefoilType.preview.copy(color = c.text, fontSize = 13.sp),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onNext() }),
                        decorationBox = { inner ->
                            if (query.isEmpty()) {
                                Text(
                                    tr("Find in file…", "在文件中查找…"),
                                    style = TrefoilType.preview.copy(fontSize = 13.sp),
                                    color = c.muted,
                                )
                            }
                            inner()
                        },
                    )
                }
                if (query.isNotEmpty()) {
                    val countLabel = if (matchCount > 0) "${matchCursor + 1} / $matchCount" else "0 / 0"
                    Text(
                        text = countLabel,
                        style = TrefoilType.mono.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                        color = if (matchCount > 0) c.muted else c.red.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }
            TfIconButton(
                icon = TfIcons.ChevronUp,
                label = tr("Previous match", "上一处"),
                onClick = onPrev,
                enabled = matchCount > 0,
                modifier = Modifier.size(32.dp),
                iconSize = 16.dp,
                tint = if (matchCount > 0) c.text else c.muted.copy(alpha = 0.5f),
            )
            TfIconButton(
                icon = TfIcons.ChevronDown,
                label = tr("Next match", "下一处"),
                onClick = onNext,
                enabled = matchCount > 0,
                modifier = Modifier.size(32.dp),
                iconSize = 16.dp,
                tint = if (matchCount > 0) c.text else c.muted.copy(alpha = 0.5f),
            )
            TfIconButton(
                icon = TfIcons.Close,
                label = tr("Close find", "关闭查找"),
                onClick = onClose,
                modifier = Modifier.size(32.dp),
                iconSize = 16.dp,
                tint = c.muted,
            )
        }
        HorizontalDivider(color = c.line.copy(alpha = 0.65f))
    }
}

@Composable
private fun SelectedLinesActionPill(
    rangeTag: String,
    enabled: Boolean,
    showCite: Boolean,
    onCite: () -> Unit,
    onCopy: () -> Unit,
    onClear: () -> Unit,
) {
    val c = Tf.colors
    Surface(
        shape = CircleShape,
        color = if (c.hasBackdrop) c.s1.copy(alpha = 0.94f) else c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.accent.copy(alpha = 0.4f)),
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = rangeTag,
                style = TrefoilType.mono.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = c.accent,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.accentSoft)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
            if (showCite) {
                Surface(
                    shape = CircleShape,
                    color = if (enabled) c.accent else c.s3,
                    contentColor = if (enabled) c.onAccent else c.muted,
                    modifier = Modifier
                        .clip(CircleShape)
                        .handPointer(enabled)
                        .clickable(enabled = enabled, role = Role.Button, onClick = onCite),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(TfIcons.Insert, null, Modifier.size(13.dp))
                        Text(
                            tr("Cite in composer", "引用到对话"),
                            style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(c.s2)
                    .handPointer()
                    .clickable(role = Role.Button, onClick = onCopy)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(TfIcons.Copy, null, Modifier.size(13.dp), tint = c.text)
                Text(
                    tr("Copy lines", "复制选中行"),
                    style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    color = c.text,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            TfIconButton(
                icon = TfIcons.Close,
                label = tr("Clear selection", "清除选择"),
                onClick = onClear,
                modifier = Modifier.size(28.dp),
                iconSize = 14.dp,
                tint = c.muted,
            )
        }
    }
}

private fun formatLineRangeTag(range: IntRange): String =
    if (range.first == range.last) "L${range.first}" else "L${range.first}-L${range.last}"

private fun extractSourceLines(contents: String, range: IntRange): String {
    if (contents.isEmpty() || range.first > range.last) return ""
    var lineNo = 1
    var start = 0
    var sliceStart = -1
    var sliceEnd = contents.length
    while (start <= contents.length) {
        val end = contents.indexOf('\n', start).let { if (it < 0) contents.length else it }
        if (lineNo == range.first) sliceStart = start
        if (lineNo == range.last) {
            sliceEnd = end
            break
        }
        if (end == contents.length) break
        lineNo++
        start = end + 1
    }
    return if (sliceStart in 0..sliceEnd) contents.substring(sliceStart, sliceEnd) else ""
}

private fun findMatchingCodeRowIndices(rows: List<CodeRow>, query: String): List<Int> {
    if (query.isEmpty() || rows.isEmpty()) return emptyList()
    val matches = ArrayList<Int>()
    for (i in rows.indices) {
        if (rows[i].text.indexOf(query, ignoreCase = true) >= 0) {
            matches += i
        }
    }
    return matches
}

private fun applyFindHighlights(
    base: AnnotatedString,
    query: String,
    isActiveLine: Boolean,
    colors: TrefoilColors,
): AnnotatedString {
    if (query.isEmpty() || base.text.isEmpty()) return base
    val text = base.text
    var pos = text.indexOf(query, startIndex = 0, ignoreCase = true)
    if (pos < 0) return base
    val highlightBg = if (isActiveLine) {
        colors.amber.copy(alpha = if (colors.isDark) 0.55f else 0.42f)
    } else {
        colors.amberSoft.copy(alpha = if (colors.isDark) 0.90f else 0.95f)
    }
    val highlightFg = if (isActiveLine) {
        Color(if (colors.isDark) 0xFF1A1405 else 0xFF1F1600)
    } else {
        colors.text
    }
    val style = SpanStyle(background = highlightBg, color = highlightFg, fontWeight = FontWeight.SemiBold)
    return AnnotatedString.Builder(base).apply {
        while (pos >= 0) {
            val end = (pos + query.length).coerceAtMost(text.length)
            addStyle(style, pos, end)
            pos = if (end < text.length) text.indexOf(query, startIndex = end, ignoreCase = true) else -1
        }
    }.toAnnotatedString()
}

@Composable
private fun CenteredMessage(text: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, style = TrefoilType.meta, color = Tf.colors.muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        action()
    }
}

@Composable
private fun TextPreview(
    preview: FilePreviewState.Text,
    source: Boolean,
    onRenderFailed: () -> Unit,
    language: String? = null,
    findQuery: String = "",
    activeMatchCursor: Int = 0,
    onMatchCountChanged: (Int) -> Unit = {},
    selectedRange: IntRange? = null,
    onLineNumberClick: (Int) -> Unit = {},
) {
    val contents = preview.content.contents
    when {
        !source && preview.kind == WorkspaceFileKind.Markdown -> Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            MarkdownContent(contents)
        }
        !source && preview.kind == WorkspaceFileKind.Html -> if (LocalInspectionMode.current) {
            CenteredMessage(tr("HTML preview", "HTML 预览"))
        } else {
            // 离线模式渲染，禁止页面发起外部网络请求。
            HtmlRenderWebView(
                html = contents,
                attachmentId = "workspace-file:" + preview.path,
                theme = htmlRenderTheme(Tf.colors),
                network = HtmlRenderNetworkAccess.Offline,
                fullScreen = true,
                onContentHeight = {},
                onFailure = onRenderFailed,
                modifier = Modifier.fillMaxSize(),
            )
        }
        else -> CodeLines(
            contents = contents,
            language = language,
            findQuery = findQuery,
            activeMatchCursor = activeMatchCursor,
            onMatchCountChanged = onMatchCountChanged,
            selectedRange = selectedRange,
            onLineNumberClick = onLineNumberClick,
        )
    }
}

private data class CodeLayoutMetrics(
    val rows: List<CodeRow>,
    val gutterDigits: Int,
    val maxDisplayColumns: Float,
    val widestLineText: String = "",
    val longestLineText: String = "",
)

private fun isWideCodeChar(ch: Char): Boolean {
    val code = ch.code
    return code >= 0x1100 && (
        code in 0x1100..0x115F ||
            code in 0x2E80..0xA4CF ||
            code in 0xAC00..0xD7A3 ||
            code in 0xF900..0xFAFF ||
            code in 0xFE10..0xFE19 ||
            code in 0xFE30..0xFE6F ||
            code in 0xFF00..0xFF60 ||
            code in 0xFFE0..0xFFE6
        )
}

private fun codeLineDisplayColumns(text: String): Float {
    var cols = 0f
    for (i in text.indices) {
        val ch = text[i]
        cols += when {
            ch == '\t' -> 4f
            isWideCodeChar(ch) -> 2f
            else -> 1f
        }
    }
    return cols
}

private fun buildCodeLayoutMetrics(contents: String): CodeLayoutMetrics {
    val rows = codeRows(contents)
    val gutterDigits = (rows.lastOrNull { it.number != null }?.number ?: 1).toString().length
    var maxCols = 0f
    var widestLine = ""
    var longestLine = ""
    for (i in rows.indices) {
        val text = rows[i].text
        val cols = codeLineDisplayColumns(text)
        if (cols > maxCols) {
            maxCols = cols
            widestLine = text
        }
        if (text.length > longestLine.length) {
            longestLine = text
        }
    }
    return CodeLayoutMetrics(
        rows = rows,
        gutterDigits = gutterDigits,
        maxDisplayColumns = maxCols,
        widestLineText = widestLine,
        longestLineText = longestLine,
    )
}

/** 带行号栏的等宽源码视图：支持语法高亮、文件内查找高亮与滚动、点击行号选择连续行范围。 */
@Composable
private fun CodeLines(
    contents: String,
    language: String? = null,
    findQuery: String = "",
    activeMatchCursor: Int = 0,
    onMatchCountChanged: (Int) -> Unit = {},
    selectedRange: IntRange? = null,
    onLineNumberClick: (Int) -> Unit = {},
) {
    val c = Tf.colors
    val density = LocalDensity.current
    val isLarge = contents.length > FILES_CODE_ASYNC_THRESHOLD_CHARS
    var asyncMetrics by remember(contents) { mutableStateOf<CodeLayoutMetrics?>(null) }
    val syncMetrics = remember(contents, isLarge) { if (isLarge) null else buildCodeLayoutMetrics(contents) }
    LaunchedEffect(contents, isLarge) {
        if (isLarge) {
            asyncMetrics = withContext(Dispatchers.Default) { buildCodeLayoutMetrics(contents) }
        }
    }
    val metrics = syncMetrics ?: asyncMetrics
    if (metrics == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Md3ContainedLoadingIndicator()
        }
        return
    }
    val rows = metrics.rows
    val gutter = metrics.gutterDigits
    val highlightFile = language != null && contents.length <= FILES_SYNTAX_HIGHLIGHT_MAX_CHARS
    val listState = rememberLazyListState()
    var debouncedQuery by remember { mutableStateOf(findQuery) }
    LaunchedEffect(findQuery) {
        if (findQuery.isEmpty()) {
            debouncedQuery = ""
        } else {
            delay(120L)
            debouncedQuery = findQuery
        }
    }

    val syncMatches = remember(rows, debouncedQuery, isLarge) {
        if (isLarge || debouncedQuery.isEmpty()) emptyList() else findMatchingCodeRowIndices(rows, debouncedQuery)
    }
    var asyncMatches by remember(rows, debouncedQuery) { mutableStateOf<List<Int>>(emptyList()) }
    LaunchedEffect(rows, debouncedQuery, isLarge) {
        if (isLarge && debouncedQuery.isNotEmpty()) {
            asyncMatches = withContext(Dispatchers.Default) { findMatchingCodeRowIndices(rows, debouncedQuery) }
        } else {
            asyncMatches = emptyList()
        }
    }
    val matchIndices = if (debouncedQuery.isEmpty()) emptyList() else if (isLarge) asyncMatches else syncMatches
    val matchIndexSet = remember(matchIndices) {
        if (matchIndices.isEmpty()) emptySet() else HashSet(matchIndices)
    }
    LaunchedEffect(matchIndices.size, debouncedQuery) {
        onMatchCountChanged(matchIndices.size)
    }
    val activeMatchRowIndex = if (matchIndices.isNotEmpty()) {
        matchIndices[activeMatchCursor.coerceIn(0, matchIndices.lastIndex)]
    } else {
        -1
    }
    LaunchedEffect(activeMatchRowIndex, debouncedQuery) {
        if (activeMatchRowIndex >= 0) {
            listState.animateScrollToItem((activeMatchRowIndex - 2).coerceAtLeast(0))
        }
    }

    val textMeasurer = rememberTextMeasurer(cacheSize = 16)
    val codeStyle = TrefoilType.code
    val gutterStyle = remember(codeStyle) { codeStyle.copy(fontFeatureSettings = "tnum") }
    val gutterWidth = remember(textMeasurer, density.density, density.fontScale, gutter, gutterStyle) {
        val sample = "0".repeat(gutter.coerceAtLeast(1))
        val measuredPx = textMeasurer.measure(
            text = AnnotatedString(sample),
            style = gutterStyle,
            softWrap = false,
            maxLines = 1,
        ).size.width
        with(density) { measuredPx.toDp() + 18.dp }
    }
    val maxLineWidthPx = remember(
        textMeasurer,
        density.density,
        density.fontScale,
        metrics.widestLineText,
        metrics.longestLineText,
        metrics.maxDisplayColumns,
        codeStyle,
    ) {
        val fallbackSp = codeStyle.fontSize.let { if (it != androidx.compose.ui.unit.TextUnit.Unspecified) it.value else 12.5f }
        val fallbackPx = with(density) { (metrics.maxDisplayColumns * 1.05f + 4f) * fallbackSp.sp.toPx() * 0.62f }
        val measuredWidest = if (metrics.widestLineText.isNotEmpty()) {
            textMeasurer.measure(
                text = AnnotatedString(metrics.widestLineText.take(4096)),
                style = codeStyle,
                softWrap = false,
                maxLines = 1,
            ).size.width.toFloat()
        } else {
            0f
        }
        val measuredLongest = if (metrics.longestLineText.isNotEmpty() && metrics.longestLineText != metrics.widestLineText) {
            textMeasurer.measure(
                text = AnnotatedString(metrics.longestLineText.take(4096)),
                style = codeStyle,
                softWrap = false,
                maxLines = 1,
            ).size.width.toFloat()
        } else {
            0f
        }
        val extraPadPx = with(density) { 20.dp.toPx() }
        maxOf(fallbackPx, maxOf(measuredWidest, measuredLongest) + extraPadPx)
    }
    val highlightCache = remember(language, c, highlightFile) {
        object : LinkedHashMap<String, AnnotatedString>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AnnotatedString>?): Boolean =
                size > 256
        }
    }
    var hOffset by remember(contents) { mutableFloatStateOf(0f) }
    var outerWidthPx by remember { mutableFloatStateOf(0f) }
    val horizontalChromePx = with(density) { 24.dp.toPx() + gutterWidth.toPx() }
    val viewportWidthPx = (outerWidthPx - horizontalChromePx).coerceAtLeast(0f)
    val maxScrollPx = (maxLineWidthPx - viewportWidthPx).coerceAtLeast(0f)
    LaunchedEffect(maxScrollPx) {
        if (hOffset > maxScrollPx) hOffset = maxScrollPx
    }
    val hScrollState = rememberScrollableState { delta ->
        val next = (hOffset - delta).coerceIn(0f, maxScrollPx)
        val consumed = hOffset - next
        hOffset = next
        consumed
    }
    val selectedRowBg = c.accentSoft.copy(alpha = if (c.isDark) 0.52f else 0.48f)
    val activeMatchRowBg = c.amberSoft.copy(alpha = if (c.isDark) 0.56f else 0.68f)
    val matchRowBg = c.accentSoft.copy(alpha = if (c.isDark) 0.34f else 0.38f)

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(
            top = 10.dp,
            bottom = if (selectedRange != null) 76.dp else 16.dp,
        ),
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                val w = size.width.toFloat()
                if (w != outerWidthPx) outerWidthPx = w
            }
            .scrollable(state = hScrollState, orientation = Orientation.Horizontal),
    ) {
        items(
            count = rows.size,
            key = { it },
            contentType = { "code-line" },
        ) { index ->
            val row = rows[index]
            val lineNumber = row.number
            val isSelected = lineNumber != null && selectedRange != null && lineNumber in selectedRange
            val isMatch = index in matchIndexSet
            val isActiveMatch = index == activeMatchRowIndex
            val rowBg = when {
                isActiveMatch -> activeMatchRowBg
                isSelected -> selectedRowBg
                isMatch -> matchRowBg
                else -> Color.Transparent
            }
            val baseAnnotated = remember(row.text, highlightCache, highlightFile) {
                if (highlightFile && row.text.length <= CODE_LINE_HIGHLIGHT_MAX_CHARS) {
                    highlightCache[row.text] ?: highlightCodeLine(row.text, language, c).also {
                        highlightCache[row.text] = it
                    }
                } else {
                    AnnotatedString(row.text)
                }
            }
            val displayAnnotated = remember(baseAnnotated, debouncedQuery, isMatch, isActiveMatch, c) {
                if (isMatch && debouncedQuery.isNotEmpty()) {
                    applyFindHighlights(baseAnnotated, debouncedQuery, isActiveMatch, c)
                } else {
                    baseAnnotated
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(rowBg)
                    .drawBehind {
                        if (isSelected) {
                            drawRect(color = c.accent, size = Size(3.dp.toPx(), size.height))
                        }
                    },
            ) {
                Box(
                    Modifier
                        .width(gutterWidth)
                        .then(
                            if (lineNumber != null) {
                                Modifier
                                    .handPointer()
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = tr("Select line $lineNumber", "选择第 $lineNumber 行"),
                                    ) { onLineNumberClick(lineNumber) }
                            } else {
                                Modifier
                            },
                        )
                        .padding(start = 9.dp, end = 8.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(
                        text = (lineNumber?.toString() ?: "").padStart(gutter),
                        style = gutterStyle.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (isSelected) c.accent else c.muted.copy(alpha = 0.65f),
                        softWrap = false,
                        maxLines = 1,
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clipToBounds()
                        .padding(end = 12.dp),
                ) {
                    val renderText = if (displayAnnotated.isEmpty()) AnnotatedString(" ") else displayAnnotated
                    Text(
                        text = renderText,
                        style = TrefoilType.code,
                        color = c.text,
                        softWrap = false,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier
                            .wrapContentWidth(Alignment.Start, unbounded = true)
                            .graphicsLayer { translationX = -hOffset },
                    )
                }
            }
        }
    }
}
