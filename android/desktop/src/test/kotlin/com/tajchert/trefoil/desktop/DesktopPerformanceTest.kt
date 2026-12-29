package com.tajchert.trefoil.desktop

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.notifications.OpenThreadRequest
import com.tajchert.trefoil.core.session.ComposerDraft
import com.tajchert.trefoil.core.session.ComposerDraftKey
import java.nio.file.Files
import java.time.Instant
import java.util.Properties
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class DesktopPerformanceTest {
    private val now = 1750000000000L
    private fun reference(rows: List<ThreadSummary>) =
        threadSections(threadShelves(rows, now), ThreadFilter.NeedsYou).flatMap { it.threads }

    @Test fun attentionKeepsShelfOrderAndChildRollups() {
        val rng = Random(83)
        val statuses = listOf("idle", "running", "failed", "waiting_for_input", "WAITING_FOR_APPROVAL", "queued")
        val requests = listOf("user_input", "approval", "auth_refresh", null, null, null)
        repeat(50) {
            val rows = List(120) { i ->
                val parent = if (i > 0 && i % 7 == 0) (i - 1).toString() else null
                ThreadSummary(
                    if (i % 19 == 1) (i - 1).toString() else i.toString(), "project", "Row $i",
                    status = statuses.random(rng),
                    pendingRequestKind = requests.random(rng),
                    pendingRequestUserOnly = i % 3 == 0, backgroundWorkNeedsUserAction = i % 21 == 0,
                    completionHeldBackgroundWork = i % 9 == 0,
                    parentThreadId = parent, relationshipToParent = parent?.let { "subagent" },
                    sideChat = parent != null && i % 2 == 0,
                    createdAt = Instant.ofEpochMilli(now - rng.nextLong(100000)).toString(),
                    archived = i % 13 == 0, deletedAt = if (i % 31 == 0) "deleted" else null,
                    pinnedAt = if (i % 8 == 0) "pin" else null,
                    snoozedUntil = if (i % 4 == 0) Instant.ofEpochMilli(now + 5000).toString() else null,
                    settledOverride = if (i % 5 == 0) "settled" else null,
                    group = if (i % 3 == 0) ThreadGroup("g${i % 11}", "Group") else null,
                )
            }.shuffled(rng)
            for (row in rows) {
                assertEquals(threadIndicator(row).kind in NeedsYouIndicatorKinds, threadNeedsYou(row))
            }
            assertEquals(reference(rows), needsYouThreads(rows, now))
        }
    }

    @Test fun trayIgnoresMessageChurnAndPrefersCrossMachineTargets() = runBlocking {
        val local = ClientState(
            environment = SavedEnvironment("local", "Desktop", "https://example.org", ""),
            connection = ConnectionStatus.Connected,
            threads = listOf(ThreadSummary("t1", "p", "One", pendingRequestKind = "approval")),
        )
        val snapshots = List(100) { local.copy(messages = listOf(ConversationMessage("m", "assistant", "text $it"))) }
        val empty = InboxAggregationResult()
        assertEquals(listOf(DesktopTraySummary(1, OpenThreadRequest("local", "t1"))),
            desktopTrayUpdates(snapshots.asFlow(), flowOf(empty)).toList())
        val remote = InboxEntry("remote", "Work", "t2", "Two", "p", "", InboxBucket.NeedsYou, InboxActionKind.Open, now)
        val inbox = InboxAggregationResult(entries = listOf(remote.copy(bucket = InboxBucket.Working), remote, remote.copy(threadId = "t3")))
        assertEquals(DesktopTraySummary(2, OpenThreadRequest("remote", "t2")),
            desktopTrayUpdates(flowOf(local), flowOf(inbox)).single())
        assertEquals(DesktopTraySummary(0, null, true, "Desktop"),
            desktopTrayUpdates(flowOf(local.copy(threads = emptyList())), flowOf(empty)).single())
    }

    @Test fun previewReusesUnchangedDraftsAndDropsRemovedOnes() = runBlocking {
        val a = ComposerDraftKey.Reply("env", "a")
        val b = ComposerDraftKey.Reply("env", "b")
        val new = ComposerDraftKey.NewThread("env", "p")
        val first = ComposerDraft(a, "  First line  \nsecond", updatedAtMillis = 1)
        val second = ComposerDraft(b, "Old", updatedAtMillis = 2)
        val initial = mapOf<ComposerDraftKey, ComposerDraft>(a to first, b to second, new to first.copy(key = new))
        val updated = initial + (b to second.copy(text = "Edited"))
        val previews = flowOf(initial, updated, updated - a).replyPreviews().toList()
        assertEquals(first.copy(text = "First line", updatedAtMillis = 0), previews[0][a])
        assertSame(previews[0][a], previews[1][a])
        assertEquals("Edited", previews[1][b]?.text)
        assertEquals(setOf(b), previews[2].keys)
    }

    @Test fun preferenceBurstsPersistLatestValuesAndDeletes() {
        val dir = Files.createTempDirectory("desktop-writes").toFile()
        try {
            val prefs = DesktopPrefs(dir)
            val layout = DesktopPaneLayoutStore(dir)
            repeat(500) {
                prefs.setString("name", "对话 $it")
                prefs.setString("old", "remove")
                layout.saveLeftSidebarWidthDp(200f + it)
            }
            prefs.remove("old")
            layout.saveRightPanelWidthDp(330f)
            prefs.flushSync(5000)
            layout.flushSync(5000)
            val saved = DesktopPrefs(dir)
            assertEquals("对话 499", saved.getString("name"))
            assertNull(saved.getString("old"))
            val savedLayout = DesktopPaneLayoutStore(dir)
            assertEquals(699f, savedLayout.loadLeftSidebarWidthDp())
            assertEquals(330f, savedLayout.loadRightPanelWidthDp())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun largeListMatchesFullSort() {
        val rows = List(3000) { i ->
            ThreadSummary("t$i", "p", "Thread $i",
                createdAt = Instant.ofEpochMilli(now - i * 3000L).toString(),
                latestRunCompletedAt = Instant.ofEpochMilli(now - i * 2200L).toString(),
                pendingRequestKind = if (i % 173 == 0) "approval" else null)
        }.shuffled(Random(42))
        val expected = reference(rows)
        assertEquals(expected, needsYouThreads(rows, now))
        assertTrue(needsYouThreads(rows.map { it.copy(pendingRequestKind = null) }, now).isEmpty())
        // Opt-in local diagnostic: always check order, never gate CI on wall-clock timings.
        if (System.getenv("TEMU_DESKTOP_BENCH") == "1") {
            fun median(block: () -> List<ThreadSummary>): Long {
                repeat(8) { assertEquals(expected, block()) }
                return List(21) {
                    val start = System.nanoTime()
                    val result = block()
                    val micros = (System.nanoTime() - start) / 1000
                    assertEquals(expected, result)
                    micros
                }.sorted()[10]
            }
            println("Attention median us (3000 rows): full=${median { reference(rows) }}, current=${median { needsYouThreads(rows, now) }}")
        }
    }

    @Test fun renderConfigRoundTripAndPropertyMapping() {
        val dir = Files.createTempDirectory("desktop-render-config").toFile()
        try {
            val store = DesktopRenderConfigStore(dir)
            // Missing file falls back to safe defaults.
            assertEquals(DesktopRenderConfig(DesktopRenderApi.AUTO, false), store.load())

            val d3dConfig = DesktopRenderConfig(DesktopRenderApi.DIRECT3D, true)
            store.save(d3dConfig)
            assertEquals(d3dConfig, store.load())

            val openGlConfig = DesktopRenderConfig(DesktopRenderApi.OPENGL, false)
            store.save(openGlConfig)
            assertEquals(openGlConfig, store.load())

            // Unknown values fall back to AUTO / false.
            dir.resolve(DesktopRenderConfigStore.RENDER_CONFIG_FILE).writeText(
                "render_api=vulkan\nd3d_sync_live_resize=invalid\n",
                Charsets.UTF_8,
            )
            assertEquals(DesktopRenderConfig(DesktopRenderApi.AUTO, false), store.load())

            // AUTO omits skiko.renderApi; Windows sets d3d sync property.
            val winAutoProps = Properties()
            applyDesktopRenderProperties(DesktopRenderConfig(DesktopRenderApi.AUTO, false), winAutoProps, isWindows = true)
            assertNull(winAutoProps.getProperty(DesktopRenderConfigStore.SKIKO_RENDER_API_PROP))
            assertEquals("false", winAutoProps.getProperty(DesktopRenderConfigStore.SKIKO_D3D_SYNC_LIVE_RESIZE_PROP))

            // Explicit DIRECT3D / OPENGL map correctly on Windows.
            val winD3dProps = Properties()
            applyDesktopRenderProperties(d3dConfig, winD3dProps, isWindows = true)
            assertEquals("DIRECT3D", winD3dProps.getProperty(DesktopRenderConfigStore.SKIKO_RENDER_API_PROP))
            assertEquals("true", winD3dProps.getProperty(DesktopRenderConfigStore.SKIKO_D3D_SYNC_LIVE_RESIZE_PROP))

            // Non-Windows applies renderApi when explicit, never sets Windows D3D sync flag.
            val nonWinProps = Properties()
            applyDesktopRenderProperties(DesktopRenderConfig(DesktopRenderApi.OPENGL, true), nonWinProps, isWindows = false)
            assertEquals("OPENGL", nonWinProps.getProperty(DesktopRenderConfigStore.SKIKO_RENDER_API_PROP))
            assertNull(nonWinProps.getProperty(DesktopRenderConfigStore.SKIKO_D3D_SYNC_LIVE_RESIZE_PROP))

            // External JVM -D overrides are never overwritten.
            val overriddenProps = Properties().apply {
                setProperty(DesktopRenderConfigStore.SKIKO_RENDER_API_PROP, "METAL")
                setProperty(DesktopRenderConfigStore.SKIKO_D3D_SYNC_LIVE_RESIZE_PROP, "true")
            }
            applyDesktopRenderProperties(openGlConfig, overriddenProps, isWindows = true)
            assertEquals("METAL", overriddenProps.getProperty(DesktopRenderConfigStore.SKIKO_RENDER_API_PROP))
            assertEquals("true", overriddenProps.getProperty(DesktopRenderConfigStore.SKIKO_D3D_SYNC_LIVE_RESIZE_PROP))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun atomicWriteBytesWritesReplacesAndCleansTempFiles() {
        val dir = Files.createTempDirectory("desktop-atomic-write").toFile()
        try {
            val target = dir.resolve("sample.bin")
            val firstPayload = "hello-desktop".encodeToByteArray()
            atomicWriteBytes(target, firstPayload, ownerOnly = true)
            assertArrayEquals(firstPayload, target.readBytes())

            val secondPayload = ByteArray(1024) { (it * 31).toByte() }
            atomicWriteBytes(target, secondPayload, ownerOnly = false)
            assertArrayEquals(secondPayload, target.readBytes())

            val remaining = dir.listFiles()?.map { it.name }.orEmpty()
            assertEquals(listOf("sample.bin"), remaining)
        } finally {
            dir.deleteRecursively()
        }
    }
}
