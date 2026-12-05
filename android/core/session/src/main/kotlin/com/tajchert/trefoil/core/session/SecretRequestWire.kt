/* Secret request wire parsing adapted from T3 Code contracts `orchestrationV2.ts` and `secretRequest.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.SecretRequest
import com.tajchert.trefoil.core.model.SecretRequestAnswer
import com.tajchert.trefoil.core.model.SecretRequestField
import com.tajchert.trefoil.core.model.SecretRequestStatus
import com.tajchert.trefoil.core.protocol.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private fun JsonObject.nonBlankText(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

private fun JsonObject.rawString(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

/** Parses a `secret_request` turn item; [visibility] is its projected row's (`local`, `inherited`, `synthetic`). */
internal fun secretRequest(item: JsonObject, threadId: String, visibility: String?): SecretRequest? {
    if (item.string("type") != "secret_request") return null
    val status = when (item.nonBlankText("secretStatus")) {
        "pending" -> SecretRequestStatus.Pending
        "saved" -> SecretRequestStatus.Saved
        "declined" -> SecretRequestStatus.Declined
        "cancelled" -> SecretRequestStatus.Cancelled
        else -> return null
    }
    val label = item.nonBlankText("label") ?: return null
    val rawFields = item["fields"] as? JsonArray
    val fields = rawFields?.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val name = obj.nonBlankText("name") ?: return@mapNotNull null
        val fieldLabel = obj.nonBlankText("label") ?: return@mapNotNull null
        val secretFlag = (obj["secret"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
        SecretRequestField(
            name = name,
            label = fieldLabel,
            placeholder = obj.rawString("placeholder"),
            secret = secretFlag != false,
        )
    }?.takeIf { it.isNotEmpty() }
    val resolvedItemId = item.string("sourceItemId").ifBlank { item.string("id") }
    if (resolvedItemId.isBlank()) return null
    return SecretRequest(
        itemId = resolvedItemId,
        threadId = item.nonBlankText("sourceThreadId") ?: item.nonBlankText("threadId") ?: threadId,
        label = label,
        reason = item.rawString("reason").orEmpty(),
        url = item.nonBlankText("url"),
        placeholder = item.rawString("placeholder"),
        delivery = item.nonBlankText("delivery"),
        fields = fields,
        status = status,
        inherited = visibility != null && visibility != "local",
    )
}

/** Builds the `secrets.answerRequest` (`SecretRequestAnswerInput`) JSON payload. */
internal fun secretRequestAnswerPayload(
    threadId: String,
    turnItemId: String,
    answer: SecretRequestAnswer,
): JsonObject = buildJsonObject {
    put("threadId", threadId)
    put("turnItemId", turnItemId)
    put(
        "answer",
        when (answer) {
            is SecretRequestAnswer.SaveSecret -> buildJsonObject {
                put("type", "save")
                put("secret", answer.secret.trim())
            }
            is SecretRequestAnswer.SaveValues -> buildJsonObject {
                put("type", "save")
                put(
                    "values",
                    buildJsonObject {
                        answer.values.forEach { (key, value) ->
                            put(key, value.trim())
                        }
                    },
                )
            }
            SecretRequestAnswer.Decline -> buildJsonObject {
                put("type", "decline")
            }
        },
    )
}
