package com.tajchert.trefoil.desktop

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.ui.dispatchThreadSelection
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class DesktopThreadSelectionTest {
    @Test fun supersededBlockingCacheHitNeverSubscribesOrRestores() = runBlocking {
        val ui = Thread.currentThread()
        val started = CompletableDeferred<Thread>()
        val release = CountDownLatch(1)
        val events = mutableListOf<String>()
        coroutineScope {
            val selection = DesktopThreadSelection(this)
            selection.start(
                isCurrent = { true },
                tryCache = {
                    started.complete(Thread.currentThread())
                    check(release.await(5, TimeUnit.SECONDS))
                    true
                },
                open = { events += "stale" },
                onFailure = { fail("Failed cache read") },
            )
            try {
                assertNotSame(ui, withTimeout(5_000) { started.await() })
                selection.start(
                    isCurrent = { true },
                    tryCache = { assertNotSame(ui, Thread.currentThread()); false },
                    onCacheMiss = { assertSame(ui, Thread.currentThread()); events += "restore" },
                    open = { assertNotSame(ui, Thread.currentThread()); events += "current" },
                    onFailure = { fail("Failed latest open") },
                )
            } finally {
                release.countDown()
            }
        }
        assertEquals(listOf("restore", "current"), events)
    }

    @Test fun changingMachineDuringCacheReadDoesNotReopenOnNewMachine() = runBlocking {
        var active = true
        coroutineScope {
            DesktopThreadSelection(this).start(
                isCurrent = { active },
                tryCache = { active = false; false },
                onCacheMiss = { fail("Wrong machine") },
                open = { fail("Wrong machine") },
                onFailure = { fail("Stale notification") },
            )
        }
    }

    @Test fun cacheMissDispatchesOnlyOnceAndCacheHitReturnsSameFrame() {
        val selected = ClientState(selectedThreadId = "cached")
        val requests = mutableListOf<String>()
        val slow: (String) -> Unit = { requests.add("slow:$it") }
        val fast: (String) -> ClientState? = { id ->
            requests.add("fast:$id")
            selected.takeIf { it.selectedThreadId == id }
        }
        assertNull(dispatchThreadSelection("cold", slow, fast))
        assertSame(selected, dispatchThreadSelection("cached", slow, fast))
        assertNull(dispatchThreadSelection("legacy", slow, null))
        assertEquals(listOf("fast:cold", "fast:cached", "slow:legacy"), requests)
    }

    @Test fun queuedClicksOnlyOpenTheLatestThreadAndCannotCrossMachines() = runBlocking {
        val worker = QueuedDispatcher()
        val selection = DesktopThreadSelection(CoroutineScope(coroutineContext + Dispatchers.Unconfined), worker)
        val opened = mutableListOf<String>()
        var machine = "one"
        fun pick(id: String) {
            val origin = machine
            selection.start({ machine == origin }, { opened.add(id) }, { fail("Unexpected error") })
        }
        pick("first")
        pick("second")
        pick("third")
        assertTrue(opened.isEmpty())
        assertTrue(selection.pending)
        worker.drain()
        assertFalse(selection.pending)
        pick("stale")
        machine = "two"
        worker.drain()
        pick("cancelled")
        selection.cancel()
        worker.drain()
        assertEquals(listOf("third"), opened)
    }

    @Test fun supersededFailureIsSilentAndCurrentFailureReturnsOnCallerThread() = runBlocking {
        val ui = Thread.currentThread()
        val started = CompletableDeferred<Thread>()
        val failures = mutableListOf<String>()
        coroutineScope {
            val selection = DesktopThreadSelection(this)
            selection.start({ true }, {
                started.complete(Thread.currentThread())
                try { awaitCancellation() } finally { error("late error") }
            }, { failures.add("old") })
            assertNotSame(ui, started.await())
            selection.start({ true }, { error("open failed") }, {
                assertSame(ui, Thread.currentThread())
                failures.add("current")
            })
        }
        assertEquals(listOf("current"), failures)
    }

    private class QueuedDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        fun drain() { while (queue.isNotEmpty()) queue.removeFirst().run() }
    }
}
