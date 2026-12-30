package com.tajchert.trefoil.ui.adaptive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TooltipHoverDelayMillis = 400L
private const val TooltipAutoHideDelayMillis = 1500L
private val TooltipSpacing = 4.dp
private val TooltipViewportMargin = 4.dp
private val TooltipMinWidth = 40.dp
private val TooltipMaxWidth = 200.dp
private val TooltipMinHeight = 24.dp

/**
 * Lightweight lazy tooltip above one control, shown on hover, keyboard focus and long-press. Avoids mounting
 * Material 3's `TooltipBox`, `TooltipState`, position provider and idle pointer coroutines until actually triggered.
 * Keep the control's own content description: the tooltip never replaces it. Skip it where long-press already drags,
 * selects or opens a menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TfTooltip(label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    val onShowChange = remember { { visible: Boolean -> shown = visible } }
    Box(modifier.then(LazyTooltipElement(label = label, onShowChange = onShowChange))) {
        content()
        if (shown && label.isNotEmpty()) {
            val density = LocalDensity.current
            val positionProvider = remember(density) {
                with(density) {
                    LazyTooltipPositionProvider(
                        spacingPx = TooltipSpacing.roundToPx(),
                        marginPx = TooltipViewportMargin.roundToPx(),
                    )
                }
            }
            Popup(
                popupPositionProvider = positionProvider,
                onDismissRequest = { shown = false },
                properties = PopupProperties(focusable = false, clippingEnabled = true),
            ) {
                Surface(
                    shape = TooltipDefaults.plainTooltipContainerShape,
                    color = TooltipDefaults.plainTooltipContainerColor,
                    contentColor = TooltipDefaults.plainTooltipContentColor,
                    shadowElevation = 0.dp,
                ) {
                    Box(
                        Modifier
                            .sizeIn(minWidth = TooltipMinWidth, maxWidth = TooltipMaxWidth, minHeight = TooltipMinHeight)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private class LazyTooltipPositionProvider(
    private val spacingPx: Int,
    private val marginPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
        val x = (anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2)
            .coerceIn(marginPx, maxX)
        val aboveY = anchorBounds.top - popupContentSize.height - spacingPx
        val y = if (aboveY >= marginPx) {
            aboveY
        } else {
            val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
            (anchorBounds.bottom + spacingPx).coerceIn(marginPx, maxY)
        }
        return IntOffset(x, y)
    }
}

private data class LazyTooltipElement(
    val label: String,
    val onShowChange: (Boolean) -> Unit,
) : ModifierNodeElement<LazyTooltipNode>() {
    override fun create(): LazyTooltipNode = LazyTooltipNode(label = label, onShowChange = onShowChange)

    override fun update(node: LazyTooltipNode) {
        node.update(label = label, onShowChange = onShowChange)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "lazyTooltip"
        properties["label"] = label
    }
}

private class LazyTooltipNode(
    private var label: String,
    private var onShowChange: (Boolean) -> Unit,
) : Modifier.Node(),
    PointerInputModifierNode,
    FocusEventModifierNode,
    CompositionLocalConsumerModifierNode {

    private var hoverJob: Job? = null
    private var longPressJob: Job? = null
    private var autoHideJob: Job? = null
    private var activePointerId: PointerId? = null
    private var downPosition: Offset = Offset.Zero
    private var downTimeMillis: Long = 0L
    private var movedPastSlop: Boolean = false
    private var longPressTriggered: Boolean = false
    private var suppressFocusUntilBlur: Boolean = false

    fun update(label: String, onShowChange: (Boolean) -> Unit) {
        this.label = label
        this.onShowChange = onShowChange
        if (label.isEmpty()) {
            cancelAllJobs()
            resetPointerTracking()
            longPressTriggered = false
            onShowChange(false)
        }
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (pass != PointerEventPass.Initial) return
        val changes = pointerEvent.changes
        if (changes.isEmpty()) return

        when (pointerEvent.type) {
            PointerEventType.Enter -> {
                if (label.isEmpty() || changes.none { it.type == PointerType.Mouse }) return
                autoHideJob?.cancel()
                autoHideJob = null
                hoverJob?.cancel()
                hoverJob = coroutineScope.launch {
                    delay(TooltipHoverDelayMillis)
                    if (isAttached) onShowChange(true)
                }
            }

            PointerEventType.Exit -> {
                hoverJob?.cancel()
                hoverJob = null
                if (!longPressTriggered) onShowChange(false)
            }

            PointerEventType.Press -> {
                suppressFocusUntilBlur = true
                hoverJob?.cancel()
                hoverJob = null
                autoHideJob?.cancel()
                autoHideJob = null
                val down = changes.firstOrNull { !it.previousPressed && it.pressed } ?: return
                if (down.type == PointerType.Mouse) {
                    longPressJob?.cancel()
                    longPressJob = null
                    resetPointerTracking()
                    longPressTriggered = false
                    onShowChange(false)
                    return
                }
                if (label.isEmpty()) return
                onShowChange(false)
                activePointerId = down.id
                downPosition = down.position
                downTimeMillis = down.uptimeMillis
                movedPastSlop = false
                longPressTriggered = false
                val timeoutMs = currentValueOf(LocalViewConfiguration).longPressTimeoutMillis
                val pointerId = down.id
                longPressJob?.cancel()
                longPressJob = coroutineScope.launch {
                    delay(timeoutMs)
                    if (isAttached && activePointerId == pointerId && !movedPastSlop) {
                        longPressTriggered = true
                        onShowChange(true)
                    }
                }
            }

            PointerEventType.Move -> {
                val trackedId = activePointerId ?: return
                if (movedPastSlop) return
                val change = changes.firstOrNull { it.id == trackedId } ?: return
                val touchSlop = currentValueOf(LocalViewConfiguration).touchSlop
                val outOfBounds = change.position.x < 0f || change.position.y < 0f ||
                    change.position.x > bounds.width.toFloat() || change.position.y > bounds.height.toFloat()
                if (!change.pressed || outOfBounds || (change.position - downPosition).getDistance() > touchSlop) {
                    movedPastSlop = true
                    longPressJob?.cancel()
                    longPressJob = null
                }
            }

            PointerEventType.Release -> {
                val trackedId = activePointerId ?: return
                val change = changes.firstOrNull { it.id == trackedId && !it.pressed } ?: return
                longPressJob?.cancel()
                longPressJob = null
                if (longPressTriggered) {
                    change.consume()
                    scheduleAutoHide()
                }
                resetPointerTracking()
            }
        }
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.hasFocus) {
            if (!suppressFocusUntilBlur && label.isNotEmpty()) {
                hoverJob?.cancel()
                hoverJob = null
                autoHideJob?.cancel()
                autoHideJob = null
                onShowChange(true)
            }
        } else {
            suppressFocusUntilBlur = false
            hoverJob?.cancel()
            hoverJob = null
            if (!longPressTriggered) onShowChange(false)
        }
    }

    override fun onCancelPointerInput() {
        longPressJob?.cancel()
        longPressJob = null
        hoverJob?.cancel()
        hoverJob = null
        autoHideJob?.cancel()
        autoHideJob = null
        resetPointerTracking()
        longPressTriggered = false
        onShowChange(false)
    }

    override fun onDetach() {
        cancelAllJobs()
        resetPointerTracking()
        longPressTriggered = false
        suppressFocusUntilBlur = false
        onShowChange(false)
    }

    private fun scheduleAutoHide() {
        autoHideJob?.cancel()
        autoHideJob = coroutineScope.launch {
            delay(TooltipAutoHideDelayMillis)
            if (isAttached) {
                longPressTriggered = false
                onShowChange(false)
            }
        }
    }

    private fun cancelAllJobs() {
        hoverJob?.cancel()
        hoverJob = null
        longPressJob?.cancel()
        longPressJob = null
        autoHideJob?.cancel()
        autoHideJob = null
    }

    private fun resetPointerTracking() {
        activePointerId = null
        downPosition = Offset.Zero
        downTimeMillis = 0L
        movedPastSlop = false
    }
}

/**
 * Icon-only button with [label] as content description and tooltip ([tooltip] overrides the tooltip text, e.g. to add a shortcut).
 * Renders exactly like `IconButton(onClick, modifier) { Icon(icon, label, Modifier.size(iconSize), tint = tint) }`, so swapping a
 * plain IconButton for it does not move pixels; pass the same `Modifier.size(…)` the old call used. [tint] unspecified keeps the
 * button's content colour (dimmed when disabled).
 */
@Composable
internal fun TfIconButton(
    icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = Color.Unspecified,
    iconSize: Dp = 24.dp, tooltip: String = label, colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
) {
    TfTooltip(tooltip) {
        IconButton(onClick = onClick, modifier = modifier.handPointer(enabled), enabled = enabled, colors = colors) {
            Icon(icon, label, Modifier.size(iconSize), tint = if (tint.isSpecified) tint else LocalContentColor.current)
        }
    }
}

/**
 * Lazy selection container for desktop message hot paths. On non-desktop platforms (or when
 * [LocalDesktopWindowChrome] is null) it delegates directly to [SelectionContainer]. On desktop it
 * defers mounting [SelectionContainer] (and its registrar/manager/saveable state) until pointer
 * enter, press, or focus arrives, latching active until disposal so hover-then-drag, right-click
 * copy, and Ctrl+C work seamlessly with zero selection setup overhead during thread switches.
 */
@Composable
internal fun LazySelectionContainer(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (LocalDesktopWindowChrome.current == null) {
        SelectionContainer(modifier = modifier, content = content)
        return
    }
    var active by remember { mutableStateOf(false) }
    if (active) {
        SelectionContainer(modifier = modifier, content = content)
    } else {
        val onActivate = remember { { active = true } }
        Box(modifier = modifier.then(LazySelectionActivateElement(onActivate = onActivate))) {
            content()
        }
    }
}

private data class LazySelectionActivateElement(
    val onActivate: () -> Unit,
) : ModifierNodeElement<LazySelectionActivateNode>() {
    override fun create(): LazySelectionActivateNode = LazySelectionActivateNode(onActivate = onActivate)

    override fun update(node: LazySelectionActivateNode) {
        node.update(onActivate = onActivate)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "lazySelectionActivate"
    }
}

private class LazySelectionActivateNode(
    private var onActivate: () -> Unit,
) : Modifier.Node(),
    PointerInputModifierNode,
    FocusEventModifierNode {

    private var activated: Boolean = false

    fun update(onActivate: () -> Unit) {
        this.onActivate = onActivate
    }

    private fun activateOnce() {
        if (activated) return
        activated = true
        onActivate()
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (pass != PointerEventPass.Initial || activated) return
        val type = pointerEvent.type
        if (type == PointerEventType.Enter || type == PointerEventType.Press) {
            activateOnce()
        }
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.hasFocus) {
            activateOnce()
        }
    }

    override fun onCancelPointerInput() = Unit
}
