package com.tajchert.trefoil.ui.diff

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLayoutDirection
import com.tajchert.trefoil.core.model.DIFF_MAX_ROWS
import com.tajchert.trefoil.core.model.DiffChange
import com.tajchert.trefoil.core.model.DiffDocument
import com.tajchert.trefoil.core.model.DiffFile
import com.tajchert.trefoil.core.model.DiffLineKind
import com.tajchert.trefoil.core.model.DiffRow
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfChip
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilColors
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/*
 * Diff viewer (plan D3-D6). One LazyColumn over the flattened rows of a DiffDocument: a sticky header per file, hunk
 * rows, and line rows with pinned gutters. In no-wrap mode all code cells share ONE horizontal offset that is applied
 * in a graphicsLayer, so a horizontal drag only invalidates draw layers (no recomposition, no re-measure). Collapsed
 * files fold to their header plus a "Show N lines" row. Diff text and paths are conversation content: never log them.
 */

private val CodeSp = 12.sp
private val GutterSp = 11.sp
private val LineHeightSp = 18.sp
private val EdgePad = 8.dp
private val GutterGap = 6.dp
private const val MonoAdvance = 0.6f // JetBrains Mono advance width, in em

private class DiffMonoStyleCache(
    val base: TextStyle,
    val code: TextStyle,
    val gutter: TextStyle,
)

@Volatile
private var diffMonoStyleCache: DiffMonoStyleCache? = null

private fun resolveDiffMonoStyles(): DiffMonoStyleCache {
    val base = TrefoilType.mono
    val cached = diffMonoStyleCache
    if (cached != null && cached.base === base) return cached
    return DiffMonoStyleCache(
        base = base,
        code = base.copy(fontWeight = FontWeight.Normal, fontSize = CodeSp, lineHeight = LineHeightSp),
        gutter = base.copy(fontWeight = FontWeight.Normal, fontSize = GutterSp, lineHeight = LineHeightSp, textAlign = TextAlign.End),
    ).also { diffMonoStyleCache = it }
}

private val CodeStyle: TextStyle get() = resolveDiffMonoStyles().code
private val GutterStyle: TextStyle get() = resolveDiffMonoStyles().gutter

/**
 * Which files the user has folded or unfolded, keyed by [DiffFile.index]. Starts from each file's `collapsedByDefault`.
 * Hoist it (see [rememberDiffCollapseState]) to expand a file from outside or to make [scrollToFile] exact.
 */
@Stable
class DiffCollapseState internal constructor(private val defaults: Map<Int, Boolean>) {
    private val overrides = mutableStateMapOf<Int, Boolean>()

    internal var collapseVersion: Int = 0
        private set
    internal var activeVisibleRows: VisibleDiffRows? = null
    internal var activeVisibleCollapseVersion: Int = -1
    internal var activeSideBySideRows: SideBySideDiffRows? = null
    internal var activeSideBySideMode: Boolean = false
    internal var activeSideBySideCollapseVersion: Int = -1
    internal var awaitingSideBySide: Boolean by mutableStateOf(false)
    internal var renderedModeToken: Int by mutableIntStateOf(0)
    internal var renderedForDocument: DiffDocument? by mutableStateOf(null)

    fun isCollapsed(fileIndex: Int): Boolean = overrides[fileIndex] ?: defaults[fileIndex] ?: false
    fun setCollapsed(fileIndex: Int, collapsed: Boolean) {
        val prev = isCollapsed(fileIndex)
        overrides[fileIndex] = collapsed
        if (prev != collapsed) collapseVersion++
    }
    fun toggle(fileIndex: Int) = setCollapsed(fileIndex, !isCollapsed(fileIndex))
}

/** The collapse state of [document]; starts over when a different document arrives. */
@Composable
fun rememberDiffCollapseState(document: DiffDocument): DiffCollapseState =
    remember(document) { DiffCollapseState(document.files.associate { it.index to it.collapsedByDefault }) }

/**
 * Scrolls the viewer's [LazyListState] so file [fileIndex] ([DiffFile.index]) starts at the top. Pass the viewer's
 * [collapseState] when the user can fold files, so earlier folded files are counted correctly; otherwise each file's
 * `collapsedByDefault` is assumed. Does nothing for an unknown file.
 */
suspend fun LazyListState.scrollToFile(document: DiffDocument, fileIndex: Int, collapseState: DiffCollapseState? = null) {
    val index = when {
        collapseState == null -> diffItemIndexOfFile(document, fileIndex)
        collapseState.activeSideBySideMode -> {
            val cached = collapseState.activeSideBySideRows?.takeIf {
                it.document === document &&
                    collapseState.activeSideBySideCollapseVersion == collapseState.collapseVersion
            }
            val sideRows = cached ?: buildSideBySideDiffRows(document, collapseState::isCollapsed)
            diffItemIndexOfFile(document, fileIndex, sideRows)
        }
        else -> {
            val cached = collapseState.activeVisibleRows?.takeIf {
                it.document === document &&
                    collapseState.activeVisibleCollapseVersion == collapseState.collapseVersion
            }
            if (cached != null) diffItemIndexOfFile(document, fileIndex, cached)
            else diffItemIndexOfFile(document, fileIndex, collapseState::isCollapsed)
        }
    } ?: return
    scrollToItem(index)
}

/** The shared horizontal offset of all code cells in no-wrap mode (pixels scrolled; 0 = left edge). */
@Stable
internal class DiffHorizontalScroll {
    var offset by mutableFloatStateOf(0f)
        private set
    var max by mutableFloatStateOf(0f)
        private set

    val scrollable: ScrollableState = ScrollableState { delta ->
        val next = (offset + delta).coerceIn(0f, max)
        val consumed = next - offset
        offset = next
        consumed
    }

    fun updateMax(value: Float) {
        max = value.coerceAtLeast(0f)
        if (offset > max) offset = max
    }
}

@Immutable
private class DiffPalette(c: TrefoilColors) {
    private val weak = if (c.isDark) .16f else .12f
    private val strong = if (c.isDark) .40f else .30f
    val addBg = c.green.copy(alpha = weak)
    val delBg = c.red.copy(alpha = weak)
    val addWord = c.green.copy(alpha = strong)
    val delWord = c.red.copy(alpha = strong)
    val hunkBg = c.blue.copy(alpha = if (c.isDark) .12f else .10f)
}

private fun isWideDiffChar(ch: Char): Boolean {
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

/**
 * Computes visual display columns for a single diff line up to [DIFF_MAX_RENDER_CHARS], using an upper-bound short-circuit
 * against [currentBest] and a tight ASCII / non-wide fast path when no tabs or wide codepoints (`>= 0x1100`) occur.
 */
private fun diffLineDisplayColumns(text: String, currentBest: Float = 0f): Float {
    val len = text.length
    if (len == 0) return 0f
    val maxFactor = if (DIFF_TAB_WIDTH > 2) DIFF_TAB_WIDTH else 2
    val upperBound = minOf(len.toLong() * maxFactor.toLong(), DIFF_MAX_RENDER_CHARS.toLong() * 2L).toFloat()
    if (upperBound <= currentBest) return currentBest

    val asciiLimit = minOf(len, DIFF_MAX_RENDER_CHARS)
    var i = 0
    while (i < asciiLimit) {
        val ch = text[i]
        if (ch == '\t' || ch.code >= 0x1100) break
        i++
    }
    if (i == asciiLimit) return asciiLimit.toFloat()

    var cols = i.toFloat()
    var rendered = i
    while (i < len && rendered < DIFF_MAX_RENDER_CHARS) {
        val ch = text[i]
        if (ch == '\t') {
            val add = minOf(DIFF_TAB_WIDTH, DIFF_MAX_RENDER_CHARS - rendered)
            cols += add
            rendered += add
        } else {
            cols += if (isWideDiffChar(ch)) 2f else 1f
            rendered++
        }
        i++
    }
    return cols
}

/** Estimates maximum visual column width across lines, accounting for tab expansion and full-width CJK glyphs. */
internal fun maxDiffDisplayColumns(document: DiffDocument): Float {
    var best = 0f
    val rows = document.rows
    for (i in rows.indices) {
        val row = rows[i]
        if (row !is DiffRow.Line) continue
        val cols = diffLineDisplayColumns(row.text, best)
        if (cols > best) best = cols
    }
    return best
}

@Immutable
private data class DiffLayoutScan(
    val numberDigits: Int,
    val maxChars: Int,
    val maxDisplayColumns: Float,
    val widestLineText: String = "",
    val longestLineText: String = "",
)

private fun decimalDigits(n: Int): Int = when {
    n < 10 -> 1
    n < 100 -> 2
    n < 1_000 -> 3
    n < 10_000 -> 4
    n < 100_000 -> 5
    n < 1_000_000 -> 6
    else -> n.toString().length
}

private const val DIFF_ASYNC_LAYOUT_SCAN_THRESHOLD = 2_000
private const val DIFF_INITIAL_SCAN_SAMPLE_ROWS = 500

private fun scanDiffLayoutMetrics(document: DiffDocument, maxRows: Int = document.rows.size): DiffLayoutScan {
    val rows = document.rows
    val limit = minOf(rows.size, maxRows)
    var maxLineNumber = 0
    var maxChars = 0
    var bestCols = 0f
    var widestLine = ""
    var longestLine = ""
    for (i in 0 until limit) {
        val row = rows[i]
        if (row !is DiffRow.Line) continue
        val oldNum = row.oldNumber ?: 0
        if (oldNum > maxLineNumber) maxLineNumber = oldNum
        val newNum = row.newNumber ?: 0
        if (newNum > maxLineNumber) maxLineNumber = newNum
        val text = row.text
        val cappedLen = minOf(text.length, DIFF_MAX_RENDER_CHARS)
        if (cappedLen > maxChars) {
            maxChars = cappedLen
            longestLine = if (text.length > cappedLen) text.take(cappedLen) else text
        }
        val cols = diffLineDisplayColumns(text, bestCols)
        if (cols > bestCols) {
            bestCols = cols
            widestLine = if (text.length > DIFF_MAX_RENDER_CHARS) text.take(DIFF_MAX_RENDER_CHARS) else text
        }
    }
    val rawDigits = decimalDigits(maxLineNumber)
    val numberDigits = maxOf(2, rawDigits)
    return DiffLayoutScan(
        numberDigits = numberDigits,
        maxChars = maxChars,
        maxDisplayColumns = bestCols,
        widestLineText = widestLine,
        longestLineText = longestLine,
    )
}

@Immutable
private class DiffDims(density: Density, scan: DiffLayoutScan, textMeasurer: TextMeasurer? = null) {
    val numberWidth: Dp
    val gutterWidth: Dp
    val markerWidth: Dp
    val gutterPx: Float
    val sideGutterPx: Float
    /** Width of the longest (capped) line plus its right padding, in pixels. */
    val contentPx: Float

    init {
        with(density) {
            val approxNumberWidth = (scan.numberDigits * GutterSp.value * MonoAdvance).sp.toDp()
            val measuredNumberWidth = textMeasurer?.measure(
                text = AnnotatedString("0".repeat(scan.numberDigits.coerceAtLeast(2))),
                style = GutterStyle,
                softWrap = false,
                maxLines = 1,
            )?.size?.width?.toDp() ?: 0.dp
            numberWidth = maxOf(approxNumberWidth, measuredNumberWidth)

            val approxMarkerWidth = (CodeSp.value * MonoAdvance).sp.toDp()
            val measuredMarkerWidth = textMeasurer?.measure(
                text = AnnotatedString("+"),
                style = CodeStyle,
                softWrap = false,
                maxLines = 1,
            )?.size?.width?.toDp() ?: 0.dp
            markerWidth = maxOf(approxMarkerWidth, measuredMarkerWidth)

            gutterWidth = EdgePad + numberWidth + GutterGap + numberWidth + GutterGap + markerWidth + GutterGap
            gutterPx = gutterWidth.toPx()
            sideGutterPx = (EdgePad + numberWidth + GutterGap).toPx()
            // Account for tab expansion, full-width CJK glyphs, and non-monospace code fonts.
            val cols = minOf(maxOf(scan.maxChars.toFloat(), scan.maxDisplayColumns), DIFF_MAX_RENDER_CHARS * 2f)
            val approxContentPx = (cols * 1.05f + 8f) * CodeSp.toPx() * MonoAdvance + EdgePad.toPx()
            val measuredWidestPx = if (textMeasurer != null && scan.widestLineText.isNotEmpty()) {
                textMeasurer.measure(
                    text = AnnotatedString(scan.widestLineText),
                    style = CodeStyle,
                    softWrap = false,
                    maxLines = 1,
                ).size.width.toFloat()
            } else {
                0f
            }
            val measuredLongestPx = if (textMeasurer != null && scan.longestLineText.isNotEmpty() && scan.longestLineText != scan.widestLineText) {
                textMeasurer.measure(
                    text = AnnotatedString(scan.longestLineText),
                    style = CodeStyle,
                    softWrap = false,
                    maxLines = 1,
                ).size.width.toFloat()
            } else {
                0f
            }
            val measuredTotalPx = maxOf(measuredWidestPx, measuredLongestPx)
            contentPx = if (measuredTotalPx > 0f) {
                maxOf(approxContentPx, measuredTotalPx + EdgePad.toPx() + 16.dp.toPx())
            } else {
                approxContentPx
            }
        }
    }
}

@Composable
fun DiffViewer(
    document: DiffDocument,
    modifier: Modifier = Modifier,
    wrap: Boolean = false,
    onWrapChange: ((Boolean) -> Unit)? = null,
    state: LazyListState = rememberLazyListState(),
    collapseState: DiffCollapseState = rememberDiffCollapseState(document),
) {
    val c = Tf.colors
    val palette = remember(c) { DiffPalette(c) }
    val isLargeDocument = document.rows.size > DIFF_ASYNC_LAYOUT_SCAN_THRESHOLD
    val initialLayoutScan = remember(document) {
        if (isLargeDocument) scanDiffLayoutMetrics(document, DIFF_INITIAL_SCAN_SAMPLE_ROWS)
        else scanDiffLayoutMetrics(document)
    }
    var layoutScan by remember(document) { mutableStateOf(initialLayoutScan) }
    LaunchedEffect(document) {
        if (isLargeDocument) {
            layoutScan = withContext(Dispatchers.Default) { scanDiffLayoutMetrics(document) }
        }
    }
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer(cacheSize = 16)
    val dims = remember(textMeasurer, density.density, density.fontScale, layoutScan) { DiffDims(density, layoutScan, textMeasurer) }
    val visible by remember(document, collapseState) { derivedStateOf { buildVisibleDiffRows(document, collapseState::isCollapsed) } }
    val unifiedFileHeaders by remember(visible) { derivedStateOf { collectUnifiedFileHeaderIndices(visible) } }
    val hScroll = remember(document) { DiffHorizontalScroll() }
    var viewportPx by remember { mutableIntStateOf(0) }
    var preferredMode by rememberSaveable { mutableStateOf(DiffViewMode.Unified) }
    var sideBySideRows by remember(document) { mutableStateOf<SideBySideDiffRows?>(null) }
    var sideBySideCollapseVersion by remember(document) { mutableIntStateOf(-1) }

    // Code is left-to-right whatever the UI language; this also keeps the shared offset's sign simple.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.background(c.screenBg)) {
            val canSideBySide = maxWidth >= DIFF_SIDE_BY_SIDE_MIN_WIDTH_DP.dp
            val effectiveMode = if (canSideBySide) preferredMode else DiffViewMode.Unified
            val currentCollapseVersion = collapseState.collapseVersion

            LaunchedEffect(document, visible, effectiveMode, currentCollapseVersion) {
                if (effectiveMode == DiffViewMode.SideBySide) {
                    val built = withContext(Dispatchers.Default) {
                        buildSideBySideDiffRows(document, visible)
                    }
                    sideBySideRows = built
                    sideBySideCollapseVersion = currentCollapseVersion
                }
            }

            LaunchedEffect(dims, viewportPx, wrap, effectiveMode) {
                val maxScroll = if (wrap) {
                    0f
                } else if (effectiveMode == DiffViewMode.SideBySide) {
                    val halfCodeWidth = ((viewportPx - 1f) / 2f) - dims.sideGutterPx
                    dims.contentPx - halfCodeWidth
                } else {
                    dims.contentPx - (viewportPx - dims.gutterPx)
                }
                hScroll.updateMax(maxScroll)
            }

            Column(Modifier.fillMaxSize()) {
                if (onWrapChange != null || canSideBySide) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.s1)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (canSideBySide) {
                            DiffViewModeToggle(
                                mode = preferredMode,
                                onModeChange = { preferredMode = it },
                            )
                        }
                        if (onWrapChange != null) {
                            TfChip(tr("Wrap lines", "自动换行"), onClick = { onWrapChange(!wrap) }, selected = wrap, dense = true)
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                }

                val activeSideRows = if (effectiveMode == DiffViewMode.SideBySide) sideBySideRows else null
                val renderedSideBySide = activeSideRows != null
                val sideRowsUpToDate = activeSideRows != null &&
                    activeSideRows.document === document &&
                    sideBySideCollapseVersion == currentCollapseVersion
                val awaitingSideBySide = effectiveMode == DiffViewMode.SideBySide && !sideRowsUpToDate
                SideEffect {
                    val modeChanged = collapseState.activeSideBySideMode != renderedSideBySide
                    collapseState.activeVisibleRows = visible
                    collapseState.activeVisibleCollapseVersion = currentCollapseVersion
                    if (renderedSideBySide) {
                        collapseState.activeSideBySideRows = activeSideRows
                        collapseState.activeSideBySideMode = true
                        collapseState.activeSideBySideCollapseVersion = sideBySideCollapseVersion
                    } else {
                        collapseState.activeSideBySideRows = null
                        collapseState.activeSideBySideMode = false
                        collapseState.activeSideBySideCollapseVersion = -1
                    }
                    collapseState.awaitingSideBySide = awaitingSideBySide
                    collapseState.renderedForDocument = document
                    if (modeChanged) {
                        collapseState.renderedModeToken++
                    }
                }
                LazyColumn(
                    state = state,
                    modifier = Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewportPx = it.width }
                        .then(if (wrap) Modifier else Modifier.scrollable(hScroll.scrollable, Orientation.Horizontal, reverseDirection = true)),
                ) {
                    if (diffBannerCount(document) > 0) {
                        item(key = "banner", contentType = "banner") { DiffBanner(document) }
                    }
                    if (activeSideRows != null) {
                        diffSideBySideItems(document, activeSideRows, collapseState, wrap, hScroll, dims, palette)
                    } else {
                        diffUnifiedItems(document, visible, unifiedFileHeaders, collapseState, wrap, hScroll, dims, palette)
                    }
                }
            }
        }
    }
}

private fun collectUnifiedFileHeaderIndices(rows: VisibleDiffRows): IntArray {
    var buf = IntArray(maxOf(8, rows.document.files.size))
    var count = 0
    for (i in 0 until rows.size) {
        if (rows.isFileHeader(i)) {
            if (count == buf.size) buf = buf.copyOf(count * 2)
            buf[count++] = i
        }
    }
    return buf.copyOf(count)
}

private fun LazyListScope.diffSideBySideItems(
    document: DiffDocument,
    rows: SideBySideDiffRows,
    collapseState: DiffCollapseState,
    wrap: Boolean,
    hScroll: DiffHorizontalScroll,
    dims: DiffDims,
    palette: DiffPalette,
) {
    val headers = rows.fileHeaderIndices
    val total = rows.size
    if (total == 0) return

    fun emitRange(start: Int, endExclusive: Int) {
        val count = endExclusive - start
        if (count <= 0) return
        items(
            count = count,
            key = { rows.key(start + it) },
            contentType = { rows.kind(start + it) },
        ) { offset ->
            val index = start + offset
            if (rows.isFullSpan(index)) {
                when (val row = rows.fullSpanRow(index)) {
                    is DiffRow.Hunk -> DiffHunkRow(row, palette)
                    is DiffRow.Notice -> DiffNoticeRow(row)
                    is DiffRow.FileHeader, is DiffRow.Line -> Unit
                    null -> {
                        val file = document.fileByIndex(rows.collapsedFileIndex(index))
                        if (file != null) DiffCollapsedRow(file.lineCount, onShow = { collapseState.setCollapsed(file.index, false) })
                    }
                }
            } else {
                SideBySideLineRow(
                    left = rows.leftLine(index),
                    right = rows.rightLine(index),
                    wrap = wrap,
                    hScroll = hScroll,
                    numberWidth = dims.numberWidth,
                    addBg = palette.addBg,
                    delBg = palette.delBg,
                    addWord = palette.addWord,
                    delWord = palette.delWord,
                )
            }
        }
    }

    var cursor = 0
    for (h in headers.indices) {
        val headerIndex = headers[h]
        if (headerIndex > cursor) emitRange(cursor, headerIndex)
        val header = rows.fullSpanRow(headerIndex) as DiffRow.FileHeader
        stickyHeader(key = header.id, contentType = SideBySideItemKind.FileHeader) {
            val file = document.fileByIndex(header.fileIndex)
            if (file != null) {
                val collapsed = collapseState.isCollapsed(file.index)
                DiffFileHeader(file, collapsed, onToggle = { collapseState.toggle(file.index) })
            }
        }
        cursor = headerIndex + 1
    }
    if (cursor < total) emitRange(cursor, total)
}

private fun LazyListScope.diffUnifiedItems(
    document: DiffDocument,
    rows: VisibleDiffRows,
    fileHeaderIndices: IntArray,
    collapseState: DiffCollapseState,
    wrap: Boolean,
    hScroll: DiffHorizontalScroll,
    dims: DiffDims,
    palette: DiffPalette,
) {
    val total = rows.size
    if (total == 0) return

    fun emitRange(start: Int, endExclusive: Int) {
        val count = endExclusive - start
        if (count <= 0) return
        items(count = count, key = { rows.key(start + it) }, contentType = { rows.kind(start + it) }) { offset ->
            val index = start + offset
            val row = rows.row(index)
            when (row) {
                is DiffRow.Line -> DiffLineRow(row, wrap, hScroll, dims, palette)
                is DiffRow.Hunk -> DiffHunkRow(row, palette)
                is DiffRow.Notice -> DiffNoticeRow(row)
                is DiffRow.FileHeader -> Unit // handled above
                null -> {
                    val file = document.fileByIndex(rows.collapsedFileIndex(index))
                    if (file != null) DiffCollapsedRow(file.lineCount, onShow = { collapseState.setCollapsed(file.index, false) })
                }
            }
        }
    }

    var cursor = 0
    for (h in fileHeaderIndices.indices) {
        val headerIndex = fileHeaderIndices[h]
        if (headerIndex > cursor) emitRange(cursor, headerIndex)
        val header = rows.row(headerIndex) as DiffRow.FileHeader
        stickyHeader(key = header.id, contentType = DiffItemKind.FileHeader) {
            val file = document.fileByIndex(header.fileIndex)
            if (file != null) {
                val collapsed = collapseState.isCollapsed(file.index)
                DiffFileHeader(file, collapsed, onToggle = { collapseState.toggle(file.index) })
            }
        }
        cursor = headerIndex + 1
    }
    if (cursor < total) emitRange(cursor, total)
}

@Composable
private fun DiffBanner(document: DiffDocument) {
    val c = Tf.colors
    Column(Modifier.fillMaxWidth().background(c.amberSoft).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (document.truncated) Text(tr("This diff was cut off by the server. Changes after this point are not shown.", "此差异已被服务端截断，后续变更未显示。"), style = TrefoilType.meta, color = c.amber)
        if (document.rowCapHit) {
            val formattedMax = "%,d".format(Locale.US, DIFF_MAX_ROWS)
            Text(tr("Only the first $formattedMax rows are shown. Later changes are not shown.", "仅显示前 $formattedMax 行，后续变更未显示。"), style = TrefoilType.meta, color = c.amber)
        }
    }
}

@Composable
private fun DiffFileHeader(file: DiffFile, collapsed: Boolean, onToggle: () -> Unit) {
    val c = Tf.colors
    val collapsible = file.isCollapsible()
    val toggleLabel = if (collapsed) tr("Expand file", "展开文件") else tr("Collapse file", "折叠文件")
    val stateDesc = if (collapsed) tr("Collapsed", "已折叠") else tr("Expanded", "已展开")
    val headerBg = if (c.hasBackdrop) c.s2.copy(alpha = 0.96f).compositeOver(c.bg) else c.s2
    Column(Modifier.fillMaxWidth().background(headerBg)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .then(
                    if (collapsible) Modifier
                        .clickable(onClickLabel = toggleLabel, role = Role.Button, onClick = onToggle)
                        .semantics { stateDescription = stateDesc }
                    else Modifier,
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (collapsible) Icon(if (collapsed) TfIcons.ChevronRight else TfIcons.ChevronDown, null, Modifier.size(16.dp), tint = c.muted)
            else Spacer(Modifier.size(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val repository = file.repository
                if (repository != null) Text(repository, style = TrefoilType.mono.copy(fontSize = 11.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val oldPath = file.oldPath
                if (oldPath != null && oldPath != file.path) {
                    Text(oldPath, style = TrefoilType.mono, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("→ ${file.path}", style = TrefoilType.mono, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else {
                    Text(file.path, style = TrefoilType.mono, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChangeBadge(file.change)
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
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
    }
}

@Composable
private fun ChangeBadge(change: DiffChange) {
    val c = Tf.colors
    val (label, fg, bg) = when (change) {
        DiffChange.Added -> Triple(tr("Added", "新增"), c.green, c.green.copy(alpha = .16f))
        DiffChange.Deleted -> Triple(tr("Deleted", "删除"), c.red, c.red.copy(alpha = .16f))
        DiffChange.Modified -> Triple(tr("Modified", "修改"), c.blue, c.blueSoft)
        DiffChange.Renamed -> Triple(tr("Renamed", "重命名"), c.amber, c.amberSoft)
        DiffChange.Binary -> Triple(tr("Binary", "二进制"), c.muted, c.s3)
    }
    Text(
        label.uppercase(Locale.ROOT), style = TrefoilType.section.copy(fontSize = 10.sp, lineHeight = 14.sp), color = fg,
        modifier = Modifier.background(bg, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
private fun DiffHunkRow(row: DiffRow.Hunk, palette: DiffPalette) {
    Text(
        row.header, style = TrefoilType.mono.copy(fontSize = 11.sp, lineHeight = LineHeightSp), color = Tf.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().background(palette.hunkBg).padding(horizontal = EdgePad, vertical = 3.dp),
    )
}

@Composable
private fun DiffNoticeRow(row: DiffRow.Notice) {
    Text(
        row.text, style = TrefoilType.meta.copy(fontStyle = FontStyle.Italic), color = Tf.colors.muted,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

@Composable
private fun DiffCollapsedRow(lineCount: Int, onShow: () -> Unit) {
    val c = Tf.colors
    val label = if (lineCount > 0) tr("Show $lineCount ${if (lineCount == 1) "line" else "lines"}", "显示 $lineCount 行") else tr("Show changes", "显示变更")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).background(c.s1).clickable(role = Role.Button, onClick = onShow).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RollingNumericText(label, style = TrefoilType.meta, color = c.accent)
    }
}

@Composable
private fun DiffLineRow(row: DiffRow.Line, wrap: Boolean, hScroll: DiffHorizontalScroll, dims: DiffDims, palette: DiffPalette) {
    val c = Tf.colors
    val background = when (row.kind) {
        DiffLineKind.Add -> palette.addBg
        DiffLineKind.Del -> palette.delBg
        DiffLineKind.Context -> Color.Transparent
    }
    val word = if (row.kind == DiffLineKind.Del) palette.delWord else palette.addWord
    // Built once per row and cached while it stays composed; a new document brings new row objects.
    val text = remember(row, word) { buildDiffLineText(row.text, row.wordRanges, word) }
    val marker = when (row.kind) {
        DiffLineKind.Add -> "+"
        DiffLineKind.Del -> "-"
        DiffLineKind.Context -> ""
    }
    val markerColor = when (row.kind) {
        DiffLineKind.Add -> c.green
        DiffLineKind.Del -> c.red
        DiffLineKind.Context -> c.muted
    }
    Row(Modifier.fillMaxWidth().background(background).padding(start = EdgePad), verticalAlignment = Alignment.Top) {
        Text(row.oldNumber?.toString().orEmpty(), style = GutterStyle, color = c.muted, softWrap = false, maxLines = 1, modifier = Modifier.width(dims.numberWidth))
        Spacer(Modifier.width(GutterGap))
        Text(row.newNumber?.toString().orEmpty(), style = GutterStyle, color = c.muted, softWrap = false, maxLines = 1, modifier = Modifier.width(dims.numberWidth))
        Spacer(Modifier.width(GutterGap))
        Text(marker, style = CodeStyle, color = markerColor, softWrap = false, maxLines = 1, modifier = Modifier.width(dims.markerWidth))
        Spacer(Modifier.width(GutterGap))
        if (wrap) {
            Text(text, style = CodeStyle, color = c.text, modifier = Modifier.weight(1f).padding(end = EdgePad))
        } else {
            Box(Modifier.weight(1f).clipToBounds()) {
                Text(
                    text, style = CodeStyle, color = c.text, softWrap = false, maxLines = 1, overflow = TextOverflow.Clip,
                    modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true).graphicsLayer { translationX = -hScroll.offset },
                )
            }
        }
    }
}
