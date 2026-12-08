package com.tajchert.trefoil.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.INDEFINITE_SNOOZE_UNTIL
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThreadBulkSelectionTest {
    @get:Rule val compose = createComposeRule()

    private val environment = SavedEnvironment("env-1", "Workstation", "https://example.test", "fixture")

    @Test fun bulkSelectableThreadIdsExcludesChildrenDeletedAndArchived() {
        val threads = listOf(
            ThreadSummary("main-1", "p", "Main 1"),
            ThreadSummary("sub-1", "p", "Subagent", parentThreadId = "main-1", relationshipToParent = "subagent"),
            ThreadSummary("side-1", "p", "Side chat", parentThreadId = "main-1", sideChat = true),
            ThreadSummary("arch-flag", "p", "Archived flag", archived = true),
            ThreadSummary("arch-time", "p", "Archived time", archivedAt = "2026-11-01T00:00:00Z"),
            ThreadSummary("deleted", "p", "Deleted", deletedAt = "2026-11-02T00:00:00Z"),
            ThreadSummary("main-2", "p", "Main 2"),
            ThreadSummary("main-1", "p", "Main 1 duplicate"),
        )
        assertEquals(listOf("main-1", "main-2"), bulkSelectableThreadIds(threads))
    }

    @Test fun bulkPinActionPinsUnlessEverySelectedThreadIsAlreadyPinned() {
        val pinnedA = ThreadSummary("a", "p", "A", pinnedAt = "2026-11-01T00:00:00Z")
        val pinnedB = ThreadSummary("b", "p", "B", pinnedAt = "2026-11-02T00:00:00Z")
        val unpinned = ThreadSummary("c", "p", "C")

        assertEquals(ThreadAction.Pin, bulkPinAction(emptyList()))
        assertEquals(ThreadAction.Pin, bulkPinAction(listOf(unpinned)))
        assertEquals(ThreadAction.Pin, bulkPinAction(listOf(pinnedA, unpinned)))
        assertEquals(ThreadAction.Unpin, bulkPinAction(listOf(pinnedA)))
        assertEquals(ThreadAction.Unpin, bulkPinAction(listOf(pinnedA, pinnedB)))
    }

    @Test fun selectionStateTogglesSelectAllClearsAndReconciles() {
        val eligible = setOf("a", "b", "c")
        val initial = BulkSelectionState()

        // Inactive state ignores toggles.
        assertEquals(initial, initial.toggle("a", eligible))
        assertEquals(initial, initial.toggleSelectAll(eligible))

        val entered = initial.enter()
        assertTrue(entered.active)
        assertTrue(entered.selectedIds.isEmpty())

        // Toggle valid and ineligible IDs.
        val one = entered.toggle("a", eligible)
        assertEquals(setOf("a"), one.selectedIds)
        assertEquals(one, one.toggle("archived", eligible))

        // Select all picks every eligible thread; a second select all clears.
        val all = one.toggleSelectAll(eligible)
        assertEquals(eligible, all.selectedIds)
        val cleared = all.toggleSelectAll(eligible)
        assertTrue(cleared.active)
        assertTrue(cleared.selectedIds.isEmpty())

        // Reconcile prunes threads that disappeared from the visible list.
        val pruned = all.reconcile(selectableIds = setOf("a", "c"), canBulkSelect = true)
        assertTrue(pruned.active)
        assertEquals(setOf("a", "c"), pruned.selectedIds)

        // Losing connection / write permission exits and clears selection.
        val exited = pruned.reconcile(selectableIds = setOf("a", "c"), canBulkSelect = false)
        assertFalse(exited.active)
        assertTrue(exited.selectedIds.isEmpty())
    }

    @Test fun snoozePresetUntilComputesExpectedDeadlines() {
        val now = ZonedDateTime.of(2026, 11, 6, 14, 30, 0, 0, ZoneOffset.UTC)
        assertEquals("2026-11-06T15:30:00Z", snoozePresetUntil(SnoozePreset.OneHour, now))
        assertEquals("2026-11-07T09:00:00Z", snoozePresetUntil(SnoozePreset.TomorrowMorning, now))
        assertEquals("2026-11-13T14:30:00Z", snoozePresetUntil(SnoozePreset.OneWeek, now))
        assertEquals(INDEFINITE_SNOOZE_UNTIL, snoozePresetUntil(SnoozePreset.Indefinite, now))
    }

    @Test fun selectionEntryHiddenWhenDisconnectedOrReadOnly() {
        val threads = listOf(ThreadSummary("a", "p", "Alpha"))
        val disconnected = ClientState(
            environment = environment,
            connection = ConnectionStatus.Disconnected,
            canWriteThreads = true,
            projects = listOf(Project("p", "P")),
            threads = threads,
        )
        compose.setContent { TrefoilTheme { ThreadList(disconnected, {}, {}) } }
        compose.onNodeWithContentDescription("Select threads").assertDoesNotExist()
    }

    @Test fun bulkPinAndArchiveDispatchActionsAndExitSelectionMode() {
        val calls = mutableListOf<Triple<ThreadTarget, ThreadAction, String?>>()
        var opened: String? = null
        val state = ClientState(
            environment = environment,
            connection = ConnectionStatus.Connected,
            canWriteThreads = true,
            threadActionsConfigured = true,
            projects = listOf(Project("p", "P")),
            threads = listOf(
                ThreadSummary("a", "p", "Alpha"),
                ThreadSummary("b", "p", "Beta", pinnedAt = "2026-11-01T00:00:00Z"),
            ),
        )
        compose.setContent {
            TrefoilTheme {
                ThreadList(
                    state = state,
                    select = { opened = it },
                    create = {},
                    onAction = { target, action, value -> calls += Triple(target, action, value) },
                )
            }
        }

        // Enter bulk selection mode and click a row: toggles check without opening conversation.
        compose.onNodeWithContentDescription("Select threads").performClick()
        compose.onNodeWithText("0 selected").assertExists()
        compose.onNodeWithText("Alpha").performClick()
        assertNull(opened)
        compose.onNodeWithText("1 selected").assertExists()

        // Select all selects both threads; Pin is shown because Alpha is unpinned.
        compose.onNodeWithText("Select all").performClick()
        compose.onNodeWithText("2 selected").assertExists()
        compose.onNodeWithText("Clear all").assertExists()
        compose.onNodeWithText("Pin").performClick()

        assertEquals(
            setOf(
                Triple(ThreadTarget("env-1", "a"), ThreadAction.Pin, null),
                Triple(ThreadTarget("env-1", "b"), ThreadAction.Pin, null),
            ),
            calls.toSet(),
        )
        // Selection mode exits automatically after bulk execution.
        compose.onNodeWithText("2 selected").assertDoesNotExist()
        compose.onNodeWithContentDescription("Select threads").assertExists()
    }

    @Test fun bulkSnoozeDispatchesIndefiniteDeadlineAndExits() {
        val calls = mutableListOf<Triple<ThreadTarget, ThreadAction, String?>>()
        val state = ClientState(
            environment = environment,
            connection = ConnectionStatus.Connected,
            canWriteThreads = true,
            threadActionsConfigured = true,
            projects = listOf(Project("p", "P")),
            threads = listOf(
                ThreadSummary("a", "p", "Alpha"),
                ThreadSummary("b", "p", "Beta"),
            ),
        )
        compose.setContent {
            TrefoilTheme {
                ThreadList(
                    state = state,
                    select = {},
                    create = {},
                    onAction = { target, action, value -> calls += Triple(target, action, value) },
                )
            }
        }

        compose.onNodeWithContentDescription("Select threads").performClick()
        compose.onNodeWithText("Select all").performClick()
        compose.onNodeWithText("Snooze").performClick()
        compose.onNodeWithText("Indefinitely").performClick()

        assertEquals(
            setOf(
                Triple(ThreadTarget("env-1", "a"), ThreadAction.Snooze, INDEFINITE_SNOOZE_UNTIL),
                Triple(ThreadTarget("env-1", "b"), ThreadAction.Snooze, INDEFINITE_SNOOZE_UNTIL),
            ),
            calls.toSet(),
        )
        compose.onNodeWithText("2 selected").assertDoesNotExist()
    }
}
