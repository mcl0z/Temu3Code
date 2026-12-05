/* Timeline extra models aligned with T3 Code contracts `orchestrationV2.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

/** One step inside a `todo_list` turn item (`OrchestrationV2PlanStep`). */
data class TodoStep(
    val id: String,
    val text: String,
    /** `"pending" | "running" | "completed"`. */
    val status: String,
    val durationMs: Long? = null,
)

/** Structured `todo_list` turn item. */
data class TodoListItem(
    val planId: String,
    val steps: List<TodoStep>,
    val explanation: String? = null,
)

/** Structured `error` turn item (`OrchestrationV2ProviderFailure` + optional `retry`). */
data class StructuredFailure(
    /** `"usage_limit" | "provider_error" | "transport_error" | "permission_error" | "validation_error" | "unknown"`. */
    val failureClass: String,
    val message: String,
    val code: String? = null,
    val retryable: Boolean? = null,
    val resetAt: String? = null,
    val verificationUrl: String? = null,
    val retryAttempt: Int? = null,
    val retryMaxAttempts: Int? = null,
    val retryDelayMs: Long? = null,
)

/** Structured `compaction` turn item. */
data class CompactionInfo(
    val driver: String? = null,
    val summary: String? = null,
    val beforeTokenCount: Int? = null,
    val afterTokenCount: Int? = null,
    val status: String = "completed",
    val title: String? = null,
)

/** Structured cross-provider/model `handoff` turn item. */
data class ContextHandoffInfo(
    val toModel: String? = null,
    val strategy: String? = null,
    val summary: String? = null,
)

/** Target thread link for `thread_created` and `fork` turn items. */
data class ThreadJumpInfo(
    val targetThreadId: String,
    val targetModel: String? = null,
    val isFork: Boolean = false,
)

/** Live streaming output state for an expanded running `command_execution` item (`orchestration.subscribeCommandOutput`). */
data class LiveCommandOutput(
    val text: String,
    val truncated: Boolean = false,
    val running: Boolean = true,
)
