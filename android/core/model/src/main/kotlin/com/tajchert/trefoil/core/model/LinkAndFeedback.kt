/* Link request and agent feedback request models aligned with T3 Code contracts `peerLink.ts` and `agentFeedback.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

/** T3 `OrchestrationV2LinkRequestStatus`. */
enum class LinkRequestStatus { Pending, Linked, Declined, Cancelled, Failed }

/**
 * An agent asked the user to link another environment (`link_request`).
 * Pairing codes live only in UI memory and RPC payloads.
 */
data class LinkRequest(
    val itemId: String,
    val threadId: String,
    val status: LinkRequestStatus,
    val reason: String = "",
    val url: String? = null,
    val environmentId: String? = null,
    val label: String? = null,
    val hint: String? = null,
    val requestedAccess: String? = null,
    val linkedEnvironmentId: String? = null,
    val linkedLabel: String? = null,
    val linkedAccess: String? = null,
    val failure: String? = null,
    val inherited: Boolean = false,
) {
    val actionable: Boolean get() = status == LinkRequestStatus.Pending && !inherited
}

/** Answer sent over `peerLinks.answerRequest`. */
sealed interface LinkRequestAnswer {
    data class Link(
        val urls: List<String>,
        val access: String,
        val pairingCode: String,
        val environmentId: String? = null,
        val label: String? = null,
    ) : LinkRequestAnswer {
        override fun toString() =
            "Link(urls=${urls.size}, access=$access, pairingCode=<redacted>, environmentId=$environmentId, label=$label)"
    }

    data class UseExisting(val environmentId: String) : LinkRequestAnswer
    data object Decline : LinkRequestAnswer
}

class LinkRequestRefused(message: String) : IllegalStateException(message)

/** T3 `AgentFeedbackRequestStatus`. */
enum class FeedbackRequestStatus { Pending, Sent, Declined, Cancelled }

/** One scrubbed trace row inside an agent feedback preview (`AgentFeedbackTrace.entries`). */
data class FeedbackTraceEntry(
    val turn: Int,
    val type: String,
    val tool: String? = null,
    val outcome: String? = null,
    val durationMs: Int? = null,
    val length: Int? = null,
    val text: String? = null,
)

/** Scrubbed outline or conversation trace built by the server (`AgentFeedbackTrace`). */
data class FeedbackTrace(
    val turns: Int,
    val textTurns: Int,
    val truncated: Boolean,
    val entries: List<FeedbackTraceEntry> = emptyList(),
)

/** Exact payload preview shown to the user before sending (`AgentFeedbackPreview`). */
data class FeedbackPreview(
    val kind: String,
    val subject: String,
    val expected: String,
    val actual: String,
    val workaround: String,
    val trace: FeedbackTrace? = null,
)

/** An agent asked the user to approve sending a feedback report to the T3 team (`feedback_request`). */
data class FeedbackRequest(
    val itemId: String,
    val threadId: String,
    val status: FeedbackRequestStatus,
    val preview: FeedbackPreview,
    val conversationTrace: FeedbackTrace? = null,
    val inherited: Boolean = false,
) {
    val actionable: Boolean get() = status == FeedbackRequestStatus.Pending && !inherited
}

class FeedbackRequestRefused(message: String) : IllegalStateException(message)
