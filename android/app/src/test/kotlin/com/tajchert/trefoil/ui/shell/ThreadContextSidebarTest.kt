package com.tajchert.trefoil.ui.shell

import com.tajchert.trefoil.core.model.ContextWindowUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadContextSidebarTest {

    @Test
    fun visibilityRequiresWideTwoPaneConnectedWithoutHeavySidePanel() {
        assertTrue(
            shouldShowThreadContextSidebar(
                windowWidthDp = 1280f,
                twoPane = true,
                compactHeight = false,
                splitFold = false,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = false,
                userEnabled = true,
            ),
        )
        // Narrow phone or small tablet hides persistent right context rail.
        assertFalse(
            shouldShowThreadContextSidebar(
                windowWidthDp = 840f,
                twoPane = true,
                compactHeight = false,
                splitFold = false,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = false,
                userEnabled = true,
            ),
        )
        // Yields to heavy docked SidePanel (Changes / Preview / Screens / Agents).
        assertFalse(
            shouldShowThreadContextSidebar(
                windowWidthDp = 1440f,
                twoPane = true,
                compactHeight = false,
                splitFold = false,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = true,
                userEnabled = true,
            ),
        )
        // Respects user toggle.
        assertFalse(
            shouldShowThreadContextSidebar(
                windowWidthDp = 1440f,
                twoPane = true,
                compactHeight = false,
                splitFold = false,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = false,
                userEnabled = false,
            ),
        )
        // Hidden on split fold or compact height.
        assertFalse(
            shouldShowThreadContextSidebar(
                windowWidthDp = 1280f,
                twoPane = true,
                compactHeight = true,
                splitFold = false,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = false,
                userEnabled = true,
            ),
        )
        assertFalse(
            shouldShowThreadContextSidebar(
                windowWidthDp = 1280f,
                twoPane = true,
                compactHeight = false,
                splitFold = true,
                connected = true,
                hasConversation = true,
                heavySidePanelDocked = false,
                userEnabled = true,
            ),
        )
    }

    @Test
    fun formatsContextRatioAndProgressFraction() {
        assertEquals("—", formatContextSidebarRatio(null))
        assertEquals(0f, contextSidebarFraction(null), 0.0001f)

        val usage = ContextWindowUsage(usedTokens = 313_000L, maxTokens = 1_000_000L, usedPercentage = 31.3f)
        assertEquals("313k / 1m", formatContextSidebarRatio(usage).lowercase())
        assertEquals(0.313f, contextSidebarFraction(usage), 0.001f)

        val withoutPct = ContextWindowUsage(usedTokens = 250_000L, maxTokens = 500_000L, usedPercentage = null)
        assertEquals(0.5f, contextSidebarFraction(withoutPct), 0.001f)

        val usedOnly = ContextWindowUsage(usedTokens = 12_400L, maxTokens = null, usedPercentage = null)
        assertEquals("12k", formatContextSidebarRatio(usedOnly).lowercase())
        assertEquals(0f, contextSidebarFraction(usedOnly), 0.0001f)
    }
}
