package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.ComposerDraftKey
import com.tajchert.trefoil.core.session.ThreadInteractionMode
import com.tajchert.trefoil.core.session.ThreadWrite
import com.tajchert.trefoil.core.session.canSnoozeThread
import com.tajchert.trefoil.core.session.parseInteractionMode
import java.time.Instant
import com.tajchert.trefoil.ui.addproject.AddProjectSheet
import com.tajchert.trefoil.ui.addproject.ProjectAddUi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import com.tajchert.trefoil.ui.screens.ScreenViewerState
import com.tajchert.trefoil.ui.screens.ScreenSessionsScreen
import com.tajchert.trefoil.ui.screens.ThreadBrowserHeaderAction
import com.tajchert.trefoil.ui.screens.ThreadBrowserHeaderMenuItem
import com.tajchert.trefoil.notifications.OpenThreadRequest
import com.tajchert.trefoil.notifications.shellFresh
import com.tajchert.trefoil.ui.ports.PortBrowserState
import com.tajchert.trefoil.ui.ports.PortsActions
import com.tajchert.trefoil.ui.ports.DevServersPane
import com.tajchert.trefoil.ui.ports.StoppedForwardNotice
import com.tajchert.trefoil.ui.ports.PortsUiState
import com.tajchert.trefoil.ui.ports.ThreadPortsChip
import com.tajchert.trefoil.ui.htmlrender.HtmlPreviewThemeEffect
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.ThreadListChrome
import com.tajchert.trefoil.ui.adaptive.WindowSpec
import com.tajchert.trefoil.ui.adaptive.rememberTwoPaneState
import com.tajchert.trefoil.ui.adaptive.resolvePanes
import com.tajchert.trefoil.ui.adaptive.shellPolicy
import com.tajchert.trefoil.ui.adaptive.zoomedFold
import androidx.compose.ui.focus.FocusRequester
import com.tajchert.trefoil.ui.adaptive.HingeAt
import com.tajchert.trefoil.ui.adaptive.SidePanelMode
import com.tajchert.trefoil.ui.ports.chipPorts
import com.tajchert.trefoil.ui.shell.DesktopSidebarFooter
import com.tajchert.trefoil.ui.shell.DesktopSidebarHeaderChrome
import com.tajchert.trefoil.ui.shell.DesktopWindowTopStrip
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import com.tajchert.trefoil.ui.shell.SidePanel
import com.tajchert.trefoil.ui.shell.SidePanelThreadTab
import com.tajchert.trefoil.ui.shell.PanelAction
import com.tajchert.trefoil.ui.shell.PanelActionsEffect
import com.tajchert.trefoil.ui.shell.SidePanelAgents
import com.tajchert.trefoil.ui.shell.threadTabLabel
import com.tajchert.trefoil.ui.shell.ThreadContextSidebar
import com.tajchert.trefoil.ui.shell.ThreadContextSidebarActions
import com.tajchert.trefoil.ui.shell.ThreadContextSidebarMinWindowWidth
import com.tajchert.trefoil.ui.shell.ThreadContextSidebarPopover
import com.tajchert.trefoil.ui.shell.ThreadContextSidebarToggle
import com.tajchert.trefoil.ui.shell.ThreadContextSideDrawerHost
import com.tajchert.trefoil.ui.shell.rememberThreadContextDrawerState
import com.tajchert.trefoil.ui.shell.shouldShowThreadContextSidebar
import com.tajchert.trefoil.ui.watch.LocalWatchEnv
import com.tajchert.trefoil.ui.shell.SidePanelTab
import com.tajchert.trefoil.ui.shell.SidePanelHost
import com.tajchert.trefoil.ui.shell.SidePanelToggle
import com.tajchert.trefoil.ui.shell.headerBudget
import com.tajchert.trefoil.ui.shell.issuesMenuLabel
import com.tajchert.trefoil.issueLinkAction
import com.tajchert.trefoil.WorkspaceMoveMode
import com.tajchert.trefoil.canStartThreadFromIssue
import com.tajchert.trefoil.canStartThreadHandoff
import com.tajchert.trefoil.issueLinkFor
import com.tajchert.trefoil.ui.issues.IssueDetailActions
import com.tajchert.trefoil.ui.issues.IssueDetailContent
import com.tajchert.trefoil.ui.issues.IssueLinkToolbarButton
import com.tajchert.trefoil.ui.issues.IssueListActions
import com.tajchert.trefoil.ui.issues.IssuesScreen
import com.tajchert.trefoil.ui.issues.IssueStartThreadButton
import com.tajchert.trefoil.ui.issues.showIssueLinkNotice
import com.tajchert.trefoil.ui.issues.IssuesUi
import com.tajchert.trefoil.ui.issues.ThreadIssueChip
import com.tajchert.trefoil.ui.issues.ThreadIssueLinksSheet
import com.tajchert.trefoil.ui.issues.isOpenableIssueUrl
import com.tajchert.trefoil.ui.shell.navEntries
import com.tajchert.trefoil.ui.shell.rememberMovableSurface
import com.tajchert.trefoil.ui.shell.resolveSidePanelTab
import com.tajchert.trefoil.ui.shell.serversMenuLabel
import com.tajchert.trefoil.ui.shell.sidePanelOpenTarget
import com.tajchert.trefoil.ui.shell.sidePanelPresentation
import com.tajchert.trefoil.ui.diff.ChangesEntry
import com.tajchert.trefoil.ui.diff.ChangesFocus
import com.tajchert.trefoil.ui.diff.ChangesScreen
import com.tajchert.trefoil.ui.diff.ChangesUi
import com.tajchert.trefoil.ui.pr.PullRequestChip
import com.tajchert.trefoil.ui.pr.PullRequestPanel
import com.tajchert.trefoil.ui.pr.PullRequestSheet
import com.tajchert.trefoil.ui.pr.PullRequestUi
import com.tajchert.trefoil.ui.shell.HeaderChipsBelow
import com.tajchert.trefoil.ui.diff.LocalChangesEntry
import com.tajchert.trefoil.ui.shell.effectiveSidePanelMode
import com.tajchert.trefoil.ui.shell.sidePanelTabs
import com.tajchert.trefoil.ui.shell.BrandPanel
import com.tajchert.trefoil.ui.shell.EmptyDetail
import com.tajchert.trefoil.ui.shell.LocalImeHeightOverride
import com.tajchert.trefoil.ui.shell.NavChrome
import com.tajchert.trefoil.ui.shell.PaneFocus
import com.tajchert.trefoil.ui.shell.PaneOrder
import com.tajchert.trefoil.ui.shell.ParentBackButton
import com.tajchert.trefoil.ui.shell.detailPaneTitle
import com.tajchert.trefoil.ui.shell.paneGroup
import com.tajchert.trefoil.ui.shell.transientList
import com.tajchert.trefoil.ui.shell.ShellBack
import com.tajchert.trefoil.ui.shell.ShellDestination
import com.tajchert.trefoil.ui.shell.ShellDrawerSheet
import com.tajchert.trefoil.ui.shell.ShellNavModel
import com.tajchert.trefoil.ui.shell.ShellNavigationRail
import com.tajchert.trefoil.ui.shell.ShellPanes
import com.tajchert.trefoil.ui.shell.ShowThreadListButton
import com.tajchert.trefoil.ui.shell.TransientList
import com.tajchert.trefoil.ui.shell.FullScreenButton
import com.tajchert.trefoil.ui.shell.FullScreenLabel
import com.tajchert.trefoil.ui.shell.destination
import com.tajchert.trefoil.ui.shell.navChrome
import com.tajchert.trefoil.ui.shell.rememberShellListState
import com.tajchert.trefoil.ui.shell.shellBack
import com.tajchert.trefoil.ui.shell.CommandPaletteActions
import com.tajchert.trefoil.ui.shell.CommandPaletteOverlay
import com.tajchert.trefoil.ui.shell.KeyboardShortcutsDialog
import com.tajchert.trefoil.ui.shell.ShortcutHost
import com.tajchert.trefoil.ui.shell.ShortcutId
import com.tajchert.trefoil.ui.shell.LocalShortcutRegistry
import com.tajchert.trefoil.ui.shell.registeredShortcutVisible
import com.tajchert.trefoil.ui.shell.adjacentThreadId
import com.tajchert.trefoil.ui.shell.listedThreadIds
import com.tajchert.trefoil.ui.shell.nextNeedsYouId
import com.tajchert.trefoil.ui.shell.RECENT_SWITCHER_SHOW_DELAY_MS
import com.tajchert.trefoil.ui.shell.RecentSwitcherEvent
import com.tajchert.trefoil.ui.shell.RecentSwitcherKeyAction
import com.tajchert.trefoil.ui.shell.RecentSwitcherOpen
import com.tajchert.trefoil.ui.shell.RecentThreadSwitcherOverlay
import com.tajchert.trefoil.ui.shell.classifyRecentSwitcherKeyEvent
import com.tajchert.trefoil.ui.shell.openRecentSwitcher
import com.tajchert.trefoil.ui.shell.recentThreadOrder
import com.tajchert.trefoil.ui.shell.recordRecentThreadVisit
import com.tajchert.trefoil.ui.shell.updateRecentSwitcher
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.platform.rememberPlatformBackAction
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.SettingsActions
import com.tajchert.trefoil.ui.settings.SettingsScreen
import com.tajchert.trefoil.ui.settings.SettingsSection
import com.tajchert.trefoil.ui.settings.SideThreadOpenMode
import com.tajchert.trefoil.ui.settings.UI_ZOOM_STEP
import com.tajchert.trefoil.ui.settings.normalizeUiZoom
import com.tajchert.trefoil.ui.inbox.InboxRouteHost
import com.tajchert.trefoil.ui.inbox.LocalInboxUi

/** Detail-pane bottom insets: the composer rides above the navigation bar and the keyboard. */
private class SnackbarBoundsHolder(var raw: Rect? = null)

private val BottomBarsAndIme @Composable get() = WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)

/** True during a phone ThreadList -> Conversation push slide so heavy timeline layout waits until nearly settled. */
internal val LocalDeferConversationTimeline = androidx.compose.runtime.compositionLocalOf { false }

private val EmptyListBanner: @Composable () -> Unit = {}

private data class DesktopNavHistoryEntry(
    val destination: ShellDestination,
    val threadId: String?,
)

private const val MAX_DESKTOP_NAV_HISTORY = 40
private const val MAX_INSPECTED_THREAD_TABS = 8

private class StableShortcutHandlers(
    val commandPalette: () -> Boolean,
    val showShortcuts: () -> Boolean,
    val openSettings: () -> Boolean,
    val dismiss: () -> Boolean,
    val zoomIn: () -> Boolean,
    val zoomOut: () -> Boolean,
    val zoomReset: () -> Boolean,
    val newThread: () -> Boolean,
    val findInThread: () -> Boolean,
    val searchThreads: () -> Boolean,
    val nextThread: () -> Boolean,
    val previousThread: () -> Boolean,
    val nextNeedsYou: () -> Boolean,
    val goThreads: () -> Boolean,
    val goScreens: () -> Boolean,
    val goServers: () -> Boolean,
    val goUsage: () -> Boolean,
    val toggleThreadList: () -> Boolean,
    val toggleSidePanel: () -> Boolean,
    val openAgents: () -> Boolean,
    val refresh: () -> Boolean,
    val visible: (ShortcutId) -> Boolean,
    val modalOpen: () -> Boolean,
    val onKeyEvent: (KeyEvent) -> Boolean,
) {
    fun buildBindings(mask: Int): Map<ShortcutId, () -> Boolean> = buildMap(21) {
        put(ShortcutId.CommandPalette, commandPalette)
        put(ShortcutId.ShowShortcuts, showShortcuts)
        put(ShortcutId.OpenSettings, openSettings)
        put(ShortcutId.Dismiss, dismiss)
        put(ShortcutId.ZoomIn, zoomIn)
        put(ShortcutId.ZoomOut, zoomOut)
        put(ShortcutId.ZoomReset, zoomReset)
        if ((mask and (1 shl 0)) != 0) put(ShortcutId.NewThread, newThread)
        put(ShortcutId.FindInThread, findInThread)
        put(ShortcutId.SearchThreads, searchThreads)
        put(ShortcutId.NextThread, nextThread)
        put(ShortcutId.PreviousThread, previousThread)
        if ((mask and (1 shl 1)) != 0) put(ShortcutId.NextNeedsYou, nextNeedsYou)
        if ((mask and (1 shl 2)) != 0) put(ShortcutId.GoThreads, goThreads)
        if ((mask and (1 shl 3)) != 0) put(ShortcutId.GoScreens, goScreens)
        if ((mask and (1 shl 4)) != 0) put(ShortcutId.GoServers, goServers)
        if ((mask and (1 shl 5)) != 0) put(ShortcutId.GoUsage, goUsage)
        if ((mask and (1 shl 6)) != 0) put(ShortcutId.ToggleThreadList, toggleThreadList)
        if ((mask and (1 shl 7)) != 0) put(ShortcutId.ToggleSidePanel, toggleSidePanel)
        if ((mask and (1 shl 8)) != 0) put(ShortcutId.OpenAgents, openAgents)
        if ((mask and (1 shl 9)) != 0) put(ShortcutId.Refresh, refresh)
    }
}

/** Initial navigation state for previews and tests: opens destinations that otherwise need UI interaction. */
data class ShellStart(
    val showThread: Boolean = false, val showUsage: Boolean = false, val usageTab: Int = 0,
    val showScreens: Boolean = false, val showPorts: Boolean = false, val choosingEnvironment: Boolean = false,
    /** Opens the navigation drawer (two panes without a rail); ignored where there is no drawer. */
    val navigationOpen: Boolean = false,
    /** Starts with the thread list collapsed where the window allows collapsing. */
    val listCollapsed: Boolean = false,
    /** Opens this side panel tab by name ("Preview", "Screens", "Agents"); docked or mapped as the window allows. */
    val sidePanelTab: String? = null,
    /** Starts with this side thread (a child of the selected thread) as the inspector target; pair it with sidePanelTab = "Thread". */
    val inspectorThreadId: String? = null,
    /** The side panel tab (by name) Back returns to from the inspector; null closes the panel. */
    val inspectorFrom: String? = null,
    /** Opens the Issues destination (needs a connected state with issuesSupported to stay there). */
    val showIssues: Boolean = false,
)

/** How long a notification tap's selected thread may take to reach this composition before it is shown. */
private const val OPENED_THREAD_WAIT_MS = 2_000L

@Composable
fun TrefoilApp(
    state: ClientState, savedEnvironments: List<SavedEnvironment>,
    onPair: (String, String, Boolean) -> Unit, onConnect: (SavedEnvironment) -> Unit,
    onSelectThread: (String) -> Unit, onSend: (String) -> Unit, onStop: () -> Unit,
    onRespond: (String, String, Map<String, List<String>>) -> Unit,
    draft: ThreadDraft?, onStartDraft: (ThreadDraft) -> Unit, onCancelDraft: () -> Unit,
    onSetRuntimeMode: (RuntimeMode) -> Unit, onSetModel: (ModelOption) -> Unit,
    onReconnect: () -> Unit, onDisconnect: () -> Unit, onForget: (SavedEnvironment) -> Unit,
    onSelectThreadFast: ((String) -> ClientState?)? = null,
    onThreadShown: (Boolean) -> Unit = {},
    onHtmlPreviewTheme: (HtmlPreviewTheme?) -> Unit = {},
    onSubmitMessage: (ComposerSubmission, FollowUpMode?) -> Unit = { submission, _ -> onSend(submission.text) },
    sendOutcomes: Map<String, SendOutcome> = emptyMap(), onConsumeSendOutcome: (String) -> Unit = {}, stopPendingKeys: Set<String> = emptySet(),
    sendsInFlight: Set<String> = emptySet(), queueOperationKeys: Set<String> = emptySet(),
    resumeOperationKeys: Set<String> = emptySet(),
    onResumeThread: ((ThreadTarget, String) -> Unit)? = null,
    onForkFromPoint: ((ThreadTarget, ThreadForkPoint) -> Unit)? = null,
    onCancelQueued: (String) -> Unit = {}, onSteerQueued: (String) -> Unit = {}, onReorderQueued: (String, String?) -> Unit = { _, _ -> }, onResumeQueue: () -> Unit = {},
    keepConnected: Boolean = false, onSetModelOption: (String, Any) -> Unit = { _, _ -> }, onSetModelFavorite: (ModelKey, Boolean) -> Unit = { _, _ -> },
    onKeepConnectedChange: (Boolean) -> Unit = {},
    agentNotifications: Boolean = false, onAgentNotificationsChange: (Boolean) -> Unit = {},
    agentNotificationsOnlyWhenNeeded: Boolean = false, onAgentNotificationsOnlyWhenNeededChange: (Boolean) -> Unit = {},
    limitOrder: List<String> = emptyList(), onLimitOrderChange: ((List<String>) -> Unit)? = null,
    onUpdateThreadGroup: ((groupId: String, name: String, icon: ThreadGroupIcon?) -> Unit)? = null,
    openedThread: OpenThreadRequest? = null, onOpenedThreadShown: () -> Unit = {},
    onSshConnect: (SshConnectionInput) -> Unit = {},
    sshHostKey: SshHostKey? = null,
    onTrustSsh: () -> Unit = {},
    onCancelSsh: () -> Unit = {},
    sshLogin: SshConnectionInput? = null,
    onSshKeyPickerActive: (Boolean) -> Unit = {},
    connectionAttempt: ConnectionAttempt = ConnectionAttempt(),
    onLoadActivity: (String) -> Unit = {},
    history: ThreadHistoryState = ThreadHistoryState(),
    onLoadEarlierHistory: () -> Unit = {},
    screenViewer: ScreenViewerState = ScreenViewerState(),
    onRefreshScreens: () -> Unit = {},
    onOpenScreen: (ScreenTarget) -> Unit = {},
    onCloseScreen: () -> Unit = {},
    isScreenAccessCurrent: (ScreenAccess) -> Boolean = { false },
    fileDownloadUi: FileDownloadUi = FileDownloadUi(),
    sendFailed: Flow<Unit> = emptyFlow(),
    onThreadAction: (ThreadTarget, ThreadAction, String?) -> Unit = { _, _, _ -> },
    onLoadOlderThreads: (String?) -> Unit = {},
    onUndoSettlement: (SettlementUndo) -> Unit = {},
    machineProbes: Map<String, MachineProbe> = emptyMap(),
    onStopSubagent: (String) -> Unit = {},
    /** Streams a side thread of the selected thread into [ClientState.inspector]; the shell closes it again when the Thread tab is not shown. */
    onOpenInspector: (String) -> Unit = {},
    onCloseInspector: () -> Unit = {},
    usage: UsageUiState = UsageUiState(),
    onOpenUsage: () -> Unit = {},
    onUsageRange: (UsageRange) -> Unit = {},
    onRefreshUsage: () -> Unit = {},
    onRetryUsage: () -> Unit = {},
    onAnswerUsageAccess: (List<UsageAccessAnswer>) -> Unit = {},
    usageOpenRequest: Pair<Long, com.tajchert.trefoil.widget.UsageWidgetTab>? = null,
    pairLinkRequest: Pair<Long, String>? = null,
    /** Saved machines whose sign-in the host rejected, with its reason; the current one shows a persistent Pair again banner. */
    authRejected: Map<String, String> = emptyMap(),
    onAllowLocalNetworkHttp: (String, Boolean) -> Unit = { _, _ -> },
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    composerDrafts: ComposerDraftUi = ComposerDraftUi(),
    composerAttachments: ComposerAttachmentUi = ComposerAttachmentUi(),
    onSendWithAttachments: (String, List<PendingComposerAttachment>, String?) -> Unit = { value, _, _ -> onSend(value) },
    promptSuggestions: PromptSuggestionUi = PromptSuggestionUi(),
    sideChat: SideChatUi = SideChatUi(),
    handoff: HandoffUi = HandoffUi(),
    workspace: ThreadWorkspaceUi = ThreadWorkspaceUi(),
    portBrowser: PortBrowserState? = null,
    onOpenPortInApp: (Int) -> Unit = {},
    onOpenPortExternal: (Int) -> Unit = {},
    onStopPortForward: (Int) -> Unit = {},
    onForwardPort: (Int) -> Unit = {},
    onClosePortBrowser: () -> Unit = {},
    stoppedForwards: Map<String, StoppedForwardNotice> = emptyMap(),
    onDismissStoppedForwards: (environmentId: String) -> Unit = {},
    changes: ChangesUi = ChangesUi(),
    pullRequests: PullRequestUi = PullRequestUi(),
    start: ShellStart = ShellStart(),
    // Opens a linked issue from the thread header's issue sheet; null opens the link's URL in the browser (http and https only).
    onOpenIssue: ((ThreadIssueLink) -> Unit)? = null,
    // The issue list and detail; the defaults leave the Issues destination without data (previews, tests).
    issues: IssuesUi = IssuesUi(),
    appearance: ClientAppearanceSettings = ClientAppearanceSettings(),
    settingsActions: SettingsActions = SettingsActions(),
    swipeActions: SwipeActions = SwipeActions(),
    onSwipeActionsChange: (SwipeActions) -> Unit = {},
    onThreadWrites: (List<ThreadWrite>) -> Unit = {},
    threadWriteReport: String? = null,
    onDismissThreadWriteReport: () -> Unit = {},
    /** The workspace Files browser; null hides it (previews, tests). */
    workspaceFiles: com.tajchert.trefoil.ui.files.WorkspaceFilesCoordinator? = null,
    /** The pull request list (search, paste a link); null hides it (previews, tests). */
    pullRequestList: com.tajchert.trefoil.ui.pr.PullRequestListCoordinator? = null,
    /** A text, link or image share from another app, waiting for a machine and project (see [IncomingShareHost]). */
    incomingShare: IncomingShareUi = IncomingShareUi(),
    /** Optional handler to attach shared image URIs to a new-thread draft on platforms that support it. */
    onAttachSharedImages: ((ComposerDraftKey, List<String>) -> Unit)? = null,
    /** "Add project" from the new-thread sheet and clone progress; without actions both stay hidden (previews, tests). */
    projectAdd: ProjectAddUi = ProjectAddUi(),
    /** Local rename and pin of saved machines; without it the machine list offers neither. */
    machineEdits: MachineEdits? = null,
    /** Optional persisted recent-search store (public bridge for internal [RecentSearchesUi]); null uses in-memory history. */
    recentSearchStore: RecentSearchStoreContract? = null,
) {
    TrefoilTheme(appearance = appearance) {
        val conversationState = rememberSaveableStateHolder()
        // Folded timelines of recently shown threads, for this environment only (memory only; see TimelineFoldMemo).
        val timelineFolds = remember(state.environment?.id) { TimelineFoldMemo() }
        val shellContentState = rememberSaveableStateHolder()
        var adding by rememberSaveable { mutableStateOf(false) }
        var commandPaletteOpen by rememberSaveable { mutableStateOf(false) }
        var shortcutsOpen by rememberSaveable { mutableStateOf(false) }
        var swipeSettings by rememberSaveable { mutableStateOf(false) }
        val conversationTriggers = remember { ConversationCommandTriggers() }
        var pendingSearchListFocus by remember { mutableIntStateOf(0) }
        // The root key handler reads this at key time; the bindings are rebuilt after each composition (below) from the same actions the buttons call.
        val shortcutHost = remember { ShortcutHost() }
        LaunchedEffect(pendingSearchListFocus) {
            if (pendingSearchListFocus == 0) return@LaunchedEffect
            var attempts = 0
            do {
                withFrameNanos { }
                val focused = shortcutHost.registry.action(ShortcutId.SearchThreads)?.invoke() == true
            } while (!focused && ++attempts < 6)
        }
        // Key events only reach a window whose Compose tree holds focus, so the root takes focus once when nothing else has (a tap, Tab or a field keeps its own).
        val rootFocus = remember { FocusRequester() }
        var rootHasFocus by remember { mutableStateOf(false) }
        val backAction = rememberPlatformBackAction()
        val snackbar = remember { SnackbarHostState() }
        val threadSettledMsg by rememberUpdatedState(tr("Thread settled", "对话已结束"))
        val undoLabel by rememberUpdatedState(tr("Undo", "撤销"))
        LaunchedEffect(state.settlementUndo) {
            state.settlementUndo?.let { undo ->
                val settled = if (undo.count == 1) threadSettledMsg else l10n("${undo.count} threads settled", "已处理 ${undo.count} 个对话")
                if (snackbar.showSnackbar(settled, undoLabel, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) onUndoSettlement(undo)
            }
        }
        var sshConnecting by rememberSaveable { mutableStateOf(false) }
        var pairing by rememberSaveable { mutableStateOf(false) }
        // One saved destination. Screens and Dev servers belong to the environment they were opened for and fall back to Threads on a switch.
        val environmentId = state.environment?.id
        var savedDestination by rememberSaveable { mutableStateOf(start.destination()) }
        var destinationEnvironment by rememberSaveable { mutableStateOf(environmentId) }
        val destination = if (savedDestination.environmentScoped && destinationEnvironment != environmentId) ShellDestination.Threads else savedDestination
        var screenFullscreen by rememberSaveable { mutableStateOf(false) }
        // The turn the Changes screen shows (null: the newest); it belongs to the selected thread.
        var changesTurn by rememberSaveable(state.selectedThreadId) { mutableStateOf<Int?>(null) }
        // What a tapped chat file link asks for: the file Changes scrolls to, and the file the Files viewer opens.
        var changesFocus by remember(state.environment?.id, state.selectedThreadId) { mutableStateOf<ChangesFocus?>(null) }
        var focusRequestId by remember { mutableIntStateOf(0) }
        var pendingLinkedFile by remember(state.environment?.id, state.selectedThreadId) { mutableStateOf<String?>(null) }
        // The side panel beside the conversation: the open tab and the last used one, saved by enum name only. It belongs to one machine.
        var sidePanelTabName by rememberSaveable { mutableStateOf(start.sidePanelTab) }
        var lastPanelTabName by rememberSaveable { mutableStateOf(start.sidePanelTab) }
        var panelEnvironment by rememberSaveable { mutableStateOf(environmentId) }
        // The inspected side thread behind the Thread tab: its id, the tab it was opened from (Back returns there) and the selected thread it
        // belongs to. Saved with the panel; the stream itself is opened and closed by the effect below, never saved.
        var inspectorThreadId by rememberSaveable { mutableStateOf(start.inspectorThreadId) }
        var inspectorFrom by rememberSaveable { mutableStateOf(start.inspectorFrom) }
        // "Add to chat" from the Thread tab: a reference for the selected thread's composer, until that composer has taken it.
        var referenceInsert by remember { mutableStateOf<ThreadReferenceInsert?>(null) }
        // "Add to draft" from the Files browser: a file mention for the selected thread's composer, until that composer has taken it.
        var fileInsert by remember { mutableStateOf<com.tajchert.trefoil.ui.files.FileMentionInsert?>(null) }
        var inspectorParent by rememberSaveable { mutableStateOf(start.inspectorThreadId?.let { state.selectedThreadId }) }
        val dropInspector: () -> Unit = { inspectorThreadId = null; inspectorFrom = null; if (sidePanelTabName == SidePanelTab.Thread.name) sidePanelTabName = null }
        val panelEnvironmentMismatch = environmentId != null && panelEnvironment != environmentId
        val inspectorThreadMismatch = inspectorThreadId != null && (draft != null || (state.selectedThreadId != null && state.selectedThreadId != inspectorParent))
        val activeInspectorThreadId = if (panelEnvironmentMismatch || inspectorThreadMismatch) null else inspectorThreadId
        val effectiveSidePanelTabName = when {
            panelEnvironmentMismatch -> null
            inspectorThreadMismatch && sidePanelTabName == SidePanelTab.Thread.name -> null
            else -> sidePanelTabName
        }
        LaunchedEffect(panelEnvironmentMismatch, environmentId) {
            if (panelEnvironmentMismatch) {
                panelEnvironment = environmentId
                sidePanelTabName = null
                dropInspector()
            }
        }
        LaunchedEffect(inspectorThreadMismatch) {
            if (inspectorThreadMismatch) dropInspector()
        }
        val savedPanelTab = SidePanelTab.entries.firstOrNull { it.name == effectiveSidePanelTabName }
        // Closing the panel ends what only the panel showed, whichever tab is in front: a page in Preview, a viewer in Screens and the
        // inspected thread. Nothing live (a tunnel page, a screen stream) stays open behind a closed panel; switching tabs keeps all of it.
        // An issue opened from a thread chip is held for the panel's Issue tab until the panel closes.
        var panelIssueOpen by rememberSaveable { mutableStateOf(false) }
        var sidePanelMaximized by rememberSaveable(environmentId) { mutableStateOf(false) }
        var inspectedThreadHistory by rememberSaveable(environmentId, state.selectedThreadId) { mutableStateOf<List<String>>(emptyList()) }
        LaunchedEffect(activeInspectorThreadId) {
            val id = activeInspectorThreadId ?: return@LaunchedEffect
            if (id !in inspectedThreadHistory) {
                inspectedThreadHistory = (inspectedThreadHistory + id).takeLast(MAX_INSPECTED_THREAD_TABS)
            }
        }
        // On a phone the opened detail replaces the list; two panes keep it beside the list. Saved, with the controller holding the issue.
        var issueDetailOpen by rememberSaveable { mutableStateOf(false) }
        val closePanel: () -> Unit = {
            panelIssueOpen = false
            sidePanelMaximized = false
            changesFocus = null
            if (portBrowser != null) onClosePortBrowser()
            screenFullscreen = false; onCloseScreen()
            sidePanelTabName = null
            inspectorThreadId = null; inspectorFrom = null
        }
        // Every destination change (rail, drawer, menus, Back out of a destination) closes the side panel.
        val navigate: (ShellDestination) -> Unit = { next ->
            val leavingScreens = destination == ShellDestination.Screens && next != ShellDestination.Screens
            if (sidePanelTabName != null) {
                closePanel()
            } else if (leavingScreens) {
                screenFullscreen = false
                onCloseScreen()
            }
            savedDestination = next
            destinationEnvironment = environmentId
        }
        // The Thread tab is never the "last used" tab: it only exists while its target does.
        val openPanel: (SidePanelTab) -> Unit = { nextTab ->
            if (sidePanelTabName == SidePanelTab.Screens.name && nextTab != SidePanelTab.Screens && destination != ShellDestination.Screens) {
                screenFullscreen = false
                onCloseScreen()
            }
            sidePanelTabName = nextTab.name
            if (nextTab != SidePanelTab.Thread) lastPanelTabName = nextTab.name
            panelEnvironment = environmentId
        }
        // "Dock beside thread": the open browser leaves the Servers destination for the Preview tab in one state change (same composition).
        val dockBrowserBesideThread: () -> Unit = {
            savedDestination = ShellDestination.Threads; destinationEnvironment = environmentId; openPanel(SidePanelTab.Preview)
        }
        // No environment (restoring, reconnecting) keeps the owner, as the side panel does: the same machine coming back restores its destination.
        LaunchedEffect(environmentId) {
            if (environmentId != null && destinationEnvironment != environmentId) { if (savedDestination.environmentScoped) savedDestination = ShellDestination.Threads; destinationEnvironment = environmentId }
        }
        // The shell's view of the state (no transcript): the thread list and the connection banners take it, so a streaming reply
        // in the open thread does not recompose them; see threadListView.
        val shellStateMemo = remember { ThreadListViewMemo() }
        val shellState = remember(state) { shellStateMemo.get(state) }
        val threadListDerivedCache = remember(environmentId) { ThreadListDerivedCache() }
        val choosingEnvironment = destination == ShellDestination.Machines
        val showInbox = destination == ShellDestination.Inbox
        val showUsage = destination == ShellDestination.Usage
        val showScreens = destination == ShellDestination.Screens
        val showPorts = destination == ShellDestination.Servers
        // The Issues entry follows the server's capability; while reconnecting it keeps the last known answer so the rail does not blink.
        var issuesLastKnown by rememberSaveable(environmentId) { mutableStateOf(state.issuesSupported) }
        LaunchedEffect(state.connection, state.issuesSupported) { if (state.connection == ConnectionStatus.Connected) issuesLastKnown = state.issuesSupported }
        val issuesAvailable = state.environment != null && (if (state.connection == ConnectionStatus.Connected) state.issuesSupported else issuesLastKnown)
        // The capability going away (or the machine) returns to Threads, as Dev servers do.
        LaunchedEffect(issuesAvailable) {
            if (!issuesAvailable) { issueDetailOpen = false; panelIssueOpen = false; if (savedDestination == ShellDestination.Issues) savedDestination = ShellDestination.Threads }
        }
        LaunchedEffect(environmentId) { issueDetailOpen = false; panelIssueOpen = false }
        val drawerState = rememberDrawerState(if (start.navigationOpen) DrawerValue.Open else DrawerValue.Closed)
        // A t3code: link opens the pair dialog pre-filled and never submits. Plain remember: the link is not persisted.
        var pairLink by remember { mutableStateOf<Pair<Long, String>?>(null) }
        LaunchedEffect(pairing) { if (!pairing) pairLink = null }
        var creating by rememberSaveable { mutableStateOf(false) }
        // Project of the draft row that opened the sheet; null when opened from "+".
        var creatingProject by rememberSaveable { mutableStateOf<String?>(null) }
        val uiScope = rememberCoroutineScope()
        val draftDiscardedMsg by rememberUpdatedState(tr("Draft discarded", "草稿已丢弃"))
        val latestComposerDrafts by rememberUpdatedState(composerDrafts)
        val discardDraft: (com.tajchert.trefoil.core.session.ComposerDraft) -> Unit = remember(uiScope, snackbar) {
            { discarded ->
                // The token restores only while nothing replaced the draft meanwhile.
                val drafts = latestComposerDrafts
                val undo = drafts.discard(discarded.key)
                if (undo != null) uiScope.launch { if (snackbar.showSnackbar(draftDiscardedMsg, undoLabel, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) drafts.restore(undo) }
            }
        }
        // First prompt typed in the new-thread sheet; the draft conversation sends it via its composer.
        var seedPrompt by rememberSaveable { mutableStateOf<String?>(null) }
        // A widget request picks the tab; the header chip and menu always open Limits.
        var usageTab by rememberSaveable { mutableIntStateOf(start.usageTab) }
        LaunchedEffect(usageOpenRequest) {
            if (usageOpenRequest != null) { usageTab = usageOpenRequest.second.ordinal; navigate(ShellDestination.Usage); if (state.canReadUsage) onOpenUsage() }
        }
        LaunchedEffect(state.environment?.id, state.canReadUsage) {
            if (showUsage && state.canReadUsage) onOpenUsage()
        }
        // Dev servers need a live environment whose server answers discovery; an older server hides the feature.
        val portsAvailable = state.environment != null && state.localServers.supported
        LaunchedEffect(portsAvailable) { if (!portsAvailable && savedDestination == ShellDestination.Servers) savedDestination = ShellDestination.Threads }
        // Leaving for the machine list drops the browser page; the forward itself stays open until stopped or disconnected.
        LaunchedEffect(choosingEnvironment) { if (choosingEnvironment) onClosePortBrowser() }
        val currentStoppedNotice = remember(environmentId, stoppedForwards) {
            environmentId?.let { stoppedForwards[it] }?.message
        }
        val portThreadTitles = remember(state.threads, portsAvailable) {
            if (!portsAvailable) emptyMap() else state.threads.associate { it.id to it.title }
        }
        val portsCanWrite = state.canWrite && state.connection == ConnectionStatus.Connected
        val portsUi = remember(
            state.localServers,
            state.portForwards,
            portThreadTitles,
            state.previewTunnelDisabled,
            portsCanWrite,
            state.selectedThreadId,
            currentStoppedNotice,
        ) {
            PortsUiState(
                servers = if (state.localServers.live) state.localServers.servers else emptyList(),
                forwards = state.portForwards,
                threadTitles = portThreadTitles,
                live = state.localServers.live,
                supported = state.localServers.supported,
                tunnelsDisabled = state.previewTunnelDisabled,
                canWrite = portsCanWrite,
                selectedThreadId = state.selectedThreadId,
                stoppedNotice = currentStoppedNotice,
            )
        }
        // "Back to conversations" can sit beside an open page (a wide window without a rail), so leaving closes the page too.
        val latestPortBrowser by rememberUpdatedState(portBrowser)
        val latestOnClosePortBrowser by rememberUpdatedState(onClosePortBrowser)
        val latestEnvironmentId by rememberUpdatedState(state.environment?.id)
        val latestOnDismissStoppedForwards by rememberUpdatedState(onDismissStoppedForwards)
        val latestPortsNavigate by rememberUpdatedState(navigate)
        val portsActions = remember(onOpenPortInApp, onOpenPortExternal, onStopPortForward, onForwardPort) {
            PortsActions(
                onBack = { if (latestPortBrowser != null) latestOnClosePortBrowser(); latestPortsNavigate(ShellDestination.Threads) },
                onOpenInApp = onOpenPortInApp,
                onOpenExternal = onOpenPortExternal,
                onStopForward = onStopPortForward,
                onForwardManual = onForwardPort,
                onDismissStoppedNotice = { latestEnvironmentId?.let(latestOnDismissStoppedForwards) },
            )
        }
        LaunchedEffect(state.environment?.id, screenViewer.target) { if (screenViewer.target == null) screenFullscreen = false }
        var showThread by rememberSaveable { mutableStateOf(start.showThread) }
        LaunchedEffect(state.selectedThreadId, draft) {
            if (state.selectedThreadId == null && draft == null) showThread = false
        }
        var submittedSsh by remember { mutableStateOf(false) }
        var submittedPair by remember { mutableStateOf(false) }
        // The current machine's sign-in was rejected: its banner opens the pair dialog (a new link replaces the token).
        val signInRejection = state.environment?.id?.let(authRejected::get)
        val pairAgain: (() -> Unit)? = if (signInRejection != null) ({ adding = false; submittedPair = false; pairing = true }) else null
        LaunchedEffect(pairLinkRequest) {
            if (pairLinkRequest != null) {
                // Replace the dialog's link rather than stack another one; a never-submitted SSH form is closed like its Cancel button,
                // other SSH prompts keep the screen and the pair dialog waits behind them (nothing is cancelled).
                adding = false
                if (sshConnecting && !submittedSsh && !state.busy && sshLogin == null && sshHostKey == null) { sshConnecting = false; submittedSsh = false; onCancelSsh() }
                pairLink = pairLinkRequest; submittedPair = false; pairing = true; navigate(ShellDestination.Machines); showThread = false
            }
        }
        LaunchedEffect(connectionAttempt) {
            if (connectionAttempt.phase == ConnectionPhase.Succeeded) {
                if (connectionAttempt.kind == ConnectionKind.Ssh && submittedSsh) { sshConnecting = false; submittedSsh = false; if (choosingEnvironment) navigate(ShellDestination.Threads) }
                if (connectionAttempt.kind == ConnectionKind.Pairing && submittedPair) { pairing = false; submittedPair = false; if (choosingEnvironment) navigate(ShellDestination.Threads) }
            }
        }
        val cancelDraft: () -> Unit = { if (draft != null) onCancelDraft() }
        // Records (parentId -> childId) on explicit child entry so newly spawned subagents still get Push motion.
        var pushedChildPair by remember { mutableStateOf<Pair<String, String>?>(null) }
        // Holds the clicked thread id across the async gap before client.selectThread publishes it, so the opened page
        // immediately renders "Loading…" instead of flashing the previous thread or an empty-history placeholder.
        // When [onSelectThreadFast] hits the in-memory projection cache on frame 0, [instantOpenState] carries the real
        // cached messages in the exact same Compose snapshot as `showThread = true` (zero 1-frame `combine` lag).
        var openingThreadId by remember(state.environment?.id) { mutableStateOf<String?>(null) }
        var instantOpenState by remember(state.environment?.id) { mutableStateOf<ClientState?>(null) }
        LaunchedEffect(state.selectedThreadId, draft, openingThreadId, instantOpenState) {
            if (openingThreadId != null && (state.selectedThreadId == openingThreadId || draft != null)) {
                openingThreadId = null
            }
            if (instantOpenState != null && (state.selectedThreadId == instantOpenState?.selectedThreadId || draft != null)) {
                instantOpenState = null
            }
        }
        val select: (String) -> Unit = { id ->
            if (pushedChildPair?.second != id) pushedChildPair = null
            cancelDraft()
            val fast = onSelectThreadFast?.invoke(id) ?: run {
                onSelectThread(id)
                null
            }
            instantOpenState = fast
            openingThreadId = if (fast == null && state.selectedThreadId != id) id else null
            showThread = true
        }
        var showAgents by rememberSaveable { mutableStateOf(false) }
        // Keyed by thread: another thread starts with the issue sheet closed.
        var showIssueLinks by rememberSaveable(state.selectedThreadId) { mutableStateOf(false) }
        var showFiles by rememberSaveable(state.selectedThreadId) { mutableStateOf(false) }
        var openArtifactsSignal by rememberSaveable(state.selectedThreadId) { mutableIntStateOf(0) }
        var menuRenameTarget by remember(state.environment?.id, state.selectedThreadId) { mutableStateOf<ThreadSummary?>(null) }
        var menuRenameTitle by remember(state.environment?.id, state.selectedThreadId) { mutableStateOf("") }
        var menuSnoozeTarget by remember(state.environment?.id, state.selectedThreadId) { mutableStateOf<ThreadSummary?>(null) }
        var menuRuntimeTarget by remember(state.environment?.id, state.selectedThreadId) { mutableStateOf<ThreadSummary?>(null) }
        var menuIconTarget by remember(state.environment?.id, state.selectedThreadId) { mutableStateOf<ThreadSummary?>(null) }
        var menuDeleteTarget by remember(state.environment?.id, state.selectedThreadId) { mutableStateOf<ThreadSummary?>(null) }
        var menuForking by remember(state.selectedThreadId) { mutableStateOf(false) }
        // Keyed by machine: a switch closes the list instead of reopening it against the new machine.
        var showPullRequestList by rememberSaveable(state.environment?.id) { mutableStateOf(false) }
        val selectedThread = remember(state.threads, state.archived.threads, state.selectedThreadId) {
            state.findThread(state.selectedThreadId)
        }
        val issueLinks = if (draft == null) selectedThread?.issues.orEmpty() else emptyList()
        val uriHandler = LocalUriHandler.current
        val openIssueUrl: (ThreadIssueLink) -> Unit = onOpenIssue ?: { link -> if (isOpenableIssueUrl(link.url)) runCatching { uriHandler.openUri(link.url) } }
        // An issue the server can show opens as the detail (the side panel's Issue tab where it docks, a pushed screen otherwise); anything
        // else opens its page in the browser. The link's identity is its project plus tracker, host, scope and key.
        val openIssueDetail: (ThreadIssueLink, Boolean) -> Unit = { link, canDock ->
            if (!issuesAvailable || environmentId == null) openIssueUrl(link) else {
                issues.onOpenIssue(environmentId, IssueRef(link.projectId, link.key.tracker, link.key.host, link.key.scope, link.key.key), link.key)
                if (canDock) { panelIssueOpen = true; openPanel(SidePanelTab.Issue) } else { issueDetailOpen = true; navigate(ShellDestination.Issues) }
            }
        }
        // A thread linked from an issue opens inside the issue's own machine; an archived one says so instead of failing.
        val archivedThreadMsg by rememberUpdatedState(tr("That thread is archived", "该对话已归档"))
        val openThreadErrorMsg by rememberUpdatedState(tr("Could not open that thread", "无法打开该对话"))
        val openLinkedThread: (IssueLinkedThread) -> Unit = { thread ->
            val owner = issues.detail.environmentId
            if (thread.archived) uiScope.launch { snackbar.showSnackbar(archivedThreadMsg) }
            else if (owner != null && owner == environmentId) uiScope.launch {
                if (issues.onOpenThread(owner, thread.id)) { navigate(ShellDestination.Threads); onClosePortBrowser(); showThread = true }
                else snackbar.showSnackbar(openThreadErrorMsg)
            }
        }
        val effectiveAgents = remember(state.subagents, state.threads, state.childApprovals) {
            effectiveSubagents(state.subagents, state.threads, state.childApprovals)
        }
        val shellThreadIds = remember(state.threads, state.shellLive, state.connection, state.selectedThreadId, state.familiesRead) {
            completeShellThreadIds(state)
        }
        val roster = remember(state.runs, effectiveAgents, shellThreadIds) {
            if (effectiveAgents.isEmpty()) null else subagentRoster(state.runs, effectiveAgents, shellThreadIds = shellThreadIds)
        }
        val pill = remember(roster) { roster?.let { subagentPill(it) } }
        // A subagent child or side chat goes back to its parent when that parent is loaded, otherwise to the list.
        val parentThread = remember(draft != null, selectedThread, state.threads) {
            if (draft != null || selectedThread == null || (selectedThread.relationshipToParent != "subagent" && !selectedThread.sideChat)) null
            else selectedThread.parentThreadId?.let { id -> state.threads.firstOrNull { it.id == id } }
        }
        // Back only targets the parent when it can load; offline, an uncached parent would fail and trap back on the child.
        val backParent = parentThread?.takeIf { state.connection == ConnectionStatus.Connected }
        val openAgent: (String) -> Unit = { id ->
            state.selectedThreadId?.let { currentId -> if (currentId != id) pushedChildPair = currentId to id }
            showAgents = false
            select(id)
        }
        // A roster that disappears (rollback, thread change) closes the sheet instead of leaving it armed to reopen.
        LaunchedEffect(roster == null) { if (roster == null) showAgents = false }
        // Thread events briefly clear canWrite; the steady value keeps Stop and its dialog from flickering.
        val steadyWrite = rememberSteadyCanWrite(state)
        val connected = state.environment != null
        val threadServers = remember(state.localServers, state.selectedThreadId) {
            val selectedId = state.selectedThreadId
            if (!state.localServers.live || selectedId == null) emptyList()
            else state.localServers.servers.filter { it.belongsToThread(selectedId) }
        }
        val latestNavigate by rememberUpdatedState(navigate)
        val latestOnDisconnect by rememberUpdatedState(onDisconnect)
        val latestOnOpenUsage by rememberUpdatedState(onOpenUsage)
        val latestCanReadUsage by rememberUpdatedState(state.canReadUsage)
        val latestOnKeepConnectedChange by rememberUpdatedState(onKeepConnectedChange)
        val latestOnAgentNotificationsChange by rememberUpdatedState(onAgentNotificationsChange)
        val latestOnAgentNotificationsOnlyWhenNeededChange by rememberUpdatedState(onAgentNotificationsOnlyWhenNeededChange)
        val latestDockBrowserBesideThread by rememberUpdatedState(dockBrowserBesideThread)
        val latestOnLimitOrderChange by rememberUpdatedState(onLimitOrderChange)
        val hasLimitOrderChange = onLimitOrderChange != null
        val latestOnUpdateThreadGroup by rememberUpdatedState(onUpdateThreadGroup)
        val hasUpdateThreadGroup = onUpdateThreadGroup != null
        val isDesktop = settingsActions.isDesktop
        var contextSidebarOpen by rememberSaveable { mutableStateOf(true) }
        var contextSidebarPopoverOpen by rememberSaveable(environmentId, state.selectedThreadId) { mutableStateOf(false) }
        var settingsSectionRequest by remember { mutableStateOf<Pair<Int, SettingsSection>?>(null) }
        val openPeerLinksSettings: () -> Unit = remember(handoff) {
            {
                handoff.onCloseSheet()
                settingsSectionRequest = ((settingsSectionRequest?.first ?: 0) + 1) to SettingsSection.PeerLinks
                latestNavigate(ShellDestination.Settings)
            }
        }
        val effectiveSettingsActions = remember(settingsActions, agentNotificationsOnlyWhenNeeded, savedEnvironments) {
            val withEnvs = if (settingsActions.savedEnvironments.isNotEmpty()) settingsActions else settingsActions.copy(savedEnvironments = savedEnvironments)
            if (withEnvs.onAgentNotificationsOnlyWhenNeededChange != null) withEnvs
            else withEnvs.copy(
                agentNotificationsOnlyWhenNeeded = agentNotificationsOnlyWhenNeeded,
                onAgentNotificationsOnlyWhenNeededChange = { latestOnAgentNotificationsOnlyWhenNeededChange(it) },
            )
        }
        val pullRequestsOpenable = pullRequestList != null && connected && state.connection == ConnectionStatus.Connected && state.pullRequestsSupported
        val shell = remember(
            connected,
            portsAvailable,
            issuesAvailable,
            pullRequestsOpenable,
            keepConnected,
            agentNotifications,
            agentNotificationsOnlyWhenNeeded,
            limitOrder,
            hasLimitOrderChange,
            hasUpdateThreadGroup,
            isDesktop,
        ) {
            ShellActions(
                onMachines = { latestNavigate(ShellDestination.Machines); showThread = false },
                onConnectMachine = { adding = true },
                onInbox = { latestNavigate(ShellDestination.Inbox) },
                inboxNeedsYou = 0,
                onScreens = if (connected) ({ latestNavigate(ShellDestination.Screens) }) else null,
                onDevServers = if (portsAvailable) ({ latestNavigate(ShellDestination.Servers) }) else null,
                // Offline the screen shows cached limits; only a connection that can read usage fetches (the effect above covers a later connect).
                onIssues = if (issuesAvailable) ({ issueDetailOpen = false; latestNavigate(ShellDestination.Issues) }) else null,
                onPullRequests = if (pullRequestsOpenable) ({ showPullRequestList = true }) else null,
                onUsage = if (connected) ({ usageTab = 0; latestNavigate(ShellDestination.Usage); if (latestCanReadUsage) latestOnOpenUsage() }) else null,
                onSettings = { latestNavigate(ShellDestination.Settings) },
                onDisconnect = if (connected) ({ latestOnDisconnect(); latestNavigate(ShellDestination.Machines); showThread = false }) else null,
                keepConnected = keepConnected,
                onKeepConnectedChange = if (isDesktop) null else ({ latestOnKeepConnectedChange(it) }),
                agentNotifications = agentNotifications,
                onAgentNotificationsChange = if (isDesktop) null else ({ latestOnAgentNotificationsChange(it) }),
                agentNotificationsOnlyWhenNeeded = agentNotificationsOnlyWhenNeeded,
                onAgentNotificationsOnlyWhenNeededChange = if (isDesktop) null else ({ latestOnAgentNotificationsOnlyWhenNeededChange(it) }),
                onDockBrowserBesideThread = if (portsAvailable) ({ latestDockBrowserBesideThread() }) else null,
                limitOrder = limitOrder,
                onLimitOrderChange = if (hasLimitOrderChange) ({ latestOnLimitOrderChange?.invoke(it) }) else null,
                onUpdateThreadGroup = if (hasUpdateThreadGroup) ({ id, name, icon -> latestOnUpdateThreadGroup?.invoke(id, name, icon) }) else null,
                onSwipeActions = { swipeSettings = true },
                isDesktop = isDesktop,
            )
        }
        val needsYouThreads = remember(state.threads) { needsYouThreads(state.threads) }
        val needsYou = needsYouThreads.size
        // The conversation counts as open only while it is on screen; the list, machines, usage and screens hide it.
        var wideLayout by remember { mutableStateOf(false) }
        // Set by the layout below: a tab mapped onto a destination, or a browser page, covers the conversation; a page docked in Preview does not.
        var conversationCovered by remember { mutableStateOf<Boolean?>(null) }
        val openThreadId = state.selectedThreadId.takeIf {
            draft == null && it != null && (wideLayout || showThread) && connected &&
                !(conversationCovered ?: (destination != ShellDestination.Threads || portBrowser != null))
        }
        // Visit tracking follows what is on screen, not merely which thread is selected.
        LaunchedEffect(openThreadId != null) { onThreadShown(openThreadId != null) }
        DisposableEffect(Unit) { onDispose { onThreadShown(false) } }
        // Per-environment MRU visit stack (plain holder, only read on Ctrl+Tab) and recent-thread switcher state (T3 Code #36480).
        val recentVisitsRef = remember(environmentId) { arrayOf(emptyList<String>()) }
        var recentSwitcher by remember(environmentId) { mutableStateOf<RecentSwitcherOpen?>(null) }
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        val openThreadEligibleId = remember(state.threads, openThreadId) {
            val id = openThreadId ?: return@remember null
            val thread = state.threads.firstOrNull { it.id == id } ?: return@remember null
            if (!thread.archived && thread.archivedAt == null && thread.deletedAt == null &&
                thread.relationshipToParent != "subagent" && !thread.sideChat && !thread.workflowStep
            ) id else null
        }
        LaunchedEffect(environmentId, openThreadEligibleId) {
            val id = openThreadEligibleId ?: return@LaunchedEffect
            recentVisitsRef[0] = recordRecentThreadVisit(recentVisitsRef[0], id)
        }
        LaunchedEffect(recentSwitcher) {
            val cur = recentSwitcher ?: return@LaunchedEffect
            if (!cur.shown) {
                delay(RECENT_SWITCHER_SHOW_DELAY_MS)
                recentSwitcher = recentSwitcher?.let { updateRecentSwitcher(it, RecentSwitcherEvent.Show).state }
            }
        }
        LaunchedEffect(windowFocused) {
            if (!windowFocused && recentSwitcher != null) recentSwitcher = null
        }
        LaunchedEffect(state.connection) {
            if (state.connection != ConnectionStatus.Connected && recentSwitcher != null) recentSwitcher = null
        }
        val switchRecentThread: (String) -> Unit = { targetId ->
            cancelDraft()
            if (destination != ShellDestination.Threads) navigate(ShellDestination.Threads)
            if (portBrowser != null) onClosePortBrowser()
            select(targetId)
        }
        HtmlPreviewThemeEffect(onHtmlPreviewTheme)
        val otherNeedsYou = remember(state.connection, needsYouThreads, openThreadId) {
            if (state.connection == ConnectionStatus.Connected) needsYouThreads.count { it.id != openThreadId } else 0
        }
        // A thread that enters Needs you while another screen is open surfaces as a snackbar. Detection only queues the
        // message; one long-lived collector shows them in turn so a state update never dismisses a snackbar on screen.
        val attention = remember { Channel<AttentionMessage>(Channel.UNLIMITED) }
        var attentionTrack by remember { mutableStateOf(AttentionTrack()) }
        // Fresh is the live shell (shared with the notification driver), not canRead, which also waits for the open conversation's detail.
        val shellFresh = shellFresh(state)
        LaunchedEffect(state.threads, state.environment?.id, state.connection, shellFresh, openThreadId) {
            val step = attentionStep(attentionTrack, state.environment?.id, state.connection == ConnectionStatus.Connected, shellFresh, state.threads, openThreadId)
            attentionTrack = step.track
            attentionMessage(step.announce)?.let { attention.trySend(it) }
        }
        val openAttention by rememberUpdatedState<(String?) -> Unit> { id ->
            navigate(ShellDestination.Threads); onClosePortBrowser()
            if (id != null && state.threads.any { it.id == id }) select(id) else { cancelDraft(); showThread = false }
        }
        // A tap on an agent notification: the view model switched machines and selected the thread (checked against the machine it
        // names); this only brings that thread on screen, once. A request of another machine or thread than the current one is just consumed.
        val latestState by rememberUpdatedState(state)
        OpenedThreadEffect(
            openedThread = openedThread,
            latestState = { latestState },
            onReady = { navigate(ShellDestination.Threads); onClosePortBrowser(); showThread = true },
            onConsumed = onOpenedThreadShown,
        )
        val attentionRelevant by rememberUpdatedState<(AttentionMessage) -> Boolean> {
            state.connection == ConnectionStatus.Connected && attentionStillRelevant(it, needsYouThreads, openThreadId)
        }
        // Messages belong to one environment: switching or losing it drops what is queued and dismisses what is showing.
        val openActionLabel by rememberUpdatedState(tr("Open", "打开"))
        LaunchedEffect(attention, state.environment?.id) {
            while (attention.tryReceive().isSuccess) { /* drop messages queued for the previous environment */ }
            for (message in attention) {
                if (!attentionRelevant(message)) continue
                // Only this message's presentation is cancelled when it stops being relevant, queued or showing; the Undo snackbar is its own coroutine.
                coroutineScope {
                    val shown = async { snackbar.showSnackbar(message.text, openActionLabel, duration = SnackbarDuration.Short) }
                    val guard = launch { snapshotFlow { attentionRelevant(message) }.first { !it }; shown.cancel() }
                    shown.join(); guard.cancel()
                    if (!shown.isCancelled && shown.getCompleted() == SnackbarResult.ActionPerformed) openAttention(message.threadId)
                }
            }
        }
        // The dev-servers and screen-sessions surfaces exist once each: the destination or the side panel calls the same composition,
        // so moving between them (dock, undock, rotate, fold) never rebuilds the browser's WebView or reconnects a screen stream.
        // Beside the rail or in the docked panel these screens have no leave arrow: the rail, the panel's close button and the shell's Back leave them.
        var besideChrome by remember { mutableStateOf(false) }
        // "Dock beside thread" is offered where the panel docks, a conversation is open and the page is not in the panel already.
        var canDockBrowser by remember { mutableStateOf(false) }
        // Inside the docked panel these surfaces hand their one header action (Forward a port, Refresh) to the panel's tab bar.
        val panelHost = remember { SidePanelHost() }
        var inPanel by remember { mutableStateOf(false) }
        val devServersSurface = rememberMovableSurface { m ->
            DevServersPane(portsUi, portsActions, portBrowser, onClosePortBrowser, { portBrowser?.let { onOpenPortExternal(it.remotePort) } }, hosted = besideChrome, modifier = m,
                browserActions = if (canDockBrowser) ({ TfIconButton(TfIcons.PanelRight, tr("Dock beside thread", "停靠在对话旁"), dockBrowserBesideThread, tint = Tf.colors.text, iconSize = 22.dp) }) else null,
                panel = if (inPanel) panelHost else null)
        }
        val screensSurface = rememberMovableSurface { m ->
            ScreenSessionsScreen(state, screenViewer, screenFullscreen, { screenFullscreen = it }, onRefreshScreens, onOpenScreen,
                { screenFullscreen = false; onCloseScreen() },
                if (besideChrome) null else ({ if (sidePanelTabName != null) closePanel() else { screenFullscreen = false; navigate(ShellDestination.Threads); onCloseScreen() } }),
                m, isAccessCurrent = isScreenAccessCurrent, panel = if (inPanel) panelHost else null)
        }
        val toggleFocus = remember { FocusRequester() }
        val showListFocus = remember { FocusRequester() }
        val panelTabsFocus = remember { FocusRequester() }
        // Opening the panel moves focus to its tab row, closing returns it to the header toggle (after the frame that composes it).
        var focusRequest by remember { mutableStateOf<FocusRequester?>(null) }
        LaunchedEffect(focusRequest) {
            val target = focusRequest ?: return@LaunchedEffect
            // The target may not be attached yet (or at all, like a toggle the header leaves out): keep the request for a few frames, never throw.
            var attempts = 0
            do {
                withFrameNanos { }
                val focused = runCatching { target.requestFocus() }.getOrDefault(false)
            } while (!focused && ++attempts < 3)
            focusRequest = null
        }
        val c = Tf.colors
        // The host wraps the snackbar unscaled; its bounds count only while a message is current, so floating actions start back down as it fades.
        // Keep raw layout bounds in a non-State holder so IME animations never trigger snapshot writes or recompositions while no snackbar is showing.
        val snackbarRawBounds = remember { SnackbarBoundsHolder() }
        val snackbarBounds = remember { mutableStateOf<Rect?>(null) }
        LaunchedEffect(snackbar) {
            snapshotFlow { snackbar.currentSnackbarData != null }.collect { showing ->
                snackbarBounds.value = if (showing) snackbarRawBounds.raw else null
            }
        }
        CompositionLocalProvider(
            LocalSnackbarBounds provides snackbarBounds,
            LocalShortcutRegistry provides shortcutHost.registry,
            LocalConversationCommandTriggers provides conversationTriggers,
        ) {
        // The snackbar host is drawn inside the window box below, last, so it can follow a hinge.
        Box(Modifier.fillMaxSize()) {
        AppBackgroundBackdrop(appearance = appearance, modifier = Modifier.fillMaxSize())
        Scaffold(containerColor = c.screenBg, contentColor = c.text, contentWindowInsets = WindowInsets(0)) { padding ->
            val latestAppearance by rememberUpdatedState(appearance)
            val latestOnUpdateAppearance by rememberUpdatedState(effectiveSettingsActions.onUpdateAppearance)
            val handleRootKeyEvent: (KeyEvent) -> Boolean = remember(shortcutHost) {
                { event -> shortcutHost.dispatch(event) }
            }
            val rawDesktopChrome = LocalDesktopWindowChrome.current
            val useDesktopSingleSidebar = rawDesktopChrome != null && rawDesktopChrome.unifiedSingleSidebar
            // Lightweight navigation history stack for Desktop back/forward chrome buttons.
            val desktopNavHistory = remember(environmentId) { mutableStateListOf<DesktopNavHistoryEntry>() }
            var desktopNavHistoryIndex by remember(environmentId) { mutableIntStateOf(-1) }
            var applyingDesktopHistory by remember(environmentId) { mutableStateOf(false) }
            LaunchedEffect(useDesktopSingleSidebar, connected, destination, state.selectedThreadId, draft != null) {
                if (!useDesktopSingleSidebar || !connected || draft != null) return@LaunchedEffect
                val entry = DesktopNavHistoryEntry(
                    destination = destination,
                    threadId = if (destination == ShellDestination.Threads) state.selectedThreadId else null,
                )
                if (applyingDesktopHistory) {
                    applyingDesktopHistory = false
                    return@LaunchedEffect
                }
                val current = desktopNavHistory.getOrNull(desktopNavHistoryIndex)
                if (current == entry) return@LaunchedEffect
                while (desktopNavHistory.size > desktopNavHistoryIndex + 1) {
                    desktopNavHistory.removeAt(desktopNavHistory.lastIndex)
                }
                desktopNavHistory.add(entry)
                if (desktopNavHistory.size > MAX_DESKTOP_NAV_HISTORY) {
                    desktopNavHistory.removeAt(0)
                }
                desktopNavHistoryIndex = desktopNavHistory.lastIndex
            }
            val applyDesktopHistoryEntry: (DesktopNavHistoryEntry) -> Unit = { entry ->
                applyingDesktopHistory = true
                if (entry.destination != destination) {
                    navigate(entry.destination)
                }
                if (entry.destination == ShellDestination.Threads) {
                    onClosePortBrowser()
                    val tid = entry.threadId
                    if (tid != null && tid != state.selectedThreadId) {
                        select(tid)
                    } else if (tid == null) {
                        cancelDraft()
                        showThread = false
                    }
                }
            }
            val desktopCanGoBack = desktopNavHistoryIndex > 0
            val desktopCanGoForward = desktopNavHistoryIndex in 0 until (desktopNavHistory.size - 1)
            val desktopGoBack: () -> Unit = {
                if (desktopNavHistoryIndex > 0) {
                    desktopNavHistoryIndex -= 1
                    applyDesktopHistoryEntry(desktopNavHistory[desktopNavHistoryIndex])
                }
            }
            val desktopGoForward: () -> Unit = {
                if (desktopNavHistoryIndex in 0 until (desktopNavHistory.size - 1)) {
                    desktopNavHistoryIndex += 1
                    applyDesktopHistoryEntry(desktopNavHistory[desktopNavHistoryIndex])
                }
            }
            val enrichedDesktopChrome = remember(
                rawDesktopChrome,
                desktopCanGoBack,
                desktopCanGoForward,
                desktopGoBack,
                desktopGoForward,
            ) {
                rawDesktopChrome?.copy(
                    canGoBack = desktopCanGoBack,
                    canGoForward = desktopCanGoForward,
                    onGoBack = desktopGoBack,
                    onGoForward = desktopGoForward,
                )
            }
            // The window decides how many panes exist; every screen sizes itself from the container it is given.
            CompositionLocalProvider(LocalDesktopWindowChrome provides enrichedDesktopChrome) {
            BoxWithConstraints(Modifier.padding(padding).fillMaxSize().onPreviewKeyEvent(handleRootKeyEvent)
                .onFocusChanged { rootHasFocus = it.hasFocus }.focusRequester(rootFocus).focusTarget()) {
                // Without a machine there is no rail, so a split window's start region begins at the window edge (the hinge itself does not move).
                // The target is attached once this subcomposition lays out; a field, Tab or a tap that took focus first keeps it.
                LaunchedEffect(Unit) { withFrameNanos { }; if (!rootHasFocus) rootFocus.requestFocus() }
                val rawPolicy = shellPolicy(WindowSpec(maxWidth.value, maxHeight.value, zoomedFold()))
                    .let { if (!connected && it.splitFold != null) it.copy(rail = false) else it }
                val policy = if (useDesktopSingleSidebar && rawPolicy.twoPane && rawPolicy.splitFold == null) {
                    rawPolicy.copy(rail = false, listCollapsible = true)
                } else {
                    rawPolicy
                }
                val twoPane = policy.twoPane
                val hasDesktopSidebarNav = useDesktopSingleSidebar && connected && twoPane && policy.splitFold == null
                SideEffect { wideLayout = twoPane }
                val listState = rememberShellListState(policy, environmentId, start.listCollapsed)
                // The Issues destination's own list width, never collapsed (the thread list's collapsed flag belongs to Threads).
                val issuesPaneState = rememberTwoPaneState(policy.defaultListWidth.dp, false)
                // Side panel tabs: Preview with dev servers, Screens with the rail's Screens entry (disabled with it), Agents with a roster.
                val hasModels = state.models.isNotEmpty()
                val entries = remember(connected, state.connection, state.busy, state.canLaunchThreads, hasModels, shell) {
                    navEntries(state, shell)
                }
                val hasCheckpointsNow = state.checkpoints.isNotEmpty()
                val hasPullRequestsNow = state.threadPullRequests.isNotEmpty()
                val hasRoster = roster != null
                val hasInspectorThread = activeInspectorThreadId != null
                val hasIssuePanel = panelIssueOpen && issuesAvailable && issues.detail.ref != null
                val panelTabs = remember(portsAvailable, entries.screens, hasRoster, hasCheckpointsNow, hasPullRequestsNow, hasInspectorThread, hasIssuePanel) {
                    sidePanelTabs(portsAvailable, entries.screens, hasRoster, changes = hasCheckpointsNow, pullRequest = hasPullRequestsNow, thread = hasInspectorThread,
                        issue = hasIssuePanel)
                }
                val panelDisabled = remember(entries.screensEnabled) {
                    if (entries.screensEnabled) emptySet() else setOf(SidePanelTab.Screens)
                }
                val panelTab = resolveSidePanelTab(savedPanelTab, panelTabs, panelDisabled)
                // A saved tab that went away (roster gone, servers unsupported) is replaced by what is shown, so the toggle and Back agree with the screen.
                LaunchedEffect(panelTab, savedPanelTab, connected) { if (connected && panelTab != savedPanelTab) sidePanelTabName = panelTab?.name }
                val panelMode = effectiveSidePanelMode(policy)
                val canDock = panelMode != SidePanelMode.FullScreen
                val presentation = sidePanelPresentation(destination, panelTab, panelMode, screenFullscreen)
                val hasConversation = draft != null || state.selectedThreadId != null
                val latestHasConversation by rememberUpdatedState(hasConversation)
                var prevTwoPane by remember { mutableStateOf(twoPane) }
                LaunchedEffect(twoPane) {
                    if (prevTwoPane && !twoPane && latestHasConversation) {
                        showThread = true
                    }
                    prevTwoPane = twoPane
                }
                LaunchedEffect(canDock, sidePanelTabName) {
                    if (!canDock && sidePanelTabName == SidePanelTab.Thread.name) {
                        dropInspector()
                    }
                }
                val docked = canDock && presentation.docked && hasConversation && connected
                // Without a thread the detail is the empty state: no header, no toggle, so an open docked panel closes.
                LaunchedEffect(presentation.docked && canDock && connected && !hasConversation) { if (presentation.docked && canDock && connected && !hasConversation) closePanel() }
                @Suppress("NAME_SHADOWING") val destination = presentation.destination
                @Suppress("NAME_SHADOWING") val showScreens = destination == ShellDestination.Screens
                @Suppress("NAME_SHADOWING") val showPorts = destination == ShellDestination.Servers
                val showIssues = destination == ShellDestination.Issues && issuesAvailable
                // A docked panel hosts the browser itself (Preview); otherwise an open page takes the window as it does today.
                val browserHosted = portBrowser != null && !docked
                SideEffect { conversationCovered = destination != ShellDestination.Threads || browserHosted || presentation.changesRoute }
                val split = policy.splitFold != null
                val machines = !connected || choosingEnvironment
                // Destinations that are not the thread list and conversation; the full-window screen viewer stays full-window even beside a hinge.
                val secondaryHosted = isSecondaryHosted(showInbox, showUsage, machines, browserHosted, showPorts, portsAvailable, showScreens, showIssues) || destination == ShellDestination.Settings
                // On a hinged window the collapsed flag is the conversation's full screen; other destinations keep the list's region beside them.
                val effectiveListCollapsed = listState.collapsed && !(split && secondaryHosted)
                val panesState = remember(policy, listState, effectiveListCollapsed, docked) {
                    derivedStateOf {
                        resolvePanes(policy, listState.startWidth.value, effectiveListCollapsed, sidePanelOpen = docked)
                    }
                }
                val listHidden by remember(twoPane, panesState) {
                    derivedStateOf { twoPane && panesState.value.list == 0f }
                }
                val nav = if (hasDesktopSidebarNav) NavChrome.Header else navChrome(policy.rail, twoPane, policy.compactHeight, connected)
                LaunchedEffect(nav) {
                    if (nav != NavChrome.Drawer && drawerState.isOpen) {
                        drawerState.snapTo(DrawerValue.Closed)
                    }
                }
                val besideRail = nav == NavChrome.Rail
                SideEffect { besideChrome = besideRail || docked; inPanel = docked; canDockBrowser = canDock && !docked && hasConversation && connected }
                val closePanelToToggle: () -> Unit = { closePanel(); focusRequest = toggleFocus }
                val openPanelTab: (SidePanelTab) -> Unit = { openPanel(it); focusRequest = panelTabsFocus }
                // The inspector: the Thread tab of a docked panel, with its side thread streamed only while that tab is in front and the shell is
                // fresh. Folding to a window without a docked panel closes the stream but keeps the target, so docking again reopens it.
                val inspectorKind = activeInspectorThreadId?.let { id -> state.threads.firstOrNull { it.id == id }?.sideThreadKind() ?: state.inspector?.takeIf { it.threadId == id }?.kind } ?: SideThreadKind.Subagent
                val inspectorShown = docked && panelTab == SidePanelTab.Thread && activeInspectorThreadId != null
                // A stale shell only pauses the stream (the session keeps the last rows, marked not ready); hiding the tab closes it.
                val inspectorFresh = shellFresh(state)
                LaunchedEffect(inspectorShown, activeInspectorThreadId, inspectorFresh) {
                    val id = activeInspectorThreadId
                    if (!inspectorShown || id == null) onCloseInspector() else if (inspectorFresh) onOpenInspector(id)
                }
                // Leaves the inspector for the tab it was opened from (when that tab still exists) or closes the panel.
                val leaveInspector: () -> Unit = {
                    val from = inspectorFrom?.let { name -> panelTabs.firstOrNull { it.name == name } }?.takeIf { it != SidePanelTab.Thread && it !in panelDisabled }
                    onCloseInspector()
                    inspectorThreadId = null; inspectorFrom = null
                    if (from != null) { openPanel(from); focusRequest = panelTabsFocus } else closePanelToToggle()
                }
                // Maximize: the side thread becomes the selected one and the panel closes with it.
                val maximizeInspector: (String) -> Unit = { id ->
                    state.selectedThreadId?.let { currentId -> if (currentId != id) pushedChildPair = currentId to id }
                    onCloseInspector(); closePanel(); focusRequest = toggleFocus; select(id)
                }
                // A subagent or side chat of the selected thread opens in the Thread tab of a dockable window; anywhere else it opens as the thread.
                val openSideThread: (String) -> Unit = { id ->
                    val isSideThread = isChildSideThreadOfSelected(state, id)
                    val preferPanel = appearance.sideThreadOpenMode != SideThreadOpenMode.Main
                    if (preferPanel && canDock && connected && hasConversation && draft == null && isSideThread) {
                        showAgents = false
                        inspectorFrom = if (docked) panelTab?.takeIf { it != SidePanelTab.Thread }?.name ?: inspectorFrom else null
                        inspectorThreadId = id; inspectorParent = state.selectedThreadId
                        openPanel(SidePanelTab.Thread); focusRequest = panelTabsFocus
                    } else openAgent(id)
                }
                // An opened issue: pushed on a phone, always shown beside the list in two panes (where the controller's issue is the selection).
                val issuesTwoPane = showIssues && twoPane && !split
                // The docked Issue tab's issue survives the window narrowing: the tab then maps onto the Issues destination and shows its detail.
                val issueFromPanel = panelTab == SidePanelTab.Issue && presentation.destination == ShellDestination.Issues
                val issueOpen = (issueDetailOpen || issuesTwoPane || issueFromPanel) && issues.detail.ref != null && issues.detail.environmentId == environmentId
                val animationsOff = rememberAnimationsOff()
                val fullscreenViewer = isFullscreenScreenViewer(showScreens, screenFullscreen, showInbox, showUsage, machines, browserHosted, showPorts, portsAvailable)
                val secondaryRoute = resolveSecondaryRoute(
                    showUsage = showUsage,
                    machines = machines,
                    showDevServers = browserHosted || (showPorts && portsAvailable),
                    showIssues = showIssues,
                    showScreens = showScreens,
                    showSettings = destination == ShellDestination.Settings,
                    showInbox = showInbox,
                )
                val shellRoute = resolveShellRoute(
                    issuesTwoPane = issuesTwoPane,
                    secondaryRoute = secondaryRoute,
                    split = split,
                    fullscreenViewer = fullscreenViewer,
                    changesRoute = presentation.changesRoute && panelTab == SidePanelTab.Changes,
                    twoPane = twoPane,
                    showConversation = showThread && (state.selectedThreadId != null || draft != null),
                )
                val back = shellBack(destination, connected, browserHosted, twoPane, showThread, backParent != null, panelDocked = docked, besideRail = besideRail, inspectorOpen = inspectorShown,
                    issueDetailOpen = showIssues && issueOpen && !issuesTwoPane, listHidden = listHidden)
                PlatformBackHandler(back != null) {
                    when (back) {
                        ShellBack.ToThreads -> navigate(ShellDestination.Threads)
                        ShellBack.CloseInspector -> leaveInspector()
                        ShellBack.ClosePanel -> closePanelToToggle()
                        ShellBack.ToParent -> backParent?.let { select(it.id) }
                        ShellBack.ToList -> { cancelDraft(); openingThreadId = null; showThread = false }
                        ShellBack.ShowList -> {
                            // On a hinge a collapsed flag is full screen behind the panel: one press brings the list back, not full screen.
                            if (docked && (panelMode == SidePanelMode.ReplacesList || !listState.collapsed)) { closePanelToToggle(); if (split) listState.collapsed = false } else listState.collapsed = false
                        }
                        ShellBack.ToIssueList -> { issueDetailOpen = false; if (issueFromPanel) closePanel() }
                        null -> Unit
                    }
                }
                // The full-screen Changes route (narrow windows) is left by Back before anything else; registered later, so it wins.
                PlatformBackHandler(presentation.changesRoute && connected) { closePanel() }
                val latestOnConnect by rememberUpdatedState(onConnect)
                val onNavThreads = remember { { latestNavigate(ShellDestination.Threads); latestOnClosePortBrowser() } }
                val onNavNewThread = remember { { creatingProject = null; creating = true } }
                val onNavShortcuts = remember { { shortcutsOpen = true } }
                val onNavSelectMachine = remember {
                    { env: SavedEnvironment ->
                        latestNavigate(ShellDestination.Threads)
                        showThread = false
                        latestOnConnect(env)
                    }
                }
                val pinnedSavedEnvironments = remember(savedEnvironments) { savedEnvironments.pinnedFirst() }
                val navModel = ShellNavModel(state, pinnedSavedEnvironments, machineProbes, shell, destination, browserHosted, needsYou,
                    onThreads = onNavThreads,
                    onNewThread = onNavNewThread,
                    onShortcuts = onNavShortcuts,
                    onSelectMachine = onNavSelectMachine)
                // "Show thread list": a list the panel replaced comes back by closing the panel; a collapsed one by expanding it.
                val showList: () -> Unit = {
                    // On a hinge a collapsed flag is full screen behind the panel: one press brings the list back, not full screen.
                    if (docked && (panelMode == SidePanelMode.ReplacesList || !listState.collapsed)) { closePanelToToggle(); if (split) listState.collapsed = false } else listState.collapsed = false
                }
                // Compact height with the keyboard open: the pane holding focus takes the full width, only while the keyboard is up.
                // Gate IME inset reads behind twoPane && !split && compactHeight and derivedStateOf so portrait phones and
                // tall tablets suffer 0 root-tree recompositions during every 250ms keyboard animation frame.
                var paneFocus by remember { mutableStateOf(PaneFocus.None) }
                val density = LocalDensity.current
                val panelReplacesList = docked && panelMode == SidePanelMode.ReplacesList
                val needsImeTransient = twoPane && !split && policy.compactHeight && !panelReplacesList
                val imeHeightOverride = LocalImeHeightOverride.current
                val imeInsets = if (needsImeTransient && imeHeightOverride == null) WindowInsets.ime else null
                val windowHeightDp = maxHeight.value
                val transient by remember(
                    twoPane,
                    split,
                    policy.compactHeight,
                    panelReplacesList,
                    needsImeTransient,
                    imeHeightOverride,
                    imeInsets,
                    density,
                    windowHeightDp,
                ) {
                    derivedStateOf {
                        if (!needsImeTransient) {
                            transientList(
                                twoPane = twoPane,
                                split = split,
                                compactHeight = policy.compactHeight,
                                imeVisible = false,
                                roomAboveImeDp = windowHeightDp,
                                focus = PaneFocus.None,
                                panelReplacesList = panelReplacesList,
                            )
                        } else {
                            val imeDp = imeHeightOverride ?: ((imeInsets?.getBottom(density) ?: 0) / density.density)
                            transientList(
                                twoPane = twoPane,
                                split = split,
                                compactHeight = policy.compactHeight,
                                imeVisible = imeDp > 0f,
                                roomAboveImeDp = windowHeightDp - imeDp,
                                focus = paneFocus,
                                panelReplacesList = false,
                            )
                        }
                    }
                }
                // Header budget (spec 3.2): which chips stay beside the title, from the conversation pane's own width.
                val threadPorts = remember(threadServers) { chipPorts(threadServers) }
                val dockable = canDock && panelTabs.isNotEmpty()
                // "Full screen": the list shows beside an open thread or draft and may be hidden (on a hinged window the conversation then spans
                // the hinge). Not while the keyboard layouts override the list, nor where a side panel already replaced it (the list is hidden).
                // Never with the header chrome (compact height): the list header is then the only navigation, so the list must stay.
                val canFullScreen = twoPane && !secondaryHosted && destination == ShellDestination.Threads && hasConversation && connected &&
                    !listHidden && transient == TransientList.None && (policy.listCollapsible || split) && (nav != NavChrome.Header || hasDesktopSidebarNav)
                val goFullScreen: () -> Unit = { listState.collapsed = true; focusRequest = showListFocus }
                // A hinge in full screen without a thread would centre the empty state across the hinge: the list comes back instead.
                val emptyFullScreen = connected && split && !secondaryHosted && !hasConversation && listState.collapsed
                LaunchedEffect(emptyFullScreen) { if (emptyFullScreen) listState.collapsed = false }
                val windowWidthDp = maxWidth.value
                val fontScale = density.fontScale
                val hasPill = pill != null
                val hasThreadPorts = portsAvailable && threadPorts.isNotEmpty()
                val hasIssues = issueLinks.isNotEmpty()
                val budget by remember(
                    windowWidthDp,
                    panesState,
                    fontScale,
                    hasPill,
                    hasThreadPorts,
                    dockable,
                    docked,
                    hasIssues,
                    canFullScreen,
                ) {
                    derivedStateOf {
                        headerBudget(
                            windowWidthDp,
                            panesState.value.conversation,
                            fontScale,
                            hasPill,
                            hasThreadPorts,
                            dockable,
                            panelOpen = docked,
                            issues = hasIssues,
                            fullScreen = canFullScreen,
                        )
                    }
                }
                val openAgents: () -> Unit = if (canDock) ({ openPanelTab(SidePanelTab.Agents) }) else ({ showAgents = true })
                val openServers: () -> Unit = if (canDock) ({ openPanelTab(SidePanelTab.Preview) }) else ({ navigate(ShellDestination.Servers) })
                val openScreens: () -> Unit = if (canDock) ({ openPanelTab(SidePanelTab.Screens) }) else ({ navigate(ShellDestination.Screens) })
                // Changes: docked beside the conversation where a panel fits, otherwise a full-screen route. A run opens its own turn when it has a checkpoint.
                val openChanges: (String?) -> Unit = { runId ->
                    changesTurn = runId?.let { id -> latestState.runs.firstOrNull { it.id == id }?.ordinal }
                    changesFocus = null
                    if (canDock) openPanelTab(SidePanelTab.Changes) else openPanel(SidePanelTab.Changes)
                }
                val openFileDiff: (TurnFile) -> Unit = { turnFile ->
                    changesTurn = turnFile.turnCount
                    changesFocus = ChangesFocus(turnFile.turnCount, turnFile.path, ++focusRequestId)
                    if (canDock) openPanelTab(SidePanelTab.Changes) else openPanel(SidePanelTab.Changes)
                }
                val latestOpenFileDiff by rememberUpdatedState(openFileDiff)
                val selectedWorkspaceCwd = selectedThread?.takeIf { draft == null }?.let {
                    com.tajchert.trefoil.ui.files.threadWorkspaceCwd(state, it)
                }
                val openWorkspaceFile: ((String) -> Unit)? = if (workspaceFiles != null && state.canReadFiles && selectedWorkspaceCwd != null) {
                    { path -> pendingLinkedFile = path; showFiles = true }
                } else {
                    null
                }
                val fileLinks = rememberFileLinks(
                    cwd = selectedWorkspaceCwd,
                    checkpoints = state.checkpoints,
                    openDiff = { turnFile -> latestOpenFileDiff(turnFile) },
                    openViewer = openWorkspaceFile,
                )
                val latestOpenChanges by rememberUpdatedState(openChanges)
                val hasCheckpoints = state.checkpoints.isNotEmpty()
                // The pull request: docked as the PR tab where a panel fits, otherwise a sheet. The header chip is the way in.
                val hasPullRequests = state.threadPullRequests.isNotEmpty()
                val openPullRequest: () -> Unit = { if (canDock) openPanelTab(SidePanelTab.PullRequest) else openPanel(SidePanelTab.PullRequest) }
                // Phone narrow screens (< 600dp) already host artifacts, search and the overflow menu in the header;
                // demote extra chips (PR / servers / issues) into the top of the thread menu so `⋮` is never clipped.
                val compactPhoneHeader = windowWidthDp < 600f
                val prChipInHeader by remember(hasPullRequests, compactPhoneHeader, panesState) {
                    derivedStateOf {
                        hasPullRequests && !compactPhoneHeader && panesState.value.conversation >= HeaderChipsBelow
                    }
                }
                val changesEntry = remember(hasCheckpoints) { if (hasCheckpoints) ChangesEntry { runId -> latestOpenChanges(runId) } else null }
                val changesSurface: @Composable (Modifier, (() -> Unit)?) -> Unit = { modifier, onClose ->
                    ChangesScreen(state, changes, changesTurn, { changesTurn = it; changesFocus = null }, onClose, modifier, focus = changesFocus)
                }
                val toggleOpen: () -> Unit = { if (docked) closePanelToToggle() else sidePanelOpenTarget(SidePanelTab.entries.firstOrNull { it.name == lastPanelTabName }, panelTabs, panelDisabled)?.let(openPanelTab) }
                val isWatchUi = LocalWatchEnv.current.isWatchHardware
                val phoneContextDrawerState = rememberThreadContextDrawerState()
                val phoneContextDrawerEnabled = !twoPane &&
                    !isWatchUi &&
                    hasConversation &&
                    draft == null
                val canShowContextSidebar = twoPane &&
                    !policy.compactHeight &&
                    policy.splitFold == null &&
                    connected &&
                    hasConversation &&
                    draft == null &&
                    windowWidthDp >= ThreadContextSidebarMinWindowWidth
                val canShowContextPopover = twoPane &&
                    connected &&
                    hasConversation &&
                    draft == null &&
                    !(canShowContextSidebar && !docked)
                LaunchedEffect(canShowContextPopover) {
                    if (!canShowContextPopover && contextSidebarPopoverOpen) {
                        contextSidebarPopoverOpen = false
                    }
                }
                val showContextSidebar = shouldShowThreadContextSidebar(
                    windowWidthDp = windowWidthDp,
                    twoPane = twoPane,
                    compactHeight = policy.compactHeight,
                    splitFold = policy.splitFold != null,
                    connected = connected,
                    hasConversation = hasConversation && draft == null,
                    heavySidePanelDocked = docked,
                    userEnabled = contextSidebarOpen,
                )
                val trackFocus: (PaneFocus) -> Modifier = { pane ->
                    Modifier.onFocusChanged { if (it.hasFocus) paneFocus = pane else if (paneFocus == pane) paneFocus = PaneFocus.None }
                }
                val detailTitle = if (draft != null) tr("New thread", "新建对话") else selectedThread?.title
                // Keyboard shortcuts (ui/shell/Shortcuts.kt): each calls the function its button calls, under the button's enabled rule; a shortcut whose
                // target is absent or disabled has no binding and does nothing. Allow and Deny of an approval are deliberately not reachable from here.
                val live = state.connection == ConnectionStatus.Connected
                // The threads are on screen in every layout of this destination: both panes, the conversation alone, or a narrow window's list alone.
                val threadsVisible = destination == ShellDestination.Threads && !secondaryHosted && draft == null && live
                val conversationActions = selectedThreadActionsVisible(twoPane, showThread, draft, state.selectedThreadId) && !secondaryHosted
                val railOrDrawer = nav == NavChrome.Rail || nav == NavChrome.Drawer || hasDesktopSidebarNav
                val showThreadList: Boolean = twoPane && !secondaryHosted && (listHidden || canFullScreen || ((nav != NavChrome.Header || hasDesktopSidebarNav) && policy.listCollapsible))
                val stepThread: (Int) -> Boolean = { step ->
                    val target = if (threadsVisible) adjacentThreadId(listedThreadIds(state.threads), state.selectedThreadId, step) else null
                    if (target != null && target != state.selectedThreadId) { select(target); true } else false
                }
                val canNavigateBack = back != null ||
                    (presentation.changesRoute && connected) ||
                    browserHosted ||
                    (showPorts && portsAvailable && !besideChrome) ||
                    (showScreens && (!besideChrome || screenFullscreen || screenViewer.target != null)) ||
                    (nav == NavChrome.Drawer && drawerState.isOpen) ||
                    phoneContextDrawerState.isOpen ||
                    recentSwitcher != null ||
                    commandPaletteOpen
                val inboxUiForRefresh = if (showInbox) LocalInboxUi.current else null
                // Refresh follows the screen in front and the same enabled rule as its refresh button.
                val refreshMode = when {
                    machines || browserHosted || (showPorts && portsAvailable) -> 0
                    showInbox -> if (inboxUiForRefresh != null && !inboxUiForRefresh.isRefreshing) 1 else 0
                    showUsage -> if (usageOfflineNotice(state.connection, state.canReadUsage) == null) 2 else 0
                    showIssues -> if (live && !issues.list.refreshing && !issues.list.loading) 3 else 0
                    showScreens -> if (!screenFullscreen && live && (state.canRead || state.canWrite) && !state.screens.loading) 4 else 0
                    live && !isRefreshing && (twoPane || !showThread) -> 5
                    else -> 0
                }
                var shortcutMask = 0
                if (navModel.entries.newThreadEnabled) shortcutMask = shortcutMask or (1 shl 0)
                if (live) shortcutMask = shortcutMask or (1 shl 1)
                if (railOrDrawer) {
                    shortcutMask = shortcutMask or (1 shl 2)
                    if (entries.screens && entries.screensEnabled && shell.onScreens != null) shortcutMask = shortcutMask or (1 shl 3)
                    if (entries.servers && entries.serversEnabled && shell.onDevServers != null) shortcutMask = shortcutMask or (1 shl 4)
                    if (entries.usage && shell.onUsage != null) shortcutMask = shortcutMask or (1 shl 5)
                }
                if (showThreadList) shortcutMask = shortcutMask or (1 shl 6)
                if (budget.toggle && hasConversation && live && conversationActions) shortcutMask = shortcutMask or (1 shl 7)
                if (roster != null && live && conversationActions) shortcutMask = shortcutMask or (1 shl 8)
                if (refreshMode != 0) shortcutMask = shortcutMask or (1 shl 9)

                val latestCanNavigateBack = rememberUpdatedState(canNavigateBack)
                val latestBackAction = rememberUpdatedState(backAction)
                val latestNewThreadEnabled = rememberUpdatedState(navModel.entries.newThreadEnabled)
                val latestShortcutStepThread = rememberUpdatedState(stepThread)
                val latestLive = rememberUpdatedState(live)
                val latestNeedsYouThreads = rememberUpdatedState(needsYouThreads)
                val latestOpenThreadId = rememberUpdatedState(openThreadId)
                val latestShell = rememberUpdatedState(shell)
                val latestListHidden = rememberUpdatedState(listHidden)
                val latestShowList = rememberUpdatedState(showList)
                val latestListState = rememberUpdatedState(listState)
                val latestToggleOpen = rememberUpdatedState(toggleOpen)
                val latestShortcutOpenAgents = rememberUpdatedState(openAgents)
                val latestRefreshMode = rememberUpdatedState(refreshMode)
                val latestInboxUiForRefresh = rememberUpdatedState(inboxUiForRefresh)
                val latestOnRefreshUsage = rememberUpdatedState(onRefreshUsage)
                val latestShortcutIssues = rememberUpdatedState(issues)
                val latestOnRefreshScreens = rememberUpdatedState(onRefreshScreens)
                val latestOnRefresh = rememberUpdatedState(onRefresh)
                val latestTransient = rememberUpdatedState(transient)
                val latestSshLogin = rememberUpdatedState(sshLogin)
                val latestSshHostKey = rememberUpdatedState(sshHostKey)
                val latestShowIssueLinks = rememberUpdatedState(showIssueLinks)
                val latestShortcutIssueLinks = rememberUpdatedState(issueLinks)
                val latestPresentation = rememberUpdatedState(presentation)
                val latestHasRoster = rememberUpdatedState(hasRoster)
                val latestHasPullRequests = rememberUpdatedState(hasPullRequests)
                val latestDrawerState = rememberUpdatedState(drawerState)
                val latestNav = rememberUpdatedState(nav)
                val latestRecentSwitcher = rememberUpdatedState(recentSwitcher)
                val latestSetRecentSwitcher = rememberUpdatedState<(RecentSwitcherOpen?) -> Unit> { recentSwitcher = it }
                val latestRecentVisitsRef = rememberUpdatedState(recentVisitsRef)
                val latestSwitchRecentThread = rememberUpdatedState(switchRecentThread)
                val latestProjectAddFlow = rememberUpdatedState(projectAdd.state.flow != null)
                val latestSwipeSettings = rememberUpdatedState(swipeSettings)
                val latestThreadWriteReport = rememberUpdatedState(threadWriteReport)
                val latestShowFiles = rememberUpdatedState(showFiles)
                val latestShowPullRequestList = rememberUpdatedState(showPullRequestList)
                val latestCommandPaletteOpen = rememberUpdatedState(commandPaletteOpen)
                val appUpdateModalOpen = LocalAppUpdateUi.current?.state?.modalMode?.let { it != AppUpdateModalMode.Hidden } == true
                val latestAppUpdateModalOpen = rememberUpdatedState(appUpdateModalOpen)
                val latestDestination = rememberUpdatedState(destination)
                val latestTwoPane = rememberUpdatedState(twoPane)
                val latestShowThread = rememberUpdatedState(showThread)
                val latestPaletteCancelDraft = rememberUpdatedState(cancelDraft)
                val activeConversationForFind = draft == null &&
                    state.selectedThreadId != null &&
                    connected &&
                    !secondaryHosted &&
                    (twoPane || showThread)
                val latestActiveConversationForFind = rememberUpdatedState(activeConversationForFind)

                val stableShortcuts = remember(shortcutHost) {
                    val modalOpenCheck: () -> Boolean = {
                        creating || latestProjectAddFlow.value || adding || sshConnecting || latestSshLogin.value != null || latestSshHostKey.value != null || pairing ||
                            latestCommandPaletteOpen.value || latestAppUpdateModalOpen.value ||
                            shortcutsOpen || latestSwipeSettings.value || latestThreadWriteReport.value != null || showAgents || latestShowFiles.value || latestShowPullRequestList.value ||
                            (latestShowIssueLinks.value && latestShortcutIssueLinks.value.isNotEmpty()) ||
                            (latestPresentation.value.agentsSheet && latestHasRoster.value) ||
                            (latestPresentation.value.prSheet && latestHasPullRequests.value) ||
                            (latestNav.value == NavChrome.Drawer && latestDrawerState.value.isOpen) || latestRecentSwitcher.value?.shown == true
                    }
                    StableShortcutHandlers(
                        commandPalette = { commandPaletteOpen = !commandPaletteOpen; true },
                        showShortcuts = { shortcutsOpen = true; true },
                        openSettings = { latestNavigate(ShellDestination.Settings); true },
                        // Escape is system Back: the same dispatcher, so the same stack. With nothing enabled the activity would finish, so Escape stays unhandled.
                        dismiss = { if (latestCanNavigateBack.value) latestBackAction.value?.let { it(); true } ?: false else false },
                        zoomIn = {
                            val cur = latestAppearance
                            val curZoom = normalizeUiZoom(cur.uiZoom)
                            val next = normalizeUiZoom(curZoom + UI_ZOOM_STEP)
                            if (next != curZoom) latestOnUpdateAppearance(cur.copy(uiZoom = next))
                            true
                        },
                        zoomOut = {
                            val cur = latestAppearance
                            val curZoom = normalizeUiZoom(cur.uiZoom)
                            val next = normalizeUiZoom(curZoom - UI_ZOOM_STEP)
                            if (next != curZoom) latestOnUpdateAppearance(cur.copy(uiZoom = next))
                            true
                        },
                        zoomReset = {
                            val cur = latestAppearance
                            val curZoom = normalizeUiZoom(cur.uiZoom)
                            if (curZoom != 1.0f) latestOnUpdateAppearance(cur.copy(uiZoom = 1.0f))
                            true
                        },
                        newThread = { if (latestNewThreadEnabled.value) { creatingProject = null; creating = true; true } else false },
                        findInThread = {
                            if (latestActiveConversationForFind.value) {
                                conversationTriggers.requestOpenFind()
                                true
                            } else {
                                if (latestDestination.value != ShellDestination.Threads) onNavThreads()
                                if (latestTwoPane.value && latestListHidden.value) latestShowList.value()
                                val handled = shortcutHost.registry.action(ShortcutId.SearchThreads)?.invoke() == true
                                if (!handled) pendingSearchListFocus++
                                true
                            }
                        },
                        searchThreads = {
                            if (latestDestination.value != ShellDestination.Threads) onNavThreads()
                            if (latestTwoPane.value) {
                                if (latestListHidden.value) latestShowList.value()
                            } else if (latestShowThread.value) {
                                latestPaletteCancelDraft.value()
                                openingThreadId = null
                                showThread = false
                            }
                            val handled = shortcutHost.registry.action(ShortcutId.SearchThreads)?.invoke() == true
                            if (!handled) pendingSearchListFocus++
                            true
                        },
                        nextThread = { latestShortcutStepThread.value(1) },
                        previousThread = { latestShortcutStepThread.value(-1) },
                        nextNeedsYou = {
                            if (!latestLive.value) false
                            else nextNeedsYouId(latestNeedsYouThreads.value.map { it.id }, latestOpenThreadId.value)?.let { openAttention(it); true } ?: false
                        },
                        goThreads = { onNavThreads(); true },
                        goScreens = { latestShell.value.onScreens?.let { it(); true } ?: false },
                        goServers = { latestShell.value.onDevServers?.let { it(); true } ?: false },
                        goUsage = { latestShell.value.onUsage?.let { it(); true } ?: false },
                        toggleThreadList = {
                            if (latestListHidden.value) latestShowList.value() else latestListState.value.collapsed = true
                            true
                        },
                        toggleSidePanel = { latestToggleOpen.value(); true },
                        openAgents = { latestShortcutOpenAgents.value(); true },
                        refresh = {
                            when (latestRefreshMode.value) {
                                1 -> { latestInboxUiForRefresh.value?.onRefreshAll(); true }
                                2 -> { latestOnRefreshUsage.value(); true }
                                3 -> { latestShortcutIssues.value.onRefreshList(); true }
                                4 -> { latestOnRefreshScreens.value(); true }
                                5 -> { latestOnRefresh.value(); true }
                                else -> false
                            }
                        },
                        visible = { id -> registeredShortcutVisible(id, latestListHidden.value, latestTransient.value) },
                        modalOpen = modalOpenCheck,
                        onKeyEvent = { keyEvent ->
                            val curSwitcher = latestRecentSwitcher.value
                            when (val action = classifyRecentSwitcherKeyEvent(keyEvent, isOpen = curSwitcher != null)) {
                                null -> false
                                is RecentSwitcherKeyAction.Open -> {
                                    if (!latestLive.value || modalOpenCheck()) {
                                        false
                                    } else {
                                        val curState = latestState
                                        val curOpenId = latestOpenThreadId.value
                                        val order = recentThreadOrder(latestRecentVisitsRef.value[0], curState.threads, curOpenId ?: curState.selectedThreadId)
                                        val result = openRecentSwitcher(
                                            order = order.ids,
                                            backwards = action.backwards,
                                            covered = curOpenId == null,
                                            ownCount = order.ownCount,
                                        )
                                        if (result.state != null) {
                                            latestSetRecentSwitcher.value(result.state)
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                }
                                is RecentSwitcherKeyAction.Dispatch -> {
                                    val current = latestRecentSwitcher.value
                                    if (current == null) {
                                        false
                                    } else {
                                        val result = updateRecentSwitcher(current, action.event)
                                        latestSetRecentSwitcher.value(result.state)
                                        result.switchTo?.let(latestSwitchRecentThread.value)
                                        true
                                    }
                                }
                            }
                        },
                    )
                }
                val activeShortcutBindings = remember(stableShortcuts, shortcutMask) {
                    stableShortcuts.buildBindings(shortcutMask)
                }
                SideEffect {
                    shortcutHost.bindings = activeShortcutBindings
                    shortcutHost.visible = stableShortcuts.visible
                    shortcutHost.modalOpen = stableShortcuts.modalOpen
                    shortcutHost.onKeyEvent = stableShortcuts.onKeyEvent
                }
                val collapseListAction: () -> Unit = remember(listState) { { listState.collapsed = true } }
                val openDrawerAction: () -> Unit = remember(uiScope, drawerState) { { uiScope.launch { drawerState.open() } } }
                val listChrome = remember(nav, hasDesktopSidebarNav, policy.listCollapsible, policy.rail, collapseListAction, openDrawerAction) {
                    when {
                        hasDesktopSidebarNav -> ThreadListChrome(
                            onCollapse = null,
                            onOpenNavigation = null,
                            railPresent = true,
                        )
                        nav == NavChrome.Header -> ThreadListChrome()
                        else -> ThreadListChrome(
                            onCollapse = if (policy.listCollapsible) collapseListAction else null,
                            onOpenNavigation = if (nav == NavChrome.Drawer) openDrawerAction else null,
                            railPresent = policy.rail,
                        )
                    }
                }
                // A pick from the list beside another destination goes to Threads with that thread, as the rail's Threads entry does.
                // Beside a hinge that list is shown despite full screen, so picking from it leaves full screen too.
                val listSelect: (String) -> Unit = if (secondaryHosted) ({ id -> if (split) listState.collapsed = false; navigate(ShellDestination.Threads); onClosePortBrowser(); select(id) }) else select
                val latestListSelect by rememberUpdatedState(listSelect)
                val stableListSelect: (String) -> Unit = remember { { id -> latestListSelect(id) } }
                val onOpenDraftProject: (String) -> Unit = remember { { projectId -> creatingProject = projectId; creating = true } }
                val sidebarThreadGroupTint = state.serverSettings.sidebarThreadGroupTint
                val updatesAvailable = currentMachineUpdateCount(shellState)
                val threadListSlice = remember(
                    shellState.environment,
                    shellState.connection,
                    shellState.activeRoute,
                    shellState.busy,
                    shellState.shellLoaded,
                    shellState.shellLive,
                    shellState.threads,
                    shellState.projects,
                    hasModels,
                    shellState.providers,
                    shellState.olderSettled,
                    shellState.archived,
                    shellState.canLaunchThreads,
                    shellState.canWriteThreads,
                    shellState.threadActionsConfigured,
                    sidebarThreadGroupTint,
                    shellState.hostPressure,
                    shellState.threadGroupsEnabled,
                    updatesAvailable,
                ) {
                    ThreadListStateSlice.from(shellState).copy(updatesAvailable = updatesAvailable)
                }
                val latestShellState by rememberUpdatedState(shellState)
                val readThreadListMenuState: () -> ClientState = remember { { latestShellState } }
                val resolvedRecentSearches: RecentSearchesUi? = if (recentSearchStore != null) {
                    val recents = rememberRecentSearches(environmentId, recentSearchStore)
                    LaunchedEffect(recents) { recents.load() }
                    remember(recents, recents.queries) {
                        RecentSearchesUi(
                            queries = recents.queries,
                            onRemember = recents::remember,
                            onRemove = recents::remove,
                            onClear = recents::clear,
                        )
                    }
                } else null
                val bannerMachineBadge = if (savedEnvironments.size > 1) shellState.environment?.name else null
                val listBanner: @Composable () -> Unit = remember(
                    twoPane,
                    shellState,
                    onReconnect,
                    signInRejection,
                    pairAgain,
                    bannerMachineBadge,
                ) {
                    if (twoPane) EmptyListBanner else {
                        {
                            ConnectionBanner(
                                state = shellState,
                                reconnect = onReconnect,
                                signInRejection = signInRejection,
                                pairAgain = pairAgain,
                                suppressConnecting = true,
                                machineBadge = bannerMachineBadge,
                            )
                        }
                    }
                }
                // Single-pane exit freeze: while Conversation slides over ThreadList (showThread == true)
                // within the same environment, keep the slice & banner references frozen so the exiting
                // ThreadList skips 100% of recompositions during the push transition.
                val frozenListSliceRef = remember(environmentId) { arrayOfNulls<ThreadListStateSlice>(1) }
                val frozenOrLiveThreadListSlice = if (!twoPane && showThread) {
                    frozenListSliceRef[0] ?: threadListSlice.also { frozenListSliceRef[0] = it }
                } else {
                    threadListSlice.also { frozenListSliceRef[0] = it }
                }
                val frozenListBannerRef = remember(environmentId) { arrayOfNulls<@Composable () -> Unit>(1) }
                val frozenOrLiveListBanner: @Composable () -> Unit = if (!twoPane && showThread) {
                    frozenListBannerRef[0] ?: listBanner.also { frozenListBannerRef[0] = it }
                } else {
                    listBanner.also { frozenListBannerRef[0] = it }
                }
                val listSelectedId = if (twoPane && draft == null) state.selectedThreadId else null
                val list: @Composable (Modifier) -> Unit = { modifier ->
                    val listModifier = modifier.statusBarsPadding().then(if (twoPane) Modifier.paneGroup(tr("Thread list", "对话列表"), PaneOrder.List).then(trackFocus(PaneFocus.List)) else Modifier)
                    val listBody: @Composable (Modifier) -> Unit = { bodyMod ->
                        Box(bodyMod) {
                            conversationState.SaveableStateProvider("thread-list:${frozenOrLiveThreadListSlice.environment?.id}") {
                                CompositionLocalProvider(LocalThreadListDerivedCache provides threadListDerivedCache) {
                                    ThreadList(
                                        slice = frozenOrLiveThreadListSlice,
                                        readMenuState = readThreadListMenuState,
                                        select = stableListSelect,
                                        create = onNavNewThread,
                                        onAction = onThreadAction,
                                        selectedId = listSelectedId,
                                        shell = shell,
                                        isRefreshing = isRefreshing,
                                        onRefresh = onRefresh,
                                        onLoadOlder = onLoadOlderThreads,
                                        onLoadArchived = settingsActions.onLoadArchivedThreads,
                                        composerDrafts = composerDrafts,
                                        onOpenDraft = onOpenDraftProject,
                                        onDiscardDraft = discardDraft,
                                        // Two panes show one banner above both panes (ShellPanes); the phone keeps it in the list.
                                        banner = frozenOrLiveListBanner,
                                        chrome = listChrome,
                                        swipes = swipeActions,
                                        onWrite = onThreadWrites,
                                        recentSearches = resolvedRecentSearches,
                                        exitsOnSelect = !twoPane,
                                    )
                                }
                            }
                        }
                    }
                    if (hasDesktopSidebarNav && enrichedDesktopChrome != null) {
                        Column(listModifier) {
                            if (!enrichedDesktopChrome.isWindows) {
                                DesktopSidebarHeaderChrome(
                                    chrome = enrichedDesktopChrome,
                                    model = navModel,
                                    onCollapseSidebar = if (policy.listCollapsible) collapseListAction else null,
                                )
                            }
                            listBody(Modifier.weight(1f).fillMaxWidth())
                            DesktopSidebarFooter(model = navModel)
                        }
                    } else {
                        listBody(listModifier)
                    }
                }
                val currentThreads by rememberUpdatedState(state.threads)
                val detail: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier.statusBarsPadding().navigationBarsPadding()
                        .then(if (twoPane) Modifier.paneGroup(detailPaneTitle(destination, detailTitle), PaneOrder.Detail).then(trackFocus(PaneFocus.Conversation)) else Modifier)) {
                        if (!twoPane || split) ConnectionBanner(shellState, onReconnect, signInRejection = signInRejection, pairAgain = pairAgain)
                        Box(Modifier.weight(1f)) {
                            val effectiveBaseState = instantOpenState
                                ?.takeIf { draft == null && state.selectedThreadId != it.selectedThreadId }
                                ?: state
                            val pendingOpenId = if (draft == null && openingThreadId != null && effectiveBaseState.selectedThreadId != openingThreadId) openingThreadId else null
                            val detailState = remember(effectiveBaseState, pendingOpenId) {
                                if (pendingOpenId == null) effectiveBaseState
                                else effectiveBaseState.copy(
                                    selectedThreadId = pendingOpenId,
                                    messages = emptyList(),
                                    activities = emptyList(),
                                    requests = emptyList(),
                                    runs = emptyList(),
                                    attempts = emptyList(),
                                    subagents = emptyList(),
                                    backgroundWork = emptyList(),
                                    queuedMessages = emptyList(),
                                    queueHeld = false,
                                    canSteer = false,
                                    canStop = false,
                                    activeRunId = null,
                                    canRead = false,
                                    canWrite = false,
                                    checkpoints = emptyList(),
                                    threadPullRequests = emptyList(),
                                    selectedThreadHandoff = null,
                                    contextWindow = null,
                                )
                            }
                            val routeKey = ConversationRouteKey(
                                environmentId = detailState.environment?.id,
                                threadId = if (draft == null) detailState.selectedThreadId else null,
                                draftKey = draft?.let(::draftComposerKey),
                            )
                            val snapshotCache = remember { LinkedHashMap<ConversationRouteKey, ClientState>(4) }
                            SideEffect {
                                snapshotCache[routeKey] = detailState
                                if (snapshotCache.size > 3) {
                                    val oldest = snapshotCache.keys.firstOrNull { it != routeKey }
                                    if (oldest != null) snapshotCache.remove(oldest)
                                }
                            }
                            val latestSelect by rememberUpdatedState(select)
                            val latestCancelDraft by rememberUpdatedState(cancelDraft)
                            val latestOpenAgents by rememberUpdatedState(openAgents)
                            val latestOpenSideThread by rememberUpdatedState(openSideThread)
                            val latestIssueLinks by rememberUpdatedState(issueLinks)
                            val latestOpenIssueDetail by rememberUpdatedState(openIssueDetail)
                            val latestIssues by rememberUpdatedState(issues)
                            val clearReferenceInsert = remember { { referenceInsert = null } }
                            val clearFileInsert = remember { { fileInsert = null } }
                            val consumeSeedPrompt = remember { { seedPrompt = null } }
                            val closeConversationToList = remember { { latestCancelDraft(); instantOpenState = null; openingThreadId = null; showThread = false } }
                            val stableOpenAgents = remember { { latestOpenAgents() } }
                            val stableOpenSideThread = remember { { id: String -> latestOpenSideThread(id) } }
                            val conversationOpenIssueLink: ((String) -> Boolean)? = remember(issuesAvailable, environmentId, draft != null, canDock) {
                                if (!issuesAvailable || environmentId == null || draft != null) null
                                else { url ->
                                    val target = latestIssues.onResolveLink(environmentId, url, latestIssueLinks)
                                    if (target != null) {
                                        val key = target.key
                                        latestOpenIssueDetail(ThreadIssueLink(key, target.ref.projectId, url, displayKey = key.key, title = ""), canDock)
                                    }
                                    target != null
                                }
                            }
                            val knownConversationWidthDp by remember(panesState) {
                                derivedStateOf { panesState.value.conversation.takeIf { it > 0f } ?: Float.NaN }
                            }
                            val latestGoFullScreen by rememberUpdatedState(goFullScreen)
                            val latestOpenPullRequest by rememberUpdatedState(openPullRequest)
                            val latestOpenServers by rememberUpdatedState(openServers)
                            val latestOnOpenScreen by rememberUpdatedState(onOpenScreen)
                            val latestOpenScreens by rememberUpdatedState(openScreens)
                            val headerQuickActionsChinese = tr("", "1").isNotEmpty()
                            val threadBrowsersForQuickActions = remember(state.screens, state.selectedThreadId) {
                                state.screens.browsersFor(state.selectedThreadId)
                            }
                            val actionsVisibleForQuickActions = selectedThreadActionsVisible(twoPane, showThread, draft, state.selectedThreadId)
                            val firstPrNumber = state.threadPullRequests.firstOrNull()?.key?.number
                            val prCount = state.threadPullRequests.size
                            val currentHeaderQuickActions = remember(
                                draft != null,
                                actionsVisibleForQuickActions,
                                budget.fullScreen,
                                budget.menuFullScreen,
                                budget.toggle,
                                canShowContextSidebar,
                                canShowContextPopover,
                                docked,
                                contextSidebarOpen,
                                contextSidebarPopoverOpen,
                                hasCheckpoints,
                                roster != null,
                                roster?.liveCount,
                                pill?.label,
                                c.blue,
                                hasPullRequests,
                                firstPrNumber,
                                prCount,
                                portsAvailable,
                                threadPorts,
                                threadBrowsersForQuickActions,
                                issueLinks.size,
                                headerQuickActionsChinese,
                            ) {
                                buildList {
                                    val isDraftNow = draft != null
                                    if (isDraftNow) {
                                        if (budget.fullScreen || budget.menuFullScreen) {
                                            add(
                                                HeaderQuickAction(
                                                    id = "fullscreen",
                                                    icon = TfIcons.Expand,
                                                    label = if (headerQuickActionsChinese) "全屏" else FullScreenLabel,
                                                    priority = 20,
                                                    displayOrder = 90,
                                                    onClick = { latestGoFullScreen() },
                                                ),
                                            )
                                        }
                                    } else if (actionsVisibleForQuickActions) {
                                        val hasContextToggle = canShowContextSidebar && !docked
                                        if (budget.toggle) {
                                            add(
                                                HeaderQuickAction(
                                                    id = "side_panel",
                                                    icon = TfIcons.PanelRight,
                                                    label = if (docked) {
                                                        if (headerQuickActionsChinese) "关闭侧面板" else "Close side panel"
                                                    } else {
                                                        if (headerQuickActionsChinese) "打开侧面板" else "Open side panel"
                                                    },
                                                    priority = 20,
                                                    displayOrder = 88,
                                                    active = docked,
                                                    onClick = { latestToggleOpen.value() },
                                                ),
                                            )
                                        }
                                        if (hasContextToggle) {
                                            add(
                                                HeaderQuickAction(
                                                    id = "context_sidebar",
                                                    icon = TfIcons.Layers,
                                                    label = if (contextSidebarOpen) {
                                                        if (headerQuickActionsChinese) "隐藏上下文侧栏" else "Hide context sidebar"
                                                    } else {
                                                        if (headerQuickActionsChinese) "显示上下文侧栏" else "Show context sidebar"
                                                    },
                                                    priority = 26,
                                                    displayOrder = 84,
                                                    active = contextSidebarOpen,
                                                    testTag = "conversation-context-sidebar-button",
                                                    onClick = { contextSidebarOpen = !contextSidebarOpen },
                                                ),
                                            )
                                        } else if (canShowContextPopover) {
                                            add(
                                                HeaderQuickAction(
                                                    id = "context_sidebar",
                                                    icon = TfIcons.Layers,
                                                    label = if (contextSidebarPopoverOpen) {
                                                        if (headerQuickActionsChinese) "隐藏对话概览" else "Hide thread overview"
                                                    } else {
                                                        if (headerQuickActionsChinese) "显示对话概览" else "Show thread overview"
                                                    },
                                                    priority = 28,
                                                    displayOrder = 84,
                                                    active = contextSidebarPopoverOpen,
                                                    testTag = "conversation-context-sidebar-button",
                                                    onClick = { contextSidebarPopoverOpen = !contextSidebarPopoverOpen },
                                                ),
                                            )
                                        }
                                        if (hasCheckpoints) {
                                            add(
                                                HeaderQuickAction(
                                                    id = "changes",
                                                    icon = TfIcons.Changes,
                                                    label = if (headerQuickActionsChinese) "变更" else "Changes",
                                                    priority = 32,
                                                    displayOrder = 45,
                                                    onClick = { latestOpenChanges(null) },
                                                ),
                                            )
                                        }
                                        if (roster != null) {
                                            add(
                                                HeaderQuickAction(
                                                    id = "agents",
                                                    icon = TfIcons.Agents,
                                                    label = if (pill != null) {
                                                        if (headerQuickActionsChinese) "代理 (${pill.label})" else "Agents (${pill.label})"
                                                    } else {
                                                        if (headerQuickActionsChinese) "代理" else "Agents"
                                                    },
                                                    priority = 34,
                                                    displayOrder = 35,
                                                    badgeText = pill?.label,
                                                    accentDot = if (roster.liveCount > 0) c.blue else null,
                                                    onClick = { latestOpenAgents() },
                                                ),
                                            )
                                        }
                                        if (hasPullRequests && firstPrNumber != null) {
                                            val extraPrs = prCount - 1
                                            val prSuffix = if (extraPrs > 0) " +$extraPrs" else ""
                                            add(
                                                HeaderQuickAction(
                                                    id = "pr",
                                                    icon = TfIcons.Branch,
                                                    label = if (headerQuickActionsChinese) "拉取请求 #$firstPrNumber$prSuffix" else "Pull request #$firstPrNumber$prSuffix",
                                                    priority = 36,
                                                    displayOrder = 30,
                                                    badgeText = "#$firstPrNumber",
                                                    onClick = { latestOpenPullRequest() },
                                                ),
                                            )
                                        }
                                        if (portsAvailable) {
                                            add(
                                                HeaderQuickAction(
                                                    id = "servers",
                                                    icon = TfIcons.Globe,
                                                    label = serversMenuLabel(threadPorts),
                                                    priority = 38,
                                                    displayOrder = 25,
                                                    badgeText = threadPorts.singleOrNull()?.let { ":$it" } ?: "${threadPorts.size}",
                                                    onClick = { latestOpenServers() },
                                                ),
                                            )
                                        }
                                        if (threadBrowsersForQuickActions.isNotEmpty()) {
                                            add(
                                                HeaderQuickAction(
                                                    id = "browser",
                                                    icon = TfIcons.Screens,
                                                    label = if (threadBrowsersForQuickActions.size == 1) {
                                                        if (headerQuickActionsChinese) "打开远程浏览器" else "Open remote browser"
                                                    } else {
                                                        if (headerQuickActionsChinese) "打开远程浏览器 (${threadBrowsersForQuickActions.size})" else "Open remote browsers (${threadBrowsersForQuickActions.size})"
                                                    },
                                                    priority = 40,
                                                    displayOrder = 20,
                                                    accentDot = c.blue,
                                                    onClick = {
                                                        if (threadBrowsersForQuickActions.size == 1) latestOnOpenScreen(threadBrowsersForQuickActions.first())
                                                        latestOpenScreens()
                                                    },
                                                ),
                                            )
                                        }
                                        if (issueLinks.isNotEmpty()) {
                                            add(
                                                HeaderQuickAction(
                                                    id = "issues",
                                                    icon = TfIcons.Link,
                                                    label = issuesMenuLabel(issueLinks.size),
                                                    priority = 42,
                                                    displayOrder = 40,
                                                    badgeCount = issueLinks.size,
                                                    onClick = { showIssueLinks = true },
                                                ),
                                            )
                                        }
                                        if (budget.fullScreen || budget.menuFullScreen) {
                                            add(
                                                HeaderQuickAction(
                                                    id = "fullscreen",
                                                    icon = TfIcons.Expand,
                                                    label = if (headerQuickActionsChinese) "全屏" else FullScreenLabel,
                                                    priority = 48,
                                                    displayOrder = 90,
                                                    onClick = { latestGoFullScreen() },
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                            ProvideSendMoveOnLocal(
                                needsYouThreads = needsYouThreads,
                                openThreadId = openThreadId,
                                currentEnvironmentId = state.environment?.id,
                                openAttention = openAttention,
                                uiScope = uiScope,
                                snackbar = snackbar,
                            ) {
                            CompositionLocalProvider(
                                LocalTimelineFoldMemo provides timelineFolds,
                                LocalChangesEntry provides changesEntry,
                                LocalFileLinks provides fileLinks,
                                LocalKnownConversationWidthDp provides knownConversationWidthDp,
                            ) {
                                AnimatedContent(
                                    targetState = routeKey,
                                    modifier = Modifier.fillMaxSize(),
                                    transitionSpec = {
                                        val motion = threadTransitionMotion(
                                            from = initialState,
                                            to = targetState,
                                            parentOf = { tid ->
                                                currentThreads.firstOrNull { it.id == tid }
                                                    ?.takeIf { it.relationshipToParent == "subagent" || it.sideChat }
                                                    ?.parentThreadId
                                            },
                                            pushedChild = pushedChildPair,
                                        )
                                        threadTransitionTransform(motion, animationsOff, sharedBackdrop = c.hasBackdrop)
                                    },
                                    label = "conversationThreadTransition",
                                ) { target ->
                                    val isCurrent = target == routeKey
                                    val targetState = if (isCurrent) detailState else snapshotCache[target] ?: detailState
                                    val targetDraft = if (isCurrent) draft else null
                                    val targetThread = remember(targetState.threads, target.threadId) {
                                        target.threadId?.let { tid -> targetState.threads.firstOrNull { it.id == tid } }
                                    }
                                    val targetParent = remember(targetDraft != null, targetThread, targetState.threads) {
                                        if (targetDraft != null || targetThread == null || (targetThread.relationshipToParent != "subagent" && !targetThread.sideChat)) null
                                        else targetThread.parentThreadId?.let { id -> targetState.threads.firstOrNull { it.id == id } }
                                    }
                                    val targetBackParent = targetParent?.takeIf { targetState.connection == ConnectionStatus.Connected }
                                    val conversationHandoff = rememberConversationHandoffUi(
                                        handoff = handoff,
                                        state = targetState,
                                        threadId = target.threadId,
                                        onManagePeerLinks = openPeerLinksSettings,
                                    )
                                    val onConversationBack: (() -> Unit)? = remember(targetBackParent?.id, twoPane) {
                                        when {
                                            targetBackParent != null -> {
                                                val parentId = targetBackParent.id
                                                { latestSelect(parentId) }
                                            }
                                            twoPane -> null
                                            else -> closeConversationToList
                                        }
                                    }
                                    val onConversationOpenParent: (() -> Unit)? = remember(targetParent?.id) {
                                        targetParent?.id?.let { parentId -> { latestSelect(parentId) } }
                                    }
                                    val sideChatLabel = tr("Side chat", "旁支对话")
                                    val subagentLabel = tr("Subagent", "子代理")
                                    val targetSubtitle = remember(
                                        targetThread?.id,
                                        targetThread?.relationshipToParent,
                                        targetThread?.sideChat,
                                        targetParent?.title,
                                        targetDraft != null,
                                        sideChatLabel,
                                        subagentLabel,
                                    ) {
                                        targetThread?.takeIf { targetDraft == null && (it.relationshipToParent == "subagent" || it.sideChat) }?.let { t ->
                                            val label = if (t.sideChat) sideChatLabel else subagentLabel
                                            targetParent?.let { l10n("$label of ${it.title}", "${it.title} 的$label") } ?: label
                                        }
                                    }
                                    val openCurrentFiles: (() -> Unit)? = if (
                                        isCurrent &&
                                        targetDraft == null &&
                                        workspaceFiles != null &&
                                        targetState.canReadFiles &&
                                        targetThread != null &&
                                        com.tajchert.trefoil.ui.files.threadWorkspaceCwd(targetState, targetThread) != null
                                    ) ({ showFiles = true }) else null
                                    val slotKey = "${target.environmentId}:${target.draftKey ?: target.threadId}"
                                    val drawerProject = remember(targetState.projects, targetThread?.projectId) {
                                        targetThread?.projectId?.let { pid -> targetState.projects.firstOrNull { it.id == pid } }
                                    }
                                    val phoneDrawerActions = remember(
                                        hasCheckpoints,
                                        openCurrentFiles != null,
                                        hasPullRequests,
                                        portsAvailable,
                                        roster,
                                        workspace.canMove,
                                        targetState.threadHandoffSupported,
                                        targetState.canWriteThreads,
                                        targetState.connection,
                                        targetThread?.handoff,
                                    ) {
                                        ThreadContextSidebarActions(
                                            onOpenChanges = if (hasCheckpoints) ({ openChanges(null) }) else null,
                                            onOpenFiles = openCurrentFiles,
                                            onOpenPullRequest = if (hasPullRequests) openPullRequest else null,
                                            onOpenServers = if (portsAvailable) openServers else null,
                                            onOpenAgents = if (roster != null) openAgents else null,
                                            onOpenThread = openSideThread,
                                            onOpenHandoffThere = handoff.onOpenThere,
                                            onContinueElsewhere = if (canStartThreadHandoff(targetState)) handoff.onContinueElsewhere else null,
                                            onManagePeerLinks = openPeerLinksSettings,
                                            onChangeProject = if (workspace.canMove) ({ workspace.onOpenSheet(WorkspaceMoveMode.Project) }) else null,
                                            onCompactContext = { onSend("/compact") },
                                        )
                                    }
                                    ThreadContextSideDrawerHost(
                                        enabled = phoneContextDrawerEnabled && isCurrent && targetDraft == null && targetThread != null,
                                        resetKey = slotKey,
                                        drawerState = phoneContextDrawerState,
                                        state = targetState,
                                        thread = targetThread,
                                        project = drawerProject,
                                        backParent = targetBackParent,
                                        threadServers = threadServers,
                                        actions = phoneDrawerActions,
                                        modifier = Modifier.fillMaxSize().background(c.screenBg),
                                    ) {
                                        conversationState.SaveableStateProvider(slotKey) {
                                            if (twoPane && target.draftKey == null && target.threadId == null) EmptyDetail(
                                                needsYou = if (targetState.connection == ConnectionStatus.Connected) needsYouThreads else emptyList(),
                                                newThreadEnabled = navModel.entries.newThreadEnabled, onOpenThread = select, onNewThread = { creatingProject = null; creating = true },
                                                leading = if (listHidden) ({ ShowThreadListButton(otherNeedsYou, showList, showListFocus) }) else null,
                                            ) else Conversation(targetState, onSend, onStop, onRespond, submitMessage = onSubmitMessage, sendOutcomes = sendOutcomes, sendsInFlight = sendsInFlight, onConsumeSendOutcome = onConsumeSendOutcome, stopPendingKeys = stopPendingKeys, queueOperationKeys = queueOperationKeys, resumeOperationKeys = resumeOperationKeys, onResumeThread = onResumeThread, onForkFromPoint = onForkFromPoint, onOpenFileDiff = if (isCurrent) openFileDiff else null, onOpenWorkspaceFile = if (isCurrent) openWorkspaceFile else null, onCancelQueued = onCancelQueued, onSteerQueued = onSteerQueued, onReorderQueued = onReorderQueued, onResumeQueue = onResumeQueue, onLoadActivity = onLoadActivity, history = if (pendingOpenId != null) ThreadHistoryState() else history, onLoadEarlierHistory = onLoadEarlierHistory, composerDrafts = composerDrafts, composerAttachments = composerAttachments, sendWithAttachments = onSendWithAttachments, promptSuggestions = promptSuggestions, fileDownloadUi = fileDownloadUi,
                                                sideChat = sideChat, handoff = conversationHandoff, workspace = workspace, threadReferenceInsert = if (isCurrent) referenceInsert else null, onThreadReferenceInserted = clearReferenceInsert,
                                                onOpenFiles = openCurrentFiles,
                                                pendingFileMention = if (isCurrent) fileInsert else null,
                                                onConsumeFileMention = clearFileInsert,
                                                onOpenIssueLink = conversationOpenIssueLink,
                                                draft = targetDraft, onSetRuntimeMode = onSetRuntimeMode, onSetModel = onSetModel, onSetModelOption = onSetModelOption, onSetModelFavorite = onSetModelFavorite, sendFailed = sendFailed,
                                                onBack = onConversationBack,
                                                onOpenParent = onConversationOpenParent,
                                                onOpenAgents = if (roster != null) stableOpenAgents else null,
                                                onOpenThread = stableOpenSideThread,
                                                otherNeedsYou = otherNeedsYou,
                                                subtitle = targetSubtitle,
                                                openArtifactsSignal = if (isCurrent) openArtifactsSignal else 0,
                                                headerQuickActions = if (!isCurrent) emptyList() else currentHeaderQuickActions,
                                                moreMenuItems = if (!isCurrent) null else ({ visibleActionIds, close ->
                                                    val isDraftNow = draft != null
                                                    if (isDraftNow) {
                                                        if ((budget.fullScreen || budget.menuFullScreen) && "fullscreen" !in visibleActionIds) {
                                                            DropdownMenuItem(
                                                                text = { Text(tr(FullScreenLabel, "全屏")) },
                                                                leadingIcon = { Icon(TfIcons.Expand, null, Modifier.size(18.dp)) },
                                                                onClick = { close(); goFullScreen() },
                                                            )
                                                        }
                                                    } else if (selectedThreadActionsVisible(twoPane, showThread, draft, state.selectedThreadId)) {
                                                        val envId = state.environment?.id
                                                        val menuThread = state.findThread(state.selectedThreadId)
                                                        val clipboard = LocalClipboardManager.current
                                                        val extras = LocalConversationExtras.current
                                                        val threadBrowsers = remember(state.screens, state.selectedThreadId) {
                                                            state.screens.browsersFor(state.selectedThreadId)
                                                        }
                                                        val hasContextToggle = (canShowContextSidebar && !docked) || canShowContextPopover || phoneContextDrawerEnabled
                                                        val showBrowserMenu = threadBrowsers.isNotEmpty() && "browser" !in visibleActionIds
                                                        val showAgentsMenu = roster != null && "agents" !in visibleActionIds
                                                        val showServersMenu = portsAvailable && "servers" !in visibleActionIds
                                                        val showPrMenu = hasPullRequests && "pr" !in visibleActionIds
                                                        val showIssuesMenu = issueLinks.isNotEmpty() && "issues" !in visibleActionIds
                                                        val showChangesMenu = hasCheckpoints && "changes" !in visibleActionIds
                                                        val showFullScreenMenu = (budget.fullScreen || budget.menuFullScreen) && "fullscreen" !in visibleActionIds
                                                        val showContextToggleMenu = hasContextToggle && "context_sidebar" !in visibleActionIds
                                                        val showSidePanelMenu = budget.toggle && "side_panel" !in visibleActionIds
                                                        val hasWorkspaceOrPanelItems = showBrowserMenu ||
                                                            state.selectedThreadId != null ||
                                                            showAgentsMenu ||
                                                            showServersMenu ||
                                                            showPrMenu ||
                                                            showIssuesMenu ||
                                                            showChangesMenu ||
                                                            showFullScreenMenu ||
                                                            showContextToggleMenu ||
                                                            showSidePanelMenu
                                                        if (showBrowserMenu) {
                                                            DropdownMenuItem(
                                                                text = {
                                                                    Text(
                                                                        if (threadBrowsers.size == 1) tr("Open remote browser", "打开远程浏览器")
                                                                        else tr("Open remote browsers (${threadBrowsers.size})", "打开远程浏览器 (${threadBrowsers.size})"),
                                                                    )
                                                                },
                                                                leadingIcon = { Icon(TfIcons.Globe, null, Modifier.size(18.dp)) },
                                                                onClick = {
                                                                    close()
                                                                    if (threadBrowsers.size == 1) {
                                                                        onOpenScreen(threadBrowsers.first())
                                                                    }
                                                                    openScreens()
                                                                },
                                                            )
                                                        }
                                                        ThreadBrowserHeaderMenuItem(state, state.selectedThreadId, close)
                                                        if (showAgentsMenu) {
                                                            DropdownMenuItem(
                                                                text = {
                                                                    Text(
                                                                        if (pill != null) tr("Agents (${pill.label})", "代理 (${pill.label})")
                                                                        else tr("Agents", "代理"),
                                                                    )
                                                                },
                                                                leadingIcon = { Icon(TfIcons.Agents, null, Modifier.size(18.dp)) },
                                                                onClick = { close(); openAgents() },
                                                            )
                                                        }
                                                        if (showServersMenu) {
                                                            DropdownMenuItem(
                                                                text = { Text(serversMenuLabel(threadPorts)) },
                                                                leadingIcon = { Icon(TfIcons.Globe, null, Modifier.size(18.dp)) },
                                                                onClick = { close(); openServers() },
                                                            )
                                                        }
                                                        if (showPrMenu) {
                                                            val firstPr = state.threadPullRequests.first().key.number
                                                            val extraPrs = state.threadPullRequests.size - 1
                                                            val prSuffix = if (extraPrs > 0) " +$extraPrs" else ""
                                                            DropdownMenuItem(
                                                                text = { Text(tr("Pull request #$firstPr$prSuffix", "拉取请求 #$firstPr$prSuffix")) },
                                                                leadingIcon = { Icon(TfIcons.Branch, null, Modifier.size(18.dp)) },
                                                                onClick = { close(); openPullRequest() },
                                                            )
                                                        }
                                                        if (showIssuesMenu) {
                                                            DropdownMenuItem(
                                                                text = { Text(issuesMenuLabel(issueLinks.size)) },
                                                                leadingIcon = { Icon(TfIcons.Link, null, Modifier.size(18.dp)) },
                                                                onClick = { close(); showIssueLinks = true },
                                                            )
                                                        }
                                                        if (showChangesMenu) {
                                                            DropdownMenuItem(
                                                                text = { Text(tr("Changes", "变更")) },
                                                                leadingIcon = { Icon(TfIcons.Changes, null, Modifier.size(18.dp)) },
                                                                onClick = { close(); openChanges(null) },
                                                            )
                                                        }
                                                        if (showFullScreenMenu) {
                                                            DropdownMenuItem(
                                                                text = { Text(tr(FullScreenLabel, "全屏")) },
                                                                leadingIcon = { Icon(TfIcons.Expand, null, Modifier.size(18.dp)) },
                                                                onClick = { close(); goFullScreen() },
                                                            )
                                                        }
                                                        if (showContextToggleMenu) {
                                                            val inlineMode = canShowContextSidebar && !docked
                                                            val openNow = when {
                                                                phoneContextDrawerEnabled -> phoneContextDrawerState.isOpen
                                                                inlineMode -> contextSidebarOpen
                                                                else -> contextSidebarPopoverOpen
                                                            }
                                                            DropdownMenuItem(
                                                                text = {
                                                                    Text(
                                                                        if (openNow) tr("Hide thread overview", "隐藏对话概览")
                                                                        else tr("Show thread overview", "显示对话概览"),
                                                                    )
                                                                },
                                                                leadingIcon = { Icon(TfIcons.PanelRight, null, Modifier.size(18.dp)) },
                                                                onClick = {
                                                                    close()
                                                                    when {
                                                                        phoneContextDrawerEnabled -> uiScope.launch {
                                                                            if (phoneContextDrawerState.isOpen) phoneContextDrawerState.close(animationsOff)
                                                                            else phoneContextDrawerState.open(animationsOff)
                                                                        }
                                                                        inlineMode -> contextSidebarOpen = !contextSidebarOpen
                                                                        else -> contextSidebarPopoverOpen = !contextSidebarPopoverOpen
                                                                    }
                                                                },
                                                            )
                                                        }
                                                        if (showSidePanelMenu) {
                                                            DropdownMenuItem(
                                                                text = {
                                                                    Text(
                                                                        if (docked) tr("Close side panel", "关闭侧面板")
                                                                        else tr("Open side panel", "打开侧面板"),
                                                                    )
                                                                },
                                                                leadingIcon = { Icon(TfIcons.PanelRight, null, Modifier.size(18.dp)) },
                                                                onClick = { close(); toggleOpen() },
                                                            )
                                                        }
                                                        if (envId != null && menuThread != null) {
                                                            if (hasWorkspaceOrPanelItems) {
                                                                HorizontalDivider(thickness = 0.5.dp, color = c.line)
                                                            }
                                                            val actionTarget = ThreadTarget(envId, menuThread.id)
                                                            val isArchived = menuThread.archived || menuThread.archivedAt != null
                                                            val canManageDeleted = threadsWritable(state) && menuThread.deletedAt == null
                                                            val writable = threadRowWritable(state, menuThread)
                                                            val configured = writable && state.threadActionsConfigured
                                                            fun act(operation: ThreadAction, value: String? = null) {
                                                                close()
                                                                onThreadAction(actionTarget, operation, value)
                                                                if (settleLeavesConversation(operation, twoPane)) showThread = false
                                                            }
                                                            if (canStartThreadHandoff(state)) {
                                                                DropdownMenuItem(
                                                                    text = { Text(tr("Continue on another machine…", "在其他设备上继续…")) },
                                                                    leadingIcon = { Icon(TfIcons.Laptop, null, Modifier.size(18.dp)) },
                                                                    onClick = { close(); handoff.onContinueElsewhere?.invoke() },
                                                                )
                                                            }
                                                            if (workspace.canMove) {
                                                                DropdownMenuItem(
                                                                    text = { Text(tr("Change project…", "更换项目…")) },
                                                                    leadingIcon = { Icon(TfIcons.File, null, Modifier.size(18.dp)) },
                                                                    onClick = { close(); workspace.onOpenSheet(WorkspaceMoveMode.Project) },
                                                                )
                                                            }
                                                            val onForkThread = extras.onForkThread
                                                            val hasForkableHistory = menuThread.latestUserMessageAt != null || menuThread.latestRunId != null || state.messages.any { it.role == "user" || it.role == "assistant" }
                                                            if (onForkThread != null && writable && state.canWrite && hasForkableHistory) {
                                                                DropdownMenuItem(
                                                                    text = { Text(if (menuForking) tr("Forking…", "正在分叉…") else tr("Fork conversation", "分叉当前对话")) },
                                                                    leadingIcon = { Icon(TfIcons.Fork, null, Modifier.size(18.dp), tint = c.muted) },
                                                                    enabled = !menuForking,
                                                                    onClick = {
                                                                        if (menuForking) return@DropdownMenuItem
                                                                        close()
                                                                        menuForking = true
                                                                        uiScope.launch {
                                                                            try { onForkThread.invoke(null) } finally { menuForking = false }
                                                                        }
                                                                    },
                                                                )
                                                            }
                                                            if (extras.onSetRuntimeMode != null) {
                                                                val currentRuntimeMode = state.selectedRuntimeMode
                                                                DropdownMenuItem(
                                                                    text = {
                                                                        Column {
                                                                            Text(tr("Permissions", "运行权限"))
                                                                            Text(
                                                                                currentRuntimeMode?.label ?: tr("Not set", "未设置"),
                                                                                style = MaterialTheme.typography.labelSmall,
                                                                                color = c.muted,
                                                                            )
                                                                        }
                                                                    },
                                                                    leadingIcon = { Icon(currentRuntimeMode?.icon ?: TfIcons.Shield, null, Modifier.size(18.dp), tint = c.muted) },
                                                                    enabled = writable && state.canWrite,
                                                                    onClick = { close(); menuRuntimeTarget = menuThread },
                                                                )
                                                            }
                                                            val onSetInteractionMode = extras.onSetInteractionMode
                                                            if (onSetInteractionMode != null) {
                                                                val isPlan = parseInteractionMode(menuThread.interactionMode) == ThreadInteractionMode.Plan
                                                                val nextMode = if (isPlan) ThreadInteractionMode.Default else ThreadInteractionMode.Plan
                                                                DropdownMenuItem(
                                                                    text = {
                                                                        Column {
                                                                            Text(tr("Plan mode", "计划模式"))
                                                                            Text(
                                                                                if (isPlan) tr("Active · tap to switch to default", "已开启 · 点击切回默认")
                                                                                else tr("Default · tap to plan before editing", "默认模式 · 点击开启先规划再执行"),
                                                                                style = MaterialTheme.typography.labelSmall,
                                                                                color = c.muted,
                                                                            )
                                                                        }
                                                                    },
                                                                    leadingIcon = { Icon(TfIcons.Reasoning, null, Modifier.size(18.dp), tint = if (isPlan) c.accent else c.muted) },
                                                                    trailingIcon = if (isPlan) ({ Icon(TfIcons.Check, tr("Enabled", "已开启"), Modifier.size(18.dp), tint = c.accent) }) else null,
                                                                    enabled = writable && state.canWrite,
                                                                    onClick = { close(); onSetInteractionMode.invoke(nextMode.wire) },
                                                                )
                                                            }
                                                            DropdownMenuItem(
                                                                text = { Text(tr("Custom icon", "自定义图标")) },
                                                                leadingIcon = { Icon(TfIcons.Sparkle, null, Modifier.size(18.dp), tint = c.muted) },
                                                                onClick = { close(); menuIconTarget = menuThread },
                                                            )
                                                            HorizontalDivider(thickness = 0.5.dp, color = c.line)
                                                            DropdownMenuItem(
                                                                text = { Text(if (menuThread.settledOverride == "settled") tr("Un-settle", "恢复对话") else tr("Settle", "结束对话")) },
                                                                enabled = writable,
                                                                onClick = { act(if (menuThread.settledOverride == "settled") ThreadAction.Unsettle else ThreadAction.Settle) },
                                                            )
                                                            DropdownMenuItem(
                                                                text = { Text(if (menuThread.pinnedAt != null) tr("Unpin", "取消置顶") else tr("Pin", "置顶")) },
                                                                enabled = configured,
                                                                onClick = { act(if (menuThread.pinnedAt != null) ThreadAction.Unpin else ThreadAction.Pin) },
                                                            )
                                                            DropdownMenuItem(
                                                                text = { Text(tr("Rename", "重命名")) },
                                                                enabled = writable,
                                                                onClick = {
                                                                    close()
                                                                    menuRenameTitle = menuThread.title
                                                                    menuRenameTarget = menuThread
                                                                },
                                                            )
                                                            DropdownMenuItem(
                                                                text = { Text(tr("Regenerate title", "AI 重新生成标题")) },
                                                                enabled = writable,
                                                                onClick = { act(ThreadAction.RegenerateTitle) },
                                                            )
                                                            val sleeping = runCatching { Instant.parse(menuThread.snoozedUntil).isAfter(Instant.now()) }.getOrDefault(false)
                                                            DropdownMenuItem(
                                                                text = { Text(if (sleeping) tr("Wake", "唤醒") else tr("Snooze…", "延后…")) },
                                                                enabled = configured && (sleeping || canSnoozeThread(menuThread)),
                                                                onClick = { if (sleeping) act(ThreadAction.Wake) else { close(); menuSnoozeTarget = menuThread } },
                                                            )
                                                            if (menuThread.canMarkUnread()) {
                                                                DropdownMenuItem(
                                                                    text = { Text(tr("Mark unread", "标为未读")) },
                                                                    leadingIcon = { Icon(TfIcons.EyeOff, null, Modifier.size(18.dp), tint = c.muted) },
                                                                    enabled = writable,
                                                                    onClick = { act(ThreadAction.MarkUnread) },
                                                                )
                                                            }
                                                            DropdownMenuItem(
                                                                text = { Text(if (isArchived) tr("Unarchive", "取消归档") else tr("Archive", "归档")) },
                                                                enabled = canManageDeleted,
                                                                onClick = { act(if (isArchived) ThreadAction.Unarchive else ThreadAction.Archive) },
                                                            )
                                                            HorizontalDivider(thickness = 0.5.dp, color = c.line)
                                                            DropdownMenuItem(
                                                                text = { Text(tr("Copy thread", "复制对话")) },
                                                                onClick = { clipboard.setText(AnnotatedString(threadCopyReference(actionTarget))); close() },
                                                            )
                                                            DropdownMenuItem(
                                                                text = { Text(tr("Copy thread ID", "复制对话 ID")) },
                                                                onClick = { clipboard.setText(AnnotatedString(actionTarget.threadId)); close() },
                                                            )
                                                            HorizontalDivider(thickness = 0.5.dp, color = c.line)
                                                            DropdownMenuItem(
                                                                text = { Text(tr("Delete thread…", "删除对话…"), color = c.red) },
                                                                enabled = canManageDeleted,
                                                                onClick = { close(); menuDeleteTarget = menuThread },
                                                            )
                                                        }
                                                    }
                                                }),
                                                seedPrompt = seedPrompt.takeIf { targetDraft != null }, onSeedConsumed = consumeSeedPrompt,
                                                trailingSidebar = if (isCurrent && showContextSidebar) ({
                                                    val sidebarProject = remember(state.projects, selectedThread?.projectId) {
                                                        selectedThread?.projectId?.let { pid -> state.projects.firstOrNull { it.id == pid } }
                                                    }
                                                    val sidebarActions = remember(
                                                        hasCheckpoints,
                                                        hasPullRequests,
                                                        portsAvailable,
                                                        roster,
                                                        workspace.canMove,
                                                        state.threadHandoffSupported,
                                                        state.canWriteThreads,
                                                        state.connection,
                                                        selectedThread?.handoff,
                                                    ) {
                                                        ThreadContextSidebarActions(
                                                            onOpenChanges = if (hasCheckpoints) ({ openChanges(null) }) else null,
                                                            onOpenFiles = openCurrentFiles,
                                                            onOpenPullRequest = if (hasPullRequests) openPullRequest else null,
                                                            onOpenServers = if (portsAvailable) openServers else null,
                                                            onOpenAgents = if (roster != null) openAgents else null,
                                                            onOpenThread = openSideThread,
                                                            onOpenHandoffThere = handoff.onOpenThere,
                                                            onContinueElsewhere = if (canStartThreadHandoff(state)) handoff.onContinueElsewhere else null,
                                                            onManagePeerLinks = openPeerLinksSettings,
                                                            onChangeProject = if (workspace.canMove) ({ workspace.onOpenSheet(WorkspaceMoveMode.Project) }) else null,
                                                            onCompactContext = { onSend("/compact") },
                                                            onClose = { contextSidebarOpen = false },
                                                        )
                                                    }
                                                    ThreadContextSidebar(
                                                        state = state,
                                                        thread = selectedThread,
                                                        project = sidebarProject,
                                                        backParent = backParent,
                                                        threadServers = threadServers,
                                                        actions = sidebarActions,
                                                        modifier = Modifier.navigationBarsPadding(),
                                                    )
                                                }) else null,
                                                // A collapsed list: "Show thread list" first (unless DesktopWindowTopStrip already renders it), then the parent arrow of a subagent child.
                                                navigationIcon = if (listHidden) {
                                                    val desktopStripHandlesExpand = hasDesktopSidebarNav && enrichedDesktopChrome != null
                                                    if (desktopStripHandlesExpand && targetBackParent == null) {
                                                        null
                                                    } else {
                                                        {
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                if (!desktopStripHandlesExpand) {
                                                                    ShowThreadListButton(otherNeedsYou, showList, showListFocus)
                                                                }
                                                                if (targetBackParent != null) ParentBackButton(otherNeedsYou) { select(targetBackParent.id) }
                                                            }
                                                        }
                                                    }
                                                } else null)
                                        }
                                        if (isCurrent && contextSidebarPopoverOpen && canShowContextPopover) {
                                            val popoverProject = remember(state.projects, selectedThread?.projectId) {
                                                selectedThread?.projectId?.let { pid -> state.projects.firstOrNull { it.id == pid } }
                                            }
                                            val popoverActions = remember(
                                                hasCheckpoints,
                                                hasPullRequests,
                                                portsAvailable,
                                                roster,
                                                workspace.canMove,
                                                state.threadHandoffSupported,
                                                state.canWriteThreads,
                                                state.connection,
                                                selectedThread?.handoff,
                                            ) {
                                                ThreadContextSidebarActions(
                                                    onOpenChanges = if (hasCheckpoints) ({ openChanges(null) }) else null,
                                                    onOpenFiles = openCurrentFiles,
                                                    onOpenPullRequest = if (hasPullRequests) openPullRequest else null,
                                                    onOpenServers = if (portsAvailable) openServers else null,
                                                    onOpenAgents = if (roster != null) openAgents else null,
                                                    onOpenThread = openSideThread,
                                                    onOpenHandoffThere = handoff.onOpenThere,
                                                    onContinueElsewhere = if (canStartThreadHandoff(state)) handoff.onContinueElsewhere else null,
                                                    onManagePeerLinks = openPeerLinksSettings,
                                                    onChangeProject = if (workspace.canMove) ({ workspace.onOpenSheet(WorkspaceMoveMode.Project) }) else null,
                                                    onCompactContext = { onSend("/compact") },
                                                    onClose = { contextSidebarPopoverOpen = false },
                                                )
                                            }
                                            ThreadContextSidebarPopover(
                                                state = state,
                                                thread = selectedThread,
                                                project = popoverProject,
                                                backParent = backParent,
                                                threadServers = threadServers,
                                                actions = popoverActions,
                                                onDismiss = { contextSidebarPopoverOpen = false },
                                            )
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }
                // Issues: the detail's actions are the same on a pushed screen, in the detail pane and in the side panel's Issue tab.
                val issueDetailActions = { onBack: () -> Unit -> IssueDetailActions(onBack, { url -> if (isSafeLink(url)) runCatching { uriHandler.openUri(url) } },
                    issues.onRefreshDetail, issues.onRetryDetail, issues.onLoadOlder, openLinkedThread) }
                // Link or Unlink for the open thread; the buttons derive from the shell row, so a thread that shows the key flips them.
                val linkAction = issueLinkAction(issues.detail.environmentId, issues.detail.detail?.summary, state, draft != null)
                val startThreadEnabled = canStartThreadFromIssue(issues.detail.environmentId, issues.detail.detail?.summary, state)
                val issueLinkExtras: @Composable RowScope.() -> Unit = {
                    IssueStartThreadButton(startThreadEnabled, onStart = { issues.onStartThread(issues.detail.environmentId, issues.detail.detail?.summary) })
                    IssueLinkToolbarButton(linkAction, issues.linkPending != null,
                        onLink = { issues.detail.detail?.summary?.let(::issueLinkFor)?.let(issues.onLinkIssue) },
                        onUnlink = { issues.detail.detail?.summary?.issueKey?.let(issues.onUnlinkIssue) })
                }
                val issueListActions = IssueListActions(issues.onQuery,
                    onOpen = { row -> environmentId?.let { issues.onOpenIssue(it, row.ref, row.issueKey) }; issueDetailOpen = true },
                    onRefresh = issues.onRefreshList, onLoadMore = issues.onLoadMore, onRetry = issues.onRetryList, onRetryTracker = issues.onRetryTracker,
                    onBack = if (besideRail) null else ({ navigate(ShellDestination.Threads) }))
                LaunchedEffect(showIssues, environmentId, live) { if (showIssues) issues.onOpenList() }
                val issueList: @Composable (Modifier) -> Unit = { m ->
                    IssuesScreen(issues.list, state.projects, issues.detail.ref?.takeIf { issueOpen && issues.detail.environmentId == environmentId }, issueListActions, m)
                }
                val issueDetail: @Composable (Modifier) -> Unit = { m ->
                    if (issueOpen) IssueDetailContent(issues.detail, issueDetailActions { if (issuesTwoPane) navigate(ShellDestination.Threads) else { issueDetailOpen = false; if (issueFromPanel) closePanel() } }, m, issueLinkExtras)
                    else Box(m, contentAlignment = Alignment.Center) { Text(tr("Select an issue", "选择一个议题"), style = TrefoilType.preview, color = Tf.colors.muted) }
                }
                // Every destination but the thread list and the conversation; each fills the modifier it is given.
                val secondary: @Composable (Modifier, SecondaryRoute) -> Unit = { m, route ->
                    TrefoilSecondaryRoute(
                        route = route,
                        modifier = m,
                        state = state,
                        shellState = shellState,
                        usage = usage,
                        usageTab = usageTab,
                        usageOpenRequest = usageOpenRequest,
                        savedEnvironments = savedEnvironments,
                        machineProbes = machineProbes,
                        machineEdits = machineEdits,
                        shell = shell,
                        besideRail = besideRail,
                        connected = connected,
                        issueOpen = issueOpen,
                        animationsOff = animationsOff,
                        screenFullscreen = screenFullscreen,
                        appearance = appearance,
                        settingsActions = effectiveSettingsActions,
                        settingsSectionRequest = settingsSectionRequest,
                        swipeActions = swipeActions,
                        onSwipeActionsChange = onSwipeActionsChange,
                        limitOrder = limitOrder,
                        onLimitOrderChange = onLimitOrderChange,
                        navigate = navigate,
                        select = select,
                        onClosePortBrowser = onClosePortBrowser,
                        onRefreshUsage = onRefreshUsage,
                        onUsageRange = onUsageRange,
                        onRetryUsage = onRetryUsage,
                        onAnswerUsageAccess = onAnswerUsageAccess,
                        onReconnect = onReconnect,
                        signInRejection = signInRejection,
                        pairAgain = pairAgain,
                        onConnect = onConnect,
                        onForget = onForget,
                        onStartPairing = { pairing = true },
                        onStartSsh = { sshConnecting = true },
                        onDisconnectMachine = { onDisconnect(); navigate(ShellDestination.Machines); showThread = false },
                        onAllowLocalNetworkHttp = onAllowLocalNetworkHttp,
                        devServersSurface = devServersSurface,
                        issueDetail = issueDetail,
                        issueList = issueList,
                        screensSurface = screensSurface,
                    )
                }
                // A destination beside the rail is the detail pane of the TalkBack order, named after the destination.
                val secondaryModifier = Modifier.fillMaxSize().then(if (twoPane) Modifier.paneGroup(detailPaneTitle(destination, null), PaneOrder.Detail) else Modifier)
                val renderRoute: @Composable (ShellRoute) -> Unit = { target ->
                    when (target) {
                        // A separating hinge splits every destination: Threads' start region on the left (a brand panel without a machine), the destination on the right.
                        // Issues beside the rail or drawer: the list and the opened issue side by side, with a width of their own (not the thread list's).
                        ShellRoute.IssuesTwoPane -> ShellPanes(policy.copy(listCollapsible = false), panesState.value, issuesPaneState, banner = { ConnectionBanner(shellState, onReconnect, signInRejection = signInRejection, pairAgain = pairAgain) },
                            list = { issueList(Modifier.fillMaxSize().statusBarsPadding().paneGroup(tr("Issues", "议题"), PaneOrder.List)) },
                            detail = { issueDetail(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().paneGroup(detailPaneTitle(destination, null), PaneOrder.Detail)) })
                        is ShellRoute.SecondarySplit -> ShellPanes(policy, panesState.value, listState, banner = {},
                            list = { if (connected) list(Modifier.fillMaxSize()) else BrandPanel(Modifier.fillMaxSize()) }, detail = { secondary(secondaryModifier, target.route) })
                        is ShellRoute.Secondary -> secondary(secondaryModifier, target.route)
                        // Narrow windows: Changes is a full-screen route over the conversation, with a back arrow.
                        ShellRoute.Changes -> Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                            ConnectionBanner(shellState, onReconnect, signInRejection = signInRejection, pairAgain = pairAgain)
                            changesSurface(Modifier.weight(1f), closePanel)
                        }
                        ShellRoute.TwoPane -> ShellPanes(
                            policy,
                            panesState.value,
                            listState,
                            banner = {
                                ConnectionBanner(
                                    state = shellState,
                                    reconnect = onReconnect,
                                    signInRejection = signInRejection,
                                    pairAgain = pairAgain,
                                    suppressConnecting = !listHidden,
                                    machineBadge = bannerMachineBadge,
                                )
                            },
                            list = { list(Modifier.fillMaxSize()) }, detail = { detail(Modifier.fillMaxSize()) }, transient = transient,
                            sidePanelMaximized = sidePanelMaximized,
                            onSidePanelMaximizedChange = { sidePanelMaximized = it },
                            sidePanel = if (docked && panelTab != null) ({
                                val inspectedTabs = remember(inspectedThreadHistory, state.threads, state.subagents, state.connection) {
                                    inspectedThreadHistory.map { tid ->
                                        val summary = state.threads.firstOrNull { it.id == tid }
                                        val sub = state.subagents.firstOrNull { it.childThreadId == tid }
                                        val kind = summary?.sideThreadKind()
                                        val title = summary?.title?.takeIf { it.isNotBlank() }
                                            ?: sub?.title?.takeIf { it.isNotBlank() }
                                            ?: sub?.driver?.takeIf { it.isNotBlank() }
                                            ?: ""
                                        val ind = summary?.let { threadIndicator(it, state.connection) }
                                        val needs = ind?.kind == "input" || ind?.kind == "attention" || (sub?.isActive == true && sub.hasPendingRequest)
                                        val working = ind?.kind == "working" || sub?.isActive == true
                                        SidePanelThreadTab(
                                            threadId = tid,
                                            title = title,
                                            isSideChat = kind == SideThreadKind.SideChat,
                                            working = working,
                                            needsYou = needs,
                                        )
                                    }
                                }
                                SidePanel(
                                    tabs = panelTabs,
                                    selected = panelTab,
                                    disabled = panelDisabled,
                                    onSelect = openPanelTab,
                                    onClose = closePanelToToggle,
                                    tabsFocus = panelTabsFocus,
                                    modifier = Modifier.statusBarsPadding().windowInsetsPadding(BottomBarsAndIme),
                                    actions = panelHost.shown,
                                    threadLabel = threadTabLabel(inspectorKind),
                                    isMaximized = sidePanelMaximized,
                                    onToggleMaximize = { sidePanelMaximized = !sidePanelMaximized },
                                    inspectedThreadTabs = inspectedTabs,
                                    activeInspectedThreadId = activeInspectorThreadId,
                                    onSelectInspectedThread = { targetId ->
                                        inspectorThreadId = targetId
                                        inspectorParent = state.selectedThreadId
                                    },
                                    onCloseInspectedThread = { targetId ->
                                        val remaining = inspectedThreadHistory.filterNot { it == targetId }
                                        inspectedThreadHistory = remaining
                                        if (activeInspectorThreadId == targetId) {
                                            val nextId = remaining.lastOrNull()
                                            if (nextId != null) {
                                                inspectorThreadId = nextId
                                            } else {
                                                leaveInspector()
                                            }
                                        }
                                    },
                                    onOpenInspectedThreadInMain = maximizeInspector,
                                ) { tab ->
                                    when (tab) {
                                        SidePanelTab.Preview -> devServersSurface(Modifier.fillMaxSize())
                                        SidePanelTab.Screens -> screensSurface(Modifier.fillMaxSize())
                                        // Opening a child keeps the roster beside it; the tab follows the new thread's roster.
                                        SidePanelTab.Agents -> roster?.let { SidePanelAgents(it, state.providers, state.models, steadyWrite, openSideThread, onStopSubagent, Modifier.fillMaxSize(), threads = state.threads, threadId = state.selectedThreadId, childApprovals = state.childApprovals) }
                                        // The read-only inspector of a subagent or side chat; its header actions are offered to the tab bar while it shows.
                                        SidePanelTab.Thread -> activeInspectorThreadId?.let { id ->
                                            val addToChat = addToChatReference(state, id)
                                            PanelActionsEffect(panelHost, panelTab == SidePanelTab.Thread, listOfNotNull(PanelAction(InspectorIcons.Maximize, tr("Maximize thread", "最大化对话"), true) { maximizeInspector(id) },
                                                addToChat?.let { insert -> PanelAction(TfIcons.Link, tr("Add to chat", "添加到对话"), true) { referenceInsert = insert } }))
                                            AnimatedContent(
                                                targetState = id,
                                                modifier = Modifier.fillMaxSize(),
                                                transitionSpec = { sidePanelTabTransform(animationsOff) },
                                                label = "inspectorThreadTransition",
                                            ) { targetId ->
                                                val targetKind = state.threads.firstOrNull { it.id == targetId }?.sideThreadKind()
                                                    ?: state.inspector?.takeIf { it.threadId == targetId }?.kind
                                                    ?: inspectorKind
                                                InspectorThreadPane(
                                                    state, targetId, targetKind,
                                                    onRetry = { onOpenInspector(targetId) },
                                                    onMaximize = { maximizeInspector(targetId) },
                                                    onClose = leaveInspector,
                                                    modifier = Modifier.fillMaxSize(),
                                                    onLoadActivity = onLoadActivity,
                                                    onOpenThread = openSideThread,
                                                )
                                            }
                                        }
                                        SidePanelTab.Changes -> changesSurface(Modifier.fillMaxSize(), null)
                                        SidePanelTab.PullRequest -> PullRequestPanel(state, pullRequests, null, Modifier.fillMaxSize())
                                        SidePanelTab.Issue -> IssueDetailContent(issues.detail, issueDetailActions(closePanelToToggle), Modifier.fillMaxSize(), issueLinkExtras)
                                    }
                                }
                            }) else null)
                        ShellRoute.Conversation -> detail(Modifier.fillMaxSize())
                        ShellRoute.ThreadList -> list(Modifier.fillMaxSize())
                    }
                }
                val content: @Composable (Modifier) -> Unit = { modifier -> Box(modifier) { shellContentState.SaveableStateProvider("shell-content") {
                    // A separating hinge splits the window into two regions; avoid wrapping both sides in an outer AnimatedContent whose bounds span the hinge.
                    if (split) {
                        renderRoute(shellRoute)
                    } else {
                        AnimatedContent(
                            targetState = shellRoute,
                            modifier = Modifier.fillMaxSize(),
                            transitionSpec = {
                                val motion = shellTransitionMotion(initialState, targetState, besideRail)
                                val zOverride = when (motion) {
                                    TransitionMotion.Push -> shellRouteDepth(targetState) + 0.05f
                                    TransitionMotion.Pop -> shellRouteDepth(targetState)
                                    else -> null
                                }
                                contentTransformFor(
                                    motion = motion,
                                    animationsOff = animationsOff,
                                    interactive = false,
                                    targetZIndexOverride = zOverride,
                                    sharedBackdrop = c.hasBackdrop,
                                )
                            },
                            label = "shellRouteTransition",
                        ) { target ->
                            val itemTransition = transition
                            val itemVisibility = itemTransition.animateFloat(
                                transitionSpec = { if (animationsOff) tween(0) else TelegramSettleSpring },
                                label = "shellRouteVisibility",
                            ) { state ->
                                if (state == androidx.compose.animation.EnterExitState.Visible) 1f else 0f
                            }
                            // Defer heavy conversation markdown/timeline composition while the page slides in from
                            // ThreadList so the push transition stays locked at 120fps; once nearly settled (or if
                            // already visible / popping back), keep timeline mounted with zero flicker.
                            var detailPushSettled by remember(target) {
                                mutableStateOf(
                                    target != ShellRoute.Conversation ||
                                        animationsOff ||
                                        itemTransition.currentState == androidx.compose.animation.EnterExitState.Visible ||
                                        (!itemTransition.isRunning && itemTransition.targetState == androidx.compose.animation.EnterExitState.Visible),
                                )
                            }
                            if (!detailPushSettled) {
                                LaunchedEffect(target, animationsOff, itemTransition, itemVisibility) {
                                    if (itemTransition.currentState == androidx.compose.animation.EnterExitState.Visible ||
                                        (!itemTransition.isRunning && itemTransition.targetState == androidx.compose.animation.EnterExitState.Visible)
                                    ) {
                                        detailPushSettled = true
                                        return@LaunchedEffect
                                    }
                                    withTimeoutOrNull(240L) {
                                        snapshotFlow {
                                            itemTransition.currentState == androidx.compose.animation.EnterExitState.Visible ||
                                                (!itemTransition.isRunning && itemTransition.targetState == androidx.compose.animation.EnterExitState.Visible) ||
                                                itemVisibility.value >= 0.97f
                                        }.first { it }
                                    }
                                    if (itemTransition.targetState == androidx.compose.animation.EnterExitState.Visible ||
                                        itemTransition.currentState == androidx.compose.animation.EnterExitState.Visible
                                    ) {
                                        detailPushSettled = true
                                    }
                                }
                            }
                            val bgMod = if (target == ShellRoute.Conversation) Modifier else Modifier.background(c.screenBg)
                            val latestShellRoute by rememberUpdatedState(shellRoute)
                            val edgeShadowAlphaProvider = remember(target, itemTransition, itemVisibility, c.hasBackdrop) {
                                {
                                    if (c.hasBackdrop || itemTransition.currentState == itemTransition.targetState) 0f
                                    else {
                                        val entering = itemTransition.targetState == androidx.compose.animation.EnterExitState.Visible
                                        val exiting = itemTransition.targetState == androidx.compose.animation.EnterExitState.PostExit
                                        if (!entering && !exiting) 0f
                                        else {
                                            val isTopPage = (entering && target != ShellRoute.ThreadList) || (exiting && target != ShellRoute.ThreadList)
                                            if (!isTopPage) 0f
                                            else {
                                                val v = itemVisibility.value.coerceIn(0f, 1f)
                                                (if (entering) 1f - v else v).coerceIn(0f, 1f)
                                            }
                                        }
                                    }
                                }
                            }
                            val edgeShadowMod = remember(edgeShadowAlphaProvider) {
                                Modifier.telegramLeadingEdgeShadow(edgeShadowAlphaProvider)
                            }
                            val parallaxScrimAlphaProvider = remember(target, itemTransition, itemVisibility, c.hasBackdrop) {
                                {
                                    if (c.hasBackdrop || itemTransition.currentState == itemTransition.targetState) 0f
                                    else {
                                        val isBottomPage = target == ShellRoute.ThreadList || target == ShellRoute.Conversation
                                        if (!isBottomPage) 0f
                                        else {
                                            val entering = itemTransition.targetState == androidx.compose.animation.EnterExitState.Visible
                                            val exiting = itemTransition.targetState == androidx.compose.animation.EnterExitState.PostExit
                                            if (!entering && !exiting) 0f
                                            else if (target == ShellRoute.Conversation && latestShellRoute == ShellRoute.ThreadList) 0f
                                            else (1f - itemVisibility.value.coerceIn(0f, 1f)).coerceIn(0f, 1f)
                                        }
                                    }
                                }
                            }
                            val parallaxScrimMod = remember(parallaxScrimAlphaProvider) {
                                Modifier.telegramParallaxScrim(parallaxScrimAlphaProvider)
                            }
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .then(bgMod)
                                    .then(edgeShadowMod)
                                    .then(parallaxScrimMod),
                            ) {
                                CompositionLocalProvider(
                                    LocalDeferConversationTimeline provides (target == ShellRoute.Conversation && !detailPushSettled),
                                ) {
                                    renderRoute(target)
                                }
                            }
                        }
                    }
                } } }
                val railWidth by remember(panesState) { derivedStateOf { panesState.value.rail } }
                CompositionLocalProvider(LocalCompactHeight provides policy.compactHeight) {
                    val showDesktopTopStrip = useDesktopSingleSidebar && enrichedDesktopChrome != null && (
                        enrichedDesktopChrome.isWindows ||
                            listHidden ||
                            secondaryHosted ||
                            !connected ||
                            !twoPane
                        )
                    if (showDesktopTopStrip && enrichedDesktopChrome != null) {
                        val stripTitle = when {
                            secondaryHosted -> detailPaneTitle(destination, null)
                            !connected -> "Temu3Code"
                            else -> state.environment?.name ?: "Temu3Code"
                        }
                        Column(Modifier.fillMaxSize()) {
                            DesktopWindowTopStrip(
                                chrome = enrichedDesktopChrome,
                                showExpandSidebar = connected && twoPane && !secondaryHosted && listHidden,
                                showCollapseSidebar = enrichedDesktopChrome.isWindows && connected && twoPane && !secondaryHosted && !listHidden && policy.listCollapsible,
                                showBackToThreads = connected && secondaryHosted,
                                needsYou = otherNeedsYou,
                                title = stripTitle,
                                onExpandSidebar = showList,
                                onCollapseSidebar = collapseListAction,
                                onBackToThreads = { navigate(ShellDestination.Threads); onClosePortBrowser() },
                            )
                            content(Modifier.weight(1f).fillMaxWidth())
                        }
                    } else {
                        when (nav) {
                            // The rail takes the start, top and bottom insets; content beside it must not apply the start side again.
                            NavChrome.Rail -> Row(Modifier.fillMaxSize()) {
                                ShellNavigationRail(navModel)
                                content(Modifier.weight(1f).fillMaxHeight().consumeWindowInsets(PaddingValues(start = railWidth.dp))
                                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End)))
                            }
                            NavChrome.Drawer -> ModalNavigationDrawer(drawerContent = { ShellDrawerSheet(navModel, drawerState) { uiScope.launch { drawerState.close() } } },
                                drawerState = drawerState, scrimColor = c.scrim) {
                                // A split window keeps the hinge at its window position: no start inset may shift the panes.
                                content(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(if (split) WindowInsetsSides.End else WindowInsetsSides.Horizontal)))
                            }
                            NavChrome.Header -> content(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(if (split) WindowInsetsSides.End else WindowInsetsSides.Horizontal)))
                        }
                    }
                }
                PlatformBackHandler(enabled = nav == NavChrome.Drawer && drawerState.isOpen) {
                    uiScope.launch { drawerState.close() }
                }
                // Beside a hinge the snackbar belongs to the region of the destination, not to the window centre.
                val snackbarRegion by remember(split, panesState) {
                    derivedStateOf {
                        if (!split) {
                            PaddingValues()
                        } else {
                            val p = panesState.value
                            if (p.hingeAt == HingeAt.BeforeSidePanel) PaddingValues(start = p.rail.dp, end = (p.hinge + p.sidePanel).dp)
                            else PaddingValues(start = (p.rail + p.list + p.hinge).dp)
                        }
                    }
                }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(snackbarRegion), contentAlignment = Alignment.BottomCenter) {
                    SnackbarHost(
                        snackbar,
                        Modifier.navigationBarsPadding().imePadding().onGloballyPositioned {
                            val rect = it.boundsInRoot()
                            snackbarRawBounds.raw = rect
                            if (snackbar.currentSnackbarData != null) {
                                snackbarBounds.value = rect
                            }
                        },
                    )
                }
                // The agents sheet: opened from the header where no panel can dock, or an Agents tab shown in a window too narrow to dock it.
                // The pull request panel where no panel can dock: an adaptive sheet over the conversation.
                if (presentation.prSheet && panelTab == SidePanelTab.PullRequest && hasPullRequests && connected) PullRequestSheet(state, pullRequests, closePanel)
                if ((showAgents || presentation.agentsSheet) && roster != null) ThreadAgentsSheet(roster, state.providers, state.models, steadyWrite,
                    { showAgents = false; if (presentation.agentsSheet) closePanel() }, { id -> showAgents = false; if (presentation.agentsSheet) closePanel(); openSideThread(id) }, onStopSubagent, threads = state.threads, threadId = state.selectedThreadId, childApprovals = state.childApprovals)
                val filesThread = selectedThread?.takeIf { showFiles && workspaceFiles != null && draft == null && state.canReadFiles }
                val filesCwd = filesThread?.let { com.tajchert.trefoil.ui.files.threadWorkspaceCwd(state, it) }
                val filesEnvironment = state.environment?.id
                if (filesThread != null && filesCwd != null && filesEnvironment != null && workspaceFiles != null) {
                    val controller = remember(workspaceFiles, filesEnvironment, filesThread.id, filesCwd) { workspaceFiles.open(filesEnvironment, filesThread.id, filesCwd) }
                    LaunchedEffect(controller, pendingLinkedFile) {
                        pendingLinkedFile?.let { path ->
                            controller.openLinked(path)
                            pendingLinkedFile = null
                        }
                    }
                    val filesArtifactGroups = rememberThreadArtifactGroups(
                        enabled = true,
                        environmentId = filesEnvironment,
                        threadId = filesThread.id,
                        messages = state.messages,
                    )
                    val filesArtifactCount = remember(filesArtifactGroups) { filesArtifactGroups.sumOf { it.files.size } }
                    com.tajchert.trefoil.ui.files.WorkspaceFilesHost(
                        controller = controller,
                        connected = controller.isLive(state),
                        workspaceName = filesCwd.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifEmpty { filesCwd },
                        artifactCount = filesArtifactCount,
                        onSwitchToArtifacts = if (filesArtifactCount > 0) ({
                            showFiles = false
                            openArtifactsSignal++
                        }) else null,
                        onAddToDraft = { mention -> fileInsert = com.tajchert.trefoil.ui.files.FileMentionInsert(filesEnvironment, filesThread.id, mention); showFiles = false },
                        onClose = { showFiles = false },
                    )
                }
                val menuEnvId = state.environment?.id
                menuRuntimeTarget?.let { menuThread ->
                    val setRuntime = LocalConversationExtras.current.onSetRuntimeMode
                    if (setRuntime != null) {
                        val currentMode = state.selectedRuntimeMode
                        val writable = threadRowWritable(state, menuThread)
                        AlertDialog(
                            onDismissRequest = { menuRuntimeTarget = null },
                            title = { Text(tr("Permissions", "运行权限")) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    allowedRuntimeModes(state.selectedModel).forEach { option ->
                                        val selected = option == currentMode
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable(enabled = writable && state.canWrite) {
                                                    menuRuntimeTarget = null
                                                    setRuntime.invoke(option)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Icon(option.icon, null, Modifier.size(18.dp), tint = if (selected) c.accent else c.muted)
                                            Column(Modifier.weight(1f)) {
                                                Text(option.label, style = MaterialTheme.typography.bodyMedium, color = c.text)
                                                Text(option.description, style = MaterialTheme.typography.labelSmall, color = c.muted)
                                            }
                                            if (selected) Icon(TfIcons.Check, tr("Selected", "已选择"), Modifier.size(18.dp), tint = c.accent)
                                        }
                                    }
                                }
                            },
                            confirmButton = {},
                            dismissButton = { TextButton(onClick = { menuRuntimeTarget = null }) { Text(tr("Cancel", "取消")) } },
                        )
                    } else {
                        menuRuntimeTarget = null
                    }
                }
                menuIconTarget?.let { menuThread ->
                    if (menuEnvId != null) {
                        val fallbackProjectTitle = state.projects.firstOrNull { it.id == menuThread.projectId }?.title ?: "?"
                        ThreadIconEditorDialog(
                            environmentId = menuEnvId,
                            threadId = menuThread.id,
                            threadTitle = menuThread.title,
                            fallbackProjectTitle = fallbackProjectTitle,
                            onDismiss = { menuIconTarget = null },
                        )
                    }
                }
                menuDeleteTarget?.let { menuThread ->
                    if (menuEnvId != null) {
                        val deleteTarget = ThreadTarget(menuEnvId, menuThread.id)
                        DeleteThreadConfirmDialog(
                            threadTitle = menuThread.title.ifBlank { tr("Untitled conversation", "无标题对话") },
                            busy = state.busy,
                            onDismiss = { menuDeleteTarget = null },
                            onConfirm = {
                                menuDeleteTarget = null
                                onThreadAction(deleteTarget, ThreadAction.Delete, null)
                                if (settleLeavesConversation(ThreadAction.Delete, twoPane)) showThread = false
                            },
                        )
                    }
                }
                menuRenameTarget?.let { menuThread ->
                    if (menuEnvId != null) {
                        val renameTarget = ThreadTarget(menuEnvId, menuThread.id)
                        val writable = threadRowWritable(state, menuThread)
                        RenameThreadDialog(
                            title = menuRenameTitle,
                            onTitleChange = { menuRenameTitle = it },
                            enabled = writable,
                            onDismiss = { menuRenameTarget = null },
                        ) {
                            val nextTitle = menuRenameTitle
                            menuRenameTarget = null
                            onThreadAction(renameTarget, ThreadAction.Rename, nextTitle)
                        }
                    }
                }
                menuSnoozeTarget?.let { menuThread ->
                    if (menuEnvId != null) {
                        val snoozeTarget = ThreadTarget(menuEnvId, menuThread.id)
                        val configured = threadRowWritable(state, menuThread) && state.threadActionsConfigured
                        SnoozeDialog(
                            heading = tr("Snooze thread", "延后对话"),
                            enabled = configured,
                            onDismiss = { menuSnoozeTarget = null },
                        ) { until ->
                            onThreadAction(snoozeTarget, ThreadAction.Snooze, until)
                        }
                    }
                }
                val listEnvironment = state.environment?.id
                if (showPullRequestList && pullRequestList != null && listEnvironment != null && state.pullRequestsSupported) {
                    val listController = remember(pullRequestList, listEnvironment) { pullRequestList.open(listEnvironment) }
                    // Narrow inputs: the whole state changes with every streamed frame, these only when the list needs them.
                    val paneClient = remember(state.environment, state.connection, state.canWrite, state.pullRequestsSupported, state.pullRequestChecksSupported, state.canWriteSourceControl) {
                        com.tajchert.trefoil.ui.pr.pullRequestPaneClient(state)
                    }
                    com.tajchert.trefoil.ui.pr.PullRequestListHost(
                        controller = listController,
                        projects = state.projects,
                        connected = state.connection == ConnectionStatus.Connected,
                        paneClient = paneClient,
                        ui = pullRequests,
                        onClose = { pullRequestList.close(); showPullRequestList = false },
                    )
                }
                if (showIssueLinks && issueLinks.isNotEmpty()) ThreadIssueLinksSheet(issueLinks, onOpen = { showIssueLinks = false; openIssueDetail(it, canDock) }, onDismiss = { showIssueLinks = false },
                    onUnlink = if (state.connection == ConnectionStatus.Connected && state.canWriteThreads && state.issuesSupported) ({ link -> issues.onUnlinkIssue(link.key) }) else null,
                    unlinkEnabled = issues.linkPending == null)
                val visibleRecentSwitcher = recentSwitcher?.takeIf { it.shown }
                if (visibleRecentSwitcher != null) {
                    val threadsById = remember(state.threads) { state.threads.associateBy { it.id } }
                    val projectsById = remember(state.projects) { state.projects.associateBy { it.id } }
                    RecentThreadSwitcherOverlay(
                        switcher = visibleRecentSwitcher,
                        threadsById = threadsById,
                        projectsById = projectsById,
                        connection = state.connection,
                        onChoose = { index ->
                            val cur = recentSwitcher ?: return@RecentThreadSwitcherOverlay
                            val result = updateRecentSwitcher(cur, RecentSwitcherEvent.Choose(index))
                            recentSwitcher = result.state
                            result.switchTo?.let(switchRecentThread)
                        },
                        onDismiss = { recentSwitcher = null },
                    )
                }
                // Registered after drawer and route handlers so Back closes the quick switcher first.
                PlatformBackHandler(enabled = recentSwitcher != null) { recentSwitcher = null }
                if (commandPaletteOpen) {
                    val openMcpServers = LocalMcpSettings.current
                    val paletteHasActiveThread = draft == null && state.selectedThreadId != null && connected
                    val paletteOpenFiles: (() -> Unit)? = if (
                        paletteHasActiveThread &&
                        workspaceFiles != null &&
                        state.canReadFiles &&
                        selectedWorkspaceCwd != null
                    ) ({ showFiles = true }) else null
                    val paletteStartSideChat: ((String) -> Unit)? = if (
                        paletteHasActiveThread &&
                        sideChatsAvailable(state, draft != null)
                    ) ({ question ->
                        navigate(ShellDestination.Threads)
                        onClosePortBrowser()
                        showThread = true
                        sideChat.start(question)
                    }) else null
                    val paletteActions = CommandPaletteActions(
                        onFindInConversation = if (paletteHasActiveThread) ({
                            if (destination != ShellDestination.Threads) navigate(ShellDestination.Threads)
                            onClosePortBrowser()
                            showThread = true
                            conversationTriggers.requestOpenFind()
                        }) else null,
                        onExportMarkdown = if (paletteHasActiveThread && state.messages.isNotEmpty()) ({
                            if (destination != ShellDestination.Threads) navigate(ShellDestination.Threads)
                            onClosePortBrowser()
                            showThread = true
                            conversationTriggers.requestExportMarkdown()
                        }) else null,
                        onOpenChanges = if (paletteHasActiveThread && hasCheckpoints) ({ openChanges(null) }) else null,
                        onOpenFiles = paletteOpenFiles,
                        onOpenPullRequests = if (paletteHasActiveThread && hasPullRequests) openPullRequest else if (pullRequestsOpenable) ({ showPullRequestList = true }) else null,
                        onOpenIssues = if (issuesAvailable) ({ issueDetailOpen = false; navigate(ShellDestination.Issues) }) else null,
                        onStartSideChat = paletteStartSideChat,
                        onNewThread = if (navModel.entries.newThreadEnabled) ({ creatingProject = null; creating = true }) else null,
                        onNewThreadInProject = { projectId -> creatingProject = projectId; creating = true },
                        onOpenInbox = { navigate(ShellDestination.Inbox) },
                        onOpenScreens = if (entries.screens && entries.screensEnabled) shell.onScreens else null,
                        onOpenServers = if (entries.servers && entries.serversEnabled) shell.onDevServers else null,
                        onOpenUsage = if (entries.usage) shell.onUsage else null,
                        onOpenMcpServers = openMcpServers,
                        onOpenSettings = { navigate(ShellDestination.Settings) },
                        onOpenShortcuts = { shortcutsOpen = true },
                        onSelectThread = { targetId ->
                            if (split) listState.collapsed = false
                            navigate(ShellDestination.Threads)
                            onClosePortBrowser()
                            select(targetId)
                        },
                        onSwitchMachine = onNavSelectMachine,
                    )
                    CommandPaletteOverlay(
                        state = state,
                        savedEnvironments = pinnedSavedEnvironments,
                        hasActiveThread = paletteHasActiveThread,
                        actions = paletteActions,
                        onDismiss = { commandPaletteOpen = false },
                    )
                }
            }
            }
        }
        }
        }
        if (adding) AlertDialog(onDismissRequest = { adding = false }, title = { Text(tr("Add environment", "添加环境")) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { adding = false; sshConnecting = true }, modifier = Modifier.fillMaxWidth()) { Text(tr("Connect over SSH", "通过 SSH 连接")) }
                OutlinedButton(onClick = { adding = false; pairing = true }, modifier = Modifier.fillMaxWidth()) { Text(tr("Pair with link", "通过链接配对")) }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = { adding = false }) { Text(tr("Cancel", "取消")) } })
        if (sshConnecting || sshLogin != null) key(sshLogin?.savedEnvironmentId) {
            SshConnectionDialog(state.busy, sshLogin, { sshConnecting = false; submittedSsh = false; onCancelSsh() }, onSshKeyPickerActive, connectionAttempt.takeIf { it.kind == ConnectionKind.Ssh } ?: ConnectionAttempt()) {
                submittedSsh = true
                if (choosingEnvironment) navigate(ShellDestination.Threads)
                showThread = false
                onSshConnect(it)
            }
        }
        if (sshHostKey != null) SshHostKeyDialog(sshHostKey, onTrustSsh, onCancelSsh)
        if (pairing && !sshConnecting && sshLogin == null && sshHostKey == null) key(pairLink?.first) {
            PairDialog(state.busy, { pairing = false; submittedPair = false; onCancelSsh() }, connectionAttempt.takeIf { it.kind == ConnectionKind.Pairing } ?: ConnectionAttempt(), pairLink?.second.orEmpty()) { url, name, insecure -> submittedPair = true; onPair(url, name, insecure) }
        }
        if (shortcutsOpen) KeyboardShortcutsDialog { shortcutsOpen = false }
        if (swipeSettings) SwipeActionsDialog(swipeActions, onSwipeActionsChange) { swipeSettings = false }
        threadWriteReport?.let { report -> ThreadWriteReportDialog(report, onDismissThreadWriteReport) }
        // Start thread from an issue: once the replace question is settled the sheet opens on the issue's project (the user may change it).
        val issueStart = issues.startRequest
        LaunchedEffect(issueStart) { if (issueStart != null && !issueStart.askReplace) { creatingProject = issueStart.projectId; creating = true } }
        if (issueStart?.askReplace == true) AlertDialog(
            onDismissRequest = issues.onCancelStart, title = { Text(tr("Replace your draft?", "替换当前草稿？")) },
            text = { Text(tr("This project already has an unsent new-thread draft. Replace it with the issue's key, title and link, or keep it.", "该项目已有未发送的新建对话草稿。要替换为该议题的编号、标题和链接，还是保留当前草稿？")) },
            confirmButton = { TextButton(issues.onReplaceStartDraft) { Text(tr("Replace", "替换")) } },
            dismissButton = { TextButton(issues.onKeepStartDraft) { Text(tr("Keep current", "保留当前")) } },
        )
        // A rejected link after the launch: one explicit retry, never an automatic resend.
        val linkNotice = issues.linkNotice
        LaunchedEffect(linkNotice) {
            if (linkNotice != null) showIssueLinkNotice(snackbar, linkNotice, issues.onRetryIssueLink, issues.onDismissIssueLinkNotice)
        }
        // A share from another app: the sheet picks machine and project, fills that project's draft, then the new-thread sheet opens on it.
        IncomingShareHost(
            ui = incomingShare,
            state = state,
            savedEnvironments = savedEnvironments,
            onConnect = onConnect,
            composerDrafts = composerDrafts,
            onChosen = { projectId -> creatingProject = projectId; creating = true },
            canAttachImages = state.connection == ConnectionStatus.Connected && state.canWrite,
            onAttachImages = onAttachSharedImages,
        )
        AppUpdateLaunchHost(clientState = state)
        // A project added from the sheet is selected there (the sheet consumes it); with the sheet closed it opens on the project.
        val addedProject = projectAdd.state.added
        LaunchedEffect(addedProject) {
            if (addedProject == null) return@LaunchedEffect
            if (addedProject.environmentId != state.environment?.id) projectAdd.actions?.consumeAdded()
            else if (!creating) { creatingProject = addedProject.projectId; creating = true }
        }
        if (creating) {
            val creatingInboxUi = LocalInboxUi.current
            NewThreadSheet(
                state = state,
                dismiss = { creating = false; issues.onCancelStart() },
                start = { newDraft, prompt ->
                    seedPrompt = prompt.trim().takeIf { it.isNotEmpty() }
                    onStartDraft(newDraft); creating = false; showThread = true
                    // Started from an issue: leave the Issues destination for the new conversation.
                    if (issueStart != null) navigate(ShellDestination.Threads)
                },
                composerDrafts = composerDrafts,
                openProjectId = creatingProject,
                onSetModelFavorite = onSetModelFavorite,
                savedEnvironments = savedEnvironments,
                scopedMachineIds = creatingInboxUi.scopedMachineIds,
                machineStatuses = creatingInboxUi.aggregation.machines,
                onSwitchMachine = { target ->
                    creatingProject = null
                    if (creatingInboxUi.scopedMachineIds.isNotEmpty() && target.id !in creatingInboxUi.scopedMachineIds) {
                        creatingInboxUi.onSetScopedMachines(creatingInboxUi.scopedMachineIds + target.id)
                    }
                    onConnect(target)
                },
                projectAdd = projectAdd,
            )
        }
        // Composed after the new-thread sheet, so it sits on top of it.
        AddProjectSheet(state, projectAdd)
    }
}

@Composable
private fun TrefoilSecondaryRoute(
    route: SecondaryRoute,
    modifier: Modifier,
    state: ClientState,
    shellState: ClientState,
    usage: UsageUiState,
    usageTab: Int,
    usageOpenRequest: Pair<Long, com.tajchert.trefoil.widget.UsageWidgetTab>?,
    savedEnvironments: List<SavedEnvironment>,
    machineProbes: Map<String, MachineProbe>,
    machineEdits: MachineEdits?,
    shell: ShellActions,
    besideRail: Boolean,
    connected: Boolean,
    issueOpen: Boolean,
    animationsOff: Boolean,
    screenFullscreen: Boolean,
    appearance: ClientAppearanceSettings,
    settingsActions: SettingsActions,
    settingsSectionRequest: Pair<Int, SettingsSection>?,
    swipeActions: SwipeActions,
    onSwipeActionsChange: (SwipeActions) -> Unit,
    limitOrder: List<String>,
    onLimitOrderChange: ((List<String>) -> Unit)?,
    navigate: (ShellDestination) -> Unit,
    select: (String) -> Unit,
    onClosePortBrowser: () -> Unit,
    onRefreshUsage: () -> Unit,
    onUsageRange: (UsageRange) -> Unit,
    onRetryUsage: () -> Unit,
    onAnswerUsageAccess: (List<UsageAccessAnswer>) -> Unit,
    onReconnect: () -> Unit,
    signInRejection: String?,
    pairAgain: (() -> Unit)?,
    onConnect: (SavedEnvironment) -> Unit,
    onForget: (SavedEnvironment) -> Unit,
    onStartPairing: () -> Unit,
    onStartSsh: () -> Unit,
    onDisconnectMachine: () -> Unit,
    onAllowLocalNetworkHttp: (String, Boolean) -> Unit,
    devServersSurface: @Composable (Modifier) -> Unit,
    issueDetail: @Composable (Modifier) -> Unit,
    issueList: @Composable (Modifier) -> Unit,
    screensSurface: @Composable (Modifier) -> Unit,
) {
    val c = Tf.colors
    when (route) {
        SecondaryRoute.Inbox -> {
            val routeInboxUi = LocalInboxUi.current
            InboxRouteHost(
                inbox = routeInboxUi,
                state = state,
                besideRail = besideRail,
                connected = connected,
                onOpenLocalThread = { id -> navigate(ShellDestination.Threads); onClosePortBrowser(); select(id) },
                onLeave = { navigate(if (connected) ShellDestination.Threads else ShellDestination.Machines) },
                modifier = modifier.windowInsetsPadding(WindowInsets.systemBars),
            )
        }
        SecondaryRoute.Usage -> key(usageOpenRequest?.first) {
            UsageScreen(state, usage, if (besideRail) null else ({ navigate(ShellDestination.Threads) }), onRefreshUsage, onUsageRange, onRetryUsage,
                modifier.windowInsetsPadding(WindowInsets.systemBars), initialTab = usageTab, onAnswerAccess = onAnswerUsageAccess,
                limitOrder = limitOrder, onLimitOrderChange = onLimitOrderChange)
        }
        SecondaryRoute.Machines -> Column(modifier.statusBarsPadding()) {
            ConnectionBanner(shellState, onReconnect, signInRejection = signInRejection, pairAgain = pairAgain)
            MachinesScreen(state, savedEnvironments, { navigate(ShellDestination.Threads); onConnect(it) }, onForget, onStartPairing, onStartSsh,
                onDisconnectMachine,
                onBack = if (connected && !besideRail) ({ navigate(ShellDestination.Threads) }) else null,
                modifier = Modifier.weight(1f).navigationBarsPadding(), probes = machineProbes,
                onAllowLocalHttp = { environment, allowed -> onAllowLocalNetworkHttp(environment.id, allowed) }, onOpenUsage = shell.onUsage,
                machineEdits = machineEdits)
        }
        SecondaryRoute.DevServers -> Column(modifier.windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical))) {
            ConnectionBanner(shellState, onReconnect, signInRejection = signInRejection, pairAgain = pairAgain)
            devServersSurface(Modifier.weight(1f))
        }
        SecondaryRoute.Issues -> Column(modifier.windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical))) {
            ConnectionBanner(shellState, onReconnect, signInRejection = signInRejection, pairAgain = pairAgain)
            AnimatedContent(
                targetState = issueOpen,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    val motion = if (targetState) TransitionMotion.Push else TransitionMotion.Pop
                    contentTransformFor(motion, animationsOff, sharedBackdrop = c.hasBackdrop)
                },
                label = "issueDetailTransition",
            ) { open ->
                Box(Modifier.fillMaxSize().background(c.screenBg)) {
                    if (open) issueDetail(Modifier.fillMaxSize()) else issueList(Modifier.fillMaxSize())
                }
            }
        }
        SecondaryRoute.Screens -> Column(modifier.then(if (screenFullscreen) Modifier else Modifier.windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical)))) {
            if (!screenFullscreen) ConnectionBanner(shellState, onReconnect, signInRejection = signInRejection, pairAgain = pairAgain)
            screensSurface(Modifier.weight(1f))
        }
        SecondaryRoute.Settings -> {
            val routeInboxUi = LocalInboxUi.current
            SettingsScreen(
                state = state,
                appearance = appearance,
                actions = remember(settingsActions, state.environment?.id, routeInboxUi) {
                    settingsActions.copy(
                        onOpenArchivedThread = { targetEnvId, threadId ->
                            navigate(ShellDestination.Threads)
                            onClosePortBrowser()
                            if (targetEnvId == state.environment?.id) {
                                select(threadId)
                            } else {
                                routeInboxUi.onOpenEntry(targetEnvId, threadId)
                            }
                        },
                    )
                },
                onBack = { navigate(if (connected) ShellDestination.Threads else ShellDestination.Machines) },
                showBack = !besideRail,
                openSectionRequest = settingsSectionRequest,
                modifier = modifier.windowInsetsPadding(WindowInsets.systemBars),
                swipeActions = swipeActions,
                onSwipeActionsChange = onSwipeActionsChange,
            )
        }
    }
}

/** Header entry point for the Agents sheet: people icon plus the pill label, for example "2/5". */
@Composable
private fun OpenedThreadEffect(
    openedThread: OpenThreadRequest?,
    latestState: () -> ClientState,
    onReady: () -> Unit,
    onConsumed: () -> Unit,
) {
    LaunchedEffect(openedThread) {
        val opened = openedThread ?: return@LaunchedEffect
        val selected = withTimeoutOrNull(OPENED_THREAD_WAIT_MS) {
            snapshotFlow {
                val cur = latestState()
                cur.environment?.id == opened.environmentId && cur.selectedThreadId == opened.threadId
            }.first { it }
        } != null
        if (selected) onReady()
        onConsumed()
    }
}

private fun isChildSideThreadOfSelected(state: ClientState, id: String): Boolean {
    val child = state.threads.firstOrNull { it.id == id }
    return (child?.sideThreadKind() != null && child.parentThreadId == state.selectedThreadId) ||
        state.subagents.any { it.childThreadId == id && (it.threadId == state.selectedThreadId || it.threadId.isBlank()) }
}

@Composable
internal fun AgentsChip(pill: SubagentPill, onClick: () -> Unit) {
    val c = Tf.colors
    val needsAttention = pill.attentionCount > 0
    Surface(
        onClick = onClick,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = if (needsAttention) c.amberSoft else c.s2,
        contentColor = if (needsAttention) c.amber else c.text,
        border = if (needsAttention) androidx.compose.foundation.BorderStroke(1.dp, c.amber.copy(alpha = 0.55f)) else null,
        modifier = Modifier.padding(end = 2.dp).focusRing(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).handPointer().semantics { contentDescription = pill.accessibilityLabel; role = Role.Button },
    ) {
        Row(Modifier.height(32.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(if (needsAttention && pill.hasSecretRequest) TfIcons.Lock else TfIcons.Agents, null, Modifier.size(16.dp), tint = if (needsAttention) c.amber else c.text)
            Text(localizedSubagentPillLabel(pill.label), style = TrefoilType.meta.copy(color = if (needsAttention) c.amber else c.text), maxLines = 1)
        }
    }
}

/**
 * Projects [HandoffUi] down to the currently open thread and the environment ids it actually references
 * (T3 Code #53004): unrelated hosts' renames, connection churn, or other threads' handoff state never produce
 * a new [HandoffUi] instance for [Conversation], preventing unnecessary recomposition of open messages.
 */
@Composable
private fun rememberConversationHandoffUi(
    handoff: HandoffUi,
    state: ClientState,
    threadId: String?,
    onManagePeerLinks: (() -> Unit)? = null,
): HandoffUi {
    val latestHandoff by rememberUpdatedState(handoff)
    val latestOnManagePeerLinks by rememberUpdatedState(onManagePeerLinks)
    val sheetOpenForThread = threadId != null && handoff.sheetThreadId == threadId
    val hasHandoffRequest = remember(state.activities) { state.activities.any { it.handoffRequest != null } }
    val selectedHandoff = state.selectedHandoff
    val threadAdoption = handoff.adoption?.takeIf { it.threadId == threadId }
    val threadOptions = remember(handoff.options, threadId) {
        if (threadId == null) emptyMap()
        else handoff.options[threadId]?.let { mapOf(threadId to it) }.orEmpty()
    }
    val threadBusy = remember(handoff.busy, threadId) {
        if (threadId == null) emptySet()
        else handoff.busy.filterTo(HashSet()) { it == "thread:$threadId" || it.startsWith("request:$threadId:") }
    }
    val envIdsMemo = remember(threadId) { ReferencedEnvIdsMemo() }
    val referencedEnvIds = remember(state.messages, selectedHandoff?.environmentId, threadAdoption?.environmentId, sheetOpenForThread, hasHandoffRequest, envIdsMemo) {
        if (sheetOpenForThread || hasHandoffRequest) null
        else envIdsMemo.resolve(state.messages, selectedHandoff?.environmentId, threadAdoption?.environmentId)
    }
    val relevantMachineNames = remember(handoff.machineNames, referencedEnvIds) {
        when {
            referencedEnvIds == null -> handoff.machineNames
            referencedEnvIds.isEmpty() -> emptyMap()
            else -> buildMap {
                for (id in referencedEnvIds) {
                    handoff.machineNames[id]?.let { put(id, it) }
                }
            }
        }
    }
    val canMove = handoff.canMove
    val blockedReason = handoff.blockedReason
    val sheetThreadId = if (sheetOpenForThread) threadId else null
    val sheetError = if (sheetOpenForThread) handoff.sheetError else null
    val canAdopt = if (threadAdoption != null) handoff.canAdopt else false
    val adoptBlockedReason = if (threadAdoption != null) handoff.adoptBlockedReason else null
    return remember(
        canMove,
        blockedReason,
        threadOptions,
        threadBusy,
        relevantMachineNames,
        sheetThreadId,
        sheetError,
        threadAdoption,
        canAdopt,
        adoptBlockedReason,
    ) {
        HandoffUi(
            canMove = canMove,
            blockedReason = blockedReason,
            options = threadOptions,
            busy = threadBusy,
            machineNames = relevantMachineNames,
            onLoadOptions = { id -> latestHandoff.onLoadOptions(id) },
            onStart = { tid, envId, projId, itemId -> latestHandoff.onStart(tid, envId, projId, itemId) },
            onCancel = { tid, itemId -> latestHandoff.onCancel(tid, itemId) },
            onOpenThere = { envId, tid -> latestHandoff.onOpenThere(envId, tid) },
            onContinueElsewhere = { latestHandoff.onContinueElsewhere() },
            sheetThreadId = sheetThreadId,
            sheetError = sheetError,
            onCloseSheet = { latestHandoff.onCloseSheet() },
            adoption = threadAdoption,
            canAdopt = canAdopt,
            adoptBlockedReason = adoptBlockedReason,
            onAdopt = { envId, tid -> latestHandoff.onAdopt(envId, tid) },
            onManagePeerLinks = if (onManagePeerLinks != null) ({ latestOnManagePeerLinks?.invoke() }) else null,
        )
    }
}

@Composable
private fun ProvideSendMoveOnLocal(
    needsYouThreads: List<ThreadSummary>,
    openThreadId: String?,
    currentEnvironmentId: String?,
    openAttention: (String) -> Unit,
    uiScope: kotlinx.coroutines.CoroutineScope,
    snackbar: SnackbarHostState,
    content: @Composable () -> Unit,
) {
    val inboxUi = LocalInboxUi.current
    val sendMoveOnUi = rememberSendMoveOnUi(
        needsYouThreads = needsYouThreads,
        openThreadId = openThreadId,
        aggregation = inboxUi.aggregation,
        currentEnvironmentId = currentEnvironmentId,
        openAttention = openAttention,
        openRemoteEntry = inboxUi.onOpenEntry,
        uiScope = uiScope,
        snackbar = snackbar,
    )
    CompositionLocalProvider(LocalSendMoveOn provides sendMoveOnUi, content = content)
}

@Composable
private fun rememberSendMoveOnUi(
    needsYouThreads: List<ThreadSummary>,
    openThreadId: String?,
    aggregation: InboxAggregationResult,
    currentEnvironmentId: String?,
    openAttention: (String) -> Unit,
    openRemoteEntry: (String, String) -> Unit,
    uiScope: kotlinx.coroutines.CoroutineScope,
    snackbar: SnackbarHostState,
): SendMoveOnUi {
    // Isolate open messages from unrelated host inbox refreshes (T3 Code #53004):
    // LocalSendMoveOn is a staticCompositionLocalOf, so keep the provided instance stable unless `hasNext` flips.
    val hasLocalNext = remember(needsYouThreads, openThreadId) {
        nextNeedsYouId(needsYouThreads.map { it.id }, openThreadId) != null
    }
    val hasRemoteNext = remember(aggregation, currentEnvironmentId) {
        aggregation.entriesFor(InboxFilter.NeedsYou).any { it.environmentId != currentEnvironmentId }
    }
    val hasNext = hasLocalNext || hasRemoteNext
    val latestNeedsYouThreads by rememberUpdatedState(needsYouThreads)
    val latestOpenThreadId by rememberUpdatedState(openThreadId)
    val latestAggregation by rememberUpdatedState(aggregation)
    val latestCurrentEnvironmentId by rememberUpdatedState(currentEnvironmentId)
    val latestOpenAttention by rememberUpdatedState(openAttention)
    val latestOpenRemoteEntry by rememberUpdatedState(openRemoteEntry)
    val onMoveNext = remember(uiScope, snackbar) {
        {
            handleMoveToNextNeedsYou(
                needsYouThreads = latestNeedsYouThreads,
                openThreadId = latestOpenThreadId,
                aggregation = latestAggregation,
                currentEnvironmentId = latestCurrentEnvironmentId,
                openAttention = latestOpenAttention,
                openRemoteEntry = latestOpenRemoteEntry,
                uiScope = uiScope,
                snackbar = snackbar,
            )
        }
    }
    return remember(hasNext, onMoveNext) {
        SendMoveOnUi(hasNext = hasNext, onMoveNext = onMoveNext)
    }
}

/** Reuses the previous [ClientState] shell instance when transcript-only fields change during streaming. */
private class ThreadListViewMemo {
    private var source: ClientState? = null
    private var view: ClientState? = null

    fun get(state: ClientState): ClientState {
        if (source === state) return view!!
        val next = state.threadListView()
        val prev = view
        source = state
        if (prev != null && prev == next) return prev
        view = next
        return next
    }
}

/** Incrementally scans appended transcript messages for move/handoff environment IDs in O(1) during streaming tokens. */
private class ReferencedEnvIdsMemo {
    private var firstMessageId: String? = null
    private var lastMessageId: String? = null
    private var lastScannedSize: Int = 0
    private var selectedHandoffEnvId: String? = null
    private var threadAdoptionEnvId: String? = null
    private var scannedMessageEnvIds: Set<String> = emptySet()
    private var combinedEnvIds: Set<String> = emptySet()

    fun resolve(
        messages: List<com.tajchert.trefoil.core.model.ConversationMessage>,
        selectedHandoffEnvId: String?,
        threadAdoptionEnvId: String?,
    ): Set<String> {
        val size = messages.size
        val firstId = messages.firstOrNull()?.id
        val lastId = messages.lastOrNull()?.id
        val canReuse = size >= lastScannedSize &&
            firstId == firstMessageId &&
            !(size == lastScannedSize && lastId != lastMessageId)
        val msgEnvIds = if (!canReuse) {
            val fresh = HashSet<String>()
            for (i in 0 until size) {
                val msg = messages[i]
                if (msg.role == "user" && isThreadMoveMessage(msg.id, msg.linkedSender)) {
                    msg.linkedSenderEnvironmentId?.let(fresh::add)
                }
            }
            if (fresh.isEmpty()) emptySet() else fresh
        } else if (size == lastScannedSize) {
            scannedMessageEnvIds
        } else {
            var updated: HashSet<String>? = null
            for (i in lastScannedSize until size) {
                val msg = messages[i]
                if (msg.role == "user" && isThreadMoveMessage(msg.id, msg.linkedSender)) {
                    val envId = msg.linkedSenderEnvironmentId ?: continue
                    if (envId !in scannedMessageEnvIds) {
                        val set = updated ?: HashSet(scannedMessageEnvIds).also { updated = it }
                        set.add(envId)
                    }
                }
            }
            updated ?: scannedMessageEnvIds
        }
        firstMessageId = firstId
        lastMessageId = lastId
        lastScannedSize = size
        if (msgEnvIds === scannedMessageEnvIds &&
            selectedHandoffEnvId == this.selectedHandoffEnvId &&
            threadAdoptionEnvId == this.threadAdoptionEnvId
        ) {
            return combinedEnvIds
        }
        val nextCombined = buildSet {
            selectedHandoffEnvId?.let(::add)
            threadAdoptionEnvId?.let(::add)
            addAll(msgEnvIds)
        }
        val stableCombined = if (nextCombined == combinedEnvIds) combinedEnvIds else nextCombined
        scannedMessageEnvIds = msgEnvIds
        this.selectedHandoffEnvId = selectedHandoffEnvId
        this.threadAdoptionEnvId = threadAdoptionEnvId
        combinedEnvIds = stableCombined
        return stableCombined
    }
}

private fun handleMoveToNextNeedsYou(
    needsYouThreads: List<ThreadSummary>,
    openThreadId: String?,
    aggregation: InboxAggregationResult,
    currentEnvironmentId: String?,
    openAttention: (String) -> Unit,
    openRemoteEntry: (String, String) -> Unit,
    uiScope: kotlinx.coroutines.CoroutineScope,
    snackbar: SnackbarHostState,
) {
    val localNext = nextNeedsYouId(needsYouThreads.map { it.id }, openThreadId)
    if (localNext != null) {
        openAttention(localNext)
        return
    }
    val remoteNext = aggregation.entriesFor(InboxFilter.NeedsYou).firstOrNull { it.environmentId != currentEnvironmentId }
    uiScope.launch {
        if (remoteNext != null) {
            val res = snackbar.showSnackbar(
                message = l10n(
                    "Sent. ${remoteNext.environmentName} needs you: ${remoteNext.title}",
                    "已发送。${remoteNext.environmentName} 有待处理：${remoteNext.title}",
                ),
                actionLabel = l10n("Open", "打开"),
                duration = SnackbarDuration.Short,
            )
            if (res == SnackbarResult.ActionPerformed) {
                openRemoteEntry(remoteNext.environmentId, remoteNext.threadId)
            }
        } else {
            snackbar.showSnackbar(
                message = l10n("Sent. No other threads need you.", "已发送，暂无其他待处理对话。"),
                duration = SnackbarDuration.Short,
            )
        }
    }
}
