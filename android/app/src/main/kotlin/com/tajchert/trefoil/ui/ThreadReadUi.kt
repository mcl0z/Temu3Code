package com.tajchert.trefoil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ThreadSummary
import java.time.Instant

private const val UNREAD_DEFAULT_WINDOW_MILLIS = 24L * 60L * 60L * 1000L

/**
 * Per-environment local read watermarks (`"$environmentId:$threadId"` -> epoch millis)
 * combined with server `lastVisitedAt` to drive unread indicators in the "Recent" shelf.
 */
@Immutable
internal data class ThreadReadUi(
    val readWatermarks: Map<String, Long> = emptyMap(),
    val onMarkRead: (environmentId: String, threadId: String, atMillis: Long) -> Unit = { _, _, _ -> },
)

internal val LocalThreadReadUi = compositionLocalOf { ThreadReadUi() }

internal fun threadReadKey(environmentId: String, threadId: String): String = "$environmentId:$threadId"

internal fun parseThreadTimestampMillis(value: String?): Long =
    value?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L

/**
 * Returns the completion timestamp (epoch millis) when the agent finished work on [thread]
 * and the outcome is eligible to show as an unread item in the "Recent" shelf, or 0 otherwise.
 */
internal fun threadCompletedActivityMillis(thread: ThreadSummary): Long {
    if (thread.archived || thread.archivedAt != null || thread.deletedAt != null) return 0L
    if (thread.settledOverride == "settled") return 0L
    if (thread.latestRunStopRequested) return 0L
    if (thread.completionHeldBackgroundWork || thread.monitorHoldsWakeCompletion) return 0L
    if (threadIsWorking(thread) || threadNeedsYou(thread)) return 0L
    val completedAt = parseThreadTimestampMillis(thread.latestRunCompletedAt)
    if (completedAt > 0L) return completedAt
    if (thread.status.equals("completed", ignoreCase = true)) {
        return parseThreadTimestampMillis(thread.updatedAt)
    }
    return 0L
}

/** Watermark timestamp to record when the user views or manually marks [thread] as read. */
internal fun threadReadMarkTimestamp(thread: ThreadSummary, nowMillis: Long = System.currentTimeMillis()): Long =
    maxOf(
        nowMillis,
        parseThreadTimestampMillis(thread.latestRunCompletedAt),
        parseThreadTimestampMillis(thread.updatedAt),
    )

/**
 * True when [thread] finished work and the user has not opened it since completion.
 * Respects both server `lastVisitedAt` (cross-device sync) and local persisted watermarks.
 */
internal fun isThreadUnreadInRecent(
    environmentId: String?,
    thread: ThreadSummary,
    readWatermarks: Map<String, Long>,
    nowMillis: Long = System.currentTimeMillis(),
): Boolean {
    val completedAt = threadCompletedActivityMillis(thread)
    if (completedAt <= 0L) return false
    val serverVisited = parseThreadTimestampMillis(thread.lastVisitedAt)
    val localVisited = if (!environmentId.isNullOrBlank()) readWatermarks[threadReadKey(environmentId, thread.id)] ?: 0L else 0L
    val effectiveVisited = maxOf(serverVisited, localVisited)
    if (effectiveVisited > 0L) return completedAt > effectiveVisited
    // No recorded visit yet: surface completions within the last 24h without flooding ancient history.
    return (nowMillis - completedAt) in 0L..UNREAD_DEFAULT_WINDOW_MILLIS
}

/** Compact pill shown beside "Recent" shelf header when one or more completed threads are unread. */
@Composable
internal fun ShelfUnreadBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val c = Tf.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = c.accent.copy(alpha = 0.16f),
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.size(6.dp).background(c.accent, CircleShape))
            Text(
                text = tr("$count unread", "$count 未读"),
                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = c.accent,
                maxLines = 1,
            )
        }
    }
}

/** Compact "Unread" pill shown on a completed thread row in the "Recent" shelf before the user opens it. */
@Composable
internal fun ThreadUnreadBadge(modifier: Modifier = Modifier) {
    val c = Tf.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = c.accent.copy(alpha = 0.16f),
    ) {
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.size(5.dp).background(c.accent, CircleShape))
            Text(
                text = tr("Unread", "未读"),
                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = c.accent,
                maxLines = 1,
            )
        }
    }
}
