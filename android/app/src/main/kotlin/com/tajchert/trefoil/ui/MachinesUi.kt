package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.adaptive.AdaptiveSpec
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.TfTwoPane
import com.tajchert.trefoil.ui.adaptive.maxContentWidth
import com.tajchert.trefoil.ui.adaptive.rememberTwoPaneState
import com.tajchert.trefoil.ui.adaptive.usesDialog
import com.tajchert.trefoil.ui.adaptive.windowSizeDp
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.onSecondaryPress
import com.tajchert.trefoil.ui.adaptive.focusRing
import java.util.Locale
import kotlin.math.round
import kotlin.math.roundToInt

data class ServerUpdateUiState(
    val environmentId: String? = null,
    val checking: Boolean = false,
    val updating: Boolean = false,
    val availableRelease: ServerNpmReleaseInfo? = null,
    val notice: String? = null,
)

internal data class MachineExtrasUi(
    val onRename: ((SavedEnvironment, String) -> Unit)? = null,
    val hostResources: HostResourcesSnapshot? = null,
    val onRefreshHostResources: (() -> Unit)? = null,
    val pinnedEnvironmentIds: Set<String> = emptySet(),
    val onTogglePin: ((SavedEnvironment) -> Unit)? = null,
    val serverUpdate: ServerUpdateUiState = ServerUpdateUiState(),
    val providerActionBusy: Set<String> = emptySet(),
    val providerNotice: String? = null,
    val onCheckServerUpdate: (() -> Unit)? = null,
    val onApplyServerUpdate: (() -> Unit)? = null,
    val onRefreshProviders: (() -> Unit)? = null,
    val onUpdateProvider: ((driver: String, instanceId: String?, targetVersion: String?) -> Unit)? = null,
    val onUpdateAllProviders: (() -> Unit)? = null,
)

/** Moves environments whose id is in [pinnedIds] to the front while preserving relative order in both groups. */
internal fun sortMachinesByPinned(
    saved: List<SavedEnvironment>,
    pinnedIds: Set<String>,
): List<SavedEnvironment> {
    if (pinnedIds.isEmpty() || saved.size <= 1) return saved
    val (pinned, unpinned) = saved.partition { it.id in pinnedIds }
    if (pinned.isEmpty() || unpinned.isEmpty()) return saved
    return pinned + unpinned
}

internal val LocalMachineExtras = compositionLocalOf { MachineExtrasUi() }

/** Text-field styling shared by the connect flows: accent focus, line border, s1 container. */
@Composable
internal fun tfFieldColors(): TextFieldColors {
    val c = Tf.colors
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent, unfocusedBorderColor = c.line, disabledBorderColor = c.line.copy(alpha = .5f),
        errorBorderColor = c.red, focusedLabelColor = c.accent, unfocusedLabelColor = c.muted, cursorColor = c.accent,
        focusedContainerColor = c.s1, unfocusedContainerColor = c.s1, disabledContainerColor = c.s1,
    )
}

internal val TfFieldShape = RoundedCornerShape(14.dp)

/** How Machines lays itself out for the width of its container (never the window). */
internal enum class MachinesLayout {
    /** Phone column, edge to edge: today's screen. */
    Phone,
    /** First run on a wider container: one centred onboarding card. */
    FirstRunCard,
    /** Saved machines on a medium container: two columns of cards in a centred column. */
    Column,
    /** Saved machines on an expanded container: list beside an inspector of the selected machine. */
    ListDetail,
}

internal object MachinesLayoutSpec {
    const val ColumnMax = 760f
    const val FirstRunCardMax = 560f
    const val FirstRunNarrowCardMax = 520f
    const val FirstRunNarrowBelow = 720f
    const val ListWidth = 360f
    /** Widest a lone saved machine grows in the two-column list. */
    const val SingleCardMax = 480f
    /** Inspector content: start-aligned, at most this wide. */
    const val InspectorContentMax = 760f
    /** Add tile height in the list pane beside the inspector. */
    const val ListAddTileMinHeight = 76f
}

internal fun machinesLayout(containerWidthDp: Float, hasSaved: Boolean): MachinesLayout = when {
    containerWidthDp < AdaptiveSpec.MediumMinWidth -> MachinesLayout.Phone
    !hasSaved -> MachinesLayout.FirstRunCard
    containerWidthDp >= AdaptiveSpec.ExpandedMinWidth -> MachinesLayout.ListDetail
    else -> MachinesLayout.Column
}

internal fun firstRunCardMaxWidth(containerWidthDp: Float): Float =
    if (containerWidthDp < MachinesLayoutSpec.FirstRunNarrowBelow) MachinesLayoutSpec.FirstRunNarrowCardMax else MachinesLayoutSpec.FirstRunCardMax

/** The machine the inspector shows: the one the user picked, else the connected one, else the first saved; null only when nothing is saved. */
internal fun selectedMachine(saved: List<SavedEnvironment>, chosenId: String?, connectedId: String?): SavedEnvironment? =
    saved.firstOrNull { it.id == chosenId } ?: saved.firstOrNull { it.id == connectedId } ?: saved.firstOrNull()

/**
 * Machines: saved T3 environments, the current connection, and ways to add one.
 * [onBack] is null when there is nothing to go back to (no environment connected yet, or the shell offers its own navigation).
 * [onOpenUsage] makes the "Tightest limit" tile of the wide inspector open Limits & usage; without it the tile is not tappable.
 */
@Composable
internal fun MachinesScreen(
    state: ClientState, saved: List<SavedEnvironment>,
    onConnect: (SavedEnvironment) -> Unit, onForget: (SavedEnvironment) -> Unit,
    onPair: () -> Unit, onSsh: () -> Unit, onDisconnect: () -> Unit,
    onBack: (() -> Unit)?, modifier: Modifier = Modifier,
    probes: Map<String, MachineProbe> = emptyMap(),
    onAllowLocalHttp: (SavedEnvironment, Boolean) -> Unit = { _, _ -> },
    expandedRoutes: Set<String> = emptySet(),
    onOpenUsage: (() -> Unit)? = null,
    onRename: ((SavedEnvironment, String) -> Unit)? = null,
    hostResources: HostResourcesSnapshot? = null,
    machineEdits: MachineEdits? = null,
) {
    val c = Tf.colors
    val extras = LocalMachineExtras.current
    val effectiveRename = machineEdits?.rename ?: onRename ?: extras.onRename
    val effectiveResources = hostResources ?: extras.hostResources
    val pinnedIds = remember(saved, extras.pinnedEnvironmentIds) {
        buildSet {
            addAll(extras.pinnedEnvironmentIds)
            saved.forEach { if (it.pinned) add(it.id) }
        }
    }
    val onTogglePin: ((SavedEnvironment) -> Unit)? = when {
        machineEdits != null -> { env -> machineEdits.setPinned(env, env.id !in pinnedIds) }
        extras.onTogglePin != null -> extras.onTogglePin
        else -> null
    }
    val displaySaved = remember(saved, pinnedIds) { sortMachinesByPinned(saved, pinnedIds) }
    LaunchedEffect(state.environment?.id, state.connection) {
        if (state.connection == ConnectionStatus.Connected) extras.onRefreshHostResources?.invoke()
    }
    // Saved by id: a restored dialog needs the machine to still exist, else it stays closed.
    var forgettingId by rememberSaveable { mutableStateOf<String?>(null) }
    val forgetting = saved.firstOrNull { it.id == forgettingId }
    var renamingId by rememberSaveable { mutableStateOf<String?>(null) }
    val renaming = saved.firstOrNull { it.id == renamingId }
    val requestRename: ((SavedEnvironment) -> Unit)? = effectiveRename?.let { { env -> renamingId = env.id } }
    // The list-detail selection lives here, above the layout switch, so it survives the container crossing 840dp and back.
    // Machine ids are not secrets; a forgotten or unknown id falls back to the connected (else first) machine.
    var chosenId by rememberSaveable { mutableStateOf<String?>(null) }
    BoxWithConstraints(modifier.background(c.screenBg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val containerWidth = maxWidth.value
        when (machinesLayout(containerWidth, saved.isNotEmpty())) {
            MachinesLayout.FirstRunCard -> MachinesFirstRun(containerWidth, state, onBack, onPair, onSsh)
            MachinesLayout.ListDetail -> MachinesListDetail(
                state, displaySaved, probes, chosenId, onChoose = { chosenId = it }, onConnect = onConnect, onForget = { forgettingId = it.id }, onPair = onPair, onSsh = onSsh,
                onDisconnect = onDisconnect, onBack = onBack, onAllowLocalHttp = onAllowLocalHttp, onOpenUsage = onOpenUsage,
                onRename = requestRename, hostResources = effectiveResources, pinnedIds = pinnedIds, onTogglePin = onTogglePin)
            MachinesLayout.Column -> MachinesWideColumn(
                state = state, saved = displaySaved, probes = probes, onConnect = onConnect,
                onForget = { forgettingId = it.id }, onPair = onPair, onSsh = onSsh, onDisconnect = onDisconnect, onBack = onBack,
                onAllowLocalHttp = onAllowLocalHttp, expandedRoutes = expandedRoutes,
                onRename = requestRename, hostResources = effectiveResources, pinnedIds = pinnedIds, onTogglePin = onTogglePin)
            else -> MachinesColumn(
                state = state, saved = displaySaved, probes = probes, onConnect = onConnect,
                onForget = { forgettingId = it.id }, onPair = onPair, onSsh = onSsh, onDisconnect = onDisconnect, onBack = onBack,
                onAllowLocalHttp = onAllowLocalHttp, expandedRoutes = expandedRoutes,
                onRename = requestRename, hostResources = effectiveResources, pinnedIds = pinnedIds, onTogglePin = onTogglePin)
        }
    }
    forgetting?.let { environment ->
        AlertDialog(onDismissRequest = { forgettingId = null }, containerColor = c.sheet, shape = RoundedCornerShape(28.dp),
            title = { Text(tr("Forget ${environment.name}?", "确认移除 ${environment.name}？")) },
            text = { Text(tr("Saved credentials for this machine are removed from this device. You can pair it again later.", "此设备保存的凭据将从本机清除。之后可随时重新配对。"), color = c.muted) },
            confirmButton = { TextButton(onClick = { forgettingId = null; onForget(environment) }) { Text(tr("Forget", "移除"), color = c.red) } },
            dismissButton = { TextButton(onClick = { forgettingId = null }) { Text(tr("Cancel", "取消")) } })
    }
    if (renaming != null && effectiveRename != null) {
        RenameMachineDialog(
            environment = renaming,
            onDismiss = { renamingId = null },
            onConfirm = { newName ->
                renamingId = null
                effectiveRename(renaming, newName)
            },
        )
    }
}

@Composable
private fun RenameMachineDialog(
    environment: SavedEnvironment,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val c = Tf.colors
    var draft by rememberSaveable(environment.id) { mutableStateOf(environment.name) }
    val trimmed = draft.trim()
    val canSave = trimmed.isNotEmpty()
    val submit = { if (canSave) onConfirm(trimmed) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.sheet,
        shape = RoundedCornerShape(28.dp),
        icon = { Icon(TfIcons.Edit, null, tint = c.accent) },
        title = { Text(tr("Rename machine", "重命名设备")) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text(tr("Display name", "显示名称")) },
                singleLine = true,
                shape = TfFieldShape,
                colors = tfFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = canSave) {
                Text(tr("Save", "保存"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("Cancel", "取消"), color = c.muted)
            }
        },
    )
}

/** Today's Machines list on a phone-width container. */
@Composable
private fun MachinesColumn(
    state: ClientState, saved: List<SavedEnvironment>, probes: Map<String, MachineProbe>,
    onConnect: (SavedEnvironment) -> Unit, onForget: (SavedEnvironment) -> Unit, onPair: () -> Unit, onSsh: () -> Unit, onDisconnect: () -> Unit,
    onBack: (() -> Unit)?, onAllowLocalHttp: (SavedEnvironment, Boolean) -> Unit, expandedRoutes: Set<String>,
    onRename: ((SavedEnvironment) -> Unit)? = null, hostResources: HostResourcesSnapshot? = null,
    pinnedIds: Set<String> = emptySet(), onTogglePin: ((SavedEnvironment) -> Unit)? = null,
) {
    val c = Tf.colors
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) TfIconButton(TfIcons.Back, tr("Back", "返回"), onBack, Modifier.size(48.dp), tint = c.text)
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp)) {
            item {
                TrefoilMark(Modifier.size(44.dp).offset(x = (-6).dp), color = Tf.colors.accent)
                Spacer(Modifier.height(12.dp))
                Text(tr("Machines", "设备"), style = TrefoilType.display, color = c.text)
                if (state.environment == null) {
                    Spacer(Modifier.height(8.dp))
                    Text(tr("Follow your T3 Code conversations and keep remote work moving from anywhere.", "随时跟进你的 T3 Code 对话，让远程工作持续推进。"), style = TrefoilType.preview, color = c.muted)
                }
            }
            if (saved.isNotEmpty()) {
                item { Text(tr("SAVED", "已保存"), style = TrefoilType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 10.dp)) }
                items(saved, key = { it.id }) { environment ->
                    val current = state.environment?.id == environment.id
                    MachineCard(environment, current, state, machineStatus(environment, state, probes), onConnect = { onConnect(environment) },
                        onForget = { onForget(environment) }, onDisconnect = onDisconnect, modifier = Modifier.padding(bottom = 10.dp),
                        onAllowLocalHttp = { onAllowLocalHttp(environment, it) }, routesExpanded = environment.id in expandedRoutes,
                        onRename = onRename?.let { { it(environment) } },
                        hostResources = if (current) hostResources else null,
                        pinned = environment.id in pinnedIds,
                        onTogglePin = onTogglePin?.let { { it(environment) } })
                }
            }
            item {
                Text(tr("ADD", "添加"), style = TrefoilType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = if (saved.isEmpty()) 28.dp else 18.dp, bottom = 10.dp))
                AddTiles(state, onPair, onSsh)
            }
        }
    }
}

/**
 * Machines on a medium container (600 to 839dp): saved machines as two columns of cards, read and tabbed row by row.
 * A lone machine is one card at most [MachinesLayoutSpec.SingleCardMax] wide.
 */
@Composable
private fun MachinesWideColumn(
    state: ClientState, saved: List<SavedEnvironment>, probes: Map<String, MachineProbe>,
    onConnect: (SavedEnvironment) -> Unit, onForget: (SavedEnvironment) -> Unit, onPair: () -> Unit, onSsh: () -> Unit, onDisconnect: () -> Unit,
    onBack: (() -> Unit)?, onAllowLocalHttp: (SavedEnvironment, Boolean) -> Unit, expandedRoutes: Set<String>,
    onRename: ((SavedEnvironment) -> Unit)? = null, hostResources: HostResourcesSnapshot? = null,
    pinnedIds: Set<String> = emptySet(), onTogglePin: ((SavedEnvironment) -> Unit)? = null,
) {
    val c = Tf.colors
    val brandTop = if (state.environment == null && onBack == null) 24.dp else 0.dp
    // Paired rows in a LazyColumn rather than a grid: a grid hands every cell its own height, so a card with a route badge or a status line
    // sat 8 to 16dp lower than its neighbour. Each row is as tall as its taller card and both cards fill it, footers on one line.
    LazyColumn(
        Modifier.fillMaxHeight().maxContentWidth(MachinesLayoutSpec.ColumnMax.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = brandTop, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.environment != null) item { MachinesPaneHeader(onBack) }
        else {
            if (onBack != null) item { MachinesBackRow(onBack) }
            item { MachinesBrandHeader(tr("Follow your T3 Code conversations and keep remote work moving from anywhere.", "随时跟进你的 T3 Code 对话，让远程工作持续推进。")) }
        }
        if (saved.isNotEmpty()) {
            item { Text(tr("SAVED", "已保存"), style = TrefoilType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
            @Composable fun Card(environment: SavedEnvironment, modifier: Modifier, fillHeight: Boolean) {
                val current = state.environment?.id == environment.id
                MachineCard(
                    environment, current, state, machineStatus(environment, state, probes), onConnect = { onConnect(environment) },
                    onForget = { onForget(environment) }, onDisconnect = onDisconnect, modifier = modifier.testTag("machine-card-${environment.id}"),
                    onAllowLocalHttp = { onAllowLocalHttp(environment, it) }, routesExpanded = environment.id in expandedRoutes, roomy = true, fillHeight = fillHeight,
                    onRename = onRename?.let { { it(environment) } },
                    hostResources = if (current) hostResources else null,
                    pinned = environment.id in pinnedIds,
                    onTogglePin = onTogglePin?.let { { it(environment) } },
                )
            }
            if (saved.size == 1) {
                items(saved, key = { it.id }) { environment -> Card(environment, Modifier.wrapContentWidth(Alignment.Start).widthIn(max = MachinesLayoutSpec.SingleCardMax.dp), fillHeight = false) }
            } else {
                items(saved.chunked(2), key = { row -> row.first().id }) { row ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { environment -> Card(environment, Modifier.weight(1f).fillMaxHeight(), fillHeight = true) }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        item { Text(tr("ADD", "添加"), style = TrefoilType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 6.dp)) }
        item { AddTiles(state, onPair, onSsh, roomy = true) }
    }
}

/** Pane title of a connected Machines list: one 64dp row, sharing it with the back arrow when there is one (the shell or rail already carries the brand mark). */
@Composable
private fun MachinesPaneHeader(onBack: (() -> Unit)?, modifier: Modifier = Modifier) {
    val c = Tf.colors
    Row(modifier.fillMaxWidth().height(64.dp).testTag("machines-pane-header"), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) Box(Modifier.offset(x = (-12).dp)) { TfIconButton(TfIcons.Back, tr("Back", "返回"), onBack, Modifier.size(48.dp), tint = c.text) }
        Text(tr("Machines", "设备"), Modifier.then(if (onBack != null) Modifier.offset(x = (-12).dp) else Modifier).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall, color = c.text, maxLines = 1)
    }
}

/** The back row above the brand header of a Machines list that is not connected yet. */
@Composable
private fun MachinesBackRow(onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.offset(x = (-12).dp)) { TfIconButton(TfIcons.Back, tr("Back", "返回"), onBack, Modifier.size(48.dp), tint = Tf.colors.text) }
    }
}

/** Brand mark, large title and a line of context: the header of a Machines list with no connection. */
@Composable
private fun MachinesBrandHeader(subtitle: String) {
    val c = Tf.colors
    Column(Modifier.fillMaxWidth().testTag("machines-brand-header")) {
        TrefoilMark(Modifier.size(44.dp).offset(x = (-6).dp), color = c.accent)
        Spacer(Modifier.height(12.dp))
        Text(tr("Machines", "设备"), Modifier.semantics { heading() }, style = TrefoilType.display, color = c.text)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, style = TrefoilType.preview, color = c.muted)
    }
}

/** The two ways to add a machine, side by side at the width of their parent. [roomy] (from 600dp) gives the secondary tile its card fill. */
@Composable
private fun AddTiles(state: ClientState, onPair: () -> Unit, onSsh: () -> Unit, modifier: Modifier = Modifier, roomy: Boolean = false, minHeight: Dp = 88.dp) {
    val c = Tf.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (roomy) 12.dp else 10.dp)) {
        AddTile(tr("Link", "链接"), tr("Pair with link", "通过链接配对"), TfIcons.Link, primary = true, enabled = !state.busy, onClick = onPair, modifier = Modifier.weight(1f), minHeight = minHeight)
        AddTile("SSH", tr("Connect over SSH", "通过 SSH 连接"), TfIcons.Terminal, primary = false, enabled = !state.busy, onClick = onSsh, modifier = Modifier.weight(1f),
            minHeight = minHeight, fill = if (roomy) c.s1 else Color.Transparent)
    }
}

/** No saved machine on a container of at least 600dp: one centred card instead of a phone column floating in space. */
@Composable
private fun MachinesFirstRun(containerWidth: Float, state: ClientState, onBack: (() -> Unit)?, onPair: () -> Unit, onSsh: () -> Unit) {
    val c = Tf.colors
    val cardShape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxSize()) {
        if (onBack != null) Box(Modifier.align(Alignment.TopStart).padding(4.dp)) { TfIconButton(TfIcons.Back, tr("Back", "返回"), onBack, Modifier.size(48.dp), tint = c.text) }
        Column(
            Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = firstRunCardMaxWidth(containerWidth).dp).fillMaxWidth()
                .clip(cardShape).background(c.s1).border(1.dp, c.line, cardShape).verticalScroll(rememberScrollState()).padding(32.dp),
        ) {
            TrefoilMark(Modifier.size(48.dp).offset(x = (-6).dp), color = c.accent)
            Spacer(Modifier.height(14.dp))
            Text(tr("Machines", "设备"), style = TrefoilType.display, color = c.text)
            Spacer(Modifier.height(8.dp))
            Text(tr("Follow your T3 Code conversations and keep remote work moving from anywhere.", "随时跟进你的 T3 Code 对话，让远程工作持续推进。"), style = TrefoilType.preview, color = c.muted)
            Text(tr("ADD", "添加"), style = TrefoilType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 28.dp, bottom = 10.dp))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AddTile(tr("Pair with link", "通过链接配对"), tr("Pair with link", "通过链接配对"), TfIcons.Link, primary = true, enabled = !state.busy, onClick = onPair,
                    modifier = Modifier.weight(1f).fillMaxHeight(), helper = tr("Paste a pairing link", "粘贴配对链接"), minHeight = 112.dp)
                AddTile(tr("Connect over SSH", "通过 SSH 连接"), tr("Connect over SSH", "通过 SSH 连接"), TfIcons.Terminal, primary = false, enabled = !state.busy, onClick = onSsh,
                    modifier = Modifier.weight(1f).fillMaxHeight(), helper = tr("Use an SSH login", "使用 SSH 登录"), minHeight = 112.dp, fill = c.s2)
            }
            Text(tr("Temu3Code verifies a machine before it connects and never installs anything on it.", "Temu3Code 会在连接前验证设备，且绝不会在设备上安装任何程序。"), style = TrefoilType.meta, color = c.muted, modifier = Modifier.padding(top = 20.dp))
        }
    }
}

/** Saved machines beside an inspector of the selected one. Selecting a machine only shows it; connecting stays an explicit action. */
@Composable
private fun MachinesListDetail(
    state: ClientState, saved: List<SavedEnvironment>, probes: Map<String, MachineProbe>, chosenId: String?, onChoose: (String) -> Unit,
    onConnect: (SavedEnvironment) -> Unit, onForget: (SavedEnvironment) -> Unit, onPair: () -> Unit, onSsh: () -> Unit, onDisconnect: () -> Unit,
    onBack: (() -> Unit)?, onAllowLocalHttp: (SavedEnvironment, Boolean) -> Unit, onOpenUsage: (() -> Unit)?,
    onRename: ((SavedEnvironment) -> Unit)? = null, hostResources: HostResourcesSnapshot? = null,
    pinnedIds: Set<String> = emptySet(), onTogglePin: ((SavedEnvironment) -> Unit)? = null,
) {
    val c = Tf.colors
    val selected = selectedMachine(saved, chosenId, state.environment?.id)
    val pane = rememberTwoPaneState(MachinesLayoutSpec.ListWidth.dp)
    TfTwoPane(
        pane, MachinesLayoutSpec.ListWidth.dp, modifier = Modifier.fillMaxSize(), collapseBelow = null, dividerLabel = tr("Resize machine list", "调整设备列表宽度"),
        start = {
            val brandTop = if (state.environment == null && onBack == null) 24.dp else 0.dp
            LazyColumn(Modifier.fillMaxSize().testTag("machines-list"), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = brandTop, bottom = 24.dp)) {
                // Connected, the rail already carries the brand mark: the list opens with its 64dp pane title (and the back arrow, if any).
                if (state.environment != null) item { MachinesPaneHeader(onBack) }
                else {
                    if (onBack != null) item { MachinesBackRow(onBack) }
                    item { MachinesBrandHeader(tr("Not connected", "未连接")) }
                }
                item { Text(tr("SAVED", "已保存"), style = TrefoilType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 10.dp)) }
                items(saved, key = { it.id }) { environment ->
                    MachineListCard(environment, selected?.id == environment.id, state, machineStatus(environment, state, probes),
                        onSelect = { onChoose(environment.id) }, modifier = Modifier.padding(bottom = 10.dp),
                        pinned = environment.id in pinnedIds)
                }
                item {
                    Text(tr("ADD", "添加"), style = TrefoilType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 10.dp))
                    AddTiles(state, onPair, onSsh, roomy = true, minHeight = MachinesLayoutSpec.ListAddTileMinHeight.dp)
                }
            }
        },
        end = {
            if (selected != null) key(selected.id) {
                MachineInspector(
                    selected, state, machineStatus(selected, state, probes), onConnect = { onConnect(selected) }, onDisconnect = onDisconnect,
                    onForget = { onForget(selected) }, onAllowLocalHttp = { onAllowLocalHttp(selected, it) }, onOpenUsage = onOpenUsage,
                    modifier = Modifier.fillMaxSize(),
                    onRename = onRename?.let { { it(selected) } },
                    hostResources = if (state.environment?.id == selected.id) hostResources else null,
                    pinned = selected.id in pinnedIds,
                    onTogglePin = onTogglePin?.let { { it(selected) } })
            }
        },
    )
}

/** A saved machine in the wide list: tap selects it for the inspector (no menu, no routes; the inspector owns both). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MachineListCard(environment: SavedEnvironment, selected: Boolean, state: ClientState, status: MachineStatus, onSelect: () -> Unit, modifier: Modifier = Modifier, pinned: Boolean = false) {
    val c = Tf.colors
    val shape = RoundedCornerShape(20.dp)
    val current = state.environment?.id == environment.id
    val live = current && state.connection == ConnectionStatus.Connected
    val activeRoute = if (live) state.activeRoute else null
    val working = if (live) machineWorkingCount(state.threads) else 0
    val needsYou = if (live) state.threads.count { !it.archived && threadIndicator(it).kind in setOf("attention", "input") } else 0
    val updatesAvailable = if (current) currentMachineUpdateCount(state) else 0
    val routeDesc = activeRoute?.let { tr("via ${routeKindLabel(it.kind)}", "通过 ${routeKindLabel(it.kind)}") }
    val stateDesc = listOfNotNull(status.label, routeDesc, if (updatesAvailable > 0) tr("updates available", "有可用更新") else null).joinToString(tr(", ", "，"))
    Row(
        modifier.fillMaxWidth().clip(shape).background(c.s1).border(if (selected) 2.dp else 1.dp, if (selected) c.accent else c.line, shape)
            .testTag("machine-list-card-${environment.id}")
            .focusRing().handPointer().clickable(role = Role.Button, onClick = onSelect)
            .semantics { this.selected = selected; stateDescription = stateDesc }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MachineAvatar(environment, status, size = 48.dp, updatesAvailable = updatesAvailable)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(environment.name, Modifier.weight(1f, fill = false), style = TrefoilType.rowTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (pinned) {
                    PinnedMark(pinned = true, modifier = Modifier.testTag("machine-pin-badge-${environment.id}"))
                }
            }
            Text(machineSubtitle(environment), style = TrefoilType.mono, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (!live && status != MachineStatus.Unknown && status != MachineStatus.Offline) {
                Text(if (status.inProgress) "${status.label}…" else status.label, style = TrefoilType.meta,
                    color = if (status.inProgress) c.muted else status.color(c), maxLines = 1, modifier = Modifier.padding(top = 6.dp))
            }
            // Route and counts share one line, wrapping only when the card is too narrow for both.
            if (activeRoute != null || working > 0 || needsYou > 0) FlowRow(
                Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (activeRoute != null) RouteBadge(activeRoute.kind)
                if (working > 0 || needsYou > 0) MachineCounts(working, needsYou)
            }
        }
        if (current) Icon(TfIcons.Check, tr("Current machine", "当前设备"), tint = c.accent)
    }
}

@Composable
private fun MachineCounts(working: Int, needsYou: Int, modifier: Modifier = Modifier) {
    val c = Tf.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (working > 0) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            WorkingSpinner(size = 14.dp); RollingNumberText(working, style = TrefoilType.meta, color = c.blue)
        }
        if (needsYou > 0) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusDot(c.amber); RollingNumberText(needsYou, style = TrefoilType.meta, color = c.amber)
        }
    }
}

/** Device icon with the status dot (or spinner) cut into its bottom-end corner, and optional update dot at top-end. */
@Composable
private fun MachineAvatar(environment: SavedEnvironment, status: MachineStatus, size: Dp, cutoutColor: Color = Tf.colors.s1, updatesAvailable: Int = 0) {
    val c = Tf.colors
    val big = size > 48.dp
    Box(Modifier.size(size)) {
        Box(Modifier.fillMaxSize().background(c.s2, RoundedCornerShape(if (big) 16.dp else 14.dp)), contentAlignment = Alignment.Center) {
            Icon(if (environment.ssh != null) TfIcons.Server else TfIcons.Desktop, null, Modifier.size(if (big) 28.dp else 24.dp), tint = c.text)
        }
        if (updatesAvailable > 0) {
            UpdateDot(cutoutColor, Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp))
        }
        Box(Modifier.align(Alignment.BottomEnd).offset(if (status.inProgress) 4.dp else 2.dp, if (status.inProgress) 4.dp else 2.dp)
            .size(if (status.inProgress) 18.dp else 12.dp).background(cutoutColor, CircleShape), contentAlignment = Alignment.Center) {
            MachineStatusIndicator(status, size = 8.dp)
        }
    }
}

/** The selected machine, with only what this client knows: live counts and limit for the connected one, never placeholders. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MachineInspector(
    environment: SavedEnvironment, state: ClientState, status: MachineStatus, onConnect: () -> Unit, onDisconnect: () -> Unit, onForget: () -> Unit,
    onAllowLocalHttp: (Boolean) -> Unit, onOpenUsage: (() -> Unit)?, modifier: Modifier = Modifier,
    onRename: (() -> Unit)? = null, hostResources: HostResourcesSnapshot? = null,
    pinned: Boolean = false, onTogglePin: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val current = state.environment?.id == environment.id
    val live = current && state.connection == ConnectionStatus.Connected
    val activeRoute = if (live) state.activeRoute else null
    BoxWithConstraints(modifier) {
        // Start-aligned, so the inspector reads as the list's neighbour on any width; a narrow detail pane keeps 24dp.
        val side = if (maxWidth < 600.dp) 24.dp else 32.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(
            Modifier.widthIn(max = MachinesLayoutSpec.InspectorContentMax.dp).fillMaxWidth().padding(horizontal = side, vertical = 28.dp).testTag("machine-inspector"),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MachineAvatar(environment, status, size = 56.dp, cutoutColor = if (c.hasBackdrop) c.s1 else c.bg, updatesAvailable = if (current) currentMachineUpdateCount(state) else 0)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(environment.name, Modifier.weight(1f, fill = false).semantics { heading() }, style = MaterialTheme.typography.headlineSmall, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (pinned) {
                            PinnedMark(pinned = true, modifier = Modifier.size(18.dp).testTag("machine-inspector-pin-badge"))
                        }
                    }
                    Text(machineSubtitle(environment), style = TrefoilType.mono, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    if (status != MachineStatus.Unknown || activeRoute != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (status != MachineStatus.Unknown) Text(if (status.inProgress) "${status.label}…" else status.label, style = TrefoilType.meta,
                            color = if (status.inProgress) c.muted else status.color(c), maxLines = 1)
                        if (activeRoute != null) RouteBadge(activeRoute.kind)
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (current) {
                    Button(onClick = onConnect, enabled = !state.busy, colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) {
                        Icon(TfIcons.Threads, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr("Open threads", "打开对话"))
                    }
                    OutlinedButton(onClick = onDisconnect, border = BorderStroke(1.dp, c.line), colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text)) {
                        Icon(TfIcons.Disconnect, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr("Disconnect", "断开"))
                    }
                } else {
                    Button(onClick = onConnect, enabled = !state.busy, colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) { Text(tr("Connect", "连接")) }
                }
                if (onTogglePin != null) {
                    OutlinedButton(
                        onClick = onTogglePin,
                        enabled = !state.busy,
                        border = BorderStroke(1.dp, c.line),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (pinned) c.accent else c.text),
                        modifier = Modifier.testTag("machine-inspector-pin-button"),
                    ) {
                        Icon(if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (pinned) tr("Unpin", "取消置顶") else tr("Pin to top", "置顶设备"))
                    }
                }
                if (onRename != null) {
                    OutlinedButton(onClick = onRename, enabled = !state.busy, border = BorderStroke(1.dp, c.line), colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text)) {
                        Icon(TfIcons.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr("Rename", "重命名"))
                    }
                }
                OutlinedButton(onClick = onForget, enabled = !state.busy, border = BorderStroke(1.dp, c.line), colors = ButtonDefaults.outlinedButtonColors(contentColor = c.red)) {
                    Icon(TfIcons.Trash, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr("Forget", "移除"))
                }
            }
            if (live) {
                val working = machineWorkingCount(state.threads)
                val needsYou = state.threads.count { !it.archived && threadIndicator(it).kind in setOf("attention", "input") }
                val tightest = rememberLimitArcs(state.providers, emptyList()).minByOrNull { it.remainingPercent }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SummaryTile(tr("Needs you", "待处理"), "$needsYou", if (needsYou > 0) c.amber else c.text, Modifier.weight(1f).fillMaxHeight())
                    SummaryTile(tr("Working", "运行中"), "$working", if (working > 0) c.blue else c.text, Modifier.weight(1f).fillMaxHeight())
                    // The tightest limit reads in its pace colour and is the widest tile: its chevron must not squeeze "NN% left".
                    if (tightest != null) SummaryTile(tr("Tightest limit", "剩余最少额度"), tr("${tightest.remainingPercent}% left", "剩余 ${tightest.remainingPercent}%"), tightest.pace.color(c), Modifier.weight(1.3f).fillMaxHeight(), onClick = onOpenUsage)
                }
                val resourcesLine = hostResources?.let { formatHostResourcesSummary(it, state.hostPressure?.diskFreeBytes) }
                if (resourcesLine != null) HostResourcesStrip(resourcesLine, Modifier.fillMaxWidth())
            }
            val card = RoundedCornerShape(16.dp)
            val newServerUpdate = LocalServerUpdate.current?.takeIf { current && it.appliesTo(environment.id) }
            val newProviderUpdate = LocalProviderUpdate.current?.takeIf { current && live }
            val newAgentRows = newProviderUpdate?.rowsFor(environment.id, state.providers).orEmpty()
            val showNewAgents = newProviderUpdate != null && newAgentRows.isNotEmpty()
            if (newServerUpdate != null) {
                ServerUpdateSection(
                    environment = environment,
                    live = live && state.shellLive,
                    ui = newServerUpdate,
                    modifier = Modifier.fillMaxWidth().testTag("server-update-card"),
                )
            }
            if (showNewAgents && newProviderUpdate != null) {
                AgentUpdatesSection(
                    environmentName = environment.name,
                    rows = newAgentRows,
                    live = state.shellLive,
                    canManage = state.canManageProviders,
                    ui = newProviderUpdate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            RoutesSection(environment, activeRoute, onAllowLocalHttp, Modifier.fillMaxWidth().clip(card).background(c.s1).border(1.dp, c.line, card).padding(horizontal = 20.dp, vertical = 18.dp), enabled = !state.busy)
            if (live && (newServerUpdate == null || !showNewAgents)) {
                val extras = LocalMachineExtras.current
                val envServerUpdate = extras.serverUpdate.takeIf { it.environmentId == null || it.environmentId == environment.id } ?: ServerUpdateUiState()
                val statusBanner = when {
                    !showNewAgents && !extras.providerNotice.isNullOrBlank() -> extras.providerNotice
                    newServerUpdate == null && !envServerUpdate.notice.isNullOrBlank() -> envServerUpdate.notice
                    else -> null
                }
                if (!statusBanner.isNullOrBlank()) {
                    Text(
                        text = statusBanner,
                        style = TrefoilType.meta,
                        color = c.muted,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                if (newServerUpdate == null) {
                    T3ServerUpdateSection(
                        state = state,
                        updateState = envServerUpdate,
                        onCheckUpdate = extras.onCheckServerUpdate,
                        onApplyUpdate = extras.onApplyServerUpdate,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (!showNewAgents) {
                    MachineProvidersSection(
                        state = state,
                        busyKeys = extras.providerActionBusy,
                        onRefreshProviders = extras.onRefreshProviders,
                        onUpdateProvider = extras.onUpdateProvider,
                        onUpdateAllProviders = extras.onUpdateAllProviders,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun T3ServerUpdateSection(
    state: ClientState,
    updateState: ServerUpdateUiState,
    onCheckUpdate: (() -> Unit)?,
    onApplyUpdate: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val card = RoundedCornerShape(16.dp)
    val currentVersion = state.serverVersion
    val available = updateState.availableRelease?.takeIf { it.version.isNotBlank() && it.version != currentVersion }
    val canSelfUpdate = !state.serverSelfUpdateCapability.isNullOrBlank()
    val checking = updateState.checking
    val updating = updateState.updating

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("T3 Code", style = TrefoilType.section, color = c.muted, modifier = Modifier.padding(horizontal = 4.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(card)
                .background(c.s1)
                .border(1.dp, c.line, card),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = currentVersion?.let { tr("Version $it", "版本 $it") } ?: tr("Version unknown", "版本未知"),
                    style = TrefoilType.rowTitle.copy(fontSize = 14.5.sp),
                    color = c.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (available != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = c.accentSoft,
                    ) {
                        Text(
                            text = tr("Latest ${available.version}", "最新 ${available.version}"),
                            style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                            color = c.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
            if (onCheckUpdate != null) {
                HorizontalDivider(color = c.line.copy(alpha = 0.65f))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .handPointer(!checking && !updating)
                        .clickable(enabled = !checking && !updating, role = Role.Button, onClick = onCheckUpdate)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (checking) {
                        WorkingSpinner(size = 18.dp, color = c.accent)
                    } else {
                        Icon(TfIcons.Refresh, null, Modifier.size(18.dp), tint = c.text)
                    }
                    Text(
                        text = if (checking) tr("Checking for updates…", "正在检查更新…") else tr("Check for updates", "检查更新"),
                        style = TrefoilType.rowTitle.copy(fontSize = 14.5.sp),
                        color = if (checking) c.muted else c.text,
                        maxLines = 1,
                    )
                }
            }
            if (available != null) {
                HorizontalDivider(color = c.line.copy(alpha = 0.65f))
                if (canSelfUpdate && onApplyUpdate != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .handPointer(!updating && !checking)
                            .clickable(enabled = !updating && !checking, role = Role.Button, onClick = onApplyUpdate)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (updating) {
                            WorkingSpinner(size = 18.dp, color = c.accent)
                        } else {
                            Icon(TfIcons.Refresh, null, Modifier.size(18.dp), tint = c.accent)
                        }
                        Text(
                            text = if (updating) {
                                tr("Updating to ${available.version}…", "正在更新至 ${available.version}…")
                            } else {
                                tr("Update to ${available.version}", "更新至 ${available.version}")
                            },
                            style = TrefoilType.rowTitle.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
                            color = c.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        text = tr("Run `t3 update` on the host to install ${available.version}.", "请在主机上运行 `t3 update` 安装 ${available.version}。"),
                        style = TrefoilType.meta,
                        color = c.muted,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MachineProvidersSection(
    state: ClientState,
    busyKeys: Set<String>,
    onRefreshProviders: (() -> Unit)?,
    onUpdateProvider: ((driver: String, instanceId: String?, targetVersion: String?) -> Unit)?,
    onUpdateAllProviders: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val card = RoundedCornerShape(16.dp)
    val refreshing = "refresh_all" in busyKeys || "refresh" in busyKeys || "all" in busyKeys
    val updatingAll = "update_all" in busyKeys || "updateAll" in busyKeys
    val updatableCount = remember(state.providers) { state.providers.count { it.enabled && it.updateAvailable } }
    val anyProviderUpdating = remember(state.providers, busyKeys) {
        state.providers.any {
            it.instanceId in busyKeys ||
                it.driver in busyKeys ||
                it.updateStatus.equals("queued", ignoreCase = true) ||
                it.updateStatus.equals("running", ignoreCase = true) ||
                it.updateStatus.equals("updating", ignoreCase = true)
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = tr("Agent providers", "智能体提供方"),
            style = TrefoilType.section,
            color = c.muted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(card)
                .background(c.s1)
                .border(1.dp, c.line, card),
        ) {
            if (onRefreshProviders != null) {
                val canRefreshNow = !refreshing && !anyProviderUpdating
                Row(
                    Modifier
                        .fillMaxWidth()
                        .handPointer(canRefreshNow)
                        .clickable(enabled = canRefreshNow, role = Role.Button, onClick = onRefreshProviders)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (refreshing) {
                        WorkingSpinner(size = 18.dp, color = c.accent)
                    } else {
                        Icon(TfIcons.Refresh, null, Modifier.size(18.dp), tint = if (canRefreshNow) c.text else c.muted)
                    }
                    Text(
                        text = if (refreshing) tr("Refreshing providers…", "正在刷新提供方…") else tr("Refresh providers", "刷新提供方"),
                        style = TrefoilType.rowTitle.copy(fontSize = 14.5.sp),
                        color = if (canRefreshNow) c.text else c.muted,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                    if (updatableCount > 1 && state.canManageProviders && onUpdateAllProviders != null) {
                        Surface(
                            onClick = onUpdateAllProviders,
                            enabled = !updatingAll,
                            shape = RoundedCornerShape(999.dp),
                            color = c.accentSoft,
                            border = BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (updatingAll) WorkingSpinner(size = 12.dp, color = c.accent)
                                RollingNumericText(
                                    text = tr("Update all ($updatableCount)", "全部更新 ($updatableCount)"),
                                    style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = c.accent,
                                )
                            }
                        }
                    }
                }
            }

            if (state.providers.isEmpty()) {
                HorizontalDivider(color = c.line.copy(alpha = 0.65f))
                Text(
                    text = tr("No providers reported yet.", "暂未探测到智能体提供方。"),
                    style = TrefoilType.meta,
                    color = c.muted,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                )
            } else {
                state.providers.forEach { provider ->
                    HorizontalDivider(color = c.line.copy(alpha = 0.65f))
                    val displayName = providerDisplayName(provider)
                    val updating = provider.instanceId in busyKeys ||
                        provider.driver in busyKeys ||
                        provider.updateStatus.equals("queued", ignoreCase = true) ||
                        provider.updateStatus.equals("updating", ignoreCase = true) ||
                        provider.updateStatus.equals("running", ignoreCase = true)
                    val isFailed = provider.updateStatus.equals("failed", ignoreCase = true)
                    val versionPart = provider.version?.takeIf { it.isNotBlank() }
                    val latestPart = provider.latestVersion?.takeIf { it.isNotBlank() && (provider.updateAvailable || provider.manualUpdateRequired) }
                    val statusPart = when {
                        updating -> provider.updateMessage?.takeIf { it.isNotBlank() }
                            ?: if (provider.updateStatus.equals("queued", ignoreCase = true)) tr("Update queued", "等待更新中…") else tr("Updating…", "正在更新…")
                        !provider.enabled -> tr("Disabled", "已停用")
                        provider.installed == false -> tr("Not installed", "未安装")
                        provider.status.equals("ready", ignoreCase = true) -> tr("Ready", "就绪")
                        provider.status.equals("unauthenticated", ignoreCase = true) -> tr("Sign in required", "需要登录")
                        provider.status.equals("error", ignoreCase = true) -> tr("Error", "异常")
                        provider.status.equals("warning", ignoreCase = true) || provider.status.equals("degraded", ignoreCase = true) -> tr("Warning", "警告")
                        provider.status.equals("starting", ignoreCase = true) || provider.status.equals("initializing", ignoreCase = true) -> tr("Starting", "启动中")
                        provider.status.equals("connecting", ignoreCase = true) -> tr("Connecting", "连接中")
                        provider.status.equals("offline", ignoreCase = true) || provider.status.equals("disconnected", ignoreCase = true) -> tr("Offline", "离线")
                        provider.status.equals("unavailable", ignoreCase = true) -> tr("Unavailable", "不可用")
                        provider.status.equals("idle", ignoreCase = true) -> tr("Idle", "空闲")
                        provider.status.equals("pending", ignoreCase = true) -> tr("Pending", "等待中")
                        provider.status.equals("expired", ignoreCase = true) -> tr("Expired", "已过期")
                        provider.status.equals("ok", ignoreCase = true) || provider.status.equals("active", ignoreCase = true) || provider.status.equals("connected", ignoreCase = true) -> tr("Ready", "就绪")
                        else -> provider.status?.takeIf { it.isNotBlank() }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ProviderMark(provider.driver, null, Modifier.size(20.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = displayName,
                                style = TrefoilType.rowTitle.copy(fontSize = 14.5.sp),
                                color = if (provider.enabled) c.text else c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val detailLine = buildList {
                                if (versionPart != null) add(versionPart)
                                if (latestPart != null) add(tr("Latest $latestPart", "最新 $latestPart"))
                                else if (versionPart == null && statusPart != null && !updating) add(statusPart)
                            }.joinToString(" · ")
                            if (detailLine.isNotEmpty()) {
                                Text(
                                    text = detailLine,
                                    style = TrefoilType.meta,
                                    color = if (latestPart != null) c.accent else c.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val subNotice = when {
                                updating -> provider.updateMessage?.takeIf { it.isNotBlank() }
                                    ?: if (provider.updateStatus.equals("queued", ignoreCase = true)) tr("Update queued", "等待其他更新完成…") else tr("Updating…", "正在更新…")
                                isFailed -> provider.updateMessage?.takeIf { it.isNotBlank() } ?: tr("Update failed", "更新失败")
                                provider.manualUpdateRequired -> tr("Update this provider on the host machine.", "请在该环境所在机器上手动更新此提供方。")
                                !provider.compatibilityMessage.isNullOrBlank() -> provider.compatibilityMessage
                                else -> null
                            }
                            if (!subNotice.isNullOrBlank()) {
                                Text(
                                    text = subNotice,
                                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                                    color = when {
                                        isFailed -> c.red
                                        updating -> c.accent
                                        else -> c.muted
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (updating) {
                            WorkingSpinner(size = 16.dp, color = c.accent)
                        } else if (provider.updateAvailable && state.canManageProviders && onUpdateProvider != null) {
                            OutlinedButton(
                                onClick = {
                                    onUpdateProvider(
                                        provider.driver,
                                        provider.instanceId.takeIf { it.isNotBlank() },
                                        provider.recommendedInstallVersion,
                                    )
                                },
                                enabled = !refreshing,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, c.accent.copy(alpha = 0.55f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = c.accent),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 36.dp),
                            ) {
                                Text(
                                    text = if (provider.recommendedInstallVersion != null) tr("Install", "安装") else tr("Update", "更新"),
                                    style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryTile(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val c = Tf.colors
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.clip(shape).background(c.s1).border(1.dp, c.line, shape)
            .then(if (onClick != null) Modifier.focusRing().handPointer().clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            RollingNumericText(
                text = value,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.headlineSmall,
                color = valueColor,
                overflow = TextOverflow.Ellipsis,
                allowTrailingEllipsis = true,
            )
            if (onClick != null) Icon(TfIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.muted)
        }
        Text(label, style = TrefoilType.meta, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun machineSubtitle(environment: SavedEnvironment): String =
    environment.ssh?.let { "${it.username}@${it.host}:${it.port}" }
        ?: runCatching { java.net.URI(environment.baseUrl).let { uri -> uri.host?.let { host -> if (uri.port > 0) "$host:${uri.port}" else host } } }.getOrNull()
        ?: environment.baseUrl

/** Threads with a turn actively running now; unknown/idle/archived/awaiting-user statuses never count. */
internal fun machineWorkingCount(threads: List<ThreadSummary>): Int = threads.count { thread ->
    if (thread.archived || thread.archivedAt != null) return@count false
    if (thread.pendingRequestKind != null && thread.pendingRequestKind != "auth_refresh" || thread.backgroundWorkNeedsUserAction || thread.pendingChildRequestKind != null) return@count false
    if (thread.completionHeldBackgroundWork && thread.status != "failed") return@count false
    (thread.activityRunStatus ?: thread.status) in setOf("preparing", "queued", "starting", "running", "waiting", "working", "streaming")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MachineCard(
    environment: SavedEnvironment, current: Boolean, state: ClientState, status: MachineStatus,
    onConnect: () -> Unit, onForget: () -> Unit, onDisconnect: () -> Unit, modifier: Modifier = Modifier,
    onAllowLocalHttp: (Boolean) -> Unit = {}, routesExpanded: Boolean = false,
    /** From 600dp: 48dp touch targets for the menu and the routes footer, a divider above the footer. */
    roomy: Boolean = false,
    /** The card sits in a row of equal-height cards: free space goes above the footer so the footers line up. */
    fillHeight: Boolean = false,
    onRename: (() -> Unit)? = null,
    hostResources: HostResourcesSnapshot? = null,
    pinned: Boolean = false,
    onTogglePin: (() -> Unit)? = null,
) {
    val c = Tf.colors
    var menu by remember { mutableStateOf(false) }
    var showRoutes by rememberSaveable(environment.id) { mutableStateOf(routesExpanded) }
    var showServerUpdate by rememberSaveable(environment.id) { mutableStateOf(false) }
    val serverUpdate = LocalServerUpdate.current?.takeIf { current && it.appliesTo(environment.id) }
    val providerUpdate = LocalProviderUpdate.current
    val agentRows = if (current && state.connection == ConnectionStatus.Connected) providerUpdate?.rowsFor(environment.id, state.providers).orEmpty() else emptyList()
    val updatesAvailable = if (current) updatesAvailableCount(environment.id, state.connection == ConnectionStatus.Connected, serverUpdate, agentRows) else 0
    val icon = if (environment.ssh != null) TfIcons.Server else TfIcons.Desktop
    val live = current && state.connection == ConnectionStatus.Connected
    val shape = RoundedCornerShape(20.dp)
    val working = if (live) machineWorkingCount(state.threads) else 0
    val needsYou = if (live) state.threads.count { !it.archived && threadIndicator(it).kind in setOf("attention", "input") } else 0
    val activeRoute = if (live) state.activeRoute else null
    val routeCount = routeRows(environment, activeRoute).size
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val routeDesc = activeRoute?.let { tr("via ${routeKindLabel(it.kind)}", "通过 ${routeKindLabel(it.kind)}") }
    val cardStateDesc = listOfNotNull(status.label, routeDesc, if (updatesAvailable > 0) tr("updates available", "有可用更新") else null).joinToString(tr(", ", "，"))
    val routesStateDesc = if (showRoutes) tr("Expanded", "已展开") else tr("Collapsed", "已折叠")
    Column(modifier.fillMaxWidth().clip(shape).background(c.s1).hoverable(hover).background(if (hovered) c.s2.copy(alpha = .55f) else Color.Transparent)
        .onSecondaryPress(enabled = !state.busy) { menu = true }.border(if (current) 2.dp else 1.dp, if (current) c.accent else c.line, shape)) {
    Row(
        Modifier.fillMaxWidth()
            .focusRing().handPointer(!state.busy).combinedClickable(enabled = !state.busy, role = Role.Button, onClick = onConnect, onLongClick = { menu = true })
            .semantics { stateDescription = cardStateDesc }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(48.dp)) {
            Box(Modifier.fillMaxSize().background(c.s2, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = c.text) }
            if (updatesAvailable > 0) {
                UpdateDot(c.s1, Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp))
            }
            Box(Modifier.align(Alignment.BottomEnd).offset(if (status.inProgress) 4.dp else 2.dp, if (status.inProgress) 4.dp else 2.dp)
                .size(if (status.inProgress) 18.dp else 12.dp).background(c.s1, CircleShape), contentAlignment = Alignment.Center) {
                MachineStatusIndicator(status, size = 8.dp)
            }
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(environment.name, Modifier.weight(1f, fill = false), style = TrefoilType.rowTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (pinned) {
                    PinnedMark(pinned = true, modifier = Modifier.testTag("machine-pin-badge-${environment.id}"))
                }
            }
            Text(machineSubtitle(environment), style = TrefoilType.mono, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (activeRoute != null) RouteBadge(activeRoute.kind, Modifier.padding(top = 6.dp))
            if (!live && status != MachineStatus.Unknown && status != MachineStatus.Offline) {
                Text(if (status.inProgress) "${status.label}…" else status.label, style = TrefoilType.meta,
                    color = if (status.inProgress) c.muted else status.color(c), maxLines = 1, modifier = Modifier.padding(top = 6.dp))
            }
            if (working > 0 || needsYou > 0) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (working > 0) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        WorkingSpinner(size = 14.dp); RollingNumberText(working, style = TrefoilType.meta, color = c.blue)
                    }
                    if (needsYou > 0) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(c.amber); RollingNumberText(needsYou, style = TrefoilType.meta, color = c.amber)
                    }
                }
            }
        }
        if (current) Icon(TfIcons.Check, tr("Current machine", "当前设备"), tint = c.accent)
        Box {
            TfIconButton(TfIcons.More, tr("Options for ${environment.name}", "${environment.name} 的选项"), { menu = true }, Modifier.size(if (roomy) 48.dp else 40.dp), iconSize = 20.dp, tint = c.muted)
            DropdownMenu(menu, { menu = false }, containerColor = c.sheet, shape = RoundedCornerShape(16.dp)) {
                MachineMenuItems(
                    current = current,
                    state = state,
                    onDisconnect = onDisconnect,
                    onForget = onForget,
                    close = { menu = false },
                    onRename = onRename,
                    pinned = pinned,
                    onTogglePin = onTogglePin,
                    onServerUpdate = if (serverUpdate != null || agentRows.isNotEmpty()) ({ showServerUpdate = true }) else null,
                    agentsToo = agentRows.isNotEmpty(),
                    updatesAvailable = updatesAvailable,
                )
            }
        }
    }
    val resourcesLine = if (live && hostResources != null) formatHostResourcesSummary(hostResources, state.hostPressure?.diskFreeBytes) else null
    if (resourcesLine != null) {
        HostResourcesStrip(resourcesLine, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
    }
    if (fillHeight) Spacer(Modifier.weight(1f))
    if (roomy) HorizontalDivider(color = c.line)
    Row(Modifier.fillMaxWidth().then(if (roomy) Modifier.heightIn(min = 48.dp) else Modifier).focusRing().handPointer().clickable(role = Role.Button) { showRoutes = !showRoutes }.semantics { stateDescription = routesStateDesc }
        .padding(start = 16.dp, end = 12.dp, top = if (roomy) 0.dp else 2.dp, bottom = if (roomy) 0.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RollingNumericText(
            text = if (routeCount == 1) tr("1 route", "1 条路线") else tr("$routeCount routes", "$routeCount 条路线"),
            modifier = Modifier.weight(1f),
            style = TrefoilType.meta,
            color = c.muted,
            overflow = TextOverflow.Ellipsis,
            allowTrailingEllipsis = true,
        )
        Icon(if (showRoutes) TfIcons.ChevronDown else TfIcons.ChevronRight, if (showRoutes) tr("Hide routes", "隐藏连接路线") else tr("Show routes", "显示连接路线"), Modifier.size(18.dp), tint = c.muted)
    }
    if (showRoutes) RoutesSection(environment, activeRoute, onAllowLocalHttp, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), enabled = !state.busy)
    }
    if (showServerUpdate && (serverUpdate != null || agentRows.isNotEmpty())) {
        ServerUpdateDialog(
            environment = environment,
            live = live && state.shellLive,
            ui = serverUpdate,
            agents = providerUpdate?.takeIf { agentRows.isNotEmpty() },
            agentRows = agentRows,
            canManageAgents = state.canManageProviders,
            onClose = { showServerUpdate = false },
        )
    }
}

/** Items of the machine card overflow menu; split out so previews can render them without a popup window. */
@Composable
internal fun ColumnScope.MachineMenuItems(
    current: Boolean, state: ClientState,
    onDisconnect: () -> Unit, onForget: () -> Unit, close: () -> Unit,
    onRename: (() -> Unit)? = null,
    pinned: Boolean = false,
    onTogglePin: (() -> Unit)? = null,
    onServerUpdate: (() -> Unit)? = null,
    agentsToo: Boolean = false,
    updatesAvailable: Int = 0,
) {
    val c = Tf.colors
    if (current && onServerUpdate != null) {
        if (updatesAvailable > 0) {
            DropdownMenuItem(
                text = { Text(tr("Updates available…", "有可用更新…"), color = c.blue, fontWeight = FontWeight.Medium) },
                leadingIcon = { Icon(TfIcons.Refresh, null, Modifier.size(20.dp), tint = c.blue) },
                onClick = { close(); onServerUpdate() },
            )
        } else {
            ServerUpdateMenuItem(agentsToo) { close(); onServerUpdate() }
        }
    }
    if (current) McpSettingsMenuItem(state, close)
    if (current) DropdownMenuItem(
        text = { Text(tr("Disconnect", "断开")) }, leadingIcon = { Icon(TfIcons.Disconnect, null, Modifier.size(20.dp)) },
        onClick = { close(); onDisconnect() })
    if (onTogglePin != null) DropdownMenuItem(
        text = { Text(if (pinned) tr("Unpin", "取消置顶") else tr("Pin to top", "置顶设备")) },
        enabled = !state.busy,
        leadingIcon = {
            Icon(
                if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                null,
                Modifier.size(20.dp),
                tint = if (pinned) c.accent else LocalContentColor.current,
            )
        },
        onClick = { close(); onTogglePin() })
    if (onRename != null) DropdownMenuItem(
        text = { Text(tr("Rename", "重命名")) }, enabled = !state.busy, leadingIcon = { Icon(TfIcons.Edit, null, Modifier.size(20.dp)) },
        onClick = { close(); onRename() })
    DropdownMenuItem(
        text = { Text(tr("Forget", "移除"), color = c.red) }, enabled = !state.busy, leadingIcon = { Icon(TfIcons.Trash, null, Modifier.size(20.dp), tint = c.red) },
        onClick = { close(); onForget() })
}

/** Formats binary byte quantities using [Locale.ROOT] and promotes values that round up to 1024.0 into the next unit. */
internal fun formatHostResourceBytes(bytes: Long): Pair<String, String> {
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.coerceAtLeast(0L).toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    if (unit == 0) return value.toLong().toString() to units[0]
    val roundedTenths = round(value * 10.0)
    if (roundedTenths >= 10240.0 && unit < units.lastIndex) {
        value = roundedTenths / 10.0 / 1024.0
        unit++
    }
    val number = String.format(Locale.ROOT, "%.1f", value).removeSuffix(".0")
    return number to units[unit]
}

/** Builds a compact bilingual summary line for ambient host CPU/memory (and optional free disk space). */
internal fun formatHostResourcesSummary(resources: HostResourcesSnapshot, diskFreeBytes: Long? = null): String? {
    val parts = ArrayList<String>(3)
    val cpuUtil = resources.cpuUtilization?.takeIf { it.isFinite() && it >= 0.0 }
    val cpuCount = resources.cpuCount?.takeIf { it > 0 }
    when {
        cpuUtil != null && cpuCount != null -> {
            val pct = (cpuUtil * 100.0).roundToInt().coerceIn(0, 100)
            parts += l10n("CPU $pct% ($cpuCount cores)", "CPU $pct% ($cpuCount 核)")
        }
        cpuUtil != null -> {
            val pct = (cpuUtil * 100.0).roundToInt().coerceIn(0, 100)
            parts += "CPU $pct%"
        }
        cpuCount != null -> {
            parts += l10n("$cpuCount cores", "$cpuCount 核")
        }
    }
    val avail = resources.availableMemoryBytes?.takeIf { it >= 0L }
    val total = resources.totalMemoryBytes?.takeIf { it > 0L }
    when {
        avail != null && total != null -> {
            val (availNum, availUnit) = formatHostResourceBytes(avail)
            val (totalNum, totalUnit) = formatHostResourceBytes(total)
            val memText = if (availUnit == totalUnit) "$availNum / $totalNum $totalUnit" else "$availNum $availUnit / $totalNum $totalUnit"
            parts += l10n("Free RAM $memText", "可用内存 $memText")
        }
        avail != null -> {
            val (availNum, availUnit) = formatHostResourceBytes(avail)
            parts += l10n("Free RAM $availNum $availUnit", "可用内存 $availNum $availUnit")
        }
        total != null -> {
            val (totalNum, totalUnit) = formatHostResourceBytes(total)
            parts += l10n("RAM $totalNum $totalUnit", "内存 $totalNum $totalUnit")
        }
    }
    if (diskFreeBytes != null && diskFreeBytes >= 0L) {
        val (diskNum, diskUnit) = formatHostResourceBytes(diskFreeBytes)
        parts += l10n("Disk $diskNum $diskUnit free", "可用磁盘 $diskNum $diskUnit")
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

@Composable
private fun HostResourcesStrip(summary: String, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(c.s2.copy(alpha = 0.7f))
            .border(1.dp, c.line, shape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(TfIcons.Gauge, null, Modifier.size(14.dp), tint = c.muted)
        Text(summary, style = TrefoilType.mono.copy(fontSize = 11.5.sp), color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AddTile(
    label: String, description: String, icon: ImageVector, primary: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    helper: String? = null, minHeight: Dp = 88.dp, fill: Color = Color.Transparent,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(20.dp)
    val fg = (if (primary) c.onAccent else c.text).let { if (enabled) it else it.copy(alpha = .5f) }
    Column(
        modifier.heightIn(min = minHeight).clip(shape).background(if (primary) c.accent else fill)
            .border(1.dp, if (primary) c.accent else c.line, shape)
            .focusRing().handPointer(enabled).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(if (helper == null) 14.dp else 10.dp),
    ) {
        Icon(icon, null, tint = fg)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = fg)
            if (helper != null) Text(helper, style = TrefoilType.meta, color = fg.copy(alpha = fg.alpha * .8f))
        }
    }
}

@Composable
internal fun PairDialog(busy: Boolean, dismiss: () -> Unit, attempt: ConnectionAttempt = ConnectionAttempt(), initialLink: String = "", pair: (String, String, Boolean) -> Unit) {
    val c = Tf.colors
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var url by remember { mutableStateOf(initialLink) }
    var name by rememberSaveable { mutableStateOf("") }
    // The pairing link is a credential: plain remember, never saved state (so a rotation clears it; the display name survives).
    var insecure by remember(url) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val target = remember(url) { runCatching { parsePairingLink(url) }.getOrNull() }
    val uri = target?.let { runCatching { java.net.URI(it.baseUrl) }.getOrNull() }
    val privateHttp = uri?.scheme == "http" && isPrivateLanAddress(uri.host.orEmpty())
    // The clipboard holds a credential: read it only on the tap on "Paste link", never on open.
    val pasteLink = { clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { url = it; error = null }; Unit }
    val shownError = error ?: attempt.message.takeIf { attempt.phase == ConnectionPhase.Failed }
    val reveal = remember { BringIntoViewRequester() }
    LaunchedEffect(shownError) { if (shownError != null) reveal.bringIntoView() }
    // Window-level decision: from 600dp the dialog is a fixed 500dp card with "Paste link" inside the field; below, today's dialog.
    val nameError = tr("Enter a display name.", "请输入显示名称。")
    val linkError = tr("Enter a valid pairing link.", "请输入有效的配对链接。")
    val httpError = tr("Choose whether to allow HTTP on this private network.", "请确认是否允许在此私有网络中使用 HTTP。")
    val wide = usesDialog(windowSizeDp().width.value)
    AlertDialog(onDismissRequest = dismiss, containerColor = c.sheet, shape = RoundedCornerShape(28.dp),
        modifier = if (wide) Modifier.width(AdaptiveSpec.DialogPairWidth.dp) else Modifier,
        properties = if (wide) DialogProperties(usePlatformDefaultWidth = false) else DialogProperties(),
        icon = { Icon(TfIcons.Link, null, tint = c.accent) }, title = { Text(tr("Pair an environment", "配对环境")) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
            Text(tr("Paste a pairing link from your T3 server. A link from any address works, including a T3 Connect tunnel address (https://…t3coderelay.com/pair#token=…). Temu3Code verifies the environment before connecting.", "请粘贴来自你的 T3 服务器的配对链接。任意地址的链接均可使用，包括 T3 Connect 隧道地址（https://…t3coderelay.com/pair#token=…）。Temu3Code 会在连接前验证该环境。"), color = c.muted)
            OutlinedTextField(name, { name = it; error = null }, enabled = !busy, label = { Text(tr("Display name", "显示名称")) }, singleLine = true, shape = TfFieldShape, colors = tfFieldColors(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(url, { url = it; error = null }, enabled = !busy, label = { Text(tr("Pairing link", "配对链接")) }, visualTransformation = PasswordVisualTransformation(),
                textStyle = TrefoilType.mono.copy(fontSize = 14.sp, color = c.text), shape = TfFieldShape, colors = tfFieldColors(), modifier = Modifier.fillMaxWidth(),
                // One masked line in the wide field: a wrapped mask would orphan a few dots on a second line.
                singleLine = wide, maxLines = if (wide) 1 else 3,
                trailingIcon = if (wide) ({ PasteLinkButton(busy, Modifier.padding(end = 4.dp), paste = pasteLink) }) else null)
            if (!wide) PasteLinkButton(busy, Modifier.align(Alignment.End), paste = pasteLink)
            Text(tr("Pairing links contain credentials. Keep them private.", "配对链接包含登录凭据，请妥善保管、切勿外泄。"), style = MaterialTheme.typography.bodySmall, color = c.muted)
            if (privateHttp && wide) Column(Modifier.fillMaxWidth().background(c.s2, RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(insecure, { insecure = it; error = null }, enabled = !busy); Text(tr("Allow unencrypted HTTP on this private network", "允许在此私有网络中使用未加密的 HTTP"), Modifier.weight(1f)) }
                Text(tr("HTTP exposes pairing credentials and conversations to others on the network. Use only a network you trust.", "HTTP 会将配对凭据和对话内容暴露给同一网络中的其他人。请仅在受信任的网络中使用。"), style = MaterialTheme.typography.bodySmall, color = c.amber,
                    // Flush with the checkbox label: 48dp checkbox slot.
                    modifier = Modifier.padding(start = 48.dp, end = 8.dp, bottom = 6.dp))
            } else if (privateHttp) {
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(insecure, { insecure = it; error = null }, enabled = !busy); Text(tr("Allow unencrypted HTTP on this private network", "允许在此私有网络中使用未加密的 HTTP"), Modifier.weight(1f)) }
                Text(tr("HTTP exposes pairing credentials and conversations to others on the network. Use only a network you trust.", "HTTP 会将配对凭据和对话内容暴露给同一网络中的其他人。请仅在受信任的网络中使用。"), style = MaterialTheme.typography.bodySmall, color = c.amber)
            }
            if (busy) Row(verticalAlignment = Alignment.CenterVertically) { Md3MorphingLoadingIndicator(size = 20.dp, color = c.accent); Spacer(Modifier.width(8.dp)); Text(attempt.message.ifBlank { tr("Testing connection…", "正在测试连接…") }) }
            shownError?.let { Text(it, color = c.red, modifier = Modifier.bringIntoViewRequester(reveal)) }
        }
    }, confirmButton = { Button(onClick = {
        error = when { name.isBlank() -> nameError; target == null -> linkError; privateHttp && !insecure -> httpError; else -> null }
        if (error == null) pair(url.trim(), name.trim(), privateHttp && insecure)
    }, enabled = !busy) {
        if (busy) { Md3MorphingLoadingIndicator(size = 16.dp, color = c.onAccent); Spacer(Modifier.width(8.dp)) }
        Text(if (busy) tr("Testing connection…", "正在测试连接…") else tr("Pair", "配对"))
    } },
        dismissButton = { TextButton(onClick = dismiss) { Text(tr("Cancel", "取消"), color = c.muted) } })
}

/** "Paste link": the caller's [paste] reads the clipboard, and only runs on this tap. */
@Composable
private fun PasteLinkButton(busy: Boolean, modifier: Modifier = Modifier, paste: () -> Unit) {
    TextButton(onClick = paste, enabled = !busy, modifier = modifier) { Text(tr("Paste link", "粘贴链接")) }
}
