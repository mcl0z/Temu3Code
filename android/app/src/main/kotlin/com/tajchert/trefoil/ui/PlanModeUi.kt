/* Plan mode chip & proposed plan card adapted from T3 Code ProposedPlanCard (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.session.ThreadInteractionMode
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

private val headingLineRegex = Regex("^\\s{0,3}#{1,6}\\s+(.+)$")
private const val COLLAPSE_MIN_CHARS = 600
private const val COLLAPSE_MIN_LINES = 12
private const val COLLAPSED_PREVIEW_MAX_LINES = 8

/**
 * Extracts the first Markdown heading from [planMarkdown], mirroring T3 `proposedPlanTitle`.
 */
internal fun extractProposedPlanTitle(planMarkdown: String): String? =
    planMarkdown.lineSequence()
        .mapNotNull { line -> headingLineRegex.matchEntire(line)?.groupValues?.get(1)?.trim() }
        .firstOrNull { it.isNotEmpty() }

/**
 * Strips the leading title heading (and an immediately following `Summary` heading) when displaying
 * the plan body inside a card that already shows the title, mirroring T3 `stripDisplayedPlanMarkdown`.
 * Falls back to the trimmed original text if stripping leaves nothing to render.
 */
internal fun stripProposedPlanHeader(planMarkdown: String): String {
    val lines = planMarkdown.trimEnd().lines()
    var start = if (lines.isNotEmpty() && headingLineRegex.matches(lines[0])) 1 else 0
    while (start < lines.size && lines[start].isBlank()) start += 1
    val firstHeading = lines.getOrNull(start)?.let { headingLineRegex.matchEntire(it)?.groupValues?.get(1)?.trim() }
    if (firstHeading != null && firstHeading.equals("summary", ignoreCase = true)) {
        start += 1
        while (start < lines.size && lines[start].isBlank()) start += 1
    }
    val stripped = lines.drop(start).joinToString("\n")
    return stripped.ifBlank { planMarkdown.trim() }
}

/** True when [planMarkdown] is long enough to start collapsed in [ProposedPlanActionCard]. */
internal fun shouldCollapseProposedPlan(planMarkdown: String): Boolean =
    planMarkdown.length > COLLAPSE_MIN_CHARS || planMarkdown.lines().size > COLLAPSE_MIN_LINES

/**
 * Truncates [stripProposedPlanHeader] to [maxLines] non-blank lines for collapsed preview,
 * appending an ellipsis marker if more content exists.
 */
internal fun collapsedProposedPlanPreview(
    planMarkdown: String,
    maxLines: Int = COLLAPSED_PREVIEW_MAX_LINES,
): String {
    val lines = stripProposedPlanHeader(planMarkdown).trimEnd().lines().map { it.trimEnd() }
    val preview = mutableListOf<String>()
    var visibleCount = 0
    var hasMore = false
    for (line in lines) {
        val visible = line.isNotBlank()
        if (visible && visibleCount >= maxLines) {
            hasMore = true
            break
        }
        preview += line
        if (visible) visibleCount += 1
    }
    while (preview.isNotEmpty() && preview.last().isBlank()) {
        preview.removeAt(preview.lastIndex)
    }
    if (preview.isEmpty()) return extractProposedPlanTitle(planMarkdown).orEmpty()
    if (hasMore) {
        preview += ""
        preview += "…"
    }
    return preview.joinToString("\n")
}

/**
 * Compact capsule toggle suitable for `ComposerPickers` to switch between
 * [ThreadInteractionMode.Default] and [ThreadInteractionMode.Plan].
 */
@Composable
internal fun InteractionModeChip(
    mode: ThreadInteractionMode,
    enabled: Boolean,
    onToggle: (ThreadInteractionMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val isPlan = mode == ThreadInteractionMode.Plan
    val label = if (isPlan) tr("Plan", "计划") else tr("Default", "默认")
    val description = if (isPlan) {
        tr("Interaction mode: Plan", "交互模式：计划")
    } else {
        tr("Interaction mode: Default", "交互模式：默认")
    }
    val containerColor = if (isPlan) c.accentSoft else c.s2
    val contentColor = if (isPlan) c.accent else c.text
    val border = if (isPlan) BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)) else null

    Surface(
        onClick = {
            onToggle(if (isPlan) ThreadInteractionMode.Default else ThreadInteractionMode.Plan)
        },
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        contentColor = contentColor,
        border = border,
        modifier = modifier
            .testTag("composer-interaction-mode-chip")
            .alpha(if (enabled) 1f else 0.5f)
            .focusRing(RoundedCornerShape(16.dp))
            .handPointer(enabled)
            .semantics {
                this.selected = isPlan
                this.role = Role.Switch
                this.contentDescription = description
            },
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = TfIcons.Settled,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = contentColor,
            )
            Text(
                text = label,
                style = TrefoilType.meta.copy(
                    color = contentColor,
                    fontWeight = if (isPlan) FontWeight.SemiBold else FontWeight.Medium,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Proposed plan card with header badge, collapsible Markdown preview, copy button, and
 * prominent approval actions when [actionable] is true.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProposedPlanActionCard(
    planMarkdown: String,
    actionable: Boolean,
    busy: Boolean,
    onApproveAndImplement: () -> Unit,
    onRevise: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val title = remember(planMarkdown) { extractProposedPlanTitle(planMarkdown) }
    val canCollapse = remember(planMarkdown) { shouldCollapseProposedPlan(planMarkdown) }
    var expanded by rememberSaveable(planMarkdown) { mutableStateOf(false) }
    var copied by remember(planMarkdown) { mutableStateOf(false) }
    val displayedMarkdown = remember(planMarkdown, canCollapse, expanded) {
        if (canCollapse && !expanded) collapsedProposedPlanPreview(planMarkdown)
        else stripProposedPlanHeader(planMarkdown)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = c.s1,
        border = BorderStroke(1.dp, if (actionable) c.accent.copy(alpha = 0.45f) else c.line),
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .testTag("proposed-plan-card"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header: badge + optional extracted heading + copy action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (actionable) c.accentSoft else c.s2,
                    contentColor = if (actionable) c.accent else c.muted,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = TfIcons.Settled,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = if (actionable) c.accent else c.muted,
                        )
                        Text(
                            text = tr("Proposed plan", "执行计划"),
                            style = TrefoilType.section.copy(
                                color = if (actionable) c.accent else c.muted,
                            ),
                            maxLines = 1,
                        )
                    }
                }
                if (title != null) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                TfIconButton(
                    icon = if (copied) TfIcons.Check else Icons.Default.ContentCopy,
                    label = if (copied) tr("Copied plan", "已复制计划") else tr("Copy plan", "复制计划"),
                    onClick = {
                        val export = if (planMarkdown.isBlank()) "" else "${planMarkdown.trimEnd()}\n"
                        clipboard.setText(AnnotatedString(export))
                        copied = true
                    },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("copy-plan-button"),
                    iconSize = 15.dp,
                    tint = if (copied) c.accent else c.muted,
                )
            }

            // Markdown plan body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = if (canCollapse || actionable) 8.dp else 14.dp),
            ) {
                MarkdownContent(
                    text = displayedMarkdown,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (canCollapse) {
                    TextButton(
                        onClick = { expanded = !expanded },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .align(Alignment.CenterHorizontally)
                            .testTag("toggle-plan-expand-button"),
                    ) {
                        Text(
                            text = if (expanded) tr("Collapse plan", "收起计划") else tr("Expand plan", "展开完整计划"),
                            style = TrefoilType.meta.copy(color = c.accent),
                        )
                    }
                }
            }

            // Actionable footer
            if (actionable) {
                HorizontalDivider(color = c.line)
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onRevise != null) {
                        OutlinedButton(
                            onClick = onRevise,
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, c.line),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .handPointer(!busy)
                                .testTag("revise-plan-button"),
                        ) {
                            Text(
                                text = tr("Request changes", "提出修改意见"),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (busy) c.muted else c.text,
                            )
                        }
                    }
                    Button(
                        onClick = onApproveAndImplement,
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.accent,
                            contentColor = c.onAccent,
                            disabledContainerColor = c.accentSoft,
                            disabledContentColor = c.muted,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier
                            .handPointer(!busy)
                            .testTag("approve-plan-button"),
                    ) {
                        if (busy) {
                            WorkingSpinner(size = 14.dp, color = c.muted)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("Starting…", "正在启动…"),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        } else {
                            Icon(
                                imageVector = TfIcons.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tr("Approve & implement", "批准并执行"),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }
    }
}
