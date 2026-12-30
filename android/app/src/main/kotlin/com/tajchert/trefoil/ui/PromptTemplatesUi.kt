package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.PromptTemplate
import com.tajchert.trefoil.core.model.ThreadDraft
import com.tajchert.trefoil.core.model.defaultPromptTemplates
import com.tajchert.trefoil.core.model.renderPromptTemplate
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.shell.LocalImeHeightOverride
import java.util.UUID

/**
 * Shared immutable state & actions for Prompt Templates, provided once at app root
 * so Android and Desktop share the exact same UI and persistence reads happen once on startup.
 */
@Immutable
data class PromptTemplatesUi(
    val templates: List<PromptTemplate> = defaultPromptTemplates(chinese = true),
    val chipsVisible: Boolean = true,
    val onSetChipsVisible: (Boolean) -> Unit = {},
    val onSave: (PromptTemplate) -> Unit = {},
    val onDelete: (String) -> Unit = {},
    val onMove: (fromIndex: Int, toIndex: Int) -> Unit = { _, _ -> },
    val onResetDefaults: () -> Unit = {},
)

val LocalPromptTemplates = staticCompositionLocalOf { PromptTemplatesUi() }

/** Resolves `{{project}}` and `{{branch}}` context for the active thread or new-thread draft. */
internal fun resolveTemplateContext(state: ClientState, draft: ThreadDraft?): Pair<String?, String?> {
    if (draft != null) {
        val project = state.projects.firstOrNull { it.id == draft.projectId }?.title?.takeIf { it.isNotBlank() }
        return project to null
    }
    val thread = state.threads.firstOrNull { it.id == state.selectedThreadId }
    val project = thread?.projectId?.let { pid -> state.projects.firstOrNull { it.id == pid }?.title }?.takeIf { it.isNotBlank() }
    val branch = thread?.branch?.takeIf { it.isNotBlank() }
    return project to branch
}

/**
 * Isolated composer slot for prompt template chips (v0.29 Design 3).
 *
 * Performance budget:
 * - Returns immediately when input is non-empty or the software keyboard is open,
 *   so keystroke recompositions inside `ConversationComposer` never touch this LazyRow.
 * - Uses stable item keys (`template.id`) over the `@Immutable` [PromptTemplatesUi].
 */
@Composable
internal fun PromptTemplateChipsSlot(
    state: ClientState,
    draft: ThreadDraft?,
    fullText: String,
    hasAttachments: Boolean,
    waiting: Boolean,
    slashMenuVisible: Boolean,
    activeMentionTrigger: MentionTrigger?,
    onInsertText: (String) -> Unit,
    onSendImmediately: (String) -> Unit,
) {
    val templatesUi = LocalPromptTemplates.current
    var editorTarget by remember { mutableStateOf<PromptTemplate?>(null) }
    var editorOpen by remember { mutableStateOf(false) }

    // Keep the editor dialog mounted even when the software keyboard opens inside it.
    if (editorOpen) {
        PromptTemplateEditorDialog(
            initial = editorTarget,
            onDismiss = { editorOpen = false },
            onSave = { updated ->
                templatesUi.onSave(updated)
                editorOpen = false
            },
            onDelete = editorTarget?.let { existing ->
                {
                    templatesUi.onDelete(existing.id)
                    editorOpen = false
                }
            },
        )
    }

    if (!templatesUi.chipsVisible) return
    if (fullText.isNotEmpty() || hasAttachments || waiting || slashMenuVisible || activeMentionTrigger != null) return
    // A cached thread becomes writable after sync. Keep the same row in the first layout.
    val steadyWrite = rememberSteadyCanWrite(state)
    if (!steadyWrite && !conversationSyncing(state, isDraft = draft != null)) return

    val chipTemplates = remember(templatesUi.templates) {
        templatesUi.templates.filter { it.showInChips }
    }
    val latestState = rememberLatestClientState(state)
    val latestDraft by rememberUpdatedState(draft)
    val latestOnInsertText by rememberUpdatedState(onInsertText)
    val latestOnSendImmediately by rememberUpdatedState(onSendImmediately)
    val latestOnSetChipsVisible by rememberUpdatedState(templatesUi.onSetChipsVisible)
    val onOpenNew = remember {
        {
            editorTarget = null
            editorOpen = true
        }
    }
    val onHide = remember { { latestOnSetChipsVisible(false) } }
    val onEditTemplate = remember {
        { template: PromptTemplate ->
            editorTarget = template
            editorOpen = true
        }
    }
    val onClickTemplate = remember {
        { template: PromptTemplate ->
            if (!latestState.value.canWrite) return@remember
            val (project, branch) = resolveTemplateContext(latestState.value, latestDraft)
            val rendered = renderPromptTemplate(template.body, project, branch)
            if (template.sendImmediately && rendered.isNotBlank()) {
                latestOnSendImmediately(rendered)
            } else {
                latestOnInsertText(rendered)
            }
        }
    }

    val imeOverride = LocalImeHeightOverride.current
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val imeVisible by remember(imeOverride, imeInsets, density) {
        derivedStateOf {
            if (imeOverride != null) imeOverride > 0f else imeInsets.getBottom(density) > 0
        }
    }
    val reducedMotion = rememberAnimationsOff()
    val enterTransition = remember(reducedMotion) {
        if (reducedMotion) EnterTransition.None
        else fadeIn(TfMotion.EffectsFastSpring) + expandVertically(TfMotion.ComposerStageSizeSpring)
    }
    val exitTransition = remember(reducedMotion) {
        if (reducedMotion) ExitTransition.None
        else fadeOut(TfMotion.EffectsFastSpring) + shrinkVertically(TfMotion.ComposerStageSizeSpring)
    }

    AnimatedVisibility(
        visible = !imeVisible,
        enter = enterTransition,
        exit = exitTransition,
        label = "prompt-template-chips",
    ) {
        PromptTemplateChipsRow(
            chipTemplates = chipTemplates,
            canWrite = steadyWrite,
            onOpenNew = onOpenNew,
            onClickTemplate = onClickTemplate,
            onEditTemplate = onEditTemplate,
            onHide = onHide,
        )
    }
}

@Composable
private fun PromptTemplateChipsRow(
    chipTemplates: List<PromptTemplate>,
    canWrite: Boolean,
    onOpenNew: () -> Unit,
    onClickTemplate: (PromptTemplate) -> Unit,
    onEditTemplate: (PromptTemplate) -> Unit,
    onHide: () -> Unit,
) {
    val c = Tf.colors
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .testTag("prompt-template-chips-row"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "prompt-template-add") {
            val addLabel = tr("New prompt template", "新建快捷模板")
            Surface(
                onClick = onOpenNew,
                shape = CircleShape,
                color = c.s2,
                contentColor = c.text,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier
                    .size(34.dp)
                    .focusRing(CircleShape)
                    .handPointer()
                    .semantics { contentDescription = addLabel }
                    .testTag("prompt-template-add-chip"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(TfIcons.Plus, null, Modifier.size(16.dp), tint = c.muted)
                }
            }
        }

        items(chipTemplates, key = { it.id }) { template ->
            PromptTemplateChip(
                template = template,
                enabled = canWrite,
                onClick = { onClickTemplate(template) },
                onLongClick = { onEditTemplate(template) },
            )
        }

        item(key = "prompt-template-hide") {
            val hideLabel = tr("Hide quick commands", "隐藏快捷命令")
            Surface(
                onClick = onHide,
                shape = RoundedCornerShape(17.dp),
                color = Color.Transparent,
                contentColor = c.muted,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier
                    .height(34.dp)
                    .focusRing(RoundedCornerShape(17.dp))
                    .handPointer()
                    .semantics { contentDescription = hideLabel }
                    .testTag("prompt-template-hide-chip"),
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(TfIcons.EyeOff, null, Modifier.size(14.dp), tint = c.muted)
                    Text(
                        tr("Hide", "隐藏"),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PromptTemplateChip(
    template: PromptTemplate,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(17.dp)
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(c.s2)
            .border(BorderStroke(1.dp, c.line), shape)
            .focusRing(shape)
            .handPointer(enabled)
            .combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 12.dp)
            .testTag("prompt-template-chip:${template.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            template.title,
            style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
            color = if (enabled) c.text else c.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (template.sendImmediately) {
            Text(
                tr("Send", "直发"),
                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = if (enabled) c.green else c.muted,
                maxLines = 1,
            )
        }
    }
}

/**
 * Create / Edit dialog for a single [PromptTemplate] (v0.29 Design 3 middle panel).
 */
@Composable
internal fun PromptTemplateEditorDialog(
    initial: PromptTemplate?,
    onDismiss: () -> Unit,
    onSave: (PromptTemplate) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val c = Tf.colors
    var title by remember(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var body by remember(initial?.id) { mutableStateOf(initial?.body.orEmpty()) }
    var sendImmediately by remember(initial?.id) { mutableStateOf(initial?.sendImmediately ?: false) }
    var showInChips by remember(initial?.id) { mutableStateOf(initial?.showInChips ?: true) }
    var showInSlash by remember(initial?.id) { mutableStateOf(initial?.showInSlash ?: true) }

    val canSave = title.trim().isNotEmpty() && body.trim().isNotEmpty()
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.line,
        focusedTextColor = c.text,
        unfocusedTextColor = c.text,
        cursorColor = c.accent,
        focusedContainerColor = c.s1,
        unfocusedContainerColor = c.s1,
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = c.sheet,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
            modifier = Modifier.fillMaxWidth().testTag("prompt-template-editor-dialog"),
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        if (initial == null) tr("New template", "新建模板") else tr("Edit template", "编辑模板"),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = c.text,
                        modifier = Modifier.semantics { heading() },
                    )
                    TfIconButton(TfIcons.Close, tr("Close", "关闭"), onDismiss, Modifier.size(36.dp), iconSize = 18.dp, tint = c.muted)
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("Name", "名称"), style = TrefoilType.meta, color = c.muted)
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        placeholder = { Text(tr("e.g. Build Release", "例如：打 Release 包"), color = c.muted) },
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        tr("Prompt (supports {{project}} {{branch}})", "内容（支持 {{project}} {{branch}} 变量）"),
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        minLines = 4,
                        maxLines = 7,
                        placeholder = { Text(tr("Write the prompt template body…", "输入提示词模板内容…"), color = c.muted) },
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("On tap", "点击后"), style = TrefoilType.meta, color = c.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TemplateTogglePill(
                            label = tr("Insert in composer", "插入输入框"),
                            selected = !sendImmediately,
                            onClick = { sendImmediately = false },
                        )
                        TemplateTogglePill(
                            label = tr("Send immediately", "直接发送"),
                            selected = sendImmediately,
                            onClick = { sendImmediately = true },
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Show in", "显示位置"), style = TrefoilType.meta, color = c.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TemplateTogglePill(
                            label = tr("Chips bar", "胶囊栏"),
                            selected = showInChips,
                            onClick = { showInChips = !showInChips },
                        )
                        TemplateTogglePill(
                            label = tr("/ Slash menu", "/ 斜杠菜单"),
                            selected = showInSlash,
                            onClick = { showInSlash = !showInSlash },
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onDelete != null) {
                        OutlinedButton(
                            onClick = onDelete,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, c.red.copy(alpha = 0.4f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = c.red),
                        ) {
                            Text(tr("Delete", "删除"))
                        }
                    } else {
                        TextButton(onClick = onDismiss) {
                            Text(tr("Cancel", "取消"), color = c.muted)
                        }
                    }
                    Button(
                        onClick = {
                            if (!canSave) return@Button
                            onSave(
                                PromptTemplate(
                                    id = initial?.id ?: "tpl-${UUID.randomUUID().toString().take(8)}",
                                    title = title.trim(),
                                    body = body.trimEnd(),
                                    sendImmediately = sendImmediately,
                                    showInChips = showInChips,
                                    showInSlash = showInSlash,
                                ),
                            )
                        },
                        enabled = canSave,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.accent,
                            contentColor = c.onAccent,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(tr("Save", "保存"), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TemplateTogglePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(999.dp)
    Surface(
        onClick = onClick,
        shape = shape,
        color = if (selected) c.text else c.s2,
        contentColor = if (selected) c.bg else c.muted,
        border = if (selected) null else BorderStroke(1.dp, c.line),
        modifier = Modifier.focusRing(shape).handPointer(),
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            style = TrefoilType.meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
        )
    }
}

/**
 * Settings section for managing, reordering, creating, editing and resetting quick prompt templates.
 */
@Composable
internal fun PromptTemplatesSettingsContent() {
    val c = Tf.colors
    val templatesUi = LocalPromptTemplates.current
    val templates = templatesUi.templates
    var editorTarget by remember { mutableStateOf<PromptTemplate?>(null) }
    var editorOpen by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.s1,
            border = BorderStroke(1.dp, c.line),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        tr("Show quick command bar", "显示输入框快捷命令栏"),
                        style = TrefoilType.rowTitle.copy(fontSize = 14.sp),
                        color = c.text,
                    )
                    Text(
                        tr(
                            "Display template chips above the empty composer. Templates stay available via / even when hidden.",
                            "输入框为空时在上方显示快捷模板胶囊；隐藏后仍可在 / 斜杠菜单中使用。",
                        ),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                    )
                }
                Switch(
                    checked = templatesUi.chipsVisible,
                    onCheckedChange = templatesUi.onSetChipsVisible,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = c.onAccent,
                        checkedTrackColor = c.accent,
                    ),
                    modifier = Modifier.testTag("prompt-template-chips-visible-switch"),
                )
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                tr(
                    "Shown as chips when the composer is empty and under / templates. Supports {{project}} and {{branch}}.",
                    "输入框为空时显示为胶囊，也可通过 / 菜单触发。正文支持 {{project}} 与 {{branch}} 变量。",
                ),
                style = TrefoilType.meta,
                color = c.muted,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = templatesUi.onResetDefaults,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(tr("Reset", "恢复默认"), style = TrefoilType.meta)
                }
                Button(
                    onClick = {
                        editorTarget = null
                        editorOpen = true
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(TfIcons.Plus, null, Modifier.size(15.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(tr("New", "新建"), style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold), color = c.onAccent)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.s1,
            border = BorderStroke(1.dp, c.line),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (templates.isEmpty()) {
                Text(
                    tr("No templates yet. Tap New to add one or Reset to restore built-ins.", "暂无快捷模板。点击「新建」添加或「恢复默认」还原内置模板。"),
                    Modifier.padding(16.dp),
                    style = TrefoilType.meta,
                    color = c.muted,
                )
            } else {
                Column(Modifier.fillMaxWidth()) {
                    templates.forEachIndexed { index, tpl ->
                        if (index > 0) HorizontalDivider(color = c.line.copy(alpha = 0.7f))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        tpl.title,
                                        style = TrefoilType.rowTitle.copy(fontSize = 14.sp),
                                        color = c.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (tpl.sendImmediately) {
                                        TemplateMiniBadge(tr("Send", "直发"), c.green.copy(alpha = 0.16f), c.green)
                                    } else {
                                        TemplateMiniBadge(tr("Insert", "插入"), c.s2, c.muted)
                                    }
                                    if (tpl.showInChips) {
                                        TemplateMiniBadge(tr("Chips", "胶囊"), c.s2, c.muted)
                                    }
                                    if (tpl.showInSlash) {
                                        TemplateMiniBadge("/", c.s2, c.muted)
                                    }
                                }
                                Text(
                                    tpl.body.replace('\n', ' '),
                                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                                    color = c.muted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TfIconButton(
                                    TfIcons.ArrowUp,
                                    tr("Move up", "上移"),
                                    { templatesUi.onMove(index, index - 1) },
                                    Modifier.size(34.dp),
                                    enabled = index > 0,
                                    iconSize = 16.dp,
                                    tint = if (index > 0) c.muted else c.muted.copy(alpha = 0.3f),
                                )
                                TfIconButton(
                                    TfIcons.ArrowDown,
                                    tr("Move down", "下移"),
                                    { templatesUi.onMove(index, index + 1) },
                                    Modifier.size(34.dp),
                                    enabled = index < templates.lastIndex,
                                    iconSize = 16.dp,
                                    tint = if (index < templates.lastIndex) c.muted else c.muted.copy(alpha = 0.3f),
                                )
                                TfIconButton(
                                    TfIcons.Edit,
                                    tr("Edit template", "编辑模板"),
                                    {
                                        editorTarget = tpl
                                        editorOpen = true
                                    },
                                    Modifier.size(34.dp),
                                    iconSize = 16.dp,
                                    tint = c.text,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (editorOpen) {
        PromptTemplateEditorDialog(
            initial = editorTarget,
            onDismiss = { editorOpen = false },
            onSave = { updated ->
                templatesUi.onSave(updated)
                editorOpen = false
            },
            onDelete = editorTarget?.let { existing ->
                {
                    templatesUi.onDelete(existing.id)
                    editorOpen = false
                }
            },
        )
    }
}

@Composable
private fun TemplateMiniBadge(label: String, bg: Color, fg: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(label, style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium), color = fg)
    }
}
