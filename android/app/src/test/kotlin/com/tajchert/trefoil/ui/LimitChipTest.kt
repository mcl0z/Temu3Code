package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.ProviderUsageLimits
import com.tajchert.trefoil.core.model.UsageLimitWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LimitChipTest {
    private fun provider(id: String, vararg used: Double, enabled: Boolean = true) = ProviderInstance(id, "codex", enabled = enabled,
        usageLimits = ProviderUsageLimits("", used.mapIndexed { i, u -> UsageLimitWindow("$id$i", "w", "Window $i", u) }))

    @Test fun picksTheMinimumRemainingAcrossProvidersAndWindows() {
        assertEquals(38, tightestLimitPercent(listOf(provider("a", 20.0, 30.0), provider("b", 62.0, 10.0))))
    }

    @Test fun ignoresDisabledProviders() {
        assertEquals(80, tightestLimitPercent(listOf(provider("a", 20.0), provider("off", 99.0, enabled = false))))
    }

    @Test fun ignoresClaudeModelScopedWeeklyWindows() {
        val claude = ProviderInstance("c", "claudeAgent", usageLimits = ProviderUsageLimits("", listOf(
            UsageLimitWindow("five_hour", "session", "Session", 40.0),
            UsageLimitWindow("seven_day", "weekly", "Weekly", 30.0),
            UsageLimitWindow("seven_day_fable", "weekly", "Weekly · Fable", 100.0),
        )))
        assertEquals(60, tightestLimitPercent(listOf(claude)))
        val fableOnly = claude.copy(usageLimits = ProviderUsageLimits("", listOf(UsageLimitWindow("seven_day_fable", "weekly", "Weekly · Fable", 100.0))))
        assertNull(tightestLimitPercent(listOf(fableOnly)))
    }

    @Test fun noWindowsMeansNoLimit() {
        assertNull(tightestLimitPercent(emptyList()))
        assertNull(tightestLimitPercent(listOf(ProviderInstance("a", "codex"), ProviderInstance("b", "codex", usageLimits = ProviderUsageLimits("")))))
        assertNull(tightestLimitPercent(listOf(provider("off", 90.0, enabled = false))))
    }

    @Test fun severityUsesTheLimitsTabThresholds() {
        assertEquals(LimitSeverity.Critical, limitSeverity(0))
        assertEquals(LimitSeverity.Critical, limitSeverity(10))
        assertEquals(LimitSeverity.Low, limitSeverity(11))
        assertEquals(LimitSeverity.Low, limitSeverity(30))
        assertEquals(LimitSeverity.Healthy, limitSeverity(31))
    }

    @Test fun descriptionNamesTheLowestLimitWhenKnown() {
        val arc = LimitArc("claude", "claudeAgent", "Claude", UsageLimitWindow("w", "five_hour", "5h", usedPercent = 62.0), LimitPace.OnPace)
        assertEquals("Limits and usage, Claude 38% left, on pace", limitArcsDescription(listOf(arc)))
        assertEquals("Limits and usage", limitArcsDescription(emptyList()))
    }

    @Test fun customLimitRingSlotsPickSpecificWindowsAndPreserveProviderOrder() {
        val claude = ProviderInstance(
            "claude-1",
            "claudeAgent",
            "Claude",
            usageLimits = ProviderUsageLimits(
                "",
                listOf(
                    UsageLimitWindow("five_hour", "session", "5h", 25.0),
                    UsageLimitWindow("seven_day", "weekly", "Weekly", 60.0),
                    UsageLimitWindow("seven_day_sonnet", "weekly", "Weekly · Sonnet", 85.0),
                ),
            ),
        )
        val codex = ProviderInstance(
            "codex-1",
            "codex",
            "Codex",
            usageLimits = ProviderUsageLimits(
                "",
                listOf(
                    UsageLimitWindow("session", "session", "5h", 10.0),
                    UsageLimitWindow("weekly", "weekly", "Weekly", 50.0),
                ),
            ),
        )
        val providers = listOf(claude, codex)
        val slots = listOf(
            LimitRingSlot("claude-1", "seven_day_sonnet"),
            LimitRingSlot("codex-1", null),
            LimitRingSlot("claude-1", "five_hour"),
        )
        val saved = withCustomLimitRingSlots(listOf("codex-1", "claude-1"), slots)
        // Provider card ordering ignores custom ring entries and keeps card order intact.
        assertEquals(listOf("codex-1", "claude-1"), orderLimitProviders(providers, saved).map { it.instanceId })
        assertEquals(slots, decodeLimitRingSlots(saved))

        val arcs = limitArcs(providers, saved, now = 0L)
        assertEquals(3, arcs.size)
        assertEquals("seven_day_sonnet", arcs[0].window.id)
        assertEquals(15, arcs[0].remainingPercent)
        assertEquals("weekly", arcs[1].window.id)
        assertEquals(50, arcs[1].remainingPercent)
        assertEquals("five_hour", arcs[2].window.id)
        assertEquals(75, arcs[2].remainingPercent)

        // Drag-reordering provider cards preserves custom ring slots.
        val reordered = moveLimitOrder(saved, listOf("codex-1", "claude-1"), from = 1, to = 0)
        assertEquals(listOf("claude-1", "codex-1"), orderLimitProviders(providers, reordered).map { it.instanceId })
        assertEquals(slots, decodeLimitRingSlots(reordered))

        // Assigning an already-bound slot to another ring swaps cleanly; clearing removes it.
        val swapped = assignLimitRingSlot(slots, ringIndex = 0, chosen = LimitRingSlot("codex-1", null))
        assertEquals(LimitRingSlot("codex-1", null), swapped[0])
        assertEquals(LimitRingSlot("claude-1", "seven_day_sonnet"), swapped[1])
        val cleared = assignLimitRingSlot(swapped, ringIndex = 1, chosen = null)
        assertEquals(2, cleared.size)

        // Switching to a machine whose providers don't match saved custom slots gracefully falls back to auto.
        val otherMachine = listOf(provider("other-machine", 35.0))
        val fallback = limitArcs(otherMachine, saved, now = 0L)
        assertEquals(1, fallback.size)
        assertEquals("other-machine", fallback[0].instanceId)
    }
}
