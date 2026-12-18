/* Peer link models and candidate route extraction aligned with T3 Code contracts `peerLink.ts` and `auth.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

import java.net.URI
import java.util.Locale

/** T3 `PeerLinkStatus`. */
enum class PeerLinkStatus(val wire: String) {
    Reachable("reachable"),
    Unreachable("unreachable"),
    Expired("expired");

    companion object {
        fun fromWire(value: String?): PeerLinkStatus? = when (value?.trim()?.lowercase(Locale.ROOT)) {
            "reachable" -> Reachable
            "unreachable" -> Unreachable
            "expired" -> Expired
            else -> null
        }
    }
}

/** T3 `AuthMcpClientAccess`: permission tier granted to a linked environment's agent sessions. */
enum class PeerLinkAccess(val wire: String) {
    ReadOnly("read-only"),
    ApprovalRequired("approval-required"),
    AutoAcceptEdits("auto-accept-edits"),
    Auto("auto"),
    FullAccess("full-access");

    companion object {
        fun fromWire(value: String?): PeerLinkAccess? = when (value?.trim()?.lowercase(Locale.ROOT)) {
            "read-only" -> ReadOnly
            "approval-required" -> ApprovalRequired
            "auto-accept-edits" -> AutoAcceptEdits
            "auto" -> Auto
            "full-access" -> FullAccess
            else -> null
        }
    }
}

/** One linked environment reported by `peerLinks.list` or returned by `peerLinks.link`. */
data class PeerLinkSummary(
    val environmentId: String,
    val label: String,
    val urls: List<String> = emptyList(),
    val access: PeerLinkAccess = PeerLinkAccess.ApprovalRequired,
    val linkedAt: String = "",
    val expiresAt: String = "",
    val lastReachedAt: String? = null,
    val lastError: String? = null,
    val status: PeerLinkStatus = PeerLinkStatus.Reachable,
)

/**
 * Request sent to `peerLinks.link`.
 * [pairingCode] is a one-time credential and is always redacted in [toString].
 */
data class PeerLinkCreateRequest(
    val url: String,
    val alternateUrls: List<String> = emptyList(),
    val pairingCode: String,
    val access: PeerLinkAccess = PeerLinkAccess.FullAccess,
    val expectedEnvironmentId: String? = null,
    val expectedLabel: String? = null,
) {
    override fun toString(): String =
        "PeerLinkCreateRequest(url=$url, alternateUrls=${alternateUrls.size}, pairingCode=<redacted>, access=$access, expectedEnvironmentId=$expectedEnvironmentId, expectedLabel=$expectedLabel)"
}

/** Result of `peerLinks.unlink`. */
data class PeerLinkRemoveResult(
    val removed: Boolean,
    val endedThere: Boolean? = null,
)

/** Server refused a peer link call and returned a user-actionable [message]. */
class PeerLinkRefused(
    message: String,
    val reason: String? = null,
    val answeredAs: String? = null,
) : IllegalStateException(message)

/** Automatic one-time pairing code minting failed; callers can fall back to pasting a manual code. */
class PeerPairingCodeUnavailable(
    message: String,
    val notAllowed: Boolean = false,
) : IllegalStateException(message)

/**
 * Extracts ordered, deduplicated HTTP(S) origins that another machine's T3 server can try when linking to [environment].
 * Mirrors T3 `linkableMachines`: prefers server-reported [directEndpoints], then saved non-SSH routes, then [SavedEnvironment.baseUrl];
 * drops loopback hosts (which point to the linking server itself) and prioritizes HTTPS and Tailscale addresses because T3 `PeerLinks`
 * rejects unencrypted plain HTTP outside Tailscale / loopback.
 */
fun peerLinkCandidateUrls(
    environment: SavedEnvironment,
    directEndpoints: List<String> = emptyList(),
): List<String> {
    val raw = buildList {
        addAll(directEndpoints)
        for (route in environment.routes) {
            if (route.kind != RouteKind.Ssh) add(route.baseUrl)
        }
        for (route in environment.candidateRoutes()) {
            if (route.kind != RouteKind.Ssh) add(route.baseUrl)
        }
        if (environment.ssh == null) {
            add(environment.baseUrl)
        }
    }
    val normalized = LinkedHashSet<String>()
    for (entry in raw) {
        val origin = normalizePeerOrigin(entry) ?: continue
        if (!isLoopbackPeerOrigin(origin)) {
            normalized += origin
        }
    }
    return normalized.sortedWith(
        compareBy<String> { peerOriginPriority(it) },
    )
}

/** Normalizes a user-typed or saved URL to `scheme://host[:port]`, returning null for invalid or non-http(s) URLs. */
fun normalizePeerOrigin(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
    val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
    val defaultPort = if (scheme == "https") 443 else 80
    val portPart = if (uri.port in 1..65535 && uri.port != defaultPort) ":${uri.port}" else ""
    val formattedHost = if (":" in host && !host.startsWith("[")) "[$host]" else host
    return "$scheme://$formattedHost$portPart"
}

private fun isLoopbackPeerOrigin(origin: String): Boolean {
    val host = runCatching { URI(origin).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return true
    if (host == "localhost" || host == "::1" || host == "[::1]" || host.endsWith(".localhost")) return true
    if (host.startsWith("127.")) return true
    return false
}

private fun isTailscaleHost(host: String): Boolean {
    val clean = host.trim().lowercase(Locale.ROOT)
    if (clean.endsWith(".ts.net")) return true
    val parts = clean.split('.')
    if (parts.size != 4) return false
    val a = parts[0].toIntOrNull() ?: return false
    val b = parts[1].toIntOrNull() ?: return false
    val c = parts[2].toIntOrNull() ?: return false
    val d = parts[3].toIntOrNull() ?: return false
    if (a !in 0..255 || b !in 0..255 || c !in 0..255 || d !in 0..255) return false
    // CGNAT 100.64.0.0/10 used by Tailscale.
    return a == 100 && b in 64..127
}

private fun peerOriginPriority(origin: String): Int {
    val uri = runCatching { URI(origin) }.getOrNull() ?: return 99
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
    val tailnet = isTailscaleHost(host)
    return when {
        scheme == "https" && tailnet -> 0
        scheme == "https" -> 1
        scheme == "http" && tailnet -> 2
        else -> 3
    }
}
