package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.CheckpointFile
import com.tajchert.trefoil.core.model.CheckpointStatus
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.ThreadCheckpoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckpointRollbackWireTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test fun resolveRollbackTargetMapsFirstAndSubsequentUserMessages() {
        val u1 = ConversationMessage("m1", "user", "First prompt", runId = "run-1", inputIntent = "turn_start")
        val a1 = ConversationMessage("a1", "assistant", "First reply", runId = "run-1")
        val steer = ConversationMessage("m-steer", "user", "Steer note", runId = "run-1", inputIntent = "steer")
        val u2 = ConversationMessage("m2", "user", "Second prompt", runId = "run-2", inputIntent = "queued_turn")
        val a2 = ConversationMessage("a2", "assistant", "Second reply", runId = "run-2")
        val messages = listOf(u1, a1, steer, u2, a2)
        val checkpoints = listOf(
            ThreadCheckpoint("cp-0", turnCount = 0, status = CheckpointStatus.Ready, files = emptyList()),
            ThreadCheckpoint("cp-1", turnCount = 1, status = CheckpointStatus.Ready, files = listOf(CheckpointFile("a.kt", "modified", 2, 1))),
            ThreadCheckpoint("cp-2", turnCount = 2, status = CheckpointStatus.Missing, files = emptyList()),
        )

        val firstTarget = resolveRollbackTarget(messages, checkpoints, u1)
        assertEquals(
            RollbackTarget(
                messageId = "m1",
                messageText = "First prompt",
                runId = "run-1",
                targetTurnCount = 0,
                hasFileCheckpoint = true,
                checkpointId = "cp-0",
            ),
            firstTarget,
        )

        val secondTarget = resolveRollbackTarget(messages, checkpoints, u2)
        assertEquals(
            RollbackTarget(
                messageId = "m2",
                messageText = "Second prompt",
                runId = "run-2",
                targetTurnCount = 1,
                hasFileCheckpoint = true,
                checkpointId = "cp-1",
            ),
            secondTarget,
        )

        assertNull("Steer follow-ups do not own a rollback turn", resolveRollbackTarget(messages, checkpoints, steer))
        assertNull("Assistant messages cannot be rolled back", resolveRollbackTarget(messages, checkpoints, a1))
    }

    @Test fun resolveRollbackTargetRespectsMissingAndStaleCheckpoints() {
        val u1 = ConversationMessage("m1", "user", "One", runId = "run-1")
        val u2 = ConversationMessage("m2", "user", "Two", runId = "run-2")
        val u3 = ConversationMessage("m3", "user", "Three", runId = "run-3")
        val messages = listOf(u1, u2, u3)

        val checkpoints = listOf(
            ThreadCheckpoint("cp-1", turnCount = 1, status = CheckpointStatus.Missing, files = emptyList()),
            ThreadCheckpoint("cp-2", turnCount = 2, status = CheckpointStatus.Stale, files = emptyList()),
        )

        val targetForU2 = resolveRollbackTarget(messages, checkpoints, u2)
        assertNotNull(targetForU2)
        assertEquals(1, targetForU2!!.targetTurnCount)
        assertFalse("Missing checkpoint allows conversation rewind only", targetForU2.hasFileCheckpoint)
        assertEquals("cp-1", targetForU2.checkpointId)

        assertNull("Stale checkpoint cannot be rolled back to", resolveRollbackTarget(messages, checkpoints, u3))
    }

    @Test fun resolveRollbackTargetFromProjectionReadsScopeIdAndFiltersRepositoryScopes() {
        val u1 = ConversationMessage("m1", "user", "Initial", runId = "run-1", inputIntent = "turn_start")
        val a1 = ConversationMessage("a1", "assistant", "Done", runId = "run-1")
        val u2 = ConversationMessage("m2", "user", "Follow up", runId = "run-2", inputIntent = "turn_start")
        val messages = listOf(u1, a1, u2)

        val projection = json("""
            {
              "thread": {
                "id": "thread-1",
                "activeProviderThreadId": "pt-1",
                "modelSelection": { "instanceId": "codex", "model": "gpt-5" }
              },
              "providerThreads": [
                { "id": "pt-1", "providerInstanceId": "codex", "providerSessionId": "sess-1" }
              ],
              "runs": [
                { "id": "run-1", "ordinal": 1, "status": "completed", "activeAttemptId": "att-1" },
                { "id": "run-2", "ordinal": 2, "status": "completed", "activeAttemptId": "att-2" }
              ],
              "attempts": [
                { "id": "att-1", "runId": "run-1", "providerTurnId": "turn-1" },
                { "id": "att-2", "runId": "run-2", "providerTurnId": "turn-2" }
              ],
              "providerTurns": [
                { "id": "turn-1", "runAttemptId": "att-1", "providerThreadId": "pt-1", "ordinal": 1 },
                { "id": "turn-2", "runAttemptId": "att-2", "providerThreadId": "pt-1", "ordinal": 2 }
              ],
              "checkpointScopes": [
                { "id": "scope-thread", "repositoryPath": null },
                { "id": "scope-repo", "repositoryPath": "/workspace/api" }
              ],
              "checkpoints": [
                { "id": "cp-repo-0", "scopeId": "scope-repo", "runId": null, "ordinalWithinScope": 0, "appRunOrdinal": null, "status": "ready" },
                { "id": "cp-0", "scopeId": "scope-thread", "runId": null, "ordinalWithinScope": 0, "appRunOrdinal": null, "status": "ready" },
                { "id": "cp-1", "scopeId": "scope-thread", "runId": "run-1", "ordinalWithinScope": 1, "appRunOrdinal": 1, "status": "ready" },
                { "id": "cp-2", "scopeId": "scope-thread", "runId": "run-2", "ordinalWithinScope": 2, "appRunOrdinal": 2, "status": "ready" }
              ]
            }
        """.trimIndent())

        val t1 = resolveRollbackTarget(projection, messages, u1)
        assertEquals("cp-0", t1?.checkpointId)
        assertEquals("scope-thread", t1?.scopeId)
        assertEquals(0, t1?.targetTurnCount)
        assertTrue(t1?.hasFileCheckpoint == true)

        val t2 = resolveRollbackTarget(projection, messages, u2)
        assertEquals("cp-1", t2?.checkpointId)
        assertEquals("scope-thread", t2?.scopeId)
        assertEquals(1, t2?.targetTurnCount)
        assertTrue(t2?.hasFileCheckpoint == true)
    }

    @Test fun checkpointRollbackCommandMatchesContractPayload() {
        val target = RollbackTarget(
            messageId = "m2",
            messageText = "Second prompt",
            runId = "run-2",
            targetTurnCount = 1,
            hasFileCheckpoint = true,
            checkpointId = "cp-1",
            scopeId = "scope-thread",
        )

        val restoreBoth = checkpointRollbackCommand(
            threadId = "thread-1",
            target = target,
            restoreFiles = true,
            commandId = "cmd-1",
        )
        assertEquals("checkpoint.rollback", restoreBoth["type"]?.jsonPrimitive?.content)
        assertEquals("cmd-1", restoreBoth["commandId"]?.jsonPrimitive?.content)
        assertEquals("thread-1", restoreBoth["threadId"]?.jsonPrimitive?.content)
        assertEquals("scope-thread", restoreBoth["scopeId"]?.jsonPrimitive?.content)
        assertEquals("cp-1", restoreBoth["checkpointId"]?.jsonPrimitive?.content)
        assertEquals(true, (restoreBoth["restoreFiles"] as? JsonPrimitive)?.booleanOrNull)

        val conversationOnly = checkpointRollbackCommand(
            threadId = "thread-1",
            target = target.copy(hasFileCheckpoint = false),
            restoreFiles = false,
            commandId = "cmd-2",
        )
        assertEquals(false, (conversationOnly["restoreFiles"] as? JsonPrimitive)?.booleanOrNull)

        assertThrows(IllegalArgumentException::class.java) {
            checkpointRollbackCommand(
                threadId = "thread-1",
                target = target.copy(hasFileCheckpoint = false),
                restoreFiles = true,
                commandId = "cmd-3",
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            checkpointRollbackCommand(
                threadId = "thread-1",
                target = RollbackTarget("m2", "Hi", "run-2", 1, true),
                restoreFiles = true,
                commandId = "cmd-4",
            )
        }
    }

    @Test fun buildRestoredDraftTextMergesSafelyWithExistingDraft() {
        val normal = ConversationMessage("m1", "user", "  Fix the parser bug  ")
        assertEquals("Fix the parser bug", buildRestoredDraftText(normal, ""))
        assertEquals("Fix the parser bug", buildRestoredDraftText(normal, "   "))
        assertEquals("WIP note\n\nFix the parser bug", buildRestoredDraftText(normal, "WIP note  "))

        val attachmentOnly = ConversationMessage(
            "m2",
            "user",
            "[User attached one or more files without additional text. Respond using the conversation context and the attached files.]",
        )
        assertEquals("existing draft", buildRestoredDraftText(attachmentOnly, "existing draft"))
        assertEquals("", buildRestoredDraftText(attachmentOnly, ""))

        val ultrathinkAttachmentOnly = ConversationMessage(
            "m3",
            "user",
            "Ultrathink:\n[User attached one or more files without additional text. Respond using the conversation context and the attached files.]",
        )
        assertEquals("keep", buildRestoredDraftText(ultrathinkAttachmentOnly, "keep"))
    }
}
