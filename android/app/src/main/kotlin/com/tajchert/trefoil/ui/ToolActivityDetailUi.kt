package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.core.model.ToolActivity
import com.tajchert.trefoil.ui.adaptive.TfTooltip
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.platformScreenWidthDp
import com.tajchert.trefoil.ui.watch.LocalWatchConversationChrome
import com.tajchert.trefoil.ui.watch.LocalWatchEnv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

private val toolDetailJson = Json { ignoreUnknownKeys = true; isLenient = true }
private val prettyToolDetailJson = Json { prettyPrint = true; ignoreUnknownKeys = true; isLenient = true }
private const val TOOL_DETAIL_LOAD_TIMEOUT_MS = 12_000L
private const val ASYNC_DETAIL_PARSE_THRESHOLD = 4_000
private val camelCaseSplitRegex = Regex("([a-z0-9])([A-Z])")
private val imagePathExtRegex = Regex("""\.(png|jpe?g|webp|gif|bmp)$""", RegexOption.IGNORE_CASE)
private val codeSearchLineRegex = Regex("""^([^\s:][^:]{0,220}):(\d+)(?::\d+)?[:\s]+(.*)$""")

private data class ParsedSearchLine(
    val raw: String,
    val location: String?,
    val snippet: String?,
)

private fun parseCodeSearchLine(line: String): ParsedSearchLine {
    val match = codeSearchLineRegex.matchEntire(line)
    return if (match != null) {
        ParsedSearchLine(
            raw = line,
            location = "${match.groupValues[1]}:${match.groupValues[2]}",
            snippet = match.groupValues[3].trim(),
        )
    } else {
        ParsedSearchLine(raw = line, location = null, snippet = null)
    }
}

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

private fun extractDetailImages(
    activity: ToolActivity,
    outputObj: JsonObject?,
    excludeAlreadyShownImages: Boolean = true,
): List<RemoteFileReference> {
    val shownIdentities = if (excludeAlreadyShownImages) activity.images.mapTo(HashSet()) { it.identity } else emptySet()
    val shownPaths = if (excludeAlreadyShownImages) activity.images.mapNotNullTo(HashSet()) { it.path } else emptySet()
    val result = LinkedHashMap<String, RemoteFileReference>()
    if (!excludeAlreadyShownImages) {
        activity.images.forEach { ref -> result[ref.identity] = ref }
    }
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
                if (ref.identity in shownIdentities || rawPath in shownPaths) continue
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
        val el = prettyToolDetailJson.parseToJsonElement(trimmed)
        prettyToolDetailJson.encodeToString(JsonElement.serializer(), el)
    }.getOrDefault(raw)
}

@Composable
private fun rememberParsedJsonObject(raw: String?): JsonObject? {
    val isLarge = (raw?.length ?: 0) > ASYNC_DETAIL_PARSE_THRESHOLD
    val syncObj = remember(raw, isLarge) {
        if (isLarge) null else parseJsonObjectOrNull(raw)
    }
    if (!isLarge) return syncObj
    val asyncObj by produceState<JsonObject?>(initialValue = null, key1 = raw) {
        value = withContext(Dispatchers.Default) { parseJsonObjectOrNull(raw) }
    }
    return asyncObj
}

@Composable
private fun rememberPrettyPrintedJson(raw: String?, enabled: Boolean = true): String {
    if (raw.isNullOrEmpty()) return ""
    if (!enabled) return raw
    val isLarge = raw.length > ASYNC_DETAIL_PARSE_THRESHOLD
    val syncText = remember(raw, isLarge) {
        if (isLarge) raw else prettyPrintJsonIfPossible(raw)
    }
    if (!isLarge) return syncText
    val asyncText by produceState(initialValue = raw, key1 = raw) {
        value = withContext(Dispatchers.Default) { prettyPrintJsonIfPossible(raw) }
    }
    return asyncText
}

@Composable
internal fun ToolActivityDetailCard(
    activity: ToolActivity,
    live: Boolean = false,
    canLoadActivity: Boolean,
    onLoadActivity: (String) -> Unit,
    excludeAlreadyShownImages: Boolean = true,
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val watchMode = LocalWatchEnv.current.isWatchHardware || LocalWatchConversationChrome.current != null
    val ultraNarrow = watchMode || platformScreenWidthDp() < 220
    val activeThreadId = LocalActiveThreadId.current ?: activity.sourceThreadId

    val needsLoad = !activity.outputExpired && (activity.outputOmitted || activity.detailsOmitted || activity.detailTruncated)
    var autoLoadAttempted by remember(activity.id, needsLoad) { mutableStateOf(false) }
    var autoLoading by remember(activity.id) { mutableStateOf(false) }
    var loadAttemptToken by remember(activity.id) { mutableIntStateOf(0) }

    LaunchedEffect(activity.id, needsLoad, canLoadActivity) {
        if (!needsLoad) {
            autoLoading = false
        } else if (!canLoadActivity) {
            // Reconnecting resets the auto-load guard so omitted details retry once the link returns.
            autoLoading = false
            autoLoadAttempted = false
        } else if (!autoLoadAttempted) {
            autoLoadAttempted = true
            autoLoading = true
            loadAttemptToken += 1
            onLoadActivity(activity.id)
        }
    }

    LaunchedEffect(activity.id, autoLoading, loadAttemptToken, needsLoad) {
        if (autoLoading && needsLoad) {
            kotlinx.coroutines.delay(TOOL_DETAIL_LOAD_TIMEOUT_MS)
            autoLoading = false
        }
    }

    val manualReload: () -> Unit = {
        autoLoading = true
        loadAttemptToken += 1
        onLoadActivity(activity.id)
    }

    val liveCommandStreaming = activity.kind == "command_execution" &&
        live &&
        activity.isRunning &&
        activeThreadId != null &&
        LocalConversationExtras.current.observeCommandOutput != null

    val iconKind = remember(
        activity.kind,
        activity.title,
        activity.input,
        activity.images,
        activity.isWarningNotice,
    ) { workEntryIcon(activity) }
    val inputObj = rememberParsedJsonObject(activity.input)
    val outputObj = rememberParsedJsonObject(activity.output)
    val detailImages = remember(activity.images, activity.sourceThreadId, outputObj, excludeAlreadyShownImages) {
        extractDetailImages(activity, outputObj, excludeAlreadyShownImages)
    }
    val structured = remember(
        activity.input,
        activity.output,
        activity.diffStr,
        activity.oldStr,
        activity.newStr,
        activity.searchResults,
        activity.failure,
    ) {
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

    val inNestedBranch = LocalBranchDepth.current > 0
    if (activity.kind == "reasoning" || activity.kind == "proposed_plan") {
        val isReasoning = activity.kind == "reasoning"
        val reasoningColor = c.muted.copy(alpha = 0.78f)
        val reasoningStyle = TrefoilType.message.copy(
            fontSize = if (watchMode) 12.sp else 13.8.sp,
            lineHeight = if (watchMode) 17.sp else 21.sp,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(
                    start = when {
                        watchMode -> 6.dp
                        inNestedBranch -> 0.dp
                        else -> 24.dp
                    },
                    end = if (watchMode) 2.dp else 4.dp,
                    top = if (inNestedBranch) 2.dp else 4.dp,
                    bottom = if (inNestedBranch) 4.dp else 8.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (activity.reasoningText.isNotBlank()) {
                if (isReasoning) {
                    if (inNestedBranch && !watchMode) {
                        Box(Modifier.fillMaxWidth().testTag("reasoning-content")) {
                            MarkdownContent(
                                text = activity.reasoningText,
                                textColor = reasoningColor,
                                baseTextStyle = reasoningStyle,
                            )
                        }
                    } else {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .testTag("reasoning-content"),
                        ) {
                            Box(
                                Modifier
                                    .width(2.dp)
                                    .fillMaxHeight()
                                    .background(c.muted.copy(alpha = 0.28f), RoundedCornerShape(1.dp)),
                            )
                            Box(Modifier.weight(1f).padding(start = if (watchMode) 8.dp else 10.dp)) {
                                MarkdownContent(
                                    text = activity.reasoningText,
                                    textColor = reasoningColor,
                                    baseTextStyle = reasoningStyle,
                                )
                            }
                        }
                    }
                } else {
                    MarkdownContent(activity.reasoningText)
                }
            }
            activity.failure?.takeIf { it.isNotBlank() }?.let { err ->
                ToolFailureBanner(err)
            }
            if (needsLoad || activity.outputExpired) {
                ToolDetailLoadRow(
                    activity = activity,
                    autoLoading = autoLoading,
                    canLoadActivity = canLoadActivity,
                    onReload = manualReload,
                )
            }
        }
        return
    }

    val cardShape = RoundedCornerShape(12.dp)
    val startPad = when {
        watchMode -> 4.dp
        inNestedBranch -> 0.dp
        else -> 20.dp
    }
    val innerPadH = if (inNestedBranch) 0.dp else if (watchMode) 10.dp else 12.dp
    val innerPadV = if (inNestedBranch) 2.dp else if (watchMode) 8.dp else 10.dp
    val hasRawJson = inputObj != null || outputObj != null
    var showRawJson by remember(activity.id) { mutableStateOf(false) }

    val detailBody: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = innerPadH, vertical = innerPadV),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (liveCommandStreaming && activeThreadId != null) {
                CommandHeaderStrip(
                    activityId = activity.id,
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
                            ultraNarrow = ultraNarrow,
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
                            ultraNarrow = ultraNarrow,
                        )
                    }
                    iconKind == WorkIcon.Browser || iconKind == WorkIcon.Device -> {
                        BrowserOrDeviceDetailSection(
                            activity = activity,
                            iconKind = iconKind,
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
                            ultraNarrow = ultraNarrow,
                        )
                    }
                    iconKind == WorkIcon.CodeSearch || iconKind == WorkIcon.WebSearch -> {
                        SearchDetailSection(
                            activity = activity,
                            iconKind = iconKind,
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
                            ultraNarrow = ultraNarrow,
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
                            ultraNarrow = ultraNarrow,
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
                ToolFailureBanner(err)
            }

            if (needsLoad || activity.outputExpired) {
                ToolDetailLoadRow(
                    activity = activity,
                    autoLoading = autoLoading,
                    canLoadActivity = canLoadActivity,
                    onReload = manualReload,
                )
            }

            if (hasRawJson && !watchMode) {
                val animationsOff = rememberAnimationsOff()
                val rawChevronRotation = animateFloatAsState(
                    targetValue = if (showRawJson) 90f else 0f,
                    animationSpec = tween(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate),
                    label = "tool-raw-json-chevron",
                )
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
                        TfIcons.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp).graphicsLayer { rotationZ = rawChevronRotation.value },
                        tint = c.muted,
                    )
                    Text(
                        text = if (showRawJson) tr("Hide raw JSON", "收起原始 JSON") else tr("View raw JSON", "查看原始 JSON"),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                        color = c.muted,
                    )
                }
                AnimatedVisibility(
                    visible = showRawJson,
                    enter = if (animationsOff) EnterTransition.None else expandVertically(tween(200, easing = ComposerEmphasizedDecelerate)) + fadeIn(tween(150)),
                    exit = if (animationsOff) ExitTransition.None else shrinkVertically(tween(170, easing = ComposerEmphasizedAccelerate)) + fadeOut(tween(110)),
                ) {
                    val rawInputPretty = rememberPrettyPrintedJson(activity.input?.takeIf { it.isNotBlank() })
                    val rawOutputPretty = rememberPrettyPrintedJson(activity.output?.takeIf { it.isNotBlank() })
                    val rawCombined = remember(rawInputPretty, rawOutputPretty) {
                        listOf(rawInputPretty, rawOutputPretty).filter { it.isNotEmpty() }.joinToString("\n\n")
                    }
                    if (watchMode) {
                        CollapsibleMonoBox(
                            text = rawCombined,
                            stateKey = "${activity.id}:raw",
                            maxCollapsedLines = 16,
                            ultraNarrow = ultraNarrow,
                        )
                    } else {
                        NestedTreeBranch(
                            railX = 6.dp,
                            topPadding = 2.dp,
                            bottomPadding = 2.dp,
                            endOffsetFromBottom = 12.dp,
                            compact = true,
                        ) {
                            CollapsibleMonoBox(
                                text = rawCombined,
                                stateKey = "${activity.id}:raw",
                                maxCollapsedLines = 16,
                                ultraNarrow = ultraNarrow,
                            )
                        }
                    }
                }
            }
        }
    }

    if (inNestedBranch) {
        Box(Modifier.fillMaxWidth().padding(start = startPad, top = 2.dp, bottom = 4.dp)) {
            detailBody()
        }
    } else {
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
            detailBody()
        }
    }
}

@Composable
private fun ToolFailureBanner(error: String) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = c.red.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, c.red.copy(alpha = 0.30f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        SelectionContainer {
            Text(
                text = error,
                style = TrefoilType.meta.copy(fontSize = 12.sp),
                color = c.red,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
private fun ToolDetailLoadRow(
    activity: ToolActivity,
    autoLoading: Boolean,
    canLoadActivity: Boolean,
    onReload: () -> Unit,
) {
    val c = Tf.colors
    if (activity.outputExpired) {
        // A shortened body can outlive the full one, so say which of the two is gone.
        val shortened = !activity.output.isNullOrBlank() ||
            !activity.diffStr.isNullOrBlank() ||
            !activity.newStr.isNullOrBlank() ||
            !activity.searchResults.isNullOrBlank()
        Text(
            text = if (shortened) {
                tr("Full output is no longer available.", "完整输出已过期，无法再加载。")
            } else {
                tr("Output is no longer available.", "输出已过期，无法再加载。")
            },
            style = TrefoilType.meta.copy(fontSize = 12.sp),
            color = c.muted,
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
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
                    .clickable(role = Role.Button, onClick = onReload)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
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
    val animationsOff = rememberAnimationsOff()
    val label = if (copied) tr("Copied", "已复制") else tr("Copy details", "复制详情")
    val tint by animateColorAsState(
        targetValue = if (copied) c.green else c.muted,
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 160, easing = ComposerEmphasizedDecelerate),
        label = "tool-copy-tint",
    )
    TfTooltip(label) {
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(32.dp)
                .clip(RoundedCornerShape(6.dp))
                .handPointer()
                .clickable(role = Role.Button, onClick = onCopy),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = copied,
                transitionSpec = {
                    if (animationsOff) {
                        EnterTransition.None togetherWith ExitTransition.None using null
                    } else {
                        (fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)) +
                            scaleIn(tween(150, easing = ComposerEmphasizedDecelerate), initialScale = 0.72f)) togetherWith
                            (fadeOut(tween(100)) + scaleOut(tween(100), targetScale = 0.72f)) using null
                    }
                },
                label = "tool-copy-icon",
            ) { isCopied ->
                Icon(
                    imageVector = if (isCopied) TfIcons.Check else Icons.Default.ContentCopy,
                    contentDescription = label,
                    modifier = Modifier.size(14.dp),
                    tint = tint,
                )
            }
        }
    }
}

@Composable
private fun CommandHeaderStrip(
    activityId: String,
    command: String?,
    exitCode: Int?,
    running: Boolean,
    copyText: String,
    copied: Boolean,
    onCopy: () -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    var expanded by remember(activityId) { mutableStateOf(false) }
    var hasOverflow by remember(activityId, command) { mutableStateOf(false) }
    val chevronRotation = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate),
        label = "command-expand-chevron",
    )
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = c.s2,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            if (animationsOff) Modifier.fillMaxWidth()
            else Modifier.fillMaxWidth().animateContentSize(tween(180, easing = ComposerEmphasizedDecelerate)),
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
                        maxLines = if (expanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { result ->
                            if (!expanded) hasOverflow = result.hasVisualOverflow
                        },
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
            if (hasOverflow || expanded) {
                Row(
                    modifier = Modifier
                        .padding(start = 10.dp, end = 10.dp, bottom = 6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .handPointer()
                        .clickable(role = Role.Button) { expanded = !expanded }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (expanded) tr("Collapse command", "收起命令") else tr("Show full command", "展开完整命令"),
                        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        color = c.accent,
                    )
                    Icon(
                        imageVector = TfIcons.ChevronDown,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp).graphicsLayer { rotationZ = chevronRotation.value },
                        tint = c.accent,
                    )
                }
            }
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
    ultraNarrow: Boolean,
) {
    CommandHeaderStrip(
        activityId = activity.id,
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
        CollapsibleMonoBox(
            text = out,
            stateKey = "${activity.id}:cmd-out",
            maxCollapsedLines = if (watchMode) 8 else 14,
            ultraNarrow = ultraNarrow,
        )
    }
}

@Composable
private fun FileDiffDetailSection(
    activity: ToolActivity,
    copyText: String,
    copied: Boolean,
    onCopy: () -> Unit,
    watchMode: Boolean,
    ultraNarrow: Boolean,
) {
    val c = Tf.colors
    val stats = remember(activity) { fileChangeStats(activity) }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!activity.fileName.isNullOrBlank()) {
            Row(
                Modifier.weight(1f, fill = false).padding(vertical = 2.dp),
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
        } else {
            Spacer(Modifier.weight(1f))
        }
        stats?.let { (added, removed) ->
            RollingNumberText(value = added, style = TrefoilType.mono.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold), color = c.green, prefix = "+")
            RollingNumberText(value = removed, style = TrefoilType.mono.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold), color = c.red, prefix = "−")
        }
        CompactCopyButton(copyText.isNotBlank(), copied, onCopy)
    }

    val diffText = activity.diffStr?.takeIf { it.isNotBlank() }
    if (diffText != null) {
        ColoredDiffBox(
            diff = diffText,
            stateKey = "${activity.id}:diff",
            maxCollapsedLines = if (watchMode) 10 else 22,
            ultraNarrow = ultraNarrow,
        )
    } else {
        val oldText = activity.oldStr?.takeIf { it.isNotBlank() }
        val newText = activity.newStr?.takeIf { it.isNotBlank() }
        if (oldText != null) {
            LabeledDiffBlock(
                label = tr("Before", "修改前"),
                text = oldText,
                stateKey = "${activity.id}:before",
                tint = c.red,
                watchMode = watchMode,
                ultraNarrow = ultraNarrow,
            )
        }
        if (newText != null) {
            LabeledDiffBlock(
                label = tr("After", "修改后"),
                text = newText,
                stateKey = "${activity.id}:after",
                tint = c.green,
                watchMode = watchMode,
                ultraNarrow = ultraNarrow,
            )
        }
        if (oldText == null && newText == null) {
            val summaryText = activity.failure?.takeIf { it.isNotBlank() }
                ?: activity.output?.takeIf { it.isNotBlank() }
                ?: activity.detail.takeIf { it.isNotBlank() && it != activity.fileName }
            if (summaryText != null) {
                CollapsibleMonoBox(
                    text = summaryText,
                    stateKey = "${activity.id}:file-summary",
                    maxCollapsedLines = if (watchMode) 8 else 14,
                    ultraNarrow = ultraNarrow,
                )
            }
        }
    }
}

@Composable
private fun LabeledDiffBlock(
    label: String,
    text: String,
    stateKey: Any,
    tint: Color,
    watchMode: Boolean,
    ultraNarrow: Boolean,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.08f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = tint)
        CollapsibleMonoBox(
            text = text,
            stateKey = stateKey,
            maxCollapsedLines = if (watchMode) 6 else 10,
            containerColor = Color.Transparent,
            padding = 0.dp,
            ultraNarrow = ultraNarrow,
        )
    }
}

private data class PreparedColoredDiff(
    val totalLines: Int,
    val annotated: AnnotatedString,
)

private fun buildColoredDiffAnnotatedString(
    lines: List<String>,
    green: Color,
    red: Color,
    blue: Color,
    muted: Color,
): AnnotatedString = buildAnnotatedString {
    lines.forEachIndexed { index, line ->
        val (bg, fg) = when {
            line.startsWith("+") && !line.startsWith("+++") -> green.copy(alpha = 0.14f) to green
            line.startsWith("-") && !line.startsWith("---") -> red.copy(alpha = 0.14f) to red
            line.startsWith("@@") -> blue.copy(alpha = 0.12f) to blue
            else -> Color.Transparent to muted
        }
        withStyle(SpanStyle(color = fg, background = bg)) {
            append(line)
        }
        if (index < lines.lastIndex) append('\n')
    }
}

private fun prepareColoredDiff(
    diff: String,
    expanded: Boolean,
    maxCollapsedLines: Int,
    green: Color,
    red: Color,
    blue: Color,
    muted: Color,
): PreparedColoredDiff {
    val allLines = diff.lines()
    val shown = if (!expanded && allLines.size > maxCollapsedLines) allLines.take(maxCollapsedLines) else allLines
    return PreparedColoredDiff(
        totalLines = allLines.size,
        annotated = buildColoredDiffAnnotatedString(shown, green, red, blue, muted),
    )
}

@Composable
private fun ColoredDiffBox(
    diff: String,
    stateKey: Any,
    maxCollapsedLines: Int,
    ultraNarrow: Boolean,
) {
    val c = Tf.colors
    var expanded by remember(stateKey) { mutableStateOf(false) }
    val isLarge = diff.length > ASYNC_DETAIL_PARSE_THRESHOLD
    val prepared = if (!isLarge) {
        remember(diff, expanded, maxCollapsedLines, c.green, c.red, c.blue, c.muted) {
            prepareColoredDiff(diff, expanded, maxCollapsedLines, c.green, c.red, c.blue, c.muted)
        }
    } else {
        val initial = remember(diff, maxCollapsedLines) {
            val preview = diff.lineSequence().take(maxCollapsedLines).joinToString("\n")
            PreparedColoredDiff(
                totalLines = maxCollapsedLines + 1,
                annotated = AnnotatedString(preview),
            )
        }
        produceState(
            initialValue = initial,
            diff,
            expanded,
            maxCollapsedLines,
            c.green,
            c.red,
            c.blue,
            c.muted,
        ) {
            value = withContext(Dispatchers.Default) {
                prepareColoredDiff(diff, expanded, maxCollapsedLines, c.green, c.red, c.blue, c.muted)
            }
        }.value
    }
    val codeStyle = TrefoilType.code.copy(fontSize = 11.5.sp, lineHeight = 16.sp)
    val verticalConstraintModifier = if (!ultraNarrow) {
        val maxHeight = if (expanded) 520.dp else 260.dp
        Modifier.fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState())
    } else {
        Modifier.fillMaxWidth()
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(c.s2)
            .padding(vertical = 4.dp),
    ) {
        SelectionContainer {
            Box(verticalConstraintModifier) {
                Text(
                    text = prepared.annotated,
                    style = codeStyle,
                    softWrap = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        if (prepared.totalLines > maxCollapsedLines) {
            ExpandLinesToggle(
                expanded = expanded,
                totalLines = prepared.totalLines,
                onToggle = { expanded = !expanded },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun BrowserOrDeviceDetailSection(
    activity: ToolActivity,
    iconKind: WorkIcon,
    inputObj: JsonObject?,
    outputObj: JsonObject?,
    fallback: String?,
    copyText: String,
    copied: Boolean,
    onCopy: () -> Unit,
    onOpenUrl: (String) -> Unit,
    watchMode: Boolean,
    ultraNarrow: Boolean,
) {
    val c = Tf.colors
    val url = remember(inputObj, outputObj) {
        outputObj?.firstString("url", "pageUrl") ?: inputObj?.firstString("url", "pageUrl", "target")
    }
    val pageTitle = remember(outputObj, inputObj) {
        outputObj?.firstString("title", "pageTitle") ?: inputObj?.firstString("title")
    }
    val inputFields = remember(inputObj, url, pageTitle) {
        inputObj?.let {
            val skip = buildSet {
                if (url != null) { add("url"); add("pageUrl"); add("target") }
                if (pageTitle != null) { add("title"); add("pageTitle") }
            }
            jsonObjectToKvFields(it, skipKeys = skip)
        }.orEmpty()
    }
    val outputFields = remember(outputObj, url, pageTitle) {
        outputObj?.let {
            val skip = buildSet {
                if (url != null) { add("url"); add("pageUrl"); add("target") }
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
                    imageVector = if (iconKind == WorkIcon.Device) TfIcons.Smartphone else TfIcons.Browser,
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
    }

    val noHeaderAndNoFields = url == null && pageTitle == null && inputFields.isEmpty() && outputFields.isEmpty()
    val hasHeader = !url.isNullOrBlank() || !pageTitle.isNullOrBlank()
    val needsInlineCopy = !hasHeader && copyText.isNotBlank()
    val inlineCopyButton: (@Composable () -> Unit)? = if (needsInlineCopy) {
        { CompactCopyButton(true, copied, onCopy) }
    } else null
    val hasInputBlock = inputFields.isNotEmpty() || ((inputObj == null || noHeaderAndNoFields) && !activity.input.isNullOrBlank())
    val hasOutputBlock = outputFields.isNotEmpty() || ((outputObj == null || noHeaderAndNoFields) && !activity.output.isNullOrBlank())
    val hasFallbackBlock = !hasOutputBlock && noHeaderAndNoFields && activity.input.isNullOrBlank() && activity.output.isNullOrBlank() && !fallback.isNullOrBlank()

    if (inputFields.isNotEmpty()) {
        KvFieldList(
            title = if (outputFields.isNotEmpty()) tr("Parameters", "参数") else null,
            fields = inputFields,
            onOpenUrl = onOpenUrl,
            ultraNarrow = ultraNarrow,
            trailingAction = inlineCopyButton,
        )
    } else if ((inputObj == null || noHeaderAndNoFields) && !activity.input.isNullOrBlank()) {
        val formattedInput = rememberPrettyPrintedJson(activity.input, enabled = inputObj != null)
        CollapsibleMonoBox(
            text = formattedInput,
            stateKey = "${activity.id}:browser-in",
            maxCollapsedLines = if (watchMode) 6 else 10,
            ultraNarrow = ultraNarrow,
            trailingAction = inlineCopyButton,
        )
    }

    if (outputFields.isNotEmpty()) {
        KvFieldList(
            title = tr("Result", "结果"),
            fields = outputFields,
            onOpenUrl = onOpenUrl,
            ultraNarrow = ultraNarrow,
            trailingAction = if (!hasInputBlock) inlineCopyButton else null,
        )
    } else if ((outputObj == null || noHeaderAndNoFields) && !activity.output.isNullOrBlank()) {
        val formattedOutput = rememberPrettyPrintedJson(activity.output, enabled = outputObj != null)
        CollapsibleMonoBox(
            text = formattedOutput,
            stateKey = "${activity.id}:browser-out",
            maxCollapsedLines = if (watchMode) 6 else 12,
            ultraNarrow = ultraNarrow,
            trailingAction = if (!hasInputBlock) inlineCopyButton else null,
        )
    } else if (hasFallbackBlock) {
        CollapsibleMonoBox(
            text = fallback.orEmpty(),
            stateKey = "${activity.id}:browser-fallback",
            maxCollapsedLines = if (watchMode) 6 else 10,
            ultraNarrow = ultraNarrow,
            trailingAction = if (!hasInputBlock) inlineCopyButton else null,
        )
    } else if (needsInlineCopy && !hasInputBlock && !hasOutputBlock) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            CompactCopyButton(true, copied, onCopy)
        }
    }
}

@Composable
private fun SearchDetailSection(
    activity: ToolActivity,
    iconKind: WorkIcon,
    inputObj: JsonObject?,
    outputObj: JsonObject?,
    fallback: String?,
    copyText: String,
    copied: Boolean,
    onCopy: () -> Unit,
    onOpenUrl: (String) -> Unit,
    watchMode: Boolean,
    ultraNarrow: Boolean,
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
            Row(
                Modifier.weight(1f, fill = false).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    if (iconKind == WorkIcon.WebSearch) TfIcons.Globe else TfIcons.Search,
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
        val limit = if (watchMode) 6 else 12
        val headParsed = remember(lines, limit) {
            lines.take(limit).map(::parseCodeSearchLine)
        }
        val looksLikeCodeSearch = remember(headParsed) { headParsed.take(5).any { it.location != null } }
        if (looksLikeCodeSearch) {
            var visibleMatchLimit by remember(activity.id) { mutableIntStateOf(limit) }
            val shown = remember(lines, visibleMatchLimit) {
                lines.take(visibleMatchLimit).map(::parseCodeSearchLine)
            }
            val remainingMatches = (lines.size - visibleMatchLimit).coerceAtLeast(0)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.s2)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(if (ultraNarrow) 6.dp else 4.dp)) {
                        shown.forEach { parsed ->
                            if (parsed.location != null) {
                                if (ultraNarrow) {
                                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = parsed.location,
                                            style = TrefoilType.mono.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                            color = c.blue,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = parsed.snippet.orEmpty(),
                                            style = TrefoilType.code.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                                            color = c.text,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                } else {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = parsed.location,
                                            style = TrefoilType.mono.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                            color = c.blue,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 180.dp),
                                        )
                                        Text(
                                            text = parsed.snippet.orEmpty(),
                                            style = TrefoilType.code.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                                            color = c.text,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            } else {
                                Text(parsed.raw, style = TrefoilType.code.copy(fontSize = 11.5.sp), color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (lines.size > limit) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (remainingMatches > 0) {
                            val step = minOf(150, remainingMatches)
                            Text(
                                text = tr("Show $step more ($remainingMatches left)", "再显示 $step 条（剩余 $remainingMatches 条）"),
                                style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                                color = c.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .handPointer()
                                    .clickable(role = Role.Button) { visibleMatchLimit += 150 }
                                    .padding(vertical = 2.dp),
                            )
                        }
                        if (visibleMatchLimit > limit) {
                            Text(
                                text = tr("Show less", "收起部分内容"),
                                style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                                color = c.muted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .handPointer()
                                    .clickable(role = Role.Button) { visibleMatchLimit = limit }
                                    .padding(vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        } else {
            CollapsibleMonoBox(
                text = resultsText,
                stateKey = "${activity.id}:search-out",
                maxCollapsedLines = if (watchMode) 6 else 12,
                ultraNarrow = ultraNarrow,
            )
        }
    } else if (outputObj != null) {
        val fields = remember(outputObj) { jsonObjectToKvFields(outputObj) }
        if (fields.isNotEmpty()) {
            KvFieldList(
                title = tr("Result", "结果"),
                fields = fields,
                onOpenUrl = onOpenUrl,
                ultraNarrow = ultraNarrow,
            )
        } else if (!activity.output.isNullOrBlank()) {
            val formattedOut = rememberPrettyPrintedJson(activity.output)
            CollapsibleMonoBox(
                text = formattedOut,
                stateKey = "${activity.id}:search-out-raw",
                maxCollapsedLines = if (watchMode) 6 else 12,
                ultraNarrow = ultraNarrow,
            )
        }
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
    ultraNarrow: Boolean,
) {
    val c = Tf.colors
    val inputFields = remember(inputObj) { inputObj?.let { jsonObjectToKvFields(it) }.orEmpty() }
    val outputFields = remember(outputObj) { outputObj?.let { jsonObjectToKvFields(it) }.orEmpty() }
    val hasFileHeader = !activity.fileName.isNullOrBlank()

    if (hasFileHeader) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.weight(1f, fill = false).padding(vertical = 2.dp),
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
            CompactCopyButton(copyText.isNotBlank(), copied, onCopy)
        }
    }

    val needsInlineCopy = !hasFileHeader && copyText.isNotBlank()
    val inlineCopyButton: (@Composable () -> Unit)? = if (needsInlineCopy) {
        { CompactCopyButton(true, copied, onCopy) }
    } else null
    val hasInputBlock = inputFields.isNotEmpty() || !activity.input.isNullOrBlank()
    val hasOutputBlock = outputFields.isNotEmpty() || !activity.output.isNullOrBlank()
    val hasFallbackBlock = !hasInputBlock && !hasOutputBlock && !fallback.isNullOrBlank()

    if (inputFields.isNotEmpty()) {
        KvFieldList(
            title = if (outputFields.isNotEmpty() || !activity.output.isNullOrBlank()) tr("Input", "参数") else null,
            fields = inputFields,
            onOpenUrl = onOpenUrl,
            ultraNarrow = ultraNarrow,
            trailingAction = inlineCopyButton,
        )
    } else if (!activity.input.isNullOrBlank()) {
        val formattedInput = rememberPrettyPrintedJson(activity.input, enabled = inputObj != null)
        CollapsibleMonoBox(
            text = formattedInput,
            stateKey = "${activity.id}:generic-in",
            maxCollapsedLines = if (watchMode) 6 else 10,
            ultraNarrow = ultraNarrow,
            trailingAction = inlineCopyButton,
        )
    }

    if (outputFields.isNotEmpty()) {
        KvFieldList(
            title = tr("Output", "输出"),
            fields = outputFields,
            onOpenUrl = onOpenUrl,
            ultraNarrow = ultraNarrow,
            trailingAction = if (!hasInputBlock) inlineCopyButton else null,
        )
    } else if (!activity.output.isNullOrBlank()) {
        val formattedOutput = rememberPrettyPrintedJson(activity.output, enabled = outputObj != null)
        CollapsibleMonoBox(
            text = formattedOutput,
            stateKey = "${activity.id}:generic-out",
            maxCollapsedLines = if (watchMode) 8 else 14,
            ultraNarrow = ultraNarrow,
            trailingAction = if (!hasInputBlock) inlineCopyButton else null,
        )
    } else if (hasFallbackBlock) {
        val displayFallback = if (activity.kind == "run_interrupt_request" || activity.kind == "run_interrupt_result") {
            localizedInterruptReason(fallback.orEmpty())
        } else {
            fallback.orEmpty()
        }
        CollapsibleMonoBox(
            text = displayFallback,
            stateKey = "${activity.id}:generic-fallback",
            maxCollapsedLines = if (watchMode) 8 else 14,
            ultraNarrow = ultraNarrow,
            trailingAction = if (!hasInputBlock) inlineCopyButton else null,
        )
    } else if (needsInlineCopy && !hasInputBlock && !hasOutputBlock) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            CompactCopyButton(true, copied, onCopy)
        }
    }
}

@Composable
private fun KvFieldList(
    title: String?,
    fields: List<ToolKvField>,
    onOpenUrl: (String) -> Unit,
    ultraNarrow: Boolean = false,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    if (fields.isEmpty()) return
    val c = Tf.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!title.isNullOrBlank()) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = c.muted,
                    modifier = Modifier.weight(1f),
                )
                trailingAction?.invoke()
            }
        }
        val showOverlayAction = title.isNullOrBlank() && trailingAction != null
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(c.s2)
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            SelectionContainer {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(if (showOverlayAction) Modifier.padding(end = 28.dp) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(if (ultraNarrow) 7.dp else 5.dp),
                ) {
                    fields.forEach { field ->
                        val valueStyle = if (field.isCode || field.isUrl) {
                            TrefoilType.mono.copy(
                                fontSize = 11.5.sp,
                                textDecoration = if (field.isUrl) TextDecoration.Underline else TextDecoration.None,
                            )
                        } else {
                            TrefoilType.meta.copy(fontSize = 12.sp)
                        }
                        val valueColor = when {
                            field.isError -> c.red
                            field.isUrl -> c.blue
                            else -> c.text
                        }
                        val valueClickMod = if (field.isUrl) Modifier.handPointer().clickable(role = Role.Button) { onOpenUrl(field.value) } else Modifier
                        if (ultraNarrow) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = field.label,
                                    style = TrefoilType.meta.copy(fontSize = 11.sp),
                                    color = c.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = field.value,
                                    style = valueStyle,
                                    color = valueColor,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().then(valueClickMod),
                                )
                            }
                        } else {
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
                                    style = valueStyle,
                                    color = valueColor,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).then(valueClickMod),
                                )
                            }
                        }
                    }
                }
            }
            if (showOverlayAction) {
                Box(Modifier.align(Alignment.TopEnd)) {
                    trailingAction()
                }
            }
        }
    }
}

private const val MONO_BOX_MAX_EXPANDED_LINES = 500
private const val MONO_BOX_MAX_EXPANDED_BYTES = 48 * 1024
private const val MONO_BOX_MAX_LINE_CHARS = 4096

@Composable
private fun CollapsibleMonoBox(
    text: String,
    stateKey: Any = text,
    maxCollapsedLines: Int = 14,
    containerColor: Color = Tf.colors.s2,
    padding: androidx.compose.ui.unit.Dp = 8.dp,
    ultraNarrow: Boolean = false,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val lines = remember(text) { text.lines() }
    var visibleLines by remember(stateKey) { mutableIntStateOf(maxCollapsedLines) }
    var maxBytes by remember(stateKey) { mutableIntStateOf(MONO_BOX_MAX_EXPANDED_BYTES) }
    val expanded = visibleLines > maxCollapsedLines
    val lineLimited = remember(lines, visibleLines, maxBytes) {
        val sb = StringBuilder()
        var count = 0
        var truncatedLineCount = 0
        var byteHit = false
        val targetLines = minOf(lines.size, visibleLines)
        for (i in 0 until targetLines) {
            val rawLine = lines[i]
            val line = if (rawLine.length > MONO_BOX_MAX_LINE_CHARS) {
                truncatedLineCount++
                rawLine.take(MONO_BOX_MAX_LINE_CHARS) + "…"
            } else {
                rawLine
            }
            if (sb.isNotEmpty()) sb.append('\n')
            if (sb.length + line.length > maxBytes && count > 0) {
                byteHit = true
                break
            }
            sb.append(line)
            count++
        }
        Triple(sb.toString(), count < lines.size || byteHit, truncatedLineCount)
    }
    val shownText = lineLimited.first
    val hasMore = lineLimited.second
    val clippedLongLines = lineLimited.third
    val scrollBoxModifier = if (!ultraNarrow) {
        val maxHeight = if (expanded) 520.dp else 260.dp
        Modifier.fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState())
    } else {
        Modifier.fillMaxWidth()
    }
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (containerColor != Color.Transparent) Modifier.clip(RoundedCornerShape(8.dp)).background(containerColor) else Modifier)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.fillMaxWidth()) {
            SelectionContainer {
                Box(
                    scrollBoxModifier.then(
                        if (trailingAction != null) Modifier.padding(end = 36.dp) else Modifier,
                    ),
                ) {
                    Text(
                        text = shownText,
                        style = TrefoilType.code.copy(fontSize = 11.5.sp, lineHeight = 16.5.sp),
                        color = c.muted,
                    )
                }
            }
            if (trailingAction != null) {
                Box(
                    Modifier.align(if (lines.size <= 1) Alignment.CenterEnd else Alignment.TopEnd),
                ) {
                    trailingAction()
                }
            }
        }
        if (hasMore || expanded || clippedLongLines > 0) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasMore) {
                    val stepLines = minOf(MONO_BOX_MAX_EXPANDED_LINES, (lines.size - visibleLines).coerceAtLeast(MONO_BOX_MAX_EXPANDED_LINES))
                    Text(
                        text = if (!expanded) {
                            tr("Show more ($stepLines / ${lines.size} lines)", "展开更多（再显示 $stepLines 行，共 ${lines.size} 行）")
                        } else {
                            tr("Show more", "再展开更多")
                        },
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .handPointer()
                            .clickable(role = Role.Button) {
                                visibleLines += MONO_BOX_MAX_EXPANDED_LINES
                                maxBytes += MONO_BOX_MAX_EXPANDED_BYTES
                            }
                            .padding(vertical = 2.dp),
                    )
                }
                if (expanded) {
                    Text(
                        text = tr("Show less", "收起部分内容"),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                        color = c.muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .handPointer()
                            .clickable(role = Role.Button) {
                                visibleLines = maxCollapsedLines
                                maxBytes = MONO_BOX_MAX_EXPANDED_BYTES
                            }
                            .padding(vertical = 2.dp),
                    )
                }
                if (hasMore || clippedLongLines > 0) {
                    Text(
                        text = tr("Copy full", "复制完整内容"),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                        color = c.muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .handPointer()
                            .clickable(role = Role.Button) { clipboard.setText(AnnotatedString(text)) }
                            .padding(vertical = 2.dp),
                    )
                }
            }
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
    val animationsOff = rememberAnimationsOff()
    val chevronRotation = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate),
        label = "expand-lines-chevron",
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .handPointer()
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = if (expanded) tr("Show less", "收起部分内容") else tr("Show all $totalLines lines", "展开全部 $totalLines 行"),
            style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
            color = c.accent,
        )
        Icon(
            imageVector = TfIcons.ChevronDown,
            contentDescription = null,
            modifier = Modifier.size(12.dp).graphicsLayer { rotationZ = chevronRotation.value },
            tint = c.accent,
        )
    }
}
