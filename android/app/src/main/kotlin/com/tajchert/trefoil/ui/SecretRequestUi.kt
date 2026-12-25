/* Secret request card adapted from T3 Code mobile `SecretRequestCard.tsx` and web `SecretRequestCard.tsx` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.SecretRequest
import com.tajchert.trefoil.core.model.SecretRequestAnswer
import com.tajchert.trefoil.core.model.SecretRequestStatus
import com.tajchert.trefoil.core.model.secretRequestLink
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.PlatformForegroundEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch

/** JavaScript `trim()`: strips Unicode whitespace and BOM (`\uFEFF`), matching the server check. */
private fun String.trimSecretEdge(): String = trim { it.isWhitespace() || it == '\uFEFF' }

private data class SecretInputSpec(
    val key: String,
    val label: String,
    val placeholder: String,
    val secret: Boolean,
)

/**
 * Renders a `secret_request` timeline item:
 * - Pending (local): interactive card with masked input(s), show/hide toggle, optional link button, Save securely & Decline.
 * - Answered or inherited from a fork: compact one-line status row matching T3 Code.
 */
@Composable
internal fun SecretRequestCard(
    request: SecretRequest,
    readOnly: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    // Unknown delivery mode stays a plain status row instead of promising the value is hidden.
    val deliveryKnown = request.delivery == null || request.delivery == "file"
    if (request.actionable && deliveryKnown) {
        PendingSecretRequestCard(request = request, readOnly = readOnly, modifier = modifier)
        return
    }
    val (icon, statusLabel) = when {
        request.actionable && !deliveryKnown ->
            TfIcons.Lock to tr("Unsupported secret delivery on this client", "当前客户端暂不支持此凭证传递方式")
        request.status == SecretRequestStatus.Pending ->
            TfIcons.Lock to tr("Waiting for an answer in the original thread", "等待在原对话中填写")
        request.status == SecretRequestStatus.Saved ->
            TfIcons.Check to tr("Saved securely and kept private", "已安全保存并保密")
        request.status == SecretRequestStatus.Declined ->
            TfIcons.Close to tr("Declined", "已拒绝")
        else ->
            TfIcons.Close to tr("Request ended", "请求已结束")
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .testTag("secret-request:${request.itemId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = if (request.status == SecretRequestStatus.Saved) c.green else c.muted)
        Text(
            text = "${request.label} · $statusLabel",
            modifier = Modifier.weight(1f),
            style = TrefoilType.meta,
            color = c.muted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PendingSecretRequestCard(
    request: SecretRequest,
    readOnly: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val extras = LocalConversationExtras.current
    val activeThreadId = LocalActiveThreadId.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    val defaultPlaceholder = tr("Paste the secret", "粘贴或输入密文")
    val multiple = !request.fields.isNullOrEmpty()
    val inputs = remember(request.itemId, request.label, request.placeholder, request.fields, defaultPlaceholder) {
        val fields = request.fields
        if (fields.isNullOrEmpty()) {
            listOf(
                SecretInputSpec(
                    key = "",
                    label = request.label,
                    placeholder = request.placeholder?.takeIf { it.isNotBlank() } ?: defaultPlaceholder,
                    secret = true,
                ),
            )
        } else {
            fields.map { field ->
                SecretInputSpec(
                    key = field.name,
                    label = field.label,
                    placeholder = field.placeholder.orEmpty(),
                    secret = field.secret,
                )
            }
        }
    }
    val link = remember(request.url, request.reason) { secretRequestLink(request) }
    val focusRequesters = remember(request.itemId, inputs.size) { List(inputs.size) { FocusRequester() } }
    // Keep typed secrets in memory only (never rememberSaveable) so they never serialize into saved instance state.
    val values = remember(request.itemId, request.threadId) { mutableStateMapOf<String, String>() }
    val revealed = remember(request.itemId, request.threadId) { mutableStateMapOf<String, Boolean>() }
    // Mask any revealed secrets before the app can appear in the OS Recents switcher.
    PlatformForegroundEffect(request.itemId, request.threadId) {
        try {
            awaitCancellation()
        } finally {
            revealed.clear()
        }
    }
    var submitting by remember(request.itemId, request.threadId) { mutableStateOf(false) }
    var submitted by remember(request.itemId, request.threadId) { mutableStateOf(false) }
    var error by remember(request.itemId, request.threadId) { mutableStateOf<String?>(null) }
    val busy = submitting || submitted

    val sameThread = activeThreadId == null || activeThreadId == request.threadId
    val canAnswer = !readOnly && sameThread && extras.onAnswerSecretRequest != null
    val allFilled = inputs.all { spec -> values[spec.key].orEmpty().trimSecretEdge().isNotEmpty() }

    val fallbackError = tr("Could not answer the request. Try again.", "无法提交该请求，请重试。")
    val threadChangedError = tr("Open the original thread to answer this request.", "请回到原对话后再提交此凭证请求。")

    fun submitAnswer(answer: SecretRequestAnswer) {
        val handler = extras.onAnswerSecretRequest ?: return
        if (submitting || submitted || !canAnswer) return
        if (activeThreadId != null && activeThreadId != request.threadId) {
            error = threadChangedError
            return
        }
        submitting = true
        error = null
        // Clear fields while in-flight to discourage password managers from offering login save prompts; restore on failure.
        val snapshot = values.toMap()
        if (answer !is SecretRequestAnswer.Decline) values.clear()
        scope.launch {
            try {
                val result = handler(request.threadId, request.itemId, answer)
                if (result.isSuccess) {
                    submitted = true
                } else {
                    if (answer !is SecretRequestAnswer.Decline && values.isEmpty()) {
                        values.putAll(snapshot)
                    }
                    error = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: fallbackError
                }
            } catch (e: CancellationException) {
                if (answer !is SecretRequestAnswer.Decline && values.isEmpty()) {
                    values.putAll(snapshot)
                }
                throw e
            } catch (t: Throwable) {
                if (answer !is SecretRequestAnswer.Decline && values.isEmpty()) {
                    values.putAll(snapshot)
                }
                error = t.message?.takeIf { it.isNotBlank() } ?: fallbackError
            } finally {
                submitting = false
            }
        }
    }

    fun submitSave() {
        val snapshot = inputs.associate { it.key to values[it.key].orEmpty().trimSecretEdge() }
        if (snapshot.values.any { it.isEmpty() }) return
        val answer = if (!multiple) {
            SecretRequestAnswer.SaveSecret(snapshot[""].orEmpty())
        } else {
            SecretRequestAnswer.SaveValues(snapshot)
        }
        submitAnswer(answer)
    }

    val privacyNote = when {
        request.delivery != "file" ->
            tr("Stored securely, never shown to the agent", "安全存储，绝不会向代理展示明文")
        !multiple ->
            tr(
                "Kept out of chat, in a private file this agent's commands can read for 24 hours",
                "不进入聊天记录，将写入仅此代理命令可读的私密临时文件（保留 24 小时）",
            )
        else ->
            tr(
                "Kept out of chat, in private files this agent's commands can read for 24 hours",
                "不进入聊天记录，将写入仅此代理命令可读的私密临时文件（保留 24 小时）",
            )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("secret-request:${request.itemId}"),
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.amber.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionLabel(tr("Secret requested", "需要提供凭证"), dot = c.amber)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = request.label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                )
                if (request.reason.isNotBlank()) {
                    Text(
                        text = request.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.muted,
                    )
                }
            }

            if (link != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = { runCatching { uriHandler.openUri(link.href) } },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().handPointer(!busy),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, c.line),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text),
                    ) {
                        Icon(TfIcons.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = tr("Open ${link.host}", "打开 ${link.host}"),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val rawUrl = request.url
                    if (!rawUrl.isNullOrBlank()) {
                        Text(
                            text = rawUrl,
                            style = TrefoilType.mono,
                            color = c.muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (!canAnswer) {
                Text(
                    text = if (!sameThread) {
                        threadChangedError
                    } else {
                        tr(
                            "Reconnect with write access to answer this secret request.",
                            "需要保持可写连接才能提交此凭证请求。",
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    inputs.forEachIndexed { index, spec ->
                        val isLast = index == inputs.lastIndex
                        val fieldValue = values[spec.key].orEmpty()
                        val showPlaintext = !spec.secret || revealed[spec.key] == true
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (multiple) {
                                Text(
                                    text = spec.label,
                                    style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                                    color = c.muted,
                                )
                            }
                            OutlinedTextField(
                                value = fieldValue,
                                onValueChange = { next ->
                                    values[spec.key] = next
                                    if (error != null) error = null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequesters[index])
                                    .testTag("secret-input:${request.itemId}:${spec.key}"),
                                enabled = !busy,
                                singleLine = true,
                                placeholder = {
                                    if (spec.placeholder.isNotBlank()) {
                                        Text(
                                            text = spec.placeholder,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = c.muted.copy(alpha = 0.7f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                                leadingIcon = if (spec.secret) {
                                    {
                                        Icon(
                                            imageVector = TfIcons.Lock,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = c.muted,
                                        )
                                    }
                                } else null,
                                trailingIcon = if (spec.secret) {
                                    {
                                        val toggleDesc = if (showPlaintext) {
                                            tr("Hide secret", "隐藏密文")
                                        } else {
                                            tr("Show secret", "显示密文")
                                        }
                                        IconButton(
                                            onClick = { revealed[spec.key] = !showPlaintext },
                                            enabled = !busy,
                                            modifier = Modifier.semantics { contentDescription = toggleDesc },
                                        ) {
                                            Icon(
                                                imageVector = if (showPlaintext) TfIcons.EyeOff else TfIcons.Eye,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                                tint = c.muted,
                                            )
                                        }
                                    }
                                } else null,
                                visualTransformation = if (showPlaintext) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    autoCorrectEnabled = false,
                                    capitalization = KeyboardCapitalization.None,
                                    keyboardType = if (spec.secret) KeyboardType.Password else KeyboardType.Text,
                                    imeAction = if (isLast) ImeAction.Done else ImeAction.Next,
                                ),
                                keyboardActions = KeyboardActions(
                                    onNext = {
                                        focusRequesters.getOrNull(index + 1)?.requestFocus()
                                    },
                                    onDone = {
                                        if (allFilled) submitSave()
                                    },
                                ),
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = c.accent,
                                    unfocusedBorderColor = c.line,
                                    focusedContainerColor = c.s2,
                                    unfocusedContainerColor = c.s2,
                                    disabledContainerColor = c.s2.copy(alpha = 0.6f),
                                    focusedTextColor = c.text,
                                    unfocusedTextColor = c.text,
                                    cursorColor = c.accent,
                                ),
                            )
                        }
                    }
                }

                error?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.red,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = ::submitSave,
                        enabled = !busy && allFilled,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .handPointer(!busy && allFilled)
                            .testTag("secret-save:${request.itemId}"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.accent,
                            contentColor = c.onAccent,
                            disabledContainerColor = c.s2,
                            disabledContentColor = c.muted,
                        ),
                    ) {
                        if (busy) {
                            WorkingSpinner(size = 14.dp, color = c.onAccent)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Saving…", "正在保存…"), style = MaterialTheme.typography.labelLarge)
                        } else {
                            Icon(TfIcons.ShieldCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Save securely", "安全保存"), style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    OutlinedButton(
                        onClick = { submitAnswer(SecretRequestAnswer.Decline) },
                        enabled = !busy,
                        modifier = Modifier
                            .heightIn(min = 42.dp)
                            .handPointer(!busy)
                            .testTag("secret-decline:${request.itemId}"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, c.line),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.muted),
                    ) {
                        Text(tr("Decline", "拒绝"), style = MaterialTheme.typography.labelLarge)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = TfIcons.ShieldCheck,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = c.muted,
                    )
                    Text(
                        text = privacyNote,
                        modifier = Modifier.weight(1f),
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                }
            }
        }
    }
}
