package com.tajchert.trefoil.ui

/**
 * Pure formatting helpers for exporting a parsed [MdNode.Table] as standard GFM pipe syntax
 * or as a CJK-aware monospace-aligned plain-text table.
 */
internal fun formatMarkdownTableAsGfm(table: MdNode.Table): String {
    val cols = tableColumnCount(table)
    if (cols == 0) return ""
    val headerRow = (0 until cols).joinToString(" | ", prefix = "| ", postfix = " |") { col ->
        escapeGfmCell(table.header.getOrElse(col) { "" })
    }
    val separatorRow = (0 until cols).joinToString(" | ", prefix = "| ", postfix = " |") { col ->
        when (table.align.getOrElse(col) { MdAlign.Start }) {
            MdAlign.Start -> ":---"
            MdAlign.Center -> ":---:"
            MdAlign.End -> "---:"
        }
    }
    val lines = ArrayList<String>(table.rows.size + 2)
    lines += headerRow
    lines += separatorRow
    for (row in table.rows) {
        lines += (0 until cols).joinToString(" | ", prefix = "| ", postfix = " |") { col ->
            escapeGfmCell(row.getOrElse(col) { "" })
        }
    }
    return lines.joinToString("\n")
}

internal fun formatMarkdownTableAsAlignedText(table: MdNode.Table): String {
    val cols = tableColumnCount(table)
    if (cols == 0) return ""

    val normalizedHeader = List(cols) { col -> normalizePlainCell(table.header.getOrElse(col) { "" }) }
    val normalizedRows = table.rows.map { row ->
        List(cols) { col -> normalizePlainCell(row.getOrElse(col) { "" }) }
    }

    val widths = IntArray(cols) { col ->
        var maxWidth = maxOf(3, displayCellWidth(normalizedHeader[col]))
        for (row in normalizedRows) {
            val w = displayCellWidth(row[col])
            if (w > maxWidth) maxWidth = w
        }
        maxWidth
    }

    fun formatRow(cells: List<String>): String = buildString {
        for (col in 0 until cols) {
            if (col > 0) append("  ")
            val align = table.align.getOrElse(col) { MdAlign.Start }
            append(padCellToWidth(cells[col], widths[col], align))
        }
    }.trimEnd()

    val lines = ArrayList<String>(normalizedRows.size + 2)
    lines += formatRow(normalizedHeader)
    lines += (0 until cols).joinToString("  ") { col -> "-".repeat(widths[col]) }
    for (row in normalizedRows) {
        lines += formatRow(row)
    }
    return lines.joinToString("\n")
}

private fun tableColumnCount(table: MdNode.Table): Int = maxOf(
    table.header.size,
    table.align.size,
    table.rows.maxOfOrNull { it.size } ?: 0,
)

private fun escapeGfmCell(raw: String): String = raw
    .replace("\r\n", "\n")
    .replace("\r", "\n")
    .trim()
    .replace("\n", "<br>")
    .replace("|", "\\|")

private fun normalizePlainCell(raw: String): String = raw
    .replace("\r\n", "\n")
    .replace("\r", "\n")
    .replace("\n", " ")
    .trim()

private fun padCellToWidth(text: String, targetWidth: Int, align: MdAlign): String {
    val pad = (targetWidth - displayCellWidth(text)).coerceAtLeast(0)
    if (pad == 0) return text
    return when (align) {
        MdAlign.Start -> text + " ".repeat(pad)
        MdAlign.End -> " ".repeat(pad) + text
        MdAlign.Center -> {
            val left = pad / 2
            val right = pad - left
            " ".repeat(left) + text + " ".repeat(right)
        }
    }
}

/** Terminal/monospace display width: CJK & fullwidth characters count as 2, combining marks as 0, others as 1. */
internal fun displayCellWidth(text: String): Int {
    var width = 0
    var i = 0
    while (i < text.length) {
        val cp = Character.codePointAt(text, i)
        width += codePointDisplayWidth(cp)
        i += Character.charCount(cp)
    }
    return width
}

private fun codePointDisplayWidth(cp: Int): Int {
    if (cp == 0) return 0
    val type = Character.getType(cp)
    if (type == Character.NON_SPACING_MARK.toInt() ||
        type == Character.ENCLOSING_MARK.toInt() ||
        type == Character.FORMAT.toInt()
    ) {
        return 0
    }
    return if (isEastAsianWide(cp)) 2 else 1
}

private fun isEastAsianWide(cp: Int): Boolean = when {
    cp in 0x1100..0x115F -> true
    cp in 0x2329..0x232A -> true
    cp in 0x2E80..0x303E -> true
    cp in 0x3040..0xA4CF -> true
    cp in 0xAC00..0xD7A3 -> true
    cp in 0xF900..0xFAFF -> true
    cp in 0xFE10..0xFE19 -> true
    cp in 0xFE30..0xFE6F -> true
    cp in 0xFF00..0xFF60 -> true
    cp in 0xFFE0..0xFFE6 -> true
    cp in 0x1F300..0x1FAFF -> true
    cp in 0x20000..0x3FFFD -> true
    else -> false
}
