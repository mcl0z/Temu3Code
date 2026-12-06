package com.tajchert.trefoil.ui.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.FollowUpMode
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.ui.ComposerButton
import com.tajchert.trefoil.ui.ComposerPrimary
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.ThreadFilter
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.platform.platformHasHardwareKeyboard
import com.tajchert.trefoil.ui.threadSections
import com.tajchert.trefoil.ui.threadShelves
import com.tajchert.trefoil.ui.tr

/**
 * Desktop hardware-keyboard shortcut table, dispatcher, registry, and cheat sheet dialog.
 * Mirrors [Shortcuts] without Android-only `KeyboardShortcutGroup` or `LocalConfiguration`.
 */
internal enum class ShortcutId {
    ShowShortcuts, Dismiss, Refresh,
    NewThread, SearchThreads, NextThread, PreviousThread, NextNeedsYou,
    GoThreads, GoScreens, GoServers, GoUsage, MachineSwitcher,
    ToggleThreadList, ToggleSidePanel, OpenAgents, ModelPicker,
    ComposerSend, ComposerSendAndMoveOn, ComposerNewline, ComposerSendOther, StartThread,
}

internal enum class ShortcutScope { Global, Composer, NewThread }

internal data class Chord(
    val key: Key,
    val keyName: String,
    val ctrl: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
    val meta: Boolean = false,
) {
    val label: String
        get() = (listOfNotNull(
            "Ctrl".takeIf { ctrl },
            "Alt".takeIf { alt },
            "Shift".takeIf { shift },
            "Meta".takeIf { meta },
        ) + keyName).joinToString("+")

    val parts: List<String> get() = label.split('+')

    val safeForGlobal: Boolean get() = ctrl || alt || meta || key == Key.Escape || key in FunctionKeys

    fun matches(event: KeyEvent): Boolean = event.key == key &&
        event.isCtrlPressed == ctrl &&
        event.isShiftPressed == shift &&
        event.isAltPressed == alt &&
        event.isMetaPressed == meta
}

private val FunctionKeys = setOf(
    Key.F1, Key.F2, Key.F3, Key.F4, Key.F5, Key.F6,
    Key.F7, Key.F8, Key.F9, Key.F10, Key.F11, Key.F12,
)

internal data class ShortcutEntry(
    val id: ShortcutId,
    val label: String,
    val group: String,
    val chords: List<Chord>,
    val scope: ShortcutScope = ShortcutScope.Global,
)

internal val GroupGeneral: String get() = l10n("General", "通用")
internal val GroupThreads: String get() = l10n("Threads", "对话")
internal val GroupNavigation: String get() = l10n("Navigation", "导航")
internal val GroupPanels: String get() = l10n("Panels", "面板")
internal val GroupMessage: String get() = l10n("Message box", "输入框")

internal val ShortcutGroups: List<String>
    get() = listOf(GroupGeneral, GroupThreads, GroupNavigation, GroupPanels, GroupMessage)

private fun ctrl(key: Key, name: String, shift: Boolean = false) = Chord(key, name, ctrl = true, shift = shift)

internal val ShortcutTable: List<ShortcutEntry>
    get() = listOf(
        ShortcutEntry(ShortcutId.ShowShortcuts, l10n("Keyboard shortcuts", "键盘快捷键"), GroupGeneral, listOf(ctrl(Key.Slash, "/"), Chord(Key.F1, "F1"))),
        ShortcutEntry(ShortcutId.Dismiss, l10n("Close or go back", "关闭或返回"), GroupGeneral, listOf(Chord(Key.Escape, "Esc"))),
        ShortcutEntry(ShortcutId.Refresh, l10n("Refresh", "刷新"), GroupGeneral, listOf(ctrl(Key.R, "R"), Chord(Key.F5, "F5"))),

        ShortcutEntry(ShortcutId.NewThread, l10n("New thread", "新建对话"), GroupThreads, listOf(ctrl(Key.N, "N"))),
        ShortcutEntry(ShortcutId.SearchThreads, l10n("Search threads", "搜索对话"), GroupThreads, listOf(ctrl(Key.K, "K"), ctrl(Key.F, "F"))),
        ShortcutEntry(ShortcutId.NextThread, l10n("Next thread", "下一个对话"), GroupThreads, listOf(Chord(Key.DirectionDown, "Down", alt = true), ctrl(Key.RightBracket, "]"))),
        ShortcutEntry(ShortcutId.PreviousThread, l10n("Previous thread", "上一个对话"), GroupThreads, listOf(Chord(Key.DirectionUp, "Up", alt = true), ctrl(Key.LeftBracket, "["))),
        ShortcutEntry(ShortcutId.NextNeedsYou, l10n("Next thread that needs you", "下一个需要处理的对话"), GroupThreads, listOf(ctrl(Key.U, "U", shift = true))),

        ShortcutEntry(ShortcutId.GoThreads, l10n("Threads", "对话"), GroupNavigation, listOf(ctrl(Key.One, "1"))),
        ShortcutEntry(ShortcutId.GoScreens, l10n("Screens", "屏幕"), GroupNavigation, listOf(ctrl(Key.Two, "2"))),
        ShortcutEntry(ShortcutId.GoServers, l10n("Dev servers", "开发服务"), GroupNavigation, listOf(ctrl(Key.Three, "3"))),
        ShortcutEntry(ShortcutId.GoUsage, l10n("Limits & usage", "额度与用量"), GroupNavigation, listOf(ctrl(Key.Four, "4"))),

        ShortcutEntry(ShortcutId.MachineSwitcher, l10n("Switch machine", "切换设备"), GroupNavigation, listOf(ctrl(Key.M, "M", shift = true))),

        ShortcutEntry(ShortcutId.ToggleThreadList, l10n("Show or hide the thread list", "显示或隐藏对话列表"), GroupPanels, listOf(ctrl(Key.Backslash, "\\"))),
        ShortcutEntry(ShortcutId.ToggleSidePanel, l10n("Show or hide the side panel", "显示或隐藏侧边栏"), GroupPanels, listOf(ctrl(Key.Period, "."))),
        ShortcutEntry(ShortcutId.OpenAgents, l10n("Agents", "代理"), GroupPanels, listOf(ctrl(Key.A, "A", shift = true))),

        ShortcutEntry(ShortcutId.ModelPicker, l10n("Choose the model", "选择模型"), GroupMessage, listOf(ctrl(Key.L, "L", shift = true))),
        ShortcutEntry(ShortcutId.ComposerSend, l10n("Send (or steer, or queue)", "发送（或引导、加入队列）"), GroupMessage, listOf(Chord(Key.Enter, "Enter")), ShortcutScope.Composer),
        ShortcutEntry(ShortcutId.ComposerSendAndMoveOn, l10n("Send and open next", "发送并打开下一个"), GroupMessage, listOf(ctrl(Key.Enter, "Enter")), ShortcutScope.Composer),
        ShortcutEntry(ShortcutId.ComposerNewline, l10n("New line", "换行"), GroupMessage, listOf(Chord(Key.Enter, "Enter", shift = true), Chord(Key.Enter, "Enter", alt = true)), ShortcutScope.Composer),
        ShortcutEntry(ShortcutId.ComposerSendOther, l10n("Send the other way (steer or queue)", "以另一种方式发送（引导或加入队列）"), GroupMessage, listOf(ctrl(Key.Enter, "Enter", shift = true)), ShortcutScope.Composer),
        ShortcutEntry(ShortcutId.StartThread, l10n("Start the thread (New thread)", "开始对话（新建对话）"), GroupMessage, listOf(ctrl(Key.Enter, "Enter")), ShortcutScope.NewThread),
    )

private val ChordsById = ShortcutTable.associate { it.id to it.chords }

internal fun shortcutHint(id: ShortcutId): String? = ChordsById[id]?.firstOrNull()?.label

internal fun labelWithShortcut(label: String, id: ShortcutId): String =
    shortcutHint(id)?.let { "$label ($it)" } ?: label

@Composable
internal fun tooltipWithShortcut(label: String, id: ShortcutId): String =
    if (platformHasHardwareKeyboard()) labelWithShortcut(label, id) else label

internal fun shortcutFor(event: KeyEvent): ShortcutEntry? =
    ShortcutTable.firstOrNull { it.scope == ShortcutScope.Global && it.chords.any { chord -> chord.matches(event) } }

internal fun dispatchShortcut(
    event: KeyEvent,
    modalOpen: Boolean,
    bindings: Map<ShortcutId, () -> Boolean>,
    registered: (ShortcutId) -> (() -> Boolean)? = { null },
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val entry = shortcutFor(event) ?: return false
    if (modalOpen && entry.id != ShortcutId.ShowShortcuts && entry.id != ShortcutId.Dismiss) return false
    return (bindings[entry.id] ?: registered(entry.id))?.invoke() ?: false
}

internal class ShortcutRegistry {
    class Registration internal constructor(internal val action: () -> Boolean)

    private val actions = HashMap<ShortcutId, Registration>()

    fun register(id: ShortcutId, action: () -> Boolean): Registration =
        Registration(action).also { actions[id] = it }

    fun unregister(id: ShortcutId, registration: Registration) {
        if (actions[id] === registration) actions.remove(id)
    }

    fun action(id: ShortcutId): (() -> Boolean)? = actions[id]?.action
}

internal val LocalShortcutRegistry = staticCompositionLocalOf<ShortcutRegistry?> { null }

@Composable
internal fun RegisterShortcut(id: ShortcutId, enabled: Boolean = true, action: () -> Unit) {
    val registry = LocalShortcutRegistry.current
    val latest = rememberUpdatedState(action)
    if (registry != null && enabled) {
        DisposableEffect(registry, id) {
            val registration = registry.register(id) { latest.value(); true }
            onDispose { registry.unregister(id, registration) }
        }
    }
}

internal fun registeredShortcutVisible(id: ShortcutId, listHidden: Boolean, transient: TransientList): Boolean = when (id) {
    ShortcutId.SearchThreads -> !listHidden && transient != TransientList.HideList && transient != TransientList.PanelOpen
    ShortcutId.ModelPicker -> transient != TransientList.ListOnly
    else -> true
}

internal class ShortcutHost {
    var bindings: Map<ShortcutId, () -> Boolean> = emptyMap()
    var modalOpen: () -> Boolean = { false }
    val registry = ShortcutRegistry()
    var visible: (ShortcutId) -> Boolean = { true }

    fun dispatch(event: KeyEvent): Boolean =
        dispatchShortcut(event, modalOpen(), bindings) { id -> registry.action(id)?.takeIf { visible(id) } }
}

internal fun listedThreadIds(threads: List<ThreadSummary>, now: Long = System.currentTimeMillis()): List<String> =
    threadSections(threadShelves(threads, now), ThreadFilter.All).filter { !it.folded }.flatMap { section -> section.threads.map { it.id } }

internal fun adjacentThreadId(order: List<String>, currentId: String?, step: Int): String? {
    if (order.isEmpty()) return null
    val index = order.indexOf(currentId)
    if (index < 0) return if (step > 0) order.first() else order.last()
    return order.getOrNull(index + step)
}

internal fun nextNeedsYouId(needsYou: List<String>, currentId: String?): String? {
    val others = needsYou.filter { it != currentId }
    if (others.isEmpty()) return null
    val index = needsYou.indexOf(currentId)
    if (index < 0) return others.first()
    return (1..needsYou.size).map { needsYou[(index + it) % needsYou.size] }.firstOrNull { it != currentId }
}

internal fun alternateFollowUp(button: ComposerButton, canSteer: Boolean): FollowUpMode? = when {
    !button.enabled -> null
    button.action == ComposerPrimary.Steer -> FollowUpMode.Queue
    button.action == ComposerPrimary.Queue && canSteer -> FollowUpMode.Steer
    else -> null
}

internal fun isStartThreadChord(event: KeyEvent): Boolean =
    (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
        (event.isCtrlPressed || event.isMetaPressed) &&
        !event.isShiftPressed &&
        !event.isAltPressed

@Composable
internal fun KeyboardShortcutsDialog(onDismiss: () -> Unit) {
    TfAdaptiveSheet(onDismiss = onDismiss, dialogMaxWidth = 720.dp, dialogMaxHeight = 640.dp) {
        KeyboardShortcutsContent(onDismiss)
    }
}

@Composable
internal fun ShortcutsSheet(onDismiss: () -> Unit) = KeyboardShortcutsDialog(onDismiss)

private val CheatSheetTwoColumns = 640.dp

@Composable
internal fun KeyboardShortcutsContent(onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
    Column(
        modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { event ->
                val chords = ChordsById[ShortcutId.ShowShortcuts]
                if (event.type == KeyEventType.KeyDown && chords != null && chords.any { it.matches(event) }) {
                    onClose()
                    true
                } else false
            }
            .focusRequester(focus)
            .focusTarget(),
    ) {
        Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr("Keyboard shortcuts", "键盘快捷键"),
                style = MaterialTheme.typography.headlineSmall,
                color = c.text,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TfIconButton(TfIcons.Close, tr("Close", "关闭"), onClose, Modifier.size(48.dp), tint = c.text)
        }
        BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
            val two = maxWidth >= CheatSheetTwoColumns
            val scroll = rememberScrollState()
            Column(Modifier.verticalScroll(scroll).padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
                if (two) {
                    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                        Column(Modifier.weight(1f)) { ShortcutGroups.take(3).forEach { ShortcutGroupBlock(it) } }
                        Column(Modifier.weight(1f)) { ShortcutGroups.drop(3).forEach { ShortcutGroupBlock(it) } }
                    }
                } else {
                    ShortcutGroups.forEach { ShortcutGroupBlock(it) }
                }
            }
            if (scroll.canScrollBackward) Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(1.dp).background(c.line))
            if (scroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(c.line))
        }
    }
}

@Composable
private fun ColumnScope.ShortcutGroupBlock(group: String) {
    val c = Tf.colors
    Text(
        group.uppercase(),
        Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
        style = TrefoilType.section,
        color = c.muted,
    )
    val orSep = tr(" or ", " 或 ")
    val plusSep = tr(" plus ", " 加 ")
    ShortcutTable.filter { it.group == group }.forEach { entry ->
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .padding(vertical = 4.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "${entry.label}: ${entry.chords.joinToString(orSep) { it.label.replace("+", plusSep) }}"
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(entry.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.text)
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                entry.chords.forEach { chord ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        chord.parts.forEach { KeyCap(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyCap(text: String) {
    val c = Tf.colors
    Surface(shape = RoundedCornerShape(6.dp), color = c.s2, contentColor = c.text, border = BorderStroke(1.dp, c.line)) {
        Text(text, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = TrefoilType.meta, maxLines = 1)
    }
}
