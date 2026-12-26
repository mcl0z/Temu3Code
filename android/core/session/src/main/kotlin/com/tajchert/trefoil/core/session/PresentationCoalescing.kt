// The coalescing and the text-only row patch follow T3 Code (MIT) d090ef318ba (coalesce burst deltas, O(1) row replace)
// and 739a47619e6 / 4683bcdf1f9 / d9feff2b482 (a streamed delta re-projects only its row).
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.ToolActivity
import com.tajchert.trefoil.core.protocol.string
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.coroutines.CoroutineContext

/**
 * The rows streamed text grew since the shown presentation was derived: message records ([messageIds]) and turn items
 * ([itemIds]). [textOnly] stays true while every change since then was a text delta that keeps its row streaming (not
 * `done`); anything else (an event, a done delta, a replaced projection) clears it, and the next presentation is derived in
 * full. Not thread-safe: the client guards it with its lifecycle lock.
 */
internal class TextDeltaTargets {
    val messageIds = LinkedHashSet<String>()
    val itemIds = LinkedHashSet<String>()
    var textOnly = true; private set

    /** Records one applied stream [item] (`event` or `text-delta`). */
    fun note(item: JsonObject) {
        if (!textOnly) return
        if (item.string("kind") != "text-delta" || item.flagTrue("done")) { textOnly = false; return }
        val id = item.string("id").ifEmpty { textOnly = false; return }
        when (item.string("target")) {
            "message" -> messageIds += id
            "turn-item" -> itemIds += id
            // A plan record is not shown itself; its `proposed_plan` mirror item is.
            "plan" -> Unit
            else -> { textOnly = false; return }
        }
        item.string("mirrorItemId").takeIf { it.isNotEmpty() }?.let { itemIds += it }
    }

    /** Something other than a streaming text delta changed the projection. */
    fun invalidate() { textOnly = false }

    /** The targets gathered so far when they allow the fast path (null otherwise); starts afresh from the current projection. */
    fun take(): Targets? {
        val taken = if (textOnly) Targets(messageIds.toSet(), itemIds.toSet()) else null
        messageIds.clear(); itemIds.clear(); textOnly = true
        return taken
    }

    class Targets(val messageIds: Set<String>, val itemIds: Set<String>)
}

private val MESSAGE_ITEM_TYPES = setOf("user_message", "assistant_message")
private val STREAMED_ACTIVITY_TYPES = setOf("reasoning", "proposed_plan")

/**
 * [previous] (derived from a projection that [projection] extends by streaming text deltas only) with just the rows those
 * deltas touched derived again from [projection]: the [ConversationMessage]s of [Targets.messageIds] and the
 * [ToolActivity]s of the streamed items in [Targets.itemIds]. Every other row and field keeps its instance. Equal to
 * `threadPresentation(projection)` (see `PresentationCoalescingTest`); null when the patch cannot be exact, and the caller
 * then derives in full: a projection without `visibleTurnItems`, a streamed user message, or rows that do not line up.
 */
internal fun patchTextPresentation(previous: ThreadPresentation, projection: JsonObject, targets: TextDeltaTargets.Targets): ThreadPresentation? {
    if (targets.messageIds.isEmpty() && targets.itemIds.isEmpty()) return previous
    val rows = (projection["visibleTurnItems"] as? JsonArray) ?: return null
    val messageIds = HashSet(targets.messageIds)
    val activityIds = HashSet<String>()
    val messageItems = ArrayList<JsonObject>(maxOf(messageIds.size, 1))
    val activityItems = ArrayList<JsonObject>(maxOf(targets.itemIds.size, 1))
    var addedNewMessageId = false
    // Single pass over visibleTurnItems: resolves streamed item targets and collects matching message/activity rows together.
    for (i in 0 until rows.size) {
        val row = rows[i] as? JsonObject ?: continue
        val item = row["item"] as? JsonObject ?: continue
        val id = item.string("id").ifEmpty { row.string("sourceItemId") }
        val type = item.string("type")
        if (id in targets.itemIds) {
            when (type) {
                in MESSAGE_ITEM_TYPES -> {
                    val mid = item.string("messageId").ifEmpty { return null }
                    if (type == "user_message") return null
                    if (messageIds.add(mid)) addedNewMessageId = true
                    messageItems += row
                    continue
                }
                in STREAMED_ACTIVITY_TYPES -> {
                    activityIds += id
                    activityItems += row
                    continue
                }
                else -> return null
            }
        }
        if (messageIds.isNotEmpty()) {
            val messageId = item.string("messageId")
            if (messageId.isNotEmpty() && messageId in messageIds) {
                if (type == "user_message") return null
                messageItems += row
            }
        }
    }
    if (addedNewMessageId) {
        // Rare case: a turn-item delta revealed a messageId not in targets.messageIds; ensure earlier rows for it are included.
        messageItems.clear()
        for (i in 0 until rows.size) {
            val row = rows[i] as? JsonObject ?: continue
            val item = row["item"] as? JsonObject ?: continue
            val messageId = item.string("messageId")
            if (messageId.isNotEmpty() && messageId in messageIds) {
                if (item.string("type") == "user_message") return null
                messageItems += row
            }
        }
    }
    // The same stable order as [presentationItems], restricted to these rows.
    fun shown(selected: List<JsonObject>): List<JsonObject> = when (selected.size) {
        0 -> emptyList()
        1 -> listOfNotNull(presentationItemFromVisibleRow(selected[0]))
        else -> selected.sortedBy(::rowPosition).mapNotNull(::presentationItemFromVisibleRow)
    }
    val messages = if (messageIds.isEmpty()) previous.messages else {
        val freshMessages = patchAssistantConversationMessages(projection, shown(messageItems), messageIds) ?: return null
        replaceRows(previous.messages, freshMessages, messageIds) { it.id } ?: return null
    }
    val activities = if (activityIds.isEmpty()) previous.activities else {
        replaceRows(previous.activities, patchToolActivities(projection, shown(activityItems)), activityIds) { it.id } ?: return null
    }
    return if (messages === previous.messages && activities === previous.activities) previous else previous.copy(messages = messages, activities = activities)
}

/**
 * [previous] with its rows of [ids] replaced, in order, by [fresh] (the same rows derived again); unchanged rows keep their
 * instance. Null when [fresh] does not hold exactly as many rows per id as [previous].
 */
private fun <T : Any> replaceRows(previous: List<T>, fresh: List<T>, ids: Set<String>, id: (T) -> String): List<T>? {
    if (ids.isEmpty()) return previous
    if (ids.size == 1 && fresh.size == 1) {
        val targetId = ids.first()
        val replacement = fresh[0]
        if (id(replacement) != targetId) return null
        var matchIndex = -1
        for (i in previous.indices) {
            if (id(previous[i]) == targetId) {
                if (matchIndex != -1) return null
                matchIndex = i
            }
        }
        if (matchIndex == -1) return null
        if (previous[matchIndex] == replacement) return previous
        return previous.toMutableList().also { it[matchIndex] = replacement }
    }
    val byId = fresh.groupBy(id)
    val cursor = HashMap<String, Int>()
    var changed: MutableList<T>? = null
    previous.forEachIndexed { index, row ->
        val key = id(row)
        if (key !in ids) return@forEachIndexed
        val position = cursor[key] ?: 0
        val replacement = byId[key]?.getOrNull(position) ?: return null
        cursor[key] = position + 1
        if (replacement != row) (changed ?: previous.toMutableList().also { changed = it })[index] = replacement
    }
    if (byId.any { (key, list) -> (cursor[key] ?: 0) != list.size }) return null
    return changed ?: previous
}

/**
 * Publishes derived state at most once per [windowMillis] and derives it off the caller's lock on [context]
 * (T3 d090ef318ba, one frame of a burst at a time). [request] marks the source changed; the first request of a quiet
 * period starts a job that waits [windowMillis] (so a burst of deltas coalesces), [capture]s the latest source under
 * [lock], [derive]s it without the lock and [publish]es the result under the lock again, then repeats while requests
 * arrived meanwhile. Publishing always follows source order: a job publishes only while it is still the current one, and
 * [cancel] (a newer state published directly) drops whatever is under way. While [pause]d nothing is derived; a request
 * is remembered and derived at once when resumed. Every method except the job itself is called with [lock] held.
 */
internal class FramePresenter<S : Any, D>(
    private val scope: CoroutineScope,
    private val lock: Any,
    private val windowMillis: Long,
    private val context: CoroutineContext,
    private val capture: () -> S?,
    private val derive: (S) -> D,
    private val publish: (S, D) -> Unit,
    /** A derivation threw: nothing was published, and the source needs repairing (the client refetches). Under [lock]. */
    private val failed: (S, Exception) -> Unit = { _, _ -> },
) {
    private var job: Job? = null
    private var dirty = false
    private var paused = false
    private var publishEpoch = 0L

    /** A derivation is due (requested and not yet published, or under way). */
    val pending: Boolean get() = dirty || job != null

    fun request() {
        dirty = true
        if (!paused && job == null) start(windowMillis)
    }

    fun cancel() {
        publishEpoch++
        dirty = false
        job?.cancel(); job = null
    }

    fun pause(value: Boolean) {
        if (paused == value) return
        paused = value
        if (value) {
            // A frame under way already took its source: it is due again once resumed.
            job?.let { it.cancel(); job = null; dirty = true }
        } else if (dirty && job == null) start(0)
    }

    /**
     * Derives and publishes what is due now, on the caller's thread (with [lock] held), even while paused: before the
     * source is dropped (a disconnect) or a command validates against the published state.
     */
    fun flush() {
        if (!pending) return
        publishEpoch++
        job?.cancel(); job = null; dirty = false
        val source = capture() ?: return
        // A disconnect flushes too: a failure is reported, never thrown into it.
        try { publish(source, derive(source)) } catch (error: CancellationException) { throw error } catch (error: Exception) { failed(source, error) }
    }

    /**
     * Suspend-friendly flush that derives off [lock] on [context] so large projections never stall the WebSocket
     * reader thread or other [lock] callers. Captures under [lock], derives off-lock, and publishes under [lock]
     * only while no newer flush, cancel, or frame superseded this capture.
     */
    suspend fun flushAsync() {
        while (true) {
            val captured = synchronized(lock) {
                if (!pending) return
                job?.cancel(); job = null; dirty = false
                val source = capture() ?: return
                val epoch = ++publishEpoch
                epoch to source
            }
            val (epoch, source) = captured
            val derived = try {
                withContext(context) { derive(source) }
            } catch (error: CancellationException) {
                synchronized(lock) {
                    if (publishEpoch == epoch) {
                        dirty = true
                        if (!paused && job == null) start(0)
                    }
                }
                throw error
            } catch (error: Exception) {
                synchronized(lock) {
                    if (publishEpoch == epoch) failed(source, error)
                }
                return
            }
            val moreDue = synchronized(lock) {
                if (publishEpoch != epoch) return
                try {
                    publish(source, derived)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    failed(source, error)
                    return
                }
                dirty
            }
            if (!moreDue) return
        }
    }

    private fun start(wait: Long) {
        val next = scope.launch(context, start = CoroutineStart.LAZY) { frames(wait) }
        job = next
        next.start()
    }

    private suspend fun frames(firstWait: Long) {
        val self = kotlin.coroutines.coroutineContext[Job]
        var wait = firstWait
        var failedFrame = false
        try {
            while (true) {
                if (wait > 0) delay(wait)
                val source = synchronized(lock) {
                    if (job !== self) return
                    dirty = false
                    val captured = capture()
                    if (captured == null) {
                        job = null
                        return
                    }
                    captured
                }
                val derived = try { derive(source) } catch (error: CancellationException) { throw error } catch (error: Exception) {
                    // A derivation that throws publishes nothing; the client repairs the source, and its next request retries.
                    synchronized(lock) {
                        if (job === self) {
                            failedFrame = true
                            job = null
                            failed(source, error)
                        }
                    }
                    return
                }
                synchronized(lock) {
                    if (job !== self) return
                    publishEpoch++
                    // A throwing publish must not escape into the client's scope (it would cancel it); it is a failed frame.
                    try {
                        publish(source, derived)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        failedFrame = true
                        job = null
                        failed(source, error)
                        return
                    }
                    if (!dirty || paused) {
                        job = null
                        return
                    }
                }
                wait = windowMillis
            }
        } finally {
            // Clear `job` if cancelled mid-flight, and rescue any tail `request()` that raced with an orderly exit.
            synchronized(lock) {
                if (job === self) job = null
                if (!failedFrame && dirty && !paused && job == null) start(0)
            }
        }
    }
}
