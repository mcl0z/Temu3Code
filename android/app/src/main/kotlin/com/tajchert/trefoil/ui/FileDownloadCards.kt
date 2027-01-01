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
import com.tajchert.trefoil.ui.adaptive.zoomedWindowSizeDp
import com.tajchert.trefoil.ui.htmlrender.HtmlFilePreview
import com.tajchert.trefoil.ui.htmlrender.LocalPreviewVisible
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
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
    val previewHostText: (suspend (String, String, String) -> String?)? = null,
)
internal val LocalFileDownloadUi = compositionLocalOf { FileDownloadUi() }

private const val COMPACT_GROUP_PREVIEW_LIMIT = 6
private const val COMPACT_HEADER_PREVIEW_NAMES = 2
private const val HERO_COLLAPSE_LIMIT = 2

private val ARTIFACT_VARIANT_PATTERNS: List<Pair<Regex, String>> = listOf(
    Regex("(?i)(?:^|[-_.])arm64[-_]?v8a(?:$|[-_.])") to "arm64-v8a",
    Regex("(?i)(?:^|[-_.])armeabi[-_]?v7a(?:$|[-_.])") to "armeabi-v7a",
    Regex("(?i)(?:^|[-_.])universal(?:$|[-_.])") to "universal",
    Regex("(?i)(?:^|[-_.])x86_64(?:$|[-_.])") to "x86_64",
    Regex("(?i)(?:^|[-_.])x86(?:$|[-_.])") to "x86",
    Regex("(?i)(?:^|[-_.])aarch64(?:$|[-_.])") to "arm64",
    Regex("(?i)(?:^|[-_.])win(?:dows)?[-_]?x?64(?:$|[-_.])") to "win-x64",
    Regex("(?i)(?:^|[-_.])macos[-_]?arm64(?:$|[-_.])") to "mac-arm64",
    Regex("(?i)(?:^|[-_.])debug(?:$|[-_.])") to "debug",
    Regex("(?i)(?:^|[-_.])release(?:$|[-_.])") to "release",
)

/** Extracts a concise ABI/variant chip (e.g. `arm64-v8a`, `universal`, `release`) from a deliverable file name. */
internal fun artifactVariantLabel(fileName: String): String? =
    ARTIFACT_VARIANT_PATTERNS.firstOrNull { (regex, _) -> regex.containsMatchIn(fileName) }?.second

/** Orders multi-ABI deliverables so the most common targets (arm64-v8a, universal, generic release) surface first. */
internal fun prioritizeDeliverables(files: List<RemoteFileReference>): List<RemoteFileReference> {
    if (files.size <= 1) return files
    fun rank(file: RemoteFileReference): Int = when (artifactVariantLabel(file.fileName)) {
        "arm64-v8a", "arm64", "mac-arm64" -> 0
        "universal" -> 1
        "release", "win-x64" -> 2
        null -> 3
        "armeabi-v7a" -> 4
        "x86_64" -> 5
        "x86" -> 6
        "debug" -> 7
        else -> 3
    }
    return files.withIndex().sortedWith(compareBy({ rank(it.value) }, { it.index })).map { it.value }
}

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
            val filtered = extractAssistantMessageArtifacts(msg, drawsInline)
            for (ref in filtered) {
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

private const val MESSAGE_ARTIFACT_CACHE_CAPACITY = 512
private const val MESSAGE_ARTIFACT_CACHE_MAX_TEXT_LENGTH = 65_536

/**
 * Shared thread-safe bounded LRU cache for settled message artifact extraction (`remoteFiles()`
 * and `inlineMarkdownImagePaths()`), preventing `ThreadArtifactIndex` and `AssistantTurnArtifactMemo`
 * from scanning the same conversation history twice when opening a thread.
 */
internal object MessageArtifactExtractionCache {
    private data class Key(
        val messageId: String,
        val textLength: Int,
        val textHash: Int,
    )

    private class Entry(
        val role: String,
        val text: String,
        val attachments: List<RemoteFileReference>,
        val rawFiles: List<RemoteFileReference>?,
        val inlineImagePaths: Set<String>?,
    ) {
        fun matches(message: ConversationMessage): Boolean =
            role == message.role &&
                (text === message.text || text == message.text) &&
                attachments == message.attachments
    }

    private val lock = Any()
    private val map = object : LinkedHashMap<Key, Entry>(MESSAGE_ARTIFACT_CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Entry>?): Boolean =
            size > MESSAGE_ARTIFACT_CACHE_CAPACITY
    }

    fun remoteFiles(message: ConversationMessage): List<RemoteFileReference> {
        if (message.streaming || message.text.length > MESSAGE_ARTIFACT_CACHE_MAX_TEXT_LENGTH) {
            return message.remoteFiles()
        }
        val key = Key(message.id, message.text.length, message.text.hashCode())
        synchronized(lock) {
            val cached = map[key]
            if (cached != null && cached.matches(message) && cached.rawFiles != null) {
                return cached.rawFiles
            }
        }
        val extracted = message.remoteFiles()
        synchronized(lock) {
            val existing = map[key]
            val preservedImages = if (existing != null && existing.matches(message)) existing.inlineImagePaths else null
            map[key] = Entry(
                role = message.role,
                text = message.text,
                attachments = message.attachments,
                rawFiles = extracted,
                inlineImagePaths = preservedImages,
            )
        }
        return extracted
    }

    fun inlineImagePaths(message: ConversationMessage): Set<String> {
        if (!message.text.contains("![")) return emptySet()
        if (message.streaming || message.text.length > MESSAGE_ARTIFACT_CACHE_MAX_TEXT_LENGTH) {
            return inlineMarkdownImagePaths(message.text)
        }
        val key = Key(message.id, message.text.length, message.text.hashCode())
        synchronized(lock) {
            val cached = map[key]
            if (cached != null && cached.matches(message) && cached.inlineImagePaths != null) {
                return cached.inlineImagePaths
            }
        }
        val extracted = inlineMarkdownImagePaths(message.text)
        synchronized(lock) {
            val existing = map[key]
            val preservedFiles = if (existing != null && existing.matches(message)) existing.rawFiles else null
            map[key] = Entry(
                role = message.role,
                text = message.text,
                attachments = message.attachments,
                rawFiles = preservedFiles,
                inlineImagePaths = extracted,
            )
        }
        return extracted
    }
}

private fun extractAssistantMessageArtifacts(
    msg: ConversationMessage,
    drawsInline: Boolean,
): List<RemoteFileReference> {
    val rawFiles = MessageArtifactExtractionCache.remoteFiles(msg)
    if (rawFiles.isEmpty()) return emptyList()
    val excluded = if (drawsInline) {
        MessageArtifactExtractionCache.inlineImagePaths(msg)
    } else emptySet()
    if (excluded.isEmpty()) return rawFiles
    return rawFiles.filterNot { ref ->
        if (!ref.isInlineImage()) return@filterNot false
        val normalizedPath = ref.path?.let { markdownImageHostPath(it) ?: it }
        normalizedPath != null && normalizedPath in excluded
    }
}

/**
 * Session-scoped incremental memo for [resolveAssistantTurnArtifacts]:
 * - Caches per-settled-message file extraction + `inlineMarkdownImagePaths` keyed by `(text, attachments, drawsInline)`
 *   so streaming deltas never re-run full-text regexes or `parseMarkdown` over settled history messages.
 * - Reuses the exact `List<RemoteFileReference>` instance (`===`) for unchanged completed turns.
 * - Reuses the exact `Map<String, List<RemoteFileReference>>` instance (`===`) when all entries and value references
 *   match the previous pass (e.g. while only the active trailing turn is streaming).
 */
internal class AssistantTurnArtifactMemo {
    private class CachedMessageEntry(
        val id: String,
        val text: String,
        val attachments: List<*>,
        val drawsInline: Boolean,
        val nonBlankOrHasAttachments: Boolean,
        val files: List<RemoteFileReference>,
    )

    private class CachedTurnEntry(
        val members: Array<CachedMessageEntry>,
        val anchorId: String,
        val files: List<RemoteFileReference>,
    )

    private val messageCache = HashMap<String, CachedMessageEntry>()
    private val turnCache = HashMap<String, CachedTurnEntry>()
    private var lastMessages: List<ConversationMessage> = emptyList()
    private var lastTrailingTurnWorking: Boolean = false
    private var lastActiveRunId: String? = null
    private var lastRuns: List<com.tajchert.trefoil.core.model.ConversationRun> = emptyList()
    private var lastDrawsInline: Boolean = false
    private var lastResult: Map<String, List<RemoteFileReference>> = emptyMap()

    fun resolve(
        messages: List<ConversationMessage>,
        trailingTurnWorking: Boolean,
        activeRunId: String?,
        runs: List<com.tajchert.trefoil.core.model.ConversationRun>,
        drawsInline: Boolean,
    ): Map<String, List<RemoteFileReference>> {
        if (messages.isEmpty()) {
            lastMessages = emptyList()
            lastTrailingTurnWorking = trailingTurnWorking
            lastActiveRunId = activeRunId
            lastRuns = runs
            lastDrawsInline = drawsInline
            if (lastResult.isNotEmpty()) lastResult = emptyMap()
            return lastResult
        }
        if (drawsInline == lastDrawsInline &&
            trailingTurnWorking == lastTrailingTurnWorking &&
            activeRunId == lastActiveRunId &&
            runs === lastRuns &&
            (messages === lastMessages || isStreamingAssistantTailTextOnlyChange(lastMessages, messages))
        ) {
            lastMessages = messages
            return lastResult
        }
        lastMessages = messages
        lastTrailingTurnWorking = trailingTurnWorking
        lastActiveRunId = activeRunId
        lastRuns = runs
        lastDrawsInline = drawsInline
        val runsById = if (runs.isEmpty()) emptyMap() else runs.associateBy { it.id }
        val groups = ArrayList<ArrayList<ConversationMessage>>()
        var current = ArrayList<ConversationMessage>()
        for (msg in messages) {
            if (msg.role == "user") {
                if (current.isNotEmpty()) {
                    groups += current
                    current = ArrayList()
                }
            } else if (msg.role == "assistant") {
                current += msg
            }
        }
        if (current.isNotEmpty()) groups += current
        if (groups.isEmpty()) {
            if (lastResult.isNotEmpty()) lastResult = emptyMap()
            return lastResult
        }

        val hasTrailingUserMessage = messages.lastOrNull()?.role == "user"
        val result = HashMap<String, List<RemoteFileReference>>(groups.size)
        for (index in groups.indices) {
            val group = groups[index]
            val isTrailingAssistantGroup = index == groups.lastIndex && !hasTrailingUserMessage
            val groupActive = (isTrailingAssistantGroup && (trailingTurnWorking || activeRunId != null)) ||
                group.any { msg ->
                    if (msg.streaming) return@any true
                    val run = msg.runId?.let(runsById::get)
                    run != null && !run.turnEnded && run.status in ACTIVE_ARTIFACT_RUN_STATUSES
                }
            if (groupActive) continue

            val memberEntries = Array(group.size) { memberIndex ->
                settledEntryFor(group[memberIndex], drawsInline)
            }
            val turnKey = memberEntries.last().id
            val cachedTurn = turnCache[turnKey]
            if (cachedTurn != null && sameMembers(cachedTurn.members, memberEntries)) {
                if (cachedTurn.files.isNotEmpty()) {
                    result[cachedTurn.anchorId] = cachedTurn.files
                }
                continue
            }

            val aggregated = LinkedHashMap<String, RemoteFileReference>()
            for (entry in memberEntries) {
                for (ref in entry.files) {
                    aggregated.putIfAbsent(ref.identity, ref)
                }
            }
            val anchorId = (memberEntries.lastOrNull { it.nonBlankOrHasAttachments } ?: memberEntries.last()).id
            val nextFiles = if (aggregated.isEmpty()) {
                emptyList()
            } else {
                val candidate = aggregated.values.toList()
                val prevFiles = lastResult[anchorId] ?: cachedTurn?.takeIf { it.anchorId == anchorId }?.files
                if (prevFiles != null && prevFiles.isNotEmpty() && prevFiles == candidate) prevFiles else candidate
            }
            turnCache[turnKey] = CachedTurnEntry(memberEntries, anchorId, nextFiles)
            if (nextFiles.isNotEmpty()) {
                result[anchorId] = nextFiles
            }
        }

        if (sameArtifactMapReferences(lastResult, result)) {
            return lastResult
        }
        val settledMap: Map<String, List<RemoteFileReference>> = if (result.isEmpty()) emptyMap() else result
        lastResult = settledMap
        return settledMap
    }

    private fun settledEntryFor(msg: ConversationMessage, drawsInline: Boolean): CachedMessageEntry {
        val cached = messageCache[msg.id]
        if (cached != null &&
            cached.drawsInline == drawsInline &&
            cached.text == msg.text &&
            cached.attachments == msg.attachments
        ) {
            return cached
        }
        val extracted = extractAssistantMessageArtifacts(msg, drawsInline)
        return CachedMessageEntry(
            id = msg.id,
            text = msg.text,
            attachments = msg.attachments,
            drawsInline = drawsInline,
            nonBlankOrHasAttachments = msg.text.isNotBlank() || msg.attachments.isNotEmpty(),
            files = extracted,
        ).also { messageCache[msg.id] = it }
    }

    private fun sameMembers(a: Array<CachedMessageEntry>, b: Array<CachedMessageEntry>): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) {
            if (a[i] !== b[i]) return false
        }
        return true
    }

    private fun sameArtifactMapReferences(
        prev: Map<String, List<RemoteFileReference>>,
        next: Map<String, List<RemoteFileReference>>,
    ): Boolean {
        if (prev.size != next.size) return false
        if (prev.isEmpty()) return true
        for ((key, value) in next) {
            if (prev[key] !== value) return false
        }
        return true
    }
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
        else if (!drawsInline || message.role != "assistant") MessageArtifactExtractionCache.remoteFiles(message)
        else {
            val normalizedExcluded = if (excludePathsResolved) {
                excludePaths
            } else {
                buildSet {
                    excludePaths.forEach { add(markdownImageHostPath(it) ?: it) }
                    addAll(MessageArtifactExtractionCache.inlineImagePaths(message))
                }
            }
            val rawFiles = MessageArtifactExtractionCache.remoteFiles(message)
            if (normalizedExcluded.isEmpty()) {
                rawFiles
            } else {
                rawFiles.filterNot { ref ->
                    if (!ref.isInlineImage()) return@filterNot false
                    val normalizedPath = ref.path?.let { markdownImageHostPath(it) ?: it }
                    normalizedPath != null && normalizedPath in normalizedExcluded
                }
            }
        }
    }
    if (files.isEmpty()) return
    val edits = LocalArtifactEdits.current
    val counts = remember(edits, message.runId, message.role, files) {
        if (message.role == "assistant") edits?.counts(message.runId, files).orEmpty() else emptyMap()
    }
    CompositionLocalProvider(LocalArtifactCounts provides counts) {
        MessageFileCardContent(message.role, files, modifier)
    }
}

@Composable
private fun MessageFileCardContent(role: String, files: List<RemoteFileReference>, modifier: Modifier) {
    val partition = remember(files) { partitionMessageFiles(files) }
    if (showsArtifactTray(role, files.size, partition)) {
        ArtifactTray(files, partition, modifier.padding(top = 10.dp))
        return
    }
    val alignEnd = role == "user"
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

/** One turn's output: single clean container with divider-separated compact rows, smart multi-build folding, and no nested card borders. */
@Composable
internal fun ArtifactTray(files: List<RemoteFileReference>, partition: FileCardPartition, modifier: Modifier = Modifier) {
    val ui = LocalFileDownloadUi.current
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val summary = remember(files) { summarizeArtifacts(files) }
    val unsaved = remember(ui.downloads, ui.environmentId, ui.threadId, files) { ui.unsavedFiles(files) }
    val layout = remember(partition) { trayLayout(partition) }
    val orderedHeroes = remember(layout.heroes) { prioritizeDeliverables(layout.heroes) }
    val hasCollapsibleHeroes = orderedHeroes.size > HERO_COLLAPSE_LIMIT
    val heroesExpandedState = if (hasCollapsibleHeroes) {
        val trayKey = remember(files) { files.joinToString("\u0000") { it.identity } }
        rememberSaveable(trayKey) { mutableStateOf(false) }
    } else {
        null
    }
    val heroesExpanded = heroesExpandedState?.value == true

    val primaryHeroes = if (heroesExpanded || !hasCollapsibleHeroes) {
        orderedHeroes
    } else {
        orderedHeroes.take(HERO_COLLAPSE_LIMIT)
    }
    val hiddenHeroCount = (orderedHeroes.size - HERO_COLLAPSE_LIMIT).coerceAtLeast(0)
    val heroChevronRotation = if (hasCollapsibleHeroes && !animationsOff) {
        animateFloatAsState(
            targetValue = if (heroesExpanded) 90f else 0f,
            animationSpec = tween(durationMillis = 180, easing = ComposerEmphasizedDecelerate),
            label = "hero-overflow-chevron",
        ).value
    } else {
        if (heroesExpanded) 90f else 0f
    }
    Surface(
        modifier.fillMaxWidth().testTag("file-tray"),
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line.copy(alpha = 0.75f)),
    ) {
        Column {
            // Compact unified header
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.Inventory2, null, Modifier.size(16.dp), tint = c.accent)
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            tr("Deliverables", "本轮产物"),
                            style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            color = c.text,
                        )
                        RollingNumericText(
                            text = artifactSummaryText(summary),
                            style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                            color = c.muted,
                            overflow = TextOverflow.Ellipsis,
                            allowTrailingEllipsis = true,
                        )
                    }
                }
                if (unsaved.isNotEmpty()) {
                    val saveAllEnabled = ui.canDownload && ui.environmentId != null && ui.threadId != null
                    Surface(
                        onClick = { unsaved.forEach { ui.dispatch(it, ui.onDownload) } },
                        enabled = saveAllEnabled,
                        shape = RoundedCornerShape(999.dp),
                        color = c.accent.copy(alpha = if (saveAllEnabled) 0.13f else 0.06f),
                        contentColor = if (saveAllEnabled) c.accent else c.muted,
                        modifier = Modifier
                            .testTag("file-tray-save-all")
                            .tactileSpringPress(enabled = saveAllEnabled, pressedScale = 0.94f)
                            .handPointer(saveAllEnabled),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Default.Download, null, Modifier.size(13.dp))
                            Text(
                                tr("Save all", "全部保存"),
                                style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                }
            }

            val hairLine = c.line.copy(alpha = 0.48f)
            if (primaryHeroes.isNotEmpty()) {
                Column(
                    if (animationsOff || !hasCollapsibleHeroes) Modifier else Modifier.animateContentSize(TfMotion.SpatialIntSizeSpring),
                ) {
                    HorizontalDivider(color = hairLine)
                    primaryHeroes.forEachIndexed { index, reference ->
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 54.dp), color = hairLine)
                        key(reference.identity) { DownloadFileCard(reference, embedded = true) }
                    }
                    if (hiddenHeroCount > 0) {
                        HorizontalDivider(color = hairLine)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .testTag("file-tray-more-heroes")
                                .handPointer()
                                .clickable { heroesExpandedState?.let { it.value = !it.value } }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                if (heroesExpanded) {
                                    tr("Show fewer packages", "收起其余安装包")
                                } else {
                                    tr("Show $hiddenHeroCount more packages", "展开其余 $hiddenHeroCount 个安装包")
                                },
                                Modifier.weight(1f),
                                style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                color = c.accent,
                            )
                            Icon(
                                TfIcons.ChevronRight,
                                null,
                                Modifier.size(14.dp).graphicsLayer { rotationZ = heroChevronRotation },
                                tint = c.accent,
                            )
                        }
                    }
                }
            }

            val singleColumn = LocalWatchEnv.current.isWatchHardware ||
                LocalWatchConversationChrome.current != null ||
                zoomedWindowSizeDp().width < 300.dp
            if (layout.tiles.isNotEmpty() || layout.images.isNotEmpty()) {
                HorizontalDivider(color = hairLine)
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                }
            }

            if (layout.grouped.isNotEmpty()) {
                HorizontalDivider(color = hairLine)
                CompactFileGroupCard(layout.grouped, embedded = true)
            }
        }
    }
}

@Composable
internal fun CompactFileGroupCard(
    files: List<RemoteFileReference>,
    modifier: Modifier = Modifier,
    embedded: Boolean = false,
) {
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
    val counts = LocalArtifactCounts.current
    val deltas = remember(files, counts) { files.mapNotNull { counts[it] } }
    val baseTitle = tr("${files.size} files", "${files.size} 个文件")
    val statusParts = buildList {
        if (downloadingCount > 0) add(tr("$downloadingCount downloading", "$downloadingCount 个下载中"))
        if (savedCount > 0) add(tr("$savedCount saved", "$savedCount 个已保存"))
    }
    val title = if (statusParts.isEmpty()) baseTitle else "$baseTitle · ${statusParts.joinToString(" · ")}"
    // Up to three distinct type badges, overlapped, stand in for the generic file icon.
    val badgeFiles = remember(files) { files.distinctBy { it.badgeLabel() }.take(3) }
    val shape = RoundedCornerShape(14.dp)
    val badgeBacking = if (embedded) c.s1 else c.s2
    val chevronRotation = animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate),
        label = "file-group-chevron",
    )

    val groupBody: @Composable () -> Unit = {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .testTag("file-group-toggle")
                    .then(if (embedded) Modifier else Modifier.focusRing(shape))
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
                        FileTypeBadge(reference, Modifier.background(badgeBacking, RoundedCornerShape(7.dp)).padding(1.dp))
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = TrefoilType.meta.copy(fontSize = 13.sp, color = c.text, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (deltas.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            EditLineCounts(deltas.sumOf { it.first }, deltas.sumOf { it.second })
                            if (deltas.size < files.size) {
                                Text("${deltas.size}/${files.size}", style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.muted)
                            }
                        }
                    } else if (expanded && LocalArtifactEdits.current != null && files.any { it.path != null }) {
                        Text(tr("No line counts available", "暂无增删行数记录"), style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.muted)
                    }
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
                enter = if (animationsOff) EnterTransition.None else expandVertically(TfMotion.SpatialIntSizeSpring) + fadeIn(tween(150)),
                exit = if (animationsOff) ExitTransition.None else shrinkVertically(tween(170, easing = ComposerEmphasizedAccelerate)) + fadeOut(tween(110)),
            ) {
                Column {
                    HorizontalDivider(color = c.line.copy(alpha = 0.48f))
                    val visibleFiles = if (showAll || files.size <= COMPACT_GROUP_PREVIEW_LIMIT) files else files.take(COMPACT_GROUP_PREVIEW_LIMIT)
                    visibleFiles.forEachIndexed { index, reference ->
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 54.dp), color = c.line.copy(alpha = 0.4f))
                        key(reference.identity) { CompactFileRow(reference) }
                    }
                    if (!showAll && files.size > COMPACT_GROUP_PREVIEW_LIMIT) {
                        HorizontalDivider(color = c.line.copy(alpha = 0.48f))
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

    if (embedded) {
        Box(modifier.fillMaxWidth()) { groupBody() }
    } else {
        Surface(
            modifier.fillMaxWidth(),
            shape = shape,
            color = c.s2,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line.copy(alpha = 0.75f)),
        ) {
            groupBody()
        }
    }
}

internal fun RemoteFileReference.isHtmlDocument(): Boolean =
    fileName.endsWith(".html", ignoreCase = true) || fileName.endsWith(".htm", ignoreCase = true) ||
        mimeType?.substringBefore(';')?.trim().equals("text/html", ignoreCase = true)

@Composable
private fun HtmlPreviewAction(reference: RemoteFileReference, ui: FileDownloadUi, buttonSize: androidx.compose.ui.unit.Dp) {
    if (!reference.isHtmlDocument() || ui.htmlLoader == null || LocalDesktopWindowChrome.current == null ||
        ui.threadId == null || ui.environmentId == null || !LocalPreviewVisible.current) return
    var open by remember(reference.identity, ui.environmentId, ui.threadId) { mutableStateOf(false) }
    TfIconButton(
        Icons.Default.Visibility,
        tr("Preview ${reference.fileName}", "预览 ${reference.fileName}"),
        { open = true },
        modifier = Modifier.size(buttonSize).testTag("html-file-preview"),
        iconSize = 17.dp,
        enabled = ui.canDownload,
    )
    if (open) HtmlFilePreview(reference) { open = false }
}

/** The compact action set shared by list rows and tiles: cancel, share + open/install, or (re)try download. */
@Composable
private fun FileQuickActions(reference: RemoteFileReference, buttonSize: androidx.compose.ui.unit.Dp = 34.dp) {
    val ui = LocalFileDownloadUi.current
    val key = ui.keyFor(reference)
    val state = ui.downloads[key]
    val completed = state?.completed?.takeIf { state.status == DownloadStatus.Complete }
    val iconSize = if (buttonSize < 34.dp) 15.dp else 17.dp
    HtmlPreviewAction(reference, ui, buttonSize)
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
        else -> listOfNotNull(
            artifactVariantLabel(reference.fileName),
            reference.sizeBytes?.let(::fileByteLabel),
        ).joinToString(" · ").takeIf { it.isNotEmpty() }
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
        Md3WavyLinearProgressIndicator(
            modifier = modifier.fillMaxWidth(),
            color = Tf.colors.blue,
            trackColor = Tf.colors.s3,
            height = 5.dp,
            wavelength = 16.dp,
            strokeWidth = 2.dp,
        )
    }
}

@Composable
private fun ArtifactLineCounts(reference: RemoteFileReference) {
    val counts = LocalArtifactCounts.current[reference] ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { EditLineCounts(counts.first, counts.second) }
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
            ArtifactLineCounts(reference)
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
    val tileContainer by animateColorAsState(
        targetValue = when {
            completed != null -> c.accentSoft.copy(alpha = if (c.isDark) 0.45f else 0.65f)
            failedOrCancelled -> c.red.copy(alpha = 0.08f)
            downloading -> c.blueSoft.copy(alpha = 0.45f)
            else -> c.s2.copy(alpha = 0.72f)
        },
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate),
        label = "file-tile-container",
    )
    Surface(
        modifier.testTag("file-tile"),
        shape = RoundedCornerShape(12.dp),
        color = tileContainer,
        contentColor = c.text,
    ) {
        Column(Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileTypeBadge(reference)
                Spacer(Modifier.weight(1f))
                FileQuickActions(reference, buttonSize = 36.dp)
            }
            Text(
                completed?.displayName ?: reference.fileName,
                Modifier.padding(top = 4.dp, end = 6.dp),
                style = TrefoilType.mono.copy(fontSize = 12.sp),
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            ArtifactLineCounts(reference)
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
    Box(
        Modifier
            .widthIn(min = 36.dp)
            .heightIn(min = 36.dp)
            .background(bg, RoundedCornerShape(10.dp))
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        RollingNumericText(
            text = label,
            style = TrefoilType.mono.copy(fontSize = if (label.length > 3) 9.5.sp else 11.sp, fontWeight = FontWeight.Bold),
            color = fg,
        )
    }
}

@Composable
private fun HeroTag(text: String, color: androidx.compose.ui.graphics.Color, background: androidx.compose.ui.graphics.Color) {
    Text(
        text,
        Modifier.background(background, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
        style = TrefoilType.meta.copy(fontSize = 10.sp),
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * Compact, border-minimal deliverable row/card: type badge + file name & concise variant/size meta +
 * inline tactile pill action (download, cancel, or install/open + share/re-download).
 * When [embedded] is true (inside [ArtifactTray]), renders borderless as a clean list row.
 */
@Composable
internal fun DownloadFileCard(
    reference: RemoteFileReference,
    modifier: Modifier = Modifier,
    embedded: Boolean = false,
) {
    val ui = LocalFileDownloadUi.current
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val key = ui.keyFor(reference)
    val state = ui.downloads[key]
    val completed = state?.completed?.takeIf { state.status == DownloadStatus.Complete }
    val downloading = state?.status == DownloadStatus.Downloading
    val failed = state?.status in setOf(DownloadStatus.Failed, DownloadStatus.Cancelled)
    val rate = rememberTransferRate(reference.identity, state?.bytesDownloaded ?: 0L, downloading)
    val colorSpec = tween<Color>(durationMillis = if (animationsOff) 0 else 200, easing = ComposerEmphasizedDecelerate)
    val container by animateColorAsState(
        targetValue = when {
            completed != null -> c.accentSoft.copy(alpha = if (embedded) 0.30f else if (c.isDark) .50f else .65f)
            failed -> c.red.copy(alpha = .07f)
            embedded -> Color.Transparent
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
            else -> c.line.copy(alpha = 0.75f)
        },
        animationSpec = colorSpec,
        label = "file-card-border",
    )
    val variant = remember(reference.fileName) { artifactVariantLabel(reference.fileName) }
    val sizeLabel = remember(completed?.sizeBytes, reference.sizeBytes) {
        (completed?.sizeBytes ?: reference.sizeBytes)?.let(::fileByteLabel)
    }

    val rowContent: @Composable () -> Unit = {
        Column(
            Modifier
                .fillMaxWidth()
                .background(if (embedded) container else Color.Transparent)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ArtifactTile(reference, state)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        completed?.displayName ?: reference.fileName,
                        style = TrefoilType.mono.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                    ArtifactLineCounts(reference)
                    when {
                        downloading -> {
                            RollingNumericText(
                                text = transferProgressLabel(state.bytesDownloaded, state.totalBytes, rate),
                                style = TrefoilType.meta.copy(fontSize = 11.sp),
                                color = c.blue,
                                overflow = TextOverflow.Ellipsis,
                                allowTrailingEllipsis = true,
                            )
                        }
                        completed != null -> {
                            val savedMeta = listOfNotNull(
                                tr("Saved", "已保存"),
                                sizeLabel,
                            ).joinToString(" · ")
                            Text(
                                "✓ $savedMeta",
                                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                color = c.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        failed -> {
                            Text(
                                state?.error ?: if (state?.status == DownloadStatus.Cancelled) {
                                    tr("Download cancelled", "下载已取消")
                                } else {
                                    tr("Download failed", "下载失败")
                                },
                                style = TrefoilType.meta.copy(fontSize = 11.sp),
                                color = c.red,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        variant != null || sizeLabel != null -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (variant != null) {
                                    HeroTag(variant, c.muted, c.text.copy(alpha = 0.07f))
                                }
                                if (sizeLabel != null) {
                                    Text(
                                        sizeLabel,
                                        style = TrefoilType.meta.copy(fontSize = 11.sp),
                                        color = c.muted,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                HtmlPreviewAction(reference, ui, 32.dp)
                when {
                    downloading -> {
                        TfIconButton(
                            Icons.Default.Close,
                            tr("Cancel download ${reference.fileName}", "取消下载 ${reference.fileName}"),
                            { ui.dispatch(reference, ui.onCancel) },
                            modifier = Modifier.size(32.dp),
                            iconSize = 16.dp,
                        )
                    }
                    completed != null -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Surface(
                                onClick = { if (completed.isApk) ui.onInstall(completed) else ui.onOpen(completed) },
                                shape = RoundedCornerShape(999.dp),
                                color = c.accent,
                                contentColor = c.onAccent,
                                modifier = Modifier
                                    .tactileSpringPress(pressedScale = 0.93f)
                                    .handPointer(),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(if (completed.isApk) Icons.Default.InstallMobile else Icons.Default.OpenInNew, null, Modifier.size(14.dp))
                                    Text(
                                        if (completed.isApk) tr("Install", "安装") else tr("Open", "打开"),
                                        style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                    )
                                }
                            }
                            TfIconButton(
                                Icons.Default.Share,
                                tr("Share ${reference.fileName}", "分享 ${reference.fileName}"),
                                { ui.onShare(completed) },
                                modifier = Modifier.size(30.dp),
                                iconSize = 16.dp,
                            )
                            TfIconButton(
                                Icons.Default.Refresh,
                                tr("Download fresh copy of ${reference.fileName}", "重新下载 ${reference.fileName}"),
                                { ui.dispatch(reference, ui.onDownload) },
                                modifier = Modifier.size(30.dp),
                                iconSize = 16.dp,
                                enabled = ui.canDownload && key != null,
                            )
                        }
                    }
                    else -> {
                        val label = if (failed) {
                            tr("Retry download ${reference.fileName}", "重试下载 ${reference.fileName}")
                        } else {
                            tr("Download ${reference.fileName}", "下载 ${reference.fileName}")
                        }
                        val canTap = ui.canDownload && key != null
                        val tint = if (failed) c.red else c.accent
                        Surface(
                            onClick = { ui.dispatch(reference, ui.onDownload) },
                            enabled = canTap,
                            shape = RoundedCornerShape(999.dp),
                            color = tint.copy(alpha = if (canTap) 0.14f else 0.06f),
                            contentColor = if (canTap) tint else c.muted,
                            modifier = Modifier
                                .tactileSpringPress(enabled = canTap, pressedScale = 0.93f)
                                .handPointer(canTap)
                                .semantics { contentDescription = label },
                        ) {
                            Row(
                                Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(if (failed) Icons.Default.Refresh else Icons.Default.Download, null, Modifier.size(14.dp))
                                Text(
                                    if (failed) tr("Retry", "重试") else tr("Download", "下载"),
                                    style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }
                }
            }
            if (downloading) {
                TransferBar(state, Modifier.padding(top = 8.dp))
            }
        }
    }

    if (embedded) {
        Box(modifier.fillMaxWidth().testTag("file-hero-card")) {
            rowContent()
        }
    } else {
        Surface(
            modifier.fillMaxWidth().testTag("file-hero-card"),
            shape = RoundedCornerShape(14.dp),
            color = container,
            contentColor = c.text,
            border = BorderStroke(1.dp, border),
        ) {
            rowContent()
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
