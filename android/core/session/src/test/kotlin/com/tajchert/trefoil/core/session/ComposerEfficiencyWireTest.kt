package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.protocol.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerEfficiencyWireTest {
    @Test fun protocolMethodAndCommandConstantsMatchContracts() {
        assertEquals("projects.searchEntries", PROJECTS_SEARCH_ENTRIES_METHOD)
        assertEquals("queued-run.edit", QUEUED_RUN_EDIT_COMMAND_TYPE)
    }

    @Test fun searchProjectEntriesPayloadTrimsAndClampsInputs() {
        val payload = searchProjectEntriesPayload(cwd = "  /Volumes/KMNO4/trefoil  ", query = "  Main.kt  ", limit = 25)
        assertEquals("/Volumes/KMNO4/trefoil", payload.string("cwd"))
        assertEquals("Main.kt", payload.string("query"))
        assertEquals(25, payload["limit"]?.jsonPrimitive?.int)

        val defaultLimit = searchProjectEntriesPayload(cwd = "/repo", query = "")
        assertEquals(20, defaultLimit["limit"]?.jsonPrimitive?.int)

        val clampedHigh = searchProjectEntriesPayload(cwd = "/repo", query = "a".repeat(300), limit = 999)
        assertEquals(256, clampedHigh.string("query").length)
        assertEquals(200, clampedHigh["limit"]?.jsonPrimitive?.int)

        val clampedLow = searchProjectEntriesPayload(cwd = "/repo", query = "q", limit = 0)
        assertEquals(1, clampedLow["limit"]?.jsonPrimitive?.int)
    }

    @Test(expected = IllegalArgumentException::class)
    fun searchProjectEntriesPayloadRejectsBlankCwd() {
        searchProjectEntriesPayload(cwd = "   ", query = "foo")
    }

    @Test fun parseProjectEntriesResponseHandlesResultStructAndEdgeCases() {
        val raw = buildJsonObject {
            put("truncated", true)
            put("entries", buildJsonArray {
                add(buildJsonObject { put("path", "src/App.kt"); put("kind", "file"); put("ignored", false) })
                add(buildJsonObject { put("path", "src/ui"); put("kind", "directory") })
                add(buildJsonObject { put("path", "   "); put("kind", "file") })
                add(buildJsonObject { put("path", "README.md"); put("kind", "unknown") })
            })
        }

        val parsed = parseProjectEntriesResponse(raw)
        assertEquals(
            listOf(
                ProjectEntryMatch("src/App.kt", "file"),
                ProjectEntryMatch("src/ui", "directory"),
                ProjectEntryMatch("README.md", "file"),
            ),
            parsed,
        )
        assertFalse(parsed[0].isDirectory)
        assertTrue(parsed[1].isDirectory)
    }

    @Test fun parseProjectEntriesResponseHandlesDirectArrayAndMalformedInput() {
        val array = JsonArray(
            listOf(
                buildJsonObject { put("path", "docs"); put("kind", "directory") },
            ),
        )
        assertEquals(listOf(ProjectEntryMatch("docs", "directory")), parseProjectEntriesResponse(array))
        assertEquals(emptyList<ProjectEntryMatch>(), parseProjectEntriesResponse(JsonNull))
        assertEquals(emptyList<ProjectEntryMatch>(), parseProjectEntriesResponse(JsonPrimitive("bad")))
    }

    @Test fun editQueuedRunCommandUsesExactQueuedRunEditFields() {
        val cmd = editQueuedRunCommand(
            threadId = "thread-1",
            queuedRunId = "run-9",
            newText = "Updated follow-up prompt",
            commandId = "cmd-42",
        )
        assertEquals("queued-run.edit", cmd.string("type"))
        assertEquals("cmd-42", cmd.string("commandId"))
        assertEquals("thread-1", cmd.string("threadId"))
        assertEquals("run-9", cmd.string("runId"))
        assertEquals("Updated follow-up prompt", cmd.string("text"))
        assertFalse(cmd.containsKey("queuedRunId"))
        assertFalse(cmd.containsKey("messageId"))
        assertFalse(cmd.containsKey("attachments"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun editQueuedRunCommandRejectsBlankIds() {
        editQueuedRunCommand(threadId = "t1", queuedRunId = "", newText = "hi", commandId = "c1")
    }
}
