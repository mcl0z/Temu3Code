package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.protocol.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadManagementExtrasWireTest {

    @Test
    fun regenerateTitleCommandBuildsMetadataUpdatePayload() {
        val cmd = regenerateTitleCommand(threadId = "thread-1", commandId = "cmd-1")
        assertEquals("thread.metadata.update", cmd.string("type"))
        assertEquals("thread-1", cmd.string("threadId"))
        assertEquals("cmd-1", cmd.string("commandId"))
        assertEquals(true, cmd["regenerateTitle"]?.jsonPrimitive?.booleanOrNull)
        assertFalse(cmd.containsKey("title"))
    }

    @Test
    fun archiveUnarchiveAndDeleteCommandsMatchV2Contracts() {
        val archive = archiveThreadCommand("thread-a", "cmd-a")
        assertEquals("thread.archive", archive.string("type"))
        assertEquals("thread-a", archive.string("threadId"))
        assertEquals("cmd-a", archive.string("commandId"))

        val unarchive = unarchiveThreadCommand("thread-u", "cmd-u")
        assertEquals("thread.unarchive", unarchive.string("type"))
        assertEquals("thread-u", unarchive.string("threadId"))
        assertEquals("cmd-u", unarchive.string("commandId"))

        val delete = deleteThreadCommand("thread-d", "cmd-d")
        assertEquals("thread.delete", delete.string("type"))
        assertEquals("thread-d", delete.string("threadId"))
        assertEquals("cmd-d", delete.string("commandId"))
    }

    @Test
    fun commandBuildersRejectBlankInputs() {
        assertThrows(IllegalArgumentException::class.java) { regenerateTitleCommand(" ", "cmd") }
        assertThrows(IllegalArgumentException::class.java) { archiveThreadCommand("t", "") }
        assertThrows(IllegalArgumentException::class.java) { unarchiveThreadCommand("", "cmd") }
        assertThrows(IllegalArgumentException::class.java) { deleteThreadCommand("t", "  ") }
        assertThrows(IllegalArgumentException::class.java) { searchThreadPayload("t", "   ") }
    }

    @Test
    fun searchThreadPayloadTrimsAndCapsQueryToContractLimit() {
        val longQuery = "a".repeat(250)
        val payload = searchThreadPayload(threadId = " thread-1 ", query = "  $longQuery  ", limit = 25)
        assertEquals("thread-1", payload.string("threadId"))
        assertEquals(200, payload.string("query").length)
    }

    @Test
    fun parseSearchThreadResponseSupportsV2NavigationAndMatch() {
        val v2Json = Json.parseToJsonElement(
            """
            {
              "complete": true,
              "snapshotSequence": 42,
              "totalMatches": 3,
              "activeIndex": 0,
              "match": { "entryId": "msg-1", "runId": "run-1", "occurrence": 0 },
              "navigation": [
                { "entryId": "msg-1", "runId": "run-1", "startIndex": 0, "count": 2 },
                { "entryId": "msg-2", "runId": "run-2", "startIndex": 2, "count": 1 }
              ]
            }
            """.trimIndent(),
        )
        val hits = parseSearchThreadResponse(v2Json)
        assertEquals(
            listOf(
                ThreadSearchHit(messageId = "msg-1", snippet = "", role = ""),
                ThreadSearchHit(messageId = "msg-2", snippet = "", role = ""),
            ),
            hits,
        )

        val matchOnlyJson = Json.parseToJsonElement(
            """
            {
              "snapshotSequence": 1,
              "totalMatches": 1,
              "activeIndex": 0,
              "match": { "entryId": "msg-9", "runId": null, "occurrence": 0 },
              "navigation": []
            }
            """.trimIndent(),
        )
        assertEquals(
            listOf(ThreadSearchHit(messageId = "msg-9", snippet = "", role = "")),
            parseSearchThreadResponse(matchOnlyJson),
        )
    }

    @Test
    fun parseSearchThreadResponseSupportsHitsMatchesAndArrayShapes() {
        val hitsJson = Json.parseToJsonElement(
            """
            {
              "hits": [
                { "messageId": "m1", "snippet": "found needle here", "role": "assistant" },
                { "messageId": "m1", "snippet": "duplicate id ignored", "role": "assistant" },
                { "entryId": "m2", "excerpt": "second match", "role": "user" },
                { "messageId": "   ", "snippet": "blank id skipped" }
              ]
            }
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                ThreadSearchHit("m1", "found needle here", "assistant"),
                ThreadSearchHit("m2", "second match", "user"),
            ),
            parseSearchThreadResponse(hitsJson),
        )
    }

    @Test
    fun searchLocalMessagesIsCaseInsensitiveAndBuildsReadableSnippets() {
        val messages = listOf(
            ConversationMessage("m1", "user", "Hello world"),
            ConversationMessage("m2", "assistant", "Check the ThreadFindBar implementation."),
            ConversationMessage("m3", "assistant", "Prefix ".repeat(30) + "TargetToken" + " suffix".repeat(20)),
        )
        assertTrue(searchLocalMessages(messages, "   ").isEmpty())

        val hits = searchLocalMessages(messages, "threadfindbar")
        assertEquals(1, hits.size)
        assertEquals("m2", hits.single().messageId)
        assertEquals("assistant", hits.single().role)
        assertTrue(hits.single().snippet.contains("ThreadFindBar"))

        val longHits = searchLocalMessages(messages, "targettoken")
        assertEquals(1, longHits.size)
        assertTrue(longHits.single().snippet.contains("TargetToken"))
        assertTrue(longHits.single().snippet.startsWith("…"))
        assertTrue(longHits.single().snippet.endsWith("…"))
    }
}
