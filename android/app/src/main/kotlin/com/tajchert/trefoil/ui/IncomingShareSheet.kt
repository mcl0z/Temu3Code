/* Share-to-chat sheet modelled on T3 Code mobile's share intake (MIT).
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.session.ComposerDraftKey
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

/** Pure-Kotlin limits mirroring platform share intake constraints. */
object ShareLimits {
    const val MAX_TEXT_CHARS = 50_000
    const val MAX_IMAGES = 10
    const val MAX_SOURCE_BYTES = 64L * 1024 * 1024
    const val MAX_URI_CHARS = 2048
}

/** Platform-agnostic representation of validated text/image content shared into the app. */
@Immutable
data class IncomingShareData(
    val text: String? = null,
    val imageUris: List<String> = emptyList(),
    val skipped: Int = 0,
    val truncated: Boolean = false,
) {
    val isEmpty: Boolean get() = text == null && imageUris.isEmpty()
}

/** Pending share waiting for a destination machine and project; [token] distinguishes sequential shares. */
@Immutable
data class PendingShareData(
    val token: Long,
    val share: IncomingShareData,
)

/** Shell-level state bundle for incoming shares; [pending] null hides the sheet. */
@Immutable
data class IncomingShareUi(
    val pending: PendingShareData? = null,
    val onConsume: (token: Long) -> Unit = {},
)

/** Machine option displayed in the incoming share destination picker. */
@Immutable
data class ShareMachine(
    val id: String,
    val name: String,
)

/**
 * Adaptive share destination picker: choose a machine and project, then Continue opens the
 * new-thread composer with the shared text and images staged in that project's draft.
 */
@Composable
internal fun IncomingShareHost(
    ui: IncomingShareUi,
    state: ClientState,
    savedEnvironments: List<SavedEnvironment>,
    onConnect: (SavedEnvironment) -> Unit,
    composerDrafts: ComposerDraftUi,
    onChosen: (projectId: String) -> Unit,
    canAttachImages: Boolean = false,
    onAttachImages: ((ComposerDraftKey, List<String>) -> Unit)? = null,
) {
    val pending = ui.pending ?: return
    key(pending.token) {
        var pickedEnvironment by remember { mutableStateOf<String?>(null) }
        val environmentId = pickedEnvironment?.takeIf { id -> savedEnvironments.any { it.id == id } }
            ?: state.environment?.id
            ?: savedEnvironments.firstOrNull()?.id
        var switchTo by remember { mutableStateOf<String?>(null) }
        var picked by remember(environmentId) { mutableStateOf<String?>(null) }
        val connected = state.environment?.id == environmentId && state.connection == ConnectionStatus.Connected
        val connecting = environmentId != null && !connected && savedEnvironments.any { it.id == environmentId } &&
            (state.environment?.id != environmentId ||
                state.connection == ConnectionStatus.Connecting ||
                state.connection == ConnectionStatus.Reconnecting)
        val projects = if (connected) projectsByRecentActivity(state.projects, projectActivity(state.threads)) else emptyList()
        val projectId = picked?.takeIf { id -> projects.any { it.id == id } } ?: projects.firstOrNull()?.id
        val attachSupported = onAttachImages != null && connected
        val canAttach = attachSupported && canAttachImages
        val imagesBlocked = pending.share.imageUris.isNotEmpty() && attachSupported && !canAttachImages
        val current = state.environment
        fun choose(id: String) {
            pickedEnvironment = id
            switchTo = null
            if (state.environment?.id != id || state.connection != ConnectionStatus.Connected) {
                savedEnvironments.firstOrNull { it.id == id }?.let(onConnect)
            }
        }
        TfAdaptiveSheet(onDismiss = { ui.onConsume(pending.token) }, dialogMaxWidth = 480.dp) {
            IncomingShareContent(
                share = pending.share,
                machines = savedEnvironments.map { ShareMachine(it.id, it.name) },
                machineId = environmentId,
                connecting = connecting,
                connected = connected,
                projects = projects,
                projectId = projectId,
                canAttachImages = canAttach,
                draftsLoaded = composerDrafts.loaded,
                imagesBlocked = imagesBlocked,
                switchTo = savedEnvironments.firstOrNull { it.id == switchTo }?.let { ShareMachine(it.id, it.name) },
                currentName = current?.name,
                onMachine = { id ->
                    val busy = current != null &&
                        current.id != id &&
                        state.connection != ConnectionStatus.Disconnected &&
                        state.connection != ConnectionStatus.Error
                    if (busy) switchTo = id else choose(id)
                },
                onConfirmSwitch = { switchTo?.let(::choose) },
                onCancelSwitch = { switchTo = null },
                onProject = { picked = it },
                onContinue = {
                    val env = environmentId
                    val pid = projectId
                    if (env != null && pid != null) {
                        val draftKey = ComposerDraftKey.NewThread(env, pid)
                        pending.share.text?.let { shared ->
                            val existing = composerDrafts.get(draftKey)?.text.orEmpty()
                            composerDrafts.updateText(
                                draftKey,
                                if (existing.isBlank()) shared else existing.trimEnd() + "\n\n" + shared,
                            )
                        }
                        if (pending.share.imageUris.isNotEmpty() && canAttach) {
                            onAttachImages?.invoke(draftKey, pending.share.imageUris)
                        }
                        onChosen(pid)
                        ui.onConsume(pending.token)
                    }
                },
                onCancel = { ui.onConsume(pending.token) },
            )
        }
    }
}

/** Stateless body of the incoming share sheet. */
@Composable
internal fun IncomingShareContent(
    share: IncomingShareData,
    machines: List<ShareMachine>,
    machineId: String?,
    connecting: Boolean,
    connected: Boolean,
    projects: List<Project>,
    projectId: String?,
    canAttachImages: Boolean,
    draftsLoaded: Boolean,
    onMachine: (String) -> Unit,
    onProject: (String) -> Unit,
    onContinue: () -> Unit,
    onCancel: () -> Unit,
    imagesBlocked: Boolean = false,
    switchTo: ShareMachine? = null,
    currentName: String? = null,
    onConfirmSwitch: () -> Unit = {},
    onCancelSwitch: () -> Unit = {},
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val canContinue = connected && projectId != null && draftsLoaded && !imagesBlocked && switchTo == null
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .testTag("incoming-share"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                tr("New chat from share", "从分享内容新建对话"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
            )
            Text(
                tr("Review destination before opening the draft.", "选择目标设备与项目后，将内容填入新对话草稿。"),
                style = TrefoilType.meta,
                color = c.muted,
            )
        }

        SharePreview(share)

        if (share.truncated) {
            Text(
                tr("The shared text was long and has been shortened.", "分享的文本过长，已自动截断。"),
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
        }
        if (share.skipped > 0) {
            Text(
                text = if (share.skipped == 1) {
                    tr(
                        "1 shared item was left out: unsupported type, too large, or over the limit of ${ShareLimits.MAX_IMAGES} images.",
                        "已忽略 1 项分享内容：格式不支持、体积过大或超过 ${ShareLimits.MAX_IMAGES} 张图片上限。",
                    )
                } else {
                    tr(
                        "${share.skipped} shared items were left out: unsupported type, too large, or over the limit of ${ShareLimits.MAX_IMAGES} images.",
                        "已忽略 ${share.skipped} 项分享内容：格式不支持、体积过大或超过 ${ShareLimits.MAX_IMAGES} 张图片上限。",
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
                modifier = Modifier.testTag("incoming-share-skipped"),
            )
        }

        if (machines.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.s2)
                    .padding(14.dp),
            ) {
                Text(
                    tr("Pair a machine first, then share again.", "请先配对一台设备，然后再尝试分享。"),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                )
            }
        } else {
            if (machines.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(tr("Machine", "目标设备"))
                    machines.forEach { m ->
                        ShareChoiceRow(
                            label = m.name,
                            detail = null,
                            selected = m.id == machineId,
                            enabled = true,
                            tag = "share-machine:${m.id}",
                            leadingIcon = TfIcons.Desktop,
                        ) { onMachine(m.id) }
                    }
                }
            }

            AnimatedVisibility(
                visible = switchTo != null,
                enter = if (animationsOff) EnterTransition.None else fadeIn() + expandVertically(TfMotion.SpatialIntSizeSpring),
                exit = if (animationsOff) ExitTransition.None else fadeOut() + shrinkVertically(TfMotion.SpatialIntSizeSpring),
            ) {
                val targetMachine = switchTo ?: return@AnimatedVisibility
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.amberSoft.copy(alpha = 0.7f))
                        .padding(12.dp)
                        .testTag("incoming-share-switch"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        tr("Switch to ${targetMachine.name}?", "切换到 ${targetMachine.name}？"),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = c.text,
                    )
                    Text(
                        if (currentName != null) {
                            tr("This disconnects from $currentName.", "切换后将断开与 $currentName 的当前连接。")
                        } else {
                            tr("This closes the current connection.", "切换后将关闭当前连接。")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = c.muted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HandoffButton(tr("Switch", "切换"), onConfirmSwitch, enabled = true, primary = true)
                        HandoffButton(tr("Stay", "保持当前"), onCancelSwitch, enabled = true, primary = false)
                    }
                }
            }

            when {
                connecting -> {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.s2)
                            .padding(14.dp)
                            .testTag("incoming-share-connecting"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Md3MorphingLoadingIndicator(size = 18.dp, color = c.accent)
                        Text(
                            tr("Connecting…", "正在连接…"),
                            style = MaterialTheme.typography.bodySmall,
                            color = c.muted,
                        )
                    }
                }
                !connected -> {
                    Text(
                        tr(
                            "Not connected to this machine. Pick it above or open Machines to reconnect.",
                            "尚未连接到该设备。请在上方重新选择或前往“设备”页重连。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.muted,
                    )
                }
                projects.isEmpty() -> {
                    Text(
                        tr("This machine has no project to start a chat in.", "该设备上暂时没有可用于发起对话的项目。"),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.muted,
                    )
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionLabel(tr("Project", "目标项目"))
                        Column(
                            Modifier
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            projects.forEach { p ->
                                ShareChoiceRow(
                                    label = p.title,
                                    detail = shortProjectPath(p.path).takeIf { it.isNotBlank() },
                                    selected = p.id == projectId,
                                    enabled = true,
                                    tag = "share-project:${p.id}",
                                    leadingIcon = TfIcons.Folder,
                                ) { onProject(p.id) }
                            }
                        }
                    }
                }
            }

            if (imagesBlocked) {
                Text(
                    tr(
                        "Image uploads are paused while the connection is not writable. Continue unlocks when it is.",
                        "当前连接暂不可写入，图片上传已暂停，恢复可写后即可继续。",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                    modifier = Modifier.testTag("incoming-share-images-blocked"),
                )
            } else if (share.imageUris.isNotEmpty() && connected && !canAttachImages) {
                Text(
                    tr(
                        "This machine does not accept image uploads, so the images will be left out.",
                        "该设备不支持接收图片附件，图片将被忽略。",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.red,
                    modifier = Modifier.testTag("incoming-share-no-images"),
                )
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HandoffButton(
                label = tr("Cancel", "取消"),
                onClick = onCancel,
                enabled = true,
                primary = false,
                modifier = Modifier.weight(1f),
            )
            HandoffButton(
                label = tr("Continue", "继续"),
                onClick = onContinue,
                enabled = canContinue,
                primary = true,
                modifier = Modifier.weight(1.4f),
            )
        }
    }
}

@Composable
private fun SharePreview(share: IncomingShareData) {
    val c = Tf.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.s1)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        share.text?.let {
            Text(
                it,
                style = TrefoilType.preview.copy(fontSize = 13.5.sp),
                color = c.text,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("incoming-share-text"),
            )
        }
        if (share.imageUris.isNotEmpty()) {
            Surface(
                shape = CircleShape,
                color = c.s2,
                contentColor = c.muted,
                modifier = Modifier.testTag("incoming-share-images"),
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(TfIcons.Attach, null, Modifier.size(12.dp), tint = c.muted)
                    RollingNumberText(
                        value = share.imageUris.size,
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        suffix = if (share.imageUris.size == 1) tr(" image", " 张图片") else tr(" images", " 张图片"),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShareChoiceRow(
    label: String,
    detail: String?,
    selected: Boolean,
    enabled: Boolean,
    tag: String,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(14.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = if (selected) c.accentSoft else c.s1,
        contentColor = c.text,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled || selected) 1f else 0.5f)
            .tactileSpringPress(enabled = enabled, pressedScale = 0.985f)
            .focusRing(shape)
            .handPointer(enabled)
            .testTag(tag)
            .semantics { this.selected = selected; role = Role.RadioButton },
    ) {
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(28.dp)
                    .background(if (selected) c.accent.copy(alpha = 0.16f) else c.s2, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    leadingIcon,
                    null,
                    Modifier.size(14.dp),
                    tint = if (selected) c.accent else c.muted,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                detail?.let {
                    Text(
                        it,
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (selected) {
                Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent)
            }
        }
    }
}
