package com.tajchert.trefoil.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.PeerLinksBanner
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.PeerLinkAccess
import com.tajchert.trefoil.core.model.PeerLinkStatus
import com.tajchert.trefoil.core.model.PeerLinkSummary
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.peerLinkCandidateUrls
import com.tajchert.trefoil.ui.Md3ContainedLoadingIndicator
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.tr

@Composable
internal fun PeerLinksSettingsSection(
    state: ClientState,
    actions: SettingsActions,
) {
    val c = Tf.colors
    val peerState = actions.peerLinksState
    val connected = state.connection == ConnectionStatus.Connected
    val currentEnv = state.environment
    val canRead = connected && state.peerLinksSupported && state.canReadAccess
    val canManage = connected && state.peerLinksSupported && state.canWriteAccess

    var selectedAccess by rememberSaveable { mutableStateOf(PeerLinkAccess.FullAccess) }
    var bidirectional by rememberSaveable { mutableStateOf(true) }
    var showManualForm by rememberSaveable { mutableStateOf(false) }
    var manualUrl by rememberSaveable { mutableStateOf("") }
    var manualCode by rememberSaveable { mutableStateOf("") }
    var revealCode by remember { mutableStateOf(false) }
    var manualExpectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var manualExpectedLabel by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingUnlink by remember { mutableStateOf<PeerLinkSummary?>(null) }

    LaunchedEffect(currentEnv?.id, connected, state.peerLinksSupported, state.canReadAccess) {
        if (canRead) {
            actions.onRefreshPeerLinks(false)
        }
    }

    // Auto-open manual fallback form with prefilled URL when automatic pairing code minting fails.
    val banner = peerState.banner
    LaunchedEffect(banner?.fallbackEnvironmentId, banner?.fallbackUrl) {
        val fallbackId = banner?.fallbackEnvironmentId ?: return@LaunchedEffect
        val fallbackEnv = actions.savedEnvironments.firstOrNull { it.id == fallbackId }
        if (!banner.fallbackUrl.isNullOrBlank()) {
            manualUrl = banner.fallbackUrl
        }
        manualExpectedId = fallbackId
        manualExpectedLabel = fallbackEnv?.name
        showManualForm = true
    }

    val otherMachines = remember(actions.savedEnvironments, currentEnv?.id) {
        actions.savedEnvironments.filter { it.id != currentEnv?.id }
    }
    val activeLinkedIds = remember(peerState.links) {
        peerState.links.filter { it.status != PeerLinkStatus.Expired }.mapTo(HashSet()) { it.environmentId }
    }
    val savedNames = remember(actions.savedEnvironments) {
        actions.savedEnvironments.associate { it.id to it.name }
    }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("peer-links-settings"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Overview card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = c.s1,
            border = BorderStroke(1.dp, c.line),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            currentEnv?.name ?: tr("No active machine", "未连接设备"),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            when {
                                !connected -> tr("Connect to a machine to view and manage its linked environments.", "请先连接到设备以查看和管理它的设备互联。")
                                !state.peerLinksSupported -> tr("This server has not enabled linked environments.", "当前服务端未开启设备互联能力。")
                                !state.canReadAccess -> tr("This session lacks access:read scope to inspect peer links.", "当前会话缺少 access:read 权限，无法读取互联列表。")
                                !state.canWriteAccess -> tr("Read-only session (missing access:write). Pair with full permissions to link or unlink.", "当前为只读会话（缺少 access:write），重新配对后可新增或解绑互联。")
                                else -> tr("Link machines so you can move threads (with uncommitted code) via \"Continue on another machine\" and run models there.", "建立设备互联后，可在对话菜单点「在其他设备上继续」把聊天与未提交代码迁到目标机换模型续跑。")
                            },
                            style = TrefoilType.meta,
                            color = c.muted,
                        )
                    }
                    if (canRead) {
                        OutlinedButton(
                            onClick = { actions.onRefreshPeerLinks(true) },
                            enabled = !peerState.loading,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, c.line),
                        ) {
                            if (peerState.loading) {
                                Md3MorphingLoadingIndicator(size = 16.dp, color = c.accent)
                            } else {
                                Icon(TfIcons.Refresh, null, Modifier.size(16.dp), tint = c.text)
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Refresh", "刷新"), color = c.text, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // Feedback banner
        if (banner != null) {
            PeerLinksFeedbackBanner(banner = banner, onDismiss = actions.onClearPeerLinksBanner)
        }

        // Existing peer links card
        if (canRead) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = c.s1,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            tr("Linked machines", "已互联设备"),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = c.text,
                        )
                        if (peerState.loaded) {
                            Text(
                                "${peerState.links.size}",
                                style = TrefoilType.meta,
                                color = c.muted,
                            )
                        }
                    }
                    when {
                        peerState.loading && !peerState.loaded -> {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Md3ContainedLoadingIndicator()
                                Spacer(Modifier.width(12.dp))
                                Text(tr("Probing linked machines…", "正在探测已互联设备…"), style = TrefoilType.meta, color = c.muted)
                            }
                        }
                        peerState.loadError != null && peerState.links.isEmpty() -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(peerState.loadError, style = MaterialTheme.typography.bodySmall, color = c.red)
                                OutlinedButton(
                                    onClick = { actions.onRefreshPeerLinks(true) },
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text(tr("Retry", "重试"), color = c.text)
                                }
                            }
                        }
                        peerState.links.isEmpty() -> {
                            Text(
                                tr("No linked machines on this host yet. Pick a saved machine below for one-tap bidirectional linking.", "当前宿主机还没有已互联设备。可直接点击下方已保存设备进行一键双向互联。"),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.muted,
                            )
                        }
                        else -> {
                            peerState.links.forEachIndexed { idx, link ->
                                if (idx > 0) HorizontalDivider(color = c.line.copy(alpha = 0.6f))
                                PeerLinkItemRow(
                                    link = link,
                                    displayName = savedNames[link.environmentId] ?: link.label,
                                    canManage = canManage,
                                    busy = link.environmentId in peerState.busyTargets,
                                    onRequestUnlink = { pendingUnlink = link },
                                )
                            }
                        }
                    }
                }
            }
        }

        // One-tap link saved machines card
        if (canManage) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = c.s1,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            tr("Quick link saved machines", "一键互联已保存设备"),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = c.text,
                        )
                        Text(
                            tr("Automatically mints one-use pairing codes over your saved sessions — no manual copy-paste required.", "通过已保存会话自动下发一次性配对码，无需切回原版客户端手抄配对码。"),
                            style = TrefoilType.meta,
                            color = c.muted,
                        )
                    }

                    // Access tier selector
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("Access level", "互联权限级别"), style = TrefoilType.meta, color = c.muted)
                        PeerAccessChipRow(
                            selected = selectedAccess,
                            onSelect = { selectedAccess = it },
                        )
                    }

                    // Bidirectional toggle
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.s2)
                            .clickable { bidirectional = !bidirectional }
                            .handPointer(true)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                tr("Link both ways automatically", "同时反向互联（双向打通）"),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = c.text,
                            )
                            Text(
                                tr("Allow both machines to hand off threads to each other in one step.", "两台设备互相建立连接，任意一端都能直接把对话迁给对方。"),
                                style = TrefoilType.meta,
                                color = c.muted,
                            )
                        }
                        Switch(
                            checked = bidirectional,
                            onCheckedChange = { bidirectional = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = c.onAccent,
                                checkedTrackColor = c.accent,
                                uncheckedThumbColor = c.muted,
                                uncheckedTrackColor = c.s1,
                                uncheckedBorderColor = c.line,
                            ),
                        )
                    }

                    if (otherMachines.isEmpty()) {
                        Text(
                            tr("Add another machine in Temu3Code first, or link by address below.", "请先在设备列表中添加另一台设备，或在下方手动输入地址互联。"),
                            style = MaterialTheme.typography.bodySmall,
                            color = c.muted,
                        )
                    } else {
                        otherMachines.forEachIndexed { idx, target ->
                            if (idx > 0) HorizontalDivider(color = c.line.copy(alpha = 0.6f))
                            SavedMachineLinkRow(
                                target = target,
                                alreadyLinked = target.id in activeLinkedIds,
                                bidirectional = bidirectional,
                                busy = target.id in peerState.busyTargets,
                                onLink = { actions.onLinkSavedMachine(target, selectedAccess, bidirectional) },
                                onManualPrefill = {
                                    manualUrl = peerLinkCandidateUrls(target).firstOrNull().orEmpty()
                                    manualExpectedId = target.id
                                    manualExpectedLabel = target.name
                                    showManualForm = true
                                },
                            )
                        }
                    }
                }
            }

            // Manual address + pairing code fallback card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = c.s1,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showManualForm = !showManualForm }
                            .handPointer(true)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(TfIcons.Link, null, Modifier.size(18.dp), tint = c.accent)
                        Column(Modifier.weight(1f)) {
                            Text(
                                tr("Link manually with address & pairing code", "手动输入地址与配对码互联"),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = c.text,
                            )
                            Text(
                                tr("Fallback for machines not saved here, SSH-only entries, or older servers.", "适合未保存设备、仅配置 SSH 隧道的机器或不支持自动配对码的旧服务端。"),
                                style = TrefoilType.meta,
                                color = c.muted,
                            )
                        }
                        Icon(
                            if (showManualForm) TfIcons.ChevronUp else TfIcons.ChevronDown,
                            null,
                            Modifier.size(18.dp),
                            tint = c.muted,
                        )
                    }

                    AnimatedVisibility(visible = showManualForm) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HorizontalDivider(color = c.line.copy(alpha = 0.6f))
                            if (!manualExpectedLabel.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        tr("Target: $manualExpectedLabel", "目标设备：$manualExpectedLabel"),
                                        style = TrefoilType.meta,
                                        color = c.accent,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = {
                                        manualExpectedId = null
                                        manualExpectedLabel = null
                                    }) {
                                        Text(tr("Clear target", "清除限定"), color = c.muted, fontSize = 12.sp)
                                    }
                                }
                            }
                            val fieldColors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = c.accent,
                                unfocusedBorderColor = c.line,
                                focusedTextColor = c.text,
                                unfocusedTextColor = c.text,
                                cursorColor = c.accent,
                            )
                            OutlinedTextField(
                                value = manualUrl,
                                onValueChange = {
                                    manualUrl = it
                                    if (manualExpectedId != null && it.isBlank()) {
                                        manualExpectedId = null
                                        manualExpectedLabel = null
                                    }
                                },
                                label = { Text(tr("Peer address (HTTPS or Tailscale)", "对端地址（HTTPS 或 Tailscale）")) },
                                placeholder = { Text("https://peer.example.com 或 http://100.x.x.x:3773") },
                                singleLine = true,
                                enabled = !peerState.manualBusy,
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = manualCode,
                                onValueChange = { manualCode = it },
                                label = { Text(tr("One-time pairing code (t3 pair)", "一次性配对码（目标机执行 t3 pair）")) },
                                placeholder = { Text("XXXX-XXXX-XXXX") },
                                singleLine = true,
                                enabled = !peerState.manualBusy,
                                visualTransformation = if (revealCode) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    TfIconButton(
                                        icon = if (revealCode) TfIcons.EyeOff else TfIcons.Eye,
                                        label = if (revealCode) tr("Hide code", "隐藏配对码") else tr("Show code", "显示配对码"),
                                        onClick = { revealCode = !revealCode },
                                        iconSize = 18.dp,
                                        tint = c.muted,
                                    )
                                },
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Button(
                                    onClick = {
                                        actions.onLinkManualPeer(
                                            manualUrl,
                                            manualCode,
                                            selectedAccess,
                                            manualExpectedId,
                                            manualExpectedLabel,
                                        ) {
                                            manualCode = ""
                                            manualExpectedId = null
                                            manualExpectedLabel = null
                                        }
                                    },
                                    enabled = !peerState.manualBusy && manualUrl.isNotBlank() && manualCode.isNotBlank(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = c.accent,
                                        contentColor = c.onAccent,
                                    ),
                                ) {
                                    if (peerState.manualBusy) {
                                        Md3MorphingLoadingIndicator(size = 16.dp, color = c.onAccent)
                                        Spacer(Modifier.width(8.dp))
                                        Text(tr("Linking…", "互联中…"))
                                    } else {
                                        Text(tr("Link machine", "建立互联"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val unlinkTarget = pendingUnlink
    if (unlinkTarget != null) {
        val unlinkName = savedNames[unlinkTarget.environmentId] ?: unlinkTarget.label
        AlertDialog(
            onDismissRequest = { pendingUnlink = null },
            containerColor = c.sheet,
            titleContentColor = c.text,
            textContentColor = c.muted,
            title = { Text(tr("Unlink $unlinkName?", "解除与「$unlinkName」的互联？")) },
            text = {
                Text(
                    tr(
                        "Threads on ${currentEnv?.name ?: "this machine"} will no longer be able to hand off to $unlinkName until linked again.",
                        "解除后，${currentEnv?.name ?: "当前设备"} 将无法把对话迁移到「$unlinkName」，需要重新互联后恢复。",
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingUnlink = null
                    actions.onUnlinkPeer(unlinkTarget.environmentId, unlinkName)
                }) {
                    Text(tr("Unlink", "解除互联"), color = c.red)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnlink = null }) {
                    Text(tr("Cancel", "取消"), color = c.text)
                }
            },
        )
    }
}

@Composable
private fun PeerLinksFeedbackBanner(
    banner: PeerLinksBanner,
    onDismiss: () -> Unit,
) {
    val c = Tf.colors
    val tint = if (banner.isError) c.red else c.green
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tint.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                banner.message,
                style = MaterialTheme.typography.bodySmall,
                color = c.text,
                modifier = Modifier.weight(1f),
            )
            TfIconButton(
                icon = TfIcons.Close,
                label = tr("Dismiss", "关闭"),
                onClick = onDismiss,
                iconSize = 16.dp,
                tint = c.muted,
            )
        }
    }
}

@Composable
private fun PeerLinkItemRow(
    link: PeerLinkSummary,
    displayName: String,
    canManage: Boolean,
    busy: Boolean,
    onRequestUnlink: () -> Unit,
) {
    val c = Tf.colors
    val (statusColor, statusLabel) = when {
        link.status == PeerLinkStatus.Expired -> c.red to tr("Expired", "已过期")
        link.status == PeerLinkStatus.Unreachable -> c.amber to tr("Unreachable", "不可达")
        !link.lastError.isNullOrBlank() -> c.amber to tr("Error", "异常")
        else -> c.green to tr("Reachable", "已连通")
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(statusColor),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    displayName,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                PeerSmallBadge(text = statusLabel, tone = statusColor)
                PeerSmallBadge(text = peerAccessShortLabel(link.access), tone = c.accent)
            }
            if (link.urls.isNotEmpty()) {
                Text(
                    link.urls.joinToString(" · "),
                    style = TrefoilType.meta,
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            link.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                Text(
                    err,
                    style = TrefoilType.meta,
                    color = c.red,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (canManage) {
            if (busy) {
                Md3MorphingLoadingIndicator(size = 18.dp, color = c.accent)
            } else {
                TfIconButton(
                    icon = TfIcons.Disconnect,
                    label = tr("Unlink $displayName", "解除与 $displayName 的互联"),
                    onClick = onRequestUnlink,
                    iconSize = 18.dp,
                    tint = c.red,
                )
            }
        }
    }
}

@Composable
private fun SavedMachineLinkRow(
    target: SavedEnvironment,
    alreadyLinked: Boolean,
    bidirectional: Boolean,
    busy: Boolean,
    onLink: () -> Unit,
    onManualPrefill: () -> Unit,
) {
    val c = Tf.colors
    val candidateUrls = remember(target) { peerLinkCandidateUrls(target) }
    val primaryUrl = candidateUrls.firstOrNull()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(TfIcons.Server, null, Modifier.size(18.dp), tint = if (alreadyLinked) c.green else c.muted)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    target.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (alreadyLinked) {
                    PeerSmallBadge(text = tr("Linked", "已互联"), tone = c.green)
                }
            }
            Text(
                primaryUrl ?: tr("Local/SSH only — tap to link manually", "仅本地/SSH 地址，点击可手动填写 HTTPS/Tailscale 地址"),
                style = TrefoilType.meta,
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (primaryUrl != null) {
            Button(
                onClick = onLink,
                enabled = !busy,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (alreadyLinked) c.s2 else c.accent,
                    contentColor = if (alreadyLinked) c.text else c.onAccent,
                ),
            ) {
                if (busy) {
                    Md3MorphingLoadingIndicator(
                        size = 15.dp,
                        color = if (alreadyLinked) c.accent else c.onAccent,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Linking…", "互联中…"), fontSize = 12.5.sp)
                } else {
                    Text(
                        when {
                            alreadyLinked -> tr("Relink", "更新互联")
                            bidirectional -> tr("Link both", "双向互联")
                            else -> tr("Link", "互联")
                        },
                        fontSize = 12.5.sp,
                    )
                }
            }
        } else {
            OutlinedButton(
                onClick = onManualPrefill,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, c.line),
            ) {
                Text(tr("Manual", "手动填写"), color = c.text, fontSize = 12.5.sp)
            }
        }
    }
}

@Composable
private fun PeerAccessChipRow(
    selected: PeerLinkAccess,
    onSelect: (PeerLinkAccess) -> Unit,
) {
    val c = Tf.colors
    val ordered = remember {
        listOf(
            PeerLinkAccess.FullAccess,
            PeerLinkAccess.Auto,
            PeerLinkAccess.AutoAcceptEdits,
            PeerLinkAccess.ApprovalRequired,
            PeerLinkAccess.ReadOnly,
        )
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ordered.forEach { access ->
            val active = access == selected
            Surface(
                onClick = { onSelect(access) },
                shape = RoundedCornerShape(10.dp),
                color = if (active) c.accentSoft else c.s2,
                border = BorderStroke(1.dp, if (active) c.accent else c.line),
                modifier = Modifier.handPointer(true),
            ) {
                Text(
                    text = peerAccessChipLabel(access),
                    style = TrefoilType.meta.copy(fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (active) c.accent else c.text,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun PeerSmallBadge(text: String, tone: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = tone.copy(alpha = 0.14f),
    ) {
        Text(
            text = text,
            style = TrefoilType.meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
            color = tone,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun peerAccessChipLabel(access: PeerLinkAccess): String = when (access) {
    PeerLinkAccess.FullAccess -> tr("Full access (Handoff)", "完全访问（推荐迁移）")
    PeerLinkAccess.Auto -> tr("Auto", "自动")
    PeerLinkAccess.AutoAcceptEdits -> tr("Auto edits", "自动编辑")
    PeerLinkAccess.ApprovalRequired -> tr("Supervised", "需审批")
    PeerLinkAccess.ReadOnly -> tr("Read-only", "只读")
}

@Composable
private fun peerAccessShortLabel(access: PeerLinkAccess): String = when (access) {
    PeerLinkAccess.FullAccess -> tr("Full access", "完全访问")
    PeerLinkAccess.Auto -> tr("Auto", "自动")
    PeerLinkAccess.AutoAcceptEdits -> tr("Auto edits", "自动编辑")
    PeerLinkAccess.ApprovalRequired -> tr("Supervised", "需审批")
    PeerLinkAccess.ReadOnly -> tr("Read-only", "只读")
}
