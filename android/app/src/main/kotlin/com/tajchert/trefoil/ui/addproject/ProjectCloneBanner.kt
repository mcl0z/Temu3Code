/* Clone banner adapted from T3 Code mobile `ProjectCloneBanner` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.addproject

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ClonePhase
import com.tajchert.trefoil.core.model.CloneStage
import com.tajchert.trefoil.core.model.ProjectCloneProgress
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.Md3WavyLinearProgressIndicator
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.rememberAnimationsOff
import com.tajchert.trefoil.ui.tr

/** 所选项目存在未完成的克隆任务时，发起新对话前等待该提示解除。 */
internal val CLONE_HOLD: String
    get() = l10n("Wait for the project clone to finish.", "请等待项目克隆完成。")
internal val CLONE_STATUS_HOLD: String
    get() = l10n("Checking clone status…", "正在检查克隆状态…")

/** 返回 [projectId] 当前尚未完成的克隆任务；已完成或不存在时返回 null。 */
internal fun ClientState.unfinishedClone(projectId: String): ProjectCloneProgress? =
    projectClones[projectId]?.takeIf { it.phase != ClonePhase.Done }

@Composable
private fun cloneStageLabel(stage: CloneStage): String = when (stage) {
    CloneStage.Connecting -> tr("Connecting", "正在连接")
    CloneStage.Counting -> tr("Counting objects", "正在统计对象")
    CloneStage.Receiving -> tr("Receiving objects", "正在接收对象")
    CloneStage.Resolving -> tr("Resolving deltas", "正在解析增量")
    CloneStage.Checkout -> tr("Checking out files", "正在检出文件")
}

/** 展示未完成克隆的进度与「取消」操作，或展示失败/取消原因以及「重试 / 移除项目」操作。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProjectCloneBanner(
    state: ClientState,
    clone: ProjectCloneProgress,
    projectTitle: String,
    ui: ProjectAddUi,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val environmentId = state.environment?.id
    val action = ui.state.clones[cloneActionKey(environmentId, clone.projectId)]
    val busy = action?.busy == true
    val running = clone.phase == ClonePhase.Running
    val animationsOff = rememberAnimationsOff()

    Surface(
        modifier = modifier.fillMaxWidth().testTag("project-clone"),
        shape = RoundedCornerShape(16.dp),
        color = if (running) c.s2.copy(alpha = 0.85f) else c.amberSoft.copy(alpha = 0.9f),
        contentColor = c.text,
        border = BorderStroke(0.5.dp, if (running) c.line.copy(alpha = 0.6f) else c.amber.copy(alpha = 0.4f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val percent = clone.percent
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (running) {
                    Md3MorphingLoadingIndicator(
                        size = 16.dp,
                        color = if (clone.stalled) c.amber else c.accent,
                        animated = !clone.stalled,
                    )
                } else {
                    Icon(TfIcons.Alert, null, Modifier.size(16.dp), tint = c.amber)
                }
                Text(
                    text = when (clone.phase) {
                        ClonePhase.Failed -> tr("Clone failed", "克隆失败")
                        ClonePhase.Cancelled -> tr("Clone cancelled", "克隆已取消")
                        else -> tr("Cloning $projectTitle", "正在克隆 $projectTitle")
                    },
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (running && percent != null) {
                    RollingNumberText(
                        value = percent.coerceIn(0, 100),
                        suffix = "%",
                        style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = if (clone.stalled) c.amber else c.accent,
                    )
                }
            }
            if (running) {
                val stageText = cloneStageLabel(clone.stage)
                val suffix = if (clone.stalled) {
                    tr("Stalled", "已停滞")
                } else {
                    clone.detail?.takeIf { it.isNotEmpty() }
                }
                val summary = if (suffix != null) "$stageText · $suffix" else stageText
                Text(
                    text = summary,
                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                    color = if (clone.stalled) c.amber else c.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (percent != null) {
                    val target = (percent.coerceIn(0, 100) / 100f)
                    val progress by animateFloatAsState(
                        targetValue = target,
                        animationSpec = tween(durationMillis = if (animationsOff) 0 else 240),
                        label = "clone-progress",
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(c.line.copy(alpha = 0.65f)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress.coerceIn(0f, 1f))
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (clone.stalled) c.amber else c.accent),
                        )
                    }
                } else {
                    Md3WavyLinearProgressIndicator(
                        color = if (clone.stalled) c.amber else c.accent,
                        trackColor = c.line.copy(alpha = 0.55f),
                    )
                }
            } else {
                clone.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 6, overflow = TextOverflow.Ellipsis)
                }
            }
            action?.error?.takeIf { it.isNotBlank() && action.phase == clone.phase }?.let { AddProjectError(it) }
            val actions = ui.actions
            if (actions != null && environmentId != null && (state.canCloneProjects || state.canCreateProjects)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (running) {
                        AddProjectButton(
                            label = tr("Cancel", "取消"),
                            onClick = { actions.cancelClone(environmentId, clone.projectId) },
                            enabled = state.canCloneProjects && !busy,
                            primary = false,
                        )
                    } else {
                        AddProjectButton(
                            label = tr("Retry", "重试"),
                            onClick = { actions.retryClone(environmentId, clone.projectId) },
                            enabled = state.canCloneProjects && !busy,
                            primary = true,
                        )
                        AddProjectButton(
                            label = tr("Remove project", "移除项目"),
                            onClick = { actions.removeProject(environmentId, clone.projectId) },
                            enabled = state.canCreateProjects && !busy,
                            primary = false,
                        )
                    }
                }
            }
        }
    }
}
