package com.tajchert.trefoil.ui.inbox

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.SavedEnvironment

/**
 * Shared UI binding for the cross-machine Inbox and multi-machine thread list aggregation,
 * injected via [LocalInboxUi] so Android and Desktop wire it cleanly without widening existing
 * composable signatures.
 */
@Immutable
data class InboxUi(
    val aggregation: InboxAggregationResult = InboxAggregationResult(),
    val isRefreshing: Boolean = false,
    val onSetVisible: (Boolean) -> Unit = {},
    val onRefreshAll: () -> Unit = {},
    val onRefreshMachine: (environmentId: String) -> Unit = {},
    val onOpenEntry: (environmentId: String, threadId: String) -> Unit = { _, _ -> },
    val openingEnvironmentId: String? = null,
    val openingThreadId: String? = null,
    val openError: String? = null,
    val onDismissOpenError: () -> Unit = {},
    val savedEnvironments: List<SavedEnvironment> = emptyList(),
    val scopedMachineIds: Set<String> = emptySet(),
    val onSetScopedMachines: (Set<String>) -> Unit = {},
    val onRefreshScoped: (Set<String>) -> Unit = {},
    val onConnectMachine: (SavedEnvironment) -> Unit = {},
)

val LocalInboxUi = compositionLocalOf { InboxUi() }
