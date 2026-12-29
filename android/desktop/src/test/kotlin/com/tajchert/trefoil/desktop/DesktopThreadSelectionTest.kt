package com.tajchert.trefoil.desktop

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.ui.dispatchThreadSelection
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class DesktopThreadSelectionTest {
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
