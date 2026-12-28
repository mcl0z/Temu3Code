package com.tajchert.trefoil.ui.settings

import com.tajchert.trefoil.core.model.ServerSettingsState
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerPreferencesTest {
    @Test fun movingModelsKeepsUnlistedModelsAndAppendsNewOnes() {
        assertEquals(listOf("b", "offline", "a", "c"),
            mergeModelOrder(listOf("a", "offline", "b"), listOf("b", "a", "c")))
    }

    @Test fun idleCompactionUsesTheServersReportedFormat() {
        val settings = ServerSettingsState(reportedKeys = setOf("compactIdleThreads"))
        assertEquals(mapOf("compactIdleThreads" to true), settings.idlePatch("beforeCacheExpires"))
        assertEquals(mapOf("compactIdleThreads" to false), settings.idlePatch("onReturn"))
        assertEquals(mapOf("compactIdleThreads" to "off"), settings.copy(legacyIdleModeString = true).idlePatch("off"))
        assertEquals(mapOf("idleCompaction" to "off"), settings.copy(reportedKeys = setOf("idleCompaction")).idlePatch("off"))
    }
}
