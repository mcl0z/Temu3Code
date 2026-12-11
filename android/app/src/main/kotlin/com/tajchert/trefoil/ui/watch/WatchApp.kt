package com.tajchert.trefoil.ui.watch

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.screens.ScreenViewerState
import com.tajchert.trefoil.ui.settings.AppThemeMode
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.LocalClientAppearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class WatchTransitionMotion { Instant, Push, Pop, Replace }

private fun watchRouteSlotKey(route: WatchRoute): String = when (route) {
    WatchRoute.Home -> "watch:home"
    is WatchRoute.Thread -> "watch:thread:${route.threadId}"
    is WatchRoute.Request -> "watch:req:${route.threadId}:${route.requestId}"
    is WatchRoute.Reply -> "watch:reply:${route.threadId}"
    is WatchRoute.ThreadInfo -> "watch:info:${route.threadId}"
    is WatchRoute.ModelPicker -> "watch:model:${route.threadId}"
    is WatchRoute.RuntimeModePicker -> "watch:mode:${route.threadId}"
    is WatchRoute.Browser -> "watch:browser:${route.threadId.orEmpty()}"
    WatchRoute.NewThread -> "watch:new"
    WatchRoute.Machines -> "watch:machines"
    WatchRoute.Usage -> "watch:usage"
    WatchRoute.FontSettings -> "watch:fonts"
    WatchRoute.Ssh -> "watch:ssh"
}

private fun watchRouteTransform(motion: WatchTransitionMotion, animationsOff: Boolean): ContentTransform {
    if (animationsOff || motion == WatchTransitionMotion.Instant) {
        return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    }
    return when (motion) {
        WatchTransitionMotion.Instant -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
        WatchTransitionMotion.Push -> ContentTransform(
            targetContentEnter = slideInHorizontally(tween(220, easing = EmphasizedDecelerate)) { (it * 0.28f).roundToInt() } +
                scaleIn(tween(220, easing = EmphasizedDecelerate), initialScale = 0.94f) +
                fadeIn(tween(170, easing = EmphasizedDecelerate)),
            initialContentExit = slideOutHorizontally(tween(180, easing = EmphasizedAccelerate)) { -(it * 0.16f).roundToInt() } +
                scaleOut(tween(180, easing = EmphasizedAccelerate), targetScale = 0.94f) +
                fadeOut(tween(140, easing = EmphasizedAccelerate)),
            targetContentZIndex = 1f,
            sizeTransform = null,
        )
        WatchTransitionMotion.Pop -> ContentTransform(
            targetContentEnter = slideInHorizontally(tween(200, easing = EmphasizedDecelerate)) { -(it * 0.16f).roundToInt() } +
                scaleIn(tween(200, easing = EmphasizedDecelerate), initialScale = 0.94f) +
                fadeIn(tween(160, easing = EmphasizedDecelerate)),
            initialContentExit = slideOutHorizontally(tween(180, easing = EmphasizedAccelerate)) { (it * 0.28f).roundToInt() } +
                scaleOut(tween(180, easing = EmphasizedAccelerate), targetScale = 0.94f) +
                fadeOut(tween(140, easing = EmphasizedAccelerate)),
            targetContentZIndex = -1f,
            sizeTransform = null,
        )
        WatchTransitionMotion.Replace -> ContentTransform(
            targetContentEnter = fadeIn(tween(170, easing = EmphasizedDecelerate)) +
                scaleIn(tween(180, easing = EmphasizedDecelerate), initialScale = 0.96f),
            initialContentExit = fadeOut(tween(120, easing = EmphasizedAccelerate)),
            targetContentZIndex = 0f,
            sizeTransform = null,
        )
    }
}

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
    draft: ThreadDraft? = null,
    onClearDraft: () -> Unit = {},
    onSetRuntimeMode: (RuntimeMode) -> Unit,
    onSetModel: (ModelOption) -> Unit,
    onSetModelOption: (String, Any) -> Unit,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit,
    onThreadAction: (ThreadTarget, ThreadAction, String?) -> Unit,
    onThreadShown: (Boolean) -> Unit,
    onSwitchToStandardUi: () -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit = {},
    rawAppearance: ClientAppearanceSettings = LocalClientAppearance.current,
    onUpdateAppearance: (ClientAppearanceSettings) -> Unit = {},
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
    usage: UsageUiState = UsageUiState(),
    onOpenUsage: () -> Unit = {},
    onRefreshUsage: () -> Unit = {},
    onStopSubagent: ((String) -> Unit)? = null,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val stateHolder = rememberSaveableStateHolder()
    var stack by remember { mutableStateOf<List<WatchRoute>>(listOf(WatchRoute.Home)) }
    val current = stack.lastOrNull() ?: WatchRoute.Home
    var transitionMotion by remember { mutableStateOf(WatchTransitionMotion.Instant) }
    var exitSnapshot by remember { mutableStateOf<Pair<WatchRoute, ClientState>?>(null) }
    var rotaryFocusEpoch by remember { mutableIntStateOf(0) }
    LaunchedEffect(current, sshHostKey == null, sshLogin == null, screenViewer.target == null) {
        rotaryFocusEpoch++
    }

    // Disk + memory snapshot cache loaded asynchronously off the UI thread so cold-start first frame never stutters
    val cacheStorage = LocalWatchCacheStorage.current
    val cache = remember(cacheStorage) { WatchStateCache(storage = cacheStorage) }
    var diskCacheRevision by remember(cache) { mutableIntStateOf(0) }
    LaunchedEffect(cache) {
        val loaded = withContext(Dispatchers.IO) { cache.loadFromDiskIfNeeded() }
        if (loaded) diskCacheRevision++
    }
    val activeThreadRouteId = when (current) {
        is WatchRoute.Thread -> current.threadId
        is WatchRoute.Reply -> current.threadId
        is WatchRoute.ThreadInfo -> current.threadId
        is WatchRoute.ModelPicker -> current.threadId
        is WatchRoute.RuntimeModePicker -> current.threadId
        else -> null
    }
    var persistSig by remember(cache) { mutableStateOf("") }
    LaunchedEffect(
        cache,
        state.environment?.id,
        state.threads,
        state.projects,
        state.models,
        state.providers,
        state.selectedThreadId,
        state.messages,
        state.activities,
    ) {
        persistSig = cache.record(state)
    }
    LaunchedEffect(persistSig) {
        if (persistSig.isNotEmpty()) {
            delay(1200L)
            withContext(Dispatchers.Default) {
                cache.flushPendingToDisk()
            }
        }
    }
    val effectiveState = remember(state, activeThreadRouteId, savedEnvironments, diskCacheRevision) {
        cache.merge(state, activeThreadRouteId, savedEnvironments)
    }

    val latestEffectiveState by rememberUpdatedState(effectiveState)
    val latestDraft by rememberUpdatedState(draft)
    val latestOnClearDraft by rememberUpdatedState(onClearDraft)
    val latestOnSelectThread by rememberUpdatedState(onSelectThread)
    val latestOnOpenUsage by rememberUpdatedState(onOpenUsage)
    val latestOnRefreshScreens by rememberUpdatedState(onRefreshScreens)
    val latestOnCloseScreen by rememberUpdatedState(onCloseScreen)
    val latestOnCancelSsh by rememberUpdatedState(onCancelSsh)
    val latestOnSshConnect by rememberUpdatedState(onSshConnect)
    val latestOnStartDraft by rememberUpdatedState(onStartDraft)
    val latestOnSend by rememberUpdatedState(onSend)

    // When a newly launched draft thread settles into a real server threadId, update the watch route stack
    // seamlessly with no transition flash so Thread Info / Model Picker / Reply resolve the real thread.
    LaunchedEffect(state.selectedThreadId, draft) {
        val realId = state.selectedThreadId
        val top = stack.lastOrNull()
        if (draft == null && !realId.isNullOrBlank() && top is WatchRoute.Thread && top.threadId != realId) {
            transitionMotion = WatchTransitionMotion.Instant
            exitSnapshot = top to effectiveState
            stack = stack.dropLast(1) + WatchRoute.Thread(realId)
        }
    }

    fun push(route: WatchRoute) {
        val leaving = stack.lastOrNull()
        if (leaving != route) {
            if (leaving != null) exitSnapshot = leaving to latestEffectiveState
            transitionMotion = WatchTransitionMotion.Push
            stack = stack + route
        }
    }

    fun pop() {
        if (stack.size > 1) {
            val leaving = stack.lastOrNull()
            if (leaving != null) exitSnapshot = leaving to latestEffectiveState
            transitionMotion = WatchTransitionMotion.Pop
            stack = stack.dropLast(1)
            if (leaving is WatchRoute.Thread && stack.lastOrNull() == WatchRoute.Home && latestDraft != null) {
                latestOnClearDraft()
            }
        }
    }

    fun popToHome() {
        if (latestDraft != null) latestOnClearDraft()
        val leaving = stack.lastOrNull()
        if (leaving != null && leaving != WatchRoute.Home) {
            exitSnapshot = leaving to latestEffectiveState
            transitionMotion = WatchTransitionMotion.Pop
        }
        stack = listOf(WatchRoute.Home)
    }

    fun replaceWithThread(threadId: String) {
        val leaving = stack.lastOrNull()
        if (leaving != null) exitSnapshot = leaving to latestEffectiveState
        transitionMotion = WatchTransitionMotion.Replace
        stack = listOf(WatchRoute.Home, WatchRoute.Thread(threadId))
    }

    var submittedSsh by remember { mutableStateOf(false) }

    val onPop = remember { { pop() } }
    val onPopToHome = remember { { popToHome() } }
    val onOpenNewThread = remember { { push(WatchRoute.NewThread) } }
    val onOpenMachines = remember { { push(WatchRoute.Machines) } }
    val onOpenUsageRoute = remember {
        {
            latestOnOpenUsage()
            push(WatchRoute.Usage)
        }
    }
    val onOpenSsh = remember { { push(WatchRoute.Ssh) } }
    val onOpenFontSettings = remember { { push(WatchRoute.FontSettings) } }
    val onOpenBrowserRoot = remember {
        {
            latestOnRefreshScreens()
            push(WatchRoute.Browser(null))
        }
    }
    val onOpenThreadFromHome = remember {
        { thread: ThreadSummary ->
            latestOnSelectThread(thread.id)
            push(WatchRoute.Thread(thread.id))
        }
    }
    val onOpenThreadFromChat = remember {
        { childId: String ->
            latestOnSelectThread(childId)
            push(WatchRoute.Thread(childId))
        }
    }
    val onOpenThreadFromBrowser = remember {
        { tid: String ->
            latestOnCloseScreen()
            latestOnSelectThread(tid)
            replaceWithThread(tid)
        }
    }
    val onCloseBrowserAndPop = remember {
        {
            latestOnCloseScreen()
            pop()
        }
    }
    val onStartThreadFromNew = remember {
        { newDraft: ThreadDraft, prompt: String ->
            latestOnStartDraft(newDraft)
            if (prompt.isNotBlank()) latestOnSend(prompt)
            replaceWithThread(newDraft.threadId)
        }
    }
    val onCancelSshAndPop = remember {
        {
            submittedSsh = false
            latestOnCancelSsh()
            pop()
        }
    }
    val onCancelSshOverlay = remember {
        {
            submittedSsh = false
            latestOnCancelSsh()
        }
    }
    val onSubmitSsh = remember {
        { input: SshConnectionInput ->
            submittedSsh = true
            latestOnSshConnect(input)
        }
    }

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

    val otherNeedsYou = remember(current is WatchRoute.Thread, effectiveState.threads, effectiveState.selectedThreadId, effectiveState.environment?.id) {
        if (current !is WatchRoute.Thread) 0
        else countOtherNeedsYouThreads(
            threads = effectiveState.threads,
            environmentId = effectiveState.environment?.id,
            currentThreadId = effectiveState.selectedThreadId,
        )
    }

    val sshOverlayVisible = sshHostKey != null || (sshLogin != null && current !is WatchRoute.Ssh)
    val overlayEnter = remember(animationsOff) {
        if (animationsOff) EnterTransition.None
        else fadeIn(tween(180, easing = EmphasizedDecelerate)) + scaleIn(tween(180, easing = EmphasizedDecelerate), initialScale = 0.95f)
    }
    val overlayExit = remember(animationsOff) {
        if (animationsOff) ExitTransition.None
        else fadeOut(tween(140, easing = EmphasizedAccelerate)) + scaleOut(tween(140, easing = EmphasizedAccelerate), targetScale = 0.95f)
    }

    // Measure watch viewport once at root so every child scaffold and floating header avoids SubcomposeLayout overhead.
    BoxWithConstraints(Modifier.fillMaxSize().background(c.bg)) {
        val screenMetrics = remember(maxWidth, maxHeight) { WatchScreenMetrics(maxWidth, maxHeight) }
        CompositionLocalProvider(
            LocalWatchScreenMetrics provides screenMetrics,
            LocalWatchRotaryFocusEpoch provides rotaryFocusEpoch,
        ) {
            AnimatedContent(
                targetState = current,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = { watchRouteTransform(transitionMotion, animationsOff) },
                contentKey = { watchRouteSlotKey(it) },
                label = "watchRouteTransition",
            ) { route ->
                val isCurrent = route == current
                val routeState = if (isCurrent) effectiveState else exitSnapshot?.takeIf { it.first == route }?.second ?: effectiveState
                val pauseRotary = !isCurrent || sshOverlayVisible
                CompositionLocalProvider(LocalWatchRotaryPaused provides pauseRotary) {
                    Box(Modifier.fillMaxSize().background(c.bg)) {
                        stateHolder.SaveableStateProvider(watchRouteSlotKey(route)) {
                            when (route) {
                                WatchRoute.Home -> WatchThreadListScreen(
                                    state = routeState,
                                    savedEnvironments = savedEnvironments,
                                    isRefreshing = isRefreshing,
                                    onRefresh = onRefresh,
                                    onOpenThread = onOpenThreadFromHome,
                                    onOpenNewThread = onOpenNewThread,
                                    onOpenMachines = onOpenMachines,
                                    onOpenUsage = onOpenUsageRoute,
                                    onOpenSsh = onOpenSsh,
                                    onOpenBrowser = onOpenBrowserRoot,
                                )

                                is WatchRoute.Thread -> {
                                    val onOpenReply = remember(route.threadId) { { push(WatchRoute.Reply(route.threadId)) } }
                                    val onOpenThreadInfo = remember(route.threadId) { { push(WatchRoute.ThreadInfo(route.threadId)) } }
                                    val onOpenModelPicker = remember(route.threadId) { { push(WatchRoute.ModelPicker(route.threadId)) } }
                                    WatchConversationScreen(
                                        state = routeState,
                                        threadId = route.threadId,
                                        draft = if (isCurrent) draft else null,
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
                                        onOpenThread = onOpenThreadFromChat,
                                        onBack = onPop,
                                        onOpenReply = onOpenReply,
                                        onOpenThreadInfo = onOpenThreadInfo,
                                        onOpenModelPicker = onOpenModelPicker,
                                        onStopSubagent = onStopSubagent,
                                    )
                                }

                                is WatchRoute.Reply -> WatchReplyScreen(
                                    state = routeState,
                                    threadId = route.threadId,
                                    composerAttachments = composerAttachments,
                                    submitMessage = submitMessage,
                                    queueOperationKeys = queueOperationKeys,
                                    onCancelQueued = onCancelQueued,
                                    onSteerQueued = onSteerQueued,
                                    onResumeQueue = onResumeQueue,
                                    onBack = onPop,
                                    onSend = onSend,
                                )

                                is WatchRoute.ThreadInfo -> {
                                    val onOpenModelPicker = remember(route.threadId) { { push(WatchRoute.ModelPicker(route.threadId)) } }
                                    val onOpenRuntimeModePicker = remember(route.threadId) { { push(WatchRoute.RuntimeModePicker(route.threadId)) } }
                                    val onOpenBrowserForThread = remember(route.threadId) {
                                        {
                                            latestOnRefreshScreens()
                                            push(WatchRoute.Browser(route.threadId))
                                        }
                                    }
                                    WatchThreadInfoScreen(
                                        state = routeState,
                                        threadId = route.threadId,
                                        onBack = onPop,
                                        onOpenModelPicker = onOpenModelPicker,
                                        onOpenRuntimeModePicker = onOpenRuntimeModePicker,
                                        onOpenBrowser = onOpenBrowserForThread,
                                        onThreadAction = onThreadAction,
                                        onLeaveThread = onPopToHome,
                                    )
                                }

                                is WatchRoute.ModelPicker -> WatchModelPickerScreen(
                                    state = routeState,
                                    onBack = onPop,
                                    onSelectModel = onSetModel,
                                    onSetModelOption = onSetModelOption,
                                    onSetModelFavorite = onSetModelFavorite,
                                    onOpenUsage = onOpenUsageRoute,
                                )

                                is WatchRoute.RuntimeModePicker -> WatchRuntimeModePickerScreen(
                                    state = routeState,
                                    onBack = onPop,
                                    onSelectMode = onSetRuntimeMode,
                                )

                                is WatchRoute.Browser -> WatchBrowserScreen(
                                    state = routeState,
                                    viewerState = screenViewer,
                                    focusThreadId = route.threadId,
                                    onRefreshScreens = onRefreshScreens,
                                    onOpenScreen = onOpenScreen,
                                    onCloseScreen = onCloseScreen,
                                    isScreenAccessCurrent = isScreenAccessCurrent,
                                    onOpenThread = onOpenThreadFromBrowser,
                                    onBack = onCloseBrowserAndPop,
                                )

                                WatchRoute.NewThread -> WatchNewThreadScreen(
                                    state = routeState,
                                    onBack = onPop,
                                    onSetModelFavorite = onSetModelFavorite,
                                    onStartThread = onStartThreadFromNew,
                                )

                                WatchRoute.Machines -> WatchMachinesScreen(
                                    state = routeState,
                                    savedEnvironments = savedEnvironments,
                                    onBack = onPop,
                                    onConnect = onConnect,
                                    onPair = onPair,
                                    onOpenSsh = onOpenSsh,
                                    onOpenUsage = onOpenUsageRoute,
                                    onOpenFontSettings = onOpenFontSettings,
                                    onSwitchToStandardUi = onSwitchToStandardUi,
                                    onSetThemeMode = onSetThemeMode,
                                    rawAppearance = rawAppearance,
                                    onUpdateAppearance = onUpdateAppearance,
                                )

                                WatchRoute.Usage -> WatchUsageScreen(
                                    state = routeState,
                                    usage = usage,
                                    onOpenUsage = onOpenUsage,
                                    onRefreshUsage = onRefreshUsage,
                                    onBack = onPop,
                                )

                                WatchRoute.FontSettings -> WatchFontSettingsScreen(
                                    appearance = rawAppearance,
                                    onUpdateAppearance = onUpdateAppearance,
                                    onBack = onPop,
                                )

                                WatchRoute.Ssh -> WatchSshConnectScreen(
                                    busy = routeState.busy,
                                    initial = sshLogin,
                                    attempt = connectionAttempt.takeIf { it.kind == ConnectionKind.Ssh } ?: ConnectionAttempt(),
                                    onBack = onCancelSshAndPop,
                                    onSubmit = onSubmitSsh,
                                )

                                is WatchRoute.Request -> LaunchedEffect(route) { pop() }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = sshHostKey != null,
                enter = overlayEnter,
                exit = overlayExit,
            ) {
                sshHostKey?.let { key ->
                    WatchSshHostKeyScreen(
                        hostKey = key,
                        onTrust = onTrustSsh,
                        onCancel = onCancelSshOverlay,
                    )
                }
            }

            AnimatedVisibility(
                visible = sshHostKey == null && sshLogin != null && current !is WatchRoute.Ssh,
                enter = overlayEnter,
                exit = overlayExit,
            ) {
                sshLogin?.let { login ->
                    WatchSshConnectScreen(
                        busy = effectiveState.busy,
                        initial = login,
                        attempt = connectionAttempt.takeIf { it.kind == ConnectionKind.Ssh } ?: ConnectionAttempt(),
                        onBack = onCancelSshOverlay,
                        onSubmit = onSubmitSsh,
                    )
                }
            }
        }
    }
}

private val LiveSubagentStatuses = setOf("preparing", "starting", "running", "waiting")

private fun countOtherNeedsYouThreads(
    threads: List<ThreadSummary>,
    environmentId: String?,
    currentThreadId: String?,
): Int {
    if (threads.isEmpty()) return 0
    var hasPotentialChildRollup = false
    var hasDepartedHandoff = false
    for (i in threads.indices) {
        val t = threads[i]
        if (t.deletedAt != null) continue
        if (!t.archived && t.archivedAt == null && t.parentThreadId != null &&
            ((t.pendingRequestKind != null && t.pendingRequestKind != "auth_refresh") || t.backgroundWorkNeedsUserAction)
        ) {
            hasPotentialChildRollup = true
        }
        val handoff = t.handoff
        if (t.relationshipToParent != "subagent" && !t.sideChat &&
            handoff != null && handoff.state == HandoffState.Departed && handoff.threadId != null
        ) {
            hasDepartedHandoff = true
        }
        if (hasPotentialChildRollup && hasDepartedHandoff) break
    }

    if (!hasPotentialChildRollup && !hasDepartedHandoff) {
        var count = 0
        for (i in threads.indices) {
            val t = threads[i]
            if (t.id != currentThreadId &&
                t.deletedAt == null &&
                !t.archived &&
                t.archivedAt == null &&
                t.relationshipToParent != "subagent" &&
                !t.sideChat &&
                threadNeedsYou(t)
            ) {
                count++
            }
        }
        return count
    }

    val movedCopies = if (hasDepartedHandoff) movedThreadCopyIds(threads, environmentId) else emptySet()
    val rolledUpRequests: Map<String, String> = if (hasPotentialChildRollup) {
        val byId = HashMap<String, ThreadSummary>(threads.size)
        for (i in threads.indices) {
            val t = threads[i]
            if (!t.archived && t.archivedAt == null && t.deletedAt == null) {
                byId[t.id] = t
            }
        }
        val requests = HashMap<String, String>()
        fun flag(id: String, kind: String) {
            if (requests[id] != "approval") requests[id] = kind
        }
        for (i in threads.indices) {
            val child = threads[i]
            if (child.archived || child.archivedAt != null || child.deletedAt != null) continue
            val parentId = child.parentThreadId ?: continue
            val ownRequest = child.pendingRequestKind?.takeIf { it != "auth_refresh" }?.let {
                if (it == "user_input") "user_input" else "approval"
            }
            if (child.sideChat) {
                val request = ownRequest ?: if (child.backgroundWorkNeedsUserAction) "user_input" else null
                if (request != null) flag(parentId, request)
                continue
            }
            if (child.relationshipToParent != "subagent" || child.isProviderNativeSubagentThread()) continue
            val live = if (child.activityRunStatusPresent) child.activityRunStatus != null
                else child.status in LiveSubagentStatuses
            val liveRequest = if (live) ownRequest else null
            val request = liveRequest ?: if (child.backgroundWorkNeedsUserAction) "user_input" else null
            val rollsUp = when (request) {
                "approval" -> true
                "user_input" -> child.pendingRequestUserOnly || child.backgroundWorkNeedsUserAction
                else -> false
            }
            if (request == null || !rollsUp) continue
            var parent: String? = parentId
            val seen = hashSetOf(child.id)
            while (parent != null && seen.add(parent)) {
                flag(parent, request)
                val row = byId[parent]
                parent = if (row?.relationshipToParent == "subagent" || row?.sideChat == true) row.parentThreadId else null
            }
        }
        requests
    } else {
        emptyMap()
    }

    var count = 0
    for (i in threads.indices) {
        val t = threads[i]
        if (t.id == currentThreadId ||
            t.deletedAt != null ||
            t.archived ||
            t.archivedAt != null ||
            t.relationshipToParent == "subagent" ||
            t.sideChat ||
            t.id in movedCopies
        ) {
            continue
        }
        val request = rolledUpRequests[t.id] ?: t.pendingChildRequestKind
        val effective = if (request == t.pendingChildRequestKind) t else t.copy(pendingChildRequestKind = request)
        if (threadNeedsYou(effective)) count++
    }
    return count
}
