/* Files browser layout adapted from T3 Code mobile `features/files` (`FilesScreen.tsx`, `FileScreen.tsx`) (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.files

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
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
import com.tajchert.trefoil.ui.MarkdownContent
import com.tajchert.trefoil.ui.Md3ContainedLoadingIndicator
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.htmlrender.HtmlRenderNetworkAccess
import com.tajchert.trefoil.ui.htmlrender.HtmlRenderWebView
import com.tajchert.trefoil.ui.htmlrender.htmlRenderTheme
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 源码行数切片超过该字符阈值时切换至后台线程切分，避免首帧主线程卡顿。 */
private const val FILES_CODE_ASYNC_THRESHOLD_CHARS = 40_000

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
            color = c.screenBg,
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
                    )
                } else {
                    FilePreviewScreen(
                        preview = open,
                        connected = connected,
                        onBack = controller::closeFile,
                        onRetry = controller::retryPreview,
                        onAddToDraft = { workspaceFileMention(open.path)?.let(onAddToDraft) },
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
    if (artifactCount > 0 && onSwitchToArtifacts != null) {
        ArtifactsFilesSegmentedBar(
            filesSelected = true,
            artifactCount = artifactCount,
            onSelectArtifacts = onSwitchToArtifacts,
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
            .padding(start = 10.dp + 16.dp * depth, end = 12.dp, top = 6.dp, bottom = 6.dp),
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
            .padding(start = 16.dp + 16.dp * depth, end = 12.dp, top = 4.dp, bottom = 4.dp)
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
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val text = preview as? FilePreviewState.Text
    val tooBigToRender = text != null && forcedSource(text.kind, text.content.contents)
    val defaultSourceForLargeMarkdown = text != null &&
        !tooBigToRender &&
        text.kind == WorkspaceFileKind.Markdown &&
        text.content.contents.length > FILES_MARKDOWN_DEFAULT_SOURCE_CHARS
    var source by remember(preview.path, defaultSourceForLargeMarkdown) { mutableStateOf(defaultSourceForLargeMarkdown) }
    var renderFailed by remember(preview.path) { mutableStateOf(false) }
    var copiedLabel by remember(preview.path) { mutableStateOf<String?>(null) }
    LaunchedEffect(copiedLabel) {
        if (copiedLabel != null) {
            delay(1600)
            copiedLabel = null
        }
    }
    val canToggleSource = text != null && !tooBigToRender && (text.kind == WorkspaceFileKind.Markdown || text.kind == WorkspaceFileKind.Html)
    val barBg = if (c.hasBackdrop) c.s1.copy(alpha = 0.88f) else c.s1
    val fileName = preview.path.substringAfterLast('/')
    val parentDir = preview.path.substringBeforeLast('/', "")
    val pathCopiedText = tr("Path copied", "路径已复制")
    val contentCopiedText = tr("Copied", "已复制")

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
private fun TextPreview(preview: FilePreviewState.Text, source: Boolean, onRenderFailed: () -> Unit) {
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
        else -> CodeLines(contents)
    }
}

private data class CodeLayoutMetrics(
    val rows: List<CodeRow>,
    val gutterDigits: Int,
    val maxDisplayColumns: Float,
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
    for (i in rows.indices) {
        val cols = codeLineDisplayColumns(rows[i].text)
        if (cols > maxCols) maxCols = cols
    }
    return CodeLayoutMetrics(rows = rows, gutterDigits = gutterDigits, maxDisplayColumns = maxCols)
}

/** 带行号栏的等宽源码视图：共享单水平滚动偏移并通过 GPU translationX 平移正文，避免横向滚动包 LazyColumn。 */
@Composable
private fun CodeLines(contents: String) {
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
    val codeSp = TrefoilType.code.fontSize.let { if (it != androidx.compose.ui.unit.TextUnit.Unspecified) it.value else 12.5f }
    val gutterWidth = with(density) { (gutter * codeSp * 0.62f).sp.toDp() + 14.dp }
    val maxLineWidthPx = with(density) {
        (metrics.maxDisplayColumns * 1.05f + 4f) * codeSp.sp.toPx() * 0.62f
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
    LazyColumn(
        Modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                val w = size.width.toFloat()
                if (w != outerWidthPx) outerWidthPx = w
            }
            .scrollable(state = hScrollState, orientation = Orientation.Horizontal)
            .padding(vertical = 10.dp),
    ) {
        items(
            count = rows.size,
            key = { it },
            contentType = { "code-line" },
        ) { index ->
            val row = rows[index]
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Text(
                    text = (row.number?.toString() ?: "").padStart(gutter),
                    modifier = Modifier.width(gutterWidth),
                    style = TrefoilType.code,
                    color = c.muted.copy(alpha = 0.7f),
                    softWrap = false,
                    maxLines = 1,
                )
                Box(
                    Modifier
                        .weight(1f)
                        .clipToBounds(),
                ) {
                    Text(
                        text = row.text.ifEmpty { " " },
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
