/* Interactive request models aligned with T3 Code contracts `providerPolicy.ts` and `orchestrationV2.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

/** One provider-offered approval button (T3 `ProviderApprovalOption`). */
data class ApprovalOption(
    val decision: String,
    val label: String,
    val warning: String? = null,
)

/** One git hook command previewed inside an approval request (`pushHooks.commands`). */
data class PushHookCommand(
    val name: String,
    val command: String,
)

/** Structured git push hook context attached to an approval request (`approval_request.pushHooks`). */
data class PushHooksApproval(
    val branch: String? = null,
    val files: List<String> = emptyList(),
    val commands: List<PushHookCommand> = emptyList(),
)

/** Structured option metadata for a `user_input_request` question. */
data class QuestionOption(
    val label: String,
    val description: String? = null,
    val value: String? = null,
    val preview: String? = null,
)

/** One answered question persisted on a settled `user_input_request` turn item. */
data class AnsweredQuestionEntry(
    val id: String,
    val question: String,
    val answers: List<String>,
)

/** Historical answered `user_input_request` shown inline in the timeline. */
data class AnsweredUserInput(
    val requestId: String,
    val entries: List<AnsweredQuestionEntry>,
)

/** Pending approval surfaced from a child/subagent thread onto its parent conversation. */
data class ChildPendingApproval(
    val threadId: String,
    val threadTitle: String,
    val request: RuntimeRequest,
)
