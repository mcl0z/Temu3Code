package com.tajchert.trefoil.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateAnnouncementTest {
    private class InMemoryUpdatePrefs(
        private var skipped: String? = null,
        private var lastSeenWhatsNew: String? = CURRENT_APP_RELEASE_TAG,
    ) : AppUpdatePrefsStore {
        override fun readSkippedTag(): String? = skipped
        override fun writeSkippedTag(tag: String?) { skipped = tag }
        override fun readLastSeenWhatsNewTag(): String? = lastSeenWhatsNew
        override fun writeLastSeenWhatsNewTag(tag: String) { lastSeenWhatsNew = tag }
    }

    @Test
    fun semverComparisonHandlesMultiDigitPatchesAndLeadingV() {
        assertTrue(isNewerReleaseTag("v0.42.6", "v0.42.7"))
        assertTrue(isNewerReleaseTag("v0.42.6", "v0.42.10"))
        assertTrue(isNewerReleaseTag("0.42.6", "v0.43.0"))
        assertTrue(isNewerReleaseTag("v0.42.6", "v1.0.0"))
        assertFalse(isNewerReleaseTag("v0.42.6", "v0.42.6"))
        assertFalse(isNewerReleaseTag("v0.42.6", "v0.42.5"))
        assertFalse(isNewerReleaseTag("v0.42.10", "v0.42.9"))
    }

    @Test
    fun parseGitHubReleasesExtractsMultiVersionNotesAndMatchesPlatformInstallers() {
        val sampleJson = """
            [
              {
                "tag_name": "v0.42.8",
                "name": "v0.42.8 Desktop & Streaming",
                "draft": false,
                "prerelease": false,
                "published_at": "2026-12-26T12:00:00Z",
                "html_url": "https://github.com/mcl0z/Temu3Code/releases/tag/v0.42.8",
                "body": "- **Rounded inline code** pills\n- Startup update popup\n\n**Full Changelog**: https://github.com/mcl0z/Temu3Code/compare/v0.42.7...v0.42.8",
                "assets": [
                  {
                    "name": "app-release.apk",
                    "browser_download_url": "https://github.com/mcl0z/Temu3Code/releases/download/v0.42.8/app-release.apk",
                    "size": 31457280
                  },
                  {
                    "name": "Temu3Code-windows-x64.msi",
                    "browser_download_url": "https://github.com/mcl0z/Temu3Code/releases/download/v0.42.8/Temu3Code-windows-x64.msi",
                    "size": 68157440
                  },
                  {
                    "name": "Temu3Code-windows-x64-portable.zip",
                    "browser_download_url": "https://github.com/mcl0z/Temu3Code/releases/download/v0.42.8/Temu3Code-windows-x64-portable.zip",
                    "size": 62914560
                  }
                ]
              },
              {
                "tag_name": "v0.42.9-draft",
                "draft": true,
                "body": "Should be ignored"
              }
            ]
        """.trimIndent()

        val androidParsed = parseGitHubReleasesJson(sampleJson, AppUpdatePlatform.Android)
        assertEquals(1, androidParsed.size)
        val androidTop = androidParsed.single()
        assertEquals("v0.42.8", androidTop.tagName)
        assertFalse(androidTop.bodyMarkdown.contains("Full Changelog"))
        assertTrue(androidTop.bodyMarkdown.contains("Rounded inline code"))
        assertEquals("app-release.apk", androidTop.primaryAsset?.name)
        assertEquals("30.0 MB", androidTop.primaryAsset?.formattedSize)
        assertNull(androidTop.secondaryAsset)

        val windowsParsed = parseGitHubReleasesJson(sampleJson, AppUpdatePlatform.Windows, runtimeArch = "amd64")
        val winTop = windowsParsed.single()
        assertEquals("Temu3Code-windows-x64.msi", winTop.primaryAsset?.name)
        assertEquals("Temu3Code-windows-x64-portable.zip", winTop.secondaryAsset?.name)
    }

    @Test
    fun windowsDownloadsMatchTheRunningArchitectureEvenWhenAssetsAreInterleaved() {
        fun asset(name: String) = AppReleaseAsset(name, "https://example.test/$name")
        val x64Msi = asset("Temu3Code-windows-x64.msi")
        val x64Zip = asset("Temu3Code-windows-x64-portable.zip")
        val armMsi = asset("Temu3Code-windows-arm64.msi")
        val armZip = asset("Temu3Code-windows-arm64-portable.zip")
        val assets = listOf(asset("source.zip"), armMsi, x64Zip, x64Msi, armZip)
        for (arch in listOf("amd64", "x86_64", "x64")) {
            assertEquals(x64Msi to x64Zip, selectPlatformAssets(assets, AppUpdatePlatform.Windows, arch))
        }
        for (arch in listOf("aarch64", "ARM64")) {
            assertEquals(armMsi to armZip, selectPlatformAssets(assets, AppUpdatePlatform.Windows, arch))
        }
        assertEquals(null to null, selectPlatformAssets(assets, AppUpdatePlatform.Windows, "unknown"))
        assertEquals(null to null, selectPlatformAssets(listOf(x64Msi, x64Zip), AppUpdatePlatform.Windows, "arm64"))
        assertEquals(armZip to null, selectPlatformAssets(listOf(x64Msi, armZip), AppUpdatePlatform.Windows, "arm64"))
        assertEquals(x64Msi to null, selectPlatformAssets(listOf(armZip, x64Msi), AppUpdatePlatform.Windows, "amd64"))
    }

    @Test
    fun startupCheckPopsModalEveryLaunchWhenOutdatedAndRespectsLaterVsSkip() = runBlocking {
        val payload = """
            [
              {
                "tag_name": "v0.42.8",
                "name": "v0.42.8",
                "draft": false,
                "prerelease": false,
                "body": "- Feature B"
              },
              {
                "tag_name": "v0.42.7",
                "name": "v0.42.7",
                "draft": false,
                "prerelease": false,
                "body": "- Feature A"
              }
            ]
        """.trimIndent()
        val fakeHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val sharedPrefs = InMemoryUpdatePrefs(skipped = null, lastSeenWhatsNew = "v0.42.6")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            // Launch 1: finds v0.42.8 & v0.42.7 (> v0.42.6) -> auto-opens UpdateAvailable modal with both missed releases.
            val launch1 = AppUpdateController(
                scope = scope,
                baseHttp = fakeHttp,
                prefs = sharedPrefs,
                platform = AppUpdatePlatform.Android,
                currentTag = "v0.42.6",
            )
            launch1.checkOnLaunch()
            val st1 = withTimeout(5_000) { launch1.state.first { it.checkedOnce } }
            assertTrue(st1.hasAppUpdate)
            assertEquals(AppUpdateModalMode.UpdateAvailable, st1.modalMode)
            assertEquals(listOf("v0.42.8", "v0.42.7"), st1.missedReleases.map { it.tagName })

            // User taps "Later" (dismissModal): hides for current session, but next app launch prompts again!
            launch1.dismissModal()
            assertEquals(AppUpdateModalMode.Hidden, launch1.state.value.modalMode)

            val launch2 = AppUpdateController(
                scope = scope,
                baseHttp = fakeHttp,
                prefs = sharedPrefs,
                platform = AppUpdatePlatform.Android,
                currentTag = "v0.42.6",
            )
            launch2.checkOnLaunch()
            val st2 = withTimeout(5_000) { launch2.state.first { it.checkedOnce } }
            assertEquals(AppUpdateModalMode.UpdateAvailable, st2.modalMode)

            // User taps "Skip v0.42.8": subsequent launch does not auto-popup v0.42.8, though hasAppUpdate stays true for sidebar pill.
            launch2.skipVersion("v0.42.8")
            val launch3 = AppUpdateController(
                scope = scope,
                baseHttp = fakeHttp,
                prefs = sharedPrefs,
                platform = AppUpdatePlatform.Android,
                currentTag = "v0.42.6",
            )
            launch3.checkOnLaunch()
            val st3 = withTimeout(5_000) { launch3.state.first { it.checkedOnce } }
            assertTrue(st3.hasAppUpdate)
            assertEquals(AppUpdateModalMode.Hidden, st3.modalMode)
            assertNotNull(st3.latestRelease)

            // Fresh upgrade to v0.42.8 (already on latest): shows WhatsNew once, then records lastSeenWhatsNewTag on dismiss.
            val upgradedPrefs = InMemoryUpdatePrefs(skipped = null, lastSeenWhatsNew = "v0.42.6")
            val launchUpgraded = AppUpdateController(
                scope = scope,
                baseHttp = fakeHttp,
                prefs = upgradedPrefs,
                platform = AppUpdatePlatform.Android,
                currentTag = "v0.42.8",
            )
            launchUpgraded.checkOnLaunch()
            val stUpgraded = withTimeout(5_000) { launchUpgraded.state.first { it.checkedOnce } }
            assertFalse(stUpgraded.hasAppUpdate)
            assertEquals(AppUpdateModalMode.WhatsNew, stUpgraded.modalMode)
            launchUpgraded.dismissModal()
            assertEquals("v0.42.8", upgradedPrefs.readLastSeenWhatsNewTag())
        } finally {
            scope.cancel()
        }
    }
}
