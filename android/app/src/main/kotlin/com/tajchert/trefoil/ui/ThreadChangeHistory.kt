package com.tajchert.trefoil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.diff.ChangesEntry
import com.tajchert.trefoil.ui.diff.filesLabel

private fun ToolActivity.isFileEdit() = hasFileChange && !isRunning && !needsAttention && !displayFailure &&
    (!fileName.isNullOrBlank() || hasExpandableDetail())

@Composable
internal fun rememberHasFileEdits(state: ClientState): Boolean =
    remember(TimelineSnapshotKey(state.checkpoints), TimelineSnapshotKey(state.activities)) {
        state.checkpoints.any { it.fileCount > 0 } || state.activities.any { it.isFileEdit() }
    }

internal data class EditTurn(
    val turn: Int?,
    val checkpoint: ThreadCheckpoint?,
    val edits: List<ToolActivity>,
)

/** Group only when the history is open. Tools without a usable checkpoint keep their own patch. */
internal fun threadEditTurns(state: ClientState, changes: ChangesEntry?): List<EditTurn> {
    val byTurn = if (changes == null) emptyMap() else state.checkpoints.filter { it.fileCount > 0 }.associateBy { it.turnCount }
    val ordinals = state.runs.associate { it.id to it.ordinal }
    val edits = state.activities.asReversed().filter { it.isFileEdit() && it.runId !in changes?.turnsByRun.orEmpty() }
        .groupBy { ordinals[it.runId] }
    return (byTurn.keys + edits.keys).sortedByDescending { it }.map { turn ->
        EditTurn(turn, byTurn[turn], edits[turn].orEmpty())
    }
}

@Composable
internal fun ThreadChangeHistory(
    state: ClientState,
    changes: ChangesEntry?,
    onOpenFileDiff: ((TurnFile) -> Unit)?,
    canLoadActivity: Boolean,
    onLoadActivity: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    val turns = remember(state.checkpoints, state.runs, state.activities, changes) { threadEditTurns(state, changes) }
    Text(tr("File changes", "文件修改记录"), style = TrefoilType.rowTitle, color = c.text)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp).testTag("thread-file-changes")) {
        for ((turn, checkpoint, edits) in turns) {
            item(key = "turn:$turn", contentType = "turn") {
                val open = if (checkpoint != null && changes != null) Modifier.clickable(role = Role.Button) {
                    onDismiss()
                    changes.openTurn(checkpoint.turnCount)
                }.handPointer() else Modifier
                Row(
                    Modifier.fillMaxWidth().then(open).heightIn(min = 44.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val label = if (turn != null) tr("Turn $turn", "第 $turn 轮") else tr("Other edits", "其他编辑")
                    Text(label, Modifier.weight(1f), style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold), color = c.text)
                    if (checkpoint != null) {
                        Text(filesLabel(checkpoint.fileCount), style = TrefoilType.meta, color = c.muted)
                        EditLineCounts(checkpoint.additions, checkpoint.deletions)
                        Icon(TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = c.muted)
                    }
                }
            }
            if (checkpoint != null && changes != null) {
                itemsIndexed(checkpoint.files, key = { index, _ -> "file:$turn:$index" }, contentType = { _, _ -> "file" }) { _, file ->
                    EditFileRow(file.path, file.additions to file.deletions) {
                        onDismiss()
                        if (onOpenFileDiff != null) onOpenFileDiff(TurnFile(checkpoint.turnCount, file.path))
                        else changes.openTurn(checkpoint.turnCount)
                    }
                }
                if (checkpoint.fileCount > checkpoint.files.size) {
                    item(key = "all:$turn") {
                        EditFileRow(tr("Show all files", "查看全部变更文件"), null) {
                            onDismiss()
                            changes.openTurn(checkpoint.turnCount)
                        }
                    }
                }
            }
            itemsIndexed(edits, key = { _, activity -> "edit:${activity.id}" }, contentType = { _, _ -> "edit" }) { _, activity ->
                var expanded by rememberSaveable(activity.id) { mutableStateOf(false) }
                EditFileRow(activity.fileName?.takeIf { it.isNotBlank() } ?: activity.title, remember(activity) { fileChangeStats(activity) }, expanded) {
                    expanded = !expanded
                }
                if (expanded) {
                    if (activity.hasExpandableDetail()) {
                        ToolActivityDetailCard(activity, canLoadActivity = canLoadActivity, onLoadActivity = onLoadActivity)
                    } else {
                        Text(tr("No patch was provided for this edit.", "此条编辑未提供差异内容。"), style = TrefoilType.meta, color = c.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditFileRow(path: String, stats: Pair<Int, Int>?, expanded: Boolean? = null, onClick: () -> Unit) {
    val c = Tf.colors
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).background(c.s1, RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick).handPointer().heightIn(min = 44.dp).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(path, Modifier.weight(1f), style = TrefoilType.mono.copy(fontSize = 12.sp), color = c.text,
            maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        if (stats != null) EditLineCounts(stats.first, stats.second)
        Icon(when (expanded) {
            true -> TfIcons.ChevronUp
            false -> TfIcons.ChevronDown
            null -> TfIcons.ChevronRight
        }, null, Modifier.size(14.dp), tint = c.muted)
    }
}

@Composable
internal fun EditLineCounts(added: Int, removed: Int) {
    val style = TrefoilType.mono.copy(fontSize = 12.sp)
    Text("+$added", style = style, color = Tf.colors.green)
    Text("−$removed", style = style, color = Tf.colors.red)
}
