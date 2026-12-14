package com.tajchert.trefoil.ui

import com.tajchert.trefoil.ui.settings.AppCodeFont
import com.tajchert.trefoil.ui.settings.AppUiFont
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomFontSupportTest {
    @Test fun recognizesSupportedFontMagicHeadersAndRejectsGarbage() {
        assertTrue(isSupportedFontMagic(byteArrayOf(0x00, 0x01, 0x00, 0x00)))
        assertTrue(isSupportedFontMagic("OTTO".toByteArray(Charsets.US_ASCII)))
        assertTrue(isSupportedFontMagic("true".toByteArray(Charsets.US_ASCII)))
        assertTrue(isSupportedFontMagic("ttcf".toByteArray(Charsets.US_ASCII)))
        assertFalse(isSupportedFontMagic("PK\u0003\u0004".toByteArray(Charsets.US_ASCII)))
        assertFalse(isSupportedFontMagic("PNG!".toByteArray(Charsets.US_ASCII)))
        assertFalse(isSupportedFontMagic(byteArrayOf(0x00, 0x01)))
    }

    @Test fun formatsImportedFontDisplayNamesCleanly() {
        assertEquals("PingFang SC", formatImportedFontDisplayName("/storage/emulated/0/Download/PingFang SC.ttf"))
        assertEquals("LXGWWenKai-Regular", formatImportedFontDisplayName("C:\\Fonts\\LXGWWenKai-Regular.OTF"))
        assertEquals("PingFang", formatImportedFontDisplayName("PingFang.ttc"))
    }

    @Test fun appearanceWireMapPreservesNeoXiHeiAndCustomFontName() {
        val neo = ClientAppearanceSettings(uiFont = AppUiFont.NeoXiHei, codeFont = AppCodeFont.NeoXiHei)
        assertEquals(neo, ClientAppearanceSettings.fromWireMap(neo.toWireMap()))

        val custom = ClientAppearanceSettings(uiFont = AppUiFont.Custom, customUiFontName = "PingFang SC")
        assertEquals(custom, ClientAppearanceSettings.fromWireMap(custom.toWireMap()))
    }
}
