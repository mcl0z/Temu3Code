/* Clone destination and folder browser adapted from T3 Code mobile `AddProjectDestinationScreen` and `FolderBrowser` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.addproject

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.AddProjectRules
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfFieldShape
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.tfFieldColors
import com.tajchert.trefoil.ui.tr

/** 选择 [AddProjectFlow.remoteUrl] 的克隆目标目录：默认按基准目录生成，可手动编辑或浏览目录树。 */
@Composable
internal fun AddProjectDestinationStep(state: ClientState, flow: AddProjectFlow, actions: AddProjectActions) {
    val c = Tf.colors
    val config = state.addProjectConfig
    val directoryName = AddProjectRules.cloneDirectoryName(flow.repository?.nameWithOwner ?: flow.remoteUrl)
    var path by rememberSaveable(flow.id, flow.remoteUrl, stateSaver = TextFieldValue.Saver) {
        val base = AddProjectRules.initialBase(config?.baseDirectory.orEmpty())
        val suggested = AddProjectRules.defaultCloneDestination(base, flow.remoteUrl, config?.ghqCloneLayout == true)
        mutableStateOf(TextFieldValue(suggested, TextRange(suggested.length)))
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.s2.copy(alpha = 0.72f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            flow.repository?.nameWithOwner ?: tr("Repository", "远程仓库"),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = c.text,
        )
        Text(
            AddProjectRules.withoutCredentials(flow.remoteUrl),
            style = TrefoilType.mono.copy(fontSize = 11.sp),
            color = c.muted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val enabled = state.canCloneProjects && path.text.isNotBlank() && !flow.creating && !flow.settled
    fun submit() {
        if (enabled) actions.clone(flow.id, path.text)
    }
    AddProjectPathField(path, { path = it }, !flow.creating, ::submit)
    AddProjectSubmit(
        flow = flow,
        actions = actions,
        label = tr("Clone", "开始克隆"),
        busyLabel = tr("Starting clone…", "正在启动克隆…"),
        enabled = enabled,
        busy = flow.creating,
    ) { submit() }
    FolderBrowser(
        state = state,
        flow = flow,
        path = path.text,
        pinnedName = directoryName,
        cloning = true,
        enabled = !flow.creating,
        actions = actions,
    ) { path = TextFieldValue(it, TextRange(it.length)) }
}

@Composable
internal fun AddProjectPathField(
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    enabled: Boolean,
    onDone: () -> Unit,
) {
    val label = tr("Folder path", "文件夹路径")
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        enabled = enabled,
        label = { Text(label) },
        placeholder = { Text("~/projects/my-app", maxLines = 1) },
        shape = TfFieldShape,
        colors = tfFieldColors(),
        textStyle = TrefoilType.mono,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("add-project-path")
            .semantics { contentDescription = label },
    )
}

private const val MAX_BROWSE_ROWS = 100

/**
 * 列出 [path] 所在目录下的子文件夹，并按最后分隔符之后的文本进行前缀筛选。
 * 克隆模式下 [pinnedName] 固定保留在路径末尾，不会参与列表筛选。
 */
@Composable
internal fun FolderBrowser(
    state: ClientState,
    flow: AddProjectFlow,
    path: String,
    pinnedName: String,
    cloning: Boolean,
    enabled: Boolean,
    actions: AddProjectActions,
    onPath: (String) -> Unit,
) {
    val c = Tf.colors
    val windows = state.addProjectConfig?.windowsHost == true
    if (!state.canReadFiles) {
        AddProjectNote(tr("This connection cannot browse host folders. Type the path instead.", "当前连接无法浏览宿主机目录，请直接输入路径。"))
        return
    }
    val directory = browseDirectoryOf(path, windows)
    LaunchedEffect(flow.id, directory, state.addProjectOnline) {
        if (state.addProjectOnline) actions.browse(flow.id, directory)
    }
    val browse = flow.browse.takeIf { directory.isNotEmpty() && it.directory == directory } ?: return
    val filter = browseFilterOf(path, windows).takeIf { !it.equals(pinnedName, ignoreCase = windows) }.orEmpty()
    val entries = browse.result?.entries.orEmpty().filter {
        it.name.startsWith(filter, ignoreCase = true) && (filter.startsWith(".") || !it.name.startsWith("."))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(tr("Browse folders", "浏览文件夹"), style = TrefoilType.section, color = c.muted)
            Spacer(Modifier.weight(1f))
            if (browse.result != null) {
                RollingNumberText(
                    value = entries.size,
                    style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = c.muted,
                )
            }
        }
        if (browse.result?.pathMissing == true) {
            AddProjectNote(
                if (cloning) {
                    tr("This folder does not exist yet. Cloning creates it.", "该目录尚不存在，克隆时会自动创建。")
                } else {
                    tr("This folder does not exist yet. Adding it creates it.", "该目录尚不存在，添加时会自动创建。")
                },
            )
        } else {
            browse.error?.let { AddProjectError(it) }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(c.s1.copy(alpha = if (c.hasBackdrop) 0.9f else 1f))
                .padding(vertical = 4.dp, horizontal = 4.dp),
        ) {
            parentDirectoryOf(directory, windows)?.let { parent ->
                FolderRow("..", tr("Up one folder", "返回上一级目录"), TfIcons.Back, enabled) {
                    onPath(parent + pinnedName)
                }
            }
            if (browse.loading && browse.result == null) {
                Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.Center) {
                    Md3MorphingLoadingIndicator(size = 20.dp, color = c.accent)
                }
            }
            entries.take(MAX_BROWSE_ROWS).forEach { entry ->
                FolderRow(entry.name, tr("Open ${entry.name}", "打开 ${entry.name}"), TfIcons.Folder, enabled) {
                    onPath(pickedDirectory(directory, entry.name, pinnedName, windows))
                }
            }
            if (!browse.loading && browse.result != null && entries.isEmpty() && browse.result.pathMissing != true) {
                Text(
                    tr("No matching subfolders.", "没有匹配的子文件夹。"),
                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                    color = c.muted,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                )
            }
        }
        if (entries.size > MAX_BROWSE_ROWS) {
            AddProjectNote(tr("Type a name to narrow the list.", "继续输入目录名以缩小列表范围。"))
        }
    }
}

@Composable
private fun FolderRow(
    name: String,
    action: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val isUp = icon == TfIcons.Back
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .focusRing()
            .handPointer(enabled)
            .clickable(enabled = enabled, onClickLabel = action, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isUp) c.s2 else c.accentSoft.copy(alpha = 0.78f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(14.dp), tint = if (isUp) c.muted else c.accent)
        }
        Text(name, style = MaterialTheme.typography.bodyMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun isSeparator(char: Char, windows: Boolean) = char == '/' || (windows && char == '\\')

/** 返回输入 [path] 所在的目录（含尾部分隔符）；尚无目录可浏览时返回空字符串。 */
internal fun browseDirectoryOf(path: String, windows: Boolean): String {
    val end = path.indexOfLast { isSeparator(it, windows) }
    return if (end >= 0) path.substring(0, end + 1) else if (path == "~") "~/" else ""
}

/** 返回最后一个分隔符之后的筛选关键字。 */
internal fun browseFilterOf(path: String, windows: Boolean): String =
    if (path == "~") "" else path.substring(path.indexOfLast { isSeparator(it, windows) } + 1)

/** 返回 [directory] 的上一级目录；到达根目录或 `~/` 时返回 null。 */
internal fun parentDirectoryOf(directory: String, windows: Boolean): String? {
    val trimmed = directory.dropLastWhile { isSeparator(it, windows) }
    val end = trimmed.indexOfLast { isSeparator(it, windows) }
    return if (end < 0) null else trimmed.substring(0, end + 1)
}

/** 计算选中 [name] 后的路径；克隆模式下保持末尾 [pinnedName]（除非直接选中了同名目录）。 */
internal fun pickedDirectory(directory: String, name: String, pinnedName: String, windows: Boolean): String {
    val separator = if (windows && '\\' in directory) "\\" else "/"
    return when {
        pinnedName.isEmpty() -> directory + name + separator
        name.equals(pinnedName, ignoreCase = windows) -> directory + name
        else -> directory + name + separator + pinnedName
    }
}
