package com.tajchert.trefoil.core.model

// Adapted from T3 Code (MIT): packages/shared/src/model.ts (getProviderOptionCurrentValue),
// packages/client-runtime/src/modelTraits.ts and state/threadExecution.ts (REASONING_EFFORT_OPTION_IDS).

/** T3 Fast mode: the boolean descriptor with this id. */
const val FAST_MODE_OPTION_ID = "fastMode"

const val SERVICE_TIER_OPTION_ID = "serviceTier"

// Adapted from T3 Code (MIT), shared/model.ts and client-runtime/modelTraits.ts.
// A tier is a provider choice, not a boolean. Never manufacture an unsupported tier.
fun ModelOptionChoice.speedTier(): String? = when {
    id == "default" -> null
    id == "ultrafast" || label == "Ultrafast" -> "ultrafast"
    id == "fast" || id == "priority" || label == "Fast" -> "fast"
    else -> null
}

private fun ModelOption.migrateOptions(options: ModelOptionValues): ModelOptionValues {
    if (options.isEmpty()) return options
    var result = options
    val tier = descriptor(SERVICE_TIER_OPTION_ID) as? ModelOptionDescriptor.Select
    val saved = options[SERVICE_TIER_OPTION_ID]
    if (tier != null && (saved == "fast" || saved == "priority" || (saved == null && options[FAST_MODE_OPTION_ID] == true)) &&
        tier.choices.none { it.id == saved }
    ) {
        val fast = tier.selectableChoices.firstOrNull { it.speedTier() == "fast" }
        if (fast != null) result = result + (tier.id to fast.id)
    }
    if (options["effort"] == "ultracode" && descriptor("ultracode") is ModelOptionDescriptor.Toggle) {
        result = result + ("effort" to "xhigh") + ("ultracode" to (options["ultracode"] ?: true))
    }
    return result
}

/** T3 `REASONING_EFFORT_OPTION_IDS` plus `thinking`: a select with one of these ids is the reasoning control. */
val REASONING_OPTION_IDS: Set<String> = setOf("reasoningEffort", "effort", "reasoning", "variant", "reasoning_effort", "thinking_level", "thought_level", "thinking")

/** T3 `variant`: a thread selection without an explicit variant has no known current value. */
const val VARIANT_OPTION_ID = "variant"

/**
 * Current value of [d] for this model (T3 `getProviderOptionCurrentValue`): the explicit value in
 * [explicit] (of the descriptor's type), else the descriptor's `currentValue`, else (select only) the
 * `isDefault` choice. A toggle with neither is null (unknown), not false; a select may also be null.
 * [threadSelection] true resolves a thread's stored selection, where a `variant` without an explicit
 * value is null, like upstream. Drafts keep the default resolution.
 */
fun ModelOption.resolvedOptionValue(d: ModelOptionDescriptor, explicit: ModelOptionValues, threadSelection: Boolean = false): Any? {
    val value = migrateOptions(explicit)[d.id]
    return when (d) {
        is ModelOptionDescriptor.Select -> value as? String
            ?: if (threadSelection && d.id == VARIANT_OPTION_ID) d.choices.find { it.id == "t3:default" }?.id
            else d.currentValue ?: d.choices.firstOrNull { it.isDefault }?.id
        is ModelOptionDescriptor.Toggle -> value as? Boolean ?: d.currentValue
    }
}

/**
 * True when this model offers [value] for option [id]: a selectable choice (prompt-injected values
 * such as "ultrathink" are never sent as options), or a Boolean for a toggle.
 */
fun ModelOption.offersOptionValue(id: String, value: Any): Boolean = when (val d = descriptor(id)) {
    is ModelOptionDescriptor.Select -> value is String && d.selectableChoices.any { it.id == value }
    is ModelOptionDescriptor.Toggle -> value is Boolean
    null -> false
}

/**
 * Throws [IllegalArgumentException] with a user-facing message when this model does not offer
 * [value] for option [id]; nothing should be sent then.
 */
fun ModelOption.requireOptionValue(id: String, value: Any) {
    val d = requireNotNull(descriptor(id)) { "$label has no option \"$id\"" }
    require(offersOptionValue(id, value)) { "${d.label} does not offer this value for $label" }
}

/** The entries of [options] this model offers; the rest are dropped (for example after a model change). */
fun ModelOption.validOptions(options: ModelOptionValues): ModelOptionValues = migrateOptions(options).filter { (id, value) -> offersOptionValue(id, value) }
