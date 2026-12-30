package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.handPointer

/** One assistant turn's files in the thread library, newest turn first. */
internal data class ThreadArtifactGroup(val messageId: String, val createdAt: String?, val files: List<RemoteFileReference>)

/**
 * Collects every finished assistant message's files, newest first; a file mentioned again keeps only its newest mention.
 * Extraction is cached per message so a long thread is not re-parsed on every streaming update.
 */
internal class ThreadArtifactIndex {
    private class CachedMessageFiles(
        val messageRef: ConversationMessage,
        val text: String,
        val attachments: List<*>,
        val files: List<RemoteFileReference>,
    )

    private val cache = HashMap<String, CachedMessageFiles>()
    private var hasSnapshot: Boolean = false
    private var lastSettledCount: Int = -1
    private var lastPrefixAllSettled: Boolean = false
    private var lastFirstSettled: ConversationMessage? = null
    private var lastMidSettled: ConversationMessage? = null
    private var lastFinalSettled: ConversationMessage? = null
    private var lastDrawsInline: Boolean = false
    private var lastGroups: List<ThreadArtifactGroup> = emptyList()

    fun collect(
        messages: List<ConversationMessage>,
        drawsInline: Boolean = false,
    ): List<ThreadArtifactGroup> {
        if (canShortCircuitStreamingTail(messages, drawsInline)) {
            return lastGroups
        }

        var settledCount = 0
        var firstSettled: ConversationMessage? = null
        var finalSettled: ConversationMessage? = null
        var seenStreamingBeforeSettled = false
        var sawStreaming = false
        for (i in messages.indices) {
            val msg = messages[i]
            if (msg.streaming) {
                sawStreaming = true
            } else {
                if (sawStreaming) seenStreamingBeforeSettled = true
                if (firstSettled == null) firstSettled = msg
                finalSettled = msg
                settledCount++
            }
        }
        val prefixAllSettled = !seenStreamingBeforeSettled
        val midSettled = if (prefixAllSettled && settledCount > 2) messages[settledCount / 2] else null

        val seen = HashSet<String>()
        val liveIds = HashSet<String>(messages.size)
        val groups = ArrayList<ThreadArtifactGroup>()
        for (message in messages.asReversed()) {
            if (message.role != "assistant" || message.streaming) continue
            // Plain replies have neither attachments nor possible path delimiters. Avoid
            // hashing and caching each such message when rebuilding the badge on entry.
            if (message.attachments.isEmpty() && '/' !in message.text && '%' !in message.text) continue
            liveIds += message.id
            val cached = cache[message.id]
            val files = if (cached != null &&
                (cached.messageRef === message || (cached.text == message.text && cached.attachments == message.attachments))
            ) {
                cached.files
            } else {
                MessageArtifactExtractionCache.remoteFiles(message).also { extracted ->
                    cache[message.id] = CachedMessageFiles(
                        messageRef = message,
                        text = message.text,
                        attachments = message.attachments,
                        files = extracted,
                    )
                }
            }
            if (files.isEmpty()) continue
            val fresh = files.filter { seen.add(it.identity) }
            if (fresh.isNotEmpty()) groups += ThreadArtifactGroup(message.id, message.createdAt, fresh)
        }
        if (cache.size > liveIds.size) {
            cache.keys.retainAll(liveIds)
        }

        val resolvedGroups: List<ThreadArtifactGroup> = when {
            groups.isEmpty() -> emptyList()
            groups == lastGroups -> lastGroups
            else -> groups
        }
        hasSnapshot = true
        lastSettledCount = settledCount
        lastPrefixAllSettled = prefixAllSettled
        lastFirstSettled = firstSettled
        lastMidSettled = midSettled
        lastFinalSettled = finalSettled
        lastDrawsInline = drawsInline
        lastGroups = resolvedGroups
        return resolvedGroups
    }

    private fun canShortCircuitStreamingTail(
        messages: List<ConversationMessage>,
        drawsInline: Boolean,
    ): Boolean {
        if (!hasSnapshot || drawsInline != lastDrawsInline || !lastPrefixAllSettled) return false
        val settled = lastSettledCount
        if (messages.size <= settled) return false
        for (i in settled until messages.size) {
            if (!messages[i].streaming) return false
        }
        if (settled == 0) return true
        if (messages[0] !== lastFirstSettled || messages[settled - 1] !== lastFinalSettled) return false
        if (settled > 2 && messages[settled / 2] !== lastMidSettled) return false
        return true
    }
}

private val EXPLICIT_VERSION_SUFFIX_REGEX = Regex("""(?:[-_ ](?:v\d+(?:\.\d+)*|\d+(?:\.\d+)+)|\s+\(\d+\))$""")
private val CUSTOM_BUILD_REGEX = Regex("""(?<=\d)-custom\d+(?=-(?:release|debug)$)""")
private val ANDROID_BUILD_REGEX = Regex("""-\d+(?:\.\d+)*(?=-(?:release|debug)$)""")

/**
 * Normalizes custom build numbers and strips version suffixes (`-v1.2`, `_v3`, ` v2`, ` (1)`) before the file extension so
 * `app-v1.2.apk` and `app-v1.3.apk` compare equal while `part1.zip` / `part2.zip` stay distinct.
 */
internal fun versionlessName(fileName: String): String {
    val lower = fileName.lowercase(java.util.Locale.ROOT)
    val dot = lower.lastIndexOf('.')
    val hasExt = dot > 0 && dot < lower.lastIndex
    val stem = if (hasExt) lower.substring(0, dot) else lower
    val ext = if (hasExt) lower.substring(dot) else ""
    var normalized = stem.replace(CUSTOM_BUILD_REGEX, "-custom")
    if (ext == ".apk" || ext == ".aab") normalized = normalized.replace(ANDROID_BUILD_REGEX, "")
    while (true) {
        val stripped = normalized.replace(EXPLICIT_VERSION_SUFFIX_REGEX, "")
        if (stripped == normalized || stripped.isBlank()) break
        normalized = stripped
    }
    return normalized + ext
}

/** Packages and archives that a newer turn produced again under the same versionless name. */
internal fun supersededArtifacts(groupsNewestFirst: List<ThreadArtifactGroup>): Set<String> {
    val newer = HashSet<String>()
    val superseded = HashSet<String>()
    for (group in groupsNewestFirst) {
        val here = HashSet<String>()
        for (file in group.files) {
            val kind = file.artifactKind()
            if (!kind.isPackage()) continue
            val name = versionlessName(file.fileName)
            if (name in newer) superseded += file.identity else here += name
        }
        newer += here
    }
    return superseded
}

internal enum class ArtifactFilter { All, Packages, Images, Documents }

internal fun ArtifactFilter.accepts(reference: RemoteFileReference): Boolean {
    val kind = reference.artifactKind()
    return when (this) {
        ArtifactFilter.All -> true
        ArtifactFilter.Packages -> kind.isPackage()
        ArtifactFilter.Images -> kind == ArtifactKind.Image
        ArtifactFilter.Documents -> !kind.isPackage() && kind != ArtifactKind.Image
    }
}

/** Collects finished assistant deliverable groups for a thread, cached per message. */
@Composable
internal fun rememberThreadArtifactGroups(
    enabled: Boolean,
    environmentId: String?,
    threadId: String?,
    messages: List<ConversationMessage>,
): List<ThreadArtifactGroup> {
    if (!enabled) return emptyList()
    val drawsInline = LocalFileDownloadUi.current.imageLoader != null
    val index = remember(environmentId, threadId) { ThreadArtifactIndex() }
    return remember(index, TimelineSnapshotKey(messages), drawsInline) { index.collect(messages, drawsInline) }
}

/** Self-contained header action and modal sheet host for a thread's deliverables. */
@Composable
internal fun ThreadArtifactsAction(
    enabled: Boolean,
    environmentId: String?,
    threadId: String?,
    messages: List<ConversationMessage>,
) {
    if (!enabled) return
    val groups = rememberThreadArtifactGroups(enabled, environmentId, threadId, messages)
    val count = remember(groups) { groups.sumOf { it.files.size } }
    if (count == 0) return
    var open by rememberSaveable(environmentId, threadId) { mutableStateOf(false) }
    ArtifactsHeaderButton(count, onClick = { open = true })
    if (open) ThreadArtifactsSheet(groups, onDismiss = { open = false })
}

/** Header pill: the box icon and how many files this thread produced. */
@Composable
internal fun ArtifactsHeaderButton(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val label = tr("Deliverables ($count)", "产物（$count）")
    Row(
        modifier
            .padding(horizontal = 4.dp)
            .testTag("conversation-artifacts-button")
            .semantics { contentDescription = label }
            .background(c.accentSoft, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .handPointer()
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Icons.Outlined.Inventory2, null, Modifier.size(15.dp), tint = c.accent)
        RollingNumberText(value = count, style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = c.accent)
    }
}

@Composable
private fun FilterPill(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = Tf.colors
    RollingNumericText(
        text = text,
        modifier = Modifier
            .background(if (selected) c.accent else c.s2, CircleShape)
            .clickable(role = Role.Tab, onClick = onClick)
            .handPointer()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
        color = if (selected) c.onAccent else c.muted,
    )
}

internal enum class ThreadLibraryPage { Deliverables, Changes }

/** Only offer tabs backed by content or a workspace browser. */
@Composable
internal fun ArtifactsFilesSegmentedBar(
    filesSelected: Boolean,
    artifactCount: Int,
    onSelectArtifacts: (() -> Unit)?,
    onSelectFiles: (() -> Unit)?,
    modifier: Modifier = Modifier,
    changesSelected: Boolean = false,
    onSelectChanges: (() -> Unit)? = null,
) {
    val showArtifacts = artifactCount > 0 && onSelectArtifacts != null
    val compact = showArtifacts && onSelectFiles != null && onSelectChanges != null
    if (listOf(showArtifacts, onSelectFiles != null, onSelectChanges != null).count { it } < 2) return
    val c = Tf.colors
    val trackShape = RoundedCornerShape(14.dp)
    val trackBg = if (c.hasBackdrop) c.s2.copy(alpha = 0.85f) else c.s2
    val selectedBg = if (c.hasBackdrop) c.s1.copy(alpha = 0.96f) else c.s1
    Surface(
        modifier = modifier.fillMaxWidth().testTag("artifacts-files-switcher"),
        shape = trackShape,
        color = trackBg,
        border = BorderStroke(1.dp, c.line.copy(alpha = if (c.hasBackdrop) 0.5f else 0.65f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showArtifacts) ArtifactsFilesSegmentedTab(
                selected = !filesSelected && !changesSelected,
                icon = TfIcons.Layers,
                label = if (compact) tr("Outputs", "产物") else tr("Deliverables", "本轮产物"),
                count = artifactCount.takeUnless { compact },
                selectedBg = selectedBg,
                onClick = onSelectArtifacts,
                modifier = Modifier.weight(1f).testTag("switcher-tab-artifacts"),
            )
            if (onSelectChanges != null) ArtifactsFilesSegmentedTab(
                selected = changesSelected,
                icon = TfIcons.Changes,
                label = tr("Changes", "修改记录"),
                count = null,
                selectedBg = selectedBg,
                onClick = onSelectChanges,
                modifier = Modifier.weight(1f).testTag("switcher-tab-changes"),
            )
            if (onSelectFiles != null) ArtifactsFilesSegmentedTab(
                selected = filesSelected,
                icon = TfIcons.Folder,
                label = if (compact) tr("Files", "文件") else tr("Files", "工作区文件"),
                count = null,
                selectedBg = selectedBg,
                onClick = onSelectFiles,
                modifier = Modifier.weight(1f).testTag("switcher-tab-files"),
            )
        }
    }
}

@Composable
private fun ArtifactsFilesSegmentedTab(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    count: Int?,
    selectedBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val tabShape = RoundedCornerShape(11.dp)
    val contentColor = if (selected) c.text else c.muted
    val iconColor = if (selected) c.accent else c.muted
    Surface(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(tabShape)
            .then(if (!selected) Modifier.clickable(role = Role.Tab, onClick = onClick).handPointer() else Modifier)
            .semantics {
                this.selected = selected
                role = Role.Tab
            },
        shape = tabShape,
        color = if (selected) selectedBg else Color.Transparent,
        contentColor = contentColor,
        border = if (selected) BorderStroke(0.5.dp, c.line.copy(alpha = 0.65f)) else null,
        shadowElevation = if (selected && !c.hasBackdrop) 1.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(icon, null, Modifier.size(15.dp), tint = iconColor)
            Text(
                text = label,
                style = TrefoilType.meta.copy(
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (count != null) {
                Box(
                    modifier = Modifier
                        .background(if (selected) c.accentSoft else c.s3.copy(alpha = 0.7f), CircleShape)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    RollingNumberText(
                        value = count,
                        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = if (selected) c.accent else c.muted,
                    )
                }
            }
        }
    }
}

private val ArtifactSheetDialogWidth = 560.dp

/** Every file the thread produced: filter by kind, newest turn first, older rebuilds marked as superseded. */
@Composable
internal fun ThreadArtifactsSheet(
    groups: List<ThreadArtifactGroup>,
    onDismiss: () -> Unit,
    onSwitchToFiles: (() -> Unit)? = null,
    page: ThreadLibraryPage = ThreadLibraryPage.Deliverables,
    onPageChange: (ThreadLibraryPage) -> Unit = {},
    changeHistory: (@Composable () -> Unit)? = null,
) {
    val ui = LocalFileDownloadUi.current
    val c = Tf.colors
    var filter by rememberSaveable { mutableStateOf(ArtifactFilter.All) }
    val allFiles = remember(groups) { groups.flatMap { it.files } }
    val superseded = remember(groups) { supersededArtifacts(groups) }
    val summary = remember(allFiles) { summarizeArtifacts(allFiles) }
    val visible = remember(groups, filter) {
        groups.map { it.copy(files = it.files.filter(filter::accepts)) }.filter { it.files.isNotEmpty() }
    }
    val unsaved = remember(allFiles, superseded, ui.downloads) {
        ui.unsavedFiles(allFiles.filterNot { it.identity in superseded })
    }

    TfAdaptiveSheet(onDismiss = onDismiss, dialogMaxWidth = ArtifactSheetDialogWidth) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp).testTag("thread-artifacts-sheet")) {
            val showChanges = changeHistory != null && (page == ThreadLibraryPage.Changes || allFiles.isEmpty())
            ArtifactsFilesSegmentedBar(
                filesSelected = false,
                changesSelected = showChanges,
                artifactCount = allFiles.size,
                onSelectArtifacts = { onPageChange(ThreadLibraryPage.Deliverables) },
                onSelectChanges = if (changeHistory != null) ({ onPageChange(ThreadLibraryPage.Changes) }) else null,
                onSelectFiles = onSwitchToFiles,
                modifier = Modifier.padding(bottom = 14.dp),
            )
            if (showChanges) {
                changeHistory()
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Thread deliverables", "本对话产物"), style = TrefoilType.meta.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), color = c.text)
                    val parts = listOfNotNull(
                        tr(if (allFiles.size == 1) "1 file" else "${allFiles.size} files", "${allFiles.size} 个"),
                        tr(if (groups.size == 1) "from 1 turn" else "from ${groups.size} turns", "来自 ${groups.size} 个回合"),
                        summary.totalBytes?.takeIf { it > 0 }?.let { tr("${fileByteLabel(it)} total", "共 ${fileByteLabel(it)}") },
                    )
                    RollingNumericText(
                        text = parts.joinToString(" · "),
                        modifier = Modifier.padding(top = 2.dp),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        overflow = TextOverflow.Ellipsis,
                        allowTrailingEllipsis = true,
                    )
                }
                if (unsaved.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { unsaved.forEach { ui.dispatch(it, ui.onDownload) } },
                        enabled = ui.canDownload && ui.environmentId != null && ui.threadId != null,
                        modifier = Modifier.height(34.dp).testTag("thread-artifacts-save-all").handPointer(),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        border = BorderStroke(1.dp, c.line),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text),
                    ) {
                        Icon(Icons.Default.Download, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(tr("Save all", "全部保存"), style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterPill(tr("All ${allFiles.size}", "全部 ${allFiles.size}"), filter == ArtifactFilter.All) { filter = ArtifactFilter.All }
                if (summary.packages > 0) FilterPill(tr("Packages ${summary.packages}", "安装包 ${summary.packages}"), filter == ArtifactFilter.Packages) { filter = ArtifactFilter.Packages }
                if (summary.images > 0) FilterPill(tr("Images ${summary.images}", "图片 ${summary.images}"), filter == ArtifactFilter.Images) { filter = ArtifactFilter.Images }
                if (summary.others > 0) FilterPill(tr("Documents ${summary.others}", "文档 ${summary.others}"), filter == ArtifactFilter.Documents) { filter = ArtifactFilter.Documents }
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                visible.forEachIndexed { index, group ->
                    item(key = "header:${group.messageId}", contentType = "artifact-header") {
                        val time = artifactTimeLabel(group.createdAt)
                        Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 14.dp, bottom = 7.dp)) {
                            Text(
                                if (index == 0 && group.messageId == groups.firstOrNull()?.messageId) tr("Latest", "最新") else tr("Earlier", "更早"),
                                Modifier.weight(1f),
                                style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                                color = c.text.copy(alpha = .8f),
                            )
                            if (time != null) Text(time, style = TrefoilType.meta.copy(fontSize = 11.5.sp), color = c.muted)
                        }
                    }
                    item(key = "files:${group.messageId}", contentType = "artifact-group") {
                        Surface(
                            Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = c.s1,
                            contentColor = c.text,
                            border = BorderStroke(1.dp, c.line),
                        ) {
                            Column {
                                group.files.forEachIndexed { fileIndex, reference ->
                                    if (fileIndex > 0) HorizontalDivider(color = c.line.copy(alpha = .6f))
                                    key(reference.identity) { CompactFileRow(reference, superseded = reference.identity in superseded) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
