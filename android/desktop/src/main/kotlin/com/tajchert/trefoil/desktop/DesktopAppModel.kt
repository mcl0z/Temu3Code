package com.tajchert.trefoil.desktop

import androidx.compose.runtime.Stable
import com.tajchert.trefoil.*
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.*
import com.tajchert.trefoil.core.ssh.*
import com.tajchert.trefoil.downloads.CompletedDownload
import com.tajchert.trefoil.downloads.DesktopDownloadStore
import com.tajchert.trefoil.downloads.DownloadFileActions
import com.tajchert.trefoil.downloads.FileDownloadCoordinator
import com.tajchert.trefoil.notifications.AgentAlertDriver
import com.tajchert.trefoil.notifications.DesktopAgentAlertSink
import com.tajchert.trefoil.notifications.OpenThreadRequest
import com.tajchert.trefoil.notifications.shellFresh
import com.tajchert.trefoil.security.EnvironmentStore
import com.tajchert.trefoil.security.EnvironmentWrites
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.AttachmentUploadProgress as UiAttachmentUploadProgress
import com.tajchert.trefoil.ui.addproject.AddProjectController
import com.tajchert.trefoil.ui.files.WorkspaceFilesCoordinator
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.platform.platformElapsedRealtime
import com.tajchert.trefoil.ui.platform.platformOpenExternalUrl
import com.tajchert.trefoil.ui.diff.ChangesScrollMemory
import com.tajchert.trefoil.ui.ports.PortForwardCoordinator
import com.tajchert.trefoil.ui.pr.PullRequestCommentDrafts
import com.tajchert.trefoil.ui.pr.PullRequestListCoordinator
import com.tajchert.trefoil.ui.pr.PullRequestSender
import com.tajchert.trefoil.ui.screens.ScreenSessionCoordinator
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage

// ComposerDraftStore replaces only edited drafts. Keep a single snapshot per collector so that
// typing in one editor doesn't reparse citations and secret references in all the other drafts.
internal fun Flow<Map<ComposerDraftKey, ComposerDraft>>.replyPreviews(): Flow<Map<ComposerDraftKey, ComposerDraft>> = flow {
    var previous = emptyMap<ComposerDraftKey, ComposerDraft>()
    var previews = emptyMap<ComposerDraftKey, ComposerDraft>()
    collect { drafts ->
        val next = LinkedHashMap<ComposerDraftKey, ComposerDraft>()
        for ((key, draft) in drafts) {
            if (key !is ComposerDraftKey.Reply) continue
            next[key] = if (previous[key] === draft) {
                previews.getValue(key)
            } else {
                val preview = pastedSecretReferencesToNames(assistantCitationsToPlainText(draft.text))
                    .lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
                draft.copy(text = preview, updatedAtMillis = 0)
            }
        }
        previous = drafts
        previews = next
        emit(next)
    }
}

internal fun retryDesktopConnection(error: Exception): Boolean = when (error) {
    is SshHostKeyException -> false
    is SshConnectionException -> error.transientNetworkFailure
    is PairingException -> error.failure == ConnectFailure.Unreachable || error.failure == ConnectFailure.AfterSession
    is java.io.IOException -> true
    else -> false
}

internal fun desktopReconnectDelayMillis(attempt: Int): Long = when (attempt) {
    0 -> 300L
    1 -> 2_000L
    2 -> 5_000L
    3 -> 15_000L
    else -> 30_000L
}

/**
 * Desktop application state & session controller driving the exact same shared [TrefoilApp] UI
 * as Android, backed by [T3Client], shared pure-JVM controllers, and [DesktopStorage].
 */
@Stable
internal class DesktopAppModel(
    private val dataDir: File = defaultDesktopDataDir(),
    private val http: OkHttpClient = AppHttp.client,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    // Run T3Client's internal networking, JSON parsing, and state updates off the Swing EDT.
    private val clientScope = CoroutineScope(SupervisorJob(scope.coroutineContext[Job]) + Dispatchers.Default)
    private val secretBox = DesktopSecretBox(dataDir)
    private val vault: EnvironmentStore = DesktopEnvironmentVault(dataDir, secretBox)
    private val environmentWrites = EnvironmentWrites(vault)
    private val shellCache: ShellCacheStore = DesktopShellCacheStore(dataDir, secretBox)
    private val threadSnapshotStore = DesktopThreadSnapshotStore(dataDir, secretBox)
    private val prefs = DesktopPrefs(dataDir)
    private val downloadStore = DesktopDownloadStore()
    val downloadActions = DownloadFileActions()

    private val tokens = EnvironmentTokenRenewer(
        dpopKey = { DesktopDpopKey.loadOrCreate(dataDir, secretBox) },
        http = http,
        storeRenewed = { renewed, replaces -> saveRenewedToken(renewed, replaces) },
    )
    private val foregroundState = MutableStateFlow(true)
    var foreground: Boolean
        get() = foregroundState.value
        set(value) {
            foregroundState.value = value
            client.setAppForeground(value)
            // AWT focus also changes for popups, other apps and the tray. Scoped
            // sockets belong to the desktop process and are closed by close().
            alertDriver.setForeground(value)
        }
    private val clientSlot = ActiveClientSlot(clientScope) { childScope ->
        T3Client(childScope, tokens = tokens, http = http, clientActivityId = prefs.clientActivityId,
            heartbeatIntervalMillis = 10_000L, persistentDesktopSocket = true).apply {
            setAppForeground(foregroundState.value)
        }
    }
    private val client: T3Client get() = clientSlot.client
    val state: StateFlow<ClientState> = clientSlot.state

    private val vaultMutex = Mutex()
    private val connectionMutex = Mutex()
    private val mutationsInFlight = AtomicInteger()
    private val connector = SshTunnelConnector()

    private val _environments = MutableStateFlow<List<SavedEnvironment>>(emptyList())
    val environments: StateFlow<List<SavedEnvironment>> = _environments.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()
    private val _working = MutableStateFlow(false)
    val working: StateFlow<Boolean> = _working.asStateFlow()
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()
    private val _connectionAttempt = MutableStateFlow(ConnectionAttempt())
    val connectionAttempt: StateFlow<ConnectionAttempt> = _connectionAttempt.asStateFlow()
    private val _machineProbes = MutableStateFlow<Map<String, MachineProbe>>(emptyMap())
    val machineProbes: StateFlow<Map<String, MachineProbe>> = _machineProbes.asStateFlow()
    private val _authRejected = MutableStateFlow<Map<String, String>>(emptyMap())
    val authRejected: StateFlow<Map<String, String>> = _authRejected.asStateFlow()
    private val _sshHostKey = MutableStateFlow<SshHostKey?>(null)
    val sshHostKey: StateFlow<SshHostKey?> = _sshHostKey.asStateFlow()
    private val _sshLogin = MutableStateFlow<SshConnectionInput?>(null)
    val sshLogin: StateFlow<SshConnectionInput?> = _sshLogin.asStateFlow()
    private val _hideTestFiles = MutableStateFlow(prefs.hideTestFiles)
    val hideTestFiles: StateFlow<Boolean> = _hideTestFiles.asStateFlow()
    private val _hideViewedFiles = MutableStateFlow(prefs.hideViewedFiles)
    val hideViewedFiles: StateFlow<Boolean> = _hideViewedFiles.asStateFlow()
    private val _agentNotifications = MutableStateFlow(prefs.getBoolean(KEY_AGENT_NOTIFICATIONS, true))
    val agentNotifications: StateFlow<Boolean> = _agentNotifications.asStateFlow()
    private val _agentNotificationsOnlyWhenNeeded = MutableStateFlow(prefs.getBoolean(KEY_AGENT_NOTIFICATIONS_ONLY_WHEN_NEEDED, false))
    val agentNotificationsOnlyWhenNeeded: StateFlow<Boolean> = _agentNotificationsOnlyWhenNeeded.asStateFlow()
    private val _minimizeToTrayOnClose = MutableStateFlow(prefs.getBoolean(KEY_MINIMIZE_TO_TRAY_ON_CLOSE, false))
    val minimizeToTrayOnClose: StateFlow<Boolean> = _minimizeToTrayOnClose.asStateFlow()
    val alertSink = DesktopAgentAlertSink()
    private val alertDriver = AgentAlertDriver(
        scope = scope,
        clientState = state,
        sink = alertSink,
        enabled = _agentNotifications,
        onlyWhenNeeded = _agentNotificationsOnlyWhenNeeded,
    )
    private val _limitOrder = MutableStateFlow(decodeLimitOrder(prefs.limitOrder))
    val limitOrder: StateFlow<List<String>> = _limitOrder.asStateFlow()
    private val _appearance = MutableStateFlow(loadAppearanceSettings())
    val appearance: StateFlow<ClientAppearanceSettings> = _appearance.asStateFlow()
    private val _promptTemplates = MutableStateFlow(loadPromptTemplates())
    val promptTemplates: StateFlow<List<PromptTemplate>> = _promptTemplates.asStateFlow()
    private val _promptTemplateChipsVisible = MutableStateFlow(prefs.getBoolean("prompt_template_chips_visible", true))
    val promptTemplateChipsVisible: StateFlow<Boolean> = _promptTemplateChipsVisible.asStateFlow()
    private val _pinnedEnvironmentIds = MutableStateFlow(loadPinnedEnvironmentIds())
    val pinnedEnvironmentIds: StateFlow<Set<String>> = _pinnedEnvironmentIds.asStateFlow()
    private val _swipeActions = MutableStateFlow(loadSwipeActions())
    val swipeActions: StateFlow<SwipeActions> = _swipeActions.asStateFlow()
    private val _threadWriteReport = MutableStateFlow<String?>(null)
    val threadWriteReport: StateFlow<String?> = _threadWriteReport.asStateFlow()
    private val _scopedMachineIds = MutableStateFlow(loadCsvSetPref("scoped_machines"))
    val scopedMachineIds: StateFlow<Set<String>> = _scopedMachineIds.asStateFlow()
    private val _pinnedBrowserHeaderThreads = MutableStateFlow(loadCsvSetPref("pinned_browser_header_threads"))
    val pinnedBrowserHeaderThreads: StateFlow<Set<String>> = _pinnedBrowserHeaderThreads.asStateFlow()
    private val _hiddenBrowserHeaderThreads = MutableStateFlow(loadCsvSetPref("hidden_browser_header_threads"))
    val hiddenBrowserHeaderThreads: StateFlow<Set<String>> = _hiddenBrowserHeaderThreads.asStateFlow()
    private val _threadReadWatermarks = MutableStateFlow(loadTimestampMapPref("thread_read_watermarks"))
    val threadReadWatermarks: StateFlow<Map<String, Long>> = _threadReadWatermarks.asStateFlow()
    private val _recentUnreadPromotions = MutableStateFlow(loadTimestampMapPref("thread_recent_promotions"))
    val recentUnreadPromotions: StateFlow<Map<String, Long>> = _recentUnreadPromotions.asStateFlow()
    private val answerSubmissions = AnswerSubmissions().also { guard ->
        scope.launch {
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
    val answersPending: StateFlow<Set<String>> = answerSubmissions.pending
    private val _openedThread = MutableStateFlow<OpenThreadRequest?>(null)
    val openedThread: StateFlow<OpenThreadRequest?> = _openedThread.asStateFlow()
    private val _inboxOpening = MutableStateFlow<OpenThreadRequest?>(null)
    val inboxOpening: StateFlow<OpenThreadRequest?> = _inboxOpening.asStateFlow()
    private val _inboxOpenError = MutableStateFlow<String?>(null)
    val inboxOpenError: StateFlow<String?> = _inboxOpenError.asStateFlow()
    private val _hostResources = MutableStateFlow<HostResourcesSnapshot?>(null)
    val hostResources: StateFlow<HostResourcesSnapshot?> = _hostResources.asStateFlow()
    private var hostResourcesJob: Job? = null
    private var pendingOpen: OpenThreadRequest? = null
    private var pendingOpenJob: Job? = null
    private val threadSelection = DesktopThreadSelection(scope)
    val inboxController = MultiMachineInboxController(
        scope = scope,
        shellCache = shellCache,
        createShortClient = { s ->
            T3Client(s, tokens = tokens, http = http, clientActivityId = prefs.clientActivityId,
            heartbeatIntervalMillis = 10_000L, persistentDesktopSocket = true).apply {
                setAppForeground(false)
            }
        },
        readHostKeys = { withContext(Dispatchers.IO) { vault.readHostKeys() } },
        openSshTunnel = ::openInboxSshEndpoint,
        canAutoConnectSsh = ::canAutoConnectSshMachine,
        onRefreshCurrent = { refresh() },
        onRouteHints = { hints -> scope.launch { learnRoutes(hints) } },
        isAuthRejected = { id -> id in _authRejected.value },
    ).also { controller ->
        controller.setPrimaryTargetEnvironment(prefs.lastEnvironmentId)
        if (_scopedMachineIds.value.isNotEmpty()) {
            controller.setScopedMachineIds(_scopedMachineIds.value)
        }
    }
    val inbox = inboxController.result
    val inboxRefreshing = inboxController.isRefreshingAny
    private val threadIconsFile = File(dataDir, "thread-icons.properties")
    private val threadIconsDir = File(dataDir, "thread_icons")
    private val threadIconsLock = Any()
    @OptIn(ExperimentalCoroutinesApi::class)
    private val threadIconsPersistDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val _threadIcons = MutableStateFlow(loadThreadIcons())
    val threadIcons: StateFlow<Map<String, ThreadIconSpec>> = _threadIcons.asStateFlow()
    private val _providerActionBusy = MutableStateFlow<Set<String>>(emptySet())
    val providerActionBusy: StateFlow<Set<String>> = _providerActionBusy.asStateFlow()
    private val _settingsNotice = MutableStateFlow<String?>(null)
    val settingsNotice: StateFlow<String?> = _settingsNotice.asStateFlow()
    private val _serverUpdateLegacy = MutableStateFlow(com.tajchert.trefoil.ui.ServerUpdateUiState())
    val serverUpdateLegacy: StateFlow<com.tajchert.trefoil.ui.ServerUpdateUiState> = _serverUpdateLegacy.asStateFlow()

    private fun loadAppearanceSettings(): ClientAppearanceSettings {
        val keys = ClientAppearanceSettings().toWireMap().keys
        val map = buildMap {
            for (k in keys) prefs.getString("appearance_$k")?.let { put(k, it) }
        }
        return ClientAppearanceSettings.fromWireMap(map)
    }

    fun updateAppearance(next: ClientAppearanceSettings) {
        _appearance.value = next
        val wire = next.toWireMap()
        prefs.edit { map ->
            wire.forEach { (k, v) -> map["appearance_$k"] = v }
        }
    }

    fun resetAppearance() = updateAppearance(ClientAppearanceSettings())

    private fun loadPromptTemplates(): List<PromptTemplate> =
        PromptTemplateCodec.decode(prefs.getString("prompt_templates_json"))
            ?: defaultPromptTemplates(chinese = isChineseLocale())

    private fun persistPromptTemplates(next: List<PromptTemplate>) {
        _promptTemplates.value = next
        prefs.setString("prompt_templates_json", PromptTemplateCodec.encode(next))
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
        prefs.setBoolean("prompt_template_chips_visible", visible)
    }

    private fun loadSwipeActions(): SwipeActions = SwipeActions(
        right = SwipeAction.of(prefs.getString(KEY_SWIPE_RIGHT)),
        left = SwipeAction.of(prefs.getString(KEY_SWIPE_LEFT)),
    )

    fun setSwipeActions(actions: SwipeActions) {
        _swipeActions.value = actions
        prefs.edit { map ->
            map[KEY_SWIPE_RIGHT] = actions.right.key
            map[KEY_SWIPE_LEFT] = actions.left.key
        }
    }

    fun dismissThreadWriteReport() {
        _threadWriteReport.value = null
    }

    private fun loadPinnedEnvironmentIds(): Set<String> =
        prefs.getString("pinned_environments")?.split(',')?.map { it.trim() }?.filterTo(LinkedHashSet()) { it.isNotEmpty() } ?: emptySet()

    private fun persistPinnedEnvironmentIds(next: Set<String>) {
        _pinnedEnvironmentIds.value = next
        prefs.setString("pinned_environments", next.joinToString(","))
    }

    fun togglePinEnvironment(environment: SavedEnvironment) {
        val currentlyPinned = environment.pinned || environment.id in _pinnedEnvironmentIds.value
        setEnvironmentPinned(environment, !currentlyPinned)
    }

    fun setEnvironmentPinned(environment: SavedEnvironment, pinned: Boolean) = action(l10n("Could not update pin state.", "无法更新置顶状态。")) {
        initialized.await()
        vaultMutex.withLock {
            if (_environments.value.none { it.id == environment.id }) return@withLock
            save { saved -> saved.map { if (it.id == environment.id) it.copy(pinned = pinned) else it } }
            selectedEnvironment?.takeIf { it.id == environment.id }?.let { selectedEnvironment = it.copy(pinned = pinned) }
            liveEnvironment?.takeIf { it.id == environment.id }?.let { liveEnvironment = it.copy(pinned = pinned) }
            val current = _pinnedEnvironmentIds.value
            val next = if (pinned) current + environment.id else current - environment.id
            if (next != current) persistPinnedEnvironmentIds(next)
        }
    }

    fun setScopedMachines(ids: Set<String>) {
        val cleaned = ids.filterTo(LinkedHashSet()) { it.isNotBlank() }
        if (_scopedMachineIds.value == cleaned) return
        _scopedMachineIds.value = cleaned
        prefs.setString("scoped_machines", cleaned.joinToString(","))
        inboxController.setScopedMachineIds(cleaned)
    }

    fun refreshScopedMachines(ids: Set<String>) {
        inboxController.wakeLiveSessions()
        inboxController.refreshMachines(ids, includeSsh = false)
    }

    private fun loadCsvSetPref(key: String): Set<String> =
        prefs.getString(key)?.split(',')?.map { it.trim() }?.filterTo(LinkedHashSet()) { it.isNotEmpty() } ?: emptySet()

    fun setThreadBrowserHeaderVisible(threadId: String, visible: Boolean) {
        if (threadId.isBlank()) return
        val nextPinned = if (visible) _pinnedBrowserHeaderThreads.value + threadId else _pinnedBrowserHeaderThreads.value - threadId
        val nextHidden = if (visible) _hiddenBrowserHeaderThreads.value - threadId else _hiddenBrowserHeaderThreads.value + threadId
        _pinnedBrowserHeaderThreads.value = nextPinned
        _hiddenBrowserHeaderThreads.value = nextHidden
        prefs.edit { map ->
            map["pinned_browser_header_threads"] = nextPinned.joinToString(",")
            map["hidden_browser_header_threads"] = nextHidden.joinToString(",")
        }
    }

    private fun loadTimestampMapPref(prefKey: String): Map<String, Long> {
        val raw = prefs.getString(prefKey).orEmpty()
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

    fun markThreadRead(environmentId: String, threadId: String, atMillis: Long) {
        if (environmentId.isBlank() || threadId.isBlank() || atMillis <= 0L) return
        val key = com.tajchert.trefoil.ui.threadReadKey(environmentId, threadId)
        val current = _threadReadWatermarks.value
        val existing = current[key] ?: 0L
        if (atMillis <= existing) return
        val updated = LinkedHashMap(current)
        updated[key] = atMillis
        val bounded = if (updated.size > 500) {
            updated.entries.sortedByDescending { it.value }.take(500).associate { it.key to it.value }
        } else updated
        _threadReadWatermarks.value = bounded
        prefs.setString("thread_read_watermarks", bounded.entries.joinToString("\n") { "${it.key}=${it.value}" })
    }

    fun promoteUnreadToRecent(environmentId: String, threadId: String, atMillis: Long, floorMillis: Long) {
        if (environmentId.isBlank() || threadId.isBlank()) return
        val key = com.tajchert.trefoil.ui.threadReadKey(environmentId, threadId)
        val currentPromos = _recentUnreadPromotions.value
        val maxExistingPromo = currentPromos.values.maxOrNull() ?: 0L
        val promoRank = com.tajchert.trefoil.ui.nextRecentPromotionOrder(
            nowMillis = System.currentTimeMillis(),
            existingMaxPromotion = maxExistingPromo,
            floorMillis = floorMillis,
        )
        val updatedPromos = LinkedHashMap(currentPromos)
        updatedPromos[key] = promoRank
        val boundedPromos = if (updatedPromos.size > 200) {
            updatedPromos.entries.sortedByDescending { it.value }.take(200).associate { it.key to it.value }
        } else updatedPromos
        _recentUnreadPromotions.value = boundedPromos

        var boundedMarks = _threadReadWatermarks.value
        var marksChanged = false
        if (atMillis > 0L) {
            val existing = boundedMarks[key] ?: 0L
            if (atMillis > existing) {
                val updatedMarks = LinkedHashMap(boundedMarks)
                updatedMarks[key] = atMillis
                boundedMarks = if (updatedMarks.size > 500) {
                    updatedMarks.entries.sortedByDescending { it.value }.take(500).associate { it.key to it.value }
                } else updatedMarks
                _threadReadWatermarks.value = boundedMarks
                marksChanged = true
            }
        }
        prefs.edit { map ->
            map["thread_recent_promotions"] = boundedPromos.entries.joinToString("\n") { "${it.key}=${it.value}" }
            if (marksChanged) {
                map["thread_read_watermarks"] = boundedMarks.entries.joinToString("\n") { "${it.key}=${it.value}" }
            }
        }
    }

    fun consumeOpenedThread() {
        _openedThread.value = null
    }

    fun dismissInboxOpenError() {
        _inboxOpenError.value = null
    }

    private fun dropPendingOpen() {
        pendingOpenJob?.cancel()
        pendingOpenJob = null
        pendingOpen = null
        _inboxOpening.value = null
    }

    fun refreshHostResources() {
        val envId = state.value.environment?.id ?: run { _hostResources.value = null; return }
        if (state.value.connection != ConnectionStatus.Connected) {
            _hostResources.value = null
            return
        }
        hostResourcesJob?.cancel()
        hostResourcesJob = scope.launch {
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
        return when (input.authMethod) {
            SshAuthMethod.Password -> input.password.isNotEmpty()
            SshAuthMethod.PrivateKey -> input.privateKey.isNotEmpty()
        }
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
        val opened = SshTunnelConnector().open(input, pinned)
        return InboxSshEndpoint(opened.baseUrl, { runCatching { opened.close() } }, active = opened.active)
    }

    fun openInboxThread(environmentId: String, threadId: String) =
        openMachineThread(environmentId, threadId, trackInboxStatus = true)

    fun openAlertThread(environmentId: String, threadId: String) =
        openMachineThread(environmentId, threadId, trackInboxStatus = false)

    fun showNotice(message: String?) {
        _notice.value = message
    }

    fun setAgentNotifications(enabled: Boolean) {
        _agentNotifications.value = enabled
        prefs.setBoolean(KEY_AGENT_NOTIFICATIONS, enabled)
    }

    fun setAgentNotificationsOnlyWhenNeeded(enabled: Boolean) {
        _agentNotificationsOnlyWhenNeeded.value = enabled
        prefs.setBoolean(KEY_AGENT_NOTIFICATIONS_ONLY_WHEN_NEEDED, enabled)
    }

    fun setMinimizeToTrayOnClose(enabled: Boolean) {
        _minimizeToTrayOnClose.value = enabled
        prefs.setBoolean(KEY_MINIMIZE_TO_TRAY_ON_CLOSE, enabled)
    }

    fun loadWindowGeometry(): DesktopWindowGeometry {
        val width = prefs.getString(KEY_WINDOW_WIDTH)?.toIntOrNull()
        val height = prefs.getString(KEY_WINDOW_HEIGHT)?.toIntOrNull()
        val x = prefs.getString(KEY_WINDOW_X)?.toIntOrNull()
        val y = prefs.getString(KEY_WINDOW_Y)?.toIntOrNull()
        val maximized = prefs.getBoolean(KEY_WINDOW_MAXIMIZED, false)
        return DesktopWindowGeometry(
            width = width ?: DEFAULT_WINDOW_WIDTH,
            height = height ?: DEFAULT_WINDOW_HEIGHT,
            x = x,
            y = y,
            maximized = maximized,
        )
    }

    fun saveWindowGeometry(geometry: DesktopWindowGeometry) {
        prefs.edit { map ->
            map[KEY_WINDOW_WIDTH] = geometry.width.toString()
            map[KEY_WINDOW_HEIGHT] = geometry.height.toString()
            if (geometry.x != null && geometry.y != null) {
                map[KEY_WINDOW_X] = geometry.x.toString()
                map[KEY_WINDOW_Y] = geometry.y.toString()
            } else {
                map.remove(KEY_WINDOW_X)
                map.remove(KEY_WINDOW_Y)
            }
            map[KEY_WINDOW_MAXIMIZED] = geometry.maximized.toString()
        }
    }

    private fun openMachineThread(environmentId: String, threadId: String, trackInboxStatus: Boolean) {
        val request = OpenThreadRequest(environmentId, threadId)
        threadSelection.cancel()
        dropPendingOpen()
        pendingOpen = request
        if (trackInboxStatus) {
            _inboxOpening.value = request
            _inboxOpenError.value = null
        } else {
            _notice.value = null
        }
        pendingOpenJob = scope.launch {
            initialized.await()
            val machine = _environments.value.firstOrNull { it.id == environmentId }
            if (machine == null) {
                if (pendingOpen === request) pendingOpen = null
                val err = l10n("This machine is no longer saved.", "该机器已不存在。")
                if (trackInboxStatus) {
                    _inboxOpening.value = null
                    _inboxOpenError.value = err
                } else {
                    _notice.value = err
                }
                return@launch
            }
            val current = state.value
            val needsSwitch = current.environment?.id != machine.id ||
                current.connection == ConnectionStatus.Disconnected ||
                current.connection == ConnectionStatus.Error
            if (needsSwitch) {
                connectMachineInternal(machine)
            }
            var seen = state.value.environment?.id
            var sawWorking = !needsSwitch
            combine(state, _working, _connectionAttempt, _sshLogin, _sshHostKey) { st, busy, attempt, login, hostKey ->
                DesktopInboxSwitchSnapshot(
                    envId = st.environment?.id,
                    connection = st.connection,
                    fresh = shellFresh(st),
                    listed = st.threads.any { thread -> thread.id == threadId },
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
                if (snap.envId != null && snap.envId != seen && snap.envId != environmentId) return@first true
                seen = snap.envId
                if (snap.envId == environmentId && snap.fresh) {
                    if (!snap.listed) {
                        val opened = try {
                            client.selectThreadIn(environmentId, threadId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            false
                        }
                        if (opened) {
                            drafts.clear()
                            _openedThread.value = request
                        } else {
                            val err = l10n(
                                "This thread is no longer available on ${machine.name}.",
                                "该对话在 ${machine.name} 上已不存在或已归档。",
                            )
                            if (trackInboxStatus) _inboxOpenError.value = err else _notice.value = err
                        }
                        return@first true
                    }
                    drafts.clear()
                    val opened = try {
                        client.selectThreadIn(environmentId, threadId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    if (opened) {
                        _openedThread.value = request
                    } else {
                        val err = l10n("Could not open thread on ${machine.name}.", "无法在 ${machine.name} 上打开该对话。")
                        if (trackInboxStatus) _inboxOpenError.value = err else _notice.value = err
                    }
                    return@first true
                }
                val failed = !snap.working && (
                    snap.attemptPhase == ConnectionPhase.Failed ||
                        (sawWorking && (snap.connection == ConnectionStatus.Disconnected || snap.connection == ConnectionStatus.Error))
                    )
                if (failed) {
                    val err = snap.attemptMessage.ifBlank {
                        l10n("Could not connect to ${machine.name}.", "无法连接到 ${machine.name}。")
                    }
                    if (trackInboxStatus) _inboxOpenError.value = err else _notice.value = err
                    return@first true
                }
                false
            }
            if (pendingOpen === request) pendingOpen = null
            if (trackInboxStatus && _inboxOpening.value == request) _inboxOpening.value = null
        }
    }

    fun setTodoBarTucked(tucked: Boolean) {
        if (_appearance.value.todoBarTucked != tucked) {
            updateAppearance(_appearance.value.copy(todoBarTucked = tucked))
        }
    }

    private fun loadThreadIcons(): Map<String, ThreadIconSpec> = synchronized(threadIconsLock) {
        if (!threadIconsFile.isFile) return@synchronized emptyMap()
        runCatching {
            val props = Properties()
            threadIconsFile.bufferedReader(Charsets.UTF_8).use { props.load(it) }
            buildMap {
                for (key in props.stringPropertyNames()) {
                    val raw = props.getProperty(key) ?: continue
                    decodeThreadIconSpec(raw)?.let { put(key, it) }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun persistThreadIcons(map: Map<String, ThreadIconSpec>) {
        synchronized(threadIconsLock) {
            runCatching {
                dataDir.mkdirs()
                val props = Properties()
                map.forEach { (k, v) -> props.setProperty(k, encodeThreadIconSpec(v)) }
                val tmp = File(dataDir, "${threadIconsFile.name}.tmp")
                tmp.bufferedWriter(Charsets.UTF_8).use { props.store(it, "Trefoil Custom Thread Icons") }
                try {
                    Files.move(tmp.toPath(), threadIconsFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: Exception) {
                    Files.move(tmp.toPath(), threadIconsFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
            pruneUnusedThreadIconFilesLocked(map)
        }
    }

    private fun pruneUnusedThreadIconFilesLocked(active: Map<String, ThreadIconSpec>) {
        runCatching {
            if (!threadIconsDir.isDirectory) return
            val referenced = active.values
                .filterIsInstance<ThreadIconSpec.ImageFile>()
                .mapNotNull { runCatching { File(it.path).canonicalPath }.getOrNull() }
                .toSet()
            threadIconsDir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    val canonical = runCatching { file.canonicalPath }.getOrNull()
                    if (canonical != null && canonical !in referenced) {
                        runCatching { file.delete() }
                    }
                }
            }
        }
    }

    private fun persistThreadIconsAsync(map: Map<String, ThreadIconSpec>) {
        scope.launch(threadIconsPersistDispatcher + NonCancellable) {
            persistThreadIcons(map)
        }
    }

    fun saveThreadIcon(environmentId: String?, threadId: String, spec: ThreadIconSpec) {
        val key = threadIconKey(environmentId, threadId)
        val next = _threadIcons.updateAndGet { it + (key to spec) }
        persistThreadIconsAsync(next)
    }

    fun clearThreadIcon(environmentId: String?, threadId: String) {
        val key = threadIconKey(environmentId, threadId)
        val fallbackKey = threadIconKey(null, threadId)
        val next = _threadIcons.updateAndGet { it - key - fallbackKey }
        persistThreadIconsAsync(next)
    }

    suspend fun importThreadIconImage(sourcePath: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val trimmed = sourcePath.trim().removeSurrounding("\"").removeSurrounding("'")
            require(trimmed.isNotEmpty()) { l10n("Please choose an image file.", "请选择图片文件。") }
            val file = if (trimmed.startsWith("file://", ignoreCase = true)) {
                File(URI(trimmed))
            } else {
                File(trimmed)
            }
            require(file.isFile && file.canRead()) { l10n("Image file not found.", "找不到该图片文件。") }

            val decoded: BufferedImage = ImageIO.read(file) ?: run {
                val bytes = file.readBytes()
                val pngBytes = SkiaImage.makeFromEncoded(bytes).use { skia ->
                    skia.encodeToData(EncodedImageFormat.PNG)?.use { it.bytes }
                } ?: error(l10n("Unsupported image format.", "不支持的图片格式。"))
                ByteArrayInputStream(pngBytes).use { ImageIO.read(it) }
                    ?: error(l10n("Could not decode image.", "无法解码该图片。"))
            }

            val srcW = decoded.width
            val srcH = decoded.height
            require(srcW > 0 && srcH > 0) { l10n("Invalid image dimensions.", "图片尺寸无效。") }

            val side = minOf(srcW, srcH)
            val cropX = (srcW - side) / 2
            val cropY = (srcH - side) / 2
            val targetSize = 256
            val scaled = BufferedImage(targetSize, targetSize, BufferedImage.TYPE_INT_ARGB)
            val g = scaled.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.drawImage(decoded, 0, 0, targetSize, targetSize, cropX, cropY, cropX + side, cropY + side, null)
            } finally {
                g.dispose()
            }

            threadIconsDir.mkdirs()
            val dest = File(threadIconsDir, "${UUID.randomUUID()}.png")
            val ok = ImageIO.write(scaled, "png", dest)
            require(ok && dest.isFile && dest.length() > 0L) {
                l10n("Could not save icon image.", "无法保存图标图片。")
            }
            Result.success(dest.absolutePath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun refreshProviders() {
        val busyKey = "refresh_all"
        if (busyKey in _providerActionBusy.value) return
        val startEnvId = state.value.environment?.id
        scope.launch {
            _settingsNotice.value = null
            _providerActionBusy.update { it + busyKey }
            try {
                client.refreshProviders(refreshModels = true, reloadSecrets = true)
                if (state.value.environment?.id == startEnvId) {
                    _settingsNotice.value = l10n("Provider status refreshed.", "提供方状态已刷新。")
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (state.value.environment?.id == startEnvId) {
                    _settingsNotice.value = e.message ?: l10n("Could not refresh providers.", "刷新提供方状态失败。")
                }
            } finally {
                _providerActionBusy.update { it - busyKey }
            }
        }
    }

    fun checkServerUpdate() {
        val currentState = state.value
        val envId = currentState.environment?.id
        if (_serverUpdateLegacy.value.checking || _serverUpdateLegacy.value.updating) return
        val currentVersion = currentState.serverVersion
        val spec = if (currentVersion?.contains("-nightly", ignoreCase = true) == true) "nightly" else "latest"
        scope.launch {
            _settingsNotice.value = null
            _serverUpdateLegacy.value = com.tajchert.trefoil.ui.ServerUpdateUiState(
                environmentId = envId,
                checking = true,
                availableRelease = _serverUpdateLegacy.value.takeIf { it.environmentId == envId }?.availableRelease,
            )
            try {
                val release = client.checkServerUpdate(spec)
                if (state.value.environment?.id != envId) return@launch
                val hasNew = currentVersion.isNullOrBlank() || release.version != currentVersion
                _serverUpdateLegacy.value = com.tajchert.trefoil.ui.ServerUpdateUiState(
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
                    _serverUpdateLegacy.value = _serverUpdateLegacy.value.copy(
                        environmentId = envId,
                        checking = false,
                        notice = e.message ?: l10n("Could not check for updates.", "检查更新失败。"),
                    )
                } else if (_serverUpdateLegacy.value.environmentId == envId) {
                    _serverUpdateLegacy.value = _serverUpdateLegacy.value.copy(checking = false)
                }
            }
        }
    }

    fun applyServerUpdate() {
        val currentState = state.value
        val envId = currentState.environment?.id
        val release = _serverUpdateLegacy.value.takeIf { it.environmentId == envId }?.availableRelease ?: return
        if (_serverUpdateLegacy.value.updating || _serverUpdateLegacy.value.checking) return
        scope.launch {
            _settingsNotice.value = null
            _serverUpdateLegacy.value = _serverUpdateLegacy.value.copy(
                environmentId = envId,
                updating = true,
                notice = l10n("Updating T3 Code to ${release.version}…", "正在更新 T3 Code 至 ${release.version}…"),
            )
            try {
                val res = mutationsInFlight.tracked {
                    client.updateServer(release.version, release.databaseMigration)
                }
                if (state.value.environment?.id == envId) {
                    _serverUpdateLegacy.value = com.tajchert.trefoil.ui.ServerUpdateUiState(
                        environmentId = envId,
                        updating = false,
                        availableRelease = null,
                        notice = when (res.method) {
                            "desktop-app" -> l10n("Update staged for ${res.targetVersion}. Restart T3 Code Desktop to finish.", "已准备更新至 ${res.targetVersion}，重启桌面端后生效。")
                            else -> l10n("Updating server to ${res.targetVersion}. Reconnecting shortly…", "已触发更新至 ${res.targetVersion}，服务端正在重启…")
                        },
                    )
                } else if (_serverUpdateLegacy.value.environmentId == envId) {
                    _serverUpdateLegacy.value = _serverUpdateLegacy.value.copy(updating = false)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (state.value.environment?.id == envId) {
                    _serverUpdateLegacy.value = _serverUpdateLegacy.value.copy(
                        environmentId = envId,
                        updating = false,
                        notice = e.message ?: l10n("Server update failed.", "更新服务端失败。"),
                    )
                } else if (_serverUpdateLegacy.value.environmentId == envId) {
                    _serverUpdateLegacy.value = _serverUpdateLegacy.value.copy(updating = false)
                }
            }
        }
    }

    fun updateProvider(driver: String, instanceId: String?, targetVersion: String?) {
        val busyKey = instanceId?.takeIf { it.isNotBlank() } ?: driver
        val activeBusy = _providerActionBusy.value
        if (PROVIDER_UPDATE_ALL_KEY in activeBusy || busyKey in activeBusy) return
        val startEnvId = state.value.environment?.id
        scope.launch {
            _settingsNotice.value = null
            _providerActionBusy.update { it + busyKey }
            try {
                mutationsInFlight.tracked { client.updateProvider(driver, instanceId, targetVersion) }
                if (state.value.environment?.id == startEnvId) {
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
        val updatable = state.value.providers.filter { it.updateAvailable && it.enabled }
        if (updatable.isEmpty()) return
        val itemKeys = updatable.map { it.instanceId.ifBlank { it.driver } }
        val activeBusy = _providerActionBusy.value
        if (PROVIDER_UPDATE_ALL_KEY in activeBusy || itemKeys.any { it in activeBusy }) return
        val startEnvId = state.value.environment?.id
        val reservedKeys = itemKeys.toSet() + PROVIDER_UPDATE_ALL_KEY
        _providerActionBusy.update { it + reservedKeys }
        scope.launch {
            _settingsNotice.value = null
            var failures = 0
            var completed = 0
            var lastError: String? = null
            try {
                for (provider in updatable) {
                    if (state.value.environment?.id != startEnvId) break
                    val key = provider.instanceId.ifBlank { provider.driver }
                    try {
                        mutationsInFlight.tracked {
                            client.updateProvider(
                                provider.driver,
                                provider.instanceId.takeIf { it.isNotBlank() },
                                provider.recommendedInstallVersion,
                            )
                        }
                        completed++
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
                        l10n("Updated $completed providers.", "已更新 $completed 个供应商。")
                    } else {
                        lastError?.takeIf { failures == 1 }
                            ?: l10n("Updated with $failures failure(s).", "更新完成，其中 $failures 项失败。")
                    }
                }
            } finally {
                _providerActionBusy.update { it - reservedKeys }
            }
        }
    }

    fun updateProviderInstance(instanceId: String, displayName: String?, accentColor: String?, enabled: Boolean?) {
        val startEnvId = state.value.environment?.id
        scope.launch {
            _settingsNotice.value = null
            _providerActionBusy.update { it + instanceId }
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
                _providerActionBusy.update { it - instanceId }
            }
        }
    }

    fun setModelHidden(key: ModelKey, hidden: Boolean) {
        val startEnvId = state.value.environment?.id
        scope.launch {
            _settingsNotice.value = null
            try {
                mutationsInFlight.tracked { client.setModelHidden(key, hidden) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (state.value.environment?.id == startEnvId) {
                    _settingsNotice.value = e.message ?: l10n("Could not update model visibility.", "更新模型显隐失败。")
                }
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
        scope.launch {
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
        scope.launch {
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

    val usageController = UsageController(scope, { client })
    val usage = usageController.state
    val issuesController = IssuesController(scope, { client }, { client.state.value })
    val issueDetailController = IssueDetailController(scope, { client }, { client.state.value })
    val issues = issuesController.state
    val issueDetail = issueDetailController.state
    private val issueLinkController = IssueLinkController(scope, { client }, { _notice.value = it },
        { issueDetailController.refreshLinkedThreads() }, track = { block -> mutationsInFlight.tracked { block() } })
    val issueLinkPending = issueLinkController.pending
    val composerDraftStore = DesktopComposerDraftStore.get(dataDir, secretBox)
    val composerDrafts = composerDraftStore.drafts
    val composerDraftsLoaded = composerDraftStore.loaded
    val newThreadComposerDrafts = composerDraftStore.records
        .map { all -> all.filterKeys { it is ComposerDraftKey.NewThread } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    val replyDraftPreviews = composerDraftStore.drafts
        .replyPreviews()
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    private val issueStartController = IssueStartController(scope, { client.state.value },
        { key -> composerDraftStore.get(key)?.text }, { key, text -> composerDraftStore.updateText(key, text) }, { composerDraftStore.awaitLoaded() })
    val issueStart = issueStartController.request
    val screenSessions = ScreenSessionCoordinator(scope, clientSlot)
    val fileDownloads = FileDownloadCoordinator(scope, clientSlot, downloadStore)
    val workspaceFiles = WorkspaceFilesCoordinator(scope, clientSlot)
    val pullRequestList = PullRequestListCoordinator(scope, clientSlot)
    val addProject = AddProjectController(
        scope = scope,
        client = clientSlot,
        track = { block -> mutationsInFlight.tracked { block() } },
        notify = { _notice.value = it },
    )
    val mcpSettings = McpSettingsController(
        scope = scope,
        client = clientSlot,
        track = { block -> mutationsInFlight.tracked { block() } },
    )
    private val serverUpdateAutoCheckStore = DesktopServerUpdateAutoCheckStore(prefs)
    val serverUpdate = ServerUpdateController(
        scope = scope,
        client = clientSlot,
        track = { block -> mutationsInFlight.tracked { block() } },
        nudgeReconnect = ::nudgeServerReconnect,
        autoCheckStore = serverUpdateAutoCheckStore,
    )
    val serverMaintenance: StateFlow<ServerMaintenance?> = serverUpdate.maintenance
    val providerUpdate = ProviderUpdateController(
        scope = scope,
        client = clientSlot,
        track = { block -> mutationsInFlight.tracked { block() } },
    )
    val portForwards = PortForwardCoordinator(scope, clientSlot, clock = ::platformElapsedRealtime) { _notice.value = it }
    val handoff = HandoffController(scope, clientSlot, track = { block -> mutationsInFlight.tracked { block() } }, notify = { _notice.value = it })
    val peerLinks = PeerLinksController(
        scope = scope,
        client = clientSlot,
        withTargetClient = { target, block -> inboxController.withConnectedClient(target, block) },
        directEndpointUrlsOf = inboxController::directEndpointUrls,
        onLinksChanged = handoff::invalidateOptions,
    )
    val workspaceRecovery = WorkspaceRecoveryController(scope, clientSlot)
    val workspaceMoves = WorkspaceMoveController(scope, clientSlot, track = { block -> mutationsInFlight.tracked { block() } }, notify = { _notice.value = it })
    val mcpSignIn = McpSignInController(scope, clientSlot, track = { block -> mutationsInFlight.tracked { block() } })
    val pastedKeys = PastedKeysController(scope, clientSlot, track = { block -> mutationsInFlight.tracked { block() } })

    private val pendingDraftAttachmentKeys = ConcurrentHashMap<String, String>()
    @Volatile private var draftLaunchInFlight = false
    private val composerClient = DesktopComposerDraftSettlingClient(
        inner = DesktopMutationTrackingClient(clientSlot, mutationsInFlight),
        store = composerDraftStore,
        onLaunchActiveChanged = { draftLaunchInFlight = it },
        onLaunchAttachmentsSucceeded = { uploaded ->
            uploaded.firstOrNull()?.id?.let { id ->
                pendingDraftAttachmentKeys.remove(id)?.let { key ->
                    _composerAttachments.update { it - key }
                }
            }
        },
        onLaunchAttachmentsFailed = { envId, uploaded, discardRemote ->
            uploaded.firstOrNull()?.id?.let { pendingDraftAttachmentKeys.remove(it) }
            if (discardRemote && envId != null && uploaded.isNotEmpty()) {
                withContext(NonCancellable) {
                    uploaded.forEach { client.discardAttachment(it.id, envId) }
                }
            }
        },
    )
    private val drafts = ThreadDraftController(scope, composerClient) { _notice.value = it }
    val draft: StateFlow<ThreadDraft?> = drafts.draft
    val issueLinkNotice: StateFlow<IssueLinkNotice?> = drafts.issueLinkNotice
    private val _sendFailed = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val sendFailed: SharedFlow<Unit> = _sendFailed.asSharedFlow()

    private val _sendOutcomes = MutableStateFlow<Map<String, SendOutcome>>(emptyMap())
    val sendOutcomes: StateFlow<Map<String, SendOutcome>> = _sendOutcomes.asStateFlow()
    private val _sendsInFlight = MutableStateFlow<Set<String>>(emptySet())
    val sendsInFlight: StateFlow<Set<String>> = _sendsInFlight.asStateFlow()
    private val _dismissedPromptSuggestions = MutableStateFlow<Set<String>>(emptySet())
    val dismissedPromptSuggestions: StateFlow<Set<String>> = _dismissedPromptSuggestions.asStateFlow()
    private val _sideChat = MutableStateFlow(SideChatState())
    internal val sideChat: StateFlow<SideChatState> = _sideChat.asStateFlow()
    private val stopGuard = StopGuard(::platformElapsedRealtime)
    val stopPending: StateFlow<Set<String>> = stopGuard.pending
    private val queueGuard = QueueOperationGuard(StopGuard(::platformElapsedRealtime))
    val queueOperationPending: StateFlow<Set<String>> = queueGuard.pending
    private val resumeKeys = MutableStateFlow(emptySet<String>())
    val resumePending: StateFlow<Set<String>> =
        combine(queueGuard.pending, resumeKeys) { pending, resumes -> pending intersect resumes }
            .stateIn(scope, SharingStarted.Eagerly, emptySet())
    private val _composerAttachments = MutableStateFlow<Map<String, List<PendingComposerAttachment>>>(emptyMap())
    val composerAttachments: StateFlow<Map<String, List<PendingComposerAttachment>>> = _composerAttachments.asStateFlow()
    private val _attachmentUploading = MutableStateFlow(false)
    val attachmentUploading: StateFlow<Boolean> = _attachmentUploading.asStateFlow()
    private val _attachmentUploadProgress = MutableStateFlow<UiAttachmentUploadProgress?>(null)
    val attachmentUploadProgress: StateFlow<UiAttachmentUploadProgress?> = _attachmentUploadProgress.asStateFlow()
    private val _attachmentError = MutableStateFlow<String?>(null)
    val attachmentError: StateFlow<String?> = _attachmentError.asStateFlow()

    private val pullRequestSender = PullRequestSender(
        scope,
        sendAction = { key, action, method -> mutationsInFlight.tracked { client.runPullRequestAction(key, action, method) } },
        sendComment = { key, body -> mutationsInFlight.tracked { client.commentOnPullRequest(key, body) } },
    )
    /** Where each turn's diff was left, in memory: it outlives the Changes screen. */
    val changesScrollMemory = ChangesScrollMemory()
    /** Unsent PR comments, in memory: they outlive the panel. */
    val pullRequestCommentDrafts = PullRequestCommentDrafts()
    val pullRequestBusy: StateFlow<Set<PullRequestKey>> = pullRequestSender.busy
    val pullRequestErrors: StateFlow<Map<PullRequestKey, String>> = pullRequestSender.errors

    private var hostKeys = emptyList<SshHostKey>()
    private var hostKeysLoaded = false
    private var pendingInput: SshConnectionInput? = null
    private var tunnel: SshTunnel? = null
    private var tunnelMonitor: Job? = null
    private var connectionJob: Job? = null
    private var probeJob: Job? = null
    private var autoReconnectJob: Job? = null
    private val threadSnapshotSaveChannel = Channel<Pair<String, String>>(Channel.CONFLATED)
    private var selectedEnvironment: SavedEnvironment? = null
    private var liveEnvironment: SavedEnvironment? = null
    private var connectionEpoch = 0L
    private val shellCacheRead = mutableSetOf<String>()
    private val restoredThreadSnapshots = mutableSetOf<Pair<String, String>>()
    private val unsavedHints = mutableMapOf<String, List<RouteHints>>()

    private val shellCacheWriter = ShellCacheWriter(shellCache, CoroutineScope(SupervisorJob() + Dispatchers.IO), snapshot = { id ->
        if (_environments.value.any { it.id == id }) client.shellCacheEntry(id) else null
    })

    private val initialized = scope.async {
        try {
            vaultMutex.withLock {
                val loaded = withContext(Dispatchers.IO) { environmentWrites.load() }
                val legacyPins = _pinnedEnvironmentIds.value
                val migrated = if (legacyPins.isNotEmpty() && loaded.any { !it.pinned && it.id in legacyPins }) {
                    withContext(Dispatchers.IO) {
                        environmentWrites.write(newPairing = false) { current ->
                            current.map { env -> if (!env.pinned && env.id in legacyPins) env.copy(pinned = true) else env }
                        }
                    }
                } else {
                    loaded
                }
                _environments.value = migrated
                val pinnedIds = migrated.mapNotNullTo(LinkedHashSet()) { if (it.pinned) it.id else null }
                if (pinnedIds != _pinnedEnvironmentIds.value) {
                    persistPinnedEnvironmentIds(pinnedIds)
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { _notice.value = l10n("Saved credentials could not be unlocked.", "无法解锁已保存的凭据。") }
    }

    private val hostKeysInitialized = scope.async {
        try {
            val loaded = withContext(Dispatchers.IO) { vault.readHostKeys() }
            vaultMutex.withLock {
                if (!hostKeysLoaded) { hostKeys = loaded; hostKeysLoaded = true }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {}
    }

    init {
        scope.launch { drafts.sendFailed.collect { _sendFailed.tryEmit(Unit) } }
        scope.launch {
            val pendingLaunchKeys = composerDraftStore.drafts
                .map { all -> all.entries.mapNotNull { (k, d) -> if (d.pendingLaunch != null) k else null }.toSet() }
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)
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
                            .map(::desktopLaunchEvidence)
                            .distinctUntilChanged()
                    }
                }
                .collect { snapshot ->
                    snapshot?.let { (environmentId, threadIds) ->
                        composerDraftStore.reconcileLaunches(environmentId, threadIds)
                    }
                }
        }
        scope.launch {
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
                .collect(inboxController::onClientState)
        }
        scope.launch { _environments.collect(inboxController::onEnvironmentsChanged) }
        scope.launch {
            state
                .map { it.environment?.id to it.connection }
                .distinctUntilChanged()
                .collect { (envId, conn) ->
                    if (envId != null && conn == ConnectionStatus.Connected) {
                        refreshHostResources()
                    } else {
                        hostResourcesJob?.cancel()
                        _hostResources.value = null
                    }
                }
        }
        prefs.lastEnvironmentId?.let { envId ->
            restoreShellCacheInBackground(envId)
            prefs.getLastThreadId(envId)?.let { tid -> restoreThreadSnapshotInBackground(envId, tid) }
        }
        scope.launch {
            state.map { it.environment?.id }.distinctUntilChanged().collect {
                _settingsNotice.value = null
                usageController.reset()
                issuesController.reset()
                issueDetailController.reset()
                issueStartController.cancel()
            }
        }
        scope.launch {
            state.map { Triple(it.connection, it.issuesSupported, it.issueLinkedThreadsSupported) }.distinctUntilChanged().collect { (connection, issuesOn, _) ->
                if (connection == ConnectionStatus.Connected && !issuesOn) { issuesController.reset(); issueDetailController.reset() }
                issuesController.syncLive(); issueDetailController.syncLive()
            }
        }
        scope.launch {
            state
                .map { Triple(stopKey(it.environment?.id, it.selectedThreadId), it.canStop, it.queueSignature()) }
                .distinctUntilChanged()
                .collect { (key, canStop, signature) ->
                    if (!canStop) stopGuard.release(key)
                    queueGuard.onState(key) { signature }
                }
        }
        scope.launch { clientSlot.shellCheckpointed.collect(shellCacheWriter::changed) }
        scope.launch(Dispatchers.Default) {
            for (first in threadSnapshotSaveChannel) {
                var latest = first
                while (true) {
                    delay(1_500L)
                    val newer = threadSnapshotSaveChannel.tryReceive().getOrNull()
                    if (newer != null) {
                        latest = newer
                        continue
                    }
                    break
                }
                val (envId, threadId) = latest
                if (_environments.value.none { it.id == envId }) continue
                val bytes = client.exportThreadSnapshot(envId, threadId) ?: continue
                if (_environments.value.none { it.id == envId }) continue
                threadSnapshotStore.writeAsync(envId, threadId, bytes)
            }
        }
        scope.launch {
            clientSlot.threadSnapshotUpdated.collect { (envId, threadId) ->
                if (_environments.value.none { it.id == envId }) return@collect
                // A final frame from the previous stream can arrive after the user picked a new thread.
                val current = client.state.value
                if (!threadSelection.pending && current.environment?.id == envId && current.selectedThreadId == threadId) {
                    prefs.setLastThreadId(envId, threadId)
                }
                threadSnapshotSaveChannel.trySend(envId to threadId)
            }
        }
        scope.launch { clientSlot.routeHints.collect { learnRoutes(it) } }
        scope.launch {
            mcpSignIn.pageOpens.collect { page ->
                val url = mcpSignIn.pageToOpen(page) ?: return@collect
                if (!platformOpenExternalUrl(url)) mcpSignIn.pageOpenFailed()
            }
        }
        scope.launch {
            portForwards.externalUrls.collect { req ->
                if (platformOpenExternalUrl(req.url)) {
                    portForwards.externalOpened(req)
                } else {
                    _notice.value = l10n("No browser found to open the dev server.", "未找到可用浏览器打开开发服务器。")
                }
            }
        }
        scope.launch {
            // A socket can fail while a switch is still completing. Recheck when
            // the action settles instead of losing that single disconnect event.
            combine(state.map { it.connection to it.environment?.id }.distinctUntilChanged(), _working) { link, busy ->
                if (busy) null else link
            }.collect { link ->
                val (connection, id) = link ?: return@collect
                if (id != null && (connection == ConnectionStatus.Disconnected || connection == ConnectionStatus.Error)) {
                    shellCacheWriter.flush(id)
                    connectionDropped(id)
                }
            }
        }
        scope.launch {
            initialized.await()
            val lastId = prefs.lastEnvironmentId
            val lastEnv = lastId?.let { id -> _environments.value.firstOrNull { it.id == id } }
            if (lastEnv != null) selectMachine(lastEnv)
            probeMachines(skipId = lastEnv?.id)
        }
    }

    private suspend fun awaitHostKeys(): List<SshHostKey> {
        hostKeysInitialized.await()
        return hostKeys
    }

    private fun restoreShellCacheInBackground(environmentId: String) {
        if (!shellCacheRead.add(environmentId)) return
        val ticket = shellCache.ticket(environmentId)
        scope.launch {
            val cached = try {
                shellCache.read(environmentId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            initialized.await()
            if (_environments.value.none { it.id == environmentId }) return@launch
            if (!shellCache.valid(environmentId, ticket)) return@launch
            shellCacheWriter.markWritten(cached)
            client.restoreShell(cached)
        }
    }

    private fun restoreThreadSnapshotInBackground(environmentId: String, threadId: String) {
        if (!restoredThreadSnapshots.add(environmentId to threadId)) return
        scope.launch {
            try {
                val payload = withContext(Dispatchers.IO) { threadSnapshotStore.read(environmentId, threadId) } ?: return@launch
                withContext(Dispatchers.Default) { client.restoreThreadSnapshot(environmentId, threadId, payload) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best-effort local snapshot restore.
            }
        }
    }

    private suspend fun save(newPairing: Boolean = false, change: (List<SavedEnvironment>) -> List<SavedEnvironment>) {
        val hints = unsavedHints.toMap()
        val stored = withContext(Dispatchers.IO) {
            environmentWrites.write(newPairing) { current ->
                change(current).map { env -> hints[env.id]?.fold(env) { e, h -> e.withRouteHints(h) } ?: env }
                    .map { it.forStorage() }
            }
        }
        stored.forEach { unsavedHints.remove(it.id) }
        val removedIds = _environments.value.filter { prev -> stored.none { it.id == prev.id } }.map { it.id }
        _environments.value = stored
        if (removedIds.isNotEmpty() || newPairing) {
            shellCacheWriter.retainOnly(stored.mapTo(HashSet()) { it.id })
            removedIds.forEach { id ->
                threadSnapshotStore.clearAsync(id)
                prefs.setLastThreadId(id, null)
            }
        }
    }

    private suspend fun saveRenewedToken(renewed: SavedEnvironment, replaces: Set<String>): Boolean {
        initialized.await()
        return vaultMutex.withLock {
            save { saved -> saved.map { if (it.id == renewed.id && it.accessToken in replaces) it.withTokenOf(renewed) else it } }
            _environments.value.any { it.id == renewed.id && it.accessToken == renewed.accessToken }
        }
    }

    private suspend fun learnRoutes(hints: RouteHints) {
        try {
            initialized.await()
            vaultMutex.withLock {
                val id = hints.environmentId
                val currentList = _environments.value
                val existing = currentList.firstOrNull { it.id == id }
                if (existing == null) {
                    if (id !in unsavedHints && unsavedHints.size >= 4) unsavedHints.clear()
                    unsavedHints[id] = (unsavedHints[id].orEmpty() + hints).takeLast(4)
                    return@withLock
                }
                val updated = existing.withRouteHints(hints)
                if (updated == existing) return@withLock
                save { saved -> saved.map { if (it.id == id) it.withRouteHints(hints) else it } }
                val routes = _environments.value.first { it.id == id }.routes
                selectedEnvironment?.takeIf { it.id == id }?.let { selectedEnvironment = it.copy(routes = routes) }
                liveEnvironment?.takeIf { it.id == id }?.let { liveEnvironment = it.copy(routes = routes) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Route hint learning is best effort.
        }
    }

    private fun action(failure: String, block: suspend () -> Unit) {
        scope.launch {
            _notice.value = null
            try { block() }
            catch (e: CancellationException) { coroutineContext.ensureActive(); _notice.value = failure }
            catch (_: Exception) { _notice.value = failure }
        }
    }

    private fun mutation(failure: String, block: suspend () -> Unit) = action(failure) { mutationsInFlight.tracked { block() } }

    private fun connectionAction(
        failure: String,
        kind: ConnectionKind = ConnectionKind.Saved,
        cancelAutoReconnect: Boolean = true,
        block: suspend () -> Unit,
    ): Job {
        val epoch = ++connectionEpoch
        if (cancelAutoReconnect) {
            autoReconnectJob?.cancel()
            autoReconnectJob = null
        }
        connectionJob?.cancel()
        _sshHostKey.value = null
        if (kind != ConnectionKind.Ssh) _sshLogin.value = null
        pendingInput = null
        _notice.value = null
        _working.value = true
        _connectionAttempt.value = ConnectionAttempt(epoch, kind, ConnectionPhase.Testing, l10n("Testing connection…", "正在测试连接…"))
        connectionJob = scope.launch {
            try {
                initialized.await()
                connectionMutex.withLock {
                    if (epoch != connectionEpoch) return@withLock
                    try {
                        block()
                        if (epoch == connectionEpoch) {
                            _connectionAttempt.value = ConnectionAttempt(epoch, kind, ConnectionPhase.Succeeded, l10n("Connected", "已连接"))
                            _sshLogin.value = null
                            if (state.value.connection == ConnectionStatus.Connected) {
                                liveEnvironment = selectedEnvironment ?: state.value.environment?.forStorage()
                            }
                            (selectedEnvironment ?: state.value.environment)?.id?.let { id ->
                                prefs.lastEnvironmentId = id
                                _machineProbes.update { it + (id to MachineProbe.Online) }
                                _authRejected.update { it - id }
                            }
                        }
                    } catch (e: CancellationException) {
                        coroutineContext.ensureActive()
                        if (epoch == connectionEpoch) { pendingInput = null; connectionFailed(epoch, kind, failure) }
                    } catch (_: DesktopMachineRemovedException) {
                        if (epoch == connectionEpoch) { pendingInput = null; _connectionAttempt.value = ConnectionAttempt() }
                    } catch (e: SshHostKeyException) {
                        if (epoch == connectionEpoch) {
                            if (e.changed) {
                                pendingInput = null
                                connectionFailed(epoch, kind, "SSH host key changed for ${e.presented.host}:${e.presented.port}.")
                            } else {
                                _sshHostKey.value = e.presented
                                _connectionAttempt.value = ConnectionAttempt(epoch, kind, ConnectionPhase.AwaitingTrust, l10n("Confirm SSH host fingerprint.", "请确认 SSH 主机指纹。"))
                            }
                        }
                    } catch (e: DesktopSshLoginRequired) {
                        if (epoch == connectionEpoch) { pendingInput = null; _connectionAttempt.value = ConnectionAttempt(); _sshLogin.value = e.input }
                    } catch (e: SshConnectionException) {
                        if (epoch == connectionEpoch) { pendingInput = null; connectionFailed(epoch, kind, e.message ?: failure) }
                    } catch (e: PairingException) {
                        if (epoch == connectionEpoch) {
                            if (e.failure == ConnectFailure.AuthRejected) {
                                (selectedEnvironment ?: state.value.environment)?.id?.let { id ->
                                    _authRejected.update { it + (id to (e.message ?: l10n("Session expired; pair again.", "会话已过期，请重新配对。"))) }
                                }
                            }
                            pendingInput = null
                            connectionFailed(epoch, kind, e.message ?: failure)
                        }
                    } catch (_: Exception) {
                        if (epoch == connectionEpoch) { pendingInput = null; connectionFailed(epoch, kind, failure) }
                    }
                }
            } finally { if (epoch == connectionEpoch) _working.value = false }
        }
        return connectionJob!!
    }

    private fun connectionFailed(epoch: Long, kind: ConnectionKind, message: String) {
        _notice.value = message
        _connectionAttempt.value = ConnectionAttempt(epoch, kind, ConnectionPhase.Failed, message)
    }

    private fun connectionStage(message: String) {
        _connectionAttempt.update { it.copy(phase = ConnectionPhase.Testing, message = message) }
    }

    private suspend fun disconnectCurrent() {
        liveEnvironment = null
        tunnelMonitor?.cancel(); tunnelMonitor = null
        client.disconnect()
        val closing = tunnel; tunnel = null
        val handle = clientSlot.handle
        withContext(NonCancellable + Dispatchers.IO) {
            handle.closeSshOnly()
            closing?.close()
        }
    }

    /**
     * Parks the current foreground [LiveClientHandle] back into [inboxController]'s persistent pool
     * when switching to another scoped machine so its WebSocket & SSH tunnel stay live.
     */
    private suspend fun parkOrDisconnectCurrent(nextEnvironmentId: String? = null) {
        val currentEnv = state.value.environment
        val currentLive = state.value.connection == ConnectionStatus.Connected
        val canPark = currentEnv != null &&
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
        fresh.client.setAppForeground(foreground)
        val previous = clientSlot.swap(fresh)
        inboxController.parkLiveSession(currentEnv!!, previous)
        inboxController.onClientState(state.value)
    }

    /**
     * Zero-handshake hot swap to an already-[ConnectionStatus.Connected] pooled [LiveClientHandle],
     * serialized through [connectionAction] / [connectionMutex]. Returns true when promoted from the pool.
     */
    private fun tryHotSwapToPooled(environment: SavedEnvironment): Boolean {
        val pooledPreview = inboxController.pooledClientState(environment.id) ?: return false
        if (pooledPreview.connection != ConnectionStatus.Connected) return false
        val kind = if (environment.ssh != null) ConnectionKind.Ssh else ConnectionKind.Saved
        val failure = l10n("Could not connect to ${environment.name}.", "无法连接到 ${environment.name}。")
        connectionAction(failure, kind) {
            val target = _environments.value.firstOrNull { it.id == environment.id } ?: throw DesktopMachineRemovedException()
            val pooled = inboxController.checkoutLiveSession(target.id, requireConnected = true)
            val pooledState = pooled?.client?.state?.value
            if (pooled == null || pooledState?.connection != ConnectionStatus.Connected) {
                if (pooled != null) {
                    scope.launch(NonCancellable + Dispatchers.IO) { runCatching { pooled.close() } }
                }
                connectThroughPlan(target, interactive = true)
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
            portForwards.releaseAll()
            tunnelMonitor?.cancel(); tunnelMonitor = null
            val detachedTunnel = tunnel
            tunnel = null
            val oldHandle = clientSlot.handle
            if (detachedTunnel != null && oldHandle.sshEndpoint == null) {
                oldHandle.sshEndpoint = InboxSshEndpoint(detachedTunnel.baseUrl, { runCatching { detachedTunnel.close() } }, active = detachedTunnel.active)
            }
            pooled.client.setBackgroundPoolMode(false)
            pooled.client.setAppForeground(foreground)
            // swap publishes immediately. Do not dial a second socket for the
            // outgoing machine while its already-connected handle is being parked.
            val latestEnv = target.forStorage()
            inboxController.setPrimaryConnecting(true)
            try {
                val previous = clientSlot.swap(pooled)
                if (shouldParkCurrent) {
                    inboxController.parkLiveSession(currentEnv!!, previous)
                } else {
                    scope.launch(NonCancellable + Dispatchers.IO) { runCatching { previous.close() } }
                }
                inboxController.onClientState(state.value)
            } finally {
                inboxController.setPrimaryConnecting(false)
            }
            selectedEnvironment = latestEnv
            liveEnvironment = latestEnv
            prefs.lastEnvironmentId = target.id
            _authRejected.update { it - target.id }
            val endpoint = pooled.sshEndpoint
            val endpointActive = endpoint?.active
            if (endpoint != null && endpointActive != null) {
                tunnelMonitor = scope.launch {
                    endpointActive.filter { !it }.first()
                    connectionMutex.withLock {
                        if (clientSlot.handle === pooled && pooled.sshEndpoint === endpoint) {
                            val closingEndpoint = pooled.sshEndpoint
                            pooled.sshEndpoint = null
                            withContext(NonCancellable + Dispatchers.IO) { client.disconnect() }
                            if (closingEndpoint != null) {
                                scope.launch(NonCancellable + Dispatchers.IO) { runCatching { closingEndpoint.close() } }
                            }
                            _notice.value = l10n("SSH tunnel closed.", "SSH 隧道已断开。")
                        }
                    }
                }
            }
            val lastPong = pooled.client.millisSinceLastPong()
            if (lastPong == null || lastPong > 20_000L) {
                // Any inbound frame proves liveness. Let the single drop observer
                // own retries instead of racing it with a second connectionAction.
                scope.launch { pooled.client.verifyResumedLink(15_000L) }
            }
        }
        return true
    }

    private class DesktopSshLoginRequired(val input: SshConnectionInput) : Exception()

    private suspend fun connectThroughPlan(requested: SavedEnvironment, interactive: Boolean = true) {
        inboxController.setPrimaryTargetEnvironment(requested.id)
        inboxController.setPrimaryConnecting(true)
        inboxController.checkoutLiveSession(requested.id)?.let { stalePooled ->
            scope.launch(NonCancellable + Dispatchers.IO) { runCatching { stalePooled.close() } }
        }
        try {
            portForwards.releaseAll()
            parkOrDisconnectCurrent(requested.id)
            val environment = _environments.value.firstOrNull { it.id == requested.id } ?: throw DesktopMachineRemovedException()
            restoreShellCacheInBackground(environment.id)
            prefs.getLastThreadId(environment.id)?.let { restoreThreadSnapshotInBackground(environment.id, it) }
            selectedEnvironment = environment.forStorage()
            val plan = environment.candidateRoutes()
            val directRoutes = plan.filter { it.kind != RouteKind.Ssh }
            val input = environment.ssh?.let { environment.sshInput() }
            var failure: Exception? = null
            if (directRoutes.isNotEmpty()) {
                try {
                    connectionStage(l10n("Connecting…", "正在连接…"))
                    client.connect(environment, directRoutes)
                    if (_environments.value.none { it.id == environment.id }) {
                        client.disconnect()
                        throw DesktopMachineRemovedException()
                    }
                    return
                } catch (e: CancellationException) { throw e }
                catch (e: DesktopMachineRemovedException) { throw e }
                catch (e: Exception) { failure = e }
            }
            if (input != null) {
                val hasSavedLogin = !input.password.isNullOrBlank() || !input.privateKey.isNullOrBlank()
                if (hasSavedLogin) {
                    openSsh(input)
                    return
                }
                if (interactive) throw DesktopSshLoginRequired(input)
                throw PairingException(l10n("SSH login required.", "需要 SSH 登录凭据。"))
            }
            throw (failure ?: PairingException(l10n("Could not connect to machine.", "无法连接到该机器。")))
        } finally {
            inboxController.setPrimaryConnecting(false)
        }
    }

    private suspend fun openSsh(input: SshConnectionInput) {
        sshInputValidationError(input)?.let { throw SshConnectionException(it) }
        disconnectCurrent()
        val normalized = input.copy(host = input.host.trim(), username = input.username.trim())
        initialized.await()
        val savedId = normalized.savedEnvironmentId
        if (savedId != null && _environments.value.none { it.id == savedId }) {
            throw DesktopMachineRemovedException()
        }
        val saved = savedId?.let { id -> _environments.value.firstOrNull { it.id == id && it.ssh != null } }
        saved?.let { restoreShellCacheInBackground(it.id) }
        val currentKeys = awaitHostKeys()
        val expected = currentKeys.firstOrNull { it.host.equals(normalized.host, ignoreCase = true) && it.port == normalized.port }?.fingerprint
            ?: saved?.ssh?.takeIf { it.host.equals(normalized.host, ignoreCase = true) && it.port == normalized.port }?.fingerprint
        pendingInput = normalized
        connectionStage(l10n("Connecting over SSH…", "正在通过 SSH 连接…"))
        val opened = connector.open(normalized, expected)
        pendingInput = null
        var adopted = false
        try {
            currentCoroutineContext().ensureActive()
            val environment = if (saved == null) {
                connectionStage(l10n("Obtaining pairing credential…", "正在获取配对凭据…"))
                val credential = opened.issuePairingCredential()
                val link = opened.baseUrl.trimEnd('/') + "/pair#token=" + URLEncoder.encode(credential, "UTF-8")
                client.pair(link, normalized.name)
            } else saved.copy(baseUrl = opened.baseUrl)
            val configured = environment.copy(name = normalized.name, ssh = normalized.savedProfile(opened.hostKey))
            connectionStage(l10n("Testing T3 session…", "正在验证 T3 会话…"))
            client.connect(configured)
            currentCoroutineContext().ensureActive()
            check(opened.active.value) { "SSH tunnel closed" }
            vaultMutex.withLock {
                save(newPairing = saved == null) { stored ->
                    if (saved == null) {
                        val merged = stored.firstOrNull { it.id == configured.id }?.let { prev ->
                            if (configured.routes.isEmpty()) configured.copy(routes = prev.routes) else configured
                        } ?: configured
                        stored.filterNot { it.id == merged.id } + merged
                    } else {
                        // Reconnecting an existing machine: never resurrect a forgotten machine, and preserve renewed DPoP token/routes/LAN consent from the latest vault copy.
                        val latest = stored.firstOrNull { it.id == configured.id } ?: return@save stored
                        val merged = latest.copy(name = configured.name, ssh = configured.ssh)
                        stored.map { if (it.id == merged.id) merged else it }
                    }
                }
            }
            if (_environments.value.none { it.id == configured.id }) throw DesktopMachineRemovedException()
            selectedEnvironment = _environments.value.firstOrNull { it.id == configured.id } ?: configured.forStorage()
            tunnel = opened; adopted = true
            clientSlot.handle.sshEndpoint = InboxSshEndpoint(opened.baseUrl, { runCatching { opened.close() } }, active = opened.active)
            tunnelMonitor = scope.launch {
                opened.active.filter { !it }.first()
                connectionMutex.withLock {
                    if (tunnel === opened) {
                        client.disconnect(); tunnel = null
                        clientSlot.handle.closeSshOnly()
                        withContext(NonCancellable + Dispatchers.IO) { opened.close() }
                        _notice.value = l10n("SSH tunnel closed.", "SSH 隧道已断开。")
                    }
                }
            }
        } finally {
            if (!adopted) { client.disconnect(); withContext(NonCancellable + Dispatchers.IO) { opened.close() } }
        }
    }

    private fun connectionDropped(environmentId: String) {
        val live = liveEnvironment ?: return
        if (live.id != environmentId || _working.value || _sshLogin.value != null ||
            state.value.environment?.id != environmentId || state.value.connection == ConnectionStatus.Connected
        ) return
        liveEnvironment = null
        autoReconnectJob?.cancel()
        autoReconnectJob = scope.launch {
            var epoch = connectionEpoch
            var retry = 0
            while (isActive) {
                delay(desktopReconnectDelayMillis(retry++))
                if (epoch != connectionEpoch || _sshLogin.value != null || _sshHostKey.value != null ||
                    live.id in _authRejected.value || _environments.value.none { it.id == live.id } ||
                    state.value.connection == ConnectionStatus.Connected
                ) return@launch
                var retryAllowed = true
                val attempt = connectionAction(
                    failure = l10n("Connection lost.", "连接已断开。"),
                    cancelAutoReconnect = false,
                ) {
                    try {
                        connectThroughPlan(live, interactive = false)
                    } catch (e: Exception) {
                        retryAllowed = retryDesktopConnection(e)
                        throw e
                    }
                }
                epoch = connectionEpoch
                attempt.join()
                if (!retryAllowed || epoch != connectionEpoch) return@launch
                if (state.value.connection == ConnectionStatus.Connected && state.value.environment?.id == live.id) return@launch
            }
        }
    }

    private fun probeMachines(skipId: String? = null) {
        probeJob?.cancel()
        probeJob = scope.launch {
            initialized.await()
            val targets = _environments.value.filter { it.id != skipId }
            val keys = if (targets.any { it.ssh != null }) awaitHostKeys() else emptyList()
            _machineProbes.update { probes -> probes + targets.associate { it.id to MachineProbe.Checking } }
            val probe = EnvironmentProbe(http = http, tokens = tokens)
            supervisorScope {
                targets.forEach { env ->
                    launch {
                        val result = try {
                            probe.probe(env, env.candidateRoutes()).result
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            MachineProbe.Unknown
                        }
                        _machineProbes.update { it + (env.id to result) }
                    }
                }
            }
        }
    }

    fun pair(url: String, name: String, allowInsecureHttp: Boolean) {
        dropPendingOpen()
        connectionAction(l10n("Pairing failed.", "配对失败，请检查链接和网络。"), ConnectionKind.Pairing) {
            portForwards.releaseAll()
            disconnectCurrent()
            val paired = client.pair(url, name, allowInsecureHttp)
            client.connect(paired)
            vaultMutex.withLock {
                save(newPairing = true) { stored ->
                    val merged = stored.firstOrNull { it.id == paired.id }?.let { prev ->
                        if (paired.routes.isEmpty()) paired.copy(routes = prev.routes) else paired
                    } ?: paired
                    stored.filterNot { it.id == merged.id } + merged
                }
            }
            selectedEnvironment = _environments.value.firstOrNull { it.id == paired.id } ?: paired.forStorage()
        }
    }

    fun selectMachine(environment: SavedEnvironment) {
        if (pendingOpen?.environmentId != environment.id) dropPendingOpen()
        if (state.value.environment?.id == environment.id && state.value.connection == ConnectionStatus.Connected) return
        threadSelection.cancel()
        if (tryHotSwapToPooled(environment)) return
        connectMachineInternal(environment)
    }

    private fun connectMachineInternal(environment: SavedEnvironment) {
        if (tryHotSwapToPooled(environment)) return
        connectionAction(l10n("Could not connect to ${environment.name}.", "无法连接到 ${environment.name}。")) {
            val latest = _environments.value.firstOrNull { it.id == environment.id } ?: environment
            connectThroughPlan(latest, interactive = true)
        }
    }

    fun connectSsh(input: SshConnectionInput) {
        if (pendingOpen?.environmentId != input.savedEnvironmentId) dropPendingOpen()
        connectionAction(l10n("SSH connection failed.", "SSH 连接失败。"), ConnectionKind.Ssh) {
            input.savedEnvironmentId?.let { id ->
                inboxController.setPrimaryTargetEnvironment(id)
                inboxController.checkoutLiveSession(id)?.let { stalePooled ->
                    scope.launch(NonCancellable + Dispatchers.IO) { runCatching { stalePooled.close() } }
                }
            }
            inboxController.setPrimaryConnecting(true)
            try {
                openSsh(input)
            } finally {
                inboxController.setPrimaryConnecting(false)
            }
        }
    }

    fun trustSsh() {
        val input = pendingInput ?: return
        val key = _sshHostKey.value ?: return
        _sshHostKey.value = null; pendingInput = null
        action(l10n("Could not save SSH host trust.", "无法保存 SSH 主机指纹。")) {
            hostKeysInitialized.await()
            vaultMutex.withLock {
                val keys = hostKeys.filterNot { it.host.equals(key.host, ignoreCase = true) && it.port == key.port } + key
                withContext(Dispatchers.IO) { vault.writeHostKeys(keys) }
                hostKeys = keys; hostKeysLoaded = true
            }
            connectSsh(input)
        }
    }

    fun cancelSsh() {
        dropPendingOpen()
        connectionEpoch++; connectionJob?.cancel()
        pendingInput = null; _sshHostKey.value = null; _sshLogin.value = null
        _working.value = false; _connectionAttempt.value = ConnectionAttempt()
    }

    fun selectThread(id: String) {
        dropPendingOpen()
        drafts.clear()
        _notice.value = null
        val target = client
        val envId = target.state.value.environment?.id
        // Persist the user's last choice in click order. The session publishes the selected
        // projection through ActiveClientSlot's generation-checked state forwarder.
        if (envId != null) prefs.setLastThreadId(envId, id)
        threadSelection.start(
            isCurrent = { client === target && target.state.value.environment?.id == envId },
            tryCache = { target.trySelectCachedThread(id) },
            onCacheMiss = { if (envId != null) restoreThreadSnapshotInBackground(envId, id) },
            open = { target.selectThread(id) },
            onFailure = { _notice.value = l10n("Could not open the thread.", "无法打开该会话。") },
        )
    }

    suspend fun openIssueThread(environmentId: String, threadId: String): Boolean {
        threadSelection.cancel()
        dropPendingOpen()
        drafts.clear()
        return try {
            client.selectThreadIn(environmentId, threadId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    fun openHandoffThread(environmentId: String, threadId: String) {
        val current = state.value
        if (current.environment?.id == environmentId && current.connection == ConnectionStatus.Connected && shellFresh(current)) {
            threadSelection.cancel()
            dropPendingOpen()
            drafts.clear()
            action(l10n("Could not open thread.", "无法打开会话。")) {
                if (client.selectThreadIn(environmentId, threadId)) {
                    _openedThread.value = OpenThreadRequest(environmentId, threadId)
                } else {
                    _notice.value = l10n("Could not open thread.", "无法打开会话。")
                }
            }
        } else {
            openMachineThread(environmentId, threadId, trackInboxStatus = false)
        }
    }

    fun send(text: String) = drafts.send(text)
    fun clearAttachmentError() { _attachmentError.value = null }

    fun addComposerAttachments(key: String, paths: List<String>) {
        if (paths.isEmpty()) return
        scope.launch {
            _attachmentError.value = null
            val existing = _composerAttachments.value[key].orEmpty()
            val added = mutableListOf<PendingComposerAttachment>()
            var firstError: String? = null
            val seen = existing.mapTo(mutableSetOf()) { it.uriString }
            withContext(Dispatchers.IO) {
                for (raw in paths) {
                    if (!seen.add(raw)) continue
                    val file = if (raw.startsWith("file://")) runCatching { File(URI(raw)) }.getOrNull() else File(raw)
                    if (file == null || !file.isFile) {
                        if (firstError == null) firstError = l10n("Could not read file.", "无法读取文件。")
                        continue
                    }
                    val mime = runCatching { Files.probeContentType(file.toPath()) }.getOrNull()
                    validateAttachmentUploadSpec(file.name, mime, file.length()).onSuccess { spec ->
                        val item = PendingComposerAttachment(UUID.randomUUID().toString(), file.absolutePath, spec)
                        val limitErr = validateOutgoingAttachments((existing + added + item).map { it.spec })
                        if (limitErr != null) { if (firstError == null) firstError = limitErr }
                        else added += item
                    }.onFailure { err ->
                        if (firstError == null) firstError = err.message ?: l10n("Could not attach file.", "无法添加附件。")
                    }
                }
            }
            if (added.isNotEmpty()) _composerAttachments.update { it + (key to (it[key].orEmpty() + added)) }
            if (firstError != null) _attachmentError.value = firstError
        }
    }

    fun removeComposerAttachment(key: String, localId: String) {
        _attachmentError.value = null
        _composerAttachments.update { map ->
            val next = map[key].orEmpty().filterNot { it.localId == localId }
            if (next.isEmpty()) map - key else map + (key to next)
        }
    }

    fun replaceComposerAttachment(key: String, localId: String, newPath: String) {
        scope.launch {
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

    private suspend fun uploadPendingAttachments(
        environmentId: String,
        threadId: String?,
        items: List<PendingComposerAttachment>,
    ): List<UploadedAttachment> {
        if (items.isEmpty()) return emptyList()
        val uploaded = mutableListOf<UploadedAttachment>()
        val completedIds = mutableSetOf<String>()
        _attachmentUploading.value = true
        try {
            items.forEachIndexed { index, item ->
                val isImage = item.spec.kind == OutgoingAttachmentKind.Image
                val completedSnapshot = completedIds.toSet()
                var lastPct = -1L
                _attachmentUploadProgress.value = UiAttachmentUploadProgress(
                    activeLocalId = item.localId,
                    fileName = item.spec.name,
                    isImage = isImage,
                    currentIndex = index + 1,
                    totalCount = items.size,
                    bytesUploaded = 0L,
                    totalBytes = item.spec.sizeBytes,
                    completedIds = completedSnapshot,
                )
                val file = File(item.uriString)
                val result = client.uploadAttachment(
                    spec = item.spec,
                    openInput = { file.inputStream() },
                    environmentId = environmentId,
                    threadId = threadId,
                    onProgress = { p ->
                        val total = if (p.totalBytes > 0L) p.totalBytes else item.spec.sizeBytes
                        val pct = if (total > 0L) ((p.bytesUploaded * 100L) / total).coerceIn(0L, 100L) else 0L
                        if (pct != lastPct || (total > 0L && p.bytesUploaded >= total)) {
                            lastPct = pct
                            _attachmentUploadProgress.value = UiAttachmentUploadProgress(
                                activeLocalId = item.localId,
                                fileName = item.spec.name,
                                isImage = isImage,
                                currentIndex = index + 1,
                                totalCount = items.size,
                                bytesUploaded = p.bytesUploaded.coerceAtMost(total.coerceAtLeast(p.bytesUploaded)),
                                totalBytes = total,
                                completedIds = completedSnapshot,
                            )
                        }
                    },
                )
                uploaded += result
                completedIds += item.localId
            }
            return uploaded
        } catch (error: Throwable) {
            withContext(NonCancellable) { uploaded.forEach { client.discardAttachment(it.id, environmentId) } }
            throw error
        } finally {
            _attachmentUploading.value = false
            _attachmentUploadProgress.value = null
        }
    }

    fun sendWithAttachments(text: String, attachments: List<PendingComposerAttachment>, attachmentKey: String?) {
        if (attachments.isEmpty()) { drafts.send(text); return }
        val expectedDraft = draft.value
        if (_attachmentUploading.value || (expectedDraft != null && draftLaunchInFlight)) {
            _notice.value = l10n("Wait for the current upload or launch to finish.", "请等待当前上传或发送完成。")
            _sendFailed.tryEmit(Unit)
            return
        }
        scope.launch {
            _notice.value = null; _attachmentError.value = null
            val current = client.state.value
            val environmentId = current.environment?.id ?: run {
                _notice.value = l10n("Connect before sending attachments.", "请先连接后再发送附件。")
                _sendFailed.tryEmit(Unit)
                return@launch
            }
            val expectedDraftId = expectedDraft?.threadId
            val expectedThreadId = if (expectedDraftId == null) current.selectedThreadId else null
            val uploaded = try {
                uploadPendingAttachments(environmentId, expectedThreadId, attachments)
            } catch (e: CancellationException) {
                coroutineContext.ensureActive()
                _notice.value = l10n("File upload was cancelled.", "文件上传已取消。")
                _sendFailed.tryEmit(Unit)
                return@launch
            } catch (e: Exception) {
                _attachmentError.value = e.message ?: l10n("Upload failed.", "上传失败。")
                _sendFailed.tryEmit(Unit)
                return@launch
            }
            val afterUpload = client.state.value
            val targetMatches = if (expectedDraftId != null) {
                afterUpload.environment?.id == environmentId && draft.value?.threadId == expectedDraftId
            } else {
                draft.value == null && afterUpload.environment?.id == environmentId && afterUpload.selectedThreadId == expectedThreadId
            }
            if (!targetMatches) {
                if (uploaded.isNotEmpty()) {
                    withContext(NonCancellable) { uploaded.forEach { client.discardAttachment(it.id, environmentId) } }
                }
                _notice.value = l10n(
                    "The conversation changed while uploading attachments. Send it again.",
                    "上传附件期间会话已切换，已取消发送，请重新发送。",
                )
                _sendFailed.tryEmit(Unit)
                return@launch
            }
            if (expectedDraftId != null) {
                if (attachmentKey != null && uploaded.isNotEmpty()) {
                    pendingDraftAttachmentKeys[uploaded.first().id] = attachmentKey
                }
                drafts.send(text, uploaded)
            } else {
                try {
                    composerClient.sendMessage(text, uploaded)
                    if (attachmentKey != null) _composerAttachments.update { it - attachmentKey }
                } catch (e: CancellationException) {
                    coroutineContext.ensureActive()
                    _notice.value = UNCERTAIN_MESSAGE
                    _sendFailed.tryEmit(Unit)
                } catch (_: UncertainOutcomeException) {
                    _notice.value = UNCERTAIN_MESSAGE
                    _sendFailed.tryEmit(Unit)
                } catch (e: Exception) {
                    if (uploaded.isNotEmpty()) {
                        withContext(NonCancellable) { uploaded.forEach { client.discardAttachment(it.id, environmentId) } }
                    }
                    _notice.value = e.message ?: l10n("Send failed.", "发送失败。")
                    _sendFailed.tryEmit(Unit)
                }
            }
        }
    }

    fun submitMessage(submission: ComposerSubmission, mode: FollowUpMode?, freshContext: Boolean = false) {
        if (submission.threadId != null && stopKey(submission.environmentId, submission.threadId) in resumePending.value) {
            _notice.value = l10n("A resume operation is already in progress. Try again shortly.", "恢复操作正在进行中，请稍候重试。")
            _sendOutcomes.update { it + (submission.id to SendOutcome.Failed) }
            return
        }
        val attachments = submission.attachments
        if (attachments.isNotEmpty() && _attachmentUploading.value) {
            _notice.value = l10n("Wait for the current attachment upload to finish.", "请等待当前附件上传完成。")
            _sendOutcomes.update { it + (submission.id to SendOutcome.Failed) }
            return
        }
        _sendsInFlight.update { it + submission.id }
        scope.launch {
            _notice.value = null
            _attachmentError.value = null
            var uploaded = emptyList<UploadedAttachment>()
            val envId = submission.environmentId
            val threadId = submission.threadId
            var outcome: SendOutcome = SendOutcome.Failed
            try {
                val initial = client.state.value
                if (initial.environment?.id != envId || initial.selectedThreadId != threadId) {
                    _notice.value = l10n(
                        "The conversation changed before the message was sent. Send it again.",
                        "消息发送前会话已切换，请重新发送。",
                    )
                } else {
                    if (attachments.isNotEmpty() && envId != null) {
                        uploaded = uploadPendingAttachments(envId, threadId, attachments)
                    }
                    val afterUpload = client.state.value
                    if (afterUpload.environment?.id != envId || afterUpload.selectedThreadId != threadId) {
                        if (uploaded.isNotEmpty() && envId != null) {
                            withContext(NonCancellable) { uploaded.forEach { client.discardAttachment(it.id, envId) } }
                        }
                        _notice.value = l10n(
                            "The conversation changed while uploading attachments. Send it again.",
                            "上传附件期间会话已切换，已取消发送，请重新发送。",
                        )
                    } else {
                        val isFreshContext = freshContext || submission.freshContext
                        if (mode == null) composerClient.sendMessage(submission.text, uploaded, isFreshContext)
                        else composerClient.sendMessage(submission.text, mode, uploaded, isFreshContext)
                        submission.attachmentKey?.let { key -> _composerAttachments.update { it - key } }
                        outcome = SendOutcome.Accepted
                    }
                }
            } catch (e: CancellationException) {
                coroutineContext.ensureActive()
                _notice.value = UNCERTAIN_MESSAGE
            } catch (_: UncertainOutcomeException) {
                _notice.value = UNCERTAIN_MESSAGE
            } catch (e: Exception) {
                if (uploaded.isNotEmpty() && envId != null) {
                    withContext(NonCancellable) { uploaded.forEach { client.discardAttachment(it.id, envId) } }
                }
                _notice.value = e.message ?: l10n("Message delivery failed.", "发送消息失败。")
            } finally {
                // Outcome first, so there is never a moment when the id is in neither set.
                _sendOutcomes.update { it + (submission.id to outcome) }
                _sendsInFlight.update { it - submission.id }
            }
        }
    }

    fun consumeSendOutcome(id: String) { _sendOutcomes.update { it - id } }
    fun dismissPromptSuggestion(key: String) { _dismissedPromptSuggestions.update { (it + key).toList().takeLast(200).toSet() } }
    fun startSideChat(question: String) {
        val current = client.state.value
        val environmentId = current.environment?.id ?: return
        val parentId = current.selectedThreadId ?: return
        val idle = _sideChat.value
        if (idle.inFlight || !_sideChat.compareAndSet(idle, SideChatState(inFlight = true))) return
        scope.launch {
            val result = try {
                SideChatResult.Started(environmentId, parentId, mutationsInFlight.tracked { client.startSideChat(question) })
            } catch (e: CancellationException) {
                coroutineContext.ensureActive()
                SideChatResult.Failed(environmentId, parentId, UNCERTAIN_MESSAGE)
            } catch (e: Exception) {
                SideChatResult.Failed(environmentId, parentId, e.message ?: l10n("Side chat failed.", "发起子对话失败。"))
            }
            _sideChat.value = SideChatState(inFlight = false, result = result)
        }
    }
    fun consumeSideChatResult() { _sideChat.update { it.copy(result = null) } }
    fun deleteSideChat(target: ThreadTarget) = mutation(l10n("Could not delete side chat.", "无法删除子对话。")) { client.deleteSideChat(target) }

    private val forkGuard = ForkGuard()
    val forkState = forkGuard.state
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
            _notice.value = UNCERTAIN_MESSAGE
            Result.failure(IllegalStateException(UNCERTAIN_MESSAGE, e))
        } catch (_: UncertainOutcomeException) {
            _notice.value = UNCERTAIN_MESSAGE
            Result.failure(IllegalStateException(UNCERTAIN_MESSAGE))
        } catch (e: Exception) {
            val msg = e.message?.takeIf { it.isNotBlank() } ?: l10n("Could not fork this thread.", "无法分叉此对话。")
            _notice.value = msg
            Result.failure(IllegalStateException(msg, e))
        } finally {
            forkGuard.finish()
        }
    }
    suspend fun forkThread(runId: String? = null): Result<String> {
        val current = client.state.value
        val environmentId = current.environment?.id
            ?: return Result.failure(IllegalStateException(l10n("No active server.", "当前没有已连接的服务器。")))
        if (!forkGuard.begin()) {
            return Result.failure(IllegalStateException(l10n("Already forking this thread.", "正在分叉当前对话，请稍候。")))
        }
        return try {
            _notice.value = null
            val forkedId = mutationsInFlight.tracked { client.forkThread(runId) }
            selectThread(forkedId)
            _openedThread.value = OpenThreadRequest(environmentId, forkedId)
            Result.success(forkedId)
        } catch (e: CancellationException) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            _notice.value = UNCERTAIN_MESSAGE
            Result.failure(IllegalStateException(UNCERTAIN_MESSAGE, e))
        } catch (_: UncertainOutcomeException) {
            _notice.value = UNCERTAIN_MESSAGE
            Result.failure(IllegalStateException(UNCERTAIN_MESSAGE))
        } catch (e: Exception) {
            val msg = e.message?.takeIf { it.isNotBlank() } ?: l10n("Could not fork this thread.", "无法分叉此对话。")
            _notice.value = msg
            Result.failure(IllegalStateException(msg, e))
        } finally {
            forkGuard.finish()
        }
    }

    fun stopThread() {
        val key = stopKey(state.value.environment?.id, state.value.selectedThreadId)
        if (!stopGuard.tryBegin(key)) return
        scope.launch { delay(stopGuard.holdMs); stopGuard.expire(key) }
        mutation(l10n("Could not stop thread.", "无法停止当前会话。")) {
            try { client.stopThread() } catch (e: Throwable) { stopGuard.release(key); throw e }
        }
    }
    private fun queueOp(failure: String, resume: Boolean = false, block: suspend () -> Unit) {
        val current = state.value
        val key = stopKey(current.environment?.id, current.selectedThreadId)
        val token = queueGuard.tryBegin(key, current.queueSignature()) ?: return
        resumeKeys.update { if (resume) it + key else it - key }
        scope.launch { delay(queueGuard.holdMs); queueGuard.expire(key, token) }
        mutation(failure) {
            try {
                block()
                val now = state.value
                queueGuard.completed(key, token, now.queueSignature().takeIf { stopKey(now.environment?.id, now.selectedThreadId) == key })
            } catch (e: Throwable) { queueGuard.failed(key, token); throw e }
        }
    }
    fun cancelQueued(runId: String) = queueOp(l10n("Could not cancel queued message.", "无法取消排队消息。")) { client.cancelQueuedMessage(runId) }
    fun editQueued(runId: String, newText: String) = queueOp(l10n("Could not edit queued message.", "无法编辑排队消息。")) { client.editQueuedMessage(runId, newText) }
    fun steerQueued(runId: String) = queueOp(l10n("Could not steer queued message.", "无法转向发送。")) { client.steerQueuedMessage(runId) }
    fun reorderQueued(runId: String, beforeRunId: String?) = queueOp(l10n("Could not move queued message.", "无法调整排队消息顺序。")) { client.reorderQueuedMessage(runId, beforeRunId) }
    fun resumeQueue() = queueOp(l10n("Could not resume queue.", "无法继续队列。"), resume = true) { client.resumeQueue() }
    suspend fun resumeThread(target: ThreadTarget, runId: String): Result<Unit> {
        val current = client.state.value
        if (current.environment?.id != target.environmentId || current.selectedThreadId != target.threadId) {
            return Result.failure(IllegalStateException(l10n("The conversation changed before it was resumed. Try again.", "恢复前对话已切换，请重试。")))
        }
        val key = stopKey(target.environmentId, target.threadId)
        val token = queueGuard.tryBegin(key, current.queueSignature())
            ?: return Result.failure(IllegalStateException(l10n("A queue or resume operation is already in progress.", "队列或恢复操作正在进行中。")))
        resumeKeys.update { it + key }
        scope.launch { delay(queueGuard.holdMs); queueGuard.expire(key, token) }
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
    fun setInteractionMode(mode: String) = mutation(l10n("Could not change mode.", "无法切换模式。")) { client.setInteractionMode(mode) }
    fun approveProposedPlan(planId: String?, planMarkdown: String) = mutation(l10n("Could not approve plan.", "无法批准计划。")) { client.approveProposedPlan(planId, planMarkdown) }
    suspend fun answerSecretRequest(threadId: String, turnItemId: String, answer: SecretRequestAnswer): Result<Unit> =
        try {
            mutationsInFlight.tracked { client.answerSecretRequest(threadId, turnItemId, answer) }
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
            Result.failure(LinkRequestRefused(l10n("Could not answer the link request. Try again.", "无法提交关联请求，请重试。")))
        }
    suspend fun answerFeedbackRequest(threadId: String, turnItemId: String, send: Boolean, includeConversation: Boolean): Result<Unit> =
        try {
            mutationsInFlight.tracked { client.answerFeedbackRequest(threadId, turnItemId, send, includeConversation) }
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
    fun respondWithFeedback(id: String, decision: String, answers: Map<String, List<String>> = emptyMap(), feedback: String? = null) {
        if (!answerSubmissions.tryStart(id, state.value.selectedThreadId)) return
        mutation(l10n("Could not submit response.", "提交回复失败。")) {
            var success = false
            try { client.respond(id, decision, answers, feedback); success = true } finally { answerSubmissions.settled(id, success) }
        }
    }
    fun dismissUserInput(id: String) {
        if (!answerSubmissions.tryStart(id, state.value.selectedThreadId)) return
        mutation(l10n("Could not dismiss question.", "无法忽略该问题。")) {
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
            mutationsInFlight.tracked { client.rollbackCheckpoint(target, restoreFiles) }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    suspend fun searchProjectEntries(cwd: String, query: String): List<ProjectEntryMatch> =
        try {
            client.searchProjectEntries(cwd, query)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    suspend fun searchThreadMessages(threadId: String, query: String): List<ThreadSearchHit> =
        try {
            client.searchThreadMessages(threadId, query)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    suspend fun browseFilesystem(partialPath: String, cwd: String? = null): Result<FilesystemBrowseResult> =
        client.browseFilesystem(partialPath, cwd)
    suspend fun ensureProjectForDirectory(workspaceRoot: String, createIfMissing: Boolean = false): Result<Project> =
        mutationsInFlight.tracked { client.ensureProjectForDirectory(workspaceRoot, createIfMissing = createIfMissing) }
    suspend fun refreshProviderWorkspaceCommands(instanceId: String, cwd: String, fresh: Boolean = false): Result<ProviderWorkspaceCommandSnapshot?> =
        client.refreshProviderWorkspaceCommands(instanceId, cwd, fresh)
    fun loadActivity(id: String) = action(l10n("Could not load activity.", "无法加载活动详情。")) { client.loadActivity(id) }
    fun loadEarlierHistory() = action(l10n("Could not load earlier history.", "无法加载更早记录。")) { client.loadEarlierHistory() }
    fun loadOlderSettledThreads(projectId: String?) {
        scope.launch {
            try { client.loadOlderSettledThreads(projectId) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
        }
    }
    fun loadArchivedThreads(force: Boolean = false, includePooled: Boolean = false) {
        scope.launch {
            try { client.loadArchivedThreads(force) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
        }
        if (includePooled) {
            inboxController.loadArchivedForLivePool(force)
        }
    }
    fun openInspector(id: String) = action(l10n("Could not open thread.", "无法打开子代理线程。")) { client.openInspector(id) }
    fun closeInspector() = client.closeInspector()
    fun stopSubagent(id: String) = mutation(l10n("Could not stop subagent.", "无法停止子代理。")) { client.stopSubagent(id) }
    fun threadAction(target: ThreadTarget, operation: ThreadAction, value: String?) = mutation(l10n("Could not update thread.", "无法更新会话。")) {
        if (target.environmentId != state.value.environment?.id && inboxController.threadActionOnPooled(target, operation, value)) return@mutation
        client.threadAction(target, operation, value)
    }
    fun writeThreads(writes: List<ThreadWrite>) {
        if (writes.isEmpty()) return
        val titles = state.value.threads.associate { it.id to it.title }
        mutation(l10n("Could not update threads.", "无法更新对话。")) {
            val failures = client.writeThreads(writes)
            threadWriteReport(failures) { titles[it] }?.let { _threadWriteReport.value = it }
        }
    }
    fun undoSettlement(undo: SettlementUndo) {
        val titles = state.value.threads.associate { it.id to it.title }
        mutation(l10n("Could not undo settlement.", "无法撤销归档。")) {
            val failures = client.undoSettlement(undo)
            threadWriteReport(failures) { titles[it] }?.let { _threadWriteReport.value = it }
        }
    }
    fun respond(id: String, decision: String, answers: Map<String, List<String>>) {
        if (!answerSubmissions.tryStart(id, state.value.selectedThreadId)) return
        mutation(l10n("Could not submit response.", "提交回复失败。")) {
            var success = false
            try { client.respond(id, decision, answers); success = true } finally { answerSubmissions.settled(id, success) }
        }
    }
    fun answer(id: String, answers: Map<String, List<String>>, customAnswers: Map<String, String>) {
        if (!answerSubmissions.tryStart(id, state.value.selectedThreadId)) return
        mutation(l10n("Could not submit response.", "提交回复失败。")) {
            var success = false
            try { client.answer(id, answers, customAnswers); success = true } finally { answerSubmissions.settled(id, success) }
        }
    }
    fun startDraft(draft: ThreadDraft) {
        dropPendingOpen()
        val launch = state.value.environment?.id?.let {
            composerDraftStore.get(ComposerDraftKey.NewThread(it, draft.projectId))?.pendingLaunch
        }
        val ids = if (launch == null) draft else draft.copy(threadId = launch.threadId, commandId = launch.commandId)
        drafts.start(issueStartController.take(state.value.environment?.id)?.let { ids.copy(issueLink = it) } ?: ids)
    }
    fun cancelDraft() = drafts.clear()
    fun composerDraft(key: ComposerDraftKey): ComposerDraft? = composerDraftStore.get(key)
    fun updateComposerDraft(key: ComposerDraftKey, text: String, modelInstanceId: String? = null, model: String? = null, runtimeMode: String? = null, effort: String? = null, fastMode: Boolean? = null) =
        composerDraftStore.update(key, text, modelInstanceId, model, runtimeMode, effort, fastMode)
    fun updateComposerDraftWithEnv(key: ComposerDraftKey, text: String, modelInstanceId: String? = null, model: String? = null, runtimeMode: String? = null, effort: String? = null, fastMode: Boolean? = null, envMode: String? = null, options: Map<String, Any> = emptyMap()) =
        composerDraftStore.update(key, text, modelInstanceId, model, runtimeMode, effort, fastMode, envMode, options)
    fun updateComposerDraftText(key: ComposerDraftKey, text: String) = composerDraftStore.updateText(key, text)
    fun clearComposerDraft(key: ComposerDraftKey) = composerDraftStore.clear(key)
    fun moveComposerDraft(from: ComposerDraftKey, to: ComposerDraftKey, keepSource: Boolean): Boolean = composerDraftStore.move(from, to, keepSource)
    fun discardComposerDraft(key: ComposerDraftKey): ComposerDraftDiscard? = composerDraftStore.discard(key)
    fun restoreComposerDraft(discard: ComposerDraftDiscard) { composerDraftStore.restore(discard) }
    fun setRuntimeMode(mode: RuntimeMode) = drafts.setRuntimeMode(mode)
    fun setEnvMode(mode: ThreadEnvMode) = drafts.setEnvMode(mode)
    fun setModel(model: ModelOption) = drafts.setModel(model)
    fun setModelOption(id: String, value: Any) = drafts.setModelOption(id, value)
    fun setModelFavorite(key: ModelKey, favorite: Boolean) = mutation(l10n("Could not update favorite.", "无法更新收藏模型。")) { client.setModelFavorite(key, favorite) }
    fun startThreadFromIssue(environmentId: String?, summary: IssueSummary?) = issueStartController.start(environmentId, summary)
    fun replaceIssueStartDraft() = issueStartController.replace()
    fun keepIssueStartDraft() = issueStartController.keep()
    fun cancelIssueStart() = issueStartController.cancel()
    fun linkIssue(link: ThreadIssueLink) = issueLinkController.link(link)
    fun unlinkIssue(key: IssueKey) = issueLinkController.unlink(key)
    fun retryIssueLink() = drafts.retryIssueLink()
    fun dismissIssueLinkNotice() = drafts.dismissIssueLinkNotice()
    fun dismissStoppedForwards(environmentId: String) { portForwards.dismissStoppedNotice(environmentId) }
    fun setHideTestFiles(hidden: Boolean) { _hideTestFiles.value = hidden; prefs.hideTestFiles = hidden }
    fun setHideViewedFiles(hidden: Boolean) { _hideViewedFiles.value = hidden; prefs.hideViewedFiles = hidden }
    fun setLimitOrder(ids: List<String>) { prefs.limitOrder = encodeLimitOrder(ids); _limitOrder.value = ids }
    suspend fun loadTurnDiff(turnCount: Int): DiffDocument = client.loadTurnDiff(turnCount)
    fun prPanel(key: PullRequestKey): StateFlow<PrPanelState> = client.prPanel(key)
    suspend fun refreshPullRequest(key: PullRequestKey) = client.refreshPullRequest(key)
    suspend fun loadPullRequestDiff(key: PullRequestKey, cursor: String?): PrDiffPage = client.loadPullRequestDiff(key, cursor)
    suspend fun loadPullRequestFilesViewed(key: PullRequestKey): PrFilesViewed = client.pullRequestFilesViewed(key)
    suspend fun setPullRequestFileViewed(key: PullRequestKey, path: String, viewed: Boolean) =
        scope.async { client.setPullRequestFileViewed(key, path, viewed) }.await()
    suspend fun loadPullRequestArtifacts(key: PullRequestKey, page: Int, headSha: String?): PrArtifactsPage =
        client.pullRequestArtifacts(key, page, headSha)
    suspend fun loadPullRequestHtmlArtifact(key: PullRequestKey, number: Int, updatedAt: String, page: Int, headSha: String?): String =
        client.pullRequestHtmlArtifact(key, number, updatedAt, page, headSha)
    fun runPullRequestAction(key: PullRequestKey, action: PrAction, method: PrMergeMethod?) = pullRequestSender.run(key, action, method)
    fun commentOnPullRequest(key: PullRequestKey, body: String) = pullRequestSender.comment(key, body)
    fun dismissPullRequestError(key: PullRequestKey) = pullRequestSender.dismissError(key)
    fun setThreadShown(shown: Boolean) {
        client.setThreadViewing(shown)
        alertDriver.setThreadShown(shown)
    }
    fun setHtmlPreviewTheme(theme: HtmlPreviewTheme?) = client.setHtmlPreviewTheme(theme)

    fun reconnect() {
        val target = selectedEnvironment ?: state.value.environment?.forStorage() ?: return
        selectMachine(target)
    }

    fun reconnectForServerUpdate() {
        val targetId = serverUpdate.state.value.update.environmentIdOrNull()
        val target = targetId?.let { id -> _environments.value.firstOrNull { it.id == id } }
        if (target != null) selectMachine(target) else reconnect()
    }

    private fun nudgeServerReconnect(environmentId: String): ReconnectNudge {
        val current = state.value
        val activeId = selectedEnvironment?.id ?: current.environment?.id
        if (activeId != environmentId) return ReconnectNudge.OtherMachine
        if (_sshLogin.value != null || _sshHostKey.value != null) return ReconnectNudge.NeedsUser
        if (_working.value || current.connection == ConnectionStatus.Connecting || current.connection == ConnectionStatus.Reconnecting) {
            return ReconnectNudge.InFlight
        }
        val target = _environments.value.firstOrNull { it.id == environmentId } ?: return ReconnectNudge.OtherMachine
        connectMachineInternal(target)
        return ReconnectNudge.Started
    }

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
        scope.launch {
            val startedAt = System.currentTimeMillis()
            try {
                if (live) {
                    client.refreshThreads()
                    val elapsed = System.currentTimeMillis() - startedAt
                    if (elapsed in 0L until 320L) delay(320L - elapsed)
                } else {
                    combine(_working, _sshHostKey, _sshLogin) { working, hostKey, login -> !working || hostKey != null || login != null }.first { it }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                _notice.value = l10n("Could not refresh threads. Check the connection and try again.", "刷新对话列表失败，请检查连接后重试。")
            } finally {
                _isRefreshing.value = false
                inboxController.onCurrentRefreshingChanged(false)
            }
        }
    }

    fun disconnect() {
        threadSelection.cancel()
        alertDriver.cancelAll()
        state.value.environment?.id?.let { id ->
            pastedKeys.clear(id)
            pullRequestCommentDrafts.forget(id)
            changesScrollMemory.forget(id)
        }
        dropPendingOpen()
        connectionEpoch++; autoReconnectJob?.cancel(); connectionJob?.cancel()
        scope.launch { connectionMutex.withLock { portForwards.releaseAll(); disconnectCurrent() } }
    }

    fun allowLocalNetworkHttp(environmentId: String, allowed: Boolean) = action(l10n("Could not save setting.", "无法保存设置。")) {
        initialized.await()
        vaultMutex.withLock {
            save { saved -> saved.map { if (it.id == environmentId) it.copy(allowInsecureHttp = allowed) else it } }
        }
    }

    fun renameEnvironment(environment: SavedEnvironment, newName: String) = action(l10n("Could not rename machine.", "无法重命名机器。")) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed == environment.name) return@action
        initialized.await()
        vaultMutex.withLock {
            if (_environments.value.none { it.id == environment.id }) return@withLock
            save { saved -> saved.map { if (it.id == environment.id) it.copy(name = trimmed) else it } }
            selectedEnvironment?.takeIf { it.id == environment.id }?.let { selectedEnvironment = it.copy(name = trimmed) }
            liveEnvironment?.takeIf { it.id == environment.id }?.let { liveEnvironment = it.copy(name = trimmed) }
            client.updateEnvironmentName(environment.id, trimmed)
        }
    }

    fun forget(environment: SavedEnvironment) = action(l10n("Could not remove machine.", "无法移除机器。")) {
        val id = environment.id
        pastedKeys.clear(id)
        pullRequestCommentDrafts.forget(id)
        changesScrollMemory.forget(id)
        _authRejected.update { it - id }
        shellCacheRead += id
        if (pendingOpen?.environmentId == id) dropPendingOpen()
        composerDraftStore.clearEnvironment(id)
        if (drafts.environmentId == id || state.value.environment?.id == id) drafts.clear()
        if (selectedEnvironment?.id == id || state.value.environment?.id == id) {
            cancelSsh()
            alertDriver.cancelAll()
        }
        _machineProbes.update { it - id }
        _composerAttachments.update { map -> map.filterKeys { !it.startsWith("$id:") } }
        restoredThreadSnapshots.removeAll { it.first == id }
        if (prefs.lastEnvironmentId == id) prefs.lastEnvironmentId = null
        if (id in _pinnedEnvironmentIds.value) persistPinnedEnvironmentIds(_pinnedEnvironmentIds.value - id)
        if (id in _scopedMachineIds.value) setScopedMachines(_scopedMachineIds.value - id)
        serverUpdateAutoCheckStore.clear(id)
        connectionMutex.withLock {
            if (selectedEnvironment?.id == id || liveEnvironment?.id == id || state.value.environment?.id == id) {
                autoReconnectJob?.cancel()
                autoReconnectJob = null
                portForwards.releaseAll()
                disconnectCurrent()
                if (selectedEnvironment?.id == id) selectedEnvironment = null
                if (liveEnvironment?.id == id) liveEnvironment = null
            }
            client.forgetEnvironment(id)
            shellCacheWriter.wipe(id)
            fileDownloads.htmlRenders.evictEnvironment(id)
            initialized.await()
            vaultMutex.withLock { save { saved -> saved.filterNot { it.id == id } } }
        }
    }

    fun openDownloaded(completed: CompletedDownload) {
        if (!downloadActions.openFile(completed)) {
            _notice.value = l10n("Could not open ${completed.displayName}.", "无法打开 ${completed.displayName}。")
        }
    }

    fun revealDownloaded(completed: CompletedDownload) {
        downloadActions.openDirectory(completed)
    }

    fun close() {
        threadSelection.cancel()
        alertDriver.cancelAll()
        alertSink.detachTrayIcon()
        runCatching { runBlocking { withTimeoutOrNull(1_500L) { composerDraftStore.flush() } } }
        prefs.flushSync()
        probeJob?.cancel()
        pendingOpenJob?.cancel()
        inboxController.close()
        autoReconnectJob?.cancel()
        pullRequestList.close()
        screenSessions.close()
        tunnelMonitor?.cancel()
        val closing = tunnel; tunnel = null
        if (closing != null) runCatching { closing.close() }
        shellCacheWriter.close(state.value.environment?.id)
        clientSlot.close()
        clientScope.cancel()
        scope.cancel()
    }

    private companion object {
        const val PROVIDER_UPDATE_ALL_KEY = "update_all"
        const val KEY_SWIPE_RIGHT = "thread_swipe_right"
        const val KEY_SWIPE_LEFT = "thread_swipe_left"
        const val KEY_AGENT_NOTIFICATIONS = "agent_notifications"
        const val KEY_AGENT_NOTIFICATIONS_ONLY_WHEN_NEEDED = "agent_notifications_only_when_needed"
        const val KEY_MINIMIZE_TO_TRAY_ON_CLOSE = "minimize_to_tray_on_close"
        const val KEY_WINDOW_WIDTH = "window_width"
        const val KEY_WINDOW_HEIGHT = "window_height"
        const val KEY_WINDOW_X = "window_x"
        const val KEY_WINDOW_Y = "window_y"
        const val KEY_WINDOW_MAXIMIZED = "window_maximized"
        const val DEFAULT_WINDOW_WIDTH = 1280
        const val DEFAULT_WINDOW_HEIGHT = 840
    }
}

internal data class DesktopWindowGeometry(
    val width: Int,
    val height: Int,
    val x: Int? = null,
    val y: Int? = null,
    val maximized: Boolean = false,
)

private class DesktopServerUpdateAutoCheckStore(
    private val prefs: DesktopPrefs,
) : ServerUpdateAutoCheckStore {
    override fun lastCheck(environmentId: String): Long? =
        prefs.getString(lastCheckKey(environmentId))?.toLongOrNull()

    override fun recordCheck(environmentId: String, at: Long) {
        prefs.setString(lastCheckKey(environmentId), at.toString())
    }

    override fun foundRelease(environmentId: String): ServerReleaseCheck? {
        val target = prefs.getString(foundTargetKey(environmentId))?.takeIf { it.isNotBlank() } ?: return null
        val from = prefs.getString(foundFromKey(environmentId)).orEmpty()
        val migration = prefs.getString(foundMigrationKey(environmentId))?.toIntOrNull()
        return ServerReleaseCheck(fromVersion = from, targetVersion = target, targetDatabaseMigration = migration)
    }

    override fun recordFoundRelease(environmentId: String, check: ServerReleaseCheck?) {
        prefs.edit { map ->
            val targetKey = foundTargetKey(environmentId)
            val fromKey = foundFromKey(environmentId)
            val migrationKey = foundMigrationKey(environmentId)
            val target = check?.targetVersion?.takeIf { it.isNotBlank() }
            if (target == null) {
                map.remove(targetKey)
                map.remove(fromKey)
                map.remove(migrationKey)
            } else {
                map[targetKey] = target
                map[fromKey] = check.fromVersion
                if (check.targetDatabaseMigration != null) {
                    map[migrationKey] = check.targetDatabaseMigration.toString()
                } else {
                    map.remove(migrationKey)
                }
            }
        }
    }

    fun clear(environmentId: String) {
        prefs.edit { map ->
            map.remove(lastCheckKey(environmentId))
            map.remove(foundTargetKey(environmentId))
            map.remove(foundFromKey(environmentId))
            map.remove(foundMigrationKey(environmentId))
        }
    }

    private fun lastCheckKey(id: String) = "server_update_last_check_$id"
    private fun foundFromKey(id: String) = "server_update_found_from_$id"
    private fun foundTargetKey(id: String) = "server_update_found_target_$id"
    private fun foundMigrationKey(id: String) = "server_update_found_migration_$id"
}

private class DesktopMachineRemovedException : Exception("This machine was removed while connecting")

private fun desktopLaunchEvidence(state: ClientState): Pair<String, Set<String>>? =
    state.environment?.id?.takeIf { state.connection == ConnectionStatus.Connected && state.shellLive }
        ?.let { it to state.threads.mapTo(HashSet()) { t -> t.id } }

/**
 * Mirrors Android's `ComposerDraftSettlingClient`: clears Reply drafts only if unchanged since the send started
 * (by revision), persists and settles NewThread launch identities, and settles/discards draft attachments cleanly.
 */
private class DesktopComposerDraftSettlingClient(
    private val inner: TrefoilClient,
    private val store: ComposerDraftStore,
    private val onLaunchActiveChanged: (Boolean) -> Unit = {},
    private val onLaunchAttachmentsSucceeded: (List<UploadedAttachment>) -> Unit = {},
    private val onLaunchAttachmentsFailed: suspend (environmentId: String?, attachments: List<UploadedAttachment>, discardRemote: Boolean) -> Unit = { _, _, _ -> },
) : TrefoilClient by inner {
    override suspend fun sendMessage(text: String) = settling(text) { inner.sendMessage(text) }
    override suspend fun sendMessage(text: String, attachments: List<UploadedAttachment>, freshContext: Boolean) =
        settling(text) { inner.sendMessage(text, attachments, freshContext) }
    override suspend fun sendMessage(text: String, mode: FollowUpMode) = settling(text) { inner.sendMessage(text, mode) }
    override suspend fun sendMessage(text: String, mode: FollowUpMode, attachments: List<UploadedAttachment>, freshContext: Boolean) =
        settling(text) { inner.sendMessage(text, mode, attachments, freshContext) }

    private suspend fun settling(text: String, send: suspend () -> Unit) {
        val state = inner.state.value
        val key = state.environment?.id?.let { environment -> state.selectedThreadId?.let { ComposerDraftKey.Reply(environment, it) } }
        val revision = key?.let { store.revisionIfText(it, text) }
        send()
        if (key != null && revision != null) store.clearIfUnchanged(key, revision)
    }

    override suspend fun launchThread(draft: ThreadDraft, firstMessage: String): String =
        launchThread(draft, firstMessage, emptyList())

    override suspend fun launchThread(draft: ThreadDraft, firstMessage: String, attachments: List<UploadedAttachment>): String {
        onLaunchActiveChanged(true)
        val environment = inner.state.value.environment?.id
        try {
            if (environment == null) {
                val id = try {
                    inner.launchThread(draft, firstMessage, attachments)
                } catch (e: CancellationException) {
                    onLaunchAttachmentsFailed(null, attachments, false)
                    throw e
                } catch (e: UncertainOutcomeException) {
                    onLaunchAttachmentsFailed(null, attachments, false)
                    throw e
                } catch (e: Exception) {
                    onLaunchAttachmentsFailed(null, attachments, true)
                    throw e
                }
                onLaunchAttachmentsSucceeded(attachments)
                return id
            }
            val key = ComposerDraftKey.NewThread(environment, draft.projectId)
            store.awaitLoaded()
            var launch = draft
            var resend = false
            val pending = store.get(key)?.pendingLaunch
            if (pending != null && ComposerDraftStore.sameSubmission(pending.text, firstMessage)) {
                launch = draft.copy(threadId = pending.threadId, commandId = pending.commandId)
                resend = true
            } else if (pending != null) {
                val state = inner.state.value
                if (state.connection != ConnectionStatus.Connected || !state.shellLive || state.environment?.id != environment || state.threads.none { it.id == pending.threadId }) {
                    onLaunchAttachmentsFailed(environment, attachments, true)
                    throw IllegalStateException(UNCONFIRMED_LAUNCH)
                }
                store.settleLaunched(environment, pending.threadId)
                if (draft.threadId == pending.threadId || draft.commandId == pending.commandId) {
                    launch = draft.copy(threadId = UUID.randomUUID().toString(), commandId = UUID.randomUUID().toString())
                }
            }
            store.recordLaunch(key, launch.threadId, launch.commandId, firstMessage)
            val id = try {
                inner.launchThread(launch, firstMessage, attachments)
            } catch (e: CancellationException) {
                onLaunchAttachmentsFailed(environment, attachments, false)
                throw e
            } catch (e: UncertainOutcomeException) {
                onLaunchAttachmentsFailed(environment, attachments, false)
                throw e
            } catch (e: Exception) {
                if (!resend) store.dropLaunch(key, launch.commandId)
                onLaunchAttachmentsFailed(environment, attachments, true)
                throw e
            }
            store.settleLaunched(environment, launch.threadId)
            onLaunchAttachmentsSucceeded(attachments)
            return id
        } finally {
            onLaunchActiveChanged(false)
        }
    }

    private companion object {
        const val UNCONFIRMED_LAUNCH = "An earlier start of this draft is not confirmed yet. Reconnect so it can be checked, send the original prompt again, or discard the draft."
    }
}

private class DesktopMutationTrackingClient(
    private val inner: TrefoilClient,
    private val inFlight: AtomicInteger,
) : TrefoilClient by inner {
    override suspend fun sendMessage(text: String) = inFlight.tracked { inner.sendMessage(text) }
    override suspend fun sendMessage(text: String, attachments: List<UploadedAttachment>, freshContext: Boolean) =
        inFlight.tracked { inner.sendMessage(text, attachments, freshContext) }
    override suspend fun sendMessage(text: String, mode: FollowUpMode) = inFlight.tracked { inner.sendMessage(text, mode) }
    override suspend fun sendMessage(text: String, mode: FollowUpMode, attachments: List<UploadedAttachment>, freshContext: Boolean) =
        inFlight.tracked { inner.sendMessage(text, mode, attachments, freshContext) }
    override suspend fun launchThread(draft: ThreadDraft, firstMessage: String) = inFlight.tracked { inner.launchThread(draft, firstMessage) }
    override suspend fun launchThread(draft: ThreadDraft, firstMessage: String, attachments: List<UploadedAttachment>) =
        inFlight.tracked { inner.launchThread(draft, firstMessage, attachments) }
    override suspend fun setRuntimeMode(mode: RuntimeMode) = inFlight.tracked { inner.setRuntimeMode(mode) }
    override suspend fun answer(requestId: String, answers: Map<String, List<String>>, customAnswers: Map<String, String>) =
        inFlight.tracked { inner.answer(requestId, answers, customAnswers) }
    override suspend fun setModel(model: ModelOption) = inFlight.tracked { inner.setModel(model) }
    override suspend fun setModelOption(id: String, value: Any) = inFlight.tracked { inner.setModelOption(id, value) }
    override suspend fun setModelFavorite(key: ModelKey, favorite: Boolean) = inFlight.tracked { inner.setModelFavorite(key, favorite) }
}

private suspend inline fun <T> AtomicInteger.tracked(block: suspend () -> T): T {
    incrementAndGet()
    return try { block() } finally { decrementAndGet() }
}

private data class DesktopInboxSwitchSnapshot(
    val envId: String?,
    val connection: ConnectionStatus,
    val fresh: Boolean,
    val listed: Boolean,
    val working: Boolean,
    val attemptPhase: ConnectionPhase,
    val attemptMessage: String,
    val awaitingSshPrompt: Boolean,
)
