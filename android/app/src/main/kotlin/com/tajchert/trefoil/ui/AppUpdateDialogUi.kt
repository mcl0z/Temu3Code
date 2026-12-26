package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ServerUpdateState
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfTooltip
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

/**
 * Root startup host mounted once inside `TrefoilApp`:
 * 1. Renders [AppUpdateAnnouncementDialog] automatically whenever [AppUpdateController] discovers a newer GitHub release
 *    on startup (or first launch after an upgrade, or manual open from Settings / Sidebar).
 * 2. Mirrors official T3 Code startup update awareness for connected machines: if the client itself is up-to-date
 *    but the connected machine reports available T3 Server or CLI Provider updates, prompts once per session.
 */
@Composable
internal fun AppUpdateLaunchHost(
    clientState: ClientState,
) {
    val appUpdate = LocalAppUpdateUi.current
    val machineUpdateCount = currentMachineUpdateCount(clientState)
    var showMachineUpdateSheet by rememberSaveable { mutableStateOf(false) }

    val envId = clientState.environment?.id
    val serverTarget = (LocalServerUpdate.current?.view?.update as? ServerUpdateState.Checked)?.check?.targetVersion.orEmpty()
    val machinePromptSignature = if (envId != null && clientState.connection == ConnectionStatus.Connected && machineUpdateCount > 0) {
        "$envId:$serverTarget:$machineUpdateCount"
    } else {
        ""
    }
    var lastAutoPromptedMachineSig by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(machinePromptSignature, appUpdate?.state?.checkedOnce, appUpdate?.state?.modalMode) {
        if (machinePromptSignature.isNotEmpty() &&
            machinePromptSignature != lastAutoPromptedMachineSig &&
            (appUpdate == null || (appUpdate.state.checkedOnce && appUpdate.state.modalMode == AppUpdateModalMode.Hidden && !appUpdate.state.hasAppUpdate))
        ) {
            lastAutoPromptedMachineSig = machinePromptSignature
            showMachineUpdateSheet = true
        }
    }

    if (appUpdate != null && appUpdate.state.modalMode != AppUpdateModalMode.Hidden) {
        AppUpdateAnnouncementDialog(
            ui = appUpdate,
            clientState = clientState,
            machineUpdateCount = machineUpdateCount,
            onOpenMachineUpdates = if (machineUpdateCount > 0) {
                {
                    appUpdate.onDismissModal()
                    showMachineUpdateSheet = true
                }
            } else {
                null
            },
        )
    } else if (showMachineUpdateSheet) {
        CurrentMachineUpdateDialog(
            state = clientState,
            onClose = { showMachineUpdateSheet = false },
        )
    }
}

/**
 * Compact official-T3-style sidebar update indicator pill/button.
 * Appears automatically when a new Temu3Code release or connected machine server/provider update is available.
 */
@Composable
internal fun SidebarUpdateIndicatorButton(
    clientState: ClientState,
    compactIconOnly: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val appUpdate = LocalAppUpdateUi.current
    val machineCount = currentMachineUpdateCount(clientState)
    val hasAppUpdate = appUpdate?.state?.hasAppUpdate == true
    val latestTag = appUpdate?.state?.latestRelease?.tagName
    if (!hasAppUpdate && machineCount <= 0) return

    var openLocalMachineDialog by remember { mutableStateOf(false) }
    val c = Tf.colors
    val pillLabel = when {
        hasAppUpdate && latestTag != null -> tr("Update $latestTag", "新版本 $latestTag")
        machineCount > 0 -> tr("$machineCount update(s)", "$machineCount 项更新")
        else -> tr("Update available", "有可用更新")
    }
    val tooltipText = when {
        hasAppUpdate && machineCount > 0 -> tr(
            "Temu3Code $latestTag & $machineCount machine update(s) available",
            "发现 Temu3Code $latestTag 及 $machineCount 项机器更新",
        )
        hasAppUpdate -> tr(
            "Temu3Code $latestTag is ready — view release notes & download",
            "发现新版本 Temu3Code $latestTag — 点击查看公告并下载",
        )
        else -> tr(
            "$machineCount server/provider update(s) on current machine",
            "当前设备有 $machineCount 项服务端/Provider 更新可用",
        )
    }
    val onClick = {
        if (hasAppUpdate) {
            appUpdate.onOpenModal()
        } else {
            openLocalMachineDialog = true
        }
    }

    TfTooltip(tooltipText) {
        if (compactIconOnly) {
            val shape = RoundedCornerShape(8.dp)
            Box(
                modifier
                    .size(28.dp)
                    .clip(shape)
                    .background(c.blue.copy(alpha = 0.16f))
                    .focusRing(shape)
                    .handPointer()
                    .clickable(role = Role.Button, onClickLabel = tooltipText, onClick = onClick)
                    .testTag("sidebar-update-pill"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TfIcons.Refresh, contentDescription = tooltipText, modifier = Modifier.size(15.dp), tint = c.blue)
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 3.dp, end = 3.dp)
                        .size(6.dp)
                        .background(c.blue, CircleShape),
                )
            }
        } else {
            val shape = RoundedCornerShape(999.dp)
            Surface(
                onClick = onClick,
                shape = shape,
                color = c.blue.copy(alpha = 0.15f),
                border = BorderStroke(1.dp, c.blue.copy(alpha = 0.38f)),
                modifier = modifier.focusRing(shape).handPointer().testTag("sidebar-update-pill"),
            ) {
                Row(
                    Modifier.heightIn(min = 26.dp).padding(horizontal = 9.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(Modifier.size(6.dp).background(c.blue, CircleShape))
                    Text(
                        text = pillLabel,
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                        color = c.blue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (openLocalMachineDialog) {
        CurrentMachineUpdateDialog(
            state = clientState,
            onClose = { openLocalMachineDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppUpdateAnnouncementDialog(
    ui: AppUpdateUi,
    clientState: ClientState,
    machineUpdateCount: Int = 0,
    onOpenMachineUpdates: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val uriHandler = LocalUriHandler.current
    val st = ui.state
    val mode = st.modalMode
    val hasUpdate = st.hasAppUpdate
    val latest = st.latestRelease

    val heading = when {
        mode == AppUpdateModalMode.UpdateAvailable && latest != null ->
            tr("New version ${latest.tagName} available", "发现新版本 ${latest.tagName}")
        mode == AppUpdateModalMode.WhatsNew ->
            tr("What's new in ${st.currentTag}", "已更新至 ${st.currentTag} · 更新公告")
        else ->
            tr("Updates & Announcements", "更新与版本公告")
    }
    val subheading = when {
        mode == AppUpdateModalMode.UpdateAvailable && latest != null -> {
            val age = formatReleasePublishedDate(latest.publishedAtIso)
            val base = "${st.currentTag} → ${latest.tagName}"
            if (age != null) "$base · $age" else base
        }
        mode == AppUpdateModalMode.WhatsNew ->
            tr("Highlights & improvements in this release", "本次版本更新的核心特性与优化")
        else ->
            tr("Current build: ${st.currentTag}", "当前运行版本：${st.currentTag}")
    }

    val entriesToRender: List<AppReleaseEntry> = remember(mode, st.missedReleases, st.recentReleases, st.currentTag) {
        when (mode) {
            AppUpdateModalMode.UpdateAvailable ->
                st.missedReleases.ifEmpty { listOfNotNull(st.latestRelease) }
            AppUpdateModalMode.WhatsNew ->
                listOf(
                    st.recentReleases.firstOrNull { it.tagName.equals(st.currentTag, ignoreCase = true) }
                        ?: builtInCurrentReleaseEntry(),
                )
            AppUpdateModalMode.ReleaseHistory, AppUpdateModalMode.Hidden ->
                st.recentReleases.ifEmpty { listOf(builtInCurrentReleaseEntry()) }
        }
    }

    TfAdaptiveSheet(
        onDismiss = ui.onDismissModal,
        dialogMaxWidth = 580.dp,
        dialogMaxHeight = 640.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .testTag("app-update-announcement-dialog"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header row
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (hasUpdate) c.blue.copy(alpha = 0.16f) else c.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (hasUpdate) TfIcons.Refresh else TfIcons.Sparkle,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (hasUpdate) c.blue else c.accent,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(heading, style = TrefoilType.rowTitle.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), color = c.text)
                    Text(subheading, style = TrefoilType.mono.copy(fontSize = 12.sp), color = if (hasUpdate) c.blue else c.muted)
                }
                if (mode == AppUpdateModalMode.ReleaseHistory) {
                    TfPill(
                        label = if (st.checking) tr("Checking…", "检查中…") else tr("Check now", "检查更新"),
                        icon = TfIcons.Refresh,
                        enabled = !st.checking,
                        onClick = ui.onCheckNow,
                    )
                }
            }

            if (st.manualUpToDateNotice && !hasUpdate) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = c.green.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, c.green.copy(alpha = 0.35f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.green)
                        Text(
                            tr("You are running the latest version (${st.currentTag}).", "当前已是最新版本（${st.currentTag}）。"),
                            style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                            color = c.text,
                        )
                    }
                }
            } else if (st.checkError != null && mode == AppUpdateModalMode.ReleaseHistory) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = c.amber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, c.amber.copy(alpha = 0.35f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            tr("Update check failed: ${st.checkError}", "检查更新失败：${st.checkError}"),
                            Modifier.weight(1f),
                            style = TrefoilType.meta,
                            color = c.amber,
                        )
                        TextButton(onClick = ui.onCheckNow, enabled = !st.checking) {
                            Text(tr("Retry", "重试"), color = c.amber)
                        }
                    }
                }
            }

            // Connected machine Server / CLI Provider update callout (official T3 UpdateEverything link)
            if (machineUpdateCount > 0 && onOpenMachineUpdates != null) {
                val machineName = clientState.environment?.name ?: tr("current machine", "当前设备")
                Surface(
                    onClick = onOpenMachineUpdates,
                    shape = RoundedCornerShape(12.dp),
                    color = c.blue.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, c.blue.copy(alpha = 0.34f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(7.dp).background(c.blue, CircleShape))
                        Text(
                            tr(
                                "$machineName also has $machineUpdateCount server/provider update(s) ready",
                                "已连接设备「$machineName」另有 $machineUpdateCount 项服务端 / Provider 更新可用",
                            ),
                            Modifier.weight(1f),
                            style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                            color = c.text,
                        )
                        Icon(TfIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.blue)
                    }
                }
            }

            HorizontalDivider(color = c.line)

            // Scrollable multi-version Markdown release notes area
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                entriesToRender.forEachIndexed { idx, entry ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = c.s1,
                        border = BorderStroke(1.dp, c.line),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (idx == 0 && hasUpdate) c.blue.copy(alpha = 0.18f) else c.s2,
                                    ) {
                                        Text(
                                            entry.tagName,
                                            Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            style = TrefoilType.mono.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                            color = if (idx == 0 && hasUpdate) c.blue else c.accent,
                                        )
                                    }
                                    if (entry.title.isNotBlank() && !entry.title.equals(entry.tagName, ignoreCase = true)) {
                                        Text(
                                            entry.title,
                                            style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                                            color = c.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                formatReleasePublishedDate(entry.publishedAtIso)?.let { dateLabel ->
                                    Text(dateLabel, style = TrefoilType.meta.copy(fontSize = 11.5.sp), color = c.muted)
                                }
                            }

                            val notesBody = entry.bodyMarkdown.ifBlank {
                                tr("See GitHub release page for full details.", "前往 GitHub Release 页面查看完整详情。")
                            }
                            MarkdownContent(
                                text = notesBody,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = c.line)

            // Footer action buttons
            if (hasUpdate && latest != null) {
                val primaryAsset = latest.primaryAsset
                val secondaryAsset = latest.secondaryAsset
                val primaryLabel = when {
                    primaryAsset != null && st.platform == AppUpdatePlatform.Android -> {
                        val sizePart = primaryAsset.formattedSize?.let { " ($it)" }.orEmpty()
                        tr("Download APK$sizePart", "下载 APK 更新$sizePart")
                    }
                    primaryAsset != null && primaryAsset.name.endsWith(".msi", ignoreCase = true) -> {
                        val sizePart = primaryAsset.formattedSize?.let { " ($it)" }.orEmpty()
                        tr("Download MSI$sizePart", "下载 MSI 安装包$sizePart")
                    }
                    primaryAsset != null -> {
                        val sizePart = primaryAsset.formattedSize?.let { " ($it)" }.orEmpty()
                        tr("Download ${primaryAsset.name}$sizePart", "下载更新包$sizePart")
                    }
                    else -> tr("Download on GitHub", "前往 GitHub 下载更新")
                }

                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { ui.onSkipVersion(latest.tagName) }) {
                            Text(tr("Skip ${latest.tagName}", "跳过此版本"), color = c.muted)
                        }
                        TextButton(onClick = { runCatching { uriHandler.openUri(latest.htmlUrl) } }) {
                            Text("GitHub", color = c.muted)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = ui.onDismissModal,
                            border = BorderStroke(1.dp, c.line),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text),
                        ) {
                            Text(tr("Later", "稍后"))
                        }
                        if (secondaryAsset != null) {
                            OutlinedButton(
                                onClick = { runCatching { uriHandler.openUri(secondaryAsset.downloadUrl) } },
                                border = BorderStroke(1.dp, c.line),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text),
                            ) {
                                Text(tr("Portable ZIP", "便携版 ZIP"))
                            }
                        }
                        Button(
                            onClick = {
                                val targetUrl = primaryAsset?.downloadUrl ?: latest.htmlUrl
                                runCatching { uriHandler.openUri(targetUrl) }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                        ) {
                            Text(primaryLabel)
                        }
                    }
                }
            } else {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (mode == AppUpdateModalMode.WhatsNew && st.recentReleases.size > 1) {
                            TextButton(onClick = ui.onOpenHistory) {
                                Text(tr("Release history", "历史版本公告"), color = c.accent)
                            }
                        }
                        TextButton(
                            onClick = {
                                val url = entriesToRender.firstOrNull()?.htmlUrl ?: TEMU3CODE_GITHUB_RELEASES_HTML
                                runCatching { uriHandler.openUri(url) }
                            },
                        ) {
                            Text(tr("View on GitHub", "在 GitHub 查看"), color = c.muted)
                        }
                    }
                    Button(
                        onClick = ui.onDismissModal,
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    ) {
                        Text(if (mode == AppUpdateModalMode.WhatsNew) tr("Got it", "知道了") else tr("Close", "关闭"))
                    }
                }
            }
        }
    }
}
