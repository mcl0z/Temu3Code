package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.downloads.*
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.platformScreenWidthDp
import com.tajchert.trefoil.ui.watch.LocalWatchConversationChrome
import com.tajchert.trefoil.ui.watch.LocalWatchEnv
import java.util.Locale

/** UI-origin identity accompanies every remote action; local completed-file actions work offline. */
data class FileDownloadUi(
    val environmentId: String? = null,
    val threadId: String? = null,
    val canDownload: Boolean = false,
    val downloads: Map<DownloadKey, FileDownloadState> = emptyMap(),
    val onDownload: (String, String, RemoteFileReference) -> Unit = { _, _, _ -> },
    val onCancel: (String, String, RemoteFileReference) -> Unit = { _, _, _ -> },
    val onOpen: (CompletedDownload) -> Unit = {},
    val onShare: (CompletedDownload) -> Unit = {},
    val onInstall: (CompletedDownload) -> Unit = {},
    val imageLoader: InlineImageLoader? = null,
    val htmlLoader: HtmlRenderLoader? = null,
)
internal val LocalFileDownloadUi = compositionLocalOf { FileDownloadUi() }

private const val COMPACT_GROUP_PREVIEW_LIMIT = 6
private const val COMPACT_HEADER_PREVIEW_NAMES = 2

internal data class FileCardPartition(
    val inlineFiles: List<RemoteFileReference>,
    val standaloneFiles: List<RemoteFileReference>,
    val groupedFiles: List<RemoteFileReference>,
)

internal fun RemoteFileReference.isApkFile(): Boolean =
    fileName.endsWith(".apk", ignoreCase = true) || mimeType == DownloadFileActions.APK_MIME

internal fun RemoteFileReference.isPriorityDeliverable(): Boolean =
    attachmentId != null || toolOutputItemId != null || isApkFile()

internal fun partitionMessageFiles(files: List<RemoteFileReference>): FileCardPartition {
    val inlineFiles = files.filter { it.isInlineImage() }
    val downloadFiles = files.filterNot { it.isInlineImage() }
    if (downloadFiles.size <= 2) {
        return FileCardPartition(inlineFiles = inlineFiles, standaloneFiles = downloadFiles, groupedFiles = emptyList())
    }
    val priority = downloadFiles.filter { it.isPriorityDeliverable() }
    val regular = downloadFiles.filterNot { it.isPriorityDeliverable() }
    return if (regular.size >= 2) {
        FileCardPartition(inlineFiles, priority, regular)
    } else {
        FileCardPartition(inlineFiles, downloadFiles, emptyList())
    }
}

/**
 * An assistant turn with two or more files gets the "Deliverables" tray, unless every file would sit in the one collapsed group
 * anyway (the group card already is the summary). User attachments and single files keep their plain cards.
 */
internal fun showsArtifactTray(role: String, fileCount: Int, partition: FileCardPartition): Boolean =
    role != "user" && fileCount >= 2 && partition.groupedFiles.size < fileCount

internal fun compactFilePreviewText(files: List<RemoteFileReference>, maxNames: Int = COMPACT_HEADER_PREVIEW_NAMES): String {
    val head = files.take(maxNames).joinToString(" · ") { it.fileName }
    val overflow = (files.size - maxNames).coerceAtLeast(0)
    return if (overflow > 0) "$head +$overflow" else head
}

internal fun FileDownloadUi.keyFor(reference: RemoteFileReference): DownloadKey? =
    environmentId?.let { e -> threadId?.let { DownloadKey(e, it, reference.identity) } }

internal fun FileDownloadUi.dispatch(reference: RemoteFileReference, action: (String, String, RemoteFileReference) -> Unit) {
    val environment = environmentId ?: return
    val thread = threadId ?: return
    action(environment, thread, reference)
}

/** Files not already saved or on their way: what "Save all" starts. */
internal fun FileDownloadUi.unsavedFiles(files: List<RemoteFileReference>): List<RemoteFileReference> = files.filter { reference ->
    val status = downloads[keyFor(reference)]?.status
    status != DownloadStatus.Downloading && status != DownloadStatus.Complete
}

private val ACTIVE_ARTIFACT_RUN_STATUSES = setOf(
    "queued", "preparing", "starting", "running", "in_progress", "inProgress", "started", "pending", "waiting",
)

/**
 * Defers assistant deliverables/file cards until the message's turn has completely finished so cards do not
 * jump into the stream mid-turn while tools or subagents are still running. User attachments are never deferred.
 */
internal fun shouldDeferMessageArtifacts(
    message: ConversationMessage,
    activeRunId: String?,
    runs: List<com.tajchert.trefoil.core.model.ConversationRun>,
    turnEnded: Boolean = false,
    activeRunStartOrdinal: Int? = null,
    isTrailingMessage: Boolean = false,
): Boolean {
    if (message.role != "assistant") return false
    if (message.streaming) return true
    val msgRun = message.runId?.let { id -> runs.firstOrNull { it.id == id } }
    if (msgRun != null && !msgRun.turnEnded && msgRun.status in ACTIVE_ARTIFACT_RUN_STATUSES) return true
    if (activeRunId != null && !turnEnded) {
        if (message.runId == activeRunId) return true
        if (message.runId == null) {
            val ord = message.ordinal
            if (ord != null && activeRunStartOrdinal != null && ord >= activeRunStartOrdinal) return true
            if (isTrailingMessage) return true
        }
    }
    return false
}

/**
 * Aggregates assistant deliverables per full user-to-user turn and anchors them strictly to the
 * final assistant message of each completed turn.
 *
 * - Mid-turn progress messages never show their own artifact trays (they map to an empty list).
 * - While the trailing turn is still active ([trailingTurnWorking], any streaming message, or an
 *   active run), the entire trailing turn is deferred until it completely finishes.
 * - Completed turns merge and deduplicate files across every assistant message in that turn.
 */
internal fun resolveAssistantTurnArtifacts(
    messages: List<ConversationMessage>,
    trailingTurnWorking: Boolean,
    activeRunId: String?,
    runs: List<com.tajchert.trefoil.core.model.ConversationRun>,
    drawsInline: Boolean,
): Map<String, List<RemoteFileReference>> {
    if (messages.isEmpty()) return emptyMap()
    val runsById = runs.associateBy { it.id }
    val groups = mutableListOf<List<ConversationMessage>>()
    var current = mutableListOf<ConversationMessage>()
    for (msg in messages) {
        if (msg.role == "user") {
            if (current.isNotEmpty()) {
                groups += current
                current = mutableListOf()
            }
        } else if (msg.role == "assistant") {
            current += msg
        }
    }
    if (current.isNotEmpty()) groups += current
    if (groups.isEmpty()) return emptyMap()

    val hasTrailingUserMessage = messages.lastOrNull()?.role == "user"
    val result = HashMap<String, List<RemoteFileReference>>(groups.size)
    groups.forEachIndexed { index, group ->
        val isTrailingAssistantGroup = index == groups.lastIndex && !hasTrailingUserMessage
        val groupActive = (isTrailingAssistantGroup && (trailingTurnWorking || activeRunId != null)) ||
            group.any { msg ->
                if (msg.streaming) return@any true
                val run = msg.runId?.let(runsById::get)
                run != null && !run.turnEnded && run.status in ACTIVE_ARTIFACT_RUN_STATUSES
            }
        if (groupActive) return@forEachIndexed

        val aggregated = LinkedHashMap<String, RemoteFileReference>()
        for (msg in group) {
            val rawFiles = msg.remoteFiles()
            if (rawFiles.isEmpty()) continue
            val excluded = if (drawsInline && msg.text.contains("![")) {
                inlineMarkdownImagePaths(msg.text)
            } else emptySet()
            for (ref in rawFiles) {
                if (excluded.isNotEmpty() && ref.isInlineImage()) {
                    val normalizedPath = ref.path?.let { markdownImageHostPath(it) ?: it }
                    if (normalizedPath != null && normalizedPath in excluded) continue
                }
                aggregated.putIfAbsent(ref.identity, ref)
            }
        }
        if (aggregated.isNotEmpty()) {
            val anchor = group.lastOrNull { it.text.isNotBlank() || it.attachments.isNotEmpty() } ?: group.last()
            result[anchor.id] = aggregated.values.toList()
        }
    }
    return result
}

@Composable
internal fun MessageFileCards(
    message: ConversationMessage,
    modifier: Modifier = Modifier,
    excludePaths: Set<String> = emptySet(),
    excludePathsResolved: Boolean = false,
    defer: Boolean = false,
    overrideFiles: List<RemoteFileReference>? = null,
) {
    if (defer) return
    // Images the markdown already draws in place (only with a loader, see MdImage) are not repeated in the trailing list.
    val drawsInline = LocalFileDownloadUi.current.imageLoader != null
    val files = remember(
        message.id,
        message.role,
        message.text,
        message.attachments,
        message.streaming,
        drawsInline,
        excludePaths,
        excludePathsResolved,
        defer,
        overrideFiles,
    ) {
        if (overrideFiles != null) overrideFiles
        else if (message.streaming) emptyList()
        else if (!drawsInline || message.role != "assistant") message.remoteFiles()
        else {
            val normalizedExcluded = if (excludePathsResolved) {
                excludePaths
            } else {
                buildSet {
                    excludePaths.forEach { add(markdownImageHostPath(it) ?: it) }
                    addAll(inlineMarkdownImagePaths(message.text))
                }
            }
            if (normalizedExcluded.isEmpty()) {
                message.remoteFiles()
            } else {
                message.remoteFiles().filterNot { ref ->
                    if (!ref.isInlineImage()) return@filterNot false
                    val normalizedPath = ref.path?.let { markdownImageHostPath(it) ?: it }
                    normalizedPath != null && normalizedPath in normalizedExcluded
                }
            }
        }
    }
    if (files.isEmpty()) return
    val partition = remember(files) { partitionMessageFiles(files) }
    if (showsArtifactTray(message.role, files.size, partition)) {
        ArtifactTray(files, partition, modifier.padding(top = 10.dp))
        return
    }
    val alignEnd = message.role == "user"
    Column(
        modifier.padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
    ) {
        if (partition.groupedFiles.isEmpty()) {
            files.forEach { reference -> key(reference.identity) { InlineOrCard(reference) } }
        } else {
            partition.inlineFiles.forEach { reference -> key(reference.identity) { InlineOrCard(reference) } }
            partition.standaloneFiles.forEach { reference -> key(reference.identity) { DownloadFileCard(reference) } }
            CompactFileGroupCard(partition.groupedFiles)
        }
    }
}

/** Tray layout: priority files as heroes; other standalone files, up to four builds pulled out of the group, as tiles. */
internal data class TrayLayout(
    val heroes: List<RemoteFileReference>,
    val tiles: List<RemoteFileReference>,
    val images: List<RemoteFileReference>,
    val grouped: List<RemoteFileReference>,
)

internal fun trayLayout(partition: FileCardPartition): TrayLayout {
    val promoted = partition.groupedFiles.filter { it.artifactKind().isPackage() }.take(4)
    val rest = partition.groupedFiles.filterNot { it in promoted }
    // A group of one is just a tile with extra chrome.
    val loneRest = if (rest.size == 1) rest else emptyList()
    return TrayLayout(
        heroes = partition.standaloneFiles.filter { it.isPriorityDeliverable() },
        tiles = partition.standaloneFiles.filterNot { it.isPriorityDeliverable() } + promoted + loneRest,
        images = partition.inlineFiles,
        grouped = if (rest.size == 1) emptyList() else rest,
    )
}

/** One turn's output: priority builds as hero cards, other files as tiles, images side by side, the rest folded into one row. */
@Composable
internal fun ArtifactTray(files: List<RemoteFileReference>, partition: FileCardPartition, modifier: Modifier = Modifier) {
    val ui = LocalFileDownloadUi.current
    val c = Tf.colors
    val summary = remember(files) { summarizeArtifacts(files) }
    val unsaved = remember(ui.downloads, ui.environmentId, ui.threadId, files) { ui.unsavedFiles(files) }
    val layout = remember(partition) { trayLayout(partition) }
    Surface(
        modifier.fillMaxWidth().testTag("file-tray"),
        shape = RoundedCornerShape(18.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp).heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(28.dp).background(c.accentSoft, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Inventory2, null, Modifier.size(16.dp), tint = c.accent)
                }
                Column(Modifier.weight(1f)) {
                    Text(tr("Deliverables", "本轮产物"), style = TrefoilType.meta.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold), color = c.text)
                    Text(
                        artifactSummaryText(summary),
                        style = TrefoilType.meta.copy(fontSize = 11.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (unsaved.isNotEmpty()) {
                    TextButton(
                        onClick = { unsaved.forEach { ui.dispatch(it, ui.onDownload) } },
                        modifier = Modifier.testTag("file-tray-save-all").handPointer(),
                        enabled = ui.canDownload && ui.environmentId != null && ui.threadId != null,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = c.accent),
                    ) {
                        Icon(Icons.Default.Download, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Save all", "全部保存"), style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
                    }
                }
            }
            HorizontalDivider(color = c.line)
            val singleColumn = LocalWatchEnv.current.isWatchHardware ||
                LocalWatchConversationChrome.current != null ||
                platformScreenWidthDp() < 220
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                layout.heroes.forEach { reference -> key(reference.identity) { DownloadFileCard(reference) } }
                if (singleColumn) {
                    layout.tiles.forEach { reference -> key(reference.identity) { FileTile(reference, Modifier.fillMaxWidth()) } }
                    layout.images.forEach { reference -> key(reference.identity) { InlineOrCard(reference, Modifier.fillMaxWidth()) } }
                } else {
                    layout.tiles.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { reference -> key(reference.identity) { FileTile(reference, Modifier.weight(1f).fillMaxHeight()) } }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    layout.images.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { reference -> key(reference.identity) { Box(Modifier.weight(1f)) { InlineOrCard(reference) } } }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                if (layout.grouped.isNotEmpty()) CompactFileGroupCard(layout.grouped)
            }
        }
    }
}

@Composable
internal fun CompactFileGroupCard(files: List<RemoteFileReference>, modifier: Modifier = Modifier) {
    if (files.isEmpty()) return
    val ui = LocalFileDownloadUi.current
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val groupKey = remember(files) { files.joinToString("\u0000") { it.identity } }
    var expanded by rememberSaveable(groupKey) { mutableStateOf(false) }
    var showAll by rememberSaveable(groupKey) { mutableStateOf(false) }

    val (downloadingCount, savedCount) = remember(ui.downloads, ui.environmentId, ui.threadId, files) {
        var downloading = 0
        var saved = 0
        for (file in files) {
            when (ui.downloads[ui.keyFor(file)]?.status) {
                DownloadStatus.Downloading -> downloading++
                DownloadStatus.Complete -> saved++
                else -> {}
            }
        }
        downloading to saved
    }
    val baseTitle = tr("${files.size} files", "${files.size} 个文件")
    val statusParts = buildList {
        if (downloadingCount > 0) add(tr("$downloadingCount downloading", "$downloadingCount 个下载中"))
        if (savedCount > 0) add(tr("$savedCount saved", "$savedCount 个已保存"))
    }
    val title = if (statusParts.isEmpty()) baseTitle else "$baseTitle · ${statusParts.joinToString(" · ")}"
    // Up to three distinct type badges, overlapped, stand in for the generic file icon.
    val badgeFiles = remember(files) { files.distinctBy { it.badgeLabel() }.take(3) }
    val shape = RoundedCornerShape(14.dp)
    val chevronRotation = animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate),
        label = "file-group-chevron",
    )

    Surface(
        modifier.fillMaxWidth(),
        shape = shape,
        color = c.s2,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .testTag("file-group-toggle")
                    .focusRing(shape)
                    .handPointer()
                    .clickable(onClickLabel = if (expanded) tr("Collapse files", "折叠文件列表") else tr("Expand files", "展开文件列表")) {
                        expanded = !expanded
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy((-4).dp)) {
                    badgeFiles.forEach { reference ->
                        FileTypeBadge(reference, Modifier.background(c.s2, RoundedCornerShape(7.dp)).padding(1.dp))
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = TrefoilType.meta.copy(fontSize = 13.sp, color = c.text, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!expanded) {
                        Text(
                            compactFilePreviewText(files),
                            Modifier.padding(top = 2.dp),
                            style = TrefoilType.mono.copy(fontSize = 11.5.sp),
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    TfIcons.ChevronRight,
                    null,
                    Modifier.size(16.dp).graphicsLayer { rotationZ = chevronRotation.value },
                    tint = c.muted,
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (animationsOff) EnterTransition.None else expandVertically(tween(200, easing = ComposerEmphasizedDecelerate)) + fadeIn(tween(150)),
                exit = if (animationsOff) ExitTransition.None else shrinkVertically(tween(170, easing = ComposerEmphasizedAccelerate)) + fadeOut(tween(110)),
            ) {
                Column(
                    if (animationsOff) Modifier else Modifier.animateContentSize(tween(180, easing = ComposerEmphasizedDecelerate)),
                ) {
                    HorizontalDivider(color = c.line)
                    val visibleFiles = if (showAll || files.size <= COMPACT_GROUP_PREVIEW_LIMIT) files else files.take(COMPACT_GROUP_PREVIEW_LIMIT)
                    visibleFiles.forEachIndexed { index, reference ->
                        if (index > 0) HorizontalDivider(color = c.line.copy(alpha = 0.6f))
                        key(reference.identity) { CompactFileRow(reference) }
                    }
                    if (!showAll && files.size > COMPACT_GROUP_PREVIEW_LIMIT) {
                        HorizontalDivider(color = c.line.copy(alpha = 0.6f))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .testTag("file-group-show-all")
                                .handPointer()
                                .clickable { showAll = true }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                tr("Show all ${files.size} files", "显示全部 ${files.size} 个文件"),
                                style = TrefoilType.meta.copy(fontSize = 12.sp),
                                color = c.accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The compact action set shared by list rows and tiles: cancel, share + open/install, or (re)try download. */
@Composable
private fun FileQuickActions(reference: RemoteFileReference, buttonSize: androidx.compose.ui.unit.Dp = 34.dp) {
    val ui = LocalFileDownloadUi.current
    val key = ui.keyFor(reference)
    val state = ui.downloads[key]
    val completed = state?.completed?.takeIf { state.status == DownloadStatus.Complete }
    val iconSize = if (buttonSize < 34.dp) 15.dp else 17.dp
    when {
        state?.status == DownloadStatus.Downloading -> TfIconButton(
            Icons.Default.Close,
            tr("Cancel download ${reference.fileName}", "取消下载 ${reference.fileName}"),
            { ui.dispatch(reference, ui.onCancel) },
            modifier = Modifier.size(buttonSize),
            iconSize = iconSize,
        )
        completed != null -> Row(verticalAlignment = Alignment.CenterVertically) {
            TfIconButton(
                Icons.Default.Share,
                tr("Share ${reference.fileName}", "分享 ${reference.fileName}"),
                { ui.onShare(completed) },
                modifier = Modifier.size(buttonSize),
                iconSize = iconSize,
            )
            TfIconButton(
                if (completed.isApk) Icons.Default.InstallMobile else Icons.Default.OpenInNew,
                if (completed.isApk) tr("Install ${reference.fileName}", "安装 ${reference.fileName}") else tr("Open ${reference.fileName}", "打开 ${reference.fileName}"),
                { if (completed.isApk) ui.onInstall(completed) else ui.onOpen(completed) },
                modifier = Modifier.size(buttonSize),
                iconSize = iconSize,
                tint = Tf.colors.accent,
            )
        }
        else -> {
            val retry = state?.status in setOf(DownloadStatus.Cancelled, DownloadStatus.Failed)
            TfIconButton(
                if (retry) Icons.Default.Refresh else Icons.Default.Download,
                if (retry) tr("Retry download ${reference.fileName}", "重试下载 ${reference.fileName}") else tr("Download ${reference.fileName}", "下载 ${reference.fileName}"),
                { ui.dispatch(reference, ui.onDownload) },
                modifier = Modifier.size(buttonSize),
                iconSize = iconSize,
                enabled = ui.canDownload && key != null,
            )
        }
    }
}

/** Subtitle for a compact row or tile; null when there is nothing beyond the name to say. */
@Composable
private fun compactFileSubtitle(reference: RemoteFileReference, state: FileDownloadState?, bytesPerSecond: Long?): String? {
    val completed = state?.completed?.takeIf { state.status == DownloadStatus.Complete }
    return when {
        completed != null -> tr("${fileByteLabel(completed.sizeBytes)} · Saved", "${fileByteLabel(completed.sizeBytes)} · 已保存")
        state?.status == DownloadStatus.Downloading -> transferProgressLabel(state.bytesDownloaded, state.totalBytes, bytesPerSecond)
        state?.status == DownloadStatus.Failed -> state.error ?: tr("Download failed", "下载失败")
        state?.status == DownloadStatus.Cancelled -> state.error ?: tr("Download cancelled", "下载已取消")
        reference.isApkFile() -> listOfNotNull(tr("Android package", "Android 安装包"), reference.sizeBytes?.let(::fileByteLabel)).joinToString(" · ")
        reference.sizeBytes != null -> fileByteLabel(reference.sizeBytes!!)
        else -> null
    }
}

@Composable
private fun TransferBar(state: FileDownloadState, modifier: Modifier = Modifier) {
    val total = state.totalBytes
    if (total != null && total > 0) {
        val animationsOff = rememberAnimationsOff()
        val targetProgress = (state.bytesDownloaded.toDouble() / total).coerceIn(0.0, 1.0).toFloat()
        val animatedProgress = animateFloatAsState(
            targetValue = targetProgress,
            animationSpec = tween(durationMillis = if (animationsOff) 0 else 160),
            label = "transfer-bar-progress",
        )
        LinearProgressIndicator(
            progress = { animatedProgress.value },
            modifier = modifier.fillMaxWidth().height(3.dp),
            color = Tf.colors.blue,
            trackColor = Tf.colors.s3,
            drawStopIndicator = {},
        )
    } else {
        LinearProgressIndicator(modifier.fillMaxWidth().height(3.dp), color = Tf.colors.blue, trackColor = Tf.colors.s3)
    }
}

@Composable
internal fun CompactFileRow(reference: RemoteFileReference, modifier: Modifier = Modifier, superseded: Boolean = false) {
    val ui = LocalFileDownloadUi.current
    val state = ui.downloads[ui.keyFor(reference)]
    val completed = state?.completed?.takeIf { state.status == DownloadStatus.Complete }
    val downloading = state?.status == DownloadStatus.Downloading
    val failedOrCancelled = state?.status in setOf(DownloadStatus.Failed, DownloadStatus.Cancelled)
    val rate = rememberTransferRate(reference.identity, state?.bytesDownloaded ?: 0L, downloading)
    val subtitle = compactFileSubtitle(reference, state, rate)

    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FileTypeBadge(reference, Modifier.widthIn(min = 34.dp).then(if (superseded) Modifier.alpha(.5f) else Modifier))
        Column(Modifier.weight(1f).then(if (superseded) Modifier.alpha(.55f) else Modifier)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    completed?.displayName ?: reference.fileName,
                    Modifier.weight(1f, fill = false),
                    style = TrefoilType.mono.copy(fontSize = 12.5.sp),
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                if (superseded) {
                    Text(
                        tr("Superseded", "已替代"),
                        Modifier.padding(start = 6.dp).background(Tf.colors.amberSoft, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                        style = TrefoilType.meta.copy(fontSize = 9.5.sp),
                        color = Tf.colors.amber,
                        maxLines = 1,
                    )
                }
            }
            if (subtitle != null) {
                Text(
                    subtitle,
                    Modifier.padding(top = 2.dp),
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                    color = if (failedOrCancelled) MaterialTheme.colorScheme.error else Tf.colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (downloading) TransferBar(state, Modifier.padding(top = 4.dp))
        }
        FileQuickActions(reference)
    }
}

/** Half-width card for a non-priority file inside the tray. */
@Composable
internal fun FileTile(reference: RemoteFileReference, modifier: Modifier = Modifier) {
    val ui = LocalFileDownloadUi.current
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val state = ui.downloads[ui.keyFor(reference)]
    val completed = state?.completed?.takeIf { state.status == DownloadStatus.Complete }
    val downloading = state?.status == DownloadStatus.Downloading
    val failedOrCancelled = state?.status in setOf(DownloadStatus.Failed, DownloadStatus.Cancelled)
    val rate = rememberTransferRate(reference.identity, state?.bytesDownloaded ?: 0L, downloading)
    val subtitle = compactFileSubtitle(reference, state, rate)
    val tileBorder by animateColorAsState(
        targetValue = when {
            completed != null -> c.accent.copy(alpha = 0.35f)
            failedOrCancelled -> c.red.copy(alpha = 0.35f)
            downloading -> c.blue.copy(alpha = 0.45f)
            else -> c.line
        },
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate),
        label = "file-tile-border",
    )
    Surface(
        modifier.testTag("file-tile"),
        shape = RoundedCornerShape(12.dp),
        color = c.s2,
        contentColor = c.text,
        border = BorderStroke(1.dp, tileBorder),
    ) {
        Column(Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileTypeBadge(reference)
                Spacer(Modifier.weight(1f))
                FileQuickActions(reference, buttonSize = 30.dp)
            }
            Text(
                completed?.displayName ?: reference.fileName,
                Modifier.padding(top = 4.dp, end = 6.dp),
                style = TrefoilType.mono.copy(fontSize = 12.sp),
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            if (downloading) TransferBar(state, Modifier.padding(top = 6.dp, end = 6.dp))
            if (subtitle != null) {
                Text(
                    subtitle,
                    Modifier.padding(top = 4.dp, end = 6.dp),
                    style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                    color = if (failedOrCancelled) MaterialTheme.colorScheme.error else Tf.colors.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Square type tile at the start of a hero card: kind colours at rest, percent while downloading, "!" after a failure. */
@Composable
private fun ArtifactTile(reference: RemoteFileReference, state: FileDownloadState?) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val (kindFg, kindBg) = reference.artifactKind().badgeColors()
    val ready = state?.status == DownloadStatus.Complete && state.completed != null
    val (targetBg, targetFg, label) = when (state?.status) {
        DownloadStatus.Downloading -> {
            val total = state.totalBytes
            val percent = if (total != null && total > 0) "${(state.bytesDownloaded * 100 / total).coerceIn(0, 100)}%" else "…"
            Triple(c.blueSoft, c.blue, percent)
        }
        DownloadStatus.Failed, DownloadStatus.Cancelled -> Triple(c.red.copy(alpha = .14f), c.red, "!")
        else -> if (ready && reference.isApkFile()) Triple(c.accent, c.onAccent, reference.badgeLabel()) else Triple(kindBg, kindFg, reference.badgeLabel())
    }
    val colorSpec = tween<Color>(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate)
    val bg by animateColorAsState(targetBg, colorSpec, label = "artifact-tile-bg")
    val fg by animateColorAsState(targetFg, colorSpec, label = "artifact-tile-fg")
    Box(Modifier.size(44.dp).background(bg, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        RollingNumericText(
            text = label,
            style = TrefoilType.mono.copy(fontSize = if (label.length > 3) 10.5.sp else 12.sp, fontWeight = FontWeight.Bold),
            color = fg,
        )
    }
}

@Composable
private fun HeroTag(text: String, color: androidx.compose.ui.graphics.Color, background: androidx.compose.ui.graphics.Color) {
    Text(
        text,
        Modifier.background(background, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
        style = TrefoilType.meta.copy(fontSize = 10.5.sp),
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * The hero card for a priority deliverable (APK, attachment, tool output) or any lone file: type tile, name, tags, then one clear
 * next step: download, watch progress (with speed and time left) and cancel, install/open, or retry.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadFileCard(reference: RemoteFileReference, modifier: Modifier = Modifier) {
    val ui = LocalFileDownloadUi.current
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val key = ui.keyFor(reference)
    val state = ui.downloads[key]
    val completed = state?.completed?.takeIf { state.status == DownloadStatus.Complete }
    val downloading = state?.status == DownloadStatus.Downloading
    val failed = state?.status in setOf(DownloadStatus.Failed, DownloadStatus.Cancelled)
    val apk = reference.isApkFile()
    val rate = rememberTransferRate(reference.identity, state?.bytesDownloaded ?: 0L, downloading)
    val colorSpec = tween<Color>(durationMillis = if (animationsOff) 0 else 200, easing = ComposerEmphasizedDecelerate)
    val container by animateColorAsState(
        targetValue = when {
            completed != null -> c.accentSoft.copy(alpha = if (c.isDark) .55f else .7f)
            failed -> c.red.copy(alpha = .07f)
            else -> c.s1
        },
        animationSpec = colorSpec,
        label = "file-card-container",
    )
    val border by animateColorAsState(
        targetValue = when {
            completed != null -> c.accent.copy(alpha = .35f)
            failed -> c.red.copy(alpha = .35f)
            downloading -> c.blue.copy(alpha = .45f)
            else -> c.line
        },
        animationSpec = colorSpec,
        label = "file-card-border",
    )
    Surface(
        modifier.fillMaxWidth().testTag("file-hero-card"),
        shape = RoundedCornerShape(16.dp),
        color = container,
        contentColor = c.text,
        border = BorderStroke(1.dp, border),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ArtifactTile(reference, state)
                Column(Modifier.weight(1f)) {
                    Text(
                        completed?.displayName ?: reference.fileName,
                        style = TrefoilType.mono.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                    FlowRow(
                        Modifier.padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (apk) HeroTag(tr("Android package", "Android 安装包"), c.muted, c.text.copy(alpha = .06f))
                        val size = completed?.sizeBytes ?: reference.sizeBytes
                        if (size != null && !downloading) HeroTag(fileByteLabel(size), c.muted, c.text.copy(alpha = .06f))
                        when {
                            completed != null -> HeroTag(tr("✓ Saved to Downloads/Temu3Code", "✓ 已保存到 Downloads/Temu3Code"), c.accent, c.accentSoft)
                            state?.status == DownloadStatus.Failed -> HeroTag(state.error ?: tr("Download failed", "下载失败"), c.red, c.red.copy(alpha = .12f))
                            state?.status == DownloadStatus.Cancelled -> HeroTag(state.error ?: tr("Download cancelled", "下载已取消"), c.red, c.red.copy(alpha = .12f))
                        }
                    }
                }
            }
            when {
                downloading -> {
                    TransferBar(state, Modifier.padding(top = 12.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        RollingNumericText(
                            text = transferProgressLabel(state.bytesDownloaded, state.totalBytes, rate),
                            modifier = Modifier.weight(1f),
                            style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                            color = c.muted,
                            overflow = TextOverflow.Ellipsis,
                            allowTrailingEllipsis = true,
                        )
                        TfIconButton(
                            Icons.Default.Close,
                            tr("Cancel download ${reference.fileName}", "取消下载 ${reference.fileName}"),
                            { ui.dispatch(reference, ui.onCancel) },
                            modifier = Modifier.size(34.dp),
                            iconSize = 17.dp,
                        )
                    }
                }
                completed != null -> Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { if (completed.isApk) ui.onInstall(completed) else ui.onOpen(completed) },
                        modifier = Modifier.weight(1f).height(40.dp).handPointer(),
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    ) {
                        Icon(if (completed.isApk) Icons.Default.InstallMobile else Icons.Default.OpenInNew, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (completed.isApk) tr("Install", "安装") else tr("Open", "打开"), fontWeight = FontWeight.SemiBold)
                    }
                    TfIconButton(Icons.Default.Share, tr("Share ${reference.fileName}", "分享 ${reference.fileName}"), { ui.onShare(completed) }, modifier = Modifier.size(40.dp), iconSize = 18.dp)
                    TfIconButton(
                        Icons.Default.Refresh,
                        tr("Download fresh copy of ${reference.fileName}", "重新下载 ${reference.fileName}"),
                        { ui.dispatch(reference, ui.onDownload) },
                        modifier = Modifier.size(40.dp),
                        iconSize = 18.dp,
                        enabled = ui.canDownload && key != null,
                    )
                }
                else -> {
                    val label = if (failed) tr("Retry download ${reference.fileName}", "重试下载 ${reference.fileName}") else tr("Download ${reference.fileName}", "下载 ${reference.fileName}")
                    val accent = if (failed) c.red else c.accent
                    OutlinedButton(
                        onClick = { ui.dispatch(reference, ui.onDownload) },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(40.dp).handPointer().semantics { contentDescription = label },
                        enabled = ui.canDownload && key != null,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, accent.copy(alpha = if (ui.canDownload && key != null) .5f else .2f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = accent),
                    ) {
                        Icon(if (failed) Icons.Default.Refresh else Icons.Default.Download, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (failed) tr("Retry", "重试") else tr("Download", "下载"), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** One decimal in binary units; the unit is chosen after rounding, so a size just under the next unit reads "1.0 MB", never "1024.0 KB". */
internal fun fileByteLabel(bytes: Long): String {
    if (bytes < 1024) return "${bytes.coerceAtLeast(0)} B"
    var value = bytes / 1024.0
    for (unit in listOf("KB", "MB")) {
        val text = String.format(Locale.ROOT, "%.1f", value)
        if (text.toDouble() < 1024) return "$text $unit"
        value /= 1024
    }
    return String.format(Locale.ROOT, "%.1f GB", value)
}
