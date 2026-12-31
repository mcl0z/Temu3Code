package com.tajchert.trefoil.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.downloads.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FileDownloadCardsTest {
    @get:Rule val compose = createComposeRule()
    private val originalLocale = Locale.getDefault()
    private val apk = RemoteFileReference(path = "/fixture/client/build/mymess-586-dev.apk", fileName = "mymess-586-dev.apk")
    private val key = DownloadKey("environment", "thread", apk.identity)
    private val saved = CompletedDownload(Uri.parse("content://media/external/downloads/123"), apk.fileName, DownloadFileActions.APK_MIME, 24_000_000)

    @After fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    @Test fun prosePathCardDownloadsFromItsOriginAndNeverInstallsOnDownload() {
        var requested: Triple<String, String, RemoteFileReference>? = null
        var installs = 0
        val message = ConversationMessage("answer", "assistant", "Path: `${apk.path}`")
        compose.setContent { TrefoilTheme { CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi(
            "environment", "thread", true, onDownload = { e, t, r -> requested = Triple(e, t, r) }, onInstall = { installs++ })) {
            MessageFileCards(message)
        } } }
        compose.onNodeWithText(apk.fileName).assertExists()
        compose.onNodeWithContentDescription("Download ${apk.fileName}").performClick()
        assertEquals(Triple("environment", "thread", apk), requested)
        assertEquals(0, installs)
    }

    @Test fun staleCardDisablesDownloadAndStreamingPartialPathsStayHidden() {
        compose.setContent { TrefoilTheme { CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi("environment", "thread")) {
            Column {
                DownloadFileCard(apk)
                MessageFileCards(ConversationMessage("stream", "assistant", "Path: `/fixture/incomplete.apk`", streaming = true))
            }
        } } }
        compose.onNodeWithContentDescription("Download ${apk.fileName}").assertIsNotEnabled()
        compose.onNodeWithText("incomplete.apk").assertDoesNotExist()
    }

    @Test fun assistantArtifactsDeferUntilActiveTurnFinishesWhileUserAttachmentsStayVisible() {
        val activeRun = com.tajchert.trefoil.core.model.ConversationRun("run-2", "running")
        val doneRun = com.tajchert.trefoil.core.model.ConversationRun("run-1", "completed", turnEnded = true)
        val activeAssistant = ConversationMessage("a2", "assistant", "Built `/fixture/app.apk`", runId = "run-2", ordinal = 3)
        val oldAssistant = ConversationMessage("a1", "assistant", "Built `/fixture/old.apk`", runId = "run-1", ordinal = 1)
        val userMsg = ConversationMessage("u2", "user", "Check `/fixture/input.apk`", runId = "run-2", ordinal = 2)

        assertTrue(shouldDeferMessageArtifacts(activeAssistant, activeRunId = "run-2", runs = listOf(doneRun, activeRun), turnEnded = false))
        assertFalse(shouldDeferMessageArtifacts(oldAssistant, activeRunId = "run-2", runs = listOf(doneRun, activeRun), turnEnded = false))
        assertFalse(shouldDeferMessageArtifacts(userMsg, activeRunId = "run-2", runs = listOf(doneRun, activeRun), turnEnded = false))
        // Once the active turn ends (either turnEnded = true or activeRunId = null with completed run), artifacts render.
        assertFalse(shouldDeferMessageArtifacts(activeAssistant, activeRunId = "run-2", runs = listOf(doneRun, activeRun.copy(turnEnded = true)), turnEnded = true))
        assertFalse(shouldDeferMessageArtifacts(activeAssistant, activeRunId = null, runs = listOf(doneRun, activeRun.copy(status = "completed", turnEnded = true)), turnEnded = false))
    }

    @Test fun assistantTurnArtifactsConsolidateToFinalResponseAndWaitForWholeTurn() {
        val messages = listOf(
            ConversationMessage("u1", "user", "First turn"),
            ConversationMessage("a1", "assistant", "Progress `/src/A.kt`", runId = "r1"),
            ConversationMessage("a2", "assistant", "Done `/src/B.kt` and `/src/A.kt`", runId = "r2"),
            ConversationMessage("u2", "user", "Second turn"),
            ConversationMessage("a3", "assistant", "Progress `/src/C.kt`", runId = "r3"),
            ConversationMessage("a4", "assistant", "More progress `/src/D.kt`", runId = "r4"),
        )
        val completedRuns = listOf(
            ConversationRun("r1", "completed", turnEnded = true),
            ConversationRun("r2", "completed", turnEnded = true),
            ConversationRun("r3", "completed", turnEnded = true),
            ConversationRun("r4", "completed", turnEnded = true),
        )

        // While the trailing turn is still working (e.g. background-wake loop), earlier completed turn shows once on a2,
        // while the active trailing turn hides artifacts on both a3 and a4.
        val whileWorking = resolveAssistantTurnArtifacts(
            messages = messages,
            trailingTurnWorking = true,
            activeRunId = "r5",
            runs = completedRuns,
            drawsInline = false,
        )
        assertEquals(setOf("a2"), whileWorking.keys)
        assertEquals(listOf("A.kt", "B.kt"), whileWorking["a2"]?.map { it.fileName })
        assertNull(whileWorking["a1"])
        assertNull(whileWorking["a3"])
        assertNull(whileWorking["a4"])

        // Once the whole trailing turn finishes, a3 stays clean and a4 consolidates C.kt + D.kt.
        val afterDone = resolveAssistantTurnArtifacts(
            messages = messages,
            trailingTurnWorking = false,
            activeRunId = null,
            runs = completedRuns,
            drawsInline = false,
        )
        assertEquals(setOf("a2", "a4"), afterDone.keys)
        assertEquals(listOf("C.kt", "D.kt"), afterDone["a4"]?.map { it.fileName })
        assertNull(afterDone["a3"])
    }

    @Test fun progressCanBeCancelledAndCompletedApkActionsWorkOffline() {
        val download = androidx.compose.runtime.mutableStateOf(FileDownloadState(apk, DownloadStatus.Downloading, 12_000_000, 24_000_000))
        var cancels = 0; var installs = 0; var shares = 0
        compose.setContent { TrefoilTheme { Surface { CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi(
            "environment", "thread", downloads = mapOf(key to download.value), onCancel = { _, _, _ -> cancels++ },
            onInstall = { assertEquals(saved, it); installs++ }, onShare = { assertEquals(saved, it); shares++ })) {
            Box(Modifier.width(379.dp).padding(8.dp)) { DownloadFileCard(apk) }
        } } } }
        compose.onNode(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo(.5f, 0f..1f))).assertExists()
        compose.onNodeWithContentDescription("Cancel download ${apk.fileName}").performClick()
        assertEquals(1, cancels)
        compose.runOnIdle { download.value = download.value.copy(status = DownloadStatus.Complete, completed = saved) }
        assertEquals(0, installs)
        compose.onNodeWithText("Install").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("Share ${apk.fileName}").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("Download fresh copy of ${apk.fileName}").assertIsNotEnabled()
        assertEquals(1, installs); assertEquals(1, shares)
        compose.waitForIdle()
        val output = File("build/reports/ui/file-download-apk.png").apply { parentFile?.mkdirs() }
        output.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun genericCompletedFileOpensAndFailedDownloadOffersExplicitRetry() {
        val document = RemoteFileReference(path = "/fixture/report.pdf", fileName = "report.pdf")
        val complete = CompletedDownload(Uri.parse("content://media/external/downloads/124"), document.fileName, "application/pdf", 100)
        var opened = false; var retries = 0
        compose.setContent { TrefoilTheme { CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi(
            "environment", "thread", true, downloads = mapOf(
                DownloadKey("environment", "thread", document.identity) to FileDownloadState(document, DownloadStatus.Complete, completed = complete),
                key to FileDownloadState(apk, DownloadStatus.Failed)), onOpen = { opened = it == complete }, onDownload = { _, _, _ -> retries++ })) {
            Column { DownloadFileCard(document); DownloadFileCard(apk) }
        } } }
        compose.onNodeWithText("Open").performClick()
        compose.onNodeWithContentDescription("Retry download ${apk.fileName}").performClick()
        assertTrue(opened); assertEquals(1, retries)
        compose.onNodeWithText("Install").assertDoesNotExist()
    }

    @Test fun completedBuildCanBeExplicitlyDownloadedAgain() {
        var downloads = 0
        compose.setContent { TrefoilTheme { CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi(
            "environment", "thread", true, mapOf(key to FileDownloadState(apk, DownloadStatus.Complete, completed = saved)),
            onDownload = { _, _, _ -> downloads++ })) { DownloadFileCard(apk) } } }
        compose.onNodeWithContentDescription("Download fresh copy of ${apk.fileName}").assertIsEnabled().performClick()
        assertEquals(1, downloads)
    }

    @Test fun oneOrTwoFilesRenderStandaloneCardsWithoutGroupToggle() {
        val message = ConversationMessage("two", "assistant", "Updated `/src/One.kt` and `/src/Two.kt`.")
        compose.setContent {
            TrefoilTheme {
                CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi("environment", "thread", true)) {
                    MessageFileCards(message)
                }
            }
        }
        compose.onNodeWithTag("file-group-toggle").assertDoesNotExist()
        compose.onNodeWithText("One.kt").assertExists()
        compose.onNodeWithText("Two.kt").assertExists()
        compose.onNodeWithContentDescription("Download One.kt").assertExists()
        compose.onNodeWithContentDescription("Download Two.kt").assertExists()
    }

    @Test fun messageGroupShowsLiveEditCountsThenReplacesThemWithCheckpointTotals() {
        val message = ConversationMessage("answer", "assistant",
            "Files: `/repo/version.json` `/repo/src/Update.kt` `/repo/keystore.properties`", runId = "run")
        val edits = listOf(
            ToolActivity("e", "edit_file", kind = "dynamic_tool", status = "completed", runId = "run",
                input = """{"Path":"/repo/version.json","Target":"old","Replacement":"new"}"""),
            ToolActivity("k", "File change", kind = "file_change", status = "completed", runId = "run",
                fileName = "src/Update.kt", additions = 7, deletions = 2),
        )
        val checkpoints = androidx.compose.runtime.mutableStateOf(emptyList<ThreadCheckpoint>())
        compose.setContent {
            TrefoilTheme {
                CompositionLocalProvider(
                    LocalFileDownloadUi provides FileDownloadUi("environment", "thread", true),
                    LocalArtifactEdits provides ArtifactEdits("/repo", listOf(ConversationRun("run", "running", ordinal = 39)), checkpoints.value, edits),
                ) { MessageFileCards(message) }
            }
        }
        compose.onNodeWithText("+8").assertExists()
        compose.onNodeWithText("−3").assertExists()
        compose.onNodeWithTag("file-group-toggle").performClick()
        compose.onNodeWithText("+7").assertIsDisplayed()
        compose.onNodeWithText("−2").assertIsDisplayed()
        compose.onNodeWithText("keystore.properties").assertExists()
        compose.runOnIdle {
            checkpoints.value = listOf(ThreadCheckpoint("cp", 39, CheckpointStatus.Ready, listOf(
                CheckpointFile("version.json", "modified", 3, 2),
                CheckpointFile("src/Update.kt", "modified", 5, 4),
                CheckpointFile("other/Update.kt", "modified", 50, 30),
            )))
        }
        compose.onNodeWithText("+7").assertDoesNotExist()
        compose.onNodeWithText("+5").assertIsDisplayed()
        compose.onNodeWithText("−6").assertExists()
        compose.onNodeWithText("+8").assertExists()
    }

    @Test fun editCountsDoNotLeakAcrossTurnsOrSameNameFiles() {
        val file = RemoteFileReference(path = "/repo/src/A.kt", fileName = "A.kt")
        val edit = ToolActivity("a", "File change", kind = "file_change", status = "completed",
            fileName = "src/A.kt", runId = "first", additions = 3, deletions = 1)
        val index = ArtifactEdits("/repo", emptyList(), emptyList(), listOf(
            edit, edit.copy(id = "b"), edit.copy(id = "c", status = "failed"),
            edit.copy(id = "d", fileName = "other/A.kt"), edit.copy(id = "e", kind = "read", title = "Read"),
        ))
        assertEquals(6 to 2, index.counts("first", listOf(file))[file])
        assertTrue(index.counts("second", listOf(file)).isEmpty())
        assertTrue(index.counts(null, listOf(file)).isEmpty())
    }

    @Test fun eightSourceFilesCollapseByDefaultAndExpandProgressively() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val paths = (1..8).joinToString(" ") { "`/src/File$it.kt`" }
        val message = ConversationMessage("eight", "assistant", "Edited $paths")
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi("environment", "thread", true)) {
                        MessageFileCards(message)
                    }
                }
            }
        }

        compose.onNodeWithTag("file-group-toggle").assertExists()
        compose.onNodeWithText("8 files").assertExists()
        compose.onNodeWithText("File1.kt · File2.kt +6").assertExists()
        compose.onNodeWithText("File1.kt").assertDoesNotExist()
        compose.onNodeWithText("File8.kt").assertDoesNotExist()

        compose.onNodeWithTag("file-group-toggle").performClick()
        (1..6).forEach { compose.onNodeWithText("File$it.kt").assertExists() }
        compose.onNodeWithText("File7.kt").assertDoesNotExist()
        compose.onNodeWithText("File8.kt").assertDoesNotExist()
        // Idle regular files omit redundant "File" subtitle.
        compose.onNodeWithText("File").assertDoesNotExist()
        compose.onNodeWithTag("file-group-show-all").assertExists()
        compose.onNodeWithText("Show all 8 files").assertExists()

        compose.onNodeWithTag("file-group-show-all").performClick()
        (1..8).forEach { compose.onNodeWithText("File$it.kt").assertExists() }
        compose.onNodeWithTag("file-group-show-all").assertDoesNotExist()
    }

    @Test fun priorityApkStaysStandaloneAboveCollapsedSourceGroup() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val prose = (1..5).joinToString(" ") { "`/src/Module$it.kt`" }
        val message = ConversationMessage("mixed", "assistant", "Build `/build/app-release.apk` from $prose")
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi("environment", "thread", true)) {
                        MessageFileCards(message)
                    }
                }
            }
        }

        // APK stays outside as a compact DownloadFileCard with variant tag instead of redundant "Android package".
        compose.onNodeWithText("app-release.apk").assertExists()
        compose.onNodeWithText("release").assertExists()
        compose.onNodeWithText("Android package").assertDoesNotExist()
        compose.onNodeWithContentDescription("Download app-release.apk").assertExists()

        // Remaining 5 .kt files are collapsed into one group card.
        compose.onNodeWithTag("file-group-toggle").assertExists()
        compose.onNodeWithText("5 files").assertExists()
        compose.onNodeWithText("Module1.kt").assertDoesNotExist()

        compose.onNodeWithTag("file-group-toggle").performClick()
        (1..5).forEach { compose.onNodeWithText("Module$it.kt").assertExists() }
        compose.onNodeWithTag("file-group-show-all").assertDoesNotExist()
    }

    @Test fun threePriorityDeliverablesCollapseIntoGroupCard() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val message = ConversationMessage(
            "apks",
            "assistant",
            "Builds: `/build/a.apk` `/build/b.apk` `/build/c.apk`",
        )
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi("environment", "thread", true)) {
                        MessageFileCards(message)
                    }
                }
            }
        }
        compose.onNodeWithTag("file-tray").assertExists()
        compose.onNodeWithTag("file-tray-more-heroes").assertExists()
        compose.onNodeWithText("a.apk").assertExists()
        compose.onNodeWithText("b.apk").assertExists()
        compose.onNodeWithText("c.apk").assertDoesNotExist()
        compose.onNodeWithText("Android package").assertDoesNotExist()
        compose.onNodeWithTag("file-tray-more-heroes").performClick()
        compose.onNodeWithText("c.apk").assertExists()
    }

    @Test fun compactGroupRowsSupportDownloadCancelAndCompletedActions() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val f1 = RemoteFileReference(path = "/src/A.kt", fileName = "A.kt")
        val f2 = RemoteFileReference(path = "/src/B.kt", fileName = "B.kt")
        val f3 = RemoteFileReference(path = "/src/C.kt", fileName = "C.kt")
        val completedB = CompletedDownload(Uri.parse("content://media/external/downloads/200"), "B.kt", "text/plain", 2048)
        val downloads = mapOf(
            DownloadKey("environment", "thread", f1.identity) to FileDownloadState(f1, DownloadStatus.Downloading, 512, 1024),
            DownloadKey("environment", "thread", f2.identity) to FileDownloadState(f2, DownloadStatus.Complete, completed = completedB),
        )
        var cancelled: RemoteFileReference? = null
        var downloaded: RemoteFileReference? = null
        var opened: CompletedDownload? = null
        var shared: CompletedDownload? = null
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    CompositionLocalProvider(
                        LocalFileDownloadUi provides FileDownloadUi(
                            environmentId = "environment",
                            threadId = "thread",
                            canDownload = true,
                            downloads = downloads,
                            onDownload = { _, _, r -> downloaded = r },
                            onCancel = { _, _, r -> cancelled = r },
                            onOpen = { opened = it },
                            onShare = { shared = it },
                        ),
                    ) {
                        CompactFileGroupCard(listOf(f1, f2, f3))
                    }
                }
            }
        }

        compose.onNodeWithText("3 files · 1 downloading · 1 saved").assertExists()
        compose.onNodeWithTag("file-group-toggle").performClick()

        compose.onNodeWithContentDescription("Cancel download A.kt").performClick()
        assertEquals(f1, cancelled)

        compose.onNodeWithContentDescription("Share B.kt").performClick()
        assertEquals(completedB, shared)
        compose.onNodeWithContentDescription("Open B.kt").performClick()
        assertEquals(completedB, opened)

        compose.onNodeWithContentDescription("Download C.kt").performClick()
        assertEquals(f3, downloaded)
    }

    @Test fun chineseLocaleRendersLocalizedGroupSummaryAndShowAllButton() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val zhConfig = Configuration().apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
        val paths = (1..8).joinToString(" ") { "`/src/File$it.kt`" }
        val message = ConversationMessage("zh-eight", "assistant", "修改了 $paths")
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides zhConfig) {
                TrefoilTheme {
                    CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi("environment", "thread", true)) {
                        MessageFileCards(message)
                    }
                }
            }
        }

        compose.onNodeWithText("8 个文件").assertExists()
        compose.onNodeWithTag("file-group-toggle").performClick()
        compose.onNodeWithText("显示全部 8 个文件").assertExists()
    }

    @Test fun trayShowsHeroTilesAndGroupAndSaveAllSkipsSavedFiles() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val message = ConversationMessage(
            "tray",
            "assistant",
            "Built `/build/app.apk`, `/build/win.msi` and `/build/win.zip` from `/src/A.kt` `/src/B.kt`",
        )
        val builtApk = RemoteFileReference(path = "/build/app.apk", fileName = "app.apk")
        val savedApk = CompletedDownload(Uri.parse("content://media/external/downloads/300"), "app.apk", DownloadFileActions.APK_MIME, 1024)
        val requested = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi(
                        "environment", "thread", true,
                        downloads = mapOf(DownloadKey("environment", "thread", builtApk.identity) to FileDownloadState(builtApk, DownloadStatus.Complete, completed = savedApk)),
                        onDownload = { _, _, r -> requested += r.fileName },
                    )) { MessageFileCards(message) }
                }
            }
        }
        compose.onNodeWithTag("file-tray").assertExists()
        compose.onNodeWithText("Deliverables").assertExists()
        compose.onNodeWithText("3 packages · 2 files").assertExists()
        compose.onNodeWithTag("file-hero-card").assertExists()
        compose.onNodeWithText("Install").assertExists()
        compose.onAllNodesWithTag("file-tile").assertCountEquals(2)
        compose.onNodeWithText("2 files").assertExists()
        compose.onNodeWithTag("file-tray-save-all").performClick()
        assertEquals(listOf("win.msi", "win.zip", "A.kt", "B.kt"), requested)
    }

    @Test fun multiArchitectureApksPrioritizeArm64AndUniversalAndCollapseOverflow() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val message = ConversationMessage(
            "multi-apk",
            "assistant",
            "Built `/build/app-armeabi-v7a-release.apk`, `/build/app-x86-release.apk`, `/build/app-arm64-v8a-release.apk`, `/build/app-universal-release.apk`, `/build/app-release.apk` with `/src/A.kt` `/src/B.kt`",
        )
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi("environment", "thread", true)) {
                        MessageFileCards(message)
                    }
                }
            }
        }
        compose.onNodeWithTag("file-tray").assertExists()
        // Top 2 prioritized builds (arm64-v8a & universal) are shown immediately; remaining 3 fold behind overflow toggle.
        compose.onNodeWithText("app-arm64-v8a-release.apk").assertExists()
        compose.onNodeWithText("app-universal-release.apk").assertExists()
        compose.onNodeWithText("app-armeabi-v7a-release.apk").assertDoesNotExist()
        compose.onNodeWithTag("file-tray-more-heroes").assertExists().performClick()
        compose.onNodeWithText("app-armeabi-v7a-release.apk").assertExists()
        compose.onNodeWithText("app-x86-release.apk").assertExists()
        compose.onNodeWithText("app-release.apk").assertExists()
    }

    @Test fun threadSheetFiltersByKindAndMarksOlderBuildsSuperseded() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val groups = ThreadArtifactIndex().collect(listOf(
            ConversationMessage("a1", "assistant", "Built `/build/app-36-release.apk`"),
            ConversationMessage("a2", "assistant", "Built `/build/app-37-release.apk` with `/build/NOTES.md`"),
        ))
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi("environment", "thread", true)) {
                        ThreadArtifactsSheet(groups, onDismiss = {})
                    }
                }
            }
        }
        compose.onNodeWithText("Thread deliverables").assertExists()
        compose.onNodeWithText("Latest").assertExists()
        compose.onNodeWithText("app-37-release.apk").assertExists()
        compose.onNodeWithText("Superseded").assertExists()
        compose.onNodeWithText("NOTES.md").assertExists()
        compose.onNodeWithText("Packages 2").performClick()
        compose.onNodeWithText("NOTES.md").assertDoesNotExist()
        compose.onNodeWithText("app-36-release.apk").assertExists()
    }

    @Test fun assistantTurnArtifactMemoAndDeliveryMemoKeepMapReferenceAcrossStreamingDeltas() {
        val runs = listOf(
            com.tajchert.trefoil.core.model.ConversationRun("r1", "completed", turnEnded = true),
            com.tajchert.trefoil.core.model.ConversationRun("r2", "running", turnEnded = false),
        )
        val u1 = ConversationMessage("u1", "user", "Build v1", runId = "r1", ordinal = 0)
        val a1 = ConversationMessage("a1", "assistant", "Built `/build/v1.apk` and ![Preview](/tmp/p.png)", runId = "r1", ordinal = 1)
        val u2 = ConversationMessage("u2", "user", "Build v2", runId = "r2", ordinal = 2)
        val artifactMemo = AssistantTurnArtifactMemo()
        val deliveryMemo = UserMessageDeliveryStatusMemo()

        val baseMessages = listOf(u1, a1, u2, ConversationMessage("a2", "assistant", "Working on ", streaming = true, runId = "r2", ordinal = 3))
        val firstArtifacts = artifactMemo.resolve(baseMessages, trailingTurnWorking = true, activeRunId = "r2", runs = runs, drawsInline = true)
        val firstDeliveries = deliveryMemo.resolve(baseMessages, runs = runs, activeRunId = "r2")
        assertEquals(
            resolveAssistantTurnArtifacts(baseMessages, trailingTurnWorking = true, activeRunId = "r2", runs = runs, drawsInline = true),
            firstArtifacts,
        )

        for (chunk in listOf("Working on `/build/", "Working on `/build/v2.apk`", "Working on `/build/v2.apk` almost done")) {
            val tickMessages = listOf(u1, a1, u2, ConversationMessage("a2", "assistant", chunk, streaming = true, runId = "r2", ordinal = 3))
            val nextArtifacts = artifactMemo.resolve(tickMessages, trailingTurnWorking = true, activeRunId = "r2", runs = runs, drawsInline = true)
            val nextDeliveries = deliveryMemo.resolve(tickMessages, runs = runs, activeRunId = "r2")
            assertSame(firstArtifacts, nextArtifacts)
            assertSame(firstArtifacts["a1"], nextArtifacts["a1"])
            assertSame(firstDeliveries, nextDeliveries)
        }

        val settledRuns = listOf(
            com.tajchert.trefoil.core.model.ConversationRun("r1", "completed", turnEnded = true),
            com.tajchert.trefoil.core.model.ConversationRun("r2", "completed", turnEnded = true),
        )
        val settledMessages = listOf(u1, a1, u2, ConversationMessage("a2", "assistant", "Done `/build/v2.apk`", streaming = false, runId = "r2", ordinal = 3))
        val settledArtifacts = artifactMemo.resolve(settledMessages, trailingTurnWorking = false, activeRunId = null, runs = settledRuns, drawsInline = true)
        assertEquals(
            resolveAssistantTurnArtifacts(settledMessages, trailingTurnWorking = false, activeRunId = null, runs = settledRuns, drawsInline = true),
            settledArtifacts,
        )
        assertSame(firstArtifacts["a1"], settledArtifacts["a1"])
        assertTrue(settledArtifacts.containsKey("a2"))
    }
}
