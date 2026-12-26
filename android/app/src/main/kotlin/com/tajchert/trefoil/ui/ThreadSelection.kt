/* Bulk action resolution adapted from T3 Code client-runtime `state/threadSelection.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ThreadAction
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.ThreadTarget
import com.tajchert.trefoil.core.session.ThreadWriteFailure
import com.tajchert.trefoil.core.session.ThreadWriteOutcome
import com.tajchert.trefoil.core.session.canSnoozeThread
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import java.time.Instant

/** Which of the selected threads each bulk button acts on; archived and deleted threads take none. */
internal data class BulkSelection(
    val count: Int,
    val settle: List<ThreadSummary>,
    val unsettle: List<ThreadSummary>,
    val snooze: List<ThreadSummary>,
    val wake: List<ThreadSummary>,
) {
    /** Settle while anything is unsettled, else Un-settle. */
    val unsettles: Boolean get() = settle.isEmpty() && unsettle.isNotEmpty()
    /** Wake only when every selected thread is snoozed, else Snooze. */
    val wakes: Boolean get() = count > 0 && wake.size == count
}

internal fun bulkSelection(selected: List<ThreadSummary>, now: Instant = Instant.now()): BulkSelection {
    val open = selected.filter { !it.archived && it.archivedAt == null && it.deletedAt == null }
    fun sleeping(thread: ThreadSummary) = runCatching { Instant.parse(thread.snoozedUntil).isAfter(now) }.getOrDefault(false)
    return BulkSelection(
        count = selected.size,
        settle = open.filter { it.settledOverride != "settled" },
        unsettle = open.filter { it.settledOverride == "settled" },
        snooze = open.filter { !sleeping(it) && canSnoozeThread(it, now) },
        wake = open.filter(::sleeping),
    )
}

/** Summary report of threads that failed during the last bulk or group edit; null when everything succeeded. */
internal fun threadWriteReport(failures: List<ThreadWriteFailure>, titleOf: (String) -> String?): String? {
    if (failures.isEmpty()) return null
    val heading = mapOf(
        ThreadWriteOutcome.Failed to l10n("Not changed", "未修改"),
        ThreadWriteOutcome.Unknown to l10n("May have changed; check before trying again", "可能已修改，重试前请先确认"),
        ThreadWriteOutcome.NotSent to l10n("Not sent, the connection ended", "连接已断开，未能发送"),
    )
    val untitled = l10n("Untitled conversation", "未命名对话")
    return failures.groupBy { it.outcome }.entries.sortedBy { it.key }.joinToString("\n\n") { (outcome, rows) ->
        heading.getValue(outcome) + ":\n" + rows.joinToString("\n") {
            "• " + (titleOf(it.target.threadId)?.takeIf(String::isNotBlank) ?: untitled)
        }
    }
}

/** Dialog reporting which threads from the last bulk or group change did not go through. */
@Composable
internal fun ThreadWriteReportDialog(
    report: String,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.sheet,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Box(
                Modifier
                    .size(40.dp)
                    .background(c.amberSoft, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TfIcons.Alert, null, Modifier.size(18.dp), tint = c.amber)
            }
        },
        title = {
            Text(
                tr("Some threads were not updated", "部分对话未能更新"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
            )
        },
        text = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.s1)
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(report, style = TrefoilType.preview, color = c.text)
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                ),
                modifier = Modifier.tactileSpringPress(pressedScale = 0.96f),
            ) {
                Text(tr("OK", "知道了"), fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

/** Replaces the thread list header while bulk selection mode is active. */
@Composable
internal fun ThreadSelectionHeader(
    count: Int,
    allSelected: Boolean,
    compactHeight: Boolean,
    onClose: () -> Unit,
    onToggleAll: () -> Unit,
    more: @Composable () -> Unit,
) {
    val c = Tf.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (compactHeight) 48.dp else 60.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TfIconButton(
            icon = TfIcons.Close,
            label = tr("Cancel selection", "取消选择"),
            onClick = onClose,
            modifier = Modifier.tactileSpringPress(pressedScale = 0.92f),
            iconSize = 21.dp,
            tint = c.text,
            tooltip = tr("Cancel selection", "取消选择"),
        )
        Row(
            Modifier
                .weight(1f)
                .padding(start = 6.dp)
                .semantics { heading() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            RollingNumberText(
                value = count,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
                suffix = tr(" selected", " 项已选"),
            )
        }
        Surface(
            onClick = onToggleAll,
            shape = RoundedCornerShape(16.dp),
            color = c.s2,
            contentColor = c.text,
            modifier = Modifier
                .tactileSpringPress(pressedScale = 0.95f)
                .focusRing(RoundedCornerShape(16.dp))
                .handPointer(),
        ) {
            Text(
                text = if (allSelected) tr("Deselect all", "取消全选") else tr("Select all", "全选"),
                style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium, fontSize = 12.5.sp),
                color = c.text,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                maxLines = 1,
            )
        }
        more()
    }
}

/** Overflow menu for bulk selection: group membership, plus full row actions when one thread is chosen. */
@Composable
internal fun SelectionMore(
    state: ClientState,
    chosen: List<ThreadSummary>,
    groupsWritable: Boolean,
    onAction: (ThreadTarget, ThreadAction, String?) -> Unit,
    onAddToGroup: () -> Unit,
    onRemoveFromGroup: () -> Unit,
) {
    val single = chosen.singleOrNull()
    if (single == null && !state.threadGroupsEnabled) return
    var open by remember { mutableStateOf(false) }
    val groupItems: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = if (!state.threadGroupsEnabled) null else { close ->
        DropdownMenuItem(
            text = { Text(tr("Add to group…", "加入分组…")) },
            enabled = groupsWritable && chosen.isNotEmpty(),
            onClick = { close(); onAddToGroup() },
        )
        if (chosen.any { it.group != null }) {
            DropdownMenuItem(
                text = { Text(tr("Remove from group", "移出分组")) },
                enabled = groupsWritable,
                onClick = { close(); onRemoveFromGroup() },
            )
        }
    }
    Box {
        TfIconButton(
            icon = TfIcons.More,
            label = tr("More selection actions", "更多批量操作"),
            onClick = { open = true },
            modifier = Modifier.tactileSpringPress(pressedScale = 0.92f),
            iconSize = 21.dp,
            tint = Tf.colors.text,
            tooltip = tr("More", "更多"),
        )
        if (single != null) {
            ThreadActionsDropdown(state, single, onAction, open, { open = it }, leadingItems = groupItems)
        } else {
            TfDropdownMenu(open, { open = false }) {
                groupItems?.invoke(this) { open = false }
            }
        }
    }
}

/** Dual bulk action pills rendered in place of the filter chip bar while selecting threads. */
@Composable
internal fun ThreadSelectionActions(
    selection: BulkSelection,
    writable: Boolean,
    configured: Boolean,
    onSettle: () -> Unit,
    onSnooze: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val settle = if (selection.unsettles) selection.unsettle else selection.settle
    val snooze = if (selection.wakes) selection.wake else selection.snooze
    val settleEnabled = writable && settle.isNotEmpty()
    val snoozeEnabled = configured && snooze.isNotEmpty()
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            onClick = onSettle,
            enabled = settleEnabled,
            shape = RoundedCornerShape(16.dp),
            color = if (settleEnabled) c.accent else c.s2,
            contentColor = if (settleEnabled) c.onAccent else c.muted,
            modifier = Modifier
                .weight(1f)
                .alpha(if (settleEnabled) 1f else 0.5f)
                .tactileSpringPress(enabled = settleEnabled, pressedScale = 0.96f)
                .focusRing(RoundedCornerShape(16.dp))
                .handPointer(settleEnabled)
                .semantics { role = Role.Button },
        ) {
            Row(
                Modifier
                    .heightIn(min = 38.dp)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (animationsOff) {
                    Text(
                        if (selection.unsettles) tr("Un-settle", "恢复") else tr("Settle", "结束"),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                } else {
                    AnimatedContent(
                        targetState = selection.unsettles,
                        transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(100)) },
                        label = "bulkSettleLabel",
                    ) { unsettles ->
                        Text(
                            if (unsettles) tr("Un-settle", "恢复") else tr("Settle", "结束"),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    }
                }
                RollingNumberText(
                    value = settle.size,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    color = if (settleEnabled) c.onAccent.copy(alpha = 0.85f) else c.muted,
                    prefix = " (",
                    suffix = ")",
                )
            }
        }
        Surface(
            onClick = onSnooze,
            enabled = snoozeEnabled,
            shape = RoundedCornerShape(16.dp),
            color = c.s2,
            contentColor = c.text,
            modifier = Modifier
                .weight(1f)
                .alpha(if (snoozeEnabled) 1f else 0.5f)
                .tactileSpringPress(enabled = snoozeEnabled, pressedScale = 0.96f)
                .focusRing(RoundedCornerShape(16.dp))
                .handPointer(snoozeEnabled)
                .semantics { role = Role.Button },
        ) {
            Row(
                Modifier
                    .heightIn(min = 38.dp)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (selection.wakes) tr("Wake", "唤醒") else tr("Snooze…", "延后…"),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
                RollingNumberText(
                    value = snooze.size,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    color = c.muted,
                    prefix = " (",
                    suffix = ")",
                )
            }
        }
    }
}

/** Animated circular selection mark displayed in place of a project tile during multi-select. */
@Composable
internal fun SelectionMark(
    checked: Boolean,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val targetFill = if (checked) c.accent else c.bg.copy(alpha = 0f)
    val targetBorder = if (checked) c.accent else c.muted.copy(alpha = 0.7f)
    val fillColor = if (animationsOff) targetFill else animateColorAsState(
        targetValue = targetFill,
        animationSpec = tween(140),
        label = "selectionMarkFill",
    ).value
    val borderColor = if (animationsOff) targetBorder else animateColorAsState(
        targetValue = targetBorder,
        animationSpec = tween(140),
        label = "selectionMarkBorder",
    ).value
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(22.dp)
                .background(fillColor, CircleShape)
                .border(1.5.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visible = checked,
                enter = if (animationsOff) EnterTransition.None else scaleIn(TfMotion.TactileSpring) + fadeIn(tween(100)),
                exit = if (animationsOff) ExitTransition.None else scaleOut(tween(100)) + fadeOut(tween(80)),
            ) {
                Icon(TfIcons.Check, null, Modifier.size(14.dp), tint = c.onAccent)
            }
        }
    }
}
