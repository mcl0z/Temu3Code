package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.session.ThreadSearchHit
import com.tajchert.trefoil.core.session.isIndefiniteSnooze
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import java.time.Duration
import java.time.Instant
import java.util.Locale

private val AlarmClockIcon: ImageVector by lazy {
    ImageVector.Builder("alarmClock", 24.dp, 24.dp, 24f, 24f).apply {
        val paths = listOf(
            "M12 5a8 8 0 1 0 0 16a8 8 0 1 0 0 -16",
            "M12 9v4l2.5 1.5",
            "M5 3L2 6",
            "M22 6L19 3",
        )
        paths.forEach { d ->
            addPath(
                PathParser().parsePathString(d).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                fill = null,
            )
        }
    }.build()
}

/**
 * Formats remaining snooze duration as a compact badge label:
 * - `"∞"` for indefinite snooze (`INDEFINITE_SNOOZE_UNTIL` or later)
 * - Minutes / hours / days remaining (e.g. `"45m"` / `"45分钟后"`, `"2h"` / `"2小时后"`, `"3d"` / `"3天后"`)
 * - `null` when [snoozedUntil] is null, invalid, or already expired at [now].
 */
fun formatSnoozeRemainingLabel(
    snoozedUntil: String?,
    now: Instant = Instant.now(),
): String? = formatSnoozeRemainingLabel(snoozedUntil, now, isChineseLocale())

private const val INDEFINITE_SNOOZE_SENTINEL_MILLIS = Long.MAX_VALUE

private fun parseSnoozeWakeMillis(snoozedUntil: String?): Long? {
    if (snoozedUntil.isNullOrBlank()) return null
    if (isIndefiniteSnooze(snoozedUntil)) return INDEFINITE_SNOOZE_SENTINEL_MILLIS
    return runCatching { Instant.parse(snoozedUntil).toEpochMilli() }.getOrNull()
}

private fun formatSnoozeRemainingFromMillis(
    wakeMillis: Long,
    nowMillis: Long,
    chinese: Boolean,
): String? {
    if (wakeMillis == INDEFINITE_SNOOZE_SENTINEL_MILLIS) return "∞"
    if (wakeMillis <= nowMillis) return null
    val remainingMillis = wakeMillis - nowMillis
    val minutes = ((remainingMillis + 59_999L) / 60_000L).coerceAtLeast(1L)
    if (minutes < 60L) {
        return if (chinese) "${minutes}分钟后" else "${minutes}m"
    }
    val hours = (minutes + 59L) / 60L
    if (hours < 24L) {
        return if (chinese) "${hours}小时后" else "${hours}h"
    }
    val days = (minutes + 24L * 60L - 1L) / (24L * 60L)
    return if (chinese) "${days}天后" else "${days}d"
}

private fun formatSnoozeRemainingLabel(
    snoozedUntil: String?,
    now: Instant,
    chinese: Boolean,
): String? {
    val wakeMillis = parseSnoozeWakeMillis(snoozedUntil) ?: return null
    return formatSnoozeRemainingFromMillis(wakeMillis, now.toEpochMilli(), chinese)
}

/**
 * Compact pill badge showing remaining snooze time or `"∞"` with an alarm icon.
 * Hidden automatically when [snoozedUntil] is absent, invalid, or expired.
 */
@Composable
internal fun SnoozeTimeBadge(
    snoozedUntil: String?,
    now: Instant = Instant.now(),
    modifier: Modifier = Modifier,
) {
    val wakeMillis = remember(snoozedUntil) { parseSnoozeWakeMillis(snoozedUntil) } ?: return
    val chinese = isChineseLocale()
    val label = formatSnoozeRemainingFromMillis(wakeMillis, now.toEpochMilli(), chinese) ?: return
    val c = Tf.colors
    val description = if (label == "∞") {
        tr("Snoozed indefinitely", "已无限期延后")
    } else {
        tr("Snoozed: $label", "已延后：$label")
    }
    Surface(
        color = c.blueSoft,
        contentColor = c.blue,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
            .testTag("snooze-time-badge")
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = AlarmClockIcon,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = c.blue,
            )
            RollingNumericText(
                text = label,
                style = TrefoilType.meta.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold),
                color = c.blue,
            )
        }
    }
}

/**
 * Confirmation dialog before permanently deleting a thread (`thread.delete`).
 * Features a prominent red destructive confirm button (`testTag("confirm-delete-thread")`).
 */
@Composable
internal fun DeleteThreadConfirmDialog(
    threadTitle: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val c = Tf.colors
    val resolvedTitle = threadTitle.trim().ifEmpty { tr("Untitled thread", "未命名对话") }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = c.sheet,
        shape = RoundedCornerShape(28.dp),
        icon = { Icon(TfIcons.Trash, contentDescription = null, tint = c.red) },
        title = { Text(tr("Delete thread?", "确认删除对话？")) },
        text = {
            Text(
                text = tr(
                    "\"$resolvedTitle\" and its messages will be permanently deleted. This cannot be undone.",
                    "“$resolvedTitle”及其消息将被永久删除，此操作无法撤销。",
                ),
                color = c.muted,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.red,
                    contentColor = c.bg,
                    disabledContainerColor = c.red.copy(alpha = 0.45f),
                    disabledContentColor = c.bg.copy(alpha = 0.7f),
                ),
                modifier = Modifier.testTag("confirm-delete-thread"),
            ) {
                Text(
                    text = if (busy) tr("Deleting…", "正在删除…") else tr("Delete", "删除"),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(tr("Cancel", "取消"))
            }
        },
    )
}

private const val FIND_BAR_MAX_VISIBLE_HITS = 4

/**
 * Compact top in-thread find bar with auto-focus query input, `index/count` counter,
 * keyboard shortcuts (`Enter` / `Shift+Enter` / `Escape`), back handling, earlier-history
 * loading indicator, and a collapsible match preview list with highlighted query snippets.
 */
@Composable
internal fun ThreadFindBar(
    query: String,
    onQueryChange: (String) -> Unit,
    matchIndex: Int,
    matchCount: Int,
    searching: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    hits: List<ThreadSearchHit> = emptyList(),
    onSelectHit: ((Int) -> Unit)? = null,
    focusSignal: Int = 0,
    loadingEarlierHistory: Boolean = false,
) {
    val c = Tf.colors
    val focusRequester = remember { FocusRequester() }
    var previewExpanded by remember { mutableStateOf(true) }

    LaunchedEffect(focusSignal) {
        runCatching { focusRequester.requestFocus() }
    }

    PlatformBackHandler(enabled = true) { onClose() }

    val hasQuery = query.trim().isNotEmpty()
    val clampedIndex = if (matchCount > 0) matchIndex.coerceIn(0, matchCount - 1) else 0
    val countLabel = when {
        searching -> tr("Searching…", "搜索中…")
        !hasQuery -> ""
        matchCount <= 0 -> "0/0"
        else -> "${clampedIndex + 1}/$matchCount"
    }
    val noResults = hasQuery && !searching && matchCount <= 0
    val navEnabled = matchCount > 0 && !searching

    Surface(
        color = c.s1,
        contentColor = c.text,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, c.line),
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("thread-find-bar"),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(
                    imageVector = TfIcons.Search,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = c.muted,
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TrefoilType.preview.copy(color = c.text, fontSize = 14.sp),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { if (navEnabled) onNext() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .testTag("thread-find-input")
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown) {
                                    when (event.key) {
                                        Key.Enter, Key.NumPadEnter -> {
                                            if (navEnabled) {
                                                if (event.isShiftPressed) onPrev() else onNext()
                                            }
                                            true
                                        }
                                        Key.Escape -> {
                                            onClose()
                                            true
                                        }
                                        else -> false
                                    }
                                } else {
                                    false
                                }
                            },
                        decorationBox = { inner ->
                            if (query.isEmpty()) {
                                Text(
                                    text = tr("Find in thread", "在对话中查找"),
                                    style = TrefoilType.preview.copy(fontSize = 14.sp),
                                    color = c.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        },
                    )
                }
                if (countLabel.isNotEmpty()) {
                    RollingNumericText(
                        text = countLabel,
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = if (noResults) c.red else c.muted,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                val prevLabel = tr("Previous match", "上一个匹配")
                IconButton(
                    onClick = onPrev,
                    enabled = navEnabled,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("thread-find-prev")
                        .semantics { contentDescription = prevLabel },
                ) {
                    Icon(
                        imageVector = TfIcons.ChevronDown,
                        contentDescription = null,
                        modifier = Modifier
                            .size(18.dp)
                            .rotate(180f),
                        tint = if (navEnabled) c.text else c.muted.copy(alpha = 0.45f),
                    )
                }
                val nextLabel = tr("Next match", "下一个匹配")
                IconButton(
                    onClick = onNext,
                    enabled = navEnabled,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("thread-find-next")
                        .semantics { contentDescription = nextLabel },
                ) {
                    Icon(
                        imageVector = TfIcons.ChevronDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = if (navEnabled) c.text else c.muted.copy(alpha = 0.45f),
                    )
                }
                if (hits.size > 1) {
                    val toggleListLabel = if (previewExpanded) tr("Collapse matches", "收起匹配列表") else tr("Expand matches", "展开匹配列表")
                    IconButton(
                        onClick = { previewExpanded = !previewExpanded },
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("thread-find-toggle-list")
                            .semantics { contentDescription = toggleListLabel },
                    ) {
                        Icon(
                            imageVector = TfIcons.ChevronDown,
                            contentDescription = null,
                            modifier = Modifier
                                .size(16.dp)
                                .rotate(if (previewExpanded) 180f else 0f),
                            tint = c.muted,
                        )
                    }
                }
                val closeLabel = tr("Close find", "关闭查找")
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("thread-find-close")
                        .semantics { contentDescription = closeLabel },
                ) {
                    Icon(
                        imageVector = TfIcons.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = c.muted,
                    )
                }
            }
            if (loadingEarlierHistory) {
                HorizontalDivider(thickness = 0.5.dp, color = c.line.copy(alpha = 0.7f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("thread-find-loading-history"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WorkingSpinner(size = 13.dp, color = c.accent)
                    Text(
                        text = tr("Loading earlier history…", "正在加载更早历史消息…"),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (hasQuery && !searching && hits.isNotEmpty()) {
                HorizontalDivider(thickness = 0.5.dp, color = c.line.copy(alpha = 0.7f))
                ThreadFindHitsPreview(
                    hits = hits,
                    query = query.trim(),
                    activeIndex = clampedIndex,
                    expanded = previewExpanded && hits.size > 1,
                    onSelectHit = onSelectHit,
                )
            }
        }
    }
}

@Composable
private fun ThreadFindHitsPreview(
    hits: List<ThreadSearchHit>,
    query: String,
    activeIndex: Int,
    expanded: Boolean,
    onSelectHit: ((Int) -> Unit)?,
) {
    val c = Tf.colors
    val visibleIndices = remember(hits.size, activeIndex, expanded) {
        if (!expanded || hits.size <= 1) {
            listOf(activeIndex.coerceIn(0, hits.lastIndex))
        } else {
            val count = minOf(FIND_BAR_MAX_VISIBLE_HITS, hits.size)
            val half = count / 2
            val start = (activeIndex - half).coerceIn(0, (hits.size - count).coerceAtLeast(0))
            (start until (start + count)).toList()
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag("thread-find-hits"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        visibleIndices.forEach { hitIndex ->
            val hit = hits[hitIndex]
            val selected = hitIndex == activeIndex
            val roleLabel = when (hit.role.lowercase(Locale.ROOT)) {
                "user" -> tr("User", "用户")
                "assistant" -> tr("Assistant", "助手")
                else -> tr("Message", "消息")
            }
            val highlighted = remember(hit.snippet, query, c.accentSoft, c.accent) {
                buildHighlightedFindSnippet(hit.snippet, query, c.accentSoft, c.accent)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) c.accentSoft.copy(alpha = 0.45f) else Color.Transparent)
                    .then(
                        if (onSelectHit != null) {
                            Modifier
                                .handPointer()
                                .clickable(role = Role.Button) { onSelectHit(hitIndex) }
                        } else Modifier,
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("thread-find-hit-$hitIndex"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (selected) c.accentSoft else c.s2,
                    contentColor = if (selected) c.accent else c.muted,
                ) {
                    Text(
                        text = roleLabel,
                        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1,
                    )
                }
                Text(
                    text = highlighted,
                    style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Normal),
                    color = if (selected) c.text else c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

internal fun buildHighlightedFindSnippet(
    snippet: String,
    query: String,
    highlightBackground: Color,
    highlightColor: Color,
): AnnotatedString {
    val needle = query.trim()
    if (snippet.isEmpty() || needle.isEmpty()) return AnnotatedString(snippet)
    return buildAnnotatedString {
        var cursor = 0
        while (cursor < snippet.length) {
            val found = snippet.indexOf(needle, startIndex = cursor, ignoreCase = true)
            if (found < 0) {
                append(snippet.substring(cursor))
                break
            }
            if (found > cursor) {
                append(snippet.substring(cursor, found))
            }
            withStyle(SpanStyle(background = highlightBackground, color = highlightColor, fontWeight = FontWeight.SemiBold)) {
                append(snippet.substring(found, found + needle.length))
            }
            cursor = found + needle.length
        }
    }
}
