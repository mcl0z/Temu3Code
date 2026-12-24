package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.session.isIndefiniteSnooze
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

/**
 * Compact top in-thread find bar with query input, `index/count` counter, previous/next buttons,
 * and close button.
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
) {
    val c = Tf.colors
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
                        .testTag("thread-find-input")
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                                if (navEnabled) {
                                    if (event.isShiftPressed) onPrev() else onNext()
                                }
                                true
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
            val closeLabel = tr("Close find", "关闭查找")
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(34.dp)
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
    }
}
