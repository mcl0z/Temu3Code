package com.tajchert.trefoil.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.tajchert.trefoil.core.session.INDEFINITE_SNOOZE_UNTIL
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThreadManagementExtrasUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val defaultLocale: Locale = Locale.getDefault()

    @After
    fun restoreLocale() {
        Locale.setDefault(defaultLocale)
    }

    @Test
    fun formatSnoozeRemainingLabelHandlesIndefiniteMinutesHoursDaysAndExpired() {
        val now = Instant.parse("2026-12-01T12:00:00Z")

        Locale.setDefault(Locale.US)
        assertEquals("∞", formatSnoozeRemainingLabel(INDEFINITE_SNOOZE_UNTIL, now))
        assertEquals("45m", formatSnoozeRemainingLabel("2026-12-01T12:45:00Z", now))
        assertEquals("2h", formatSnoozeRemainingLabel("2026-12-01T14:00:00Z", now))
        assertEquals("3d", formatSnoozeRemainingLabel("2026-12-04T12:00:00Z", now))
        assertNull(formatSnoozeRemainingLabel("2026-12-01T12:00:00Z", now))
        assertNull(formatSnoozeRemainingLabel("2026-12-01T11:59:00Z", now))
        assertNull(formatSnoozeRemainingLabel("not-an-instant", now))
        assertNull(formatSnoozeRemainingLabel(null, now))

        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        assertEquals("∞", formatSnoozeRemainingLabel(INDEFINITE_SNOOZE_UNTIL, now))
        assertEquals("45分钟后", formatSnoozeRemainingLabel("2026-12-01T12:45:00Z", now))
        assertEquals("2小时后", formatSnoozeRemainingLabel("2026-12-01T14:00:00Z", now))
        assertEquals("3天后", formatSnoozeRemainingLabel("2026-12-04T12:00:00Z", now))
    }

    @Test
    fun snoozeTimeBadgeRendersOnlyForValidFutureOrIndefiniteTimes() {
        val now = Instant.parse("2026-12-01T12:00:00Z")
        Locale.setDefault(Locale.US)
        compose.setContent {
            TrefoilTheme {
                SnoozeTimeBadge(snoozedUntil = INDEFINITE_SNOOZE_UNTIL, now = now)
            }
        }
        compose.onNodeWithTag("snooze-time-badge").assertExists()
        compose.onNodeWithText("∞").assertExists()
    }

    @Test
    fun snoozeTimeBadgeHidesWhenExpired() {
        val now = Instant.parse("2026-12-01T12:00:00Z")
        compose.setContent {
            TrefoilTheme {
                SnoozeTimeBadge(snoozedUntil = "2026-12-01T11:00:00Z", now = now)
            }
        }
        compose.onNodeWithTag("snooze-time-badge").assertDoesNotExist()
    }

    @Test
    fun threadFindBarDisplaysCountAndInvokesCallbacks() {
        Locale.setDefault(Locale.US)
        var latestQuery = ""
        var prevClicks = 0
        var nextClicks = 0
        var closeClicks = 0
        compose.setContent {
            TrefoilTheme {
                ThreadFindBar(
                    query = "needle",
                    onQueryChange = { latestQuery = it },
                    matchIndex = 1,
                    matchCount = 5,
                    searching = false,
                    onPrev = { prevClicks++ },
                    onNext = { nextClicks++ },
                    onClose = { closeClicks++ },
                )
            }
        }

        compose.onNodeWithTag("thread-find-bar").assertExists()
        compose.onNodeWithText("2/5").assertExists()
        compose.onNodeWithTag("thread-find-prev").assertIsEnabled().performClick()
        compose.onNodeWithTag("thread-find-next").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("Close find").performClick()
        compose.onNodeWithTag("thread-find-input").performTextInput("x")

        assertEquals(1, prevClicks)
        assertEquals(1, nextClicks)
        assertEquals(1, closeClicks)
        assertTrue(latestQuery.contains("x"))
    }

    @Test
    fun threadFindBarDisablesNavigationWhenEmptyOrSearching() {
        Locale.setDefault(Locale.US)
        compose.setContent {
            TrefoilTheme {
                ThreadFindBar(
                    query = "missing",
                    onQueryChange = {},
                    matchIndex = 0,
                    matchCount = 0,
                    searching = false,
                    onPrev = {},
                    onNext = {},
                    onClose = {},
                )
            }
        }
        compose.onNodeWithText("0/0").assertExists()
        compose.onNodeWithTag("thread-find-prev").assertIsNotEnabled()
        compose.onNodeWithTag("thread-find-next").assertIsNotEnabled()
    }

    @Test
    fun deleteThreadConfirmDialogBilingualAndBusyState() {
        Locale.setDefault(Locale.US)
        var confirmed = 0
        var dismissed = 0
        compose.setContent {
            TrefoilTheme {
                DeleteThreadConfirmDialog(
                    threadTitle = "Release checklist",
                    busy = false,
                    onDismiss = { dismissed++ },
                    onConfirm = { confirmed++ },
                )
            }
        }
        compose.onNodeWithText("Delete thread?").assertExists()
        compose.onNodeWithTag("confirm-delete-thread").assertIsEnabled().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, confirmed)
        assertEquals(1, dismissed)
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun deleteThreadConfirmDialogRendersChineseWhenLocaleIsZh() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        compose.setContent {
            TrefoilTheme {
                DeleteThreadConfirmDialog(
                    threadTitle = "测试对话",
                    busy = true,
                    onDismiss = {},
                    onConfirm = {},
                )
            }
        }
        compose.onNodeWithText("确认删除对话？").assertExists()
        compose.onNodeWithTag("confirm-delete-thread").assertIsNotEnabled()
        compose.onNodeWithText("正在删除…").assertExists()
    }
}
