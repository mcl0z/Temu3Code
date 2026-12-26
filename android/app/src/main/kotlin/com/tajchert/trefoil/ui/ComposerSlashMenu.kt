/* Slash command menu logic adapted from T3 Code ThreadRouteView (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.zoomedWindowSizeDp
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import kotlinx.coroutines.delay

private const val WORKSPACE_COMMAND_SNAPSHOT_TTL_MS = 5 * 60_000L
private val WORKSPACE_COMMAND_PENDING_RETRY_MS = longArrayOf(2_500L, 5_000L, 8_000L)

/** Resolves the active provider instanceId for composer slash commands & workspace probes. */
internal fun activeSlashProviderInstanceId(state: ClientState, draft: ThreadDraft?): String? =
    (if (draft != null) draft.model.instanceId else state.selectedModel?.instanceId)
        ?: state.defaultModelSelection?.instanceId
        ?: state.models.firstOrNull()?.instanceId

/** Resolves the active working directory (thread worktree if present, otherwise project path). */
internal fun activeWorkspaceCwd(state: ClientState, draft: ThreadDraft?): String {
    if (draft != null) {
        return state.projects.firstOrNull { it.id == draft.projectId }?.path.orEmpty()
    }
    val thread = state.threads.firstOrNull { it.id == state.selectedThreadId }
    val worktree = thread?.worktreePath?.trim().orEmpty()
    if (worktree.isNotEmpty()) return worktree
    val pid = thread?.projectId ?: return ""
    return state.projects.firstOrNull { it.id == pid }?.path.orEmpty()
}

/** Human-readable harness/provider label shown on provider slash-command badges (e.g. "OpenCode"). */
internal fun activeSlashProviderLabel(state: ClientState, instanceId: String?): String? {
    val id = instanceId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val provider = state.providers.firstOrNull { it.instanceId == id } ?: return null
    return provider.displayName?.trim()?.takeIf { it.isNotEmpty() }
        ?: provider.driver.trim().takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }
}

/**
 * Keeps the active provider's per-cwd slash commands and skills fresh via on-demand
 * `server.refreshProviders({ instanceId, cwd, workspaceSnapshotsOnDemand: true })`.
 * Returns true while a scan is in flight or the server reports `slashCommandsPending`.
 */
@Composable
internal fun rememberProviderWorkspaceCommands(
    state: ClientState,
    instanceId: String?,
    cwd: String,
    slashMenuOpen: Boolean,
): Boolean {
    val extras = LocalConversationExtras.current
    val fetcher = extras.onRefreshProviderWorkspaceCommands
    val cleanId = instanceId?.trim().orEmpty()
    val cleanCwd = cwd.trim()
    val envId = state.environment?.id
    val connected = state.connection == ConnectionStatus.Connected
    val catalog = state.providerCommands[cleanId]
    val snapshot = catalog?.snapshotFor(cleanCwd)
    val rescannedAt = catalog?.workspaceRescannedAt
    var scanning by remember(envId, cleanId, cleanCwd) { mutableStateOf(false) }

    LaunchedEffect(connected, envId, cleanId, cleanCwd, rescannedAt, slashMenuOpen, fetcher != null) {
        if (!slashMenuOpen || !connected || fetcher == null || cleanId.isEmpty() || cleanCwd.isEmpty()) {
            scanning = false
            return@LaunchedEffect
        }
        val now = System.currentTimeMillis()
        val existing = state.providerCommands[cleanId]?.snapshotFor(cleanCwd)
        val isFresh = existing != null &&
            !existing.slashCommandsPending &&
            existing.fetchedAtMillis > 0L &&
            (now - existing.fetchedAtMillis) < WORKSPACE_COMMAND_SNAPSHOT_TTL_MS
        if (isFresh) {
            scanning = false
            return@LaunchedEffect
        }
        scanning = true
        try {
            var latest = fetcher(cleanId, cleanCwd, false).getOrNull()
            var attempt = 0
            while (latest?.slashCommandsPending == true && attempt < WORKSPACE_COMMAND_PENDING_RETRY_MS.size) {
                delay(WORKSPACE_COMMAND_PENDING_RETRY_MS[attempt])
                attempt++
                latest = fetcher(cleanId, cleanCwd, false).getOrNull()
            }
        } finally {
            scanning = false
        }
    }
    return scanning || (snapshot?.slashCommandsPending == true)
}

/** An active `/` command token at the cursor in the composer text field. */
internal data class SlashTrigger(
    val rangeStart: Int,
    val rangeEnd: Int,
    val query: String,
)

internal sealed interface SlashMenuAction {
    data object OpenModelPicker : SlashMenuAction
    data object ArmFreshSession : SlashMenuAction
    data class InsertText(val replacement: String) : SlashMenuAction
    data class ApplyTemplate(val template: PromptTemplate, val renderedText: String) : SlashMenuAction
}

internal enum class SlashMenuCategory(val order: Int) {
    BuiltIn(0),
    Provider(1),
    Skill(2),
    Template(3);

    val badge: String
        get() = when (this) {
            BuiltIn -> l10n("Built-in", "内置")
            Provider -> l10n("Command", "命令")
            Skill -> l10n("Skill", "技能")
            Template -> l10n("Template", "模板")
        }
}

internal data class SlashMenuItem(
    val id: String,
    val category: SlashMenuCategory,
    val matchName: String,
    val label: String,
    val description: String,
    val action: SlashMenuAction,
    val badgeLabel: String? = null,
    val inputHint: String? = null,
)

/**
 * Detects a `/` trigger ending at [cursor] (like T3 Code's composer slash menu).
 * Ignores file paths containing additional slashes (e.g. `/Users/me/file`).
 */
internal fun detectSlashTrigger(text: String, cursor: Int): SlashTrigger? {
    if (cursor !in 1..text.length) return null
    var start = cursor
    while (start > 0 && !text[start - 1].isWhitespace()) start--
    if (start >= cursor || text[start] != '/') return null
    val query = text.substring(start + 1, cursor)
    if ('/' in query) return null
    // Avoid firing in the middle of a token that continues with non-whitespace after cursor.
    if (cursor < text.length && !text[cursor].isWhitespace()) return null
    return SlashTrigger(rangeStart = start, rangeEnd = cursor, query = query)
}

/** Replaces the active [trigger] range with [replacement] and places the caret right after it. */
internal fun applySlashMenuSelection(value: TextFieldValue, trigger: SlashTrigger, replacement: String): TextFieldValue {
    val start = trigger.rangeStart.coerceIn(0, value.text.length)
    val end = trigger.rangeEnd.coerceIn(start, value.text.length)
    // Avoid duplicating a trailing space when one already follows the replaced token.
    val effectiveEnd = if (replacement.endsWith(' ') && end < value.text.length && value.text[end] == ' ') end + 1 else end
    val nextText = value.text.replaceRange(start, effectiveEnd, replacement)
    val nextCursor = start + replacement.length
    return TextFieldValue(nextText, TextRange(nextCursor))
}

/** Isolated helper so `ConversationComposer` doesn't widen its remember/DFA graph for prompt templates. */
@Composable
internal fun rememberComposerSlashItems(
    slashTrigger: SlashTrigger?,
    state: ClientState,
    draft: ThreadDraft?,
    hasAttachments: Boolean,
    cwd: String,
): List<SlashMenuItem> {
    val templates = LocalPromptTemplates.current.templates
    val canFork = !hasAttachments && forkAvailable(state, draft != null)
    return remember(
        slashTrigger,
        state.providerCommands,
        state.providers,
        state.selectedModel,
        state.defaultModelSelection,
        state.models,
        state.sideChatsSupported,
        state.threads,
        state.selectedThreadId,
        state.messages,
        state.canWrite,
        canFork,
        draft,
        hasAttachments,
        cwd,
        templates,
    ) {
        if (slashTrigger == null) emptyList()
        else buildSlashMenuItems(slashTrigger, state, draft, hasAttachments = hasAttachments, cwd = cwd, templates = templates)
    }
}

/** Handles selecting a [SlashMenuAction.ApplyTemplate] item outside `ConversationComposer`. */
internal fun handleSlashTemplateAction(
    value: TextFieldValue,
    trigger: SlashTrigger,
    action: SlashMenuAction.ApplyTemplate,
    onEdited: (TextFieldValue) -> Unit,
    onSendDirect: (String) -> Unit,
) {
    if (action.template.sendImmediately && trigger.rangeStart == 0 && action.renderedText.isNotBlank()) {
        onEdited(applySlashMenuSelection(value, trigger, ""))
        onSendDirect(action.renderedText)
    } else {
        onEdited(applySlashMenuSelection(value, trigger, action.renderedText))
    }
}

/**
 * Builds and ranks slash command candidates for [trigger], matching T3 Code's built-in commands,
 * active provider `slashCommands`, and enabled user-invocable `skills`.
 */
internal fun buildSlashMenuItems(
    trigger: SlashTrigger,
    state: ClientState,
    draft: ThreadDraft?,
    hasAttachments: Boolean = false,
    cwd: String? = null,
    templates: List<PromptTemplate> = emptyList(),
): List<SlashMenuItem> {
    val atStart = trigger.rangeStart == 0
    val isDraft = draft != null
    val activeInstanceId = activeSlashProviderInstanceId(state, draft)
    val resolvedCwd = cwd?.takeIf { it.isNotBlank() } ?: activeWorkspaceCwd(state, draft).takeIf { it.isNotBlank() }
    val catalog = activeInstanceId?.let { state.providerCommands[it] } ?: ProviderCommandCatalog()
    val providerLabel = activeSlashProviderLabel(state, activeInstanceId)
    val resolvedSkills = catalog.skillsFor(resolvedCwd).filter { it.userInvocable }
    val visibleSkillNames = resolvedSkills.mapTo(mutableSetOf()) { it.name.trim().lowercase() }
    val resolvedSlashCommands = catalog.slashCommandsFor(resolvedCwd)

    val canClear = !isDraft && state.messages.isNotEmpty()
    val hasCompactableConversation = !isDraft && state.messages.isNotEmpty()
    val canFork = !hasAttachments && forkAvailable(state, isDraft)
    val items = mutableListOf<SlashMenuItem>()
    items += SlashMenuItem(
        id = "slash:model",
        category = SlashMenuCategory.BuiltIn,
        matchName = "model",
        label = "/model",
        description = l10n("Switch response model for this thread", "切换当前对话的回复模型"),
        action = SlashMenuAction.OpenModelPicker,
    )
    if (atStart && canClear) {
        items += SlashMenuItem(
            id = "slash:clear",
            category = SlashMenuCategory.BuiltIn,
            matchName = "clear",
            label = "/clear",
            description = l10n("Start a fresh session on your next message", "下一条消息将开启全新上下文会话"),
            action = SlashMenuAction.ArmFreshSession,
        )
    }
    if (atStart && !hasAttachments && sideChatsAvailable(state, isDraft)) {
        items += SlashMenuItem(
            id = "slash:side",
            category = SlashMenuCategory.BuiltIn,
            matchName = "side",
            label = "/side",
            description = l10n("Ask a side question in a new side chat", "在新的旁支对话中提问"),
            action = SlashMenuAction.InsertText("/side "),
        )
        items += SlashMenuItem(
            id = "slash:btw",
            category = SlashMenuCategory.BuiltIn,
            matchName = "btw",
            label = "/btw",
            description = l10n("Same as /side", "同 /side"),
            action = SlashMenuAction.InsertText("/btw "),
        )
    }
    if (atStart && canFork) {
        items += SlashMenuItem(
            id = "slash:fork",
            category = SlashMenuCategory.BuiltIn,
            matchName = "fork",
            label = "/fork",
            description = l10n("Fork from the last response", "从上一条回复分叉新对话"),
            action = SlashMenuAction.InsertText("/fork"),
        )
    }
    if (atStart) {
        val reserved = buildSet {
            add("model")
            add("side")
            add("btw")
            if (canClear) add("clear")
            if (canFork) add("fork")
        }
        val seen = mutableSetOf<String>()
        resolvedSlashCommands.forEach { cmd ->
            val key = cmd.name.lowercase()
            if (key in reserved || key in visibleSkillNames || !seen.add(key)) return@forEach
            if (key == "compact" && !hasCompactableConversation) return@forEach
            items += SlashMenuItem(
                id = "provider-slash-command:${activeInstanceId.orEmpty()}:${cmd.name}",
                category = SlashMenuCategory.Provider,
                matchName = cmd.name,
                label = "/${cmd.name}",
                description = cmd.description ?: cmd.inputHint ?: l10n("Run provider command", "运行提供方命令"),
                action = SlashMenuAction.InsertText("/${cmd.name} "),
                badgeLabel = providerLabel,
                inputHint = cmd.inputHint?.takeIf { it != cmd.description },
            )
        }
    }
    resolvedSkills.forEach { skill ->
        items += SlashMenuItem(
            id = "skill:${activeInstanceId.orEmpty()}:${skill.name}",
            category = SlashMenuCategory.Skill,
            matchName = skill.name,
            label = "/skill:${skill.name}",
            description = skill.shortDescription ?: skill.description ?: skill.scope?.let { l10n("$it skill", "$it 技能") } ?: l10n("Run provider skill", "运行提供方技能"),
            action = SlashMenuAction.InsertText("$${skill.name} "),
        )
    }
    if (templates.isNotEmpty()) {
        val (projectName, branchName) = resolveTemplateContext(state, draft)
        templates.filter { it.showInSlash }.forEach { tpl ->
            val rendered = renderPromptTemplate(tpl.body, projectName, branchName)
            val preview = rendered.replace('\n', ' ').trim().take(72)
            items += SlashMenuItem(
                id = "template:${tpl.id}",
                category = SlashMenuCategory.Template,
                matchName = tpl.title,
                label = "/${tpl.title}",
                description = preview,
                action = SlashMenuAction.ApplyTemplate(tpl, rendered),
                badgeLabel = if (tpl.sendImmediately) l10n("Template · Send", "模板 · 直发") else null,
            )
        }
    }

    val typed = trigger.query.trim().trimStart('/').lowercase()
    val query = foldSearchText(typed)
    if (query.isEmpty()) return items
    return items.mapNotNull { item ->
        slashItemScore(item, typed, query)?.let { score -> item to score }
    }.sortedWith(compareBy<Pair<SlashMenuItem, Int>>({ it.second }, { it.first.category.order }, { it.first.matchName.lowercase() }))
        .map { it.first }
}

private fun slashItemScore(item: SlashMenuItem, typed: String, query: String): Int? {
    if (item.category == SlashMenuCategory.Skill) {
        if (query == "skill") return 0
        val skillTyped = typed.removePrefix("skill:")
        val skillQuery = foldSearchText(skillTyped)
        if (skillQuery.isEmpty()) return 0
        val exact = if (isExactName(item.matchName, skillTyped)) 0 else 1
        val nameScore = matchTextScore(foldSearchText(item.matchName), skillQuery, exact = exact, prefix = 2, boundary = 4, includes = 6)
        val descScore = matchTextScore(foldSearchText(item.description), skillQuery, exact = 20, prefix = 22, boundary = 24, includes = 26)
        val best = listOfNotNull(nameScore, descScore).minOrNull()
        if (best != null) return best
        return if ("skill".startsWith(query)) 100 else null
    }
    val exact = if (isExactName(item.matchName, typed)) 0 else 1
    val nameScore = matchTextScore(foldSearchText(item.matchName), query, exact = exact, prefix = 2, boundary = 4, includes = 6)
    val descScore = matchTextScore(foldSearchText(item.description), query, exact = 20, prefix = 22, boundary = 24, includes = 26)
    return listOfNotNull(nameScore, descScore).minOrNull()
}

private fun matchTextScore(value: String, query: String, exact: Int, prefix: Int, boundary: Int, includes: Int): Int? {
    if (value == query) return exact
    if (value.startsWith(query)) return prefix
    val idx = value.indexOf(query)
    if (idx < 0) return null
    val atBoundary = idx > 0 && value[idx - 1] in setOf('-', '_', '/', ' ')
    return if (atBoundary) boundary else includes
}

private val SLASH_MENU_MAX_HEIGHT = 220.dp

@Composable
internal fun SlashCommandMenu(
    items: List<SlashMenuItem>,
    onSelect: (SlashMenuItem) -> Unit,
    selectedIndex: Int = 0,
    onHoverIndex: ((Int) -> Unit)? = null,
    loading: Boolean = false,
    providerLabel: String? = null,
    onFork: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    if (onDismiss != null) {
        PlatformBackHandler(enabled = true) { onDismiss() }
    }
    val c = Tf.colors
    val density = LocalDensity.current
    val imeBottomDp = with(density) { WindowInsets.ime.getBottom(this).toDp() }
    val availableHeight = (zoomedWindowSizeDp().height - imeBottomDp).coerceAtLeast(0.dp)
    val maxMenuHeight = (availableHeight - 150.dp).coerceIn(96.dp, 250.dp)
    val shape = RoundedCornerShape(16.dp)
    val listState = rememberLazyListState()
    val safeSelected = if (items.isEmpty()) -1 else selectedIndex.coerceIn(0, items.lastIndex)
    LaunchedEffect(safeSelected, items.size) {
        if (safeSelected < 0) return@LaunchedEffect
        val info = listState.layoutInfo
        val isFullyVisible = info.visibleItemsInfo.any {
            it.index == safeSelected &&
                it.offset >= info.viewportStartOffset &&
                it.offset + it.size <= info.viewportEndOffset
        }
        if (!isFullyVisible) {
            listState.animateScrollToItem(safeSelected)
        }
    }
    Surface(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .testTag("slash-command-menu"),
        shape = shape,
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
        shadowElevation = 4.dp,
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (loading) {
                Md3WavyLinearProgressIndicator(
                    Modifier.fillMaxWidth(),
                    color = c.accent,
                    trackColor = c.s2,
                    height = 4.dp,
                )
            }
            if (items.isEmpty()) {
                val emptyText = if (loading) {
                    val label = providerLabel?.takeIf { it.isNotBlank() }
                    if (label != null) tr("Loading $label commands & skills…", "正在加载 $label 命令与技能…")
                    else tr("Loading commands & skills…", "正在加载命令与技能…")
                } else {
                    tr("No matching command.", "没有匹配的命令。")
                }
                Text(
                    emptyText,
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp).testTag("slash-command-empty"),
                    style = TrefoilType.meta,
                    color = c.muted,
                )
            } else {
                if (loading) {
                    val label = providerLabel?.takeIf { it.isNotBlank() }
                    val hint = if (label != null) {
                        tr("Discovering $label commands…", "正在加载 $label 专属命令…")
                    } else {
                        tr("Discovering workspace commands…", "正在加载工作区专属命令…")
                    }
                    Text(
                        hint,
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = TrefoilType.meta.copy(fontSize = 11.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxMenuHeight),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                        val selected = index == safeSelected
                        val rowShape = RoundedCornerShape(10.dp)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                                .clip(rowShape)
                                .background(if (selected) c.s2 else Color.Transparent)
                                .heightIn(min = 44.dp)
                                .then(
                                    if (onHoverIndex != null) {
                                        Modifier.pointerInput(index, onHoverIndex) {
                                            awaitPointerEventScope {
                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    if (event.type == PointerEventType.Enter) {
                                                        onHoverIndex(index)
                                                    }
                                                }
                                            }
                                        }
                                    } else Modifier,
                                )
                                .focusRing(rowShape)
                                .handPointer()
                                .clickable(role = Role.Button, onClick = {
                                    if (item.id == "slash:fork" && onFork != null) onFork() else onSelect(item)
                                })
                                .padding(start = 6.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
                                .testTag("slash-command-item:${item.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier
                                    .width(2.5.dp)
                                    .height(20.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (selected) c.accent else Color.Transparent),
                            )
                            Icon(
                                slashItemIcon(item),
                                null,
                                Modifier.size(16.dp),
                                tint = when {
                                    selected -> c.accent
                                    item.category == SlashMenuCategory.Skill -> c.accent
                                    item.category == SlashMenuCategory.Template -> c.green
                                    else -> c.muted
                                },
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        item.label,
                                        style = TrefoilType.mono.copy(fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                                        color = c.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val hint = item.inputHint
                                    if (!hint.isNullOrBlank()) {
                                        Text(
                                            hint,
                                            style = TrefoilType.meta.copy(fontSize = 11.sp),
                                            color = c.muted.copy(alpha = 0.8f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                    }
                                }
                                if (item.description.isNotBlank()) {
                                    Text(
                                        item.description,
                                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                                        color = c.muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Text(
                                item.badgeLabel ?: item.category.badge,
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) c.s3 else c.s2)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                style = TrefoilType.meta.copy(fontSize = 11.sp),
                                color = c.muted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun slashItemIcon(item: SlashMenuItem): ImageVector = when {
    item.id == "slash:model" -> TfIcons.Sparkle
    item.id == "slash:clear" -> TfIcons.Refresh
    item.id == "slash:fork" -> TfIcons.Fork
    item.id == "slash:side" || item.id == "slash:btw" -> TfIcons.Agents
    item.category == SlashMenuCategory.Skill -> TfIcons.Bolt
    item.category == SlashMenuCategory.Template -> TfIcons.Quote
    else -> TfIcons.Terminal
}
