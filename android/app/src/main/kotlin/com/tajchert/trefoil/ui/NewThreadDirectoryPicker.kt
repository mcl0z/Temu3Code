package com.tajchert.trefoil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.session.FilesystemBrowseEntry
import com.tajchert.trefoil.core.session.FilesystemBrowseResult
import com.tajchert.trefoil.core.session.directoryBrowsePartialPath
import com.tajchert.trefoil.core.session.normalizeWorkspaceDirectoryPath
import com.tajchert.trefoil.core.session.parentDirectoryPath
import com.tajchert.trefoil.core.session.sameWorkspaceDirectory
import com.tajchert.trefoil.core.session.workspaceDirectoryTitle
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import kotlinx.coroutines.delay

/** True when [text] looks like a filesystem path rather than a plain project-title search keyword. */
internal fun looksLikeDirectoryPath(text: String): Boolean {
    val t = text.trim()
    if (t.isEmpty()) return false
    return t.startsWith("/") || t.startsWith("~") || t.startsWith("\\") ||
        (t.length >= 2 && t[0].isLetter() && t[1] == ':') ||
        t.contains('/') || t.contains('\\')
}

/** Compact pill showing the chosen working directory when the mobile picker is collapsed. */
@Composable
internal fun SelectedDirectoryPill(
    directory: String,
    matchedProject: Project?,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(14.dp)
    val title = matchedProject?.title ?: workspaceDirectoryTitle(directory)
    val desc = tr("Working directory: $directory", "工作目录：$directory")
    Row(
        Modifier.padding(top = 6.dp).heightIn(min = 42.dp).widthIn(max = 360.dp).clip(shape)
            .border(1.dp, c.line, shape)
            .focusRing().handPointer()
            .clickable(onClickLabel = tr("Change working directory", "更换工作目录"), role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = desc }
            .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (matchedProject != null) {
            ProjectTile(matchedProject.title, size = 24.dp, key = matchedProject.id)
        } else {
            Box(
                Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(c.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TfIcons.Folder, null, Modifier.size(14.dp), tint = c.accent)
            }
        }
        Column(Modifier.weight(1f, fill = false)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    title,
                    style = TrefoilType.meta.copy(fontSize = 14.sp),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                DirectoryKindBadge(isExistingProject = matchedProject != null)
            }
            Text(
                shortProjectPath(directory).ifEmpty { directory },
                style = TrefoilType.meta.copy(fontSize = 11.sp),
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(TfIcons.ChevronDown, null, Modifier.size(14.dp), tint = c.muted)
    }
}

@Composable
private fun DirectoryKindBadge(isExistingProject: Boolean) {
    val c = Tf.colors
    val bg = if (isExistingProject) c.s2 else c.accentSoft
    val fg = if (isExistingProject) c.muted else c.accent
    val label = if (isExistingProject) tr("Project", "已有项目") else tr("New project", "新建项目")
    Text(
        label,
        style = TrefoilType.meta.copy(fontSize = 10.sp),
        color = fg,
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/**
 * Working-directory chooser shared by both the phone single-column sheet and the desktop two-pane dialog.
 * Supports browsing the connected host via `filesystem.browse`, typing any directory path directly, or picking
 * a recent project directory.
 */
@Composable
internal fun WorkingDirectoryPicker(
    projects: List<Project>,
    activity: Map<String, Long>,
    now: Long,
    selectedDirectory: String,
    createIfMissing: Boolean,
    onCreateIfMissingChange: (Boolean) -> Unit,
    onSelectDirectory: (path: String, matchedProjectId: String?) -> Unit,
    onBrowseFilesystem: (suspend (partialPath: String, cwd: String?) -> Result<FilesystemBrowseResult>)?,
    compactColumn: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val canBrowse = onBrowseFilesystem != null
    // Default to remote directory browser when connected, falling back to recent directories when unavailable.
    var tab by rememberSaveable(canBrowse) { mutableIntStateOf(if (canBrowse) 0 else 1) }
    var pathInput by rememberSaveable { mutableStateOf("") }
    var browseTarget by rememberSaveable { mutableStateOf("~/") }
    var browseParent by rememberSaveable { mutableStateOf("") }
    var browseEntries by remember { mutableStateOf<List<FilesystemBrowseEntry>>(emptyList()) }
    var browseLoading by remember { mutableStateOf(false) }
    var browseError by remember { mutableStateOf<String?>(null) }
    var showAllRecent by rememberSaveable { mutableStateOf(false) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    val defaultBrowseError = tr("Could not browse this directory.", "无法浏览该目录。")

    // Fetch directory listing when browsing or typing a path.
    LaunchedEffect(tab, browseTarget, refreshNonce, canBrowse) {
        if (!canBrowse || tab != 0) return@LaunchedEffect
        val query = browseTarget.trim().ifEmpty { "~/" }
        browseLoading = true
        browseError = null
        val first = onBrowseFilesystem.invoke(query, null)
        val resolved = if (first.isFailure && query == "~/") {
            // Fall back to "/" on servers where "~/" cannot be expanded.
            onBrowseFilesystem.invoke("/", null)
        } else {
            first
        }
        browseLoading = false
        resolved.onSuccess { res ->
            browseParent = res.parentPath.ifEmpty { normalizeWorkspaceDirectoryPath(query) }
            browseEntries = res.entries
            browseError = null
        }.onFailure { err ->
            browseEntries = emptyList()
            browseError = err.message?.takeIf { it.isNotBlank() } ?: defaultBrowseError
        }
    }

    // Typing a path in the input field follows along in the directory browser after a short debounce.
    LaunchedEffect(pathInput, canBrowse) {
        if (!canBrowse) return@LaunchedEffect
        val trimmed = pathInput.trim()
        if (!looksLikeDirectoryPath(trimmed)) return@LaunchedEffect
        delay(220)
        if (tab != 0) tab = 0
        browseTarget = trimmed
    }

    fun selectPath(raw: String) {
        val clean = normalizeWorkspaceDirectoryPath(raw)
        if (clean.isEmpty()) return
        val matched = projects.firstOrNull { sameWorkspaceDirectory(it.path, clean) }
        onSelectDirectory(matched?.path ?: clean, matched?.id)
    }

    val orderedRecent = remember(projects, activity) { projectsByRecentActivity(projects, activity) }
    val filteredRecent = remember(orderedRecent, pathInput) {
        if (looksLikeDirectoryPath(pathInput)) orderedRecent else searchProjects(orderedRecent, pathInput)
    }
    val recentShown = when {
        compactColumn || showAllRecent || pathInput.isNotBlank() || filteredRecent.size <= RECENT_PROJECT_LIMIT -> filteredRecent
        else -> filteredRecent.take(RECENT_PROJECT_LIMIT)
    }
    val hiddenRecent = filteredRecent.size - recentShown.size

    Column(modifier = modifier) {
        // Unified input: type a host directory path directly, or type a keyword to filter recent directories.
        val fieldPlaceholder = if (canBrowse) {
            if (compactColumn) tr("Path or filter…", "输入路径或筛选…")
            else tr("Path (e.g. ~/projects) or filter…", "输入路径（如 ~/projects）或筛选…")
        } else {
            tr("Enter path or search…", "输入路径或搜索…")
        }
        val inputIsPath = looksLikeDirectoryPath(pathInput)
        OutlinedTextField(
            value = pathInput,
            onValueChange = { pathInput = it },
            singleLine = true,
            placeholder = { Text(fieldPlaceholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            shape = TfFieldShape,
            colors = tfFieldColors(),
            leadingIcon = {
                Icon(
                    if (inputIsPath) TfIcons.Folder else TfIcons.Search,
                    null,
                    Modifier.size(18.dp),
                    tint = c.muted,
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (inputIsPath) {
                        TfIconButton(
                            TfIcons.Check,
                            tr("Use this directory", "使用此目录"),
                            onClick = { selectPath(pathInput) },
                            iconSize = 18.dp,
                            tint = c.accent,
                        )
                    }
                    if (pathInput.isNotEmpty()) {
                        TfIconButton(
                            TfIcons.Close,
                            tr("Clear", "清除"),
                            onClick = {
                                pathInput = ""
                                if (canBrowse) browseTarget = "~/"
                            },
                            iconSize = 16.dp,
                            tint = c.muted,
                        )
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (inputIsPath) {
                    selectPath(pathInput)
                } else {
                    filteredRecent.firstOrNull()?.let { onSelectDirectory(it.path, it.id) }
                }
            }),
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )

        // Compact segmented toggle between Remote Directory Browser and Recent Directories.
        if (canBrowse && projects.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(10.dp))
                    .background(c.s2).padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DirectoryTabChip(
                    label = tr("Browse", "浏览目录"),
                    selected = tab == 0,
                    modifier = Modifier.weight(1f),
                    onClick = { tab = 0 },
                )
                DirectoryTabChip(
                    label = tr("Recent (${projects.size})", "最近目录 (${projects.size})"),
                    selected = tab == 1,
                    modifier = Modifier.weight(1f),
                    onClick = { tab = 1 },
                )
            }
        }

        if (tab == 0 && canBrowse) {
            val activeDir = browseParent.ifEmpty { normalizeWorkspaceDirectoryPath(browseTarget) }
            val parentDir = parentDirectoryPath(activeDir)
            val currentDirSelected = activeDir.isNotEmpty() && sameWorkspaceDirectory(selectedDirectory, activeDir)

            // Current directory breadcrumb bar + Up button + "Use this folder" button.
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.s1)
                    .border(1.dp, if (currentDirSelected) c.accent else c.line, RoundedCornerShape(10.dp))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TfIconButton(
                    icon = TfIcons.FolderUp,
                    label = tr("Parent directory", "上一级目录"),
                    onClick = {
                        parentDir?.let { parent ->
                            pathInput = ""
                            browseTarget = directoryBrowsePartialPath(parent)
                        }
                    },
                    enabled = parentDir != null && !browseLoading,
                    modifier = Modifier.size(32.dp),
                    iconSize = 16.dp,
                    tint = if (parentDir != null) c.text else c.muted.copy(alpha = 0.45f),
                )
                Text(
                    text = activeDir.ifEmpty { "~/" },
                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(if (currentDirSelected) c.accent else c.accentSoft)
                        .focusRing().handPointer(activeDir.isNotEmpty())
                        .clickable(
                            enabled = activeDir.isNotEmpty(),
                            role = Role.Button,
                            onClick = { selectPath(activeDir) },
                        )
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (currentDirSelected) {
                        Icon(TfIcons.Check, null, Modifier.size(13.dp), tint = c.onAccent)
                    }
                    Text(
                        text = if (currentDirSelected) tr("Selected", "已选用") else tr("Use here", "选用此目录"),
                        style = TrefoilType.meta.copy(fontSize = 11.sp),
                        color = if (currentDirSelected) c.onAccent else c.accent,
                        maxLines = 1,
                    )
                }
            }

            if (browseLoading) {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(top = 6.dp).height(2.dp),
                    color = c.accent,
                    trackColor = c.s2,
                )
            }

            val listModifier = if (compactColumn) {
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 6.dp)
            } else {
                Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(top = 6.dp)
            }

            Column(listModifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (browseError != null) {
                    Text(
                        browseError.orEmpty(),
                        style = TrefoilType.meta,
                        color = c.muted,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                    if (inputIsPath) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable(role = Role.Button, onClick = { selectPath(pathInput) })
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(TfIcons.Folder, null, Modifier.size(16.dp), tint = c.accent)
                            Text(
                                tr("Use \"${pathInput.trim()}\"", "使用“${pathInput.trim()}”"),
                                style = TrefoilType.meta.copy(fontSize = 13.sp),
                                color = c.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Row(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button, onClick = { refreshNonce++ })
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(TfIcons.Refresh, null, Modifier.size(14.dp), tint = c.accent)
                            Text(tr("Retry", "重试"), style = TrefoilType.meta, color = c.accent)
                        }
                    }
                } else if (!browseLoading && browseEntries.isEmpty()) {
                    Text(
                        tr("No subfolders here. Tap \"Use here\" to pick this directory.", "当前目录下没有子文件夹，可直接点击上方“选用此目录”。"),
                        style = TrefoilType.meta,
                        color = c.muted,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                    )
                } else {
                    browseEntries.forEach { entry ->
                        val isEntrySelected = sameWorkspaceDirectory(selectedDirectory, entry.fullPath)
                        val isExistingProject = projects.any { sameWorkspaceDirectory(it.path, entry.fullPath) }
                        DirectoryEntryRow(
                            entry = entry,
                            selected = isEntrySelected,
                            isExistingProject = isExistingProject,
                            onEnter = {
                                pathInput = ""
                                browseTarget = directoryBrowsePartialPath(entry.fullPath)
                            },
                            onPick = { selectPath(entry.fullPath) },
                        )
                    }
                }
            }
        } else {
            // Recent directories (existing T3 projects).
            val listModifier = if (compactColumn) {
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 2.dp)
            } else {
                Modifier.fillMaxWidth().padding(top = 2.dp)
            }
            Column(listModifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (projects.isEmpty()) {
                    Text(
                        tr("Enter a working directory path above to create your first project.", "请在上方输入工作目录路径，将自动创建为项目。"),
                        style = TrefoilType.preview,
                        color = c.muted,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                    )
                } else if (filteredRecent.isEmpty()) {
                    Text(
                        tr("No recent directories match \"${pathInput.trim()}\".", "没有匹配“${pathInput.trim()}”的最近目录。"),
                        style = TrefoilType.preview,
                        color = c.muted,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                    )
                }
                recentShown.forEach { project ->
                    val isSelected = sameWorkspaceDirectory(selectedDirectory, project.path)
                    ProjectRow(
                        project = project,
                        selected = isSelected,
                        lastActive = activity[project.id]?.let { relativeThreadTime(java.time.Instant.ofEpochMilli(it).toString(), now) },
                    ) {
                        onSelectDirectory(project.path, project.id)
                    }
                }
                if (hiddenRecent > 0) {
                    val showAllLabel = tr("Show all ${filteredRecent.size} directories", "显示全部 ${filteredRecent.size} 个目录")
                    Row(
                        Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(12.dp)).focusRing().handPointer()
                            .clickable(role = Role.Button, onClick = { showAllRecent = true })
                            .semantics(mergeDescendants = true) { contentDescription = showAllLabel }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(showAllLabel, style = TrefoilType.meta.copy(fontSize = 13.sp), color = c.accent, modifier = Modifier.weight(1f))
                        Icon(TfIcons.ChevronDown, null, Modifier.size(16.dp), tint = c.accent)
                    }
                }
            }
        }

        // Optional toggle when user selects a brand-new directory path that might not exist yet on disk.
        val isNewDirectory = selectedDirectory.isNotBlank() && projects.none { sameWorkspaceDirectory(it.path, selectedDirectory) }
        if (isNewDirectory) {
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Checkbox, onClick = { onCreateIfMissingChange(!createIfMissing) })
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = createIfMissing,
                    onCheckedChange = onCreateIfMissingChange,
                    colors = CheckboxDefaults.colors(checkedColor = c.accent, uncheckedColor = c.muted),
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    tr("Create directory if missing", "目录不存在时自动创建"),
                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DirectoryTabChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    Box(
        modifier.height(30.dp).clip(RoundedCornerShape(8.dp))
            .background(if (selected) c.sheet else Color.Transparent)
            .focusRing().handPointer()
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = TrefoilType.meta.copy(fontSize = 12.sp),
            color = if (selected) c.text else c.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DirectoryEntryRow(
    entry: FilesystemBrowseEntry,
    selected: Boolean,
    isExistingProject: Boolean,
    onEnter: () -> Unit,
    onPick: () -> Unit,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(shape)
            .background(if (selected) c.accentSoft else Color.Transparent)
            .focusRing().handPointer()
            .clickable(role = Role.Button, onClickLabel = tr("Open folder", "打开文件夹"), onClick = onEnter)
            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            TfIcons.Folder,
            null,
            Modifier.size(16.dp),
            tint = if (selected || isExistingProject) c.accent else c.muted,
        )
        Text(
            entry.name,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (isExistingProject && !selected) {
            Text(
                tr("Project", "已有"),
                style = TrefoilType.meta.copy(fontSize = 10.sp),
                color = c.muted,
                modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(c.s2).padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        TfIconButton(
            icon = if (selected) TfIcons.Check else TfIcons.Plus,
            label = tr("Select ${entry.name}", "选用 ${entry.name}"),
            onClick = onPick,
            modifier = Modifier.size(30.dp),
            iconSize = 15.dp,
            tint = if (selected) c.accent else c.muted,
        )
    }
}
