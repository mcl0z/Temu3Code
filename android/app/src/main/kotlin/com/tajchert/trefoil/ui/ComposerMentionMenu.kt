/* Mention completion menu adapted from T3 Code composer-logic & ComposerCommandMenu (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.threadReferenceMarker
import com.tajchert.trefoil.core.session.ProjectEntryMatch
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

/** An active `@` mention token at the cursor in the composer text field. */
data class MentionTrigger(
    val range: IntRange,
    val query: String,
)

/**
 * Detects an `@` trigger ending at [cursor] at line start or immediately after whitespace.
 * Email addresses like `a@b.com` (where `@` is preceded by non-whitespace) are ignored.
 */
fun detectMentionTrigger(text: String, cursor: Int): MentionTrigger? {
    if (cursor !in 1..text.length) return null
    if (cursor < text.length && !text[cursor].isWhitespace()) return null
    var start = cursor
    while (start > 0 && !text[start - 1].isWhitespace()) start--
    if (start >= cursor || text[start] != '@') return null
    val query = text.substring(start + 1, cursor)
    if ('@' in query) return null
    return MentionTrigger(range = start until cursor, query = query)
}

/** Replaces the active [trigger] range with [insertion] and places the caret right after it. */
fun applyMentionSelection(
    value: TextFieldValue,
    trigger: MentionTrigger,
    insertion: String,
): TextFieldValue {
    val start = trigger.range.first.coerceIn(0, value.text.length)
    val exclusiveEnd = (trigger.range.last + 1).coerceIn(start, value.text.length)
    val effectiveEnd = if (
        insertion.endsWith(' ') &&
        exclusiveEnd < value.text.length &&
        value.text[exclusiveEnd] == ' '
    ) {
        exclusiveEnd + 1
    } else {
        exclusiveEnd
    }
    val nextText = value.text.replaceRange(start, effectiveEnd, insertion)
    val nextCursor = start + insertion.length
    return TextFieldValue(nextText, TextRange(nextCursor))
}

sealed interface MentionMenuItem {
    val id: String
    val label: String
    val description: String
    val insertion: String

    data class FileItem(val entry: ProjectEntryMatch) : MentionMenuItem {
        override val id: String get() = "file:${entry.kind}:${entry.path}"
        override val label: String
            get() {
                val normalized = entry.path.trimEnd('/', '\\')
                val sep = maxOf(normalized.lastIndexOf('/'), normalized.lastIndexOf('\\'))
                return if (sep >= 0) normalized.substring(sep + 1) else normalized
            }
        override val description: String
            get() {
                val normalized = entry.path.trimEnd('/', '\\')
                val sep = maxOf(normalized.lastIndexOf('/'), normalized.lastIndexOf('\\'))
                return if (sep > 0) normalized.substring(0, sep) else ""
            }
        override val insertion: String get() = "@${entry.path} "
    }

    data class ThreadItem(val thread: ThreadSummary) : MentionMenuItem {
        override val id: String get() = "thread:${thread.id}"
        override val label: String
            get() = thread.title.ifBlank { l10n("Untitled thread", "未命名对话") }
        override val description: String
            get() = listOfNotNull(
                thread.branch?.takeIf { it.isNotBlank() },
                thread.latestMessage.trim().takeIf { it.isNotBlank() }?.take(60),
            ).joinToString(" · ")
        override val insertion: String get() = "${threadReferenceMarker(thread.id, label)} "
    }
}

private const val MAX_THREAD_MENTION_ITEMS = 6

/**
 * Combines matching thread references and workspace file/directory entries for `@` completion.
 * Excludes [currentThreadId], archived threads, and deleted threads.
 */
fun buildMentionItems(
    query: String,
    files: List<ProjectEntryMatch>,
    threads: List<ThreadSummary>,
    currentThreadId: String?,
): List<MentionMenuItem> {
    val normalizedQuery = query.trim().lowercase()

    val eligibleThreads = threads.asSequence()
        .filter { it.id != currentThreadId && it.deletedAt == null && !it.archived && it.archivedAt == null }
        .distinctBy { it.id }
    val matchedThreads = if (normalizedQuery.isEmpty()) {
        eligibleThreads
            .sortedByDescending { it.updatedAt ?: it.latestUserMessageAt ?: it.createdAt.orEmpty() }
            .take(MAX_THREAD_MENTION_ITEMS)
            .map { MentionMenuItem.ThreadItem(it) }
            .toList()
    } else {
        eligibleThreads
            .mapNotNull { thread ->
                val titleScore = mentionScore(thread.title.lowercase(), normalizedQuery, base = 0)
                val branchScore = thread.branch?.lowercase()?.let { mentionScore(it, normalizedQuery, base = 10) }
                val messageScore = mentionScore(thread.latestMessage.lowercase(), normalizedQuery, base = 20)
                val best = listOfNotNull(titleScore, branchScore, messageScore).minOrNull()
                best?.let { thread to it }
            }
            .sortedWith(
                compareBy<Pair<ThreadSummary, Int>> { it.second }
                    .thenByDescending { it.first.updatedAt ?: it.first.latestUserMessageAt ?: "" },
            )
            .take(MAX_THREAD_MENTION_ITEMS)
            .map { MentionMenuItem.ThreadItem(it.first) }
            .toList()
    }

    val uniqueFiles = files.asSequence()
        .filter { it.path.isNotBlank() }
        .distinctBy { "${it.kind}:${it.path}" }
    val matchedFiles = if (normalizedQuery.isEmpty()) {
        uniqueFiles.map { MentionMenuItem.FileItem(it) }.toList()
    } else {
        uniqueFiles
            .mapNotNull { entry ->
                val item = MentionMenuItem.FileItem(entry)
                val nameScore = mentionScore(item.label.lowercase(), normalizedQuery, base = 0)
                val pathScore = mentionScore(entry.path.lowercase(), normalizedQuery, base = 10)
                val best = listOfNotNull(nameScore, pathScore).minOrNull()
                best?.let { item to it }
            }
            .sortedWith(compareBy<Pair<MentionMenuItem.FileItem, Int>>({ it.second }, { it.first.entry.path.length }, { it.first.entry.path }))
            .map { it.first }
            .toList()
    }

    return matchedThreads + matchedFiles
}

private fun mentionScore(value: String, query: String, base: Int): Int? {
    if (value == query) return base
    if (value.startsWith(query)) return base + 1
    val idx = value.indexOf(query)
    if (idx < 0) return null
    val atBoundary = idx > 0 && value[idx - 1] in setOf('-', '_', '/', '\\', '.', ' ')
    return base + if (atBoundary) 2 else 4
}

private val MENTION_MENU_MAX_HEIGHT = 220.dp

@Composable
internal fun MentionCompletionMenu(
    items: List<MentionMenuItem>,
    loading: Boolean,
    onSelect: (MentionMenuItem) -> Unit,
    modifier: Modifier = Modifier,
    selectedIndex: Int = 0,
    onHoverIndex: ((Int) -> Unit)? = null,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(16.dp)
    val listState = rememberLazyListState()
    val safeSelected = if (items.isEmpty()) -1 else selectedIndex.coerceIn(0, items.lastIndex)
    LaunchedEffect(safeSelected, items.size) {
        if (safeSelected < 0) return@LaunchedEffect
        val info = listState.layoutInfo
        val isFullyVisible = info.visibleItemsInfo.any {
            it.index == safeSelected &&
                it.offset >= info.viewportStartOffset &&
                it.offset + it.size <= info.viewportEndOffset
        }
        if (!isFullyVisible) {
            listState.animateScrollToItem(safeSelected)
        }
    }
    Surface(
        modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .testTag("composer-mention-menu"),
        shape = shape,
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
        shadowElevation = 4.dp,
    ) {
        when {
            loading && items.isEmpty() -> {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("composer-mention-loading"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.8.dp,
                        color = c.accent,
                    )
                    Text(
                        tr("Searching files & threads…", "正在搜索文件与对话…"),
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                }
            }
            items.isEmpty() -> {
                Text(
                    tr("No matching files or threads.", "没有匹配的文件或对话。"),
                    Modifier
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("composer-mention-empty"),
                    style = TrefoilType.meta,
                    color = c.muted,
                )
            }
            else -> {
                Column(Modifier.fillMaxWidth()) {
                    if (loading) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 2.dp),
                            color = c.accent,
                            trackColor = c.s2,
                        )
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = MENTION_MENU_MAX_HEIGHT),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                            MentionMenuRow(
                                item = item,
                                selected = index == safeSelected,
                                onHover = if (onHoverIndex != null) ({ onHoverIndex(index) }) else null,
                                onClick = { onSelect(item) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MentionMenuRow(
    item: MentionMenuItem,
    selected: Boolean = false,
    onHover: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val icon = when (item) {
        is MentionMenuItem.FileItem -> if (item.entry.isDirectory) Icons.Outlined.Folder else TfIcons.File
        is MentionMenuItem.ThreadItem -> TfIcons.Threads
    }
    val tint = when {
        selected -> c.accent
        item is MentionMenuItem.ThreadItem -> c.accent
        item is MentionMenuItem.FileItem -> if (item.entry.isDirectory) c.amber else c.muted
        else -> c.muted
    }
    val badge = when (item) {
        is MentionMenuItem.FileItem -> if (item.entry.isDirectory) tr("Dir", "目录") else tr("File", "文件")
        is MentionMenuItem.ThreadItem -> tr("Thread", "对话")
    }
    val titleStyle = when (item) {
        is MentionMenuItem.FileItem -> TrefoilType.mono.copy(fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        is MentionMenuItem.ThreadItem -> TrefoilType.preview.copy(fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
    }
    val rowShape = RoundedCornerShape(10.dp)

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(rowShape)
            .background(if (selected) c.s2 else Color.Transparent)
            .heightIn(min = 44.dp)
            .then(
                if (onHover != null) {
                    Modifier.pointerInput(item.id, onHover) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Enter) {
                                    onHover()
                                }
                            }
                        }
                    }
                } else Modifier,
            )
            .focusRing(rowShape)
            .handPointer()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 6.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
            .testTag("composer-mention-item:${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .width(2.5.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (selected) c.accent else Color.Transparent),
        )
        Icon(icon, null, Modifier.size(16.dp), tint = tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                item.label,
                style = titleStyle,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.description.isNotBlank()) {
                Text(
                    item.description,
                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            badge,
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) c.s3 else c.s2)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            style = TrefoilType.meta.copy(fontSize = 11.sp),
            color = c.muted,
            maxLines = 1,
        )
    }
}
