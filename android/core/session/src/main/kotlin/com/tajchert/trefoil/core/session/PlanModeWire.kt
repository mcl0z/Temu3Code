/* Plan mode protocol helpers adapted from T3 Code orchestration V2 contracts & proposedPlan (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.session

import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * T3 `ProviderInteractionMode` (`packages/contracts/src/providerPolicy.ts`):
 * `"default"` executes normally; `"plan"` restricts the agent to planning without applying edits.
 */
enum class ThreadInteractionMode(val wire: String) {
    Default("default"),
    Plan("plan"),
}

/**
 * Parses a raw wire `interactionMode` string into [ThreadInteractionMode].
 * Unknown, blank, or null values fall back to [ThreadInteractionMode.Default] to match T3 defaults.
 */
fun parseInteractionMode(raw: String?): ThreadInteractionMode =
    when (raw?.trim()?.lowercase(Locale.ROOT)) {
        ThreadInteractionMode.Plan.wire -> ThreadInteractionMode.Plan
        else -> ThreadInteractionMode.Default
    }

/** Prefix used by T3 Code (`apps/web/src/proposedPlan.ts`) when approving a proposed plan for execution. */
const val PLAN_IMPLEMENTATION_PROMPT_PREFIX = "PLEASE IMPLEMENT THIS PLAN:\n"

/**
 * Builds the `thread.interaction-mode.set` orchestration V2 command payload
 * (`packages/contracts/src/orchestrationV2.ts`).
 */
fun setInteractionModeCommand(
    threadId: String,
    mode: ThreadInteractionMode,
    commandId: String,
): JsonObject {
    require(threadId.isNotBlank()) { "threadId must not be blank" }
    require(commandId.isNotBlank()) { "commandId must not be blank" }
    return buildJsonObject {
        put("type", "thread.interaction-mode.set")
        put("commandId", commandId)
        put("threadId", threadId)
        put("interactionMode", mode.wire)
    }
}

/**
 * Encapsulates an approval action on a proposed plan before switching mode and dispatching execution.
 */
data class ProposedPlanApprovalRequest(
    val planId: String?,
    val planMarkdown: String,
    val targetMode: ThreadInteractionMode = ThreadInteractionMode.Default,
)

/**
 * Builds the user dispatch text for implementing an approved proposed plan, matching T3's
 * `PLAN_IMPLEMENTATION_PROMPT_PREFIX` convention with an optional user note appended.
 */
fun buildPlanApprovalMessage(planMarkdown: String, customNote: String? = null): String {
    val body = planMarkdown.trimEnd()
    val note = customNote?.trim()?.takeIf { it.isNotEmpty() }
    return when {
        body.isNotEmpty() && note != null -> "$PLAN_IMPLEMENTATION_PROMPT_PREFIX$body\n\n$note"
        body.isNotEmpty() -> "$PLAN_IMPLEMENTATION_PROMPT_PREFIX$body"
        note != null -> "$PLAN_IMPLEMENTATION_PROMPT_PREFIX$note"
        else -> PLAN_IMPLEMENTATION_PROMPT_PREFIX
    }
}

/**
 * Builds the optional `sourcePlanRef` object for `message.dispatch`
 * (`{ "threadId": ThreadId, "planId": PlanId }` in `orchestrationV2.ts`).
 * Returns `null` when either [planId] or [threadId] is missing or blank.
 */
fun buildPlanSourceRef(planId: String?, threadId: String?): JsonObject? {
    val validPlanId = planId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val validThreadId = threadId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return buildJsonObject {
        put("threadId", validThreadId)
        put("planId", validPlanId)
    }
}

/**
 * Builds the `message.dispatch` extra fields (provenance, messageId, text, empty attachments,
 * optional `sourcePlanRef`, and `dispatchMode`) for approving and implementing a proposed plan.
 * Note: T3 `message.dispatch` does not carry `interactionMode`; callers should first send
 * [setInteractionModeCommand] with [ProposedPlanApprovalRequest.targetMode] when switching out of plan mode.
 */
fun buildPlanApprovalDispatchExtras(
    request: ProposedPlanApprovalRequest,
    threadId: String,
    messageId: String,
    dispatchModeType: String = "start_immediately",
    customNote: String? = null,
    createdBy: String = "user",
    creationSource: String = "mobile",
): JsonObject {
    require(threadId.isNotBlank()) { "threadId must not be blank" }
    require(messageId.isNotBlank()) { "messageId must not be blank" }
    require(dispatchModeType.isNotBlank()) { "dispatchModeType must not be blank" }
    return buildJsonObject {
        put("createdBy", createdBy)
        put("creationSource", creationSource)
        put("messageId", messageId)
        put("text", buildPlanApprovalMessage(request.planMarkdown, customNote))
        put("attachments", JsonArray(emptyList()))
        buildPlanSourceRef(request.planId, threadId)?.let { put("sourcePlanRef", it) }
        put("dispatchMode", buildJsonObject { put("type", dispatchModeType) })
    }
}
