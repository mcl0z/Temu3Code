/* Ctrl+Tab recent-thread MRU switcher adapted from T3 Code web `recentThreads/` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.ui.ProjectTile
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.RowMark
import com.tajchert.trefoil.ui.StatusDot
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfMotion
import com.tajchert.trefoil.ui.ThreadGroupIconView
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.relativeThreadTime
import com.tajchert.trefoil.ui.rememberAnimationsOff
import com.tajchert.trefoil.ui.tactileSpringPress
import com.tajchert.trefoil.ui.threadGroupColorSpec
import com.tajchert.trefoil.ui.threadGroupIconColor
import com.tajchert.trefoil.ui.threadIndicator
import com.tajchert.trefoil.ui.threadRowMark
import com.tajchert.trefoil.ui.tr
import com.tajchert.trefoil.ui.validThreadInstant

internal const val RECENT_THREAD_LIMIT = 10
internal const val RECENT_THREAD_HISTORY_CAP = 50
internal const val RECENT_SWITCHER_SHOW_DELAY_MS = 200L

internal data class RecentThreadOrder(
    val ids: List<String>,
    val ownCount: Int,
)

/** Moves [threadId] to the front of the MRU visit stack (deduplicated, bounded). */
internal fun recordRecentThreadVisit(visits: List<String>, threadId: String): List<String> {
    if (threadId.isBlank()) return visits
    if (visits.firstOrNull() == threadId) return visits
    return buildList(minOf(visits.size + 1, RECENT_THREAD_HISTORY_CAP)) {
        add(threadId)
        for (id in visits) {
            if (id != threadId && size < RECENT_THREAD_HISTORY_CAP) add(id)
        }
    }
}

private fun recentThreadActivityMillis(thread: ThreadSummary): Long =
    validThreadInstant(thread.updatedAt ?: thread.latestRunCompletedAt ?: thread.createdAt) ?: 0L

/**
 * Builds the Ctrl+Tab candidate list (up to [RECENT_THREAD_LIMIT]):
 * recently visited visible threads come first ([RecentThreadOrder.ownCount]), followed by the most
 * recently active remaining threads.
 */
internal fun recentThreadOrder(
    visits: List<String>,
    threads: List<ThreadSummary>,
    currentThreadId: String? = null,
): RecentThreadOrder {
    val openable = threads.filter {
        !it.archived && it.archivedAt == null && it.deletedAt == null &&
            it.relationshipToParent != "subagent" && !it.sideChat && !it.workflowStep
    }
    if (openable.isEmpty()) return RecentThreadOrder(emptyList(), 0)
    val visibleIds = openable.mapTo(HashSet()) { it.id }
    val seededVisits = if (currentThreadId != null && currentThreadId in visibleIds) {
        recordRecentThreadVisit(visits, currentThreadId)
    } else {
        visits
    }
    val keys = ArrayList<String>(RECENT_THREAD_LIMIT)
    val seen = HashSet<String>(RECENT_THREAD_LIMIT)
    for (id in seededVisits) {
        if (id in visibleIds && seen.add(id)) {
            keys.add(id)
            if (keys.size >= RECENT_THREAD_LIMIT) break
        }
    }
    val ownCount = keys.size
    if (keys.size < RECENT_THREAD_LIMIT) {
        val sortedFill = openable.sortedByDescending(::recentThreadActivityMillis)
        for (thread in sortedFill) {
            if (keys.size >= RECENT_THREAD_LIMIT) break
            if (seen.add(thread.id)) keys.add(thread.id)
        }
    }
    return RecentThreadOrder(ids = keys, ownCount = ownCount)
}

internal data class RecentSwitcherOpen(
    val order: List<String>,
    val highlight: Int,
    val shown: Boolean,
    val covered: Boolean,
)

internal sealed interface RecentSwitcherEvent {
    data class Tab(val backwards: Boolean) : RecentSwitcherEvent
    data object Show : RecentSwitcherEvent
    data object Commit : RecentSwitcherEvent
    data class Choose(val index: Int) : RecentSwitcherEvent
    data object Cancel : RecentSwitcherEvent
}

internal data class RecentSwitcherResult(
    val state: RecentSwitcherOpen?,
    val switchTo: String?,
)

private val ClosedSwitcherResult = RecentSwitcherResult(state = null, switchTo = null)

/** Opens the MRU switcher on the first Ctrl+Tab press (hidden until held 200ms or tabbed again). */
internal fun openRecentSwitcher(
    order: List<String>,
    backwards: Boolean,
    covered: Boolean,
    ownCount: Int,
): RecentSwitcherResult {
    if (order.isEmpty() || (order.size == 1 && !covered)) return ClosedSwitcherResult
    val highlight = when {
        covered -> 0
        backwards -> if (ownCount >= 2) ownCount - 1 else order.lastIndex
        else -> 1
    }
    return RecentSwitcherResult(
        state = RecentSwitcherOpen(
            order = order,
            highlight = highlight.coerceIn(0, order.lastIndex),
            shown = false,
            covered = covered,
        ),
        switchTo = null,
    )
}

internal fun updateRecentSwitcher(
    state: RecentSwitcherOpen,
    event: RecentSwitcherEvent,
): RecentSwitcherResult {
    val count = state.order.size
    if (count == 0) return ClosedSwitcherResult
    return when (event) {
        is RecentSwitcherEvent.Tab -> {
            val step = if (event.backwards) -1 else 1
            val next = ((state.highlight + step) % count + count) % count
            RecentSwitcherResult(state = state.copy(highlight = next, shown = true), switchTo = null)
        }
        RecentSwitcherEvent.Show -> RecentSwitcherResult(state = state.copy(shown = true), switchTo = null)
        RecentSwitcherEvent.Commit -> chooseRecentSwitcher(state, state.highlight)
        is RecentSwitcherEvent.Choose -> chooseRecentSwitcher(state, event.index)
        RecentSwitcherEvent.Cancel -> ClosedSwitcherResult
    }
}

private fun chooseRecentSwitcher(state: RecentSwitcherOpen, index: Int): RecentSwitcherResult {
    val key = state.order.getOrNull(index) ?: return ClosedSwitcherResult
    if (index == 0 && !state.covered) return ClosedSwitcherResult
    return RecentSwitcherResult(state = null, switchTo = key)
}

internal sealed interface RecentSwitcherKeyAction {
    data class Open(val backwards: Boolean) : RecentSwitcherKeyAction
    data class Dispatch(val event: RecentSwitcherEvent) : RecentSwitcherKeyAction
}

/** Classifies a hardware key event for the Ctrl+Tab recent-thread switcher. */
internal fun classifyRecentSwitcherKeyEvent(
    event: KeyEvent,
    isOpen: Boolean,
): RecentSwitcherKeyAction? {
    if (!isOpen) {
        if (event.type == KeyEventType.KeyDown &&
            event.key == Key.Tab &&
            event.isCtrlPressed &&
            !event.isAltPressed &&
            !event.isMetaPressed
        ) {
            return RecentSwitcherKeyAction.Open(backwards = event.isShiftPressed)
        }
        return null
    }
    if (event.type == KeyEventType.KeyUp) {
        if (event.key == Key.CtrlLeft || event.key == Key.CtrlRight) {
            return RecentSwitcherKeyAction.Dispatch(RecentSwitcherEvent.Commit)
        }
        return null
    }
    if (event.type != KeyEventType.KeyDown) return null
    return when {
        event.key == Key.Escape -> RecentSwitcherKeyAction.Dispatch(RecentSwitcherEvent.Cancel)
        event.key == Key.Enter || event.key == Key.NumPadEnter -> RecentSwitcherKeyAction.Dispatch(RecentSwitcherEvent.Commit)
        !event.isCtrlPressed -> RecentSwitcherKeyAction.Dispatch(RecentSwitcherEvent.Commit)
        event.key == Key.Tab -> RecentSwitcherKeyAction.Dispatch(RecentSwitcherEvent.Tab(backwards = event.isShiftPressed))
        event.key == Key.DirectionDown -> RecentSwitcherKeyAction.Dispatch(RecentSwitcherEvent.Tab(backwards = false))
        event.key == Key.DirectionUp -> RecentSwitcherKeyAction.Dispatch(RecentSwitcherEvent.Tab(backwards = true))
        else -> null
    }
}

private val SwitcherCardShape = RoundedCornerShape(18.dp)
private val SwitcherRowShape = RoundedCornerShape(12.dp)
private val SwitcherKeyHintShape = RoundedCornerShape(5.dp)
private val SwitcherHighlightSpring = spring<Color>(dampingRatio = 0.85f, stiffness = 620f)

/** Centered modal overlay shown when holding Ctrl after Ctrl+Tab (or tapping Tab more than once). */
@Composable
internal fun RecentThreadSwitcherOverlay(
    switcher: RecentSwitcherOpen,
    threadsById: Map<String, ThreadSummary>,
    projectsById: Map<String, Project>,
    connection: ConnectionStatus,
    onChoose: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    val isDesktop = LocalDesktopWindowChrome.current != null
    val animationsOff = rememberAnimationsOff()
    val now = remember(switcher.order) { System.currentTimeMillis() }
    val backdropInteraction = remember { MutableInteractionSource() }
    val enterProgress = remember { Animatable(if (animationsOff) 1f else 0f) }
    LaunchedEffect(animationsOff) {
        if (animationsOff) {
            enterProgress.snapTo(1f)
        } else {
            enterProgress.animateTo(1f, TfMotion.RevealSpring)
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val a = enterProgress.value.coerceIn(0f, 1f)
                if (a > 0f) drawRect(c.scrim.copy(alpha = c.scrim.alpha * a))
            }
            .testTag("recent-thread-switcher")
            .clickable(interactionSource = backdropInteraction, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        val cardInteraction = remember { MutableInteractionSource() }
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp, vertical = 32.dp)
                .widthIn(min = 320.dp, max = 520.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    val p = enterProgress.value
                    val clamped = p.coerceIn(0f, 1f)
                    val s = 0.955f + 0.045f * p
                    alpha = clamped
                    scaleX = s
                    scaleY = s
                    translationY = (1f - p) * 10.dp.toPx()
                }
                .clickable(interactionSource = cardInteraction, indication = null, onClick = {}),
            shape = SwitcherCardShape,
            color = c.sheet,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
            shadowElevation = if (isDesktop) 0.dp else 16.dp,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        tr("Recent threads", "最近对话"),
                        style = TrefoilType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                        color = c.text,
                    )
                    RollingNumericText(
                        text = tr("${switcher.order.size} recent", "共 ${switcher.order.size} 个"),
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                }
                HorizontalDivider(color = c.line)
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    switcher.order.forEachIndexed { index, threadId ->
                        val thread = threadsById[threadId] ?: return@forEachIndexed
                        RecentSwitcherRow(
                            thread = thread,
                            project = projectsById[thread.projectId],
                            connection = connection,
                            now = now,
                            highlighted = index == switcher.highlight,
                            isCurrent = index == 0 && !switcher.covered,
                            animationsOff = animationsOff,
                            onClick = { onChoose(index) },
                        )
                    }
                }
                HorizontalDivider(color = c.line)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(c.s1)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SwitcherKeyHint("Ctrl+Tab", tr("Next", "下一个"))
                    SwitcherKeyHint("Shift+Tab", tr("Prev", "上一个"))
                    SwitcherKeyHint("Esc", tr("Cancel", "取消"))
                }
            }
        }
    }
}

@Composable
private fun RecentSwitcherRow(
    thread: ThreadSummary,
    project: Project?,
    connection: ConnectionStatus,
    now: Long,
    highlighted: Boolean,
    isCurrent: Boolean,
    animationsOff: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val statusColor = remember(thread, connection, c.amber, c.blue, c.red, c.green) {
        val indicator = threadIndicator(thread, connection)
        val mark = threadRowMark(thread, connection)
        when {
            indicator.kind == "attention" || indicator.kind == "input" -> c.amber
            mark == RowMark.Working || mark == RowMark.Waiting -> c.blue
            mark == RowMark.Error -> c.red
            mark == RowMark.Done -> c.green
            else -> null
        }
    }
    val group = thread.group
    val groupColor = remember(group?.icon, c.isDark) {
        threadGroupColorSpec(threadGroupIconColor(group?.icon))?.foreground(c.isDark)
    }
    val timeText = remember(thread.updatedAt, thread.latestRunCompletedAt, thread.createdAt, now) {
        relativeThreadTime(thread.updatedAt ?: thread.latestRunCompletedAt ?: thread.createdAt, now)
    }
    val targetBg = if (highlighted) c.accentSoft else Color.Transparent
    val targetBorder = if (highlighted) c.accent.copy(alpha = 0.5f) else Color.Transparent
    val rowBgState = if (animationsOff) null else animateColorAsState(targetBg, SwitcherHighlightSpring, label = "switcherRowBg")
    val rowBorderState = if (animationsOff) null else animateColorAsState(targetBorder, SwitcherHighlightSpring, label = "switcherRowBorder")
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("recent-switcher-row-${thread.id}")
            .tactileSpringPress(pressedScale = 0.985f)
            .clip(SwitcherRowShape)
            .drawBehind {
                val radiusPx = 12.dp.toPx()
                val bg = rowBgState?.value ?: targetBg
                if (bg.alpha > 0.004f) {
                    drawRoundRect(color = bg, cornerRadius = CornerRadius(radiusPx))
                }
                val border = rowBorderState?.value ?: targetBorder
                if (border.alpha > 0.005f) {
                    val strokePx = 1.dp.toPx()
                    val half = strokePx / 2f
                    val innerRadius = (radiusPx - half).coerceAtLeast(0f)
                    drawRoundRect(
                        color = border,
                        topLeft = Offset(half, half),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius(innerRadius),
                        style = Stroke(width = strokePx),
                    )
                }
            }
            .handPointer()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = highlighted }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProjectTile(project?.title ?: "?", size = 28.dp, key = thread.projectId)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = thread.title.ifBlank { tr("Untitled conversation", "未命名对话") },
                    style = TrefoilType.meta.copy(
                        fontSize = 13.5.sp,
                        fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isCurrent) {
                    Box(
                        Modifier
                            .background(c.s2, CircleShape)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            tr("Current", "当前"),
                            style = TrefoilType.meta.copy(fontSize = 10.sp),
                            color = c.muted,
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                project?.title?.takeIf { it.isNotBlank() }?.let { proj ->
                    Text(proj, style = TrefoilType.meta.copy(fontSize = 11.5.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (group != null) {
                    Text("·", style = TrefoilType.meta, color = c.muted)
                    if (group.icon != null) {
                        ThreadGroupIconView(group.icon, size = 13.dp)
                    }
                    Text(
                        group.name,
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                        color = groupColor ?: c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (statusColor != null) {
            StatusDot(statusColor, size = 7.dp)
        }
        if (timeText.isNotEmpty()) {
            RollingNumericText(
                text = timeText,
                style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                color = c.muted,
            )
        }
    }
}

@Composable
private fun SwitcherKeyHint(keys: String, label: String) {
    val c = Tf.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier
                .background(c.s2, SwitcherKeyHintShape)
                .border(0.75.dp, c.line, SwitcherKeyHintShape)
                .padding(horizontal = 5.dp, vertical = 1.5.dp),
        ) {
            Text(keys, style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium), color = c.text)
        }
        Text(label, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.muted)
    }
}
