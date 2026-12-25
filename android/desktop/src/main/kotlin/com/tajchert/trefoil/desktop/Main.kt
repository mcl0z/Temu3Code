package com.tajchert.trefoil.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image as SkiaImage
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ThreadForkPoint
import com.tajchert.trefoil.core.model.ThreadTarget
import com.tajchert.trefoil.core.model.closesComposer
import com.tajchert.trefoil.core.model.selectedHandoff
import com.tajchert.trefoil.handoffUi
import com.tajchert.trefoil.mcpSignInUi
import com.tajchert.trefoil.pastedKeysBlockedReason
import com.tajchert.trefoil.threadAdoption
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.adaptive.ProvideWindowFold
import com.tajchert.trefoil.ui.addproject.ProjectAddUi
import com.tajchert.trefoil.ui.diff.ChangesUi
import com.tajchert.trefoil.ui.issues.IssuesUi
import com.tajchert.trefoil.ui.platform.DesktopBackDispatcher
import com.tajchert.trefoil.ui.platform.DesktopWindowMetrics
import com.tajchert.trefoil.ui.platform.LocalDesktopBackDispatcher
import com.tajchert.trefoil.ui.platform.LocalDesktopWindowMetrics
import com.tajchert.trefoil.ui.pr.PullRequestUi
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.SettingsActions
import java.awt.AWTKeyStroke
import java.awt.KeyboardFocusManager
import java.awt.datatransfer.DataFlavor
import java.awt.event.InputEvent
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val NoOpBooleanCallback: (Boolean) -> Unit = {}
private val DropOverlayCardShape = RoundedCornerShape(18.dp)

fun main() {
    System.setProperty("awt.useSystemAAFontSettings", "on")
    System.setProperty("swing.aatext", "true")
    val model = DesktopAppModel()
    application {
        val windowState = rememberWindowState(size = DpSize(1280.dp, 840.dp))
        var appIcon by remember { mutableStateOf<Painter?>(null) }
        LaunchedEffect(Unit) {
            appIcon = withContext(Dispatchers.IO) {
                runCatching {
                    Thread.currentThread().contextClassLoader
                        ?.getResourceAsStream("icons/temu3code.png")
                        ?.use { stream ->
                            SkiaImage.makeFromEncoded(stream.readBytes()).use { img ->
                                BitmapPainter(img.toComposeImageBitmap())
                            }
                        }
                }.getOrNull()
            }
        }
        Window(
            onCloseRequest = {
                model.close()
                exitApplication()
            },
            state = windowState,
            title = "Temu3Code",
            icon = appIcon,
        ) {
            val draggingFilesState = remember { mutableStateOf(false) }
            val threadVisibleOnScreenRef = remember { AtomicBoolean(false) }
            val scope = rememberCoroutineScope()
            DisposableEffect(window, model, scope, threadVisibleOnScreenRef) {
                val draggingRef = AtomicBoolean(false)
                fun setDragging(active: Boolean) {
                    if (draggingRef.getAndSet(active) != active) {
                        scope.launch { draggingFilesState.value = active }
                    }
                }

                fun canAcceptFileDrop(): Boolean {
                    val currentState = model.state.value
                    if (currentState.busy || model.working.value || model.attachmentUploading.value) return false
                    if (model.sshLogin.value != null || model.sshHostKey.value != null) return false
                    if (currentState.environment == null || currentState.connection != ConnectionStatus.Connected) return false
                    if (model.portForwards.browser.value != null || model.screenSessions.state.value.target != null) return false
                    val currentDraft = model.draft.value
                    if (currentDraft != null) {
                        return currentState.canLaunchThreads
                    }
                    if (!threadVisibleOnScreenRef.get()) return false
                    return currentState.selectedThreadId != null &&
                        currentState.canWrite &&
                        !currentState.selectedHandoff.closesComposer
                }

                val listener = object : DropTargetAdapter() {
                    override fun dragEnter(dtde: DropTargetDragEvent) {
                        if (dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor) && canAcceptFileDrop()) {
                            dtde.acceptDrag(DnDConstants.ACTION_COPY)
                            setDragging(true)
                        } else {
                            dtde.rejectDrag()
                            setDragging(false)
                        }
                    }

                    override fun dragOver(dtde: DropTargetDragEvent) {
                        if (dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor) && canAcceptFileDrop()) {
                            dtde.acceptDrag(DnDConstants.ACTION_COPY)
                            setDragging(true)
                        } else {
                            dtde.rejectDrag()
                            setDragging(false)
                        }
                    }

                    override fun dragExit(dte: DropTargetEvent) {
                        setDragging(false)
                    }

                    override fun drop(dtde: DropTargetDropEvent) {
                        setDragging(false)
                        if (!dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor) || !canAcceptFileDrop()) {
                            dtde.rejectDrop()
                            return
                        }
                        dtde.acceptDrop(DnDConstants.ACTION_COPY)
                        val handled = runCatching {
                            val raw = dtde.transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>
                            val paths = raw.orEmpty()
                                .filterIsInstance<File>()
                                .filter { it.exists() && it.isFile }
                                .map { it.absolutePath }
                            val currentState = model.state.value
                            val currentDraft = model.draft.value
                            val composerKey = currentDraft?.let { draftComposerKey(it) } ?: currentState.selectedThreadId
                            if (composerKey != null && paths.isNotEmpty() && canAcceptFileDrop()) {
                                val attachmentKey = currentState.environment?.id?.let { "$it:$composerKey" } ?: composerKey
                                model.addComposerAttachments(attachmentKey, paths)
                                true
                            } else {
                                false
                            }
                        }.getOrDefault(false)
                        dtde.dropComplete(handled)
                    }
                }
                fun stripCtrlTabTraversal(component: java.awt.Component) {
                    val traversalIds = intArrayOf(
                        KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS,
                        KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS,
                    )
                    for (id in traversalIds) {
                        val current = component.getFocusTraversalKeys(id)
                        val filtered = current.filterNotTo(mutableSetOf<AWTKeyStroke>()) { ks ->
                            (ks.modifiers and InputEvent.CTRL_DOWN_MASK) != 0
                        }
                        if (filtered.size != current.size) {
                            component.setFocusTraversalKeys(id, filtered)
                        }
                    }
                }
                stripCtrlTabTraversal(window)
                stripCtrlTabTraversal(window.contentPane)
                window.dropTarget = DropTarget(window, DnDConstants.ACTION_COPY, listener, true)
                onDispose {
                    draggingRef.set(false)
                    draggingFilesState.value = false
                    window.dropTarget = null
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val widthDp = maxWidth.value.toInt().coerceAtLeast(360)
                val heightDp = maxHeight.value.toInt().coerceAtLeast(480)
                val metrics = remember(widthDp, heightDp) {
                    DesktopWindowMetrics(widthDp = widthDp, heightDp = heightDp)
                }
                val backDispatcher = remember { DesktopBackDispatcher() }
                val appearance by model.appearance.collectAsState()
                val onThreadVisibleChanged = remember(threadVisibleOnScreenRef) {
                    { visible: Boolean -> threadVisibleOnScreenRef.set(visible) }
                }
                CompositionLocalProvider(
                    LocalDesktopWindowMetrics provides metrics,
                    LocalDesktopBackDispatcher provides backDispatcher,
                ) {
                    TrefoilTheme(appearance = appearance) {
                        Box(Modifier.fillMaxSize()) {
                            ProvideDesktopLocals(model) {
                                DesktopAppContent(model, appearance, onThreadVisibleChanged)
                            }
                            DesktopDropFilesHost(draggingFilesState)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopDropFilesHost(
    draggingFilesState: State<Boolean>,
) {
    val animationsOff = rememberAnimationsOff()
    val enterTransition = remember(animationsOff) {
        if (animationsOff) EnterTransition.None
        else fadeIn(tween(140, easing = EmphasizedDecelerate)) +
            scaleIn(TfMotion.RevealSpring, initialScale = 0.96f)
    }
    val exitTransition = remember(animationsOff) {
        if (animationsOff) ExitTransition.None
        else fadeOut(tween(100, easing = EmphasizedAccelerate)) +
            scaleOut(tween(100, easing = EmphasizedAccelerate), targetScale = 0.97f)
    }
    AnimatedVisibility(
        visible = draggingFilesState.value,
        enter = enterTransition,
        exit = exitTransition,
        modifier = Modifier.fillMaxSize(),
    ) {
        DesktopDropFilesOverlay()
    }
}

/**
 * Isolates CompositionLocal-backed StateFlow collections from [DesktopAppContent] so background updates
 * (inbox polling, host resource snapshots, read watermarks, pending answers, etc.) only recompose the
 * leaf composables reading those locals rather than re-evaluating the top-level shell arguments.
 */
@Composable
private fun ProvideDesktopLocals(
    model: DesktopAppModel,
    content: @Composable () -> Unit,
) {
    val promptTemplates by model.promptTemplates.collectAsState()
    val promptTemplateChipsVisible by model.promptTemplateChipsVisible.collectAsState()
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
    val threadIcons by model.threadIcons.collectAsState()
    val threadIconStore = remember(threadIcons, model) {
        ThreadIconStoreUi(
            icons = threadIcons,
            onSave = model::saveThreadIcon,
            onClear = model::clearThreadIcon,
            onImportImage = model::importThreadIconImage,
        )
    }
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
        ThreadEnvModeUi(onSetEnvMode = model::setEnvMode)
    }
    CompositionLocalProvider(
        LocalConversationExtras provides conversationExtrasUi,
        LocalThreadIcons provides threadIconStore,
        LocalPromptTemplates provides promptTemplatesUi,
        LocalThreadEnvModeUi provides threadEnvModeUi,
    ) {
        ProvideDynamicDesktopLocals(model, content)
    }
}

@Composable
private fun ProvideDynamicDesktopLocals(
    model: DesktopAppModel,
    content: @Composable () -> Unit,
) {
    val inboxAggregation by model.inbox.collectAsState()
    val inboxRefreshing by model.inboxRefreshing.collectAsState()
    val inboxOpening by model.inboxOpening.collectAsState()
    val inboxOpenError by model.inboxOpenError.collectAsState()
    val savedEnvironments by model.environments.collectAsState()
    val scopedMachineIds by model.scopedMachineIds.collectAsState()
    val inboxUi = remember(
        inboxAggregation,
        inboxRefreshing,
        inboxOpening,
        inboxOpenError,
        savedEnvironments,
        scopedMachineIds,
        model,
    ) {
        com.tajchert.trefoil.ui.inbox.InboxUi(
            aggregation = inboxAggregation,
            isRefreshing = inboxRefreshing,
            onSetVisible = model.inboxController::setVisible,
            onRefreshAll = model.inboxController::refreshAll,
            onRefreshMachine = model.inboxController::refreshMachine,
            onOpenEntry = model::openInboxThread,
            openingEnvironmentId = inboxOpening?.environmentId,
            openingThreadId = inboxOpening?.threadId,
            openError = inboxOpenError,
            onDismissOpenError = model::dismissInboxOpenError,
            savedEnvironments = savedEnvironments,
            scopedMachineIds = scopedMachineIds,
            onSetScopedMachines = model::setScopedMachines,
            onRefreshScoped = model::refreshScopedMachines,
            onConnectMachine = model::selectMachine,
        )
    }
    val hostResources by model.hostResources.collectAsState()
    val pinnedEnvironmentIds by model.pinnedEnvironmentIds.collectAsState()
    val serverUpdateLegacyState by model.serverUpdateLegacy.collectAsState()
    val providerActionBusy by model.providerActionBusy.collectAsState()
    val settingsNotice by model.settingsNotice.collectAsState()
    val machineExtrasUi = remember(hostResources, pinnedEnvironmentIds, serverUpdateLegacyState, providerActionBusy, settingsNotice, model) {
        MachineExtrasUi(
            onRename = model::renameEnvironment,
            hostResources = hostResources,
            onRefreshHostResources = model::refreshHostResources,
            pinnedEnvironmentIds = pinnedEnvironmentIds,
            onTogglePin = model::togglePinEnvironment,
            serverUpdate = serverUpdateLegacyState,
            providerActionBusy = providerActionBusy,
            providerNotice = settingsNotice,
            onCheckServerUpdate = model::checkServerUpdate,
            onApplyServerUpdate = model::applyServerUpdate,
            onRefreshProviders = model::refreshProviders,
            onUpdateProvider = model::updateProvider,
            onUpdateAllProviders = model::updateAllProviders,
        )
    }
    val serverUpdateView by model.serverUpdate.state.collectAsState()
    val serverMaintenance by model.serverMaintenance.collectAsState()
    val serverUpdateUi = remember(serverUpdateView, serverMaintenance, model) {
        ServerUpdateUi(
            view = serverUpdateView,
            maintenance = serverMaintenance,
            actions = ServerUpdateActions(
                onCheck = model.serverUpdate::check,
                onUpdate = model.serverUpdate::update,
                onDismiss = model.serverUpdate::dismiss,
                onReconnect = model::reconnectForServerUpdate,
            ),
        )
    }
    val providerUpdateView by model.providerUpdate.state.collectAsState()
    val providerUpdateUi = remember(providerUpdateView, model) {
        ProviderUpdateUi(
            view = providerUpdateView,
            actions = ProviderUpdateActions(
                onUpdate = model.providerUpdate::update,
                onUpdateAll = model.providerUpdate::updateAll,
                onDismiss = model.providerUpdate::dismiss,
            ),
        )
    }
    val openMcpSettings: () -> Unit = remember(model) { { model.mcpSettings.open() } }
    val pinnedBrowserHeaderThreads by model.pinnedBrowserHeaderThreads.collectAsState()
    val hiddenBrowserHeaderThreads by model.hiddenBrowserHeaderThreads.collectAsState()
    val threadBrowserUi = remember(pinnedBrowserHeaderThreads, hiddenBrowserHeaderThreads, model) {
        com.tajchert.trefoil.ui.screens.ThreadBrowserUi(
            pinnedThreadIds = pinnedBrowserHeaderThreads,
            hiddenThreadIds = hiddenBrowserHeaderThreads,
            onSetHeaderVisible = model::setThreadBrowserHeaderVisible,
            onJumpToThread = model::selectThread,
        )
    }
    val threadReadWatermarks by model.threadReadWatermarks.collectAsState()
    val recentUnreadPromotions by model.recentUnreadPromotions.collectAsState()
    val threadReadUi = remember(threadReadWatermarks, recentUnreadPromotions, model) {
        com.tajchert.trefoil.ui.ThreadReadUi(
            readWatermarks = threadReadWatermarks,
            recentPromotions = recentUnreadPromotions,
            onMarkRead = model::markThreadRead,
            onPromoteUnreadToRecent = model::promoteUnreadToRecent,
        )
    }
    val answersPending by model.answersPending.collectAsState()
    val pendingAnswerUi = remember(answersPending, model) {
        PendingAnswerUi(
            onAnswer = model::answer,
            pendingIds = answersPending,
        )
    }
    CompositionLocalProvider(
        com.tajchert.trefoil.ui.inbox.LocalInboxUi provides inboxUi,
        LocalMachineExtras provides machineExtrasUi,
        LocalMcpSettings provides openMcpSettings,
        LocalServerUpdate provides serverUpdateUi,
        LocalProviderUpdate provides providerUpdateUi,
        LocalPendingAnswerUi provides pendingAnswerUi,
        com.tajchert.trefoil.ui.screens.LocalThreadBrowserUi provides threadBrowserUi,
        com.tajchert.trefoil.ui.LocalThreadReadUi provides threadReadUi,
        content = content,
    )
}

@Composable
private fun DesktopAppContent(
    model: DesktopAppModel,
    appearance: ClientAppearanceSettings,
    onThreadVisibleChanged: (Boolean) -> Unit,
) {
    val state by model.state.collectAsState()
    val screenViewer by model.screenSessions.state.collectAsState()
    val downloads by model.fileDownloads.state.collectAsState()
    val environments by model.environments.collectAsState()
    val draft by model.draft.collectAsState()
    val notice by model.notice.collectAsState()
    val sendOutcomes by model.sendOutcomes.collectAsState()
    val sendsInFlight by model.sendsInFlight.collectAsState()
    val stopPending by model.stopPending.collectAsState()
    val queueOperations by model.queueOperationPending.collectAsState()
    val resumePending by model.resumePending.collectAsState()
    val pastedKeysState by model.pastedKeys.state.collectAsState()
    val authRejected by model.authRejected.collectAsState()
    val actionScope = rememberCoroutineScope()
    val pastedKeysEnvId = state.environment?.id
    val pastedKeysThreadId = state.selectedThreadId
    val hasPastedKeysTarget = pastedKeysEnvId != null && pastedKeysThreadId != null
    val pastedKeysBlocked = pastedKeysBlockedReason(state)
    val pastedKeysOffer = if (hasPastedKeysTarget) {
        pastedKeysState.offers[pastedKeysEnvId]?.get(pastedKeysThreadId)
    } else null
    // Only pin Target when an offer is actually open so switching between idle threads keeps PastedKeysUi stable.
    val pastedKeysBoundTarget = if (pastedKeysOffer != null && pastedKeysEnvId != null && pastedKeysThreadId != null) {
        ThreadTarget(pastedKeysEnvId, pastedKeysThreadId)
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
            PastedKeysUi(blockedReason = pastedKeysBlocked)
        } else if (pastedKeysBoundTarget != null) {
            val envId = pastedKeysBoundTarget.environmentId
            val tid = pastedKeysBoundTarget.threadId
            PastedKeysUi(
                canStore = pastedKeysBlocked == null,
                blockedReason = pastedKeysBlocked,
                offer = pastedKeysOffer,
                target = pastedKeysBoundTarget,
                onOffer = { model.pastedKeys.offer(envId, tid, it) },
                onSave = { model.pastedKeys.save(envId, tid) },
                onTake = { model.pastedKeys.take(envId, tid, it) },
            )
        } else {
            PastedKeysUi(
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
    val onResumeThread = remember(model, actionScope) {
        { target: ThreadTarget, runId: String ->
            actionScope.launch { model.resumeThread(target, runId) }
            Unit
        }
    }
    val onForkFromPoint = remember(model, actionScope) {
        { source: ThreadTarget, point: ThreadForkPoint ->
            actionScope.launch { model.forkThread(source, point) }
            Unit
        }
    }
    val working by model.working.collectAsState()
    val sshHostKey by model.sshHostKey.collectAsState()
    val sshLogin by model.sshLogin.collectAsState()
    val connectionAttempt by model.connectionAttempt.collectAsState()
    val machineProbes by model.machineProbes.collectAsState()
    val usage by model.usage.collectAsState()
    val issueList by model.issues.collectAsState()
    val issueDetail by model.issueDetail.collectAsState()
    val issueLinkPending by model.issueLinkPending.collectAsState()
    val issueStart by model.issueStart.collectAsState()
    val issueLinkNotice by model.issueLinkNotice.collectAsState()
    val hideTestFiles by model.hideTestFiles.collectAsState()
    val limitOrder by model.limitOrder.collectAsState()
    val portBrowser by model.portForwards.browser.collectAsState()
    val stoppedForwards by model.portForwards.stoppedNotices.collectAsState()
    val refreshing by model.isRefreshing.collectAsState()
    val newThreadDrafts by model.newThreadComposerDrafts.collectAsState()
    val replyPreviews by model.replyDraftPreviews.collectAsState()
    val draftsLoaded by model.composerDraftsLoaded.collectAsState()
    val composerAttachmentsMap by model.composerAttachments.collectAsState()
    val attachmentUploading by model.attachmentUploading.collectAsState()
    val attachmentUploadProgress by model.attachmentUploadProgress.collectAsState()
    val attachmentError by model.attachmentError.collectAsState()
    val dismissedSuggestions by model.dismissedPromptSuggestions.collectAsState()
    val sideChatState by model.sideChat.collectAsState()
    val handoffState by model.handoff.state.collectAsState()
    val workspaceMissing by model.workspaceRecovery.state.collectAsState()
    val workspaceMoves by model.workspaceMoves.state.collectAsState()
    val mcpSignInState by model.mcpSignIn.state.collectAsState()
    val mcpSettingsState by model.mcpSettings.state.collectAsState()
    val swipeActions by model.swipeActions.collectAsState()
    val threadWriteReport by model.threadWriteReport.collectAsState()
    val addProjectState by model.addProject.state.collectAsState()
    var threadVisibleOnScreen by remember { mutableStateOf(false) }
    val activeThread = remember(state.selectedThreadId, state.threads) {
        val tid = state.selectedThreadId
        if (tid != null) state.threads.firstOrNull { it.id == tid } else null
    }
    val activeThreadReadAnchor = remember(
        state.environment?.id,
        activeThread?.id,
        activeThread?.latestRunCompletedAt,
        activeThread?.updatedAt,
    ) {
        val envId = state.environment?.id
        val thread = activeThread
        if (envId != null && thread != null) {
            val serverTs = maxOf(
                com.tajchert.trefoil.ui.parseThreadTimestampMillis(thread.latestRunCompletedAt),
                com.tajchert.trefoil.ui.parseThreadTimestampMillis(thread.updatedAt),
            )
            if (serverTs > 0L) Triple(envId, thread.id, serverTs) else null
        } else {
            null
        }
    }
    LaunchedEffect(threadVisibleOnScreen, activeThreadReadAnchor) {
        if (threadVisibleOnScreen && activeThreadReadAnchor != null) {
            kotlinx.coroutines.delay(300L)
            model.markThreadRead(activeThreadReadAnchor.first, activeThreadReadAnchor.second, activeThreadReadAnchor.third)
        }
    }
    val providerActionBusy by model.providerActionBusy.collectAsState()
    val settingsNotice by model.settingsNotice.collectAsState()
    val peerLinksState by model.peerLinks.state.collectAsState()
    val openedThread by model.openedThread.collectAsState()
    val settingsActions = remember(hideTestFiles, providerActionBusy, settingsNotice, peerLinksState, environments, model) {
        SettingsActions(
            onUpdateAppearance = model::updateAppearance,
            onResetAppearance = model::resetAppearance,
            keepConnected = false,
            onKeepConnectedChange = NoOpBooleanCallback,
            agentNotifications = false,
            onAgentNotificationsChange = NoOpBooleanCallback,
            hideTestFiles = hideTestFiles,
            onHideTestFilesChange = model::setHideTestFiles,
            isDesktop = true,
            onRefreshProviders = model::refreshProviders,
            onUpdateProvider = model::updateProvider,
            onUpdateAllProviders = model::updateAllProviders,
            onUpdateProviderInstance = model::updateProviderInstance,
            onToggleModelFavorite = model::setModelFavorite,
            onToggleModelHidden = model::setModelHidden,
            onUpdateServerSettings = model::updateServerSettings,
            onSetDefaultRuntimeMode = model::setDefaultRuntimeMode,
            onRunStorageCleanup = model::runStorageCleanup,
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
            appVersionLabel = System.getProperty("jpackage.app-version")
                ?.takeIf { it.isNotBlank() }
                ?.let { if (it.startsWith("v")) it else "v$it" }
                ?: "v0.40.1",
        )
    }

    val issuesUi = remember(issueList, issueDetail, issueLinkPending, issueStart, issueLinkNotice, model) {
        IssuesUi(
            issueList, issueDetail, model.issuesController::open, model.issuesController::setQuery, model.issuesController::refresh,
            model.issuesController::loadMore, model.issuesController::retry, model.issueDetailController::open,
            model.issueDetailController::refresh, model.issueDetailController::retry, model.issueDetailController::loadOlderComments,
            model::openIssueThread, model.issuesController::resolveLink, model::linkIssue, model::unlinkIssue, issueLinkPending,
            issueStart, model::startThreadFromIssue, model::replaceIssueStartDraft, model::keepIssueStartDraft, model::cancelIssueStart,
            issueLinkNotice, model::retryIssueLink, model::dismissIssueLinkNotice, onRetryTracker = model.issuesController::retryTracker,
        )
    }
    val changesUi = remember(hideTestFiles, model) { ChangesUi(model::loadTurnDiff, hideTestFiles, model::setHideTestFiles) }
    val pullRequestUi = remember(model) {
        PullRequestUi(
            model::prPanel, model::refreshPullRequest, model::loadPullRequestDiff, model::runPullRequestAction, model::commentOnPullRequest,
            model.pullRequestBusy, model.pullRequestErrors, model::dismissPullRequestError,
            loadFilesViewed = model::loadPullRequestFilesViewed, setFileViewed = model::setPullRequestFileViewed,
            hideViewed = model.hideViewedFiles, onHideViewedChange = model::setHideViewedFiles,
            loadArtifacts = model::loadPullRequestArtifacts,
            loadHtmlArtifact = model::loadPullRequestHtmlArtifact,
        )
    }
    val projectAddUi = remember(addProjectState, model) {
        ProjectAddUi(state = addProjectState, actions = model.addProject)
    }
    val machineEdits = remember(model) {
        MachineEdits(
            rename = model::renameEnvironment,
            setPinned = model::setEnvironmentPinned,
        )
    }
    val composerDraftUi = remember(newThreadDrafts, replyPreviews, draftsLoaded, model) {
        ComposerDraftUi(
            newThreadDrafts + replyPreviews, model::composerDraft, model::updateComposerDraft, model::clearComposerDraft,
            model::discardComposerDraft, model::restoreComposerDraft, model::moveComposerDraft, model::updateComposerDraftText, draftsLoaded,
            updateWithEnv = model::updateComposerDraftWithEnv,
        )
    }
    val composerAttachmentUi = remember(composerAttachmentsMap, attachmentUploading, attachmentUploadProgress, attachmentError, model) {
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
    val sideChatUi = remember(sideChatState, model) {
        SideChatUi(sideChatState.inFlight, sideChatState.result, model::startSideChat, model::consumeSideChatResult, model::deleteSideChat)
    }
    val adoption = remember(handoffState, state.environment?.id, state.selectedThreadId, state.selectedHandoff, state.threads) {
        threadAdoption(handoffState, state)
    }
    val environmentIdentities = remember(environments) { environments.associate { it.id to it.name } }
    val handoffUi = remember(handoffState, environmentIdentities, state.threadHandoffSupported, state.canWriteThreads, state.connection, state.shellLive, adoption, model) {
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
    val canMoveWorkspace = remember(
        workspaceMoves,
        state.threadWorkspaceMovesSupported,
        state.connection,
        state.canWriteThreads,
        state.shellLive,
        state.environment?.id,
        state.selectedThreadId,
        state.selectedHandoff,
        state.threads,
    ) {
        workspaceMoves.allows(state)
    }
    val workspaceUi = remember(workspaceMissing, workspaceMoves, canMoveWorkspace, model) {
        ThreadWorkspaceUi(
            workspaceMissing, canMoveWorkspace, workspaceMoves.sheet, workspaceMoves.busy,
            model.workspaceRecovery::checkAgain, model.workspaceMoves::openSheet, model.workspaceMoves::move, model.workspaceMoves::closeSheet,
        )
    }
    val promptSuggestionUi = remember(dismissedSuggestions, model) { PromptSuggestionUi(dismissedSuggestions, model::dismissPromptSuggestion) }
    val mcpSignInUi = remember(mcpSignInState, state.environment?.id, state.connection, state.canManageProviders, model) {
        mcpSignInUi(mcpSignInState, state, model.mcpSignIn)
    }

    val canDownload = state.connection == ConnectionStatus.Connected && (state.canRead || state.canWrite)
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
    val onOpenDownload = remember(model) {
        { file: com.tajchert.trefoil.downloads.CompletedDownload -> model.openDownloaded(file) }
    }
    val onRevealDownload = remember(model) {
        { file: com.tajchert.trefoil.downloads.CompletedDownload -> model.revealDownloaded(file) }
    }
    val fileDownloadUiObj = remember(state.environment?.id, state.selectedThreadId, canDownload, downloads, model) {
        FileDownloadUi(
            state.environment?.id,
            state.selectedThreadId,
            canDownload,
            downloads,
            onDownloadFile,
            onCancelDownload,
            onOpenDownload,
            onRevealDownload,
            onOpenDownload,
            imageLoader = model.fileDownloads.images,
            htmlLoader = model.fileDownloads.htmlRenders,
        )
    }
    val mergedState = remember(state, notice, working) {
        val effectiveError = notice ?: state.error
        val effectiveBusy = working || state.busy
        if (effectiveError == state.error && effectiveBusy == state.busy) state
        else state.copy(error = effectiveError, busy = effectiveBusy)
    }
    val onThreadShown = remember(model, onThreadVisibleChanged) {
        { shown: Boolean ->
            threadVisibleOnScreen = shown
            onThreadVisibleChanged(shown)
            model.setThreadShown(shown)
        }
    }

    ProvideWindowFold {
        CompositionLocalProvider(
            LocalMcpSignIn provides mcpSignInUi,
            LocalPastedKeys provides pastedKeys,
        ) {
            TrefoilApp(
                onThreadShown = onThreadShown,
                onHtmlPreviewTheme = model::setHtmlPreviewTheme,
                usageOpenRequest = null,
                pairLinkRequest = null,
                openedThread = openedThread,
                onOpenedThreadShown = model::consumeOpenedThread,
                usage = usage,
                issues = issuesUi,
                onOpenUsage = model.usageController::open,
                onUsageRange = model.usageController::selectRange,
                onRefreshUsage = model.usageController::refresh,
                onRetryUsage = model.usageController::retry,
                onAnswerUsageAccess = model.usageController::answerAccess,
                state = mergedState,
                savedEnvironments = environments,
                onPair = model::pair,
                onConnect = model::selectMachine,
                onSelectThread = model::selectThread,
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
                authRejected = authRejected,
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
                onUndoSettlement = model::undoSettlement,
                onLoadActivity = model::loadActivity,
                history = mergedState.threadHistory,
                onLoadEarlierHistory = model::loadEarlierHistory,
                screenViewer = screenViewer,
                onRefreshScreens = model.screenSessions::refresh,
                onOpenScreen = model.screenSessions::open,
                onCloseScreen = model.screenSessions::close,
                isScreenAccessCurrent = model.screenSessions::isCurrent,
                fileDownloadUi = fileDownloadUiObj,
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
                onSshConnect = model::connectSsh,
                sshHostKey = sshHostKey,
                onTrustSsh = model::trustSsh,
                onCancelSsh = model::cancelSsh,
                sshLogin = sshLogin,
                connectionAttempt = connectionAttempt,
                onSshKeyPickerActive = NoOpBooleanCallback,
                machineProbes = machineProbes,
                onAllowLocalNetworkHttp = model::allowLocalNetworkHttp,
                keepConnected = false,
                onKeepConnectedChange = NoOpBooleanCallback,
                agentNotifications = false,
                onAgentNotificationsChange = NoOpBooleanCallback,
                limitOrder = limitOrder,
                onLimitOrderChange = model::setLimitOrder,
                onUpdateThreadGroup = model::updateThreadGroup,
                changes = changesUi,
                pullRequests = pullRequestUi,
                appearance = appearance,
                settingsActions = settingsActions,
                swipeActions = swipeActions,
                onSwipeActionsChange = model::setSwipeActions,
                onThreadWrites = model::writeThreads,
                threadWriteReport = threadWriteReport,
                onDismissThreadWriteReport = model::dismissThreadWriteReport,
                workspaceFiles = model.workspaceFiles,
                pullRequestList = model.pullRequestList,
                projectAdd = projectAddUi,
                machineEdits = machineEdits,
            )
            if (mcpSettingsState.environmentId != null) {
                val mcpMachine = state.environment?.name
                    ?: environments.firstOrNull { it.id == mcpSettingsState.environmentId }?.name
                    ?: ""
                val mcpActions = remember(model) {
                    McpSettingsActions(
                        onRefresh = model.mcpSettings::refresh,
                        onServer = model.mcpSettings::setServer,
                        onAgentServer = model.mcpSettings::setAgentServer,
                        onClose = model.mcpSettings::close,
                    )
                }
                McpSettingsSheet(
                    view = mcpSettingsState,
                    machine = mcpMachine,
                    access = mcpSettingsAccess(state),
                    actions = mcpActions,
                )
            }
        }
    }
}

@Composable
private fun DesktopDropFilesOverlay() {
    val c = Tf.colors
    val dashColor = remember(c.accent) { c.accent.copy(alpha = 0.72f) }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg.copy(alpha = 0.52f))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = DropOverlayCardShape,
            color = c.sheet.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
            shadowElevation = 6.dp,
            modifier = Modifier
                .clip(DropOverlayCardShape)
                .drawWithContent {
                    drawContent()
                    val strokePx = 1.5.dp.toPx()
                    val radiusPx = 18.dp.toPx()
                    drawRoundRect(
                        color = dashColor,
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(
                            width = strokePx,
                            pathEffect = dashEffect,
                        ),
                    )
                },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 36.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = TfIcons.Attach,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier.size(28.dp),
                )
                Text(
                    text = tr("Drop files to attach", "松手添加文件为附件"),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                )
            }
        }
    }
}
