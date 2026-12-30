package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.RemoteFileReference
import org.junit.Assert.*
import org.junit.Test

class ArtifactLibraryTest {
    private fun ref(name: String, size: Long? = null) = RemoteFileReference(path = "/build/$name", fileName = name, sizeBytes = size)
    private fun assistant(id: String, text: String, streaming: Boolean = false) = ConversationMessage(id, "assistant", text, streaming = streaming)

    @Test fun kindsCoverBuildsDocumentsAndImages() {
        assertEquals(ArtifactKind.Apk, ref("app-release.apk").artifactKind())
        assertEquals(ArtifactKind.Installer, ref("Trefoil-windows-x64.msi").artifactKind())
        assertEquals(ArtifactKind.Archive, ref("Trefoil-portable.zip").artifactKind())
        assertEquals(ArtifactKind.Image, ref("shot.PNG").artifactKind())
        assertEquals(ArtifactKind.Pdf, ref("report.pdf").artifactKind())
        assertEquals(ArtifactKind.Html, ref("index.html").artifactKind())
        assertEquals(ArtifactKind.Text, ref("CHANGELOG.md").artifactKind())
        assertEquals(ArtifactKind.Data, ref("usage.json").artifactKind())
        assertEquals(ArtifactKind.Other, ref("Main.kt").artifactKind())
        assertTrue(ArtifactKind.Archive.isPackage())
        assertEquals("APK", ref("a.apk").badgeLabel())
        assertEquals("JSON", ref("a.json").badgeLabel())
        assertEquals("FILE", RemoteFileReference(path = "/x/Makefile", fileName = "Makefile").badgeLabel())
    }

    @Test fun summaryCountsKindsAndTotalsOnlyWhenEverySizeIsKnown() {
        val known = summarizeArtifacts(listOf(ref("a.apk", 10), ref("b.zip", 20), ref("c.png", 5), ref("d.md", 1)))
        assertEquals(ArtifactSummary(packages = 2, images = 1, others = 1, totalBytes = 36), known)
        assertNull(summarizeArtifacts(listOf(ref("a.apk", 10), ref("b.md"))).totalBytes)
    }

    @Test fun etaNeedsTotalAndPositiveRate() {
        assertEquals(2L, transferEtaSeconds(downloaded = 10, total = 30, bytesPerSecond = 10))
        assertEquals(1L, transferEtaSeconds(downloaded = 10, total = 11, bytesPerSecond = 10))
        assertNull(transferEtaSeconds(10, null, 10))
        assertNull(transferEtaSeconds(10, 30, 0))
        assertNull(transferEtaSeconds(30, 30, 10))
    }

    @Test fun trayPullsBuildsOutOfTheGroupAndNeverLeavesAGroupOfOne() {
        val apk = ref("app.apk"); val msi = ref("win.msi"); val zip = ref("win.zip")
        val a = ref("A.kt"); val b = ref("B.kt")
        val layout = trayLayout(partitionMessageFiles(listOf(apk, msi, zip, a, b)))
        assertEquals(listOf(apk), layout.heroes)
        assertEquals(listOf(msi, zip), layout.tiles)
        assertEquals(listOf(a, b), layout.grouped)

        val single = trayLayout(partitionMessageFiles(listOf(apk, msi, zip, a)))
        assertEquals(listOf(msi, zip, a), single.tiles)
        assertTrue(single.grouped.isEmpty())
    }

    @Test fun trayOnlyForAssistantTurnsThatAreNotAllOneGroup() {
        val two = listOf(ref("A.kt"), ref("B.kt"))
        assertTrue(showsArtifactTray("assistant", 2, partitionMessageFiles(two)))
        assertFalse(showsArtifactTray("user", 2, partitionMessageFiles(two)))
        assertFalse(showsArtifactTray("assistant", 1, partitionMessageFiles(two.take(1))))
        val eight = (1..8).map { ref("F$it.kt") }
        assertFalse(showsArtifactTray("assistant", 8, partitionMessageFiles(eight)))
    }

    @Test fun indexListsNewestTurnFirstKeepsNewestMentionAndSkipsStreaming() {
        val messages = listOf(
            ConversationMessage("u1", "user", "build it"),
            assistant("a1", "Built `/build/app-36.apk` and `/build/CHANGELOG.md`"),
            assistant("a2", "Built `/build/app-37.apk`; notes still in `/build/CHANGELOG.md`"),
            assistant("a3", "Working on `/build/app-38.apk`", streaming = true),
        )
        val groups = ThreadArtifactIndex().collect(messages)
        assertEquals(listOf("a2", "a1"), groups.map { it.messageId })
        assertEquals(listOf("app-37.apk", "CHANGELOG.md"), groups[0].files.map { it.fileName })
        assertEquals(listOf("app-36.apk"), groups[1].files.map { it.fileName })
    }

    @Test fun indexReparsesAMessageOnlyWhenItChanges() {
        val index = ThreadArtifactIndex()
        val first = index.collect(listOf(assistant("a1", "Built `/build/one.apk`")))
        assertEquals(listOf("one.apk"), first.single().files.map { it.fileName })
        val edited = index.collect(listOf(assistant("a1", "Built `/build/two.apk`")))
        assertEquals(listOf("two.apk"), edited.single().files.map { it.fileName })
    }

    @Test fun olderRebuildsAreSupersededButDocumentsAreNot() {
        val newer = ThreadArtifactGroup("a2", null, listOf(ref("trefoil-0.28.0-custom37-release.apk"), ref("notes.md")))
        val older = ThreadArtifactGroup("a1", null, listOf(ref("trefoil-0.28.0-custom36-release.apk"), ref("notes-2.md"), ref("other.apk")))
        val superseded = supersededArtifacts(listOf(newer, older))
        assertEquals(setOf(ref("trefoil-0.28.0-custom36-release.apk").identity), superseded)
        assertEquals(versionlessName("App-1.2.apk"), versionlessName("app-1.30.apk"))
        assertNotEquals(versionlessName("part-1.zip"), versionlessName("part-2.zip"))
        assertEquals(versionlessName("app-36-release.apk"), versionlessName("app-37-release.apk"))
        assertNotEquals(versionlessName("app-36-debug.apk"), versionlessName("app-37-release.apk"))
        assertNotEquals(versionlessName("part-1-release.zip"), versionlessName("part-2-release.zip"))
        assertNotEquals(versionlessName("app-1.2-custom3-release.apk"), versionlessName("app-1.2-custom3-debug.apk"))
    }

    @Test fun filtersSplitPackagesImagesAndDocuments() {
        val files = listOf(ref("a.apk"), ref("b.zip"), ref("c.png"), ref("d.md"), ref("e.kt"))
        assertEquals(5, files.count(ArtifactFilter.All::accepts))
        assertEquals(listOf("a.apk", "b.zip"), files.filter(ArtifactFilter.Packages::accepts).map { it.fileName })
        assertEquals(listOf("c.png"), files.filter(ArtifactFilter.Images::accepts).map { it.fileName })
        assertEquals(listOf("d.md", "e.kt"), files.filter(ArtifactFilter.Documents::accepts).map { it.fileName })
    }
}
