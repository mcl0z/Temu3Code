/* Agents sheet layout adapted from T3 Code mobile thread agents UI (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ChildPendingApproval
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.SubagentWorkflowAgent
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.TfModalSideSheet
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.usesDialog
import com.tajchert.trefoil.ui.adaptive.windowSizeDp
import kotlinx.coroutines.delay

/** One prebuilt row of the Agents sheet; the content composable never touches the domain model. */
internal data class AgentRowUi(
    val id: String,
    val title: String,
    val statusLabel: String,
    val tone: SubagentTone,
    val elapsed: String? = null,
    val modelLine: String? = null,
    val detail: String? = null,
    val runsOn: String? = null,
    val openThreadId: String? = null,
    val canStop: Boolean = false,
    val driver: String = "",
    val provider: ProviderInstance? = null,
    val stopping: Boolean = false,
    val isWorkflow: Boolean = false,
    val children: List<AgentRowUi> = emptyList(),
    val pendingRequest: SubagentPendingRequest? = null,
    val startedAtMs: Long? = null,
    val liveElapsed: Boolean = false,
) {
    /** True when this node or any descendant is actively running or awaiting user action (lights up ancestor tree branches). */
    val subtreeActive: Boolean = tone == SubagentTone.Working || tone == SubagentTone.NeedsAttention || children.any { it.subtreeActive }

    /** True when this node or any descendant currently waits on user input, secret entry, or approval. */
    val subtreeNeedsAttention: Boolean = pendingRequest != null || children.any { it.subtreeNeedsAttention }
}

private fun workflowMemberRow(
    parent: Subagent,
    member: SubagentWorkflowAgent,
    parentDriver: String,
    parentProvider: ProviderInstance?,
    models: List<ModelOption>,
    now: Long,
    threadById: Map<String, ThreadSummary>,
    approvalByThreadId: Map<String, ChildPendingApproval>,
): AgentRowUi {
    val openId = member.childThreadId?.takeIf { it.isNotBlank() }
    val childThread = openId?.let(threadById::get)
    val childApproval = openId?.let(approvalByThreadId::get)
    val pending = threadPendingRequest(childThread, childApproval)
    val childWorking = childThread != null && childThreadIsActivelyRunning(childThread)
    val effectiveState = if (childWorking && workflowAgentTone(member.state) != SubagentTone.Working) {
        "running"
    } else {
        member.state
    }
    val childStartedAtMs = childThread?.takeIf { childWorking }
        ?.let(::threadWorkStartedAt)
        ?.let(::validThreadInstant)
    val elapsedMs = childStartedAtMs?.let { (now - it).coerceAtLeast(0L).takeIf { ms -> ms > 0L } }
    val label = member.label.trim().ifEmpty { l10n("Agent ${member.index + 1}", "代理 ${member.index + 1}") }
    val baseTone = workflowAgentTone(effectiveState)
    return AgentRowUi(
        id = "${parent.id}:wf:${member.index}",
        title = formatSubagentDisplayTitle(label),
        statusLabel = pending?.let { subagentPendingRequestLabel(it.kind) } ?: workflowAgentStatusLabel(effectiveState),
        tone = if (pending != null) SubagentTone.NeedsAttention else baseTone,
        elapsed = elapsedMs?.let(::formatSubagentDuration),
        modelLine = workflowAgentModelLabel(
            model = member.model,
            providerInstanceId = parent.providerInstanceId ?: parent.selectionInstanceId,
            models = models,
        ),
        detail = pending?.summary ?: member.phaseTitle?.trim()?.takeIf { it.isNotEmpty() } ?: pending?.let { subagentPendingRequestHint(it.kind) },
        openThreadId = openId,
        canStop = false,
        driver = parentDriver,
        provider = parentProvider,
        pendingRequest = pending,
        startedAtMs = childStartedAtMs,
        liveElapsed = childWorking && childStartedAtMs != null,
    )
}

/**
 * Maps the roster onto tree-structured row models (workflows expand their members as child branches,
 * and nested subagents whose thread belongs to another agent's child thread nest beneath it).
 * [canWrite] gates Stop on top of the subagent's own rule.
 */
internal fun agentRows(
    roster: SubagentRoster,
    providers: List<ProviderInstance>,
    models: List<ModelOption>,
    now: Long,
    canWrite: Boolean,
    threads: List<ThreadSummary> = emptyList(),
    childApprovals: List<ChildPendingApproval> = emptyList(),
): List<AgentRowUi> {
    val threadById = if (threads.isEmpty()) emptyMap() else threads.associateBy { it.id }
    val approvalByThreadId = if (childApprovals.isEmpty()) emptyMap() else childApprovals.associateBy { it.threadId }
    val reconciled = effectiveSubagentsIndexed(roster.subagents, threadById, approvalByThreadId)
    if (reconciled.isEmpty()) return emptyList()

    val baseById = LinkedHashMap<String, AgentRowUi>(reconciled.size)
    val workflowChildrenByParentId = HashMap<String, List<AgentRowUi>>()
    // Map childThreadId -> owning row id (subagent or workflow member) so nested subagents attach cleanly.
    val threadOwnerId = HashMap<String, String>()

    for (effectiveSubagent in reconciled) {
        val provider = listOfNotNull(effectiveSubagent.providerInstanceId, effectiveSubagent.selectionInstanceId)
            .firstNotNullOfOrNull { id -> providers.firstOrNull { it.instanceId == id } }
        val driver = provider?.driver?.takeIf { it.isNotBlank() } ?: effectiveSubagent.driver
        val childThread = effectiveSubagent.childThreadId?.let(threadById::get)
        val childWorking = childThread != null && childThreadIsActivelyRunning(childThread)
        val liveStartedAtMs = when {
            effectiveSubagent.isActive -> validThreadInstant(effectiveSubagent.startedAt)
            else -> null
        } ?: childThread?.takeIf { childWorking }
            ?.let(::threadWorkStartedAt)
            ?.let(::validThreadInstant)
        val elapsedMs = subagentElapsedMs(effectiveSubagent, now)
            ?: childThread?.takeIf { childWorking }
                ?.let(::threadWorkStartedAt)
                ?.let(::validThreadInstant)
                ?.let { (now - it).coerceAtLeast(0L).takeIf { ms -> ms > 0L } }
        val wfAgents = effectiveSubagent.workflow?.agents.orEmpty()
        val isWorkflow = effectiveSubagent.workflow != null
        val wfRows = wfAgents.map { member ->
            workflowMemberRow(effectiveSubagent, member, driver, provider, models, now, threadById, approvalByThreadId).also { row ->
                row.openThreadId?.let { tid -> threadOwnerId.putIfAbsent(tid, row.id) }
            }
        }
        if (wfRows.isNotEmpty()) workflowChildrenByParentId[effectiveSubagent.id] = wfRows

        val pending = subagentPendingRequest(effectiveSubagent)
        val row = AgentRowUi(
            id = effectiveSubagent.id,
            title = subagentRowTitle(effectiveSubagent),
            statusLabel = pending?.let { subagentPendingRequestLabel(it.kind) } ?: subagentStatusLabel(effectiveSubagent.status),
            tone = subagentTone(effectiveSubagent),
            elapsed = elapsedMs?.let(::formatSubagentDuration),
            modelLine = subagentModelLine(effectiveSubagent, providers, models),
            detail = pending?.summary
                ?: localizedSubagentWorkflowSummary(effectiveSubagent)
                ?: subagentDetail(effectiveSubagent)
                ?: pending?.let { subagentPendingRequestHint(it.kind) },
            runsOn = effectiveSubagent.remoteChild?.let { it.label.ifBlank { it.environmentId } },
            openThreadId = subagentOpenThreadId(effectiveSubagent),
            canStop = effectiveSubagent.canStop && canWrite,
            driver = driver,
            provider = provider,
            isWorkflow = isWorkflow,
            pendingRequest = pending,
            startedAtMs = liveStartedAtMs,
            liveElapsed = (effectiveSubagent.isActive || childWorking) && liveStartedAtMs != null,
        )
        baseById[row.id] = row
        row.openThreadId?.let { tid -> threadOwnerId.putIfAbsent(tid, row.id) }
    }

    // Group nested subagents under their parent agent or workflow member (cycle-safe).
    val nestedChildrenByOwner = HashMap<String, MutableList<String>>()
    val attachedChildIds = HashSet<String>()
    for (s in reconciled) {
        val ownerFromThread = threadOwnerId[s.threadId]
        val ownerFromSummary = s.childThreadId?.let(threadById::get)?.parentThreadId?.let(threadOwnerId::get)
        val parentRowId = listOfNotNull(ownerFromThread, ownerFromSummary).firstOrNull { it != s.id }
        if (parentRowId != null) {
            nestedChildrenByOwner.getOrPut(parentRowId) { mutableListOf() }.add(s.id)
            attachedChildIds.add(s.id)
        }
    }

    fun buildSubagentNode(id: String, visiting: MutableSet<String>): AgentRowUi {
        val base = baseById.getValue(id)
        if (!visiting.add(id)) return base
        val wfChildren = workflowChildrenByParentId[id].orEmpty().map { wfRow ->
            val wfNested = nestedChildrenByOwner[wfRow.id].orEmpty()
                .filter { it !in visiting }
                .map { buildSubagentNode(it, visiting) }
                .sortedBy { !it.subtreeNeedsAttention }
            if (wfNested.isEmpty()) wfRow else wfRow.copy(children = wfNested)
        }
        val directNested = nestedChildrenByOwner[id].orEmpty()
            .filter { it !in visiting }
            .map { buildSubagentNode(it, visiting) }
        visiting.remove(id)
        val allChildren = (if (wfChildren.isEmpty()) directNested else wfChildren + directNested)
            .distinctBy { it.id }
            .sortedBy { !it.subtreeNeedsAttention }
        return if (allChildren.isEmpty()) base else base.copy(children = allChildren)
    }

    val roots = reconciled.filter { it.id !in attachedChildIds }
    val orderedRoots = if (roots.isEmpty()) reconciled else roots
    // Rows are lazy-list keys by id, and a duplicate key crashes LazyColumn, so keep the first occurrence per id.
    return orderedRoots.distinctBy { it.id }.map { buildSubagentNode(it.id, HashSet()) }.sortedBy { !it.subtreeNeedsAttention }
}

internal const val AGENT_STOP_REQUEST_TIMEOUT_MS = 10_000L

internal fun markRowsStopping(rows: List<AgentRowUi>, requested: Set<String>): List<AgentRowUi> {
    if (requested.isEmpty()) return rows
    return rows.map { row ->
        val nextChildren = if (row.children.isEmpty()) row.children else markRowsStopping(row.children, requested)
        val isRequested = row.id in requested
        if (isRequested || nextChildren !== row.children) {
            row.copy(
                canStop = if (isRequested) false else row.canStop,
                stopping = if (isRequested) (row.tone == SubagentTone.Working || row.tone == SubagentTone.NeedsAttention) else row.stopping,
                children = nextChildren,
            )
        } else {
            row
        }
    }
}

private fun findStoppableRow(rows: List<AgentRowUi>, id: String): AgentRowUi? {
    for (row in rows) {
        if (row.id == id && row.canStop && !row.stopping) return row
        if (row.children.isNotEmpty()) {
            findStoppableRow(row.children, id)?.let { return it }
        }
    }
    return null
}

private fun countLiveRows(rows: List<AgentRowUi>): Int =
    rows.sumOf { row -> (if (row.tone == SubagentTone.Working || row.tone == SubagentTone.NeedsAttention) 1 else 0) + countLiveRows(row.children) }

private fun countAttentionRows(rows: List<AgentRowUi>): Int =
    rows.sumOf { row -> (if (row.pendingRequest != null) 1 else 0) + countAttentionRows(row.children) }

private fun hasSecretRequestRow(rows: List<AgentRowUi>): Boolean =
    rows.any { row -> row.pendingRequest?.isSecret == true || hasSecretRequestRow(row.children) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThreadAgentsSheet(
    roster: SubagentRoster,
    providers: List<ProviderInstance>,
    models: List<ModelOption>,
    canWrite: Boolean,
    dismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onStop: (String) -> Unit,
    threads: List<ThreadSummary> = emptyList(),
    threadId: String? = null,
    childApprovals: List<ChildPendingApproval> = emptyList(),
) {
    val c = Tf.colors
    val effectiveThreadId = threadId ?: roster.subagents.firstOrNull()?.threadId
    val fixedClock = LocalFixedClock.current
    val initialNow = remember(fixedClock) { fixedClock ?: System.currentTimeMillis() }
    // One stop per agent scoped to the active thread; auto-unlocks after 10s if the host never settles the stop.
    var requestedDeadlines by remember(effectiveThreadId) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    LaunchedEffect(requestedDeadlines) {
        val nextExpiry = requestedDeadlines.values.minOrNull() ?: return@LaunchedEffect
        delay((nextExpiry - System.currentTimeMillis()).coerceAtLeast(1L))
        val currentMs = System.currentTimeMillis()
        requestedDeadlines = requestedDeadlines.filterValues { it > currentMs }
    }
    val relevantThreads = remember(roster.subagents, threads) {
        if (roster.subagents.isEmpty() || threads.isEmpty()) {
            emptyList()
        } else {
            val childIds = HashSet<String>(roster.subagents.size * 2)
            for (s in roster.subagents) {
                s.childThreadId?.let(childIds::add)
                s.workflow?.agents?.forEach { m -> m.childThreadId?.let(childIds::add) }
            }
            if (childIds.isEmpty()) {
                emptyList()
            } else {
                threads.filter { t -> t.id in childIds || (t.parentThreadId != null && t.parentThreadId in childIds) }
            }
        }
    }
    val relevantApprovals = remember(roster.subagents, childApprovals) {
        if (roster.subagents.isEmpty() || childApprovals.isEmpty()) {
            emptyList()
        } else {
            val childIds = HashSet<String>(roster.subagents.size * 2)
            for (s in roster.subagents) {
                s.childThreadId?.let(childIds::add)
                s.workflow?.agents?.forEach { m -> m.childThreadId?.let(childIds::add) }
            }
            if (childIds.isEmpty()) emptyList() else childApprovals.filter { it.threadId in childIds }
        }
    }
    // Live elapsed timers tick inside AgentElapsedText leaves via rememberThreadWorkClock (foreground-only).
    val rows = remember(roster, providers, models, initialNow, canWrite, requestedDeadlines.keys, relevantThreads, relevantApprovals) {
        markRowsStopping(agentRows(roster, providers, models, initialNow, canWrite, relevantThreads, relevantApprovals), requestedDeadlines.keys)
    }
    val onStopRow = { id: String ->
        requestedDeadlines = requestedDeadlines + (id to (System.currentTimeMillis() + AGENT_STOP_REQUEST_TIMEOUT_MS))
        onStop(id)
    }
    if (usesDialog(windowSizeDp().width.value)) {
        // From 600dp: a trailing modal side sheet; in a short window (phone landscape) a 480dp centred dialog instead.
        if (LocalCompactHeight.current) {
            // No drag handle in either, so the heading gets its own top gap.
            // The centred dialog has no side-sheet close button, so the header carries one (a short window may not show the scrim to tap).
            TfAdaptiveSheet(onDismiss = dismiss, dialogMaxWidth = AGENTS_COMPACT_DIALOG_WIDTH, insetContent = false) {
                ThreadAgentsSheetContent(rows, onOpen, onStopRow, Modifier.padding(top = 4.dp), onClose = dismiss, threadId = effectiveThreadId)
            }
        } else {
            TfModalSideSheet(onDismiss = dismiss, title = tr("Agents", "代理")) {
                ThreadAgentsSheetContent(rows, onOpen, onStopRow, Modifier.padding(top = 16.dp), threadId = effectiveThreadId, horizontalPadding = 16.dp)
            }
        }
        return
    }
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        containerColor = c.sheet,
        contentColor = c.text,
        scrimColor = c.scrim,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        contentWindowInsets = { WindowInsets(0) },
        dragHandle = { Box(Modifier.padding(top = 12.dp, bottom = 8.dp).size(36.dp, 4.dp).background(c.s3, RoundedCornerShape(2.dp))) },
    ) {
        ThreadAgentsSheetContent(rows, onOpen, onStopRow, Modifier.navigationBarsPadding(), threadId = effectiveThreadId)
    }
}

private val AGENTS_COMPACT_DIALOG_WIDTH = 480.dp

/**
 * Sheet body, separate from the [ModalBottomSheet] chrome so it renders and tests standalone. With [onClose] (the compact-height dialog) the
 * heading is a fixed header with a trailing 48dp Close button, and the list scrolls under it with a hairline while more rows lie below.
 */
@Composable
internal fun ThreadAgentsSheetContent(
    rows: List<AgentRowUi>,
    onOpen: (String) -> Unit,
    onStop: (String) -> Unit,
    modifier: Modifier = Modifier,
    showHeading: Boolean = true,
    onClose: (() -> Unit)? = null,
    threadId: String? = null,
    horizontalPadding: Dp = 12.dp,
) {
    val c = Tf.colors
    var stoppingId by remember(threadId) { mutableStateOf<String?>(null) }
    // Local fallback scoped to the active thread so callers still show the stopping spinner, with a 10s unlock guard.
    var localStoppingDeadlines by remember(threadId) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    LaunchedEffect(localStoppingDeadlines) {
        val nextExpiry = localStoppingDeadlines.values.minOrNull() ?: return@LaunchedEffect
        delay((nextExpiry - System.currentTimeMillis()).coerceAtLeast(1L))
        val currentMs = System.currentTimeMillis()
        localStoppingDeadlines = localStoppingDeadlines.filterValues { it > currentMs }
    }
    val displayRows = remember(rows, localStoppingDeadlines.keys) {
        markRowsStopping(rows, localStoppingDeadlines.keys).distinctBy { it.id }
    }
    // Re-resolve the pending stop target from live rows so a settled agent cannot be stopped from a stale dialog.
    val stopping = stoppingId?.let { id -> findStoppableRow(displayRows, id) }
    val liveCount = remember(displayRows) { countLiveRows(displayRows) }
    val attentionCount = remember(displayRows) { countAttentionRows(displayRows) }
    val hasSecret = remember(displayRows) { hasSecretRequestRow(displayRows) }
    val list = rememberLazyListState()
    val onRequestStopRow: (String) -> Unit = remember { { id -> stoppingId = id } }

    // One lazy item per agent, including workflow members and nested agents.
    val treeItems = remember(displayRows) { agentTreeItems(displayRows) }
    @Composable
    fun AgentItems(heading: Boolean, horizontalPadding: Dp, bottomPadding: Dp, listModifier: Modifier) {
        LazyColumn(
            listModifier,
            state = list,
            contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, bottom = bottomPadding),
        ) {
            if (heading) {
                item(key = "heading", contentType = "heading") {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(tr("Agents", "代理"), style = MaterialTheme.typography.headlineSmall, color = c.text)
                        if (attentionCount > 0) {
                            AgentsAttentionBadge(attentionCount, hasSecret)
                        }
                        if (liveCount > 0) {
                            AgentsLiveCountBadge(liveCount)
                        }
                    }
                }
            }
            if (displayRows.isEmpty()) {
                item(key = "empty", contentType = "empty") {
                    Text(
                        tr("No agents in this turn.", "本轮暂无代理。"),
                        Modifier.padding(start = 4.dp, top = 6.dp, bottom = 12.dp),
                        style = TrefoilType.preview,
                        color = c.muted,
                    )
                }
            }
            itemsIndexed(treeItems, key = { _, item -> item.key }, contentType = { _, _ -> "agent" }) { _, item ->
                val row = item.row
                TreeRow(
                    row = row,
                    level = item.level,
                    isLast = item.isLast,
                    branchActive = row.subtreeActive,
                    branchAttention = row.subtreeNeedsAttention,
                    nextSiblingsActive = item.nextSiblingsActive,
                    nextSiblingsAttention = item.nextSiblingsAttention,
                    hasChildren = row.children.isNotEmpty(),
                    stemActive = row.children.any { it.subtreeActive },
                    stemAttention = row.children.any { it.subtreeNeedsAttention },
                    ancestorGuides = item.guides,
                    compactDialog = onClose != null,
                    onOpen = onOpen,
                    onRequestStop = { onRequestStopRow(row.id) },
                )
                if (item.dividerAfter) HorizontalDivider(color = c.line.copy(alpha = 0.7f))
            }
        }
    }

    if (onClose == null) {
        AgentItems(showHeading, horizontalPadding = horizontalPadding, bottomPadding = 20.dp, listModifier = modifier.fillMaxWidth())
    } else {
        Column(modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(tr("Agents", "代理"), style = MaterialTheme.typography.headlineSmall, color = c.text, maxLines = 1)
                    if (attentionCount > 0) {
                        AgentsAttentionBadge(attentionCount, hasSecret)
                    }
                    if (liveCount > 0) {
                        AgentsLiveCountBadge(liveCount)
                    }
                }
                TfIconButton(TfIcons.Close, tr("Close", "关闭"), onClose, Modifier.size(48.dp))
            }
            AgentItems(false, horizontalPadding = 16.dp, bottomPadding = 12.dp, listModifier = Modifier.weight(1f, fill = false))
            // A fixed 1dp slot, so the hairline appearing and disappearing never moves the list.
            Box(Modifier.fillMaxWidth().height(1.dp).testTag("agents-scroll-divider").background(if (list.canScrollForward) c.line else Color.Transparent))
        }
    }
    stopping?.let { target ->
        AlertDialog(
            onDismissRequest = { stoppingId = null },
            title = {
                Text(if (target.isWorkflow) tr("Stop workflow?", "停止工作流？") else tr("Stop agent?", "停止代理？"))
            },
            text = {
                Text(
                    if (target.isWorkflow) tr("Every running agent in ${target.title} stops.", "${target.title} 中所有运行中的代理都将停止。")
                    else tr("Stop ${target.title}?", "确定要停止 ${target.title} 吗？"),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        stoppingId = null
                        localStoppingDeadlines = localStoppingDeadlines + (target.id to (System.currentTimeMillis() + AGENT_STOP_REQUEST_TIMEOUT_MS))
                        onStop(target.id)
                    },
                ) {
                    Text(tr("Stop", "停止"), color = c.red)
                }
            },
            dismissButton = {
                TextButton(onClick = { stoppingId = null }) {
                    Text(tr("Cancel", "取消"))
                }
            },
        )
    }
}

@Composable
private fun AgentsAttentionBadge(attentionCount: Int, hasSecret: Boolean) {
    val c = Tf.colors
    Row(
        Modifier
            .testTag("agents-attention-badge")
            .background(c.amberSoft, CircleShape)
            .border(0.75.dp, c.amber.copy(alpha = 0.45f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (hasSecret) {
            Icon(TfIcons.Lock, contentDescription = null, modifier = Modifier.size(11.dp), tint = c.amber)
        } else {
            Box(Modifier.size(6.dp).background(c.amber, CircleShape))
        }
        RollingNumericText(
            text = if (hasSecret) tr("$attentionCount secret", "$attentionCount 个请求密钥") else tr("$attentionCount needs you", "$attentionCount 个待处理"),
            style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
            color = c.amber,
        )
    }
}

@Composable
private fun AgentsLiveCountBadge(liveCount: Int) {
    val c = Tf.colors
    Box(
        Modifier
            .background(c.blue.copy(alpha = 0.14f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        RollingNumericText(
            text = tr("$liveCount running", "$liveCount 个运行中"),
            style = TrefoilType.meta,
            color = c.blue,
        )
    }
}

private data class TreeGuide(
    val level: Int,
    val continues: Boolean,
    val active: Boolean,
    val attention: Boolean = false,
)

private const val TREE_WIDE_LEVELS = 4
private val TREE_PAD_START = 4.dp
private val TREE_PAD_END = 4.dp
private val TREE_STOP_SIZE = 40.dp
private val DIALOG_CHEVRON_SIZE = 20.dp
private val DIALOG_ACTION_GAP = 12.dp
private val TREE_PAD_Y = 10.dp
private val TREE_MARK_SIZE = 16.dp
private val TREE_MARK_GAP = 10.dp
private val TREE_FIRST_LINE_HEIGHT = 20.dp
private val TREE_INDENT = 20.dp
private val TREE_DEEP_INDENT = 14.dp
private val TREE_CORNER_RADIUS = 6.dp
private val TREE_MARK_CLEARANCE = 7.dp
private val TREE_LINE_STROKE = 1.25.dp

private fun treeIndentOf(level: Int): Dp {
    if (level <= 0) return TREE_PAD_START
    val wide = minOf(level, TREE_WIDE_LEVELS)
    val deep = maxOf(level - TREE_WIDE_LEVELS, 0)
    return TREE_PAD_START + TREE_INDENT * wide + TREE_DEEP_INDENT * deep
}

private class AgentTreeItem(
    val key: String,
    val row: AgentRowUi,
    val level: Int,
    val isLast: Boolean,
    val nextSiblingsActive: Boolean,
    val nextSiblingsAttention: Boolean,
    val guides: List<TreeGuide>,
    var dividerAfter: Boolean = false,
)

/** Build the connector metadata once per tree. The last active sibling determines the
 * entire vertical guide, without copying or walking each remaining suffix for every row. */
private fun agentTreeItems(roots: List<AgentRowUi>): List<AgentTreeItem> = buildList {
    fun appendRows(rows: List<AgentRowUi>, level: Int, parentKey: String, guides: List<TreeGuide>) {
        val lastActive = rows.indexOfLast { it.subtreeActive }
        val lastAttention = rows.indexOfLast { it.subtreeNeedsAttention }
        rows.forEachIndexed { index, row ->
            val root = level == 0
            val isLast = root || index == rows.lastIndex
            val active = !root && index < lastActive
            val attention = !root && index < lastAttention
            val key = parentKey + row.id.length + ":" + row.id
            add(AgentTreeItem(key, row, level, isLast, active, attention, guides))
            if (row.children.isNotEmpty()) {
                val childGuides = if (root) guides else guides + TreeGuide(level - 1, !isLast, active, attention)
                appendRows(row.children, level + 1, key, childGuides)
            }
            if (root && index != rows.lastIndex) last().dividerAfter = true
        }
    }
    appendRows(roots, 0, "agent:", emptyList())
}

/**
 * Connected tree row drawn with pure Compose [Canvas] (vertical trunk guides, rounded-L branch
 * connectors that terminate cleanly at the last child, and downward stems to child subtrees).
 */
@Composable
private fun TreeRow(
    row: AgentRowUi,
    level: Int,
    isLast: Boolean,
    branchActive: Boolean,
    branchAttention: Boolean,
    nextSiblingsActive: Boolean,
    nextSiblingsAttention: Boolean,
    hasChildren: Boolean,
    stemActive: Boolean,
    stemAttention: Boolean,
    ancestorGuides: List<TreeGuide>,
    compactDialog: Boolean,
    onOpen: (String) -> Unit,
    onRequestStop: () -> Unit,
) {
    val c = Tf.colors
    val pending = row.pendingRequest
    val toneColor = when (row.tone) {
        SubagentTone.Working -> c.blue
        SubagentTone.NeedsAttention -> c.amber
        SubagentTone.Completed -> c.accent
        SubagentTone.Failed -> c.red
        SubagentTone.Stopped -> c.muted
    }
    val attentionLineColor = c.amber.copy(alpha = 0.65f)
    val activeLineColor = c.blue.copy(alpha = 0.42f)
    val inactiveLineColor = c.line
    fun lineColor(active: Boolean, attention: Boolean): Color = when {
        attention -> attentionLineColor
        active -> activeLineColor
        else -> inactiveLineColor
    }
    val openId = row.openThreadId
    val showStopControl = row.canStop || row.stopping
    // The landscape dialog keeps the open affordance at the trailing edge on every openable row.
    val trailingChevron = compactDialog && openId != null
    val stopInset = TREE_PAD_END + if (trailingChevron) DIALOG_CHEVRON_SIZE + DIALOG_ACTION_GAP else 0.dp
    val rowIndent = treeIndentOf(level)
    val drawConnectors = level > 0 || hasChildren || ancestorGuides.any { it.continues }

    Box(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .then(
                if (pending != null) {
                    Modifier
                        .padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.amberSoft.copy(alpha = 0.45f))
                        .border(0.75.dp, c.amber.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                } else {
                    Modifier
                },
            )
            .testTag("agent-row-${row.id}"),
    ) {
        if (drawConnectors) {
            Canvas(Modifier.matchParentSize()) {
                val strokePx = TREE_LINE_STROKE.toPx()
                val strokeStyle = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val topPadPx = TREE_PAD_Y.toPx()
                val nodeY = topPadPx + (TREE_FIRST_LINE_HEIGHT / 2).toPx()
                val clearancePx = TREE_MARK_CLEARANCE.toPx()
                val cornerPx = TREE_CORNER_RADIUS.toPx()
                val markHalfPx = (TREE_MARK_SIZE / 2).toPx()
                val isRtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl

                fun mapX(rawX: Float): Float = if (isRtl) size.width - rawX else rawX
                fun centerRawX(lvl: Int): Float = treeIndentOf(lvl).toPx() + markHalfPx

                // 1. Ancestor vertical trunks running past this subtree to later siblings.
                for (guide in ancestorGuides) {
                    if (!guide.continues) continue
                    val x = mapX(centerRawX(guide.level))
                    drawLine(
                        color = lineColor(guide.active, guide.attention),
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Butt,
                    )
                }

                // 2. Branch from parent trunk into this row's leading mark.
                if (level > 0) {
                    val parentRawX = centerRawX(level - 1)
                    val targetRawX = (centerRawX(level) - clearancePx).coerceAtLeast(parentRawX)
                    val span = (targetRawX - parentRawX).coerceAtLeast(0f)
                    val r = minOf(cornerPx, span, nodeY)
                    val parentX = mapX(parentRawX)
                    val curveEndX = mapX(parentRawX + r)
                    val endX = mapX(targetRawX)
                    val cornerStartY = (nodeY - r).coerceAtLeast(0f)

                    // Draw upper trunk (0 -> cornerStartY) once so semi-transparent active lines never double-blend.
                    if (cornerStartY > 0f) {
                        val upperActive = branchActive || (!isLast && nextSiblingsActive)
                        val upperAttention = branchAttention || (!isLast && nextSiblingsAttention)
                        drawLine(
                            color = lineColor(upperActive, upperAttention),
                            start = Offset(parentX, 0f),
                            end = Offset(parentX, cornerStartY),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Butt,
                        )
                    }

                    // For non-last siblings, continue only the lower half of the parent trunk below the bend.
                    if (!isLast && cornerStartY < size.height) {
                        drawLine(
                            color = lineColor(nextSiblingsActive, nextSiblingsAttention),
                            start = Offset(parentX, cornerStartY),
                            end = Offset(parentX, size.height),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Butt,
                        )
                    }

                    // Rounded L-shape elbow from cornerStartY into this node.
                    val elbowPath = Path().apply {
                        moveTo(parentX, cornerStartY)
                        quadraticTo(parentX, nodeY, curveEndX, nodeY)
                        lineTo(endX, nodeY)
                    }
                    drawPath(
                        path = elbowPath,
                        color = lineColor(branchActive, branchAttention),
                        style = strokeStyle,
                    )
                }

                // 3. Downward stem from this row's leading mark to its first child.
                if (hasChildren) {
                    val stemX = mapX(centerRawX(level))
                    val stemStartY = (nodeY + clearancePx).coerceAtMost(size.height)
                    if (stemStartY < size.height) {
                        drawLine(
                            color = lineColor(stemActive, stemAttention),
                            start = Offset(stemX, stemStartY),
                            end = Offset(stemX, size.height),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Butt,
                        )
                    }
                }
            }
        }

        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(end = if (showStopControl && !trailingChevron) TREE_STOP_SIZE + TREE_PAD_END else 0.dp)
                    .then(
                        if (openId != null) {
                            Modifier
                                .focusRing()
                                .handPointer()
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = tr("Open ${row.title}", "打开 ${row.title}"),
                                ) { onOpen(openId) }
                        } else {
                            Modifier
                        },
                    )
                    .padding(
                        start = rowIndent,
                        end = if (showStopControl && trailingChevron) stopInset + TREE_STOP_SIZE + TREE_PAD_END else TREE_PAD_END,
                        top = TREE_PAD_Y,
                        bottom = TREE_PAD_Y,
                    ),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(TREE_MARK_GAP),
            ) {
                Box(
                    Modifier
                        .width(TREE_MARK_SIZE)
                        .height(TREE_FIRST_LINE_HEIGHT),
                    contentAlignment = Alignment.Center,
                ) {
                    SubagentTreeStatusDot(tone = row.tone, isWorkflow = row.isWorkflow, isSecretRequest = pending?.isSecret == true)
                }

                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = row.title,
                                    modifier = Modifier.weight(1f, fill = false),
                                    style = TrefoilType.rowTitle,
                                    color = c.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (pending != null) {
                                    SubagentPendingRequestBadge(
                                        request = pending,
                                        modifier = Modifier.testTag("agent-pending-request-${row.id}"),
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = row.statusLabel,
                                    style = if (pending != null) TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold) else TrefoilType.meta,
                                    color = toneColor,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                if (row.elapsed != null || (row.liveElapsed && row.startedAtMs != null)) {
                                    AgentElapsedText(row = row)
                                }
                                if (row.modelLine != null) {
                                    Text("·", style = TrefoilType.meta, color = c.muted, maxLines = 1, softWrap = false)
                                    if (row.driver.isNotBlank()) {
                                        ProviderMark(row.driver, null, Modifier.size(12.dp))
                                    }
                                    Text(
                                        text = row.modelLine,
                                        modifier = Modifier.weight(1f, fill = false),
                                        style = TrefoilType.meta,
                                        color = c.muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        if (openId != null && !trailingChevron) {
                            Icon(
                                imageVector = TfIcons.ChevronRight,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (pending != null) c.amber else c.muted,
                            )
                        }
                    }

                    if (row.detail != null) {
                        Text(
                            text = row.detail,
                            modifier = Modifier.padding(top = 2.dp),
                            style = TrefoilType.preview,
                            color = when {
                                row.tone == SubagentTone.Failed -> c.red
                                pending != null -> c.text.copy(alpha = 0.86f)
                                else -> c.muted
                            },
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (row.runsOn != null) {
                        Text(
                            text = tr("on ${row.runsOn}", "运行于 ${row.runsOn}"),
                            style = TrefoilType.meta,
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (trailingChevron) {
                Icon(
                    imageVector = TfIcons.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = TREE_PAD_END, top = TREE_PAD_Y).size(DIALOG_CHEVRON_SIZE),
                    tint = if (pending != null) c.amber else c.muted,
                )
            }
            // A sibling above the open target consumes its own taps, including while a stop is pending.
            if (showStopControl) {
                Box(Modifier.align(Alignment.TopEnd).padding(end = stopInset, top = 4.dp)) {
                    CompactAgentStopButton(
                        title = row.title,
                        stopping = row.stopping,
                        onStop = onRequestStop,
                    )
                }
            }
        }
    }
}

/**
 * Leaf composable that owns the 1Hz elapsed clock only for actively running agents,
 * using [rememberThreadWorkClock] (respects [LocalFixedClock] and stops ticking in background).
 */
@Composable
private fun AgentElapsedText(row: AgentRowUi) {
    val c = Tf.colors
    val text = if (row.liveElapsed && row.startedAtMs != null) {
        val now = rememberThreadWorkClock(true)
        (now - row.startedAtMs).coerceAtLeast(0L).takeIf { it > 0L }?.let(::formatSubagentDuration) ?: row.elapsed
    } else {
        row.elapsed
    }
    if (text != null) {
        Text("·", style = TrefoilType.meta, color = c.muted, maxLines = 1, softWrap = false)
        RollingNumericText(
            text = text,
            style = TrefoilType.meta.copy(fontFeatureSettings = "tnum"),
            color = c.muted,
        )
    }
}

@Composable
internal fun SubagentPendingRequestBadge(
    request: SubagentPendingRequest,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    Row(
        modifier
            .background(c.amber.copy(alpha = 0.16f), CircleShape)
            .border(0.75.dp, c.amber.copy(alpha = 0.5f), CircleShape)
            .padding(horizontal = 6.dp, vertical = 1.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (request.isSecret) {
            Icon(TfIcons.Lock, contentDescription = null, modifier = Modifier.size(10.dp), tint = c.amber)
        } else {
            Box(Modifier.size(5.dp).background(c.amber, CircleShape))
        }
        Text(
            text = subagentPendingRequestLabel(request.kind),
            style = TrefoilType.meta.copy(fontSize = 10.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold),
            color = c.amber,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun SubagentTreeStatusDot(tone: SubagentTone, isWorkflow: Boolean, isSecretRequest: Boolean = false) {
    val c = Tf.colors
    if (isSecretRequest && tone == SubagentTone.NeedsAttention) {
        Box(
            Modifier
                .size(16.dp)
                .background(c.amber.copy(alpha = 0.22f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = TfIcons.Lock,
                contentDescription = null,
                modifier = Modifier.size(10.dp),
                tint = c.amber,
            )
        }
        return
    }
    if (isWorkflow) {
        Icon(
            imageVector = TfIcons.Agents,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = when (tone) {
                SubagentTone.Working -> c.blue
                SubagentTone.NeedsAttention -> c.amber
                SubagentTone.Completed -> c.accent
                SubagentTone.Failed -> c.red
                SubagentTone.Stopped -> c.muted
            },
        )
        return
    }
    val dotColor = when (tone) {
        SubagentTone.Working -> c.blue
        SubagentTone.NeedsAttention -> c.amber
        SubagentTone.Completed -> c.accent
        SubagentTone.Failed -> c.red
        SubagentTone.Stopped -> c.muted.copy(alpha = 0.65f)
    }
    if (tone == SubagentTone.Working || tone == SubagentTone.NeedsAttention) {
        Box(
            Modifier
                .size(14.dp)
                .background(dotColor.copy(alpha = 0.24f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(dotColor, CircleShape),
            )
        }
    } else {
        Box(Modifier.size(7.dp).background(dotColor, CircleShape))
    }
}

/**
 * Independent circular stop control (>=40dp touch target) sitting beside the row content without
 * nesting inside the row's open-thread clickable. Shows a 28dp red circle + [TfIcons.Stop],
 * transitioning into a red [WorkingSpinner] while the stop request settles.
 */
@Composable
private fun CompactAgentStopButton(
    title: String,
    stopping: Boolean,
    onStop: () -> Unit,
) {
    val c = Tf.colors
    val label = if (stopping) tr("Stopping $title", "正在停止 $title") else tr("Stop $title", "停止 $title")
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(TREE_STOP_SIZE)
            .clip(CircleShape)
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .then(
                if (!stopping) {
                    Modifier
                        .focusRing(CircleShape)
                        .handPointer()
                        .clickable(role = Role.Button, onClickLabel = label, onClick = onStop)
                } else {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = {},
                    )
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(c.red.copy(alpha = if (stopping) 0.10f else 0.14f), CircleShape)
                .border(1.dp, c.red.copy(alpha = if (stopping) 0.24f else 0.36f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (stopping) {
                WorkingSpinner(size = 12.dp, color = c.red)
            } else {
                Icon(
                    imageVector = TfIcons.Stop,
                    contentDescription = null,
                    modifier = Modifier.size(11.dp),
                    tint = c.red,
                )
            }
        }
    }
}
