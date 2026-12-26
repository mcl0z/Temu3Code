/* Enhanced approval card, historical Q&A playback, and child-thread inline approvals
 * adapted from T3 Code mobile `PendingApprovalCard.tsx`, `QuestionAnswerHistory.tsx`, and `ChildThreadApprovals.tsx` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.AnsweredUserInput
import com.tajchert.trefoil.core.model.ApprovalOption
import com.tajchert.trefoil.core.model.ChildPendingApproval
import com.tajchert.trefoil.core.model.PushHooksApproval
import com.tajchert.trefoil.core.model.RuntimeRequest
import com.tajchert.trefoil.ui.adaptive.handPointer
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EnhancedApprovalCard(
    request: RuntimeRequest,
    enabled: Boolean,
    onRespond: (decision: String, feedback: String?) -> Unit,
    modifier: Modifier = Modifier,
    sectionTitle: String? = null,
    headerActionLabel: String? = null,
    onHeaderAction: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val border = if (LocalConversationLayout.current.wide && request.canApprove) {
        BorderStroke(1.5.dp, c.amber.copy(alpha = 0.45f))
    } else if (request.canApprove) {
        BorderStroke(1.dp, c.amber.copy(alpha = 0.45f))
    } else {
        BorderStroke(1.dp, c.line)
    }

    var feedbackOpen by remember(request.id) { mutableStateOf(false) }
    var feedbackText by remember(request.id) { mutableStateOf("") }
    var overrideExpanded by remember(request.id) { mutableStateOf(false) }

    val effectiveOptions = remember(request.id, request.options, isChineseLocale()) {
        if (request.options.isNotEmpty()) {
            request.options
        } else {
            listOf(
                ApprovalOption("accept", l10n("Allow once", "允许一次")),
                ApprovalOption("acceptForSession", l10n("Allow session", "本会话允许")),
                ApprovalOption("decline", l10n("Decline", "拒绝")),
            )
        }
    }
    val hasDeclineOption = remember(effectiveOptions) {
        effectiveOptions.any { it.decision == "decline" || it.decision == "cancel" }
    }
    val declineDecision = remember(effectiveOptions) {
        effectiveOptions.firstOrNull { it.decision == "decline" }?.decision
            ?: effectiveOptions.firstOrNull { it.decision == "cancel" }?.decision
            ?: "decline"
    }

    val icon = when (request.kind) {
        "command" -> TfIcons.Terminal
        "file-read", "file-change" -> TfIcons.File
        "mcp-elicitation" -> TfIcons.Globe
        else -> TfIcons.Shield
    }

    Surface(
        modifier = modifier.fillMaxWidth().testTag("approval-card:${request.id}"),
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        contentColor = c.text,
        border = border,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SectionLabel(sectionTitle ?: tr("Needs you", "需要处理"), dot = c.amber)
                if (headerActionLabel != null && onHeaderAction != null) {
                    Text(
                        text = headerActionLabel,
                        style = TrefoilType.meta.copy(color = c.accent, fontWeight = FontWeight.Medium),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onHeaderAction)
                            .handPointer()
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = c.amber)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(request.title, style = MaterialTheme.typography.titleSmall)
                    val subtitleParts = listOfNotNull(
                        request.appName?.takeIf { !it.equals(request.title, ignoreCase = true) },
                        request.kind.takeIf { it.isNotBlank() && !it.equals(request.title, ignoreCase = true) }?.let(::approvalKindLabel),
                    )
                    if (subtitleParts.isNotEmpty()) {
                        Text(
                            text = subtitleParts.joinToString(" · "),
                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (request.detail.isNotBlank()) {
                ApprovalDetailText(
                    request.detail,
                    if (request.questions.isEmpty()) TrefoilType.mono else MaterialTheme.typography.bodyMedium,
                    if (request.questions.isEmpty()) c.text else c.muted,
                    if (request.questions.isEmpty()) {
                        Modifier.fillMaxWidth().background(c.s2, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 8.dp)
                    } else Modifier,
                )
            }

            request.pushHooks?.let { hooks ->
                PushHooksPreviewBlock(hooks)
            }

            request.fullAccessOverride?.let { reason ->
                val note = when (reason) {
                    "ask_rule" -> tr(
                        "Paused by a configured ask rule even though this thread has full access.",
                        "尽管当前对话处于完全访问模式，但命中了询问安全规则，需要你手动确认。",
                    )
                    "provider_check" -> tr(
                        "The provider requested an explicit safety confirmation before running this action.",
                        "模型供应商在执行此操作前要求额外的安全确认。",
                    )
                    else -> tr(
                        "Explicit confirmation required despite full-access mode.",
                        "即使处于完全访问模式，此操作仍需你手动确认。",
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.amberSoft.copy(alpha = 0.55f))
                        .clickable { overrideExpanded = !overrideExpanded }
                        .handPointer()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(TfIcons.Alert, contentDescription = null, modifier = Modifier.size(14.dp), tint = c.amber)
                        Text(
                            text = tr("Why is this asking in Full access?", "为什么完全访问模式下仍需确认？"),
                            style = TrefoilType.meta.copy(color = c.amber, fontSize = 12.sp),
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (overrideExpanded) TfIcons.ChevronDown else TfIcons.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = c.amber,
                        )
                    }
                    val animationsOff = rememberAnimationsOff()
                    AnimatedVisibility(
                        visible = overrideExpanded,
                        enter = if (animationsOff) EnterTransition.None else fadeIn() + expandVertically(),
                        exit = if (animationsOff) ExitTransition.None else fadeOut() + shrinkVertically(),
                    ) {
                        Text(note, style = MaterialTheme.typography.bodySmall, color = c.text)
                    }
                }
            }

            if (!request.canApprove) {
                Text(
                    text = tr("This request is not supported here. Open another T3 client to respond.", "此处暂不支持此请求，请打开其他 T3 客户端进行响应。"),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                )
            } else {
                val warnings = effectiveOptions.mapNotNull { opt ->
                    opt.warning?.let { "${opt.label}: $it" }
                }
                if (warnings.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        warnings.forEach { warn ->
                            Text(warn, style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.amber)
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    effectiveOptions.forEachIndexed { index, option ->
                        val isPrimary = option.decision == "accept" || (index == 0 && option.decision != "decline" && option.decision != "cancel")
                        TfButton(
                            label = localizedApprovalOptionLabel(option),
                            onClick = { onRespond(option.decision, null) },
                            enabled = enabled,
                            primary = isPrimary,
                        )
                    }
                }

                if (hasDeclineOption) {
                    if (!feedbackOpen) {
                        Text(
                            text = tr("Decline with feedback…", "拒绝并附带说明…"),
                            style = TrefoilType.meta.copy(fontSize = 12.sp, color = c.muted),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = enabled) { feedbackOpen = true }
                                .handPointer(enabled)
                                .padding(vertical = 2.dp),
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = feedbackText,
                                onValueChange = { feedbackText = it },
                                enabled = enabled,
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = {
                                    Text(
                                        tr("Tell the agent what to do instead…", "告诉代理改用什么方式或拒绝原因…"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.muted,
                                    )
                                },
                                maxLines = 3,
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = c.accent,
                                    unfocusedBorderColor = c.line,
                                    focusedContainerColor = c.s2,
                                    unfocusedContainerColor = c.s2,
                                    focusedTextColor = c.text,
                                    unfocusedTextColor = c.text,
                                    cursorColor = c.accent,
                                ),
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TfButton(
                                    label = tr("Decline & send note", "拒绝并发送说明"),
                                    onClick = { onRespond(declineDecision, feedbackText.trim().takeIf { it.isNotEmpty() }) },
                                    enabled = enabled && feedbackText.isNotBlank(),
                                    primary = true,
                                )
                                TfButton(
                                    label = tr("Cancel", "取消"),
                                    onClick = { feedbackOpen = false; feedbackText = "" },
                                    enabled = enabled,
                                    primary = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PushHooksPreviewBlock(hooks: PushHooksApproval) {
    val c = Tf.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.s2, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        hooks.branch?.let { branch ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(TfIcons.Branch, contentDescription = null, modifier = Modifier.size(13.dp), tint = c.muted)
                Text(branch, style = TrefoilType.mono, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (hooks.files.isNotEmpty()) {
            Text(
                text = tr(
                    "${hooks.files.size} hook file(s): ${hooks.files.take(3).joinToString(", ")}${if (hooks.files.size > 3) "…" else ""}",
                    "${hooks.files.size} 个 Hook 文件：${hooks.files.take(3).joinToString("、")}${if (hooks.files.size > 3) "…" else ""}",
                ),
                style = TrefoilType.meta.copy(fontSize = 12.sp),
                color = c.muted,
            )
        }
        hooks.commands.forEach { cmd ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(cmd.name, style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = c.text)
                if (cmd.command.isNotBlank()) {
                    Text(cmd.command, style = TrefoilType.mono, color = c.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun approvalKindLabel(kind: String): String = when (kind) {
    "command" -> l10n("Command", "命令执行")
    "file-read" -> l10n("File read", "读取文件")
    "file-change" -> l10n("File change", "修改文件")
    "mcp-elicitation" -> l10n("MCP confirmation", "MCP 确认")
    "permission" -> l10n("Permission", "权限确认")
    else -> kind
}

private fun localizedApprovalOptionLabel(option: ApprovalOption): String = when (option.label.trim().lowercase()) {
    "allow", "allow once", "accept" -> l10n(option.label, "允许一次")
    "allow session", "allow for session", "allow for this session" -> l10n(option.label, "本会话允许")
    "allow always", "always allow" -> l10n(option.label, "始终允许")
    "decline", "deny" -> l10n(option.label, "拒绝")
    "cancel" -> l10n(option.label, "取消")
    else -> option.label
}

/**
 * Compact expandable timeline row for historical answered `user_input_request` items.
 */
@Composable
internal fun AnsweredUserInputRow(
    answered: AnsweredUserInput,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    var expanded by remember(answered.requestId) { mutableStateOf(false) }
    val summary = remember(answered, isChineseLocale()) {
        val first = answered.entries.firstOrNull()
        if (first == null) l10n("Answered", "已回答")
        else {
            val answerText = first.answers.joinToString(", ").ifBlank { l10n("Skipped", "已跳过") }
            if (answered.entries.size == 1) "${first.question} · $answerText"
            else l10n(
                "Answered ${answered.entries.size} questions · $answerText",
                "已回答 ${answered.entries.size} 个问题 · $answerText",
            )
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("answered-user-input:${answered.requestId}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded }
                .handPointer()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(TfIcons.Check, contentDescription = null, modifier = Modifier.size(14.dp), tint = c.green)
            Text(
                text = summary,
                modifier = Modifier.weight(1f),
                style = TrefoilType.meta,
                color = c.muted,
                maxLines = if (expanded) 4 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = if (expanded) TfIcons.ChevronDown else TfIcons.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = c.muted.copy(alpha = 0.7f),
            )
        }
        val animationsOff = rememberAnimationsOff()
        AnimatedVisibility(
            visible = expanded,
            enter = if (animationsOff) EnterTransition.None else fadeIn() + expandVertically(),
            exit = if (animationsOff) ExitTransition.None else fadeOut() + shrinkVertically(),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(start = 18.dp, top = 4.dp, bottom = 4.dp),
                shape = RoundedCornerShape(12.dp),
                color = c.s1,
                border = BorderStroke(1.dp, c.line),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    answered.entries.forEach { entry ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(entry.question, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = c.text)
                            Text(
                                text = entry.answers.joinToString(" · ").ifBlank { tr("Skipped", "已跳过") },
                                style = TrefoilType.meta,
                                color = c.accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Renders pending child/subagent approvals docked above the parent conversation composer,
 * matching T3 Code's `ChildThreadApprovals`.
 */
@Composable
internal fun ChildThreadApprovalsDock(
    approvals: List<ChildPendingApproval>,
    enabled: Boolean,
    onOpenThread: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (approvals.isEmpty()) return
    val extras = LocalConversationExtras.current
    val scope = rememberCoroutineScope()
    val busyKeys = remember { mutableStateMapOf<String, Boolean>() }
    val errorByKey = remember { mutableStateMapOf<String, String>() }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        approvals.forEach { entry ->
            val key = "${entry.threadId}:${entry.request.id}"
            val busy = busyKeys[key] == true
            val error = errorByKey[key]
            key(key) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    EnhancedApprovalCard(
                        request = entry.request,
                        enabled = enabled && !busy && extras.onRespondChildApproval != null,
                        sectionTitle = tr("Approval from ${entry.threadTitle}", "子代理审批 · ${entry.threadTitle}"),
                        headerActionLabel = if (onOpenThread != null) tr("Open agent", "查看子代理") else null,
                        onHeaderAction = onOpenThread?.let { open -> { open(entry.threadId) } },
                        onRespond = { decision, feedback ->
                            val handler = extras.onRespondChildApproval ?: return@EnhancedApprovalCard
                            if (busy) return@EnhancedApprovalCard
                            busyKeys[key] = true
                            errorByKey.remove(key)
                            scope.launch {
                                val res = handler(entry.threadId, entry.request.id, decision, feedback)
                                busyKeys.remove(key)
                                res.onFailure { failure ->
                                    errorByKey[key] = failure.message?.takeIf { it.isNotBlank() }
                                        ?: l10n("Failed to submit approval decision.", "提交子代理审批失败。")
                                }
                            }
                        },
                    )
                    if (error != null) {
                        Text(error, style = MaterialTheme.typography.bodySmall, color = Tf.colors.red, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                }
            }
        }
    }
}
