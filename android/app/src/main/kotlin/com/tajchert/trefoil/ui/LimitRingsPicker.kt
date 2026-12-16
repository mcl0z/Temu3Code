package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

/** Pure slot update helper: assigns [chosen] to [ringIndex] (swapping if already assigned elsewhere), or clears it when null. */
internal fun assignLimitRingSlot(
    current: List<LimitRingSlot>,
    ringIndex: Int,
    chosen: LimitRingSlot?,
): List<LimitRingSlot> {
    if (ringIndex !in 0 until MaxLimitRings) return current.take(MaxLimitRings)
    val next = current.take(MaxLimitRings).toMutableList()
    if (chosen == null) {
        if (ringIndex in next.indices) next.removeAt(ringIndex)
        return next
    }
    val existingIndex = next.indexOf(chosen)
    if (existingIndex == ringIndex) return next
    if (ringIndex < next.size) {
        if (existingIndex >= 0) {
            val previous = next[ringIndex]
            next[ringIndex] = chosen
            next[existingIndex] = previous
        } else {
            next[ringIndex] = chosen
        }
    } else {
        if (existingIndex >= 0) next.removeAt(existingIndex)
        next.add(chosen)
    }
    return next.take(MaxLimitRings)
}

/** Pure slot reorder helper: moves slot [from] to [to] within [current]. */
internal fun moveLimitRingSlot(
    current: List<LimitRingSlot>,
    from: Int,
    to: Int,
): List<LimitRingSlot> {
    val list = current.take(MaxLimitRings).toMutableList()
    if (from !in list.indices || to !in list.indices || from == to) return list
    list.add(to, list.removeAt(from))
    return list
}

internal fun limitRingPositionTitle(index: Int): String = when (index) {
    0 -> l10n("Ring 1 · Outermost", "第 1 圈 · 最外圈")
    1 -> l10n("Ring 2", "第 2 圈")
    2 -> l10n("Ring 3", "第 3 圈")
    else -> l10n("Ring 4 · Innermost", "第 4 圈 · 最内圈")
}

internal fun limitRingShortLabel(index: Int): String = l10n("Ring ${index + 1}", "第 ${index + 1} 圈")

internal fun limitRingOptionTitle(option: LimitRingOption): String {
    val window = option.windowLabel ?: l10n("Auto (tightest)", "自动（最紧窗口）")
    return "${option.providerName} · $window"
}

/**
 * Interactive picker letting the user choose which provider/window quota each concentric header ring
 * (outermost Ring 1 to innermost Ring 4) displays. Shared by mobile (BottomSheet) and desktop (Dialog).
 */
@Composable
internal fun LimitRingsPickerDialog(
    providers: List<ProviderInstance>,
    limitOrder: List<String>,
    onLimitOrderChange: (List<String>) -> Unit,
    onDismiss: () -> Unit,
    initialRingIndex: Int = 0,
    onOpenUsage: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val fixedClock = LocalFixedClock.current
    val now = remember(fixedClock, providers, limitOrder) { fixedClock ?: System.currentTimeMillis() }
    val options = remember(providers, limitOrder, now) { availableLimitRingOptions(providers, limitOrder, now) }
    val optionBySlot = remember(options) { options.associateBy { it.slot } }
    val slots = remember(providers, limitOrder, now) { effectiveLimitRingSlots(providers, limitOrder, now) }
    val previewArcs = remember(providers, limitOrder, now) { shownLimitArcs(limitArcs(providers, limitOrder, now)) }
    val isCustom = remember(limitOrder) { hasCustomLimitRings(limitOrder) }
    var selectedRing by remember { mutableIntStateOf(initialRingIndex.coerceIn(0, MaxLimitRings - 1)) }

    fun commitSlots(next: List<LimitRingSlot>?) {
        onLimitOrderChange(withCustomLimitRingSlots(limitOrder, next))
    }

    val maxSelectableRings = minOf(MaxLimitRings, options.size.coerceAtLeast(1))
    val displayedSlotCount = minOf(MaxLimitRings, maxOf(slots.size + 1, maxSelectableRings))
    if (selectedRing >= displayedSlotCount) selectedRing = (displayedSlotCount - 1).coerceAtLeast(0)
    val selectedSlot = slots.getOrNull(selectedRing)

    TfAdaptiveSheet(
        onDismiss = onDismiss,
        dialogMaxWidth = 520.dp,
        dialogMaxHeight = 680.dp,
        insetContent = false,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .testTag("limit-rings-picker"),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("Concentric quota rings", "同心圆环额度设置"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = c.text,
                    )
                    Text(
                        tr("Pick which quota appears on each ring (outer to inner)", "自由选择由外向内每一圈要显示的额度"),
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                }
                TfIconButton(TfIcons.Close, tr("Close", "关闭"), onDismiss, Modifier.size(44.dp))
            }

            HorizontalDivider(color = c.line)

            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Live concentric preview header
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = c.s1,
                    border = BorderStroke(1.dp, c.line),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(
                            Modifier
                                .size(64.dp)
                                .background(c.s2, CircleShape)
                                .border(1.dp, c.line, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (previewArcs.isEmpty()) {
                                Icon(TfIcons.Gauge, null, Modifier.size(26.dp), tint = c.muted)
                            } else {
                                LimitRings(
                                    arcs = previewArcs,
                                    sizeDp = 50.dp,
                                    highlightIndex = selectedRing.takeIf { it < previewArcs.size },
                                )
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    tr("${previewArcs.size} active ${if (previewArcs.size == 1) "ring" else "rings"}", "当前显示 ${previewArcs.size} 圈"),
                                    style = TrefoilType.rowTitle,
                                    color = c.text,
                                )
                                Box(
                                    Modifier
                                        .background(if (isCustom) c.accentSoft else c.s2, CircleShape)
                                        .padding(horizontal = 7.dp, vertical = 1.5.dp),
                                ) {
                                    Text(
                                        if (isCustom) tr("Custom", "已自定义") else tr("Auto", "自动默认"),
                                        style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                                        color = if (isCustom) c.accent else c.muted,
                                    )
                                }
                            }
                            Text(
                                tr("Editing ${limitRingPositionTitle(selectedRing)}", "正在配置：${limitRingPositionTitle(selectedRing)}"),
                                style = TrefoilType.meta,
                                color = c.accent,
                            )
                        }
                    }
                }

                // Ring slot list (outermost -> innermost)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (index in 0 until displayedSlotCount) {
                        val slot = slots.getOrNull(index)
                        val assignedOption = slot?.let { optionBySlot[it] }
                        val assignedArc = assignedOption?.arc
                        val isSelected = selectedRing == index
                        LimitRingSlotRow(
                            index = index,
                            slotCount = slots.size,
                            option = assignedOption,
                            arc = assignedArc,
                            selected = isSelected,
                            onSelect = { selectedRing = index },
                            onMoveUp = if (slot != null && index > 0) ({
                                commitSlots(moveLimitRingSlot(slots, index, index - 1))
                                selectedRing = index - 1
                            }) else null,
                            onMoveDown = if (slot != null && index < slots.lastIndex) ({
                                commitSlots(moveLimitRingSlot(slots, index, index + 1))
                                selectedRing = index + 1
                            }) else null,
                            onClear = if (slot != null) ({
                                commitSlots(assignLimitRingSlot(slots, index, null))
                            }) else null,
                        )
                    }
                }

                HorizontalDivider(color = c.line.copy(alpha = 0.7f))

                // Quota candidates for the selected ring
                Text(
                    tr("Choose quota for ${limitRingShortLabel(selectedRing)}", "为${limitRingShortLabel(selectedRing)}选择额度"),
                    style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                    color = c.muted,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )

                if (options.isEmpty()) {
                    Text(
                        tr("No provider limits reported yet.", "暂无服务商上报的额度数据。"),
                        style = TrefoilType.preview,
                        color = c.muted,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        // Option to hide / clear this ring
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("limit-ring-option-none")
                                .clip(RoundedCornerShape(12.dp))
                                .focusRing(RoundedCornerShape(12.dp))
                                .handPointer()
                                .clickable(role = Role.RadioButton) {
                                    commitSlots(assignLimitRingSlot(slots, selectedRing, null))
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selectedSlot == null) c.accentSoft.copy(alpha = 0.6f) else c.s1,
                            border = BorderStroke(1.dp, if (selectedSlot == null) c.accent.copy(alpha = 0.55f) else c.line),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(TfIcons.Close, null, Modifier.size(16.dp), tint = c.muted)
                                Text(
                                    tr("None (hide this ring)", "不显示此圈"),
                                    Modifier.weight(1f),
                                    style = TrefoilType.meta.copy(fontSize = 13.5.sp),
                                    color = if (selectedSlot == null) c.text else c.muted,
                                )
                                if (selectedSlot == null) {
                                    Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent)
                                }
                            }
                        }

                        options.forEach { option ->
                            val boundAt = slots.indexOf(option.slot)
                            val isChosenHere = boundAt == selectedRing
                            val boundElsewhere = boundAt >= 0 && boundAt != selectedRing
                            val paceColor = option.arc.pace.color(c)
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("limit-ring-option-${option.slot.instanceId}-${option.slot.windowId ?: "auto"}")
                                    .clip(RoundedCornerShape(12.dp))
                                    .focusRing(RoundedCornerShape(12.dp))
                                    .handPointer()
                                    .clickable(role = Role.RadioButton) {
                                        val updated = assignLimitRingSlot(slots, selectedRing, option.slot)
                                        commitSlots(updated)
                                    },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isChosenHere) c.accentSoft.copy(alpha = 0.6f) else c.s1,
                                border = BorderStroke(1.dp, if (isChosenHere) c.accent.copy(alpha = 0.55f) else c.line),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    ProviderMark(option.driver, null, Modifier.size(18.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            limitRingOptionTitle(option),
                                            style = TrefoilType.meta.copy(fontSize = 13.5.sp, fontWeight = if (isChosenHere) FontWeight.SemiBold else FontWeight.Medium),
                                            color = c.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (boundElsewhere) {
                                            Text(
                                                tr("Currently on ${limitRingShortLabel(boundAt)} (tap to swap)", "当前位于${limitRingShortLabel(boundAt)}（点击可互换）"),
                                                style = TrefoilType.meta.copy(fontSize = 11.sp),
                                                color = c.muted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    RollingNumberText(
                                        value = option.arc.remainingPercent,
                                        style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                                        color = paceColor,
                                        suffix = "%",
                                    )
                                    if (isChosenHere) {
                                        Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = c.line)

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = { commitSlots(null) },
                    enabled = isCustom,
                    modifier = Modifier.testTag("limit-rings-reset"),
                ) {
                    Text(tr("Reset to auto", "恢复默认"))
                }
                Spacer(Modifier.weight(1f))
                if (onOpenUsage != null) {
                    TextButton(
                        onClick = {
                            onDismiss()
                            onOpenUsage()
                        },
                    ) {
                        Text(tr("All usage", "完整用量"))
                    }
                }
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                ) {
                    Text(tr("Done", "完成"))
                }
            }
        }
    }
}

@Composable
private fun LimitRingSlotRow(
    index: Int,
    slotCount: Int,
    option: LimitRingOption?,
    arc: LimitArc?,
    selected: Boolean,
    onSelect: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onClear: (() -> Unit)?,
) {
    val c = Tf.colors
    val paceColor = arc?.pace?.color(c)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("limit-ring-slot-$index")
            .clip(RoundedCornerShape(14.dp))
            .focusRing(RoundedCornerShape(14.dp))
            .handPointer()
            .clickable(role = Role.Button, onClick = onSelect),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) c.accentSoft.copy(alpha = 0.52f) else c.s1,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) c.accent else c.line),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .background(if (selected) c.accent else c.s2, CircleShape)
                    .border(1.dp, if (selected) c.accent else (paceColor ?: c.line), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${index + 1}",
                    style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                    color = if (selected) c.bg else (paceColor ?: c.muted),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    limitRingPositionTitle(index),
                    style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                    color = if (selected) c.accent else c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (option != null) {
                        ProviderMark(option.driver, null, Modifier.size(14.dp))
                        Text(
                            limitRingOptionTitle(option),
                            Modifier.weight(1f, fill = false),
                            style = TrefoilType.meta.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (arc != null && paceColor != null) {
                            RollingNumberText(
                                value = arc.remainingPercent,
                                style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                                color = paceColor,
                                suffix = "%",
                            )
                        }
                    } else {
                        Text(
                            if (index == slotCount) tr("Tap to add a ring…", "点击添加这一圈的额度…")
                            else tr("Not shown", "不显示"),
                            style = TrefoilType.meta.copy(fontSize = 13.sp),
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onMoveUp != null) {
                    TfIconButton(
                        TfIcons.ChevronUp,
                        tr("Move outer", "移到更外圈"),
                        onMoveUp,
                        Modifier.size(32.dp).testTag("limit-ring-up-$index"),
                        iconSize = 16.dp,
                        tint = c.muted,
                    )
                }
                if (onMoveDown != null) {
                    TfIconButton(
                        TfIcons.ChevronDown,
                        tr("Move inner", "移到更内圈"),
                        onMoveDown,
                        Modifier.size(32.dp).testTag("limit-ring-down-$index"),
                        iconSize = 16.dp,
                        tint = c.muted,
                    )
                }
                if (onClear != null) {
                    TfIconButton(
                        TfIcons.Close,
                        tr("Remove ring", "移除此圈"),
                        onClear,
                        Modifier.size(32.dp).testTag("limit-ring-clear-$index"),
                        iconSize = 14.dp,
                        tint = c.muted,
                    )
                }
            }
        }
    }
}

/** Compact header button in UsageScreen toolbar so users on every layout can open the ring picker in one tap. */
@Composable
internal fun LimitRingsHeaderButton(
    arcs: List<LimitArc>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val shown = remember(arcs) { shownLimitArcs(arcs) }
    Surface(
        onClick = onClick,
        modifier = modifier
            .testTag("usage-rings-config-button")
            .height(34.dp)
            .focusRing(CircleShape)
            .handPointer(),
        shape = CircleShape,
        color = c.s2,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (shown.isEmpty()) Icon(TfIcons.Gauge, null, Modifier.size(16.dp), tint = c.muted)
            else LimitRings(shown, sizeDp = 18.dp)
            Text(
                tr("Rings", "自选各圈"),
                style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                color = c.text,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** Interactive summary card on UsageScreen showing what each concentric ring currently tracks. */
@Composable
internal fun LimitRingsOverviewCard(
    arcs: List<LimitArc>,
    custom: Boolean,
    onConfigure: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val shown = remember(arcs) { shownLimitArcs(arcs) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("usage-rings-overview-card")
            .clip(RoundedCornerShape(16.dp))
            .focusRing(RoundedCornerShape(16.dp))
            .handPointer()
            .clickable(role = Role.Button) { onConfigure(0) },
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .background(c.s2, CircleShape)
                        .border(1.dp, c.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (shown.isEmpty()) Icon(TfIcons.Gauge, null, Modifier.size(20.dp), tint = c.muted)
                    else LimitRings(shown, sizeDp = 34.dp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            tr("Header concentric rings", "主页顶部同心圆环"),
                            style = TrefoilType.rowTitle.copy(fontSize = 14.5.sp),
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (custom) {
                            Box(
                                Modifier
                                    .background(c.accentSoft, CircleShape)
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    tr("Custom", "自定义"),
                                    style = TrefoilType.meta.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                                    color = c.accent,
                                )
                            }
                        }
                    }
                    Text(
                        tr("Tap any ring to choose its quota · or long-press the header rings", "点任意一圈自选额度，也可长按主页顶部圆环快速设置"),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                        color = c.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(TfIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.muted)
            }
            if (shown.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    shown.forEachIndexed { index, arc ->
                        val paceColor = arc.pace.color(c)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(role = Role.Button) { onConfigure(index) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(18.dp)
                                    .background(paceColor.copy(alpha = 0.16f), CircleShape)
                                    .border(1.dp, paceColor.copy(alpha = 0.6f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "${index + 1}",
                                    style = TrefoilType.meta.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                    color = paceColor,
                                )
                            }
                            ProviderMark(arc.driver, null, Modifier.size(13.dp))
                            Text(
                                arc.label,
                                Modifier.weight(1f),
                                style = TrefoilType.meta.copy(fontSize = 12.5.sp),
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            RollingNumberText(
                                value = arc.remainingPercent,
                                style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                color = paceColor,
                                suffix = "%",
                            )
                        }
                    }
                }
            }
        }
    }
}
