package com.tajchert.trefoil.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.hostFileLinkPath
import kotlinx.coroutines.CancellationException

/** Bind actions per conversation, never in the shared Markdown template cache. */
@Composable
internal fun rememberConversationFileLinks(
    workspace: FileLinks?,
    ui: FileDownloadUi,
    environment: SavedEnvironment?,
    threadId: String?,
    enabled: Boolean,
): FileLinks? {
    val preview = ui.previewHostText
    if (!enabled || environment == null || threadId == null || preview == null ||
        environment.id != ui.environmentId || threadId != ui.threadId) return workspace

    var pending by remember(environment.id, threadId) { mutableStateOf<String?>(null) }
    pending?.let { path ->
        key(environment.id, threadId, path, ui.canDownload) {
            HostFilePreviewDialog(
                environment.name, path, ui.canDownload,
                load = { preview(environment.id, threadId, path) },
                dismiss = { pending = null },
            )
        }
    }
    return remember(workspace, environment.id, threadId) {
        FileLinks { href ->
            workspace?.actionFor?.invoke(href) ?: hostFileLinkPath(href)?.let { path ->
                { pending = path }
            }
        }
    }
}

private enum class PreviewPhase { Confirm, Loading, Ready, Unsupported, Failed }

@Composable
private fun HostFilePreviewDialog(
    machine: String,
    path: String,
    available: Boolean,
    load: suspend () -> String?,
    dismiss: () -> Unit,
) {
    // Neither the file nor the confirmation survives dismissal, disconnection or a thread change.
    var phase by remember { mutableStateOf(PreviewPhase.Confirm) }
    var content by remember { mutableStateOf<String?>(null) }
    if (phase == PreviewPhase.Loading) {
        LaunchedEffect(Unit) {
            try {
                content = load()
                phase = if (content == null) PreviewPhase.Unsupported else PreviewPhase.Ready
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                phase = PreviewPhase.Failed
            }
        }
    }
    val colors = Tf.colors
    AlertDialog(
        onDismissRequest = dismiss,
        containerColor = colors.sheet,
        title = { Text(tr("Host file preview", "主机文件预览")) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(machine, color = colors.muted)
                SelectionContainer { Text(path, fontFamily = FontFamily.Monospace) }
                when {
                    !available -> Text(tr("Reconnect to this host to preview the file.", "请连接到此主机后再预览。"))
                    phase == PreviewPhase.Confirm -> Text(tr(
                        "Check the host and path before viewing. The text will not be saved to Downloads.",
                        "请核对主机和文件路径。预览内容不会保存到下载目录。",
                    ))
                    phase == PreviewPhase.Loading -> CircularProgressIndicator()
                    phase == PreviewPhase.Unsupported -> Text(tr(
                        "Only UTF-8 text up to 64 KB can be previewed.", "仅支持预览不超过 64 KB 的 UTF-8 文本。",
                    ))
                    phase == PreviewPhase.Failed -> Text(tr(
                        "File unavailable. It may have moved or the host may have denied access.",
                        "无法读取文件。文件可能已移动，或主机未授予访问权限。",
                    ))
                    content.isNullOrEmpty() -> Text(tr("Empty file", "文件为空"))
                    else -> SelectionContainer {
                        Text(content.orEmpty(), Modifier.testTag("host-file-content"), fontFamily = FontFamily.Monospace)
                    }
                }
            }
        },
        confirmButton = {
            if (available && (phase == PreviewPhase.Confirm || phase == PreviewPhase.Failed)) {
                TextButton({ phase = PreviewPhase.Loading }, Modifier.testTag("host-file-confirm")) {
                    Text(if (phase == PreviewPhase.Failed) tr("Retry", "重试") else tr("Preview", "预览"))
                }
            }
        },
        dismissButton = {
            TextButton(dismiss, Modifier.testTag("host-file-close")) { Text(tr("Close", "关闭")) }
        },
    )
}
