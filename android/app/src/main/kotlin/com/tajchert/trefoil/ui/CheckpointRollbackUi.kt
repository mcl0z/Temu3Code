package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.session.RollbackTarget

/**
 * Confirmation dialog for rewinding a conversation to before [target] and returning
 * the original message text to the composer for editing.
 */
@Composable
internal fun CheckpointRollbackDialog(
    target: RollbackTarget,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (restoreFiles: Boolean) -> Unit,
) {
    var restoreFilesChoice by rememberSaveable(target.messageId, target.targetTurnCount) {
        mutableStateOf(false)
    }
    val effectiveRestoreFiles = target.hasFileCheckpoint && restoreFilesChoice
    val previewText = target.messageText.trim().ifEmpty {
        tr("(Attachment-only message)", "（仅包含附件的消息）")
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Text(
                text = tr("Rewind to this message?", "回滚到此消息之前？"),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = tr(
                        "Later conversation turns will be removed and this message will return to the input box for editing.",
                        "此消息之后的对话记录将被移除，原消息正文将退回输入框以便重新编辑。",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = Tf.colors.muted,
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Tf.colors.s2,
                    border = BorderStroke(1.dp, Tf.colors.line),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = tr("MESSAGE TO RESTORE", "将退回编辑的消息"),
                            style = TrefoilType.section,
                            color = Tf.colors.muted,
                        )
                        Text(
                            text = previewText,
                            style = MaterialTheme.typography.bodySmall,
                            color = Tf.colors.text,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (target.hasFileCheckpoint) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RollbackModeOption(
                            selected = !effectiveRestoreFiles,
                            enabled = !busy,
                            cautious = false,
                            title = tr("Rewind conversation only", "仅回滚对话（保留工作区文件修改）"),
                            subtitle = tr(
                                "Keep your current file edits in the workspace.",
                                "保留工作区中现有的代码文件修改。",
                            ),
                            tag = "rollback-option-conversation-only",
                            onClick = { restoreFilesChoice = false },
                        )
                        RollbackModeOption(
                            selected = effectiveRestoreFiles,
                            enabled = !busy,
                            cautious = true,
                            title = tr(
                                "Rewind conversation & restore files",
                                "回滚对话并恢复代码文件",
                            ),
                            subtitle = tr(
                                "Restore workspace files to this checkpoint and discard later file edits.",
                                "将工作区代码文件一并恢复到此检查点状态，后续文件改动将被覆盖。",
                            ),
                            tag = "rollback-option-restore-files",
                            onClick = { restoreFilesChoice = true },
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Tf.colors.s2,
                        border = BorderStroke(1.dp, Tf.colors.line),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = tr(
                                "No file checkpoint is available for this turn; only the conversation history will be rewound.",
                                "当前轮次没有可用的代码文件快照，仅回滚对话记录并保留工作区文件。",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = Tf.colors.muted,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }

                if (!error.isNullOrBlank()) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("rollback-error-text"),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (!busy) onConfirm(effectiveRestoreFiles) },
                enabled = !busy,
                colors = if (effectiveRestoreFiles) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier.testTag("confirm-rollback-button"),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Rewinding…", "正在回滚…"))
                } else {
                    Text(
                        if (effectiveRestoreFiles) {
                            tr("Rewind & restore files", "回滚并恢复文件")
                        } else {
                            tr("Rewind conversation", "确认回滚对话")
                        },
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = { if (!busy) onDismiss() },
                enabled = !busy,
                modifier = Modifier.testTag("cancel-rollback-button"),
            ) {
                Text(tr("Cancel", "取消"))
            }
        },
    )
}

@Composable
private fun RollbackModeOption(
    selected: Boolean,
    enabled: Boolean,
    cautious: Boolean,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit,
) {
    val containerColor = when {
        selected && cautious -> MaterialTheme.colorScheme.errorContainer
        selected -> Tf.colors.accentSoft
        else -> Tf.colors.s1
    }
    val borderColor = when {
        selected && cautious -> MaterialTheme.colorScheme.error
        selected -> Tf.colors.accent
        else -> Tf.colors.line
    }
    val titleColor = when {
        cautious && selected -> MaterialTheme.colorScheme.error
        cautious -> Tf.colors.red
        else -> Tf.colors.text
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
                enabled = enabled,
                colors = if (cautious) {
                    RadioButtonDefaults.colors(
                        selectedColor = MaterialTheme.colorScheme.error,
                        unselectedColor = Tf.colors.red.copy(alpha = 0.7f),
                    )
                } else {
                    RadioButtonDefaults.colors(
                        selectedColor = Tf.colors.accent,
                        unselectedColor = Tf.colors.muted,
                    )
                },
                modifier = Modifier.padding(top = 2.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (cautious) {
                        Icon(
                            imageVector = TfIcons.Alert,
                            contentDescription = null,
                            tint = titleColor,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = titleColor,
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected && cautious) MaterialTheme.colorScheme.onErrorContainer else Tf.colors.muted,
                )
            }
        }
    }
}
