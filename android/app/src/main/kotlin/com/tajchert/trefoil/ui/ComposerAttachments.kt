package com.tajchert.trefoil.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.rememberPlatformCameraCapture
import com.tajchert.trefoil.ui.platform.rememberPlatformLocalImageThumbnail
import com.tajchert.trefoil.ui.platform.rememberPlatformMultiFilePicker
import java.util.Locale

/** A locally picked document waiting to be uploaded and attached when the user sends. `toString()` is redacted. */
data class PendingComposerAttachment(
    val localId: String,
    val uriString: String,
    val spec: AttachmentUploadSpec,
) {
    override fun toString() = "PendingComposerAttachment(id=$localId, kind=${spec.kind}, sizeBytes=${spec.sizeBytes})"
}

/** Structured upload progress for pending composer attachments. */
@Immutable
data class AttachmentUploadProgress(
    val activeLocalId: String,
    val fileName: String,
    val isImage: Boolean,
    val currentIndex: Int,
    val totalCount: Int,
    val bytesUploaded: Long,
    val totalBytes: Long,
    val completedIds: Set<String> = emptySet(),
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesUploaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    val percent: Int
        get() = (fraction * 100f).toInt().coerceIn(0, 100)
    val isFinalizing: Boolean
        get() = totalBytes > 0L && bytesUploaded >= totalBytes
}

/** Composer-facing attachment state and callbacks, scoped to the currently visible thread or draft. */
data class ComposerAttachmentUi(
    val pendingForKey: (String) -> List<PendingComposerAttachment> = { emptyList() },
    val uploading: Boolean = false,
    val uploadProgress: AttachmentUploadProgress? = null,
    val error: String? = null,
    val onAddUris: (String, List<String>) -> Unit = { _, _ -> },
    val onRemove: (String, String) -> Unit = { _, _ -> },
    val onClearError: () -> Unit = {},
    val onReplace: ((key: String, localId: String, newPath: String) -> Unit)? = null,
)

/**
 * Composer attachment trigger button.
 * On Desktop (`cameraCapture == null`), clicking directly launches the multi-file picker.
 * On Android (`cameraCapture != null`), clicking opens a compact menu offering direct camera capture or file/photo picking.
 */
@Composable
internal fun ComposerAttachButton(
    onAddUris: (List<String>) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    iconSize: Dp = 18.dp,
    onPickFiles: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val defaultPickFiles = rememberPlatformMultiFilePicker(onAddUris)
    val pickFiles = onPickFiles ?: defaultPickFiles
    val cameraCapture = rememberPlatformCameraCapture { uri -> onAddUris(listOf(uri)) }
    var menuExpanded by remember { mutableStateOf(false) }
    val attachLabel = tr("Attach files", "添加附件")
    Box {
        TfIconButton(
            TfIcons.Attach,
            attachLabel,
            onClick = {
                if (cameraCapture != null) menuExpanded = true else pickFiles()
            },
            modifier = modifier.testTag("composer-attach-button"),
            enabled = enabled,
            iconSize = iconSize,
            tint = c.muted,
            tooltip = attachLabel,
        )
        if (cameraCapture != null) {
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = c.sheet,
                shape = RoundedCornerShape(16.dp),
            ) {
                DropdownMenuItem(
                    text = { Text(tr("Take photo", "拍照")) },
                    leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(18.dp)) },
                    onClick = {
                        menuExpanded = false
                        cameraCapture()
                    },
                    modifier = Modifier.testTag("composer-attach-take-photo"),
                )
                DropdownMenuItem(
                    text = { Text(tr("Choose file or photo", "选择图片或文件")) },
                    leadingIcon = { Icon(TfIcons.Attach, null, Modifier.size(18.dp)) },
                    onClick = {
                        menuExpanded = false
                        pickFiles()
                    },
                    modifier = Modifier.testTag("composer-attach-choose-file"),
                )
            }
        }
    }
}

internal fun formatAttachmentSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    val roundedKb = (safe + 512L) / 1024L
    return when {
        safe >= 1024L * 1024L || roundedKb >= 1024L -> String.format(Locale.ROOT, "%.1f MB", safe / (1024.0 * 1024.0))
        safe >= 1024L -> "$roundedKb KB"
        else -> "$safe B"
    }
}

/** Compact single-line upload progress bar perched cleanly above the composer. */
@Composable
internal fun AttachmentUploadProgressBar(
    progress: AttachmentUploadProgress,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(12.dp)
    val animatedFraction by animateFloatAsState(
        targetValue = progress.fraction.coerceIn(0.03f, 1f),
        animationSpec = tween(durationMillis = 160),
        label = "attachment-upload-fraction",
    )
    val label = when {
        progress.isFinalizing && progress.totalCount > 1 ->
            tr("Processing ${progress.currentIndex}/${progress.totalCount}…", "正在处理 ${progress.currentIndex}/${progress.totalCount}…")
        progress.isFinalizing ->
            if (progress.isImage) tr("Processing image…", "正在处理图片…")
            else tr("Processing file…", "正在处理文件…")
        progress.totalCount > 1 ->
            tr("Uploading ${progress.currentIndex}/${progress.totalCount} · ${progress.fileName}", "正在上传 ${progress.currentIndex}/${progress.totalCount} · ${progress.fileName}")
        progress.totalBytes > 0L -> {
            val base = if (progress.isImage) tr("Uploading image", "正在上传图片") else tr("Uploading file", "正在上传文件")
            "$base · ${formatAttachmentSize(progress.bytesUploaded)} / ${formatAttachmentSize(progress.totalBytes)}"
        }
        else ->
            if (progress.isImage) tr("Uploading image…", "正在上传图片…")
            else tr("Uploading file…", "正在上传文件…")
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.s1)
            .border(BorderStroke(1.dp, c.line), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WorkingSpinner(size = 13.dp)
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                style = TrefoilType.meta.copy(fontSize = 12.sp, color = c.text),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${progress.percent}%",
                style = TrefoilType.mono.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                    color = c.blue,
                ),
                maxLines = 1,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(c.line),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedFraction)
                    .clip(RoundedCornerShape(999.dp))
                    .background(c.blue),
            )
        }
    }
}

@Composable
internal fun PendingAttachmentChips(
    attachments: List<PendingComposerAttachment>,
    enabled: Boolean,
    onRemove: (String) -> Unit,
    uploadProgress: AttachmentUploadProgress? = null,
    onReplace: ((localId: String, newPath: String) -> Unit)? = null,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(12.dp)
    var annotating by remember { mutableStateOf<PendingComposerAttachment?>(null) }
    annotating?.let { target ->
        if (enabled && onReplace != null) {
            ImageAnnotationDialog(
                uriString = target.uriString,
                fileName = target.spec.name,
                onDismiss = { annotating = null },
                onSaved = { newPath ->
                    val localId = target.localId
                    annotating = null
                    onReplace(localId, newPath)
                },
            )
        } else {
            annotating = null
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 10.dp)
            .testTag("pending-attachment-strip"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        attachments.forEach { item ->
            val isActive = uploadProgress?.activeLocalId == item.localId
            val isCompleted = uploadProgress != null && item.localId in uploadProgress.completedIds
            val isQueued = uploadProgress != null && !isActive && !isCompleted
            val isImage = item.spec.kind == OutgoingAttachmentKind.Image
            val canAnnotate = isImage && enabled && onReplace != null && !isActive && !isCompleted
            val thumb = rememberPlatformLocalImageThumbnail(item.uriString, isImage)
            val activeFraction by animateFloatAsState(
                targetValue = if (isActive) uploadProgress!!.fraction.coerceIn(0.03f, 1f) else 0f,
                animationSpec = tween(durationMillis = 160),
                label = "chip-upload-fraction",
            )
            val borderColor = when {
                isActive -> c.blue.copy(alpha = 0.55f)
                isCompleted -> c.green.copy(alpha = 0.45f)
                else -> c.line
            }
            val subtitle = when {
                isActive && uploadProgress!!.isFinalizing -> tr("Processing…", "处理中…")
                isActive -> tr("Uploading ${uploadProgress!!.percent}%", "上传中 ${uploadProgress.percent}%")
                isCompleted -> tr("Uploaded", "已上传")
                isQueued -> tr("Queued", "等待上传")
                else -> formatAttachmentSize(item.spec.sizeBytes)
            }
            val subtitleColor = when {
                isActive -> c.blue
                isCompleted -> c.green
                else -> c.muted
            }
            val annotateLabel = tr("Annotate image", "标注图片")
            Column(
                Modifier
                    .width(IntrinsicSize.Max)
                    .widthIn(min = 108.dp, max = 228.dp)
                    .clip(shape)
                    .background(c.s2)
                    .border(BorderStroke(1.dp, borderColor), shape)
                    .then(
                        if (canAnnotate) {
                            Modifier
                                .handPointer()
                                .clickable(role = Role.Button, onClickLabel = annotateLabel) { annotating = item }
                        } else Modifier,
                    )
                    .testTag("pending-attachment-chip"),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .padding(start = if (thumb != null) 6.dp else 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (thumb != null) {
                        Box(Modifier.size(30.dp)) {
                            Image(
                                bitmap = thumb,
                                contentDescription = item.spec.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(BorderStroke(0.5.dp, c.line), RoundedCornerShape(8.dp)),
                            )
                            if (canAnnotate) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(c.accent)
                                        .border(BorderStroke(1.dp, c.s2), CircleShape)
                                        .testTag("attachment-annotate-badge"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        TfIcons.Edit,
                                        contentDescription = null,
                                        modifier = Modifier.size(8.dp),
                                        tint = c.onAccent,
                                    )
                                }
                            }
                        }
                    } else {
                        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                            Icon(TfIcons.File, null, Modifier.size(16.dp), tint = c.muted)
                            if (canAnnotate) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(11.dp)
                                        .clip(CircleShape)
                                        .background(c.accent)
                                        .testTag("attachment-annotate-badge"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        TfIcons.Edit,
                                        contentDescription = null,
                                        modifier = Modifier.size(7.dp),
                                        tint = c.onAccent,
                                    )
                                }
                            }
                        }
                    }
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(item.spec.name, style = TrefoilType.meta, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            subtitle,
                            style = TrefoilType.mono.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                            color = subtitleColor,
                            maxLines = 1,
                        )
                    }
                    when {
                        isActive -> Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { WorkingSpinner(size = 13.dp) }
                        isCompleted -> Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                            Icon(TfIcons.Check, tr("Uploaded", "已上传"), Modifier.size(14.dp), tint = c.green)
                        }
                        else -> TfIconButton(
                            TfIcons.Close,
                            tr("Remove ${item.spec.name}", "移除 ${item.spec.name}"),
                            { onRemove(item.localId) },
                            Modifier.size(30.dp),
                            enabled = enabled,
                            iconSize = 14.dp,
                            tint = c.muted,
                        )
                    }
                }
                if (isActive) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(c.line.copy(alpha = 0.5f)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(activeFraction)
                                .background(c.blue),
                        )
                    }
                }
            }
        }
    }
}
