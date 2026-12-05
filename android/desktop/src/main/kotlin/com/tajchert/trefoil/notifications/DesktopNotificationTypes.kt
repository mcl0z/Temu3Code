package com.tajchert.trefoil.notifications

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus

/** The thread a notification or deep-link asks the app to open. */
data class OpenThreadRequest(val environmentId: String, val threadId: String)

/** The thread rows follow the server: the live shell is synchronized. */
internal fun shellFresh(state: ClientState): Boolean =
    state.shellLive && state.connection == ConnectionStatus.Connected
