/* Thread workspace sheet and missing-workspace card adapted from T3 Code mobile `ThreadWorkspaceSheet` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.WorkspaceCheck
import com.tajchert.trefoil.WorkspaceMissing
import com.tajchert.trefoil.WorkspaceMoveMode
import com.tajchert.trefoil.WorkspaceMoveSheet
import com.tajchert.trefoil.workspaceMoveKey
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.ThreadWorkspaceTarget
import com.tajchert.trefoil.core.model.workspaceCwd
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

/**
 * The selected thread's workspace: its missing-folder state, whether it can change project now, and the open sheet.
 * [canMove] is `WorkspaceMoveState.allows` for the selected thread; [busy] holds the `workspaceMoveKey`s whose move is in flight.
 */
@Immutable
class ThreadWorkspaceUi(
    val missing: WorkspaceMissing? = null,
    val canMove: Boolean = false,
    val sheet: WorkspaceMoveSheet? = null,
    val busy: Set<String> = emptySet(),
    val onCheckAgain: (WorkspaceMissing) -> Unit = {},
    val onOpenSheet: (WorkspaceMoveMode) -> Unit = {},
    val onMove: (sheetId: String, target: ThreadWorkspaceTarget) -> Unit = { _, _ -> },
    val onCloseSheet: (sheetId: String) -> Unit = {},
)

/** The composer note while a missing workspace holds sends (T3 placeholder "Workspace folder missing"). */
internal val WORKSPACE_MISSING_SEND_NOTICE: String
    get() = l10n("Workspace folder missing · sending paused", "工作区目录缺失 · 已暂停发送")

/** Whether [ui] holds the composer's sends for [threadId] of [environmentId]: its folder is reported gone and no check failed to run. */
internal fun workspaceBlocksSending(ui: ThreadWorkspaceUi, environmentId: String?, threadId: String?): Boolean =
    ui.missing?.takeIf { it.environmentId == environmentId && it.threadId == threadId }?.blocksSending == true

/**
 * The composer's primary button while a missing workspace holds sends: Stop keeps precedence over a held Steer or Queue while
 * there is something to stop; any other send stays disabled.
 */
internal fun heldComposerButton(resolved: ComposerButton, state: ClientState, stopPending: Boolean): ComposerButton = when {
    resolved.action == ComposerPrimary.Stop -> resolved
    state.canStop -> ComposerButton(ComposerPrimary.Stop, state.canWrite && !stopPending)
    else -> resolved.copy(enabled = false)
}

/** A project the sheet lists: [current] is the thread's own; it is selectable only to leave a worktree for the project root (T3). */
internal data class WorkspaceProjectChoice(val project: Project, val current: Boolean, val selectable: Boolean)

/** Non-scratch projects of the connected environment (the shell lists no archived ones), the thread's own first. */
internal fun workspaceProjectChoices(projects: List<Project>, thread: ThreadSummary): List<WorkspaceProjectChoice> =
    projects.filter { !it.isScratch }
        .map { WorkspaceProjectChoice(it, current = it.id == thread.projectId, selectable = it.id != thread.projectId || thread.worktreePath != null) }
        .sortedByDescending { it.current }

/** "Scratch" is offered unless the thread already lives in the scratch project. */
internal fun workspaceOffersScratch(projects: List<Project>, thread: ThreadSummary): Boolean =
    projects.firstOrNull { it.id == thread.projectId }?.isScratch != true

/**
 * The selected thread's working folder is gone (T3 `MissingWorkspaceCard`). Moves are offered only while [ThreadWorkspaceUi.canMove];
 * "Change project" also needs [WorkspaceMissing.canChangeProject]. "Continue without project" moves the thread to scratch.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MissingWorkspaceCard(missing: WorkspaceMissing, ui: ThreadWorkspaceUi, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val moving = workspaceMoveKey(missing.environmentId, missing.threadId) in ui.busy
    Surface(modifier.fillMaxWidth().testTag("workspace-missing"), shape = RoundedCornerShape(16.dp), color = c.amberSoft, contentColor = c.text,
        border = BorderStroke(1.dp, c.amber.copy(alpha = .45f))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(TfIcons.Alert, null, Modifier.size(16.dp), tint = c.amber)
                Text(tr("Workspace folder missing", "工作区目录缺失"), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
            }
            Text(missing.path, style = TrefoilType.mono, color = c.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(
                if (missing.check == WorkspaceCheck.Failed) tr("Temu3Code could not check the folder, so sending stays on.", "Temu3Code 无法检查该目录，发送功能保持开启。")
                else tr("Sending is paused until the folder is back or the thread moves.", "在目录恢复或对话迁移前，发送将保持暂停。"),
                style = MaterialTheme.typography.bodySmall, color = c.muted,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ui.canMove && missing.canChangeProject) WorkspaceButton(tr("Change project", "更改项目"), { ui.onOpenSheet(WorkspaceMoveMode.Project) }, enabled = !moving, primary = true)
                if (ui.canMove) WorkspaceButton(tr("Continue without project", "无项目继续"), { ui.onOpenSheet(WorkspaceMoveMode.Scratch) }, enabled = !moving, primary = !missing.canChangeProject)
                WorkspaceButton(if (missing.checking) tr("Checking…", "检查中…") else tr("Check again", "重新检查"), { ui.onCheckAgain(missing) }, enabled = !missing.checking, primary = false,
                    modifier = Modifier.testTag("workspace-check-again"))
            }
        }
    }
}

/** "Change project" for [threadId] as a sheet; see [ThreadWorkspaceContent]. */
@Composable
internal fun ThreadWorkspaceSheet(state: ClientState, sheet: WorkspaceMoveSheet, ui: ThreadWorkspaceUi) {
    val thread = state.threads.firstOrNull { it.id == sheet.threadId } ?: return
    TfAdaptiveSheet(onDismiss = { ui.onCloseSheet(sheet.id) }, dialogMaxWidth = 480.dp) { ThreadWorkspaceContent(state.projects, thread, sheet, ui) }
}

/**
 * Project mode: pick another project (or scratch), then Move. Scratch mode: confirm continuing in an empty folder. A refusal shows
 * the server's reason and allows another try; a [settled][WorkspaceMoveSheet.settled] failure only closes.
 */
@Composable
internal fun ThreadWorkspaceContent(projects: List<Project>, thread: ThreadSummary, sheet: WorkspaceMoveSheet, ui: ThreadWorkspaceUi) {
    val c = Tf.colors
    val busy = workspaceMoveKey(sheet.environmentId, thread.id) in ui.busy
    val scratchMode = sheet.mode == WorkspaceMoveMode.Scratch
    val choices = workspaceProjectChoices(projects, thread)
    val offersScratch = workspaceOffersScratch(projects, thread)
    // A project id, or SCRATCH_CHOICE; nothing is preselected (T3).
    var picked by rememberSaveable(sheet.id) { mutableStateOf<String?>(null) }
    val target: ThreadWorkspaceTarget? = when {
        scratchMode || (picked == SCRATCH_CHOICE && offersScratch) -> ThreadWorkspaceTarget.Scratch
        else -> choices.firstOrNull { it.project.id == picked && it.selectable }?.let { ThreadWorkspaceTarget.Project(it.project.id) }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp).testTag("thread-workspace"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (scratchMode) tr("Continue without project", "无项目继续") else tr("Change project", "更改项目"), style = MaterialTheme.typography.titleMedium)
        Text(if (scratchMode) tr("This thread will continue in an empty folder. Its conversation stays here.", "此对话将在空目录中继续，对话记录会保留。")
            else tr("The conversation stays with the thread. Files stay in their current folder.", "对话记录会保留在当前对话中，文件仍留在原目录。"), style = MaterialTheme.typography.bodySmall, color = c.muted)
        if (!scratchMode) {
            thread.workspaceCwd(projects.firstOrNull { it.id == thread.projectId })?.let { cwd ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("Current folder", "当前目录"), style = TrefoilType.meta, color = c.muted)
                    Text(cwd, style = TrefoilType.mono, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Move to", "迁移到"), style = TrefoilType.meta, color = c.muted)
                choices.forEach { choice ->
                    WorkspaceChoiceRow(choice.project.title, choice.project.path.takeIf { it.isNotBlank() }, badge = if (choice.current) tr("Current", "当前") else null,
                        selected = picked == choice.project.id && choice.selectable, enabled = !busy && !sheet.settled && choice.selectable,
                        tag = "workspace-project:${choice.project.id}") { picked = choice.project.id }
                }
                if (offersScratch) WorkspaceChoiceRow(tr("Scratch", "临时工作区"), tr("An empty folder, outside any project", "位于任何项目之外的空目录"), badge = null, pathDetail = false, selected = picked == SCRATCH_CHOICE,
                    enabled = !busy && !sheet.settled, tag = "workspace-scratch") { picked = SCRATCH_CHOICE }
            }
        }
        sheet.error?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("workspace-error"), style = MaterialTheme.typography.bodySmall, color = c.red) }
        Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!sheet.settled) {
                val label = when { busy -> tr("Moving…", "正在迁移…"); scratchMode -> tr("Continue", "继续"); else -> tr("Move thread", "迁移对话") }
                WorkspaceButton(label, { target?.let { ui.onMove(sheet.id, it) } }, enabled = ui.canMove && !busy && target != null, primary = true)
            }
            WorkspaceButton(if (sheet.settled) tr("Close", "关闭") else tr("Cancel", "取消"), { ui.onCloseSheet(sheet.id) }, enabled = true, primary = sheet.settled)
        }
    }
}

private const val SCRATCH_CHOICE = "\u0000scratch"

@Composable
private fun WorkspaceChoiceRow(label: String, detail: String?, badge: String?, pathDetail: Boolean = true, selected: Boolean, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val c = Tf.colors
    val shape = RoundedCornerShape(12.dp)
    Surface(onClick = onClick, enabled = enabled, shape = shape, color = if (selected) c.accentSoft else c.s2, contentColor = c.text,
        border = BorderStroke(1.dp, if (selected) c.accent else c.line),
        modifier = Modifier.fillMaxWidth().alpha(if (enabled || selected) 1f else .55f).focusRing(shape).handPointer(enabled).testTag(tag).semantics { this.selected = selected; role = Role.RadioButton }) {
        Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                detail?.let {
                    Text(it, style = if (pathDetail) TrefoilType.mono else MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 1,
                        overflow = if (pathDetail) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis)
                }
            }
            badge?.let { Text(it, style = TrefoilType.meta, color = c.muted) }
            if (selected) Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent)
        }
    }
}

@Composable
private fun WorkspaceButton(label: String, onClick: () -> Unit, enabled: Boolean, primary: Boolean, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val shape = RoundedCornerShape(20.dp)
    Surface(onClick = onClick, enabled = enabled, shape = shape, color = if (primary) c.accent else c.s2, contentColor = if (primary) c.onAccent else c.text,
        border = if (primary) null else BorderStroke(1.dp, c.line),
        modifier = modifier.alpha(if (enabled) 1f else .4f).focusRing(shape).handPointer(enabled).semantics { role = Role.Button }) {
        Box(Modifier.height(40.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
