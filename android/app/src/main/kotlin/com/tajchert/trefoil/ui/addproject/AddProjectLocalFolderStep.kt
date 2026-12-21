/* Local folder entry adapted from T3 Code mobile `AddProjectLocalScreen` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.addproject

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.tajchert.trefoil.core.model.AddProjectRules
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.ui.tr

/** 添加宿主机上已存在的文件夹：支持手动输入路径或通过目录浏览器点选。 */
@Composable
internal fun AddProjectLocalFolderStep(state: ClientState, flow: AddProjectFlow, actions: AddProjectActions) {
    var path by rememberSaveable(flow.id, stateSaver = TextFieldValue.Saver) {
        val base = AddProjectRules.initialBase(state.addProjectConfig?.baseDirectory.orEmpty())
        mutableStateOf(TextFieldValue(base, TextRange(base.length)))
    }
    val enabled = state.canCreateProjects && path.text.isNotBlank() && !flow.creating && !flow.settled
    // 浏览点选的目录末尾自带分隔符，提交时去掉尾部分隔符（保留 "~/"、"/" 及盘符根目录）。
    fun submit() {
        if (!enabled) return
        val typed = path.text.trim()
        val windows = state.addProjectConfig?.windowsHost == true
        val folder = typed.dropLastWhile { it == '/' || (windows && it == '\\') }
        actions.addFolder(flow.id, folder.takeIf { it.isNotEmpty() && it != "~" && !it.endsWith(":") } ?: typed)
    }
    AddProjectPathField(path, { path = it }, !flow.creating, ::submit)
    AddProjectSubmit(
        flow = flow,
        actions = actions,
        label = tr("Add project", "添加项目"),
        busyLabel = tr("Adding…", "正在添加…"),
        enabled = enabled,
        busy = flow.creating,
    ) { submit() }
    FolderBrowser(
        state = state,
        flow = flow,
        path = path.text,
        pinnedName = "",
        cloning = false,
        enabled = !flow.creating,
        actions = actions,
    ) { path = TextFieldValue(it, TextRange(it.length)) }
}
