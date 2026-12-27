package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.tajchert.trefoil.ui.platform.platformReducedMotion
import com.tajchert.trefoil.ui.platform.platformScreenHeightDp
import com.tajchert.trefoil.ui.platform.platformScreenWidthDp
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ModelKey
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ModelOptionChoice
import com.tajchert.trefoil.core.model.ModelOptionValues
import com.tajchert.trefoil.core.model.ModelPreferences
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.RuntimeMode
import com.tajchert.trefoil.core.model.resolvedOptionValue
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.TfTooltip
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.usesDialog
import com.tajchert.trefoil.ui.adaptive.zoomedWindowSizeDp

// ---------- Presentation helpers (pure, unit-tested) ----------

/** The catalog entry for [model]: drafts may carry a model without descriptors. */
internal fun catalogModel(model: ModelOption?, catalog: List<ModelOption>): ModelOption? =
    model?.let { m -> catalog.firstOrNull { it.sameModelAs(m) } ?: m }

/** Models the picker offers: a locked selected thread stays on its provider instance. */
internal fun pickerModels(models: List<ModelOption>, current: ModelOption?, providerLocked: Boolean, isDraft: Boolean): List<ModelOption> =
    if (providerLocked && !isDraft && current != null) models.filter { it.instanceId == current.instanceId } else models

/** Models grouped by provider instance, keeping catalog order. */
internal fun groupModelsByInstance(models: List<ModelOption>): List<Pair<String, List<ModelOption>>> =
    models.groupBy { it.instanceId }.map { (id, list) -> id to list }

internal fun instanceHeader(instanceId: String, providers: List<ProviderInstance>): String =
    providers.firstOrNull { it.instanceId == instanceId }?.displayName?.takeIf { it.isNotBlank() } ?: instanceId

/** Resolved reasoning choice of [model], or null when it has no reasoning control or no value resolves. */
internal fun reasoningChoice(model: ModelOption?, explicit: ModelOptionValues, threadSelection: Boolean = false): ModelOptionChoice? {
    val d = model?.reasoning ?: return null
    val value = model.resolvedOptionValue(d, explicit, threadSelection) as? String ?: return null
    return d.choices.firstOrNull { it.id == value } ?: ModelOptionChoice(value, value)
}

internal fun fastModeOn(model: ModelOption?, explicit: ModelOptionValues): Boolean {
    val d = model?.fastMode ?: return false
    return model.resolvedOptionValue(d, explicit) == true
}

/** Composer pill text: the [shortModelLabel] plus ` · Fast` when Fast mode is on; effort has its own icon pill. */
internal fun modelPillLabel(model: ModelOption?, explicit: ModelOptionValues, loading: Boolean = false, empty: String = l10n("Model", "模型")): String {
    if (model == null) return if (loading) l10n("Loading models…", "正在加载模型…") else empty
    val parts = listOfNotNull(shortModelLabel(model), if (fastModeOn(model, explicit)) l10n("Fast", "快速") else null)
    return parts.joinToString(" · ")
}

/** Accessibility text for the model pill (full model name): `Model: loading` while the catalog is on its way, `not set` without a model. */
internal fun modelPillDescription(model: ModelOption?, explicit: ModelOptionValues, loading: Boolean): String =
    l10n("Model: ", "模型：") + if (model != null) listOfNotNull(model.label.ifBlank { model.model }, if (fastModeOn(model, explicit)) l10n("Fast", "快速") else null).joinToString(" · ")
    else if (loading) l10n("loading", "加载中") else l10n("not set", "未设置")

/**
 * Driver of [model]'s provider instance, for its [ProviderMark]. Before the provider list arrives, a default instance id
 * (T3 names it after its driver: "codex", "claudeAgent") stands in; null when neither is known.
 */
internal fun modelDriver(model: ModelOption?, providers: List<ProviderInstance>): String? =
    model?.let { m -> providers.firstOrNull { it.instanceId == m.instanceId }?.driver ?: m.instanceId.takeIf(::hasKnownProviderMark) }

/** Pill leading icon: the provider mark of [driver], or the generic sparkle while no model or provider is known. */
@Composable
internal fun ModelPillIcon(driver: String?, size: Dp) {
    if (driver != null) ProviderMark(driver, null, Modifier.size(size)) else Icon(TfIcons.Sparkle, null, Modifier.size(size))
}

/** Whether picking [model] leaves the sheet open for effort/Fast choices; [showFast] false means Fast mode has no control. */
internal fun hasModelOptions(model: ModelOption?, showFast: Boolean = true): Boolean =
    model != null && (model.reasoning != null || (showFast && model.fastMode != null))

/** Whether the picker should show its loading skeleton: no catalog yet, but one is on its way. */
internal fun modelPickerLoading(models: List<ModelOption>, connection: ConnectionStatus): Boolean =
    models.isEmpty() && (connection == ConnectionStatus.Connecting || connection == ConnectionStatus.Reconnecting)

// ---------- Sheet ----------

/** Localized short label for [RuntimeMode] used in the model picker options section. */
internal fun pickerRuntimeModeLabel(mode: RuntimeMode): String = when (mode) {
    RuntimeMode.ApprovalRequired -> l10n("Supervised", "需审批")
    RuntimeMode.AutoAcceptEdits -> l10n("Auto-accept edits", "自动接受编辑")
    RuntimeMode.Auto -> l10n("Auto", "自动")
    RuntimeMode.FullAccess -> l10n("Full access", "完全访问")
}

/** Provider tab key of the favourites tab; instance ids key the others. */
internal const val FAVOURITES_TAB = "★favourites"

/**
 * Anchors the desktop/wide model popover directly above its trigger pill (like T3 Code web/desktop),
 * flipping below when the trigger sits in the upper half of the window, and clamping horizontally
 * inside the window margin.
 */
private class AnchoredPopoverPositionProvider(
    private val gapPx: Int,
    private val marginPx: Int,
    private val onDirectionChanged: (opensAbove: Boolean) -> Unit = {},
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
        val preferredX = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.left
        } else {
            anchorBounds.right - popupContentSize.width
        }
        val x = preferredX.coerceIn(marginPx, maxX)

        val spaceAbove = anchorBounds.top - gapPx - marginPx
        val spaceBelow = windowSize.height - anchorBounds.bottom - gapPx - marginPx
        val opensAbove = spaceAbove >= popupContentSize.height || spaceAbove >= spaceBelow
        onDirectionChanged(opensAbove)
        val preferredY = if (opensAbove) {
            anchorBounds.top - gapPx - popupContentSize.height
        } else {
            anchorBounds.bottom + gapPx
        }
        val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
        val y = preferredY.coerceIn(marginPx, maxY)
        return IntOffset(x, y)
    }
}

/**
 * Phone (< 600dp): full-screen T3-style model picker overlay with MD3E spring entrance/exit.
 * Desktop / wide (>= 600dp): anchored compact popover emerging from the model trigger button with spring pop animation.
 */
@Composable
internal fun ModelPickerSheet(
    models: List<ModelOption>, providers: List<ProviderInstance>, current: ModelOption?, explicit: ModelOptionValues, enabled: Boolean,
    dismiss: () -> Unit, onSetModel: (ModelOption) -> Unit, onSetModelOption: (String, Any) -> Unit, threadSelection: Boolean = false,
    preferences: ModelPreferences = ModelPreferences(), canWriteSettings: Boolean = false, onToggleFavorite: (ModelKey, Boolean) -> Unit = { _, _ -> },
    showFast: Boolean = true, loading: Boolean = false,
    runtimeMode: RuntimeMode? = null, onSetRuntimeMode: ((RuntimeMode) -> Unit)? = null,
) {
    val c = Tf.colors
    val window = zoomedWindowSizeDp()
    val usePopover = usesDialog(window.width.value) && window.width >= 520.dp
    val animationsOff = rememberAnimationsOff()
    val scope = rememberCoroutineScope()
    val latestDismiss by rememberUpdatedState(dismiss)
    val progress = remember { Animatable(if (animationsOff) 1f else 0f) }
    var dismissing by remember { mutableStateOf(false) }
    var dismissToken by remember { mutableIntStateOf(0) }
    val exitSpring = remember { spring<Float>(dampingRatio = 0.94f, stiffness = 620f) }
    LaunchedEffect(animationsOff) {
        if (dismissing) return@LaunchedEffect
        if (animationsOff) {
            progress.snapTo(1f)
        } else {
            progress.animateTo(1f, TfMotion.TelegramSheetSpring)
        }
    }

    fun dismissAnimated() {
        if (dismissing) return
        dismissing = true
        val token = ++dismissToken
        if (animationsOff) {
            try {
                latestDismiss()
            } finally {
                if (token == dismissToken) dismissing = false
            }
            return
        }
        scope.launch {
            try {
                progress.animateTo(0f, exitSpring)
                if (token == dismissToken) {
                    latestDismiss()
                }
            } finally {
                if (token == dismissToken) dismissing = false
            }
        }
    }

    if (usePopover) {
        val density = LocalDensity.current
        var opensAbove by remember { mutableStateOf(true) }
        val positionProvider = remember(density) {
            AnchoredPopoverPositionProvider(
                gapPx = with(density) { 8.dp.roundToPx() },
                marginPx = with(density) { 12.dp.roundToPx() },
                onDirectionChanged = { opensAbove = it },
            )
        }
        val currentResolved = remember(current, models) { catalogModel(current, models) }
        val hasRightPane = hasModelOptions(currentResolved, showFast) || (runtimeMode != null && onSetRuntimeMode != null)
        val multiProvider = remember(models) { models.mapTo(HashSet()) { it.instanceId }.size > 1 }
        val desiredWidth = when {
            hasRightPane && multiProvider -> 560.dp
            hasRightPane -> 510.dp
            multiProvider -> 400.dp
            else -> 356.dp
        }
        val maxW = minOf(desiredWidth, (window.width - 24.dp).coerceAtLeast(300.dp))
        val maxH = minOf(472.dp, (window.height * 0.74f).coerceAtLeast(280.dp))
        val shape = RoundedCornerShape(16.dp)
        val shiftPx = with(density) { 10.dp.toPx() }
        Popup(
            popupPositionProvider = positionProvider,
            onDismissRequest = ::dismissAnimated,
            properties = PopupProperties(focusable = true),
        ) {
            Surface(
                modifier = Modifier
                    .width(maxW)
                    .heightIn(max = maxH)
                    .graphicsLayer {
                        val p = progress.value
                        val clamped = p.coerceIn(0f, 1f)
                        val s = 0.92f + 0.08f * p
                        this.alpha = clamped
                        this.scaleX = s
                        this.scaleY = s
                        this.translationY = (1f - p) * if (opensAbove) shiftPx else -shiftPx
                        this.transformOrigin = TransformOrigin(0.18f, if (opensAbove) 1f else 0f)
                    }
                    .onPreviewKeyEvent {
                        if (it.key == Key.Escape && it.type == KeyEventType.KeyUp) {
                            dismissAnimated()
                            true
                        } else {
                            false
                        }
                    },
                shape = shape,
                color = c.sheet,
                contentColor = c.text,
                border = BorderStroke(1.dp, c.line),
                shadowElevation = 12.dp,
                tonalElevation = 0.dp,
            ) {
                ModelPickerContent(
                    models, providers, current, explicit, enabled, ::dismissAnimated, onSetModel, onSetModelOption,
                    Modifier.fillMaxWidth(), threadSelection, preferences, canWriteSettings, onToggleFavorite, showFast,
                    loading = loading, runtimeMode = runtimeMode, onSetRuntimeMode = onSetRuntimeMode, popoverMode = true,
                )
            }
        }
        return
    }

    val density = LocalDensity.current
    val enterShiftPx = with(density) { 36.dp.toPx() }

    Dialog(
        onDismissRequest = ::dismissAnimated,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val scrimAlpha = progress.value.coerceIn(0f, 1f)
                    if (scrimAlpha > 0.001f) {
                        drawRect(c.scrim.copy(alpha = c.scrim.alpha * scrimAlpha))
                    }
                },
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = progress.value
                        val clamped = p.coerceIn(0f, 1f)
                        val s = 0.965f + 0.035f * p
                        this.alpha = clamped
                        this.scaleX = s
                        this.scaleY = s
                        this.translationY = (1f - p) * enterShiftPx
                    }
                    .onPreviewKeyEvent {
                        if (it.key == Key.Escape && it.type == KeyEventType.KeyUp) {
                            dismissAnimated()
                            true
                        } else {
                            false
                        }
                    },
                color = if (c.hasBackdrop) c.sheet else c.bg,
                contentColor = c.text,
                tonalElevation = 0.dp,
            ) {
                ModelPickerContent(
                    models, providers, current, explicit, enabled, ::dismissAnimated, onSetModel, onSetModelOption,
                    Modifier.fillMaxSize(), threadSelection, preferences, canWriteSettings, onToggleFavorite, showFast,
                    loading = loading, runtimeMode = runtimeMode, onSetRuntimeMode = onSetRuntimeMode, popoverMode = false,
                )
            }
        }
    }
}

/**
 * Picker body, separate from its window chrome so it renders standalone in tests and previews.
 * [closeSheet] runs after a model pick without options and from the back/close button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModelPickerContent(
    models: List<ModelOption>, providers: List<ProviderInstance>, current: ModelOption?, explicit: ModelOptionValues, enabled: Boolean,
    closeSheet: () -> Unit, onSetModel: (ModelOption) -> Unit, onSetModelOption: (String, Any) -> Unit, modifier: Modifier = Modifier, threadSelection: Boolean = false,
    preferences: ModelPreferences = ModelPreferences(), canWriteSettings: Boolean = false, onToggleFavorite: (ModelKey, Boolean) -> Unit = { _, _ -> },
    showFast: Boolean = true, initialQuery: String = "", startOnFavourites: Boolean = false, loading: Boolean = false,
    runtimeMode: RuntimeMode? = null, onSetRuntimeMode: ((RuntimeMode) -> Unit)? = null, popoverMode: Boolean = false,
) {
    // A pick on a thread lands asynchronously: keep showing the picked model's options until the selection catches up,
    // with a 6s safety timeout so a rejected/dropped request never leaves the dock locked spinning.
    var picked by remember { mutableStateOf<ModelOption?>(null) }
    LaunchedEffect(current?.instanceId, current?.model) { picked = null }
    LaunchedEffect(picked) {
        if (picked != null) {
            delay(6_000L)
            picked = null
        }
    }
    val highlighted = catalogModel(picked ?: current, models)
    val applied = highlighted != null && highlighted.sameModelAs(current)
    val values = if (applied) explicit else emptyMap()
    val optionsEnabled = enabled && applied
    val canStar = canWriteSettings
    val starsEnabled = enabled && canStar

    val chromeProviders = remember(providers) { stableProvidersForChrome(providers) }
    val catalog = remember(models, chromeProviders, preferences, current) { buildModelCatalog(models, chromeProviders, preferences, current) }
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val results = remember(models, chromeProviders, preferences, query, catalog) {
        searchModels(models, chromeProviders, preferences, query, precomputedCatalog = catalog)
    }

    // Opens on favourites when they hold the current model (or nothing is current), else on the current model's provider.
    val initialTab = remember(catalog.sections.isEmpty(), catalog.sections.size, current?.instanceId, current?.model, highlighted?.instanceId, highlighted?.model, startOnFavourites) {
        val favouriteHit = catalog.favorites.isNotEmpty() && (highlighted == null || catalog.favorites.any { it.sameModelAs(highlighted) })
        when {
            favouriteHit || startOnFavourites -> FAVOURITES_TAB
            else -> catalog.sections.firstOrNull { it.instanceId == highlighted?.instanceId }?.instanceId ?: catalog.sections.firstOrNull()?.instanceId ?: FAVOURITES_TAB
        }
    }
    var tab by rememberSaveable { mutableStateOf<String?>(null) }
    val activeTab = tab?.takeIf { it == FAVOURITES_TAB || catalog.sections.any { s -> s.instanceId == it } } ?: initialTab
    val expandedFamilies = rememberSaveable(saver = FamilyExpansionSaver) { mutableStateMapOf<String, Boolean>() }
    // Above the width switch, so crossing 600 dp (a fold, a resized window) keeps the user's place in the list.
    val listState = rememberLazyListState()

    fun pick(option: ModelOption) {
        picked = option
        onSetModel(option)
        if (!hasModelOptions(option, showFast)) closeSheet()
    }

    val ui = PickerUi(
        models, chromeProviders, preferences, catalog, results, query, { query = it }, activeTab, highlighted, applied, values, enabled, optionsEnabled, canStar, starsEnabled,
        showFast, threadSelection, expandedFamilies, ::pick, onToggleFavorite, onSetModelOption, listState, runtimeMode, onSetRuntimeMode,
    )
    if (popoverMode || platformScreenWidthDp() >= TABLET_MIN_WIDTH.value) {
        TabletPickerBody(ui, closeSheet, loading, modifier, popoverMode = popoverMode) { tab = it; query = "" }
    } else {
        PhonePickerBody(ui, closeSheet, loading, modifier) { tab = it; query = "" }
    }
}

/** Saves which model families the user expanded or collapsed (key to flag) across recreation. */
private val FamilyExpansionSaver = Saver<SnapshotStateMap<String, Boolean>, ArrayList<String>>(
    save = { map -> ArrayList(map.entries.map { (if (it.value) "1" else "0") + it.key }) },
    restore = { saved -> mutableStateMapOf<String, Boolean>().apply { saved.forEach { put(it.substring(1), it[0] == '1') } } },
)

/** Width from which the picker lays out as wide/popover rail + list + options panes. */
internal val TABLET_MIN_WIDTH = 600.dp

/** State resolved once by [ModelPickerContent] and shared by the phone and desktop/tablet bodies. */
internal class PickerUi(
    val models: List<ModelOption>, val providers: List<ProviderInstance>, val preferences: ModelPreferences, val catalog: ModelCatalog, val results: List<ModelOption>,
    val query: String, val setQuery: (String) -> Unit, val activeTab: String, val highlighted: ModelOption?, val applied: Boolean, val values: ModelOptionValues,
    val enabled: Boolean, val optionsEnabled: Boolean, val canStar: Boolean, val starsEnabled: Boolean, val showFast: Boolean, val threadSelection: Boolean,
    val expandedFamilies: MutableMap<String, Boolean>, val pick: (ModelOption) -> Unit, val onToggleFavorite: (ModelKey, Boolean) -> Unit,
    val onSetModelOption: (String, Any) -> Unit, val listState: LazyListState,
    val runtimeMode: RuntimeMode? = null, val onSetRuntimeMode: ((RuntimeMode) -> Unit)? = null,
) {
    val searching: Boolean get() = query.isNotBlank()
    val multiProvider: Boolean get() = catalog.sections.size > 1
    val singleSection: ProviderSection? get() = catalog.sections.firstOrNull()
    val hasOptions: Boolean get() = highlighted != null && hasModelOptions(highlighted, showFast)
    val hasRuntimeOption: Boolean get() = runtimeMode != null && onSetRuntimeMode != null
    val hasAnyOptions: Boolean get() = hasOptions || hasRuntimeOption

    fun providerFor(instanceId: String): ProviderInstance? = providers.firstOrNull { it.instanceId == instanceId }

    fun favouriteRow(option: ModelOption, label: String = option.label): StarSpec {
        val starred = preferences.isFavorite(option)
        return StarSpec(starred, starsEnabled, label) { onToggleFavorite(ModelKey.of(option), !starred) }
    }
}

@Composable
private fun PhonePickerBody(ui: PickerUi, closeSheet: () -> Unit, loading: Boolean, modifier: Modifier, onRail: (String) -> Unit) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val panelBg = if (c.hasBackdrop) c.sheet else if (c.isDark) c.s1 else c.sheet
    val railBg = if (c.hasBackdrop) c.sheet else c.bg
    Column(
        modifier
            .fillMaxSize()
            .background(railBg)
            .statusBarsPadding()
            .imePadding(),
    ) {
        PhonePickerTopSearchBar(ui, closeSheet, loading)
        Crossfade(
            targetState = loading && ui.models.isEmpty(),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            animationSpec = tween(if (animationsOff) 0 else 180),
            label = "modelPickerBody",
        ) { skeleton ->
            when {
                skeleton -> PhonePickerSkeleton()
                ui.models.isEmpty() -> Box(Modifier.fillMaxSize().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                    EmptyState(TfIcons.Sparkle, tr("No models available", "暂无可用模型"), tr("Reconnect to refresh configuration.", "请重连以刷新配置。"))
                }
                else -> Row(Modifier.fillMaxSize()) {
                    if (ui.multiProvider) {
                        PhoneProviderRail(ui, onRail, railBg)
                        VerticalDivider(color = c.line.copy(alpha = 0.65f))
                    }
                    Surface(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        shape = RoundedCornerShape(topStart = if (ui.multiProvider) 18.dp else 20.dp, topEnd = 20.dp),
                        color = panelBg,
                        contentColor = c.text,
                        tonalElevation = 0.dp,
                    ) {
                        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                            PhoneSectionHeader(ui)
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                AnimatedPickerLazyList(ui, cardSurfaceBg = panelBg, compact = false)
                            }
                            if (ui.hasAnyOptions) {
                                PhoneOptionsCard(ui)
                            } else {
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhonePickerTopSearchBar(ui: PickerUi, closeSheet: () -> Unit, loading: Boolean) {
    val c = Tf.colors
    val focus = LocalFocusManager.current
    val searchModelsDesc = tr("Search models", "搜索模型")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TfIconButton(TfIcons.Back, tr("Close", "关闭"), closeSheet, Modifier.size(44.dp), tint = c.text)
        Box(
            Modifier
                .weight(1f)
                .height(44.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (c.isDark) c.s1 else c.s2)
                .border(1.dp, c.line.copy(alpha = 0.9f), RoundedCornerShape(999.dp))
                .padding(horizontal = 14.dp)
                .semantics { contentDescription = searchModelsDesc },
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(TfIcons.Search, null, Modifier.size(18.dp), tint = c.muted)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (ui.query.isEmpty()) {
                        Text(
                            tr("Find a model", "查找模型"),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = ui.query,
                        onValueChange = ui.setQuery,
                        enabled = !(loading && ui.models.isEmpty()),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, color = c.text),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (ui.query.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { ui.setQuery("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(TfIcons.Close, tr("Clear search", "清除搜索"), Modifier.size(16.dp), tint = c.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun PhoneProviderRail(ui: PickerUi, onRail: (String) -> Unit, railBg: Color) {
    val c = Tf.colors
    val favourites = ui.catalog.favorites
    Column(
        Modifier
            .width(58.dp)
            .fillMaxHeight()
            .background(railBg)
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val onFavourites = !ui.searching && ui.activeTab == FAVOURITES_TAB
        val favouritesDesc = if (favourites.isEmpty()) tr("Favourites", "收藏") else tr("Favourites, ${favourites.size} models", "收藏，${favourites.size} 个模型")
        PhoneRailItem(selected = onFavourites, description = favouritesDesc, onClick = { onRail(FAVOURITES_TAB) }) {
            Icon(
                if (onFavourites) TfIcons.StarFilled else TfIcons.Star,
                null,
                Modifier.size(21.dp),
                tint = if (onFavourites) c.text else c.muted,
            )
        }
        ui.catalog.sections.forEach { section ->
            val selected = !ui.searching && ui.activeTab == section.instanceId
            val provider = ui.providerFor(section.instanceId)
            val badgeBorder = if (selected) c.s2 else railBg
            PhoneRailItem(selected = selected, description = section.title, onClick = { onRail(section.instanceId) }) {
                ProviderAccountMark(
                    driver = section.driver,
                    provider = provider,
                    catalog = ui.providers,
                    iconSize = 22.dp,
                    badgeBorderColor = badgeBorder,
                )
            }
        }
    }
}

@Composable
private fun PhoneRailItem(selected: Boolean, description: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val shape = RoundedCornerShape(14.dp)
    val bgState = animateColorAsState(
        targetValue = if (selected) (if (c.isDark) c.s2 else c.accentSoft) else Color.Transparent,
        animationSpec = if (animationsOff) tween(0) else TfMotion.md3eFastEffects(),
        label = "phoneRailBg",
    )
    val iconScaleState = animateFloatAsState(
        targetValue = if (selected) 1.06f else 1f,
        animationSpec = if (animationsOff) tween(0) else TfMotion.md3eFastSpatial(),
        label = "phoneRailScale",
    )
    Box(
        Modifier
            .size(46.dp)
            .tactileSpringPress(pressedScale = 0.90f)
            .clip(shape)
            .drawBehind { drawRoundRect(color = bgState.value, cornerRadius = CornerRadius(14.dp.toPx())) }
            .focusRing(shape)
            .handPointer()
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.graphicsLayer {
                val s = iconScaleState.value
                scaleX = s
                scaleY = s
            },
        ) {
            icon()
        }
    }
}

@Composable
private fun PhoneSectionHeader(ui: PickerUi) {
    val c = Tf.colors
    val panelBg = if (c.isDark) c.s1 else c.sheet
    val animationsOff = rememberAnimationsOff()
    val headerKey = PickerPaneKey(ui.searching, if (ui.multiProvider) ui.activeTab else (ui.singleSection?.instanceId ?: ui.activeTab))
    val spatialSpec = remember { TfMotion.md3eFastSpatial<IntOffset>() }
    val effectsSpec = remember { TfMotion.md3eFastEffects<Float>() }
    AnimatedContent(
        targetState = headerKey,
        transitionSpec = {
            if (animationsOff) {
                EnterTransition.None togetherWith ExitTransition.None using null
            } else {
                val forward = pickerTabOrder(targetState.tab, ui.catalog) >= pickerTabOrder(initialState.tab, ui.catalog)
                val enter = slideInVertically(spatialSpec) { if (forward) (it / 2).coerceAtLeast(8) else -(it / 2).coerceAtLeast(8) } + fadeIn(effectsSpec)
                val exit = slideOutVertically(tween(110)) { if (forward) -(it / 3).coerceAtLeast(6) else (it / 3).coerceAtLeast(6) } + fadeOut(tween(100))
                enter togetherWith exit using null
            }
        },
        label = "phoneSectionHeader",
    ) { state ->
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when {
                state.searching -> {
                    Icon(TfIcons.Search, null, Modifier.size(14.dp), tint = c.muted)
                    Text(
                        tr("Results (${ui.results.size})", "搜索结果（${ui.results.size}）"),
                        style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = c.muted,
                    )
                }
                ui.multiProvider && state.tab == FAVOURITES_TAB -> {
                    Icon(TfIcons.StarFilled, null, Modifier.size(14.dp), tint = c.muted)
                    Text(
                        tr("Favourites", "收藏"),
                        style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = c.muted,
                    )
                }
                else -> {
                    val section = if (ui.multiProvider) {
                        ui.catalog.sections.firstOrNull { it.instanceId == state.tab }
                    } else {
                        ui.singleSection
                    }
                    if (section != null) {
                        val provider = ui.providerFor(section.instanceId)
                        ProviderAccountMark(
                            driver = section.driver,
                            provider = provider,
                            catalog = ui.providers,
                            iconSize = 16.dp,
                            badgeBorderColor = panelBg,
                        )
                        Text(
                            section.title,
                            style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!ui.multiProvider && ui.threadSelection) {
                            Text(tr("· Locked to this thread", "· 已锁定为当前对话"), style = TrefoilType.meta, color = c.muted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhoneOptionsCard(ui: PickerUi) {
    val c = Tf.colors
    val highlighted = ui.highlighted
    val reasoning = highlighted?.reasoning
    val fast = highlighted?.fastMode?.takeIf { ui.showFast }
    val hasRuntime = ui.hasRuntimeOption
    if (reasoning == null && fast == null && !hasRuntime) return

    var reasoningExpanded by remember(highlighted?.instanceId, highlighted?.model) { mutableStateOf(false) }
    var runtimeExpanded by remember { mutableStateOf(false) }
    val cardBg = if (c.isDark) c.s2 else c.s2.copy(alpha = 0.85f)
    val cardShape = RoundedCornerShape(16.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            tr("Options", "选项"),
            style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
            color = c.muted,
            modifier = Modifier.padding(start = 4.dp),
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = cardShape,
            color = cardBg,
            contentColor = c.text,
            tonalElevation = 0.dp,
        ) {
            Column(Modifier.fillMaxWidth()) {
                var itemCount = 0
                if (reasoning != null) {
                    val choices = reasoning.selectableChoices
                    val currentChoice = reasoningChoice(highlighted, ui.values, ui.threadSelection)
                    val reasoningTitle = if (reasoning.label.isBlank() || reasoning.label == "Reasoning") tr("Thinking", "思考") else reasoning.label
                    val animationsOff = rememberAnimationsOff()
                    val chevronRotState = animateFloatAsState(
                        targetValue = if (reasoningExpanded) 180f else 0f,
                        animationSpec = tween(if (animationsOff) 0 else 180),
                        label = "phoneReasoningChevron",
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(enabled = ui.optionsEnabled, role = Role.Button) {
                                reasoningExpanded = !reasoningExpanded
                                if (reasoningExpanded) runtimeExpanded = false
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            reasoningTitle,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                            color = if (ui.optionsEnabled) c.text else c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!ui.applied) {
                            WorkingSpinner(size = 12.dp)
                        } else if (currentChoice != null) {
                            Text(
                                currentChoice.label,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                color = c.muted,
                                maxLines = 1,
                            )
                        }
                        Icon(TfIcons.ChevronDown, null, Modifier.size(16.dp).graphicsLayer { rotationZ = chevronRotState.value }, tint = c.muted)
                    }
                    AnimatedVisibility(
                        visible = reasoningExpanded,
                        enter = if (animationsOff) EnterTransition.None else expandVertically(tween(180)) + fadeIn(tween(140)),
                        exit = if (animationsOff) ExitTransition.None else shrinkVertically(tween(160)) + fadeOut(tween(100)),
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            choices.forEachIndexed { index, option ->
                                val selected = option.id == currentChoice?.id
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 42.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) c.accentSoft else Color.Transparent)
                                        .selectable(selected, ui.optionsEnabled, Role.RadioButton) {
                                            ui.onSetModelOption(reasoning.id, option.id)
                                            reasoningExpanded = false
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .semantics { contentDescription = "$reasoningTitle ${option.label}" },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        TfIcons.effort(effortBarCount(index, choices.size)),
                                        null,
                                        Modifier.size(15.dp),
                                        tint = if (selected) c.accent else c.muted,
                                    )
                                    Text(
                                        option.label,
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                                        color = if (selected) c.accent else c.text,
                                    )
                                    if (selected) Icon(TfIcons.Check, null, Modifier.size(15.dp), tint = c.accent)
                                }
                            }
                        }
                    }
                    itemCount++
                }

                if (fast != null) {
                    if (itemCount > 0) HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = c.line.copy(alpha = 0.6f))
                    val on = fastModeOn(highlighted, ui.values)
                    val fastLabel = if (fast.label.isBlank() || fast.label == "Fast mode") tr("Fast mode", "快速模式") else fast.label
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(on, ui.optionsEnabled, Role.Switch) { ui.onSetModelOption(fast.id, !on) }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .semantics { contentDescription = fastLabel },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            fastLabel,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                            color = if (ui.optionsEnabled) c.text else c.muted,
                        )
                        Switch(on, null, enabled = ui.optionsEnabled)
                    }
                    itemCount++
                }

                if (hasRuntime) {
                    val mode = ui.runtimeMode
                    val onSetMode = ui.onSetRuntimeMode
                    if (mode != null && onSetMode != null) {
                        if (itemCount > 0) HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = c.line.copy(alpha = 0.6f))
                        val allowedModes = remember(highlighted) { allowedRuntimeModes(highlighted) }
                        val animationsOff = rememberAnimationsOff()
                        val chevronRotState = animateFloatAsState(
                            targetValue = if (runtimeExpanded) 180f else 0f,
                            animationSpec = tween(if (animationsOff) 0 else 180),
                            label = "phoneRuntimeChevron",
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable(enabled = ui.enabled, role = Role.Button) {
                                    runtimeExpanded = !runtimeExpanded
                                    if (runtimeExpanded) reasoningExpanded = false
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                tr("Runtime", "运行环境"),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                color = if (ui.enabled) c.text else c.muted,
                            )
                            Text(
                                pickerRuntimeModeLabel(mode),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                color = c.muted,
                                maxLines = 1,
                            )
                            Icon(TfIcons.ChevronDown, null, Modifier.size(16.dp).graphicsLayer { rotationZ = chevronRotState.value }, tint = c.muted)
                        }
                        AnimatedVisibility(
                            visible = runtimeExpanded,
                            enter = if (animationsOff) EnterTransition.None else expandVertically(tween(180)) + fadeIn(tween(140)),
                            exit = if (animationsOff) ExitTransition.None else shrinkVertically(tween(160)) + fadeOut(tween(100)),
                        ) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                allowedModes.forEach { option ->
                                    val selected = option == mode
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 42.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (selected) c.accentSoft else Color.Transparent)
                                            .selectable(selected, ui.enabled, Role.RadioButton) {
                                                onSetMode(option)
                                                runtimeExpanded = false
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(option.icon, null, Modifier.size(15.dp), tint = if (selected) c.accent else c.muted)
                                        Text(
                                            pickerRuntimeModeLabel(option),
                                            Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                                            color = if (selected) c.accent else c.text,
                                        )
                                        if (selected) Icon(TfIcons.Check, null, Modifier.size(15.dp), tint = c.accent)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhonePickerSkeleton() {
    val c = Tf.colors
    val alpha = rememberSkeletonAlpha()
    val loadingDesc = tr("Loading models", "正在加载模型")
    Row(Modifier.fillMaxSize().testTag("model-picker-loading").semantics(mergeDescendants = true) { contentDescription = loadingDesc }) {
        Column(
            Modifier.width(58.dp).fillMaxHeight().navigationBarsPadding().padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            repeat(4) {
                Box(Modifier.size(30.dp).graphicsLayer { this.alpha = alpha() }.background(c.s2, CircleShape))
            }
        }
        VerticalDivider(color = c.line.copy(alpha = 0.65f))
        Surface(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 20.dp),
            color = if (c.isDark) c.s1 else c.sheet,
        ) {
            Column(Modifier.padding(14.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(72.dp, 14.dp).graphicsLayer { this.alpha = alpha() }.background(c.s3, RoundedCornerShape(6.dp)))
                repeat(4) {
                    Box(Modifier.fillMaxWidth().height(56.dp).graphicsLayer { this.alpha = alpha() }.background(c.s2, RoundedCornerShape(14.dp)))
                }
            }
        }
    }
}

@Composable
internal fun PickerTitleRow(closeSheet: () -> Unit) {
    val c = Tf.colors
    Row(Modifier.padding(start = 20.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Model", "模型"), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, color = c.text)
        TfIconButton(TfIcons.Close, tr("Close", "关闭"), closeSheet, Modifier.size(48.dp), tint = c.text)
    }
}

/** Compact pill search bar used in the wide/popover picker. */
@Composable
internal fun PickerSearchField(ui: PickerUi, alwaysShow: Boolean = false, compact: Boolean = false) {
    if (!alwaysShow && !(ui.models.size >= 5 || ui.query.isNotEmpty())) return
    val c = Tf.colors
    val focus = LocalFocusManager.current
    val searchModelsDesc = tr("Search models", "搜索模型")
    val height = if (compact) 36.dp else 42.dp
    val shape = RoundedCornerShape(if (compact) 10.dp else 999.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 4.dp else 6.dp)
            .height(height)
            .clip(shape)
            .background(if (c.isDark) c.s1 else c.s2)
            .border(1.dp, c.line.copy(alpha = 0.85f), shape)
            .padding(horizontal = 10.dp)
            .semantics { contentDescription = searchModelsDesc },
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(TfIcons.Search, null, Modifier.size(16.dp), tint = c.muted)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (ui.query.isEmpty()) {
                    Text(
                        tr("Find a model…", "查找模型…"),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = ui.query,
                    onValueChange = ui.setQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (ui.query.isNotEmpty()) {
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .handPointer()
                        .clickable(role = Role.Button) { ui.setQuery("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TfIcons.Close, tr("Clear search", "清除搜索"), Modifier.size(14.dp), tint = c.muted)
                }
            }
        }
    }
}

/** Provider banner above the list when only one provider is offered (e.g. a thread locked to it). */
@Composable
internal fun SingleProviderBanner(section: ProviderSection, threadSelection: Boolean) {
    val c = Tf.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ProviderMark(section.driver, null, Modifier.size(15.dp))
        Text(section.title, style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold), color = c.text)
        if (threadSelection) Text(tr("· Locked to this thread", "· 已锁定为当前对话"), style = TrefoilType.meta, color = c.muted)
    }
    HorizontalDivider(color = c.line)
}

private data class PickerPaneKey(val searching: Boolean, val tab: String)

private fun pickerTabOrder(tab: String, catalog: ModelCatalog): Int {
    if (tab == FAVOURITES_TAB) return 0
    val idx = catalog.sections.indexOfFirst { it.instanceId == tab }
    return if (idx >= 0) idx + 1 else Int.MAX_VALUE
}

/**
 * Wraps [PickerLazyList] in a direction-aware MD3E [AnimatedContent] transition when switching between
 * favourites/providers or toggling search, while preserving [PickerUi.listState] for the active pane.
 */
@Composable
internal fun AnimatedPickerLazyList(ui: PickerUi, cardSurfaceBg: Color = Tf.colors.sheet, compact: Boolean = false) {
    val animationsOff = rememberAnimationsOff()
    val currentKey = PickerPaneKey(ui.searching, ui.activeTab)
    val spatialSpec = remember { TfMotion.md3eFastSpatial<IntOffset>() }
    val effectsSpec = remember { TfMotion.md3eFastEffects<Float>() }
    AnimatedContent(
        targetState = currentKey,
        transitionSpec = {
            if (animationsOff) {
                EnterTransition.None togetherWith ExitTransition.None using null
            } else if (targetState.searching != initialState.searching) {
                val enter = fadeIn(effectsSpec) + scaleIn(tween(170), initialScale = 0.985f)
                val exit = fadeOut(tween(100)) + scaleOut(tween(100), targetScale = 0.985f)
                enter togetherWith exit using null
            } else {
                val forward = pickerTabOrder(targetState.tab, ui.catalog) >= pickerTabOrder(initialState.tab, ui.catalog)
                val enter = slideInVertically(spatialSpec) { h ->
                    val shift = (h * 0.08f).toInt().coerceIn(14, 34)
                    if (forward) shift else -shift
                } + fadeIn(effectsSpec)
                val exit = slideOutVertically(tween(130)) { h ->
                    val shift = (h * 0.05f).toInt().coerceIn(10, 24)
                    if (forward) -shift else shift
                } + fadeOut(tween(110))
                enter togetherWith exit using null
            }
        },
        label = "modelPickerProviderList",
    ) { paneKey ->
        // Keep ui.listState bound to the active pane so width transitions preserve scroll position;
        // exiting snapshots use their own lightweight state to avoid sharing one LazyListState across two lists.
        val paneListState = if (paneKey == currentKey) ui.listState else rememberLazyListState()
        PickerLazyList(
            ui = ui,
            cardSurfaceBg = cardSurfaceBg,
            compact = compact,
            overrideSearching = paneKey.searching,
            overrideTab = paneKey.tab,
            overrideListState = paneListState,
        )
    }
}

/** The scrolling list: search results, the favourites tab, or one provider's families, per [PickerUi.activeTab]. */
@Composable
internal fun PickerLazyList(
    ui: PickerUi,
    cardSurfaceBg: Color = Tf.colors.sheet,
    compact: Boolean = false,
    overrideSearching: Boolean = ui.searching,
    overrideTab: String = ui.activeTab,
    overrideListState: LazyListState = ui.listState,
) {
    val pick = ui.pick
    val highlighted = ui.highlighted
    val enabled = ui.enabled
    LazyColumn(
        state = overrideListState,
        contentPadding = PaddingValues(start = if (compact) 8.dp else 10.dp, end = if (compact) 8.dp else 10.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
    ) {
        item(key = "top-gap") { Spacer(Modifier.height(2.dp)) }
        when {
            overrideSearching -> {
                if (ui.results.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(tr("No models match \"${ui.query.trim()}\"", "没有匹配“${ui.query.trim()}”的模型"), style = MaterialTheme.typography.bodyMedium, color = Tf.colors.muted, textAlign = TextAlign.Center)
                        TextButton(onClick = { ui.setQuery("") }) { Text(tr("Clear search", "清除搜索"), color = Tf.colors.accent) }
                    }
                }
                itemsIndexed(ui.results, key = { _, m -> "s:${m.instanceId}:${m.model}" }) { _, option ->
                    val driver = providerDriver(option.instanceId, ui.providers)
                    val provider = ui.providerFor(option.instanceId)
                    ModelRow(
                        title = option.label,
                        subtitle = instanceHeader(option.instanceId, ui.providers).takeIf { ui.multiProvider },
                        driver = driver,
                        provider = provider,
                        catalog = ui.providers,
                        badge = option.badge,
                        isDefault = option.isDefault,
                        selected = option.sameModelAs(highlighted),
                        enabled = enabled,
                        description = tr("Model ${option.label}", "模型 ${option.label}"),
                        pill = null,
                        star = ui.favouriteRow(option),
                        notice = option.notice,
                        cardSurfaceBg = cardSurfaceBg,
                        compact = compact,
                        onClick = { pick(option) },
                    )
                }
            }
            !ui.multiProvider -> {
                val section = ui.singleSection
                if (ui.catalog.favorites.isNotEmpty()) {
                    stickyHeader(key = "h:favourites") { PickerHeader(tr("Favourites", "收藏"), top = 6.dp, bg = cardSurfaceBg) }
                    itemsIndexed(ui.catalog.favorites, key = { _, m -> "f:${m.instanceId}\u0000${m.model}" }) { _, option ->
                        ModelRow(
                            title = option.label,
                            subtitle = null,
                            driver = null,
                            provider = null,
                            catalog = ui.providers,
                            badge = option.badge,
                            isDefault = option.isDefault,
                            selected = option.sameModelAs(highlighted),
                            enabled = enabled,
                            description = tr("Model ${option.label}", "模型 ${option.label}"),
                            pill = null,
                            star = ui.favouriteRow(option),
                            notice = option.notice,
                            cardSurfaceBg = cardSurfaceBg,
                            compact = compact,
                            onClick = { pick(option) },
                        )
                    }
                    stickyHeader(key = "h:all") { PickerHeader(tr("All models", "全部模型"), top = 10.dp, bg = cardSurfaceBg) }
                }
                if (section != null) familyItems(section, highlighted, enabled, ui.expandedFamilies, pick, ui::favouriteRow, ui.providers, cardSurfaceBg, compact)
            }
            overrideTab == FAVOURITES_TAB -> {
                if (ui.catalog.favorites.isEmpty()) item {
                    EmptyState(TfIcons.Star, tr("No favourites yet", "暂无收藏模型"),
                        if (ui.canStar) tr("Star models in any provider tab to pin them here and sync with desktop.", "在任意服务商标签页中收藏模型即可置顶显示，并与桌面端同步。") else tr("Connect with settings write access to edit favourites.", "需要具备设置写入权限的连接才能编辑收藏。"),
                        Modifier.padding(bottom = 16.dp))
                }
                itemsIndexed(ui.catalog.favorites, key = { _, m -> "f:${m.instanceId}\u0000${m.model}" }) { _, option ->
                    ModelRow(
                        title = option.label,
                        subtitle = instanceHeader(option.instanceId, ui.providers),
                        driver = providerDriver(option.instanceId, ui.providers),
                        provider = ui.providerFor(option.instanceId),
                        catalog = ui.providers,
                        badge = option.badge,
                        isDefault = option.isDefault,
                        selected = option.sameModelAs(highlighted),
                        enabled = enabled,
                        description = tr("Model ${option.label}", "模型 ${option.label}"),
                        pill = null,
                        star = ui.favouriteRow(option),
                        notice = option.notice,
                        cardSurfaceBg = cardSurfaceBg,
                        compact = compact,
                        onClick = { pick(option) },
                    )
                }
            }
            else -> ui.catalog.sections.firstOrNull { it.instanceId == overrideTab }?.let {
                familyItems(it, highlighted, enabled, ui.expandedFamilies, pick, ui::favouriteRow, ui.providers, cardSurfaceBg, compact)
            }
        }
    }
}

/** The driver of [instanceId], or the id itself when the instance is not listed (as [buildModelCatalog] does). */
internal fun providerDriver(instanceId: String, providers: List<ProviderInstance>): String = providers.firstOrNull { it.instanceId == instanceId }?.driver ?: instanceId

/** In-list section label; opaque so rows scrolling underneath a pinned header don't show through. */
@Composable
private fun PickerHeader(text: String, top: Dp, bg: Color = Tf.colors.sheet) {
    SectionLabel(text, Modifier.fillMaxWidth().background(bg).padding(start = 10.dp, top = top, bottom = 4.dp))
}

/** True while the host window is paused / screen is off so infinite animations freeze immediately. */
val LocalHostAnimationsPaused = compositionLocalOf { false }

/** True when the system animator duration scale is 0 (animations off) or the host paused animations. */
@Composable
internal fun rememberAnimationsOff(): Boolean =
    platformReducedMotion() || LocalHostAnimationsPaused.current

/** Pulsing alpha for placeholder bars (0.55..1.0), read lazily from a graphics layer; static when animations are off. */
@Composable
internal fun rememberSkeletonAlpha(): () -> Float {
    val pulse = if (rememberAnimationsOff()) null else rememberInfiniteTransition(label = "modelSkeleton")
        .animateFloat(.55f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "modelSkeletonAlpha")
    return { pulse?.value ?: .75f }
}

internal class StarSpec(val starred: Boolean, val enabled: Boolean, val label: String, val toggle: () -> Unit)

private class VersionPillSpec(val label: String, val expanded: Boolean, val description: String, val toggle: () -> Unit)

/** One provider's families as lazy items: a row per family, its version tray when expanded, and an OLDER divider before legacy-only families. */
@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.familyItems(
    section: ProviderSection, highlighted: ModelOption?, enabled: Boolean, expandedFamilies: MutableMap<String, Boolean>,
    pick: (ModelOption) -> Unit, star: (ModelOption, String) -> StarSpec,
    providers: List<ProviderInstance>, cardSurfaceBg: Color, compact: Boolean,
) {
    val firstLegacy = section.families.indexOfFirst { f -> f.versions.all { it.isLegacy } }.takeIf { it > 0 }
    val provider = providers.firstOrNull { it.instanceId == section.instanceId }
    section.families.forEachIndexed { index, family ->
        if (index == firstLegacy) stickyHeader(key = "older:${section.instanceId}") { PickerHeader(tr("Older", "较早版本"), top = 10.dp, bg = cardSurfaceBg) }
        item(key = "fam:${section.instanceId}\u0000${family.key}") {
            val multi = family.versions.size > 1
            val selectedMember = family.versions.firstOrNull { it.sameModelAs(highlighted) }
            val shown = selectedMember ?: family.latest
            val stateKey = "${section.instanceId}\u0000${family.key}"
            val expanded = expandedFamilies[stateKey] ?: (selectedMember != null && selectedMember != family.latest)
            val title = if (multi) family.name else family.latest.label
            val verText = versionLabel(shown) ?: shown.label
            val pill = if (multi) VersionPillSpec(verText, expanded, tr("${family.name} versions, $verText", "${family.name} 版本，$verText")) { expandedFamilies[stateKey] = !expanded } else null
            Column {
                ModelRow(
                    title = title,
                    subtitle = null,
                    driver = section.driver,
                    provider = provider,
                    catalog = providers,
                    badge = shown.badge,
                    isDefault = shown.isDefault,
                    selected = selectedMember != null,
                    enabled = enabled,
                    description = tr("Model ${if (multi) family.name else family.latest.label}", "模型 ${if (multi) family.name else family.latest.label}"),
                    pill = pill,
                    star = star(shown, shown.label),
                    notice = shown.notice,
                    cardSurfaceBg = cardSurfaceBg,
                    compact = compact,
                    onClick = { pick(shown) },
                )
                val animationsOff = rememberAnimationsOff()
                AnimatedVisibility(
                    visible = multi && expanded,
                    enter = if (animationsOff) EnterTransition.None else expandVertically(tween(180)) + fadeIn(tween(140)),
                    exit = if (animationsOff) ExitTransition.None else shrinkVertically(tween(180)) + fadeOut(tween(100)),
                ) {
                    FlowRow(Modifier.padding(start = 34.dp, end = 12.dp, top = 2.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        family.versions.forEachIndexed { vi, v -> VersionChip(family, v, vi == 0 && selectedMember != null && selectedMember != family.latest, v.sameModelAs(selectedMember), enabled, star(v, v.label).starred) { pick(v) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionChip(family: ModelFamily, version: ModelOption, offerLatest: Boolean, selected: Boolean, enabled: Boolean, favourite: Boolean, onClick: () -> Unit) {
    val c = Tf.colors
    val versionText = versionLabel(version) ?: version.label
    val text = versionText + (if (offerLatest) tr(" · Latest", " · 最新") else "") + (if (version.isLegacy) tr(" · Legacy", " · 旧版") else "")
    val versionDesc = tr("${family.name} version $versionText", "${family.name} 版本 $versionText")
    FilterChip(
        selected, onClick,
        label = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text, style = TrefoilType.mono.copy(fontSize = 13.sp))
                version.badge?.let { NewBadge(it, selected, enabled) }
            }
        },
        enabled = enabled,
        modifier = Modifier.semantics { role = Role.RadioButton; contentDescription = versionDesc },
        leadingIcon = if (selected) ({ Icon(TfIcons.Check, null, Modifier.size(14.dp)) }) else null,
        trailingIcon = if (favourite) ({ Icon(TfIcons.StarFilled, null, Modifier.size(12.dp), tint = if (enabled) c.amber else c.amber.copy(alpha = .4f)) }) else null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent, labelColor = if (version.isLegacy) c.muted else c.text, iconColor = c.accent,
            selectedContainerColor = c.accentSoft, selectedLabelColor = c.accent, selectedLeadingIconColor = c.accent,
            disabledContainerColor = Color.Transparent, disabledLabelColor = c.muted, disabledLeadingIconColor = c.muted, disabledSelectedContainerColor = c.s2,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled, selected, borderColor = c.line, selectedBorderColor = c.accent, disabledBorderColor = c.line.copy(alpha = .5f), disabledSelectedBorderColor = c.line,
        ),
    )
}

/** The NEW-style badge; tinted so it stays visible on a selected (accentSoft) row and muted when the picker is disabled. */
@Composable
private fun NewBadge(badge: String, selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val background = when {
        !enabled -> c.s3
        selected -> c.accent.copy(alpha = .16f)
        else -> c.accentSoft
    }
    Text(
        badge.uppercase(), modifier.padding(start = 6.dp).height(18.dp).background(background, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp).wrapContentHeight(Alignment.CenterVertically),
        style = TrefoilType.section.copy(fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 0.sp), color = if (enabled) c.accent else c.muted, maxLines = 1,
    )
}

/** Quiet muted badge for default models (matching T3 Code mobile's "默认" chip). */
@Composable
private fun DefaultBadge(enabled: Boolean, modifier: Modifier = Modifier) {
    val c = Tf.colors
    Text(
        tr("Default", "默认"),
        modifier
            .padding(start = 6.dp)
            .height(18.dp)
            .background(if (c.isDark) c.s3 else c.s2, RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp)
            .wrapContentHeight(Alignment.CenterVertically),
        style = TrefoilType.meta.copy(fontSize = 10.5.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium),
        color = if (enabled) c.muted else c.muted.copy(alpha = 0.6f),
        maxLines = 1,
    )
}

/** Crisp radio indicator with MD3E spring inner-dot pop when selected. */
@Composable
private fun ModelRadioDot(selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val targetRing = when {
        selected && enabled -> c.accent
        selected -> c.muted
        else -> c.muted.copy(alpha = if (enabled) 0.72f else 0.4f)
    }
    val ringColorState = animateColorAsState(
        targetValue = targetRing,
        animationSpec = if (animationsOff) tween(0) else TfMotion.md3eFastEffects(),
        label = "radioRingColor",
    )
    val dotScaleState = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (animationsOff) tween(0) else TfMotion.md3eFastSpatial(),
        label = "radioDotScale",
    )
    Box(
        modifier
            .size(18.dp)
            .drawBehind {
                val strokePx = 1.75.dp.toPx()
                val ringColor = ringColorState.value
                drawCircle(
                    color = ringColor,
                    radius = (size.minDimension - strokePx) / 2f,
                    style = Stroke(width = strokePx),
                )
                val s = dotScaleState.value.coerceAtLeast(0f)
                if (s > 0.02f) {
                    drawCircle(
                        color = ringColor,
                        radius = (9.dp.toPx() / 2f) * s,
                    )
                }
            },
    )
}

/**
 * A model or family row matching T3 Code's layout: radio indicator, provider mark (with multi-account badge),
 * bold model title (+ Default / NEW badges) and optional account subtitle, optional version pill, and star button.
 */
@Composable
private fun ModelRow(
    title: String,
    subtitle: String?,
    driver: String?,
    provider: ProviderInstance?,
    catalog: List<ProviderInstance>,
    badge: String?,
    isDefault: Boolean,
    selected: Boolean,
    enabled: Boolean,
    description: String,
    pill: VersionPillSpec?,
    star: StarSpec,
    notice: String? = null,
    cardSurfaceBg: Color,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(if (compact) 10.dp else 14.dp)
    val rowBg = when {
        !selected -> Color.Transparent
        !enabled -> c.s2
        c.isDark -> c.s2
        else -> c.accentSoft
    }
    val badgeBorder = if (selected) rowBg else cardSurfaceBg
    Row(
        Modifier
            .fillMaxWidth()
            .background(rowBg, shape)
            .padding(end = if (compact) 2.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = if (compact) 44.dp else 56.dp)
                .clip(shape)
                .focusRing(shape)
                .handPointer()
                .selectable(selected, enabled, Role.RadioButton, onClick = onClick)
                .padding(start = if (compact) 8.dp else 12.dp, top = if (compact) 4.dp else 6.dp, bottom = if (compact) 4.dp else 6.dp)
                .semantics { contentDescription = description },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModelRadioDot(selected = selected, enabled = enabled)
            Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
            if (driver != null) {
                ProviderAccountMark(
                    driver = driver,
                    provider = provider,
                    catalog = catalog,
                    iconSize = if (compact) 18.dp else 20.dp,
                    badgeBorderColor = badgeBorder,
                )
                Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
            }
            Column(Modifier.weight(1f, fill = false)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = if (compact) 13.5.sp else 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (enabled) c.text else c.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isDefault) DefaultBadge(enabled)
                    if (badge != null) NewBadge(badge, selected, enabled)
                }
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = TrefoilType.meta.copy(fontSize = if (compact) 11.5.sp else 12.5.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (notice != null) {
                    Text(
                        notice,
                        style = TrefoilType.meta.copy(fontSize = if (compact) 11.5.sp else 12.sp),
                        color = c.muted,
                    )
                }
            }
        }
        if (pill != null) VersionPill(pill, selected, enabled)
        StarButton(star, compact = compact)
    }
}

@Composable
private fun VersionPill(pill: VersionPillSpec, selected: Boolean, enabled: Boolean) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val rotationState = animateFloatAsState(
        targetValue = if (pill.expanded) 180f else 0f,
        animationSpec = tween(if (animationsOff) 0 else 180),
        label = "versionChevron",
    )
    val expandedState = if (pill.expanded) tr("Expanded", "已展开") else tr("Collapsed", "已折叠")
    Box(
        Modifier.minimumInteractiveComponentSize().focusRing().handPointer().clickable(role = Role.Button, onClick = pill.toggle).semantics { contentDescription = pill.description; stateDescription = expandedState },
        contentAlignment = Alignment.Center,
    ) {
        val pillShape = RoundedCornerShape(8.dp)
        val highlighted = selected && enabled
        Row(
            Modifier.height(28.dp).background(if (highlighted) c.accent.copy(alpha = .16f) else c.s2, pillShape).then(if (highlighted) Modifier else Modifier.border(1.dp, c.line, pillShape)).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(pill.label, style = TrefoilType.mono.copy(fontSize = 12.sp), color = if (highlighted) c.accent else if (enabled) c.text else c.muted, maxLines = 1)
            Icon(TfIcons.ChevronDown, null, Modifier.size(12.dp).graphicsLayer { rotationZ = rotationState.value }, tint = if (highlighted) c.accent else c.muted)
        }
    }
}

@Composable
private fun StarButton(star: StarSpec, compact: Boolean = false) {
    val c = Tf.colors
    val description = if (star.starred) tr("Remove ${star.label} from favourites", "从收藏中移除 ${star.label}") else tr("Favourite ${star.label}", "收藏 ${star.label}")
    val unavailableDescription = tr("$description, unavailable", "$description，不可用")
    // The pop plays on a user tap only: it starts at rest (1f), so first composition and list recycling never animate.
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val animationsOff = rememberAnimationsOff()
    val buttonSize = if (compact) 36.dp else 44.dp
    TfTooltip(description) {
        IconToggleButton(
            star.starred, {
                haptics.performHapticFeedback(if (star.starred) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                if (!animationsOff) scope.launch { scale.snapTo(.6f); scale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 600f)) }
                star.toggle()
            },
            Modifier.size(buttonSize).focusRing().handPointer(star.enabled).semantics { contentDescription = if (star.enabled) description else unavailableDescription }, enabled = star.enabled,
        ) {
            Icon(
                if (star.starred) TfIcons.StarFilled else TfIcons.Star, null,
                Modifier.size(if (compact) 16.dp else 18.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value }.alpha(if (star.enabled) 1f else .3f),
                tint = if (star.starred) (if (c.isDark) c.text else c.amber) else c.muted,
            )
        }
    }
}

@Composable
internal fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, modifier: Modifier = Modifier) {
    val c = Tf.colors
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, Modifier.size(28.dp), tint = c.muted)
        Text(title, style = MaterialTheme.typography.bodyLarge, color = c.text, textAlign = TextAlign.Center)
        Text(detail, style = TrefoilType.preview, color = c.muted, textAlign = TextAlign.Center)
    }
}
