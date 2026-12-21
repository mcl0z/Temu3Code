/* Repository entry adapted from T3 Code mobile `AddProjectRepositoryScreen` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui.addproject

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.ui.TfFieldShape
import com.tajchert.trefoil.ui.tfFieldColors
import com.tajchert.trefoil.ui.tr

/** 输入 `owner/repo`、`group/project` 进行查询，或直接粘贴 Git 仓库地址。 */
@Composable
internal fun AddProjectRepositoryStep(state: ClientState, flow: AddProjectFlow, actions: AddProjectActions) {
    // 刻意不使用 rememberSaveable：粘贴的 Git URL 可能携带凭据，不能写入 saved instance state。
    var input by remember(flow.id, flow.providerKind) { mutableStateOf(flow.repositoryInput) }
    val kind = flow.providerKind
    val label = if (kind == null) tr("Git URL", "Git 仓库地址") else tr("Repository", "仓库名称")
    val placeholder = when {
        kind == null -> "https://example.com/org/repo.git"
        else -> flow.providers.providers.firstOrNull { it.kind == kind }?.hint
            ?: if (kind == "gitlab") "group/project" else "owner/repo"
    }
    val enabled = state.canCloneProjects && input.isNotBlank()
    fun submit() {
        if (enabled) actions.lookup(flow.id, input)
    }
    OutlinedTextField(
        value = input,
        onValueChange = { next ->
            if (next != input) {
                input = next
                actions.editRepository(flow.id)
            }
        },
        singleLine = true,
        label = { Text(label) },
        placeholder = { Text(placeholder, maxLines = 1) },
        shape = TfFieldShape,
        colors = tfFieldColors(),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onNext = { submit() }),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("add-project-repository")
            .semantics { contentDescription = label },
    )
    flow.alreadyAdded?.let {
        AddProjectAlreadyAdded(
            project = it,
            canClone = state.canCloneProjects,
            onOpen = { actions.openAlreadyAdded(flow.id) },
            onCloneAnyway = { actions.cloneAnyway(flow.id) },
        )
    }
    // 检测到仓库已存在时，「打开项目」作为唯一主按钮。
    AddProjectSubmit(
        flow = flow,
        actions = actions,
        label = if (kind == null) tr("Continue", "继续") else tr("Lookup repository", "查询仓库"),
        busyLabel = tr("Looking up…", "正在查询…"),
        enabled = enabled,
        busy = flow.lookingUp,
        primary = flow.alreadyAdded == null,
    ) { submit() }
}

/** 仓库已存在于当前机器：优先引导打开已有项目，同时保留「仍要克隆」以支持多份检出。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddProjectAlreadyAdded(
    project: AlreadyAddedProject,
    canClone: Boolean,
    onOpen: () -> Unit,
    onCloneAnyway: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().testTag("add-project-already-added"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AddProjectNote(tr("Already added as ${project.title}", "该仓库已添加为项目：${project.title}"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AddProjectButton(
                label = tr("Open project", "打开项目"),
                onClick = onOpen,
                enabled = true,
                primary = true,
                modifier = Modifier.testTag("add-project-open-existing"),
            )
            AddProjectButton(
                label = tr("Clone anyway", "仍要克隆"),
                onClick = onCloneAnyway,
                enabled = canClone,
                primary = false,
                modifier = Modifier.testTag("add-project-clone-anyway"),
            )
        }
    }
}
