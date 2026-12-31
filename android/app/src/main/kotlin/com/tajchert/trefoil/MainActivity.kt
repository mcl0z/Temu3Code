package com.tajchert.trefoil

import android.Manifest
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.content.Intent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import com.tajchert.trefoil.ui.shell.keyboardShortcutGroups
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tajchert.trefoil.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.activity.enableEdgeToEdge
import com.tajchert.trefoil.ui.adaptive.ProvideWindowFold
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.tajchert.trefoil.ui.diff.ChangesUi
import com.tajchert.trefoil.ui.pr.PullRequestUi
import com.tajchert.trefoil.ui.ComposerAttachmentUi
import com.tajchert.trefoil.ui.ComposerDraftUi
import com.tajchert.trefoil.ui.IncomingShareData
import com.tajchert.trefoil.ui.IncomingShareUi
import com.tajchert.trefoil.ui.MachineEdits
import com.tajchert.trefoil.ui.PendingShareData
import com.tajchert.trefoil.ui.PromptSuggestionUi
import com.tajchert.trefoil.ui.RecentSearchStoreContract
import com.tajchert.trefoil.ui.SideChatUi
import com.tajchert.trefoil.ui.ThreadWorkspaceUi
import com.tajchert.trefoil.ui.TrefoilApp
import com.tajchert.trefoil.ui.TrefoilTheme
import com.tajchert.trefoil.ui.addproject.ProjectAddUi
import com.tajchert.trefoil.ui.settings.SettingsActions
import com.tajchert.trefoil.ui.ConversationExtrasUi
import com.tajchert.trefoil.ui.LocalCommandOutputStream
import com.tajchert.trefoil.ui.LocalConversationExtras
import com.tajchert.trefoil.ui.LocalMcpSettings
import com.tajchert.trefoil.ui.LocalMcpSignIn
import com.tajchert.trefoil.ui.ForkUi
import com.tajchert.trefoil.ui.LocalForkUi
import com.tajchert.trefoil.ui.LocalPastedKeys
import com.tajchert.trefoil.ui.LocalPromptTemplates
import com.tajchert.trefoil.ui.LocalProviderUpdate
import com.tajchert.trefoil.ui.LocalServerUpdate
import com.tajchert.trefoil.ui.LocalThreadIcons
import com.tajchert.trefoil.ui.McpSettingsActions
import com.tajchert.trefoil.ui.McpSettingsSheet
import com.tajchert.trefoil.ui.PromptTemplatesUi
import com.tajchert.trefoil.ui.ProviderUpdateActions
import com.tajchert.trefoil.ui.ProviderUpdateUi
import com.tajchert.trefoil.ui.ServerUpdateActions
import com.tajchert.trefoil.ui.ServerUpdateUi
import com.tajchert.trefoil.ui.ThreadIconStoreUi
import com.tajchert.trefoil.ui.mcpSettingsAccess
import com.tajchert.trefoil.security.RecentSearchStore
import com.tajchert.trefoil.share.offerFrom
import kotlinx.coroutines.flow.StateFlow
import com.tajchert.trefoil.ui.inbox.InboxUi
import com.tajchert.trefoil.ui.inbox.LocalInboxUi
import androidx.compose.runtime.CompositionLocalProvider
import com.tajchert.trefoil.ui.issues.IssuesUi
import com.tajchert.trefoil.notifications.AgentAlertNotifier
import com.tajchert.trefoil.notifications.OpenThreadRequest
import com.tajchert.trefoil.ui.FileDownloadUi
import com.tajchert.trefoil.downloads.CompletedDownload
import com.tajchert.trefoil.downloads.DownloadFileActions
import android.widget.Toast

class MainActivity : ComponentActivity() {
    private var crashLaunchTriggered = false
    private var usageRequest by mutableStateOf<Pair<Long, UsageWidgetTab>?>(null)
    private fun handleUsageIntent(intent: Intent?) {
        parseUsageWidgetIntent(intent)?.let { usageRequest = ((usageRequest?.first ?: 0) + 1) to it }
    }
    private var pairLinkRequest by mutableStateOf<Pair<Long, String>?>(null)
    private fun handlePairLinkIntent(intent: Intent?) {
        val link = parsePairLinkIntent(intent) ?: return
        pairLinkRequest = ((pairLinkRequest?.first ?: 0) + 1) to link
        // The link is a single-use credential: drop it from the activity intent so nothing can replay it.
        setIntent(Intent(Intent.ACTION_MAIN))
    }
    private fun handleOpenThreadIntent(intent: Intent?) {
        if (intent?.action != AgentAlertNotifier.ACTION_OPEN_THREAD) return
        val request = parseOpenThreadIntent(intent) { AgentAlertNotifier.tapToken(this) } ?: return
        // Held by the view model, so a cold start (machines still loading) or a rotation while the machine connects keeps it.
        model.openThreadFromNotification(request)
        // Consumed once: recreation or a later resume must not reopen the thread.
        setIntent(Intent(Intent.ACTION_MAIN))
    }
    /** A text, link or image share from another app (validated in share/IncomingShare.kt); consumed once like the other intents. */
    private fun handleShareIntent(intent: Intent?) {
        if (!model.incomingShares.offerFrom(this, intent)) return
        setIntent(Intent(Intent.ACTION_MAIN))
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUsageIntent(intent)
        handlePairLinkIntent(intent)
        handleOpenThreadIntent(intent)
        handleShareIntent(intent)
    }
    /** The system Keyboard Shortcut Helper (Meta+/) lists the same table the app dispatches from. */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        data += keyboardShortcutGroups()
    }
    private val model: TrefoilViewModel by viewModels()
    private val fileActions by lazy { DownloadFileActions(this) }
    private fun openDownloaded(file: CompletedDownload, install: Boolean = false, share: Boolean = false) {
        try {
            if ((install || file.isApk && !share) && !fileActions.canInstallPackages()) {
                Toast.makeText(this, "Allow installs for Temu3Code, then return and tap Install.", Toast.LENGTH_LONG).show()
                startActivity(fileActions.unknownSourcesIntent())
            } else startActivity(when { share -> fileActions.shareIntent(file); install -> fileActions.installIntent(file); else -> fileActions.openIntent(file) })
        } catch (_: Exception) { Toast.makeText(this, "Could not open this download. Check that the file is still available.", Toast.LENGTH_LONG).show() }
    }
    /** Default-network changes in the foreground (and in the background while keep-alive runs): a better-route or link check, or a pending reconnect once online. */
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { model.onDefaultNetwork(network.networkHandle) }
        override fun onLost(network: Network) { model.onDefaultNetworkLost(network.networkHandle) }
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            model.onDefaultNetworkTransports(network.networkHandle, capabilities.isPlainCellular())
        }
    }
    private var networkCallbackRegistered = false
    private fun registerNetworkCallback() {
        if (networkCallbackRegistered) return
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return
        // Too many callbacks or a missing permission: route checks still run every minute.
        networkCallbackRegistered = try { connectivity.registerDefaultNetworkCallback(networkCallback, Handler(Looper.getMainLooper())); true }
        catch (_: RuntimeException) { false }
    }
    private fun unregisterNetworkCallback() {
        if (!networkCallbackRegistered) return
        try { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(networkCallback) } catch (_: RuntimeException) {}
        networkCallbackRegistered = false
    }
    private val notificationPermission: androidx.activity.result.ActivityResultLauncher<String> = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Denied changes nothing else: the keep-alive service still runs, and Android only hides its notifications.
        permissionRequests.finished()
    }
    /** Every notification permission request goes through here, so one user action never opens two dialogs. */
    private val permissionRequests: SinglePermissionRequest = SinglePermissionRequest {
        externalActivityPending = true
        try {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } catch (e: RuntimeException) {
            externalActivityPending = false
            throw e
        }
    }
    private fun notificationPermissionGranted() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    private fun requestNotificationPermission() {
        if (notificationPermissionGranted()) return
        // A toggle's request counts as the one-time request too.
        uiPrefs.edit().putBoolean(AGENT_NOTIFICATION_PERMISSION_ASKED, true).apply()
        permissionRequests.request()
    }
    private val uiPrefs by lazy { getSharedPreferences("trefoil.ui", MODE_PRIVATE) }
    private val appUpdatePrefs by lazy { getSharedPreferences("trefoil_app_updates", MODE_PRIVATE) }
    private val appUpdateController by lazy {
        val store = object : com.tajchert.trefoil.ui.AppUpdatePrefsStore {
            override fun readSkippedTag(): String? =
                appUpdatePrefs.getString("skipped_release_tag", null)?.takeIf { it.isNotBlank() }

            override fun writeSkippedTag(tag: String?) {
                appUpdatePrefs.edit().apply {
                    if (tag.isNullOrBlank()) remove("skipped_release_tag")
                    else putString("skipped_release_tag", tag)
                }.apply()
            }

            override fun readLastSeenWhatsNewTag(): String? =
                appUpdatePrefs.getString("last_seen_whats_new_tag", null)?.takeIf { it.isNotBlank() }

            override fun writeLastSeenWhatsNewTag(tag: String) {
                appUpdatePrefs.edit().putString("last_seen_whats_new_tag", tag).apply()
            }
        }
        com.tajchert.trefoil.ui.AppUpdateController(
            scope = lifecycleScope,
            baseHttp = AppHttp.client,
            prefs = store,
            platform = com.tajchert.trefoil.ui.AppUpdatePlatform.Android,
        )
    }
    /**
     * Agent notifications are on by default, so on Android 13+ the permission is asked once without a toggle: the first time a
     * machine is connected while the setting is on and the permission is missing. Denial changes nothing else.
     */
    private fun askNotificationPermissionOnce() {
        if (!shouldAskAgentNotificationPermission(Build.VERSION.SDK_INT, connected = true, model.agentNotifications.value, notificationPermissionGranted(), uiPrefs.getBoolean(AGENT_NOTIFICATION_PERMISSION_ASKED, false))) return
        uiPrefs.edit().putBoolean(AGENT_NOTIFICATION_PERMISSION_ASKED, true).apply()
        permissionRequests.request()
    }
    /** The "Keep connected in background" toggle; turning it on asks for the notification permission on Android 13+. */
    fun onKeepConnectedChange(enabled: Boolean) {
        model.setKeepConnected(enabled)
        if (enabled) requestNotificationPermission()
    }
    /** The "Notify about agent activity" toggle; turning it on asks for the notification permission on Android 13+. */
    fun onAgentNotificationsChange(enabled: Boolean) {
        model.setAgentNotifications(enabled)
        if (enabled) requestNotificationPermission()
    }
    private var hostAnimationsPaused by mutableStateOf(false)
    private var activityResumed by mutableStateOf(false)
    private var watchHighRefreshSpec by mutableStateOf(com.tajchert.trefoil.watch.WatchHighRefreshSpec())
    private var externalActivityPending = false
    private var ignoringBatteryOptimizations by mutableStateOf(false)
    private fun queryIgnoringBatteryOptimizations(): Boolean = try {
        getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true
    } catch (_: Exception) {
        false
    }
    private fun openBatteryOptimizationSettings() {
        val intents = listOf(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
        )
        for (intent in intents) {
            try {
                externalActivityPending = true
                startActivity(intent)
                return
            } catch (_: Exception) {
                externalActivityPending = false
                // Fall back to app details if the watch ROM omits battery optimization settings.
            }
        }
    }
    override fun onStart() {
        super.onStart(); model.resume()
        registerNetworkCallback()
    }
    override fun onResume() {
        super.onResume()
        hostAnimationsPaused = false
        activityResumed = true
        externalActivityPending = false
        ignoringBatteryOptimizations = queryIgnoringBatteryOptimizations()
        watchHighRefreshSpec = com.tajchert.trefoil.watch.queryWatchHighRefreshSpec(this)
    }
    override fun onPause() {
        hostAnimationsPaused = true
        activityResumed = false
        super.onPause()
    }
    override fun onStop() {
        model.pause()
        // While keep-alive runs, link checks and reconnect-when-online need network changes in the background too.
        if (!model.keepAliveActive.value || model.noBackgroundMode.value) unregisterNetworkCallback()
        val exitNow = model.shouldExitOnBackground() && !isChangingConfigurations && !isFinishing && !externalActivityPending
        super.onStop()
        if (exitNow) finishAndRemoveTask()
    }
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            com.tajchert.trefoil.ui.platform.clearPlatformImageCaches()
            model.fileDownloads.images.clearCache()
        }
    }
    override fun onDestroy() {
        // Accepted edge case: a destroyed activity (keep-alive still running) drops network changes until the next onStart.
        unregisterNetworkCallback()
        super.onDestroy()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        CrashReportStore.install(applicationContext)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            lifecycleScope.launch(Dispatchers.IO) {
                val pendingCrash = CrashReportStore.peekPendingCrash(applicationContext) ?: return@launch
                withContext(Dispatchers.Main) {
                    if (!crashLaunchTriggered && !isFinishing && !isDestroyed) {
                        crashLaunchTriggered = true
                        if (CrashReportStore.launchCrashActivity(this@MainActivity, pendingCrash)) {
                            finish()
                        } else {
                            crashLaunchTriggered = false
                        }
                    }
                }
            }
        }
        // Synchronize watch mode before onStart()/model.resume() runs so cold-start skips phone-only probes/caches.
        model.setWatchMode(com.tajchert.trefoil.watch.shouldUseWatchUi(this, model.appearance.value.watchUiMode))
        watchHighRefreshSpec = com.tajchert.trefoil.watch.queryWatchHighRefreshSpec(this)
        // Only a fresh launch consumes the widget intent; recreation (rotation) must not reopen Usage.
        if (savedInstanceState == null) { handleUsageIntent(intent); handlePairLinkIntent(intent); handleOpenThreadIntent(intent); handleShareIntent(intent) }
        enableEdgeToEdge()
        lifecycleScope.launch {
            // A forwarded dev server opens in the device browser; the loopback listener lives only while the forward does.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.portForwards.externalUrls.collect { request ->
                    val opened = try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(request.url)).addCategory(Intent.CATEGORY_BROWSABLE)); true }
                    catch (_: Exception) { model.externalOpenFailed(); false }
                    // Only a URL a browser took holds the forward; this runs before onStop, so the hold starts in the foreground.
                    if (opened) model.portForwards.externalOpened(request)
                }
            }
        }
        lifecycleScope.launch {
            // An MCP server's sign-in page opens in the browser; its address is never logged.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.mcpSignIn.pageOpens.collect { page ->
                    // Checked again on delivery: a Cancel or machine switch since the page was queued drops it.
                    val url = model.mcpSignIn.pageToOpen(page) ?: return@collect
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }
                    catch (_: Exception) { model.mcpSignIn.pageOpenFailed() }
                }
            }
        }
        lifecycleScope.launch {
            // The permission dialog needs a started activity; a connection made in the background asks on the next start.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(model.state.map { it.connection == com.tajchert.trefoil.core.model.ConnectionStatus.Connected }.distinctUntilChanged(), model.agentNotifications) { connected, on -> connected && on }
                    .collect { if (it) askNotificationPermissionOnce() }
            }
        }
        lifecycleScope.launch {
            // Keep-alive ending in the background: stop listening for network changes until the next start.
            model.keepAliveActive.collect { active -> if (!active && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) unregisterNetworkCallback() }
        }
        setContent {
            val appearance by model.appearance.collectAsStateWithLifecycle()
            val watchHighRefreshRate by model.watchHighRefreshRate.collectAsStateWithLifecycle()
            val watchHardware = remember { com.tajchert.trefoil.watch.isWatchHardware(this@MainActivity) }
            val roundWatch = remember { com.tajchert.trefoil.watch.isRoundWatchScreen(this@MainActivity) }
            val useWatchUi = com.tajchert.trefoil.watch.shouldUseWatchUi(this@MainActivity, appearance.watchUiMode)
            LaunchedEffect(useWatchUi) { model.setWatchMode(useWatchUi) }
            LaunchedEffect(activityResumed, useWatchUi, watchHighRefreshRate, watchHighRefreshSpec) {
                val mode = when {
                    !activityResumed || !watchHighRefreshSpec.supported -> com.tajchert.trefoil.watch.WatchRefreshMode.SystemDefault
                    !useWatchUi -> com.tajchert.trefoil.watch.WatchRefreshMode.HighRefresh
                    watchHighRefreshRate -> com.tajchert.trefoil.watch.WatchRefreshMode.HighRefresh
                    else -> com.tajchert.trefoil.watch.WatchRefreshMode.StandardSaver
                }
                com.tajchert.trefoil.watch.applyWatchWindowRefreshRate(window, watchHighRefreshSpec, mode)
            }
            if (useWatchUi) {
                WatchActivityRoot(
                    appearance = appearance,
                    watchHardware = watchHardware,
                    roundWatch = roundWatch,
                    maxRefreshRateHz = watchHighRefreshSpec.maxRefreshRateHz,
                    watchHighRefreshRate = watchHighRefreshRate,
                )
            } else {
                StandardActivityRoot(appearance = appearance)
            }
        }
    }

    @Composable
    private fun WatchActivityRoot(
        appearance: com.tajchert.trefoil.ui.settings.ClientAppearanceSettings,
        watchHardware: Boolean,
        roundWatch: Boolean,
        maxRefreshRateHz: Float,
        watchHighRefreshRate: Boolean,
    ) {
        val state by model.state.collectAsStateWithLifecycle()
        val screenViewer by model.screenSessions.state.collectAsStateWithLifecycle()
        val downloads by model.fileDownloads.state.collectAsStateWithLifecycle()
        val environments by model.environments.collectAsStateWithLifecycle()
        val draft by model.draft.collectAsStateWithLifecycle()
        val notice by model.notice.collectAsStateWithLifecycle()
        val sendOutcomes by model.sendOutcomes.collectAsStateWithLifecycle()
        val sendsInFlight by model.sendsInFlight.collectAsStateWithLifecycle()
        val stopPending by model.stopPending.collectAsStateWithLifecycle()
        val queueOperations by model.queueOperationPending.collectAsStateWithLifecycle()
        val working by model.working.collectAsStateWithLifecycle()
        val sshHostKey by model.sshHostKey.collectAsStateWithLifecycle()
        val sshLogin by model.sshLogin.collectAsStateWithLifecycle()
        val connectionAttempt by model.connectionAttempt.collectAsStateWithLifecycle()
        val usage by model.usage.collectAsStateWithLifecycle()
        val refreshing by model.isRefreshing.collectAsStateWithLifecycle()
        val newThreadDrafts by model.newThreadComposerDrafts.collectAsStateWithLifecycle()
        val replyPreviews by model.replyDraftPreviews.collectAsStateWithLifecycle()
        val draftsLoaded by model.composerDraftsLoaded.collectAsStateWithLifecycle()
        val composerDraftUi = remember(newThreadDrafts, replyPreviews, draftsLoaded) {
            ComposerDraftUi(
                newThreadDrafts + replyPreviews, model::composerDraft, model::updateComposerDraft, model::clearComposerDraft,
                model::discardComposerDraft, model::restoreComposerDraft, model::moveComposerDraft, model::updateComposerDraftText, draftsLoaded,
                updateWithEnv = model::updateComposerDraftWithEnv,
            )
        }
        val composerAttachmentsMap by model.composerAttachments.collectAsStateWithLifecycle()
        val attachmentUploading by model.attachmentUploading.collectAsStateWithLifecycle()
        val attachmentUploadProgress by model.attachmentUploadProgress.collectAsStateWithLifecycle()
        val attachmentError by model.attachmentError.collectAsStateWithLifecycle()
        val composerAttachmentUi = remember(composerAttachmentsMap, attachmentUploading, attachmentUploadProgress, attachmentError) {
            ComposerAttachmentUi(
                pendingForKey = { key -> composerAttachmentsMap[key].orEmpty() },
                uploading = attachmentUploading,
                uploadProgress = attachmentUploadProgress,
                error = attachmentError,
                onAddUris = model::addComposerAttachments,
                onRemove = model::removeComposerAttachment,
                onClearError = model::clearAttachmentError,
                onReplace = model::replaceComposerAttachment,
            )
        }
        val dismissedSuggestions by model.dismissedPromptSuggestions.collectAsStateWithLifecycle()
        val promptSuggestionUi = remember(dismissedSuggestions) { PromptSuggestionUi(dismissedSuggestions, model::dismissPromptSuggestion) }
        val threadVisibleState = remember { mutableStateOf(false) }
        ActiveThreadReadTracker(
            state = state,
            threadVisibleState = threadVisibleState,
            onMarkRead = model::markThreadRead,
        )
        val canDownload = state.connection == com.tajchert.trefoil.core.model.ConnectionStatus.Connected && (state.canRead || state.canWrite)
        val onDownloadFile = remember(model) {
            { environmentId: String, threadId: String, reference: com.tajchert.trefoil.core.model.RemoteFileReference ->
                model.fileDownloads.download(reference, environmentId, threadId)
            }
        }
        val onCancelDownload = remember(model) {
            { environmentId: String, threadId: String, reference: com.tajchert.trefoil.core.model.RemoteFileReference ->
                model.fileDownloads.cancel(reference, environmentId, threadId)
            }
        }
        val onOpenDownload = remember(this) { { file: CompletedDownload -> openDownloaded(file) } }
        val onShareDownload = remember(this) { { file: CompletedDownload -> openDownloaded(file, share = true) } }
        val onInstallDownload = remember(this) { { file: CompletedDownload -> openDownloaded(file, install = true) } }
        val fileDownloadUiObj = remember(state.environment?.id, state.selectedThreadId, canDownload, downloads, model) {
            FileDownloadUi(
                state.environment?.id,
                state.selectedThreadId,
                canDownload,
                downloads,
                onDownloadFile,
                onCancelDownload,
                onOpenDownload,
                onShareDownload,
                onInstallDownload,
                imageLoader = model.fileDownloads.images,
                htmlLoader = model.fileDownloads.htmlRenders,
                previewHostText = model.fileDownloads::previewHostText,
            )
        }
        val mergedState = remember(state, notice, working) {
            val effectiveError = notice ?: state.error
            val effectiveBusy = working || state.busy
            if (effectiveError == state.error && effectiveBusy == state.busy) state
            else state.copy(error = effectiveError, busy = effectiveBusy)
        }
        val onThreadShown = remember(model, threadVisibleState) {
            { shown: Boolean ->
                threadVisibleState.value = shown
                model.setThreadShown(shown)
            }
        }
        val onSwitchToStandardUi = remember(model) {
            {
                model.updateAppearance(
                    model.appearance.value.copy(watchUiMode = com.tajchert.trefoil.ui.settings.WatchUiMode.Standard),
                )
            }
        }
        val onSetThemeMode = remember(model) {
            { mode: com.tajchert.trefoil.ui.settings.AppThemeMode ->
                model.updateAppearance(model.appearance.value.copy(themeMode = mode))
            }
        }
        val watchAppearance = remember(appearance) {
            appearance.copy(
                fontScale = (appearance.fontScale * 0.84f).coerceIn(0.68f, 1.25f),
                uiZoom = 1.0f,
            )
        }
        val openedThread by model.openedThread.collectAsStateWithLifecycle()
        val limitOrder by model.limitOrder.collectAsStateWithLifecycle()
        val keepConnected by model.keepConnected.collectAsStateWithLifecycle()
        val keepAliveActive by model.keepAliveActive.collectAsStateWithLifecycle()
        val noBackgroundMode by model.noBackgroundMode.collectAsStateWithLifecycle()
        val agentNotifications by model.agentNotifications.collectAsStateWithLifecycle()
        ProvideWatchLocals(
            model = model,
            roundWatch = roundWatch,
            watchHardware = watchHardware,
            maxRefreshRateHz = maxRefreshRateHz,
            hostAnimationsPaused = hostAnimationsPaused,
        ) {
            com.tajchert.trefoil.ui.TrefoilTheme(
                darkTheme = if (watchHardware) true else androidx.compose.foundation.isSystemInDarkTheme(),
                appearance = watchAppearance,
                allowCustomBackdrop = false,
                minFontScale = 0.68f,
            ) {
                androidx.compose.material3.Surface(
                    modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                    color = com.tajchert.trefoil.ui.Tf.colors.bg,
                    contentColor = com.tajchert.trefoil.ui.Tf.colors.text,
                ) {
                    com.tajchert.trefoil.ui.watch.WatchApp(
                        state = mergedState,
                        savedEnvironments = environments,
                        isRefreshing = refreshing,
                        onRefresh = model::refresh,
                        onPair = model::pair,
                        onConnect = model::selectMachine,
                        onSelectThread = model::selectThread,
                        onSend = model::send,
                        onStop = model::stopThread,
                        onRespond = model::respond,
                        onLoadActivity = model::loadActivity,
                        fileDownloadUi = fileDownloadUiObj,
                        history = mergedState.threadHistory,
                        onLoadEarlierHistory = model::loadEarlierHistory,
                        onStartDraft = model::startDraft,
                        draft = draft,
                        onClearDraft = model::cancelDraft,
                        onSetRuntimeMode = model::setRuntimeMode,
                        onSetModel = model::setModel,
                        onSetModelOption = model::setModelOption,
                        onSetModelFavorite = model::setModelFavorite,
                        onThreadAction = model::threadAction,
                        onThreadShown = onThreadShown,
                        onSwitchToStandardUi = onSwitchToStandardUi,
                        onSetThemeMode = onSetThemeMode,
                        rawAppearance = appearance,
                        onUpdateAppearance = model::updateAppearance,
                        onSshConnect = model::connectSsh,
                        sshHostKey = sshHostKey,
                        onTrustSsh = model::trustSsh,
                        onCancelSsh = model::cancelSsh,
                        sshLogin = sshLogin,
                        connectionAttempt = connectionAttempt,
                        sendFailed = model.sendFailed,
                        composerDrafts = composerDraftUi,
                        composerAttachments = composerAttachmentUi,
                        submitMessage = model::submitMessage,
                        sendOutcomes = sendOutcomes,
                        sendsInFlight = sendsInFlight,
                        onConsumeSendOutcome = model::consumeSendOutcome,
                        stopPendingKeys = stopPending,
                        queueOperationKeys = queueOperations,
                        onCancelQueued = model::cancelQueued,
                        onSteerQueued = model::steerQueued,
                        onReorderQueued = model::reorderQueued,
                        onResumeQueue = model::resumeQueue,
                        onLoadOlderThreads = model::loadOlderSettledThreads,
                        limitOrder = limitOrder,
                        onLimitOrderChange = model::setLimitOrder,
                        promptSuggestions = promptSuggestionUi,
                        screenViewer = screenViewer,
                        onRefreshScreens = model.screenSessions::refresh,
                        onOpenScreen = model.screenSessions::open,
                        onCloseScreen = model.screenSessions::close,
                        isScreenAccessCurrent = model.screenSessions::isCurrent,
                        usage = usage,
                        onOpenUsage = model.usageController::open,
                        onRefreshUsage = model.usageController::refresh,
                        onStopSubagent = model::stopSubagent,
                        openedThread = openedThread,
                        onOpenedThreadShown = model::consumeOpenedThread,
                        onSendWithAttachments = model::sendWithAttachments,
                        keepConnected = keepConnected,
                        keepAliveActive = keepAliveActive,
                        onKeepConnectedChange = ::onKeepConnectedChange,
                        noBackgroundMode = noBackgroundMode,
                        onNoBackgroundModeChange = model::setNoBackgroundMode,
                        watchHighRefreshRate = watchHighRefreshRate,
                        onWatchHighRefreshRateChange = model::setWatchHighRefreshRate,
                        agentNotifications = agentNotifications,
                        onAgentNotificationsChange = ::onAgentNotificationsChange,
                        ignoringBatteryOptimizations = ignoringBatteryOptimizations,
                        onOpenBatteryOptimizationSettings = ::openBatteryOptimizationSettings,
                    )
                }
            }
        }
    }

    @Composable
    private fun StandardActivityRoot(
        appearance: com.tajchert.trefoil.ui.settings.ClientAppearanceSettings,
    ) {
        LaunchedEffect(appUpdateController) {
            appUpdateController.checkOnLaunch()
        }
        val state by model.uiState.collectAsStateWithLifecycle()
        val screenViewer by model.screenSessions.state.collectAsStateWithLifecycle()
        val downloads by model.fileDownloads.state.collectAsStateWithLifecycle()
        val environments by model.environments.collectAsStateWithLifecycle()
        val draft by model.draft.collectAsStateWithLifecycle()
        val sendOutcomes by model.sendOutcomes.collectAsStateWithLifecycle()
        val sendsInFlight by model.sendsInFlight.collectAsStateWithLifecycle()
        val stopPending by model.stopPending.collectAsStateWithLifecycle()
        val queueOperations by model.queueOperationPending.collectAsStateWithLifecycle()
        val resumePending by model.resumePending.collectAsStateWithLifecycle()
        val pastedKeysState by model.pastedKeys.state.collectAsStateWithLifecycle()
        val pastedKeysEnvId = state.environment?.id
        val pastedKeysThreadId = state.selectedThreadId
        val hasPastedKeysTarget = pastedKeysEnvId != null && pastedKeysThreadId != null
        val pastedKeysBlocked = pastedKeysBlockedReason(state)
        val pastedKeysOffer = if (hasPastedKeysTarget) {
            pastedKeysState.offers[pastedKeysEnvId]?.get(pastedKeysThreadId)
        } else null
        // Only pin Target when an offer is actually open so switching between idle threads keeps PastedKeysUi stable.
        val pastedKeysBoundTarget = if (pastedKeysOffer != null && pastedKeysEnvId != null && pastedKeysThreadId != null) {
            com.tajchert.trefoil.core.model.ThreadTarget(pastedKeysEnvId, pastedKeysThreadId)
        } else null
        val latestPastedKeysEnvId by rememberUpdatedState(pastedKeysEnvId)
        val latestPastedKeysThreadId by rememberUpdatedState(pastedKeysThreadId)
        val pastedKeys = remember(
            pastedKeysBlocked,
            pastedKeysOffer,
            pastedKeysBoundTarget,
            hasPastedKeysTarget,
            model.pastedKeys,
        ) {
            if (!hasPastedKeysTarget) {
                com.tajchert.trefoil.ui.PastedKeysUi(blockedReason = pastedKeysBlocked)
            } else if (pastedKeysBoundTarget != null) {
                val envId = pastedKeysBoundTarget.environmentId
                val tid = pastedKeysBoundTarget.threadId
                com.tajchert.trefoil.ui.PastedKeysUi(
                    canStore = pastedKeysBlocked == null,
                    blockedReason = pastedKeysBlocked,
                    offer = pastedKeysOffer,
                    target = pastedKeysBoundTarget,
                    onOffer = { model.pastedKeys.offer(envId, tid, it) },
                    onSave = { model.pastedKeys.save(envId, tid) },
                    onTake = { model.pastedKeys.take(envId, tid, it) },
                )
            } else {
                com.tajchert.trefoil.ui.PastedKeysUi(
                    canStore = pastedKeysBlocked == null,
                    blockedReason = pastedKeysBlocked,
                    offer = null,
                    target = null,
                    onOffer = { offer ->
                        val envId = latestPastedKeysEnvId ?: return@PastedKeysUi
                        val tid = latestPastedKeysThreadId ?: return@PastedKeysUi
                        model.pastedKeys.offer(envId, tid, offer)
                    },
                    onSave = {
                        val envId = latestPastedKeysEnvId ?: return@PastedKeysUi
                        val tid = latestPastedKeysThreadId ?: return@PastedKeysUi
                        model.pastedKeys.save(envId, tid)
                    },
                    onTake = { offer ->
                        val envId = latestPastedKeysEnvId ?: return@PastedKeysUi false
                        val tid = latestPastedKeysThreadId ?: return@PastedKeysUi false
                        model.pastedKeys.take(envId, tid, offer)
                    },
                )
            }
        }
        val onResumeThread = remember(model) {
            { target: com.tajchert.trefoil.core.model.ThreadTarget, runId: String ->
                lifecycleScope.launch { model.resumeThread(target, runId) }
                Unit
            }
        }
        val forkState by model.forkState.collectAsStateWithLifecycle()
        val onForkFromPoint = remember(model) {
            { source: com.tajchert.trefoil.core.model.ThreadTarget, point: com.tajchert.trefoil.core.model.ThreadForkPoint ->
                lifecycleScope.launch { model.forkThread(source, point) }
                Unit
            }
        }
        val sshHostKey by model.sshHostKey.collectAsStateWithLifecycle()
        val sshLogin by model.sshLogin.collectAsStateWithLifecycle()
        val connectionAttempt by model.connectionAttempt.collectAsStateWithLifecycle()
        val machineProbes by model.machineProbes.collectAsStateWithLifecycle()
        val authRejected by model.authRejected.collectAsStateWithLifecycle()
        val usage by model.usage.collectAsStateWithLifecycle()
        val issueList by model.issues.collectAsStateWithLifecycle()
        val issueDetail by model.issueDetail.collectAsStateWithLifecycle()
        val issueLinkPending by model.issueLinkPending.collectAsStateWithLifecycle()
        val issueStart by model.issueStart.collectAsStateWithLifecycle()
        val issueLinkNotice by model.issueLinkNotice.collectAsStateWithLifecycle()
        val incomingPending by model.incomingShares.pending.collectAsStateWithLifecycle()
        val incomingShareUi = remember(incomingPending, model) {
            IncomingShareUi(
                pending = incomingPending?.let { pending ->
                    PendingShareData(
                        token = pending.token,
                        share = IncomingShareData(
                            text = pending.share.text,
                            imageUris = pending.share.images.map { it.toString() },
                            skipped = pending.share.skipped,
                            truncated = pending.share.truncated,
                        ),
                    )
                },
                onConsume = model.incomingShares::consume,
            )
        }
        val recentSearchStore = remember(applicationContext) {
            val backing = RecentSearchStore.get(applicationContext)
            object : RecentSearchStoreContract {
                override val searches: StateFlow<Map<String, List<String>>> get() = backing.searches
                override fun load() { backing.load() }
                override fun remember(environmentId: String, query: String) { backing.remember(environmentId, query) }
                override fun clear(environmentId: String) { backing.clear(environmentId) }
            }
        }
        val swipeActions by model.swipeActions.collectAsStateWithLifecycle()
        val threadWriteReport by model.threadWriteReport.collectAsStateWithLifecycle()
        val addProject by model.addProject.state.collectAsStateWithLifecycle()
        val projectAddUi = remember(addProject, model) { ProjectAddUi(addProject, model.addProject) }
        val machineEdits = remember(model) { MachineEdits(model::renameEnvironment, model::setEnvironmentPinned) }
        val mcpSettingsState by model.mcpSettings.state.collectAsStateWithLifecycle()
        val mcpSettingsActions = remember(model) {
            McpSettingsActions(
                onRefresh = model.mcpSettings::refresh,
                onServer = model.mcpSettings::setServer,
                onAgentServer = model.mcpSettings::setAgentServer,
                onClose = model.mcpSettings::close,
                onEagerServer = model.mcpSettings::setServerEager,
            )
        }
        val issuesUi = remember(issueList, issueDetail, issueLinkPending, issueStart, issueLinkNotice) {
            IssuesUi(issueList, issueDetail, model.issuesController::open, model.issuesController::setQuery, model.issuesController::refresh,
                model.issuesController::loadMore, model.issuesController::retry, model.issueDetailController::open,
                model.issueDetailController::refresh, model.issueDetailController::retry, model.issueDetailController::loadOlderComments,
                model::openIssueThread, model.issuesController::resolveLink, model::linkIssue, model::unlinkIssue, issueLinkPending,
                issueStart, model::startThreadFromIssue, model::replaceIssueStartDraft, model::keepIssueStartDraft, model::cancelIssueStart,
                issueLinkNotice, model::retryIssueLink, model::dismissIssueLinkNotice, onRetryTracker = model.issuesController::retryTracker)
        }
        val keepConnected by model.keepConnected.collectAsStateWithLifecycle()
        val noBackgroundMode by model.noBackgroundMode.collectAsStateWithLifecycle()
        val hideTestFiles by model.hideTestFiles.collectAsStateWithLifecycle()
        val changesUi = remember(hideTestFiles) { ChangesUi(model::loadTurnDiff, hideTestFiles, model::setHideTestFiles, model.changesScrollMemory) }
        val pullRequestUi = remember {
            PullRequestUi(
                model::prPanel, model::refreshPullRequest, model::loadPullRequestDiff, model::runPullRequestAction, model::commentOnPullRequest,
                model.pullRequestBusy, model.pullRequestErrors, model::dismissPullRequestError,
                loadFilesViewed = model::loadPullRequestFilesViewed, setFileViewed = model::setPullRequestFileViewed,
                hideViewed = model.hideViewedFiles, onHideViewedChange = model::setHideViewedFiles,
                loadArtifacts = model::loadPullRequestArtifacts, loadHtmlArtifact = model::loadPullRequestHtmlArtifact,
                commentDrafts = model.pullRequestCommentDrafts,
            )
        }
        val agentNotifications by model.agentNotifications.collectAsStateWithLifecycle()
        val agentNotificationsOnlyWhenNeeded by model.agentNotificationsOnlyWhenNeeded.collectAsStateWithLifecycle()
        val limitOrder by model.limitOrder.collectAsStateWithLifecycle()
        val openedThread by model.openedThread.collectAsStateWithLifecycle()
        val portBrowser by model.portForwards.browser.collectAsStateWithLifecycle()
        val stoppedForwards by model.portForwards.stoppedNotices.collectAsStateWithLifecycle()
        val refreshing by model.isRefreshing.collectAsStateWithLifecycle()
        // New-thread records and first-line reply previews change only on visible edits, not on every reply keystroke.
        val newThreadDrafts by model.newThreadComposerDrafts.collectAsStateWithLifecycle()
        val replyPreviews by model.replyDraftPreviews.collectAsStateWithLifecycle()
        val draftsLoaded by model.composerDraftsLoaded.collectAsStateWithLifecycle()
        val composerDraftUi = remember(newThreadDrafts, replyPreviews, draftsLoaded) {
            ComposerDraftUi(newThreadDrafts + replyPreviews, model::composerDraft, model::updateComposerDraft, model::clearComposerDraft,
                model::discardComposerDraft, model::restoreComposerDraft, model::moveComposerDraft, model::updateComposerDraftText, draftsLoaded,
                updateWithEnv = model::updateComposerDraftWithEnv)
        }
        val composerAttachmentsMap by model.composerAttachments.collectAsStateWithLifecycle()
        val attachmentUploading by model.attachmentUploading.collectAsStateWithLifecycle()
        val attachmentUploadProgress by model.attachmentUploadProgress.collectAsStateWithLifecycle()
        val attachmentError by model.attachmentError.collectAsStateWithLifecycle()
        val composerAttachmentUi = remember(composerAttachmentsMap, attachmentUploading, attachmentUploadProgress, attachmentError) {
            ComposerAttachmentUi(
                pendingForKey = { key -> composerAttachmentsMap[key].orEmpty() },
                uploading = attachmentUploading,
                uploadProgress = attachmentUploadProgress,
                error = attachmentError,
                onAddUris = model::addComposerAttachments,
                onRemove = model::removeComposerAttachment,
                onClearError = model::clearAttachmentError,
                onReplace = model::replaceComposerAttachment,
            )
        }
        val dismissedSuggestions by model.dismissedPromptSuggestions.collectAsStateWithLifecycle()
        val sideChatState by model.sideChat.collectAsStateWithLifecycle()
        val sideChatUi = remember(sideChatState) { SideChatUi(sideChatState.inFlight, sideChatState.result, model::startSideChat, model::consumeSideChatResult, model::deleteSideChat) }
        val handoffState by model.handoff.state.collectAsStateWithLifecycle()
        val adoption = remember(
            handoffState,
            state.environment?.id,
            state.selectedThreadId,
            state.selectedThreadHandoff,
            state.threads,
        ) {
            threadAdoption(handoffState, state)
        }
        val environmentIdentities = remember(environments) { environments.associate { it.id to it.name } }
        val handoffUi = remember(handoffState, environmentIdentities, state.threadHandoffSupported, state.canWriteThreads, state.connection, state.shellLive, adoption) {
            handoffUi(
                state = handoffState,
                environments = environments,
                client = state,
                controller = model.handoff,
                openThere = model::openHandoffThread,
                machineNames = environmentIdentities,
                adoption = adoption,
            )
        }
        val workspaceMissing by model.workspaceRecovery.state.collectAsStateWithLifecycle()
        val workspaceMoves by model.workspaceMoves.state.collectAsStateWithLifecycle()
        val canMoveWorkspace = remember(
            workspaceMoves,
            state.threadWorkspaceMovesSupported,
            state.connection,
            state.canWriteThreads,
            state.shellLive,
            state.environment?.id,
            state.selectedThreadId,
            state.selectedThreadHandoff,
            state.threads,
        ) {
            workspaceMoves.allows(state)
        }
        val workspaceUi = remember(workspaceMissing, workspaceMoves, canMoveWorkspace) {
            ThreadWorkspaceUi(workspaceMissing, canMoveWorkspace, workspaceMoves.sheet, workspaceMoves.busy, model.workspaceRecovery::checkAgain,
                model.workspaceMoves::openSheet, model.workspaceMoves::move, model.workspaceMoves::closeSheet)
        }
        val promptSuggestionUi = remember(dismissedSuggestions) { PromptSuggestionUi(dismissedSuggestions, model::dismissPromptSuggestion) }
        val threadVisibleState = remember { mutableStateOf(false) }
        ActiveThreadReadTracker(
            state = state,
            threadVisibleState = threadVisibleState,
            onMarkRead = model::markThreadRead,
        )
        val providerActionBusy by model.providerActionBusy.collectAsStateWithLifecycle()
        val settingsNotice by model.settingsNotice.collectAsStateWithLifecycle()
        val peerLinksState by model.peerLinks.state.collectAsStateWithLifecycle()
        val appVersionLabel = remember {
            val name = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
            if (!name.isNullOrBlank()) "v$name" else ""
        }
        val settingsActions = remember(keepConnected, noBackgroundMode, agentNotifications, hideTestFiles, providerActionBusy, settingsNotice, peerLinksState, environments, appVersionLabel) {
            SettingsActions(
                onUpdateAppearance = model::updateAppearance,
                onResetAppearance = model::resetAppearance,
                keepConnected = keepConnected,
                onKeepConnectedChange = ::onKeepConnectedChange,
                noBackgroundMode = noBackgroundMode,
                onNoBackgroundModeChange = model::setNoBackgroundMode,
                agentNotifications = agentNotifications,
                onAgentNotificationsChange = ::onAgentNotificationsChange,
                hideTestFiles = hideTestFiles,
                onHideTestFilesChange = model::setHideTestFiles,
                isDesktop = false,
                onRefreshProviders = model::refreshProviders,
                onUpdateProvider = model::updateProvider,
                onUpdateAllProviders = model::updateAllProviders,
                onUpdateProviderInstance = model::updateProviderInstance,
                onToggleModelFavorite = model::setModelFavorite,
                onToggleModelHidden = model::setModelHidden,
                onUpdateServerSettings = model::updateServerSettings,
                onSetDefaultRuntimeMode = model::setDefaultRuntimeMode,
                onRunStorageCleanup = model::runStorageCleanup,
                serverToolRunner = model::serverToolRunner,
                onLoadDiagnostics = model::loadDiagnostics,
                onListTextGeneratorModels = model::listTextGeneratorModels,
                onRuntimeModeLimits = model::providerRuntimeModeLimits,
                onLoadTraceDiagnostics = model::loadTraceDiagnostics,
                onReadDatabaseSpace = model::readDatabaseSpace,
                onReclaimDatabaseSpace = model::reclaimDatabaseSpace,
                onReadCleanupSummary = model::readCleanupSummary,
                onRefreshUsageRates = model::refreshUsageRates,
                onLoadArchivedThreads = model::loadArchivedThreads,
                onUnarchiveThread = { target -> model.threadAction(target, com.tajchert.trefoil.core.model.ThreadAction.Unarchive, null) },
                onDeleteArchivedThread = { target -> model.threadAction(target, com.tajchert.trefoil.core.model.ThreadAction.Delete, null) },
                peerLinksState = peerLinksState,
                savedEnvironments = environments,
                onRefreshPeerLinks = model.peerLinks::refresh,
                onLinkSavedMachine = model.peerLinks::linkSavedMachine,
                onLinkManualPeer = model.peerLinks::linkManual,
                onUnlinkPeer = model.peerLinks::unlink,
                onClearPeerLinksBanner = model.peerLinks::clearBanner,
                providerActionBusy = providerActionBusy,
                settingsNotice = settingsNotice,
                appVersionLabel = appVersionLabel,
            )
        }
        val canDownload = state.connection == com.tajchert.trefoil.core.model.ConnectionStatus.Connected && (state.canRead || state.canWrite)
        val onDownloadFile = remember(model) {
            { environmentId: String, threadId: String, reference: com.tajchert.trefoil.core.model.RemoteFileReference ->
                model.fileDownloads.download(reference, environmentId, threadId)
            }
        }
        val onCancelDownload = remember(model) {
            { environmentId: String, threadId: String, reference: com.tajchert.trefoil.core.model.RemoteFileReference ->
                model.fileDownloads.cancel(reference, environmentId, threadId)
            }
        }
        val onOpenDownload = remember(this) { { file: CompletedDownload -> openDownloaded(file) } }
        val onShareDownload = remember(this) { { file: CompletedDownload -> openDownloaded(file, share = true) } }
        val onInstallDownload = remember(this) { { file: CompletedDownload -> openDownloaded(file, install = true) } }
        val fileDownloadUiObj = remember(state.environment?.id, state.selectedThreadId, canDownload, downloads, model) {
            FileDownloadUi(
                state.environment?.id,
                state.selectedThreadId,
                canDownload,
                downloads,
                onDownloadFile,
                onCancelDownload,
                onOpenDownload,
                onShareDownload,
                onInstallDownload,
                imageLoader = model.fileDownloads.images,
                htmlLoader = model.fileDownloads.htmlRenders,
                previewHostText = model.fileDownloads::previewHostText,
            )
        }
        val onThreadShown = remember(model, threadVisibleState) {
            { shown: Boolean ->
                threadVisibleState.value = shown
                model.setThreadShown(shown)
            }
        }
        val onSshKeyPickerActive = remember(model) {
            { active: Boolean ->
                model.sshFilePickerActive = active
                externalActivityPending = active
            }
        }
        ProvideWindowFold {
            ProvideStandardLocals(
                model = model,
                appUpdateController = appUpdateController,
                environmentId = state.environment?.id,
                connection = state.connection,
                canManageProviders = state.canManageProviders,
                hostAnimationsPaused = hostAnimationsPaused,
            ) {
                CompositionLocalProvider(
                    LocalPastedKeys provides pastedKeys,
                    LocalForkUi provides remember(forkState, onForkFromPoint) { ForkUi(forkState, onForkFromPoint) },
                ) {
                TrefoilApp(
                    onThreadShown = onThreadShown,
                    onHtmlPreviewTheme = model::setHtmlPreviewTheme,
                    usageOpenRequest = usageRequest,
                    pairLinkRequest = pairLinkRequest,
                    incomingShare = incomingShareUi,
                    onAttachSharedImages = model::addSharedImages,
                    authRejected = authRejected,
                    openedThread = openedThread,
                    onOpenedThreadShown = model::consumeOpenedThread,
                    usage = usage,
                    issues = issuesUi,
                    onOpenUsage = model.usageController::open,
                    onUsageRange = model.usageController::selectRange,
                    onRefreshUsage = model.usageController::refresh,
                    onRetryUsage = model.usageController::retry,
                    onAnswerUsageAccess = model.usageController::answerAccess,
                    state = state,
                    savedEnvironments = environments,
                    onPair = model::pair,
                    onConnect = model::selectMachine,
                    onSelectThread = model::selectThread,
                    onSelectThreadFast = model::selectThreadFast,
                    onSend = model::send,
                    onSubmitMessage = model::submitMessage,
                    onConsumeSendOutcome = model::consumeSendOutcome,
                    stopPendingKeys = stopPending,
                    queueOperationKeys = queueOperations,
                    resumeOperationKeys = resumePending,
                    onResumeThread = onResumeThread,
                    onForkFromPoint = onForkFromPoint,
                    sendOutcomes = sendOutcomes,
                    sendsInFlight = sendsInFlight,
                    onStop = model::stopThread,
                    onCancelQueued = model::cancelQueued,
                    onSteerQueued = model::steerQueued,
                    onReorderQueued = model::reorderQueued,
                    onResumeQueue = model::resumeQueue,
                    onStopSubagent = model::stopSubagent,
                    onOpenInspector = model::openInspector,
                    onCloseInspector = model::closeInspector,
                    onThreadAction = model::threadAction,
                    onLoadOlderThreads = model::loadOlderSettledThreads,
                    isRefreshing = refreshing,
                    onRefresh = model::refresh,
                    composerDrafts = composerDraftUi,
                    composerAttachments = composerAttachmentUi,
                    onSendWithAttachments = model::sendWithAttachments,
                    promptSuggestions = promptSuggestionUi,
                    sideChat = sideChatUi,
                    handoff = handoffUi,
                    workspace = workspaceUi,
                    projectAdd = projectAddUi,
                    onUndoSettlement = model::undoSettlement,
                    onLoadActivity = model::loadActivity,
                    history = state.threadHistory,
                    onLoadEarlierHistory = model::loadEarlierHistory,
                    screenViewer = screenViewer,
                    onRefreshScreens = model.screenSessions::refresh,
                    onOpenScreen = model.screenSessions::open,
                    onCloseScreen = model.screenSessions::close,
                    isScreenAccessCurrent = model.screenSessions::isCurrent,
                    fileDownloadUi = fileDownloadUiObj,
                    workspaceFiles = model.workspaceFiles,
                    pullRequestList = model.pullRequestList,
                    portBrowser = portBrowser,
                    onOpenPortInApp = model.portForwards::openInApp,
                    onOpenPortExternal = model.portForwards::openExternal,
                    onStopPortForward = model.portForwards::stop,
                    onForwardPort = model.portForwards::forwardManual,
                    onClosePortBrowser = model.portForwards::closeBrowser,
                    stoppedForwards = stoppedForwards,
                    onDismissStoppedForwards = model::dismissStoppedForwards,
                    onRespond = model::respond,
                    draft = draft,
                    sendFailed = model.sendFailed,
                    onStartDraft = model::startDraft,
                    onCancelDraft = model::cancelDraft,
                    onSetRuntimeMode = model::setRuntimeMode,
                    onSetModel = model::setModel,
                    onSetModelOption = model::setModelOption,
                    onSetModelFavorite = model::setModelFavorite,
                    onReconnect = model::reconnect,
                    onDisconnect = model::disconnect,
                    onForget = model::forget,
                    machineEdits = machineEdits,
                    onSshConnect = model::connectSsh,
                    sshHostKey = sshHostKey,
                    onTrustSsh = model::trustSsh,
                    onCancelSsh = model::cancelSsh,
                    sshLogin = sshLogin,
                    connectionAttempt = connectionAttempt,
                    onSshKeyPickerActive = onSshKeyPickerActive,
                    machineProbes = machineProbes,
                    onAllowLocalNetworkHttp = model::allowLocalNetworkHttp,
                    keepConnected = keepConnected,
                    onKeepConnectedChange = ::onKeepConnectedChange,
                    agentNotifications = agentNotifications,
                    onAgentNotificationsChange = ::onAgentNotificationsChange,
                    agentNotificationsOnlyWhenNeeded = agentNotificationsOnlyWhenNeeded,
                    onAgentNotificationsOnlyWhenNeededChange = model::setAgentNotificationsOnlyWhenNeeded,
                    limitOrder = limitOrder,
                    onLimitOrderChange = model::setLimitOrder,
                    swipeActions = swipeActions,
                    onSwipeActionsChange = model::setSwipeActions,
                    onThreadWrites = model::writeThreads,
                    threadWriteReport = threadWriteReport,
                    onDismissThreadWriteReport = model::dismissThreadWriteReport,
                    onUpdateThreadGroup = model::updateThreadGroup,
                    changes = changesUi,
                    pullRequests = pullRequestUi,
                    appearance = appearance,
                    settingsActions = settingsActions,
                    recentSearchStore = recentSearchStore,
                )
                if (mcpSettingsState.environmentId != null) {
                    TrefoilTheme(appearance = appearance) {
                        McpSettingsSheet(
                            view = mcpSettingsState,
                            machine = state.environment?.name.orEmpty(),
                            access = mcpSettingsAccess(state),
                            actions = mcpSettingsActions,
                        )
                    }
                }
                }
            }
        }
    }
}

private const val MAX_PAIR_LINK_LENGTH = 4096

/** `SharedPreferences("trefoil.ui")` key: the one-time agent-notification permission request was made. */
internal const val AGENT_NOTIFICATION_PERMISSION_ASKED = "agentNotificationPermissionAsked"

/**
 * At most one permission dialog at a time: a request while one is in flight (the toggle's and the automatic first-connect request
 * of the same action) is dropped. [finished] runs when the dialog's result arrives.
 */
internal class SinglePermissionRequest(private val launch: () -> Unit) {
    private var inFlight = false
    /** Launches the dialog unless one is showing; true when it launched. */
    fun request(): Boolean {
        if (inFlight) return false
        inFlight = true
        try { launch() } catch (e: RuntimeException) { inFlight = false; throw e }
        return true
    }
    fun finished() { inFlight = false }
}

/** Ask for `POST_NOTIFICATIONS` without a toggle: Android 13+, connected, setting on, not granted, and never asked before. */
internal fun shouldAskAgentNotificationPermission(sdk: Int, connected: Boolean, settingOn: Boolean, granted: Boolean, asked: Boolean): Boolean =
    sdk >= Build.VERSION_CODES.TIRAMISU && connected && settingOn && !granted && !asked

/**
 * The `t3code://pair…` link of a browser/app VIEW intent, or null. Untrusted: only the data string is read, and it is
 * returned unparsed so the dialog applies the same validation as a pasted link. A link re-delivered from recents is ignored.
 */
internal fun parsePairLinkIntent(intent: Intent?): String? {
    if (intent?.action != Intent.ACTION_VIEW || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val data = intent.data ?: return null
    if (!data.scheme.equals("t3code", ignoreCase = true) || data.host != "pair") return null
    return data.toString().takeIf { it.length <= MAX_PAIR_LINK_LENGTH }
}

private const val MAX_OPEN_THREAD_ID_LENGTH = 512

/**
 * The thread a tap on an agent notification asks to open, or null. MainActivity is exported, so any app can send this action: only
 * an intent carrying [tapToken] (the installation's secret, see [AgentAlertNotifier.tapToken], which only this app's own
 * notification PendingIntents hold) is accepted. Even then the ids are only used to look up a saved machine and one of its listed
 * threads, never to reach a thread by id alone.
 */
internal fun parseOpenThreadIntent(intent: Intent?, tapToken: String): OpenThreadRequest? =
    parseOpenThreadIntent(intent) { tapToken }

internal inline fun parseOpenThreadIntent(intent: Intent?, tapToken: () -> String): OpenThreadRequest? {
    if (intent?.action != AgentAlertNotifier.ACTION_OPEN_THREAD || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val presented = intent.getStringExtra(AgentAlertNotifier.EXTRA_TAP_TOKEN) ?: return null
    val expectedToken = tapToken()
    if (expectedToken.isEmpty() || !java.security.MessageDigest.isEqual(presented.toByteArray(), expectedToken.toByteArray())) return null
    val environmentId = intent.getStringExtra(AgentAlertNotifier.EXTRA_ENVIRONMENT_ID)?.takeIf { it.isNotBlank() && it.length <= MAX_OPEN_THREAD_ID_LENGTH } ?: return null
    val threadId = intent.getStringExtra(AgentAlertNotifier.EXTRA_THREAD_ID)?.takeIf { it.isNotBlank() && it.length <= MAX_OPEN_THREAD_ID_LENGTH } ?: return null
    return OpenThreadRequest(environmentId, threadId)
}

internal fun parseUsageWidgetIntent(intent: Intent?): UsageWidgetTab? {
    if (intent?.action != ACTION_OPEN_USAGE) return null
    return UsageWidgetTab.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_OPEN_USAGE_TAB) } ?: UsageWidgetTab.Limits
}

/** Cellular with no transport that could reach a private network (Wi-Fi, Ethernet, Bluetooth, USB or a VPN). */
internal fun NetworkCapabilities.isPlainCellular(): Boolean =
    hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
        listOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_ETHERNET, NetworkCapabilities.TRANSPORT_BLUETOOTH,
            NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_WIFI_AWARE, NetworkCapabilities.TRANSPORT_LOWPAN).none(::hasTransport) &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !hasTransport(NetworkCapabilities.TRANSPORT_USB))


@Composable
private fun ProvideStandardLocals(
    model: TrefoilViewModel,
    appUpdateController: com.tajchert.trefoil.ui.AppUpdateController,
    environmentId: String?,
    connection: com.tajchert.trefoil.core.model.ConnectionStatus,
    canManageProviders: Boolean,
    hostAnimationsPaused: Boolean,
    content: @Composable () -> Unit,
) {
    val conversationExtrasUi = remember(model, environmentId, connection) {
        val boundEnvironmentId = environmentId
        val boundConnected = connection == com.tajchert.trefoil.core.model.ConnectionStatus.Connected
        ConversationExtrasUi(
            onSetRuntimeMode = model::setRuntimeMode,
            onSetInteractionMode = model::setInteractionMode,
            onApproveProposedPlan = model::approveProposedPlan,
            onAnswerSecretRequest = { threadId, itemId, answer ->
                if (!boundConnected || boundEnvironmentId == null) {
                    Result.failure(
                        com.tajchert.trefoil.core.model.SecretRequestRefused(
                            com.tajchert.trefoil.ui.l10n("Reconnect to answer this request.", "请重新连接后再提交此凭证请求。"),
                        ),
                    )
                } else {
                    model.answerSecretRequest(boundEnvironmentId, threadId, itemId, answer)
                }
            },
            onAnswerLinkRequest = model::answerLinkRequest,
            onAnswerFeedbackRequest = { threadId, itemId, send, includeConversation ->
                if (!boundConnected || boundEnvironmentId == null) {
                    Result.failure(
                        com.tajchert.trefoil.core.model.FeedbackRequestRefused(
                            com.tajchert.trefoil.ui.l10n("Reconnect to answer this feedback request.", "请重新连接后再提交此反馈请求。"),
                        ),
                    )
                } else {
                    model.answerFeedbackRequest(boundEnvironmentId, threadId, itemId, send, includeConversation)
                }
            },
            onRespondWithFeedback = model::respondWithFeedback,
            onDismissUserInput = model::dismissUserInput,
            onRespondChildApproval = model::respondChildApproval,
            observeCommandOutput = model::observeCommandOutput,
            onForceStopThread = model::forceStopThread,
            onSetTodoBarTucked = model::setTodoBarTucked,
            resolveRollbackTarget = model::resolveRollbackTarget,
            resolveRewindableMessageIds = model::rewindableUserMessageIds,
            onRollbackCheckpoint = model::rollbackCheckpoint,
            onEditQueuedMessage = model::editQueued,
            onSearchProjectEntries = model::searchProjectEntries,
            onSearchThreadMessages = model::searchThreadMessages,
            onBrowseFilesystem = model::browseFilesystem,
            onEnsureProjectForDirectory = model::ensureProjectForDirectory,
            onRefreshProviderWorkspaceCommands = model::refreshProviderWorkspaceCommands,
            onForkThread = model::forkThread,
            onUnarchiveThread = { target -> model.threadAction(target, com.tajchert.trefoil.core.model.ThreadAction.Unarchive, null) },
        )
    }
    val threadEnvModeUi = remember(model) {
        com.tajchert.trefoil.ui.ThreadEnvModeUi(onSetEnvMode = model::setEnvMode)
    }
    val openMcpSettings = remember(model) { model.mcpSettings::open }
    CompositionLocalProvider(
        LocalMcpSettings provides openMcpSettings,
        LocalConversationExtras provides conversationExtrasUi,
        LocalCommandOutputStream provides model::commandOutput,
        com.tajchert.trefoil.ui.LocalThreadEnvModeUi provides threadEnvModeUi,
        com.tajchert.trefoil.ui.LocalHostAnimationsPaused provides hostAnimationsPaused,
    ) {
        ProvideMcpSignInLocal(model, environmentId, connection, canManageProviders) {
            ProvideServerUpdateLocal(model) {
                ProvideProviderUpdateLocal(model) {
                    ProvideThreadIconsLocal(model) {
                        ProvidePromptTemplatesLocal(model) {
                            ProvideInboxLocal(model) {
                                ProvideMachineExtrasLocal(model) {
                                    ProvidePendingAnswerLocal(model) {
                                        ProvideThreadBrowserLocal(model) {
                                            ProvideThreadReadLocal(model) {
                                                ProvideAppUpdateLocal(appUpdateController, content)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProvideMcpSignInLocal(
    model: TrefoilViewModel,
    environmentId: String?,
    connection: com.tajchert.trefoil.core.model.ConnectionStatus,
    canManageProviders: Boolean,
    content: @Composable () -> Unit,
) {
    val mcpSignInState by model.mcpSignIn.state.collectAsStateWithLifecycle()
    val mcpSignInUi = remember(mcpSignInState, environmentId, connection, canManageProviders, model) {
        val snapshot = model.state.value.let { cur ->
            if (cur.environment?.id == environmentId && cur.connection == connection && cur.canManageProviders == canManageProviders) cur
            else cur.copy(connection = connection, canManageProviders = canManageProviders)
        }
        mcpSignInUi(mcpSignInState, snapshot, model.mcpSignIn)
    }
    CompositionLocalProvider(LocalMcpSignIn provides mcpSignInUi, content = content)
}

@Composable
private fun ProvidePromptTemplatesLocal(
    model: TrefoilViewModel,
    content: @Composable () -> Unit,
) {
    val promptTemplates by model.promptTemplates.collectAsStateWithLifecycle()
    val promptTemplateChipsVisible by model.promptTemplateChipsVisible.collectAsStateWithLifecycle()
    val promptTemplatesUi = remember(promptTemplates, promptTemplateChipsVisible, model) {
        PromptTemplatesUi(
            templates = promptTemplates,
            chipsVisible = promptTemplateChipsVisible,
            onSetChipsVisible = model::setPromptTemplateChipsVisible,
            onSave = model::savePromptTemplate,
            onDelete = model::deletePromptTemplate,
            onMove = model::movePromptTemplate,
            onResetDefaults = model::resetPromptTemplates,
        )
    }
    CompositionLocalProvider(LocalPromptTemplates provides promptTemplatesUi, content = content)
}

@Composable
private fun ProvideInboxLocal(
    model: TrefoilViewModel,
    content: @Composable () -> Unit,
) {
    val inboxAggregation by model.inbox.collectAsStateWithLifecycle()
    val inboxRefreshing by model.inboxRefreshing.collectAsStateWithLifecycle()
    val inboxOpening by model.inboxOpening.collectAsStateWithLifecycle()
    val inboxOpenError by model.inboxOpenError.collectAsStateWithLifecycle()
    val savedEnvironments by model.environments.collectAsStateWithLifecycle()
    val scopedMachineIds by model.scopedMachineIds.collectAsStateWithLifecycle()
    val openingEnvironmentId = inboxOpening?.environmentId
    val openingThreadId = inboxOpening?.threadId
    val inboxUi = remember(
        inboxAggregation,
        inboxRefreshing,
        openingEnvironmentId,
        openingThreadId,
        inboxOpenError,
        savedEnvironments,
        scopedMachineIds,
        model,
    ) {
        InboxUi(
            aggregation = inboxAggregation,
            isRefreshing = inboxRefreshing,
            onSetVisible = model.inboxController::setVisible,
            onRefreshAll = model.inboxController::refreshAll,
            onRefreshMachine = model.inboxController::refreshMachine,
            onOpenEntry = model::openInboxThread,
            openingEnvironmentId = openingEnvironmentId,
            openingThreadId = openingThreadId,
            openError = inboxOpenError,
            onDismissOpenError = model::dismissInboxOpenError,
            savedEnvironments = savedEnvironments,
            scopedMachineIds = scopedMachineIds,
            onSetScopedMachines = model::setScopedMachines,
            onRefreshScoped = model::refreshScopedMachines,
            onConnectMachine = model::selectMachine,
        )
    }
    CompositionLocalProvider(LocalInboxUi provides inboxUi, content = content)
}

@Composable
private fun ProvideMachineExtrasLocal(
    model: TrefoilViewModel,
    content: @Composable () -> Unit,
) {
    val hostResources by model.hostResources.collectAsStateWithLifecycle()
    val pinnedEnvironmentIds by model.pinnedEnvironmentIds.collectAsStateWithLifecycle()
    val providerActionBusy by model.providerActionBusy.collectAsStateWithLifecycle()
    val settingsNotice by model.settingsNotice.collectAsStateWithLifecycle()
    val serverUpdateState by model.serverUpdateUiState.collectAsStateWithLifecycle()
    val machineExtrasUi = remember(hostResources, pinnedEnvironmentIds, serverUpdateState, providerActionBusy, settingsNotice, model) {
        com.tajchert.trefoil.ui.MachineExtrasUi(
            onRename = model::renameEnvironment,
            hostResources = hostResources,
            onRefreshHostResources = model::refreshHostResources,
            pinnedEnvironmentIds = pinnedEnvironmentIds,
            onTogglePin = model::togglePinEnvironment,
            serverUpdate = serverUpdateState,
            providerActionBusy = providerActionBusy,
            providerNotice = settingsNotice,
            onCheckServerUpdate = model::checkServerUpdate,
            onApplyServerUpdate = model::applyServerUpdate,
            onRefreshProviders = model::refreshProviders,
            onUpdateProvider = model::updateProvider,
            onUpdateAllProviders = model::updateAllProviders,
        )
    }
    CompositionLocalProvider(com.tajchert.trefoil.ui.LocalMachineExtras provides machineExtrasUi, content = content)
}

@Composable
private fun ProvideThreadBrowserLocal(
    model: TrefoilViewModel,
    content: @Composable () -> Unit,
) {
    val pinnedBrowserHeaderThreads by model.pinnedBrowserHeaderThreads.collectAsStateWithLifecycle()
    val hiddenBrowserHeaderThreads by model.hiddenBrowserHeaderThreads.collectAsStateWithLifecycle()
    val threadBrowserUi = remember(pinnedBrowserHeaderThreads, hiddenBrowserHeaderThreads, model) {
        com.tajchert.trefoil.ui.screens.ThreadBrowserUi(
            pinnedThreadIds = pinnedBrowserHeaderThreads,
            hiddenThreadIds = hiddenBrowserHeaderThreads,
            onSetHeaderVisible = model::setThreadBrowserHeaderVisible,
            onJumpToThread = model::selectThread,
        )
    }
    CompositionLocalProvider(com.tajchert.trefoil.ui.screens.LocalThreadBrowserUi provides threadBrowserUi, content = content)
}

@Composable
private fun ProvideThreadReadLocal(
    model: TrefoilViewModel,
    content: @Composable () -> Unit,
) {
    val threadReadState by model.threadReadState.collectAsStateWithLifecycle()
    val threadReadUi = remember(threadReadState, model) {
        com.tajchert.trefoil.ui.ThreadReadUi(
            readWatermarks = threadReadState.watermarks,
            recentPromotions = threadReadState.recentPromotions,
            onMarkRead = model::markThreadRead,
            onPromoteUnreadToRecent = model::promoteUnreadToRecent,
        )
    }
    CompositionLocalProvider(com.tajchert.trefoil.ui.LocalThreadReadUi provides threadReadUi, content = content)
}

@Composable
private fun ProvidePendingAnswerLocal(
    model: TrefoilViewModel,
    content: @Composable () -> Unit,
) {
    val answersPending by model.answersPending.collectAsStateWithLifecycle()
    val pendingAnswerUi = remember(answersPending, model) {
        com.tajchert.trefoil.ui.PendingAnswerUi(
            onAnswer = model::answer,
            pendingIds = answersPending,
        )
    }
    CompositionLocalProvider(com.tajchert.trefoil.ui.LocalPendingAnswerUi provides pendingAnswerUi, content = content)
}

@Composable
private fun ProvideThreadIconsLocal(
    model: TrefoilViewModel,
    content: @Composable () -> Unit,
) {
    val threadIcons by model.threadIcons.collectAsStateWithLifecycle()
    val threadIconStore = remember(threadIcons, model) {
        ThreadIconStoreUi(
            icons = threadIcons,
            onSave = model::saveThreadIcon,
            onClear = model::clearThreadIcon,
            onImportImage = model::importThreadIconImage,
        )
    }
    CompositionLocalProvider(LocalThreadIcons provides threadIconStore, content = content)
}

@Composable
private fun ProvideServerUpdateLocal(
    model: TrefoilViewModel,
    content: @Composable () -> Unit,
) {
    val serverUpdateView by model.serverUpdate.state.collectAsStateWithLifecycle()
    val serverMaintenance by model.serverUpdate.maintenance.collectAsStateWithLifecycle()
    val serverUpdateActions = remember(model) {
        ServerUpdateActions(model.serverUpdate::check, model.serverUpdate::update, model.serverUpdate::dismiss, model::reconnect)
    }
    val serverUpdateUi = remember(serverUpdateView, serverMaintenance, serverUpdateActions) {
        ServerUpdateUi(serverUpdateView, serverMaintenance, serverUpdateActions)
    }
    CompositionLocalProvider(LocalServerUpdate provides serverUpdateUi, content = content)
}

@Composable
private fun ProvideProviderUpdateLocal(
    model: TrefoilViewModel,
    content: @Composable () -> Unit,
) {
    val providerUpdateView by model.providerUpdate.state.collectAsStateWithLifecycle()
    val providerUpdateActions = remember(model) {
        ProviderUpdateActions(model.providerUpdate::update, model.providerUpdate::updateAll, model.providerUpdate::dismiss)
    }
    val providerUpdateUi = remember(providerUpdateView, providerUpdateActions) {
        ProviderUpdateUi(providerUpdateView, providerUpdateActions)
    }
    CompositionLocalProvider(LocalProviderUpdate provides providerUpdateUi, content = content)
}

@Composable
private fun ProvideAppUpdateLocal(
    controller: com.tajchert.trefoil.ui.AppUpdateController,
    content: @Composable () -> Unit,
) {
    val updateState by controller.state.collectAsStateWithLifecycle()
    val appUpdateUi = remember(updateState, controller) {
        com.tajchert.trefoil.ui.AppUpdateUi(
            state = updateState,
            onCheckNow = controller::checkNow,
            onOpenModal = controller::openUpdateOrAnnouncementModal,
            onOpenHistory = controller::openReleaseHistory,
            onDismissModal = controller::dismissModal,
            onSkipVersion = controller::skipVersion,
            claimMachinePrompt = controller.startupMachinePrompt::claim,
        )
    }
    CompositionLocalProvider(com.tajchert.trefoil.ui.LocalAppUpdateUi provides appUpdateUi, content = content)
}

@Composable
private fun ProvideWatchLocals(
    model: TrefoilViewModel,
    roundWatch: Boolean,
    watchHardware: Boolean,
    maxRefreshRateHz: Float,
    hostAnimationsPaused: Boolean,
    content: @Composable () -> Unit,
) {
    val conversationExtrasUi = remember(model) {
        ConversationExtrasUi(
            onSetRuntimeMode = model::setRuntimeMode,
            onSetInteractionMode = model::setInteractionMode,
            onApproveProposedPlan = model::approveProposedPlan,
            onAnswerSecretRequest = model::answerSecretRequest,
            onAnswerLinkRequest = model::answerLinkRequest,
            onAnswerFeedbackRequest = model::answerFeedbackRequest,
            onRespondWithFeedback = model::respondWithFeedback,
            onDismissUserInput = model::dismissUserInput,
            onRespondChildApproval = model::respondChildApproval,
            observeCommandOutput = model::observeCommandOutput,
            onForceStopThread = model::forceStopThread,
            onSetTodoBarTucked = model::setTodoBarTucked,
            resolveRollbackTarget = model::resolveRollbackTarget,
            resolveRewindableMessageIds = model::rewindableUserMessageIds,
            onRollbackCheckpoint = model::rollbackCheckpoint,
            onEditQueuedMessage = model::editQueued,
            onSearchProjectEntries = model::searchProjectEntries,
            onSearchThreadMessages = model::searchThreadMessages,
            onBrowseFilesystem = model::browseFilesystem,
            onEnsureProjectForDirectory = model::ensureProjectForDirectory,
            onRefreshProviderWorkspaceCommands = model::refreshProviderWorkspaceCommands,
            onForkThread = model::forkThread,
            onUnarchiveThread = { target -> model.threadAction(target, com.tajchert.trefoil.core.model.ThreadAction.Unarchive, null) },
        )
    }
    val promptTemplates by model.promptTemplates.collectAsStateWithLifecycle()
    val promptTemplateChipsVisible by model.promptTemplateChipsVisible.collectAsStateWithLifecycle()
    val promptTemplatesUi = remember(promptTemplates, promptTemplateChipsVisible, model) {
        PromptTemplatesUi(
            templates = promptTemplates,
            chipsVisible = promptTemplateChipsVisible,
            onSetChipsVisible = model::setPromptTemplateChipsVisible,
            onSave = model::savePromptTemplate,
            onDelete = model::deletePromptTemplate,
            onMove = model::movePromptTemplate,
            onResetDefaults = model::resetPromptTemplates,
        )
    }
    val hostResources by model.hostResources.collectAsStateWithLifecycle()
    val pinnedEnvironmentIds by model.pinnedEnvironmentIds.collectAsStateWithLifecycle()
    val providerActionBusy by model.providerActionBusy.collectAsStateWithLifecycle()
    val settingsNotice by model.settingsNotice.collectAsStateWithLifecycle()
    val serverUpdateState by model.serverUpdateUiState.collectAsStateWithLifecycle()
    val machineExtrasUi = remember(hostResources, pinnedEnvironmentIds, serverUpdateState, providerActionBusy, settingsNotice, model) {
        com.tajchert.trefoil.ui.MachineExtrasUi(
            onRename = model::renameEnvironment,
            hostResources = hostResources,
            onRefreshHostResources = model::refreshHostResources,
            pinnedEnvironmentIds = pinnedEnvironmentIds,
            onTogglePin = model::togglePinEnvironment,
            serverUpdate = serverUpdateState,
            providerActionBusy = providerActionBusy,
            providerNotice = settingsNotice,
            onCheckServerUpdate = model::checkServerUpdate,
            onApplyServerUpdate = model::applyServerUpdate,
            onRefreshProviders = model::refreshProviders,
            onUpdateProvider = model::updateProvider,
            onUpdateAllProviders = model::updateAllProviders,
        )
    }
    val threadReadState by model.threadReadState.collectAsStateWithLifecycle()
    val threadReadUi = remember(threadReadState, model) {
        com.tajchert.trefoil.ui.ThreadReadUi(
            readWatermarks = threadReadState.watermarks,
            recentPromotions = threadReadState.recentPromotions,
            onMarkRead = model::markThreadRead,
            onPromoteUnreadToRecent = model::promoteUnreadToRecent,
        )
    }
    val answersPending by model.answersPending.collectAsStateWithLifecycle()
    val pendingAnswerUi = remember(answersPending, model) {
        com.tajchert.trefoil.ui.PendingAnswerUi(
            onAnswer = model::answer,
            pendingIds = answersPending,
        )
    }
    val threadEnvModeUi = remember(model) {
        com.tajchert.trefoil.ui.ThreadEnvModeUi(onSetEnvMode = model::setEnvMode)
    }
    val threadIcons by model.threadIcons.collectAsStateWithLifecycle()
    val threadIconStore = remember(threadIcons, model) {
        ThreadIconStoreUi(
            icons = threadIcons,
            onSave = model::saveThreadIcon,
            onClear = model::clearThreadIcon,
            onImportImage = model::importThreadIconImage,
        )
    }
    val watchEnv = remember(roundWatch, watchHardware, maxRefreshRateHz) {
        com.tajchert.trefoil.ui.watch.WatchEnv(
            isRound = roundWatch,
            isWatchHardware = watchHardware,
            maxRefreshRateHz = maxRefreshRateHz,
            rotaryScroll = { scrollable ->
                with(com.tajchert.trefoil.watch.WatchRotaryBridge) { scrollable.rotaryModifier() }
            },
            screenStreamContent = { target, access, environment, connected, modifier ->
                val controller = remember(target) { com.tajchert.trefoil.ui.screens.StreamController() }
                var streamStatus by remember(target, access) { mutableStateOf(com.tajchert.trefoil.ui.screens.StreamViewerStatus()) }
                androidx.compose.foundation.layout.Box(modifier) {
                    com.tajchert.trefoil.ui.screens.StreamWebView(
                        target = target,
                        access = access,
                        environment = environment,
                        connected = connected,
                        controller = controller,
                        onStatus = { streamStatus = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                    val detail = streamStatus.detail
                    if (streamStatus.phase == com.tajchert.trefoil.ui.screens.StreamPhase.Error || !detail.isNullOrBlank()) {
                        val c = com.tajchert.trefoil.ui.Tf.colors
                        androidx.compose.foundation.layout.Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(c.bg)
                                .padding(horizontal = 24.dp, vertical = 42.dp),
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        ) {
                            androidx.compose.material3.Text(
                                text = when (target) {
                                    is com.tajchert.trefoil.core.model.ScreenTarget.Browser -> target.title.ifBlank { target.url }
                                    is com.tajchert.trefoil.core.model.ScreenTarget.Device -> target.name
                                },
                                style = com.tajchert.trefoil.ui.TrefoilType.rowTitle,
                                color = c.text,
                                maxLines = 2,
                            )
                            if (target is com.tajchert.trefoil.core.model.ScreenTarget.Browser && target.url.isNotBlank()) {
                                androidx.compose.material3.Text(
                                    text = target.url,
                                    style = com.tajchert.trefoil.ui.TrefoilType.meta,
                                    color = c.accent,
                                    maxLines = 2,
                                )
                            }
                            androidx.compose.material3.Text(
                                text = detail ?: com.tajchert.trefoil.ui.tr("Live browser view unavailable on this watch.", "当前手表系统不支持 WebView 实时浏览器流。"),
                                style = com.tajchert.trefoil.ui.TrefoilType.meta,
                                color = c.muted,
                                maxLines = 3,
                            )
                        }
                    }
                }
            },
        )
    }
    val watchCacheStorage = remember(model) {
        com.tajchert.trefoil.ui.watch.WatchCacheStorage(
            readJson = model::readWatchCacheJson,
            writeJson = model::writeWatchCacheJson,
        )
    }
    CompositionLocalProvider(
        LocalConversationExtras provides conversationExtrasUi,
        LocalCommandOutputStream provides model::commandOutput,
        LocalThreadIcons provides threadIconStore,
        LocalPromptTemplates provides promptTemplatesUi,
        com.tajchert.trefoil.ui.LocalMachineExtras provides machineExtrasUi,
        com.tajchert.trefoil.ui.LocalPendingAnswerUi provides pendingAnswerUi,
        com.tajchert.trefoil.ui.LocalThreadEnvModeUi provides threadEnvModeUi,
        com.tajchert.trefoil.ui.LocalThreadReadUi provides threadReadUi,
        com.tajchert.trefoil.ui.watch.LocalWatchEnv provides watchEnv,
        com.tajchert.trefoil.ui.watch.LocalWatchCacheStorage provides watchCacheStorage,
        com.tajchert.trefoil.ui.LocalHostAnimationsPaused provides hostAnimationsPaused,
        content = content,
    )
}

@Composable
private fun ActiveThreadReadTracker(
    state: com.tajchert.trefoil.core.model.ClientState,
    threadVisibleState: androidx.compose.runtime.State<Boolean>,
    onMarkRead: (String, String, Long) -> Unit,
) {
    val threadVisibleOnScreen = threadVisibleState.value
    val envId = state.environment?.id
    val tid = state.selectedThreadId
    val activeThread = remember(tid, state.threads) {
        if (tid != null) state.threads.firstOrNull { it.id == tid } else null
    }
    val completedAt = activeThread?.latestRunCompletedAt
    val updatedAt = activeThread?.updatedAt
    val anchor = remember(envId, tid, completedAt, updatedAt) {
        if (envId != null && tid != null && activeThread != null) {
            val serverTs = maxOf(
                com.tajchert.trefoil.ui.parseThreadTimestampMillis(completedAt),
                com.tajchert.trefoil.ui.parseThreadTimestampMillis(updatedAt),
            )
            if (serverTs > 0L) Triple(envId, tid, serverTs) else null
        } else null
    }
    LaunchedEffect(threadVisibleOnScreen, anchor) {
        if (threadVisibleOnScreen && anchor != null) {
            // Defer watermark write past the entering push spring (~350ms) so the transition does not
            // invalidate LocalThreadReadUi and force a second recomposition of the exiting ThreadList.
            kotlinx.coroutines.delay(360L)
            onMarkRead(anchor.first, anchor.second, anchor.third)
        }
    }
}
