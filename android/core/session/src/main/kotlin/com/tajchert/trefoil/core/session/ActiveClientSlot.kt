package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * Foreground active [T3Client] slot implementing [TrefoilClient] as a transparent proxy.
 *
 * Allows 0ms hot-swapping [LiveClientHandle] instances with [MultiMachineInboxController] while
 * every coordinator (`FileDownloadCoordinator`, `PortForwardCoordinator`, `ScreenSessionCoordinator`,
 * `HandoffController`, `McpSignInController`, `WorkspaceRecoveryController`, `WorkspaceMoveController`,
 * `MutationTrackingClient`, `UsageWidgetSync`, etc.) automatically follows the swapped active client
 * and observes one continuous [state] flow.
 */
class ActiveClientSlot(
    private val parentScope: CoroutineScope,
    private val createClient: (CoroutineScope) -> T3Client,
) : TrefoilClient {
    private val lock = Any()
    @OptIn(ExperimentalCoroutinesApi::class)
    private val forwardDispatcher = Dispatchers.Default.limitedParallelism(1)
    private var currentHandle: LiveClientHandle = newFreshHandle()
    private var bindGeneration: Long = 0L
    private var closed: Boolean = false
    private val forwardJobs = mutableListOf<Job>()

    private val _state = MutableStateFlow(currentHandle.client.state.value)
    override val state: StateFlow<ClientState> = _state.asStateFlow()

    private val activeClient = MutableStateFlow<T3Client?>(currentHandle.client)

    private val _serverMaintenance = MutableStateFlow(currentHandle.client.serverMaintenance.value)
    override val serverMaintenance: StateFlow<ServerMaintenance?> = _serverMaintenance.asStateFlow()

    private val _threadSnapshotUpdated = MutableSharedFlow<Pair<String, String>>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val threadSnapshotUpdated: SharedFlow<Pair<String, String>> = _threadSnapshotUpdated.asSharedFlow()

    private val _shellCheckpointed = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val shellCheckpointed: SharedFlow<String> = _shellCheckpointed.asSharedFlow()

    private val _routeHints = MutableSharedFlow<RouteHints>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val routeHints: SharedFlow<RouteHints> = _routeHints.asSharedFlow()

    val client: T3Client get() = synchronized(lock) { currentHandle.client }
    val handle: LiveClientHandle get() = synchronized(lock) { currentHandle }

    init {
        val initialJobs = synchronized(lock) {
            val gen = ++bindGeneration
            createForwardersLocked(currentHandle, gen).also { forwardJobs.addAll(it) }
        }
        initialJobs.forEach { it.start() }
    }

    fun newFreshHandle(): LiveClientHandle {
        val childScope = CoroutineScope(parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job]))
        return LiveClientHandle(client = createClient(childScope), scope = childScope)
    }

    /**
     * Atomically replaces the active foreground handle with [next], synchronously publishes its
     * current [ClientState], rewires all event forwarders, and returns the previous handle so the
     * caller can park it into [MultiMachineInboxController] or close it.
     */
    fun swap(next: LiveClientHandle): LiveClientHandle {
        val (previous, oldJobs, newJobs) = synchronized(lock) {
            val prev = currentHandle
            currentHandle = next
            val gen = ++bindGeneration
            val old = forwardJobs.toList()
            forwardJobs.clear()
            _state.value = next.client.state.value
            _serverMaintenance.value = next.client.serverMaintenance.value
            activeClient.value = if (closed) null else next.client
            val created = if (closed) emptyList() else createForwardersLocked(next, gen)
            forwardJobs.addAll(created)
            Triple(prev, old, created)
        }
        oldJobs.forEach { it.cancel() }
        newJobs.forEach { it.start() }
        return previous
    }

    /**
     * Creates LAZY forwarder jobs on a serialized dispatcher (never [Dispatchers.Unconfined]) so
     * [T3Client] emissions under `lifecycleLock` never synchronously re-enter [lock] (preventing
     * AB-BA lock inversion), and every emission checks [bindGeneration] under [lock] before writing.
     * Caller holds [lock].
     */
    private fun createForwardersLocked(target: LiveClientHandle, gen: Long): List<Job> = listOf(
        parentScope.launch(forwardDispatcher, start = CoroutineStart.LAZY) {
            target.client.state.collect { st ->
                synchronized(lock) {
                    if (!closed && bindGeneration == gen && currentHandle === target) {
                        _state.value = st
                    }
                }
            }
        },
        parentScope.launch(forwardDispatcher, start = CoroutineStart.LAZY) {
            target.client.serverMaintenance.collect { maintenance ->
                synchronized(lock) {
                    if (!closed && bindGeneration == gen && currentHandle === target) {
                        _serverMaintenance.value = maintenance
                    }
                }
            }
        },
        parentScope.launch(forwardDispatcher, start = CoroutineStart.LAZY) {
            target.client.threadSnapshotUpdated.collect { event ->
                synchronized(lock) {
                    if (!closed && bindGeneration == gen && currentHandle === target) {
                        _threadSnapshotUpdated.tryEmit(event)
                    }
                }
            }
        },
        parentScope.launch(forwardDispatcher, start = CoroutineStart.LAZY) {
            target.client.shellCheckpointed.collect { envId ->
                synchronized(lock) {
                    if (!closed && bindGeneration == gen && currentHandle === target) {
                        _shellCheckpointed.tryEmit(envId)
                    }
                }
            }
        },
        parentScope.launch(forwardDispatcher, start = CoroutineStart.LAZY) {
            target.client.routeHints.collect { hints ->
                synchronized(lock) {
                    if (!closed && bindGeneration == gen && currentHandle === target) {
                        _routeHints.tryEmit(hints)
                    }
                }
            }
        },
    )

    // ---- TrefoilClient transparent delegation ----

    override suspend fun checkServerRelease(environmentId: String) = client.checkServerRelease(environmentId)
    override suspend fun serverLifecycleReady(environmentId: String, timeoutMillis: Long) =
        client.serverLifecycleReady(environmentId, timeoutMillis)
    override suspend fun updateServer(
        environmentId: String,
        targetVersion: String,
        targetDatabaseMigration: Int?,
        onStage: (ServerUpdateStage) -> Unit,
    ) = client.updateServer(environmentId, targetVersion, targetDatabaseMigration, onStage)
    override suspend fun updateProvider(environmentId: String, driver: String, instanceId: String, targetVersion: String?) =
        client.updateProvider(environmentId, driver, instanceId, targetVersion)
    override suspend fun pair(pairingUrl: String, name: String, allowInsecureHttp: Boolean) =
        client.pair(pairingUrl, name, allowInsecureHttp)
    override suspend fun connect(environment: SavedEnvironment) = client.connect(environment)
    override suspend fun connect(environment: SavedEnvironment, routes: List<EnvironmentRoute>) = client.connect(environment, routes)
    override suspend fun preflight(environmentId: String, route: EnvironmentRoute, allowInsecureHttp: Boolean, timeoutMillis: Long) =
        client.preflight(environmentId, route, allowInsecureHttp, timeoutMillis)
    override fun isIdleForRouteSwitch() = client.isIdleForRouteSwitch()
    override suspend fun verifyLink(timeoutMillis: Long) = client.verifyLink(timeoutMillis)
    override suspend fun verifyResumedLink(timeoutMillis: Long) = client.verifyResumedLink(timeoutMillis)
    override suspend fun disconnect() = client.disconnect()
    override fun trySelectCachedThread(threadId: String): Boolean {
        val target = synchronized(lock) {
            if (closed) return false
            currentHandle
        }
        val selected = target.client.trySelectCachedThread(threadId)
        if (selected) {
            synchronized(lock) {
                if (!closed && currentHandle === target) {
                    _state.value = target.client.state.value
                }
            }
        }
        return selected
    }
    override suspend fun selectThread(threadId: String) = client.selectThread(threadId)
    override suspend fun selectThreadIn(environmentId: String, threadId: String) = client.selectThreadIn(environmentId, threadId)
    override fun setThreadViewing(viewing: Boolean) = client.setThreadViewing(viewing)
    override fun setAppForeground(foreground: Boolean) = client.setAppForeground(foreground)
    override fun setHtmlPreviewTheme(theme: HtmlPreviewTheme?) = client.setHtmlPreviewTheme(theme)
    override suspend fun refreshThreads() = client.refreshThreads()
    override suspend fun resyncThreads() = client.resyncThreads()
    override suspend fun loadOlderSettledThreads(projectId: String?) = client.loadOlderSettledThreads(projectId)
    override suspend fun loadArchivedThreads(force: Boolean) = client.loadArchivedThreads(force)
    override suspend fun refreshScreens() = client.refreshScreens()
    override suspend fun screenAccess(target: ScreenTarget) = client.screenAccess(target)
    override fun isScreenAccessCurrent(access: ScreenAccess) = client.isScreenAccessCurrent(access)
    override suspend fun startPortForward(remotePort: Int) = client.startPortForward(remotePort)
    override suspend fun stopPortForward(remotePort: Int) = client.stopPortForward(remotePort)
    override suspend fun loadActivity(itemId: String) = client.loadActivity(itemId)
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun commandOutput(target: CommandOutputTarget): Flow<CommandOutput> =
        activeClient.flatMapLatest { active -> active?.commandOutput(target) ?: emptyFlow() }
    override suspend fun loadEarlierHistory() = client.loadEarlierHistory()
    override suspend fun downloadFile(reference: RemoteFileReference, output: OutputStream, environmentId: String, threadId: String, onProgress: (FileDownloadProgress) -> Unit) =
        client.downloadFile(reference, output, environmentId, threadId, onProgress)
    override suspend fun uploadAttachment(spec: AttachmentUploadSpec, openInput: () -> InputStream, environmentId: String, threadId: String?, onProgress: (AttachmentUploadProgress) -> Unit) =
        client.uploadAttachment(spec, openInput, environmentId, threadId, onProgress)
    override suspend fun discardAttachment(attachmentId: String, environmentId: String) = client.discardAttachment(attachmentId, environmentId)
    override suspend fun sendMessage(text: String) = client.sendMessage(text)
    override suspend fun sendMessage(text: String, attachments: List<UploadedAttachment>, freshContext: Boolean) =
        client.sendMessage(text, attachments, freshContext)
    override suspend fun sendMessage(text: String, mode: FollowUpMode) = client.sendMessage(text, mode)
    override suspend fun sendMessage(text: String, mode: FollowUpMode, attachments: List<UploadedAttachment>, freshContext: Boolean) =
        client.sendMessage(text, mode, attachments, freshContext)
    override suspend fun stopThread() = client.stopThread()
    override fun observeCommandOutput(threadId: String, itemId: String): Flow<LiveCommandOutput> = client.observeCommandOutput(threadId, itemId)
    override suspend fun forceStopThread(threadId: String, runId: String?) = client.forceStopThread(threadId, runId)
    override suspend fun cancelQueuedMessage(runId: String) = client.cancelQueuedMessage(runId)
    override suspend fun editQueuedMessage(runId: String, newText: String) = client.editQueuedMessage(runId, newText)
    override suspend fun steerQueuedMessage(runId: String) = client.steerQueuedMessage(runId)
    override suspend fun reorderQueuedMessage(runId: String, beforeRunId: String?) = client.reorderQueuedMessage(runId, beforeRunId)
    override suspend fun resumeQueue() = client.resumeQueue()
    override suspend fun resumeQueue(target: ThreadTarget) = client.resumeQueue(target)
    override suspend fun resumeThread(target: ThreadTarget, runId: String) = client.resumeThread(target, runId)
    override suspend fun stopSubagent(subagentId: String) = client.stopSubagent(subagentId)
    override suspend fun respond(requestId: String, decision: String, answers: Map<String, List<String>>) = client.respond(requestId, decision, answers)
    override suspend fun respond(requestId: String, decision: String, answers: Map<String, List<String>>, feedback: String?) =
        client.respond(requestId, decision, answers, feedback)
    override suspend fun answer(requestId: String, answers: Map<String, List<String>>, customAnswers: Map<String, String>) =
        client.answer(requestId, answers, customAnswers)
    override suspend fun dismissUserInput(requestId: String) = client.dismissUserInput(requestId)
    override suspend fun respondChildApproval(childThreadId: String, requestId: String, decision: String, feedback: String?) =
        client.respondChildApproval(childThreadId, requestId, decision, feedback)
    override suspend fun launchThread(draft: ThreadDraft, firstMessage: String) = client.launchThread(draft, firstMessage)
    override suspend fun launchThread(draft: ThreadDraft, firstMessage: String, attachments: List<UploadedAttachment>) =
        client.launchThread(draft, firstMessage, attachments)
    override suspend fun setRuntimeMode(mode: RuntimeMode) = client.setRuntimeMode(mode)
    override suspend fun setInteractionMode(mode: String) = client.setInteractionMode(mode)
    override suspend fun approveProposedPlan(planId: String?, planMarkdown: String) = client.approveProposedPlan(planId, planMarkdown)
    override suspend fun answerSecretRequest(threadId: String, turnItemId: String, answer: SecretRequestAnswer) =
        client.answerSecretRequest(threadId, turnItemId, answer)
    override suspend fun answerSecretRequest(environmentId: String, threadId: String, itemId: String, answer: SecretRequestAnswer) =
        client.answerSecretRequest(environmentId, threadId, itemId, answer)
    override suspend fun storePastedSecret(environmentId: String, threadId: String, value: String) =
        client.storePastedSecret(environmentId, threadId, value)
    override suspend fun answerLinkRequest(threadId: String, turnItemId: String, answer: LinkRequestAnswer) =
        client.answerLinkRequest(threadId, turnItemId, answer)
    override suspend fun listPeerLinks() = client.listPeerLinks()
    override suspend fun createPeerLink(request: PeerLinkCreateRequest) = client.createPeerLink(request)
    override suspend fun removePeerLink(environmentId: String) = client.removePeerLink(environmentId)
    override suspend fun mintPeerPairingCode(access: PeerLinkAccess) = client.mintPeerPairingCode(access)
    override suspend fun answerFeedbackRequest(threadId: String, turnItemId: String, send: Boolean, includeConversation: Boolean) =
        client.answerFeedbackRequest(threadId, turnItemId, send, includeConversation)
    override suspend fun answerFeedbackRequest(environmentId: String, threadId: String, itemId: String, send: Boolean, includeConversation: Boolean) =
        client.answerFeedbackRequest(environmentId, threadId, itemId, send, includeConversation)
    override suspend fun setModel(model: ModelOption) = client.setModel(model)
    override suspend fun setModelOption(id: String, value: Any) = client.setModelOption(id, value)
    override suspend fun setModelFavorite(key: ModelKey, favorite: Boolean) = client.setModelFavorite(key, favorite)
    override suspend fun refreshProviders(refreshModels: Boolean, reloadSecrets: Boolean, instanceId: String?) =
        client.refreshProviders(refreshModels, reloadSecrets, instanceId)
    override suspend fun updateProvider(driver: String, instanceId: String?, targetVersion: String?) =
        client.updateProvider(driver, instanceId, targetVersion)
    override suspend fun checkServerUpdate(spec: String) = client.checkServerUpdate(spec)
    override suspend fun updateServer(targetVersion: String, targetDatabaseMigration: Int?) =
        client.updateServer(targetVersion, targetDatabaseMigration)
    override suspend fun updateServerSettings(patch: Map<String, Any?>) = client.updateServerSettings(patch)
    override suspend fun updateThreadGroup(groupId: String, name: String, icon: ThreadGroupIcon?) =
        client.updateThreadGroup(groupId, name, icon)
    override suspend fun updateProviderInstance(instanceId: String, displayName: String?, accentColor: String?, enabled: Boolean?) =
        client.updateProviderInstance(instanceId, displayName, accentColor, enabled)
    override suspend fun setModelHidden(key: ModelKey, hidden: Boolean) = client.setModelHidden(key, hidden)
    override suspend fun runStorageCleanup() = client.runStorageCleanup()
    override suspend fun usageReport(range: UsageRange, timeZone: String, awaitRefresh: Boolean) =
        client.usageReport(range, timeZone, awaitRefresh)
    override suspend fun refreshUsageLimits(automatic: Boolean) = client.refreshUsageLimits(automatic)
    override suspend fun answerUsageAccess(answers: List<UsageAccessAnswer>) = client.answerUsageAccess(answers)
    override suspend fun openInspector(threadId: String) = client.openInspector(threadId)
    override fun closeInspector() = client.closeInspector()
    override suspend fun startSideChat(question: String) = client.startSideChat(question)
    override suspend fun forkThread(runId: String?) = client.forkThread(runId)
    override suspend fun forkThread(source: ThreadTarget, point: ThreadForkPoint) = client.forkThread(source, point)
    override suspend fun handoffOptions(threadId: String) = client.handoffOptions(threadId)
    override suspend fun startHandoff(threadId: String, environmentId: String, projectId: String?, turnItemId: String?) =
        client.startHandoff(threadId, environmentId, projectId, turnItemId)
    override suspend fun cancelHandoff(threadId: String, turnItemId: String?, handoffId: String?) =
        client.cancelHandoff(threadId, turnItemId, handoffId)
    override suspend fun adoptHandoff(environmentId: String, threadId: String) = client.adoptHandoff(environmentId, threadId)
    override suspend fun moveThreadWorkspace(environmentId: String, threadId: String, target: ThreadWorkspaceTarget) =
        client.moveThreadWorkspace(environmentId, threadId, target)
    override suspend fun checkWorkspacePath(environmentId: String, path: String) = client.checkWorkspacePath(environmentId, path)
    override suspend fun discoverSourceControl(environmentId: String) = client.discoverSourceControl(environmentId)
    override suspend fun lookupRepository(environmentId: String, provider: String, repository: String) =
        client.lookupRepository(environmentId, provider, repository)
    override suspend fun browseDirectories(environmentId: String, partialPath: String) =
        client.browseDirectories(environmentId, partialPath)
    override suspend fun addLocalProject(environmentId: String, path: String) = client.addLocalProject(environmentId, path)
    override suspend fun createNewProject(environmentId: String, name: String) = client.createNewProject(environmentId, name)
    override suspend fun startProjectClone(
        environmentId: String,
        remoteUrl: String,
        destinationPath: String,
        title: String,
        repository: RepositoryInfo?,
    ) = client.startProjectClone(environmentId, remoteUrl, destinationPath, title, repository)
    override suspend fun cancelProjectClone(environmentId: String, projectId: String) =
        client.cancelProjectClone(environmentId, projectId)
    override suspend fun retryProjectClone(environmentId: String, projectId: String) =
        client.retryProjectClone(environmentId, projectId)
    override suspend fun removeProject(environmentId: String, projectId: String) = client.removeProject(environmentId, projectId)
    override suspend fun awaitProject(environmentId: String, projectId: String, timeoutMillis: Long) =
        client.awaitProject(environmentId, projectId, timeoutMillis)
    override suspend fun listWorkspaceEntries(environmentId: String, cwd: String, directoryPath: String) =
        client.listWorkspaceEntries(environmentId, cwd, directoryPath)
    override suspend fun searchWorkspaceEntries(environmentId: String, cwd: String, query: String, limit: Int) =
        client.searchWorkspaceEntries(environmentId, cwd, query, limit)
    override suspend fun readWorkspaceFile(environmentId: String, cwd: String, relativePath: String) =
        client.readWorkspaceFile(environmentId, cwd, relativePath)
    override suspend fun startMcpSignIn(environmentId: String, target: McpSignInTarget) = client.startMcpSignIn(environmentId, target)
    override suspend fun completeMcpSignIn(environmentId: String, target: McpSignInTarget, callbackUrl: String) =
        client.completeMcpSignIn(environmentId, target, callbackUrl)
    override suspend fun readMcpSettings(environmentId: String) = client.readMcpSettings(environmentId)
    override suspend fun setMcpServerEnabled(environmentId: String, name: String, enabled: Boolean) =
        client.setMcpServerEnabled(environmentId, name, enabled)
    override suspend fun setAgentMcpServerOff(environmentId: String, name: String, off: Boolean) =
        client.setAgentMcpServerOff(environmentId, name, off)
    suspend fun setMcpServerEager(environmentId: String, name: String, eager: Boolean) =
        client.setMcpServerEager(environmentId, name, eager)
    override suspend fun loadTurnDiff(turnCount: Int) = client.loadTurnDiff(turnCount)
    override fun prPanel(key: PullRequestKey) = client.prPanel(key)
    override suspend fun refreshPullRequest(key: PullRequestKey) = client.refreshPullRequest(key)
    override suspend fun loadPullRequestDiff(key: PullRequestKey, cursor: String?) = client.loadPullRequestDiff(key, cursor)
    override suspend fun pullRequestFilesViewed(key: PullRequestKey) = client.pullRequestFilesViewed(key)
    override suspend fun setPullRequestFileViewed(key: PullRequestKey, path: String, viewed: Boolean) =
        client.setPullRequestFileViewed(key, path, viewed)
    override suspend fun runPullRequestAction(key: PullRequestKey, action: PrAction, mergeMethod: PrMergeMethod?) =
        client.runPullRequestAction(key, action, mergeMethod)
    override suspend fun commentOnPullRequest(key: PullRequestKey, body: String) = client.commentOnPullRequest(key, body)
    override suspend fun pullRequestList(query: PrListQuery, cursors: Map<String, String>?, limit: Int) =
        client.pullRequestList(query, cursors, limit)
    override suspend fun resolvePullRequestLink(link: PrLink) = client.resolvePullRequestLink(link)
    override suspend fun pullRequestArtifacts(key: PullRequestKey, page: Int, headSha: String?) =
        client.pullRequestArtifacts(key, page, headSha)
    override suspend fun pullRequestHtmlArtifact(key: PullRequestKey, number: Int, updatedAt: String, page: Int, headSha: String?) =
        client.pullRequestHtmlArtifact(key, number, updatedAt, page, headSha)
    override suspend fun issuesList(query: IssueQuery, cursors: Map<String, String>?, limit: Int, refresh: Boolean) =
        client.issuesList(query, cursors, limit, refresh)
    override suspend fun issueDetail(ref: IssueRef) = client.issueDetail(ref)
    override suspend fun issueDetailRefreshed(ref: IssueRef) = client.issueDetailRefreshed(ref)
    override suspend fun issueComments(ref: IssueRef, cursor: String) = client.issueComments(ref, cursor)
    override suspend fun issueLinkedThreads(key: IssueKey) = client.issueLinkedThreads(key)
    override suspend fun linkIssue(target: ThreadTarget, link: ThreadIssueLink) = client.linkIssue(target, link)
    override suspend fun unlinkIssue(target: ThreadTarget, key: IssueKey) = client.unlinkIssue(target, key)
    override suspend fun reconnect() = client.reconnect()

    override fun close() {
        val (oldJobs, h) = synchronized(lock) {
            closed = true
            bindGeneration++
            activeClient.value = null
            val old = forwardJobs.toList()
            forwardJobs.clear()
            old to currentHandle
        }
        oldJobs.forEach { it.cancel() }
        h.close()
    }
}
