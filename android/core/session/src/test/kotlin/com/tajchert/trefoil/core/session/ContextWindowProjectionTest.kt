package com.tajchert.trefoil.core.session

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class ContextWindowProjectionTest {
    private fun obj(raw: String) = Json.parseToJsonElement(raw).jsonObject

    @Test fun formatsTokenCountsMatchingOfficialWeb() {
        assertEquals("0", formatContextWindowTokens(null))
        assertEquals("0", formatContextWindowTokens(0))
        assertEquals("850", formatContextWindowTokens(850))
        assertEquals("3k", formatContextWindowTokens(3_000))
        assertEquals("3.4k", formatContextWindowTokens(3_420))
        assertEquals("84k", formatContextWindowTokens(84_200))
        assertEquals("1m", formatContextWindowTokens(1_000_000))
        assertEquals("1.3m", formatContextWindowTokens(1_250_000))
    }

    @Test fun selectsLatestTurnUsageForActiveProviderThread() {
        val projection = obj(
            """
            {
              "thread": { "id": "t1", "activeProviderThreadId": "pt-active" },
              "providerThreads": [
                { "id": "pt-old", "updatedAt": "2026-12-14T09:00:00Z" },
                { "id": "pt-active", "updatedAt": "2026-12-14T10:00:00Z" }
              ],
              "providerTurns": [
                {
                  "id": "turn-old-provider",
                  "providerThreadId": "pt-old",
                  "tokenUsage": { "usedTokens": 190000, "maxTokens": 200000, "updatedAt": "2026-12-14T11:00:00Z" }
                },
                {
                  "id": "turn-1",
                  "providerThreadId": "pt-active",
                  "tokenUsage": { "usedTokens": 40000, "maxTokens": 200000, "updatedAt": "2026-12-14T10:01:00Z" }
                },
                {
                  "id": "turn-2",
                  "providerThreadId": "pt-active",
                  "tokenUsage": {
                    "usedTokens": 84000,
                    "maxTokens": 200000,
                    "inputTokens": 80000,
                    "cachedInputTokens": 60000,
                    "outputTokens": 4000,
                    "reasoningOutputTokens": 1200,
                    "autoCompactThreshold": 160000,
                    "updatedAt": "2026-12-14T10:05:00Z"
                  }
                }
              ],
              "turnItems": []
            }
            """.trimIndent(),
        )

        val snap = deriveContextWindowUsage(projection)
        assertNotNull(snap)
        assertEquals(84_000L, snap!!.usedTokens)
        assertEquals(200_000L, snap.maxTokens)
        assertEquals(116_000L, snap.remainingTokens)
        assertEquals(42f, snap.usedPercentage!!, 0.01f)
        assertEquals(58f, snap.remainingPercentage!!, 0.01f)
        assertEquals(80_000L, snap.inputTokens)
        assertEquals(60_000L, snap.cachedInputTokens)
        assertEquals(4_000L, snap.outputTokens)
        assertEquals(1_200L, snap.reasoningOutputTokens)
        assertEquals(160_000L, snap.autoCompactThreshold)
    }

    @Test fun prefersPostCompactionCountWhenCompactionIsNewerThanTurnUsage() {
        val projection = obj(
            """
            {
              "thread": { "id": "t1", "activeProviderThreadId": "pt-1" },
              "providerThreads": [{ "id": "pt-1", "updatedAt": "2026-12-14T10:00:00Z" }],
              "providerTurns": [
                {
                  "id": "turn-1",
                  "providerThreadId": "pt-1",
                  "tokenUsage": { "usedTokens": 170000, "maxTokens": 200000, "updatedAt": "2026-12-14T10:05:00Z" }
                }
              ],
              "turnItems": [
                {
                  "id": "cmp-1",
                  "type": "compaction",
                  "status": "completed",
                  "providerThreadId": "pt-1",
                  "beforeTokenCount": 170000,
                  "afterTokenCount": 30000,
                  "completedAt": "2026-12-14T10:06:00Z"
                }
              ]
            }
            """.trimIndent(),
        )

        val snap = deriveContextWindowUsage(projection)
        assertNotNull(snap)
        assertEquals(30_000L, snap!!.usedTokens)
        assertEquals(200_000L, snap.maxTokens)
        assertEquals(15f, snap.usedPercentage!!, 0.01f)
    }

    @Test fun fallsBackToForkTransferSourceTokenUsageOnFreshFork() {
        val projection = obj(
            """
            {
              "thread": {
                "id": "t-fork",
                "modelSelection": { "instanceId": "antigravity", "model": "gemini-4-neon" },
                "forkedFrom": { "type": "run", "threadId": "t-src", "runId": "run-9" }
              },
              "providerThreads": [],
              "providerTurns": [],
              "turnItems": [],
              "contextTransfers": [
                {
                  "id": "ct-1",
                  "type": "fork",
                  "sourceThreadId": "t-src",
                  "targetThreadId": "t-fork",
                  "sourcePoint": { "type": "run", "runId": "run-9" },
                  "sourceProviderInstanceId": "antigravity",
                  "status": "pending",
                  "sourceTokenUsage": { "usedTokens": 60000, "maxTokens": 200000, "updatedAt": "2026-12-14T10:00:00Z" }
                }
              ]
            }
            """.trimIndent(),
        )

        val snap = deriveContextWindowUsage(projection)
        assertNotNull(snap)
        assertEquals(60_000L, snap!!.usedTokens)
        assertEquals(30f, snap.usedPercentage!!, 0.01f)
    }
}
