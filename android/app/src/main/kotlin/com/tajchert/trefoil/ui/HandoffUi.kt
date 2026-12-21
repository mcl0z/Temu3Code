/* Thread handoff UI adapted from T3 Code mobile `features/threads/{ThreadHandoffCard,HandoffRequestCard,ThreadHandoffSheet,
 * useHandoffProject}.tsx` and `thread-handoff-row.tsx` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.HandoffProjectChoice
import com.tajchert.trefoil.core.model.HandoffRequest
import com.tajchert.trefoil.core.model.HandoffRequestDisplay
import com.tajchert.trefoil.core.model.HandoffState
import com.tajchert.trefoil.core.model.ThreadHandoff
import com.tajchert.trefoil.core.model.ThreadHandoffOption
import com.tajchert.trefoil.core.model.display
import com.tajchert.trefoil.core.model.handoffProject
import com.tajchert.trefoil.core.model.defaultHandoffTarget
import com.tajchert.trefoil.core.model.handoffRequestTarget
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

/** A `threadHandoff.options` read for one thread, as the cards and the sheet see it. */
sealed interface HandoffOptionsLoad {
    data object Loading : HandoffOptionsLoad
    data class Loaded(val options: List<ThreadHandoffOption>) : HandoffOptionsLoad
    data class Failed(val message: String) : HandoffOptionsLoad
}

/**
 * Thread moves as the conversation sees them. [canMove]: the server can move threads (`threadImport`), this session may
 * operate and writes are allowed now; without it the cards only show state, with [blockedReason] when one applies. [options] are `threadHandoff.options` reads by
 * thread id ([onLoadOptions] starts one). [busy] holds the keys of answers in flight ([handoffBusyKey]); each is sent once.
 * [machineNames]: saved machines by environment id, to name a machine and to open a moved thread there ([onOpenThere]).
 */
@Immutable
class HandoffUi(
    val canMove: Boolean = false,
    val blockedReason: String? = null,
    val options: Map<String, HandoffOptionsLoad> = emptyMap(),
    val busy: Set<String> = emptySet(),
    val machineNames: Map<String, String> = emptyMap(),
    val onLoadOptions: (threadId: String) -> Unit = {},
    val onStart: (threadId: String, environmentId: String, projectId: String?, turnItemId: String?) -> Unit = { _, _, _, _ -> },
    val onCancel: (threadId: String, turnItemId: String?) -> Unit = { _, _ -> },
    val onOpenThere: (environmentId: String, threadId: String) -> Unit = { _, _ -> },
    /** Opens "Continue on another machine" for the selected thread ("Try again" after a failed move). */
    val onContinueElsewhere: () -> Unit = {},
    /** The thread "Continue on another machine" is open for, and its last failure. */
    val sheetThreadId: String? = null,
    val sheetError: String? = null,
    val onCloseSheet: () -> Unit = {},
    /** The selected thread when it was moved here over a limited link and awaits a take-over; [canAdopt] allows it now, else [adoptBlockedReason]. */
    val adoption: ThreadAdoption? = null,
    val canAdopt: Boolean = false,
    val adoptBlockedReason: String? = null,
    val onAdopt: (environmentId: String, threadId: String) -> Unit = { _, _ -> },
    /** Navigates directly to Settings → Linked machines (`PeerLinks`) so the user can link devices inside Temu3Code. */
    val onManagePeerLinks: (() -> Unit)? = null,
)

/**
 * A thread on [environmentId] moved here over a link below full access: [origin] is the machine it came from, [error] the last
 * refused take-over. [inFlight]: a take-over is being sent; [uncertain]: one may have gone through, checked against the next fresh
 * list of threads before another can be sent.
 */
@Immutable
data class ThreadAdoption(val environmentId: String, val threadId: String, val origin: String, val error: String? = null,
    val inFlight: Boolean = false, val uncertain: Boolean = false)

/** The [HandoffUi.busy] key of a thread's move (start or keep here) or of an answer to its request [turnItemId]. */
internal fun handoffBusyKey(threadId: String, turnItemId: String? = null): String = if (turnItemId == null) "thread:$threadId" else "request:$threadId:$turnItemId"

/**
 * The selected thread's move, above the composer (`Pending`, `Failed`) or in its place (`Departing`, `Departed`, which take no
 * messages). A dismissed failure stays hidden until another move fails.
 */
@Composable
internal fun ThreadHandoffBar(handoff: ThreadHandoff, threadId: String, ui: HandoffUi) {
    var dismissed by rememberSaveable(threadId) { mutableStateOf<String?>(null) }
    if (handoff.state == HandoffState.Failed && dismissed == handoff.handoffId) return
    val layout = LocalConversationLayout.current
    val content: @Composable (Modifier) -> Unit = { modifier -> ThreadHandoffCard(handoff, threadId, ui, onDismiss = { dismissed = handoff.handoffId }, modifier) }
    if (layout.wide) ReadingDock(top = 4.dp, bottom = if (handoff.closes) 16.dp else 4.dp) { content(Modifier) }
    else content(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = if (handoff.closes) 16.dp else 4.dp))
}

private val ThreadHandoff.closes: Boolean get() = state == HandoffState.Departing || state == HandoffState.Departed

@Composable
internal fun ThreadHandoffCard(handoff: ThreadHandoff, threadId: String, ui: HandoffUi, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val machine = handoff.label
    val busy = handoffBusyKey(threadId) in ui.busy
    val title = when (handoff.state) {
        HandoffState.Pending -> tr("Moving to $machine when this turn ends", "当前轮次结束后将迁移至 $machine")
        HandoffState.Departing -> tr("Moving to $machine…", "正在迁移至 $machine…")
        HandoffState.Departed -> tr("This thread continues on $machine", "此对话已在 $machine 上继续")
        HandoffState.Failed -> tr("Could not move to $machine", "无法迁移至 $machine")
    }
    val detail = when (handoff.state) {
        HandoffState.Pending -> tr("Sending a message keeps it here instead.", "若现在发送消息，对话将留在当前设备。")
        HandoffState.Departed -> if (handoff.environmentId in ui.machineNames && handoff.threadId != null) tr("This copy is read-only.", "此副本为只读。")
            else tr("This copy is read-only. Add $machine in Temu3Code to follow it there.", "此副本为只读。请在 Temu3Code 中添加 $machine 以继续查看。")
        HandoffState.Failed -> handoff.lastError
        HandoffState.Departing -> null
    }
    Surface(modifier.fillMaxWidth().testTag("thread-handoff:${handoff.state.name.lowercase()}"), shape = RoundedCornerShape(16.dp), color = c.s1, contentColor = c.text, border = BorderStroke(1.dp, c.line)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (handoff.state == HandoffState.Departing) WorkingSpinner(size = 14.dp)
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = if (handoff.state == HandoffState.Failed) c.red else c.text)
            }
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.muted) }
            when (handoff.state) {
                HandoffState.Pending -> if (ui.canMove) HandoffButton(tr("Keep it here", "留在此处"), { ui.onCancel(threadId, null) }, enabled = !busy, primary = false)
                HandoffState.Departed -> {
                    val target = handoff.threadId
                    if (target != null && handoff.environmentId in ui.machineNames) HandoffButton(tr("Open on $machine", "在 $machine 上打开"), { ui.onOpenThere(handoff.environmentId, target) }, enabled = true, primary = true)
                }
                HandoffState.Failed -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ui.canMove) HandoffButton(tr("Try again", "重试"), ui.onContinueElsewhere, enabled = !busy, primary = true)
                    HandoffButton(tr("Dismiss", "关闭"), onDismiss, enabled = true, primary = false)
                }
                HandoffState.Departing -> Unit
            }
        }
    }
}

/**
 * A thread moved here over a limited link (T3 `AdoptMovedThread`), above the composer: its agent stays limited to what that link
 * started until someone who may run agents here takes it over. "Take over" is disabled while disconnected or stale, and the
 * server's reason shows here when it refuses.
 */
@Composable
internal fun AdoptThreadBar(adoption: ThreadAdoption, ui: HandoffUi) {
    val layout = LocalConversationLayout.current
    if (layout.wide) ReadingDock(top = 4.dp, bottom = 4.dp) { AdoptThreadCard(adoption, ui) }
    else AdoptThreadCard(adoption, ui, Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp))
}

@Composable
internal fun AdoptThreadCard(adoption: ThreadAdoption, ui: HandoffUi, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val busy = adoption.inFlight
    val origin = adoption.origin.ifBlank { tr("the machine it came from", "原设备") }
    Surface(modifier.fillMaxWidth().testTag("thread-adopt"), shape = RoundedCornerShape(16.dp), color = c.s1, contentColor = c.text, border = BorderStroke(1.dp, c.line)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("This thread was moved here over a limited link", "此对话通过受限连接迁移至此"), style = MaterialTheme.typography.titleSmall)
            Text(tr("Its agent can change only what $origin started here and cannot use this machine's links, until you take it over.", "在您接管前，代理仅能修改由 $origin 在此发起的内容，且无法使用本机的连接。"),
                style = MaterialTheme.typography.bodySmall, color = c.muted)
            adoption.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.red) }
            if (adoption.uncertain) Text(tr("Checking whether it was taken over…", "正在检查是否已接管…"), style = MaterialTheme.typography.bodySmall, color = c.muted)
            else if (!ui.canAdopt) ui.adoptBlockedReason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.muted) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HandoffButton(if (busy) tr("Taking over…", "正在接管…") else tr("Take over", "接管"), { ui.onAdopt(adoption.environmentId, adoption.threadId) },
                    enabled = ui.canAdopt && !busy && !adoption.uncertain, primary = true)
                if (busy) WorkingSpinner(size = 14.dp)
            }
        }
    }
}

/**
 * An agent's ask to move its thread (`handoff_request`): pending, the user picks the machine (the agent's suggestion first)
 * and moves the thread, or declines; answered, one line. Only the thread that asked can answer ([HandoffRequest.inherited]).
 */
@Composable
internal fun HandoffRequestCard(request: HandoffRequest, ui: HandoffUi) {
    val c = Tf.colors
    when (val display = request.display()) {
        is HandoffRequestDisplay.Pending -> PendingHandoffRequest(request, ui)
        is HandoffRequestDisplay.PendingElsewhere, is HandoffRequestDisplay.Answered -> {
            val (icon, label) = when (display) {
                is HandoffRequestDisplay.PendingElsewhere -> TfIcons.Lock to display.label
                is HandoffRequestDisplay.Answered -> (if (display.accepted) TfIcons.Check else TfIcons.Close) to display.label
                else -> return
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).testTag("handoff-request:${request.itemId}"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null, Modifier.size(14.dp), tint = c.muted)
                Text(tr("Move this thread · $label", "迁移此对话 · $label"), Modifier.weight(1f), style = TrefoilType.meta, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun PendingHandoffRequest(request: HandoffRequest, ui: HandoffUi) {
    val c = Tf.colors
    val busy = handoffBusyKey(request.threadId, request.itemId) in ui.busy
    var picked by rememberSaveable(request.itemId) { mutableStateOf<String?>(null) }
    var pickedProject by rememberSaveable(request.itemId) { mutableStateOf<String?>(null) }
    val load = ui.options[request.threadId]
    // Re-keyed on a dropped read (reconnect) and on regaining writes, so a stale card loads again.
    if (ui.canMove) LaunchedEffect(request.itemId, load == null) { if (load == null) ui.onLoadOptions(request.threadId) }
    val options = (load as? HandoffOptionsLoad.Loaded)?.options.orEmpty()
    val target = handoffRequestTarget(options, picked ?: request.environmentId)
    val project = target?.let { handoffProject(it, pickedProject, request.environmentId, request.projectId) }
    Surface(Modifier.fillMaxWidth().testTag("handoff-request:${request.itemId}"), shape = RoundedCornerShape(16.dp), color = c.s1, contentColor = c.text, border = BorderStroke(1.dp, c.line)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel(tr("Needs you", "需要处理"), dot = c.amber)
            Text(tr("Move this thread to another machine?", "要将此对话迁移到另一台设备吗？"), style = MaterialTheme.typography.titleSmall)
            Text(tr("It moves with its conversation and its code, uncommitted changes included. This copy becomes read-only.", "迁移将包含对话记录及代码（含未提交的更改）。当前副本将变为只读。"), style = MaterialTheme.typography.bodySmall, color = c.muted)
            if (!ui.canMove) {
                val suggested = request.label?.let { tr("Suggested machine: $it.", "建议设备：$it。") }
                listOfNotNull(suggested, ui.blockedReason).joinToString(" ").takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.muted) }
                return@Column
            }
            HandoffTargetPicker(
                load = load,
                selected = target?.environmentId,
                enabled = !busy,
                onPick = { picked = it; pickedProject = null },
                onRetry = { ui.onLoadOptions(request.threadId) },
                onManagePeerLinks = ui.onManagePeerLinks,
            )
            if (target != null && target.projectSelectionRequired && request.projectId?.takeIf { target.environmentId == request.environmentId } == null)
                HandoffProjectPicker(target.projectChoices, pickedProject, enabled = !busy) { pickedProject = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HandoffButton(tr("Move", "迁移"), { if (target != null && project != null) ui.onStart(request.threadId, target.environmentId, project.projectId, request.itemId) },
                    enabled = !busy && target != null && project?.ready == true, primary = true)
                HandoffButton(tr("Not now", "暂不"), { ui.onCancel(request.threadId, request.itemId) }, enabled = !busy, primary = false)
            }
        }
    }
}

/** "Machine": the linked machines from `threadHandoff.options`; one that cannot take the thread shows why and is disabled. */
@Composable
internal fun HandoffTargetPicker(
    load: HandoffOptionsLoad?,
    selected: String?,
    enabled: Boolean,
    onPick: (String) -> Unit,
    onRetry: () -> Unit = {},
    onManagePeerLinks: (() -> Unit)? = null,
) {
    val c = Tf.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("Machine", "设备"), style = TrefoilType.meta, color = c.muted)
        when (load) {
            null, HandoffOptionsLoad.Loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkingSpinner(size = 14.dp); Text(tr("Asking linked machines…", "正在询问已关联设备…"), style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
            is HandoffOptionsLoad.Failed -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(load.message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.red)
                HandoffButton(tr("Try again", "重试"), onRetry, enabled = enabled, primary = false)
            }
            is HandoffOptionsLoad.Loaded -> if (load.options.isEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr(
                            "This machine has no linked machines yet. Link two saved machines directly in Settings → Linked machines.",
                            "当前设备还没有已互联的设备。可以直接前往「设置 → 设备互联」一键双向打通。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.muted,
                    )
                    if (onManagePeerLinks != null) {
                        HandoffButton(
                            label = tr("Open Linked machines", "前往设备互联"),
                            onClick = onManagePeerLinks,
                            enabled = enabled,
                            primary = true,
                        )
                    }
                }
            } else load.options.forEach { option ->
                HandoffChoiceRow(option.label, option.reason, option.environmentId == selected,
                    enabled = enabled && option.movable, tag = "handoff-target:${option.environmentId}") { onPick(option.environmentId) }
            }
        }
    }
}

/** "Choose a project": the target machine has no project for the thread's code yet, so the user picks one there. */
@Composable
internal fun HandoffProjectPicker(choices: List<HandoffProjectChoice>, selected: String?, enabled: Boolean, onPick: (String) -> Unit) {
    val c = Tf.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("Choose a project", "选择项目"), style = TrefoilType.meta, color = c.muted)
        if (choices.isEmpty()) Text(tr("That machine has no project to move the thread into.", "该设备上没有可迁入此对话的项目。"), style = MaterialTheme.typography.bodySmall, color = c.muted)
        choices.forEach { choice ->
            HandoffChoiceRow(choice.title, choice.workspaceRoot.takeIf { it.isNotBlank() }, choice.id == selected, enabled, tag = "handoff-project:${choice.id}") { onPick(choice.id) }
        }
    }
}

@Composable
internal fun HandoffChoiceRow(label: String, detail: String?, selected: Boolean, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val c = Tf.colors
    val shape = RoundedCornerShape(12.dp)
    Surface(onClick = onClick, enabled = enabled, shape = shape, color = if (selected) c.accentSoft else c.s2, contentColor = c.text,
        border = BorderStroke(1.dp, if (selected) c.accent else c.line),
        modifier = Modifier.fillMaxWidth().alpha(if (enabled || selected) 1f else .5f).focusRing(shape).handPointer(enabled).testTag(tag).semantics { this.selected = selected; role = Role.RadioButton }) {
        Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            if (selected) Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent)
        }
    }
}

/** Where a thread that moved from another machine picks up; what is above it happened there. */
@Composable
internal fun ThreadMovedDivider(fromMachine: String?, modifier: Modifier = Modifier) {
    val c = Tf.colors
    Row(modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp).testTag("thread-moved-divider"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(Modifier.weight(1f), color = c.line)
        Text(if (fromMachine != null) tr("Thread moved from $fromMachine", "对话已从 $fromMachine 迁入") else tr("Thread moved from another machine", "对话已从其他设备迁入"), style = TrefoilType.meta, color = c.muted, textAlign = TextAlign.Center, maxLines = 2)
        HorizontalDivider(Modifier.weight(1f), color = c.line)
    }
}

@Composable
internal fun HandoffButton(label: String, onClick: () -> Unit, enabled: Boolean, primary: Boolean, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val shape = RoundedCornerShape(20.dp)
    Surface(onClick = onClick, enabled = enabled, shape = shape, color = if (primary) c.accent else c.s2, contentColor = if (primary) c.onAccent else c.text,
        modifier = modifier.alpha(if (enabled) 1f else .4f).focusRing(shape).handPointer(enabled).semantics { role = Role.Button }) {
        Box(Modifier.height(40.dp).padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** "Continue on another machine" for [threadId]: pick a linked machine (and a project there when it asks), then Move. */
@Composable
internal fun ContinueElsewhereSheet(threadId: String, ui: HandoffUi) {
    TfAdaptiveSheet(onDismiss = ui.onCloseSheet, dialogMaxWidth = 480.dp) { ContinueElsewhereContent(threadId, ui) }
}

@Composable
internal fun ContinueElsewhereContent(threadId: String, ui: HandoffUi) {
    val c = Tf.colors
    val busy = handoffBusyKey(threadId) in ui.busy
    var picked by rememberSaveable(threadId) { mutableStateOf<String?>(null) }
    var pickedProject by rememberSaveable(threadId) { mutableStateOf<String?>(null) }
    val load = ui.options[threadId]
    val options = (load as? HandoffOptionsLoad.Loaded)?.options.orEmpty()
    val target = picked?.let { id -> options.firstOrNull { it.environmentId == id && it.movable } } ?: defaultHandoffTarget(options, null)
    val project = target?.let { handoffProject(it, pickedProject) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp).testTag("continue-elsewhere"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Continue on another machine", "在其他设备上继续"), style = MaterialTheme.typography.titleMedium)
        Text(tr("The thread moves with its conversation and its code, uncommitted changes included. This copy becomes read-only.", "此对话将连同聊天记录与代码（含未提交的更改）一起迁移。当前副本将变为只读。"),
            style = MaterialTheme.typography.bodySmall, color = c.muted)
        HandoffTargetPicker(
            load = load,
            selected = target?.environmentId,
            enabled = !busy,
            onPick = { picked = it; pickedProject = null },
            onRetry = { ui.onLoadOptions(threadId) },
            onManagePeerLinks = ui.onManagePeerLinks,
        )
        if (target != null && target.projectSelectionRequired) HandoffProjectPicker(target.projectChoices, pickedProject, enabled = !busy) { pickedProject = it }
        ui.sheetError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.red) }
        Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HandoffButton(if (busy) tr("Moving…", "正在迁移…") else tr("Move", "迁移"), { if (target != null && project != null) ui.onStart(threadId, target.environmentId, project.projectId, null) },
                enabled = ui.canMove && !busy && target != null && project?.ready == true, primary = true)
            HandoffButton(tr("Cancel", "取消"), ui.onCloseSheet, enabled = true, primary = false)
        }
    }
}
