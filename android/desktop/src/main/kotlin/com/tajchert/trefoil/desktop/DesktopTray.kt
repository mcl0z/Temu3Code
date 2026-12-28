package com.tajchert.trefoil.desktop

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.InboxBucket
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.notifications.OpenThreadRequest
import com.tajchert.trefoil.ui.needsYouThreads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*

internal data class DesktopTraySummary(
    val count: Int,
    val target: OpenThreadRequest?,
    val connected: Boolean = false,
    val name: String? = null,
)

private data class TraySource(
    val environmentId: String?,
    val name: String?,
    val connected: Boolean,
    val threads: List<ThreadSummary>,
)

// Only changes to the tooltip or menu actions should reach Compose and the AWT event queue.
internal fun desktopTrayUpdates(
    state: Flow<ClientState>,
    inbox: Flow<InboxAggregationResult>,
): Flow<DesktopTraySummary> {
    val local = state.map {
        TraySource(it.environment?.id, it.environment?.name, it.connection == ConnectionStatus.Connected, it.threads)
    }.distinctUntilChanged()
    val crossMachine = inbox.map { result ->
        var count = 0
        var first: OpenThreadRequest? = null
        for (entry in result.entries) {
            if (entry.bucket != InboxBucket.NeedsYou) continue
            if (first == null) first = OpenThreadRequest(entry.environmentId, entry.threadId)
            count++
        }
        DesktopTraySummary(count, first)
    }.distinctUntilChanged()
    return combine(local, crossMachine) { source, pending ->
        if (pending.count > 0) return@combine pending
        val waiting = needsYouThreads(source.threads)
        if (waiting.isEmpty()) {
            DesktopTraySummary(0, null, source.connected, source.name.takeIf { source.connected })
        } else {
            DesktopTraySummary(waiting.size, source.environmentId?.let { OpenThreadRequest(it, waiting.first().id) })
        }
    }.distinctUntilChanged().conflate().flowOn(Dispatchers.Default)
}
