package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.StorageCleanupPolicy
import com.tajchert.trefoil.core.model.StorageRetentionRule
import com.tajchert.trefoil.core.model.WorktreeCleanupTrigger
import com.tajchert.trefoil.core.model.WorktreeKeepWhen
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/** Preserve omitted members on a partial update. Never treat a malformed value as permission to delete. */
internal fun parseStorageCleanupPolicy(raw: JsonElement?, fallback: StorageCleanupPolicy): StorageCleanupPolicy {
    if (raw == null) return fallback
    val settings = raw as? JsonObject ?: return StorageCleanupPolicy()
    val days = fallback.days.toMutableMap()
    for (rule in StorageRetentionRule.entries) {
        val value = settings[rule.wire] ?: continue
        val count = (value as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        when {
            value == JsonNull -> days[rule] = null
            count != null && count in rule.range -> days[rule] = count
            else -> days.remove(rule)
        }
    }
    val triggers = fallback.triggers.toMutableMap()
    for (trigger in WorktreeCleanupTrigger.entries) {
        val value = settings[trigger.wire] ?: continue
        val enabled = (value as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
        if (enabled == null) triggers.remove(trigger) else triggers[trigger] = enabled
    }
    val keep = settings["worktreeKeepWhen"]
    val protection = if (keep == null) fallback.keepWhen else WorktreeKeepWhen.entries.firstOrNull { keep == JsonPrimitive(it.wire) }
    return StorageCleanupPolicy(days, triggers, protection)
}
