package com.tajchert.trefoil.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ThreadClockTest {
    @Test fun serverAheadCountsFromFirstObservationAndKeepsCountingAcrossRouteChanges() {
        val starts = LiveWorkStarts()
        fun label(now: Long, serverStart: Long = 40_123L): String {
            val start = starts.localStart("machine", "thread", "run", serverStart, now)
            return workingTimerLabel(now - start)
        }

        assertEquals("0s", label(10_123L))
        assertEquals("1s", label(11_123L))
        // The requested time may get replaced by a more precise started time for the same run.
        assertEquals("2s", label(12_123L, serverStart = 40_580L))
        starts.localStart("machine", "another", "run", 42_000L, 13_123L)
        assertEquals("25s", label(35_123L))
        assertEquals("31s", label(41_123L))
        assertEquals("1m 11s", label(81_123L))
    }

    @Test fun skewIsIsolatedByMachineThreadAndRun() {
        val starts = LiveWorkStarts()
        assertEquals(11_000L, starts.localStart("a", "t", "r", 40_000L, 11_000L))
        assertEquals(12_000L, starts.localStart("b", "t", "r", 40_000L, 12_000L))
        assertEquals(13_000L, starts.localStart("a", "u", "r", 40_000L, 13_000L))
        assertEquals(14_000L, starts.localStart("a", "t", "s", 40_000L, 14_000L))
        assertEquals(11_000L, starts.localStart("a", "t", "r", 40_000L, 15_000L))
    }

    @Test fun missingRunIdUsesOriginalTimestampAndPastStartsStayAuthoritative() {
        val starts = LiveWorkStarts()
        assertEquals(9_000L, starts.localStart("a", "t", null, 9_000L, 11_000L))
        assertEquals(12_000L, starts.localStart("a", "t", null, 40_000L, 12_000L))
        assertEquals(13_000L, starts.localStart("a", "t", null, 41_000L, 13_000L))
        assertEquals(12_000L, starts.localStart("a", "t", null, 40_000L, 14_000L))
        assertEquals(9_000L, starts.localStart("a", "t", null, 9_000L, 15_000L))
    }
}
