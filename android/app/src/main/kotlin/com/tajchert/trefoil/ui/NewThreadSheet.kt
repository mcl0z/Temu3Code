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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.tajchert.trefoil.ui.shell.isStartThreadChord
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.addproject.*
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
import com.tajchert.trefoil.ui.adaptive.zoomedWindowSizeDp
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
    /** Optional writer for runtime, worktree and provider options; falls back to [update] when unset. */
    val updateWithEnv: ((key: ComposerDraftKey, text: String, modelInstanceId: String?, model: String?, runtimeMode: String?, effort: String?, fastMode: Boolean?, envMode: String?, options: ModelOptionValues) -> Unit)? = null,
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
        options: ModelOptionValues,
    ) {
        val envWriter = updateWithEnv
        if (envWriter != null) envWriter(key, text, modelInstanceId, model, runtimeMode, effort, fastMode, envMode, options)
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

/** Index in [ClientState.models] of the model a stored draft may bring back; -1 when it is gone or may not be a default. */
internal fun ClientState.rememberedModelIndex(instanceId: String?, model: String?): Int =
    models.indexOfFirst { it.instanceId == instanceId && it.model == model && it in defaultableModels() }

/** True for a model the catalog offers that a new thread may not default to. */
private fun ClientState.isHiddenModel(instanceId: String?, model: String?): Boolean =
    rememberedModelIndex(instanceId, model) < 0 && models.any { it.instanceId == instanceId && it.model == model }

/** The last two segments of a workspace path (`priv/trefoil`), enough to tell same-named projects apart. */
internal fun shortProjectPath(path: String): String = path.trimEnd('/', '\\').split('/', '\\').filter { it.isNotEmpty() }.takeLast(2).joinToString("/")

/** Projects listed before "Show all"; search always lists every match. */
internal const val RECENT_PROJECT_LIMIT = 5

/** Orders saved machines for the new-thread target selector: current first, then scoped machines, then the rest. */
internal fun orderedNewThreadMachines(
    savedEnvironments: List<SavedEnvironment>,
    currentEnvironment: SavedEnvironment?,
    scopedMachineIds: Set<String> = emptySet(),
): List<SavedEnvironment> {
    val seen = LinkedHashSet<String>()
    val result = mutableListOf<SavedEnvironment>()
    fun addUnique(env: SavedEnvironment) {
        if (seen.add(env.id)) result.add(env)
    }
    if (currentEnvironment != null) {
        addUnique(savedEnvironments.firstOrNull { it.id == currentEnvironment.id } ?: currentEnvironment)
    }
    if (scopedMachineIds.isNotEmpty()) {
        for (env in savedEnvironments) {
            if (env.id in scopedMachineIds) addUnique(env)
        }
    }
    for (env in savedEnvironments) {
        addUnique(env)
    }
    return result
}

/**
 * New thread: pick target machine (when multiple saved), project, model and mode, optionally type the first prompt.
 * [start] receives the draft and the prompt (blank when none); the shell starts the draft and
 * hands the prompt to the conversation, which sends it through its normal composer path.
 */
@Composable
internal fun NewThreadSheet(
    state: ClientState,
    dismiss: () -> Unit,
    start: (ThreadDraft, String) -> Unit,
    composerDrafts: ComposerDraftUi = ComposerDraftUi(),
    openProjectId: String? = null,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit = { _, _ -> },
    savedEnvironments: List<SavedEnvironment> = emptyList(),
    scopedMachineIds: Set<String> = emptySet(),
    machineStatuses: List<InboxMachineStatus> = emptyList(),
    onSwitchMachine: ((SavedEnvironment) -> Unit)? = null,
    projectAdd: ProjectAddUi = ProjectAddUi(),
) {
    // Today's bottom sheet below 600dp; a centred dialog above: 520dp in one column up to 839dp, 720x520dp in two panes from 840dp.
    val window = zoomedWindowSizeDp()
    val twoPane = window.width >= AdaptiveSpec.ExpandedMinWidth.dp
    TfAdaptiveSheet(
        onDismiss = dismiss,
        dialogMaxWidth = if (twoPane) NEW_THREAD_TWO_PANE_WIDTH else NEW_THREAD_MEDIUM_DIALOG_WIDTH,
        dialogMaxHeight = if (twoPane) minOf(NEW_THREAD_TWO_PANE_HEIGHT, (window.height - 48.dp).coerceAtLeast(320.dp)) else Dp.Unspecified,
    ) {
        NewThreadSheetContent(
            state = state,
            dismiss = dismiss,
            start = start,
            composerDrafts = composerDrafts,
            openProjectId = openProjectId,
            onSetModelFavorite = onSetModelFavorite,
            savedEnvironments = savedEnvironments,
            scopedMachineIds = scopedMachineIds,
            machineStatuses = machineStatuses,
            onSwitchMachine = onSwitchMachine,
            projectAdd = projectAdd,
        )
    }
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
    savedEnvironments: List<SavedEnvironment> = emptyList(),
    scopedMachineIds: Set<String> = emptySet(),
    machineStatuses: List<InboxMachineStatus> = emptyList(),
    onSwitchMachine: ((SavedEnvironment) -> Unit)? = null,
    /** The "Add project" entry, its result and the clone banner; hidden without actions. */
    projectAdd: ProjectAddUi = ProjectAddUi(),
) {
    val c = Tf.colors
    val extras = LocalConversationExtras.current
    val scope = rememberCoroutineScope()
    val environmentId = state.environment?.id
    val machineChoices = remember(savedEnvironments, state.environment, scopedMachineIds) {
        orderedNewThreadMachines(savedEnvironments, state.environment, scopedMachineIds)
    }
    val showMachineSelector = machineChoices.size > 1 && onSwitchMachine != null
    val effectiveScopeIds = remember(savedEnvironments, environmentId, scopedMachineIds) {
        resolveEffectiveScopedMachineIds(savedEnvironments, environmentId, scopedMachineIds)
    }
    val multiScopeActive = isMultiMachineScopeActive(effectiveScopeIds, environmentId)
    var pendingMachineId by rememberSaveable { mutableStateOf<String?>(null) }
    var lastObservedEnvironmentId by rememberSaveable { mutableStateOf(environmentId) }
    val pendingMachine = remember(pendingMachineId, machineChoices) {
        pendingMachineId?.let { id -> machineChoices.firstOrNull { it.id == id } }
    }
    val isSwitchingMachine = pendingMachineId != null && (
        environmentId != pendingMachineId ||
            state.connection != ConnectionStatus.Connected ||
            state.busy
        )
    val switchFailed = pendingMachineId != null &&
        !state.busy &&
        state.connection == ConnectionStatus.Disconnected &&
        (environmentId == pendingMachineId || state.error != null)
    LaunchedEffect(pendingMachineId, environmentId, state.connection, state.busy) {
        if (pendingMachineId != null &&
            environmentId == pendingMachineId &&
            state.connection == ConnectionStatus.Connected &&
            !state.busy
        ) {
            pendingMachineId = null
        }
    }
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
    var chosenOptions by rememberSaveable { mutableStateOf<ModelOptionValues>(emptyMap()) }
    val optionMemory = remember(environmentId, effectiveProjectId) { mutableMapOf<ModelKey, ModelOptionValues>() }
    var chosenEnv by rememberSaveable { mutableStateOf<String?>(null) }
    var envMenu by rememberSaveable { mutableStateOf(false) }
    var modelMenu by rememberSaveable { mutableStateOf(false) }
    fun resetPerMachineSelection() {
        projectId = ""
        selectedDirectory = ""
        createIfMissing = false
        launchError = null
        pickerCollapsed = false
        chosenModelInstanceId = null
        chosenModelId = null
        chosenMode = null
        chosenOptions = emptyMap()
        chosenEnv = null
        modelMenu = false
        envMenu = false
        createdHere = emptyList()
    }
    LaunchedEffect(environmentId) {
        val prev = lastObservedEnvironmentId
        if (environmentId != null && prev != null && environmentId != prev) {
            resetPerMachineSelection()
        }
        if (environmentId != null) {
            lastObservedEnvironmentId = environmentId
        }
    }
    fun selectTargetMachine(target: SavedEnvironment) {
        val switchFn = onSwitchMachine ?: return
        if (target.id == environmentId && state.connection == ConnectionStatus.Connected && !state.busy) {
            pendingMachineId = null
            return
        }
        pendingMachineId = target.id
        resetPerMachineSelection()
        switchFn(target)
    }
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
    // Keep only explicit edits in the saved draft so later project defaults still apply.
    val baseOptions = if (model != null && model.sameModelAs(defaults.model)) defaults.options else emptyMap()
    val explicitOptions = remember(model, baseOptions, chosenOptions) {
        model?.validOptions(baseOptions + chosenOptions).orEmpty()
    }
    // When switching project/directory changes the available models, fall back to the new project default
    // if the explicitly picked model is no longer in the catalog.
    LaunchedEffect(state.models, matchedProject?.id, effectiveProjectId) {
        val cid = chosenModelInstanceId
        val mid = chosenModelId
        if (cid != null && mid != null && state.models.none { it.instanceId == cid && it.model == mid }) {
            chosenModelInstanceId = null
            chosenModelId = null
            chosenOptions = emptyMap()
        }
    }
    // Restore the stored draft only when explicitly opened for a specific project (never auto-select a project otherwise).
    LaunchedEffect(composerDrafts.drafts, loaded, state.models, state.modelPreferences, state.projects, environmentId, openProjectId) {
        if (touched || environmentId == null || !loaded || openProjectId == null || effectiveProjectId.isEmpty()) return@LaunchedEffect
        val saved = composerDrafts.get(ComposerDraftKey.NewThread(environmentId, effectiveProjectId)) ?: return@LaunchedEffect
        if (prompt.isBlank() && saved.text.isNotBlank()) prompt = saved.text
        // A remembered model that is gone or hidden by now gives way to the project's defaults, and a hidden one takes its options with it.
        val savedModel = state.models.getOrNull(state.rememberedModelIndex(saved.modelInstanceId, saved.model))
        chosenModelInstanceId = savedModel?.instanceId
        chosenModelId = savedModel?.model
        saved.runtimeMode?.let { chosenMode = it }
        saved.envMode?.let { chosenEnv = it }
        chosenOptions = saved.restoredOptions(savedModel ?: model.takeIf { saved.model == null })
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
        options: ModelOptionValues = chosenOptions,
        envWire: String = chosenEnv ?: envMode.wire,
        id: String = effectiveProjectId,
    ) {
        val env = environmentId ?: return
        if (id.isEmpty() || !loaded) return
        val chosen = resolveChosenModel(modelInstanceId, modelId, id)
        if (composerDrafts.get(ComposerDraftKey.NewThread(env, id)) == null && id !in createdHere) createdHere = createdHere + id
        val valid = chosen?.validOptions(options).orEmpty()
        composerDrafts.updateDraft(
            ComposerDraftKey.NewThread(env, id), text, chosen?.instanceId, chosen?.model, modeWire.takeIf { chosen != null },
            chosen?.reasoning?.let { valid[it.id] as? String }, valid[FAST_MODE_OPTION_ID] as? Boolean, envWire, valid,
        )
    }
    fun pickOption(id: String, value: Any) {
        if (!loaded || model == null || !model.offersOptionValue(id, value)) return
        chosenOptions = model.validOptions(chosenOptions + (id to value))
        optionMemory[ModelKey.of(model)] = chosenOptions
        touched = true
        persist(options = chosenOptions)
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
        if (matchedId != prevProjectId && model?.sameModelAs(resolveChosenModel(fallbackProjectId = matchedId)) != true) {
            chosenOptions = emptyMap()
        }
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
            if (target.model != null) {
                val targetModel = state.models.getOrNull(state.rememberedModelIndex(target.modelInstanceId, target.model))
                chosenModelInstanceId = targetModel?.instanceId
                chosenModelId = targetModel?.model
            }
            target.runtimeMode?.let { chosenMode = it }
            chosenEnv = target.envMode
            chosenOptions = target.restoredOptions(if (target.model == null) resolveChosenModel(fallbackProjectId = matchedId)
                else state.models.getOrNull(state.rememberedModelIndex(target.modelInstanceId, target.model)))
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
    // A project just added via AddProjectSheet: select it, carrying the typed prompt over like any other pick.
    val added = projectAdd.state.added?.takeIf { it.environmentId == environmentId }
    LaunchedEffect(added, loaded, state.projects) {
        if (added == null || !loaded) return@LaunchedEffect
        val target = state.projects.firstOrNull { it.id == added.projectId } ?: return@LaunchedEffect
        pickDirectory(target.path, target.id)
        collapsePicker()
        projectAdd.actions?.consumeAdded()
    }
    val clone = matchedProject?.let { state.unfinishedClone(it.id) }
    // Until the clone stream has answered on this connection, an unfinished clone of the project is unknown: hold Start.
    val cloneStatusLoading = matchedProject != null && state.addProjectConfig?.cloneSupported == true && !state.projectClonesLoaded
    val canStart = state.canLaunchThreads && !state.busy && !launchingProject && !isSwitchingMachine && hasDirectory && model != null && clone == null && !cloneStatusLoading
    // Ctrl/Meta+Enter starts the thread exactly as the Start button does, under the same rule, once: a held key or a second press does nothing.
    var startedByKey by remember { mutableStateOf(false) }
    // The field edits a TextFieldValue that follows the prompt (as the message box does), so the key handler can see an IME composition.
    var promptEdit by remember { mutableStateOf(TextFieldValue(prompt, TextRange(prompt.length))) }
    val promptValue = if (promptEdit.text == prompt) promptEdit else TextFieldValue(prompt, TextRange(prompt.length))
    val activeSlash = if (!state.busy && !launchingProject && loaded && promptValue.selection.collapsed) {
        detectSlashTrigger(promptValue.text, promptValue.selection.end)
    } else null
    val sheetTemplates = LocalPromptTemplates.current.templates
    val sheetSlashItems = remember(activeSlash, state.providerCommands, state.providers, model, selectedDirectory, effectiveProjectId, sheetTemplates) {
        if (activeSlash == null) emptyList()
        else buildSlashMenuItems(activeSlash, state, previewDraft, hasAttachments = false, cwd = selectedDirectory, templates = sheetTemplates)
    }
    var slashSelectedIndex by remember(activeSlash?.query, sheetSlashItems.size) { mutableIntStateOf(0) }
    val slashMenuVisible = activeSlash != null && (sheetSlashItems.isNotEmpty() || sheetSlashScanning)
    val latestEnvIdForLaunch = rememberUpdatedState(environmentId)

    val defaultCreateError = tr("Could not add this working directory as a project.", "无法将该工作目录创建为项目。")
    fun launchThread() {
        val chosenModel = model ?: run {
            startedByKey = false
            return
        }
        if (!canStart) {
            startedByKey = false
            return
        }
        val existing = matchedProject
        if (existing != null) {
            try {
                start(ThreadDraft(existing.id, chosenModel, mode, modelOptions = chosenModel.validOptions(explicitOptions), envMode = envMode), prompt)
            } finally {
                startedByKey = false
            }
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
        val launchEnvId = environmentId
        val targetDir = selectedDirectory.trim()
        val shouldCreateMissing = createIfMissing
        val options = chosenModel.validOptions(explicitOptions)
        val chosenEnvMode = envMode
        scope.launch {
            try {
                val result = ensureProject(targetDir, shouldCreateMissing)
                // Ignore stale callbacks if the user switched environments while project creation was in flight.
                if (latestEnvIdForLaunch.value != launchEnvId) return@launch
                result.onSuccess { created ->
                    projectId = created.id
                    selectedDirectory = created.path
                    start(ThreadDraft(created.id, chosenModel, mode, modelOptions = options, envMode = chosenEnvMode), prompt)
                }.onFailure { err ->
                    launchError = err.message?.takeIf { it.isNotBlank() } ?: defaultCreateError
                }
            } finally {
                launchingProject = false
                startedByKey = false
            }
        }
    }

    fun applySlashItem(item: SlashMenuItem) {
        val trigger = activeSlash ?: return
        when (val action = item.action) {
            SlashMenuAction.OpenModelPicker -> {
                val next = applySlashMenuSelection(promptValue, trigger, "")
                promptEdit = next; prompt = next.text; touched = true; persist(text = next.text)
                modelMenu = true
            }
            SlashMenuAction.ArmFreshSession -> Unit
            is SlashMenuAction.InsertText -> {
                val next = applySlashMenuSelection(promptValue, trigger, action.replacement)
                promptEdit = next; prompt = next.text; touched = true; persist(text = next.text)
            }
            is SlashMenuAction.ApplyTemplate -> {
                val next = applySlashMenuSelection(promptValue, trigger, action.renderedText)
                promptEdit = next; prompt = next.text; touched = true; persist(text = next.text)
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
    val machineSelector: @Composable (Boolean) -> Unit = { inLeftColumn ->
        if (showMachineSelector) {
            NewThreadMachineSelector(
                machines = machineChoices,
                activeMachineId = pendingMachineId ?: environmentId,
                connectedMachineId = environmentId.takeIf { state.connection == ConnectionStatus.Connected },
                switchingMachineId = pendingMachineId.takeIf { isSwitchingMachine && !switchFailed },
                multiScopeActive = multiScopeActive,
                machineStatuses = machineStatuses,
                compactColumn = inLeftColumn,
                onSelectMachine = ::selectTargetMachine,
                modifier = if (inLeftColumn) {
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp)
                } else {
                    Modifier.fillMaxWidth().padding(bottom = 12.dp)
                },
            )
            if (inLeftColumn) {
                HorizontalDivider(color = c.line, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
    val switchingDirectoryPlaceholder: @Composable (Modifier) -> Unit = { boxModifier ->
        Column(
            modifier = boxModifier.padding(horizontal = 12.dp, vertical = 20.dp).testTag("new-thread-machine-switching"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (switchFailed) {
                Icon(TfIcons.WifiOff, null, Modifier.size(26.dp), tint = c.red)
                Text(
                    tr(
                        "Could not connect to ${pendingMachine?.name ?: "target machine"}",
                        "无法连接到 ${pendingMachine?.name ?: "目标设备"}",
                    ),
                    style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium, fontSize = 13.sp),
                    color = c.text,
                )
                state.error?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(err, style = TrefoilType.meta, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                pendingMachine?.let { retryTarget ->
                    TextButton(onClick = { selectTargetMachine(retryTarget) }) {
                        Text(tr("Retry connection", "重试连接"), color = c.accent)
                    }
                }
            } else {
                Md3ContainedLoadingIndicator()
                Text(
                    tr(
                        "Connecting to ${pendingMachine?.name ?: "machine"}…",
                        "正在连接到 ${pendingMachine?.name ?: "目标设备"}…",
                    ),
                    style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium, fontSize = 13.sp),
                    color = c.text,
                )
                Text(
                    tr("Loading directories and models", "正在拉取该设备的目录与可用模型"),
                    style = TrefoilType.meta,
                    color = c.muted,
                )
            }
        }
    }
    val addProjectEntry: @Composable (Modifier) -> Unit = { entryModifier ->
        projectAdd.actions?.let { actions -> AddProjectEntry(state, actions::open, entryModifier) }
    }
    val directoryPicker: @Composable () -> Unit = {
        machineSelector(false)
        Row(Modifier.fillMaxWidth().padding(start = 4.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("WORKING DIRECTORY", "工作目录"), style = TrefoilType.section, color = c.muted, modifier = Modifier.weight(1f))
        }
        if (isSwitchingMachine) {
            switchingDirectoryPlaceholder(Modifier.fillMaxWidth())
        } else {
            AnimatedContent(
                selectedDirectory.takeIf { collapsed }, label = "directoryPicker",
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(100)) using SizeTransform(clip = false) },
            ) { target ->
                if (target != null) {
                    SelectedDirectoryPill(target, matchedProject) { pickerCollapsed = false }
                } else {
                    Column(Modifier.fillMaxWidth()) {
                        key(environmentId) {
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
                        addProjectEntry(Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }

    // Two panes keep the target machine + working-directory browser open on the left while composing on the right.
    val directoryColumn: @Composable () -> Unit = {
        Column(Modifier.width(NEW_THREAD_DIRECTORY_COLUMN_WIDTH).fillMaxHeight().background(c.rail)) {
            machineSelector(true)
            Text(
                tr("WORKING DIRECTORY", "工作目录"),
                style = TrefoilType.section,
                color = c.muted,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = if (showMachineSelector) 12.dp else 18.dp, bottom = 8.dp),
            )
            if (isSwitchingMachine) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    switchingDirectoryPlaceholder(Modifier.fillMaxWidth())
                }
            } else {
                key(environmentId) {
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
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    )
                }
                addProjectEntry(Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
    }

    val editor: @Composable (Dp, Boolean) -> Unit = { top, collapsesPicker ->
        if (clone != null) {
            ProjectCloneBanner(state, clone, matchedProject?.title.orEmpty(), projectAdd, Modifier.padding(top = top))
        }
        val editorGap = if (clone != null) 8.dp else top
        if (slashMenuVisible) {
            Box(Modifier.padding(top = editorGap)) {
                SlashCommandMenu(
                    items = sheetSlashItems,
                    onSelect = ::applySlashItem,
                    selectedIndex = slashSelectedIndex,
                    onHoverIndex = { slashSelectedIndex = it },
                    loading = sheetSlashScanning,
                    providerLabel = activeSlashProviderLabel(state, model?.instanceId),
                )
            }
        }
        Column(Modifier.padding(top = if (slashMenuVisible) 0.dp else editorGap).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.s1).border(1.dp, c.line, RoundedCornerShape(24.dp))) {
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
                when {
                    clone != null -> Text(CLONE_HOLD, Modifier.weight(1f).padding(start = 8.dp).testTag("clone-hold-notice"), style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.amber)
                    cloneStatusLoading -> Text(CLONE_STATUS_HOLD, Modifier.weight(1f).padding(start = 8.dp).testTag("clone-status-hold-notice"), style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.muted)
                    else -> Spacer(Modifier.weight(1f))
                }
                val startLabel = tr("Start", "开始")
                TfTooltip(startLabel) { FilledIconButton(
                    onClick = ::launchThread, enabled = canStart, modifier = Modifier.size(48.dp).focusRing().handPointer(canStart),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.accent, contentColor = c.onAccent, disabledContainerColor = c.accent.copy(alpha = .35f), disabledContentColor = c.onAccent.copy(alpha = .7f)),
                ) {
                    if (launchingProject) {
                        Md3MorphingLoadingIndicator(size = 20.dp, color = c.onAccent)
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
                if (modelMenu) PickerContext(
                    state, model, effectiveProjectId, null, prompt, { next ->
                        prompt = next
                        touched = true
                        persist(text = next)
                    },
                ) {
                    ModelPickerSheet(
                        models = state.models, providers = state.providers, current = model, explicit = explicitOptions, enabled = loaded, dismiss = { modelMenu = false },
                        onSetModel = { option ->
                            val matched = state.models.firstOrNull { it.sameModelAs(option) }
                            if (matched != null && loaded) {
                                if (model != null) optionMemory[ModelKey.of(model)] = chosenOptions
                                chosenOptions = matched.validOptions(optionMemory[ModelKey.of(matched)].orEmpty())
                                chosenModelInstanceId = matched.instanceId
                                chosenModelId = matched.model
                                touched = true
                                persist(modelInstanceId = matched.instanceId, modelId = matched.model)
                            }
                        },
                        onSetModelOption = ::pickOption,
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
            }
            if (model != null && reasoning != null) {
                val choices = reasoning.selectableChoices
                val controlled = remember(model, prompt) {
                    promptOption(model, prompt) { next -> prompt = next }?.takeIf { it.id == reasoning.id }
                }
                val current = reasoningChoice(model, explicitOptions)
                val currentIndex = choices.indexOfFirst { it.id == current?.id }
                val currentLabel = if (controlled != null) "Ultrathink" else current?.label ?: tr("Default", "默认")
                val reasoningTitle = if (reasoning.label.isBlank() || reasoning.label == "Reasoning") tr("Reasoning", "推理深度") else reasoning.label
                Box {
                    SheetPill(null, TfIcons.effort(effortBarCount(currentIndex, choices.size)), tr("$reasoningTitle: $currentLabel", "$reasoningTitle：$currentLabel")) { if (controlled != null) modelMenu = true else effortMenu = true }
                    DropdownMenu(effortMenu, { effortMenu = false }, containerColor = c.sheet, shape = RoundedCornerShape(16.dp)) {
                        choices.forEachIndexed { index, option ->
                            DropdownMenuItem(
                                text = { Column { Text(option.label); option.description?.let { Text(it, style = TrefoilType.meta, color = c.muted) } } },
                                leadingIcon = { Icon(TfIcons.effort(effortBarCount(index, choices.size)), null, Modifier.size(18.dp), tint = c.muted) },
                                trailingIcon = { if (option.id == current?.id) Icon(TfIcons.Check, null, Modifier.size(18.dp), tint = c.accent) },
                                onClick = { pickOption(reasoning.id, option.id); effortMenu = false })
                        }
                    }
                }
            }
            Box {
                SheetPill(null, mode.icon, tr("Access: ${mode.label}", "权限：${mode.label}")) { modeMenu = true }
                DropdownMenu(modeMenu, { modeMenu = false }, containerColor = c.sheet, shape = RoundedCornerShape(16.dp)) {
                    val limits = rememberPickerLimits(state, state.pickerRuntimeTarget(effectiveProjectId, model?.instanceId, null))
                    allowedModes.forEach { option ->
                        val reason = limits[option]
                        DropdownMenuItem(
                            enabled = reason == null,
                            text = { Column {
                                Text(option.label)
                                Text(if (reason == null) option.description else com.tajchert.trefoil.ui.settings.runtimeLimitLabel(reason),
                                    style = TrefoilType.meta, color = c.muted)
                            } },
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
            isSwitchingMachine -> tr(
                "Switching to ${pendingMachine?.name ?: "target machine"}…",
                "正在切换至目标设备：${pendingMachine?.name ?: "目标设备"}…",
            )
            !hasDirectory -> tr("Choose a working directory first — it becomes the project for this thread.", "请先选择一个工作目录，该目录将自动作为本次对话的项目。")
            matchedProject != null -> tr("Project: ${matchedProject.title} (${shortProjectPath(matchedProject.path).ifEmpty { matchedProject.path }})", "将使用已有项目：${matchedProject.title}（${shortProjectPath(matchedProject.path).ifEmpty { matchedProject.path }}）")
            else -> tr("Starting will add \"${workspaceDirectoryTitle(selectedDirectory)}\" as a project.", "点击开始后将自动把“${workspaceDirectoryTitle(selectedDirectory)}”设为项目。")
        }
        Text(directoryStatus, style = TrefoilType.meta, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 10.dp))
    }

    // The container's own width picks the layout: the 720dp dialog is two panes, the 520dp dialog and the phone sheet one column.
    BoxWithConstraints(modifier.fillMaxWidth().onPreviewKeyEvent { event ->
        if (promptValue.composition != null) return@onPreviewKeyEvent false
        if (slashMenuVisible && sheetSlashItems.isNotEmpty() && event.type == KeyEventType.KeyDown) {
            when (event.key) {
                Key.DirectionDown -> {
                    slashSelectedIndex = (slashSelectedIndex + 1) % sheetSlashItems.size
                    return@onPreviewKeyEvent true
                }
                Key.DirectionUp -> {
                    slashSelectedIndex = (slashSelectedIndex - 1 + sheetSlashItems.size) % sheetSlashItems.size
                    return@onPreviewKeyEvent true
                }
                Key.Enter, Key.NumPadEnter, Key.Tab -> {
                    if (!isStartThreadChord(event)) {
                        val picked = sheetSlashItems[slashSelectedIndex.coerceIn(0, sheetSlashItems.lastIndex)]
                        applySlashItem(picked)
                        return@onPreviewKeyEvent true
                    }
                }
                else -> Unit
            }
        }
        if (!isStartThreadChord(event)) return@onPreviewKeyEvent false
        // While the IME composes, the key belongs to it (the message box does the same): starting now would send half-composed text.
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
    if (projectAdd.actions != null && projectAdd.state.flow != null) {
        AddProjectSheet(state, projectAdd)
    }
}

/** "Add project" under the project/directory picker; explains why when the connection cannot add one. */
@Composable
private fun AddProjectEntry(state: ClientState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val enabled = state.canCreateProjects
    val reason = when {
        enabled -> null
        !state.addProjectOnline -> tr("Offline or out of date. Changes wait for a live connection.", "离线或状态已过期，恢复实时连接后再操作。")
        else -> tr("This connection cannot add projects.", "当前连接无添加项目权限。")
    }
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).focusRing().handPointer(enabled)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) {}.testTag("add-project-entry")
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(TfIcons.Plus, null, Modifier.size(18.dp), tint = if (enabled) c.accent else c.muted)
        Column(Modifier.weight(1f)) {
            Text(tr("Add project", "添加项目"), style = TrefoilType.meta.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), color = if (enabled) c.accent else c.muted)
            reason?.let { Text(it, style = TrefoilType.meta, color = c.muted) }
        }
    }
}

/** Target machine selector shown in NewThreadSheet whenever 2+ environments are saved. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewThreadMachineSelector(
    machines: List<SavedEnvironment>,
    activeMachineId: String?,
    connectedMachineId: String?,
    switchingMachineId: String?,
    multiScopeActive: Boolean,
    machineStatuses: List<InboxMachineStatus>,
    compactColumn: Boolean,
    onSelectMachine: (SavedEnvironment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val statusById = remember(machineStatuses) { machineStatuses.associateBy { it.environmentId } }
    val activeMachine = machines.firstOrNull { it.id == activeMachineId } ?: machines.first()
    var dropdownOpen by remember { mutableStateOf(false) }

    Column(modifier = modifier.testTag("new-thread-machine-selector"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = if (compactColumn) 0.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                tr("TARGET MACHINE", "目标设备"),
                style = TrefoilType.section,
                color = c.muted,
                modifier = Modifier.weight(1f),
            )
            if (multiScopeActive) {
                Text(
                    tr("Multi-machine", "多设备聚合"),
                    style = TrefoilType.meta.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    color = c.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(c.accentSoft)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }

        if (machines.size <= 3) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                machines.forEach { env ->
                    val selected = env.id == activeMachine.id
                    val switching = env.id == switchingMachineId
                    val isConnected = env.id == connectedMachineId
                    val status = statusById[env.id]
                    val dotColor = when {
                        isConnected -> c.green
                        status?.syncState == InboxMachineSyncState.Synced || status?.syncState == InboxMachineSyncState.Live -> c.green
                        status?.syncState == InboxMachineSyncState.Error -> c.red
                        else -> c.muted
                    }
                    val shape = RoundedCornerShape(12.dp)
                    val desc = tr("Target machine: ${env.name}", "目标设备：${env.name}")
                    Row(
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .clip(shape)
                            .background(if (selected) c.accentSoft else c.s2)
                            .border(1.dp, if (selected) c.accent else c.line, shape)
                            .testTag("new-thread-machine-chip-${env.id}")
                            .focusRing(shape)
                            .handPointer()
                            .clickable(role = Role.RadioButton) { onSelectMachine(env) }
                            .semantics(mergeDescendants = true) {
                                this.selected = selected
                                this.contentDescription = desc
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (switching) {
                            Md3MorphingLoadingIndicator(size = 12.dp, color = c.accent)
                        } else {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                        }
                        Text(
                            env.name,
                            style = TrefoilType.meta.copy(
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (selected) c.accent else c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = if (compactColumn) 180.dp else 220.dp),
                        )
                        if (env.ssh != null) {
                            Text(
                                "SSH",
                                style = TrefoilType.meta.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Medium),
                                color = if (selected) c.accent else c.muted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (selected) c.accent.copy(alpha = 0.14f) else c.s1)
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                        if (selected && !switching) {
                            Icon(TfIcons.Check, null, Modifier.size(14.dp), tint = c.accent)
                        }
                    }
                }
            }
        } else {
            val switching = activeMachine.id == switchingMachineId
            val isConnected = activeMachine.id == connectedMachineId
            val status = statusById[activeMachine.id]
            val dotColor = when {
                isConnected -> c.green
                status?.syncState == InboxMachineSyncState.Synced || status?.syncState == InboxMachineSyncState.Live -> c.green
                status?.syncState == InboxMachineSyncState.Error -> c.red
                else -> c.muted
            }
            val shape = RoundedCornerShape(12.dp)
            Box(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .clip(shape)
                        .background(c.s2)
                        .border(1.dp, c.line, shape)
                        .testTag("new-thread-machine-dropdown")
                        .focusRing(shape)
                        .handPointer()
                        .clickable(role = Role.Button) { dropdownOpen = true }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (switching) {
                        Md3MorphingLoadingIndicator(size = 13.dp, color = c.accent)
                    } else {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                    }
                    Text(
                        activeMachine.name,
                        style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (activeMachine.ssh != null) {
                        Text(
                            "SSH",
                            style = TrefoilType.meta.copy(fontSize = 10.sp),
                            color = c.muted,
                            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(c.s1).padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                    Icon(TfIcons.ChevronDown, null, Modifier.size(15.dp), tint = c.muted)
                }
                DropdownMenu(
                    expanded = dropdownOpen,
                    onDismissRequest = { dropdownOpen = false },
                    containerColor = c.sheet,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    machines.forEach { env ->
                        val selected = env.id == activeMachine.id
                        val envConnected = env.id == connectedMachineId
                        val envStatus = statusById[env.id]
                        val envDot = when {
                            envConnected -> c.green
                            envStatus?.syncState == InboxMachineSyncState.Synced || envStatus?.syncState == InboxMachineSyncState.Live -> c.green
                            envStatus?.syncState == InboxMachineSyncState.Error -> c.red
                            else -> c.muted
                        }
                        DropdownMenuItem(
                            modifier = Modifier.testTag("new-thread-machine-item-${env.id}"),
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        env.name,
                                        style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                                        color = if (selected) c.accent else c.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (env.ssh != null) {
                                        Text("SSH", style = TrefoilType.meta.copy(fontSize = 10.sp), color = c.muted)
                                    }
                                }
                            },
                            leadingIcon = { Box(Modifier.size(8.dp).clip(CircleShape).background(envDot)) },
                            trailingIcon = { if (selected) Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent) },
                            onClick = {
                                dropdownOpen = false
                                onSelectMachine(env)
                            },
                        )
                    }
                }
            }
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
        Modifier.heightIn(min = 36.dp).clip(shape).background(c.s2, shape).focusRing().handPointer(enabled).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }.padding(horizontal = if (label == null) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (label == null) 4.dp else 6.dp),
    ) {
        if (leading != null) Box(Modifier.alpha(if (enabled) 1f else .5f)) { leading() }
        else Icon(icon, null, Modifier.size(if (label == null) 18.dp else 14.dp), tint = if (enabled) c.text else c.muted)
        if (label != null) Text(label, Modifier.weight(1f, fill = false), style = TrefoilType.meta, color = if (enabled) c.text else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(TfIcons.ChevronDown, null, Modifier.size(14.dp), tint = c.muted)
    }
}

/** Read both the original two-field drafts and current provider selections. */
internal fun ComposerDraft.restoredOptions(target: ModelOption?): ModelOptionValues {
    if (target == null || (modelInstanceId != null && target.instanceId != modelInstanceId)) return emptyMap()
    if (model != null && model != target.model && model !in target.aliases) return emptyMap()
    return target.validOptions(buildMap {
        target.reasoning?.let { descriptor -> effort?.let { put(descriptor.id, it) } }
        fastMode?.let { put(FAST_MODE_OPTION_ID, it) }
        putAll(modelOptions)
    })
}
