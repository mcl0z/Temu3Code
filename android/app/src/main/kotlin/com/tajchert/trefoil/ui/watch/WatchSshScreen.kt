package com.tajchert.trefoil.ui.watch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.*

/**
 * Full-screen watch-friendly SSH connection page: scrollable single-column form with rotary
 * crown support for both first-time SSH pairing and credential re-entry.
 */
@Composable
internal fun WatchSshConnectScreen(
    busy: Boolean,
    initial: SshConnectionInput?,
    attempt: ConnectionAttempt,
    onBack: () -> Unit,
    onSubmit: (SshConnectionInput) -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val listState = rememberLazyListState()

    var host by rememberSaveable(initial?.savedEnvironmentId) { mutableStateOf(initial?.host.orEmpty()) }
    var port by rememberSaveable(initial?.savedEnvironmentId) { mutableStateOf((initial?.port ?: 22).toString()) }
    var username by rememberSaveable(initial?.savedEnvironmentId) { mutableStateOf(initial?.username.orEmpty()) }
    var method by rememberSaveable(initial?.savedEnvironmentId) { mutableStateOf(initial?.authMethod ?: SshAuthMethod.Password) }
    var password by remember(initial?.savedEnvironmentId) { mutableStateOf("") }
    var privateKey by remember(initial?.savedEnvironmentId) { mutableStateOf("") }
    var passphrase by remember(initial?.savedEnvironmentId) { mutableStateOf("") }
    var rememberCreds by rememberSaveable(initial?.savedEnvironmentId) { mutableStateOf(initial?.rememberCredentials ?: true) }
    var name by rememberSaveable(initial?.savedEnvironmentId) { mutableStateOf(initial?.name.orEmpty()) }
    var t3Home by rememberSaveable(initial?.savedEnvironmentId) { mutableStateOf(initial?.t3Home?.ifBlank { "~/.t3" } ?: "~/.t3") }
    var localError by remember { mutableStateOf<String?>(null) }

    val enabled = !busy
    val statusError = localError ?: attempt.message.takeIf { attempt.phase == ConnectionPhase.Failed && it.isNotBlank() }
    val stageText = attempt.message.takeIf { attempt.phase == ConnectionPhase.Testing && it.isNotBlank() }

    WatchPageScaffold(
        title = if (initial == null) tr("Connect via SSH", "SSH 连接") else tr("SSH login", "SSH 重新登录"),
        subtitle = initial?.name?.takeIf { it.isNotBlank() },
        statusDotColor = if (busy) c.amber else c.accent,
        onBack = onBack,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(env.rotaryScroll(listState)),
            contentPadding = PaddingValues(
                start = watchHorizontalPadding(env.isRound),
                end = watchHorizontalPadding(env.isRound),
                top = 4.dp,
                bottom = watchBottomScrollPadding(env.isRound),
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (busy) {
                item(key = "ssh-busy") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = c.accent, trackColor = c.s2)
                        if (!stageText.isNullOrBlank()) {
                            Text(stageText, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.muted)
                        }
                    }
                }
            }
            if (!statusError.isNullOrBlank()) {
                item(key = "ssh-error") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = c.red.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, c.red.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = statusError,
                            style = TrefoilType.meta.copy(fontSize = 11.sp),
                            color = c.red,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }

            item(key = "ssh-host") {
                WatchInputCard(
                    label = tr("Host (IP or domain)", "主机地址 (IP 或域名)"),
                    value = host,
                    onValueChange = { host = it; localError = null },
                    placeholder = "192.168.1.10",
                    enabled = enabled && initial == null,
                )
            }
            item(key = "ssh-port-user") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WatchInputCard(
                        label = tr("User", "用户名"),
                        value = username,
                        onValueChange = { username = it; localError = null },
                        placeholder = "root",
                        enabled = enabled,
                        modifier = Modifier.weight(1.4f),
                    )
                    WatchInputCard(
                        label = tr("Port", "端口"),
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit).take(5); localError = null },
                        placeholder = "22",
                        keyboardType = KeyboardType.Number,
                        enabled = enabled && initial == null,
                        modifier = Modifier.weight(0.8f),
                    )
                }
            }

            item(key = "ssh-method") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WatchMetricChip(
                        label = tr("Password", "密码"),
                        dotColor = c.accent,
                        selected = method == SshAuthMethod.Password,
                        onClick = { if (enabled) { method = SshAuthMethod.Password; localError = null } },
                        modifier = Modifier.weight(1f),
                    )
                    WatchMetricChip(
                        label = tr("Key", "私钥"),
                        dotColor = c.blue,
                        selected = method == SshAuthMethod.PrivateKey,
                        onClick = { if (enabled) { method = SshAuthMethod.PrivateKey; localError = null } },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (method == SshAuthMethod.Password) {
                item(key = "ssh-password") {
                    WatchInputCard(
                        label = tr("SSH password", "SSH 密码"),
                        value = password,
                        onValueChange = { password = it; localError = null },
                        placeholder = "••••••••",
                        isPassword = true,
                        enabled = enabled,
                    )
                }
            } else {
                item(key = "ssh-key") {
                    WatchInputCard(
                        label = tr("Private key (OpenSSH/PEM)", "私钥内容"),
                        value = privateKey,
                        onValueChange = { privateKey = it; localError = null },
                        placeholder = "-----BEGIN OPENSSH PRIVATE KEY-----",
                        singleLine = false,
                        enabled = enabled,
                    )
                }
                item(key = "ssh-passphrase") {
                    WatchInputCard(
                        label = tr("Key passphrase (optional)", "私钥口令（可选）"),
                        value = passphrase,
                        onValueChange = { passphrase = it; localError = null },
                        placeholder = "••••••••",
                        isPassword = true,
                        enabled = enabled,
                    )
                }
            }

            item(key = "ssh-remember") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = c.s1,
                    border = BorderStroke(1.dp, c.line),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(tr("Save credentials", "记住登录凭据"), style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.text)
                        Switch(checked = rememberCreds, onCheckedChange = { rememberCreds = it }, enabled = enabled)
                    }
                }
            }

            if (initial == null) {
                item(key = "ssh-name") {
                    WatchInputCard(
                        label = tr("Machine name (optional)", "设备名称（可选）"),
                        value = name,
                        onValueChange = { name = it },
                        placeholder = host.ifBlank { tr("My server", "我的服务器") },
                        enabled = enabled,
                    )
                }
                item(key = "ssh-home") {
                    WatchInputCard(
                        label = "T3 Home",
                        value = t3Home,
                        onValueChange = { t3Home = it },
                        placeholder = "~/.t3",
                        enabled = enabled,
                    )
                }
            }

            item(key = "ssh-submit") {
                WatchActionPill(
                    label = if (busy) tr("Connecting…", "正在连接…") else tr("Connect over SSH", "连接 SSH"),
                    icon = TfIcons.Terminal,
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    enabled = enabled && host.isNotBlank() && username.isNotBlank(),
                    onClick = {
                        val parsedPort = port.trim().toIntOrNull()
                        val input = SshConnectionInput(
                            name = name.trim().ifBlank { host.trim() },
                            host = host.trim(),
                            username = username.trim(),
                            port = parsedPort ?: 0,
                            authMethod = method,
                            password = password,
                            privateKey = privateKey,
                            passphrase = passphrase,
                            rememberCredentials = rememberCreds,
                            t3Home = t3Home.trim().ifBlank { "~/.t3" },
                            executable = initial?.executable.orEmpty(),
                            savedEnvironmentId = initial?.savedEnvironmentId,
                        )
                        val validation = sshInputValidationError(input)
                        if (validation != null) {
                            localError = validation
                        } else {
                            localError = null
                            onSubmit(input)
                        }
                    },
                )
            }
        }
    }
}

/** Full-screen watch-friendly SSH host key verification screen. */
@Composable
internal fun WatchSshHostKeyScreen(
    hostKey: SshHostKey,
    onTrust: () -> Unit,
    onCancel: () -> Unit,
) {
    val c = Tf.colors
    val env = LocalWatchEnv.current
    val listState = rememberLazyListState()

    WatchPageScaffold(
        title = tr("Verify host key", "验证 SSH 指纹"),
        subtitle = "${hostKey.host}:${hostKey.port}",
        statusDotColor = c.amber,
        onBack = onCancel,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(env.rotaryScroll(listState)),
            contentPadding = PaddingValues(
                start = watchHorizontalPadding(env.isRound),
                end = watchHorizontalPadding(env.isRound),
                top = 4.dp,
                bottom = watchBottomScrollPadding(env.isRound),
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "hostkey-detail") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = c.s1,
                    border = BorderStroke(1.dp, c.amber.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = tr("Trust this SSH host?", "信任此 SSH 主机密钥？"),
                            style = TrefoilType.rowTitle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            color = c.text,
                        )
                        Text(hostKey.keyType, style = TrefoilType.meta.copy(fontSize = 11.sp), color = c.amber)
                        Text(hostKey.fingerprint, style = TrefoilType.mono.copy(fontSize = 11.sp), color = c.text)
                    }
                }
            }
            item(key = "hostkey-trust") {
                WatchActionPill(
                    label = tr("Trust & connect", "信任并连接"),
                    icon = TfIcons.Check,
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    onClick = onTrust,
                )
            }
            item(key = "hostkey-cancel") {
                WatchActionPill(
                    label = tr("Cancel", "取消"),
                    icon = TfIcons.Close,
                    containerColor = c.red.copy(alpha = 0.16f),
                    contentColor = c.red,
                    onClick = onCancel,
                )
            }
        }
    }
}

@Composable
private fun WatchInputCard(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    enabled: Boolean = true,
) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.line),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = TrefoilType.meta.copy(fontSize = 10.sp), color = c.muted, maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = singleLine,
                maxLines = if (singleLine) 1 else 4,
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, color = if (enabled) c.text else c.muted),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (value.isEmpty()) Text(placeholder, style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.muted.copy(alpha = 0.7f))
                    inner()
                },
            )
        }
    }
}
