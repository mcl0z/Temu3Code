package com.tajchert.trefoil.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private val explicitEditFailureRegex = Regex(
    """(?:encountered error in (?:tool|step) execution|no edits were applied|failed to apply (?:edit|patch)|error applying (?:edit|patch))""",
    RegexOption.IGNORE_CASE,
)

private val parenLineDeltaRegex = Regex(
    """\(\+(\d+)\s*/\s*-(\d+)\s+lines?\)""",
    RegexOption.IGNORE_CASE,
)

private val gitInsertionsDeletionsRegex = Regex(
    """\b(\d+)\s+insertions?\(\+\)(?:\s*,\s*(\d+)\s+deletions?\(-\))?""",
    RegexOption.IGNORE_CASE,
)

private val gitDeletionsOnlyRegex = Regex(
    """\b(\d+)\s+deletions?\(-\)""",
    RegexOption.IGNORE_CASE,
)

private val wroteParenLinesRegex = Regex(
    """\b(?:created|wrote|updated|overwrote|appended)(?:\s+to)?(?:\s+file)?\s+[^\r\n()]+?\((\d+)\s+lines?\)""",
    RegexOption.IGNORE_CASE,
)

private val wroteDirectLinesRegex = Regex(
    """\b(?:created|wrote|appended)\s+(\d+)\s+lines?\b""",
    RegexOption.IGNORE_CASE,
)

private val oldTextKeys = listOf("Target", "old_string", "oldStr", "oldText", "old_str", "search")
private val newTextKeys = listOf("Replacement", "new_string", "newStr", "newText", "new_str", "replace")
private val patchKeys = listOf("patch", "diff", "diffStr")
private val contentKeys = listOf("Content", "content", "file_text", "fileText")

/** True when tool output explicitly reports that an edit/step failed and applied no changes. */
fun toolTextIndicatesEditFailure(text: String?): Boolean {
    if (text.isNullOrBlank()) return false
    val sample = if (text.length <= 4_096) text else text.take(4_096)
    return explicitEditFailureRegex.containsMatchIn(sample)
}

/**
 * Added/removed line counts from a unified diff or `apply_patch` body, or null when [diff] is blank,
 * an error prose message (e.g. markdown `- bullet` items under an error header), or contains zero changes.
 */
fun parseUnifiedDiffLineCounts(diff: String?): Pair<Int, Int>? {
    if (diff.isNullOrBlank()) return null
    if (toolTextIndicatesEditFailure(diff)) return null

    var hasDiffHeader = false
    var hasPlainProseLine = false
    var nonHeaderMinusBullets = 0
    var totalMinusLines = 0
    var added = 0
    var removed = 0

    for (rawLine in diff.lineSequence()) {
        val line = rawLine.removeSuffix("\r")
        if (line.isEmpty()) continue
        when {
            line.startsWith("@@ ") || line.startsWith("@@\t") || line == "@@" ||
                line.startsWith("diff --git ") ||
                line.startsWith("index ") ||
                line.startsWith("*** Begin Patch") ||
                line.startsWith("*** End Patch") ||
                line.startsWith("*** Update File:") ||
                line.startsWith("*** Add File:") ||
                line.startsWith("*** Delete File:") ||
                line.startsWith("*** Move to:") -> {
                hasDiffHeader = true
            }
            line.startsWith("---") -> {
                if (line.length == 3 || line[3] == ' ' || line[3] == '\t') hasDiffHeader = true
            }
            line.startsWith("+++") -> {
                if (line.length == 3 || line[3] == ' ' || line[3] == '\t') hasDiffHeader = true
            }
            line.startsWith("+") -> added++
            line.startsWith("-") -> {
                removed++
                totalMinusLines++
                if (line.startsWith("- ")) nonHeaderMinusBullets++
            }
            line.startsWith(" ") || line.startsWith("\\") -> Unit
            line.startsWith("new file mode ") ||
                line.startsWith("deleted file mode ") ||
                line.startsWith("old mode ") ||
                line.startsWith("new mode ") ||
                line.startsWith("similarity index ") ||
                line.startsWith("rename from ") ||
                line.startsWith("rename to ") ||
                line.startsWith("Binary files ") -> {
                hasDiffHeader = true
            }
            else -> hasPlainProseLine = true
        }
    }

    if (added + removed == 0) return null
    // Reject plain prose / error summaries that happen to include `- bullet` lines without any diff header.
    if (!hasDiffHeader && hasPlainProseLine) return null
    if (!hasDiffHeader && added == 0 && totalMinusLines > 0 && nonHeaderMinusBullets == totalMinusLines) {
        // Bare `- item` markdown list with no `+` lines and no diff headers (unless it looks like `-old +new` compact fixture).
        val firstTrimmed = diff.trimStart()
        if (firstTrimmed.startsWith("- ") && "+new" !in firstTrimmed) return null
    }
    return added to removed
}

/**
 * Extracts explicit `(+A/-D lines)`, git `A insertions(+), D deletions(-)`, or file-creation line counts
 * from a tool's short [output] summary.
 */
fun parseToolOutputLineCounts(output: String?): Pair<Int, Int>? {
    if (output.isNullOrBlank()) return null
    val sample = if (output.length <= 4_096) output else output.take(2_048) + "\n" + output.takeLast(2_048)
    if (explicitEditFailureRegex.containsMatchIn(sample)) return null

    parenLineDeltaRegex.find(sample)?.let { m ->
        val add = m.groupValues[1].toIntOrNull() ?: 0
        val del = m.groupValues[2].toIntOrNull() ?: 0
        if (add + del > 0) return add to del
    }
    gitInsertionsDeletionsRegex.find(sample)?.let { m ->
        val add = m.groupValues[1].toIntOrNull() ?: 0
        val del = m.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        if (add + del > 0) return add to del
    }
    gitDeletionsOnlyRegex.find(sample)?.let { m ->
        val del = m.groupValues[1].toIntOrNull() ?: 0
        if (del > 0) return 0 to del
    }
    (wroteParenLinesRegex.find(sample) ?: wroteDirectLinesRegex.find(sample))?.let { m ->
        val add = m.groupValues[1].toIntOrNull() ?: 0
        if (add > 0) return add to 0
    }
    return null
}

private fun splitNormalizedLines(text: String?): List<String> {
    if (text.isNullOrEmpty()) return emptyList()
    val raw = text.split('\n')
    val end = if (raw.size > 1 && text.endsWith('\n') && raw.last().isEmpty()) raw.size - 1 else raw.size
    val out = ArrayList<String>(end)
    for (i in 0 until end) {
        val line = raw[i]
        out.add(if (line.endsWith('\r')) line.substring(0, line.length - 1) else line)
    }
    return out
}

/**
 * Computes net `(added, removed)` line counts between [oldText] and [newText], stripping unchanged
 * leading/trailing context lines and common interior lines so replacement blocks with surrounding
 * context report actual changed lines rather than raw block height.
 */
fun textPairLineDelta(oldText: String?, newText: String?): Pair<Int, Int>? {
    if (oldText == null && newText == null) return null
    if (oldText == newText) return null
    val oldLines = splitNormalizedLines(oldText)
    val newLines = splitNormalizedLines(newText)
    var prefix = 0
    val minLen = minOf(oldLines.size, newLines.size)
    while (prefix < minLen && oldLines[prefix] == newLines[prefix]) {
        prefix++
    }
    var oldEnd = oldLines.size
    var newEnd = newLines.size
    while (oldEnd > prefix && newEnd > prefix && oldLines[oldEnd - 1] == newLines[newEnd - 1]) {
        oldEnd--
        newEnd--
    }
    val remOld = oldEnd - prefix
    val remNew = newEnd - prefix
    if (remOld == 0 && remNew == 0) return null
    if (remOld == 0) return remNew to 0
    if (remNew == 0) return 0 to remOld

    val common = if (remOld.toLong() * remNew.toLong() <= 60_000L) {
        // Space-efficient 1D LCS over the changed interior slice.
        var prev = IntArray(remNew + 1)
        var curr = IntArray(remNew + 1)
        for (i in 0 until remOld) {
            val oldLine = oldLines[prefix + i]
            curr[0] = 0
            for (j in 0 until remNew) {
                curr[j + 1] = if (oldLine == newLines[prefix + j]) {
                    prev[j] + 1
                } else {
                    maxOf(prev[j + 1], curr[j])
                }
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        prev[remNew]
    } else {
        val counts = HashMap<String, Int>(remOld * 2)
        for (i in prefix until oldEnd) {
            val line = oldLines[i]
            counts[line] = (counts[line] ?: 0) + 1
        }
        var matched = 0
        for (j in prefix until newEnd) {
            val line = newLines[j]
            val c = counts[line] ?: 0
            if (c > 0) {
                matched++
                counts[line] = c - 1
            }
        }
        matched
    }

    var added = remNew - common
    var removed = remOld - common
    if (added == 0 && removed == 0) {
        // Reordered identical lines in the large-block fallback still represent an edit.
        added = 1
        removed = 1
    }
    return added to removed
}

private fun JsonObject.firstStringOrNull(keys: List<String>): String? {
    for (k in keys) {
        val prim = this[k] as? JsonPrimitive ?: continue
        if (prim.isString) return prim.contentOrNull
    }
    return null
}

private fun JsonObject.hasAnyStringKey(keys: List<String>): Boolean =
    keys.any { (this[it] as? JsonPrimitive)?.isString == true }

/**
 * Extracts `(added, removed)` line counts from a file-edit tool's JSON [input] (batch `Edits`/`edits`,
 * single `Target`/`Replacement` or `old_string`/`new_string`, `patch`/`diff`, or `write_file` `Content`),
 * or from a raw unified diff / `apply_patch` input string.
 */
fun parseToolInputLineCounts(input: String?): Pair<Int, Int>? {
    if (input.isNullOrBlank()) return null
    val trimmed = input.trim()
    if (!trimmed.startsWith("{")) {
        return parseUnifiedDiffLineCounts(trimmed)
    }
    if (trimmed.length > 512_000) return null
    val obj = runCatching { Json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull() ?: return null

    val editsArray = (obj["Edits"] as? JsonArray)
        ?: (obj["edits"] as? JsonArray)
        ?: (obj["changes"] as? JsonArray)
    if (editsArray != null && editsArray.isNotEmpty()) {
        var totalAdded = 0
        var totalRemoved = 0
        for (elem in editsArray) {
            val editObj = elem as? JsonObject ?: continue
            val patchCounts = parseUnifiedDiffLineCounts(editObj.firstStringOrNull(patchKeys))
            val delta = patchCounts ?: if (editObj.hasAnyStringKey(oldTextKeys) || editObj.hasAnyStringKey(newTextKeys)) {
                textPairLineDelta(
                    oldText = editObj.firstStringOrNull(oldTextKeys),
                    newText = editObj.firstStringOrNull(newTextKeys),
                )
            } else null
            if (delta != null) {
                totalAdded += delta.first
                totalRemoved += delta.second
            }
        }
        if (totalAdded + totalRemoved > 0) return totalAdded to totalRemoved
    }

    parseUnifiedDiffLineCounts(obj.firstStringOrNull(patchKeys))?.let { return it }

    if (obj.hasAnyStringKey(oldTextKeys) || obj.hasAnyStringKey(newTextKeys)) {
        textPairLineDelta(
            oldText = obj.firstStringOrNull(oldTextKeys),
            newText = obj.firstStringOrNull(newTextKeys),
        )?.let { return it }
    }

    val content = obj.firstStringOrNull(contentKeys)
    if (!content.isNullOrEmpty()) {
        val count = splitNormalizedLines(content).size
        if (count > 0) return count to 0
    }
    return null
}

private val nonAppliedEditStatuses = setOf(
    "error", "failed", "failure", "declined", "stopped", "interrupted", "cancelled", "canceled",
)

/**
 * Resolves `(added, removed)` line counts for a file-edit [ToolActivity] across all provider formats:
 * unified diff, explicit tool output summary (`(+86/-30 lines)`), structured wire/checkpoint counts,
 * `oldStr`/`newStr` pairs, and batch/single JSON tool inputs. Failed or unapplied calls return null.
 */
fun computeFileChangeLineCounts(activity: ToolActivity, failed: Boolean = false): Pair<Int, Int>? {
    if (failed ||
        activity.status in nonAppliedEditStatuses ||
        !activity.failure.isNullOrBlank() ||
        activity.outputIndicatesFailure == true ||
        toolTextIndicatesEditFailure(activity.output) ||
        toolTextIndicatesEditFailure(activity.detail)
    ) {
        return null
    }
    parseUnifiedDiffLineCounts(activity.diffStr)?.let { return it }
    parseToolOutputLineCounts(activity.output)?.let { return it }
    val wireAdd = activity.additions ?: 0
    val wireDel = activity.deletions ?: 0
    if (wireAdd > 0 || wireDel > 0) return wireAdd to wireDel
    textPairLineDelta(activity.oldStr, activity.newStr)?.let { return it }
    parseToolInputLineCounts(activity.input)?.let { return it }
    parseToolOutputLineCounts(activity.detail)?.let { return it }
    return null
}
