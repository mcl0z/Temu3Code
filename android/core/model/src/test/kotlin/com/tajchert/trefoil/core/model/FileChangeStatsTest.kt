package com.tajchert.trefoil.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileChangeStatsTest {

    @Test
    fun rejectsFailedEditErrorOutputWithMarkdownBulletLines() {
        val errorOutput = """
            Created At: 2026-12-25T03:49:54-08:00
            Completed At: 2026-12-25T03:49:55-08:00
            Encountered error in step execution: no edits were applied; fix these and send all the edits again:
            - edit 8's Target is inside edit 7's Target (line 1858); make edit 8's change in edit 7's Replacement and remove edit 8
        """.trimIndent()
        assertTrue(toolTextIndicatesEditFailure(errorOutput))
        assertNull(parseUnifiedDiffLineCounts(errorOutput))
        assertNull(parseToolOutputLineCounts(errorOutput))

        val failedActivity = ToolActivity(
            id = "e1",
            title = "edit_file",
            kind = "file_change",
            status = "completed",
            fileName = "ConversationUi.kt",
            diffStr = errorOutput,
            output = errorOutput,
        )
        assertNull(computeFileChangeLineCounts(failedActivity))
    }

    @Test
    fun extractsAntigravityBatchEditOutputSummariesEvenWhenInputIsOmitted() {
        val batch8 = ToolActivity(
            id = "e2",
            title = "edit_file",
            kind = "file_change",
            status = "completed",
            fileName = "ConversationUi.kt",
            output = "Applied 8 edits (8 replacements) in /Users/mcl/Temu3Code/ConversationUi.kt (+86/-30 lines).",
        )
        val batch12 = ToolActivity(
            id = "e3",
            title = "edit_file",
            kind = "file_change",
            status = "completed",
            fileName = "ConversationUi.kt",
            output = "Applied 12 edits (13 replacements) in /Users/mcl/Temu3Code/ConversationUi.kt (+49/-16 lines).",
        )
        val pureDelete = ToolActivity(
            id = "e4",
            title = "edit_file",
            kind = "file_change",
            status = "completed",
            fileName = "ConversationUi.kt",
            output = "Made 1 replacement in /Users/mcl/Temu3Code/ConversationUi.kt starting at line 42 (+0/-3 lines).",
        )
        assertEquals(86 to 30, computeFileChangeLineCounts(batch8))
        assertEquals(49 to 16, computeFileChangeLineCounts(batch12))
        assertEquals(0 to 3, computeFileChangeLineCounts(pureDelete))
    }

    @Test
    fun computesNetLineDeltasFromBatchEditsJsonInputAndStripsUnchangedContext() {
        val inputJson = """
            {
              "Path": "/repo/App.kt",
              "Edits": [
                {
                  "Target": "fun a() {\n    val old = 1\n}",
                  "Replacement": "fun a() {\n    val next = 2\n    val extra = 3\n}"
                },
                {
                  "Target": "val keep = true\nval dropMe = false",
                  "Replacement": "val keep = true"
                }
              ]
            }
        """.trimIndent()
        val runningBatch = ToolActivity(
            id = "e5",
            title = "edit_file",
            kind = "file_change",
            status = "running",
            fileName = "App.kt",
            input = inputJson,
        )
        // Edit 1: +2 / -1 (unchanged `fun a() {` and `}` stripped); Edit 2: +0 / -1 (`val keep = true` stripped).
        assertEquals(2 to 2, computeFileChangeLineCounts(runningBatch))
    }

    @Test
    fun supportsUnifiedDiffApplyPatchWriteContentAndStructuredWireCounts() {
        assertEquals(2 to 1, parseUnifiedDiffLineCounts("--- a/A.kt\n+++ b/A.kt\n@@ -1 +1,2 @@\n-old\n+new1\n+new2"))
        assertEquals(2 to 1, parseUnifiedDiffLineCounts("+a\n+b\n-c"))
        assertEquals(
            2 to 1,
            parseUnifiedDiffLineCounts("*** Begin Patch\n*** Update File: A.kt\n@@\n context\n-old\n+new1\n+new2\n*** End Patch"),
        )
        assertFalse(toolTextIndicatesEditFailure("Applied 1 edit (+2/-1 lines)."))

        val writeInput = """{"Path":"/repo/NewFile.kt","Content":"package a\n\nclass NewFile\n"}"""
        assertEquals(3 to 0, parseToolInputLineCounts(writeInput))

        val checkpointBacked = ToolActivity(
            id = "e6",
            title = "File change",
            kind = "file_change",
            status = "completed",
            fileName = "Stripped.kt",
            detailsOmitted = true,
            additions = 14,
            deletions = 5,
        )
        assertEquals(14 to 5, computeFileChangeLineCounts(checkpointBacked))
    }
}
