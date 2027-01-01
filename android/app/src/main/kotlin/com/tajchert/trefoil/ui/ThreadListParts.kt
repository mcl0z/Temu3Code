package com.tajchert.trefoil.ui

import com.tajchert.trefoil.ui.settings.LocalClientAppearance
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.ComposerDraft
import com.tajchert.trefoil.core.session.ComposerDraftKey
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import com.tajchert.trefoil.ui.shell.ShortcutId
import com.tajchert.trefoil.ui.shell.tooltipWithShortcut
import com.tajchert.trefoil.ui.adaptive.TfTooltip
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.ThreadListChrome
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.inbox.LocalInboxUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/* ---------- Header ---------- */

/**
 * List header. The default [chrome] is the phone header; the rail and navigation variants decide every width-dependent detail
 * from this header's own width (the list's width), never from the window. [compactHeight] narrows it to 48dp.
 */
@Composable
internal fun ThreadListHeader(
    state: ClientState, shell: ShellActions?, onSearch: () -> Unit,
    chrome: ThreadListChrome = ThreadListChrome(), compactHeight: Boolean = false,
    onStartSelection: (() -> Unit)? = null,
) {
    val hasModels = state.models.isNotEmpty()
    val sidebarThreadGroupTint = state.serverSettings.sidebarThreadGroupTint
    val updatesAvailable = currentMachineUpdateCount(state)
    val slice = remember(
        state.environment,
        state.connection,
        state.activeRoute,
        state.busy,
        state.shellLoaded,
        state.shellLive,
        state.threads,
        state.projects,
        hasModels,
        state.providers,
        state.olderSettled,
        state.canLaunchThreads,
        state.canWriteThreads,
        state.threadActionsConfigured,
        sidebarThreadGroupTint,
        state.hostPressure,
        state.threadGroupsEnabled,
        updatesAvailable,
    ) {
        ThreadListStateSlice.from(state).copy(updatesAvailable = updatesAvailable)
    }
    ThreadListHeader(
        slice = slice,
        shell = shell,
        onSearch = onSearch,
        chrome = chrome,
        compactHeight = compactHeight,
        onStartSelection = onStartSelection,
    )
}

@Composable
internal fun ThreadListHeader(
    slice: ThreadListStateSlice, shell: ShellActions?, onSearch: () -> Unit,
    chrome: ThreadListChrome = ThreadListChrome(), compactHeight: Boolean = false,
    onStartSelection: (() -> Unit)? = null,
    scopePickerExpanded: Boolean = false,
    onScopePickerExpandedChange: ((Boolean) -> Unit)? = null,
    singleSyncing: Boolean = false,
    singleSyncShortLabel: String? = null,
) {
    LocalRecompositionProbe.current?.invoke("ThreadListHeader")
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val inboxUi = LocalInboxUi.current
    val effectiveScopeIds = remember(inboxUi.savedEnvironments, slice.environment?.id, inboxUi.scopedMachineIds) {
        resolveEffectiveScopedMachineIds(inboxUi.savedEnvironments, slice.environment?.id, inboxUi.scopedMachineIds)
    }
    val multiScopeAvailable = inboxUi.savedEnvironments.size > 1
    val multiScopeActive = isMultiMachineScopeActive(effectiveScopeIds, slice.environment?.id)
    val pillSyncing = !multiScopeActive && singleSyncing
    var localScopeOpen by remember { mutableStateOf(false) }
    val pickerOpen = if (onScopePickerExpandedChange != null) scopePickerExpanded else localScopeOpen
    val setPickerOpen: (Boolean) -> Unit = { open ->
        if (onScopePickerExpandedChange != null) onScopePickerExpandedChange(open) else localScopeOpen = open
    }
    val onMachinePillClick: () -> Unit = {
        if (multiScopeAvailable) setPickerOpen(true) else shell?.onMachines?.invoke()
    }
    var ringPickerOpen by remember { mutableStateOf(false) }
    val onLimitOrderChange = shell?.onLimitOrderChange
    val canConfigureRings = remember(onLimitOrderChange, slice.providers) {
        onLimitOrderChange != null && slice.providers.any { it.enabled && it.usageLimits?.windows?.any { w -> w.usedPercent.isFinite() } == true }
    }
    BoxWithConstraints {
        val minHeight = when {
            chrome != ThreadListChrome() -> if (compactHeight) 48.dp else 64.dp
            compactHeight -> 46.dp
            else -> 54.dp
        }
        val listWidth = maxWidth
        val selectLabel = tr("Select threads", "批量选择")
        when {
            chrome.railPresent -> Row(Modifier.fillMaxWidth().heightIn(min = minHeight).padding(start = 10.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(Modifier.weight(1f)) {
                    if (multiScopeAvailable) {
                        val scopeTitle = formatMachineScopePillTitle(
                            effectiveScopeIds = effectiveScopeIds,
                            savedEnvironments = inboxUi.savedEnvironments,
                            currentEnvironment = slice.environment,
                            compact = listWidth < 300.dp,
                        )
                        MachinePill(
                            slice = slice,
                            onClick = onMachinePillClick,
                            showRoute = false,
                            compact = true,
                            labelOverride = scopeTitle,
                            multiActive = multiScopeActive,
                            syncing = pillSyncing,
                            syncShortLabel = singleSyncShortLabel,
                        )
                        MachineScopePickerMenu(
                            expanded = pickerOpen,
                            onDismiss = { setPickerOpen(false) },
                            currentEnvironment = slice.environment,
                            inboxUi = inboxUi,
                            effectiveScopeIds = effectiveScopeIds,
                            onManageMachines = { shell?.onMachines?.invoke() },
                        )
                    } else {
                        val singleSweep = rememberSyncPillSweepState(active = pillSyncing, animationsOff = animationsOff)
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .drawSyncPillSweep(sweep = singleSweep, accent = c.accent, cornerRadius = 14.dp)
                                .padding(horizontal = if (pillSyncing) 8.dp else 0.dp, vertical = if (pillSyncing) 4.dp else 0.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AnimatedVisibility(
                                visible = pillSyncing,
                                enter = if (animationsOff) EnterTransition.None else fadeIn(TfMotion.ComposerStageFloatSpring) + scaleIn(TfMotion.SpatialSpring, initialScale = 0.72f),
                                exit = if (animationsOff) ExitTransition.None else fadeOut(tween(90)) + scaleOut(TfMotion.ComposerStageFloatSpring, targetScale = 0.72f),
                                label = "rail-single-sync-dot",
                            ) {
                                Md3MorphingLoadingIndicator(
                                    size = 14.dp,
                                    color = c.accent,
                                    modifier = Modifier.testTag("machine-pill-syncing"),
                                )
                            }
                            Text(
                                slice.environment?.name ?: tr("Threads", "对话"),
                                Modifier.weight(1f, fill = false).semantics { heading() },
                                style = MaterialTheme.typography.titleLarge,
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            AnimatedVisibility(
                                visible = pillSyncing && !singleSyncShortLabel.isNullOrBlank(),
                                enter = if (animationsOff) EnterTransition.None else expandHorizontally(TfMotion.ComposerStageSizeSpring) + fadeIn(TfMotion.ComposerStageFloatSpring),
                                exit = if (animationsOff) ExitTransition.None else shrinkHorizontally(TfMotion.ComposerStageSizeSpring) + fadeOut(tween(90)),
                                label = "rail-single-sync-label",
                            ) {
                                Text(
                                    singleSyncShortLabel.orEmpty(),
                                    style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                    color = c.accent,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                TfIconButton(TfIcons.Search, tr("Search", "搜索"), onSearch, iconSize = 20.dp, tint = c.text, tooltip = tooltipWithShortcut(tr("Search threads", "搜索对话"), ShortcutId.SearchThreads))
                if (onStartSelection != null) TfIconButton(TfIcons.Checklist, selectLabel, onStartSelection, iconSize = 19.dp, tint = c.text, tooltip = selectLabel)
                chrome.onCollapse?.let { collapse ->
                    val hideLabel = tr("Hide thread list", "隐藏对话列表")
                    TfIconButton(TfIcons.PanelLeft, hideLabel, collapse, iconSize = 20.dp, tint = c.text, tooltip = tooltipWithShortcut(hideLabel, ShortcutId.ToggleThreadList))
                }
            }
            chrome != ThreadListChrome() -> {
                val navigation = chrome.onOpenNavigation
                Row(Modifier.fillMaxWidth().heightIn(min = minHeight).padding(start = if (navigation != null) 4.dp else 12.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (navigation != null) TfIconButton(TfIcons.Menu, tr("Open navigation", "打开导航"), navigation, iconSize = 21.dp, tint = c.text, tooltip = tr("Navigation menu", "导航菜单"))
                    Box(Modifier.weight(1f)) {
                        val scopeTitle = if (multiScopeActive) {
                            formatMachineScopePillTitle(effectiveScopeIds, inboxUi.savedEnvironments, slice.environment, compact = listWidth < 320.dp)
                        } else null
                        MachinePill(
                            slice = slice,
                            onClick = onMachinePillClick,
                            showRoute = !multiScopeActive && listWidth >= RouteIconMinWidth,
                            compact = true,
                            labelOverride = scopeTitle,
                            multiActive = multiScopeActive,
                            syncing = pillSyncing,
                            syncShortLabel = singleSyncShortLabel,
                        )
                        if (multiScopeAvailable) {
                            MachineScopePickerMenu(
                                expanded = pickerOpen,
                                onDismiss = { setPickerOpen(false) },
                                currentEnvironment = slice.environment,
                                inboxUi = inboxUi,
                                effectiveScopeIds = effectiveScopeIds,
                                onManageMachines = { shell?.onMachines?.invoke() },
                            )
                        }
                    }
                    shell?.onUsage?.let { openUsage ->
                        val arcs = rememberLimitArcs(slice.providers, shell.limitOrder)
                        val tooltip = rememberLimitArcsTooltip(arcs)
                        TfTooltip(tooltip) {
                            LimitChip(
                                arcs = arcs,
                                onClick = openUsage,
                                showPercent = listWidth >= LimitPercentMinWidth,
                                onLongClick = if (canConfigureRings) ({ ringPickerOpen = true }) else null,
                            )
                        }
                    }
                    TfIconButton(TfIcons.Search, tr("Search", "搜索"), onSearch, iconSize = 20.dp, tint = c.text, tooltip = tooltipWithShortcut(tr("Search threads", "搜索对话"), ShortcutId.SearchThreads))
                    if (onStartSelection != null) TfIconButton(TfIcons.Checklist, selectLabel, onStartSelection, iconSize = 19.dp, tint = c.text, tooltip = selectLabel)
                    val collapse = chrome.onCollapse
                    if (collapse != null && listWidth >= CollapseMinWidth) {
                        val hideLabel = tr("Hide thread list", "隐藏对话列表")
                        TfIconButton(TfIcons.PanelLeft, hideLabel, collapse, iconSize = 20.dp, tint = c.text, tooltip = tooltipWithShortcut(hideLabel, ShortcutId.ToggleThreadList))
                    } else if (navigation == null && shell != null) ShellMenuButton(slice.busy, shell, c.text)
                }
            }
            else -> {
                val compactBar = listWidth < 430.dp
                val iconButtonSize = if (compactBar) 38.dp else 42.dp
                Row(
                    Modifier.fillMaxWidth().height(minHeight).padding(start = if (compactBar) 12.dp else 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compactBar) 0.dp else 2.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        val scopeTitle = if (multiScopeActive) {
                            formatMachineScopePillTitle(effectiveScopeIds, inboxUi.savedEnvironments, slice.environment, compact = compactBar)
                        } else null
                        MachinePill(
                            slice = slice,
                            onClick = onMachinePillClick,
                            showRoute = !multiScopeActive && listWidth >= RouteIconMinWidth && !compactBar,
                            compact = true,
                            labelOverride = scopeTitle,
                            multiActive = multiScopeActive,
                            syncing = pillSyncing,
                            syncShortLabel = singleSyncShortLabel,
                        )
                        if (multiScopeAvailable) {
                            MachineScopePickerMenu(
                                expanded = pickerOpen,
                                onDismiss = { setPickerOpen(false) },
                                currentEnvironment = slice.environment,
                                inboxUi = inboxUi,
                                effectiveScopeIds = effectiveScopeIds,
                                onManageMachines = { shell?.onMachines?.invoke() },
                            )
                        }
                    }
                    shell?.onInbox?.let { openInbox -> InboxHeaderButton(shell.inboxNeedsYou, openInbox, size = if (compactBar) 38.dp else 44.dp) }
                    shell?.onUsage?.let { openUsage ->
                        val arcs = rememberLimitArcs(slice.providers, shell.limitOrder)
                        val tooltip = rememberLimitArcsTooltip(arcs)
                        TfTooltip(tooltip) {
                            LimitChip(
                                arcs = arcs,
                                onClick = openUsage,
                                onLongClick = if (canConfigureRings) ({ ringPickerOpen = true }) else null,
                            )
                        }
                    }
                    TfIconButton(
                        TfIcons.Search,
                        tr("Search", "搜索"),
                        onSearch,
                        Modifier.size(iconButtonSize),
                        iconSize = 21.dp,
                        tint = c.text,
                        tooltip = tooltipWithShortcut(tr("Search threads", "搜索对话"), ShortcutId.SearchThreads),
                    )
                    if (shell != null) {
                        ShellMenuButton(
                            slice.busy,
                            shell,
                            c.text,
                            buttonSize = iconButtonSize,
                            onSelectThreads = onStartSelection,
                            selectLabel = selectLabel,
                        )
                    } else if (onStartSelection != null) {
                        TfIconButton(TfIcons.Checklist, selectLabel, onStartSelection, Modifier.size(iconButtonSize), iconSize = 20.dp, tint = c.text, tooltip = selectLabel)
                    }
                }
            }
        }
    }
    if (ringPickerOpen && onLimitOrderChange != null) {
        LimitRingsPickerDialog(
            providers = slice.providers,
            limitOrder = shell.limitOrder,
            onLimitOrderChange = onLimitOrderChange,
            onDismiss = { ringPickerOpen = false },
            onOpenUsage = shell.onUsage,
        )
    }
}

/** Compact top bar replacing [ThreadListHeader] while bulk thread selection is active. */
@Composable
internal fun ThreadBulkSelectionHeader(
    selectedCount: Int,
    allSelected: Boolean,
    onClose: () -> Unit,
    onToggleSelectAll: () -> Unit,
    compactHeight: Boolean = false,
) {
    val c = Tf.colors
    val minHeight = if (compactHeight) 48.dp else 64.dp
    Column(Modifier.fillMaxWidth().background(c.screenBg)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = minHeight).padding(start = 6.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val exitLabel = tr("Exit selection", "退出批量选择")
            TfIconButton(TfIcons.Close, exitLabel, onClose, iconSize = 22.dp, tint = c.text, tooltip = exitLabel)
            RollingNumericText(
                text = tr("$selectedCount selected", "已选 $selectedCount 项"),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                color = c.text,
                overflow = TextOverflow.Ellipsis,
                allowTrailingEllipsis = true,
            )
            TextButton(
                onClick = onToggleSelectAll,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    if (allSelected) tr("Clear all", "取消全选") else tr("Select all", "全选"),
                    style = MaterialTheme.typography.labelLarge,
                    color = c.accent,
                    maxLines = 1,
                )
            }
        }
        HorizontalDivider(color = c.line)
    }
}

private val BulkSnoozeIcon: ImageVector by lazy {
    ImageVector.Builder("bulkSnooze", 24.dp, 24.dp, 24f, 24f).apply {
        listOf(
            "M12 5a8 8 0 1 0 0 16a8 8 0 1 0 0 -16",
            "M12 9v4l2.5 1.5",
            "M5 3L2 6",
            "M22 6L19 3",
        ).forEach { d ->
            addPath(
                PathParser().parsePathString(d).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                fill = null,
            )
        }
    }.build()
}

/** Floating bottom action bar shown while one or more threads are checked in bulk selection mode. */
@Composable
internal fun ThreadBulkActionBar(
    pinAction: ThreadAction,
    actionsConfigured: Boolean,
    canSnooze: Boolean,
    busy: Boolean,
    onPinToggle: () -> Unit,
    onSnooze: (SnoozePreset) -> Unit,
    onSettle: () -> Unit,
    onArchive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    var snoozeMenuOpen by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, c.line),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val isUnpin = pinAction == ThreadAction.Unpin
            BulkActionButton(
                icon = if (isUnpin) TfIcons.StarFilled else TfIcons.Star,
                label = if (isUnpin) tr("Unpin", "取消置顶") else tr("Pin", "置顶"),
                enabled = actionsConfigured && !busy,
                tint = if (isUnpin) c.accent else c.text,
                onClick = onPinToggle,
                modifier = Modifier.weight(1f),
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                BulkActionButton(
                    icon = BulkSnoozeIcon,
                    label = tr("Snooze", "延后"),
                    enabled = actionsConfigured && canSnooze && !busy,
                    tint = c.text,
                    onClick = { snoozeMenuOpen = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                TfDropdownMenu(expanded = snoozeMenuOpen, onDismissRequest = { snoozeMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(tr("For one hour", "1 小时后")) },
                        onClick = { snoozeMenuOpen = false; onSnooze(SnoozePreset.OneHour) },
                    )
                    DropdownMenuItem(
                        text = { Text(tr("Tomorrow at 9 AM", "明天上午 9 点")) },
                        onClick = { snoozeMenuOpen = false; onSnooze(SnoozePreset.TomorrowMorning) },
                    )
                    DropdownMenuItem(
                        text = { Text(tr("Indefinitely", "无限期")) },
                        onClick = { snoozeMenuOpen = false; onSnooze(SnoozePreset.Indefinite) },
                    )
                }
            }
            BulkActionButton(
                icon = TfIcons.Check,
                label = tr("Settle", "完成"),
                enabled = !busy,
                tint = c.text,
                onClick = onSettle,
                modifier = Modifier.weight(1f),
            )
            BulkActionButton(
                icon = TfIcons.Settled,
                label = tr("Archive", "归档"),
                enabled = !busy,
                tint = c.text,
                onClick = onArchive,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BulkActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val contentColor = if (enabled) tint else c.muted.copy(alpha = 0.45f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .focusRing(RoundedCornerShape(10.dp))
            .handPointer(enabled)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = contentColor)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) c.text else c.muted.copy(alpha = 0.45f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BulkSelectionCheckCircle(checked: Boolean, enabled: Boolean, modifier: Modifier = Modifier) {
    val c = Tf.colors
    Box(
        modifier = modifier
            .size(22.dp)
            .then(
                if (checked) Modifier.background(c.accent, CircleShape)
                else Modifier.border(1.5.dp, if (enabled) c.muted else c.muted.copy(alpha = 0.35f), CircleShape),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(TfIcons.Check, null, Modifier.size(14.dp), tint = c.onAccent)
    }
}

/** List widths (dp) at which header details appear; shared with tests. */
internal val RouteIconMinWidth = 340.dp
internal val LimitPercentMinWidth = 340.dp
internal val CollapseMinWidth = 360.dp

/** Current machine: status dot + environment name + chevron. Opens Machines. */
@Composable
private fun InboxHeaderButton(needsYou: Int, onClick: () -> Unit, size: Dp = 44.dp) {
    val c = Tf.colors
    val label = if (needsYou > 0) tr("Inbox, $needsYou need you", "收件箱，$needsYou 个需要处理") else tr("Inbox", "收件箱")
    TfTooltip(tr("Inbox", "收件箱")) {
        IconButton(onClick = onClick, modifier = Modifier.size(size)) {
            BadgedBox(badge = {
                if (needsYou > 0) {
                    Badge(containerColor = c.amber, contentColor = c.onAccent) {
                        RollingNumericText(
                            text = if (needsYou > 99) "99+" else needsYou.toString(),
                            style = LocalTextStyle.current.copy(fontSize = 10.sp),
                        )
                    }
                }
            }) {
                Icon(TfIcons.Inbox, label, Modifier.size(20.dp), tint = c.text)
            }
        }
    }
}

@Composable
internal fun MachinePill(state: ClientState, onClick: () -> Unit, showRoute: Boolean = true, compact: Boolean = false) {
    val activeRoute = remember(state.activeRoute) { ActiveRouteSlice.from(state) }
    val updates = currentMachineUpdateCount(state)
    MachinePillContent(
        environment = state.environment,
        busy = state.busy,
        connection = state.connection,
        activeRoute = activeRoute,
        onClick = onClick,
        showRoute = showRoute,
        compact = compact,
        updatesAvailable = updates,
    )
}

@Composable
internal fun MachinePill(
    slice: ThreadListStateSlice,
    onClick: () -> Unit,
    showRoute: Boolean = true,
    compact: Boolean = false,
    labelOverride: String? = null,
    multiActive: Boolean = false,
    syncing: Boolean = false,
    syncShortLabel: String? = null,
) {
    MachinePillContent(
        environment = slice.environment,
        busy = slice.busy,
        connection = slice.connection,
        activeRoute = slice.activeRoute,
        onClick = onClick,
        showRoute = showRoute,
        compact = compact,
        labelOverride = labelOverride,
        multiActive = multiActive,
        syncing = syncing,
        syncShortLabel = syncShortLabel,
        updatesAvailable = slice.updatesAvailable,
    )
}

@Composable
private fun MachinePillContent(
    environment: SavedEnvironment?,
    busy: Boolean,
    connection: ConnectionStatus,
    activeRoute: ActiveRouteSlice?,
    onClick: () -> Unit,
    showRoute: Boolean,
    compact: Boolean,
    labelOverride: String? = null,
    multiActive: Boolean = false,
    syncing: Boolean = false,
    syncShortLabel: String? = null,
    updatesAvailable: Int = 0,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val status = machineStatus(environment, busy, connection)
    val route = activeRoute?.takeIf { connection == ConnectionStatus.Connected }
    val switchLabel = if (multiActive) tr("Select machines", "选择聚合设备") else tr("Switch machine", "切换设备")
    val displayTitle = labelOverride ?: environment?.name ?: tr("Machines", "设备")
    val effectiveSyncLabel = syncShortLabel?.takeIf { it.isNotBlank() } ?: tr("Syncing", "同步中")
    val showUpdateDot = !multiActive && updatesAvailable > 0
    val pillState = listOfNotNull(
        displayTitle,
        if (syncing) effectiveSyncLabel else status.label,
        route?.renderViaText?.invoke(),
        if (showUpdateDot) tr("updates available", "有可用更新") else null,
    ).joinToString(tr(", ", "，"))
    val sweep = rememberSyncPillSweepState(active = syncing, animationsOff = animationsOff)
    Box {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (multiActive) c.accentSoft else c.s2,
        contentColor = c.text,
        border = when {
            syncing -> null
            multiActive -> BorderStroke(1.dp, c.accent.copy(alpha = 0.45f))
            else -> null
        },
        modifier = Modifier.focusRing(RoundedCornerShape(18.dp)).handPointer().testTag("machine-scope-pill").semantics {
            contentDescription = switchLabel
            stateDescription = pillState
        },
    ) {
        Row(
            Modifier
                .height(if (compact) 34.dp else 38.dp)
                .clip(RoundedCornerShape(18.dp))
                .drawSyncPillSweep(sweep = sweep, accent = c.accent, cornerRadius = 18.dp)
                .padding(start = if (compact) 10.dp else 12.dp, end = if (compact) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AnimatedContent(
                targetState = syncing,
                transitionSpec = {
                    if (animationsOff) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(TfMotion.ComposerStageFloatSpring) + scaleIn(TfMotion.SpatialSpring, initialScale = 0.72f)) togetherWith
                            (fadeOut(tween(90)) + scaleOut(TfMotion.ComposerStageFloatSpring, targetScale = 0.72f))
                    }
                },
                label = "machine-pill-status-indicator",
            ) { isSyncing ->
                if (isSyncing) {
                    Md3MorphingLoadingIndicator(
                        size = 14.dp,
                        color = c.accent,
                        modifier = Modifier.testTag("machine-pill-syncing"),
                    )
                } else {
                    StatusDot(if (multiActive) c.accent else status.color(c))
                }
            }
            Text(
                displayTitle,
                Modifier.weight(1f, fill = false),
                fontFamily = TrefoilType.uiFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 13.5.sp else 14.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            AnimatedVisibility(
                visible = syncing,
                enter = if (animationsOff) EnterTransition.None else expandHorizontally(TfMotion.ComposerStageSizeSpring) + fadeIn(TfMotion.ComposerStageFloatSpring),
                exit = if (animationsOff) ExitTransition.None else shrinkHorizontally(TfMotion.ComposerStageSizeSpring) + fadeOut(tween(90)),
                label = "machine-pill-sync-label",
            ) {
                Text(
                    effectiveSyncLabel,
                    style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = c.accent,
                    maxLines = 1,
                )
            }
            if (!syncing && route != null && showRoute) route.renderIcon(c.muted)
            Icon(TfIcons.ChevronDown, null, Modifier.size(15.dp))
        }
    }
    if (showUpdateDot) {
        UpdateDot(c.screenBg, Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).clearAndSetSemantics {})
    }
    }
}

@Composable
internal fun ThreadSearchField(query: String, onQuery: (String) -> Unit, onSubmit: () -> Unit = {}, close: () -> Unit) {
    val c = Tf.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp).height(48.dp).background(c.s2, RoundedCornerShape(24.dp)).padding(start = 14.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(TfIcons.Search, null, Modifier.size(18.dp), tint = c.muted)
        Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            BasicTextField(query, onQuery, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                textStyle = TrefoilType.preview.copy(color = c.text, fontSize = 15.sp), cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit(); defaultKeyboardAction(ImeAction.Search) }),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text(tr("Search threads", "搜索对话"), style = TrefoilType.preview.copy(fontSize = 15.sp), color = c.muted)
                    inner()
                })
        }
        TfIconButton(TfIcons.Close, if (query.isEmpty()) tr("Close search", "关闭搜索") else tr("Clear search", "清除搜索"), close, iconSize = 18.dp, tint = c.muted)
    }
}

/**
 * Sidebar for a desktop window. Android rail and drawer panes use [ThreadListHeader].
 * Row 1: quiet machine-scope selector (no heavy green pill border) + minimal collapse/bulk actions.
 * Row 2: inline search field + compact filter dropdown (replacing stacked pill bars & multi-machine strip).
 * Optional Row 3 (only while a non-default filter or project is active): tiny active-filter summary with Clear.
 */
@Composable
internal fun DesktopThreadListChrome(
    slice: ThreadListStateSlice,
    shell: ShellActions?,
    chrome: ThreadListChrome,
    compactHeight: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    searchFocus: FocusRequester,
    filter: ThreadFilter,
    counts: Map<ThreadFilter, Int>,
    projects: List<Project>,
    project: Project?,
    onFilter: (ThreadFilter) -> Unit,
    onProject: (String?) -> Unit,
    scopedProjects: List<ScopedProjectChoice>?,
    selectedScopedProjectKey: String?,
    onScopedProject: ((String?) -> Unit)?,
    scopePickerExpanded: Boolean,
    onScopePickerExpandedChange: (Boolean) -> Unit,
    onStartSelection: (() -> Unit)?,
    onResetToSingleMachine: (() -> Unit)?,
    singleSyncing: Boolean = false,
    singleSyncShortLabel: String? = null,
    canCreate: Boolean = false,
    onCreate: (() -> Unit)? = null,
    groupByProjectFolder: Boolean = false,
    onToggleGroupByProjectFolder: (() -> Unit)? = null,
) {
    LocalRecompositionProbe.current?.invoke("ThreadListHeader")
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val desktopChrome = LocalDesktopWindowChrome.current
    val inboxUi = LocalInboxUi.current
    val effectiveScopeIds = remember(inboxUi.savedEnvironments, slice.environment?.id, inboxUi.scopedMachineIds) {
        resolveEffectiveScopedMachineIds(inboxUi.savedEnvironments, slice.environment?.id, inboxUi.scopedMachineIds)
    }
    val multiScopeAvailable = inboxUi.savedEnvironments.size > 1
    val multiScopeActive = isMultiMachineScopeActive(effectiveScopeIds, slice.environment?.id)
    val pillSyncing = !multiScopeActive && singleSyncing
    val effectiveSyncLabel = singleSyncShortLabel?.takeIf { it.isNotBlank() } ?: tr("Syncing", "同步中")
    val pillSweep = rememberSyncPillSweepState(active = pillSyncing, animationsOff = animationsOff)
    val status = machineStatus(slice.environment, slice.busy, slice.connection)
    val displayTitle = if (multiScopeActive) {
        formatMachineScopePillTitle(
            effectiveScopeIds = effectiveScopeIds,
            savedEnvironments = inboxUi.savedEnvironments,
            currentEnvironment = slice.environment,
            compact = true,
        )
    } else {
        slice.environment?.name ?: tr("Threads", "对话")
    }
    val onMachineClick: () -> Unit = {
        if (multiScopeAvailable) onScopePickerExpandedChange(true) else shell?.onMachines?.invoke()
    }

    var filterMenuOpen by remember { mutableStateOf(false) }
    val activeScopedProject = remember(scopedProjects, selectedScopedProjectKey) {
        scopedProjects?.firstOrNull { it.key == selectedScopedProjectKey }
    }
    val activeProjectLabel = activeScopedProject?.displayLabel ?: project?.title
    val hasActiveFilter = filter != ThreadFilter.All || activeProjectLabel != null
    val needsYouCount = counts[ThreadFilter.NeedsYou] ?: 0
    val workingCount = counts[ThreadFilter.Working] ?: 0
    val hasOuterDesktopHeader = desktopChrome?.unifiedSingleSidebar == true
    val embedDesktopControlsHere = desktopChrome != null && !hasOuterDesktopHeader
    val trafficLightInset = if (embedDesktopControlsHere && !desktopChrome!!.isFullscreen && desktopChrome.trafficLightInsetDp > 0f) {
        desktopChrome.trafficLightInsetDp.dp
    } else {
        0.dp
    }
    val row1Height = when {
        embedDesktopControlsHere -> desktopChrome!!.titleBarHeightDp.dp.coerceAtLeast(36.dp)
        hasOuterDesktopHeader -> 32.dp
        compactHeight -> 34.dp
        else -> 38.dp
    }
    val topRowModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = row1Height)
        .let { base -> if (embedDesktopControlsHere) desktopChrome!!.titleBarDragModifier(base) else base }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 10.dp,
                end = 8.dp,
                top = if (hasOuterDesktopHeader) 2.dp else if (compactHeight) 4.dp else 6.dp,
                bottom = 6.dp,
            )
            .testTag("desktop-thread-list-chrome"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Row 1: Quiet machine scope switcher (outer DesktopSidebarHeaderChrome / DesktopWindowTopStrip owns window controls when unifiedSingleSidebar is active)
        Row(
            modifier = topRowModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (trafficLightInset > 0.dp) {
                Spacer(Modifier.width((trafficLightInset - 10.dp).coerceAtLeast(0.dp)))
            }
            if (embedDesktopControlsHere) {
                chrome.onCollapse?.let { collapse ->
                    val hideLabel = tr("Hide thread list", "隐藏对话列表")
                    TfIconButton(
                        TfIcons.PanelLeft,
                        hideLabel,
                        collapse,
                        Modifier.size(28.dp),
                        iconSize = 16.dp,
                        tint = c.muted,
                        tooltip = tooltipWithShortcut(hideLabel, ShortcutId.ToggleThreadList),
                    )
                }
                if (desktopChrome!!.onGoBack != null || desktopChrome.onGoForward != null) {
                    desktopChrome.onGoBack?.let { goBack ->
                        TfIconButton(
                            TfIcons.ChevronLeft,
                            tr("Back", "后退"),
                            goBack,
                            Modifier.size(26.dp),
                            enabled = desktopChrome.canGoBack,
                            iconSize = 15.dp,
                            tint = if (desktopChrome.canGoBack) c.muted else c.muted.copy(alpha = 0.35f),
                            tooltip = tr("Back", "后退"),
                        )
                    }
                    desktopChrome.onGoForward?.let { goForward ->
                        TfIconButton(
                            TfIcons.ChevronRight,
                            tr("Forward", "前进"),
                            goForward,
                            Modifier.size(26.dp),
                            enabled = desktopChrome.canGoForward,
                            iconSize = 15.dp,
                            tint = if (desktopChrome.canGoForward) c.muted else c.muted.copy(alpha = 0.35f),
                            tooltip = tr("Forward", "前进"),
                        )
                    }
                }
            }
            if (!chrome.railPresent && chrome.onOpenNavigation != null) {
                TfIconButton(
                    TfIcons.Menu,
                    tr("Open navigation", "打开导航"),
                    chrome.onOpenNavigation,
                    Modifier.size(32.dp),
                    iconSize = 19.dp,
                    tint = c.muted,
                )
            }
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (scopePickerExpanded) c.s2 else Color.Transparent)
                        .drawSyncPillSweep(sweep = pillSweep, accent = c.accent, cornerRadius = 10.dp)
                        .focusRing(RoundedCornerShape(10.dp))
                        .handPointer()
                        .desktopSidebarClickable(onClick = onMachineClick)
                        .padding(horizontal = if (pillSyncing) 8.dp else 6.dp, vertical = 5.dp)
                        .testTag("machine-scope-pill"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AnimatedContent(
                        targetState = pillSyncing,
                        transitionSpec = {
                            if (animationsOff) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                (fadeIn(TfMotion.ComposerStageFloatSpring) + scaleIn(TfMotion.SpatialSpring, initialScale = 0.72f)) togetherWith
                                    (fadeOut(tween(90)) + scaleOut(TfMotion.ComposerStageFloatSpring, targetScale = 0.72f))
                            }
                        },
                        label = "desktop-machine-pill-status",
                    ) { isSyncing ->
                        if (isSyncing) {
                            Md3MorphingLoadingIndicator(
                                size = 12.dp,
                                color = c.accent,
                                modifier = Modifier.testTag("machine-pill-syncing"),
                            )
                        } else {
                            StatusDot(if (multiScopeActive) c.accent else status.color(c), size = 7.dp)
                        }
                    }
                    Text(
                        displayTitle,
                        Modifier.weight(1f, fill = false),
                        style = TrefoilType.rowTitle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AnimatedVisibility(
                        visible = pillSyncing,
                        enter = if (animationsOff) EnterTransition.None else expandHorizontally(TfMotion.ComposerStageSizeSpring) + fadeIn(TfMotion.ComposerStageFloatSpring),
                        exit = if (animationsOff) ExitTransition.None else shrinkHorizontally(TfMotion.ComposerStageSizeSpring) + fadeOut(tween(90)),
                        label = "desktop-machine-pill-sync-label",
                    ) {
                        Text(
                            effectiveSyncLabel,
                            style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            color = c.accent,
                            maxLines = 1,
                        )
                    }
                    Icon(TfIcons.ChevronDown, null, Modifier.size(14.dp), tint = c.muted)
                }
                if (multiScopeAvailable) {
                    MachineScopePickerMenu(
                        expanded = scopePickerExpanded,
                        onDismiss = { onScopePickerExpandedChange(false) },
                        currentEnvironment = slice.environment,
                        inboxUi = inboxUi,
                        effectiveScopeIds = effectiveScopeIds,
                        onManageMachines = { shell?.onMachines?.invoke() },
                    )
                }
            }
            if (onStartSelection != null) {
                val selectLabel = tr("Select threads", "批量选择")
                TfIconButton(
                    TfIcons.Checklist,
                    selectLabel,
                    onStartSelection,
                    Modifier.size(30.dp),
                    iconSize = 16.dp,
                    tint = c.muted,
                    tooltip = selectLabel,
                )
            }
            // Windows uses its native title bar and skips DesktopSidebarHeaderChrome.
            if ((embedDesktopControlsHere || desktopChrome?.isWindows == true) && onCreate != null) {
                val newLabel = tr("New thread", "新建对话")
                TfIconButton(
                    TfIcons.Plus,
                    newLabel,
                    onCreate,
                    Modifier.size(30.dp).testTag("desktop-new-thread-button"),
                    enabled = canCreate,
                    iconSize = 17.dp,
                    tint = if (canCreate) c.text else c.muted.copy(alpha = 0.4f),
                    tooltip = tooltipWithShortcut(newLabel, ShortcutId.NewThread),
                )
            } else if (desktopChrome == null) {
                chrome.onCollapse?.let { collapse ->
                    val hideLabel = tr("Hide thread list", "隐藏对话列表")
                    TfIconButton(
                        TfIcons.PanelLeft,
                        hideLabel,
                        collapse,
                        Modifier.size(32.dp),
                        iconSize = 18.dp,
                        tint = c.muted,
                        tooltip = tooltipWithShortcut(hideLabel, ShortcutId.ToggleThreadList),
                    )
                }
            }
        }

        // Row 2: Official T3-style inline quiet search + single compact filter trigger
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.s2.copy(alpha = if (c.hasBackdrop) 0.58f else 0.72f))
                    .padding(start = 9.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(TfIcons.Search, null, Modifier.size(14.dp), tint = c.muted.copy(alpha = 0.85f))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQuery,
                        modifier = Modifier.fillMaxWidth().focusRequester(searchFocus),
                        singleLine = true,
                        textStyle = TrefoilType.meta.copy(color = c.text, fontSize = 13.sp),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        decorationBox = { inner ->
                            if (query.isEmpty()) {
                                Text(
                                    tr("Search", "搜索"),
                                    style = TrefoilType.meta.copy(fontSize = 13.sp),
                                    color = c.muted.copy(alpha = 0.78f),
                                )
                            }
                            inner()
                        },
                    )
                }
                if (query.isNotEmpty()) {
                    TfIconButton(
                        TfIcons.Close,
                        tr("Clear search", "清除搜索"),
                        { onQuery("") },
                        Modifier.size(30.dp),
                        iconSize = 14.dp,
                        tint = c.muted,
                    )
                }
            }

            Box {
                val filterLabel = tr("Filter threads", "筛选对话")
                TfTooltip(filterLabel) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (hasActiveFilter) c.accentSoft else Color.Transparent)
                            .focusRing(RoundedCornerShape(8.dp))
                            .handPointer()
                            .desktopSidebarClickable(
                                hoverColor = if (hasActiveFilter) Color.Transparent else c.s2,
                                onClickLabel = filterLabel,
                            ) { filterMenuOpen = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            TfIcons.Settings,
                            contentDescription = filterLabel,
                            modifier = Modifier.size(16.dp),
                            tint = if (hasActiveFilter) c.accent else c.muted,
                        )
                        if (!hasActiveFilter && (needsYouCount > 0 || workingCount > 0)) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 5.dp, end = 5.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (needsYouCount > 0) c.amber else c.blue),
                            )
                        }
                    }
                }
                TfDropdownMenu(
                    expanded = filterMenuOpen,
                    onDismissRequest = { filterMenuOpen = false },
                ) {
                    if (onToggleGroupByProjectFolder != null) {
                        DropdownMenuItem(
                            text = { Text(tr("Group by project folder", "按项目文件夹分组")) },
                            leadingIcon = { Icon(TfIcons.Folder, null, Modifier.size(16.dp), tint = if (groupByProjectFolder) c.accent else c.muted) },
                            trailingIcon = if (groupByProjectFolder) ({ Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent) }) else null,
                            onClick = { onToggleGroupByProjectFolder(); filterMenuOpen = false },
                        )
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    }
                    DropdownMenuItem(
                        text = { Text(tr("All (${counts[ThreadFilter.All] ?: 0})", "全部 (${counts[ThreadFilter.All] ?: 0})")) },
                        trailingIcon = if (filter == ThreadFilter.All) ({ Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent) }) else null,
                        onClick = { onFilter(ThreadFilter.All); filterMenuOpen = false },
                    )
                    DropdownMenuItem(
                        text = { Text(tr("Needs you ($needsYouCount)", "需要处理 ($needsYouCount)")) },
                        leadingIcon = { StatusDot(c.amber, size = 7.dp) },
                        trailingIcon = if (filter == ThreadFilter.NeedsYou) ({ Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent) }) else null,
                        onClick = {
                            onFilter(if (filter == ThreadFilter.NeedsYou) ThreadFilter.All else ThreadFilter.NeedsYou)
                            filterMenuOpen = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(tr("Working ($workingCount)", "处理中 ($workingCount)")) },
                        leadingIcon = { StatusDot(c.blue, size = 7.dp) },
                        trailingIcon = if (filter == ThreadFilter.Working) ({ Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent) }) else null,
                        onClick = {
                            onFilter(if (filter == ThreadFilter.Working) ThreadFilter.All else ThreadFilter.Working)
                            filterMenuOpen = false
                        },
                    )
                    if (scopedProjects != null && onScopedProject != null && scopedProjects.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        DropdownMenuItem(
                            text = { Text(tr("All projects", "全部项目")) },
                            trailingIcon = if (selectedScopedProjectKey == null) ({ Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent) }) else null,
                            onClick = { onScopedProject(null); filterMenuOpen = false },
                        )
                        scopedProjects.forEach { item ->
                            DropdownMenuItem(
                                text = { Text(item.displayLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { ProjectTile(item.project.title, size = 18.dp, key = item.project.id, capFontScale = true) },
                                trailingIcon = if (selectedScopedProjectKey == item.key) ({ Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent) }) else null,
                                onClick = { onScopedProject(item.key); filterMenuOpen = false },
                            )
                        }
                    } else if (projects.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        DropdownMenuItem(
                            text = { Text(tr("All projects", "全部项目")) },
                            trailingIcon = if (project == null) ({ Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent) }) else null,
                            onClick = { onProject(null); filterMenuOpen = false },
                        )
                        projects.forEach { item ->
                            DropdownMenuItem(
                                text = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { ProjectTile(item.title, size = 18.dp, key = item.id, capFontScale = true) },
                                trailingIcon = if (project?.id == item.id) ({ Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent) }) else null,
                                onClick = { onProject(item.id); filterMenuOpen = false },
                            )
                        }
                    }
                    if (multiScopeActive && onResetToSingleMachine != null) {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        DropdownMenuItem(
                            text = { Text(tr("Current machine only", "仅显示当前设备"), color = c.muted) },
                            leadingIcon = { Icon(TfIcons.Close, null, Modifier.size(16.dp), tint = c.muted) },
                            onClick = { onResetToSingleMachine(); filterMenuOpen = false },
                        )
                    }
                }
            }
        }

        // Optional lightweight active-filter summary strip (hidden by default when showing all)
        if (hasActiveFilter) {
            val parts = buildList {
                if (filter == ThreadFilter.NeedsYou) add(tr("Needs you", "需要处理"))
                if (filter == ThreadFilter.Working) add(tr("Working", "处理中"))
                activeProjectLabel?.let { add(it) }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    parts.joinToString(" · "),
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                    color = c.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    tr("Reset", "清除"),
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                    color = c.muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .handPointer()
                        .focusRing(RoundedCornerShape(4.dp))
                        .desktopSidebarClickable {
                            onFilter(ThreadFilter.All)
                            if (onScopedProject != null) onScopedProject(null) else onProject(null)
                        }
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
    }
}

/* ---------- Chips ---------- */

@Composable
internal fun ThreadFilterChips(
    filter: ThreadFilter,
    counts: Map<ThreadFilter, Int>,
    projects: List<Project>,
    project: Project?,
    onFilter: (ThreadFilter) -> Unit,
    onProject: (String?) -> Unit,
    tabletChrome: Boolean = false,
    groupByProjectFolder: Boolean = false,
    onToggleGroupByProjectFolder: (() -> Unit)? = null,
    scopedProjects: List<ScopedProjectChoice>? = null,
    selectedScopedProjectKey: String? = null,
    onScopedProject: ((String?) -> Unit)? = null,
) {
    val c = Tf.colors
    var projectsOpen by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val pillState = rememberSlidingPillIndicatorState<ThreadFilter>()
    val latestFilter = rememberUpdatedState(filter)
    val latestOnFilter = rememberUpdatedState(onFilter)
    val onSelectAll = remember { { latestOnFilter.value(ThreadFilter.All) } }
    val onToggleNeedsYou = remember {
        {
            latestOnFilter.value(
                if (latestFilter.value == ThreadFilter.NeedsYou) ThreadFilter.All else ThreadFilter.NeedsYou,
            )
        }
    }
    val onToggleWorking = remember {
        {
            latestOnFilter.value(
                if (latestFilter.value == ThreadFilter.Working) ThreadFilter.All else ThreadFilter.Working,
            )
        }
    }
    val onOpenProjects = remember { { projectsOpen = true } }
    val allPillModifier = remember(pillState) { Modifier.slidingPillItem(pillState, ThreadFilter.All) }
    val needsYouPillModifier = remember(pillState) { Modifier.slidingPillItem(pillState, ThreadFilter.NeedsYou) }
    val workingPillModifier = remember(pillState) { Modifier.slidingPillItem(pillState, ThreadFilter.Working) }
    Row(Modifier.fillMaxWidth()
        .then(if (tabletChrome && !c.hasBackdrop) Modifier.scrollEdgeFades(scroll, c.bg, ChipFadeWidth) else Modifier)
        .horizontalScroll(scroll)
        .then(if (tabletChrome) Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp)
            else Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 6.dp))
        .slidingPillIndicator(pillState, filter, c.text),
        horizontalArrangement = Arrangement.spacedBy(if (tabletChrome) 5.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        TfChip(tr("All", "全部"), onSelectAll, allPillModifier, selected = filter == ThreadFilter.All, count = counts[ThreadFilter.All], dense = true, drawSelectedContainer = false)
        TfChip(tr("Needs you", "需要处理"), onToggleNeedsYou, needsYouPillModifier, selected = filter == ThreadFilter.NeedsYou,
            count = counts[ThreadFilter.NeedsYou], leading = { StatusDot(c.amber) }, dense = true, drawSelectedContainer = false)
        TfChip(tr("Working", "处理中"), onToggleWorking, workingPillModifier, selected = filter == ThreadFilter.Working,
            count = counts[ThreadFilter.Working], leading = { StatusDot(c.blue) }, dense = true, drawSelectedContainer = false)
        if (scopedProjects != null && onScopedProject != null) {
            if (scopedProjects.isNotEmpty()) Box {
                val activeScoped = scopedProjects.firstOrNull { it.key == selectedScopedProjectKey }
                TfChip(
                    activeScoped?.displayLabel ?: tr("Project", "项目"),
                    onOpenProjects,
                    selected = activeScoped != null,
                    trailing = { Icon(TfIcons.ChevronDown, null, Modifier.size(14.dp)) },
                    dense = true,
                )
                TfDropdownMenu(projectsOpen, { projectsOpen = false }) {
                    DropdownMenuItem(text = { Text(tr("All projects", "全部项目")) }, onClick = { onScopedProject(null); projectsOpen = false })
                    scopedProjects.forEach { item ->
                        DropdownMenuItem(
                            text = { Text(item.displayLabel) },
                            leadingIcon = { ProjectTile(item.project.title, size = 22.dp, key = item.project.id) },
                            onClick = { onScopedProject(item.key); projectsOpen = false },
                        )
                    }
                }
            }
        } else if (projects.isNotEmpty()) Box {
            TfChip(project?.title ?: tr("Project", "项目"), onOpenProjects, selected = project != null,
                trailing = { Icon(TfIcons.ChevronDown, null, Modifier.size(14.dp)) }, dense = true)
            TfDropdownMenu(projectsOpen, { projectsOpen = false }) {
                DropdownMenuItem(text = { Text(tr("All projects", "全部项目")) }, onClick = { onProject(null); projectsOpen = false })
                projects.forEach { item ->
                    DropdownMenuItem(text = { Text(item.title) }, leadingIcon = { ProjectTile(item.title, size = 22.dp, key = item.id) },
                        onClick = { onProject(item.id); projectsOpen = false })
                }
            }
        }
        if (onToggleGroupByProjectFolder != null) {
            TfChip(
                tr("Group by project folder", "按项目文件夹分组"),
                onToggleGroupByProjectFolder,
                selected = groupByProjectFolder,
                leading = { Icon(TfIcons.Folder, null, Modifier.size(16.dp)) },
                dense = true,
            )
        }
    }
}

private val ChipFadeWidth = 16.dp

/* ---------- Sections ---------- */

@Composable
private fun shelfDisplayTitle(title: String): String = when (title) {
    "Drafts" -> tr("Drafts", "草稿")
    "Needs you" -> tr("Needs you", "需要处理")
    "Pinned" -> tr("Pinned", "已置顶")
    "Working" -> tr("Working", "处理中")
    "Unread" -> tr("Unread", "未读")
    "Recent" -> tr("Recent", "最近")
    "Snoozed" -> tr("Snoozed", "已延后")
    "Settled" -> tr("Settled", "已结束")
    "Archived" -> tr("Archived", "已归档")
    else -> title
}

/** Uppercase section label; tapping folds the section. Count + chevron only appear while folded. */
@Composable
internal fun ShelfLabel(
    title: String,
    count: Int,
    open: Boolean,
    dot: Color?,
    unreadCount: Int = 0,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    toggle: () -> Unit,
) {
    val c = Tf.colors
    val displayTitle = shelfDisplayTitle(title)
    val shelfDescription = tr("$title shelf", "${displayTitle}分组")
    val expandedState = if (open) tr("Expanded", "已展开") else tr("Collapsed", "已折叠")
    Row(modifier.fillMaxWidth().focusRing().handPointer(enabled).clickable(enabled = enabled, onClick = toggle).semantics { contentDescription = shelfDescription; stateDescription = expandedState; heading() }
        .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionLabel(displayTitle, dot = dot)
            if (unreadCount > 0) ShelfUnreadBadge(unreadCount)
            HorizontalDivider(
                modifier = Modifier.weight(1f),
                thickness = 0.75.dp,
                color = c.line.copy(alpha = if (c.isDark) 0.65f else 0.80f),
            )
        }
        if (!open) {
            RollingNumberText(count, style = TrefoilType.section, color = c.muted)
            Icon(TfIcons.ChevronRight, null, Modifier.padding(start = 4.dp).size(16.dp), tint = c.muted)
        }
    }
}

/** Compact project folder header (modeled after official T3 Code `SidebarProjectFolderHeader`). */
@Composable
internal fun ProjectFolderHeader(
    title: String,
    machineSuffix: String?,
    count: Int,
    open: Boolean,
    dot: Color?,
    enabled: Boolean = true,
    onToggle: () -> Unit,
    onCreate: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val desktop = LocalDesktopWindowChrome.current != null
    val targetRotation = if (open) 90f else 0f
    val arrowRotation = if (animationsOff) null else animateFloatAsState(
        targetValue = targetRotation,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "projectFolderArrow",
    )
    val expandedState = if (open) tr("Expanded", "已展开") else tr("Collapsed", "已折叠")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (hovered) c.s2.copy(alpha = 0.6f) else Color.Transparent)
            .then(if (desktop) Modifier else Modifier.hoverable(hover))
            .focusRing(RoundedCornerShape(8.dp))
            .handPointer(enabled)
            .then(
                if (desktop) Modifier.desktopSidebarClickable(
                    enabled = enabled, hoverColor = Color.Transparent, interactionSource = hover, onClick = onToggle,
                ) else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onToggle),
            )
            .semantics {
                contentDescription = if (machineSuffix != null) "$title ($machineSuffix)" else title
                stateDescription = expandedState
                heading()
            }
            .padding(start = 6.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
            .testTag("project-folder-header"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            TfIcons.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(13.dp).graphicsLayer { rotationZ = arrowRotation?.value ?: targetRotation },
            tint = c.muted.copy(alpha = 0.8f),
        )
        Icon(
            TfIcons.Folder,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = if (open) c.text.copy(alpha = 0.78f) else c.muted,
        )
        Text(
            title,
            modifier = Modifier.weight(1f, fill = false),
            style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
            color = c.text.copy(alpha = if (open) 0.92f else 0.78f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!machineSuffix.isNullOrBlank()) {
            Text(
                "· $machineSuffix",
                style = TrefoilType.meta.copy(fontSize = 11.sp),
                color = c.muted.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.weight(1f))
        if (hovered && onCreate != null) {
            TfIconButton(
                TfIcons.Plus,
                tr("New thread", "新建对话"),
                onCreate,
                Modifier.size(22.dp),
                iconSize = 13.dp,
                tint = c.muted,
                tooltip = tr("New thread", "新建对话"),
            )
        } else if (!open) {
            if (dot != null) {
                StatusDot(dot, size = 6.dp)
            }
            RollingNumberText(count, style = TrefoilType.meta.copy(fontSize = 11.5.sp), color = c.muted)
        }
    }
}

/** Settled / Archived: one quiet row with a count that expands in place. */
@Composable
internal fun FoldedShelfRow(
    title: String,
    count: Int?,
    open: Boolean,
    toggle: () -> Unit,
    enabled: Boolean = true,
    loading: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val displayTitle = shelfDisplayTitle(title)
    val shelfDescription = tr("$title shelf", "${displayTitle}分组")
    val expandedState = if (open) tr("Expanded", "已展开") else tr("Collapsed", "已折叠")
    val animationsOff = rememberAnimationsOff()
    val targetAngle = if (open) 90f else 0f
    val angleState = if (animationsOff) null else animateFloatAsState(
        targetValue = targetAngle,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "fold",
    )
    Row(modifier.fillMaxWidth().focusRing().handPointer(enabled).clickable(enabled = enabled, onClick = toggle).semantics { contentDescription = shelfDescription; stateDescription = expandedState }
        .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(if (title == "Archived") TfIcons.Archive else TfIcons.Settled, null, Modifier.size(18.dp), tint = c.muted)
        Text(displayTitle, fontFamily = TrefoilType.uiFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = c.muted)
        if (loading) {
            Md3MorphingLoadingIndicator(size = 14.dp, color = c.accent)
        } else if (count != null) {
            RollingNumberText(
                value = count,
                style = LocalTextStyle.current.copy(fontFamily = TrefoilType.uiFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp),
                color = c.muted.copy(alpha = .72f),
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 0.75.dp,
            color = c.line.copy(alpha = if (c.isDark) 0.45f else 0.62f),
        )
        Icon(
            TfIcons.ChevronRight,
            null,
            Modifier.size(18.dp).graphicsLayer { rotationZ = angleState?.value ?: targetAngle },
            tint = c.muted,
        )
    }
}

/** Inline status/action row shown inside an expanded on-demand Archived shelf (loading, error retry, or empty). */
@Composable
internal fun ArchivedShelfStatusRow(
    loading: Boolean,
    error: String?,
    empty: Boolean,
    filtered: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when {
            loading -> {
                Md3MorphingLoadingIndicator(size = 16.dp, color = c.accent)
                Text(
                    tr("Loading archived threads…", "正在加载已归档对话…"),
                    style = TrefoilType.meta,
                    color = c.muted,
                    modifier = Modifier.weight(1f),
                )
            }
            error != null -> {
                Text(
                    tr("Could not load archived threads.", "无法加载已归档对话。"),
                    style = TrefoilType.meta,
                    color = c.red,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    tr("Retry", "重试"),
                    style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                    color = c.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .handPointer()
                        .clickable(onClick = onRefresh)
                        .heightIn(min = 32.dp)
                        .wrapContentHeight(Alignment.CenterVertically)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            empty -> {
                Text(
                    if (filtered) tr("No matching archived threads", "没有匹配的已归档对话")
                    else tr("No archived threads", "暂无已归档对话"),
                    style = TrefoilType.meta,
                    color = c.muted,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    tr("Refresh", "刷新"),
                    style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                    color = c.muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .handPointer()
                        .clickable(onClick = onRefresh)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * End of the Settled shelf when a slim shell left older settled threads out: reads the next page, shows progress
 * while it loads and offers a retry after a failure. [unloaded] older threads are still on the server.
 */
@Composable
internal fun LoadOlderThreadsRow(
    unloaded: Int,
    status: OlderSettledStatus,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    load: () -> Unit,
) {
    val c = Tf.colors
    val loading = status == OlderSettledStatus.Loading
    val label = when {
        status == OlderSettledStatus.Failed -> tr("Couldn't load older threads. Retry", "加载失败，点击重试")
        loading -> tr("Loading older threads…", "正在加载…")
        else -> tr("Load older threads", "加载更早的对话")
    }
    val rowDescription = if (unloaded > 0 && !loading) tr("$label, $unloaded more", "$label，还有 $unloaded 条") else label
    Row(modifier.fillMaxWidth().focusRing().handPointer(enabled && !loading).clickable(enabled = enabled && !loading, role = Role.Button, onClick = load)
        .semantics { contentDescription = rowDescription }
        .padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (loading) Md3MorphingLoadingIndicator(size = 16.dp)
        else Icon(TfIcons.ChevronRight, null, Modifier.size(16.dp).rotate(90f), tint = if (enabled) c.accent else c.muted)
        Text(label, fontFamily = TrefoilType.uiFontFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp,
            color = if (status == OlderSettledStatus.Failed) c.red else if (enabled && !loading) c.accent else c.muted, modifier = Modifier.weight(1f))
        if (unloaded > 0 && !loading) RollingNumberText(
            value = unloaded,
            style = LocalTextStyle.current.copy(fontFamily = TrefoilType.uiFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp),
            color = c.muted.copy(alpha = .72f),
        )
    }
}

/* ---------- Rows ---------- */

/**
 * What the right side of a row shows: spinner for work, a muted spinner while the agent waits on work it started
 * (subagents, awaited background tasks, another thread), dots for done/error, otherwise just time.
 */
internal enum class RowMark { None, Working, Waiting, Done, Error }

/**
 * Work the thread still waits on although its own turn may have finished: T3 parks such a thread at "Waiting"
 * (never Completed) while background work holds completion or the run is blocked on another thread.
 */
internal fun threadAwaitsWork(thread: ThreadSummary): Boolean =
    thread.completionHeldBackgroundWork && thread.status != "failed" ||
        thread.blockedOnThreadWait == true && (thread.activityRunStatus ?: thread.status).lowercase(java.util.Locale.ROOT) in WorkingRunStatuses

private val GroupShapeAll = RoundedCornerShape(12.dp)
private val GroupShapeTop = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
private val GroupShapeBottom = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
private val GroupShapeNone = RoundedCornerShape(0.dp)
private val GroupHeadingShape = RoundedCornerShape(10.dp)
private val SelectedBarShape = RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp)
private val SkeletonTileShape = RoundedCornerShape(12.dp)
private val SkeletonBarShape = RoundedCornerShape(4.dp)

/** Shared 1Hz clock provided by [ThreadList] only while at least one visible active row is within its first 60s. */
internal val LocalSharedSecondClock = compositionLocalOf<State<Long>?> { null }

/** Narrow immutable slice of [ClientState] needed to render a thread row without subscribing to streaming message updates. */
@Immutable
internal data class ThreadRowEnv(
    val environmentId: String?,
    val connection: ConnectionStatus,
    val canWriteThreads: Boolean,
    val busy: Boolean,
    val threadActionsConfigured: Boolean,
    val providers: List<ProviderInstance>,
    val sidebarThreadGroupTint: Boolean,
    val hostPressure: HostPressure? = null,
) {
    val providersById: Map<String, ProviderInstance> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (providers.isEmpty()) emptyMap() else providers.associateBy { it.instanceId }
    }
    val enabledDriverCounts: Map<String, Int> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (providers.isEmpty()) emptyMap()
        else buildMap {
            for (p in providers) {
                if (p.enabled) put(p.driver, (get(p.driver) ?: 0) + 1)
            }
        }
    }
    val allDriverCounts: Map<String, Int> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (providers.isEmpty()) emptyMap()
        else buildMap {
            for (p in providers) {
                put(p.driver, (get(p.driver) ?: 0) + 1)
            }
        }
    }
}

@Immutable
internal class ThreadRowStyles(
    val meta: androidx.compose.ui.text.TextStyle,
    val metaMedium: androidx.compose.ui.text.TextStyle,
    val desktopMeta: androidx.compose.ui.text.TextStyle,
    val desktopProject: androidx.compose.ui.text.TextStyle,
    val desktopTitleRegular: androidx.compose.ui.text.TextStyle,
    val desktopTitleEmphasized: androidx.compose.ui.text.TextStyle,
    val phoneTitleRegular: androidx.compose.ui.text.TextStyle,
    val phoneTitleEmphasized: androidx.compose.ui.text.TextStyle,
)

internal val LocalThreadRowStyles = staticCompositionLocalOf<ThreadRowStyles?> { null }

/** Lightweight getter indicating whether the enclosing thread list is currently scrolling. */
internal val LocalThreadListScrolling = staticCompositionLocalOf<(() -> Boolean)?> { null }

/**
 * List-level hover-card gate for desktop sidebar scrolling.
 *
 * Wheel scrolling moves new rows under a stationary cursor and synthesizes
 * `PointerEventType.Enter` on them; a row-local suppression flag cannot survive that.
 * Only a real pointer displacement (> 2px) or pointer exit clears [suppressedByScroll].
 */
@Stable
internal class ThreadListHoverGate {
    var suppressedByScroll by mutableStateOf(false)
    var lastMoveX: Float = Float.NaN
    var lastMoveY: Float = Float.NaN
}

internal val LocalThreadListHoverGate = staticCompositionLocalOf<ThreadListHoverGate?> { null }

@Composable
internal fun rememberThreadRowStyles(): ThreadRowStyles {
    val metaBase = TrefoilType.meta
    val rowTitleBase = TrefoilType.rowTitle
    return remember(metaBase, rowTitleBase) {
        val meta = metaBase.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
        ThreadRowStyles(
            meta = meta,
            metaMedium = meta.copy(fontWeight = FontWeight.Medium),
            desktopMeta = metaBase.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
            desktopProject = metaBase.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
            desktopTitleRegular = rowTitleBase.copy(fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
            desktopTitleEmphasized = rowTitleBase.copy(fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
            phoneTitleRegular = rowTitleBase.copy(fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
            phoneTitleEmphasized = rowTitleBase.copy(fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold),
        )
    }
}

/** Zero-Sequence first non-blank trimmed line extraction for hot list rows. */
private fun firstNonBlankLine(text: String): String? {
    var start = 0
    val len = text.length
    while (start <= len) {
        val end = text.indexOf('\n', start).let { if (it < 0) len else it }
        var a = start
        var b = end
        while (a < b && text[a].isWhitespace()) a++
        while (b > a && text[b - 1].isWhitespace()) b--
        if (a < b) return text.substring(a, b)
        if (end == len) break
        start = end + 1
    }
    return null
}

internal fun ClientState.toThreadRowEnv(): ThreadRowEnv = ThreadRowEnv(
    environmentId = environment?.id,
    connection = connection,
    canWriteThreads = canWriteThreads,
    busy = busy,
    threadActionsConfigured = threadActionsConfigured,
    providers = providers,
    sidebarThreadGroupTint = serverSettings.sidebarThreadGroupTint,
    hostPressure = null,
)

private fun hostPressureThreadNote(env: ThreadRowEnv, threadId: String): String? {
    if (env.connection != ConnectionStatus.Connected) return null
    val pressure = env.hostPressure ?: return null
    val agent = pressure.culprit(threadId) ?: return null
    return hostPressureThreadNote(pressure, agent)
}

internal fun threadRowMarkFor(thread: ThreadSummary, indicator: ThreadIndicator): RowMark = when (indicator.kind) {
    "working" -> RowMark.Working
    "error" -> RowMark.Error
    "waiting" -> if (threadAwaitsWork(thread)) RowMark.Waiting else doneMark(thread)
    "ready" -> doneMark(thread)
    else -> RowMark.None
}

internal fun threadRowMark(thread: ThreadSummary, connection: ConnectionStatus = ConnectionStatus.Connected): RowMark =
    threadRowMarkFor(thread, threadIndicator(thread, connection))

/** The done dot means unread (T3 "Completed" pill). Where the server records no visits (older ones) every finished thread keeps it. */
private fun doneMark(thread: ThreadSummary) = when {
    thread.tracksVisits -> if (thread.hasUnseenCompletion()) RowMark.Done else RowMark.None
    thread.latestRunCompletedAt != null || thread.status.equals("completed", ignoreCase = true) -> RowMark.Done
    else -> RowMark.None
}

/** Right-aligned row time: work duration while working, otherwise time since the last update. */
internal fun threadRowTime(thread: ThreadSummary, now: Long, connection: ConnectionStatus = ConnectionStatus.Connected): String {
    if (threadIndicator(thread, connection).kind == "working") threadWorkStartedAtMillis(thread)?.let { return formatWorkDuration(now - it) }
    return relativeThreadTime(thread.updatedAt ?: thread.latestRunCompletedAt ?: thread.createdAt, now)
}

private fun formatThreadRowTime(
    indicatorKind: String,
    workStartedMillis: Long?,
    updatedMillis: Long?,
    now: Long,
): String {
    if (indicatorKind == "working" && workStartedMillis != null) {
        return formatWorkDuration(now - workStartedMillis)
    }
    return relativeThreadTimeMillis(updatedMillis ?: 0L, now)
}

private fun formatThreadStatusLabel(
    indicator: ThreadIndicator,
    statusAnchorMillis: Long?,
    now: Long,
): String {
    if (indicator.kind == "ready") return ""
    val elapsed = statusAnchorMillis?.let { " ${formatWorkDuration(now - it)}" }.orEmpty()
    return indicator.label + elapsed
}

private fun nextWorkDurationTickDelay(now: Long, anchorMillis: Long): Long {
    val elapsed = (now - anchorMillis).coerceAtLeast(0L)
    return if (elapsed < 60_000L) (1_000L - (elapsed % 1_000L)).coerceAtLeast(1L)
    else (60_000L - (elapsed % 60_000L)).coerceAtLeast(1L)
}

/** Backwards-compatible overload delegating to the narrow [ThreadRowEnv] implementation. */
@Composable
internal fun ThreadRow(
    state: ClientState, thread: ThreadSummary, project: Project?, now: Long, selected: Boolean,
    onAction: (ThreadTarget, ThreadAction, String?) -> Unit, replyDraft: ComposerDraft? = null, tabletChrome: Boolean = false,
    outline: ThreadGroupRow? = null,
    selectionMode: Boolean = false, checked: Boolean = false, selectable: Boolean = true,
    unread: Boolean = false, inRecentShelf: Boolean = false, onMarkRead: (() -> Unit)? = null,
    onEditGroup: ((ThreadGroupRow) -> Unit)? = null,
    swipes: SwipeActions = SwipeActions(),
    groupMenu: (@Composable () -> Unit)? = null,
    onLongPressSelect: (() -> Unit)? = null,
    select: () -> Unit,
) {
    val env = remember(
        state.environment?.id,
        state.connection,
        state.canWriteThreads,
        state.busy,
        state.threadActionsConfigured,
        state.providers,
        state.serverSettings.sidebarThreadGroupTint,
        state.hostPressure,
    ) { state.toThreadRowEnv() }
    val clockState = rememberUpdatedState(now)
    val latestState = rememberUpdatedState(state)
    val readMenuState = remember { { latestState.value } }
    val latestMarkRead = rememberUpdatedState(onMarkRead)
    val stableMarkRead = remember { { _: ThreadSummary -> latestMarkRead.value?.invoke() ?: Unit } }
    val latestSelect = rememberUpdatedState(select)
    val stableSelect = remember { { _: ThreadSummary -> latestSelect.value.invoke() } }
    CompositionLocalProvider(LocalFixedClock provides now) {
        ThreadRow(
            env = env,
            thread = thread,
            project = project,
            minuteClock = clockState,
            selected = selected,
            onAction = onAction,
            readMenuState = readMenuState,
            replyDraft = replyDraft,
            tabletChrome = tabletChrome,
            outline = outline,
            selectionMode = selectionMode,
            checked = checked,
            selectable = selectable,
            unread = unread,
            inRecentShelf = inRecentShelf,
            canMarkRead = onMarkRead != null,
            onMarkRead = stableMarkRead,
            canEditGroup = onEditGroup != null,
            onEditGroup = onEditGroup,
            swipes = swipes,
            groupMenu = groupMenu,
            onLongPressSelect = onLongPressSelect,
            onSelect = stableSelect,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ThreadRow(
    env: ThreadRowEnv,
    thread: ThreadSummary,
    project: Project?,
    minuteClock: State<Long>,
    selected: Boolean,
    onAction: (ThreadTarget, ThreadAction, String?) -> Unit,
    readMenuState: () -> ClientState,
    replyDraft: ComposerDraft? = null,
    tabletChrome: Boolean = false,
    outline: ThreadGroupRow? = null,
    selectionMode: Boolean = false,
    checked: Boolean = false,
    selectable: Boolean = true,
    unread: Boolean = false,
    inRecentShelf: Boolean = false,
    justMovedToRecent: Boolean = false,
    canMarkRead: Boolean = false,
    onMarkRead: ((ThreadSummary) -> Unit)? = null,
    onMarkReadInEnv: ((environmentId: String?, thread: ThreadSummary) -> Unit)? = null,
    canEditGroup: Boolean = false,
    onEditGroup: ((ThreadGroupRow) -> Unit)? = null,
    machineBadgeName: String? = null,
    machineBadgeIsSsh: Boolean = false,
    machineSwitching: Boolean = false,
    actionsMenuEnabled: State<Boolean>? = null,
    desktopRow: Boolean = tabletChrome && LocalDesktopWindowChrome.current != null,
    swipes: SwipeActions = SwipeActions(),
    groupMenu: (@Composable () -> Unit)? = null,
    onLongPressSelect: (() -> Unit)? = null,
    pressureNote: String? = null,
    modifier: Modifier = Modifier,
    onSelect: (ThreadSummary) -> Unit,
    onSelectInEnv: ((environmentId: String?, thread: ThreadSummary) -> Unit)? = null,
) {
    LocalRecompositionProbe.current?.invoke("ThreadRow")
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val indicator = remember(thread, env.connection) { threadIndicator(thread, env.connection) }
    val mark = remember(thread, indicator) { threadRowMarkFor(thread, indicator) }
    val serverAnchorMillis = remember(thread, indicator.kind) {
        when (indicator.kind) {
            "working" -> threadWorkStartedAtMillis(thread)
            "waiting" -> validThreadInstant(thread.latestRunCompletedAt)
            else -> null
        }
    }
    val statusAnchorMillis = rememberLiveWorkStart(
        env.environmentId, thread.id, if (indicator.kind == "working") thread.activeRunId else null, serverAnchorMillis,
    )
    val rowTimeAnchorMillis = remember(thread.updatedAt, thread.latestRunCompletedAt, thread.createdAt) {
        validThreadInstant(thread.updatedAt ?: thread.latestRunCompletedAt ?: thread.createdAt)
    }
    val resolvedPressureNote = pressureNote ?: remember(env.connection, env.hostPressure, thread.id) {
        hostPressureThreadNote(env, thread.id)
    }
    val title = thread.title.ifBlank { tr("Untitled conversation", "未命名对话") }
    val compact = LocalCompactHeight.current
    var menu by remember { mutableStateOf(false) }
    var menuMounted by remember(env.environmentId, thread.id) { mutableStateOf(false) }
    var menuOffset by remember { mutableStateOf(RowMenuOffset) }
    fun menuAvailable() = env.environmentId != null && !selectionMode && actionsMenuEnabled?.value != false
    val hover = if (tabletChrome && !desktopRow) remember { MutableInteractionSource() } else null
    val hoverState = hover?.collectIsHoveredAsState()
    val desktopPointer = if (desktopRow) remember(thread.id) { DesktopRowPointerState() } else null
    // The desktop background and hover card observe pointer changes in their own scopes.
    val hovered = hoverState?.value == true
    val dismissHoverCard = if (desktopRow) remember(thread.id) { mutableStateOf(false) } else null
    val listScrolling = if (desktopRow) LocalThreadListScrolling.current else null
    val density = LocalDensity.current
    fun openMenu(offset: DpOffset = RowMenuOffset) {
        if (!menuAvailable()) return
        menuOffset = offset
        menuMounted = true
        menu = true
    }
    val edgeInset = if (tabletChrome) 4.dp else 8.dp
    val startInset = if (outline != null) (if (tabletChrome) 22.dp else 28.dp) else edgeInset
    val lineX = if (tabletChrome) 16.dp else 22.dp
    val groupColorSpec = remember(outline?.icon) { threadGroupColorSpec(threadGroupIconColor(outline?.icon)) }
    val groupLineColor = groupColorSpec?.line(c.isDark) ?: c.line
    val groupTintColor = if (outline != null && (LocalClientAppearance.current.sidebarThreadGroupTint ?: env.sidebarThreadGroupTint) && groupColorSpec != null) {
        groupColorSpec.tint(c.isDark)
    } else {
        Color.Transparent
    }
    val groupContainerShape = when {
        outline == null || groupTintColor == Color.Transparent -> GroupShapeNone
        outline.heading != null && outline.isLast -> GroupShapeAll
        outline.heading != null -> GroupShapeTop
        outline.isLast -> GroupShapeBottom
        else -> GroupShapeNone
    }
    val tintOuterPad = if (groupTintColor != Color.Transparent) edgeInset else 0.dp
    Column(
        modifier
            .fillMaxWidth()
            .then(
                if (groupTintColor != Color.Transparent) {
                    Modifier
                        .padding(
                            start = tintOuterPad,
                            end = tintOuterPad,
                            top = if (outline?.heading != null) 4.dp else 0.dp,
                            bottom = if (outline?.isLast == true) 4.dp else 0.dp,
                        )
                        .background(groupTintColor, groupContainerShape)
                } else {
                    Modifier
                },
            ),
    ) {
        outline?.heading?.let { headingText ->
            val canEdit = canEditGroup && onEditGroup != null && !selectionMode && env.connection == ConnectionStatus.Connected && env.canWriteThreads
            val headingColor = groupColorSpec?.foreground(c.isDark) ?: c.text
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("thread-group-heading-${outline.groupId}")
                    .then(
                        if (canEdit) {
                            Modifier
                                .clip(GroupHeadingShape)
                                .focusRing(GroupHeadingShape)
                                .handPointer()
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = tr("Edit group ${outline.groupName}", "编辑分组 ${outline.groupName}"),
                                ) { onEditGroup(outline) }
                        } else {
                            Modifier
                        },
                    )
                    .padding(
                        start = (if (tabletChrome) 14.dp else 20.dp) - tintOuterPad,
                        end = (if (tabletChrome) 14.dp else 20.dp) - tintOuterPad,
                        top = if (compact) 8.dp else 10.dp,
                        bottom = 6.dp,
                    )
                    .semantics { heading() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (outline.icon != null) {
                    ThreadGroupIconView(
                        icon = outline.icon,
                        size = 18.dp,
                        modifier = Modifier.testTag("thread-group-icon-${outline.groupId}"),
                    )
                }
                val groupHeadingStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium)
                if (outline.groupName.isNotEmpty() && outline.memberCount > 0 && headingText == "${outline.groupName}  ·  ${outline.memberCount}") {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clearAndSetSemantics {
                                text = AnnotatedString(headingText)
                                contentDescription = headingText
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            outline.groupName,
                            modifier = Modifier.weight(1f, fill = false),
                            style = groupHeadingStyle,
                            color = headingColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        RollingNumberText(
                            value = outline.memberCount,
                            style = groupHeadingStyle,
                            color = headingColor,
                            prefix = "  ·  ",
                        )
                    }
                } else {
                    Text(
                        headingText,
                        modifier = Modifier.weight(1f),
                        style = groupHeadingStyle,
                        color = headingColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (canEdit) {
                    Icon(
                        TfIcons.PenLine,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = headingColor.copy(alpha = 0.55f),
                    )
                }
                if (groupMenu != null) {
                    Box(Modifier.padding(start = 2.dp)) { groupMenu() }
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().then(
                if (outline != null) {
                    Modifier.drawWithCache {
                        val strokeWidth = 1.dp.toPx()
                        val x = (lineX - tintOuterPad).toPx() + strokeWidth / 2f
                        val start = Offset(x, 0f)
                        val end = Offset(x, size.height)
                        onDrawBehind {
                            drawLine(color = groupLineColor, start = start, end = end, strokeWidth = strokeWidth)
                        }
                    }
                } else Modifier,
            ),
        ) {
            val isChineseRow = isChineseLocale()
            val actionLabel = remember(thread.title, isChineseRow) {
                if (isChineseRow) "${thread.title} 的对话操作" else "Thread actions for ${thread.title}"
            }
            val openLabel = if (selectionMode) {
                if (checked) tr("Deselect thread", "取消选择对话") else tr("Select thread", "选择对话")
            } else {
                tr("Open thread", "打开对话")
            }
            val actionsLabel = tr("Thread actions", "对话操作")
            val rowEnabled = !selectionMode || selectable
            val targetRowBg = when {
                desktopRow -> Color.Transparent
                selectionMode && checked -> c.accent.copy(alpha = 0.12f)
                !selectionMode && selected -> c.s2
                hovered && rowEnabled -> c.s2.copy(alpha = .55f)
                else -> Color.Transparent
            }
            val rowBgState = if (desktopRow || animationsOff) null else {
                var hadRowBgTransition by remember { mutableStateOf(false) }
                if (selected || hovered || selectionMode) hadRowBgTransition = true
                if (!hadRowBgTransition) null else animateColorAsState(
                    targetValue = targetRowBg,
                    animationSpec = tween(120),
                    label = "threadRowBg",
                )
            }
            val tabletRow = tabletChrome && !desktopRow
            val compactTabletRow = tabletRow && compact
            val rowGap = if (tabletChrome) 8.dp else 10.dp
            val tile = rowTileMetrics(compact, tabletRow)
            val preview = remember(thread.latestMessage) { firstNonBlankLine(thread.latestMessage) }
            val needs = indicator.kind in NeedsYouIndicatorKinds
            val draftLine = remember(replyDraft, selected) { replyDraft?.takeIf { !selected }?.let(::draftFirstLine) }
            val providerStack = remember(
                thread.providerInstanceId,
                thread.modelInstanceId,
                thread.providerInstanceHistory,
                env.providers,
            ) { threadProviders(thread, env.providersById) }
            val rowStyles = LocalThreadRowStyles.current ?: rememberThreadRowStyles()
            val metaStyle = rowStyles.meta
            val projectLabel = project?.title?.takeIf { !compactTabletRow && it.isNotBlank() }
            val branchLabel = thread.branch?.takeIf { !compactTabletRow && it.isNotBlank() }
            val moveGlowAnim = if (!animationsOff && justMovedToRecent) {
                val glowAnim = remember { Animatable(1f) }
                LaunchedEffect(justMovedToRecent, thread.id) {
                    glowAnim.snapTo(1f)
                    glowAnim.animateTo(0f, tween(durationMillis = 620, easing = FastOutSlowInEasing))
                }
                glowAnim
            } else null

            // Changing the primary machine changes secondary-click and accessibility actions.
            // Read that state in the input wrapper so unchanged row visuals can be skipped.
            val rowBody: @Composable BoxScope.() -> Unit = {
                val rowInsets = Modifier.padding(
                    start = (startInset - tintOuterPad).coerceAtLeast(0.dp),
                    end = (edgeInset - tintOuterPad).coerceAtLeast(0.dp),
                )
                if (desktopPointer != null) {
                    DesktopThreadHighlight(
                        pointer = desktopPointer,
                        enabled = rowEnabled,
                        selected = selected && !selectionMode,
                        checked = selectionMode && checked,
                        animationsOff = animationsOff,
                        modifier = Modifier.matchParentSize().then(rowInsets),
                    )
                }
                val underlay = if (desktopRow && moveGlowAnim == null) Modifier else Modifier.drawWithCache {
                    val cornerRadius = CornerRadius(10.dp.toPx())
                    val stroke = Stroke(width = 1.dp.toPx())
                    onDrawBehind {
                        val bg = rowBgState?.value ?: targetRowBg
                        if (bg.alpha > 0f) drawRoundRect(color = bg, cornerRadius = cornerRadius)
                        val glow = moveGlowAnim?.value ?: 0f
                        if (glow > 0.01f) {
                            drawRoundRect(color = c.accent.copy(alpha = 0.16f * glow), cornerRadius = cornerRadius)
                            drawRoundRect(
                                color = c.accent.copy(alpha = 0.55f * glow),
                                cornerRadius = cornerRadius,
                                style = stroke,
                            )
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(rowInsets)
                        .then(underlay)
                        .padding(horizontal = 10.dp, vertical = tile.padding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    var hadSelectionMode by remember { mutableStateOf(selectionMode) }
                    if (selectionMode) hadSelectionMode = true
                    if (hadSelectionMode || selectionMode) {
                        AnimatedVisibility(
                            visible = selectionMode,
                            enter = if (animationsOff) EnterTransition.None
                            else expandHorizontally(
                                animationSpec = TfMotion.ComposerStageSizeSpring,
                                expandFrom = Alignment.Start,
                            ) + fadeIn(TfMotion.ComposerStageFloatSpring),
                            exit = if (animationsOff) ExitTransition.None
                            else shrinkHorizontally(
                                animationSpec = TfMotion.ComposerStageSizeSpring,
                                shrinkTowards = Alignment.Start,
                            ) + fadeOut(tween(90)),
                        ) {
                            SelectionMark(
                                checked = checked,
                                size = 24.dp,
                                modifier = Modifier.padding(end = rowGap),
                            )
                        }
                    }
                    if (desktopRow) {
                        // Official T3 desktop-inspired airy layout:
                        // Line 1: mini 16dp project badge + project name (+ pin) on left, crisp status/time on right.
                        // Line 2: full-width unobstructed conversation title.
                        // Line 3: quiet borderless machine/branch/status meta on left, single clean provider icon on right.
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ThreadAvatarTile(
                                        environmentId = env.environmentId,
                                        threadId = thread.id,
                                        fallbackTitle = project?.title ?: "?",
                                        size = 16.dp,
                                        key = project?.id ?: thread.projectId,
                                        capFontScale = true,
                                    )
                                    if (projectLabel != null) {
                                        Text(
                                            projectLabel,
                                            Modifier.weight(1f, fill = false),
                                            style = rowStyles.desktopProject,
                                            color = c.muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                RowSnoozeBadge(thread.snoozedUntil, minuteClock)
                                resolvedPressureNote?.let { HostPressureRowIcon(it) }
                                RowTime(
                                    indicator = indicator,
                                    mark = mark,
                                    statusAnchorMillis = statusAnchorMillis,
                                    rowTimeAnchorMillis = rowTimeAnchorMillis,
                                    minuteClock = minuteClock,
                                    unread = unread,
                                    hideDoneDot = inRecentShelf && !unread,
                                    unseenCompletion = thread.hasUnseenCompletion(),
                                    switching = machineSwitching,
                                )
                            }
                            Text(
                                title,
                                Modifier.fillMaxWidth(),
                                style = if (unread || selected) rowStyles.desktopTitleEmphasized else rowStyles.desktopTitleRegular,
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val showBottomRow = machineBadgeName != null ||
                                branchLabel != null ||
                                draftLine != null ||
                                needs ||
                                indicator.kind == "error" ||
                                indicator.kind in ThreadConnectionKinds ||
                                providerStack.isNotEmpty()
                            if (showBottomRow) {
                                val desktopMetaStyle = rowStyles.desktopMeta
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        when {
                                            draftLine != null && needs -> {
                                                Text(indicator.label, style = desktopMetaStyle.copy(fontWeight = FontWeight.Medium), color = c.amber, maxLines = 1, softWrap = false)
                                                Text("·", style = desktopMetaStyle, color = c.muted)
                                                DraftPreview(draftLine, Modifier.weight(1f, fill = false))
                                            }
                                            draftLine != null -> {
                                                DraftPreview(draftLine, Modifier.weight(1f, fill = false))
                                            }
                                            indicator.kind in ThreadConnectionKinds -> {
                                                Icon(TfIcons.WifiOff, null, Modifier.size(11.dp), tint = c.muted)
                                                Text(indicator.label, style = desktopMetaStyle, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            needs -> {
                                                Text(indicator.label, style = desktopMetaStyle.copy(fontWeight = FontWeight.Medium), color = c.amber, maxLines = 1, softWrap = false)
                                                val secondary = machineBadgeName ?: preview
                                                if (secondary != null) {
                                                    Text("· $secondary", Modifier.weight(1f, fill = false), style = desktopMetaStyle, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                            indicator.kind == "error" -> {
                                                Text(indicator.label, style = desktopMetaStyle.copy(fontWeight = FontWeight.Medium), color = c.red, maxLines = 1, softWrap = false)
                                                val secondary = machineBadgeName ?: preview
                                                if (secondary != null) {
                                                    Text("· $secondary", Modifier.weight(1f, fill = false), style = desktopMetaStyle, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                            machineBadgeName != null -> {
                                                Icon(
                                                    if (machineBadgeIsSsh) TfIcons.Terminal else TfIcons.Desktop,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(12.dp),
                                                    tint = c.muted.copy(alpha = 0.8f),
                                                )
                                                Text(
                                                    machineBadgeName,
                                                    Modifier.weight(1f, fill = false),
                                                    style = desktopMetaStyle,
                                                    color = c.muted.copy(alpha = 0.85f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (branchLabel != null) {
                                                    Icon(TfIcons.Branch, null, Modifier.size(11.dp), tint = c.muted.copy(alpha = 0.7f))
                                                    Text(
                                                        branchLabel,
                                                        Modifier.weight(1f, fill = false),
                                                        style = TrefoilType.mono.copy(fontSize = 11.sp),
                                                        color = c.muted.copy(alpha = 0.78f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            branchLabel != null -> {
                                                Icon(TfIcons.Branch, null, Modifier.size(11.dp), tint = c.muted.copy(alpha = 0.75f))
                                                Text(
                                                    branchLabel,
                                                    Modifier.weight(1f, fill = false),
                                                    style = TrefoilType.mono.copy(fontSize = 11.sp),
                                                    color = c.muted.copy(alpha = 0.82f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            preview != null -> {
                                                Text(
                                                    preview,
                                                    Modifier.weight(1f, fill = false),
                                                    style = desktopMetaStyle,
                                                    color = c.muted.copy(alpha = 0.72f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    if (providerStack.isNotEmpty()) {
                                        ThreadProviderStack(providerStack, env.providers, compactSingle = true)
                                    }
                                }
                            }
                        }
                    } else {
                        // Touch layouts keep the title beside the avatar, including in short windows.
                        ThreadAvatarTile(
                            environmentId = env.environmentId,
                            threadId = thread.id,
                            fallbackTitle = project?.title ?: "?",
                            modifier = if (tabletRow) Modifier.align(Alignment.Top) else Modifier,
                            size = tile.size,
                            key = project?.id ?: thread.projectId,
                            capFontScale = true,
                        )
                        Spacer(Modifier.width(rowGap))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    title,
                                    Modifier.weight(1f).travelWithThread(env.environmentId, thread.id),
                                    style = if (unread || selected) rowStyles.phoneTitleEmphasized else rowStyles.phoneTitleRegular,
                                    color = c.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                RowSnoozeBadge(thread.snoozedUntil, minuteClock)
                                resolvedPressureNote?.let { HostPressureRowIcon(it) }
                                if (machineSwitching) {
                                    Md3MorphingLoadingIndicator(size = 14.dp, color = c.accent)
                                } else {
                                    RowTime(
                                        indicator = indicator,
                                        mark = mark,
                                        statusAnchorMillis = statusAnchorMillis,
                                        rowTimeAnchorMillis = rowTimeAnchorMillis,
                                        minuteClock = minuteClock,
                                        unread = unread,
                                        hideDoneDot = inRecentShelf && !unread,
                                        unseenCompletion = thread.hasUnseenCompletion(),
                                    )
                                }
                            }
                            val showMeta = !compactTabletRow || machineBadgeName != null || draftLine != null ||
                                needs || indicator.kind == "error" || indicator.kind in ThreadConnectionKinds
                            if (showMeta) Row(
                                Modifier.fillMaxWidth().heightIn(min = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    if (machineBadgeName != null) {
                                        ThreadRowMachineBadge(
                                            environmentName = machineBadgeName,
                                            isSsh = machineBadgeIsSsh,
                                        )
                                    }
                                    when {
                                        draftLine != null && needs -> {
                                            Text(indicator.label, style = metaStyle.copy(fontWeight = FontWeight.Medium), color = c.amber, maxLines = 1, softWrap = false)
                                            Text("·", style = metaStyle, color = c.muted, maxLines = 1)
                                            DraftPreview(draftLine, Modifier.weight(1f, fill = false))
                                        }
                                        draftLine != null -> {
                                            DraftPreview(draftLine, Modifier.weight(1f, fill = false))
                                        }
                                        indicator.kind in ThreadConnectionKinds -> {
                                            Icon(TfIcons.WifiOff, null, Modifier.size(12.dp), tint = c.muted)
                                            Text(indicator.label, style = metaStyle, color = c.muted, maxLines = 1, softWrap = false)
                                            if (projectLabel != null) {
                                                Text("· $projectLabel", Modifier.weight(1f, fill = false), style = metaStyle, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        needs -> {
                                            Text(indicator.label, style = metaStyle.copy(fontWeight = FontWeight.Medium), color = c.amber, maxLines = 1, softWrap = false)
                                            val secondary = preview ?: projectLabel
                                            if (secondary != null) {
                                                Text("· $secondary", Modifier.weight(1f, fill = false), style = metaStyle, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        indicator.kind == "error" -> {
                                            Text(indicator.label, style = metaStyle.copy(fontWeight = FontWeight.Medium), color = c.red, maxLines = 1, softWrap = false)
                                            val secondary = projectLabel ?: preview
                                            if (secondary != null) {
                                                Text("· $secondary", Modifier.weight(1f, fill = false), style = metaStyle, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        else -> {
                                            if (projectLabel != null) {
                                                Text(
                                                    projectLabel,
                                                    style = metaStyle.copy(fontWeight = FontWeight.Medium),
                                                    color = c.muted,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (branchLabel != null) {
                                                Icon(TfIcons.Branch, null, Modifier.size(12.dp), tint = c.muted.copy(alpha = 0.8f))
                                                Text(
                                                    branchLabel,
                                                    Modifier.weight(1f, fill = false),
                                                    style = TrefoilType.mono.copy(fontSize = 11.5.sp),
                                                    color = c.muted.copy(alpha = 0.85f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            } else if (preview != null) {
                                                val prefix = if (projectLabel != null) "· " else ""
                                                Text(
                                                    "$prefix$preview",
                                                    Modifier.weight(1f, fill = false),
                                                    style = metaStyle,
                                                    color = c.muted.copy(alpha = 0.82f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                                if (providerStack.isNotEmpty()) {
                                    ThreadProviderStack(providerStack, env.providers)
                                }
                            }
                        }
                    }
                }
                // Touch layouts use a marker beside the tile. Desktop rows use an outline.
                val showSelectedBar = !desktopRow && selected && !selectionMode
                val bar = tileBarTop(compact, tabletRow)
                if (desktopRow || animationsOff) {
                    if (showSelectedBar) {
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(start = startInset, top = bar.top)
                                .size(width = 3.dp, height = bar.height)
                                .background(c.accent, SelectedBarShape),
                        )
                    }
                } else {
                    var barMounted by remember { mutableStateOf(showSelectedBar) }
                    if (showSelectedBar) barMounted = true
                    if (barMounted) {
                        val barProgressState = animateFloatAsState(
                            targetValue = if (showSelectedBar) 1f else 0f,
                            animationSpec = tween(160, easing = FastOutSlowInEasing),
                            label = "selectedBar",
                            finishedListener = { final -> if (final == 0f && !showSelectedBar) barMounted = false },
                        )
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(start = startInset, top = bar.top)
                                .size(width = 3.dp, height = bar.height)
                                .graphicsLayer {
                                    val p = barProgressState.value
                                    alpha = p
                                    scaleY = 0.35f + 0.65f * p
                                }
                                .background(c.accent, SelectedBarShape),
                        )
                    }
                }
            }
            val rowContent: @Composable () -> Unit = {
                val hasMenu = menuAvailable()
                // In a touch pane the header owns bulk selection. Match the secondary-click menu on long press.
                val longPressSelects = !selectionMode && onLongPressSelect != null && !(tabletRow && hasMenu)
                val longPressAction: (() -> Unit)? = when {
                    longPressSelects -> onLongPressSelect
                    hasMenu -> ({ openMenu() })
                    else -> null
                }
                val selectActionLabel = remember(thread.title, isChineseRow) {
                    if (isChineseRow) "选择 ${thread.title}" else "Select ${thread.title}"
                }
                Box(Modifier.fillMaxWidth()
                    .semantics {
                        this.selected = if (selectionMode) checked else selected
                        if (hasMenu) customActions = listOfNotNull(
                            CustomAccessibilityAction(actionLabel) { openMenu(); true },
                            onLongPressSelect?.let { selectFn -> CustomAccessibilityAction(selectActionLabel) { selectFn(); true } },
                        )
                    }
                    .then(if (desktopPointer != null) Modifier.trackDesktopRowPointer(desktopPointer) else Modifier)
                    .then(if (tabletRow && hover != null) Modifier.hoverable(hover) else Modifier)
                    .then(if (tabletChrome && hasMenu) Modifier.pointerInput(density) { openMenuOnSecondaryPress(density) { offset -> openMenu(offset) } } else Modifier)
                    .focusRing().handPointer(rowEnabled).combinedClickable(
                        enabled = rowEnabled,
                        interactionSource = hover,
                        indication = if (desktopRow) null else LocalIndication.current,
                        onClickLabel = openLabel,
                        onLongClickLabel = when {
                            longPressAction == null -> null
                            longPressSelects -> tr("Select thread", "选择对话")
                            else -> actionsLabel
                        },
                        onLongClick = longPressAction,
                        onClick = {
                            dismissHoverCard?.value = true
                            if (onSelectInEnv != null) onSelectInEnv(env.environmentId, thread)
                            else onSelect(thread)
                        },
                    ), content = rowBody)
            }
            if (!selectionMode && env.environmentId != null && swipes != SwipeActions()) {
                ThreadSwipeRow(env, thread, swipes, onAction, rowContent)
            } else {
                rowContent()
            }
            if (dismissHoverCard != null && desktopPointer != null && !selectionMode && !menu) {
                DelayedThreadHoverCard(desktopPointer, dismissHoverCard, listScrolling) {
                    ThreadHoverCard(
                        title = title,
                        machineName = machineBadgeName,
                        projectName = projectLabel,
                        branchName = branchLabel,
                        statusLabel = indicator.label.ifBlank { if (unread) tr("Unread", "未读") else tr("Ready", "就绪") },
                        statusColor = when {
                            indicator.kind in NeedsYouIndicatorKinds -> c.amber
                            indicator.kind == "working" || indicator.kind == "waiting" -> c.blue
                            indicator.kind == "error" -> c.red
                            unread -> c.accent
                            else -> c.green
                        },
                        latestMessage = thread.latestMessage.trim(),
                        pressureNote = resolvedPressureNote,
                    )
                }
            }
            if (menuMounted && !menuAvailable()) {
                SideEffect {
                    menu = false
                    menuMounted = false
                }
            } else if (menuMounted) {
                ThreadRowActionsMenuHost(
                    readState = readMenuState,
                    environmentId = env.environmentId,
                    thread = thread,
                    onAction = onAction,
                    expanded = menu,
                    onExpandedChange = { menu = it },
                    offset = menuOffset,
                    canMarkRead = canMarkRead,
                    onMarkRead = onMarkRead,
                    onMarkReadInEnv = onMarkReadInEnv,
                )
            }
        }
        if (outline?.isLast == true) Spacer(Modifier.height(4.dp))
    }
}

/** Coroutine-free hover and primary-press state for desktop sidebar rows. */
@Stable
private class DesktopRowPointerState {
    var hovered by mutableStateOf(false)
    var pressed by mutableStateOf(false)
    var hoverCardSuppressedAfterScroll by mutableStateOf(false)
}

private fun Modifier.trackDesktopRowPointer(state: DesktopRowPointerState): Modifier =
    this.then(DesktopRowPointerElement(state))

private data class DesktopRowPointerElement(
    val state: DesktopRowPointerState,
) : ModifierNodeElement<DesktopRowPointerNode>() {
    override fun create(): DesktopRowPointerNode = DesktopRowPointerNode(state)

    override fun update(node: DesktopRowPointerNode) {
        node.updateState(state)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "trackDesktopRowPointer"
        properties["state"] = state
    }
}

private class DesktopRowPointerNode(
    private var state: DesktopRowPointerState,
) : Modifier.Node(), PointerInputModifierNode {

    fun updateState(next: DesktopRowPointerState) {
        if (state === next) return
        state.hovered = false
        state.pressed = false
        state.hoverCardSuppressedAfterScroll = false
        state = next
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (pass != PointerEventPass.Initial) return
        when (pointerEvent.type) {
            PointerEventType.Enter -> {
                state.hoverCardSuppressedAfterScroll = false
                state.hovered = true
            }
            PointerEventType.Move -> {
                if (state.hoverCardSuppressedAfterScroll) {
                    state.hoverCardSuppressedAfterScroll = false
                }
            }
            PointerEventType.Exit -> {
                state.hovered = false
                state.pressed = false
                state.hoverCardSuppressedAfterScroll = false
            }
            PointerEventType.Press -> {
                if (!pointerEvent.buttons.isSecondaryPressed && pointerEvent.changes.any { it.pressed }) {
                    state.pressed = true
                }
            }
            PointerEventType.Release -> {
                if (pointerEvent.changes.none { it.pressed }) {
                    state.pressed = false
                }
            }
        }
    }

    override fun onCancelPointerInput() {
        state.hovered = false
        state.pressed = false
        state.hoverCardSuppressedAfterScroll = false
    }

    override fun onDetach() {
        state.hovered = false
        state.pressed = false
        state.hoverCardSuppressedAfterScroll = false
    }
}

/** Coroutine-free list-level observer that suppresses hover cards after scroll until real pointer motion. */
internal fun Modifier.trackThreadListHoverGate(gate: ThreadListHoverGate): Modifier =
    this.then(ThreadListHoverGateElement(gate))

private data class ThreadListHoverGateElement(
    val gate: ThreadListHoverGate,
) : ModifierNodeElement<ThreadListHoverGateNode>() {
    override fun create(): ThreadListHoverGateNode = ThreadListHoverGateNode(gate)

    override fun update(node: ThreadListHoverGateNode) {
        node.gate = gate
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "trackThreadListHoverGate"
        properties["gate"] = gate
    }
}

private class ThreadListHoverGateNode(
    var gate: ThreadListHoverGate,
) : Modifier.Node(), PointerInputModifierNode {
    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (pass != PointerEventPass.Initial) return
        when (pointerEvent.type) {
            PointerEventType.Scroll -> {
                gate.suppressedByScroll = true
            }
            PointerEventType.Move -> {
                val pos = pointerEvent.changes.firstOrNull()?.position ?: return
                if (gate.lastMoveX.isNaN()) {
                    gate.lastMoveX = pos.x
                    gate.lastMoveY = pos.y
                } else if (
                    kotlin.math.abs(pos.x - gate.lastMoveX) > 2f ||
                    kotlin.math.abs(pos.y - gate.lastMoveY) > 2f
                ) {
                    gate.lastMoveX = pos.x
                    gate.lastMoveY = pos.y
                    gate.suppressedByScroll = false
                }
            }
            PointerEventType.Exit -> {
                gate.lastMoveX = Float.NaN
                gate.lastMoveY = Float.NaN
                gate.suppressedByScroll = false
            }
        }
    }

    override fun onCancelPointerInput() = Unit
}

/** Keep the first hover animated too. Only this background layer changes opacity, so scrolling
 * over a title never re-records its text, avatar, status or other sibling content on each frame. */
@Composable
private fun DesktopThreadHighlight(
    pointer: DesktopRowPointerState,
    enabled: Boolean,
    selected: Boolean,
    checked: Boolean,
    animationsOff: Boolean,
    modifier: Modifier,
) {
    val c = Tf.colors
    val target = when {
        selected || checked -> 1f
        enabled && pointer.pressed -> 0.85f
        enabled && pointer.hovered -> 0.55f
        else -> 0f
    }
    // Idle rows have no layer or animation job. Keep the layer until the exit fade settles.
    val opacity = if (animationsOff) {
        if (target == 0f) return
        null
    } else {
        val animation = remember { Animatable(target) }
        var lastTarget by remember { mutableFloatStateOf(target) }
        var animating by remember { mutableStateOf(false) }
        if (lastTarget != target) {
            lastTarget = target
            animating = true
        }
        if (target == 0f && !animating) return
        if (animating) {
            LaunchedEffect(lastTarget) {
                if (animation.value != lastTarget) animation.animateTo(lastTarget, tween(110))
                animating = false
            }
        }
        animation
    }
    Box(
        modifier
            .graphicsLayer {
                alpha = opacity?.value ?: target
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawWithCache {
                val radius = CornerRadius(10.dp.toPx())
                val stroke = Stroke(width = 1.dp.toPx())
                val fill = if (checked) c.accent.copy(alpha = 0.12f) else c.s2
                val outline = c.line.copy(alpha = 0.85f)
                val pressOverlay = c.text.copy(alpha = 0.06f)
                onDrawBehind {
                    drawRoundRect(fill, cornerRadius = radius)
                    if (selected) drawRoundRect(outline, cornerRadius = radius, style = stroke)
                    if (enabled && pointer.pressed) drawRoundRect(pressOverlay, cornerRadius = radius)
                }
            },
    )
}

@Composable
private fun DelayedThreadHoverCard(
    pointer: DesktopRowPointerState,
    dismissed: MutableState<Boolean>,
    isScrolling: (() -> Boolean)?,
    content: @Composable () -> Unit,
) {
    if (!pointer.hovered) return
    val hoverGate = LocalThreadListHoverGate.current
    if (isScrolling?.invoke() == true) {
        hoverGate?.suppressedByScroll = true
        pointer.hoverCardSuppressedAfterScroll = true
        return
    }
    if (hoverGate?.suppressedByScroll == true || pointer.hoverCardSuppressedAfterScroll) return
    var ready by remember(dismissed) { mutableStateOf(false) }
    LaunchedEffect(dismissed) {
        dismissed.value = false
        delay(420L)
        if (isScrolling?.invoke() == true || hoverGate?.suppressedByScroll == true) {
            hoverGate?.suppressedByScroll = true
            pointer.hoverCardSuppressedAfterScroll = true
            return@LaunchedEffect
        }
        ready = true
    }
    if (ready && !dismissed.value) content()
}

@Composable
private fun ThreadHoverCard(
    title: String,
    machineName: String?,
    projectName: String?,
    branchName: String?,
    statusLabel: String,
    statusColor: Color,
    latestMessage: String,
    pressureNote: String?,
) {
    val c = Tf.colors
    val density = LocalDensity.current
    val gapPx = with(density) { 10.dp.roundToPx() }
    val provider = remember(gapPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val desiredX = anchorBounds.right + gapPx
                val fallbackX = (anchorBounds.left - popupContentSize.width - gapPx).coerceAtLeast(8)
                val x = if (desiredX + popupContentSize.width <= windowSize.width - 8) desiredX else fallbackX
                val y = anchorBounds.top.coerceIn(8, (windowSize.height - popupContentSize.height - 8).coerceAtLeast(8))
                return IntOffset(x, y)
            }
        }
    }
    Popup(
        popupPositionProvider = provider,
        properties = PopupProperties(focusable = false, clippingEnabled = false),
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = c.sheet.copy(alpha = 0.97f),
            border = BorderStroke(1.dp, c.line),
            shadowElevation = 10.dp,
            modifier = Modifier
                .widthIn(min = 240.dp, max = 340.dp)
                .testTag("thread-hover-card"),
        ) {
            Column(
                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(
                    title,
                    style = TrefoilType.rowTitle.copy(fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusDot(statusColor, size = 7.dp)
                    Text(
                        statusLabel,
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                        color = statusColor,
                        maxLines = 1,
                    )
                    if (!machineName.isNullOrBlank()) {
                        Text("· $machineName", style = TrefoilType.meta.copy(fontSize = 11.5.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!projectName.isNullOrBlank() || !branchName.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (!projectName.isNullOrBlank()) {
                            Icon(TfIcons.Folder, null, Modifier.size(12.dp), tint = c.muted)
                            Text(projectName, style = TrefoilType.meta.copy(fontSize = 11.5.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!branchName.isNullOrBlank()) {
                            Icon(TfIcons.Branch, null, Modifier.size(11.dp), tint = c.muted.copy(alpha = 0.8f))
                            Text(branchName, style = TrefoilType.mono.copy(fontSize = 11.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (latestMessage.isNotBlank()) {
                    Text(
                        latestMessage,
                        style = TrefoilType.meta.copy(fontSize = 12.sp, lineHeight = 16.sp),
                        color = c.text.copy(alpha = 0.82f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!pressureNote.isNullOrBlank()) {
                    Text(
                        pressureNote,
                        style = TrefoilType.meta.copy(fontSize = 11.sp, lineHeight = 15.sp),
                        color = c.amber,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ThreadRowActionsMenuHost(
    readState: () -> ClientState,
    environmentId: String?,
    thread: ThreadSummary,
    onAction: (ThreadTarget, ThreadAction, String?) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    offset: DpOffset,
    canMarkRead: Boolean,
    onMarkRead: ((ThreadSummary) -> Unit)?,
    onMarkReadInEnv: ((environmentId: String?, thread: ThreadSummary) -> Unit)?,
) {
    val state = readState()
    val markReadLeading: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? =
        if (canMarkRead && (onMarkReadInEnv != null || onMarkRead != null)) {
            { close ->
                DropdownMenuItem(
                    text = { Text(tr("Mark as read", "标为已读")) },
                    leadingIcon = { Icon(TfIcons.Check, null, Modifier.size(18.dp)) },
                    onClick = {
                        close()
                        if (onMarkReadInEnv != null) onMarkReadInEnv(environmentId, thread)
                        else onMarkRead?.invoke(thread)
                    },
                )
            }
        } else {
            null
        }
    ThreadActionsDropdown(
        state = state,
        thread = thread,
        onAction = onAction,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        offset = offset,
        leadingItems = markReadLeading,
    )
}

@Composable
private fun RowSnoozeBadge(snoozedUntil: String?, minuteClock: State<Long>) {
    if (snoozedUntil.isNullOrBlank()) return
    val fixedClock = LocalFixedClock.current
    val baseline = remember(snoozedUntil, fixedClock) { fixedClock ?: System.currentTimeMillis() }
    val now = if (fixedClock != null) fixedClock else maxOf(baseline, minuteClock.value)
    SnoozeTimeBadge(snoozedUntil, java.time.Instant.ofEpochMilli(now))
}

internal data class SelectedBar(val top: Dp, val height: Dp)

private class RowTileMetrics(val size: Dp, val padding: Dp, barHeight: Dp) {
    val bar = SelectedBar(padding + (size - barHeight) / 2, barHeight)
}

private val TabletTile = RowTileMetrics(40.dp, 12.dp, 24.dp)
private val CompactTabletTile = RowTileMetrics(32.dp, 8.dp, 20.dp)
private val PhoneTile = RowTileMetrics(32.dp, 8.dp, 18.dp)
private val CompactPhoneTile = RowTileMetrics(28.dp, 6.dp, 16.dp)

private fun rowTileMetrics(compact: Boolean, tablet: Boolean): RowTileMetrics = when {
    tablet -> if (compact) CompactTabletTile else TabletTile
    else -> if (compact) CompactPhoneTile else PhoneTile
}

internal fun tileBarTop(compact: Boolean, tablet: Boolean = true) = rowTileMetrics(compact, tablet).bar

/** Where the actions menu opens for a long-press or an accessibility action: below the row, near its text. */
private val RowMenuOffset = DpOffset(74.dp, 0.dp)

/**
 * Calls [open] with the pointer position when a secondary (right) mouse button is pressed, and consumes that press so the
 * row is not also opened. The offset is relative to the row's bottom-start corner, which is where the dropdown anchors.
 */
private suspend fun PointerInputScope.openMenuOnSecondaryPress(density: Density, open: (DpOffset) -> Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                val at = event.changes.first().position
                open(with(density) { DpOffset(at.x.toDp(), (at.y - size.height).toDp()) })
                event.changes.forEach { it.consume() }
            }
        }
    }
}

/** First non-blank line of a draft's text, trimmed; null when there is none. */
internal fun draftFirstLine(draft: ComposerDraft): String? = firstNonBlankLine(draft.text)

/** Pencil plus "Draft: <first line>" in the accent colour. */
@Composable
internal fun DraftPreview(firstLine: String, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val draftText = tr("Draft: $firstLine", "草稿：$firstLine")
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = draftText }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(TfIcons.Edit, null, Modifier.size(13.dp), tint = c.accent)
        Text(draftText, style = TrefoilType.preview, color = c.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Relative age of a draft edited at [updatedAtMillis], in the same units as the thread rows. */
internal fun relativeDraftTime(updatedAtMillis: Long, now: Long): String = relativeThreadTimeMillis(updatedAtMillis, now)

/** One unsent new-thread prompt: pencil, project tile, first line, "Draft" label and age. Tap reopens the sheet; the trailing button discards. */
@Composable
internal fun DraftRow(
    draft: ComposerDraft,
    project: Project,
    now: Long,
    onOpen: () -> Unit,
    tabletChrome: Boolean = false,
    modifier: Modifier = Modifier,
    onDiscard: () -> Unit,
) {
    val clockState = rememberUpdatedState(now)
    DraftRowWithClock(
        draft = draft,
        project = project,
        minuteClock = clockState,
        onOpen = onOpen,
        tabletChrome = tabletChrome,
        modifier = modifier,
        onDiscard = onDiscard,
    )
}

@Composable
internal fun DraftRowWithClock(
    draft: ComposerDraft,
    project: Project,
    minuteClock: State<Long>,
    onOpen: () -> Unit,
    tabletChrome: Boolean = false,
    modifier: Modifier = Modifier,
    onDiscard: () -> Unit,
) {
    val c = Tf.colors
    val title = remember(draft.text) { draftFirstLine(draft) } ?: tr("Untitled draft", "未命名草稿")
    val rowDescription = tr("Draft in ${project.title}: $title", "${project.title} 中的草稿：$title")
    Row(modifier.fillMaxWidth().focusRing().handPointer().clickable(onClickLabel = tr("Open draft", "打开草稿"), onClick = onOpen).semantics(mergeDescendants = true) { contentDescription = rowDescription }
        .padding(start = if (tabletChrome) 12.dp else 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        ProjectTile(project.title, size = 32.dp, key = project.id, capFontScale = tabletChrome)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(TfIcons.Edit, null, Modifier.size(14.dp), tint = c.accent)
                Text(title, Modifier.weight(1f), style = TrefoilType.rowTitle.copy(fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                DraftRowTime(draft.updatedAtMillis, minuteClock)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(tr("Draft", "草稿"), style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.accent, maxLines = 1, softWrap = false)
                Text("· ${project.title}", Modifier.weight(1f, fill = false), style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        TfIconButton(TfIcons.Close, tr("Discard draft", "丢弃草稿"), onDiscard, Modifier.size(36.dp), iconSize = 17.dp, tint = c.muted)
    }
}

@Composable
private fun DraftRowTime(updatedAtMillis: Long, minuteClock: State<Long>) {
    val c = Tf.colors
    val fixedClock = LocalFixedClock.current
    val now = fixedClock ?: minuteClock.value
    val time = relativeDraftTime(updatedAtMillis, now)
    if (time.isNotEmpty()) RollingNumericText(time, style = TrefoilType.meta, color = c.muted)
}

@Composable
private fun RowTime(
    indicator: ThreadIndicator,
    mark: RowMark,
    statusAnchorMillis: Long?,
    rowTimeAnchorMillis: Long?,
    minuteClock: State<Long>,
    unread: Boolean = false,
    hideDoneDot: Boolean = false,
    unseenCompletion: Boolean = false,
    switching: Boolean = false,
) {
    val c = Tf.colors
    val fixedClock = LocalFixedClock.current
    val sharedSecondClock = LocalSharedSecondClock.current
    val needsLiveDuration = (indicator.kind == "working" || indicator.kind == "waiting") && statusAnchorMillis != null
    val now: Long = if (fixedClock != null) {
        fixedClock
    } else if (needsLiveDuration && statusAnchorMillis != null && sharedSecondClock != null) {
        val withinFirstMinute by remember(statusAnchorMillis, sharedSecondClock) {
            derivedStateOf { (sharedSecondClock.value - statusAnchorMillis) < 60_000L }
        }
        if (withinFirstMinute) sharedSecondClock.value else maxOf(statusAnchorMillis + 60_000L, minuteClock.value)
    } else if (needsLiveDuration && statusAnchorMillis != null) {
        var liveNow by remember(statusAnchorMillis) { mutableLongStateOf(System.currentTimeMillis()) }
        var handedOffToMinuteClock by remember(statusAnchorMillis) {
            mutableStateOf((System.currentTimeMillis() - statusAnchorMillis) >= 60_000L)
        }
        if (!handedOffToMinuteClock) {
            PlatformForegroundEffect(statusAnchorMillis) {
                while (coroutineContext.isActive) {
                    val current = System.currentTimeMillis()
                    liveNow = current
                    val elapsed = (current - statusAnchorMillis).coerceAtLeast(0L)
                    if (elapsed >= 60_000L) {
                        handedOffToMinuteClock = true
                        break
                    }
                    delay(nextWorkDurationTickDelay(current, statusAnchorMillis))
                }
            }
        }
        if (handedOffToMinuteClock) maxOf(liveNow, minuteClock.value) else liveNow
    } else {
        minuteClock.value
    }
    val workStartedMillis = if (indicator.kind == "working") statusAnchorMillis else null
    val time = formatThreadRowTime(indicator.kind, workStartedMillis, rowTimeAnchorMillis, now)
    val status = if (mark == RowMark.Done && unseenCompletion) l10n("Unread", "未读") else formatThreadStatusLabel(indicator, statusAnchorMillis, now)
    val unreadPrefix = if (unread) tr("Unread, ", "未读，") else ""
    val description = unreadPrefix + when { status.isBlank() -> time; time.isBlank() || status.endsWith(time) -> status; else -> tr("$status, $time", "$status，$time") }
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // Keep the timestamp measured while switching. Replacing it with a smaller spinner
        // changes the height of the entire row and nudges every conversation below it.
        if (switching) {
            Md3MorphingLoadingIndicator(size = 12.dp, color = c.accent)
        } else if (unread) {
            ThreadUnreadBadge()
        } else {
            when (mark) {
                RowMark.Working -> WorkingSpinner(size = 16.dp)
                RowMark.Waiting -> WorkingSpinner(size = 16.dp, color = c.muted)
                RowMark.Done -> if (!hideDoneDot) StatusDot(c.accent)
                RowMark.Error -> StatusDot(c.red)
                RowMark.None -> {}
            }
        }
        if (time.isNotEmpty()) {
            if (mark == RowMark.Working) {
                RollingNumericText(time, style = TrefoilType.meta, color = c.blue)
            } else {
                Text(
                    time,
                    style = TrefoilType.meta.copy(fontFeatureSettings = "tnum"),
                    color = c.muted,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/* ---------- New + empty ---------- */

@Composable
internal fun NewThreadFab(enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val shape = CircleShape
    val newThreadLabel = tr("New thread", "新建对话")
    // The caller's modifier (align, snackbar offset) stays on a wrapper: TooltipBox does not pass parent data through.
    Box(modifier) {
        TfTooltip(tooltipWithShortcut(newThreadLabel, ShortcutId.NewThread)) {
            Surface(onClick = onClick, enabled = enabled, shape = shape, color = if (enabled) c.accent else c.s2, contentColor = if (enabled) c.onAccent else c.muted,
                modifier = Modifier.tactileSpringPress(enabled = enabled, pressedScale = 0.92f).shadow(if (enabled) 8.dp else 0.dp, shape).focusRing(shape).handPointer(enabled).semantics { contentDescription = newThreadLabel; role = Role.Button }) {
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) { Icon(TfIcons.Plus, null, Modifier.size(24.dp)) }
            }
        }
    }
}

@Composable
internal fun ThreadListLoading(rows: Int = 6) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val pulseState: State<Float>? = if (animationsOff) {
        null
    } else {
        rememberInfiniteTransition(label = "threadListLoading").animateFloat(
            initialValue = 0.45f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "threadListLoadingAlpha",
        )
    }
    val loadingDesc = tr("Loading threads", "正在加载对话")
    // Soft pulsing placeholders shaped like ThreadRow; static when animations are off.
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .graphicsLayer { alpha = pulseState?.value ?: 0.78f }
            .semantics(mergeDescendants = true) { contentDescription = loadingDesc },
    ) {
        repeat(rows) { index ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(32.dp).background(c.s2, SkeletonTileShape))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.fillMaxWidth(if (index % 2 == 0) .58f else .44f).height(11.dp).background(c.s2, SkeletonBarShape))
                        Spacer(Modifier.weight(1f))
                        Box(Modifier.width(26.dp).height(9.dp).background(c.s2, SkeletonBarShape))
                    }
                    Box(Modifier.fillMaxWidth(if (index % 3 == 1) .62f else .78f).height(9.dp).background(c.s2.copy(alpha = .58f), SkeletonBarShape))
                }
            }
        }
    }
}

@Composable
internal fun ThreadListEmpty(searching: Boolean) {
    val c = Tf.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (searching) Icon(TfIcons.Search, null, Modifier.size(32.dp), tint = c.muted)
        else TrefoilMark(Modifier.size(40.dp), color = c.muted.copy(alpha = .6f))
        Text(if (searching) tr("No matching threads", "没有匹配的对话") else tr("Your next idea starts here", "你的下一个想法，从这里开始"), Modifier.padding(top = 16.dp), style = TrefoilType.rowTitle, color = c.text, textAlign = TextAlign.Center)
        Text(if (searching) tr("Try another title, project or filter.", "试试其他标题、项目或筛选条件。") else tr("Start a thread in one of your projects.", "在任意项目中发起一条对话。"), Modifier.padding(top = 6.dp),
            style = TrefoilType.preview, color = c.muted, textAlign = TextAlign.Center)
    }
}
