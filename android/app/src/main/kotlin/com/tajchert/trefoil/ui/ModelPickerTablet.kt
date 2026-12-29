package com.tajchert.trefoil.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import com.tajchert.trefoil.ui.platform.platformScreenHeightDp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ModelOptionValues
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.RuntimeMode
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.zoomedWindowSizeDp

// Desktop / wide popover picker: compact provider rail | search + model list | options.
// Reuses the shared rows, trays, stars and search through [PickerUi].

private val POPOVER_HEIGHT = 460.dp
private val TABLET_SHEET_HEIGHT = 520.dp
private val OPTIONS_PANE_WIDTH = 200.dp
private val OPTIONS_PANE_WIDTH_NARROW = 184.dp
private val NARROW_POPOVER_WIDTH = 530.dp

@Composable
internal fun TabletPickerBody(
    ui: PickerUi,
    closeSheet: () -> Unit,
    loading: Boolean,
    modifier: Modifier,
    popoverMode: Boolean = false,
    onRail: (String) -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val windowHeight = zoomedWindowSizeDp().height
    val targetHeight = if (popoverMode) {
        minOf(windowHeight * 0.72f, POPOVER_HEIGHT)
    } else {
        minOf(windowHeight * 0.86f, TABLET_SHEET_HEIGHT)
    }
    Column(modifier.fillMaxWidth().heightIn(max = targetHeight)) {
        if (!popoverMode) {
            PickerTitleRow(closeSheet)
            HorizontalDivider(color = c.line)
        }
        Crossfade(
            targetState = loading && ui.models.isEmpty(),
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
            animationSpec = tween(if (animationsOff) 0 else 180),
            label = "modelPickerBody",
        ) { skeleton ->
            when {
                skeleton -> TabletSkeleton(popoverMode)
                ui.models.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(TfIcons.Sparkle, tr("No models available", "暂无可用模型"), tr("Reconnect to refresh configuration.", "请重连以刷新配置。"))
                }
                else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                    val optionsWidth = if (maxWidth < NARROW_POPOVER_WIDTH) OPTIONS_PANE_WIDTH_NARROW else OPTIONS_PANE_WIDTH
                    val showRightPane = ui.hasOptions || ui.hasRuntimeOption
                    Row(Modifier.fillMaxSize()) {
                        if (ui.multiProvider) ProviderRail(ui, popoverMode, onRail)
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Spacer(Modifier.height(if (popoverMode) 6.dp else 8.dp))
                            PickerSearchField(ui, alwaysShow = popoverMode, compact = popoverMode)
                            ui.singleSection?.takeIf { !ui.multiProvider && !ui.searching }?.let { SingleProviderBanner(it, ui.threadSelection) }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                AnimatedPickerLazyList(ui, cardSurfaceBg = c.sheet, compact = popoverMode)
                            }
                        }
                        if (showRightPane) {
                            VerticalDivider(color = c.line)
                            OptionsPane(
                                model = ui.highlighted,
                                provider = ui.highlighted?.let { ui.providerFor(it.instanceId) },
                                providers = ui.providers,
                                values = ui.values,
                                applied = ui.applied,
                                optionsEnabled = ui.optionsEnabled,
                                threadSelection = ui.threadSelection,
                                showFast = ui.showFast,
                                onSetModelOption = ui.onSetModelOption,
                                runtimeMode = ui.runtimeMode,
                                onSetRuntimeMode = ui.onSetRuntimeMode,
                                enabled = ui.enabled,
                                compact = popoverMode,
                                width = optionsWidth,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Favourites plus one button per provider with multi-account marks; while searching nothing is selected and a tap leaves search. */
@Composable
private fun ProviderRail(ui: PickerUi, compact: Boolean, onRail: (String) -> Unit) {
    val c = Tf.colors
    val favourites = ui.catalog.favorites
    val railWidth = if (compact) 52.dp else 56.dp
    Row(Modifier.fillMaxHeight()) {
        Column(
            Modifier
                .width(railWidth)
                .fillMaxHeight()
                .background(c.rail)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val onFavourites = !ui.searching && ui.activeTab == FAVOURITES_TAB
            val favouritesDesc = if (favourites.isEmpty()) tr("Favourites", "收藏") else tr("Favourites, ${favourites.size} models", "收藏，${favourites.size} 个模型")
            RailButton(onFavourites, favouritesDesc, compact, { onRail(FAVOURITES_TAB) }) {
                Icon(
                    if (onFavourites) TfIcons.StarFilled else TfIcons.Star,
                    null,
                    Modifier.size(if (compact) 18.dp else 20.dp),
                    tint = if (onFavourites) (if (c.isDark) c.text else c.amber) else c.muted,
                )
            }
            ui.catalog.sections.forEach { section ->
                val selected = !ui.searching && ui.activeTab == section.instanceId
                val provider = ui.providerFor(section.instanceId)
                val badgeBorder = if (selected) (if (c.isDark) c.s2 else c.accentSoft) else c.rail
                RailButton(selected, section.title, compact, { onRail(section.instanceId) }) {
                    ProviderAccountMark(
                        driver = section.driver,
                        provider = provider,
                        catalog = ui.providers,
                        iconSize = if (compact) 20.dp else 22.dp,
                        badgeBorderColor = badgeBorder,
                    )
                }
            }
        }
        VerticalDivider(color = c.line)
    }
}

@Composable
private fun RailButton(selected: Boolean, description: String, compact: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val rowH = if (compact) 42.dp else 48.dp
    val boxSize = if (compact) 36.dp else 40.dp
    val bgState = animateColorAsState(
        targetValue = if (selected) (if (c.isDark) c.s2 else c.accentSoft) else Color.Transparent,
        animationSpec = if (animationsOff) tween(0) else TfMotion.md3eFastEffects(),
        label = "tabletRailBg",
    )
    val indicatorScaleState = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (animationsOff) tween(0) else TfMotion.md3eFastSpatial(),
        label = "tabletRailIndicator",
    )
    Box(Modifier.fillMaxWidth().height(rowH)) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .size(3.dp, if (compact) 20.dp else 24.dp)
                .graphicsLayer {
                    val s = indicatorScaleState.value.coerceAtLeast(0f)
                    scaleY = s
                    alpha = s.coerceIn(0f, 1f)
                }
                .background(c.accent, RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp)),
        )
        Box(
            Modifier
                .align(Alignment.Center)
                .size(rowH)
                .tactileSpringPress(pressedScale = 0.90f)
                .focusRing()
                .handPointer()
                .selectable(selected, role = Role.Tab, onClick = onClick)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(boxSize)
                    .clip(RoundedCornerShape(10.dp))
                    .drawBehind { drawRect(color = bgState.value) },
                contentAlignment = Alignment.Center,
            ) { icon() }
        }
    }
}

/** Reasoning, Fast switch, and optional RuntimeMode selector in the right pane of the wide/popover picker. */
@Composable
private fun OptionsPane(
    model: ModelOption?,
    provider: ProviderInstance?,
    providers: List<ProviderInstance>,
    values: ModelOptionValues,
    applied: Boolean,
    optionsEnabled: Boolean,
    threadSelection: Boolean,
    showFast: Boolean,
    onSetModelOption: (String, Any) -> Unit,
    runtimeMode: RuntimeMode?,
    onSetRuntimeMode: ((RuntimeMode) -> Unit)?,
    enabled: Boolean,
    compact: Boolean,
    width: Dp,
) {
    val c = Tf.colors
    val paneBg = if (c.hasBackdrop) c.s1 else if (c.isDark) c.s1 else c.bg
    val controlledId = LocalPromptOption.current?.id
    val reasoning = model?.reasoning?.takeIf { it.selectableChoices.isNotEmpty() && it.id != controlledId }
    val fast = model?.fastMode?.takeIf { showFast }
    val extra = remember(model, showFast, controlledId) {
        model?.pickerDescriptors(showFast).orEmpty().filterNot { it == reasoning || it == fast }
    }
    val driver = model?.let { providerDriver(it.instanceId, providers) }
    Column(Modifier.width(width).fillMaxHeight().background(paneBg)) {
        if (model != null && driver != null) {
            Row(Modifier.padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                ProviderAccountMark(driver, provider, providers, iconSize = 14.dp, badgeBorderColor = paneBg)
                Text(
                    model.shortName ?: model.label,
                    Modifier.padding(start = 6.dp).weight(1f),
                    style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                    color = if (optionsEnabled) c.text else c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!applied) WorkingSpinner(Modifier.padding(start = 6.dp), size = 12.dp)
            }
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (reasoning != null) {
                val choices = reasoning.selectableChoices
                val choice = reasoningChoice(model, values, threadSelection)
                val reasoningLabel = if (reasoning.label.isBlank() || reasoning.label == "Reasoning") tr("Reasoning", "推理深度") else reasoning.label
                SectionLabel(reasoningLabel, Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 4.dp))
                choices.forEachIndexed { index, option ->
                    val selected = option.id == choice?.id
                    val shape = RoundedCornerShape(10.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = if (compact) 38.dp else 44.dp)
                            .clip(shape)
                            .background(if (selected) (if (optionsEnabled) c.accentSoft else c.s2) else Color.Transparent)
                            .focusRing(shape)
                            .handPointer()
                            .selectable(selected, optionsEnabled, Role.RadioButton) { onSetModelOption(reasoning.id, option.id) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .semantics { contentDescription = "$reasoningLabel ${option.label}" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(TfIcons.effort(effortBarCount(index, choices.size)), null, Modifier.size(15.dp), tint = if (selected && optionsEnabled) c.accent else c.muted)
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(
                                option.label,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = if (compact) 13.sp else 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                                color = if (!optionsEnabled) c.muted else if (selected) c.accent else c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!compact) {
                                option.description?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = TrefoilType.meta, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (selected) Icon(TfIcons.Check, null, Modifier.padding(start = 4.dp).size(15.dp), tint = if (optionsEnabled) c.accent else c.muted)
                    }
                }
            }
            if (model != null) androidx.compose.runtime.key(model.instanceId, model.model) {
                extra.forEachIndexed { index, descriptor ->
                    androidx.compose.runtime.key(descriptor.id) {
                        if (reasoning != null || index > 0) HorizontalDivider(color = c.line)
                        ProviderOptionControl(model, descriptor, values, threadSelection, optionsEnabled, onSetModelOption)
                    }
                }
            }
            if (runtimeMode != null && onSetRuntimeMode != null) {
                if (reasoning != null || extra.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = c.line)
                val allowedModes = remember(model) { allowedRuntimeModes(model) }
                SectionLabel(tr("Runtime", "运行环境"), Modifier.padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 4.dp))
                allowedModes.forEach { option ->
                    val reason = LocalModeRestrictions.current[option]
                    val selectable = enabled && reason == null && (model == null || applied)
                    val selected = option == runtimeMode
                    val shape = RoundedCornerShape(10.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = if (compact) 36.dp else 40.dp)
                            .clip(shape)
                            .background(if (selected) (if (enabled) c.accentSoft else c.s2) else Color.Transparent)
                            .focusRing(shape)
                            .handPointer(selectable)
                            .selectable(selected, selectable, Role.RadioButton) { onSetRuntimeMode(option) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(option.icon, null, Modifier.size(14.dp), tint = if (selected && enabled) c.accent else c.muted)
                        Text(
                            if (reason == null) pickerRuntimeModeLabel(option) else pickerRuntimeModeLabel(option) + " · " +
                                com.tajchert.trefoil.ui.settings.runtimeLimitLabel(reason),
                            Modifier.weight(1f).padding(start = 8.dp),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = if (compact) 12.5.sp else 13.5.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                            color = if (!selectable) c.muted else if (selected) c.accent else c.text,
                            maxLines = if (reason == null) 1 else 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (selected) Icon(TfIcons.Check, null, Modifier.padding(start = 4.dp).size(14.dp), tint = if (enabled) c.accent else c.muted)
                    }
                }
            }
        }
        if (fast != null) {
            val on = fastModeOn(model, values)
            val label = if (fast.label.isBlank() || fast.label == "Fast mode") tr("Fast mode", "快速模式") else fast.label
            HorizontalDivider(color = c.line)
            Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp)) {
                SectionLabel(label, Modifier.padding(start = 2.dp, bottom = 6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = label }) {
                    val colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = c.accentSoft, activeContentColor = c.accent, activeBorderColor = c.accent,
                        inactiveContainerColor = Color.Transparent, inactiveContentColor = c.text, inactiveBorderColor = c.line,
                        disabledActiveContainerColor = c.s2, disabledActiveContentColor = c.muted, disabledActiveBorderColor = c.line,
                        disabledInactiveContainerColor = Color.Transparent, disabledInactiveContentColor = c.muted, disabledInactiveBorderColor = c.line.copy(alpha = .5f),
                    )
                    SegmentedButton(
                        !on, { if (on) onSetModelOption(fast.id, false) }, SegmentedButtonDefaults.itemShape(0, 2), Modifier.heightIn(min = 40.dp), optionsEnabled, colors,
                        border = SegmentedButtonDefaults.borderStroke(segmentBorder(!on, optionsEnabled)), icon = {}, label = { Text(tr("Standard", "标准"), style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                    SegmentedButton(
                        on, { if (!on) onSetModelOption(fast.id, true) }, SegmentedButtonDefaults.itemShape(1, 2), Modifier.heightIn(min = 40.dp), optionsEnabled, colors,
                        border = SegmentedButtonDefaults.borderStroke(segmentBorder(on, optionsEnabled)),
                        icon = { Icon(TfIcons.Bolt, null, Modifier.size(SegmentedButtonDefaults.IconSize)) }, label = { Text(tr("Fast", "快速"), style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
    }
}

/** Accent outline only for the active segment while options are enabled; disabled or pending segments stay on the quiet line colours. */
@Composable
private fun segmentBorder(active: Boolean, enabled: Boolean): Color {
    val c = Tf.colors
    return when {
        enabled && active -> c.accent
        enabled || active -> c.line
        else -> c.line.copy(alpha = .5f)
    }
}

/** Loading state for the wide/popover layout: placeholder rail, disabled search and four pulsing rows. */
@Composable
private fun TabletSkeleton(compact: Boolean = false) {
    val c = Tf.colors
    val alpha = rememberSkeletonAlpha()
    val loadingDesc = tr("Loading models", "正在加载模型")
    Row(Modifier.fillMaxSize().testTag("model-picker-loading").semantics(mergeDescendants = true) { contentDescription = loadingDesc }) {
        Column(Modifier.width(if (compact) 52.dp else 56.dp).fillMaxHeight().background(c.rail).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val dot = if (c.isDark) c.s3 else c.muted.copy(alpha = .22f)
            repeat(3) { Box(Modifier.fillMaxWidth().height(42.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(20.dp).graphicsLayer { this.alpha = alpha() }.background(dot, CircleShape)) } }
        }
        VerticalDivider(color = c.line)
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().height(36.dp).graphicsLayer { this.alpha = alpha() }.background(c.s2, RoundedCornerShape(10.dp)))
            repeat(4) { Box(Modifier.fillMaxWidth().height(44.dp).graphicsLayer { this.alpha = alpha() }.background(c.s3, RoundedCornerShape(10.dp))) }
        }
    }
}
