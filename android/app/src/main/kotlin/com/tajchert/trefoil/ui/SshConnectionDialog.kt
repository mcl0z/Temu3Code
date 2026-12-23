package com.tajchert.trefoil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.tajchert.trefoil.ui.adaptive.AdaptiveSpec
import com.tajchert.trefoil.ui.adaptive.DialogMarginDp
import com.tajchert.trefoil.ui.adaptive.LocalFold
import com.tajchert.trefoil.ui.adaptive.dialogMaxWidthDp
import com.tajchert.trefoil.ui.adaptive.dialogRegion
import com.tajchert.trefoil.ui.adaptive.usesDialog
import com.tajchert.trefoil.ui.adaptive.windowSizeDp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.platform.rememberPlatformSingleTextFilePicker

@Composable private fun mono14() = TrefoilType.mono.copy(fontSize = 14.sp, color = Tf.colors.text)

private const val MAX_KEY_BYTES = 256 * 1024

private val SshAuthMethodSaver = Saver<SshAuthMethod, String>(save = { it.name }, restore = { name -> SshAuthMethod.entries.firstOrNull { it.name == name } })

@Composable
internal fun SshConnectionDialog(busy: Boolean, initial: SshConnectionInput?, dismiss: () -> Unit, pickerActive: (Boolean) -> Unit, attempt: ConnectionAttempt = ConnectionAttempt(), connect: (SshConnectionInput) -> Unit) {
    // Credentials deliberately never enter rememberSaveable / Android saved state: password, privateKey and passphrase stay plain remember
    // (lost on rotation by design). Only the non-secret connection fields below survive a configuration change.
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var host by rememberSaveable { mutableStateOf(initial?.host.orEmpty()) }
    var username by rememberSaveable { mutableStateOf(initial?.username.orEmpty()) }
    var port by rememberSaveable { mutableStateOf((initial?.port ?: 22).toString()) }
    var method by rememberSaveable(stateSaver = SshAuthMethodSaver) { mutableStateOf(initial?.authMethod ?: SshAuthMethod.Password) }
    var password by remember { mutableStateOf("") }
    var privateKey by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var saveLogin by rememberSaveable { mutableStateOf(false) }
    var home by rememberSaveable { mutableStateOf(initial?.t3Home ?: "~/.t3") }
    var executable by rememberSaveable { mutableStateOf(initial?.executable.orEmpty()) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    val keyReadError = l10n(
        "Could not read private key. Choose a readable file of at most 256 KiB, or paste it below.",
        "无法读取私钥。请选择不超过 256 KiB 的可读文件，或在下方直接粘贴。",
    )
    val pickKeyFile = rememberPlatformSingleTextFilePicker(
        onReading = { reading ->
            importing = reading
            pickerActive(reading)
        },
        onPicked = { text ->
            if (text.toByteArray(Charsets.UTF_8).size > MAX_KEY_BYTES) {
                error = keyReadError
            } else {
                privateKey = text
                error = privateKeyValidationError(text)
            }
        },
        onError = { error = keyReadError },
    )
    val enabled = !busy && !importing
    val errorReveal = remember { BringIntoViewRequester() }
    val shownError = error ?: attempt.message.takeIf { attempt.phase == ConnectionPhase.Failed }
    LaunchedEffect(shownError) { if (shownError != null) errorReveal.bringIntoView() }
    // From 600dp the dialog is 560dp wide with name | username and host | port side by side, unless the user's font scale is large
    // enough that two columns would clip labels. Below 600dp it is the AlertDialog it has always been, one field per row.
    val wide = usesDialog(windowSizeDp().width.value)
    val twoColumn = wide && LocalDensity.current.fontScale <= TWO_COLUMN_MAX_FONT_SCALE
    val title = if (initial == null) tr("Connect over SSH", "通过 SSH 连接") else tr("SSH login required", "需要 SSH 登录")
    val nameField: @Composable (Modifier) -> Unit = { OutlinedTextField(name, { name = it; error = null }, label = { Text(tr("Display name", "显示名称")) }, singleLine = true, enabled = enabled, shape = TfFieldShape, colors = tfFieldColors(), modifier = it) }
    val hostField: @Composable (Modifier) -> Unit = { OutlinedTextField(host, { host = it; error = null }, label = { Text(tr("IP address or hostname", "IP 地址或主机名")) }, textStyle = mono14(), singleLine = true, enabled = enabled, shape = TfFieldShape, colors = tfFieldColors(), modifier = it) }
    val usernameField: @Composable (Modifier) -> Unit = { OutlinedTextField(username, { username = it; error = null }, label = { Text(tr("SSH username", "SSH 用户名")) }, textStyle = mono14(), singleLine = true, enabled = enabled, shape = TfFieldShape, colors = tfFieldColors(), modifier = it) }
    val portField: @Composable (Modifier) -> Unit = { OutlinedTextField(port, { port = it; error = null }, label = { Text(tr("SSH port", "SSH 端口")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, enabled = enabled, shape = TfFieldShape, colors = tfFieldColors(), modifier = it) }
    val scroll = rememberScrollState()
    val body: @Composable () -> Unit = {
        Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (initial == null) tr("Connect to an installed, running T3 Code server through an encrypted SSH tunnel.", "通过加密的 SSH 隧道连接到已安装且正在运行的 T3 Code 服务器。") else tr("Enter credentials to reconnect to ${initial.name}.", "请输入凭据以重新连接到 ${initial.name}。"), color = Tf.colors.muted)
            if (twoColumn) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { nameField(Modifier.weight(1f)); usernameField(Modifier.weight(1f)) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { hostField(Modifier.weight(7f)); portField(Modifier.weight(3f)) }
            } else {
                nameField(Modifier.fillMaxWidth()); hostField(Modifier.fillMaxWidth()); usernameField(Modifier.fillMaxWidth()); portField(Modifier.fillMaxWidth())
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(method == SshAuthMethod.Password, { method = SshAuthMethod.Password; error = null }, enabled = enabled)
                Text(tr("Password", "密码"))
                RadioButton(method == SshAuthMethod.PrivateKey, { method = SshAuthMethod.PrivateKey; error = null }, enabled = enabled)
                Text(tr("Private key", "私钥"))
            }
            if (method == SshAuthMethod.Password) {
                OutlinedTextField(password, { password = it; error = null }, label = { Text(tr("SSH password", "SSH 密码")) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = enabled, shape = TfFieldShape, colors = tfFieldColors(), modifier = Modifier.fillMaxWidth())
            } else {
                OutlinedButton(
                    onClick = {
                        error = null
                        runCatching { pickKeyFile() }.onFailure {
                            importing = false
                            pickerActive(false)
                            error = l10n("No file picker is available. Paste the private key instead.", "没有可用的文件选择器，请直接粘贴私钥。")
                        }
                    },
                    enabled = enabled,
                ) { Text(if (importing) tr("Reading key…", "正在读取密钥…") else tr("Import private key file", "导入私钥文件")) }
                OutlinedTextField(privateKey, { privateKey = it; error = privateKeyValidationError(it) }, label = { Text(tr("Paste private key", "粘贴私钥")) }, textStyle = mono14(), visualTransformation = PasswordVisualTransformation(), minLines = 2, maxLines = 4, enabled = enabled, shape = TfFieldShape, colors = tfFieldColors(), modifier = Modifier.fillMaxWidth())
                Text(tr("OpenSSH or PEM private key, up to 256 KiB.", "支持 OpenSSH 或 PEM 格式私钥，最大 256 KiB。"), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(passphrase, { passphrase = it; error = null }, label = { Text(tr("Key passphrase (optional)", "密钥口令（可选）")) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = enabled, shape = TfFieldShape, colors = tfFieldColors(), modifier = Modifier.fillMaxWidth())
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(saveLogin, { saveLogin = it }, enabled = enabled)
                Text(tr("Save login credentials on this device", "在此设备上保存登录凭据"), Modifier.weight(1f))
            }
            Text(tr("Saved login credentials are encrypted. Otherwise, you will be asked again when reconnecting.", "保存的登录凭据会加密存储；若不保存，下次重连时需要重新输入。"), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { advanced = !advanced }, enabled = enabled) { Text(if (advanced) tr("Hide advanced settings", "隐藏高级设置") else tr("Advanced settings", "高级设置")) }
            if (advanced) {
                OutlinedTextField(home, { home = it; error = null }, label = { Text(tr("T3 data directory", "T3 数据目录")) }, textStyle = mono14(), singleLine = true, enabled = enabled, shape = TfFieldShape, colors = tfFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(executable, { executable = it; error = null }, label = { Text(tr("T3 executable (optional)", "T3 可执行文件路径（可选）")) }, textStyle = mono14(), singleLine = true, enabled = enabled, shape = TfFieldShape, colors = tfFieldColors(), modifier = Modifier.fillMaxWidth())
            }
            if (busy) Row(verticalAlignment = Alignment.CenterVertically) { Md3MorphingLoadingIndicator(size = 20.dp); Spacer(Modifier.width(8.dp)); Text(attempt.message.ifBlank { tr("Testing connection…", "正在测试连接…") }) }
            shownError?.let { Text(it, color = Tf.colors.red, modifier = Modifier.bringIntoViewRequester(errorReveal)) }
        }
    }
    val confirm: @Composable () -> Unit = {
        Button(enabled = enabled, onClick = {
            val parsedPort = port.toIntOrNull()
            error = sshInputValidationError(SshConnectionInput(name, host, username, parsedPort ?: 0, method, password, privateKey, passphrase, t3Home = home))
            if (error == null && parsedPort != null) connect(SshConnectionInput(
                name = name.trim(), host = host.trim(), username = username.trim(), port = parsedPort,
                authMethod = method, password = if (method == SshAuthMethod.Password) password else "",
                privateKey = if (method == SshAuthMethod.PrivateKey) privateKey else "",
                passphrase = if (method == SshAuthMethod.PrivateKey) passphrase else "", rememberCredentials = saveLogin,
                t3Home = home.trim(), executable = executable.trim(), savedEnvironmentId = initial?.savedEnvironmentId,
                nameAtStart = initial?.nameAtStart,
            ))
        }) {
            if (busy) { Md3MorphingLoadingIndicator(size = 16.dp, color = Tf.colors.onAccent); Spacer(Modifier.width(8.dp)) }
            Text(if (busy) tr("Testing connection…", "正在测试连接…") else tr("Connect", "连接"))
        }
    }
    val cancel: @Composable () -> Unit = { TextButton(onClick = dismiss) { Text(tr("Cancel", "取消"), color = Tf.colors.muted) } }
    if (wide) SshWideDialog(dismiss, AdaptiveSpec.DialogSshWidth.dp, TfIcons.Terminal, title, scroll, body, confirm, cancel)
    else AlertDialog(onDismissRequest = dismiss, containerColor = Tf.colors.sheet, shape = RoundedCornerShape(28.dp), icon = { Icon(TfIcons.Terminal, null, tint = Tf.colors.accent) }, title = { Text(title) }, text = body, confirmButton = confirm, dismissButton = cancel)
}

private const val TWO_COLUMN_MAX_FONT_SCALE = 1.15f
private const val SSH_DIALOG_MAX_HEIGHT_DP = 720
private const val SSH_DIALOG_WINDOW_MARGIN_DP = 48

/**
 * [AlertDialog]'s content on a [width]dp frame for windows from 600dp: at most 720dp (and 48dp less than the window) high, the [body]
 * scrolls inside it (state [scroll]) and the actions stay pinned below, so the primary action is always on screen (also with the keyboard
 * open and at large font scales). A hairline marks the header and footer edges while the body can still scroll that way.
 * Dismisses on Back, scrim tap and Escape like the AlertDialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SshWideDialog(
    dismiss: () -> Unit, width: Dp, icon: ImageVector, title: String, scroll: ScrollState, body: @Composable () -> Unit, confirm: @Composable () -> Unit, cancel: @Composable () -> Unit,
) {
    val c = Tf.colors
    val window = windowSizeDp()
    // On a separating or half-open fold the dialog sits centred in one half, as TfAdaptiveSheet's does (see dialogRegion); a flat window changes nothing.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val imeVisible by remember(imeInsets, density) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }
    val region = dialogRegion(window.width.value, window.height.value, LocalFold.current, rtl, imeVisible)
    val flatMaxHeight = minOf(SSH_DIALOG_MAX_HEIGHT_DP.toFloat(), window.height.value - SSH_DIALOG_WINDOW_MARGIN_DP)
    val maxHeight = (if (region == null) flatMaxHeight else minOf(flatMaxHeight, (region.height - 2 * DialogMarginDp).coerceAtLeast(0f))).dp
    val maxWidth = dialogMaxWidthDp(width.value, region).dp
    // The keyboard only needs making room for when the dialog spans the window's height; in a tabletop top half it sits below.
    val imeAware = region == null || region.height >= window.height.value
    // The region is in window coordinates (left and right, as the hinge is), so the padding must not mirror in RTL.
    val outer = if (region == null) Modifier else Modifier.fillMaxSize()
        .absolutePadding(left = region.left.dp, top = region.top.dp, right = (window.width.value - region.right).dp, bottom = (window.height.value - region.bottom).dp)
        // The region's Box covers the window, so outside taps arrive here (the window's own outside-tap never fires); taps on the dialog are consumed below.
        .pointerInput(dismiss) { detectTapGestures { dismiss() } }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(outer, contentAlignment = Alignment.Center) {
            Surface(
                Modifier.padding(horizontal = 24.dp).widthIn(max = maxWidth).fillMaxWidth().heightIn(max = maxHeight)
                    .then(if (imeAware) Modifier.imePadding() else Modifier)
                    .then(if (region == null) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { } })
                    .onPreviewKeyEvent { if (it.key == Key.Escape && it.type == KeyEventType.KeyUp) { dismiss(); true } else false },
                shape = RoundedCornerShape(28.dp), color = c.sheet, contentColor = c.text, tonalElevation = 0.dp,
            ) {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
                    Icon(icon, null, Modifier.align(Alignment.CenterHorizontally), tint = c.accent)
                    Text(title, Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineSmall)
                    // Fixed 1dp slots that only change colour, so showing a hairline never changes the body's height (and so its own scroll range).
                    Box(Modifier.fillMaxWidth().height(1.dp).background(if (scroll.canScrollBackward) c.line else Color.Transparent))
                    Box(Modifier.weight(1f, fill = false)) { body() }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(if (scroll.canScrollForward) c.line else Color.Transparent))
                    FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), itemVerticalAlignment = Alignment.CenterVertically) { cancel(); confirm() }
                }
            }
        }
    }
}

@Composable
internal fun SshHostKeyDialog(key: SshHostKey, trust: () -> Unit, cancel: () -> Unit) {
    val scroll = rememberScrollState()
    val body: @Composable () -> Unit = {
        Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Confirm this fingerprint with the server before sending your login credentials.", "在发送登录凭据之前，请先与服务器核对此指纹。"), color = Tf.colors.muted)
            SelectionContainer { Text("${key.host}:${key.port}\n${key.keyType}\n${key.fingerprint}", style = TrefoilType.code, modifier = Modifier.fillMaxWidth().background(Tf.colors.s1, RoundedCornerShape(14.dp)).border(1.dp, Tf.colors.line, RoundedCornerShape(14.dp)).padding(12.dp)) }
            Text(tr("On the server, compare with:", "在服务器上运行以下命令进行比对："))
            SelectionContainer { Text("for key in /etc/ssh/ssh_host_*_key.pub; do ssh-keygen -lf \"\$key\" -E sha256; done", style = TrefoilType.code, modifier = Modifier.fillMaxWidth().background(Tf.colors.s1, RoundedCornerShape(14.dp)).border(1.dp, Tf.colors.line, RoundedCornerShape(14.dp)).padding(12.dp)) }
            Text(tr("Trust only if the key type and SHA256 fingerprint match.", "仅当密钥类型与 SHA256 指纹完全匹配时才选择信任。"))
        }
    }
    val trustButton: @Composable () -> Unit = { Button(onClick = trust) { Text(tr("Trust and connect", "信任并连接")) } }
    val cancelButton: @Composable () -> Unit = { TextButton(onClick = cancel) { Text(tr("Cancel", "取消"), color = Tf.colors.muted) } }
    // 520dp from 600dp so the fingerprint and the command do not wrap inside a token; the phone keeps the AlertDialog.
    val titleText = tr("Verify SSH host key", "验证 SSH 主机密钥")
    if (usesDialog(windowSizeDp().width.value)) SshWideDialog(cancel, AdaptiveSpec.DialogHostKeyWidth.dp, TfIcons.Shield, titleText, scroll, body, trustButton, cancelButton)
    else AlertDialog(onDismissRequest = cancel, containerColor = Tf.colors.sheet, shape = RoundedCornerShape(28.dp), icon = { Icon(TfIcons.Shield, null, tint = Tf.colors.accent) }, title = { Text(titleText) }, text = body, confirmButton = trustButton, dismissButton = cancelButton)
}
