package com.tajchert.trefoil.ui.watch

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*

/**
 * Full-screen Watch model picker modeled directly after phone [ModelPickerSheet]:
 * - Search bar when catalog has 5+ models (`searchModels`)
 * - Provider tabs (`★ Favorites` + each provider with official [ProviderMark] icons)
 * - Collapsible model families with expandable version chips (`buildModelCatalog`, `versionLabel`)
 * - Inline thinking-effort selector (with [TfIcons.effort] bars) + Fast mode toggle for selected model
 * - One-tap favorite starring & provider-locked thread enforcement (`pickerModels`)
 */
@Composable
internal fun WatchModelPickerScreen(
    state: ClientState,
    onBack: () -> Unit,
    onSelectModel: (ModelOption) -> Unit,
    onSetModelOption: (String, Any) -> Unit,
    onSetModelFavorite: (ModelKey, Boolean) -> Unit,
    onOpenUsage: (() -> Unit)? = null,
    currentOverride: ModelOption? = null,
    explicitOptionsOverride: ModelOptionValues? = null,
    isDraft: Boolean = false,
    draft: ThreadDraft? = null,
) {
    val c = Tf.colors
    val listState = rememberLazyListState()
    val effectiveIsDraft = isDraft || draft != null
    val current = currentOverride ?: draft?.model ?: state.selectedModel
    val explicit = explicitOptionsOverride ?: draft?.modelOptions ?: state.displayedModelOptions
    val offered = remember(state.models, current, state.selectedProviderLocked, effectiveIsDraft) {
        pickerModels(state.models, current, state.selectedProviderLocked, effectiveIsDraft)
    }

    var picked by remember { mutableStateOf<ModelOption?>(null) }
    LaunchedEffect(current?.instanceId, current?.model) { picked = null }
    val highlighted = remember(picked, current, offered) { catalogModel(picked ?: current, offered) }
    val applied = highlighted != null && highlighted.sameModelAs(current)
    val values = if (applied) explicit else emptyMap()
    val catalog = remember(offered, state.providers, state.modelPreferences, current) {
        buildModelCatalog(offered, state.providers, state.modelPreferences, current)
    }
    var query by rememberSaveable { mutableStateOf("") }
    val searching = query.isNotBlank()
    val searchResults = remember(offered, state.providers, state.modelPreferences, query) {
        searchModels(offered, state.providers, state.modelPreferences, query)
    }
    val multiProvider = catalog.sections.size > 1
    val initialTab = remember(catalog.sections.isEmpty()) {
        val favHit = catalog.favorites.isNotEmpty() && (highlighted == null || catalog.favorites.any { it.sameModelAs(highlighted) })
        when {
            favHit -> FAVOURITES_TAB
            else -> catalog.sections.firstOrNull { it.instanceId == highlighted?.instanceId }?.instanceId
                ?: catalog.sections.firstOrNull()?.instanceId
                ?: FAVOURITES_TAB
        }
    }
    var selectedTab by rememberSaveable { mutableStateOf<String?>(null) }
    val activeTab = selectedTab?.takeIf { it == FAVOURITES_TAB || catalog.sections.any { s -> s.instanceId == it } } ?: initialTab
    val expandedFamilies = remember { mutableStateMapOf<String, Boolean>() }

    fun pick(option: ModelOption) {
        picked = option
        onSelectModel(option)
        if (!hasModelOptions(option, showFast = true)) onBack()
    }

    val activeTitle = highlighted?.let { it.shortName ?: it.label }
    val providersById = remember(state.providers) { state.providers.associateBy { it.instanceId } }
    val driverByInstanceId = remember(state.providers) {
        buildMap(state.providers.size) {
            state.providers.forEach { p ->
                put(p.instanceId, providerDriver(p.instanceId, state.providers))
            }
        }
    }
    val headerByInstanceId = remember(state.providers) {
        buildMap(state.providers.size) {
            state.providers.forEach { p ->
                put(p.instanceId, instanceHeader(p.instanceId, state.providers))
            }
        }
    }
    val animationsOff = rememberAnimationsOff()
    val colorSpec = remember(animationsOff) {
        if (animationsOff) snap<Color>() else tween<Color>(160, easing = EmphasizedDecelerate)
    }
    val quotaProvider = remember(multiProvider, activeTab, catalog.sections, highlighted, providersById) {
        val targetId = when {
            !multiProvider -> catalog.sections.firstOrNull()?.instanceId
            activeTab != FAVOURITES_TAB -> activeTab
            else -> highlighted?.instanceId
        }
        targetId?.let { providersById[it] }
            ?.takeIf { it.usageLimits?.windows?.isNotEmpty() == true }
    }
    WatchPageScaffold(
        title = tr("Model", "模型选择"),
        subtitle = activeTitle ?: tr("${offered.size} models", "共 ${offered.size} 个模型"),
        onBack = onBack,
        listState = listState,
        itemSpacing = 7.dp,
    ) {
        if (offered.isEmpty()) {
            item(key = "wm-empty") {
                WatchCenteredNotice(
                    title = tr("No models available", "暂无可用模型"),
                    body = tr("Connect to a machine with configured providers.", "请先连接已配置模型的设备。"),
                )
            }
            return@WatchPageScaffold
        }

        // 1. Active model options card (Thinking effort with effort bars + Fast mode + Done)
        if (highlighted != null && hasModelOptions(highlighted, showFast = true)) {
            item(key = "wm-active-options") {
                val canEditOptions = if (effectiveIsDraft) state.canLaunchThreads else state.canWrite
                WatchModelOptionsCard(
                    model = highlighted,
                    providers = state.providers,
                    values = values,
                    enabled = applied && canEditOptions && !state.busy,
                    threadSelection = !effectiveIsDraft,
                    onSetOption = onSetModelOption,
                    onDone = onBack,
                )
            }
        }

        // 2. Search field when catalog has 5+ models (mirrors phone ModelPickerSheet)
        if (offered.size >= 5 || query.isNotEmpty()) {
            item(key = "wm-search") {
                WatchCompactSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = tr("Search models…", "搜索模型…"),
                )
            }
        }

        // 3. Provider tabs (★ Favorites + each provider with ProviderMark) or single-provider banner
        if (multiProvider && !searching) {
            item(key = "wm-provider-tabs") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val favSelected = activeTab == FAVOURITES_TAB
                    val favBg by animateColorAsState(if (favSelected) c.accent else c.s2, colorSpec, label = "wmFavBg")
                    val favBorder by animateColorAsState(if (favSelected) c.accent else c.line, colorSpec, label = "wmFavBorder")
                    val favFg by animateColorAsState(if (favSelected) c.onAccent else c.text, colorSpec, label = "wmFavFg")
                    val favIcon by animateColorAsState(if (favSelected) c.onAccent else c.amber, colorSpec, label = "wmFavIcon")
                    Surface(
                        modifier = Modifier
                            .height(28.dp)
                            .tactileSpringPress(pressedScale = 0.93f)
                            .clip(CircleShape)
                            .clickable { selectedTab = FAVOURITES_TAB },
                        shape = CircleShape,
                        color = favBg,
                        border = BorderStroke(1.dp, favBorder),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                TfIcons.StarFilled,
                                null,
                                Modifier.size(12.dp),
                                tint = favIcon,
                            )
                            Text(
                                text = tr("Fav", "收藏") + if (catalog.favorites.isNotEmpty()) " ${catalog.favorites.size}" else "",
                                style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                color = favFg,
                                maxLines = 1,
                            )
                        }
                    }
                    catalog.sections.forEach { section ->
                        val tabSel = activeTab == section.instanceId
                        val providerObj = providersById[section.instanceId]
                        val tabQuota = remember(providerObj) { providerObj?.let(::watchProviderTightestPercent) }
                        val tabBg by animateColorAsState(if (tabSel) c.accent else c.s2, colorSpec, label = "wmTabBg")
                        val tabBorder by animateColorAsState(if (tabSel) c.accent else c.line, colorSpec, label = "wmTabBorder")
                        val tabFg by animateColorAsState(if (tabSel) c.onAccent else c.text, colorSpec, label = "wmTabFg")
                        Surface(
                            modifier = Modifier
                                .height(28.dp)
                                .tactileSpringPress(pressedScale = 0.93f)
                                .clip(CircleShape)
                                .clickable { selectedTab = section.instanceId },
                            shape = CircleShape,
                            color = tabBg,
                            border = BorderStroke(1.dp, tabBorder),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                ProviderMark(section.driver, null, Modifier.size(13.dp))
                                Text(
                                    text = section.title,
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = tabFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (tabQuota != null) {
                                    val qColor = if (tabSel) c.onAccent.copy(alpha = 0.85f) else watchLimitTint(tabQuota, c)
                                    Text(
                                        text = "$tabQuota%",
                                        style = TrefoilType.meta.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = qColor,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else if (!multiProvider && !searching) {
            catalog.sections.firstOrNull()?.let { only ->
                item(key = "wm-single-provider") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ProviderMark(only.driver, null, Modifier.size(14.dp))
                        Text(only.title, style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = c.text)
                        if (!effectiveIsDraft && state.selectedProviderLocked) {
                            Text(tr("· Locked", "· 已锁定"), style = TrefoilType.meta.copy(fontSize = 10.sp), color = c.muted)
                        }
                    }
                }
            }
        }

        // 3b. Active provider remaining quota strip (directly shows model/account limits before picking)
        if (!searching && quotaProvider != null) {
            item(key = "wm-quota:${quotaProvider.instanceId}", contentType = "watch-quota") {
                WatchProviderQuotaStrip(
                    provider = quotaProvider,
                    onOpenUsage = onOpenUsage,
                )
            }
        }

        // 4. Model rows: search results / Favorites tab / Provider family list with collapsible versions
        when {
            searching -> {
                if (searchResults.isEmpty()) {
                    item(key = "wm-search-empty") {
                        WatchCenteredNotice(
                            title = tr("No matches", "无匹配模型"),
                            body = tr("Try another keyword or clear search.", "换个关键词或清除搜索。"),
                            actionLabel = tr("Clear", "清除搜索"),
                            onAction = { query = "" },
                        )
                    }
                } else {
                    items(searchResults, key = { "wms:${it.instanceId}:${it.model}" }) { opt ->
                        WatchFlatModelRow(
                            option = opt,
                            providerLabel = (headerByInstanceId[opt.instanceId] ?: instanceHeader(opt.instanceId, state.providers)).takeIf { multiProvider },
                            driver = driverByInstanceId[opt.instanceId] ?: providerDriver(opt.instanceId, state.providers),
                            selected = opt.sameModelAs(highlighted),
                            starred = state.modelPreferences.isFavorite(opt),
                            canStar = state.canWriteSettings,
                            onPick = { pick(opt) },
                            onToggleStar = { onSetModelFavorite(ModelKey.of(opt), !state.modelPreferences.isFavorite(opt)) },
                        )
                    }
                }
            }
            !multiProvider -> {
                val section = catalog.sections.firstOrNull()
                if (catalog.favorites.isNotEmpty()) {
                    item(key = "wm-h-fav") { WatchSectionTitle(tr("Favorites", "已收藏")) }
                    items(catalog.favorites, key = { "wmf:${it.instanceId}:${it.model}" }) { opt ->
                        WatchFlatModelRow(
                            option = opt,
                            providerLabel = null,
                            driver = driverByInstanceId[opt.instanceId] ?: providerDriver(opt.instanceId, state.providers),
                            selected = opt.sameModelAs(highlighted),
                            starred = true,
                            canStar = state.canWriteSettings,
                            onPick = { pick(opt) },
                            onToggleStar = { onSetModelFavorite(ModelKey.of(opt), false) },
                        )
                    }
                    item(key = "wm-h-all") { WatchSectionTitle(tr("All models", "全部模型")) }
                }
                if (section != null) {
                    watchFamilyItems(section, highlighted, state.modelPreferences, state.canWriteSettings, expandedFamilies, ::pick, onSetModelFavorite)
                }
            }
            activeTab == FAVOURITES_TAB -> {
                if (catalog.favorites.isEmpty()) {
                    item(key = "wm-fav-empty") {
                        WatchCenteredNotice(
                            title = tr("No favorites yet", "暂无收藏模型"),
                            body = tr("Switch to a provider tab above and tap ☆ to pin models here.", "点上方服务商标签，按 ☆ 即可收藏常用模型。"),
                        )
                    }
                } else {
                    items(catalog.favorites, key = { "wmf:${it.instanceId}:${it.model}" }) { opt ->
                        WatchFlatModelRow(
                            option = opt,
                            providerLabel = headerByInstanceId[opt.instanceId] ?: instanceHeader(opt.instanceId, state.providers),
                            driver = driverByInstanceId[opt.instanceId] ?: providerDriver(opt.instanceId, state.providers),
                            selected = opt.sameModelAs(highlighted),
                            starred = true,
                            canStar = state.canWriteSettings,
                            onPick = { pick(opt) },
                            onToggleStar = { onSetModelFavorite(ModelKey.of(opt), false) },
                        )
                    }
                }
            }
            else -> {
                catalog.sections.firstOrNull { it.instanceId == activeTab }?.let { section ->
                    watchFamilyItems(section, highlighted, state.modelPreferences, state.canWriteSettings, expandedFamilies, ::pick, onSetModelFavorite)
                }
            }
        }
    }
}

@Composable
internal fun WatchModelOptionsCard(
    model: ModelOption,
    providers: List<ProviderInstance>,
    values: ModelOptionValues,
    enabled: Boolean,
    threadSelection: Boolean,
    onSetOption: (String, Any) -> Unit,
    onDone: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val colorSpec = remember(animationsOff) {
        if (animationsOff) snap<Color>() else tween<Color>(160, easing = EmphasizedDecelerate)
    }
    val driver = remember(model, providers) { providerDriver(model.instanceId, providers) }
    val reasoning = model.reasoning?.takeIf { it.selectableChoices.isNotEmpty() }
    val fast = model.fastMode

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ProviderMark(driver, null, Modifier.size(15.dp))
                Text(
                    text = model.shortName ?: model.label,
                    style = TrefoilType.rowTitle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (onDone != null) {
                    Surface(
                        modifier = Modifier
                            .tactileSpringPress(pressedScale = 0.92f)
                            .clip(CircleShape)
                            .clickable(onClick = onDone),
                        shape = CircleShape,
                        color = c.accent,
                        contentColor = c.onAccent,
                    ) {
                        Text(
                            text = tr("Done", "完成"),
                            style = TrefoilType.meta.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = c.onAccent,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            if (reasoning != null) {
                val choices = reasoning.selectableChoices
                val resolved = reasoningChoice(model, values, threadSelection)?.id
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    choices.forEachIndexed { idx, choice ->
                        val active = choice.id == resolved
                        val bars = effortBarCount(idx, choices.size)
                        val chipBg by animateColorAsState(if (active) c.accent else c.s2, colorSpec, label = "wmEffortBg")
                        val chipBorder by animateColorAsState(if (active) c.accent else c.line, colorSpec, label = "wmEffortBorder")
                        val chipIcon by animateColorAsState(if (active) c.onAccent else c.muted, colorSpec, label = "wmEffortIcon")
                        val chipText by animateColorAsState(if (active) c.onAccent else c.text, colorSpec, label = "wmEffortText")
                        Surface(
                            modifier = Modifier
                                .height(26.dp)
                                .tactileSpringPress(enabled = enabled, pressedScale = 0.93f)
                                .clip(CircleShape)
                                .clickable(enabled = enabled) { onSetOption(reasoning.id, choice.id) },
                            shape = CircleShape,
                            color = chipBg,
                            border = BorderStroke(1.dp, chipBorder),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    TfIcons.effort(bars),
                                    null,
                                    Modifier.size(12.dp),
                                    tint = chipIcon,
                                )
                                Text(
                                    text = watchCompactEffortLabel(choice.id, choice.label),
                                    style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = chipText,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
            model.pickerDescriptors(showFast = true).forEach { descriptor ->
                if (descriptor != reasoning && descriptor != fast) {
                    ProviderOptionControl(model, descriptor, values, threadSelection, enabled, onSetOption)
                }
            }
            if (fast != null) {
                val fastOn = model.resolvedOptionValue(fast, values) == true
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = enabled) { onSetOption(fast.id, !fastOn) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(TfIcons.Bolt, null, Modifier.size(14.dp), tint = if (fastOn) c.accent else c.muted)
                    Text(
                        text = tr("Fast mode", "极速模式"),
                        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        color = c.text,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = fastOn, enabled = enabled, onCheckedChange = { onSetOption(fast.id, it) })
                }
            }
        }
    }
}

private fun LazyListScope.watchFamilyItems(
    section: ProviderSection,
    highlighted: ModelOption?,
    prefs: ModelPreferences,
    canStar: Boolean,
    expandedFamilies: MutableMap<String, Boolean>,
    onPick: (ModelOption) -> Unit,
    onToggleFavorite: (ModelKey, Boolean) -> Unit,
) {
    val firstLegacy = section.families.indexOfFirst { f -> f.versions.all { it.isLegacy } }.takeIf { it > 0 }
    section.families.forEachIndexed { idx, family ->
        if (idx == firstLegacy) {
            item(key = "wm-older:${section.instanceId}") { WatchSectionTitle(tr("Older", "较早版本")) }
        }
        item(key = "wmfam:${section.instanceId}:${family.key}") {
            val c = Tf.colors
            val animationsOff = rememberAnimationsOff()
            val colorSpec = remember(animationsOff) {
                if (animationsOff) snap<Color>() else tween<Color>(160, easing = EmphasizedDecelerate)
            }
            val multi = family.versions.size > 1
            val selectedMember = family.versions.firstOrNull { it.sameModelAs(highlighted) }
            val shown = selectedMember ?: family.latest
            val stateKey = "${section.instanceId}:${family.key}"
            val expanded = expandedFamilies[stateKey] ?: (selectedMember != null && selectedMember != family.latest)
            val title = if (multi) family.name else (family.latest.shortName ?: family.latest.label)
            val verText = versionLabel(shown) ?: shown.shortName ?: shown.label
            val subtitle = if (multi) shown.pickerSource?.let { "$it · $verText" } ?: verText else shown.pickerSource
            val starred = prefs.isFavorite(shown)
            val isSelected = selectedMember != null
            val rowBg by animateColorAsState(if (isSelected) c.accent.copy(alpha = 0.20f) else c.s2, colorSpec, label = "wmFamBg")
            val rowBorder by animateColorAsState(if (isSelected) c.accent else Color.Transparent, colorSpec, label = "wmFamBorder")
            val chevronDeg = animateFloatAsState(
                targetValue = if (expanded) 180f else 0f,
                animationSpec = if (animationsOff) snap() else TfMotion.SpatialSpring,
                label = "wmFamChevron",
            )
            val versionsEnter = remember(animationsOff) {
                if (animationsOff) EnterTransition.None
                else expandVertically(TfMotion.SpatialIntSizeSpring) + fadeIn(tween(150, easing = EmphasizedDecelerate))
            }
            val versionsExit = remember(animationsOff) {
                if (animationsOff) ExitTransition.None
                else shrinkVertically(TfMotion.SpatialIntSizeSpring) + fadeOut(tween(110, easing = EmphasizedAccelerate))
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Surface(
                    onClick = { onPick(shown) },
                    shape = RoundedCornerShape(18.dp),
                    color = rowBg,
                    border = if (isSelected || rowBorder.alpha > 0.01f) BorderStroke(1.dp, rowBorder) else null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    Row(
                        Modifier.padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ProviderMark(section.driver, null, Modifier.size(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = TrefoilType.rowTitle.copy(fontSize = 12.sp, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium),
                                color = if (isSelected) c.accent else c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (subtitle != null) {
                                Text(
                                    text = subtitle,
                                    style = TrefoilType.meta.copy(fontSize = 10.sp),
                                    color = if (isSelected) c.accent.copy(alpha = 0.85f) else c.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (multi) {
                            Box(
                                Modifier
                                    .size(26.dp)
                                    .tactileSpringPress(pressedScale = 0.90f)
                                    .clip(CircleShape)
                                    .background(c.s1)
                                    .clickable { expandedFamilies[stateKey] = !expanded },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = TfIcons.ChevronDown,
                                    contentDescription = tr("Versions", "版本"),
                                    modifier = Modifier.size(13.dp).graphicsLayer { rotationZ = chevronDeg.value },
                                    tint = c.muted,
                                )
                            }
                        }
                        if (canStar) {
                            Box(
                                Modifier
                                    .size(26.dp)
                                    .tactileSpringPress(pressedScale = 0.90f)
                                    .clip(CircleShape)
                                    .clickable { onToggleFavorite(ModelKey.of(shown), !starred) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (starred) TfIcons.StarFilled else TfIcons.Star,
                                    contentDescription = tr("Star", "收藏"),
                                    modifier = Modifier.size(13.dp),
                                    tint = if (starred) c.amber else c.muted,
                                )
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = multi && expanded,
                    enter = versionsEnter,
                    exit = versionsExit,
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        family.versions.forEachIndexed { vi, version ->
                            val isSel = version.sameModelAs(selectedMember)
                            val vLabel = versionLabel(version) ?: version.shortName ?: version.label
                            val tag = buildString {
                                append(vLabel)
                                if (vi == 0 && selectedMember != null && selectedMember != family.latest) append(tr(" · Latest", " · 最新"))
                                if (version.isLegacy) append(tr(" · Legacy", " · 旧"))
                            }
                            Surface(
                                onClick = { onPick(version) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSel) c.accentSoft else c.s1,
                                border = BorderStroke(1.dp, if (isSel) c.accent else c.line),
                                modifier = Modifier.tactileSpringPress(pressedScale = 0.93f),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (isSel) Icon(TfIcons.Check, null, Modifier.size(11.dp), tint = c.accent)
                                    Text(
                                        text = tag,
                                        style = TrefoilType.mono.copy(fontSize = 10.5.sp),
                                        color = if (isSel) c.accent else if (version.isLegacy) c.muted else c.text,
                                        maxLines = 1,
                                    )
                                    if (prefs.isFavorite(version)) {
                                        Icon(TfIcons.StarFilled, null, Modifier.size(10.dp), tint = c.amber)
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
private fun WatchFlatModelRow(
    option: ModelOption,
    providerLabel: String?,
    driver: String,
    selected: Boolean,
    starred: Boolean,
    canStar: Boolean,
    onPick: () -> Unit,
    onToggleStar: () -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val colorSpec = remember(animationsOff) {
        if (animationsOff) snap<Color>() else tween<Color>(160, easing = EmphasizedDecelerate)
    }
    val rowBg by animateColorAsState(if (selected) c.accent.copy(alpha = 0.20f) else c.s2, colorSpec, label = "wmFlatBg")
    val rowBorder by animateColorAsState(if (selected) c.accent else Color.Transparent, colorSpec, label = "wmFlatBorder")
    val title = option.shortName ?: option.label
    Surface(
        onClick = onPick,
        shape = RoundedCornerShape(18.dp),
        color = rowBg,
        border = if (selected || rowBorder.alpha > 0.01f) BorderStroke(1.dp, rowBorder) else null,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
    ) {
        Row(
            Modifier.padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            ProviderMark(driver, null, Modifier.size(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = TrefoilType.rowTitle.copy(fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                    color = if (selected) c.accent else c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = option.pickerSource ?: providerLabel
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = TrefoilType.meta.copy(fontSize = 10.sp),
                        color = if (selected) c.accent.copy(alpha = 0.85f) else c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (canStar) {
                Box(
                    Modifier
                        .size(26.dp)
                        .tactileSpringPress(pressedScale = 0.90f)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleStar),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (starred) TfIcons.StarFilled else TfIcons.Star,
                        contentDescription = tr("Star", "收藏"),
                        modifier = Modifier.size(13.dp),
                        tint = if (starred) c.amber else c.muted,
                    )
                }
            } else if (selected) {
                Icon(TfIcons.Check, null, Modifier.size(14.dp), tint = c.accent)
            }
        }
    }
}

@Composable
internal fun WatchCompactSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(TfIcons.Search, null, Modifier.size(13.dp), tint = c.muted)
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(placeholder, style = TrefoilType.meta.copy(fontSize = 11.5.sp), color = c.muted, maxLines = 1)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (value.isNotEmpty()) {
                Box(
                    Modifier
                        .size(20.dp)
                        .tactileSpringPress(pressedScale = 0.90f)
                        .clip(CircleShape)
                        .background(c.s2)
                        .clickable { onValueChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TfIcons.Close, tr("Clear", "清除"), Modifier.size(11.dp), tint = c.muted)
                }
            }
        }
    }
}

internal fun watchCompactEffortLabel(id: String, fallback: String): String = when (id.lowercase()) {
    "none", "off" -> l10n("Off", "关")
    "minimal" -> l10n("Min", "极低")
    "low" -> l10n("Low", "低")
    "medium" -> l10n("Med", "中")
    "high" -> l10n("High", "高")
    "xhigh" -> l10n("XHigh", "超高")
    "max" -> l10n("Max", "极高")
    "t3:default", "default" -> l10n("Default", "默认")
    else -> fallback
}
