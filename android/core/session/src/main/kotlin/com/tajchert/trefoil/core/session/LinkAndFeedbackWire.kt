/* Wire parsing for link_request, feedback_request, and historical answered user_input_request items (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.protocol.obj
import com.tajchert.trefoil.core.protocol.objects
import com.tajchert.trefoil.core.protocol.string
import kotlinx.serialization.json.*

private fun JsonObject.nonBlank(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

private fun JsonObject.rawText(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun linkRequest(item: JsonObject, threadId: String, visibility: String?): LinkRequest? {
    if (item.string("type") != "link_request") return null
    val status = when (item.nonBlank("linkStatus")) {
        "pending" -> LinkRequestStatus.Pending
        "linked" -> LinkRequestStatus.Linked
        "declined" -> LinkRequestStatus.Declined
        "cancelled" -> LinkRequestStatus.Cancelled
        "failed" -> LinkRequestStatus.Failed
        else -> return null
    }
    val resolvedItemId = item.string("sourceItemId").ifBlank { item.string("id") }
    if (resolvedItemId.isBlank()) return null
    return LinkRequest(
        itemId = resolvedItemId,
        threadId = item.nonBlank("sourceThreadId") ?: item.nonBlank("threadId") ?: threadId,
        status = status,
        reason = item.rawText("reason").orEmpty(),
        url = item.nonBlank("url"),
        environmentId = item.nonBlank("environmentId"),
        label = item.nonBlank("label"),
        hint = item.nonBlank("hint"),
        requestedAccess = item.nonBlank("requestedAccess"),
        linkedEnvironmentId = item.nonBlank("linkedEnvironmentId"),
        linkedLabel = item.nonBlank("linkedLabel"),
        linkedAccess = item.nonBlank("linkedAccess"),
        failure = item.nonBlank("failure"),
        inherited = visibility != null && visibility != "local",
    )
}

internal fun linkRequestAnswerPayload(
    threadId: String,
    turnItemId: String,
    answer: LinkRequestAnswer,
): JsonObject = buildJsonObject {
    put("threadId", threadId)
    put("turnItemId", turnItemId)
    put(
        "answer",
        when (answer) {
            is LinkRequestAnswer.Link -> buildJsonObject {
                put("type", "link")
                answer.environmentId?.takeIf { it.isNotBlank() }?.let { put("environmentId", it) }
                answer.label?.takeIf { it.isNotBlank() }?.let { put("label", it) }
                put("urls", JsonArray(answer.urls.map { JsonPrimitive(it.trim()) }))
                put("access", answer.access)
                put("pairingCode", answer.pairingCode.trim())
            }
            is LinkRequestAnswer.UseExisting -> buildJsonObject {
                put("type", "use-existing")
                put("environmentId", answer.environmentId)
            }
            LinkRequestAnswer.Decline -> buildJsonObject {
                put("type", "decline")
            }
        },
    )
}

private fun parseFeedbackTrace(element: JsonElement?): FeedbackTrace? {
    val obj = element as? JsonObject ?: return null
    val turns = (obj["turns"] as? JsonPrimitive)?.intOrNull ?: return null
    val textTurns = (obj["textTurns"] as? JsonPrimitive)?.intOrNull ?: 0
    val truncated = (obj["truncated"] as? JsonPrimitive)?.booleanOrNull == true
    val entries = obj.objects("entries").mapNotNull { entry ->
        val turn = (entry["turn"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
        val type = entry.nonBlank("type") ?: return@mapNotNull null
        FeedbackTraceEntry(
            turn = turn,
            type = type,
            tool = entry.nonBlank("tool"),
            outcome = entry.nonBlank("outcome"),
            durationMs = (entry["durationMs"] as? JsonPrimitive)?.intOrNull,
            length = (entry["length"] as? JsonPrimitive)?.intOrNull,
            text = entry.rawText("text"),
        )
    }
    return FeedbackTrace(turns = turns, textTurns = textTurns, truncated = truncated, entries = entries)
}

internal fun feedbackRequest(item: JsonObject, threadId: String, visibility: String?): FeedbackRequest? {
    if (item.string("type") != "feedback_request") return null
    val status = when (item.nonBlank("feedbackStatus")) {
        "pending" -> FeedbackRequestStatus.Pending
        "sent" -> FeedbackRequestStatus.Sent
        "declined" -> FeedbackRequestStatus.Declined
        "cancelled" -> FeedbackRequestStatus.Cancelled
        else -> return null
    }
    val previewObj = item["preview"] as? JsonObject ?: return null
    val preview = FeedbackPreview(
        kind = previewObj.nonBlank("kind") ?: "other",
        subject = previewObj.rawText("subject").orEmpty(),
        expected = previewObj.rawText("expected").orEmpty(),
        actual = previewObj.rawText("actual").orEmpty(),
        workaround = previewObj.rawText("workaround").orEmpty(),
        trace = parseFeedbackTrace(previewObj["trace"]),
    )
    val resolvedItemId = item.string("sourceItemId").ifBlank { item.string("id") }
    if (resolvedItemId.isBlank()) return null
    return FeedbackRequest(
        itemId = resolvedItemId,
        threadId = item.nonBlank("sourceThreadId") ?: item.nonBlank("threadId") ?: threadId,
        status = status,
        preview = preview,
        conversationTrace = parseFeedbackTrace(item["conversationTrace"]),
        inherited = visibility != null && visibility != "local",
    )
}

internal fun feedbackRequestAnswerPayload(
    threadId: String,
    turnItemId: String,
    send: Boolean,
    includeConversation: Boolean,
): JsonObject = buildJsonObject {
    put("threadId", threadId)
    put("turnItemId", turnItemId)
    put("answer", if (send) "send" else "decline")
    if (send && includeConversation) {
        put("includeConversation", true)
    }
}

/** Extracts a settled `user_input_request` turn item's Q&A summary for timeline playback. */
internal fun answeredUserInput(item: JsonObject): AnsweredUserInput? {
    if (item.string("type") != "user_input_request") return null
    val answerObj = item["questionAnswer"] as? JsonObject ?: return null
    val answersMap = answerObj["answers"] as? JsonObject ?: return null
    val questionTextById = (answerObj["questionTextById"] as? JsonObject).orEmpty()
    val questions = item.objects("questions")
    val entries = buildList {
        if (questions.isNotEmpty()) {
            for (q in questions) {
                val qId = q.string("id")
                val qText = q.string("question").ifBlank { (questionTextById[qId] as? JsonPrimitive)?.contentOrNull.orEmpty() }
                val rawAns = answersMap[qId]
                val resolved = resolveAnswerLabels(q, rawAns)
                if (qText.isNotBlank() || resolved.isNotEmpty()) {
                    add(AnsweredQuestionEntry(id = qId, question = qText.ifBlank { qId }, answers = resolved))
                }
            }
        } else {
            for ((qId, rawAns) in answersMap) {
                val qText = (questionTextById[qId] as? JsonPrimitive)?.contentOrNull.orEmpty().ifBlank { qId }
                val resolved = extractStringList(rawAns)
                add(AnsweredQuestionEntry(id = qId, question = qText, answers = resolved))
            }
        }
    }
    if (entries.isEmpty()) return null
    val reqId = item.string("requestId").ifBlank { answerObj.string("requestId") }.ifBlank { item.string("id") }
    return AnsweredUserInput(requestId = reqId, entries = entries)
}

private fun resolveAnswerLabels(question: JsonObject, rawAns: JsonElement?): List<String> {
    val rawValues = extractStringList(rawAns)
    if (rawValues.isEmpty()) return emptyList()
    val options = question.objects("options")
    return rawValues.map { raw ->
        options.firstOrNull { opt ->
            val v = opt.string("value")
            (v.isNotBlank() && v == raw) || opt.string("label") == raw
        }?.string("label")?.takeIf { it.isNotBlank() } ?: raw
    }
}

private fun extractStringList(element: JsonElement?): List<String> = when (element) {
    is JsonPrimitive -> element.contentOrNull?.takeIf { it.isNotBlank() }?.let(::listOf).orEmpty()
    is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
    else -> emptyList()
}

internal fun parsePushHooks(element: JsonElement?): PushHooksApproval? {
    val obj = element as? JsonObject ?: return null
    val branch = obj.nonBlank("branch")
    val files = (obj["files"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
    val commands = obj.objects("commands").mapNotNull { cmd ->
        val name = cmd.nonBlank("name") ?: return@mapNotNull null
        val text = cmd.rawText("command").orEmpty()
        PushHookCommand(name = name, command = text)
    }
    if (branch == null && files.isEmpty() && commands.isEmpty()) return null
    return PushHooksApproval(branch = branch, files = files, commands = commands)
}

internal fun parseApprovalOptions(item: JsonObject): List<ApprovalOption> =
    item.objects("options").mapNotNull { opt ->
        val decision = opt.nonBlank("decision") ?: return@mapNotNull null
        val label = opt.nonBlank("label") ?: decision
        ApprovalOption(decision = decision, label = label, warning = opt.nonBlank("warning"))
    }
