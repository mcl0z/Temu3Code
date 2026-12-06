package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.HostResourcesSnapshot
import com.tajchert.trefoil.ui.settings.AppLanguageMode
import org.junit.Assert.*
import org.junit.Test

class MarkdownTableExportTest {

    @Test
    fun gfmEscapesPipesAndNewlinesAndPreservesAlignments() {
        val table = MdNode.Table(
            header = listOf("Name", "Expr", "Count"),
            align = listOf(MdAlign.Start, MdAlign.Center, MdAlign.End),
            rows = listOf(
                listOf("alpha", "a | b", "12"),
                listOf("beta\nline2", "c\r\nd", ""),
            ),
        )
        val expected = """
            | Name | Expr | Count |
            | :--- | :---: | ---: |
            | alpha | a \| b | 12 |
            | beta<br>line2 | c<br>d |  |
        """.trimIndent()
        assertEquals(expected, formatMarkdownTableAsGfm(table))
    }

    @Test
    fun gfmHandlesRaggedColumnsAndEmptyTable() {
        val empty = MdNode.Table(emptyList(), emptyList(), emptyList())
        assertEquals("", formatMarkdownTableAsGfm(empty))

        val ragged = MdNode.Table(
            header = listOf("A", "B"),
            align = listOf(MdAlign.End),
            rows = listOf(
                listOf("1"),
                listOf("1", "2", "3"),
            ),
        )
        val expected = """
            | A | B |  |
            | ---: | :--- | :--- |
            | 1 |  |  |
            | 1 | 2 | 3 |
        """.trimIndent()
        assertEquals(expected, formatMarkdownTableAsGfm(ragged))
    }

    @Test
    fun alignedTextCalculatesCjkAndAsciiDisplayWidthAccurately() {
        assertEquals(4, displayCellWidth("中文"))
        assertEquals(6, displayCellWidth("中文ab"))
        assertEquals(8, displayCellWidth("状态，OK"))

        val table = MdNode.Table(
            header = listOf("项目", "Status", "耗时"),
            align = listOf(MdAlign.Start, MdAlign.Center, MdAlign.End),
            rows = listOf(
                listOf("构建", "OK", "12s"),
                listOf("Test", "失败", "120s"),
                listOf("", "待定", ""),
            ),
        )
        val output = formatMarkdownTableAsAlignedText(table)
        val lines = output.lines()
        assertEquals(5, lines.size)
        // Column widths: col0 = max(3, 4, 4, 4, 0) = 4, col1 = max(3, 6, 2, 4, 4) = 6, col2 = max(3, 4, 3, 4, 0) = 4
        assertEquals("项目  Status  耗时", lines[0])
        assertEquals("----  ------  ----", lines[1])
        assertEquals("构建    OK     12s", lines[2])
        assertEquals("Test   失败   120s", lines[3])
        assertEquals("       待定", lines[4])
    }

    @Test
    fun alignedTextHandlesRaggedRowsAndNewlines() {
        val table = MdNode.Table(
            header = listOf("Col1", "Col2"),
            align = listOf(MdAlign.Start, MdAlign.End),
            rows = listOf(
                listOf("a\nb"),
                listOf("x", "y", "z"),
            ),
        )
        val output = formatMarkdownTableAsAlignedText(table)
        val lines = output.lines()
        assertEquals(4, lines.size)
        assertEquals("Col1  Col2", lines[0])
        assertEquals("----  ----  ---", lines[1])
        assertEquals("a b", lines[2])
        assertEquals("x        y  z", lines[3])
    }

    @Test
    fun markdownCodeLanguageMatchingIsCaseInsensitive() {
        assertTrue(isMarkdownCodeLanguage("md"))
        assertTrue(isMarkdownCodeLanguage("Markdown"))
        assertTrue(isMarkdownCodeLanguage("GFM"))
        assertTrue(isMarkdownCodeLanguage("  md title=README.md"))
        assertFalse(isMarkdownCodeLanguage("kotlin"))
        assertFalse(isMarkdownCodeLanguage("mermaid"))
        assertFalse(isMarkdownCodeLanguage(""))
        assertFalse(isMarkdownCodeLanguage(null))
    }

    @Test
    fun hostResourceBytesPromotesRoundingCarryAndFormatsSummary() {
        // 1023.96 MB should round and promote cleanly to 1 GB instead of "1024.0 MB".
        val nearOneGb = (1023.96 * 1024.0 * 1024.0).toLong()
        assertEquals("1" to "GB", formatHostResourceBytes(nearOneGb))
        assertEquals("32" to "GB", formatHostResourceBytes(32L * 1024 * 1024 * 1024))
        assertEquals("512" to "B", formatHostResourceBytes(512L))

        val prev = appLanguageOverride
        try {
            val snap = HostResourcesSnapshot(
                sampledAt = "1700000000000",
                cpuUtilization = 0.184,
                cpuCount = 12,
                availableMemoryBytes = (14.2 * 1024 * 1024 * 1024).toLong(),
                totalMemoryBytes = 32L * 1024 * 1024 * 1024,
            )
            appLanguageOverride = AppLanguageMode.Chinese
            assertEquals("CPU 18% (12 核) · 可用内存 14.2 / 32 GB", formatHostResourcesSummary(snap))

            appLanguageOverride = AppLanguageMode.English
            assertEquals("CPU 18% (12 cores) · Free RAM 14.2 / 32 GB", formatHostResourcesSummary(snap))

            assertNull(formatHostResourcesSummary(HostResourcesSnapshot(null, null, null, null, null)))
        } finally {
            appLanguageOverride = prev
        }
    }
}
