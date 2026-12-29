package com.tajchert.trefoil.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.ToolActivity
import com.tajchert.trefoil.ui.platform.rememberPlatformSaveMarkdown
import com.tajchert.trefoil.ui.platform.rememberPlatformShareTextWithTitle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class ExportedThreadMarkdown(
    val suggestedFileName: String,
    val content: String,
)

private val EXPORT_UNSAFE_FILENAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
private val EXPORT_WHITESPACE_RUN = Regex("""\s+""")
private val EXPORT_DASH_RUN = Regex("""-{2,}""")
private val EXPORT_TIMESTAMP_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.ROOT)

private const val MAX_EXPORT_FILENAME_BASE_UTF16 = 72
private const val MAX_EXPORT_TOOL_SUMMARY_ITEMS = 8

/**
 * Exports the currently loaded conversation turns into a clean, portable Markdown document
 * with a metadata header block, ordered user/assistant turns, fence-safe content, and concise
 * tool-activity notes.
 */
internal fun buildThreadMarkdownExport(
    state: ClientState,
    thread: ThreadSummary? = null,
    isChinese: Boolean = false,
    exportedAt: Instant = Instant.now(),
): ExportedThreadMarkdown {
    val resolvedThread = thread ?: state.threads.firstOrNull { it.id == state.selectedThreadId }
    val rawTitle = resolvedThread?.title?.trim()?.takeIf { it.isNotEmpty() }
        ?: firstMessageHeadline(state.messages)
        ?: if (isChinese) "无标题对话" else "Untitled conversation"
    val fileName = sanitizeMarkdownExportFileName(rawTitle)

    val projectTitle = resolvedThread?.projectId?.let { pid ->
        state.projects.firstOrNull { it.id == pid }?.title?.trim()?.takeIf { it.isNotEmpty() }
    }
    val branch = resolvedThread?.branch?.trim()?.takeIf { it.isNotEmpty() }
    val modelLabel = resolveExportModelLabel(resolvedThread, state)
    val exportedTime = EXPORT_TIMESTAMP_FORMAT.format(exportedAt.atZone(ZoneId.systemDefault()))

    val messages = state.messages
        .withIndex()
        .sortedWith(compareBy<IndexedValue<ConversationMessage>>({ it.value.ordinal ?: Int.MAX_VALUE }, { it.index }))
        .map { it.value }

    val activitiesByRun = state.activities
        .filter { !it.isRunning && it.kind in setOf("command_execution", "file_change", "web_search", "dynamic_tool") }
        .groupBy { it.runId?.trim().orEmpty() }
    val renderedActivityRuns = HashSet<String>()

    val sb = StringBuilder(2048)
    sb.append("# ").append(rawTitle).append("\n\n")

    val metaLines = buildList {
        if (projectTitle != null) {
            add(if (isChinese) "- **项目**：$projectTitle" else "- **Project**: $projectTitle")
        }
        if (branch != null) {
            add(if (isChinese) "- **分支**：`$branch`" else "- **Branch**: `$branch`")
        }
        if (modelLabel != null) {
            add(if (isChinese) "- **模型**：$modelLabel" else "- **Model**: $modelLabel")
        }
        add(if (isChinese) "- **导出时间**：$exportedTime" else "- **Exported**: $exportedTime")
    }
    metaLines.forEach { line ->
        sb.append("> ").append(line).append('\n')
    }
    sb.append('\n')

    var emittedTurnCount = 0
    for (message in messages) {
        val body = formatExportMessageBody(message)
        val hasAttachments = message.attachments.isNotEmpty()
        if (body.isEmpty() && !hasAttachments) continue

        if (emittedTurnCount > 0) {
            sb.append("\n---\n\n")
        }
        emittedTurnCount++

        val roleTitle = when (message.role) {
            "user" -> if (isChinese) "用户" else "User"
            "assistant" -> if (isChinese) "助手" else "Assistant"
            else -> message.role.replaceFirstChar { it.uppercase(Locale.ROOT) }.ifBlank {
                if (isChinese) "消息" else "Message"
            }
        }
        val stamp = formatMessageExportTimestamp(message.updatedAt ?: message.createdAt)
        sb.append("## ").append(roleTitle)
        if (stamp != null) {
            sb.append(" · ").append(stamp)
        }
        sb.append("\n\n")

        if (body.isNotEmpty()) {
            sb.append(closeDanglingCodeFence(body)).append('\n')
        }

        if (hasAttachments) {
            if (body.isNotEmpty()) sb.append('\n')
            val label = if (isChinese) "附件" else "Attachments"
            sb.append("> **").append(label).append("**: ")
            sb.append(message.attachments.joinToString(", ") { ref ->
                val display = ref.fileName.trim().ifEmpty { ref.path?.trim().orEmpty() }.ifEmpty { "file" }
                "`$display`"
            })
            sb.append('\n')
        }

        val runId = message.runId?.trim().orEmpty()
        if (message.role == "assistant" && runId.isNotEmpty() && renderedActivityRuns.add(runId)) {
            val runActivities = activitiesByRun[runId].orEmpty()
            appendCompactToolNotes(sb, runActivities, isChinese)
        }
    }

    if (emittedTurnCount == 0) {
        sb.append(if (isChinese) "_（暂无可导出的消息）_\n" else "_(No messages to export)_\n")
    }

    return ExportedThreadMarkdown(
        suggestedFileName = fileName,
        content = sb.toString().trimEnd() + "\n",
    )
}

/**
 * Cross-platform export trigger: prefers saving directly as a `.md` file when supported by the
 * platform (Desktop), and falls back to the platform text share sheet with suggested filename
 * (Android/iOS).
 */
@Composable
internal fun rememberThreadMarkdownExporter(
    state: ClientState,
    thread: ThreadSummary? = null,
): () -> Boolean {
    val saveMarkdown = rememberPlatformSaveMarkdown()
    val shareWithTitle = rememberPlatformShareTextWithTitle()
    val latestState = rememberLatestClientState(state)
    val latestThread = rememberUpdatedState(thread)
    val latestChinese = rememberUpdatedState(isChineseLocale())
    val latestSave = rememberUpdatedState(saveMarkdown)
    val latestShare = rememberUpdatedState(shareWithTitle)
    return remember {
        {
            val export = buildThreadMarkdownExport(
                state = latestState.value,
                thread = latestThread.value,
                isChinese = latestChinese.value,
            )
            val saver = latestSave.value
            if (saver != null) {
                saver(export.content, export.suggestedFileName)
            } else {
                latestShare.value(export.content, export.suggestedFileName)
            }
        }
    }
}

internal fun sanitizeMarkdownExportFileName(rawTitle: String?): String {
    val cleaned = rawTitle.orEmpty()
        .replace(EXPORT_UNSAFE_FILENAME_CHARS, "-")
        .replace(EXPORT_WHITESPACE_RUN, " ")
        .trim()
        .removeSuffix(".md")
        .removeSuffix(".MD")
        .replace(EXPORT_DASH_RUN, "-")
        .trim('.', '-', ' ')
        .takeSafeUtf16(MAX_EXPORT_FILENAME_BASE_UTF16)
        .trim('.', '-', ' ')
    val base = cleaned.ifBlank { "conversation" }
    return "$base.md"
}

private fun String.takeSafeUtf16(limit: Int): String {
    if (limit <= 0) return ""
    if (length <= limit) return this
    val splitsSurrogate = limit in 1 until length && this[limit - 1].isHighSurrogate() && this[limit].isLowSurrogate()
    val end = if (splitsSurrogate) limit - 1 else limit
    return substring(0, end)
}

private fun firstMessageHeadline(messages: List<ConversationMessage>): String? =
    messages.asSequence()
        .map { it.text.lineSequence().firstOrNull { line -> line.isNotBlank() }?.trim().orEmpty() }
        .firstOrNull { it.isNotEmpty() }
        ?.trimStart('#', '-', '*', '>', ' ')
        ?.takeSafeUtf16(64)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

private fun resolveExportModelLabel(thread: ThreadSummary?, state: ClientState): String? {
    if (thread != null) {
        threadShortModelLine(thread, state.models)?.let { return it }
    }
    val slug = thread?.model?.trim()?.takeIf { it.isNotEmpty() }
        ?: state.selectedModel?.model?.trim()?.takeIf { it.isNotEmpty() }
        ?: return null
    val instanceId = thread?.modelInstanceId ?: thread?.providerInstanceId ?: state.selectedModel?.instanceId
    return resolveModelDisplayLabel(slug, instanceId, state.models)
}

private fun resolveModelDisplayLabel(slug: String, instanceId: String?, models: List<ModelOption>): String {
    val exact = instanceId?.let { id -> models.firstOrNull { it.instanceId == id && it.model == slug } }
    val fallback = models.firstOrNull { it.model == slug }
    return (exact ?: fallback)?.label?.trim()?.takeIf { it.isNotEmpty() } ?: slug
}

private fun formatMessageExportTimestamp(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching {
        val instant = Instant.parse(trimmed)
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
            .format(instant.atZone(ZoneId.systemDefault()))
    }.getOrNull()
}

private fun formatExportMessageBody(message: ConversationMessage): String {
    val raw = message.text.trim()
    if (raw.isEmpty()) return ""
    if (message.role == "user" && message.workflowScript == true) {
        val fence = safeCodeFence(raw)
        return "$fence\n$raw\n$fence"
    }
    return raw
}

/** Computes a backtick fence strictly longer than any run of backticks in [content]. */
internal fun safeCodeFence(content: String): String {
    var longest = 0
    var current = 0
    for (ch in content) {
        if (ch == '`') {
            current++
            if (current > longest) longest = current
        } else {
            current = 0
        }
    }
    return "`".repeat((longest + 1).coerceAtLeast(3))
}

/** If a message contains an unclosed Markdown code fence, appends a matching closing fence. */
private fun closeDanglingCodeFence(markdown: String): String {
    var openChar: Char? = null
    var openLen = 0
    for (line in markdown.lineSequence()) {
        val trimmed = line.trimStart()
        if (openChar == null) {
            val ch = trimmed.firstOrNull()
            if (ch == '`' || ch == '~') {
                val len = trimmed.takeWhile { it == ch }.length
                if (len >= 3 && !(ch == '`' && trimmed.substring(len).contains('`'))) {
                    openChar = ch
                    openLen = len
                }
            }
        } else {
            val ch = trimmed.firstOrNull()
            if (ch == openChar) {
                val len = trimmed.takeWhile { it == openChar }.length
                if (len >= openLen && trimmed.substring(len).isBlank()) {
                    openChar = null
                    openLen = 0
                }
            }
        }
    }
    if (openChar == null) return markdown
    return buildString(markdown.length + openLen + 2) {
        append(markdown)
        if (!markdown.endsWith('\n')) append('\n')
        repeat(openLen) { append(openChar) }
    }
}

private fun appendCompactToolNotes(
    sb: StringBuilder,
    activities: List<ToolActivity>,
    isChinese: Boolean,
) {
    if (activities.isEmpty()) return
    val notes = activities.mapNotNull { formatCompactToolNote(it, isChinese) }.distinct()
    if (notes.isEmpty()) return
    val shown = notes.take(MAX_EXPORT_TOOL_SUMMARY_ITEMS)
    val omitted = notes.size - shown.size
    sb.append('\n')
    val heading = if (isChinese) "工具记录" else "Tool activity"
    sb.append("> **").append(heading).append("**\n")
    shown.forEach { note ->
        sb.append("> - ").append(note).append('\n')
    }
    if (omitted > 0) {
        val more = if (isChinese) "其余 $omitted 项已省略" else "$omitted more omitted"
        sb.append("> - _").append(more).append("_\n")
    }
}

private fun formatCompactToolNote(activity: ToolActivity, isChinese: Boolean): String? {
    val summary = when (activity.kind) {
        "command_execution" -> {
            val cmd = activity.description?.trim()?.takeIf { it.isNotEmpty() }
                ?: activity.input?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
                ?: activity.title.trim()
            if (cmd.isEmpty()) null
            else {
                val clean = cmd.replace('`', '\'').takeSafeUtf16(96)
                val prefix = if (isChinese) "命令" else "Command"
                val exit = activity.exitCode?.takeIf { it != 0 }?.let { " (exit $it)" }.orEmpty()
                "$prefix: `$clean`$exit"
            }
        }
        "file_change" -> {
            val target = activity.fileName?.trim()?.takeIf { it.isNotEmpty() } ?: activity.title.trim()
            if (target.isEmpty()) null
            else {
                val prefix = if (isChinese) "文件" else "File"
                "$prefix: `${target.replace('`', '\'').takeSafeUtf16(96)}`"
            }
        }
        else -> {
            val title = activity.description?.trim()?.takeIf { it.isNotEmpty() } ?: activity.title.trim()
            title.takeIf { it.isNotEmpty() }?.takeSafeUtf16(96)
        }
    }
    return summary
}
