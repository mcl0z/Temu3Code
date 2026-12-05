package com.tajchert.trefoil.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The `HtmlPreviewTheme` schema filter of T3 `contracts/preview.ts` and `client-runtime/state/preview.ts`. */
class HtmlPreviewThemeTest {
    @Test fun appearanceFollowsTheMode() {
        assertEquals("dark", htmlPreviewTheme(true, emptyMap()).appearance)
        assertEquals("light", htmlPreviewTheme(false, emptyMap()).appearance)
    }

    @Test fun keepsColorsAndDropsLengthsAndFontStacks() {
        val theme = htmlPreviewTheme(true, linkedMapOf(
            "--background" to "#0b0b0c", "--foreground" to "#FFF", "--ring" to "rgba(1, 2, 3, 0.5)", "--accent" to "oklch(0.7 0.1 200)",
            "--keyword" to "transparent", "--radius" to "0.625rem", "--font-sans" to "-apple-system, system-ui, sans-serif",
            "--font-mono" to "\"SF Mono\", Menlo, monospace", "--injected" to "red; background:url(x)", "--url" to "url(x)",
        ))
        assertEquals(listOf("--background", "--foreground", "--ring", "--accent", "--keyword"), theme.colors.keys.toList())
    }

    @Test fun dropsInvalidNamesAndOverlongValues() {
        val theme = htmlPreviewTheme(false, mapOf("Background" to "#fff", "--Upper" to "#fff", "background" to "#fff", "--" + "a".repeat(41) to "#fff",
            "--ok" to "#fff", "--long" to "#" + "a".repeat(95), "--nine" to "#123456789"))
        assertEquals(listOf("--ok"), theme.colors.keys.toList())
    }

    @Test fun capsAtFortyEightEntriesInOrder() {
        val many = (1..60).associate { "--c$it" to "#ffffff" }
        val theme = htmlPreviewTheme(true, many)
        assertEquals(48, theme.colors.size)
        assertTrue("--c48" in theme.colors); assertFalse("--c49" in theme.colors)
    }
}
