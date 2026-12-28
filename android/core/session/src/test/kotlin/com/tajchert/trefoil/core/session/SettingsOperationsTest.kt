package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class SettingsOperationsTest {
    private fun obj(value: String) = Json.parseToJsonElement(value).jsonObject

    @Test fun readsNewSettingsAndRetainsOtherFieldsOnPartialUpdate() {
        val parsed = parseServerSettings(obj("""{
            "idleCompaction":"off","compactIdleThreads":true,"responseStreamingMode":"turn",
            "sidebarAutoSettleAfterDays":null,"usageHistoryRetentionDays":"unlimited",
            "sourceControlWritingStyle":{"mode":"custom","customInstructions":"brief","followChangeRequestTemplates":false},
            "fallbackModelSelection":{"instanceId":"cloud","model":"small"},
            "projectSettingsOverrides":{"one":{"defaultModelSelection":null,"providerInstances":{"abc":{"enabled":false}}}}
        }"""))
        val next = parseServerSettings(obj("""{"sourceControlWritingStyle":{"mode":"conventional_commits"}}"""), parsed)
        assertEquals("conventional_commits", next.sourceControlWritingMode)
        assertEquals("brief", next.sourceControlCustomInstructions)
        assertFalse(next.followChangeRequestTemplates)
        assertEquals("off", next.idleCompaction)
        assertEquals("turn", next.responseStreamingMode)
        assertNull(next.sidebarAutoSettleAfterDays)
        assertNull(next.usageHistoryRetentionDays)
        assertEquals(ModelDefault("cloud", "small"), next.fallbackModelSelection)
        assertEquals(setOf("one"), next.automaticModelProjects)
        assertEquals(setOf("abc"), next.disabledProjectProviders["one"])
        assertNull(parseServerSettings(obj("""{"fallbackModelSelection":null}"""), next).fallbackModelSelection)
    }

    @Test fun scopeChecksArePerSettingAndRequireALiveShell() {
        val state = ClientState(connection = ConnectionStatus.Connected, shellLive = true, canWriteSettings = true)
        assertTrue(state.mayPatchSettings(setOf("branchNamingMode")))
        assertFalse(state.mayPatchSettings(setOf("autoUpdateProviders")))
        assertFalse(state.mayPatchSettings(setOf("enablePreviewTunnel")))
        val access = state.copy(canWriteAccess = true, canWriteSettings = false)
        assertTrue(access.mayPatchSettings(setOf("requireConnectDeviceApproval")))
        assertFalse(access.mayPatchSettings(setOf("requireConnectDeviceApproval", "responseStreamingMode")))
        assertFalse(state.copy(shellLive = false).mayPatchSettings(setOf("defaultRuntimeMode")))
    }

    @Test fun clearsOnlyLastFieldAndDoesNotEchoCredentials() {
        val changes = obj("""{"p":{"defaultRuntimeMode":null}}""")
        val live = obj("""{"projectSettingsOverrides":{"p":{"defaultRuntimeMode":"approval-required"}}}""")
        assertEquals(obj("""{"projectSettingsOverrides":{"p":null}}"""), projectDefaultsPatch(live, changes))
        val privateSettings = obj("""{"projectSettingsOverrides":{"p":{"providerInstances":{"x":{"enabled":true}}}}}""")
        assertEquals(obj("""{"projectSettingsOverrides":{"p":{}}}"""), projectDefaultsPatch(privateSettings, changes))
        assertTrue(runCatching { projectDefaultsPatch(obj("{}"), changes) }.isFailure)
    }

    @Test fun incrementalMaintenanceNeedsItsOwnCapability() {
        val regular = obj("""{"databaseBytes":100,"reclaimableBytes":60,"incrementalVacuumEnabled":false,"canReclaim":true}""")
        assertTrue(parseDatabaseSpace(regular).canReclaim)
        assertFalse(parseDatabaseSpace(JsonObject(regular + ("incrementalVacuumEnabled" to JsonPrimitive(true)))).canReclaim)
    }

    @Test fun cleanupReadDoesNotRequirePerFileData() {
        val value = obj("""{"counts":{"removed":5,"kept":2,"failed":1},"finishedAt":"2026-01-01T10:00:00Z","bytesFreed":100}""")
        assertEquals(CleanupSummary(5, 2, 1, 100, "2026-01-01T10:00:00Z"), parseCleanupSummary(value))
    }
}
