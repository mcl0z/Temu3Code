package com.tajchert.trefoil.ui

import androidx.compose.ui.graphics.Color
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.UsageLimitWindow
import kotlinx.serialization.json.Json

/** How fast a limit window is being used up; the color of its arc. */
internal enum class LimitPace { OnPace, TooFast, Reached }

/** One ring of the thread-list limit indicator: the tightest or explicitly chosen window of one provider. */
internal data class LimitArc(val instanceId: String, val driver: String, val label: String, val window: UsageLimitWindow, val pace: LimitPace) {
    val remainingPercent: Int get() = window.remainingPercent
}

/**
 * User choice for one ring of the concentric header indicator.
 * [windowId] == null tracks the provider's tightest account-wide window automatically;
 * non-null pins a specific [UsageLimitWindow.id] (including model-scoped windows).
 */
internal data class LimitRingSlot(
    val instanceId: String,
    val windowId: String? = null,
)

/** Selectable option shown in the concentric ring picker. */
internal data class LimitRingOption(
    val slot: LimitRingSlot,
    val providerName: String,
    val driver: String,
    val windowLabel: String?,
    val arc: LimitArc,
)

private const val LIMIT_RING_CUSTOM_MARKER = "ring:custom"
private const val LIMIT_RING_ENTRY_PREFIX = "ring:slot:"
private const val LIMIT_RING_WINDOW_SEP = "::"

internal fun isCustomLimitRingEntry(entry: String): Boolean =
    entry == LIMIT_RING_CUSTOM_MARKER || entry.startsWith(LIMIT_RING_ENTRY_PREFIX)

internal fun hasCustomLimitRings(order: List<String>): Boolean = LIMIT_RING_CUSTOM_MARKER in order

private fun encodeLimitRingSlot(slot: LimitRingSlot): String {
    val win = slot.windowId?.trim()?.takeIf { it.isNotEmpty() }
    return if (win == null) "$LIMIT_RING_ENTRY_PREFIX${slot.instanceId}"
    else "$LIMIT_RING_ENTRY_PREFIX${slot.instanceId}$LIMIT_RING_WINDOW_SEP$win"
}

private fun decodeLimitRingSlot(entry: String): LimitRingSlot? {
    if (!entry.startsWith(LIMIT_RING_ENTRY_PREFIX)) return null
    val raw = entry.removePrefix(LIMIT_RING_ENTRY_PREFIX)
    if (raw.isBlank()) return null
    val parts = raw.split(LIMIT_RING_WINDOW_SEP, limit = 2)
    val instanceId = parts[0].trim().takeIf { it.isNotEmpty() } ?: return null
    val windowId = parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    return LimitRingSlot(instanceId = instanceId, windowId = windowId)
}

/**
 * Explicit concentric-ring slots stored inside [order], outermost first.
 * Returns null when the user is on the automatic provider-order mode.
 */
internal fun decodeLimitRingSlots(order: List<String>): List<LimitRingSlot>? {
    if (!hasCustomLimitRings(order)) return null
    return order.mapNotNull(::decodeLimitRingSlot).distinct().take(MaxLimitRings)
}

/**
 * Updates custom concentric-ring slots inside [saved] while keeping the provider card order untouched.
 * Passing [slots] == null clears custom slots and returns to automatic mode.
 */
internal fun withCustomLimitRingSlots(saved: List<String>, slots: List<LimitRingSlot>?): List<String> {
    val base = saved.filterNot(::isCustomLimitRingEntry)
    if (slots == null) return base
    return base + LIMIT_RING_CUSTOM_MARKER + slots.distinct().take(MaxLimitRings).map(::encodeLimitRingSlot)
}

/**
 * Without a reset time or duration the pace is unknown, and only the share left (30% or less) can warn. In the first
 * [PaceTrustElapsedShare] of a window a little use already reads as ahead of pace, so the share left decides there too.
 */
internal fun limitPace(window: UsageLimitWindow, now: Long): LimitPace {
    if (window.remainingPercent == 0) return LimitPace.Reached
    val elapsed = usageElapsedShare(window, now)?.takeIf { it >= PaceTrustElapsedShare }
    val tooFast = if (elapsed != null) window.usedPercent - elapsed * 100 > 5 else window.remainingPercent <= 30
    return if (tooFast) LimitPace.TooFast else LimitPace.OnPace
}

private const val PaceTrustElapsedShare = 0.1

internal fun LimitPace.color(c: TrefoilColors): Color = when (this) {
    LimitPace.OnPace -> c.green
    LimitPace.TooFast -> c.amber
    LimitPace.Reached -> c.red
}

internal fun limitPaceLabel(pace: LimitPace): String = when (pace) {
    LimitPace.OnPace -> l10n("on pace", "进度正常")
    LimitPace.TooFast -> l10n("too fast", "消耗过快")
    LimitPace.Reached -> l10n("limit reached", "已达上限")
}

// Mirrors T3 `windowLimitsModel` in apps/server/src/provider/claudeUsageLimits.ts (MIT; see protocol/T3-LICENSE.txt).
internal fun isModelScopedWindow(driver: String, window: UsageLimitWindow): Boolean =
    driver == "claudeAgent" && window.id.startsWith("seven_day_")

/**
 * The account-wide window with the least left (5h or weekly, whichever is closer to running out); null for a disabled
 * provider or one without such a window. Windows that already reset are stale, so they only count when all have.
 */
internal fun providerLimitArc(provider: ProviderInstance, now: Long): LimitArc? {
    if (!provider.enabled) return null
    val candidates = provider.usageLimits?.windows.orEmpty()
        .filter { it.usedPercent.isFinite() && !isModelScopedWindow(provider.driver, it) }
    val current = candidates.filter { window -> resetMillis(window)?.let { it >= now } ?: true }
    // Equal shares go to the shorter window, then to server order.
    val window = current.ifEmpty { candidates }
        .minWithOrNull(compareBy<UsageLimitWindow> { it.remainingPercent }.thenBy { it.windowDurationMins ?: Int.MAX_VALUE })
        ?: return null
    return LimitArc(provider.instanceId, provider.driver, providerDisplayName(provider), window, limitPace(window, now))
}

/**
 * Resolves a [LimitArc] for [provider]: [windowId] == null selects the tightest account-wide window,
 * while a specific [windowId] pins that exact window (including model-scoped windows).
 */
internal fun providerWindowLimitArc(provider: ProviderInstance, windowId: String?, now: Long): LimitArc? {
    if (!provider.enabled) return null
    if (windowId.isNullOrBlank()) return providerLimitArc(provider, now)
    val window = provider.usageLimits?.windows.orEmpty()
        .firstOrNull { it.id == windowId && it.usedPercent.isFinite() }
        ?: return null
    val providerName = providerDisplayName(provider)
    val windowTitle = window.label.trim()
    val fullLabel = if (windowTitle.isEmpty()) providerName else "$providerName · $windowTitle"
    return LimitArc(provider.instanceId, provider.driver, fullLabel, window, limitPace(window, now))
}

/** Providers that report limits: those named in [order] first, the rest in server order. */
internal fun orderLimitProviders(providers: List<ProviderInstance>, order: List<String>): List<ProviderInstance> {
    val rank = order.filterNot(::isCustomLimitRingEntry).distinct().withIndex().associate { it.value to it.index }
    return providers.filter { it.enabled && it.usageLimits != null }.sortedBy { rank[it.instanceId] ?: Int.MAX_VALUE }
}

/** Arcs in the user's order; index 0 is the outermost ring. */
internal fun limitArcs(providers: List<ProviderInstance>, order: List<String>, now: Long): List<LimitArc> {
    val customSlots = decodeLimitRingSlots(order)
    if (customSlots == null) {
        return orderLimitProviders(providers, order).mapNotNull { providerLimitArc(it, now) }
    }
    if (customSlots.isEmpty()) return emptyList()
    val enabledById = providers.filter { it.enabled }.associateBy { it.instanceId }
    val resolved = customSlots.mapNotNull { slot ->
        enabledById[slot.instanceId]?.let { provider -> providerWindowLimitArc(provider, slot.windowId, now) }
    }
    if (resolved.isEmpty() && customSlots.none { it.instanceId in enabledById }) {
        return orderLimitProviders(providers, order).mapNotNull { providerLimitArc(it, now) }
    }
    return resolved
}

/**
 * Effective slot bindings currently displayed by the concentric header indicator, outermost first.
 * In automatic mode, mirrors the active auto rings as provider-auto slots.
 */
internal fun effectiveLimitRingSlots(providers: List<ProviderInstance>, order: List<String>, now: Long): List<LimitRingSlot> {
    val customSlots = decodeLimitRingSlots(order)
    if (customSlots != null) {
        if (customSlots.isEmpty()) return emptyList()
        val enabledById = providers.filter { it.enabled }.associateBy { it.instanceId }
        val matching = customSlots.filter { slot ->
            val provider = enabledById[slot.instanceId] ?: return@filter false
            providerWindowLimitArc(provider, slot.windowId, now) != null
        }
        if (matching.isNotEmpty() || customSlots.any { it.instanceId in enabledById }) {
            return matching
        }
    }
    return orderLimitProviders(providers, order)
        .mapNotNull { providerLimitArc(it, now) }
        .take(MaxLimitRings)
        .map { LimitRingSlot(instanceId = it.instanceId, windowId = null) }
}

/**
 * All quota candidates the user can assign to a ring (auto-tightest when a provider has 2+ windows,
 * plus every finite reported window of each enabled provider).
 */
internal fun availableLimitRingOptions(providers: List<ProviderInstance>, order: List<String>, now: Long): List<LimitRingOption> = buildList {
    for (provider in orderLimitProviders(providers, order)) {
        val windows = provider.usageLimits?.windows.orEmpty().filter { it.usedPercent.isFinite() }
        if (windows.isEmpty()) continue
        val name = providerDisplayName(provider)
        if (windows.size >= 2) {
            providerLimitArc(provider, now)?.let { autoArc ->
                add(
                    LimitRingOption(
                        slot = LimitRingSlot(provider.instanceId, windowId = null),
                        providerName = name,
                        driver = provider.driver,
                        windowLabel = null,
                        arc = autoArc,
                    ),
                )
            }
        }
        for (window in windows) {
            val arc = providerWindowLimitArc(provider, window.id, now) ?: continue
            add(
                LimitRingOption(
                    slot = LimitRingSlot(provider.instanceId, windowId = window.id),
                    providerName = name,
                    driver = provider.driver,
                    windowLabel = window.label.trim().ifEmpty { window.id },
                    arc = arc,
                ),
            )
        }
    }
}

/**
 * The order to save after dragging `visibleIds[from]` to index [to]. Saved ids that are not on screen (providers of
 * another machine) are kept after the visible ones, and any custom ring slot entries are preserved.
 */
internal fun moveLimitOrder(saved: List<String>, visibleIds: List<String>, from: Int, to: Int): List<String> {
    val moved = visibleIds.toMutableList()
    if (from in moved.indices && to in moved.indices) moved.add(to, moved.removeAt(from))
    val baseSaved = saved.filterNot(::isCustomLimitRingEntry)
    val customEntries = saved.filter(::isCustomLimitRingEntry)
    return (moved + baseSaved).distinct() + customEntries
}

internal fun encodeLimitOrder(ids: List<String>): String = Json.encodeToString(ids)

/** Nothing saved or a corrupt value reads as no custom order. */
internal fun decodeLimitOrder(stored: String?): List<String> =
    if (stored == null) emptyList() else runCatching { Json.decodeFromString<List<String>>(stored) }.getOrDefault(emptyList())
