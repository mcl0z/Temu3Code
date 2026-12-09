package com.tajchert.trefoil.ui.watch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*

/**
 * Full-screen Watch new-thread page modeled directly after phone [NewThreadSheet]:
 * - Working directory picker sorted by recent activity (`projectsByRecentActivity`), searchable
 *   (`searchProjects`), collapsing to a compact selected-directory pill once picked
 * - Workspace mode toggle: Current checkout (`Local`) vs New worktree (`Worktree`)
 * - Full model picker drill-in (reuses [WatchModelPickerScreen] in draft mode) + inline thinking
 *   effort / fast mode + allowed runtime mode chips (`allowedRuntimeModes`)
 * - Prompt editor (optional — blank prompt starts an empty draft thread just like phone UI) + quick phrases
 */
@Composable
internal fun WatchNewThreadScreen(
    state: ClientState,
    onBack: () -> Unit,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit,
    onStartThread: (draft: ThreadDraft, prompt: String) -> Unit,
) {
    val c = Tf.colors
    val listState = rememberLazyListState()
    val templates = LocalPromptTemplates.current.templates

    var projectId by rememberSaveable { mutableStateOf("") }
    var directoryPickerExpanded by rememberSaveable { mutableStateOf(true) }
    var projectQuery by rememberSaveable { mutableStateOf("") }
    var showAllProjects by rememberSaveable { mutableStateOf(false) }

    var modelIndex by rememberSaveable { mutableIntStateOf(-1) }
    var chosenModeWire by rememberSaveable { mutableStateOf<String?>(null) }
    var chosenEffort by rememberSaveable { mutableStateOf<String?>(null) }
    var chosenFast by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var chosenEnvWire by rememberSaveable { mutableStateOf<String?>(null) }
    var pickingModel by rememberSaveable { mutableStateOf(false) }
    var promptText by rememberSaveable { mutableStateOf("") }

    val selectedProject = remember(state.projects, projectId) {
        projectId.takeIf { it.isNotEmpty() }?.let { pid -> state.projects.firstOrNull { it.id == pid } }
    }
    val defaults = remember(state, projectId) { state.newThreadSettings(projectId.ifEmpty { null }) }
    val model = state.models.getOrNull(modelIndex) ?: defaults.model
    val reasoning = model?.reasoning?.takeIf { it.selectableChoices.isNotEmpty() }
    val baseOptions = if (model != null && model.sameModelAs(defaults.model)) defaults.options else emptyMap()
    val explicitOptions: ModelOptionValues = model?.validOptions(
        baseOptions + listOfNotNull(
            reasoning?.id?.let { id -> chosenEffort?.let { id to it } },
            chosenFast?.let { FAST_MODE_OPTION_ID to it },
        ),
    ).orEmpty()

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

    // Inline full-featured WatchModelPickerScreen when the user taps the Model selector
    if (pickingModel) {
        WatchModelPickerScreen(
            state = state,
            currentOverride = model,
            explicitOptionsOverride = explicitOptions,
            isDraft = true,
            onBack = { pickingModel = false },
            onSelectModel = { chosen ->
                val idx = state.models.indexOfFirst { it.sameModelAs(chosen) }
                if (idx >= 0) modelIndex = idx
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

    val activity = remember(state.threads) { projectActivity(state.threads) }
    val now = remember(state.threads.size) { System.currentTimeMillis() }
    val sortedProjects = remember(state.projects, activity) { projectsByRecentActivity(state.projects, activity) }
    val matchedProjects = remember(sortedProjects, projectQuery) { searchProjects(sortedProjects, projectQuery) }
    val shownProjects = if (projectQuery.isNotBlank() || showAllProjects) matchedProjects else matchedProjects.take(RECENT_PROJECT_LIMIT)
    val canStart = state.canLaunchThreads && !state.busy && selectedProject != null && model != null

    fun launchWithPrompt(text: String) {
        val proj = selectedProject ?: return
        val chosenModel = model ?: return
        val draft = ThreadDraft(
            projectId = proj.id,
            model = chosenModel,
            runtimeMode = runtimeMode,
            modelOptions = chosenModel.validOptions(explicitOptions),
            envMode = envMode,
        )
        onStartThread(draft, text.trim())
    }

    WatchPageScaffold(
        title = tr("New thread", "新建对话"),
        subtitle = selectedProject?.title ?: tr("Working directory", "选择工作目录"),
        onBack = onBack,
        listState = listState,
        itemSpacing = 8.dp,
    ) {
        // 1. Working directory selector (collapses to selected pill once picked, tap to expand again)
        item(key = "nt-dir-header") { WatchSectionTitle(tr("Working directory", "工作目录")) }

        if (selectedProject != null && !directoryPickerExpanded) {
            item(key = "nt-selected-dir") {
                Surface(
                    onClick = { directoryPickerExpanded = true },
                    shape = RoundedCornerShape(18.dp),
                    color = c.accent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, c.accent.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(TfIcons.Folder, null, Modifier.size(16.dp), tint = c.accent)
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = selectedProject.title,
                                style = TrefoilType.rowTitle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = shortProjectPath(selectedProject.path),
                                style = TrefoilType.meta.copy(fontSize = 10.sp),
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(tr("Change", "更换"), style = TrefoilType.meta.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold), color = c.accent)
                    }
                }
            }
        } else {
            if (state.projects.isEmpty()) {
                item(key = "nt-no-projects") {
                    WatchCenteredNotice(
                        title = tr("No projects", "暂无项目目录"),
                        body = tr("Open a project directory in T3 Code on desktop first.", "请先在桌面端 T3 Code 打开一个项目目录。"),
                    )
                }
            } else {
                if (state.projects.size > RECENT_PROJECT_LIMIT || projectQuery.isNotEmpty()) {
                    item(key = "nt-dir-search") {
                        WatchCompactSearchField(
                            value = projectQuery,
                            onValueChange = { projectQuery = it },
                            placeholder = tr("Filter projects…", "搜索项目目录…"),
                        )
                    }
                }
                items(shownProjects, key = { "nt-proj:${it.id}" }) { proj ->
                    val isSel = proj.id == projectId
                    val shortPath = shortProjectPath(proj.path)
                    val lastActive = activity[proj.id]?.let { ts ->
                        val minutes = ((now - ts).coerceAtLeast(0L) / 60_000L)
                        when {
                            minutes < 1 -> l10n("now", "刚刚")
                            minutes < 60 -> l10n("${minutes}m", "${minutes}分前")
                            minutes < 1440 -> l10n("${minutes / 60}h", "${minutes / 60}时前")
                            else -> l10n("${minutes / 1440}d", "${minutes / 1440}天前")
                        }
                    }
                    val sub = listOfNotNull(shortPath.takeIf { it.isNotBlank() }, lastActive).joinToString(" · ")
                    WatchActionPill(
                        label = proj.title,
                        subtitle = sub.takeIf { it.isNotBlank() },
                        icon = if (isSel) TfIcons.Check else TfIcons.Folder,
                        containerColor = if (isSel) c.accent.copy(alpha = 0.2f) else c.s2,
                        contentColor = if (isSel) c.accent else c.text,
                        borderColor = if (isSel) c.accent else null,
                        onClick = {
                            projectId = proj.id
                            directoryPickerExpanded = false
                            projectQuery = ""
                        },
                    )
                }
                if (projectQuery.isBlank() && !showAllProjects && matchedProjects.size > RECENT_PROJECT_LIMIT) {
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

        // 2. Configuration controls once a project is selected (mirrors phone NewThreadSheet)
        if (selectedProject != null) {
            // 2a. Workspace mode: Current checkout vs New worktree
            item(key = "nt-env-header") { WatchSectionTitle(tr("Workspace", "工作区方式")) }
            item(key = "nt-env-toggle") {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ThreadEnvMode.entries.forEach { option ->
                        val active = envMode == option
                        Surface(
                            onClick = { chosenEnvWire = option.wire },
                            shape = RoundedCornerShape(16.dp),
                            color = if (active) c.accent else c.s2,
                            border = BorderStroke(1.dp, if (active) c.accent else c.line),
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(option.icon, null, Modifier.size(13.dp), tint = if (active) c.onAccent else c.muted)
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = option.localizedLabel(),
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = if (active) c.onAccent else c.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // 2b. Model & thinking effort selector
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
                    enabled = state.models.isNotEmpty(),
                    shape = RoundedCornerShape(20.dp),
                    color = c.s2,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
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
                        enabled = true,
                        threadSelection = false,
                        onSetOption = { id, value ->
                            if (id == FAST_MODE_OPTION_ID && value is Boolean) chosenFast = value
                            else if (value is String) chosenEffort = value
                        },
                    )
                }
            }

            // 2c. Runtime permission mode chips (filtered by model's allowedRuntimeModes)
            item(key = "nt-mode-header") { WatchSectionTitle(tr("Runtime mode", "权限模式")) }
            item(key = "nt-mode-chips") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    allowedModes.forEach { m ->
                        val active = runtimeMode == m
                        Surface(
                            onClick = { chosenModeWire = m.wire },
                            shape = RoundedCornerShape(15.dp),
                            color = if (active) c.accent else c.s2,
                            border = BorderStroke(1.dp, if (active) c.accent else c.line),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(m.icon, null, Modifier.size(12.dp), tint = if (active) c.onAccent else c.muted)
                                Text(
                                    text = watchRuntimeModeLabel(m),
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = if (active) c.onAccent else c.text,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // 3. Prompt input (optional — blank starts an empty thread directly) + Start button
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
                            maxLines = 4,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp, color = c.text),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item(key = "nt-start-btn") {
                WatchActionPill(
                    label = if (promptText.isBlank()) tr("Open empty thread", "创建空白对话") else tr("Start thread", "发起对话"),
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
