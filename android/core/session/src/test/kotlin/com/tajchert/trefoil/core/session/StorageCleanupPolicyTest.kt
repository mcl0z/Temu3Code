package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ServerSettingsState
import com.tajchert.trefoil.core.model.StorageCleanupPolicy
import com.tajchert.trefoil.core.model.StorageRetentionRule.*
import com.tajchert.trefoil.core.model.WorktreeCleanupTrigger.*
import com.tajchert.trefoil.core.model.WorktreeKeepWhen
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class StorageCleanupPolicyTest {
    private fun parse(value: String, previous: ServerSettingsState = ServerSettingsState()) =
        parseServerSettings(Json.parseToJsonElement(value).jsonObject, previous)

    private val full = parse(
        """{"storageCleanup":{
            "logsAfterDays":1,"browserArtifactsAfterDays":null,"worktreeAfterDays":3650,
            "worktreeSettledAfterDays":0,"worktreeOnDelete":true,"worktreeOnMerge":false,
            "worktreeUnchanged":false,"worktreeKeepWhen":"uncommitted-changes","unknown":false
        }}""",
    )

    @Test fun readsGlobalPolicyWithoutUsingProjectOverrides() {
        val policy = full.storageCleanup
        assertEquals(mapOf(Logs to 1, BrowserArtifacts to null, InactiveWorktrees to 3650, SettledWorktrees to 0), policy.days)
        assertEquals(mapOf(ThreadDeleted to true, PullRequestMerged to false, Unchanged to false), policy.triggers)
        assertEquals(WorktreeKeepWhen.UncommittedChanges, policy.keepWhen)
        val projects = """{"projectSettingsOverrides":{"p":{"worktreeCleanup":{"mode":"custom","rules":{"worktreeAfterDays":1}}}}}"""
        assertEquals(StorageCleanupPolicy(), parse(projects).storageCleanup)
        assertEquals(policy, parse(projects, full).storageCleanup)
    }

    @Test fun partialReplyOnlyChangesExplicitFieldsIncludingNull() {
        val next = parse("""{"storageCleanup":{"logsAfterDays":null,"worktreeOnMerge":true}}""", full).storageCleanup
        assertTrue(Logs in next.days)
        assertNull(next.days[Logs])
        assertEquals(0, next.days[SettledWorktrees])
        assertEquals(true, next.triggers[PullRequestMerged])
        assertEquals(true, next.triggers[ThreadDeleted])
        assertEquals(WorktreeKeepWhen.UncommittedChanges, next.keepWhen)
    }

    @Test fun absentAndMalformedRulesAreUnavailableEvenWithOlderValues() {
        val malformed = """{"storageCleanup":{"logsAfterDays":0,"browserArtifactsAfterDays":"2","worktreeAfterDays":3651,
            "worktreeSettledAfterDays":-1,"worktreeOnMerge":"true","worktreeUnchanged":1,
            "worktreeOnDelete":null,"worktreeKeepWhen":"future"}}"""
        assertEquals(StorageCleanupPolicy(), parse(malformed, full).storageCleanup)
        assertEquals(StorageCleanupPolicy(), parse("""{"storageCleanup":[]}""", full).storageCleanup)
        val legacy = parse("""{"storageCleanup":{"logsAfterDays":null}}""").storageCleanup
        assertEquals(setOf(Logs), legacy.days.keys)
        assertThrows(IllegalArgumentException::class.java) { legacy.retentionPatch(SettledWorktrees, 0) }
        assertThrows(IllegalArgumentException::class.java) { legacy.triggerPatch(Unchanged, true) }
        assertThrows(IllegalArgumentException::class.java) { legacy.protectionPatch(WorktreeKeepWhen.AnyLocalFiles) }
    }

    @Test fun emitsSingleRulePatchesAndRejectsInvalidAges() {
        val policy = full.storageCleanup
        assertEquals(mapOf("storageCleanup" to mapOf("logsAfterDays" to null)), policy.retentionPatch(Logs, null))
        assertEquals(mapOf("storageCleanup" to mapOf("worktreeSettledAfterDays" to 0)), policy.retentionPatch(SettledWorktrees, 0))
        assertEquals(mapOf("storageCleanup" to mapOf("worktreeOnDelete" to false)), policy.triggerPatch(ThreadDeleted, false))
        for (choice in WorktreeKeepWhen.entries) {
            assertEquals(mapOf("storageCleanup" to mapOf("worktreeKeepWhen" to choice.wire)), policy.protectionPatch(choice))
        }
        for (rule in policy.days.keys) {
            assertThrows(IllegalArgumentException::class.java) { policy.retentionPatch(rule, rule.minimum - 1) }
            assertThrows(IllegalArgumentException::class.java) { policy.retentionPatch(rule, 3651) }
        }
    }

    @Test fun changingRulesNeedsLiveSettingsPermission() {
        val keys = full.storageCleanup.retentionPatch(Logs, null).keys
        val state = ClientState(connection = ConnectionStatus.Connected, shellLive = true, canWriteSettings = true, storageCleanupSupported = true)
        assertTrue(state.mayPatchSettings(keys))
        assertFalse(state.copy(canWriteSettings = false, canWriteAccess = true).mayPatchSettings(keys))
        assertFalse(state.copy(shellLive = false).mayPatchSettings(keys))
        assertFalse(state.copy(connection = ConnectionStatus.Reconnecting).mayPatchSettings(keys))
    }
}
