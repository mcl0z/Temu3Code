package com.tajchert.trefoil.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import com.tajchert.trefoil.core.session.ComposerDraftStore

/** Window-local, UI-thread only. A transition can keep two conversation editors mounted. */
internal class ComposerFolderDrop {
    private val editors = mutableMapOf<Pair<String, String>, (String) -> Boolean>()

    fun insert(environmentId: String, composerKey: String, paths: String): Boolean =
        editors[environmentId to composerKey]?.invoke(paths) == true

    @Composable
    fun Bind(environmentId: String, composerKey: String, onInsert: (String) -> Boolean) {
        val latest by rememberUpdatedState(onInsert)
        DisposableEffect(environmentId, composerKey) {
            val key = environmentId to composerKey
            val insert: (String) -> Boolean = { latest(it) }
            editors[key] = insert
            onDispose { editors.remove(key, insert) }
        }
    }
}

internal val LocalComposerFolderDrop = staticCompositionLocalOf<ComposerFolderDrop?> { null }

internal fun appendFolderPaths(text: String, paths: String): String? {
    val parts = splitComposerText(text)
    val separator = if (parts.words.isEmpty() || parts.words.last().isWhitespace()) "" else " "
    return joinComposerText(parts.words + separator + paths, parts.citations, parts.references)
        .takeIf { it.length <= ComposerDraftStore.MAX_TEXT }
}
