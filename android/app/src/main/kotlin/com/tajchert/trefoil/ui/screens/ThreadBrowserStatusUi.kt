package com.tajchert.trefoil.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfDropdownMenu
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilColors
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.tr
import java.net.URI

internal enum class BrowserLivePhase { Loading, Failed, Active, Idle }

internal data class ThreadScreenGroup(
    val threadId: String,
    val threadTitle: String,
    val projectTitle: String?,
    val isCurrentThread: Boolean,
    val browsers: List<ScreenTarget.Browser>,
    val devices: List<ScreenTarget.Device>,
) {
    val totalCount: Int get() = browsers.size + devices.size
}

/**
 * Shell-level preferences and navigation hooks for per-thread browser categorization and
 * live browser status in the conversation header. Provided via [LocalThreadBrowserUi].
 */
internal data class ThreadBrowserUi(
    val pinnedThreadIds: Set<String> = emptySet(),
    val hiddenThreadIds: Set<String> = emptySet(),
    val onSetHeaderVisible: (String, Boolean) -> Unit = { _, _ -> },
    val onOpenBrowserTarget: ((ScreenTarget.Browser) -> Unit)? = null,
    val onOpenScreensCatalog: (() -> Unit)? = null,
    val onJumpToThread: ((String) -> Unit)? = null,
) {
    fun isHeaderShown(threadId: String?, hasBrowsers: Boolean): Boolean {
        if (threadId.isNullOrBlank()) return false
        if (threadId in hiddenThreadIds) return false
        return threadId in pinnedThreadIds || hasBrowsers
    }

    fun isHeaderPinned(threadId: String?): Boolean = !threadId.isNullOrBlank() && threadId in pinnedThreadIds
}

internal val LocalThreadBrowserUi = compositionLocalOf { ThreadBrowserUi() }

internal fun browserLivePhase(browser: ScreenTarget.Browser): BrowserLivePhase = when (browser.navState.lowercase()) {
    "loading", "navigating", "pending" -> BrowserLivePhase.Loading
    "loadfailed", "failed", "error" -> BrowserLivePhase.Failed
    "success", "ready", "loaded" -> BrowserLivePhase.Active
    else -> if (browser.url.isNotBlank()) BrowserLivePhase.Active else BrowserLivePhase.Idle
}

internal fun aggregateBrowserPhase(browsers: List<ScreenTarget.Browser>): BrowserLivePhase {
    if (browsers.isEmpty()) return BrowserLivePhase.Idle
    val phases = browsers.map(::browserLivePhase)
    return when {
        BrowserLivePhase.Loading in phases -> BrowserLivePhase.Loading
        BrowserLivePhase.Failed in phases -> BrowserLivePhase.Failed
        BrowserLivePhase.Active in phases -> BrowserLivePhase.Active
        else -> BrowserLivePhase.Idle
    }
}

internal fun BrowserLivePhase.color(c: TrefoilColors): Color = when (this) {
    BrowserLivePhase.Loading -> c.blue
    BrowserLivePhase.Failed -> c.red
    BrowserLivePhase.Active -> c.accent
    BrowserLivePhase.Idle -> c.muted
}

internal fun BrowserLivePhase.label(): String = when (this) {
    BrowserLivePhase.Loading -> l10n("Loading", "加载中")
    BrowserLivePhase.Failed -> l10n("Failed", "加载失败")
    BrowserLivePhase.Active -> l10n("Live", "运行中")
    BrowserLivePhase.Idle -> l10n("Idle", "空闲")
}

internal fun shortBrowserHost(url: String, fallbackTitle: String): String {
    val host = runCatching { URI(url.trim()).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() }
    if (host != null) return host
    return fallbackTitle.trim().ifBlank { l10n("Browser", "浏览器") }
}

internal fun resolveThreadTitle(threadId: String, threads: List<ThreadSummary>): String {
    val found = threads.firstOrNull { it.id == threadId }
    val title = found?.title?.trim().orEmpty()
    if (title.isNotEmpty()) return title
    val shortId = if (threadId.length > 10) threadId.take(8) else threadId
    return l10n("Thread $shortId", "会话 $shortId")
}

internal fun groupScreensByThread(
    catalog: ScreenCatalog,
    threads: List<ThreadSummary>,
    projects: List<Project>,
    currentThreadId: String?,
): List<ThreadScreenGroup> {
    val browsersByThread = catalog.effectiveAllBrowsers.groupBy { it.threadId }
    val devicesByThread = catalog.effectiveAllDevices.groupBy { it.threadId }
    val threadIds = linkedSetOf<String>()
    threadIds.addAll(browsersByThread.keys)
    threadIds.addAll(devicesByThread.keys)
    if (threadIds.isEmpty()) return emptyList()
    val projectById = projects.associateBy { it.id }
    val threadById = threads.associateBy { it.id }
    return threadIds.map { tid ->
        val thread = threadById[tid]
        val projectTitle = thread?.projectId?.let { projectById[it]?.title }?.takeIf { it.isNotBlank() }
        ThreadScreenGroup(
            threadId = tid,
            threadTitle = resolveThreadTitle(tid, threads),
            projectTitle = projectTitle,
            isCurrentThread = tid == currentThreadId,
            browsers = browsersByThread[tid].orEmpty(),
            devices = devicesByThread[tid].orEmpty(),
        )
    }.sortedWith(
        compareByDescending<ThreadScreenGroup> { it.isCurrentThread }
            .thenByDescending { it.browsers.size }
            .thenBy { it.threadTitle.lowercase() },
    )
}

/**
 * Live browser status pill for the conversation top-right header. Shows the current thread's
 * browser phase and active page host/count, and opens a compact live status menu on click.
 */
@Composable
internal fun ThreadBrowserHeaderAction(
    state: ClientState,
    threadId: String?,
    onOpenBrowser: (ScreenTarget.Browser) -> Unit,
    onOpenCatalog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (threadId.isNullOrBlank()) return
    val ui = LocalThreadBrowserUi.current
    val browsers = remember(state.screens, threadId) { state.screens.browsersFor(threadId) }
    if (!ui.isHeaderShown(threadId, browsers.isNotEmpty())) return

    val c = Tf.colors
    val phase = remember(browsers) { aggregateBrowserPhase(browsers) }
    val primary = browsers.firstOrNull()
    val tint = phase.color(c)
    val bg = when (phase) {
        BrowserLivePhase.Idle -> c.s2
        else -> tint.copy(alpha = 0.14f)
    }
    val label = when {
        primary == null -> tr("Idle", "空闲")
        phase == BrowserLivePhase.Loading -> tr("Loading", "加载中")
        phase == BrowserLivePhase.Failed -> tr("Failed", "失败")
        else -> {
            val host = shortBrowserHost(primary.url, primary.title)
            if (browsers.size > 1) "$host · ${browsers.size}" else host
        }
    }
    val desc = tr(
        "Browser status: ${phase.label()}, ${browsers.size} tab(s)",
        "浏览器实时状态：${phase.label()}，共 ${browsers.size} 个页面",
    )
    var menuOpen by remember { mutableStateOf(false) }

    Box(modifier) {
        Surface(
            onClick = { menuOpen = true },
            shape = RoundedCornerShape(16.dp),
            color = bg,
            contentColor = if (phase == BrowserLivePhase.Idle) c.text else tint,
            border = if (phase == BrowserLivePhase.Idle) BorderStroke(1.dp, c.line) else null,
            modifier = Modifier
                .padding(end = 2.dp)
                .focusRing(RoundedCornerShape(16.dp))
                .handPointer()
                .semantics {
                    contentDescription = desc
                    role = Role.Button
                },
        ) {
            Row(
                Modifier.height(32.dp).padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(Modifier.size(6.dp).background(tint, CircleShape))
                Icon(TfIcons.Globe, null, Modifier.size(14.dp), tint = tint)
                RollingNumericText(
                    text = label,
                    modifier = Modifier.widthIn(max = 88.dp),
                    style = TrefoilType.meta.copy(
                        fontWeight = FontWeight.Medium,
                    ),
                    color = if (phase == BrowserLivePhase.Idle) c.text else tint,
                    overflow = TextOverflow.Ellipsis,
                    allowTrailingEllipsis = true,
                )
            }
        }

        TfDropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            modifier = Modifier.widthIn(min = 240.dp, max = 320.dp),
        ) {
            val threadTitle = resolveThreadTitle(threadId, state.threads)
            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(
                    text = threadTitle,
                    style = TrefoilType.meta.copy(color = c.muted),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier.padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(7.dp).background(tint, CircleShape))
                    Text(
                        text = tr("Browser · ${phase.label()}", "浏览器 · ${phase.label()}"),
                        style = MaterialTheme.typography.titleSmall.copy(color = c.text),
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            if (browsers.isEmpty()) {
                DropdownMenuItem(
                    text = {
                        Text(
                            tr("No active browser tab yet", "当前暂无打开的浏览器页面"),
                            style = TrefoilType.meta,
                            color = c.muted,
                        )
                    },
                    enabled = false,
                    onClick = {},
                )
            } else {
                browsers.forEach { browser ->
                    val itemPhase = browserLivePhase(browser)
                    val itemTint = itemPhase.color(c)
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(
                                    text = browser.title.ifBlank { tr("Browser", "浏览器") },
                                    style = TrefoilType.rowTitle.copy(fontSize = 14.sp),
                                    color = c.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${itemPhase.label()} · ${browser.url.ifBlank { tr("No URL", "暂无网址") }}",
                                    style = TrefoilType.meta,
                                    color = c.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        leadingIcon = { Box(Modifier.size(8.dp).background(itemTint, CircleShape)) },
                        trailingIcon = { Icon(TfIcons.ChevronRight, null, Modifier.size(16.dp), tint = c.muted) },
                        onClick = {
                            menuOpen = false
                            onOpenBrowser(browser)
                        },
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            DropdownMenuItem(
                text = { Text(tr("Hide in header", "从右上角隐藏")) },
                leadingIcon = { Icon(TfIcons.Close, null, Modifier.size(18.dp)) },
                onClick = {
                    menuOpen = false
                    ui.onSetHeaderVisible(threadId, false)
                },
            )
            DropdownMenuItem(
                text = { Text(tr("All browser sessions", "全部会话浏览器")) },
                leadingIcon = { Icon(TfIcons.Globe, null, Modifier.size(18.dp)) },
                onClick = {
                    menuOpen = false
                    onOpenCatalog()
                },
            )
        }
    }
}

/**
 * Group header for one thread inside the Screen Sessions catalog: shows thread title,
 * project tag, current-thread indicator, header-status pin toggle, and optional jump-to-thread action.
 */
@Composable
internal fun ThreadScreenGroupHeader(
    group: ThreadScreenGroup,
    onJumpToThread: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val ui = LocalThreadBrowserUi.current
    val headerShown = ui.isHeaderShown(group.threadId, group.browsers.isNotEmpty())
    val headerPinned = ui.isHeaderPinned(group.threadId)
    val toggleTarget = !headerShown

    Row(
        modifier = modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp, start = 4.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = group.threadTitle,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (group.isCurrentThread) {
                    Surface(shape = RoundedCornerShape(6.dp), color = c.accent.copy(alpha = 0.14f)) {
                        Text(
                            text = tr("Current", "当前会话"),
                            style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            color = c.accent,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            val metaParts = buildList {
                group.projectTitle?.let { add(it) }
                if (group.browsers.isNotEmpty()) add(tr("${group.browsers.size} browser(s)", "${group.browsers.size} 个浏览器"))
                if (group.devices.isNotEmpty()) add(tr("${group.devices.size} device(s)", "${group.devices.size} 个设备"))
            }
            if (metaParts.isNotEmpty()) {
                RollingNumericText(
                    text = metaParts.joinToString(" · "),
                    style = TrefoilType.meta,
                    color = c.muted,
                    overflow = TextOverflow.Ellipsis,
                    allowTrailingEllipsis = true,
                )
            }
        }
        if (group.browsers.isNotEmpty()) {
            Surface(
                onClick = { ui.onSetHeaderVisible(group.threadId, toggleTarget) },
                shape = RoundedCornerShape(14.dp),
                color = if (headerShown) c.accent.copy(alpha = 0.14f) else c.s2,
                border = if (headerShown) null else BorderStroke(1.dp, c.line),
                modifier = Modifier.focusRing(RoundedCornerShape(14.dp)).handPointer(),
            ) {
                Row(
                    Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (headerShown) TfIcons.Check else TfIcons.Globe,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = if (headerShown) c.accent else c.muted,
                    )
                    Text(
                        text = when {
                            headerPinned -> tr("Pinned in header", "右上角常驻")
                            headerShown -> tr("In header", "右上角显示")
                            else -> tr("Show in header", "显示到右上角")
                        },
                        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        color = if (headerShown) c.accent else c.muted,
                        maxLines = 1,
                    )
                }
            }
        }
        if (!group.isCurrentThread && onJumpToThread != null) {
            Surface(
                onClick = { onJumpToThread(group.threadId) },
                shape = RoundedCornerShape(14.dp),
                color = c.s2,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.focusRing(RoundedCornerShape(14.dp)).handPointer(),
            ) {
                Text(
                    text = tr("Open", "进会话"),
                    style = TrefoilType.meta.copy(fontSize = 11.sp),
                    color = c.text,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
        }
    }
}

/** Compact live phase + thread-ownership tag shown inside a browser session card. */
@Composable
internal fun BrowserLiveMetaRow(
    browser: ScreenTarget.Browser,
    threadLabel: String?,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val phase = browserLivePhase(browser)
    val tint = phase.color(c)
    Row(
        modifier = modifier.padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(shape = RoundedCornerShape(6.dp), color = tint.copy(alpha = 0.14f)) {
            Row(
                Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.size(6.dp).background(tint, CircleShape))
                Text(phase.label(), style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium), color = tint, maxLines = 1)
            }
        }
        if (!threadLabel.isNullOrBlank()) {
            Text(
                text = threadLabel,
                style = TrefoilType.meta.copy(fontSize = 11.sp),
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/** Filter strip at the top of Screen Sessions catalog: switch between all threads grouped vs current thread only. */
@Composable
internal fun ScreenCatalogFilterBar(
    currentOnly: Boolean,
    onSelectCurrentOnly: (Boolean) -> Unit,
    allCount: Int,
    currentCount: Int,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    Row(
        modifier = modifier.fillMaxWidth().padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = !currentOnly,
            onClick = { onSelectCurrentOnly(false) },
            label = { RollingNumericText(tr("By thread ($allCount)", "按会话分类 ($allCount)")) },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = c.accent.copy(alpha = 0.16f),
                selectedLabelColor = c.accent,
            ),
        )
        FilterChip(
            selected = currentOnly,
            onClick = { onSelectCurrentOnly(true) },
            label = { RollingNumericText(tr("Current thread ($currentCount)", "当前会话 ($currentCount)")) },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = c.accent.copy(alpha = 0.16f),
                selectedLabelColor = c.accent,
            ),
        )
    }
}

/** Menu item inside the conversation overflow menu to let the user toggle live browser status in the top-right header. */
@Composable
internal fun ThreadBrowserHeaderMenuItem(
    state: ClientState,
    threadId: String?,
    onCloseMenu: () -> Unit,
) {
    if (threadId.isNullOrBlank()) return
    val ui = LocalThreadBrowserUi.current
    val hasBrowsers = remember(state.screens, threadId) { state.screens.browsersFor(threadId).isNotEmpty() }
    val shown = ui.isHeaderShown(threadId, hasBrowsers)
    DropdownMenuItem(
        text = {
            Text(
                if (shown) tr("Hide browser status in header", "从右上角隐藏浏览器状态")
                else tr("Show browser status in header", "在右上角显示浏览器状态"),
            )
        },
        leadingIcon = { Icon(TfIcons.Globe, null, Modifier.size(18.dp)) },
        onClick = {
            onCloseMenu()
            ui.onSetHeaderVisible(threadId, !shown)
        },
    )
}
