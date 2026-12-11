package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.core.model.ToolActivity
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.watch.LocalWatchConversationChrome
import com.tajchert.trefoil.ui.watch.LocalWatchEnv
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

private val toolDetailJson = Json { ignoreUnknownKeys = true; isLenient = true }
private val camelCaseSplitRegex = Regex("([a-z0-9])([A-Z])")
private val imagePathExtRegex = Regex("""\.(png|jpe?g|webp|gif|bmp)$""", RegexOption.IGNORE_CASE)
private val codeSearchLineRegex = Regex("""^([^\s:][^:]{0,220}):(\d+)(?::\d+)?[:\s]+(.*)$""")

internal data class ToolKvField(
    val key: String,
    val label: String,
    val value: String,
    val isUrl: Boolean = false,
    val isCode: Boolean = false,
    val isError: Boolean = false,
)

private fun parseJsonObjectOrNull(raw: String?): JsonObject? {
    val trimmed = raw?.trim() ?: return null
    if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
    return runCatching { toolDetailJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
}

private fun JsonObject.firstString(vararg keys: String): String? {
    for (k in keys) {
        val v = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
        if (!v.isNullOrEmpty()) return v
    }
    return null
}

private fun formatToolFieldLabel(key: String): String = when (key) {
    "url", "pageUrl", "href" -> l10n("URL", "网址")
    "title", "pageTitle" -> l10n("Title", "标题")
    "reuseExistingTab" -> l10n("Reuse tab", "复用标签")
    "tabId" -> l10n("Tab", "标签")
    "action" -> l10n("Action", "操作")
    "selector", "locator", "ref" -> l10n("Target", "目标元素")
    "text", "value", "input" -> l10n("Text", "内容")
    "key" -> l10n("Key", "按键")
    "path", "filePath", "file_path", "target_file", "targetFile" -> l10n("Path", "路径")
    "cwd", "directory", "dir" -> l10n("Directory", "目录")
    "command", "cmd" -> l10n("Command", "命令")
    "query", "search", "q" -> l10n("Query", "搜索词")
    "pattern", "regex", "glob" -> l10n("Pattern", "匹配模式")
    "status", "state" -> l10n("Status", "状态")
    "error", "reason", "message" -> l10n("Message", "说明")
    "width" -> l10n("Width", "宽度")
    "height" -> l10n("Height", "高度")
    "timeoutMs", "timeout" -> l10n("Timeout", "超时")
    "includeImage" -> l10n("Include image", "附带截图")
    "save" -> l10n("Save file", "保存文件")
    "open", "show" -> l10n("Show preview", "显示预览")
    "startLine", "StartLine" -> l10n("Start line", "起始行")
    "endLine", "EndLine" -> l10n("End line", "结束行")
    "limit", "maxResults" -> l10n("Limit", "上限")
    else -> key.replace(camelCaseSplitRegex, "$1 $2")
        .replace('_', ' ')
        .replace('-', ' ')
        .trim()
        .replaceFirstChar { it.uppercaseChar() }
}

private fun formatJsonValueText(element: JsonElement): String? = when (element) {
    is JsonNull -> null
    is JsonPrimitive -> {
        val bool = element.booleanOrNull
        when {
            bool != null -> if (bool) l10n("Yes", "是") else l10n("No", "否")
            element.isString -> element.content.trim().takeIf { it.isNotEmpty() }
            else -> element.content
        }
    }
    is JsonArray -> {
        if (element.isEmpty()) null
        else if (element.all { it is JsonPrimitive }) {
            element.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { s -> s.isNotEmpty() } }
                .joinToString(", ")
                .takeIf { it.isNotEmpty() }
        } else {
            l10n("${element.size} items", "${element.size} 项")
        }
    }
    is JsonObject -> {
        if (element.isEmpty()) null
        else element.entries.take(4).mapNotNull { (k, v) ->
            val scalar = (v as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            "$k: $scalar"
        }.joinToString(" · ").ifEmpty { l10n("${element.size} fields", "${element.size} 个字段") }
    }
}

private val hiddenJsonFieldKeys = setOf("toolIcon", "snapshot", "accessibilityTree", "dom", "html", "base64", "dataUrl", "pixels")
private val codeLikeFieldKeys = setOf("selector", "locator", "ref", "path", "filePath", "file_path", "cwd", "command", "cmd", "pattern", "regex", "glob", "tabId", "script", "expression")

private fun jsonObjectToKvFields(obj: JsonObject, skipKeys: Set<String> = emptySet(), maxFields: Int = 10): List<ToolKvField> =
    obj.entries.asSequence()
        .filter { (k, _) -> k !in skipKeys && k !in hiddenJsonFieldKeys }
        .mapNotNull { (k, v) ->
            val text = formatJsonValueText(v) ?: return@mapNotNull null
            val isUrl = text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)
            ToolKvField(
                key = k,
                label = formatToolFieldLabel(k),
                value = text,
                isUrl = isUrl,
                isCode = !isUrl && (k in codeLikeFieldKeys || text.startsWith("/")),
                isError = k.equals("error", ignoreCase = true),
            )
        }
        .take(maxFields)
        .toList()

private fun extractDetailImages(activity: ToolActivity, outputObj: JsonObject?): List<RemoteFileReference> {
    val result = LinkedHashMap<String, RemoteFileReference>()
    activity.images.forEach { ref -> result[ref.identity] = ref }
    if (outputObj != null) {
        val candidateKeys = listOf("screenshotPath", "imagePath", "savedPath", "filePath", "path")
        for (k in candidateKeys) {
            val rawPath = outputObj.firstString(k) ?: continue
            if (rawPath.startsWith("/") && imagePathExtRegex.containsMatchIn(rawPath)) {
                val ref = RemoteFileReference(
                    path = rawPath,
                    fileName = rawPath.substringAfterLast('/'),
                    sourceThreadId = activity.sourceThreadId,
                )
                result.putIfAbsent(ref.identity, ref)
            }
        }
    }
    return result.values.toList()
}

private fun prettyPrintJsonIfPossible(raw: String): String {
    val trimmed = raw.trim()
    if ((!trimmed.startsWith("{") && !trimmed.startsWith("[")) || trimmed.length > 16_000) return raw
    return runCatching {
        val pretty = Json { prettyPrint = true; ignoreUnknownKeys = true; isLenient = true }
        val el = pretty.parseToJsonElement(trimmed)
        pretty.encodeToString(JsonElement.serializer(), el)
    }.getOrDefault(raw)
}

@Composable
internal fun ToolActivityDetailCard(
    activity: ToolActivity,
    live: Boolean = false,
    canLoadActivity: Boolean,
    onLoadActivity: (String) -> Unit,
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val watchMode = LocalWatchEnv.current.isWatchHardware || LocalWatchConversationChrome.current != null
    val activeThreadId = LocalActiveThreadId.current ?: activity.sourceThreadId

    val needsLoad = activity.outputOmitted || activity.detailsOmitted || activity.detailTruncated
    var autoLoadAttempted by remember(activity.id, needsLoad) { mutableStateOf(false) }
    var autoLoading by remember(activity.id) { mutableStateOf(false) }

    LaunchedEffect(activity.id, needsLoad, canLoadActivity) {
        if (needsLoad && canLoadActivity && !autoLoadAttempted) {
            autoLoadAttempted = true
            autoLoading = true
            onLoadActivity(activity.id)
        } else if (!needsLoad) {
            autoLoading = false
        }
    }

    val liveCommandStreaming = activity.kind == "command_execution" &&
        live &&
        activity.isRunning &&
        activeThreadId != null &&
        LocalConversationExtras.current.observeCommandOutput != null

    val iconKind = remember(activity) { workEntryIcon(activity) }
    val inputObj = remember(activity.input) { parseJsonObjectOrNull(activity.input) }
    val outputObj = remember(activity.output) { parseJsonObjectOrNull(activity.output) }
    val detailImages = remember(activity.images, outputObj) { extractDetailImages(activity, outputObj) }
    val structured = remember(activity) {
        listOfNotNull(activity.input, activity.output, activity.diffStr, activity.oldStr, activity.newStr, activity.searchResults, activity.failure)
            .filter { it.isNotBlank() }
    }
    val fallback = activity.detail.takeIf { it.isNotBlank() && structured.isEmpty() }
    val copyText = remember(structured, fallback) { (structured + listOfNotNull(fallback)).distinct().joinToString("\n\n") }
    var copied by remember(activity.id) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1400L)
            copied = false
        }
    }

    if (activity.kind in setOf("reasoning", "proposed_plan")) {
        val cardShape = RoundedCornerShape(12.dp)
        Surface(
            shape = cardShape,
            color = c.s1,
            border = BorderStroke(1.dp, c.line.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth().padding(start = if (watchMode) 6.dp else 20.dp, top = 4.dp, bottom = 6.dp),
        ) {
            Box(Modifier.padding(horizontal = if (watchMode) 10.dp else 12.dp, vertical = 10.dp)) {
                MarkdownContent(activity.reasoningText)
            }
        }
        return
    }

    val cardShape = RoundedCornerShape(12.dp)
    val startPad = if (watchMode) 4.dp else 20.dp
    val innerPadH = if (watchMode) 10.dp else 12.dp
    val innerPadV = if (watchMode) 8.dp else 10.dp
    val hasRawJson = inputObj != null || outputObj != null
    var showRawJson by remember(activity.id) { mutableStateOf(false) }

    Surface(
        shape = cardShape,
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(
            1.dp,
            if (activity.displayFailure) c.red.copy(alpha = 0.35f) else c.line.copy(alpha = 0.85f),
        ),
        modifier = Modifier.fillMaxWidth().padding(start = startPad, top = 4.dp, bottom = 6.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = innerPadH, vertical = innerPadV),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (liveCommandStreaming && activeThreadId != null) {
                CommandHeaderStrip(
                    command = activity.input,
                    exitCode = activity.exitCode,
                    running = true,
                    copyText = copyText,
                    copied = copied,
                    onCopy = {
                        clipboard.setText(AnnotatedString(copyText))
                        copied = true
                    },
                )
                LiveCommandOutputBox(
                    threadId = activeThreadId,
                    itemId = activity.sourceItemId ?: activity.id,
                    fallbackOutput = activity.output,
                )
            } else {
                when {
                    activity.kind == "command_execution" -> {
                        CommandDetailSection(
                            activity = activity,
                            copyText = copyText,
                            copied = copied,
                            onCopy = {
                                clipboard.setText(AnnotatedString(copyText))
                                copied = true
                            },
                            watchMode = watchMode,
                        )
                    }
                    activity.kind == "file_change" || !activity.diffStr.isNullOrBlank() || (!activity.oldStr.isNullOrBlank() && !activity.newStr.isNullOrBlank()) -> {
                        FileDiffDetailSection(
                            activity = activity,
                            copyText = copyText,
                            copied = copied,
                            onCopy = {
                                clipboard.setText(AnnotatedString(copyText))
                                copied = true
                            },
                            watchMode = watchMode,
                        )
                    }
                    iconKind == WorkIcon.Browser || iconKind == WorkIcon.Device -> {
                        BrowserOrDeviceDetailSection(
                            activity = activity,
                            inputObj = inputObj,
                            outputObj = outputObj,
                            fallback = fallback,
                            copyText = copyText,
                            copied = copied,
                            onCopy = {
                                clipboard.setText(AnnotatedString(copyText))
                                copied = true
                            },
                            onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } },
                            watchMode = watchMode,
                        )
                    }
                    iconKind == WorkIcon.CodeSearch || iconKind == WorkIcon.WebSearch -> {
                        SearchDetailSection(
                            activity = activity,
                            inputObj = inputObj,
                            outputObj = outputObj,
                            fallback = fallback,
                            copyText = copyText,
                            copied = copied,
                            onCopy = {
                                clipboard.setText(AnnotatedString(copyText))
                                copied = true
                            },
                            onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } },
                            watchMode = watchMode,
                        )
                    }
                    else -> {
                        GenericToolDetailSection(
                            activity = activity,
                            inputObj = inputObj,
                            outputObj = outputObj,
                            fallback = fallback,
                            copyText = copyText,
                            copied = copied,
                            onCopy = {
                                clipboard.setText(AnnotatedString(copyText))
                                copied = true
                            },
                            onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } },
                            watchMode = watchMode,
                        )
                    }
                }
            }

            if (detailImages.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    detailImages.forEach { ref ->
                        InlineOrCard(ref, Modifier.fillMaxWidth())
                    }
                }
            }

            activity.failure?.takeIf { it.isNotBlank() }?.let { err ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = c.red.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, c.red.copy(alpha = 0.30f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Text(
                            text = err,
                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                            color = c.red,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            if (needsLoad) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (autoLoading && canLoadActivity) {
                        WorkingSpinner(size = 12.dp, color = c.accent)
                        Text(
                            text = tr("Loading full output…", "正在自动加载完整结果…"),
                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                            color = c.muted,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Text(
                            text = when {
                                activity.detailsOmitted -> tr("File details omitted in snapshot.", "快照未包含完整文件详情。")
                                activity.detailTruncated -> tr("Full text omitted in snapshot.", "快照已截断完整内容。")
                                else -> tr("Full output omitted in snapshot.", "快照未包含完整输出。")
                            },
                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                            color = c.muted,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (canLoadActivity) {
                        Text(
                            text = tr("Reload", "加载输出"),
                            style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            color = c.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .handPointer()
                                .clickable(role = Role.Button) {
                                    autoLoading = true
                                    onLoadActivity(activity.id)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            if (hasRawJson && !watchMode) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .handPointer()
                        .clickable(role = Role.Button) { showRawJson = !showRawJson }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        if (showRawJson) TfIcons.ChevronDown else TfIcons.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = c.muted,
                    )
                    Text(
                        text = if (showRawJson) tr("Hide raw JSON", "收起原始 JSON") else tr("View raw JSON", "查看原始 JSON"),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                        color = c.muted,
                    )
                }
                if (showRawJson) {
                    val rawCombined = remember(activity.input, activity.output) {
                        listOfNotNull(
                            activity.input?.takeIf { it.isNotBlank() }?.let { prettyPrintJsonIfPossible(it) },
                            activity.output?.takeIf { it.isNotBlank() }?.let { prettyPrintJsonIfPossible(it) },
                        ).joinToString("\n\n")
                    }
                    CollapsibleMonoBox(rawCombined, maxCollapsedLines = 16)
                }
            }
        }
    }
}

@Composable
private fun CompactCopyButton(
    visible: Boolean,
    copied: Boolean,
    onCopy: () -> Unit,
) {
    if (!visible) return
    val c = Tf.colors
    TfIconButton(
        icon = if (copied) TfIcons.Check else Icons.Default.ContentCopy,
        label = if (copied) tr("Copied", "已复制") else tr("Copy details", "复制详情"),
        onClick = onCopy,
        modifier = Modifier.size(28.dp),
        iconSize = 14.dp,
        tint = if (copied) c.green else c.muted,
    )
}

@Composable
private fun CommandHeaderStrip(
    command: String?,
    exitCode: Int?,
    running: Boolean,
    copyText: String,
    copied: Boolean,
    onCopy: () -> Unit,
) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = c.s2,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SelectionContainer(Modifier.weight(1f)) {
                Text(
                    text = command?.takeIf { it.isNotBlank() }?.let { "$ $it" } ?: "$",
                    style = TrefoilType.code.copy(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
                    color = c.text,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (exitCode != null && !running) {
                val ok = exitCode == 0
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (ok) c.green.copy(alpha = 0.14f) else c.red.copy(alpha = 0.16f),
                ) {
                    Text(
                        text = if (ok) "0" else "exit $exitCode",
                        style = TrefoilType.mono.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = if (ok) c.green else c.red,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        maxLines = 1,
                    )
                }
            }
            CompactCopyButton(copyText.isNotBlank(), copied, onCopy)
        }
    }
}

@Composable
private fun CommandDetailSection(
    activity: ToolActivity,
    copyText: String,
    copied: Boolean,
    onCopy: () -> Unit,
    watchMode: Boolean,
) {
    CommandHeaderStrip(
        command = activity.input,
        exitCode = activity.exitCode,
        running = activity.isRunning,
        copyText = copyText,
        copied = copied,
        onCopy = onCopy,
    )
    val out = activity.output?.takeIf { it.isNotBlank() }
        ?: activity.detail.takeIf { it.isNotBlank() && it != activity.input }
    if (out != null) {
        CollapsibleMonoBox(out, maxCollapsedLines = if (watchMode) 8 else 14)
    }
}

@Composable
private fun FileDiffDetailSection(
    activity: ToolActivity,
    copyText: String,
    copied: Boolean,
    onCopy: () -> Unit,
    watchMode: Boolean,
) {
    val c = Tf.colors
    val stats = remember(activity.diffStr) { diffStats(activity.diffStr) }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!activity.fileName.isNullOrBlank()) {
            Surface(shape = RoundedCornerShape(7.dp), color = c.s2, modifier = Modifier.weight(1f, fill = false)) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(TfIcons.File, null, Modifier.size(12.dp), tint = c.muted)
                    Text(
                        text = activity.fileName.orEmpty(),
                        style = TrefoilType.mono.copy(fontSize = 11.5.sp),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        stats?.let { (added, removed) ->
            Text("+$added", style = TrefoilType.mono.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold), color = c.green)
            Text("−$removed", style = TrefoilType.mono.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold), color = c.red)
        }
        CompactCopyButton(copyText.isNotBlank(), copied, onCopy)
    }

    val diffText = activity.diffStr?.takeIf { it.isNotBlank() }
    if (diffText != null) {
        ColoredDiffBox(diffText, maxCollapsedLines = if (watchMode) 10 else 22)
    } else {
        val oldText = activity.oldStr?.takeIf { it.isNotBlank() }
        val newText = activity.newStr?.takeIf { it.isNotBlank() }
        if (oldText != null) {
            LabeledDiffBlock(label = tr("Before", "修改前"), text = oldText, tint = c.red, watchMode = watchMode)
        }
        if (newText != null) {
            LabeledDiffBlock(label = tr("After", "修改后"), text = newText, tint = c.green, watchMode = watchMode)
        }
    }
}

@Composable
private fun LabeledDiffBlock(label: String, text: String, tint: Color, watchMode: Boolean) {
    val c = Tf.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.08f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = tint)
        CollapsibleMonoBox(text, maxCollapsedLines = if (watchMode) 6 else 10, containerColor = Color.Transparent, padding = 0.dp)
    }
}

@Composable
private fun ColoredDiffBox(diff: String, maxCollapsedLines: Int) {
    val c = Tf.colors
    val allLines = remember(diff) { diff.lines() }
    var expanded by remember(diff) { mutableStateOf(false) }
    val truncated = !expanded && allLines.size > maxCollapsedLines
    val shown = if (truncated) allLines.take(maxCollapsedLines) else allLines
    val codeStyle = TrefoilType.code.copy(fontSize = 11.5.sp, lineHeight = 16.sp)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(c.s2)
            .padding(vertical = 4.dp),
    ) {
        SelectionContainer {
            Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                shown.forEach { line ->
                    val (bg, fg) = when {
                        line.startsWith("+") && !line.startsWith("+++") -> c.green.copy(alpha = 0.14f) to c.green
                        line.startsWith("-") && !line.startsWith("---") -> c.red.copy(alpha = 0.14f) to c.red
                        line.startsWith("@@") -> c.blue.copy(alpha = 0.12f) to c.blue
                        else -> Color.Transparent to c.muted
                    }
                    Text(
                        text = line,
                        style = codeStyle,
                        color = fg,
                        modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 8.dp, vertical = 1.dp),
                    )
                }
            }
        }
        if (allLines.size > maxCollapsedLines) {
            ExpandLinesToggle(
                expanded = expanded,
                totalLines = allLines.size,
                onToggle = { expanded = !expanded },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun BrowserOrDeviceDetailSection(
    activity: ToolActivity,
    inputObj: JsonObject?,
    outputObj: JsonObject?,
    fallback: String?,
    copyText: String,
    copied: Boolean,
    onCopy: () -> Unit,
    onOpenUrl: (String) -> Unit,
    watchMode: Boolean,
) {
    val c = Tf.colors
    val url = remember(inputObj, outputObj) {
        outputObj?.firstString("url", "pageUrl") ?: inputObj?.firstString("url", "pageUrl", "target")
    }
    val pageTitle = remember(outputObj, inputObj) {
        outputObj?.firstString("title", "pageTitle") ?: inputObj?.firstString("title")
    }
    val inputFields = remember(inputObj, url) {
        inputObj?.let { jsonObjectToKvFields(it, skipKeys = if (url != null) setOf("url", "pageUrl") else emptySet()) }.orEmpty()
    }
    val outputFields = remember(outputObj, url, pageTitle) {
        outputObj?.let {
            val skip = buildSet {
                if (url != null) { add("url"); add("pageUrl") }
                if (pageTitle != null) { add("title"); add("pageTitle") }
            }
            jsonObjectToKvFields(it, skipKeys = skip)
        }.orEmpty()
    }

    if (url != null || pageTitle != null) {
        Surface(
            shape = RoundedCornerShape(9.dp),
            color = c.s2,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (workEntryIcon(activity) == WorkIcon.Device) TfIcons.Smartphone else TfIcons.Browser,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = c.accent,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (!pageTitle.isNullOrBlank()) {
                        Text(
                            text = pageTitle,
                            style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            color = c.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!url.isNullOrBlank()) {
                        val clickableUrl = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
                        Text(
                            text = url,
                            style = TrefoilType.mono.copy(
                                fontSize = 11.5.sp,
                                textDecoration = if (clickableUrl) TextDecoration.Underline else TextDecoration.None,
                            ),
                            color = if (clickableUrl) c.blue else c.muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = if (clickableUrl) {
                                Modifier.handPointer().clickable(role = Role.Button) { onOpenUrl(url) }
                            } else Modifier,
                        )
                    }
                }
                CompactCopyButton(copyText.isNotBlank(), copied, onCopy)
            }
        }
    } else if (copyText.isNotBlank()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            CompactCopyButton(true, copied, onCopy)
        }
    }

    if (inputFields.isNotEmpty()) {
        KvFieldList(
            title = if (outputFields.isNotEmpty()) tr("Parameters", "参数") else null,
            fields = inputFields,
            onOpenUrl = onOpenUrl,
        )
    } else if (inputObj == null && !activity.input.isNullOrBlank()) {
        CollapsibleMonoBox(activity.input.orEmpty(), maxCollapsedLines = if (watchMode) 6 else 10)
    }

    if (outputFields.isNotEmpty()) {
        KvFieldList(
            title = tr("Result", "结果"),
            fields = outputFields,
            onOpenUrl = onOpenUrl,
        )
    } else if (outputObj == null && !activity.output.isNullOrBlank()) {
        CollapsibleMonoBox(activity.output.orEmpty(), maxCollapsedLines = if (watchMode) 6 else 12)
    } else if (inputFields.isEmpty() && outputFields.isEmpty() && url == null && !fallback.isNullOrBlank()) {
        CollapsibleMonoBox(fallback, maxCollapsedLines = if (watchMode) 6 else 10)
    }
}

@Composable
private fun SearchDetailSection(
    activity: ToolActivity,
    inputObj: JsonObject?,
    outputObj: JsonObject?,
    fallback: String?,
    copyText: String,
    copied: Boolean,
    onCopy: () -> Unit,
    onOpenUrl: (String) -> Unit,
    watchMode: Boolean,
) {
    val c = Tf.colors
    val query = remember(inputObj, activity.input) {
        inputObj?.firstString("query", "pattern", "q", "search", "glob")
            ?: activity.input?.takeIf { !it.trim().startsWith("{") }?.trim()
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!query.isNullOrBlank()) {
            Surface(shape = RoundedCornerShape(8.dp), color = c.s2, modifier = Modifier.weight(1f, fill = false)) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        if (workEntryIcon(activity) == WorkIcon.WebSearch) TfIcons.Globe else TfIcons.Search,
                        null,
                        Modifier.size(13.dp),
                        tint = c.accent,
                    )
                    Text(
                        text = query,
                        style = TrefoilType.mono.copy(fontSize = 12.sp),
                        color = c.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        CompactCopyButton(copyText.isNotBlank(), copied, onCopy)
    }

    val resultsText = activity.searchResults?.takeIf { it.isNotBlank() }
        ?: activity.output?.takeIf { it.isNotBlank() && outputObj == null }
        ?: fallback
    if (resultsText != null) {
        val lines = remember(resultsText) { resultsText.lines().filter { it.isNotBlank() } }
        val looksLikeCodeSearch = remember(lines) { lines.take(5).any { codeSearchLineRegex.matches(it) } }
        if (looksLikeCodeSearch) {
            var expanded by remember(resultsText) { mutableStateOf(false) }
            val limit = if (watchMode) 6 else 12
            val shown = if (!expanded && lines.size > limit) lines.take(limit) else lines
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.s2).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        shown.forEach { line ->
                            val match = codeSearchLineRegex.matchEntire(line)
                            if (match != null) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "${match.groupValues[1]}:${match.groupValues[2]}",
                                        style = TrefoilType.mono.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                        color = c.blue,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 180.dp),
                                    )
                                    Text(
                                        text = match.groupValues[3].trim(),
                                        style = TrefoilType.code.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                                        color = c.text,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            } else {
                                Text(line, style = TrefoilType.code.copy(fontSize = 11.5.sp), color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (lines.size > limit) {
                    ExpandLinesToggle(expanded = expanded, totalLines = lines.size, onToggle = { expanded = !expanded })
                }
            }
        } else {
            CollapsibleMonoBox(resultsText, maxCollapsedLines = if (watchMode) 6 else 12)
        }
    } else if (outputObj != null) {
        val fields = remember(outputObj) { jsonObjectToKvFields(outputObj) }
        if (fields.isNotEmpty()) KvFieldList(title = tr("Result", "结果"), fields = fields, onOpenUrl = onOpenUrl)
    }
}

@Composable
private fun GenericToolDetailSection(
    activity: ToolActivity,
    inputObj: JsonObject?,
    outputObj: JsonObject?,
    fallback: String?,
    copyText: String,
    copied: Boolean,
    onCopy: () -> Unit,
    onOpenUrl: (String) -> Unit,
    watchMode: Boolean,
) {
    val c = Tf.colors
    val inputFields = remember(inputObj) { inputObj?.let { jsonObjectToKvFields(it) }.orEmpty() }
    val outputFields = remember(outputObj) { outputObj?.let { jsonObjectToKvFields(it) }.orEmpty() }

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!activity.fileName.isNullOrBlank()) {
            Surface(shape = RoundedCornerShape(7.dp), color = c.s2, modifier = Modifier.weight(1f, fill = false)) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(TfIcons.File, null, Modifier.size(12.dp), tint = c.muted)
                    Text(
                        text = activity.fileName.orEmpty(),
                        style = TrefoilType.mono.copy(fontSize = 11.5.sp),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        CompactCopyButton(copyText.isNotBlank(), copied, onCopy)
    }

    if (inputFields.isNotEmpty()) {
        KvFieldList(
            title = if (outputFields.isNotEmpty() || !activity.output.isNullOrBlank()) tr("Input", "参数") else null,
            fields = inputFields,
            onOpenUrl = onOpenUrl,
        )
    } else if (inputObj == null && !activity.input.isNullOrBlank()) {
        CollapsibleMonoBox(activity.input.orEmpty(), maxCollapsedLines = if (watchMode) 6 else 10)
    }

    if (outputFields.isNotEmpty()) {
        KvFieldList(
            title = tr("Output", "输出"),
            fields = outputFields,
            onOpenUrl = onOpenUrl,
        )
    } else if (outputObj == null && !activity.output.isNullOrBlank()) {
        CollapsibleMonoBox(activity.output.orEmpty(), maxCollapsedLines = if (watchMode) 8 else 14)
    } else if (inputFields.isEmpty() && outputFields.isEmpty() && !fallback.isNullOrBlank()) {
        CollapsibleMonoBox(fallback, maxCollapsedLines = if (watchMode) 8 else 14)
    }
}

@Composable
private fun KvFieldList(
    title: String?,
    fields: List<ToolKvField>,
    onOpenUrl: (String) -> Unit,
) {
    val c = Tf.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = c.muted,
            )
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.s2).padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    fields.forEach { field ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = field.label,
                                style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                                color = c.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(min = 56.dp, max = 96.dp),
                            )
                            Text(
                                text = field.value,
                                style = if (field.isCode || field.isUrl) {
                                    TrefoilType.mono.copy(
                                        fontSize = 11.5.sp,
                                        textDecoration = if (field.isUrl) TextDecoration.Underline else TextDecoration.None,
                                    )
                                } else {
                                    TrefoilType.meta.copy(fontSize = 12.sp)
                                },
                                color = when {
                                    field.isError -> c.red
                                    field.isUrl -> c.blue
                                    else -> c.text
                                },
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .then(if (field.isUrl) Modifier.handPointer().clickable(role = Role.Button) { onOpenUrl(field.value) } else Modifier),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleMonoBox(
    text: String,
    maxCollapsedLines: Int = 14,
    containerColor: Color = Tf.colors.s2,
    padding: androidx.compose.ui.unit.Dp = 8.dp,
) {
    val c = Tf.colors
    val lines = remember(text) { text.lines() }
    var expanded by remember(text) { mutableStateOf(false) }
    val truncated = !expanded && lines.size > maxCollapsedLines
    val shownText = remember(text, expanded, maxCollapsedLines) {
        if (truncated) lines.take(maxCollapsedLines).joinToString("\n") else text
    }
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (containerColor != Color.Transparent) Modifier.clip(RoundedCornerShape(8.dp)).background(containerColor) else Modifier)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SelectionContainer {
            Box(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                Text(
                    text = shownText,
                    style = TrefoilType.code.copy(fontSize = 11.5.sp, lineHeight = 16.5.sp),
                    color = c.muted,
                )
            }
        }
        if (lines.size > maxCollapsedLines) {
            ExpandLinesToggle(expanded = expanded, totalLines = lines.size, onToggle = { expanded = !expanded })
        }
    }
}

@Composable
private fun ExpandLinesToggle(
    expanded: Boolean,
    totalLines: Int,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    Text(
        text = if (expanded) tr("Show less", "收起部分内容") else tr("Show all $totalLines lines", "展开全部 $totalLines 行"),
        style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
        color = c.accent,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .handPointer()
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(vertical = 2.dp),
    )
}
