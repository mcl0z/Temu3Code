package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.ThreadHistoryState

/*
 * Narrow views of [ClientState] for the hot screens that sit beside a streaming transcript.
 *
 * Every streamed text delta produces a new ClientState (its `messages` change), so a composable
 * that takes the whole state recomposes on every token even when it reads nothing that changed.
 * These views blank the fields the screen never reads, so two states that differ only in
 * transcript content give equal views: with strong skipping the composer and the thread list
 * then skip such updates.
 */

/** Stand-ins for the transcript in [composerView]: the composer only checks emptiness and whether a user message exists. */
private val ComposerUserMarker = listOf(ConversationMessage("composer-view:user", "user", ""))
private val ComposerOtherMarker = listOf(ConversationMessage("composer-view:other", "assistant", ""))

/**
 * Narrow view of [ClientState] for the composer and its pickers. The transcript is reduced to a
 * constant marker preserving `messages.isNotEmpty()` and `messages.any { role == "user" }`;
 * `threads` keeps only the selected thread. Timeline-only fields are blanked so streamed deltas
 * do not trigger composer recompositions.
 *
 * Wave 1A/1B fields (`addProjectConfig`, `projectClones`, `projectClonesLoaded`, `canReadFiles`,
 * `pastedSecretFilesSupported`) are intentionally kept (passed through by `copy(...)`) so callers
 * reading them never lose state.
 */
internal fun ClientState.composerView(): ClientState {
    val marker = when {
        messages.isEmpty() -> emptyList()
        messages.any { it.role == "user" } -> ComposerUserMarker
        else -> ComposerOtherMarker
    }
    val selected = if (selectedThreadId == null) emptyList() else threads.filter { it.id == selectedThreadId }
    return copy(
        messages = marker,
        threads = if (selected.size == threads.size) threads else selected,
        activities = emptyList(),
        requests = emptyList(),
        childApprovals = emptyList(),
        attempts = emptyList(),
        subagents = emptyList(),
        backgroundWork = emptyList(),
        checkpoints = emptyList(),
        threadPullRequests = emptyList(),
        threadHistory = ThreadHistoryState(),
        inspector = null,
        hostPressure = null,
        contextWindow = null,
        olderSettled = null,
        familiesRead = null,
        settlementUndo = null,
    )
}

/**
 * Narrow view of [ClientState] for the thread list, its rows, header, actions menu and banners:
 * keeps the shell (projects, threads, connection, capabilities) and blanks selected-thread
 * conversation fields so streaming replies do not recompose the list.
 *
 * Wave 1A/1B fields (`addProjectConfig`, `projectClones`, `projectClonesLoaded`, `canReadFiles`,
 * `pastedSecretFilesSupported`) are intentionally kept (passed through by `copy(...)`) so callers
 * reading them never lose state.
 */
internal fun ClientState.threadListView(): ClientState = copy(
    messages = emptyList(),
    activities = emptyList(),
    requests = emptyList(),
    runs = emptyList(),
    attempts = emptyList(),
    promptSuggestion = null,
    subagents = emptyList(),
    backgroundWork = emptyList(),
    queuedMessages = emptyList(),
    queueHeld = false,
    runResume = null,
    forkPoint = null,
    checkpoints = emptyList(),
    threadPullRequests = emptyList(),
    threadHistory = ThreadHistoryState(),
    inspector = null,
    selectedThreadHandoff = null,
    contextWindow = null,
    activeRunId = null,
    canSteer = false,
    canStop = false,
    threadError = null,
    familiesRead = null,
)
