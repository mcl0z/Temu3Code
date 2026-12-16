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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.core.model.remoteFiles
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.handPointer

/** One assistant turn's files in the thread library, newest turn first. */
internal data class ThreadArtifactGroup(val messageId: String, val createdAt: String?, val files: List<RemoteFileReference>)

/**
 * Collects every finished assistant message's files, newest first; a file mentioned again keeps only its newest mention.
 * Extraction is cached per message so a long thread is not re-parsed on every streaming update.
 */
internal class ThreadArtifactIndex {
    private val cache = HashMap<String, Pair<Int, List<RemoteFileReference>>>()

    fun collect(messages: List<ConversationMessage>): List<ThreadArtifactGroup> {
        val seen = HashSet<String>()
        val groups = ArrayList<ThreadArtifactGroup>()
        for (message in messages.asReversed()) {
            if (message.role != "assistant" || message.streaming) continue
            val stamp = message.hashCode()
            val files = cache[message.id]?.takeIf { it.first == stamp }?.second
                ?: message.remoteFiles().also { cache[message.id] = stamp to it }
            val fresh = files.filter { seen.add(it.identity) }
            if (fresh.isNotEmpty()) groups += ThreadArtifactGroup(message.id, message.createdAt, fresh)
        }
        return groups
    }
}

/** A build's name with its version numbers blanked, so `app-1.2-release.apk` and `app-1.3-release.apk` compare equal. */
internal fun versionlessName(fileName: String): String = fileName.lowercase().replace(Regex("\\d+"), "#")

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

/** Self-contained header action and modal sheet host for a thread's deliverables. */
@Composable
internal fun ThreadArtifactsAction(
    enabled: Boolean,
    environmentId: String?,
    threadId: String?,
    messages: List<ConversationMessage>,
) {
    if (!enabled) return
    val index = remember(environmentId, threadId) { ThreadArtifactIndex() }
    val groups = remember(index, messages) { index.collect(messages) }
    val count = groups.sumOf { it.files.size }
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

private val ArtifactSheetDialogWidth = 560.dp

/** Every file the thread produced: filter by kind, newest turn first, older rebuilds marked as superseded. */
@Composable
internal fun ThreadArtifactsSheet(groups: List<ThreadArtifactGroup>, onDismiss: () -> Unit) {
    val ui = LocalFileDownloadUi.current
    val c = Tf.colors
    var filter by rememberSaveable { mutableStateOf(ArtifactFilter.All) }
    val allFiles = remember(groups) { groups.flatMap { it.files } }
    val superseded = remember(groups) { supersededArtifacts(groups) }
    val summary = remember(allFiles) { summarizeArtifacts(allFiles) }
    val visible = remember(groups, filter) {
        groups.map { it.copy(files = it.files.filter(filter::accepts)) }.filter { it.files.isNotEmpty() }
    }
    val unsaved = ui.unsavedFiles(allFiles.filterNot { it.identity in superseded })

    TfAdaptiveSheet(onDismiss = onDismiss, dialogMaxWidth = ArtifactSheetDialogWidth) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp).testTag("thread-artifacts-sheet")) {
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
                    item(key = "header:${group.messageId}") {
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
                    item(key = "files:${group.messageId}") {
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
