package com.tajchert.trefoil.ui.watch

import androidx.compose.runtime.*
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.screens.ScreenViewerState
import com.tajchert.trefoil.ui.settings.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Top-level Watch UI root: single-page drill-down navigation stack with instant home & conversation
 * snapshot caching, model/thinking management, file attachments, SSH setup, and live browser control.
 */
@Composable
fun WatchApp(
    state: ClientState,
    savedEnvironments: List<SavedEnvironment>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onPair: (url: String, name: String, allowInsecureHttp: Boolean) -> Unit,
    onConnect: (SavedEnvironment) -> Unit,
    onSelectThread: (String) -> Unit,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onRespond: (String, String, Map<String, List<String>>) -> Unit,
    onLoadActivity: (String) -> Unit,
    fileDownloadUi: FileDownloadUi,
    history: ThreadHistoryState,
    onLoadEarlierHistory: () -> Unit,
    onStartDraft: (ThreadDraft) -> Unit,
    onSetRuntimeMode: (RuntimeMode) -> Unit,
    onSetModel: (ModelOption) -> Unit,
    onSetModelOption: (String, Any) -> Unit,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit,
    onThreadAction: (ThreadTarget, ThreadAction, String?) -> Unit,
    onThreadShown: (Boolean) -> Unit,
    onSwitchToStandardUi: () -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit = {},
    onSshConnect: (SshConnectionInput) -> Unit = {},
    sshHostKey: SshHostKey? = null,
    onTrustSsh: () -> Unit = {},
    onCancelSsh: () -> Unit = {},
    sshLogin: SshConnectionInput? = null,
    connectionAttempt: ConnectionAttempt = ConnectionAttempt(),
    sendFailed: Flow<Unit> = emptyFlow(),
    composerDrafts: ComposerDraftUi = ComposerDraftUi(),
    composerAttachments: ComposerAttachmentUi = ComposerAttachmentUi(),
    submitMessage: (ComposerSubmission, FollowUpMode?) -> Unit = { s, _ -> onSend(s.text) },
    sendOutcomes: Map<String, SendOutcome> = emptyMap(),
    sendsInFlight: Set<String> = emptySet(),
    onConsumeSendOutcome: (String) -> Unit = {},
    stopPendingKeys: Set<String> = emptySet(),
    queueOperationKeys: Set<String> = emptySet(),
    onCancelQueued: (String) -> Unit = {},
    onSteerQueued: (String) -> Unit = {},
    onResumeQueue: () -> Unit = {},
    promptSuggestions: PromptSuggestionUi = PromptSuggestionUi(),
    screenViewer: ScreenViewerState = ScreenViewerState(),
    onRefreshScreens: () -> Unit = {},
    onOpenScreen: (ScreenTarget) -> Unit = {},
    onCloseScreen: () -> Unit = {},
    isScreenAccessCurrent: (ScreenAccess) -> Boolean = { false },
) {
    var stack by remember { mutableStateOf<List<WatchRoute>>(listOf(WatchRoute.Home)) }
    val current = stack.lastOrNull() ?: WatchRoute.Home

    // In-memory snapshot cache for instant home & conversation reopen across reconnects/navigation
    val cache = remember { WatchStateCache() }
    val activeThreadRouteId = when (current) {
        is WatchRoute.Thread -> current.threadId
        is WatchRoute.Reply -> current.threadId
        is WatchRoute.ThreadInfo -> current.threadId
        is WatchRoute.ModelPicker -> current.threadId
        is WatchRoute.RuntimeModePicker -> current.threadId
        else -> null
    }
    cache.record(state)
    val effectiveState = remember(state, activeThreadRouteId) { cache.merge(state, activeThreadRouteId) }

    fun push(route: WatchRoute) {
        if (stack.lastOrNull() != route) stack = stack + route
    }

    fun pop() {
        if (stack.size > 1) stack = stack.dropLast(1)
    }

    fun popToHome() {
        stack = listOf(WatchRoute.Home)
    }

    var submittedSsh by remember { mutableStateOf(false) }

    // Automatically return to Home once an SSH connection initiated from the Watch succeeds.
    LaunchedEffect(state.connection, state.environment?.id, connectionAttempt.kind, submittedSsh) {
        if (submittedSsh && state.connection == ConnectionStatus.Connected && connectionAttempt.kind == ConnectionKind.Ssh) {
            submittedSsh = false
            popToHome()
        }
    }

    // Keep thread-visibility state accurate so unread tracking & notifications stay consistent.
    val showingConversation = current is WatchRoute.Thread && sshHostKey == null && sshLogin == null
    LaunchedEffect(showingConversation) {
        onThreadShown(showingConversation)
    }
    DisposableEffect(Unit) {
        onDispose { onThreadShown(false) }
    }

    PlatformBackHandler(enabled = stack.size > 1 || sshHostKey != null || sshLogin != null || screenViewer.target != null) {
        when {
            sshHostKey != null || sshLogin != null -> { submittedSsh = false; onCancelSsh() }
            current is WatchRoute.Browser && screenViewer.target != null -> onCloseScreen()
            current is WatchRoute.Ssh -> { submittedSsh = false; onCancelSsh(); pop() }
            else -> pop()
        }
    }

    if (sshHostKey != null) {
        WatchSshHostKeyScreen(
            hostKey = sshHostKey,
            onTrust = onTrustSsh,
            onCancel = { submittedSsh = false; onCancelSsh() },
        )
        return
    }

    if (sshLogin != null && current !is WatchRoute.Ssh) {
        WatchSshConnectScreen(
            busy = effectiveState.busy,
            initial = sshLogin,
            attempt = connectionAttempt.takeIf { it.kind == ConnectionKind.Ssh } ?: ConnectionAttempt(),
            onBack = { submittedSsh = false; onCancelSsh() },
            onSubmit = { input -> submittedSsh = true; onSshConnect(input) },
        )
        return
    }

    val otherNeedsYou = remember(effectiveState.threads, effectiveState.selectedThreadId) {
        val currentId = effectiveState.selectedThreadId
        threadListRows(effectiveState.threads, effectiveState.environment?.id).count { it.id != currentId && threadNeedsYou(it) }
    }

    when (val route = current) {
        WatchRoute.Home -> WatchThreadListScreen(
            state = effectiveState,
            savedEnvironments = savedEnvironments,
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            onOpenThread = { thread ->
                onSelectThread(thread.id)
                push(WatchRoute.Thread(thread.id))
            },
            onOpenNewThread = { push(WatchRoute.NewThread) },
            onOpenMachines = { push(WatchRoute.Machines) },
            onOpenSsh = { push(WatchRoute.Ssh) },
            onOpenBrowser = {
                onRefreshScreens()
                push(WatchRoute.Browser(null))
            },
        )

        is WatchRoute.Thread -> WatchConversationScreen(
            state = effectiveState,
            threadId = route.threadId,
            onSend = onSend,
            onStop = onStop,
            onRespond = onRespond,
            onLoadActivity = onLoadActivity,
            fileDownloadUi = fileDownloadUi,
            history = history,
            onLoadEarlierHistory = onLoadEarlierHistory,
            onSetRuntimeMode = onSetRuntimeMode,
            onSetModel = onSetModel,
            onSetModelOption = onSetModelOption,
            onSetModelFavorite = onSetModelFavorite,
            sendFailed = sendFailed,
            otherNeedsYou = otherNeedsYou,
            composerDrafts = composerDrafts,
            composerAttachments = composerAttachments,
            submitMessage = submitMessage,
            sendOutcomes = sendOutcomes,
            sendsInFlight = sendsInFlight,
            onConsumeSendOutcome = onConsumeSendOutcome,
            stopPendingKeys = stopPendingKeys,
            queueOperationKeys = queueOperationKeys,
            onCancelQueued = onCancelQueued,
            onSteerQueued = onSteerQueued,
            onResumeQueue = onResumeQueue,
            promptSuggestions = promptSuggestions,
            onOpenThread = { childId ->
                onSelectThread(childId)
                push(WatchRoute.Thread(childId))
            },
            onBack = ::pop,
            onOpenReply = { push(WatchRoute.Reply(route.threadId)) },
            onOpenThreadInfo = { push(WatchRoute.ThreadInfo(route.threadId)) },
            onOpenModelPicker = { push(WatchRoute.ModelPicker(route.threadId)) },
        )

        is WatchRoute.Reply -> WatchReplyScreen(
            state = effectiveState,
            threadId = route.threadId,
            composerAttachments = composerAttachments,
            submitMessage = submitMessage,
            onBack = ::pop,
            onSend = onSend,
        )

        is WatchRoute.ThreadInfo -> WatchThreadInfoScreen(
            state = effectiveState,
            threadId = route.threadId,
            onBack = ::pop,
            onOpenModelPicker = { push(WatchRoute.ModelPicker(route.threadId)) },
            onOpenRuntimeModePicker = { push(WatchRoute.RuntimeModePicker(route.threadId)) },
            onOpenBrowser = {
                onRefreshScreens()
                push(WatchRoute.Browser(route.threadId))
            },
            onThreadAction = onThreadAction,
            onLeaveThread = ::popToHome,
        )

        is WatchRoute.ModelPicker -> WatchModelPickerScreen(
            state = effectiveState,
            onBack = ::pop,
            onSelectModel = onSetModel,
            onSetModelOption = onSetModelOption,
            onSetModelFavorite = onSetModelFavorite,
        )

        is WatchRoute.RuntimeModePicker -> WatchRuntimeModePickerScreen(
            state = effectiveState,
            onBack = ::pop,
            onSelectMode = onSetRuntimeMode,
        )

        is WatchRoute.Browser -> WatchBrowserScreen(
            state = effectiveState,
            viewerState = screenViewer,
            focusThreadId = route.threadId,
            onRefreshScreens = onRefreshScreens,
            onOpenScreen = onOpenScreen,
            onCloseScreen = onCloseScreen,
            isScreenAccessCurrent = isScreenAccessCurrent,
            onOpenThread = { tid ->
                onCloseScreen()
                onSelectThread(tid)
                stack = listOf(WatchRoute.Home, WatchRoute.Thread(tid))
            },
            onBack = {
                onCloseScreen()
                pop()
            },
        )

        WatchRoute.NewThread -> WatchNewThreadScreen(
            state = effectiveState,
            onBack = ::pop,
            onStartThread = { projectId, prompt ->
                val model = effectiveState.selectedModel ?: effectiveState.models.firstOrNull()
                if (model != null) {
                    val draft = ThreadDraft(
                        projectId = projectId,
                        model = model,
                        runtimeMode = effectiveState.selectedRuntimeMode ?: effectiveState.defaultRuntimeMode ?: RuntimeMode.ApprovalRequired,
                        envMode = effectiveState.defaultThreadEnvMode ?: ThreadEnvMode.Local,
                    )
                    onStartDraft(draft)
                    onSend(prompt)
                    stack = listOf(WatchRoute.Home, WatchRoute.Thread(draft.threadId))
                }
            },
        )

        WatchRoute.Machines -> WatchMachinesScreen(
            state = effectiveState,
            savedEnvironments = savedEnvironments,
            onBack = ::pop,
            onConnect = onConnect,
            onPair = onPair,
            onOpenSsh = { push(WatchRoute.Ssh) },
            onSwitchToStandardUi = onSwitchToStandardUi,
            onSetThemeMode = onSetThemeMode,
        )

        WatchRoute.Ssh -> WatchSshConnectScreen(
            busy = effectiveState.busy,
            initial = sshLogin,
            attempt = connectionAttempt.takeIf { it.kind == ConnectionKind.Ssh } ?: ConnectionAttempt(),
            onBack = { submittedSsh = false; onCancelSsh(); pop() },
            onSubmit = { input -> submittedSsh = true; onSshConnect(input) },
        )

        is WatchRoute.Request -> pop()
    }
}
