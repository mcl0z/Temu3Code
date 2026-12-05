package com.tajchert.trefoil

import com.tajchert.trefoil.core.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test

class UsageControllerTest {
    private class Fake : TrefoilClient {
        override val state = MutableStateFlow(ClientState())
        val calls = mutableListOf<Pair<UsageRange, Boolean>>()
        val limits = mutableListOf<Boolean>()
        var answer: suspend (UsageRange, Boolean) -> UsageReport = { range, await -> report(range, !await) }
        override suspend fun usageReport(range: UsageRange, timeZone: String, awaitRefresh: Boolean): UsageReport { calls += range to awaitRefresh; return answer(range, awaitRefresh) }
        override suspend fun refreshUsageLimits(automatic: Boolean): Boolean { limits += automatic; return true }
        val answered = mutableListOf<List<UsageAccessAnswer>>()
        var answerFailure: Exception? = null
        override suspend fun answerUsageAccess(answers: List<UsageAccessAnswer>) { answered += answers; answerFailure?.let { throw it } }
        override suspend fun pair(pairingUrl: String, name: String, allowInsecureHttp: Boolean): SavedEnvironment = error("unused")
        override suspend fun connect(environment: SavedEnvironment) {}
        override suspend fun disconnect() {}
        override suspend fun selectThread(threadId: String) {}
        override suspend fun sendMessage(text: String) {}
        override suspend fun respond(requestId: String, decision: String, answers: Map<String, List<String>>) {}
        override suspend fun reconnect() {}
        override fun close() {}
    }
    companion object {
        private fun report(range: UsageRange, refreshing: Boolean = false) = UsageReport("fixture", range, "2026-01-01", "2026-01-01", "UTC", "now", refreshing = refreshing)
    }
    @Test fun provisionalAndCacheAndManualRefresh() = runBlocking {
        val fake = Fake(); val controller = UsageController(this, { fake }, { "UTC" })
        controller.open(); yield()
        assertEquals(listOf(false, true), fake.calls.map { it.second })
        val first = controller.state.value.range
        val other = UsageRange.entries.first { it != first }
        controller.selectRange(other); yield(); controller.selectRange(first); yield()
        // Returning to a loaded range asks again; the client cache decides whether that hits the server.
        assertEquals(6, fake.calls.size)
        controller.refresh(); yield()
        assertEquals(listOf(true, false), fake.limits)
        assertTrue(fake.calls.last().second)
    }
    @Test fun failureKeepsReportAndResetCancelsLoad() = runBlocking {
        val fake = Fake(); fake.answer = { range, _ -> report(range) }
        val controller = UsageController(this, { fake })
        controller.open(); yield()
        val previous = controller.state.value.report
        fake.answer = { _, _ -> throw UsageException(UsageFailure.TimedOut, "timeout") }
        controller.retry(); yield()
        assertEquals(previous, controller.state.value.report)
        assertEquals(UsageFailure.TimedOut, controller.state.value.failure)
        val started = CompletableDeferred<Unit>(); var cancelled = false
        fake.answer = { _, _ -> try { started.complete(Unit); awaitCancellation() } finally { cancelled = true } }
        controller.retry(); started.await(); controller.reset(); yield()
        assertTrue(cancelled); assertEquals(com.tajchert.trefoil.ui.UsageUiState(), controller.state.value)
    }
    @Test fun snapshotSinkReceivesBothProvisionalAndCompletedReports() = runBlocking {
        val fake = Fake()
        val received = mutableListOf<UsageReport>()
        val controller = UsageController(this, { fake }, onReport = { received += it })
        controller.open(); yield()
        assertEquals(listOf(true, false), received.map { it.refreshing })
        assertEquals(received.last(), controller.state.value.report)
    }
    @Test fun answeringAccessSavesOnceThenRereadsUsageAndLimits() = runBlocking {
        val fake = Fake(); val controller = UsageController(this, { fake }, { "UTC" })
        controller.open(); yield()
        val reads = fake.calls.size
        val answers = listOf(UsageAccessAnswer("claudeAgent", "claudeAgent", true))
        controller.answerAccess(answers); yield(); yield()
        assertEquals(listOf(answers), fake.answered)
        assertFalse(controller.state.value.accessSaving)
        assertNull(controller.state.value.accessError)
        assertTrue("Usage is read again after the answer", fake.calls.size > reads)
        controller.answerAccess(emptyList()); yield()
        assertEquals("Nothing to save, nothing sent", 1, fake.answered.size)
    }

    @Test fun failedAccessAnswerKeepsTheAgentsUnansweredAndIsNotRetried() = runBlocking {
        val fake = Fake(); val controller = UsageController(this, { fake }, { "UTC" })
        controller.open(); yield()
        val reads = fake.calls.size
        fake.answerFailure = UsageException(UsageFailure.Failed, "T3 rejected the usage access change. Try again.")
        controller.answerAccess(listOf(UsageAccessAnswer("codex", "codex", false))); yield(); yield()
        assertEquals("T3 rejected the usage access change. Try again.", controller.state.value.accessError)
        assertFalse(controller.state.value.accessSaving)
        assertEquals(1, fake.answered.size)
        assertEquals("A failed save does not re-read usage", reads, fake.calls.size)
        // A new answer from the user clears the error and is a fresh single send.
        fake.answerFailure = null
        controller.answerAccess(listOf(UsageAccessAnswer("codex", "codex", true))); yield(); yield()
        assertNull(controller.state.value.accessError)
        assertEquals(2, fake.answered.size)
    }
}
