package com.tajchert.trefoil.ui.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.material3.LocalContentColor
import com.tajchert.trefoil.ui.EmphasizedDecelerate
import com.tajchert.trefoil.ui.TfMotion
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ContextWindowUsage
import com.tajchert.trefoil.core.model.DiscoveredLocalServer
import com.tajchert.trefoil.core.model.HandoffState
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.PrState
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.ThreadHandoff
import com.tajchert.trefoil.core.model.ThreadPullRequest
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.selectedHandoff
import com.tajchert.trefoil.core.session.formatContextWindowTokens
import com.tajchert.trefoil.ui.ContextWindowDetailDialog
import com.tajchert.trefoil.ui.ContextWindowTone
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.ProjectTile
import com.tajchert.trefoil.ui.ProviderAccountMark
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfDropdownMenu
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.zoomedWindowSizeDp
import com.tajchert.trefoil.ui.contextWindowCompactAvailable
import com.tajchert.trefoil.ui.contextWindowTone
import com.tajchert.trefoil.ui.formatSubagentDisplayTitle
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.recedingPage
import com.tajchert.trefoil.ui.rememberAnimationsOff
import com.tajchert.trefoil.ui.rememberThreadWorkClock
import com.tajchert.trefoil.ui.subagentShortModelLine
import com.tajchert.trefoil.ui.threadIndicator
import com.tajchert.trefoil.ui.threadProviderDriver
import com.tajchert.trefoil.ui.threadShortModelLine
import com.tajchert.trefoil.ui.tr
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay

/** Width of the desktop/wide-screen right-hand thread context sidebar, matching official T3 Code desktop proportions. */
internal val ThreadContextSidebarWidth = 284.dp

/** Minimum window width (dp) at which the right-hand thread context sidebar sits beside the list and conversation as a third pane. */
internal const val ThreadContextSidebarMinWindowWidth = 1060f

/** Pure visibility predicate for the persistent right-hand context sidebar (also covered by unit tests). */
internal fun shouldShowThreadContextSidebar(
    windowWidthDp: Float,
    twoPane: Boolean,
    compactHeight: Boolean,
    splitFold: Boolean,
    connected: Boolean,
    hasConversation: Boolean,
    heavySidePanelDocked: Boolean,
    userEnabled: Boolean,
): Boolean =
    userEnabled &&
        twoPane &&
        !compactHeight &&
        !splitFold &&
        connected &&
        hasConversation &&
        !heavySidePanelDocked &&
        windowWidthDp >= ThreadContextSidebarMinWindowWidth

/** Pure label formatter for the compact context-window usage readout (`313k / 1m`). */
internal fun formatContextSidebarRatio(usage: ContextWindowUsage?): String {
    if (usage == null) return "—"
    val used = formatContextWindowTokens(usage.usedTokens)
    val max = usage.maxTokens?.takeIf { it > 0L }?.let(::formatContextWindowTokens)
    return if (max != null) "$used / $max" else used
}

/** Pure fraction (0f..1f) for the compact context progress bar. */
internal fun contextSidebarFraction(usage: ContextWindowUsage?): Float {
    if (usage == null) return 0f
    usage.usedPercentage?.let { return (it / 100f).coerceIn(0f, 1f) }
    val max = usage.maxTokens?.takeIf { it > 0L } ?: return 0f
    return (usage.usedTokens.toFloat() / max.toFloat()).coerceIn(0f, 1f)
}

private val ContextSidebarCardIcon: ImageVector by lazy {
    ImageVector.Builder("contextSidebarCard", 24.dp, 24.dp, 24f, 24f).apply {
        val nodes = PathParser().parsePathString(
            "M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM8 9h8M8 12.5h8M8 16h5",
        ).toNodes()
        addPath(
            pathData = nodes,
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.75f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }.build()
}

/**
 * Header toggle matching official T3 Code desktop's top-right overview card toggle button.
 * Sits beside [SidePanelToggle] without stealing its semantics or focus target.
 */
@Composable
internal fun ThreadContextSidebarToggle(
    open: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val targetTile = if (open) c.accentSoft else Color.Transparent
    val tileColorState = if (animationsOff) {
        null
    } else {
        animateColorAsState(
            targetValue = targetTile,
            animationSpec = tween(160, easing = EmphasizedDecelerate),
            label = "contextSidebarToggleTile",
        )
    }
    val defaultTint = LocalContentColor.current
    val targetTint = if (open) c.accent else defaultTint
    val iconTint = if (animationsOff) {
        if (open) c.accent else Color.Unspecified
    } else {
        animateColorAsState(
            targetValue = targetTint,
            animationSpec = tween(160, easing = EmphasizedDecelerate),
            label = "contextSidebarToggleTint",
        ).value
    }
    val active = Modifier.drawBehind {
        val tc = tileColorState?.value ?: targetTile
        if (tc.alpha > 0.005f) {
            val side = 36.dp.toPx()
            drawRoundRect(
                tc,
                Offset((size.width - side) / 2f, (size.height - side) / 2f),
                Size(side, side),
                CornerRadius(10.dp.toPx()),
            )
        }
    }
    val label = if (open) {
        tr("Hide thread overview", "隐藏对话信息侧栏")
    } else {
        tr("Show thread overview", "显示对话信息侧栏")
    }
    TfIconButton(
        icon = ContextSidebarCardIcon,
        label = label,
        onClick = onClick,
        modifier = active.testTag("thread-context-sidebar-toggle"),
        iconSize = 19.dp,
        tint = iconTint,
        tooltip = label,
    )
}

@Immutable
internal data class ThreadContextSidebarActions(
    val onOpenChanges: (() -> Unit)? = null,
    val onOpenFiles: (() -> Unit)? = null,
    val onOpenPullRequest: (() -> Unit)? = null,
    val onOpenServers: (() -> Unit)? = null,
    val onOpenAgents: (() -> Unit)? = null,
    val onOpenThread: (String) -> Unit = {},
    val onOpenHandoffThere: ((environmentId: String, threadId: String) -> Unit)? = null,
    val onContinueElsewhere: (() -> Unit)? = null,
    val onManagePeerLinks: (() -> Unit)? = null,
    val onChangeProject: (() -> Unit)? = null,
    val onCompactContext: (() -> Unit)? = null,
    val onClose: () -> Unit = {},
)

@Immutable
private data class ThreadContextSidebarSlice(
    val environmentName: String?,
    val environmentIsSsh: Boolean,
    val connection: ConnectionStatus,
    val providers: List<ProviderInstance>,
    val childThreads: List<ThreadSummary>,
    val subagents: List<Subagent>,
    val threadPullRequests: List<ThreadPullRequest>,
    val checkpointCount: Int,
    val handoff: ThreadHandoff?,
    val contextWindow: ContextWindowUsage?,
    val canCompactContext: Boolean,
    val models: List<ModelOption> = emptyList(),
)

/**
 * Floating top-end popover variant of [ThreadContextSidebar] used when the window is too narrow
 * (< 1060dp) or a heavy right-hand [SidePanel] is already docked, so clicking the thread overview
 * toggle always reveals thread metadata, relations, and context meter cleanly.
 */
@Composable
internal fun ThreadContextSidebarPopover(
    state: ClientState,
    thread: ThreadSummary?,
    project: Project?,
    backParent: ThreadSummary?,
    threadServers: List<DiscoveredLocalServer>,
    actions: ThreadContextSidebarActions,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    val isDesktop = LocalDesktopWindowChrome.current != null
    val windowSize = zoomedWindowSizeDp()
    val density = LocalDensity.current
    val popoverWidth = minOf(ThreadContextSidebarWidth + 12.dp, (windowSize.width - 24.dp).coerceAtLeast(240.dp))
    val popoverMaxHeight = (windowSize.height - 96.dp).coerceAtLeast(240.dp)
    val offsetPx = remember(density) {
        with(density) { IntOffset((-12).dp.roundToPx(), 52.dp.roundToPx()) }
    }
    Popup(
        alignment = Alignment.TopEnd,
        offset = offsetPx,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (c.hasBackdrop) c.sheet.copy(alpha = 0.94f) else c.sheet,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
            shadowElevation = if (isDesktop) 0.dp else 10.dp,
            modifier = Modifier
                .width(popoverWidth)
                .heightIn(max = popoverMaxHeight)
                .testTag("thread-context-sidebar-popover"),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        tr("Thread overview", "对话概览"),
                        style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                        color = c.text,
                        modifier = Modifier.weight(1f),
                    )
                    TfIconButton(
                        icon = TfIcons.Close,
                        label = tr("Close", "关闭"),
                        onClick = onDismiss,
                        modifier = Modifier.size(34.dp),
                        iconSize = 16.dp,
                        tint = c.muted,
                    )
                }
                HorizontalDivider(thickness = 0.75.dp, color = c.line.copy(alpha = 0.7f))
                ThreadContextSidebar(
                    state = state,
                    thread = thread,
                    project = project,
                    backParent = backParent,
                    threadServers = threadServers,
                    actions = actions.copy(
                        onOpenChanges = actions.onOpenChanges?.let { cb -> { onDismiss(); cb() } },
                        onOpenFiles = actions.onOpenFiles?.let { cb -> { onDismiss(); cb() } },
                        onOpenPullRequest = actions.onOpenPullRequest?.let { cb -> { onDismiss(); cb() } },
                        onOpenServers = actions.onOpenServers?.let { cb -> { onDismiss(); cb() } },
                        onOpenAgents = actions.onOpenAgents?.let { cb -> { onDismiss(); cb() } },
                        onOpenThread = { id -> onDismiss(); actions.onOpenThread(id) },
                        onOpenHandoffThere = actions.onOpenHandoffThere?.let { cb -> { e, t -> onDismiss(); cb(e, t) } },
                        onContinueElsewhere = actions.onContinueElsewhere?.let { cb -> { onDismiss(); cb() } },
                        onManagePeerLinks = actions.onManagePeerLinks?.let { cb -> { onDismiss(); cb() } },
                        onChangeProject = actions.onChangeProject?.let { cb -> { onDismiss(); cb() } },
                        onClose = onDismiss,
                    ),
                    embeddedInPopover = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * Official T3 Code desktop-inspired right-hand thread overview rail for desktop & wide/long screens:
 * 1. Environment & workspace path + quick actions / live dev servers
 * 2. Linked PRs + Git branch & checkpoints (Diff shortcut)
 * 3. Thread relationships (parent, current, subagents, side chats, handoff)
 * 4. Compact context-window progress bar (`313k / 1m`), clickable for full details & compaction.
 */
@Composable
internal fun ThreadContextSidebar(
    state: ClientState,
    thread: ThreadSummary?,
    project: Project?,
    backParent: ThreadSummary?,
    threadServers: List<DiscoveredLocalServer>,
    actions: ThreadContextSidebarActions,
    modifier: Modifier = Modifier,
    embeddedInPopover: Boolean = false,
) {
    val currentId = thread?.id
    val childThreads = remember(state.threads, currentId) {
        if (currentId == null) emptyList()
        else state.threads.filter {
            it.deletedAt == null &&
                !it.workflowStep &&
                it.parentThreadId == currentId &&
                (it.sideChat || it.relationshipToParent == "subagent")
        }
    }
    val subagents = remember(state.subagents, currentId) {
        if (currentId == null) emptyList()
        else state.subagents.filter { it.threadId == currentId || it.threadId.isBlank() }
    }
    val hasMessages = state.messages.isNotEmpty()
    val canCompact = remember(
        actions.onCompactContext != null,
        state.connection,
        state.canWrite,
        state.busy,
        state.activeRunId,
        hasMessages,
    ) {
        actions.onCompactContext != null && contextWindowCompactAvailable(
            state = state,
            draft = null,
            waiting = false,
            compacting = false,
        )
    }
    val envName = state.environment?.name
    val envIsSsh = state.environment?.ssh != null
    val checkpointCount = state.checkpoints.size
    val handoff = state.selectedHandoff
    val slice = remember(
        envName,
        envIsSsh,
        state.connection,
        state.providers,
        childThreads,
        subagents,
        state.threadPullRequests,
        checkpointCount,
        handoff,
        state.contextWindow,
        canCompact,
        state.models,
    ) {
        ThreadContextSidebarSlice(
            environmentName = envName,
            environmentIsSsh = envIsSsh,
            connection = state.connection,
            providers = state.providers,
            childThreads = childThreads,
            subagents = subagents,
            threadPullRequests = state.threadPullRequests,
            checkpointCount = checkpointCount,
            handoff = handoff,
            contextWindow = state.contextWindow,
            canCompactContext = canCompact,
            models = state.models,
        )
    }
    ThreadContextSidebarContent(
        slice = slice,
        thread = thread,
        project = project,
        backParent = backParent,
        threadServers = threadServers,
        actions = actions,
        modifier = modifier,
        embeddedInPopover = embeddedInPopover,
    )
}

@Composable
private fun ThreadContextSidebarContent(
    slice: ThreadContextSidebarSlice,
    thread: ThreadSummary?,
    project: Project?,
    backParent: ThreadSummary?,
    threadServers: List<DiscoveredLocalServer>,
    actions: ThreadContextSidebarActions,
    modifier: Modifier = Modifier,
    embeddedInPopover: Boolean = false,
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    var copiedPath by remember(thread?.id, project?.path) { mutableStateOf(false) }
    var showAllPrs by remember(thread?.id) { mutableStateOf(false) }
    var showFinishedRelations by remember(thread?.id) { mutableStateOf(false) }
    var finishedVisibleCount by remember(thread?.id) { mutableStateOf(SIDEBAR_FINISHED_INITIAL_COUNT) }
    var showRelationsMenu by remember(thread?.id) { mutableStateOf(false) }
    var showContextDialog by remember(thread?.id) { mutableStateOf(false) }
    val animationsOff = rememberAnimationsOff()

    if (copiedPath) {
        LaunchedEffect(Unit) {
            delay(1600)
            copiedPath = false
        }
    }

    val workspacePath = remember(thread?.worktreePath, project?.path) {
        thread?.worktreePath?.takeIf { it.isNotBlank() }
            ?: project?.path?.takeIf { it.isNotBlank() }
    }
    val childThreads = slice.childThreads
    val subagents = slice.subagents
    val providersById = remember(slice.providers) {
        slice.providers.associateBy { it.instanceId }
    }
    val defaultSubagentTitle = tr("Subagent", "子代理")
    val defaultSideChatTitle = tr("Side chat", "旁支对话")
    val relationRows = remember(subagents, childThreads, providersById, slice.providers, slice.models, defaultSubagentTitle, defaultSideChatTitle) {
        buildList {
            val childById = childThreads.associateBy { it.id }
            val coveredChildIds = HashSet<String>()
            for (agent in subagents) {
                val linkedChild = agent.childThreadId?.let { id ->
                    coveredChildIds += id
                    childById[id]
                }
                val rawLabel = agent.title?.takeIf { it.isNotBlank() }
                    ?: agent.remoteChild?.title?.takeIf { it.isNotBlank() }
                    ?: linkedChild?.title?.takeIf { it.isNotBlank() }
                    ?: agent.prompt.lineSequence().firstOrNull()?.trim()?.take(48)?.takeIf { it.isNotBlank() }
                    ?: agent.driver.ifBlank { defaultSubagentTitle }
                val label = formatSubagentDisplayTitle(rawLabel)
                val status = sidebarRelationStatusFromSubagent(agent, linkedChild)
                val providerId = agent.providerInstanceId
                    ?: agent.selectionInstanceId
                    ?: linkedChild?.providerInstanceId
                    ?: linkedChild?.modelInstanceId
                val driver = agent.driver.takeIf { it.isNotBlank() }
                    ?: providerId?.let(providersById::get)?.driver
                    ?: linkedChild?.let { threadProviderDriver(it, slice.providers) }
                val modelLine = subagentShortModelLine(agent, slice.models)
                    ?: linkedChild?.let { threadShortModelLine(it, slice.models) }
                val startedMs = parseSidebarIsoMillis(agent.startedAt)
                    ?: parseSidebarIsoMillis(linkedChild?.activityRunStartedAt)
                    ?: parseSidebarIsoMillis(linkedChild?.latestRunStartedAt)
                    ?: parseSidebarIsoMillis(linkedChild?.createdAt)
                val completedMs = if (status == SidebarRelationStatus.Working || status == SidebarRelationStatus.NeedsYou) {
                    null
                } else {
                    parseSidebarIsoMillis(agent.completedAt)
                        ?: parseSidebarIsoMillis(linkedChild?.latestRunCompletedAt)
                        ?: parseSidebarIsoMillis(agent.updatedAt)
                        ?: parseSidebarIsoMillis(linkedChild?.updatedAt)
                }
                val sortMs = completedMs
                    ?: parseSidebarIsoMillis(agent.updatedAt)
                    ?: parseSidebarIsoMillis(linkedChild?.updatedAt)
                    ?: startedMs
                    ?: 0L
                add(
                    SidebarRelationEntry(
                        key = "sub:${agent.id}",
                        title = label,
                        status = status,
                        isSideChat = false,
                        threadId = agent.childThreadId,
                        remoteMachine = agent.remoteChild?.label,
                        driver = driver,
                        providerInstanceId = providerId,
                        startedAtMs = startedMs,
                        completedAtMs = completedMs,
                        sortOrderMs = sortMs,
                        modelLine = modelLine,
                    ),
                )
            }
            for (child in childThreads) {
                if (child.id in coveredChildIds) continue
                val status = sidebarRelationStatusFromThread(child, ConnectionStatus.Connected)
                val providerId = child.providerInstanceId ?: child.modelInstanceId
                val driver = threadProviderDriver(child, slice.providers)
                val modelLine = threadShortModelLine(child, slice.models)
                val startedMs = parseSidebarIsoMillis(child.activityRunStartedAt)
                    ?: parseSidebarIsoMillis(child.latestRunStartedAt)
                    ?: parseSidebarIsoMillis(child.createdAt)
                val completedMs = if (status == SidebarRelationStatus.Working || status == SidebarRelationStatus.NeedsYou) {
                    null
                } else {
                    parseSidebarIsoMillis(child.latestRunCompletedAt)
                        ?: parseSidebarIsoMillis(child.updatedAt)
                }
                val sortMs = completedMs
                    ?: parseSidebarIsoMillis(child.updatedAt)
                    ?: startedMs
                    ?: 0L
                val rawTitle = child.title.ifBlank { if (child.sideChat) defaultSideChatTitle else defaultSubagentTitle }
                add(
                    SidebarRelationEntry(
                        key = "child:${child.id}",
                        title = if (child.sideChat) rawTitle else formatSubagentDisplayTitle(rawTitle),
                        status = status,
                        isSideChat = child.sideChat,
                        threadId = child.id,
                        remoteMachine = null,
                        driver = driver,
                        providerInstanceId = providerId,
                        startedAtMs = startedMs,
                        completedAtMs = completedMs,
                        sortOrderMs = sortMs,
                        modelLine = modelLine,
                    ),
                )
            }
        }
    }
    val handoff: ThreadHandoff? = slice.handoff
    val cardBg = if (embeddedInPopover) Color.Transparent else if (c.hasBackdrop) c.s1.copy(alpha = 0.84f) else c.s1

    val compactVertical = LocalCompactHeight.current
    val sectionVerticalPad = if (compactVertical) 8.dp else 12.dp
    val sectionSpacing = if (compactVertical) 5.dp else 7.dp
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val narrowCardThresholdPx = remember(density) { with(density) { 236.dp.roundToPx() } }
    var isNarrowCard by remember { mutableStateOf(false) }
    val scrollState = remember(thread?.id) { ScrollState(0) }

    Column(
        modifier = modifier
            .then(if (embeddedInPopover) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
            .background(Color.Transparent)
            .onSizeChanged { size ->
                val narrow = size.width in 1 until narrowCardThresholdPx
                if (narrow != isNarrowCard) isNarrowCard = narrow
            }
            .verticalScroll(scrollState)
            .padding(
                start = if (embeddedInPopover) 0.dp else 4.dp,
                end = if (embeddedInPopover) 0.dp else 14.dp,
                top = if (embeddedInPopover) 0.dp else if (compactVertical) 8.dp else 12.dp,
                bottom = if (embeddedInPopover) 4.dp else if (compactVertical) 8.dp else 12.dp,
            )
            .testTag("thread-context-sidebar"),
        verticalArrangement = Arrangement.spacedBy(if (compactVertical) 6.dp else 10.dp),
    ) {
        Surface(
            shape = if (embeddedInPopover) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp),
            color = cardBg,
            border = if (embeddedInPopover) null else BorderStroke(1.dp, c.line.copy(alpha = 0.78f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxWidth()) {
                // Section 1: Environment & Workspace
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = sectionVerticalPad),
                    verticalArrangement = Arrangement.spacedBy(if (compactVertical) 5.dp else 8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            if (slice.environmentIsSsh) TfIcons.Terminal else TfIcons.Desktop,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = c.muted,
                        )
                        Text(
                            slice.environmentName ?: tr("Machine", "设备"),
                            style = TrefoilType.rowTitle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (workspacePath != null) {
                            TfIconButton(
                                icon = if (copiedPath) TfIcons.Check else TfIcons.Folder,
                                label = tr("Copy workspace path", "复制工作区路径"),
                                tooltip = if (copiedPath) tr("Copied path", "已复制路径") else tr("Copy workspace path", "复制工作区路径"),
                                onClick = {
                                    clipboard.setText(AnnotatedString(workspacePath))
                                    copiedPath = true
                                },
                                modifier = Modifier.size(36.dp),
                                iconSize = 15.dp,
                                tint = if (copiedPath) c.green else c.muted,
                            )
                        }
                    }

                    if (project != null || workspacePath != null) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .then(
                                    if (workspacePath != null) {
                                        Modifier
                                            .handPointer()
                                            .clickable(role = Role.Button) {
                                                clipboard.setText(AnnotatedString(workspacePath))
                                                copiedPath = true
                                            }
                                    } else Modifier,
                                )
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (project != null) {
                                ProjectTile(project.title, size = 18.dp, key = project.id, capFontScale = true)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    project?.title ?: tr("Workspace", "工作区"),
                                    style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                                    color = c.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (workspacePath != null) {
                                    Text(
                                        if (copiedPath) tr("Path copied", "路径已复制") else workspacePath,
                                        style = TrefoilType.mono.copy(fontSize = 11.sp),
                                        color = if (copiedPath) c.green else c.muted.copy(alpha = 0.82f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    if (actions.onOpenFiles != null) {
                        SidebarQuietActionRow(
                            icon = TfIcons.Folder,
                            label = tr("Browse workspace files", "浏览工作区文件"),
                            onClick = actions.onOpenFiles,
                        )
                    }

                    if (actions.onChangeProject != null) {
                        SidebarQuietActionRow(
                            icon = TfIcons.Plus,
                            label = tr("Change project or workspace", "切换项目 / 工作区"),
                            onClick = actions.onChangeProject,
                        )
                    }

                    if (threadServers.isNotEmpty() && actions.onOpenServers != null) {
                        val portSummary = if (threadServers.size == 1) {
                            ":${threadServers.first().port}"
                        } else {
                            tr("${threadServers.size} dev servers", "${threadServers.size} 个本地服务")
                        }
                        SidebarQuietActionRow(
                            icon = TfIcons.Globe,
                            label = portSummary,
                            trailingDot = c.green,
                            onClick = actions.onOpenServers,
                        )
                    }
                }

                SidebarSectionDivider()

                // Section 2: Pull requests, Git branch & checkpoints
                val prs = slice.threadPullRequests
                val branch = thread?.branch?.takeIf { it.isNotBlank() }
                val checkpointCount = slice.checkpointCount
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = sectionVerticalPad),
                    verticalArrangement = Arrangement.spacedBy(sectionSpacing),
                ) {
                    if (prs.isNotEmpty()) {
                        val visiblePrs = if (showAllPrs) prs else prs.take(1)
                        visiblePrs.forEach { pr ->
                            SidebarPullRequestRow(
                                pr = pr,
                                onClick = actions.onOpenPullRequest,
                            )
                        }
                        if (prs.size > 1) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .handPointer()
                                    .clickable(role = Role.Button) { showAllPrs = !showAllPrs }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    if (showAllPrs) TfIcons.ChevronUp else TfIcons.ChevronDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = c.muted,
                                )
                                Text(
                                    if (showAllPrs) {
                                        tr("Show fewer", "收起")
                                    } else {
                                        tr("Show ${prs.size - 1} more", "再显示 ${prs.size - 1} 个")
                                    },
                                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                                    color = c.muted,
                                )
                            }
                        }
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .then(
                                if (checkpointCount > 0 && actions.onOpenChanges != null) {
                                    Modifier.handPointer().clickable(role = Role.Button, onClick = actions.onOpenChanges)
                                } else Modifier,
                            )
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(TfIcons.Branch, null, Modifier.size(14.dp), tint = c.muted)
                        Text(
                            branch ?: tr("No Git branch detected", "未检测到 Git 分支"),
                            style = if (branch != null) {
                                TrefoilType.mono.copy(fontSize = 12.sp)
                            } else {
                                TrefoilType.meta.copy(fontSize = 12.sp)
                            },
                            color = if (branch != null) c.text else c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (checkpointCount > 0 && actions.onOpenChanges != null) {
                        SidebarQuietActionRow(
                            icon = TfIcons.Changes,
                            label = tr("View changes ($checkpointCount)", "查看变更 ($checkpointCount)"),
                            accentTint = true,
                            onClick = actions.onOpenChanges,
                        )
                    }
                }

                SidebarSectionDivider()

                // Section 3: Thread relationships (parent, current, subagents, side chats, handoff)
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = sectionVerticalPad),
                    verticalArrangement = Arrangement.spacedBy(sectionSpacing),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            tr("Thread relationships", "会话关系"),
                            style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            color = c.muted,
                        )
                        Box {
                            TfIconButton(
                                icon = TfIcons.More,
                                label = tr("More thread actions", "更多会话操作"),
                                onClick = { showRelationsMenu = true },
                                modifier = Modifier.size(34.dp),
                                iconSize = 15.dp,
                                tint = c.muted,
                            )
                            TfDropdownMenu(
                                expanded = showRelationsMenu,
                                onDismissRequest = { showRelationsMenu = false },
                            ) {
                                if (actions.onContinueElsewhere != null) {
                                    DropdownMenuItem(
                                        text = { Text(tr("Continue on another machine…", "在其他设备上继续…")) },
                                        leadingIcon = { Icon(TfIcons.Server, null, Modifier.size(18.dp)) },
                                        onClick = {
                                            showRelationsMenu = false
                                            actions.onContinueElsewhere.invoke()
                                        },
                                    )
                                }
                                if (actions.onManagePeerLinks != null) {
                                    DropdownMenuItem(
                                        text = { Text(tr("Linked machines settings", "管理设备互联")) },
                                        leadingIcon = { Icon(TfIcons.Link, null, Modifier.size(18.dp)) },
                                        onClick = {
                                            showRelationsMenu = false
                                            actions.onManagePeerLinks.invoke()
                                        },
                                    )
                                }
                                if (actions.onOpenAgents != null) {
                                    DropdownMenuItem(
                                        text = { Text(tr("Open agents roster", "打开代理列表")) },
                                        leadingIcon = { Icon(TfIcons.Agents, null, Modifier.size(18.dp)) },
                                        onClick = {
                                            showRelationsMenu = false
                                            actions.onOpenAgents.invoke()
                                        },
                                    )
                                }
                                if (thread != null) {
                                    DropdownMenuItem(
                                        text = { Text(tr("Copy thread ID", "复制对话 ID")) },
                                        leadingIcon = { Icon(TfIcons.File, null, Modifier.size(18.dp)) },
                                        onClick = {
                                            showRelationsMenu = false
                                            clipboard.setText(AnnotatedString(thread.id))
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (backParent != null) {
                        SidebarRelationRow(
                            icon = TfIcons.FolderUp,
                            title = backParent.title.ifBlank { tr("Parent thread", "父对话") },
                            status = SidebarRelationStatus.None,
                            statusLabel = tr("Parent", "父对话"),
                            highlight = false,
                            onClick = { actions.onOpenThread(backParent.id) },
                        )
                    }

                    if (thread != null) {
                        val currentStatus = remember(thread, slice.connection) {
                            sidebarRelationStatusFromThread(thread, slice.connection)
                        }
                        val currentStatusText = when (currentStatus) {
                            SidebarRelationStatus.Working -> tr("Working", "进行中")
                            SidebarRelationStatus.NeedsYou -> tr("Needs you", "待处理")
                            SidebarRelationStatus.Error -> tr("Error", "异常")
                            SidebarRelationStatus.Done -> tr("Done", "完成")
                            SidebarRelationStatus.None -> ""
                        }
                        SidebarRelationRow(
                            icon = TfIcons.Steer,
                            title = thread.title.ifBlank { tr("Current thread", "当前对话") },
                            status = currentStatus,
                            statusLabel = currentStatusText,
                            highlight = true,
                            onClick = null,
                        )
                    }

                    val partitionedRelations = remember(relationRows) {
                        partitionSidebarRelations(relationRows)
                    }
                    @Composable
                    fun RenderRelation(rel: SidebarRelationEntry) {
                        val fallbackStatusLabel = when {
                            rel.remoteMachine != null -> rel.remoteMachine
                            rel.status == SidebarRelationStatus.Working -> tr("Working", "进行中")
                            rel.status == SidebarRelationStatus.NeedsYou -> tr("Needs you", "待处理")
                            rel.status == SidebarRelationStatus.Error -> tr("Failed", "失败")
                            else -> tr("Done", "完成")
                        }
                        val provider = rel.providerInstanceId?.let(providersById::get)
                        SidebarRelationRow(
                            icon = if (rel.isSideChat) TfIcons.Fork else TfIcons.Agents,
                            title = rel.title,
                            status = rel.status,
                            statusLabel = fallbackStatusLabel,
                            highlight = false,
                            indented = true,
                            driver = rel.driver,
                            provider = provider,
                            providersCatalog = slice.providers,
                            badgeBorderColor = cardBg,
                            startedAtMs = rel.startedAtMs,
                            completedAtMs = rel.completedAtMs,
                            subtitle = rel.modelLine,
                            onClick = rel.threadId?.let { targetId -> { actions.onOpenThread(targetId) } },
                        )
                    }

                    partitionedRelations.active.forEach { rel ->
                        RenderRelation(rel)
                    }

                    if (partitionedRelations.finished.isNotEmpty()) {
                        val finishedCount = partitionedRelations.finished.size
                        val failedCount = remember(partitionedRelations.finished) {
                            partitionedRelations.finished.count { it.status == SidebarRelationStatus.Error }
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .handPointer()
                                .clickable(role = Role.Button) { showFinishedRelations = !showFinishedRelations }
                                .padding(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 4.dp)
                                .testTag("sidebar-finished-relations-toggle"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                TfIcons.Agents,
                                null,
                                Modifier.size(14.dp),
                                tint = c.muted,
                            )
                            Text(
                                tr("Previous agents", "之前的智能体"),
                                style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (failedCount > 0) {
                                Text(
                                    tr("$failedCount failed", "$failedCount 个失败"),
                                    style = TrefoilType.meta.copy(fontSize = 11.sp),
                                    color = c.red,
                                    maxLines = 1,
                                )
                            }
                            if (!showFinishedRelations) {
                                Text(
                                    finishedCount.toString(),
                                    style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontFeatureSettings = "tnum"),
                                    color = c.muted,
                                    maxLines = 1,
                                )
                            }
                            Icon(
                                if (showFinishedRelations) TfIcons.ChevronDown else TfIcons.ChevronRight,
                                null,
                                Modifier.size(13.dp),
                                tint = c.muted,
                            )
                        }
                        AnimatedVisibility(
                            visible = showFinishedRelations,
                            enter = if (animationsOff) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.expandVertically(tween(180, easing = EmphasizedDecelerate)) + androidx.compose.animation.fadeIn(tween(140)),
                            exit = if (animationsOff) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.shrinkVertically(tween(150)) + androidx.compose.animation.fadeOut(tween(100)),
                        ) {
                            val visibleFinished = partitionedRelations.finished.take(finishedVisibleCount)
                            val hiddenFinished = (finishedCount - visibleFinished.size).coerceAtLeast(0)
                            Column(
                                Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                visibleFinished.forEach { rel ->
                                    RenderRelation(rel)
                                }
                                if (hiddenFinished > 0) {
                                    val nextStep = minOf(hiddenFinished, SIDEBAR_FINISHED_PAGE_COUNT)
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .handPointer()
                                            .clickable(role = Role.Button) {
                                                finishedVisibleCount += SIDEBAR_FINISHED_PAGE_COUNT
                                            }
                                            .padding(start = 14.dp, top = 2.dp, bottom = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(TfIcons.Plus, null, Modifier.size(12.dp), tint = c.muted)
                                        Text(
                                            tr("Show $nextStep more", "再显示 $nextStep 个"),
                                            style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                                            color = c.muted,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (handoff != null) {
                        val handoffText = when (handoff.state) {
                            HandoffState.Pending -> tr("Moving to ${handoff.label}…", "即将迁往 ${handoff.label}")
                            HandoffState.Departing -> tr("Moving to ${handoff.label}…", "正在迁往 ${handoff.label}…")
                            HandoffState.Departed -> tr("Moved to ${handoff.label}", "已迁至 ${handoff.label}")
                            HandoffState.Failed -> tr("Move to ${handoff.label} failed", "迁往 ${handoff.label} 失败")
                        }
                        val openTarget = handoff.threadId?.takeIf { handoff.state == HandoffState.Departed }
                        SidebarQuietActionRow(
                            icon = TfIcons.Link,
                            label = handoffText,
                            accentTint = handoff.state == HandoffState.Departed,
                            onClick = if (openTarget != null && actions.onOpenHandoffThere != null) {
                                { actions.onOpenHandoffThere.invoke(handoff.environmentId, openTarget) }
                            } else null,
                        )
                    }
                }

                SidebarSectionDivider()

                // Section 4: Context window meter (`上下文 ━━━━━━ 313k / 1m`)
                val usage = slice.contextWindow
                val ratioText = remember(usage) { formatContextSidebarRatio(usage) }
                val targetFraction = remember(usage) { contextSidebarFraction(usage) }
                val tone = contextWindowTone(usage?.usedPercentage)
                val barColor = when (tone) {
                    ContextWindowTone.Normal -> if (c.isDark) c.text.copy(alpha = 0.72f) else c.accent
                    ContextWindowTone.Warning -> c.amber
                    ContextWindowTone.Critical -> c.red
                }
                val dialogUsage = slice.contextWindow
                val stackContextMeter = fontScale >= 1.25f || isNarrowCard
                Box(Modifier.fillMaxWidth()) {
                    val meterMod = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                        .then(
                            if (usage != null) {
                                Modifier.handPointer().clickable(role = Role.Button) { showContextDialog = true }
                            } else Modifier,
                        )
                        .padding(horizontal = 14.dp, vertical = sectionVerticalPad)
                        .testTag("thread-context-sidebar-meter")
                    if (stackContextMeter) {
                        Column(
                            meterMod,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    tr("Context", "上下文"),
                                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                                    color = c.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    ratioText,
                                    style = TrefoilType.mono.copy(fontSize = 11.5.sp),
                                    color = if (usage != null) c.text.copy(alpha = 0.86f) else c.muted,
                                    maxLines = 1,
                                )
                            }
                            ContextSidebarProgressBar(
                                targetFraction = targetFraction,
                                barColor = barColor,
                                trackColor = c.line.copy(alpha = 0.75f),
                                animationsOff = animationsOff,
                                modifier = Modifier.fillMaxWidth().widthIn(min = 48.dp),
                            )
                        }
                    } else {
                        Row(
                            meterMod,
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                tr("Context", "上下文"),
                                style = TrefoilType.meta.copy(fontSize = 12.sp),
                                color = c.muted,
                                maxLines = 1,
                            )
                            ContextSidebarProgressBar(
                                targetFraction = targetFraction,
                                barColor = barColor,
                                trackColor = c.line.copy(alpha = 0.75f),
                                animationsOff = animationsOff,
                                modifier = Modifier.weight(1f).widthIn(min = 48.dp),
                            )
                            Text(
                                ratioText,
                                style = TrefoilType.mono.copy(fontSize = 11.5.sp),
                                color = if (usage != null) c.text.copy(alpha = 0.86f) else c.muted,
                                maxLines = 1,
                            )
                        }
                    }
                    if (showContextDialog && dialogUsage != null) {
                        ContextWindowDetailDialog(
                            usage = dialogUsage,
                            canCompact = slice.canCompactContext,
                            compacting = false,
                            onCompact = {
                                showContextDialog = false
                                actions.onCompactContext?.invoke()
                            },
                            onDismiss = { showContextDialog = false },
                        )
                    }
                }
            }
        }
    }
}

private const val SIDEBAR_FINISHED_INITIAL_COUNT = 6
private const val SIDEBAR_FINISHED_PAGE_COUNT = 12

internal enum class SidebarRelationStatus { None, Working, NeedsYou, Done, Error }

internal data class SidebarRelationEntry(
    val key: String,
    val title: String,
    val status: SidebarRelationStatus,
    val isSideChat: Boolean,
    val threadId: String?,
    val remoteMachine: String?,
    val driver: String? = null,
    val providerInstanceId: String? = null,
    val startedAtMs: Long? = null,
    val completedAtMs: Long? = null,
    val sortOrderMs: Long = 0L,
    val modelLine: String? = null,
)

internal data class PartitionedSidebarRelations(
    val active: List<SidebarRelationEntry>,
    val finished: List<SidebarRelationEntry>,
)

private const val SIDEBAR_ISO_CACHE_MAX_SIZE = 256
private const val SIDEBAR_ISO_INVALID = Long.MIN_VALUE
private val sidebarIsoMillisCache = ConcurrentHashMap<String, Long>()

private fun parseSidebarIsoMillis(iso: String?): Long? {
    if (iso.isNullOrBlank()) return null
    val cached = sidebarIsoMillisCache[iso]
    if (cached != null) return cached.takeUnless { it == SIDEBAR_ISO_INVALID }
    val parsed = runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
    if (sidebarIsoMillisCache.size >= SIDEBAR_ISO_CACHE_MAX_SIZE) {
        sidebarIsoMillisCache.clear()
    }
    sidebarIsoMillisCache[iso] = parsed ?: SIDEBAR_ISO_INVALID
    return parsed
}

/**
 * Maps a [ThreadSummary] to its right-sidebar relationship status, matching official T3 Code
 * (`isFinishedAgentStatus` treats `idle` / `completed` as finished, never as `NeedsYou`).
 */
internal fun sidebarRelationStatusFromThread(
    thread: ThreadSummary,
    connection: ConnectionStatus = ConnectionStatus.Connected,
): SidebarRelationStatus {
    val ind = threadIndicator(thread, connection)
    return when {
        ind.kind == "input" || ind.kind == "attention" -> SidebarRelationStatus.NeedsYou
        ind.kind == "working" || thread.blockedOnThreadWait == true -> SidebarRelationStatus.Working
        ind.kind == "error" -> SidebarRelationStatus.Error
        else -> SidebarRelationStatus.Done
    }
}

/**
 * Maps a [Subagent] (reconciled with its local [childThread] when present, matching official
 * `currentSubagent`) so settled/idle subagents never stick as `NeedsYou`.
 */
internal fun sidebarRelationStatusFromSubagent(
    agent: Subagent,
    childThread: ThreadSummary? = null,
): SidebarRelationStatus {
    val childStatus = childThread?.let { sidebarRelationStatusFromThread(it, ConnectionStatus.Connected) }
    return when {
        agent.isActive && agent.hasPendingRequest -> SidebarRelationStatus.NeedsYou
        childStatus == SidebarRelationStatus.NeedsYou -> SidebarRelationStatus.NeedsYou
        agent.isActive || childStatus == SidebarRelationStatus.Working -> SidebarRelationStatus.Working
        agent.status.equals("failed", ignoreCase = true) ||
            agent.status.equals("error", ignoreCase = true) ||
            childStatus == SidebarRelationStatus.Error -> SidebarRelationStatus.Error
        else -> SidebarRelationStatus.Done
    }
}

/**
 * Splits thread relationships into always-visible active rows (NeedsYou first, then Working)
 * and collapsible previous-agent rows (newest first when timestamps exist, otherwise preserving input order).
 */
internal fun partitionSidebarRelations(rows: List<SidebarRelationEntry>): PartitionedSidebarRelations {
    if (rows.isEmpty()) return PartitionedSidebarRelations(emptyList(), emptyList())
    val needsYou = mutableListOf<SidebarRelationEntry>()
    val working = mutableListOf<SidebarRelationEntry>()
    val finished = mutableListOf<SidebarRelationEntry>()
    for (row in rows) {
        when (row.status) {
            SidebarRelationStatus.NeedsYou -> needsYou += row
            SidebarRelationStatus.Working -> working += row
            SidebarRelationStatus.Error, SidebarRelationStatus.Done, SidebarRelationStatus.None -> finished += row
        }
    }
    val hasOrderTimestamps = rows.any { it.sortOrderMs > 0L }
    if (hasOrderTimestamps) {
        needsYou.sortByDescending { it.sortOrderMs }
        working.sortByDescending { it.sortOrderMs }
        finished.sortByDescending { it.sortOrderMs }
    }
    return PartitionedSidebarRelations(
        active = needsYou + working,
        finished = finished,
    )
}

/** Compact duration readout matching official T3 Code's sidebar (`4 分钟` / `4m`, `25 秒` / `25s`). */
internal fun formatCompactSidebarDuration(elapsedMillis: Long): String {
    val safe = elapsedMillis.coerceAtLeast(0L)
    val totalSecs = (safe / 1_000L).coerceAtLeast(1L)
    if (totalSecs < 60L) return l10n("${totalSecs}s", "$totalSecs 秒")
    val totalMins = Math.round(totalSecs / 60.0)
    if (totalMins < 60L) return l10n("${totalMins}m", "$totalMins 分钟")
    val hours = totalMins / 60L
    val remMins = totalMins % 60L
    return if (remMins > 0L) l10n("${hours}h ${remMins}m", "${hours}小时${remMins}分") else l10n("${hours}h", "$hours 小时")
}

@Composable
private fun ContextSidebarProgressBar(
    targetFraction: Float,
    barColor: Color,
    trackColor: Color,
    animationsOff: Boolean,
    modifier: Modifier = Modifier,
) {
    val displayedFraction = remember(animationsOff) { mutableFloatStateOf(targetFraction) }
    val settledTarget = remember(animationsOff) { mutableFloatStateOf(targetFraction) }
    var animating by remember(animationsOff) { mutableStateOf(false) }
    if (animationsOff) {
        displayedFraction.floatValue = targetFraction
        settledTarget.floatValue = targetFraction
        animating = false
    } else if (animating || targetFraction != settledTarget.floatValue) {
        LaunchedEffect(targetFraction) {
            animating = true
            animate(
                initialValue = displayedFraction.floatValue,
                targetValue = targetFraction,
                animationSpec = tween(260),
            ) { value, _ ->
                displayedFraction.floatValue = value
            }
            settledTarget.floatValue = targetFraction
            animating = false
        }
    }
    Spacer(
        modifier
            .height(4.dp)
            .drawBehind {
                val radius = CornerRadius(2.dp.toPx())
                drawRoundRect(color = trackColor, cornerRadius = radius)
                val fraction = displayedFraction.floatValue
                if (fraction > 0f) {
                    val fillWidth = size.width * fraction.coerceIn(0.03f, 1f)
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset.Zero,
                        size = Size(fillWidth, size.height),
                        cornerRadius = radius,
                    )
                }
            },
    )
}

@Composable
private fun SidebarSectionDivider() {
    HorizontalDivider(
        thickness = 0.75.dp,
        color = Tf.colors.line.copy(alpha = 0.65f),
    )
}

@Composable
private fun SidebarQuietActionRow(
    icon: ImageVector,
    label: String,
    trailingDot: Color? = null,
    accentTint: Boolean = false,
    onClick: (() -> Unit)?,
) {
    val c = Tf.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (onClick != null) {
                    Modifier.handPointer().clickable(role = Role.Button, onClick = onClick)
                } else Modifier,
            )
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(14.dp), tint = if (accentTint) c.accent else c.muted)
        Text(
            label,
            style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = if (accentTint) FontWeight.Medium else FontWeight.Normal),
            color = if (accentTint) c.accent else c.text.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingDot != null) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(trailingDot))
        }
    }
}

@Composable
private fun SidebarPullRequestRow(
    pr: ThreadPullRequest,
    onClick: (() -> Unit)?,
) {
    val c = Tf.colors
    val dotColor = when (pr.snapshot?.state) {
        PrState.Open -> c.green
        PrState.Merged -> c.accent
        PrState.Closed -> c.red
        null -> c.muted
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (onClick != null) {
                    Modifier.handPointer().clickable(role = Role.Button, onClick = onClick)
                } else Modifier,
            )
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(TfIcons.Branch, null, Modifier.size(14.dp), tint = dotColor)
        Text(
            "#${pr.key.number}",
            style = TrefoilType.mono.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
            color = c.text,
            maxLines = 1,
        )
        pr.snapshot?.title?.takeIf { it.isNotBlank() }?.let { title ->
            Text(
                title,
                style = TrefoilType.meta.copy(fontSize = 12.sp),
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SidebarRelationRow(
    icon: ImageVector,
    title: String,
    status: SidebarRelationStatus,
    statusLabel: String,
    highlight: Boolean,
    indented: Boolean = false,
    driver: String? = null,
    provider: ProviderInstance? = null,
    providersCatalog: List<ProviderInstance> = emptyList(),
    badgeBorderColor: Color = Tf.colors.s1,
    startedAtMs: Long? = null,
    completedAtMs: Long? = null,
    subtitle: String? = null,
    onClick: (() -> Unit)?,
) {
    val c = Tf.colors
    val statusColor = when (status) {
        SidebarRelationStatus.Working -> c.blue
        SidebarRelationStatus.NeedsYou -> c.amber
        SidebarRelationStatus.Error -> c.red
        SidebarRelationStatus.Done -> c.muted
        SidebarRelationStatus.None -> c.muted
    }
    val dotColor = when (status) {
        SidebarRelationStatus.Working -> c.blue
        SidebarRelationStatus.NeedsYou -> c.amber
        SidebarRelationStatus.Error -> c.red
        SidebarRelationStatus.Done -> c.accent
        SidebarRelationStatus.None -> null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (onClick != null) {
                    Modifier.handPointer().clickable(role = Role.Button, onClick = onClick)
                } else Modifier,
            )
            .padding(start = if (indented) 6.dp else 0.dp, end = 2.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (!driver.isNullOrBlank()) {
            Box(Modifier.size(width = 22.dp, height = 18.dp), contentAlignment = Alignment.CenterStart) {
                ProviderAccountMark(
                    driver = driver,
                    provider = provider,
                    catalog = providersCatalog,
                    iconSize = 15.dp,
                    badgeBorderColor = badgeBorderColor,
                )
                if (dotColor != null) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(badgeBorderColor)
                            .padding(1.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                }
            }
        } else {
            Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(13.dp), tint = if (highlight) c.text else c.muted)
                if (!highlight && dotColor != null) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(badgeBorderColor)
                            .padding(1.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                }
            }
        }
        if (!subtitle.isNullOrBlank()) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    title,
                    style = TrefoilType.meta.copy(
                        fontSize = 12.5.sp,
                        fontWeight = if (highlight) FontWeight.Medium else FontWeight.Normal,
                    ),
                    color = if (highlight) c.text else c.text.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = TrefoilType.meta.copy(
                        fontSize = 10.5.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    color = c.muted.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Text(
                title,
                style = TrefoilType.meta.copy(
                    fontSize = 12.5.sp,
                    fontWeight = if (highlight) FontWeight.Medium else FontWeight.Normal,
                ),
                color = if (highlight) c.text else c.text.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (status == SidebarRelationStatus.Working) {
            Md3MorphingLoadingIndicator(size = 11.dp, color = c.blue)
        }
        SidebarRelationTrailingText(
            status = status,
            fallbackLabel = statusLabel,
            statusColor = statusColor,
            startedAtMs = startedAtMs,
            completedAtMs = completedAtMs,
        )
    }
}

@Composable
private fun SidebarRelationTrailingText(
    status: SidebarRelationStatus,
    fallbackLabel: String,
    statusColor: Color,
    startedAtMs: Long?,
    completedAtMs: Long?,
) {
    val label = when {
        status == SidebarRelationStatus.Error || status == SidebarRelationStatus.NeedsYou -> fallbackLabel
        status == SidebarRelationStatus.Working && startedAtMs != null -> {
            val now = rememberThreadWorkClock(true)
            val elapsed = (now - startedAtMs).coerceAtLeast(0L)
            if (elapsed > 0L) formatCompactSidebarDuration(elapsed) else fallbackLabel
        }
        status == SidebarRelationStatus.Done && startedAtMs != null && completedAtMs != null && completedAtMs > startedAtMs -> {
            formatCompactSidebarDuration(completedAtMs - startedAtMs)
        }
        else -> fallbackLabel
    }
    if (label.isNotBlank()) {
        Text(
            label,
            style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontFeatureSettings = "tnum"),
            color = if (status == SidebarRelationStatus.Working || status == SidebarRelationStatus.Error || status == SidebarRelationStatus.NeedsYou) statusColor else Tf.colors.muted,
            maxLines = 1,
        )
    }
}

/** Fraction of the phone conversation viewport covered by the slide-in right-hand context drawer (2/3 width). */
internal const val CONTEXT_DRAWER_WIDTH_FRACTION: Float = 2f / 3f
internal const val CONTEXT_DRAWER_OPEN_SNAP_THRESHOLD: Float = 0.28f
internal const val CONTEXT_DRAWER_CLOSE_SNAP_THRESHOLD: Float = 0.72f
internal const val CONTEXT_DRAWER_FLING_VELOCITY_DP_PER_SEC: Float = 360f
private const val CONTEXT_DRAWER_SCRIM_MAX_ALPHA: Float = 0.48f
private const val CONTEXT_DRAWER_CONTENT_PARALLAX_FRACTION: Float = 0.06f

/** Computes the phone right-side context drawer width (~2/3 of viewport, leaving comfortable scrim tap space on small screens). */
internal fun computeContextDrawerWidthDp(containerWidthDp: Float): Float {
    if (containerWidthDp <= 0f) return 264f
    val twoThirds = containerWidthDp * CONTEXT_DRAWER_WIDTH_FRACTION
    val maxSafe = (containerWidthDp - 48f).coerceAtLeast(220f)
    return twoThirds.coerceIn(minOf(260f, maxSafe), minOf(360f, maxSafe))
}

/** Resolves whether a released horizontal drag settles open or closed based on fling velocity and drag fraction. */
internal fun resolveContextDrawerTargetOpen(
    currentProgress: Float,
    startedOpen: Boolean,
    velocityXPxPerSec: Float,
    flingThresholdPxPerSec: Float,
): Boolean = when {
    velocityXPxPerSec <= -flingThresholdPxPerSec -> true
    velocityXPxPerSec >= flingThresholdPxPerSec -> false
    !startedOpen -> currentProgress >= CONTEXT_DRAWER_OPEN_SNAP_THRESHOLD
    else -> currentProgress >= CONTEXT_DRAWER_CLOSE_SNAP_THRESHOLD
}

/** Interactive state holder for the phone right-edge [ThreadContextSideDrawerHost]. */
@Stable
internal class ThreadContextDrawerState {
    var progress by mutableFloatStateOf(0f)
        private set
    var isDragging by mutableStateOf(false)
        private set
    // The intended endpoint stays stable across the entire drag, including a reversal midway.
    var isOpen by mutableStateOf(false)
        private set
    private var settling: Job? = null

    val isVisible by androidx.compose.runtime.derivedStateOf {
        isDragging || isOpen || progress > 0.001f
    }

    fun reset() {
        settling?.cancel()
        settling = null
        isDragging = false
        isOpen = false
        progress = 0f
    }

    fun cancelDrag() {
        if (!isDragging) return
        progress = if (isOpen) 1f else 0f
        isDragging = false
    }

    // Pointer events run on the UI thread. Only the release needs a coroutine and an animation.
    fun dragBy(delta: Float) {
        if (!isDragging) {
            settling?.cancel()
            settling = null
            isDragging = true
        }
        progress = (progress + delta).coerceIn(0f, 1f)
    }

    suspend fun open(animationsOff: Boolean) = moveTo(true, animationsOff, 0f)

    suspend fun close(animationsOff: Boolean) = moveTo(false, animationsOff, 0f)

    private suspend fun moveTo(open: Boolean, animationsOff: Boolean, velocity: Float) = coroutineScope {
        settling?.cancel()
        val job = coroutineContext.job
        settling = job
        isDragging = false
        isOpen = open
        val target = if (open) 1f else 0f
        try {
            if (!animationsOff && progress != target) {
                animate(progress, target, initialVelocity = velocity, animationSpec = TfMotion.TelegramSheetSpring) { value, _ ->
                    progress = value.coerceIn(0f, 1f)
                }
            }
            progress = target
        } finally {
            if (settling === job) settling = null
        }
    }

    suspend fun settle(
        startedOpen: Boolean,
        velocityXPxPerSec: Float,
        drawerWidthPx: Float,
        flingThresholdPxPerSec: Float,
        animationsOff: Boolean,
    ) {
        val targetOpen = resolveContextDrawerTargetOpen(
            currentProgress = progress,
            startedOpen = startedOpen,
            velocityXPxPerSec = velocityXPxPerSec,
            flingThresholdPxPerSec = flingThresholdPxPerSec,
        )
        // Progress increases as pointer moves left (-X), so invert sign for normalized velocity.
        val normalizedVelocity = if (drawerWidthPx > 1f) (-velocityXPxPerSec / drawerWidthPx).coerceIn(-12f, 12f) else 0f
        moveTo(targetOpen, animationsOff, normalizedVelocity)
    }
}

@Composable
internal fun rememberThreadContextDrawerState(): ThreadContextDrawerState = remember { ThreadContextDrawerState() }

/**
 * Mobile right-to-left swipeable context drawer hosting the full desktop [ThreadContextSidebar].
 *
 * - Swiping right-to-left anywhere over non-horizontally-scrollable conversation regions slides the
 *   drawer smoothly from the trailing edge to cover ~2/3 of the viewport while dimming the leading 1/3.
 * - Uses `PointerEventPass.Main` with directional slop locking and `isConsumed` checks so horizontal
 *   code blocks, tables, prompt suggestion cards, and vertical timeline scrolling never conflict.
 * - Keeps [ThreadContextSidebar] completely unmounted when closed and drives translation/scrim purely
 *   inside draw/graphics layers for zero-recomposition 120Hz tracking.
 */
@Composable
internal fun ThreadContextSideDrawerHost(
    enabled: Boolean,
    resetKey: Any?,
    drawerState: ThreadContextDrawerState,
    state: ClientState,
    thread: ThreadSummary?,
    project: Project?,
    backParent: ThreadSummary?,
    threadServers: List<DiscoveredLocalServer>,
    actions: ThreadContextSidebarActions,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val c = Tf.colors
    val isDesktop = LocalDesktopWindowChrome.current != null
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val animationsOff = rememberAnimationsOff()

    androidx.compose.runtime.DisposableEffect(drawerState, enabled, resetKey) {
        onDispose { drawerState.reset() }
    }

    PlatformBackHandler(enabled = enabled && drawerState.isOpen) {
        scope.launch { drawerState.close(animationsOff) }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val drawerWidthDp = computeContextDrawerWidthDp(maxWidth.value).dp
        val drawerWidthPx = with(density) { drawerWidthDp.toPx() }.coerceAtLeast(1f)
        val flingThresholdPx = with(density) { CONTEXT_DRAWER_FLING_VELOCITY_DP_PER_SEC.dp.toPx() }

        // Resizing or a motion preference change replaces the pointer handler before an up event.
        androidx.compose.runtime.DisposableEffect(drawerState, drawerWidthPx, flingThresholdPx, touchSlop, animationsOff) {
            onDispose { drawerState.cancelDrag() }
        }
        val gestureMod = if (!enabled) {
            Modifier
        } else {
            Modifier.pointerInput(drawerState, resetKey, drawerWidthPx, flingThresholdPx, touchSlop, animationsOff) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startedOpen = drawerState.isOpen
                    var totalDx = 0f
                    var totalDy = 0f
                    var locked = false
                    val velocityTracker = VelocityTracker()
                    velocityTracker.addPosition(down.uptimeMillis, down.position)

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull() ?: break
                        if (!change.pressed) {
                            // Include the stationary time before release, otherwise a brief swipe
                            // followed by a long hold still flings the drawer.
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            break
                        }

                        val delta = change.positionChange()
                        if (!locked) {
                            // Yield immediately if a child (horizontal code block, table, prompt swipe, vertical list) consumed the gesture.
                            if (change.isConsumed) break
                            totalDx += delta.x
                            totalDy += delta.y
                            val absX = kotlin.math.abs(totalDx)
                            val absY = kotlin.math.abs(totalDy)
                            if (absY > touchSlop && absY >= absX * 0.85f) {
                                // User is scrolling vertically; release immediately.
                                break
                            }
                            val wantsOpenDrag = !startedOpen && totalDx < -touchSlop && absX > absY * 1.3f
                            val wantsCloseDrag = startedOpen && totalDx > touchSlop && absX > absY * 1.2f
                            if (!startedOpen && totalDx > touchSlop && absX > absY) {
                                // Left-to-right drag while closed is unrelated to the right drawer.
                                break
                            }
                            if (wantsOpenDrag || wantsCloseDrag) {
                                locked = true
                                val effectiveDx = if (wantsOpenDrag) totalDx + touchSlop else totalDx - touchSlop
                                drawerState.dragBy(-effectiveDx / drawerWidthPx)
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                            }
                        } else {
                            if (!drawerState.isDragging) break
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            drawerState.dragBy(-delta.x / drawerWidthPx)
                        }
                    }

                    if (locked && drawerState.isDragging) {
                        val velocityX = runCatching { velocityTracker.calculateVelocity().x }.getOrDefault(0f)
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            drawerState.settle(
                                startedOpen = startedOpen,
                                velocityXPxPerSec = velocityX,
                                drawerWidthPx = drawerWidthPx,
                                flingThresholdPxPerSec = flingThresholdPx,
                                animationsOff = animationsOff,
                            )
                        }
                    }
                }
            }
        }

        Box(Modifier.fillMaxSize().then(gestureMod)) {
            val drawerVisible = enabled && drawerState.isVisible
            val contentParallaxMod = if (drawerVisible && !animationsOff) {
                Modifier.recedingPage(-drawerWidthPx * CONTEXT_DRAWER_CONTENT_PARALLAX_FRACTION) {
                    drawerState.progress
                }.background(c.screenBg)
            } else {
                Modifier
            }
            Box(Modifier.fillMaxSize().then(contentParallaxMod)) {
                content()
            }

            if (drawerVisible) {
                val closeDrawer: () -> Unit = {
                    scope.launch { drawerState.close(animationsOff) }
                }
                val dismissInteraction = remember { MutableInteractionSource() }
                // Leading dimmed scrim covering the exposed ~1/3 conversation area; taps close the drawer and block bleed-through.
                Box(
                    Modifier
                        .fillMaxSize()
                        .testTag("thread-context-drawer-scrim")
                        .drawBehind {
                            val p = drawerState.progress.coerceIn(0f, 1f)
                            if (p > 0.001f) {
                                drawRect(Color.Black.copy(alpha = CONTEXT_DRAWER_SCRIM_MAX_ALPHA * p))
                            }
                        }
                        .clickable(
                            interactionSource = dismissInteraction,
                            indication = null,
                            onClick = closeDrawer,
                        ),
                )

                val drawerShape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
                val drawerBg = if (c.hasBackdrop) c.sheet.copy(alpha = 0.94f) else c.sheet
                val wrappedActions = remember(actions, animationsOff) {
                    actions.copy(
                        onOpenChanges = actions.onOpenChanges?.let { cb -> { closeDrawer(); cb() } },
                        onOpenFiles = actions.onOpenFiles?.let { cb -> { closeDrawer(); cb() } },
                        onOpenPullRequest = actions.onOpenPullRequest?.let { cb -> { closeDrawer(); cb() } },
                        onOpenServers = actions.onOpenServers?.let { cb -> { closeDrawer(); cb() } },
                        onOpenAgents = actions.onOpenAgents?.let { cb -> { closeDrawer(); cb() } },
                        onOpenThread = { id -> closeDrawer(); actions.onOpenThread(id) },
                        onOpenHandoffThere = actions.onOpenHandoffThere?.let { cb -> { e, t -> closeDrawer(); cb(e, t) } },
                        onContinueElsewhere = actions.onContinueElsewhere?.let { cb -> { closeDrawer(); cb() } },
                        onManagePeerLinks = actions.onManagePeerLinks?.let { cb -> { closeDrawer(); cb() } },
                        onChangeProject = actions.onChangeProject?.let { cb -> { closeDrawer(); cb() } },
                        onCompactContext = actions.onCompactContext?.let { cb -> { closeDrawer(); cb() } },
                        onClose = closeDrawer,
                    )
                }

                // Trailing ~2/3 drawer panel sliding in from the right edge.
                Surface(
                    shape = drawerShape,
                    color = drawerBg,
                    contentColor = c.text,
                    shadowElevation = if (isDesktop) 0.dp else 12.dp,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(drawerWidthDp)
                        .fillMaxHeight()
                        .testTag("thread-context-drawer")
                        .graphicsLayer {
                            val p = drawerState.progress.coerceIn(0f, 1f)
                            translationX = drawerWidthPx * (1f - p)
                        },
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .drawBehind {
                                drawLine(
                                    color = c.line.copy(alpha = 0.72f),
                                    start = Offset(0.5f, 18.dp.toPx()),
                                    end = Offset(0.5f, size.height - 18.dp.toPx()),
                                    strokeWidth = 0.75.dp.toPx(),
                                )
                            },
                    ) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .navigationBarsPadding(),
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    tr("Thread overview", "对话概览"),
                                    style = TrefoilType.rowTitle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                    color = c.text,
                                    modifier = Modifier.weight(1f),
                                )
                                TfIconButton(
                                    icon = TfIcons.Close,
                                    label = tr("Close", "关闭"),
                                    onClick = closeDrawer,
                                    modifier = Modifier.size(36.dp),
                                    iconSize = 17.dp,
                                    tint = c.muted,
                                )
                            }
                            HorizontalDivider(thickness = 0.75.dp, color = c.line.copy(alpha = 0.7f))
                            ThreadContextSidebar(
                                state = state,
                                thread = thread,
                                project = project,
                                backParent = backParent,
                                threadServers = threadServers,
                                actions = wrappedActions,
                                embeddedInPopover = true,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        }
                        // Subtle vertical grabber pill along the leading edge hinting swipe-right to close.
                        Box(
                            Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 4.dp)
                                .size(width = 3.5.dp, height = 36.dp)
                                .clip(CircleShape)
                                .background(c.muted.copy(alpha = 0.28f)),
                        )
                    }
                }
            }
        }
    }
}
