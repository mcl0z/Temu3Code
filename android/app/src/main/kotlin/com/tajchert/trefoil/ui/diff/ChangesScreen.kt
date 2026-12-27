package com.tajchert.trefoil.ui.diff

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import com.tajchert.trefoil.ui.Md3ContainedLoadingIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.CheckpointStatus
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.DiffChange
import com.tajchert.trefoil.core.model.DiffDocument
import com.tajchert.trefoil.core.model.DiffFile
import com.tajchert.trefoil.core.model.ThreadCheckpoint
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfChip
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.TfTwoPane
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.rememberTwoPaneState
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.launch

/*
 * Changes screen: the turns of the selected thread (newest first), the files of the open turn in review order with a hide-test-files
 * filter, and the DiffViewer. Phone and narrow windows stack picker, file list and diff; from [TWO_PANE_MIN_WIDTH_DP] the turns and
 * files sit beside the diff. Completed turns never change, so a loaded diff stays usable offline; only (re)loading needs a live
 * connection. Diff text, paths and server messages are conversation content: never log them.
 */

/** Width from which the turn and file lists sit beside the diff instead of above it. */
internal const val TWO_PANE_MIN_WIDTH_DP = 560

/** What the app gives the Changes screen: the read, and the device-local hide-tests preference. */
@Immutable
class ChangesUi(
    /** Reads and parses one turn's diff of the selected thread (`TrefoilClient.loadTurnDiff`); throws with a user-readable message. */
    val loadTurnDiff: suspend (turnCount: Int) -> DiffDocument = { error("Turn diffs are unavailable") },
    val hideTests: Boolean = false,
    val onHideTestsChange: (Boolean) -> Unit = {},
    /** Where each turn's diff was left; the app passes the ViewModel's so it outlives the screen. */
    val scrollMemory: ChangesScrollMemory = ChangesScrollMemory(),
)

/** Lets a conversation row open the Changes screen: provided only while the selected thread has checkpoints. */
@Immutable
class ChangesEntry(
    /** Opens Changes at the turn of the run [runId], or at the newest turn when the run has no checkpoint (or is null). */
    val open: (runId: String?) -> Unit,
)

val LocalChangesEntry = compositionLocalOf<ChangesEntry?> { null }

/**
 * Stateful Changes screen for the selected thread. [selectedTurn] is hoisted (the conversation can open a given turn); a turn that
 * does not exist falls back to the newest. [onClose] adds a back arrow (a full-screen route); null where a panel closes it.
 */
@Composable
internal fun ChangesScreen(
    state: ClientState, ui: ChangesUi, selectedTurn: Int?, onSelectTurn: (Int) -> Unit, onClose: (() -> Unit)?, modifier: Modifier = Modifier,
    /** A file to scroll to (from a chat file link), while its turn is the one shown; it stays shown even as a hidden test file. */
    focus: ChangesFocus? = null,
) {
    val scope = rememberCoroutineScope()
    val load = rememberUpdatedState(ui.loadTurnDiff)
    val loader = remember(state.environment?.id, state.selectedThreadId) { TurnDiffLoader(scope, load = { turn -> load.value(turn) }) }
    DisposableEffect(loader) { onDispose { loader.cancelAll() } }
    val turns = remember(state.checkpoints) { state.checkpoints.newestFirst() }
    val current = resolveChangesTurn(turns, selectedTurn)
    val live = state.connection == ConnectionStatus.Connected
    LaunchedEffect(loader, current, live) { if (current != null && live) loader.ensure(current) }
    var wrap by rememberSaveable { mutableStateOf(false) }
    ChangesContent(
        turns = turns, selectedTurn = current, onSelectTurn = onSelectTurn,
        diff = current?.let(loader::stateOf), offline = !live, onReload = { current?.let(loader::reload) },
        hideTests = ui.hideTests, onHideTestsChange = ui.onHideTestsChange, wrap = wrap, onWrapChange = { wrap = it },
        onClose = onClose, modifier = modifier, focus = focus,
        scroll = current?.let { ui.scrollMemory.slot(state.environment?.id, state.selectedThreadId, it) },
    )
}

/** Stateless Changes screen (screenshots and tests drive it directly). [diff] null means the turn's diff is not loaded and cannot be asked for now. */
@Composable
internal fun ChangesContent(
    turns: List<ThreadCheckpoint>, selectedTurn: Int?, onSelectTurn: (Int) -> Unit,
    diff: TurnDiffState?, offline: Boolean, onReload: () -> Unit,
    hideTests: Boolean, onHideTestsChange: (Boolean) -> Unit,
    wrap: Boolean, onWrapChange: (Boolean) -> Unit,
    onClose: (() -> Unit)?, modifier: Modifier = Modifier, twoPane: Boolean? = null, focus: ChangesFocus? = null,
    scroll: DiffScrollSlot? = null,
) {
    val c = Tf.colors
    val selected = turns.firstOrNull { it.turnCount == selectedTurn }
    val document = (diff as? TurnDiffState.Loaded)?.document
    val request = focus?.takeIf { it.turnCount == selectedTurn }
    val arranged = remember(document, hideTests, request?.path) { document?.arrangedForReview(hideTests, request?.path) }
    val listState = remember(arranged, selectedTurn) { LazyListState() }
    val collapse = rememberDiffCollapseState(arranged ?: DiffDocument.Empty)
    val scope = rememberCoroutineScope()
    val jump: (Int) -> Unit = { fileIndex -> arranged?.let { doc -> scope.launch { listState.scrollToFile(doc, fileIndex, collapse) } } }
    // Reopening a turn's diff returns to where it was left, unless a file link asks for a file.
    LaunchedEffect(listState, scroll) {
        val anchor = scroll?.anchor ?: return@LaunchedEffect
        val doc = arranged ?: return@LaunchedEffect
        if (request != null && !request.scrolled && doc.files.any { it.path == request.path }) return@LaunchedEffect
        val file = doc.files.firstOrNull { it.path == anchor.path } ?: return@LaunchedEffect
        if (anchor.row > 0) collapse.setCollapsed(file.index, false)
        val (index, offset) = doc.positionOf(anchor, collapse::isCollapsed) ?: return@LaunchedEffect
        listState.scrollToItem(index, offset)
    }
    DisposableEffect(listState, scroll) {
        onDispose {
            val doc = arranged ?: return@onDispose
            scroll?.anchor = doc.anchorAt(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, collapse::isCollapsed)
        }
    }
    LaunchedEffect(
        arranged,
        request?.requestId,
        collapse.awaitingSideBySide,
        collapse.renderedModeToken,
        collapse.renderedForDocument,
    ) {
        if (request == null || request.scrolled) return@LaunchedEffect
        val file = arranged?.files?.firstOrNull { it.path == request.path } ?: return@LaunchedEffect
        if (collapse.isCollapsed(file.index)) {
            collapse.setCollapsed(file.index, false)
        }
        if (collapse.awaitingSideBySide) return@LaunchedEffect
        listState.scrollToFile(arranged, file.index, collapse)
        if (collapse.renderedForDocument === arranged) {
            request.scrolled = true
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().background(c.screenBg)) {
        val sideBySide = twoPane ?: (maxWidth >= TWO_PANE_MIN_WIDTH_DP.dp)
        Column(Modifier.fillMaxSize()) {
            ChangesHeader(selected, onClose, reloadEnabled = !offline && selected != null, onReload = onReload)
            if (offline && diff is TurnDiffState.Loaded) {
                Text(
                    tr("Offline. Showing the loaded diff; reloading is unavailable.", "离线状态，正显示已加载的变更；暂不可重新加载。"), style = TrefoilType.meta, color = c.muted,
                    modifier = Modifier.fillMaxWidth().background(c.s2).padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            if (turns.isEmpty()) {
                MessageState(tr("No changes yet", "暂无变更"), tr("File changes show up here once the agent completes a turn that edits files.", "当 Agent 完成修改文件的轮次后，文件变更会显示在此处。"))
            } else if (sideBySide) {
                val paneState = rememberTwoPaneState(240.dp)
                TfTwoPane(
                    state = paneState, defaultStartWidth = 240.dp,
                    start = { StartPane(turns, selectedTurn, onSelectTurn, document, arranged, hideTests, onHideTestsChange, jump) },
                    end = { DiffArea(diff, offline, arranged, document, hideTests, onHideTestsChange, wrap, onWrapChange, listState, collapse, onReload) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    minStartWidth = 200.dp, maxStartWidth = 360.dp, collapseBelow = null, minEndWidth = 280.dp, dividerLabel = tr("Resize file list", "调整文件列表宽度"),
                )
            } else {
                TurnPicker(turns, selectedTurn, onSelectTurn)
                HorizontalDivider(color = c.line)
                if (document != null && document.files.isNotEmpty()) {
                    FilesStrip(arranged?.files.orEmpty(), document.files.size, hideTests, onHideTestsChange, jump)
                    HorizontalDivider(color = c.line)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    DiffArea(diff, offline, arranged, document, hideTests, onHideTestsChange, wrap, onWrapChange, listState, collapse, onReload)
                }
            }
        }
    }
}

@Composable
private fun ChangesHeader(selected: ThreadCheckpoint?, onClose: (() -> Unit)?, reloadEnabled: Boolean, onReload: () -> Unit) {
    val c = Tf.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).background(c.s1).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onClose != null) TfIconButton(TfIcons.Back, tr("Close changes", "关闭变更"), onClose, Modifier.size(48.dp), iconSize = 22.dp, tint = c.text)
        else Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            val changesTitle = tr("Changes", "变更")
            RollingNumericText(if (onClose != null) changesTitle else selected?.let { tr("Turn ${it.turnCount}", "轮次 ${it.turnCount}") } ?: changesTitle, style = TrefoilType.rowTitle, color = c.text, overflow = TextOverflow.Ellipsis, allowTrailingEllipsis = true)
            if (selected != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val fileCountText = filesLabelTr(selected.fileCount)
                    RollingNumericText(if (onClose != null) tr("Turn ${selected.turnCount} · $fileCountText", "轮次 ${selected.turnCount} · $fileCountText") else fileCountText, style = TrefoilType.meta, color = c.muted)
                    RollingNumberText(value = selected.additions, prefix = "+", style = TrefoilType.mono, color = c.green)
                    RollingNumberText(value = selected.deletions, prefix = "−", style = TrefoilType.mono, color = c.red)
                }
            }
        }
        TfIconButton(TfIcons.Refresh, tr("Reload diff", "重新加载变更"), onReload, Modifier.size(48.dp), enabled = reloadEnabled, iconSize = 22.dp, tint = if (reloadEnabled) c.text else c.muted)
    }
    HorizontalDivider(color = c.line)
}

/** Phone: turns as a row of cards, newest first. */
@Composable
private fun TurnPicker(turns: List<ThreadCheckpoint>, selectedTurn: Int?, onSelect: (Int) -> Unit) {
    val state = rememberLazyListState()
    val selectedIndex = turns.indexOfFirst { it.turnCount == selectedTurn }
    LaunchedEffect(selectedIndex) { if (selectedIndex >= 0) state.animateScrollToItem(selectedIndex) }
    LazyRow(
        Modifier.fillMaxWidth().background(Tf.colors.screenBg), state = state,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(turns, key = { it.turnCount }, contentType = { "turn-card" }) { turn -> TurnCard(turn, turn.turnCount == selectedTurn) { onSelect(turn.turnCount) } }
    }
}

@Composable
private fun TurnCard(turn: ThreadCheckpoint, selected: Boolean, onClick: () -> Unit) {
    val c = Tf.colors
    val shape = RoundedCornerShape(12.dp)
    val turnDesc = turnDescriptionTr(turn)
    Column(
        Modifier.widthIn(min = 132.dp).heightIn(min = 64.dp).clip(shape).background(if (selected) c.accentSoft else c.s2)
            .border(BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) c.accent else c.line), shape)
            .focusRing(shape).handPointer().selectable(selected, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = turnDesc }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        RollingNumericText(tr("Turn ${turn.turnCount}", "轮次 ${turn.turnCount}"), style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold), color = c.text)
        RollingNumericText(filesLabelTr(turn.fileCount), style = TrefoilType.meta, color = c.muted)
        TurnStats(turn)
    }
}

/** Wide: one row per turn in the start pane. */
@Composable
private fun TurnRow(turn: ThreadCheckpoint, selected: Boolean, onClick: () -> Unit) {
    val c = Tf.colors
    val turnDesc = turnDescriptionTr(turn)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).background(if (selected) c.accentSoft else Color.Transparent)
            .focusRing(RoundedCornerShape(0.dp)).handPointer().selectable(selected, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = turnDesc }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            RollingNumericText(tr("Turn ${turn.turnCount}", "轮次 ${turn.turnCount}"), style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold), color = c.text)
            RollingNumericText(filesLabelTr(turn.fileCount), style = TrefoilType.meta, color = c.muted)
        }
        TurnStats(turn)
    }
}

@Composable
private fun TurnStats(turn: ThreadCheckpoint) {
    val c = Tf.colors
    if (turn.status != CheckpointStatus.Ready) {
        Text(checkpointStatusLabelTr(turn.status), style = TrefoilType.meta, color = c.amber, maxLines = 1)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RollingNumberText(value = turn.additions, prefix = "+", style = TrefoilType.mono, color = c.green)
            RollingNumberText(value = turn.deletions, prefix = "−", style = TrefoilType.mono, color = c.red)
        }
    }
}

@Composable
private fun filesLabelTr(count: Int): String = if (count == 1) tr("1 file", "1 个文件") else tr("$count files", "$count 个文件")

@Composable
private fun checkpointStatusLabelTr(status: CheckpointStatus): String = when (status) {
    CheckpointStatus.Ready -> tr("Ready", "就绪")
    CheckpointStatus.Missing -> tr("Missing", "缺失")
    CheckpointStatus.Error -> tr("Error", "错误")
    CheckpointStatus.Stale -> tr("Stale", "已过期")
    CheckpointStatus.Unknown -> tr("Unknown", "未知")
}

@Composable
private fun turnDescriptionTr(turn: ThreadCheckpoint): String {
    val statusSuffix = if (turn.status != CheckpointStatus.Ready) {
        tr(", ${turn.status.name.lowercase()}", "，${checkpointStatusLabelTr(turn.status)}")
    } else ""
    return tr(
        "Turn ${turn.turnCount}, ${filesLabelTr(turn.fileCount)}, ${turn.additions} added, ${turn.deletions} removed",
        "轮次 ${turn.turnCount}，${filesLabelTr(turn.fileCount)}，新增 ${turn.additions} 行，删除 ${turn.deletions} 行",
    ) + statusSuffix
}

/** Phone: collapsible file list under the picker. Tapping a file jumps to it in the diff and folds the list. */
@Composable
private fun FilesStrip(files: List<DiffFile>, totalFiles: Int, hideTests: Boolean, onHideTests: (Boolean) -> Unit, onJump: (Int) -> Unit) {
    val c = Tf.colors
    var open by rememberSaveable { mutableStateOf(false) }
    val toggleLabel = if (open) tr("Hide file list", "收起文件列表") else tr("Show file list", "展开文件列表")
    Column(Modifier.fillMaxWidth().background(c.s1)) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClickLabel = toggleLabel, role = Role.Button) { open = !open }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(if (open) TfIcons.ChevronDown else TfIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.muted)
                RollingNumericText(fileCountLabelTr(files.size, totalFiles, hideTests), style = TrefoilType.meta, color = c.text)
            }
            TfChip(tr("Hide tests", "隐藏测试文件"), onClick = { onHideTests(!hideTests) }, selected = hideTests, dense = true)
        }
        if (open && files.isNotEmpty()) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                items(files, key = { it.index }, contentType = { "file" }) { file -> FileRow(file) { open = false; onJump(file.index) } }
            }
        }
    }
}

@Composable
private fun fileCountLabelTr(shown: Int, total: Int, hideTests: Boolean): String =
    if (hideTests && shown != total) tr("Files · $shown of $total", "变更文件 · $shown / $total") else tr("Files · $total", "变更文件 · $total")

/** Wide: turns, then files, in the start pane. */
@Composable
private fun StartPane(
    turns: List<ThreadCheckpoint>, selectedTurn: Int?, onSelectTurn: (Int) -> Unit, document: DiffDocument?, arranged: DiffDocument?,
    hideTests: Boolean, onHideTests: (Boolean) -> Unit, onJump: (Int) -> Unit,
) {
    val c = Tf.colors
    val turnsHeading = tr("Turns", "轮次")
    val filesHeading = fileCountLabelTr(arranged?.files?.size ?: 0, document?.files?.size ?: 0, hideTests)
    val hideTestsLabel = tr("Hide tests", "隐藏测试文件")
    LazyColumn(Modifier.fillMaxSize().background(c.screenBg)) {
        item(key = "turns-heading", contentType = "heading") { SectionLabel(turnsHeading) }
        items(turns, key = { "turn-${it.turnCount}" }, contentType = { "turn" }) { turn -> TurnRow(turn, turn.turnCount == selectedTurn) { onSelectTurn(turn.turnCount) } }
        if (document != null && document.files.isNotEmpty()) {
            item(key = "files-heading", contentType = "files-heading") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel(filesHeading, Modifier.weight(1f))
                    TfChip(hideTestsLabel, onClick = { onHideTests(!hideTests) }, selected = hideTests, dense = true)
                }
            }
            items(arranged?.files.orEmpty(), key = { "file-${it.index}" }, contentType = { "file" }) { file -> FileRow(file) { onJump(file.index) } }
        }
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    RollingNumericText(text.uppercase(), modifier = modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = TrefoilType.section, color = Tf.colors.muted, overflow = TextOverflow.Ellipsis, allowTrailingEllipsis = true)
}

@Composable
private fun FileRow(file: DiffFile, onClick: () -> Unit) {
    val c = Tf.colors
    val name = file.path.substringAfterLast('/')
    val directory = file.path.substringBeforeLast('/', "")
    val showDiffLabel = tr("Show in diff", "在变更对比中查看")
    val changeDesc = changeLabelTr(file.change)
    val rowDesc = tr("${file.path}, $changeDesc", "${file.path}，$changeDesc")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRing(RoundedCornerShape(0.dp)).handPointer()
            .clickable(onClickLabel = showDiffLabel, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = rowDesc }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ChangeLetter(file.change)
        Column(Modifier.weight(1f)) {
            Text(name, style = TrefoilType.mono, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (directory.isNotEmpty()) Text(directory, style = TrefoilType.mono.copy(fontSize = 11.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (file.change != DiffChange.Binary) {
            Text(
                "+${file.additions}",
                style = TrefoilType.mono.copy(fontFeatureSettings = "tnum"),
                color = c.green,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                "−${file.deletions}",
                style = TrefoilType.mono.copy(fontFeatureSettings = "tnum"),
                color = c.red,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun changeLabelTr(change: DiffChange): String = when (change) {
    DiffChange.Added -> tr("added", "新增")
    DiffChange.Deleted -> tr("deleted", "删除")
    DiffChange.Modified -> tr("modified", "修改")
    DiffChange.Renamed -> tr("renamed", "重命名")
    DiffChange.Binary -> tr("binary", "二进制文件")
}

@Composable
private fun ChangeLetter(change: DiffChange) {
    val c = Tf.colors
    val (letter, color) = when (change) {
        DiffChange.Added -> "A" to c.green
        DiffChange.Deleted -> "D" to c.red
        DiffChange.Modified -> "M" to c.blue
        DiffChange.Renamed -> "R" to c.amber
        DiffChange.Binary -> "B" to c.muted
    }
    Text(letter, style = TrefoilType.mono.copy(fontWeight = FontWeight.SemiBold), color = color, modifier = Modifier.width(14.dp), textAlign = TextAlign.Center)
}

/** The diff itself, or why there is none: loading, error, offline, an empty turn, or everything filtered out. */
@Composable
private fun DiffArea(
    diff: TurnDiffState?, offline: Boolean, arranged: DiffDocument?, document: DiffDocument?, hideTests: Boolean, onHideTests: (Boolean) -> Unit,
    wrap: Boolean, onWrapChange: (Boolean) -> Unit, listState: LazyListState, collapse: DiffCollapseState, onReload: () -> Unit,
) {
    val c = Tf.colors
    when {
        diff == null -> MessageState(tr("Not connected", "未连接"), tr("Reconnect to load this turn's diff. Diffs you already opened stay available.", "重新连接后可加载此轮次的变更；之前已打开的变更仍可离线查看。"))
        diff is TurnDiffState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Md3ContainedLoadingIndicator()
                Text(tr("Loading diff…", "正在加载变更…"), style = TrefoilType.meta, color = c.muted)
            }
        }
        diff is TurnDiffState.Failed -> MessageState(
            tr("Couldn't load this diff", "无法加载此变更"), diff.message.takeIf { it != CHANGES_FALLBACK_ERROR },
            action = { OutlinedButton(onClick = onReload, enabled = !offline) { Text(tr("Retry", "重试")) } },
        )
        document == null || arranged == null -> Unit
        document.files.isEmpty() -> MessageState(tr("No file changes", "无文件变更"), tr("This turn did not change any files.", "此轮次未修改任何文件。"))
        arranged.files.isEmpty() -> MessageState(
            tr("Only test files changed", "仅修改了测试文件"), tr("Turn off “Hide tests” to see the ${filesLabelTr(document.files.size)}.", "关闭“隐藏测试文件”即可查看这 ${filesLabelTr(document.files.size)}。"),
            action = { TextButton(onClick = { onHideTests(false) }) { Text(tr("Show tests", "显示测试文件")) } },
        )
        else -> DiffViewer(arranged, Modifier.fillMaxSize(), wrap = wrap, onWrapChange = onWrapChange, state = listState, collapseState = collapse)
    }
}

@Composable
private fun MessageState(title: String, body: String?, action: (@Composable () -> Unit)? = null) {
    val c = Tf.colors
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(TfIcons.Changes, null, Modifier.size(28.dp), tint = c.muted)
            Text(title, style = TrefoilType.rowTitle, color = c.text, textAlign = TextAlign.Center)
            if (body != null) Text(body, style = TrefoilType.preview, color = c.muted, textAlign = TextAlign.Center)
            if (action != null) action()
        }
    }
}

/** The button of a file_change row that opens the turn in Changes. */
@Composable
internal fun OpenInChangesButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier) {
        Icon(TfIcons.Changes, null, Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(tr("Open in Changes", "在变更中查看"))
    }
}
