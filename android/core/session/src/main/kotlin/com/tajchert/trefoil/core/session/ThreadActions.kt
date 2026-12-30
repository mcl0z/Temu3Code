/* Semantics adapted from T3 Code client-runtime (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import kotlinx.serialization.json.*
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** Top-bound midpoint from T3 threadSort; malformed keys retain the server fallback. */
internal fun pinOrderKeyBefore(after: String?): String? {
    val digits = "abcdefghijklmnopqrstuvwxyz"
    if (after == null) return "n"
    if (after.isEmpty() || after.last() == 'a' || after.any { it !in digits }) return null
    val prefix = after.takeWhile { it == 'a' }
    val rest = after.drop(prefix.length)
    val upper = digits.indexOf(rest.first())
    return prefix + when {
        upper > 1 -> digits[(upper + 1) / 2].toString()
        rest.length > 1 -> rest.first().toString()
        else -> "an"
    }
}

internal fun threadActionCommand(target: ThreadTarget, action: ThreadAction, value: String?, commandId: String): JsonObject = when (action) {
    ThreadAction.RegenerateTitle -> regenerateTitleCommand(target.threadId, commandId)
    ThreadAction.Archive -> archiveThreadCommand(target.threadId, commandId)
    ThreadAction.Unarchive -> unarchiveThreadCommand(target.threadId, commandId)
    ThreadAction.Delete -> deleteThreadCommand(target.threadId, commandId)
    else -> buildJsonObject {
        put("commandId", commandId)
        put("threadId", target.threadId)
        put("type", when (action) {
            ThreadAction.Settle -> "thread.settle"
            ThreadAction.Unsettle -> "thread.unsettle"
            ThreadAction.Pin -> "thread.pin"
            ThreadAction.Unpin -> "thread.unpin"
            ThreadAction.Rename -> "thread.metadata.update"
            ThreadAction.Snooze -> "thread.snooze"
            ThreadAction.Wake -> "thread.unsnooze"
            ThreadAction.MarkUnread -> "thread.mark-unread"
            else -> error("Unexpected action: $action")
        })
        when (action) {
            ThreadAction.Unsettle, ThreadAction.Wake -> put("reason", "user")
            ThreadAction.Pin -> value?.let { put("orderKey", it) }
            ThreadAction.Rename -> { require(!value.isNullOrBlank()) { "Enter a title" }; put("title", value.trim()) }
            ThreadAction.Snooze -> {
                require(Instant.parse(value).isAfter(Instant.now())) { "Choose a future time" }
                put("snoozedUntil", value)
            }
            else -> Unit
        }
    }
}

internal fun settlementUndoSteps(row: ThreadSummary): List<Pair<ThreadAction, String?>> = buildList {
    add(ThreadAction.Unsettle to null)
    if (row.pinnedAt != null) add(ThreadAction.Pin to row.pinOrderKey)
    row.snoozedUntil?.let { add(ThreadAction.Snooze to it) }
}

/** T3 `INDEFINITE_SNOOZE_UNTIL` (`threadSettled.ts`): a wake so far out it never comes; the thread stays snoozed until woken by hand. */
const val INDEFINITE_SNOOZE_UNTIL = "9999-12-31T23:59:59.000Z"

private val INDEFINITE_SNOOZE_EPOCH_MILLI = Instant.parse(INDEFINITE_SNOOZE_UNTIL).toEpochMilli()
private const val MAX_PARSED_ACTION_INSTANTS = 512
private val parsedActionInstants = ConcurrentHashMap<String, Long>()

private fun parseActionEpochMilli(iso: String?): Long? {
    if (iso.isNullOrEmpty()) return null
    val cached = parsedActionInstants[iso]
    if (cached != null) return cached.takeIf { it != Long.MIN_VALUE }
    val parsed = runCatching { Instant.parse(iso).toEpochMilli() }.getOrDefault(Long.MIN_VALUE)
    if (parsedActionInstants.size >= MAX_PARSED_ACTION_INSTANTS) parsedActionInstants.clear()
    parsedActionInstants[iso] = parsed
    return parsed.takeIf { it != Long.MIN_VALUE }
}

/** T3 `isIndefiniteSnooze`: [snoozedUntil] is the indefinite sentinel or later; an unreadable value is not. */
fun isIndefiniteSnooze(snoozedUntil: String?): Boolean {
    val epochMilli = parseActionEpochMilli(snoozedUntil) ?: return false
    return epochMilli >= INDEFINITE_SNOOZE_EPOCH_MILLI
}

/** T3 `snoozeWakeLabel` for an indefinite snooze: "∞", else null (the caller shows its own countdown). */
fun indefiniteSnoozeLabel(snoozedUntil: String?): String? = if (isIndefiniteSnooze(snoozedUntil)) "∞" else null

fun canSnoozeThread(row: ThreadSummary, now: Instant = Instant.now()): Boolean {
    if (row.pendingRequestKind != null && row.pendingRequestKind != "user_input") return false
    if (row.pendingChildRequestKind != null || row.pendingGuestMessageCount > 0) return false
    if ((row.activityRunStatus ?: row.status) in setOf("preparing", "queued", "starting")) return false
    val message = parseActionEpochMilli(row.latestUserMessageAt) ?: return true
    if (row.status in setOf("error", "failed") || kotlin.math.abs(now.toEpochMilli() - message) > 120_000) return true
    return parseActionEpochMilli(row.latestRunRequestedAt)?.let { it >= message } == true ||
        parseActionEpochMilli(row.latestRunStartedAt)?.let { it >= message } == true ||
        parseActionEpochMilli(row.latestRunCompletedAt)?.let { it >= message } == true
}
