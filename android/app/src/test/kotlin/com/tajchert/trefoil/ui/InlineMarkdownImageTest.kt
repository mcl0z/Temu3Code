package com.tajchert.trefoil.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.downloads.ImageClient
import com.tajchert.trefoil.downloads.InlineImageLoader
import com.tajchert.trefoil.downloads.fixturePng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class InlineMarkdownImageTest {
    @get:Rule val compose = createComposeRule()

    @Test fun parsesStandaloneInlineAngleBracketAndCodeFenceImages() {
        val md = """
            ### 1. First
            ![First](/work/first.png)

            Before ![Inline](</work/my shot.png>) after

            ![Remote](https://example.com/icon.png)

            ```md
            ![NotAnImage](/work/code.png)
            ```
        """.trimIndent()

        val nodes = parseMarkdown(md)
        assertEquals(
            listOf(
                MdNode.Heading(3, "1. First"),
                MdNode.Image("First", "/work/first.png"),
                MdNode.Paragraph("Before"),
                MdNode.Image("Inline", "/work/my shot.png"),
                MdNode.Paragraph("after"),
                MdNode.Image("Remote", "https://example.com/icon.png"),
                MdNode.Code("![NotAnImage](/work/code.png)", "md"),
            ),
            nodes,
        )
        assertEquals(setOf("/work/first.png", "/work/my shot.png"), inlineMarkdownImagePaths(md))
    }

    @Test fun resolveMarkdownImageReferenceValidatesHostPaths() {
        assertEquals("/work/a.png", resolveMarkdownImageReference("/work/a.png")?.path)
        assertEquals("/work/my shot.png", resolveMarkdownImageReference("file:///work/my%20shot.png#preview")?.path)
        assertNull(resolveMarkdownImageReference("https://example.com/a.png"))
        assertNull(resolveMarkdownImageReference("/work/../secret.png"))
        assertNull(resolveMarkdownImageReference("/work/app.apk"))
        assertNull(resolveMarkdownImageReference("relative/a.png"))
    }

    @Test fun messageRowRendersMarkdownImagesInPlaceWithoutDuplicatesOrBangAltText() {
        val client = ImageClient(fixturePng(400, 220))
        val ui = FileDownloadUi("fixture", "thread", canDownload = true, imageLoader = InlineImageLoader(client))
        val message = ConversationMessage(
            id = "a1",
            role = "assistant",
            text = """
                ### 1. First
                ![First preview](/fixture/first.png)

                ### 2. Second
                ![Second preview](/fixture/second.png)

                Footer note with `/fixture/notes.txt`
            """.trimIndent(),
        )

        compose.setContent {
            TrefoilTheme {
                CompositionLocalProvider(LocalFileDownloadUi provides ui) {
                    Box(Modifier.width(380.dp)) {
                        MessageRow(message, stacked = false, showMetadata = false)
                    }
                }
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("first.png").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithContentDescription("second.png").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()

        // No broken `!alt` text in prose.
        compose.onNodeWithText("!First preview", substring = true).assertDoesNotExist()
        compose.onNodeWithText("!Second preview", substring = true).assertDoesNotExist()

        // Each inline image is rendered once (not duplicated at the bottom by MessageFileCards).
        compose.onAllNodesWithContentDescription("first.png").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("second.png").assertCountEquals(1)

        // Images appear strictly in-place between their headings and the footer.
        val h1 = compose.onNodeWithText("1. First").getUnclippedBoundsInRoot()
        val img1 = compose.onNodeWithContentDescription("first.png").getUnclippedBoundsInRoot()
        val h2 = compose.onNodeWithText("2. Second").getUnclippedBoundsInRoot()
        val img2 = compose.onNodeWithContentDescription("second.png").getUnclippedBoundsInRoot()
        val footer = compose.onNodeWithText("Footer note", substring = true).getUnclippedBoundsInRoot()

        assertTrue("first.png (${img1.top}) should sit below heading 1 (${h1.bottom})", img1.top >= h1.bottom)
        assertTrue("first.png (${img1.bottom}) should sit above heading 2 (${h2.top})", img1.bottom <= h2.top)
        assertTrue("second.png (${img2.top}) should sit below heading 2 (${h2.bottom})", img2.top >= h2.bottom)
        assertTrue("second.png (${img2.bottom}) should sit above footer (${footer.top})", img2.bottom <= footer.top)

        // Non-image file reference still shows as a download card below.
        compose.onNodeWithText("notes.txt").assertExists()
    }
}
