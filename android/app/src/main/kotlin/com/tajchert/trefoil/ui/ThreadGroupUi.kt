package com.tajchert.trefoil.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ThreadGroup
import com.tajchert.trefoil.core.model.threadGroupName
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import java.util.UUID

/** Returns the existing group matching [name] (case-insensitive), or a fresh one with [newId]. */
internal fun threadGroupNamed(listed: List<ThreadGroup>, name: String, newId: String): ThreadGroup =
    listed.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: ThreadGroup(id = newId, name = name)

/** Overflow menu for a thread group heading (supports bulk pin/settle/snooze actions alongside customize, rename, and ungroup). */
@Composable
internal fun ThreadGroupMenu(
    heading: String,
    enabled: Boolean,
    onRename: () -> Unit,
    onUngroup: () -> Unit,
    onEdit: (() -> Unit)? = null,
    actions: GroupHeadingMenu? = null,
    configured: Boolean = enabled,
    onPin: (() -> Unit)? = null,
    onSettle: (() -> Unit)? = null,
    onSnooze: (() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TfIconButton(
            icon = TfIcons.More,
            label = tr("Group actions for $heading", "分组“$heading”的操作"),
            onClick = { open = true },
            modifier = Modifier.tactileSpringPress(pressedScale = 0.92f),
            iconSize = 18.dp,
            tint = Tf.colors.muted,
            tooltip = tr("Group actions", "分组操作"),
        )
        TfDropdownMenu(open, { open = false }) {
            ThreadGroupMenuItems(
                actions = actions ?: GroupHeadingMenu(null, null, null),
                enabled = enabled,
                configured = configured,
                close = { open = false },
                onPin = onPin,
                onSettle = onSettle,
                onSnooze = onSnooze,
                onEdit = onEdit,
                onRename = onRename,
                onUngroup = onUngroup,
            )
        }
    }
}

/** The group heading menu items; split out so previews and callers can render them without a popup. */
@Composable
internal fun ThreadGroupMenuItems(
    actions: GroupHeadingMenu,
    enabled: Boolean,
    configured: Boolean,
    close: () -> Unit,
    onPin: (() -> Unit)? = null,
    onSettle: (() -> Unit)? = null,
    onSnooze: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onRename: () -> Unit,
    onUngroup: () -> Unit,
) {
    val c = Tf.colors
    val pinLabel = actions.pin.takeIf { onPin != null }
    val settleLabel = actions.settle.takeIf { onSettle != null }
    val snoozeLabel = actions.snooze.takeIf { onSnooze != null }
    pinLabel?.let { label ->
        DropdownMenuItem(
            text = { Text(label) },
            leadingIcon = { Icon(if (label.startsWith("Unpin") || label.startsWith("取消")) TfIcons.PinOff else TfIcons.Pin, null, Modifier.size(16.dp)) },
            enabled = configured,
            onClick = { close(); onPin?.invoke() },
        )
    }
    settleLabel?.let { label ->
        DropdownMenuItem(
            text = { Text(label) },
            leadingIcon = { Icon(TfIcons.Settled, null, Modifier.size(16.dp)) },
            enabled = enabled,
            onClick = { close(); onSettle?.invoke() },
        )
    }
    snoozeLabel?.let { label ->
        DropdownMenuItem(
            text = { Text(label) },
            leadingIcon = { Icon(TfIcons.Clock, null, Modifier.size(16.dp)) },
            enabled = configured,
            onClick = { close(); onSnooze?.invoke() },
        )
    }
    if (pinLabel != null || settleLabel != null || snoozeLabel != null) {
        HorizontalDivider(color = c.line.copy(alpha = 0.6f))
    }
    if (onEdit != null) {
        DropdownMenuItem(
            text = { Text(tr("Customize group…", "自定义分组…")) },
            enabled = enabled,
            onClick = { close(); onEdit() },
        )
    }
    DropdownMenuItem(
        text = { Text(tr("Rename group", "重命名分组")) },
        enabled = enabled,
        onClick = { close(); onRename() },
    )
    DropdownMenuItem(
        text = { Text(tr("Ungroup", "解散分组"), color = c.red) },
        enabled = enabled,
        onClick = { close(); onUngroup() },
    )
}

/**
 * Adaptive sheet for assigning selected thread(s) to an existing group or creating a new group.
 * Tapping an existing row selects that exact group instance; submitting a typed name joins a
 * case-insensitive match or starts a new group.
 */
@Composable
internal fun AddToGroupDialog(
    groups: List<ThreadGroup>,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onPick: (ThreadGroup) -> Unit,
    memberCounts: Map<String, Int> = emptyMap(),
) {
    val c = Tf.colors
    var name by rememberSaveable { mutableStateOf("") }
    val validName = threadGroupName(name)
    TfAdaptiveSheet(onDismiss = onDismiss, dialogMaxWidth = 440.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                tr("Add to group", "加入分组"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
            )
            Box(Modifier.weight(1f, fill = false)) {
                AddToGroupContent(
                    groups = groups,
                    enabled = enabled,
                    name = name,
                    onNameChange = { name = it },
                    onPick = onPick,
                    memberCounts = memberCounts,
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    color = c.s2,
                    contentColor = c.text,
                    modifier = Modifier
                        .weight(1f)
                        .tactileSpringPress(pressedScale = 0.96f)
                        .focusRing(RoundedCornerShape(14.dp))
                        .handPointer(),
                ) {
                    Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                        Text(tr("Cancel", "取消"), style = MaterialTheme.typography.labelLarge)
                    }
                }
                Button(
                    enabled = enabled && validName != null,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = c.accent,
                        contentColor = c.onAccent,
                        disabledContainerColor = c.s2,
                        disabledContentColor = c.muted,
                    ),
                    modifier = Modifier
                        .weight(1.4f)
                        .heightIn(min = 44.dp)
                        .tactileSpringPress(enabled = enabled && validName != null, pressedScale = 0.96f),
                    onClick = {
                        validName?.let { onPick(threadGroupNamed(groups, it, UUID.randomUUID().toString())) }
                    },
                ) {
                    Text(tr("Add to group", "创建并加入"), fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

/** Body of [AddToGroupDialog], split out so previews and embedded pickers can render it directly. */
@Composable
internal fun AddToGroupContent(
    groups: List<ThreadGroup>,
    enabled: Boolean,
    name: String,
    onNameChange: (String) -> Unit,
    onPick: (ThreadGroup) -> Unit,
    memberCounts: Map<String, Int> = emptyMap(),
) {
    val c = Tf.colors
    val trimmed = name.trim()
    val filtered = remember(groups, trimmed) {
        if (trimmed.isEmpty()) groups else groups.filter { it.name.contains(trimmed, ignoreCase = true) }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { onNameChange(it.take(80)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(tr("New or existing group name", "新分组或已有分组名称")) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = tfFieldColors(),
        )
        if (filtered.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.s1),
            ) {
                filtered.forEachIndexed { index, group ->
                    val count = memberCounts[group.id]
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .tactileSpringPress(enabled = enabled, pressedScale = 0.985f)
                            .handPointer(enabled)
                            .clickable(enabled = enabled, role = Role.Button) { onPick(group) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (group.icon != null) {
                            ThreadGroupIconView(group.icon, size = 20.dp)
                        } else {
                            Box(
                                Modifier
                                    .size(20.dp)
                                    .background(c.s2, RoundedCornerShape(6.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(TfIcons.Folder, null, Modifier.size(12.dp), tint = c.muted)
                            }
                        }
                        Text(
                            group.name,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (count != null) {
                            RollingNumberText(
                                value = count,
                                style = TrefoilType.meta.copy(fontSize = 12.sp),
                                color = c.muted,
                            )
                        }
                    }
                    if (index < filtered.lastIndex) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 44.dp, end = 14.dp)
                                .height(0.5.dp)
                                .background(c.line.copy(alpha = 0.5f)),
                        )
                    }
                }
            }
        }
    }
}

/** Rename dialog for an existing thread group. */
@Composable
internal fun RenameGroupDialog(
    current: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
) {
    val c = Tf.colors
    var name by rememberSaveable(current) { mutableStateOf(current) }
    val validName = threadGroupName(name)
    val canSave = enabled && validName != null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.sheet,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                tr("Rename group", "重命名分组"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(80) },
                label = { Text(tr("Name", "分组名称")) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = tfFieldColors(),
                supportingText = {
                    Text(
                        tr("Older settled threads that are not loaded keep the old name.", "未加载的较早历史对话会保留原名称。"),
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                enabled = canSave,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    disabledContainerColor = c.s2,
                    disabledContentColor = c.muted,
                ),
                onClick = { validName?.let(onRename) },
                modifier = Modifier.tactileSpringPress(enabled = canSave, pressedScale = 0.96f),
            ) {
                Text(tr("Save", "保存"), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Cancel", "取消"), color = c.muted) }
        },
    )
}

/** Confirmation dialog before removing threads from a group. */
@Composable
internal fun UngroupDialog(
    name: String,
    count: Int,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onUngroup: () -> Unit,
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
                    .background(c.red.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TfIcons.Alert, null, Modifier.size(18.dp), tint = c.red)
            }
        },
        title = {
            Text(
                tr("Ungroup “$name”?", "解散分组“$name”？"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
            )
        },
        text = {
            Text(
                if (count == 1) {
                    tr(
                        "Its thread stays in the list without the group. Older settled threads that are not loaded stay grouped.",
                        "其中的 1 个对话将保留在列表中并移出此分组。未加载的较早历史对话仍保持原分组。",
                    )
                } else {
                    tr(
                        "Its $count threads stay in the list without the group. Older settled threads that are not loaded stay grouped.",
                        "其中的 $count 个对话将保留在列表中并移出此分组。未加载的较早历史对话仍保持原分组。",
                    )
                },
                color = c.muted,
            )
        },
        confirmButton = {
            Button(
                enabled = enabled,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.red,
                    contentColor = c.bg,
                ),
                onClick = onUngroup,
                modifier = Modifier.tactileSpringPress(enabled = enabled, pressedScale = 0.96f),
            ) {
                Text(tr("Ungroup", "解散分组"), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Cancel", "取消"), color = c.muted) }
        },
    )
}

/** Dialog explaining why a thread group could not be snoozed together. */
@Composable
internal fun GroupSnoozeBlockedDialog(
    reason: String,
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
                Icon(TfIcons.Clock, null, Modifier.size(18.dp), tint = c.amber)
            }
        },
        title = {
            Text(
                tr("Could not snooze group", "无法稍后提醒此分组"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
            )
        },
        text = {
            Text(reason, color = c.muted)
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                ),
                onClick = onDismiss,
                modifier = Modifier.tactileSpringPress(pressedScale = 0.96f),
            ) {
                Text(tr("OK", "知道了"), fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

/** Optional horizontal filter strip for narrowing the thread list to a single [ThreadGroup]. */
@Composable
internal fun ThreadGroupFilterBar(
    groups: List<ThreadGroup>,
    selectedGroupId: String?,
    onSelectGroup: (String?) -> Unit,
    modifier: Modifier = Modifier,
    memberCounts: Map<String, Int> = emptyMap(),
) {
    if (groups.isEmpty()) return
    val animationsOff = rememberAnimationsOff()
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupFilterPill(
            label = tr("All", "全部"),
            selected = selectedGroupId == null,
            icon = null,
            count = null,
            animationsOff = animationsOff,
            onClick = { onSelectGroup(null) },
        )
        groups.forEach { group ->
            GroupFilterPill(
                label = group.name,
                selected = selectedGroupId == group.id,
                icon = group.icon,
                count = memberCounts[group.id],
                animationsOff = animationsOff,
                onClick = { onSelectGroup(if (selectedGroupId == group.id) null else group.id) },
            )
        }
    }
}

@Composable
private fun GroupFilterPill(
    label: String,
    selected: Boolean,
    icon: com.tajchert.trefoil.core.model.ThreadGroupIcon?,
    count: Int?,
    animationsOff: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val targetBg = if (selected) c.accent else c.s2
    val targetFg = if (selected) c.onAccent else c.text
    val bg = if (animationsOff) targetBg else animateColorAsState(targetBg, tween(140), label = "grpFilterBg").value
    val fg = if (animationsOff) targetFg else animateColorAsState(targetFg, tween(140), label = "grpFilterFg").value
    val shape = RoundedCornerShape(18.dp)
    Surface(
        onClick = onClick,
        shape = shape,
        color = bg,
        contentColor = fg,
        modifier = Modifier
            .tactileSpringPress(pressedScale = 0.94f)
            .focusRing(shape)
            .handPointer()
            .semantics { this.selected = selected; role = Role.Tab },
    ) {
        Row(
            Modifier
                .heightIn(min = 32.dp)
                .padding(horizontal = 11.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) ThreadGroupIconView(icon, size = 14.dp)
            Text(
                label,
                style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (count != null) {
                RollingNumberText(
                    value = count,
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                    color = fg.copy(alpha = 0.78f),
                )
            }
        }
    }
}
