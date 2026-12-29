package com.tajchert.trefoil.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.tajchert.trefoil.core.model.ThreadCheckpoint
import com.tajchert.trefoil.core.model.TurnFile
import com.tajchert.trefoil.core.model.findLatestTurnChangingFile
import com.tajchert.trefoil.core.model.workspaceFileLinkPath

/** Resolves a Markdown destination to an in-app action. Never dispatch local paths to a platform URI handler. */
internal class FileLinks(val actionFor: (String) -> (() -> Unit)?)

internal val LocalFileLinks = compositionLocalOf<FileLinks?> { null }

/**
 * A file opens in the diff of the latest turn that changed it ([openDiff]), else in the file viewer ([openViewer];
 * null without one, and then only changed files open). Null without a workspace root [cwd].
 */
@Composable
internal fun rememberFileLinks(
    cwd: String?,
    checkpoints: List<ThreadCheckpoint>,
    openDiff: (TurnFile) -> Unit,
    openViewer: ((String) -> Unit)?,
): FileLinks? {
    val turns by rememberUpdatedState(checkpoints)
    val diff by rememberUpdatedState(openDiff)
    val viewer by rememberUpdatedState(openViewer)
    val hasViewer = openViewer != null
    // Without a viewer the checkpoints decide what is a link, so a new or reverted turn redraws them.
    return remember(cwd, hasViewer, if (hasViewer) Unit else checkpoints) {
        if (cwd == null) null else FileLinks { href ->
            val path = workspaceFileLinkPath(href, cwd) ?: return@FileLinks null
            if (!hasViewer && findLatestTurnChangingFile(turns, path) == null) return@FileLinks null
            val action: () -> Unit = {
                findLatestTurnChangingFile(turns, path)?.let { diff(it) } ?: viewer?.invoke(path) ?: Unit
            }
            action
        }
    }
}
