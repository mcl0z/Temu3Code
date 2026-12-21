package com.tajchert.trefoil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

/** Device-local edits to a saved machine (rename and pin/unpin). */
@Immutable
class MachineEdits(
    val rename: (SavedEnvironment, String) -> Unit,
    val setPinned: (SavedEnvironment, Boolean) -> Unit,
)

/** One machine's rename and pin actions, as its menu and inspector show them. */
@Immutable
internal class MachineItemEdits(
    val pinned: Boolean,
    val rename: () -> Unit,
    val togglePin: () -> Unit,
) {
    val pinLabel: String get() = if (pinned) l10n("Unpin", "取消置顶") else l10n("Pin", "置顶")
}

/** Subtle pin glyph shown beside the name of a pinned machine. */
@Composable
internal fun PinnedMark(
    pinned: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!pinned) return
    Icon(
        imageVector = TfIcons.Pin,
        contentDescription = tr("Pinned", "已置顶"),
        modifier = modifier.size(14.dp),
        tint = Tf.colors.accent,
    )
}

/** Overload accepting a [SavedEnvironment] directly. */
@Composable
internal fun PinnedMark(
    environment: SavedEnvironment,
    modifier: Modifier = Modifier,
) {
    PinnedMark(pinned = environment.pinned, modifier = modifier)
}

/**
 * Device-local display-name editor for [environment]. Named [MachineRenameDialog] to stay
 * distinct from the existing private dialog inside `MachinesUi.kt`.
 */
@Composable
internal fun MachineRenameDialog(
    environment: SavedEnvironment,
    dismiss: () -> Unit,
    rename: (String) -> Unit,
) {
    val c = Tf.colors
    var name by rememberSaveable(environment.id) { mutableStateOf(environment.name) }
    val trimmed = name.trim()
    val canSave = trimmed.isNotEmpty() && trimmed != environment.name
    val submit = {
        if (canSave) {
            dismiss()
            rename(trimmed)
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        containerColor = c.sheet,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Box(
                Modifier
                    .size(40.dp)
                    .background(c.accentSoft, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TfIcons.Edit, null, Modifier.size(18.dp), tint = c.accent)
            }
        },
        title = {
            Text(
                tr("Rename machine", "重命名设备"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
            )
        },
        text = {
            MachineRenameFields(
                name = name,
                onName = { name = it },
                onDone = submit,
            )
        },
        confirmButton = {
            Button(
                onClick = submit,
                enabled = canSave,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    disabledContainerColor = c.s2,
                    disabledContentColor = c.muted,
                ),
                modifier = Modifier.tactileSpringPress(enabled = canSave, pressedScale = 0.96f),
            ) {
                Text(tr("Rename", "保存名称"), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss) {
                Text(tr("Cancel", "取消"), color = c.muted)
            }
        },
    )
}

/** Form body for [MachineRenameDialog], split out for previews and sheet reuse. */
@Composable
internal fun MachineRenameFields(
    name: String,
    onName: (String) -> Unit,
    onDone: () -> Unit = {},
) {
    val c = Tf.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { onName(it.take(80)) },
            label = { Text(tr("Display name", "显示名称")) },
            placeholder = { Text(tr("e.g. Mac mini at home", "例如：家里的 Mac mini"), color = c.muted) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = tfFieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            tr(
                "Only this device shows the new name. The machine address and credentials stay unchanged.",
                "新名称仅在当前设备上生效，机器地址与配对凭据保持不变。",
            ),
            style = TrefoilType.meta,
            color = c.muted,
        )
    }
}

/** Adaptive quick-actions sheet for pinning/unpinning and renaming a saved machine. */
@Composable
internal fun MachineEditsSheet(
    environment: SavedEnvironment,
    edits: MachineItemEdits,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    TfAdaptiveSheet(onDismiss = onDismiss, dialogMaxWidth = 420.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .background(c.s2, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (environment.ssh != null) TfIcons.Terminal else TfIcons.Desktop,
                        null,
                        Modifier.size(18.dp),
                        tint = c.text,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            environment.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        PinnedMark(pinned = edits.pinned)
                    }
                    Text(
                        tr("Device-local options", "本机显示选项"),
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.s1),
            ) {
                MachineEditOptionRow(
                    icon = if (edits.pinned) TfIcons.PinOff else TfIcons.Pin,
                    label = edits.pinLabel,
                    detail = if (edits.pinned) {
                        tr("Return this machine to normal order", "恢复默认排序位置")
                    } else {
                        tr("Keep this machine at the top of your list", "将此设备固定在列表顶部")
                    },
                    accent = edits.pinned,
                    onClick = {
                        onDismiss()
                        edits.togglePin()
                    },
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 52.dp, end = 14.dp)
                        .height(0.5.dp)
                        .background(c.line.copy(alpha = 0.55f)),
                )
                MachineEditOptionRow(
                    icon = TfIcons.Edit,
                    label = tr("Rename", "重命名"),
                    detail = tr("Change how this machine is labelled on this device", "仅修改此设备上显示的备注名称"),
                    accent = false,
                    onClick = {
                        onDismiss()
                        edits.rename()
                    },
                )
            }

            Surface(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                color = c.s2,
                contentColor = c.text,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 6.dp)
                    .tactileSpringPress(pressedScale = 0.97f)
                    .focusRing(RoundedCornerShape(14.dp))
                    .handPointer(),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        tr("Done", "完成"),
                        style = MaterialTheme.typography.labelLarge,
                        color = c.text,
                    )
                }
            }
        }
    }
}

@Composable
private fun MachineEditOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    detail: String,
    accent: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .tactileSpringPress(pressedScale = 0.985f)
            .handPointer()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(30.dp)
                .background(if (accent) c.accentSoft else c.s2, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(16.dp), tint = if (accent) c.accent else c.text)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                detail,
                style = TrefoilType.meta,
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
