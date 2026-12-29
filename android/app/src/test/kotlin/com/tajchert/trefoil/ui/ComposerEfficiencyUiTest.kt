package com.tajchert.trefoil.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.threadReferenceMarker
import com.tajchert.trefoil.core.session.ProjectEntryMatch
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp")
class ComposerEfficiencyUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val originalLocale = Locale.getDefault()

    @After fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    @Test fun detectsMentionTriggerAtLineStartOrAfterWhitespaceAndIgnoresEmails() {
        assertEquals(MentionTrigger(0..0, ""), detectMentionTrigger("@", 1))
        assertEquals(MentionTrigger(0..4, "Main"), detectMentionTrigger("@Main", 5))
        assertEquals(MentionTrigger(6..9, "src"), detectMentionTrigger("check @src", 10))
        assertEquals(MentionTrigger(6..10, "docs"), detectMentionTrigger("hello\n@docs", 11))

        assertNull(detectMentionTrigger("a@b.com", 7))
        assertNull(detectMentionTrigger("mail user@example.com", 21))
        assertNull(detectMentionTrigger("@a@b.com", 8))
        assertNull(detectMentionTrigger("@Main ", 6))
        assertNull(detectMentionTrigger("@Main", 2))
        assertNull(detectMentionTrigger("", 0))
    }

    @Test fun applyMentionSelectionReplacesTriggerAndPlacesCaretWithoutDoubleSpace() {
        val initial = TextFieldValue("check @Ma", TextRange(9))
        val trigger = detectMentionTrigger(initial.text, initial.selection.end)!!
        val updated = applyMentionSelection(initial, trigger, "@src/Main.kt ")
        assertEquals("check @src/Main.kt ", updated.text)
        assertEquals(TextRange(19), updated.selection)

        val beforeSpace = TextFieldValue("check @Ma next", TextRange(9))
        val midTrigger = detectMentionTrigger(beforeSpace.text, beforeSpace.selection.end)!!
        val midUpdated = applyMentionSelection(beforeSpace, midTrigger, "@src/Main.kt ")
        assertEquals("check @src/Main.kt next", midUpdated.text)
        assertEquals(TextRange(19), midUpdated.selection)
    }

    @Test fun buildMentionItemsExcludesCurrentArchivedDeletedAndRanksMatches() {
        val threads = listOf(
            ThreadSummary("t-curr", "p1", "Current thread"),
            ThreadSummary("t-arch", "p1", "Main archived", archived = true),
            ThreadSummary("t-del", "p1", "Main deleted", deletedAt = "2026-12-01T00:00:00Z"),
            ThreadSummary("t-1", "p1", "Main refactor", branch = "feat/main", updatedAt = "2026-12-02T10:00:00Z"),
            ThreadSummary("t-2", "p1", "Other fix", latestMessage = "Touches MainView", updatedAt = "2026-12-02T09:00:00Z"),
        )
        val files = listOf(
            ProjectEntryMatch("app/src/Other.kt", "file"),
            ProjectEntryMatch("app/src/Main.kt", "file"),
            ProjectEntryMatch("app/src/main", "directory"),
        )

        val items = buildMentionItems(
            query = "main",
            files = files,
            threads = threads,
            currentThreadId = "t-curr",
        )

        assertEquals(
            listOf("thread:t-1", "thread:t-2", "file:directory:app/src/main", "file:file:app/src/Main.kt"),
            items.map { it.id },
        )
        val threadInsertion = (items.first() as MentionMenuItem.ThreadItem).insertion
        assertEquals("${threadReferenceMarker("t-1", "Main refactor")} ", threadInsertion)
    }

    @Test fun mentionCompletionMenuDisplaysItemsLoadingEmptyAndBilingualCopy() {
        Locale.setDefault(Locale.US)
        val fileItem = MentionMenuItem.FileItem(ProjectEntryMatch("src/ui/Composer.kt", "file"))
        val dirItem = MentionMenuItem.FileItem(ProjectEntryMatch("src/ui", "directory"))
        val threadItem = MentionMenuItem.ThreadItem(ThreadSummary("t-9", "p1", "Fix build", branch = "fix/build"))
        var selected: MentionMenuItem? = null
        var loading by mutableStateOf(true)
        var items by mutableStateOf<List<MentionMenuItem>>(emptyList())

        compose.setContent {
            TrefoilTheme {
                MentionCompletionMenu(
                    items = items,
                    loading = loading,
                    onSelect = { selected = it },
                )
            }
        }

        compose.onNodeWithTag("composer-mention-menu").assertIsDisplayed()
        compose.onNodeWithTag("composer-mention-loading").assertIsDisplayed()
        compose.onNodeWithText("Searching files & threads…").assertIsDisplayed()

        loading = false
        compose.onNodeWithTag("composer-mention-empty").assertIsDisplayed()
        compose.onNodeWithText("No matching files or threads.").assertIsDisplayed()

        items = listOf(threadItem, dirItem, fileItem)
        val menu = compose.onNode(hasScrollAction())
        fun row(item: MentionMenuItem) = compose.onNodeWithTag("composer-mention-item:${item.id}")
        row(threadItem).assertIsDisplayed().assert(hasText("Thread"))
        menu.performScrollToNode(hasTestTag("composer-mention-item:${dirItem.id}"))
        row(dirItem).assertIsDisplayed().assert(hasText("Dir"))
        menu.performScrollToNode(hasTestTag("composer-mention-item:${fileItem.id}"))
        row(fileItem).assertIsDisplayed()
            .assert(hasText("Composer.kt")).assert(hasText("src/ui")).assert(hasText("File"))
            .performClick()
        compose.runOnIdle { assertEquals(fileItem, selected) }
    }

    @Test fun mentionCompletionMenuRendersChineseUnderZhLocale() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val zhConfig = Configuration().apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
        val fileItem = MentionMenuItem.FileItem(ProjectEntryMatch("src/Main.kt", "file"))
        val threadItem = MentionMenuItem.ThreadItem(ThreadSummary("t-1", "p1", "排查测试"))

        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides zhConfig) {
                TrefoilTheme {
                    MentionCompletionMenu(
                        items = listOf(threadItem, fileItem),
                        loading = false,
                        onSelect = {},
                    )
                }
            }
        }

        compose.onNodeWithTag("composer-mention-item:${threadItem.id}").assertIsDisplayed().assert(hasText("对话"))
        compose.onNodeWithTag("composer-mention-header:files").assertIsDisplayed().assert(hasText("文件"))
        compose.onNodeWithTag("composer-mention-item:${fileItem.id}").assertIsDisplayed().assert(hasText("文件"))
    }

    @Test fun queuedMessageEditDialogEditsAndSavesTrimmedText() {
        Locale.setDefault(Locale.US)
        var saved: String? = null
        var dismissed = false
        var busy by mutableStateOf(false)

        compose.setContent {
            TrefoilTheme {
                Box(Modifier.fillMaxSize()) {
                    QueuedMessageEditDialog(
                        initialText = "Initial queued prompt",
                        busy = busy,
                        onDismiss = { dismissed = true },
                        onSave = { saved = it },
                    )
                }
            }
        }

        compose.onNodeWithTag("queued-edit-dialog").assertIsDisplayed()
        compose.onNodeWithText("Edit queued message").assertIsDisplayed()
        compose.onNodeWithTag("queued-edit-input").performSemanticsAction(SemanticsActions.SetText) {
            it(AnnotatedString("   "))
        }
        compose.onNodeWithTag("queued-edit-save").assertIsNotEnabled()

        compose.onNodeWithTag("queued-edit-input").performSemanticsAction(SemanticsActions.SetText) {
            it(AnnotatedString("  Updated queued prompt  "))
        }
        compose.onNodeWithTag("queued-edit-save").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("Updated queued prompt", saved) }

        busy = true
        compose.onNodeWithText("Saving…").assertIsDisplayed()
        compose.onNodeWithTag("queued-edit-save").assertIsNotEnabled()
        compose.onNodeWithTag("queued-edit-cancel").assertIsNotEnabled()

        busy = false
        compose.onNodeWithTag("queued-edit-cancel").performClick()
        compose.runOnIdle { assertTrue(dismissed) }
    }

    @Test fun composerVoiceButtonReportsUnavailableGracefullyWhenNoSpeechService() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val zhConfig = Configuration().apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
        var unavailableMessage: String? = null
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    throw ActivityNotFoundException("No speech recognizer")
                }
            }
        }

        compose.setContent {
            CompositionLocalProvider(
                LocalConfiguration provides zhConfig,
                LocalActivityResultRegistryOwner provides owner,
            ) {
                TrefoilTheme {
                    ComposerVoiceButton(
                        enabled = true,
                        onResult = {},
                        onUnavailable = { unavailableMessage = it },
                    )
                }
            }
        }

        compose.onNodeWithTag("composer-voice-button").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals("当前设备不支持语音识别服务。", unavailableMessage)
        }
    }

    @Test fun composerVoiceButtonDispatchesSpeechIntentAndDeliversTrimmedResult() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        var recognized: String? = null
        var launchedIntent: Intent? = null
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    launchedIntent = input as Intent
                    val data = Intent().putStringArrayListExtra(
                        RecognizerIntent.EXTRA_RESULTS,
                        arrayListOf("  hello from voice  "),
                    )
                    dispatchResult(requestCode, Activity.RESULT_OK, data)
                }
            }
        }

        compose.setContent {
            CompositionLocalProvider(
                LocalConfiguration provides enConfig,
                LocalActivityResultRegistryOwner provides owner,
            ) {
                TrefoilTheme {
                    ComposerVoiceButton(
                        enabled = true,
                        onResult = { recognized = it },
                        onUnavailable = {},
                    )
                }
            }
        }

        compose.onNodeWithTag("composer-voice-button").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, launchedIntent?.action)
            assertEquals("en-US", launchedIntent?.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
            assertEquals("hello from voice", recognized)
        }
    }
}
