/* Adapted from T3 Code `providerInstance.ts` `withProviderUsageAccess` and `usageAccess.ts` (MIT, see protocol/T3-LICENSE.txt). */
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.UsageAccessAnswer
import kotlinx.serialization.json.*

/**
 * `settings.providerInstances` of a server settings object, keyed by instance id; null when [settings] is absent or
 * does not contain a `providerInstances` object (not loaded or partial settings update). Entries may carry driver
 * `config`: keep them in memory only and never log them.
 */
internal fun providerInstanceSettings(settings: JsonObject?): Map<String, JsonObject>? {
    if (settings == null || "providerInstances" !in settings) return null
    val instances = settings["providerInstances"] as? JsonObject ?: return null
    return instances.mapNotNull { (id, value) -> (value as? JsonObject)?.let { id to it } }.toMap()
}

/** Instances whose `usageAccess` is "allowed" or "denied"; an unknown value reads as unanswered. */
internal fun usageAccessAnswers(instances: Map<String, JsonObject>): Map<String, String> =
    instances.mapNotNull { (id, instance) ->
        (instance["usageAccess"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it == "allowed" || it == "denied" }?.let { id to it }
    }.toMap()

/** The instance as saved with the user's answer on it; a default instance without an entry becomes `{driver, usageAccess}`. */
internal fun withUsageAccess(saved: JsonObject?, answer: UsageAccessAnswer): JsonObject = buildJsonObject {
    (saved ?: buildJsonObject { put("driver", answer.driver) }).forEach { (key, value) -> if (key != "usageAccess") put(key, value) }
    put("usageAccess", if (answer.allowed) "allowed" else "denied")
}

/** `server.updateSettings` payload that saves [instance] over its saved entry (an `upsert` rewrites the whole instance). */
internal fun usageAccessPayload(instanceId: String, instance: JsonObject): JsonObject = buildJsonObject {
    put("patch", buildJsonObject {})
    put("providerInstanceMutation", buildJsonObject {
        put("operation", "upsert"); put("instanceId", instanceId); put("instance", instance)
    })
}
