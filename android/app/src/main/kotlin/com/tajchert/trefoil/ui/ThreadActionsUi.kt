/* Thread references and action semantics adapted from T3 Code mobile (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.INDEFINITE_SNOOZE_UNTIL
import com.tajchert.trefoil.core.session.ThreadInteractionMode
import com.tajchert.trefoil.core.session.canSnoozeThread
import com.tajchert.trefoil.core.session.parseInteractionMode
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.platform.PlatformSnoozeDateTimeDialog
import java.net.URLEncoder
import java.time.*
import kotlinx.coroutines.launch

internal fun threadCopyReference(target: ThreadTarget): String {
    fun segment(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace(".", "%2E").replace("*", "%2A")
    return "https://app.t3.codes/threads/${segment(target.environmentId)}/${segment(target.threadId)}"
}

internal fun selectedThreadActionsVisible(wide: Boolean, showThread: Boolean, draft: ThreadDraft?, threadId: String?): Boolean =
    (wide || showThread) && draft == null && threadId != null

/** Settling the open thread from its header returns a single-pane layout to the thread list; two panes already show it. */
internal fun settleLeavesConversation(action: ThreadAction, twoPane: Boolean): Boolean = action == ThreadAction.Settle && !twoPane

/** Threads can be written at all: a live, idle connection that may operate them. */
internal fun threadsWritable(state: ClientState): Boolean =
    state.canWriteThreads && state.connection == ConnectionStatus.Connected && !state.busy

internal fun threadRowWritable(state: ClientState, thread: ThreadSummary): Boolean =
    threadsWritable(state) && thread.deletedAt == null && !thread.archived && thread.archivedAt == null

/** Reusable snooze duration presets shared by single-thread and bulk actions. */
internal enum class SnoozePreset { OneHour, TomorrowMorning, OneWeek, Indefinite }

internal fun snoozePresetUntil(
    preset: SnoozePreset,
    now: ZonedDateTime = ZonedDateTime.now(),
): String = when (preset) {
    SnoozePreset.OneHour -> now.plusHours(1).toInstant().toString()
    SnoozePreset.TomorrowMorning -> now.toLocalDate().plusDays(1).atTime(9, 0).atZone(now.zone).toInstant().toString()
    SnoozePreset.OneWeek -> now.plusWeeks(1).toInstant().toString()
    SnoozePreset.Indefinite -> INDEFINITE_SNOOZE_UNTIL
}

/** Overflow button for a thread (conversation header). List rows open [ThreadActionsDropdown] on long-press instead. */
@Composable
internal fun ThreadActionsMenu(
    state: ClientState, thread: ThreadSummary, onOpenAgents: (() -> Unit)? = null, onOpenChanges: (() -> Unit)? = null,
    /** Items the shell demotes from a narrow conversation header, shown first; call `close` before acting. */
    leadingItems: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
    /** Opens "Continue on another machine"; null hides the item (the thread cannot be moved from here now). */
    onContinueElsewhere: (() -> Unit)? = null,
    /** Opens "Change project" (`threads.moveWorkspace`); null hides the item (unsupported, not writable now, or the thread is not eligible). */
    onChangeProject: (() -> Unit)? = null,
    /** Opens the workspace Files browser; null hides the item (no workspace root, or the browser is unavailable). */
    onOpenFiles: (() -> Unit)? = null,
    /** Exports the active conversation to Markdown; null falls back to built-in export when viewing the active thread. */
    onExportMarkdown: (() -> Unit)? = null,
    onAction: (ThreadTarget, ThreadAction, String?) -> Unit,
) {
    val environmentId = state.environment?.id ?: return
    key(environmentId, thread.id) {
        var open by remember { mutableStateOf(false) }
        Box {
            TfIconButton(TfIcons.More, tr("Thread actions for ${thread.title}", "${thread.title} 的对话操作"), { open = true }, iconSize = 22.dp, tooltip = tr("Thread actions", "对话操作"))
            ThreadActionsDropdown(state, thread, onAction, open, { open = it }, onOpenAgents = onOpenAgents, onOpenChanges = onOpenChanges, leadingItems = leadingItems, onContinueElsewhere = onContinueElsewhere, onChangeProject = onChangeProject, onOpenFiles = onOpenFiles, onExportMarkdown = onExportMarkdown)
        }
    }
}

/** Thread action menu plus its rename/snooze dialogs, anchored to the caller's enclosing Box. */
@Composable
internal fun ThreadActionsDropdown(
    state: ClientState, thread: ThreadSummary, onAction: (ThreadTarget, ThreadAction, String?) -> Unit,
    expanded: Boolean, onExpandedChange: (Boolean) -> Unit, offset: DpOffset = DpOffset.Zero,
    /** Opens the Agents sheet; null hides the item (no agents in the selected thread). */
    onOpenAgents: (() -> Unit)? = null,
    /** Opens the Changes screen; null hides the item (the selected thread has no checkpoints). */
    onOpenChanges: (() -> Unit)? = null,
    leadingItems: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
    onContinueElsewhere: (() -> Unit)? = null,
    onChangeProject: (() -> Unit)? = null,
    onOpenFiles: (() -> Unit)? = null,
    onExportMarkdown: (() -> Unit)? = null,
) {
    val environmentId = state.environment?.id ?: return
    val target = ThreadTarget(environmentId, thread.id)
    key(target) {
        var rename by rememberSaveable { mutableStateOf(false) }
        var title by rememberSaveable(thread.title) { mutableStateOf(thread.title) }
        var snooze by rememberSaveable { mutableStateOf(false) }
        var runtimeModeOpen by rememberSaveable { mutableStateOf(false) }
        var iconEditorOpen by rememberSaveable { mutableStateOf(false) }
        var confirmDelete by rememberSaveable { mutableStateOf(false) }
        var forking by remember(thread.id) { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val clipboard = LocalClipboardManager.current
        val defaultExportMarkdown = rememberThreadMarkdownExporter(state, thread)
        val canExportActiveThread = thread.id == state.selectedThreadId && state.messages.isNotEmpty()
        val exportMarkdownAction: (() -> Unit)? = onExportMarkdown ?: if (canExportActiveThread) ({ defaultExportMarkdown(); Unit }) else null
        val isArchived = thread.archived || thread.archivedAt != null
        val canManageDeleted = threadsWritable(state) && thread.deletedAt == null
        val writable = threadRowWritable(state, thread)
        val configured = writable && state.threadActionsConfigured
        fun close() = onExpandedChange(false)
        fun act(action: ThreadAction, value: String? = null) { close(); onAction(target, action, value) }
        TfDropdownMenu(expanded, { close() }, offset = offset) {
            if (leadingItems != null) { leadingItems { close() }; HorizontalDivider() }
            if (onOpenAgents != null) {
                DropdownMenuItem(text = { Text(tr("Agents", "代理")) }, leadingIcon = { Icon(TfIcons.Agents, null, Modifier.size(18.dp)) }, onClick = { close(); onOpenAgents() })
            }
            if (onOpenChanges != null) {
                DropdownMenuItem(text = { Text(tr("Changes", "变更")) }, leadingIcon = { Icon(TfIcons.Changes, null, Modifier.size(18.dp)) }, onClick = { close(); onOpenChanges() })
            }
            if (onOpenFiles != null) {
                DropdownMenuItem(text = { Text(tr("Files", "文件")) }, leadingIcon = { Icon(TfIcons.Folder, null, Modifier.size(18.dp)) }, onClick = { close(); onOpenFiles() })
            }
            if (onContinueElsewhere != null) {
                DropdownMenuItem(text = { Text(tr("Continue on another machine…", "在其他设备上继续…")) }, leadingIcon = { Icon(TfIcons.Laptop, null, Modifier.size(18.dp)) }, onClick = { close(); onContinueElsewhere() })
            }
            if (onChangeProject != null) {
                DropdownMenuItem(text = { Text(tr("Change project…", "更换项目…")) }, leadingIcon = { Icon(TfIcons.File, null, Modifier.size(18.dp)) }, onClick = { close(); onChangeProject() })
            }
            val extras = LocalConversationExtras.current
            val onForkThread = extras.onForkThread
            val hasForkableHistory = thread.latestUserMessageAt != null || thread.latestRunId != null || state.messages.any { it.role == "user" || it.role == "assistant" }
            val canForkThread = onForkThread != null && !thread.isProviderNativeSubagentThread() && thread.id == state.selectedThreadId && writable && state.canWrite && hasForkableHistory
            if (canForkThread) {
                DropdownMenuItem(
                    text = { Text(if (forking) tr("Forking…", "正在分叉…") else tr("Fork conversation", "分叉当前对话")) },
                    leadingIcon = { Icon(TfIcons.Fork, null, Modifier.size(18.dp), tint = Tf.colors.muted) },
                    enabled = !forking,
                    onClick = {
                        if (forking) return@DropdownMenuItem
                        close()
                        forking = true
                        scope.launch {
                            try { onForkThread.invoke(null) } finally { forking = false }
                        }
                    },
                )
            }
            val onSetRuntimeMode = extras.onSetRuntimeMode
            val canSetRuntimeMode = onSetRuntimeMode != null && thread.id == state.selectedThreadId
            if (canSetRuntimeMode) {
                val currentRuntimeMode = state.selectedRuntimeMode
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(tr("Permissions", "运行权限"))
                            Text(
                                currentRuntimeMode?.label ?: tr("Not set", "未设置"),
                                style = MaterialTheme.typography.labelSmall,
                                color = Tf.colors.muted,
                            )
                        }
                    },
                    leadingIcon = { Icon(currentRuntimeMode?.icon ?: TfIcons.Shield, null, Modifier.size(18.dp), tint = Tf.colors.muted) },
                    enabled = writable && state.canWrite,
                    onClick = { close(); runtimeModeOpen = true },
                )
            }
            val onSetInteractionMode = extras.onSetInteractionMode
            val canTogglePlan = onSetInteractionMode != null && thread.id == state.selectedThreadId
            if (canTogglePlan) {
                val isPlan = parseInteractionMode(thread.interactionMode) == ThreadInteractionMode.Plan
                val nextMode = if (isPlan) ThreadInteractionMode.Default else ThreadInteractionMode.Plan
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(tr("Plan mode", "计划模式"))
                            Text(
                                if (isPlan) tr("Active · tap to switch to default", "已开启 · 点击切回默认") else tr("Default · tap to plan before editing", "默认模式 · 点击开启先规划再执行"),
                                style = MaterialTheme.typography.labelSmall,
                                color = Tf.colors.muted,
                            )
                        }
                    },
                    leadingIcon = { Icon(TfIcons.Reasoning, null, Modifier.size(18.dp), tint = if (isPlan) Tf.colors.accent else Tf.colors.muted) },
                    trailingIcon = if (isPlan) ({ Icon(TfIcons.Check, tr("Enabled", "已开启"), Modifier.size(18.dp), tint = Tf.colors.accent) }) else null,
                    enabled = writable && state.canWrite,
                    onClick = { close(); onSetInteractionMode.invoke(nextMode.wire) },
                )
            }
            DropdownMenuItem(
                text = { Text(tr("Custom icon", "自定义图标")) },
                leadingIcon = { Icon(TfIcons.Sparkle, null, Modifier.size(18.dp), tint = Tf.colors.muted) },
                onClick = { close(); iconEditorOpen = true },
            )
            HorizontalDivider()
            DropdownMenuItem(text = { Text(if (thread.settledOverride == "settled") tr("Un-settle", "恢复对话") else tr("Settle", "结束对话")) }, enabled = writable,
                onClick = { act(if (thread.settledOverride == "settled") ThreadAction.Unsettle else ThreadAction.Settle) })
            DropdownMenuItem(text = { Text(if (thread.pinnedAt != null) tr("Unpin", "取消置顶") else tr("Pin", "置顶")) }, enabled = configured,
                onClick = { act(if (thread.pinnedAt != null) ThreadAction.Unpin else ThreadAction.Pin) })
            DropdownMenuItem(text = { Text(tr("Rename", "重命名")) }, enabled = writable, onClick = { close(); rename = true })
            DropdownMenuItem(text = { Text(tr("Regenerate title", "AI 重新生成标题")) }, enabled = writable, onClick = { act(ThreadAction.RegenerateTitle) })
            val sleeping = runCatching { Instant.parse(thread.snoozedUntil).isAfter(Instant.now()) }.getOrDefault(false)
            DropdownMenuItem(text = { Text(if (sleeping) tr("Wake", "唤醒") else tr("Snooze…", "延后…")) }, enabled = configured && (sleeping || canSnoozeThread(thread)),
                onClick = { if (sleeping) act(ThreadAction.Wake) else { close(); snooze = true } })
            if (thread.canMarkUnread()) {
                DropdownMenuItem(
                    text = { Text(tr("Mark unread", "标为未读")) },
                    leadingIcon = { Icon(TfIcons.EyeOff, null, Modifier.size(18.dp), tint = Tf.colors.muted) },
                    enabled = writable,
                    onClick = { act(ThreadAction.MarkUnread) },
                )
            }
            DropdownMenuItem(
                text = { Text(if (isArchived) tr("Unarchive", "取消归档") else tr("Archive", "归档")) },
                enabled = canManageDeleted,
                onClick = { act(if (isArchived) ThreadAction.Unarchive else ThreadAction.Archive) },
            )
            HorizontalDivider()
            if (exportMarkdownAction != null) {
                DropdownMenuItem(
                    text = { Text(tr("Export as Markdown", "导出为 Markdown")) },
                    leadingIcon = { Icon(TfIcons.File, null, Modifier.size(18.dp), tint = Tf.colors.muted) },
                    onClick = { close(); exportMarkdownAction() },
                )
            }
            DropdownMenuItem(text = { Text(tr("Copy thread", "复制对话")) }, onClick = { clipboard.setText(AnnotatedString(threadCopyReference(target))); close() })
            DropdownMenuItem(text = { Text(tr("Copy thread ID", "复制对话 ID")) }, onClick = { clipboard.setText(AnnotatedString(target.threadId)); close() })
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(tr("Delete thread…", "删除对话…"), color = Tf.colors.red) },
                enabled = canManageDeleted,
                onClick = { close(); confirmDelete = true },
            )
        }
        if (runtimeModeOpen && LocalConversationExtras.current.onSetRuntimeMode != null) {
            val currentMode = state.selectedRuntimeMode
            val setRuntime = LocalConversationExtras.current.onSetRuntimeMode
            AlertDialog(
                onDismissRequest = { runtimeModeOpen = false },
                title = { Text(tr("Permissions", "运行权限")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        allowedRuntimeModes(state.selectedModel).forEach { option ->
                            val selected = option == currentMode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = writable && state.canWrite) {
                                        runtimeModeOpen = false
                                        setRuntime?.invoke(option)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(option.icon, null, Modifier.size(18.dp), tint = if (selected) Tf.colors.accent else Tf.colors.muted)
                                Column(Modifier.weight(1f)) {
                                    Text(option.label, style = MaterialTheme.typography.bodyMedium, color = Tf.colors.text)
                                    Text(option.description, style = MaterialTheme.typography.labelSmall, color = Tf.colors.muted)
                                }
                                if (selected) Icon(TfIcons.Check, tr("Selected", "已选择"), Modifier.size(18.dp), tint = Tf.colors.accent)
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { runtimeModeOpen = false }) { Text(tr("Cancel", "取消")) } },
            )
        }
        if (iconEditorOpen) {
            val fallbackProjectTitle = state.projects.firstOrNull { it.id == thread.projectId }?.title ?: "?"
            ThreadIconEditorDialog(
                environmentId = environmentId,
                threadId = thread.id,
                threadTitle = thread.title,
                fallbackProjectTitle = fallbackProjectTitle,
                onDismiss = { iconEditorOpen = false },
            )
        }
        if (confirmDelete) DeleteThreadConfirmDialog(
            threadTitle = thread.title.ifBlank { tr("Untitled conversation", "无标题对话") },
            busy = state.busy,
            onDismiss = { confirmDelete = false },
            onConfirm = { confirmDelete = false; onAction(target, ThreadAction.Delete, null) },
        )
        if (rename) RenameThreadDialog(title, { title = it }, enabled = writable, onDismiss = { rename = false }) { rename = false; act(ThreadAction.Rename, title) }
        if (snooze) SnoozeDialog(tr("Snooze thread", "延后对话"), enabled = configured, onDismiss = { snooze = false }) { until -> act(ThreadAction.Snooze, until) }
    }
}

@Composable
internal fun RenameThreadDialog(title: String, onTitleChange: (String) -> Unit, enabled: Boolean, onDismiss: () -> Unit, onSave: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Tf.colors.sheet,
        shape = RoundedCornerShape(28.dp),
        title = { Text(tr("Rename thread", "重命名对话")) },
        text = {
            OutlinedTextField(title, onTitleChange, label = { Text(tr("Title", "标题")) }, singleLine = true)
        },
        confirmButton = { TextButton(enabled = enabled && title.isNotBlank(), onClick = onSave) { Text(tr("Save", "保存")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "取消")) } },
    )
}

/** Snooze presets, indefinitely or a picked date and time; [onSnooze] receives the instant after [onDismiss]. */
@Composable
internal fun SnoozeDialog(heading: String, enabled: Boolean, onDismiss: () -> Unit, onSnooze: (String) -> Unit) {
    var customSnooze by rememberSaveable { mutableStateOf(false) }
    fun choose(until: String) { onDismiss(); onSnooze(until) }
    if (!customSnooze) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = Tf.colors.sheet,
            shape = RoundedCornerShape(28.dp),
            title = { Text(heading) },
            text = {
                Column {
                    val now = ZonedDateTime.now()
                    listOf(
                        tr("For one hour", "1 小时后") to SnoozePreset.OneHour,
                        tr("Tomorrow at 9 AM", "明天上午 9 点") to SnoozePreset.TomorrowMorning,
                        tr("In one week", "1 周后") to SnoozePreset.OneWeek,
                        tr("Indefinitely", "无限期") to SnoozePreset.Indefinite,
                    ).forEach { (label, preset) ->
                        TextButton(enabled = enabled, onClick = { choose(snoozePresetUntil(preset, now)) }) { Text(label) }
                    }
                    TextButton(enabled = enabled, onClick = { customSnooze = true }) {
                        Text(tr("Custom date and time…", "自定义日期和时间…"))
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "取消")) } },
        )
    } else {
        val nowMillis = remember { System.currentTimeMillis() }
        PlatformSnoozeDateTimeDialog(
            initialMillis = nowMillis,
            minMillis = nowMillis,
            onDismiss = {
                customSnooze = false
                onDismiss()
            },
            onConfirm = { millis ->
                customSnooze = false
                choose(Instant.ofEpochMilli(millis).toString())
            },
        )
    }
}
