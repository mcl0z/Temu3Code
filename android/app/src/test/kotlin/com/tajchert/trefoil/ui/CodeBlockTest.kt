package com.tajchert.trefoil.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CodeBlockTest {
    @Before fun setUp() {
        CodeHighlightCache.clearForTest()
        ActiveMermaidSlot.clearForTest()
    }

    @After fun tearDown() {
        CodeHighlightCache.clearForTest()
        ActiveMermaidSlot.clearForTest()
    }

    // ---------- 折叠行数计算 ----------

    @Test fun collapsePlanHandlesEmptyShortAndBoundaryLines() {
        val empty = computeCodeCollapsePlan("")
        assertEquals(0, empty.totalLines)
        assertFalse(empty.collapsible)
        assertEquals(0, empty.hiddenLines)
        assertEquals("", empty.previewText)

        val single = computeCodeCollapsePlan("val x = 1")
        assertEquals(1, single.totalLines)
        assertFalse(single.collapsible)
        assertEquals(0, single.hiddenLines)

        val exact18 = (1..18).joinToString("\n") { "line $it" }
        val plan18 = computeCodeCollapsePlan(exact18)
        assertEquals(18, plan18.totalLines)
        assertFalse(plan18.collapsible)
        assertEquals(18, plan18.visibleLines)
        assertEquals(0, plan18.hiddenLines)
        assertEquals(exact18, plan18.previewText)
    }

    @Test fun collapsePlanSlicesFirstEighteenLinesOnlyWhenOverThreshold() {
        val lines19 = (1..19).joinToString("\n") { "line $it" }
        val plan19 = computeCodeCollapsePlan(lines19)
        assertEquals(19, plan19.totalLines)
        assertTrue(plan19.collapsible)
        assertEquals(18, plan19.visibleLines)
        assertEquals(1, plan19.hiddenLines)
        assertEquals(18, countCodeLines(plan19.previewText))
        assertTrue(plan19.previewText.endsWith("line 18"))
        assertFalse(plan19.previewText.contains("line 19"))

        val lines86 = (1..86).joinToString("\n") { "val v$it = $it" }
        val plan86 = computeCodeCollapsePlan(lines86)
        assertEquals(86, plan86.totalLines)
        assertTrue(plan86.collapsible)
        assertEquals(18, plan86.visibleLines)
        assertEquals(68, plan86.hiddenLines)
        assertEquals(18, countCodeLines(plan86.previewText))
        assertTrue(plan86.previewText.endsWith("val v18 = 18"))
        assertFalse(plan86.previewText.contains("val v19"))
    }

    // ---------- 围栏闭合判定 ----------

    @Test fun codeFenceClosedDetectionMatchesStreamingAndClosedBlocks() {
        val closedMd = "Intro\n\n```kotlin\nval x = 1\n```"
        assertFalse(hasUnclosedCodeFence(closedMd))
        val closedNodes = parseMarkdown(closedMd)
        val closedCode = closedNodes.filterIsInstance<MdNode.Code>().single()
        assertTrue(closedCode.closed)
        assertTrue(shouldHighlightCodeBlock(streaming = true, closed = closedCode.closed))

        val unclosedMd = "Intro\n\n```kotlin\nval x = 1\nval y = 2"
        assertTrue(hasUnclosedCodeFence(unclosedMd))
        val unclosedNodes = parseMarkdown(unclosedMd)
        val unclosedCode = unclosedNodes.filterIsInstance<MdNode.Code>().single()
        assertFalse(unclosedCode.closed)
        assertFalse(shouldHighlightCodeBlock(streaming = true, closed = unclosedCode.closed))
        // Once streaming completes, even an unclosed fence can be highlighted.
        assertTrue(shouldHighlightCodeBlock(streaming = false, closed = unclosedCode.closed))
    }

    @Test fun codeFenceRespectsTildesFenceLengthsAndMultipleBlocks() {
        val nestedTicks = "````markdown\n```kotlin\nval a = 1\n```\n"
        assertTrue(hasUnclosedCodeFence(nestedTicks))
        assertFalse((parseMarkdown(nestedTicks).single() as MdNode.Code).closed)

        val closedLongTicks = "$nestedTicks````"
        assertFalse(hasUnclosedCodeFence(closedLongTicks))
        assertTrue((parseMarkdown(closedLongTicks).single() as MdNode.Code).closed)

        val tildeUnclosed = "~~~python\nprint(1)"
        assertTrue(hasUnclosedCodeFence(tildeUnclosed))
        val tildeClosed = "~~~python\nprint(1)\n~~~"
        assertFalse(hasUnclosedCodeFence(tildeClosed))

        val mixedTwoBlocks = "```kt\nval a = 1\n```\n\n```kt\nval b = 2"
        assertTrue(hasUnclosedCodeFence(mixedTwoBlocks))
        val codes = parseMarkdown(mixedTwoBlocks).filterIsInstance<MdNode.Code>()
        assertEquals(2, codes.size)
        assertTrue(codes[0].closed)
        assertFalse(codes[1].closed)
    }

    // ---------- 语言与文件名解析 / 高亮缓存 ----------

    @Test fun fenceMetaInfersLanguageAndOptionalFileName() {
        val spaceFile = parseCodeFenceMeta("kotlin ThreadSettings.kt", "val x = 1")
        assertEquals("kotlin", spaceFile.language)
        assertEquals("ThreadSettings.kt", spaceFile.fileName)

        val colonFile = parseCodeFenceMeta("kotlin:core/session/ThreadSettings.kt", "val x = 1")
        assertEquals("kotlin", colonFile.language)
        assertEquals("core/session/ThreadSettings.kt", colonFile.fileName)

        val titleAttr = parseCodeFenceMeta("""ts title="src/app.ts"""", "export const x = 1")
        assertEquals("ts", titleAttr.language)
        assertEquals("src/app.ts", titleAttr.fileName)

        val commentFile = parseCodeFenceMeta("kotlin", "// MainActivity.kt\nclass MainActivity")
        assertEquals("kotlin", commentFile.language)
        assertEquals("MainActivity.kt", commentFile.fileName)

        val plainComment = parseCodeFenceMeta("kotlin", "// This is a normal sentence\nval x = 1")
        assertEquals("kotlin", plainComment.language)
        assertNull(plainComment.fileName)
    }

    @Test fun highlightCacheKeysByCodeLanguageAndTheme() {
        val code = "val answer = 42 // comment"
        val dark1 = CodeHighlightCache.getOrCompute(code, "kotlin", TrefoilDark)
        val dark2 = CodeHighlightCache.getOrCompute(code, "KOTLIN", TrefoilDark)
        assertSame(dark1, dark2)
        assertTrue(dark1.spanStyles.isNotEmpty())

        val light = CodeHighlightCache.getOrCompute(code, "kotlin", TrefoilLight)
        assertNotSame(dark1, light)
        assertNotNull(CodeHighlightCache.get(code, "kotlin", isDark = false))
    }

    // ---------- Mermaid 语言判定、单实例槽与模板安全 ----------

    @Test fun mermaidHelpersAndSingleActiveSlotEnforceOneRendererAtATime() {
        assertTrue(isMermaidLanguage("mermaid"))
        assertTrue(isMermaidLanguage("MERMAID"))
        assertTrue(isMermaidLanguage("mermaid:diagram"))
        assertFalse(isMermaidLanguage("kotlin"))
        assertFalse(isMermaidLanguage(""))

        val summary = summarizeMermaid("%% comment\nflowchart LR\n  A --> B\n  B --> C")
        assertEquals("flowchart", summary.diagramType)
        assertEquals(4, summary.lineCount)

        assertFalse(ActiveMermaidSlot.isActive("card-1"))
        ActiveMermaidSlot.activate("card-1")
        assertTrue(ActiveMermaidSlot.isActive("card-1"))
        assertFalse(ActiveMermaidSlot.isActive("card-2"))

        // Activating a second card evicts the first one immediately.
        ActiveMermaidSlot.activate("card-2")
        assertFalse(ActiveMermaidSlot.isActive("card-1"))
        assertTrue(ActiveMermaidSlot.isActive("card-2"))

        ActiveMermaidSlot.deactivate("card-1")
        assertTrue(ActiveMermaidSlot.isActive("card-2"))
        ActiveMermaidSlot.deactivate("card-2")
        assertFalse(ActiveMermaidSlot.isActive("card-2"))
    }

    @Test fun mermaidHtmlEscapesScriptBreakoutAndFollowsTheme() {
        val malicious = "graph TD\n  A[\"</script><img onerror=alert(1)>\"] --> B"
        val darkHtml = buildMermaidHtml(malicious, dark = true, colors = TrefoilDark, scriptSrc = "/mermaid.min.js")
        assertFalse(darkHtml.contains("</script><img"))
        assertTrue(darkHtml.contains("\\u003c/script\\u003e"))
        assertTrue(darkHtml.contains("securityLevel: 'strict'"))
        assertTrue(darkHtml.contains("color-scheme: dark"))
        assertTrue(darkHtml.contains("""<script src="/mermaid.min.js"></script>"""))

        val lightHtml = buildMermaidHtml("pie\n  \"A\" : 50", dark = false, colors = TrefoilLight, scriptSrc = "mermaid.min.js")
        assertTrue(lightHtml.contains("color-scheme: light"))
        assertTrue(lightHtml.contains("""<script src="mermaid.min.js"></script>"""))
    }
}
