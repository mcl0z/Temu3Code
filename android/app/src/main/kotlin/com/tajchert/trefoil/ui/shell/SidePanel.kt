package com.tajchert.trefoil.ui.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ChildPendingApproval
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.ui.effectiveSubagents
import com.tajchert.trefoil.core.model.SideThreadKind
import com.tajchert.trefoil.ui.AGENT_STOP_REQUEST_TIMEOUT_MS
import com.tajchert.trefoil.ui.EmphasizedDecelerate
import com.tajchert.trefoil.ui.LocalFixedClock
import com.tajchert.trefoil.ui.SubagentRoster
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.ThreadAgentsSheetContent
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.adaptive.ShellPolicy
import com.tajchert.trefoil.ui.adaptive.SidePanelMode
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.agentRows
import com.tajchert.trefoil.ui.markRowsStopping
import com.tajchert.trefoil.ui.rememberAnimationsOff
import com.tajchert.trefoil.ui.rememberSlidingPillIndicatorState
import com.tajchert.trefoil.ui.sidePanelTabTransform
import com.tajchert.trefoil.ui.slidingPillIndicator
import com.tajchert.trefoil.ui.slidingPillItem
import com.tajchert.trefoil.ui.tactileSpringPress
import kotlinx.coroutines.delay
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.tr

/**
 * Tabs of the side panel beside the conversation, in header order. Saved by name only. [Thread] is the read-only inspector of a subagent
 * or side chat; its pill is labelled by the inspected thread's kind ([threadTabLabel]) and the tab exists only while a target is set.
 * [Issue] exists while an issue opened from a thread's chip is held for the panel.
 */
internal enum class SidePanelTab {
    Preview, Screens, Agents, Changes, PullRequest, Thread, Issue;

    val label: String
        get() = when (this) {
            Preview -> l10n("Preview", "预览")
            Screens -> l10n("Screens", "屏幕")
            Agents -> l10n("Agents", "代理")
            Changes -> l10n("Changes", "变更")
            PullRequest -> l10n("PR", "PR")
            Thread -> l10n("Thread", "对话")
            Issue -> l10n("Issue", "议题")
        }
}

/** The Thread tab's pill label: "Side chat" for a side chat, "Subagent" for any subagent thread. */
internal fun threadTabLabel(kind: SideThreadKind?): String =
    if (kind == SideThreadKind.SideChat) l10n("Side chat", "旁支对话") else l10n("Subagent", "子代理")

/**
 * Which tabs exist: Preview with dev servers for this machine, Screens with the rail's Screens entry, Agents with a roster, Changes with checkpoints,
 * PR with a linked pull request, Thread while an inspector target is set, and Issue while an issue opened from a thread's chip is held for the panel.
 */
internal fun sidePanelTabs(
    preview: Boolean, screens: Boolean, agents: Boolean, changes: Boolean = false, pullRequest: Boolean = false, thread: Boolean = false, issue: Boolean = false,
): List<SidePanelTab> = buildList {
    if (preview) add(SidePanelTab.Preview)
    if (screens) add(SidePanelTab.Screens)
    if (agents) add(SidePanelTab.Agents)
    if (changes) add(SidePanelTab.Changes)
    if (pullRequest) add(SidePanelTab.PullRequest)
    if (thread) add(SidePanelTab.Thread)
    if (issue) add(SidePanelTab.Issue)
}

/**
 * The tab actually shown for the [saved] one: itself while it exists, otherwise the first available tab that accepts taps, or closed
 * (null) when there is none. A disabled tab that is already open stays open (its screen shows why it cannot do anything).
 */
internal fun resolveSidePanelTab(saved: SidePanelTab?, available: List<SidePanelTab>, disabled: Set<SidePanelTab> = emptySet()): SidePanelTab? = when {
    saved == null -> null
    saved in available -> saved
    else -> available.firstOrNull { it !in disabled }
}

/** The tab the header toggle opens: the last used one while it exists and accepts taps, otherwise the first available one. */
internal fun sidePanelOpenTarget(last: SidePanelTab?, available: List<SidePanelTab>, disabled: Set<SidePanelTab> = emptySet()): SidePanelTab? =
    last?.takeIf { it in available && it !in disabled } ?: available.firstOrNull { it !in disabled }

/**
 * The side panel mode the shell actually uses: single-pane windows show panels full-screen; two-pane windows (including phone
 * landscape >= 700dp) follow [ShellPolicy.sidePanelMode] so subagents and tabs dock cleanly beside the conversation.
 */
internal fun effectiveSidePanelMode(policy: ShellPolicy): SidePanelMode =
    if (!policy.twoPane) SidePanelMode.FullScreen else policy.sidePanelMode

/**
 * How an open tab is presented: [docked] beside the conversation, or (window too narrow) mapped onto a destination, the agents sheet
 * or, for Changes, a full-screen route over the conversation ([changesRoute]), or, for the pull request, its sheet ([prSheet]).
 */
internal data class SidePanelPresentation(
    val destination: ShellDestination, val agentsSheet: Boolean, val docked: Boolean, val changesRoute: Boolean = false, val prSheet: Boolean = false,
)

/**
 * Narrow windows ([SidePanelMode.FullScreen]) have no docked panel, so an open tab is shown the way the narrow window shows that surface:
 * Preview as the Servers destination, Screens as the Screens destination, Agents as the agents sheet, Changes as a full-screen route, the pull request as a sheet. The saved tab is kept, so growing
 * back to a dockable width docks it again. Wider windows dock the tab beside the conversation of the Threads destination.
 * A screen viewer in full screen always takes the whole window (as the Screens destination); leaving full screen docks it again.
 */
internal fun sidePanelPresentation(destination: ShellDestination, tab: SidePanelTab?, mode: SidePanelMode, screenFullscreen: Boolean = false): SidePanelPresentation = when {
    tab == null || destination != ShellDestination.Threads -> SidePanelPresentation(destination, agentsSheet = false, docked = false)
    tab == SidePanelTab.Screens && screenFullscreen -> SidePanelPresentation(ShellDestination.Screens, agentsSheet = false, docked = false)
    mode != SidePanelMode.FullScreen -> SidePanelPresentation(destination, agentsSheet = false, docked = true)
    else -> when (tab) {
        SidePanelTab.Preview -> SidePanelPresentation(ShellDestination.Servers, agentsSheet = false, docked = false)
        SidePanelTab.Screens -> SidePanelPresentation(ShellDestination.Screens, agentsSheet = false, docked = false)
        SidePanelTab.Agents -> SidePanelPresentation(ShellDestination.Threads, agentsSheet = true, docked = false)
        SidePanelTab.Changes -> SidePanelPresentation(ShellDestination.Threads, agentsSheet = false, docked = false, changesRoute = true)
        SidePanelTab.PullRequest -> SidePanelPresentation(ShellDestination.Threads, agentsSheet = false, docked = false, prSheet = true)
        // The inspector has no narrow form: nothing docks and no sheet opens. The target survives (it lives in the shell), so docking
        // again reopens the inspected thread; the child itself is reached through select() from the Agents sheet.
        SidePanelTab.Thread -> SidePanelPresentation(ShellDestination.Threads, agentsSheet = false, docked = false)
        SidePanelTab.Issue -> SidePanelPresentation(ShellDestination.Issues, agentsSheet = false, docked = false)
    }
}

private val SidePanelTabPillShape = RoundedCornerShape(16.dp)

/**
 * Panel chrome: a 64dp header (the conversation header's height) with one pill per tab, the selected tab's [actions] (at most
 * [SidePanelHost.MAX_ACTIONS], left to right) and Close, then the selected tab's content filling the rest. [threadLabel] names the Thread tab.
 */
@Composable
internal fun SidePanel(
    tabs: List<SidePanelTab>, selected: SidePanelTab, disabled: Set<SidePanelTab>, onSelect: (SidePanelTab) -> Unit, onClose: () -> Unit,
    tabsFocus: FocusRequester, modifier: Modifier = Modifier, actions: List<PanelAction> = emptyList(), threadLabel: String = SidePanelTab.Thread.label,
    content: @Composable (SidePanelTab) -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val headerHeight = if (LocalCompactHeight.current) 48.dp else 64.dp
    val indicatorState = rememberSlidingPillIndicatorState<SidePanelTab>()
    val visibleActions = remember(actions) { actions.take(SidePanelHost.MAX_ACTIONS) }
    fun labelOf(tab: SidePanelTab) = if (tab == SidePanelTab.Thread) threadLabel else tab.label
    val selectedLabel = labelOf(selected)
    Column(modifier.fillMaxSize().background(c.screenBg).paneGroup(tr("$selectedLabel side panel", "${selectedLabel}侧边栏"), PaneOrder.SidePanel)) {
        Row(Modifier.fillMaxWidth().height(headerHeight).background(c.s1).padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .slidingPillIndicator(
                        state = indicatorState,
                        selectedKey = selected,
                        color = c.s3,
                        pillHeight = 28.dp,
                    )
                    .focusRequester(tabsFocus)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { tab ->
                    SidePanelTabPill(
                        label = labelOf(tab),
                        selected = tab == selected,
                        enabled = tab !in disabled,
                        animationsOff = animationsOff,
                        modifier = Modifier.slidingPillItem(indicatorState, tab),
                        onClick = { onSelect(tab) },
                    )
                }
            }
            visibleActions.forEach { action ->
                TfIconButton(action.icon, action.description, action.onClick, Modifier.size(48.dp), enabled = action.enabled, iconSize = 22.dp, tint = if (action.enabled) c.text else c.muted)
                Spacer(Modifier.width(4.dp))
            }
            TfIconButton(TfIcons.Close, tr("Close side panel", "关闭侧边栏"), onClose, Modifier.size(48.dp), iconSize = 22.dp)
        }
        HorizontalDivider(color = c.line)
        AnimatedContent(
            targetState = selected,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = { sidePanelTabTransform(animationsOff) },
            label = "sidePanelTabTransition",
        ) { tab ->
            Box(Modifier.fillMaxSize()) { content(tab) }
        }
    }
}

@Composable
private fun SidePanelTabPill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    animationsOff: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val targetTextColor = when {
        !enabled -> c.muted.copy(alpha = .5f)
        selected -> c.text
        else -> c.muted
    }
    val textColor = if (animationsOff) {
        targetTextColor
    } else {
        animateColorAsState(
            targetValue = targetTextColor,
            animationSpec = tween(150, easing = EmphasizedDecelerate),
            label = "sidePanelTabTextColor",
        ).value
    }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .tactileSpringPress(enabled = enabled, pressedScale = 0.94f)
            .focusRing()
            .handPointer(enabled)
            .selectable(selected, enabled = enabled, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.clip(SidePanelTabPillShape).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(label, style = TrefoilType.meta.copy(color = textColor), maxLines = 1)
        }
    }
}

/**
 * Header control that opens and closes the docked side panel (48dp, tooltip and description follow the state). While the panel is open the
 * icon is drawn active: accent on a 36dp soft-accent tile inside the 48dp target.
 */
@Composable
internal fun SidePanelToggle(open: Boolean, onClick: () -> Unit, focus: FocusRequester) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val targetTile = if (open) c.accentSoft else Color.Transparent
    val tileColor = if (animationsOff) {
        targetTile
    } else {
        animateColorAsState(
            targetValue = targetTile,
            animationSpec = tween(160, easing = EmphasizedDecelerate),
            label = "sidePanelToggleTile",
        ).value
    }
    val defaultTint = LocalContentColor.current
    val targetTint = if (open) c.accent else defaultTint
    val iconTint = if (animationsOff) {
        if (open) c.accent else Color.Unspecified
    } else {
        animateColorAsState(
            targetValue = targetTint,
            animationSpec = tween(160, easing = EmphasizedDecelerate),
            label = "sidePanelToggleTint",
        ).value
    }
    val active = if (tileColor.alpha > 0.005f) Modifier.drawBehind {
        val side = 36.dp.toPx()
        drawRoundRect(tileColor, Offset((size.width - side) / 2f, (size.height - side) / 2f), Size(side, side), CornerRadius(10.dp.toPx()))
    } else Modifier
    val toggleLabel = if (open) tr("Close side panel", "关闭侧边栏") else tr("Open side panel", "打开侧边栏")
    TfIconButton(
        TfIcons.PanelRight,
        toggleLabel,
        onClick,
        Modifier.size(48.dp).tactileSpringPress(pressedScale = 0.93f).focusRequester(focus).then(active),
        tint = iconTint,
        iconSize = 22.dp,
        tooltip = tooltipWithShortcut(toggleLabel, ShortcutId.ToggleSidePanel),
    )
}

/**
 * The Agents tab: the rows of the agents sheet, with the sheet's rules. Stop needs [canWrite] (the steady write flag the sheet gets) and
 * each agent can be asked to stop once while the panel shows it (plain remember, as in the sheet).
 */
@Composable
internal fun SidePanelAgents(
    roster: SubagentRoster, providers: List<ProviderInstance>, models: List<ModelOption>, canWrite: Boolean,
    onOpen: (String) -> Unit, onStop: (String) -> Unit, modifier: Modifier = Modifier,
    threads: List<ThreadSummary> = emptyList(),
    threadId: String? = null,
    childApprovals: List<ChildPendingApproval> = emptyList(),
) {
    val effectiveThreadId = threadId ?: roster.subagents.firstOrNull()?.threadId
    val fixedClock = LocalFixedClock.current
    val anyActive = remember(roster, threads, childApprovals) {
        effectiveSubagents(roster.subagents, threads, childApprovals).any { it.isActive }
    }
    var now by remember { mutableLongStateOf(fixedClock ?: System.currentTimeMillis()) }
    LaunchedEffect(anyActive, fixedClock) {
        now = fixedClock ?: System.currentTimeMillis()
        if (fixedClock != null) return@LaunchedEffect
        while (anyActive) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    var requestedDeadlines by remember(effectiveThreadId) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    LaunchedEffect(requestedDeadlines) {
        val nextExpiry = requestedDeadlines.values.minOrNull() ?: return@LaunchedEffect
        delay((nextExpiry - System.currentTimeMillis()).coerceAtLeast(1L))
        val currentMs = System.currentTimeMillis()
        requestedDeadlines = requestedDeadlines.filterValues { it > currentMs }
    }
    val rows = remember(roster, providers, models, now, canWrite, requestedDeadlines.keys, threads, childApprovals) {
        markRowsStopping(agentRows(roster, providers, models, now, canWrite, threads, childApprovals), requestedDeadlines.keys)
    }
    val currentOnStop by rememberUpdatedState(onStop)
    val handleStop = remember(effectiveThreadId) {
        { id: String ->
            requestedDeadlines = requestedDeadlines + (id to (System.currentTimeMillis() + AGENT_STOP_REQUEST_TIMEOUT_MS))
            currentOnStop(id)
        }
    }
    // The tab names the list already: no second "Agents" heading, and the first row starts 8dp under the tab bar.
    ThreadAgentsSheetContent(
        rows = rows,
        onOpen = onOpen,
        onStop = handleStop,
        modifier = modifier.padding(top = 8.dp),
        showHeading = false,
        threadId = effectiveThreadId,
    )
}
