package com.tajchert.trefoil.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationScrollFollowTest {

    @Test
    fun tallSettledTrailingMessageIsNotNearBottomWhenScrolledUp() {
        // Long settled thread: item 18 is a 4000px tall assistant reply, item 19 is the 14dp trailing spacer.
        // Reader scrolled up 1200px into item 18 so item 19 is offscreen below viewport (lastVisibleIndex == 18).
        assertFalse(
            isNearConversationBottom(
                canScrollForward = true,
                totalItemsCount = 20,
                lastVisibleIndex = 18,
                lastVisibleEndOffset = 2000,
                viewportEndOffset = 800,
                thresholdPx = 144,
            ),
        )
    }

    @Test
    fun trailingSpacerBeyondThresholdIsNotNearBottom() {
        assertFalse(
            isNearConversationBottom(
                canScrollForward = true,
                totalItemsCount = 20,
                lastVisibleIndex = 19,
                lastVisibleEndOffset = 1050,
                viewportEndOffset = 800,
                thresholdPx = 144,
            ),
        )
    }

    @Test
    fun trailingSpacerWithinThresholdOrCannotScrollForwardIsNearBottom() {
        assertTrue(
            isNearConversationBottom(
                canScrollForward = true,
                totalItemsCount = 20,
                lastVisibleIndex = 19,
                lastVisibleEndOffset = 840,
                viewportEndOffset = 800,
                thresholdPx = 144,
            ),
        )
        assertTrue(
            isNearConversationBottom(
                canScrollForward = false,
                totalItemsCount = 20,
                lastVisibleIndex = 18,
                lastVisibleEndOffset = 2000,
                viewportEndOffset = 800,
                thresholdPx = 144,
            ),
        )
    }
}
