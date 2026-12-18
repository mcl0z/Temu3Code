package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.tajchert.trefoil.ui.shell.isStartThreadChord
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.platform.platformKeyRepeatCount
import com.tajchert.trefoil.core.session.ComposerDraft
import com.tajchert.trefoil.core.session.ComposerDraftDiscard
import com.tajchert.trefoil.core.session.ComposerDraftKey
import com.tajchert.trefoil.core.session.hasContent
import com.tajchert.trefoil.core.session.sameWorkspaceDirectory
import com.tajchert.trefoil.core.session.workspaceDirectoryTitle
import kotlinx.coroutines.launch
import com.tajchert.trefoil.ui.adaptive.AdaptiveSpec
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.TfTooltip
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.windowSizeDp
import com.tajchert.trefoil.ui.adaptive.focusRing

/** Modes the model supports; an empty or missing list means every mode is allowed. */
internal fun allowedRuntimeModes(model: ModelOption?): List<RuntimeMode> =
    model?.supportedRuntimeModes?.takeIf { it.isNotEmpty() }?.let { supported -> RuntimeMode.entries.filter { it in supported } }?.takeIf { it.isNotEmpty() } ?: RuntimeMode.entries.toList()

/** Filled bars (1..4) for choice [index] of [count] selectable choices. */
/** Desktop-matching glyph for a runtime mode. */
internal val RuntimeMode.icon: ImageVector get() = when (this) {
    RuntimeMode.ApprovalRequired -> TfIcons.Lock
    RuntimeMode.AutoAcceptEdits -> TfIcons.PenLine
    RuntimeMode.Auto -> TfIcons.ShieldCheck
    RuntimeMode.FullAccess -> TfIcons.ShieldOff
}

/** Glyph for where a new thread runs. */
internal val ThreadEnvMode.icon: ImageVector get() = when (this) {
    ThreadEnvMode.Local -> TfIcons.Folder
    ThreadEnvMode.Worktree -> TfIcons.Branch
}

internal fun ThreadEnvMode.localizedLabel(): String = when (this) {
    ThreadEnvMode.Local -> l10n("Current checkout", "当前目录")
    ThreadEnvMode.Worktree -> l10n("New worktree", "新建 Worktree")
}

internal fun ThreadEnvMode.localizedDescription(): String = when (this) {
    ThreadEnvMode.Local -> l10n("Work directly in the project folder.", "直接在项目目录中工作。")
    ThreadEnvMode.Worktree -> l10n("Start in a new Git worktree on its own branch.", "在独立分支的新 Git Worktree 中启动。")
}

/**
 * Draft workspace mode hook (`Current checkout` / `New worktree`) provided by the shell via [LocalThreadEnvModeUi],
 * keeping `Conversation(...)` and `ConversationComposer(...)` signatures compact.
 */
internal data class ThreadEnvModeUi(
    val onSetEnvMode: (ThreadEnvMode) -> Unit = {},
)

internal val LocalThreadEnvModeUi = staticCompositionLocalOf { ThreadEnvModeUi() }

internal fun effortBarCount(index: Int, count: Int): Int = if (count <= 1 || index < 0) 4 else 1 + Math.round(index * 3f / (count - 1))

/** Keeps [preferred] when allowed, otherwise falls back to the first allowed mode. */
internal fun resolveRuntimeMode(preferred: RuntimeMode?, allowed: List<RuntimeMode>): RuntimeMode =
    preferred?.takeIf { it in allowed } ?: allowed.first()

/**
 * The local, unsent composer drafts as the UI sees them: [drafts] holds the new-thread drafts (settings-only ones
 * too) and reply drafts reduced to their first line, empty until [loaded]; [get] returns a full stored draft.
 * Editors write nothing before [loaded]. The callbacks write through to the view model's store.
 */
class ComposerDraftUi(
    val drafts: Map<ComposerDraftKey, ComposerDraft> = emptyMap(),
    val get: (ComposerDraftKey) -> ComposerDraft? = { drafts[it] },
    val update: (key: ComposerDraftKey, text: String, modelInstanceId: String?, model: String?, runtimeMode: String?, effort: String?, fastMode: Boolean?) -> Unit = { _, _, _, _, _, _, _ -> },
    val clear: (ComposerDraftKey) -> Unit = {},
    val discard: (ComposerDraftKey) -> ComposerDraftDiscard? = { null },
    val restore: (ComposerDraftDiscard) -> Unit = {},
    /** False (nothing changed) when the target already holds a draft; see `ComposerDraftStore.move`. */
    val move: (from: ComposerDraftKey, to: ComposerDraftKey, keepSource: Boolean) -> Boolean = { _, _, _ -> false },
    val updateText: (ComposerDraftKey, String) -> Unit = { _, _ -> },
    val loaded: Boolean = true,
    /** Optional 8-arg update that also persists `envMode` (`ThreadEnvMode.wire`); falls back to [update] when unset. */
    val updateWithEnv: ((key: ComposerDraftKey, text: String, modelInstanceId: String?, model: String?, runtimeMode: String?, effort: String?, fastMode: Boolean?, envMode: String?) -> Unit)? = null,
) {
    internal fun updateDraft(
        key: ComposerDraftKey,
        text: String,
        modelInstanceId: String?,
        model: String?,
        runtimeMode: String?,
        effort: String?,
        fastMode: Boolean?,
        envMode: String?,
    ) {
        val envWriter = updateWithEnv
        if (envWriter != null) envWriter(key, text, modelInstanceId, model, runtimeMode, effort, fastMode, envMode)
        else update(key, text, modelInstanceId, model, runtimeMode, effort, fastMode)
    }
}

/** The most recently edited new-thread draft with text for [environmentId] whose project still exists. */
internal fun recentNewThreadDraft(drafts: Map<ComposerDraftKey, ComposerDraft>, environmentId: String?, projects: List<Project>): ComposerDraft? =
    drafts.values.filter { it.key is ComposerDraftKey.NewThread && it.key.environmentId == environmentId && it.hasContent() && projects.any { p -> p.id == (it.key as ComposerDraftKey.NewThread).projectId } }
        .maxByOrNull { it.updatedAtMillis }

private fun activityMillis(value: String?): Long? = value?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }

/** A thread's activity time, as T3's `updated_at` sidebar order reads it: latest user message, else updated or created. */
private fun ThreadSummary.activityMillis(): Long? = activityMillis(latestUserMessageAt) ?: activityMillis(updatedAt) ?: activityMillis(createdAt)

/** Each project's newest thread activity (epoch millis); projects without dated threads are absent. */
internal fun projectActivity(threads: List<ThreadSummary>): Map<String, Long> =
    threads.asSequence().filter { it.deletedAt == null }.mapNotNull { t -> t.activityMillis()?.let { t.projectId to it } }
        .groupingBy { it.first }.fold(Long.MIN_VALUE) { latest, (_, time) -> maxOf(latest, time) }

/** Most recently active first (T3 sidebar `updated_at`); projects without activity follow alphabetically. */
internal fun projectsByRecentActivity(projects: List<Project>, activity: Map<String, Long>): List<Project> =
    projects.sortedWith(compareByDescending<Project> { activity[it.id] ?: Long.MIN_VALUE }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title })

/**
 * Projects matching every whitespace-separated term of [query] in their title or path, keeping [projects]' order within
 * three ranks: title starts with the query, title contains every term, then the rest (path matches).
 */
internal fun searchProjects(projects: List<Project>, query: String): List<Project> {
    val q = query.trim()
    if (q.isEmpty()) return projects
    val terms = q.split(Regex("\\s+"))
    return projects.filter { p -> terms.all { p.title.contains(it, ignoreCase = true) || p.path.contains(it, ignoreCase = true) } }
        .sortedBy { p -> when { p.title.startsWith(q, ignoreCase = true) -> 0; terms.all { p.title.contains(it, ignoreCase = true) } -> 1; else -> 2 } }
}

/** The last two segments of a workspace path (`priv/trefoil`), enough to tell same-named projects apart. */
internal fun shortProjectPath(path: String): String = path.trimEnd('/', '\\').split('/', '\\').filter { it.isNotEmpty() }.takeLast(2).joinToString("/")

/** Projects listed before "Show all"; search always lists every match. */
internal const val RECENT_PROJECT_LIMIT = 5

/**
 * New thread: pick project, model and mode, optionally type the first prompt.
 * [start] receives the draft and the prompt (blank when none); the shell starts the draft and
 * hands the prompt to the conversation, which sends it through its normal composer path.
 */
@Composable
internal fun NewThreadSheet(state: ClientState, dismiss: () -> Unit, start: (ThreadDraft, String) -> Unit, composerDrafts: ComposerDraftUi = ComposerDraftUi(), openProjectId: String? = null, onSetModelFavorite: (ModelKey, Boolean) -> Unit = { _, _ -> }) {
    // Today's bottom sheet below 600dp; a centred dialog above: 520dp in one column up to 839dp, 720x520dp in two panes from 840dp.
    val twoPane = windowSizeDp().width >= AdaptiveSpec.ExpandedMinWidth.dp
    TfAdaptiveSheet(
        onDismiss = dismiss, dialogMaxWidth = if (twoPane) NEW_THREAD_TWO_PANE_WIDTH else NEW_THREAD_MEDIUM_DIALOG_WIDTH,
        dialogMaxHeight = if (twoPane) NEW_THREAD_TWO_PANE_HEIGHT else Dp.Unspecified,
    ) { NewThreadSheetContent(state, dismiss, start, composerDrafts = composerDrafts, openProjectId = openProjectId, onSetModelFavorite = onSetModelFavorite) }
}

/** Dialog width from 600dp to 839dp windows (one column). From 840dp it is [NEW_THREAD_TWO_PANE_WIDTH] in two panes. */
private val NEW_THREAD_MEDIUM_DIALOG_WIDTH = 520.dp
private val NEW_THREAD_TWO_PANE_WIDTH = 720.dp
private val NEW_THREAD_TWO_PANE_HEIGHT = 520.dp
private val NEW_THREAD_DIRECTORY_COLUMN_WIDTH = 296.dp

/** Sheet body, separate from the [ModalBottomSheet] chrome so it renders and tests standalone. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun NewThreadSheetContent(
    state: ClientState, dismiss: () -> Unit, start: (ThreadDraft, String) -> Unit, modifier: Modifier = Modifier, initiallyCollapsed: Boolean? = null,
    composerDrafts: ComposerDraftUi = ComposerDraftUi(), openProjectId: String? = null, onSetModelFavorite: (ModelKey, Boolean) -> Unit = { _, _ -> },
) {
    val c = Tf.colors
    val extras = LocalConversationExtras.current
    val scope = rememberCoroutineScope()
    val environmentId = state.environment?.id
    // Default to no project selected unless explicitly opened for a specific project (e.g. a draft row or an issue).
    val initialProject = remember(openProjectId) { openProjectId?.let { id -> state.projects.firstOrNull { it.id == id } } }
    var projectId by rememberSaveable { mutableStateOf(initialProject?.id.orEmpty()) }
    var selectedDirectory by rememberSaveable { mutableStateOf(initialProject?.path.orEmpty()) }
    var createIfMissing by rememberSaveable { mutableStateOf(false) }
    var launchingProject by remember { mutableStateOf(false) }
    var launchError by remember { mutableStateOf<String?>(null) }
    // Model (stable (instanceId, model) key) and access stay unset (null) until the user or a stored draft picks one: the project's T3 defaults apply.
    var chosenModelInstanceId by rememberSaveable { mutableStateOf<String?>(null) }
    var chosenModelId by rememberSaveable { mutableStateOf<String?>(null) }
    var chosenMode by rememberSaveable { mutableStateOf<String?>(null) }
    var prompt by rememberSaveable { mutableStateOf(if (projectId.isNotEmpty()) composerDrafts.get(ComposerDraftKey.NewThread(environmentId.orEmpty(), projectId))?.text.orEmpty() else "") }
    // True once the user changed text, directory or settings: a draft that loads later must not overwrite that.
    var touched by rememberSaveable { mutableStateOf(false) }
    // Projects whose draft this sheet session created: only those may be moved away from; older drafts stay put.
    var createdHere by rememberSaveable { mutableStateOf(listOf<String>()) }
    // Nothing is editable before the stored drafts load, so no edit can replace a stored prompt or settings.
    val loaded = composerDrafts.loaded
    var pickerCollapsed by rememberSaveable { mutableStateOf(initiallyCollapsed ?: (initialProject != null)) }
    val matchedProject = state.projects.firstOrNull {
        (projectId.isNotEmpty() && it.id == projectId) || (selectedDirectory.isNotBlank() && sameWorkspaceDirectory(it.path, selectedDirectory))
    }
    val effectiveProjectId = matchedProject?.id.orEmpty()
    val hasDirectory = selectedDirectory.trim().isNotEmpty()
    val collapsed = pickerCollapsed && hasDirectory
    LaunchedEffect(state.projects) {
        if (projectId.isNotEmpty() && state.projects.none { it.id == projectId }) {
            projectId = state.projects.firstOrNull { sameWorkspaceDirectory(it.path, selectedDirectory) }?.id.orEmpty()
        }
    }
    fun collapsePicker() { pickerCollapsed = true }
    var chosenEffort by rememberSaveable { mutableStateOf<String?>(null) }
    var chosenFast by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var chosenEnv by rememberSaveable { mutableStateOf<String?>(null) }
    var envMenu by rememberSaveable { mutableStateOf(false) }
    var modelMenu by rememberSaveable { mutableStateOf(false) }
    val defaults = state.newThreadSettings(effectiveProjectId.ifEmpty { null })
    fun resolveChosenModel(
        instanceId: String? = chosenModelInstanceId,
        modelId: String? = chosenModelId,
        fallbackProjectId: String? = effectiveProjectId.ifEmpty { null },
    ): ModelOption? {
        val explicit = if (instanceId != null && modelId != null) {
            state.models.firstOrNull { it.instanceId == instanceId && it.model == modelId }
        } else {
            null
        }
        return explicit ?: state.newThreadSettings(fallbackProjectId).model
    }
    val model = resolveChosenModel()
    val previewDraft = model?.let { ThreadDraft(effectiveProjectId, it, RuntimeMode.Auto) }
    // Warm up per-cwd harness slash commands & skills as soon as a directory and model are picked.
    val sheetSlashTrigger = if (!state.busy && !launchingProject && loaded) detectSlashTrigger(prompt, prompt.length) else null
    val sheetSlashScanning = rememberProviderWorkspaceCommands(state, model?.instanceId, selectedDirectory, slashMenuOpen = sheetSlashTrigger != null)
    val reasoning = model?.reasoning?.takeIf { it.selectableChoices.isNotEmpty() }
    // The configured default's options (effort, Fast mode, ...) ride along while its model is used; an effort or Fast
    // mode the user picked replaces the default's.
    val baseOptions = if (model != null && model.sameModelAs(defaults.model)) defaults.options else emptyMap()
    val explicitOptions: ModelOptionValues = model?.validOptions(baseOptions + listOfNotNull(
        reasoning?.id?.let { id -> chosenEffort?.let { id to it } },
        chosenFast?.let { FAST_MODE_OPTION_ID to it },
    )).orEmpty()
    LaunchedEffect(model, reasoning) { if (chosenEffort != null && (reasoning == null || model.validOptions(mapOf(reasoning.id to chosenEffort!!)).isEmpty())) chosenEffort = null }
    LaunchedEffect(model) { if (chosenFast != null && (model == null || model.validOptions(mapOf(FAST_MODE_OPTION_ID to chosenFast!!)).isEmpty())) chosenFast = null }
    // Restore the stored draft only when explicitly opened for a specific project (never auto-select a project otherwise).
    LaunchedEffect(composerDrafts.drafts, loaded, state.models, state.projects, environmentId, openProjectId) {
        if (touched || environmentId == null || !loaded || openProjectId == null || effectiveProjectId.isEmpty()) return@LaunchedEffect
        val saved = composerDrafts.get(ComposerDraftKey.NewThread(environmentId, effectiveProjectId)) ?: return@LaunchedEffect
        if (prompt.isBlank() && saved.text.isNotBlank()) prompt = saved.text
        val savedModel = state.models.firstOrNull { it.instanceId == saved.modelInstanceId && it.model == saved.model }
        if (savedModel != null) {
            chosenModelInstanceId = savedModel.instanceId
            chosenModelId = savedModel.model
        }
        saved.runtimeMode?.let { chosenMode = it }
        saved.envMode?.let { chosenEnv = it }
        val restored = savedModel ?: resolveChosenModel(fallbackProjectId = effectiveProjectId)
        restored.offeredEffort(saved.effort)?.let { chosenEffort = it }
        restored.offeredFast(saved.fastMode)?.let { chosenFast = it }
    }
    val allowedModes = allowedRuntimeModes(model)
    val mode = resolveRuntimeMode(RuntimeMode.fromWire(chosenMode) ?: defaults.runtimeMode, allowedModes)
    val envMode = ThreadEnvMode.fromWire(chosenEnv) ?: defaults.envMode
    // Write-through: every user change goes to the store (it debounces); initial composition never writes, so it cannot
    // overwrite a draft that has not loaded yet.
    fun persist(
        text: String = prompt,
        modelInstanceId: String? = chosenModelInstanceId,
        modelId: String? = chosenModelId,
        modeWire: String = chosenMode ?: mode.wire,
        effort: String? = chosenEffort,
        fast: Boolean? = chosenFast,
        envWire: String = chosenEnv ?: envMode.wire,
        id: String = effectiveProjectId,
    ) {
        val env = environmentId ?: return
        if (id.isEmpty() || !loaded) return
        val chosen = resolveChosenModel(modelInstanceId, modelId, id)
        if (composerDrafts.get(ComposerDraftKey.NewThread(env, id)) == null && id !in createdHere) createdHere = createdHere + id
        composerDrafts.updateDraft(ComposerDraftKey.NewThread(env, id), text, chosen?.instanceId, chosen?.model, modeWire.takeIf { chosen != null }, chosen.offeredEffort(effort), chosen.offeredFast(fast), envWire)
    }
    /**
     * Picks a working directory (matching an existing project when one already owns that path).
     * Switching projects keeps any typed prompt and honors existing unsent drafts.
     */
    fun pickDirectory(path: String, matchedId: String?) {
        val cleanPath = path.trim()
        if (cleanPath.isEmpty() || !loaded) return
        touched = true
        launchError = null
        val prevProjectId = effectiveProjectId
        selectedDirectory = cleanPath
        if (matchedId == null) {
            projectId = ""
            return
        }
        if (matchedId == prevProjectId) {
            projectId = matchedId
            return
        }
        val env = environmentId
        if (env == null) { projectId = matchedId; return }
        val target = composerDrafts.get(ComposerDraftKey.NewThread(env, matchedId))
        if (target != null) {
            projectId = matchedId
            if (target.hasContent()) prompt = target.text
            state.models.firstOrNull { it.instanceId == target.modelInstanceId && it.model == target.model }?.let { matched ->
                chosenModelInstanceId = matched.instanceId
                chosenModelId = matched.model
            }
            target.runtimeMode?.let { chosenMode = it }
            chosenEnv = target.envMode
            chosenEffort = target.effort
            chosenFast = target.fastMode
            if (!target.hasContent() && prompt.isNotBlank()) {
                persist(id = matchedId)
                if (prevProjectId.isNotEmpty()) {
                    val from = ComposerDraftKey.NewThread(env, prevProjectId)
                    val source = composerDrafts.get(from)
                    if (prevProjectId in createdHere && source?.pendingLaunch == null && source != null) composerDrafts.clear(from)
                }
            }
        } else {
            if (prevProjectId.isNotEmpty() && prompt.isNotBlank()) {
                val from = ComposerDraftKey.NewThread(env, prevProjectId)
                if (composerDrafts.move(from, ComposerDraftKey.NewThread(env, matchedId), prevProjectId !in createdHere)) {
                    createdHere = createdHere + matchedId
                }
            }
            projectId = matchedId
        }
    }
    val canStart = state.canLaunchThreads && !state.busy && !launchingProject && hasDirectory && model != null
    // Ctrl/Meta+Enter starts the thread exactly as the Start button does, under the same rule, once: a held key or a second press does nothing.
    var startedByKey by remember { mutableStateOf(false) }
    // The field edits a TextFieldValue that follows the prompt (as the message box does), so the key handler can see an IME composition.
    var promptEdit by remember { mutableStateOf(TextFieldValue(prompt, TextRange(prompt.length))) }
    val promptValue = if (promptEdit.text == prompt) promptEdit else TextFieldValue(prompt, TextRange(prompt.length))

    val defaultCreateError = tr("Could not add this working directory as a project.", "无法将该工作目录创建为项目。")
    fun launchThread() {
        val chosenModel = model ?: return
        if (!canStart) return
        val existing = matchedProject
        if (existing != null) {
            start(ThreadDraft(existing.id, chosenModel, mode, modelOptions = chosenModel.validOptions(explicitOptions), envMode = envMode), prompt)
            return
        }
        val ensureProject = extras.onEnsureProjectForDirectory
        if (ensureProject == null) {
            launchError = defaultCreateError
            startedByKey = false
            return
        }
        launchingProject = true
        launchError = null
        val targetDir = selectedDirectory.trim()
        val shouldCreateMissing = createIfMissing
        val options = chosenModel.validOptions(explicitOptions)
        val chosenEnvMode = envMode
        scope.launch {
            val result = ensureProject(targetDir, shouldCreateMissing)
            launchingProject = false
            result.onSuccess { created ->
                projectId = created.id
                selectedDirectory = created.path
                start(ThreadDraft(created.id, chosenModel, mode, modelOptions = options, envMode = chosenEnvMode), prompt)
            }.onFailure { err ->
                startedByKey = false
                launchError = err.message?.takeIf { it.isNotBlank() } ?: defaultCreateError
            }
        }
    }

    val activity = remember(state.threads) { projectActivity(state.threads) }
    val fixedClock = LocalFixedClock.current
    val now = remember { fixedClock ?: System.currentTimeMillis() }

    // The layout pieces are shared by the one-column body (phone sheet, 520dp dialog) and the two-pane body (720dp dialog).
    val titleRow: @Composable () -> Unit = {
        Row(Modifier.padding(start = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("New thread", "新建对话"), style = MaterialTheme.typography.headlineSmall, color = c.text, modifier = Modifier.weight(1f))
            TfIconButton(TfIcons.Close, tr("Close", "关闭"), dismiss, Modifier.size(48.dp), tint = c.text)
        }
    }
    val directoryPicker: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("WORKING DIRECTORY", "工作目录"), style = TrefoilType.section, color = c.muted, modifier = Modifier.weight(1f))
        }
        AnimatedContent(
            selectedDirectory.takeIf { collapsed }, label = "directoryPicker",
            transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(100)) using SizeTransform(clip = false) },
        ) { target ->
            if (target != null) {
                SelectedDirectoryPill(target, matchedProject) { pickerCollapsed = false }
            } else {
                WorkingDirectoryPicker(
                    projects = state.projects,
                    activity = activity,
                    now = now,
                    selectedDirectory = selectedDirectory,
                    createIfMissing = createIfMissing,
                    onCreateIfMissingChange = { createIfMissing = it },
                    onSelectDirectory = { path, id -> pickDirectory(path, id); collapsePicker() },
                    onBrowseFilesystem = extras.onBrowseFilesystem,
                    compactColumn = false,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        }
    }

    // Two panes keep the working-directory browser open on the left while composing on the right.
    val directoryColumn: @Composable () -> Unit = {
        Column(Modifier.width(NEW_THREAD_DIRECTORY_COLUMN_WIDTH).fillMaxHeight().background(c.rail)) {
            Text(tr("WORKING DIRECTORY", "工作目录"), style = TrefoilType.section, color = c.muted, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp))
            WorkingDirectoryPicker(
                projects = state.projects,
                activity = activity,
                now = now,
                selectedDirectory = selectedDirectory,
                createIfMissing = createIfMissing,
                onCreateIfMissingChange = { createIfMissing = it },
                onSelectDirectory = { path, id -> pickDirectory(path, id) },
                onBrowseFilesystem = extras.onBrowseFilesystem,
                compactColumn = true,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp).padding(bottom = 10.dp),
            )
        }
    }

    val editor: @Composable (Dp, Boolean) -> Unit = { top, collapsesPicker ->
        val activeSlash = if (!state.busy && !launchingProject && loaded && promptValue.selection.collapsed) {
            detectSlashTrigger(promptValue.text, promptValue.selection.end)
        } else null
        val sheetTemplates = LocalPromptTemplates.current.templates
        val sheetSlashItems = remember(activeSlash, state.providerCommands, state.providers, model, selectedDirectory, effectiveProjectId, sheetTemplates) {
            if (activeSlash == null) emptyList()
            else buildSlashMenuItems(activeSlash, state, previewDraft, hasAttachments = false, cwd = selectedDirectory, templates = sheetTemplates)
        }
        if (activeSlash != null && (sheetSlashItems.isNotEmpty() || sheetSlashScanning)) {
            Box(Modifier.padding(top = top)) {
                SlashCommandMenu(
                    items = sheetSlashItems,
                    onSelect = { item ->
                        when (val action = item.action) {
                            SlashMenuAction.OpenModelPicker -> {
                                val next = applySlashMenuSelection(promptValue, activeSlash, "")
                                promptEdit = next; prompt = next.text; touched = true; persist(text = next.text)
                                modelMenu = true
                            }
                            SlashMenuAction.ArmFreshSession -> Unit
                            is SlashMenuAction.InsertText -> {
                                val next = applySlashMenuSelection(promptValue, activeSlash, action.replacement)
                                promptEdit = next; prompt = next.text; touched = true; persist(text = next.text)
                            }
                            is SlashMenuAction.ApplyTemplate -> {
                                val next = applySlashMenuSelection(promptValue, activeSlash, action.renderedText)
                                promptEdit = next; prompt = next.text; touched = true; persist(text = next.text)
                            }
                        }
                    },
                    loading = sheetSlashScanning,
                    providerLabel = activeSlashProviderLabel(state, model?.instanceId),
                )
            }
        }
        Column(Modifier.padding(top = if (activeSlash != null && (sheetSlashItems.isNotEmpty() || sheetSlashScanning)) 0.dp else top).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.s1).border(1.dp, c.line, RoundedCornerShape(24.dp))) {
            val promptEditable = !state.busy && !launchingProject && loaded
            val promptStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 24.sp)
            val promptColors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
                cursorColor = c.accent, focusedPlaceholderColor = c.muted, unfocusedPlaceholderColor = c.muted,
            )
            val promptInteraction = remember { MutableInteractionSource() }
            val promptFocused by promptInteraction.collectIsFocusedAsState()
            val promptScroll = rememberMultilineFieldScroll(promptValue, 10, promptStyle, verticalPadding = 32.dp)
            CompositionLocalProvider(LocalTextSelectionColors provides promptColors.textSelectionColors) {
                BasicTextField(
                    value = promptValue,
                    onValueChange = { promptEdit = it; if (it.text != prompt) { prompt = it.text; touched = true; persist(text = it.text) } },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(TextFieldDefaults.MinWidth, TextFieldDefaults.MinHeight).heightIn(min = 140.dp).then(promptScroll.modifier)
                        .onFocusChanged { if (it.isFocused && collapsesPicker && hasDirectory) collapsePicker() },
                    enabled = promptEditable,
                    minLines = 5,
                    interactionSource = promptInteraction,
                    onTextLayout = promptScroll.onTextLayout,
                    textStyle = promptStyle.copy(color = when { !promptEditable -> promptColors.disabledTextColor; promptFocused -> promptColors.focusedTextColor; else -> promptColors.unfocusedTextColor }),
                    cursorBrush = SolidColor(promptColors.cursorColor),
                    decorationBox = { inner ->
                        TextFieldDefaults.DecorationBox(
                            value = promptValue.text,
                            innerTextField = { Box(promptScroll.textModifier) { inner() } },
                            enabled = promptEditable,
                            singleLine = false,
                            visualTransformation = VisualTransformation.None,
                            interactionSource = promptInteraction,
                            placeholder = { Text(tr("What should the agent do?", "让代理帮你做什么？"), fontSize = 17.sp, lineHeight = 24.sp) },
                            colors = promptColors,
                        )
                    },
                )
            }
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                val startLabel = tr("Start", "开始")
                TfTooltip(startLabel) { FilledIconButton(
                    onClick = ::launchThread, enabled = canStart, modifier = Modifier.size(48.dp).focusRing().handPointer(canStart),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.accent, contentColor = c.onAccent, disabledContainerColor = c.accent.copy(alpha = .35f), disabledContentColor = c.onAccent.copy(alpha = .7f)),
                ) {
                    if (launchingProject) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = c.onAccent)
                    } else {
                        Icon(TfIcons.Send, startLabel)
                    }
                } }
            }
        }

        FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var effortMenu by remember { mutableStateOf(false) }
            var modeMenu by remember { mutableStateOf(false) }
            Box {
                val modelsLoading = modelPickerLoading(state.models, state.connection)
                val activeProvider = remember(model?.instanceId, state.providers) {
                    model?.instanceId?.let { id -> state.providers.firstOrNull { it.instanceId == id } }
                }
                val driver = activeProvider?.driver ?: modelDriver(model, state.providers)
                SheetPill(
                    label = modelPillLabel(model, explicitOptions, modelsLoading, empty = tr("No models", "暂无模型")),
                    icon = TfIcons.Sparkle,
                    description = modelPillDescription(model, explicitOptions, modelsLoading),
                    enabled = state.models.isNotEmpty() || modelsLoading,
                    leading = {
                        if (driver != null) {
                            ProviderAccountMark(driver, activeProvider, state.providers, iconSize = 16.dp, badgeBorderColor = c.s2)
                        } else {
                            ModelPillIcon(null, 16.dp)
                        }
                    },
                ) { modelMenu = true }
                if (modelMenu) ModelPickerSheet(
                    models = state.models, providers = state.providers, current = model, explicit = explicitOptions, enabled = loaded, dismiss = { modelMenu = false },
                    onSetModel = { option ->
                        val matched = state.models.firstOrNull { it.sameModelAs(option) }
                        if (matched != null && loaded) {
                            chosenModelInstanceId = matched.instanceId
                            chosenModelId = matched.model
                            touched = true
                            persist(modelInstanceId = matched.instanceId, modelId = matched.model)
                        }
                    },
                    // An effort pick takes the chosenEffort path, the Fast switch the chosenFast one; both persist with the draft.
                    onSetModelOption = { id, value ->
                        val effortId = model?.reasoning?.id
                        if (loaded && id == effortId && value is String) { chosenEffort = value; touched = true; persist(effort = value) }
                        else if (loaded && id == FAST_MODE_OPTION_ID && value is Boolean && model?.fastMode != null) { chosenFast = value; touched = true; persist(fast = value) }
                    },
                    preferences = state.modelPreferences, canWriteSettings = state.canWriteSettings, onToggleFavorite = onSetModelFavorite, showFast = true,
                    loading = modelsLoading,
                    runtimeMode = mode,
                    onSetRuntimeMode = { option ->
                        if (loaded) {
                            chosenMode = option.wire
                            touched = true
                            persist(modeWire = option.wire)
                        }
                    },
                )
            }
            if (model != null && reasoning != null) {
                val choices = reasoning.selectableChoices
                val current = reasoningChoice(model, explicitOptions)
                val currentIndex = choices.indexOfFirst { it.id == current?.id }
                val currentLabel = current?.label ?: tr("Default", "默认")
                val reasoningTitle = if (reasoning.label.isBlank() || reasoning.label == "Reasoning") tr("Reasoning", "推理深度") else reasoning.label
                Box {
                    SheetPill(null, TfIcons.effort(effortBarCount(currentIndex, choices.size)), tr("$reasoningTitle: $currentLabel", "$reasoningTitle：$currentLabel")) { effortMenu = true }
                    DropdownMenu(effortMenu, { effortMenu = false }, containerColor = c.sheet, shape = RoundedCornerShape(16.dp)) {
                        choices.forEachIndexed { index, option ->
                            DropdownMenuItem(
                                text = { Column { Text(option.label); option.description?.let { Text(it, style = TrefoilType.meta, color = c.muted) } } },
                                leadingIcon = { Icon(TfIcons.effort(effortBarCount(index, choices.size)), null, Modifier.size(18.dp), tint = c.muted) },
                                trailingIcon = { if (option.id == current?.id) Icon(TfIcons.Check, null, Modifier.size(18.dp), tint = c.accent) },
                                onClick = { if (loaded) { chosenEffort = option.id; touched = true; persist(effort = option.id) }; effortMenu = false })
                        }
                    }
                }
            }
            Box {
                SheetPill(null, mode.icon, tr("Access: ${mode.label}", "权限：${mode.label}")) { modeMenu = true }
                DropdownMenu(modeMenu, { modeMenu = false }, containerColor = c.sheet, shape = RoundedCornerShape(16.dp)) {
                    allowedModes.forEach { option ->
                        DropdownMenuItem(
                            text = { Column { Text(option.label); Text(option.description, style = TrefoilType.meta, color = c.muted) } },
                            leadingIcon = { Icon(option.icon, null, Modifier.size(18.dp), tint = c.muted) },
                            trailingIcon = { if (option == mode) Icon(TfIcons.Check, null, Modifier.size(18.dp), tint = c.accent) },
                            onClick = { if (loaded) { chosenMode = option.wire; touched = true; persist(modeWire = option.wire) }; modeMenu = false })
                    }
                }
            }
            Box {
                val envLabel = envMode.localizedLabel()
                SheetPill(null, envMode.icon, tr("Workspace: $envLabel", "工作区：$envLabel")) { envMenu = true }
                DropdownMenu(envMenu, { envMenu = false }, containerColor = c.sheet, shape = RoundedCornerShape(16.dp)) {
                    ThreadEnvMode.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Column { Text(option.localizedLabel()); Text(option.localizedDescription(), style = TrefoilType.meta, color = c.muted) } },
                            leadingIcon = { Icon(option.icon, null, Modifier.size(18.dp), tint = c.muted) },
                            trailingIcon = { if (option == envMode) Icon(TfIcons.Check, null, Modifier.size(18.dp), tint = c.accent) },
                            onClick = { if (loaded) { chosenEnv = option.wire; touched = true; persist(envWire = option.wire) }; envMenu = false })
                    }
                }
            }
        }
        if (launchError != null) {
            Text(launchError.orEmpty(), style = TrefoilType.meta, color = c.red, modifier = Modifier.padding(start = 4.dp, top = 10.dp))
        }
        if (state.models.isEmpty() && !modelPickerLoading(state.models, state.connection)) Text(tr("No models reported by this environment. Reconnect to refresh configuration.", "当前环境未报告任何模型，请重连以刷新配置。"), style = TrefoilType.meta, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 10.dp))
        val directoryStatus = when {
            !hasDirectory -> tr("Choose a working directory first — it becomes the project for this thread.", "请先选择一个工作目录，该目录将自动作为本次对话的项目。")
            matchedProject != null -> tr("Project: ${matchedProject.title} (${shortProjectPath(matchedProject.path).ifEmpty { matchedProject.path }})", "将使用已有项目：${matchedProject.title}（${shortProjectPath(matchedProject.path).ifEmpty { matchedProject.path }}）")
            else -> tr("Starting will add \"${workspaceDirectoryTitle(selectedDirectory)}\" as a project.", "点击开始后将自动把“${workspaceDirectoryTitle(selectedDirectory)}”设为项目。")
        }
        Text(directoryStatus, style = TrefoilType.meta, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 10.dp))
    }

    // The container's own width picks the layout: the 720dp dialog is two panes, the 520dp dialog and the phone sheet one column.
    BoxWithConstraints(modifier.fillMaxWidth().onPreviewKeyEvent { event ->
        if (!isStartThreadChord(event)) return@onPreviewKeyEvent false
        // While the IME composes, the key belongs to it (the message box does the same): starting now would send half-composed text.
        if (promptValue.composition != null) return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown && platformKeyRepeatCount(event.nativeKeyEvent) == 0 && canStart && !startedByKey) {
            startedByKey = true
            launchThread()
        }
        true
    }) {
        if (maxWidth >= AdaptiveSpec.DialogNewThreadWidth.dp) {
            val height = if (constraints.hasBoundedHeight) minOf(maxHeight, NEW_THREAD_TWO_PANE_HEIGHT) else NEW_THREAD_TWO_PANE_HEIGHT
            Row(Modifier.fillMaxWidth().height(height)) {
                directoryColumn()
                VerticalDivider(color = c.line)
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp)) {
                    titleRow()
                    editor(0.dp, false)
                }
            }
        } else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 20.dp)) {
            titleRow()
            directoryPicker()
            editor(16.dp, true)
        }
    }
}

/** One project in the picker: tile, title, and when it was last active plus where it lives. */
@Composable
internal fun ProjectRow(project: Project, selected: Boolean, lastActive: String?, onClick: () -> Unit) {
    val c = Tf.colors
    val shape = RoundedCornerShape(12.dp)
    val detail = listOfNotNull(lastActive?.takeIf { it.isNotEmpty() }, shortProjectPath(project.path).takeIf { it.isNotEmpty() && it != project.title }).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(if (selected) c.accentSoft else Color.Transparent)
            .focusRing().handPointer().clickable(role = Role.RadioButton, onClick = onClick).semantics(mergeDescendants = true) { this.selected = selected }
            .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProjectTile(project.title, size = 32.dp, key = project.id)
        Column(Modifier.weight(1f)) {
            Text(project.title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, style = TrefoilType.meta, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(TfIcons.Check, null, Modifier.size(18.dp), tint = c.accent)
    }
}

@Composable
private fun SheetPill(label: String?, icon: ImageVector, description: String, enabled: Boolean = true, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val c = Tf.colors
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.height(36.dp).clip(shape).background(c.s2, shape).focusRing().handPointer(enabled).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }.padding(horizontal = if (label == null) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (label == null) 4.dp else 6.dp),
    ) {
        if (leading != null) Box(Modifier.alpha(if (enabled) 1f else .5f)) { leading() }
        else Icon(icon, null, Modifier.size(if (label == null) 18.dp else 14.dp), tint = if (enabled) c.text else c.muted)
        if (label != null) Text(label, Modifier.weight(1f, fill = false), style = TrefoilType.meta, color = if (enabled) c.text else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(TfIcons.ChevronDown, null, Modifier.size(14.dp), tint = c.muted)
    }
}

/** [effort] when [this] model offers it, so a pick made for another model is never stored or restored. */
private fun ModelOption?.offeredEffort(effort: String?): String? =
    effort?.takeIf { e -> this?.reasoning?.id?.let { offersOptionValue(it, e) } == true }

/** [fast] when [this] model has the Fast mode switch. */
private fun ModelOption?.offeredFast(fast: Boolean?): Boolean? = fast?.takeIf { this?.offersOptionValue(FAST_MODE_OPTION_ID, it) == true }
