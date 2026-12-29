/* Live turn rows adapted from T3 Code web TimelineWorkGroupRows.tsx (WorkingTimelineRow, ThinkingTimelineRow),
 * V2LifecycleRow.tsx (SubagentTimelineLink, SubagentAvatar) and mobile floating-working-control.tsx (background status) (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ConversationRun
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.ToolActivity
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.watch.LocalWatchConversationChrome

internal val LocalSharedWorkingPulse = compositionLocalOf<State<Float>?> { null }

@Composable
internal fun rememberSharedWorkingPulse(active: Boolean): State<Float>? {
    if (!active) return null
    LocalSharedWorkingPulse.current?.let { return it }
    return rememberWorkingPulseAlphaState(active = true)
}

@Composable
private fun rememberWorkingPulseAlphaState(active: Boolean): State<Float>? {
    val animationsOff = rememberAnimationsOff()
    val inWatch = LocalWatchConversationChrome.current != null
    if (!active || animationsOff || inWatch) return null
    return rememberInfiniteTransition(label = "subagent-dot-pulse").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "subagent-dot-alpha",
    )
}

/** T3 `providerStarting` 展示信息：启动阶段文案 + 对应供应商驱动标识（用于展示品牌图标）。 */
internal data class ProviderStartingUi(
    val label: String,
    val driver: String?,
)

/** T3 `PROVIDER_DISPLAY_NAMES` 映射：将 driver 标识转换为原版一致的品牌名。 */
internal fun providerStartingDisplayName(driver: String?, fallbackDisplayName: String? = null): String? {
    val normalized = driver?.trim()?.takeIf { it.isNotEmpty() }
    return when (normalized?.lowercase()) {
        "antigravity" -> "Antigravity"
        "codex" -> "Codex"
        "claude", "claudeagent" -> "Claude"
        "cursor" -> "Cursor"
        "grok" -> "Grok"
        "fx" -> "fx"
        "kiro" -> "Kiro"
        "muse" -> "Muse Code"
        "acpregistry", "acp-registry" -> "ACP Registry"
        "pi" -> "Pi"
        "opencode" -> "OpenCode"
        null -> fallbackDisplayName?.trim()?.takeIf { it.isNotEmpty() }
        else -> fallbackDisplayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: normalized.replaceFirstChar { it.uppercaseChar() }
    }
}

/** T3 `providerStartingPhase`: 1:1 复刻原版 7 种启动阶段文案。 */
internal fun providerStartingLabel(phase: String?, driverName: String?): String {
    if (driverName.isNullOrBlank()) return l10n("Starting…", "正在启动…")
    return when (phase) {
        "plugins" -> l10n("Loading $driverName plugins", "正在加载 $driverName 插件")
        "mcp" -> l10n("Starting $driverName MCP servers", "正在启动 $driverName MCP 服务器")
        "hooks" -> l10n("Loading $driverName hooks", "正在加载 $driverName 钩子")
        "skills" -> l10n("Loading $driverName rules and skills", "正在加载 $driverName 规则与技能")
        "resume" -> l10n("Resuming $driverName session", "正在恢复 $driverName 会话")
        "connecting" -> l10n("Connecting to $driverName", "正在连接 $driverName")
        else -> l10n("Starting $driverName", "正在启动 $driverName")
    }
}

/**
 * 解析当前轮次是否处于原版 `providerStarting` 阶段：
 * 1) 服务端 `activeRun.providerStarting == true`（尚未开启 providerTurn，或处于插件/MCP/钩子等启动阶段且未产出输出）；
 * 2) 客户端在冷会话中刚点发送（[sendBusy] == true && ![hasWarmSession]）但服务端尚未下发活跃 run，此时立即展示即将启动的供应商；
 *    若当前会话已热启动过（[hasWarmSession] == true），则跳过 120ms 的假“正在启动”闪切，直接稳定进入“思考中”。
 */
internal fun resolveProviderStartingUi(
    activeRun: ConversationRun?,
    sendBusy: Boolean,
    fallbackInstanceId: String?,
    providers: List<ProviderInstance>,
    hasWarmSession: Boolean = false,
): ProviderStartingUi? {
    fun buildUi(instanceId: String?, explicitDriver: String?, phase: String?): ProviderStartingUi {
        val matched = instanceId?.let { id -> providers.firstOrNull { it.instanceId == id } }
        val driver = explicitDriver?.takeIf { it.isNotBlank() } ?: matched?.driver
        val name = providerStartingDisplayName(driver, matched?.displayName)
        return ProviderStartingUi(
            label = providerStartingLabel(phase, name),
            driver = driver,
        )
    }
    if (activeRun != null && activeRun.providerStarting) {
        return buildUi(
            instanceId = activeRun.providerInstanceId ?: activeRun.modelInstanceId ?: fallbackInstanceId,
            explicitDriver = activeRun.providerStartingDriver,
            phase = activeRun.providerStartupPhase,
        )
    }
    if (sendBusy && activeRun == null && !hasWarmSession) {
        return buildUi(
            instanceId = fallbackInstanceId,
            explicitDriver = null,
            phase = null,
        )
    }
    return null
}

/**
 * "Working for 1m 11s" at the top of the active turn: the same quiet row and divider as the "Worked for" fold it becomes
 * once the turn settles, ticking each second. While the provider has not started timing yet, shows [startingLabel] instead
 * of a generic "Working…".
 */
@Composable
internal fun WorkingTurnHeader(
    startedAt: Long?,
    startingLabel: String? = null,
    lowPower: Boolean = false,
    entranceKey: String? = null,
) {
    val c = Tf.colors
    val animateEntrance = !lowPower && LocalWatchConversationChrome.current == null && !rememberAnimationsOff()
    // Never key on `startedAt`: when `startedAt` transitions from `null` to an epoch timestamp ~180ms after send,
    // the already-mounted header must stay rock-steady in place rather than replaying a second entrance bounce.
    Column(
        Modifier
            .fillMaxWidth()
            .riseFromBottomEntrance(
                enabled = animateEntrance,
                offsetDp = 4.dp,
                durationMs = 200,
                startScale = 1f,
                entranceKey = entranceKey,
            )
            .testTag("working-header"),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            WorkingTurnHeaderLabel(startedAt = startedAt, startingLabel = startingLabel, lowPower = lowPower)
        }
        HorizontalDivider(color = c.line)
    }
}

/** Isolated 1Hz timer leaf so ticking never recomposes [WorkingTurnHeader]'s layout container or divider. */
@Composable
private fun WorkingTurnHeaderLabel(startedAt: Long?, startingLabel: String?, lowPower: Boolean = false) {
    val c = Tf.colors
    val disableEffects = lowPower || LocalWatchConversationChrome.current != null
    val now = rememberThreadWorkClock(startedAt != null, startedAt)
    val enLabel = when {
        startedAt != null -> "Working for ${workingTimerLabel(now - startedAt)}"
        !startingLabel.isNullOrBlank() -> startingLabel
        else -> "Working…"
    }
    val label = when {
        startedAt != null -> tr(enLabel, "处理中 ${workingTimerLabel(now - startedAt)}")
        !startingLabel.isNullOrBlank() -> startingLabel
        else -> tr(enLabel, "处理中…")
    }
    ShimmerWipeText(
        text = label,
        style = WorkRowText.copy(fontFeatureSettings = "tnum"),
        baseColor = c.muted,
        highlightColor = c.text.copy(alpha = 0.85f),
        enabled = !disableEffects,
        transitionKey = workingHeaderTransitionKey(enLabel),
        rollingNumbers = !disableEffects,
    )
}

/**
 * Trailing live indicator: icon (or starting provider logo) + liquid-shimmer status text that wipes left-to-right with
 * the shimmer beam whenever the active phase changes.
 */
@Composable
internal fun ThinkingRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector = TfIcons.Reasoning,
    accent: Boolean = false,
    providerDriver: String? = null,
    lowPower: Boolean = false,
    entranceKey: String? = null,
) {
    val c = Tf.colors
    val disableEffects = lowPower || LocalWatchConversationChrome.current != null
    val animateEntrance = !disableEffects && !rememberAnimationsOff()
    val baseColor = if (accent) c.text.copy(alpha = 0.78f) else c.muted
    val highlightColor = if (c.isDark) androidx.compose.ui.graphics.Color.White else c.text
    val tint = if (accent) c.accent else c.muted.copy(alpha = 0.78f)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .riseFromBottomEntrance(
                enabled = animateEntrance,
                offsetDp = 4.dp,
                durationMs = 200,
                startScale = 1f,
                entranceKey = entranceKey,
            )
            .testTag("thinking-row")
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LiveStatusShimmerRow(
            snapshot = LiveStatusSnapshot(label = label, icon = icon, providerDriver = providerDriver),
            modifier = Modifier.weight(1f, fill = false),
            style = WorkRowText.copy(fontWeight = if (accent) FontWeight.Medium else FontWeight.Normal),
            baseColor = baseColor,
            highlightColor = highlightColor,
            iconTint = tint,
            enabled = !disableEffects,
            rollingNumbers = !disableEffects,
            leading = { snap ->
                val driver = snap.providerDriver
                if (driver != null) {
                    ProviderMark(driver, null, Modifier.size(16.dp))
                } else if (snap.icon != null) {
                    Icon(snap.icon, null, Modifier.size(16.dp), tint = tint)
                }
            },
        )
    }
}

/**
 * Compact pill mounted on the top-left border of the composer showing the live turn's elapsed work time.
 */
@Composable
internal fun ComposerWorkTimerPill(
    startedAt: Long,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val dotAlphaState: State<Float>? = rememberSharedWorkingPulse(active = true)
    val pillBg = if (c.hasBackdrop) c.sheet else c.s2
    Box(
        modifier = modifier.padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .testTag("composer-work-timer-pill")
                .semantics(mergeDescendants = true) {},
            shape = CircleShape,
            color = pillBg,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
            shadowElevation = 1.dp,
        ) {
            Row(
                Modifier.heightIn(min = 22.dp).padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .size(5.5.dp)
                        .graphicsLayer { alpha = dotAlphaState?.value ?: 0.9f }
                        .clip(CircleShape)
                        .background(c.accent),
                )
                ComposerWorkTimerLeaf(startedAt = startedAt)
            }
        }
    }
}

@Composable
private fun ComposerWorkTimerLeaf(startedAt: Long) {
    val c = Tf.colors
    val now = rememberThreadWorkClock(true, startedAt)
    val elapsed = workingTimerLabel(now - startedAt)
    val accessibility = tr("Working for $elapsed", "已工作 $elapsed")
    RollingNumericText(
        text = elapsed,
        style = TrefoilType.meta.copy(
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum",
        ),
        color = c.text.copy(alpha = 0.86f),
        contentDescription = accessibility,
    )
}

@Composable
private fun SubagentGroupElapsedLeaf(
    earliestStartMs: Long?,
    settledEndMs: Long?,
    live: Boolean,
) {
    if (earliestStartMs == null) return
    val c = Tf.colors
    val latest = if (live) rememberThreadWorkClock(true, earliestStartMs) else settledEndMs ?: return
    val text = (latest - earliestStartMs).coerceAtLeast(0L).takeIf { it > 0L }?.let(::formatSubagentDuration) ?: return
    RollingNumericText(
        text = text,
        style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum"),
        color = c.muted,
    )
}

@Composable
private fun SubagentElapsedLeaf(
    agent: Subagent,
    live: Boolean,
    style: androidx.compose.ui.text.TextStyle,
) {
    val c = Tf.colors
    val startMs = remember(agent.startedAt) { validThreadInstant(agent.startedAt) } ?: return
    val endMs = remember(agent.completedAt, agent.updatedAt) { validThreadInstant(agent.completedAt ?: agent.updatedAt) }
    val ticking = live && agent.isActive
    val end = if (ticking) rememberThreadWorkClock(true, startMs) else endMs ?: return
    val text = (end - startMs).coerceAtLeast(0L).takeIf { it > 0L }?.let(::formatSubagentDuration) ?: return
    RollingNumericText(text = text, style = style, color = c.muted)
}

/**
 * Compact clickable pill perched next to [ComposerWorkTimerPill] on the top-left composer border,
 * showing the live/settled subagent count and opening the Agents sheet on tap.
 */
@Composable
internal fun ComposerAgentsPill(
    pill: SubagentPill,
    running: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val needsAttention = pill.attentionCount > 0
    val dotAlphaState: State<Float>? = rememberSharedWorkingPulse(active = running || needsAttention)
    val displayLabel = localizedSubagentPillLabel(pill.label)
    val pillBg = when {
        needsAttention && c.hasBackdrop -> c.amberSoft.compositeOver(c.sheet)
        needsAttention -> c.amberSoft
        c.hasBackdrop -> c.sheet
        else -> c.s2
    }
    Box(
        modifier = modifier
            .testTag("composer-agents-pill")
            .focusRing(CircleShape)
            .handPointer()
            .clickable(
                role = Role.Button,
                onClickLabel = pill.accessibilityLabel,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = pill.accessibilityLabel
            }
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = pillBg,
            contentColor = if (needsAttention) c.amber else c.text,
            border = BorderStroke(1.dp, if (needsAttention) c.amber.copy(alpha = 0.55f) else c.line),
            shadowElevation = 1.dp,
        ) {
            Row(
                Modifier.heightIn(min = 22.dp).padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (needsAttention) {
                    if (pill.hasSecretRequest) {
                        Icon(
                            imageVector = TfIcons.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(10.dp),
                            tint = c.amber,
                        )
                    } else {
                        Box(
                            Modifier
                                .size(5.dp)
                                .graphicsLayer { alpha = dotAlphaState?.value ?: 0.9f }
                                .clip(CircleShape)
                                .background(c.amber),
                        )
                    }
                } else if (running) {
                    Box(
                        Modifier
                            .size(5.dp)
                            .graphicsLayer { alpha = dotAlphaState?.value ?: 0.9f }
                            .clip(CircleShape)
                            .background(c.blue),
                    )
                }
                Icon(
                    TfIcons.Agents,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = if (running) c.blue else c.muted,
                )
                RollingNumericText(
                    text = displayLabel,
                    style = TrefoilType.meta.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = c.text.copy(alpha = 0.86f),
                )
            }
        }
    }
}

/**
 * Work that outlives the parent's turn: when representing subagents, mirrors T3 Code's compact
 * collapsed horizontal avatar-stack row (`(A)(A)(A)(+3)  6 个子代理 / 6 个运行中  1m 38s ⌄`) that
 * expands into the detailed agent list on tap; non-subagent background commands keep a compact card.
 */
@Composable
internal fun BackgroundWorkRow(
    work: BackgroundWorkUi,
    onOpenThread: ((String) -> Unit)?,
    onOpenAgents: (() -> Unit)?,
    live: Boolean = true,
    subagents: List<Subagent> = emptyList(),
    models: List<ModelOption> = emptyList(),
) {
    val c = Tf.colors
    val spinning = work.waiting && live
    val openAgents = onOpenAgents?.takeIf { work.hasSubagents }
    val subagentsById = remember(subagents) { subagents.associateBy { it.id } }
    val subagentsByChildThread = remember(subagents) {
        subagents.mapNotNull { agent -> agent.childThreadId?.let { it to agent } }.toMap()
    }
    val subagentItems = remember(work.items) { work.items.filter { it.kind == "subagent" } }
    val allSubagents = subagentItems.isNotEmpty() && subagentItems.size == work.items.size
    if (allSubagents && subagentItems.size >= 2) {
        val matchedAgents = remember(subagentItems, subagentsById, subagentsByChildThread) {
            subagentItems.map { item ->
                subagentsById[item.taskId]
                    ?: item.childThreadId?.let(subagentsByChildThread::get)
                    ?: Subagent(
                        id = item.taskId,
                        threadId = "",
                        driver = "",
                        status = "running",
                        title = item.label,
                        childThreadId = item.childThreadId,
                    )
            }
        }
        val groupKey = remember(work.items) { "bg:" + work.items.joinToString(",") { it.taskId } }
        var expanded by rememberSaveable(groupKey) { mutableStateOf(false) }
        val anyActive = live && matchedAgents.any { it.isActive }
        val attentionCount = remember(matchedAgents) { matchedAgents.count { subagentPendingRequest(it) != null } }
        val secretCount = remember(matchedAgents) { matchedAgents.count { subagentPendingRequest(it)?.isSecret == true } }
        val countLabel = tr("${matchedAgents.size} subagents", "${matchedAgents.size} 个子代理")
        val statusSummary = remember(matchedAgents, isChineseLocale()) {
            val activeCount = matchedAgents.count { it.isActive }
            val idleCount = matchedAgents.count { it.status == "idle" }
            val completedCount = matchedAgents.count { subagentTone(it.status) == SubagentTone.Completed }
            val failedCount = matchedAgents.count { subagentTone(it.status) == SubagentTone.Failed }
            buildList {
                if (attentionCount > 0) {
                    add(
                        if (secretCount > 0 && secretCount == attentionCount) l10n("$attentionCount needs secret", "$attentionCount 个请求隐私密钥")
                        else l10n("$attentionCount needs you", "$attentionCount 个待处理"),
                    )
                }
                if (activeCount > 0) add(l10n("$activeCount running", "$activeCount 个运行中"))
                if (idleCount > 0) add(l10n("$idleCount idle", "$idleCount 个空闲"))
                if (completedCount > 0) add(l10n("$completedCount completed", "$completedCount 个已完成"))
                if (failedCount > 0) add(l10n("$failedCount failed", "$failedCount 个失败"))
            }.joinToString(" · ").ifEmpty { work.title }
        }
        val earliestStartMs = remember(matchedAgents) { matchedAgents.mapNotNull { validThreadInstant(it.startedAt) }.minOrNull() }
        val settledEndMs = remember(matchedAgents) { matchedAgents.mapNotNull { validThreadInstant(it.completedAt ?: it.updatedAt) }.maxOrNull() }
        val animationsOff = rememberAnimationsOff()
        val chevronRotation = animateFloatAsState(
            targetValue = if (expanded) 90f else 0f,
            animationSpec = tween(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate),
            label = "bg-subagents-chevron",
        )
        Column(
            Modifier.fillMaxWidth().testTag("background-work-row"),
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .focusRing(RoundedCornerShape(12.dp))
                    .handPointer()
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (expanded) tr("Collapse $countLabel", "收起$countLabel") else tr("Expand $countLabel", "展开$countLabel"),
                    ) { expanded = !expanded }
                    .semantics(mergeDescendants = true) { contentDescription = work.accessibilityLabel }
                    .padding(vertical = 6.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SubagentAvatarStack(agents = matchedAgents, ringColor = c.bg)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    RollingNumericText(
                        text = countLabel,
                        style = TrefoilType.meta.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                        color = c.text,
                        overflow = TextOverflow.Ellipsis,
                        allowTrailingEllipsis = true,
                    )
                    RollingNumericText(
                        text = statusSummary,
                        style = TrefoilType.meta.copy(
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = if (attentionCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = when {
                            attentionCount > 0 -> c.amber
                            anyActive -> c.blue
                            else -> c.muted
                        },
                        overflow = TextOverflow.Ellipsis,
                        allowTrailingEllipsis = true,
                    )
                }
                SubagentGroupElapsedLeaf(earliestStartMs = earliestStartMs, settledEndMs = settledEndMs, live = anyActive)
                Icon(
                    TfIcons.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = chevronRotation.value },
                    tint = c.muted,
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (animationsOff) EnterTransition.None else expandVertically(tween(200, easing = ComposerEmphasizedDecelerate)) + fadeIn(tween(150)),
                exit = if (animationsOff) ExitTransition.None else shrinkVertically(tween(170, easing = ComposerEmphasizedAccelerate)) + fadeOut(tween(110)),
            ) {
                val sharedPulse = rememberWorkingPulseAlphaState(anyActive)
                NestedTreeBranch(
                    railX = 12.dp,
                    topPadding = 4.dp,
                    bottomPadding = 4.dp,
                    endOffsetFromBottom = 18.dp,
                ) {
                    Surface(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = c.s1,
                        contentColor = c.text,
                        border = BorderStroke(1.dp, c.line),
                    ) {
                        CompositionLocalProvider(LocalSharedWorkingPulse provides sharedPulse) {
                            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            subagentItems.forEachIndexed { index, item ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 50.dp, end = 12.dp),
                                        thickness = 0.5.dp,
                                        color = c.line.copy(alpha = 0.55f),
                                    )
                                }
                                val matched = matchedAgents[index]
                                val threadId = item.childThreadId ?: matched.childThreadId
                                val open = if (threadId != null && onOpenThread != null) ({ onOpenThread(threadId) }) else openAgents
                                val row = remember(matched, models, isChineseLocale()) { subagentTimelineRow(matched, now = 0L, models = models) }
                                val failedColor = c.red.copy(alpha = .85f)
                                val trailing = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum")
                                Row(
                                    Modifier.fillMaxWidth()
                                        .heightIn(min = 46.dp)
                                        .testTag("background-work-item-${item.taskId}")
                                        .then(
                                            if (open != null) {
                                                Modifier.focusRing().handPointer().clickable(
                                                    role = Role.Button,
                                                    onClickLabel = tr("Open ${row.title}", "打开 ${row.title}"),
                                                    onClick = open,
                                                )
                                            } else Modifier,
                                        )
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    SubagentAvatar(row.driver, row.tone, ringColor = c.s1)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            text = row.title,
                                            style = TrefoilType.meta.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                                            color = c.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val strong = c.text.copy(alpha = 0.8f)
                                        val runsOnLabel = row.runsOn?.let { tr("on $it", "运行于 $it") }
                                        val subline = remember(row.modelLine, row.activity, runsOnLabel, strong) {
                                            buildAnnotatedString {
                                                row.modelLine?.let { withStyle(SpanStyle(color = strong)) { append(it) } }
                                                row.activity?.let {
                                                    if (length > 0) append(" \u00B7 ")
                                                    append(it)
                                                }
                                                runsOnLabel?.let {
                                                    if (length > 0) append(" \u00B7 ")
                                                    append(it)
                                                }
                                            }
                                        }
                                        Text(
                                            text = subline,
                                            style = TrefoilType.meta.copy(fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Normal),
                                            color = if (row.failed && row.modelLine == null) failedColor else c.muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (row.showStatus && row.modelLine != null) {
                                        Text(row.statusLabel, style = trailing, color = if (row.failed) failedColor else c.muted, maxLines = 1)
                                    }
                                    SubagentElapsedLeaf(agent = matched, live = live, style = trailing)
                                    if (open != null) {
                                        Icon(TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = c.muted.copy(alpha = .7f))
                                    }
                                }
                            }
                            if (openAgents != null) {
                                HorizontalDivider(thickness = 0.5.dp, color = c.line.copy(alpha = 0.55f))
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(onClick = openAgents, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                                        Text(tr("Manage agents", "管理代理"), style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium))
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
        return
    }
    val animationsOff = rememberAnimationsOff()
    val inWatch = LocalWatchConversationChrome.current != null
    val cardGroupKey = remember(work.items) { "bg-card:" + work.items.joinToString(",") { it.taskId } }
    var cardExpanded by rememberSaveable(cardGroupKey) { mutableStateOf(true) }
    val collapsible = work.items.size >= 2
    val effectiveExpanded = !collapsible || cardExpanded
    val headerTitle = remember(work, isChineseLocale()) {
        val single = work.items.singleOrNull()
        if (single != null && single.kind != "subagent") {
            when (single.kind) {
                "command" -> if (work.waiting) l10n("Waiting on command", "正在等待命令") else l10n("Running command", "后台运行命令")
                "monitor" -> if (work.waiting) l10n("Waiting on monitor", "正在等待监视器") else l10n("Running monitor", "后台监视中")
                else -> if (work.waiting) l10n("Waiting on background task", "正在等待后台任务") else l10n("Running background task", "后台任务运行中")
            }
        } else {
            work.title
        }
    }
    val cardColor = c.s1.copy(alpha = if (c.hasBackdrop) 0.84f else 1f)
    val cardBorder = if (spinning) {
        c.accent.copy(alpha = if (c.isDark) 0.28f else 0.22f)
    } else {
        c.line.copy(alpha = 0.72f)
    }
    val headerTint = if (spinning) {
        c.accent.copy(alpha = if (c.isDark) 0.065f else 0.045f)
    } else {
        Color.Transparent
    }
    val cardChevronRotation = animateFloatAsState(
        targetValue = if (effectiveExpanded) 90f else 0f,
        animationSpec = if (animationsOff) tween(0) else TfMotion.SpatialSpring,
        label = "bg-card-chevron",
    )
    val bgThreadScope = LocalActiveThreadId.current.orEmpty()
    Surface(
        Modifier
            .fillMaxWidth()
            .riseFromBottomEntrance(
                enabled = !animationsOff && !inWatch,
                offsetDp = 14.dp,
                durationMs = 180,
                entranceKey = "$bgThreadScope:$cardGroupKey",
            )
            .testTag("background-work-row"),
        shape = RoundedCornerShape(14.dp),
        color = cardColor,
        contentColor = c.text,
        border = BorderStroke(0.5.dp, cardBorder),
    ) {
        Column(Modifier.fillMaxWidth()) {
            val headerRowMod = Modifier
                .fillMaxWidth()
                .background(headerTint)
                .then(
                    if (collapsible) {
                        Modifier
                            .focusRing(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                            .handPointer()
                            .clickable(
                                role = Role.Button,
                                onClickLabel = if (cardExpanded) tr("Collapse background tasks", "收起后台任务") else tr("Expand background tasks", "展开后台任务"),
                            ) { cardExpanded = !cardExpanded }
                    } else {
                        Modifier
                    },
                )
                .semantics(mergeDescendants = true) { contentDescription = work.accessibilityLabel }
                .padding(start = 12.dp, end = 10.dp, top = 9.dp, bottom = 9.dp)
            Row(
                modifier = headerRowMod,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val headerIcon = when {
                    work.items.all { it.kind == "command" } -> TfIcons.Terminal
                    work.items.all { it.kind == "monitor" } -> TfIcons.Eye
                    work.hasSubagents -> TfIcons.Agents
                    else -> TfIcons.Reasoning
                }
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (spinning) c.accentSoft else c.s2),
                    contentAlignment = Alignment.Center,
                ) {
                    if (spinning) {
                        WorkingSpinner(size = 12.dp, color = c.accent, animated = !animationsOff)
                    } else {
                        Icon(headerIcon, null, Modifier.size(12.dp), tint = c.muted)
                    }
                }
                Box(Modifier.weight(1f)) {
                    if (spinning && !inWatch) {
                        ShimmerWipeText(
                            text = headerTitle,
                            style = TrefoilType.meta.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            baseColor = c.text.copy(alpha = 0.88f),
                            highlightColor = c.accent,
                            enabled = !animationsOff,
                            transitionKey = headerTitle,
                            rollingNumbers = !animationsOff,
                        )
                    } else {
                        Text(
                            text = headerTitle,
                            style = TrefoilType.meta.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = if (spinning) c.text.copy(alpha = 0.88f) else c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (openAgents != null) {
                    Surface(
                        modifier = Modifier
                            .clip(CircleShape)
                            .focusRing(CircleShape)
                            .handPointer()
                            .clickable(
                                role = Role.Button,
                                onClickLabel = tr("Manage agents", "管理代理"),
                                onClick = openAgents,
                            ),
                        shape = CircleShape,
                        color = c.accentSoft.copy(alpha = 0.72f),
                        contentColor = c.accent,
                    ) {
                        Text(
                            text = tr("Details", "详情"),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        )
                    }
                }
                if (collapsible) {
                    Surface(
                        shape = CircleShape,
                        color = c.s2.copy(alpha = if (c.hasBackdrop) 0.68f else 0.9f),
                        border = BorderStroke(0.5.dp, c.line.copy(alpha = 0.65f)),
                    ) {
                        RollingNumberText(
                            value = work.items.size,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                            style = TrefoilType.meta.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = c.muted,
                        )
                    }
                    Icon(
                        TfIcons.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier
                            .size(14.dp)
                            .graphicsLayer { rotationZ = cardChevronRotation.value },
                        tint = c.muted.copy(alpha = 0.78f),
                    )
                }
            }
            if (work.items.isNotEmpty()) {
                val matchedList = remember(work.items, subagentsById, subagentsByChildThread) {
                    work.items.map { item ->
                        if (item.kind == "subagent") {
                            subagentsById[item.taskId] ?: item.childThreadId?.let(subagentsByChildThread::get)
                        } else {
                            null
                        }
                    }
                }
                val anyActiveInCard = remember(matchedList, live, spinning) {
                    spinning || (live && matchedList.any { it?.isActive == true })
                }
                val sharedPulse = rememberWorkingPulseAlphaState(anyActiveInCard)
                AnimatedVisibility(
                    visible = effectiveExpanded,
                    enter = if (animationsOff) EnterTransition.None else expandVertically(TfMotion.SpatialIntSizeSpring) + fadeIn(TfMotion.EffectsFastSpring),
                    exit = if (animationsOff) ExitTransition.None else shrinkVertically(TfMotion.SpatialIntSizeSpring) + fadeOut(TfMotion.EffectsFastSpring),
                ) {
                    CompositionLocalProvider(LocalSharedWorkingPulse provides sharedPulse) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            work.items.forEachIndexed { index, item ->
                                val matched = matchedList[index]
                                val threadId = item.childThreadId ?: matched?.childThreadId
                                val open = if (threadId != null && onOpenThread != null) ({ onOpenThread(threadId) }) else null
                                if (matched != null) {
                                    BackgroundWorkSubagentSlot(
                                        taskId = item.taskId,
                                        matched = matched,
                                        open = open,
                                        live = live,
                                        models = models,
                                    )
                                } else {
                                    BackgroundWorkTerminalSlot(
                                        item = item,
                                        open = open,
                                        active = spinning || live,
                                        waiting = work.waiting,
                                        animationsOff = animationsOff,
                                    )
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
private fun BackgroundWorkSubagentSlot(
    taskId: String,
    matched: Subagent,
    open: (() -> Unit)?,
    live: Boolean,
    models: List<ModelOption> = emptyList(),
) {
    val c = Tf.colors
    val row = remember(matched, models, isChineseLocale()) { subagentTimelineRow(matched, now = 0L, models = models) }
    val failedColor = c.red.copy(alpha = 0.85f)
    val trailing = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum")
    val slotShape = RoundedCornerShape(10.dp)
    val slotBg = c.s2.copy(alpha = if (c.hasBackdrop) 0.56f else 0.72f)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .clip(slotShape)
            .background(slotBg)
            .border(0.5.dp, c.line.copy(alpha = 0.52f), slotShape)
            .testTag("background-work-item-$taskId")
            .then(
                if (open != null) {
                    Modifier.focusRing(slotShape).handPointer().clickable(
                        role = Role.Button,
                        onClickLabel = tr("Open ${row.title}", "打开 ${row.title}"),
                        onClick = open,
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        SubagentAvatar(row.driver, row.tone, ringColor = c.s2)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = row.title,
                style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val strong = c.text.copy(alpha = 0.8f)
            val runsOnLabel = row.runsOn?.let { tr("on $it", "运行于 $it") }
            val subline = remember(row.modelLine, row.activity, runsOnLabel, strong) {
                buildAnnotatedString {
                    row.modelLine?.let { withStyle(SpanStyle(color = strong)) { append(it) } }
                    row.activity?.let {
                        if (length > 0) append(" \u00B7 ")
                        append(it)
                    }
                    runsOnLabel?.let {
                        if (length > 0) append(" \u00B7 ")
                        append(it)
                    }
                }
            }
            Text(
                text = subline,
                style = TrefoilType.meta.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Normal),
                color = if (row.failed && row.modelLine == null) failedColor else c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (row.showStatus && row.modelLine != null) {
            Text(row.statusLabel, style = trailing, color = if (row.failed) failedColor else c.muted, maxLines = 1)
        }
        SubagentElapsedLeaf(agent = matched, live = live, style = trailing)
        if (open != null) {
            Icon(TfIcons.ChevronRight, null, Modifier.size(13.dp), tint = c.muted.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun BackgroundWorkTerminalSlot(
    item: BackgroundWorkItemUi,
    open: (() -> Unit)?,
    active: Boolean,
    waiting: Boolean,
    animationsOff: Boolean,
) {
    val c = Tf.colors
    var expanded by remember(item.taskId) { mutableStateOf(false) }
    var textTruncated by remember(item.taskId, item.label) { mutableStateOf(false) }
    val isCodeLike = item.kind == "command" || item.kind == "monitor"
    val canExpand = open == null && (expanded || textTruncated || item.label.length > 36)
    val slotShape = RoundedCornerShape(10.dp)
    val slotBg = c.s2.copy(alpha = if (c.hasBackdrop) 0.56f else 0.72f)
    val slotBorder = c.line.copy(alpha = if (expanded) 0.85f else 0.52f)
    val (badgeIcon, badgeBg, badgeTint, dotColor) = when (item.kind) {
        "command" -> Quad(
            TfIcons.Terminal,
            if (waiting) c.accentSoft.copy(alpha = 0.78f) else c.s3,
            if (waiting) c.accent else c.muted,
            if (waiting) c.accent else c.muted,
        )
        "monitor" -> Quad(
            TfIcons.Eye,
            if (waiting) c.amberSoft.copy(alpha = 0.75f) else c.s3,
            if (waiting) c.amber else c.muted,
            if (waiting) c.amber else c.muted,
        )
        "subagent" -> Quad(
            TfIcons.Bot,
            if (waiting) c.accentSoft.copy(alpha = 0.72f) else c.s3,
            if (waiting) c.accent else c.muted,
            if (waiting) c.accent else c.muted,
        )
        else -> Quad(
            TfIcons.Reasoning,
            c.s3,
            c.muted,
            if (waiting) c.accent else c.muted,
        )
    }
    val expandMod = if (animationsOff) {
        Modifier
    } else {
        Modifier.animateContentSize(animationSpec = TfMotion.SpatialIntSizeSpring)
    }
    val clickMod = when {
        open != null -> Modifier.focusRing(slotShape).handPointer().clickable(
            role = Role.Button,
            onClickLabel = tr("Open ${item.label}", "打开 ${item.label}"),
            onClick = open,
        )
        canExpand -> Modifier.focusRing(slotShape).handPointer().clickable(
            role = Role.Button,
            onClickLabel = if (expanded) tr("Collapse command", "收起完整命令") else tr("Expand command", "展开完整命令"),
        ) { expanded = !expanded }
        else -> Modifier
    }
    Row(
        Modifier
            .fillMaxWidth()
            .then(expandMod)
            .clip(slotShape)
            .background(slotBg)
            .border(0.5.dp, slotBorder, slotShape)
            .testTag("background-work-item-${item.taskId}")
            .then(clickMod)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = if (expanded) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(badgeBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(badgeIcon, null, Modifier.size(13.dp), tint = badgeTint)
        }
        Text(
            text = item.label,
            modifier = Modifier
                .weight(1f)
                .padding(top = if (expanded) 2.dp else 0.dp),
            style = if (isCodeLike) {
                TrefoilType.mono.copy(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal)
            } else {
                TrefoilType.meta.copy(fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal)
            },
            color = c.text.copy(alpha = 0.90f),
            maxLines = if (expanded) 6 else 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded && result.hasVisualOverflow && !textTruncated) {
                    textTruncated = true
                }
            },
        )
        if (open != null) {
            Icon(
                TfIcons.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = c.muted.copy(alpha = 0.7f),
            )
        } else if (active) {
            BackgroundWorkPulseDot(
                color = dotColor,
                modifier = Modifier.padding(top = if (expanded) 5.dp else 0.dp),
            )
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun BackgroundWorkPulseDot(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val sharedPulse = LocalSharedWorkingPulse.current
    Box(
        modifier = modifier.size(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(12.dp)
                .graphicsLayer {
                    val p = sharedPulse?.value ?: 0.7f
                    alpha = 0.14f + 0.16f * p
                    val s = 0.88f + 0.18f * p
                    scaleX = s
                    scaleY = s
                }
                .clip(CircleShape)
                .background(color),
        )
        Box(
            Modifier
                .size(5.5.dp)
                .graphicsLayer {
                    val p = sharedPulse?.value ?: 1f
                    alpha = 0.72f + 0.28f * p
                }
                .clip(CircleShape)
                .background(color),
        )
    }
}

/**
 * A run of `subagent` items: 1 renders inline; 2+ mirror T3 Code's `V2SubagentGroup` —
 * a compact horizontal header with overlapping circular provider avatars (`+N` overflow),
 * summary count & live status, total elapsed timer, and tap-to-expand list.
 */
@Composable
internal fun SubagentActivityRows(
    activities: List<ToolActivity>,
    subagents: List<Subagent>,
    onOpenThread: ((String) -> Unit)?,
    onOpenAgents: (() -> Unit)?,
    models: List<ModelOption> = emptyList(),
) {
    val agents = remember(activities, subagents) { subagentsForGroup(activities, subagents) }
    if (agents.isEmpty()) return
    val groupKey = remember(activities, agents) { activities.firstOrNull()?.id ?: agents.first().id }
    SubagentGroupRows(agents, groupKey, onOpenThread, onOpenAgents, models)
}

internal fun orphanSubagentGroupKey(activeRunId: String?, agents: List<Subagent>): String =
    "orphan:${activeRunId ?: agents.firstOrNull()?.id.orEmpty()}"

/**
 * Renders 1 subagent inline, or collapses 2+ subagents (both inline `subagent` tool groups and
 * roster-only `orphanSubagents`) into a single expandable summary row.
 */
@Composable
internal fun SubagentGroupRows(
    agents: List<Subagent>,
    groupKey: String,
    onOpenThread: ((String) -> Unit)?,
    onOpenAgents: (() -> Unit)?,
    models: List<ModelOption> = emptyList(),
) {
    if (agents.isEmpty()) return
    if (agents.size == 1) {
        SubagentTimelineRow(agents.single(), onOpenThread, onOpenAgents, models)
        return
    }
    val c = Tf.colors
    var expanded by rememberSaveable(groupKey) { mutableStateOf(false) }
    val anyActive = remember(agents) { agents.any { it.isActive } }
    val attentionCount = remember(agents) { agents.count { subagentPendingRequest(it) != null } }
    val secretCount = remember(agents) { agents.count { subagentPendingRequest(it)?.isSecret == true } }
    val anyFailed = remember(agents) { agents.any { subagentTone(it.status) == SubagentTone.Failed } }
    val label = tr("${agents.size} subagents", "${agents.size} 个子代理")
    val statusSummary = remember(agents, isChineseLocale()) {
        val activeCount = agents.count { it.isActive }
        val idleCount = agents.count { it.status == "idle" }
        val completedCount = agents.count { subagentTone(it.status) == SubagentTone.Completed }
        val failedCount = agents.count { subagentTone(it.status) == SubagentTone.Failed }
        val stoppedCount = agents.size - activeCount - idleCount - completedCount - failedCount
        buildList {
            if (attentionCount > 0) {
                add(
                    if (secretCount > 0 && secretCount == attentionCount) l10n("$attentionCount needs secret", "$attentionCount 请求隐私密钥")
                    else l10n("$attentionCount needs you", "$attentionCount 待处理"),
                )
            }
            if (activeCount > 0) add(l10n("$activeCount running", "$activeCount 运行中"))
            if (idleCount > 0) add(l10n("$idleCount idle", "$idleCount 空闲"))
            if (completedCount > 0) add(l10n("$completedCount completed", "$completedCount 已完成"))
            if (failedCount > 0) add(l10n("$failedCount failed", "$failedCount 失败"))
            if (stoppedCount > 0) add(l10n("$stoppedCount stopped", "$stoppedCount 已停止"))
        }.joinToString(" · ")
    }
    val earliestStartMs = remember(agents) { agents.mapNotNull { validThreadInstant(it.startedAt) }.minOrNull() }
    val settledEndMs = remember(agents) { agents.mapNotNull { validThreadInstant(it.completedAt ?: it.updatedAt) }.maxOrNull() }
    val animationsOff = rememberAnimationsOff()
    val chevronRotation = animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate),
        label = "subagent-group-chevron",
    )
    val headerAlpha = if (expanded || anyActive || attentionCount > 0) 1f else 0.72f
    Column(
        Modifier.fillMaxWidth().testTag("subagent-group-$groupKey"),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .then(
                    if (attentionCount > 0) {
                        Modifier
                            .background(c.amberSoft.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .border(0.75.dp, c.amber.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    } else {
                        Modifier
                    },
                )
                .focusRing(RoundedCornerShape(12.dp))
                .handPointer()
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (expanded) tr("Collapse $label", "收起$label") else tr("Expand $label", "展开$label"),
                ) { expanded = !expanded }
                .padding(vertical = 6.dp, horizontal = if (attentionCount > 0) 8.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SubagentAvatarStack(agents = agents, ringColor = c.bg)
            Column(Modifier.weight(1f).graphicsLayer { alpha = headerAlpha }, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                RollingNumericText(
                    text = label,
                    style = TrefoilType.meta.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    overflow = TextOverflow.Ellipsis,
                    allowTrailingEllipsis = true,
                )
                if (statusSummary.isNotEmpty()) {
                    RollingNumericText(
                        text = statusSummary,
                        style = TrefoilType.meta.copy(
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            fontWeight = if (attentionCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = when {
                            attentionCount > 0 -> c.amber
                            anyActive -> c.blue
                            anyFailed -> c.red.copy(alpha = 0.85f)
                            else -> c.muted
                        },
                        overflow = TextOverflow.Ellipsis,
                        allowTrailingEllipsis = true,
                    )
                }
            }
            SubagentGroupElapsedLeaf(earliestStartMs = earliestStartMs, settledEndMs = settledEndMs, live = anyActive)
            Icon(
                TfIcons.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = chevronRotation.value },
                tint = c.muted,
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (animationsOff) EnterTransition.None else expandVertically(tween(200, easing = ComposerEmphasizedDecelerate)) + fadeIn(tween(150)),
            exit = if (animationsOff) ExitTransition.None else shrinkVertically(tween(170, easing = ComposerEmphasizedAccelerate)) + fadeOut(tween(110)),
        ) {
            val sharedPulse = rememberWorkingPulseAlphaState(anyActive)
            NestedTreeBranch(
                railX = 12.dp,
                topPadding = 4.dp,
                bottomPadding = 4.dp,
                endOffsetFromBottom = 18.dp,
            ) {
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = c.s1,
                    contentColor = c.text,
                    border = BorderStroke(1.dp, c.line),
                ) {
                    CompositionLocalProvider(LocalSharedWorkingPulse provides sharedPulse) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
                            agents.forEachIndexed { index, agent ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 36.dp),
                                        thickness = 0.5.dp,
                                        color = c.line.copy(alpha = 0.55f),
                                    )
                                }
                                key(agent.id) { SubagentTimelineRow(agent, onOpenThread, onOpenAgents, models) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** T3 Code-style overlapping circular avatar stack (up to 3 provider marks + `+N` overflow badge). */
@Composable
private fun SubagentAvatarStack(agents: List<Subagent>, ringColor: androidx.compose.ui.graphics.Color) {
    val c = Tf.colors
    // Over frosted-glass wallpaper backdrops, avoid punching harsh opaque c.bg halos around avatars.
    val resolvedRingColor = if (c.hasBackdrop && ringColor == c.bg) Color.Transparent else ringColor
    val shown = agents.take(3)
    val overflow = (agents.size - shown.size).coerceAtLeast(0)
    val itemCount = shown.size + if (overflow > 0) 1 else 0
    val step = 18.dp
    val diameter = 26.dp
    val totalWidth = diameter + step * (itemCount - 1).coerceAtLeast(0)
    Box(Modifier.width(totalWidth).height(diameter)) {
        shown.forEachIndexed { index, agent ->
            val needsAttention = subagentPendingRequest(agent) != null
            Box(
                Modifier
                    .offset(x = step * index)
                    .size(diameter)
                    .background(resolvedRingColor, CircleShape)
                    .padding(2.dp)
                    .background(if (needsAttention) c.amberSoft else c.s2, CircleShape)
                    .border(1.dp, if (needsAttention) c.amber else c.line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                ProviderMark(agent.driver, null, Modifier.size(13.dp))
            }
        }
        if (overflow > 0) {
            Box(
                Modifier
                    .offset(x = step * shown.size)
                    .size(diameter)
                    .background(resolvedRingColor, CircleShape)
                    .padding(2.dp)
                    .background(c.s3, CircleShape)
                    .border(1.dp, c.line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                RollingNumberText(
                    value = overflow,
                    style = TrefoilType.meta.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    color = c.muted,
                    prefix = "+",
                )
            }
        }
    }
}

/** Opens the agent's child thread when it has one, else the Agents sheet; not tappable when neither is available. */
@Composable
internal fun SubagentTimelineRow(
    subagent: Subagent,
    onOpenThread: ((String) -> Unit)?,
    onOpenAgents: (() -> Unit)?,
    models: List<ModelOption> = emptyList(),
) {
    val row = remember(subagent, models, isChineseLocale()) { subagentTimelineRow(subagent, now = 0L, models = models) }
    val threadId = row.openThreadId
    val open = remember(threadId, onOpenThread, onOpenAgents) {
        if (threadId != null && onOpenThread != null) ({ onOpenThread(threadId) }) else onOpenAgents
    }
    val trailing = TrefoilType.meta.copy(fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum")
    SubagentTimelineRowContent(
        row = row,
        onClick = open,
        elapsedContent = { SubagentElapsedLeaf(agent = subagent, live = true, style = trailing) },
    )
}

@Composable
internal fun SubagentTimelineRowContent(
    row: SubagentTimelineRowUi,
    onClick: (() -> Unit)?,
    elapsedContent: (@Composable () -> Unit)? = null,
) {
    val c = Tf.colors
    val pending = row.pendingRequest
    val failedColor = c.red.copy(alpha = .85f)
    val trailing = TrefoilType.meta.copy(fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("subagent-row-${row.id}")
            .then(
                if (pending != null) {
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.amberSoft.copy(alpha = 0.42f))
                        .border(0.75.dp, c.amber.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                } else {
                    Modifier
                },
            )
            .then(if (onClick != null) Modifier.focusRing().handPointer().clickable(role = Role.Button, onClickLabel = tr("Open ${row.title}", "打开 ${row.title}"), onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = row.accessibilityLabel }
            .padding(vertical = 6.dp, horizontal = if (pending != null) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SubagentAvatar(row.driver, row.tone, isSecretRequest = pending?.isSecret == true)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(row.title, Modifier.weight(1f, fill = false), style = TrefoilType.meta.copy(fontSize = 14.sp), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (pending != null) {
                    SubagentPendingRequestBadge(
                        request = pending,
                        modifier = Modifier.testTag("subagent-pending-request-${row.id}"),
                    )
                }
                if (row.runsOn != null) Text(tr("on ${row.runsOn}", "运行于 ${row.runsOn}"), style = trailing, color = c.muted, maxLines = 1)
            }
            val strong = c.text.copy(alpha = 0.8f)
            val secondLine = remember(row.modelLine, row.activity, strong) {
                buildAnnotatedString {
                    row.modelLine?.let { withStyle(SpanStyle(color = strong)) { append(it) } }
                    row.activity?.let {
                        if (row.modelLine != null) append(" \u00B7 ")
                        append(it)
                    }
                }
            }
            // With a model the trailing word says "Failed" in red; without one the second line carries it.
            Text(
                secondLine,
                style = TrefoilType.meta.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal),
                color = when {
                    row.failed && row.modelLine == null -> failedColor
                    pending != null -> c.text.copy(alpha = 0.85f)
                    else -> c.muted
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (row.showStatus) Text(row.statusLabel, style = trailing, color = if (row.failed) failedColor else c.muted, maxLines = 1)
        if (elapsedContent != null) elapsedContent()
        else if (row.elapsed != null) RollingNumericText(text = row.elapsed, style = trailing, color = c.muted)
        if (onClick != null) Icon(TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = if (pending != null) c.amber else c.muted.copy(alpha = .7f))
    }
}

/** Provider mark in a small circle, with a status dot at its corner when [tone] is given. */
@Composable
internal fun SubagentAvatar(
    driver: String,
    tone: SubagentTone?,
    ringColor: androidx.compose.ui.graphics.Color = Tf.colors.s1,
    provider: ProviderInstance? = null,
    isSecretRequest: Boolean = false,
    circle: Dp = 24.dp,
    mark: Dp = 14.dp,
) {
    val c = Tf.colors
    val sharedPulse = LocalSharedWorkingPulse.current
    val dotAlphaState = if (tone == SubagentTone.Working || tone == SubagentTone.NeedsAttention) {
        sharedPulse ?: rememberWorkingPulseAlphaState(true)
    } else null
    val needsAttention = tone == SubagentTone.NeedsAttention
    Box(Modifier.size(if (tone == null) circle else circle + 2.dp)) {
        Box(
            Modifier.size(circle)
                .background(if (needsAttention) c.amberSoft else c.s2, CircleShape)
                .border(1.dp, if (needsAttention) c.amber.copy(alpha = 0.7f) else c.line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            ProviderMark(driver, null, Modifier.size(mark))
        }
        if (tone != null) {
            val dot = when (tone) {
                SubagentTone.Working -> c.blue
                SubagentTone.NeedsAttention -> c.amber
                SubagentTone.Completed -> c.green
                SubagentTone.Failed -> c.red
                SubagentTone.Stopped -> c.muted.copy(alpha = .6f)
            }
            if (isSecretRequest && needsAttention) {
                Box(
                    Modifier.align(Alignment.BottomEnd)
                        .size(12.dp)
                        .background(ringColor, CircleShape)
                        .padding(1.dp)
                        .background(c.amber, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TfIcons.Lock, contentDescription = null, modifier = Modifier.size(7.dp), tint = c.bg)
                }
            } else {
                Box(
                    Modifier.align(Alignment.BottomEnd)
                        .size(10.dp)
                        .background(ringColor, CircleShape)
                        .padding(1.5.dp)
                        .graphicsLayer { alpha = dotAlphaState?.value ?: 1f }
                        .background(dot, CircleShape),
                )
            }
        }
    }
}
