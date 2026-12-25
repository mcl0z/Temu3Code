/* Files browser behaviour adapted from T3 Code mobile `features/files` (`FilesScreen.tsx`, `FileScreen.tsx`,
 * `threadWorkspace.ts`) (MIT). Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.files

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.TrefoilClient
import com.tajchert.trefoil.core.model.WorkspaceEntry
import com.tajchert.trefoil.core.model.WorkspaceFileContent
import com.tajchert.trefoil.core.model.WorkspaceFileKind
import com.tajchert.trefoil.core.model.WorkspaceFilesException
import com.tajchert.trefoil.core.model.WorkspaceFilesFailure
import com.tajchert.trefoil.core.model.pickWorkspaceBasenameMatch
import com.tajchert.trefoil.core.model.workspaceFileKind
import com.tajchert.trefoil.downloads.InlineImageLoader
import com.tajchert.trefoil.ui.l10n
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** 上游搜索上限（`FilesScreen`）：`projects.searchEntries` `limit`。 */
internal const val FILES_SEARCH_LIMIT = 200

/** T3 `WORKSPACE_BASENAME_LOOKUP_LIMIT`：裸文件名定位搜索上限。 */
private const val BASENAME_LOOKUP_LIMIT = 25

/** 连接或权限类失败不可被回退直读掩盖，直接透传。 */
private val LOOKUP_FATAL = setOf(
    WorkspaceFilesFailure.Offline,
    WorkspaceFilesFailure.Unanswered,
    WorkspaceFilesFailure.NotAllowed,
)

/** 对话的工作区根目录：优先取自身 worktree，否则取所属项目根目录；均为空时返回 null。 */
internal fun threadWorkspaceCwd(state: ClientState, thread: ThreadSummary): String? =
    (thread.worktreePath?.takeIf { it.isNotBlank() }
        ?: state.projects.firstOrNull { it.id == thread.projectId }?.path?.takeIf { it.isNotBlank() })?.trim()

/** 面向用户展示的失败说明（中英双语），绝不包含具体路径或内容。 */
internal fun WorkspaceFilesFailure.userMessage(): String = when (this) {
    WorkspaceFilesFailure.OutsideWorkspace -> l10n(
        "That path is outside the workspace.",
        "该路径不在当前工作区内。",
    )
    WorkspaceFilesFailure.NotAFile -> l10n(
        "That is not a file.",
        "该条目不是文件。",
    )
    WorkspaceFilesFailure.Binary -> l10n(
        "This file contains binary data and cannot be shown as text.",
        "该文件包含二进制数据，无法以文本显示。",
    )
    WorkspaceFilesFailure.Missing -> l10n(
        "This folder or file is missing on the machine.",
        "目标机器上找不到该文件或文件夹。",
    )
    WorkspaceFilesFailure.Offline -> l10n(
        "Reconnect to browse files.",
        "请重新连接后再浏览文件。",
    )
    WorkspaceFilesFailure.Unanswered -> l10n(
        "The machine did not answer. Try again.",
        "目标机器未响应，请重试。",
    )
    WorkspaceFilesFailure.Unavailable -> l10n(
        "The machine could not read this.",
        "目标机器无法读取该内容。",
    )
    WorkspaceFilesFailure.NotAllowed -> l10n(
        "This machine does not allow browsing its files.",
        "该机器未允许浏览其文件。",
    )
}

/** 目录列表并发读取上限，避免刷新大量展开目录时打爆 RPC 待处理队列。 */
internal const val FILES_MAX_CONCURRENT_LISTS = 4

/** 文件搜索防抖毫秒数，与 PR 列表保持一致量级，减少键入期间的 RPC 抖动。 */
internal const val FILES_SEARCH_DEBOUNCE_MILLIS = 250L

/** 文件树状态：按层懒加载，[directories] 仅保存已打开的目录。 */
@Immutable
internal data class FilesTreeState(
    val directories: Map<String, List<WorkspaceEntry>> = emptyMap(),
    val expanded: Set<String> = emptySet(),
    /** 正在读取的目录；"" 表示根目录。 */
    val loading: Set<String> = emptySet(),
    val errors: Map<String, WorkspaceFilesFailure> = emptyMap(),
    /** 服务端截断过的目录。 */
    val truncated: Set<String> = emptySet(),
    val query: String = "",
    val results: List<WorkspaceEntry>? = null,
    val resultsTruncated: Boolean = false,
    val searching: Boolean = false,
    val searchError: WorkspaceFilesFailure? = null,
) {
    val rootLoaded: Boolean get() = "" in directories
}

internal sealed interface FilePreviewState {
    val path: String
    data class Loading(override val path: String) : FilePreviewState
    /** 通过 `projects.readFile` 读取的文本、Markdown 或 HTML 源码。 */
    data class Text(override val path: String, val kind: WorkspaceFileKind, val content: WorkspaceFileContent) : FilePreviewState
    /** 跨平台 [ImageBitmap] 图片预览，避免在日志/toString 中泄露内容。 */
    class Image(override val path: String, val bitmap: ImageBitmap) : FilePreviewState {
        override fun toString() = "Image(content=***)"
    }
    /** 当前客户端不支持预览的文件类型（压缩包、音视频、SVG 等）；仍可插入草稿。 */
    data class Unsupported(override val path: String) : FilePreviewState
    data class Failed(override val path: String, val failure: WorkspaceFilesFailure) : FilePreviewState
}

/**
 * 单次打开的工作区文件浏览器控制器（只读）。
 * 所有数据仅驻留内存并在关闭时释放；仅在当前环境、对话与连接仍在线时应用结果，
 * 避免切换机器或断连重连时混入其他工作区的数据。
 */
internal class WorkspaceFilesController(
    private val scope: CoroutineScope,
    private val client: TrefoilClient,
    private val images: InlineImageLoader,
    val environmentId: String,
    val threadId: String,
    private val cwd: String,
) {
    private val _tree = MutableStateFlow(FilesTreeState())
    val tree: StateFlow<FilesTreeState> = _tree.asStateFlow()
    private val _preview = MutableStateFlow<FilePreviewState?>(null)
    val preview: StateFlow<FilePreviewState?> = _preview.asStateFlow()

    private val loads = HashMap<String, Job>()
    private var searchJob: Job? = null
    private var previewJob: Job? = null
    /** 尚未定位完成的聊天文件链接裸文件名；重试时会重新执行 basename 搜索。 */
    private var linkedName: String? = null
    private var watchJob: Job? = null
    private var closed = false
    private val listPermits = Semaphore(FILES_MAX_CONCURRENT_LISTS)
    /** 每次 [refresh] 自增，作为图片下载缓存标识的一部分，确保刷新后重新拉取图片。 */
    private var generation = 0

    /** 判断当前浏览会话对应的机器与对话是否仍然选中且在线。 */
    fun isLive(state: ClientState = client.state.value): Boolean =
        !closed && state.connection == ConnectionStatus.Connected && state.environment?.id == environmentId && state.selectedThreadId == threadId

    fun start() {
        if ("" !in _tree.value.directories) loadDirectory("")
        if (watchJob == null) {
            // 断连时将进行中的读取转为 Offline 失败；恢复连接后自动重拉这些项。
            watchJob = scope.launch {
                client.state.map { isLive(it) }.distinctUntilChanged().collect { live ->
                    if (live) resume() else goOffline()
                }
            }
        }
    }

    fun close() {
        closed = true
        watchJob?.cancel()
        loads.values.forEach { it.cancel() }
        loads.clear()
        searchJob?.cancel()
        previewJob?.cancel()
    }

    /** 刷新根目录及当前展开的所有目录；其他折叠目录缓存丢弃，下次展开时再拉取。 */
    fun refresh() {
        generation++
        val open = _tree.value.expanded
        _tree.update {
            it.copy(
                errors = emptyMap(),
                directories = it.directories.filterKeys { dir -> dir.isEmpty() || dir in open },
            )
        }
        loadDirectory("", force = true)
        open.forEach { loadDirectory(it, force = true) }
        _tree.value.query.takeIf { it.isNotBlank() }?.let { search(it) }
    }

    /** 连接断开：停止加载态并标记 Offline。 */
    private fun goOffline() {
        loads.values.forEach { it.cancel() }
        loads.clear()
        searchJob?.cancel()
        previewJob?.cancel()
        _tree.update { tree ->
            val failed = tree.loading
            tree.copy(
                loading = emptySet(),
                errors = tree.errors + failed.associateWith { WorkspaceFilesFailure.Offline },
                expanded = tree.expanded - failed.filter { it.isNotEmpty() }.toSet(),
                searching = false,
                searchError = if (tree.searching) WorkspaceFilesFailure.Offline else tree.searchError,
            )
        }
        _preview.update {
            if (it is FilePreviewState.Loading) FilePreviewState.Failed(it.path, WorkspaceFilesFailure.Offline) else it
        }
    }

    /** 连接恢复：自动重试仅因 Offline 失败的目录、搜索和文件预览。 */
    private fun resume() {
        val tree = _tree.value
        val offline = tree.errors.filterValues { it == WorkspaceFilesFailure.Offline }.keys
        _tree.update { it.copy(expanded = it.expanded + offline.filter { dir -> dir.isNotEmpty() }) }
        offline.forEach { loadDirectory(it, force = true) }
        if (tree.searchError == WorkspaceFilesFailure.Offline && tree.query.isNotBlank()) search(tree.query)
        (_preview.value as? FilePreviewState.Failed)?.takeIf { it.failure == WorkspaceFilesFailure.Offline }?.let { retryPreview() }
    }

    /** 移除已被删除或移动的 [directory] 及其所有子目录状态。 */
    private fun forget(directory: String) {
        val under = { path: String -> path == directory || path.startsWith("$directory/") }
        loads.keys.filter(under).forEach { loads.remove(it)?.cancel() }
        _tree.update { tree ->
            tree.copy(
                directories = tree.directories.filterKeys { !under(it) },
                expanded = tree.expanded.filterNot(under).toSet(),
                loading = tree.loading.filterNot(under).toSet(),
                errors = tree.errors.filterKeys { !under(it) },
                truncated = tree.truncated.filterNot(under).toSet(),
            )
        }
    }

    fun toggle(directory: String) {
        val opening = directory !in _tree.value.expanded
        _tree.update { it.copy(expanded = if (opening) it.expanded + directory else it.expanded - directory) }
        if (opening && directory !in _tree.value.directories) loadDirectory(directory)
    }

    fun retry(directory: String) = loadDirectory(directory, force = true)

    private fun loadDirectory(directory: String, force: Boolean = false) {
        if (!force && (directory in _tree.value.directories || loads[directory]?.isActive == true)) return
        loads.remove(directory)?.cancel()
        _tree.update { it.copy(loading = it.loading + directory, errors = it.errors - directory) }
        loads[directory] = scope.launch {
            val result = runCatching { listPermits.withPermit { client.listWorkspaceEntries(environmentId, cwd, directory) } }
            if (closed) return@launch
            if (!isLive()) {
                result.exceptionOrNull()?.let { if (it is CancellationException && !isActive) throw it }
                failDirectory(directory, WorkspaceFilesFailure.Offline)
                return@launch
            }
            result.onSuccess { listing ->
                val folders = listing.entries.filter { it.isDirectory }.map { it.path }.toSet()
                // 若父目录最新列表中已不存在之前展开的子目录，说明其已被删除。
                _tree.value.expanded
                    .filter { dir -> dir.isNotEmpty() && dir.substringBeforeLast('/', "") == directory && dir !in folders }
                    .forEach { forget(it) }
                _tree.update {
                    it.copy(
                        directories = it.directories + (directory to listing.entries),
                        loading = it.loading - directory,
                        truncated = if (listing.truncated) it.truncated + directory else it.truncated - directory,
                    )
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                val failure = (error as? WorkspaceFilesException)?.failure ?: WorkspaceFilesFailure.Unavailable
                failDirectory(directory, failure)
            }
        }
    }

    /** 读取失败的目录自动收起（根目录除外），便于用户再次点击重试。 */
    private fun failDirectory(directory: String, failure: WorkspaceFilesFailure) {
        _tree.update {
            it.copy(
                loading = it.loading - directory,
                errors = it.errors + (directory to failure),
                expanded = if (directory.isEmpty()) it.expanded else it.expanded - directory,
            )
        }
    }

    /** 实时搜索工作区条目（`projects.searchEntries`，上限 [FILES_SEARCH_LIMIT]）；空白查询立即回到目录树，非空防抖后发 RPC。 */
    fun search(query: String) {
        searchJob?.cancel()
        val trimmed = query.trim()
        _tree.update {
            it.copy(
                query = query,
                results = if (trimmed.isEmpty()) null else it.results,
                searching = trimmed.isNotEmpty(),
                searchError = null,
                resultsTruncated = if (trimmed.isEmpty()) false else it.resultsTruncated,
            )
        }
        if (trimmed.isEmpty()) return
        searchJob = scope.launch {
            delay(FILES_SEARCH_DEBOUNCE_MILLIS)
            if (closed || _tree.value.query.trim() != trimmed) return@launch
            val result = runCatching { client.searchWorkspaceEntries(environmentId, cwd, trimmed, FILES_SEARCH_LIMIT) }
            if (closed || _tree.value.query.trim() != trimmed) return@launch
            if (!isLive()) {
                _tree.update { it.copy(searching = false, searchError = WorkspaceFilesFailure.Offline) }
                return@launch
            }
            result.onSuccess { listing ->
                _tree.update { it.copy(results = listing.entries, resultsTruncated = listing.truncated, searching = false) }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                _tree.update {
                    it.copy(
                        searching = false,
                        searchError = (error as? WorkspaceFilesException)?.failure ?: WorkspaceFilesFailure.Unavailable,
                    )
                }
            }
        }
    }

    fun openFile(path: String) {
        openFileInternal(path, preserveLinkedName = false, cancelPrevious = true)
    }

    private fun openFileInternal(rawPath: String, preserveLinkedName: Boolean, cancelPrevious: Boolean) {
        if (cancelPrevious) previewJob?.cancel()
        if (!preserveLinkedName) linkedName = null
        val path = normalizeWorkspaceRelativePath(rawPath)
        if (path == null) {
            _preview.value = FilePreviewState.Failed(rawPath, WorkspaceFilesFailure.Unavailable)
            return
        }
        val kind = workspaceFileKind(path)
        if (kind == WorkspaceFileKind.Unsupported || kind == WorkspaceFileKind.Svg) {
            _preview.value = FilePreviewState.Unsupported(path)
            return
        }
        _preview.value = FilePreviewState.Loading(path)
        val job = scope.launch {
            val next: FilePreviewState = try {
                if (kind == WorkspaceFileKind.Image) {
                    // 图片走签名 `workspace-file` 下载链路，绝不按文本读取。
                    val reference = RemoteFileReference(
                        path = absolutePath(path),
                        fileName = path.substringAfterLast('/'),
                        revision = generation.toString(),
                        workspaceFile = true,
                    )
                    val bitmap = images.load(reference, environmentId, threadId)
                    if (bitmap != null) FilePreviewState.Image(path, bitmap)
                    else FilePreviewState.Failed(path, WorkspaceFilesFailure.Unavailable)
                } else {
                    FilePreviewState.Text(path, kind, client.readWorkspaceFile(environmentId, cwd, path))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                FilePreviewState.Failed(path, (error as? WorkspaceFilesException)?.failure ?: WorkspaceFilesFailure.Unavailable)
            }
            if (closed || _preview.value?.path != path) return@launch
            _preview.value = if (isLive()) next else FilePreviewState.Failed(path, WorkspaceFilesFailure.Offline)
        }
        previewJob = job
    }

    /** 打开聊天消息里的文件链接；裸文件名（如 `user.ts`）会通过工作区搜索定位唯一/最佳匹配项（T3 basename lookup）。 */
    fun openLinked(rawPath: String) {
        val slashNormalized = rawPath.replace('\\', '/')
        if ('/' in slashNormalized) return openFile(slashNormalized)
        val path = normalizeWorkspaceRelativePath(slashNormalized)
        if (path == null) {
            previewJob?.cancel()
            linkedName = null
            _preview.value = FilePreviewState.Failed(rawPath, WorkspaceFilesFailure.Unavailable)
            return
        }
        previewJob?.cancel()
        linkedName = path
        if (!isLive()) {
            _preview.value = FilePreviewState.Failed(path, WorkspaceFilesFailure.Offline)
            return
        }
        _preview.value = FilePreviewState.Loading(path)
        previewJob = scope.launch {
            val found = runCatching { client.searchWorkspaceEntries(environmentId, cwd, path, BASENAME_LOOKUP_LIMIT).entries }
            val error = found.exceptionOrNull()
            if (error is CancellationException) throw error
            if (closed || _preview.value?.path != path) return@launch
            val failure = if (!isLive()) WorkspaceFilesFailure.Offline
                else (error as? WorkspaceFilesException)?.failure?.takeIf { it in LOOKUP_FATAL }
            if (failure != null) {
                _preview.value = FilePreviewState.Failed(path, failure)
            } else {
                // 其他搜索失败或未命中时回退按原名打开，并保留 linkedName 以便重试时重新搜索。
                val matched = pickWorkspaceBasenameMatch(path, found.getOrDefault(emptyList()))
                if (matched != null) {
                    openFileInternal(matched, preserveLinkedName = false, cancelPrevious = false)
                } else {
                    openFileInternal(path, preserveLinkedName = true, cancelPrevious = false)
                }
            }
        }
    }

    fun retryPreview() {
        val path = _preview.value?.path ?: return
        if (path == linkedName) openLinked(path) else openFile(path)
    }

    fun closeFile() {
        previewJob?.cancel()
        _preview.value = null
    }

    /** 规范化相对路径（统一 `/`、折叠 `.`/`..`），若为绝对路径、空路径或越出工作区根目录则返回 null。 */
    private fun normalizeWorkspaceRelativePath(raw: String): String? {
        val unified = raw.replace('\\', '/').trim()
        if (unified.isEmpty() || '\u0000' in unified || unified.startsWith('/')) return null
        // 拒绝 Windows 盘符绝对路径（如 C:/...）。
        if (unified.length >= 2 && unified[0].isLetter() && unified[1] == ':') return null
        val segments = ArrayDeque<String>()
        for (part in unified.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (segments.isEmpty()) return null else segments.removeLast()
                else -> segments.addLast(part)
            }
        }
        return if (segments.isEmpty()) null else segments.joinToString("/")
    }

    /** 将工作区相对路径拼接为宿主机绝对路径（资源服务仅接受绝对路径）。 */
    private fun absolutePath(path: String): String {
        val safe = requireNotNull(normalizeWorkspaceRelativePath(path)) { "Invalid workspace relative path." }
        return cwd.trimEnd('/', '\\') + "/" + safe
    }
}
