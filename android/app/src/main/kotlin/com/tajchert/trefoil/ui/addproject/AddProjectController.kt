/* Add project flow adapted from T3 Code mobile `AddProjectScreen` and `ProjectCloneBanner` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.addproject

import com.tajchert.trefoil.core.model.AddProjectRules
import com.tajchert.trefoil.core.model.BrowseResult
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ClonePhase
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.CreatedProject
import com.tajchert.trefoil.core.model.ProjectCreationNotSent
import com.tajchert.trefoil.core.model.ProjectCreationRefused
import com.tajchert.trefoil.core.model.ProjectCreationUncertain
import com.tajchert.trefoil.core.model.RepositoryInfo
import com.tajchert.trefoil.core.model.RepositoryKeys
import com.tajchert.trefoil.core.model.SourceControlProvider
import com.tajchert.trefoil.core.model.TrefoilClient
import com.tajchert.trefoil.ui.l10n
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AddProjectStep { Source, Repository, Destination, LocalFolder, NewProject }

/** 可用于克隆的源码托管提供方；[failed] 表示探测未响应，此时不展示提供方行。 */
data class AddProjectProviders(
    val loading: Boolean = false,
    val providers: List<SourceControlProvider> = emptyList(),
    val failed: Boolean = false,
)

/** [directory] 对应的目录浏览结果；新请求会覆盖旧结果。 */
data class AddProjectBrowse(
    val directory: String = "",
    val loading: Boolean = false,
    val result: BrowseResult? = null,
    val error: String? = null,
)

/**
 * [environmentId] 上的一次「添加项目」弹窗会话；[id] 每次打开唯一，避免异步结果落到后续弹窗。
 * [creating] 为写入进行中；[settled] 为结果已不确定或尚未同步到列表，此时不再允许重发写入。
 */
data class AddProjectFlow(
    val id: String,
    val environmentId: String,
    val step: AddProjectStep = AddProjectStep.Source,
    val providers: AddProjectProviders = AddProjectProviders(),
    /** 克隆所选提供方 kind；纯 Git URL 为 null。 */
    val providerKind: String? = null,
    val repositoryInput: String = "",
    val lookingUp: Boolean = false,
    val remoteUrl: String = "",
    val repository: RepositoryInfo? = null,
    val browse: AddProjectBrowse = AddProjectBrowse(),
    val creating: Boolean = false,
    val settled: Boolean = false,
    val error: String? = null,
    /** 待克隆仓库已存在于当前环境时，不再直接克隆，转为提示打开已有项目。 */
    val alreadyAdded: AlreadyAddedProject? = null,
    /** 用户明确选择忽略 [alreadyAdded] 继续克隆；下次重新查询时会重置。 */
    val allowDuplicate: Boolean = false,
)

/** `repositoryIdentity.canonicalKey` 与待克隆仓库匹配的已有项目。 */
data class AlreadyAddedProject(val projectId: String, val title: String)

/** 已同步到列表并准备在新对话草稿中打开的新建项目。 */
data class AddedProject(val environmentId: String, val projectId: String)

/** 克隆横幅操作状态；[error] 仅在克隆仍处于 [phase] 时展示。 */
data class CloneActionState(val busy: Boolean = false, val error: String? = null, val phase: ClonePhase? = null)

/** [writing] 记录正在执行项目写入的环境，完成前禁止并发发起第二次写入。 */
data class AddProjectState(
    val flow: AddProjectFlow? = null,
    val added: AddedProject? = null,
    val clones: Map<String, CloneActionState> = emptyMap(),
    val writing: Set<String> = emptySet(),
)

/** 克隆操作状态键：项目 ID 仅在同一环境内唯一。 */
internal fun cloneActionKey(environmentId: String?, projectId: String): String = "$environmentId\u0000$projectId"

/** 添加项目界面可调用的动作接口；默认空实现便于单独预览。 */
interface AddProjectActions {
    fun open() {}
    fun close(flowId: String) {}
    fun back(flowId: String) {}
    fun chooseNewProject(flowId: String) {}
    fun chooseLocalFolder(flowId: String) {}
    /** [providerKind] 为 null 时从 Git URL 克隆。 */
    fun chooseClone(flowId: String, providerKind: String?) {}
    fun reloadProviders(flowId: String) {}
    /** 仓库输入变化：取消进行中的查询。 */
    fun editRepository(flowId: String) {}
    fun lookup(flowId: String, input: String) {}
    fun browse(flowId: String, directory: String) {}
    fun clone(flowId: String, destination: String) {}
    /** 打开 [AddProjectFlow.alreadyAdded] 对应的已有项目，而不是重复克隆。 */
    fun openAlreadyAdded(flowId: String) {}
    /** 忽略 [AddProjectFlow.alreadyAdded] 继续克隆（例如第二份检出）。 */
    fun cloneAnyway(flowId: String) {}
    fun addFolder(flowId: String, path: String) {}
    fun createProject(flowId: String, name: String) {}
    fun consumeAdded() {}
    fun cancelClone(environmentId: String, projectId: String) {}
    fun retryClone(environmentId: String, projectId: String) {}
    fun removeProject(environmentId: String, projectId: String) {}
}

/** 界面接收的添加项目状态与动作；[actions] 为 null 时隐藏入口与横幅控制按钮。 */
data class ProjectAddUi(val state: AddProjectState = AddProjectState(), val actions: AddProjectActions? = null)

internal val ADD_PROJECT_UNKNOWN: String
    get() = l10n(
        "The project may or may not have been created. Check the project list before trying again.",
        "无法确认项目是否已创建，请先检查项目列表后再试。",
    )
internal val ADD_PROJECT_NOT_SENT: String
    get() = l10n(
        "Not sent. Reconnect and try again.",
        "请求未发送，请重新连接后再试。",
    )
internal val ADD_PROJECT_UNAVAILABLE: String
    get() = l10n(
        "Adding a project is unavailable right now. Reconnect and try again.",
        "当前无法添加项目，请重新连接后再试。",
    )
internal val ADD_PROJECT_BUSY: String
    get() = l10n(
        "Another project is still being added.",
        "另一个项目仍在添加中，请稍候。",
    )
internal val ADD_PROJECT_NOT_ARRIVED: String
    get() = l10n(
        "The project was created but has not reached this device yet. It will appear in the project list once the connection catches up.",
        "项目已创建，但尚未同步到此设备；连接同步完成后将自动出现在项目列表中。",
    )
internal val CLONE_ACTION_UNKNOWN: String
    get() = l10n(
        "That may or may not have happened. Check the project before trying again.",
        "无法确认操作是否生效，请先查看项目状态后再试。",
    )
internal val CLONE_ACTION_IGNORED: String
    get() = l10n(
        "Nothing changed. The clone may have already moved on.",
        "状态未变化，克隆任务可能已进入下一阶段。",
    )

/** 不确定写入结果时，跨重连只读轮询目标项目 ID 的最长时长。 */
internal const val ADD_PROJECT_RECONCILE_MILLIS = 10 * 60_000L

private sealed interface Sent {
    data class Created(val project: CreatedProject) : Sent
}

/** 未返回结果的写入结束状态：[mayExist] 表示服务端可能已生效，[projectId] 用于只读对账。 */
private data class Failure(val message: String, val mayExist: Boolean, val projectId: String? = null)

/**
 * 在当前连接的环境上添加项目：本地已有文件夹、按名称新建仓库、或克隆远程仓库。
 * 所有写入都通过 [track] 单次发送且绝不自动重放。弹窗打开期间同步到达的项目通过 [AddProjectState.added] 抛出，
 * 关闭后才到达的结果通过 [notify] 提示。
 */
class AddProjectController(
    private val scope: CoroutineScope,
    private val client: TrefoilClient,
    private val track: suspend (suspend () -> Unit) -> Unit = { it() },
    private val notify: (String) -> Unit = {},
    private val newFlowId: () -> String = { UUID.randomUUID().toString() },
) : AddProjectActions {
    private val _state = MutableStateFlow(AddProjectState())
    val state: StateFlow<AddProjectState> = _state.asStateFlow()
    private var discovery: Job? = null
    private var lookupJob: Job? = null
    private var browseJob: Job? = null

    init {
        scope.launch {
            client.state.collect { current ->
                // 切换机器时，当前弹窗选项不再适用；进行中的写入继续执行并通过 notify 汇报。
                val flow = _state.value.flow
                if (flow != null && flow.environmentId != current.environment?.id) {
                    dropReads()
                    _state.update { if (it.flow?.id == flow.id) it.copy(flow = null) else it }
                }
            }
        }
    }

    override fun open() {
        val current = client.state.value
        val environmentId = current.environment?.id ?: return
        if (!current.canCreateProjects) return
        dropReads()
        val id = newFlowId()
        _state.update { it.copy(flow = AddProjectFlow(id, environmentId), added = null) }
        reloadProviders(id)
    }

    override fun close(flowId: String) {
        if (_state.value.flow?.id != flowId) return
        dropReads()
        _state.update { if (it.flow?.id == flowId) it.copy(flow = null) else it }
    }

    override fun back(flowId: String) {
        val flow = flow(flowId)?.takeIf { !it.creating && !it.settled } ?: return
        val previous = when (flow.step) {
            AddProjectStep.Source -> return
            AddProjectStep.Destination -> AddProjectStep.Repository
            else -> AddProjectStep.Source
        }
        lookupJob?.cancel()
        browseJob?.cancel()
        edit(flowId) { it.copy(step = previous, lookingUp = false, browse = AddProjectBrowse(), error = null) }
    }

    override fun chooseNewProject(flowId: String) {
        if (client.state.value.addProjectConfig?.newProjectsRoot == null) return
        enter(flowId) { it.copy(step = AddProjectStep.NewProject) }
    }

    override fun chooseLocalFolder(flowId: String) = enter(flowId) { it.copy(step = AddProjectStep.LocalFolder) }

    override fun chooseClone(flowId: String, providerKind: String?) {
        if (!client.state.value.canCloneProjects) return
        enter(flowId) {
            val same = it.providerKind == providerKind
            // 切换到另一来源时清空上次输入和重复项目检测结果。
            it.copy(
                step = AddProjectStep.Repository,
                providerKind = providerKind,
                repositoryInput = if (same) it.repositoryInput else "",
                alreadyAdded = it.alreadyAdded.takeIf { _ -> same },
            )
        }
    }

    private fun enter(flowId: String, change: (AddProjectFlow) -> AddProjectFlow) {
        if (flow(flowId)?.step != AddProjectStep.Source) return
        edit(flowId) { change(it).copy(browse = AddProjectBrowse(), error = null) }
    }

    override fun reloadProviders(flowId: String) {
        val flow = flow(flowId) ?: return
        val current = client.state.value
        if (current.addProjectConfig?.cloneSupported != true || current.connection != ConnectionStatus.Connected) return
        discovery?.cancel()
        edit(flowId) { it.copy(providers = it.providers.copy(loading = true, failed = false)) }
        discovery = scope.launch {
            val found = try {
                client.discoverSourceControl(flow.environmentId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            edit(flowId) { it.copy(providers = AddProjectProviders(providers = found.orEmpty(), failed = found == null)) }
        }
    }

    override fun editRepository(flowId: String) {
        lookupJob?.cancel()
        edit(flowId) {
            if (it.lookingUp || it.error != null || it.alreadyAdded != null) {
                it.copy(lookingUp = false, error = null, alreadyAdded = null)
            } else {
                it
            }
        }
    }

    /** 查找 [environmentId] 中已绑定同一仓库（`repositoryKeyFromRemote`）的非临时项目。 */
    private fun alreadyAdded(environmentId: String, remoteUrl: String): AlreadyAddedProject? {
        val current = client.state.value.takeIf { it.environment?.id == environmentId } ?: return null
        val key = RepositoryKeys.fromRemote(remoteUrl)
        return current.projects
            .firstOrNull { !it.isScratch && it.repositoryKey?.trim()?.lowercase() == key }
            ?.let { AlreadyAddedProject(it.id, it.title) }
    }

    override fun cloneAnyway(flowId: String) = edit(flowId) {
        if (it.step != AddProjectStep.Repository || it.alreadyAdded == null) it
        else it.copy(step = AddProjectStep.Destination, alreadyAdded = null, allowDuplicate = true, browse = AddProjectBrowse(), error = null)
    }

    override fun openAlreadyAdded(flowId: String) {
        val flow = flow(flowId)?.takeIf { !it.creating && !it.settled } ?: return
        val existing = flow.alreadyAdded ?: return
        if (client.state.value.projects.none { it.id == existing.projectId }) {
            edit(flowId) { it.copy(alreadyAdded = null) }
            return
        }
        show(flowId, flow.environmentId, existing.projectId, message = null)
    }

    override fun lookup(flowId: String, input: String) {
        val flow = flow(flowId)?.takeIf { it.step == AddProjectStep.Repository && !it.lookingUp } ?: return
        val value = input.trim()
        if (value.isEmpty()) return
        val kind = flow.providerKind
        // 界面输入框中剔除 URL 凭据；待克隆的 remoteUrl 保留用户粘贴原值，以便再次提交时仍可用。
        val shown = AddProjectRules.withoutCredentials(value)
        if (kind == null) {
            val url = flow.remoteUrl.takeIf { it.isNotEmpty() && value == AddProjectRules.withoutCredentials(it) }
                ?: AddProjectRules.normalizePastedCloneUrl(value)
            val existing = alreadyAdded(flow.environmentId, url)
            edit(flowId) {
                val next = it.copy(
                    repositoryInput = shown,
                    remoteUrl = url,
                    repository = null,
                    error = null,
                    alreadyAdded = existing,
                    allowDuplicate = false,
                )
                if (existing != null) next else next.copy(step = AddProjectStep.Destination, browse = AddProjectBrowse())
            }
            return
        }
        AddProjectRules.repositoryInputError(kind, value)?.let { message ->
            edit(flowId) { it.copy(repositoryInput = shown, error = message) }
            return
        }
        if (!client.state.value.canCloneProjects) {
            edit(flowId) { it.copy(error = ADD_PROJECT_UNAVAILABLE) }
            return
        }
        lookupJob?.cancel()
        edit(flowId) { it.copy(repositoryInput = shown, lookingUp = true, error = null, alreadyAdded = null, allowDuplicate = false) }
        lookupJob = scope.launch {
            var message: String? = null
            val found = try {
                client.lookupRepository(flow.environmentId, kind, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProjectCreationRefused) {
                message = e.message
                null
            } catch (_: Exception) {
                null
            }
            val url = found?.let(AddProjectRules::defaultCloneUrl)
            val existing = url?.let { alreadyAdded(flow.environmentId, it) }
            edit(flowId) {
                when {
                    it.step != AddProjectStep.Repository || it.providerKind != kind -> it
                    found == null || url == null -> it.copy(
                        lookingUp = false,
                        error = message ?: l10n("Could not look up the repository.", "无法查询该仓库信息。"),
                    )
                    existing != null -> it.copy(lookingUp = false, repository = found, remoteUrl = url, alreadyAdded = existing)
                    else -> it.copy(step = AddProjectStep.Destination, lookingUp = false, repository = found, remoteUrl = url, browse = AddProjectBrowse())
                }
            }
        }
    }

    override fun browse(flowId: String, directory: String) {
        val flow = flow(flowId) ?: return
        browseJob?.cancel()
        if (directory.isEmpty() || !client.state.value.canReadFiles) {
            edit(flowId) { it.copy(browse = AddProjectBrowse()) }
            return
        }
        edit(flowId) {
            it.copy(browse = AddProjectBrowse(directory, loading = true, result = it.browse.result.takeIf { _ -> it.browse.directory == directory }))
        }
        browseJob = scope.launch {
            var message: String? = null
            val result = try {
                client.browseDirectories(flow.environmentId, directory)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProjectCreationRefused) {
                message = e.message
                null
            } catch (_: Exception) {
                message = l10n("Could not browse this folder. You can still type the path.", "无法浏览此文件夹，仍可手动输入路径。")
                null
            }
            edit(flowId) {
                if (it.browse.directory == directory) it.copy(browse = AddProjectBrowse(directory, result = result, error = message)) else it
            }
        }
    }

    override fun clone(flowId: String, destination: String) {
        val flow = flow(flowId)?.takeIf { it.step == AddProjectStep.Destination } ?: return
        val path = destination.trim()
        if (!validPath(flowId, path)) return
        if (!client.state.value.canCloneProjects) {
            edit(flowId) { it.copy(error = ADD_PROJECT_UNAVAILABLE) }
            return
        }
        // 查询之后该仓库可能已被其他设备添加，此时提示打开已有项目而非重复克隆。
        alreadyAdded(flow.environmentId, flow.remoteUrl)?.takeUnless { flow.allowDuplicate }?.let { existing ->
            lookupJob?.cancel()
            browseJob?.cancel()
            edit(flowId) { it.copy(step = AddProjectStep.Repository, alreadyAdded = existing, browse = AddProjectBrowse(), error = null) }
            return
        }
        create(flowId) { environmentId ->
            Sent.Created(client.startProjectClone(environmentId, flow.remoteUrl, path, AddProjectRules.titleFromPath(path), flow.repository))
        }
    }

    override fun addFolder(flowId: String, path: String) {
        val folder = path.trim()
        if (flow(flowId)?.step != AddProjectStep.LocalFolder || !validPath(flowId, folder)) return
        create(flowId) { environmentId -> Sent.Created(client.addLocalProject(environmentId, folder)) }
    }

    override fun createProject(flowId: String, name: String) {
        val value = name.trim()
        if (value.isEmpty() || flow(flowId)?.step != AddProjectStep.NewProject) return
        create(flowId) { environmentId -> Sent.Created(client.createNewProject(environmentId, value)) }
    }

    private fun validPath(flowId: String, path: String): Boolean {
        val windows = client.state.value.addProjectConfig?.windowsHost == true
        val message = AddProjectRules.resolvePathError(path, windows) ?: return true
        edit(flowId) { it.copy(error = message) }
        return false
    }

    private fun create(flowId: String, send: suspend (String) -> Sent) {
        val before = _state.value
        val flow = before.flow?.takeIf { it.id == flowId && !it.creating && !it.settled } ?: return
        val environmentId = flow.environmentId
        val snapshot = client.state.value
        val refusal = when {
            environmentId in before.writing -> ADD_PROJECT_BUSY
            snapshot.environment?.id != environmentId || !snapshot.canCreateProjects -> ADD_PROJECT_UNAVAILABLE
            else -> null
        }
        if (refusal != null) {
            edit(flowId) { it.copy(error = refusal) }
            return
        }
        if (!_state.compareAndSet(before, before.copy(writing = before.writing + environmentId, flow = flow.copy(creating = true, error = null)))) {
            return
        }
        val job = scope.launch {
            var sent: Sent? = null
            val failure: Failure? = try {
                track { sent = send(environmentId) }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProjectCreationRefused) {
                Failure(e.message ?: l10n("Could not add the project.", "无法添加该项目。"), mayExist = false)
            } catch (_: ProjectCreationNotSent) {
                Failure(ADD_PROJECT_NOT_SENT, mayExist = false)
            } catch (e: ProjectCreationUncertain) {
                Failure(ADD_PROJECT_UNKNOWN, mayExist = true, projectId = e.projectId)
            } catch (_: Exception) {
                Failure(ADD_PROJECT_UNKNOWN, mayExist = true)
            }
            when (val result = sent) {
                is Sent.Created -> if (result.project.existing) {
                    notify(l10n("Project already exists", "项目已存在"))
                    show(flowId, environmentId, result.project.projectId, message = null)
                } else {
                    if (result.project.commitError != null) {
                        notify(l10n("Created without a first commit", "已创建项目，但未生成首次提交"))
                    }
                    val arrived = try {
                        client.awaitProject(environmentId, result.project.projectId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    if (arrived) {
                        show(flowId, environmentId, result.project.projectId, message = l10n("Project added", "项目已添加"))
                    } else {
                        settle(flowId, ADD_PROJECT_NOT_ARRIVED)
                    }
                }
                null -> if (failure != null) {
                    if (failure.mayExist) {
                        settle(flowId, failure.message)
                        failure.projectId?.let { reconcile(flowId, environmentId, it) }
                        // 只读刷新：若项目实际已创建，尽快同步到列表中。
                        try {
                            client.refreshThreads()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        }
                    } else if (flow(flowId) != null) {
                        edit(flowId) { it.copy(creating = false, error = failure.message) }
                    } else {
                        notify(failure.message)
                    }
                }
            }
        }
        job.invokeOnCompletion { cause ->
            _state.update { s ->
                val open = s.flow?.takeIf { it.id == flowId && cause != null }
                s.copy(
                    writing = s.writing - environmentId,
                    flow = if (open == null) s.flow else open.copy(creating = false, settled = true, error = ADD_PROJECT_UNKNOWN),
                )
            }
        }
    }

    /** 对结果不确定的写入执行只读对账（不重发写入）；项目出现后若弹窗仍打开则切到草稿，否则发出提示。 */
    private fun reconcile(flowId: String, environmentId: String, projectId: String) {
        scope.launch {
            val arrived = try {
                client.awaitProject(environmentId, projectId, ADD_PROJECT_RECONCILE_MILLIS)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (arrived) show(flowId, environmentId, projectId, message = l10n("Project added", "项目已添加"))
        }
    }

    /** 若弹窗 [flowId] 仍打开且环境未切换，则关闭弹窗并输出 [AddedProject]；否则仅提示 [message]。 */
    private fun show(flowId: String, environmentId: String, projectId: String, message: String?) {
        var open = false
        _state.update { s ->
            open = s.flow?.id == flowId && client.state.value.environment?.id == environmentId
            if (open) s.copy(flow = null, added = AddedProject(environmentId, projectId)) else s
        }
        if (open) dropReads() else message?.let(notify)
    }

    private fun settle(flowId: String, message: String) {
        if (flow(flowId) == null) notify(message) else edit(flowId) { it.copy(creating = false, settled = true, error = message) }
    }

    override fun consumeAdded() = _state.update { it.copy(added = null) }

    override fun cancelClone(environmentId: String, projectId: String) =
        cloneAction(environmentId, projectId, { it.canCloneProjects }) { client.cancelProjectClone(environmentId, projectId) }

    override fun retryClone(environmentId: String, projectId: String) =
        cloneAction(environmentId, projectId, { it.canCloneProjects }) { client.retryProjectClone(environmentId, projectId) }

    override fun removeProject(environmentId: String, projectId: String) =
        cloneAction(environmentId, projectId, { it.canCreateProjects }) { client.removeProject(environmentId, projectId); true }

    /** 同一克隆任务同一时刻只允许一个横幅操作；[send] 返回服务端是否应用了该操作。 */
    private fun cloneAction(environmentId: String, projectId: String, allowed: (ClientState) -> Boolean, send: suspend () -> Boolean) {
        val key = cloneActionKey(environmentId, projectId)
        val before = _state.value
        if (before.clones[key]?.busy == true) return
        val snapshot = client.state.value
        if (snapshot.environment?.id != environmentId || !allowed(snapshot)) return
        val phase = snapshot.projectClones[projectId]?.phase
        if (!_state.compareAndSet(before, before.copy(clones = before.clones + (key to CloneActionState(busy = true, phase = phase))))) {
            return
        }
        val job = scope.launch {
            var applied = true
            val error = try {
                track { applied = send() }
                if (applied) null else CLONE_ACTION_IGNORED
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProjectCreationRefused) {
                e.message ?: l10n("The server refused that.", "服务端拒绝了该操作。")
            } catch (_: ProjectCreationNotSent) {
                ADD_PROJECT_NOT_SENT
            } catch (_: Exception) {
                CLONE_ACTION_UNKNOWN
            }
            if (error != null) _state.update { it.copy(clones = it.clones + (key to CloneActionState(error = error, phase = phase))) }
        }
        job.invokeOnCompletion {
            _state.update { s -> if (s.clones[key]?.busy == true) s.copy(clones = s.clones - key) else s }
        }
    }

    private fun dropReads() {
        discovery?.cancel()
        lookupJob?.cancel()
        browseJob?.cancel()
    }

    private fun flow(flowId: String): AddProjectFlow? = _state.value.flow?.takeIf { it.id == flowId }

    private fun edit(flowId: String, change: (AddProjectFlow) -> AddProjectFlow) =
        _state.update { s -> s.flow?.takeIf { it.id == flowId }?.let { s.copy(flow = change(it)) } ?: s }
}
