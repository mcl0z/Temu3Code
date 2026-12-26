package com.tajchert.trefoil.ui.watch

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.FilesystemBrowseResult
import com.tajchert.trefoil.core.session.directoryBrowsePartialPath
import com.tajchert.trefoil.core.session.normalizeWorkspaceDirectoryPath
import com.tajchert.trefoil.core.session.parentDirectoryPath
import com.tajchert.trefoil.core.session.sameWorkspaceDirectory
import com.tajchert.trefoil.core.session.workspaceDirectoryTitle
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Full-screen Watch new-thread page modeled directly after phone [NewThreadSheet]:
 * - Supports recent projects (sorted by recent activity), direct custom path typing, remote host
 *   filesystem directory browsing (`filesystem.browse`), and `createIfMissing` auto-project registration
 * - Workspace mode toggle: Current checkout (`Local`) vs New worktree (`Worktree`)
 * - Full model picker drill-in + inline thinking effort / fast mode + allowed runtime modes
 * - Prompt editor (blank starts an empty draft thread) + quick phrases
 */
@Composable
internal fun WatchNewThreadScreen(
    state: ClientState,
    onBack: () -> Unit,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit,
    onStartThread: (draft: ThreadDraft, prompt: String) -> Unit,
) {
    val c = Tf.colors
    val extras = LocalConversationExtras.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val templates = LocalPromptTemplates.current.templates

    var projectId by rememberSaveable { mutableStateOf("") }
    var selectedDirectory by rememberSaveable { mutableStateOf("") }
    var createIfMissing by rememberSaveable { mutableStateOf(false) }
    var directoryPickerExpanded by rememberSaveable { mutableStateOf(true) }
    var directoryQuery by rememberSaveable { mutableStateOf("") }
    var showAllProjects by rememberSaveable { mutableStateOf(false) }
    var browsingHostDir by rememberSaveable { mutableStateOf(false) }
    var launchingProject by remember { mutableStateOf(false) }
    var launchError by remember { mutableStateOf<String?>(null) }

    var selectedInstanceId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedModelId by rememberSaveable { mutableStateOf<String?>(null) }
    var chosenModeWire by rememberSaveable { mutableStateOf<String?>(null) }
    var chosenEffort by rememberSaveable { mutableStateOf<String?>(null) }
    var chosenFast by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var chosenEnvWire by rememberSaveable { mutableStateOf<String?>(null) }
    var pickingModel by rememberSaveable { mutableStateOf(false) }
    var promptText by rememberSaveable { mutableStateOf("") }

    val matchedProject = remember(state.projects, projectId, selectedDirectory) {
        state.projects.firstOrNull {
            (projectId.isNotEmpty() && it.id == projectId) ||
                (selectedDirectory.isNotBlank() && sameWorkspaceDirectory(it.path, selectedDirectory))
        }
    }
    val effectiveProjectId = matchedProject?.id.orEmpty()
    val hasDirectory = selectedDirectory.trim().isNotEmpty()

    val defaults = remember(
        state.models,
        state.projectDefaults,
        state.defaultModelSelection,
        state.defaultRuntimeMode,
        state.defaultThreadEnvMode,
        effectiveProjectId,
    ) {
        state.newThreadSettings(effectiveProjectId.ifEmpty { null })
    }
    val model = remember(state.models, selectedInstanceId, selectedModelId, defaults.model) {
        val inst = selectedInstanceId
        val mod = selectedModelId
        if (inst != null && mod != null) {
            state.models.firstOrNull { it.instanceId == inst && it.model == mod } ?: defaults.model
        } else {
            defaults.model
        }
    }
    val reasoning = model?.reasoning?.takeIf { it.selectableChoices.isNotEmpty() }
    val baseOptions = if (model != null && model.sameModelAs(defaults.model)) defaults.options else emptyMap()
    val explicitOptions: ModelOptionValues = remember(model, baseOptions, reasoning, chosenEffort, chosenFast) {
        model?.validOptions(
            baseOptions + listOfNotNull(
                reasoning?.id?.let { id -> chosenEffort?.let { id to it } },
                chosenFast?.let { FAST_MODE_OPTION_ID to it },
            ),
        ).orEmpty()
    }

    LaunchedEffect(model, reasoning) {
        if (chosenEffort != null && (reasoning == null || model.validOptions(mapOf(reasoning.id to chosenEffort!!)).isEmpty())) {
            chosenEffort = null
        }
    }
    LaunchedEffect(model) {
        if (chosenFast != null && (model == null || model.validOptions(mapOf(FAST_MODE_OPTION_ID to chosenFast!!)).isEmpty())) {
            chosenFast = null
        }
    }

    val allowedModes = remember(model) { allowedRuntimeModes(model) }
    val runtimeMode = resolveRuntimeMode(RuntimeMode.fromWire(chosenModeWire) ?: defaults.runtimeMode, allowedModes)
    val envMode = ThreadEnvMode.fromWire(chosenEnvWire) ?: defaults.envMode

    fun chooseDirectory(rawPath: String, existingProjectId: String? = null) {
        if (launchingProject) return
        val normalized = normalizeWorkspaceDirectoryPath(rawPath)
        selectedDirectory = normalized
        projectId = existingProjectId ?: state.projects.firstOrNull { sameWorkspaceDirectory(it.path, normalized) }?.id.orEmpty()
        directoryPickerExpanded = false
        directoryQuery = ""
        launchError = null
    }

    val browseFilesystem = extras.onBrowseFilesystem
    LaunchedEffect(browseFilesystem == null) {
        if (browseFilesystem == null && browsingHostDir) browsingHostDir = false
    }

    // Intercept system/watch swipe-back when inside nested model picker or directory browser
    PlatformBackHandler(enabled = pickingModel) {
        pickingModel = false
    }
    PlatformBackHandler(enabled = !pickingModel && browsingHostDir && browseFilesystem != null) {
        browsingHostDir = false
    }

    if (pickingModel) {
        WatchModelPickerScreen(
            state = state,
            currentOverride = model,
            explicitOptionsOverride = explicitOptions,
            isDraft = true,
            onBack = { pickingModel = false },
            onSelectModel = { chosen ->
                selectedInstanceId = chosen.instanceId
                selectedModelId = chosen.model
                chosenEffort = null
                chosenFast = null
            },
            onSetModelOption = { id, value ->
                if (id == FAST_MODE_OPTION_ID && value is Boolean) chosenFast = value
                else if (value is String) chosenEffort = value
            },
            onSetModelFavorite = onSetModelFavorite,
        )
        return
    }

    if (browsingHostDir && browseFilesystem != null) {
        WatchHostDirectoryBrowser(
            initialPath = selectedDirectory.ifBlank { state.projects.firstOrNull()?.path.orEmpty() },
            onBrowse = browseFilesystem,
            onPickDirectory = { pickedPath ->
                chooseDirectory(pickedPath)
                browsingHostDir = false
            },
            onBack = { browsingHostDir = false },
        )
        return
    }

    val activity = remember(state.threads) { projectActivity(state.threads) }
    val animationsOff = rememberAnimationsOff()
    val colorSpec = remember(animationsOff) {
        if (animationsOff) snap<Color>() else tween<Color>(160, easing = EmphasizedDecelerate)
    }
    // Isolated minute clock so parent WatchNewThreadScreen never recomposes on minute ticks.
    val minuteClock = remember { mutableLongStateOf(System.currentTimeMillis()) }
    PlatformForegroundEffect(Unit) {
        while (isActive) {
            val currentMs = System.currentTimeMillis()
            minuteClock.longValue = currentMs
            val remainingMs = (60_000L - Math.floorMod(currentMs, 60_000L)).coerceIn(1_000L, 60_000L)
            delay(remainingMs)
        }
    }
    val sortedProjects = remember(state.projects, activity) { projectsByRecentActivity(state.projects, activity) }
    val matchedProjects = remember(sortedProjects, directoryQuery) { searchProjects(sortedProjects, directoryQuery) }
    val shownProjects = remember(matchedProjects, directoryQuery, showAllProjects) {
        if (directoryQuery.isNotBlank() || showAllProjects) matchedProjects else matchedProjects.take(RECENT_PROJECT_LIMIT)
    }
    val queryLooksLikePath = remember(directoryQuery) { looksLikeDirectoryPath(directoryQuery) }
    val canStart = state.canLaunchThreads && !state.busy && !launchingProject && hasDirectory && model != null
    val defaultCreateError = tr("Could not register this directory as a project.", "无法将该路径添加为项目目录。")

    fun launchWithPrompt(text: String) {
        val chosenModel = model ?: return
        if (!canStart) return
        val trimmedPrompt = text.trim()
        val options = chosenModel.validOptions(explicitOptions)
        val existing = matchedProject
        if (existing != null) {
            onStartThread(
                ThreadDraft(
                    projectId = existing.id,
                    model = chosenModel,
                    runtimeMode = runtimeMode,
                    modelOptions = options,
                    envMode = envMode,
                ),
                trimmedPrompt,
            )
            return
        }
        val ensureProject = extras.onEnsureProjectForDirectory
        if (ensureProject == null) {
            launchError = defaultCreateError
            return
        }
        launchingProject = true
        launchError = null
        val targetDir = selectedDirectory.trim()
        val shouldCreate = createIfMissing
        scope.launch {
            val result = ensureProject(targetDir, shouldCreate)
            launchingProject = false
            result.onSuccess { created ->
                projectId = created.id
                selectedDirectory = created.path
                onStartThread(
                    ThreadDraft(
                        projectId = created.id,
                        model = chosenModel,
                        runtimeMode = runtimeMode,
                        modelOptions = options,
                        envMode = envMode,
                    ),
                    trimmedPrompt,
                )
            }.onFailure { err ->
                launchError = err.message?.takeIf { it.isNotBlank() } ?: defaultCreateError
            }
        }
    }

    val chosenTitle = matchedProject?.title ?: selectedDirectory.takeIf { it.isNotBlank() }?.let(::workspaceDirectoryTitle)
    WatchPageScaffold(
        title = tr("New thread", "新建对话"),
        subtitle = chosenTitle ?: tr("Choose directory", "选择工作目录"),
        onBack = onBack,
        listState = listState,
        itemSpacing = 8.dp,
    ) {
        // 1. Working directory selector (projects + custom typed path + host directory browser)
        item(key = "nt-dir-header") { WatchSectionTitle(tr("Working directory", "工作目录")) }

        if (hasDirectory && !directoryPickerExpanded) {
            item(key = "nt-selected-dir") {
                Surface(
                    onClick = { directoryPickerExpanded = true },
                    enabled = !launchingProject,
                    shape = RoundedCornerShape(18.dp),
                    color = c.accent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, c.accent.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth().tactileSpringPress(enabled = !launchingProject, pressedScale = 0.96f),
                ) {
                    Row(
                        Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(TfIcons.Folder, null, Modifier.size(16.dp), tint = c.accent)
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = chosenTitle ?: selectedDirectory,
                                style = TrefoilType.rowTitle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = shortProjectPath(selectedDirectory).ifEmpty { selectedDirectory },
                                style = TrefoilType.meta.copy(fontSize = 10.sp),
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(tr("Change", "更换"), style = TrefoilType.meta.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold), color = if (launchingProject) c.muted else c.accent)
                    }
                }
            }
            if (matchedProject == null) {
                item(key = "nt-create-missing") {
                    Surface(
                        onClick = { createIfMissing = !createIfMissing },
                        enabled = !launchingProject,
                        shape = RoundedCornerShape(16.dp),
                        color = c.s1,
                        border = BorderStroke(1.dp, c.line),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = tr("Create folder if missing", "目录不存在时自动创建"),
                                style = TrefoilType.meta.copy(fontSize = 11.sp),
                                color = c.text,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(checked = createIfMissing, enabled = !launchingProject, onCheckedChange = { createIfMissing = it })
                        }
                    }
                }
            }
        } else {
            item(key = "nt-dir-search") {
                WatchCompactSearchField(
                    value = directoryQuery,
                    onValueChange = { if (!launchingProject) directoryQuery = it },
                    placeholder = tr("Search or type /path…", "搜索项目或输入 /路径…"),
                )
            }
            if (queryLooksLikePath) {
                val customPath = normalizeWorkspaceDirectoryPath(directoryQuery)
                item(key = "nt-use-custom-path") {
                    WatchActionPill(
                        label = tr("Use path", "使用此路径"),
                        subtitle = customPath,
                        icon = TfIcons.Check,
                        containerColor = c.accent.copy(alpha = 0.2f),
                        contentColor = c.accent,
                        borderColor = c.accent,
                        enabled = !launchingProject,
                        onClick = { chooseDirectory(customPath) },
                    )
                }
            }
            if (browseFilesystem != null) {
                item(key = "nt-browse-host") {
                    WatchActionPill(
                        label = tr("Browse host folders", "浏览主机目录"),
                        subtitle = tr("Pick any folder on host", "自由浏览并选择任意路径"),
                        icon = TfIcons.Folder,
                        enabled = !launchingProject,
                        onClick = { browsingHostDir = true },
                    )
                }
            }
            if (shownProjects.isEmpty() && !queryLooksLikePath) {
                item(key = "nt-no-projects") {
                    WatchCenteredNotice(
                        title = tr("No matching projects", "暂无匹配项目"),
                        body = tr("Type a path like ~/repo above or browse host folders.", "可在上方直接输入路径或点击浏览主机目录。"),
                    )
                }
            } else {
                items(shownProjects, key = { "nt-proj:${it.id}" }) { proj ->
                    WatchNewThreadProjectRow(
                        project = proj,
                        selected = proj.id == effectiveProjectId,
                        lastActiveAt = activity[proj.id],
                        minuteClock = minuteClock,
                        enabled = !launchingProject,
                        onSelect = { chooseDirectory(proj.path, proj.id) },
                    )
                }
                if (directoryQuery.isBlank() && !showAllProjects && matchedProjects.size > RECENT_PROJECT_LIMIT) {
                    item(key = "nt-show-all-proj") {
                        WatchActionPill(
                            label = tr("Show all (${matchedProjects.size})", "展开全部项目（共 ${matchedProjects.size} 个）"),
                            icon = TfIcons.ChevronDown,
                            onClick = { showAllProjects = true },
                        )
                    }
                }
            }
        }

        // 2. Configuration controls once a directory is chosen
        if (hasDirectory) {
            item(key = "nt-env-header") { WatchSectionTitle(tr("Workspace", "工作区方式")) }
            item(key = "nt-env-toggle") {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ThreadEnvMode.entries.forEach { option ->
                        val active = envMode == option
                        val chipBg by animateColorAsState(if (active) c.accent else c.s2, colorSpec, label = "ntEnvBg")
                        val chipBorder by animateColorAsState(if (active) c.accent else c.line, colorSpec, label = "ntEnvBorder")
                        val chipIcon by animateColorAsState(if (active) c.onAccent else c.muted, colorSpec, label = "ntEnvIcon")
                        val chipText by animateColorAsState(if (active) c.onAccent else c.text, colorSpec, label = "ntEnvText")
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 34.dp)
                                .tactileSpringPress(enabled = !launchingProject, pressedScale = 0.93f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(enabled = !launchingProject) { chosenEnvWire = option.wire },
                            shape = RoundedCornerShape(16.dp),
                            color = chipBg,
                            border = BorderStroke(1.dp, chipBorder),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(option.icon, null, Modifier.size(13.dp), tint = chipIcon)
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = option.localizedLabel(),
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = chipText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "nt-model-header") { WatchSectionTitle(tr("Model & effort", "模型与思考强度")) }
            item(key = "nt-model-pill") {
                val driver = remember(model, state.providers) { resolveDriverForModel(model, state.providers) }
                val effortText = remember(model, explicitOptions) {
                    reasoningChoice(model, explicitOptions, threadSelection = false)?.let { watchCompactEffortLabel(it.id, it.label) }
                }
                val fastText = if (fastModeOn(model, explicitOptions)) tr("Fast", "极速") else null
                val sub = listOfNotNull(effortText, fastText).joinToString(" · ")
                Surface(
                    onClick = { pickingModel = true },
                    enabled = !launchingProject && state.models.isNotEmpty(),
                    shape = RoundedCornerShape(20.dp),
                    color = c.s2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .tactileSpringPress(enabled = !launchingProject && state.models.isNotEmpty(), pressedScale = 0.96f),
                ) {
                    Row(
                        Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (driver.isNotBlank()) ProviderMark(driver, null, Modifier.size(17.dp))
                        else Icon(TfIcons.Sparkle, null, Modifier.size(16.dp), tint = c.accent)
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = model?.let { it.shortName ?: it.label } ?: tr("Select model", "选择模型"),
                                style = TrefoilType.rowTitle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (sub.isNotBlank()) {
                                Text(sub, style = TrefoilType.meta.copy(fontSize = 10.sp), color = c.accent, maxLines = 1)
                            }
                        }
                        Icon(TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = c.muted)
                    }
                }
            }

            if (model != null && hasModelOptions(model, showFast = true)) {
                item(key = "nt-model-options") {
                    WatchModelOptionsCard(
                        model = model,
                        providers = state.providers,
                        values = explicitOptions,
                        enabled = !launchingProject,
                        threadSelection = false,
                        onSetOption = { id, value ->
                            if (id == FAST_MODE_OPTION_ID && value is Boolean) chosenFast = value
                            else if (value is String) chosenEffort = value
                        },
                    )
                }
            }

            item(key = "nt-mode-header") { WatchSectionTitle(tr("Runtime mode", "权限模式")) }
            item(key = "nt-mode-chips") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    allowedModes.forEach { m ->
                        val active = runtimeMode == m
                        val chipBg by animateColorAsState(if (active) c.accent else c.s2, colorSpec, label = "ntModeBg")
                        val chipBorder by animateColorAsState(if (active) c.accent else c.line, colorSpec, label = "ntModeBorder")
                        val chipIcon by animateColorAsState(if (active) c.onAccent else c.muted, colorSpec, label = "ntModeIcon")
                        val chipText by animateColorAsState(if (active) c.onAccent else c.text, colorSpec, label = "ntModeText")
                        Surface(
                            modifier = Modifier
                                .height(28.dp)
                                .tactileSpringPress(enabled = !launchingProject, pressedScale = 0.93f)
                                .clip(CircleShape)
                                .clickable(enabled = !launchingProject) { chosenModeWire = m.wire },
                            shape = CircleShape,
                            color = chipBg,
                            border = BorderStroke(1.dp, chipBorder),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(m.icon, null, Modifier.size(12.dp), tint = chipIcon)
                                Text(
                                    text = watchRuntimeModeLabel(m),
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = chipText,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "nt-prompt-header") { WatchSectionTitle(tr("First prompt (optional)", "首条指令（可留空）")) }
            item(key = "nt-prompt-input") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = c.s1,
                    border = BorderStroke(1.dp, c.line),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                ) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        if (promptText.isEmpty()) {
                            Text(tr("What should the agent do?", "让代理帮你做什么？"), style = TrefoilType.meta, color = c.muted)
                        }
                        BasicTextField(
                            value = promptText,
                            onValueChange = { promptText = it },
                            enabled = !launchingProject,
                            maxLines = 4,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp, color = c.text),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            launchError?.let { err ->
                item(key = "nt-launch-error") {
                    Text(err, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.red)
                }
            }

            item(key = "nt-start-btn") {
                WatchActionPill(
                    label = when {
                        launchingProject -> tr("Preparing folder…", "正在注册目录…")
                        promptText.isBlank() -> tr("Open empty thread", "创建空白对话")
                        else -> tr("Start thread", "发起对话")
                    },
                    icon = if (promptText.isBlank()) TfIcons.Plus else TfIcons.Send,
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    enabled = canStart,
                    onClick = { launchWithPrompt(promptText) },
                )
            }

            if (templates.isNotEmpty()) {
                item(key = "nt-tpl-header") { WatchSectionTitle(tr("Quick phrases", "快捷短语")) }
                items(templates.take(6), key = { "nt-tpl:${it.id}" }) { tpl ->
                    WatchActionPill(
                        label = tpl.title,
                        subtitle = if (tpl.sendImmediately) tr("Start now · ${tpl.body}", "直发启动 · ${tpl.body}") else tpl.body,
                        icon = if (tpl.sendImmediately) TfIcons.Bolt else TfIcons.Insert,
                        enabled = canStart,
                        onClick = {
                            if (tpl.sendImmediately) launchWithPrompt(tpl.body)
                            else promptText = if (promptText.isBlank()) tpl.body else "$promptText\n${tpl.body}"
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchNewThreadProjectRow(
    project: Project,
    selected: Boolean,
    lastActiveAt: Long?,
    minuteClock: State<Long>,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val c = Tf.colors
    val shortPath = remember(project.path) { shortProjectPath(project.path) }
    val now = if (lastActiveAt != null) minuteClock.value else 0L
    val lastActive = remember(lastActiveAt, now) {
        lastActiveAt?.let { ts ->
            val minutes = ((now - ts).coerceAtLeast(0L) / 60_000L)
            when {
                minutes < 1 -> l10n("now", "刚刚")
                minutes < 60 -> l10n("${minutes}m", "${minutes}分前")
                minutes < 1440 -> l10n("${minutes / 60}h", "${minutes / 60}时前")
                else -> l10n("${minutes / 1440}d", "${minutes / 1440}天前")
            }
        }
    }
    val sub = remember(shortPath, lastActive) {
        listOfNotNull(shortPath.takeIf { it.isNotBlank() }, lastActive).joinToString(" · ")
    }
    WatchActionPill(
        label = project.title,
        subtitle = sub.takeIf { it.isNotBlank() },
        icon = if (selected) TfIcons.Check else TfIcons.Folder,
        containerColor = if (selected) c.accent.copy(alpha = 0.2f) else c.s2,
        contentColor = if (selected) c.accent else c.text,
        borderColor = if (selected) c.accent else null,
        enabled = enabled,
        onClick = onSelect,
    )
}

/** Remote host directory browser tailored for small round/square watch screens. */
@Composable
private fun WatchHostDirectoryBrowser(
    initialPath: String,
    onBrowse: suspend (partialPath: String, cwd: String?) -> Result<FilesystemBrowseResult>,
    onPickDirectory: (String) -> Unit,
    onBack: () -> Unit,
) {
    val c = Tf.colors
    val listState = rememberLazyListState()
    val startPath = initialPath.ifBlank { "~" }
    var requestedPath by rememberSaveable { mutableStateOf(startPath) }
    var displayPath by rememberSaveable { mutableStateOf(startPath) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<FilesystemBrowseResult?>(null) }

    LaunchedEffect(requestedPath) {
        loading = true
        error = null
        val queryPath = directoryBrowsePartialPath(requestedPath)
        onBrowse(queryPath, null).onSuccess { res ->
            result = res
            displayPath = res.parentPath.takeIf { it.isNotBlank() } ?: requestedPath
        }.onFailure { err ->
            error = err.message?.takeIf { it.isNotBlank() } ?: l10n("Could not list directory.", "无法读取目录列表。")
        }
        loading = false
    }

    val parentPath = remember(displayPath) { parentDirectoryPath(displayPath) }
    val entries = result?.entries.orEmpty()

    WatchPageScaffold(
        title = tr("Browse folders", "浏览目录"),
        subtitle = shortProjectPath(displayPath).ifEmpty { displayPath },
        onBack = onBack,
        listState = listState,
        itemSpacing = 7.dp,
    ) {
        item(key = "wdir-select-current") {
            WatchActionPill(
                label = tr("Select this folder", "选择当前目录"),
                subtitle = displayPath,
                icon = TfIcons.Check,
                containerColor = c.accent,
                contentColor = c.onAccent,
                enabled = displayPath.isNotBlank(),
                onClick = { onPickDirectory(displayPath) },
            )
        }
        if (parentPath != null && parentPath != displayPath) {
            item(key = "wdir-parent") {
                WatchActionPill(
                    label = tr("Parent folder (..)", "返回上一级 (..)"),
                    subtitle = shortProjectPath(parentPath).ifEmpty { parentPath },
                    icon = TfIcons.Back,
                    onClick = {
                        displayPath = parentPath
                        requestedPath = parentPath
                    },
                )
            }
        }
        if (loading) {
            item(key = "wdir-loading") {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = c.accent, trackColor = c.s2)
            }
        }
        error?.let { err ->
            item(key = "wdir-error") {
                Text(err, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.red)
            }
        }
        if (!loading && entries.isEmpty() && error == null) {
            item(key = "wdir-empty") {
                WatchCenteredNotice(
                    title = tr("No subfolders", "暂无子目录"),
                    body = tr("Tap 'Select this folder' above to use this directory.", "可点击上方「选择当前目录」直接使用。"),
                )
            }
        } else {
            items(entries, key = { "wdir-e:${it.fullPath}" }) { entry ->
                WatchActionPill(
                    label = entry.name,
                    icon = TfIcons.Folder,
                    onClick = {
                        displayPath = entry.fullPath
                        requestedPath = entry.fullPath
                    },
                )
            }
        }
    }
}
