package com.tajchert.trefoil.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
        val holder = remember { arrayOfNulls<Pair<Pair<String, String>, (String) -> Boolean>>(1) }
        SideEffect {
            val nextKey = environmentId to composerKey
            val current = holder[0]
            if (current == null || current.first != nextKey) {
                if (current != null) {
                    editors.remove(current.first, current.second)
                }
                val insert = current?.second ?: { paths: String -> latest(paths) }
                holder[0] = nextKey to insert
                editors[nextKey] = insert
            }
        }
        DisposableEffect(this) {
            onDispose {
                val current = holder[0]
                if (current != null) {
                    editors.remove(current.first, current.second)
                    holder[0] = null
                }
            }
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
