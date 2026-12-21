/* New project entry adapted from T3 Code mobile `AddProjectNewScreen` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.addproject

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.AddProjectRules
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfFieldShape
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.tfFieldColors
import com.tajchert.trefoil.ui.tr

private const val MAX_PROJECT_NAME = 200

/** 在服务端默认的新项目目录下，按输入名称初始化全新的 Git 仓库。 */
@Composable
internal fun AddProjectNewStep(state: ClientState, flow: AddProjectFlow, actions: AddProjectActions) {
    val c = Tf.colors
    var name by rememberSaveable(flow.id) { mutableStateOf("") }
    val root = state.addProjectConfig?.newProjectsRoot
    val enabled = state.canCreateProjects && root != null && name.isNotBlank() && !flow.creating && !flow.settled
    fun submit() {
        if (enabled) actions.createProject(flow.id, name)
    }
    val desc = tr("Project name", "项目名称")
    OutlinedTextField(
        value = name,
        onValueChange = { name = it.take(MAX_PROJECT_NAME) },
        singleLine = true,
        enabled = !flow.creating,
        label = { Text(tr("Name", "名称")) },
        placeholder = { Text(tr("My app", "我的应用")) },
        shape = TfFieldShape,
        colors = tfFieldColors(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("add-project-name")
            .semantics { contentDescription = desc },
    )
    if (root != null && name.isNotBlank()) {
        Text(
            text = AddProjectRules.newProjectPathPreview(root, name.trim()),
            style = TrefoilType.mono.copy(fontSize = 11.sp),
            color = c.muted,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(c.s2.copy(alpha = 0.72f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
    AddProjectSubmit(
        flow = flow,
        actions = actions,
        label = tr("Create", "创建项目"),
        busyLabel = tr("Creating…", "正在创建…"),
        enabled = enabled,
        busy = flow.creating,
    ) { submit() }
}
