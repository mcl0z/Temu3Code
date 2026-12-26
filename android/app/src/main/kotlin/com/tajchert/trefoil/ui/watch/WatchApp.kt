package com.tajchert.trefoil.ui.watch

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.notifications.OpenThreadRequest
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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

private fun watchRouteDepth(route: WatchRoute): Int = when (route) {
    WatchRoute.Home -> 0
    is WatchRoute.Thread, WatchRoute.NewThread, WatchRoute.Machines, WatchRoute.Usage, WatchRoute.FontSettings, WatchRoute.Ssh -> 1
    else -> 2
}

private fun watchRouteTransform(
    initialRoute: WatchRoute,
    targetRoute: WatchRoute,
    motion: WatchTransitionMotion,
    animationsOff: Boolean,
): ContentTransform {
    if (animationsOff || motion == WatchTransitionMotion.Instant) {
        return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    }
    val effectiveMotion = if (motion == WatchTransitionMotion.Replace) {
        WatchTransitionMotion.Replace
    } else {
        val fromDepth = watchRouteDepth(initialRoute)
        val toDepth = watchRouteDepth(targetRoute)
        when {
            toDepth > fromDepth -> WatchTransitionMotion.Push
            toDepth < fromDepth -> WatchTransitionMotion.Pop
            else -> motion
        }
    }
    return when (effectiveMotion) {
        WatchTransitionMotion.Instant -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
        WatchTransitionMotion.Push -> ContentTransform(
            targetContentEnter = slideInHorizontally(TfMotion.SpatialIntOffsetSpring) { (it * 0.28f).roundToInt() } +
                scaleIn(TfMotion.RevealSpring, initialScale = 0.94f) +
                fadeIn(tween(170, easing = EmphasizedDecelerate)),
            initialContentExit = slideOutHorizontally(TfMotion.SpatialIntOffsetSpring) { -(it * 0.16f).roundToInt() } +
                scaleOut(TfMotion.DepthScaleSpring, targetScale = 0.94f) +
                fadeOut(tween(140, easing = EmphasizedAccelerate)),
            targetContentZIndex = 1f,
            sizeTransform = null,
        )
        WatchTransitionMotion.Pop -> ContentTransform(
            targetContentEnter = slideInHorizontally(TfMotion.SpatialIntOffsetSpring) { -(it * 0.16f).roundToInt() } +
                scaleIn(TfMotion.DepthScaleSpring, initialScale = 0.94f) +
                fadeIn(tween(160, easing = EmphasizedDecelerate)),
            initialContentExit = slideOutHorizontally(TfMotion.SpatialIntOffsetSpring) { (it * 0.28f).roundToInt() } +
                scaleOut(TfMotion.DepthScaleSpring, targetScale = 0.94f) +
                fadeOut(tween(140, easing = EmphasizedAccelerate)),
            targetContentZIndex = -1f,
            sizeTransform = null,
        )
        WatchTransitionMotion.Replace -> ContentTransform(
            targetContentEnter = fadeIn(tween(170, easing = EmphasizedDecelerate)) +
                scaleIn(TfMotion.RevealSpring, initialScale = 0.96f),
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
    onReorderQueued: (String, String?) -> Unit = { _, _ -> },
    onResumeQueue: () -> Unit = {},
    onLoadOlderThreads: (String?) -> Unit = {},
    limitOrder: List<String> = emptyList(),
    onLimitOrderChange: ((List<String>) -> Unit)? = null,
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
    openedThread: OpenThreadRequest? = null,
    onOpenedThreadShown: () -> Unit = {},
    onSendWithAttachments: ((String, List<PendingComposerAttachment>, String?) -> Unit)? = null,
    keepConnected: Boolean = false,
    keepAliveActive: Boolean = false,
    onKeepConnectedChange: ((Boolean) -> Unit)? = null,
    noBackgroundMode: Boolean = false,
    onNoBackgroundModeChange: ((Boolean) -> Unit)? = null,
    watchHighRefreshRate: Boolean = true,
    onWatchHighRefreshRateChange: ((Boolean) -> Unit)? = null,
    agentNotifications: Boolean = true,
    onAgentNotificationsChange: ((Boolean) -> Unit)? = null,
    ignoringBatteryOptimizations: Boolean? = null,
    onOpenBatteryOptimizationSettings: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val stateHolder = rememberSaveableStateHolder()
    var stack by remember { mutableStateOf<List<WatchRoute>>(listOf(WatchRoute.Home)) }
    val current = stack.lastOrNull() ?: WatchRoute.Home
    var transitionMotion by remember { mutableStateOf(WatchTransitionMotion.Instant) }
    val exitSnapshots = remember { mutableStateMapOf<WatchRoute, ClientState>() }
    var rotaryFocusEpoch by remember { mutableIntStateOf(0) }
    LaunchedEffect(current, sshHostKey == null, sshLogin == null, screenViewer.target == null) {
        rotaryFocusEpoch++
    }

    // Disk + memory snapshot cache loaded asynchronously off the UI thread so cold-start first frame never stutters
    val cacheStorage = LocalWatchCacheStorage.current
    val cache = remember(cacheStorage) { WatchStateCache(storage = cacheStorage) }
    var diskCacheRevision by remember(cache) { mutableIntStateOf(0) }
    var diskCacheReady by remember(cache) { mutableStateOf(false) }
    LaunchedEffect(cache) {
        val loaded = withContext(Dispatchers.IO) { cache.loadFromDiskIfNeeded() }
        if (loaded) diskCacheRevision++
        diskCacheReady = true
    }
    var knownEnvironmentIds by remember(cache) { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(savedEnvironments, diskCacheReady) {
        val currentIds = savedEnvironments.mapTo(HashSet()) { it.id }
        val removedIds = knownEnvironmentIds - currentIds
        if (removedIds.isNotEmpty()) {
            withContext(Dispatchers.Default) {
                removedIds.forEach { cache.forgetEnvironment(it) }
            }
            diskCacheRevision++
        }
        if (currentIds.isNotEmpty() || knownEnvironmentIds.isNotEmpty()) {
            knownEnvironmentIds = currentIds
        }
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
        state.shellLive,
        state.shellLoaded,
        state.selectedThreadId,
        state.messages,
        state.activities,
        state.runs,
        state.selectedModel,
        state.selectedModelOptions,
        state.selectedRuntimeMode,
    ) {
        persistSig = cache.record(state)
    }
    LaunchedEffect(persistSig, diskCacheReady) {
        if (diskCacheReady && persistSig.isNotEmpty()) {
            delay(6_000L)
            withContext(Dispatchers.Default) {
                cache.flushPendingToDisk()
            }
        }
    }
    val effectiveState = remember(state, activeThreadRouteId, savedEnvironments, diskCacheRevision) {
        cache.merge(state, activeThreadRouteId, savedEnvironments)
    }

    val latestState by rememberUpdatedState(state)
    val latestEffectiveState by rememberUpdatedState(effectiveState)
    val latestDraft by rememberUpdatedState(draft)
    val latestConnectionAttempt by rememberUpdatedState(connectionAttempt)
    val latestOnClearDraft by rememberUpdatedState(onClearDraft)
    val latestOnSelectThread by rememberUpdatedState(onSelectThread)
    val latestOnOpenUsage by rememberUpdatedState(onOpenUsage)
    val latestOnCloseScreen by rememberUpdatedState(onCloseScreen)
    val latestOnCancelSsh by rememberUpdatedState(onCancelSsh)
    val latestOnSshConnect by rememberUpdatedState(onSshConnect)
    val latestOnStartDraft by rememberUpdatedState(onStartDraft)
    val latestOnSend by rememberUpdatedState(onSend)
    val latestOnOpenedThreadShown by rememberUpdatedState(onOpenedThreadShown)

    var pendingDraftThreadId by remember { mutableStateOf<String?>(null) }

    fun cleanupRemovedRoutes(previous: List<WatchRoute>, next: List<WatchRoute>) {
        val remainingKeys = next.mapTo(HashSet(next.size)) { watchRouteSlotKey(it) }
        previous.forEach { route ->
            val key = watchRouteSlotKey(route)
            if (key !in remainingKeys) {
                stateHolder.removeState(key)
            }
        }
    }

    // Track only genuine newly launched draft threads so async thread switching never bounces back to an old thread.
    LaunchedEffect(state.selectedThreadId, draft, pendingDraftThreadId) {
        val draftId = pendingDraftThreadId ?: return@LaunchedEffect
        val realId = state.selectedThreadId
        if (draft == null && !realId.isNullOrBlank()) {
            if (realId != draftId) {
                val prevStack = stack
                val updated = prevStack.map { route ->
                    when (route) {
                        is WatchRoute.Thread -> if (route.threadId == draftId) WatchRoute.Thread(realId) else route
                        is WatchRoute.Reply -> if (route.threadId == draftId) WatchRoute.Reply(realId) else route
                        is WatchRoute.ModelPicker -> if (route.threadId == draftId) WatchRoute.ModelPicker(realId) else route
                        is WatchRoute.ThreadInfo -> if (route.threadId == draftId) WatchRoute.ThreadInfo(realId) else route
                        is WatchRoute.RuntimeModePicker -> if (route.threadId == draftId) WatchRoute.RuntimeModePicker(realId) else route
                        else -> route
                    }
                }
                if (updated != prevStack) {
                    val leaving = prevStack.lastOrNull()
                    if (leaving != null) exitSnapshots[leaving] = latestEffectiveState
                    transitionMotion = WatchTransitionMotion.Instant
                    stack = updated
                    cleanupRemovedRoutes(prevStack, updated)
                }
            }
            pendingDraftThreadId = null
        }
    }

    fun push(route: WatchRoute) {
        val leaving = stack.lastOrNull()
        if (leaving != route) {
            if (leaving != null) exitSnapshots[leaving] = latestEffectiveState
            transitionMotion = WatchTransitionMotion.Push
            stack = stack + route
        }
    }

    fun pop() {
        if (stack.size > 1) {
            val prevStack = stack
            val leaving = prevStack.lastOrNull()
            if (leaving != null) exitSnapshots[leaving] = latestEffectiveState
            transitionMotion = WatchTransitionMotion.Pop
            val nextStack = prevStack.dropLast(1)
            stack = nextStack
            cleanupRemovedRoutes(prevStack, nextStack)
            val newTop = nextStack.lastOrNull()
            if (leaving is WatchRoute.Thread && newTop == WatchRoute.Home && latestDraft != null) {
                pendingDraftThreadId = null
                latestOnClearDraft()
            }
            if (newTop is WatchRoute.Thread &&
                newTop.threadId != latestEffectiveState.selectedThreadId &&
                newTop.threadId != latestDraft?.threadId &&
                newTop.threadId != pendingDraftThreadId
            ) {
                latestOnSelectThread(newTop.threadId)
            }
        }
    }

    fun popToHome() {
        pendingDraftThreadId = null
        if (latestDraft != null) latestOnClearDraft()
        val prevStack = stack
        val leaving = prevStack.lastOrNull()
        if (leaving != null && leaving != WatchRoute.Home) {
            exitSnapshots[leaving] = latestEffectiveState
            transitionMotion = WatchTransitionMotion.Pop
        }
        val nextStack = listOf(WatchRoute.Home)
        stack = nextStack
        cleanupRemovedRoutes(prevStack, nextStack)
    }

    fun replaceWithThread(threadId: String) {
        if (pendingDraftThreadId != null && pendingDraftThreadId != threadId) {
            pendingDraftThreadId = null
        }
        val prevStack = stack
        val leaving = prevStack.lastOrNull()
        if (leaving != null) exitSnapshots[leaving] = latestEffectiveState
        transitionMotion = WatchTransitionMotion.Replace
        val nextStack = listOf(WatchRoute.Home, WatchRoute.Thread(threadId))
        stack = nextStack
        cleanupRemovedRoutes(prevStack, nextStack)
    }

    // Handle notification / deep-link open-thread requests once the target environment & thread are selected.
    LaunchedEffect(openedThread) {
        val opened = openedThread ?: return@LaunchedEffect
        val selected = withTimeoutOrNull(15_000L) {
            snapshotFlow {
                val cur = latestState
                cur.environment?.id == opened.environmentId && cur.selectedThreadId == opened.threadId
            }.first { it }
        } != null
        if (selected) {
            replaceWithThread(opened.threadId)
        }
        latestOnOpenedThreadShown()
    }

    var submittedSshAttemptId by remember { mutableStateOf<Long?>(null) }
    var seenSshConnectingOrFresh by remember { mutableStateOf(false) }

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
    val onOpenBrowserRoot = remember { { push(WatchRoute.Browser(null)) } }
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
            pendingDraftThreadId = newDraft.threadId
            latestOnStartDraft(newDraft)
            if (prompt.isNotBlank()) latestOnSend(prompt)
            replaceWithThread(newDraft.threadId)
        }
    }
    val onCancelSshAndPop = remember {
        {
            submittedSshAttemptId = null
            seenSshConnectingOrFresh = false
            latestOnCancelSsh()
            pop()
        }
    }
    val onCancelSshOverlay = remember {
        {
            submittedSshAttemptId = null
            seenSshConnectingOrFresh = false
            latestOnCancelSsh()
        }
    }
    val onSubmitSsh = remember {
        { input: SshConnectionInput ->
            submittedSshAttemptId = latestConnectionAttempt.id
            seenSshConnectingOrFresh = false
            latestOnSshConnect(input)
        }
    }

    // Automatically return to Home only after observing the new SSH attempt progress and succeed.
    LaunchedEffect(
        state.connection,
        state.busy,
        state.environment?.id,
        connectionAttempt.id,
        connectionAttempt.kind,
        connectionAttempt.phase,
        submittedSshAttemptId,
    ) {
        val baselineId = submittedSshAttemptId ?: return@LaunchedEffect
        val isFreshAttempt = connectionAttempt.id != baselineId && connectionAttempt.kind == ConnectionKind.Ssh
        val enteredConnecting = state.connection != ConnectionStatus.Connected ||
            state.busy ||
            connectionAttempt.phase == ConnectionPhase.Testing ||
            connectionAttempt.phase == ConnectionPhase.AwaitingTrust
        if (isFreshAttempt || enteredConnecting) {
            seenSshConnectingOrFresh = true
        }
        if (seenSshConnectingOrFresh &&
            connectionAttempt.kind == ConnectionKind.Ssh &&
            connectionAttempt.phase == ConnectionPhase.Failed &&
            !state.busy
        ) {
            submittedSshAttemptId = null
            seenSshConnectingOrFresh = false
            return@LaunchedEffect
        }
        if (seenSshConnectingOrFresh &&
            state.connection == ConnectionStatus.Connected &&
            !state.busy &&
            connectionAttempt.kind == ConnectionKind.Ssh &&
            connectionAttempt.phase != ConnectionPhase.Testing &&
            connectionAttempt.phase != ConnectionPhase.AwaitingTrust &&
            connectionAttempt.phase != ConnectionPhase.Failed
        ) {
            submittedSshAttemptId = null
            seenSshConnectingOrFresh = false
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
            sshHostKey != null || sshLogin != null -> {
                submittedSshAttemptId = null
                seenSshConnectingOrFresh = false
                onCancelSsh()
            }
            current is WatchRoute.Browser && screenViewer.target != null -> onCloseScreen()
            current is WatchRoute.Ssh -> {
                submittedSshAttemptId = null
                seenSshConnectingOrFresh = false
                onCancelSsh()
                pop()
            }
            else -> pop()
        }
    }

    val sshOverlayVisible = sshHostKey != null || (sshLogin != null && current !is WatchRoute.Ssh)
    val overlayEnter = remember(animationsOff) {
        if (animationsOff) EnterTransition.None
        else fadeIn(tween(160, easing = EmphasizedDecelerate)) + scaleIn(TfMotion.RevealSpring, initialScale = 0.94f)
    }
    val overlayExit = remember(animationsOff) {
        if (animationsOff) ExitTransition.None
        else fadeOut(tween(130, easing = EmphasizedAccelerate)) + scaleOut(TfMotion.DepthScaleSpring, targetScale = 0.95f)
    }
    val exitingInputBlocker = remember {
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        }
    }

    var dismissedError by remember { mutableStateOf<String?>(null) }
    val activeError = state.error?.takeIf { it.isNotBlank() }
    LaunchedEffect(activeError) {
        if (activeError == null) dismissedError = null
    }
    val showErrorBanner = activeError != null &&
        activeError != dismissedError &&
        current !is WatchRoute.Ssh &&
        !sshOverlayVisible

    val routeTransition = updateTransition(targetState = current, label = "watchRouteTransition")
    LaunchedEffect(routeTransition.currentState, routeTransition.targetState, routeTransition.isRunning) {
        if (!routeTransition.isRunning && routeTransition.currentState == routeTransition.targetState) {
            exitSnapshots.clear()
        }
    }

    // Measure watch viewport once at root so every child scaffold and floating header avoids SubcomposeLayout overhead.
    BoxWithConstraints(Modifier.fillMaxSize().background(c.bg)) {
        val screenMetrics = remember(maxWidth, maxHeight) { WatchScreenMetrics(maxWidth, maxHeight) }
        val env = LocalWatchEnv.current
        CompositionLocalProvider(
            LocalWatchScreenMetrics provides screenMetrics,
            LocalWatchRotaryFocusEpoch provides rotaryFocusEpoch,
        ) {
            routeTransition.AnimatedContent(
                modifier = Modifier.fillMaxSize(),
                transitionSpec = { watchRouteTransform(initialState, targetState, transitionMotion, animationsOff) },
                contentKey = { watchRouteSlotKey(it) },
            ) { route ->
                val isCurrent = route == current
                val routeState = if (isCurrent) effectiveState else exitSnapshots[route] ?: effectiveState
                val pauseRotary = !isCurrent || sshOverlayVisible
                val blockExitingInput = if (!isCurrent) exitingInputBlocker else Modifier
                CompositionLocalProvider(LocalWatchRotaryPaused provides pauseRotary) {
                    Box(Modifier.fillMaxSize().background(c.bg).then(blockExitingInput)) {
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
                                    onLoadOlderThreads = onLoadOlderThreads,
                                    limitOrder = limitOrder,
                                )

                                is WatchRoute.Thread -> {
                                    val onOpenReply = remember(route.threadId) { { push(WatchRoute.Reply(route.threadId)) } }
                                    val onOpenThreadInfo = remember(route.threadId) { { push(WatchRoute.ThreadInfo(route.threadId)) } }
                                    val onOpenModelPicker = remember(route.threadId) { { push(WatchRoute.ModelPicker(route.threadId)) } }
                                    WatchConversationScreen(
                                        state = routeState,
                                        threadId = route.threadId,
                                        draft = matchingWatchDraft(draft, route.threadId),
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
                                        otherNeedsYou = 0,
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
                                        onReorderQueued = onReorderQueued,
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

                                is WatchRoute.Reply -> {
                                    val routeDraft = matchingWatchDraft(draft, route.threadId)
                                    WatchReplyScreen(
                                        state = routeState,
                                        threadId = route.threadId,
                                        draft = routeDraft,
                                        composerAttachments = composerAttachments,
                                        submitMessage = submitMessage,
                                        sendOutcomes = sendOutcomes,
                                        sendsInFlight = sendsInFlight,
                                        onConsumeSendOutcome = onConsumeSendOutcome,
                                        sendFailed = sendFailed,
                                        onSendDraftWithAttachments = onSendWithAttachments,
                                        queueOperationKeys = queueOperationKeys,
                                        onCancelQueued = onCancelQueued,
                                        onSteerQueued = onSteerQueued,
                                        onReorderQueued = onReorderQueued,
                                        onResumeQueue = onResumeQueue,
                                        onBack = onPop,
                                        onSend = onSend,
                                    )
                                }

                                is WatchRoute.ThreadInfo -> {
                                    val routeDraft = matchingWatchDraft(draft, route.threadId)
                                    val onOpenModelPicker = remember(route.threadId) { { push(WatchRoute.ModelPicker(route.threadId)) } }
                                    val onOpenRuntimeModePicker = remember(route.threadId) { { push(WatchRoute.RuntimeModePicker(route.threadId)) } }
                                    val onOpenBrowserForThread = remember(route.threadId) {
                                        { push(WatchRoute.Browser(route.threadId)) }
                                    }
                                    val conversationExtras = LocalConversationExtras.current
                                    val onCompactFromInfo = remember(route.threadId) {
                                        {
                                            latestOnSend("/compact")
                                            onPop()
                                        }
                                    }
                                    val onForkFromInfo: (suspend () -> Result<String>)? = remember(conversationExtras.onForkThread) {
                                        conversationExtras.onForkThread?.let { fork ->
                                            { fork(null) }
                                        }
                                    }
                                    WatchThreadInfoScreen(
                                        state = routeState,
                                        threadId = route.threadId,
                                        draft = routeDraft,
                                        onBack = onPop,
                                        onOpenModelPicker = onOpenModelPicker,
                                        onOpenRuntimeModePicker = onOpenRuntimeModePicker,
                                        onOpenBrowser = onOpenBrowserForThread,
                                        onThreadAction = onThreadAction,
                                        onLeaveThread = onPopToHome,
                                        onCompactContext = onCompactFromInfo,
                                        onForkThread = onForkFromInfo,
                                    )
                                }

                                is WatchRoute.ModelPicker -> {
                                    val routeDraft = matchingWatchDraft(draft, route.threadId)
                                    WatchModelPickerScreen(
                                        state = routeState,
                                        draft = routeDraft,
                                        onBack = onPop,
                                        onSelectModel = onSetModel,
                                        onSetModelOption = onSetModelOption,
                                        onSetModelFavorite = onSetModelFavorite,
                                        onOpenUsage = onOpenUsageRoute,
                                    )
                                }

                                is WatchRoute.RuntimeModePicker -> {
                                    val routeDraft = matchingWatchDraft(draft, route.threadId)
                                    WatchRuntimeModePickerScreen(
                                        state = routeState,
                                        draft = routeDraft,
                                        onBack = onPop,
                                        onSelectMode = onSetRuntimeMode,
                                    )
                                }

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
                                    connectionAttempt = connectionAttempt,
                                    keepConnected = keepConnected,
                                    keepAliveActive = keepAliveActive,
                                    onKeepConnectedChange = onKeepConnectedChange,
                                    noBackgroundMode = noBackgroundMode,
                                    onNoBackgroundModeChange = onNoBackgroundModeChange,
                                    watchHighRefreshRate = watchHighRefreshRate,
                                    onWatchHighRefreshRateChange = onWatchHighRefreshRateChange,
                                    agentNotifications = agentNotifications,
                                    onAgentNotificationsChange = onAgentNotificationsChange,
                                    ignoringBatteryOptimizations = ignoringBatteryOptimizations,
                                    onOpenBatteryOptimizationSettings = onOpenBatteryOptimizationSettings,
                                )

                                WatchRoute.Usage -> WatchUsageScreen(
                                    state = routeState,
                                    usage = usage,
                                    onOpenUsage = onOpenUsage,
                                    onRefreshUsage = onRefreshUsage,
                                    onBack = onPop,
                                    limitOrder = limitOrder,
                                    onLimitOrderChange = onLimitOrderChange,
                                )

                                WatchRoute.FontSettings -> WatchFontSettingsScreen(
                                    appearance = rawAppearance,
                                    onUpdateAppearance = onUpdateAppearance,
                                    onBack = onPop,
                                )

                                WatchRoute.Ssh -> WatchSshConnectScreen(
                                    busy = routeState.busy,
                                    initial = sshLogin,
                                    attempt = connectionAttempt.takeIf { it.kind == ConnectionKind.Ssh } ?: EMPTY_WATCH_CONNECTION_ATTEMPT,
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
                visible = showErrorBanner,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .padding(
                        horizontal = if (env.isRound) watchRoundHorizontalInset(screenMetrics.widthDp, 16.dp) else 10.dp,
                        vertical = if (env.isRound) 16.dp else 8.dp,
                    ),
                enter = overlayEnter,
                exit = overlayExit,
            ) {
                activeError?.let { errorText ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = c.s1.copy(alpha = 0.96f),
                        border = BorderStroke(1.dp, c.red.copy(alpha = 0.65f)),
                        shadowElevation = 3.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { dismissedError = errorText },
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = errorText,
                                style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                                color = c.red,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = TfIcons.Close,
                                contentDescription = tr("Dismiss", "关闭"),
                                modifier = Modifier.size(12.dp),
                                tint = c.red,
                            )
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
                        attempt = connectionAttempt.takeIf { it.kind == ConnectionKind.Ssh } ?: EMPTY_WATCH_CONNECTION_ATTEMPT,
                        onBack = onCancelSshOverlay,
                        onSubmit = onSubmitSsh,
                    )
                }
            }
        }
    }
}


private val EMPTY_WATCH_CONNECTION_ATTEMPT = ConnectionAttempt()

private fun matchingWatchDraft(draft: ThreadDraft?, threadId: String): ThreadDraft? =
    if (draft != null && draft.threadId == threadId) draft else null
