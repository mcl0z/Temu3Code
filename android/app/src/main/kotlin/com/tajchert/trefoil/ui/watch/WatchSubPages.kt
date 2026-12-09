package com.tajchert.trefoil.ui.watch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.screens.aggregateBrowserPhase
import com.tajchert.trefoil.ui.screens.color
import com.tajchert.trefoil.ui.screens.label
import com.tajchert.trefoil.ui.screens.shortBrowserHost
import com.tajchert.trefoil.ui.settings.LocalClientAppearance
import com.tajchert.trefoil.ui.settings.AppThemeMode
import com.tajchert.trefoil.ui.settings.WatchUiMode
import kotlin.math.roundToInt

/** Dedicated thread details & actions page for small watch screens. */
@Composable
internal fun WatchThreadInfoScreen(
    state: ClientState,
    threadId: String,
    onBack: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenRuntimeModePicker: () -> Unit,
    onOpenBrowser: () -> Unit,
    onThreadAction: (ThreadTarget, ThreadAction, String?) -> Unit,
    onLeaveThread: () -> Unit,
) {
    val c = Tf.colors
    val listState = rememberLazyListState()
    val thread = remember(state.threads, threadId) { state.threads.firstOrNull { it.id == threadId } }
    val project = remember(state.projects, thread?.projectId) {
        thread?.projectId?.let { pid -> state.projects.firstOrNull { it.id == pid } }
    }
    val selectedModel = state.selectedModel
    val modelLabel = selectedModel?.let { it.shortName ?: it.label } ?: tr("Default", "默认")
    val modelDriver = remember(selectedModel, state.providers) { resolveDriverForModel(selectedModel, state.providers) }
    val reasoningSpec = selectedModel?.reasoning
    val currentReasoningLabel = remember(reasoningSpec, state.selectedModelOptions) {
        if (reasoningSpec == null) null
        else {
            val raw = (state.selectedModelOptions[reasoningSpec.id] as? String) ?: reasoningSpec.currentValue
            reasoningSpec.selectableChoices.firstOrNull { it.id == raw }?.label ?: raw
        }
    }
    val currentRuntimeMode = state.selectedRuntimeMode ?: state.defaultRuntimeMode ?: RuntimeMode.ApprovalRequired
    val runtimeLabel = watchRuntimeModeLabel(currentRuntimeMode)
    val envId = state.environment?.id
    val threadBrowsers = remember(state.screens, threadId) { state.screens.browsersFor(threadId) }
    val browserPhase = remember(threadBrowsers) { aggregateBrowserPhase(threadBrowsers) }

    WatchPageScaffold(
        title = tr("Thread details", "对话详情"),
        subtitle = project?.title,
        onBack = onBack,
        listState = listState,
        itemSpacing = 8.dp,
    ) {
            item(key = "info-summary") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = c.s1,
                    border = BorderStroke(1.dp, c.line),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = thread?.title?.ifBlank { tr("Untitled thread", "未命名对话") } ?: tr("Conversation", "对话"),
                            style = TrefoilType.rowTitle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            color = c.text,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = listOfNotNull(
                            project?.title?.takeIf { it.isNotBlank() },
                            thread?.branch?.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(meta, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.muted, maxLines = 2)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (modelDriver.isNotBlank()) {
                                ProviderMark(modelDriver, null, Modifier.size(13.dp))
                            }
                            Text(
                                text = listOfNotNull(modelLabel, currentReasoningLabel).joinToString(" · "),
                                style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                                color = c.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            item(key = "info-section-controls") { WatchSectionTitle(tr("Model & browser", "模型与浏览器")) }

            item(key = "info-model") {
                Surface(
                    onClick = onOpenModelPicker,
                    enabled = state.models.isNotEmpty(),
                    shape = RoundedCornerShape(22.dp),
                    color = c.s2,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (modelDriver.isNotBlank()) {
                            ProviderMark(modelDriver, null, Modifier.size(18.dp))
                        } else {
                            Icon(TfIcons.Sparkle, null, Modifier.size(17.dp), tint = c.accent)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = tr("Model & thinking", "模型与思考强度"),
                                style = TrefoilType.rowTitle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                                color = c.text,
                                maxLines = 1,
                            )
                            Text(
                                text = listOfNotNull(modelLabel, currentReasoningLabel).joinToString(" · "),
                                style = TrefoilType.meta.copy(fontSize = 11.sp),
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = c.muted)
                    }
                }
            }

            item(key = "info-runtime") {
                WatchActionPill(
                    label = tr("Runtime mode", "运行模式"),
                    subtitle = runtimeLabel,
                    icon = TfIcons.Shield,
                    onClick = onOpenRuntimeModePicker,
                )
            }

            item(key = "info-browser") {
                val primary = threadBrowsers.firstOrNull()
                val sub = if (primary != null) {
                    "${browserPhase.label()} · ${shortBrowserHost(primary.url, primary.title)}" +
                        if (threadBrowsers.size > 1) " (${threadBrowsers.size})" else ""
                } else {
                    tr("View & control browser tabs", "查看并控制会话浏览器")
                }
                val phaseColor = browserPhase.color(c)
                WatchActionPill(
                    label = tr("Browser control", "浏览器控制"),
                    subtitle = sub,
                    icon = TfIcons.Screens,
                    containerColor = if (primary != null) phaseColor.copy(alpha = 0.16f) else c.s2,
                    contentColor = if (primary != null) phaseColor else c.text,
                    borderColor = if (primary != null) phaseColor.copy(alpha = 0.55f) else null,
                    onClick = onOpenBrowser,
                )
            }

            if (envId != null && thread != null && state.threadActionsConfigured && state.canWriteThreads) {
                val target = ThreadTarget(envId, thread.id)
                val pinned = thread.pinnedAt != null
                val archived = thread.archived || thread.archivedAt != null
                item(key = "info-section-actions") { WatchSectionTitle(tr("Thread actions", "对话管理")) }
                item(key = "info-pin") {
                    WatchActionPill(
                        label = if (pinned) tr("Unpin", "取消置顶") else tr("Pin thread", "置顶对话"),
                        icon = if (pinned) TfIcons.StarFilled else TfIcons.Star,
                        onClick = {
                            onThreadAction(target, if (pinned) ThreadAction.Unpin else ThreadAction.Pin, null)
                            onBack()
                        },
                    )
                }
                if (!archived) {
                    item(key = "info-settle") {
                        WatchActionPill(
                            label = tr("Settle thread", "标记结束"),
                            icon = TfIcons.Settled,
                            onClick = {
                                onThreadAction(target, ThreadAction.Settle, null)
                                onLeaveThread()
                            },
                        )
                    }
                }
                item(key = "info-archive") {
                    WatchActionPill(
                        label = if (archived) tr("Unarchive", "取消归档") else tr("Archive", "归档对话"),
                        icon = if (archived) TfIcons.Refresh else TfIcons.Trash,
                        containerColor = if (archived) c.accent.copy(alpha = 0.16f) else c.red.copy(alpha = 0.14f),
                        contentColor = if (archived) c.accent else c.red,
                        onClick = {
                            onThreadAction(target, if (archived) ThreadAction.Unarchive else ThreadAction.Archive, null)
                            onLeaveThread()
                        },
                    )
                }
            }
    }
}

/**
 * Dedicated full-screen Watch model management page:
 * - Thinking/reasoning effort segmented selector & fast-mode toggle for the active model
 * - Provider brand icons (`ProviderMark`) on every model
 * - Favorites section + one-tap star/unstar management (`onSetModelFavorite`)
 */
@Composable
internal fun WatchModelPickerScreen(
    state: ClientState,
    onBack: () -> Unit,
    onSelectModel: (ModelOption) -> Unit,
    onSetModelOption: (String, Any) -> Unit,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit,
) {
    val c = Tf.colors
    val listState = rememberLazyListState()
    val prefs = state.modelPreferences
    val selectedModel = state.selectedModel
    val reasoning = selectedModel?.reasoning
    val fastMode = selectedModel?.fastMode

    val visibleModels = remember(state.models, prefs) {
        state.models
            .filter { opt -> opt.model !in prefs.hiddenModels[opt.instanceId].orEmpty() }
            .sortedWith(
                compareByDescending<ModelOption> { prefs.isFavorite(it) }
                    .thenByDescending { it.isDefault }
                    .thenBy { (it.shortName ?: it.label).lowercase() },
            )
    }
    val favoriteModels = remember(visibleModels, prefs) { visibleModels.filter { prefs.isFavorite(it) } }
    val otherModels = remember(visibleModels, prefs) { visibleModels.filterNot { prefs.isFavorite(it) } }

    WatchPageScaffold(
        title = tr("Models", "模型管理"),
        subtitle = tr("${visibleModels.size} models", "共 ${visibleModels.size} 个模型"),
        onBack = onBack,
        listState = listState,
        itemSpacing = 7.dp,
    ) {
        // 1. Thinking / reasoning intensity segmented selector
        if (reasoning != null && reasoning.selectableChoices.isNotEmpty()) {
            val currentChoice = (state.selectedModelOptions[reasoning.id] as? String) ?: reasoning.currentValue
            item(key = "watch-reasoning-header") {
                WatchSectionTitle(tr("Thinking effort", "思考强度"))
            }
            item(key = "watch-reasoning-bar") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    reasoning.selectableChoices.forEach { choice ->
                        val active = choice.id == currentChoice
                        Surface(
                            onClick = { onSetModelOption(reasoning.id, choice.id) },
                            shape = RoundedCornerShape(16.dp),
                            color = if (active) c.accent else c.s2,
                            contentColor = if (active) c.onAccent else c.text,
                            border = BorderStroke(1.dp, if (active) c.accent else c.line),
                        ) {
                            Text(
                                text = watchEffortLabel(choice.id, choice.label),
                                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = if (active) c.onAccent else c.text,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // 2. Fast mode toggle if supported by active model
        if (fastMode != null) {
            val fastOn = (state.selectedModelOptions[fastMode.id] as? Boolean) ?: (fastMode.currentValue == true)
            item(key = "watch-fast-mode") {
                Surface(
                    onClick = { onSetModelOption(fastMode.id, !fastOn) },
                    shape = RoundedCornerShape(18.dp),
                    color = if (fastOn) c.accent.copy(alpha = 0.16f) else c.s1,
                    border = BorderStroke(1.dp, if (fastOn) c.accent.copy(alpha = 0.6f) else c.line),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(TfIcons.Bolt, null, Modifier.size(16.dp), tint = if (fastOn) c.accent else c.muted)
                        Text(
                            text = tr("Fast mode", "极速模式"),
                            style = TrefoilType.rowTitle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            color = c.text,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = fastOn, onCheckedChange = { onSetModelOption(fastMode.id, it) })
                    }
                }
            }
        }

        // 3. Favorite models section
        if (visibleModels.isEmpty()) {
            item(key = "watch-models-empty") {
                WatchCenteredNotice(
                    title = tr("No models available", "暂无可用模型"),
                    body = tr("Connect to a machine with configured providers.", "请先连接已配置模型的设备。"),
                )
            }
        } else {
            if (favoriteModels.isNotEmpty()) {
                item(key = "watch-models-fav-header") { WatchSectionTitle(tr("Favorites", "已收藏")) }
                items(favoriteModels, key = { "fav:${it.instanceId}:${it.model}" }) { option ->
                    WatchModelOptionRow(
                        option = option,
                        providers = state.providers,
                        selected = selectedModel?.sameModelAs(option) == true,
                        isFavorite = true,
                        canToggleFavorite = state.canWriteSettings,
                        onSelect = { onSelectModel(option) },
                        onToggleFavorite = { onSetModelFavorite(ModelKey(option.instanceId, option.model), false) },
                    )
                }
            }
            if (otherModels.isNotEmpty()) {
                item(key = "watch-models-all-header") {
                    WatchSectionTitle(if (favoriteModels.isNotEmpty()) tr("All models", "全部模型") else tr("Models", "选择模型"))
                }
                items(otherModels, key = { "all:${it.instanceId}:${it.model}" }) { option ->
                    WatchModelOptionRow(
                        option = option,
                        providers = state.providers,
                        selected = selectedModel?.sameModelAs(option) == true,
                        isFavorite = false,
                        canToggleFavorite = state.canWriteSettings,
                        onSelect = { onSelectModel(option) },
                        onToggleFavorite = { onSetModelFavorite(ModelKey(option.instanceId, option.model), true) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchModelOptionRow(
    option: ModelOption,
    providers: List<ProviderInstance>,
    selected: Boolean,
    isFavorite: Boolean,
    canToggleFavorite: Boolean,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val c = Tf.colors
    val driver = remember(option, providers) { resolveDriverForModel(option, providers) }
    val providerName = remember(option, providers) {
        providers.firstOrNull { it.instanceId == option.instanceId }?.let(::providerDisplayName)
            ?: option.subProvider
    }
    val title = option.shortName ?: option.label
    val sub = listOfNotNull(
        providerName?.takeIf { it.isNotBlank() },
        if (selected) tr("Active", "当前") else null,
    ).joinToString(" · ")

    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) c.accent.copy(alpha = 0.20f) else c.s2,
        border = if (selected) BorderStroke(1.dp, c.accent) else null,
        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
    ) {
        Row(
            Modifier.padding(start = 11.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                ProviderMark(driver, null, Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = TrefoilType.rowTitle.copy(fontSize = 12.5.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                    color = if (selected) c.accent else c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        style = TrefoilType.meta.copy(fontSize = 10.sp),
                        color = if (selected) c.accent.copy(alpha = 0.85f) else c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (canToggleFavorite) {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isFavorite) TfIcons.StarFilled else TfIcons.Star,
                        contentDescription = if (isFavorite) tr("Unstar", "取消收藏") else tr("Star", "收藏"),
                        modifier = Modifier.size(14.dp),
                        tint = if (isFavorite) c.amber else c.muted,
                    )
                }
            } else if (selected) {
                Icon(TfIcons.Check, null, Modifier.size(15.dp), tint = c.accent)
            }
        }
    }
}

private fun watchEffortLabel(id: String, fallback: String): String = when (id.lowercase()) {
    "none", "off" -> l10n("Off", "关")
    "minimal" -> l10n("Min", "极低")
    "low" -> l10n("Low", "低")
    "medium" -> l10n("Med", "中")
    "high" -> l10n("High", "高")
    "xhigh" -> l10n("XHigh", "超高")
    "max" -> l10n("Max", "极高")
    "t3:default", "default" -> l10n("Default", "默认")
    else -> fallback
}

/** Dedicated full-screen runtime mode selector for watches. */
@Composable
internal fun WatchRuntimeModePickerScreen(
    state: ClientState,
    onBack: () -> Unit,
    onSelectMode: (RuntimeMode) -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val listState = rememberLazyListState()
    val supported = remember(state.selectedModel) {
        state.selectedModel?.supportedRuntimeModes?.takeIf { it.isNotEmpty() } ?: RuntimeMode.entries
    }

    WatchPageScaffold(
        title = tr("Runtime mode", "运行模式"),
        onBack = onBack,
        listState = listState,
        itemSpacing = 7.dp,
    ) {
            items(supported, key = { it.wire }) { mode ->
                val selected = (state.selectedRuntimeMode ?: state.defaultRuntimeMode ?: RuntimeMode.ApprovalRequired) == mode
                WatchActionPill(
                    label = watchRuntimeModeLabel(mode),
                    subtitle = watchRuntimeModeDesc(mode),
                    icon = if (selected) TfIcons.Check else TfIcons.Shield,
                    containerColor = if (selected) c.accent.copy(alpha = 0.2f) else c.s2,
                    contentColor = if (selected) c.accent else c.text,
                    borderColor = if (selected) c.accent else null,
                    onClick = {
                        onSelectMode(mode)
                        onBack()
                    },
                )
            }
    }
}

/** Dedicated two-step new thread screen for watches: pick project -> pick phrase or type first message. */
@Composable
internal fun WatchNewThreadScreen(
    state: ClientState,
    onBack: () -> Unit,
    onStartThread: (projectId: String, prompt: String) -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val listState = rememberLazyListState()
    val templates = LocalPromptTemplates.current.templates
    var chosenProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var promptText by rememberSaveable { mutableStateOf("") }
    val chosenProject = remember(state.projects, chosenProjectId) {
        chosenProjectId?.let { pid -> state.projects.firstOrNull { it.id == pid } }
    }

    WatchPageScaffold(
        title = if (chosenProject == null) tr("New thread", "新建对话") else chosenProject.title,
        subtitle = if (chosenProject == null) tr("Choose project", "选择项目") else tr("Send first prompt", "发送首条指令"),
        onBack = {
            if (chosenProjectId != null) chosenProjectId = null else onBack()
        },
        listState = listState,
        itemSpacing = 7.dp,
    ) {
            if (chosenProject == null) {
                if (state.projects.isEmpty()) {
                    item {
                        WatchCenteredNotice(
                            title = tr("No projects", "暂无项目"),
                            body = tr("Add a project in T3 Code first.", "请先在 T3 Code 中打开一个项目目录。"),
                        )
                    }
                } else {
                    items(state.projects, key = { it.id }) { proj ->
                        WatchActionPill(
                            label = proj.title,
                            subtitle = proj.path,
                            icon = TfIcons.Folder,
                            onClick = { chosenProjectId = proj.id },
                        )
                    }
                }
            } else {
                item(key = "new-thread-input") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = c.s1,
                        border = BorderStroke(1.dp, c.line),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            if (promptText.isEmpty()) {
                                Text(tr("Type prompt…", "输入指令…"), style = TrefoilType.meta, color = c.muted)
                            }
                            BasicTextField(
                                value = promptText,
                                onValueChange = { promptText = it },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, color = c.text),
                                cursorBrush = SolidColor(c.accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                item(key = "new-thread-send") {
                    WatchActionPill(
                        label = tr("Start thread", "发起对话"),
                        icon = TfIcons.Send,
                        containerColor = c.accent,
                        contentColor = c.onAccent,
                        enabled = promptText.isNotBlank(),
                        onClick = {
                            val text = promptText.trim()
                            if (text.isNotEmpty()) onStartThread(chosenProject.id, text)
                        },
                    )
                }
                if (templates.isNotEmpty()) {
                    item(key = "new-thread-tpl-header") {
                        WatchSectionTitle(tr("Quick phrases", "快捷短语直发"))
                    }
                    items(templates.take(6), key = { it.id }) { tpl ->
                        WatchActionPill(
                            label = tpl.title,
                            subtitle = tpl.body,
                            icon = TfIcons.Bolt,
                            onClick = { onStartThread(chosenProject.id, tpl.body) },
                        )
                    }
                }
            }
    }
}

/** Dedicated machines, quota/CPU/RAM status, standalone pairing, and standard-UI switch screen. */
@Composable
internal fun WatchMachinesScreen(
    state: ClientState,
    savedEnvironments: List<SavedEnvironment>,
    onBack: () -> Unit,
    onConnect: (SavedEnvironment) -> Unit,
    onPair: (url: String, name: String, allowInsecureHttp: Boolean) -> Unit,
    onOpenSsh: () -> Unit,
    onSwitchToStandardUi: () -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit = {},
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val listState = rememberLazyListState()
    val machineExtras = LocalMachineExtras.current
    val appearance = LocalClientAppearance.current
    val pinnedIds = machineExtras.pinnedEnvironmentIds
    val sortedEnvs = remember(savedEnvironments, pinnedIds) {
        savedEnvironments.sortedWith(
            compareByDescending<SavedEnvironment> { it.id in pinnedIds }
                .thenBy { it.name.lowercase() },
        )
    }

    LaunchedEffect(state.environment?.id, state.connection) {
        if (state.connection == ConnectionStatus.Connected) {
            machineExtras.onRefreshHostResources?.invoke()
        }
    }

    var showPairForm by rememberSaveable { mutableStateOf(savedEnvironments.isEmpty()) }
    var pairUrl by rememberSaveable { mutableStateOf("") }
    var pairName by rememberSaveable { mutableStateOf("") }
    var allowHttp by rememberSaveable { mutableStateOf(false) }

    val limitPct = remember(state.providers) { tightestLimitPercent(state.providers) }
    val hostRes = machineExtras.hostResources

    WatchPageScaffold(
        title = tr("Machines & status", "设备与状态"),
        subtitle = state.environment?.name,
        onBack = onBack,
        listState = listState,
        itemSpacing = 8.dp,
    ) {
            // Live quota + CPU / RAM card
            if (state.connection == ConnectionStatus.Connected && (limitPct != null || hostRes != null)) {
                item(key = "watch-status-card") {
                    WatchHostStatusCard(limitPct = limitPct, resources = hostRes)
                }
            }

            if (sortedEnvs.isNotEmpty()) {
                item(key = "watch-env-header") { WatchSectionTitle(tr("Saved machines", "已保存设备")) }
                items(sortedEnvs, key = { it.id }) { machine ->
                    val active = state.environment?.id == machine.id && state.connection == ConnectionStatus.Connected
                    val pinned = machine.id in pinnedIds
                    WatchActionPill(
                        label = machine.name.ifBlank { machine.baseUrl },
                        subtitle = if (active) tr("Connected", "已连接") else machine.baseUrl,
                        icon = if (active) TfIcons.Check else if (pinned) TfIcons.StarFilled else TfIcons.Server,
                        containerColor = if (active) c.accent.copy(alpha = 0.2f) else c.s2,
                        contentColor = if (active) c.accent else c.text,
                        borderColor = if (active) c.accent else null,
                        onClick = {
                            onConnect(machine)
                            onBack()
                        },
                    )
                }
            }

            // Standalone watch SSH & pairing section
            item(key = "watch-connect-header") { WatchSectionTitle(tr("Add machine", "添加设备")) }
            item(key = "watch-ssh-connect") {
                WatchActionPill(
                    label = tr("Connect over SSH", "通过 SSH 连接"),
                    subtitle = tr("Host, user & password/key", "主机、用户名与密码/私钥"),
                    icon = TfIcons.Terminal,
                    onClick = onOpenSsh,
                )
            }
            item(key = "watch-pair-toggle") {
                WatchActionPill(
                    label = if (showPairForm) tr("Hide pairing form", "收起配对表单") else tr("Pair with link", "配对链接连接"),
                    icon = TfIcons.Link,
                    onClick = { showPairForm = !showPairForm },
                )
            }
            if (showPairForm) {
                item(key = "watch-pair-form") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = c.s1,
                        border = BorderStroke(1.dp, c.line),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(tr("Pairing link or URL", "配对链接或服务器地址"), style = TrefoilType.meta, color = c.muted)
                            BasicTextField(
                                value = pairUrl,
                                onValueChange = { pairUrl = it },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, color = c.text),
                                cursorBrush = SolidColor(c.accent),
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { inner ->
                                    if (pairUrl.isEmpty()) Text("https://… / t3code://pair?…", style = TrefoilType.meta, color = c.muted)
                                    inner()
                                },
                            )
                            HorizontalDivider(color = c.line)
                            BasicTextField(
                                value = pairName,
                                onValueChange = { pairName = it },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, color = c.text),
                                cursorBrush = SolidColor(c.accent),
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { inner ->
                                    if (pairName.isEmpty()) Text(tr("Machine name (optional)", "设备名称（可选）"), style = TrefoilType.meta, color = c.muted)
                                    inner()
                                },
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(tr("Allow LAN HTTP", "允许局域网 HTTP"), style = TrefoilType.meta, color = c.muted)
                                Switch(checked = allowHttp, onCheckedChange = { allowHttp = it })
                            }
                            WatchActionPill(
                                label = tr("Connect", "开始配对"),
                                icon = TfIcons.Check,
                                containerColor = c.accent,
                                contentColor = c.onAccent,
                                enabled = pairUrl.isNotBlank() && !state.busy,
                                onClick = {
                                    onPair(pairUrl.trim(), pairName.trim(), allowHttp)
                                    onBack()
                                },
                            )
                        }
                    }
                }
            }

            // Theme mode switcher so watch background color can be changed anytime (Dark / Light / System)
            item(key = "watch-theme-header") { WatchSectionTitle(tr("Theme", "主题背景")) }
            item(key = "watch-theme-dark") {
                val selected = appearance.themeMode == AppThemeMode.Dark
                WatchActionPill(
                    label = tr("Dark", "深色背景"),
                    subtitle = if (selected) tr("Active", "当前使用") else null,
                    icon = if (selected) TfIcons.Check else TfIcons.Sparkle,
                    containerColor = if (selected) c.accent.copy(alpha = 0.2f) else c.s2,
                    contentColor = if (selected) c.accent else c.text,
                    borderColor = if (selected) c.accent else null,
                    onClick = { onSetThemeMode(AppThemeMode.Dark) },
                )
            }
            item(key = "watch-theme-light") {
                val selected = appearance.themeMode == AppThemeMode.Light
                WatchActionPill(
                    label = tr("Light", "浅色背景"),
                    subtitle = if (selected) tr("Active", "当前使用") else null,
                    icon = if (selected) TfIcons.Check else TfIcons.Settings,
                    containerColor = if (selected) c.accent.copy(alpha = 0.2f) else c.s2,
                    contentColor = if (selected) c.accent else c.text,
                    borderColor = if (selected) c.accent else null,
                    onClick = { onSetThemeMode(AppThemeMode.Light) },
                )
            }
            item(key = "watch-theme-system") {
                val selected = appearance.themeMode == AppThemeMode.System
                WatchActionPill(
                    label = tr("Auto / System", "自动（手表默认深色）"),
                    subtitle = if (selected) tr("Active", "当前使用") else null,
                    icon = if (selected) TfIcons.Check else TfIcons.Refresh,
                    containerColor = if (selected) c.accent.copy(alpha = 0.2f) else c.s2,
                    contentColor = if (selected) c.accent else c.text,
                    borderColor = if (selected) c.accent else null,
                    onClick = { onSetThemeMode(AppThemeMode.System) },
                )
            }

            // Always allow switching back to Standard UI in one tap
            item(key = "watch-ui-mode-header") { WatchSectionTitle(tr("Display mode", "界面形态")) }
            item(key = "watch-exit-mode") {
                WatchActionPill(
                    label = tr("Switch to Standard UI", "切回标准手机界面"),
                    subtitle = if (appearance.watchUiMode == WatchUiMode.Watch) tr("Currently forced Watch UI", "当前为手动手表模式")
                    else tr("Auto-detected Watch UI", "当前为自动手表模式"),
                    icon = TfIcons.Screens,
                    onClick = onSwitchToStandardUi,
                )
            }
    }
}

@Composable
private fun WatchHostStatusCard(
    limitPct: Int?,
    resources: HostResourcesSnapshot?,
) {
    val c = Tf.colors
    val cpuPct = resources?.cpuUtilization?.let { (it * 100.0).roundToInt().coerceIn(0, 100) }
    val memPct = if (resources?.totalMemoryBytes != null && resources.totalMemoryBytes!! > 0L && resources.availableMemoryBytes != null) {
        val used = (resources.totalMemoryBytes!! - resources.availableMemoryBytes!!).coerceAtLeast(0L)
        ((used.toDouble() / resources.totalMemoryBytes!!.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
    } else null

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (limitPct != null) {
                WatchProgressMetricRow(
                    label = tr("Quota left", "模型剩余额度"),
                    valueText = "$limitPct%",
                    progress = limitPct / 100f,
                    color = if (limitPct <= 15) c.red else if (limitPct <= 35) c.amber else c.accent,
                )
            }
            if (cpuPct != null) {
                WatchProgressMetricRow(
                    label = "CPU",
                    valueText = "$cpuPct%",
                    progress = cpuPct / 100f,
                    color = if (cpuPct >= 85) c.red else c.blue,
                )
            }
            if (memPct != null) {
                WatchProgressMetricRow(
                    label = tr("Memory", "内存"),
                    valueText = "$memPct%",
                    progress = memPct / 100f,
                    color = if (memPct >= 85) c.amber else c.accent,
                )
            }
        }
    }
}

@Composable
private fun WatchProgressMetricRow(
    label: String,
    valueText: String,
    progress: Float,
    color: androidx.compose.ui.graphics.Color,
) {
    val c = Tf.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.muted)
            Text(valueText, style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = color)
        }
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(5.dp),
            color = color,
            trackColor = c.s2,
        )
    }
}

@Composable
private fun watchRuntimeModeLabel(mode: RuntimeMode): String = when (mode) {
    RuntimeMode.ApprovalRequired -> tr("Supervised", "需要审批")
    RuntimeMode.AutoAcceptEdits -> tr("Auto-accept edits", "自动接受编辑")
    RuntimeMode.Auto -> tr("Auto", "自动模式")
    RuntimeMode.FullAccess -> tr("Full access", "完全访问")
}

@Composable
private fun watchRuntimeModeDesc(mode: RuntimeMode): String = when (mode) {
    RuntimeMode.ApprovalRequired -> tr("Ask before commands & edits", "命令和修改前均需确认")
    RuntimeMode.AutoAcceptEdits -> tr("Auto-approve file edits", "自动允许文件修改")
    RuntimeMode.Auto -> tr("Approve routine actions", "常规操作自动执行")
    RuntimeMode.FullAccess -> tr("No approval prompts", "全自动无确认弹窗")
}
