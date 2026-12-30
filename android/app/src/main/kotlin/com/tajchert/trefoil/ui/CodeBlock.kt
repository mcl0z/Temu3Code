package com.tajchert.trefoil.ui

import androidx.compose.animation.Animatable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.platform.platformScreenWidthDp
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import com.tajchert.trefoil.ui.watch.LocalWatchConversationChrome
import com.tajchert.trefoil.ui.watch.LocalWatchEnv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal const val CODE_BLOCK_COLLAPSE_THRESHOLD = 18
internal const val CODE_HIGHLIGHT_ASYNC_THRESHOLD = 180
internal const val CODE_LINE_HIGHLIGHT_MAX_CHARS = 1_000
private const val CODE_HIGHLIGHT_CACHE_CAPACITY = 512
private const val CODE_STREAMING_FADE_MAX_CHARS = 420
private const val CODE_STREAMING_FADE_MAX_LINES = 16

private val FILE_NAME_TO_LANGUAGE = mapOf(
    "dockerfile" to "dockerfile",
    "containerfile" to "dockerfile",
    "makefile" to "makefile",
    "gnumakefile" to "makefile",
    "cmakelists.txt" to "cmake",
    "gemfile" to "ruby",
    "rakefile" to "ruby",
    "podfile" to "ruby",
    "vagrantfile" to "ruby",
    "jenkinsfile" to "groovy",
    "procfile" to "yaml",
    "justfile" to "makefile",
    "build.gradle" to "groovy",
    "settings.gradle" to "groovy",
    ".gitignore" to "sh",
    ".gitattributes" to "sh",
    ".editorconfig" to "ini",
    ".env" to "sh",
    ".env.example" to "sh",
    ".env.local" to "sh",
    ".bashrc" to "sh",
    ".zshrc" to "sh",
    ".profile" to "sh",
)

private val FILE_EXT_TO_LANGUAGE = mapOf(
    "kt" to "kotlin",
    "kts" to "kotlin",
    "java" to "java",
    "ts" to "typescript",
    "tsx" to "tsx",
    "mts" to "typescript",
    "cts" to "typescript",
    "js" to "javascript",
    "jsx" to "jsx",
    "mjs" to "javascript",
    "cjs" to "javascript",
    "py" to "python",
    "pyi" to "python",
    "rs" to "rust",
    "go" to "go",
    "c" to "c",
    "h" to "c",
    "cpp" to "cpp",
    "cc" to "cpp",
    "cxx" to "cpp",
    "hpp" to "cpp",
    "hh" to "cpp",
    "hxx" to "cpp",
    "swift" to "swift",
    "rb" to "ruby",
    "cs" to "csharp",
    "sh" to "sh",
    "zsh" to "zsh",
    "bash" to "bash",
    "fish" to "sh",
    "json" to "json",
    "jsonc" to "json",
    "yaml" to "yaml",
    "yml" to "yaml",
    "toml" to "toml",
    "xml" to "xml",
    "svg" to "xml",
    "html" to "html",
    "htm" to "html",
    "css" to "css",
    "scss" to "scss",
    "sass" to "scss",
    "less" to "less",
    "sql" to "sql",
    "md" to "markdown",
    "mdx" to "markdown",
    "markdown" to "markdown",
    "gradle" to "groovy",
    "groovy" to "groovy",
    "properties" to "ini",
    "ini" to "ini",
    "conf" to "ini",
    "cfg" to "ini",
    "proto" to "proto",
    "graphql" to "graphql",
    "gql" to "graphql",
    "lua" to "lua",
    "php" to "php",
    "scala" to "scala",
    "dart" to "dart",
    "ex" to "elixir",
    "exs" to "elixir",
    "zig" to "zig",
    "nix" to "nix",
    "vue" to "html",
    "svelte" to "html",
    "tf" to "hcl",
    "tfvars" to "hcl",
)

/** Infers a syntax-highlighter language identifier from a workspace file [path]; null for unknown/plain files. */
internal fun languageFromFilePath(path: String): String? {
    val fileName = path.trim().substringAfterLast('/').substringAfterLast('\\')
    if (fileName.isEmpty()) return null
    val lower = fileName.lowercase(java.util.Locale.ROOT)
    FILE_NAME_TO_LANGUAGE[lower]?.let { return it }
    if (lower.startsWith("dockerfile.") || lower.startsWith("containerfile.")) return "dockerfile"
    if (lower.startsWith(".env.")) return "sh"
    val dot = lower.lastIndexOf('.')
    if (dot <= 0 || dot == lower.lastIndex) return null
    return FILE_EXT_TO_LANGUAGE[lower.substring(dot + 1)]
}

/** Lightweight single-line syntax highlighter for virtualized code previews. */
internal fun highlightCodeLine(
    line: String,
    language: String?,
    colors: TrefoilColors,
): AnnotatedString {
    if (line.isEmpty() || language.isNullOrBlank() || line.length > CODE_LINE_HIGHLIGHT_MAX_CHARS) {
        return AnnotatedString(line)
    }
    return highlightCodeBlock(line, language, colors)
}

private val CodeBlockFadeWidth = 24.dp

/** Code-block-only vector icons (24dp, 1.8 stroke), kept out of DesignSystem.kt. */
internal object CodeBlockIcons {
    private fun stroke(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { d ->
                addPath(
                    pathData = PathParser().parsePathString(d).toNodes(),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                    fill = null,
                )
            }
        }.build()

    val WrapText by lazy { stroke("codeWrap", "M3 6h18M3 12h15a3 3 0 0 1 0 6h-4", "M16 16l-2 2 2 2M3 18h7") }
    val ChevronUp by lazy { stroke("codeChevronUp", "M18 15l-6-6-6 6") }
    val FullScreen by lazy { stroke("codeFullScreen", "M15 3h6v6M9 21H3v-6M21 3l-7 7M3 21l7-7") }
}

@Immutable
internal data class CodeFenceMeta(
    val language: String,
    val fileName: String?,
)

private val keyValueFileRegex = Regex("""(?i)(?:title|file|path|filename)\s*=\s*["']?([^\s"']+)["']?""")
private val fileNameLikeRegex = Regex("""^[A-Za-z0-9_.\-@/]+(?:/[A-Za-z0-9_.\-@]+)*\.[A-Za-z0-9]{1,10}$""")
private val firstLineCommentFileRegex = Regex("""^\s*(?://|#|/\*|--)\s*([A-Za-z0-9_.\-@/]+\.[A-Za-z0-9]{1,10})\s*(?:\*/)?\s*$""")
private val fenceWhitespaceSplitRegex = Regex("\\s+")

/** Extracts language badge and optional inferred filename from a fence info string or first-line comment. */
internal fun parseCodeFenceMeta(rawInfo: String, code: String): CodeFenceMeta {
    val trimmed = rawInfo.trim()
    if (trimmed.isEmpty()) {
        return CodeFenceMeta(language = "", fileName = inferFileNameFromFirstLine(code))
    }
    var language = ""
    var fileName: String? = null
    val tokens = trimmed.split(fenceWhitespaceSplitRegex).filter { it.isNotEmpty() }
    val first = tokens.first()
    val colonIndex = first.indexOf(':')
    if (colonIndex > 0 && colonIndex < first.lastIndex) {
        language = first.substring(0, colonIndex)
        val candidate = first.substring(colonIndex + 1).trim('"', '\'')
        if (fileNameLikeRegex.matches(candidate)) fileName = candidate
    } else {
        language = first
    }
    if (fileName == null) {
        for (i in 1 until tokens.size) {
            val token = tokens[i]
            val kv = keyValueFileRegex.matchEntire(token)
            if (kv != null) {
                val candidate = kv.groupValues[1]
                if (fileNameLikeRegex.matches(candidate)) {
                    fileName = candidate
                    break
                }
            }
            val cleaned = token.trim('"', '\'')
            if (fileNameLikeRegex.matches(cleaned)) {
                fileName = cleaned
                break
            }
        }
    }
    if (fileName == null) {
        fileName = inferFileNameFromFirstLine(code)
    }
    return CodeFenceMeta(language = language, fileName = fileName)
}

private fun inferFileNameFromFirstLine(code: String): String? {
    if (code.isEmpty()) return null
    val nl = code.indexOf('\n')
    val firstLine = if (nl >= 0) code.substring(0, nl) else code
    val match = firstLineCommentFileRegex.matchEntire(firstLine) ?: return null
    val candidate = match.groupValues[1]
    return candidate.takeIf { fileNameLikeRegex.matches(it) }
}

private const val MAX_CODE_LINE_DISPLAY_CHARS = 4_096

/**
 * Truncates individual lines longer than [maxLineLength] for display so huge minified lines
 * cannot freeze text layout while keeping the original `code` intact for copying.
 */
internal fun truncateLongCodeLines(
    code: String,
    isChinese: Boolean = false,
    maxLineLength: Int = MAX_CODE_LINE_DISPLAY_CHARS,
): String {
    if (code.length <= maxLineLength) return code
    var hasOverlong = false
    var pos = 0
    while (pos <= code.length) {
        val nl = code.indexOf('\n', pos)
        val end = if (nl < 0) code.length else nl
        if (end - pos > maxLineLength) {
            hasOverlong = true
            break
        }
        if (nl < 0) break
        pos = nl + 1
    }
    if (!hasOverlong) return code
    val out = StringBuilder(minOf(code.length, maxLineLength * 2))
    pos = 0
    while (pos <= code.length) {
        val nl = code.indexOf('\n', pos)
        val end = if (nl < 0) code.length else nl
        val lineLen = end - pos
        if (lineLen > maxLineLength) {
            var cut = pos + maxLineLength
            if (cut > pos && cut < end && code[cut - 1].isHighSurrogate() && code[cut].isLowSurrogate()) {
                cut--
            }
            out.append(code, pos, cut)
            val omitted = end - cut
            if (isChinese) {
                out.append("… [已省略 ").append(omitted).append(" 字符]")
            } else {
                out.append("… [truncated ").append(omitted).append(" chars]")
            }
        } else {
            out.append(code, pos, end)
        }
        if (nl < 0) break
        out.append('\n')
        pos = nl + 1
    }
    return out.toString()
}

/** Counts logical lines in a code block (`""` -> 0, `"a"` -> 1, `"a\nb"` -> 2). */
internal fun countCodeLines(code: String): Int {
    if (code.isEmpty()) return 0
    var lines = 1
    var pos = 0
    while (true) {
        val nl = code.indexOf('\n', pos)
        if (nl < 0) return lines
        lines++
        pos = nl + 1
    }
}

@Immutable
internal data class CodeCollapsePlan(
    val totalLines: Int,
    val collapsible: Boolean,
    val visibleLines: Int,
    val hiddenLines: Int,
    val previewText: String,
)

/**
 * Computes whether a code block should collapse by default (> [maxLines] lines) and slices out
 * only the first [maxLines] lines as [CodeCollapsePlan.previewText] so collapsed rendering never
 * highlights hidden lines.
 */
internal fun computeCodeCollapsePlan(
    code: String,
    maxLines: Int = CODE_BLOCK_COLLAPSE_THRESHOLD,
): CodeCollapsePlan = computeCodeCollapsePlanInternal(code, maxLines, reusePreviewText = null)

private fun computeCodeCollapsePlanInternal(
    code: String,
    maxLines: Int,
    reusePreviewText: String?,
): CodeCollapsePlan {
    val safeMax = maxLines.coerceAtLeast(1)
    if (code.isEmpty()) {
        return CodeCollapsePlan(
            totalLines = 0,
            collapsible = false,
            visibleLines = 0,
            hiddenLines = 0,
            previewText = "",
        )
    }
    var total = 1
    var cutIndex = -1
    var pos = 0
    while (true) {
        val nl = code.indexOf('\n', pos)
        if (nl < 0) break
        if (total == safeMax) {
            cutIndex = nl
        }
        total++
        pos = nl + 1
    }
    if (total <= safeMax) {
        return CodeCollapsePlan(
            totalLines = total,
            collapsible = false,
            visibleLines = total,
            hiddenLines = 0,
            previewText = code,
        )
    }
    val safeCut = if (cutIndex >= 0) cutIndex else code.length
    val previewText = if (
        reusePreviewText != null &&
        reusePreviewText.length == safeCut &&
        code.regionMatches(0, reusePreviewText, 0, safeCut)
    ) {
        reusePreviewText
    } else {
        code.substring(0, safeCut)
    }
    return CodeCollapsePlan(
        totalLines = total,
        collapsible = true,
        visibleLines = safeMax,
        hiddenLines = total - safeMax,
        previewText = previewText,
    )
}

private class StreamingCollapsePlanHolder {
    var lastCode: String = ""
    var lastLength: Int = 0
    var lastTotalLines: Int = 0
    var lastCutIndex: Int = -1
    var lastPlan: CodeCollapsePlan? = null
}

private fun computeCodeCollapsePlanWithHolder(
    code: String,
    maxLines: Int,
    holder: StreamingCollapsePlanHolder,
    streaming: Boolean,
): CodeCollapsePlan {
    val safeMax = maxLines.coerceAtLeast(1)
    if (code.isEmpty()) {
        val empty = CodeCollapsePlan(
            totalLines = 0,
            collapsible = false,
            visibleLines = 0,
            hiddenLines = 0,
            previewText = "",
        )
        holder.lastCode = ""
        holder.lastLength = 0
        holder.lastTotalLines = 0
        holder.lastCutIndex = -1
        holder.lastPlan = empty
        return empty
    }
    val prevPlan = holder.lastPlan
    val canIncremental = streaming &&
        prevPlan != null &&
        holder.lastCode.isNotEmpty() &&
        code.length >= holder.lastLength &&
        fastStartsWithPrefix(code, holder.lastCode)

    if (canIncremental && code.length == holder.lastLength) {
        return prevPlan!!
    }

    var total: Int
    var cutIndex: Int
    var pos: Int
    if (canIncremental) {
        total = holder.lastTotalLines
        cutIndex = holder.lastCutIndex
        pos = holder.lastLength
    } else {
        total = 1
        cutIndex = -1
        pos = 0
    }
    while (true) {
        val nl = code.indexOf('\n', pos)
        if (nl < 0) break
        if (total == safeMax) {
            cutIndex = nl
        }
        total++
        pos = nl + 1
    }
    val plan = if (total <= safeMax) {
        CodeCollapsePlan(
            totalLines = total,
            collapsible = false,
            visibleLines = total,
            hiddenLines = 0,
            previewText = code,
        )
    } else {
        val safeCut = if (cutIndex >= 0) cutIndex else code.length
        val previewText = if (
            canIncremental &&
            prevPlan != null &&
            prevPlan.collapsible &&
            prevPlan.previewText.length == safeCut
        ) {
            prevPlan.previewText
        } else if (
            streaming &&
            prevPlan != null &&
            prevPlan.collapsible &&
            prevPlan.previewText.length == safeCut &&
            code.regionMatches(0, prevPlan.previewText, 0, safeCut)
        ) {
            prevPlan.previewText
        } else {
            code.substring(0, safeCut)
        }
        CodeCollapsePlan(
            totalLines = total,
            collapsible = true,
            visibleLines = safeMax,
            hiddenLines = total - safeMax,
            previewText = previewText,
        )
    }
    holder.lastCode = code
    holder.lastLength = code.length
    holder.lastTotalLines = total
    holder.lastCutIndex = cutIndex
    holder.lastPlan = plan
    return plan
}

/**
 * Streaming-aware helper that incrementally counts appended newlines and reuses the already sliced
 * [CodeCollapsePlan.previewText] once a streaming code block exceeds [maxLines], turning line
 * counting from O(N^2) into O(N) while keeping total/hidden line counts exact.
 */
@Composable
internal fun rememberCodeCollapsePlan(
    code: String,
    streaming: Boolean,
    maxLines: Int = CODE_BLOCK_COLLAPSE_THRESHOLD,
): CodeCollapsePlan {
    val holder = remember(maxLines) { StreamingCollapsePlanHolder() }
    return remember(code, maxLines) {
        computeCodeCollapsePlanWithHolder(code, maxLines, holder, streaming)
    }
}

/** Streaming unclosed fences stay plain monospace text until the fence closes or streaming stops. */
internal fun shouldHighlightCodeBlock(streaming: Boolean, closed: Boolean): Boolean = !streaming || closed

/** Bounded thread-safe LRU cache keyed by `(code, normalizedLanguage, paletteKey)`. */
internal object CodeHighlightCache {
    internal data class Key(val code: String, val language: String, val paletteKey: Int)

    private val lock = Any()
    private val map = object : LinkedHashMap<Key, AnnotatedString>(CODE_HIGHLIGHT_CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, AnnotatedString>?): Boolean =
            size > CODE_HIGHLIGHT_CACHE_CAPACITY
    }

    fun get(code: String, language: String, paletteKey: Int): AnnotatedString? =
        synchronized(lock) { map[Key(code, language.lowercase(java.util.Locale.ROOT), paletteKey)] }

    fun get(code: String, language: String, colors: TrefoilColors): AnnotatedString? =
        get(code, language, colors.hashCode())

    /** Compatibility overload for callers querying the default light/dark palettes. */
    fun get(code: String, language: String, isDark: Boolean): AnnotatedString? =
        get(code, language, if (isDark) TrefoilDark.hashCode() else TrefoilLight.hashCode())

    fun put(code: String, language: String, paletteKey: Int, value: AnnotatedString) {
        synchronized(lock) { map[Key(code, language.lowercase(java.util.Locale.ROOT), paletteKey)] = value }
    }

    fun put(code: String, language: String, colors: TrefoilColors, value: AnnotatedString) {
        put(code, language, colors.hashCode(), value)
    }

    fun put(code: String, language: String, isDark: Boolean, value: AnnotatedString) {
        put(code, language, if (isDark) TrefoilDark.hashCode() else TrefoilLight.hashCode(), value)
    }

    fun getOrCompute(code: String, language: String, colors: TrefoilColors): AnnotatedString {
        val paletteKey = colors.hashCode()
        get(code, language, paletteKey)?.let { return it }
        val computed = highlightCodeBlock(code, language, colors)
        put(code, language, paletteKey, computed)
        return computed
    }

    fun clearForTest() {
        synchronized(lock) { map.clear() }
    }
}

/**
 * Highlights [code] following the performance budget:
 * - Unclosed streaming fence -> plain [AnnotatedString] immediately.
 * - Cached `(code, language, paletteKey)` -> immediate hit.
 * - `<= 180` chars -> synchronous highlight + cache.
 * - `> 180` chars -> immediate plain monospace text, then highlighted on [Dispatchers.Default] + cached.
 */
@Composable
internal fun rememberHighlightedCode(
    code: String,
    language: String,
    colors: TrefoilColors,
    highlightEnabled: Boolean,
): AnnotatedString {
    if (!highlightEnabled) {
        return remember(code) { AnnotatedString(code) }
    }
    val paletteKey = colors.hashCode()
    val cached = remember(code, language, paletteKey) {
        CodeHighlightCache.get(code, language, paletteKey)
    }
    if (cached != null) return cached

    if (code.length <= CODE_HIGHLIGHT_ASYNC_THRESHOLD) {
        return remember(code, language, paletteKey) {
            CodeHighlightCache.getOrCompute(code, language, colors)
        }
    }

    var highlighted by remember(code, language, paletteKey) {
        mutableStateOf(AnnotatedString(code))
    }
    LaunchedEffect(code, language, paletteKey) {
        val result = withContext(Dispatchers.Default) {
            CodeHighlightCache.getOrCompute(code, language, colors)
        }
        highlighted = result
    }
    return highlighted
}

private class LockedFirstLineMetaHolder {
    var rawLanguage: String = ""
    var lockedFirstLine: String? = null
    var lockedMeta: CodeFenceMeta? = null
}

@Composable
internal fun CodeBlockCard(
    code: String,
    rawLanguage: String,
    closed: Boolean,
    streaming: Boolean,
    trackTail: Boolean,
    tailFadeActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val metaHolder = remember { LockedFirstLineMetaHolder() }
    val meta = remember(rawLanguage, code) {
        val lockedLine = metaHolder.lockedFirstLine
        val lockedMeta = metaHolder.lockedMeta
        if (
            lockedLine != null &&
            lockedMeta != null &&
            metaHolder.rawLanguage == rawLanguage &&
            code.length > lockedLine.length &&
            code[lockedLine.length] == '\n' &&
            code.regionMatches(0, lockedLine, 0, lockedLine.length)
        ) {
            lockedMeta
        } else {
            val firstLineEnd = code.indexOf('\n')
            val firstLine = if (firstLineEnd >= 0) code.substring(0, firstLineEnd) else code
            val parsed = parseCodeFenceMeta(rawLanguage, firstLine)
            metaHolder.rawLanguage = rawLanguage
            if (firstLineEnd >= 0) {
                metaHolder.lockedFirstLine = firstLine
                metaHolder.lockedMeta = parsed
            } else {
                metaHolder.lockedFirstLine = null
                metaHolder.lockedMeta = null
            }
            parsed
        }
    }
    val plan = rememberCodeCollapsePlan(code, streaming = streaming)
    val isDesktop = LocalDesktopWindowChrome.current != null
    var expanded by if (isDesktop) remember { mutableStateOf(false) } else rememberSaveable { mutableStateOf(false) }
    var wrapLines by if (isDesktop) remember { mutableStateOf(false) } else rememberSaveable { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    if (copied) {
        LaunchedEffect(Unit) {
            delay(1_800L)
            copied = false
        }
    }

    val compactHeader = LocalWatchEnv.current.isWatchHardware ||
        LocalWatchConversationChrome.current != null ||
        platformScreenWidthDp() < 220

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column(Modifier.fillMaxWidth()) {
            // Header bar: language badge + inferred filename + line count | Copy + Wrap buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.s2.copy(alpha = 0.55f))
                    .padding(horizontal = if (compactHeader) 8.dp else 12.dp, vertical = if (compactHeader) 6.dp else 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compactHeader) 5.dp else 8.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compactHeader) 5.dp else 8.dp),
                ) {
                    val langLabel = meta.language.ifBlank { tr("Code", "代码") }
                    Text(
                        text = langLabel,
                        style = TrefoilType.mono.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        color = c.blue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .background(c.s2, RoundedCornerShape(6.dp))
                            .border(1.dp, c.line, RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                    val metaSuffix = buildString {
                        if (!meta.fileName.isNullOrBlank()) {
                            append(meta.fileName)
                            append(" · ")
                        }
                        append(
                            if (plan.totalLines == 1) tr("1 line", "1 行")
                            else tr("${plan.totalLines} lines", "${plan.totalLines} 行"),
                        )
                    }
                    Text(
                        text = metaSuffix,
                        style = TrefoilType.mono.copy(fontSize = 11.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                CodeHeaderActionButton(
                    icon = if (copied) TfIcons.Check else Icons.Default.ContentCopy,
                    label = if (copied) tr("Copied", "已复制") else tr("Copy", "复制"),
                    selected = copied,
                    compact = compactHeader,
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    },
                )
                CodeHeaderActionButton(
                    icon = CodeBlockIcons.WrapText,
                    label = tr("Wrap", "换行"),
                    selected = wrapLines,
                    compact = compactHeader,
                    onClick = { wrapLines = !wrapLines },
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            CodeBlockBody(
                code = code,
                language = meta.language,
                plan = plan,
                expanded = expanded,
                onToggleExpanded = { expanded = !expanded },
                wrapLines = wrapLines,
                highlightEnabled = shouldHighlightCodeBlock(streaming = streaming, closed = closed),
                trackTail = trackTail,
                tailFadeActive = tailFadeActive,
                animateExpand = !streaming,
            )
        }
    }
}

private class CodeActionAnimationLatch(
    val initialSelected: Boolean,
    val initialIcon: ImageVector,
) {
    var colorAnimated: Boolean = false
    var iconAnimated: Boolean = false
}

@Composable
private fun rememberLazyAnimatedActionColor(
    target: Color,
    initial: Color,
    animate: Boolean,
): Color {
    if (!animate) return target
    val anim = remember { Animatable(initial) }
    LaunchedEffect(target) {
        anim.animateTo(target, tween(durationMillis = 160, easing = ComposerEmphasizedDecelerate))
    }
    return anim.value
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun CodeHeaderActionButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val c = Tf.colors
    val isDesktop = LocalDesktopWindowChrome.current != null
    val animationsOff = rememberAnimationsOff()
    val shape = RoundedCornerShape(7.dp)
    val latch = remember { CodeActionAnimationLatch(selected, icon) }
    val animateColors = !animationsOff && (latch.colorAnimated || selected != latch.initialSelected)
    val animateIcon = !animationsOff && (latch.iconAnimated || icon != latch.initialIcon)
    SideEffect {
        if (selected != latch.initialSelected) latch.colorAnimated = true
        if (icon != latch.initialIcon) latch.iconAnimated = true
    }

    val initialBg = if (latch.initialSelected) c.accentSoft else c.s2
    val initialBorder = if (latch.initialSelected) c.accent.copy(alpha = 0.55f) else c.line
    val initialFg = if (latch.initialSelected) c.accent else c.muted

    val bg = rememberLazyAnimatedActionColor(
        target = if (selected) c.accentSoft else c.s2,
        initial = initialBg,
        animate = animateColors,
    )
    val borderColor = rememberLazyAnimatedActionColor(
        target = if (selected) c.accent.copy(alpha = 0.55f) else c.line,
        initial = initialBorder,
        animate = animateColors,
    )
    val fg = rememberLazyAnimatedActionColor(
        target = if (selected) c.accent else c.muted,
        initial = initialFg,
        animate = animateColors,
    )
    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .handPointer()
            .then(
                if (isDesktop) {
                    Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
                } else {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                },
            )
            .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!animateIcon) {
            Icon(icon, contentDescription = if (compact) label else null, modifier = Modifier.size(13.dp), tint = fg)
        } else {
            val iconTransitionState = remember { MutableTransitionState(latch.initialIcon) }
            iconTransitionState.targetState = icon
            val transition = rememberTransition(iconTransitionState, label = "code-action-icon")
            transition.AnimatedContent(
                transitionSpec = {
                    (fadeIn(tween(150, easing = ComposerEmphasizedDecelerate)) +
                        scaleIn(tween(150, easing = ComposerEmphasizedDecelerate), initialScale = 0.72f)) togetherWith
                        (fadeOut(tween(100)) + scaleOut(tween(100), targetScale = 0.72f)) using null
                },
            ) { targetIcon ->
                Icon(targetIcon, contentDescription = if (compact) label else null, modifier = Modifier.size(13.dp), tint = fg)
            }
        }
        if (!compact) {
            Text(label, style = TrefoilType.meta.copy(fontSize = 11.sp), color = fg, maxLines = 1)
        }
    }
}

private class CodeExpandToggleLatch(val initialExpanded: Boolean) {
    var toggled: Boolean = false
}

@Composable
internal fun CodeBlockBody(
    code: String,
    language: String,
    plan: CodeCollapsePlan,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    wrapLines: Boolean,
    highlightEnabled: Boolean,
    trackTail: Boolean = false,
    tailFadeActive: Boolean = false,
    animateExpand: Boolean = highlightEnabled,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val layout = LocalConversationLayout.current
    val codeScroll = if (wrapLines) null else rememberScrollState()
    val isChinese = isChineseLocale()
    val showCollapsed = plan.collapsible && !expanded
    // Performance budget: in collapsed state only build AnnotatedString for the first 18 lines,
    // and cap individual rendered lines to keep StaticLayout responsive (copy still uses raw code).
    val rawVisibleText = if (showCollapsed) plan.previewText else code
    val visibleText = remember(rawVisibleText, isChinese) {
        truncateLongCodeLines(rawVisibleText, isChinese = isChinese)
    }
    val highlighted = rememberHighlightedCode(
        code = visibleText,
        language = language,
        colors = c,
        highlightEnabled = highlightEnabled,
    )
    val streamFadeEligible = trackTail &&
        !showCollapsed &&
        !highlightEnabled &&
        visibleText.length <= CODE_STREAMING_FADE_MAX_CHARS &&
        plan.totalLines <= CODE_STREAMING_FADE_MAX_LINES
    val expandLatch = remember { CodeExpandToggleLatch(expanded) }
    val userToggledExpand = expandLatch.toggled || expanded != expandLatch.initialExpanded
    SideEffect {
        if (expanded != expandLatch.initialExpanded) expandLatch.toggled = true
    }
    // Only animate container size on explicit user expand/collapse of collapsible blocks so async
    // syntax-highlight font-weight shifts at stream end never cause a 1-2px spring jiggle.
    val bodyContainerModifier = if (!animationsOff && animateExpand && plan.collapsible && userToggledExpand && plan.totalLines <= 60) {
        Modifier.fillMaxWidth().animateContentSize(TfMotion.ComposerStageSizeSpring)
    } else {
        Modifier.fillMaxWidth()
    }
    Box(bodyContainerModifier) {
        val horizontal = if (codeScroll == null) Modifier else Modifier
            .then(if (layout.wide) Modifier.scrollEdgeFades(codeScroll, c.s1, CodeBlockFadeWidth) else Modifier)
            .horizontalScroll(codeScroll)
        // Animate the mask over the laid-out text. Updating spans on every animation
        // frame would rebuild the whole paragraph, including lines that did not change.
        InlineMarkdownText(
            text = highlighted,
            modifier = Modifier.fillMaxWidth().then(horizontal).padding(horizontal = 14.dp, vertical = 12.dp),
            style = TrefoilType.code,
            color = c.text,
            softWrap = wrapLines,
            trackTail = streamFadeEligible,
            tailFadeActive = streamFadeEligible && tailFadeActive,
            reducedMotion = animationsOff || !streamFadeEligible,
        )
    }

    if (plan.collapsible) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        val targetChevronRotation = if (expanded) 180f else 0f
        val chevronRotation = if (!animationsOff && userToggledExpand) {
            animateFloatAsState(
                targetValue = targetChevronRotation,
                animationSpec = tween(durationMillis = 180, easing = ComposerEmphasizedDecelerate),
                label = "code-collapse-chevron",
            ).value
        } else {
            targetChevronRotation
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .background(c.s2.copy(alpha = 0.4f))
                .handPointer()
                .clickable(role = Role.Button, onClick = onToggleExpanded)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val toggleText = if (expanded) {
                tr("Collapse code", "收起代码")
            } else {
                tr("Expand remaining ${plan.hiddenLines} lines", "展开剩余 ${plan.hiddenLines} 行")
            }
            Text(toggleText, style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.accent)
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = TfIcons.ChevronDown,
                contentDescription = null,
                modifier = Modifier.size(14.dp).graphicsLayer { rotationZ = chevronRotation },
                tint = c.accent,
            )
        }
    }
}
