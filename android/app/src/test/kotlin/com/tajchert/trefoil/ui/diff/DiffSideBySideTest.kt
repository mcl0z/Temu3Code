package com.tajchert.trefoil.ui.diff

import com.tajchert.trefoil.core.model.DiffChange
import com.tajchert.trefoil.core.model.DiffDocument
import com.tajchert.trefoil.core.model.DiffFile
import com.tajchert.trefoil.core.model.DiffLineKind
import com.tajchert.trefoil.core.model.DiffRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffSideBySideTest {
    private fun docOf(vararg lines: Pair<DiffLineKind, String>): DiffDocument {
        val rows = ArrayList<DiffRow>(lines.size + 2)
        var id = 0L
        rows += DiffRow.FileHeader(id++, 0)
        rows += DiffRow.Hunk(id++, 0, "@@ -1 +1 @@")
        var oldNo = 1
        var newNo = 1
        for ((kind, text) in lines) {
            rows += when (kind) {
                DiffLineKind.Context -> DiffRow.Line(id++, 0, kind, oldNo++, newNo++, text)
                DiffLineKind.Del -> DiffRow.Line(id++, 0, kind, oldNo++, null, text)
                DiffLineKind.Add -> DiffRow.Line(id++, 0, kind, null, newNo++, text)
            }
        }
        val file = DiffFile(
            index = 0,
            path = "Sample.kt",
            change = DiffChange.Modified,
            additions = lines.count { it.first == DiffLineKind.Add },
            deletions = lines.count { it.first == DiffLineKind.Del },
            firstRowIndex = 0,
            endRowIndex = rows.size,
            lineCount = lines.size,
        )
        return DiffDocument(listOf(file), rows)
    }

    @Test fun pairsEqualLengthDelAndAddRunsSideBySide() {
        val doc = docOf(
            DiffLineKind.Context to "fun a() {",
            DiffLineKind.Del to "  val x = 1",
            DiffLineKind.Del to "  val y = 2",
            DiffLineKind.Add to "  val x = 10",
            DiffLineKind.Add to "  val y = 20",
            DiffLineKind.Context to "}",
        )
        val sbs = buildSideBySideDiffRows(doc)
        // FileHeader, Hunk, Context, Pair(del1, add1), Pair(del2, add2), Context -> 6 rows
        assertEquals(6, sbs.size)
        assertEquals(SideBySideItemKind.FileHeader, sbs.kind(0))
        assertEquals(SideBySideItemKind.Hunk, sbs.kind(1))
        assertEquals("fun a() {", sbs.leftLine(2)?.text)
        assertEquals("fun a() {", sbs.rightLine(2)?.text)
        assertEquals("  val x = 1", sbs.leftLine(3)?.text)
        assertEquals("  val x = 10", sbs.rightLine(3)?.text)
        assertEquals("  val y = 2", sbs.leftLine(4)?.text)
        assertEquals("  val y = 20", sbs.rightLine(4)?.text)
        assertEquals("}", sbs.leftLine(5)?.text)
        assertEquals("}", sbs.rightLine(5)?.text)
    }

    @Test fun unequalDelAndAddRunsEmitEmptyHatchPlaceholders() {
        val moreDel = docOf(
            DiffLineKind.Del to "old 1",
            DiffLineKind.Del to "old 2",
            DiffLineKind.Del to "old 3",
            DiffLineKind.Add to "new 1",
        )
        val sbsDel = buildSideBySideDiffRows(moreDel)
        assertEquals(5, sbsDel.size)
        assertEquals("old 1", sbsDel.leftLine(2)?.text)
        assertEquals("new 1", sbsDel.rightLine(2)?.text)
        assertEquals("old 2", sbsDel.leftLine(3)?.text)
        assertNull(sbsDel.rightLine(3))
        assertEquals(SIDE_ROW_EMPTY, sbsDel.rightCodes[3])
        assertEquals("old 3", sbsDel.leftLine(4)?.text)
        assertNull(sbsDel.rightLine(4))

        val moreAdd = docOf(
            DiffLineKind.Del to "old 1",
            DiffLineKind.Add to "new 1",
            DiffLineKind.Add to "new 2",
            DiffLineKind.Add to "new 3",
        )
        val sbsAdd = buildSideBySideDiffRows(moreAdd)
        assertEquals(5, sbsAdd.size)
        assertEquals("old 1", sbsAdd.leftLine(2)?.text)
        assertEquals("new 1", sbsAdd.rightLine(2)?.text)
        assertNull(sbsAdd.leftLine(3))
        assertEquals(SIDE_ROW_EMPTY, sbsAdd.leftCodes[3])
        assertEquals("new 2", sbsAdd.rightLine(3)?.text)
        assertNull(sbsAdd.leftLine(4))
        assertEquals("new 3", sbsAdd.rightLine(4)?.text)
    }

    @Test fun pureAddPureDelAndAddFollowedByDelStaySeparated() {
        val doc = docOf(
            DiffLineKind.Add to "added first",
            DiffLineKind.Del to "deleted second",
        )
        val sbs = buildSideBySideDiffRows(doc)
        // Add run flushed before new Del run starts
        assertEquals(4, sbs.size)
        assertNull(sbs.leftLine(2))
        assertEquals("added first", sbs.rightLine(2)?.text)
        assertEquals("deleted second", sbs.leftLine(3)?.text)
        assertNull(sbs.rightLine(3))
    }

    @Test fun collapsedFilesKeepFullSpanHeaderAndCollapsedRowWithUniqueKeys() {
        val doc = docOf(
            DiffLineKind.Del to "a",
            DiffLineKind.Add to "b",
            DiffLineKind.Add to "c",
        )
        val collapsed = buildSideBySideDiffRows(doc) { it == 0 }
        assertEquals(2, collapsed.size)
        assertEquals(SideBySideItemKind.FileHeader, collapsed.kind(0))
        assertEquals(SideBySideItemKind.Collapsed, collapsed.kind(1))
        assertEquals(0, collapsed.collapsedFileIndex(1))
        assertTrue(collapsed.isFullSpan(1))

        val expanded = buildSideBySideDiffRows(doc) { false }
        val keys = (0 until expanded.size).map { expanded.key(it) }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test fun wordDiffHighlightsOnlyPairedLinesAtMost400Chars() {
        val del = DiffRow.Line(1L, 0, DiffLineKind.Del, 10, null, "val active = thread.oldId")
        val add = DiffRow.Line(2L, 0, DiffLineKind.Add, null, 10, "val active = thread.newId")
        val (leftRanges, rightRanges) = resolveSideBySideWordRanges(del, add)
        assertNotNull(leftRanges)
        assertNotNull(rightRanges)
        assertEquals("oldId", del.text.substring(leftRanges!![0], leftRanges[1]))
        assertEquals("newId", add.text.substring(rightRanges!![0], rightRanges[1]))

        // Unpaired lines never get word-level highlights.
        assertEquals(null to null, resolveSideBySideWordRanges(del, null))
        assertEquals(null to null, resolveSideBySideWordRanges(null, add))

        // Context lines never get word-level highlights.
        val ctx = DiffRow.Line(3L, 0, DiffLineKind.Context, 11, 11, "same")
        assertEquals(null to null, resolveSideBySideWordRanges(ctx, ctx))

        // Exact 400-char boundary still computes word diff.
        val prefix395 = "a".repeat(395)
        val del400 = DiffRow.Line(4L, 0, DiffLineKind.Del, 12, null, prefix395 + "12345")
        val add400 = DiffRow.Line(5L, 0, DiffLineKind.Add, null, 12, prefix395 + "67890")
        assertEquals(400, del400.text.length)
        val (r400L, r400R) = resolveSideBySideWordRanges(del400, add400)
        assertNotNull(r400L)
        assertNotNull(r400R)

        // > 400 chars skips word-level diff even if precomputed wordRanges were present.
        val del401 = DiffRow.Line(6L, 0, DiffLineKind.Del, 13, null, "x".repeat(401), wordRanges = intArrayOf(0, 5))
        val add401 = DiffRow.Line(7L, 0, DiffLineKind.Add, null, 13, "y".repeat(401), wordRanges = intArrayOf(0, 5))
        assertEquals(null to null, resolveSideBySideWordRanges(del401, add401))
    }

    @Test fun largeDiffSideBySidePairingRunsWithinBudget() {
        val totalLines = 40_000
        val rows = ArrayList<DiffRow>(totalLines + 2)
        var id = 0L
        rows += DiffRow.FileHeader(id++, 0)
        rows += DiffRow.Hunk(id++, 0, "@@ -1,20000 +1,20000 @@")
        for (i in 0 until totalLines / 4) {
            rows += DiffRow.Line(id++, 0, DiffLineKind.Context, i * 2 + 1, i * 2 + 1, "ctx $i")
            rows += DiffRow.Line(id++, 0, DiffLineKind.Del, i * 2 + 2, null, "del $i")
            rows += DiffRow.Line(id++, 0, DiffLineKind.Add, null, i * 2 + 2, "add $i")
            rows += DiffRow.Line(id++, 0, DiffLineKind.Add, null, i * 2 + 3, "add2 $i")
        }
        val file = DiffFile(0, "Big.kt", change = DiffChange.Modified, additions = 20_000, deletions = 10_000, firstRowIndex = 0, endRowIndex = rows.size, lineCount = totalLines)
        val doc = DiffDocument(listOf(file), rows)

        val startNs = System.nanoTime()
        val sbs = buildSideBySideDiffRows(doc)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
        assertEquals(2 + (totalLines / 4) * 3, sbs.size)
        assertFalse("expected fast pairing, took ${elapsedMs}ms", elapsedMs > 2_000)
    }

    @Test fun indexOfRowRejectsNegativeSentinelValues() {
        val doc = docOf(
            DiffLineKind.Del to "old 1",
            DiffLineKind.Del to "old 2",
            DiffLineKind.Add to "new 1",
        )
        val sbs = buildSideBySideDiffRows(doc)
        assertEquals(-1, sbs.indexOfRow(SIDE_ROW_EMPTY))
        assertEquals(-1, sbs.indexOfRow(SIDE_ROW_FULL_SPAN))
        assertEquals(-1, sbs.indexOfRow(-10))
        assertEquals(0, sbs.indexOfRow(0))
    }

    @Test fun diffItemIndexOfFileHandlesMultiFileCollapseAndBannerInSideBySideMode() {
        val rows = mutableListOf<DiffRow>()
        var id = 0L

        // File 0: Header + Hunk + 2 Del + 2 Add (Unified: 6 rows; SideBySide: 4 rows)
        val f0Start = rows.size
        rows += DiffRow.FileHeader(id++, 0)
        rows += DiffRow.Hunk(id++, 0, "@@ -1,2 +1,2 @@")
        rows += DiffRow.Line(id++, 0, DiffLineKind.Del, 1, null, "a1")
        rows += DiffRow.Line(id++, 0, DiffLineKind.Del, 2, null, "a2")
        rows += DiffRow.Line(id++, 0, DiffLineKind.Add, null, 1, "b1")
        rows += DiffRow.Line(id++, 0, DiffLineKind.Add, null, 2, "b2")
        val f0 = DiffFile(0, "Alpha.kt", change = DiffChange.Modified, additions = 2, deletions = 2, firstRowIndex = f0Start, endRowIndex = rows.size, lineCount = 4)

        // File 1: Header + Hunk + 3 Del + 1 Add (Unified: 6 rows; SideBySide: 5 rows)
        val f1Start = rows.size
        rows += DiffRow.FileHeader(id++, 1)
        rows += DiffRow.Hunk(id++, 1, "@@ -1,3 +1,1 @@")
        rows += DiffRow.Line(id++, 1, DiffLineKind.Del, 1, null, "c1")
        rows += DiffRow.Line(id++, 1, DiffLineKind.Del, 2, null, "c2")
        rows += DiffRow.Line(id++, 1, DiffLineKind.Del, 3, null, "c3")
        rows += DiffRow.Line(id++, 1, DiffLineKind.Add, null, 1, "d1")
        val f1 = DiffFile(1, "Beta.kt", change = DiffChange.Modified, additions = 1, deletions = 3, firstRowIndex = f1Start, endRowIndex = rows.size, lineCount = 4)

        // File 2: Header + Hunk + 1 Context (Unified: 3 rows; SideBySide: 3 rows)
        val f2Start = rows.size
        rows += DiffRow.FileHeader(id++, 2)
        rows += DiffRow.Hunk(id++, 2, "@@ -1 +1 @@")
        rows += DiffRow.Line(id++, 2, DiffLineKind.Context, 1, 1, "e1")
        val f2 = DiffFile(2, "Gamma.kt", change = DiffChange.Modified, additions = 0, deletions = 0, firstRowIndex = f2Start, endRowIndex = rows.size, lineCount = 1)

        // Without banner, all expanded:
        val plainDoc = DiffDocument(listOf(f0, f1, f2), rows)
        val expandedSbs = buildSideBySideDiffRows(plainDoc) { false }
        assertEquals(0, diffItemIndexOfFile(plainDoc, 0, expandedSbs))
        assertEquals(4, diffItemIndexOfFile(plainDoc, 1, expandedSbs))
        assertEquals(9, diffItemIndexOfFile(plainDoc, 2, expandedSbs))
        // Unified would put file 1 at 6 and file 2 at 12; side-by-side is tighter because paired runs share rows.
        assertEquals(6, diffItemIndexOfFile(plainDoc, 1) { false })
        assertEquals(12, diffItemIndexOfFile(plainDoc, 2) { false })
        assertNull(diffItemIndexOfFile(plainDoc, 99, expandedSbs))

        // With banner (truncated = true) and File 0 collapsed (FileHeader + Collapsed = 2 rows):
        val bannerDoc = plainDoc.copy(truncated = true)
        val collapsedSbs = buildSideBySideDiffRows(bannerDoc) { it == 0 }
        assertEquals(1, diffItemIndexOfFile(bannerDoc, 0, collapsedSbs)) // banner at 0
        assertEquals(3, diffItemIndexOfFile(bannerDoc, 1, collapsedSbs)) // 1 banner + 2 rows for collapsed f0
        assertEquals(8, diffItemIndexOfFile(bannerDoc, 2, collapsedSbs)) // 3 + 5 rows for expanded f1
    }
}
