/* Add project source list adapted from T3 Code mobile `AddProjectSourceScreen` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.addproject

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.AddProjectRules
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ProviderAuth
import com.tajchert.trefoil.core.model.SourceControlProvider
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.tactileSpringPress
import com.tajchert.trefoil.ui.tr

/** 覆盖在新建对话弹窗之上的「添加项目」自适应弹窗。 */
@Composable
internal fun AddProjectSheet(state: ClientState, ui: ProjectAddUi) {
    val flow = ui.state.flow ?: return
    val actions = ui.actions ?: return
    TfAdaptiveSheet(onDismiss = { actions.close(flow.id) }, dialogMaxWidth = 480.dp) {
        AddProjectContent(state, flow, actions)
    }
}

/** 当前 shell 是否在线：离线或过期时不发送任何写入。 */
internal val ClientState.addProjectOnline: Boolean
    get() = connection == ConnectionStatus.Connected && shellLive

/** 弹窗主体内容，与容器解耦便于独立渲染和测试。 */
@Composable
internal fun AddProjectContent(
    state: ClientState,
    flow: AddProjectFlow,
    actions: AddProjectActions,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val canGoBack = flow.step != AddProjectStep.Source && !flow.creating && !flow.settled
    PlatformBackHandler(enabled = canGoBack) { actions.back(flow.id) }
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 22.dp)
            .testTag("add-project"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (canGoBack) {
                TfIconButton(TfIcons.Back, tr("Back", "返回"), { actions.back(flow.id) }, Modifier.size(44.dp), tint = c.text)
            }
            Column(Modifier.weight(1f).padding(start = if (canGoBack) 4.dp else 2.dp)) {
                Text(
                    addProjectTitle(flow),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                )
                state.environment?.name?.takeIf { it.isNotBlank() }?.let { envName ->
                    Text(
                        tr("On $envName", "目标机器：$envName"),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TfIconButton(TfIcons.Close, tr("Close", "关闭"), { actions.close(flow.id) }, Modifier.size(44.dp), tint = c.muted)
        }
        if (!state.addProjectOnline) {
            AddProjectNote(tr("Offline or out of date. Changes wait for a live connection.", "当前已离线或状态过期，恢复连接后再执行变更。"))
        } else if (!state.canCreateProjects) {
            AddProjectNote(tr("This connection cannot add projects.", "当前连接无添加项目权限。"))
        }
        when (flow.step) {
            AddProjectStep.Source -> AddProjectSourceStep(state, flow, actions)
            AddProjectStep.Repository -> AddProjectRepositoryStep(state, flow, actions)
            AddProjectStep.Destination -> AddProjectDestinationStep(state, flow, actions)
            AddProjectStep.LocalFolder -> AddProjectLocalFolderStep(state, flow, actions)
            AddProjectStep.NewProject -> AddProjectNewStep(state, flow, actions)
        }
    }
}

@Composable
private fun addProjectTitle(flow: AddProjectFlow): String = when (flow.step) {
    AddProjectStep.Source -> tr("Add project", "添加项目")
    AddProjectStep.Repository -> flow.providerKind?.let { providerLabel(flow, it) } ?: tr("Git URL", "Git 仓库地址")
    AddProjectStep.Destination -> tr("Clone destination", "选择克隆目录")
    AddProjectStep.LocalFolder -> tr("Local folder", "本地文件夹")
    AddProjectStep.NewProject -> tr("New project", "新建项目")
}

/**
 * 为 [flow] 的探测结果生成可展示提供方行：当探测结果非空时，补齐缺失的 GitHub / GitLab（标记为未就绪）；
 * 若探测结果为空，表示服务端未提供源码托管探测能力，不展示提供方行。
 */
internal fun addProjectProviderRows(flow: AddProjectFlow, offered: Map<String, Boolean>): List<SourceControlProvider> {
    val found = flow.providers.providers
    if (found.isEmpty()) return emptyList()
    val missing = listOf(Triple("github", "GitHub", "owner/repo"), Triple("gitlab", "GitLab", "group/project"))
        .filter { (kind, _, _) -> found.none { it.kind == kind } }
        .map { (kind, label, hint) ->
            val (ready, message) = AddProjectRules.readiness(kind, label, null)
            SourceControlProvider(
                kind = kind,
                label = label,
                available = false,
                auth = ProviderAuth.Unknown,
                account = null,
                host = null,
                installHint = null,
                detail = null,
                hint = hint,
                ready = ready,
                readinessMessage = message,
            )
        }
    return AddProjectRules.visibleProviders(found + missing, offered)
}

internal fun providerLabel(flow: AddProjectFlow, kind: String): String =
    flow.providers.providers.firstOrNull { it.kind == kind }?.label
        ?: when (kind) {
            "github" -> "GitHub"
            "gitlab" -> "GitLab"
            else -> kind
        }

@Composable
private fun AddProjectSourceStep(state: ClientState, flow: AddProjectFlow, actions: AddProjectActions) {
    val c = Tf.colors
    val config = state.addProjectConfig
    val canCreate = state.canCreateProjects
    val canClone = state.canCloneProjects
    if (config?.newProjectsRoot != null) {
        AddProjectRow(
            icon = TfIcons.Plus,
            title = tr("New project", "新建项目"),
            detail = tr("Start a new Git repository from a name", "输入名称，创建全新的 Git 仓库"),
            enabled = canCreate,
            tag = "add-project-new",
            accentBadge = true,
        ) {
            actions.chooseNewProject(flow.id)
        }
    }
    AddProjectRow(
        icon = TfIcons.Folder,
        title = tr("Local folder", "本地文件夹"),
        detail = tr("Browse a folder on disk", "浏览并添加目标机器上已有的目录"),
        enabled = canCreate,
        tag = "add-project-local",
    ) {
        actions.chooseLocalFolder(flow.id)
    }
    // 服务端不支持 clone 追踪时隐藏所有克隆入口。
    if (config?.cloneSupported != true) return
    val refusal = tr("This connection cannot clone projects.", "当前连接无克隆项目权限。").takeIf { !canClone && canCreate }
    AddProjectRow(
        icon = TfIcons.Link,
        title = tr("Git URL", "Git 仓库地址"),
        detail = refusal ?: tr("Clone from a remote URL", "通过远程 Git URL 克隆仓库"),
        enabled = canClone,
        tag = "add-project-url",
    ) {
        actions.chooseClone(flow.id, null)
    }
    addProjectProviderRows(flow, config.offeredProviders).forEach { provider ->
        val detail = refusal ?: if (provider.ready) {
            tr("Clone ${provider.label} ${provider.hint}", "从 ${provider.label} 克隆（${provider.hint}）")
        } else {
            provider.readinessMessage.orEmpty()
        }
        AddProjectRow(
            icon = TfIcons.Branch,
            title = tr("${provider.label} repository", "${provider.label} 仓库"),
            detail = detail,
            enabled = canClone && provider.ready,
            tag = "add-project-provider:${provider.kind}",
        ) {
            actions.chooseClone(flow.id, provider.kind)
        }
    }
    if (flow.providers.loading) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center) {
            Md3MorphingLoadingIndicator(size = 20.dp, color = c.accent)
        }
    }
    if (flow.providers.failed) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(c.s2.copy(alpha = 0.7f))
                .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                tr("Could not check GitHub or GitLab on this machine.", "无法检测该机器上的 GitHub / GitLab 状态。"),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
            AddProjectButton(tr("Retry", "重试"), { actions.reloadProviders(flow.id) }, enabled = state.addProjectOnline, primary = false)
        }
    }
}

/** 单条项目来源卡片：柔和圆角容器、淡色图标徽章、主副标题与克制边框。 */
@Composable
internal fun AddProjectRow(
    icon: ImageVector,
    title: String,
    detail: String,
    enabled: Boolean,
    tag: String,
    accentBadge: Boolean = false,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(16.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = c.s2.copy(alpha = if (c.isDark) 0.78f else 0.72f),
        contentColor = c.text,
        border = BorderStroke(0.5.dp, c.line.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.52f)
            .tactileSpringPress(enabled = enabled, pressedScale = 0.98f)
            .focusRing(shape)
            .handPointer(enabled)
            .testTag(tag)
            .semantics { role = Role.Button },
    ) {
        Row(
            Modifier.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (accentBadge && enabled) c.accentSoft else c.s1),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(18.dp), tint = if (accentBadge && enabled) c.accent else c.muted)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = c.text)
                if (detail.isNotEmpty()) {
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = c.muted)
                }
            }
            if (enabled) Icon(TfIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.muted.copy(alpha = 0.8f))
        }
    }
}

@Composable
internal fun AddProjectButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    primary: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(18.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = if (primary) c.accent else c.s2,
        contentColor = if (primary) c.onAccent else c.text,
        border = if (primary) null else BorderStroke(0.5.dp, c.line.copy(alpha = 0.7f)),
        modifier = modifier
            .alpha(if (enabled) 1f else 0.42f)
            .tactileSpringPress(enabled = enabled, pressedScale = 0.96f)
            .focusRing(shape)
            .handPointer(enabled)
            .semantics { role = Role.Button },
    ) {
        Box(Modifier.height(40.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
        }
    }
}

@Composable
internal fun AddProjectNote(text: String) {
    val c = Tf.colors
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.s2.copy(alpha = 0.7f))
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = c.muted)
    }
}

@Composable
internal fun AddProjectError(text: String) {
    val c = Tf.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.red.copy(alpha = 0.11f))
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("add-project-error"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(TfIcons.Alert, null, Modifier.size(15.dp), tint = c.red)
        Text(text, style = MaterialTheme.typography.bodySmall, color = c.red)
    }
}

/** 步骤错误条与主操作按钮；当流程已进入 settled 状态时，仅提供「关闭」。 */
@Composable
internal fun AddProjectSubmit(
    flow: AddProjectFlow,
    actions: AddProjectActions,
    label: String,
    busyLabel: String,
    enabled: Boolean,
    busy: Boolean,
    primary: Boolean = true,
    onSubmit: () -> Unit,
) {
    flow.error?.let { AddProjectError(it) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            Md3MorphingLoadingIndicator(size = 18.dp, color = Tf.colors.accent)
        }
        if (flow.settled) {
            AddProjectButton(tr("Close", "关闭"), { actions.close(flow.id) }, enabled = true, primary = true)
        } else {
            AddProjectButton(
                label = if (busy) busyLabel else label,
                onClick = onSubmit,
                enabled = enabled && !busy,
                primary = primary,
                modifier = Modifier.testTag("add-project-submit"),
            )
        }
    }
}
