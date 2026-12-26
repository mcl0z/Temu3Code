package com.tajchert.trefoil.ui

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class StreamingMarkdownTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before fun resetStreamingIdsBefore() {
        ShownStreamingIds.clearForTest()
    }

    @After fun resetStreamingIdsAfter() {
        ShownStreamingIds.clearForTest()
    }

    @Test fun streamingAppendedRangeHandlesAppendResetEmptyAndEqualStrings() {
        assertEquals(3 until 6, streamingAppendedRange("abc", "abcdef"))
        assertEquals(0 until 3, streamingAppendedRange("", "abc"))

        assertNull(streamingAppendedRange("abc", "abXdef"))
        assertNull(streamingAppendedRange("abc", "xyz"))
        assertNull(streamingAppendedRange("abcdef", "abc"))
        assertNull(streamingAppendedRange("", ""))
        assertNull(streamingAppendedRange("abc", ""))
        assertNull(streamingAppendedRange("abc", "abc"))
        assertNull(streamingAppendedRange("abc", "abd"))
    }

    @Test fun shownStreamingIdsPreventsStaticRemountReplayAndRespectsCap() {
        val id = "msg-stream-1"
        assertFalse(ShownStreamingIds.has(id))
        assertTrue(
            shouldAnimateStreaming(
                streaming = true,
                reducedMotion = false,
                remounted = ShownStreamingIds.has(id),
                text = "Hello",
                textAtMount = "Hello",
            ),
        )

        ShownStreamingIds.mark(id)
        assertTrue(ShownStreamingIds.has(id))

        // Remounted with identical text: must not replay entrance fade.
        assertFalse(
            shouldAnimateStreaming(
                streaming = true,
                reducedMotion = false,
                remounted = ShownStreamingIds.has(id),
                text = "Hello",
                textAtMount = "Hello",
            ),
        )

        // New text arrives after remount: animation reactivates.
        assertTrue(
            shouldAnimateStreaming(
                streaming = true,
                reducedMotion = false,
                remounted = ShownStreamingIds.has(id),
                text = "Hello world",
                textAtMount = "Hello",
            ),
        )

        // Reduced motion or non-streaming always suppresses animation.
        assertFalse(shouldAnimateStreaming(streaming = true, reducedMotion = true, remounted = false, text = "Hello world", textAtMount = "Hello"))
        assertFalse(shouldAnimateStreaming(streaming = false, reducedMotion = false, remounted = false, text = "Hello world", textAtMount = "Hello"))

        // Bounded capacity (256): oldest entry is evicted after exceeding cap.
        ShownStreamingIds.clearForTest()
        for (i in 0..300) {
            ShownStreamingIds.mark("bounded-$i")
        }
        assertFalse(ShownStreamingIds.has("bounded-0"))
        assertFalse(ShownStreamingIds.has("bounded-44"))
        assertTrue(ShownStreamingIds.has("bounded-45"))
        assertTrue(ShownStreamingIds.has("bounded-300"))
    }

    @Test fun rememberStreamingAnnotatedStringFadesAppendedTailWithoutDroppingStyles() {
        val initial = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Hello") }
        }
        val appended = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Hello") }
            append(" world")
        }
        val baseState = mutableStateOf(initial)
        val activeState = mutableStateOf(true)
        var rendered: AnnotatedString? = null

        compose.setContent {
            TrefoilTheme {
                val value = rememberStreamingAnnotatedString(baseState.value, active = activeState.value)
                SideEffect { rendered = value }
            }
        }
        compose.waitForIdle()
        assertSame(initial, rendered)

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            baseState.value = appended
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(100L)
        compose.mainClock.advanceTimeByFrame()

        val midStream = rendered!!
        assertEquals("Hello world", midStream.text)
        assertNotNull(
            "Existing bold span should remain intact",
            midStream.spanStyles.firstOrNull {
                it.start == 0 && it.end == 5 && it.item.fontWeight == FontWeight.Bold
            },
        )
        val fadingSpans = midStream.spanStyles.filter {
            it.start >= 5 && it.end <= 11 && it.item.color.alpha < 1f
        }
        assertTrue(
            "Newly appended range [5, 11) should fade with feathered alpha spans < 1f",
            fadingSpans.isNotEmpty(),
        )

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertSame(appended, rendered)

        // Inactive mode returns original base zero-overhead even on further text growth.
        activeState.value = false
        val afterStop = buildAnnotatedString {
            append(appended)
            append("!")
        }
        baseState.value = afterStop
        compose.waitForIdle()
        assertSame(afterStop, rendered)
    }

    @Test fun streamingMarkdownRendersThreeIncrementsRemountsAndSettles() {
        val textState = mutableStateOf("Paragraph 1")
        val streamingState = mutableStateOf(true)
        val mountedState = mutableStateOf(true)
        val streamId = "ui-stream-1"

        compose.setContent {
            TrefoilTheme {
                if (mountedState.value) {
                    Box(Modifier.width(380.dp)) {
                        MarkdownContent(
                            text = textState.value,
                            modifier = Modifier.fillMaxWidth(),
                            streaming = streamingState.value,
                            streamingId = streamId,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Paragraph 1").assertExists()
        assertTrue(ShownStreamingIds.has(streamId))

        // Increment 1: append text to paragraph 1.
        textState.value = "Paragraph 1 with **more** text"
        compose.waitForIdle()
        compose.onNodeWithText("Paragraph 1 with more text").assertExists()

        // Increment 2: insert paragraph 2.
        textState.value = "Paragraph 1 with **more** text\n\nParagraph 2 arrives"
        compose.waitForIdle()
        compose.onNodeWithText("Paragraph 1 with more text").assertExists()
        compose.onNodeWithText("Paragraph 2 arrives").assertExists()

        // Simulate LazyColumn recycle/remount with unchanged text, then stream increment 3.
        mountedState.value = false
        compose.waitForIdle()
        mountedState.value = true
        compose.waitForIdle()
        compose.onNodeWithText("Paragraph 1 with more text").assertExists()
        compose.onNodeWithText("Paragraph 2 arrives").assertExists()

        // Increment 3: append tail to paragraph 2 and end stream.
        textState.value = "Paragraph 1 with **more** text\n\nParagraph 2 arrives cleanly"
        compose.waitForIdle()
        streamingState.value = false
        compose.waitForIdle()

        compose.onNodeWithText("Paragraph 1 with more text").assertExists()
        compose.onNodeWithText("Paragraph 2 arrives cleanly").assertExists()
    }

    @Test fun streamingMarkdownRespectsAnimationsOffSetting() {
        val resolver = compose.activity.contentResolver
        val previousScale = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            val textState = mutableStateOf("")
            val streamingState = mutableStateOf(true)
            var animationsOffObserved = false

            compose.setContent {
                TrefoilTheme {
                    val off = rememberAnimationsOff()
                    SideEffect { animationsOffObserved = off }
                    Box(Modifier.width(380.dp)) {
                        MarkdownContent(
                            text = textState.value,
                            modifier = Modifier.fillMaxWidth(),
                            streaming = streamingState.value,
                            streamingId = "ui-stream-reduced-motion",
                        )
                    }
                }
            }
            compose.waitForIdle()
            assertTrue(animationsOffObserved)

            textState.value = "First chunk"
            compose.waitForIdle()
            compose.onNodeWithText("First chunk").assertExists()

            textState.value = "First chunk extended"
            compose.waitForIdle()
            compose.onNodeWithText("First chunk extended").assertExists()

            textState.value = "First chunk extended\n\nSecond chunk"
            compose.waitForIdle()
            streamingState.value = false
            compose.waitForIdle()

            compose.onNodeWithText("First chunk extended").assertExists()
            compose.onNodeWithText("Second chunk").assertExists()
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
        }
    }

    @Test fun streamingMarkdownSupportsHeadingsQuotesListsCodeAndImages() {
        val textState = mutableStateOf("## Title")
        val streamingState = mutableStateOf(true)

        compose.setContent {
            TrefoilTheme {
                Box(Modifier.width(380.dp)) {
                    MarkdownContent(
                        text = textState.value,
                        modifier = Modifier.fillMaxWidth(),
                        streaming = streamingState.value,
                        streamingId = "ui-stream-blocks",
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Title").assertExists()

        textState.value = "## Title updated\n\n> Quoted line\n\n- First item\n- Second item"
        compose.waitForIdle()
        compose.onNodeWithText("Title updated").assertExists()
        compose.onNodeWithText("Quoted line").assertExists()
        compose.onNodeWithText("First item").assertExists()
        compose.onNodeWithText("Second item").assertExists()

        textState.value = "## Title updated\n\n> Quoted line\n\n- First item\n- Second item extended\n\n```kotlin\nval x = 1\n```\n\n![Shot](/work/shot.png)"
        compose.waitForIdle()
        streamingState.value = false
        compose.waitForIdle()

        compose.onNodeWithText("Second item extended").assertExists()
        compose.onNodeWithText("val x = 1").assertExists()
        compose.onNodeWithText("Image: Shot").assertExists()
    }

    @Test fun enteringActiveLongStreamingThreadFromHomeDoesNotReplayAllParagraphsAndDrawsRoundedCodePills() {
        val preExisting = """
            First paragraph already generated while user was on Home with `zoomedWindowSizeDp` and `zoomedFold`.

            Second paragraph also already generated before entering the conversation screen.

            - First pre-existing item
            - Second pre-existing item
        """.trimIndent()
        val textState = mutableStateOf(preExisting)
        val streamingState = mutableStateOf(true)
        var capturedAnnotated: AnnotatedString? = null

        compose.mainClock.autoAdvance = false
        compose.setContent {
            TrefoilTheme {
                val sample = rememberInline("Check `zoomedWindowSizeDp` pill")
                SideEffect { capturedAnnotated = sample }
                Box(Modifier.width(380.dp)) {
                    MarkdownContent(
                        text = textState.value,
                        modifier = Modifier.fillMaxWidth(),
                        streaming = streamingState.value,
                        streamingId = "ui-stream-mid-entry",
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()

        // Inline code must carry rounded pill annotation with transparent SpanStyle background (never sharp rect).
        val annotated = capturedAnnotated!!
        val pills = annotated.getStringAnnotations(INLINE_CODE_PILL_TAG, 0, annotated.length)
        assertEquals(1, pills.size)
        assertEquals("zoomedWindowSizeDp", annotated.text.substring(pills[0].start, pills[0].end))
        assertTrue(
            "Inline code SpanStyle background must be Transparent so drawInlineCodePills renders rounded corners",
            annotated.spanStyles.none { it.item.background != androidx.compose.ui.graphics.Color.Transparent },
        )

        // All pre-existing paragraphs and list items are immediately mounted without resetting initialNodeCount to 0.
        compose.onNodeWithText("Second paragraph also already generated before entering the conversation screen.").assertExists()
        compose.onNodeWithText("First pre-existing item").assertExists()
        compose.onNodeWithText("Second pre-existing item").assertExists()

        // Appending new tail tokens continues streaming smoothly at the bottom item only.
        compose.runOnUiThread {
            textState.value = "$preExisting newly streamed tail"
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Second pre-existing item newly streamed tail").assertExists()
    }
}
