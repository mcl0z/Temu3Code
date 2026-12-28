package com.tajchert.trefoil.core.session

import java.time.Instant
import java.time.format.DateTimeParseException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Aggregates only. Process command lines and server error messages can contain secrets. */
data class ServerDiagnostics(
    val processCount: Int,
    val totalCpuPercent: Double,
    val totalRssBytes: Long,
    val readAt: Instant?,
)

internal fun parseServerDiagnostics(reply: JsonObject): ServerDiagnostics {
    fun invalid(): Nothing = throw IllegalArgumentException("Server process diagnostics unavailable")
    fun number(key: String): JsonPrimitive =
        (reply[key] as? JsonPrimitive)?.takeUnless { it.isString } ?: invalid()

    // Effect Option.None can also arrive as null from a legacy server.
    val error = reply["error"]
    if (error != null && error != JsonNull && (error as? JsonObject)?.get("_tag") != JsonPrimitive("None")) invalid()
    return ServerDiagnostics(
        processCount = number("processCount").intOrNull?.takeIf { it >= 0 } ?: invalid(),
        // This is the sum across processes, so multiple busy cores can exceed 100%.
        totalCpuPercent = number("totalCpuPercent").doubleOrNull?.takeIf { it.isFinite() && it >= 0 } ?: invalid(),
        totalRssBytes = number("totalRssBytes").longOrNull?.takeIf { it >= 0 } ?: invalid(),
        readAt = reply.diagnosticsTimestamp(),
    )
}

private fun JsonObject.diagnosticsTimestamp(): Instant? =
    (get("readAt") as? JsonPrimitive)?.takeIf { it.isString }?.content?.let {
        try { Instant.parse(it) } catch (_: DateTimeParseException) { null }
    }

/** Never retain trace paths, span names, identifiers, causes or log messages in client state. */
sealed interface ServerTraceDiagnostics {
    data object Missing : ServerTraceDiagnostics
    data object Unreadable : ServerTraceDiagnostics
    data class Summary(
        val recordCount: Long,
        val failureCount: Long,
        val interruptionCount: Long,
        val slowSpanCount: Long,
        val slowSpanThresholdMs: Long,
        val parseErrorCount: Long,
        val partial: Boolean,
        val readAt: Instant?,
    ) : ServerTraceDiagnostics
}

internal fun parseServerTraceDiagnostics(reply: JsonObject): ServerTraceDiagnostics {
    fun invalid(): Nothing = throw IllegalArgumentException("Invalid trace diagnostics")
    fun count(key: String) = (reply[key] as? JsonPrimitive)?.takeUnless { it.isString }
        ?.longOrNull?.takeIf { it >= 0L } ?: invalid()
    fun option(key: String): JsonElement? {
        val item = reply[key] ?: return null
        if (item == JsonNull) return null
        val option = item as? JsonObject ?: invalid()
        return when (option["_tag"]) {
            JsonPrimitive("None") -> null
            JsonPrimitive("Some") -> option["value"] ?: invalid()
            else -> invalid()
        }
    }

    val partial = when (option("partialFailure")) {
        null, JsonPrimitive(false) -> false
        JsonPrimitive(true) -> true
        else -> invalid()
    }
    val error = option("error")
    if (error != null && !partial) {
        return when ((error as? JsonObject)?.get("kind")) {
            JsonPrimitive("trace-file-not-found") -> ServerTraceDiagnostics.Missing
            else -> ServerTraceDiagnostics.Unreadable
        }
    }
    return ServerTraceDiagnostics.Summary(
        recordCount = count("recordCount"),
        failureCount = count("failureCount"),
        interruptionCount = count("interruptionCount"),
        slowSpanCount = count("slowSpanCount"),
        slowSpanThresholdMs = count("slowSpanThresholdMs"),
        parseErrorCount = count("parseErrorCount"),
        partial = partial,
        readAt = reply.diagnosticsTimestamp(),
    )
}
