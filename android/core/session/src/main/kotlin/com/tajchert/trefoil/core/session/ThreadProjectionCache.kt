package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.protocol.*
import kotlinx.serialization.json.*

/**
 * Everything the client derives from one thread projection for [ClientState]. Kept with the projection so a revisited
 * thread repaints from memory without re-parsing its JSON on the selecting (main) thread. Connection-dependent facts
 * (Steer, Stop, the catalog model) are applied when it is shown, never cached as live.
 */
internal data class ThreadPresentation(
    val messages: List<ConversationMessage>,
    val activities: List<ToolActivity>,
    val requests: List<RuntimeRequest>,
    val activeRunId: String?,
    val runs: List<ConversationRun>,
    val attempts: List<RunAttempt>,
    val subagents: List<Subagent>,
    val backgroundWork: List<PendingBackgroundTask>,
    val queuedMessages: List<QueuedMessage>,
    val queueHeld: Boolean,
    /** Steer/Stop as the projection allows them; shown only while connected. */
    val steerable: Boolean,
    val stoppable: Boolean,
    val runtimeMode: RuntimeMode?,
    val modelSelection: JsonObject?,
    val modelOptions: ModelOptionValues,
    val providerLocked: Boolean,
    /** Resume and fork as the projection allows them; shown only once the thread is live. */
    val runResume: RunResume? = null,
    val forkPoint: ThreadForkPoint? = null,
    /** T3 `unansweredRequestIds`: requests no longer pending that carry no `answers`. */
    val unansweredRequestIds: Set<String> = emptySet(),
    val reportedModelOptions: ModelOptionValues = emptyMap(),
) {
    /** The rows this thread holds in memory: what the cache budget counts. */
    val rows: Int get() = messages.size + activities.size
}

internal class CachedThread(
    val projection: JsonObject,
    val presentation: ThreadPresentation,
    val checkpoints: List<ThreadCheckpoint>? = null,
    val threadPullRequests: List<ThreadPullRequest>? = null,
    val pullRequestsProjectId: String? = null,
    val contextWindow: ContextWindowUsage? = null,
    val hasContextWindow: Boolean = false,
)

/** Builds a [CachedThread] with pre-derived presentation and small lists off the main/lock critical path. */
internal fun buildCachedThread(
    projection: JsonObject,
    presentation: ThreadPresentation = threadPresentation(projection),
    projectId: String? = null,
): CachedThread {
    val thread = projection.obj("thread")
    val resolvedProjectId = thread.string("projectId").ifBlank { projectId.orEmpty() }
    return CachedThread(
        projection = projection,
        presentation = presentation,
        checkpoints = threadCheckpoints(projection),
        threadPullRequests = threadPullRequestLinks(thread, resolvedProjectId),
        pullRequestsProjectId = resolvedProjectId,
        contextWindow = deriveContextWindowUsage(projection),
        hasContextWindow = true,
    )
}

private val IGNORED_RUNTIME_REQUEST_KINDS = setOf("dynamic_tool_call")
private val VALID_APPROVAL_DECISIONS = setOf("accept", "acceptForSession", "acceptAlways", "decline", "cancel")

internal fun pendingRuntimeRequests(value: JsonObject, items: List<JsonObject> = presentationItems(value)): List<RuntimeRequest> =
    value.objects("runtimeRequests")
        .filter { it.string("status") == "pending" && it.string("kind") !in IGNORED_RUNTIME_REQUEST_KINDS }
        .map { request ->
            val requestId = request.string("id")
            val item = items.firstOrNull { it.string("requestId") == requestId } ?: JsonObject(emptyMap())
            val itemType = item.string("type")
            val kind = request.string("kind")
            val capability = request.obj("responseCapability")
            val capabilityType = capability.string("type")
            val responseMode = (item["responseMode"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
            val questions = item.objects("questions").map { q ->
                val optionObjs = q.objects("options")
                val details = optionObjs.map { opt ->
                    QuestionOption(
                        label = opt.string("label"),
                        description = (opt["description"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() },
                        value = (opt["value"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() },
                        preview = (opt["preview"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() },
                    )
                }
                Question(
                    id = q.string("id"),
                    title = q.string("question"),
                    options = details.map { it.label },
                    multiple = q["multiSelect"]?.jsonPrimitive?.booleanOrNull == true,
                    required = q["required"]?.jsonPrimitive?.booleanOrNull != false,
                    header = (q["header"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() },
                    allowCustomAnswer = q["allowCustomAnswer"]?.jsonPrimitive?.booleanOrNull != false,
                    initialAnswer = (q["initialAnswer"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() },
                    optionDetails = details,
                    minSelections = q["minSelections"]?.jsonPrimitive?.intOrNull,
                )
            }
            val approvalOptions = parseApprovalOptions(item).filter { it.decision in VALID_APPROVAL_DECISIONS }
            val isApproval = itemType == "approval_request" || (itemType.isBlank() && kind != "user_input")
            val isUserInput = itemType == "user_input_request" || kind == "user_input"
            val supported = when {
                isUserInput -> capabilityType != "not_resumable" && questions.isNotEmpty()
                isApproval -> capabilityType == "live" && (item.objects("options").isEmpty() || approvalOptions.isNotEmpty())
                else -> false
            }
            val appName = (item["appName"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
            val title = item.string("prompt").ifBlank { appName ?: kind }
            val detail = if (supported) item.string("reason") else "Respond using another T3 client: unsupported or non-resumable request"
            RuntimeRequest(
                id = requestId,
                title = title,
                detail = detail,
                questions = questions,
                canApprove = supported,
                kind = item.string("requestKind").ifBlank { kind },
                appName = appName,
                options = approvalOptions,
                pushHooks = parsePushHooks(item["pushHooks"]),
                fullAccessOverride = (item["fullAccessOverride"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() },
                supportsFeedback = capability["supportsFeedback"]?.jsonPrimitive?.booleanOrNull == true,
                dismissible = isUserInput && (responseMode == "message" || capabilityType == "message"),
                responseMode = responseMode ?: capabilityType.takeIf { it.isNotBlank() },
            )
        }

// T3 deriveReportedModelSelection + getReportedOptionValue. Hints from a previous model
// or provider must not become a new selection or be copied into a write.
private fun reportedOptions(projection: JsonObject, thread: JsonObject): ModelOptionValues {
    val active = thread.string("activeProviderThreadId").takeIf { it.isNotBlank() } ?: return emptyMap()
    val selection = thread.obj("modelSelection")
    val instance = selection.string("instanceId").takeIf { it.isNotBlank() } ?: return emptyMap()
    val model = selection.string("model").takeIf { it.isNotBlank() } ?: return emptyMap()
    val provider = projection.objects("providerThreads").firstOrNull {
        it.string("id") == active && it.string("providerInstanceId") == instance
    } ?: return emptyMap()
    val reported = provider.obj("nativeMetadata").obj("modelSelection")
    if (reported.string("instanceId") != instance || reported.string("model") != model) return emptyMap()
    return modelOptionValues(reported["options"])
}

/** Derives the [ClientState] slice of one projection. Pure (reads only [value]); parses each row once. Shared by the selected thread and the inspector. */
internal fun threadPresentation(value: JsonObject): ThreadPresentation {
    val items = presentationItems(value)
    val promotion = steerPromotion(value)
    val requests = pendingRuntimeRequests(value, items)
    val unanswered = value.objects("runtimeRequests").filter { request ->
        request.string("status").let { it.isNotBlank() && it != "pending" } && (request["answers"] ?: JsonNull) == JsonNull
    }.mapTo(HashSet()) { it.string("id") }
    // Highest ordinal; the stable sort keeps wire order for runs without one.
    val active = value.objects("runs").filter { it.string("status") in ACTIVE_RUN_STATUSES }
        .sortedBy { (it["ordinal"] as? JsonPrimitive)?.intOrNull ?: Int.MIN_VALUE }.lastOrNull()?.string("id")
    val thread = value.obj("thread")
    val agents = subagents(value)
    val background = pendingBackgroundWork(value)
    val resolver = attemptResolver(value)
    return ThreadPresentation(
        messages = conversationMessages(value, items, resolver), activities = toolActivities(value, items, resolver), requests = requests, activeRunId = active,
        runs = conversationRuns(value), attempts = runAttempts(value), subagents = agents, backgroundWork = background,
        queuedMessages = queuedMessages(value, promotion), queueHeld = queueHeld(value),
        steerable = canSteer(value, promotion, items), stoppable = canStopThread(active, background, agents),
        runtimeMode = RuntimeMode.fromWire(thread.string("runtimeMode")),
        modelSelection = thread["modelSelection"] as? JsonObject,
        modelOptions = modelOptionValues(thread.obj("modelSelection")["options"]),
        reportedModelOptions = reportedOptions(value, thread),
        providerLocked = providerLocked(value),
        runResume = runResume(value), forkPoint = threadForkPoint(value, items),
        unansweredRequestIds = unanswered)
}

/**
 * Recently viewed threads, keyed by (environment id, thread id). Memory only (the encrypted disk copy is [ThreadDiskCache]). Each
 * environment has its own budget of [maxThreads] threads and [maxRows] rows; the client keeps at most five (the open one and
 * four retained; `evictRetained` calls [forgetEnvironment] for the rest). Within an environment the most recently stored thread is always kept (it is
 * the one on screen, held in memory anyway) and older ones are evicted least recently used first. A projection is
 * already capped by the oversized-frame containment (`EffectRpc.MAX_FRAME_CHARS`), so the row budget bounds what the cache
 * adds on top of the open thread. Not thread-safe: the client guards it with its lifecycle lock.
 */
internal class ThreadProjectionCache(private val maxThreads: Int = 20, private val maxRows: Int = 12_000) {
    private class EnvStats(var count: Int = 0, var rows: Int = 0)

    private val entries = LinkedHashMap<Pair<String, String>, CachedThread>(16, 0.75f, true)
    private val envStats = HashMap<String, EnvStats>()

    operator fun get(key: Pair<String, String>): CachedThread? = entries[key]

    /**
     * Stores [entry] as the most recently used and trims its environment to the budget. [keep] (the selected thread, when
     * the inspector stores a child beside it) is never evicted by this call, however old it is.
     */
    fun put(key: Pair<String, String>, entry: CachedThread, keep: Pair<String, String>? = null) {
        val envId = key.first
        val stats = envStats.getOrPut(envId) { EnvStats() }
        val previous = entries.remove(key)
        if (previous != null) {
            stats.rows -= previous.presentation.rows
        } else {
            stats.count++
        }
        entries[key] = entry
        stats.rows += entry.presentation.rows
        if (stats.count <= maxThreads && stats.rows <= maxRows) return
        val iterator = entries.entries.iterator()
        while (iterator.hasNext() && (stats.count > maxThreads || stats.rows > maxRows)) {
            val candidate = iterator.next()
            val candidateKey = candidate.key
            if (candidateKey.first != envId) continue
            if (candidateKey == key || candidateKey == keep) continue
            stats.rows -= candidate.value.presentation.rows
            stats.count--
            iterator.remove()
        }
    }

    fun forget(key: Pair<String, String>) {
        val removed = entries.remove(key) ?: return
        val stats = envStats[key.first] ?: return
        stats.count--
        stats.rows -= removed.presentation.rows
        if (stats.count <= 0) envStats.remove(key.first)
    }

    fun forgetEnvironment(environmentId: String?) {
        if (environmentId == null) return
        if (envStats.remove(environmentId) != null) {
            entries.keys.removeAll { it.first == environmentId }
        }
    }

    fun clear() {
        entries.clear()
        envStats.clear()
    }

    val keys: Set<Pair<String, String>> get() = entries.keys
}

/**
 * Read-only view of an immutable projection with one replaced row. Consecutive updates
 * to the same row share the original list. Changing the target materializes the previous
 * update once so indexing and memory retention never depend on the number of deltas.
 */
private class UpdatedRows<T>(
    val base: List<T>,
    val index: Int,
    val row: T,
) : AbstractList<T>(), RandomAccess {
    override val size: Int get() = base.size
    override fun get(index: Int): T = if (index == this.index) row else base[index]

    override fun equals(other: Any?): Boolean {
        if (other === this) return true
        if (other is UpdatedRows<*> && base === other.base && index == other.index) return row == other.row
        return super.equals(other)
    }
}

/** The receiver and its elements must be immutable snapshots. */
fun <T> List<T>.withRowUpdate(index: Int, row: T): List<T> {
    require(index in indices)
    val base = when {
        this !is UpdatedRows<T> -> this
        this.index == index -> this.base
        else -> ArrayList(this)
    }
    return UpdatedRows(base, index, row)
}

/** Only attest to unchanged rows when the projections share the exact same storage. */
fun List<*>.sharesRowsExcept(previous: List<*>, index: Int): Boolean =
    this is UpdatedRows<*> && this.index == index &&
        (base === previous || (previous is UpdatedRows<*> && previous.index == index && base === previous.base))

/**
 * [next] with every element that equals one in [previous] (matched by [id]) replaced by that previous instance, and
 * [previous] itself when the lists are equal. A refreshed projection rebuilds every row; keeping unchanged rows' identity
 * lets Compose skip them (strong skipping compares unstable parameters by instance).
 */
internal fun <T : Any> stableRows(previous: List<T>, next: List<T>, id: (T) -> Any?): List<T> {
    if (previous === next || previous.isEmpty() || next.isEmpty()) return next
    if (next is UpdatedRows<T> && next.sharesRowsExcept(previous, next.index)) {
        val old = previous[next.index]
        if (id(old) == id(next.row)) return if (old == next.row) previous else next
    }
    var byId: HashMap<Any?, T>? = null
    var merged: ArrayList<T>? = null
    var reused = false
    var allSamePosition = previous.size == next.size
    for (i in next.indices) {
        val wasAllSamePosition = allSamePosition
        val row = next[i]
        val rowId = id(row)
        val prev = previous.getOrNull(i)
        val chosen: T = if (prev != null && id(prev) == rowId) {
            if (prev === row || prev == row) {
                reused = true
                prev
            } else {
                if (wasAllSamePosition && i == next.lastIndex) return previous.withRowUpdate(i, row)
                allSamePosition = false
                row
            }
        } else {
            allSamePosition = false
            val map = byId ?: HashMap<Any?, T>(previous.size * 2).also { m ->
                for (p in previous) m[id(p)] = p
                byId = m
            }
            val matched = map[rowId]
            if (matched != null && (matched === row || matched == row)) {
                reused = true
                matched
            } else {
                row
            }
        }
        if (merged != null) {
            merged.add(chosen)
        } else if (!allSamePosition && reused) {
            val source = if (wasAllSamePosition) previous else next
            merged = ArrayList<T>(next.size).apply {
                for (j in 0 until i) add(source[j])
                add(chosen)
            }
        }
    }
    if (allSamePosition) return previous
    return if (reused) merged!! else next
}

/** [next] when it differs from [previous], else [previous]'s instance. */
internal fun <T> stableValue(previous: T, next: T): T = if (previous == next) previous else next
