package com.tajchert.trefoil.core.model

import java.time.Instant

// Adapted from T3 Code packages/shared/src/usageLimits.ts (MIT; see protocol/T3-LICENSE.txt).
internal fun List<ModelOption>.resolveDefaultModel(selection: ModelDefault): ModelOption? =
    firstOrNull { it.instanceId == selection.instanceId && it.model == selection.model }
        ?: firstOrNull { it.instanceId == selection.instanceId && selection.model in it.aliases }

/** Only seeds an unedited new draft. Explicit choices and threads already in progress never switch. */
internal fun ClientState.fallbackForNewThread(
    primary: ModelOption?,
    eligible: List<ModelOption>,
    now: Long = System.currentTimeMillis(),
): Pair<ModelOption, ModelDefault>? {
    val fallback = serverSettings.fallbackModelSelection ?: return null
    primary ?: return null
    val original = providers.firstOrNull { it.instanceId == primary.instanceId } ?: return null
    if (!original.exhaustedFor(primary.model, now)) return null
    val alternate = providers.firstOrNull { it.instanceId == fallback.instanceId } ?: return null
    if (!alternate.enabled || alternate.installed != true || alternate.authStatus == "unauthenticated" ||
        alternate.availability == "unavailable" || alternate.driver == "grok"
    ) return null
    val model = eligible.resolveDefaultModel(fallback) ?: return null
    return if (alternate.exhaustedFor(model.model, now)) null else model to fallback
}

private val scopeSeparators = Regex("[^a-z0-9]+")

/** A provider can have several separate allowance pools; only a hard limit on this model counts. */
internal fun ProviderInstance.exhaustedFor(model: String, now: Long): Boolean {
    val windows = usageLimits?.windows ?: return false
    fun blocked(window: UsageLimitWindow): Boolean {
        if (window.overageAllowed || window.usedPercent < 100.0) return false
        if (window.modelIds != null && model !in window.modelIds) return false
        if (window.providerIds != null && model.substringBefore('/') !in window.providerIds) return false
        val reset = window.resetsAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
        return reset == null || reset > now
    }
    return when (driver) {
        "codex" -> {
            val hasPlan = windows.any { it.id == "primary" || it.id == "secondary" }
            windows.any { (!hasPlan || it.id != "individual") && blocked(it) }
        }
        "claudeAgent" -> {
            val hasPlan = windows.any { it.id == "five_hour" || it.id == "seven_day" }
            val token = model.lowercase().replace(scopeSeparators, "_")
            windows.any {
                (!hasPlan || it.id != "monthly_spend") &&
                    (!it.id.startsWith("seven_day_") || token.contains(it.id.removePrefix("seven_day_"))) && blocked(it)
            }
        }
        "cursor" -> {
            val api = windows.filter { it.id == "apiPercentUsed" }
            val auto = windows.filter { it.id == "autoPercentUsed" }
            val shared = (api.isEmpty() || auto.isEmpty()) && windows.any { it.id == "totalPercentUsed" && blocked(it) }
            val canUseAuto = model.startsWith("auto") || model.startsWith("default") ||
                model.startsWith("grok") || model.startsWith("composer")
            shared || (api.any(::blocked) && (!canUseAuto || auto.any(::blocked)))
        }
        "antigravity" -> windows.any {
            val matches = when {
                model.startsWith("gemini-") -> !it.id.startsWith("3p-")
                model.startsWith("claude-") || model.startsWith("gpt-") -> !it.id.startsWith("gemini-")
                else -> true
            }
            matches && blocked(it)
        }
        "opencode" -> windows.any { (!it.id.startsWith("go_") || model.startsWith("opencode-go/")) && blocked(it) }
        else -> windows.any(::blocked)
    }
}
