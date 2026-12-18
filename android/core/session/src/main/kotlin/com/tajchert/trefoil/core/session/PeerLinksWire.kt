/* Peer link wire codecs aligned with T3 Code contracts `peerLink.ts`, `auth.ts`, and `ws.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.PeerLinkAccess
import com.tajchert.trefoil.core.model.PeerLinkCreateRequest
import com.tajchert.trefoil.core.model.PeerLinkRefused
import com.tajchert.trefoil.core.model.PeerLinkRemoveResult
import com.tajchert.trefoil.core.model.PeerLinkStatus
import com.tajchert.trefoil.core.model.PeerLinkSummary
import com.tajchert.trefoil.core.protocol.obj
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

private fun JsonObject.text(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.literalTrue(key: String): Boolean =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull == true

private fun JsonObject.literalFalse(key: String): Boolean =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull == false

private fun JsonObject.literalBoolOrNull(key: String): Boolean? =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull

/**
 * T3 `offersLinkedEnvironments`: the server advertises `capabilities.peerLinks` and neither
 * `settings.linkedEnvironmentsEnabled` nor `managedPolicy.limits.linkedEnvironments` turns it off.
 */
internal fun peerLinksSupported(config: JsonObject): Boolean {
    val capabilities = config.obj("environment").obj("capabilities")
    if (!capabilities.literalTrue("peerLinks")) return false
    if (config.obj("settings").literalFalse("linkedEnvironmentsEnabled")) return false
    if (config.obj("managedPolicy").obj("limits").literalFalse("linkedEnvironments")) return false
    return true
}

/** Whether the server advertises `capabilities.peerLinkPairingCodes: true`. */
internal fun peerLinkPairingCodesSupported(config: JsonObject): Boolean =
    config.obj("environment").obj("capabilities").literalTrue("peerLinkPairingCodes")

/** Decodes one `PeerLink` or `PeerLinkSummary` JSON object. */
internal fun parsePeerLinkSummary(
    value: JsonElement?,
    defaultStatus: PeerLinkStatus = PeerLinkStatus.Reachable,
): PeerLinkSummary? {
    val obj = value as? JsonObject ?: return null
    val environmentId = obj.text("environmentId") ?: return null
    val label = obj.text("label") ?: environmentId
    val urls = (obj["urls"] as? JsonArray).orEmpty().mapNotNull { entry ->
        (entry as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
    }
    val access = PeerLinkAccess.fromWire(obj.text("access")) ?: PeerLinkAccess.ApprovalRequired
    val status = PeerLinkStatus.fromWire(obj.text("status")) ?: defaultStatus
    return PeerLinkSummary(
        environmentId = environmentId,
        label = label,
        urls = urls,
        access = access,
        linkedAt = obj.text("linkedAt").orEmpty(),
        expiresAt = obj.text("expiresAt").orEmpty(),
        lastReachedAt = obj.text("lastReachedAt"),
        lastError = obj.text("lastError"),
        status = status,
    )
}

/** Decodes `peerLinks.list` response (`{ "links": [...] }`). */
internal fun parsePeerLinkList(value: JsonElement): List<PeerLinkSummary> {
    val array = when (value) {
        is JsonObject -> value["links"] as? JsonArray
        is JsonArray -> value
        else -> null
    }.orEmpty()
    return array.mapNotNull { parsePeerLinkSummary(it) }
}

/** Encodes `peerLinks.link` payload (`PeerLinkCreateInput`); never logs [PeerLinkCreateRequest.pairingCode]. */
internal fun peerLinkCreatePayload(request: PeerLinkCreateRequest): JsonObject = buildJsonObject {
    put("url", request.url.trim())
    val alts = request.alternateUrls.map { it.trim() }.filter { it.isNotEmpty() && it != request.url.trim() }.distinct()
    if (alts.isNotEmpty()) {
        putJsonArray("alternateUrls") {
            alts.forEach { add(JsonPrimitive(it)) }
        }
    }
    put("pairingCode", request.pairingCode.trim())
    put("access", request.access.wire)
    request.expectedEnvironmentId?.trim()?.takeIf { it.isNotEmpty() }?.let { put("expectedEnvironmentId", it) }
    request.expectedLabel?.trim()?.takeIf { it.isNotEmpty() }?.let { put("expectedLabel", it) }
}

/** Encodes `peerLinks.unlink` payload (`PeerLinkRemoveInput`). */
internal fun peerLinkRemovePayload(environmentId: String): JsonObject = buildJsonObject {
    put("environmentId", environmentId.trim())
}

/** Decodes `peerLinks.unlink` response (`PeerLinkRemoveResult`). */
internal fun parsePeerLinkRemoveResult(value: JsonElement): PeerLinkRemoveResult {
    val obj = value as? JsonObject ?: return PeerLinkRemoveResult(removed = false)
    return PeerLinkRemoveResult(
        removed = obj.literalTrue("removed"),
        endedThere = obj.literalBoolOrNull("endedThere"),
    )
}

/** Encodes `POST /api/auth/pairing-token` body for a one-use peer-link pairing code. */
internal fun peerPairingCredentialPayload(access: PeerLinkAccess): JsonObject = buildJsonObject {
    put("label", PEER_PAIRING_CODE_LABEL)
    put("access", access.wire)
    put("purpose", "peer-link")
}

/**
 * Validates and extracts `credential` from `POST /api/auth/pairing-token` reply.
 * Matches T3 `createPeerPairingCodeCommand`: requires `purpose == "peer-link"` and matching `access`.
 */
internal fun parsePeerPairingCodeResult(reply: JsonObject, expectedAccess: PeerLinkAccess): String? {
    if (reply.text("purpose") != "peer-link") return null
    if (PeerLinkAccess.fromWire(reply.text("access")) != expectedAccess) return null
    return reply.text("credential")
}

/** Converts a server rejection on `peerLinks.*` into a safe, user-facing [PeerLinkRefused]. */
internal fun peerLinkRefusal(error: JsonObject?, fallback: String): PeerLinkRefused {
    if (error == null) return PeerLinkRefused(message = fallback)
    val tag = error.text("_tag")
    val known = tag == "PeerLinkError" || tag == "EnvironmentAuthorizationError"
    val message = if (known) {
        error.text("message")?.take(300)
    } else null
    val reason = if (tag == "PeerLinkError") error.text("reason") else null
    val answeredAs = if (tag == "PeerLinkError") error.text("answeredAs") else null
    return PeerLinkRefused(
        message = message ?: fallback,
        reason = reason,
        answeredAs = answeredAs,
    )
}

private const val PEER_PAIRING_CODE_LABEL = "T3 Code link"
