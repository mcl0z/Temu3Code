package com.tajchert.trefoil.share

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** A validated share waiting for the user to pick where it goes; [token] changes with every share so a stale sheet never reuses state. */
data class PendingShare<T>(val token: Long, val share: T)

/**
 * Pure Kotlin holder for the one share the user has not placed yet. Memory only on purpose: platform URIs may carry
 * temporary read grants that die with the process, and the text may be private, so nothing is persisted or restored.
 * A newer share replaces the pending one. Android intake lives in `IncomingShare.kt` as an extension function.
 */
class IncomingShareController<T>(
    private val ioScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val state = MutableStateFlow<PendingShare<T>?>(null)
    private var next = 0L
    private var request = 0L
    val pending: StateFlow<PendingShare<T>?> get() = state

    @Synchronized
    fun offer(share: T) {
        state.value = PendingShare(++next, share)
    }

    /** Clears the share [token] named; a newer one that replaced it stays. */
    @Synchronized
    fun consume(token: Long) {
        if (state.value?.token == token) state.value = null
    }

    /**
     * Resolves an incoming share off the caller's thread. A result that finishes after a newer share arrived is discarded.
     */
    fun offerAsync(load: suspend () -> T?) {
        val mine = synchronized(this) { ++request }
        ioScope.launch {
            val share = runCatching { load() }.getOrNull() ?: return@launch
            synchronized(this@IncomingShareController) {
                if (mine == request) offer(share)
            }
        }
    }
}
