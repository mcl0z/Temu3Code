package com.tajchert.trefoil.ui.diff

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

/**
 * Longest line the viewer lays out. A minified bundle can put megabytes on one line; laying that out would exceed
 * Compose's layout constraints, so the rest is replaced by an ellipsis.
 */
internal const val DIFF_MAX_RENDER_CHARS = 2_000
internal const val DIFF_TAB_WIDTH = 4

/**
 * Builds the text of one diff line: tabs become spaces (the mono font draws a tab as a box), the line is cut at
 * [DIFF_MAX_RENDER_CHARS], and [wordRanges] (flat start/end-exclusive pairs into [text]) get a [highlight] background.
 * Called once per row (remembered by the row), never per frame. Never log the result: it is file content.
 */
internal fun buildDiffLineText(text: String, wordRanges: IntArray?, highlight: Color): AnnotatedString {
    val scanEnd = minOf(text.length, DIFF_MAX_RENDER_CHARS)
    var hasTab = false
    for (i in 0 until scanEnd) {
        if (text[i] == '\t') {
            hasTab = true
            break
        }
    }
    val display: String
    val limit: Int
    val ranges: IntArray?
    if (!hasTab) {
        val clipped = text.length > DIFF_MAX_RENDER_CHARS
        limit = if (clipped) DIFF_MAX_RENDER_CHARS else text.length
        display = if (clipped) text.substring(0, limit) + "…" else text
        ranges = wordRanges
    } else {
        val expanded = StringBuilder(minOf(scanEnd + 8, DIFF_MAX_RENDER_CHARS))
        // map[i] is where original index i lands in the expanded prefix; map[rawLimit] is its end.
        // Strictly bounded to <= DIFF_MAX_RENDER_CHARS + 1 so multi-MB minified lines never allocate huge arrays.
        val map = IntArray(scanEnd + 1)
        var i = 0
        var clipped = false
        while (i < scanEnd) {
            map[i] = expanded.length
            if (expanded.length >= DIFF_MAX_RENDER_CHARS) {
                clipped = true
                break
            }
            val ch = text[i]
            if (ch == '\t') {
                val remaining = DIFF_MAX_RENDER_CHARS - expanded.length
                val count = minOf(DIFF_TAB_WIDTH, remaining)
                repeat(count) { expanded.append(' ') }
                if (remaining < DIFF_TAB_WIDTH) clipped = true
            } else {
                expanded.append(ch)
            }
            i++
        }
        val rawLimit = i
        if (!clipped && text.length > rawLimit) clipped = true
        map[rawLimit] = expanded.length
        limit = expanded.length
        display = if (clipped) "$expanded…" else expanded.toString()
        ranges = if (wordRanges != null) {
            IntArray(wordRanges.size) { idx ->
                val raw = wordRanges[idx]
                when {
                    raw <= 0 -> 0
                    raw >= rawLimit -> limit
                    else -> map[raw]
                }
            }
        } else {
            null
        }
    }
    if (ranges == null || ranges.size < 2) return AnnotatedString(display)
    return buildAnnotatedString {
        append(display)
        var i = 0
        while (i + 1 < ranges.size) {
            val start = ranges[i].coerceIn(0, limit)
            val end = ranges[i + 1].coerceIn(0, limit)
            if (end > start) addStyle(SpanStyle(background = highlight), start, end)
            i += 2
        }
    }
}
