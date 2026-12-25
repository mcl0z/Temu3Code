package com.tajchert.trefoil.ui.diff

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.DiffDocument
import com.tajchert.trefoil.core.model.DiffLineKind
import com.tajchert.trefoil.core.model.DiffRow
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Minimum viewer width (dp) to offer the Unified / Side-by-side toggle. */
internal const val DIFF_SIDE_BY_SIDE_MIN_WIDTH_DP = 840

/** Maximum length per line for word-level highlighting in side-by-side paired rows (performance budget). */
internal const val SIDE_BY_SIDE_WORD_DIFF_MAX_LINE_LENGTH = 400
private const val SIDE_BY_SIDE_ASYNC_WORD_DIFF_PRODUCT = 1_600
private val EmptyWordRangePair: Pair<IntArray?, IntArray?> = null to null

internal enum class DiffViewMode { Unified, SideBySide }

internal enum class SideBySideItemKind { FileHeader, Hunk, LinePair, Notice, Collapsed }

internal const val SIDE_ROW_EMPTY = -1
internal const val SIDE_ROW_FULL_SPAN = -2
private const val SIDE_COLLAPSED_OFFSET = 10

private fun encodeSideCollapsed(fileIndex: Int): Int = -(fileIndex + SIDE_COLLAPSED_OFFSET)
private fun decodeSideCollapsed(code: Int): Int = if (code <= -SIDE_COLLAPSED_OFFSET) -(code + SIDE_COLLAPSED_OFFSET) else -1

/**
 * Side-by-side projection of a [DiffDocument] backed by two flat [IntArray]s (zero per-row wrapper objects):
 * - Full-span rows (FileHeader / Hunk / Notice / Collapsed) have `rightCodes[i] == SIDE_ROW_FULL_SPAN`
 *   and store either the document row index (`>= 0`) or an encoded collapsed file index (`<= -10`) in `leftCodes[i]`.
 * - Code rows store a document row index (`>= 0`) or [SIDE_ROW_EMPTY] (`-1`) in each side.
 */
internal class SideBySideDiffRows(
    internal val document: DiffDocument,
    internal val leftCodes: IntArray,
    internal val rightCodes: IntArray,
    internal val fileHeaderIndices: IntArray = computeSideBySideFileHeaderIndices(document, leftCodes, rightCodes),
) {
    private val keyStride: Long = maxOf(131_072L, document.rows.size.toLong() + 2L)

    val size: Int get() = leftCodes.size

    fun isFullSpan(index: Int): Boolean = rightCodes[index] == SIDE_ROW_FULL_SPAN

    fun fullSpanRow(index: Int): DiffRow? {
        if (!isFullSpan(index)) return null
        val code = leftCodes[index]
        return if (code >= 0) document.rows[code] else null
    }

    fun collapsedFileIndex(index: Int): Int =
        if (isFullSpan(index)) decodeSideCollapsed(leftCodes[index]) else -1

    fun leftLine(index: Int): DiffRow.Line? {
        if (isFullSpan(index)) return null
        val code = leftCodes[index]
        return if (code >= 0) document.rows[code] as? DiffRow.Line else null
    }

    fun rightLine(index: Int): DiffRow.Line? {
        if (isFullSpan(index)) return null
        val code = rightCodes[index]
        return if (code >= 0) document.rows[code] as? DiffRow.Line else null
    }

    fun isFileHeader(index: Int): Boolean = fullSpanRow(index) is DiffRow.FileHeader

    fun kind(index: Int): SideBySideItemKind {
        if (!isFullSpan(index)) return SideBySideItemKind.LinePair
        return when (fullSpanRow(index)) {
            is DiffRow.FileHeader -> SideBySideItemKind.FileHeader
            is DiffRow.Hunk -> SideBySideItemKind.Hunk
            is DiffRow.Notice -> SideBySideItemKind.Notice
            is DiffRow.Line -> SideBySideItemKind.LinePair
            null -> SideBySideItemKind.Collapsed
        }
    }

    /** Stable, unique, saveable LazyColumn key for item [index]. */
    fun key(index: Int): Any {
        if (isFullSpan(index)) {
            val row = fullSpanRow(index)
            return row?.id ?: "sbs-collapsed-${collapsedFileIndex(index)}"
        }
        val l = leftCodes[index].toLong() + 1L
        val r = rightCodes[index].toLong() + 1L
        // Always strictly negative so it never collides with non-negative DiffRow.id values.
        return -(1L + l * keyStride + r)
    }

    fun indexOfRow(rowIndex: Int): Int {
        if (rowIndex < 0) return -1
        for (i in 0 until size) {
            if (leftCodes[i] == rowIndex || rightCodes[i] == rowIndex) return i
        }
        return -1
    }
}

private fun computeSideBySideFileHeaderIndices(
    document: DiffDocument,
    leftCodes: IntArray,
    rightCodes: IntArray,
): IntArray {
    val rows = document.rows
    var buf = IntArray(maxOf(8, document.files.size))
    var count = 0
    for (i in leftCodes.indices) {
        if (rightCodes[i] == SIDE_ROW_FULL_SPAN) {
            val code = leftCodes[i]
            if (code >= 0 && rows[code] is DiffRow.FileHeader) {
                if (count == buf.size) buf = buf.copyOf(count * 2)
                buf[count++] = i
            }
        }
    }
    return buf.copyOf(count)
}

/**
 * Pairs contiguous Deleted + Added line runs side by side in a single linear pass, emitting two flat [IntArray]s.
 * Designed to run on [kotlinx.coroutines.Dispatchers.Default] for large diffs.
 */
internal fun buildSideBySideDiffRows(
    document: DiffDocument,
    visible: VisibleDiffRows,
): SideBySideDiffRows {
    val count = visible.size
    if (count == 0) return SideBySideDiffRows(document, IntArray(0), IntArray(0), IntArray(0))

    val rows = document.rows
    val leftOut = IntArray(count)
    val rightOut = IntArray(count)
    var outN = 0
    var headerBuf = IntArray(maxOf(8, document.files.size))
    var headerCount = 0

    var delBuf = IntArray(16)
    var delSize = 0
    var addBuf = IntArray(16)
    var addSize = 0

    fun pushDel(rowIdx: Int) {
        if (delSize == delBuf.size) delBuf = delBuf.copyOf(delSize * 2)
        delBuf[delSize++] = rowIdx
    }

    fun pushAdd(rowIdx: Int) {
        if (addSize == addBuf.size) addBuf = addBuf.copyOf(addSize * 2)
        addBuf[addSize++] = rowIdx
    }

    fun flushRuns() {
        val pairedRows = maxOf(delSize, addSize)
        for (k in 0 until pairedRows) {
            leftOut[outN] = if (k < delSize) delBuf[k] else SIDE_ROW_EMPTY
            rightOut[outN] = if (k < addSize) addBuf[k] else SIDE_ROW_EMPTY
            outN++
        }
        delSize = 0
        addSize = 0
    }

    for (i in 0 until count) {
        val code = visible.codeAt(i)
        if (code < 0) {
            flushRuns()
            val fileIndex = -(code + 1)
            leftOut[outN] = encodeSideCollapsed(fileIndex)
            rightOut[outN] = SIDE_ROW_FULL_SPAN
            outN++
            continue
        }
        val row = rows[code]
        if (row !is DiffRow.Line) {
            flushRuns()
            if (row is DiffRow.FileHeader) {
                if (headerCount == headerBuf.size) headerBuf = headerBuf.copyOf(headerCount * 2)
                headerBuf[headerCount++] = outN
            }
            leftOut[outN] = code
            rightOut[outN] = SIDE_ROW_FULL_SPAN
            outN++
            continue
        }
        when (row.kind) {
            DiffLineKind.Context -> {
                flushRuns()
                leftOut[outN] = code
                rightOut[outN] = code
                outN++
            }
            DiffLineKind.Del -> {
                if (addSize > 0) flushRuns()
                pushDel(code)
            }
            DiffLineKind.Add -> {
                pushAdd(code)
            }
        }
    }
    flushRuns()

    return SideBySideDiffRows(
        document = document,
        leftCodes = leftOut.copyOf(outN),
        rightCodes = rightOut.copyOf(outN),
        fileHeaderIndices = headerBuf.copyOf(headerCount),
    )
}

internal fun buildSideBySideDiffRows(
    document: DiffDocument,
    isCollapsed: (fileIndex: Int) -> Boolean = { false },
): SideBySideDiffRows = buildSideBySideDiffRows(document, buildVisibleDiffRows(document, isCollapsed))

/**
 * Resolves word-level diff ranges for a side-by-side row pair under the performance budget:
 * only paired Del/Add lines where both lines are `<= 400` characters receive word-level highlights.
 * Reuses precomputed [DiffRow.Line.wordRanges] when present; computes lightweight token LCS otherwise.
 */
internal fun resolveSideBySideWordRanges(
    left: DiffRow.Line?,
    right: DiffRow.Line?,
): Pair<IntArray?, IntArray?> {
    if (left == null || right == null) return null to null
    if (left.kind != DiffLineKind.Del || right.kind != DiffLineKind.Add) return null to null
    if (left.text.length > SIDE_BY_SIDE_WORD_DIFF_MAX_LINE_LENGTH || right.text.length > SIDE_BY_SIDE_WORD_DIFF_MAX_LINE_LENGTH) {
        return null to null
    }
    if (left.wordRanges != null || right.wordRanges != null) {
        return left.wordRanges to right.wordRanges
    }
    return computeWordDiffRanges(left.text, right.text)
}

private const val TOKEN_WORD = 0
private const val TOKEN_SPACE = 1
private const val TOKEN_SYMBOL = 2
private const val TOKEN_SINGLE = 3
private const val WORD_DIFF_LCS_CELL_CAP = 20_000

private fun tokenCharKind(c: Char): Int = when {
    c == '_' || c.isLetterOrDigit() -> TOKEN_WORD
    c.isWhitespace() -> TOKEN_SPACE
    c in "()[]{}\"'.,:;`" -> TOKEN_SINGLE
    else -> TOKEN_SYMBOL
}

private fun tokenizeForWordDiff(s: String): IntArray {
    val starts = IntArray(s.length + 1)
    var count = 0
    var i = 0
    while (i < s.length) {
        val kind = tokenCharKind(s[i])
        starts[count++] = i
        i++
        if (kind != TOKEN_SINGLE) {
            while (i < s.length && tokenCharKind(s[i]) == kind) i++
        }
    }
    starts[count] = s.length
    return starts.copyOf(count + 1)
}

private fun tokensEqual(a: String, aStarts: IntArray, ai: Int, b: String, bStarts: IntArray, bi: Int): Boolean {
    val aLen = aStarts[ai + 1] - aStarts[ai]
    val bLen = bStarts[bi + 1] - bStarts[bi]
    return aLen == bLen && a.regionMatches(aStarts[ai], b, bStarts[bi], aLen)
}

private fun collapseChangedRanges(changed: BooleanArray, starts: IntArray, count: Int): IntArray? {
    var out: IntArray? = null
    var size = 0
    var i = 0
    while (i < count) {
        if (!changed[i]) {
            i++
            continue
        }
        val from = starts[i]
        while (i < count && changed[i]) i++
        val to = starts[i]
        val buf = out ?: IntArray(8).also { out = it }
        if (size > 0 && from - buf[size - 1] <= 1) {
            buf[size - 1] = to
        } else {
            val target = if (size + 2 > buf.size) buf.copyOf(buf.size * 2).also { out = it } else buf
            target[size++] = from
            target[size++] = to
        }
    }
    return out?.copyOf(size)
}

/** Lightweight token-wise word diff for paired lines up to [SIDE_BY_SIDE_WORD_DIFF_MAX_LINE_LENGTH] chars. */
internal fun computeWordDiffRanges(old: String, new: String): Pair<IntArray?, IntArray?> {
    if (old == new) return null to null
    if (old.length > SIDE_BY_SIDE_WORD_DIFF_MAX_LINE_LENGTH || new.length > SIDE_BY_SIDE_WORD_DIFF_MAX_LINE_LENGTH) {
        return null to null
    }
    val oldStarts = tokenizeForWordDiff(old)
    val newStarts = tokenizeForWordDiff(new)
    val oldCount = oldStarts.size - 1
    val newCount = newStarts.size - 1

    var head = 0
    while (head < oldCount && head < newCount && tokensEqual(old, oldStarts, head, new, newStarts, head)) head++
    var tail = 0
    while (tail < oldCount - head && tail < newCount - head &&
        tokensEqual(old, oldStarts, oldCount - 1 - tail, new, newStarts, newCount - 1 - tail)
    ) {
        tail++
    }
    val oldMid = oldCount - head - tail
    val newMid = newCount - head - tail
    if (oldMid == 0 && newMid == 0) return null to null

    val oldChanged = BooleanArray(oldCount)
    val newChanged = BooleanArray(newCount)

    val cells = (oldMid + 1) * (newMid + 1)
    if (oldMid == 0 || newMid == 0 || cells > WORD_DIFF_LCS_CELL_CAP) {
        for (i in head until head + oldMid) oldChanged[i] = true
        for (j in head until head + newMid) newChanged[j] = true
    } else {
        val width = newMid + 1
        val dp = IntArray(cells)
        for (i in oldMid - 1 downTo 0) {
            for (j in newMid - 1 downTo 0) {
                dp[i * width + j] = if (tokensEqual(old, oldStarts, head + i, new, newStarts, head + j)) {
                    dp[(i + 1) * width + j + 1] + 1
                } else {
                    maxOf(dp[(i + 1) * width + j], dp[i * width + j + 1])
                }
            }
        }
        var i = 0
        var j = 0
        while (i < oldMid && j < newMid) {
            when {
                tokensEqual(old, oldStarts, head + i, new, newStarts, head + j) -> {
                    i++
                    j++
                }
                dp[(i + 1) * width + j] >= dp[i * width + j + 1] -> {
                    oldChanged[head + i] = true
                    i++
                }
                else -> {
                    newChanged[head + j] = true
                    j++
                }
            }
        }
        while (i < oldMid) {
            oldChanged[head + i] = true
            i++
        }
        while (j < newMid) {
            newChanged[head + j] = true
            j++
        }
    }

    return collapseChangedRanges(oldChanged, oldStarts, oldCount) to collapseChangedRanges(newChanged, newStarts, newCount)
}

/** Segmented Unified / Side-by-side switch shown in [DiffViewer] when width >= 840dp. */
@Composable
internal fun DiffViewModeToggle(
    mode: DiffViewMode,
    onModeChange: (DiffViewMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val outerShape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .clip(outerShape)
            .background(c.s2)
            .border(1.dp, c.line, outerShape)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DiffModeSegment(
            label = tr("Unified", "统一"),
            selected = mode == DiffViewMode.Unified,
            onClick = { onModeChange(DiffViewMode.Unified) },
        )
        DiffModeSegment(
            label = tr("Side by side", "并排"),
            selected = mode == DiffViewMode.SideBySide,
            onClick = { onModeChange(DiffViewMode.SideBySide) },
        )
    }
}

@Composable
private fun DiffModeSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(6.dp)
    Text(
        text = label,
        style = TrefoilType.meta.copy(
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        ),
        color = if (selected) c.text else c.muted,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) c.s3 else Color.Transparent)
            .handPointer()
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Diagonal hatch background for empty slots in side-by-side diff rows. */
internal fun Modifier.diffHatchPlaceholder(bgColor: Color, stripeColor: Color): Modifier = drawBehind {
    drawRect(bgColor)
    clipRect {
        val step = 8.dp.toPx().coerceAtLeast(6f)
        val stroke = 1.dp.toPx().coerceAtLeast(1f)
        val h = size.height
        val w = size.width
        var x = -h
        while (x < w + h) {
            drawLine(
                color = stripeColor,
                start = Offset(x, h),
                end = Offset(x + h, 0f),
                strokeWidth = stroke,
            )
            x += step
        }
    }
}

private val SideCodeSp = 12.sp
private val SideGutterSp = 11.sp
private val SideLineHeightSp = 18.sp
private val SideEdgePad = 8.dp
private val SideGutterGap = 6.dp
private class SideMonoStyleCache(
    val base: TextStyle,
    val code: TextStyle,
    val gutter: TextStyle,
)

@Volatile
private var sideMonoStyleCache: SideMonoStyleCache? = null

private fun resolveSideMonoStyles(): SideMonoStyleCache {
    val base = TrefoilType.mono
    val cached = sideMonoStyleCache
    if (cached != null && cached.base === base) return cached
    return SideMonoStyleCache(
        base = base,
        code = base.copy(fontWeight = FontWeight.Normal, fontSize = SideCodeSp, lineHeight = SideLineHeightSp),
        gutter = base.copy(fontWeight = FontWeight.Normal, fontSize = SideGutterSp, lineHeight = SideLineHeightSp, textAlign = TextAlign.End),
    ).also { sideMonoStyleCache = it }
}

private val SideCodeStyle: TextStyle get() = resolveSideMonoStyles().code
private val SideGutterStyle: TextStyle get() = resolveSideMonoStyles().gutter

@Composable
private fun rememberSideBySideWordRanges(
    left: DiffRow.Line?,
    right: DiffRow.Line?,
): Pair<IntArray?, IntArray?> {
    if (left == null || right == null) return EmptyWordRangePair
    if (left.kind != DiffLineKind.Del || right.kind != DiffLineKind.Add) return EmptyWordRangePair
    if (left.text.length > SIDE_BY_SIDE_WORD_DIFF_MAX_LINE_LENGTH || right.text.length > SIDE_BY_SIDE_WORD_DIFF_MAX_LINE_LENGTH) {
        return EmptyWordRangePair
    }
    if (left.wordRanges != null || right.wordRanges != null) {
        return remember(left, right) { left.wordRanges to right.wordRanges }
    }
    if (left.text.length * right.text.length <= SIDE_BY_SIDE_ASYNC_WORD_DIFF_PRODUCT) {
        return remember(left, right) { computeWordDiffRanges(left.text, right.text) }
    }
    val ranges by produceState(initialValue = EmptyWordRangePair, key1 = left, key2 = right) {
        value = withContext(Dispatchers.Default) { computeWordDiffRanges(left.text, right.text) }
    }
    return ranges
}

@Composable
internal fun SideBySideLineRow(
    left: DiffRow.Line?,
    right: DiffRow.Line?,
    wrap: Boolean,
    hScroll: DiffHorizontalScroll,
    numberWidth: Dp,
    addBg: Color,
    delBg: Color,
    addWord: Color,
    delWord: Color,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val wordPair = rememberSideBySideWordRanges(left, right)
    val hatchBg = c.s1.copy(alpha = if (c.isDark) 0.55f else 0.7f)
    val hatchStripe = c.line.copy(alpha = if (c.isDark) 0.5f else 0.65f)

    val density = LocalDensity.current
    val rowHeightModifier = if (wrap) {
        Modifier.height(IntrinsicSize.Min)
    } else {
        Modifier.height(with(density) { SideLineHeightSp.toDp() })
    }

    Row(modifier.fillMaxWidth().then(rowHeightModifier)) {
        SideBySideCell(
            line = left,
            lineNumber = left?.oldNumber,
            wordRanges = wordPair.first,
            bg = when (left?.kind) {
                DiffLineKind.Del -> delBg
                DiffLineKind.Add -> addBg
                else -> Color.Transparent
            },
            wordHighlight = delWord,
            hatchBg = hatchBg,
            hatchStripe = hatchStripe,
            wrap = wrap,
            hScroll = hScroll,
            numberWidth = numberWidth,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
        SideBySideCell(
            line = right,
            lineNumber = right?.newNumber,
            wordRanges = wordPair.second,
            bg = when (right?.kind) {
                DiffLineKind.Add -> addBg
                DiffLineKind.Del -> delBg
                else -> Color.Transparent
            },
            wordHighlight = addWord,
            hatchBg = hatchBg,
            hatchStripe = hatchStripe,
            wrap = wrap,
            hScroll = hScroll,
            numberWidth = numberWidth,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
    }
}

@Composable
private fun SideBySideCell(
    line: DiffRow.Line?,
    lineNumber: Int?,
    wordRanges: IntArray?,
    bg: Color,
    wordHighlight: Color,
    hatchBg: Color,
    hatchStripe: Color,
    wrap: Boolean,
    hScroll: DiffHorizontalScroll,
    numberWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    if (line == null) {
        Box(modifier.diffHatchPlaceholder(hatchBg, hatchStripe))
        return
    }
    val text = remember(line, wordRanges, wordHighlight) {
        buildDiffLineText(line.text, wordRanges, wordHighlight)
    }
    Row(
        modifier = modifier.background(bg).padding(start = SideEdgePad),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = lineNumber?.toString().orEmpty(),
            style = SideGutterStyle,
            color = c.muted,
            softWrap = false,
            maxLines = 1,
            modifier = Modifier.width(numberWidth),
        )
        Spacer(Modifier.width(SideGutterGap))
        if (wrap) {
            Text(
                text = text,
                style = SideCodeStyle,
                color = c.text,
                modifier = Modifier.weight(1f).padding(end = SideEdgePad),
            )
        } else {
            Box(Modifier.weight(1f).clipToBounds()) {
                Text(
                    text = text,
                    style = SideCodeStyle,
                    color = c.text,
                    softWrap = false,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier
                        .wrapContentWidth(Alignment.Start, unbounded = true)
                        .graphicsLayer { translationX = -hScroll.offset },
                )
            }
        }
    }
}
