package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.McpSignInStart
import com.tajchert.trefoil.core.model.McpSignInTarget
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/* Wire shapes from T3 Code `packages/contracts` (`rpc.ts` `provider.mcpSignIn.*`, `orchestrationV2.ts` `mcpSignIn`) (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */

internal const val MCP_SERVER_MAX = 256
internal const val MCP_URL_MAX = 16_384
private const val REASON_MAX = 300
private val HTTP_URL = Regex("^https?://", RegexOption.IGNORE_CASE)

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

/**
 * T3 `system_notice.mcpSignIn`: the server to sign in to, with the item's `threadId` (else [projectionThreadId]) and its
 * `providerThreadId`. Null for other kinds, a blank or over-long server, or a notice without a provider thread (T3 then
 * shows no action).
 */
internal fun mcpSignInTarget(kind: String, item: JsonObject, projectionThreadId: String?): McpSignInTarget? {
    if (kind != "system_notice") return null
    val server = (item["mcpSignIn"] as? JsonObject)?.text("server")?.takeIf { it.length <= MCP_SERVER_MAX } ?: return null
    val providerThreadId = item.text("providerThreadId") ?: return null
    val threadId = item.text("threadId") ?: projectionThreadId?.takeIf { it.isNotBlank() } ?: return null
    return McpSignInTarget(threadId = threadId, providerThreadId = providerThreadId, server = server)
}

/** `provider.mcpSignIn.start` payload (T3 `ProviderMcpSignInStartInput`). */
internal fun mcpSignInStartPayload(target: McpSignInTarget): JsonObject = buildJsonObject {
    put("threadId", target.threadId)
    put("providerThreadId", target.providerThreadId)
    put("server", target.server.trim())
}

/** `provider.mcpSignIn.complete` payload: the start fields plus the trimmed [callbackUrl]. */
internal fun mcpSignInCompletePayload(target: McpSignInTarget, callbackUrl: String): JsonObject = buildJsonObject {
    put("threadId", target.threadId)
    put("providerThreadId", target.providerThreadId)
    put("server", target.server.trim())
    put("callbackUrl", callbackUrl.trim())
}

/** Whether [value] is a callback address `provider.mcpSignIn.complete` accepts (trimmed, non-empty, at most 16384 chars). */
fun mcpCallbackUrlValid(value: String): Boolean = value.trim().let { it.isNotEmpty() && it.length <= MCP_URL_MAX }

/**
 * `ProviderMcpSignInStartResult`. A non-null `authorizationUrl` must be http(s) and at most 16384 chars; a null one is
 * "already signed in" and needs `signedInAt`. Null for a reply matching neither (treated as an unknown outcome).
 */
internal fun mcpSignInStartResult(value: JsonElement?): McpSignInStart? {
    val reply = value as? JsonObject ?: return null
    val signedInAt = reply.text("signedInAt")
    val url = reply["authorizationUrl"]
    return when {
        url == null || url is JsonNull -> signedInAt?.let { McpSignInStart(authorizationUrl = null, signedInAt = it) }
        else -> (url as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            ?.takeIf { it.length <= MCP_URL_MAX && HTTP_URL.containsMatchIn(it) }
            ?.let { McpSignInStart(authorizationUrl = it, signedInAt = signedInAt) }
    }
}

/** `ProviderMcpSignInCompleteResult.signedInAt`; null when missing (an unknown outcome). */
internal fun mcpSignInCompleteResult(value: JsonElement?): String? = (value as? JsonObject)?.text("signedInAt")

/**
 * The definite refusals of `provider.mcpSignIn.*`: `ProviderMcpSignInError.detail` (written to be shown) or
 * `EnvironmentAuthorizationError.message`, capped. Null for any other failure, which is an unknown outcome.
 */
internal fun mcpSignInRefusal(error: JsonObject): String? {
    val reason = when (error.text("_tag")) {
        "ProviderMcpSignInError" -> error.text("detail") ?: "The server could not sign in"
        "EnvironmentAuthorizationError" -> error.text("message") ?: "Not allowed to manage providers"
        else -> return null
    }
    return if (reason.length > REASON_MAX) reason.take(REASON_MAX - 1).trimEnd() + "…" else reason
}
