/* Structured timeline extra cards and live command output box (MIT).
 * Adapted from T3 Code timeline components. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.CompactionInfo
import com.tajchert.trefoil.core.model.ContextHandoffInfo
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.ConversationRun
import com.tajchert.trefoil.core.model.LiveCommandOutput
import com.tajchert.trefoil.core.model.StructuredFailure
import com.tajchert.trefoil.core.model.ThreadJumpInfo
import com.tajchert.trefoil.core.model.TodoListItem
import com.tajchert.trefoil.core.model.TodoStep
import com.tajchert.trefoil.core.model.ToolActivity
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Active conversation thread id for leaf composables (e.g. live command output streaming). */
internal val LocalActiveThreadId = compositionLocalOf<String?> { null }

/* ---------- 1. Docked Todo Progress Bar & TodoListCard ---------- */

private fun TodoStep.isRunningStatus(): Boolean =
    status == "running" || status == "in_progress" || status == "inProgress"

private fun TodoListItem.focusSummary(): String {
    val running = steps.firstOrNull { it.isRunningStatus() }
    if (running != null) return l10n("In progress: ${running.text}", "进行中：${running.text}")
    val next = steps.firstOrNull { it.status != "completed" }
    if (next != null) return l10n("Next: ${next.text}", "下一步：${next.text}")
    return l10n("All steps completed", "全部步骤已完成")
}

/**
 * Picks the latest `todo_list` activity to dock above the composer:
 * - Prefers the latest `todo_list` belonging to the currently active run.
 * - Otherwise picks the latest `todo_list` in the thread while it still has unfinished steps,
 *   or while it belongs to the latest turn (no newer user message after it).
 */
internal fun resolveDockedTodoActivity(
    activities: List<ToolActivity>,
    messages: List<ConversationMessage>,
    activeRunId: String?,
    runs: List<ConversationRun>,
): ToolActivity? {
    val todoActivities = activities.filter { it.todoList != null && it.todoList!!.steps.isNotEmpty() }
    if (todoActivities.isEmpty()) return null
    val ordered = todoActivities
        .withIndex()
        .sortedWith(compareBy({ it.value.ordinal ?: Int.MAX_VALUE }, { it.index }))
        .map { it.value }
    if (activeRunId != null) {
        val activeTodo = ordered.lastOrNull { it.runId == activeRunId }
        if (activeTodo != null) return activeTodo
    }
    val latest = ordered.last()
    val todo = latest.todoList ?: return null
    val allDone = todo.steps.all { it.status == "completed" }
    if (!allDone) return latest

    // When all steps are completed, keep docked only for the latest turn so older finished plans retire automatically.
    val latestRunId = runs.maxByOrNull { it.ordinal ?: Int.MIN_VALUE }?.id
    if (latest.runId != null && latestRunId != null && latest.runId == latestRunId) return latest
    val latestTodoOrdinal = latest.ordinal
    if (latestTodoOrdinal != null) {
        val hasNewerUserMessage = messages.any { msg ->
            msg.role == "user" && (msg.ordinal ?: Int.MIN_VALUE) > latestTodoOrdinal
        }
        if (!hasNewerUserMessage) return latest
    }
    return null
}

/**
 * Suppresses redundant `todo_list` cards in the timeline:
 * - Every `todo_list` belonging to the same plan or run currently shown in the docked bar.
 * - Earlier superseded snapshots of the same `planId` in historical turns (only the final snapshot stays).
 */
internal fun suppressedTodoActivityIds(
    activities: List<ToolActivity>,
    dockedTodo: ToolActivity?,
): Set<String> {
    val todoActivities = activities.filter { it.todoList != null }
    if (todoActivities.isEmpty()) return emptySet()
    val suppressed = mutableSetOf<String>()
    if (dockedTodo != null) {
        val dockedPlanId = dockedTodo.todoList?.planId
        val dockedRunId = dockedTodo.runId
        for (item in todoActivities) {
            if (item.id == dockedTodo.id ||
                (dockedPlanId != null && item.todoList?.planId == dockedPlanId) ||
                (dockedRunId != null && item.runId == dockedRunId)
            ) {
                suppressed += item.id
            }
        }
    }
    val indexById = HashMap<String, Int>(activities.size)
    for (i in activities.indices) {
        indexById.putIfAbsent(activities[i].id, i)
    }
    val remainingByPlan = todoActivities
        .filter { it.id !in suppressed }
        .groupBy { it.todoList?.planId ?: it.id }
    for ((_, group) in remainingByPlan) {
        if (group.size > 1) {
            val keeper = group.maxWithOrNull(
                compareBy<ToolActivity>({ it.ordinal ?: Int.MIN_VALUE }, { indexById[it.id] ?: -1 }),
            )
            group.forEach { if (it.id != keeper?.id) suppressed += it.id }
        }
    }
    return suppressed
}

private fun Modifier.dynamicTopPadding(topState: State<Dp>): Modifier = layout { measurable, constraints ->
    val topPx = topState.value.roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.offset(vertical = -topPx))
    layout(placeable.width, constraints.constrainHeight(placeable.height + topPx)) {
        placeable.placeRelative(0, topPx)
    }
}

/**
 * Compact pill perched on the top composer border whenever the docked task progress bar is tucked behind the composer.
 * Uses `heightIn(min = 22.dp)` so large font scales never clip text, and an opaque backdrop-safe surface color.
 */
@Composable
internal fun ComposerTodoPill(
    todoList: TodoListItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val totalCount = todoList.steps.size
    val completedCount = todoList.steps.count { it.status == "completed" }
    val allDone = totalCount > 0 && completedCount == totalCount
    val label = tr("Show task progress ($completedCount/$totalCount)", "展开任务进度 ($completedCount/$totalCount)")
    val pillBg = if (c.hasBackdrop) c.sheet else c.s2
    Box(
        modifier = modifier
            .testTag("composer-todo-pill")
            .focusRing(CircleShape)
            .handPointer()
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = pillBg,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
            shadowElevation = 1.dp,
        ) {
            Row(
                modifier = Modifier.heightIn(min = 22.dp).padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (allDone) TfIcons.Check else TfIcons.Checklist,
                    contentDescription = null,
                    modifier = Modifier.size(11.dp),
                    tint = if (allDone) c.green else c.accent,
                )
                Text(
                    text = "$completedCount/$totalCount",
                    style = TrefoilType.mono.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    color = if (allDone) c.green else c.text,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Docked task progress bar riding right above the composer (in the layer behind it):
 * - Collapsed by default into a compact single-line capsule (`done/total · Next/In progress: ...`, mini progress bar, expand/tuck arrows).
 * - Tapping expands upward in place into a bounded scrollable checklist while keeping the header pinned at top.
 * - Tapping the downward tuck button or dragging downward tucks the bar smoothly behind the composer into [ComposerTodoPill].
 */
@Composable
internal fun DockedTodoProgressBar(
    todoList: TodoListItem,
    onTuck: (() -> Unit)? = null,
    hasBorderPills: Boolean = false,
    borderPills: (@Composable RowScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
    fusedWithComposer: Boolean = false,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val steps = todoList.steps
    val explanation = todoList.explanation?.trim()?.takeIf { it.isNotEmpty() }
    val totalCount = steps.size
    val completedCount = steps.count { it.status == "completed" }
    val allDone = totalCount > 0 && completedCount == totalCount
    val progressTarget = if (totalCount > 0) completedCount.toFloat() / totalCount.toFloat() else 0f
    val animatedProgressState = animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 240),
        label = "docked-todo-progress",
    )
    var expanded by rememberSaveable(todoList.planId) { mutableStateOf(false) }
    val chevronRotationState = animateFloatAsState(
        targetValue = if (fusedWithComposer) {
            if (expanded) 180f else 0f
        } else {
            if (expanded) 0f else 180f
        },
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 180),
        label = "docked-todo-chevron",
    )
    val pillTopOverhangState = animateDpAsState(
        targetValue = if (hasBorderPills && borderPills != null) 10.dp else 0.dp,
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 180),
        label = "docked-todo-overhang",
    )
    val headerTopPaddingState = animateDpAsState(
        targetValue = if (hasBorderPills && borderPills != null) 13.dp else 7.dp,
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 180),
        label = "docked-todo-header-top",
    )
    val summary = remember(steps, isChineseLocale()) { todoList.focusSummary() }
    val fusedTitle = remember(steps, allDone, completedCount, totalCount, isChineseLocale()) {
        val running = steps.firstOrNull { it.isRunningStatus() }
        when {
            allDone -> l10n("$completedCount/$totalCount steps", "$completedCount/$totalCount 步")
            running != null -> running.text
            else -> l10n("$completedCount/$totalCount steps", "$completedCount/$totalCount 步")
        }
    }
    val toggleLabel = if (expanded) tr("Collapse task progress", "收起任务进度") else tr("Expand task progress", "展开任务进度")
    val tuckLabel = tr("Hide behind composer", "折叠到输入框后面")
    val stateDesc = if (expanded) tr("Expanded", "已展开") else tr("Collapsed", "已收起")
    val shape = RoundedCornerShape(if (expanded) 16.dp else 18.dp)

    val swipeModifier = Modifier.pointerInput(todoList.planId, expanded, onTuck) {
        var accumulatedDrag = 0f
        var consumed = false
        detectVerticalDragGestures(
            onDragStart = {
                accumulatedDrag = 0f
                consumed = false
            },
            onVerticalDrag = { _, dragAmount ->
                accumulatedDrag += dragAmount
                if (!consumed && accumulatedDrag > 24.dp.toPx()) {
                    consumed = true
                    if (expanded) expanded = false else onTuck?.invoke()
                } else if (!consumed && accumulatedDrag < -24.dp.toPx() && !expanded) {
                    consumed = true
                    expanded = true
                }
            },
        )
    }

    if (fusedWithComposer) {
        val ringTrackColor = c.muted.copy(alpha = 0.25f)
        val ringFillColor = if (allDone) c.text.copy(alpha = 0.85f) else c.accent
        Column(
            modifier = modifier
                .fillMaxWidth()
                .testTag("docked-todo-bar:${todoList.planId}"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 42.dp)
                    .then(swipeModifier)
                    .focusRing(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .handPointer()
                    .clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
                    .semantics { stateDescription = stateDesc }
                    .padding(start = 15.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Canvas(modifier = Modifier.size(16.dp)) {
                    val strokePx = 1.8.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    drawArc(
                        color = ringTrackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokePx),
                    )
                    val sweep = animatedProgressState.value.coerceIn(0f, 1f) * 360f
                    if (sweep > 0f) {
                        drawArc(
                            color = ringFillColor,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                    }
                }
                Text(
                    text = fusedTitle,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 18.sp,
                    ),
                    color = c.text.copy(alpha = 0.9f),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (hasBorderPills && borderPills != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        content = borderPills,
                    )
                }
                RollingNumericText(
                    text = "$completedCount/$totalCount",
                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                    color = c.muted,
                )
                if (onTuck != null && expanded) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = tuckLabel) { onTuck() }
                            .handPointer()
                            .testTag("docked-todo-tuck:${todoList.planId}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = TfIcons.ChevronDown,
                            contentDescription = tuckLabel,
                            modifier = Modifier.size(13.dp),
                            tint = c.muted.copy(alpha = 0.62f),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
                        .handPointer(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = TfIcons.ChevronUp,
                        contentDescription = toggleLabel,
                        modifier = Modifier
                            .size(15.dp)
                            .graphicsLayer { rotationZ = chevronRotationState.value },
                        tint = c.muted,
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = if (animationsOff) fadeIn(tween(0)) else expandVertically(TfMotion.ComposerStageSizeSpring, expandFrom = Alignment.Top) + fadeIn(TfMotion.ComposerStageFloatSpring),
                exit = if (animationsOff) fadeOut(tween(0)) else shrinkVertically(TfMotion.ComposerStageSizeSpring, shrinkTowards = Alignment.Top) + fadeOut(tween(90)),
            ) {
                val scrollState = rememberScrollState()
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 0.5.dp, color = c.line.copy(alpha = 0.45f))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(scrollState)
                            .padding(horizontal = 15.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        if (explanation != null) {
                            Text(
                                text = explanation,
                                style = MaterialTheme.typography.bodySmall,
                                color = c.muted,
                            )
                        }
                        steps.forEach { step ->
                            TodoStepRow(step = step, animationsOff = animationsOff, emphasizedStyle = false)
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = c.line.copy(alpha = 0.65f))
        }
        return
    }

    Box(modifier = modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .dynamicTopPadding(pillTopOverhangState)
                .testTag("docked-todo-bar:${todoList.planId}"),
            shape = shape,
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, if (expanded) c.accent.copy(alpha = 0.35f) else c.line),
            shadowElevation = if (expanded) 3.dp else 1.dp,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .then(swipeModifier)
                        .focusRing(shape)
                        .handPointer()
                        .clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
                        .semantics { stateDescription = stateDesc }
                        .dynamicTopPadding(headerTopPaddingState)
                        .padding(start = 13.dp, end = 8.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = if (allDone) TfIcons.Check else TfIcons.Checklist,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (allDone) c.green else c.accent,
                    )
                    Text(
                        text = "$completedCount/$totalCount",
                        style = TrefoilType.mono.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = if (allDone) c.green else c.text,
                        maxLines = 1,
                    )
                    Text(
                        text = "·",
                        style = TrefoilType.meta,
                        color = c.muted.copy(alpha = 0.7f),
                    )
                    Text(
                        text = summary,
                        style = TrefoilType.meta.copy(color = if (allDone) c.muted else c.text.copy(alpha = 0.92f)),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Mini horizontal progress pill (GPU-layer scaleX avoids per-frame relayout/recomposition)
                    Box(
                        modifier = Modifier
                            .width(24.dp)
                            .height(3.5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(c.s3),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = animatedProgressState.value.coerceIn(0f, 1f)
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                }
                                .background(if (allDone) c.green else c.accent),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
                            .handPointer(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = TfIcons.ChevronDown,
                            contentDescription = toggleLabel,
                            modifier = Modifier.size(15.dp).graphicsLayer { rotationZ = chevronRotationState.value },
                            tint = c.muted,
                        )
                    }
                    if (onTuck != null && !expanded) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClickLabel = tuckLabel) { onTuck() }
                                .handPointer()
                                .testTag("docked-todo-tuck:${todoList.planId}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = TfIcons.ChevronDown,
                                contentDescription = tuckLabel,
                                modifier = Modifier.size(15.dp),
                                tint = c.muted.copy(alpha = 0.78f),
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = expanded,
                    enter = if (animationsOff) fadeIn(tween(0)) else expandVertically(TfMotion.ComposerStageSizeSpring, expandFrom = Alignment.Bottom) + fadeIn(TfMotion.ComposerStageFloatSpring),
                    exit = if (animationsOff) fadeOut(tween(0)) else shrinkVertically(TfMotion.ComposerStageSizeSpring, shrinkTowards = Alignment.Bottom) + fadeOut(tween(90)),
                ) {
                    val scrollState = rememberScrollState()
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = c.line.copy(alpha = 0.8f))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 250.dp)
                                .verticalScroll(scrollState)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (explanation != null) {
                                Text(
                                    text = explanation,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.muted,
                                )
                            }
                            steps.forEach { step ->
                                TodoStepRow(step = step, animationsOff = animationsOff, emphasizedStyle = true)
                            }
                        }
                    }
                }
            }
        }
        if (borderPills != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 18.dp, end = 16.dp)
                    .offset(y = (-6).dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                content = borderPills,
            )
        }
    }
}

@Composable
internal fun TodoListCard(
    todoList: TodoListItem,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = false,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val steps = todoList.steps
    val explanation = todoList.explanation?.trim()?.takeIf { it.isNotEmpty() }
    val totalCount = steps.size
    val completedCount = steps.count { it.status == "completed" }
    val allDone = totalCount > 0 && completedCount == totalCount
    var expanded by rememberSaveable(todoList.planId) { mutableStateOf(initiallyExpanded) }
    val toggleLabel = if (expanded) tr("Collapse plan steps", "折叠任务进度") else tr("Expand plan steps", "展开任务进度")
    val stateDesc = if (expanded) tr("Expanded", "已展开") else tr("Collapsed", "已折叠")
    val cardShape = RoundedCornerShape(14.dp)

    Surface(
        modifier = modifier.fillMaxWidth().testTag("todo-list-card:${todoList.planId}"),
        shape = cardShape,
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRing(cardShape)
                    .handPointer()
                    .clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
                    .semantics { stateDescription = stateDesc }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (allDone) TfIcons.Check else TfIcons.Checklist,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = if (allDone) c.green else c.accent,
                )
                Text(
                    text = tr("Plan steps", "任务进度"),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (allDone) c.accentSoft else c.s2,
                    contentColor = if (allDone) c.green else c.muted,
                ) {
                    Text(
                        text = "$completedCount/$totalCount",
                        style = TrefoilType.mono.copy(fontSize = 11.sp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Icon(
                    imageVector = if (expanded) TfIcons.ChevronDown else TfIcons.ChevronRight,
                    contentDescription = toggleLabel,
                    modifier = Modifier.size(14.dp),
                    tint = c.muted,
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (animationsOff) EnterTransition.None else expandVertically() + fadeIn(),
                exit = if (animationsOff) ExitTransition.None else shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HorizontalDivider(color = c.line)
                    if (explanation != null) {
                        Text(
                            text = explanation,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.muted,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        steps.forEach { step ->
                            TodoStepRow(step = step, animationsOff = animationsOff, emphasizedStyle = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TodoStepRow(step: TodoStep, animationsOff: Boolean, emphasizedStyle: Boolean) {
    val c = Tf.colors
    val isCompleted = step.status == "completed"
    val isRunning = step.isRunningStatus()
    val durationMs = step.durationMs

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.padding(top = 2.dp).size(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isCompleted -> Icon(TfIcons.Check, null, Modifier.size(14.dp), tint = c.green)
                isRunning -> {
                    if (emphasizedStyle) {
                        val accentColor = c.accent
                        Canvas(Modifier.size(14.dp)) {
                            drawCircle(
                                color = accentColor,
                                radius = size.minDimension / 2f - 1.dp.toPx(),
                                style = Stroke(width = 1.6.dp.toPx()),
                            )
                            drawCircle(
                                color = accentColor,
                                radius = size.minDimension * 0.22f,
                            )
                        }
                    } else {
                        WorkingSpinner(size = 13.dp, color = c.accent, animated = !animationsOff)
                    }
                }
                else -> {
                    val ringColor = c.muted.copy(alpha = 0.55f)
                    Canvas(Modifier.size(12.dp)) {
                        drawCircle(
                            color = ringColor,
                            radius = size.minDimension / 2f - 1.dp.toPx(),
                            style = Stroke(width = 1.3.dp.toPx()),
                        )
                    }
                }
            }
        }
        Text(
            text = step.text,
            modifier = Modifier.weight(1f),
            style = (if (emphasizedStyle) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall).copy(
                fontWeight = if (isRunning) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = when {
                isRunning -> c.text
                isCompleted -> c.muted.copy(alpha = 0.78f)
                else -> c.text.copy(alpha = if (emphasizedStyle) 0.85f else 0.78f)
            },
        )
        if (durationMs != null && durationMs > 0L && isCompleted) {
            Text(
                text = workDuration(durationMs),
                style = TrefoilType.mono.copy(fontSize = 11.sp),
                color = c.muted.copy(alpha = 0.75f),
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/* ---------- 2. StructuredErrorCard ---------- */

private val resetClockFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

internal fun formatResetCountdownText(resetInstant: Instant, nowMillis: Long): String {
    val localTime = resetClockFormatter.withZone(ZoneId.systemDefault()).format(resetInstant)
    val remainingMillis = Duration.between(Instant.ofEpochMilli(nowMillis), resetInstant).toMillis()
    if (remainingMillis <= 0L) {
        return "$localTime · ${l10n("Resetting shortly", "即将重置")}"
    }
    val totalMinutes = ((remainingMillis + 59_999L) / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    val countdown = when {
        hours > 0L && minutes > 0L -> l10n("Resets in about ${hours}h ${minutes}m", "约 $hours 小时 $minutes 分后重置")
        hours > 0L -> l10n("Resets in about ${hours}h", "约 $hours 小时后重置")
        else -> l10n("Resets in about ${minutes}m", "约 $minutes 分钟后重置")
    }
    return "$localTime · $countdown"
}

private fun retryBadgeLabel(attempt: Int, maxAttempts: Int?): String =
    if (maxAttempts != null && maxAttempts > 0) l10n("Retry $attempt/$maxAttempts", "重试 $attempt/$maxAttempts")
    else l10n("Retry $attempt", "重试 $attempt")

private fun failureClassTitle(failureClass: String): String = when (failureClass) {
    "provider_error" -> l10n("Provider error", "模型服务错误")
    "transport_error" -> l10n("Connection error", "传输连接错误")
    "permission_error" -> l10n("Permission error", "权限不足")
    "validation_error" -> l10n("Request error", "请求参数错误")
    else -> l10n("Error", "发生错误")
}

@Composable
internal fun StructuredErrorCard(
    failure: StructuredFailure,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val uriHandler = LocalUriHandler.current
    val isUsageLimit = failure.failureClass == "usage_limit"
    val message = failure.message.trim()
    val code = failure.code?.trim()?.takeIf { it.isNotEmpty() }
    val resetAt = failure.resetAt?.trim()?.takeIf { it.isNotEmpty() }
    val verificationUrl = failure.verificationUrl?.trim()?.takeIf { it.isNotEmpty() }
    val retryAttempt = failure.retryAttempt
    val retryMax = failure.retryMaxAttempts

    if (isUsageLimit) {
        val resetInstant = remember(resetAt) {
            resetAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
        }
        var nowMillis by remember(resetAt) { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(resetInstant) {
            if (resetInstant == null) return@LaunchedEffect
            nowMillis = System.currentTimeMillis()
            while (true) {
                delay(30_000L)
                nowMillis = System.currentTimeMillis()
            }
        }
        Surface(
            modifier = modifier.fillMaxWidth().testTag("structured-error:usage_limit"),
            shape = RoundedCornerShape(14.dp),
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.amber.copy(alpha = 0.5f)),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SectionLabel(tr("Usage limit reached", "达到用量上限"), Modifier.weight(1f), dot = c.amber)
                    if (retryAttempt != null) {
                        MetaBadgePill(
                            text = retryBadgeLabel(retryAttempt, retryMax),
                            containerColor = c.amberSoft,
                            contentColor = c.amber,
                        )
                    }
                }
                if (message.isNotEmpty()) {
                    SelectionContainer {
                        Text(message, style = MaterialTheme.typography.bodySmall, color = c.text)
                    }
                }
                if (resetInstant != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = c.amberSoft.copy(alpha = if (c.isDark) 0.7f else 0.85f),
                        contentColor = c.amber,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Icon(TfIcons.Gauge, null, Modifier.size(14.dp), tint = c.amber)
                            Text(
                                text = formatResetCountdownText(resetInstant, nowMillis),
                                style = TrefoilType.meta.copy(fontSize = 12.sp),
                                color = c.amber,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (verificationUrl != null) {
                    val btnShape = RoundedCornerShape(10.dp)
                    Surface(
                        onClick = { runCatching { uriHandler.openUri(verificationUrl) } },
                        shape = btnShape,
                        color = c.s2,
                        contentColor = c.text,
                        border = BorderStroke(1.dp, c.amber.copy(alpha = 0.45f)),
                        modifier = Modifier.focusRing(btnShape).handPointer().semantics { role = Role.Button },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(TfIcons.Link, null, Modifier.size(14.dp), tint = c.amber)
                            Text(
                                text = tr("Verify account", "打开验证页面"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = c.text,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        return
    }

    Surface(
        modifier = modifier.fillMaxWidth().testTag("structured-error:${failure.failureClass}"),
        shape = RoundedCornerShape(14.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.red.copy(alpha = 0.35f)),
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(c.red))
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(TfIcons.Alert, null, Modifier.size(14.dp), tint = c.red)
                    Text(
                        text = failureClassTitle(failure.failureClass),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        color = c.red,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (code != null) {
                        MetaBadgePill(
                            text = code,
                            containerColor = c.s2,
                            contentColor = c.muted,
                            mono = true,
                        )
                    }
                    if (retryAttempt != null) {
                        MetaBadgePill(
                            text = retryBadgeLabel(retryAttempt, retryMax),
                            containerColor = c.red.copy(alpha = 0.14f),
                            contentColor = c.red,
                        )
                    }
                }
                if (message.isNotEmpty()) {
                    SelectionContainer {
                        Text(message, style = MaterialTheme.typography.bodySmall, color = c.text)
                    }
                }
                if (verificationUrl != null) {
                    val btnShape = RoundedCornerShape(10.dp)
                    Surface(
                        onClick = { runCatching { uriHandler.openUri(verificationUrl) } },
                        shape = btnShape,
                        color = c.s2,
                        contentColor = c.text,
                        border = BorderStroke(1.dp, c.line),
                        modifier = Modifier.padding(top = 2.dp).focusRing(btnShape).handPointer().semantics { role = Role.Button },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(TfIcons.Link, null, Modifier.size(13.dp), tint = c.muted)
                            Text(
                                text = tr("Verify account", "打开验证页面"),
                                style = MaterialTheme.typography.labelMedium,
                                color = c.text,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaBadgePill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    mono: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = if (mono) TrefoilType.mono.copy(fontSize = 11.sp) else MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

/* ---------- 3. ForceStopInterruptRow ---------- */

@Composable
internal fun ForceStopInterruptRow(
    activity: ToolActivity,
    threadId: String?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val extras = LocalConversationExtras.current
    val scope = rememberCoroutineScope()
    val animationsOff = rememberAnimationsOff()
    val unresponsiveAt = activity.unresponsiveAt?.takeIf { it.isNotBlank() }
    val runId = activity.runId
    val detail = activity.detail.trim()
    val isUnresponsive = unresponsiveAt != null
    val isRunning = activity.isRunning

    var submitting by remember(activity.id) { mutableStateOf(false) }
    var feedbackMessage by remember(activity.id) { mutableStateOf<String?>(null) }
    var feedbackError by remember(activity.id) { mutableStateOf<String?>(null) }

    val forceStopHandler = extras.onForceStopThread
    val canForceStop = isUnresponsive && threadId != null && forceStopHandler != null && enabled && !submitting
    val fallbackSuccess = tr("Force stop requested.", "已发送强制停止指令。")
    val fallbackFailure = tr("Force stop failed. Try again.", "强制停止失败，请重试。")

    Surface(
        modifier = modifier.fillMaxWidth().testTag("force-stop-interrupt:${activity.id}"),
        shape = RoundedCornerShape(14.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, if (isUnresponsive) c.red.copy(alpha = 0.45f) else c.line),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    isUnresponsive -> Icon(TfIcons.Alert, null, Modifier.size(16.dp), tint = c.red)
                    isRunning -> WorkingSpinner(size = 15.dp, color = c.amber, animated = !animationsOff)
                    else -> Icon(TfIcons.Stop, null, Modifier.size(15.dp), tint = c.muted)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = when {
                            isUnresponsive -> tr("Stop request timed out", "停止请求未响应")
                            isRunning -> tr("Stopping run…", "正在请求停止…")
                            else -> tr("Stop requested", "已请求停止")
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = if (isUnresponsive) c.red else c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = when {
                        isUnresponsive -> tr(
                            "The agent did not stop in time. Force stop will terminate the active run.",
                            "代理未能及时响应停止，可强制终止当前运行。",
                        )
                        detail.isNotEmpty() -> detail
                        else -> null
                    }
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.muted)
                    }
                }
                if (isUnresponsive && threadId != null) {
                    val btnShape = RoundedCornerShape(18.dp)
                    Surface(
                        onClick = {
                            val handler = forceStopHandler ?: return@Surface
                            if (submitting || !enabled) return@Surface
                            submitting = true
                            feedbackMessage = null
                            feedbackError = null
                            scope.launch {
                                val res = handler(threadId, runId)
                                submitting = false
                                res.onSuccess { msg ->
                                    feedbackMessage = msg.trim().takeIf { it.isNotEmpty() } ?: fallbackSuccess
                                }.onFailure { err ->
                                    feedbackError = err.message?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackFailure
                                }
                            }
                        },
                        enabled = canForceStop,
                        shape = btnShape,
                        color = c.red,
                        contentColor = c.bg,
                        modifier = Modifier
                            .alpha(if (canForceStop || submitting) 1f else 0.45f)
                            .focusRing(btnShape)
                            .handPointer(canForceStop)
                            .testTag("force-stop-button:${activity.id}")
                            .semantics { role = Role.Button },
                    ) {
                        Row(
                            modifier = Modifier.height(34.dp).padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (submitting) {
                                WorkingSpinner(size = 13.dp, color = c.bg, animated = !animationsOff)
                            } else {
                                Icon(TfIcons.Stop, null, Modifier.size(13.dp), tint = c.bg)
                            }
                            Text(
                                text = if (submitting) tr("Stopping…", "停止中…") else tr("Force stop", "强制停止"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = c.bg,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            feedbackMessage?.let { msg ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(TfIcons.Check, null, Modifier.size(13.dp), tint = c.green)
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = c.green)
                }
            }
            feedbackError?.let { err ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(TfIcons.Alert, null, Modifier.size(13.dp), tint = c.red)
                    Text(err, style = MaterialTheme.typography.bodySmall, color = c.red)
                }
            }
        }
    }
}

/* ---------- 4. ContextDividerRow (Compaction & Handoff) ---------- */

internal fun formatCompactTokens(count: Int): String = when {
    count >= 1_000_000 -> {
        val m = count / 100_000
        if (m % 10 == 0) "${m / 10}M" else "${m / 10}.${m % 10}M"
    }
    count >= 10_000 -> "${(count + 500) / 1000}k"
    count >= 1_000 -> {
        val k = count / 100
        if (k % 10 == 0) "${k / 10}k" else "${k / 10}.${k % 10}k"
    }
    else -> count.toString()
}

@Composable
internal fun ContextDividerRow(
    compaction: CompactionInfo,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val status = compaction.status.trim().lowercase()
    val customTitle = compaction.title?.trim()?.takeIf { it.isNotEmpty() }
    val before = compaction.beforeTokenCount
    val after = compaction.afterTokenCount
    val summary = compaction.summary?.trim()?.takeIf { it.isNotEmpty() }
    val tokenSuffix = when {
        before != null && after != null -> " · ${formatCompactTokens(before)} → ${formatCompactTokens(after)} tokens"
        after != null -> " · → ${formatCompactTokens(after)} tokens"
        before != null -> " · ${formatCompactTokens(before)} tokens"
        else -> ""
    }
    when (status) {
        "running" -> {
            ContextDividerPill(
                icon = TfIcons.Sparkle,
                label = customTitle ?: tr("Compacting context…", "正在压缩上下文…"),
                summary = summary,
                tag = "context-compaction-divider:running",
                modifier = modifier,
                borderColor = c.accent.copy(alpha = 0.35f),
                iconTint = c.accent,
                labelColor = c.accent,
                shimmer = true,
            )
        }
        "failed", "error" -> {
            ContextDividerPill(
                icon = TfIcons.Alert,
                label = customTitle ?: tr("Context compaction failed", "上下文压缩失败"),
                summary = summary,
                tag = "context-compaction-divider:failed",
                modifier = modifier,
                borderColor = c.red.copy(alpha = 0.45f),
                iconTint = c.red,
                labelColor = c.red,
                summaryBorderColor = c.red.copy(alpha = 0.3f),
                initiallyExpanded = summary != null,
            )
        }
        "interrupted", "cancelled", "canceled" -> {
            ContextDividerPill(
                icon = TfIcons.Stop,
                label = customTitle ?: tr("Context compaction stopped", "已停止压缩上下文"),
                summary = summary,
                tag = "context-compaction-divider:stopped",
                modifier = modifier,
                borderColor = c.line,
                iconTint = c.muted,
                labelColor = c.muted,
            )
        }
        else -> {
            ContextDividerPill(
                icon = TfIcons.Bolt,
                label = (customTitle ?: tr("Context compacted", "上下文已压缩")) + tokenSuffix,
                summary = summary,
                tag = "context-compaction-divider",
                modifier = modifier,
                borderColor = c.green.copy(alpha = 0.35f),
                iconTint = c.green,
                labelColor = c.muted,
            )
        }
    }
}

@Composable
internal fun ContextCompactionDividerRow(
    compaction: CompactionInfo,
    modifier: Modifier = Modifier,
) {
    ContextDividerRow(compaction = compaction, modifier = modifier)
}

@Composable
internal fun FreshSessionDividerRow(
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    ContextDividerPill(
        icon = TfIcons.Refresh,
        label = tr("New session", "新会话"),
        summary = null,
        tag = "fresh-session-divider",
        modifier = modifier,
        borderColor = c.accent.copy(alpha = 0.35f),
        iconTint = c.accent,
        labelColor = c.muted,
    )
}

@Composable
internal fun ContextDividerRow(
    handoff: ContextHandoffInfo,
    modifier: Modifier = Modifier,
) {
    val toModel = handoff.toModel?.trim()?.takeIf { it.isNotEmpty() }
    val summary = handoff.summary?.trim()?.takeIf { it.isNotEmpty() }
    val label = if (toModel != null) {
        tr("Handed off to $toModel", "上下文已交接至 $toModel")
    } else {
        tr("Context handed off", "上下文已交接")
    }
    ContextDividerPill(
        icon = TfIcons.Sparkle,
        label = label,
        summary = summary,
        tag = "context-handoff-divider",
        modifier = modifier,
    )
}

@Composable
private fun ContextDividerPill(
    icon: ImageVector,
    label: String,
    summary: String?,
    tag: String,
    modifier: Modifier = Modifier,
    borderColor: Color = Tf.colors.line,
    iconTint: Color = Tf.colors.muted,
    labelColor: Color = Tf.colors.muted,
    summaryBorderColor: Color = Tf.colors.line,
    shimmer: Boolean = false,
    initiallyExpanded: Boolean = false,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    var expanded by rememberSaveable(tag, label, summary) { mutableStateOf(initiallyExpanded) }
    val hasSummary = summary != null
    val pillShape = RoundedCornerShape(999.dp)
    val toggleLabel = if (expanded) tr("Hide summary", "收起摘要") else tr("Show summary", "查看摘要")

    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp).testTag(tag),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HorizontalDivider(Modifier.weight(1f), color = c.line)
            Surface(
                shape = pillShape,
                color = c.s1,
                contentColor = labelColor,
                border = BorderStroke(1.dp, borderColor),
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .then(
                        if (hasSummary) {
                            Modifier
                                .focusRing(pillShape)
                                .handPointer()
                                .clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
                        } else Modifier,
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (shimmer) {
                        LiveStatusShimmerRow(
                            snapshot = LiveStatusSnapshot(label = label, icon = icon),
                            modifier = Modifier.weight(1f, fill = false),
                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                            baseColor = labelColor,
                            iconTint = iconTint,
                            iconSize = 13.dp,
                            iconSpacing = 6.dp,
                            enabled = !animationsOff,
                        )
                    } else {
                        Icon(icon, null, Modifier.size(13.dp), tint = iconTint)
                        Text(
                            text = label,
                            modifier = Modifier.weight(1f, fill = false),
                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                            color = labelColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (hasSummary) {
                        Icon(
                            imageVector = if (expanded) TfIcons.ChevronDown else TfIcons.ChevronRight,
                            contentDescription = toggleLabel,
                            modifier = Modifier.size(12.dp),
                            tint = iconTint,
                        )
                    }
                }
            }
            HorizontalDivider(Modifier.weight(1f), color = c.line)
        }
        AnimatedVisibility(
            visible = expanded && summary != null,
            enter = if (animationsOff) EnterTransition.None else expandVertically() + fadeIn(),
            exit = if (animationsOff) ExitTransition.None else shrinkVertically() + fadeOut(),
        ) {
            if (summary != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = c.s1,
                    contentColor = c.text,
                    border = BorderStroke(1.dp, summaryBorderColor),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.muted,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

/* ---------- 5. ThreadJumpCardRow ---------- */

@Composable
internal fun ThreadJumpCardRow(
    jump: ThreadJumpInfo,
    onOpenThread: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val targetThreadId = jump.targetThreadId
    val targetModel = jump.targetModel?.trim()?.takeIf { it.isNotEmpty() }
    val isFork = jump.isFork
    val clickable = onOpenThread != null
    val cardShape = RoundedCornerShape(14.dp)
    val title = if (isFork) tr("Forked thread", "已派生分支对话") else tr("Thread created", "已创建子对话")
    val openLabel = tr("Open", "打开")

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (clickable) {
                    Modifier
                        .focusRing(cardShape)
                        .handPointer()
                        .clickable(role = Role.Button, onClickLabel = openLabel) { onOpenThread?.invoke(targetThreadId) }
                } else Modifier,
            )
            .testTag("thread-jump:$targetThreadId"),
        shape = cardShape,
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(30.dp).background(c.s2, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isFork) TfIcons.Branch else TfIcons.Threads,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = c.accent,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (targetModel != null) {
                    Text(
                        text = targetModel,
                        style = TrefoilType.mono.copy(fontSize = 11.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (clickable) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = openLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = c.accent,
                        maxLines = 1,
                    )
                    Icon(TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = c.accent)
                }
            }
        }
    }
}

/* ---------- 6. Live command output streaming & ANSI stripping ---------- */

private const val LIVE_CMD_ASYNC_THRESHOLD = 4_000
private const val LIVE_CMD_TAIL_WINDOW_CHARS = 24_000

private val ansiOscRegex = Regex("""\u001B\][^\u0007\u001B]*(?:\u0007|\u001B\\)""")
private val ansiCsiRegex = Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]""")
private val ansiEscRegex = Regex("""\u001B(?:\([0-9A-Za-z]|[@-Z\\-_])""")

/** Strips ANSI CSI/OSC escape sequences and applies carriage-return line overwrites. */
internal fun stripAnsiEscapes(text: String): String {
    if (text.isEmpty()) return ""
    if (text.indexOf('\u001B') < 0 && text.indexOf('\r') < 0) return text
    val withoutEscapes = text
        .replace(ansiOscRegex, "")
        .replace(ansiCsiRegex, "")
        .replace(ansiEscRegex, "")
        .replace("\r\n", "\n")
    if ('\r' !in withoutEscapes) return withoutEscapes
    return withoutEscapes
        .split('\n')
        .joinToString("\n") { line ->
            if ('\r' !in line) line
            else line.split('\r').lastOrNull { it.isNotEmpty() }.orEmpty()
        }
}

private fun tailWindowForLiveOutput(rawText: String, maxChars: Int = LIVE_CMD_TAIL_WINDOW_CHARS): String {
    if (rawText.length <= maxChars) return rawText
    val cut = rawText.length - maxChars
    val nextNewline = rawText.indexOf('\n', cut)
    return if (nextNewline >= 0 && nextNewline + 1 < rawText.length) {
        rawText.substring(nextNewline + 1)
    } else {
        rawText.substring(cut)
    }
}

private data class LiveCommandOutputMeta(
    val windowTruncated: Boolean,
    val needsAsyncClean: Boolean,
    val inlineText: String,
    val lineCount: Int,
)

@Composable
internal fun LiveCommandOutputBox(
    threadId: String,
    itemId: String,
    fallbackOutput: String?,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val observer = LocalConversationExtras.current.observeCommandOutput ?: return
    val animationsOff = rememberAnimationsOff()
    var liveState by remember(threadId, itemId) { mutableStateOf<LiveCommandOutput?>(null) }

    LaunchedEffect(threadId, itemId, observer) {
        observer(threadId, itemId).collect { snapshot ->
            liveState = snapshot
        }
    }

    val rawText = liveState?.text?.takeIf { it.isNotEmpty() } ?: fallbackOutput.orEmpty()
    val outputMeta = remember(rawText) {
        val windowTruncated = rawText.length > LIVE_CMD_TAIL_WINDOW_CHARS
        val hasEscapeOrCr = rawText.indexOf('\u001B') >= 0 || rawText.indexOf('\r') >= 0
        val needsAsyncClean = rawText.length > LIVE_CMD_ASYNC_THRESHOLD || hasEscapeOrCr
        val inlineText = if (!needsAsyncClean) rawText else ""
        val lines = if (inlineText.isEmpty()) 0 else inlineText.count { it == '\n' } + 1
        LiveCommandOutputMeta(
            windowTruncated = windowTruncated,
            needsAsyncClean = needsAsyncClean,
            inlineText = inlineText,
            lineCount = lines,
        )
    }
    var asyncCleanedText by remember(threadId, itemId) {
        mutableStateOf(outputMeta.inlineText)
    }
    LaunchedEffect(rawText, outputMeta.needsAsyncClean) {
        if (!outputMeta.needsAsyncClean) {
            asyncCleanedText = outputMeta.inlineText
            return@LaunchedEffect
        }
        val cleaned = withContext(Dispatchers.Default) {
            stripAnsiEscapes(tailWindowForLiveOutput(rawText))
        }
        asyncCleanedText = cleaned
    }
    val cleanedText = if (!outputMeta.needsAsyncClean) outputMeta.inlineText else asyncCleanedText
    val isRunning = liveState?.running ?: true
    val truncated = liveState?.truncated == true || outputMeta.windowTruncated
    val vScrollState = rememberScrollState()
    val hScrollState = rememberScrollState()
    var followBottom by remember(threadId, itemId) { mutableStateOf(true) }
    var lastSeenScrollValue by remember(threadId, itemId) { mutableIntStateOf(0) }

    LaunchedEffect(vScrollState) {
        snapshotFlow { vScrollState.value to vScrollState.maxValue }.collect { (value, max) ->
            if (value < lastSeenScrollValue && max - value > 32) {
                followBottom = false
            } else if (max - value <= 32) {
                followBottom = true
            }
            lastSeenScrollValue = value
        }
    }

    LaunchedEffect(cleanedText) {
        if (cleanedText.isNotEmpty() && followBottom) {
            vScrollState.scrollTo(vScrollState.maxValue)
            lastSeenScrollValue = vScrollState.value
        }
    }

    Column(
        modifier = modifier.fillMaxWidth().testTag("live-command-output:$itemId"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isRunning) {
                LiveStatusShimmerRow(
                    snapshot = LiveStatusSnapshot(label = tr("Live output…", "实时输出中…")),
                    modifier = Modifier.weight(1f, fill = false),
                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                    baseColor = c.green,
                    leading = { StatusDot(color = c.green, size = 7.dp) },
                )
            } else {
                Row(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(TfIcons.Terminal, null, Modifier.size(13.dp), tint = c.muted)
                    Text(
                        text = tr("Command output", "命令输出"),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        maxLines = 1,
                    )
                }
            }
            if (truncated) {
                MetaBadgePill(
                    text = tr("Truncated", "已截断"),
                    containerColor = c.amberSoft,
                    contentColor = c.amber,
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp, max = 220.dp)
                    .verticalScroll(vScrollState)
                    .then(if (cleanedText.isNotEmpty()) Modifier.horizontalScroll(hScrollState) else Modifier)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                if (cleanedText.isEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isRunning) {
                            WorkingSpinner(size = 12.dp, color = c.muted, animated = !animationsOff)
                        }
                        Text(
                            text = tr("Waiting for output…", "等待输出…"),
                            style = TrefoilType.code.copy(fontSize = 12.sp, lineHeight = 17.sp),
                            color = c.muted,
                        )
                    }
                } else {
                    SelectionContainer {
                        Text(
                            text = cleanedText,
                            style = TrefoilType.code.copy(fontSize = 12.sp, lineHeight = 17.sp),
                            color = c.text,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}
