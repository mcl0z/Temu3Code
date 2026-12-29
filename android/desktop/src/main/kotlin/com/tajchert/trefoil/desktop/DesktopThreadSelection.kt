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

    fun start(isCurrent: () -> Boolean, open: suspend () -> Unit, onFailure: () -> Unit) {
        cancel()
        job = scope.launch {
            try {
                withContext(dispatcher) { if (isCurrent()) open() }
            } catch (_: Exception) {
                // Superseded clicks must never replace a newer thread's notice.
                ensureActive()
                if (isCurrent()) onFailure()
            }
        }
    }
}
