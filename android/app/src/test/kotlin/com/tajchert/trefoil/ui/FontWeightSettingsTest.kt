package com.tajchert.trefoil.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.font.FontWeight
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.MAX_FONT_WEIGHT_OFFSET
import com.tajchert.trefoil.ui.settings.MIN_FONT_WEIGHT_OFFSET
import com.tajchert.trefoil.ui.settings.normalizeFontWeightOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FontWeightSettingsTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun normalizeClampsAndSnapsTo50UnitSteps() {
        assertEquals(MIN_FONT_WEIGHT_OFFSET, normalizeFontWeightOffset(-500))
        assertEquals(MAX_FONT_WEIGHT_OFFSET, normalizeFontWeightOffset(500))
        assertEquals(-50, normalizeFontWeightOffset(-40))
        assertEquals(0, normalizeFontWeightOffset(20))
        assertEquals(50, normalizeFontWeightOffset(30))
        assertEquals(150, normalizeFontWeightOffset(165))
    }

    @Test
    fun wireMapRoundTripsFontWeightOffset() {
        val original = ClientAppearanceSettings(fontWeightOffset = 150)
        val restored = ClientAppearanceSettings.fromWireMap(original.toWireMap())
        assertEquals(150, restored.fontWeightOffset)

        val fallback = ClientAppearanceSettings.fromWireMap(mapOf("fontWeightOffset" to "invalid"))
        assertEquals(0, fallback.fontWeightOffset)
    }

    @Test
    fun adjustFontWeightPreservesHierarchyAndClampsBounds() {
        assertEquals(FontWeight(300), adjustFontWeight(FontWeight.Normal, -100))
        assertEquals(FontWeight(500), adjustFontWeight(FontWeight.SemiBold, -100))
        assertEquals(FontWeight(600), adjustFontWeight(FontWeight.Normal, 200))
        assertEquals(FontWeight(800), adjustFontWeight(FontWeight.SemiBold, 200))
        assertEquals(FontWeight(900), adjustFontWeight(FontWeight.Bold, 200))
    }

    @Test
    fun hasSfntFvarTableDetectsVariableVsStaticFonts() {
        fun buildMinimalSfnt(tables: List<String>): File {
            val out = ByteArrayOutputStream()
            DataOutputStream(out).use { d ->
                d.writeInt(0x00010000) // TrueType sfntVersion
                d.writeShort(tables.size)
                d.writeShort(0)
                d.writeShort(0)
                d.writeShort(0)
                tables.forEach { tag ->
                    d.writeBytes(tag.padEnd(4, ' ').substring(0, 4))
                    d.writeInt(0)
                    d.writeInt(0)
                    d.writeInt(0)
                }
            }
            return File.createTempFile("font-test-", ".ttf").apply {
                writeBytes(out.toByteArray())
                deleteOnExit()
            }
        }
        assertTrue(hasSfntFvarTable(buildMinimalSfnt(listOf("cmap", "fvar", "glyf"))))
        assertFalse(hasSfntFvarTable(buildMinimalSfnt(listOf("cmap", "glyf", "head"))))
    }

    @Test
    fun trefoilThemeUpdatesTrefoilTypeAndMaterialTypographyWeightsDynamically() {
        val appearance = mutableStateOf(ClientAppearanceSettings(fontWeightOffset = 0))
        var observedBodyWeight: FontWeight? = null
        var observedTitleWeight: FontWeight? = null
        var observedMessageWeight: FontWeight? = null
        var observedCodeWeight: FontWeight? = null
        rule.setContent {
            TrefoilTheme(appearance = appearance.value) {
                observedBodyWeight = MaterialTheme.typography.bodyMedium.fontWeight
                observedTitleWeight = MaterialTheme.typography.titleMedium.fontWeight
                observedMessageWeight = TrefoilType.message.fontWeight
                observedCodeWeight = TrefoilType.code.fontWeight
            }
        }
        rule.waitForIdle()
        assertEquals(FontWeight(400), observedBodyWeight)
        assertEquals(FontWeight(600), observedTitleWeight)
        assertEquals(FontWeight(400), observedMessageWeight)
        assertEquals(FontWeight(400), observedCodeWeight)

        rule.runOnIdle { appearance.value = ClientAppearanceSettings(fontWeightOffset = 150) }
        rule.waitForIdle()
        assertEquals(FontWeight(550), observedBodyWeight)
        assertEquals(FontWeight(750), observedTitleWeight)
        assertEquals(FontWeight(550), observedMessageWeight)
        assertEquals(FontWeight(550), observedCodeWeight)

        rule.runOnIdle { appearance.value = ClientAppearanceSettings(fontWeightOffset = -100) }
        rule.waitForIdle()
        assertEquals(FontWeight(300), observedBodyWeight)
        assertEquals(FontWeight(500), observedTitleWeight)
        assertEquals(FontWeight(300), observedMessageWeight)
        assertEquals(FontWeight(300), observedCodeWeight)
    }
}
