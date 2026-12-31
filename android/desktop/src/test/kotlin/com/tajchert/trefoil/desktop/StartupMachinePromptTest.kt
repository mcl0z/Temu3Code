package com.tajchert.trefoil.desktop

import com.tajchert.trefoil.ui.AppUpdateModalMode
import com.tajchert.trefoil.ui.AppUpdateUiState
import com.tajchert.trefoil.ui.StartupMachinePrompt
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupMachinePromptTest {
    private val ready = AppUpdateUiState(checkedOnce = true)
    private var now = 0L
    private val prompt = StartupMachinePrompt { now }

    @Test fun promptsOnlyOnceAcrossRefreshesAndMachineSwitches() {
        assertFalse(prompt.claim(null, false, ready))
        assertFalse(prompt.claim("A", true, ready.copy(checkedOnce = false)))
        assertTrue(prompt.claim("A", true, ready))
        assertFalse(prompt.claim("A", false, ready))
        assertFalse(prompt.claim("A", true, ready))
        assertFalse(prompt.claim("B", true, ready))
        assertFalse(prompt.claim("A", true, ready))
    }

    @Test fun changingMachinesBeforeResultsArriveCancelsThePrompt() {
        assertFalse(prompt.claim("A", false, ready))
        assertFalse(prompt.claim("B", true, ready))
        assertFalse(prompt.claim("A", true, ready))
    }

    @Test fun lateChecksAndReconnectsDoNotInterruptWork() {
        assertFalse(prompt.claim("A", false, ready))
        now = 31_000_000_000L
        assertFalse(prompt.claim("A", true, ready))
        assertFalse(prompt.claim(null, false, ready))
        assertFalse(prompt.claim("A", true, ready))
        assertTrue(StartupMachinePrompt { now }.claim("A", true, ready))
    }

    @Test fun dismissingAnAppAnnouncementDoesNotOpenAnotherDialog() {
        assertFalse(prompt.claim("A", true, ready.copy(modalMode = AppUpdateModalMode.WhatsNew)))
        assertFalse(prompt.claim("A", true, ready))
    }
}
