package com.tajchert.trefoil.ui

import androidx.compose.ui.graphics.Color
import com.tajchert.trefoil.ui.settings.AppBackgroundTone
import com.tajchert.trefoil.ui.settings.AppColorPalette
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.MAX_BG_BLUR_DP
import com.tajchert.trefoil.ui.settings.MAX_BG_FROST_GRAY
import com.tajchert.trefoil.ui.settings.MAX_BG_FROST_OPACITY
import com.tajchert.trefoil.ui.settings.MAX_BG_GRAY_LEVEL
import com.tajchert.trefoil.ui.settings.MIN_BG_BLUR_DP
import com.tajchert.trefoil.ui.settings.MIN_BG_FROST_GRAY
import com.tajchert.trefoil.ui.settings.MIN_BG_FROST_OPACITY
import com.tajchert.trefoil.ui.settings.MIN_BG_GRAY_LEVEL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceBackgroundThemeTest {

    @Test fun groupTintKeepsLegacyDefaultUntilTheDeviceMakesAChoice() {
        assertEquals(null, ClientAppearanceSettings.fromWireMap(emptyMap()).sidebarThreadGroupTint)
        for (choice in listOf(true, false, null)) {
            val saved = ClientAppearanceSettings(sidebarThreadGroupTint = choice).toWireMap()
            assertEquals(choice, ClientAppearanceSettings.fromWireMap(saved).sidebarThreadGroupTint)
        }
    }

    @Test
    fun allColorPalettesResolveDistinctDarkAndLightThemesAndLabels() {
        assertEquals(17, AppColorPalette.entries.size)
        val wireIds = AppColorPalette.entries.map { it.wire }.toSet()
        assertEquals(AppColorPalette.entries.size, wireIds.size)

        AppColorPalette.entries.forEach { palette ->
            assertEquals(palette, AppColorPalette.fromWire(palette.wire))
            val dark = resolveTrefoilColors(palette, dark = true)
            val light = resolveTrefoilColors(palette, dark = false)
            assertTrue(dark.isDark)
            assertFalse(light.isDark)
            assertNotEquals(dark.bg, light.bg)
            assertTrue(appColorPaletteLabel(palette).isNotBlank())
        }
    }

    @Test
    fun nonPureBlackBackgroundTonesLiftOledPureBlackWhilePreservingSurfaceHierarchy() {
        val baseOled = resolveTrefoilColors(AppColorPalette.Oled, dark = true)
        assertEquals(Color(0xFF000000), baseOled.bg)

        val charcoal = resolveTrefoilColors(
            ClientAppearanceSettings(
                colorPalette = AppColorPalette.Oled,
                backgroundTone = AppBackgroundTone.SoftCharcoal,
            ),
            dark = true,
            hasBackdropImage = false,
        )
        assertNotEquals(Color(0xFF000000), charcoal.bg)
        assertTrue(charcoal.bg.red > 0.05f)
        assertTrue(charcoal.s1.red > charcoal.bg.red)
        assertTrue(charcoal.s2.red > charcoal.s1.red)
        assertFalse(charcoal.hasBackdrop)
        assertEquals(charcoal.bg, charcoal.screenBg)

        val customGray = resolveTrefoilColors(
            ClientAppearanceSettings(
                colorPalette = AppColorPalette.Oled,
                backgroundTone = AppBackgroundTone.CustomGray,
                backgroundGrayLevel = 0.22f,
            ),
            dark = true,
            hasBackdropImage = false,
        )
        assertEquals(0.22f, customGray.bg.red, 0.005f)
        assertEquals(0.22f, customGray.bg.green, 0.005f)
        assertEquals(0.22f, customGray.bg.blue, 0.005f)
        assertTrue(customGray.s1.red > customGray.bg.red)
    }

    @Test
    fun activeBackdropMakesScreenBgTransparentAndSurfacesTranslucentWhileKeepingOpaqueBgToken() {
        val appearance = ClientAppearanceSettings(
            colorPalette = AppColorPalette.TokyoNight,
            backgroundTone = AppBackgroundTone.Graphite,
            customBackgroundImageEnabled = true,
            backgroundBlurDp = 18f,
            backgroundFrostGray = 0.6f,
            backgroundFrostOpacity = 0.55f,
        )
        val tokens = resolveTrefoilColors(appearance, dark = true, hasBackdropImage = true)
        assertTrue(tokens.hasBackdrop)
        assertEquals(Color.Transparent, tokens.screenBg)
        assertEquals(1f, tokens.bg.alpha, 0.001f)
        assertTrue(tokens.s1.alpha in 0.5f..0.9f)
        assertTrue(tokens.s2.alpha in 0.5f..0.9f)
        assertTrue(tokens.rail.alpha in 0.5f..0.9f)
    }

    @Test
    fun frostOverlayColorShiftsTowardNeutralGrayAndHonorsOpacity() {
        val baseDark = Color(0xFF101214)
        val lowGray = computeFrostOverlayColor(baseDark, isDark = true, grayFactor = 0f, opacity = 0.5f)
        val highGray = computeFrostOverlayColor(baseDark, isDark = true, grayFactor = 1f, opacity = 0.5f)
        assertEquals(0.5f, lowGray.alpha, 0.005f)
        assertEquals(0.5f, highGray.alpha, 0.005f)
        assertTrue(highGray.red > lowGray.red)
        assertTrue(highGray.green > lowGray.green)
        assertTrue(highGray.blue > lowGray.blue)
    }

    @Test
    fun appearanceWireMapRoundTripsAndClampsBackgroundSettings() {
        val original = ClientAppearanceSettings(
            colorPalette = AppColorPalette.Gruvbox,
            backgroundTone = AppBackgroundTone.CustomGray,
            backgroundGrayLevel = 0.24f,
            customBackgroundImageEnabled = true,
            customBackgroundImageName = "night_city",
            customBackgroundImageRevision = 7L,
            backgroundBlurDp = 22.5f,
            backgroundFrostGray = 0.75f,
            backgroundFrostOpacity = 0.68f,
        )
        val restored = ClientAppearanceSettings.fromWireMap(original.toWireMap())
        assertEquals(original, restored)

        val clamped = ClientAppearanceSettings.fromWireMap(
            mapOf(
                "backgroundTone" to "custom_gray",
                "backgroundGrayLevel" to "99.0",
                "backgroundBlurDp" to "-10.0",
                "backgroundFrostGray" to "5.0",
                "backgroundFrostOpacity" to "2.0",
            ),
        )
        assertEquals(MAX_BG_GRAY_LEVEL, clamped.backgroundGrayLevel, 0.001f)
        assertEquals(MIN_BG_BLUR_DP, clamped.backgroundBlurDp, 0.001f)
        assertEquals(MAX_BG_FROST_GRAY, clamped.backgroundFrostGray, 0.001f)
        assertEquals(MAX_BG_FROST_OPACITY, clamped.backgroundFrostOpacity, 0.001f)

        val clampedLow = ClientAppearanceSettings.fromWireMap(
            mapOf(
                "backgroundGrayLevel" to "0.0",
                "backgroundBlurDp" to "200.0",
                "backgroundFrostGray" to "-1.0",
                "backgroundFrostOpacity" to "-0.5",
            ),
        )
        assertEquals(MIN_BG_GRAY_LEVEL, clampedLow.backgroundGrayLevel, 0.001f)
        assertEquals(MAX_BG_BLUR_DP, clampedLow.backgroundBlurDp, 0.001f)
        assertEquals(MIN_BG_FROST_GRAY, clampedLow.backgroundFrostGray, 0.001f)
        assertEquals(MIN_BG_FROST_OPACITY, clampedLow.backgroundFrostOpacity, 0.001f)
    }

    @Test
    fun wallpaperMonetExtractsDominantHueAndBuildsContrastingDarkAndLightPalettes() {
        val oceanPixels = IntArray(200) { idx ->
            if (idx % 4 == 0) 0xFF0A0D12.toInt() else 0xFF1D78E8.toInt()
        }
        val oceanSeed = extractWallpaperMonetSeedFromArgb(oceanPixels)
        assertFalse(oceanSeed.achromatic)
        assertTrue("Ocean hue should fall in blue range (got ${oceanSeed.hue})", oceanSeed.hue in 195f..235f)
        val oceanDark = generateWallpaperMonetColors(oceanSeed, dark = true)
        val oceanLight = generateWallpaperMonetColors(oceanSeed, dark = false)
        assertTrue(oceanDark.isDark)
        assertFalse(oceanLight.isDark)
        assertTrue("Dark Monet accent should favor blue channel", oceanDark.accent.blue > oceanDark.accent.red)
        assertTrue("Light Monet accent should favor blue channel", oceanLight.accent.blue > oceanLight.accent.red)

        val sunsetPixels = IntArray(120) { 0xFFEC6B2D.toInt() }
        val sunsetSeed = extractWallpaperMonetSeedFromArgb(sunsetPixels)
        assertFalse(sunsetSeed.achromatic)
        assertTrue("Sunset hue should fall in warm orange range (got ${sunsetSeed.hue})", sunsetSeed.hue in 5f..35f)
        val sunsetDark = resolveTrefoilColors(AppColorPalette.WallpaperMonet, dark = true, wallpaperSeed = sunsetSeed)
        assertTrue("Warm Monet accent should favor red channel", sunsetDark.accent.red > sunsetDark.accent.blue)

        val grayPixels = IntArray(64) { 0xFF555555.toInt() }
        val graySeed = extractWallpaperMonetSeedFromArgb(grayPixels)
        assertTrue(graySeed.achromatic)
        assertEquals(AppColorPalette.WallpaperMonet, AppColorPalette.fromWire("wallpaper_monet"))
    }
}
