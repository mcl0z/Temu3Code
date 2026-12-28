package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import kotlinx.serialization.json.*

data class DatabaseSpace(val bytes: Long, val reclaimableBytes: Long, val incremental: Boolean, val canReclaim: Boolean = false)
data class CleanupSummary(val removed: Long, val kept: Long, val failed: Long, val bytesFreed: Long, val finishedAt: String)
data class UsagePriceStatus(val status: String, val knownModels: Int, val fetchedAt: String?)

private fun JsonObject.count(key: String): Long =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it >= 0 }
        ?: error("Invalid storage counter")

private fun JsonObject.textField(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun parseDatabaseSpace(value: JsonObject) = DatabaseSpace(
    value.count("databaseBytes"), value.count("reclaimableBytes"),
    (value["incrementalVacuumEnabled"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: error("Invalid database status"),
    value[if (value["incrementalVacuumEnabled"] == JsonPrimitive(true)) "canReclaimIncremental" else "canReclaim"] == JsonPrimitive(true),
)

internal fun parseCleanupSummary(value: JsonObject): CleanupSummary {
    val counts = value.getValue("counts").jsonObject
    return CleanupSummary(
        counts.count("removed"), counts.count("kept"), counts.count("failed"),
        if ("bytesFreed" in value) value.count("bytesFreed") else 0L,
        value.textField("finishedAt") ?: error("Missing cleanup timestamp"),
    )
}

internal fun parseUsagePriceStatus(value: JsonObject) = UsagePriceStatus(
    value.textField("status")?.takeIf { it in setOf("fresh", "cached", "unavailable") }
        ?: error("Invalid pricing status"),
    value.count("knownModels").also { require(it <= Int.MAX_VALUE) }.toInt(),
    value.textField("fetchedAt"),
)

// Dedicated editors bind these writes to an environment, a fresh value and the
// original connection. Never let an untyped preference callback bypass that path.
private val protectedHostKeys = HostField.entries.map { it.wire }.toSet()

internal fun ClientState.mayPatchSettings(keys: Set<String>): Boolean =
    connection == ConnectionStatus.Connected && shellLive && keys.isNotEmpty() && keys.all {
        when (it) {
            "telemetryTier" -> false
            in protectedHostKeys -> false
            "enablePreviewTunnel", "requireConnectDeviceApproval" -> canWriteAccess
            "autoUpdateProviders" -> canManageProviders
            else -> canWriteSettings
        }
    }

/**
 * T3 replaces a whole project entry, unlike top-level settings. Read immediately before writing
 * and retain unrelated and future keys. Only a null *intent* removes a field to restore inheritance.
 * The server preserves providerInstances on omission; never echo provider credentials in a patch.
 */
internal fun projectDefaultsPatch(live: JsonObject, changes: JsonObject): JsonObject {
    val overrides = live["projectSettingsOverrides"] as? JsonObject ?: error("Project defaults unavailable")
    val (projectId, change) = changes.entries.single()
    val fields = change.jsonObject
    require(projectId.isNotBlank() && fields.isNotEmpty() && fields.keys.all {
        it in setOf("defaultRuntimeMode", "defaultThreadEnvMode", "defaultModelSelection", "worktreeCleanup")
    })
    val previous = overrides[projectId]?.jsonObject.orEmpty()
    val next = previous.toMutableMap()
    for ((key, value) in fields) {
        if (value is JsonNull) next.remove(key) else next[key] = value
    }
    val encoded = if (next.isEmpty()) JsonNull else JsonObject(next - "providerInstances")
    return buildJsonObject { put("projectSettingsOverrides", buildJsonObject { put(projectId, encoded) }) }
}
