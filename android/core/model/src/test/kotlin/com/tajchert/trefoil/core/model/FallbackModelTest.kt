package com.tajchert.trefoil.core.model

import org.junit.Assert.*
import org.junit.Test

class FallbackModelTest {
    private val primary = ModelOption("one", "claude-sonnet")
    private val backup = ModelOption("two", "gemini-pro", aliases = listOf("default"),
        descriptors = listOf(ModelOptionDescriptor.Toggle("fastMode", "Fast")))
    private val full = UsageLimitWindow("weekly", "weekly", "Week", 100.0)
    private fun limits(vararg rows: UsageLimitWindow) = ProviderUsageLimits("2026-12-27T00:00:00Z", rows.toList())
    private val one = ProviderInstance("one", "claudeAgent", installed = true, usageLimits = limits(full))
    private val two = ProviderInstance("two", "antigravity", installed = true)
    private val base = ClientState(
        providers = listOf(one, two), models = listOf(primary, backup),
        defaultModelSelection = ModelDefault("one", primary.model),
        serverSettings = ServerSettingsState(
            fallbackModelSelection = ModelDefault("two", "default", mapOf("fastMode" to false, "invalid" to "x")),
        ),
    )

    @Test fun onlyAnAvailableFallbackIsUsedAndOptionsAreValidated() {
        val resolved = base.newThreadSettings(null)
        assertEquals(backup, resolved.model)
        assertEquals(mapOf("fastMode" to false), resolved.options)
        listOf(
            two.copy(installed = false), two.copy(installed = null), two.copy(enabled = false),
            two.copy(authStatus = "unauthenticated"), two.copy(availability = "unavailable"),
            two.copy(usageLimits = limits(full)),
        ).forEach { unavailable ->
            assertEquals(primary, base.copy(providers = listOf(one, unavailable)).newThreadSettings(null).model)
        }
        assertEquals(primary, base.copy(models = listOf(primary)).newThreadSettings(null).model)
        assertEquals(primary, base.copy(providers = listOf(two)).newThreadSettings(null).model)
    }

    @Test fun overridesAndProviderDisablesAreProjectScoped() {
        val state = base.copy(
            serverSettings = base.serverSettings.copy(disabledProjectProviders = mapOf("a" to setOf("two"))),
        )
        assertEquals(primary, state.newThreadSettings("a").model)
        assertEquals(backup, state.newThreadSettings("b").model)
        val automatic = base.copy(
            defaultModelSelection = ModelDefault("two", "default"),
            serverSettings = ServerSettingsState(automaticModelProjects = setOf("a")),
        )
        assertEquals(primary, automatic.newThreadSettings("a").model)
        assertEquals(backup, automatic.newThreadSettings("b").model)
    }

    @Test fun softExpiredAndUnrelatedLimitsDoNotSwitchModels() {
        val reset = "1970-01-01T00:00:01Z"
        val expired = one.copy(usageLimits = limits(full.copy(resetsAt = reset)))
        assertTrue(expired.exhaustedFor("sonnet", 999))
        assertFalse(expired.exhaustedFor("sonnet", 1000))
        val other = limits(
            full.copy(overageAllowed = true), full.copy(usedPercent = 99.9),
            full.copy(modelIds = listOf("other")), full.copy(providerIds = listOf("other")),
            full.copy(modelIds = emptyList()), full.copy(id = "seven_day_opus"),
        )
        assertFalse(one.copy(usageLimits = other).exhaustedFor("claude-sonnet", 0))
        assertTrue(one.copy(usageLimits = other).exhaustedFor("claude-opus", 0))
        assertTrue(one.copy(usageLimits = other).exhaustedFor("other/model", 0))
    }

    @Test fun onlyPoolsForTheSelectedModelCount() {
        fun exhausted(driver: String, model: String, vararg rows: UsageLimitWindow) =
            one.copy(driver = driver, usageLimits = limits(*rows)).exhaustedFor(model, 0)
        val remaining = full.copy(usedPercent = 42.0)
        assertFalse(exhausted("codex", "gpt", full.copy(id = "individual"), remaining.copy(id = "primary")))
        assertFalse(exhausted("claudeAgent", "opus", full.copy(id = "monthly_spend"), remaining.copy(id = "seven_day")))
        assertFalse(exhausted("cursor", "composer", full.copy(id = "apiPercentUsed"), remaining.copy(id = "autoPercentUsed")))
        assertTrue(exhausted("cursor", "gpt", full.copy(id = "apiPercentUsed"), remaining.copy(id = "autoPercentUsed")))
        assertTrue(exhausted("cursor", "auto", full.copy(id = "totalPercentUsed")))
        assertFalse(exhausted("opencode", "other/model", full.copy(id = "go_daily")))
        assertTrue(exhausted("opencode", "opencode-go/model", full.copy(id = "go_daily")))
        assertFalse(exhausted("antigravity", "gemini-pro", full.copy(id = "3p-weekly")))
        assertTrue(exhausted("antigravity", "claude-sonnet", full.copy(id = "3p-weekly")))
    }
}
