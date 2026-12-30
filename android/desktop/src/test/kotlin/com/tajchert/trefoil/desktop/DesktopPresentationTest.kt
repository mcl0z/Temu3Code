package com.tajchert.trefoil.desktop

import java.util.Properties
import org.junit.Assert.*
import org.junit.Test

class DesktopPresentationTest {
    @Test fun autoUsesCompositorOnFastWindowsX64DisplaysOnly() {
        fun backend(
            hz: Int,
            arch: String = "amd64",
            windows: Boolean = true,
            setting: DesktopRenderApi = DesktopRenderApi.AUTO,
            override: String? = null,
        ): String? {
            val props = Properties()
            if (override != null) props.setProperty("skiko.renderApi", override)
            applyDesktopRenderProperties(DesktopRenderConfig(setting), props, windows, hz, arch)
            return props.getProperty("skiko.renderApi")
        }
        assertNull(backend(0))
        assertNull(backend(60))
        assertNull(backend(89))
        assertEquals("OPENGL", backend(90))
        assertEquals("OPENGL", backend(144, "x86_64"))
        assertNull(backend(120, "aarch64"))
        assertNull(backend(120, "arm64", setting = DesktopRenderApi.OPENGL))
        assertNull(backend(120, windows = false))
        assertEquals("DIRECT3D", backend(165, setting = DesktopRenderApi.DIRECT3D))
        assertEquals("OPENGL", backend(60, setting = DesktopRenderApi.OPENGL))
        assertEquals("DIRECT3D", backend(360, override = "DIRECT3D"))
    }

    @Test fun drawProbeCountsIdleSeparatelyWithoutInventingFrames() {
        val probe = DrawProbe()
        val times = listOf(0L, 8, 17, 1000, 1008, 1258)
        times.forEach { probe.drawn(it * 1_000_000) }
        assertEquals(listOf(8L, 9L, 8L, 250L).map { it * 1_000_000 }, probe.intervals.active)
        assertEquals(1, probe.intervals.gaps)
    }

    @Test fun displayedTimesUseOnlyThisProcessAndItsBusiestSwapchain() {
        val data = sequenceOf(
            "before header",
            "Application,ProcessID,SwapChainAddress,PresentRuntime,DisplayedTime,DisplayLatency",
            "Temu3Code.exe,101,0xA,DXGI,8.35,72.1",
            "Temu3Code.exe,101,0xA,DXGI,NA,18",
            "Temu3Code.exe,101,0xA,DXGI,0,18",
            "Temu3Code.exe,102,0xA,DXGI,55,20",
            "Temu3Code.exe,101,0xA,DXGI,NaN,66",
            "Temu3Code.exe,101,0xB,DXGI,16.7,12",
            "Temu3Code.exe,101,0xA,DXGI,680.0,10",
            "Temu3Code.exe,101,0xA,DXGI,8.25,16",
            "truncated",
        )
        val result = requireNotNull(parsePresentedFrames(data, 101))
        assertEquals(listOf(8_350_000L, 8_250_000L), result.active)
        assertEquals(1, result.gaps)
        assertNull(parsePresentedFrames(data, 999))
        assertNull(parsePresentedFrames(sequenceOf("Error: access denied"), 101))
        assertNull(parsePresentedFrames(sequenceOf("ProcessID,SwapChainAddress,MsBetweenPresents", "101,A,8"), 101))
    }
}
