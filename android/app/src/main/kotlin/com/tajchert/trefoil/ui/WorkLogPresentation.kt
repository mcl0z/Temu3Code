/* Work-log presentation adapted from T3 Code's client-runtime work-log (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ProviderRetry
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.core.model.ToolActivity
import com.tajchert.trefoil.core.model.computeFileChangeLineCounts
import com.tajchert.trefoil.core.model.toolTextIndicatesEditFailure
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * Pure presentation contract for the thread work log. The Compose layer (ConversationParts.kt) only
 * consumes these; grouping and folding live in ConversationTimeline.kt.
 *
 * Trefoil's `ToolActivity.kind` is the T3 turn item `type` (core/session PresentationProjection.toolActivities):
 * `command_execution`, `file_change`, `file_search`, `web_search`, `dynamic_tool`, `reasoning`, `subagent`, `error`, ...
 * Claude's Read/Grep/Glob/LS arrive as `dynamic_tool`; the server titles Read calls `Read <path>` and searches
 * `Searched …`. `title` is the item title, falling back to the raw tool name (e.g. `mcp__t3-code__html_preview`),
 * so T3 MCP tools are recognised from the title. `file_read`/`read` kinds are accepted for older fixtures.
 */

/** Glyph for a work row; mapped to an icon by the UI. Mirrors T3 `toolGroupSummaryIconName`/`workEntryIconName`. */
internal enum class WorkIcon { Read, Edit, Command, CodeSearch, WebSearch, Browser, Device, Agent, Html, PullRequest, Todo, Notice, Stop, Other, Mixed, Reasoning, Error }

/** Header for a multi-entry tool group ("Ran 1 command and read 2 files"). [hasFailure] is for accessibility only. */
internal data class WorkGroupSummary(val label: String, val icon: WorkIcon, val hasFailure: Boolean)

/** One compact live preview chip shown in the trailing ticker of a [WorkGroupBranchLine]. */
internal data class WorkGroupBranchPreviewItem(
    val id: String,
    val label: String,
)

/** One categorized summary line rendered under the rounded `╰─` branch rail of a collapsed live [WorkGroup]. */
internal data class WorkGroupBranchLine(
    val key: String,
    val icon: WorkIcon,
    val prefix: String,
    val count: Int? = null,
    val suffix: String = "",
    val addedLines: Int = 0,
    val removedLines: Int = 0,
    val failedCount: Int = 0,
    val recentItems: List<WorkGroupBranchPreviewItem> = emptyList(),
) {
    val text: String get() = if (count != null) "$prefix$count$suffix" else prefix
}

private const val DISPLAY_FAILURE_CACHE_CAPACITY = 1024

private data class DisplayFailureCacheKey(
    val id: String,
    val kind: String,
    val status: String,
    val title: String,
    val exitCode: Int?,
    val outputIndicatesFailure: Boolean?,
    val failure: String?,
    val providerRetry: ProviderRetry?,
    val inputHash: Int,
    val outputLength: Int,
    val outputHash: Int,
)

private class DisplayFailureByIdEntry(
    val kind: String,
    val status: String,
    val title: String,
    val exitCode: Int?,
    val outputIndicatesFailure: Boolean?,
    val failure: String?,
    val providerRetry: ProviderRetry?,
    val inputRef: String?,
    val outputRef: String?,
    val result: Boolean,
)

private object DisplayFailureCache {
    private val lock = Any()
    private val byId = object : LinkedHashMap<String, DisplayFailureByIdEntry>(DISPLAY_FAILURE_CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DisplayFailureByIdEntry>?): Boolean =
            size > DISPLAY_FAILURE_CACHE_CAPACITY
    }
    private val map = object : LinkedHashMap<DisplayFailureCacheKey, Boolean>(DISPLAY_FAILURE_CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<DisplayFailureCacheKey, Boolean>?): Boolean =
            size > DISPLAY_FAILURE_CACHE_CAPACITY
    }

    fun getOrCompute(activity: ToolActivity, compute: () -> Boolean): Boolean {
        val out = activity.output
        val input = activity.input
        synchronized(lock) {
            val fast = byId[activity.id]
            if (fast != null &&
                fast.outputRef === out &&
                fast.inputRef === input &&
                fast.kind == activity.kind &&
                fast.status == activity.status &&
                fast.title == activity.title &&
                fast.exitCode == activity.exitCode &&
                fast.outputIndicatesFailure == activity.outputIndicatesFailure &&
                fast.failure == activity.failure &&
                fast.providerRetry == activity.providerRetry
            ) {
                return fast.result
            }
        }
        val key = DisplayFailureCacheKey(
            id = activity.id,
            kind = activity.kind,
            status = activity.status,
            title = activity.title,
            exitCode = activity.exitCode,
            outputIndicatesFailure = activity.outputIndicatesFailure,
            failure = activity.failure,
            providerRetry = activity.providerRetry,
            inputHash = input?.hashCode() ?: 0,
            outputLength = out?.length ?: -1,
            outputHash = out?.hashCode() ?: 0,
        )
        synchronized(lock) {
            map[key]?.let { cached ->
                byId[activity.id] = DisplayFailureByIdEntry(
                    kind = activity.kind,
                    status = activity.status,
                    title = activity.title,
                    exitCode = activity.exitCode,
                    outputIndicatesFailure = activity.outputIndicatesFailure,
                    failure = activity.failure,
                    providerRetry = activity.providerRetry,
                    inputRef = input,
                    outputRef = out,
                    result = cached,
                )
                return cached
            }
        }
        val computed = compute()
        synchronized(lock) {
            map[key] = computed
            byId[activity.id] = DisplayFailureByIdEntry(
                kind = activity.kind,
                status = activity.status,
                title = activity.title,
                exitCode = activity.exitCode,
                outputIndicatesFailure = activity.outputIndicatesFailure,
                failure = activity.failure,
                providerRetry = activity.providerRetry,
                inputRef = input,
                outputRef = out,
                result = computed,
            )
        }
        return computed
    }
}

/**
 * T3 `workEntryDisplayIndicatesToolFailure`: error items, failed/declined status, failure text, a failed T3 tool result,
 * then for commands the exit code (which outranks output text), outputIndicatesFailure and the output text heuristic.
 * Cancelled/interrupted/stopped are not failures, nor is a provider retry before it gives up. Reasoning prose is never scanned.
 */
internal val ToolActivity.displayFailure: Boolean get() {
    if (severeFailure || status in failedStatuses) return true
    if (providerRetry != null) return false
    if (kind == "reasoning" || kind in nonToolKinds) return false
    if (!failure.isNullOrBlank()) return true
    if (output.isNullOrEmpty()) {
        if (kind == "command_execution" && exitCode != null) return exitCode != 0
        return outputIndicatesFailure == true
    }
    return DisplayFailureCache.getOrCompute(this) {
        if (t3Tool != null && t3ResultIndicatesFailure(output)) return@getOrCompute true
        if (kind == "command_execution") {
            exitCode?.let { return@getOrCompute it != 0 }
            if (outputIndicatesFailure == true) return@getOrCompute true
            return@getOrCompute output?.let { toolOutputIndicatesFailure(it.take(maxScannedOutput)) } == true
        }
        outputIndicatesFailure == true || output?.let { toolOutputIndicatesFailure(it.take(maxScannedOutput)) } == true
    }
}

/** Provider error items (kind `error`) render prominently (destructive colour), a retried one only once it failed; everything else stays subtle. */
internal val ToolActivity.severeFailure: Boolean get() = kind == "error" && (providerRetry == null || status == "failed")

/** T3 `providerErrorPresentation` label of a retried provider error. */
private fun providerRetryLabel(retry: ProviderRetry, status: String): String {
    val progress = if (retry.maxAttempts == null) "${retry.attempt}" else "${retry.attempt}/${retry.maxAttempts}"
    val retries = "$progress ${if (retry.attempt == 1) "retry" else "retries"}"
    return when (status) {
        "running" -> l10n("Retrying provider ($progress)", "正在重试供应商（$progress）")
        "completed" -> l10n("Provider recovered ($retries)", "供应商已恢复（重试 $progress 次）")
        "failed" -> if (retry.usageLimit) {
            l10n("Usage limit reached after $retries", "重试 $progress 次后达到用量上限")
        } else {
            l10n("Provider error after $retries", "重试 $progress 次后供应商出错")
        }
        else -> l10n("Provider retry stopped ($progress)", "已停止供应商重试（$progress）")
    }
}

/** The failure message, and while a provider retry waits, for how long (T3 `providerErrorPresentation` detail). */
internal val ToolActivity.failureText: String? get() {
    val delay = providerRetry?.delayMillis?.takeIf { status == "running" && it > 0 } ?: return failure
    val wait = if (delay < 1_000) "${delay}ms" else BigDecimal(delay).movePointLeft(3).setScale(1, RoundingMode.HALF_UP).toPlainString().removeSuffix(".0") + "s"
    return listOfNotNull(failure?.takeIf { it.isNotBlank() }, l10n("Waiting $wait before retry.", "等待 $wait 后重试。")).joinToString(" ")
}

/**
 * Activities shown inside a group: reasoning only with non-blank text (or omitted output the user can load). Everything else stays
 * visible, including running entries outside the live run (their outcome is unknown and must remain inspectable).
 */
internal fun ToolActivity.visibleInGroup(): Boolean =
    if (kind == "reasoning") reasoningText.isNotBlank() || outputOmitted || detailsOmitted || outputExpired else true

/** Reasoning body text (output, falling back to detail). */
internal val ToolActivity.reasoningText: String get() = output?.takeIf { it.isNotBlank() } ?: detail

/**
 * Port of T3 `summarizeToolGroup`: reasoning is dropped (reasoning-only groups give "Thought" / "Thought (×N)"), the rest is
 * bucketed by action in first-seen order, at most two buckets are named (commands/edits first, generic tools last), the
 * remainder becomes "Performed N other actions", and labels join as a sentence. Icon follows T3 `toolGroupSummaryKind`.
 */
internal fun summarizeWorkGroup(activities: List<ToolActivity>): WorkGroupSummary {
    val tools = activities.filter { it.kind != "reasoning" }
    if (activities.isNotEmpty() && tools.isEmpty()) {
        val label = if (activities.size == 1) {
            l10n("Thought", "已思考")
        } else {
            l10n("Thought (×${activities.size})", "已思考 (×${activities.size})")
        }
        return WorkGroupSummary(label, WorkIcon.Reasoning, false)
    }
    val buckets = LinkedHashMap<WorkAction, MutableList<ToolActivity>>()
    tools.forEach { buckets.getOrPut(it.workAction) { mutableListOf() } += it }
    val summaries = buckets.entries.mapIndexed { index, (action, entries) -> Triple(index, action, entries) }
    val selected = summaries.sortedWith(compareBy({ it.second.priority }, { it.first })).take(2).sortedBy { it.first }
    val remaining = tools.size - selected.sumOf { it.third.size }
    val enLabels = selected.map { (_, action, entries) -> enActionLabel(action, entries) }.toMutableList()
    if (remaining > 0) enLabels += "Performed $remaining other ${if (remaining == 1) "action" else "actions"}"
    val enSentence = enLabels.mapIndexed { index, label -> if (index == 0) label else label.replaceFirstChar { it.lowercaseChar() } }
    val enSummary = if (enSentence.size < 3) enSentence.joinToString(" and ") else enSentence.dropLast(1).joinToString(", ") + ", and " + enSentence.last()
    val zhLabels = selected.map { (_, action, entries) -> zhActionLabel(action, entries) }.toMutableList()
    if (remaining > 0) zhLabels += "执行了另外 $remaining 项操作"
    val zhSummary = if (zhLabels.size < 3) zhLabels.joinToString("并") else zhLabels.dropLast(1).joinToString("、") + "，并" + zhLabels.last()
    val actions = buckets.keys
    val icon = when {
        actions.size != 1 -> WorkIcon.Mixed
        actions.first() == WorkAction.Other -> if (tools.all { it.kind == "subagent" }) WorkIcon.Agent else WorkIcon.Other
        else -> actions.first().icon
    }
    return WorkGroupSummary(l10n(enSummary, zhSummary), icon, tools.any { it.displayFailure })
}

private enum class BranchBucketKind(val priority: Int) {
    Edit(0),
    Command(1),
    Read(2),
    Reasoning(3),
    CodeSearch(4),
    WebSearch(5),
    Subagent(6),
    Browser(7),
    Device(7),
    Html(7),
    Other(8),
}

private const val FILE_STATS_CACHE_CAPACITY = 1024
private val NULL_FILE_STATS = -1 to -1

private class FileStatsByIdEntry(
    val status: String,
    val outputIndicatesFailure: Boolean?,
    val failure: String?,
    val additions: Int?,
    val deletions: Int?,
    val diffRef: String?,
    val oldRef: String?,
    val newRef: String?,
    val inputRef: String?,
    val outputRef: String?,
    val result: Pair<Int, Int>,
)

private object FileChangeStatsCache {
    private val lock = Any()
    private val byId = object : LinkedHashMap<String, FileStatsByIdEntry>(FILE_STATS_CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FileStatsByIdEntry>?): Boolean =
            size > FILE_STATS_CACHE_CAPACITY
    }

    fun getOrCompute(activity: ToolActivity, compute: () -> Pair<Int, Int>?): Pair<Int, Int>? {
        synchronized(lock) {
            val fast = byId[activity.id]
            if (fast != null &&
                fast.status == activity.status &&
                fast.outputIndicatesFailure == activity.outputIndicatesFailure &&
                fast.failure == activity.failure &&
                fast.additions == activity.additions &&
                fast.deletions == activity.deletions &&
                fast.diffRef === activity.diffStr &&
                fast.oldRef === activity.oldStr &&
                fast.newRef === activity.newStr &&
                fast.inputRef === activity.input &&
                fast.outputRef === activity.output
            ) {
                return if (fast.result === NULL_FILE_STATS) null else fast.result
            }
        }
        val computed = compute()
        val stored = computed ?: NULL_FILE_STATS
        synchronized(lock) {
            byId[activity.id] = FileStatsByIdEntry(
                status = activity.status,
                outputIndicatesFailure = activity.outputIndicatesFailure,
                failure = activity.failure,
                additions = activity.additions,
                deletions = activity.deletions,
                diffRef = activity.diffStr,
                oldRef = activity.oldStr,
                newRef = activity.newStr,
                inputRef = activity.input,
                outputRef = activity.output,
                result = stored,
            )
        }
        return computed
    }
}

/**
 * Authoritative `(added, removed)` line counts for a file-edit [activity], or null when the activity
 * is not a file edit, failed without applying edits, or carries zero line changes.
 */
internal fun fileChangeStats(activity: ToolActivity): Pair<Int, Int>? {
    if (activity.workAction != WorkAction.Edit) return null
    return FileChangeStatsCache.getOrCompute(activity) {
        computeFileChangeLineCounts(activity, failed = activity.displayFailure)
    }
}

/** Cumulative `(added, removed)` line counts across all applied file edits in [activities], or null when none. */
internal fun workGroupFileChangeStats(activities: List<ToolActivity>): Pair<Int, Int>? {
    if (activities.isEmpty()) return null
    var added = 0
    var removed = 0
    var hasEditStats = false
    for (activity in activities) {
        val (a, r) = fileChangeStats(activity) ?: continue
        added += a
        removed += r
        hasEditStats = true
    }
    return if (hasEditStats && (added > 0 || removed > 0)) added to removed else null
}

private fun editLineDelta(activity: ToolActivity): Pair<Int, Int> =
    fileChangeStats(activity) ?: (0 to 0)

private fun shortToolDisplayName(activity: ToolActivity): String? {
    val raw = activity.t3ToolName
        ?: activity.meaningfulTitle?.let(::normalizeCompactToolLabel)
        ?: return null
    val cleaned = raw.trim().takeIf { it.isNotEmpty() && it.length <= 24 && '\n' !in it } ?: return null
    return cleaned
}

private fun shortenBranchPreview(raw: String, maxChars: Int): String? {
    val collapsed = raw.replace(whitespace, " ").trim()
    if (collapsed.isEmpty()) return null
    if (collapsed.length <= maxChars) return collapsed
    val cut = if (collapsed[maxChars - 2].isHighSurrogate()) maxChars - 2 else maxChars - 1
    return collapsed.take(cut).trimEnd() + "…"
}

private const val TOOL_FIELD_CACHE_CAPACITY = 512

private class ToolFieldCacheEntry(
    val kindRef: String,
    val titleRef: String,
    val inputRef: String?,
    val fileNameRef: String?,
    val imagesRef: List<RemoteFileReference>,
    val t3ToolName: String?,
    val readPath: String?,
    val editPath: String?,
    val searchPreviewTerm: String?,
    val commandPreviewWord: String?,
)

private object ToolFieldExtractCache {
    private val lock = Any()
    private val byId = object : LinkedHashMap<String, ToolFieldCacheEntry>(TOOL_FIELD_CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ToolFieldCacheEntry>?): Boolean =
            size > TOOL_FIELD_CACHE_CAPACITY
    }

    fun getOrCompute(activity: ToolActivity): ToolFieldCacheEntry {
        synchronized(lock) {
            val hit = byId[activity.id]
            if (hit != null &&
                hit.kindRef === activity.kind &&
                hit.titleRef === activity.title &&
                hit.inputRef === activity.input &&
                hit.fileNameRef === activity.fileName &&
                hit.imagesRef === activity.images
            ) {
                return hit
            }
        }
        val computed = ToolFieldCacheEntry(
            kindRef = activity.kind,
            titleRef = activity.title,
            inputRef = activity.input,
            fileNameRef = activity.fileName,
            imagesRef = activity.images,
            t3ToolName = computeT3ToolName(activity),
            readPath = computeReadPath(activity),
            editPath = computeEditPath(activity),
            searchPreviewTerm = computeSearchPreviewTerm(activity),
            commandPreviewWord = computeCommandPreviewWord(activity),
        )
        synchronized(lock) {
            byId[activity.id] = computed
        }
        return computed
    }
}

private fun commandPreviewWord(activity: ToolActivity): String? =
    ToolFieldExtractCache.getOrCompute(activity).commandPreviewWord

private fun computeCommandPreviewWord(activity: ToolActivity): String? {
    val rawInput = activity.input?.trim()?.takeIf { it.isNotEmpty() }
    val commandText = rawInput?.let { raw ->
        if (raw.startsWith("{")) jsonStrings(raw, listOf("command", "cmd", "CommandLine", "commandLine")) ?: raw else raw
    }
    if (!commandText.isNullOrBlank()) {
        commandProgramName(commandText)?.let { return shortenBranchPreview(it, 20) }
        val fallback = commandText.lineSequence()
            .map(String::trim)
            .firstOrNull(String::isNotEmpty)
            ?.split(whitespace)
            ?.firstOrNull()
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.trim('"', '\'', ';', '&', '|', '(', ')')
            ?.removeSuffix(".exe")
            ?.removeSuffix(".EXE")
            ?.takeIf { it.isNotBlank() }
        if (fallback != null) return shortenBranchPreview(fallback, 20)
    }
    return activity.meaningfulTitle
        ?.split(whitespace)
        ?.firstOrNull()
        ?.trim('"', '\'', '`')
        ?.takeIf { it.isNotBlank() }
        ?.let { shortenBranchPreview(it, 20) }
}

private fun searchPreviewTerm(activity: ToolActivity): String? =
    ToolFieldExtractCache.getOrCompute(activity).searchPreviewTerm

private fun computeSearchPreviewTerm(activity: ToolActivity): String? {
    val fromInput = activity.input?.let { input ->
        jsonStrings(input, listOf("pattern", "query", "glob", "search_term"))
            ?: input.trim().takeIf { it.isNotEmpty() && !it.startsWith("{") }
    }
    val raw = fromInput ?: activity.meaningfulTitle
        ?.takeIf { !searchToolTitle.matches(it) }
        ?.removePrefix("Searched ")
        ?.removePrefix("已搜索 ")
    return raw?.let { shortenBranchPreview(it, 18) }
}

private fun reasoningPreviewChip(activity: ToolActivity): String? {
    val preview = thoughtPreview(activity.reasoningText)
    return if (preview.isBlank()) null else shortenBranchPreview(preview, 24)
}

/**
 * Collects up to [maxItems] most-recent preview chips in newest-first order so newly arriving tools
 * slide into index 0 and push older chips off the trailing edge.
 */
private fun collectRecentBranchPreviews(
    list: List<ToolActivity>,
    maxItems: Int,
    deduplicateByLabel: Boolean,
    extract: (ToolActivity) -> String?,
): List<WorkGroupBranchPreviewItem> {
    if (list.isEmpty() || maxItems <= 0) return emptyList()
    val out = ArrayList<WorkGroupBranchPreviewItem>(minOf(maxItems, list.size))
    val seen = if (deduplicateByLabel) HashSet<String>(maxItems * 2) else null
    for (i in list.lastIndex downTo 0) {
        val activity = list[i]
        val label = extract(activity)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
        if (seen != null && !seen.add(label)) continue
        out.add(WorkGroupBranchPreviewItem(id = activity.id, label = label))
        if (out.size >= maxItems) break
    }
    return out
}

/**
 * Categorized multi-line summary for a collapsed live [WorkGroup]'s `╰─` branch rail:
 * counts reads, edits (with cumulative `+added / -removed` line deltas), commands (with failure count),
 * reasoning rounds, searches, subagents and named tools, capped to [maxLines] lines.
 */
internal fun summarizeWorkGroupBranch(
    activities: List<ToolActivity>,
    maxLines: Int = 4,
): List<WorkGroupBranchLine> {
    if (activities.isEmpty() || maxLines <= 0) return emptyList()
    val buckets = LinkedHashMap<BranchBucketKind, MutableList<ToolActivity>>()
    for (activity in activities) {
        if (!activity.visibleInGroup()) continue
        val bucket = when {
            activity.kind == "reasoning" -> BranchBucketKind.Reasoning
            activity.kind == "subagent" -> BranchBucketKind.Subagent
            activity.kind == "system_notice" || activity.kind == "error" -> continue
            else -> when (activity.workAction) {
                WorkAction.Edit -> BranchBucketKind.Edit
                WorkAction.Command -> BranchBucketKind.Command
                WorkAction.Read -> BranchBucketKind.Read
                WorkAction.CodeSearch -> BranchBucketKind.CodeSearch
                WorkAction.WebSearch -> BranchBucketKind.WebSearch
                WorkAction.Browser -> BranchBucketKind.Browser
                WorkAction.Device -> BranchBucketKind.Device
                WorkAction.HtmlPreview, WorkAction.HtmlRender -> BranchBucketKind.Html
                WorkAction.Other -> BranchBucketKind.Other
            }
        }
        buckets.getOrPut(bucket) { mutableListOf() } += activity
    }
    if (buckets.isEmpty()) return emptyList()

    val indexed = buckets.entries.mapIndexed { idx, (kind, list) -> Triple(idx, kind, list) }
    val overflow = indexed.size > maxLines
    val keepCount = if (overflow) (maxLines - 1).coerceAtLeast(1) else indexed.size
    val selected = indexed
        .sortedWith(compareBy({ it.second.priority }, { it.first }))
        .take(keepCount)
        .sortedBy { it.first }
    val selectedKinds = selected.mapTo(HashSet()) { it.second }
    val remainingCount = if (overflow) {
        indexed.filterNot { it.second in selectedKinds }.sumOf { it.third.size }
    } else 0

    fun enCount(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

        val lines = selected.map { (_, kind, list) ->
        val n = list.size
        when (kind) {
            BranchBucketKind.Edit -> {
                val named = list.mapNotNull { it.editPath }
                val fileCount = named.toSet().size + list.size - named.size
                var added = 0
                var removed = 0
                var failed = 0
                for (item in list) {
                    val (a, r) = editLineDelta(item)
                    added += a
                    removed += r
                    if (item.displayFailure) failed++
                }
                WorkGroupBranchLine(
                    key = "edit",
                    icon = WorkIcon.Edit,
                    prefix = l10n("Edited ", "修改了 "),
                    count = fileCount,
                    suffix = l10n(if (fileCount == 1) " file" else " files", " 个文件"),
                    addedLines = added,
                    removedLines = removed,
                    failedCount = failed,
                    recentItems = collectRecentBranchPreviews(list, maxItems = 3, deduplicateByLabel = true) {
                        it.conciseTargetFileName()?.let { name -> shortenBranchPreview(name, 22) }
                    },
                )
            }
            BranchBucketKind.Command -> {
                val failed = list.count { it.displayFailure }
                WorkGroupBranchLine(
                    key = "command",
                    icon = WorkIcon.Command,
                    prefix = l10n("Ran ", "执行了 "),
                    count = n,
                    suffix = l10n(if (n == 1) " command" else " commands", " 条命令"),
                    failedCount = failed,
                    recentItems = collectRecentBranchPreviews(list, maxItems = 3, deduplicateByLabel = false, extract = ::commandPreviewWord),
                )
            }
            BranchBucketKind.Read -> WorkGroupBranchLine(
                key = "read",
                icon = WorkIcon.Read,
                prefix = l10n("Read ", "读取了 "),
                count = n,
                suffix = l10n(if (n == 1) " file" else " files", " 个文件"),
                recentItems = collectRecentBranchPreviews(list, maxItems = 3, deduplicateByLabel = true) {
                    it.conciseTargetFileName()?.let { name -> shortenBranchPreview(name, 22) }
                },
            )
            BranchBucketKind.Reasoning -> WorkGroupBranchLine(
                key = "reasoning",
                icon = WorkIcon.Reasoning,
                prefix = l10n("Thought ", "进行了 "),
                count = n,
                suffix = l10n(if (n == 1) " time" else " times", " 次思考"),
                recentItems = collectRecentBranchPreviews(list, maxItems = 1, deduplicateByLabel = false, extract = ::reasoningPreviewChip),
            )
            BranchBucketKind.CodeSearch -> WorkGroupBranchLine(
                key = "code_search",
                icon = WorkIcon.CodeSearch,
                prefix = l10n("Searched code ", "搜索代码 "),
                count = n,
                suffix = l10n(if (n == 1) " time" else " times", " 次"),
                recentItems = collectRecentBranchPreviews(list, maxItems = 2, deduplicateByLabel = true, extract = ::searchPreviewTerm),
            )
            BranchBucketKind.WebSearch -> WorkGroupBranchLine(
                key = "web_search",
                icon = WorkIcon.WebSearch,
                prefix = l10n("Searched the web ", "网页搜索 "),
                count = n,
                suffix = l10n(if (n == 1) " time" else " times", " 次"),
                recentItems = collectRecentBranchPreviews(list, maxItems = 2, deduplicateByLabel = true, extract = ::searchPreviewTerm),
            )
            BranchBucketKind.Subagent -> WorkGroupBranchLine(
                key = "subagent",
                icon = WorkIcon.Agent,
                prefix = l10n("Ran ", "派发了 "),
                count = n,
                suffix = l10n(if (n == 1) " subagent" else " subagents", " 个子代理"),
                recentItems = collectRecentBranchPreviews(list, maxItems = 2, deduplicateByLabel = true) {
                    it.meaningfulTitle?.let { name -> shortenBranchPreview(name, 18) }
                },
            )
            BranchBucketKind.Browser -> WorkGroupBranchLine(
                key = "browser",
                icon = WorkIcon.Browser,
                prefix = l10n("Used browser ", "使用了浏览器 "),
                count = n,
                suffix = l10n(if (n == 1) " time" else " times", " 次"),
            )
            BranchBucketKind.Device -> WorkGroupBranchLine(
                key = "device",
                icon = WorkIcon.Device,
                prefix = l10n("Used device controls ", "使用了设备控制 "),
                count = n,
                suffix = l10n(if (n == 1) " time" else " times", " 次"),
            )
            BranchBucketKind.Html -> WorkGroupBranchLine(
                key = "html",
                icon = WorkIcon.Html,
                prefix = l10n("Rendered ", "渲染了 "),
                count = n,
                suffix = l10n(if (n == 1) " HTML page" else " HTML pages", " 个 HTML 页面"),
            )
            BranchBucketKind.Other -> {
                val failed = list.count { it.displayFailure }
                val distinctNames = list.mapNotNull(::shortToolDisplayName).distinct()
                when {
                    distinctNames.isEmpty() -> WorkGroupBranchLine(
                        key = "other",
                        icon = WorkIcon.Other,
                        prefix = l10n("Used ", "调用了 "),
                        count = n,
                        suffix = l10n(if (n == 1) " tool" else " tools", " 次工具"),
                        failedCount = failed,
                    )
                    distinctNames.size == 1 && n == 1 -> WorkGroupBranchLine(
                        key = "other",
                        icon = WorkIcon.Other,
                        prefix = l10n("Called ${distinctNames[0]}", "调用了 ${distinctNames[0]}"),
                        count = null,
                        suffix = "",
                        failedCount = failed,
                    )
                    distinctNames.size == 1 -> WorkGroupBranchLine(
                        key = "other",
                        icon = WorkIcon.Other,
                        prefix = l10n("Called ${distinctNames[0]} (", "调用了 ${distinctNames[0]} "),
                        count = n,
                        suffix = l10n(" times)", " 次"),
                        failedCount = failed,
                    )
                    else -> {
                        val preview = distinctNames.take(2).joinToString(l10n(", ", "、"))
                        WorkGroupBranchLine(
                            key = "other",
                            icon = WorkIcon.Other,
                            prefix = l10n("Called $preview (", "调用了 $preview 等 "),
                            count = n,
                            suffix = l10n(" calls)", " 次工具"),
                            failedCount = failed,
                        )
                    }
                }
            }
        }
    }.toMutableList()

    if (remainingCount > 0) {
        lines += WorkGroupBranchLine(
            key = "leftover",
            icon = WorkIcon.Mixed,
            prefix = l10n("", "其余 "),
            count = remainingCount,
            suffix = l10n(if (remainingCount == 1) " other action" else " other actions", " 项操作"),
        )
    }
    return lines
}

/** Label for a group holding exactly one visible activity (no header): T3 `singleToolCallLabel`, with edits summarised ("Changed 1 file"). */
internal fun singleWorkLabel(activity: ToolActivity): String {
    if (activity.kind == "system_notice") return activity.noticeMessage
    if (activity.kind == "reasoning") return thoughtPreview(activity.reasoningText).ifBlank { l10n("Thought", "已思考") }
    if (activity.workAction == WorkAction.Edit) return summarizeWorkGroup(listOf(activity)).label
    t3ToolDisplayName(activity, activity.lifecycle)?.let { return it }
    if (activity.kind == "web_search") return activity.meaningfulTitle?.let(::boundedLabel) ?: l10n("Web search", "网页搜索")
    return workEntryLabel(activity)
}

/** Label for one row inside an expanded group (T3 `workEntryDisplayLabel`): command text, "Read <path>", file path, search, thought preview, tool title. */
internal fun localizedInterruptReason(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return when (trimmed.lowercase()) {
        "stopped by user" -> l10n("Stopped by user", "用户已停止")
        "force stopped by user", "force-stopped by user" -> l10n("Force stopped by user", "用户已强制停止")
        "cancelled by user", "canceled by user" -> l10n("Cancelled by user", "用户已取消")
        "interrupted by user" -> l10n("Interrupted by user", "用户已中断")
        "interrupt requested" -> l10n("Interrupt requested", "已请求中断")
        "timed out", "timeout" -> l10n("Timed out", "请求超时")
        else -> trimmed
    }
}

private const val MAX_INLINE_INTERRUPT_REASON_CHARS = 48

internal fun ToolActivity.isRedundantOrInlineInterruptDetail(): Boolean {
    if (kind != "run_interrupt_request" && kind != "run_interrupt_result") return false
    if (!input.isNullOrBlank() || !output.isNullOrBlank() || !diffStr.isNullOrBlank() ||
        !oldStr.isNullOrBlank() || !newStr.isNullOrBlank() || !searchResults.isNullOrBlank() ||
        !failure.isNullOrBlank() || images.isNotEmpty() || outputOmitted || detailsOmitted ||
        detailTruncated || outputExpired || (exitCode != null && exitCode != 0)
    ) return false
    val raw = detail.trim()
    if (raw.isEmpty()) return true
    if ('\n' in raw || raw.length > MAX_INLINE_INTERRUPT_REASON_CHARS) return false
    return true
}

internal fun ToolActivity.inlineInterruptReason(): String? {
    if (!isRedundantOrInlineInterruptDetail()) return null
    val raw = detail.trim()
    if (raw.isEmpty()) return null
    val redundant = (kind == "run_interrupt_request" && raw.equals("interrupt requested", ignoreCase = true)) ||
        (kind == "run_interrupt_result" && raw.equals("interrupted", ignoreCase = true))
    if (redundant) return null
    return localizedInterruptReason(raw).takeIf { it.isNotEmpty() }
}

internal fun workEntryLabel(activity: ToolActivity): String {
    if (activity.kind == "system_notice") return activity.noticeMessage
    if (activity.kind == "run_interrupt_request") {
        if (activity.isRunning) return l10n("Stopping…", "正在请求中断…")
        val reason = activity.inlineInterruptReason()
        return if (reason != null) {
            l10n("Interrupt requested · $reason", "已请求中断 · $reason")
        } else {
            l10n("Interrupt requested", "已请求中断")
        }
    }
    if (activity.kind == "run_interrupt_result") {
        val reason = activity.inlineInterruptReason()
        return if (reason != null) {
            l10n("Interrupted · $reason", "已中断 · $reason")
        } else {
            l10n("Interrupted", "已中断")
        }
    }
    if (activity.kind == "reasoning") return thoughtPreview(activity.reasoningText).ifBlank { l10n("Thought", "已思考") }
    activity.providerRetry?.let { return providerRetryLabel(it, activity.status) }
    t3ToolDisplayName(activity, activity.lifecycle)?.let { return it }
    val command = activity.input?.takeIf { activity.kind == "command_execution" && it.isNotBlank() }
    if (command != null) return activity.commandDescription ?: when (activity.lifecycle) {
        // It did not run, or not to the end, so it must not read "Ran …".
        Lifecycle.Declined -> commandStatusLabel(Lifecycle.Declined, command)
        Lifecycle.Stopped -> commandStatusLabel(Lifecycle.Stopped, command)
        else -> activity.derivedCommandLabel?.text ?: commandDisplayText(command)
    }
    val action = activity.workAction
    if (action == WorkAction.CodeSearch || action == WorkAction.WebSearch) searchLabel(activity)?.let { return it }
    if (action == WorkAction.Read) return activity.readPath?.let { l10n("Read $it", "读取 $it") } ?: l10n("Read file", "读取文件")
    if (action == WorkAction.Edit) activity.editPath?.let { return it }
    activity.meaningfulTitle?.let { title -> return normalizeCompactToolLabel(title).replaceFirstChar { it.uppercaseChar() } }
    return when (activity.kind) {
        "command_execution" -> l10n("Command", "命令")
        "file_change" -> l10n("File change", "文件更改")
        "file_search" -> l10n("Searched files", "已搜索文件")
        "web_search" -> l10n("Web search", "网页搜索")
        else -> normalizeCompactToolLabel(activity.title).replaceFirstChar { it.uppercaseChar() }
    }
}

/** T3 labels a `system_notice` row with its message (`session-logic` `label: item.message`), falling back to the title. */
internal val ToolActivity.noticeMessage: String get() = detail.trim().ifBlank { title }

/** T3 shows every `system_notice` except `level: "info"` as a `runtime.warning`: amber alert icon and amber label. */
internal val ToolActivity.isWarningNotice: Boolean get() = kind == "system_notice" && noticeLevel != "info"

private val pullRequestToolNames = setOf(
    "link_pull_request", "link_pull_requests", "unlink_pull_request", "unlink_pull_requests",
    "list_thread_pull_requests", "watch_pull_request", "unwatch_pull_request",
    "write_pull_request_guides", "read_pull_request_guide",
    "pull_request_read", "pull_request_list", "pull_request_create", "pull_request_update",
    "pull_request_respond", "pull_request_review", "pull_request_merge",
)

private val agentToolNames = setOf(
    "delegate_task", "task_status", "task_cancel", "t3_workflow", "t3_workflow_stop",
)

internal data class WorkEntryPresentation(
    val label: String,
    val failed: Boolean,
    val icon: WorkIcon,
)

/**
 * Resolves a row's display label, failure state and icon in one pass so `derivedCommandLabel`,
 * `workAction`, `lifecycle` and `displayFailure` are never evaluated repeatedly for the same entry.
 */
internal fun resolveWorkEntryPresentation(
    activity: ToolActivity,
    running: Boolean,
    single: Boolean,
): WorkEntryPresentation {
    val failed = activity.displayFailure
    val lifecycle = activity.lifecycle
    var commandLabelComputed = false
    var cachedCommandLabel: CommandLabel? = null
    fun commandLabelOnce(): CommandLabel? {
        if (!commandLabelComputed) {
            cachedCommandLabel = when (lifecycle) {
                Lifecycle.InProgress, Lifecycle.Declined, Lifecycle.Stopped -> null
                else -> activity.input?.let { commandLabel(it, failed = failed, exitCode = activity.exitCode) }
            }
            commandLabelComputed = true
        }
        return cachedCommandLabel
    }

    var actionComputed = false
    var cachedAction: WorkAction? = null
    fun workActionOnce(): WorkAction {
        if (!actionComputed) {
            cachedAction = activity.t3Tool?.action ?: when (activity.kind) {
                "command_execution" -> when (commandLabelOnce()?.action) {
                    CommandAction.Read -> WorkAction.Read
                    CommandAction.Search -> WorkAction.CodeSearch
                    else -> WorkAction.Command
                }
                "file_change" -> WorkAction.Edit
                "file_read", "read" -> WorkAction.Read
                "file_search" -> WorkAction.CodeSearch
                "web_search" -> if (grepWord.containsMatchIn(activity.title)) WorkAction.CodeSearch else WorkAction.WebSearch
                else -> when {
                    editToolTitle.matches(activity.title.trim()) -> WorkAction.Edit
                    readTitle.matches(activity.title.trim()) || activity.title.startsWith("Read ") || activity.images.any { it.path != null } -> WorkAction.Read
                    searchToolTitle.matches(activity.title.trim()) || activity.title.startsWith("Searched ") -> WorkAction.CodeSearch
                    else -> WorkAction.Other
                }
            }
            actionComputed = true
        }
        return cachedAction!!
    }

    fun entryLabelOnce(): String {
        if (activity.kind == "system_notice") return activity.noticeMessage
        if (activity.kind == "run_interrupt_request") {
            if (activity.isRunning) return l10n("Stopping…", "正在请求中断…")
            val reason = activity.inlineInterruptReason()
            return if (reason != null) {
                l10n("Interrupt requested · $reason", "已请求中断 · $reason")
            } else {
                l10n("Interrupt requested", "已请求中断")
            }
        }
        if (activity.kind == "run_interrupt_result") {
            val reason = activity.inlineInterruptReason()
            return if (reason != null) {
                l10n("Interrupted · $reason", "已中断 · $reason")
            } else {
                l10n("Interrupted", "已中断")
            }
        }
        if (activity.kind == "reasoning") return thoughtPreview(activity.reasoningText).ifBlank { l10n("Thought", "已思考") }
        t3ToolDisplayName(activity, lifecycle)?.let { return it }
        val command = activity.input?.takeIf { activity.kind == "command_execution" && it.isNotBlank() }
        if (command != null) return activity.commandDescription ?: when (lifecycle) {
            Lifecycle.Declined -> commandStatusLabel(Lifecycle.Declined, command)
            Lifecycle.Stopped -> commandStatusLabel(Lifecycle.Stopped, command)
            else -> commandLabelOnce()?.text ?: commandDisplayText(command)
        }
        val action = workActionOnce()
        if (action == WorkAction.CodeSearch || action == WorkAction.WebSearch) searchLabel(activity)?.let { return it }
        if (action == WorkAction.Read) return activity.readPath?.let { l10n("Read $it", "读取 $it") } ?: l10n("Read file", "读取文件")
        if (action == WorkAction.Edit) activity.editPath?.let { return it }
        activity.meaningfulTitle?.let { title -> return normalizeCompactToolLabel(title).replaceFirstChar { it.uppercaseChar() } }
        return when (activity.kind) {
            "command_execution" -> l10n("Command", "命令")
            "file_change" -> l10n("File change", "文件更改")
            "file_search" -> l10n("Searched files", "已搜索文件")
            "web_search" -> l10n("Web search", "网页搜索")
            else -> normalizeCompactToolLabel(activity.title).replaceFirstChar { it.uppercaseChar() }
        }
    }

    val label = when {
        running && (single || activity.kind == "command_execution") -> {
            if (activity.kind == "reasoning") thoughtPreview(activity.reasoningText).ifBlank { l10n("Thinking", "思考中") }
            else {
                val status = lifecycle.let { if (it == Lifecycle.Failed || it == Lifecycle.Declined || it == Lifecycle.Stopped) it else Lifecycle.InProgress }
                t3ToolDisplayName(activity, status) ?: run {
                    val command = activity.input?.trim()?.takeIf { activity.kind == "command_execution" && it.isNotEmpty() }
                    if (command != null) {
                        if (status == Lifecycle.InProgress) activity.commandDescription ?: commandStatusLabel(status, command)
                        else commandStatusLabel(status, command)
                    } else {
                        entryLabelOnce()
                    }
                }
            }
        }
        single -> {
            if (activity.kind == "system_notice") activity.noticeMessage
            else if (activity.kind == "reasoning") thoughtPreview(activity.reasoningText).ifBlank { l10n("Thought", "已思考") }
            else if (workActionOnce() == WorkAction.Edit) summarizeWorkGroup(listOf(activity)).label
            else t3ToolDisplayName(activity, lifecycle)
                ?: if (activity.kind == "web_search") activity.meaningfulTitle?.let(::boundedLabel) ?: l10n("Web search", "网页搜索")
                else entryLabelOnce()
        }
        else -> entryLabelOnce()
    }

    val icon = when (activity.kind) {
        "error" -> WorkIcon.Error
        "reasoning" -> WorkIcon.Reasoning
        "subagent" -> WorkIcon.Agent
        "todo_list" -> WorkIcon.Todo
        "system_notice" -> if (activity.isWarningNotice) WorkIcon.Error else WorkIcon.Notice
        "run_interrupt_request", "run_interrupt_result" -> WorkIcon.Stop
        else -> when (activity.t3ToolName) {
            in pullRequestToolNames -> WorkIcon.PullRequest
            in agentToolNames -> WorkIcon.Agent
            else -> workActionOnce().icon
        }
    }

    return WorkEntryPresentation(label = label, failed = failed, icon = icon)
}

internal fun workEntryIcon(activity: ToolActivity): WorkIcon {
    when (activity.kind) {
        "error" -> return WorkIcon.Error
        "reasoning" -> return WorkIcon.Reasoning
        "subagent" -> return WorkIcon.Agent
        "todo_list" -> return WorkIcon.Todo
        "system_notice" -> return if (activity.isWarningNotice) WorkIcon.Error else WorkIcon.Notice
        "run_interrupt_request", "run_interrupt_result" -> return WorkIcon.Stop
    }
    val toolName = activity.t3ToolName
    if (toolName != null) {
        when (toolName) {
            in pullRequestToolNames -> return WorkIcon.PullRequest
            in agentToolNames -> return WorkIcon.Agent
        }
    }
    return activity.workAction.icon
}

/**
 * Live row label for the latest in-progress activity (T3 `workLiveLabel`): the current thought line (or "Thinking"),
 * a T3 tool's present tense ("Previewing an HTML page"), a command's description or "Running gradlew", else the entry label.
 */
internal fun liveWorkLabel(activity: ToolActivity): String {
    if (activity.kind == "reasoning") return thoughtPreview(activity.reasoningText).ifBlank { l10n("Thinking", "思考中") }
    val status = activity.lifecycle.let { if (it == Lifecycle.Failed || it == Lifecycle.Declined || it == Lifecycle.Stopped) it else Lifecycle.InProgress }
    t3ToolDisplayName(activity, status)?.let { return it }
    val command = activity.input?.trim()?.takeIf { activity.kind == "command_execution" && it.isNotEmpty() }
    if (command != null) {
        if (status == Lifecycle.InProgress) activity.commandDescription?.let { return it }
        return commandStatusLabel(status, command)
    }
    return workEntryLabel(activity)
}

/** What the agent said the command does (Claude's Bash `description`). */
private val ToolActivity.commandDescription: String? get() = description?.let(::boundedLabel)?.takeIf { it.isNotEmpty() }

/** Label derived from the command, or null while it has no outcome: a command still marked running may never have finished. */
private val ToolActivity.derivedCommandLabel: CommandLabel? get() = when (lifecycle) {
    Lifecycle.InProgress, Lifecycle.Declined, Lifecycle.Stopped -> null
    else -> input?.let { commandLabel(it, failed = displayFailure, exitCode = exitCode) }
}

private fun commandStatusLabel(status: Lifecycle, command: String): String {
    val program = commandProgramName(command)
    val enVerb = when (status) { Lifecycle.Failed -> "Failed"; Lifecycle.Declined -> "Declined"; Lifecycle.Stopped -> "Stopped"; else -> "Running" }
    val zhLabel = when (status) {
        Lifecycle.Failed -> if (program != null) "$program 执行失败" else "命令执行失败"
        Lifecycle.Declined -> if (program != null) "已拒绝执行 $program" else "已拒绝执行命令"
        Lifecycle.Stopped -> if (program != null) "已停止 $program" else "已停止执行命令"
        else -> if (program != null) "正在运行 $program" else "正在执行命令"
    }
    return l10n("$enVerb ${program ?: "command"}", zhLabel)
}

private val liveStatusFilePathRegex = Regex("""(?i)"(?:path|file_path|filePath|target_file|targetFile)"\s*:\s*"([^"]+)"""")

private fun conciseFileBasename(raw: String?): String? {
    val trimmed = raw?.trim()?.trim('"', '\'', '`')?.substringBefore('#')?.substringBefore('?')?.trim()
        ?.takeIf { it.isNotEmpty() } ?: return null
    val base = trimmed.substringAfterLast('/').substringAfterLast('\\').trim()
    return base.takeIf { it.isNotEmpty() }
}

private fun ToolActivity.conciseTargetFileName(): String? =
    conciseFileBasename(fileName)
        ?: conciseFileBasename(readPath)
        ?: input?.let { liveStatusFilePathRegex.find(it)?.groupValues?.getOrNull(1) }?.let(::conciseFileBasename)

/**
 * Concise status label for the unified bottom live-shimmer row:
 * - Commands omit long arguments ("Running command…" / "执行命令中…").
 * - File writes/edits/reads append only the short filename (basename), never full paths.
 */
internal fun conciseLiveToolStatusLabel(activity: ToolActivity): String {
    val file = activity.conciseTargetFileName()
    return when (workEntryIcon(activity)) {
        WorkIcon.Command -> l10n("Running command…", "执行命令中…")
        WorkIcon.Edit -> {
            val isWrite = activity.title.contains("write", ignoreCase = true) ||
                activity.title.contains("create", ignoreCase = true) ||
                activity.detail.contains("create", ignoreCase = true)
            when {
                isWrite && file != null -> l10n("Writing $file", "正在写文件 $file")
                isWrite -> l10n("Writing file…", "正在写文件…")
                file != null -> l10n("Editing $file", "正在改文件 $file")
                else -> l10n("Editing file…", "正在改文件…")
            }
        }
        WorkIcon.Read -> if (file != null) l10n("Reading $file", "读取文件 $file") else l10n("Reading file…", "读取文件中…")
        WorkIcon.CodeSearch -> l10n("Searching code…", "搜索代码中…")
        WorkIcon.WebSearch -> l10n("Searching web…", "搜索网页中…")
        WorkIcon.Browser -> l10n("Browsing…", "浏览网页中…")
        WorkIcon.Device -> l10n("Checking device…", "操作设备中…")
        WorkIcon.Agent -> l10n("Running agent…", "运行子代理中…")
        WorkIcon.Html -> l10n("Rendering preview…", "渲染预览中…")
        WorkIcon.PullRequest -> l10n("Updating pull request…", "处理 PR 中…")
        WorkIcon.Todo -> l10n("Updating tasks…", "更新任务中…")
        WorkIcon.Notice -> l10n("Working…", "处理中…")
        WorkIcon.Stop -> l10n("Stopping…", "正在停止…")
        WorkIcon.Reasoning -> l10n("Thinking", "思考中")
        WorkIcon.Other, WorkIcon.Mixed, WorkIcon.Error -> l10n("Running tool…", "运行工具中…")
    }
}

/** Port of T3 `liveThoughtLine`: a leading **Heading** line wins, else the first sentence; markdown markers are stripped. */
internal fun thoughtPreview(markdown: String): String {
    val source = markdown.take(maxThoughtSource)
    val heading = thoughtHeading.find(source)?.groupValues?.get(1)
    val text = (heading ?: source)
        .replace(markdownLink, "\$1")
        .replace(markdownListMarker, "")
        .replace(markdownCodeBoldStrike, "")
        .replace(markdownEmphasis, "\$1\$2")
        .replace(whitespace, " ")
        .trim()
    if (heading != null) return text
    val end = sentenceEnd.find(text) ?: return text
    return text.substring(0, end.range.last + 1)
}

/** Distinct images produced by a group's activities, in order, for the thumbnail strip under the group. */
internal fun viewedImages(activities: List<ToolActivity>): List<RemoteFileReference> =
    activities.flatMap { it.images }.distinctBy { it.identity }

/**
 * Simplified port of T3 `commandProgramName`: unwraps `bash -lc '…'`, skips `cd`/`export` segments, env assignments and
 * prefixes such as `sudo`/`env`/`time`, and returns the program basename. `cd /x; FOO=1 ./gradlew test` → `gradlew`.
 */
internal fun commandProgramName(command: String): String? {
    for (segment in shellSegments(withoutShellWrapper(command)) ?: return null) {
        val tokens = shellTokens(segment) ?: return null
        var index = 0
        var prefix: String? = null
        while (index < tokens.size) {
            val word = tokens[index]
            index += when {
                envAssignment.matches(word) -> 1
                word in commandPrefixes -> { prefix = word; 1 }
                prefix != null && word.startsWith("-") -> if (prefixValueOptions[prefix]?.matches(word) == true) 2 else 1
                else -> break
            }
        }
        val token = tokens.getOrNull(index) ?: continue
        if (token in navigationCommands) continue
        val program = token.split('/', '\\').last().removeSuffix(".exe").removeSuffix(".EXE")
        return program.takeIf { it.isNotBlank() }
    }
    return null
}

/** T3 `commandDisplayText`: drops a single-script shell wrapper and shows control characters as Unicode control pictures. */
internal fun commandDisplayText(command: String): String =
    boundedLabel(withoutShellWrapper(command).replace(controlCharacters) { match ->
        val char = match.value[0]
        if (char == '\u007f') "␡" else (0x2400 + char.code).toChar().toString()
    })

/** Row labels are single-line: whitespace (newlines included) collapses to one space and the text is capped at [maxLabelLength] characters. */
internal const val maxLabelLength = 200

internal fun boundedLabel(text: String): String {
    val collapsed = text.replace(whitespace, " ").trim()
    if (collapsed.length <= maxLabelLength) return collapsed
    // Never cut between the two halves of a surrogate pair (an emoji at the boundary).
    val cut = if (collapsed[maxLabelLength - 2].isHighSurrogate()) maxLabelLength - 2 else maxLabelLength - 1
    return collapsed.take(cut).trimEnd() + "…"
}

// region T3 tool classification

private enum class WorkAction(val priority: Int, val icon: WorkIcon) {
    Command(0, WorkIcon.Command), Edit(0, WorkIcon.Edit), Read(1, WorkIcon.Read), CodeSearch(1, WorkIcon.CodeSearch),
    WebSearch(1, WorkIcon.WebSearch), HtmlPreview(1, WorkIcon.Html), HtmlRender(1, WorkIcon.Html),
    Browser(1, WorkIcon.Browser), Device(1, WorkIcon.Device), Other(2, WorkIcon.Other),
}

/** T3 tool lifecycle (`inProgress | completed | failed | declined | stopped`) mapped from Trefoil's raw status strings. */
private enum class Lifecycle { InProgress, Completed, Failed, Declined, Stopped, Unknown }

private val failedStatuses = setOf("error", "failed", "failure", "declined")
private val completedStatuses = setOf("completed", "succeeded", "success", "done")
private val stoppedStatuses = setOf("stopped", "interrupted", "cancelled", "canceled")
/** Kinds T3 does not treat as tool calls, so their text is never scanned for failure phrases. */
private val nonToolKinds = setOf("notification", "system_notice", "proposed_plan", "todo_list", "compaction", "checkpoint",
    "handoff", "fork", "thread_created", "run_interrupt_request", "run_interrupt_result", "secret_request", "link_request", "feedback_request")

private val ToolActivity.lifecycle: Lifecycle get() = when {
    status == "declined" -> Lifecycle.Declined
    status in failedStatuses || (t3Tool != null && t3ResultIndicatesFailure(output)) -> Lifecycle.Failed
    isRunning -> Lifecycle.InProgress
    status in completedStatuses -> Lifecycle.Completed
    status in stoppedStatuses -> Lifecycle.Stopped
    else -> Lifecycle.Unknown
}

/** T3 MCP tools (aligned with shared/t3McpToolPresentation): labels are action, running, completed, object, zhAction. */
private class T3Tool(val action: WorkAction, val verb: String, val running: String, val completed: String, val detail: String, val zhAction: String)

private val t3Tools: Map<String, T3Tool> = buildMap {
    fun tool(name: String, action: WorkAction, labels: String) {
        val (verb, running, completed, detail, zhAction) = labels.split('|')
        put(name, T3Tool(action, verb, running, completed, detail, zhAction))
    }
    tool("html_preview", WorkAction.HtmlPreview, "Preview|Previewing|Previewed|an HTML page|预览 HTML 页面")
    tool("html_render", WorkAction.HtmlRender, "Render|Rendering|Rendered|an HTML page|渲染 HTML 页面")
    tool("preview_status", WorkAction.Browser, "Get|Getting|Got|preview browser status|获取预览浏览器状态")
    tool("preview_open", WorkAction.Browser, "Open|Opening|Opened|a page in the preview browser|在预览浏览器中打开页面")
    tool("preview_navigate", WorkAction.Browser, "Navigate|Navigating|Navigated|the preview browser|导航预览浏览器")
    tool("preview_dialog", WorkAction.Browser, "Respond|Responding|Responded|to a preview browser dialog|响应预览浏览器弹窗")
    tool("preview_snapshot", WorkAction.Browser, "Take a snapshot of|Taking a snapshot of|Took a snapshot of|the preview page|拍摄预览页面快照")
    tool("preview_act", WorkAction.Browser, "Use|Using|Used|the preview browser|操作预览浏览器")
    tool("preview_click", WorkAction.Browser, "Click|Clicking|Clicked|in the preview browser|在预览浏览器中点击")
    tool("preview_press", WorkAction.Browser, "Press|Pressing|Pressed|a key in the preview browser|在预览浏览器中按键")
    tool("preview_type", WorkAction.Browser, "Type|Typing|Typed|in the preview browser|在预览浏览器中输入")
    tool("preview_hover", WorkAction.Browser, "Hover|Hovering|Hovered|in the preview browser|在预览浏览器中悬停")
    tool("preview_select", WorkAction.Browser, "Choose|Choosing|Chose|an option in the preview browser|在预览浏览器中选择选项")
    tool("preview_drag", WorkAction.Browser, "Drag|Dragging|Dragged|in the preview browser|在预览浏览器中拖拽")
    tool("preview_upload", WorkAction.Browser, "Upload|Uploading|Uploaded|files to the preview browser|向预览浏览器上传文件")
    tool("preview_scroll", WorkAction.Browser, "Scroll|Scrolling|Scrolled|the preview browser|滚动预览浏览器")
    tool("preview_resize", WorkAction.Browser, "Resize|Resizing|Resized|the preview browser|调整预览浏览器大小")
    tool("preview_evaluate", WorkAction.Browser, "Evaluate|Evaluating|Evaluated|script in the preview browser|在预览浏览器中执行脚本")
    tool("preview_wait_for", WorkAction.Browser, "Wait|Waiting|Waited|for the preview page|等待预览页面")
    tool("preview_set_appearance", WorkAction.Browser, "Set|Setting|Set|preview browser appearance|设置预览浏览器外观")
    tool("preview_recording_start", WorkAction.Browser, "Start|Starting|Started|recording the preview browser|开始录制预览浏览器")
    tool("preview_recording_stop", WorkAction.Browser, "Stop|Stopping|Stopped|recording the preview browser|停止录制预览浏览器")
    tool("t3_preview_list", WorkAction.Browser, "List|Listing|Listed|preview tabs|列出预览标签页")
    tool("t3_preview_close", WorkAction.Browser, "Close|Closing|Closed|a preview tab|关闭预览标签页")
    tool("device_list", WorkAction.Device, "List|Listing|Listed|simulators and emulators|列出模拟器与仿真器")
    tool("device_open", WorkAction.Device, "Open|Opening|Opened|a device in the Device panel|在设备面板中打开设备")
    tool("device_screenshot", WorkAction.Device, "Take a screenshot of|Taking a screenshot of|Took a screenshot of|the device|截取设备屏幕")
    tool("device_close", WorkAction.Device, "Close|Closing|Closed|a device|关闭设备")
    tool("request_secret", WorkAction.Other, "Ask for|Asking for|Asked for|a secret|请求凭证")
    tool("t3_environment_link", WorkAction.Other, "Ask to link|Asking to link|Asked to link|an environment|请求关联环境")
    tool("t3_environment_unlink", WorkAction.Other, "Forget|Forgetting|Forgot|a linked environment|移除已关联环境")
    tool("t3_environment_links", WorkAction.Other, "List|Listing|Listed|linked environments|查看已关联环境")
    tool("t3_environment_read", WorkAction.Other, "Read|Reading|Read|environment details|读取环境信息")
    tool("t3_environment_preferences_update", WorkAction.Other, "Update|Updating|Updated|environment preferences|更新环境偏好设置")
    tool("t3_theme_read", WorkAction.Other, "Read|Reading|Read|themes|读取主题列表")
    tool("t3_theme_set", WorkAction.Other, "Set|Setting|Set|the theme|设置主题")
    tool("t3_project_list", WorkAction.Other, "List|Listing|Listed|projects|列出项目")
    tool("t3_project_read", WorkAction.Other, "Read|Reading|Read|a project|读取项目信息")
    tool("t3_project_create", WorkAction.Other, "Register|Registering|Registered|a project|注册项目")
    tool("t3_project_update", WorkAction.Other, "Update|Updating|Updated|a project|更新项目")
    tool("t3_project_delete", WorkAction.Other, "Delete|Deleting|Deleted|a project|删除项目")
    tool("t3_project_clone", WorkAction.Other, "Clone|Cloning|Cloned|a repository|克隆仓库")
    tool("t3_attachment_prepare_upload", WorkAction.Other, "Prepare|Preparing|Prepared|an attachment upload|准备上传附件")
    tool("t3_attachment_discard", WorkAction.Other, "Discard|Discarding|Discarded|a pending attachment|丢弃待传附件")
    tool("t3_thread_send_attachments", WorkAction.Other, "Send|Sending|Sent|attachments|发送附件")
    tool("send_to_user", WorkAction.Other, "Send|Sending|Sent|a message|发送消息")
    tool("orchestrator_capabilities", WorkAction.Other, "Check|Checking|Checked|available models and providers|查询可用模型与供应商")
    tool("delegate_task", WorkAction.Other, "Delegate|Delegating|Delegated|a task|委派子任务")
    tool("task_status", WorkAction.Other, "Check|Checking|Checked|task status|查询子任务状态")
    tool("task_cancel", WorkAction.Other, "Cancel|Cancelling|Cancelled|a task|取消子任务")
    tool("create_threads", WorkAction.Other, "Create|Creating|Created|T3 threads|创建对话")
    tool("t3_thread_start", WorkAction.Other, "Start|Starting|Started|a T3 thread|启动对话")
    tool("t3_thread_list", WorkAction.Other, "List|Listing|Listed|threads|列出对话")
    tool("t3_thread_read", WorkAction.Other, "Read|Reading|Read|a thread|读取对话")
    tool("t3_thread_launch", WorkAction.Other, "Launch|Launching|Launched|a thread|新建对话")
    tool("t3_thread_send", WorkAction.Other, "Send|Sending|Sent|a thread message|向对话发送消息")
    tool("t3_thread_wait", WorkAction.Other, "Wait for|Waiting for|Waited for|a thread|等待对话完成")
    tool("t3_thread_interrupt", WorkAction.Other, "Interrupt|Interrupting|Interrupted|a thread|中断对话")
    tool("t3_thread_configuration", WorkAction.Other, "Read|Reading|Read|thread configuration|读取对话配置")
    tool("t3_thread_configure", WorkAction.Other, "Use|Using|Used|thread model settings|配置对话模型")
    tool("t3_thread_transfer", WorkAction.Other, "Use|Using|Used|thread transfers|处理对话迁移")
    tool("t3_thread_fork", WorkAction.Other, "Fork|Forking|Forked|this thread|分叉当前对话")
    tool("t3_thread_merge_back", WorkAction.Other, "Merge|Merging|Merged|thread context|合并对话上下文")
    tool("t3_thread_transfers", WorkAction.Other, "Read|Reading|Read|thread transfers|查看对话迁移状态")
    tool("t3_thread_search", WorkAction.CodeSearch, "Search|Searching|Searched|threads|搜索对话")
    tool("t3_thread_organize", WorkAction.Other, "Organize|Organizing|Organized|a thread|整理对话")
    tool("t3_thread_update", WorkAction.Other, "Update|Updating|Updated|thread metadata|更新对话元数据")
    tool("t3_thread_handoff", WorkAction.Other, "Hand off|Handing off|Handed off|a thread|迁移对话")
    tool("t3_worktree_handoff", WorkAction.Other, "Hand off|Handing off|Handed off|thread to a git worktree|迁移对话到工作树")
    tool("t3_worktree_status", WorkAction.Other, "Get|Getting|Got|thread worktree status|获取工作树状态")
    tool("t3_worktree_list", WorkAction.Other, "List|Listing|Listed|workspace branches|列出工作区分支")
    tool("t3_workflow", WorkAction.Other, "Use|Using|Used|workflow runs|执行工作流")
    tool("t3_workflow_stop", WorkAction.Other, "Stop|Stopping|Stopped|a workflow|停止工作流")
    tool("t3_background_wait", WorkAction.Other, "Update|Updating|Updated|background waits|更新后台等待")
    tool("t3_submit_output", WorkAction.Other, "Submit|Submitting|Submitted|the result|提交输出结果")
    tool("t3_queue", WorkAction.Other, "Manage|Managing|Managed|queued messages|管理排队消息")
    tool("t3_queue_list", WorkAction.Other, "List|Listing|Listed|queued messages|列出排队消息")
    tool("t3_queue_read", WorkAction.Other, "Read|Reading|Read|a queued message|读取排队消息")
    tool("t3_queue_edit", WorkAction.Other, "Edit|Editing|Edited|a queued message|编辑排队消息")
    tool("t3_queue_cancel", WorkAction.Other, "Cancel|Cancelling|Cancelled|a queued run|取消排队任务")
    tool("t3_queue_reorder", WorkAction.Other, "Reorder|Reordering|Reordered|a queued run|调整排队顺序")
    tool("t3_queue_promote_to_steer", WorkAction.Other, "Steer with|Steering with|Steered with|a queued message|将排队消息设为插话")
    tool("t3_pending_request", WorkAction.Other, "Handle|Handling|Handled|pending questions|处理待回答问题")
    tool("t3_pending_request_list", WorkAction.Other, "List|Listing|Listed|pending questions|列出待回答问题")
    tool("t3_pending_request_read", WorkAction.Other, "Read|Reading|Read|pending questions|读取待回答问题")
    tool("t3_pending_request_respond", WorkAction.Other, "Answer|Answering|Answered|pending questions|回答待处理问题")
    tool("schedule_task", WorkAction.Other, "Schedule|Scheduling|Scheduled|a task|创建定时任务")
    tool("list_scheduled_tasks", WorkAction.Other, "List|Listing|Listed|scheduled tasks|列出定时任务")
    tool("update_scheduled_task", WorkAction.Other, "Update|Updating|Updated|a scheduled task|更新定时任务")
    tool("delete_scheduled_task", WorkAction.Other, "Delete|Deleting|Deleted|a scheduled task|删除定时任务")
    tool("run_scheduled_task_now", WorkAction.Other, "Run|Running|Requested a run of|a scheduled task|触发定时任务")
    tool("link_pull_request", WorkAction.Other, "Link|Linking|Linked|a pull request|关联 PR")
    tool("link_pull_requests", WorkAction.Other, "Link|Linking|Linked|pull requests|关联 PR")
    tool("unlink_pull_request", WorkAction.Other, "Unlink|Unlinking|Unlinked|a pull request|取消关联 PR")
    tool("unlink_pull_requests", WorkAction.Other, "Unlink|Unlinking|Unlinked|pull requests by state|按状态取消关联 PR")
    tool("list_thread_pull_requests", WorkAction.Other, "Check|Checking|Checked|linked pull requests|查看关联 PR")
    tool("watch_pull_request", WorkAction.Other, "Watch|Watching|Watched|a pull request|关注 PR")
    tool("unwatch_pull_request", WorkAction.Other, "Stop watching|Unwatching|Stopped watching|a pull request|取消关注 PR")
    tool("write_pull_request_guides", WorkAction.Other, "Write|Writing|Started writing|review guides|编写评审指南")
    tool("read_pull_request_guide", WorkAction.Other, "Read|Reading|Read|a review guide|读取评审指南")
    tool("pull_request_read", WorkAction.Other, "Read|Reading|Read|a pull request|读取 PR 详情")
    tool("pull_request_list", WorkAction.Other, "List|Listing|Listed|pull requests|列出 PR")
    tool("pull_request_create", WorkAction.Other, "Open|Opening|Opened|a pull request|创建 PR")
    tool("pull_request_update", WorkAction.Other, "Update|Updating|Updated|a pull request|更新 PR")
    tool("pull_request_respond", WorkAction.Other, "Respond|Responding|Responded|on a pull request|回复 PR")
    tool("pull_request_review", WorkAction.Other, "Review|Reviewing|Reviewed|a pull request|评审 PR")
    tool("pull_request_merge", WorkAction.Other, "Merge|Merging|Merged|a pull request|合并 PR")
    tool("list_issues", WorkAction.Other, "List|Listing|Listed|issues|列出 Issue")
    tool("read_issue", WorkAction.Other, "Read|Reading|Read|an issue|读取 Issue")
    tool("create_issue", WorkAction.Other, "File|Filing|Filed|an issue|提交 Issue")
    tool("comment_on_issue", WorkAction.Other, "Comment on|Commenting on|Commented on|an issue|评论 Issue")
    tool("set_issue_state", WorkAction.Other, "Change|Changing|Changed|an issue's state|修改 Issue 状态")
    tool("link_issue", WorkAction.Other, "Link|Linking|Linked|an issue|关联 Issue")
    tool("unlink_issue", WorkAction.Other, "Unlink|Unlinking|Unlinked|an issue|取消关联 Issue")
    tool("list_thread_issues", WorkAction.Other, "Check|Checking|Checked|linked issues|查看关联 Issue")
    tool("ci_logs", WorkAction.Command, "Read|Reading|Read|CI logs|查看 CI 日志")
    tool("ci_rerun", WorkAction.Command, "Rerun|Rerunning|Reran|CI checks|重跑 CI 检查")
}

private val t3ServerAliases = setOf("t3-code", "t3_code", "t3code", "t3-code-direct", "t3_code_direct")
private val mcpToolName = Regex("""^mcp__(.+?)__(.+)$""", RegexOption.IGNORE_CASE)
private val toolNameSeparators = Regex("""[\s-]+""")
private val compactToolLabelSuffix = Regex("""\s+(?:complete|completed)\s*$""", RegexOption.IGNORE_CASE)
private val namespacedToolName = Regex("""^(?:t3[-_]code[-_]direct|t3-code|t3_code|t3code)(?:[.:/]|\s*·\s*)(.+)$""", RegexOption.IGNORE_CASE)
private val toolActionRegex = Regex(""""action"\s*:\s*"([a-zA-Z0-9_-]+)"""")

private fun resolveT3ActionToolName(name: String, action: String): String? = when (name) {
    "preview_act" -> "preview_$action"
    "t3_queue", "t3_pending_request" -> "${name}_$action"
    "t3_thread_transfer" -> when (action) {
        "fork" -> "t3_thread_fork"
        "merge_back" -> "t3_thread_merge_back"
        "status" -> "t3_thread_transfers"
        else -> "${name}_$action"
    }
    else -> null
}

private val ToolActivity.t3ToolName: String? get() =
    ToolFieldExtractCache.getOrCompute(this).t3ToolName

private fun computeT3ToolName(activity: ToolActivity): String? = with(activity) {
    if (kind != "dynamic_tool" && kind != "mcp_tool_call" && kind != "tool") return@with null
    val label = normalizeCompactToolLabel(title)
    val name = mcpToolName.find(label)?.let { match -> match.groupValues[2].takeIf { match.groupValues[1].lowercase() in t3ServerAliases } }
        ?: namespacedToolName.find(label)?.groupValues?.get(1)
        ?: label.lowercase().replace(toolNameSeparators, "_")
    val action = input?.let { toolActionRegex.find(it)?.groupValues?.get(1) }
    val resolvedName = action?.let { resolveT3ActionToolName(name, it) }?.takeIf { it in t3Tools } ?: name
    // T3: a `schedule_task` call that names a task updates it.
    val effectiveName = if (resolvedName == "schedule_task" && namesScheduledTask(input)) "update_scheduled_task" else resolvedName
    return effectiveName.takeIf { it in t3Tools }
}

private fun namesScheduledTask(input: String?): Boolean {
    val fields = input?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } as? JsonObject ?: return false
    val id = fields["scheduledTaskId"] ?: (fields["args"] as? JsonObject)?.get("scheduledTaskId")
    return id != null && id !is JsonNull
}

/** T3 `parseT3McpToolName` on the title (Trefoil keeps the raw tool name there when the item has no title). */
private val ToolActivity.t3Tool: T3Tool? get() = t3ToolName?.let { t3Tools[it] }

/** T3 `resolveT3McpToolPresentation` display name for a status; unknown statuses read as settled. */
private fun t3ToolDisplayName(activity: ToolActivity, status: Lifecycle): String? {
    val tool = activity.t3Tool ?: return null
    val verb = when (status) {
        Lifecycle.InProgress -> tool.running
        Lifecycle.Completed, Lifecycle.Unknown -> tool.completed
        Lifecycle.Failed -> "Failed to ${tool.verb.lowercase()}"
        Lifecycle.Declined -> "Declined to ${tool.verb.lowercase()}"
        Lifecycle.Stopped -> "Stopped ${tool.running.lowercase()}"
    }
    val zhRunning = if (tool.zhAction.startsWith("在")) "正在${tool.zhAction.removePrefix("在")}" else "正在${tool.zhAction}"
    val zhLabel = when (status) {
        Lifecycle.InProgress -> zhRunning
        Lifecycle.Completed, Lifecycle.Unknown -> "已${tool.zhAction}"
        Lifecycle.Failed -> "${tool.zhAction}失败"
        Lifecycle.Declined -> "已拒绝${tool.zhAction}"
        Lifecycle.Stopped -> "已停止${tool.zhAction}"
    }
    return l10n("$verb ${tool.detail}", zhLabel)
}

private val readTitle = Regex("""^(?:read|read_file|read file)$""", RegexOption.IGNORE_CASE)
private val editToolTitle = Regex("""^(?:edit|edit_file|multi_edit|multiedit|write|write_file|create_file|apply_patch|replace_file_content|multi_replace_file_content)$""", RegexOption.IGNORE_CASE)
private val searchToolTitle = Regex("""^(?:grep|glob|ls|search|search_files|find)$""", RegexOption.IGNORE_CASE)
private val grepWord = Regex("""\bgrep\b""", RegexOption.IGNORE_CASE)

/** Port of T3 `toolGroupAction` for the item types Trefoil receives (no T3 `requestKind`/`toolData` on the client model). */
private val ToolActivity.workAction: WorkAction get() {
    t3Tool?.let { return it.action }
    return when (kind) {
        "command_execution" -> when (derivedCommandLabel?.action) {
            CommandAction.Read -> WorkAction.Read
            CommandAction.Search -> WorkAction.CodeSearch
            else -> WorkAction.Command
        }
        "file_change" -> WorkAction.Edit
        "file_read", "read" -> WorkAction.Read
        "file_search" -> WorkAction.CodeSearch
        "web_search" -> if (grepWord.containsMatchIn(title)) WorkAction.CodeSearch else WorkAction.WebSearch
        else -> when {
            editToolTitle.matches(title.trim()) -> WorkAction.Edit
            readTitle.matches(title.trim()) || title.startsWith("Read ") || images.any { it.path != null } -> WorkAction.Read
            searchToolTitle.matches(title.trim()) || title.startsWith("Searched ") -> WorkAction.CodeSearch
            else -> WorkAction.Other
        }
    }
}

private fun enActionLabel(action: WorkAction, entries: List<ToolActivity>): String {
    fun count(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"
    return when (action) {
        WorkAction.Read -> "Read ${count(entries.size, "file", "files")}"
        WorkAction.Edit -> {
            // T3 counts distinct changed files; edits without a file name count once each.
            val named = entries.mapNotNull { it.editPath }
            "Changed ${count(named.toSet().size + entries.size - named.size, "file", "files")}"
        }
        WorkAction.Command -> "Ran ${count(entries.size, "command", "commands")}"
        WorkAction.CodeSearch -> "Searched code ${count(entries.size, "time", "times")}"
        WorkAction.WebSearch -> "Searched the web ${count(entries.size, "time", "times")}"
        WorkAction.Other -> "Used ${count(entries.size, "tool", "tools")}"
        WorkAction.HtmlPreview, WorkAction.HtmlRender, WorkAction.Browser, WorkAction.Device -> {
            // T3 summarizeT3ToolCalls: count completed calls, or "Tried to …" every call when none completed.
            val completed = entries.filter { it.lifecycle == Lifecycle.Completed }
            val selected = completed.ifEmpty { entries }
            val (past, infinitive, objectText) = when (action) {
                WorkAction.HtmlPreview -> Triple("Previewed", "preview", count(selected.size, "HTML page", "HTML pages"))
                WorkAction.HtmlRender -> Triple("Rendered", "render", count(selected.size, "HTML page", "HTML pages"))
                WorkAction.Browser -> Triple("Used", "use", "browser ${count(selected.size, "time", "times")}")
                else -> Triple("Used", "use", "device controls ${count(selected.size, "time", "times")}")
            }
            "${if (completed.isNotEmpty()) past else "Tried to $infinitive"} $objectText"
        }
    }
}

private fun zhActionLabel(action: WorkAction, entries: List<ToolActivity>): String = when (action) {
    WorkAction.Read -> "读取了 ${entries.size} 个文件"
    WorkAction.Edit -> {
        val named = entries.mapNotNull { it.editPath }
        "修改了 ${named.toSet().size + entries.size - named.size} 个文件"
    }
    WorkAction.Command -> "执行了 ${entries.size} 条命令"
    WorkAction.CodeSearch -> "搜索代码 ${entries.size} 次"
    WorkAction.WebSearch -> "网页搜索 ${entries.size} 次"
    WorkAction.Other -> "使用了 ${entries.size} 个工具"
    WorkAction.HtmlPreview, WorkAction.HtmlRender, WorkAction.Browser, WorkAction.Device -> {
        val completed = entries.filter { it.lifecycle == Lifecycle.Completed }
        val n = completed.ifEmpty { entries }.size
        val done = completed.isNotEmpty()
        when (action) {
            WorkAction.HtmlPreview -> if (done) "预览了 $n 个 HTML 页面" else "尝试预览 $n 个 HTML 页面"
            WorkAction.HtmlRender -> if (done) "渲染了 $n 个 HTML 页面" else "尝试渲染 $n 个 HTML 页面"
            WorkAction.Browser -> if (done) "使用了浏览器 $n 次" else "尝试使用浏览器 $n 次"
            else -> if (done) "使用了设备控制 $n 次" else "尝试使用设备控制 $n 次"
        }
    }
}

/** A title the server or provider supplied, not Trefoil's `kind.replace('_', ' ')` fallback. */
private val ToolActivity.meaningfulTitle: String? get() =
    title.trim().takeIf { it.isNotEmpty() && it.replace(' ', '_') != kind }

private fun searchLabel(activity: ToolActivity): String? {
    activity.meaningfulTitle?.takeIf { !searchToolTitle.matches(it) }?.let { return boundedLabel(it) }
    val query = activity.input?.let { input -> jsonStrings(input, listOf("pattern", "query", "glob")) ?: input.trim().takeIf { it.isNotEmpty() && !it.startsWith("{") } }
    return query?.let { boundedLabel(l10n("Searched $it", "已搜索 $it")) }
}

/** Read target: the server's `Read <path>` title, a `file_path`/`path` input field, or the viewed image path. */
private val ToolActivity.readPath: String? get() =
    ToolFieldExtractCache.getOrCompute(this).readPath

private fun computeReadPath(activity: ToolActivity): String? = with(activity) {
    title.takeIf { it.startsWith("Read ") }?.removePrefix("Read ")?.trim()?.takeIf { it.isNotEmpty() }
        ?: input?.let { jsonStrings(it, listOf("file_path", "path", "filePath")) }
        ?: images.firstNotNullOfOrNull { it.path }
}

/** Edit target: explicit `fileName`, or path extracted from JSON tool input. */
internal val ToolActivity.editPath: String? get() =
    ToolFieldExtractCache.getOrCompute(this).editPath

private fun computeEditPath(activity: ToolActivity): String? = with(activity) {
    fileName?.takeIf { it.isNotBlank() }
        ?: input?.let { jsonStrings(it, listOf("Path", "file_path", "path", "filePath", "target_file", "targetFile")) }
}

/** First string under one of [keys] in a JSON object, or the first string of a JSON array (web search patterns). */
private fun jsonStrings(text: String, keys: List<String>): String? {
    val element = text.trim().takeIf { it.startsWith("{") || it.startsWith("[") }?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } ?: return null
    return when (element) {
        is JsonObject -> keys.firstNotNullOfOrNull { key -> (element[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf(String::isNotEmpty) }
        is JsonArray -> element.firstNotNullOfOrNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim()?.takeIf(String::isNotEmpty) }
        else -> null
    }
}

private fun normalizeCompactToolLabel(value: String): String = value.replace(compactToolLabelSuffix, "").trim()

// endregion

// region Failure heuristics

private const val maxScannedOutput = 32_768

private val failureHint = Regex("""enoent|no such|no files found|not found|commandnotfound|not recognized|cannot (?:find path|be found)|exit""", RegexOption.IGNORE_CASE)
private val failurePhrase = Regex("""file not found|no files found|enoent|no such file|commandnotfoundexception|command not found|is not recognized as the name of a cmdlet|a parameter cannot be found that matches parameter name""", RegexOption.IGNORE_CASE)
private val cannotFindPath = Regex("""cannot find path""", RegexOption.IGNORE_CASE)
private val doesNotExist = Regex("""because it does not exist""", RegexOption.IGNORE_CASE)
private val isNotRecognized = Regex("""is not recognized""", RegexOption.IGNORE_CASE)
private val theTerm = Regex("""the term '""", RegexOption.IGNORE_CASE)
private val exitedWithCode = Regex("""exit(?:ed)? with exit code\s+[1-9]\d*""", RegexOption.IGNORE_CASE)
private val exitCodeText = Regex("""exit code\s*[:\s]\s*[1-9]\d*\b""", RegexOption.IGNORE_CASE)

/** Port of T3 shared/toolOutput `toolOutputIndicatesFailure`: providers sometimes report completion for failed output. */
internal fun toolOutputIndicatesFailure(text: String): Boolean =
    toolTextIndicatesEditFailure(text) ||
        (failureHint.containsMatchIn(text) && (failurePhrase.containsMatchIn(text) ||
            (cannotFindPath.containsMatchIn(text) && doesNotExist.containsMatchIn(text)) ||
            (isNotRecognized.containsMatchIn(text) && theTerm.containsMatchIn(text)) ||
            exitedWithCode.containsMatchIn(text) || exitCodeText.containsMatchIn(text)))

private val errorTag = Regex("""(?:Error|Failure)$""")

/** Port of T3 `t3ToolResultIndicatesFailure`: MCP errors can be returned as data even when the call completed. */
private fun t3ResultIndicatesFailure(output: String?): Boolean {
    if (output == null) return false
    // An oversized result is not parsed. Only its two edges are checked, for a failure flag that provably belongs to the
    // result envelope: the first key of the opening object, or a key closed by the final brace. Flags nested in payload data
    // (a successful result carrying somebody's `_tag: "SyntaxError"`) are ignored, as the structured parser ignores them.
    if (output.length > maxScannedOutput) return t3FailureHead.containsMatchIn(output.take(t3EnvelopeEdge)) || t3FailureTail.containsMatchIn(output.takeLast(t3EnvelopeEdge))
    return output.trim().takeIf { it.isNotEmpty() }?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }?.let { t3ResultFailed(it, 1) } == true
}

private const val t3EnvelopeEdge = 512
/** A failure flag in raw (possibly string-escaped) JSON text: `"isError":true`, `\"is_error\":true` or an `…Error`/`…Failure` `_tag`. */
private const val t3FailureFlag = """(?:\\*"(?:isError|is_error)\\*"\s*:\s*true\b|\\*"_tag\\*"\s*:\s*\\*"[A-Za-z]*(?:Error|Failure)\\*")"""
/** The flag as the first key of the envelope, which may be JSON embedded in a text content block (`[{"type":"text","text":"{…`). */
private val t3FailureHead = Regex("""^\s*(?:\[\s*\{\s*"type"\s*:\s*"text"\s*,\s*"text"\s*:\s*")?\s*\{\s*""" + t3FailureFlag)
/** The flag as the last key of the envelope: closed by the final brace, or by the embedded envelope's brace before `"}]`. */
private val t3FailureTail = Regex(t3FailureFlag + """\s*\}\s*(?:"\s*\}\s*\])?\s*$""")

private fun t3ResultFailed(value: JsonElement?, depth: Int): Boolean {
    if (value == null || depth > 4) return false
    return when (value) {
        is JsonPrimitive -> value.isString && runCatching { Json.parseToJsonElement(value.content) }.getOrNull()?.let { t3ResultFailed(it, depth + 1) } == true
        is JsonArray -> value.any { block ->
            val record = block as? JsonObject
            val text = record?.get("text") ?: (record?.get("content") as? JsonObject)?.get("text")
            t3ResultFailed((text as? JsonObject)?.get("text") ?: text, depth + 1)
        }
        is JsonObject -> (value["isError"] as? JsonPrimitive)?.booleanOrNull == true ||
            (value["is_error"] as? JsonPrimitive)?.booleanOrNull == true ||
            (value["_tag"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.let { errorTag.containsMatchIn(it) } == true ||
            (value["error"] != null && value["error"] !is JsonNull) ||
            t3ResultFailed(value["structuredContent"] ?: value["content"], depth + 1)
    }
}

// endregion

// region Thought preview

private const val maxThoughtSource = 4_000
private val thoughtHeading = Regex("""^\s*\*\*([^*\r\n]+)\*\*[ \t]*\r?(?:\n|\z)""")
private val markdownLink = Regex("""!?\[([^\]]*)\]\([^)]*\)""")
private val markdownListMarker = Regex("""^[ \t]*(?:#{1,6}|[-*+]|\d+\.)[ \t]+""", RegexOption.MULTILINE)
private val markdownCodeBoldStrike = Regex("""`+|\*\*|~~""")
private val markdownEmphasis = Regex("""(^|[^\w*])[*_]([^*_\n]+)[*_](?![\w*])""")
private val whitespace = Regex("""\s+""")
private val sentenceEnd = Regex("""[.?!]["'”’)]?(?=\s)""")

// endregion

// region Shell parsing

private val shellPrograms = setOf("bash", "sh", "zsh", "dash", "ksh", "fish")
private val commandPrefixes = setOf("sudo", "env", "time", "exec", "command", "nohup", "nice", "builtin", "xargs",
    "stdbuf", "setsid", "caffeinate", "ionice")
/** T3 `OPTION_WRAPPERS`: the options of a prefix that take the next word as their value. */
private val prefixValueOptions = mapOf(
    "nice" to Regex("""-n|--adjustment"""), "stdbuf" to Regex("""-[ioe]|--(?:input|output|error)"""),
    "caffeinate" to Regex("""-[dimsu]*[tw]"""), "ionice" to Regex("""-t?[cn]|--class(?:data)?"""),
)
private val navigationCommands = setOf("cd", "pushd", "popd", "export", "set", "unset", "source", ".", "true", ":", "wait")
private val envAssignment = Regex("""^[A-Za-z_][A-Za-z0-9_]*=.*""")
private val controlCharacters = Regex("""[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]""")

/** T3 `withoutShellWrapper`: `/bin/zsh -lc "script"` → `script` when the script is the only remaining argument. */
internal fun withoutShellWrapper(command: String): String {
    val trimmed = command.trim()
    if (shellSegments(trimmed)?.size != 1) return trimmed
    val tokens = shellTokens(trimmed) ?: return trimmed
    val program = tokens.firstOrNull()?.split('/', '\\')?.last()?.removeSuffix(".exe") ?: return trimmed
    if (program !in shellPrograms) return trimmed
    var index = 1
    while (index < tokens.size && tokens[index].startsWith("-") && tokens[index] != "--") {
        if (!tokens[index].startsWith("--") && 'c' in tokens[index]) return if (index + 1 == tokens.lastIndex) tokens[index + 1].trim().ifEmpty { trimmed } else trimmed
        index++
    }
    return trimmed
}

/** Splits on unquoted `&&`, `||`, `;`, `|`, `&` and newlines; null when quotes do not balance. */
private fun shellSegments(command: String): List<String>? {
    val segments = mutableListOf<String>()
    val current = StringBuilder()
    var quote: Char? = null
    var index = 0
    while (index < command.length) {
        val char = command[index]
        when {
            quote != null -> { current.append(char); if (char == '\\' && quote == '"' && index + 1 < command.length) current.append(command[++index]) else if (char == quote) quote = null }
            char == '\\' && index + 1 < command.length -> { current.append(char).append(command[++index]) }
            char == '\'' || char == '"' -> { quote = char; current.append(char) }
            char == ';' || char == '\n' || char == '|' || char == '&' -> {
                if (index + 1 < command.length && command[index + 1] == char && char != ';' && char != '\n') index++
                current.toString().trim().takeIf { it.isNotEmpty() }?.let(segments::add)
                current.clear()
            }
            else -> current.append(char)
        }
        index++
    }
    if (quote != null) return null
    current.toString().trim().takeIf { it.isNotEmpty() }?.let(segments::add)
    return segments
}

/** Whitespace tokens with quotes removed; null when quotes do not balance. */
private fun shellTokens(segment: String): List<String>? {
    val tokens = mutableListOf<String>()
    val current = StringBuilder()
    var quote: Char? = null
    var started = false
    var index = 0
    while (index < segment.length) {
        val char = segment[index]
        when {
            quote == '\'' -> if (char == '\'') quote = null else current.append(char)
            quote == '"' -> when {
                char == '"' -> quote = null
                char == '\\' && index + 1 < segment.length && segment[index + 1] in "\"\\$`" -> current.append(segment[++index])
                else -> current.append(char)
            }
            char == '\'' || char == '"' -> { quote = char; started = true }
            char == '\\' && index + 1 < segment.length -> { current.append(segment[++index]); started = true }
            char.isWhitespace() -> { if (started) { tokens += current.toString(); current.clear(); started = false } }
            else -> { current.append(char); started = true }
        }
        index++
    }
    if (quote != null) return null
    if (started) tokens += current.toString()
    return tokens
}

// endregion
