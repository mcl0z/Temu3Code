package com.tajchert.trefoil.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MultilineFieldScrollTest {
    @Test fun scrollTargetKeepsARangeInViewAndPrefersDirectionWhenOversized() {
        assertEquals(50, scrollToShow(scroll = 50, viewport = 100, top = 60f, bottom = 120f))
        assertEquals(20, scrollToShow(scroll = 50, viewport = 100, top = 20f, bottom = 60f))
        assertEquals(100, scrollToShow(scroll = 50, viewport = 100, top = 120f, bottom = 200f))
        // A span taller than the viewport shows its top, or its bottom when the selection moved down.
        assertEquals(120, scrollToShow(scroll = 0, viewport = 100, top = 120f, bottom = 400f))
        assertEquals(300, scrollToShow(scroll = 0, viewport = 100, top = 120f, bottom = 400f, preferBottom = true))
    }
}
