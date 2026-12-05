package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.*
import org.junit.Assert.*
import org.junit.Test

class UsageAccessPresentationTest {
    private val claude = ProviderInstance("claudeAgent", "claudeAgent")
    private val work = ProviderInstance("work", "opencode", displayName = "Work OpenCode")
    private fun report(vararg requests: UsageAccessRequest) = UsageReport("env", UsageRange.Week, "2026-01-01", "2026-01-07", "UTC", "now", accessRequests = requests.toList())
    private fun usage(vararg requests: UsageAccessRequest) = UsageUiState(reports = mapOf(UsageRange.Week to report(*requests)))
    private val ask = arrayOf(UsageAccessRequest("claudeAgent", "claudeAgent", "claude"), UsageAccessRequest("work", "opencode", "opencode"))

    @Test fun promptsNameEachUnansweredAgentAndWhatIsRead() {
        val state = ClientState(canManageProviders = true, usageAccessAnswers = emptyMap(), providers = listOf(claude, work))
        val prompts = usageAccessPrompts(state, usage(*ask))
        assertEquals(listOf("claudeAgent", "work"), prompts.map { it.request.instanceId })
        assertEquals("Work OpenCode", prompts[1].label)
        assertEquals("Usage database and Go key", prompts[1].reads)
        assertNull("Allowed to answer: no blocked note", usageAccessBlockedNote(state, usage(*ask)))
    }

    @Test fun answeredAgentsAndOlderServersShowNoPrompt() {
        val state = ClientState(canManageProviders = true, usageAccessAnswers = mapOf("claudeAgent" to "allowed"), providers = listOf(claude, work))
        assertEquals(listOf("work"), usageAccessPrompts(state, usage(*ask)).map { it.request.instanceId })
        // An older server sends no requests: nothing to ask, nothing to explain.
        assertTrue(usageAccessPrompts(state, usage()).isEmpty())
        assertNull(usageAccessBlockedNote(state.copy(canManageProviders = false), usage()))
    }

    @Test fun withoutProvidersManageTheCardIsHiddenAndTheNoteExplains() {
        val state = ClientState(canManageProviders = false, usageAccessAnswers = emptyMap(), providers = listOf(claude, work))
        assertTrue(usageAccessPrompts(state, usage(*ask)).isEmpty())
        val note = usageAccessBlockedNote(state, usage(*ask))
        assertNotNull(note)
        assertTrue(note!!.contains("Settings"))
    }

    @Test fun limitsThatNeedAccessPromptEvenWithoutAUsageRequest() {
        val needs = ProviderUsageLimits(checkedAt = "now", needsUsageAccess = true)
        val state = ClientState(canManageProviders = true, usageAccessAnswers = emptyMap(), providers = listOf(claude.copy(usageLimits = needs)))
        assertEquals(listOf("claudeAgent"), usageAccessPrompts(state, UsageUiState()).map { it.request.instanceId })
    }
}
