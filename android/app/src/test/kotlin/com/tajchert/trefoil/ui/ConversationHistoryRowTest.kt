package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.*
import org.junit.Assert.*
import org.junit.Test

/** The server-history row: when it shows, when it loads by itself, and where the reader's row lands after a prepend. */
class ConversationHistoryRowTest {
    private val exhausted = TimelineWindow(emptyList(), hiddenCount = 0, hiddenTurns = 0)
    private val clipped = TimelineWindow(emptyList(), hiddenCount = 4, hiddenTurns = 2)
    private fun history(
        hasMore: Boolean = true, load: HistoryLoadState = HistoryLoadState.Idle, supported: Boolean = true, threadId: String? = "t", cursorKey: Int = 1,
    ) = ThreadHistoryState(threadId = threadId, hasMore = hasMore, load = load, supported = supported, cursorKey = cursorKey)

    @Test fun rowShowsOnlyWhenTheClientWindowIsExhausted() {
        assertEquals(HistoryRowState.Idle, historyRowState(exhausted, history(), "t"))
        assertNull(historyRowState(clipped, history(), "t"))
    }

    @Test fun rowIsHiddenWithoutMoreHistoryOrSupport() {
        assertNull(historyRowState(exhausted, history(hasMore = false), "t"))
        assertNull(historyRowState(exhausted, history(supported = false), "t"))
        assertNull(historyRowState(exhausted, history(supported = false, load = HistoryLoadState.Error), "t"))
    }

    @Test fun rowIgnoresAnotherThreadsState() {
        assertNull(historyRowState(exhausted, history(threadId = "other"), "t"))
        assertNull(historyRowState(exhausted, history(), null))
    }

    @Test fun loadingAndErrorMapToTheirRowStates() {
        assertEquals(HistoryRowState.Loading, historyRowState(exhausted, history(load = HistoryLoadState.Loading), "t"))
        assertEquals(HistoryRowState.Error, historyRowState(exhausted, history(load = HistoryLoadState.Error), "t"))
        // A failed load stays retryable even if the server's more-flag is unknown.
        assertEquals(HistoryRowState.Error, historyRowState(exhausted, history(hasMore = false, load = HistoryLoadState.Error), "t"))
    }

    @Test fun autoLoadFiresNearTheTopOncePerCursorKey() {
        val idle = HistoryRowState.Idle
        assertTrue(shouldAutoLoadHistory(idle, 0, cursorKey = 1, lastTriggeredKey = null))
        assertTrue(shouldAutoLoadHistory(idle, HISTORY_TRIGGER_ITEMS, 1, null))
        assertFalse(shouldAutoLoadHistory(idle, HISTORY_TRIGGER_ITEMS + 1, 1, null))
        assertFalse(shouldAutoLoadHistory(idle, 0, cursorKey = 1, lastTriggeredKey = 1)) // already requested for this cursor
        assertTrue(shouldAutoLoadHistory(idle, 0, cursorKey = 2, lastTriggeredKey = 1)) // the cursor advanced: next page may load
    }

    @Test fun autoLoadNeverRunsWhileLoadingAfterAnErrorOrWithoutARow() {
        assertFalse(shouldAutoLoadHistory(HistoryRowState.Loading, 0, 1, null))
        assertFalse(shouldAutoLoadHistory(HistoryRowState.Error, 0, 1, null))
        assertFalse(shouldAutoLoadHistory(HistoryRowState.Error, 0, 2, 1)) // a new cursor key does not re-arm an error
        assertFalse(shouldAutoLoadHistory(null, 0, 1, null))
    }

    @Test fun anchorMovesDownByThePrependedRows() {
        val before = listOf("a", "b", "c")
        val after = listOf("x", "y", "z") + before
        assertEquals(1, historyAnchorIndex("a", before, rowShown = true))
        assertEquals(4, historyAnchorIndex("a", after, rowShown = true))
        assertEquals(5, historyAnchorIndex("b", after, rowShown = true))
        assertEquals(3, historyAnchorIndex("a", after, rowShown = false)) // the row went away with the last page
    }

    @Test fun anchorCountsTheWorkingHeaderAtOrBeforeIt() {
        val keys = listOf("a", "b", "c", "d")
        assertEquals(2, historyAnchorIndex("b", keys, rowShown = true, headerAt = 3)) // before the header
        assertEquals(4, historyAnchorIndex("c", keys, rowShown = true, headerAt = 2)) // header sits right above it
        assertEquals(5, historyAnchorIndex("d", keys, rowShown = true, headerAt = 2))
    }

    @Test fun restoreOnlyWhenRowsLandedAboveTheAnchor() {
        val before = listOf("a", "b")
        val after = listOf("x", "y") + before
        assertNull(historyAnchorRestore(1, "a", before, rowShown = true)) // same position: leave the drag alone
        assertEquals(3, historyAnchorRestore(1, "a", after, rowShown = true))
    }

    @Test fun anchorIsDroppedWhenItsRowIsGone() {
        assertNull(historyAnchorIndex("gone", listOf("a", "b"), rowShown = true))
        assertNull(historyAnchorIndex(null, listOf("a"), rowShown = true))
    }
}
