package com.tajchert.trefoil.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.MachineProbe
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.pinnedFirst
import com.tajchert.trefoil.ui.CurrentMachineUpdateDialog
import com.tajchert.trefoil.ui.EmphasizedDecelerate
import com.tajchert.trefoil.ui.LimitArc
import com.tajchert.trefoil.ui.LimitRings
import com.tajchert.trefoil.ui.MachineStatusIndicator
import com.tajchert.trefoil.ui.McpSettingsMenuItem
import com.tajchert.trefoil.ui.PinnedMark
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.ShellActions
import com.tajchert.trefoil.ui.ShellMenuItems
import com.tajchert.trefoil.ui.SidebarUpdateIndicatorButton
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfDropdownMenu
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TfMotion
import com.tajchert.trefoil.ui.TrefoilMark
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.UpdateDot
import com.tajchert.trefoil.ui.inbox.LocalInboxUi
import com.tajchert.trefoil.ui.adaptive.AdaptiveSpec
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.TfTooltip
import com.tajchert.trefoil.ui.backDescription
import com.tajchert.trefoil.ui.color
import com.tajchert.trefoil.ui.currentMachineUpdateCount
import com.tajchert.trefoil.ui.desktopSidebarClickable
import com.tajchert.trefoil.ui.limitArcsDescription
import com.tajchert.trefoil.ui.machineStatus
import com.tajchert.trefoil.ui.rememberAnimationsOff
import com.tajchert.trefoil.ui.rememberLimitArcs
import com.tajchert.trefoil.ui.shownLimitArcs
import com.tajchert.trefoil.ui.tactileSpringPress
import com.tajchert.trefoil.ui.tightestLimitArc
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.tr

/** Everything the rail and the drawer show; both render the same destinations and machine actions. */
@Stable
internal class ShellNavModel(
    val state: ClientState, val saved: List<SavedEnvironment>, val probes: Map<String, MachineProbe>, val actions: ShellActions,
    val destination: ShellDestination, val portBrowserOpen: Boolean, val needsYou: Int,
    val onThreads: () -> Unit, val onNewThread: () -> Unit, val onSelectMachine: (SavedEnvironment) -> Unit,
    /** Opens the keyboard shortcut cheat sheet; null leaves the overflow-menu entry out. */
    val onShortcuts: (() -> Unit)? = null,
) {
    val entries = navEntries(state, actions)
    val forwards = forwardCount(state)
    // Snapshot only the ClientState fields rendered by the navigation rail/drawer so streaming message/activity
    // updates do not force ShellNavigationRail to recompose on every token.
    private val navEnvironment = state.environment
    private val navConnection = state.connection
    private val navActiveRoute = state.activeRoute
    private val navBusy = state.busy
    private val navError = state.error
    private val navProviders = state.providers
    private val navShellLive = state.shellLive
    private val navShellLoaded = state.shellLoaded
    fun selected(d: ShellDestination) = when (d) {
        ShellDestination.Threads -> destination == d && !portBrowserOpen
        ShellDestination.Servers -> destination == d || (portBrowserOpen && destination != ShellDestination.Inbox && destination != ShellDestination.Usage && destination != ShellDestination.Machines && destination != ShellDestination.Issues)
        else -> destination == d
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ShellNavModel) return false
        return entries == other.entries &&
            forwards == other.forwards &&
            navEnvironment == other.navEnvironment &&
            navConnection == other.navConnection &&
            navActiveRoute == other.navActiveRoute &&
            navBusy == other.navBusy &&
            navError == other.navError &&
            navProviders == other.navProviders &&
            navShellLive == other.navShellLive &&
            navShellLoaded == other.navShellLoaded &&
            saved == other.saved &&
            probes == other.probes &&
            actions == other.actions &&
            destination == other.destination &&
            portBrowserOpen == other.portBrowserOpen &&
            needsYou == other.needsYou &&
            onThreads == other.onThreads &&
            onNewThread == other.onNewThread &&
            onSelectMachine == other.onSelectMachine &&
            onShortcuts == other.onShortcuts
    }

    override fun hashCode(): Int {
        var result = entries.hashCode()
        result = 31 * result + forwards
        result = 31 * result + (navEnvironment?.hashCode() ?: 0)
        result = 31 * result + navConnection.hashCode()
        result = 31 * result + (navActiveRoute?.hashCode() ?: 0)
        result = 31 * result + navBusy.hashCode()
        result = 31 * result + (navError?.hashCode() ?: 0)
        result = 31 * result + navProviders.hashCode()
        result = 31 * result + navShellLive.hashCode()
        result = 31 * result + navShellLoaded.hashCode()
        result = 31 * result + saved.hashCode()
        result = 31 * result + probes.hashCode()
        result = 31 * result + actions.hashCode()
        result = 31 * result + destination.hashCode()
        result = 31 * result + portBrowserOpen.hashCode()
        result = 31 * result + needsYou
        result = 31 * result + onThreads.hashCode()
        result = 31 * result + onNewThread.hashCode()
        result = 31 * result + onSelectMachine.hashCode()
        result = 31 * result + (onShortcuts?.hashCode() ?: 0)
        return result
    }
}

/** Rail insets: system bars and a display cutout on the rail side, top and bottom; never the IME. */
internal val RailInsets @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)

private fun badgeText(count: Int) = if (count > 99) "99+" else count.toString()

/** The text size a badge (11sp) stops at: 12dp of text, so a large font cannot swell the badge over the 22dp icon it sits on. */
internal val BadgeTextCap = 12.dp

private val RailTileShape = RoundedCornerShape(12.dp)
private val NewThreadButtonShape = RoundedCornerShape(16.dp)

/** Badge label that scales with the font up to [BadgeTextCap] (line height up to 16dp); at font scale 1.0 it is the badge's own label style. */
@Composable
internal fun BadgeText(text: String) {
    val base = MaterialTheme.typography.labelSmall
    val density = LocalDensity.current
    val (size, line) = remember(density, base.fontSize, base.lineHeight) {
        with(density) { minOf(base.fontSize.toDp(), BadgeTextCap).toSp() to minOf(base.lineHeight.toDp(), BadgeTextCap + 4.dp).toSp() }
    }
    RollingNumericText(
        text = text,
        style = LocalTextStyle.current.copy(fontSize = size, lineHeight = line),
    )
}

@Composable
private fun RailItemIcon(selected: Boolean, animationsOff: Boolean, content: @Composable () -> Unit) {
    if (animationsOff) {
        content()
        return
    }
    val scale = animateFloatAsState(
        targetValue = if (selected) 1.06f else 1f,
        animationSpec = TfMotion.TactileSpring,
        label = "railItemIconScale",
    )
    Box(
        Modifier.graphicsLayer {
            val s = scale.value
            scaleX = s
            scaleY = s
        },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** 80dp navigation rail: brand, New thread, Threads / Screens / Servers / Usage, machine switcher and the app menu. */
@Composable
internal fun ShellNavigationRail(model: ShellNavModel, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val entries = model.entries
    val animationsOff = rememberAnimationsOff()
    Box(modifier.width(AdaptiveSpec.RailWidth.dp).fillMaxHeight().background(c.rail).paneGroup(tr("Navigation", "导航"), PaneOrder.Navigation)) {
        NavigationRail(
            modifier = Modifier.fillMaxSize(), containerColor = c.rail, contentColor = c.text, windowInsets = RailInsets,
            header = {
                val trefoilShowThreads = tr("Temu3Code, show threads", "Temu3Code，显示对话")
                TfTooltip(tr("Threads", "对话")) {
                    Box(Modifier.size(48.dp, 40.dp).tactileSpringPress(pressedScale = 0.92f).clip(RailTileShape).focusRing().handPointer().clickable(role = Role.Button, onClickLabel = tr("Show threads", "显示对话"), onClick = model.onThreads)
                        .semantics { contentDescription = trefoilShowThreads }, contentAlignment = Alignment.Center) {
                        TrefoilMark(Modifier.size(28.dp), color = c.accent)
                    }
                }
                NewThreadRailButton(entries.newThreadEnabled, model.onNewThread, Modifier.padding(top = 8.dp, bottom = 8.dp))
            },
        ) {
            val colors = railItemColors()
            // The destinations scroll when the window (or a large font) leaves too little height; the header above and the
            // machine switcher below stay pinned, and the section takes whatever room is left.
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val inboxCount = LocalInboxUi.current.aggregation.totalNeedsYou.takeIf { it > 0 } ?: model.actions.inboxNeedsYou
                val inboxNeedState = if (inboxCount > 0) tr("$inboxCount need you across machines", "跨主机 $inboxCount 个需要处理") else null
                if (entries.inbox) {
                    val inboxSelected = model.selected(ShellDestination.Inbox)
                    NavigationRailItem(inboxSelected, { model.actions.onInbox?.invoke() }, colors = colors,
                        icon = { RailItemIcon(inboxSelected, animationsOff) { CountBadge(inboxCount, c.amber) { Icon(TfIcons.Inbox, null, Modifier.size(22.dp)) } } },
                        label = { RailLabel(tr("Inbox", "收件箱")) },
                        modifier = Modifier.tactileSpringPress(pressedScale = 0.94f).semantics { if (inboxNeedState != null) stateDescription = inboxNeedState })
                }
                val needYouState = if (model.needsYou > 0) tr("${model.needsYou} need you", "${model.needsYou} 个需要处理") else null
                val threadsSelected = model.selected(ShellDestination.Threads)
                NavigationRailItem(threadsSelected, model.onThreads, colors = colors,
                    icon = { RailItemIcon(threadsSelected, animationsOff) { CountBadge(model.needsYou, c.amber) { Icon(TfIcons.Threads, null, Modifier.size(22.dp)) } } },
                    label = { RailLabel(tr("Threads", "对话")) },
                    modifier = Modifier.tactileSpringPress(pressedScale = 0.94f).semantics { if (needYouState != null) stateDescription = needYouState })
                if (entries.screens) {
                    val screensSelected = model.selected(ShellDestination.Screens)
                    NavigationRailItem(screensSelected, { model.actions.onScreens?.invoke() }, enabled = entries.screensEnabled,
                        colors = colors, icon = { RailItemIcon(screensSelected, animationsOff) { Icon(TfIcons.Screens, null, Modifier.size(22.dp)) } }, label = { RailLabel(tr("Screens", "屏幕")) },
                        modifier = Modifier.tactileSpringPress(enabled = entries.screensEnabled, pressedScale = 0.94f))
                }
                val forwardedState = if (model.forwards > 0) tr("${model.forwards} forwarded", "已转发 ${model.forwards} 个") else null
                if (entries.servers) {
                    val serversSelected = model.selected(ShellDestination.Servers)
                    NavigationRailItem(serversSelected, { model.actions.onDevServers?.invoke() }, enabled = entries.serversEnabled,
                        colors = colors, icon = { RailItemIcon(serversSelected, animationsOff) { CountBadge(model.forwards, c.accent) { Icon(TfIcons.Globe, null, Modifier.size(22.dp)) } } },
                        label = { RailLabel(tr("Servers", "服务")) },
                        modifier = Modifier.tactileSpringPress(enabled = entries.serversEnabled, pressedScale = 0.94f).semantics { if (forwardedState != null) stateDescription = forwardedState })
                }
                if (entries.issues) {
                    val issuesSelected = model.selected(ShellDestination.Issues)
                    NavigationRailItem(issuesSelected, { model.actions.onIssues?.invoke() }, enabled = entries.issuesEnabled,
                        colors = colors, icon = { RailItemIcon(issuesSelected, animationsOff) { Icon(TfIcons.Issues, null, Modifier.size(22.dp)) } }, label = { RailLabel(tr("Issues", "议题")) },
                        modifier = Modifier.tactileSpringPress(enabled = entries.issuesEnabled, pressedScale = 0.94f))
                }
                if (entries.usage) {
                    val arcs = rememberLimitArcs(model.state.providers, model.actions.limitOrder)
                    val usageSelected = model.selected(ShellDestination.Usage)
                    NavigationRailItem(usageSelected, { model.actions.onUsage?.invoke() }, colors = colors,
                        icon = { RailItemIcon(usageSelected, animationsOff) { UsageIcon(arcs) } }, label = { RailLabel(tr("Usage", "用量")) },
                        modifier = Modifier.tactileSpringPress(pressedScale = 0.94f).semantics { stateDescription = limitArcsDescription(arcs) })
                }
                if (model.actions.onSettings != null) {
                    val settingsSelected = model.selected(ShellDestination.Settings)
                    NavigationRailItem(settingsSelected, { model.actions.onSettings.invoke() }, colors = colors,
                        icon = { RailItemIcon(settingsSelected, animationsOff) { Icon(TfIcons.Settings, null, Modifier.size(22.dp)) } }, label = { RailLabel(tr("Settings", "设置")) },
                        modifier = Modifier.tactileSpringPress(pressedScale = 0.94f))
                }
            }
            HorizontalDivider(Modifier.width(32.dp).padding(bottom = 4.dp), color = c.line)
            SidebarUpdateIndicatorButton(
                clientState = model.state,
                compactIconOnly = true,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            MachineSwitcher(model)
            AppMenuButton(model)
        }
        VerticalDivider(Modifier.align(Alignment.CenterEnd), color = c.line)
    }
}

@Composable
private fun railItemColors(): NavigationRailItemColors {
    val c = Tf.colors
    return NavigationRailItemDefaults.colors(
        selectedIconColor = c.text, selectedTextColor = c.text, indicatorColor = c.accentSoft,
        unselectedIconColor = c.muted, unselectedTextColor = c.muted,
        disabledIconColor = c.muted.copy(alpha = .38f), disabledTextColor = c.muted.copy(alpha = .38f),
    )
}

@Composable
private fun RailLabel(text: String) {
    // The 80dp rail cannot widen with the font, so the scaled label stops at 14dp: "Threads", "Screens" and "Servers" stay whole at
    // font scale 2 instead of ellipsizing. Up to about 1.27x the label scales as usual.
    val density = LocalDensity.current
    val (size, line) = remember(density) {
        with(density) { minOf(11.sp.toDp(), 14.dp).toSp() to minOf(14.sp.toDp(), 20.dp).toSp() }
    }
    Text(text, Modifier.widthIn(max = 72.dp), fontFamily = TrefoilType.uiFontFamily, fontWeight = FontWeight.SemiBold, fontSize = size, lineHeight = line, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun CountBadge(count: Int, color: Color, content: @Composable () -> Unit) {
    val c = Tf.colors
    BadgedBox(badge = { if (count > 0) Badge(Modifier.clearAndSetSemantics {}, containerColor = color, contentColor = c.onAccent) { BadgeText(badgeText(count)) } }) { content() }
}

/** 56dp New thread button; disabled (muted) while threads cannot be created, for example while reconnecting. */
@Composable
private fun NewThreadRailButton(enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val targetBg = if (enabled) c.accent else c.s2
    val targetContent = if (enabled) c.onAccent else c.muted
    val bgColorState = if (animationsOff) null else animateColorAsState(targetBg, tween(160, easing = EmphasizedDecelerate), label = "newThreadRailBg")
    val contentColorState = if (animationsOff) null else animateColorAsState(targetContent, tween(160, easing = EmphasizedDecelerate), label = "newThreadRailContent")
    val plusPainter = rememberVectorPainter(TfIcons.Plus)
    val label = tr("New thread", "新建对话")
    TfTooltip(tooltipWithShortcut(label, ShortcutId.NewThread)) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = NewThreadButtonShape,
            color = Color.Transparent,
            contentColor = targetContent,
            modifier = modifier
                .size(56.dp)
                .tactileSpringPress(enabled = enabled, pressedScale = 0.93f)
                .drawBehind {
                    drawRoundRect(
                        color = bgColorState?.value ?: targetBg,
                        cornerRadius = CornerRadius(16.dp.toPx()),
                    )
                }
                .focusRing(NewThreadButtonShape)
                .handPointer(enabled)
                .semantics { contentDescription = label },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(24.dp)
                        .drawBehind {
                            with(plusPainter) {
                                draw(size = size, colorFilter = ColorFilter.tint(contentColorState?.value ?: targetContent))
                            }
                        },
                )
            }
        }
    }
}

/** Usage pill content: gauge icon without limit data, otherwise the same concentric provider rings as the thread-list chip (no text, so it fits at any font scale). */
@Composable
private fun UsageIcon(arcs: List<LimitArc>) {
    val shown = remember(arcs) { shownLimitArcs(arcs) }
    if (shown.isEmpty()) Icon(TfIcons.Gauge, null, Modifier.size(22.dp)) else LimitRings(shown)
}

/** Current machine (avatar with status, full name on up to two lines); opens the 280dp machine menu. */
@Composable
private fun MachineSwitcher(model: ShellNavModel) {
    val environment = model.state.environment ?: return
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val status = machineStatus(model.state)
    val active = model.destination == ShellDestination.Machines
    val fontScale = LocalDensity.current.fontScale
    var open by remember { mutableStateOf(false) }
    var showUpdates by remember { mutableStateOf(false) }
    val updates = currentMachineUpdateCount(model.state)
    val targetBg = if (active) c.accentSoft else c.s2
    val targetBorder = if (active) c.accent else Color.Transparent
    val avatarBgState = if (animationsOff) null else animateColorAsState(targetBg, tween(160, easing = EmphasizedDecelerate), label = "machineSwitcherBg")
    val avatarBorderState = if (animationsOff) null else animateColorAsState(targetBorder, tween(160, easing = EmphasizedDecelerate), label = "machineSwitcherBorder")
    // Ctrl+Shift+M opens this menu (the rail is the only place it lives); not again while it is open.
    RegisterShortcut(ShortcutId.MachineSwitcher, enabled = !open) { open = true }
    Box {
        val statusDesc = if (updates > 0) tr("${status.label}, updates available", "${status.label}，有可用更新") else status.label
        TfTooltip(tooltipWithShortcut("${environment.name} · ${status.label}", ShortcutId.MachineSwitcher)) {
            Column(Modifier.width(72.dp).heightIn(min = 56.dp).tactileSpringPress(pressedScale = 0.94f).clip(RailTileShape)
                .focusRing().handPointer().clickable(role = Role.Button, onClickLabel = tr("Switch machine", "切换设备")) { open = true }
                .semantics(mergeDescendants = true) { contentDescription = environment.name; stateDescription = statusDesc }
                .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp)) {
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .size(40.dp)
                            .clip(RailTileShape)
                            .drawBehind {
                                val radiusPx = 12.dp.toPx()
                                drawRoundRect(color = avatarBgState?.value ?: targetBg, cornerRadius = CornerRadius(radiusPx))
                                val border = avatarBorderState?.value ?: targetBorder
                                if (border.alpha > 0.005f) {
                                    val strokePx = 1.5.dp.toPx()
                                    val half = strokePx / 2f
                                    drawRoundRect(
                                        color = border,
                                        topLeft = Offset(half, half),
                                        size = Size(size.width - strokePx, size.height - strokePx),
                                        cornerRadius = CornerRadius((radiusPx - half).coerceAtLeast(0f)),
                                        style = Stroke(width = strokePx),
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(if (environment.ssh != null) TfIcons.Server else TfIcons.Desktop, null, Modifier.size(20.dp), tint = c.text)
                    }
                    Box(Modifier.align(Alignment.BottomEnd).size(14.dp).background(c.rail, CircleShape), contentAlignment = Alignment.Center) {
                        MachineStatusIndicator(status, size = 8.dp)
                    }
                    if (updates > 0) UpdateDot(c.rail, Modifier.align(Alignment.TopEnd).clearAndSetSemantics {})
                }
                if (fontScale < 2f) Text(environment.name.trim(), Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp), fontFamily = TrefoilType.uiFontFamily, fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp, lineHeight = 13.sp, color = c.text, textAlign = TextAlign.Center, maxLines = if (fontScale >= 1.5f) 1 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        TfDropdownMenu(open, { open = false }, Modifier.width(280.dp), offset = DpOffset(76.dp, 0.dp)) {
            MachineMenuItems(model, onUpdates = { showUpdates = true }) { open = false }
        }
        if (showUpdates) CurrentMachineUpdateDialog(model.state) { showUpdates = false }
    }
}

/** Saved machines (status, name, check on the current one), then Manage machines and Connect machine. Shared by the rail menu and the drawer. */
@Composable
internal fun ColumnScope.MachineMenuItems(model: ShellNavModel, onUpdates: () -> Unit = {}, close: () -> Unit) {
    val state = model.state
    val c = Tf.colors
    val updates = currentMachineUpdateCount(state)
    if (updates > 0) {
        DropdownMenuItem(
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(tr("Updates available…", "有可用更新…"), color = c.blue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Surface(shape = RoundedCornerShape(999.dp), color = c.blueSoft) {
                        RollingNumberText(
                            value = updates,
                            style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = c.blue,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            },
            leadingIcon = { Icon(TfIcons.Refresh, null, Modifier.size(20.dp), tint = c.blue) },
            onClick = { close(); onUpdates() },
        )
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
    }
    val active = state.environment
    val machines = remember(active, model.saved) {
        val all = if (active != null && model.saved.none { it.id == active.id }) listOf(active) + model.saved else model.saved
        all.pinnedFirst()
    }
    machines.forEach { environment ->
        val current = environment.id == active?.id
        val status = if (current) machineStatus(state) else machineStatus(environment, state, model.probes)
        val currentMachineDesc = tr("${status.label}, current machine", "${status.label}，当前设备")
        val pinnedSuffix = if (environment.pinned) tr(", pinned", "，已置顶") else ""
        DropdownMenuItem(
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(environment.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    PinnedMark(environment.pinned)
                }
            },
            leadingIcon = { Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { MachineStatusIndicator(status) } },
            trailingIcon = if (current) ({ Icon(TfIcons.Check, null, Modifier.size(18.dp), tint = c.accent) }) else null,
            enabled = !state.busy || current,
            modifier = Modifier.semantics { stateDescription = (if (current) currentMachineDesc else status.label) + pinnedSuffix },
            onClick = { close(); if (!current) model.onSelectMachine(environment) },
        )
    }
    if (machines.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
    DropdownMenuItem(text = { Text(tr("Manage machines & routes…", "管理设备与路线…")) }, leadingIcon = { Icon(TfIcons.Desktop, null, Modifier.size(20.dp)) },
        onClick = { close(); model.actions.onMachines() })
    DropdownMenuItem(text = { Text(tr("Connect machine", "连接设备")) }, enabled = model.entries.connectEnabled, leadingIcon = { Icon(TfIcons.Plus, null, Modifier.size(20.dp)) },
        onClick = { close(); model.actions.onConnectMachine() })
}

@Composable
private fun AppMenuButton(model: ShellNavModel) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(top = 4.dp)) {
        TfIconButton(TfIcons.More, tr("More", "更多"), { open = true }, iconSize = 22.dp, tint = Tf.colors.muted)
        TfDropdownMenu(open, { open = false }) {
            ShellMenuItems(model.state, model.actions) { open = false }
            model.onShortcuts?.let { show ->
                DropdownMenuItem(text = { Text(tr("Keyboard shortcuts", "键盘快捷键")) }, trailingIcon = { shortcutHint(ShortcutId.ShowShortcuts)?.let { Text(it, style = TrefoilType.meta, color = Tf.colors.muted) } },
                    onClick = { open = false; show() })
            }
        }
    }
}

/** 300dp modal drawer for two panes without a rail (600-779dp): the rail's destinations and machine actions. */
internal val ShellDrawerWidth = 300.dp

@Composable
internal fun ShellDrawerSheet(model: ShellNavModel, drawerState: DrawerState, close: () -> Unit) {
    val c = Tf.colors
    val entries = model.entries
    var showUpdates by remember { mutableStateOf(false) }
    val navTitle = tr("Navigation", "导航")
    ModalDrawerSheet(drawerState, Modifier.width(ShellDrawerWidth).semantics { paneTitle = navTitle }, drawerContainerColor = c.sheet, drawerContentColor = c.text) {
        Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp)) {
            Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TrefoilMark(Modifier.size(28.dp), color = c.accent)
                Text("Temu3Code", style = MaterialTheme.typography.titleLarge, color = c.text, modifier = Modifier.semantics { heading() })
            }
            val colors = NavigationDrawerItemDefaults.colors(
                selectedContainerColor = c.accentSoft, unselectedContainerColor = Color.Transparent,
                selectedIconColor = c.text, unselectedIconColor = c.muted, selectedTextColor = c.text, unselectedTextColor = c.text,
                selectedBadgeColor = c.text, unselectedBadgeColor = c.muted,
            )
            fun go(action: (() -> Unit)?): () -> Unit = { close(); action?.invoke() }
            val inboxCount = LocalInboxUi.current.aggregation.totalNeedsYou.takeIf { it > 0 } ?: model.actions.inboxNeedsYou
            val inboxNeedState = inboxCount.takeIf { it > 0 }?.let { tr("$it need you across machines", "跨主机 $it 个需要处理") }
            val needsYouState = model.needsYou.takeIf { it > 0 }?.let { tr("$it need you", "$it 个需要处理") }
            val forwardsState = model.forwards.takeIf { it > 0 }?.let { tr("$it forwarded", "已转发 $it 个") }
            if (entries.inbox) DrawerItem(tr("Inbox", "收件箱"), TfIcons.Inbox, model.selected(ShellDestination.Inbox), true, colors, go(model.actions.onInbox),
                badge = inboxCount.takeIf { it > 0 }?.let { n -> { DrawerCount(n, c.amber) } }, state = inboxNeedState)
            DrawerItem(tr("Threads", "对话"), TfIcons.Threads, model.selected(ShellDestination.Threads), true, colors, go(model.onThreads),
                badge = model.needsYou.takeIf { it > 0 }?.let { n -> { DrawerCount(n, c.amber) } }, state = needsYouState)
            if (entries.screens) DrawerItem(tr("Screens", "屏幕"), TfIcons.Screens, model.selected(ShellDestination.Screens), entries.screensEnabled, colors, go(model.actions.onScreens))
            if (entries.servers) DrawerItem(tr("Servers", "服务"), TfIcons.Globe, model.selected(ShellDestination.Servers), entries.serversEnabled, colors, go(model.actions.onDevServers),
                badge = model.forwards.takeIf { it > 0 }?.let { n -> { DrawerCount(n, c.accent) } }, state = forwardsState)
            val actions = model.actions
            if (entries.issues) DrawerItem(tr("Issues", "议题"), TfIcons.Issues, model.selected(ShellDestination.Issues), entries.issuesEnabled, colors, go(actions.onIssues))
            if (actions.onPullRequests != null) DrawerItem(tr("Pull requests", "拉取请求"), TfIcons.Branch, false, !model.state.busy, colors, go(actions.onPullRequests))
            if (entries.usage) {
                val arcs = rememberLimitArcs(model.state.providers, actions.limitOrder)
                DrawerItem(tr("Usage", "用量"), TfIcons.Gauge, model.selected(ShellDestination.Usage), true, colors, go(actions.onUsage),
                    badge = tightestLimitArc(arcs)?.let { arc -> { RollingNumberText(arc.remainingPercent, style = TrefoilType.meta, color = arc.pace.color(c), suffix = "%") } }, state = limitArcsDescription(arcs))
            }
            if (actions.onSettings != null) DrawerItem(tr("Settings", "设置"), TfIcons.Settings, model.selected(ShellDestination.Settings), true, colors, go(actions.onSettings))
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.line)
            Text(tr("Machines", "设备"), style = TrefoilType.meta, color = c.muted, modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp).semantics { heading() })
            MachineMenuItems(model, onUpdates = { showUpdates = true }, close = close)
            if (showUpdates) CurrentMachineUpdateDialog(model.state) { showUpdates = false }
            McpSettingsMenuItem(model.state, close)
            if (actions.onSwipeActions != null) DropdownMenuItem(text = { Text(tr("Swipe actions…", "滑动操作…")) },
                leadingIcon = { Icon(TfIcons.Settings, null, Modifier.size(20.dp)) },
                onClick = { close(); actions.onSwipeActions.invoke() })
            val showKeepConnected = !actions.isDesktop && actions.onKeepConnectedChange != null
            val showAgentNotifications = !actions.isDesktop && actions.onAgentNotificationsChange != null
            if (showKeepConnected || showAgentNotifications || actions.onDisconnect != null) HorizontalDivider(Modifier.padding(vertical = 4.dp), color = c.line)
            if (showKeepConnected) DropdownMenuItem(text = { Text(tr("Keep connected in background", "后台保持连接")) },
                trailingIcon = { Checkbox(checked = actions.keepConnected, onCheckedChange = null) },
                onClick = { close(); actions.onKeepConnectedChange?.invoke(!actions.keepConnected) })
            if (showAgentNotifications) DropdownMenuItem(text = { Text(tr("Notify about agent activity", "开启代理通知")) },
                trailingIcon = { Checkbox(checked = actions.agentNotifications, onCheckedChange = null) },
                onClick = { close(); actions.onAgentNotificationsChange?.invoke(!actions.agentNotifications) })
            if (showAgentNotifications && actions.onAgentNotificationsOnlyWhenNeededChange != null && actions.agentNotifications) DropdownMenuItem(
                text = { Text(tr("Only when a thread needs me", "仅在需要我处理时提醒")) },
                trailingIcon = { Checkbox(checked = actions.agentNotificationsOnlyWhenNeeded, onCheckedChange = null) },
                onClick = { close(); actions.onAgentNotificationsOnlyWhenNeededChange.invoke(!actions.agentNotificationsOnlyWhenNeeded) })
            if (actions.onDisconnect != null) DropdownMenuItem(text = { Text(tr("Disconnect machine", "断开设备连接")) },
                leadingIcon = { Icon(TfIcons.Disconnect, null, Modifier.size(20.dp)) }, onClick = { close(); actions.onDisconnect.invoke() })
        }
    }
}

@Composable
private fun DrawerItem(
    label: String, icon: ImageVector, selected: Boolean, enabled: Boolean, colors: NavigationDrawerItemColors, onClick: () -> Unit,
    badge: (@Composable () -> Unit)? = null, state: String? = null,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val targetContainer = if (selected) c.accentSoft else Color.Transparent
    val targetIconColor = if (selected) c.text else c.muted
    val containerState = if (animationsOff) null else animateColorAsState(
        targetValue = targetContainer,
        animationSpec = tween(160, easing = EmphasizedDecelerate),
        label = "drawerItemContainer",
    )
    val iconColorState = if (animationsOff) null else animateColorAsState(
        targetValue = targetIconColor,
        animationSpec = tween(160, easing = EmphasizedDecelerate),
        label = "drawerItemIcon",
    )
    val iconPainter = rememberVectorPainter(icon)
    val effectiveColors = if (animationsOff) {
        colors
    } else {
        NavigationDrawerItemDefaults.colors(
            selectedContainerColor = Color.Transparent,
            unselectedContainerColor = Color.Transparent,
            selectedIconColor = c.text,
            unselectedIconColor = c.muted,
            selectedTextColor = c.text,
            unselectedTextColor = c.text,
            selectedBadgeColor = c.text,
            unselectedBadgeColor = c.muted,
        )
    }
    // NavigationDrawerItem has no enabled flag: a disabled entry is dimmed and ignores taps.
    NavigationDrawerItem(
        label = { Text(label, color = if (enabled) Color.Unspecified else c.muted.copy(alpha = .38f)) },
        selected = selected, onClick = { if (enabled) onClick() }, colors = effectiveColors, badge = badge,
        icon = {
            val disabledTint = c.muted.copy(alpha = .38f)
            Box(
                Modifier
                    .size(22.dp)
                    .drawBehind {
                        val tint = if (enabled) (iconColorState?.value ?: targetIconColor) else disabledTint
                        with(iconPainter) {
                            draw(size = size, colorFilter = ColorFilter.tint(tint))
                        }
                    },
            )
        },
        modifier = Modifier
            .tactileSpringPress(enabled = enabled, pressedScale = 0.97f)
            .then(
                if (animationsOff) Modifier else Modifier.drawBehind {
                    val bg = containerState?.value ?: targetContainer
                    if (bg.alpha > 0.004f) {
                        drawRoundRect(color = bg, cornerRadius = CornerRadius(size.height / 2f))
                    }
                },
            )
            .semantics {
                if (state != null) stateDescription = state
                if (!enabled) disabled()
            },
    )
}

@Composable
private fun DrawerCount(count: Int, color: Color) {
    val c = Tf.colors
    Badge(Modifier.clearAndSetSemantics {}, containerColor = color, contentColor = c.onAccent) { RollingNumericText(badgeText(count)) }
}

/** The conversation header's own back arrow (same icon, size and description), kept beside "Show thread list" for a subagent child. */
@Composable
internal fun ParentBackButton(otherNeedsYou: Int, onClick: () -> Unit) {
    val c = Tf.colors
    TfTooltip(backDescription(otherNeedsYou)) {
        IconButton(onClick = onClick, modifier = Modifier.size(44.dp).tactileSpringPress(pressedScale = 0.93f).focusRing().handPointer()) {
            BadgedBox(badge = {
                if (otherNeedsYou > 0) Badge(Modifier.clearAndSetSemantics {}, containerColor = c.amber, contentColor = c.onAccent) { RollingNumericText(if (otherNeedsYou > 9) "9+" else otherNeedsYou.toString()) }
            }) { Icon(TfIcons.Back, backDescription(otherNeedsYou), Modifier.size(22.dp)) }
        }
    }
}

/** Leading conversation-header control while the thread list is collapsed: shows the list again, with the needs-you count. */
@Composable
internal fun ShowThreadListButton(needsYou: Int, onClick: () -> Unit, focus: FocusRequester? = null) {
    val c = Tf.colors
    val label = if (needsYou > 0) tr("Show thread list, $needsYou need you", "显示对话列表，$needsYou 个需要处理") else tr("Show thread list", "显示对话列表")
    TfTooltip(tooltipWithShortcut(tr("Show thread list", "显示对话列表"), ShortcutId.ToggleThreadList)) {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp).tactileSpringPress(pressedScale = 0.93f).focusRing().handPointer().then(if (focus != null) Modifier.focusRequester(focus) else Modifier)) {
            BadgedBox(badge = {
                if (needsYou > 0) Badge(Modifier.clearAndSetSemantics {}, containerColor = c.amber, contentColor = c.onAccent) { BadgeText(if (needsYou > 9) "9+" else needsYou.toString()) }
            }) { Icon(TfIcons.PanelLeft, label, Modifier.size(22.dp)) }
        }
    }
}

/** Label of the conversation header's "Full screen" action and its thread-menu entry. */
internal const val FullScreenLabel = "Full screen"

/**
 * Trailing conversation-header control while the thread list shows beside the conversation: hides the list so the conversation fills
 * the window (on a hinged window it spans the hinge). [ShowThreadListButton] takes its place in the leading slot to undo it.
 */
@Composable
internal fun FullScreenButton(onClick: () -> Unit) {
    val label = tr(FullScreenLabel, "全屏")
    TfIconButton(TfIcons.Expand, label, onClick, Modifier.size(48.dp).tactileSpringPress(pressedScale = 0.93f), iconSize = 22.dp,
        tooltip = tooltipWithShortcut(label, ShortcutId.ToggleThreadList))
}

// ---- Desktop single-sidebar integrated chrome (macOS traffic-light safe bar, Windows custom controls, compact footer) ----

private val DesktopCompactButtonShape = RoundedCornerShape(8.dp)

private val ShortcutHelpIcon: ImageVector by lazy {
    ImageVector.Builder("shortcutHelp", 24.dp, 24.dp, 24f, 24f).apply {
        val nodes = PathParser().parsePathString(
            "M12 21a9 9 0 1 0 0-18a9 9 0 0 0 0 18zM9.2 9.4a2.8 2.8 0 0 1 5.4 1c0 1.9-2.6 2.1-2.6 3.8M12 17.2h.01",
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

private val WinMinimizeIcon: ImageVector by lazy {
    ImageVector.Builder("winMinimize", 16.dp, 16.dp, 16f, 16f).apply {
        addPath(
            pathData = PathParser().parsePathString("M3.5 8.5h9").toNodes(),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.25f,
            strokeLineCap = StrokeCap.Round,
        )
    }.build()
}

private val WinMaximizeIcon: ImageVector by lazy {
    ImageVector.Builder("winMaximize", 16.dp, 16.dp, 16f, 16f).apply {
        addPath(
            pathData = PathParser().parsePathString("M3.5 3.5h9v9h-9z").toNodes(),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.25f,
            strokeLineJoin = StrokeJoin.Round,
        )
    }.build()
}

private val WinRestoreIcon: ImageVector by lazy {
    ImageVector.Builder("winRestore", 16.dp, 16.dp, 16f, 16f).apply {
        addPath(
            pathData = PathParser().parsePathString("M3.5 5.5h7v7h-7zM5.5 5.5v-2h7v7h-2").toNodes(),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.25f,
            strokeLineJoin = StrokeJoin.Round,
        )
    }.build()
}

private val WinCloseIcon: ImageVector by lazy {
    ImageVector.Builder("winClose", 16.dp, 16.dp, 16f, 16f).apply {
        addPath(
            pathData = PathParser().parsePathString("M4 4l8 8M12 4l-8 8").toNodes(),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.35f,
            strokeLineCap = StrokeCap.Round,
        )
    }.build()
}

/**
 * Integrated top titlebar strip sitting above the left sidebar on macOS/Linux (hiddenInset style):
 * reserves traffic-light safe space, provides back/forward navigation, window drag region,
 * quick new-thread button, and sidebar collapse button.
 */
@Composable
internal fun DesktopSidebarHeaderChrome(
    chrome: DesktopWindowChrome,
    model: ShellNavModel,
    onCollapseSidebar: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    Row(
        modifier = chrome.titleBarDragModifier(
            modifier
                .fillMaxWidth()
                .height(chrome.titleBarHeightDp.dp)
                .background(if (c.hasBackdrop) c.s1.copy(alpha = 0.52f) else c.bg)
                .padding(start = 8.dp, end = 6.dp),
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (chrome.trafficLightInsetDp > 0f) {
            Spacer(Modifier.width(chrome.trafficLightInsetDp.dp))
        }
        DesktopChromeMiniButton(
            icon = TfIcons.ChevronLeft,
            label = tr("Back", "后退"),
            enabled = chrome.canGoBack && chrome.onGoBack != null,
            onClick = { chrome.onGoBack?.invoke() },
        )
        DesktopChromeMiniButton(
            icon = TfIcons.ChevronRight,
            label = tr("Forward", "前进"),
            enabled = chrome.canGoForward && chrome.onGoForward != null,
            onClick = { chrome.onGoForward?.invoke() },
        )
        Spacer(Modifier.weight(1f))
        DesktopChromeMiniButton(
            icon = TfIcons.SquarePen,
            label = tooltipWithShortcut(tr("New thread", "新建对话"), ShortcutId.NewThread),
            enabled = model.entries.newThreadEnabled,
            onClick = model.onNewThread,
        )
        if (onCollapseSidebar != null) {
            DesktopChromeMiniButton(
                icon = TfIcons.PanelLeft,
                label = tooltipWithShortcut(tr("Hide sidebar", "隐藏侧边栏"), ShortcutId.ToggleThreadList),
                enabled = true,
                onClick = onCollapseSidebar,
            )
        }
    }
}

/**
 * Integrated full-width or collapsed-sidebar top strip for Desktop:
 * - On macOS when sidebar is collapsed or on a full-window secondary route, protects the 76dp traffic-light
 *   safe zone and exposes expand-sidebar, back-to-threads, and history back/forward controls.
 * - On Windows renders the unified 38dp draggable titlebar with Windows 11 minimize/maximize/close controls
 *   (or reserves 138dp trailing space when JBR native CustomTitleBar renders the OS controls).
 */
@Composable
internal fun DesktopWindowTopStrip(
    chrome: DesktopWindowChrome,
    showExpandSidebar: Boolean,
    showCollapseSidebar: Boolean,
    showBackToThreads: Boolean,
    needsYou: Int,
    title: String?,
    onExpandSidebar: () -> Unit,
    onCollapseSidebar: () -> Unit,
    onBackToThreads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = chrome.titleBarDragModifier(
                Modifier
                    .fillMaxWidth()
                    .height(chrome.titleBarHeightDp.dp)
                    .background(if (c.hasBackdrop) c.s1.copy(alpha = 0.72f) else c.s1),
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.padding(start = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (chrome.trafficLightInsetDp > 0f) {
                    Spacer(Modifier.width(chrome.trafficLightInsetDp.dp))
                }
                if (chrome.isWindows && !showExpandSidebar && !showCollapseSidebar) {
                    TrefoilMark(Modifier.padding(end = 6.dp).size(18.dp), color = c.accent)
                }
                if (showExpandSidebar) {
                    DesktopChromeMiniButton(
                        icon = TfIcons.PanelLeft,
                        label = tooltipWithShortcut(tr("Show sidebar", "展开侧边栏"), ShortcutId.ToggleThreadList),
                        enabled = true,
                        badgeCount = needsYou,
                        badgeColor = c.amber,
                        onClick = onExpandSidebar,
                    )
                } else if (showCollapseSidebar) {
                    DesktopChromeMiniButton(
                        icon = TfIcons.PanelLeft,
                        label = tooltipWithShortcut(tr("Hide sidebar", "隐藏侧边栏"), ShortcutId.ToggleThreadList),
                        enabled = true,
                        onClick = onCollapseSidebar,
                    )
                }
                if (showBackToThreads) {
                    TfTooltip(tr("Back to threads", "返回会话列表")) {
                        Row(
                            Modifier
                                .height(28.dp)
                                .clip(DesktopCompactButtonShape)
                                .background(c.s2.copy(alpha = 0.7f))
                                .handPointer()
                                .focusRing(DesktopCompactButtonShape)
                                .clickable(role = Role.Button, onClick = onBackToThreads)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(TfIcons.Threads, null, Modifier.size(14.dp), tint = c.text)
                            Text(
                                tr("Threads", "会话"),
                                style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                color = c.text,
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(Modifier.width(2.dp))
                }
                DesktopChromeMiniButton(
                    icon = TfIcons.ChevronLeft,
                    label = tr("Back", "后退"),
                    enabled = chrome.canGoBack && chrome.onGoBack != null,
                    onClick = { chrome.onGoBack?.invoke() },
                )
                DesktopChromeMiniButton(
                    icon = TfIcons.ChevronRight,
                    label = tr("Forward", "前进"),
                    enabled = chrome.canGoForward && chrome.onGoForward != null,
                    onClick = { chrome.onGoForward?.invoke() },
                )
            }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                if (!title.isNullOrBlank()) {
                    Text(
                        text = title,
                        style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
            if (chrome.isWindows) {
                if (chrome.onCloseWindow != null) {
                    WindowsCaptionControls(
                        isMaximized = chrome.isMaximized,
                        onMinimize = { chrome.onMinimizeWindow?.invoke() },
                        onToggleMaximize = { chrome.onToggleMaximizeWindow?.invoke() },
                        onClose = { chrome.onCloseWindow.invoke() },
                    )
                } else {
                    // Reserve trailing space for JBR native CustomTitleBar caption buttons.
                    Spacer(Modifier.width(138.dp))
                }
            }
        }
        HorizontalDivider(thickness = 0.75.dp, color = c.line.copy(alpha = 0.7f))
    }
}

@Composable
private fun WindowsCaptionControls(
    isMaximized: Boolean,
    onMinimize: () -> Unit,
    onToggleMaximize: () -> Unit,
    onClose: () -> Unit,
) {
    val c = Tf.colors
    val closeHoverBg = Color(0xFFE81123)
    Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
        WindowsCaptionButton(
            icon = WinMinimizeIcon,
            label = tr("Minimize", "最小化"),
            hoverBg = c.s2,
            hoverTint = c.text,
            onClick = onMinimize,
        )
        WindowsCaptionButton(
            icon = if (isMaximized) WinRestoreIcon else WinMaximizeIcon,
            label = if (isMaximized) tr("Restore", "还原") else tr("Maximize", "最大化"),
            hoverBg = c.s2,
            hoverTint = c.text,
            onClick = onToggleMaximize,
        )
        WindowsCaptionButton(
            icon = WinCloseIcon,
            label = tr("Close", "关闭"),
            hoverBg = closeHoverBg,
            hoverTint = Color.White,
            onClick = onClose,
        )
    }
}

/** Coroutine-free hover and primary-press state for compact desktop chrome buttons. */
@Stable
private class HoverFlagState {
    var hovered by mutableStateOf(false)
    var pressed by mutableStateOf(false)
}

private data class HoverFlagElement(
    val state: HoverFlagState,
) : ModifierNodeElement<HoverFlagNode>() {
    override fun create(): HoverFlagNode = HoverFlagNode(state)

    override fun update(node: HoverFlagNode) {
        node.updateState(state)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "trackHoverFlag"
    }
}

private class HoverFlagNode(
    private var state: HoverFlagState,
) : Modifier.Node(), PointerInputModifierNode {

    fun updateState(next: HoverFlagState) {
        if (state === next) return
        state.hovered = false
        state.pressed = false
        state = next
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (pass != PointerEventPass.Initial) return
        when (pointerEvent.type) {
            PointerEventType.Enter -> state.hovered = true
            PointerEventType.Exit -> {
                state.hovered = false
                state.pressed = false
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
    }

    override fun onDetach() {
        state.hovered = false
        state.pressed = false
    }
}

@Composable
private fun WindowsCaptionButton(
    icon: ImageVector,
    label: String,
    hoverBg: Color,
    hoverTint: Color,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val hoverState = remember { HoverFlagState() }
    val iconPainter = rememberVectorPainter(icon)
    Box(
        Modifier
            .width(46.dp)
            .fillMaxHeight()
            .drawBehind {
                if (hoverState.hovered) drawRect(hoverBg)
            }
            .then(HoverFlagElement(hoverState))
            .handPointer()
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(14.dp)
                .drawBehind {
                    with(iconPainter) {
                        draw(size = size, colorFilter = ColorFilter.tint(if (hoverState.hovered) hoverTint else c.muted))
                    }
                },
        )
    }
}

/**
 * Official T3 Code `SidebarChromeFooter`-inspired compact 40dp bottom toolbar pinned to the foot of the
 * single desktop sidebar: machine switcher, Inbox (with needs-you badge), Dev Servers, Issues, Pull Requests,
 * Screens, Usage, keyboard shortcuts `?`, and Settings.
 */
@Composable
internal fun DesktopSidebarFooter(
    model: ShellNavModel,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val entries = model.entries
    val inboxCount = LocalInboxUi.current.aggregation.totalNeedsYou.takeIf { it > 0 } ?: model.actions.inboxNeedsYou
    val environment = model.state.environment
    var machineMenuOpen by remember { mutableStateOf(false) }
    var showUpdates by remember { mutableStateOf(false) }
    val updates = currentMachineUpdateCount(model.state)
    if (environment != null) {
        RegisterShortcut(ShortcutId.MachineSwitcher, enabled = !machineMenuOpen) { machineMenuOpen = true }
    }
    Column(modifier.fillMaxWidth().background(if (c.hasBackdrop) c.s1.copy(alpha = 0.78f) else c.s1)) {
        HorizontalDivider(thickness = 0.75.dp, color = c.line)
        Row(
            Modifier
                .fillMaxWidth()
                .height(40.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Machine status / switcher button
            if (environment != null) {
                val status = machineStatus(model.state)
                val active = model.destination == ShellDestination.Machines
                Box {
                    val machineTooltip = tooltipWithShortcut(
                        "${environment.name} · ${status.label}",
                        ShortcutId.MachineSwitcher,
                    )
                    TfTooltip(machineTooltip) {
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(DesktopCompactButtonShape)
                                .background(if (active) c.accentSoft else Color.Transparent)
                                .focusRing(DesktopCompactButtonShape)
                                .handPointer()
                                .desktopSidebarClickable(
                                    hoverColor = if (active) Color.Transparent else c.s2,
                                    onClickLabel = tr("Switch machine", "切换设备"),
                                ) {
                                    machineMenuOpen = true
                                }
                                .semantics { contentDescription = environment.name },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (environment.ssh != null) TfIcons.Server else TfIcons.Desktop,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (active) c.accent else c.text,
                            )
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(2.dp)
                                    .size(9.dp)
                                    .background(c.s1, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                MachineStatusIndicator(status, size = 6.dp)
                            }
                            if (updates > 0) {
                                UpdateDot(c.s1, Modifier.align(Alignment.TopEnd).clearAndSetSemantics {})
                            }
                        }
                    }
                    TfDropdownMenu(
                        expanded = machineMenuOpen,
                        onDismissRequest = { machineMenuOpen = false },
                        modifier = Modifier.width(280.dp),
                        offset = DpOffset(0.dp, (-4).dp),
                    ) {
                        MachineMenuItems(model, onUpdates = { showUpdates = true }) { machineMenuOpen = false }
                    }
                    if (showUpdates) CurrentMachineUpdateDialog(model.state) { showUpdates = false }
                }
                Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(16.dp).background(c.line.copy(alpha = 0.8f)))
            }

            // Middle compact destination icons (horizontally scrollable if sidebar is dragged very narrow)
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (entries.inbox) {
                    DesktopChromeMiniButton(
                        icon = TfIcons.Inbox,
                        label = tr("Inbox", "收件箱"),
                        selected = model.selected(ShellDestination.Inbox),
                        badgeCount = inboxCount,
                        badgeColor = c.amber,
                        onClick = { model.actions.onInbox?.invoke() },
                    )
                }
                if (entries.servers) {
                    DesktopChromeMiniButton(
                        icon = TfIcons.Globe,
                        label = tooltipWithShortcut(tr("Dev servers", "开发服务"), ShortcutId.GoServers),
                        selected = model.selected(ShellDestination.Servers),
                        enabled = entries.serversEnabled,
                        badgeCount = model.forwards,
                        badgeColor = c.accent,
                        onClick = { model.actions.onDevServers?.invoke() },
                    )
                }
                if (entries.issues) {
                    DesktopChromeMiniButton(
                        icon = TfIcons.Issues,
                        label = tr("Issues", "议题"),
                        selected = model.selected(ShellDestination.Issues),
                        enabled = entries.issuesEnabled,
                        onClick = { model.actions.onIssues?.invoke() },
                    )
                }
                if (model.actions.onPullRequests != null) {
                    DesktopChromeMiniButton(
                        icon = TfIcons.PullRequest,
                        label = tr("Pull requests", "拉取请求"),
                        enabled = !model.state.busy,
                        onClick = { model.actions.onPullRequests.invoke() },
                    )
                }
                if (entries.screens) {
                    DesktopChromeMiniButton(
                        icon = TfIcons.Screens,
                        label = tooltipWithShortcut(tr("Screens", "屏幕"), ShortcutId.GoScreens),
                        selected = model.selected(ShellDestination.Screens),
                        enabled = entries.screensEnabled,
                        onClick = { model.actions.onScreens?.invoke() },
                    )
                }
                if (entries.usage) {
                    val arcs = rememberLimitArcs(model.state.providers, model.actions.limitOrder)
                    val shownArcs = remember(arcs) { shownLimitArcs(arcs) }
                    val usageSelected = model.selected(ShellDestination.Usage)
                    val usageTooltip = tooltipWithShortcut(tr("Limits & usage", "额度与用量"), ShortcutId.GoUsage)
                    TfTooltip(usageTooltip) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(DesktopCompactButtonShape)
                                .background(if (usageSelected) c.accentSoft else Color.Transparent)
                                .focusRing(DesktopCompactButtonShape)
                                .handPointer()
                                .desktopSidebarClickable(
                                    hoverColor = if (usageSelected) Color.Transparent else c.s2,
                                    onClickLabel = usageTooltip,
                                ) {
                                    model.actions.onUsage?.invoke()
                                }
                                .semantics {
                                    contentDescription = usageTooltip
                                    stateDescription = limitArcsDescription(arcs)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (shownArcs.isEmpty()) {
                                Icon(TfIcons.Gauge, null, Modifier.size(16.dp), tint = if (usageSelected) c.accent else c.muted)
                            } else {
                                Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                                    LimitRings(shownArcs)
                                }
                            }
                        }
                    }
                }
            }

            // Trailing utility icons: update indicator (when available), shortcuts cheat-sheet `?`, and Settings
            SidebarUpdateIndicatorButton(
                clientState = model.state,
                compactIconOnly = true,
            )
            model.onShortcuts?.let { showShortcuts ->
                DesktopChromeMiniButton(
                    icon = ShortcutHelpIcon,
                    label = tooltipWithShortcut(tr("Keyboard shortcuts", "键盘快捷键"), ShortcutId.ShowShortcuts),
                    onClick = showShortcuts,
                )
            }
            if (model.actions.onSettings != null) {
                DesktopChromeMiniButton(
                    icon = TfIcons.Settings,
                    label = tooltipWithShortcut(tr("Settings", "设置"), ShortcutId.OpenSettings),
                    selected = model.selected(ShellDestination.Settings),
                    onClick = { model.actions.onSettings.invoke() },
                )
            }
        }
    }
}

@Composable
private fun DesktopChromeMiniButton(
    icon: ImageVector,
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    badgeCount: Int = 0,
    badgeColor: Color = Tf.colors.amber,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val hoverState = remember { HoverFlagState() }
    val pressColor = c.text.copy(alpha = 0.09f)
    val iconPainter = rememberVectorPainter(icon)
    TfTooltip(label) {
        Box(
            Modifier
                .size(28.dp)
                .clip(DesktopCompactButtonShape)
                .drawBehind {
                    val cornerRadius = CornerRadius(8.dp.toPx())
                    val bg = when {
                        selected -> c.accentSoft
                        hoverState.hovered && enabled -> c.s2.copy(alpha = 0.85f)
                        else -> Color.Transparent
                    }
                    if (bg.alpha > 0f) {
                        drawRoundRect(color = bg, cornerRadius = cornerRadius)
                    }
                    if (hoverState.pressed && enabled) {
                        drawRoundRect(color = pressColor, cornerRadius = cornerRadius)
                    }
                }
                .then(HoverFlagElement(hoverState))
                .focusRing(DesktopCompactButtonShape)
                .handPointer(enabled)
                .clickable(
                    enabled = enabled,
                    interactionSource = null,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = label,
                    onClick = onClick,
                )
                .semantics {
                    contentDescription = label
                    if (!enabled) disabled()
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(16.dp)
                    .drawBehind {
                        val tint = when {
                            !enabled -> c.muted.copy(alpha = 0.36f)
                            selected -> c.accent
                            hoverState.hovered -> c.text
                            else -> c.muted
                        }
                        with(iconPainter) {
                            draw(size = size, colorFilter = ColorFilter.tint(tint))
                        }
                    },
            )
            if (badgeCount > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 2.dp, end = 2.dp)
                        .heightIn(min = 12.dp)
                        .widthIn(min = 12.dp)
                        .clip(CircleShape)
                        .background(badgeColor)
                        .padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (badgeCount > 9) "9+" else badgeCount.toString(),
                        style = TrefoilType.meta.copy(fontSize = 8.5.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold),
                        color = c.onAccent,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
