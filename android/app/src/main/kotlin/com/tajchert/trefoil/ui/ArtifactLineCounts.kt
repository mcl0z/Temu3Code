package com.tajchert.trefoil.ui

import androidx.compose.runtime.compositionLocalOf
import com.tajchert.trefoil.core.model.*

internal val LocalArtifactEdits = compositionLocalOf<ArtifactEdits?> { null }
internal val LocalArtifactCounts = compositionLocalOf<Map<RemoteFileReference, Pair<Int, Int>>> { emptyMap() }

/** Index only when a message actually has a file card. A path mentioned in prose need not be an edit. */
internal class ArtifactEdits(
    private val cwd: String?,
    private val runs: List<ConversationRun>,
    private val checkpoints: List<ThreadCheckpoint>,
    private val activities: List<ToolActivity>,
) {
    private fun key(path: String): String {
        val normalized = workspaceFileLinkPath(path, cwd) ?: path.replace('\\', '/').removePrefix("./")
        return if (cwd?.getOrNull(1) == ':') normalized.lowercase() else normalized
    }

    private val byRun by lazy { activities.groupBy { it.runId } }
    private val summaries by lazy { checkpoints.filter { it.hasReadyDiff }.associateBy { it.turnCount } }

    fun counts(runId: String?, files: List<RemoteFileReference>): Map<RemoteFileReference, Pair<Int, Int>> {
        if (runId.isNullOrBlank()) return emptyMap()
        val turn = runs.firstOrNull { it.id == runId }?.ordinal
        val summary = turn?.let { summaries[it] }
        val paths = files.mapNotNull { file -> file.path?.let { key(it) to file } }.toMap()
        val result = mutableMapOf<RemoteFileReference, Pair<Int, Int>>()
        for (file in summary?.files.orEmpty()) {
            val ref = paths[key(file.path)] ?: continue
            result[ref] = file.additions to file.deletions
        }
        // A complete checkpoint describes the net change, including edits later reverted.
        if (summary == null || summary.fileCount > summary.files.size) {
            val confirmed = result.keys.toSet()
            fun add(path: String, added: Int, removed: Int) {
                val ref = paths[key(path)] ?: return
                if (ref in confirmed) return
                val old = result[ref] ?: (0 to 0)
                result[ref] = old.first + added to old.second + removed
            }
            for (edit in byRun[runId].orEmpty()) {
                if (edit.isRunning || edit.needsAttention) continue
                val delta = fileChangeStats(edit) ?: continue
                val batch = edit.batchFiles
                if (batch != null) {
                    batch.forEach { add(it.path, it.additions, it.deletions) }
                } else {
                    add(edit.editPath ?: continue, delta.first, delta.second)
                }
            }
        }
        return result
    }
}
