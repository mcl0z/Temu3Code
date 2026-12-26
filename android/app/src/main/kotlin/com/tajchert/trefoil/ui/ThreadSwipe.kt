package com.tajchert.trefoil.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ThreadAction
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.ThreadTarget
import com.tajchert.trefoil.core.session.canSnoozeThread
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.PlatformSnoozeDateTimeDialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZonedDateTime
import kotlin.math.abs

/** What swiping a thread row does: one of the row menu's actions, or nothing. */
enum class SwipeAction(val key: String, val labelEn: String, val labelZh: String) {
    None("none", "Nothing", "无操作"),
    Settle("settle", "Settle or un-settle", "结束或恢复对话"),
    Pin("pin", "Pin or unpin", "置顶或取消置顶"),
    Snooze("snooze", "Snooze or wake", "延后或唤醒"),
    Rename("rename", "Rename", "重命名"),
    Copy("copy-thread", "Copy thread link", "复制对话链接"),
    ;

    val label: String get() = l10n(labelEn, labelZh)

    companion object {
        fun of(key: String?): SwipeAction = entries.firstOrNull { it.key == key } ?: None
    }
}

/** This device's row swipe gestures. Both default to [SwipeAction.None]. */
@Immutable
data class SwipeActions(
    val right: SwipeAction = SwipeAction.None,
    val left: SwipeAction = SwipeAction.None,
)

/** A swipe action as one row offers it: revealed strip label/icon and callback when armed on release. */
@Immutable
internal class RowSwipe(
    val label: String,
    val icon: ImageVector? = null,
    val run: () -> Unit,
)

private fun isThreadRowWritable(env: ThreadRowEnv, thread: ThreadSummary): Boolean {
    val isArchived = thread.archived || thread.archivedAt != null
    return env.canWriteThreads &&
        env.connection == ConnectionStatus.Connected &&
        !env.busy &&
        thread.deletedAt == null &&
        !isArchived
}

/**
 * Wraps [content] with this device's configured left/right swipe actions for [thread].
 * Actions that would be disabled in the row menu leave that swipe side inert.
 */
@Composable
internal fun ThreadSwipeRow(
    env: ThreadRowEnv,
    thread: ThreadSummary,
    swipes: SwipeActions,
    onAction: (ThreadTarget, ThreadAction, String?) -> Unit,
    content: @Composable () -> Unit,
) {
    val environmentId = env.environmentId
    if (environmentId == null || swipes == SwipeActions()) {
        content()
        return
    }
    val target = ThreadTarget(environmentId, thread.id)
    var rename by remember { mutableStateOf(false) }
    var title by remember(thread.title) { mutableStateOf(thread.title) }
    var snooze by remember { mutableStateOf(false) }
    var customSnooze by remember { mutableStateOf(false) }
    val snoozedUntilInstant = remember(thread.snoozedUntil) {
        thread.snoozedUntil?.let { runCatching { Instant.parse(it) }.getOrNull() }
    }
    val clipboard = LocalClipboardManager.current
    val writable = isThreadRowWritable(env, thread)
    val configured = writable && env.threadActionsConfigured

    fun rowSwipe(action: SwipeAction): RowSwipe? = when (action) {
        SwipeAction.None -> null
        SwipeAction.Settle -> (thread.settledOverride == "settled").let { settled ->
            RowSwipe(
                label = if (settled) l10n("Un-settle", "恢复") else l10n("Settle", "结束"),
                icon = if (settled) TfIcons.Refresh else TfIcons.Check,
            ) {
                onAction(target, if (settled) ThreadAction.Unsettle else ThreadAction.Settle, null)
            }.takeIf { writable }
        }
        SwipeAction.Pin -> (thread.pinnedAt != null).let { pinned ->
            RowSwipe(
                label = if (pinned) l10n("Unpin", "取消置顶") else l10n("Pin", "置顶"),
                icon = if (pinned) TfIcons.PinOff else TfIcons.Pin,
            ) {
                onAction(target, if (pinned) ThreadAction.Unpin else ThreadAction.Pin, null)
            }.takeIf { configured }
        }
        SwipeAction.Snooze -> if (snoozedUntilInstant?.isAfter(Instant.now()) == true) {
            RowSwipe(label = l10n("Wake", "唤醒"), icon = TfIcons.Clock) {
                onAction(target, ThreadAction.Wake, null)
            }.takeIf { configured }
        } else {
            RowSwipe(label = l10n("Snooze", "延后"), icon = TfIcons.Clock) {
                snooze = true
            }.takeIf { configured && canSnoozeThread(thread) }
        }
        SwipeAction.Rename -> RowSwipe(label = l10n("Rename", "重命名"), icon = TfIcons.Edit) {
            rename = true
        }.takeIf { writable }
        SwipeAction.Copy -> RowSwipe(label = l10n("Copy", "复制"), icon = TfIcons.Copy) {
            clipboard.setText(AnnotatedString(threadCopyReference(target)))
        }
    }

    val isChineseSwipe = isChineseLocale()
    val rightSwipe = remember(
        swipes.right,
        writable,
        configured,
        target,
        thread.settledOverride,
        thread.pinnedAt,
        snoozedUntilInstant,
        thread.status,
        thread.activeRunId,
        isChineseSwipe,
    ) { rowSwipe(swipes.right) }
    val leftSwipe = remember(
        swipes.left,
        writable,
        configured,
        target,
        thread.settledOverride,
        thread.pinnedAt,
        snoozedUntilInstant,
        thread.status,
        thread.activeRunId,
        isChineseSwipe,
    ) { rowSwipe(swipes.left) }

    SwipeableRow(right = rightSwipe, left = leftSwipe, content = content)

    if (rename) {
        val c = Tf.colors
        val canSave = writable && title.isNotBlank()
        AlertDialog(
            onDismissRequest = { rename = false },
            containerColor = c.sheet,
            shape = RoundedCornerShape(24.dp),
            title = { Text(tr("Rename thread", "重命名对话"), color = c.text) },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(tr("Title", "标题")) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = tfFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = canSave,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    onClick = { rename = false; onAction(target, ThreadAction.Rename, title) },
                ) {
                    Text(tr("Save", "保存"))
                }
            },
            dismissButton = {
                TextButton(onClick = { rename = false }) { Text(tr("Cancel", "取消"), color = c.muted) }
            },
        )
    }

    if (snooze) {
        val c = Tf.colors
        AlertDialog(
            onDismissRequest = { snooze = false },
            containerColor = c.sheet,
            shape = RoundedCornerShape(24.dp),
            title = { Text(tr("Snooze thread", "延后对话"), color = c.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val now = ZonedDateTime.now()
                    listOf(
                        tr("For one hour", "1 小时后") to SnoozePreset.OneHour,
                        tr("Tomorrow at 9 AM", "明天上午 9 点") to SnoozePreset.TomorrowMorning,
                        tr("In one week", "1 周后") to SnoozePreset.OneWeek,
                        tr("Indefinitely", "无限期") to SnoozePreset.Indefinite,
                    ).forEach { (label, preset) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = configured, role = Role.Button) {
                                    snooze = false
                                    onAction(target, ThreadAction.Snooze, snoozePresetUntil(preset, now))
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(TfIcons.Clock, null, Modifier.size(16.dp), tint = c.muted)
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = c.text)
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = configured, role = Role.Button) {
                                snooze = false
                                customSnooze = true
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(TfIcons.Edit, null, Modifier.size(16.dp), tint = c.accent)
                        Text(tr("Custom date and time…", "自定义日期和时间…"), style = MaterialTheme.typography.bodyMedium, color = c.accent)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { snooze = false }) { Text(tr("Cancel", "取消"), color = c.muted) }
            },
        )
    }

    if (customSnooze) {
        val nowMillis = remember(customSnooze) { System.currentTimeMillis() }
        PlatformSnoozeDateTimeDialog(
            initialMillis = nowMillis,
            minMillis = nowMillis,
            onDismiss = { customSnooze = false },
            onConfirm = { millis ->
                customSnooze = false
                onAction(target, ThreadAction.Snooze, Instant.ofEpochMilli(millis).toString())
            },
        )
    }
}

private val SwipeStripShape = RoundedCornerShape(12.dp)

/**
 * Slides [content] horizontally when dragged toward a side with a configured [RowSwipe],
 * revealing a soft rounded action strip. Releasing past a third of the row (max 120dp) triggers
 * the action and springs the row smoothly back to rest.
 */
@Composable
internal fun SwipeableRow(
    right: RowSwipe?,
    left: RowSwipe?,
    content: @Composable () -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val haptic = LocalHapticFeedback.current
    var offset by remember { mutableFloatStateOf(0f) }
    var armed by remember { mutableStateOf(false) }
    val iconPulse = remember { Animatable(1f) }
    val currentRight by rememberUpdatedState(right)
    val currentLeft by rememberUpdatedState(left)
    val scope = rememberCoroutineScope()

    Box(
        Modifier
            .fillMaxWidth()
            .pointerInput(animationsOff) {
                var slideBack: Job? = null
                var iconPulseJob: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var start = 0f
                    val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                        if (over > 0 && currentRight != null || over < 0 && currentLeft != null) {
                            change.consume()
                            start = over
                        }
                    } ?: return@awaitEachGesture
                    val threshold = minOf(size.width / 3f, 120.dp.toPx())
                    var armedSide = 0
                    var armedSnapshot: RowSwipe? = null
                    fun move(to: Float) {
                        offset = to.coerceIn(
                            if (currentLeft == null) 0f else -size.width.toFloat(),
                            if (currentRight == null) 0f else size.width.toFloat(),
                        )
                        val wasArmed = armed
                        val nowArmed = abs(offset) >= threshold
                        armed = nowArmed
                        if (!nowArmed) {
                            armedSide = 0
                            armedSnapshot = null
                        } else if (!wasArmed) {
                            // Lock the action snapshot when crossing the threshold so mid-drag state shifts
                            // cannot accidentally fire a different destructive action on release.
                            armedSide = if (offset > 0f) 1 else -1
                            armedSnapshot = if (armedSide > 0) currentRight else currentLeft
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (!animationsOff) {
                                iconPulseJob?.cancel()
                                iconPulseJob = scope.launch {
                                    iconPulse.animateTo(1.18f, tween(durationMillis = 70))
                                    iconPulse.animateTo(
                                        targetValue = 1f,
                                        animationSpec = spring(dampingRatio = 0.55f, stiffness = 750f),
                                    )
                                }
                            }
                        }
                    }
                    slideBack?.cancel()
                    var released = false
                    try {
                        move(start)
                        released = horizontalDrag(first.id) {
                            move(offset + it.positionChange().x)
                            it.consume()
                        }
                        if (released && armed && armedSnapshot != null && armedSide != 0) {
                            val liveAction = if (armedSide > 0) currentRight else currentLeft
                            if (liveAction != null && liveAction.label == armedSnapshot?.label) {
                                armedSnapshot?.run?.invoke()
                            }
                        }
                    } finally {
                        armed = false
                        armedSide = 0
                        armedSnapshot = null
                        if (offset != 0f) {
                            slideBack = scope.launch {
                                if (animationsOff) {
                                    offset = 0f
                                } else {
                                    animate(
                                        initialValue = offset,
                                        targetValue = 0f,
                                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
                                    ) { value, _ -> offset = value }
                                }
                            }
                        }
                    }
                }
            },
    ) {
        val revealed by remember { derivedStateOf { if (offset > 0f) 1 else if (offset < 0f) -1 else 0 } }
        if (revealed != 0) {
            (if (revealed > 0) right else left)?.let { swipe ->
                val targetStripBg = if (armed) c.accentSoft else c.s2
                val targetFg = if (armed) c.accent else c.muted
                val stripBgState = if (animationsOff) null else animateColorAsState(
                    targetValue = targetStripBg,
                    animationSpec = tween(110),
                    label = "swipeStripBg",
                )
                val fg = if (animationsOff) targetFg else animateColorAsState(
                    targetValue = targetFg,
                    animationSpec = tween(110),
                    label = "swipeStripFg",
                ).value
                Box(
                    Modifier
                        .matchParentSize()
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .clip(SwipeStripShape)
                        .drawBehind {
                            drawRoundRect(
                                color = stripBgState?.value ?: targetStripBg,
                                cornerRadius = CornerRadius(12.dp.toPx()),
                            )
                        },
                    contentAlignment = if (revealed > 0) Alignment.CenterStart else Alignment.CenterEnd,
                ) {
                    Row(
                        Modifier.padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (revealed > 0 && swipe.icon != null) {
                            Icon(
                                swipe.icon,
                                null,
                                Modifier
                                    .size(16.dp)
                                    .graphicsLayer {
                                        val s = iconPulse.value
                                        scaleX = s
                                        scaleY = s
                                    },
                                tint = fg,
                            )
                        }
                        Text(
                            swipe.label,
                            style = TrefoilType.meta.copy(fontWeight = if (armed) FontWeight.SemiBold else FontWeight.Medium),
                            color = fg,
                        )
                        if (revealed < 0 && swipe.icon != null) {
                            Icon(
                                swipe.icon,
                                null,
                                Modifier
                                    .size(16.dp)
                                    .graphicsLayer {
                                        val s = iconPulse.value
                                        scaleX = s
                                        scaleY = s
                                    },
                                tint = fg,
                            )
                        }
                    }
                }
            }
        }
        // Skip graphicsLayer and background entirely at rest so group lines stay visible and idle rows cost zero.
        Box(
            Modifier.then(
                if (revealed != 0) {
                    Modifier
                        .graphicsLayer { translationX = offset }
                        .drawBehind {
                            if (c.hasBackdrop) {
                                val fadeSpan = 48.dp.toPx().coerceAtLeast(1f)
                                val ratio = (abs(offset) / fadeSpan).coerceIn(0f, 1f)
                                drawRect(color = c.sheet.copy(alpha = 0.18f + 0.78f * ratio))
                            } else {
                                drawRect(color = c.bg)
                            }
                        }
                } else {
                    Modifier
                },
            ),
        ) {
            content()
        }
    }
}

/** Adaptive sheet/dialog for configuring left and right thread-row swipe actions. */
@Composable
internal fun SwipeActionsDialog(
    actions: SwipeActions,
    onChange: (SwipeActions) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    TfAdaptiveSheet(onDismiss = onDismiss, dialogMaxWidth = 440.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    tr("Swipe actions", "滑动手势操作"),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                )
                Text(
                    tr("Choose what sliding a conversation row left or right does.", "自定义在对话列表行上左右滑动时触发的操作。"),
                    style = TrefoilType.meta,
                    color = c.muted,
                )
            }
            Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                SwipeActionsSettings(actions = actions, onChange = onChange)
            }
            Surface(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                color = c.accent,
                contentColor = c.onAccent,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .tactileSpringPress(pressedScale = 0.97f)
                    .focusRing(RoundedCornerShape(14.dp))
                    .handPointer(),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(tr("Done", "完成"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Body of [SwipeActionsDialog], split out so previews and settings screens can embed it directly. */
@Composable
internal fun SwipeActionsSettings(
    actions: SwipeActions,
    onChange: (SwipeActions) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SwipeSide(
            title = tr("Swipe right", "向右滑动"),
            chosen = actions.right,
        ) { onChange(actions.copy(right = it)) }
        SwipeSide(
            title = tr("Swipe left", "向左滑动"),
            chosen = actions.left,
        ) { onChange(actions.copy(left = it)) }
    }
}

@Composable
private fun SwipeSide(
    title: String,
    chosen: SwipeAction,
    choose: (SwipeAction) -> Unit,
) {
    val c = Tf.colors
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel(title, Modifier.padding(start = 4.dp).semantics { heading() })
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(c.s1),
        ) {
            SwipeAction.entries.forEachIndexed { index, action ->
                val selected = action == chosen
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .background(if (selected) c.accentSoft.copy(alpha = 0.55f) else c.s1)
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { choose(action) },
                        )
                        .handPointer()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = c.accent,
                            unselectedColor = c.muted,
                        ),
                    )
                    Text(
                        action.label,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        ),
                        color = if (selected) c.text else c.text.copy(alpha = 0.9f),
                    )
                }
                if (index < SwipeAction.entries.lastIndex) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 48.dp, end = 12.dp)
                            .height(0.5.dp)
                            .background(c.line.copy(alpha = 0.5f)),
                    )
                }
            }
        }
    }
}
