package com.tajchert.trefoil.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.ModelPickerSheet
import com.tajchert.trefoil.ui.ProjectRow
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.modelPillLabel
import com.tajchert.trefoil.ui.providerDisplayName
import com.tajchert.trefoil.ui.reasoningChoice
import com.tajchert.trefoil.ui.searchProjects
import com.tajchert.trefoil.ui.tr
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Include an empty option list when switching models so a partial settings merge cannot carry stale effort. */
internal fun ModelDefault.settingsValue(): Map<String, Any> = mapOf(
    "instanceId" to instanceId,
    "model" to model,
    "options" to options.map { (id, value) -> mapOf("id" to id, "value" to value) },
)

/** Local one-field intent. The session expands it against the live project entry before sending. */
internal fun projectDefaultChange(projectId: String, key: String, value: Any?): Map<String, Any?> =
    mapOf("projectSettingsOverrides" to mapOf(projectId to mapOf(key to value)))

internal data class WritingChoices(
    val providers: List<ProviderInstance>,
    val models: List<ModelOption>,
    val reviewModels: List<ModelOption>,
)

/** Text-only APIs appear in two pickers. They must never become agent, review or fallback models. */
internal fun writingChoices(
    providers: List<ProviderInstance>,
    models: List<ModelOption>,
    settings: ServerSettingsState,
    loaded: Map<String, List<ModelOption>>,
): WritingChoices {
    val generators = settings.textGenerators
    val agents = providers.associateBy { it.instanceId }
    val capable = models.filter { agents[it.instanceId]?.supportsTextGeneration != false }
    val review = capable.filter { agents[it.instanceId]?.investigatesCheckout != false }
    val writingProviders = providers.filterNot { it.instanceId in generators }.toMutableList()
    val writingModels = capable.filterNot { it.instanceId in generators }.toMutableList()
    val saved = listOfNotNull(settings.textGenerationModelSelection, settings.sourceControlWriterModelSelection)
    for ((id, generator) in generators) {
        if (!generator.enabled) continue
        writingProviders += ProviderInstance(id, "textGenerator", generator.label, investigatesCheckout = false)
        val discovered = loaded[id].orEmpty()
        writingModels += discovered
        // Keep an existing selection visible before loading and if the API no longer lists it.
        saved.filter { it.instanceId == id }.distinctBy { it.model }.forEach { selection ->
            if (discovered.none { it.model == selection.model }) writingModels += ModelOption(id, selection.model)
        }
    }
    return WritingChoices(writingProviders, writingModels, review)
}

@Composable
internal fun ModelDefaultsSettings(state: ClientState, actions: SettingsActions, enabled: Boolean) {
    val settings = state.serverSettings
    val writable = enabled && state.connection == ConnectionStatus.Connected && state.canWriteSettings && state.shellLive
    val models = remember(state.models, state.modelPreferences.hiddenModels, state.providers) {
        val unavailable = state.providers.filter {
            !it.enabled || it.installed == false || it.availability == "unavailable" || it.authStatus == "unauthenticated"
        }.mapTo(mutableSetOf()) { it.instanceId }
        state.defaultableModels().filterNot { it.instanceId in unavailable }
    }
    val reset = tr("Reset", "重置")
    val automatic = tr("Automatic", "自动选择")
    val followGenerator = tr("Use the text generation model", "跟随文本生成模型")
    val environmentId = state.environment?.id
    var loaded by remember(environmentId, writable, settings.textGenerators) {
        mutableStateOf(emptyMap<String, List<ModelOption>>())
    }
    val choices = remember(
        models, state.providers, settings.textGenerators, loaded,
        settings.textGenerationModelSelection, settings.sourceControlWriterModelSelection,
    ) { writingChoices(state.providers, models, settings, loaded) }
    @Composable
    fun row(field: String, title: String, selection: ModelDefault?, empty: String, canReset: Boolean = true) {
        val writing = field == "textGenerationModelSelection" || field == "sourceControlWriterModelSelection"
        SettingsModelRow(
            title, state, selection, empty, writable && field in settings.reportedKeys,
            onChange = { choice ->
                if (choice != null || canReset) actions.onUpdateServerSettings(mapOf(field to choice?.settingsValue()))
            },
            resetLabel = reset.takeIf { canReset && selection != null },
            models = when {
                writing -> choices.models
                field == "reviewGuideModelSelection" -> choices.reviewModels
                else -> models
            },
            providers = if (writing) choices.providers else state.providers,
        )
    }

    SectionLabel(tr("Model defaults", "模型默认值"))
    SettingsCard {
        row("defaultModelSelection", tr("New conversations", "新建对话"), state.defaultModelSelection, automatic)
        row("fallbackModelSelection", tr("Fallback at usage limit", "达到用量上限时的备用模型"), settings.fallbackModelSelection, tr("Off", "关闭"))
        HorizontalDivider(color = Tf.colors.line)
        if (environmentId != null && settings.textGenerators.any { it.value.enabled } &&
            ("textGenerationModelSelection" in settings.reportedKeys || "sourceControlWriterModelSelection" in settings.reportedKeys)
        ) {
            Text(
                tr("Load models from a text generator for text, commit messages and PRs.", "加载文本生成服务的模型，用于生成文本、提交说明和 PR 文案。"),
                style = TrefoilType.meta, color = Tf.colors.muted,
            )
            for ((id, generator) in settings.textGenerators) {
                if (!generator.enabled) continue
                key(environmentId, writable, settings.textGenerators, id) {
                    GeneratorRow(generator.label, writable, loaded[id]?.size) { refresh ->
                        val result = actions.onListTextGeneratorModels(environmentId, id, refresh)
                        currentCoroutineContext().ensureActive()
                        loaded = loaded + (id to result)
                    }
                }
            }
        }
        row("textGenerationModelSelection", tr("Text generation", "文本生成"), settings.textGenerationModelSelection, automatic, canReset = false)
        row("sourceControlWriterModelSelection", tr("Commit and PR writing", "提交与 PR 文案"), settings.sourceControlWriterModelSelection, followGenerator)
        row("reviewGuideModelSelection", tr("Review guides", "审查指南"), settings.reviewGuideModelSelection, tr("Use the writer or an available coding agent", "跟随写作模型或使用可用的编程代理"))
    }
    if (state.projects.isNotEmpty()) {
        key(state.environment?.id) {
            ProjectDefaults(state, actions, writable && "projectSettingsOverrides" in settings.reportedKeys, models)
        }
    }
}

@Composable
private fun GeneratorRow(label: String, enabled: Boolean, count: Int?, load: suspend (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = TrefoilType.rowTitle, color = Tf.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (failed) {
                Text(tr("Could not load models.", "加载模型失败。"), style = TrefoilType.meta, color = Tf.colors.amber)
            } else if (count != null) {
                Text(tr("Models: $count", "模型数量：$count"), style = TrefoilType.meta, color = Tf.colors.muted)
            }
        }
        TextButton(
            enabled = enabled && !loading,
            onClick = {
                if (loading) return@TextButton
                loading = true
                failed = false
                scope.launch {
                    try {
                        load(count != null)
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        failed = true
                    } finally {
                        loading = false
                    }
                }
            },
        ) {
            Text(when {
                loading -> tr("Loading…", "读取中…")
                failed -> tr("Retry", "重试")
                count != null -> tr("Refresh", "刷新")
                else -> tr("Load models", "加载模型")
            })
        }
    }
}

@Composable
internal fun SettingsModelRow(
    title: String,
    state: ClientState,
    selection: ModelDefault?,
    emptyLabel: String,
    enabled: Boolean,
    onChange: (ModelDefault?) -> Unit,
    resetLabel: String? = null,
    models: List<ModelOption> = state.defaultableModels(),
    providers: List<ProviderInstance> = state.providers,
) {
    val current = remember(models, selection) {
        selection?.let { pick ->
            models.firstOrNull { it.instanceId == pick.instanceId && it.model == pick.model }
                ?: models.firstOrNull { it.instanceId == pick.instanceId && pick.model in it.aliases }
        }
    }
    val display = when {
        selection == null -> emptyLabel
        current == null -> selection.instanceId + " · " + selection.model + " · " + tr("Unavailable", "不可用")
        else -> {
            val provider = providers.firstOrNull { it.instanceId == current.instanceId }
            val effort = reasoningChoice(current, selection.options)?.label
            listOfNotNull(provider?.let(::providerDisplayName) ?: current.instanceId, modelPillLabel(current, selection.options), effort)
                .joinToString(" · ")
        }
    }
    var open by remember(state.environment?.id, enabled) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            DefaultsSelector(title, display, enabled && models.isNotEmpty()) { open = true }
            if (open && enabled && models.isNotEmpty()) {
                ModelPickerSheet(
                    models = models, providers = providers, current = current,
                    explicit = selection?.options.orEmpty(), enabled = enabled, dismiss = { open = false },
                    preferences = state.modelPreferences,
                    onSetModel = { model ->
                        if (!model.sameModelAs(current)) onChange(ModelDefault(model.instanceId, model.model))
                    },
                    onSetModelOption = { id, value ->
                        if (current != null && selection != null && current.offersOptionValue(id, value)) {
                            onChange(selection.copy(options = selection.options + (id to value)))
                        }
                    },
                )
            }
        }
        if (resetLabel != null) TextButton(enabled = enabled, onClick = { onChange(null) }) { Text(resetLabel) }
    }
}

@Composable
private fun DefaultsSelector(title: String, detail: String, enabled: Boolean, onClick: () -> Unit) {
    val c = Tf.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
            .focusRing().handPointer(enabled).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = TrefoilType.rowTitle, color = if (enabled) c.text else c.muted)
            Text(detail, style = TrefoilType.meta, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(TfIcons.ChevronDown, null, Modifier.size(18.dp), tint = c.muted)
    }
}

@Composable
private fun ProjectDefaults(state: ClientState, actions: SettingsActions, enabled: Boolean, models: List<ModelOption>) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val project = state.projects.firstOrNull { it.id == selectedId }
    val inherit = tr("Use server default", "跟随服务端默认值")
    SectionLabel(tr("Project defaults", "项目默认值"))
    SettingsCard {
        DefaultsSelector(
            project?.title ?: tr("Choose a project", "选择项目"),
            project?.path?.takeIf { it.isNotBlank() } ?: tr("Applies to new conversations in one project.", "仅影响该项目中新建的对话。"),
            enabled = true,
        ) { picking = true }
        if (picking) {
            ProjectPicker(state.projects, project?.id, onDismiss = { picking = false }) {
                selectedId = it
                picking = false
            }
        }
        if (project == null) return@SettingsCard
        key(project.id) {
            val defaults = state.projectDefaults[project.id]
            val automatic = project.id in state.serverSettings.automaticModelProjects
            val disabled = state.serverSettings.disabledProjectProviders[project.id].orEmpty()
            val available = remember(models, disabled) { models.filterNot { it.instanceId in disabled } }
            fun change(field: String, value: Any?) {
                if (enabled) actions.onUpdateServerSettings(projectDefaultChange(project.id, field, value))
            }
            HorizontalDivider(color = Tf.colors.line)
            SettingsModelRow(
                tr("Default model", "默认模型"), state, defaults?.model,
                if (automatic) tr("Automatic", "自动选择") else inherit,
                enabled, onChange = { change("defaultModelSelection", it?.settingsValue()) },
                resetLabel = tr("Inherit", "跟随默认").takeIf { defaults?.model != null || automatic },
                models = available,
            )
            var permissions by remember(enabled) { mutableStateOf(false) }
            val target = if (permissions && enabled) state.projectRuntimeTarget(project.id) else null
            var limits by remember(target) { mutableStateOf(emptyMap<RuntimeMode, RuntimeModeLimitReason>()) }
            if (target != null) LaunchedEffect(target) {
                try {
                    val result = actions.onRuntimeModeLimits(target)
                    currentCoroutineContext().ensureActive()
                    limits = result
                } catch (_: Exception) {
                    // Older servers do not implement this query. Only mark a known limitation.
                    currentCoroutineContext().ensureActive()
                }
            }
            Box {
                DefaultsSelector(
                    tr("Runtime permission", "运行权限"),
                    defaults?.runtimeMode?.let { localizedRuntimeModeLabel(it) } ?: inherit,
                    enabled,
                ) { permissions = true }
                DropdownMenu(expanded = permissions, onDismissRequest = { permissions = false }, containerColor = Tf.colors.sheet) {
                    (listOf(null) + RuntimeMode.entries).forEach { mode ->
                        // The upstream contract keeps the mode selectable even if it cannot run here.
                        val limit = mode?.let { limits[it] }
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(mode?.let { localizedRuntimeModeLabel(it) } ?: inherit)
                                    if (limit != null) Text(runtimeLimitLabel(limit), style = TrefoilType.meta, color = Tf.colors.amber)
                                }
                            },
                            trailingIcon = { if (mode == defaults?.runtimeMode) Icon(TfIcons.Check, null, tint = Tf.colors.accent) },
                            onClick = {
                                permissions = false
                                if (defaults?.runtimeMode != mode) change("defaultRuntimeMode", mode?.wire)
                            },
                        )
                    }
                }
            }
            Text(tr("New thread environment", "新建对话环境"), style = TrefoilType.rowTitle, color = Tf.colors.text)
            SettingsSegmentedSelector<ThreadEnvMode?>(
                options = listOf(
                    null to tr("Inherit", "跟随默认"),
                    ThreadEnvMode.Local to tr("Local", "本地目录"),
                    ThreadEnvMode.Worktree to tr("Worktree", "工作树"),
                ),
                selected = defaults?.envMode,
                enabled = enabled,
                onSelect = { mode -> if (mode != defaults?.envMode) change("defaultThreadEnvMode", mode?.wire) },
            )
        }
    }
}

@Composable
internal fun runtimeLimitLabel(reason: RuntimeModeLimitReason): String = when (reason) {
    RuntimeModeLimitReason.Managed -> tr("Unavailable under managed settings", "受管理员设置限制，当前不可用")
    RuntimeModeLimitReason.User -> tr("Unavailable under user settings", "受用户设置限制，当前不可用")
    RuntimeModeLimitReason.Project -> tr("Unavailable under project settings", "受项目设置限制，当前不可用")
    RuntimeModeLimitReason.Settings -> tr("Unavailable under current settings", "受当前设置限制，暂不可用")
}

@Composable
internal fun ProjectPicker(projects: List<Project>, selectedId: String?, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(projects, query) { searchProjects(projects, query) }
    TfAdaptiveSheet(onDismiss, dialogMaxWidth = 500.dp, dialogMaxHeight = 600.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, modifier = Modifier.weight(1f), singleLine = true,
                    placeholder = { Text(tr("Find a project or path", "搜索项目或路径")) },
                )
                TfIconButton(TfIcons.Close, tr("Close", "关闭"), onDismiss)
            }
            if (matches.isEmpty()) Text(tr("No matching projects", "没有匹配的项目"), color = Tf.colors.muted)
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                items(matches, key = { it.id }) { option ->
                    ProjectRow(option, option.id == selectedId, lastActive = null) { onSelect(option.id) }
                }
            }
        }
    }
}
