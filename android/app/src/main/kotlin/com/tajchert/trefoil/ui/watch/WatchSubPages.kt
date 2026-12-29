package com.tajchert.trefoil.ui.watch

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.formatContextWindowTokens
import com.tajchert.trefoil.ui.*
import kotlinx.coroutines.launch
import com.tajchert.trefoil.ui.screens.aggregateBrowserPhase
import com.tajchert.trefoil.ui.screens.color
import com.tajchert.trefoil.ui.screens.label
import com.tajchert.trefoil.ui.screens.shortBrowserHost
import com.tajchert.trefoil.ui.settings.AppCodeFont
import com.tajchert.trefoil.ui.settings.AppColorPalette
import com.tajchert.trefoil.ui.settings.AppThemeMode
import com.tajchert.trefoil.ui.settings.AppUiFont
import com.tajchert.trefoil.ui.settings.BASE_BODY_FONT_WEIGHT
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.FONT_WEIGHT_OFFSET_STEP
import com.tajchert.trefoil.ui.settings.LocalClientAppearance
import com.tajchert.trefoil.ui.settings.MAX_CODE_FONT_SIZE_SP
import com.tajchert.trefoil.ui.settings.MAX_FONT_WEIGHT_OFFSET
import com.tajchert.trefoil.ui.settings.MAX_UI_FONT_SCALE
import com.tajchert.trefoil.ui.settings.MIN_CODE_FONT_SIZE_SP
import com.tajchert.trefoil.ui.settings.MIN_FONT_WEIGHT_OFFSET
import com.tajchert.trefoil.ui.settings.MIN_UI_FONT_SCALE
import com.tajchert.trefoil.ui.settings.WatchUiMode
import com.tajchert.trefoil.ui.settings.normalizeFontWeightOffset
import kotlin.math.roundToInt

/** Dedicated thread details & actions page for small watch screens. */
@Composable
internal fun WatchThreadInfoScreen(
    state: ClientState,
    threadId: String,
    draft: ThreadDraft? = null,
    onBack: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenRuntimeModePicker: () -> Unit,
    onOpenBrowser: () -> Unit,
    onThreadAction: (ThreadTarget, ThreadAction, String?) -> Unit,
    onLeaveThread: () -> Unit,
    onCompactContext: (() -> Unit)? = null,
    onForkThread: (suspend () -> Result<String>)? = null,
) {
    val c = Tf.colors
    val scope = rememberCoroutineScope()
    var forking by remember(threadId) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val thread = remember(state.threads, threadId) { state.threads.firstOrNull { it.id == threadId } }
    val effectiveProjectId = draft?.projectId ?: thread?.projectId
    val project = remember(state.projects, effectiveProjectId) {
        effectiveProjectId?.let { pid -> state.projects.firstOrNull { it.id == pid } }
    }
    val selectedModel = draft?.model ?: state.selectedModel
    val selectedModelOptions = draft?.modelOptions ?: state.displayedModelOptions
    val modelLabel = selectedModel?.let { it.shortName ?: it.label } ?: tr("Default", "默认")
    val modelDriver = remember(selectedModel, state.providers) { resolveDriverForModel(selectedModel, state.providers) }
    val reasoningSpec = selectedModel?.reasoning
    val currentReasoningLabel = remember(reasoningSpec, selectedModelOptions) {
        if (reasoningSpec == null) null
        else {
            val raw = (selectedModelOptions[reasoningSpec.id] as? String) ?: reasoningSpec.currentValue
            reasoningSpec.selectableChoices.firstOrNull { it.id == raw }?.label ?: raw
        }
    }
    val currentRuntimeMode = draft?.runtimeMode ?: state.selectedRuntimeMode ?: state.defaultRuntimeMode ?: RuntimeMode.ApprovalRequired
    val runtimeLabel = watchRuntimeModeLabel(currentRuntimeMode)
    val envId = state.environment?.id
    val threadBrowsers = remember(state.screens, threadId) { state.screens.browsersFor(threadId) }
    val browserPhase = remember(threadBrowsers) { aggregateBrowserPhase(threadBrowsers) }
    val hasForkableHistory = remember(thread, state.messages) {
        thread != null && (
            thread.latestUserMessageAt != null ||
                thread.latestRunId != null ||
                state.messages.any { it.role == "user" || it.role == "assistant" }
            )
    }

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
                            text = thread?.title?.ifBlank { tr("Untitled thread", "未命名对话") }
                                ?: if (draft != null) tr("New thread", "新建对话") else tr("Conversation", "对话"),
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

            val contextWindow = if (draft == null) state.contextWindow else null
            if (contextWindow != null) {
                item(key = "info-context-window") {
                    WatchContextWindowCard(
                        usage = contextWindow,
                        canCompact = onCompactContext != null &&
                            contextWindowCompactAvailable(state, draft, waiting = false, compacting = false),
                        onCompact = { onCompactContext?.invoke() },
                    )
                }
            }

            item(key = "info-section-controls") { WatchSectionTitle(tr("Model & browser", "模型与浏览器")) }

            item(key = "info-model") {
                Surface(
                    onClick = onOpenModelPicker,
                    enabled = state.models.isNotEmpty(),
                    shape = RoundedCornerShape(22.dp),
                    color = c.s2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .tactileSpringPress(enabled = state.models.isNotEmpty(), pressedScale = 0.95f),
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
                val canFork = draft == null && !thread.isProviderNativeSubagentThread() &&
                    !archived &&
                    thread.deletedAt == null &&
                    state.connection == ConnectionStatus.Connected &&
                    state.canWrite &&
                    !state.busy &&
                    onForkThread != null &&
                    hasForkableHistory
                item(key = "info-section-actions") { WatchSectionTitle(tr("Thread actions", "对话管理")) }
                if (canFork) {
                    item(key = "info-fork") {
                        WatchActionPill(
                            label = if (forking) tr("Forking…", "正在分叉…") else tr("Fork conversation", "分叉对话"),
                            icon = TfIcons.Fork,
                            enabled = !forking,
                            onClick = {
                                if (forking) return@WatchActionPill
                                forking = true
                                scope.launch {
                                    try {
                                        onForkThread?.invoke()
                                    } finally {
                                        forking = false
                                    }
                                }
                            },
                        )
                    }
                }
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

@Composable
private fun WatchContextWindowCard(
    usage: ContextWindowUsage,
    canCompact: Boolean,
    onCompact: () -> Unit,
) {
    val c = Tf.colors
    val tone = contextWindowTone(usage.usedPercentage)
    val accentColor = when (tone) {
        ContextWindowTone.Normal -> c.accent
        ContextWindowTone.Warning -> c.amber
        ContextWindowTone.Critical -> c.red
    }
    val badgeBg = when (tone) {
        ContextWindowTone.Normal -> c.accentSoft
        ContextWindowTone.Warning -> c.amberSoft
        ContextWindowTone.Critical -> c.red.copy(alpha = 0.16f)
    }
    val summaryLabel = contextWindowSummaryLabel(usage)
    val usedShort = formatContextWindowTokens(usage.usedTokens)
    val maxShort = usage.maxTokens?.let(::formatContextWindowTokens)
    val remainingShort = usage.remainingTokens?.let(::formatContextWindowTokens)
    val threshold = usage.autoCompactThreshold
    val thresholdFraction = if (threshold != null && usage.maxTokens != null && usage.maxTokens!! > 0L && threshold < usage.maxTokens!!) {
        (threshold.toFloat() / usage.maxTokens!!.toFloat()).coerceIn(0.05f, 0.98f)
    } else null

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, if (tone == ContextWindowTone.Normal) c.line else accentColor.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("watch-context-window-card"),
    ) {
        Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr("Context window", "上下文窗口"),
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                )
                Surface(shape = RoundedCornerShape(8.dp), color = badgeBg) {
                    RollingNumericText(
                        text = summaryLabel,
                        style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (usage.usedPercentage != null) {
                val animationsOff = rememberAnimationsOff()
                val animatedFraction = animateFloatAsState(
                    targetValue = (usage.usedPercentage!! / 100f).coerceIn(0f, 1f),
                    animationSpec = if (animationsOff) snap() else TfMotion.SpatialSpring,
                    label = "watchCtxFraction",
                )
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp),
                ) {
                    val barH = 5.dp.toPx()
                    val topY = (size.height - barH) / 2f
                    val radius = CornerRadius(barH / 2f, barH / 2f)
                    drawRoundRect(
                        color = c.s2,
                        topLeft = Offset(0f, topY),
                        size = Size(size.width, barH),
                        cornerRadius = radius,
                    )
                    val fraction = animatedFraction.value.coerceIn(0f, 1f)
                    val fillW = (size.width * fraction).coerceAtLeast(if (fraction > 0f) barH else 0f)
                    if (fillW > 0f) {
                        drawRoundRect(
                            color = accentColor,
                            topLeft = Offset(0f, topY),
                            size = Size(fillW, barH),
                            cornerRadius = radius,
                        )
                    }
                    if (thresholdFraction != null) {
                        val x = size.width * thresholdFraction
                        drawLine(
                            color = c.muted,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 1.5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
            val tokenLine = buildString {
                append(usedShort)
                if (maxShort != null) append(" / $maxShort") else append(" tokens")
                if (remainingShort != null) append(" · ").append(tr("$remainingShort left", "余 $remainingShort"))
            }
            Text(
                text = tokenLine,
                style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                color = c.muted,
                maxLines = 2,
            )
            if (threshold != null && threshold > 0L) {
                RollingNumericText(
                    text = tr(
                        "Auto-compact ~${formatContextWindowTokens(threshold)}",
                        "自动压缩阈值约 ${formatContextWindowTokens(threshold)}",
                    ),
                    style = TrefoilType.meta.copy(fontSize = 10.sp),
                    color = c.muted,
                )
            }
            if (canCompact) {
                Surface(
                    onClick = onCompact,
                    shape = RoundedCornerShape(18.dp),
                    color = c.accentSoft,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp)
                        .tactileSpringPress(pressedScale = 0.95f)
                        .testTag("watch-context-compact-button"),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tr("Compact (/compact)", "压缩上下文 (/compact)"),
                            style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                            color = c.accent,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** Dedicated full-screen runtime mode selector for watches. */
@Composable
internal fun WatchRuntimeModePickerScreen(
    state: ClientState,
    draft: ThreadDraft? = null,
    onBack: () -> Unit,
    onSelectMode: (RuntimeMode) -> Unit,
) {
    val c = Tf.colors
    val listState = rememberLazyListState()
    val activeModel = draft?.model ?: state.selectedModel
    val supported = remember(activeModel) {
        activeModel?.supportedRuntimeModes?.takeIf { it.isNotEmpty() } ?: RuntimeMode.entries
    }
    val currentMode = draft?.runtimeMode ?: state.selectedRuntimeMode ?: state.defaultRuntimeMode ?: RuntimeMode.ApprovalRequired

    WatchPageScaffold(
        title = tr("Runtime mode", "运行模式"),
        onBack = onBack,
        listState = listState,
        itemSpacing = 7.dp,
    ) {
            items(supported, key = { it.wire }) { mode ->
                val selected = currentMode == mode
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

/** Dedicated machines, quota/CPU/RAM status, standalone pairing, and standard-UI switch screen. */
@Composable
internal fun WatchMachinesScreen(
    state: ClientState,
    savedEnvironments: List<SavedEnvironment>,
    onBack: () -> Unit,
    onConnect: (SavedEnvironment) -> Unit,
    onPair: (url: String, name: String, allowInsecureHttp: Boolean) -> Unit,
    onOpenSsh: () -> Unit,
    onOpenUsage: () -> Unit = {},
    onOpenFontSettings: () -> Unit = {},
    onSwitchToStandardUi: () -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit = {},
    rawAppearance: ClientAppearanceSettings = LocalClientAppearance.current,
    onUpdateAppearance: (ClientAppearanceSettings) -> Unit = {},
    connectionAttempt: ConnectionAttempt = ConnectionAttempt(),
    keepConnected: Boolean = false,
    keepAliveActive: Boolean = false,
    onKeepConnectedChange: ((Boolean) -> Unit)? = null,
    noBackgroundMode: Boolean = false,
    onNoBackgroundModeChange: ((Boolean) -> Unit)? = null,
    watchHighRefreshRate: Boolean = true,
    onWatchHighRefreshRateChange: ((Boolean) -> Unit)? = null,
    agentNotifications: Boolean = true,
    onAgentNotificationsChange: ((Boolean) -> Unit)? = null,
    ignoringBatteryOptimizations: Boolean? = null,
    onOpenBatteryOptimizationSettings: (() -> Unit)? = null,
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
    var pairSubmittedAttemptId by remember { mutableStateOf<Long?>(null) }
    var seenPairProgress by remember { mutableStateOf(false) }
    val latestOnBack by rememberUpdatedState(onBack)

    val pairAttempt = connectionAttempt.takeIf { it.kind == ConnectionKind.Pairing }
    val pairingInProgress = pairSubmittedAttemptId != null &&
        (state.busy || pairAttempt?.phase == ConnectionPhase.Testing || !seenPairProgress)
    val pairStageText = pairAttempt?.message?.takeIf { pairAttempt.phase == ConnectionPhase.Testing && it.isNotBlank() }
    val pairErrorText = pairAttempt?.message?.takeIf { pairAttempt.phase == ConnectionPhase.Failed && it.isNotBlank() }

    LaunchedEffect(
        pairSubmittedAttemptId,
        state.connection,
        state.busy,
        connectionAttempt.id,
        connectionAttempt.kind,
        connectionAttempt.phase,
    ) {
        val baselineId = pairSubmittedAttemptId ?: return@LaunchedEffect
        val isFresh = connectionAttempt.id != baselineId && connectionAttempt.kind == ConnectionKind.Pairing
        if (isFresh || state.busy || (connectionAttempt.kind == ConnectionKind.Pairing && connectionAttempt.phase == ConnectionPhase.Testing)) {
            seenPairProgress = true
        }
        if (seenPairProgress &&
            connectionAttempt.kind == ConnectionKind.Pairing &&
            connectionAttempt.phase == ConnectionPhase.Failed &&
            !state.busy
        ) {
            pairSubmittedAttemptId = null
            seenPairProgress = false
            return@LaunchedEffect
        }
        if (seenPairProgress &&
            state.connection == ConnectionStatus.Connected &&
            !state.busy &&
            connectionAttempt.kind == ConnectionKind.Pairing &&
            connectionAttempt.phase != ConnectionPhase.Testing &&
            connectionAttempt.phase != ConnectionPhase.Failed
        ) {
            pairSubmittedAttemptId = null
            seenPairProgress = false
            pairUrl = ""
            pairName = ""
            latestOnBack()
        }
    }

    val limitPct = remember(state.providers) { watchOverallTightestPercent(state.providers) }
    val updatableProviders = remember(state.providers) {
        state.providers.filter {
            it.enabled && (it.updateAvailable ||
                it.updateStatus.equals("queued", ignoreCase = true) ||
                it.updateStatus.equals("running", ignoreCase = true) ||
                it.updateStatus.equals("updating", ignoreCase = true))
        }
    }
    val hostRes = machineExtras.hostResources

    WatchPageScaffold(
        title = tr("Machines & status", "设备与状态"),
        subtitle = state.environment?.name,
        onBack = onBack,
        listState = listState,
        itemSpacing = 8.dp,
    ) {
            // Live quota + CPU / RAM card (tappable to view detailed model quotas)
            if (state.connection == ConnectionStatus.Connected && (limitPct != null || hostRes != null)) {
                item(key = "watch-status-card") {
                    WatchHostStatusCard(
                        limitPct = limitPct,
                        resources = hostRes,
                        onOpenUsage = onOpenUsage,
                    )
                }
            }
            if (state.connection == ConnectionStatus.Connected) {
                item(key = "watch-usage-entry") {
                    val qTint = limitPct?.let { watchLimitTint(it, c) }
                    WatchActionPill(
                        label = tr("Model limits", "查看模型剩余额度"),
                        subtitle = limitPct?.let { tr("Lowest $it% left · All providers", "最低剩余 $it% · 查看全部服务商") }
                            ?: tr("Check all model & provider quotas", "查看所有模型与服务商额度"),
                        icon = TfIcons.Gauge,
                        contentColor = if (limitPct != null && limitPct <= 30) qTint else null,
                        borderColor = if (limitPct != null && limitPct <= 30) qTint?.copy(alpha = 0.55f) else null,
                        onClick = onOpenUsage,
                    )
                }

                // T3 Code server version & update check + Agent providers refresh/update
                val envServerUpdate = machineExtras.serverUpdate.takeIf { it.environmentId == null || it.environmentId == state.environment?.id }
                    ?: ServerUpdateUiState()
                val availableServer = envServerUpdate.availableRelease?.takeIf { it.version.isNotBlank() && it.version != state.serverVersion }
                val busyKeys = machineExtras.providerActionBusy
                val refreshingProviders = "refresh_all" in busyKeys || "refresh" in busyKeys || "all" in busyKeys
                val bannerText = machineExtras.providerNotice ?: envServerUpdate.notice
                if (!bannerText.isNullOrBlank()) {
                    item(key = "watch-maint-notice") {
                        Text(
                            text = bannerText,
                            style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                            color = c.accent,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        )
                    }
                }
                if (machineExtras.onCheckServerUpdate != null || state.serverVersion != null) {
                    item(key = "watch-t3-header") { WatchSectionTitle("T3 Code") }
                    item(key = "watch-t3-check") {
                        WatchActionPill(
                            label = if (envServerUpdate.checking) tr("Checking updates…", "正在检查更新…") else tr("Check for updates", "检查更新"),
                            subtitle = state.serverVersion?.let { tr("Version $it", "版本 $it") } ?: tr("Server version", "服务端版本"),
                            icon = TfIcons.Refresh,
                            enabled = !envServerUpdate.checking && !envServerUpdate.updating && machineExtras.onCheckServerUpdate != null,
                            onClick = { machineExtras.onCheckServerUpdate?.invoke() },
                        )
                    }
                    if (availableServer != null && !state.serverSelfUpdateCapability.isNullOrBlank() && machineExtras.onApplyServerUpdate != null) {
                        item(key = "watch-t3-apply") {
                            WatchActionPill(
                                label = if (envServerUpdate.updating) tr("Updating server…", "正在更新服务端…") else tr("Update to ${availableServer.version}", "更新至 ${availableServer.version}"),
                                icon = TfIcons.Refresh,
                                containerColor = c.accent.copy(alpha = 0.2f),
                                contentColor = c.accent,
                                borderColor = c.accent.copy(alpha = 0.6f),
                                enabled = !envServerUpdate.updating && !envServerUpdate.checking,
                                onClick = { machineExtras.onApplyServerUpdate.invoke() },
                            )
                        }
                    }
                }
                if (machineExtras.onRefreshProviders != null) {
                    item(key = "watch-prov-header") { WatchSectionTitle(tr("Agent providers", "智能体提供方")) }
                    item(key = "watch-prov-refresh") {
                        WatchActionPill(
                            label = if (refreshingProviders) tr("Refreshing providers…", "正在刷新提供方…") else tr("Refresh providers", "刷新提供方"),
                            subtitle = tr("${state.providers.size} configured", "已配置 ${state.providers.size} 个"),
                            icon = TfIcons.Refresh,
                            enabled = !refreshingProviders,
                            onClick = { machineExtras.onRefreshProviders.invoke() },
                        )
                    }
                    if (updatableProviders.isNotEmpty()) {
                        items(updatableProviders, key = { "watch-prov-upd:${it.instanceId}:${it.driver}" }) { provider ->
                            val isUpd = provider.instanceId in busyKeys ||
                                provider.driver in busyKeys ||
                                provider.updateStatus.equals("queued", ignoreCase = true) ||
                                provider.updateStatus.equals("running", ignoreCase = true) ||
                                provider.updateStatus.equals("updating", ignoreCase = true)
                            val verLine = buildList {
                                provider.version?.takeIf { it.isNotBlank() }?.let(::add)
                                provider.latestVersion?.takeIf { it.isNotBlank() }?.let { add(tr("Latest $it", "最新 $it")) }
                            }.joinToString(" · ")
                            val sub = if (isUpd) provider.updateMessage?.takeIf { it.isNotBlank() } ?: verLine.ifEmpty { null }
                            else verLine.ifEmpty { null }
                            WatchActionPill(
                                label = if (isUpd) tr("Updating ${providerDisplayName(provider)}…", "正在更新 ${providerDisplayName(provider)}…")
                                else tr("Update ${providerDisplayName(provider)}", "更新 ${providerDisplayName(provider)}"),
                                subtitle = sub,
                                icon = TfIcons.Refresh,
                                containerColor = c.accent.copy(alpha = 0.16f),
                                contentColor = c.accent,
                                borderColor = c.accent.copy(alpha = 0.55f),
                                enabled = state.canManageProviders && !isUpd && machineExtras.onUpdateProvider != null,
                                onClick = {
                                    machineExtras.onUpdateProvider?.invoke(
                                        provider.driver,
                                        provider.instanceId.takeIf { it.isNotBlank() },
                                        provider.recommendedInstallVersion,
                                    )
                                },
                            )
                        }
                    }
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
                            if (pairingInProgress || pairAttempt?.phase == ConnectionPhase.Testing) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = c.accent, trackColor = c.s2)
                                    Text(
                                        text = pairStageText ?: tr("Pairing and verifying connection…", "正在配对并验证连接…"),
                                        style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                                        color = c.muted,
                                    )
                                }
                            } else if (!pairErrorText.isNullOrBlank()) {
                                Text(
                                    text = pairErrorText,
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                                    color = c.red,
                                )
                            }
                            WatchActionPill(
                                label = if (pairingInProgress || pairAttempt?.phase == ConnectionPhase.Testing) tr("Pairing…", "正在配对…") else tr("Connect", "开始配对"),
                                icon = TfIcons.Check,
                                containerColor = c.accent,
                                contentColor = c.onAccent,
                                enabled = pairUrl.isNotBlank() && !state.busy && !pairingInProgress,
                                onClick = {
                                    pairSubmittedAttemptId = connectionAttempt.id
                                    seenPairProgress = false
                                    onPair(pairUrl.trim(), pairName.trim(), allowHttp)
                                },
                            )
                        }
                    }
                }
            }

            if (onNoBackgroundModeChange != null || onKeepConnectedChange != null || onAgentNotificationsChange != null) {
                item(key = "watch-background-header") { WatchSectionTitle(tr("Background & alerts", "后台与通知")) }
                if (onNoBackgroundModeChange != null) {
                    item(key = "watch-no-background-toggle") {
                        WatchTogglePill(
                            label = tr("No background", "不挂后台"),
                            subtitle = if (noBackgroundMode) {
                                tr("Disconnect & exit immediately on sleep", "息屏/切回表盘立即断开并退出，最省电")
                            } else {
                                tr("Off · Stays briefly after leaving", "已关闭 · 离开后短暂保留连接")
                            },
                            icon = TfIcons.Disconnect,
                            checked = noBackgroundMode,
                            highlightColor = c.green,
                            onCheckedChange = onNoBackgroundModeChange,
                        )
                    }
                }
                if (onKeepConnectedChange != null) {
                    item(key = "watch-keep-alive-toggle") {
                        val statusSubtitle = when {
                            keepConnected && keepAliveActive -> tr("Active · Keeping connection open", "保活运行中 · 熄屏保持连接")
                            keepConnected -> tr("Enabled · Starts when connected", "已开启 · 连上设备后自动保活")
                            else -> tr("Off · May disconnect in background", "已关闭 · 切后台后可能断开")
                        }
                        WatchTogglePill(
                            label = tr("Background keep-alive", "后台保活"),
                            subtitle = statusSubtitle,
                            icon = TfIcons.Bolt,
                            checked = keepConnected,
                            highlightColor = if (keepAliveActive) c.green else c.accent,
                            onCheckedChange = onKeepConnectedChange,
                        )
                    }
                    if (keepConnected && !noBackgroundMode && onOpenBatteryOptimizationSettings != null) {
                        item(key = "watch-battery-optimization") {
                            val unrestricted = ignoringBatteryOptimizations == true
                            WatchActionPill(
                                label = if (unrestricted) {
                                    tr("Battery unrestricted", "已忽略电池优化")
                                } else {
                                    tr("Ignore battery limits", "允许后台无限制运行")
                                },
                                subtitle = if (unrestricted) {
                                    tr("Protected from background kills", "已放行后台限制，保活更稳")
                                } else {
                                    tr("Recommended on watches to stay alive", "手表建议开启，防止熄屏被杀")
                                },
                                icon = if (unrestricted) TfIcons.ShieldCheck else TfIcons.Shield,
                                containerColor = if (unrestricted) c.green.copy(alpha = 0.14f) else c.amber.copy(alpha = 0.16f),
                                contentColor = if (unrestricted) c.green else c.amber,
                                borderColor = if (unrestricted) c.green.copy(alpha = 0.4f) else c.amber.copy(alpha = 0.5f),
                                onClick = onOpenBatteryOptimizationSettings,
                            )
                        }
                    }
                }
                if (onAgentNotificationsChange != null) {
                    item(key = "watch-agent-notifications-toggle") {
                        WatchTogglePill(
                            label = tr("Agent alerts", "代理状态通知"),
                            subtitle = if (agentNotifications) {
                                tr("Notify on approval or finish", "需要审批或任务完成时提醒")
                            } else {
                                tr("Muted", "已关闭提醒")
                            },
                            icon = TfIcons.Sparkle,
                            checked = agentNotifications,
                            onCheckedChange = onAgentNotificationsChange,
                        )
                    }
                }
            }

            // High refresh rate toggle (shown only when the watch display supports >60Hz)
            if (env.maxRefreshRateHz > 61f && onWatchHighRefreshRateChange != null) {
                item(key = "watch-refresh-header") { WatchSectionTitle(tr("Display", "屏幕刷新率")) }
                item(key = "watch-high-refresh-toggle") {
                    val hz = env.maxRefreshRateHz.roundToInt()
                    WatchTogglePill(
                        label = tr("High refresh · ${hz}Hz", "高刷新率 · ${hz}Hz"),
                        subtitle = if (watchHighRefreshRate) {
                            tr("Smooth scrolling & crown; drops when idle", "滑动与表冠高刷丝滑，静止自动省电")
                        } else {
                            tr("Capped at 60Hz to save extra battery", "已锁定 60Hz 以进一步省电")
                        },
                        icon = TfIcons.Bolt,
                        checked = watchHighRefreshRate,
                        highlightColor = c.accent,
                        onCheckedChange = onWatchHighRefreshRateChange,
                    )
                }
            }

            // Font & text size settings entry
            item(key = "watch-font-header") { WatchSectionTitle(tr("Typography", "字体与字号")) }
            item(key = "watch-font-entry") {
                val pct = (rawAppearance.fontScale * 100f).roundToInt()
                WatchActionPill(
                    label = tr("Font & size", "字体与字号设置"),
                    subtitle = "${watchUiFontLabel(rawAppearance.uiFont)} · $pct% · ${rawAppearance.codeFontSizeSp}sp",
                    icon = TfIcons.Edit,
                    onClick = onOpenFontSettings,
                )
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

            item(key = "watch-palette-header") { WatchSectionTitle(tr("Color palette", "配色方案")) }
            AppColorPalette.entries.forEach { palette ->
                item(key = "watch-palette-${palette.wire}") {
                    val selected = rawAppearance.colorPalette == palette
                    val preview = remember(palette, c.isDark) { resolveTrefoilColors(palette, c.isDark) }
                    WatchActionPill(
                        label = appColorPaletteLabel(palette),
                        subtitle = if (selected) tr("Active", "当前使用") else null,
                        icon = if (selected) TfIcons.Check else TfIcons.Sparkle,
                        containerColor = if (selected) preview.accent.copy(alpha = 0.22f) else c.s2,
                        contentColor = if (selected) preview.accent else c.text,
                        borderColor = if (selected) preview.accent else preview.accent.copy(alpha = 0.35f),
                        onClick = { onUpdateAppearance(rawAppearance.copy(colorPalette = palette)) },
                    )
                }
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
    onOpenUsage: () -> Unit = {},
) {
    val c = Tf.colors
    val cpuPct = resources?.cpuUtilization?.let { (it * 100.0).roundToInt().coerceIn(0, 100) }
    val memPct = if (resources?.totalMemoryBytes != null && resources.totalMemoryBytes!! > 0L && resources.availableMemoryBytes != null) {
        val used = (resources.totalMemoryBytes!! - resources.availableMemoryBytes!!).coerceAtLeast(0L)
        ((used.toDouble() / resources.totalMemoryBytes!!.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
    } else null

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .tactileSpringPress(pressedScale = 0.96f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpenUsage),
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.line),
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
    color: Color,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val animatedProgress = animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = if (animationsOff) snap() else TfMotion.SpatialSpring,
        label = "watchMetricProgress",
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.muted)
            RollingNumericText(text = valueText, style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = color)
        }
        LinearProgressIndicator(
            progress = { animatedProgress.value.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(5.dp),
            color = color,
            trackColor = c.s2,
        )
    }
}

@Composable
internal fun watchRuntimeModeLabel(mode: RuntimeMode): String = when (mode) {
    RuntimeMode.ApprovalRequired -> tr("Supervised", "需要审批")
    RuntimeMode.AutoAcceptEdits -> tr("Auto-accept edits", "自动接受编辑")
    RuntimeMode.Auto -> tr("Auto", "自动模式")
    RuntimeMode.FullAccess -> tr("Full access", "完全访问")
}

@Composable
internal fun watchRuntimeModeDesc(mode: RuntimeMode): String = when (mode) {
    RuntimeMode.ApprovalRequired -> tr("Ask before commands & edits", "命令和修改前均需确认")
    RuntimeMode.AutoAcceptEdits -> tr("Auto-approve file edits", "自动允许文件修改")
    RuntimeMode.Auto -> tr("Approve routine actions", "常规操作自动执行")
    RuntimeMode.FullAccess -> tr("No approval prompts", "全自动无确认弹窗")
}

@Composable
internal fun watchUiFontLabel(font: AppUiFont): String = when (font) {
    AppUiFont.Inter -> "Inter"
    AppUiFont.SystemSans -> tr("System Sans", "系统无衬线")
    AppUiFont.Serif -> tr("Serif", "衬线体")
    AppUiFont.Monospace -> tr("Monospace", "系统等宽")
    AppUiFont.ComicSans -> "Comic Sans"
    AppUiFont.ComicSansBold -> tr("Comic Sans Bold", "Comic Sans 粗体")
    AppUiFont.Huninn -> tr("Huninn Rounded", "粉圆体 (Huninn)")
    AppUiFont.NeoXiHei -> tr("Neo XiHei (PingFang)", "新晰黑（苹方风）")
    AppUiFont.Custom -> tr("Custom Font", "自定义字体")
}

@Composable
internal fun watchCodeFontLabel(font: AppCodeFont): String = when (font) {
    AppCodeFont.JetBrainsMono -> "JetBrains Mono"
    AppCodeFont.SystemDefault -> tr("System Default", "系统默认")
    AppCodeFont.SystemMono -> tr("System Mono", "系统等宽")
    AppCodeFont.ComicSans -> "Comic Sans"
    AppCodeFont.ComicSansBold -> tr("Comic Sans Bold", "Comic Sans 粗体")
    AppCodeFont.Huninn -> tr("Huninn Rounded", "粉圆体 (Huninn)")
    AppCodeFont.NeoXiHei -> tr("Neo XiHei (PingFang)", "新晰黑（苹方风）")
}

private val WATCH_FONT_SCALE_PRESETS = listOf(0.85f to "85%", 1.00f to "100%", 1.15f to "115%", 1.30f to "130%")

/** Dedicated full-screen watch font family & font scale settings page. */
@Composable
internal fun WatchFontSettingsScreen(
    appearance: ClientAppearanceSettings,
    onUpdateAppearance: (ClientAppearanceSettings) -> Unit,
    onBack: () -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val colorSpec = remember(animationsOff) {
        if (animationsOff) snap<Color>() else tween<Color>(160, easing = EmphasizedDecelerate)
    }
    val listState = rememberLazyListState()
    val scalePct = (appearance.fontScale * 100f).roundToInt()
    val availableUiFonts = remember(appearance.customUiFontName) {
        AppUiFont.entries.filter { it != AppUiFont.Custom || appearance.customUiFontName.isNotBlank() }
    }

    fun setScale(next: Float) {
        val stepped = ((next * 20f).roundToInt() / 20f).coerceIn(MIN_UI_FONT_SCALE, MAX_UI_FONT_SCALE)
        onUpdateAppearance(appearance.copy(fontScale = stepped))
    }

    val weightOffset = normalizeFontWeightOffset(appearance.fontWeightOffset)
    val displayWeight = BASE_BODY_FONT_WEIGHT + weightOffset

    fun setCodeSp(next: Int) {
        onUpdateAppearance(appearance.copy(codeFontSizeSp = next.coerceIn(MIN_CODE_FONT_SIZE_SP, MAX_CODE_FONT_SIZE_SP)))
    }

    fun setWeightOffset(next: Int) {
        onUpdateAppearance(appearance.copy(fontWeightOffset = normalizeFontWeightOffset(next)))
    }

    WatchPageScaffold(
        title = tr("Font & size", "字体与字号"),
        subtitle = "$scalePct% · W$displayWeight · ${appearance.codeFontSizeSp}sp",
        onBack = onBack,
        listState = listState,
        itemSpacing = 8.dp,
    ) {
        item(key = "font-scale-header", contentType = "section") {
            WatchSectionTitle(tr("UI text size", "界面字号缩放"))
        }
        item(key = "font-scale-card", contentType = "card") {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = c.s1,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val canDecScale = appearance.fontScale > MIN_UI_FONT_SCALE + 0.005f
                        val canIncScale = appearance.fontScale < MAX_UI_FONT_SCALE - 0.005f
                        Surface(
                            onClick = { setScale(appearance.fontScale - 0.05f) },
                            enabled = canDecScale,
                            shape = CircleShape,
                            color = c.s2,
                            modifier = Modifier.size(34.dp).tactileSpringPress(enabled = canDecScale, pressedScale = 0.90f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("−", style = TrefoilType.rowTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = c.text)
                            }
                        }
                        RollingNumberText(
                            value = scalePct,
                            suffix = "%",
                            style = TrefoilType.mono.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                            color = c.accent,
                        )
                        Surface(
                            onClick = { setScale(appearance.fontScale + 0.05f) },
                            enabled = canIncScale,
                            shape = CircleShape,
                            color = c.s2,
                            modifier = Modifier.size(34.dp).tactileSpringPress(enabled = canIncScale, pressedScale = 0.90f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("+", style = TrefoilType.rowTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = c.text)
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        WATCH_FONT_SCALE_PRESETS.forEach { (preset, label) ->
                            val selected = kotlin.math.abs(appearance.fontScale - preset) < 0.025f
                            val chipBg by animateColorAsState(if (selected) c.accent.copy(alpha = 0.22f) else c.s2, colorSpec, label = "watchScalePresetBg")
                            val chipBorder by animateColorAsState(if (selected) c.accent else c.line, colorSpec, label = "watchScalePresetBorder")
                            val chipText by animateColorAsState(if (selected) c.accent else c.text, colorSpec, label = "watchScalePresetText")
                            Surface(
                                onClick = { setScale(preset) },
                                shape = CircleShape,
                                color = chipBg,
                                border = BorderStroke(1.dp, chipBorder),
                                modifier = Modifier.tactileSpringPress(pressedScale = 0.93f),
                            ) {
                                Text(
                                    text = label,
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                                    color = chipText,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = tr("Preview: Clear watch reading.", "预览：手表聊天清晰易读 123"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.text,
                        maxLines = 2,
                    )
                }
            }
        }

        item(key = "font-weight-header", contentType = "section") {
            WatchSectionTitle(tr("Font weight", "字体粗细"))
        }
        item(key = "font-weight-card", contentType = "card") {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = c.s1,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val canDecWeight = weightOffset > MIN_FONT_WEIGHT_OFFSET
                        val canIncWeight = weightOffset < MAX_FONT_WEIGHT_OFFSET
                        Surface(
                            onClick = { setWeightOffset(weightOffset - FONT_WEIGHT_OFFSET_STEP) },
                            enabled = canDecWeight,
                            shape = CircleShape,
                            color = c.s2,
                            modifier = Modifier.size(34.dp).tactileSpringPress(enabled = canDecWeight, pressedScale = 0.90f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("−", style = TrefoilType.rowTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = c.text)
                            }
                        }
                        RollingNumberText(
                            value = displayWeight,
                            style = TrefoilType.mono.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                            color = c.accent,
                        )
                        Surface(
                            onClick = { setWeightOffset(weightOffset + FONT_WEIGHT_OFFSET_STEP) },
                            enabled = canIncWeight,
                            shape = CircleShape,
                            color = c.s2,
                            modifier = Modifier.size(34.dp).tactileSpringPress(enabled = canIncWeight, pressedScale = 0.90f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("+", style = TrefoilType.rowTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = c.text)
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        listOf(
                            -100 to tr("300", "偏细"),
                            0 to tr("400", "标准"),
                            100 to tr("500", "偏粗"),
                            200 to tr("600", "加粗"),
                        ).forEach { (preset, label) ->
                            val selected = weightOffset == preset
                            val chipBg by animateColorAsState(if (selected) c.accent.copy(alpha = 0.22f) else c.s2, colorSpec, label = "watchWeightPresetBg")
                            val chipBorder by animateColorAsState(if (selected) c.accent else c.line, colorSpec, label = "watchWeightPresetBorder")
                            val chipText by animateColorAsState(if (selected) c.accent else c.text, colorSpec, label = "watchWeightPresetText")
                            Surface(
                                onClick = { setWeightOffset(preset) },
                                shape = CircleShape,
                                color = chipBg,
                                border = BorderStroke(1.dp, chipBorder),
                                modifier = Modifier.tactileSpringPress(pressedScale = 0.93f),
                            ) {
                                Text(
                                    text = label,
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                                    color = chipText,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "code-size-header", contentType = "section") {
            WatchSectionTitle(tr("Code size", "代码字号"))
        }
        item(key = "code-size-card", contentType = "card") {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = c.s1,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val canDecCode = appearance.codeFontSizeSp > MIN_CODE_FONT_SIZE_SP
                        val canIncCode = appearance.codeFontSizeSp < MAX_CODE_FONT_SIZE_SP
                        Surface(
                            onClick = { setCodeSp(appearance.codeFontSizeSp - 1) },
                            enabled = canDecCode,
                            shape = CircleShape,
                            color = c.s2,
                            modifier = Modifier.size(34.dp).tactileSpringPress(enabled = canDecCode, pressedScale = 0.90f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("−", style = TrefoilType.rowTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = c.text)
                            }
                        }
                        RollingNumberText(
                            value = appearance.codeFontSizeSp,
                            suffix = "sp",
                            style = TrefoilType.mono.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            color = c.accent,
                        )
                        Surface(
                            onClick = { setCodeSp(appearance.codeFontSizeSp + 1) },
                            enabled = canIncCode,
                            shape = CircleShape,
                            color = c.s2,
                            modifier = Modifier.size(34.dp).tactileSpringPress(enabled = canIncCode, pressedScale = 0.90f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("+", style = TrefoilType.rowTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = c.text)
                            }
                        }
                    }
                    Text(
                        text = "val ok = true // ${appearance.codeFontSizeSp}sp",
                        style = TrefoilType.mono.copy(fontSize = appearance.codeFontSizeSp.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        item(key = "ui-font-header", contentType = "section") {
            WatchSectionTitle(tr("UI font", "界面字体"))
        }
        items(availableUiFonts, key = { "uifont:${it.wire}" }, contentType = { "font-option" }) { font ->
            val selected = appearance.uiFont == font
            WatchActionPill(
                label = watchUiFontLabel(font),
                subtitle = if (selected) tr("Active", "当前使用") else null,
                icon = if (selected) TfIcons.Check else TfIcons.Edit,
                containerColor = if (selected) c.accent.copy(alpha = 0.2f) else c.s2,
                contentColor = if (selected) c.accent else c.text,
                borderColor = if (selected) c.accent else null,
                onClick = { onUpdateAppearance(appearance.copy(uiFont = font)) },
            )
        }

        item(key = "code-font-header", contentType = "section") {
            WatchSectionTitle(tr("Code font", "代码字体"))
        }
        items(AppCodeFont.entries, key = { "codefont:${it.wire}" }, contentType = { "font-option" }) { font ->
            val selected = appearance.codeFont == font
            WatchActionPill(
                label = watchCodeFontLabel(font),
                subtitle = if (selected) tr("Active", "当前使用") else null,
                icon = if (selected) TfIcons.Check else TfIcons.Terminal,
                containerColor = if (selected) c.accent.copy(alpha = 0.2f) else c.s2,
                contentColor = if (selected) c.accent else c.text,
                borderColor = if (selected) c.accent else null,
                onClick = { onUpdateAppearance(appearance.copy(codeFont = font)) },
            )
        }
    }
}
