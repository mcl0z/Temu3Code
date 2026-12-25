/* Link request and agent feedback request cards adapted from T3 Code mobile `LinkRequestCard.tsx` and `FeedbackRequestCard.tsx` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch

private fun String.trimEdge(): String = trim { it.isWhitespace() || it == '\uFEFF' }

private data class LinkAccessChoice(
    val wire: String,
    val labelEn: String,
    val labelZh: String,
    val descEn: String,
    val descZh: String,
)

private val LINK_ACCESS_CHOICES = listOf(
    LinkAccessChoice("read-only", "Read only", "只读", "Read projects and threads only.", "仅可读取项目和对话，不可修改或执行。"),
    LinkAccessChoice("approval-required", "Supervised", "审批模式", "Ask before commands and edits.", "执行命令与修改文件前需人工审批。"),
    LinkAccessChoice("auto-accept-edits", "Auto-accept edits", "自动通过编辑", "Auto-approve edits, ask for other actions.", "自动允许文件编辑，其他操作需审批。"),
    LinkAccessChoice("auto", "Auto", "自动", "Routine actions run automatically.", "常规操作自动放行，高风险操作仍询问。"),
    LinkAccessChoice("full-access", "Full access", "完全访问", "Allow commands and edits without prompts.", "无需确认即可执行命令和编辑。"),
)

private fun linkAccessLabel(wire: String?): String {
    val choice = LINK_ACCESS_CHOICES.firstOrNull { it.wire == wire }
    return if (choice != null) l10n(choice.labelEn, choice.labelZh) else wire.orEmpty()
}

@Composable
internal fun LinkRequestCard(
    request: LinkRequest,
    readOnly: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    if (request.actionable) {
        PendingLinkRequestCard(request = request, readOnly = readOnly, modifier = modifier)
        return
    }
    val target = request.linkedLabel ?: request.label ?: request.url ?: tr("machine", "设备")
    val (icon, tint, label) = when (request.status) {
        LinkRequestStatus.Pending -> Triple(TfIcons.Lock, c.muted, tr("Link $target · Waiting in original thread", "关联 $target · 等待在原对话中处理"))
        LinkRequestStatus.Linked -> {
            val accessSuffix = request.linkedAccess?.let { " (${linkAccessLabel(it)})" }.orEmpty()
            Triple(TfIcons.Check, c.green, tr("Linked $target$accessSuffix", "已关联 $target$accessSuffix"))
        }
        LinkRequestStatus.Declined -> Triple(TfIcons.Close, c.muted, tr("Link $target · Declined", "关联 $target · 已拒绝"))
        LinkRequestStatus.Cancelled -> Triple(TfIcons.Close, c.muted, tr("Link $target · Request ended", "关联 $target · 请求已结束"))
        LinkRequestStatus.Failed -> Triple(
            TfIcons.Alert,
            c.red,
            tr("Link $target failed${request.failure?.let { ": $it" }.orEmpty()}", "关联 $target 失败${request.failure?.let { "：$it" }.orEmpty()}"),
        )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .testTag("link-request:${request.itemId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = tint)
        Text(label, modifier = Modifier.weight(1f), style = TrefoilType.meta, color = if (request.status == LinkRequestStatus.Failed) c.red else c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PendingLinkRequestCard(
    request: LinkRequest,
    readOnly: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val extras = LocalConversationExtras.current
    val activeThreadId = LocalActiveThreadId.current
    val scope = rememberCoroutineScope()

    var expanded by remember(request.itemId, request.threadId) { mutableStateOf(false) }
    var address by remember(request.itemId, request.threadId) { mutableStateOf(request.url.orEmpty()) }
    var labelInput by remember(request.itemId, request.threadId) { mutableStateOf(request.label ?: request.hint.orEmpty()) }
    var selectedAccess by remember(request.itemId, request.threadId) {
        mutableStateOf(
            LINK_ACCESS_CHOICES.firstOrNull { it.wire == request.requestedAccess }?.wire ?: "approval-required",
        )
    }
    // Pairing code lives in memory only, never persisted.
    var pairingCode by remember(request.itemId, request.threadId) { mutableStateOf("") }
    var showCode by remember(request.itemId, request.threadId) { mutableStateOf(false) }
    PlatformForegroundEffect(request.itemId, request.threadId) {
        try {
            awaitCancellation()
        } finally {
            showCode = false
        }
    }
    var submitting by remember(request.itemId, request.threadId) { mutableStateOf(false) }
    var submitted by remember(request.itemId, request.threadId) { mutableStateOf(false) }
    var error by remember(request.itemId, request.threadId) { mutableStateOf<String?>(null) }
    val busy = submitting || submitted

    val sameThread = activeThreadId == null || activeThreadId == request.threadId
    val canAnswer = !readOnly && sameThread && extras.onAnswerLinkRequest != null
    val fallbackError = tr("Could not answer the link request. Try again.", "无法提交关联请求，请重试。")
    val threadChangedError = tr("Open the original thread to answer this link request.", "请回到原对话后再处理此关联请求。")
    val titleTarget = request.url ?: request.label ?: request.hint

    fun submit(answer: LinkRequestAnswer) {
        val handler = extras.onAnswerLinkRequest ?: return
        if (submitting || submitted || !canAnswer) return
        if (activeThreadId != null && activeThreadId != request.threadId) {
            error = threadChangedError
            return
        }
        submitting = true
        error = null
        val savedCode = pairingCode
        if (answer is LinkRequestAnswer.Link) pairingCode = ""
        scope.launch {
            try {
                val res = handler(request.threadId, request.itemId, answer)
                if (res.isSuccess) {
                    submitted = true
                } else {
                    if (answer is LinkRequestAnswer.Link && pairingCode.isEmpty()) pairingCode = savedCode
                    error = res.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: fallbackError
                }
            } catch (e: CancellationException) {
                if (answer is LinkRequestAnswer.Link && pairingCode.isEmpty()) pairingCode = savedCode
                throw e
            } catch (t: Throwable) {
                if (answer is LinkRequestAnswer.Link && pairingCode.isEmpty()) pairingCode = savedCode
                error = t.message?.takeIf { it.isNotBlank() } ?: fallbackError
            } finally {
                submitting = false
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth().testTag("link-request:${request.itemId}"),
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.amber.copy(alpha = 0.55f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel(tr("Link environment", "关联环境请求"), dot = c.amber)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (titleTarget.isNullOrBlank()) {
                        tr("Link a machine to this environment", "将另一台设备关联到当前环境")
                    } else {
                        tr("Link $titleTarget to this environment", "将 $titleTarget 关联到当前环境")
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                if (request.reason.isNotBlank()) {
                    Text(request.reason, style = MaterialTheme.typography.bodySmall, color = c.muted)
                }
            }

            if (!canAnswer) {
                Text(
                    if (!sameThread) {
                        threadChangedError
                    } else {
                        tr("Only a connected session with write access can answer this.", "需要保持具备写权限的连接才能处理此请求。")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                )
            } else {
                AnimatedVisibility(visible = expanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it; if (error != null) error = null },
                            enabled = !busy,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(tr("Target URL", "目标环境地址")) },
                            placeholder = { Text("https://host:port", color = c.muted.copy(alpha = 0.7f)) },
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = c.accent, unfocusedBorderColor = c.line,
                                focusedContainerColor = c.s2, unfocusedContainerColor = c.s2,
                                focusedTextColor = c.text, unfocusedTextColor = c.text, cursorColor = c.accent,
                            ),
                        )

                        OutlinedTextField(
                            value = labelInput,
                            onValueChange = { labelInput = it },
                            enabled = !busy,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(tr("Name (optional)", "设备名称（可选）")) },
                            placeholder = { Text(tr("e.g. Production VPS", "例如：香港 VPS"), color = c.muted.copy(alpha = 0.7f)) },
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = c.accent, unfocusedBorderColor = c.line,
                                focusedContainerColor = c.s2, unfocusedContainerColor = c.s2,
                                focusedTextColor = c.text, unfocusedTextColor = c.text, cursorColor = c.accent,
                            ),
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("Access level", "授予权限级别"), style = TrefoilType.meta, color = c.muted)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                LINK_ACCESS_CHOICES.forEach { choice ->
                                    val selected = choice.wire == selectedAccess
                                    Surface(
                                        onClick = { selectedAccess = choice.wire },
                                        enabled = !busy,
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) c.accentSoft else c.s2,
                                        border = BorderStroke(1.dp, if (selected) c.accent else c.line),
                                        modifier = Modifier.handPointer(!busy),
                                    ) {
                                        Text(
                                            text = tr(choice.labelEn, choice.labelZh),
                                            style = TrefoilType.meta.copy(fontSize = 12.sp, color = if (selected) c.accent else c.text),
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                            val activeChoice = LINK_ACCESS_CHOICES.firstOrNull { it.wire == selectedAccess }
                            if (activeChoice != null) {
                                Text(tr(activeChoice.descEn, activeChoice.descZh), style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.muted)
                            }
                        }

                        OutlinedTextField(
                            value = pairingCode,
                            onValueChange = { pairingCode = it; if (error != null) error = null },
                            enabled = !busy,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(tr("Pairing code", "配对码")) },
                            placeholder = { Text(tr("Paste code from the target machine", "粘贴目标设备生成的配对码"), color = c.muted.copy(alpha = 0.7f)) },
                            leadingIcon = { Icon(TfIcons.Lock, null, Modifier.size(16.dp), tint = c.muted) },
                            trailingIcon = {
                                val desc = if (showCode) tr("Hide pairing code", "隐藏配对码") else tr("Show pairing code", "显示配对码")
                                IconButton(
                                    onClick = { showCode = !showCode },
                                    enabled = !busy,
                                    modifier = Modifier.semantics { contentDescription = desc },
                                ) {
                                    Icon(if (showCode) TfIcons.EyeOff else TfIcons.Eye, null, Modifier.size(18.dp), tint = c.muted)
                                }
                            },
                            visualTransformation = if (showCode) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Password),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = c.accent, unfocusedBorderColor = c.line,
                                focusedContainerColor = c.s2, unfocusedContainerColor = c.s2,
                                focusedTextColor = c.text, unfocusedTextColor = c.text, cursorColor = c.accent,
                            ),
                        )
                    }
                }

                error?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = c.red)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!expanded) {
                        Button(
                            onClick = { expanded = true },
                            enabled = !busy,
                            modifier = Modifier.weight(1f).heightIn(min = 42.dp).handPointer(!busy),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                        ) {
                            Icon(TfIcons.Link, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Review & link…", "配置并关联…"), style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        val ready = address.trimEdge().isNotEmpty() && pairingCode.trimEdge().isNotEmpty()
                        Button(
                            onClick = {
                                submit(
                                    LinkRequestAnswer.Link(
                                        urls = listOf(address.trimEdge()),
                                        access = selectedAccess,
                                        pairingCode = pairingCode.trimEdge(),
                                        label = labelInput.trimEdge().takeIf { it.isNotEmpty() },
                                    ),
                                )
                            },
                            enabled = !busy && ready,
                            modifier = Modifier.weight(1f).heightIn(min = 42.dp).handPointer(!busy && ready),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.accent, contentColor = c.onAccent,
                                disabledContainerColor = c.s2, disabledContentColor = c.muted,
                            ),
                        ) {
                            if (busy) {
                                WorkingSpinner(size = 14.dp, color = c.onAccent)
                                Spacer(Modifier.width(8.dp))
                                Text(tr("Linking…", "正在关联…"), style = MaterialTheme.typography.labelLarge)
                            } else {
                                Text(tr("Confirm link", "确认关联"), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { submit(LinkRequestAnswer.Decline) },
                        enabled = !busy,
                        modifier = Modifier.heightIn(min = 42.dp).handPointer(!busy),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, c.line),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.muted),
                    ) {
                        Text(tr("Decline", "拒绝"), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
internal fun FeedbackRequestCard(
    request: FeedbackRequest,
    readOnly: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    if (request.actionable) {
        PendingFeedbackRequestCard(request = request, readOnly = readOnly, modifier = modifier)
        return
    }
    var previewOpen by remember(request.itemId) { mutableStateOf(false) }
    val (icon, tint, statusText) = when (request.status) {
        FeedbackRequestStatus.Pending -> Triple(TfIcons.Lock, c.muted, tr("Waiting in original thread", "等待在原对话中确认"))
        FeedbackRequestStatus.Sent -> Triple(TfIcons.Check, c.green, tr("Sent to the T3 team", "已发送给 T3 团队"))
        FeedbackRequestStatus.Declined -> Triple(TfIcons.Close, c.muted, tr("Not sent", "未发送"))
        FeedbackRequestStatus.Cancelled -> Triple(TfIcons.Close, c.muted, tr("Request ended", "请求已结束"))
    }
    Column(modifier = modifier.fillMaxWidth().testTag("feedback-request:${request.itemId}")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { previewOpen = !previewOpen }
                .handPointer()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = tint)
            Text(
                text = "${tr("Feedback for the T3 team", "给 T3 团队的反馈")} · $statusText",
                modifier = Modifier.weight(1f),
                style = TrefoilType.meta,
                color = c.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(if (previewOpen) TfIcons.ChevronDown else TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = c.muted.copy(alpha = 0.7f))
        }
        AnimatedVisibility(visible = previewOpen) {
            FeedbackPreviewBlock(request.preview, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun PendingFeedbackRequestCard(
    request: FeedbackRequest,
    readOnly: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val extras = LocalConversationExtras.current
    val activeThreadId = LocalActiveThreadId.current
    val scope = rememberCoroutineScope()

    var includeConversation by remember(request.itemId, request.threadId) { mutableStateOf(false) }
    var submitting by remember(request.itemId, request.threadId) { mutableStateOf(false) }
    var submitted by remember(request.itemId, request.threadId) { mutableStateOf(false) }
    var error by remember(request.itemId, request.threadId) { mutableStateOf<String?>(null) }
    val busy = submitting || submitted

    val sameThread = activeThreadId == null || activeThreadId == request.threadId
    val canAnswer = !readOnly && sameThread && extras.onAnswerFeedbackRequest != null
    val fallbackError = tr("Could not answer the feedback request. Try again.", "无法提交反馈请求，请重试。")
    val threadChangedError = tr("Open the original thread to answer this feedback request.", "请回到原对话后再处理此反馈请求。")
    val effectivePreview = remember(request, includeConversation) {
        if (includeConversation && request.conversationTrace != null) {
            request.preview.copy(trace = request.conversationTrace)
        } else {
            request.preview
        }
    }

    fun submit(send: Boolean) {
        val handler = extras.onAnswerFeedbackRequest ?: return
        if (submitting || submitted || !canAnswer) return
        if (activeThreadId != null && activeThreadId != request.threadId) {
            error = threadChangedError
            return
        }
        submitting = true
        error = null
        scope.launch {
            try {
                val res = handler(request.threadId, request.itemId, send, includeConversation)
                if (res.isSuccess) {
                    submitted = true
                } else {
                    error = res.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: fallbackError
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                error = t.message?.takeIf { it.isNotBlank() } ?: fallbackError
            } finally {
                submitting = false
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth().testTag("feedback-request:${request.itemId}"),
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.amber.copy(alpha = 0.55f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel(tr("Feedback confirmation", "反馈发送确认"), dot = c.amber)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    tr("Send this report to the T3 team?", "要将此反馈报告发送给 T3 团队吗？"),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                    tr("This is everything that leaves your machine. Nothing is sent unless you tap Send.", "以下即为将要发出的全部脱敏内容，未点击「发送」前不会上传任何信息。"),
                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                    color = c.muted,
                )
            }

            val conversationTrace = request.conversationTrace
            if (conversationTrace != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.s2)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(tr("Include the conversation", "附带脱敏对话轨迹"), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium))
                        Text(
                            tr(
                                "${conversationTrace.turns} turn(s)${if (conversationTrace.truncated) " (truncated)" else ""}",
                                "共 ${conversationTrace.turns} 轮对话${if (conversationTrace.truncated) "（已截断）" else ""}",
                            ),
                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                            color = c.muted,
                        )
                    }
                    Switch(
                        checked = includeConversation,
                        onCheckedChange = { includeConversation = it },
                        enabled = !busy && canAnswer,
                    )
                }
            }

            FeedbackPreviewBlock(effectivePreview)

            error?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = c.red)
            }

            if (!canAnswer) {
                Text(
                    if (!sameThread) {
                        threadChangedError
                    } else {
                        tr("Only a connected session with write access can send or decline it.", "需要保持具备写权限的连接才能发送或拒绝。")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { submit(true) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f).heightIn(min = 42.dp).handPointer(!busy),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    ) {
                        if (busy) {
                            WorkingSpinner(size = 14.dp, color = c.onAccent)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Sending…", "正在发送…"), style = MaterialTheme.typography.labelLarge)
                        } else {
                            Text(tr("Send", "发送"), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    OutlinedButton(
                        onClick = { submit(false) },
                        enabled = !busy,
                        modifier = Modifier.heightIn(min = 42.dp).handPointer(!busy),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, c.line),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.muted),
                    ) {
                        Text(tr("Don't send", "不发送"), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedbackPreviewBlock(preview: FeedbackPreview, modifier: Modifier = Modifier) {
    val c = Tf.colors
    var traceOpen by remember(preview) { mutableStateOf(false) }
    val kindLabel = when (preview.kind) {
        "bug" -> tr("Bug", "缺陷")
        "confusing" -> tr("Confusing", "体验困惑")
        "missing_capability" -> tr("Missing capability", "功能缺失")
        "wrong_docs" -> tr("Wrong docs", "文档有误")
        else -> tr("Other", "其他")
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(c.s2, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val rows = listOfNotNull(
            tr("Type", "类型") to kindLabel,
            preview.subject.takeIf { it.isNotBlank() }?.let { tr("Subject", "主题") to it },
            preview.expected.takeIf { it.isNotBlank() }?.let { tr("Expected", "预期行为") to it },
            preview.actual.takeIf { it.isNotBlank() }?.let { tr("Actual", "实际行为") to it },
            preview.workaround.takeIf { it.isNotBlank() }?.let { tr("Workaround", "临时绕过") to it },
        )
        rows.forEach { (label, value) ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.muted)
                Text(value, style = MaterialTheme.typography.bodySmall, color = c.text)
            }
        }
        preview.trace?.let { trace ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = tr(
                        "Trace (${trace.turns} turns, ${trace.entries.size} entries) · ${if (traceOpen) "Hide" else "Show"}",
                        "执行轨迹（${trace.turns} 轮，${trace.entries.size} 条）· ${if (traceOpen) "收起" else "展开"}",
                    ),
                    style = TrefoilType.meta.copy(fontSize = 12.sp, color = c.accent),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { traceOpen = !traceOpen }
                        .handPointer()
                        .padding(vertical = 2.dp),
                )
                AnimatedVisibility(visible = traceOpen) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        trace.entries.take(30).forEach { entry ->
                            val header = buildString {
                                append("#${entry.turn} ${entry.type}")
                                entry.tool?.let { append(" · $it") }
                                entry.outcome?.let { append(" [$it]") }
                                entry.durationMs?.let { append(" (${it}ms)") }
                            }
                            Text(header, style = TrefoilType.mono, color = c.muted)
                            entry.text?.takeIf { it.isNotBlank() }?.let { body ->
                                Text(body, style = TrefoilType.mono, color = c.text, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
