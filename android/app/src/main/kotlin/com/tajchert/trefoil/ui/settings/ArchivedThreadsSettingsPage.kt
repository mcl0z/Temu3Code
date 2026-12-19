package com.tajchert.trefoil.ui.settings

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ArchivedLoadStatus
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.core.model.ThreadTarget
import com.tajchert.trefoil.ui.Md3ContainedLoadingIndicator
import com.tajchert.trefoil.ui.Md3MorphingLoadingIndicator
import com.tajchert.trefoil.ui.ProviderMark
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.inbox.LocalInboxUi
import com.tajchert.trefoil.ui.parseThreadTimestampMillis
import com.tajchert.trefoil.ui.relativeThreadTime
import com.tajchert.trefoil.ui.tr
import java.util.Locale

@Immutable
internal data class ArchivedSettingsEntry(
    val environmentId: String,
    val environmentName: String,
    val isCurrentMachine: Boolean,
    val canMutate: Boolean,
    val thread: ThreadSummary,
    val projectTitle: String,
    val providerDriver: String?,
) {
    val stableKey: String get() = "$environmentId:${thread.id}"
}

@Immutable
internal data class ArchivedSettingsGroup(
    val key: String,
    val title: String,
    val environmentName: String?,
    val entries: List<ArchivedSettingsEntry>,
)

@Immutable
internal data class ArchivedMachineOption(
    val environmentId: String,
    val name: String,
    val count: Int,
)

/**
 * Merges archived threads from the active machine and any live pooled machines, deduplicated per machine,
 * ordered newest-archived first.
 */
internal fun collectArchivedSettingsEntries(
    state: ClientState,
    aggregation: InboxAggregationResult,
): List<ArchivedSettingsEntry> {
    val out = ArrayList<ArchivedSettingsEntry>()
    val seenMachines = HashSet<String>()

    fun addMachine(
        envId: String,
        envName: String,
        isCurrent: Boolean,
        canMutate: Boolean,
        threads: List<ThreadSummary>,
        projects: List<Project>,
        driverByInstance: Map<String, String>,
    ) {
        if (!seenMachines.add(envId)) return
        val projectMap = projects.associateBy { it.id }
        val seenIds = HashSet<String>(threads.size)
        for (thread in threads) {
            if (thread.deletedAt != null || !seenIds.add(thread.id)) continue
            if (thread.parentThreadId != null && (thread.relationshipToParent == "subagent" || thread.sideChat)) continue
            val instanceId = thread.providerInstanceId ?: thread.modelInstanceId
            val driver = instanceId?.let(driverByInstance::get)
            out += ArchivedSettingsEntry(
                environmentId = envId,
                environmentName = envName,
                isCurrentMachine = isCurrent,
                canMutate = canMutate,
                thread = if (thread.archived) thread else thread.copy(archived = true),
                projectTitle = projectMap[thread.projectId]?.title ?: "",
                providerDriver = driver,
            )
        }
    }

    state.environment?.let { env ->
        val inlineArchived = state.threads.filter { it.archived || it.archivedAt != null }
        val combinedThreads = if (state.archived.threads.isNotEmpty()) {
            val ids = state.archived.threads.mapTo(HashSet()) { it.id }
            state.archived.threads + inlineArchived.filterNot { it.id in ids }
        } else {
            inlineArchived
        }
        val combinedProjects = (state.projects + state.archived.projects).distinctBy { it.id }
        val drivers = state.providers.associate { it.instanceId to it.driver }
        addMachine(
            envId = env.id,
            envName = env.name,
            isCurrent = true,
            canMutate = state.canWriteThreads && state.connection == ConnectionStatus.Connected,
            threads = combinedThreads,
            projects = combinedProjects,
            driverByInstance = drivers,
        )
    }

    for (snap in aggregation.snapshots) {
        if (snap.environmentId in seenMachines) continue
        val inlineArchived = snap.threads.filter { it.archived || it.archivedAt != null }
        val combinedThreads = if (snap.archivedThreads.isNotEmpty()) {
            val ids = snap.archivedThreads.mapTo(HashSet()) { it.id }
            snap.archivedThreads + inlineArchived.filterNot { it.id in ids }
        } else {
            inlineArchived
        }
        if (combinedThreads.isEmpty()) continue
        val combinedProjects = (snap.projects + snap.archivedProjects).distinctBy { it.id }
        val drivers = snap.providers.associate { it.instanceId to it.driver }
        addMachine(
            envId = snap.environmentId,
            envName = snap.environmentName,
            isCurrent = false,
            canMutate = snap.isLive,
            threads = combinedThreads,
            projects = combinedProjects,
            driverByInstance = drivers,
        )
    }

    return out.sortedWith(
        compareByDescending<ArchivedSettingsEntry> {
            it.thread.archivedAt ?: it.thread.updatedAt ?: it.thread.createdAt ?: ""
        }.thenBy { it.stableKey },
    )
}

/** Filters and groups archived entries by project (matching T3 Code's `ArchivedThreadsPanel`). */
internal fun filterAndGroupArchivedEntries(
    entries: List<ArchivedSettingsEntry>,
    machineIdFilter: String?,
    query: String,
    untitledProjectLabel: String,
): List<ArchivedSettingsGroup> {
    val q = query.trim().lowercase(Locale.ROOT)
    val filtered = entries.filter { entry ->
        (machineIdFilter == null || entry.environmentId == machineIdFilter) &&
            (q.isEmpty() ||
                entry.thread.title.lowercase(Locale.ROOT).contains(q) ||
                entry.projectTitle.lowercase(Locale.ROOT).contains(q) ||
                entry.thread.branch?.lowercase(Locale.ROOT)?.contains(q) == true ||
                entry.environmentName.lowercase(Locale.ROOT).contains(q))
    }
    if (filtered.isEmpty()) return emptyList()
    val multipleMachines = filtered.mapTo(HashSet()) { it.environmentId }.size > 1
    val grouped = LinkedHashMap<String, MutableList<ArchivedSettingsEntry>>()
    for (entry in filtered) {
        val groupKey = "${entry.environmentId}:${entry.thread.projectId}"
        grouped.getOrPut(groupKey) { ArrayList() }.add(entry)
    }
    return grouped.map { (key, list) ->
        val first = list.first()
        ArchivedSettingsGroup(
            key = key,
            title = first.projectTitle.ifBlank { untitledProjectLabel },
            environmentName = if (multipleMachines) first.environmentName else null,
            entries = list,
        )
    }
}

@Composable
internal fun ArchivedThreadsSettingsSection(
    state: ClientState,
    actions: SettingsActions,
    initialQuery: String = "",
) {
    val c = Tf.colors
    val inboxUi = LocalInboxUi.current
    var query by rememberSaveable(state.environment?.id) { mutableStateOf(initialQuery) }
    var machineFilter by rememberSaveable(state.environment?.id) { mutableStateOf<String?>(null) }
    var deleteConfirm by remember { mutableStateOf<ArchivedSettingsEntry?>(null) }

    LaunchedEffect(state.environment?.id, state.connection, state.shellLive) {
        if (state.connection == ConnectionStatus.Connected && state.shellLive) {
            actions.onLoadArchivedThreads(false, true)
        }
    }

    val allEntries = remember(state.environment, state.archived, state.threads, state.projects, state.providers, state.canWriteThreads, state.connection, inboxUi.aggregation) {
        collectArchivedSettingsEntries(state, inboxUi.aggregation)
    }
    val machineOptions = remember(allEntries, state.environment, inboxUi.aggregation) {
        val counts = allEntries.groupingBy { it.environmentId }.eachCount()
        val options = LinkedHashMap<String, ArchivedMachineOption>()
        state.environment?.let { env ->
            options[env.id] = ArchivedMachineOption(env.id, env.name, counts[env.id] ?: 0)
        }
        for (snap in inboxUi.aggregation.snapshots) {
            if (snap.environmentId !in options && (snap.isLive || (counts[snap.environmentId] ?: 0) > 0)) {
                options[snap.environmentId] = ArchivedMachineOption(
                    environmentId = snap.environmentId,
                    name = snap.environmentName,
                    count = counts[snap.environmentId] ?: 0,
                )
            }
        }
        options.values.toList()
    }
    LaunchedEffect(machineOptions, machineFilter) {
        if (machineFilter != null && machineOptions.none { it.environmentId == machineFilter }) {
            machineFilter = null
        }
    }
    val untitledProject = tr("General", "未分类项目")
    val groups = remember(allEntries, machineFilter, query, untitledProject) {
        filterAndGroupArchivedEntries(allEntries, machineFilter, query, untitledProject)
    }

    val anyLoading = state.archived.status == ArchivedLoadStatus.Loading ||
        inboxUi.aggregation.snapshots.any { it.archivedStatus == ArchivedLoadStatus.Loading }
    val loadError = state.archived.error
    val connected = state.connection == ConnectionStatus.Connected

    // Search + refresh toolbar
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = c.s1,
            border = BorderStroke(1.dp, c.line),
            modifier = Modifier.weight(1f).heightIn(min = 38.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(TfIcons.Search, null, Modifier.size(16.dp), tint = c.muted)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            tr("Search archived threads…", "搜索已归档对话…"),
                            style = TrefoilType.meta,
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TrefoilType.meta.copy(color = c.text),
                        cursorBrush = SolidColor(c.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    TfIconButton(
                        TfIcons.Close,
                        tr("Clear search", "清除搜索"),
                        { query = "" },
                        Modifier.size(24.dp),
                        iconSize = 14.dp,
                        tint = c.muted,
                    )
                }
            }
        }
        Surface(
            onClick = { if (connected) actions.onLoadArchivedThreads(true, true) },
            enabled = connected && !anyLoading,
            shape = RoundedCornerShape(10.dp),
            color = c.s1,
            border = BorderStroke(1.dp, c.line),
            modifier = Modifier.heightIn(min = 38.dp).handPointer(connected && !anyLoading),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (anyLoading) {
                    Md3MorphingLoadingIndicator(size = 15.dp, color = c.accent)
                } else {
                    Icon(TfIcons.Refresh, null, Modifier.size(15.dp), tint = if (connected) c.text else c.muted)
                }
                Text(
                    tr("Refresh", "刷新"),
                    style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                    color = if (connected) c.text else c.muted,
                )
            }
        }
    }

    if (machineOptions.size > 1) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArchivedScopeChip(
                label = tr("All (${allEntries.size})", "全部 (${allEntries.size})"),
                selected = machineFilter == null,
                onClick = { machineFilter = null },
            )
            machineOptions.forEach { opt ->
                ArchivedScopeChip(
                    label = "${opt.name} (${opt.count})",
                    selected = machineFilter == opt.environmentId,
                    onClick = { machineFilter = opt.environmentId },
                )
            }
        }
    }

    when {
        !connected && allEntries.isEmpty() -> {
            ArchivedEmptyPanel(
                title = tr("Not connected", "尚未连接设备"),
                subtitle = tr("Connect to a machine to browse its archived threads.", "连接设备后即可查看和管理已归档对话。"),
            )
        }
        anyLoading && allEntries.isEmpty() -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = c.s1,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 36.dp, horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Md3ContainedLoadingIndicator()
                    Text(tr("Loading archived threads…", "正在加载已归档对话…"), style = TrefoilType.meta, color = c.muted)
                }
            }
        }
        loadError != null && allEntries.isEmpty() -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = c.s1,
                border = BorderStroke(1.dp, c.red.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(tr("Could not load archived threads", "无法加载已归档对话"), style = TrefoilType.rowTitle, color = c.text)
                    Text(loadError, style = TrefoilType.meta, color = c.muted)
                    OutlinedButton(onClick = { actions.onLoadArchivedThreads(true, true) }) {
                        Text(tr("Retry", "重试"))
                    }
                }
            }
        }
        groups.isEmpty() -> {
            val isFiltered = query.isNotBlank() || machineFilter != null
            ArchivedEmptyPanel(
                title = if (isFiltered) tr("No matching archived threads", "没有匹配的已归档对话") else tr("No archived threads", "暂无已归档对话"),
                subtitle = if (isFiltered) {
                    tr("Try clearing your search or switching machines.", "尝试清空搜索词或切换设备筛选。")
                } else {
                    tr("Threads you archive will appear here so you can read, restore, or delete them anytime.", "被归档的对话会收纳在这里，随时可以只读浏览、取消归档或删除。")
                },
            )
        }
        else -> {
            val nowMillis = System.currentTimeMillis()
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                groups.forEach { group ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(TfIcons.Folder, null, Modifier.size(14.dp), tint = c.muted)
                            Text(
                                group.title,
                                style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp),
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (group.environmentName != null) {
                                Surface(shape = RoundedCornerShape(6.dp), color = c.s2) {
                                    Text(
                                        group.environmentName,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                        style = TrefoilType.meta.copy(fontSize = 10.5.sp),
                                        color = c.muted,
                                        maxLines = 1,
                                    )
                                }
                            }
                            Text(
                                "${group.entries.size}",
                                style = TrefoilType.mono.copy(fontSize = 11.sp),
                                color = c.muted.copy(alpha = 0.8f),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = c.s1,
                            border = BorderStroke(1.dp, c.line),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                group.entries.forEachIndexed { idx, entry ->
                                    ArchivedThreadSettingsRow(
                                        entry = entry,
                                        nowMillis = nowMillis,
                                        onOpen = { actions.onOpenArchivedThread(entry.environmentId, entry.thread.id) },
                                        onUnarchive = { actions.onUnarchiveThread(ThreadTarget(entry.environmentId, entry.thread.id)) },
                                        onDelete = { deleteConfirm = entry },
                                    )
                                    if (idx < group.entries.lastIndex) {
                                        HorizontalDivider(
                                            color = c.line.copy(alpha = 0.65f),
                                            thickness = 0.75.dp,
                                            modifier = Modifier.padding(horizontal = 14.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleteConfirm?.let { entry ->
        val displayTitle = entry.thread.title.ifBlank { tr("Untitled thread", "无标题对话") }
        AlertDialog(
            onDismissRequest = { deleteConfirm = null },
            title = { Text(tr("Delete archived thread?", "永久删除已归档对话？")) },
            text = {
                Text(
                    tr(
                        "\"$displayTitle\" will be permanently deleted from ${entry.environmentName}. This cannot be undone.",
                        "「$displayTitle」将从 ${entry.environmentName} 中永久删除，此操作无法撤销。",
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        actions.onDeleteArchivedThread(ThreadTarget(entry.environmentId, entry.thread.id))
                        deleteConfirm = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.red, contentColor = c.onAccent),
                ) {
                    Text(tr("Delete", "删除"))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirm = null }) {
                    Text(tr("Cancel", "取消"))
                }
            },
        )
    }
}

@Composable
private fun ArchivedScopeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) c.accentSoft else c.s1,
        border = BorderStroke(1.dp, if (selected) c.accent.copy(alpha = 0.55f) else c.line),
        modifier = Modifier.handPointer(),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
            style = TrefoilType.meta.copy(
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) c.accent else c.muted,
            maxLines = 1,
        )
    }
}

@Composable
private fun ArchivedEmptyPanel(
    title: String,
    subtitle: String,
) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(c.s2),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TfIcons.Archive, null, Modifier.size(22.dp), tint = c.muted)
            }
            Spacer(Modifier.height(2.dp))
            Text(title, style = TrefoilType.rowTitle, color = c.text)
            Text(subtitle, style = TrefoilType.meta, color = c.muted)
        }
    }
}

@Composable
private fun ArchivedThreadSettingsRow(
    entry: ArchivedSettingsEntry,
    nowMillis: Long,
    onOpen: () -> Unit,
    onUnarchive: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = Tf.colors
    val title = entry.thread.title.ifBlank { tr("Untitled thread", "无标题对话") }
    val ts = parseThreadTimestampMillis(entry.thread.archivedAt ?: entry.thread.updatedAt ?: entry.thread.createdAt)
    val timeLabel = remember(ts, nowMillis) {
        if (ts > 0L) relativeThreadTime(entry.thread.archivedAt ?: entry.thread.updatedAt ?: entry.thread.createdAt, nowMillis) else ""
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .handPointer()
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!entry.providerDriver.isNullOrBlank()) {
            ProviderMark(entry.providerDriver, description = null, modifier = Modifier.size(18.dp))
        } else {
            Icon(TfIcons.Archive, null, Modifier.size(16.dp), tint = c.muted)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = TrefoilType.rowTitle.copy(fontSize = 14.sp),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val metaParts = buildList {
                entry.thread.branch?.takeIf { it.isNotBlank() }?.let { add(it) }
                if (timeLabel.isNotBlank()) add(tr("Archived $timeLabel", "归档于 $timeLabel"))
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    metaParts.joinToString(" · "),
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (entry.canMutate) {
            Surface(
                onClick = onUnarchive,
                shape = RoundedCornerShape(8.dp),
                color = c.accentSoft,
                modifier = Modifier.handPointer(),
            ) {
                Row(
                    Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(TfIcons.Unarchive, null, Modifier.size(14.dp), tint = c.accent)
                    Text(
                        tr("Restore", "恢复"),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                        color = c.accent,
                    )
                }
            }
            TfIconButton(
                TfIcons.Trash,
                tr("Delete", "删除"),
                onDelete,
                Modifier.size(30.dp),
                iconSize = 16.dp,
                tint = c.muted,
            )
        }
    }
}
