/* Conversation layout adapted from T3 Code's ThreadFeed (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.session.sharesRowsExcept
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import com.tajchert.trefoil.ui.platform.platformKeyRepeatCount
import com.tajchert.trefoil.ui.platform.platformReadClipboardAttachmentPaths
import com.tajchert.trefoil.ui.platform.rememberPlatformMultiFilePicker
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import com.tajchert.trefoil.ui.shell.RegisterShortcut
import com.tajchert.trefoil.ui.shell.ShortcutId
import com.tajchert.trefoil.ui.shell.alternateFollowUp
import com.tajchert.trefoil.ui.watch.ConversationChromeScaffold
import com.tajchert.trefoil.ui.watch.LocalWatchConversationChrome
import com.tajchert.trefoil.ui.watch.LocalWatchEnv
import com.tajchert.trefoil.ui.watch.LocalWatchRotaryDelta
import com.tajchert.trefoil.ui.watch.LocalWatchScreenMetrics
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import kotlinx.coroutines.channels.Channel
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import com.tajchert.trefoil.core.session.RollbackTarget
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.TfTooltip
import com.tajchert.trefoil.ui.adaptive.handPointer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.platform.testTag
import com.tajchert.trefoil.ui.htmlrender.HtmlRenderCard
import com.tajchert.trefoil.ui.htmlrender.LocalPreviewVisible
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.ComposerDraftKey
import com.tajchert.trefoil.core.session.ComposerDraftStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tajchert.trefoil.ui.adaptive.focusRing

/**
 * Saved-state key of a new-thread composer. It names the draft's identity, not only its project: a launched draft's
 * composer is left holding its accepted submission (the thread opens instead of settling it), and the project's next
 * draft must start with a fresh composer. A relaunch of an uncertain draft reuses the ids, and so its composer.
 */
internal fun draftComposerKey(draft: ThreadDraft) = "draft:${draft.projectId}:${draft.threadId}"

@Stable
internal class ComposerTextHolder(
    initialText: String,
    initialRevision: Int = 0,
    initialAnswersSinceSend: List<String> = emptyList(),
    initialDisplacedAnswers: List<String> = emptyList(),
    initialClearedEarlyPending: Boolean = false,
    initialSyncedDraft: String = initialText,
) {
    var text: String by mutableStateOf(initialText)
    var editRevision: Int = initialRevision
    var syncedDraft: String = initialSyncedDraft
    /** Typed answers appended after a submission in flight; preserved when the sent portion settles. */
    var answersSinceSend: List<String> by mutableStateOf(initialAnswersSinceSend)
    /** Typed answers displaced by selecting an option, waiting for draft load or room in the draft. */
    var displacedAnswers: List<String> by mutableStateOf(initialDisplacedAnswers)
    /** True while sent text was cleared on screen before the correlated send outcome settled. */
    var clearedEarlyPending: Boolean by mutableStateOf(initialClearedEarlyPending)
    /** True when the user edited the composer before the persisted draft store finished hydrating. */
    var editedBeforeHydration: Boolean = false
    /** Latest stored draft snapshot captured before hydration completed, flushed once loaded. */
    var pendingStoredDraft: String? = null
    /** Citations added via CiteSheet before draft hydration completed; merged onto persisted draft once loaded. */
    var pendingCitationsBeforeHydration: List<AssistantCitation> = emptyList()
}

private val ComposerTextHolderSaver: Saver<ComposerTextHolder, Any> = listSaver(
    save = {
        listOf(
            it.text,
            it.editRevision,
            ArrayList(it.answersSinceSend),
            ArrayList(it.displacedAnswers),
            it.clearedEarlyPending,
            it.syncedDraft,
        )
    },
    restore = { restored ->
        @Suppress("UNCHECKED_CAST")
        val text = restored.getOrNull(0) as? String ?: ""
        ComposerTextHolder(
            initialText = text,
            initialRevision = (restored.getOrNull(1) as? Int) ?: 0,
            initialAnswersSinceSend = (restored.getOrNull(2) as? List<String>).orEmpty(),
            initialDisplacedAnswers = (restored.getOrNull(3) as? List<String>).orEmpty(),
            initialClearedEarlyPending = (restored.getOrNull(4) as? Boolean) ?: false,
            initialSyncedDraft = (restored.getOrNull(5) as? String) ?: text,
        )
    },
)

/**
 * The timeline's [UriHandler]: [openIssue] gets each tapped URL first and returns true when it opened an issue; any other URL goes
 * to [delegate] unchanged. Never logs the URL.
 */
internal class IssueAwareUriHandler(private val delegate: UriHandler, private val openIssue: (String) -> Boolean) : UriHandler {
    override fun openUri(uri: String) {
        if (!openIssue(uri)) delegate.openUri(uri)
    }
}

// Only the bottom strip needs an isolated destination for DstIn. Keep the wallpaper
// outside the mask and replay the same display list in two non-overlapping clips.
internal fun Modifier.timelineBottomFade(
    background: Color,
    enabled: () -> Boolean = { true },
): Modifier = drawWithCache {
    if (!enabled()) return@drawWithCache onDrawWithContent { drawContent() }
    val fadePx = 18.dp.toPx().coerceAtMost(size.height * 0.25f)
    if (fadePx <= 1f) return@drawWithCache onDrawWithContent { drawContent() }
    val top = kotlin.math.round(size.height - fadePx)
    val strip = Rect(0f, top, size.width, size.height)
    val mask = background.alpha < 1f
    val brush = Brush.verticalGradient(
        colors = if (mask) listOf(Color.Black, Color.Transparent) else listOf(background.copy(alpha = 0f), background),
        startY = top,
        endY = size.height,
    )
    if (!mask) return@drawWithCache onDrawWithContent {
        drawContent()
        drawRect(brush, topLeft = strip.topLeft, size = strip.size)
    }
    val content = obtainGraphicsLayer()
    val paint = Paint()
    onDrawWithContent {
        content.record { this@onDrawWithContent.drawContent() }
        clipRect(bottom = top) { drawLayer(content) }
        clipRect(top = top) {
            val canvas = drawContext.canvas
            canvas.saveLayer(strip, paint)
            try {
                drawLayer(content)
                drawRect(brush, topLeft = strip.topLeft, size = strip.size, blendMode = BlendMode.DstIn)
            } finally {
                canvas.restore()
            }
        }
    }
}

/**
 * A pinned list can ride up with the IME without measuring every visible message on every
 * inset change. Keep its last full viewport clipped to the available space during the rise.
 * Measure normally at the target, when reading history, and for short top-aligned threads.
 */
internal fun alignLazyListToShrinkBottom(list: LazyListState, shrinkPx: Int) {
    if (shrinkPx <= 0) return
    Snapshot.withoutReadObservation {
        val visible = list.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return@withoutReadObservation
        val anchor = visible.lastOrNull { it.offset <= shrinkPx } ?: visible.first()
        val scrollOffset = (shrinkPx - anchor.offset).coerceAtLeast(0)
        list.requestScrollToItem(anchor.index, scrollOffset)
    }
}

internal fun Modifier.followOpeningKeyboard(
    opening: () -> Boolean,
    pinned: () -> Boolean,
    onSettleShrink: ((shrinkPx: Int) -> Unit)? = null,
): Modifier {
    var measuredHeight = 0
    var measuredWidth = 0
    var wasReusing = false
    return clipToBounds().layout { measurable, constraints ->
        val height = constraints.maxHeight
        val reuse = constraints.hasFixedHeight && constraints.maxWidth == measuredWidth &&
            height < measuredHeight && opening() && pinned()
        if (!reuse) {
            if (wasReusing && constraints.hasFixedHeight && constraints.maxWidth == measuredWidth &&
                height < measuredHeight
            ) {
                onSettleShrink?.invoke(measuredHeight - height)
            }
            measuredHeight = height
            measuredWidth = constraints.maxWidth
        }
        wasReusing = reuse
        val child = measurable.measure(
            if (reuse) constraints.copy(minHeight = measuredHeight, maxHeight = measuredHeight) else constraints,
        )
        val visibleHeight = if (reuse) height else child.height
        layout(child.width, visibleHeight) {
            child.placeRelative(0, visibleHeight - child.height)
        }
    }
}

// Keep the changing outer constraints on a separate layout node. A modifier on the
// LazyColumn itself would still invoke its measure policy on every inset change.
@Composable
private fun TimelineViewport(
    viewport: Modifier,
    modifier: Modifier,
    state: LazyListState,
    contentPadding: PaddingValues,
    content: LazyListScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().then(viewport), propagateMinConstraints = true) {
        LazyColumn(modifier, state = state, contentPadding = contentPadding, content = content)
    }
}

private const val DESKTOP_WARM_TIMELINE_SLOTS = 10

// Keep the item provider and settled rows stable while a desktop assistant is typing.
// Only the last item reads liveTail. Keys, order, spacing and metadata still come from
// the latest complete snapshot, including corrections to earlier messages.
@Stable
private class TimelineRows(
    val structure: List<ConversationEntry>,
    private val liveTail: State<ConversationEntry.Message>? = null,
) {
    fun item(index: Int): ConversationEntry =
        if (liveTail != null && index == structure.lastIndex) liveTail.value else structure[index]
}

@Composable
private fun rememberTimelineRows(rows: List<ConversationEntry>, slotKey: String?): TimelineRows {
    val tail = rows.lastOrNull() as? ConversationEntry.Message
    if (slotKey == null || tail == null || !tail.message.streaming || tail.message.role != "assistant") {
        return remember(rows) { TimelineRows(rows) }
    }
    // Parked conversations can have the same message IDs. Never share an update
    // channel between them, even when their visible prefixes are identical.
    val current = remember(slotKey, tail.key) { mutableStateOf(tail) }
    current.value = tail
    return remember(current, rows.subList(0, rows.lastIndex)) { TimelineRows(rows, current) }
}

@Stable
private data class WarmTimelineRenderState(
    val threadId: String?,
    val entriesEmpty: Boolean,
    val shownBefore: TimelineRows,
    val shownAfter: TimelineRows,
    val beforeSpacings: List<Dp>,
    val afterSpacings: List<Dp>,
    val uniqueKeys: TimelineUniqueKeys,
    val metadataIds: Set<String>,
    val userDeliveryStatuses: Map<String, UserMessageDeliveryStatus>,
    val assistantTurnArtifacts: Map<String, List<RemoteFileReference>>,
    val liveTurn: LiveTurnLayout,
    val hasEarlier: Boolean,
    val historyRow: HistoryRowState?,
    val historyMessage: String?,
    val trailingLiveGroupKey: String?,
    val hasVisibleBefore: Boolean,
    val hasVisibleAfter: Boolean,
    val hasVisibleEntries: Boolean,
    val showStreamingIndicator: Boolean,
    val connectedWhenNeeded: Boolean,
    val offlineEmptyWhenEmpty: Boolean,
    val syncingEmptyWhenEmpty: Boolean,
    val syncingLabelWhenEmpty: String,
    val threadError: String?,
    val optimisticMessage: ConversationMessage?,
    val optimisticMessageId: String?,
    val optimisticStartsTurn: Boolean,
    val optimisticDeliveryStatus: UserMessageDeliveryStatus,
    val providerStartingUi: ProviderStartingUi?,
    val unifiedLiveStatus: LiveStatusSnapshot?,
    val lastThinkingStatusValue: LiveStatusSnapshot?,
    val showThinkingItem: Boolean,
    val workingHeaderEntranceKey: String,
    val thinkingEntranceKey: String,
    val headerAt: Int?,
    val headerKeyBase: String?,
    val turnStartedAt: Long?,
    val list: LazyListState,
    val followingState: MutableState<Boolean>,
    val sidePadding: Dp,
    val listTopPad: Dp,
    val listBottomPad: Dp,
    val isWatchMode: Boolean,
    val readOnly: Boolean,
    val reducedMotion: Boolean,
    val threadShareTitle: String?,
    val draft: ThreadDraft?,
    val project: Project?,
    val activeRunId: String?,
    val runs: List<ConversationRun>,
    val requests: List<RuntimeRequest>,
    val models: List<ModelOption>,
    val effectiveAgents: List<Subagent>,
    val backgroundWork: BackgroundWorkUi?,
    val backgroundWorkLive: Boolean,
    val compactionNeedsSyntheticDivider: Boolean,
    val lastMessageId: String?,
    val activeRunStartOrdinal: Int?,
    val turnEnded: Boolean,
    val streaming: Boolean,
    val providerSubagent: Boolean,
    val entranceSnapshot: OptimisticHandoffResult,
    val forkReplyMessageId: String?,
    val forkReplyEnabled: Boolean,
    val forkReplyInFlight: Boolean,
    val canCite: Boolean,
    val canForkFromRun: Boolean,
    val forkBusyRunId: String?,
    val canRewind: Boolean,
    val rewindableIds: Set<String>?,
    val sideChats: List<ThreadSummary>,
    val hasOpenThread: Boolean,
    val fileLinksUseLocal: Boolean,
    val fileLinksHasParent: Boolean,
    val fileLinksWorkspaceCwd: String?,
    val fileLinksHasViewer: Boolean,
    val fileLinksCheckpoints: List<ThreadCheckpoint>,
    val artifactEdits: ArtifactEdits,
    val fileLinksHostPreviewEnabled: Boolean,
    val commandOutputs: CommandOutputConversation?,
    val handoffMachineNames: Map<String, String>,
    val canInteractRequestsWhenPresent: Boolean,
    val canLoadActivityWhenPresent: Boolean,
    val canSendWhenRequestsPresent: Boolean,
    val answersPendingWhenRequestsPresent: Set<String>,
    val answerRequestWhenRequestsPresent: RuntimeRequest?,
)

private val EmptyThreadReferenceLinks = ThreadReferenceLinks()

@Stable
private class WarmTimelineCallbacks {
    var onLoadEarlier: () -> Unit = {}
    var onRetryHistory: () -> Unit = {}
    var onRetryThread: (() -> Unit)? = null
    var onOpenThread: ((String) -> Unit)? = null
    var onOpenAgents: (() -> Unit)? = null
    var onRespond: (String, String, Map<String, List<String>>) -> Unit = { _, _, _ -> }
    var onLoadActivity: (String) -> Unit = {}
    var onCiteMessage: ((ConversationMessage) -> Unit)? = null
    var canGoToCitation: (AssistantCitation) -> Boolean = { false }
    var onGoToCitation: (AssistantCitation) -> Unit = {}
    var onForkFromRun: ((String) -> Unit)? = null
    var onForkReply: (() -> Unit)? = null
    var onRequestRewind: ((ConversationMessage) -> Unit)? = null
    var parentFileLinks: FileLinks? = null
    var onOpenFileDiff: ((TurnFile) -> Unit)? = null
    var onOpenWorkspaceFile: ((String) -> Unit)? = null
    var hostFileLinks: FileLinks? = null
    var answerController: PendingAnswerController? = null
    var answerHandler: (String, Map<String, List<String>>, Map<String, String>) -> Unit = { _, _, _ -> }
    var textHolder: ComposerTextHolder? = null
    var onKeepDisplacedAnswers: () -> Unit = {}
    var entranceTracker: TimelineEntranceTracker? = null
    var handoff: HandoffUi = HandoffUi()
    var keyboardDismissConnection: NestedScrollConnection? = null
    var autoHideConnection: ComposerAutoHideConnection? = null
    var imeOpening: (() -> Boolean)? = null
}

@Stable
private class WarmTimelineSlot(
    val key: String,
    var lastUsedSeq: Long,
    initialRender: WarmTimelineRenderState,
) {
    val renderState: MutableState<WarmTimelineRenderState> = mutableStateOf(initialRender)
    val thinkingVisibleState: androidx.compose.animation.core.MutableTransitionState<Boolean> =
        androidx.compose.animation.core.MutableTransitionState(initialRender.unifiedLiveStatus != null)
    val lastThinkingStatus: MutableState<LiveStatusSnapshot?> = mutableStateOf(initialRender.unifiedLiveStatus)
    val entranceArmedRef: BooleanArray = booleanArrayOf(true)
    val entranceArmedProvider: () -> Boolean = { entranceArmedRef[0] }
}

private data class WarmSlotParkingElement(
    val active: Boolean,
) : ModifierNodeElement<WarmSlotParkingNode>() {
    override fun create(): WarmSlotParkingNode = WarmSlotParkingNode(active = active)

    override fun update(node: WarmSlotParkingNode) {
        node.update(active)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "warmSlotParking"
        properties["active"] = active
    }
}

private class WarmSlotParkingNode(
    var active: Boolean,
) : Modifier.Node(),
    DrawModifierNode,
    PointerInputModifierNode,
    SemanticsModifierNode,
    FocusPropertiesModifierNode {

    fun update(active: Boolean) {
        if (this.active != active) {
            this.active = active
            invalidateDraw()
            invalidateSemantics()
        }
    }

    override fun ContentDrawScope.draw() {
        if (active) drawContent()
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (!active && pass == PointerEventPass.Initial) {
            pointerEvent.changes.forEach { it.consume() }
        }
    }

    override fun onCancelPointerInput() = Unit

    override val shouldClearDescendantSemantics: Boolean
        get() = !active

    override fun SemanticsPropertyReceiver.applySemantics() = Unit

    override fun applyFocusProperties(focusProperties: FocusProperties) {
        focusProperties.canFocus = active
    }
}

@Composable
private fun WarmTimelineSlotHost(
    slot: WarmTimelineSlot,
    active: Boolean,
    callbacks: WarmTimelineCallbacks,
) {
    val render = slot.renderState.value
    val list = render.list
    val latestCallbacks by rememberUpdatedState(callbacks)
    val latestFollowing by rememberUpdatedState(render.followingState)
    val proxyUserScrollConnection = remember(list) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val follow = latestFollowing
                if (source == NestedScrollSource.UserInput && available.y > 0f && follow.value) {
                    follow.value = false
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val follow = latestFollowing
                if (source == NestedScrollSource.UserInput && (consumed.y + available.y) < 0f && !list.canScrollForward) {
                    follow.value = true
                }
                return Offset.Zero
            }
        }
    }
    val proxyForwardConnection = remember(list) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dismiss = latestCallbacks.keyboardDismissConnection?.onPreScroll(available, source) ?: Offset.Zero
                val remaining = available - dismiss
                val autoHide = latestCallbacks.autoHideConnection?.onPreScroll(remaining, source) ?: Offset.Zero
                return dismiss + autoHide
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val dismiss = latestCallbacks.keyboardDismissConnection?.onPostScroll(consumed, available, source) ?: Offset.Zero
                val autoHide = latestCallbacks.autoHideConnection?.onPostScroll(consumed + dismiss, available - dismiss, source) ?: Offset.Zero
                return dismiss + autoHide
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val dismiss = latestCallbacks.keyboardDismissConnection?.onPreFling(available) ?: Velocity.Zero
                val autoHide = latestCallbacks.autoHideConnection?.onPreFling(available - dismiss) ?: Velocity.Zero
                return dismiss + autoHide
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val dismiss = latestCallbacks.keyboardDismissConnection?.onPostFling(consumed, available) ?: Velocity.Zero
                val autoHide = latestCallbacks.autoHideConnection?.onPostFling(consumed + dismiss, available - dismiss) ?: Velocity.Zero
                return dismiss + autoHide
            }
        }
    }
    val slotListModifier = remember(list) {
        Modifier.fillMaxSize()
            .nestedScroll(proxyUserScrollConnection)
            .nestedScroll(proxyForwardConnection)
    }
    val slotKeyboardViewport = remember(list, callbacks.imeOpening) {
        val opening = callbacks.imeOpening
        if (opening == null) Modifier else Modifier.followOpeningKeyboard(
            opening = opening,
            pinned = {
                latestFollowing.value && !list.isScrollInProgress &&
                    Snapshot.withoutReadObservation { list.canScrollBackward && !list.canScrollForward }
            },
            onSettleShrink = { shrinkPx -> alignLazyListToShrinkBottom(list, shrinkPx) },
        )
    }
    val hostModifier = Modifier
        .fillMaxSize()
        .zIndex(if (active) 1f else 0f)
        .then(WarmSlotParkingElement(active))
    Box(hostModifier) {
        CompositionLocalProvider(LocalPreviewVisible provides active) {
            ConversationTimelineViewportContent(
                render = render,
                callbacks = callbacks,
                viewportModifier = slotKeyboardViewport,
                listModifier = slotListModifier,
                thinkingVisibleState = slot.thinkingVisibleState,
                lastThinkingStatus = slot.lastThinkingStatus,
                entranceArmedProvider = slot.entranceArmedProvider,
            )
        }
    }
}

@Composable
private fun ConversationTimelineViewportContent(
    render: WarmTimelineRenderState,
    callbacks: WarmTimelineCallbacks,
    viewportModifier: Modifier,
    listModifier: Modifier,
    thinkingVisibleState: androidx.compose.animation.core.MutableTransitionState<Boolean>,
    lastThinkingStatus: MutableState<LiveStatusSnapshot?>,
    entranceArmedProvider: () -> Boolean,
) {
    val c = Tf.colors
    LocalRecompositionProbe.current?.invoke("ConversationTimeline")
    // Wrapping a streamed line can toggle the fade twice. Invalidate only the draw
    // cache, without updating the LazyColumn item provider or measuring its rows.
    val list = render.list
    val timelineBottomFadeMod = remember(list, render.isWatchMode, c.screenBg) {
        if (render.isWatchMode) Modifier else Modifier.timelineBottomFade(c.screenBg) { list.canScrollForward }
    }
    val assistantCiting = remember(render.canCite, callbacks) {
        AssistantCiting(
            onCite = if (render.canCite) ({ message -> callbacks.onCiteMessage?.invoke(message) }) else null,
            canGoTo = { citation -> callbacks.canGoToCitation(citation) },
            goTo = { citation -> callbacks.onGoToCitation(citation) },
        )
    }
    val assistantForking = remember(render.canForkFromRun, render.forkBusyRunId, callbacks) {
        AssistantForkingUi(
            busyRunId = render.forkBusyRunId,
            onForkFromRun = if (render.canForkFromRun) ({ runId -> callbacks.onForkFromRun?.invoke(runId) }) else null,
        )
    }
    val forkReply = remember(render.forkReplyMessageId, render.forkReplyEnabled, render.forkReplyInFlight, callbacks) {
        val msgId = render.forkReplyMessageId
        if (msgId == null) null else ForkReply(
            messageId = msgId,
            enabled = render.forkReplyEnabled,
            inFlight = render.forkReplyInFlight,
            onFork = { callbacks.onForkReply?.invoke() },
        )
    }
    val rewindHandler: ((ConversationMessage) -> Unit)? = remember(render.canRewind, callbacks) {
        if (render.canRewind) ({ message -> callbacks.onRequestRewind?.invoke(message) }) else null
    }
    val referenceLinks = remember(render.sideChats, render.readOnly, render.hasOpenThread, callbacks) {
        if (render.sideChats.isEmpty()) {
            EmptyThreadReferenceLinks
        } else {
            val byContextId = render.sideChats.associateBy { toComposerContextId("thread", it.id) }
            ThreadReferenceLinks(
                resolve = { reference -> byContextId[reference.contextId] },
                open = if (!render.readOnly && render.hasOpenThread) ({ id -> callbacks.onOpenThread?.invoke(id) }) else null,
            )
        }
    }
    val conversationFileLinks = remember(
        render.fileLinksUseLocal,
        render.fileLinksHasParent,
        render.fileLinksWorkspaceCwd,
        render.fileLinksHasViewer,
        render.fileLinksCheckpoints,
        render.fileLinksHostPreviewEnabled,
        callbacks,
    ) {
        val base: FileLinks? = when {
            render.fileLinksUseLocal -> {
                val cwd = render.fileLinksWorkspaceCwd
                if (cwd == null) null else FileLinks { href ->
                    val path = workspaceFileLinkPath(href, cwd) ?: return@FileLinks null
                    val hasViewer = render.fileLinksHasViewer
                    val turns = render.fileLinksCheckpoints
                    if (!hasViewer && findLatestTurnChangingFile(turns, path) == null) return@FileLinks null
                    val action: () -> Unit = {
                        val found = findLatestTurnChangingFile(turns, path)
                        if (found != null) {
                            val diffOpener = callbacks.onOpenFileDiff
                            if (diffOpener != null) diffOpener(found) else callbacks.onOpenWorkspaceFile?.invoke(found.path)
                        } else {
                            callbacks.onOpenWorkspaceFile?.invoke(path)
                        }
                    }
                    action
                }
            }
            render.fileLinksHasParent -> FileLinks { href -> callbacks.parentFileLinks?.actionFor?.invoke(href) }
            else -> null
        }
        if (!render.fileLinksHostPreviewEnabled) base
        else FileLinks { href ->
            base?.actionFor?.invoke(href) ?: hostFileLinkPath(href)?.let {
                { callbacks.hostFileLinks?.actionFor?.invoke(href)?.invoke(); Unit }
            }
        }
    }
    CompositionLocalProvider(
        LocalConversationEntranceArmed provides entranceArmedProvider,
        LocalAssistantCiting provides assistantCiting,
        LocalAssistantForking provides assistantForking,
        LocalForkReply provides forkReply,
        LocalFileLinks provides conversationFileLinks,
        LocalArtifactEdits provides render.artifactEdits,
        LocalThreadReferenceLinks provides referenceLinks,
        LocalMessageRewind provides rewindHandler,
        LocalRewindableMessageIds provides render.rewindableIds,
        LocalActiveThreadId provides render.threadId,
        LocalCommandOutputConversation provides render.commandOutputs,
    ) {
    TimelineViewport(
        viewport = viewportModifier,
        modifier = listModifier.then(timelineBottomFadeMod).testTag("conversation-timeline"),
        state = render.list,
        contentPadding = PaddingValues(start = render.sidePadding, end = render.sidePadding, top = render.listTopPad),
    ) {
        if (render.isWatchMode && render.threadError != null && !render.entriesEmpty) item(key = "thread-error-banner", contentType = "thread-error-banner") {
            ThreadRetryBanner(render.threadError, "thread-error", { callbacks.onRetryThread?.invoke() })
        }
        if (render.threadError != null && render.entriesEmpty) item(key = "thread-error-empty", contentType = "thread-error-empty") {
            Column(Modifier.fillMaxWidth().padding(vertical = 56.dp).testTag("thread-error"), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("Couldn't load this conversation", "无法加载此对话"), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(render.threadError, Modifier.padding(top = 6.dp, bottom = 14.dp), style = TrefoilType.preview, color = c.muted, textAlign = TextAlign.Center)
                OutlinedButton(onClick = { callbacks.onRetryThread?.invoke() }) { Text(tr("Retry", "重试")) }
            }
        }
        if (render.isWatchMode && render.threadError == null && render.syncingEmptyWhenEmpty && render.entriesEmpty) item(key = "loading-bar", contentType = "loading-bar") {
            LinearProgressIndicator(
                Modifier.fillMaxWidth().padding(bottom = 8.dp).height(3.dp),
                color = c.accent,
                trackColor = c.s2,
            )
        }
        if (render.threadError == null && render.syncingEmptyWhenEmpty && render.entriesEmpty && render.activeRunId == null && render.providerStartingUi == null && render.optimisticMessage == null) item(key = "syncing-empty-state", contentType = "syncing-empty-state") {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 56.dp).testTag("conversation-syncing-empty"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Md3ContainedLoadingIndicator(
                    containerSize = 48.dp,
                    indicatorSize = 28.dp,
                    containerColor = c.accent.copy(alpha = 0.14f),
                    indicatorColor = c.accent,
                )
                Text(
                    render.syncingLabelWhenEmpty,
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                )
                Text(
                    tr("Loading conversation history…", "正在加载对话记录…"),
                    style = TrefoilType.preview,
                    color = c.muted,
                )
            }
        }
        if (render.threadError == null && render.offlineEmptyWhenEmpty && render.entriesEmpty && render.activeRunId == null && render.providerStartingUi == null && render.optimisticMessage == null) item(key = "offline-empty-state", contentType = "offline-empty-state") {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 56.dp).testTag("conversation-offline-empty"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(TfIcons.WifiOff, null, Modifier.size(34.dp), tint = c.muted)
                Text(
                    tr("Waiting to reconnect", "尚未连接，等待同步"),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                )
                Text(
                    tr("Reconnect to sync this conversation.", "重新连接后将自动同步对话内容。"),
                    style = TrefoilType.preview,
                    color = c.muted,
                )
            }
        }
        if (render.threadError == null && !render.syncingEmptyWhenEmpty && !render.offlineEmptyWhenEmpty && render.entriesEmpty && render.activeRunId == null && render.providerStartingUi == null && render.optimisticMessage == null) item(key = "empty-state", contentType = "empty-state") {
            Column(Modifier.fillMaxWidth().padding(vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TrefoilMark(Modifier.size(40.dp))
                Text(
                    if (render.draft != null) {
                        render.project?.title?.let { tr("New thread in $it", "在 $it 中新建对话") }
                            ?: tr("New thread in this project", "在当前项目中新建对话")
                    } else {
                        tr("Nothing here yet", "暂无内容")
                    },
                    Modifier.padding(top = 18.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (render.draft != null) tr("Your first message starts the thread.", "发送首条消息即可开始对话。")
                    else tr("Send a message to get started.", "发送消息以开始对话。"),
                    Modifier.padding(top = 6.dp),
                    style = TrefoilType.preview,
                    color = c.muted,
                )
            }
        }
        if (render.hasEarlier) item(key = LOAD_EARLIER_KEY, contentType = "load-earlier") { Box(Modifier.padding(bottom = 14.dp)) { ProseBlock { LoadEarlierTurnsRow(callbacks.onLoadEarlier) } } }
        else if (render.historyRow != null) item(key = LOAD_HISTORY_KEY, contentType = "load-history") { Box(Modifier.padding(bottom = 14.dp)) { ProseBlock { LoadEarlierHistoryRow(render.historyRow, render.historyMessage, callbacks.onRetryHistory) } } }
        itemsIndexed(render.shownBefore.structure, key = { idx, _ -> render.uniqueKeys.before[idx] }, contentType = { _, it -> timelineContentType(it) }) { index, _ ->
            val entry = render.shownBefore.item(index)
            if (entry is ConversationEntry.Message) {
                val isAssistant = entry.message.role == "assistant"
                val aggregatedFiles = if (isAssistant) render.assistantTurnArtifacts[entry.message.id].orEmpty() else null
                val defer = if (isAssistant) {
                    aggregatedFiles.isNullOrEmpty()
                } else {
                    shouldDeferMessageArtifacts(
                        message = entry.message,
                        activeRunId = render.activeRunId,
                        runs = render.runs,
                        turnEnded = render.turnEnded,
                        activeRunStartOrdinal = render.activeRunStartOrdinal,
                        isTrailingMessage = entry.message.id == render.lastMessageId,
                    )
                }
                val isMoved = entry.message.role == "user" && isThreadMoveMessage(entry.message.id, entry.message.linkedSender)
                val movedMachineName = if (isMoved) {
                    entry.message.linkedSenderEnvironmentId?.let(render.handoffMachineNames::get)
                } else null
                val tracker = callbacks.entranceTracker
                val entryEntranceStyle = tracker?.styleFor(entry.key, render.entranceSnapshot)
                TimelineMessageEntryItem(
                    message = entry.message,
                    stacked = entry.stacked,
                    topSpacing = render.beforeSpacings[index],
                    entranceStyle = entryEntranceStyle,
                    entranceInitialProgress = tracker?.initialProgressFor(entry.key, entryEntranceStyle, render.entranceSnapshot) ?: 0f,
                    onEntranceRevealed = if (entryEntranceStyle != null && tracker != null) ({ tracker.markPlayed(entry.key) }) else null,
                    reducedMotion = render.reducedMotion,
                    showMetadata = entryShowsMetadata(entry, render.metadataIds) || (render.forkReplyMessageId != null && entry.message.id == render.forkReplyMessageId),
                    showStreamingIndicator = render.showStreamingIndicator && entry.message.streaming,
                    deliveryStatus = entryDeliveryStatus(entry, render.userDeliveryStatuses),
                    shareTitle = render.threadShareTitle,
                    deferArtifacts = defer,
                    overrideArtifactFiles = aggregatedFiles,
                    isMovedDivider = isMoved,
                    movedMachineName = movedMachineName,
                    continuesSteer = entry.continuesSteer,
                )
            } else {
                TimelineEntryItem(
                    entry = entry,
                    topSpacing = render.beforeSpacings[index],
                    handoff = callbacks.handoff,
                    readOnly = render.readOnly,
                    canInteractRequests = render.canInteractRequestsWhenPresent,
                    connected = render.connectedWhenNeeded,
                    selectedThreadId = render.threadId,
                    activeRunId = render.activeRunId,
                    providerSubagent = render.providerSubagent,
                    effectiveAgents = render.effectiveAgents,
                    canLoadActivity = render.canLoadActivityWhenPresent,
                    onLoadActivity = callbacks.onLoadActivity,
                    onOpenThread = callbacks.onOpenThread,
                    onOpenAgents = callbacks.onOpenAgents,
                    models = render.models,
                    isTrailingLiveGroup = entry.key == render.trailingLiveGroupKey,
                )
            }
        }
        val optimisticPreHeader = render.optimisticMessage?.takeIf { render.optimisticStartsTurn }
        val optimisticPostTurn = render.optimisticMessage?.takeUnless { render.optimisticStartsTurn }
        val hasAnyAboveTail = render.hasVisibleEntries || render.optimisticMessage != null
        optimisticPreHeader?.let { pendingMsg ->
            item(key = render.uniqueKeys.optimistic ?: pendingMsg.id, contentType = "optimistic-user") {
                val topPad = if (render.hasVisibleBefore) 18.dp else 0.dp
                val tracker = callbacks.entranceTracker
                val pendingEntrance = tracker?.optimisticStyleFor(pendingMsg.id)
                Box(Modifier.padding(top = topPad).testTag("optimistic-user-message")) {
                    SentMessageReveal(
                        style = pendingEntrance,
                        reducedMotion = render.reducedMotion,
                        onRevealed = if (pendingEntrance != null && tracker != null) ({ tracker.markPlayed(pendingMsg.id) }) else null,
                        onProgressChanged = if (pendingEntrance != null && tracker != null) tracker::onOptimisticProgress else null,
                    ) {
                        MessageRow(
                            message = pendingMsg,
                            stacked = false,
                            showMetadata = true,
                            showStreamingIndicator = false,
                            deliveryStatus = render.optimisticDeliveryStatus,
                            shareTitle = render.threadShareTitle,
                            deferArtifacts = false,
                        )
                    }
                }
            }
        }
        if (render.headerAt != null) {
            val headerKey = render.uniqueKeys.header ?: "working-header"
            val headerTop = if (render.hasVisibleBefore || optimisticPreHeader != null) 18.dp else 0.dp
            val headerBottom = if (render.hasVisibleAfter || optimisticPostTurn != null || render.liveTurn.orphanSubagents.isNotEmpty() || render.liveTurn.thinkingLabel != null || render.unifiedLiveStatus != null || render.backgroundWork != null || render.requests.isNotEmpty()) 14.dp else 0.dp
            // Keep WorkingTurnHeader as a calm "Working…" -> "Working for 0s" divider; provider-starting
            // branding lives exclusively in the ThinkingRow directly below, preventing duplicate labels & flips.
            item(key = headerKey, contentType = "working-header") {
                Box(Modifier.padding(top = headerTop, bottom = headerBottom)) {
                    ProseBlock {
                        WorkingTurnHeader(
                            startedAt = render.turnStartedAt,
                            startingLabel = null,
                            lowPower = render.isWatchMode,
                            entranceKey = render.workingHeaderEntranceKey,
                        )
                    }
                }
            }
            itemsIndexed(render.shownAfter.structure, key = { idx, _ -> render.uniqueKeys.after[idx] }, contentType = { _, it -> timelineContentType(it) }) { index, _ ->
                val entry = render.shownAfter.item(index)
                if (entry is ConversationEntry.Message) {
                    val isAssistant = entry.message.role == "assistant"
                    val aggregatedFiles = if (isAssistant) render.assistantTurnArtifacts[entry.message.id].orEmpty() else null
                    val defer = if (isAssistant) {
                        aggregatedFiles.isNullOrEmpty()
                    } else {
                        shouldDeferMessageArtifacts(
                            message = entry.message,
                            activeRunId = render.activeRunId,
                            runs = render.runs,
                            turnEnded = render.turnEnded,
                            activeRunStartOrdinal = render.activeRunStartOrdinal,
                            isTrailingMessage = entry.message.id == render.lastMessageId,
                        )
                    }
                    val isMoved = entry.message.role == "user" && isThreadMoveMessage(entry.message.id, entry.message.linkedSender)
                    val movedMachineName = if (isMoved) {
                        entry.message.linkedSenderEnvironmentId?.let(render.handoffMachineNames::get)
                    } else null
                    val tracker = callbacks.entranceTracker
                    val entryEntranceStyle = tracker?.styleFor(entry.key, render.entranceSnapshot)
                    TimelineMessageEntryItem(
                        message = entry.message,
                        stacked = entry.stacked,
                        topSpacing = render.afterSpacings[index],
                        entranceStyle = entryEntranceStyle,
                        entranceInitialProgress = tracker?.initialProgressFor(entry.key, entryEntranceStyle, render.entranceSnapshot) ?: 0f,
                        onEntranceRevealed = if (entryEntranceStyle != null && tracker != null) ({ tracker.markPlayed(entry.key) }) else null,
                        reducedMotion = render.reducedMotion,
                        showMetadata = entryShowsMetadata(entry, render.metadataIds) || (render.forkReplyMessageId != null && entry.message.id == render.forkReplyMessageId),
                        showStreamingIndicator = render.showStreamingIndicator && entry.message.streaming,
                        deliveryStatus = entryDeliveryStatus(entry, render.userDeliveryStatuses),
                        shareTitle = render.threadShareTitle,
                        deferArtifacts = defer,
                        overrideArtifactFiles = aggregatedFiles,
                        isMovedDivider = isMoved,
                        movedMachineName = movedMachineName,
                        continuesSteer = entry.continuesSteer,
                    )
                } else {
                    TimelineEntryItem(
                        entry = entry,
                        topSpacing = render.afterSpacings[index],
                        handoff = callbacks.handoff,
                        readOnly = render.readOnly,
                        canInteractRequests = render.canInteractRequestsWhenPresent,
                        connected = render.connectedWhenNeeded,
                        selectedThreadId = render.threadId,
                        activeRunId = render.activeRunId,
                        providerSubagent = render.providerSubagent,
                        effectiveAgents = render.effectiveAgents,
                        canLoadActivity = render.canLoadActivityWhenPresent,
                        onLoadActivity = callbacks.onLoadActivity,
                        onOpenThread = callbacks.onOpenThread,
                        onOpenAgents = callbacks.onOpenAgents,
                        models = render.models,
                        isTrailingLiveGroup = entry.key == render.trailingLiveGroupKey,
                    )
                }
            }
        }
        optimisticPostTurn?.let { pendingMsg ->
            item(key = render.uniqueKeys.optimistic ?: pendingMsg.id, contentType = "optimistic-user") {
                val topPad = when {
                    render.hasVisibleAfter -> 18.dp
                    render.headerAt != null -> 4.dp // WorkingTurnHeader bottom (14.dp) + 4.dp = 18.dp
                    render.hasVisibleEntries -> 18.dp
                    else -> 0.dp
                }
                val tracker = callbacks.entranceTracker
                val pendingEntrance = tracker?.optimisticStyleFor(pendingMsg.id)
                Box(Modifier.padding(top = topPad).testTag("optimistic-user-message")) {
                    SentMessageReveal(
                        style = pendingEntrance,
                        reducedMotion = render.reducedMotion,
                        onRevealed = if (pendingEntrance != null && tracker != null) ({ tracker.markPlayed(pendingMsg.id) }) else null,
                        onProgressChanged = if (pendingEntrance != null && tracker != null) tracker::onOptimisticProgress else null,
                    ) {
                        MessageRow(
                            message = pendingMsg,
                            stacked = false,
                            showMetadata = true,
                            showStreamingIndicator = false,
                            deliveryStatus = render.optimisticDeliveryStatus,
                            shareTitle = render.threadShareTitle,
                            deferArtifacts = false,
                        )
                    }
                }
            }
        }
        if (render.liveTurn.orphanSubagents.isNotEmpty()) {
            val orphanTop = when {
                optimisticPostTurn != null || render.hasVisibleAfter -> 16.dp
                render.headerAt != null -> 0.dp // WorkingTurnHeader bottom already provides 14.dp
                hasAnyAboveTail -> 16.dp
                else -> 0.dp
            }
            item(key = "orphan-subagents", contentType = "orphan-subagents") {
                Box(if (orphanTop > 0.dp) Modifier.padding(top = orphanTop) else Modifier) {
                    ProseBlock { SubagentGroupRows(render.liveTurn.orphanSubagents, orphanSubagentGroupKey(render.activeRunId, render.liveTurn.orphanSubagents), callbacks.onOpenThread, callbacks.onOpenAgents, render.models) }
                }
            }
        }
        if (render.compactionNeedsSyntheticDivider) {
            item(key = "synthetic-compacting", contentType = "synthetic-compacting") {
                SyntheticCompactionDivider(
                    hasVisibleEntries = hasAnyAboveTail,
                    hasVisibleAfter = render.hasVisibleAfter || optimisticPostTurn != null,
                    headerVisible = render.headerAt != null,
                )
            }
        }
        if (render.showThinkingItem) {
            val status = render.unifiedLiveStatus ?: lastThinkingStatus.value ?: render.lastThinkingStatusValue
            if (status != null) {
                val thinkingTop = when {
                    render.liveTurn.orphanSubagents.isNotEmpty() -> 12.dp
                    optimisticPostTurn != null || render.hasVisibleAfter -> 16.dp
                    render.headerAt != null -> 0.dp // WorkingTurnHeader bottom already provides 14.dp
                    hasAnyAboveTail -> 16.dp
                    else -> 0.dp
                }
                item(key = "thinking", contentType = "thinking") {
                    AnimatedVisibility(
                        visibleState = thinkingVisibleState,
                        enter = if (render.reducedMotion) EnterTransition.None else fadeIn(tween(140, easing = ComposerEmphasizedDecelerate)) + expandVertically(tween(160, easing = ComposerEmphasizedDecelerate)),
                        exit = if (render.reducedMotion) ExitTransition.None else fadeOut(tween(140, easing = ComposerEmphasizedAccelerate)) + shrinkVertically(tween(160, easing = ComposerEmphasizedAccelerate)),
                    ) {
                        Box(if (thinkingTop > 0.dp) Modifier.padding(top = thinkingTop) else Modifier) {
                            ProseBlock {
                                ThinkingRow(
                                    label = status.label,
                                    icon = status.icon ?: TfIcons.Reasoning,
                                    accent = render.streaming,
                                    providerDriver = status.providerDriver,
                                    lowPower = render.isWatchMode,
                                    entranceKey = render.thinkingEntranceKey,
                                )
                            }
                        }
                    }
                }
            }
        }
        render.backgroundWork?.let { work ->
            val bgTop = when {
                render.unifiedLiveStatus != null || render.liveTurn.orphanSubagents.isNotEmpty() || optimisticPostTurn != null || render.hasVisibleAfter -> 16.dp
                render.headerAt != null -> 2.dp // WorkingTurnHeader bottom (14.dp) + 2.dp = 16.dp
                hasAnyAboveTail -> 18.dp
                else -> 0.dp
            }
            item(key = "background-work", contentType = "background-work") {
                Box(if (bgTop > 0.dp) Modifier.padding(top = bgTop) else Modifier) {
                    ProseBlock { BackgroundWorkRow(work, callbacks.onOpenThread, callbacks.onOpenAgents, live = render.backgroundWorkLive, subagents = render.effectiveAgents) }
                }
            }
        }
        itemsIndexed(render.requests, key = { idx, _ -> render.uniqueKeys.requests[idx] }, contentType = { _, _ -> "request" }) { index, request ->
            val reqTop = when {
                index > 0 || render.backgroundWork != null || render.unifiedLiveStatus != null || render.liveTurn.orphanSubagents.isNotEmpty() || optimisticPostTurn != null || render.hasVisibleAfter -> 18.dp
                render.headerAt != null -> 4.dp // WorkingTurnHeader bottom (14.dp) + 4.dp = 18.dp
                hasAnyAboveTail -> 18.dp
                else -> 0.dp
            }
            val controller = callbacks.answerController
            val holder = callbacks.textHolder
            Box(if (reqTop > 0.dp) Modifier.padding(top = reqTop) else Modifier) {
                ProseBlock {
                    if (render.readOnly) ReadOnlyRequestNotice(request)
                    else if (controller != null && holder != null) ConversationRequestRow(
                        request = request,
                        answerController = controller,
                        canSend = render.canSendWhenRequestsPresent,
                        answersPending = render.answersPendingWhenRequestsPresent,
                        answerRequest = render.answerRequestWhenRequestsPresent,
                        answerHandler = callbacks.answerHandler,
                        respond = callbacks.onRespond,
                        onDisplacedAnswers = { displaced ->
                            holder.displacedAnswers = holder.displacedAnswers + displaced
                            callbacks.onKeepDisplacedAnswers()
                        },
                    )
                }
            }
        }
        // An out-of-range scroll target is clamped to the START of the last item.
        // Make the existing bottom padding that item so the first measure lays out
        // backwards from the end, even when the last reply is taller than the viewport.
        item(key = "timeline-end", contentType = "timeline-end") {
            Spacer(Modifier.height(render.listBottomPad))
        }
    }
    }
}

@Composable
private fun ConversationViewportContainer(
    isWatchMode: Boolean,
    chatWidth: com.tajchert.trefoil.ui.settings.ChatWidthMode,
    reservedTrailingWidth: Dp = 0.dp,
    content: @Composable (ConversationLayout, Float) -> Unit,
) {
    if (isWatchMode) {
        val watchMetrics = LocalWatchScreenMetrics.current
        val widthDp = watchMetrics.widthDp.value
        val layout = remember(widthDp, chatWidth) {
            conversationLayoutFor(widthDp, chatWidth)
        }
        Box(Modifier.fillMaxSize()) {
            content(layout, widthDp)
        }
        return
    }
    val knownWidthDp = LocalKnownConversationWidthDp.current
    if (!knownWidthDp.isNaN() && knownWidthDp > 0f) {
        val effectiveWidth = conversationContentWidthDp(knownWidthDp, reservedTrailingWidth.value)
        val layout = remember(effectiveWidth, chatWidth) {
            conversationLayoutFor(effectiveWidth, chatWidth)
        }
        Box(Modifier.fillMaxSize()) {
            content(layout, effectiveWidth)
        }
    } else {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val effectiveWidth = conversationContentWidthDp(maxWidth.value, reservedTrailingWidth.value)
            val layout = remember(effectiveWidth, chatWidth) {
                conversationLayoutFor(effectiveWidth, chatWidth)
            }
            content(layout, effectiveWidth)
        }
    }
}

@Immutable
internal data class HeaderQuickAction(
    val id: String,
    val icon: ImageVector,
    val label: String,
    val priority: Int = 50,
    val displayOrder: Int = 50,
    val badgeText: String? = null,
    val badgeCount: Int? = null,
    val active: Boolean = false,
    val accentDot: Color? = null,
    val testTag: String? = null,
    val onClick: () -> Unit,
)

@Composable
internal fun Conversation(
    rawState: ClientState, send: (String) -> Unit, interrupt: () -> Unit, respond: (String, String, Map<String, List<String>>) -> Unit,
    onLoadActivity: (String) -> Unit = {}, fileDownloadUi: FileDownloadUi = FileDownloadUi(),
    /** Server-side paging of older messages above the loaded rows; the row stays hidden unless the server has more. */
    history: ThreadHistoryState = ThreadHistoryState(), onLoadEarlierHistory: () -> Unit = {},
    /** Opens the selected thread again after the server could not read it ([ClientState.threadError]). */
    onRetryThread: (() -> Unit)? = null,
    draft: ThreadDraft? = null, onSetRuntimeMode: (RuntimeMode) -> Unit = {}, onSetModel: (ModelOption) -> Unit = {}, onSetModelOption: (String, Any) -> Unit = { _, _ -> },
    onSetModelFavorite: (ModelKey, Boolean) -> Unit = { _, _ -> }, sendFailed: Flow<Unit> = emptyFlow(),
    /** Back affordance for the conversation header; null on wide layouts where the list stays visible. */
    onBack: (() -> Unit)? = null,
    /** Trailing header actions supplied by the shell (thread actions menu, etc.). */
    actions: @Composable RowScope.() -> Unit = {},
    /** Leading header control supplied by the shell (e.g. "show thread list" while the list pane is collapsed); replaces the back arrow. */
    navigationIcon: (@Composable () -> Unit)? = null,
    /** First prompt from the new-thread sheet: put in the composer and submit once, then call [onSeedConsumed]. */
    seedPrompt: String? = null,
    onSeedConsumed: () -> Unit = {},
    /** Opens the parent of a subagent child; null when the parent is not loaded. */
    onOpenParent: (() -> Unit)? = null,
    /** "Subagent of <parent title>" header subtitle for subagent children. */
    subtitle: String? = null,
    onOpenAgents: (() -> Unit)? = null,
    /** Opens a subagent's local child thread from its inline timeline row. */
    onOpenThread: ((String) -> Unit)? = null,
    /** Other threads waiting for the user; shown as a badge on the back arrow. */
    otherNeedsYou: Int = 0,
    /** Local unsent reply text; the composer starts from it and writes every change back. */
    composerDrafts: ComposerDraftUi = ComposerDraftUi(),
    /**
     * Sends an existing-thread message: [mode] null for an idle thread, otherwise the follow-up delivery. The outcome comes
     * back keyed by the submission's id in [sendOutcomes]; the default is a plain [send] confirmed by the timeline alone.
     */
    submitMessage: (ComposerSubmission, FollowUpMode?) -> Unit = { submission, _ -> send(submission.text) },
    /** Outcomes of [submitMessage] calls, by submission id; the composer settles only its own and then calls [onConsumeSendOutcome]. */
    sendOutcomes: Map<String, SendOutcome> = emptyMap(),
    /** Submissions this process still has in flight; a restored submission id the view model does not know is settled as failed. */
    sendsInFlight: Set<String> = emptySet(),
    onConsumeSendOutcome: (String) -> Unit = {},
    /** Threads (see [stopKey]) with a Stop in flight: the view model holds each until the thread has nothing left to stop, or 10 s. */
    stopPendingKeys: Set<String> = emptySet(),
    /** Threads (see [stopKey]) with a queue command in flight: the queue strip's controls wait for it. */
    queueOperationKeys: Set<String> = emptySet(),
    /** Threads (see [stopKey]) with a Resume operation in flight: sends wait and the Resume button is held. */
    resumeOperationKeys: Set<String> = emptySet(),
    /** Continues an interrupted or failed run on the given thread; null hides run-resume from the primary button. */
    onResumeThread: ((ThreadTarget, String) -> Unit)? = null,
    /** Forks the thread from the given completed assistant reply point (used by `/fork` and reply fork button). */
    onForkFromPoint: ((ThreadTarget, ThreadForkPoint) -> Unit)? = null,
    /** Opens the diff for a workspace file changed in a turn from a tapped chat file link. */
    onOpenFileDiff: ((TurnFile) -> Unit)? = null,
    /** Opens a workspace file in the file viewer from a tapped chat file link. */
    onOpenWorkspaceFile: ((String) -> Unit)? = null,
    onCancelQueued: (String) -> Unit = {}, onSteerQueued: (String) -> Unit = {}, onReorderQueued: (String, String?) -> Unit = { _, _ -> }, onResumeQueue: () -> Unit = {},
    /** Dismissed prompt suggestions and how to dismiss one; the composer decides when the hint shows. */
    promptSuggestions: PromptSuggestionUi = PromptSuggestionUi(),
    /**
     * Non-null makes the conversation read-only (the side-panel inspector): the text is the bar that replaces the composer. Nothing in it
     * can write: no composer, no Stop or steer, no quick replies and no approval buttons (a pending request shows as a notice).
     */
    readOnlyNotice: String? = null,
    /** The read-only thread is a subagent: its bar names the model it runs on. */
    readOnlySubagent: Boolean = false,
    /** `/side <question>`: whether a start is in flight, its result, and the calls; see [sideChatQuestion]. */
    sideChat: SideChatUi = SideChatUi(),
    /** A thread reference waiting to be put into this conversation's composer ("Add to chat"); [onThreadReferenceInserted] once it was handled. */
    threadReferenceInsert: ThreadReferenceInsert? = null,
    onThreadReferenceInserted: () -> Unit = {},
    /** Opens the workspace Files browser for the selected thread; null hides the header entry button. */
    onOpenFiles: (() -> Unit)? = null,
    /** A file mention waiting to be put into this conversation's composer (Files browser "Add to draft"); [onConsumeFileMention] once handled. */
    pendingFileMention: com.tajchert.trefoil.ui.files.FileMentionInsert? = null,
    onConsumeFileMention: (() -> Unit)? = null,
    /** Opens a tapped timeline link as an issue when it names a known one and returns true; false leaves it to the platform handler. */
    onOpenIssueLink: ((String) -> Boolean)? = null,
    /** Thread moves: the selected thread's move bar, `handoff_request` cards and their actions; see [HandoffUi]. */
    handoff: HandoffUi = HandoffUi(),
    /** The selected thread's missing-folder card, "Change project" sheet and send hold; see [ThreadWorkspaceUi]. */
    workspace: ThreadWorkspaceUi = ThreadWorkspaceUi(),
    /** Pending local files/images attached in the composer and their upload state. */
    composerAttachments: ComposerAttachmentUi = ComposerAttachmentUi(),
    /** Sends a new-thread first message along with any pending attachments. */
    sendWithAttachments: (String, List<PendingComposerAttachment>, String?) -> Unit = { value, _, _ -> send(value) },
    /** Optional desktop/wide-screen floating right-hand thread overview card rendered below the header with no divider line. */
    trailingSidebar: (@Composable () -> Unit)? = null,
    /**
     * Optional quick actions that expand into the right-hand segmented header pill whenever the header has enough width
     * (e.g. desktop / tablet landscape). Actions that do not fit stay inside [moreMenuItems] without duplication.
     */
    headerQuickActions: List<HeaderQuickAction> = emptyList(),
    /**
     * Unified overflow menu items rendered inside the right-hand Split Pill `⋮` dropdown below the thread info card
     * and built-in tools (find, files, deliverables). Receives [visibleActionIds] so items already shown in the
     * segmented header pill are not duplicated in the overflow menu.
     */
    moreMenuItems: (@Composable ColumnScope.(visibleActionIds: Set<String>, close: () -> Unit) -> Unit)? = null,
    /** The Files browser and header open the same per-thread library. */
    threadLibrary: MutableState<ThreadLibraryPage?>? = null,
    enteringChildTransition: Boolean = false,
) {
    val c = Tf.colors
    val currentEnvId = rawState.environment?.id
    val pendingAnswerUi = LocalPendingAnswerUi.current
    val latestRespond by rememberUpdatedState(respond)
    val answerHandler: (String, Map<String, List<String>>, Map<String, String>) -> Unit = remember(pendingAnswerUi.onAnswer) {
        pendingAnswerUi.onAnswer ?: { id, answers, _ -> latestRespond(id, "accept", answers) }
    }
    val readOnly = readOnlyNotice != null
    // Links in the timeline open as the issue screen when they name a known issue, and in the platform handler otherwise.
    val platformUriHandler = LocalUriHandler.current
    val issueLinkOpener by rememberUpdatedState(onOpenIssueLink)
    val timelineUriHandler = remember(platformUriHandler) { IssueAwareUriHandler(platformUriHandler) { url -> issueLinkOpener?.invoke(url) == true } }
    // A draft hides whatever thread was previously selected; its first message creates the real thread.
    val base = if (draft == null) rawState else rawState.copy(messages = emptyList(), activities = emptyList(), requests = emptyList(), unansweredRequestIds = emptySet(), activeRunId = null, runs = emptyList(), attempts = emptyList())
    // A draft launches a new thread, which needs only the shell; an open thread rides out its refresh gaps. Read-only never writes.
    val steadyWrite = rememberSteadyCanWrite(base)
    // A thread moving, or moved, to another machine takes no messages here (T3 `threadHandoffClosesComposer`).
    val selectedHandoff = if (readOnly || draft != null) null else rawState.selectedHandoff
    val threadError = rawState.threadError.takeIf { draft == null }
    val writable = if (readOnly || threadError != null) false else if (draft != null) base.canLaunchThreads else steadyWrite && !selectedHandoff.closesComposer
    val state = if (writable == base.canWrite) base else base.copy(canWrite = writable)
    if (state.selectedThreadId == null && draft == null) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TrefoilMark(Modifier.size(48.dp))
                Text(tr("Pick a thread", "选择一个对话"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 20.dp))
                Text(tr("Choose a thread from the list, or start a new one.", "从列表中选择一个对话，或新建一个对话。"), style = TrefoilType.preview, color = c.muted, modifier = Modifier.padding(top = 6.dp))
            }
        }
        return
    }
    val watchChrome = LocalWatchConversationChrome.current
    val watchEnv = LocalWatchEnv.current
    val isWatchMode = watchChrome != null
    // A new-thread conversation edits its project's NewThread draft; a thread edits its Reply draft.
    val composerKey = if (draft != null) draftComposerKey(draft) else state.selectedThreadId
    val attachmentKey = if (isWatchMode) "" else currentEnvId?.let { "$it:$composerKey" } ?: composerKey.orEmpty()
    val pendingAttachments = if (isWatchMode) emptyList() else composerAttachments.pendingForKey(attachmentKey)
    val editorKey = if (isWatchMode) null else currentEnvId?.let { environment ->
        if (draft != null) ComposerDraftKey.NewThread(environment, draft.projectId) else state.selectedThreadId?.let { ComposerDraftKey.Reply(environment, it) }
    }
    val slotMemory = LocalConversationSlotMemory.current
    val slotMemoryKey = remember(currentEnvId, composerKey) { "${currentEnvId.orEmpty()}:${composerKey.orEmpty()}" }
    val slotState = remember(slotMemory, slotMemoryKey) {
        slotMemory?.getOrCreate(slotMemoryKey) {
            if (isWatchMode) "" else editorKey?.let { composerDrafts.get(it)?.text }.orEmpty()
        }
    }
    val useWarmTimelinePool = LocalDesktopWindowChrome.current != null &&
        slotMemory != null && slotState != null && !isWatchMode
    val textHolder = slotState?.textHolder ?: rememberSaveable(state.environment?.id, composerKey, saver = ComposerTextHolderSaver) {
        ComposerTextHolder(if (isWatchMode) "" else editorKey?.let { composerDrafts.get(it)?.text }.orEmpty())
    }
    // The store loads asynchronously: a stored draft that arrives later fills an untouched composer, never one the user edited.
    var edited by if (slotState != null) slotState.editedState else rememberSaveable(state.environment?.id, composerKey) { mutableStateOf(false) }
    if (!isWatchMode) {
        ComposerDraftHydrationEffect(editorKey, composerDrafts, textHolder, edited)
    }
    // The last `/side` failure (or a reference that did not fit), shown above the composer until the text is edited again.
    var sideNotice by if (slotState != null) slotState.sideNoticeState else rememberSaveable(state.environment?.id, composerKey) { mutableStateOf<String?>(null) }
    val commandUi = remember(state.environment?.id, composerKey) { ConversationCommandUiState() }
    /** Shows [value]; [stored] is the persisted draft, which keeps sent text while a speculative clear awaits its outcome. */
    fun editTextStoring(value: String, stored: String) {
        textHolder.text = value
        edited = true
        textHolder.editRevision++
        sideNotice = null
        commandUi.commandNotice = null
        if (!isWatchMode) {
            if (composerDrafts.loaded) {
                textHolder.editedBeforeHydration = false
                textHolder.pendingStoredDraft = null
                textHolder.pendingCitationsBeforeHydration = emptyList()
                editorKey?.let {
                    composerDrafts.updateText(it, stored)
                    textHolder.syncedDraft = composerDrafts.get(it)?.text.orEmpty()
                }
            } else {
                textHolder.editedBeforeHydration = true
                textHolder.pendingStoredDraft = stored
            }
        }
    }
    fun editText(value: String) = editTextStoring(value, value)
    var submitted by if (slotState != null) slotState.submittedState else rememberSaveable(state.environment?.id, composerKey) { mutableStateOf<String?>(null) }
    var submittedAt by if (slotState != null) slotState.submittedAtState else rememberSaveable(state.environment?.id, composerKey) { mutableStateOf<String?>(null) }
    var submittedFreshContext by if (slotState != null) slotState.submittedFreshContextState else rememberSaveable(state.environment?.id, composerKey) { mutableStateOf(false) }
    // Every message and queued message present at submission: a confirmation must be something new (an older identical one moving into the timeline is not).
    var idsAtSend by if (slotState != null) slotState.idsAtSendState else rememberSaveable(state.environment?.id, composerKey) { mutableStateOf(arrayListOf<String>()) }
    // Set for sends on the correlated path: only their own outcome settles them. Restored with the composer, so a send that
    // settled while the conversation was closed is reconciled from the view model's outcomes when it is shown again.
    var submissionId by if (slotState != null) slotState.submissionIdState else rememberSaveable(state.environment?.id, composerKey) { mutableStateOf<String?>(null) }
    val moveOnState = remember(state.environment?.id, composerKey) { MoveOnSubmissionHolder() }
    val answerController = rememberPendingAnswerController(
        environmentId = state.environment?.id,
        composerKey = composerKey,
        requests = state.requests,
        answersPending = pendingAnswerUi.pendingIds,
        unansweredRequestIds = state.unansweredRequestIds,
        onReturnedAnswers = { returned ->
            if (returned.isNotEmpty()) {
                textHolder.displacedAnswers = textHolder.displacedAnswers + returned
            }
        },
        existingController = slotState?.answerController,
    )
    val answerRequest = if (readOnly || draft != null) null else answerModeRequest(state.requests)
    var revisionAtSend by if (slotState != null) slotState.revisionAtSendState else rememberSaveable(state.environment?.id, composerKey) { mutableStateOf(0) }
    // The text of the submission in flight: restored into an emptied, unedited composer if the send turns out to have failed.
    var sentText by if (slotState != null) slotState.sentTextState else rememberSaveable(state.environment?.id, composerKey) { mutableStateOf("") }
    var submittedStartsTurn by if (slotState != null) slotState.submittedStartsTurnState else rememberSaveable(state.environment?.id, composerKey) { mutableStateOf(true) }
    var pendingSentEcho by remember(state.environment?.id, composerKey) { mutableStateOf<PendingSentEcho?>(null) }
    val stopPending = stopKey(state.environment?.id, state.selectedThreadId) in stopPendingKeys
    val canSend = state.canWrite && !state.busy
    // The thread's folder is gone: messages (and side chats) wait until it is back or the thread moves; answers to requests do not.
    val workspaceHold = !readOnly && draft == null && workspaceBlocksSending(workspace, state.environment?.id, state.selectedThreadId)
    val messageKey = TimelineSnapshotKey(state.messages)
    val activityKey = TimelineSnapshotKey(state.activities)
    val followingState = slotState?.followingState ?: rememberSaveable(currentEnvId, composerKey) { mutableStateOf(true) }
    // A restored reader position refers to the full timeline, never to its four-turn preview.
    val openedAtEnd = remember(currentEnvId, composerKey) { Snapshot.withoutReadObservation { followingState.value } }
    val deferSlideTimeline = (LocalDeferConversationTimeline.current || enteringChildTransition) && openedAtEnd
    val waveBridge = rememberConversationWaveBridge(
        state = state,
        draft = draft,
        readOnly = readOnly,
        selectedHandoff = selectedHandoff,
        deferSlideTimeline = deferSlideTimeline,
        resumeOperationKeys = resumeOperationKeys,
        onResumeThread = onResumeThread,
        onResumeQueue = onResumeQueue,
        onForkFromPoint = onForkFromPoint,
        onOpenFileDiff = onOpenFileDiff,
        onOpenWorkspaceFile = onOpenWorkspaceFile,
        onForkNotice = { sideNotice = it },
    )
    /** True while the composer cleared sent text on screen before the correlated send outcome arrived. */
    fun clearedEarly(): Boolean =
        textHolder.clearedEarlyPending &&
            (submitted != null || submissionId != null) &&
            (textHolder.editRevision == revisionAtSend || textHolder.answersSinceSend.isNotEmpty()) &&
            textHolder.text == appendUnsentAnswers("", textHolder.answersSinceSend)
    fun bridgeSentEchoBeforeClear() {
        val pending = (submitted ?: sentText).takeIf { it.isNotBlank() } ?: return
        if (!sendAccepted(pending, state, idsAtSend)) {
            pendingSentEcho = PendingSentEcho(
                id = "optimistic:${submissionId ?: "draft"}",
                text = pending,
                createdAt = submittedAt,
                freshContext = submittedFreshContext,
                startsTurn = submittedStartsTurn,
                idsAtSend = idsAtSend.toList(),
            )
        }
    }
    /** Clears the sent text on screen only: the stored draft keeps it until the send's own outcome is known. */
    fun clearSentTextEarly() {
        if (textHolder.editRevision == revisionAtSend ||
            (textHolder.answersSinceSend.isNotEmpty() && textHolder.text == appendUnsentAnswers(sentText, textHolder.answersSinceSend))
        ) {
            textHolder.text = appendUnsentAnswers("", textHolder.answersSinceSend)
            textHolder.clearedEarlyPending = true
        }
        submitted = null
        submittedAt = null
        submittedFreshContext = false
        pendingSentEcho = null
    }
    /** The send settled: the composer (and persisted draft) clears unless the text was edited since the submission. */
    fun settle(clear: Boolean) {
        if (clear) {
            bridgeSentEchoBeforeClear()
            if (textHolder.answersSinceSend.isNotEmpty()) {
                if (clearedEarly() || textHolder.text == appendUnsentAnswers(sentText, textHolder.answersSinceSend)) {
                    editText(appendUnsentAnswers("", textHolder.answersSinceSend))
                }
            } else if (textHolder.editRevision == revisionAtSend) {
                textHolder.text = ""
                if (!isWatchMode && composerDrafts.loaded) {
                    editorKey?.let {
                        composerDrafts.updateText(it, "")
                        textHolder.syncedDraft = composerDrafts.get(it)?.text.orEmpty()
                    }
                }
            }
        }
        textHolder.answersSinceSend = emptyList()
        textHolder.clearedEarlyPending = false
        submitted = null
        submittedAt = null
        submittedFreshContext = false
        submissionId?.let(onConsumeSendOutcome)
        submissionId = null
    }
    /** The send failed (or its outcome was lost): the composer frees up, and its text (plus any displaced answers) comes back. */
    fun failSubmission() {
        pendingSentEcho = null
        moveOnState.submissionId = null
        val restore = if (
            (clearedEarly() || (textHolder.editRevision == revisionAtSend && textHolder.text.isEmpty())) &&
            sentText.isNotEmpty()
        ) {
            appendUnsentAnswers(sentText, textHolder.answersSinceSend)
        } else null
        settle(clear = false)
        if (restore != null) editText(restore)
    }
    fun keepDisplacedAnswers() {
        if (isWatchMode || textHolder.displacedAnswers.isEmpty() || !composerDrafts.loaded) return
        val current = if (!edited && textHolder.text.isBlank()) editorKey?.let { composerDrafts.get(it)?.text }.orEmpty() else textHolder.text
        val next = appendUnsentAnswers(current, textHolder.displacedAnswers)
        val stored = if (clearedEarly()) appendUnsentAnswers(sentText, textHolder.answersSinceSend + textHolder.displacedAnswers) else next
        if (stored.length > ComposerDraftStore.MAX_TEXT) {
            sideNotice = answerDraftFullNotice()
            return
        }
        val sending = (submitted != null || submissionId != null) &&
            (textHolder.editRevision == revisionAtSend || textHolder.answersSinceSend.isNotEmpty())
        val moved = textHolder.displacedAnswers
        textHolder.displacedAnswers = emptyList()
        editTextStoring(next, stored)
        if (sending) textHolder.answersSinceSend = textHolder.answersSinceSend + moved
    }
    if (!isWatchMode) {
        DisplacedAnswersEffect(editorKey, composerDrafts.loaded, textHolder, ::keepDisplacedAnswers)
    }
    // Tracks message entrance animation state and seamless optimistic -> server-ACK handoff.
    val entranceTracker = remember(state.environment?.id, composerKey) { TimelineEntranceTracker() }
    val autoHideController = if (isWatchMode) null else remember(state.environment?.id, composerKey) { ComposerAutoHideController() }
    fun resetAutoHide() {
        autoHideController?.reset()
    }
    var pendingComposerFocus by remember(state.environment?.id, composerKey) { mutableStateOf(false) }
    // Whether the active run has already ended, needed before the compaction state is resolved.
    val turnEnded = remember(state.runs, state.activeRunId) {
        state.runs.firstOrNull { it.id == state.activeRunId }?.turnEnded == true
    }
    // Shared across compaction & docked-todo resolvers so state.messages is fingerprinted once per frame.
    val userFpMemo = slotState?.userMessagesFingerprintMemo ?: remember(currentEnvId, composerKey) { UserMessagesFingerprintMemo() }
    val compactionUi = rememberCompactionUi(
        enabled = !deferSlideTimeline,
        userFpMemo = userFpMemo,
        draft = draft,
        activities = state.activities,
        messages = state.messages,
        activeRunId = state.activeRunId,
        submitted = submitted,
        turnEnded = turnEnded,
    )
    /**
     * The one send path: the Send button and the seeded first prompt both go through here. [requested] is the delivery the
     * user chose (the button's label or the menu entry); it is revalidated against the live state, never downgraded to a plain send.
     */
    fun submit(value: String, requested: FollowUpMode? = null, moveOn: Boolean = false): Boolean {
        val attachments = pendingAttachments
        if ((value.isBlank() && attachments.isEmpty()) || submitted != null || composerAttachments.uploading || !canSend || workspaceHold || waveBridge.pastedKeyHold || waveBridge.resumePending) return false
        if (attachments.isEmpty() && isForkCommand(value)) {
            return if (waveBridge.triggerFork()) {
                editText("")
                true
            } else {
                false
            }
        }
        if (isCompactCommand(value, draft, attachments, state.messages)) {
            commandUi.commandNotice = l10n("Start a conversation before compacting this thread.", "请先开始对话后再压缩上下文。")
            return false
        }
        if (attachments.isNotEmpty() && sideChatQuestion(value, state, draft != null) != null) {
            sideNotice = l10n("Side chats do not support attachments.", "侧聊不支持附件。")
            return false
        }
        val route = routeSend(state, draft != null, requested, compacting = compactionUi.isCompacting)
        if (route == SendRoute.Refused) return false
        if (clearedEarly()) editText(textHolder.text) // supersede an earlier speculative clear in the stored draft
        commandUi.commandNotice = null
        val useFreshContext = commandUi.freshSessionArmed && draft == null
        composerAttachments.onClearError()
        edited = true // the accepted send clears the stored draft; a late-loading one must not refill the composer
        entranceTracker.onSubmit()
        pendingSentEcho = null
        resetAutoHide()
        idsAtSend = ArrayList(state.messages.map { it.id } + state.queuedMessages.map { it.messageId })
        textHolder.answersSinceSend = emptyList()
        submitted = value
        sentText = value
        submittedAt = java.time.Instant.now().toString()
        submittedFreshContext = useFreshContext
        submittedStartsTurn = route !is SendRoute.FollowUp
        // Speculatively clear the on-screen composer while keeping the persisted draft intact until settlement.
        textHolder.text = ""
        textHolder.clearedEarlyPending = true
        revisionAtSend = textHolder.editRevision
        if (useFreshContext) commandUi.freshSessionArmed = false
        if (draft != null) {
            moveOnState.submissionId = null
            sendWithAttachments(value, attachments, attachmentKey)
        } else {
            submissionId?.let(onConsumeSendOutcome) // an earlier send the timeline already showed is superseded
            val submission = newSubmission(state, value, attachments = attachments, attachmentKey = attachmentKey, freshContext = useFreshContext)
            submissionId = submission.id
            moveOnState.submissionId = if (moveOn) submission.id else null
            submitMessage(submission, (route as? SendRoute.FollowUp)?.mode)
        }
        return true
    }
    // Side chats of this thread: the chips above the composer, and how a reference in the draft or in a sent message finds its chat.
    val environmentId = state.environment?.id
    val sideChats = remember(state.threads, state.selectedThreadId, draft) {
        state.selectedThreadId?.takeIf { draft == null }?.let { sideChatsOf(state.threads, it) }.orEmpty()
    }
    // `/side`: one start at a time. The view model answers with a result for the thread that asked; it settles here only if this composer is still
    // that thread's, otherwise it waits (a composer restored later finds it). A result that is never consumed is replaced by the next start.
    var sideSubmitted by if (slotState != null) slotState.sideSubmittedState else rememberSaveable(environmentId, composerKey) { mutableStateOf(false) }
    var sideRevision by if (slotState != null) slotState.sideRevisionState else rememberSaveable(environmentId, composerKey) { mutableStateOf(0) }
    // Long-press a chip to delete it; offered only while the shell can write (the same gate as the thread actions).
    val deleteSideChat: ((ThreadSummary) -> Unit)? = if (isWatchMode) null else state.environment?.id?.takeIf {
        !readOnly && state.canWriteThreads && state.connection == ConnectionStatus.Connected && !state.busy
    }?.let { environmentId -> { chat -> sideChat.delete(ThreadTarget(environmentId, chat.id)) } }
    fun startSideChat(question: String) {
        if (sideChat.inFlight || readOnly || draft != null || workspaceHold || waveBridge.pastedKeyHold || waveBridge.resumePending) return
        sideNotice = null
        sideSubmitted = true
        sideRevision = textHolder.editRevision
        sideChat.start(question)
    }
    if (!isWatchMode) {
        val openSideChat by rememberUpdatedState(onOpenThread)
        // A flag restored from saved state that this process knows nothing about (process death) will never be answered. Checked once.
        if (sideSubmitted) {
            LaunchedEffect(environmentId, composerKey) { if (sideSubmitted && !sideChat.inFlight && sideChat.result == null) sideSubmitted = false }
        }
        if (sideSubmitted && sideChat.result != null) {
            LaunchedEffect(sideChat.result, sideSubmitted) {
                val result = sideChat.result
                if (!sideSubmitted || result == null || result.environmentId != environmentId || result.parentThreadId != state.selectedThreadId) return@LaunchedEffect
                sideSubmitted = false
                when (result) {
                    is SideChatResult.Started -> {
                        if (textHolder.editRevision == sideRevision) editText("") // text typed since is kept
                        openSideChat?.invoke(result.threadId)
                    }
                    is SideChatResult.Failed -> sideNotice = result.message // the text stays so it can be sent again
                }
                sideChat.consume()
            }
        }
        // "Add to chat": the reference goes into this thread's draft once, after the stored draft has loaded, and only into the composer it was meant for.
        val noRoomForReference = tr("There is no room for another reference in this draft.", "当前草稿已没有空间添加更多引用。")
        if (threadReferenceInsert != null) {
            LaunchedEffect(threadReferenceInsert, composerDrafts.loaded, draft != null, environmentId, state.selectedThreadId) {
                val insert = threadReferenceInsert
                if (draft != null || readOnly || !composerDrafts.loaded || insert.environmentId != environmentId || insert.parentThreadId != state.selectedThreadId) return@LaunchedEffect
                val current = if (!edited && textHolder.text.isBlank()) editorKey?.let { composerDrafts.get(it)?.text }.orEmpty() else textHolder.text
                val next = addThreadReference(current, insert.reference, ComposerDraftStore.MAX_TEXT)
                if (next == null) sideNotice = noRoomForReference else if (next != current) editText(next)
                onThreadReferenceInserted()
            }
        }
        if (pendingFileMention != null) {
            LaunchedEffect(pendingFileMention, composerDrafts.loaded, draft != null, environmentId, state.selectedThreadId) {
                val insert = pendingFileMention
                if (draft != null || readOnly || !composerDrafts.loaded || insert.environmentId != environmentId || insert.threadId != state.selectedThreadId) return@LaunchedEffect
                val current = if (!edited && textHolder.text.isBlank()) editorKey?.let { composerDrafts.get(it)?.text }.orEmpty() else textHolder.text
                val next = com.tajchert.trefoil.ui.files.addFileMention(current, insert.mention, ComposerDraftStore.MAX_TEXT)
                if (next == null) sideNotice = noRoomForReference else if (next != current) editText(next)
                onConsumeFileMention?.invoke()
            }
        }
        // Survives recomposition and configuration change so the seed is never submitted twice.
        var seedHandled by rememberSaveable(environmentId, composerKey, seedPrompt) { mutableStateOf(false) }
        if (seedPrompt != null && draft != null && !seedHandled) {
            LaunchedEffect(environmentId, composerKey, seedPrompt, draft != null, seedHandled) {
                seedHandled = true
                textHolder.text = seedPrompt
                submit(seedPrompt) // if this cannot send (read-only), the text stays in the composer
                onSeedConsumed()
            }
        }
        // A follow-up behind a running turn shows up in the queue (or steers straight into the timeline), not as a new message.
        if (submitted != null) {
            LaunchedEffect(submitted, state.messages, state.queuedMessages) {
                val pending = submitted
                if (pending != null && pending.isNotBlank() && sendAccepted(pending, state, idsAtSend)) {
                    // A matching message may be another client's. A correlated send frees the composer but keeps its submission, so its own
                    // outcome still decides: a later failure brings the text back (unless it was edited meanwhile).
                    if (submissionId == null) settle(clear = true)
                    else clearSentTextEarly()
                }
            }
        }
        // The view model's answer for this submission: accepted (done, whether or not the message shows up yet) or failed (text stays).
        val latestMoveToNextNeedsYou = rememberUpdatedState(LocalSendMoveOn.current.onMoveNext)
        if (submissionId != null) {
            LaunchedEffect(submissionId, sendOutcomes) {
                applySendOutcome(submissionId, sendOutcomes, moveOnState, { settle(clear = true) }, { failSubmission() }, latestMoveToNextNeedsYou.value)
            }
        }
        // A submission id restored from saved state that this process knows nothing about (process death) will never be answered:
        // settle it as failed, keeping the text so it can be sent again. Checked once when the composer is (re)created.
        val restoredSubmissionId = remember(state.environment?.id, composerKey) { submissionId }
        if (restoredSubmissionId != null) {
            LaunchedEffect(state.environment?.id, composerKey) {
                val id = submissionId
                if (id != null && id !in sendOutcomes && id !in sendsInFlight) failSubmission()
            }
        }
        // Uncorrelated signals only free a send that has no submission of its own (a new-thread launch).
        if (state.error != null && submissionId == null && submitted != null) {
            LaunchedEffect(state.environment?.id, composerKey, state.error) {
                if (state.error != null && submissionId == null && submitted != null) failSubmission()
            }
        }
        // Identical consecutive errors do not retrigger the effect above, so every failed send also emits here.
        val latestFailSubmission by rememberUpdatedState(::failSubmission)
        val latestHasUncorrelatedSend by rememberUpdatedState(submissionId == null && submitted != null)
        LaunchedEffect(sendFailed) { sendFailed.collect { if (latestHasUncorrelatedSend) latestFailSubmission() } }
    }
    val foldMemo = LocalTimelineFoldMemo.current
    val rowMessages = remember(deferSlideTimeline, messageKey) {
        if (deferSlideTimeline) slidePreviewMessages(state.messages) else state.messages
    }
    // The preview, background fold and settled list must agree on which plans occupy a row.
    val plans = remember(activityKey, draft != null) {
        if (draft == null) state.activities.filter { it.todoList != null } else emptyList()
    }
    val dockedTodo = if (plans.isEmpty()) null else rememberDockedTodo(
        userFpMemo = userFpMemo,
        activities = plans,
        messages = state.messages,
        activeRunId = state.activeRunId,
        runs = state.runs,
    )
    val timelineActivities = remember(activityKey, dockedTodo, draft != null) {
        val suppressed = if (plans.isEmpty()) emptySet() else suppressedTodoActivityIds(plans, dockedTodo)
        if (suppressed.isEmpty()) state.activities else state.activities.filterNot { it.id in suppressed }
    }
    val childSubagentIds = remember(state.subagents) {
        if (state.subagents.isEmpty()) emptySet()
        else buildSet {
            state.subagents.forEach { sub ->
                sub.childThreadId?.let(::add)
                sub.workflow?.agents?.forEach { it.childThreadId?.let(::add) }
            }
        }
    }
    val relevantSubagentThreads = remember(childSubagentIds, state.threads) {
        if (childSubagentIds.isEmpty()) emptyList() else state.threads.filter { it.id in childSubagentIds }
    }
    val effectiveAgents = remember(state.subagents, relevantSubagentThreads, state.childApprovals) {
        effectiveSubagents(state.subagents, relevantSubagentThreads, state.childApprovals)
    }
    val thread = remember(draft != null, state.threads, state.archived.threads, state.selectedThreadId) {
        if (draft != null) null else state.findThread(state.selectedThreadId)
    }
    val providerSubagent = thread != null && thread.isProviderNativeSubagentThread()
    val latestWritable by rememberUpdatedState(writable)
    if (!isWatchMode && !providerSubagent && composerDrafts.loaded && currentEnvId != null && composerKey != null) {
        LocalComposerFolderDrop.current?.Bind(currentEnvId, composerKey) { paths ->
            if (!latestWritable) return@Bind false
            val next = appendFolderPaths(textHolder.text, paths) ?: return@Bind false
            editText(next)
            true
        }
    }
    val isChinese = tr("0", "1") == "1"
    val hasMoreHistory = history.hasMore && history.threadId == state.selectedThreadId
    PrewarmTimelineDuringSlideEffect(
        deferSlideTimeline = deferSlideTimeline,
        foldMemo = foldMemo,
        threadId = state.selectedThreadId,
        messages = state.messages,
        activities = timelineActivities,
        activeRunId = state.activeRunId,
        runs = state.runs,
        effectiveAgents = effectiveAgents,
        groupUngroupedActivities = providerSubagent,
        isChinese = isChinese,
        hasMoreHistory = hasMoreHistory,
    )
    val folded = remember(deferSlideTimeline, state.selectedThreadId, messageKey, TimelineSnapshotKey(timelineActivities), state.activeRunId, state.runs, effectiveAgents, providerSubagent, draft != null, isChinese, hasMoreHistory) {
        if (deferSlideTimeline) {
            foldSlidePreviewTimeline(
                foldMemo = foldMemo,
                threadId = state.selectedThreadId,
                messages = state.messages,
                activities = timelineActivities,
                activeRunId = state.activeRunId,
                runs = state.runs,
                subagents = effectiveAgents,
                groupUngroupedActivities = providerSubagent,
                tailMessages = rowMessages,
                isChinese = isChinese,
                hasMoreHistory = hasMoreHistory,
            )
        } else {
            foldConversationWithMemo(foldMemo, state.selectedThreadId, state.messages, timelineActivities, state.activeRunId, state.runs, effectiveAgents, groupUngroupedActivities = providerSubagent, isChinese = isChinese, hasMoreHistory = hasMoreHistory)
        }
    }
    val foldedKey = TimelineSnapshotKey(folded)
    // Secret cards originate in activities, which stay unchanged during most text deltas.
    val hasPendingSecrets = remember(activityKey, state.selectedThreadId) {
        state.activities.any { activity ->
            val request = activity.secretRequest
            request != null && request.threadId == state.selectedThreadId && request.actionable
        }
    }
    val entries = if (!hasPendingSecrets) folded else remember(foldedKey, state.selectedThreadId) {
        pendingSecretsLast(folded, state.selectedThreadId)
    }
    val entriesKey = if (entries === folded) foldedKey else TimelineSnapshotKey(entries)
    val entranceSnapshot = remember(deferSlideTimeline, entranceTracker, entriesKey) {
        if (deferSlideTimeline) EmptyOptimisticHandoffResult else entranceTracker.prepare(entries)
    }
    SideEffect { if (!deferSlideTimeline) entranceTracker.commit(entries, entranceSnapshot) }
    val roster = remember(state.runs, effectiveAgents, draft) {
        if (draft != null) null else subagentRoster(state.runs, effectiveAgents)
    }
    val streaming = remember(messageKey) {
        state.messages.lastOrNull()?.streaming == true || state.messages.any { it.streaming }
    }
    val liveTurn = remember(entriesKey, state.activeRunId, roster, effectiveAgents, streaming, state.requests.isNotEmpty(), turnEnded) {
        liveTurnLayout(entries, state.activeRunId, roster, effectiveAgents, streaming, state.requests.isNotEmpty(), turnEnded)
    }
    val backgroundWork = remember(draft, state.backgroundWork, liveTurn.thinkingLabel, state.requests.isNotEmpty(), streaming, state.activeRunId, entriesKey, effectiveAgents) {
        resolveConversationBackgroundWork(draft, state.backgroundWork, liveTurn.thinkingLabel, state.requests.isNotEmpty(), streaming, state.activeRunId, entries, effectiveAgents)
    }
    // Client-side window over the fully loaded timeline. Deliberately not saveable (like T3, expanded history is not
    // persisted): the shell's per-thread SaveableStateProvider would otherwise reopen a thread with old pages showing, so
    // entering or re-entering a thread starts from the latest turns.
    var turnWindow by remember(currentEnvId, composerKey) { mutableStateOf(TurnWindowState()) }
    val turnCountMemo = slotState?.turnCountMemo ?: remember(currentEnvId, composerKey) { TurnCountMemo() }
    val turnCount = remember(turnCountMemo, entriesKey) {
        turnCountMemo.resolve(entries)
    }
    val liveIndexMemo = slotState?.liveTimelineIndexMemo ?: remember(currentEnvId, composerKey) { LiveTimelineIndexMemo() }
    val liveIndex = remember(liveIndexMemo, entriesKey, state.activeRunId, liveTurn.headerIndex) {
        liveIndexMemo.resolve(entries, state.activeRunId, liveTurn.headerIndex)
    }
    val timelineWindowMemo = slotState?.timelineWindowMemo ?: remember(currentEnvId, composerKey) { TimelineWindowMemo() }
    val window = remember(deferSlideTimeline, timelineWindowMemo, entriesKey, turnWindow, turnCount, liveIndex) {
        val visibleTurnLimit = if (deferSlideTimeline) {
            minOf(SLIDE_PREVIEW_TURNS, turnWindow.visibleTurns(turnCount))
        } else {
            turnWindow.visibleTurns(turnCount)
        }
        timelineWindowMemo.resolve(entries, visibleTurnLimit, liveIndex)
    }
    // Record what is on screen: the first load, rewinds, and live work that widened the window (so it stays put after).
    SideEffect { if (!deferSlideTimeline) turnWindow.settled(turnCount, window).let { if (it != turnWindow) turnWindow = it } }
    val shown = window.visible
    // LazyColumn clamps this upper bound to the short end marker, even for a multi-screen final answer.
    val endIndex = shown.size + liveTurn.orphanSubagents.size + state.requests.size + TIMELINE_EXTRA_ITEMS
    // Opening or switching back to a thread that follows its end lays the list out once, already at the end, instead of at
    // the top and again a frame later. A reader's scrolled-up position (not following) is restored as it was.
    // When backed by ConversationSlotMemory, reuse a single LazyListState across in-place switches so the LazyColumn
    // subcomposition pool and list effects stay warm without teardown/recreation.
    val list = if (useWarmTimelinePool && slotState != null) {
        remember(slotState) {
            Snapshot.withoutReadObservation {
                val initIdx = if (followingState.value) endIndex else if (slotState.hasSavedScroll) slotState.scrollIndex else 0
                val initOff = if (followingState.value) Int.MAX_VALUE / 2 else if (slotState.hasSavedScroll) slotState.scrollOffset else 0
                slotState.getOrCreateWarmListState(initIdx, initOff)
            }
        }
    } else if (slotMemory != null) {
        remember {
            Snapshot.withoutReadObservation {
                if (followingState.value) timelineListState(endIndex, Int.MAX_VALUE / 2)
                else if (slotState != null && slotState.hasSavedScroll) timelineListState(slotState.scrollIndex, slotState.scrollOffset)
                else timelineListState(0, 0)
            }
        }
    } else {
        rememberSaveable(
            currentEnvId,
            composerKey,
            saver = followingListSaver { Snapshot.withoutReadObservation { endIndex.takeIf { followingState.value } } },
        ) {
            Snapshot.withoutReadObservation {
                if (followingState.value) timelineListState(endIndex, Int.MAX_VALUE / 2) else timelineListState(0, 0)
            }
        }
    }
    val latestFollowingState by rememberUpdatedState(followingState)
    val lastListSlotKey = remember(list) { arrayOf<String?>(null) }
    val lastListHadItems = remember(list) { booleanArrayOf(false) }
    val scope = rememberCoroutineScope()
    val nearBottomThresholdPx = with(LocalDensity.current) { if (isWatchMode) 24 else 48.dp.roundToPx() }
    val nearBottom by remember(list, nearBottomThresholdPx) {
        derivedStateOf {
            val info = list.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            isNearConversationBottom(
                canScrollForward = list.canScrollForward,
                totalItemsCount = info.totalItemsCount,
                lastVisibleIndex = last?.index,
                lastVisibleEndOffset = if (last != null) last.offset + last.size + info.afterContentPadding else 0,
                viewportEndOffset = info.viewportEndOffset,
                thresholdPx = nearBottomThresholdPx,
            )
        }
    }
    // Single source of truth shared between the floating "Latest" pill and auto-follow:
    // whenever "Latest" is visible (user is reading history), auto-follow never yanks the list;
    // when "Latest" is absent (following mode), streaming text & new items stay pinned to the bottom.
    val showJumpToLatest by remember(list, nearBottomThresholdPx) {
        derivedStateOf { !latestFollowingState.value && !nearBottom }
    }
    val programmaticScroll = remember(list) { booleanArrayOf(false) }
    // Immediately release auto-follow on the very first upward user drag or mouse-wheel tick so neither a tall trailing
    // message nor a discrete desktop wheel scroll can yank the reader back to the bottom on release.
    val userScrollFollowConnection = remember(list) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val follow = latestFollowingState
                if (source == NestedScrollSource.UserInput && available.y > 0f && follow.value) {
                    follow.value = false
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val follow = latestFollowingState
                if (source == NestedScrollSource.UserInput && (consumed.y + available.y) < 0f && !list.canScrollForward) {
                    follow.value = true
                }
                return Offset.Zero
            }
        }
    }
    // A thread opened without cached rows: its first rows land at the end in the measure that shows them, not a frame after
    // the top. Applied before that measure (a side effect runs before layout) and only once LazyColumn is actually mounted,
    // so no reader gesture is cancelled.
    val awaitingRows = remember(currentEnvId, composerKey) { booleanArrayOf(entries.isEmpty()) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress to nearBottom }.collect { (scrolling, bottom) ->
            if (scrolling && !programmaticScroll[0]) {
                val follow = latestFollowingState
                if (!bottom) follow.value = false
                else if (!list.canScrollForward) follow.value = true
            }
        }
    }
    // Keyed on the full timeline, not the window: revealing earlier turns must not yank the list to the bottom.
    val targetProjectId = draft?.projectId ?: thread?.projectId
    val project = remember(state.projects, state.archived.projects, targetProjectId) {
        state.findProject(targetProjectId)
    }
    // Detail reads need the fresh projection (canRead), not only a live socket: a stale one would read the wrong revision.
    val canLoadActivity = state.connection == ConnectionStatus.Connected && state.canRead && !state.busy
    val threadStart = remember(thread) { thread?.let(::threadWorkStartedAtMillis) }
    val activeRun = remember(state.runs, state.activeRunId) { state.runs.firstOrNull { it.id == state.activeRunId } }
    val serverStart = remember(threadStart, activeRun) {
        threadStart ?: validThreadInstant(activeRun?.workStartedAt ?: activeRun?.startedAt)
    }
    val turnStartedAt = rememberLiveWorkStart(
        environmentId, state.selectedThreadId, thread?.activeRunId ?: state.activeRunId, serverStart,
    )
    val workStartedAt = if (threadStart != null) turnStartedAt else null
    val fallbackInstanceId = draft?.model?.instanceId ?: state.selectedModel?.instanceId ?: thread?.providerInstanceId ?: thread?.modelInstanceId
    val activeUploadProgress = composerAttachments.uploadProgress
    val uploadingSubmittedAttachments = submitted != null && (composerAttachments.uploading || activeUploadProgress != null)
    val uploadingAttachmentStatusLabel: String? = if (!uploadingSubmittedAttachments) {
        null
    } else if (activeUploadProgress != null && !activeUploadProgress.isFinalizing && activeUploadProgress.totalBytes > 0L) {
        tr("Uploading attachment (${activeUploadProgress.percent}%)…", "正在上传附件 (${activeUploadProgress.percent}%)…")
    } else {
        tr("Processing attachment…", "正在处理附件…")
    }
    if (pendingSentEcho != null) LaunchedEffect(pendingSentEcho, state.messages, state.queuedMessages, state.error) {
        val echo = pendingSentEcho ?: return@LaunchedEffect
        if (state.error != null || sendAccepted(echo.text, state, echo.idsAtSend)) {
            pendingSentEcho = null
        } else {
            delay(3_000L)
            if (pendingSentEcho === echo) pendingSentEcho = null
        }
    }
    val effectiveOptimisticStartsTurn = if (submitted != null) submittedStartsTurn else (pendingSentEcho?.startsTurn ?: submittedStartsTurn)
    val sendStartingBridge = rememberSendStartingBridge(
        submitted = (submitted != null || pendingSentEcho != null) && !uploadingSubmittedAttachments,
        startsTurn = effectiveOptimisticStartsTurn,
        activeRunId = state.activeRunId,
        hasRequests = state.requests.isNotEmpty(),
        error = state.error,
        assistantMessageCount = rememberAssistantMessageCount(
            enabled = !deferSlideTimeline,
            environmentId = currentEnvId,
            composerKey = composerKey,
            messages = state.messages,
            memoOverride = slotState?.assistantMessageCountMemo,
        ),
        scopeKey = "$currentEnvId:$composerKey",
    )
    val sendStarting = sendStartingBridge.active
    val hasWarmProviderSession = state.runs.isNotEmpty() &&
        !(submitted != null && submittedFreshContext) &&
        pendingSentEcho?.freshContext != true
    val providerStartingUi = remember(activeRun, sendStarting, fallbackInstanceId, state.providers, uploadingSubmittedAttachments, hasWarmProviderSession) {
        if (uploadingSubmittedAttachments) null
        else resolveProviderStartingUi(
            activeRun = activeRun,
            sendBusy = sendStarting,
            fallbackInstanceId = fallbackInstanceId,
            providers = state.providers,
            hasWarmSession = hasWarmProviderSession,
        )
    }
    val optimisticDeliveryStatus = if (submitted != null) UserMessageDeliveryStatus.Sending else UserMessageDeliveryStatus.SentToServer
    val optimisticMessage = if (submitted == null && pendingSentEcho == null) null else remember(submitted, submittedAt, submittedFreshContext, submissionId, pendingSentEcho, state.messages, state.queuedMessages, idsAtSend) {
        val pending = submitted?.takeIf { it.isNotBlank() }
        if (pending != null) {
            if (sendAccepted(pending, state, idsAtSend)) {
                null
            } else {
                ConversationMessage(
                    id = "optimistic:${submissionId ?: "draft"}",
                    role = "user",
                    text = pending,
                    createdAt = submittedAt,
                    freshContext = submittedFreshContext,
                )
            }
        } else {
            val echo = pendingSentEcho
            if (echo == null || sendAccepted(echo.text, state, echo.idsAtSend)) {
                null
            } else {
                ConversationMessage(
                    id = echo.id,
                    role = "user",
                    text = echo.text,
                    createdAt = echo.createdAt,
                    freshContext = echo.freshContext,
                )
            }
        }
    }
    SideEffect {
        if (optimisticMessage != null) entranceTracker.onOptimisticShown(optimisticMessage.text)
    }
    val conversationSyncingNow = conversationSyncing(state, isDraft = draft != null)
    val conversationSyncLabelNow = conversationSyncLabel(state)
    val headerSyncing = conversationSyncingNow || (draft != null && !state.canWrite &&
        (state.connection == ConnectionStatus.Connecting || state.connection == ConnectionStatus.Reconnecting))
    val headerSyncLabel = if (state.connection == ConnectionStatus.Connected) tr("Syncing…", "正在同步…") else conversationSyncLabelNow
    val holdLazyForSyncEmpty = entries.isEmpty() && conversationSyncingNow && state.activeRunId == null && providerStartingUi == null && optimisticMessage == null
    val deferLazyMount = holdLazyForSyncEmpty
    val activeRunStartOrdinalMemo = slotState?.activeRunStartOrdinalMemo ?: remember(currentEnvId, composerKey) { ActiveRunStartOrdinalMemo() }
    val activeRunStartOrdinal = remember(deferSlideTimeline, activeRunStartOrdinalMemo, state.activeRunId, state.runs, messageKey, activityKey) {
        if (deferSlideTimeline) null else activeRunStartOrdinalMemo.resolve(state.activeRunId, state.runs, state.messages, state.activities)
    }
    val lastMessage = state.messages.lastOrNull()
    val lastMessageId = lastMessage?.id
    val autoFollowSignals = remember(list) { Channel<Unit>(Channel.CONFLATED) }
    val previewMounted = remember(currentEnvId, composerKey) { booleanArrayOf(false) }
    val previousTail = remember(currentEnvId, composerKey) { arrayOf(lastMessage) }
    SideEffect {
        val prevKey = lastListSlotKey[0]
        val switchedInPlace = slotMemory != null && prevKey != null && prevKey != slotMemoryKey
        if (switchedInPlace) {
            if (!useWarmTimelinePool) {
                if (lastListHadItems[0]) {
                    slotMemory.getOrNull(prevKey)?.let { prevSlot ->
                        prevSlot.scrollIndex = list.firstVisibleItemIndex
                        prevSlot.scrollOffset = list.firstVisibleItemScrollOffset
                        prevSlot.hasSavedScroll = true
                    }
                }
                programmaticScroll[0] = false
                val targetFollow = followingState.value
                if (targetFollow) {
                    if (entries.isNotEmpty()) {
                        list.requestScrollToItem(endIndex, Int.MAX_VALUE / 2)
                    }
                } else if (slotState != null && slotState.hasSavedScroll) {
                    list.requestScrollToItem(slotState.scrollIndex, slotState.scrollOffset)
                } else {
                    list.requestScrollToItem(0, 0)
                }
            } else {
                programmaticScroll[0] = false
            }
        }
        lastListSlotKey[0] = slotMemoryKey
        lastListHadItems[0] = entries.isNotEmpty() && !deferLazyMount

        // The full history may insert rows above and below the preview. Anchor before its first
        // measure instead of letting the streaming follower chase the new bottom a frame later.
        val replacingPreview = previewMounted[0] && !deferSlideTimeline
        previewMounted[0] = deferSlideTimeline
        // A cached final answer may be replaced by its full text after the page settles.
        // Keep its bottom fixed without snapping new replies or ongoing token updates.
        val previous = previousTail[0]
        previousTail[0] = lastMessage
        val refreshedAnswer = previous != null && lastMessage != null && previous !== lastMessage &&
            previous.id == lastMessage.id && lastMessage.role == "assistant" &&
            !previous.streaming && !lastMessage.streaming && state.activeRunId == null &&
            previous.text != lastMessage.text
        val firstRows = awaitingRows[0] && entries.isNotEmpty()
        if (!switchedInPlace && !deferLazyMount && (firstRows || replacingPreview || refreshedAnswer)) {
            if (firstRows) awaitingRows[0] = false
            if (followingState.value && !list.isScrollInProgress) {
                list.requestScrollToItem(endIndex, Int.MAX_VALUE / 2)
                if (firstRows) autoFollowSignals.trySend(Unit)
            } else if (refreshedAnswer && !followingState.value && !list.isScrollInProgress &&
                !firstRows && !replacingPreview &&
                lastMessage.text.length < previous.text.length && !previous.text.startsWith(lastMessage.text)
            ) {
                // The cached answer lost content above the reader. Its old offset from
                // the top may now be past the end. Anchor its lower edge before measure.
                val tail = shown.lastOrNull() as? ConversationEntry.Message
                if (tail?.message?.id == lastMessage.id) {
                    val leadingRow = window.hasEarlier ||
                        (draft == null && historyRowState(window, history, state.selectedThreadId) != null)
                    keepAnswerBottomOffset(list, tail.key, shown.lastIndex + if (leadingRow) 1 else 0)
                }
            }
        } else if (switchedInPlace && firstRows) {
            awaitingRows[0] = false
        }
    }
    val optimisticMessageId = optimisticMessage?.id
    // Anchor to the trailing item before measure on the exact frame a new optimistic send appears,
    // avoiding a 1-frame unscrolled flash followed by a late scroll jump.
    val reducedMotion = rememberAnimationsOff()
    val lastAnchoredOptimisticId = remember(currentEnvId, composerKey) { arrayOf<String?>(null) }
    SideEffect {
        if (!deferLazyMount && optimisticMessageId != null && lastAnchoredOptimisticId[0] != optimisticMessageId) {
            lastAnchoredOptimisticId[0] = optimisticMessageId
            followingState.value = true
            // When the reader is already at the bottom (or animations are reduced), let the smooth
            // bottom-follow chase glide older messages upward alongside the incoming bubble instead
            // of snapping the timeline up in a single frame.
            if (reducedMotion || !nearBottom) {
                list.requestScrollToItem(endIndex + 2, Int.MAX_VALUE / 2)
            }
        } else if (optimisticMessageId == null) {
            lastAnchoredOptimisticId[0] = null
        }
    }
    // Submitting a new message always re-engages bottom follow so the reader jumps straight to the latest turn.
    if (optimisticMessageId != null) {
        LaunchedEffect(optimisticMessageId) {
            followingState.value = true
            if (reducedMotion || !nearBottom) {
                autoFollowSignals.trySend(Unit)
            }
        }
    }
    // Streaming text/card growth is tracked exclusively by ConversationBottomFollowEffect via smooth
    // frame-paced chasing; keep autoFollowSignals strictly for one-shot floor jumps from far history
    // or initial empty-to-non-empty hydration.
    LaunchedEffect(list) {
        for (signal in autoFollowSignals) {
            if (!latestFollowingState.value || showJumpToLatest || list.isScrollInProgress) continue
            // Let LazyColumn measure newly inserted optimistic rows before anchoring to the end.
            withFrameNanos { }
            if (!latestFollowingState.value || showJumpToLatest || list.isScrollInProgress) continue
            val count = list.layoutInfo.totalItemsCount
            if (count > 0 && list.canScrollForward) {
                programmaticScroll[0] = true
                try {
                    list.scrollToItem(count - 1, Int.MAX_VALUE / 2)
                } finally {
                    programmaticScroll[0] = false
                }
            }
        }
    }
    // Single unified bottom-follow effect covering both content growth (streaming/new rows) and viewport
    // shrinking (IME opening / composer growing), so both never race on the same frame.
    ConversationBottomFollowEffect(
        list = list,
        followingState = followingState,
        threadKey = slotMemoryKey,
        showJumpToLatest = showJumpToLatest,
        nearBottomThresholdPx = nearBottomThresholdPx,
        reducedMotion = reducedMotion,
        programmaticScroll = programmaticScroll,
    )
    // Once per timeline change instead of a scan of every row for each composed message row,
    // with an O(1) streaming-tail fast path when only the trailing streaming assistant message text grew.
    val runlessWorkActive = state.activeRunId == null && thread?.activityRunStatus in liveRunStatuses
    val metadataIdsMemo = slotState?.messageMetadataIdsMemo ?: remember(currentEnvId, composerKey) { MessageMetadataIdsMemo() }
    val metadataIds = remember(deferSlideTimeline, metadataIdsMemo, foldedKey, messageKey, state.activeRunId, runlessWorkActive) {
        metadataIdsMemo.resolve(folded, rowMessages, state.activeRunId, runlessWorkActive)
    }
    /** Reveals [TURN_WINDOW_PAGE] more turns and keeps the entry the reader was looking at in place (prepend anchoring). */
    fun loadEarlier() {
        followingState.value = false
        val anchor = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != LOAD_EARLIER_KEY }
        val expanded = turnWindow.expanded(turnCount, window)
        val next = windowConversationTimeline(entries, expanded.visibleTurns(turnCount), liveIndex)
        turnWindow = expanded
        if (anchor == null) return
        // Applied on the next measure together with the revealed rows, instead of LazyColumn's key tracking, which would
        // keep the (still first) "Load earlier turns" row in place and push the reader's entry down.
        list.requestScrollToItem(prependedAnchorIndex(anchor.index, window, next), -anchor.offset)
    }
    // One stable callback, so the row does not recompose on every streaming delta. A lambda, not `::loadEarlier`: the compiler
    // memoizes a local function reference, which would keep the first composition's entries and window.
    val latestLoadEarlier by rememberUpdatedState<() -> Unit>({ loadEarlier() })
    val onLoadEarlier = remember { { latestLoadEarlier() } }
    // Server history row: above the loaded rows once the client window shows all of them. Never in a new-thread draft
    // or before the initial timeline rows have landed (prevents premature history prefetch from disabling bottom follow).
    val historyRow = if (draft == null && entries.isNotEmpty()) historyRowState(window, history, state.selectedThreadId) else null
    val historyRowShown = historyRow != null
    val latestLoadHistory by rememberUpdatedState(onLoadEarlierHistory)
    val onPrefetchHistory = remember(followingState) {
        {
            followingState.value = false
            latestLoadHistory()
        }
    }
    PrefetchEarlierHistoryEffect(list, history, historyRow, following = followingState.value, onPrefetchHistory)
    // A page arrived (the cursor advanced): the older rows land above the reader, so put the row they were looking at back
    // where it was, accounting for whether the top "load earlier" / history row appeared or disappeared across the page.
    val liveHeaderAt = liveTurn.headerIndex?.minus(window.hiddenCount)?.coerceIn(0, shown.size)
    ConversationHistoryAnchorEffect(
        environmentId = currentEnvId,
        history = history,
        list = list,
        shown = shown,
        hasEarlierRow = window.hasEarlier || historyRowShown,
        liveHeaderAt = liveHeaderAt,
    )
    val onRetryHistory = remember { { latestLoadHistory() } }
    // Citing: the assistant message whose "Cite" sheet is open, and the one stable object the rows read their citation actions from.
    val citeEnvironment = state.environment?.id
    val citeThread = state.selectedThreadId
    var citingMessageId by rememberSaveable(citeEnvironment, composerKey) { mutableStateOf<String?>(null) }
    val canCite = draft == null && citeEnvironment != null && citeThread != null && thread?.isProviderNativeSubagentThread() != true
    fun citedMessageIndex(citation: AssistantCitation): Int? {
        if (citation.environmentId != citeEnvironment || citation.threadId != citeThread) return null
        val headerAt = liveTurn.headerIndex?.minus(window.hiddenCount)?.coerceIn(0, shown.size)
        return citationScrollIndex(shown, citation.messageId, if (window.hasEarlier) 1 else 0, headerAt)
    }
    val latestCitedIndex by rememberUpdatedState(::citedMessageIndex)
    val latestOnCiteMessage by rememberUpdatedState<(ConversationMessage) -> Unit>({ message ->
        if (canCite) citingMessageId = message.id
    })
    val latestCanGoToCitation by rememberUpdatedState<(AssistantCitation) -> Boolean>({ citation ->
        latestCitedIndex(citation) != null
    })
    val latestGoToCitation by rememberUpdatedState<(AssistantCitation) -> Unit>({ citation ->
        latestCitedIndex(citation)?.let { index -> followingState.value = false; scope.launch { list.animateScrollToItem(index) } }
    })
    // MCP sign-in scoped to this conversation: the read-only inspector never signs in, and the sheet shows only where it was opened.
    val appMcpSignIn = LocalMcpSignIn.current
    val mcpSignIn = remember(appMcpSignIn, readOnly, draft == null, state.selectedThreadId) {
        appMcpSignIn.forConversation(state.selectedThreadId?.takeIf { draft == null && !readOnly })
    }
    val providerSubagentLive = remember(providerSubagent, activityKey, messageKey) {
        providerSubagent && hasActiveProviderSubagentWork(state.activities, state.messages)
    }
    val providerSubagentWorking = providerSubagent && (
        providerSubagentLive ||
            threadIndicator(thread, state.connection).kind == "working"
        )
    val isComposerCollapsed: () -> Boolean
    val autoHideConnection: ComposerAutoHideConnection?
    val keyboardDismissConnection: NestedScrollConnection?
    if (!isWatchMode) {
        val focusManager = LocalFocusManager.current
        val conversationKeyboard = LocalSoftwareKeyboardController.current
        val density = LocalDensity.current
        val imeInsets = WindowInsets.ime
        val dismissKeyboardThresholdPx = with(density) { 36.dp.toPx() }
        val controller = autoHideController!!
        val canAutoHide = canAutoHideComposer(
            isDraft = draft != null,
            hasEntries = entries.isNotEmpty(),
            hasRequests = state.requests.isNotEmpty(),
            hasQueued = state.queuedMessages.isNotEmpty() || state.queueHeld,
            waiting = submitted != null,
            readOnly = readOnlyNotice != null || providerSubagent || (thread != null && (thread.archived || thread.archivedAt != null)),
            handoffClosesComposer = selectedHandoff?.closesComposer == true,
        )
        val latestCanAutoHide by rememberUpdatedState(canAutoHide)
        isComposerCollapsed = remember(controller) { { controller.collapsed && latestCanAutoHide } }
        LaunchedEffect(canAutoHide) { if (!canAutoHide) controller.reset() }
        LaunchedEffect(citingMessageId) { if (citingMessageId != null) controller.reset() }
        LaunchedEffect(controller) {
            snapshotFlow { controller.collapsed && latestCanAutoHide }
                .distinctUntilChanged()
                .collect { collapsedNow ->
                    if (collapsedNow) {
                        pendingComposerFocus = false
                        focusManager.clearFocus()
                        conversationKeyboard?.hide()
                    }
                }
        }
        autoHideConnection = remember(density, controller) {
            ComposerAutoHideConnection(
                collapseThresholdPx = with(density) { COMPOSER_AUTO_HIDE_COLLAPSE_DP.toPx() },
                expandThresholdPx = with(density) { COMPOSER_AUTO_HIDE_EXPAND_DP.toPx() },
                canCollapse = { latestCanAutoHide },
                controller = controller,
            )
        }
        keyboardDismissConnection = remember(density, imeInsets, focusManager, conversationKeyboard, dismissKeyboardThresholdPx) {
            object : NestedScrollConnection {
                private var accumulatedDownPx = 0f

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    val dy = consumed.y + available.y
                    if (dy > 0f) {
                        accumulatedDownPx += dy
                        if (accumulatedDownPx >= dismissKeyboardThresholdPx) {
                            accumulatedDownPx = 0f
                            if (imeInsets.getBottom(density) > 0) {
                                conversationKeyboard?.hide()
                                focusManager.clearFocus()
                            }
                        }
                    } else if (dy < 0f) {
                        accumulatedDownPx = 0f
                    }
                    return Offset.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    accumulatedDownPx = 0f
                    return Velocity.Zero
                }
            }
        }
    } else {
        isComposerCollapsed = AlwaysFalse
        autoHideConnection = null
        keyboardDismissConnection = null
    }
    val extras = LocalConversationExtras.current
    val findUi = remember(currentEnvId, composerKey) { ConversationFindUiState() }
    val exportMarkdownAction = rememberConversationExportAction(
        enabled = !deferSlideTimeline && draft == null && state.messages.isNotEmpty(),
        state = state,
        thread = thread,
    )
    ConversationCommandBridgeHost(
        enabled = !readOnly && !isWatchMode && draft == null,
        canFind = state.messages.isNotEmpty(),
        canExportMarkdown = exportMarkdownAction != null,
        findUi = findUi,
        onExportMarkdown = { exportMarkdownAction?.invoke() },
    )
    val activeThreadId = if (draft == null) state.selectedThreadId else null
    var headerIconEditorOpen by rememberSaveable(currentEnvId, activeThreadId) { mutableStateOf(false) }
    // The count also determines which header actions fit. Keep it stable throughout the slide.
    val artifactGroups = rememberThreadArtifactGroups(draft == null, state.environment?.id, activeThreadId, state.messages)
    val artifactCount = remember(artifactGroups) { artifactGroups.sumOf { it.files.size } }
    val hasChangeHistory = draft == null && !readOnly && rememberHasFileEdits(state)
    val hasLibrary = draft == null && (artifactCount > 0 || hasChangeHistory)
    var libraryPage by (threadLibrary ?: rememberSaveable(currentEnvId, activeThreadId) { mutableStateOf<ThreadLibraryPage?>(null) })
    var rewindMessage by remember(currentEnvId, composerKey) { mutableStateOf<ConversationMessage?>(null) }
    var rewindTarget by remember(currentEnvId, composerKey) { mutableStateOf<RollbackTarget?>(null) }
    val rewindableIds = remember(messageKey, state.checkpoints, state.runs, extras.resolveRewindableMessageIds, extras.rewindableMessageIds) {
        extras.resolveRewindableMessageIds?.invoke() ?: extras.rewindableMessageIds
    }
    val canRewindNow = !readOnly && draft == null && canSend && state.activeRunId == null && extras.onRollbackCheckpoint != null
    val canRewind = !readOnly && draft == null && !state.busy &&
        (steadyWrite || (conversationSyncingNow && state.canWriteThreads)) &&
        state.connection == ConnectionStatus.Connected && !selectedHandoff.closesComposer && threadError == null &&
        state.activeRunId == null && extras.onRollbackCheckpoint != null
    val latestCanRewindNow by rememberUpdatedState(canRewindNow)
    val latestResolveRollbackTarget by rememberUpdatedState(extras.resolveRollbackTarget)
    val latestOnRequestRewind by rememberUpdatedState<(ConversationMessage) -> Unit>({ message ->
        if (latestCanRewindNow) {
            val resolved = latestResolveRollbackTarget?.invoke(message)
            if (resolved != null) {
                rewindMessage = message
                rewindTarget = resolved
            }
        }
    })
    val hasActionablePlan = thread != null && thread.hasActionableProposedPlan
    val proposedPlanUi = remember(readOnly, draft, hasActionablePlan, canSend, state.activeRunId, extras.onApproveProposedPlan) {
        ProposedPlanUi(
            actionable = !readOnly && draft == null && hasActionablePlan && canSend && state.activeRunId == null && extras.onApproveProposedPlan != null,
            busy = state.busy || submitted != null,
            onApprove = { planId, markdown -> extras.onApproveProposedPlan?.invoke(planId, markdown) },
            onRevise = if (!readOnly && draft == null && canSend) ({ resetAutoHide(); pendingComposerFocus = true }) else null,
        )
    }
    var forkingRunId by remember(state.selectedThreadId) { mutableStateOf<String?>(null) }
    val threadArchived = thread != null && (thread.archived || thread.archivedAt != null)
    val canForkAssistantNow = !readOnly && !providerSubagent && draft == null && thread != null && thread.deletedAt == null && !threadArchived &&
        state.canWrite && state.connection == ConnectionStatus.Connected && !state.busy && extras.onForkThread != null
    val canForkAssistant = !readOnly && !providerSubagent && draft == null && thread != null && thread.deletedAt == null && !threadArchived &&
        (steadyWrite || (conversationSyncingNow && state.canWriteThreads)) &&
        state.connection == ConnectionStatus.Connected && !state.busy && extras.onForkThread != null
    val latestCanForkAssistantNow by rememberUpdatedState(canForkAssistantNow)
    val latestOnForkThread by rememberUpdatedState(extras.onForkThread)
    val latestOnForkFromRun by rememberUpdatedState<(String) -> Unit>({ runId ->
        if (latestCanForkAssistantNow && forkingRunId == null) {
            val fork = latestOnForkThread
            if (fork != null) {
                forkingRunId = runId
                scope.launch {
                    try {
                        fork(runId)
                    } finally {
                        if (forkingRunId == runId) forkingRunId = null
                    }
                }
            }
        }
    })
    val conversationTitle = resolveConversationTitleText(draft != null, thread)
    val conversationWorking = conversationIsWorking(state.activeRunId, providerStartingUi, compactionUi.isCompacting, providerSubagentLive)
    val trailingTurnWorking = conversationWorking || backgroundWork != null || state.backgroundWork.isNotEmpty() ||
        (roster?.liveCount ?: 0) > 0 || state.requests.isNotEmpty()
    // Settled turns that outlive into background commands / PR monitors must still surface their deliverable cards immediately.
    val trailingArtifactTurnActive = conversationWorking || state.requests.isNotEmpty()
    val drawsInlineArtifacts = fileDownloadUi.imageLoader != null
    val assistantArtifactMemo = slotState?.assistantTurnArtifactMemo ?: remember(currentEnvId, composerKey) { AssistantTurnArtifactMemo() }
    val assistantTurnArtifacts = remember(
        assistantArtifactMemo,
        deferSlideTimeline,
        messageKey,
        trailingArtifactTurnActive,
        state.activeRunId,
        state.runs,
        drawsInlineArtifacts,
    ) {
        assistantArtifactMemo.resolve(
            messages = rowMessages,
            trailingTurnWorking = trailingArtifactTurnActive,
            activeRunId = state.activeRunId,
            runs = state.runs,
            drawsInline = drawsInlineArtifacts,
        )
    }
    val trailingArtifactAnchorId = if (assistantTurnArtifacts.isEmpty()) null else remember(messageKey, assistantTurnArtifacts) {
        state.messages.lastOrNull { it.role == "assistant" && assistantTurnArtifacts[it.id]?.isNotEmpty() == true }?.id
    }
    val trailingArtifactFileCount = trailingArtifactAnchorId?.let { assistantTurnArtifacts[it]?.size } ?: 0
    val artifactFollowMounted = remember(currentEnvId, composerKey) { booleanArrayOf(false) }
    remember(currentEnvId, composerKey, trailingArtifactAnchorId, trailingArtifactFileCount) {
        if (!artifactFollowMounted[0]) {
            artifactFollowMounted[0] = true
        } else if (!deferLazyMount && trailingArtifactFileCount > 0 && followingState.value && !showJumpToLatest && !awaitingRows[0]) {
            autoFollowSignals.trySend(Unit)
        }
        Unit
    }
    val conversationStartingLabel = resolveStartingLabelText(compactionUi.isCompacting, providerStartingUi)
    val sharedAnimations = rememberSharedConversationAnimations(
        isWatchMode = isWatchMode,
        hasActiveSpinners = hasActiveConversationSpinners(isWatchMode, conversationWorking, streaming, historyRow, roster, backgroundWork != null) || forkingRunId != null,
        shimmerActive = conversationWorking || streaming,
        pulseActive = trailingTurnWorking || streaming,
    )
    // The layout follows the width of the pane this conversation is given, never the window: a pane under 600dp is the phone UI.
    // Subtract the docked trailing sidebar width so timeline padding and ReadingDock align with the real reading column.
    val chatWidth = com.tajchert.trefoil.ui.settings.LocalClientAppearance.current.chatWidth
    val reservedTrailingWidth = if (!isWatchMode && trailingSidebar != null) com.tajchert.trefoil.ui.shell.ThreadContextSidebarWidth else 0.dp
    val entranceArmedRef = remember(currentEnvId, composerKey) { booleanArrayOf(false) }
    val entranceArmedProvider = remember(entranceArmedRef) { { entranceArmedRef[0] } }
    SideEffect {
        if (!deferLazyMount && !deferSlideTimeline) {
            entranceArmedRef[0] = true
        }
    }
    val headerContextModelLabel: String? = remember(state.selectedModel, state.models) {
        state.selectedModel?.let { sel -> catalogModel(sel, state.models)?.label ?: sel.label.ifBlank { sel.model } }
    }
    val parentFileLinks = LocalFileLinks.current
    val fileLinksUseLocal = !deferSlideTimeline && !readOnly && draft == null &&
        (onOpenFileDiff != null || onOpenWorkspaceFile != null)
    val fileLinksHasParent = parentFileLinks != null && !fileLinksUseLocal
    val fileLinksProject = remember(fileLinksUseLocal, state.projects, state.archived.projects, draft?.projectId, thread?.projectId) {
        if (fileLinksUseLocal) state.findProject(draft?.projectId ?: thread?.projectId) else null
    }
    val fileLinksWorkspaceCwd = remember(fileLinksUseLocal, thread, fileLinksProject, state.projects, state.threads, activeThreadId, draft) {
        if (!fileLinksUseLocal) null
        else thread?.workspaceCwd(fileLinksProject)?.takeIf { it.isNotBlank() }
            ?: activeWorkspaceCwd(state, draft).takeIf { it.isNotBlank() }
    }
    val fileLinksHasViewer = onOpenWorkspaceFile != null
    val fileLinksCheckpoints = if (fileLinksUseLocal && !fileLinksHasViewer) state.checkpoints else emptyList()
    val hostPreviewLinks = rememberConversationFileLinks(
        workspace = null,
        ui = fileDownloadUi,
        environment = state.environment,
        threadId = activeThreadId,
        enabled = !readOnly,
    )
    val fileLinksHostPreviewEnabled = !readOnly &&
        currentEnvId != null &&
        activeThreadId != null &&
        fileDownloadUi.previewHostText != null &&
        currentEnvId == fileDownloadUi.environmentId &&
        activeThreadId == fileDownloadUi.threadId
    val commandOutputs = if (draft == null) state.commandOutputConversation() else null
    ConversationViewportContainer(
        isWatchMode = isWatchMode,
        chatWidth = chatWidth,
        reservedTrailingWidth = reservedTrailingWidth,
    ) { layout, availableWidthDp ->
        val compactHeight = LocalCompactHeight.current
        CompositionLocalProvider(
            LocalFileDownloadUi provides fileDownloadUi,
            LocalContentColor provides c.text,
            LocalConversationLayout provides layout,
            LocalMcpSignIn provides mcpSignIn,
            LocalProposedPlanUi provides proposedPlanUi,
            LocalActiveThreadSearchHighlight provides findUi.highlight,
            LocalSharedWorkingSpinnerAngle provides sharedAnimations.spinnerAngle,
            LocalSharedLiveStatusShimmerProgress provides sharedAnimations.shimmerProgress,
            LocalSharedWorkingPulse provides sharedAnimations.workingPulse,
        ) {
            ConversationRewindHost(
                message = rewindMessage,
                target = rewindTarget,
                currentDraft = { textHolder.text },
                onDismiss = { rewindTarget = null; rewindMessage = null },
                onRestored = { restored ->
                    editText(restored)
                    resetAutoHide()
                    pendingComposerFocus = true
                    rewindTarget = null
                    rewindMessage = null
                },
            )
            val citedMessage = citingMessageId?.let { id -> state.messages.find { it.id == id && it.role == "assistant" && !it.streaming } }
            if (citedMessage != null && citeEnvironment != null && citeThread != null) {
                CiteSheet(remember(citedMessage.text, fileDownloadUi.imageLoader != null) { renderedAssistantText(blankCodexQuestionFences(citedMessage.text), fileDownloadUi.imageLoader != null) }, { citingMessageId = null }) { selector, comment ->
                    val citation = AssistantCitation(citeEnvironment, citeThread, citedMessage.id, selector.text, selector.start.toLong(), selector.end.toLong(), selector.prefix, selector.suffix, comment)
                    appendCitationToComposer(
                        citation = citation,
                        textHolder = textHolder,
                        edited = edited,
                        composerDrafts = composerDrafts,
                        editorKey = editorKey,
                        editText = { editText(it) },
                        onAdded = { citingMessageId = null },
                    )
                }
            }
            if (headerIconEditorOpen && activeThreadId != null) {
                ThreadIconEditorDialog(
                    environmentId = state.environment?.id,
                    threadId = activeThreadId,
                    threadTitle = thread?.title?.ifBlank { tr("Untitled conversation", "无标题对话") } ?: tr("Conversation", "对话"),
                    fallbackProjectTitle = project?.title ?: thread?.title.orEmpty(),
                    onDismiss = { headerIconEditorOpen = false },
                )
            }
            val page = libraryPage
            if (page != null && hasLibrary) {
                val changes = com.tajchert.trefoil.ui.diff.LocalChangesEntry.current
                ThreadArtifactsSheet(
                    groups = artifactGroups,
                    page = page,
                    onPageChange = { libraryPage = it },
                    onDismiss = { libraryPage = null },
                    onSwitchToFiles = if (onOpenFiles != null) ({
                        libraryPage = null
                        onOpenFiles()
                    }) else null,
                    changeHistory = if (hasChangeHistory) ({
                        ThreadChangeHistory(state, changes, onOpenFileDiff, canLoadActivity, onLoadActivity) { libraryPage = null }
                    }) else null,
                )
            }
            ConversationChromeScaffold(
                watchChrome = watchChrome,
                title = conversationTitle,
                working = conversationWorking,
                startingLabel = conversationStartingLabel,
                forceShowBottomDock = entries.isEmpty() && !conversationSyncingNow,
                trailingSidebar = if (isWatchMode) null else trailingSidebar,
                phoneHeader = if (isWatchMode) EmptyPhoneHeader else ({
                    val headerScrim = remember(c.bg, c.hasBackdrop) {
                        if (c.hasBackdrop) {
                            Brush.verticalGradient(
                                0f to c.bg.copy(alpha = 0.72f),
                                0.72f to c.bg.copy(alpha = 0.36f),
                                1f to Color.Transparent,
                            )
                        } else {
                            Brush.verticalGradient(
                                0f to c.bg,
                                0.72f to c.bg.copy(alpha = 0.86f),
                                1f to Color.Transparent,
                            )
                        }
                    }
                    Column(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().background(headerScrim)) {
                            ConversationHeader(
                                title = conversationTitle,
                                projectTitle = project?.title,
                                branch = thread?.branch?.takeIf { it.isNotBlank() },
                                working = conversationWorking,
                                workStartedAt = workStartedAt,
                                startingLabel = conversationStartingLabel,
                                syncing = headerSyncing,
                                syncLabel = headerSyncLabel,
                                onBack = onBack,
                                actions = actions,
                                headerQuickActions = if (draft == null) headerQuickActions else headerQuickActions.filter { it.id == "fullscreen" },
                                moreMenuItems = moreMenuItems,
                                isDraft = draft != null,
                                artifactCount = artifactCount,
                                onOpenArtifacts = if (hasLibrary) ({
                                    libraryPage = if (artifactCount > 0) ThreadLibraryPage.Deliverables else ThreadLibraryPage.Changes
                                }) else null,
                                onOpenFiles = if (draft == null) onOpenFiles else null,
                                onToggleFind = if (draft == null && state.messages.isNotEmpty()) findUi::toggle else null,
                                findOpen = findUi.open,
                                onExportMarkdown = exportMarkdownAction,
                                subtitle = subtitle,
                                subtitleDriver = resolveHeaderSubtitleDriver(thread, state.providers),
                                otherNeedsYou = otherNeedsYou,
                                navigationIcon = navigationIcon,
                                compact = compactHeight,
                                environmentId = state.environment?.id,
                                threadId = activeThreadId,
                                onClickIcon = if (activeThreadId != null && !readOnly) ({ headerIconEditorOpen = true }) else null,
                                availableWidth = availableWidthDp.dp,
                                contextUsage = if (draft == null) state.contextWindow else null,
                                canCompactContext = !readOnly && contextWindowCompactAvailable(
                                    state = state,
                                    draft = draft,
                                    waiting = submitted != null,
                                    compacting = compactionUi.isCompacting,
                                ),
                                compactingContext = compactionUi.isCompacting,
                                onCompactContext = if (!readOnly && draft == null) ({ submit("/compact", null, false) }) else null,
                                contextModelLabel = headerContextModelLabel,
                            )
                            // The header overlays the timeline. Keep sync changes out of both
                            // the measured bottom dock and the shared title's width.
                            Box(Modifier.fillMaxWidth().heightIn(min = 16.dp)) {
                                if (headerSyncing) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            headerSyncLabel,
                                            modifier = Modifier.testTag("conversation-header-syncing"),
                                            color = c.accent,
                                            style = TrefoilType.meta.copy(fontSize = 11.sp, lineHeight = 14.sp),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Md3WavyLinearProgressIndicator(
                                            Modifier.weight(1f).testTag("conversation-syncing-bar"),
                                            color = c.accent,
                                            trackColor = c.s2,
                                            height = 5.dp,
                                        )
                                    }
                                }
                            }
                        }
                        ConversationTimelineFindBar(
                            findUi = findUi,
                            threadId = state.selectedThreadId,
                            messages = state.messages,
                            shown = shown,
                            window = window,
                            liveTurnHeaderIndex = liveTurn.headerIndex,
                            history = history,
                            list = list,
                            followingState = followingState,
                            onExpandLocalWindow = onLoadEarlier,
                            onLoadEarlierHistory = latestLoadHistory,
                        )
                        if (threadError != null && entries.isNotEmpty()) {
                            ThreadRetryBanner(threadError, "thread-error", { onRetryThread?.invoke() })
                        }
                    }
                }),
                timeline = { frameModifier ->
                val parentRotaryDelta = LocalWatchRotaryDelta.current
                val timelineRotaryDelta: ((Float) -> Unit)? = if (isWatchMode) {
                    val latestNearBottom by rememberUpdatedState(nearBottom)
                    val latestFollowingState by rememberUpdatedState(followingState)
                    remember(parentRotaryDelta) {
                        { dy: Float ->
                            parentRotaryDelta?.invoke(dy)
                            if (dy < 0f) {
                                latestFollowingState.value = false
                            } else if (dy > 0f && latestNearBottom) {
                                latestFollowingState.value = true
                            }
                        }
                    }
                } else parentRotaryDelta
                CompositionLocalProvider(
                    LocalUriHandler provides timelineUriHandler,
                    LocalWatchRotaryDelta provides timelineRotaryDelta,
                ) { Box(frameModifier) {
                    // Wide: the list spans the pane (scrolling and the scrollbar work anywhere) and centres the reading column with its side padding.
                    val sidePadding = if (isWatchMode) (if (watchEnv.isRound) 18.dp else 10.dp) else if (layout.wide) layout.contentPadding.dp else 16.dp
                    val listModifier = if (isWatchMode) {
                        Modifier.fillMaxSize().nestedScroll(userScrollFollowConnection).then(watchEnv.rotaryScroll(list))
                    } else {
                        val withKeyboardDismiss = keyboardDismissConnection?.let {
                            Modifier.fillMaxSize().nestedScroll(userScrollFollowConnection).nestedScroll(it)
                        } ?: Modifier.fillMaxSize().nestedScroll(userScrollFollowConnection)
                        autoHideConnection?.let { withKeyboardDismiss.nestedScroll(it) } ?: withKeyboardDismiss
                    }
                    val imeOpening = if (isWatchMode) null else com.tajchert.trefoil.ui.platform.rememberImeOpening()
                    val keyboardViewport = if (useWarmTimelinePool) Modifier else remember(list, followingState, imeOpening) {
                        if (imeOpening == null) Modifier else Modifier.followOpeningKeyboard(
                            opening = imeOpening,
                            pinned = {
                                followingState.value && !list.isScrollInProgress &&
                                    Snapshot.withoutReadObservation { list.canScrollBackward && !list.canScrollForward }
                            },
                            onSettleShrink = { shrinkPx -> alignLazyListToShrinkBottom(list, shrinkPx) },
                        )
                    }
                    val listTopPad = if (isWatchMode) (if (watchEnv.isRound) 34.dp else 26.dp) else (if (compactHeight) 60.dp else 72.dp) + (if (threadError != null && entries.isNotEmpty()) 48.dp else 0.dp)
                    val listBottomPad = if (isWatchMode) (if (watchEnv.isRound) 64.dp else 56.dp) else 18.dp
                    val unifiedLiveStatus = remember(
                        compactionUi.isCompacting,
                        turnEnded,
                        state.requests.isNotEmpty(),
                        state.activeRunId,
                        streaming,
                        providerStartingUi,
                        sendStarting,
                        uploadingAttachmentStatusLabel,
                        entriesKey,
                        liveTurn.thinkingLabel,
                        providerSubagent,
                    ) {
                        resolveConversationLiveStatus(
                            compacting = compactionUi.isCompacting,
                            turnEnded = turnEnded,
                            hasRequests = state.requests.isNotEmpty(),
                            activeRunId = state.activeRunId,
                            streaming = streaming,
                            providerStartingUi = providerStartingUi,
                            entries = entries,
                            thinkingLabel = liveTurn.thinkingLabel,
                            providerSubagent = providerSubagent,
                            uploadingAttachmentsLabel = uploadingAttachmentStatusLabel,
                            sendStarting = sendStarting,
                        )
                    }
                    val userDeliveryStatusMemo = slotState?.userMessageDeliveryStatusMemo ?: remember(currentEnvId, composerKey) { UserMessageDeliveryStatusMemo() }
                    val userDeliveryStatuses = remember(deferSlideTimeline, userDeliveryStatusMemo, messageKey, state.runs, state.activeRunId, activityKey) {
                        val actScope = if (deferSlideTimeline && state.activities.size > 32) {
                            state.activities.subList(state.activities.size - 32, state.activities.size)
                        } else {
                            state.activities
                        }
                        userDeliveryStatusMemo.resolve(
                            messages = rowMessages,
                            runs = state.runs,
                            activeRunId = state.activeRunId,
                            activities = actScope,
                        )
                    }
                    val threadShareTitle = remember(thread) { threadTitleOf(thread) }
                    val optimisticStartsTurn = optimisticMessage != null && effectiveOptimisticStartsTurn
                    val preallocateWorkingHeader = (optimisticStartsTurn || (sendStarting && sendStartingBridge.startsTurn)) &&
                        !uploadingSubmittedAttachments &&
                        state.activeRunId == null &&
                        !compactionUi.isCompacting &&
                        draft == null
                    val headerAt = remember(liveTurn.headerIndex, window.hiddenCount, shown.size, optimisticStartsTurn, preallocateWorkingHeader) {
                        if (preallocateWorkingHeader) {
                            // Hold WorkingTurnHeader continuously across the gap between `sendAccepted` clearing
                            // `optimisticMessage` and `activeRunId` arriving so the list never dips or remounts.
                            shown.size
                        } else {
                            liveTurn.headerIndex?.let { idx ->
                                if (optimisticStartsTurn) shown.size else (idx - window.hiddenCount).coerceIn(0, shown.size)
                            }
                        }
                    }
                    val shownBeforeMemo = slotState?.shownBeforeSliceMemo ?: remember(currentEnvId, composerKey) { TimelineSliceMemo() }
                    val shownBefore = remember(shownBeforeMemo, shown, headerAt) {
                        shownBeforeMemo.slice(shown, 0, headerAt ?: shown.size)
                    }
                    val shownAfterMemo = slotState?.shownAfterSliceMemo ?: remember(currentEnvId, composerKey) { TimelineSliceMemo() }
                    val shownAfter = remember(shownAfterMemo, shown, headerAt) {
                        if (headerAt == null) emptyList() else shownAfterMemo.slice(shown, headerAt, shown.size)
                    }
                    val beforeSpacingsMemo = slotState?.beforeTopSpacingsMemo ?: remember(currentEnvId, composerKey) { TimelineTopSpacingsMemo() }
                    val afterSpacingsMemo = slotState?.afterTopSpacingsMemo ?: remember(currentEnvId, composerKey) { TimelineTopSpacingsMemo() }
                    val beforeSpacings = remember(beforeSpacingsMemo, shownBefore) {
                        beforeSpacingsMemo.resolve(shownBefore)
                    }
                    val afterSpacings = remember(afterSpacingsMemo, shownAfter) {
                        afterSpacingsMemo.resolve(shownAfter)
                    }
                    val hasVisibleBefore = remember(shownBefore) { shownBefore.any { !it.isInvisibleEmptyWorkGroup() } }
                    val hasVisibleAfter = remember(shownAfter) { shownAfter.any { !it.isInvisibleEmptyWorkGroup() } }
                    val hasVisibleEntries = hasVisibleBefore || hasVisibleAfter
                    val trailingLiveGroupKey = remember(shownBefore, shownAfter, state.activeRunId, turnEnded, providerSubagent, providerSubagentWorking) {
                        if (turnEnded) null
                        else {
                            val lastVisible = shownAfter.lastOrNull { !it.isInvisibleEmptyWorkGroup() }
                                ?: shownBefore.lastOrNull { !it.isInvisibleEmptyWorkGroup() }
                            val act = lastVisible as? ConversationEntry.Activities
                            if (act != null && !act.isSubagentGroup && isWorkGroupLive(state.activeRunId, act.activities, providerSubagent, providerSubagentWorking)) {
                                act.key
                            } else {
                                null
                            }
                        }
                    }
                    val showStreamingIndicator = unifiedLiveStatus == null
                    val canInteractRequests = !readOnly && rawState.canWriteThreads
                    val connectedNow = state.connection == ConnectionStatus.Connected
                    val offlineEmptyNow = conversationOfflineEmpty(state, isDraft = draft != null)
                    // Prefer `workingHeaderKey(activeRunId)` (`"run:$activeRunId"`) so the live header hands off
                    // seamlessly into the settled fold's LazyColumn key when the turn ends.
                    val headerKeyBase = if (headerAt != null) {
                        state.activeRunId?.let(::workingHeaderKey) ?: "working-header"
                    } else null
                    val liveThreadScope = "$currentEnvId:$composerKey"
                    val workingHeaderEntranceKey = remember(liveThreadScope, state.activeRunId) {
                        "$liveThreadScope:working-header:${state.activeRunId ?: "pending"}"
                    }
                    val thinkingEntranceKey = remember(liveThreadScope, state.activeRunId) {
                        "$liveThreadScope:thinking:${state.activeRunId ?: "pending"}"
                    }
                    val warmSlots = if (useWarmTimelinePool) remember(currentEnvId) { mutableStateListOf<WarmTimelineSlot>() } else null
                    val warmSeq = if (useWarmTimelinePool) remember(currentEnvId) { longArrayOf(0L) } else null
                    val existingWarmSlot = if (warmSlots != null && draft == null && entries.isNotEmpty() && !deferLazyMount && !deferSlideTimeline) {
                        warmSlots.firstOrNull { it.key == slotMemoryKey }
                    } else null
                    val lastThinkingStatus = remember(currentEnvId, composerKey) { mutableStateOf<LiveStatusSnapshot?>(null) }
                    if (unifiedLiveStatus != null) {
                        lastThinkingStatus.value = unifiedLiveStatus
                    }
                    val thinkingVisibleState = remember(currentEnvId, composerKey) {
                        androidx.compose.animation.core.MutableTransitionState(unifiedLiveStatus != null)
                    }
                    thinkingVisibleState.targetState = unifiedLiveStatus != null
                    val effectiveLastThinkingStatus = if (existingWarmSlot != null) {
                        unifiedLiveStatus ?: existingWarmSlot.lastThinkingStatus.value
                    } else {
                        lastThinkingStatus.value
                    }
                    val showThinkingItem = if (existingWarmSlot != null) {
                        (existingWarmSlot.thinkingVisibleState.currentState || unifiedLiveStatus != null) &&
                            effectiveLastThinkingStatus != null
                    } else {
                        (thinkingVisibleState.currentState || thinkingVisibleState.targetState) &&
                            lastThinkingStatus.value != null
                    }
                    val uniqueKeys = rememberTimelineUniqueKeys(
                        enabled = true,
                        shownBefore = shownBefore,
                        shownAfter = shownAfter,
                        requests = state.requests,
                        headerKeyBase = headerKeyBase,
                        optimisticKeyBase = optimisticMessage?.id,
                        beforeMemoOverride = slotState?.uniqueKeysBeforeMemo,
                        tailMemoOverride = slotState?.uniqueKeysTailMemo,
                    )
                    val hasRequests = state.requests.isNotEmpty()
                    val hasInteractableCard = remember(hasRequests, activityKey) {
                        hasRequests || state.activities.any {
                            it.secretRequest != null || it.linkRequest != null || it.feedbackRequest != null || it.kind == "run_interrupt_request"
                        }
                    }
                    val hasInterruptCard = remember(activityKey) {
                        state.activities.any {
                            it.kind == "run_interrupt_request" && (it.unresponsiveAt != null || it.isRunning)
                        }
                    }
                    val hasWorkEntries = remember(shownBefore, shownAfter) {
                        shownBefore.any { it is ConversationEntry.Work || (it is ConversationEntry.Activities && !it.isSubagentGroup) } ||
                            shownAfter.any { it is ConversationEntry.Work || (it is ConversationEntry.Activities && !it.isSubagentGroup) }
                    }
                    val timelineCallbacks = remember { WarmTimelineCallbacks() }
                    val latestKeepDisplacedAnswers by rememberUpdatedState<() -> Unit>({ keepDisplacedAnswers() })
                    timelineCallbacks.onLoadEarlier = onLoadEarlier
                    timelineCallbacks.onRetryHistory = onRetryHistory
                    timelineCallbacks.onRetryThread = onRetryThread
                    timelineCallbacks.onOpenThread = onOpenThread
                    timelineCallbacks.onOpenAgents = onOpenAgents
                    timelineCallbacks.onRespond = respond
                    timelineCallbacks.onLoadActivity = onLoadActivity
                    timelineCallbacks.onCiteMessage = latestOnCiteMessage
                    timelineCallbacks.canGoToCitation = latestCanGoToCitation
                    timelineCallbacks.onGoToCitation = latestGoToCitation
                    timelineCallbacks.onForkFromRun = latestOnForkFromRun
                    timelineCallbacks.onForkReply = waveBridge.forkReply?.onFork
                    timelineCallbacks.onRequestRewind = latestOnRequestRewind
                    timelineCallbacks.parentFileLinks = parentFileLinks
                    timelineCallbacks.onOpenFileDiff = onOpenFileDiff
                    timelineCallbacks.onOpenWorkspaceFile = onOpenWorkspaceFile
                    timelineCallbacks.hostFileLinks = hostPreviewLinks
                    timelineCallbacks.answerController = answerController
                    timelineCallbacks.answerHandler = answerHandler
                    timelineCallbacks.textHolder = textHolder
                    timelineCallbacks.onKeepDisplacedAnswers = latestKeepDisplacedAnswers
                    timelineCallbacks.entranceTracker = entranceTracker
                    timelineCallbacks.handoff = handoff
                    timelineCallbacks.keyboardDismissConnection = keyboardDismissConnection
                    timelineCallbacks.autoHideConnection = autoHideConnection
                    timelineCallbacks.imeOpening = imeOpening
                    val streamingSlot = if (useWarmTimelinePool) slotMemoryKey else null
                    val timelineRender = WarmTimelineRenderState(
                        threadId = state.selectedThreadId,
                        entriesEmpty = entries.isEmpty(),
                        shownBefore = rememberTimelineRows(shownBefore, streamingSlot),
                        shownAfter = rememberTimelineRows(shownAfter, streamingSlot),
                        beforeSpacings = beforeSpacings,
                        afterSpacings = afterSpacings,
                        uniqueKeys = uniqueKeys,
                        metadataIds = metadataIds,
                        userDeliveryStatuses = userDeliveryStatuses,
                        assistantTurnArtifacts = assistantTurnArtifacts,
                        liveTurn = liveTurn,
                        hasEarlier = window.hasEarlier,
                        historyRow = historyRow,
                        historyMessage = history.message,
                        trailingLiveGroupKey = trailingLiveGroupKey,
                        hasVisibleBefore = hasVisibleBefore,
                        hasVisibleAfter = hasVisibleAfter,
                        hasVisibleEntries = hasVisibleEntries,
                        showStreamingIndicator = showStreamingIndicator,
                        connectedWhenNeeded = if (hasInterruptCard && canInteractRequests) connectedNow else true,
                        offlineEmptyWhenEmpty = entries.isEmpty() && offlineEmptyNow,
                        syncingEmptyWhenEmpty = entries.isEmpty() && conversationSyncingNow,
                        syncingLabelWhenEmpty = if (entries.isEmpty() && conversationSyncingNow) conversationSyncLabelNow else "",
                        threadError = threadError,
                        optimisticMessage = optimisticMessage,
                        optimisticMessageId = optimisticMessageId,
                        optimisticStartsTurn = effectiveOptimisticStartsTurn,
                        optimisticDeliveryStatus = optimisticDeliveryStatus,
                        providerStartingUi = providerStartingUi,
                        unifiedLiveStatus = unifiedLiveStatus,
                        lastThinkingStatusValue = effectiveLastThinkingStatus,
                        showThinkingItem = showThinkingItem,
                        workingHeaderEntranceKey = workingHeaderEntranceKey,
                        thinkingEntranceKey = thinkingEntranceKey,
                        headerAt = headerAt,
                        headerKeyBase = headerKeyBase,
                        turnStartedAt = turnStartedAt,
                        list = list,
                        followingState = followingState,
                        sidePadding = sidePadding,
                        listTopPad = listTopPad,
                        listBottomPad = listBottomPad,
                        isWatchMode = isWatchMode,
                        readOnly = readOnly,
                        reducedMotion = reducedMotion,
                        threadShareTitle = threadShareTitle,
                        draft = draft,
                        project = project,
                        activeRunId = state.activeRunId,
                        runs = state.runs,
                        requests = state.requests,
                        models = state.models,
                        effectiveAgents = effectiveAgents,
                        backgroundWork = backgroundWork,
                        backgroundWorkLive = if (backgroundWork == null) false else state.canRead && connectedNow,
                        compactionNeedsSyntheticDivider = compactionUi.needsSyntheticDivider,
                        lastMessageId = lastMessageId,
                        activeRunStartOrdinal = activeRunStartOrdinal,
                        turnEnded = turnEnded,
                        streaming = streaming,
                        providerSubagent = providerSubagent,
                        entranceSnapshot = entranceSnapshot,
                        forkReplyMessageId = waveBridge.forkReply?.messageId,
                        forkReplyEnabled = waveBridge.forkReply?.enabled ?: false,
                        forkReplyInFlight = waveBridge.forkReply?.inFlight ?: false,
                        canCite = canCite,
                        canForkFromRun = canForkAssistant,
                        forkBusyRunId = forkingRunId,
                        canRewind = canRewind,
                        rewindableIds = rewindableIds,
                        sideChats = sideChats,
                        hasOpenThread = onOpenThread != null,
                        fileLinksUseLocal = fileLinksUseLocal,
                        fileLinksHasParent = fileLinksHasParent,
                        fileLinksWorkspaceCwd = fileLinksWorkspaceCwd,
                        fileLinksHasViewer = fileLinksHasViewer,
                        fileLinksCheckpoints = fileLinksCheckpoints,
                        artifactEdits = remember(activityKey, state.runs, state.checkpoints, fileLinksWorkspaceCwd, project, thread) {
                            ArtifactEdits(fileLinksWorkspaceCwd ?: thread?.workspaceCwd(project), state.runs, state.checkpoints, state.activities)
                        },
                        fileLinksHostPreviewEnabled = fileLinksHostPreviewEnabled,
                        commandOutputs = commandOutputs,
                        handoffMachineNames = handoff.machineNames,
                        canInteractRequestsWhenPresent = if (hasInteractableCard) canInteractRequests else false,
                        canLoadActivityWhenPresent = if (hasWorkEntries) canLoadActivity else false,
                        canSendWhenRequestsPresent = if (hasRequests) canSend else false,
                        answersPendingWhenRequestsPresent = if (hasRequests) pendingAnswerUi.pendingIds else emptySet(),
                        answerRequestWhenRequestsPresent = if (hasRequests) answerRequest else null,
                    )
                    if (deferLazyMount && slotMemory == null) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(start = sidePadding, end = sidePadding, top = listTopPad, bottom = listBottomPad),
                        ) {
                            if (holdLazyForSyncEmpty) {
                                Column(
                                    Modifier.fillMaxWidth().padding(vertical = 56.dp).testTag("conversation-syncing-empty"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Md3ContainedLoadingIndicator(
                                        containerSize = 48.dp,
                                        indicatorSize = 28.dp,
                                        containerColor = c.accent.copy(alpha = 0.14f),
                                        indicatorColor = c.accent,
                                    )
                                    Text(
                                        if (isWatchMode) conversationSyncLabelNow else tr("Loading conversation history…", "正在加载对话记录…"),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = c.text,
                                    )
                                }
                            }
                        }
                    } else if (useWarmTimelinePool && warmSlots != null && warmSeq != null && slotMemory != null) {
                        val canPoolCurrent = draft == null && entries.isNotEmpty() && !deferLazyMount && !deferSlideTimeline
                        if (canPoolCurrent) {
                            if (existingWarmSlot != null) {
                                existingWarmSlot.lastUsedSeq = ++warmSeq[0]
                                if (existingWarmSlot.thinkingVisibleState.targetState != (unifiedLiveStatus != null)) {
                                    existingWarmSlot.thinkingVisibleState.targetState = unifiedLiveStatus != null
                                }
                                if (unifiedLiveStatus != null && existingWarmSlot.lastThinkingStatus.value != unifiedLiveStatus) {
                                    existingWarmSlot.lastThinkingStatus.value = unifiedLiveStatus
                                }
                                if (existingWarmSlot.renderState.value != timelineRender) {
                                    existingWarmSlot.renderState.value = timelineRender
                                }
                            } else {
                                if (warmSlots.size >= DESKTOP_WARM_TIMELINE_SLOTS) {
                                    val victim = warmSlots.minByOrNull { it.lastUsedSeq }
                                    if (victim != null) {
                                        slotMemory.getOrNull(victim.key)?.let { victimSlot ->
                                            val victimList = victim.renderState.value.list
                                            victimSlot.scrollIndex = victimList.firstVisibleItemIndex
                                            victimSlot.scrollOffset = victimList.firstVisibleItemScrollOffset
                                            victimSlot.hasSavedScroll = true
                                            victimSlot.warmListState = null
                                        }
                                        warmSlots.remove(victim)
                                    }
                                }
                                warmSlots.add(WarmTimelineSlot(slotMemoryKey, ++warmSeq[0], timelineRender))
                            }
                        }
                        Box(Modifier.fillMaxSize()) {
                            warmSlots.forEach { slot ->
                                key(slot.key) {
                                    WarmTimelineSlotHost(
                                        slot = slot,
                                        active = canPoolCurrent && slot.key == slotMemoryKey,
                                        callbacks = timelineCallbacks,
                                    )
                                }
                            }
                            if (!canPoolCurrent) {
                                ConversationTimelineViewportContent(
                                    render = timelineRender,
                                    callbacks = timelineCallbacks,
                                    viewportModifier = keyboardViewport,
                                    listModifier = listModifier,
                                    thinkingVisibleState = thinkingVisibleState,
                                    lastThinkingStatus = lastThinkingStatus,
                                    entranceArmedProvider = entranceArmedProvider,
                                )
                            }
                        }
                    } else {
                        ConversationTimelineViewportContent(
                            render = timelineRender,
                            callbacks = timelineCallbacks,
                            viewportModifier = keyboardViewport,
                            listModifier = listModifier,
                            thinkingVisibleState = thinkingVisibleState,
                            lastThinkingStatus = lastThinkingStatus,
                            entranceArmedProvider = entranceArmedProvider,
                        )
                    }
                    val pillEnter = if (reducedMotion) EnterTransition.None else fadeIn(TfMotion.ComposerStageFloatSpring) +
                        scaleIn(TfMotion.SpatialSpring, initialScale = 0.88f) +
                        slideInVertically(TfMotion.SpatialIntOffsetSpring) { it / 2 }
                    val pillExit = if (reducedMotion) ExitTransition.None else fadeOut(tween(100)) +
                        scaleOut(TfMotion.ComposerStageFloatSpring, targetScale = 0.90f) +
                        slideOutVertically(TfMotion.SpatialIntOffsetSpring) { it / 2 }
                    val floatingBottomPad = if (watchChrome != null) (if (watchEnv.isRound) 46.dp else 40.dp) else 12.dp
                    val floatingPillHeight = if (watchChrome != null) 28.dp else 32.dp
                    FloatingConversationPillRow(
                        showLatest = !deferLazyMount && showJumpToLatest,
                        isWatchMode = isWatchMode,
                        isComposerCollapsed = isComposerCollapsed,
                        reducedMotion = reducedMotion,
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .then(if (watchChrome != null) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) else Modifier)
                            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = floatingBottomPad),
                        latestContent = {
                            AnimatedVisibility(visible = !deferLazyMount && showJumpToLatest, enter = pillEnter, exit = pillExit) {
                                val pendingCardCount = remember(state.activities) { countActionablePendingCards(state.activities) }
                                val latestResetAutoHide by rememberUpdatedState(::resetAutoHide)
                                val jumpToLatest = remember(list, scope, followingState) {
                                    {
                                        followingState.value = true
                                        pendingComposerFocus = false
                                        latestResetAutoHide()
                                        scope.launch {
                                            programmaticScroll[0] = true
                                            try {
                                                val lastIdx = (list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                                list.animateScrollToItem(lastIdx, Int.MAX_VALUE / 2)
                                                val finalIdx = (list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                                if (list.canScrollForward) list.scrollToItem(finalIdx, Int.MAX_VALUE / 2)
                                            } finally {
                                                programmaticScroll[0] = false
                                            }
                                        }
                                        Unit
                                    }
                                }
                                AnimatedContent(
                                    targetState = pendingCardCount > 0,
                                    transitionSpec = {
                                        if (reducedMotion) {
                                            ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                                        } else {
                                            ContentTransform(
                                                targetContentEnter = fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)) + scaleIn(TfMotion.RevealSpring, initialScale = 0.92f),
                                                initialContentExit = fadeOut(tween(100, easing = ComposerEmphasizedAccelerate)),
                                                sizeTransform = null,
                                            )
                                        }
                                    },
                                    label = "floating-latest-pill",
                                ) { needsAction ->
                                    if (needsAction) {
                                        Surface(
                                            modifier = Modifier.tactileSpringPress(pressedScale = 0.94f).testTag("jump-to-latest-pill").focusRing(RoundedCornerShape(16.dp)).handPointer().clip(RoundedCornerShape(16.dp)).clickable(onClick = jumpToLatest),
                                            shape = RoundedCornerShape(16.dp), color = c.amberSoft, contentColor = c.amber, border = BorderStroke(1.dp, c.amber.copy(alpha = 0.55f)), shadowElevation = 2.dp,
                                        ) {
                                            Row(Modifier.height(floatingPillHeight).padding(horizontal = if (watchChrome != null) 10.dp else 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Icon(TfIcons.Lock, null, Modifier.size(13.dp), tint = c.amber)
                                                Text(tr("Action needed", "需要你处理"), style = TrefoilType.meta.copy(color = c.amber))
                                            }
                                        }
                                    } else {
                                        Surface(
                                            modifier = Modifier.tactileSpringPress(pressedScale = 0.94f).testTag("jump-to-latest-pill").focusRing(RoundedCornerShape(16.dp)).handPointer().clip(RoundedCornerShape(16.dp)).clickable(onClick = jumpToLatest),
                                            shape = RoundedCornerShape(16.dp), color = c.s2, contentColor = c.text, border = BorderStroke(1.dp, c.line), shadowElevation = 2.dp,
                                        ) {
                                            Row(Modifier.height(floatingPillHeight).padding(horizontal = if (watchChrome != null) 10.dp else 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Icon(TfIcons.ChevronDown, null, Modifier.size(15.dp)); Text(tr("Latest", "最新"), style = TrefoilType.meta.copy(color = c.text))
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        expandContent = { showExpand ->
                            ExpandComposerPillSlot(
                                visible = showExpand,
                                textHolder = textHolder,
                                placeholder = composerPlaceholder(state, draft != null),
                                enter = pillEnter,
                                exit = pillExit,
                                onExpand = { resetAutoHide(); pendingComposerFocus = true },
                            )
                        },
                    )
                } }
                },
                bottomDock = if (isWatchMode) EmptyBottomDock else ({ _, onDoneAction ->
                // The composer owns its bottom insets: it rides above the keyboard, or above the navigation bar when closed.
                ConversationBottomDock(
                    state = state,
                    rawState = rawState,
                    readOnly = readOnly,
                    readOnlyNotice = readOnlyNotice,
                    readOnlySubagent = readOnlySubagent,
                    draft = draft,
                    thread = thread,
                    mcpSignIn = mcpSignIn,
                    handoff = handoff,
                    selectedHandoff = selectedHandoff,
                    workspace = workspace,
                    dockedTodoList = dockedTodo?.todoList,
                    isComposerCollapsed = isComposerCollapsed,
                    reducedMotion = reducedMotion,
                    providerSubagent = providerSubagent,
                    turnEnded = turnEnded,
                    turnStartedAt = turnStartedAt,
                    effectiveAgents = effectiveAgents,
                    roster = roster,
                    onOpenAgents = onOpenAgents,
                    onOpenThread = onOpenThread,
                    onOpenParent = onOpenParent,
                    sideChats = sideChats,
                    deleteSideChat = deleteSideChat,
                    answerRequest = answerRequest,
                    answerController = answerController,
                    canSend = canSend,
                    answersPending = pendingAnswerUi.pendingIds,
                    answerHandler = answerHandler,
                    textHolder = textHolder,
                    // A local ::editText reference can compare equal across peer switches,
                    // leaving rememberUpdatedState bound to the previous draft holder.
                    editText = { editText(it) },
                    waiting = submitted != null || composerAttachments.uploading,
                    uploadingAttachments = uploadingSubmittedAttachments,
                    awaitingTurnStart = ((optimisticMessage != null && effectiveOptimisticStartsTurn) || sendStarting) && !uploadingSubmittedAttachments && state.activeRunId == null && draft == null,
                    providerStarting = activeRun?.providerStarting == true,
                    stopPending = stopPending,
                    onSetRuntimeMode = onSetRuntimeMode,
                    onSetModel = onSetModel,
                    onSetModelOption = onSetModelOption,
                    onSetModelFavorite = onSetModelFavorite,
                    interrupt = { interrupt(); onDoneAction() },
                    submit = { v, m, mv -> submit(v, m, moveOn = mv).also { if (it) onDoneAction() } },
                    queueOperationKeys = queueOperationKeys,
                    onCancelQueued = onCancelQueued,
                    onSteerQueued = onSteerQueued,
                    onReorderQueued = onReorderQueued,
                    onResumeQueue = onResumeQueue,
                    promptSuggestions = promptSuggestions,
                    sideChat = sideChat,
                    sideNotice = sideNotice,
                    onStartSideChat = { q -> startSideChat(q); onDoneAction() },
                    workspaceHold = workspaceHold,
                    commandUi = commandUi,
                    compacting = compactionUi.isCompacting,
                    pendingAttachments = pendingAttachments,
                    composerAttachments = composerAttachments,
                    attachmentKey = attachmentKey,
                    pendingComposerFocus = pendingComposerFocus,
                    onFocusRequestConsumed = { pendingComposerFocus = false },
                    sendMoveOn = LocalSendMoveOn.current,
                    waveBridge = waveBridge,
                    onDisplacedAnswers = { displaced ->
                        textHolder.displacedAnswers = textHolder.displacedAnswers + displaced
                        keepDisplacedAnswers()
                    },
                    answerDraftFullNotice = answerDraftFullNotice().takeIf { textHolder.displacedAnswers.isNotEmpty() && composerDrafts.loaded },
                )
                }),
            )
        }
    }
}

/** Standalone timeline row for an agent HTML render; the wrapper owns the row's test tag. */
@Composable
private fun ArchivedThreadBottomBar(
    canRestore: Boolean,
    onRestore: () -> Unit,
) {
    val content: @Composable (Modifier) -> Unit = { mod ->
        val c = Tf.colors
        Surface(
            modifier = mod.fillMaxWidth().testTag("archived-thread-readonly-bar"),
            shape = RoundedCornerShape(24.dp),
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(TfIcons.Archive, null, Modifier.size(16.dp), tint = c.muted)
                Text(
                    tr("Archived conversation (read-only)", "此对话已归档（只读）"),
                    style = TrefoilType.meta,
                    color = c.muted,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (canRestore) {
                    Surface(
                        onClick = onRestore,
                        shape = RoundedCornerShape(999.dp),
                        color = c.accentSoft,
                        modifier = Modifier.handPointer(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(TfIcons.Unarchive, null, Modifier.size(14.dp), tint = c.accent)
                            Text(
                                tr("Unarchive", "取消归档"),
                                style = TrefoilType.meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                                color = c.accent,
                            )
                        }
                    }
                }
            }
        }
    }
    if (LocalConversationLayout.current.wide) ReadingDock(top = 4.dp, bottom = 16.dp) { content(Modifier) }
    else content(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp, top = 4.dp))
}

@Composable
private fun ConversationHandoffAndWorkspaceBars(
    state: ClientState,
    readOnly: Boolean,
    readOnlyNotice: String?,
    readOnlySubagent: Boolean,
    thread: ThreadSummary?,
    draft: ThreadDraft?,
    mcpSignIn: McpSignInUi,
    handoff: HandoffUi,
    selectedHandoff: ThreadHandoff?,
    workspace: ThreadWorkspaceUi,
    canWriteThreads: Boolean,
    onOpenThread: ((String) -> Unit)?,
): Boolean {
    mcpSignIn.sheet?.let { McpSignInSheet(it, mcpSignIn) }
    if (readOnlyNotice != null) {
        InspectorReadOnlyBarSlot(
            readOnlyNotice = readOnlyNotice,
            readOnlySubagent = readOnlySubagent,
            thread = thread,
            models = state.models,
            providers = state.providers,
        )
        return true
    }
    val selectedId = state.selectedThreadId
    val envId = state.environment?.id
    val handoffSheetId = handoff.sheetThreadId
    if (handoffSheetId != null && !readOnly && draft == null && handoffSheetId == selectedId) {
        ContinueElsewhereSheet(handoffSheetId, handoff)
    }
    if (selectedHandoff != null && selectedId != null) {
        ThreadHandoffBar(selectedHandoff, selectedId, handoff)
        if (selectedHandoff.closesComposer) return true
    } else if (draft == null) {
        val adoption = handoff.adoption
        if (adoption != null && adoption.threadId == selectedId) AdoptThreadBar(adoption, handoff)
    }
    if (!readOnly && draft == null) {
        val wsSheet = workspace.sheet
        if (wsSheet != null && wsSheet.environmentId == envId && wsSheet.threadId == selectedId) {
            ThreadWorkspaceSheet(state, wsSheet, workspace)
        }
        val wsMissing = workspace.missing
        if (wsMissing != null && wsMissing.environmentId == envId && wsMissing.threadId == selectedId) {
            ReadingDock(phoneHorizontal = 12.dp, top = 4.dp) { MissingWorkspaceCard(wsMissing, workspace) }
        }
    }
    if (!readOnly && draft == null && state.childApprovals.isNotEmpty()) {
        ReadingDock(phoneHorizontal = 12.dp, top = 6.dp) {
            ChildThreadApprovalsDock(
                approvals = state.childApprovals,
                enabled = canWriteThreads && !state.busy,
                onOpenThread = onOpenThread,
            )
        }
    }
    return false
}

@Composable
private fun ConversationDockedTodoBar(
    dockedTodoList: TodoListItem,
    visible: Boolean,
    reducedMotion: Boolean,
    providerSubagent: Boolean,
    onTuck: () -> Unit,
    showTodoWorkTimer: Boolean,
    activeWorkStartedAt: Long?,
    showTodoAgents: Boolean,
    composerAgentsPill: SubagentPill?,
    composerAgentsRunning: Boolean,
    onOpenAgents: (() -> Unit)?,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.zIndex(-1f),
        enter = if (reducedMotion) EnterTransition.None else expandVertically(tween(220, easing = ComposerEmphasizedDecelerate), expandFrom = Alignment.Top) +
            slideInVertically(tween(220, easing = ComposerEmphasizedDecelerate)) { it } +
            fadeIn(tween(160)),
        exit = if (reducedMotion) ExitTransition.None else shrinkVertically(tween(180, easing = ComposerEmphasizedAccelerate), shrinkTowards = Alignment.Top) +
            slideOutVertically(tween(180, easing = ComposerEmphasizedAccelerate)) { it } +
            fadeOut(tween(120)),
    ) {
        ReadingDock(phoneHorizontal = 12.dp, top = 4.dp) {
            DockedTodoProgressBar(
                todoList = dockedTodoList,
                onTuck = if (!providerSubagent) onTuck else null,
                hasBorderPills = showTodoWorkTimer || showTodoAgents,
                borderPills = if (showTodoWorkTimer || showTodoAgents) {
                    {
                        if (showTodoWorkTimer && activeWorkStartedAt != null) {
                            ComposerWorkTimerPill(startedAt = activeWorkStartedAt)
                        }
                        if (showTodoAgents && composerAgentsPill != null && onOpenAgents != null) {
                            ComposerAgentsPill(
                                pill = composerAgentsPill,
                                running = composerAgentsRunning,
                                onClick = onOpenAgents,
                                modifier = Modifier.padding(start = if (showTodoWorkTimer) 6.dp else 0.dp),
                            )
                        }
                    }
                } else null,
            )
        }
    }
}

private fun countActionablePendingCards(activities: List<ToolActivity>): Int = activities.count {
    it.secretRequest?.actionable == true ||
        it.linkRequest?.actionable == true ||
        it.feedbackRequest?.actionable == true
}

@Composable
internal fun HtmlRenderRow(activity: ToolActivity) {
    val reference = activity.htmlRender ?: return
    Box(Modifier.fillMaxWidth().testTag("html-render:${activity.id}")) { HtmlRenderCard(reference, Modifier.fillMaxWidth()) }
}

@Composable
private fun ConversationHeader(
    title: String,
    projectTitle: String?,
    branch: String?,
    working: Boolean,
    workStartedAt: Long?,
    startingLabel: String? = null,
    syncing: Boolean = false,
    syncLabel: String = "",
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
    headerQuickActions: List<HeaderQuickAction> = emptyList(),
    moreMenuItems: (@Composable ColumnScope.(visibleActionIds: Set<String>, close: () -> Unit) -> Unit)? = null,
    isDraft: Boolean = false,
    artifactCount: Int = 0,
    onOpenArtifacts: (() -> Unit)? = null,
    onOpenFiles: (() -> Unit)? = null,
    onToggleFind: (() -> Unit)? = null,
    findOpen: Boolean = false,
    onExportMarkdown: (() -> Unit)? = null,
    subtitle: String? = null,
    subtitleDriver: String? = null,
    otherNeedsYou: Int = 0,
    navigationIcon: (@Composable () -> Unit)? = null,
    compact: Boolean = false,
    environmentId: String? = null,
    threadId: String? = null,
    onClickIcon: (() -> Unit)? = null,
    availableWidth: Dp = Dp.Unspecified,
    contextUsage: ContextWindowUsage? = null,
    canCompactContext: Boolean = false,
    compactingContext: Boolean = false,
    onCompactContext: (() -> Unit)? = null,
    contextModelLabel: String? = null,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val workingEnter = remember(animationsOff) {
        if (animationsOff) EnterTransition.None else fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)) +
            scaleIn(TfMotion.RevealSpring, initialScale = 0.72f) +
            expandHorizontally(TfMotion.SpatialIntSizeSpring, expandFrom = Alignment.Start)
    }
    val workingExit = remember(animationsOff) {
        if (animationsOff) ExitTransition.None else fadeOut(tween(120, easing = ComposerEmphasizedAccelerate)) +
            scaleOut(tween(120, easing = ComposerEmphasizedAccelerate), targetScale = 0.72f) +
            shrinkHorizontally(tween(140, easing = ComposerEmphasizedAccelerate), shrinkTowards = Alignment.Start)
    }
    val leading = onBack != null || navigationIcon != null
    val layout = LocalConversationLayout.current
    val wide = layout.wide
    val pillHeight = if (compact) 36.dp else 40.dp
    val outerRadius = pillHeight / 2f
    val innerRadius = 4.dp
    val pillBg = if (c.hasBackdrop) c.s2.copy(alpha = 0.78f) else c.s2
    val activePillBg = c.accentSoft.copy(alpha = if (c.hasBackdrop) 0.84f else 0.94f)
    val pillBorder = BorderStroke(0.5.dp, c.line.copy(alpha = 0.55f))
    val activePillBorder = BorderStroke(0.5.dp, c.accent.copy(alpha = 0.45f))
    var moreMenuOpen by remember(environmentId, threadId, isDraft) { mutableStateOf(false) }
    var contextSheetOpen by remember(environmentId, threadId, isDraft) { mutableStateOf(false) }
    val showContextRing = !isDraft && contextUsage != null
    LaunchedEffect(showContextRing) {
        if (!showContextRing && contextSheetOpen) contextSheetOpen = false
    }

    val changesOnly = artifactCount == 0 && onOpenArtifacts != null
    val artifactsLabel = if (changesOnly) tr("File changes", "文件修改记录") else tr("Deliverables ($artifactCount)", "本轮产物（$artifactCount）")
    val libraryIcon = if (changesOnly) TfIcons.Changes else TfIcons.Layers
    val filesLabel = tr("Files", "工作区文件")
    val findLabel = tr("Find in thread", "在对话中查找")
    val hasArtifactsAction = !isDraft && onOpenArtifacts != null
    val hasFilesAction = !isDraft && onOpenFiles != null
    val hasFindAction = !isDraft && onToggleFind != null

    // Candidate quick actions ordered by priority (lower number = shown first as header grows wider).
    // On narrow phones (2 total buttons), slot 1 is always Artifacts (if any) else Files, plus the trailing `⋮`.
    val allCandidates = buildList {
        if (hasArtifactsAction) {
            add(
                HeaderQuickAction(
                    id = "artifacts",
                    icon = libraryIcon,
                    label = artifactsLabel,
                    priority = 10,
                    displayOrder = 70,
                    badgeCount = artifactCount.takeIf { it > 0 },
                    testTag = "conversation-artifacts-button",
                    onClick = { onOpenArtifacts?.invoke() },
                ),
            )
            if (hasFilesAction) {
                add(
                    HeaderQuickAction(
                        id = "files",
                        icon = TfIcons.Folder,
                        label = filesLabel,
                        priority = 30,
                        displayOrder = 60,
                        testTag = "conversation-files-button",
                        onClick = { onOpenFiles?.invoke() },
                    ),
                )
            }
        } else if (hasFilesAction) {
            add(
                HeaderQuickAction(
                    id = "files",
                    icon = TfIcons.Layers,
                    label = filesLabel,
                    priority = 10,
                    displayOrder = 60,
                    testTag = "conversation-files-button",
                    onClick = { onOpenFiles?.invoke() },
                ),
            )
        }
        if (hasFindAction) {
            add(
                HeaderQuickAction(
                    id = "find",
                    icon = TfIcons.Search,
                    label = findLabel,
                    priority = 22,
                    displayOrder = 50,
                    active = findOpen,
                    testTag = "conversation-find-button",
                    onClick = { onToggleFind?.invoke() },
                ),
            )
        }
        addAll(if (changesOnly) headerQuickActions.filterNot { it.id == "changes" } else headerQuickActions)
    }

    fun segmentShape(index: Int, total: Int): Shape = when {
        total <= 1 -> CircleShape
        index == 0 -> RoundedCornerShape(
            topStart = outerRadius,
            bottomStart = outerRadius,
            topEnd = innerRadius,
            bottomEnd = innerRadius,
        )
        index == total - 1 -> RoundedCornerShape(
            topStart = innerRadius,
            bottomStart = innerRadius,
            topEnd = outerRadius,
            bottomEnd = outerRadius,
        )
        else -> RoundedCornerShape(innerRadius)
    }

    val headerWidth = when {
        availableWidth != Dp.Unspecified && availableWidth > 0.dp -> availableWidth
        layout.containerWidth > 0f -> layout.containerWidth.dp
        else -> 390.dp
    }
    // Adaptive button budget (including trailing `⋮`): 2 on phones, scaling up to 6 on wide desktop windows.
    val maxTotalButtons = when {
        headerWidth < 460.dp -> 2
        headerWidth < 580.dp -> 3
        headerWidth < 720.dp -> 4
        headerWidth < 880.dp -> 5
        else -> 6
    }
    val maxQuickActions = if (moreMenuItems != null) (maxTotalButtons - 1).coerceAtLeast(0) else 1
    val titleFloor = when {
        headerWidth >= 720.dp -> 240.dp
        headerWidth >= 560.dp -> 180.dp
        wide -> HeaderTitleMinWidth
        headerWidth < 300.dp -> 64.dp
        headerWidth < 340.dp -> 84.dp
        else -> PhoneHeaderTitleMinWidth
    }
    val effectiveHeaderTitleMinWidth = when {
        wide -> HeaderTitleMinWidth
        headerWidth < 300.dp -> 64.dp
        headerWidth < 340.dp -> 84.dp
        else -> PhoneHeaderTitleMinWidth
    }
    val navReserve = if (leading) 54.dp else 4.dp
    val horizontalPad = if (wide) 28.dp else 24.dp
    val moreReserve = if (moreMenuItems != null) pillHeight + 2.dp else 44.dp
    val budgetBeforeContext = (headerWidth - horizontalPad - navReserve - titleFloor - moreReserve).coerceAtLeast(0.dp)
    // On ultra-narrow logical widths (e.g. 360dp @ 1.4x = 257dp), defer ContextRing into the `⋮` overflow menu
    // so the leading Back button and trailing `⋮` button are never clipped off-screen.
    val showContextRingInline = showContextRing && (moreMenuItems == null || budgetBeforeContext >= pillHeight + 2.dp)
    val contextReserve = if (showContextRingInline) pillHeight + 2.dp else 0.dp
    var remainingWidth = (budgetBeforeContext - contextReserve).coerceAtLeast(0.dp)

    val visibleQuickActions = if (moreMenuItems != null) {
        val picked = ArrayList<HeaderQuickAction>(maxQuickActions)
        for (candidate in allCandidates.sortedBy { it.priority }) {
            if (picked.size >= maxQuickActions) break
            val hasBadge = candidate.badgeCount != null || !candidate.badgeText.isNullOrEmpty()
            val estWidth = if (hasBadge) pillHeight + 26.dp + 2.dp else pillHeight + 2.dp
            if (remainingWidth >= estWidth) {
                picked += candidate
                remainingWidth -= estWidth
            } else if (picked.isEmpty() && candidate.priority <= 10 && headerWidth >= 320.dp) {
                picked += candidate
                remainingWidth = (remainingWidth - estWidth).coerceAtLeast(0.dp)
            }
        }
        picked.sortedBy { it.displayOrder }
    } else {
        // Legacy compatibility: keep at most the primary Artifacts/Files left pill when callers use inline `actions`.
        allCandidates.filter { it.priority <= 10 }.take(1)
    }
    val visibleActionIds = visibleQuickActions.mapTo(HashSet()) { it.id }
    if (changesOnly) visibleActionIds.add("changes")

    HeaderLayout(
            Modifier
                .fillMaxWidth()
                .heightIn(min = pillHeight + if (compact) 8.dp else 14.dp)
                .padding(
                    start = if (wide) 14.dp else 12.dp,
                    end = if (wide) 14.dp else 12.dp,
                    top = if (compact) 6.dp else 10.dp,
                    bottom = if (compact) 2.dp else 4.dp,
                ),
            titleMinWidth = effectiveHeaderTitleMinWidth,
            navigation = {
                if (navigationIcon != null) {
                    Surface(
                        shape = CircleShape,
                        color = pillBg,
                        border = pillBorder,
                        modifier = Modifier.height(pillHeight),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            navigationIcon()
                        }
                    }
                } else if (onBack != null) {
                    TfTooltip(backDescription(otherNeedsYou)) {
                        Box(contentAlignment = Alignment.Center) {
                            Surface(
                                modifier = Modifier
                                    .size(pillHeight)
                                    .tactileSpringPress(pressedScale = 0.92f)
                                    .focusRing(CircleShape)
                                    .handPointer()
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClick = onBack),
                                shape = CircleShape,
                                color = pillBg,
                                border = pillBorder,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        TfIcons.ChevronLeft,
                                        backDescription(otherNeedsYou),
                                        Modifier.size(20.dp),
                                        tint = c.text,
                                    )
                                }
                            }
                            if (otherNeedsYou > 0) {
                                Badge(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 4.dp, y = (-4).dp)
                                        .clearAndSetSemantics {},
                                    containerColor = c.amber,
                                    contentColor = c.onAccent,
                                ) {
                                    RollingNumericText(if (otherNeedsYou > 9) "9+" else otherNeedsYou.toString())
                                }
                            }
                        }
                    }
                }
            },
            title = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = if (leading) 10.dp else 4.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title,
                        modifier = Modifier.weight(1f, fill = false).travelWithThread(environmentId, threadId.takeUnless { isDraft }),
                        style = TrefoilType.rowTitle.copy(
                            fontSize = if (compact) 15.5.sp else 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AnimatedVisibility(
                        visible = working,
                        enter = workingEnter,
                        exit = workingExit,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .testTag("conversation-header-working-spinner"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Md3MorphingLoadingIndicator(
                                modifier = Modifier.clearAndSetSemantics {},
                                size = if (compact) 16.dp else 18.dp,
                                color = c.accent,
                                animated = !animationsOff,
                            )
                        }
                    }
                }
            },
            actions = {
                val contextOffset = if (showContextRingInline) 1 else 0
                val totalSegments = contextOffset + visibleQuickActions.size + 1
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showContextRingInline && contextUsage != null) {
                        Box {
                            HeaderContextRingSegment(
                                usage = contextUsage,
                                pillHeight = pillHeight,
                                shape = segmentShape(0, totalSegments),
                                active = contextSheetOpen,
                                pillBg = pillBg,
                                activePillBg = activePillBg,
                                pillBorder = pillBorder,
                                activePillBorder = activePillBorder,
                                onClick = { contextSheetOpen = !contextSheetOpen },
                            )
                            if (contextSheetOpen) {
                                ContextWindowDetailOverlay(
                                    usage = contextUsage,
                                    canCompact = canCompactContext && onCompactContext != null,
                                    compacting = compactingContext,
                                    onCompact = { onCompactContext?.invoke() },
                                    onDismiss = { contextSheetOpen = false },
                                    modelLabel = contextModelLabel,
                                )
                            }
                        }
                        Spacer(Modifier.width(2.dp))
                    }
                    visibleQuickActions.forEachIndexed { idx, action ->
                        val shape = segmentShape(idx + contextOffset, totalSegments)
                        val hasCount = action.badgeCount != null
                        val hasText = !action.badgeText.isNullOrEmpty()
                        val hasBadge = hasCount || hasText
                        val tint = if (action.active) c.accent else c.text
                        val bg = if (action.active) activePillBg else pillBg
                        val border = if (action.active) activePillBorder else pillBorder
                        TfTooltip(action.label) {
                            Surface(
                                modifier = Modifier
                                    .height(pillHeight)
                                    .then(if (hasBadge) Modifier.widthIn(min = pillHeight) else Modifier.width(pillHeight))
                                    .then(action.testTag?.let { Modifier.testTag(it) } ?: Modifier)
                                    .semantics { contentDescription = action.label }
                                    .tactileSpringPress(pressedScale = 0.94f)
                                    .focusRing(shape)
                                    .handPointer()
                                    .clip(shape)
                                    .clickable(role = Role.Button, onClick = action.onClick),
                                shape = shape,
                                color = bg,
                                border = border,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = if (hasBadge) 11.dp else 0.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                action.icon,
                                                null,
                                                Modifier.size(17.dp),
                                                tint = tint,
                                            )
                                            if (action.accentDot != null && !hasBadge) {
                                                Box(
                                                    Modifier
                                                        .align(Alignment.TopEnd)
                                                        .offset(x = 3.dp, y = (-2).dp)
                                                        .size(6.dp)
                                                        .background(action.accentDot, CircleShape),
                                                )
                                            }
                                        }
                                        if (hasCount) {
                                            Spacer(Modifier.width(5.dp))
                                            RollingNumberText(
                                                value = action.badgeCount!!,
                                                style = TrefoilType.meta.copy(
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = tint,
                                            )
                                        } else if (hasText) {
                                            Spacer(Modifier.width(5.dp))
                                            if (action.accentDot != null) {
                                                Box(
                                                    Modifier
                                                        .size(6.dp)
                                                        .background(action.accentDot, CircleShape),
                                                )
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            RollingNumericText(
                                                text = action.badgeText!!,
                                                style = TrefoilType.meta.copy(
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = tint,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.width(2.dp))
                    }
                    val rightPillShape = segmentShape(totalSegments - 1, totalSegments)
                    if (moreMenuItems != null) {
                        Box {
                            val moreLabel = tr("More options", "更多选项")
                            TfTooltip(moreLabel) {
                                Surface(
                                    modifier = Modifier
                                        .size(pillHeight)
                                        .testTag("conversation-more-button")
                                        .semantics { contentDescription = moreLabel }
                                        .tactileSpringPress(pressedScale = 0.92f)
                                        .focusRing(rightPillShape)
                                        .handPointer()
                                        .clip(rightPillShape)
                                        .clickable(role = Role.Button) { moreMenuOpen = true },
                                    shape = rightPillShape,
                                    color = pillBg,
                                    border = pillBorder,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            TfIcons.More,
                                            moreLabel,
                                            Modifier.size(19.dp),
                                            tint = c.text,
                                        )
                                    }
                                }
                            }
                            TfDropdownMenu(
                                expanded = moreMenuOpen,
                                onDismissRequest = { moreMenuOpen = false },
                            ) {
                                val showInfoCard = !isDraft && (projectTitle != null || threadId != null || working || syncing || subtitle != null)
                                if (showInfoCard) {
                                    val customizeIconLabel = tr("Customize icon", "自定义图标")
                                    val avatarFallback = projectTitle ?: title
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .widthIn(min = 220.dp, max = 300.dp)
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        if (threadId != null) {
                                            Box(
                                                modifier = if (onClickIcon != null) {
                                                    Modifier
                                                        .semantics { contentDescription = customizeIconLabel }
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .clickable(role = Role.Button) {
                                                            moreMenuOpen = false
                                                            onClickIcon()
                                                        }
                                                        .handPointer()
                                                } else Modifier,
                                            ) {
                                                ThreadAvatarTile(
                                                    environmentId = environmentId,
                                                    threadId = threadId,
                                                    fallbackTitle = avatarFallback,
                                                    size = 28.dp,
                                                    key = avatarFallback,
                                                )
                                                if (onClickIcon != null) {
                                                    Surface(
                                                        modifier = Modifier
                                                            .align(Alignment.BottomEnd)
                                                            .offset(x = 3.dp, y = 3.dp)
                                                            .size(13.dp),
                                                        shape = CircleShape,
                                                        color = c.s2,
                                                        border = BorderStroke(0.5.dp, c.line),
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                Icons.Default.Edit,
                                                                null,
                                                                Modifier.size(8.dp),
                                                                tint = c.muted,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        } else if (projectTitle != null) {
                                            ProjectTile(projectTitle, size = 28.dp)
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            if (projectTitle != null) {
                                                Text(
                                                    projectTitle,
                                                    style = TrefoilType.meta.copy(
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = c.text,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (subtitle != null) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    if (subtitleDriver != null) {
                                                        ProviderMark(subtitleDriver, null, Modifier.size(13.dp))
                                                    }
                                                    Text(
                                                        subtitle,
                                                        style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                                                        color = c.muted,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            if (branch != null) {
                                                BranchLabel(branch)
                                            }
                                            if (working || syncing) {
                                                Box(Modifier.padding(top = 2.dp)) {
                                                    HeaderWorkingStatusSlot(
                                                        working = working,
                                                        workStartedAt = workStartedAt,
                                                        startingLabel = startingLabel,
                                                        syncing = syncing,
                                                        syncLabel = syncLabel,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    HorizontalDivider(thickness = 0.5.dp, color = c.line)
                                }
                                val showContextInMenu = showContextRing && !showContextRingInline && contextUsage != null
                                val showFindInMenu = hasFindAction && "find" !in visibleActionIds
                                val showFilesInMenu = hasFilesAction && "files" !in visibleActionIds
                                val showArtifactsInMenu = hasArtifactsAction && "artifacts" !in visibleActionIds
                                val showExportInMenu = !isDraft && onExportMarkdown != null
                                val hasBuiltInTools = showContextInMenu || showFindInMenu || showFilesInMenu || showArtifactsInMenu || showExportInMenu
                                if (showContextInMenu && contextUsage != null) {
                                    val summary = contextWindowSummaryLabel(contextUsage)
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (canCompactContext && onCompactContext != null) {
                                                    tr("Context window ($summary) · Compact", "上下文窗口 ($summary) · 压缩")
                                                } else {
                                                    tr("Context window ($summary)", "上下文窗口 ($summary)")
                                                },
                                            )
                                        },
                                        leadingIcon = { Icon(TfIcons.Gauge, null, Modifier.size(18.dp), tint = c.muted) },
                                        enabled = !compactingContext && canCompactContext && onCompactContext != null,
                                        onClick = {
                                            moreMenuOpen = false
                                            onCompactContext?.invoke()
                                        },
                                    )
                                }
                                if (showFindInMenu) {
                                    DropdownMenuItem(
                                        text = { Text(findLabel) },
                                        leadingIcon = {
                                            Icon(
                                                TfIcons.Search,
                                                null,
                                                Modifier.size(18.dp),
                                                tint = if (findOpen) c.accent else c.muted,
                                            )
                                        },
                                        onClick = {
                                            moreMenuOpen = false
                                            onToggleFind?.invoke()
                                        },
                                    )
                                }
                                if (showFilesInMenu) {
                                    DropdownMenuItem(
                                        text = { Text(filesLabel) },
                                        leadingIcon = { Icon(TfIcons.Folder, null, Modifier.size(18.dp), tint = c.muted) },
                                        onClick = {
                                            moreMenuOpen = false
                                            onOpenFiles?.invoke()
                                        },
                                    )
                                }
                                if (showArtifactsInMenu) {
                                    DropdownMenuItem(
                                        text = { Text(artifactsLabel) },
                                        leadingIcon = { Icon(libraryIcon, null, Modifier.size(18.dp), tint = c.muted) },
                                        onClick = {
                                            moreMenuOpen = false
                                            onOpenArtifacts?.invoke()
                                        },
                                    )
                                }
                                if (showExportInMenu) {
                                    DropdownMenuItem(
                                        text = { Text(tr("Export as Markdown", "导出为 Markdown")) },
                                        leadingIcon = { Icon(TfIcons.File, null, Modifier.size(18.dp), tint = c.muted) },
                                        onClick = {
                                            moreMenuOpen = false
                                            onExportMarkdown?.invoke()
                                        },
                                    )
                                }
                                if (hasBuiltInTools) {
                                    HorizontalDivider(thickness = 0.5.dp, color = c.line)
                                }
                                moreMenuItems(visibleActionIds) { moreMenuOpen = false }
                            }
                        }
                    } else {
                        // Backward compatibility for callers/tests passing legacy inline `actions` without `moreMenuItems`.
                        Surface(
                            modifier = Modifier.height(pillHeight),
                            shape = rightPillShape,
                            color = pillBg,
                            border = pillBorder,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (!isDraft && onToggleFind != null) {
                                    TfIconButton(
                                        TfIcons.Search,
                                        findLabel,
                                        onToggleFind,
                                        Modifier.testTag("conversation-find-button"),
                                        iconSize = 19.dp,
                                        tint = if (findOpen) c.accent else c.muted,
                                        tooltip = findLabel,
                                    )
                                }
                                actions()
                            }
                        }
                    }
                }
            },
        )
}

/** Narrowest the header title may be squeezed to by trailing actions before the actions give way instead. */
private val HeaderTitleMinWidth = 120.dp

/** Slightly slimmer title reserve on narrow phones so split pill never clips even on 360dp screens. */
private val PhoneHeaderTitleMinWidth = 108.dp

/**
 * Navigation icon, title, trailing actions. The title fills what the others leave, but the actions can never take more than the
 * width that keeps [titleMinWidth] for it (the actions clip first), so a crowded header never shrinks the title to nothing.
 */
@Composable
private fun HeaderLayout(
    modifier: Modifier,
    titleMinWidth: Dp = HeaderTitleMinWidth,
    navigation: @Composable () -> Unit,
    title: @Composable () -> Unit,
    actions: @Composable () -> Unit,
) {
    Layout(content = { Box { navigation() }; Box { title() }; Box { actions() } }, modifier = modifier) { measurables, constraints ->
        val loose = Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight)
        val nav = measurables[0].measure(loose)
        val titleReserve = minOf(titleMinWidth.roundToPx(), (constraints.maxWidth - nav.width).coerceAtLeast(0))
        val trailing = measurables[2].measure(Constraints(maxWidth = (constraints.maxWidth - nav.width - titleReserve).coerceAtLeast(0), maxHeight = constraints.maxHeight))
        val titleWidth = (constraints.maxWidth - nav.width - trailing.width).coerceAtLeast(0)
        val titlePlaceable = measurables[1].measure(Constraints(minWidth = titleWidth, maxWidth = titleWidth, maxHeight = constraints.maxHeight))
        val height = maxOf(nav.height, titlePlaceable.height, trailing.height).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(constraints.maxWidth, height) {
            // Same rounding as Row(verticalAlignment = CenterVertically), so the phone header stays pixel-identical.
            val centre = Alignment.CenterVertically
            nav.placeRelative(0, centre.align(nav.height, height))
            titlePlaceable.placeRelative(nav.width, centre.align(titlePlaceable.height, height))
            trailing.placeRelative(constraints.maxWidth - trailing.width, centre.align(trailing.height, height))
        }
    }
}

@Composable
internal fun ConversationComposer(
    state: ClientState, draft: ThreadDraft?, fullText: String, onFullText: (String) -> Unit, waiting: Boolean, stopPending: Boolean,
    onSetRuntimeMode: (RuntimeMode) -> Unit, onSetModel: (ModelOption) -> Unit, onSetModelOption: (String, Any) -> Unit, onSetModelFavorite: (ModelKey, Boolean) -> Unit = { _, _ -> },
    stop: () -> Unit, onSend: (FollowUpMode?) -> Unit, canWriteNow: Boolean = state.canWrite, queueBusy: Boolean = false,
    onCancelQueued: (String) -> Unit, onSteerQueued: (String) -> Unit, onReorderQueued: (String, String?) -> Unit = { _, _ -> }, onResumeQueue: () -> Unit,
    promptSuggestions: PromptSuggestionUi = PromptSuggestionUi(),
    /** `/side`: a start is in flight; the last failure to show; and how to start one with the question the composer holds. */
    sideInFlight: Boolean = false, sideNotice: String? = null, onStartSideChat: (String) -> Unit = {},
    /** Resume operation in flight for this thread, and callback to resume an interrupted run or held queue. */
    resumePending: Boolean = false,
    onResume: (() -> Unit)? = null,
    /** `/fork`: whether the thread can be forked now, whether fork/resume is busy, and callback returning true if started. */
    forkAvailable: Boolean = false,
    forkBusy: Boolean = false,
    onFork: (() -> Boolean)? = null,
    /** Non-null holds every send (the primary button except Stop, steering and "Send now" of queued messages) and says why. */
    sendHeldNotice: String? = null,
    commandNotice: String? = null,
    compacting: Boolean = false,
    freshSessionArmed: Boolean = false,
    onArmFreshSession: () -> Unit = {},
    onCancelFreshSession: () -> Unit = {},
    pendingAttachments: List<PendingComposerAttachment> = emptyList(),
    uploadProgress: AttachmentUploadProgress? = null,
    attachmentError: String? = null,
    onAddAttachmentUris: (List<String>) -> Unit = {},
    onRemoveAttachment: (String) -> Unit = {},
    /** One-shot focus request set only when the user explicitly taps the collapsed composer pill. */
    requestFocusOnExpand: Boolean = false,
    onFocusRequestConsumed: () -> Unit = {},
    /** Non-null while the active turn is running: shows a compact elapsed timer pill perched on the top-left composer border. */
    activeWorkStartedAt: Long? = null,
    /** Non-null when subagents exist for this turn: shows a clickable subagent count pill next to the work timer pill. */
    agentsPill: SubagentPill? = null,
    agentsRunning: Boolean = false,
    onOpenAgents: (() -> Unit)? = null,
    tuckedTodo: TodoListItem? = null,
    onUntuckTodo: (() -> Unit)? = null,
    onSendDirect: (String) -> Unit = { direct -> onFullText(direct); onSend(null) },
    onReplaceAttachment: ((localId: String, newPath: String) -> Unit)? = null,
    onSendAndMoveOn: ((FollowUpMode?) -> Unit)? = null,
    /** Optional fused top header (e.g. docked todo progress bar) rendered flush inside the composer's main rounded card. */
    fusedTopHeader: (@Composable () -> Unit)? = null,
    uploadingAttachments: Boolean = false,
    awaitingTurnStart: Boolean = false,
    providerStarting: Boolean = false,
    /**
     * The full, latest state, read only when needed (for example, dictation hints read the transcript). [state] may be a
     * narrow view (see [composerView]) that leaves the transcript out, so streaming deltas do not recompose the composer.
     */
    latestState: () -> ClientState = { state },
    /** Full thread list provider read lazily only while the `@` mention menu is open so streaming triggers 0 extra recompositions. */
    mentionThreadsProvider: () -> List<ThreadSummary> = { state.threads },
    wide: Boolean = LocalConversationLayout.current.wide,
) {
    LocalRecompositionProbe.current?.invoke("ConversationComposer")
    val c = Tf.colors
    val compactHeight = LocalCompactHeight.current
    val noticeStyle = TrefoilType.meta.copy(fontSize = 12.sp, color = c.muted)
    val pickAttachments = rememberPlatformMultiFilePicker { paths -> onAddAttachmentUris(paths) }
    val envId = state.environment?.id
    val composerKey = if (draft != null) draftComposerKey(draft) else state.selectedThreadId
    // The draft holds the user's words and the quotes of assistant responses in one string (so it persists and sends as it is);
    // the field edits the words, the chips show the quotes. A quote alone is a message.
    // Thread references (side chats named in the draft) sit between the quotes and the words, see [splitComposerText].
    val split = remember(fullText) { splitComposerText(fullText) }
    val text = split.words
    val onText: (String) -> Unit = { onFullText(joinComposerText(it, split.citations, split.references)) }
    var openCitation by remember(envId, composerKey) { mutableStateOf<AssistantCitation?>(null) }
    // `/side <question>` starts a side chat instead of sending a message: its own Send, never a steer or a queue.
    val sideQuestion = sideChatQuestion(fullText, state, draft != null)
    val hasAttachments = pendingAttachments.isNotEmpty()
    val sideBlockedByAttachments = sideQuestion != null && hasAttachments
    // Keys pasted here wait outside the draft until the user saves them privately, pastes as text, or removes them.
    val appPastedKeys = LocalPastedKeys.current
    val pastedKeys = remember(appPastedKeys, draft != null, envId, state.selectedThreadId, state.canWrite, state.connection) {
        if (draft != null) PastedKeysUi()
        else appPastedKeys.forConversation(
            envId,
            state.selectedThreadId,
            fresh = state.canWrite && state.connection == ConnectionStatus.Connected,
        )
    }
    val keyOffer = pastedKeys.offer
    val forkTyped = draft == null && keyOffer == null && !hasAttachments && isForkCommand(fullText)
    val resolved = if (sideQuestion != null) {
        ComposerButton(ComposerPrimary.Send, state.canWrite && !hasAttachments && sideQuestion.isNotBlank() && !sideInFlight && !waiting)
    } else {
        resolveComposerButton(state, draft != null, fullText, waiting, stopPending, hasAttachments = hasAttachments, compacting = compacting)
    }
    val blank = fullText.isBlank() && !hasAttachments
    val resumeButton = if (onResume != null && keyOffer == null && sendHeldNotice == null && !resumePending) {
        resumeComposerButton(
            resolved = resolved,
            state = state,
            isDraft = draft != null,
            blank = blank,
            waiting = waiting,
            resumeBusy = queueBusy || !canWriteNow,
        )
    } else null
    val button = when {
        forkTyped -> ComposerButton(ComposerPrimary.Send, state.canWrite && !forkBusy && !waiting && !resumePending)
        sendHeldNotice != null || keyOffer != null -> heldComposerButton(resolved, state, stopPending)
        // Morph straight from Send (`↑`) into Stop (`■`) the instant a turn-starting message launches
        // (instead of bouncing Send -> disabled Send -> enabled Send -> Stop while awaiting WS `canStop`).
        blank && sideQuestion == null && !uploadingAttachments && draft == null &&
            (awaitingTurnStart || (state.activeRunId != null && !state.canStop && state.runs.firstOrNull { it.id == state.activeRunId }?.turnEnded != true)) ->
            ComposerButton(ComposerPrimary.Stop, state.canStop && state.canWrite && !stopPending)
        resumeButton != null -> resumeButton
        resumePending -> heldComposerButton(resolved, state, stopPending)
        else -> resolved
    }
    val send: (FollowUpMode?) -> Unit = { mode ->
        if (forkTyped) {
            if (onFork != null) {
                if (onFork()) onFullText("")
            } else {
                onSend(mode)
            }
        } else if (sideQuestion != null) {
            if (!hasAttachments && sideQuestion.isNotBlank()) onStartSideChat(sideQuestion)
        } else {
            onSend(mode)
        }
    }
    // The field edits a TextFieldValue (selection, IME composition) that follows the caller's text: a change made elsewhere
    // (a settled send clears it, a restored draft fills it) replaces the value and puts the cursor at the end.
    // Only the caret is saved, never the text (that is the caller's draft), so a rotation or fold keeps the cursor where it was.
    val slotMemory = LocalConversationSlotMemory.current
    val composerSlotKey = remember(envId, composerKey) { "${envId.orEmpty()}:${composerKey.orEmpty()}" }
    val composerSlotState = remember(slotMemory, composerSlotKey) { slotMemory?.getOrNull(composerSlotKey) }
    var caretStart by if (slotMemory != null) {
        remember(envId, composerKey) {
            mutableIntStateOf(composerSlotState?.caretStart?.takeIf { it >= 0 } ?: text.length)
        }
    } else {
        rememberSaveable(envId, composerKey) { mutableIntStateOf(text.length) }
    }
    var caretEnd by if (slotMemory != null) {
        remember(envId, composerKey) {
            mutableIntStateOf(composerSlotState?.caretEnd?.takeIf { it >= 0 } ?: text.length)
        }
    } else {
        rememberSaveable(envId, composerKey) { mutableIntStateOf(text.length) }
    }
    var edit by remember(envId, composerKey) { mutableStateOf(TextFieldValue(text, TextRange(caretStart.coerceIn(0, text.length), caretEnd.coerceIn(0, text.length)))) }
    val value = if (edit.text == text) edit else TextFieldValue(text, TextRange(text.length))
    // An explicit key: the picker's saved state must not depend on where the composer sits in the (wide or narrow) layout tree.
    var modelOpen by if (slotMemory != null) {
        remember(envId, composerKey) { mutableStateOf(false) }
    } else {
        rememberSaveable(envId, composerKey, key = "composer-model-open") { mutableStateOf(false) }
    }
    // Ctrl+Shift+L stays registered even while the composer is collapsed in single-line pill state.
    val modelPickerWriteEnabled = state.canWrite && !state.busy
    RegisterShortcut(
        ShortcutId.ModelPicker,
        enabled = !modelOpen && (modelPickerLoading(state.models, state.connection) || (modelPickerWriteEnabled && state.models.isNotEmpty())),
    ) { modelOpen = true }
    val extras = LocalConversationExtras.current
    var dismissedSlash by remember(envId, composerKey) { mutableStateOf<SlashTrigger?>(null) }
    var dismissedMention by remember(envId, composerKey) { mutableStateOf<MentionTrigger?>(null) }
    val latestEditRef = remember(envId, composerKey) {
        object {
            var value: TextFieldValue = edit
            var split: ComposerParts = split
            var attached = false
            var offerPending: Boolean = false
        }
    }
    // Desktop reuses the page for peer chats. Give each visit a fresh native input
    // session, even on A -> B -> A, without resetting the timeline or Android IME.
    val desktop = LocalDesktopWindowChrome.current != null
    val focus = remember(if (desktop) latestEditRef else null) { FocusRequester() }
    val windowInfo = LocalWindowInfo.current
    val inputRoute = LocalDesktopInputRoute.current
    if (desktop) {
        DisposableEffect(latestEditRef) {
            latestEditRef.attached = true
            onDispose { latestEditRef.attached = false }
        }
    }
    fun acceptsInput(): Boolean {
        if (!desktop) return true
        if (!latestEditRef.attached || !windowInfo.isWindowFocused) return false
        val active = inputRoute?.value ?: return true
        return active.environmentId == envId && (active.draftKey ?: active.threadId) == composerKey
    }
    latestEditRef.value = value
    latestEditRef.split = split
    latestEditRef.offerPending = keyOffer != null
    fun edited(next: TextFieldValue) {
        dismissedSlash = null
        dismissedMention = null
        val prevText = latestEditRef.value.text
        latestEditRef.value = next
        edit = next
        caretStart = next.selection.start
        caretEnd = next.selection.end
        composerSlotState?.let {
            it.caretStart = next.selection.start
            it.caretEnd = next.selection.end
        }
        if (next.text != prevText) {
            val liveSplit = latestEditRef.split
            onFullText(joinComposerText(next.text, liveSplit.citations, liveSplit.references))
        }
    }
    /** Field edits: intercepts pasted API keys before they enter the persisted draft when private storage is available. */
    fun typed(next: TextFieldValue) {
        if (!acceptsInput() || keyOffer != null || latestEditRef.offerPending) return
        val currentText = latestEditRef.value.text
        val paste = if (draft != null || state.selectedThreadId == null || !pastedKeys.canStore) null else pastedSecretsInEdit(currentText, next.text)
        if (paste == null) {
            edited(next)
            return
        }
        val before = next.text.substring(0, paste.start)
        val after = next.text.substring(paste.end)
        val offer = PastedKeyOffer(
            before = before,
            rest = paste.text,
            pasted = next.text.substring(paste.start, paste.end),
            secrets = paste.secrets,
            after = after,
        )
        latestEditRef.offerPending = true
        pastedKeys.onOffer(offer)
        val kept = offer.before + offer.rest + offer.after
        val same = kept == currentText
        edited(TextFieldValue(kept, TextRange(offer.before.length + offer.rest.length)))
        if (same) {
            val liveSplit = latestEditRef.split
            onFullText(joinComposerText(kept, liveSplit.citations, liveSplit.references))
        }
    }
    if (keyOffer?.status == PastedKeyStatus.Saved) {
        LaunchedEffect(keyOffer) {
            if (pastedKeys.onTake(keyOffer)) {
                latestEditRef.offerPending = false
                val (nextText, cursor) = keyOffer.withReferences(latestEditRef.value.text)
                edited(TextFieldValue(nextText, TextRange(cursor.coerceIn(0, nextText.length))))
            }
        }
    }
    val slashTrigger = if (state.canWrite && !waiting && keyOffer == null && value.selection.collapsed) detectSlashTrigger(value.text, value.selection.end) else null
    val slashMenuVisible = slashTrigger != null && slashTrigger != dismissedSlash
    val activeProjectPath = remember(state.projects, state.threads, state.selectedThreadId, draft) {
        activeWorkspaceCwd(state, draft)
    }
    val activeSlashProviderId = activeSlashProviderInstanceId(state, draft)
    val slashCommandsScanning = rememberProviderWorkspaceCommands(state, activeSlashProviderId, activeProjectPath, slashMenuVisible)
    val slashItems = rememberComposerSlashItems(slashTrigger, state, draft, hasAttachments, activeProjectPath)
    val mentionTrigger = if (!slashMenuVisible && state.canWrite && !waiting && keyOffer == null && value.selection.collapsed) detectMentionTrigger(value.text, value.selection.end) else null
    val activeMentionTrigger = mentionTrigger?.takeIf { it != dismissedMention }
    val menuSelection = remember(envId, composerKey) { ComposerMenuSelectionState() }
    menuSelection.sync(slashTrigger, slashItems.size, activeMentionTrigger)
    fun selectMentionItem(item: MentionMenuItem) {
        val trigger = activeMentionTrigger ?: return
        val liveValue = latestEditRef.value
        when (item) {
            is MentionMenuItem.ThreadItem -> {
                val nextValue = applyMentionSelection(liveValue, trigger, "")
                val liveSplit = latestEditRef.split
                val ref = threadReferenceFor(item.thread.id, item.label)
                val nextRefs = if (liveSplit.references.any { it.contextId == ref.contextId }) {
                    liveSplit.references
                } else {
                    liveSplit.references + ref
                }
                val nextFull = joinComposerText(nextValue.text, liveSplit.citations, nextRefs)
                dismissedSlash = null
                dismissedMention = null
                latestEditRef.value = nextValue
                latestEditRef.split = liveSplit.copy(words = nextValue.text, references = nextRefs)
                edit = nextValue
                caretStart = nextValue.selection.start
                caretEnd = nextValue.selection.end
                onFullText(nextFull)
            }
            is MentionMenuItem.FileItem -> {
                edited(applyMentionSelection(liveValue, trigger, item.insertion))
            }
        }
    }
    fun handleSlashFork() {
        val trigger = slashTrigger ?: return
        if (forkAvailable && !forkBusy && !hasAttachments && !waiting && onFork?.invoke() == true) {
            edited(applySlashMenuSelection(value, trigger, ""))
        }
    }
    fun selectSlashItem(item: SlashMenuItem) {
        val trigger = slashTrigger ?: return
        if (item.id == "slash:fork" && onFork != null) {
            handleSlashFork()
            return
        }
        when (val action = item.action) {
            SlashMenuAction.OpenModelPicker -> {
                edited(applySlashMenuSelection(value, trigger, ""))
                if (modelPickerLoading(state.models, state.connection) || (state.canWrite && !state.busy && state.models.isNotEmpty())) {
                    modelOpen = true
                }
            }
            SlashMenuAction.ArmFreshSession -> {
                edited(applySlashMenuSelection(value, trigger, ""))
                onArmFreshSession()
            }
            is SlashMenuAction.InsertText -> edited(applySlashMenuSelection(value, trigger, action.replacement))
            is SlashMenuAction.ApplyTemplate -> handleSlashTemplateAction(value, trigger, action, ::edited, onSendDirect)
        }
    }
    val pasteAttachmentKeys = Modifier.onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown &&
            event.key == Key.V &&
            (event.isCtrlPressed || event.isMetaPressed) &&
            !event.isAltPressed &&
            !event.isShiftPressed &&
            state.canWrite &&
            !state.busy &&
            !waiting
        ) {
            val paths = platformReadClipboardAttachmentPaths()
            if (paths.isNotEmpty()) {
                onAddAttachmentUris(paths)
                true
            } else false
        } else false
    }
    val slashKeys = Modifier.onPreviewKeyEvent { event ->
        handleComposerMenuKeyEvent(
            event = event,
            slashMenuVisible = slashMenuVisible,
            slashItems = slashItems,
            slashSelectedIndex = menuSelection.slashIndex,
            onSlashSelectedIndex = { menuSelection.slashIndex = it },
            onSelectSlash = ::selectSlashItem,
            onDismissSlash = { dismissedSlash = slashTrigger },
            mentionActive = activeMentionTrigger != null,
            mentionItems = menuSelection.mentionItems,
            mentionSelectedIndex = menuSelection.mentionIndex,
            onMentionSelectedIndex = { menuSelection.mentionIndex = it },
            onSelectMention = ::selectMentionItem,
            onDismissMention = { dismissedMention = activeMentionTrigger },
        )
    }
    // Hardware keyboard: Enter sends exactly as the primary button would, Shift/Alt+Enter breaks the line. See composerEnterDecision.
    val enterKeys = Modifier.onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        val key = ComposerEnterKey(
            isEnter = event.key == Key.Enter || event.key == Key.NumPadEnter, isDown = event.type == KeyEventType.KeyDown, repeatCount = platformKeyRepeatCount(native),
            shift = event.isShiftPressed, alt = event.isAltPressed, ctrl = event.isCtrlPressed, meta = event.isMetaPressed,
            hardware = isHardwareKeyboardEvent(native), composing = value.composition != null,
        )
        when (composerEnterDecision(key, canSend = button.enabled && button.action != ComposerPrimary.Stop && button.action != ComposerPrimary.Resume)) {
            ComposerEnterDecision.Ignore -> false
            ComposerEnterDecision.Swallow -> true
            // Ctrl+Shift+Enter while a turn runs sends the way the primary button does not (Steer <-> Queue); with no alternate it is the primary send.
            ComposerEnterDecision.Send -> { send((if (key.ctrl && key.shift) alternateFollowUp(button, state.canSteer && !compacting) else null) ?: button.action.followUp); true }
            ComposerEnterDecision.SendAndMoveOn -> {
                if (forkTyped) {
                    send(null)
                } else if (sideQuestion != null) {
                    if (!hasAttachments && sideQuestion.isNotBlank()) onStartSideChat(sideQuestion)
                } else if (onSendAndMoveOn != null) {
                    onSendAndMoveOn(button.action.followUp)
                } else {
                    send(button.action.followUp)
                }
                true
            }
            ComposerEnterDecision.Newline -> {
                if (key.isDown) typed(value.withLineBreak())
                true
            }
        }
    }
    // Prompt suggestion: a ghost in the empty field's placeholder slot. Accepting writes it into the draft (never sends); see PromptSuggestionHint.kt.
    val candidate = if (keyOffer != null) null else promptSuggestionCandidate(state, draft != null, fullText, waiting, canWriteNow, promptSuggestions.dismissed)
    val hint = rememberSettledPromptSuggestion(candidate, promptSuggestions.appearDelayMs)
    val ghostOn = hint.shown
    val reducedMotion = rememberAnimationsOff()
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val latestConsumeFocus by rememberUpdatedState(onFocusRequestConsumed)
    if (requestFocusOnExpand) {
        LaunchedEffect(envId, composerKey, requestFocusOnExpand) {
            latestConsumeFocus()
            if (!acceptsInput()) return@LaunchedEffect
            val focused = runCatching { focus.requestFocus() }.getOrDefault(false)
            if (!focused) {
                withFrameNanos { }
                if (!acceptsInput()) return@LaunchedEffect
                runCatching { focus.requestFocus() }
            }
            keyboard?.show()
        }
    }
    val haptics = LocalHapticFeedback.current
    var dragX by remember(envId, composerKey) { mutableFloatStateOf(0f) }
    // 0 -> 1 while an accepted suggestion turns from ghost colour into the draft's colour.
    val solidify = remember(envId, composerKey) { Animatable(1f) }
    fun acceptSuggestion() {
        val accepted = promptSuggestionToAccept(hint.display?.text.takeIf { ghostOn }, text) ?: return
        dragX = 0f
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        edit = TextFieldValue(accepted, TextRange(accepted.length)); caretStart = accepted.length; caretEnd = accepted.length
        onText(accepted)
        focus.requestFocus(); keyboard?.show()
        scope.launch { solidify.snapTo(0f); solidify.animateTo(1f, tween(if (reducedMotion) 0 else 180)) }
    }
    fun dismissSuggestion() {
        val suggestion = hint.display?.takeIf { ghostOn } ?: return
        dragX = 0f
        promptSuggestions.onDismiss(promptSuggestionKey(state.environment?.id, suggestion.runId))
    }
    // Hardware keyboard, field empty and hint showing: Tab accepts, Escape dismisses. Anything else (and Tab with no hint) is left alone.
    val suggestionKeys = Modifier.onPreviewKeyEvent { event ->
        if (!ghostOn || text.isNotEmpty() || event.type != KeyEventType.KeyDown) false
        else when {
            event.key == Key.Tab && !event.isShiftPressed && !event.isAltPressed && !event.isCtrlPressed && !event.isMetaPressed -> { acceptSuggestion(); true }
            event.key == Key.Escape -> { dismissSuggestion(); true }
            else -> false
        }
    }
    // Swipe right on the hint accepts, left dismisses. Taps and vertical moves are not consumed, so the field still focuses as usual.
    val swipeThreshold = with(LocalDensity.current) { PROMPT_SUGGESTION_SWIPE_DP.dp.toPx() }
    val suggestionSwipe = if (!ghostOn) Modifier else Modifier.pointerInput(Unit) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                when (promptSuggestionSwipe(total, swipeThreshold)) {
                    PromptSuggestionSwipe.Accept -> acceptSuggestion()
                    PromptSuggestionSwipe.Dismiss -> dismissSuggestion()
                    PromptSuggestionSwipe.None -> scope.launch { animate(dragX, 0f) { v, _ -> dragX = v } }
                }
            },
            onDragCancel = { scope.launch { animate(dragX, 0f) { v, _ -> dragX = v } } },
        ) { change, amount ->
            change.consume()
            total += amount
            dragX = total.coerceIn(-swipeThreshold * 1.5f, swipeThreshold * 1.5f)
        }
    }
    val fieldIndentState = animateDpAsState(
        targetValue = if (ghostOn) PromptSuggestionIndent else 0.dp,
        animationSpec = if (reducedMotion) tween(0) else TfMotion.ComposerStageDpSpring,
        label = "suggestion-indent",
    )
    val solidifyState = remember(solidify) { solidify.asState() }
    val placeholderAlphaState = animateFloatAsState(if (ghostOn) 0f else 1f, tween(if (reducedMotion) 0 else if (ghostOn) 220 else 120), label = "placeholder-alpha")
    openCitation?.takeIf { it in split.citations }?.let { citation ->
        CitationEditDialog(citation, { openCitation = null },
            onSave = { updated ->
                // A comment that does not fit leaves the text unchanged; keep the dialog open rather than drop the edit.
                val next = replaceCitation(fullText, citation, updated, ComposerDraftStore.MAX_TEXT)
                if (next != fullText || updated == citation) { openCitation = null; onFullText(next) }
            },
            onRemove = { openCitation = null; onFullText(removeCitation(fullText, citation)) })
    }
    ReadingDock(phoneHorizontal = 12.dp, top = 0.dp, bottom = if (compactHeight) 8.dp else 16.dp) {
        if (resumePending && draft == null) {
            Row(
                Modifier.padding(start = 6.dp, bottom = 6.dp).testTag("resume-pending-notice"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Md3MorphingLoadingIndicator(size = 13.dp, color = c.accent, animated = !reducedMotion)
                Text(tr("Resuming thread…", "正在恢复对话…"), style = noticeStyle.copy(color = c.accent))
            }
        }
        if (sendHeldNotice != null && state.canWrite) Text(sendHeldNotice, Modifier.padding(start = 6.dp, bottom = 6.dp).testTag("send-held-notice"), style = noticeStyle.copy(color = c.amber))
        if (attachmentError != null) Text(attachmentError, Modifier.padding(start = 6.dp, bottom = 6.dp).testTag("attachment-error"), style = noticeStyle.copy(color = c.red))
        if (commandNotice != null) Text(commandNotice, Modifier.padding(start = 6.dp, bottom = 6.dp).testTag("command-notice"), style = noticeStyle.copy(color = c.amber))
        if (freshSessionArmed && draft == null) FreshSessionBanner(onCancel = onCancelFreshSession)
        if (sideNotice != null) Text(sideNotice, Modifier.padding(start = 6.dp, bottom = 6.dp).testTag("side-chat-notice"), style = noticeStyle.copy(color = c.red))
        else if (sideBlockedByAttachments) Text(tr("Side chats do not support attachments.", "侧聊不支持附件，请先移除附件再发送。"), Modifier.padding(start = 6.dp, bottom = 6.dp).testTag("side-chat-notice"), style = noticeStyle.copy(color = c.amber))
        else if (sideQuestion != null) Text(if (sideInFlight) tr("Starting side chat…", "正在发起旁支对话…") else tr("Send starts a side chat with this question.", "发送后将以该问题发起一条旁支对话。"), Modifier.padding(start = 6.dp, bottom = 6.dp).testTag("side-chat-hint"), style = noticeStyle)
        AnimatedVisibility(
            visible = draft == null && (state.queuedMessages.isNotEmpty() || state.queueHeld),
            enter = if (reducedMotion) EnterTransition.None else expandVertically(TfMotion.ComposerStageSizeSpring) + fadeIn(TfMotion.ComposerStageFloatSpring),
            exit = if (reducedMotion) ExitTransition.None else shrinkVertically(TfMotion.ComposerStageSizeSpring) + fadeOut(tween(100)),
        ) {
            QueuedMessagesStrip(
                state = state,
                canWrite = canWriteNow && !queueBusy,
                onCancel = onCancelQueued,
                onSteer = onSteerQueued,
                onResume = onResume ?: onResumeQueue,
                canSendNow = canWriteNow && !queueBusy && sendHeldNotice == null,
                canResume = canWriteNow && !queueBusy && !resumePending && sendHeldNotice == null && keyOffer == null && !waiting,
                onEdit = extras.onEditQueuedMessage,
                onReorder = onReorderQueued,
            )
        }
        val pastedKeyOfferSnapshot = remember(envId, composerKey) { object { var offer: PastedKeyOffer? = null } }
        if (keyOffer != null) pastedKeyOfferSnapshot.offer = keyOffer
        AnimatedVisibility(
            visible = keyOffer != null,
            enter = if (reducedMotion) EnterTransition.None else expandVertically(TfMotion.ComposerStageSizeSpring, expandFrom = Alignment.Bottom) + fadeIn(TfMotion.EffectsFastSpring),
            exit = if (reducedMotion) ExitTransition.None else shrinkVertically(TfMotion.ComposerStageSizeSpring, shrinkTowards = Alignment.Bottom) + fadeOut(TfMotion.EffectsFastSpring),
            label = "composer-pasted-key-banner",
        ) {
            val shownOffer = keyOffer ?: pastedKeyOfferSnapshot.offer
            if (shownOffer != null) {
                PastedKeyBanner(
                    offer = shownOffer,
                    ui = pastedKeys,
                    onSave = pastedKeys.onSave,
                    onKeepText = {
                        if (pastedKeys.onTake(shownOffer)) {
                            latestEditRef.offerPending = false
                            val (keptText, caret) = shownOffer.pastedAsText(latestEditRef.value.text)
                            edited(TextFieldValue(keptText, TextRange(caret.coerceIn(0, keptText.length))))
                        }
                    },
                    onRemove = {
                        if (pastedKeys.onTake(shownOffer)) {
                            latestEditRef.offerPending = false
                        }
                    },
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
        if (slashMenuVisible) SlashCommandMenu(
            slashItems,
            ::selectSlashItem,
            selectedIndex = menuSelection.slashIndex,
            onHoverIndex = { menuSelection.slashIndex = it },
            loading = slashCommandsScanning,
            providerLabel = activeSlashProviderLabel(state, activeSlashProviderId),
            onFork = if (onFork != null) ::handleSlashFork else null,
            onDismiss = { dismissedSlash = slashTrigger },
        )
        if (activeMentionTrigger != null) {
            PlatformBackHandler(enabled = true) { dismissedMention = activeMentionTrigger }
        }
        ComposerMentionHost(
            trigger = activeMentionTrigger,
            projectPath = activeProjectPath,
            threads = if (activeMentionTrigger != null) mentionThreadsProvider() else emptyList(),
            selectedThreadId = state.selectedThreadId,
            onSelect = ::selectMentionItem,
            selectedIndex = menuSelection.mentionIndex,
            onHoverIndex = { menuSelection.mentionIndex = it },
            onItemsChanged = { menuSelection.updateMentionItems(it) },
            projects = state.projects,
            currentProjectId = activeComposerProjectId(state, draft),
        )
        PromptTemplateChipsSlot(
            state = state,
            draft = draft,
            fullText = fullText,
            hasAttachments = hasAttachments,
            waiting = waiting,
            slashMenuVisible = slashMenuVisible,
            activeMentionTrigger = activeMentionTrigger,
            onInsertText = { rendered -> edited(TextFieldValue(rendered, TextRange(rendered.length))) },
            onSendImmediately = onSendDirect,
        )
        val showWorkTimerPill = activeWorkStartedAt != null
        val showAgentsPill = agentsPill != null && onOpenAgents != null
        val showTodoPill = tuckedTodo != null && onUntuckTodo != null
        val showAnyBorderPill = showWorkTimerPill || showAgentsPill || showTodoPill
        // Non-state snapshot holders preserve exit-animation content without mutating Compose state during composition.
        val pillSnapshot = remember(envId, composerKey) {
            ComposerBorderPillSnapshot(activeWorkStartedAt, agentsPill, agentsRunning, tuckedTodo)
        }
        if (activeWorkStartedAt != null) pillSnapshot.workStartedAt = activeWorkStartedAt
        if (agentsPill != null) {
            pillSnapshot.agentsPill = agentsPill
            pillSnapshot.agentsRunning = agentsRunning
        }
        if (tuckedTodo != null) pillSnapshot.tuckedTodo = tuckedTodo
        val chipRowSnapshot = remember(envId, composerKey) {
            ComposerChipRowSnapshot(split.citations, split.references, pendingAttachments)
        }
        if (split.citations.isNotEmpty()) chipRowSnapshot.citations = split.citations
        if (split.references.isNotEmpty()) chipRowSnapshot.references = split.references
        if (pendingAttachments.isNotEmpty()) chipRowSnapshot.attachments = pendingAttachments
        val imeDensity = LocalDensity.current
        val softwareKeyboard = LocalSoftwareKeyboardController.current
        val imeInsets = WindowInsets.ime
        // Wait until the system IME window inset fully reaches 0 before collapsing the composer's
        // stage-2 toolbar, so the 4-way composer size spring never collides mid-flight with the
        // final 100ms of Android's WindowInsets.ime full-screen relayout.
        val imeVisible by remember(imeDensity, imeInsets) {
            derivedStateOf { imeInsets.getBottom(imeDensity) > 0 }
        }
        var fieldFocused by remember(envId, composerKey) { mutableStateOf(false) }
        var toolbarHasFocus by remember(envId, composerKey) { mutableStateOf(false) }
        var toolbarPointerDown by remember(envId, composerKey) { mutableStateOf(false) }
        var toolbarTapHold by remember(envId, composerKey) { mutableStateOf(false) }
        var pickerPopupOpen by remember(envId, composerKey) { mutableStateOf(false) }
        var attachMenuOpen by remember(envId, composerKey) { mutableStateOf(false) }
        var sawImeInSession by remember(envId, composerKey) { mutableStateOf(false) }
        var manualExpand by remember(envId, composerKey) { mutableStateOf(false) }
        val anyPopupOpen = modelOpen || pickerPopupOpen || attachMenuOpen
        val wantsFocusExpanded = (fieldFocused || toolbarHasFocus) && !sawImeInSession
        var focusExpanded by remember(envId, composerKey) { mutableStateOf(false) }
        LaunchedEffect(wantsFocusExpanded) {
            if (!wantsFocusExpanded) {
                focusExpanded = false
            } else if (imeVisible || manualExpand || fullText.isNotEmpty() || hasAttachments || toolbarHasFocus) {
                focusExpanded = true
            } else {
                // Let the tap frame finish InputConnection setup and showSoftInput IPC before composing the toolbar.
                withFrameNanos { }
                focusExpanded = true
            }
        }
        LaunchedEffect(toolbarPointerDown, toolbarTapHold) {
            if (!toolbarPointerDown && toolbarTapHold) {
                // Keep stage 2 alive briefly after releasing a tap on the expanded toolbar
                // so focus loss / IME hide cannot collapse the row before onClick lands.
                delay(280)
                toolbarTapHold = false
            }
        }
        val prevFocusAndIme = remember(envId, composerKey) {
            object {
                var imeVisible: Boolean = imeVisible
                var anyFocus: Boolean = false
            }
        }
        LaunchedEffect(
            imeVisible,
            fieldFocused,
            toolbarHasFocus,
            wantsFocusExpanded,
            focusExpanded,
            toolbarPointerDown,
            toolbarTapHold,
            anyPopupOpen,
            manualExpand,
            fullText.isEmpty(),
            hasAttachments,
            slashMenuVisible,
            activeMentionTrigger != null,
        ) {
            val anyFocusNow = fieldFocused || toolbarHasFocus
            if (imeVisible) {
                sawImeInSession = true
            } else if (!anyFocusNow) {
                sawImeInSession = false
            }
            val toolbarInteracting = toolbarPointerDown || toolbarTapHold || anyPopupOpen
            val hasActiveContent = fullText.isNotEmpty() || hasAttachments || slashMenuVisible || activeMentionTrigger != null
            val imeJustClosed = prevFocusAndIme.imeVisible && !imeVisible
            val focusJustLost = prevFocusAndIme.anyFocus && !anyFocusNow
            prevFocusAndIme.imeVisible = imeVisible
            prevFocusAndIme.anyFocus = anyFocusNow
            if (!manualExpand) return@LaunchedEffect
            val canCollapseNow = !toolbarInteracting && !hasActiveContent && !imeVisible && !anyFocusNow && !wantsFocusExpanded && !focusExpanded
            if (canCollapseNow) {
                if (imeJustClosed || focusJustLost) {
                    manualExpand = false
                } else {
                    // Brief grace window right after tapping expand so focus/IME can settle before auto-collapsing.
                    delay(320)
                    manualExpand = false
                }
            }
        }
        val composerExpanded = imeVisible ||
            focusExpanded ||
            toolbarPointerDown ||
            toolbarTapHold ||
            manualExpand ||
            anyPopupOpen ||
            fullText.isNotEmpty() ||
            hasAttachments ||
            draft != null ||
            slashMenuVisible ||
            activeMentionTrigger != null
        val expandedToolbarPressGuard = Modifier.pointerInput(envId, composerKey) {
            try {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    toolbarPointerDown = true
                    toolbarTapHold = true
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.any { it.pressed })
                    } finally {
                        toolbarPointerDown = false
                    }
                }
            } finally {
                toolbarPointerDown = false
            }
        }
        val stageProgressState = animateFloatAsState(
            targetValue = if (composerExpanded) 1f else 0f,
            animationSpec = if (reducedMotion) tween(0) else TfMotion.ComposerStageFloatSpring,
            label = "composer-stage-progress",
        )
        val interpolatedComposerShape = remember(stageProgressState) {
            InterpolatedRoundedRectShape(stageProgressState, 28.dp, 24.dp)
        }
        val composerShape = if (fusedTopHeader != null) RoundedCornerShape(24.dp) else interpolatedComposerShape
        val targetFieldTop = if (compactHeight) 11.dp else 14.dp
        val hasFusedTopHeader = fusedTopHeader != null
        val composerBorder = remember(hasFusedTopHeader, c.line) {
            BorderStroke(
                width = if (hasFusedTopHeader) 0.5.dp else 1.dp,
                color = if (hasFusedTopHeader) c.line.copy(alpha = 0.85f) else c.line,
            )
        }
        val everHadCitations = remember(envId, composerKey) { booleanArrayOf(false) }
        val everHadReferences = remember(envId, composerKey) { booleanArrayOf(false) }
        val everHadAttachments = remember(envId, composerKey) { booleanArrayOf(false) }
        if (split.citations.isNotEmpty()) everHadCitations[0] = true
        if (split.references.isNotEmpty()) everHadReferences[0] = true
        if (pendingAttachments.isNotEmpty()) everHadAttachments[0] = true
        Box(Modifier.fillMaxWidth()) {
            Surface(
                Modifier.fillMaxWidth().composerPillPadding(showAnyBorderPill, reducedMotion).testTag("composer-capsule"),
                shape = composerShape,
                color = c.s1,
                contentColor = c.text,
                border = composerBorder,
            ) {
                Column {
                    if (fusedTopHeader != null) {
                        fusedTopHeader()
                    }
                    val chipStripEnter = remember(reducedMotion) {
                        if (reducedMotion) EnterTransition.None
                        else expandVertically(TfMotion.ComposerStageSizeSpring, expandFrom = Alignment.Bottom) + fadeIn(TfMotion.ComposerStageFloatSpring)
                    }
                    val chipStripExit = remember(reducedMotion) {
                        if (reducedMotion) ExitTransition.None
                        else shrinkVertically(TfMotion.ComposerStageSizeSpring, shrinkTowards = Alignment.Bottom) + fadeOut(tween(90))
                    }
                    val compactControlsEnter = remember(reducedMotion) {
                        if (reducedMotion) EnterTransition.None
                        else fadeIn(TfMotion.ComposerStageFloatSpring) + expandHorizontally(TfMotion.ComposerStageSizeSpring)
                    }
                    val compactControlsExit = remember(reducedMotion) {
                        if (reducedMotion) ExitTransition.None
                        else fadeOut(tween(65))
                    }
                    if (everHadCitations[0]) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = split.citations.isNotEmpty(),
                            enter = chipStripEnter,
                            exit = chipStripExit,
                            label = "composer-citations-strip",
                        ) {
                            val shownCitations = split.citations.ifEmpty { chipRowSnapshot.citations }
                            if (shownCitations.isNotEmpty()) {
                                CitationChips(shownCitations, { openCitation = it }, { onFullText(removeCitation(fullText, it)) })
                            }
                        }
                    }
                    if (everHadReferences[0]) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = split.references.isNotEmpty(),
                            enter = chipStripEnter,
                            exit = chipStripExit,
                            label = "composer-references-strip",
                        ) {
                            val shownReferences = split.references.ifEmpty { chipRowSnapshot.references }
                            if (shownReferences.isNotEmpty()) {
                                ThreadReferenceChips(shownReferences, { onFullText(removeThreadReference(fullText, it.contextId)) })
                            }
                        }
                    }
                    if (everHadAttachments[0]) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = pendingAttachments.isNotEmpty(),
                            enter = chipStripEnter,
                            exit = chipStripExit,
                            label = "composer-attachments-strip",
                        ) {
                            val shownAttachments = pendingAttachments.ifEmpty { chipRowSnapshot.attachments }
                            if (shownAttachments.isNotEmpty()) {
                                PendingAttachmentChips(
                                    shownAttachments,
                                    enabled = !waiting,
                                    onRemove = onRemoveAttachment,
                                    uploadProgress = uploadProgress,
                                    onReplace = onReplaceAttachment,
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .interpolatedPadding(
                                progress = stageProgressState,
                                startStart = 8.dp,
                                endStart = 0.dp,
                                startTop = 3.dp,
                                endTop = 0.dp,
                                startEnd = 4.dp,
                                endEnd = 0.dp,
                                startBottom = 3.dp,
                                endBottom = 0.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AnimatedVisibility(
                            visible = !composerExpanded,
                            enter = compactControlsEnter,
                            exit = compactControlsExit,
                        ) {
                            Box(Modifier.padding(end = 2.dp)) {
                                ComposerAttachButton(
                                    onAddUris = onAddAttachmentUris,
                                    enabled = state.canWrite && !state.busy && !waiting,
                                    modifier = Modifier.size(36.dp),
                                    onPickFiles = pickAttachments,
                                )
                            }
                        }
                        key(focus) {
                            val fieldScroll = rememberMultilineFieldScroll(
                                value = value,
                                maxLines = if (compactHeight) 2 else 6,
                                textStyle = MaterialTheme.typography.bodyLarge,
                                verticalPadding = targetFieldTop + 2.dp,
                            )
                            ComposerBasicTextField(
                                value = value,
                                onValueChange = { typed(it) },
                                readOnly = keyOffer != null,
                                maxLines = Int.MAX_VALUE,
                                baseTextStyle = MaterialTheme.typography.bodyLarge,
                                solidifyState = solidifyState,
                                ghostColor = c.muted,
                                textColor = c.text,
                                cursorBrush = SolidColor(c.accent),
                                onTextLayout = fieldScroll.onTextLayout,
                                modifier = Modifier.onPreviewKeyEvent { !acceptsInput() }
                                    .then(pasteAttachmentKeys).then(slashKeys).then(suggestionKeys).then(enterKeys).then(suggestionSwipe)
                                    .weight(1f)
                                    .then(fieldScroll.modifier(enabled = true))
                                    .focusRequester(focus)
                                    .onFocusChanged { fieldFocused = it.hasFocus },
                                decorationBox = { inner ->
                                    Box(
                                        Modifier.interpolatedPadding(
                                            progress = stageProgressState,
                                            startStart = 4.dp,
                                            endStart = 16.dp,
                                            startTop = 10.dp,
                                            endTop = targetFieldTop,
                                            startEnd = 4.dp,
                                            endEnd = 16.dp,
                                            startBottom = 10.dp,
                                            endBottom = 2.dp,
                                        ),
                                    ) {
                                        if (text.isEmpty()) Text(
                                            composerPlaceholder(
                                                state = state,
                                                isDraft = draft != null,
                                                compacting = compacting,
                                                uploadingAttachments = uploadingAttachments,
                                                awaitingTurnStart = awaitingTurnStart,
                                                providerStarting = providerStarting,
                                            ),
                                            Modifier.graphicsLayer { alpha = placeholderAlphaState.value }.then(if (ghostOn) Modifier.clearAndSetSemantics {} else Modifier),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = c.muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        PromptSuggestionPresence(ghostOn, reducedMotion) {
                                            hint.display?.let {
                                                PromptSuggestionGhost(
                                                    it,
                                                    if (!composerExpanded) 1 else promptSuggestionMaxLines(compactHeight),
                                                    ::acceptSuggestion,
                                                    ::dismissSuggestion,
                                                    offset = { dragX },
                                                )
                                            }
                                        }
                                        Box(
                                            Modifier
                                                .layout { measurable, constraints ->
                                                    val startPx = fieldIndentState.value.roundToPx().coerceAtLeast(0)
                                                    val placeable = measurable.measure(constraints.offset(horizontal = -startPx))
                                                    val width = constraints.constrainWidth(placeable.width + startPx)
                                                    layout(width, placeable.height) {
                                                        placeable.placeRelative(startPx, 0)
                                                    }
                                                }
                                                .then(fieldScroll.textModifier),
                                        ) { inner() }
                                    }
                                },
                            )
                        }
                        AnimatedVisibility(
                            visible = !composerExpanded,
                            enter = compactControlsEnter,
                            exit = compactControlsExit,
                        ) {
                            val compactModel = if (draft != null) draft.model else state.selectedModel
                            val compactShown = catalogModel(compactModel, state.models)
                            val compactInstanceId = compactShown?.instanceId ?: compactModel?.instanceId
                            val compactProvider = remember(compactInstanceId, state.providers) {
                                compactInstanceId?.let { id -> state.providers.firstOrNull { it.instanceId == id } }
                            }
                            val compactDriver = compactProvider?.driver ?: compactInstanceId
                            val compactPickerLoading = modelPickerLoading(state.models, state.connection)
                            val compactPickerEnabled = compactPickerLoading || (state.canWrite && !state.busy && state.models.isNotEmpty())
                            val compactProviderDesc = tr("Select model or provider", "切换模型或供应商账号")
                            Row(
                                modifier = Modifier.padding(start = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .height(36.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .alpha(if (compactPickerEnabled) 1f else 0.45f)
                                        .semantics { contentDescription = compactProviderDesc; role = Role.Button }
                                        .focusRing(RoundedCornerShape(18.dp))
                                        .handPointer(compactPickerEnabled)
                                        .clickable(enabled = compactPickerEnabled, role = Role.Button) { modelOpen = true }
                                        .padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    if (compactDriver != null) {
                                        ProviderAccountMark(
                                            driver = compactDriver,
                                            provider = compactProvider,
                                            catalog = state.providers,
                                            iconSize = 20.dp,
                                            badgeBorderColor = c.s1,
                                        )
                                    } else {
                                        Icon(TfIcons.Sparkle, null, Modifier.size(16.dp), tint = c.muted)
                                    }
                                    Icon(TfIcons.ChevronDown, null, Modifier.size(12.dp), tint = c.muted)
                                }
                                val showAuxStopCompact = showsAuxiliaryStopButton(state, draft != null, button.action)
                                AnimatedVisibility(
                                    visible = showAuxStopCompact,
                                    enter = if (reducedMotion) EnterTransition.None else fadeIn(TfMotion.ComposerStageFloatSpring) + scaleIn(TfMotion.SpatialSpring, initialScale = 0.86f),
                                    exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(90)) + scaleOut(TfMotion.ComposerStageFloatSpring, targetScale = 0.86f),
                                ) {
                                    AuxiliaryStopButton(
                                        enabled = state.canWrite && !stopPending,
                                        buttonSize = 36.dp,
                                        stop = stop,
                                    )
                                }
                                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                    PrimaryComposerButton(
                                        button = button,
                                        canSteer = state.canSteer,
                                        stop = stop,
                                        onSend = send,
                                        onResume = { onResume?.invoke() },
                                        onSendAndMoveOn = if (sideQuestion == null && !forkTyped) onSendAndMoveOn else null,
                                        compactSize = 36.dp,
                                        onExpandFocus = {
                                            manualExpand = true
                                            runCatching { focus.requestFocus() }
                                            softwareKeyboard?.show()
                                        },
                                    )
                                }
                            }
                        }
                    }
                    // Wide pane: the 48dp button and pill targets are paid for out of this row's own top and bottom padding, so the composer keeps its height.
                    AnimatedVisibility(
                        visible = composerExpanded,
                        enter = if (reducedMotion) EnterTransition.None else expandVertically(TfMotion.ComposerStageSizeSpring, expandFrom = Alignment.Top) + fadeIn(TfMotion.ComposerStageFloatSpring),
                        exit = if (reducedMotion) ExitTransition.None else shrinkVertically(TfMotion.ComposerStageSizeSpring, shrinkTowards = Alignment.Top) + fadeOut(tween(80)),
                    ) {
                        DisposableEffect(Unit) {
                            onDispose {
                                toolbarPointerDown = false
                                toolbarHasFocus = false
                            }
                        }
                        BoxWithConstraints(
                            Modifier
                                .fillMaxWidth()
                                .onFocusChanged { toolbarHasFocus = it.hasFocus }
                                .then(expandedToolbarPressGuard)
                                .padding(start = 10.dp, end = 6.dp, top = if (wide) 2.dp else 4.dp, bottom = if (wide) 4.dp else 6.dp),
                        ) {
                            val toolbarWidth = maxWidth
                            val wantsFollowUpInline = wide && button.offersAlternate && (fullText.isNotBlank() || hasAttachments)
                            val showFollowUpInline = wantsFollowUpInline && toolbarWidth >= 360.dp
                            val compactFollowUp = showFollowUpInline && toolbarWidth < 450.dp
                            val showAuxStopExpanded = showsAuxiliaryStopButton(state, draft != null, button.action)
                            val collapseSecondaryPickers = when {
                                showFollowUpInline && toolbarWidth < 450.dp -> true
                                draft != null && toolbarWidth < 290.dp -> true
                                showAuxStopExpanded && toolbarWidth < 300.dp -> true
                                toolbarWidth < 260.dp -> true
                                else -> false
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ComposerAttachButton(
                                    onAddUris = onAddAttachmentUris,
                                    enabled = state.canWrite && !state.busy && !waiting,
                                    modifier = Modifier.size(if (wide) 40.dp else 36.dp),
                                    onPickFiles = pickAttachments,
                                    onMenuOpenChange = { attachMenuOpen = it },
                                )
                                ComposerPickers(
                                    state,
                                    draft,
                                    onSetRuntimeMode,
                                    onSetModel,
                                    onSetModelOption,
                                    onSetModelFavorite,
                                    modelOpen = modelOpen,
                                    onModelOpenChange = { modelOpen = it },
                                    modifier = Modifier.weight(1f),
                                    registerModelPickerShortcut = false,
                                    onPopupOpenChange = { pickerPopupOpen = it },
                                    collapseSecondary = collapseSecondaryPickers,
                                    prompt = if (modelOpen) text else "",
                                    onPrompt = if (modelOpen) onText else null,
                                )
                                // Wide: the two follow-up deliveries are visible next to the button instead of behind its long press.
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = showFollowUpInline,
                                    enter = if (reducedMotion) EnterTransition.None else fadeIn(TfMotion.ComposerStageFloatSpring) + expandHorizontally(TfMotion.ComposerStageSizeSpring),
                                    exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(90)) + shrinkHorizontally(TfMotion.ComposerStageSizeSpring),
                                    label = "composer-follow-up-choice",
                                ) {
                                    FollowUpChoice(button.action, state.canSteer && !compacting, button.enabled, send, compact = compactFollowUp)
                                }
                                AnimatedVisibility(
                                    visible = showAuxStopExpanded,
                                    enter = if (reducedMotion) EnterTransition.None else fadeIn(TfMotion.ComposerStageFloatSpring) + scaleIn(TfMotion.SpatialSpring, initialScale = 0.86f),
                                    exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(90)) + scaleOut(TfMotion.ComposerStageFloatSpring, targetScale = 0.86f),
                                ) {
                                    AuxiliaryStopButton(
                                        enabled = state.canWrite && !stopPending,
                                        buttonSize = if (wide) 48.dp else 44.dp,
                                        stop = stop,
                                    )
                                }
                                PrimaryComposerButton(
                                    button = button,
                                    canSteer = state.canSteer,
                                    stop = stop,
                                    onSend = send,
                                    onResume = { onResume?.invoke() },
                                    onSendAndMoveOn = if (sideQuestion == null && !forkTyped) onSendAndMoveOn else null,
                                )
                            }
                        }
                    }
                }
            }
            ComposerBorderPillsOverlay(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 18.dp, end = 16.dp)
                    .offset(y = (-6).dp)
                    .horizontalScroll(rememberScrollState()),
                reducedMotion = reducedMotion,
                showWorkTimerPill = showWorkTimerPill,
                lastWorkStartedAt = pillSnapshot.workStartedAt,
                showAgentsPill = showAgentsPill,
                lastAgentsPill = pillSnapshot.agentsPill,
                lastAgentsRunning = pillSnapshot.agentsRunning,
                onOpenAgents = onOpenAgents,
                showTodoPill = showTodoPill,
                lastTuckedTodo = pillSnapshot.tuckedTodo,
                onUntuckTodo = onUntuckTodo,
            )
        }
    }
}

@Composable
private fun ComposerBorderPillsOverlay(
    modifier: Modifier,
    reducedMotion: Boolean,
    showWorkTimerPill: Boolean,
    lastWorkStartedAt: Long?,
    showAgentsPill: Boolean,
    lastAgentsPill: SubagentPill?,
    lastAgentsRunning: Boolean,
    onOpenAgents: (() -> Unit)?,
    showTodoPill: Boolean,
    lastTuckedTodo: TodoListItem?,
    onUntuckTodo: (() -> Unit)?,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.animation.AnimatedVisibility(
            visible = showWorkTimerPill,
            enter = if (reducedMotion) EnterTransition.None else fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)) +
                scaleIn(TfMotion.SpatialSpring, initialScale = 0.86f) +
                expandHorizontally(TfMotion.SpatialIntSizeSpring, expandFrom = Alignment.Start),
            exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(110, easing = ComposerEmphasizedAccelerate)) +
                scaleOut(tween(120, easing = ComposerEmphasizedAccelerate), targetScale = 0.88f) +
                shrinkHorizontally(tween(130, easing = ComposerEmphasizedAccelerate), shrinkTowards = Alignment.Start),
        ) {
            lastWorkStartedAt?.let { startedAt ->
                Box(Modifier.padding(end = if (showAgentsPill || showTodoPill) 6.dp else 0.dp)) {
                    ComposerWorkTimerPill(startedAt = startedAt)
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = showAgentsPill,
            enter = if (reducedMotion) EnterTransition.None else fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)) +
                scaleIn(TfMotion.SpatialSpring, initialScale = 0.86f) +
                expandHorizontally(TfMotion.SpatialIntSizeSpring, expandFrom = Alignment.Start),
            exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(110, easing = ComposerEmphasizedAccelerate)) +
                scaleOut(tween(120, easing = ComposerEmphasizedAccelerate), targetScale = 0.88f) +
                shrinkHorizontally(tween(130, easing = ComposerEmphasizedAccelerate), shrinkTowards = Alignment.Start),
        ) {
            if (lastAgentsPill != null && onOpenAgents != null) {
                Box(Modifier.padding(end = if (showTodoPill) 6.dp else 0.dp)) {
                    ComposerAgentsPill(
                        pill = lastAgentsPill,
                        running = lastAgentsRunning,
                        onClick = onOpenAgents,
                    )
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = showTodoPill,
            enter = if (reducedMotion) EnterTransition.None else fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)) +
                scaleIn(TfMotion.SpatialSpring, initialScale = 0.86f) +
                expandHorizontally(TfMotion.SpatialIntSizeSpring, expandFrom = Alignment.Start),
            exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(110, easing = ComposerEmphasizedAccelerate)) +
                scaleOut(tween(120, easing = ComposerEmphasizedAccelerate), targetScale = 0.88f) +
                shrinkHorizontally(tween(130, easing = ComposerEmphasizedAccelerate), shrinkTowards = Alignment.Start),
        ) {
            if (lastTuckedTodo != null && onUntuckTodo != null) {
                ComposerTodoPill(
                    todoList = lastTuckedTodo,
                    onClick = onUntuckTodo,
                )
            }
        }
    }
}

/**
 * `Steer | Queue` for wide layouts while a turn runs and the field has text: each segment sends that delivery, built on the same
 * [onSend] the primary button and its long-press menu use. [selected] is what the primary button does; Steer is left out when the
 * agent cannot be steered right now (then only Queue remains). Every segment is a 48dp touch target around a 32dp pill.
 */
@Composable
private fun FollowUpChoice(
    selected: ComposerPrimary,
    canSteer: Boolean,
    enabled: Boolean,
    onSend: (FollowUpMode?) -> Unit,
    compact: Boolean = false,
) {
    Row(Modifier.testTag("follow-up-choice")) {
        if (canSteer) FollowUpSegment(
            label = tr("Steer", "转向引导"),
            icon = TfIcons.Steer,
            selected = selected == ComposerPrimary.Steer,
            enabled = enabled,
            shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
            compact = compact,
        ) { onSend(FollowUpMode.Steer) }
        FollowUpSegment(
            label = tr("Queue", "排队发送"),
            icon = TfIcons.Queue,
            selected = selected == ComposerPrimary.Queue || !canSteer,
            enabled = enabled,
            shape = if (canSteer) RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp) else RoundedCornerShape(16.dp),
            compact = compact,
        ) { onSend(FollowUpMode.Queue) }
    }
}

@Composable
private fun FollowUpSegment(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    shape: Shape,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val reducedMotion = rememberAnimationsOff()
    val colorSpec = remember(reducedMotion) { tween<androidx.compose.ui.graphics.Color>(if (reducedMotion) 0 else 160, easing = ComposerEmphasizedDecelerate) }
    val bgColor by animateColorAsState(if (selected) c.text else c.s2, colorSpec, label = "followup-seg-bg")
    val iconColor by animateColorAsState(if (selected) c.bg else c.muted, colorSpec, label = "followup-seg-icon")
    val textColor by animateColorAsState(if (selected) c.bg else c.text, colorSpec, label = "followup-seg-text")
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .graphicsLayer { alpha = if (enabled) 1f else .4f }
            .focusRing()
            .handPointer(enabled)
            .semantics { contentDescription = label }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.heightIn(min = 32.dp).clip(shape).background(bgColor).padding(horizontal = if (compact) 8.dp else 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, null, Modifier.size(14.dp), tint = iconColor)
            if (!compact) {
                Text(label, style = TrefoilType.meta, color = textColor, maxLines = 1)
            }
        }
    }
}

/** Independent Stop button rendered beside Send/Steer/Queue while a run, background task or subagent is active. */
@Composable
private fun AuxiliaryStopButton(
    enabled: Boolean,
    buttonSize: Dp,
    stop: () -> Unit,
) {
    val c = Tf.colors
    val reducedMotion = rememberAnimationsOff()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reducedMotion) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow),
        label = "aux-stop-press-scale",
    )
    val stopLabel = tr("Stop", "停止")
    TfTooltip(stopLabel) {
        Surface(
            onClick = stop,
            enabled = enabled,
            interactionSource = interaction,
            shape = CircleShape,
            color = c.red.copy(alpha = 0.14f),
            contentColor = c.red,
            border = BorderStroke(1.dp, c.red.copy(alpha = 0.45f)),
            modifier = Modifier
                .size(buttonSize)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                    alpha = if (enabled) 1f else 0.4f
                }
                .testTag("composer-auxiliary-stop")
                .focusRing(CircleShape)
                .handPointer(enabled)
                .semantics { contentDescription = stopLabel; role = Role.Button },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(TfIcons.Stop, null, Modifier.size(if (buttonSize >= 44.dp) 20.dp else 18.dp), tint = c.red)
            }
        }
    }
}

/** Stop, Send, Steer, Queue or Resume. Long press offers alternate follow-up delivery and/or Send-and-move-on when available. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PrimaryComposerButton(
    button: ComposerButton,
    canSteer: Boolean,
    stop: () -> Unit,
    onSend: (FollowUpMode?) -> Unit,
    onResume: () -> Unit = {},
    onSendAndMoveOn: ((FollowUpMode?) -> Unit)? = null,
    compactSize: androidx.compose.ui.unit.Dp? = null,
    onExpandFocus: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val reducedMotion = rememberAnimationsOff()
    val scope = rememberCoroutineScope()
    val pressScale = remember { Animatable(1f) }
    val sendLift = remember { Animatable(0f) }
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    val touchPressScaleState = animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 0.92f else 1f,
        animationSpec = if (isPressed) TfMotion.PressDownSpring else TfMotion.TactileSpring,
        label = "composer-btn-touch-scale",
    )
    val latestAction by rememberUpdatedState(button.action)
    var menu by remember { mutableStateOf(false) }
    val (container, content) = when (button.action) {
        ComposerPrimary.Stop -> c.text to c.bg
        ComposerPrimary.Steer -> c.accent to c.onAccent
        ComposerPrimary.Queue -> c.accent to c.onAccent
        ComposerPrimary.Send -> c.accent to c.onAccent
        ComposerPrimary.Resume -> c.accent to c.onAccent
    }
    val buttonColorSpec = remember(reducedMotion) {
        if (reducedMotion) tween<Color>(0)
        else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 500f)
    }
    val animatedContainer by animateColorAsState(container, buttonColorSpec, label = "composer-btn-bg")
    val animatedContent by animateColorAsState(content, buttonColorSpec, label = "composer-btn-fg")
    val canMoveOn = onSendAndMoveOn != null && button.enabled && button.action != ComposerPrimary.Stop && button.action != ComposerPrimary.Resume
    val hasLongPressMenu = (button.offersAlternate || canMoveOn) && button.enabled
    // The menu only makes sense while at least one long-press option is available.
    if (menu && !hasLongPressMenu) {
        SideEffect { menu = false }
    }
    val actionDescription = when (button.action) {
        ComposerPrimary.Send -> tr("Send message", "发送消息")
        ComposerPrimary.Steer -> tr("Steer message", "转向引导消息")
        ComposerPrimary.Queue -> tr("Queue message", "排队发送消息")
        ComposerPrimary.Stop -> tr("Stop", "停止")
        ComposerPrimary.Resume -> tr("Resume thread", "恢复对话")
    }
    val longClickLabel = when {
        button.offersAlternate && canMoveOn -> tr("More send options", "更多发送选项")
        button.offersAlternate -> tr("Choose steer or queue", "选择转向引导或排队发送")
        canMoveOn -> tr("Send and open next", "发送并处理下一个")
        else -> null
    }
    val expandOnTap = !button.enabled && button.action != ComposerPrimary.Stop && button.action != ComposerPrimary.Resume && onExpandFocus != null
    val expandDescription = tr("Expand input", "展开输入框")
    val buttonSize = compactSize ?: if (LocalConversationLayout.current.wide) 48.dp else 44.dp
    val buttonSizePx = with(LocalDensity.current) { buttonSize.toPx() }
    val buttonAlpha = if (button.enabled) 1f else if (expandOnTap) .65f else .4f
    Box {
        Surface(shape = CircleShape, color = animatedContainer, contentColor = animatedContent,
            modifier = Modifier.size(buttonSize)
                .graphicsLayer {
                    val combinedScale = pressScale.value * touchPressScaleState.value
                    scaleX = combinedScale
                    scaleY = combinedScale
                    alpha = buttonAlpha
                }
                .clip(CircleShape)
                .semantics { contentDescription = if (expandOnTap) expandDescription else actionDescription; role = Role.Button }
                .focusRing().handPointer().combinedClickable(
                    interactionSource = interaction,
                    indication = LocalIndication.current,
                    enabled = button.enabled || expandOnTap,
                    onLongClickLabel = longClickLabel,
                    onLongClick = if (hasLongPressMenu) ({ menu = true }) else null,
                    onClick = {
                        if (expandOnTap) {
                            onExpandFocus?.invoke()
                            return@combinedClickable
                        }
                        val clickedAction = button.action
                        if (!reducedMotion && clickedAction != ComposerPrimary.Stop) {
                            scope.launch {
                                pressScale.snapTo(if (clickedAction == ComposerPrimary.Resume) 0.88f else 0.86f)
                                pressScale.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium))
                            }
                            if (clickedAction != ComposerPrimary.Resume) {
                                scope.launch {
                                    // Rocket-launch impulse upward through the top of the circle; skip the +0.48 snap-back
                                    // when Send is about to morph into Stop so the old arrow never ghosts in from below.
                                    sendLift.animateTo(-buttonSizePx * 0.72f, tween(115, easing = ComposerEmphasizedAccelerate))
                                    if (clickedAction == ComposerPrimary.Send || latestAction == ComposerPrimary.Stop) {
                                        sendLift.snapTo(0f)
                                    } else {
                                        sendLift.snapTo(buttonSizePx * 0.48f)
                                        sendLift.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 460f))
                                    }
                                }
                            }
                        }
                        when (clickedAction) {
                            ComposerPrimary.Stop -> stop()
                            ComposerPrimary.Resume -> onResume()
                            else -> onSend(clickedAction.followUp)
                        }
                    },
                )) {
            Box(contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = button.action,
                    transitionSpec = {
                        if (reducedMotion) {
                            ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                        } else if (initialState != ComposerPrimary.Stop && targetState == ComposerPrimary.Stop) {
                            // Claude-style launch morph: the send arrow blasts out through the top edge of the
                            // circular button while the stop square expands elastically from the center.
                            ContentTransform(
                                targetContentEnter = fadeIn(tween(130, delayMillis = 45, easing = ComposerEmphasizedDecelerate)) +
                                    scaleIn(spring(dampingRatio = 0.74f, stiffness = 520f), initialScale = 0.32f),
                                initialContentExit = slideOutVertically(tween(135, easing = ComposerEmphasizedAccelerate)) { fullHeight ->
                                    -(fullHeight + fullHeight / 3)
                                } + fadeOut(tween(110)),
                                sizeTransform = null,
                            )
                        } else if (initialState == ComposerPrimary.Stop && targetState != ComposerPrimary.Stop) {
                            ContentTransform(
                                targetContentEnter = slideInVertically(TfMotion.SpatialIntOffsetSpring) { fullHeight -> fullHeight / 2 } +
                                    fadeIn(tween(130, easing = ComposerEmphasizedDecelerate)) +
                                    scaleIn(TfMotion.SpatialSpring, initialScale = 0.78f),
                                initialContentExit = scaleOut(tween(110, easing = ComposerEmphasizedAccelerate), targetScale = 0.45f) +
                                    fadeOut(tween(95)),
                                sizeTransform = null,
                            )
                        } else {
                            ContentTransform(
                                targetContentEnter = fadeIn(TfMotion.ComposerStageFloatSpring) +
                                    scaleIn(TfMotion.SpatialSpring, initialScale = 0.72f),
                                initialContentExit = fadeOut(tween(80)) +
                                    scaleOut(TfMotion.ComposerStageFloatSpring, targetScale = 0.72f),
                                sizeTransform = null,
                            )
                        }
                    },
                    label = "composer-btn-icon",
                ) { action ->
                    val actionIcon = when (action) {
                        ComposerPrimary.Stop -> TfIcons.Stop
                        ComposerPrimary.Steer -> TfIcons.Steer
                        ComposerPrimary.Queue -> TfIcons.Queue
                        ComposerPrimary.Send -> TfIcons.Send
                        ComposerPrimary.Resume -> TfIcons.Play
                    }
                    Icon(
                        actionIcon,
                        null,
                        Modifier.size(22.dp).graphicsLayer {
                            translationY = if (action == ComposerPrimary.Stop) 0f else sendLift.value
                        },
                    )
                }
            }
        }
        TfDropdownMenu(menu && hasLongPressMenu, { menu = false }) {
            if (button.offersAlternate) {
                DropdownMenuItem(text = { Column { Text(tr("Steer message", "转向引导消息")); Text(if (canSteer) tr("Redirect the running turn now", "立即引导当前运行轮次") else tr("Not supported by this agent right now", "当前代理暂不支持此操作"), style = MaterialTheme.typography.labelSmall, color = c.muted) } },
                    leadingIcon = { Icon(TfIcons.Steer, null, Modifier.size(18.dp), tint = c.muted) }, enabled = canSteer,
                    onClick = { menu = false; onSend(FollowUpMode.Steer) })
                DropdownMenuItem(text = { Column { Text(tr("Queue message", "排队发送消息")); Text(tr("Send after the current turn finishes", "当前轮次结束后发送"), style = MaterialTheme.typography.labelSmall, color = c.muted) } },
                    leadingIcon = { Icon(TfIcons.Queue, null, Modifier.size(18.dp), tint = c.muted) },
                    onClick = { menu = false; onSend(FollowUpMode.Queue) })
            }
            if (button.offersAlternate && canMoveOn) {
                HorizontalDivider(color = c.line)
            }
            if (canMoveOn) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(tr("Send and open next", "发送并处理下一个"))
                            Text(tr("Jump to the next thread needing you", "发送后切换到下一个待处理对话"), style = MaterialTheme.typography.labelSmall, color = c.muted)
                        }
                    },
                    leadingIcon = { Icon(TfIcons.ChevronRight, null, Modifier.size(18.dp), tint = c.accent) },
                    onClick = { menu = false; onSendAndMoveOn?.invoke(button.action.followUp) },
                )
            }
        }
    }
}

/** Most queued rows the strip shows at once; more scroll inside it, so the editor and its actions stay on screen. */
internal val QUEUE_STRIP_MAX_HEIGHT = 144.dp

/**
 * User messages waiting behind the running turn: send one now, remove it, or resume a held queue. A held queue shows its
 * "Queue paused" header with Resume even when no row is listed (held automatic wakes count as held but are not rows).
 * [canWrite] already folds in a queue command in flight; [canSendNow] also holds "Send now" and Resume (a missing workspace).
 */
@Composable
internal fun QueuedMessagesStrip(
    state: ClientState,
    canWrite: Boolean,
    onCancel: (String) -> Unit,
    onSteer: (String) -> Unit,
    onResume: () -> Unit,
    canSendNow: Boolean = canWrite,
    canResume: Boolean = canSendNow,
    onEdit: ((String, String) -> Unit)? = null,
    onReorder: (String, String?) -> Unit = { _, _ -> },
) {
    val c = Tf.colors
    var editingQueued by remember(state.environment?.id, state.selectedThreadId) { mutableStateOf<QueuedMessage?>(null) }
    editingQueued?.let { target ->
        QueuedMessageEditDialog(
            initialText = target.text,
            busy = !canWrite,
            onDismiss = { editingQueued = null },
            onSave = { updated ->
                editingQueued = null
                onEdit?.invoke(target.runId, updated)
            },
        )
    }
    Surface(Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("queued-strip"), shape = RoundedCornerShape(16.dp), color = c.s2, contentColor = c.text, border = BorderStroke(1.dp, c.line)) {
        Column(Modifier.padding(vertical = 4.dp)) {
            if (state.queueHeld) Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Queue paused", "队列已暂停"), Modifier.weight(1f), style = TrefoilType.meta, color = c.amber)
                TextButton(onClick = onResume, enabled = canResume && state.canResumeThread) { Text(tr("Resume", "恢复")) }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val twoLineRow = maxWidth < 380.dp || LocalDensity.current.fontScale >= 1.25f
                Column(Modifier.heightIn(max = QUEUE_STRIP_MAX_HEIGHT).verticalScroll(rememberScrollState())) {
                    state.queuedMessages.forEachIndexed { index, queued ->
                        key(queued.runId) {
                            val moves = queuedRunMoves(state.queuedMessages, index)
                            val previewText = pastedSecretReferencesToNames(assistantCitationsToPlainText(queued.text))
                            if (twoLineRow) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        TelegramDeliveryTicks(UserMessageDeliveryStatus.SentToServer)
                                        Text(
                                            previewText,
                                            Modifier.weight(1f).padding(start = 8.dp, end = 8.dp),
                                            style = TrefoilType.preview,
                                            color = c.text,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(
                                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (moves != QueuedMoves.None) {
                                            TfIconButton(TfIcons.ChevronUp, tr("Move queued message up", "上移排队消息"), { moves.up?.let { onReorder(queued.runId, it.beforeRunId) } }, Modifier.size(32.dp), enabled = canWrite && moves.up != null, iconSize = 16.dp)
                                            TfIconButton(TfIcons.ChevronDown, tr("Move queued message down", "下移排队消息"), { moves.down?.let { onReorder(queued.runId, it.beforeRunId) } }, Modifier.size(32.dp), enabled = canWrite && moves.down != null, iconSize = 16.dp)
                                        }
                                        TextButton(onClick = { onSteer(queued.runId) }, enabled = canSendNow && queued.canSendNow) { Text(tr("Send now", "立即发送")) }
                                        if (onEdit != null) {
                                            TfIconButton(
                                                Icons.Default.Edit,
                                                tr("Edit queued message", "编辑排队消息"),
                                                { editingQueued = queued },
                                                Modifier.size(36.dp).testTag("edit-queued-${queued.runId}"),
                                                enabled = canWrite,
                                                iconSize = 16.dp,
                                                tint = c.muted,
                                            )
                                        }
                                        TfIconButton(TfIcons.Close, tr("Remove queued message", "移除排队消息"), { onCancel(queued.runId) }, Modifier.size(40.dp), enabled = canWrite, iconSize = 18.dp)
                                    }
                                }
                            } else {
                                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TelegramDeliveryTicks(UserMessageDeliveryStatus.SentToServer)
                                    Text(previewText, Modifier.weight(1f).padding(horizontal = 8.dp), style = TrefoilType.preview, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (moves != QueuedMoves.None) {
                                        TfIconButton(TfIcons.ChevronUp, tr("Move queued message up", "上移排队消息"), { moves.up?.let { onReorder(queued.runId, it.beforeRunId) } }, Modifier.size(32.dp), enabled = canWrite && moves.up != null, iconSize = 16.dp)
                                        TfIconButton(TfIcons.ChevronDown, tr("Move queued message down", "下移排队消息"), { moves.down?.let { onReorder(queued.runId, it.beforeRunId) } }, Modifier.size(32.dp), enabled = canWrite && moves.down != null, iconSize = 16.dp)
                                    }
                                    TextButton(onClick = { onSteer(queued.runId) }, enabled = canSendNow && queued.canSendNow) { Text(tr("Send now", "立即发送")) }
                                    if (onEdit != null) {
                                        TfIconButton(
                                            Icons.Default.Edit,
                                            tr("Edit queued message", "编辑排队消息"),
                                            { editingQueued = queued },
                                            Modifier.size(36.dp).testTag("edit-queued-${queued.runId}"),
                                            enabled = canWrite,
                                            iconSize = 16.dp,
                                            tint = c.muted,
                                        )
                                    }
                                    TfIconButton(TfIcons.Close, tr("Remove queued message", "移除排队消息"), { onCancel(queued.runId) }, Modifier.size(40.dp), enabled = canWrite, iconSize = 18.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Provider-native children cannot receive messages: model, status and a way back to the parent replace the composer. */
@Composable
internal fun ReadOnlySubagentBar(
    thread: ThreadSummary,
    models: List<ModelOption> = emptyList(),
    providers: List<ProviderInstance> = emptyList(),
    onOpenParent: (() -> Unit)?,
) {
    ReadOnlySubagentBarLayout(thread, fixedNow = null, models = models, providers = providers, onOpenParent = onOpenParent)
}

@Composable
internal fun ReadOnlySubagentBar(
    thread: ThreadSummary,
    now: Long,
    models: List<ModelOption> = emptyList(),
    providers: List<ProviderInstance> = emptyList(),
    onOpenParent: (() -> Unit)?,
) {
    ReadOnlySubagentBarLayout(thread, fixedNow = now, models = models, providers = providers, onOpenParent = onOpenParent)
}

@Composable
private fun ReadOnlySubagentBarLayout(
    thread: ThreadSummary,
    fixedNow: Long?,
    models: List<ModelOption>,
    providers: List<ProviderInstance>,
    onOpenParent: (() -> Unit)?,
) {
    // Stateless, so the phone path may keep exactly the old modifiers (the bar then sits directly under its parent's constraints).
    val modelLine = remember(thread, models) { threadShortModelLine(thread, models) }
    val driver = remember(thread, providers) { threadProviderDriver(thread, providers) }
    if (LocalConversationLayout.current.wide) {
        ReadingDock(top = 4.dp, bottom = 16.dp) {
            ReadOnlySubagentBarCard(thread, fixedNow, modelLine, driver, onOpenParent, Modifier)
        }
    } else {
        ReadOnlySubagentBarCard(thread, fixedNow, modelLine, driver, onOpenParent, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp, top = 4.dp))
    }
}

@Composable
private fun ReadOnlySubagentBarCard(
    thread: ThreadSummary,
    fixedNow: Long?,
    modelLine: String?,
    driver: String?,
    onOpenParent: (() -> Unit)?,
    modifier: Modifier,
) {
    val c = Tf.colors
    Surface(modifier.fillMaxWidth().testTag("readonly-subagent-bar"),
        shape = RoundedCornerShape(24.dp), color = c.s1, contentColor = c.text, border = BorderStroke(1.dp, c.line)) {
        // At a large font the button would squeeze the text to a few letters, so it takes its own full-width row.
        val stacked = LocalDensity.current.fontScale >= 1.3f
        Column(
            Modifier.padding(start = 16.dp, end = if (stacked) 16.dp else 8.dp, top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (modelLine != null) SubagentAvatar(driver.orEmpty(), tone = null, circle = 34.dp, mark = 18.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        modelLine ?: tr("Runs on its own", "独立运行中"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ReadOnlySubagentStatusText(thread = thread, fixedNow = fixedNow, hasModelLine = modelLine != null)
                }
                if (!stacked && onOpenParent != null) OutlinedButton(onClick = onOpenParent) { Text(tr("Open parent", "返回父对话")) }
            }
            if (stacked && onOpenParent != null) OutlinedButton(onClick = onOpenParent, modifier = Modifier.fillMaxWidth()) { Text(tr("Open parent", "返回父对话")) }
        }
    }
}

@Composable
private fun ComposerPickers(
    state: ClientState,
    draft: ThreadDraft?,
    onSetRuntimeMode: (RuntimeMode) -> Unit,
    onSetModel: (ModelOption) -> Unit,
    onSetModelOption: (String, Any) -> Unit,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit,
    modelOpen: Boolean,
    onModelOpenChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    registerModelPickerShortcut: Boolean = true,
    onPopupOpenChange: (Boolean) -> Unit = {},
    collapseSecondary: Boolean = false,
    prompt: String = "",
    onPrompt: ((String) -> Unit)? = null,
) {
    LocalRecompositionProbe.current?.invoke("ComposerPickers")
    val c = Tf.colors
    val mode = if (draft != null) draft.runtimeMode else state.selectedRuntimeMode
    val model = if (draft != null) draft.model else state.selectedModel
    val enabled = state.canWrite && !state.busy
    var modeOpen by remember { mutableStateOf(false) }
    var envOpen by remember { mutableStateOf(false) }
    var moreOptionsOpen by remember { mutableStateOf(false) }
    LaunchedEffect(modeOpen, envOpen, moreOptionsOpen) {
        onPopupOpenChange(modeOpen || envOpen || moreOptionsOpen)
    }
    // Ctrl+Shift+L opens the picker of the conversation on screen, under the model pill's own enabled rule (and not again while it is open).
    if (registerModelPickerShortcut) {
        RegisterShortcut(ShortcutId.ModelPicker, enabled = !modelOpen && (modelPickerLoading(state.models, state.connection) || (enabled && state.models.isNotEmpty()))) { onModelOpenChange(true) }
    }
    // The pills are Material Surfaces with onClick: each already has a 48dp touch area around its 32dp look (see ConversationTargetsTest).
    val shown = remember(model, state.models) { catalogModel(model, state.models) }
    val explicit = if (draft != null) draft.modelOptions else state.displayedModelOptions
    val effort = remember(shown, explicit, draft == null) {
        reasoningChoice(shown, explicit, threadSelection = draft == null)
    }
    val reasoning = shown?.reasoning
    val hasReasoningPill = reasoning != null && effort != null
    val hasSecondaryOptions = hasReasoningPill || draft != null
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f, fill = false).widthIn(min = 68.dp)) {
            val loading = modelPickerLoading(state.models, state.connection)
            val pillLabel = remember(shown, explicit, loading) { modelPillLabel(shown, explicit, loading) }
            val activeInstanceId = shown?.instanceId ?: model?.instanceId
            val chromeProviders = remember(state.providers) { stableProvidersForChrome(state.providers) }
            val activeProvider = remember(activeInstanceId, chromeProviders) {
                activeInstanceId?.let { id -> chromeProviders.firstOrNull { it.instanceId == id } }
            }
            val activeDriver = activeProvider?.driver ?: activeInstanceId
            TfPill(
                label = pillLabel,
                onClick = { onModelOpenChange(true) },
                icon = TfIcons.Sparkle,
                enabled = loading || (enabled && state.models.isNotEmpty()),
                contentDescription = modelPillDescription(shown, explicit, loading),
                leading = if (activeDriver != null) {
                    {
                        ProviderAccountMark(
                            driver = activeDriver,
                            provider = activeProvider,
                            catalog = chromeProviders,
                            iconSize = 16.dp,
                            badgeBorderColor = c.s2,
                        )
                    }
                } else null,
            )
            if (modelOpen) PickerContext(
                state, shown, draft?.projectId, state.selectedThreadId.takeIf { draft == null }, prompt, onPrompt ?: {},
            ) {
                ModelPickerSheet(
                    models = pickerModels(state.models, model, state.selectedProviderLocked, draft != null), providers = chromeProviders,
                    current = shown, explicit = explicit, enabled = enabled, dismiss = { onModelOpenChange(false) },
                    onSetModel = onSetModel, onSetModelOption = onSetModelOption, threadSelection = draft == null,
                    preferences = state.modelPreferences, canWriteSettings = state.canWriteSettings, onToggleFavorite = onSetModelFavorite,
                    loading = loading, runtimeMode = mode, onSetRuntimeMode = onSetRuntimeMode,
                )
            }
        }
        if (collapseSecondary && hasSecondaryOptions) {
            val onSetEnvMode = LocalThreadEnvModeUi.current.onSetEnvMode
            Box {
                TfIconPill(
                    icon = TfIcons.More,
                    onClick = { moreOptionsOpen = true },
                    contentDescription = tr("More options", "更多配置"),
                    modifier = Modifier.testTag("composer-more-options-pill"),
                    enabled = enabled,
                )
                TfDropdownMenu(moreOptionsOpen, { moreOptionsOpen = false }) {
                    if (hasReasoningPill && reasoning != null && effort != null) {
                        val choices = reasoning.selectableChoices
                        val fallbackReasoning = tr("Reasoning", "推理")
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(reasoning.label.ifBlank { fallbackReasoning })
                                    Text(effort.label, style = MaterialTheme.typography.labelSmall, color = c.muted)
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    TfIcons.effort(effortBarCount(choices.indexOfFirst { it.id == effort.id }, choices.size)),
                                    null,
                                    Modifier.size(18.dp),
                                    tint = c.muted,
                                )
                            },
                            enabled = enabled && state.models.isNotEmpty(),
                            onClick = {
                                moreOptionsOpen = false
                                onModelOpenChange(true)
                            },
                        )
                    }
                    if (draft != null) {
                        if (hasReasoningPill) HorizontalDivider(color = c.line)
                        allowedRuntimeModes(model).forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(option.label)
                                        Text(option.description, style = MaterialTheme.typography.labelSmall, color = c.muted)
                                    }
                                },
                                leadingIcon = { Icon(option.icon, null, Modifier.size(18.dp), tint = c.muted) },
                                onClick = {
                                    moreOptionsOpen = false
                                    onSetRuntimeMode(option)
                                },
                                trailingIcon = { if (option == mode) Icon(TfIcons.Check, tr("Selected", "已选择"), Modifier.size(18.dp)) },
                            )
                        }
                        HorizontalDivider(color = c.line)
                        ThreadEnvMode.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(option.localizedLabel())
                                        Text(option.localizedDescription(), style = MaterialTheme.typography.labelSmall, color = c.muted)
                                    }
                                },
                                leadingIcon = { Icon(option.icon, null, Modifier.size(18.dp), tint = c.muted) },
                                onClick = {
                                    moreOptionsOpen = false
                                    onSetEnvMode(option)
                                },
                                trailingIcon = { if (option == draft.envMode) Icon(TfIcons.Check, tr("Selected", "已选择"), Modifier.size(18.dp)) },
                            )
                        }
                    }
                }
            }
        } else {
            if (hasReasoningPill && reasoning != null && effort != null) {
                val choices = reasoning.selectableChoices
                val effortSeparator = tr(": ", "：")
                val fallbackReasoning = tr("Reasoning", "推理")
                TfIconPill(TfIcons.effort(effortBarCount(choices.indexOfFirst { it.id == effort.id }, choices.size)), { onModelOpenChange(true) },
                    enabled = enabled && state.models.isNotEmpty(), contentDescription = "${reasoning.label.ifBlank { fallbackReasoning }}$effortSeparator${effort.label}")
            }
            if (draft != null) {
                val onSetEnvMode = LocalThreadEnvModeUi.current.onSetEnvMode
                Box {
                    TfIconPill(mode?.icon ?: TfIcons.Shield, { modeOpen = true }, enabled = enabled, contentDescription = tr("Runtime mode: ${mode?.label ?: "not set"}", "运行模式：${mode?.label ?: "未设置"}"))
                    TfDropdownMenu(modeOpen, { modeOpen = false }) {
                        allowedRuntimeModes(model).forEach { option ->
                            DropdownMenuItem(text = { Column { Text(option.label); Text(option.description, style = MaterialTheme.typography.labelSmall, color = c.muted) } },
                                leadingIcon = { Icon(option.icon, null, Modifier.size(18.dp), tint = c.muted) },
                                onClick = { modeOpen = false; onSetRuntimeMode(option) },
                                trailingIcon = { if (option == mode) Icon(TfIcons.Check, tr("Selected", "已选择"), Modifier.size(18.dp)) })
                        }
                    }
                }
                // Only an unlaunched draft chooses where the thread runs; a launched thread keeps its workspace.
                Box {
                    val envLabel = draft.envMode.localizedLabel()
                    TfIconPill(draft.envMode.icon, { envOpen = true }, enabled = enabled, contentDescription = tr("Workspace: $envLabel", "工作区：$envLabel"))
                    TfDropdownMenu(envOpen, { envOpen = false }) {
                        ThreadEnvMode.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Column { Text(option.localizedLabel()); Text(option.localizedDescription(), style = MaterialTheme.typography.labelSmall, color = c.muted) } },
                                leadingIcon = { Icon(option.icon, null, Modifier.size(18.dp), tint = c.muted) },
                                onClick = { envOpen = false; onSetEnvMode(option) },
                                trailingIcon = { if (option == draft.envMode) Icon(TfIcons.Check, tr("Selected", "已选择"), Modifier.size(18.dp)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * While an agent works, every server event briefly marks the thread stale until its refetch lands, so the raw
 * `canWrite` blinks. Keep thread controls enabled through gaps shorter than [STALE_GRACE_MS] while the
 * connection itself is healthy; the client waits for freshness if one is tapped mid-gap. Any real outage
 * (disconnected, shell not ready) disables them immediately.
 */
@Composable
internal fun rememberSteadyCanWrite(state: ClientState): Boolean {
    val live = state.canWrite
    val healthy = state.canLaunchThreads
    var held by remember(state.environment?.id, state.selectedThreadId) { mutableStateOf(live) }
    LaunchedEffect(live, healthy) {
        if (live) held = true
        else if (!healthy) held = false
        else { delay(STALE_GRACE_MS); held = false }
    }
    return live || (held && healthy)
}

private const val STALE_GRACE_MS = 1_500L


private const val LOAD_EARLIER_KEY = "load-earlier"
private const val LOAD_HISTORY_KEY = "load-earlier-history"
/** Upper bound for banner, empty state, history, header, optimistic send, compaction, thinking, work and end marker. */
private const val TIMELINE_EXTRA_ITEMS = 9

/** T3's history control: a full-width secondary button at the top of the list, explicit tap only. */
@Composable
internal fun LoadEarlierTurnsRow(onClick: () -> Unit) {
    val c = Tf.colors
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag(LOAD_EARLIER_KEY),
        border = BorderStroke(1.dp, c.line), colors = ButtonDefaults.outlinedButtonColors(contentColor = c.muted)) {
        Icon(Icons.Default.KeyboardArrowUp, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(tr("Load earlier turns", "加载更早轮次"), style = TrefoilType.meta.copy(color = c.muted))
    }
}

/**
 * The server-history row above the first loaded row. Idle is a button (it also loads by itself near the top), Loading is
 * a non-interactive spinner, Error shows the reason with Retry; an error is never retried automatically.
 */
@Composable
internal fun LoadEarlierHistoryRow(state: HistoryRowState, message: String?, onClick: () -> Unit) {
    val c = Tf.colors
    val loadingLabel = tr("Loading earlier messages…", "正在加载更早消息…")
    when (state) {
        HistoryRowState.Idle -> {
            val label = tr("Load earlier messages", "加载更早消息")
            OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag(LOAD_HISTORY_KEY).semantics { contentDescription = label },
                border = BorderStroke(1.dp, c.line), colors = ButtonDefaults.outlinedButtonColors(contentColor = c.muted)) {
                Icon(Icons.Default.KeyboardArrowUp, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, style = TrefoilType.meta.copy(color = c.muted))
            }
        }
        HistoryRowState.Loading -> Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(LOAD_HISTORY_KEY).semantics(mergeDescendants = true) { contentDescription = loadingLabel },
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            WorkingSpinner(size = 18.dp, color = c.muted)
            Spacer(Modifier.width(10.dp))
            Text(loadingLabel, style = TrefoilType.meta.copy(color = c.muted))
        }
        HistoryRowState.Error -> {
            val retry = tr("Retry", "重试")
            val failed = message ?: tr("Could not load earlier messages", "无法加载更早消息")
            val retryDescription = "$retry${tr(": ", "：")}$failed"
            Column(Modifier.fillMaxWidth().testTag(LOAD_HISTORY_KEY), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(failed, style = TrefoilType.meta.copy(color = c.muted), modifier = Modifier.padding(vertical = 4.dp))
                OutlinedButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = retryDescription },
                    border = BorderStroke(1.dp, c.line), colors = ButtonDefaults.outlinedButtonColors(contentColor = c.muted)) {
                    Text(retry, style = TrefoilType.meta.copy(color = c.muted))
                }
            }
        }
    }
}

/** Launching a thread needs the shell (projects, models), not a fresh projection of whichever thread is open. `canWrite` implies it. */
internal val ClientState.canLaunchThreads: Boolean get() = canWrite || (canWriteThreads && connection == ConnectionStatus.Connected)

private fun ConversationEntry.isCompactToolActivities(): Boolean =
    this is ConversationEntry.Activities &&
        !isSubagentGroup &&
        !(activities.size == 1 && (
            activities[0].handoffRequest != null ||
                activities[0].secretRequest != null ||
                activities[0].linkRequest != null ||
                activities[0].feedbackRequest != null ||
                activities[0].answeredUserInput != null ||
                activities[0].todoList != null ||
                activities[0].structuredFailure != null ||
                activities[0].compactionInfo != null ||
                activities[0].contextHandoff != null ||
                activities[0].threadJump != null ||
                (activities[0].kind == "run_interrupt_request" &&
                    (activities[0].unresponsiveAt != null || activities[0].isRunning))
        ))

private fun ConversationEntry.isInvisibleEmptyWorkGroup(): Boolean =
    isCompactToolActivities() && (this as ConversationEntry.Activities).activities.none { it.visibleInGroup() }

/**
 * Computes the top spacing before [current] when preceded by [previous] in the conversation timeline:
 * - adjacent non-subagent tool activity groups: `2.dp`
 * - between a tool/activity group and a message: `10.dp`
 * - all other adjacent entries (messages, folds, renders, subagent groups): `14.dp`
 * - leading item (`previous == null`): `0.dp`
 */
internal fun timelineItemTopSpacingDp(previous: ConversationEntry?, current: ConversationEntry): Dp {
    if (previous == null) return 0.dp
    if (previous.isCompactToolActivities() && current.isCompactToolActivities()) return 6.dp
    if ((previous is ConversationEntry.Activities && current is ConversationEntry.Message) ||
        (previous is ConversationEntry.Message && current is ConversationEntry.Activities)
    ) return 16.dp
    return 18.dp
}

@Stable
private class ConversationCommandUiState {
    var commandNotice by mutableStateOf<String?>(null)
    var freshSessionArmed by mutableStateOf(false)
}

@Immutable
private data class CompactionUiState(
    val isCompacting: Boolean,
    val needsSyntheticDivider: Boolean,
)

@Stable
private class ComposerMenuSelectionState {
    var slashIndex by mutableIntStateOf(0)
    var mentionIndex by mutableIntStateOf(0)
    var mentionItems by mutableStateOf<List<MentionMenuItem>>(emptyList())
    private var lastSlashQuery: String? = null
    private var lastSlashCount: Int = 0
    private var lastMentionQuery: String? = null

    fun sync(slashTrigger: SlashTrigger?, slashCount: Int, mentionTrigger: MentionTrigger?) {
        val sq = slashTrigger?.query
        if (sq != lastSlashQuery || slashCount != lastSlashCount) {
            lastSlashQuery = sq
            lastSlashCount = slashCount
            slashIndex = 0
        }
        val mq = mentionTrigger?.query
        if (mq != lastMentionQuery) {
            lastMentionQuery = mq
            mentionIndex = 0
            if (mq == null) mentionItems = emptyList()
        }
    }

    fun updateMentionItems(items: List<MentionMenuItem>) {
        mentionItems = items
        if (mentionIndex >= items.size) mentionIndex = 0
    }
}

/** `/compact` typed into a thread with no messages yet: there is nothing to compact. */
private fun isCompactCommand(
    value: String,
    draft: ThreadDraft?,
    attachments: List<PendingComposerAttachment>,
    messages: List<*>,
): Boolean {
    if (draft != null || attachments.isNotEmpty() || messages.isNotEmpty()) return false
    return value.trim().equals("/compact", ignoreCase = true)
}

private fun foldConversationWithMemo(
    foldMemo: TimelineFoldMemo?,
    threadId: String?,
    messages: List<ConversationMessage>,
    activities: List<ToolActivity>,
    activeRunId: String?,
    runs: List<ConversationRun>,
    subagents: List<Subagent>,
    groupUngroupedActivities: Boolean = false,
    isChinese: Boolean = isChineseLocale(),
    hasMoreHistory: Boolean = false,
): List<ConversationEntry> =
    foldMemo?.fold(threadId, messages, activities, activeRunId, runs, subagents, groupUngroupedActivities, isChinese = isChinese, hasMoreHistory = hasMoreHistory)
        ?: foldConversationTimeline(conversationTimeline(messages, activities, groupUngroupedActivities), activeRunId, runs, subagents, hasMoreHistory)

private fun resolveConversationBackgroundWork(
    draft: ThreadDraft?,
    tasks: List<PendingBackgroundTask>,
    thinkingLabel: String?,
    hasRequests: Boolean,
    streaming: Boolean,
    activeRunId: String?,
    entries: List<ConversationEntry>,
    subagents: List<Subagent>,
): BackgroundWorkUi? =
    if (draft == null) {
        backgroundWorkStatus(
            tasks = tasks,
            thinkingLabel = thinkingLabel,
            hasRequests = hasRequests,
            streaming = streaming,
            activeRunId = activeRunId,
            visibleEntries = entries,
            subagents = subagents,
        )
    } else null

private fun isWorkGroupLive(
    activeRunId: String?,
    activities: List<ToolActivity>,
    providerSubagent: Boolean,
    isTrailingSubagentLiveGroup: Boolean = false,
): Boolean =
    (activeRunId != null && activities.firstOrNull()?.runId == activeRunId) ||
        (providerSubagent && (activities.any { it.isRunning } || isTrailingSubagentLiveGroup))

private fun computeTimelineTopSpacings(entries: List<ConversationEntry>): List<Dp> {
    if (entries.isEmpty()) return emptyList()
    var lastVisible: ConversationEntry? = null
    return List(entries.size) { index ->
        val entry = entries[index]
        val spacing = timelineItemTopSpacingDp(lastVisible, entry)
        if (!entry.isInvisibleEmptyWorkGroup()) lastVisible = entry
        spacing
    }
}

private data class OptimisticHandoffResult(
    val styles: Map<String, MessageEntranceStyle>,
    val matchedKey: String?,
    val alreadyFinished: Boolean,
    val handoffProgress: Float,
)

private class TimelineEntranceTracker {
    private var initialized = false
    private var hadInitialSnapshot = false
    private var expectingSentBubble = false
    private var optimisticShownText: String? = null
    private var optimisticAnimProgress = 0f
    private var lastTrackedEntries: List<ConversationEntry>? = null
    private val seenEntryKeys = mutableSetOf<String>()
    private val animatedMessageStyles = mutableMapOf<String, MessageEntranceStyle>()
    private val playedEntranceKeys = mutableSetOf<String>()
    private val handoffProgressByKey = mutableMapOf<String, Float>()

    fun onSubmit() {
        expectingSentBubble = true
        optimisticShownText = null
        optimisticAnimProgress = 0f
    }

    fun onOptimisticShown(text: String) {
        optimisticShownText = text.trim()
    }

    fun onOptimisticProgress(progress: Float) {
        optimisticAnimProgress = progress
    }

    fun markPlayed(key: String) {
        playedEntranceKeys.add(key)
        animatedMessageStyles.remove(key)
        handoffProgressByKey.remove(key)
    }

    fun optimisticStyleFor(id: String): MessageEntranceStyle? =
        if (id in playedEntranceKeys) null else MessageEntranceStyle.UserSend

    fun prepare(entries: List<ConversationEntry>): OptimisticHandoffResult {
        if (!initialized) {
            initialized = true
            entries.forEach { seenEntryKeys.add(it.key) }
            hadInitialSnapshot = entries.isNotEmpty()
            return OptimisticHandoffResult(emptyMap(), null, false, 0f)
        }
        val rawStyles = newlyAppendedMessageStyles(seenEntryKeys, entries, hadInitialSnapshot, expectingSentBubble)
            .filterKeys { it !in playedEntranceKeys }
        return resolveOptimisticHandoff(rawStyles, entries, optimisticShownText, optimisticAnimProgress)
    }

    fun commit(entries: List<ConversationEntry>, snapshot: OptimisticHandoffResult) {
        val matchedKey = snapshot.matchedKey
        if (matchedKey != null) {
            if (snapshot.alreadyFinished) {
                playedEntranceKeys.add(matchedKey)
            } else if (matchedKey !in handoffProgressByKey) {
                handoffProgressByKey[matchedKey] = snapshot.handoffProgress
            }
            optimisticShownText = null
            optimisticAnimProgress = 0f
            expectingSentBubble = false
        }
        if (snapshot.styles.isNotEmpty()) {
            snapshot.styles.forEach { (key, style) ->
                if (key !in playedEntranceKeys) animatedMessageStyles[key] = style
            }
            if (MessageEntranceStyle.UserSend in snapshot.styles.values) expectingSentBubble = false
        }
        if (entries.isNotEmpty()) hadInitialSnapshot = true
        if (lastTrackedEntries !== entries) {
            lastTrackedEntries = entries
            if (seenEntryKeys.size < entries.size || snapshot.styles.isNotEmpty()) {
                entries.forEach { seenEntryKeys.add(it.key) }
            }
        }
    }

    fun styleFor(key: String, snapshot: OptimisticHandoffResult): MessageEntranceStyle? =
        if (key in playedEntranceKeys) null else (snapshot.styles[key] ?: animatedMessageStyles[key])

    fun initialProgressFor(key: String, style: MessageEntranceStyle?, snapshot: OptimisticHandoffResult): Float {
        if (style != MessageEntranceStyle.UserSend) return 0f
        handoffProgressByKey[key]?.let { return it }
        return if (snapshot.matchedKey == key && !snapshot.alreadyFinished) snapshot.handoffProgress else 0f
    }
}

private fun resolveOptimisticHandoff(
    rawStyles: Map<String, MessageEntranceStyle>,
    entries: List<ConversationEntry>,
    prevOptimistic: String?,
    optimisticProgress: Float,
): OptimisticHandoffResult {
    if (prevOptimistic == null || rawStyles.isEmpty()) {
        return OptimisticHandoffResult(rawStyles, null, false, 0f)
    }
    val matchedKey = entries.asReversed().firstOrNull { entry ->
        entry is ConversationEntry.Message &&
            rawStyles[entry.key] == MessageEntranceStyle.UserSend &&
            entry.message.text.trim() == prevOptimistic
    }?.key ?: entries.asReversed().firstOrNull { entry ->
        entry is ConversationEntry.Message &&
            rawStyles[entry.key] == MessageEntranceStyle.UserSend
    }?.key ?: return OptimisticHandoffResult(rawStyles, null, false, 0f)
    val finished = optimisticProgress >= 0.85f
    return OptimisticHandoffResult(
        styles = if (finished) rawStyles - matchedKey else rawStyles,
        matchedKey = matchedKey,
        alreadyFinished = finished,
        handoffProgress = if (finished) 1f else optimisticProgress.coerceIn(0.05f, 0.84f),
    )
}

/**
 * Bridges the short gap between server send-ACK clearing `submitted` and the new `activeRunId` arriving,
 * preventing the trailing `ThinkingRow` from flashing out and immediately re-entering.
 */
private data class SendStartingBridgeState(
    val active: Boolean,
    val startsTurn: Boolean,
)

@Composable
private fun rememberSendStartingBridge(
    submitted: Boolean,
    startsTurn: Boolean,
    activeRunId: String?,
    hasRequests: Boolean,
    error: String?,
    assistantMessageCount: Int,
    scopeKey: String,
): SendStartingBridgeState {
    var bridged by remember(scopeKey) { mutableStateOf(false) }
    var bridgedStartsTurn by remember(scopeKey) { mutableStateOf(true) }
    var baselineAssistantCount by remember(scopeKey) { mutableStateOf(assistantMessageCount) }
    val rawStarting = submitted && activeRunId == null && !hasRequests
    if (rawStarting) {
        if (!bridged) {
            bridged = true
            baselineAssistantCount = assistantMessageCount
        }
        bridgedStartsTurn = startsTurn
    }
    LaunchedEffect(rawStarting, activeRunId, hasRequests, error, assistantMessageCount, scopeKey) {
        if (rawStarting) return@LaunchedEffect
        if (!bridged) return@LaunchedEffect
        if (activeRunId != null || hasRequests || error != null || assistantMessageCount > baselineAssistantCount) {
            bridged = false
        } else {
            delay(2_500L)
            bridged = false
        }
    }
    val active = rawStarting || (bridged && activeRunId == null && !hasRequests && error == null)
    return SendStartingBridgeState(
        active = active,
        startsTurn = if (rawStarting) startsTurn else bridgedStartsTurn,
    )
}

/** Narrow-parameter leaf for timeline message rows so streaming/run churn skips all settled history rows. */
@Composable
private fun TimelineMessageEntryItem(
    message: ConversationMessage,
    stacked: Boolean,
    topSpacing: Dp,
    entranceStyle: MessageEntranceStyle?,
    entranceInitialProgress: Float = 0f,
    onEntranceRevealed: (() -> Unit)? = null,
    reducedMotion: Boolean,
    showMetadata: Boolean,
    showStreamingIndicator: Boolean,
    deliveryStatus: UserMessageDeliveryStatus?,
    shareTitle: String?,
    deferArtifacts: Boolean,
    overrideArtifactFiles: List<RemoteFileReference>?,
    isMovedDivider: Boolean,
    movedMachineName: String?,
    continuesSteer: Boolean = false,
) {
    LocalRecompositionProbe.current?.invoke("TimelineMessage")
    val spacingModifier = if (topSpacing > 0.dp) Modifier.padding(top = topSpacing) else Modifier
    Box(spacingModifier) {
        if (isMovedDivider) {
            ProseBlock { ThreadMovedDivider(movedMachineName) }
        } else {
            SentMessageReveal(
                style = entranceStyle,
                reducedMotion = reducedMotion,
                onRevealed = onEntranceRevealed,
                initialProgress = entranceInitialProgress,
            ) {
                MessageRow(
                    message = message,
                    stacked = stacked,
                    showMetadata = showMetadata,
                    showStreamingIndicator = showStreamingIndicator,
                    deliveryStatus = deliveryStatus,
                    shareTitle = shareTitle,
                    deferArtifacts = deferArtifacts,
                    overrideArtifactFiles = overrideArtifactFiles,
                    freshAssistantEntrance = entranceStyle == MessageEntranceStyle.AssistantReply,
                    continuesSteer = continuesSteer,
                )
            }
        }
    }
}

private val FLOATING_PILL_SLIDE_SPRING = spring<Float>(
    dampingRatio = 0.90f,
    stiffness = 500f,
    visibilityThreshold = 0.5f,
)

/**
 * Placement-phase horizontal center offset tracker for a single floating pill slot.
 * Keeps `Animatable` reads strictly inside `layout { ... }` so horizontal recentering runs at 120Hz
 * with zero recomposition, zero width-clipping, and no spacing jump when a sibling pill exits.
 */
@Stable
private class FloatingPillSlotMotion {
    val offsetX = Animatable(0f)
    private var initialized: Boolean = false
    private var lastTarget: Float = Float.NaN
    private var snapVersion: Int = 0
    private var pendingSnap: Float = Float.NaN

    fun sync(
        visible: Boolean,
        measuredWidth: Int,
        targetCenterX: Float?,
        reducedMotion: Boolean,
        scope: kotlinx.coroutines.CoroutineScope,
    ) {
        if (!visible) {
            // Keep exiting pill anchored in place while fading out; reset once fully unmounted.
            if (measuredWidth == 0) {
                initialized = false
                lastTarget = Float.NaN
                pendingSnap = Float.NaN
                snapVersion++
            }
            return
        }
        if (measuredWidth <= 0 || targetCenterX == null) return
        if (reducedMotion || !initialized) {
            initialized = true
            lastTarget = targetCenterX
            val ver = ++snapVersion
            pendingSnap = targetCenterX
            scope.launch {
                offsetX.snapTo(targetCenterX)
                if (snapVersion == ver) pendingSnap = Float.NaN
            }
        } else if (lastTarget.isNaN() || kotlin.math.abs(targetCenterX - lastTarget) > 0.5f) {
            lastTarget = targetCenterX
            val snapFrom = pendingSnap
            val ver = ++snapVersion
            scope.launch {
                if (!snapFrom.isNaN()) offsetX.snapTo(snapFrom)
                if (snapVersion == ver) pendingSnap = Float.NaN
                offsetX.animateTo(targetCenterX, FLOATING_PILL_SLIDE_SPRING)
            }
        }
    }

    fun currentCenterX(): Float {
        // Always subscribe placement to offsetX so subsequent animations invalidate placement cleanly.
        val animated = offsetX.value
        return if (!pendingSnap.isNaN()) pendingSnap else animated
    }
}

@Composable
private fun FloatingConversationPillRow(
    showLatest: Boolean,
    isWatchMode: Boolean,
    isComposerCollapsed: () -> Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    latestContent: @Composable () -> Unit,
    expandContent: @Composable (Boolean) -> Unit,
) {
    val showExpand = !isWatchMode && isComposerCollapsed()
    val scope = rememberCoroutineScope()
    val latestMotion = remember { FloatingPillSlotMotion() }
    val expandMotion = remember { FloatingPillSlotMotion() }

    Layout(
        content = {
            Box(propagateMinConstraints = false) { latestContent() }
            if (!isWatchMode) {
                Box(propagateMinConstraints = false) { expandContent(showExpand) }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val latestPlaceable = measurables.getOrNull(0)?.measure(childConstraints)
        val expandPlaceable = measurables.getOrNull(1)?.measure(childConstraints)
        val wL = latestPlaceable?.width ?: 0
        val hL = latestPlaceable?.height ?: 0
        val wR = expandPlaceable?.width ?: 0
        val hR = expandPlaceable?.height ?: 0
        val gapPx = 8.dp.roundToPx()

        val containerWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            val natural = when {
                wL > 0 && wR > 0 -> wL + gapPx + wR
                else -> maxOf(wL, wR)
            }
            constraints.constrainWidth(natural)
        }
        val containerHeight = constraints.constrainHeight(maxOf(hL, hR))

        val targetL: Float? = when {
            !showLatest -> null
            showExpand && wR > 0 -> -(wR + gapPx) / 2f
            else -> 0f
        }
        val targetR: Float? = when {
            !showExpand -> null
            showLatest && wL > 0 -> +(wL + gapPx) / 2f
            else -> 0f
        }

        latestMotion.sync(
            visible = showLatest,
            measuredWidth = wL,
            targetCenterX = targetL,
            reducedMotion = reducedMotion,
            scope = scope,
        )
        expandMotion.sync(
            visible = showExpand,
            measuredWidth = wR,
            targetCenterX = targetR,
            reducedMotion = reducedMotion,
            scope = scope,
        )

        layout(containerWidth, containerHeight) {
            val midX = containerWidth / 2f
            if (latestPlaceable != null && wL > 0) {
                val centerX = latestMotion.currentCenterX()
                val x = kotlin.math.round(midX + centerX - wL / 2f).toInt()
                    .coerceIn(0, (containerWidth - wL).coerceAtLeast(0))
                val y = (containerHeight - hL) / 2
                latestPlaceable.placeRelative(x, y, zIndex = if (showLatest) 1f else 0f)
            }
            if (expandPlaceable != null && wR > 0) {
                val centerX = expandMotion.currentCenterX()
                val x = kotlin.math.round(midX + centerX - wR / 2f).toInt()
                    .coerceIn(0, (containerWidth - wR).coerceAtLeast(0))
                val y = (containerHeight - hR) / 2
                expandPlaceable.placeRelative(x, y, zIndex = if (showExpand) 1f else 0f)
            }
        }
    }
}

@Composable
private fun ExpandComposerPillSlot(
    visible: Boolean,
    textHolder: ComposerTextHolder,
    placeholder: String,
    enter: EnterTransition,
    exit: ExitTransition,
    onExpand: () -> Unit,
) {
    val c = Tf.colors
    AnimatedVisibility(visible = visible, enter = enter, exit = exit) {
        Surface(
            onClick = onExpand,
            modifier = Modifier.tactileSpringPress(pressedScale = 0.94f).testTag("expand-composer-pill").focusRing(RoundedCornerShape(16.dp)).handPointer(),
            shape = RoundedCornerShape(16.dp), color = c.s2, contentColor = c.text, border = BorderStroke(1.dp, c.line), shadowElevation = 2.dp,
        ) {
            Row(Modifier.height(32.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(TfIcons.Edit, null, Modifier.size(15.dp), tint = if (textHolder.text.isNotBlank()) c.accent else c.text)
                Text(placeholder, style = TrefoilType.meta.copy(color = c.text))
            }
        }
    }
}

/**
 * True while the opened conversation is still fetching or refreshing live state from the machine
 * (initial thread load, reconnect, or cached snapshot before the live synchronized marker).
 */
internal fun conversationSyncing(state: ClientState, isDraft: Boolean): Boolean {
    if (isDraft || state.selectedThreadId == null) return false
    if (state.threadError != null) return false
    if (state.busy) return true
    if (state.connection == ConnectionStatus.Connecting || state.connection == ConnectionStatus.Reconnecting) return true
    if (state.connection == ConnectionStatus.Connected) {
        if (state.shellLoaded && !state.shellLive) return true
        // When a run is already live on a connected live shell with messages on screen, brief
        // event-triggered refetches momentarily drop canRead/canWrite. Keep the header steady.
        val activelyStreamingRun = state.shellLive &&
            state.messages.isNotEmpty() &&
            (state.activeRunId != null || state.runs.any { !it.turnEnded })
        if (activelyStreamingRun) return false
        // Real T3Client holds canRead=false & canWrite=false while fetching the thread's live
        // snapshot (both when messages are empty AND when stale cached messages are displayed).
        // Also guard the case where an empty existing thread has not reached canWrite yet on a writable shell.
        val awaitingThreadSync = (!state.canRead && !state.canWrite &&
            (state.environment != null || state.shellLoaded || (state.messages.isEmpty() && state.activities.isEmpty()))) ||
            (state.messages.isEmpty() && state.activities.isEmpty() && (!state.canRead || (!state.canWrite && state.canWriteThreads)))
        if (awaitingThreadSync) return true
    }
    return false
}

/**
 * True when an existing conversation has no loaded messages only because the machine is offline
 * (so we must never mislead the user with "Nothing here yet / Send a message to get started").
 */
internal fun conversationOfflineEmpty(state: ClientState, isDraft: Boolean): Boolean {
    if (isDraft || state.selectedThreadId == null) return false
    return state.connection != ConnectionStatus.Connected && !conversationSyncing(state, isDraft = false)
}

internal fun conversationSyncLabel(state: ClientState): String = when (state.connection) {
    ConnectionStatus.Connecting -> l10n("Connecting…", "正在连接…")
    ConnectionStatus.Reconnecting -> l10n("Reconnecting…", "正在重连同步…")
    else -> l10n("Loading…", "正在加载…")
}

@Composable
private fun HeaderWorkingStatusSlot(
    working: Boolean,
    workStartedAt: Long?,
    startingLabel: String?,
    syncing: Boolean = false,
    syncLabel: String = "",
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    AnimatedVisibility(
        visible = working || syncing,
        enter = if (animationsOff) EnterTransition.None else fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)) + expandHorizontally(TfMotion.SpatialIntSizeSpring),
        exit = if (animationsOff) ExitTransition.None else fadeOut(tween(110, easing = ComposerEmphasizedAccelerate)) + shrinkHorizontally(tween(130, easing = ComposerEmphasizedAccelerate)),
    ) {
        if (working) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WorkingSpinner(size = 14.dp)
                ConversationHeaderWorkLabel(workStartedAt, startingLabel)
            }
        } else {
            Row(
                Modifier.testTag("conversation-menu-syncing"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Md3MorphingLoadingIndicator(size = 16.dp, color = c.accent)
                Text(
                    syncLabel.ifBlank { tr("Syncing…", "正在同步…") },
                    style = TrefoilType.meta,
                    color = c.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TimelineEntryItem(
    entry: ConversationEntry,
    topSpacing: Dp,
    handoff: HandoffUi,
    readOnly: Boolean,
    canInteractRequests: Boolean,
    connected: Boolean,
    selectedThreadId: String?,
    activeRunId: String?,
    providerSubagent: Boolean,
    effectiveAgents: List<Subagent>,
    canLoadActivity: Boolean,
    onLoadActivity: (String) -> Unit,
    onOpenThread: ((String) -> Unit)?,
    onOpenAgents: (() -> Unit)?,
    models: List<ModelOption> = emptyList(),
    isTrailingLiveGroup: Boolean = false,
) {
    val spacingModifier = if (topSpacing > 0.dp && !entry.isInvisibleEmptyWorkGroup()) Modifier.padding(top = topSpacing) else Modifier
    Box(spacingModifier) {
        when (entry) {
            is ConversationEntry.Message -> Unit
            is ConversationEntry.Activities -> {
                val single = entry.activities.singleOrNull()
                val handoffReq = single?.handoffRequest
                val secretReq = single?.secretRequest
                val linkReq = single?.linkRequest
                val feedbackReq = single?.feedbackRequest
                val answeredInput = single?.answeredUserInput
                val todoList = single?.todoList
                val structuredFailure = single?.structuredFailure
                val compactionInfo = single?.compactionInfo
                val contextHandoff = single?.contextHandoff
                val threadJump = single?.threadJump
                val isInterruptRow = single != null &&
                    single.kind == "run_interrupt_request" &&
                    (single.unresponsiveAt != null || single.isRunning)
                when {
                    handoffReq != null ->
                        ProseBlock { HandoffRequestCard(handoffReq, if (readOnly) HandoffUi(machineNames = handoff.machineNames) else handoff) }
                    secretReq != null ->
                        ProseBlock { SecretRequestCard(secretReq, readOnly = !canInteractRequests) }
                    linkReq != null ->
                        ProseBlock { LinkRequestCard(linkReq, readOnly = !canInteractRequests) }
                    feedbackReq != null ->
                        ProseBlock { FeedbackRequestCard(feedbackReq, readOnly = !canInteractRequests) }
                    answeredInput != null ->
                        ProseBlock { AnsweredUserInputRow(answeredInput) }
                    todoList != null ->
                        ProseBlock { TodoListCard(todoList) }
                    structuredFailure != null ->
                        ProseBlock { StructuredErrorCard(structuredFailure) }
                    compactionInfo != null ->
                        ProseBlock { ContextDividerRow(compactionInfo) }
                    contextHandoff != null ->
                        ProseBlock { ContextDividerRow(contextHandoff) }
                    threadJump != null ->
                        ProseBlock { ThreadJumpCardRow(threadJump, onOpenThread) }
                    single != null && isInterruptRow ->
                        ProseBlock {
                            ForceStopInterruptRow(
                                activity = single,
                                threadId = selectedThreadId ?: single.sourceThreadId,
                                enabled = canInteractRequests && connected,
                            )
                        }
                    else -> ProseBlock {
                        if (entry.isSubagentGroup) SubagentActivityRows(entry.activities, effectiveAgents, onOpenThread, onOpenAgents, models)
                        else WorkGroup(
                            activities = entry.activities,
                            live = isWorkGroupLive(activeRunId, entry.activities, providerSubagent, isTrailingLiveGroup && providerSubagent),
                            canLoadActivity = canLoadActivity,
                            onLoadActivity = onLoadActivity,
                            isTrailingLiveGroup = isTrailingLiveGroup,
                        )
                    }
                }
            }
            is ConversationEntry.HtmlRender -> HtmlRenderRow(entry.activity)
            is ConversationEntry.Work -> ProseBlock { CompletedWork(entry, canLoadActivity, onLoadActivity, subagents = effectiveAgents, onOpenThread = onOpenThread, onOpenAgents = onOpenAgents, models = models) }
        }
    }
}

private fun workIconVector(kind: WorkIcon): ImageVector = kind.toImageVector()

private fun resolveConversationLiveStatus(
    compacting: Boolean,
    turnEnded: Boolean,
    hasRequests: Boolean,
    activeRunId: String?,
    streaming: Boolean,
    providerStartingUi: ProviderStartingUi?,
    entries: List<ConversationEntry>,
    thinkingLabel: String?,
    providerSubagent: Boolean,
    uploadingAttachmentsLabel: String? = null,
    sendStarting: Boolean = false,
): LiveStatusSnapshot? {
    if (compacting || turnEnded || hasRequests) return null
    val lastActivities = entries.lastOrNull() as? ConversationEntry.Activities
    val activeTailTool = if (lastActivities == null || lastActivities.isSubagentGroup) null
    else if (activeRunId != null && lastActivities.activities.firstOrNull()?.runId == activeRunId) {
        lastActivities.activities.lastOrNull { it.visibleInGroup() && it.isRunning }
    } else if (activeRunId == null && providerSubagent) {
        lastActivities.activities.lastOrNull { it.visibleInGroup() && it.isRunning }
    } else null
    return when {
        uploadingAttachmentsLabel != null && activeRunId == null -> LiveStatusSnapshot(
            label = uploadingAttachmentsLabel,
            icon = TfIcons.Attach,
        )
        streaming -> LiveStatusSnapshot(label = l10n("Writing…", "正在回复…"), icon = TfIcons.Edit)
        activeTailTool != null -> LiveStatusSnapshot(
            label = conciseLiveToolStatusLabel(activeTailTool),
            icon = workIconVector(workEntryIcon(activeTailTool)),
        )
        activeRunId == null -> providerStartingUi?.let {
            LiveStatusSnapshot(label = it.label, icon = TfIcons.Reasoning, providerDriver = it.driver)
        } ?: if (sendStarting) {
            LiveStatusSnapshot(label = l10n("Thinking", "思考中"), icon = TfIcons.Reasoning)
        } else null
        providerStartingUi != null -> LiveStatusSnapshot(
            label = providerStartingUi.label,
            icon = TfIcons.Reasoning,
            providerDriver = providerStartingUi.driver,
        )
        else -> thinkingLabel?.let { LiveStatusSnapshot(label = it, icon = TfIcons.Reasoning) }
    }
}

/** The header shows a working turn for an active run, a starting provider, a running compaction, or live native subagent work. */
private fun conversationIsWorking(
    activeRunId: String?,
    providerStarting: Any?,
    compacting: Boolean,
    providerSubagentLive: Boolean = false,
): Boolean =
    activeRunId != null || providerStarting != null || compacting || providerSubagentLive

@Composable
private fun SyntheticCompactionDivider(hasVisibleEntries: Boolean, hasVisibleAfter: Boolean, headerVisible: Boolean) {
    Box(if (syntheticDividerNeedsSpacing(hasVisibleEntries, hasVisibleAfter, headerVisible)) Modifier.padding(top = 10.dp) else Modifier) {
        ProseBlock { ContextCompactionDividerRow(CompactionInfo(status = "running")) }
    }
}

private fun syntheticDividerNeedsSpacing(hasVisibleEntries: Boolean, hasVisibleAfter: Boolean, headerVisible: Boolean): Boolean =
    hasVisibleEntries || hasVisibleAfter || headerVisible

private fun resolveCompactionUiState(
    draft: ThreadDraft?,
    activities: List<ToolActivity>,
    messages: List<ConversationMessage>,
    activeRunId: String?,
    submitted: String?,
    turnEnded: Boolean,
): CompactionUiState {
    val active = findActiveCompactionActivity(activities, activeRunId)
    val compacting = isConversationCompacting(draft, activities, messages, activeRunId, submitted, turnEnded, active)
    return CompactionUiState(isCompacting = compacting, needsSyntheticDivider = compacting && active == null)
}

private fun findActiveCompactionActivity(activities: List<ToolActivity>, activeRunId: String?): ToolActivity? =
    activities.lastOrNull { activity ->
        val info = activity.compactionInfo
        info != null && (
            info.status.equals("running", ignoreCase = true) ||
                (activeRunId != null && activity.runId == activeRunId && activity.isRunning)
            )
    }

private fun isConversationCompacting(
    draft: ThreadDraft?,
    activities: List<ToolActivity>,
    messages: List<ConversationMessage>,
    activeRunId: String?,
    submitted: String?,
    turnEnded: Boolean,
    activeCompactionActivity: ToolActivity?,
): Boolean {
    if (draft != null) return false
    if (activeCompactionActivity != null) return true
    if (submitted != null && submitted.trim().equals("/compact", ignoreCase = true)) return true
    if (activeRunId == null || turnEnded) return false
    val lastUser = messages.lastOrNull { it.role == "user" }
    if (lastUser == null || !isCompactionCommandMessage(lastUser)) return false
    val settledInActiveRun = activities.any { activity ->
        val info = activity.compactionInfo
        activity.runId == activeRunId && info != null && !info.status.equals("running", ignoreCase = true)
    }
    return !settledInActiveRun
}

private fun handleComposerMenuKeyEvent(
    event: androidx.compose.ui.input.key.KeyEvent,
    slashMenuVisible: Boolean,
    slashItems: List<SlashMenuItem>,
    slashSelectedIndex: Int,
    onSlashSelectedIndex: (Int) -> Unit,
    onSelectSlash: (SlashMenuItem) -> Unit,
    onDismissSlash: () -> Unit,
    mentionActive: Boolean,
    mentionItems: List<MentionMenuItem>,
    mentionSelectedIndex: Int,
    onMentionSelectedIndex: (Int) -> Unit,
    onSelectMention: (MentionMenuItem) -> Unit,
    onDismissMention: () -> Unit,
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val isPlainConfirm = (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
        !event.isShiftPressed && !event.isCtrlPressed && !event.isMetaPressed && !event.isAltPressed
    if (slashMenuVisible && slashItems.isNotEmpty()) {
        return when {
            event.key == Key.DirectionDown -> {
                onSlashSelectedIndex((slashSelectedIndex + 1) % slashItems.size)
                true
            }
            event.key == Key.DirectionUp -> {
                onSlashSelectedIndex((slashSelectedIndex - 1 + slashItems.size) % slashItems.size)
                true
            }
            event.key == Key.Tab || isPlainConfirm -> {
                onSelectSlash(slashItems[slashSelectedIndex.coerceIn(0, slashItems.lastIndex)])
                true
            }
            event.key == Key.Escape -> {
                onDismissSlash()
                true
            }
            else -> false
        }
    }
    if (slashMenuVisible && event.key == Key.Escape) {
        onDismissSlash()
        return true
    }
    if (mentionActive && mentionItems.isNotEmpty()) {
        return when {
            event.key == Key.DirectionDown -> {
                onMentionSelectedIndex((mentionSelectedIndex + 1) % mentionItems.size)
                true
            }
            event.key == Key.DirectionUp -> {
                onMentionSelectedIndex((mentionSelectedIndex - 1 + mentionItems.size) % mentionItems.size)
                true
            }
            event.key == Key.Tab || isPlainConfirm -> {
                onSelectMention(mentionItems[mentionSelectedIndex.coerceIn(0, mentionItems.lastIndex)])
                true
            }
            event.key == Key.Escape -> {
                onDismissMention()
                true
            }
            else -> false
        }
    }
    if (mentionActive && event.key == Key.Escape) {
        onDismissMention()
        return true
    }
    return false
}

@Composable
private fun FreshSessionBanner(onCancel: () -> Unit) {
    val c = Tf.colors
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("fresh-session-banner"),
        shape = RoundedCornerShape(14.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.accent.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(TfIcons.Refresh, null, Modifier.size(16.dp), tint = c.accent)
            Text(
                tr("Your next message starts a fresh session", "下一条消息将开启全新上下文会话"),
                modifier = Modifier.weight(1f),
                style = TrefoilType.meta.copy(color = c.text),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            TfIconButton(TfIcons.Close, tr("Cancel fresh session", "取消新会话"), onCancel, Modifier.size(32.dp), iconSize = 15.dp, tint = c.muted)
        }
    }
}

internal data class SendMoveOnUi(
    val hasNext: Boolean = false,
    val onMoveNext: (() -> Unit)? = null,
)

internal val LocalSendMoveOn = compositionLocalOf { SendMoveOnUi() }

private data class PendingSentEcho(
    val id: String,
    val text: String,
    val createdAt: String?,
    val freshContext: Boolean,
    val startsTurn: Boolean,
    val idsAtSend: List<String>,
)

private class MoveOnSubmissionHolder {
    var submissionId: String? = null
}

private fun threadTitleOf(thread: ThreadSummary?): String? = thread?.title

private fun applySendOutcome(
    submissionId: String?,
    sendOutcomes: Map<String, SendOutcome>,
    moveOnState: MoveOnSubmissionHolder,
    onAccepted: () -> Unit,
    onFailed: () -> Unit,
    onMoveToNextNeedsYou: (() -> Unit)?,
) {
    val outcome = submissionId?.let { sendOutcomes[it] }
    when (outcome) {
        SendOutcome.Accepted -> {
            val shouldMoveOn = submissionId != null && moveOnState.submissionId == submissionId
            moveOnState.submissionId = null
            onAccepted()
            if (shouldMoveOn) onMoveToNextNeedsYou?.invoke()
        }
        SendOutcome.Failed -> {
            moveOnState.submissionId = null
            onFailed()
        }
        null -> Unit
    }
}

private fun bindAttachmentReplacer(
    onReplace: ((String, String, String) -> Unit)?,
    key: String,
): ((String, String) -> Unit)? = onReplace?.let { replace ->
    { localId, newPath -> replace(key, localId, newPath) }
}

private fun bindMoveOnSender(
    enabled: Boolean,
    submit: (FollowUpMode?) -> Unit,
): ((FollowUpMode?) -> Unit)? = if (enabled) submit else null

private const val HISTORY_PREFETCH_THRESHOLD = 4

/**
 * Prefetches older server history smoothly before the reader hits the very top of the timeline
 * (`firstVisibleItemIndex <= 4`), once per [ThreadHistoryState.cursorKey]. Errors stay manual-retry only.
 */
@Composable
private fun PrefetchEarlierHistoryEffect(
    listState: LazyListState,
    history: ThreadHistoryState,
    historyRow: HistoryRowState?,
    following: Boolean,
    onLoadEarlierHistory: () -> Unit,
) {
    val latestLoadHistory by rememberUpdatedState(onLoadEarlierHistory)
    var autoLoadedKey by remember(history.threadId) { mutableStateOf<Int?>(null) }
    LaunchedEffect(listState, historyRow, following, history.threadId, history.hasMore, history.load, history.supported, history.cursorKey) {
        if (following || historyRow != HistoryRowState.Idle || !history.hasMore || !history.supported || history.load != HistoryLoadState.Idle) {
            return@LaunchedEffect
        }
        snapshotFlow { listState.firstVisibleItemIndex to listState.layoutInfo.totalItemsCount }
            .distinctUntilChanged()
            .collect { (firstVisibleIndex, totalItemsCount) ->
                if (totalItemsCount > 2 && firstVisibleIndex <= HISTORY_PREFETCH_THRESHOLD && autoLoadedKey != history.cursorKey) {
                    autoLoadedKey = history.cursorKey
                    latestLoadHistory()
                }
            }
    }
}

/** Isolated request card wrapper so `Conversation(...)` stays flat for K2 DFA. */
@Composable
private fun ConversationRequestRow(
    request: RuntimeRequest,
    answerController: PendingAnswerController,
    canSend: Boolean,
    answersPending: Set<String>,
    answerRequest: RuntimeRequest?,
    answerHandler: (String, Map<String, List<String>>, Map<String, String>) -> Unit,
    respond: (String, String, Map<String, List<String>>) -> Unit,
    onDisplacedAnswers: (List<String>) -> Unit = {},
) {
    val hasCustomAnswerHandler = LocalPendingAnswerUi.current.onAnswer != null
    RequestCard(
        request = request,
        enabled = answerController.canAnswer(request.id, canSend, answersPending),
        draft = answerController.draft(request.id),
        onDraft = { change ->
            val before = answerController.draft(request.id)
            answerController.update(request.id, change)
            val displaced = displacedCustomAnswers(before, answerController.draft(request.id))
            if (displaced.isNotEmpty()) onDisplacedAnswers(displaced)
        },
        onSubmit = { answerController.submit(request, canSend, answersPending, answerHandler) },
        answering = answerRequest != null && request.id == answerRequest.id,
        respond = { id, decision, answers ->
            if (request.isAnswerable()) {
                answerController.submitDirect(id, answers, emptyMap(), canSend, answersPending) { reqId, ans, _ ->
                    respond(reqId, decision, ans)
                }
            } else {
                respond(id, decision, answers)
            }
        },
        onAnswer = if (hasCustomAnswerHandler) {
            { id, chosen, custom ->
                answerController.submitDirect(id, chosen, custom, canSend, answersPending, answerHandler)
            }
        } else null,
    )
}

/** Isolated bottom dock (handoff/workspace bars, docked todo, quick replies, answer composer, main composer). */
@Composable
private fun ConversationBottomDock(
    state: ClientState,
    rawState: ClientState,
    readOnly: Boolean,
    readOnlyNotice: String?,
    readOnlySubagent: Boolean,
    draft: ThreadDraft?,
    thread: ThreadSummary?,
    mcpSignIn: McpSignInUi,
    handoff: HandoffUi,
    selectedHandoff: ThreadHandoff?,
    workspace: ThreadWorkspaceUi,
    dockedTodoList: TodoListItem?,
    isComposerCollapsed: () -> Boolean,
    reducedMotion: Boolean,
    providerSubagent: Boolean,
    turnEnded: Boolean,
    turnStartedAt: Long?,
    effectiveAgents: List<Subagent>,
    roster: SubagentRoster? = null,
    onOpenAgents: (() -> Unit)?,
    onOpenThread: ((String) -> Unit)?,
    onOpenParent: (() -> Unit)?,
    sideChats: List<ThreadSummary>,
    deleteSideChat: ((ThreadSummary) -> Unit)?,
    answerRequest: RuntimeRequest?,
    answerController: PendingAnswerController,
    canSend: Boolean,
    answersPending: Set<String>,
    answerHandler: (String, Map<String, List<String>>, Map<String, String>) -> Unit,
    textHolder: ComposerTextHolder,
    editText: (String) -> Unit,
    waiting: Boolean,
    uploadingAttachments: Boolean = false,
    awaitingTurnStart: Boolean = false,
    providerStarting: Boolean = false,
    stopPending: Boolean,
    onSetRuntimeMode: (RuntimeMode) -> Unit,
    onSetModel: (ModelOption) -> Unit,
    onSetModelOption: (String, Any) -> Unit,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit,
    interrupt: () -> Unit,
    submit: (String, FollowUpMode?, Boolean) -> Boolean,
    queueOperationKeys: Set<String>,
    onCancelQueued: (String) -> Unit,
    onSteerQueued: (String) -> Unit,
    onReorderQueued: (String, String?) -> Unit,
    onResumeQueue: () -> Unit,
    promptSuggestions: PromptSuggestionUi,
    sideChat: SideChatUi,
    sideNotice: String?,
    onStartSideChat: (String) -> Unit,
    workspaceHold: Boolean,
    commandUi: ConversationCommandUiState,
    compacting: Boolean,
    pendingAttachments: List<PendingComposerAttachment>,
    composerAttachments: ComposerAttachmentUi,
    attachmentKey: String,
    pendingComposerFocus: Boolean,
    onFocusRequestConsumed: () -> Unit,
    sendMoveOn: SendMoveOnUi,
    waveBridge: ConversationWaveBridge,
    onDisplacedAnswers: (List<String>) -> Unit = {},
    answerDraftFullNotice: String? = null,
) {
    Column(Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
        if (ConversationHandoffAndWorkspaceBars(state, readOnly, readOnlyNotice, readOnlySubagent, thread, draft, mcpSignIn, handoff, selectedHandoff, workspace, rawState.canWriteThreads, onOpenThread)) return@Column
        val isArchivedThread = !readOnly && draft == null && thread != null && (thread.archived || thread.archivedAt != null)
        if (isArchivedThread) {
            val envId = state.environment?.id
            val onUnarchive = LocalConversationExtras.current.onUnarchiveThread
            val canRestore = envId != null && rawState.canWriteThreads && !state.busy && onUnarchive != null
            ArchivedThreadBottomBar(
                canRestore = canRestore,
                onRestore = {
                    if (envId != null && thread != null) {
                        onUnarchive?.invoke(ThreadTarget(envId, thread.id))
                    }
                },
            )
            return@Column
        }
        // Keep one dock through the slide. Its template row, sync notices and input must
        // participate in the very first measure that anchors the timeline to the bottom.
        val appearance = com.tajchert.trefoil.ui.settings.LocalClientAppearance.current
        val onSetTodoTucked = LocalConversationExtras.current.onSetTodoBarTucked
        var localTodoTucked by rememberSaveable { mutableStateOf(appearance.todoBarTucked) }
        val todoTucked = if (onSetTodoTucked != null) appearance.todoBarTucked else localTodoTucked
        fun setTodoTucked(tucked: Boolean) {
            localTodoTucked = tucked
            onSetTodoTucked?.invoke(tucked)
        }
        AnimatedVisibility(
            visible = !isComposerCollapsed(),
            enter = if (reducedMotion) EnterTransition.None else expandVertically(TfMotion.ComposerStageSizeSpring, expandFrom = Alignment.Top) +
                slideInVertically(TfMotion.SpatialIntOffsetSpring) { it / 4 } +
                fadeIn(TfMotion.ComposerStageFloatSpring),
            exit = if (reducedMotion) ExitTransition.None else shrinkVertically(TfMotion.ComposerStageSizeSpring, shrinkTowards = Alignment.Top) +
                slideOutVertically(TfMotion.SpatialIntOffsetSpring) { it / 4 } +
                fadeOut(tween(100)),
        ) {
            Column {
                val activeWorkStartedAt = if (state.activeRunId != null && !turnEnded && draft == null) turnStartedAt else null
                val composerRoster = roster
                val composerAgentsPill = remember(composerRoster) { subagentPill(composerRoster) }
                val composerAgentsRunning = (composerRoster?.liveCount ?: 0) > 0
                val todoBarShown = draft == null && dockedTodoList != null && (!todoTucked || providerSubagent)
                val fuseTodoWithComposer = !providerSubagent && answerRequest == null && todoBarShown
                val showTodoWorkTimer = !providerSubagent && activeWorkStartedAt != null
                val showTodoAgents = !providerSubagent && composerAgentsPill != null && onOpenAgents != null
                if (draft == null && dockedTodoList != null && !fuseTodoWithComposer) {
                    ConversationDockedTodoBar(
                        dockedTodoList = dockedTodoList,
                        visible = !todoTucked || providerSubagent,
                        reducedMotion = reducedMotion,
                        providerSubagent = providerSubagent,
                        onTuck = { setTodoTucked(true) },
                        showTodoWorkTimer = showTodoWorkTimer,
                        activeWorkStartedAt = activeWorkStartedAt,
                        showTodoAgents = showTodoAgents,
                        composerAgentsPill = composerAgentsPill,
                        composerAgentsRunning = composerAgentsRunning,
                        onOpenAgents = onOpenAgents,
                    )
                }
                if (!readOnly && draft == null) {
                    QuickReplies(
                        requests = state.requests,
                        enabled = { req -> answerController.canAnswer(req.id, canSend, answersPending) },
                        onChoose = { req, q, opt ->
                            val before = answerController.draft(req.id)
                            answerController.chooseQuickReply(req, q, opt, canSend, answersPending, answerHandler)
                            val displaced = displacedCustomAnswers(before, answerController.draft(req.id))
                            if (displaced.isNotEmpty()) onDisplacedAnswers(displaced)
                        },
                    )
                }
                val sideChatSnapshot = remember(state.environment?.id, attachmentKey) { object { var chats: List<ThreadSummary> = sideChats } }
                if (sideChats.isNotEmpty()) sideChatSnapshot.chats = sideChats
                val sideChatsVisible = !providerSubagent && onOpenThread != null && sideChats.isNotEmpty()
                androidx.compose.animation.AnimatedVisibility(
                    visible = sideChatsVisible,
                    enter = if (reducedMotion) EnterTransition.None else expandVertically(TfMotion.ComposerStageSizeSpring, expandFrom = Alignment.Bottom) + fadeIn(TfMotion.ComposerStageFloatSpring),
                    exit = if (reducedMotion) ExitTransition.None else shrinkVertically(TfMotion.ComposerStageSizeSpring, shrinkTowards = Alignment.Bottom) + fadeOut(tween(90)),
                    label = "composer-side-chats",
                ) {
                    val shownChats = sideChats.ifEmpty { sideChatSnapshot.chats }
                    if (onOpenThread != null && shownChats.isNotEmpty()) {
                        ReadingDock(phoneHorizontal = 12.dp, top = 4.dp) { SideChatsRow(shownChats, onOpenThread, onDelete = deleteSideChat) }
                    }
                }
                // Narrow state view and stable callbacks: streaming text deltas and context-window updates change the
                // transcript/header, not the composer's view, so the composer skips recomposition during streaming.
                val composerState = remember(TimelineSnapshotKey(state)) { state.composerView() }
                val latestState by rememberLatestClientState(state)
                val latestStateProvider = remember { { latestState } }
                val latestThreadsState = rememberUpdatedState(state.threads)
                val mentionThreadsProvider = remember { { latestThreadsState.value } }
                val latestEditText by rememberUpdatedState(editText)
                val onComposerText = remember { { value: String -> latestEditText(value) } }
                val latestInterrupt by rememberUpdatedState(interrupt)
                val onComposerStop = remember { { latestInterrupt() } }
                val latestComposerSend by rememberUpdatedState<(FollowUpMode?) -> Unit>({ mode -> submit(textHolder.text, mode, false) })
                val onComposerSend = remember { { mode: FollowUpMode? -> latestComposerSend(mode) } }
                val latestSendDirect by rememberUpdatedState<(String) -> Unit>({ direct -> submit(direct, null, false) })
                val onComposerSendDirect = remember { { direct: String -> latestSendDirect(direct) } }
                val latestStartSideChat by rememberUpdatedState(onStartSideChat)
                val onComposerSideChat = remember { { question: String -> latestStartSideChat(question) } }
                val latestAddAttachmentUris by rememberUpdatedState<(List<String>) -> Unit>({ uris -> composerAttachments.onAddUris(attachmentKey, uris) })
                val onComposerAddAttachmentUris = remember { { uris: List<String> -> latestAddAttachmentUris(uris) } }
                val latestRemoveAttachment by rememberUpdatedState<(String) -> Unit>({ id -> composerAttachments.onRemove(attachmentKey, id) })
                val onComposerRemoveAttachment = remember { { id: String -> latestRemoveAttachment(id) } }
                val latestArmFreshSession by rememberUpdatedState({ commandUi.freshSessionArmed = true })
                val onComposerArmFreshSession = remember { { latestArmFreshSession() } }
                val latestCancelFreshSession by rememberUpdatedState({ commandUi.freshSessionArmed = false })
                val onComposerCancelFreshSession = remember { { latestCancelFreshSession() } }
                val latestUntuckTodo by rememberUpdatedState({ setTodoTucked(false) })
                val onComposerUntuckTodo = remember { { latestUntuckTodo() } }
                val onComposerReplaceAttachment = remember(composerAttachments.onReplace, attachmentKey) {
                    bindAttachmentReplacer(composerAttachments.onReplace, attachmentKey)
                }
                val canMoveOn = draft == null && sendMoveOn.hasNext && sendMoveOn.onMoveNext != null
                val latestSendAndMoveOn by rememberUpdatedState<(FollowUpMode?) -> Unit>({ mode -> submit(textHolder.text, mode, true) })
                val onComposerSendAndMoveOn = remember(canMoveOn) {
                    bindMoveOnSender(canMoveOn) { mode -> latestSendAndMoveOn(mode) }
                }
                if (providerSubagent) ReadOnlySubagentBar(thread!!, state.models, state.providers, onOpenParent)
                else if (answerRequest != null) {
                    Box(Modifier.zIndex(1f)) {
                        AnswerModeComposerSlot(
                            state = composerState,
                            rawCanWrite = rawState.canWrite,
                            request = answerRequest,
                            controller = answerController,
                            canSend = canSend,
                            answersPending = answersPending,
                            stopPending = stopPending,
                            onAnswer = answerHandler,
                            onSetRuntimeMode = onSetRuntimeMode,
                            onSetModel = onSetModel,
                            onSetModelOption = onSetModelOption,
                            onSetModelFavorite = onSetModelFavorite,
                            interrupt = onComposerStop,
                            onCancelQueued = onCancelQueued,
                            onSteerQueued = onSteerQueued,
                            onReorderQueued = onReorderQueued,
                            onResumeQueue = onResumeQueue,
                            onDisplacedAnswers = onDisplacedAnswers,
                            sideNotice = answerDraftFullNotice,
                        )
                    }
                } else {
                    ComposerTextSlot(textHolder = textHolder) { currentText ->
                        Box(Modifier.zIndex(1f)) {
                            ConversationComposer(
                                composerState, draft, currentText, onComposerText, waiting, stopPending, onSetRuntimeMode, onSetModel, onSetModelOption, onSetModelFavorite,
                                stop = onComposerStop, onSend = onComposerSend, canWriteNow = rawState.canWrite,
                                wide = LocalConversationLayout.current.wide,
                                queueBusy = stopKey(state.environment?.id, state.selectedThreadId) in queueOperationKeys,
                                onCancelQueued = onCancelQueued, onSteerQueued = onSteerQueued, onReorderQueued = onReorderQueued, onResumeQueue = onResumeQueue,
                                promptSuggestions = promptSuggestions, sideInFlight = sideChat.inFlight, sideNotice = sideNotice,
                                onStartSideChat = onComposerSideChat,
                                resumePending = waveBridge.resumePending,
                                onResume = waveBridge.onResume,
                                forkAvailable = waveBridge.forkAvailable,
                                forkBusy = waveBridge.forkBusy,
                                onFork = waveBridge.triggerFork,
                                sendHeldNotice = WORKSPACE_MISSING_SEND_NOTICE.takeIf { workspaceHold },
                                commandNotice = commandUi.commandNotice, compacting = compacting,
                                freshSessionArmed = commandUi.freshSessionArmed,
                                onArmFreshSession = onComposerArmFreshSession,
                                onCancelFreshSession = onComposerCancelFreshSession,
                                pendingAttachments = pendingAttachments, uploadProgress = composerAttachments.uploadProgress,
                                attachmentError = composerAttachments.error,
                                onAddAttachmentUris = onComposerAddAttachmentUris,
                                onRemoveAttachment = onComposerRemoveAttachment,
                                requestFocusOnExpand = pendingComposerFocus, onFocusRequestConsumed = onFocusRequestConsumed,
                                activeWorkStartedAt = if (todoBarShown && !fuseTodoWithComposer) null else activeWorkStartedAt,
                                agentsPill = if ((todoBarShown && !fuseTodoWithComposer) || draft != null || onOpenAgents == null) null else composerAgentsPill,
                                agentsRunning = composerAgentsRunning, onOpenAgents = onOpenAgents,
                                tuckedTodo = if (draft == null && todoTucked) dockedTodoList else null,
                                onUntuckTodo = onComposerUntuckTodo,
                                onSendDirect = onComposerSendDirect,
                                onReplaceAttachment = onComposerReplaceAttachment,
                                onSendAndMoveOn = onComposerSendAndMoveOn,
                                fusedTopHeader = if (fuseTodoWithComposer && dockedTodoList != null) ({
                                    val pillClearanceState = animateDpAsState(
                                        targetValue = if (showTodoWorkTimer || showTodoAgents) 8.dp else 0.dp,
                                        animationSpec = if (reducedMotion) tween(0) else TfMotion.ComposerStageDpSpring,
                                        label = "fused-todo-pill-clearance",
                                    )
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .layout { measurable, constraints ->
                                                val topPx = pillClearanceState.value.roundToPx().coerceAtLeast(0)
                                                val placeable = measurable.measure(constraints.offset(vertical = -topPx))
                                                layout(placeable.width, constraints.constrainHeight(placeable.height + topPx)) {
                                                    placeable.placeRelative(0, topPx)
                                                }
                                            },
                                    ) {
                                        DockedTodoProgressBar(
                                            todoList = dockedTodoList,
                                            onTuck = { setTodoTucked(true) },
                                            fusedWithComposer = true,
                                        )
                                    }
                                }) else null,
                                uploadingAttachments = uploadingAttachments,
                                awaitingTurnStart = awaitingTurnStart,
                                providerStarting = providerStarting,
                                latestState = latestStateProvider,
                                mentionThreadsProvider = mentionThreadsProvider,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Non-inline scope isolating `textHolder.text` reads strictly to [ConversationComposer]. */
@Composable
private fun ComposerTextSlot(
    textHolder: ComposerTextHolder,
    content: @Composable (String) -> Unit,
) {
    content(textHolder.text)
}

/** Isolated slot for answer-mode composer so `Conversation(...)` stays flat for K2. */
@Composable
private fun AnswerModeComposerSlot(
    state: ClientState,
    rawCanWrite: Boolean,
    request: RuntimeRequest,
    controller: PendingAnswerController,
    canSend: Boolean,
    answersPending: Set<String>,
    stopPending: Boolean,
    onAnswer: (String, Map<String, List<String>>, Map<String, String>) -> Unit,
    onSetRuntimeMode: (RuntimeMode) -> Unit,
    onSetModel: (ModelOption) -> Unit,
    onSetModelOption: (String, Any) -> Unit,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit,
    interrupt: () -> Unit,
    onCancelQueued: (String) -> Unit,
    onSteerQueued: (String) -> Unit,
    onReorderQueued: (String, String?) -> Unit,
    onResumeQueue: () -> Unit,
    onDisplacedAnswers: (List<String>) -> Unit = {},
    sideNotice: String? = null,
) {
    val answerDraftNow = controller.draft(request.id)
    val question = answerDraftNow.activeQuestion(request) ?: return
    val mode = buildAnswerComposerMode(request, controller, canSend, answersPending, onAnswer) ?: return
    val text = answerDraftNow.composerText(request)
    val waiting = controller.isAnswering(request.id, answersPending)
    AnswerComposerBar(
        state = state,
        text = text,
        onText = { typed ->
            val before = controller.draft(request.id)
            controller.update(request.id) { it.withCustom(question, typed) }
            val displaced = displacedCustomAnswers(before, controller.draft(request.id))
            if (displaced.isNotEmpty()) onDisplacedAnswers(displaced)
        },
        waiting = waiting,
        mode = mode,
        sideNotice = sideNotice,
        onSetRuntimeMode = onSetRuntimeMode,
        onSetModel = onSetModel,
        onSetModelOption = onSetModelOption,
        onSetModelFavorite = onSetModelFavorite,
    )
}

@Composable
private fun AnswerComposerBar(
    state: ClientState,
    text: String,
    onText: (String) -> Unit,
    waiting: Boolean,
    mode: AnswerComposerMode,
    sideNotice: String? = null,
    onSetRuntimeMode: (RuntimeMode) -> Unit,
    onSetModel: (ModelOption) -> Unit,
    onSetModelOption: (String, Any) -> Unit,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit,
) {
    val c = Tf.colors
    val compactHeight = LocalCompactHeight.current
    val layout = LocalConversationLayout.current
    val answerScopeKey = remember(state.environment?.id, state.selectedThreadId, mode.placeholder) {
        "${state.environment?.id}:${state.selectedThreadId}"
    }
    var modelOpen by rememberSaveable(answerScopeKey, key = "answer-composer-model-open") { mutableStateOf(false) }
    var edit by remember(answerScopeKey) { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val value = if (edit.text == text) edit else TextFieldValue(text, TextRange(text.length))
    fun edited(next: TextFieldValue) {
        edit = next
        if (next.text != text) onText(next.text)
    }
    val enterKeys = Modifier.onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        val key = ComposerEnterKey(
            isEnter = event.key == Key.Enter || event.key == Key.NumPadEnter,
            isDown = event.type == KeyEventType.KeyDown,
            repeatCount = platformKeyRepeatCount(native),
            shift = event.isShiftPressed,
            alt = event.isAltPressed,
            ctrl = event.isCtrlPressed,
            meta = event.isMetaPressed,
            hardware = isHardwareKeyboardEvent(native),
            composing = value.composition != null,
        )
        when (composerEnterDecision(key, canSend = mode.canAdvance)) {
            ComposerEnterDecision.Ignore -> false
            ComposerEnterDecision.Swallow -> true
            ComposerEnterDecision.Send, ComposerEnterDecision.SendAndMoveOn -> {
                mode.onAdvance()
                true
            }
            ComposerEnterDecision.Newline -> {
                if (key.isDown && mode.fieldEnabled) edited(value.withLineBreak())
                true
            }
        }
    }
    val noticeStyle = TrefoilType.meta.copy(color = c.muted)
    ReadingDock(phoneHorizontal = 12.dp, top = 0.dp, bottom = if (compactHeight) 8.dp else 16.dp) {
        if (sideNotice != null) {
            Text(sideNotice, Modifier.padding(start = 6.dp, bottom = 6.dp).testTag("side-chat-notice"), style = noticeStyle.copy(color = c.red))
        }
        if (waiting) Text(tr("Waiting for server confirmation…", "正在等待服务端确认…"), Modifier.padding(start = 6.dp, bottom = 6.dp), style = noticeStyle)
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
        ) {
            Column {
                BasicTextField(
                    value = value,
                    onValueChange = ::edited,
                    maxLines = if (compactHeight) 2 else 6,
                    enabled = mode.fieldEnabled,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    modifier = enterKeys.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = if (compactHeight) 10.dp else 14.dp, bottom = 2.dp),
                    decorationBox = { inner ->
                        Box {
                            if (text.isEmpty()) {
                                Text(mode.placeholder, style = MaterialTheme.typography.bodyLarge, color = c.muted)
                            }
                            inner()
                        }
                    },
                )
                Row(
                    Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp, top = if (layout.wide) 2.dp else 4.dp, bottom = if (layout.wide) 4.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ComposerPickers(state, null, onSetRuntimeMode, onSetModel, onSetModelOption, onSetModelFavorite, modelOpen = modelOpen, onModelOpenChange = { modelOpen = it }, modifier = Modifier.weight(1f))
                    AnswerComposerButton(mode)
                }
            }
        }
    }
}

/** "Next" or "Answer": a labelled pill in the primary button's place, so the step is readable without an icon. */
@Composable
private fun AnswerComposerButton(mode: AnswerComposerMode) {
    val c = Tf.colors
    val shape = RoundedCornerShape(22.dp)
    Surface(
        onClick = mode.onAdvance,
        enabled = mode.canAdvance,
        shape = shape,
        color = c.accent,
        contentColor = c.onAccent,
        modifier = Modifier
            .height(if (LocalConversationLayout.current.wide) 48.dp else 44.dp)
            .alpha(if (mode.canAdvance) 1f else .4f)
            .focusRing(shape)
            .handPointer(mode.canAdvance)
            .semantics { contentDescription = mode.label; role = Role.Button }
            .testTag("answer-composer-button"),
    ) {
        Box(Modifier.fillMaxHeight().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            Text(mode.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}


@Composable
private fun resolveConversationTitleText(isDraft: Boolean, thread: ThreadSummary?): String =
    if (isDraft) tr("New thread", "新建对话")
    else thread?.title?.ifBlank { tr("Untitled conversation", "无标题对话") } ?: tr("Conversation", "对话")

@Composable
private fun resolveStartingLabelText(isCompacting: Boolean, startingUi: ProviderStartingUi?): String? =
    if (isCompacting) tr("Compacting", "压缩中") else startingUi?.label

private fun hasActiveConversationSpinners(
    isWatchMode: Boolean,
    conversationWorking: Boolean,
    streaming: Boolean,
    historyRow: HistoryRowState?,
    roster: SubagentRoster?,
    hasBackgroundWork: Boolean,
): Boolean = !isWatchMode && (
    conversationWorking ||
        streaming ||
        historyRow == HistoryRowState.Loading ||
        (roster?.liveCount ?: 0) > 0 ||
        hasBackgroundWork
    )

private fun entryShowsMetadata(entry: ConversationEntry, metadataIds: Set<String>): Boolean =
    entry is ConversationEntry.Message && entry.message.id in metadataIds

private fun entryDeliveryStatus(
    entry: ConversationEntry,
    statuses: Map<String, UserMessageDeliveryStatus>,
): UserMessageDeliveryStatus? =
    if (entry is ConversationEntry.Message && entry.message.role == "user") statuses[entry.message.id] else null

private class ComposerBorderPillSnapshot(
    var workStartedAt: Long?,
    var agentsPill: SubagentPill?,
    var agentsRunning: Boolean,
    var tuckedTodo: TodoListItem?,
)

private class ComposerChipRowSnapshot(
    var citations: List<AssistantCitation>,
    var references: List<ThreadReference>,
    var attachments: List<PendingComposerAttachment>,
)

/** Reuses the previous `Set` reference (`===`) when content is equal across streaming recompositions. */
private class StableSetMemo<T> {
    private var lastSet: Set<T> = emptySet()
    private var initialized: Boolean = false

    fun stabilize(next: Set<T>): Set<T> {
        if (initialized && (next === lastSet || next == lastSet)) {
            return lastSet
        }
        initialized = true
        lastSet = next
        return next
    }
}

/**
 * Reuses the previous `List<ConversationEntry>` slice reference (`===`) whenever every element in
 * `[fromIndex, toIndex)` is referentially identical (`===`), scanning from the trailing end first so
 * streaming tail updates mismatch in O(1) while settled prefixes short-circuit downstream `remember(shownBefore)`.
 */
internal class TimelineSliceMemo {
    private var lastSlice: List<ConversationEntry> = emptyList()

    fun slice(source: List<ConversationEntry>, fromIndex: Int, toIndex: Int): List<ConversationEntry> {
        val targetSize = (toIndex - fromIndex).coerceAtLeast(0)
        if (targetSize == 0) {
            if (lastSlice.isNotEmpty()) lastSlice = emptyList()
            return emptyList()
        }
        val prev = lastSlice
        if (prev.size == targetSize && sameSliceReferencesFromEnd(prev, source, fromIndex, targetSize)) {
            return prev
        }
        val fresh = ArrayList<ConversationEntry>(targetSize)
        for (i in fromIndex until (fromIndex + targetSize)) {
            fresh.add(source[i])
        }
        lastSlice = fresh
        return fresh
    }

    private fun sameSliceReferencesFromEnd(
        prev: List<ConversationEntry>,
        source: List<ConversationEntry>,
        fromIndex: Int,
        size: Int,
    ): Boolean {
        for (offset in (size - 1) downTo 0) {
            if (prev[offset] !== source[fromIndex + offset]) return false
        }
        return true
    }
}

/**
 * Caches `entries.count { it.startsUserTurn }` across streaming tail updates when only the trailing
 * entry instance changed and its `startsUserTurn` flag is unchanged (e.g. assistant token deltas).
 */
internal class TurnCountMemo {
    private var lastEntries: List<ConversationEntry> = emptyList()
    private var lastCount: Int = 0

    fun resolve(entries: List<ConversationEntry>): Int {
        val prev = lastEntries
        if (prev === entries) return lastCount
        val size = entries.size
        if (size > 0 && prev.size == size) {
            val lastIdx = size - 1
            if (prev[lastIdx].startsUserTurn == entries[lastIdx].startsUserTurn &&
                samePrefixRefsFromEnd(prev, entries, lastIdx)
            ) {
                lastEntries = entries
                return lastCount
            }
        }
        val count = entries.count { it.startsUserTurn }
        lastEntries = entries
        lastCount = count
        return count
    }
}

/**
 * Memoizes [liveTimelineIndex] across streaming tail updates when only the trailing entry instance
 * changed without altering its run ownership or streaming flag.
 */
internal class LiveTimelineIndexMemo {
    private var lastEntries: List<ConversationEntry> = emptyList()
    private var lastActiveRunId: String? = null
    private var lastHeaderIndex: Int? = null
    private var lastResult: Int? = null

    fun resolve(
        entries: List<ConversationEntry>,
        activeRunId: String?,
        headerIndex: Int?,
    ): Int? {
        val prev = lastEntries
        if (prev === entries && lastActiveRunId == activeRunId && lastHeaderIndex == headerIndex) {
            return lastResult
        }
        val size = entries.size
        if (size > 0 &&
            prev.size == size &&
            lastActiveRunId == activeRunId &&
            lastHeaderIndex == headerIndex
        ) {
            val lastIdx = size - 1
            val prevLast = prev[lastIdx]
            val nextLast = entries[lastIdx]
            val sameStreaming = (prevLast as? ConversationEntry.Message)?.message?.streaming ==
                (nextLast as? ConversationEntry.Message)?.message?.streaming
            val sameRun = activeRunId == null ||
                prevLast.belongsToRunId(activeRunId) == nextLast.belongsToRunId(activeRunId)
            if (sameStreaming && sameRun && samePrefixRefsFromEnd(prev, entries, lastIdx)) {
                lastEntries = entries
                return lastResult
            }
        }
        val result = liveTimelineIndex(entries, activeRunId, headerIndex)
        lastEntries = entries
        lastActiveRunId = activeRunId
        lastHeaderIndex = headerIndex
        lastResult = result
        return result
    }
}

private fun ConversationEntry.belongsToRunId(runId: String): Boolean = when (this) {
    is ConversationEntry.Message -> message.runId == runId
    is ConversationEntry.Activities -> activities.any { it.runId == runId }
    is ConversationEntry.HtmlRender -> activity.runId == runId
    is ConversationEntry.Work -> this.runId == runId
}

/**
 * Reuses the computed [TimelineWindow] metadata across streaming tail updates when only the
 * trailing entry instance changed and `entries.size`, `liveIndex`, and visible turn bounds are
 * unchanged, avoiding per-frame `entries.indices.filter` allocations.
 */
internal class TimelineWindowMemo {
    private var lastEntries: List<ConversationEntry> = emptyList()
    private var lastVisibleTurns: Int = -1
    private var lastKeepFrom: Int? = null
    private var lastWindow: TimelineWindow = TimelineWindow(emptyList(), 0, 0)

    fun resolve(
        entries: List<ConversationEntry>,
        visibleTurns: Int,
        keepFrom: Int?,
    ): TimelineWindow {
        val prev = lastEntries
        if (prev === entries && lastVisibleTurns == visibleTurns && lastKeepFrom == keepFrom) {
            return lastWindow
        }
        val size = entries.size
        if (size > 0 &&
            prev.size == size &&
            lastVisibleTurns == visibleTurns &&
            lastKeepFrom == keepFrom
        ) {
            val lastIdx = size - 1
            if (prev[lastIdx].startsUserTurn == entries[lastIdx].startsUserTurn &&
                samePrefixRefsFromEnd(prev, entries, lastIdx)
            ) {
                val hidden = lastWindow.hiddenCount
                val visible = if (hidden == 0) entries else entries.subList(hidden, size)
                val patched = if (lastWindow.visible === visible) {
                    lastWindow
                } else {
                    TimelineWindow(visible, hidden, lastWindow.hiddenTurns)
                }
                lastEntries = entries
                lastWindow = patched
                return patched
            }
        }
        val fresh = windowConversationTimeline(entries, visibleTurns, keepFrom)
        lastEntries = entries
        lastVisibleTurns = visibleTurns
        lastKeepFrom = keepFrom
        lastWindow = fresh
        return fresh
    }
}

/**
 * Reuses the computed `List<Dp>` of top spacings when only the trailing entry instance changed
 * (e.g. streaming assistant message text delta or in-place tool output delta) without changing
 * the trailing item's spacing relative to the last visible entry before it.
 */
internal class TimelineTopSpacingsMemo {
    private var lastEntries: List<ConversationEntry> = emptyList()
    private var lastSpacings: List<Dp> = emptyList()

    fun resolve(entries: List<ConversationEntry>): List<Dp> {
        val size = entries.size
        if (size == 0) {
            if (lastEntries.isNotEmpty()) {
                lastEntries = emptyList()
                lastSpacings = emptyList()
            }
            return emptyList()
        }
        val prev = lastEntries
        if (prev === entries) return lastSpacings
        if (prev.size == size) {
            val lastIdx = size - 1
            val prevLastVisible = lastVisibleBefore(prev, lastIdx)
            if (timelineItemTopSpacingDp(prevLastVisible, prev[lastIdx]) ==
                timelineItemTopSpacingDp(prevLastVisible, entries[lastIdx]) &&
                samePrefixRefsFromEnd(prev, entries, lastIdx)
            ) {
                lastEntries = entries
                return lastSpacings
            }
        }
        val fresh = computeTimelineTopSpacings(entries)
        lastEntries = entries
        lastSpacings = fresh
        return fresh
    }

    private fun lastVisibleBefore(list: List<ConversationEntry>, endExclusive: Int): ConversationEntry? {
        for (i in (endExclusive - 1) downTo 0) {
            val entry = list[i]
            if (!entry.isInvisibleEmptyWorkGroup()) return entry
        }
        return null
    }
}

private fun samePrefixRefsFromEnd(
    a: List<ConversationEntry>,
    b: List<ConversationEntry>,
    endExclusive: Int,
): Boolean {
    if (endExclusive <= b.lastIndex && b.sharesRowsExcept(a, b.lastIndex)) return true
    for (i in (endExclusive - 1) downTo 0) {
        if (a[i] !== b[i]) return false
    }
    return true
}

/** Shape that defers reading animated corner radius [progress] to outline/draw time. */
private class InterpolatedRoundedRectShape(
    private val progress: State<Float>,
    private val startRadius: Dp,
    private val endRadius: Dp,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radiusPx = with(density) {
            androidx.compose.ui.unit.lerp(startRadius, endRadius, progress.value.coerceIn(0f, 1f)).toPx()
        }
        return Outline.Rounded(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = size.height,
                cornerRadius = CornerRadius(radiusPx, radiusPx),
            ),
        )
    }
}

@Composable
internal fun Modifier.composerPillPadding(hasPills: Boolean, reducedMotion: Boolean): Modifier {
    val overhang = animateDpAsState(
        targetValue = if (hasPills) 10.dp else 2.dp,
        animationSpec = if (reducedMotion) tween(0) else TfMotion.ComposerStageDpSpring,
        label = "composer-pill-overhang",
    )
    // Only the space above the capsule moves. Leave the text field and toolbar composed.
    return layout { measurable, constraints ->
        val top = overhang.value.roundToPx().coerceIn(0, constraints.maxHeight)
        val child = measurable.measure(constraints.offset(vertical = -top))
        layout(child.width, child.height + top) { child.placeRelative(0, top) }
    }
}

/** Defers reading animated padding [progress] to the layout phase to avoid recomposing composer children. */
private fun Modifier.interpolatedPadding(
    progress: State<Float>,
    startStart: Dp,
    endStart: Dp,
    startTop: Dp,
    endTop: Dp,
    startEnd: Dp,
    endEnd: Dp,
    startBottom: Dp,
    endBottom: Dp,
): Modifier = layout { measurable, constraints ->
    val p = progress.value.coerceIn(0f, 1f)
    val startPx = androidx.compose.ui.unit.lerp(startStart, endStart, p).roundToPx()
    val endPx = androidx.compose.ui.unit.lerp(startEnd, endEnd, p).roundToPx()
    val topPx = androidx.compose.ui.unit.lerp(startTop, endTop, p).roundToPx()
    val bottomPx = androidx.compose.ui.unit.lerp(startBottom, endBottom, p).roundToPx()
    val horizontal = startPx + endPx
    val vertical = topPx + bottomPx
    val placeable = measurable.measure(constraints.offset(-horizontal, -vertical))
    val width = constraints.constrainWidth(placeable.width + horizontal)
    val height = constraints.constrainHeight(placeable.height + vertical)
    layout(width, height) {
        placeable.placeRelative(startPx, topPx)
    }
}

/** Isolates [solidifyState] reads so accepted-suggestion color transitions only recompose the text field itself. */
@Composable
private fun ComposerBasicTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    maxLines: Int,
    baseTextStyle: TextStyle,
    solidifyState: State<Float>,
    ghostColor: Color,
    textColor: Color,
    cursorBrush: Brush,
    onTextLayout: (TextLayoutResult) -> Unit,
    modifier: Modifier,
    readOnly: Boolean = false,
    decorationBox: @Composable (@Composable () -> Unit) -> Unit,
) {
    val progress = solidifyState.value
    val fieldColor = if (progress >= 1f) textColor else lerp(ghostColor, textColor, progress)
    val textStyle = remember(baseTextStyle, fieldColor) {
        if (baseTextStyle.color == fieldColor) baseTextStyle else baseTextStyle.copy(color = fieldColor)
    }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        readOnly = readOnly,
        maxLines = maxLines,
        textStyle = textStyle,
        cursorBrush = cursorBrush,
        onTextLayout = onTextLayout,
        modifier = modifier,
        decorationBox = decorationBox,
    )
}

/**
 * Isolated holder bundling Wave 1 + Wave 2 conversation capabilities (thread resume, `/fork` & reply fork,
 * workspace file links, and pasted-key send hold) so `Conversation(...)` stays well within K2 DFA limits.
 */
@Stable
private class ConversationWaveBridge(
    val resumePending: Boolean,
    val onResume: (() -> Unit)?,
    val forkAvailable: Boolean,
    val forkBusy: Boolean,
    val forkReply: ForkReply?,
    val triggerFork: () -> Boolean,
    val fileLinks: FileLinks?,
    val pastedKeyHold: Boolean,
)

@Composable
private fun rememberConversationWaveBridge(
    state: ClientState,
    draft: ThreadDraft?,
    readOnly: Boolean,
    selectedHandoff: ThreadHandoff?,
    deferSlideTimeline: Boolean,
    resumeOperationKeys: Set<String>,
    onResumeThread: ((ThreadTarget, String) -> Unit)?,
    onResumeQueue: () -> Unit,
    onForkFromPoint: ((ThreadTarget, ThreadForkPoint) -> Unit)?,
    onOpenFileDiff: ((TurnFile) -> Unit)?,
    onOpenWorkspaceFile: ((String) -> Unit)?,
    onForkNotice: (String) -> Unit,
): ConversationWaveBridge {
    val envId = state.environment?.id
    val threadId = state.selectedThreadId
    val isDraft = draft != null
    val thread = remember(isDraft, state.threads, state.archived.threads, threadId) {
        if (isDraft) null else state.findThread(threadId)
    }
    val parentFileLinks = LocalFileLinks.current
    val needLocalFileLinks = parentFileLinks == null && !deferSlideTimeline && !readOnly && !isDraft &&
        (onOpenFileDiff != null || onOpenWorkspaceFile != null)
    val project = remember(needLocalFileLinks, state.projects, state.archived.projects, draft?.projectId, thread?.projectId) {
        if (needLocalFileLinks) state.findProject(draft?.projectId ?: thread?.projectId) else null
    }
    val cwd = remember(needLocalFileLinks, thread, project, state.projects, state.threads, threadId, draft) {
        if (!needLocalFileLinks) null
        else thread?.workspaceCwd(project)?.takeIf { it.isNotBlank() }
            ?: activeWorkspaceCwd(state, draft).takeIf { it.isNotBlank() }
    }
    val latestOpenFileDiff by rememberUpdatedState(onOpenFileDiff)
    val latestOpenWorkspaceFile by rememberUpdatedState(onOpenWorkspaceFile)
    val localFileLinks = if (needLocalFileLinks) {
        rememberFileLinks(
            cwd = cwd,
            checkpoints = state.checkpoints,
            openDiff = { file ->
                val diffOpener = latestOpenFileDiff
                if (diffOpener != null) diffOpener(file) else latestOpenWorkspaceFile?.invoke(file.path)
            },
            openViewer = onOpenWorkspaceFile,
        )
    } else null
    val resolvedFileLinks = parentFileLinks ?: localFileLinks

    val resumePending = !readOnly && !isDraft && stopKey(envId, threadId) in resumeOperationKeys
    val latestResumeThread by rememberUpdatedState(onResumeThread)
    val latestResumeQueue by rememberUpdatedState(onResumeQueue)
    val runResumeId = state.runResume?.takeIf { !it.blocked }?.runId
    val onResume: (() -> Unit)? = remember(readOnly, isDraft, envId, threadId, runResumeId, onResumeThread != null, state.runResume == null, state.queueHeld) {
        when {
            readOnly || isDraft || envId == null || threadId == null -> null
            runResumeId != null && onResumeThread != null -> ({
                latestResumeThread?.invoke(ThreadTarget(envId, threadId), runResumeId)
                Unit
            })
            state.runResume == null && state.queueHeld -> ({ latestResumeQueue() })
            else -> null
        }
    }

    val forkUi = LocalForkUi.current
    val forkBusy = forkUi.state.busy || resumePending
    val forkPoint = if (!readOnly && !isDraft) state.forkPoint else null
    val forkSource = if (!readOnly && !isDraft && envId != null && threadId != null) ThreadTarget(envId, threadId) else null
    val canForkNow = !readOnly && !isDraft && onForkFromPoint != null && forkAvailable(state, isDraft = false)
    val latestState by rememberLatestClientState(state)
    val latestOnFork by rememberUpdatedState(onForkFromPoint)
    val latestOnForkNotice by rememberUpdatedState(onForkNotice)
    val latestForkBusy by rememberUpdatedState(forkBusy)
    fun dispatchFork(source: ThreadTarget?, point: ThreadForkPoint?): Boolean {
        val handler = latestOnFork
        if (readOnly || isDraft || latestForkBusy || handler == null || source == null || point == null ||
            !forkAvailable(latestState, isDraft = false)
        ) {
            latestOnForkNotice(l10n(FORK_UNAVAILABLE, "无法从最后一条回复分叉对话。"))
            return false
        }
        handler(source, point)
        return true
    }
    val triggerFork: () -> Boolean = remember(readOnly, isDraft, forkSource, forkPoint) { { dispatchFork(forkSource, forkPoint) } }
    val onForkReply: () -> Unit = remember(readOnly, isDraft, forkSource, forkPoint) { { dispatchFork(forkSource, forkPoint); Unit } }
    val forkReply = if (!readOnly && !isDraft && onForkFromPoint != null &&
        selectedHandoff?.closesComposer != true &&
        thread?.isProviderNativeSubagentThread() != true &&
        forkSource != null && forkPoint != null
    ) {
        ForkReply(
            messageId = forkPoint.messageId,
            enabled = canForkNow && !forkBusy,
            inFlight = forkUi.state.inFlight && forkUi.state.source == forkSource && forkUi.state.messageId == forkPoint.messageId,
            onFork = onForkReply,
        )
    } else null

    val appPastedKeys = LocalPastedKeys.current
    val pastedKeyHold = remember(appPastedKeys, readOnly, isDraft, envId, threadId, state.canWrite, state.connection) {
        !readOnly && !isDraft && appPastedKeys.forConversation(
            envId,
            threadId,
            fresh = state.canWrite && state.connection == ConnectionStatus.Connected,
        ).offer != null
    }

    return remember(resumePending, onResume, canForkNow, forkBusy, forkReply, triggerFork, resolvedFileLinks, pastedKeyHold) {
        ConversationWaveBridge(
            resumePending = resumePending,
            onResume = onResume,
            forkAvailable = canForkNow,
            forkBusy = forkBusy,
            forkReply = forkReply,
            triggerFork = triggerFork,
            fileLinks = resolvedFileLinks,
            pastedKeyHold = pastedKeyHold,
        )
    }
}

/** Replays displaced custom answers into the message draft once drafts finish loading or room frees up. */
@Composable
private fun DisplacedAnswersEffect(
    editorKey: ComposerDraftKey?,
    draftsLoaded: Boolean,
    textHolder: ComposerTextHolder,
    onKeep: () -> Unit,
) {
    val latestKeep by rememberUpdatedState(onKeep)
    val displaced = textHolder.displacedAnswers
    LaunchedEffect(editorKey, draftsLoaded, displaced) {
        if (displaced.isNotEmpty() && draftsLoaded) {
            snapshotFlow { textHolder.text }.collect { latestKeep() }
        }
    }
}

private val AlwaysFalse: () -> Boolean = { false }
private val EmptyPhoneHeader: @Composable () -> Unit = {}
private val EmptyBottomDock: @Composable (Boolean, () -> Unit) -> Unit = { _, _ -> }

/**
 * Pixel-accurate bottom proximity check for conversation timelines.
 *
 * Checking only `lastVisibleIndex >= totalItemsCount - 2` fails on tall trailing assistant messages
 * (e.g. 2000–6000px) once the live "Thinking…" row disappears: scrolling upward inside that message
 * would still report "near bottom" and snap back to the end on finger release. Requiring the trailing
 * spacer item (`totalItemsCount - 1`) to be visible within [thresholdPx] of the viewport bottom keeps
 * scrolled-up reading rock-solid in both live and settled long conversations.
 */
internal fun isNearConversationBottom(
    canScrollForward: Boolean,
    totalItemsCount: Int,
    lastVisibleIndex: Int?,
    lastVisibleEndOffset: Int,
    viewportEndOffset: Int,
    thresholdPx: Int,
): Boolean {
    if (!canScrollForward) return true
    if (totalItemsCount <= 0 || lastVisibleIndex == null) return true
    return lastVisibleIndex >= totalItemsCount - 1 &&
        lastVisibleEndOffset <= viewportEndOffset + thresholdPx
}

/**
 * Memoizes the start ordinal of [activeRunId] across streaming text deltas so steady-state token
 * updates avoid three full linear scans over `messages` and `activities` on every frame.
 */
internal class ActiveRunStartOrdinalMemo {
    private var lastRunId: String? = null
    private var lastRunsSize: Int = -1
    private var lastMessagesSize: Int = -1
    private var lastActivitiesSize: Int = -1
    private var lastFirstMessageId: String? = null
    private var lastTailMessageId: String? = null
    private var lastTailMessageRunId: String? = null
    private var cached: Int? = null

    fun resolve(
        activeRunId: String?,
        runs: List<ConversationRun>,
        messages: List<ConversationMessage>,
        activities: List<ToolActivity>,
    ): Int? {
        if (activeRunId == null) {
            lastRunId = null
            cached = null
            return null
        }
        val firstMsgId = messages.firstOrNull()?.id
        val tailMsg = messages.lastOrNull()
        if (cached != null &&
            activeRunId == lastRunId &&
            runs.size == lastRunsSize &&
            messages.size == lastMessagesSize &&
            activities.size == lastActivitiesSize &&
            firstMsgId == lastFirstMessageId &&
            tailMsg?.id == lastTailMessageId &&
            tailMsg?.runId == lastTailMessageRunId
        ) {
            return cached
        }
        val run = runs.firstOrNull { it.id == activeRunId }
        val userMsgOrd = run?.userMessageId?.let { uid -> messages.firstOrNull { it.id == uid }?.ordinal }
        var minOrd: Int? = userMsgOrd
        for (i in messages.indices) {
            val m = messages[i]
            if (m.runId == activeRunId) {
                val ord = m.ordinal
                if (ord != null && (minOrd == null || ord < minOrd)) minOrd = ord
            }
        }
        for (i in activities.indices) {
            val a = activities[i]
            if (a.runId == activeRunId) {
                val ord = a.ordinal
                if (ord != null && (minOrd == null || ord < minOrd)) minOrd = ord
            }
        }
        lastRunId = activeRunId
        lastRunsSize = runs.size
        lastMessagesSize = messages.size
        lastActivitiesSize = activities.size
        lastFirstMessageId = firstMsgId
        lastTailMessageId = tailMsg?.id
        lastTailMessageRunId = tailMsg?.runId
        cached = minOrd
        return minOrd
    }
}

/**
 * Memoizes [messageMetadataIds] with an O(1) streaming-tail fast path:
 * when only the trailing streaming assistant message's text grew and its ID/role/runId did not change,
 * the metadata ID set cannot change, so we reuse the exact previous [Set] instance without scanning.
 */
internal class MessageMetadataIdsMemo {
    private val setMemo = StableSetMemo<String>()
    private var lastEntries: List<ConversationEntry>? = null
    private var lastMessages: List<ConversationMessage>? = null
    private var lastActiveRunId: String? = null
    private var lastRunlessWorkActive: Boolean = false
    private var cached: Set<String> = emptySet()

    fun resolve(
        entries: List<ConversationEntry>,
        messages: List<ConversationMessage>,
        activeRunId: String?,
        runlessWorkActive: Boolean = false,
    ): Set<String> {
        val prevEntries = lastEntries
        val prevMessages = lastMessages
        if (prevEntries != null && prevMessages != null && activeRunId == lastActiveRunId && runlessWorkActive == lastRunlessWorkActive) {
            val entriesTailOnly = prevEntries === entries || isStreamingAssistantEntryTailOnlyChange(prevEntries, entries)
            val messagesTailOnly = prevMessages === messages || isStreamingAssistantTailTextOnlyChange(prevMessages, messages)
            if (entriesTailOnly && messagesTailOnly) {
                lastEntries = entries
                lastMessages = messages
                return cached
            }
        }
        val next = setMemo.stabilize(messageMetadataIds(entries, messages, activeRunId, runlessWorkActive))
        lastEntries = entries
        lastMessages = messages
        lastActiveRunId = activeRunId
        lastRunlessWorkActive = runlessWorkActive
        cached = next
        return next
    }
}

/**
 * Tracks assistant message count across streaming text deltas using an identity fast-path, an O(1)
 * 3-point prefix streaming-tail guard, and a rolling structural hash fallback over every item's
 * `(id, role, ordinal)` so mid-list replacements never hit stale cache.
 */
internal class AssistantMessageCountMemo {
    private var lastMessages: List<ConversationMessage>? = null
    private var lastSize: Int = -1
    private var lastHash: Int = 0
    private var cachedCount: Int = 0

    fun resolve(messages: List<ConversationMessage>): Int {
        val prev = lastMessages
        if (messages === prev) return cachedCount
        val size = messages.size
        if (size == 0) {
            lastMessages = messages
            lastSize = 0
            lastHash = 0
            cachedCount = 0
            return 0
        }
        if (prev != null && isSameListPrefixByThreePointSample(prev, messages)) {
            val prevLast = prev.last()
            val nextLast = messages.last()
            if (prevLast.id == nextLast.id && prevLast.role == nextLast.role && prevLast.ordinal == nextLast.ordinal) {
                lastMessages = messages
                return cachedCount
            }
        }
        var hash = size
        var count = 0
        for (i in 0 until size) {
            val m = messages[i]
            hash = 31 * hash + m.id.hashCode()
            hash = 31 * hash + m.role.hashCode()
            hash = 31 * hash + (m.ordinal ?: Int.MIN_VALUE)
            if (m.role == "assistant") count++
        }
        lastMessages = messages
        if (size == lastSize && hash == lastHash) {
            return cachedCount
        }
        lastSize = size
        lastHash = hash
        cachedCount = count
        return count
    }
}

@Composable
private fun rememberAssistantMessageCount(
    enabled: Boolean,
    environmentId: String?,
    composerKey: String?,
    messages: List<ConversationMessage>,
    memoOverride: AssistantMessageCountMemo? = null,
): Int {
    val memo = memoOverride ?: remember(environmentId, composerKey) { AssistantMessageCountMemo() }
    return if (enabled) memo.resolve(messages) else 0
}

/**
 * Stable summary of user-message identity and max ordinal, immune to streaming assistant text deltas.
 */
internal data class UserMessagesFingerprint(
    val lastUserId: String?,
    val lastUserText: String?,
    val maxUserOrdinal: Int?,
)

internal class UserMessagesFingerprintMemo {
    private var lastMessages: List<ConversationMessage>? = null
    private var lastSize: Int = -1
    private var lastHash: Int = 0
    private var cached: UserMessagesFingerprint = UserMessagesFingerprint(null, null, null)

    fun resolve(messages: List<ConversationMessage>): UserMessagesFingerprint {
        val prev = lastMessages
        if (messages === prev) return cached
        val size = messages.size
        if (size == 0) {
            lastMessages = messages
            if (lastSize != 0) {
                lastSize = 0
                lastHash = 0
                cached = UserMessagesFingerprint(null, null, null)
            }
            return cached
        }
        if (prev != null && isSameListPrefixByThreePointSample(prev, messages)) {
            val prevLast = prev.last()
            val nextLast = messages.last()
            if (prevLast.role != "user" && nextLast.role != "user" &&
                prevLast.id == nextLast.id &&
                prevLast.role == nextLast.role &&
                prevLast.ordinal == nextLast.ordinal
            ) {
                lastMessages = messages
                return cached
            }
        }
        var hash = size
        var lastUser: ConversationMessage? = null
        var maxUserOrd: Int? = null
        for (i in 0 until size) {
            val msg = messages[i]
            hash = 31 * hash + msg.id.hashCode()
            hash = 31 * hash + msg.role.hashCode()
            val ord = msg.ordinal
            hash = 31 * hash + (ord ?: Int.MIN_VALUE)
            if (msg.role == "user") {
                hash = 31 * hash + msg.text.hashCode()
                lastUser = msg
                if (ord != null && (maxUserOrd == null || ord > maxUserOrd)) {
                    maxUserOrd = ord
                }
            }
        }
        lastMessages = messages
        if (size == lastSize && hash == lastHash) {
            return cached
        }
        val next = UserMessagesFingerprint(lastUser?.id, lastUser?.text, maxUserOrd)
        lastSize = size
        lastHash = hash
        if (next != cached) cached = next
        return cached
    }
}

private val EmptyCompactionUiState = CompactionUiState(isCompacting = false, needsSyntheticDivider = false)
private val EmptyOptimisticHandoffResult = OptimisticHandoffResult(emptyMap(), null, false, 0f)
private val EmptyLiveTurnLayout = LiveTurnLayout(headerIndex = null, orphanSubagents = emptyList(), thinkingLabel = null)
private val EmptyTimelineWindow = TimelineWindow(emptyList(), 0, 0)

/** Warm the full fold off the main thread while the slide displays only recent turns. */
@Composable
private fun PrewarmTimelineDuringSlideEffect(
    deferSlideTimeline: Boolean,
    foldMemo: TimelineFoldMemo?,
    threadId: String?,
    messages: List<ConversationMessage>,
    activities: List<ToolActivity>,
    activeRunId: String?,
    runs: List<ConversationRun>,
    effectiveAgents: List<Subagent>,
    groupUngroupedActivities: Boolean,
    isChinese: Boolean,
    hasMoreHistory: Boolean = false,
) {
    if (!deferSlideTimeline || foldMemo == null || threadId == null || (messages.isEmpty() && activities.isEmpty())) return
    LaunchedEffect(
        deferSlideTimeline,
        foldMemo,
        threadId,
        messages,
        activities,
        activeRunId,
        runs,
        effectiveAgents,
        groupUngroupedActivities,
        isChinese,
        hasMoreHistory,
    ) {
        withContext(Dispatchers.Default) {
            foldMemo.prewarm(
                threadId = threadId,
                messages = messages,
                activities = activities,
                activeRunId = activeRunId,
                runs = runs,
                subagents = effectiveAgents,
                groupUngroupedActivities = groupUngroupedActivities,
                isChinese = isChinese,
                hasMoreHistory = hasMoreHistory,
            )
        }
    }
}

@Composable
private fun rememberCompactionUi(
    enabled: Boolean,
    userFpMemo: UserMessagesFingerprintMemo,
    draft: ThreadDraft?,
    activities: List<ToolActivity>,
    messages: List<ConversationMessage>,
    activeRunId: String?,
    submitted: String?,
    turnEnded: Boolean,
): CompactionUiState {
    if (!enabled) return EmptyCompactionUiState
    val userFp = userFpMemo.resolve(messages)
    return remember(draft, activities, userFp, activeRunId, submitted, turnEnded) {
        resolveCompactionUiState(draft, activities, messages, activeRunId, submitted, turnEnded)
    }
}

@Composable
private fun rememberDockedTodo(
    userFpMemo: UserMessagesFingerprintMemo,
    activities: List<ToolActivity>,
    messages: List<ConversationMessage>,
    activeRunId: String?,
    runs: List<ConversationRun>,
): ToolActivity? {
    val userFp = userFpMemo.resolve(messages)
    return remember(activities, userFp, activeRunId, runs) {
        resolveDockedTodoActivity(activities, messages, activeRunId, runs)
    }
}

/** Static frozen states provided while backgrounded so descendant widgets never fall back to private infinite clocks. */
private val PausedZeroAnimationState: State<Float> = mutableFloatStateOf(0f)
private val PausedPulseAnimationState: State<Float> = mutableFloatStateOf(0.75f)

private data class SharedConversationAnimations(
    val spinnerAngle: State<Float>?,
    val shimmerProgress: State<Float>?,
    val workingPulse: State<Float>?,
)

@Composable
private fun rememberIsAppInForeground(): Boolean {
    var inForeground by remember { mutableStateOf(true) }
    PlatformForegroundEffect(Unit) {
        inForeground = true
        try {
            awaitCancellation()
        } finally {
            inForeground = false
        }
    }
    return inForeground
}

@Composable
private fun rememberSharedConversationAnimations(
    isWatchMode: Boolean,
    hasActiveSpinners: Boolean,
    shimmerActive: Boolean,
    pulseActive: Boolean,
): SharedConversationAnimations {
    val inForeground = rememberIsAppInForeground()
    val spinnerAngle = if (isWatchMode) {
        LocalSharedWorkingSpinnerAngle.current
    } else if (!inForeground) {
        PausedZeroAnimationState
    } else {
        rememberSharedWorkingSpinnerAngle(hasActiveSpinners)
    }
    val shimmerProgress = if (isWatchMode) {
        null
    } else if (!inForeground) {
        PausedZeroAnimationState
    } else {
        LocalSharedLiveStatusShimmerProgress.current ?: rememberSharedLiveStatusShimmerProgress(shimmerActive)
    }
    val workingPulse = if (isWatchMode) {
        null
    } else if (!inForeground) {
        PausedPulseAnimationState
    } else {
        LocalSharedWorkingPulse.current ?: rememberSharedWorkingPulse(pulseActive)
    }
    return SharedConversationAnimations(
        spinnerAngle = spinnerAngle,
        shimmerProgress = shimmerProgress,
        workingPulse = workingPulse,
    )
}

internal const val SMOOTH_BOTTOM_FOLLOW_DECAY_PER_SEC: Float = 13.5f
internal const val SMOOTH_BOTTOM_FOLLOW_SNAP_EPSILON_PX: Float = 1.25f
private const val SMOOTH_BOTTOM_FOLLOW_MAX_OFFSCREEN_ITEMS: Int = 6

/**
 * Frame-rate-independent exponential chase step for smooth bottom following when streaming text
 * wraps onto new lines or fresh blocks grow below the viewport. Returns the exact remaining
 * distance once within snap epsilon so the glide settles cleanly with zero sub-pixel tailing.
 */
internal fun computeSmoothBottomFollowStep(
    remainingPx: Float,
    dtSeconds: Float,
    decayPerSecond: Float = SMOOTH_BOTTOM_FOLLOW_DECAY_PER_SEC,
): Float {
    if (remainingPx <= 0f) return 0f
    if (remainingPx <= SMOOTH_BOTTOM_FOLLOW_SNAP_EPSILON_PX) return remainingPx
    val clampedDt = dtSeconds.coerceIn(1f / 240f, 1f / 20f)
    val factor = 1f - kotlin.math.exp(-clampedDt * decayPerSecond)
    return (remainingPx * factor).coerceIn(0.75f, remainingPx)
}

private data class BottomFollowSample(
    val height: Int,
    val total: Int,
    val atEnd: Boolean,
    val nearBottom: Boolean,
    val lastVisibleIndex: Int,
    val overflow: Int,
    val canFollow: Boolean,
)

/**
 * Unified bottom-anchor follower for the conversation timeline.
 * - Viewport shrinking (IME / composer expansion) or reduced motion: snaps 1:1 with the rising edge
 *   so content never detaches from the keyboard or clips the bottom action bar.
 * - Streaming text/card growth: runs a 120Hz frame-paced exponential glide (`dispatchRawDelta`
 *   without acquiring `isScrollInProgress`) so existing messages slide upward smoothly while new
 *   lines feather in below, yielding instantaneously on the very first user touch.
 */
@Composable
private fun ConversationBottomFollowEffect(
    list: LazyListState,
    followingState: MutableState<Boolean>,
    threadKey: String,
    showJumpToLatest: Boolean,
    nearBottomThresholdPx: Int,
    reducedMotion: Boolean,
    programmaticScroll: BooleanArray,
) {
    val latestFollowingState by rememberUpdatedState(followingState)
    val latestThreadKey by rememberUpdatedState(threadKey)
    val latestShowJumpToLatest by rememberUpdatedState(showJumpToLatest)
    val latestReducedMotion by rememberUpdatedState(reducedMotion)
    val fallbackOffscreenItemPx = with(LocalDensity.current) { 56.dp.toPx() }
    val desktop = LocalDesktopWindowChrome.current != null
    LaunchedEffect(list, desktop) {
        var lastHeight = -1
        var lastThread = latestThreadKey
        var wasNearBottom = true
        var imeShrinkingUntilMillis = 0L
        var smoothChaseJob: kotlinx.coroutines.Job? = null

        fun startSmoothChaseIfNeeded() {
            if (smoothChaseJob?.isActive == true) return
            smoothChaseJob = launch {
                var prevFrameNanos = 0L
                val chaseThread = latestThreadKey
                while (true) {
                    val frameNanos = withFrameNanos { it }
                    if (latestThreadKey != chaseThread || !latestFollowingState.value || latestShowJumpToLatest || list.isScrollInProgress || !list.canScrollForward) {
                        break
                    }
                    val info = list.layoutInfo
                    val total = info.totalItemsCount
                    val last = info.visibleItemsInfo.lastOrNull() ?: break
                    if (total == 0) break

                    val remainingPx: Float = if (last.index == total - 1) {
                        ((last.offset + last.size + info.afterContentPadding) - info.viewportEndOffset)
                            .coerceAtLeast(0)
                            .toFloat()
                    } else {
                        val missingItems = (total - 1) - last.index
                        if (missingItems > SMOOTH_BOTTOM_FOLLOW_MAX_OFFSCREEN_ITEMS) {
                            programmaticScroll[0] = true
                            try {
                                list.scrollToItem(total - 1, Int.MAX_VALUE / 2)
                            } finally {
                                programmaticScroll[0] = false
                            }
                            break
                        }
                        val tailBelow = ((last.offset + last.size) - info.viewportEndOffset).coerceAtLeast(0)
                        val viewportCap = (info.viewportSize.height.coerceAtLeast(240) * 1.2f)
                        (tailBelow + missingItems * fallbackOffscreenItemPx).coerceAtMost(viewportCap)
                    }

                    if (remainingPx <= 0f) break
                    val dtSec = if (prevFrameNanos == 0L) {
                        1f / 120f
                    } else {
                        ((frameNanos - prevFrameNanos) / 1_000_000_000f).coerceIn(1f / 240f, 1f / 20f)
                    }
                    prevFrameNanos = frameNanos
                    val step = computeSmoothBottomFollowStep(remainingPx, dtSec)
                    if (step <= 0f) break
                    val consumed = list.dispatchRawDelta(step)
                    if (consumed <= 0.1f) break
                    if (last.index == total - 1 && remainingPx <= SMOOTH_BOTTOM_FOLLOW_SNAP_EPSILON_PX) break
                }
            }
        }

        snapshotFlow {
            val info = list.layoutInfo
            val height = info.viewportSize.height
            val total = info.totalItemsCount
            val atEnd = !list.canScrollForward
            val threadNow = latestThreadKey
            val canFollow = latestFollowingState.value && !latestShowJumpToLatest && !list.isScrollInProgress
            val last = if (canFollow) info.visibleItemsInfo.lastOrNull() else null
            val lastIndex = last?.index ?: -1
            val overflow = when {
                !canFollow || total == 0 || atEnd || last == null -> 0
                last.index == total - 1 -> ((last.offset + last.size + info.afterContentPadding) - info.viewportEndOffset).coerceAtLeast(0)
                else -> -1
            }
            val nearBottom = atEnd || (overflow in 0..nearBottomThresholdPx)
            threadNow to BottomFollowSample(
                height = height,
                total = total,
                atEnd = atEnd,
                nearBottom = nearBottom,
                lastVisibleIndex = lastIndex,
                overflow = overflow,
                canFollow = canFollow,
            )
        }.collect { (threadNow, sample) ->
            val switchedThread = threadNow != lastThread
            if (switchedThread) {
                lastThread = threadNow
                if (smoothChaseJob?.isActive == true) smoothChaseJob?.cancel()
                wasNearBottom = sample.nearBottom
                lastHeight = sample.height
                return@collect
            }
            val nowMs = System.currentTimeMillis()
            val shrinkingNow = sample.height < lastHeight && lastHeight > 0
            if (shrinkingNow) {
                // Keep shrink state sticky across both 60Hz IME animation gaps and the ~240ms Stage-2
                // composer expansion spring so the trailing message & action bar never clip mid-flight.
                imeShrinkingUntilMillis = nowMs + 260L
            }
            val inImeShrinkWindow = shrinkingNow || nowMs < imeShrinkingUntilMillis
            val chasingSmoothly = smoothChaseJob?.isActive == true
            if (!sample.canFollow || sample.atEnd) {
                if (chasingSmoothly) smoothChaseJob?.cancel()
            }
            val shouldFollow = sample.canFollow &&
                !sample.atEnd &&
                sample.total > 0 &&
                sample.overflow != 0 &&
                (!inImeShrinkWindow || wasNearBottom || chasingSmoothly)
            if (shouldFollow) {
                if (inImeShrinkWindow || latestReducedMotion) {
                    if (chasingSmoothly) smoothChaseJob?.cancel()
                    if (desktop) {
                        // Skiko can deliver this snapshot while the list is still measuring.
                        // A synchronous scroll here can re-enter layout and cancel the follower.
                        // Schedule the snap in the list's next measure, keeping the same end anchor.
                        list.requestScrollToItem(sample.total - 1, Int.MAX_VALUE / 2)
                    } else if (sample.overflow > 0) {
                        list.dispatchRawDelta(sample.overflow.toFloat())
                    } else {
                        val count = list.layoutInfo.totalItemsCount
                        if (count > 0 && list.canScrollForward) {
                            programmaticScroll[0] = true
                            try {
                                list.scrollToItem(count - 1, Int.MAX_VALUE / 2)
                            } finally {
                                programmaticScroll[0] = false
                            }
                        }
                    }
                    if (!inImeShrinkWindow) {
                        wasNearBottom = desktop || !list.canScrollForward
                    }
                } else {
                    wasNearBottom = true
                    startSmoothChaseIfNeeded()
                }
            } else if (!inImeShrinkWindow && !chasingSmoothly) {
                wasNearBottom = sample.nearBottom
            }
            lastHeight = sample.height
        }
    }
}

/**
 * Isolated draft hydration handler so `Conversation(...)` avoids extra top-level branches/effects.
 * Preserves any user input typed before the persisted store finishes loading and flushes it back
 * immediately once hydrated; merges pre-hydration CiteSheet quotes onto any persisted draft.
 */
@Composable
private fun ComposerDraftHydrationEffect(
    editorKey: ComposerDraftKey?,
    composerDrafts: ComposerDraftUi,
    textHolder: ComposerTextHolder,
    edited: Boolean,
) {
    val loaded = composerDrafts.loaded
    if (!loaded || editorKey == null) return
    val loadedTextNow = composerDrafts.get(editorKey)?.text.orEmpty()
    val needsHydration = textHolder.pendingCitationsBeforeHydration.isNotEmpty() ||
        textHolder.editedBeforeHydration ||
        (!edited && textHolder.text == textHolder.syncedDraft && textHolder.syncedDraft != loadedTextNow)
    if (!needsHydration) return
    LaunchedEffect(editorKey, loaded) {
        if (!composerDrafts.loaded) return@LaunchedEffect
        val key = editorKey ?: return@LaunchedEffect
        val loadedText = composerDrafts.get(key)?.text.orEmpty()
        if (textHolder.pendingCitationsBeforeHydration.isNotEmpty()) {
            val pendingCitations = textHolder.pendingCitationsBeforeHydration
            textHolder.pendingCitationsBeforeHydration = emptyList()
            var merged = if (loadedText.isNotBlank()) loadedText else textHolder.text
            if (loadedText.isNotBlank()) {
                for (citation in pendingCitations) {
                    val added = addCitation(merged, citation, ComposerDraftStore.MAX_TEXT)
                    if (added is CitationAdded.Text) merged = added.text
                }
                val extraWords = splitComposerText(textHolder.text).words
                if (extraWords.isNotBlank()) {
                    val mergedParts = splitComposerText(merged)
                    val combinedWords = if (mergedParts.words.isBlank()) extraWords else "${mergedParts.words}\n\n$extraWords"
                    val candidate = joinComposerText(combinedWords, mergedParts.citations, mergedParts.references)
                    if (candidate.length <= ComposerDraftStore.MAX_TEXT) merged = candidate
                }
            }
            textHolder.text = merged
            textHolder.editedBeforeHydration = false
            textHolder.pendingStoredDraft = null
            composerDrafts.updateText(key, merged)
            textHolder.syncedDraft = composerDrafts.get(key)?.text.orEmpty()
            return@LaunchedEffect
        }
        if (textHolder.editedBeforeHydration) {
            val toPersist = textHolder.pendingStoredDraft ?: textHolder.text
            textHolder.editedBeforeHydration = false
            textHolder.pendingStoredDraft = null
            composerDrafts.updateText(key, toPersist)
            textHolder.syncedDraft = composerDrafts.get(key)?.text.orEmpty()
            return@LaunchedEffect
        }
        if (!edited && textHolder.text == textHolder.syncedDraft) {
            textHolder.syncedDraft = loadedText
            if (loadedText.isNotBlank() && textHolder.text.isBlank()) textHolder.text = loadedText
        }
    }
}

private fun appendCitationToComposer(
    citation: AssistantCitation,
    textHolder: ComposerTextHolder,
    edited: Boolean,
    composerDrafts: ComposerDraftUi,
    editorKey: ComposerDraftKey?,
    editText: (String) -> Unit,
    onAdded: () -> Unit,
): CiteResult {
    val unhydratedUntouched = !composerDrafts.loaded && !edited && textHolder.text.isBlank()
    val baseText = if (!edited && textHolder.text.isBlank() && composerDrafts.loaded) {
        editorKey?.let { composerDrafts.get(it)?.text }.orEmpty()
    } else {
        textHolder.text
    }
    return when (val added = addCitation(baseText, citation, ComposerDraftStore.MAX_TEXT)) {
        is CitationAdded.Text -> {
            if (!added.duplicate) {
                if (unhydratedUntouched) {
                    textHolder.pendingCitationsBeforeHydration = textHolder.pendingCitationsBeforeHydration + citation
                }
                editText(added.text)
            }
            onAdded()
            null
        }
        is CitationAdded.Refused -> added.reason
    }
}

/**
 * When a single tall reply spans the viewport, use the next item (at least the
 * timeline-end spacer) as a reference. LazyColumn then measures back from that
 * position in the same frame. Other rows and active gestures keep their own anchor.
 */
private fun keepAnswerBottomOffset(list: LazyListState, key: String, index: Int) {
    val info = list.layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return
    val bottom = item.offset + item.size
    if (item.index == index && item.offset < 0 && bottom > info.viewportEndOffset &&
        item.index + 1 < info.totalItemsCount
    ) {
        list.requestScrollToItem(item.index + 1, -bottom)
    }
}

private class HistoryAnchorTracker(
    var seenCursorKey: Int,
    var hadEarlierRow: Boolean,
)

/**
 * Restores the reader's visible anchor row when an older history page arrives, compensating for
 * whether the top "load earlier" / server-history row appeared or disappeared across the page.
 * Scoped by both [environmentId] and [ThreadHistoryState.threadId] to avoid cross-machine bleed.
 */
@Composable
private fun ConversationHistoryAnchorEffect(
    environmentId: String?,
    history: ThreadHistoryState,
    list: LazyListState,
    shown: List<ConversationEntry>,
    hasEarlierRow: Boolean,
    liveHeaderAt: Int?,
) {
    val tracker = remember(environmentId, history.threadId) {
        HistoryAnchorTracker(history.cursorKey, hasEarlierRow)
    }
    SideEffect {
        if (tracker.seenCursorKey == history.cursorKey) {
            tracker.hadEarlierRow = hasEarlierRow
            return@SideEffect
        }
        val prevHadEarlierRow = tracker.hadEarlierRow
        tracker.seenCursorKey = history.cursorKey
        tracker.hadEarlierRow = hasEarlierRow
        val anchor = list.layoutInfo.visibleItemsInfo.firstOrNull { item -> shown.any { it.key == item.key } } ?: return@SideEffect
        val entryKeys = shown.map { it.key }
        val targetIndex = historyAnchorIndex(anchor.key, entryKeys, hasEarlierRow, liveHeaderAt) ?: return@SideEffect
        val topRowShifted = prevHadEarlierRow != hasEarlierRow
        if (targetIndex != anchor.index || topRowShifted) {
            list.requestScrollToItem(targetIndex, -anchor.offset)
        }
    }
}

private val TIMELINE_RESERVED_KEYS: Set<String> = setOf(
    "loading-bar",
    "syncing-empty-state",
    "offline-empty-state",
    "empty-state",
    LOAD_EARLIER_KEY,
    LOAD_HISTORY_KEY,
    "orphan-subagents",
    "synthetic-compacting",
    "thinking",
    "background-work",
    "working-header",
    "bottom",
)

internal data class TimelineUniqueKeys(
    val before: List<String>,
    val after: List<String>,
    val requests: List<String>,
    val header: String?,
    val optimistic: String?,
)

private fun allocateUniqueTimelineKey(base: String, used: MutableSet<String>): String {
    if (used.add(base)) return base
    var suffix = 2
    while (true) {
        val candidate = "$base#dup$suffix"
        if (used.add(candidate)) return candidate
        suffix++
    }
}

private val EmptyTimelineUniqueKeys = TimelineUniqueKeys(emptyList(), emptyList(), emptyList(), null, null)

internal class BeforeTimelineUniqueKeysCache(
    val keys: List<String>,
    val used: Set<String>,
)

internal class BeforeTimelineUniqueKeysMemo {
    private var lastBefore: List<ConversationEntry>? = null
    private var cached: BeforeTimelineUniqueKeysCache = BeforeTimelineUniqueKeysCache(emptyList(), TIMELINE_RESERVED_KEYS)

    fun resolve(entries: List<ConversationEntry>): BeforeTimelineUniqueKeysCache {
        val prev = lastBefore
        if (prev != null &&
            (prev === entries ||
                (isSameListPrefixByThreePointSample(prev, entries) && prev.last().key == entries.last().key))
        ) {
            lastBefore = entries
            return cached
        }
        val used = HashSet<String>(entries.size + TIMELINE_RESERVED_KEYS.size + 4)
        used.addAll(TIMELINE_RESERVED_KEYS)
        val beforeKeys = ArrayList<String>(entries.size)
        for (i in entries.indices) {
            beforeKeys.add(allocateUniqueTimelineKey(entries[i].key, used))
        }
        val next = BeforeTimelineUniqueKeysCache(beforeKeys, used)
        lastBefore = entries
        cached = next
        return next
    }
}

internal class TimelineUniqueKeysTailMemo {
    private var lastBeforeCache: BeforeTimelineUniqueKeysCache? = null
    private var lastAfter: List<ConversationEntry>? = null
    private var lastRequests: List<RuntimeRequest>? = null
    private var lastHeaderKeyBase: String? = null
    private var lastOptimisticKeyBase: String? = null
    private var cached: TimelineUniqueKeys = EmptyTimelineUniqueKeys

    fun resolve(
        beforeCache: BeforeTimelineUniqueKeysCache,
        shownAfter: List<ConversationEntry>,
        requests: List<RuntimeRequest>,
        headerKeyBase: String?,
        optimisticKeyBase: String?,
    ): TimelineUniqueKeys {
        val prevAfter = lastAfter
        if (lastBeforeCache === beforeCache &&
            lastRequests === requests &&
            lastHeaderKeyBase == headerKeyBase &&
            lastOptimisticKeyBase == optimisticKeyBase &&
            prevAfter != null &&
            (prevAfter === shownAfter ||
                (isSameListPrefixByThreePointSample(prevAfter, shownAfter) && prevAfter.last().key == shownAfter.last().key))
        ) {
            lastAfter = shownAfter
            return cached
        }
        val used = HashSet<String>(beforeCache.used.size + shownAfter.size + requests.size + 4)
        used.addAll(beforeCache.used)
        val header = headerKeyBase?.let { allocateUniqueTimelineKey(it, used) }
        val after = ArrayList<String>(shownAfter.size)
        for (i in shownAfter.indices) {
            after.add(allocateUniqueTimelineKey(shownAfter[i].key, used))
        }
        val optimistic = optimisticKeyBase?.let { allocateUniqueTimelineKey(it, used) }
        val reqKeys = ArrayList<String>(requests.size)
        for (i in requests.indices) {
            reqKeys.add(allocateUniqueTimelineKey("request:${requests[i].id}", used))
        }
        val next = TimelineUniqueKeys(beforeCache.keys, after, reqKeys, header, optimistic)
        lastBeforeCache = beforeCache
        lastAfter = shownAfter
        lastRequests = requests
        lastHeaderKeyBase = headerKeyBase
        lastOptimisticKeyBase = optimisticKeyBase
        cached = next
        return next
    }
}

/** Precomputes globally unique, stable LazyColumn item keys so duplicate backend IDs can never crash LazyColumn. */
@Composable
private fun rememberTimelineUniqueKeys(
    enabled: Boolean = true,
    shownBefore: List<ConversationEntry>,
    shownAfter: List<ConversationEntry>,
    requests: List<RuntimeRequest>,
    headerKeyBase: String?,
    optimisticKeyBase: String?,
    beforeMemoOverride: BeforeTimelineUniqueKeysMemo? = null,
    tailMemoOverride: TimelineUniqueKeysTailMemo? = null,
): TimelineUniqueKeys {
    val beforeMemo = beforeMemoOverride ?: remember { BeforeTimelineUniqueKeysMemo() }
    val tailMemo = tailMemoOverride ?: remember { TimelineUniqueKeysTailMemo() }
    if (!enabled) return EmptyTimelineUniqueKeys
    val beforeCache = remember(beforeMemo, shownBefore) { beforeMemo.resolve(shownBefore) }
    return remember(tailMemo, beforeCache, shownAfter, requests, headerKeyBase, optimisticKeyBase) {
        tailMemo.resolve(beforeCache, shownAfter, requests, headerKeyBase, optimisticKeyBase)
    }
}

/** Side chats and forks keep a plain subtitle: only a subagent runs on a model of its own. */
private fun resolveHeaderSubtitleDriver(
    thread: ThreadSummary?,
    providers: List<ProviderInstance>,
): String? = thread
    ?.takeIf { it.relationshipToParent == "subagent" && !it.sideChat }
    ?.let { threadProviderDriver(it, providers) }

/** Isolated Markdown export callback so `Conversation()` avoids extra branches or platform hooks. */
@Composable
private fun rememberConversationExportAction(
    enabled: Boolean,
    state: ClientState,
    thread: ThreadSummary?,
): (() -> Unit)? {
    val exporter = rememberThreadMarkdownExporter(state, thread)
    return remember(enabled, exporter) {
        if (enabled) ({ exporter(); Unit }) else null
    }
}

/** Isolated shell <-> conversation command bridge host (`Cmd/Ctrl+F` & `Cmd/Ctrl+K` Markdown export). */
@Composable
private fun ConversationCommandBridgeHost(
    enabled: Boolean,
    canFind: Boolean,
    canExportMarkdown: Boolean,
    findUi: ConversationFindUiState,
    onExportMarkdown: () -> Unit,
) {
    ConversationExternalTriggerEffect(
        enabled = enabled,
        canFind = canFind,
        canExportMarkdown = canExportMarkdown,
        onOpenFind = findUi::openAndFocus,
        onExportMarkdown = onExportMarkdown,
    )
}

/**
 * Isolated in-thread search bar + cross-page auto-paging host so `Conversation()` stays flat
 * for K2 DFA while supporting smooth scroll, active message highlight, and earlier-history paging.
 */
@Composable
private fun ConversationTimelineFindBar(
    findUi: ConversationFindUiState,
    threadId: String?,
    messages: List<ConversationMessage>,
    shown: List<ConversationEntry>,
    window: TimelineWindow,
    liveTurnHeaderIndex: Int?,
    history: ThreadHistoryState,
    list: LazyListState,
    followingState: MutableState<Boolean>,
    onExpandLocalWindow: () -> Unit,
    onLoadEarlierHistory: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val headerAt = liveTurnHeaderIndex?.minus(window.hiddenCount)?.coerceIn(0, shown.size)
    val historyRowPresent = !window.hasEarlier && threadId != null && historyRowState(window, history, threadId) != null
    val leadingItems = if (window.hasEarlier || historyRowPresent) 1 else 0
    val hasMoreRemoteHistory = history.supported && history.hasMore && (history.threadId == null || history.threadId == threadId)
    val historyLoading = history.load == HistoryLoadState.Loading

    ConversationFindBarHost(
        open = findUi.open,
        threadId = threadId,
        messages = messages,
        focusSignal = findUi.focusSignal,
        visibleEntryCount = shown.size,
        hasLocalEarlier = window.hasEarlier,
        hasMoreHistory = hasMoreRemoteHistory,
        historyLoading = historyLoading,
        isMessageLoaded = { messageId ->
            citationScrollIndex(shown, messageId, leadingItems, headerAt) != null
        },
        onScrollToMessage = { messageId ->
            citationScrollIndex(shown, messageId, leadingItems, headerAt)?.let { idx ->
                followingState.value = false
                scope.launch { list.animateScrollToItem(idx) }
            }
        },
        onExpandLocalWindow = onExpandLocalWindow,
        onLoadEarlierHistory = {
            followingState.value = false
            onLoadEarlierHistory()
        },
        onActiveHighlightChange = { highlight -> findUi.highlight = highlight },
        onClose = findUi::close,
    )
}

/**
 * Isolated read-only inspector bottom bar that resolves the subagent model/driver and scopes
 * any live elapsed-time clock tick strictly to this leaf.
 */
@Composable
private fun InspectorReadOnlyBarSlot(
    readOnlyNotice: String,
    readOnlySubagent: Boolean,
    thread: ThreadSummary?,
    models: List<ModelOption>,
    providers: List<ProviderInstance>,
) {
    val agent = if (readOnlySubagent && thread != null) {
        val modelLine = remember(thread, models) { threadShortModelLine(thread, models) }
        if (modelLine != null) {
            val driver = remember(thread, providers) { threadProviderDriver(thread, providers) }
            val now = rememberThreadStatusClock(thread)
            InspectorBarAgent(modelLine, driver, threadStatusLabel(thread, now))
        } else {
            null
        }
    } else {
        null
    }
    ReadOnlyInspectorBar(readOnlyNotice, agent)
}
