/* Secret request rules adapted from T3 Code contracts `secretRequest.ts` and client-runtime `secretRequest.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

import java.net.URI

/** T3 `OrchestrationV2SecretRequestStatus`. */
enum class SecretRequestStatus { Pending, Saved, Declined, Cancelled }

/** One input field of a multi-value `secret_request` card. `secret == false` renders plaintext (e.g. username/email). */
data class SecretRequestField(
    val name: String,
    val label: String,
    val placeholder: String? = null,
    val secret: Boolean = true,
)

/**
 * An agent asked the user for a secret (login, token, password, PIN, etc.) via T3 `request_secret` (`secret_request`).
 * [inherited]: the item reached this thread from a fork (projected visibility other than `local`), so only the original
 * thread can answer.
 */
data class SecretRequest(
    val itemId: String,
    val threadId: String,
    val label: String,
    val reason: String = "",
    val url: String? = null,
    val placeholder: String? = null,
    /** `"file"` when the server writes the secret to a private file readable by the agent's commands for 24h. */
    val delivery: String? = null,
    val fields: List<SecretRequestField>? = null,
    val status: SecretRequestStatus,
    val inherited: Boolean = false,
) {
    /** Whether this card is still waiting for the user to answer in this thread. */
    val actionable: Boolean get() = status == SecretRequestStatus.Pending && !inherited
}

/** User answer sent over `secrets.answerRequest`. */
sealed interface SecretRequestAnswer {
    /** Single-value card answer. */
    data class SaveSecret(val secret: String) : SecretRequestAnswer {
        override fun toString() = "SaveSecret(secret=<redacted>)"
    }
    /** Multi-field card answer keyed by [SecretRequestField.name]. */
    data class SaveValues(val values: Map<String, String>) : SecretRequestAnswer {
        override fun toString() = "SaveValues(keys=${values.keys})"
    }
    /** User declined to provide the secret. */
    data object Decline : SecretRequestAnswer
}

/** Server refused a secret request answer with a safe user-facing message (never containing the typed secret). */
class SecretRequestRefused(message: String) : IllegalStateException(message)

/** Safe http(s) page a secret request card may open. */
data class SecretRequestLink(val href: String, val host: String)

private val REASON_LINK_REGEX = Regex(
    """`(https?://[^`\s]+)`|<(https?://[^>\s]+)>|\]\((https?://(?:[^()\s]|\([^()\s]*\))+)\)|(https?://[^\s<>"'`\[\]]+)""",
    RegexOption.IGNORE_CASE,
)

private val TRAILING_EMPHASIS_REGEX = Regex("""(\*{1,3}|_{1,3})$""")

private class EmphasisPatterns(val opener: Regex, val closed: Regex)

private val EMPHASIS_PATTERNS = listOf("*", "**", "***", "_", "__", "___").associateWith { run ->
    val escaped = Regex.escape(run)
    EmphasisPatterns(
        opener = Regex("""(?:^|[\s(*_])$escaped(?=\S|$)"""),
        closed = Regex("""\S$escaped(?:[\s.,;:!?)]|$)"""),
    )
}

/** Only http(s) with a non-empty host, so an agent cannot make the card open another scheme. */
fun parseSecretRequestPageUrl(raw: String): SecretRequestLink? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()
    val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
    if (scheme != "http" && scheme != "https") return null
    val normalizedHost = if (uri.port != -1) "$host:${uri.port}" else host
    return SecretRequestLink(href = uri.toASCIIString(), host = normalizedHost)
}

private fun trimTrailingPunctuation(link: String): String {
    var end = link.length
    while (end > 0 && link[end - 1] in ".,;:!?)") {
        val kept = link.substring(0, end)
        if (link[end - 1] == ')' && kept.count { it == '(' } > kept.count { it == ')' } - 1) break
        end -= 1
    }
    return link.substring(0, end)
}

private fun trimTrailingEmphasis(link: String, before: String): String {
    val run = TRAILING_EMPHASIS_REGEX.find(link)?.groupValues?.getOrNull(1) ?: return link
    val patterns = EMPHASIS_PATTERNS[run] ?: return link
    val opener = patterns.opener.findAll(before).lastOrNull() ?: return link
    val afterOpener = before.substring(opener.range.last + 1)
    val closed = patterns.closed.containsMatchIn(afterOpener)
    return if (closed) link else trimTrailingPunctuation(link.dropLast(run.length))
}

private fun extractSingleReasonLink(reason: String): String? {
    if (reason.isBlank()) return null
    val links = linkedSetOf<String>()
    for (match in REASON_LINK_REGEX.findAll(reason)) {
        val ticked = match.groupValues[1].takeIf { it.isNotEmpty() }
        val angled = match.groupValues[2].takeIf { it.isNotEmpty() }
        val target = match.groupValues[3].takeIf { it.isNotEmpty() }
        val bare = match.groupValues[4].takeIf { it.isNotEmpty() }
        val candidate = if (bare == null) {
            ticked ?: angled ?: target ?: ""
        } else {
            val before = reason.substring(0, match.range.first)
            var current = trimTrailingPunctuation(bare)
            while (true) {
                val next = trimTrailingEmphasis(current, before)
                if (next == current) break
                current = next
            }
            current
        }
        if (candidate.isNotEmpty()) {
            links += parseSecretRequestPageUrl(candidate)?.href ?: candidate
        }
    }
    return links.singleOrNull()
}

/** The http(s) link from `request.url`, or the one distinct http(s) link in `request.reason`. */
fun secretRequestLink(request: SecretRequest): SecretRequestLink? {
    val raw = request.url?.takeIf { it.isNotBlank() } ?: extractSingleReasonLink(request.reason) ?: return null
    return parseSecretRequestPageUrl(raw)
}
