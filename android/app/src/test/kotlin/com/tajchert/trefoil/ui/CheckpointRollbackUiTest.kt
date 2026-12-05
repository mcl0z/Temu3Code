package com.tajchert.trefoil.ui

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tajchert.trefoil.core.session.RollbackTarget
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w400dp-h800dp")
class CheckpointRollbackUiTest {
    @get:Rule val compose = createComposeRule()
    private val originalLocale = Locale.getDefault()

    @Before fun setEnglishLocale() {
        Locale.setDefault(Locale.US)
    }

    @After fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    private fun target(hasFileCheckpoint: Boolean) = RollbackTarget(
        messageId = "msg-2",
        messageText = "Refactor checkpoint handling and add tests",
        runId = "run-2",
        targetTurnCount = 1,
        hasFileCheckpoint = hasFileCheckpoint,
        checkpointId = "cp-1",
        scopeId = "scope-1",
    )

    @Test fun withFileCheckpointOffersBothModesAndReportsSelectedRestoreFilesFlag() {
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val confirmed = mutableListOf<Boolean>()

        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    CheckpointRollbackDialog(
                        target = target(hasFileCheckpoint = true),
                        busy = false,
                        error = null,
                        onDismiss = {},
                        onConfirm = { confirmed += it },
                    )
                }
            }
        }

        compose.onNodeWithText("Refactor checkpoint handling and add tests").assertExists()
        compose.onNodeWithTag("rollback-option-conversation-only").assertExists()
        compose.onNodeWithTag("rollback-option-restore-files").assertExists()
        compose.onNodeWithText("Rewind conversation only").assertExists()
        compose.onNodeWithText("Rewind conversation & restore files").assertExists()

        // Default selection is conversation-only (restoreFiles = false)
        compose.onNodeWithTag("confirm-rollback-button").performClick()
        // Switch to restore-files (restoreFiles = true)
        compose.onNodeWithTag("rollback-option-restore-files").performClick()
        compose.onNodeWithTag("confirm-rollback-button").performClick()

        assertEquals(listOf(false, true), confirmed)
    }

    @Test fun withoutFileCheckpointHidesRestoreOptionAndAlwaysConfirmsFalse() {
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val confirmed = mutableListOf<Boolean>()

        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    CheckpointRollbackDialog(
                        target = target(hasFileCheckpoint = false),
                        busy = false,
                        error = null,
                        onDismiss = {},
                        onConfirm = { confirmed += it },
                    )
                }
            }
        }

        compose.onNodeWithTag("rollback-option-conversation-only").assertDoesNotExist()
        compose.onNodeWithTag("rollback-option-restore-files").assertDoesNotExist()
        compose.onNodeWithTag("confirm-rollback-button").performClick()

        assertEquals(listOf(false), confirmed)
    }

    @Test fun busyStateDisablesButtonsAndShowsErrorWhenPresent() {
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        var confirmCalls = 0
        var dismissCalls = 0

        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    CheckpointRollbackDialog(
                        target = target(hasFileCheckpoint = true),
                        busy = true,
                        error = "Checkpoint is stale",
                        onDismiss = { dismissCalls++ },
                        onConfirm = { confirmCalls++ },
                    )
                }
            }
        }

        compose.onNodeWithTag("confirm-rollback-button").assertIsNotEnabled()
        compose.onNodeWithTag("cancel-rollback-button").assertIsNotEnabled()
        compose.onNodeWithText("Rewinding…").assertExists()
        compose.onNodeWithText("Checkpoint is stale").assertExists()
        assertEquals(0, confirmCalls)
        assertEquals(0, dismissCalls)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h800dp")
    fun rendersChineseLocalizationUnderZhCnLocale() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)

        compose.setContent {
            TrefoilTheme {
                CheckpointRollbackDialog(
                    target = target(hasFileCheckpoint = true),
                    busy = false,
                    error = null,
                    onDismiss = {},
                    onConfirm = {},
                )
            }
        }

        compose.onNodeWithText("回滚到此消息之前？").assertExists()
        compose.onNodeWithText("仅回滚对话（保留工作区文件修改）").assertExists()
        compose.onNodeWithText("回滚对话并恢复代码文件").assertExists()
        compose.onNodeWithTag("confirm-rollback-button").assertIsEnabled()
        compose.onNodeWithText("确认回滚对话").assertExists()
        compose.onNodeWithText("取消").assertExists()
    }
}
