package com.tajchert.trefoil

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.addproject.AddProjectController
import com.tajchert.trefoil.ui.AttachmentUploadProgress
import com.tajchert.trefoil.ui.ComposerSubmission
import com.tajchert.trefoil.ui.PendingComposerAttachment
import com.tajchert.trefoil.ui.SendOutcome
import com.tajchert.trefoil.ui.SwipeAction
import com.tajchert.trefoil.ui.SwipeActions
import com.tajchert.trefoil.ui.ThreadIconSpec
import com.tajchert.trefoil.ui.decodeThreadIconSpec
import com.tajchert.trefoil.ui.encodeThreadIconSpec
import com.tajchert.trefoil.ui.isChineseLocale
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.readDocumentAttachment
import com.tajchert.trefoil.ui.readSharedImageAttachment
import com.tajchert.trefoil.ui.threadIconKey
import com.tajchert.trefoil.ui.threadWriteReport
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.SideChatResult
import com.tajchert.trefoil.ui.SideChatState
import com.tajchert.trefoil.ui.ForkGuard
import com.tajchert.trefoil.ui.QueueOperationGuard
import com.tajchert.trefoil.ui.StopGuard
import com.tajchert.trefoil.ui.decodeLimitOrder
import com.tajchert.trefoil.ui.encodeLimitOrder
import com.tajchert.trefoil.ui.diff.ChangesScrollMemory
import com.tajchert.trefoil.ui.pr.PullRequestCommentDrafts
import com.tajchert.trefoil.ui.pr.PullRequestSender
import com.tajchert.trefoil.ui.queueSignature
import com.tajchert.trefoil.ui.stopKey
import com.tajchert.trefoil.core.session.ActiveClientSlot
import com.tajchert.trefoil.core.session.CommandNotSent
import com.tajchert.trefoil.core.session.EnvironmentProbe
import com.tajchert.trefoil.core.session.EnvironmentTokenRenewer
import com.tajchert.trefoil.core.session.InboxSshEndpoint
import com.tajchert.trefoil.core.session.LiveClientHandle
import com.tajchert.trefoil.core.session.MultiMachineInboxController
import com.tajchert.trefoil.core.session.ServerRejected
import com.tajchert.trefoil.core.session.T3Client
import com.tajchert.trefoil.core.session.CachedShell
import com.tajchert.trefoil.core.session.ShellCacheStore
import com.tajchert.trefoil.core.session.ShellCacheTicket
import com.tajchert.trefoil.core.session.ShellCacheWriter
import com.tajchert.trefoil.core.session.ThreadDiskCache
import com.tajchert.trefoil.core.session.ThreadDiskStore
import com.tajchert.trefoil.core.session.ThreadWrite
import com.tajchert.trefoil.core.session.withTokenOf
import com.tajchert.trefoil.core.session.ComposerDraft
import com.tajchert.trefoil.core.session.ComposerDraftDiscard
import com.tajchert.trefoil.core.session.ComposerDraftKey
import com.tajchert.trefoil.core.session.ComposerDraftStore
import com.tajchert.trefoil.core.session.IssueLinkNotice
import com.tajchert.trefoil.core.session.FilesystemBrowseResult
import com.tajchert.trefoil.core.session.ProjectEntryMatch
import com.tajchert.trefoil.core.session.RollbackTarget
import com.tajchert.trefoil.core.session.ThreadDraftController
import com.tajchert.trefoil.core.session.ThreadSearchHit
import com.tajchert.trefoil.core.session.UNCERTAIN_MESSAGE
import com.tajchert.trefoil.core.ssh.SshHostKeyException
import com.tajchert.trefoil.core.ssh.SshConnectionException
import com.tajchert.trefoil.core.ssh.SshTunnel
import com.tajchert.trefoil.core.ssh.SshTunnelConnector
import com.tajchert.trefoil.keepalive.ConnectionKeepAlive
import com.tajchert.trefoil.notifications.AgentAlertDriver
import com.tajchert.trefoil.notifications.AgentAlertNotifier
import com.tajchert.trefoil.notifications.OpenThreadRequest
import com.tajchert.trefoil.notifications.shellFresh
import com.tajchert.trefoil.security.EncryptedThreadSnapshotStore
import com.tajchert.trefoil.security.DeviceDpopKey
import com.tajchert.trefoil.security.ComposerDraftFileStore
import com.tajchert.trefoil.security.EnvironmentStore
import com.tajchert.trefoil.security.EnvironmentWrites
import com.tajchert.trefoil.security.EnvironmentVault
import com.tajchert.trefoil.security.EncryptedShellCacheStore
import com.tajchert.trefoil.security.EncryptedThreadDiskStore
import com.tajchert.trefoil.security.RecentSearchStore
import com.tajchert.trefoil.share.IncomingShare
import com.tajchert.trefoil.share.IncomingShareController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

internal const val BACKGROUND_CONNECTION_GRACE_MS = 60_000L
internal const val WATCH_BACKGROUND_CONNECTION_GRACE_MS = 15_000L
internal const val RETAINED_CONNECTION_FRESHNESS_MS = 20_000L
/** A resume re-reads the thread list only after at least this long in the background (not rotation or a quick switch). */
internal const val RESUME_SHELL_REFRESH_MIN_BACKGROUND_MS = 30_000L
/**
 * This install's `server.reportClientActivity` id, T3 mobile's `mobile-<device id>`: a random id made once and kept in
 * plain preferences (it identifies no account and grants nothing).
 */
internal fun clientActivityId(application: Application): String {
    val prefs = application.getSharedPreferences("trefoil.ui", android.content.Context.MODE_PRIVATE)
    prefs.getString(CLIENT_ACTIVITY_ID_KEY, null)?.let { return it }
    return "mobile-${UUID.randomUUID()}".also { prefs.edit().putString(CLIENT_ACTIVITY_ID_KEY, it).apply() }
}
private const val CLIENT_ACTIVITY_ID_KEY = "client_activity_id"
/** Waits before each automatic reconnect attempt after an unexpected drop; one episode per drop. */
internal val AUTO_RECONNECT_BACKOFF_MS = listOf(300L, 2_000L, 5_000L, 15_000L)
/** After a default-network change, the live connection must answer a ping within this or it is dropped and reconnected. */
internal const val LINK_CHECK_TIMEOUT_MS = 4_000L
/** On resume, a retained socket silent for longer than this is probed ([TrefoilClient.verifyResumedLink]); one that just spoke is alive. */
internal const val RESUME_PROBE_AFTER_MS = 2_000L
/** Most dismissed prompt suggestion keys kept in memory; the oldest go first. */
internal const val MAX_DISMISSED_SUGGESTIONS = 200

internal data class ThreadReadUiState(
    val watermarks: Map<String, Long> = emptyMap(),
    val recentPromotions: Map<String, Long> = emptyMap(),
)

class TrefoilViewModel internal constructor(
    application: Application,
    private val vault: EnvironmentStore,
    /** Process-wide ([AppHttp]): the client, the renewer and the probe share its connection pool. */
    http: OkHttpClient = AppHttp.client,
    /** Encrypted on-device shell rows per machine; replaced only by tests. */
    private val shellCache: ShellCacheStore = EncryptedShellCacheStore.get(application),
    /** Encrypted on-device copies of opened threads; replaced only by tests. */
    threadDiskStore: ThreadDiskStore = EncryptedThreadDiskStore.get(application),
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, EnvironmentVault(application))
    /** One renewer for the client and the probe, so DPoP renewals of a machine are serialized and land in the vault. */
    private val tokens = EnvironmentTokenRenewer(DeviceDpopKey::loadOrCreate, http = http, storeRenewed = { renewed, replaces -> saveRenewedToken(renewed, replaces) })
    /**
     * Opened threads written to [threadDiskStore] off the main thread, debounced per thread, for saved machines only.
     * Shared across [ActiveClientSlot.swap] so hot-swapping pooled clients keeps one cohesive cache lifecycle.
     */
    private val threadDiskCache = ThreadDiskCache(
        threadDiskStore,
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        persistable = { id -> _environments.value.any { it.id == id } },
    )
    private val clientSlot = ActiveClientSlot(viewModelScope) { childScope ->
        T3Client(childScope, tokens = tokens, http = http, clientActivityId = clientActivityId(application), threadDiskCache = threadDiskCache)
    }
    // Backing field kept for reflective unit tests; runtime reads always resolve through clientSlot.
    @Volatile private var client: T3Client = clientSlot.client
        get() = clientSlot.client
    /** Shell re-reads (pull-to-refresh, resume catch-up) go through this; replaced only by tests. */
    internal var shellReads: TrefoilClient = clientSlot
    val usageController = UsageController(viewModelScope, { client }, onReport = {
        try { widgetSync.report(it) } catch (e: CancellationException) { throw e } catch (_: Exception) { /* Widget storage must not fail app reads. */ }
    })
    val usage = usageController.state
    init {
        viewModelScope.launch {
            clientSlot.state.map { it.environment?.id }.distinctUntilChanged().collect { usageController.reset() }
        }
    }
    /** Issue list and detail (memory only). Both reset with the environment; `syncLive` follows the connection and the capabilities. */
    val issuesController = IssuesController(viewModelScope, { client }, { client.state.value })
    val issueDetailController = IssueDetailController(viewModelScope, { client }, { client.state.value })
    val issues = issuesController.state
    val issueDetail = issueDetailController.state
    /** Link and unlink of the selected thread, sent once each (never replayed); the notice carries a rejection or an uncertain outcome. */
    private val issueLinkController = IssueLinkController(viewModelScope, { client }, { _notice.value = it },
        { issueDetailController.refreshLinkedThreads() }, track = { block -> mutationsInFlight.tracked { block() } })
    val issueLinkPending = issueLinkController.pending
    /** Start thread from an issue: prefills the project's new-thread draft and carries the link into the draft (see [IssueStartController]). */
    private val issueStartController = IssueStartController(viewModelScope, { client.state.value },
        { key -> composerDraftStore.get(key)?.text }, { key, text -> composerDraftStore.updateText(key, text) }, { composerDraftStore.awaitLoaded() })
    val issueStart = issueStartController.request
    /** The validated Android share (text, links, images) waiting for a machine and project; memory only. */
    val incomingShares = IncomingShareController<IncomingShare>()
    fun startThreadFromIssue(environmentId: String?, summary: IssueSummary?) = issueStartController.start(environmentId, summary)
    fun replaceIssueStartDraft() = issueStartController.replace()
    fun keepIssueStartDraft() = issueStartController.keep()
    fun cancelIssueStart() = issueStartController.cancel()
    fun linkIssue(link: ThreadIssueLink) = issueLinkController.link(link)
    fun unlinkIssue(key: IssueKey) = issueLinkController.unlink(key)
    init {
        viewModelScope.launch {
            clientSlot.state.map { it.environment?.id }.distinctUntilChanged().collect { issuesController.reset(); issueDetailController.reset(); issueStartController.cancel() }
        }
        viewModelScope.launch {
            clientSlot.state.map { Triple(it.connection, it.issuesSupported, it.issueLinkedThreadsSupported) }.distinctUntilChanged().collect { (connection, issues, _) ->
                // The same machine coming back without issue support: nothing held for it may be shown or reused.
                if (connection == ConnectionStatus.Connected && !issues) { issuesController.reset(); issueDetailController.reset() }
                issuesController.syncLive(); issueDetailController.syncLive()
            }
        }
    }
    /** Selects a thread linked from an issue, only inside its own environment; false when it is gone or cannot be opened. */
    suspend fun openIssueThread(environmentId: String, threadId: String): Boolean {
        selectThreadIntentSeq.incrementAndGet()
        selectThreadJob?.cancel()
        dropPendingOpen()
        clearDraft()
        return try { client.selectThreadIn(environmentId, threadId) } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
    }
    val screenSessions = com.tajchert.trefoil.ui.screens.ScreenSessionCoordinator(viewModelScope, clientSlot)
    private val watchHardwareDevice = com.tajchert.trefoil.watch.isWatchHardware(application)
    val fileDownloads = com.tajchert.trefoil.downloads.FileDownloadCoordinator(
        viewModelScope,
        clientSlot,
        com.tajchert.trefoil.downloads.MediaStoreDownloadStore(application),
        imageMaxEdgePx = if (watchHardwareDevice) 640 else com.tajchert.trefoil.downloads.InlineImageLoader.MAX_EDGE_PX,
        imageCacheBytes = if (watchHardwareDevice) 8 * 1024 * 1024 else 32 * 1024 * 1024,
    )
    val workspaceFiles = com.tajchert.trefoil.ui.files.WorkspaceFilesCoordinator(viewModelScope, clientSlot)
    val pullRequestList = com.tajchert.trefoil.ui.pr.PullRequestListCoordinator(viewModelScope, clientSlot)
    val serverMaintenance: StateFlow<ServerMaintenance?> = clientSlot.serverMaintenance
    private val connector = SshTunnelConnector()
    private val vaultMutex = Mutex()
    private val connectionMutex = Mutex()
    val state = clientSlot.state
    private val _environments = MutableStateFlow<List<SavedEnvironment>>(emptyList())
    val environments = _environments.asStateFlow()
    private val widgetSync = com.tajchert.trefoil.widget.UsageWidgetSync(
        application,
        viewModelScope,
        clientSlot,
        environments,
        hostKeysProvider = { awaitHostKeys() },
    )
    private val _notice = MutableStateFlow<String?>(null)
    val notice = _notice.asStateFlow()
    /** Dev-server forwards and the in-app tunnel browser; failures surface as [notice] like other actions. */
    /** Elapsed real time including deep sleep, for the cap on forwards held for an external browser; replaced in tests. */
    internal var forwardClock: () -> Long = android.os.SystemClock::elapsedRealtime
    val portForwards = com.tajchert.trefoil.ui.ports.PortForwardCoordinator(viewModelScope, clientSlot,
        onExternalForwardsChanged = { checkKeepAlive() }, clock = { forwardClock() }) { _notice.value = it }
    /**
     * The device has no app that could open a forwarded dev server. Nothing new is held; a hold from an earlier open of
     * the same forward stays as it was, since that listener and its tab still work.
     */
    fun externalOpenFailed() { _notice.value = "No browser found to open the dev server." }
    private val _working = MutableStateFlow(false)
    val working = _working.asStateFlow()
    /**
     * What the UI shows: [state] with this view model's overlays (a [notice] as the error, local [working] as busy).
     * The same instance as [state] while neither applies.
     */
    val uiState: StateFlow<ClientState> = combine(state, notice, working, ::withUiOverlays)
        .stateIn(viewModelScope, SharingStarted.Eagerly, withUiOverlays(state.value, notice.value, working.value))
    private val _isRefreshing = MutableStateFlow(false)
    /** True while a [refresh] the user asked for runs (pull-to-refresh indicator); silent resume refreshes never set it. */
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()
    private val _connectionAttempt = MutableStateFlow(ConnectionAttempt())
    val connectionAttempt = _connectionAttempt.asStateFlow()
    /** Mutations started here or by [drafts] that have not settled; a route switch waits for zero. */
    private val mutationsInFlight = AtomicInteger()
    /** Process-wide: its load and final write outlive this view model, and every screen shares one map and write queue. */
    private val composerDraftStore = ComposerDraftFileStore.get(application)
    /** Local unsent composer text with content, per thread reply and per (environment, project) new thread; never synced. */
    val composerDrafts: StateFlow<Map<ComposerDraftKey, ComposerDraft>> = composerDraftStore.drafts
    /** False until the stored drafts are loaded; editors must not write before. */
    val composerDraftsLoaded: StateFlow<Boolean> = composerDraftStore.loaded
    /** NewThread drafts, including settings-only ones; unchanged while only replies are typed. */
    val newThreadComposerDrafts: StateFlow<Map<ComposerDraftKey, ComposerDraft>> = composerDraftStore.records
        .map { all -> all.filterKeys { it is ComposerDraftKey.NewThread } }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    private val replyPreviewCache = java.util.concurrent.ConcurrentHashMap<ComposerDraftKey, Pair<String, String>>()
    /** Reply drafts with content reduced to their first line (the thread-row preview); unchanged while typing past it. */
    val replyDraftPreviews: StateFlow<Map<ComposerDraftKey, ComposerDraft>> = composerDraftStore.drafts
        .map { all ->
            val out = LinkedHashMap<ComposerDraftKey, ComposerDraft>()
            for ((key, d) in all) {
                if (key !is ComposerDraftKey.Reply) continue
                val cached = replyPreviewCache[key]
                val preview = if (cached != null && cached.first == d.text) {
                    cached.second
                } else {
                    val computed = pastedSecretReferencesToNames(assistantCitationsToPlainText(d.text))
                        .lineSequence()
                        .map { it.trim() }
                        .firstOrNull { it.isNotEmpty() }
                        .orEmpty()
                    replyPreviewCache[key] = d.text to computed
                    computed
                }
                if (preview.isNotEmpty()) {
                    out[key] = d.copy(text = preview, updatedAtMillis = 0)
                }
            }
            replyPreviewCache.keys.retainAll(out.keys)
            out
        }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    /** The client every composer send goes through: it counts the mutation and clears the accepted reply's draft. */
    private val composerClient = ComposerDraftSettlingClient(MutationTrackingClient(clientSlot, mutationsInFlight), composerDraftStore)
    private val drafts = ThreadDraftController(viewModelScope, composerClient) { _notice.value = it }
    private val _sendOutcomes = MutableStateFlow<Map<String, SendOutcome>>(emptyMap())
    /**
     * Outcome of every composer submission on an existing thread, by submission id. Kept until the composer that made it
     * consumes it, so a composer that was closed meanwhile (and restored later) still settles its own send, and only that one.
     */
    internal val sendOutcomes: StateFlow<Map<String, SendOutcome>> = _sendOutcomes.asStateFlow()
    internal fun consumeSendOutcome(id: String) = _sendOutcomes.update { it - id }
    private val _sendsInFlight = MutableStateFlow<Set<String>>(emptySet())
    /**
     * Submissions of this process still waiting for their outcome. A composer restored after process death holds an id
     * that is in neither this set nor [sendOutcomes]: that send is lost, and the composer settles it as failed.
     */
    internal val sendsInFlight: StateFlow<Set<String>> = _sendsInFlight.asStateFlow()
    private val _dismissedPromptSuggestions = MutableStateFlow<Set<String>>(emptySet())
    /**
     * Prompt suggestions dismissed in this process, as [promptSuggestionKey] (environment and run). Kept here so a dismissal survives
     * leaving and reopening the thread; in memory only, since a suggestion is not persisted by the server either.
     */
    internal val dismissedPromptSuggestions: StateFlow<Set<String>> = _dismissedPromptSuggestions.asStateFlow()
    internal fun dismissPromptSuggestion(key: String) = _dismissedPromptSuggestions.update { (it + key).toList().takeLast(MAX_DISMISSED_SUGGESTIONS).toSet() }
    private val stopGuard = StopGuard(android.os.SystemClock::elapsedRealtime)
    /** Threads (see [stopKey]) whose Stop is in flight; each is held until the thread has nothing left to stop, or 10 s. */
    internal val stopPending: StateFlow<Set<String>> = stopGuard.pending
    private val queueGuard = QueueOperationGuard(StopGuard(android.os.SystemClock::elapsedRealtime))
    /** Threads (see [stopKey]) with a queue operation in flight; the queue strip disables its controls for them. */
    internal val queueOperationPending: StateFlow<Set<String>> = queueGuard.pending
    /** Keys whose latest queue operation is a Resume; paired with [queueGuard.pending] via [resumePending]. */
    private val resumeKeys = MutableStateFlow(emptySet<String>())
    private fun resuming(key: String) = key in resumeKeys.value && key in queueGuard.pending.value
    /** The part of [queueOperationPending] that is a Resume: the composer holds its sends for it, so two messages never race. */
    internal val resumePending: StateFlow<Set<String>> =
        combine(queueGuard.pending, resumeKeys) { pending, resumes -> pending intersect resumes }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    /** Unsent new conversation; while non-null the UI shows the draft instead of the selected thread. */
    val draft: StateFlow<ThreadDraft?> = drafts.draft
    /** "Thread started; the issue was not linked": its action sends one new explicit link, never an automatic resend. */
    val issueLinkNotice: StateFlow<IssueLinkNotice?> = drafts.issueLinkNotice
    fun retryIssueLink() = drafts.retryIssueLink()
    fun dismissIssueLinkNotice() = drafts.dismissIssueLinkNotice()
    /** Emits once for every send (draft or thread) that did not deliver; the composer must leave its pending state. */
    val sendFailed: SharedFlow<Unit> = drafts.sendFailed
    init {
        // Stop is done holding once the selected thread has nothing left to stop.
        viewModelScope.launch {
            state
                .map { Triple(stopKey(it.environment?.id, it.selectedThreadId), it.canStop, it.queueSignature()) }
                .distinctUntilChanged()
                .collect { (key, canStop, signature) ->
                    if (!canStop) stopGuard.release(key)
                    queueGuard.onState(key) { signature }
                }
        }
        // A launch whose thread a connected snapshot lists is settled, also one restored from an earlier session. Only the
        // live shell counts (see launchEvidence): cached or retained rows may still list a thread the server has since deleted.
        viewModelScope.launch {
            val pendingLaunchKeys = composerDraftStore.drafts
                .map { all -> all.entries.mapNotNull { (k, d) -> if (d.pendingLaunch != null) k else null }.toSet() }
                .distinctUntilChanged()
            @OptIn(ExperimentalCoroutinesApi::class)
            pendingLaunchKeys
                .flatMapLatest { keys ->
                    if (keys.isEmpty()) {
                        emptyFlow()
                    } else {
                        state
                            .distinctUntilChanged { old, new ->
                                old.environment?.id == new.environment?.id &&
                                    old.connection == new.connection &&
                                    old.shellLive == new.shellLive &&
                                    old.threads === new.threads
                            }
                            .map(::launchEvidence)
                            .distinctUntilChanged()
                    }
                }
                .collect { snapshot ->
                    snapshot?.let { (environmentId, threadIds) -> composerDraftStore.reconcileLaunches(environmentId, threadIds) }
                }
        }
    }
    private val _sshHostKey = MutableStateFlow<SshHostKey?>(null)
    val sshHostKey = _sshHostKey.asStateFlow()
    private val _sshLogin = MutableStateFlow<SshConnectionInput?>(null)
    val sshLogin = _sshLogin.asStateFlow()
    private var hostKeys = emptyList<SshHostKey>()
    private var hostKeysLoaded = false
    private var pendingInput: SshConnectionInput? = null
    private var tunnel: SshTunnel? = null
    private var tunnelMonitor: Job? = null
    private var connectionJob: Job? = null
    private var backgroundDisconnectJob: Job? = null
    private var selectedEnvironment: SavedEnvironment? = null
    private var resumeEnvironment: SavedEnvironment? = null
    private val foregroundState = MutableStateFlow(true)
    /** Between [resume] and [pause]; a flow too, so a held notification tap can wait for it. */
    private var foreground: Boolean
        get() = foregroundState.value
        set(value) { foregroundState.value = value; client.setAppForeground(value) }
    init { client.setAppForeground(foreground) }
    /** The machine and message of the app-wide banner last posted for lost forwards, so clearing the notice clears it. */
    private var forwardBanner: Pair<String, String>? = null
    /** A connection failure took the banner from [forwardBanner] before the user acted on it; the next attempt restores it. */
    private var forwardBannerDisplaced = false
    /** [forwardBanner] was restored once already; a later failure replacing it consumes it, so it never repeats. */
    private var forwardBannerRestored = false
    /** `SystemClock.elapsedRealtime()` of the last [pause]; null until the first one. */
    private var backgroundedAt: Long? = null
    private var silentShellRefresh: Job? = null
    private var connectionEpoch = 0L
    var sshFilePickerActive = false
    private val _composerAttachments = MutableStateFlow<Map<String, List<PendingComposerAttachment>>>(emptyMap())
    internal val composerAttachments: StateFlow<Map<String, List<PendingComposerAttachment>>> = _composerAttachments.asStateFlow()
    private val pendingSharedImages = MutableStateFlow<Map<ComposerDraftKey, List<PendingComposerAttachment>>>(emptyMap())
    private val _attachmentUploading = MutableStateFlow(false)
    internal val attachmentUploading: StateFlow<Boolean> = _attachmentUploading.asStateFlow()
    private val _attachmentUploadProgress = MutableStateFlow<AttachmentUploadProgress?>(null)
    internal val attachmentUploadProgress: StateFlow<AttachmentUploadProgress?> = _attachmentUploadProgress.asStateFlow()
    private val _attachmentError = MutableStateFlow<String?>(null)
    internal val attachmentError: StateFlow<String?> = _attachmentError.asStateFlow()
    private val prefs = application.getSharedPreferences("trefoil.ui", android.content.Context.MODE_PRIVATE)
    private val _keepConnected = MutableStateFlow(prefs.getBoolean(KEEP_CONNECTED, false))
    /** Opt-in: a foreground service keeps a live connection open (and auto-reconnect working) while in the background. */
    val keepConnected: StateFlow<Boolean> = _keepConnected.asStateFlow()
    private val _noBackgroundMode = MutableStateFlow(prefs.getBoolean(NO_BACKGROUND_MODE, false))
    /** Opt-in: disconnects immediately and removes the task when leaving the foreground, never running keep-alive. */
    val noBackgroundMode: StateFlow<Boolean> = _noBackgroundMode.asStateFlow()
    private val _watchHighRefreshRate = MutableStateFlow(prefs.getBoolean(WATCH_HIGH_REFRESH_RATE, true))
    /** Device-local: allows watch UI to unlock high refresh rate (>60Hz) on supported screens while keeping LTPO savings when idle. */
    val watchHighRefreshRate: StateFlow<Boolean> = _watchHighRefreshRate.asStateFlow()
    fun shouldExitOnBackground(): Boolean = _noBackgroundMode.value && !sshFilePickerActive
    private val _hideTestFiles = MutableStateFlow(prefs.getBoolean(HIDE_TEST_FILES, false))
    /** Device-local: the Changes screen leaves test files out of the file list and the diff. */
    val hideTestFiles: StateFlow<Boolean> = _hideTestFiles.asStateFlow()
    private val _hideViewedFiles = MutableStateFlow(prefs.getBoolean(HIDE_VIEWED_FILES, false))
    /** Device-local: when the host keeps PR viewed marks, the PR Files tab hides viewed files. */
    val hideViewedFiles: StateFlow<Boolean> = _hideViewedFiles.asStateFlow()
    private val _agentNotifications = MutableStateFlow(prefs.getBoolean(AGENT_NOTIFICATIONS, true))
    /** Local notifications about agent activity while the app is in the background and connected; on by default. */
    val agentNotifications: StateFlow<Boolean> = _agentNotifications.asStateFlow()
    private val _agentNotificationsOnlyWhenNeeded = MutableStateFlow(prefs.getBoolean(AGENT_NOTIFICATIONS_ONLY_WHEN_NEEDED, false))
    /** T3 #53147: skip finished-turn alerts and keep approval, input and failure ones; off by default. */
    val agentNotificationsOnlyWhenNeeded: StateFlow<Boolean> = _agentNotificationsOnlyWhenNeeded.asStateFlow()
    private val _limitOrder = MutableStateFlow(decodeLimitOrder(prefs.getString(LIMIT_ARC_ORDER, null)))
    /** Device-local: provider instance ids in the order of the limit rings, outermost first; shared by all machines. */
    val limitOrder: StateFlow<List<String>> = _limitOrder.asStateFlow()
    private val _swipeActions = MutableStateFlow(loadSwipeActions(prefs))
    val swipeActions: StateFlow<SwipeActions> = _swipeActions.asStateFlow()
    private val _threadWriteReport = MutableStateFlow<String?>(null)
    /** Which threads of the last bulk or group change did not go through; null when nothing to report. */
    val threadWriteReport: StateFlow<String?> = _threadWriteReport.asStateFlow()
    private val prefsHydrationLock = Any()
    private var threadIconsHydrated = false
    private val touchedThreadIconKeys = mutableSetOf<String>()
    private var promptTemplatesTouched = false
    @Volatile private var threadReadPrefsLoaded = false
    private val _appearance: MutableStateFlow<ClientAppearanceSettings>
    private val _threadIcons = MutableStateFlow<Map<String, ThreadIconSpec>>(emptyMap())
    init {
        _appearance = MutableStateFlow(loadAppearanceSettings())
    }
    val appearance: StateFlow<ClientAppearanceSettings> = _appearance.asStateFlow()
    private val _promptTemplates = MutableStateFlow(defaultPromptTemplates(chinese = isChineseLocale()))
    val promptTemplates: StateFlow<List<PromptTemplate>> = _promptTemplates.asStateFlow()
    private val _promptTemplateChipsVisible = MutableStateFlow(prefs.getBoolean(PROMPT_TEMPLATE_CHIPS_VISIBLE_KEY, true))
    val promptTemplateChipsVisible: StateFlow<Boolean> = _promptTemplateChipsVisible.asStateFlow()
    private val _pinnedEnvironmentIds = MutableStateFlow(loadPinnedEnvironmentIds())
    val pinnedEnvironmentIds: StateFlow<Set<String>> = _pinnedEnvironmentIds.asStateFlow()
    private val _scopedMachineIds = MutableStateFlow(loadStringSetPref(SCOPED_MACHINES_KEY))
    val scopedMachineIds: StateFlow<Set<String>> = _scopedMachineIds.asStateFlow()
    private val _pinnedBrowserHeaderThreads = MutableStateFlow(loadStringSetPref(PINNED_BROWSER_HEADER_THREADS_KEY))
    val pinnedBrowserHeaderThreads: StateFlow<Set<String>> = _pinnedBrowserHeaderThreads.asStateFlow()
    private val _hiddenBrowserHeaderThreads = MutableStateFlow(loadStringSetPref(HIDDEN_BROWSER_HEADER_THREADS_KEY))
    val hiddenBrowserHeaderThreads: StateFlow<Set<String>> = _hiddenBrowserHeaderThreads.asStateFlow()
    private val _threadReadState = MutableStateFlow(ThreadReadUiState())
    internal val threadReadState: StateFlow<ThreadReadUiState> = _threadReadState.asStateFlow()
    private val threadReadStateFile = AtomicFile(File(application.noBackupFilesDir, "thread-read-state.v1"))
    private val threadReadIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val threadReadDirty = AtomicBoolean(false)
    init {
        viewModelScope.launch(Dispatchers.IO) {
            val loadedIcons = loadThreadIcons(prefs.all)
            synchronized(prefsHydrationLock) {
                val touched = touchedThreadIconKeys.toSet()
                threadIconsHydrated = true
                touchedThreadIconKeys.clear()
                if (loadedIcons.isNotEmpty()) {
                    _threadIcons.update { current ->
                        buildMap(loadedIcons.size + current.size) {
                            putAll(loadedIcons)
                            for (key in touched) {
                                val updated = current[key]
                                if (updated != null) put(key, updated) else remove(key)
                            }
                            putAll(current)
                        }
                    }
                }
            }
            val loadedTemplates = PromptTemplateCodec.decode(prefs.getString(PROMPT_TEMPLATES_KEY, null))
            if (loadedTemplates != null) {
                synchronized(prefsHydrationLock) {
                    if (!promptTemplatesTouched) {
                        _promptTemplates.value = loadedTemplates
                    }
                }
            }
        }
        threadReadIoScope.launch {
            val loaded = loadAndMigrateThreadReadState()
            if (loaded.watermarks.isNotEmpty() || loaded.recentPromotions.isNotEmpty()) {
                _threadReadState.update { current ->
                    ThreadReadUiState(
                        watermarks = if (loaded.watermarks.isNotEmpty()) {
                            mergeTimestampMaps(loaded.watermarks, current.watermarks, maxEntries = 500)
                        } else {
                            current.watermarks
                        },
                        recentPromotions = if (loaded.recentPromotions.isNotEmpty()) {
                            mergeTimestampMaps(loaded.recentPromotions, current.recentPromotions, maxEntries = 200)
                        } else {
                            current.recentPromotions
                        },
                    )
                }
            }
            threadReadPrefsLoaded = true
            if (threadReadDirty.getAndSet(false)) {
                writeThreadReadStateSync(_threadReadState.value)
            }
        }
    }
    private val answerSubmissions = AnswerSubmissions().also { guard ->
        viewModelScope.launch {
            state
                .distinctUntilChanged { old, new ->
                    old.selectedThreadId == new.selectedThreadId &&
                        old.requests === new.requests &&
                        old.childApprovals === new.childApprovals
                }
                .collect { st ->
                    val ids = HashSet<String>(st.requests.size + st.childApprovals.size)
                    for (r in st.requests) ids.add(r.id)
                    for (c in st.childApprovals) ids.add(c.request.id)
                    guard.reconcile(st.selectedThreadId, ids)
                }
        }
    }
    internal val answersPending: StateFlow<Set<String>> = answerSubmissions.pending
    @Volatile private var watchMode: Boolean = com.tajchert.trefoil.watch.shouldUseWatchUi(application, _appearance.value.watchUiMode)
    val inboxController = MultiMachineInboxController(
        scope = viewModelScope,
        shellCache = shellCache,
        createShortClient = { scope ->
            T3Client(scope, tokens = tokens, http = http, clientActivityId = clientActivityId(application), threadDiskCache = threadDiskCache).apply {
                setWatchCompactMode(watchMode)
                setBackgroundPoolMode(true)
            }
        },
        readHostKeys = { withContext(Dispatchers.IO) { vault.readHostKeys() } },
        openSshTunnel = ::openInboxSshEndpoint,
        canAutoConnectSsh = ::canAutoConnectSshMachine,
        onRefreshCurrent = { refresh() },
        onRouteHints = { hints -> viewModelScope.launch { learnRoutes(hints) } },
        resolveRoutes = { usableRoutes(it.candidateRoutes(), cellularOnly) },
        maxLivePooledMachines = if (watchMode) 0 else 3,
        isNetworkAvailable = { networkAvailable },
        isAuthRejected = { id -> id in _authRejected.value },
    )
    val inbox = inboxController.result
    val inboxRefreshing = inboxController.isRefreshingAny
    private val _inboxOpening = MutableStateFlow<OpenThreadRequest?>(null)
    val inboxOpening: StateFlow<OpenThreadRequest?> = _inboxOpening.asStateFlow()
    private val _inboxOpenError = MutableStateFlow<String?>(null)
    val inboxOpenError: StateFlow<String?> = _inboxOpenError.asStateFlow()
    private val _hostResources = MutableStateFlow<HostResourcesSnapshot?>(null)
    val hostResources: StateFlow<HostResourcesSnapshot?> = _hostResources.asStateFlow()
    private var hostResourcesJob: Job? = null

    fun setWatchMode(enabled: Boolean) {
        if (watchMode == enabled) return
        watchMode = enabled
        client.setWatchCompactMode(enabled)
        if (enabled) {
            inboxController.setForegroundActive(false)
            hostResourcesJob?.cancel()
            hostResourcesJob = null
        } else {
            if (foreground) inboxController.setForegroundActive(true)
            inboxController.onEnvironmentsChanged(_environments.value)
            inboxController.onClientState(client.state.value)
            val cur = client.state.value
            if (cur.environment != null && cur.connection == ConnectionStatus.Connected && cur.shellLive && _hostResources.value == null) {
                refreshHostResources()
            }
        }
    }

    init {
        client.setWatchCompactMode(watchMode)
        inboxController.setPrimaryTargetEnvironment(prefs.getString(LAST_ENVIRONMENT, null))
        if (!watchMode && _scopedMachineIds.value.isNotEmpty()) {
            inboxController.setScopedMachineIds(_scopedMachineIds.value)
        }
        viewModelScope.launch {
            state
                .distinctUntilChanged { old, new ->
                    old.environment?.id == new.environment?.id &&
                        old.environment?.name == new.environment?.name &&
                        old.connection == new.connection &&
                        old.shellLive == new.shellLive &&
                        old.shellLoaded == new.shellLoaded &&
                        old.busy == new.busy &&
                        old.error == new.error &&
                        old.projects === new.projects &&
                        old.threads === new.threads
                }
                .collect { st ->
                    if (!watchMode) inboxController.onClientState(st)
                }
        }
        viewModelScope.launch {
            _environments.collect { envs ->
                if (!watchMode) inboxController.onEnvironmentsChanged(envs)
            }
        }
        viewModelScope.launch {
            state
                .map { Triple(it.environment?.id, it.connection, it.shellLive) }
                .distinctUntilChanged()
                .collect { (envId, conn, shellLive) ->
                    if (envId != null && conn == ConnectionStatus.Connected) {
                        if (shellLive && !watchMode) refreshHostResources()
                    } else {
                        hostResourcesJob?.cancel()
                        _hostResources.value = null
                    }
                }
        }
    }
    val threadIcons: StateFlow<Map<String, ThreadIconSpec>> = _threadIcons.asStateFlow()
    private val _providerActionBusy = MutableStateFlow<Set<String>>(emptySet())
    val providerActionBusy: StateFlow<Set<String>> = _providerActionBusy.asStateFlow()
    private val _settingsNotice = MutableStateFlow<String?>(null)
    val settingsNotice: StateFlow<String?> = _settingsNotice.asStateFlow()
    private val _serverUpdate = MutableStateFlow(com.tajchert.trefoil.ui.ServerUpdateUiState())
    val serverUpdateUiState: StateFlow<com.tajchert.trefoil.ui.ServerUpdateUiState> = _serverUpdate.asStateFlow()

    private fun loadAppearanceSettings(): ClientAppearanceSettings {
        val keys = ClientAppearanceSettings().toWireMap().keys
        val map = buildMap(keys.size) {
            for (k in keys) {
                prefs.getString("$APPEARANCE_PREFIX$k", null)?.let { put(k, it) }
            }
        }
        return ClientAppearanceSettings.fromWireMap(map)
    }

    fun updateAppearance(next: ClientAppearanceSettings) {
        _appearance.value = next
        val edit = prefs.edit()
        next.toWireMap().forEach { (k, v) -> edit.putString("$APPEARANCE_PREFIX$k", v) }
        edit.apply()
    }

    fun resetAppearance() = updateAppearance(ClientAppearanceSettings())

    private fun loadPromptTemplates(): List<PromptTemplate> =
        PromptTemplateCodec.decode(prefs.getString(PROMPT_TEMPLATES_KEY, null))
            ?: defaultPromptTemplates(chinese = isChineseLocale())

    private fun persistPromptTemplates(next: List<PromptTemplate>) {
        synchronized(prefsHydrationLock) { promptTemplatesTouched = true }
        _promptTemplates.value = next
        prefs.edit().putString(PROMPT_TEMPLATES_KEY, PromptTemplateCodec.encode(next)).apply()
    }

    fun savePromptTemplate(template: PromptTemplate) =
        persistPromptTemplates(upsertPromptTemplate(_promptTemplates.value, template))

    fun deletePromptTemplate(id: String) =
        persistPromptTemplates(deletePromptTemplate(_promptTemplates.value, id))

    fun movePromptTemplate(fromIndex: Int, toIndex: Int) =
        persistPromptTemplates(movePromptTemplate(_promptTemplates.value, fromIndex, toIndex))

    fun resetPromptTemplates() =
        persistPromptTemplates(defaultPromptTemplates(chinese = isChineseLocale()))

    fun setPromptTemplateChipsVisible(visible: Boolean) {
        _promptTemplateChipsVisible.value = visible
        prefs.edit().putBoolean(PROMPT_TEMPLATE_CHIPS_VISIBLE_KEY, visible).apply()
    }

    private fun loadPinnedEnvironmentIds(): Set<String> =
        prefs.getStringSet(PINNED_ENVIRONMENTS_KEY, null)?.filterTo(LinkedHashSet()) { it.isNotBlank() } ?: emptySet()

    private fun persistPinnedEnvironmentIds(next: Set<String>) {
        _pinnedEnvironmentIds.value = next
        prefs.edit().putStringSet(PINNED_ENVIRONMENTS_KEY, next).apply()
    }

    fun togglePinEnvironment(environment: SavedEnvironment) {
        val current = _pinnedEnvironmentIds.value
        val next = if (environment.id in current) current - environment.id else current + environment.id
        persistPinnedEnvironmentIds(next)
    }

    fun setScopedMachines(ids: Set<String>) {
        val cleaned = ids.filterTo(LinkedHashSet()) { it.isNotBlank() }
        if (_scopedMachineIds.value == cleaned) return
        _scopedMachineIds.value = cleaned
        prefs.edit().putStringSet(SCOPED_MACHINES_KEY, cleaned).apply()
        if (!watchMode) inboxController.setScopedMachineIds(cleaned)
    }

    fun refreshScopedMachines(ids: Set<String>) {
        if (!watchMode) {
            inboxController.wakeLiveSessions()
            inboxController.refreshMachines(ids, includeSsh = false)
        }
    }

    private fun loadStringSetPref(key: String): Set<String> =
        prefs.getStringSet(key, null)?.filterTo(LinkedHashSet()) { it.isNotBlank() } ?: emptySet()

    fun setThreadBrowserHeaderVisible(threadId: String, visible: Boolean) {
        if (threadId.isBlank()) return
        val nextPinned = if (visible) _pinnedBrowserHeaderThreads.value + threadId else _pinnedBrowserHeaderThreads.value - threadId
        val nextHidden = if (visible) _hiddenBrowserHeaderThreads.value - threadId else _hiddenBrowserHeaderThreads.value + threadId
        _pinnedBrowserHeaderThreads.value = nextPinned
        _hiddenBrowserHeaderThreads.value = nextHidden
        prefs.edit()
            .putStringSet(PINNED_BROWSER_HEADER_THREADS_KEY, nextPinned)
            .putStringSet(HIDDEN_BROWSER_HEADER_THREADS_KEY, nextHidden)
            .apply()
    }

    private fun loadTimestampMapPref(prefKey: String): Map<String, Long> {
        val raw = prefs.getString(prefKey, null).orEmpty()
        if (raw.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, Long>()
        raw.lineSequence().forEach { line ->
            val idx = line.lastIndexOf('=')
            if (idx > 0) {
                val key = line.substring(0, idx)
                val ts = line.substring(idx + 1).toLongOrNull()
                if (key.isNotBlank() && ts != null && ts > 0L) result[key] = ts
            }
        }
        return result
    }

    private fun mergeTimestampMaps(
        disk: Map<String, Long>,
        current: Map<String, Long>,
        maxEntries: Int,
    ): Map<String, Long> {
        if (disk.isEmpty()) return current
        val merged = LinkedHashMap<String, Long>(disk.size + current.size)
        merged.putAll(disk)
        for ((k, v) in current) {
            val prev = merged[k]
            if (prev == null || v > prev) merged[k] = v
        }
        return if (merged.size > maxEntries) {
            merged.entries.sortedByDescending { it.value }.take(maxEntries).associate { it.key to it.value }
        } else merged
    }

    private fun loadAndMigrateThreadReadState(): ThreadReadUiState {
        val backup = File(threadReadStateFile.baseFile.path + ".bak")
        if (threadReadStateFile.baseFile.exists() || backup.exists()) {
            val raw = runCatching { threadReadStateFile.readFully().decodeToString() }.getOrNull()
            if (raw != null) return decodeThreadReadState(raw)
        }
        val legacyWatermarks = loadTimestampMapPref(THREAD_READ_WATERMARKS_KEY)
        val legacyPromos = loadTimestampMapPref(THREAD_RECENT_PROMOTIONS_KEY)
        val legacy = ThreadReadUiState(watermarks = legacyWatermarks, recentPromotions = legacyPromos)
        val hasLegacyKeys = prefs.contains(THREAD_READ_WATERMARKS_KEY) || prefs.contains(THREAD_RECENT_PROMOTIONS_KEY)
        if (legacyWatermarks.isNotEmpty() || legacyPromos.isNotEmpty() || hasLegacyKeys) {
            if (writeThreadReadStateSync(legacy) && hasLegacyKeys) {
                prefs.edit()
                    .remove(THREAD_READ_WATERMARKS_KEY)
                    .remove(THREAD_RECENT_PROMOTIONS_KEY)
                    .apply()
            }
        }
        return legacy
    }

    private fun decodeThreadReadState(raw: String): ThreadReadUiState {
        val watermarks = LinkedHashMap<String, Long>()
        val promos = LinkedHashMap<String, Long>()
        var section = 1
        raw.lineSequence().forEach { line ->
            when (line) {
                "[watermarks]" -> section = 1
                "[promotions]" -> section = 2
                else -> {
                    val idx = line.lastIndexOf('=')
                    if (idx > 0) {
                        val key = line.substring(0, idx)
                        val ts = line.substring(idx + 1).toLongOrNull()
                        if (key.isNotBlank() && ts != null && ts > 0L) {
                            if (section == 2) promos[key] = ts else watermarks[key] = ts
                        }
                    }
                }
            }
        }
        return ThreadReadUiState(watermarks = watermarks, recentPromotions = promos)
    }

    private fun encodeThreadReadState(state: ThreadReadUiState): ByteArray = buildString {
        appendLine("[watermarks]")
        for ((k, v) in state.watermarks) append(k).append('=').append(v).append('\n')
        appendLine("[promotions]")
        for ((k, v) in state.recentPromotions) append(k).append('=').append(v).append('\n')
    }.encodeToByteArray()

    private fun writeThreadReadStateSync(state: ThreadReadUiState): Boolean = runCatching {
        val bytes = encodeThreadReadState(state)
        threadReadStateFile.baseFile.parentFile?.mkdirs()
        val stream = threadReadStateFile.startWrite()
        try {
            stream.write(bytes)
            threadReadStateFile.finishWrite(stream)
            true
        } catch (e: Exception) {
            threadReadStateFile.failWrite(stream)
            throw e
        }
    }.getOrDefault(false)

    private var watermarkPersistJob: Job? = null
    private val watchCacheIo = Dispatchers.IO.limitedParallelism(1)
    private val watchCacheFile = File(application.filesDir, "watch_home_cache_v1.json")

    internal fun readWatchCacheJson(): String? =
        runCatching { if (watchCacheFile.exists()) watchCacheFile.readText(Charsets.UTF_8) else null }.getOrNull()

    internal fun writeWatchCacheJson(payload: String) {
        viewModelScope.launch(watchCacheIo) {
            runCatching {
                val tmp = File(watchCacheFile.parentFile, "watch_home_cache_v1.json.tmp")
                tmp.writeText(payload, Charsets.UTF_8)
                tmp.renameTo(watchCacheFile)
            }
        }
    }

    private fun purgeWatchCacheForEnvironment(environmentId: String) {
        viewModelScope.launch(watchCacheIo) {
            runCatching {
                if (!watchCacheFile.exists()) return@runCatching
                val raw = watchCacheFile.readText(Charsets.UTF_8)
                if (!raw.contains(environmentId)) return@runCatching
                val root = kotlinx.serialization.json.Json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
                    ?: run { watchCacheFile.delete(); return@runCatching }
                val envs = root["envs"] as? kotlinx.serialization.json.JsonObject
                if (envs == null || environmentId !in envs) return@runCatching
                val nextEnvs = kotlinx.serialization.json.JsonObject(envs.filterKeys { it != environmentId })
                val nextRoot = kotlinx.serialization.json.JsonObject(root + ("envs" to nextEnvs))
                val tmp = File(watchCacheFile.parentFile, "watch_home_cache_v1.json.tmp")
                tmp.writeText(nextRoot.toString(), Charsets.UTF_8)
                tmp.renameTo(watchCacheFile)
            }
        }
    }

    private fun flushThreadReadWatermarksNow() {
        watermarkPersistJob?.cancel()
        watermarkPersistJob = null
        threadReadDirty.set(true)
        threadReadIoScope.launch {
            if (!threadReadPrefsLoaded) return@launch
            if (threadReadDirty.getAndSet(false)) {
                writeThreadReadStateSync(_threadReadState.value)
            }
        }
    }

    private fun scheduleThreadReadPersist() {
        threadReadDirty.set(true)
        watermarkPersistJob?.cancel()
        watermarkPersistJob = viewModelScope.launch(Dispatchers.Default) {
            delay(1_500L)
            if (!threadReadPrefsLoaded) return@launch
            threadReadIoScope.launch {
                if (threadReadDirty.getAndSet(false)) {
                    writeThreadReadStateSync(_threadReadState.value)
                }
            }
        }
    }

    fun markThreadRead(environmentId: String, threadId: String, atMillis: Long) {
        if (environmentId.isBlank() || threadId.isBlank() || atMillis <= 0L) return
        val key = com.tajchert.trefoil.ui.threadReadKey(environmentId, threadId)
        var changed = false
        _threadReadState.update { current ->
            val existing = current.watermarks[key] ?: 0L
            if (atMillis <= existing) return@update current
            val updated = LinkedHashMap(current.watermarks)
            updated[key] = atMillis
            val bounded = if (updated.size > 500) {
                updated.entries.sortedByDescending { it.value }.take(500).associate { it.key to it.value }
            } else updated
            changed = true
            current.copy(watermarks = bounded)
        }
        if (changed) scheduleThreadReadPersist()
    }

    /**
     * Marks an unread thread as read and promotes it to the top of the "Recent" shelf in a single
     * atomic state emission so exiting ThreadList recomposes at most once.
     */
    fun promoteUnreadToRecent(environmentId: String, threadId: String, atMillis: Long, floorMillis: Long) {
        if (environmentId.isBlank() || threadId.isBlank()) return
        val key = com.tajchert.trefoil.ui.threadReadKey(environmentId, threadId)
        _threadReadState.update { current ->
            val maxExistingPromo = current.recentPromotions.values.maxOrNull() ?: 0L
            val promoRank = com.tajchert.trefoil.ui.nextRecentPromotionOrder(
                nowMillis = System.currentTimeMillis(),
                existingMaxPromotion = maxExistingPromo,
                floorMillis = floorMillis,
            )
            val updatedPromos = LinkedHashMap(current.recentPromotions)
            updatedPromos[key] = promoRank
            val boundedPromos = if (updatedPromos.size > 200) {
                updatedPromos.entries.sortedByDescending { it.value }.take(200).associate { it.key to it.value }
            } else updatedPromos

            val nextWatermarks = if (atMillis > 0L) {
                val existing = current.watermarks[key] ?: 0L
                if (atMillis > existing) {
                    val updatedMarks = LinkedHashMap(current.watermarks)
                    updatedMarks[key] = atMillis
                    if (updatedMarks.size > 500) {
                        updatedMarks.entries.sortedByDescending { it.value }.take(500).associate { it.key to it.value }
                    } else updatedMarks
                } else {
                    current.watermarks
                }
            } else {
                current.watermarks
            }
            ThreadReadUiState(watermarks = nextWatermarks, recentPromotions = boundedPromos)
        }
        scheduleThreadReadPersist()
    }

    fun dismissInboxOpenError() {
        _inboxOpenError.value = null
    }

    fun openInboxThread(environmentId: String, threadId: String) {
        openThreadFromNotification(OpenThreadRequest(environmentId, threadId), trackInboxStatus = true)
    }

    fun refreshHostResources() {
        val envId = state.value.environment?.id ?: run { _hostResources.value = null; return }
        if (state.value.connection != ConnectionStatus.Connected) {
            _hostResources.value = null
            return
        }
        hostResourcesJob?.cancel()
        hostResourcesJob = viewModelScope.launch {
            val snap = client.getHostResources()
            if (state.value.environment?.id == envId && state.value.connection == ConnectionStatus.Connected) {
                _hostResources.value = snap
            }
        }
    }

    private fun canAutoConnectSshMachine(env: SavedEnvironment, keys: List<SshHostKey>): Boolean {
        val profile = env.ssh ?: return false
        val trusted = keys.any {
            it.host.equals(profile.host, ignoreCase = true) && it.port == profile.port && it.fingerprint.isNotBlank()
        } || !profile.fingerprint.isNullOrBlank()
        if (!trusted) return false
        val input = env.sshInput()
        if (sshInputValidationError(input) != null) return false
        return input.hasSavedLogin()
    }

    private suspend fun openInboxSshEndpoint(env: SavedEnvironment, keys: List<SshHostKey>): InboxSshEndpoint {
        val profile = env.ssh ?: error("Not an SSH environment")
        val pinned = keys.firstOrNull { it.host.equals(profile.host, true) && it.port == profile.port }?.fingerprint?.takeIf { it.isNotBlank() }
            ?: profile.fingerprint.takeIf { it.isNotBlank() }
            ?: error(l10n("Connect to this SSH machine once to trust its host key.", "请先连接一次该 SSH 机器以信任主机指纹。"))
        val input = env.sshInput()
        val err = sshInputValidationError(input)
        if (err != null) error(err)
        val hasCred = when (input.authMethod) {
            SshAuthMethod.Password -> input.password.isNotEmpty()
            SshAuthMethod.PrivateKey -> input.privateKey.isNotEmpty()
        }
        if (!hasCred) error(l10n("Open this SSH machine to sign in first.", "请先打开该 SSH 机器完成登录。"))
        val opened = SshTunnelConnector().open(input, pinned, lowPower = watchMode)
        return InboxSshEndpoint(opened.baseUrl, { runCatching { opened.close() } }, active = opened.active)
    }

    fun setTodoBarTucked(tucked: Boolean) {
        if (_appearance.value.todoBarTucked != tucked) {
            updateAppearance(_appearance.value.copy(todoBarTucked = tucked))
        }
    }

    private fun loadThreadIcons(allPrefs: Map<String, *> = prefs.all): Map<String, ThreadIconSpec> = buildMap {
        for ((k, v) in allPrefs) {
            if (k.startsWith(THREAD_ICON_PREFIX) && v is String) {
                val iconKey = k.removePrefix(THREAD_ICON_PREFIX)
                val spec = decodeThreadIconSpec(v)
                if (iconKey.isNotEmpty() && spec != null) put(iconKey, spec)
            }
        }
    }

    private fun cleanupUnusedThreadIconFile(old: ThreadIconSpec?) {
        val oldImage = old as? ThreadIconSpec.ImageFile ?: return
        val iconsDir = runCatching { File(getApplication<Application>().filesDir, "thread_icons").canonicalFile }.getOrNull() ?: return
        val oldFile = runCatching { File(oldImage.path).canonicalFile }.getOrNull() ?: return
        val inPrivateDir = oldFile.parentFile == iconsDir || oldFile.path.startsWith(iconsDir.path + File.separator)
        if (!inPrivateDir) return
        val stillReferenced = _threadIcons.value.values.any { spec ->
            spec is ThreadIconSpec.ImageFile &&
                (spec.path == oldImage.path || runCatching { File(spec.path).canonicalFile }.getOrNull() == oldFile)
        }
        if (!stillReferenced) {
            runCatching { oldFile.delete() }
        }
    }

    fun saveThreadIcon(environmentId: String?, threadId: String, spec: ThreadIconSpec) {
        val key = threadIconKey(environmentId, threadId)
        val old = _threadIcons.value[key]
        prefs.edit().putString("$THREAD_ICON_PREFIX$key", encodeThreadIconSpec(spec)).apply()
        synchronized(prefsHydrationLock) {
            if (!threadIconsHydrated) touchedThreadIconKeys += key
            _threadIcons.update { it + (key to spec) }
        }
        if (old != spec) cleanupUnusedThreadIconFile(old)
    }

    fun clearThreadIcon(environmentId: String?, threadId: String) {
        val key = threadIconKey(environmentId, threadId)
        val old = _threadIcons.value[key]
        prefs.edit().remove("$THREAD_ICON_PREFIX$key").apply()
        synchronized(prefsHydrationLock) {
            if (!threadIconsHydrated) touchedThreadIconKeys += key
            _threadIcons.update { it - key }
        }
        cleanupUnusedThreadIconFile(old)
    }

    suspend fun importThreadIconImage(sourceUriOrPath: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = sourceUriOrPath.trim()
            require(raw.isNotEmpty()) { "Empty image source" }
            val app = getApplication<Application>()
            val isUri = raw.startsWith("content://", ignoreCase = true) || raw.startsWith("file://", ignoreCase = true)
            fun openStream() = if (isUri) {
                app.contentResolver.openInputStream(Uri.parse(raw))
            } else {
                val file = File(raw)
                if (file.isFile) FileInputStream(file) else null
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream()?.use { BitmapFactory.decodeStream(it, null, bounds) }
                ?: error("Could not open image source")
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported or invalid image" }

            var sampleSize = 1
            val targetDecodeSize = 512
            while (bounds.outWidth / (sampleSize * 2) >= targetDecodeSize &&
                bounds.outHeight / (sampleSize * 2) >= targetDecodeSize
            ) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = openStream()?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                ?: error("Could not decode image")

            var cropped: Bitmap? = null
            var scaled: Bitmap? = null
            try {
                val side = minOf(decoded.width, decoded.height)
                val left = (decoded.width - side) / 2
                val top = (decoded.height - side) / 2
                cropped = if (left == 0 && top == 0 && decoded.width == side && decoded.height == side) {
                    decoded
                } else {
                    Bitmap.createBitmap(decoded, left, top, side, side)
                }
                scaled = if (cropped.width == 256 && cropped.height == 256) {
                    cropped
                } else {
                    Bitmap.createScaledBitmap(cropped, 256, 256, true)
                }
                val dir = File(app.filesDir, "thread_icons").apply { mkdirs() }
                val outFile = File(dir, "${UUID.randomUUID()}.png")
                FileOutputStream(outFile).use { out ->
                    check(scaled.compress(Bitmap.CompressFormat.PNG, 100, out)) { "Failed to write icon PNG" }
                }
                outFile.absolutePath
            } finally {
                if (scaled != null && scaled !== cropped && scaled !== decoded && !scaled.isRecycled) scaled.recycle()
                if (cropped != null && cropped !== decoded && !cropped.isRecycled) cropped.recycle()
                if (!decoded.isRecycled) decoded.recycle()
            }
        }
    }

    fun refreshProviders() {
        val busyKey = "refresh_all"
        if (busyKey in _providerActionBusy.value) return
        viewModelScope.launch {
            _settingsNotice.value = null
            _providerActionBusy.update { it + busyKey }
            try {
                client.refreshProviders(refreshModels = true, reloadSecrets = true)
                _settingsNotice.value = l10n("Provider status refreshed.", "提供方状态已刷新。")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                _settingsNotice.value = e.message ?: l10n("Could not refresh providers.", "刷新提供方状态失败。")
            } finally {
                _providerActionBusy.update { it - busyKey }
            }
        }
    }

    fun checkServerUpdate() {
        val currentState = state.value
        val envId = currentState.environment?.id
        if (_serverUpdate.value.checking || _serverUpdate.value.updating) return
        val currentVersion = currentState.serverVersion
        val spec = if (currentVersion?.contains("-nightly", ignoreCase = true) == true) "nightly" else "latest"
        viewModelScope.launch {
            _settingsNotice.value = null
            _serverUpdate.value = com.tajchert.trefoil.ui.ServerUpdateUiState(
                environmentId = envId,
                checking = true,
                availableRelease = _serverUpdate.value.takeIf { it.environmentId == envId }?.availableRelease,
            )
            try {
                val release = client.checkServerUpdate(spec)
                if (state.value.environment?.id != envId) {
                    if (_serverUpdate.value.environmentId == envId) {
                        _serverUpdate.value = com.tajchert.trefoil.ui.ServerUpdateUiState()
                    }
                    return@launch
                }
                val hasNew = currentVersion.isNullOrBlank() || release.version != currentVersion
                _serverUpdate.value = com.tajchert.trefoil.ui.ServerUpdateUiState(
                    environmentId = envId,
                    checking = false,
                    availableRelease = if (hasNew) release else null,
                    notice = if (hasNew) {
                        l10n("Update available: ${release.version}", "发现新版本：${release.version}")
                    } else {
                        l10n("T3 Code is up to date ($currentVersion).", "T3 Code 已是最新版本（$currentVersion）。")
                    },
                )
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (state.value.environment?.id == envId) {
                    _serverUpdate.value = _serverUpdate.value.copy(
                        environmentId = envId,
                        checking = false,
                        notice = e.message ?: l10n("Could not check for updates.", "检查更新失败。"),
                    )
                } else if (_serverUpdate.value.environmentId == envId) {
                    _serverUpdate.value = com.tajchert.trefoil.ui.ServerUpdateUiState()
                }
            }
        }
    }

    fun applyServerUpdate() {
        val currentState = state.value
        val envId = currentState.environment?.id
        val release = _serverUpdate.value.takeIf { it.environmentId == envId }?.availableRelease ?: return
        if (_serverUpdate.value.updating || _serverUpdate.value.checking) return
        viewModelScope.launch {
            _settingsNotice.value = null
            _serverUpdate.value = _serverUpdate.value.copy(
                environmentId = envId,
                updating = true,
                notice = l10n("Updating T3 Code to ${release.version}…", "正在更新 T3 Code 至 ${release.version}…"),
            )
            try {
                val res = mutationsInFlight.tracked {
                    client.updateServer(release.version, release.databaseMigration)
                }
                if (state.value.environment?.id != envId) {
                    if (_serverUpdate.value.environmentId == envId) {
                        _serverUpdate.value = com.tajchert.trefoil.ui.ServerUpdateUiState()
                    }
                    return@launch
                }
                _serverUpdate.value = com.tajchert.trefoil.ui.ServerUpdateUiState(
                    environmentId = envId,
                    updating = false,
                    availableRelease = null,
                    notice = when (res.method) {
                        "desktop-app" -> l10n("Update staged for ${res.targetVersion}. Restart T3 Code Desktop to finish.", "已准备更新至 ${res.targetVersion}，重启桌面端后生效。")
                        else -> l10n("Updating server to ${res.targetVersion}. Reconnecting shortly…", "已触发更新至 ${res.targetVersion}，服务端正在重启…")
                    },
                )
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (state.value.environment?.id == envId) {
                    _serverUpdate.value = _serverUpdate.value.copy(
                        environmentId = envId,
                        updating = false,
                        notice = e.message ?: l10n("Server update failed.", "更新服务端失败。"),
                    )
                } else if (_serverUpdate.value.environmentId == envId) {
                    _serverUpdate.value = com.tajchert.trefoil.ui.ServerUpdateUiState()
                }
            }
        }
    }

    fun updateProvider(driver: String, instanceId: String?, targetVersion: String?) {
        val busyKey = instanceId?.takeIf { it.isNotBlank() } ?: driver
        val currentBusy = _providerActionBusy.value
        if (busyKey in currentBusy || "update_all" in currentBusy) return
        val startEnvId = state.value.environment?.id
        viewModelScope.launch {
            _settingsNotice.value = null
            _providerActionBusy.update { it + busyKey }
            try {
                client.updateProvider(driver, instanceId, targetVersion)
                if (state.value.environment?.id != startEnvId) return@launch
                val updated = state.value.providers.firstOrNull {
                    if (!instanceId.isNullOrBlank()) it.instanceId == instanceId else it.driver == driver
                }
                _settingsNotice.value = when {
                    updated?.updateStatus.equals("unchanged", ignoreCase = true) ->
                        updated?.updateMessage?.takeIf { it.isNotBlank() }
                            ?: l10n("Provider is already up to date.", "该提供方已是最新版本。")
                    !updated?.updateMessage.isNullOrBlank() -> updated?.updateMessage
                    else -> l10n("Provider updated.", "提供方更新完成。")
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (state.value.environment?.id == startEnvId) {
                    _settingsNotice.value = e.message ?: l10n("Could not update provider.", "更新供应商失败。")
                }
            } finally {
                _providerActionBusy.update { it - busyKey }
            }
        }
    }

    fun updateAllProviders() {
        val currentBusy = _providerActionBusy.value
        val busyKey = "update_all"
        if (busyKey in currentBusy) return
        val updatable = state.value.providers.filter { p ->
            p.updateAvailable && p.enabled && p.instanceId.ifBlank { p.driver } !in currentBusy
        }
        if (updatable.isEmpty()) return
        val startEnvId = state.value.environment?.id
        val itemKeys = updatable.map { it.instanceId.ifBlank { it.driver } }
        viewModelScope.launch {
            _settingsNotice.value = null
            _providerActionBusy.update { it + busyKey + itemKeys }
            var failures = 0
            var lastError: String? = null
            try {
                for (provider in updatable) {
                    val key = provider.instanceId.ifBlank { provider.driver }
                    try {
                        if (state.value.environment?.id != startEnvId) break
                        client.updateProvider(
                            provider.driver,
                            provider.instanceId.takeIf { it.isNotBlank() },
                            provider.recommendedInstallVersion,
                        )
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        failures++
                        lastError = e.message
                    } finally {
                        _providerActionBusy.update { it - key }
                    }
                }
                if (state.value.environment?.id == startEnvId) {
                    _settingsNotice.value = if (failures == 0) {
                        l10n("Updated ${updatable.size} providers.", "已更新 ${updatable.size} 个供应商。")
                    } else {
                        lastError?.takeIf { failures == 1 }
                            ?: l10n("Updated with $failures failure(s).", "更新完成，其中 $failures 项失败。")
                    }
                }
            } finally {
                _providerActionBusy.update { it - busyKey - itemKeys.toSet() }
            }
        }
    }

    fun updateProviderInstance(instanceId: String, displayName: String?, accentColor: String?, enabled: Boolean?) {
        val cfgKey = "cfg:$instanceId"
        if (cfgKey in _providerActionBusy.value) return
        val startEnvId = state.value.environment?.id
        viewModelScope.launch {
            _settingsNotice.value = null
            _providerActionBusy.update { it + cfgKey }
            try {
                mutationsInFlight.tracked { client.updateProviderInstance(instanceId, displayName, accentColor, enabled) }
                if (state.value.environment?.id == startEnvId) {
                    _settingsNotice.value = l10n("Provider settings saved.", "供应商配置已保存。")
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (state.value.environment?.id == startEnvId) {
                    _settingsNotice.value = e.message ?: l10n("Could not update provider.", "保存供应商配置失败。")
                }
            } finally {
                _providerActionBusy.update { it - cfgKey }
            }
        }
    }

    fun setModelHidden(key: ModelKey, hidden: Boolean) {
        viewModelScope.launch {
            _settingsNotice.value = null
            try {
                mutationsInFlight.tracked { client.setModelHidden(key, hidden) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                _settingsNotice.value = e.message ?: l10n("Could not update model visibility.", "更新模型显隐失败。")
            }
        }
    }

    fun serverToolRunner(): com.tajchert.trefoil.core.session.ServerToolRunner = client
    suspend fun loadDiagnostics(environmentId: String) = client.loadDiagnostics(environmentId)
    suspend fun listTextGeneratorModels(environmentId: String, id: String, refresh: Boolean) =
        client.listTextGeneratorModels(environmentId, id, refresh)
    suspend fun providerRuntimeModeLimits(target: ProjectRuntimeTarget) = client.providerRuntimeModeLimits(target)
    suspend fun loadTraceDiagnostics(environmentId: String) = client.loadTraceDiagnostics(environmentId)
    suspend fun reclaimDatabaseSpace(environmentId: String) {
        val target = client
        mutationsInFlight.tracked { target.reclaimDatabaseSpace(environmentId) }
    }
    suspend fun readDatabaseSpace(environmentId: String) = client.readDatabaseSpace(environmentId)
    suspend fun readCleanupSummary(environmentId: String) = client.readCleanupSummary(environmentId)
    suspend fun refreshUsageRates(environmentId: String) = client.refreshUsageRates(environmentId)

    fun updateServerSettings(patch: Map<String, Any?>) {
        val target = client
        val envId = target.state.value.environment?.id ?: return
        fun current() = client === target && state.value.environment?.id == envId
        viewModelScope.launch {
            if (!current()) return@launch
            _settingsNotice.value = null
            try {
                mutationsInFlight.tracked { target.updateServerSettings(patch) }
                if (current()) _settingsNotice.value = l10n("Server settings updated.", "服务端设置已同步。")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (current()) _settingsNotice.value = l10n(
                    "The change was not confirmed. Check the server version, permissions and connection before retrying.",
                    "未能确认设置变更。请检查服务端版本、权限与连接后再试。",
                )
            }
        }
    }

    fun setDefaultRuntimeMode(mode: RuntimeMode) = updateServerSettings(mapOf("defaultRuntimeMode" to mode.wire))

    fun updateThreadGroup(groupId: String, name: String, icon: ThreadGroupIcon?) = action("Could not update thread group.") {
        mutationsInFlight.tracked { client.updateThreadGroup(groupId, name, icon) }
    }

    fun runStorageCleanup(environmentId: String) {
        val target = client
        val busyKey = "storage_cleanup"
        fun current() = client === target && state.value.environment?.id == environmentId && target.state.value.environment?.id == environmentId
        if (!current() || busyKey in _providerActionBusy.value) return
        viewModelScope.launch {
            if (!current() || busyKey in _providerActionBusy.value) return@launch
            _settingsNotice.value = null
            _providerActionBusy.update { it + busyKey }
            try {
                val summary = mutationsInFlight.tracked { target.runStorageCleanup(environmentId) }
                if (current()) _settingsNotice.value = summary ?: l10n("No cleanup report returned.", "未收到清理报告。")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (current()) _settingsNotice.value = l10n("Cleanup was not confirmed. Check the last report.", "清理结果未确认，请查看上次清理报告。")
            } finally {
                _providerActionBusy.update { it - busyKey }
            }
        }
    }
    /** Posts those notifications; takes the foreground and shown-thread facts from the lifecycle hooks below. */
    private val agentAlerts = AgentAlertDriver(viewModelScope, state, AgentAlertNotifier(application), _agentNotifications, _agentNotificationsOnlyWhenNeeded)
    /** The notification tap still waiting for its machine and thread; lives here so cold start and rotation keep it. */
    private var pendingOpen: OpenThreadRequest? = null
    private var pendingOpenJob: Job? = null
    private val _openedThread = MutableStateFlow<OpenThreadRequest?>(null)
    /** A thread a notification tap selected; the UI brings it on screen once and then calls [consumeOpenedThread]. */
    val openedThread: StateFlow<OpenThreadRequest?> = _openedThread.asStateFlow()
    /** Drives the keep-alive service; replaced only by tests. */
    internal var keepAliveControl: KeepAliveControl = ServiceKeepAliveControl
        set(value) { field = value; watchKeepAliveService() }
    private var keepAliveWatch: Job? = null
    private val _keepAliveActive = MutableStateFlow(false)
    /** The keep-alive service runs (its start was accepted); the background then keeps the connection like the foreground. */
    val keepAliveActive: StateFlow<Boolean> = _keepAliveActive.asStateFlow()
    private val keepAlive get() = _keepAliveActive.value
    /** What the notification shows; it is only updated when one of them changes. */
    private var keepAliveMachine: String? = null
    private var keepAliveReconnecting = false
    /** A refused start (or a service that ended on its own) counts as the setting being off until the connection ends or the setting changes. */
    private var keepAliveRefused = false
    private var keepAliveCheckPosted = false
    /** Set by an explicit disconnect or forgetting the live machine; until the next connection action nothing starts the service. */
    private var keepAliveLatched = false
    private val environmentProbe = EnvironmentProbe(http = http, tokens = tokens)
    private val prober = MachineProber(
        // Adapter over the single-route probe; EnvironmentProbe's multi-route probe has the same contract.
        direct = { environment, routes -> probeRoutes(routes) { environmentProbe.probe(environment, it.baseUrl) } },
        openSsh = { input, pinned -> connector.open(input, pinned, lowPower = watchMode).let { opened -> object : ProbeTunnel {
            override val baseUrl = opened.baseUrl
            override fun close() = opened.close()
        } } },
        // Filtered as a whole, like the connect's plan, so no group gets back a route the connect leaves out.
        plan = { usableRoutes(it.candidateRoutes(), cellularOnly) },
    )
    private val _machineProbes = MutableStateFlow<Map<String, MachineProbe>>(emptyMap())
    /** Reachability of saved machines other than the active connection; never mutates a server. */
    val machineProbes = _machineProbes.asStateFlow()
    private var probeJob: Job? = null
    /** Auto-connect is considered once per app launch, until a decision is made or the user acts. */
    private var autoConnectPending = true
    /**
     * The [connectionEpoch] of the cold-start connect while it is still quiet (see [startConnect]); a tap on its machine
     * makes it the user's attempt (null) before it ends.
     */
    private var quietAttemptEpoch: Long? = null
    /** The quiet attempt of this epoch failed as unreachable. */
    private var quietFailedEpoch: Long? = null
    /**
     * The [connectionEpoch] of a silent attempt (a server update's resume nudge, see [reconnectForUpdate]): it leaves
     * the notice, busy state and [connectionAttempt] alone until it connects, and fails without a notice or prompt.
     */
    private var silentAttemptEpoch: Long? = null
    /** Probes one saved machine; replaced only by tests. */
    internal var machineProbe: suspend (SavedEnvironment, List<SshHostKey>) -> MachineProbe = { environment, keys -> prober.probe(environment, keys) }
    /**
     * The machine of the last successful connection attempt. Armed only by a successful connection and disarmed by any
     * disconnect this view model makes, so a later drop to Error/Disconnected is unexpected and reconnects once.
     */
    private var liveEnvironment: SavedEnvironment? = null
    /** The saved machine the latest [connect] attempt targets; null for pairing, plain SSH and other attempts. */
    private var attemptEnvironmentId: String? = null
    private var autoReconnectJob: Job? = null
        // invokeOnCompletion runs on the completing thread; this job lives on viewModelScope (Main), so the posted check
        // and its non-atomic flag stay main-thread confined.
        set(value) { field = value; value?.invokeOnCompletion { postKeepAliveCheck() }; postKeepAliveCheck() }
    /** The machine of the current auto-reconnect episode; read only while [autoReconnectJob] is active. */
    private var autoReconnectEnvironment: SavedEnvironment? = null
    /** The active episode only waits out its backoff: no attempt of it is running. */
    private var autoReconnectWaiting = false
    /** The [connectionEpoch] the active episode expects; once a user action moves the epoch on, the episode is obsolete. */
    private var autoReconnectEpoch = 0L
    private val _authRejected = MutableStateFlow<Map<String, String>>(emptyMap())
    /**
     * Saved machines whose T3 host itself rejected the saved sign-in ([ConnectFailure.AuthRejected]: expired, revoked,
     * not authenticated), with the host's reason as shown to the user. Nothing reconnects them automatically (backoff,
     * network change, resume, cold start); a connect the user starts still runs. A successful connect, a probe that
     * passes the session check or a new pairing of the machine clears it; other machines are unaffected.
     */
    val authRejected: StateFlow<Map<String, String>> = _authRejected.asStateFlow()
    private fun signInRejected(environmentId: String) = environmentId in _authRejected.value
    private fun clearSignInRejected(environmentId: String) = _authRejected.update { it - environmentId }
    /** A drop while offline reconnects when a default network appears. */
    private var reconnectWhenOnline: SavedEnvironment? = null
        set(value) { field = value; postKeepAliveCheck() }
    private var defaultNetwork: Long? = null
    private var networkKnown = false
    private var networkAvailable = true
    /** The default network is plain cellular (see [usableRoutes]); null until its capabilities are known. */
    private var cellularOnly: Boolean? = null
    private var linkCheckJob: Job? = null
    /** The [connectionEpoch] of a network change: a drop in that epoch reconnects without the first backoff. */
    private var networkChangeEpoch: Long? = null
    /** Route hints for a machine that is not saved yet (SSH pairing saves after connecting); applied when it is saved. */
    private val unsavedHints = mutableMapOf<String, List<RouteHints>>()
    /** The better-route watch's credential-free check; replaced only by tests. */
    internal var routePreflight: suspend (String, EnvironmentRoute, Boolean, Long) -> Boolean =
        { id, route, insecure, timeout -> client.preflight(id, route, insecure, timeout) }
    private val routeMonitor = RouteMonitor(viewModelScope,
        preflight = { id, route, insecure, timeout -> routePreflight(id, route, insecure, timeout) },
        canSwitch = ::idleForRouteSwitch,
        onBetterRoute = ::switchRoute,
    )

    /** Every machine write goes through this; see [EnvironmentWrites] for what a failed read may do. */
    private val environmentWrites = EnvironmentWrites(vault)
    /** The vault was read in this process; only then may cache entries of machines it does not list be removed. */
    private var vaultRead = false
    private val initialized = viewModelScope.async {
        try {
            vaultMutex.withLock {
                _environments.value = withContext(Dispatchers.IO) { environmentWrites.load() }
                vaultRead = true
                // Warm up the device DPoP proof key alongside startup so the first connect does not block on Keystore.
                if (_environments.value.any { it.tokenType == AccessTokenType.DPoP }) {
                    viewModelScope.launch(Dispatchers.IO) {
                        try { DeviceDpopKey.loadOrCreate() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { _notice.value = "Saved credentials could not be unlocked. Pair this device again." }
    }
    /** Loaded independently of [initialized] so non-SSH startup and shell cache restore never wait on `ssh-host-keys.v1`. */
    private val hostKeysInitialized = viewModelScope.async {
        try {
            val loaded = withContext(Dispatchers.IO) { vault.readHostKeys() }
            vaultMutex.withLock {
                if (!hostKeysLoaded) {
                    hostKeys = loaded
                    hostKeysLoaded = true
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Host keys remain empty; SSH prompts will ask for trust. */ }
    }
    private suspend fun awaitHostKeys(): List<SshHostKey> {
        hostKeysInitialized.await()
        return hostKeys
    }

    /**
     * Writes a machine's last synchronized shell checkpoint ([T3Client.shellCheckpointed]) to [shellCache], debounced and
     * off the main thread; only saved machines are written. Its scope outlives this model, so the flush in [onCleared]
     * completes; the store's process-wide ticket order keeps that late flush from undoing a successor's forget.
     */
    private val shellCacheWriter = ShellCacheWriter(shellCache, CoroutineScope(SupervisorJob() + Dispatchers.IO), snapshot = { id ->
        if (_environments.value.any { it.id == id }) client.shellCacheEntry(id) else null
    })
    /** Machines whose cache entry was read (or forgotten) in this process: read at most once, never after a forget. Main thread. */
    private val shellCacheRead = mutableSetOf<String>()
    /** Machines whose cache read is running. Main thread. */
    private val shellCacheReading = mutableSetOf<String>()
    /** Legacy snapshot store retained only to clear stale files when an environment is removed/forgotten. */
    private val threadSnapshotStore = EncryptedThreadSnapshotStore.get(application)

    init {
        // The cold start shows the last-used machine's cached rows as soon as they and the vault are loaded; nothing waits
        // for the file (see [readShellCacheInBackground]).
        prefs.getString(LAST_ENVIRONMENT, null)?.let { envId ->
            readShellCacheInBackground(envId)
        }
    }

    init {
        viewModelScope.launch {
            initialized.await()
            if (vaultRead) {
                val savedIds = _environments.value.mapTo(HashSet()) { it.id }
                shellCacheWriter.retainOnly(savedIds)
                threadDiskCache.retainOnly(savedIds)
            }
        }
        // Only synchronized shell state is cached: a checkpoint schedules a write, and a dropped connection writes the
        // last checkpoint at once (rows a catch-up applied before its marker never reach the disk).
        viewModelScope.launch { clientSlot.shellCheckpointed.collect(shellCacheWriter::changed) }
        viewModelScope.launch {
            state.map { it.environment?.id to it.connection }.distinctUntilChanged().collect { (id, connection) ->
                if (id != null && (connection == ConnectionStatus.Disconnected || connection == ConnectionStatus.Error)) {
                    shellCacheWriter.flush(id)
                    threadDiskCache.flushAll()
                }
            }
        }
        viewModelScope.launch { clientSlot.routeHints.collect { hints -> learnRoutes(hints) } }
        viewModelScope.launch {
            combine(state.map { Triple(it.connection, it.environment?.id, it.activeRoute) }.distinctUntilChanged(), _environments) { _, _ -> }
                .collect { refreshRouteMonitor() }
        }
        viewModelScope.launch {
            state.map { it.connection to it.environment?.id }.distinctUntilChanged().collect { (connection, id) ->
                if (connection == ConnectionStatus.Error || connection == ConnectionStatus.Disconnected) connectionDropped(id)
            }
        }
        viewModelScope.launch {
            combine(state.map { it.connection to it.environment?.name }.distinctUntilChanged(), _keepConnected, _working) { _, _, _ -> }
                .collect { postKeepAliveCheck() }
        }
        viewModelScope.launch { ConnectionKeepAlive.disconnectRequests.collect { disconnect() } }
        viewModelScope.launch { portForwards.stoppedNotices.collect(::syncForwardBanner) }
        watchKeepAliveService()
    }

    /** The service ending on its own (startForeground refused, timeout) counts as a refused start for this connection. */
    private fun watchKeepAliveService() {
        keepAliveWatch?.cancel()
        val control = keepAliveControl
        keepAliveWatch = viewModelScope.launch {
            combine(control.running, control.starting) { _, _ -> }.collect {
                if (keepAlive && !control.running.value && !control.starting.value) { keepAliveRefused = true; stopKeepAlive(releaseBackground = true) }
            }
        }
    }

    private fun action(failure: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            _notice.value = null
            try { block() }
            catch (e: CancellationException) {
                // A stray cancellation (e.g. an inner timeout) while this job is alive is a failure, never silence.
                coroutineContext.ensureActive(); _notice.value = failure
            }
            catch (e: CommandNotSent) {
                _notice.value = e.message?.takeIf { it.isNotBlank() } ?: failure
            }
            catch (e: ServerRejected) {
                _notice.value = e.serverMessage ?: e.message?.takeIf { it.isNotBlank() } ?: failure
            }
            catch (e: UncertainOutcomeException) {
                _notice.value = e.message?.takeIf { it.isNotBlank() } ?: UNCERTAIN_MESSAGE
            }
            catch (e: Exception) {
                val rejected = e.cause as? ServerRejected
                _notice.value = rejected?.serverMessage ?: e.message?.takeIf { it.isNotBlank() && rejected != null } ?: failure
            }
        }
    }

    /** A mutation the user started; counted so a route switch never abandons it. */
    private fun mutation(failure: String, block: suspend () -> Unit) = action(failure) { mutationsInFlight.tracked { block() } }

    private fun connectionAction(failure: String, kind: ConnectionKind = ConnectionKind.Saved, block: suspend () -> Unit): Job =
        connectionAction(failure, kind, silent = false, block)

    private fun connectionAction(failure: String, kind: ConnectionKind, silent: Boolean, block: suspend () -> Unit): Job {
        backgroundDisconnectJob?.cancel(); backgroundDisconnectJob = null
        reconnectWhenOnline = null
        keepAliveLatched = false
        val epoch = ++connectionEpoch
        silentAttemptEpoch = if (silent) epoch else null
        attemptEnvironmentId = null
        autoConnectPending = false
        connectionJob?.cancel()
        _sshHostKey.value = null
        if (kind != ConnectionKind.Ssh) _sshLogin.value = null
        pendingInput = null
        if (silent) {
            // Nothing on screen changes until it connects: the server update card says it is reconnecting.
            _working.value = false
        } else {
            // A lost-forward banner a failure replaced unseen comes back; one on screen now is consumed by this attempt.
            _notice.value = connectionNotice(); _working.value = true
            _connectionAttempt.value = ConnectionAttempt(epoch, kind, ConnectionPhase.Testing, "Testing connection…")
        }
        connectionJob = viewModelScope.launch {
            try {
                initialized.await()
                connectionMutex.withLock {
                    if (!(foreground || keepAlive) || epoch != connectionEpoch) return@withLock
                    try {
                        block()
                        if (epoch == connectionEpoch) {
                            // What a normal attempt clears when it starts, a silent one clears once it connects.
                            if (silent) _notice.value = connectionNotice()
                            _connectionAttempt.value = ConnectionAttempt(epoch, kind, ConnectionPhase.Succeeded, "Connected")
                            _sshLogin.value = null
                            if (state.value.connection == ConnectionStatus.Connected) liveEnvironment = selectedEnvironment ?: state.value.environment?.forStorage()
                            (selectedEnvironment ?: state.value.environment)?.id?.let { id ->
                                if (state.value.connection == ConnectionStatus.Connected) clearSignInRejected(id)
                                prefs.edit().putString(LAST_ENVIRONMENT, id).apply()
                                _machineProbes.update { it + (id to MachineProbe.Online) }
                            }
                        }
                    } catch (e: CancellationException) {
                        coroutineContext.ensureActive()
                        if (epoch == connectionEpoch) { pendingInput = null; connectionFailed(epoch, kind, failure) }
                    } catch (e: SshHostKeyException) {
                        if (epoch == connectionEpoch) {
                            if (e.changed) {
                                pendingInput = null
                                showAttemptFailure(epoch, kind, "SSH host key changed for ${e.presented.host}:${e.presented.port}. Connection blocked. Verify the server key independently before changing your saved trust.")
                            } else if (!foreground || silent) {
                                // A background (keep-alive) or silent attempt never raises the trust prompt; it fails like any other attempt.
                                pendingInput = null
                                connectionFailed(epoch, kind, "Confirm the SSH host fingerprint in Temu3Code to reconnect.")
                            } else {
                                _sshHostKey.value = e.presented
                                _connectionAttempt.value = ConnectionAttempt(epoch, kind, ConnectionPhase.AwaitingTrust, "Confirm the SSH host fingerprint to continue.")
                            }
                        }
                    } catch (e: SshLoginRequired) {
                        // Every route before it failed and SSH is the last option: ask for the login, like a plain SSH connect.
                        if (epoch == connectionEpoch) {
                            pendingInput = null
                            // A silent attempt never prompts; should one get here, it fails quietly.
                            if (silent) connectionFailed(epoch, kind, failure) else { _connectionAttempt.value = ConnectionAttempt(); _sshLogin.value = e.input }
                        }
                    } catch (e: QuietStartupFailure) {
                        if (epoch == connectionEpoch) { pendingInput = null; if (silent) connectionFailed(epoch, kind, failure) else quietStartupFailed(epoch, e.environmentId) }
                    } catch (e: SshConnectionException) {
                        if (epoch == connectionEpoch) { pendingInput = null; connectionFailed(epoch, kind, e.message ?: failure) }
                    } catch (e: PairingException) {
                        if (epoch == connectionEpoch) { pendingInput = null; connectionFailed(epoch, kind, e.message ?: failure) }
                    } catch (_: Exception) {
                        if (epoch == connectionEpoch) { pendingInput = null; connectionFailed(epoch, kind, failure) }
                    }
                }
            } finally { if (epoch == connectionEpoch) _working.value = false }
        }
        return connectionJob!!
    }

    /** A silent attempt's failure changes nothing on screen (a changed SSH host key still shows, see [showAttemptFailure]). */
    private fun connectionFailed(epoch: Long, kind: ConnectionKind, message: String) {
        if (silentAttemptEpoch != epoch) showAttemptFailure(epoch, kind, message)
    }

    private fun showAttemptFailure(epoch: Long, kind: ConnectionKind, message: String) {
        showConnectionFailure(message)
        _connectionAttempt.value = ConnectionAttempt(epoch, kind, ConnectionPhase.Failed, message)
    }

    /**
     * The cold-start connect found its machine unreachable: no notice, and the failed selection is cleared so the machine
     * list (with that machine's probe) is shown instead of its empty thread screen.
     */
    private fun quietStartupFailed(epoch: Long, environmentId: String) {
        quietFailedEpoch = epoch
        _machineProbes.update { it + (environmentId to MachineProbe.Unreachable) }
        // Deselected, not forgotten: the machine's retained rows, resume cursor and cache entry stay for the next attempt.
        if (state.value.environment?.id == environmentId && state.value.connection != ConnectionStatus.Connected) client.deselectEnvironment(environmentId)
        if (selectedEnvironment?.id == environmentId) selectedEnvironment = null
        if (attemptEnvironmentId == environmentId) attemptEnvironmentId = null
        _connectionAttempt.value = ConnectionAttempt()
    }

    private fun connectionStage(message: String) {
        if (silentAttemptEpoch == connectionEpoch) return
        _connectionAttempt.update { it.copy(phase = ConnectionPhase.Testing, message = message) }
    }

    /**
     * Applies [change] to what the vault holds now (see [EnvironmentWrites]), so a write never brings back an older copy
     * such as a token the widget renewed since this model read the vault. [_environments] then shows what was stored.
     * Call under [vaultMutex] after [initialized]; [change] must not block. [newPairing] marks a write that may replace a
     * vault never readable in this process.
     */
    private suspend fun save(newPairing: Boolean = false, change: (List<SavedEnvironment>) -> List<SavedEnvironment>) {
        val hints = unsavedHints.toMap()
        val stored = withContext(Dispatchers.IO) {
            environmentWrites.write(newPairing) { current ->
                change(current).map { environment -> hints[environment.id]?.fold(environment) { e, h -> e.withRouteHints(h) } ?: environment }
                    .map { it.forStorage() }
            }
        }
        stored.forEach { unsavedHints.remove(it.id) }
        val removedIds = _environments.value.filter { previous -> stored.none { it.id == previous.id } }.map { it.id }
        val removed = removedIds.isNotEmpty()
        _environments.value = stored
        // A forgotten machine, or a new pairing over a vault never readable here: its rows must not stay on the device.
        if (removed || newPairing) {
            val savedIds = stored.mapTo(HashSet()) { it.id }
            shellCacheWriter.retainOnly(savedIds)
            threadDiskCache.retainOnly(savedIds)
            removedIds.forEach { id ->
                threadSnapshotStore.clearAsync(id)
                prefs.edit().remove("$LAST_THREAD_PREFIX$id").apply()
            }
        }
    }

    private suspend fun readShellCache(environmentId: String): CachedShell? =
        try { shellCache.read(environmentId) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    /**
     * Restores [cached] rows of [environmentId] into the client (never live: no reads or writes until the connection's
     * `synchronized` marker), once per machine per process, only while it is saved, never after it was forgotten (here,
     * or in the store since [ticket]) and only while its connection has not subscribed the shell ([T3Client.restoreShell]).
     */
    private fun restoreShellCache(environmentId: String, cached: CachedShell?, ticket: ShellCacheTicket) {
        if (!shellCacheRead.add(environmentId) || cached == null || _environments.value.none { it.id == environmentId }) return
        if (!shellCache.valid(environmentId, ticket)) return
        // Marked first: these rows are what the store holds, whether or not the client still takes them.
        shellCacheWriter.markWritten(cached)
        client.restoreShell(cached)
    }

    /**
     * Reads [environmentId]'s cached rows unless this process already did (or holds newer rows). Never awaited: a stalled
     * file or Keystore call must not hold up a connection, so the rows show only if they arrive before it subscribes the shell.
     */
    private fun readShellCacheInBackground(environmentId: String) {
        if (environmentId in shellCacheRead || !shellCacheReading.add(environmentId)) return
        // Taken before the read: a forget while it runs invalidates what it returns.
        val ticket = shellCache.ticket(environmentId)
        viewModelScope.launch {
            try {
                val cached = readShellCache(environmentId)
                initialized.await()
                restoreShellCache(environmentId, cached, ticket)
            } finally { shellCacheReading.remove(environmentId) }
        }
    }

    /**
     * Stores a renewed DPoP token over the same session's older token only; a newer pairing's token is never replaced.
     * Returns whether the vault holds [renewed]'s token afterwards, read back from it rather than taken from what was
     * written (a write can return without committing); false keeps the renewer's chain for the next store.
     */
    internal suspend fun saveRenewedToken(renewed: SavedEnvironment, replaces: Set<String>): Boolean {
        initialized.await()
        return vaultMutex.withLock {
            save { saved -> saved.map { if (it.id == renewed.id && it.accessToken in replaces) it.withTokenOf(renewed) else it } }
            _environments.value.any { it.id == renewed.id && it.accessToken == renewed.accessToken }
        }
    }

    /**
     * The live connection is being given up on purpose for [targetId] (null: for no saved machine, or forgetting it): when
     * that leaves the current machine, its forwards end without a lost-forward notice and its banner goes too. Called
     * only where the old connection is actually dropped, never before a prompt that could still be cancelled.
     */
    private fun leaveMachine(targetId: String? = null) {
        val current = state.value.environment?.id ?: return
        if (targetId == current) return
        portForwards.releaseAll()
        forwardBanner?.let { (_, message) -> if (_notice.value == message) _notice.value = null }
        forwardBanner = null; forwardBannerDisplaced = false; forwardBannerRestored = false
    }

    private suspend fun disconnectCurrent() {
        liveEnvironment = null
        tunnelMonitor?.cancel(); tunnelMonitor = null
        val closing = tunnel; tunnel = null
        val handle = clientSlot.handle
        val detachedEndpoint = handle.sshEndpoint
        handle.sshEndpoint = null
        client.disconnect()
        if (detachedEndpoint != null || closing != null) {
            viewModelScope.launch(NonCancellable + Dispatchers.IO) {
                runCatching { detachedEndpoint?.close() }
                runCatching { closing?.close() }
            }
        }
    }

    /**
     * Parks the current foreground [LiveClientHandle] back into [inboxController]'s persistent pool
     * when switching to another scoped machine so its WebSocket & SSH tunnel stay continuously live.
     */
    private suspend fun parkOrDisconnectCurrent(nextEnvironmentId: String? = null) {
        val currentEnv = state.value.environment
        val currentLive = state.value.connection == ConnectionStatus.Connected
        val canPark = !watchMode &&
            currentEnv != null &&
            currentEnv.id != nextEnvironmentId &&
            currentEnv.id in _scopedMachineIds.value &&
            currentLive
        if (!canPark) {
            disconnectCurrent()
            return
        }
        liveEnvironment = null
        tunnelMonitor?.cancel(); tunnelMonitor = null
        val detachedTunnel = tunnel
        tunnel = null
        val oldHandle = clientSlot.handle
        if (detachedTunnel != null && oldHandle.sshEndpoint == null) {
            oldHandle.sshEndpoint = InboxSshEndpoint(detachedTunnel.baseUrl, { runCatching { detachedTunnel.close() } }, active = detachedTunnel.active)
        }
        val fresh = clientSlot.newFreshHandle()
        fresh.client.setBackgroundPoolMode(false)
        fresh.client.setWatchCompactMode(watchMode)
        fresh.client.setAppForeground(foreground)
        val previous = clientSlot.swap(fresh)
        client = fresh.client
        inboxController.onClientState(state.value)
        inboxController.parkLiveSession(currentEnv, previous)
    }

    /**
     * Zero-handshake hot swap to an already-[ConnectionStatus.Connected] pooled [LiveClientHandle],
     * serialized through [connectionAction] / [connectionMutex]. Returns true when promoted from the pool.
     */
    private fun tryHotSwapToPooled(environment: SavedEnvironment): Boolean {
        if (watchMode) return false
        val pooledPreview = inboxController.pooledClientState(environment.id) ?: return false
        if (pooledPreview.connection != ConnectionStatus.Connected) return false
        if (draft.value != null && environment.id != drafts.environmentId) clearDraft()
        val kind = if (environment.ssh != null) ConnectionKind.Ssh else ConnectionKind.Saved
        val failure = if (kind == ConnectionKind.Ssh) SSH_FAILURE else "Could not connect. Check the server or pair again if access has expired."
        connectionAction(failure, kind) {
            val epoch = connectionEpoch
            leaveMachine(environment.id)
            val target = _environments.value.firstOrNull { it.id == environment.id } ?: throw MachineRemovedException()
            val pooled = inboxController.checkoutLiveSession(target.id, requireConnected = true)
            val pooledState = pooled?.client?.state?.value
            if (pooled == null || pooledState?.connection != ConnectionStatus.Connected) {
                if (pooled != null) {
                    viewModelScope.launch(NonCancellable + Dispatchers.IO) { runCatching { pooled.close() } }
                }
                connectThroughPlan(target)
                return@connectionAction
            }
            inboxController.setPrimaryTargetEnvironment(target.id)
            val currentEnv = state.value.environment
            val currentLive = state.value.connection == ConnectionStatus.Connected
            val shouldParkCurrent = currentEnv != null &&
                currentEnv.id != target.id &&
                currentEnv.id in _scopedMachineIds.value &&
                currentLive
            autoReconnectJob?.cancel(); autoReconnectJob = null
            tunnelMonitor?.cancel(); tunnelMonitor = null
            val detachedTunnel = tunnel
            tunnel = null
            val oldHandle = clientSlot.handle
            if (detachedTunnel != null && oldHandle.sshEndpoint == null) {
                oldHandle.sshEndpoint = InboxSshEndpoint(detachedTunnel.baseUrl, { runCatching { detachedTunnel.close() } }, active = detachedTunnel.active)
            }
            pooled.client.setBackgroundPoolMode(false)
            pooled.client.setWatchCompactMode(watchMode)
            pooled.client.setAppForeground(foreground)
            val previous = clientSlot.swap(pooled)
            client = pooled.client
            val latestEnv = target.forStorage()
            selectedEnvironment = latestEnv
            liveEnvironment = latestEnv
            clearSignInRejected(target.id)
            prefs.edit().putString(LAST_ENVIRONMENT, target.id).apply()
            inboxController.onClientState(state.value)
            if (shouldParkCurrent) {
                inboxController.parkLiveSession(currentEnv, previous)
            } else {
                viewModelScope.launch(NonCancellable + Dispatchers.IO) { runCatching { previous.close() } }
            }
            val endpoint = pooled.sshEndpoint
            val endpointActive = endpoint?.active
            if (endpoint != null && endpointActive != null) {
                tunnelMonitor = viewModelScope.launch {
                    endpointActive.filter { !it }.first()
                    connectionMutex.withLock {
                        if (clientSlot.handle === pooled && pooled.sshEndpoint === endpoint) {
                            val closingEndpoint = pooled.sshEndpoint
                            pooled.sshEndpoint = null
                            withContext(NonCancellable + Dispatchers.IO) { client.disconnect() }
                            if (closingEndpoint != null) {
                                viewModelScope.launch(NonCancellable + Dispatchers.IO) { runCatching { closingEndpoint.close() } }
                            }
                            showConnectionFailure("SSH tunnel closed. Reconnect to refresh; pending command outcomes may be uncertain.")
                        }
                    }
                }
            }
            val lastPong = pooled.client.millisSinceLastPong()
            if (lastPong == null || lastPong > RETAINED_CONNECTION_FRESHNESS_MS) {
                val swapEpoch = epoch
                viewModelScope.launch {
                    val ok = pooled.client.verifyLink(LINK_CHECK_TIMEOUT_MS)
                    if (!ok && connectionEpoch == swapEpoch && foreground && clientSlot.handle === pooled) {
                        connect(target)
                    }
                }
            }
        }
        attemptEnvironmentId = environment.id
        return true
    }

    fun pair(url: String, name: String, allowInsecureHttp: Boolean) { connectionAction("Pairing failed. Check the link, server address and certificate, then try again.", ConnectionKind.Pairing) {
        clearDraft()
        leaveMachine()
        disconnectCurrent()
        connectionStage("Testing pairing link and exchanging credentials…")
        initialized.await()
        val paired = client.pair(url, name, allowInsecureHttp)
        // Re-pairing keeps the learned routes; the hints of this connection then refresh them.
        val environment = vaultMutex.withLock {
            // A new pairing: its token replaces the stored one on purpose.
            save(newPairing = true) { saved -> saved.filterNot { it.id == paired.id } + paired.withLearnedRoutesOf(saved) }
            _environments.value.first { it.id == paired.id }
        }
        // A new token: the rejected sign-in it replaces no longer holds back reconnects.
        clearSignInRejected(paired.id)
        selectedEnvironment = environment
        connectionStage("Opening T3 session…")
        client.connect(environment)
    } }

    /**
     * The user picked [environment] from the machine list or rail. Returning to the machine that is already live (fresh
     * pong) or still connecting reuses that session as is; only a different machine, or a dead or stale session,
     * connects (and [connectThroughPlan] closes the previous one first).
     */
    fun selectMachine(environment: SavedEnvironment) {
        // Picking another machine abandons a notification tap still waiting for its own.
        if (pendingOpen?.environmentId != environment.id) dropPendingOpen()
        chooseMachine(environment)
    }

    private fun chooseMachine(environment: SavedEnvironment) {
        // A tap on the machine the cold-start connect is reaching makes that attempt the user's: it then asks for an SSH
        // login and reports a failure like any connect.
        if (quietAttemptEpoch == connectionEpoch && _working.value && attemptEnvironmentId == environment.id) { quietAttemptEpoch = null; return }
        if (reusableSession(environment.id)) return
        if (tryHotSwapToPooled(environment)) return
        connect(environment)
    }

    private fun reusableSession(environmentId: String): Boolean {
        val current = state.value
        if (_sshLogin.value != null || _sshHostKey.value != null) return false
        if (_working.value) return attemptEnvironmentId == environmentId
        return current.environment?.id == environmentId && current.connection == ConnectionStatus.Connected &&
            client.millisSinceLastPong()?.let { it <= RETAINED_CONNECTION_FRESHNESS_MS } == true
    }

    fun connect(environment: SavedEnvironment) { startConnect(environment, quiet = false) }

    /**
     * A [quiet] attempt (the cold-start connect) does not start when only SSH without a saved login is left (that would
     * prompt), and while it stays quiet ([quietAttemptEpoch]) an unreachable machine fails without a notice (see
     * [connectThroughPlan]). Null when no attempt started.
     */
    private fun startConnect(environment: SavedEnvironment, quiet: Boolean): Job? {
        val input = environment.ssh?.let { environment.sshInput() }
        val needsLogin = input != null && !input.hasSavedLogin() && environment.candidateRoutes().all { it.kind == RouteKind.Ssh }
        if (quiet && needsLogin) return null
        if (draft.value != null && environment.id != drafts.environmentId) clearDraft()
        // Only SSH is left and its login is not saved: ask right away, without a connection attempt.
        if (needsLogin) { cancelSsh(); _sshLogin.value = input; return null }
        val attempt: suspend () -> Unit = {
            // The block runs only while its epoch is current.
            val epoch = connectionEpoch
            leaveMachine(environment.id)
            connectThroughPlan(environment, quiet = if (quiet) ({ quietAttemptEpoch == epoch }) else null)
        }
        val job = if (input != null) connectionAction(SSH_FAILURE, ConnectionKind.Ssh, attempt)
        else connectionAction("Could not connect. Check the server or pair again if access has expired.", block = attempt)
        if (quiet) quietAttemptEpoch = connectionEpoch
        attemptEnvironmentId = environment.id
        return job
    }

    fun connectSsh(input: SshConnectionInput) { connectionAction(SSH_FAILURE, ConnectionKind.Ssh) { openSsh(input) } }

    /**
     * Walks [requested]'s connection plan (its latest saved copy), from [startAt] when given: direct routes in one
     * [TrefoilClient.connect] call per run, SSH in its slot when its login is saved. Without a saved login SSH is skipped
     * when a later route (the tunnel) exists; as the last option it asks for the login when [interactive], else fails.
     *
     * Routes that cannot work on plain cellular are left out ([usableRoutes]); when the network stops being plain cellular
     * during the attempt, they are tried before it fails (through the client, so the URL policy still applies).
     *
     * While [quiet] holds (the cold-start connect, see [startConnect]), a machine without SSH is probed alongside the
     * attempt; a failure ends quietly ([QuietStartupFailure]) only when that probe finds the machine unreachable. Anything
     * a probe reports otherwise (sign-in rejected, blocked address, another machine, a server that answers while the
     * session fails) and every SSH failure or login prompt is a normal failure.
     */
    private suspend fun connectThroughPlan(
        requested: SavedEnvironment,
        startAt: EnvironmentRoute? = null,
        interactive: Boolean = true,
        quiet: (() -> Boolean)? = null,
    ) {
        inboxController.setPrimaryTargetEnvironment(requested.id)
        inboxController.setPrimaryConnecting(true)
        inboxController.checkoutLiveSession(requested.id)?.let { stalePooled ->
            viewModelScope.launch(NonCancellable + Dispatchers.IO) { runCatching { stalePooled.close() } }
        }
        try {
            parkOrDisconnectCurrent(requested.id)
            // A request made before its machine was forgotten never connects it (nor pairs it anew).
            val environment = _environments.value.firstOrNull { it.id == requested.id } ?: throw MachineRemovedException()
            selectedEnvironment = environment.forStorage()
            readShellCacheInBackground(environment.id)
            val fullPlan = environment.candidateRoutes().let { plan -> startAt?.let { start -> plan.dropWhile { !sameRoute(it, start) } }?.ifEmpty { null } ?: plan }
            val plan = usableRoutes(fullPlan, cellularOnly)
            val skipped = fullPlan.filter { route -> plan.none { it === route } }
            val input = environment.ssh?.let { environment.sshInput() }
            // No leg connects for a machine forgotten while the plan runs; one that connected anyway is closed again.
            fun ensureSaved() { if (_environments.value.none { it.id == environment.id }) throw MachineRemovedException() }
            val direct: suspend (List<EnvironmentRoute>) -> Unit = { routes ->
                ensureSaved()
                client.connect(environment, routes)
                try { ensureSaved() } catch (e: MachineRemovedException) { client.disconnect(); throw e }
            }
            val keys = if (environment.ssh != null) awaitHostKeys() else emptyList()
            val reachability = if (quiet != null && environment.ssh == null) viewModelScope.async {
                try { machineProbe(environment, keys) } catch (e: CancellationException) { throw e } catch (_: Exception) { MachineProbe.Unknown }
            } else null
            try {
                var failure: Exception? = null
                var outcome = try { walkConnectionPlan(plan, input?.hasSavedLogin() == true, ::connectionStage, direct, ssh = { ensureSaved(); openSsh(checkNotNull(input)) }) }
                catch (e: CancellationException) { throw e } catch (e: MachineRemovedException) { throw e } catch (e: SshHostKeyException) { throw e }
                catch (e: Exception) { failure = e; null }
                if (outcome != PlanOutcome.Connected && skipped.isNotEmpty() && cellularOnly != true) {
                    // Left out on plain cellular (only LAN and Tailnet routes are), and the network changed since. Its rejection
                    // of the saved sign-in is reported like the main walk's; any other failure keeps the main walk's.
                    outcome = try { walkConnectionPlan(skipped, false, ::connectionStage, direct, ssh = {}) }
                    catch (e: CancellationException) { throw e } catch (e: MachineRemovedException) { throw e }
                    catch (e: Exception) { failure = failure.orRejection(e); outcome }
                }
                when (outcome) {
                    PlanOutcome.Connected -> return
                    PlanOutcome.NeedsSshLogin -> {
                        if (interactive && quiet?.invoke() != true && input != null) throw SshLoginRequired(input)
                        throw PairingException("Could not reach this machine without your SSH login. Connect to sign in again.")
                    }
                    null -> {
                        val error = checkNotNull(failure)
                        if (error.isAuthRejectedFailure()) _authRejected.update { it + (environment.id to (error.message ?: "Session expired; pair again.")) }
                        // Quiet only when the connect itself failed to reach the machine: a sign-in rejected, an address refused by
                        // the URL policy or anything after a successful session check is shown, whatever the probe found.
                        if (reachability != null && error.isUnreachableFailure() && reachability.await() == MachineProbe.Unreachable && quiet?.invoke() == true)
                            throw QuietStartupFailure(environment.id)
                        throw error
                    }
                }
            } finally { reachability?.cancel() }
        } finally {
            inboxController.setPrimaryConnecting(false)
        }
    }

    private suspend fun openSsh(input: SshConnectionInput) {
        sshInputValidationError(input)?.let { throw SshConnectionException(it) }
        leaveMachine(input.savedEnvironmentId)
        disconnectCurrent()
        val normalized = input.copy(host = input.host.trim(), username = input.username.trim())
        initialized.await()
        val saved = normalized.savedEnvironmentId?.let { id -> _environments.value.firstOrNull { it.id == id && it.ssh != null } }
        // A reconnect of a machine forgotten meanwhile must not turn into a new pairing.
        if (normalized.savedEnvironmentId?.let { id -> _environments.value.none { it.id == id } } == true) throw MachineRemovedException()
        saved?.let { readShellCacheInBackground(it.id) }
        val currentKeys = awaitHostKeys()
        val expected = currentKeys.firstOrNull { it.host.equals(normalized.host, ignoreCase = true) && it.port == normalized.port }?.fingerprint
            ?: saved?.ssh?.takeIf { it.host.equals(normalized.host, ignoreCase = true) && it.port == normalized.port }?.fingerprint
        pendingInput = normalized
        connectionStage("Testing SSH login and locating the T3 server…")
        val opened = connector.open(normalized, expected, lowPower = watchMode)
        pendingInput = null
        var adopted = false
        try {
            coroutineContext.ensureActive()
            // A saved identity is verified by T3Client before its bearer token is sent.
            val environment = if (saved == null) {
                connectionStage("Obtaining a T3 pairing credential…")
                val credential = opened.issuePairingCredential()
                val link = opened.baseUrl.trimEnd('/') + "/pair#token=" + java.net.URLEncoder.encode(credential, "UTF-8")
                client.pair(link, normalized.name)
            } else saved.copy(baseUrl = opened.baseUrl)
            val configured = environment.copy(
                name = saved?.let { normalized.reconnectName(it.name) } ?: normalized.name,
                ssh = normalized.savedProfile(opened.hostKey),
            )
            connectionStage("Testing T3 session through the SSH tunnel…")
            client.connect(configured)
            coroutineContext.ensureActive()
            check(opened.active.value) { "SSH tunnel closed" }
            // The vault's learned routes are newer than the copy this attempt started from (and survive re-pairing). A
            // saved machine keeps the vault's token: it may have been renewed (here or by the widget) since it was read.
            vaultMutex.withLock {
                save(newPairing = saved == null) { stored ->
                    if (saved == null) stored.filterNot { it.id == configured.id } + configured.withLearnedRoutesOf(stored)
                    else stored.withReconnected(configured, saved.name)
                }
            }
            if (saved == null) clearSignInRejected(configured.id)
            // Forgotten while this reconnect was in flight: do not adopt a session for a machine that is no longer saved
            // (the finally block closes the tunnel and the client), and do not let the plan try another route.
            if (_environments.value.none { it.id == configured.id }) throw MachineRemovedException()
            selectedEnvironment = _environments.value.firstOrNull { it.id == configured.id } ?: configured.forStorage()
            // Renamed while this attempt ran: the session it just opened still carries the earlier label.
            selectedEnvironment?.name?.takeIf { it != configured.name }?.let { client.renameEnvironment(configured.id, it) }
            tunnel = opened; adopted = true
            clientSlot.handle.sshEndpoint = InboxSshEndpoint(opened.baseUrl, { runCatching { opened.close() } }, active = opened.active)
            tunnelMonitor = viewModelScope.launch {
                opened.active.filter { !it }.first()
                connectionMutex.withLock {
                    if (tunnel === opened) {
                        client.disconnect(); tunnel = null
                        clientSlot.handle.closeSshOnly()
                        withContext(NonCancellable + Dispatchers.IO) { opened.close() }
                        showConnectionFailure("SSH tunnel closed. Reconnect to refresh; pending command outcomes may be uncertain.")
                    }
                }
            }
        } finally {
            if (!adopted) { client.disconnect(); withContext(NonCancellable + Dispatchers.IO) { opened.close() } }
        }
    }

    fun trustSsh() {
        val input = pendingInput ?: return
        val key = _sshHostKey.value ?: return
        if (!input.host.equals(key.host, ignoreCase = true) || input.port != key.port) return
        _sshHostKey.value = null; pendingInput = null
        val trustEpoch = connectionEpoch
        action("Could not save SSH host trust.") {
            hostKeysInitialized.await()
            vaultMutex.withLock {
                val keys = hostKeys.filterNot { it.host.equals(key.host, ignoreCase = true) && it.port == key.port } + key
                withContext(Dispatchers.IO) { vault.writeHostKeys(keys) }
                hostKeys = keys
                hostKeysLoaded = true
            }
            if (foreground && connectionEpoch == trustEpoch) connectSsh(input)
        }
    }

    fun cancelSsh() {
        connectionEpoch++
        connectionJob?.cancel()
        pendingInput = null; _sshHostKey.value = null; _sshLogin.value = null
        _working.value = false
        _connectionAttempt.value = ConnectionAttempt()
    }

    private val selectThreadIntentSeq = AtomicLong(0L)
    private var selectThreadJob: Job? = null

    fun selectThreadFast(id: String): ClientState? {
        selectThread(id)
        val latest = state.value
        return if (latest.selectedThreadId == id) withUiOverlays(latest, null, working.value) else null
    }

    fun selectThread(id: String) {
        val intentSeq = selectThreadIntentSeq.incrementAndGet()
        selectThreadJob?.cancel()
        dropPendingOpen()
        clearDraft()
        val originEnvId = state.value.environment?.id
        // Synchronous in-memory cache fast path: populates selectedThreadId and cached messages on frame 0.
        clientSlot.trySelectCachedThread(id)
        originEnvId?.let { envId ->
            viewModelScope.launch(Dispatchers.IO) {
                if (selectThreadIntentSeq.get() != intentSeq) return@launch
                val prefKey = "$LAST_THREAD_PREFIX$envId"
                if (prefs.getString(prefKey, null) != id) {
                    prefs.edit().putString(prefKey, id).apply()
                }
            }
        }
        selectThreadJob = viewModelScope.launch {
            _notice.value = null
            try {
                withContext(Dispatchers.Default) {
                    if (selectThreadIntentSeq.get() != intentSeq) return@withContext
                    if (originEnvId != null && client.state.value.environment?.id != originEnvId) return@withContext
                    client.selectThread(id)
                }
            } catch (e: CancellationException) {
                if (selectThreadIntentSeq.get() != intentSeq) return@launch
                coroutineContext.ensureActive()
                _notice.value = "Could not open the thread. Reconnect and try again."
            } catch (_: Exception) {
                if (selectThreadIntentSeq.get() == intentSeq) {
                    _notice.value = "Could not open the thread. Reconnect and try again."
                }
            }
        }
    }
    /**
     * With a draft, the first message creates the thread (`launchThread`); otherwise it goes to the
     * selected thread. Every failed or uncertain send emits [sendFailed]. An uncertain launch keeps
     * the draft and its ids so it can be reconciled or explicitly resent without a duplicate.
     */
    fun send(text: String) = drafts.send(text)
    internal fun clearAttachmentError() { _attachmentError.value = null }
    /**
     * Stages validated image URIs shared from another app into [draftKey]'s composer attachments.
     * If a matching new-thread draft is already open, attaches directly; otherwise stages until [startDraft].
     */
    internal fun addSharedImages(draftKey: ComposerDraftKey, uriStrings: List<String>) {
        if (uriStrings.isEmpty()) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            _attachmentError.value = null
            val added = mutableListOf<PendingComposerAttachment>()
            var firstError: String? = null
            val seen = mutableSetOf<String>()
            withContext(Dispatchers.IO) {
                for (raw in uriStrings) {
                    if (!seen.add(raw)) continue
                    val uri = Uri.parse(raw)
                    readSharedImageAttachment(app, uri).onSuccess { item ->
                        val limitError = validateOutgoingAttachments((added + item).map { it.spec })
                        if (limitError != null) { if (firstError == null) firstError = limitError }
                        else added += item
                    }.onFailure { err ->
                        if (firstError == null) firstError = err.message ?: l10n("Could not attach shared image.", "无法添加分享的图片。")
                    }
                }
            }
            if (added.isNotEmpty()) {
                val activeDraft = draft.value
                val activeEnvId = state.value.environment?.id
                if (draftKey is ComposerDraftKey.NewThread && activeDraft != null && activeEnvId == draftKey.environmentId && activeDraft.projectId == draftKey.projectId) {
                    val key = "$activeEnvId:draft:${activeDraft.projectId}:${activeDraft.threadId}"
                    mergeComposerAttachments(key, added)
                } else {
                    pendingSharedImages.update { map ->
                        val current = map[draftKey].orEmpty()
                        val merged = current + added.filterNot { item -> current.any { it.uriString == item.uriString } }
                        map + (draftKey to merged)
                    }
                }
            }
            if (firstError != null) _attachmentError.value = firstError
        }
    }
    private fun mergeComposerAttachments(key: String, added: List<PendingComposerAttachment>) {
        if (added.isEmpty()) return
        _composerAttachments.update { map ->
            val existing = map[key].orEmpty()
            val accepted = mutableListOf<PendingComposerAttachment>()
            var firstError: String? = null
            val seen = existing.mapTo(mutableSetOf()) { it.uriString }
            for (item in added) {
                if (!seen.add(item.uriString)) continue
                val limitError = validateOutgoingAttachments((existing + accepted + item).map { it.spec })
                if (limitError != null) { if (firstError == null) firstError = limitError }
                else accepted += item
            }
            if (firstError != null) _attachmentError.value = firstError
            if (accepted.isEmpty()) map else map + (key to (existing + accepted))
        }
    }
    internal fun addComposerAttachments(key: String, uriStrings: List<String>) {
        if (uriStrings.isEmpty()) return
        viewModelScope.launch {
            _attachmentError.value = null
            val existing = _composerAttachments.value[key].orEmpty()
            val resolver = getApplication<Application>().contentResolver
            val added = mutableListOf<PendingComposerAttachment>()
            var firstError: String? = null
            val seenUris = existing.mapTo(mutableSetOf()) { it.uriString }
            withContext(Dispatchers.IO) {
                for (raw in uriStrings) {
                    if (!seenUris.add(raw)) continue
                    val uri = android.net.Uri.parse(raw)
                    val parsed = readDocumentAttachment(resolver, uri)
                    parsed.onSuccess { item ->
                        val limitError = validateOutgoingAttachments((existing + added + item).map { it.spec })
                        if (limitError != null) { if (firstError == null) firstError = limitError }
                        else added += item
                    }.onFailure { err ->
                        if (firstError == null) firstError = err.message ?: l10n("Could not attach file.", "无法添加附件。")
                    }
                }
            }
            if (added.isNotEmpty()) {
                _composerAttachments.update { map -> map + (key to (map[key].orEmpty() + added)) }
            }
            if (firstError != null) _attachmentError.value = firstError
        }
    }
    internal fun removeComposerAttachment(key: String, localId: String) {
        _attachmentError.value = null
        _composerAttachments.update { map ->
            val next = map[key].orEmpty().filterNot { it.localId == localId }
            if (next.isEmpty()) map - key else map + (key to next)
        }
    }
    internal fun replaceComposerAttachment(key: String, localId: String, newPath: String) {
        viewModelScope.launch {
            _attachmentError.value = null
            val existing = _composerAttachments.value[key].orEmpty()
            val target = existing.firstOrNull { it.localId == localId } ?: return@launch
            val replaced = withContext(Dispatchers.IO) {
                val file = File(newPath)
                if (!file.isFile) {
                    return@withContext Result.failure<PendingComposerAttachment>(
                        IllegalStateException(l10n("Annotated image file not found.", "未找到标注后的图片文件。")),
                    )
                }
                val stem = target.spec.name.substringBeforeLast('.', target.spec.name).ifBlank { "image" }
                val newName = "$stem.png"
                validateAttachmentUploadSpec(newName, "image/png", file.length()).map { spec ->
                    PendingComposerAttachment(localId = localId, uriString = file.absolutePath, spec = spec)
                }
            }
            replaced.onSuccess { updated ->
                val candidateList = existing.map { if (it.localId == localId) updated else it }
                val limitErr = validateOutgoingAttachments(candidateList.map { it.spec })
                if (limitErr != null) {
                    _attachmentError.value = limitErr
                } else {
                    _composerAttachments.update { map ->
                        val cur = map[key].orEmpty()
                        if (cur.none { it.localId == localId }) map
                        else map + (key to cur.map { if (it.localId == localId) updated else it })
                    }
                }
            }.onFailure { err ->
                _attachmentError.value = err.message ?: l10n("Could not replace image.", "无法替换标注后的图片。")
            }
        }
    }
    private fun clearComposerAttachments(key: String?) {
        if (key == null) return
        _composerAttachments.update { it - key }
    }
    private val attachmentUploadMutex = Mutex()

    private suspend fun uploadPendingAttachments(
        environmentId: String,
        threadId: String?,
        items: List<PendingComposerAttachment>,
    ): List<UploadedAttachment> = attachmentUploadMutex.withLock {
        if (items.isEmpty()) return@withLock emptyList()
        val resolver = getApplication<Application>().contentResolver
        val uploaded = mutableListOf<UploadedAttachment>()
        val completedIds = mutableSetOf<String>()
        _attachmentUploading.value = true
        try {
            items.forEachIndexed { index, item ->
                val isImage = item.spec.kind == OutgoingAttachmentKind.Image
                var lastPct = -1L
                _attachmentUploadProgress.value = AttachmentUploadProgress(
                    activeLocalId = item.localId,
                    fileName = item.spec.name,
                    isImage = isImage,
                    currentIndex = index + 1,
                    totalCount = items.size,
                    bytesUploaded = 0L,
                    totalBytes = item.spec.sizeBytes,
                    completedIds = completedIds.toSet(),
                )
                val result = client.uploadAttachment(
                    spec = item.spec,
                    openInput = {
                        if (item.uriString.startsWith("/")) {
                            FileInputStream(File(item.uriString))
                        } else {
                            resolver.openInputStream(android.net.Uri.parse(item.uriString))
                                ?: throw IllegalStateException(l10n("Could not open ${item.spec.name}.", "无法读取 ${item.spec.name}。"))
                        }
                    },
                    environmentId = environmentId,
                    threadId = threadId,
                    onProgress = { p ->
                        val total = if (p.totalBytes > 0L) p.totalBytes else item.spec.sizeBytes
                        val pct = if (total > 0L) ((p.bytesUploaded * 100L) / total).coerceIn(0L, 100L) else 0L
                        if (pct != lastPct || (total > 0L && p.bytesUploaded >= total)) {
                            lastPct = pct
                            _attachmentUploadProgress.value = AttachmentUploadProgress(
                                activeLocalId = item.localId,
                                fileName = item.spec.name,
                                isImage = isImage,
                                currentIndex = index + 1,
                                totalCount = items.size,
                                bytesUploaded = p.bytesUploaded.coerceAtMost(total.coerceAtLeast(p.bytesUploaded)),
                                totalBytes = total,
                                completedIds = completedIds.toSet(),
                            )
                        }
                    },
                )
                uploaded += result
                completedIds += item.localId
            }
            return@withLock uploaded
        } catch (error: Throwable) {
            withContext(NonCancellable) {
                uploaded.forEach { client.discardAttachment(it.id, environmentId) }
            }
            throw error
        } finally {
            _attachmentUploading.value = false
            _attachmentUploadProgress.value = null
        }
    }
    internal fun sendWithAttachments(text: String, attachments: List<PendingComposerAttachment>, attachmentKey: String?) {
        if (attachments.isEmpty()) { drafts.send(text); return }
        if (_attachmentUploading.value) return
        viewModelScope.launch {
            _notice.value = null
            _attachmentError.value = null
            val current = client.state.value
            val environmentId = current.environment?.id
            val startDraft = draft.value
            val startThreadId = current.selectedThreadId
            if (environmentId == null) {
                _notice.value = l10n("Connect before sending attachments.", "请先连接后再发送附件。")
                return@launch
            }
            val uploaded = try {
                uploadPendingAttachments(environmentId, threadId = if (startDraft != null) null else startThreadId, items = attachments)
            } catch (e: CancellationException) {
                coroutineContext.ensureActive()
                _notice.value = l10n("File upload was cancelled.", "文件上传已取消。")
                return@launch
            } catch (e: Exception) {
                _notice.value = e.message ?: "Could not upload attachments."
                return@launch
            }
            val latest = client.state.value
            val targetMatches = latest.environment?.id == environmentId && (
                if (startDraft != null) draft.value?.threadId == startDraft.threadId
                else draft.value == null && latest.selectedThreadId == startThreadId
            )
            if (!targetMatches) {
                withContext(NonCancellable) { uploaded.forEach { client.discardAttachment(it.id, environmentId) } }
                _notice.value = l10n("The conversation changed before the message was sent.", "发送前会话已切换，请重试。")
                return@launch
            }
            if (startDraft == null) {
                try {
                    composerClient.sendMessage(text, uploaded)
                    clearComposerAttachments(attachmentKey)
                } catch (e: CancellationException) {
                    coroutineContext.ensureActive()
                    _notice.value = UNCERTAIN_MESSAGE
                } catch (_: UncertainOutcomeException) {
                    _notice.value = UNCERTAIN_MESSAGE
                } catch (e: Exception) {
                    withContext(NonCancellable) { uploaded.forEach { client.discardAttachment(it.id, environmentId) } }
                    _notice.value = e.message ?: "Could not send the message."
                }
            } else {
                // Track the draft send outcome before discarding local attachments.
                val outcomeJob = viewModelScope.launch {
                    val failedSignal = async { drafts.sendFailed.first(); false }
                    val clearedSignal = async { drafts.draft.first { it?.threadId != startDraft.threadId }; true }
                    val succeeded = kotlinx.coroutines.selects.select<Boolean> {
                        failedSignal.onAwait { it }
                        clearedSignal.onAwait { it }
                    }
                    failedSignal.cancel()
                    clearedSignal.cancel()
                    if (succeeded) {
                        clearComposerAttachments(attachmentKey)
                    } else {
                        withContext(NonCancellable) { uploaded.forEach { client.discardAttachment(it.id, environmentId) } }
                    }
                }
                try {
                    drafts.send(text, uploaded)
                } catch (e: Exception) {
                    outcomeJob.cancel()
                    withContext(NonCancellable) { uploaded.forEach { client.discardAttachment(it.id, environmentId) } }
                    throw e
                }
            }
        }
    }
    /**
     * A composer message for an existing thread: [mode] null on an idle thread, else the follow-up delivery. Sent once through
     * the draft-clearing client (a failed or uncertain outcome keeps the draft and shows a notice; nothing is ever replayed)
     * and answered in [sendOutcomes] under the submission's id. A submission made for another thread than the selected one
     * (the user moved on before the tap landed) is refused rather than sent to the wrong conversation.
     */
    internal fun submitMessage(submission: ComposerSubmission, mode: FollowUpMode?, freshContext: Boolean = false) {
        if (_attachmentUploading.value) {
            _sendOutcomes.update { it + (submission.id to SendOutcome.Failed) }
            return
        }
        val originEnvId = submission.environmentId
        val originThreadId = submission.threadId
        _sendsInFlight.update { it + submission.id }
        viewModelScope.launch {
            _notice.value = null
            _attachmentError.value = null
            val current = client.state.value
            var uploaded = emptyList<UploadedAttachment>()
            val failure = if (originEnvId == null || originThreadId == null ||
                current.environment?.id != originEnvId || current.selectedThreadId != originThreadId || draft.value != null
            ) {
                "The conversation changed before the message was sent. Send it again."
            } else if (resuming(stopKey(originEnvId, originThreadId))) {
                l10n("The thread is being resumed. Send the message again in a moment.", "对话正在恢复中，请稍后再发送消息。")
            } else try {
                if (submission.attachments.isNotEmpty()) {
                    uploaded = uploadPendingAttachments(originEnvId, originThreadId, submission.attachments)
                }
                // Re-verify active environment and selected thread after suspending attachment uploads:
                // T3Client.sendMessage dispatches to the currently selected thread, so switching mid-upload
                // must abort and preserve local draft/attachments instead of misrouting the message.
                val latest = client.state.value
                if (latest.environment?.id != originEnvId || latest.selectedThreadId != originThreadId || draft.value != null) {
                    if (uploaded.isNotEmpty()) {
                        withContext(NonCancellable) { uploaded.forEach { client.discardAttachment(it.id, originEnvId) } }
                    }
                    l10n(
                        "The conversation changed before the message was sent. Send it again.",
                        "发送前会话已切换，消息未发送，请切回原对话重试。",
                    )
                } else {
                    val isFreshContext = freshContext || submission.freshContext
                    if (mode == null) composerClient.sendMessage(submission.text, uploaded, isFreshContext)
                    else composerClient.sendMessage(submission.text, mode, uploaded, isFreshContext)
                    clearComposerAttachments(submission.attachmentKey)
                    null
                }
            }
            catch (e: CancellationException) { coroutineContext.ensureActive(); UNCERTAIN_MESSAGE }
            catch (_: UncertainOutcomeException) { UNCERTAIN_MESSAGE }
            catch (e: Exception) {
                if (uploaded.isNotEmpty()) {
                    withContext(NonCancellable) { uploaded.forEach { client.discardAttachment(it.id, originEnvId) } }
                }
                e.message ?: "Could not send the message."
            }
            if (failure != null) _notice.value = failure
            // Outcome first, so there is never a moment when the id is in neither set.
            _sendOutcomes.update { it + (submission.id to if (failure == null) SendOutcome.Accepted else SendOutcome.Failed) }
            _sendsInFlight.update { it - submission.id }
        }
    }
    /** Thread moves to linked machines (`threadHandoff.*`); each start or answer is a counted mutation, sent once. */
    val handoff = HandoffController(viewModelScope, clientSlot, track = { block -> mutationsInFlight.tracked { block() } }, notify = { _notice.value = it })
    /** Keys pasted into a composer, until the user saves them privately or keeps them as text; each save is a counted mutation, sent once. */
    val pastedKeys = PastedKeysController(viewModelScope, clientSlot, track = { block -> mutationsInFlight.tracked { block() } })
    init {
        // Safely migrate unsent text reply drafts when a thread moves to another saved machine.
        // Local `_composerAttachments` / `sendWithAttachments` remain untouched.
        viewModelScope.launch {
            composerDraftStore.storedRead.first { it }
            val departed = clientSlot.state.distinctUntilChanged { a, b ->
                a.threads === b.threads && a.selectedThreadHandoff == b.selectedThreadHandoff &&
                    a.selectedThreadId == b.selectedThreadId && a.environment?.id == b.environment?.id &&
                    a.connection == b.connection && a.shellLive == b.shellLive
            }.map(::departedReplies).distinctUntilChanged()
            val waitingKeys = composerDraftStore.drafts.map { it.keys }.distinctUntilChanged()
            val savedMachineIds = _environments.map { saved -> saved.mapTo(HashSet()) { it.id } }
            combine(departed, waitingKeys, savedMachineIds, _sendsInFlight) { moves, keys, saved, sending ->
                if (sending.isNotEmpty()) emptyMap() else moves.filter { (from, to) -> from in keys && to.environmentId in saved }
            }.collect { moves ->
                moves.forEach { (from, to) ->
                    if (composerDraftStore.get(to) == null && composerDraftStore.get(from) != null) {
                        composerDraftStore.move(from, to)
                    }
                }
            }
        }
    }
    /** Linked environments (`peerLinks.*`) management & one-tap bidirectional pairing across saved machines. */
    val peerLinks = PeerLinksController(
        scope = viewModelScope,
        client = clientSlot,
        withTargetClient = { target, block -> inboxController.withConnectedClient(target, block) },
        directEndpointUrlsOf = inboxController::directEndpointUrls,
        onLinksChanged = handoff::invalidateOptions,
    )
    /** "Open on <machine>": a moved thread's continuation, opened like a notification tap (saved machines only). */
    fun openHandoffThread(environmentId: String, threadId: String) = openThreadFromNotification(OpenThreadRequest(environmentId, threadId))
    private val _sideChat = MutableStateFlow(SideChatState())
    /** `/side`: whether a side chat is being started (one at a time) and how the last start came out, until its composer consumes it. */
    internal val sideChat: StateFlow<SideChatState> = _sideChat.asStateFlow()
    /** The selected thread's missing workspace folder (`state`) and its "Check again" read (`checkAgain`); never a mutation. */
    val workspaceRecovery = WorkspaceRecoveryController(viewModelScope, clientSlot)
    /** "Change project" (`threads.moveWorkspace`, project and scratch targets); each move is a counted mutation, sent once. */
    val workspaceMoves = WorkspaceMoveController(viewModelScope, clientSlot, track = { block -> mutationsInFlight.tracked { block() } }, notify = { _notice.value = it })
    /** "Add project" flow (`projects.*`); each write is a counted mutation, sent once. */
    val addProject = AddProjectController(viewModelScope, clientSlot, track = { block -> mutationsInFlight.tracked { block() } }, notify = { _notice.value = it })
    /** Agent MCP server sign-in (`provider.mcpSignIn.*`) from `system_notice` rows; each step is a counted mutation, sent once. */
    val mcpSignIn = McpSignInController(viewModelScope, clientSlot, track = { block -> mutationsInFlight.tracked { block() } })
    /** The MCP servers screen; each switch is a counted mutation, sent once. */
    val mcpSettings = McpSettingsController(viewModelScope, clientSlot, track = { block -> mutationsInFlight.tracked { block() } })
    /** "Update T3 Code" on the connected machine; install is a counted mutation, sent once, and silent reconnects run while it restarts. */
    val serverUpdate = ServerUpdateController(
        viewModelScope,
        clientSlot,
        track = { block -> mutationsInFlight.tracked { block() } },
        nudgeReconnect = ::nudgeReconnectForUpdate,
        autoCheckStore = object : ServerUpdateAutoCheckStore {
            override fun lastCheck(environmentId: String) = prefs.getLong("server_update_auto_check_$environmentId", -1L).takeIf { it >= 0 }
            override fun recordCheck(environmentId: String, at: Long) { prefs.edit().putLong("server_update_auto_check_$environmentId", at).apply() }
            override fun foundRelease(environmentId: String): ServerReleaseCheck? {
                val target = prefs.getString("server_update_found_target_$environmentId", null) ?: return null
                val migration = prefs.getInt("server_update_found_migration_$environmentId", -1).takeIf { it >= 0 }
                return ServerReleaseCheck("", target, migration)
            }
            override fun recordFoundRelease(environmentId: String, check: ServerReleaseCheck?) {
                prefs.edit().apply {
                    if (check?.targetVersion == null) {
                        remove("server_update_found_target_$environmentId")
                        remove("server_update_found_migration_$environmentId")
                    } else {
                        putString("server_update_found_target_$environmentId", check.targetVersion)
                        putInt("server_update_found_migration_$environmentId", check.targetDatabaseMigration ?: -1)
                    }
                }.apply()
            }
        },
    )
    /** "Update" for the agents (Codex, Claude, ...) on the connected machine; each request is a counted mutation, sent once. */
    val providerUpdate = ProviderUpdateController(viewModelScope, clientSlot, track = { block -> mutationsInFlight.tracked { block() } })

    /** One reconnect attempt for the machine a server update restarts; never while the user has an SSH login or rejected sign-in to deal with. */
    private fun nudgeReconnectForUpdate(environmentId: String): ReconnectNudge {
        val environment = selectedEnvironment ?: state.value.environment?.forStorage()
        if (environment?.id != environmentId) return ReconnectNudge.OtherMachine
        if (_sshLogin.value != null || _sshHostKey.value != null || signInRejected(environmentId)) return ReconnectNudge.NeedsUser
        val input = environment.ssh?.let { environment.sshInput() }
        if (input != null && !input.hasSavedLogin() && environment.candidateRoutes().all { it.kind == RouteKind.Ssh }) return ReconnectNudge.NeedsUser
        if (_working.value || autoReconnectJob?.isActive == true || (silentAttemptEpoch == connectionEpoch && connectionJob?.isActive == true)) return ReconnectNudge.InFlight
        reconnectForUpdate(environment)
        return ReconnectNudge.Started
    }

    /**
     * Silent reconnect used while a server update restarts: leaves notice/busy/connectionAttempt untouched until it
     * connects, never prompts for SSH login or host-key trust, and never deselects the machine.
     */
    private fun reconnectForUpdate(environment: SavedEnvironment) {
        val kind = if (environment.ssh != null) ConnectionKind.Ssh else ConnectionKind.Saved
        connectionAction(if (environment.ssh != null) SSH_FAILURE else "Could not reconnect. Check the server or pair again.", kind, silent = true) {
            leaveMachine(environment.id)
            connectThroughPlan(environment, interactive = false)
        }
        attemptEnvironmentId = environment.id
    }

    private fun isServerUpdateRestarting(environmentId: String): Boolean {
        val update = serverUpdate.state.value.update
        return update is ServerUpdateState.Running && update.environmentId == environmentId
    }
    internal fun consumeSideChatResult() = _sideChat.update { it.copy(result = null) }
    /**
     * Starts a side chat of the selected thread with [question] and reports the outcome in [sideChat]. Never replayed: a second call while one
     * is in flight is ignored, and an uncertain outcome is shown as such rather than retried.
     */
    internal fun startSideChat(question: String) {
        val current = client.state.value
        val environmentId = current.environment?.id ?: return
        val parentId = current.selectedThreadId ?: return
        val idle = _sideChat.value
        if (idle.inFlight || !_sideChat.compareAndSet(idle, SideChatState(inFlight = true))) return
        viewModelScope.launch {
            val result = try {
                SideChatResult.Started(environmentId, parentId, mutationsInFlight.tracked { client.startSideChat(question) })
            }
            catch (e: CancellationException) { coroutineContext.ensureActive(); SideChatResult.Failed(environmentId, parentId, UNCERTAIN_MESSAGE) }
            catch (_: UncertainOutcomeException) { SideChatResult.Failed(environmentId, parentId, UNCERTAIN_MESSAGE) }
            catch (e: Exception) { SideChatResult.Failed(environmentId, parentId, e.message ?: "Could not start the side chat.") }
            _sideChat.value = SideChatState(inFlight = false, result = result)
        }
    }
    private val forkGuard = ForkGuard()
    val forkState = forkGuard.state
    /**
     * Forks [source] from its completed reply [point], both as the user saw them. Never replayed: concurrent taps while
     * one fork is in flight are rejected. Opens the new fork only if the user is still viewing [source].
     */
    suspend fun forkThread(source: ThreadTarget, point: ThreadForkPoint): Result<String> {
        val current = client.state.value
        if (current.environment?.id != source.environmentId || current.selectedThreadId != source.threadId) {
            val msg = l10n("The conversation changed before forking. Open it and try again.", "分叉前对话已切换，请回到原对话重试。")
            return Result.failure(IllegalStateException(msg))
        }
        if (!forkGuard.begin(source, point.messageId)) {
            return Result.failure(IllegalStateException(l10n("Already forking this thread.", "正在分叉当前对话，请稍候。")))
        }
        return try {
            _notice.value = null
            val forkedId = mutationsInFlight.tracked { client.forkThread(source, point) }
            val after = client.state.value
            if (after.environment?.id == source.environmentId && after.selectedThreadId == source.threadId) {
                selectThread(forkedId)
                _openedThread.value = OpenThreadRequest(source.environmentId, forkedId)
            }
            Result.success(forkedId)
        } catch (e: CancellationException) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            _notice.value = FORK_UNCERTAIN
            Result.failure(IllegalStateException(FORK_UNCERTAIN, e))
        } catch (_: UncertainOutcomeException) {
            _notice.value = FORK_UNCERTAIN
            Result.failure(IllegalStateException(FORK_UNCERTAIN))
        } catch (e: Exception) {
            val msg = e.message?.takeIf { it.isNotBlank() } ?: l10n("Could not fork this thread.", "无法分叉此对话。")
            _notice.value = msg
            Result.failure(IllegalStateException(msg, e))
        } finally {
            forkGuard.finish()
        }
    }
    /**
     * Forks the selected thread at [runId] (or its latest stable point when null) into a new independent thread,
     * then selects and opens it only if the user is still viewing the source thread. Never replayed: concurrent taps
     * while one fork is in flight are rejected.
     */
    internal suspend fun forkThread(runId: String? = null): Result<String> {
        val current = client.state.value
        val environmentId = current.environment?.id
            ?: return Result.failure(IllegalStateException(l10n("No active server.", "当前没有已连接的服务器。")))
        val sourceThreadId = current.selectedThreadId
        if (!forkGuard.begin()) {
            return Result.failure(IllegalStateException(l10n("Already forking this thread.", "正在分叉当前对话，请稍候。")))
        }
        return try {
            _notice.value = null
            val forkedId = mutationsInFlight.tracked { client.forkThread(runId) }
            val after = client.state.value
            if (sourceThreadId != null && after.environment?.id == environmentId && after.selectedThreadId == sourceThreadId) {
                selectThread(forkedId)
                _openedThread.value = OpenThreadRequest(environmentId, forkedId)
            }
            Result.success(forkedId)
        } catch (e: CancellationException) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            _notice.value = FORK_UNCERTAIN
            Result.failure(IllegalStateException(FORK_UNCERTAIN, e))
        } catch (_: UncertainOutcomeException) {
            _notice.value = FORK_UNCERTAIN
            Result.failure(IllegalStateException(FORK_UNCERTAIN))
        } catch (e: Exception) {
            val msg = e.message?.takeIf { it.isNotBlank() } ?: l10n("Could not fork this thread.", "无法分叉此对话。")
            _notice.value = msg
            Result.failure(IllegalStateException(msg, e))
        } finally {
            forkGuard.finish()
        }
    }
    /**
     * Stops the selected thread (run, background work, subagents) and holds its queue. One Stop per thread is in flight at a
     * time, checked here at dispatch: a second tap, or a re-entered conversation, cannot send another.
     */
    fun stopThread() {
        val current = client.state.value
        val key = stopKey(current.environment?.id, current.selectedThreadId)
        if (!stopGuard.tryBegin(key)) return
        viewModelScope.launch { delay(stopGuard.holdMs); stopGuard.expire(key) }
        mutation("Stop outcome is uncertain. Check the thread status before trying again.") {
            try { client.stopThread() } catch (e: Throwable) { stopGuard.release(key); throw e }
        }
    }
    /**
     * A queue command (Resume, Send now, Remove) for the selected thread. The per-thread guard is taken here, synchronously at
     * the tap: a second tap before the projection catches up is a no-op, never a second command.
     */
    private fun queueOperation(failure: String, resume: Boolean = false, block: suspend () -> Unit) {
        val current = client.state.value
        val key = stopKey(current.environment?.id, current.selectedThreadId)
        val token = queueGuard.tryBegin(key, current.queueSignature()) ?: return
        resumeKeys.update { if (resume) it + key else it - key }
        viewModelScope.launch { delay(queueGuard.holdMs); queueGuard.expire(key, token) }
        mutation(failure) {
            try {
                block()
                val now = client.state.value
                queueGuard.completed(key, token, now.queueSignature().takeIf { stopKey(now.environment?.id, now.selectedThreadId) == key })
            } catch (e: Throwable) { queueGuard.failed(key, token); throw e }
        }
    }
    fun cancelQueued(runId: String) = queueOperation("Could not remove the queued message. Check the queue before trying again.") { client.cancelQueuedMessage(runId) }
    fun editQueued(runId: String, newText: String) = queueOperation("Could not edit the queued message. Check the queue before trying again.") { client.editQueuedMessage(runId, newText) }
    fun steerQueued(runId: String) = queueOperation("Could not send the queued message now. Check the queue before trying again.") { client.steerQueuedMessage(runId) }
    fun reorderQueued(runId: String, beforeRunId: String?) = queueOperation("Could not move the queued message. Check the queue before trying again.") { client.reorderQueuedMessage(runId, beforeRunId) }
    fun resumeQueue() = queueOperation("Could not resume the queue. Check the thread status before trying again.", resume = true) { client.resumeQueue() }
    /**
     * Resume from the composer or paused queue of [target] as shown: continues stopped [runId] (which also releases a held queue),
     * else only releases the queue.
     */
    fun resumeQueue(target: ThreadTarget, runId: String? = null) {
        val current = client.state.value
        if (current.environment?.id != target.environmentId || current.selectedThreadId != target.threadId) {
            _notice.value = l10n("The conversation changed before it was resumed. Try again.", "恢复前对话已切换，请重试。")
            return
        }
        if (runId != null) {
            queueOperation("Could not resume the thread. Check the thread status before trying again.", resume = true) {
                client.resumeThread(target, runId)
            }
        } else {
            queueOperation("Could not resume the queue. Check the thread status before trying again.", resume = true) {
                client.resumeQueue(target)
            }
        }
    }
    /** Resumes a stopped or failed [runId] for [target] directly as a tracked mutation with target verification. */
    suspend fun resumeThread(target: ThreadTarget, runId: String): Result<Unit> {
        val current = client.state.value
        if (current.environment?.id != target.environmentId || current.selectedThreadId != target.threadId) {
            return Result.failure(IllegalStateException(l10n("The conversation changed before it was resumed. Try again.", "恢复前对话已切换，请重试。")))
        }
        val key = stopKey(target.environmentId, target.threadId)
        val token = queueGuard.tryBegin(key, current.queueSignature())
            ?: return Result.failure(IllegalStateException(l10n("A queue or resume operation is already in progress.", "队列或恢复操作正在进行中。")))
        resumeKeys.update { it + key }
        viewModelScope.launch { delay(queueGuard.holdMs); queueGuard.expire(key, token) }
        return try {
            mutationsInFlight.tracked { client.resumeThread(target, runId) }
            val now = client.state.value
            queueGuard.completed(key, token, now.queueSignature().takeIf { stopKey(now.environment?.id, now.selectedThreadId) == key })
            Result.success(Unit)
        } catch (e: CancellationException) {
            queueGuard.failed(key, token)
            throw e
        } catch (e: Exception) {
            queueGuard.failed(key, token)
            Result.failure(e)
        }
    }
    fun setInteractionMode(mode: String) = mutation("Could not change interaction mode. Check the connection and try again.") { client.setInteractionMode(mode) }
    fun approveProposedPlan(planId: String?, planMarkdown: String) = mutation("Could not approve the plan. Check the thread status before trying again.") { client.approveProposedPlan(planId, planMarkdown) }
    /**
     * Answers a pending secret request bound to [environmentId] and [threadId], refusing mismatched or stale sessions.
     */
    suspend fun answerSecretRequest(environmentId: String, threadId: String, itemId: String, answer: SecretRequestAnswer): Result<Unit> {
        when (answer) {
            is SecretRequestAnswer.SaveSecret -> if (answer.secret.trim { it.isWhitespace() || it == '\uFEFF' }.isEmpty()) {
                return Result.failure(SecretRequestRefused(l10n("Enter a value first.", "请先输入凭证内容。")))
            }
            is SecretRequestAnswer.SaveValues -> if (answer.values.isEmpty() || answer.values.values.any { it.trim { ch -> ch.isWhitespace() || ch == '\uFEFF' }.isEmpty() }) {
                return Result.failure(SecretRequestRefused(l10n("Fill in all required fields.", "请填写所有必填项。")))
            }
            SecretRequestAnswer.Decline -> Unit
        }
        val current = client.state.value
        if (current.environment?.id != environmentId || current.selectedThreadId != threadId) {
            return Result.failure(SecretRequestRefused(l10n("Open that thread first.", "请先打开对应对话。")))
        }
        if (current.connection != ConnectionStatus.Connected || !current.shellLive) {
            return Result.failure(SecretRequestRefused(l10n("Catching up with this machine. Try again in a moment.", "正在同步此机器状态，请稍后重试。")))
        }
        return try {
            mutationsInFlight.tracked { client.answerSecretRequest(environmentId, threadId, itemId, answer) }
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: SecretRequestRefused) {
            Result.failure(error)
        } catch (error: UncertainOutcomeException) {
            Result.failure(error)
        } catch (_: Exception) {
            Result.failure(SecretRequestRefused(l10n("Could not answer the request. Try again.", "无法提交该请求，请重试。")))
        }
    }
    suspend fun answerSecretRequest(threadId: String, turnItemId: String, answer: SecretRequestAnswer): Result<Unit> {
        val environmentId = state.value.environment?.id
            ?: return Result.failure(SecretRequestRefused(l10n("No active server.", "当前没有已连接的服务器。")))
        return answerSecretRequest(environmentId, threadId, turnItemId, answer)
    }
    suspend fun answerLinkRequest(threadId: String, turnItemId: String, answer: LinkRequestAnswer): Result<Unit> =
        try {
            mutationsInFlight.tracked { client.answerLinkRequest(threadId, turnItemId, answer) }
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: LinkRequestRefused) {
            Result.failure(error)
        } catch (error: UncertainOutcomeException) {
            Result.failure(error)
        } catch (_: Exception) {
            Result.failure(LinkRequestRefused("Could not answer the link request. Try again."))
        }
    /**
     * Answers a pending feedback request bound to [environmentId] and [threadId], refusing mismatched or stale sessions.
     */
    suspend fun answerFeedbackRequest(environmentId: String, threadId: String, itemId: String, send: Boolean, includeConversation: Boolean): Result<Unit> {
        val current = client.state.value
        if (current.environment?.id != environmentId || current.selectedThreadId != threadId) {
            return Result.failure(FeedbackRequestRefused(l10n("Open that thread first.", "请先打开对应对话。")))
        }
        if (current.connection != ConnectionStatus.Connected || !current.shellLive) {
            return Result.failure(FeedbackRequestRefused(l10n("Catching up with this machine. Try again in a moment.", "正在同步此机器状态，请稍后重试。")))
        }
        return try {
            mutationsInFlight.tracked { client.answerFeedbackRequest(environmentId, threadId, itemId, send, includeConversation) }
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: FeedbackRequestRefused) {
            Result.failure(error)
        } catch (error: UncertainOutcomeException) {
            Result.failure(error)
        } catch (_: Exception) {
            Result.failure(FeedbackRequestRefused(l10n("Could not answer the feedback request. Try again.", "无法提交反馈请求，请重试。")))
        }
    }
    suspend fun answerFeedbackRequest(threadId: String, turnItemId: String, send: Boolean, includeConversation: Boolean): Result<Unit> {
        val environmentId = state.value.environment?.id
            ?: return Result.failure(FeedbackRequestRefused(l10n("No active server.", "当前没有已连接的服务器。")))
        return answerFeedbackRequest(environmentId, threadId, turnItemId, send, includeConversation)
    }
    fun respondWithFeedback(id: String, decision: String, answers: Map<String, List<String>> = emptyMap(), feedback: String? = null) {
        if (!answerSubmissions.tryStart(id, state.value.selectedThreadId)) return
        mutation("Response failed or its outcome is uncertain. Check the thread before trying again.") {
            var success = false
            try { client.respond(id, decision, answers, feedback); success = true } finally { answerSubmissions.settled(id, success) }
        }
    }
    fun dismissUserInput(id: String) {
        if (!answerSubmissions.tryStart(id, state.value.selectedThreadId)) return
        mutation("Could not dismiss this question. Check the thread before trying again.") {
            var success = false
            try { client.dismissUserInput(id); success = true } finally { answerSubmissions.settled(id, success) }
        }
    }
    suspend fun respondChildApproval(childThreadId: String, requestId: String, decision: String, feedback: String? = null): Result<Unit> {
        if (!answerSubmissions.tryStart(requestId, state.value.selectedThreadId)) return Result.success(Unit)
        var success = false
        return try {
            mutationsInFlight.tracked { client.respondChildApproval(childThreadId, requestId, decision, feedback) }
            success = true
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            answerSubmissions.settled(requestId, success)
        }
    }
    fun commandOutput(target: CommandOutputTarget): Flow<CommandOutput> = clientSlot.commandOutput(target)
    fun observeCommandOutput(threadId: String, itemId: String): Flow<LiveCommandOutput> =
        client.observeCommandOutput(threadId, itemId)
    suspend fun forceStopThread(threadId: String, runId: String? = null): Result<String> =
        try {
            Result.success(mutationsInFlight.tracked { client.forceStopThread(threadId, runId) })
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    fun resolveRollbackTarget(message: ConversationMessage): RollbackTarget? = client.resolveRollbackTargetFor(message)
    fun rewindableUserMessageIds(): Set<String> = client.rewindableUserMessageIds()
    suspend fun rollbackCheckpoint(target: RollbackTarget, restoreFiles: Boolean): Result<Unit> =
        try {
            Result.success(client.rollbackCheckpoint(target, restoreFiles))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    suspend fun searchProjectEntries(cwd: String, query: String): List<ProjectEntryMatch> =
        client.searchProjectEntries(cwd, query)
    suspend fun searchThreadMessages(threadId: String, query: String): List<ThreadSearchHit> =
        client.searchThreadMessages(threadId, query)
    suspend fun browseFilesystem(partialPath: String, cwd: String? = null): Result<FilesystemBrowseResult> =
        client.browseFilesystem(partialPath, cwd)
    suspend fun ensureProjectForDirectory(workspaceRoot: String, createIfMissing: Boolean = false): Result<Project> =
        mutationsInFlight.tracked { client.ensureProjectForDirectory(workspaceRoot, createIfMissing = createIfMissing) }
    suspend fun refreshProviderWorkspaceCommands(instanceId: String, cwd: String, fresh: Boolean = false): Result<ProviderWorkspaceCommandSnapshot?> =
        client.refreshProviderWorkspaceCommands(instanceId, cwd, fresh)
    fun loadActivity(id: String) = action("Could not load activity output. Reconnect and try again.") { client.loadActivity(id) }
    // A read, never queued or replayed; failures show in the history row from `ClientState.threadHistory`.
    // Leaves the notice alone (a scroll-triggered load must not wipe an unread one) and ignores the Result.
    fun loadEarlierHistory() {
        viewModelScope.launch {
            try { client.loadEarlierHistory() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
        }
    }
    /**
     * "Load older threads" on a slim shell ([TrefoilClient.loadOlderSettledThreads]): read-only; a failure shows as Retry
     * on the row itself, never as a notice.
     */
    fun loadOlderSettledThreads(projectId: String?) {
        viewModelScope.launch {
            try { shellReads.loadOlderSettledThreads(projectId) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
        }
    }
    /** Loads archived threads on demand for the current machine (and any pooled multi-machine peers when requested). */
    fun loadArchivedThreads(force: Boolean = false, includePooled: Boolean = false) {
        viewModelScope.launch {
            try { shellReads.loadArchivedThreads(force) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
        }
        if (includePooled) {
            inboxController.loadArchivedForLivePool(force)
        }
    }
    /** Streams a side thread of the selected thread into the inspector pane (read-only; never a mutation, so a failure only shows a notice). */
    fun openInspector(id: String) = action("Could not open the thread. Check the connection and try again.") { client.openInspector(id) }
    fun closeInspector() = client.closeInspector()
    fun stopSubagent(id: String) = mutation("Agent stop failed or its outcome is uncertain. Check the agent before trying again.") { client.stopSubagent(id) }
    fun threadAction(target: ThreadTarget, operation: ThreadAction, value: String?) = mutation("Could not update thread. Check its status before trying again.") {
        if (target.environmentId != state.value.environment?.id && inboxController.threadActionOnPooled(target, operation, value)) return@mutation
        client.threadAction(target, operation, value)
    }
    fun writeThreads(writes: List<ThreadWrite>) = mutation("Could not update the threads. Check their status before trying again.") {
        val titles = client.state.value.threads.associate { it.id to it.title }
        _threadWriteReport.value = threadWriteReport(client.writeThreads(writes), titles::get)
    }
    fun dismissThreadWriteReport() { _threadWriteReport.value = null }
    fun setSwipeActions(actions: SwipeActions) {
        saveSwipeActions(prefs, actions)
        _swipeActions.value = actions
    }
    fun deleteSideChat(target: ThreadTarget) = mutation("Could not delete the side chat. Check the thread list before trying again.") { client.deleteSideChat(target) }
    fun undoSettlement(undo: SettlementUndo) = mutation("Could not undo settlement. Check the thread status.") {
        val titles = client.state.value.threads.associate { it.id to it.title }
        val failures = client.undoSettlement(undo)
        // One thread reads best as a notice; a bulk undo names the threads that stayed settled.
        if (undo.count == 1) check(failures.isEmpty()) else _threadWriteReport.value = threadWriteReport(failures, titles::get)
    }
    fun respond(id: String, decision: String, answers: Map<String,List<String>>) {
        if (!answerSubmissions.tryStart(id, state.value.selectedThreadId)) return
        mutation("Response outcome is uncertain. Check the request status before responding again.") {
            var success = false
            try { client.respond(id, decision, answers); success = true } finally { answerSubmissions.settled(id, success) }
        }
    }
    fun answer(id: String, answers: Map<String, List<String>>, customAnswers: Map<String, String>) {
        if (!answerSubmissions.tryStart(id, state.value.selectedThreadId)) return
        mutation("Response outcome is uncertain. Check the request status before responding again.") {
            var success = false
            try { client.answer(id, answers, customAnswers); success = true } finally { answerSubmissions.settled(id, success) }
        }
    }
    /** Opens a local draft; no server mutation until the first send. */
    fun startDraft(draft: ThreadDraft) {
        dropPendingOpen()
        // A draft whose earlier launch is still uncertain relaunches with the same ids, so the server resumes instead of duplicating.
        val launch = state.value.environment?.id?.let { composerDraftStore.get(ComposerDraftKey.NewThread(it, draft.projectId))?.pendingLaunch }
        val ids = if (launch == null) draft else draft.copy(threadId = launch.threadId, commandId = launch.commandId)
        // A thread started from an issue links it once after the launch; a request of another machine is dropped.
        drafts.start(issueStartController.take(state.value.environment?.id)?.let { ids.copy(issueLink = it) } ?: ids)
        state.value.environment?.id?.let { envId ->
            val draftKey = ComposerDraftKey.NewThread(envId, ids.projectId)
            val staged = pendingSharedImages.value[draftKey].orEmpty()
            if (staged.isNotEmpty()) {
                pendingSharedImages.update { it - draftKey }
                mergeComposerAttachments("$envId:draft:${ids.projectId}:${ids.threadId}", staged)
            }
        }
    }
    /** The composer draft for [key], including a NewThread draft that holds only sheet settings. */
    fun composerDraft(key: ComposerDraftKey): ComposerDraft? = composerDraftStore.get(key)
    /** Writes through the composer state (debounced); blank text without settings removes it. Allowed while disconnected. */
    fun updateComposerDraft(key: ComposerDraftKey, text: String, modelInstanceId: String? = null, model: String? = null, runtimeMode: String? = null, effort: String? = null, fastMode: Boolean? = null) =
        composerDraftStore.update(key, text, modelInstanceId, model, runtimeMode, effort, fastMode)
    fun updateComposerDraftWithEnv(key: ComposerDraftKey, text: String, modelInstanceId: String? = null, model: String? = null, runtimeMode: String? = null, effort: String? = null, fastMode: Boolean? = null, envMode: String? = null, options: Map<String, Any> = emptyMap()) =
        composerDraftStore.update(key, text, modelInstanceId, model, runtimeMode, effort, fastMode, envMode, options)
    /** Writes text only, keeping a NewThread draft's settings (the conversation composer). */
    fun updateComposerDraftText(key: ComposerDraftKey, text: String) = composerDraftStore.updateText(key, text)
    fun clearComposerDraft(key: ComposerDraftKey) = composerDraftStore.clear(key)
    /** Moves the sheet's draft to another project; false (nothing changed) when the target holds a draft. See [ComposerDraftStore.move]. */
    fun moveComposerDraft(from: ComposerDraftKey, to: ComposerDraftKey, keepSource: Boolean): Boolean = composerDraftStore.move(from, to, keepSource)
    /** Discards a draft; the token undoes it while nothing replaced it. */
    fun discardComposerDraft(key: ComposerDraftKey): ComposerDraftDiscard? = composerDraftStore.discard(key)
    fun restoreComposerDraft(discard: ComposerDraftDiscard) { composerDraftStore.restore(discard) }
    fun flushComposerDrafts() { composerDraftStore.flushInBackground() }
    fun cancelDraft() = clearDraft()
    private fun clearDraft() = drafts.clear()
    /** Draft: updates locally. Selected thread: dispatches `thread.runtime-mode.set`. */
    fun setRuntimeMode(mode: RuntimeMode) = drafts.setRuntimeMode(mode)
    fun setEnvMode(mode: ThreadEnvMode) = drafts.setEnvMode(mode)
    /** Draft: updates locally. Selected thread: dispatches `thread.model-selection.set`. */
    fun setModel(model: ModelOption) = drafts.setModel(model)
    /** Provider option ([value] String or Boolean). Draft: updates locally. Selected thread: dispatches `thread.model-selection.set`. */
    fun setModelOption(id: String, value: Any) = drafts.setModelOption(id, value)
    /** Stars or unstars [key] in the server's favourites (shared with T3 desktop); a failure shows as a notice. */
    fun setModelFavorite(key: ModelKey, favorite: Boolean) {
        viewModelScope.launch {
            _settingsNotice.value = null
            try { composerClient.setModelFavorite(key, favorite) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val msg = e.message ?: l10n("Could not change favourites.", "更新收藏模型失败。")
                _notice.value = msg
                _settingsNotice.value = msg
            }
        }
    }

    /** Keeps the draft: reconnecting is the same environment, and an uncertain launch is reconciled after it. */
    fun reconnect() {
        val environment = selectedEnvironment ?: state.value.environment?.forStorage() ?: return
        if (environment.ssh != null) connect(environment)
        else connectionAction("Could not reconnect. Check the server or pair again.") { connectThroughPlan(environment) }
    }

    /**
     * Pull-to-refresh for the thread list. A live connection re-reads the shell ([TrefoilClient.refreshThreads]), so
     * every row's run status, background work and requests come from a fresh server snapshot. Without one it reconnects
     * the current machine (or waits for the attempt already running). Read-only: never replays a mutation. A second
     * call while [isRefreshing] is ignored.
     */
    fun refresh() {
        if (_isRefreshing.value) return
        val current = state.value
        val live = current.connection == ConnectionStatus.Connected && current.environment != null && !_working.value
        if (!live && !_working.value) {
            if (selectedEnvironment == null && current.environment == null) return
            reconnect()
        }
        _isRefreshing.value = true
        inboxController.onCurrentRefreshingChanged(true)
        viewModelScope.launch {
            try {
                // A reconnect that stops at a host-key or login prompt is the user's turn, not a refresh in progress.
                if (live) {
                    shellReads.refreshThreads()
                } else {
                    combine(_working, _sshHostKey, _sshLogin) { working, hostKey, login -> !working || hostKey != null || login != null }.first { it }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _notice.value = l10n("Could not refresh threads. Check the connection and try again.", "刷新对话列表失败，请检查连接后重试。") }
            finally {
                _isRefreshing.value = false
                inboxController.onCurrentRefreshingChanged(false)
            }
        }
    }

    /**
     * Resuming on a retained live session catches the shell up ([TrefoilClient.resyncThreads]: only the changes missed
     * while in the background, or a full snapshot without a valid cursor), so rows never show statuses from before the
     * background. Pull-to-refresh stays a full snapshot ([refresh]).
     */
    private fun refreshRetainedShell() {
        val away = backgroundedAt?.let { android.os.SystemClock.elapsedRealtime() - it } ?: return
        if (away < RESUME_SHELL_REFRESH_MIN_BACKGROUND_MS || silentShellRefresh?.isActive == true || _isRefreshing.value) return
        if (state.value.connection != ConnectionStatus.Connected || _working.value) return
        silentShellRefresh = viewModelScope.launch {
            try { shellReads.resyncThreads() } catch (e: CancellationException) { throw e } catch (_: Exception) { /* A failed refresh fails the connection; drop handling reconnects. */ }
        }
    }

    /**
     * A tap on an agent notification (authenticated by `parseOpenThreadIntent`, ids still checked here). Waits for the saved
     * machines to load and for the foreground (a connect started in the background would stop at its foreground guard), drops a
     * request for an unknown machine, switches to (or reconnects) the named machine when needed and selects the thread once that
     * machine's live shell is synchronized: retained or cached rows may list a thread deleted meanwhile, and a selection tried
     * against them while disconnected would never be retried. The first synchronized shell that does not list the thread drops
     * the request; a selection that fails is retried at the next synchronized state. The client checks the machine, freshness and
     * listing together with the selection ([TrefoilClient.selectThreadIn]), so another machine's thread is never opened by id.
     * While held it takes precedence over resuming the previous machine ([resume]). Consumed once; dropped when the user picks
     * another machine or thread, starts a new thread, disconnects, forgets the machine, or the connection moves to another machine.
     */
    fun openThreadFromNotification(request: OpenThreadRequest, trackInboxStatus: Boolean = false) {
        dropPendingOpen()
        pendingOpen = request
        if (trackInboxStatus) {
            _inboxOpening.value = request
            _inboxOpenError.value = null
        }
        pendingOpenJob = viewModelScope.launch {
            initialized.await()
            val machine = _environments.value.firstOrNull { it.id == request.environmentId }
            if (machine == null) {
                if (pendingOpen === request) pendingOpen = null
                if (trackInboxStatus) {
                    _inboxOpening.value = null
                    _inboxOpenError.value = l10n("This machine is no longer saved.", "该机器已不存在。")
                }
                return@launch
            }
            foregroundState.first { it }
            val current = state.value
            val needsSwitch = current.environment?.id != machine.id ||
                current.connection == ConnectionStatus.Disconnected ||
                current.connection == ConnectionStatus.Error
            if (needsSwitch) chooseMachine(machine)
            var seen = state.value.environment?.id
            var sawWorking = !needsSwitch
            var finished = false
            combine(state, _working, _connectionAttempt, _sshLogin, _sshHostKey) { st, busy, attempt, login, hostKey ->
                InboxSwitchSnapshot(
                    envId = st.environment?.id,
                    connection = st.connection,
                    fresh = shellFresh(st),
                    listed = st.threads.any { thread -> thread.id == request.threadId },
                    working = busy,
                    attemptPhase = attempt.phase,
                    attemptMessage = attempt.message,
                    awaitingSshPrompt = login != null || hostKey != null,
                )
            }.distinctUntilChanged().first { snap ->
                if (snap.working) sawWorking = true
                if (snap.awaitingSshPrompt) {
                    if (trackInboxStatus && _inboxOpening.value == request) _inboxOpening.value = null
                    return@first false
                }
                if (snap.envId != null && snap.envId != seen && snap.envId != request.environmentId) return@first true
                seen = snap.envId
                if (snap.envId == request.environmentId && snap.fresh) {
                    if (!snap.listed) {
                        // Not in the list: a slim shell may have left it out (older settled thread, idle subagent), so the client
                        // asks the server for its family; deleted or archived away, nothing opens.
                        val opened = try { client.selectThreadIn(request.environmentId, request.threadId) }
                            catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                        if (opened) {
                            clearDraft()
                            _openedThread.value = request
                        } else if (trackInboxStatus) {
                            _inboxOpenError.value = l10n(
                                "This thread is no longer available on ${machine.name}.",
                                "该对话在 ${machine.name} 上已不存在或已归档。",
                            )
                        }
                        finished = true
                        return@first true
                    }
                    clearDraft()
                    val opened = try { client.selectThreadIn(request.environmentId, request.threadId) }
                        catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                    if (opened) {
                        _openedThread.value = request
                    } else if (trackInboxStatus) {
                        _inboxOpenError.value = l10n("Could not open thread on ${machine.name}.", "无法在 ${machine.name} 上打开该对话。")
                    }
                    finished = true
                    return@first true
                }
                val failed = !snap.working && (
                    snap.attemptPhase == ConnectionPhase.Failed ||
                        (sawWorking && (snap.connection == ConnectionStatus.Disconnected || snap.connection == ConnectionStatus.Error))
                    )
                if (failed) {
                    if (trackInboxStatus) {
                        _inboxOpenError.value = snap.attemptMessage.ifBlank {
                            l10n("Could not connect to ${machine.name}.", "无法连接到 ${machine.name}。")
                        }
                    }
                    finished = true
                    return@first true
                }
                false
            }
            if (pendingOpen === request) pendingOpen = null
            if (trackInboxStatus && _inboxOpening.value == request) _inboxOpening.value = null
            if (!finished && trackInboxStatus && _inboxOpening.value == request) _inboxOpening.value = null
        }
    }

    /** The UI has shown the thread from [openedThread]. */
    fun consumeOpenedThread() { _openedThread.value = null }

    private fun dropPendingOpen() {
        pendingOpenJob?.cancel(); pendingOpenJob = null; pendingOpen = null; _inboxOpening.value = null
    }

    fun disconnect() {
        selectThreadIntentSeq.incrementAndGet()
        selectThreadJob?.cancel()
        dropPendingOpen()
        state.value.environment?.id?.let { id ->
            pastedKeys.clear(id)
            pullRequestCommentDrafts.forget(id)
            changesScrollMemory.forget(id)
        }
        liveEnvironment = null; reconnectWhenOnline = null
        autoReconnectJob?.cancel(); autoReconnectJob = null
        agentAlerts.cancelAll()
        clearDraft()
        screenSessions.close()
        resumeEnvironment = null; cancelSsh()
        // The disconnect below waits for connectionMutex; a check posted before then must not restart the service.
        keepAliveLatched = true
        stopKeepAlive(releaseBackground = false)
        // Asked for (also from the keep-alive notification), so ending the forwards it held is not a loss to report.
        portForwards.releaseAll()
        action("Could not disconnect.") { connectionMutex.withLock { disconnectCurrent() } }
    }

    /** Persists the opt-in; the keep-alive service follows it (turning it off in the background restores the grace timeout). */
    fun setKeepConnected(enabled: Boolean) {
        if (enabled && _noBackgroundMode.value) {
            prefs.edit().putBoolean(NO_BACKGROUND_MODE, false).apply()
            _noBackgroundMode.value = false
        }
        prefs.edit().putBoolean(KEEP_CONNECTED, enabled).apply()
        keepAliveRefused = false
        _keepConnected.value = enabled
        postKeepAliveCheck()
    }
    /** Persists no-background mode; mutually exclusive with keep-alive so enabling it disables keep-alive. */
    fun setNoBackgroundMode(enabled: Boolean) {
        prefs.edit().putBoolean(NO_BACKGROUND_MODE, enabled).apply()
        _noBackgroundMode.value = enabled
        if (enabled && _keepConnected.value) setKeepConnected(false)
        postKeepAliveCheck()
    }
    fun setWatchHighRefreshRate(enabled: Boolean) {
        prefs.edit().putBoolean(WATCH_HIGH_REFRESH_RATE, enabled).apply()
        _watchHighRefreshRate.value = enabled
    }
    fun setHideTestFiles(hidden: Boolean) {
        prefs.edit().putBoolean(HIDE_TEST_FILES, hidden).apply()
        _hideTestFiles.value = hidden
    }
    fun setHideViewedFiles(hidden: Boolean) {
        prefs.edit().putBoolean(HIDE_VIEWED_FILES, hidden).apply()
        _hideViewedFiles.value = hidden
    }
    /** Reads and parses one turn's diff of the selected thread (the Changes screen); the session applies its own selection guard. */
    suspend fun loadTurnDiff(turnCount: Int): DiffDocument = client.loadTurnDiff(turnCount)
    /** Pull request panel state, reads and actions of the selected thread (the PR panel); the session owns the rules and the refresh stream. */
    fun prPanel(key: PullRequestKey): StateFlow<PrPanelState> = client.prPanel(key)
    suspend fun refreshPullRequest(key: PullRequestKey) = client.refreshPullRequest(key)
    suspend fun loadPullRequestDiff(key: PullRequestKey, cursor: String?): PrDiffPage = client.loadPullRequestDiff(key, cursor)
    suspend fun loadPullRequestFilesViewed(key: PullRequestKey): PrFilesViewed = client.pullRequestFilesViewed(key)
    suspend fun loadPullRequestArtifacts(key: PullRequestKey, page: Int, headSha: String?): PrArtifactsPage =
        client.pullRequestArtifacts(key, page, headSha)
    suspend fun loadPullRequestHtmlArtifact(key: PullRequestKey, number: Int, updatedAt: String, page: Int, headSha: String?): String =
        client.pullRequestHtmlArtifact(key, number, updatedAt, page, headSha)
    /** Sent once on [viewModelScope]: closing the panel while a mark is in flight must not cancel it into an unknown outcome. */
    suspend fun setPullRequestFileViewed(key: PullRequestKey, path: String, viewed: Boolean) =
        viewModelScope.async { client.setPullRequestFileViewed(key, path, viewed) }.await()
    /**
     * Pull request mutations run on [viewModelScope] through [PullRequestSender], so closing the panel, switching threads or rotating never
     * cancels a send (a cancelled send would be recorded as an unknown outcome) and a second tap for the same pull request is dropped.
     */
    private val pullRequestSender = PullRequestSender(
        viewModelScope,
        sendAction = { key, action, method -> client.runPullRequestAction(key, action, method) },
        sendComment = { key, body -> client.commentOnPullRequest(key, body) },
    )
    /** Where each turn's diff was left, in memory: it outlives the Changes screen. */
    val changesScrollMemory = ChangesScrollMemory()
    /** Unsent PR comments, in memory: they outlive the panel. */
    val pullRequestCommentDrafts = PullRequestCommentDrafts()
    val pullRequestBusy: StateFlow<Set<PullRequestKey>> get() = pullRequestSender.busy
    val pullRequestErrors: StateFlow<Map<PullRequestKey, String>> get() = pullRequestSender.errors
    fun runPullRequestAction(key: PullRequestKey, action: PrAction, method: PrMergeMethod?) { pullRequestSender.run(key, action, method) }
    fun commentOnPullRequest(key: PullRequestKey, body: String) { pullRequestSender.comment(key, body) }
    fun dismissPullRequestError(key: PullRequestKey) = pullRequestSender.dismissError(key)
    /** Persists the opt-in for agent notifications; turning it off removes the ones in the shade (the driver sees the flow change). */
    fun setAgentNotifications(enabled: Boolean) {
        prefs.edit().putBoolean(AGENT_NOTIFICATIONS, enabled).apply()
        _agentNotifications.value = enabled
    }
    fun setAgentNotificationsOnlyWhenNeeded(enabled: Boolean) {
        prefs.edit().putBoolean(AGENT_NOTIFICATIONS_ONLY_WHEN_NEEDED, enabled).apply()
        _agentNotificationsOnlyWhenNeeded.value = enabled
    }
    fun setLimitOrder(ids: List<String>) {
        prefs.edit().putString(LIMIT_ARC_ORDER, encodeLimitOrder(ids)).apply()
        _limitOrder.value = ids
    }
    /** Saves per-machine consent for plain HTTP to literal private LAN addresses; applies from the next connect. */
    fun allowLocalNetworkHttp(environmentId: String, allowed: Boolean) = action("Could not save the local network setting.") {
        initialized.await()
        vaultMutex.withLock {
            val current = _environments.value.firstOrNull { it.id == environmentId } ?: return@withLock
            if (current.allowInsecureHttp == allowed) return@withLock
            save { saved -> saved.map { if (it.id == environmentId) it.copy(allowInsecureHttp = allowed) else it } }
            selectedEnvironment?.takeIf { it.id == environmentId }?.let { selectedEnvironment = it.copy(allowInsecureHttp = allowed) }
        }
    }
    fun renameEnvironment(environment: SavedEnvironment, newName: String) = action(l10n("Could not rename machine.", "无法重命名机器。")) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed == environment.name) return@action
        initialized.await()
        vaultMutex.withLock {
            if (_environments.value.none { it.id == environment.id }) return@withLock
            save { saved -> saved.map { if (it.id == environment.id) it.copy(name = trimmed) else it } }
            fun SavedEnvironment?.relabelled() = if (this?.id == environment.id) this?.copy(name = trimmed) else this
            selectedEnvironment = selectedEnvironment.relabelled()
            resumeEnvironment = resumeEnvironment.relabelled()
            autoReconnectEnvironment = autoReconnectEnvironment.relabelled()
            reconnectWhenOnline = reconnectWhenOnline.relabelled()
            liveEnvironment = liveEnvironment.relabelled()
            client.updateEnvironmentName(environment.id, trimmed)
            client.renameEnvironment(environment.id, trimmed)
        }
    }
    fun setEnvironmentPinned(environment: SavedEnvironment, pinned: Boolean) = action(l10n("Could not save the pin.", "无法保存置顶状态。")) {
        initialized.await()
        vaultMutex.withLock {
            if (_environments.value.none { it.id == environment.id }) return@withLock
            save { saved -> saved.map { if (it.id == environment.id) it.copy(pinned = pinned) else it } }
        }
    }
    fun forget(environment: SavedEnvironment) = action("Could not remove saved credentials.") {
        // Before anything suspends: a cache read for this machine is cancelled immediately.
        shellCacheRead += environment.id
        threadSnapshotStore.clearAsync(environment.id)
        purgeWatchCacheForEnvironment(environment.id)
        val envPrefix = "${environment.id}:"
        var readStateChanged = false
        _threadReadState.update { current ->
            val remainingWatermarks = current.watermarks.filterKeys { !it.startsWith(envPrefix) }
            val remainingPromos = current.recentPromotions.filterKeys { !it.startsWith(envPrefix) }
            val watermarksChanged = remainingWatermarks.size != current.watermarks.size
            val promosChanged = remainingPromos.size != current.recentPromotions.size
            if (!watermarksChanged && !promosChanged) return@update current
            readStateChanged = true
            ThreadReadUiState(
                watermarks = if (watermarksChanged) remainingWatermarks else current.watermarks,
                recentPromotions = if (promosChanged) remainingPromos else current.recentPromotions,
            )
        }
        if (readStateChanged) {
            flushThreadReadWatermarksNow()
        }
        if (pendingOpen?.environmentId == environment.id) dropPendingOpen()
        composerDraftStore.clearEnvironment(environment.id)
        pastedKeys.clear(environment.id)
        pullRequestCommentDrafts.forget(environment.id)
        changesScrollMemory.forget(environment.id)
        pendingSharedImages.update { map ->
            map.filterKeys { key -> !(key is ComposerDraftKey.NewThread && key.environmentId == environment.id) }
        }
        RecentSearchStore.get(getApplication()).clear(environment.id)
        if (drafts.environmentId == environment.id || state.value.environment?.id == environment.id) clearDraft()
        if (selectedEnvironment?.id == environment.id || state.value.environment?.id == environment.id) { cancelSsh(); keepAliveLatched = true; agentAlerts.cancelAll() }
        if (resumeEnvironment?.id == environment.id) resumeEnvironment = null
        _machineProbes.update { it - environment.id }
        clearSignInRejected(environment.id)
        if (prefs.getString(LAST_ENVIRONMENT, null) == environment.id) prefs.edit().remove(LAST_ENVIRONMENT).apply()
        if (environment.id in _pinnedEnvironmentIds.value) persistPinnedEnvironmentIds(_pinnedEnvironmentIds.value - environment.id)
        if (environment.id in _scopedMachineIds.value) setScopedMachines(_scopedMachineIds.value - environment.id)
        connectionMutex.withLock {
            if (selectedEnvironment?.id == environment.id || state.value.environment?.id == environment.id) {
                autoReconnectJob?.cancel(); autoReconnectJob = null; reconnectWhenOnline = null
                leaveMachine()
                disconnectCurrent(); selectedEnvironment = null
                stopKeepAlive(releaseBackground = false)
            }
            if (reconnectWhenOnline?.id == environment.id) reconnectWhenOnline = null
            client.forgetEnvironment(environment.id)
            shellCacheWriter.wipe(environment.id)
            threadDiskCache.wipe(environment.id)
            fileDownloads.htmlRenders.evictEnvironment(environment.id)
            // Deleted before connection attempts run again: one queued behind this lock then finds no row and stops.
            initialized.await()
            vaultMutex.withLock { save { saved -> saved.filterNot { it.id == environment.id } } }
        }
        widgetSync.forget(environment.id)
    }
    private var threadShown = false
    /** The conversation is on screen (reported by the UI); a visit is recorded only while it is shown in the foreground. */
    fun setThreadShown(shown: Boolean) { threadShown = shown; updateThreadViewing(); agentAlerts.setThreadShown(shown) }
    private fun updateThreadViewing() = client.setThreadViewing(foreground && threadShown)
    /** The device's `html_render` palette (null when the UI leaves); the client sends it only for servers that advertise `htmlPreviewTheme`. */
    fun setHtmlPreviewTheme(theme: HtmlPreviewTheme?) = client.setHtmlPreviewTheme(theme)
    fun pause() {
        flushComposerDrafts()
        if (watermarkPersistJob?.isActive == true || threadReadDirty.get()) flushThreadReadWatermarksNow()
        state.value.environment?.id?.let(shellCacheWriter::flush)
        threadDiskCache.flushAll()
        if (!foreground) return
        screenSessions.pause()
        foreground = false
        updateThreadViewing()
        agentAlerts.setForeground(false)
        backgroundedAt = android.os.SystemClock.elapsedRealtime()
        // Route switches and machine probes wait for the foreground.
        refreshRouteMonitor()
        probeJob?.cancel(); probeJob = null
        _machineProbes.update { probes -> probes.mapValues { (_, probe) -> if (probe == MachineProbe.Checking) MachineProbe.Unknown else probe } }
        resumeEnvironment = if (state.value.connection in setOf(ConnectionStatus.Connected, ConnectionStatus.Connecting, ConnectionStatus.Reconnecting))
            selectedEnvironment ?: state.value.environment?.forStorage() else null
        if (keepAlive && !_noBackgroundMode.value) {
            // The service keeps the connection, auto-reconnect and a running attempt going; interactive SSH prompts still
            // wait for the foreground, as without it.
            if (_sshHostKey.value != null || (_sshLogin.value != null && !sshFilePickerActive)) cancelSsh()
        } else {
            // The cold-start connect is cancelled below before it published Connecting (e.g. during SSH discovery), so
            // nothing above records it: re-arm it, and the next foreground runs it again (through connectLastUsedNow, which
            // skips a machine forgotten meanwhile) instead of only probing. A connection the user started moved the epoch on
            // or took the attempt over (quietAttemptEpoch null) and is not re-armed; each re-arm needs another pause.
            val startupCancelled = resumeEnvironment == null && _working.value && quietAttemptEpoch == connectionEpoch
            releaseInBackground()
            if (startupCancelled) { quietAttemptEpoch = null; autoConnectPending = true }
        }
    }

    /**
     * Background without keep-alive: lifecycle code owns reconnecting, pending handshakes and trust are cancelled, and an
     * established socket and SSH tunnel get [BACKGROUND_CONNECTION_GRACE_MS] to stay live (or [WATCH_BACKGROUND_CONNECTION_GRACE_MS]
     * in watch mode, or disconnect immediately when [noBackgroundMode] is enabled).
     */
    private fun releaseInBackground() {
        autoReconnectJob?.cancel(); autoReconnectJob = null; reconnectWhenOnline = null
        if (sshFilePickerActive) { connectionEpoch++; connectionJob?.cancel(); _working.value = false } else cancelSsh()
        val epoch = connectionEpoch
        backgroundDisconnectJob?.cancel()
        if (_noBackgroundMode.value) {
            backgroundDisconnectJob = viewModelScope.launch(Dispatchers.Main) {
                connectionMutex.withLock {
                    if (!foreground && epoch == connectionEpoch) {
                        portForwards.graceDisconnecting()
                        if (!watchMode) inboxController.setForegroundActive(false)
                        disconnectCurrent()
                    }
                }
            }
            return
        }
        val graceMs = if (watchMode) WATCH_BACKGROUND_CONNECTION_GRACE_MS else BACKGROUND_CONNECTION_GRACE_MS
        backgroundDisconnectJob = viewModelScope.launch {
            delay(graceMs)
            connectionMutex.withLock {
                // A resume, explicit disconnect or newer connection attempt supersedes this timeout.
                if (!foreground && epoch == connectionEpoch) {
                    portForwards.graceDisconnecting()
                    if (!watchMode) inboxController.setForegroundActive(false)
                    disconnectCurrent()
                }
            }
        }
    }
    /**
     * Dismisses the lost-forward notice of [environmentId]; the app-wide banner that announced it goes with it, through
     * the [stoppedNotices][com.tajchert.trefoil.ui.ports.PortForwardCoordinator.stoppedNotices] collector.
     */
    fun dismissStoppedForwards(environmentId: String) = portForwards.dismissStoppedNotice(environmentId)

    /** Posts the losses of the shown machine not announced yet; only in the foreground, where the user sees it. */
    private fun announceStoppedForwards() {
        if (!foreground) return
        val environmentId = state.value.environment?.id ?: return
        val message = portForwards.announceStopped(environmentId) ?: return
        forwardBanner = environmentId to message; forwardBannerDisplaced = false; forwardBannerRestored = false
        _notice.value = message
    }

    private fun syncForwardBanner(notices: Map<String, com.tajchert.trefoil.ui.ports.StoppedForwardNotice>) {
        forwardBanner?.let { (environmentId, message) ->
            if (environmentId !in notices) {
                forwardBanner = null; forwardBannerDisplaced = false; forwardBannerRestored = false
                if (_notice.value == message) _notice.value = null
            }
        }
        announceStoppedForwards()
    }

    /** A connection failure takes the notice; a lost-forward banner it replaces unseen comes back once (see [connectionNotice]). */
    private fun showConnectionFailure(message: String) {
        if (forwardBanner?.second == _notice.value && !forwardBannerRestored) forwardBannerDisplaced = true
        _notice.value = message
    }

    /**
     * What a connection attempt leaves in the notice. A lost-forward banner on screen when the attempt starts (a Reconnect
     * tap) was seen and is consumed; one a connection failure replaced before the user acted on it comes back, once.
     */
    private fun connectionNotice(): String? {
        val (environmentId, message) = forwardBanner ?: return null
        if (!forwardBannerDisplaced) return null
        forwardBannerDisplaced = false
        if (environmentId != state.value.environment?.id || environmentId !in portForwards.stoppedNotices.value) return null
        forwardBannerRestored = true
        return message
    }
    fun resume() {
        foreground = true
        portForwards.checkDeadlines()
        updateThreadViewing()
        agentAlerts.setForeground(true)
        backgroundDisconnectJob?.cancel(); backgroundDisconnectJob = null
        postKeepAliveCheck()
        screenSessions.resume()
        if (!watchMode) inboxController.setForegroundActive(true)
        refreshRouteMonitor()
        // A held notification tap names the machine to bring back instead of the one used before the background.
        val openTarget = pendingOpen?.let { open -> _environments.value.firstOrNull { it.id == open.environmentId } }
        val environment = openTarget ?: resumeEnvironment
        resumeEnvironment = null
        // A running attempt (of a background reconnect episode or not) goes on; connecting would cancel it. An episode that
        // only waits out its backoff is replaced by one connect now (offline it keeps waiting for the network). An episode
        // made obsolete by a later connection action (epoch moved on) is never taken over: its machine is no longer wanted.
        val episodeActive = autoReconnectJob?.isActive == true
        val takeOverEpisode = episodeActive && autoReconnectWaiting && autoReconnectEpoch == connectionEpoch &&
            !_working.value && networkAvailable && _sshLogin.value == null
        val target = environment ?: autoReconnectEnvironment?.takeIf { episode -> takeOverEpisode && _environments.value.any { it.id == episode.id } }
        if (takeOverEpisode && target != null) { autoReconnectJob?.cancel(); autoReconnectJob = null }
        val reconnectInFlight = _working.value || autoReconnectJob?.isActive == true
        if (target != null && _sshLogin.value == null && !reconnectInFlight && !signInRejected(target.id) &&
            (state.value.connection != ConnectionStatus.Connected || state.value.environment?.id != target.id ||
                (client.millisSinceLastPong()?.let { it > RETAINED_CONNECTION_FRESHNESS_MS } != false))) connect(target)
        else if (environment != null && !reconnectInFlight && state.value.environment?.id == environment.id) {
            refreshRetainedShell()
            // A socket the device slept through answers nothing: find out quickly instead of waiting for the next heartbeat.
            if (state.value.connection == ConnectionStatus.Connected && (client.millisSinceLastPong() ?: 0L) > RESUME_PROBE_AFTER_MS) {
                verifyLink(resumed = true)
            }
        }
        // Set after any connect above (which clears notices), so the user learns why a page in their browser stopped
        // loading; once, and only while the machine it is about is the one shown. A loss published after this point is
        // announced by the stoppedNotices collector.
        announceStoppedForwards()
        // A machine with a rejected sign-in did not connect above: its probe may find it signed in again.
        probeMachines(skipId = target?.id?.takeUnless(::signInRejected), connectLastUsedFirst = target == null && !reconnectInFlight)
    }

    /**
     * Probes every saved machine except the active or resuming one, in parallel. On the first launch
     * ([connectLastUsedFirst]) the last-used machine connects at once, without waiting for its probe, and the
     * others are probed once that attempt settles. When it fails (quietly), the probes run as before, without it
     * among the auto-connect candidates: the only reachable other machine may connect through the normal [connect]
     * path, unless the user started a connection in the meantime.
     */
    private fun probeMachines(skipId: String?, connectLastUsedFirst: Boolean = false) {
        probeJob?.cancel()
        probeJob = viewModelScope.launch {
            initialized.await()
            if (!foreground) return@launch
            var failedLastUsed: String? = null
            if (connectLastUsedFirst) connectLastUsedNow()?.let { (id, attempt, attemptEpoch) ->
                attempt.join()
                if (!foreground) return@launch
                // Only a quiet failure with nothing started since leaves auto-connect to the probes. The failed machine
                // was probed with its attempt (its card shows Unreachable), so it is neither probed nor connected again.
                if (attemptEpoch == connectionEpoch && quietFailedEpoch == attemptEpoch) { autoConnectPending = true; failedLastUsed = id }
            }
            val epoch = connectionEpoch
            val live = state.value.environment?.id?.takeIf {
                state.value.connection in setOf(ConnectionStatus.Connected, ConnectionStatus.Connecting, ConnectionStatus.Reconnecting)
            }
            // Watch UI does not display background probe badges; skip multi-machine network fan-out
            // once an active or resuming target exists (preserves cold-start auto-connect above).
            if (watchMode && (live != null || skipId != null || !autoConnectPending)) return@launch
            val targets = _environments.value.filter { it.id != skipId && it.id != live && it.id != failedLastUsed }
            val keys = if (targets.any { it.ssh != null }) awaitHostKeys() else emptyList()
            _machineProbes.update { probes ->
                probes.filterKeys { id -> _environments.value.any { it.id == id } } + targets.associate { it.id to MachineProbe.Checking }
            }
            fun considerAutoConnect() {
                if (!autoConnectPending) return
                if (epoch != connectionEpoch || !foreground || _sshLogin.value != null ||
                    state.value.connection in setOf(ConnectionStatus.Connected, ConnectionStatus.Connecting, ConnectionStatus.Reconnecting)) {
                    autoConnectPending = false; return
                }
                val lastUsed = prefs.getString(LAST_ENVIRONMENT, null)?.takeIf { it != failedLastUsed && !signInRejected(it) }
                val candidates = _environments.value.filter { it.id != failedLastUsed && !signInRejected(it.id) }
                when (val decision = autoConnectDecision(lastUsed, candidates, _machineProbes.value)) {
                    AutoConnectDecision.Wait -> {}
                    AutoConnectDecision.None -> autoConnectPending = false
                    is AutoConnectDecision.Connect -> {
                        autoConnectPending = false
                        _environments.value.firstOrNull { it.id == decision.environmentId }?.let(::connect)
                    }
                }
            }
            supervisorScope {
                targets.forEach { environment ->
                    launch {
                        val result = machineProbe(environment, keys)
                        _machineProbes.update { probes -> if (environment.id in probes) probes + (environment.id to result) else probes }
                        // Its session check passed: the sign-in works again (paired on the host meanwhile).
                        if (result == MachineProbe.Online) clearSignInRejected(environment.id)
                        considerAutoConnect()
                    }
                }
            }
            considerAutoConnect()
        }
    }
    /**
     * The cold-start connect: the last-used machine (still saved) connects through the normal plan before any probe,
     * while nothing else connects or prompts and a network is up. Returns its id, attempt and epoch; null otherwise.
     */
    private fun connectLastUsedNow(): Triple<String, Job, Long>? {
        if (!autoConnectPending || !foreground || !networkAvailable || _working.value) return null
        if (_sshLogin.value != null || _sshHostKey.value != null) return null
        if (state.value.connection in setOf(ConnectionStatus.Connected, ConnectionStatus.Connecting, ConnectionStatus.Reconnecting)) return null
        val lastUsedId = prefs.getString(LAST_ENVIRONMENT, null) ?: return null
        val environment = _environments.value.firstOrNull { it.id == lastUsedId }?.takeIf { !signInRejected(it.id) } ?: return null
        val attempt = startConnect(environment, quiet = true) ?: return null
        return Triple(environment.id, attempt, connectionEpoch)
    }

    private suspend fun learnRoutes(hints: RouteHints) {
        try {
            initialized.await()
            vaultMutex.withLock {
                val id = hints.environmentId
                val updated = applyRouteHints(_environments.value, hints)
                if (updated == null) {
                    // SSH pairing saves the machine after its connect: keep the hints until then.
                    if (_environments.value.none { it.id == id }) {
                        if (id !in unsavedHints && unsavedHints.size >= 4) unsavedHints.clear()
                        unsavedHints[id] = (unsavedHints[id].orEmpty() + hints).takeLast(4)
                    }
                    return@withLock
                }
                save { saved -> applyRouteHints(saved, hints) ?: saved }
                val routes = _environments.value.first { it.id == id }.routes
                selectedEnvironment?.takeIf { it.id == id }?.let { selectedEnvironment = it.copy(routes = routes) }
                resumeEnvironment?.takeIf { it.id == id }?.let { resumeEnvironment = it.copy(routes = routes) }
                liveEnvironment?.takeIf { it.id == id }?.let { liveEnvironment = it.copy(routes = routes) }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Learning is best effort; the plan keeps the routes it knows. */ }
    }

    /** Watches for a better route while the foreground connection is on a route its plan ranks lower. */
    private fun refreshRouteMonitor() {
        if (watchMode) {
            routeMonitor.watch(null)
            return
        }
        val current = state.value
        val active = current.activeRoute
        val saved = current.environment?.id?.let { id -> _environments.value.firstOrNull { it.id == id } }
        // Leaving an SSH session whose login was typed, not saved, could not fall back to it if the switch failed.
        val fallbackPossible = active?.kind != RouteKind.Ssh || saved?.ssh?.let { saved.sshInput().hasSavedLogin() } == true
        routeMonitor.watch(if (foreground && current.connection == ConnectionStatus.Connected && active != null && saved != null && fallbackPossible)
            RouteWatch(saved.id, active, usableRoutes(saved.candidateRoutes(), cellularOnly), saved.allowInsecureHttp) else null)
    }

    /** A switch is a disconnect plus connect: only when nothing in flight could be abandoned or cut off. */
    private fun idleForRouteSwitch(): Boolean = foreground && !_working.value && _sshLogin.value == null && _sshHostKey.value == null &&
        mutationsInFlight.get() == 0 && client.isIdleForRouteSwitch() &&
        fileDownloads.state.value.values.none { it.status == com.tajchert.trefoil.downloads.DownloadStatus.Downloading } &&
        screenSessions.state.value.target == null

    /** Reconnects through the plan from [route]; a route that does not end up active goes on cooldown. */
    private fun switchRoute(watch: RouteWatch, route: EnvironmentRoute) {
        val current = state.value
        val saved = _environments.value.firstOrNull { it.id == watch.environmentId } ?: return
        if (current.connection != ConnectionStatus.Connected || current.environment?.id != saved.id || !idleForRouteSwitch()) return
        val attempt = connectionAction("Could not switch to a faster connection. Reconnect to refresh.") {
            connectThroughPlan(saved, startAt = route, interactive = false)
        }
        val epoch = connectionEpoch
        viewModelScope.launch {
            attempt.join()
            if (epoch != connectionEpoch) return@launch
            val active = state.value.activeRoute
            if (state.value.connection != ConnectionStatus.Connected || active == null || !sameRoute(active, route)) routeMonitor.switchFailed(saved.id, route)
        }
    }

    /** An established connection ended without this view model asking for it. */
    private fun connectionDropped(environmentId: String?) {
        val live = liveEnvironment ?: return
        liveEnvironment = null
        val afterNetworkChange = networkChangeEpoch == connectionEpoch
        networkChangeEpoch = null
        if (live.id != environmentId || !(foreground || keepAlive) || _working.value || _sshLogin.value != null) return
        // During a server self-update restart, suppress noisy disconnect banners and let ServerUpdateController's silent nudge reconnect.
        if (isServerUpdateRestarting(live.id)) return
        scheduleAutoReconnect(live, immediate = afterNetworkChange)
    }

    /**
     * One reconnect episode through the plan, attempts after [AUTO_RECONNECT_BACKOFF_MS] ([immediate]: the first without
     * waiting, as after a network change). It only re-reads (connect never replays a mutation) and stops at success, a
     * user action or pause (epoch change), a forgotten machine, or offline.
     */
    private fun scheduleAutoReconnect(environment: SavedEnvironment, immediate: Boolean = false) {
        autoReconnectJob?.cancel(); autoReconnectJob = null
        // A rejected sign-in only gets worse with retries: the user pairs again or connects on purpose.
        if (signInRejected(environment.id)) { if (reconnectWhenOnline?.id == environment.id) reconnectWhenOnline = null; return }
        if (!networkAvailable) { reconnectWhenOnline = environment; return }
        reconnectWhenOnline = null
        var epoch = connectionEpoch
        // Only the active episode writes these: a cancelled one stops at its next suspension, before any write.
        autoReconnectEnvironment = environment; autoReconnectWaiting = true; autoReconnectEpoch = epoch
        autoReconnectJob = viewModelScope.launch {
            for (wait in if (immediate) listOf(0L) + AUTO_RECONNECT_BACKOFF_MS.drop(1) else AUTO_RECONNECT_BACKOFF_MS) {
                autoReconnectWaiting = true
                delay(wait)
                autoReconnectWaiting = false
                if (!(foreground || keepAlive) || epoch != connectionEpoch || _sshLogin.value != null || _environments.value.none { it.id == environment.id } ||
                    signInRejected(environment.id)) return@launch
                if (!networkAvailable) { reconnectWhenOnline = environment; return@launch }
                val attempt = connectionAction("Connection lost. Check the network and server, then reconnect.") {
                    connectThroughPlan(environment, interactive = false)
                }
                epoch = connectionEpoch; autoReconnectEpoch = epoch
                attempt.join()
                if (epoch != connectionEpoch) return@launch
                if (state.value.connection == ConnectionStatus.Connected && state.value.environment?.id == environment.id) return@launch
                if (signInRejected(environment.id)) return@launch
            }
        }
    }

    /**
     * The default network is [handle] (`Network.getNetworkHandle`). Regaining one resumes a pending reconnect at once. A
     * change pings the live connection, whose socket may still be bound to the old network: silence drops it and the
     * plan reconnects without the first backoff. It also checks for a better route.
     */
    fun onDefaultNetwork(handle: Long) {
        // Network callbacks can be the first thing the app runs after deep sleep.
        portForwards.checkDeadlines()
        val wasOffline = !networkAvailable
        val changed = networkKnown && defaultNetwork != handle
        val wasCellular = cellularOnly
        if (defaultNetwork != handle) cellularOnly = null
        networkKnown = true; defaultNetwork = handle; networkAvailable = true
        if (!(foreground || keepAlive)) return
        val pendingReconnect = reconnectWhenOnline
        if (pendingReconnect != null) {
            scheduleAutoReconnect(pendingReconnect, immediate = true)
            if ((changed || wasOffline) && foreground && !watchMode) {
                val reconnectJob = autoReconnectJob
                viewModelScope.launch {
                    reconnectJob?.join()
                    if (foreground && !watchMode && networkAvailable) {
                        inboxController.wakeLiveSessions()
                    }
                }
            }
            return
        }
        if (changed && state.value.connection == ConnectionStatus.Connected) {
            verifyLink(resumed = true)
            if (foreground) {
                // Plain cellular stopped the watch; rebuild it before asking, or the check waits for the next interval.
                if (wasCellular == true) refreshRouteMonitor()
                routeMonitor.requestCheck(networkChanged = true)
            }
        }
        if ((changed || wasOffline) && foreground && !watchMode) {
            inboxController.wakeLiveSessions()
        }
    }

    /** A failed check fails the connection inside the client; [connectionDropped] then reconnects through the plan. */
    private fun verifyLink(resumed: Boolean = false) {
        val epoch = connectionEpoch
        networkChangeEpoch = epoch
        linkCheckJob?.cancel()
        linkCheckJob = viewModelScope.launch {
            // A pong keeps this connection and its route; a later drop waits the normal backoff.
            val answered = if (resumed) client.verifyResumedLink(LINK_CHECK_TIMEOUT_MS) else client.verifyLink(LINK_CHECK_TIMEOUT_MS)
            if (answered && networkChangeEpoch == epoch) networkChangeEpoch = null
        }
    }

    /** Network [handle] stopped being the default; only the current default going away means offline. */
    fun onDefaultNetworkLost(handle: Long) {
        portForwards.checkDeadlines()
        if (defaultNetwork == handle) {
            defaultNetwork = null
            networkAvailable = false
            cellularOnly = null
            inboxController.onNetworkLost()
        }
    }

    /** The transports of the default network [handle]: plain cellular leaves out routes that cannot work there. */
    fun onDefaultNetworkTransports(handle: Long, plainCellular: Boolean) {
        if (defaultNetwork != handle || cellularOnly == plainCellular) return
        val wasCellular = cellularOnly
        cellularOnly = plainCellular
        refreshRouteMonitor()
        // The same network gained a local transport (or VPN): its private routes may answer now.
        if (wasCellular == true && foreground && state.value.connection == ConnectionStatus.Connected) routeMonitor.requestCheck(networkChanged = true)
    }

    /** Coalesces keep-alive checks to after the current main-thread work, so transient states never stop the service. */
    private fun postKeepAliveCheck() {
        if (keepAliveCheckPosted) return
        keepAliveCheckPosted = true
        viewModelScope.launch(Dispatchers.Main) { keepAliveCheckPosted = false; checkKeepAlive() }
    }

    /** The one place that starts, updates or stops the keep-alive service, from the current state. */
    private fun checkKeepAlive() {
        // After deep sleep a hold may be past its deadline; ending it runs this check again from the change.
        if (portForwards.checkDeadlines()) return
        val current = state.value
        val reconnectPending = autoReconnectJob?.isActive == true || reconnectWhenOnline != null ||
            // A drop that [connectionDropped] has not handled yet may still start a reconnect.
            liveEnvironment != null ||
            // An attempt that replaces a kept connection (reconnect, route or machine switch); a first connect does not start it.
            (keepAlive && _working.value)
        // A forward opened in an external browser holds the connection while it lives (setting off or not); it never
        // holds a reconnect, since nothing restarts a forward after a drop.
        val forwardHold = portForwards.externalForwards.value.isNotEmpty() && current.connection == ConnectionStatus.Connected
        val wanted = !_noBackgroundMode.value && !keepAliveLatched && (keepAliveWanted(_keepConnected.value, current.connection, reconnectPending) || forwardHold)
        if (!wanted) keepAliveRefused = false
        // Keeps the shown name while the client has no environment, so fallbacks never flap the notification.
        val machine = current.environment?.name ?: keepAliveMachine ?: liveEnvironment?.name ?: reconnectWhenOnline?.name ?: selectedEnvironment?.name ?: "your machine"
        val reconnecting = current.connection != ConnectionStatus.Connected
        val changed = machine != keepAliveMachine || reconnecting != keepAliveReconnecting
        when (keepAliveStep(wanted, keepAlive, foreground, keepAliveRefused, changed)) {
            KeepAliveStep.Start -> {
                val started = try { keepAliveControl.start(getApplication(), machine, reconnecting) } catch (_: Exception) { false }
                if (started) { keepAliveMachine = machine; keepAliveReconnecting = reconnecting; _keepAliveActive.value = true }
                else { keepAliveRefused = true; stopKeepAlive(releaseBackground = true) }
            }
            KeepAliveStep.Update -> {
                // A running service only replaces its notification; a failure there leaves it running as it was.
                val updated = try { keepAliveControl.start(getApplication(), machine, reconnecting) } catch (_: Exception) { false }
                if (updated) { keepAliveMachine = machine; keepAliveReconnecting = reconnecting }
            }
            KeepAliveStep.Stop -> stopKeepAlive(releaseBackground = true)
            KeepAliveStep.None -> {}
        }
    }

    /** Stops the service; in the background [releaseBackground] then applies the rules of a pause without keep-alive. */
    private fun stopKeepAlive(releaseBackground: Boolean) {
        val wasActive = keepAlive
        _keepAliveActive.value = false; keepAliveMachine = null; keepAliveReconnecting = false
        if (wasActive) try { keepAliveControl.stop(getApplication()) } catch (_: Exception) {}
        if (wasActive && releaseBackground && !foreground) releaseInBackground()
    }

    override fun onCleared() {
        flushComposerDrafts() // on the store's own scope; viewModelScope is already cancelled
        flushThreadReadWatermarksNow()
        // Nothing observes the connection after this, so no alert could be cleared any more.
        agentAlerts.cancelAll()
        if (keepAlive) { _keepAliveActive.value = false; try { keepAliveControl.stop(getApplication()) } catch (_: Exception) {} }
        widgetSync.close()
        probeJob?.cancel()
        screenSessions.close()
        tunnelMonitor?.cancel()
        val closingTunnel = tunnel; tunnel = null
        // Taken now, written on the cache's own scope; nothing is captured after it.
        val lastEnvironmentId = state.value.environment?.id
        shellCacheWriter.close(lastEnvironmentId)
        threadDiskCache.close()
        // Close pooled clients, SSH tunnel and active socket off the main thread so blocking I/O never triggers ANR.
        Thread({
            runCatching { inboxController.close() }
            runCatching { closingTunnel?.close() }
            runCatching { clientSlot.close() }
        }, "trefoil-vm-cleanup").apply { isDaemon = true; start() }
    }

    private companion object {
        const val LAST_ENVIRONMENT = "lastEnvironmentId"
        const val LAST_THREAD_PREFIX = "lastThreadId_"
        const val APPEARANCE_PREFIX = "appearance_"
        const val PROMPT_TEMPLATES_KEY = "prompt_templates_json"
        const val PROMPT_TEMPLATE_CHIPS_VISIBLE_KEY = "prompt_template_chips_visible"
        const val PINNED_ENVIRONMENTS_KEY = "pinned_environments"
        const val SCOPED_MACHINES_KEY = "scoped_machines"
        const val PINNED_BROWSER_HEADER_THREADS_KEY = "pinned_browser_header_threads"
        const val HIDDEN_BROWSER_HEADER_THREADS_KEY = "hidden_browser_header_threads"
        const val THREAD_READ_WATERMARKS_KEY = "thread_read_watermarks"
        const val THREAD_RECENT_PROMOTIONS_KEY = "thread_recent_promotions"
        const val THREAD_ICON_PREFIX = "thread_icon_"
        const val KEEP_CONNECTED = "keepConnectedInBackground"
        const val NO_BACKGROUND_MODE = "noBackgroundMode"
        const val WATCH_HIGH_REFRESH_RATE = "watchHighRefreshRate"
        const val AGENT_NOTIFICATIONS = "agentNotifications"
        const val AGENT_NOTIFICATIONS_ONLY_WHEN_NEEDED = "agentNotificationsOnlyWhenNeeded"
        const val HIDE_TEST_FILES = "changesHideTestFiles"
        const val HIDE_VIEWED_FILES = "prHideViewedFiles"
        const val LIMIT_ARC_ORDER = "limitArcOrder"
        const val SSH_FAILURE = "SSH connection failed. Check the address, login and running T3 server."
    }
}


/** Starts and stops the keep-alive service; [ServiceKeepAliveControl] in production. */
internal interface KeepAliveControl {
    /** The service is in the foreground. */
    val running: StateFlow<Boolean>
    /** An accepted start has not reached the service yet. */
    val starting: StateFlow<Boolean>
    /** Starts the service or updates its notification; false when the OS refuses the start. */
    fun start(context: Context, machineName: String, reconnecting: Boolean): Boolean
    fun stop(context: Context)
}

internal object ServiceKeepAliveControl : KeepAliveControl {
    override val running get() = ConnectionKeepAlive.running
    override val starting get() = ConnectionKeepAlive.starting
    override fun start(context: Context, machineName: String, reconnecting: Boolean) = ConnectionKeepAlive.start(context, machineName, reconnecting)
    override fun stop(context: Context) = ConnectionKeepAlive.stop(context)
}

/**
 * The keep-alive service should run: opted in, and a connection is live or being re-established. A plain first
 * Connecting is not enough; [reconnectPending] covers attempts that continue a kept connection.
 */
internal fun keepAliveWanted(enabled: Boolean, connection: ConnectionStatus, reconnectPending: Boolean): Boolean =
    enabled && (reconnectPending || connection == ConnectionStatus.Connected || connection == ConnectionStatus.Reconnecting)

internal enum class KeepAliveStep { Start, Update, Stop, None }

/**
 * What to do with the service. It starts only in the foreground (Android forbids background starts), never again after
 * a refused start; a running service updates its notification when [changed] (also in the background, no new start);
 * it stops as soon as it is no longer [wanted].
 */
internal fun keepAliveStep(wanted: Boolean, active: Boolean, foreground: Boolean, refused: Boolean, changed: Boolean): KeepAliveStep = when {
    !wanted -> if (active) KeepAliveStep.Stop else KeepAliveStep.None
    active -> if (changed) KeepAliveStep.Update else KeepAliveStep.None
    foreground && !refused -> KeepAliveStep.Start
    else -> KeepAliveStep.None
}

internal enum class PlanOutcome { Connected, NeedsSshLogin }

/** The machine was forgotten while connecting: the whole connection plan stops, no route may connect for it. */
internal class MachineRemovedException : Exception("This machine was removed while connecting")
/** The cold-start connect found its machine unreachable; it ends without a notice. */
private class QuietStartupFailure(val environmentId: String) : Exception("Machine unreachable")
/**
 * The threads that settle pending launches of the shown machine: only rows the current connection's shell confirmed
 * ([ClientState.shellLive]); null while connecting or showing cached or retained rows, which may list a deleted thread.
 */
internal fun launchEvidence(state: ClientState): Pair<String, Set<String>>? =
    state.environment?.id?.takeIf { state.connection == ConnectionStatus.Connected && state.shellLive }?.let { it to state.threads.mapTo(HashSet()) { t -> t.id } }
/** A direct connect that never got as far as a successful session check, for reachability reasons only ([ConnectFailure]). */
internal fun Exception.isUnreachableFailure(): Boolean = this is PairingException && failure == ConnectFailure.Unreachable
/** The host rejected the saved sign-in: the same token fails on every route, so only pairing again can help. */
internal fun Exception.isAuthRejectedFailure(): Boolean = this is PairingException && failure == ConnectFailure.AuthRejected
/** [this] failure, unless only [other] is the host's rejection of the saved sign-in: that needs the user, so it is reported. */
internal fun Exception?.orRejection(other: Exception?): Exception? = if (this?.isAuthRejectedFailure() != true && other?.isAuthRejectedFailure() == true) other else this

/** Every route before SSH failed, SSH is the last option and its login is not saved. */
internal class SshLoginRequired(val input: SshConnectionInput) : Exception("SSH login required")

internal fun SshConnectionInput.hasSavedLogin(): Boolean = when (authMethod) {
    SshAuthMethod.Password -> password.isNotEmpty()
    SshAuthMethod.PrivateKey -> privateKey.isNotEmpty()
}

private fun routeLabel(kind: RouteKind) = when (kind) {
    RouteKind.Lan -> "local network"
    RouteKind.Tailnet -> "Tailscale"
    RouteKind.Public -> "HTTPS address"
    RouteKind.Ssh -> "SSH"
    RouteKind.Tunnel -> "T3 Connect tunnel"
}

/** "Trying local network…", or "Trying local network, then T3 Connect tunnel…" for a run of several kinds. */
internal fun routeStage(routes: List<EnvironmentRoute>): String =
    "Trying " + routes.map { routeLabel(it.kind) }.distinct().joinToString(", then ") + "…"

/**
 * Walks [plan] in order: each run of direct routes goes to [direct] in one call; an Ssh step runs [ssh] when
 * [sshLoginSaved]. Without a saved login SSH is skipped when a later route exists, and as the last option the walk
 * returns [PlanOutcome.NeedsSshLogin]. A failed step continues with the next; SSH host key problems (the user's decision)
 * and a machine removed meanwhile stop the walk. When every step fails, the last failure is thrown.
 */
internal suspend fun walkConnectionPlan(
    plan: List<EnvironmentRoute>,
    sshLoginSaved: Boolean,
    stage: (String) -> Unit,
    direct: suspend (List<EnvironmentRoute>) -> Unit,
    ssh: suspend () -> Unit,
): PlanOutcome {
    if (plan.isEmpty()) throw PairingException("This machine has no saved address. Pair it again.")
    var failure: Exception? = null
    var index = 0
    while (index < plan.size) {
        currentCoroutineContext().ensureActive()
        if (plan[index].kind == RouteKind.Ssh) {
            index++
            if (!sshLoginSaved) { if (index < plan.size) continue else return PlanOutcome.NeedsSshLogin }
            try { ssh(); return PlanOutcome.Connected }
            catch (e: CancellationException) { throw e }
            catch (e: SshHostKeyException) { throw e }
            catch (e: MachineRemovedException) { throw e }
            catch (e: Exception) { failure = e.orRejection(failure) }
        } else {
            val run = plan.drop(index).takeWhile { it.kind != RouteKind.Ssh }
            index += run.size
            stage(routeStage(run))
            try { direct(run); return PlanOutcome.Connected }
            catch (e: CancellationException) { throw e }
            catch (e: MachineRemovedException) { throw e }
            catch (e: Exception) { failure = e.orRejection(failure) }
        }
    }
    throw failure ?: PairingException("Could not connect")
}

/** Hints applied to the matching saved machine, or null when they change nothing (and nothing needs writing). */
internal fun applyRouteHints(environments: List<SavedEnvironment>, hints: RouteHints): List<SavedEnvironment>? {
    val current = environments.firstOrNull { it.id == hints.environmentId } ?: return null
    val updated = current.withRouteHints(hints)
    return if (updated == current) null else environments.map { if (it.id == current.id) updated else it }
}

/** The vault's learned routes and pin for the same machine win over this copy's (re-pairing, or a copy older than the vault). */
internal fun SavedEnvironment.withLearnedRoutesOf(environments: List<SavedEnvironment>): SavedEnvironment =
    environments.firstOrNull { it.id == id }?.let { copy(routes = it.routes, pinned = it.pinned) } ?: this

/**
 * A saved machine reconnected as [configured], a copy taken before the network attempt: its SSH profile applies, and its
 * name when the attempt changed it from [nameAtStart] (else a rename made meanwhile stands), while routes, pin, LAN HTTP
 * consent and token stay the vault's current ones (a revoked consent is never granted again), and a machine forgotten
 * meanwhile is not re-created.
 */
internal fun List<SavedEnvironment>.withReconnected(configured: SavedEnvironment, nameAtStart: String? = null): List<SavedEnvironment> = map { stored ->
    if (stored.id != configured.id) stored
    else configured.copy(
        name = if (configured.name == nameAtStart) stored.name else configured.name,
        routes = stored.routes,
        pinned = stored.pinned,
        allowInsecureHttp = stored.allowInsecureHttp,
    ).withTokenOf(stored)
}

/**
 * Settles composer drafts around [ThreadDraftController]'s sends. An accepted reply clears the thread's Reply draft
 * unless it was edited while the send was in flight. A launch first records its ids on the NewThread draft (so a
 * relaunch after an uncertain outcome, even after a restart, reuses them) and, once accepted, clears the draft
 * unless it was edited since. Failed or uncertain sends keep the drafts.
 */
internal class ComposerDraftSettlingClient(private val inner: TrefoilClient, private val store: ComposerDraftStore) : TrefoilClient by inner {
    override suspend fun sendMessage(text: String) = settling(text) { inner.sendMessage(text) }
    override suspend fun sendMessage(text: String, attachments: List<UploadedAttachment>, freshContext: Boolean) = settling(text) { inner.sendMessage(text, attachments, freshContext) }
    override suspend fun sendMessage(text: String, mode: FollowUpMode) = settling(text) { inner.sendMessage(text, mode) }
    override suspend fun sendMessage(text: String, mode: FollowUpMode, attachments: List<UploadedAttachment>, freshContext: Boolean) = settling(text) { inner.sendMessage(text, mode, attachments, freshContext) }

    private suspend fun settling(text: String, send: suspend () -> Unit) {
        val state = inner.state.value
        val key = state.environment?.id?.let { environment -> state.selectedThreadId?.let { ComposerDraftKey.Reply(environment, it) } }
        // Only a draft that holds exactly the sent text may be cleared by its ack.
        val revision = key?.let { store.revisionIfText(it, text) }
        send()
        if (key != null && revision != null) store.clearIfUnchanged(key, revision)
    }

    /**
     * Picks the launch identity after the stored drafts are loaded: a pending launch of the same text is resent
     * with its ids (the server replays it). A pending launch of different text is not reused, since the server would
     * replay the original and drop the new prompt: once its thread is listed it settles and the new text launches
     * with fresh ids, otherwise this fails without dispatching. The identity is persisted before dispatch; if that
     * write fails the launch still goes out (fail open: only a retry after a restart loses its identity).
     */
    override suspend fun launchThread(draft: ThreadDraft, firstMessage: String): String = launchThread(draft, firstMessage, emptyList())
    override suspend fun launchThread(draft: ThreadDraft, firstMessage: String, attachments: List<UploadedAttachment>): String {
        val environment = inner.state.value.environment?.id ?: return inner.launchThread(draft, firstMessage, attachments)
        val key = ComposerDraftKey.NewThread(environment, draft.projectId)
        store.awaitLoaded()
        var launch = draft
        var resend = false
        val pending = store.get(key)?.pendingLaunch
        if (pending != null && ComposerDraftStore.sameSubmission(pending.text, firstMessage)) {
            launch = draft.copy(threadId = pending.threadId, commandId = pending.commandId); resend = true
        } else if (pending != null) {
            val state = inner.state.value
            if (state.connection != ConnectionStatus.Connected || !state.shellLive || state.environment?.id != environment || state.threads.none { it.id == pending.threadId })
                throw IllegalStateException(UNCONFIRMED_LAUNCH)
            store.settleLaunched(environment, pending.threadId)
            if (draft.threadId == pending.threadId || draft.commandId == pending.commandId)
                launch = draft.copy(threadId = UUID.randomUUID().toString(), commandId = UUID.randomUUID().toString())
        }
        store.recordLaunch(key, launch.threadId, launch.commandId, firstMessage)
        val id = try { inner.launchThread(launch, firstMessage, attachments) }
        catch (e: CancellationException) { throw e }
        catch (e: UncertainOutcomeException) { throw e }
        catch (e: Exception) { if (!resend) store.dropLaunch(key, launch.commandId); throw e }
        store.settleLaunched(environment, launch.threadId)
        return id
    }

    private companion object {
        const val UNCONFIRMED_LAUNCH = "An earlier start of this draft is not confirmed yet. Reconnect so it can be checked, send the original prompt again, or discard the draft."
    }
}

private const val FORK_UNCERTAIN = "Could not confirm fork. Reconnect and check the thread list before trying again."

/** Counts the mutations [ThreadDraftController] sends, so a route switch can wait for them to settle. */
internal class MutationTrackingClient(private val inner: TrefoilClient, private val inFlight: AtomicInteger) : TrefoilClient by inner {
    override suspend fun sendMessage(text: String) = inFlight.tracked { inner.sendMessage(text) }
    override suspend fun sendMessage(text: String, attachments: List<UploadedAttachment>, freshContext: Boolean) = inFlight.tracked { inner.sendMessage(text, attachments, freshContext) }
    override suspend fun sendMessage(text: String, mode: FollowUpMode) = inFlight.tracked { inner.sendMessage(text, mode) }
    override suspend fun sendMessage(text: String, mode: FollowUpMode, attachments: List<UploadedAttachment>, freshContext: Boolean) = inFlight.tracked { inner.sendMessage(text, mode, attachments, freshContext) }
    override suspend fun launchThread(draft: ThreadDraft, firstMessage: String) = inFlight.tracked { inner.launchThread(draft, firstMessage) }
    override suspend fun launchThread(draft: ThreadDraft, firstMessage: String, attachments: List<UploadedAttachment>) = inFlight.tracked { inner.launchThread(draft, firstMessage, attachments) }
    override suspend fun setRuntimeMode(mode: RuntimeMode) = inFlight.tracked { inner.setRuntimeMode(mode) }
    override suspend fun answer(requestId: String, answers: Map<String, List<String>>, customAnswers: Map<String, String>) =
        inFlight.tracked { inner.answer(requestId, answers, customAnswers) }
    override suspend fun setModel(model: ModelOption) = inFlight.tracked { inner.setModel(model) }
    override suspend fun setModelOption(id: String, value: Any) = inFlight.tracked { inner.setModelOption(id, value) }
    override suspend fun setModelFavorite(key: ModelKey, favorite: Boolean) = inFlight.tracked { inner.setModelFavorite(key, favorite) }
}

internal inline fun <T> AtomicInteger.tracked(block: () -> T): T {
    incrementAndGet()
    try { return block() } finally { decrementAndGet() }
}

/** [state] with a view-model [notice] shown as its error and local [working] as busy; [state] itself when neither applies. */
internal fun withUiOverlays(state: ClientState, notice: String?, working: Boolean): ClientState =
    if (notice == null && !working) state else state.copy(error = notice ?: state.error, busy = working || state.busy)

private const val SWIPE_RIGHT_PREF = "threadSwipeRight"
private const val SWIPE_LEFT_PREF = "threadSwipeLeft"

internal fun loadSwipeActions(prefs: android.content.SharedPreferences): SwipeActions = SwipeActions(
    right = SwipeAction.of(prefs.getString(SWIPE_RIGHT_PREF, null)),
    left = SwipeAction.of(prefs.getString(SWIPE_LEFT_PREF, null)),
)

internal fun saveSwipeActions(prefs: android.content.SharedPreferences, actions: SwipeActions) {
    prefs.edit()
        .putString(SWIPE_RIGHT_PREF, actions.right.key)
        .putString(SWIPE_LEFT_PREF, actions.left.key)
        .apply()
}

private data class InboxSwitchSnapshot(
    val envId: String?,
    val connection: ConnectionStatus,
    val fresh: Boolean,
    val listed: Boolean,
    val working: Boolean,
    val attemptPhase: ConnectionPhase,
    val attemptMessage: String,
    val awaitingSshPrompt: Boolean,
)
