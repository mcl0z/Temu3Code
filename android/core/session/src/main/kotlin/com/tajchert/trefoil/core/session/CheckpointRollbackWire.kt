/* Checkpoint rollback protocol wire and draft restoration adapted from T3 Code (MIT):
 * packages/contracts/src/orchestrationV2.ts (`checkpoint.rollback`),
 * packages/client-runtime/src/operations/commands.ts (`revertThreadCheckpoint`),
 * apps/web/src/session-logic.ts (`deriveRevertTurnCountByUserMessageId`, `findRevertCheckpoint`),
 * apps/web/src/components/chat/chatViewSend.ts (`rewindToMessage`),
 * apps/web/src/components/chat/composerPromptHistory.ts (`recallComposerMessage`).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.CheckpointStatus
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.ThreadCheckpoint
import com.tajchert.trefoil.core.protocol.objects
import com.tajchert.trefoil.core.protocol.string
import java.util.UUID
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** Alias matching T3 Code naming while binding to Trefoil's [ThreadCheckpoint] model. */
typealias CheckpointSummary = ThreadCheckpoint

private const val ROLLBACK_ATTACHMENT_BOOTSTRAP_PROMPT =
    "[User attached one or more files without additional text. Respond using the conversation context and the attached files.]"

private val ROLLBACK_ULTRATHINK_PREFIX = Regex("^Ultrathink:\\s*", RegexOption.IGNORE_CASE)
private val ROLLBACK_STEER_INTENTS = setOf("steer", "promoted_queued_to_steer")
private val ROLLBACK_TURN_START_INTENTS = setOf("turn_start", "queued_turn")
private val ROLLBACK_ACTIVE_RUN_STATUSES = setOf("preparing", "queued", "starting", "running", "waiting")
private val ROLLBACK_REWINDABLE_WIRE_STATUSES = setOf("ready", "missing", "error")

/**
 * Resolved rollback target for a user message: rewinding moves the thread back to
 * [targetTurnCount] (just before [userMessage]) and returns [messageText] to the composer.
 */
data class RollbackTarget(
    val messageId: String,
    val messageText: String,
    val runId: String?,
    val targetTurnCount: Int?,
    val hasFileCheckpoint: Boolean,
    val checkpointId: String? = null,
    val scopeId: String? = null,
)

/**
 * Resolves whether [userMessage] can be rewound from [messages] and [checkpoints].
 *
 * Mirrors T3 Code's `deriveRevertTurnCountByUserMessageId`:
 * - Only turn-starting user messages with an assigned `runId` (excluding steer follow-ups) can rewind.
 * - Rewinding before the first run targets turn `0` (thread start).
 * - Rewinding before a subsequent run targets the preceding run's non-stale checkpoint turn.
 * - [RollbackTarget.hasFileCheckpoint] is true only when that target checkpoint has status [CheckpointStatus.Ready].
 */
fun resolveRollbackTarget(
    messages: List<ConversationMessage>,
    checkpoints: List<CheckpointSummary>,
    userMessage: ConversationMessage,
): RollbackTarget? {
    if (!isRewindableUserMessage(userMessage)) return null
    val runId = userMessage.runId?.takeIf { it.isNotBlank() } ?: return null
    if (messages.none { it.id == userMessage.id }) return null

    val distinctRunIds = messages.mapNotNull { it.runId?.takeIf(String::isNotBlank) }.distinct()
    val runIndex = distinctRunIds.indexOf(runId)
    if (runIndex < 0) return null

    if (runIndex == 0) {
        val startCheckpoint = checkpoints.lastOrNull {
            it.turnCount == 0 && it.status != CheckpointStatus.Stale
        }
        return RollbackTarget(
            messageId = userMessage.id,
            messageText = userMessage.text,
            runId = runId,
            targetTurnCount = 0,
            hasFileCheckpoint = startCheckpoint?.status == CheckpointStatus.Ready,
            checkpointId = startCheckpoint?.id,
        )
    }

    val targetCheckpoint = checkpoints.lastOrNull {
        it.turnCount == runIndex && it.status != CheckpointStatus.Stale
    } ?: return null

    return RollbackTarget(
        messageId = userMessage.id,
        messageText = userMessage.text,
        runId = runId,
        targetTurnCount = targetCheckpoint.turnCount,
        hasFileCheckpoint = targetCheckpoint.status == CheckpointStatus.Ready,
        checkpointId = targetCheckpoint.id,
    )
}

/**
 * Full-projection variant of [resolveRollbackTarget] reading raw `checkpoints`, `checkpointScopes`,
 * `runs`, `attempts`, `providerTurns`, and `providerThreads` from a thread projection JSON object.
 * Populates both [RollbackTarget.checkpointId] and [RollbackTarget.scopeId] required by `checkpoint.rollback`.
 */
fun resolveRollbackTarget(
    projection: JsonObject,
    messages: List<ConversationMessage>,
    userMessage: ConversationMessage,
): RollbackTarget? {
    if (!isRewindableUserMessage(userMessage)) return null
    val runId = userMessage.runId?.takeIf { it.isNotBlank() } ?: return null
    if (messages.none { it.id == userMessage.id }) return null

    val runs = projection.objects("runs")
    val unsettledRunIds = runs
        .filter { it.string("status") in ROLLBACK_ACTIVE_RUN_STATUSES }
        .map { it.string("id") }
        .toSet()
    if (runId in unsettledRunIds) return null

    val repositoryScopeIds = projection.objects("checkpointScopes")
        .filter { it.string("repositoryPath").isNotBlank() }
        .map { it.string("id") }
        .toSet()

    val rawCheckpoints = projection.objects("checkpoints")
    val turnCountByRunId = mutableMapOf<String, Int>()
    for (cp in rawCheckpoints) {
        val status = cp.string("status")
        val cpRunId = cp.string("runId")
        val turnCount = cp.intField("appRunOrdinal")
        if (status in ROLLBACK_REWINDABLE_WIRE_STATUSES && cpRunId.isNotBlank() && turnCount != null &&
            cp.string("scopeId") !in repositoryScopeIds) {
            turnCountByRunId[cpRunId] = turnCount
        }
    }

    val threadStartCheckpoint = findRawRevertCheckpoint(rawCheckpoints, repositoryScopeIds, 0)
    val availableTurns = availableRevertTurnCounts(projection, runs)

    val distinctRunIds = messages.mapNotNull { it.runId?.takeIf(String::isNotBlank) }.distinct()
    val runIndex = distinctRunIds.indexOf(runId)
    if (runIndex < 0) return null

    val targetTurnCount = if (runIndex == 0) {
        if (threadStartCheckpoint == null) return null
        0
    } else {
        turnCountByRunId[distinctRunIds[runIndex - 1]] ?: return null
    }

    if (availableTurns != null && targetTurnCount !in availableTurns) return null

    val targetCheckpoint = if (targetTurnCount == 0) {
        threadStartCheckpoint
    } else {
        findRawRevertCheckpoint(rawCheckpoints, repositoryScopeIds, targetTurnCount)
    } ?: return null

    val checkpointId = targetCheckpoint.string("id").takeIf { it.isNotBlank() } ?: return null
    val scopeId = targetCheckpoint.string("scopeId").takeIf { it.isNotBlank() } ?: return null
    val hasFileCheckpoint = targetCheckpoint.string("status") == "ready"

    return RollbackTarget(
        messageId = userMessage.id,
        messageText = userMessage.text,
        runId = runId,
        targetTurnCount = targetTurnCount,
        hasFileCheckpoint = hasFileCheckpoint,
        checkpointId = checkpointId,
        scopeId = scopeId,
    )
}

/**
 * Batch equivalent of [resolveRollbackTarget] for `(messages, checkpoints)`.
 * Precomputes run indices and non-stale checkpoint turns once in O(M + C).
 */
fun deriveRewindableUserMessageIds(
    messages: List<ConversationMessage>,
    checkpoints: List<CheckpointSummary>,
): Set<String> {
    if (messages.isEmpty()) return emptySet()
    val runIndexById = HashMap<String, Int>()
    var nextRunIndex = 0
    for (message in messages) {
        val runId = message.runId?.takeIf(String::isNotBlank) ?: continue
        if (runId !in runIndexById) {
            runIndexById[runId] = nextRunIndex++
        }
    }
    if (runIndexById.isEmpty()) return emptySet()

    val nonStaleTurnCounts = HashSet<Int>()
    for (cp in checkpoints) {
        if (cp.status != CheckpointStatus.Stale) {
            nonStaleTurnCounts.add(cp.turnCount)
        }
    }

    val rewindable = HashSet<String>()
    for (message in messages) {
        if (!isRewindableUserMessage(message)) continue
        val runId = message.runId?.takeIf(String::isNotBlank) ?: continue
        val runIndex = runIndexById[runId] ?: continue
        if (runIndex == 0 || runIndex in nonStaleTurnCounts) {
            rewindable.add(message.id)
        }
    }
    return rewindable
}

/**
 * Batch equivalent of [resolveRollbackTarget] for a full thread [projection] JSON object.
 * Precomputes unsettled runs, repository scopes, checkpoint turn maps, and available turns
 * once in O(M + P).
 */
fun deriveRewindableUserMessageIds(
    projection: JsonObject,
    messages: List<ConversationMessage>,
): Set<String> {
    if (messages.isEmpty()) return emptySet()

    val runs = projection.objects("runs")
    val availableTurns = availableRevertTurnCounts(projection, runs)
    if (availableTurns != null && availableTurns.isEmpty()) return emptySet()

    val unsettledRunIds = HashSet<String>()
    for (run in runs) {
        if (run.string("status") in ROLLBACK_ACTIVE_RUN_STATUSES) {
            unsettledRunIds.add(run.string("id"))
        }
    }

    val repositoryScopeIds = HashSet<String>()
    for (scope in projection.objects("checkpointScopes")) {
        if (scope.string("repositoryPath").isNotBlank()) {
            repositoryScopeIds.add(scope.string("id"))
        }
    }

    val rawCheckpoints = projection.objects("checkpoints")
    val turnCountByRunId = HashMap<String, Int>()
    var threadStartCheckpoint: JsonObject? = null
    val lastCheckpointByTurnCount = HashMap<Int, JsonObject>()
    for (cp in rawCheckpoints) {
        val status = cp.string("status")
        if (status !in ROLLBACK_REWINDABLE_WIRE_STATUSES) continue
        if (cp.string("scopeId") in repositoryScopeIds) continue

        val cpRunId = cp.string("runId")
        val appRunOrdinal = cp.intField("appRunOrdinal")
        if (cpRunId.isNotBlank() && appRunOrdinal != null) {
            turnCountByRunId[cpRunId] = appRunOrdinal
        }
        if (appRunOrdinal == null) {
            if (cp.intField("ordinalWithinScope") == 0) {
                threadStartCheckpoint = cp
            }
        } else {
            lastCheckpointByTurnCount[appRunOrdinal] = cp
        }
    }

    val hasValidThreadStart = threadStartCheckpoint != null &&
        threadStartCheckpoint.string("id").isNotBlank() &&
        threadStartCheckpoint.string("scopeId").isNotBlank()
    val validCheckpointTurns = HashSet<Int>(lastCheckpointByTurnCount.size)
    for ((turnCount, cp) in lastCheckpointByTurnCount) {
        if (cp.string("id").isNotBlank() && cp.string("scopeId").isNotBlank()) {
            validCheckpointTurns.add(turnCount)
        }
    }

    val distinctRunIds = ArrayList<String>()
    val runIndexById = HashMap<String, Int>()
    for (message in messages) {
        val runId = message.runId?.takeIf(String::isNotBlank) ?: continue
        if (runId !in runIndexById) {
            runIndexById[runId] = distinctRunIds.size
            distinctRunIds.add(runId)
        }
    }
    if (distinctRunIds.isEmpty()) return emptySet()

    val rewindable = HashSet<String>()
    for (message in messages) {
        if (!isRewindableUserMessage(message)) continue
        val runId = message.runId?.takeIf(String::isNotBlank) ?: continue
        if (runId in unsettledRunIds) continue
        val runIndex = runIndexById[runId] ?: continue

        val targetTurnCount = if (runIndex == 0) {
            if (!hasValidThreadStart) continue
            0
        } else {
            turnCountByRunId[distinctRunIds[runIndex - 1]] ?: continue
        }

        if (availableTurns != null && targetTurnCount !in availableTurns) continue
        val hasTargetCheckpoint = if (targetTurnCount == 0) {
            hasValidThreadStart
        } else {
            targetTurnCount in validCheckpointTurns
        }
        if (hasTargetCheckpoint) {
            rewindable.add(message.id)
        }
    }
    return rewindable
}

/**
 * Builds the `orchestration.dispatchCommand` payload for T3 Code's `checkpoint.rollback` command.
 * Exact wire contract (`packages/contracts/src/orchestrationV2.ts`):
 * `{ type: "checkpoint.rollback", commandId, threadId, scopeId, checkpointId, restoreFiles }`.
 */
fun checkpointRollbackCommand(
    threadId: String,
    target: RollbackTarget,
    restoreFiles: Boolean,
    commandId: String = UUID.randomUUID().toString(),
): JsonObject {
    val checkpointId = target.checkpointId?.takeIf { it.isNotBlank() }
    val scopeId = target.scopeId?.takeIf { it.isNotBlank() }
    require(checkpointId != null && scopeId != null) {
        "checkpoint.rollback requires non-blank checkpointId and scopeId"
    }
    require(!restoreFiles || target.hasFileCheckpoint) {
        "Cannot restore files when the target checkpoint does not have a ready file snapshot"
    }
    return checkpointRollbackCommand(
        threadId = threadId,
        checkpointId = checkpointId,
        scopeId = scopeId,
        restoreFiles = restoreFiles,
        commandId = commandId,
    )
}

/** Direct wire builder for `checkpoint.rollback` when [checkpointId] and [scopeId] are already resolved. */
fun checkpointRollbackCommand(
    threadId: String,
    checkpointId: String,
    scopeId: String,
    restoreFiles: Boolean,
    commandId: String = UUID.randomUUID().toString(),
): JsonObject {
    require(threadId.isNotBlank()) { "threadId must not be blank" }
    require(commandId.isNotBlank()) { "commandId must not be blank" }
    require(checkpointId.isNotBlank()) { "checkpointId must not be blank" }
    require(scopeId.isNotBlank()) { "scopeId must not be blank" }
    return buildJsonObject {
        put("type", "checkpoint.rollback")
        put("commandId", commandId)
        put("threadId", threadId)
        put("scopeId", scopeId)
        put("checkpointId", checkpointId)
        put("restoreFiles", restoreFiles)
    }
}

/**
 * Returns the composer text after restoring [originalMessage] on top of [existingDraft],
 * matching T3 Code's `rewindToMessage` + `recallComposerMessage` behavior.
 */
fun buildRestoredDraftText(originalMessage: ConversationMessage, existingDraft: String): String {
    val recalled = recallMessageText(originalMessage.text)
    if (recalled.isEmpty()) return existingDraft
    if (existingDraft.isBlank()) return recalled
    return "${existingDraft.trimEnd()}\n\n$recalled"
}

private fun recallMessageText(rawText: String): String {
    val trimmed = rawText.trim()
    if (trimmed.isEmpty()) return ""
    val withoutUltrathink = trimmed.replace(ROLLBACK_ULTRATHINK_PREFIX, "")
    if (withoutUltrathink == ROLLBACK_ATTACHMENT_BOOTSTRAP_PROMPT) return ""
    return trimmed
}

/** Checks the prompt type only. Resolving a rollback target still requires a live checkpoint lookup. */
fun isRewindableUserMessage(message: ConversationMessage): Boolean {
    if (message.role != "user") return false
    val intent = message.inputIntent ?: return true
    if (intent in ROLLBACK_STEER_INTENTS) return false
    return intent in ROLLBACK_TURN_START_INTENTS
}

private fun findRawRevertCheckpoint(
    checkpoints: List<JsonObject>,
    repositoryScopeIds: Set<String>,
    turnCount: Int,
): JsonObject? = checkpoints.lastOrNull { cp ->
    cp.string("scopeId") !in repositoryScopeIds &&
        cp.string("status") in ROLLBACK_REWINDABLE_WIRE_STATUSES &&
        if (turnCount == 0) {
            cp.intField("ordinalWithinScope") == 0 && cp.intField("appRunOrdinal") == null
        } else {
            cp.intField("appRunOrdinal") == turnCount
        }
}

private fun availableRevertTurnCounts(projection: JsonObject, runs: List<JsonObject>): Set<Int>? {
    val thread = projection["thread"] as? JsonObject ?: return null
    val activeProviderThreadId = thread.string("activeProviderThreadId").takeIf { it.isNotBlank() }
        ?: return emptySet()
    val selectedInstanceId = (thread["modelSelection"] as? JsonObject)?.string("instanceId")
        ?.takeIf { it.isNotBlank() }
        ?: return emptySet()
    val providerThread = projection.objects("providerThreads")
        .firstOrNull { it.string("id") == activeProviderThreadId }
        ?: return emptySet()
    if (providerThread.string("providerSessionId").isBlank() ||
        providerThread.string("providerInstanceId") != selectedInstanceId
    ) {
        return emptySet()
    }
    val available = mutableSetOf(0)
    val attemptsById = projection.objects("attempts").associateBy { it.string("id") }
    val providerTurns = projection.objects("providerTurns")
    val turnsById = providerTurns.associateBy { it.string("id") }
    val latestTurnByAttempt = mutableMapOf<String, JsonObject>()
    for (turn in providerTurns) {
        val attemptId = turn.string("runAttemptId").takeIf { it.isNotBlank() } ?: continue
        val current = latestTurnByAttempt[attemptId]
        val turnOrd = turn.intField("ordinal") ?: 0
        val currentOrd = current?.intField("ordinal") ?: Int.MIN_VALUE
        if (current == null || turnOrd > currentOrd) latestTurnByAttempt[attemptId] = turn
    }
    for (run in runs) {
        val attemptId = run.string("activeAttemptId").takeIf { it.isNotBlank() } ?: continue
        val attempt = attemptsById[attemptId]
        val turn = latestTurnByAttempt[attemptId]
            ?: attempt?.string("providerTurnId")?.takeIf { it.isNotBlank() }?.let { turnsById[it] }
        if (turn?.string("providerThreadId") == activeProviderThreadId) {
            run.intField("ordinal")?.let { available.add(it) }
        }
    }
    return available
}

private fun JsonObject.intField(key: String): Int? =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
