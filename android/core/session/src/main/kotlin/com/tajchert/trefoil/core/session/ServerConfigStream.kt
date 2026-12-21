/* Provider delta merge adapted from T3 Code's `applyServerProviderDeltas` (packages/contracts/src/server.ts, MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.HostPressure
import com.tajchert.trefoil.core.model.HostPressureAgent
import com.tajchert.trefoil.core.model.HostPressureKind
import com.tajchert.trefoil.core.model.HostPressureLevel
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ProviderCommandCatalog
import com.tajchert.trefoil.core.model.ProviderSkill
import com.tajchert.trefoil.core.model.ProviderSlashCommand
import com.tajchert.trefoil.core.model.ProviderWorkspaceCommandSnapshot
import com.tajchert.trefoil.core.protocol.objects
import com.tajchert.trefoil.core.protocol.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * `subscribeServerConfig` opt-ins of T3 mobile (#35072): providers without per-cwd `workspaceSnapshots`,
 * provider changes as `providerStatusDeltas` (which preserve `slashCommands` and `skills` across deltas),
 * `omitKeybindings` (Trefoil has no keybinding UI), and `hostPressure`. All are `Schema.optional`; older
 * servers drop unknown keys and send the full shape.
 *
 * Compact encodings (53262fd9d93, see protocol/CONFIG_SHELL_OPT_INS.md), all rebuilt by [ConfigStreamNormalizer]:
 * `modelCapabilityProfiles` (repeated option descriptors once per stream event), `sparseSettings` with
 * `settingsDefaultsDigest` (settings without their defaults, patched with `settingsPatched`; the server sends them only
 * when the digest equals its own, so other defaults keep full settings), `checkStampDeltas` (check-time-only provider
 * refreshes as `checkStampsUpdated`) and `discoveryDeltas` (late discovery as `discoveryUpdated`, not a full snapshot).
 */
internal val SERVER_CONFIG_SUBSCRIPTION_INPUT: JsonObject = buildJsonObject {
    put("workspaceSnapshotsOnDemand", true)
    put("providerStatusDeltas", true)
    put("omitKeybindings", true)
    put("hostPressure", true)
    put("modelCapabilityProfiles", true)
    put("sparseSettings", true)
    put("settingsDefaultsDigest", SERVER_SETTINGS_DEFAULTS_DIGEST)
    put("checkStampDeltas", true)
    put("discoveryDeltas", true)
}

/**
 * T3 `HostPressure` of a `hostPressureUpdated` payload or a snapshot's `hostPressure`, leniently: unknown levels read
 * as `none` (additive wire), unreadable agents are skipped, and a payload without any level is not a pressure at all.
 */
internal fun parseHostPressure(value: JsonElement?): HostPressure? {
    val pressure = value as? JsonObject ?: return null
    fun level(key: String) = when ((pressure[key] as? JsonPrimitive)?.contentOrNull) {
        "severe" -> HostPressureLevel.Severe
        "elevated" -> HostPressureLevel.Elevated
        else -> HostPressureLevel.None
    }
    if (listOf("memory", "cpu", "io", "disk").none { pressure[it] is JsonPrimitive }) return null
    val agents = pressure.objects("heaviestAgents").mapNotNull { agent ->
        val name = agent.string("agent").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        HostPressureAgent(
            threadId = (agent["threadId"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.takeIf { it.isNotBlank() },
            agent = name,
            memoryBytes = (agent["memoryBytes"] as? JsonPrimitive)?.longOrNull ?: 0L,
            cpuCores = (agent["cpuCores"] as? JsonPrimitive)?.doubleOrNull,
        )
    }
    val since = (pressure["severeSince"] as? JsonObject)?.let { episodes ->
        HostPressureKind.entries.mapNotNull { kind -> (episodes[kind.wire] as? JsonPrimitive)?.longOrNull?.let { kind to it } }.toMap()
    }
    return HostPressure(level("memory"), level("cpu"), level("io"), level("disk"),
        diskFreeBytes = (pressure["diskFreeBytes"] as? JsonPrimitive)?.longOrNull, heaviestAgents = agents, severeSince = since)
}

/** The provider lists a `providerStatusDeltas` entry may leave out when they equal the last list sent. */
private val PROVIDER_DELTA_LISTS = listOf("models", "slashCommands", "skills")

/**
 * T3 `applyServerProviderDeltas`: each delta (every provider, in order) takes the lists it leaves out from the provider
 * with its `instanceId` in [previous]. A provider whose `models` neither the delta nor [previous] holds cannot be
 * rebuilt and is dropped, like an unreadable one; Trefoil reads no slash commands or skills, so their absence is kept.
 */
internal fun applyProviderDeltas(previous: List<JsonObject>, deltas: List<JsonObject>): List<JsonObject> {
    val held = previous.associateBy { it.string("instanceId") }
    return deltas.mapNotNull { delta ->
        val base = held[delta.string("instanceId")]
        val restored = PROVIDER_DELTA_LISTS.mapNotNull { key -> if (key in delta) null else base?.get(key)?.let { key to it } }
        val provider = if (restored.isEmpty()) delta else JsonObject(delta + restored)
        provider.takeIf { it["models"] is JsonArray }
    }
}

/**
 * Client-side config event made by [ConfigStreamNormalizer] from `checkStampsUpdated`: `payload.providers` are full
 * providers whose check times moved, replacing the held ones with the same `instanceId`. Never sent by a server.
 */
internal const val PROVIDER_CHECK_STAMPS_EVENT = "trefoil.providerCheckStamps"

/** [previous] with each provider of [replacements] swapped in by `instanceId`; others (and the order) stay. */
internal fun replaceProviders(previous: List<JsonObject>, replacements: List<JsonObject>): List<JsonObject> {
    val byInstance = replacements.associateBy { it.string("instanceId") }
    return previous.map { byInstance[it.string("instanceId")] ?: it }
}

/** The providers of a config stream event, or null when it carries none: a snapshot's, or a provider status event's. */
internal fun streamProviders(event: JsonObject, previous: List<JsonObject>): List<JsonObject>? {
    fun list(value: JsonElement?) = (value as? JsonArray)?.mapNotNull { it as? JsonObject }
    return when (event.string("type")) {
        "snapshot" -> list((event["config"] as? JsonObject)?.get("providers"))
        "providerStatuses" -> list((event["payload"] as? JsonObject)?.get("providers"))
        "providerStatusDeltas" -> list((event["payload"] as? JsonObject)?.get("providers"))?.let { applyProviderDeltas(previous, it) }
        PROVIDER_CHECK_STAMPS_EVENT -> list((event["payload"] as? JsonObject)?.get("providers"))?.let { replaceProviders(previous, it) }
        else -> null
    }
}

/**
 * [providers] without the check times a status refresh moves on its own (T3 `serverProviderCheckStamps`: the provider's,
 * its usage limits' and its version advisory's `checkedAt`), for telling a refresh apart from a catalog change.
 */
internal fun withoutCheckTimes(providers: List<JsonObject>): List<JsonObject> = providers.map { provider ->
    fun JsonObject.stripped() = JsonObject(this - "checkedAt")
    val nested = listOf("usageLimits", "versionAdvisory").mapNotNull { key -> (provider[key] as? JsonObject)?.let { key to it.stripped() } }
    JsonObject(provider - "checkedAt" + nested)
}

/** The model catalog of [providers]: models of each provider not explicitly disabled, with its runtime modes. */
internal fun catalogModels(providers: List<JsonObject>): List<ModelOption> =
    providers.filter { (it["enabled"] as? JsonPrimitive)?.booleanOrNull != false }.flatMap { provider ->
        val modes = supportedRuntimeModes(provider)
        provider.objects("models").map { catalogModelOption(provider.string("instanceId"), modes, it) }
    }

internal fun parseProviderSlashCommands(container: JsonObject): List<ProviderSlashCommand> =
    container.objects("slashCommands").mapNotNull { cmd ->
        val name = cmd.string("name").trim().removePrefix("/")
        if (name.isEmpty()) return@mapNotNull null
        val description = (cmd["description"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val inputHint = ((cmd["input"] as? JsonObject)?.get("hint") as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        ProviderSlashCommand(name = name, description = description, inputHint = inputHint)
    }.distinctBy { it.name.lowercase() }

internal fun parseProviderSkills(container: JsonObject): List<ProviderSkill> =
    container.objects("skills").mapNotNull { skill ->
        if ((skill["enabled"] as? JsonPrimitive)?.booleanOrNull == false) return@mapNotNull null
        if ((skill["userInvocable"] as? JsonPrimitive)?.booleanOrNull == false) return@mapNotNull null
        val name = skill.string("name").trim()
        if (name.isEmpty()) return@mapNotNull null
        val description = (skill["description"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val shortDescription = (skill["shortDescription"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val displayName = (skill["displayName"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val scope = (skill["scope"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        ProviderSkill(
            name = name,
            description = description,
            shortDescription = shortDescription,
            displayName = displayName,
            scope = scope,
            userInvocable = true,
        )
    }.distinctBy { it.name.lowercase() }

internal fun parseProviderWorkspaceSnapshots(
    provider: JsonObject,
    fetchedAtMillis: Long = System.currentTimeMillis(),
): Map<String, ProviderWorkspaceCommandSnapshot> =
    buildMap {
        provider.objects("workspaceSnapshots").forEach { snap ->
            val cwd = snap.string("cwd").trim()
            if (cwd.isEmpty()) return@forEach
            val checkedAt = (snap["checkedAt"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val pending = (snap["slashCommandsPending"] as? JsonPrimitive)?.booleanOrNull == true
            put(
                cwd,
                ProviderWorkspaceCommandSnapshot(
                    cwd = cwd,
                    checkedAt = checkedAt,
                    slashCommands = parseProviderSlashCommands(snap),
                    skills = parseProviderSkills(snap),
                    slashCommandsPending = pending,
                    fetchedAtMillis = fetchedAtMillis,
                ),
            )
        }
    }

/**
 * Slash commands and enabled user-invocable skills of each enabled provider in [providers], keyed by `instanceId`.
 * Preserves previously fetched per-cwd [ProviderWorkspaceCommandSnapshot] entries unless `workspaceRescannedAt` changed.
 */
internal fun catalogProviderCommands(
    providers: List<JsonObject>,
    existing: Map<String, ProviderCommandCatalog> = emptyMap(),
    fetchedAtMillis: Long = System.currentTimeMillis(),
): Map<String, ProviderCommandCatalog> =
    buildMap {
        providers.filter { (it["enabled"] as? JsonPrimitive)?.booleanOrNull != false }.forEach { provider ->
            val instanceId = provider.string("instanceId").trim()
            if (instanceId.isEmpty()) return@forEach
            val commands = parseProviderSlashCommands(provider)
            val skills = parseProviderSkills(provider)
            val rescannedAt = (provider["workspaceRescannedAt"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val prev = existing[instanceId]
            val incomingSnapshots = parseProviderWorkspaceSnapshots(provider, fetchedAtMillis)
            val retainedSnapshots = if (prev != null && prev.workspaceRescannedAt == rescannedAt) prev.workspaceSnapshots else emptyMap()
            val mergedSnapshots = retainedSnapshots + incomingSnapshots
            if (commands.isNotEmpty() || skills.isNotEmpty() || mergedSnapshots.isNotEmpty() || rescannedAt != null) {
                put(
                    instanceId,
                    ProviderCommandCatalog(
                        slashCommands = commands,
                        skills = skills,
                        workspaceSnapshots = mergedSnapshots,
                        workspaceRescannedAt = rescannedAt,
                    ),
                )
            }
        }
    }
