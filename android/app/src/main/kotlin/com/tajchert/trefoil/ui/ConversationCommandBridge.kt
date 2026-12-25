package com.tajchert.trefoil.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Lightweight shell <-> conversation trigger bridge so global shortcuts (`Cmd/Ctrl+F`)
 * and the `Cmd/Ctrl+K` Command Palette can open in-thread search or export the active
 * thread to Markdown without adding parameters to `Conversation()`.
 */
@Stable
internal class ConversationCommandTriggers {
    var openFindSignal by mutableIntStateOf(0)
        private set
    var exportMarkdownSignal by mutableIntStateOf(0)
        private set

    fun requestOpenFind() {
        openFindSignal++
    }

    fun requestExportMarkdown() {
        exportMarkdownSignal++
    }
}

internal val LocalConversationCommandTriggers = compositionLocalOf<ConversationCommandTriggers?> { null }
