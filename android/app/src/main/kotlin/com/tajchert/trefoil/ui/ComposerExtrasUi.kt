package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Dialog for editing the text of a queued follow-up message in place.
 * Preserves existing attachments on the server by sending only updated text via `queued-run.edit`.
 */
@Composable
internal fun QueuedMessageEditDialog(
    initialText: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val c = Tf.colors
    var draft by rememberSaveable(initialText) { mutableStateOf(initialText) }
    val trimmed = draft.trim()

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .testTag("queued-edit-dialog"),
            shape = RoundedCornerShape(24.dp),
            color = c.sheet,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
            shadowElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = tr("Edit queued message", "编辑排队消息"),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = c.s2,
                    border = BorderStroke(1.dp, c.line),
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 88.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("queued-edit-input"),
                        enabled = !busy,
                        textStyle = TrefoilType.preview.copy(color = c.text),
                        cursorBrush = SolidColor(c.accent),
                        maxLines = 6,
                        decorationBox = { innerTextField ->
                            Box {
                                if (draft.isEmpty()) {
                                    Text(
                                        text = tr("Message", "消息内容"),
                                        style = TrefoilType.preview,
                                        color = c.muted,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !busy,
                        modifier = Modifier.testTag("queued-edit-cancel"),
                    ) {
                        Text(tr("Cancel", "取消"))
                    }
                    TextButton(
                        onClick = { onSave(trimmed) },
                        enabled = !busy && trimmed.isNotEmpty(),
                        modifier = Modifier.testTag("queued-edit-save"),
                    ) {
                        Text(if (busy) tr("Saving…", "保存中…") else tr("Save", "保存"))
                    }
                }
            }
        }
    }
}
