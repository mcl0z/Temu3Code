package com.tajchert.trefoil.ui

import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.tajchert.trefoil.core.model.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UsageScreenTest {
    @get:Rule val compose = createComposeRule()
    private val state = ClientState(environment = SavedEnvironment("m", "Mac mini", "https://fixture.example", "fixture"), connection = ConnectionStatus.Connected, canReadUsage = true)
    private val offlineState = state.copy(connection = ConnectionStatus.Disconnected, canReadUsage = false)
    private val report = UsageReport(
        "m", UsageRange.Week, "2026-01-01", "2026-01-07", "UTC", "2026-01-07T12:00:00Z",
        totalCostUsd = 12.34, tokens = UsageTokens(uncachedInput = 1000, cachedInput = 200, output = 300), cacheSavingsUsd = 2.0,
        providers = listOf(UsageBreakdown("codex", costUsd = 10.0)),
        models = listOf(UsageBreakdown("codex", "model-fixture", costUsd = 10.0)),
        days = listOf(UsageDayTotal("2026-01-01", 2.34, 500), UsageDayTotal("2026-01-07", 10.0, 1000)),
        pricingStatus = "fresh",
    )

    @Test fun limitsShowWindowsNoticeAndAccessibleRemaining() {
        val providers = listOf(
            ProviderInstance("a", "codex", "Work", usageLimits = ProviderUsageLimits("2026-01-01T00:00:00Z", listOf(UsageLimitWindow("w", "session", "Session", 38.0)))),
            ProviderInstance("b", "claudeAgent", "Personal", usageLimits = ProviderUsageLimits("", unavailableReason = "unsupported")),
            ProviderInstance("c", "hidden", enabled = false, usageLimits = ProviderUsageLimits("")),
        )
        compose.setContent { TrefoilTheme { UsageScreen(state.copy(providers = providers), UsageUiState(limitsError = "Refresh failed"), {}, {}, {}, {}) } }
        compose.onNodeWithText("Work").assertExists()
        compose.onNodeWithText("Session").assertExists()
        compose.onNodeWithText("62% left").assertExists()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "62% left")).assertExists()
        compose.onNodeWithText("This account has no subscription limits.").assertExists()
        compose.onNodeWithText("Refresh failed").assertExists()
        compose.onNodeWithText("hidden").assertDoesNotExist()
    }

    @Test fun costShowsTotalsChartAndBreakdownsAndTokensSwitch() {
        compose.setContent { TrefoilTheme { UsageScreen(state, UsageUiState(reports = mapOf(UsageRange.Week to report)), {}, {}, {}, {}) } }
        compose.onNodeWithText("Cost").performClick()
        compose.onNodeWithText("$12.34").assertExists()
        compose.onNodeWithText("Estimated from model pricing").assertExists()
        compose.onNodeWithText("Cache saved $2.00").assertExists()
        compose.onNodeWithContentDescription("Daily cost, 7 days. Peak Wed, Jan 7: $10.00").assertExists()
        compose.onNodeWithText("Codex").assertExists()
        compose.onAllNodesWithText("$10.00 · 81%").assertCountEquals(2)
        compose.onNodeWithText("model-fixture").performScrollTo().assertExists()
        compose.onNodeWithText("Tokens").performClick()
        compose.onNodeWithText("1.5K").assertExists()
        compose.onNodeWithText("Input 1.2K · Output 300 · Cached 200").assertExists()
    }

    @Test fun repeatedSourceIssuesShowOncePerProviderAndStatusOnBothHistoryTabs() {
        val today = report.copy(
            range = UsageRange.Today, providers = emptyList(), models = emptyList(),
            sources = listOf(
                UsageSourceState("antigravity", "missing", "Instance A"),
                UsageSourceState("antigravity", "missing", "Instance B"),
                UsageSourceState("antigravity", "partial"),
                UsageSourceState("codex", "missing"),
                UsageSourceState("codex", "ok"),
            ),
        )
        val usage = UsageUiState(range = UsageRange.Today, reports = mapOf(UsageRange.Today to today))
        compose.setContent { TrefoilTheme { UsageScreen(state, usage, {}, {}, {}, {}) } }
        for (tab in listOf("Cost", "Tokens")) {
            compose.onNodeWithText(tab).performClick()
            compose.onAllNodesWithText("Antigravity usage: missing").assertCountEquals(1)
            compose.onNodeWithText("Antigravity usage: partial").assertExists()
            compose.onNodeWithText("Codex usage: missing").assertExists()
            compose.onNodeWithText("Codex usage: ok").assertDoesNotExist()
        }
    }

    @Test fun modelRowsWithColonsInDifferentPartsOfTheKeyBothRender() {
        val today = report.copy(
            range = UsageRange.Today, providers = emptyList(),
            models = listOf(UsageBreakdown("p:x", "m", 1.0), UsageBreakdown("p", "x:m", 2.0)),
        )
        val usage = UsageUiState(range = UsageRange.Today, reports = mapOf(UsageRange.Today to today))
        compose.setContent { TrefoilTheme { UsageScreen(state, usage, {}, {}, {}, {}) } }
        compose.onNodeWithText("Cost").performClick()
        compose.onNodeWithText("m").assertExists()
        compose.onNodeWithText("x:m").assertExists()
    }

    @Test fun rangeChipAndToolbarInvokeCallbacks() {
        var selected: UsageRange? = null
        var backs = 0
        var refreshes = 0
        compose.setContent { TrefoilTheme { UsageScreen(state, UsageUiState(), { backs++ }, { refreshes++ }, { selected = it }, {}) } }
        compose.onNodeWithText("Limits & usage").assertExists()
        compose.onNodeWithText("Mac mini").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Refresh usage").performClick()
        compose.onNodeWithText("Cost").performClick()
        compose.onNodeWithText("30 days").performClick()
        compose.runOnIdle { assertEquals(UsageRange.Month, selected); assertEquals(1, backs); assertEquals(1, refreshes) }
    }

    @Test fun permissionFailureExplainsRequiredScope() {
        compose.setContent { TrefoilTheme { UsageScreen(state, UsageUiState(failure = UsageFailure.NoPermission), {}, {}, {}, {}) } }
        compose.onNodeWithText("Cost").performClick()
        compose.onNodeWithText("This connection can't read usage. Pair again with a token that has diagnostics access.").assertExists()
        compose.onNodeWithText("Retry").assertDoesNotExist()
    }

    @Test fun failedReadCanRetryAndKeepsLastReport() {
        var retries = 0
        var usage by mutableStateOf(UsageUiState(failure = UsageFailure.Failed, failureMessage = "Fixture failure"))
        compose.setContent { TrefoilTheme { UsageScreen(state, usage, {}, {}, {}, { retries++ }) } }
        compose.onNodeWithText("Cost").performClick()
        compose.onNodeWithText("Fixture failure").assertExists()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(1, retries); usage = usage.copy(reports = mapOf(UsageRange.Week to report)) }
        compose.onNodeWithText("Fixture failure").assertExists()
        compose.onNodeWithText("$12.34").assertExists()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(2, retries) }
    }

    private fun limits(checked: java.time.Instant, vararg windows: UsageLimitWindow) = ProviderUsageLimits(checked.toString(), windows.toList())

    @Test fun reachedLimitShowsLimitReachedAndResetTime() {
        val reset = java.time.Instant.now().plusSeconds(40 * 60 + 30).toString()
        val providers = listOf(ProviderInstance("a", "claudeAgent", "Claude", usageLimits = limits(java.time.Instant.now(),
            UsageLimitWindow("s", "session", "5h", 100.0, reset), UsageLimitWindow("w", "weekly", "Weekly", 40.0))))
        compose.setContent { TrefoilTheme { UsageScreen(state.copy(providers = providers), UsageUiState(), {}, {}, {}, {}) } }
        compose.onNodeWithText("Limit reached").assertExists()
        compose.onNodeWithText("0% left").assertDoesNotExist()
        compose.onNodeWithText("Resets in 40m").assertExists()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Limit reached")).assertExists()
        compose.onNodeWithText("60% left").assertExists()
    }

    @Test fun sameCheckTimeIsShownOnceUnderTheList() {
        val checked = java.time.Instant.now().minusSeconds(150)
        val providers = listOf(
            ProviderInstance("a", "claudeAgent", "Claude", usageLimits = limits(checked, UsageLimitWindow("s", "session", "5h", 10.0))),
            ProviderInstance("b", "codex", "Codex", usageLimits = limits(checked, UsageLimitWindow("w", "weekly", "Weekly", 20.0))),
        )
        compose.setContent { TrefoilTheme { UsageScreen(state.copy(providers = providers), UsageUiState(), {}, {}, {}, {}) } }
        compose.onNodeWithText("All limits checked 2 min ago").assertExists()
        compose.onAllNodesWithText("Checked 2 min ago").assertCountEquals(0)
    }

    @Test fun differentCheckTimesStayOnEachCard() {
        val now = java.time.Instant.now()
        val providers = listOf(
            ProviderInstance("a", "claudeAgent", "Claude", usageLimits = limits(now.minusSeconds(150), UsageLimitWindow("s", "session", "5h", 10.0))),
            ProviderInstance("b", "codex", "Codex", usageLimits = limits(now.minusSeconds(630), UsageLimitWindow("w", "weekly", "Weekly", 20.0))),
        )
        compose.setContent { TrefoilTheme { UsageScreen(state.copy(providers = providers), UsageUiState(), {}, {}, {}, {}) } }
        compose.onNodeWithText("Checked 2 min ago").assertExists()
        compose.onNodeWithText("Checked 10 min ago").assertExists()
        compose.onAllNodesWithText("All limits checked", substring = true).assertCountEquals(0)
    }

    @Test fun tappingABarShowsThatDaysValue() {
        compose.setContent { TrefoilTheme { UsageScreen(state, UsageUiState(reports = mapOf(UsageRange.Week to report)), {}, {}, {}, {}) } }
        compose.onNodeWithText("Cost").performClick()
        compose.onNodeWithText("Tap a bar to see a day's cost").assertExists()
        compose.onNodeWithContentDescription("Wed, Jan 7: $10.00").performClick()
        compose.onNodeWithText("Wed, Jan 7 · $10.00").assertExists()
    }

    @Test fun offlineShowsCachedDataAndTriggersNoFetch() {
        var selected: UsageRange? = null
        var refreshes = 0
        var retries = 0
        val providers = listOf(ProviderInstance("a", "codex", "Codex", usageLimits = limits(java.time.Instant.now(), UsageLimitWindow("w", "weekly", "Weekly", 20.0))))
        val usage = UsageUiState(reports = mapOf(UsageRange.Week to report), failure = UsageFailure.Failed, failureMessage = "Fixture failure", limitsError = "Refresh failed")
        compose.setContent { TrefoilTheme { UsageScreen(offlineState.copy(providers = providers), usage, {}, { refreshes++ }, { selected = it }, { retries++ }) } }
        compose.onNodeWithText("Offline · showing last known data").assertExists()
        compose.onNodeWithText("80% left").assertExists()
        compose.onNodeWithText("Refresh failed").assertDoesNotExist()
        compose.onNodeWithContentDescription("Refresh usage").assertDoesNotExist()
        compose.onNodeWithText("Cost").performClick()
        compose.onNodeWithText("$12.34").assertExists()
        compose.onNodeWithText("Fixture failure").assertDoesNotExist()
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.onNodeWithText("30 days").performClick()
        compose.onNodeWithText("Not available offline").assertExists()
        compose.onNodeWithText("7 days").performClick()
        compose.onNodeWithText("$12.34").assertExists()
        compose.runOnIdle { assertEquals(null, selected); assertEquals(0, refreshes); assertEquals(0, retries) }
    }

    @Test fun connectedWithoutUsageAccessIsTreatedAsOffline() {
        compose.setContent { TrefoilTheme { UsageScreen(state.copy(canReadUsage = false), UsageUiState(), {}, {}, {}, {}) } }
        compose.onNodeWithText("Usage can't be read on this connection · showing last known data").assertExists()
        compose.onNodeWithContentDescription("Refresh usage").assertDoesNotExist()
    }
}
