package com.tajchert.trefoil.desktop

import kotlinx.coroutines.*

/** The UI owns the pending job. Serialise non-suspending subscription changes even if a tap cancels one in progress. */
internal class DesktopThreadSelection(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) {
    private var job: Job? = null
    val pending: Boolean get() = job?.isActive == true

    fun cancel() {
        job?.cancel()
        job = null
    }

    fun start(
        isCurrent: () -> Boolean,
        open: suspend () -> Unit,
        onFailure: () -> Unit,
        tryCache: () -> Boolean = { false },
        onCacheMiss: (() -> Unit)? = null,
    ) {
        cancel()
        job = scope.launch {
            try {
                val ui = coroutineContext
                withContext(dispatcher) {
                    if (!isCurrent()) return@withContext
                    // A hit can block on the session lock and reproject a full conversation.
                    // The sidebar already shows openingThreadId, so neither path needs the EDT.
                    val cached = tryCache()
                    ensureActive()
                    if (!cached && onCacheMiss != null && isCurrent()) {
                        withContext(ui.minusKey(Job)) { if (isCurrent()) onCacheMiss() }
                    }
                    ensureActive()
                    if (isCurrent()) open()
                }
            } catch (_: Exception) {
                // Superseded clicks must never replace a newer thread's notice.
                ensureActive()
                if (isCurrent()) onFailure()
            }
        }
    }
}
