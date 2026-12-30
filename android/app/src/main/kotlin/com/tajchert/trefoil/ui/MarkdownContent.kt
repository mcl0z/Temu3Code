package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.unwrapLinkDestination
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import com.tajchert.trefoil.ui.platform.platformScreenWidthDp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.MARKDOWN_IMAGE
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.core.model.markdownDestination
import com.tajchert.trefoil.core.model.markdownImageHostPath
import com.tajchert.trefoil.downloads.isInlineImage
import com.tajchert.trefoil.ui.adaptive.LazySelectionContainer
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val fenceRegex = Regex("^(`{3,}|~{3,})(.*)$")

/** CommonMark fenced code block marker: only 0..3 leading spaces allowed (tabs / 4+ spaces are indented code). */
private fun matchCodeFence(line: String): MatchResult? {
    var spaces = 0
    while (spaces < line.length && line[spaces] == ' ') {
        spaces++
        if (spaces > 3) return null
    }
    if (spaces >= line.length) return null
    val first = line[spaces]
    if (first != '`' && first != '~') return null
    val rest = line.substring(spaces)
    return if (rest.startsWith("```") || rest.startsWith("~~~")) fenceRegex.matchEntire(rest) else null
}

internal data class MarkdownBlock(val text: String, val code: Boolean = false, val language: String = "", val closed: Boolean = true)
internal data class MarkdownBlockSlice(val block: MarkdownBlock, val nextOffset: Int)

internal fun markdownBlocksWithOffsets(text: String): List<MarkdownBlockSlice> {
    if (text.isEmpty()) return emptyList()
    val result = mutableListOf<MarkdownBlockSlice>()
    val lines = mutableListOf<String>()
    var code = false
    var language = ""
    var fenceCharacter = '`'
    var fenceLength = 0
    fun flush(nextOffset: Int, blockClosed: Boolean = true) {
        if (lines.isNotEmpty()) {
            result += MarkdownBlockSlice(MarkdownBlock(lines.joinToString("\n"), code, language, blockClosed), nextOffset)
            lines.clear()
        }
    }
    var pos = 0
    while (true) {
        var lineEnd = pos
        while (lineEnd < text.length && text[lineEnd] != '\n' && text[lineEnd] != '\r') lineEnd++
        val hasNewline = lineEnd < text.length
        val nextPos = if (!hasNewline) {
            text.length
        } else if (text[lineEnd] == '\r' && lineEnd + 1 < text.length && text[lineEnd + 1] == '\n') {
            lineEnd + 2
        } else {
            lineEnd + 1
        }
        val line = text.substring(pos, lineEnd)
        val fence = matchCodeFence(line)
        val marker = fence?.groupValues?.get(1)
        val info = fence?.groupValues?.get(2).orEmpty()
        // CommonMark: backtick opening fence info strings must not contain backticks (otherwise it's inline code).
        val validOpening = marker != null && (marker.first() == '~' || !info.contains('`'))
        if (!code && validOpening) {
            flush(pos, blockClosed = true)
            code = true
            fenceCharacter = marker!!.first()
            fenceLength = marker.length
            language = info.trim()
        } else if (code && marker != null && marker.first() == fenceCharacter && marker.length >= fenceLength && info.isBlank()) {
            flush(nextPos, blockClosed = true)
            code = false
            language = ""
        } else if (!code && line.isBlank()) {
            flush(nextPos, blockClosed = true)
        } else {
            lines += line
        }
        if (!hasNewline) break
        pos = nextPos
    }
    flush(text.length, blockClosed = !code)
    return result
}

/** Returns true when [text] ends inside an unclosed fenced code block. */
internal fun hasUnclosedCodeFence(text: String): Boolean {
    if (text.isEmpty()) return false
    var code = false
    var fenceCharacter = '`'
    var fenceLength = 0
    var pos = 0
    while (true) {
        var lineEnd = pos
        while (lineEnd < text.length && text[lineEnd] != '\n' && text[lineEnd] != '\r') lineEnd++
        val hasNewline = lineEnd < text.length
        val nextPos = if (!hasNewline) {
            text.length
        } else if (text[lineEnd] == '\r' && lineEnd + 1 < text.length && text[lineEnd + 1] == '\n') {
            lineEnd + 2
        } else {
            lineEnd + 1
        }
        val fence = matchCodeFence(text.substring(pos, lineEnd))
        val marker = fence?.groupValues?.get(1)
        val info = fence?.groupValues?.get(2).orEmpty()
        val validOpening = marker != null && (marker.first() == '~' || !info.contains('`'))
        if (!code && validOpening) {
            code = true
            fenceCharacter = marker!!.first()
            fenceLength = marker.length
        } else if (code && marker != null && marker.first() == fenceCharacter && marker.length >= fenceLength && info.isBlank()) {
            code = false
        }
        if (!hasNewline) break
        pos = nextPos
    }
    return code
}

internal fun markdownBlocks(text: String): List<MarkdownBlock> =
    markdownBlocksWithOffsets(text).map { it.block }

internal fun MarkdownBlock.toMdNodes(): List<MdNode> =
    if (code) listOf(MdNode.Code(text, language, closed)) else parseProse(text.lines())

internal enum class MdAlign { Start, Center, End }
@Immutable
internal data class MdListItem(val depth: Int, val marker: String, val checked: Boolean?, val text: String)

@Immutable
internal sealed interface MdNode {
    @Immutable
    data class Code(val text: String, val language: String, val closed: Boolean = true) : MdNode
    @Immutable
    data class Heading(val level: Int, val text: String) : MdNode
    @Immutable
    data class Paragraph(val text: String) : MdNode
    /** A paragraph image, drawn as its own block; [destination] is raw (host path, URL or relative). */
    @Immutable
    data class Image(val alt: String, val destination: String) : MdNode
    @Immutable
    data class ListBlock(val items: List<MdListItem>) : MdNode
    @Immutable
    data class Quote(val text: String) : MdNode
    @Immutable
    data object Rule : MdNode
    @Immutable
    data class Table(val header: List<String>, val align: List<MdAlign>, val rows: List<List<String>>) : MdNode
}

private val ruleRegex = Regex("^\\s{0,3}([-*_])(\\s*\\1){2,}\\s*$")
private val headingRegex = Regex("^\\s{0,3}(#{1,6})\\s+(.*?)(\\s+#+)?\\s*$")
private val listRegex = Regex("^(\\s*)([-*+]|\\d{1,9}[.)])\\s+(.*)$")
private val quoteRegex = Regex("^\\s{0,3}>\\s?(.*)$")
private val taskRegex = Regex("^\\[([ xX])]\\s+(.*)$")
private val separatorCell = Regex("^:?-+:?$")

/** Splits a table row on unescaped pipes outside paired inline backtick spans; `\|` becomes a literal pipe. */
internal fun splitTableRow(line: String): List<String> {
    var s = line.trim()
    if (s.startsWith("|")) s = s.substring(1)
    if (s.endsWith("|") && !isEscapedAt(s, s.lastIndex)) s = s.dropLast(1)
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var i = 0
    var openTickLen = 0
    while (i < s.length) {
        val ch = s[i]
        if (ch == '\\' && i + 1 < s.length && s[i + 1] == '|') {
            cell.append('|')
            i += 2
            continue
        }
        if (ch == '`') {
            var runEnd = i
            while (runEnd < s.length && s[runEnd] == '`') runEnd++
            val runLen = runEnd - i
            if (openTickLen == 0) {
                openTickLen = runLen
            } else if (runLen == openTickLen) {
                openTickLen = 0
            }
            cell.append(s, i, runEnd)
            i = runEnd
            continue
        }
        if (ch == '|' && openTickLen == 0) {
            cells += cell.toString().trim()
            cell.clear()
        } else {
            cell.append(ch)
        }
        i++
    }
    cells += cell.toString().trim()
    return cells
}

private fun isEscapedAt(text: String, index: Int): Boolean {
    var slashes = 0
    var pos = index - 1
    while (pos >= 0 && text[pos] == '\\') {
        slashes++
        pos--
    }
    return slashes % 2 == 1
}

private fun isTableStart(lines: List<String>, i: Int): Boolean {
    if (i + 1 >= lines.size || !lines[i].contains('|') || !lines[i + 1].contains('-')) return false
    val sep = splitTableRow(lines[i + 1])
    return sep.all { separatorCell.matches(it) } && sep.size == splitTableRow(lines[i]).size
}

private fun startsBlock(lines: List<String>, i: Int): Boolean {
    val line = lines[i]
    return ruleRegex.matches(line) || headingRegex.matches(line) || listRegex.matches(line) || quoteRegex.matches(line) || isTableStart(lines, i)
}

internal fun parseProse(lines: List<String>): List<MdNode> {
    val out = mutableListOf<MdNode>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        if (line.isBlank()) { i++; continue }
        val heading = headingRegex.matchEntire(line)
        when {
            ruleRegex.matches(line) -> { out += MdNode.Rule; i++ }
            heading != null -> { out += MdNode.Heading(heading.groupValues[1].length, heading.groupValues[2]); i++ }
            isTableStart(lines, i) -> {
                val header = splitTableRow(line)
                val align = splitTableRow(lines[i + 1]).map { c ->
                    when { c.startsWith(":") && c.endsWith(":") -> MdAlign.Center; c.endsWith(":") -> MdAlign.End; else -> MdAlign.Start }
                }
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].isNotBlank() && lines[i].contains('|')) {
                    val cells = splitTableRow(lines[i])
                    rows += List(header.size) { cells.getOrElse(it) { "" } }
                    i++
                }
                out += MdNode.Table(header, align, rows)
            }
            quoteRegex.matches(line) -> {
                val quoted = mutableListOf<String>()
                while (i < lines.size) { val m = quoteRegex.matchEntire(lines[i]) ?: break; quoted += m.groupValues[1]; i++ }
                out += MdNode.Quote(quoted.joinToString("\n"))
            }
            listRegex.matches(line) -> {
                val items = mutableListOf<MdListItem>()
                val indents = mutableListOf<Int>()
                while (i < lines.size) {
                    val current = lines[i]
                    val m = listRegex.matchEntire(current)
                    if (m != null && !ruleRegex.matches(current)) {
                        val indent = m.groupValues[1].replace("\t", "    ").length
                        while (indents.isNotEmpty() && indent < indents.last()) indents.removeAt(indents.lastIndex)
                        if (indents.isEmpty() || indent > indents.last()) indents += indent
                        val marker = m.groupValues[2]
                        val task = taskRegex.matchEntire(m.groupValues[3])
                        items += MdListItem((indents.size - 1).coerceAtMost(3), if (marker.first().isDigit()) marker else "•",
                            task?.let { it.groupValues[1] != " " }, task?.groupValues?.get(2) ?: m.groupValues[3])
                        i++
                    } else if (current.isNotBlank() && current.first().isWhitespace() && !startsBlock(lines, i) && items.isNotEmpty()) {
                        items[items.lastIndex] = items.last().let { it.copy(text = it.text + "\n" + current.trim()) }
                        i++
                    } else break
                }
                out += MdNode.ListBlock(items)
            }
            else -> {
                val para = mutableListOf(line.trimEnd())
                i++
                while (i < lines.size && lines[i].isNotBlank() && !startsBlock(lines, i)) { para += lines[i].trimEnd(); i++ }
                out += splitParagraphImages(para.joinToString("\n"))
            }
        }
    }
    return out
}

/**
 * Every top-level image in a paragraph becomes its own block, as T3 draws them on their own line; blank leftovers are dropped.
 * The scan uses the inline grammar, so an image inside code, an escape, a link or an emphasis span stays inline (as its label).
 */
internal fun splitParagraphImages(text: String): List<MdNode> {
    if (!text.contains("![")) return listOf(MdNode.Paragraph(text))
    val out = mutableListOf<MdNode>()
    var cursor = 0
    fun prose(end: Int) { text.substring(cursor, end).trim().takeIf { it.isNotEmpty() }?.let { out += MdNode.Paragraph(it) } }
    inlineRegex.findAll(text).filter { it.groups[INLINE_IMAGE_ALT] != null }.forEach { m ->
        prose(m.range.first)
        out += MdNode.Image(m.groups[INLINE_IMAGE_ALT]!!.value, markdownDestination(m))
        cursor = m.range.last + 1
    }
    prose(text.length)
    return out
}

/** What an image shows when it is not drawn: its alt text, else the file name, else the destination. */
internal fun imageLabel(alt: String, destination: String): String = alt.trim().ifEmpty {
    val path = markdownImageHostPath(destination) ?: destination.trim().removeSurrounding("<", ">").substringBefore('?').substringBefore('#')
    path.trimEnd('/').substringAfterLast('/').ifEmpty { destination.trim() }
}

/** Whether [MdImage] draws this image: a host file and a loader to fetch it. Dedup and rendered text follow the same rule. */
internal fun drawsImageInline(node: MdNode.Image, hasLoader: Boolean): Boolean =
    hasLoader && markdownImageHostPath(node.destination)?.let {
        RemoteFileReference(path = it, fileName = it.substringAfterLast('/')).isInlineImage()
    } == true

/** The single line an image shows when it is not drawn. */
internal fun imageLabelLine(node: MdNode.Image): String = l10n("Image: ", "图片：") + imageLabel(node.alt, node.destination)

/** Host images the markdown draws in place, shaped exactly like [remoteFiles] references so identities match. */
internal fun inlineImageReferences(markdown: String): List<RemoteFileReference> {
    if (!markdown.contains("![")) return emptyList()
    return parseMarkdown(markdown)
        .filterIsInstance<MdNode.Image>()
        .mapNotNull { markdownImageHostPath(it.destination) }
        .map { RemoteFileReference(path = it, fileName = it.substringAfterLast('/')) }
        .filter { it.isInlineImage() }
        .distinctBy { it.identity }
}

/** The nodes of one block. Blocks never depend on each other (they split at blank lines outside a fence), so each parses alone. */
internal fun parseMarkdownBlock(block: MarkdownBlock): List<MdNode> = block.toMdNodes()

/** The reference parse, with no cache: [parseMarkdown] must always equal it. */
internal fun parseMarkdownUncached(text: String): List<MdNode> = markdownBlocks(text).flatMap(::parseMarkdownBlock)

/**
 * Parses [text] block by block through [MarkdownParseCache]. While a reply streams only its last (open) block changes between
 * frames, so every earlier block is a cache hit and only the tail is parsed again. The result equals [parseMarkdownUncached].
 */
internal fun parseMarkdown(text: String): List<MdNode> {
    val blocks = markdownBlocks(text)
    val out = ArrayList<MdNode>(blocks.size + 4)
    blocks.forEachIndexed { index, block -> out += MarkdownParseCache.nodes(block, last = index == blocks.lastIndex) }
    return out
}

/**
 * Process-wide LRU of parsed markdown blocks keyed by the block itself (text, fence flag, language, closed), shared by every
 * message, reasoning card and issue body. Bounded by entries and by total characters so a long transcript cannot grow it
 * without limit. The last block of a message may still be growing, so it goes to a small separate tail LRU (a few messages
 * stay visible at once, each with its own open last block) instead of the main one and joins that only once a later block
 * follows it: streaming frames never evict the finished blocks. Safe from any thread; the parse runs outside the lock.
 */
internal object MarkdownParseCache {
    private const val MAX_ENTRIES = 512
    private const val MAX_CHARS = 2_000_000
    private const val MAX_TAILS = 32
    private const val MAX_TAIL_CHARS = MAX_CHARS / 4
    private val entries = LinkedHashMap<MarkdownBlock, List<MdNode>>(64, .75f, true)
    private val tails = LinkedHashMap<MarkdownBlock, List<MdNode>>(16, .75f, true)
    private var chars = 0
    private var tailChars = 0
    private var hitCount = 0
    private var missCount = 0

    fun nodes(block: MarkdownBlock, last: Boolean): List<MdNode> {
        synchronized(this) {
            entries[block]?.let { hitCount++; return it }
            val tail = if (last) tails[block] else tails.remove(block)?.also { tailChars -= block.text.length }
            if (tail != null) {
                hitCount++
                if (!last) put(block, tail)
                return tail
            }
            missCount++
        }
        val parsed = parseMarkdownBlock(block)
        synchronized(this) {
            if (last) putTail(block, parsed) else put(block, parsed)
        }
        return parsed
    }

    private fun putTail(block: MarkdownBlock, nodes: List<MdNode>) {
        if (block.text.length > MAX_TAIL_CHARS) return
        if (tails.put(block, nodes) == null) tailChars += block.text.length
        val iterator = tails.entries.iterator()
        while ((tails.size > MAX_TAILS || tailChars > MAX_TAIL_CHARS) && iterator.hasNext()) {
            val eldest = iterator.next()
            tailChars -= eldest.key.text.length
            iterator.remove()
        }
    }

    private fun put(block: MarkdownBlock, nodes: List<MdNode>) {
        // A single huge block would flush everything else; it is parsed each time instead.
        if (block.text.length > MAX_CHARS / 4) return
        if (entries.put(block, nodes) == null) chars += block.text.length
        val iterator = entries.entries.iterator()
        while ((entries.size > MAX_ENTRIES || chars > MAX_CHARS) && iterator.hasNext()) {
            val eldest = iterator.next()
            chars -= eldest.key.text.length
            iterator.remove()
        }
    }

    /** Lookups served from the cache and parses done since the last [reset], for tests and measurement. */
    @get:Synchronized val hits: Int get() = hitCount
    @get:Synchronized val misses: Int get() = missCount
    @get:Synchronized val size: Int get() = entries.size

    @Synchronized fun reset() {
        entries.clear(); tails.clear(); chars = 0; tailChars = 0; hitCount = 0; missCount = 0
    }
}

/** Host image paths already rendered inline inside [MarkdownContent]; kept for callers that pass path exclusions explicitly. */
internal fun inlineMarkdownImagePaths(text: String): Set<String> =
    inlineImageReferences(text).mapNotNull { it.path }.toSet()

private const val INLINE_IMAGE_ALT = 14
private val inlineRegex = Regex(
    "\\\\([\\\\`*_{}\\[\\]()#+\\-.!|~>])" +                      // 1 escape
        "|`([^`]+)`" +                                            // 2 code
        "|\\[((?:[^\\[\\]]|\\[[^\\]]*])+)]\\(\\s*(?:<([^>\\n]+)>|([^)\\s]+))(?:\\s+\"[^\"]*\")?\\s*\\)" + // 3,4,5 link
        "|<(https?://[^\\s<>]+)>|((?<![\\w/])https?://[^\\s<>`]+)" + // 6,7 autolink, bare URL
        "|\\*\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*\\*" +                // 8 bold italic
        "|\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*|(?<!\\w)__(?=\\S)(.+?)(?<=\\S)__(?!\\w)" + // 9,10 bold
        "|~~(?=\\S)(.+?)(?<=\\S)~~" +                              // 11 strike
        "|\\*(?=\\S)([^*]+?)(?<=\\S)\\*|(?<!\\w)_(?=\\S)([^_]+?)(?<=\\S)_(?!\\w)" + // 12,13 italic
        "|$MARKDOWN_IMAGE")                                        // 14 alt, 15-17 destination

private const val BARE_URL = "(?<![\\w/])https?://[^\\s<>`]+"
private val bareUrlRegex = Regex(BARE_URL, RegexOption.IGNORE_CASE)

/** Drops sentence punctuation, markdown markers and unbalanced closers a bare URL match swallowed. */
internal fun trimBareUrl(raw: String): String {
    var end = raw.length
    while (end > 0) {
        val ch = raw[end - 1]
        val open = when (ch) { ')' -> '('; ']' -> '['; '}' -> '{'; else -> null }
        val drop = if (open != null) raw.substring(0, end).let { u -> u.count { it == ch } > u.count { it == open } } else ch in ".,;:!?'\"*_~|"
        if (!drop) break
        end--
    }
    return raw.substring(0, end)
}

/** Ranges of bare http(s) URLs in plain text. */
internal fun bareUrlRanges(text: String): List<IntRange> = if (!text.contains("://")) emptyList() else bareUrlRegex.findAll(text).mapNotNull { m ->
    val url = trimBareUrl(m.value)
    if (url.substringAfter("://").isEmpty()) null else m.range.first until m.range.first + url.length
}.toList()

private fun AnnotatedString.Builder.appendLink(url: String, c: TrefoilColors, onLink: (String) -> Unit, content: AnnotatedString.Builder.() -> Unit) =
    withLink(LinkAnnotation.Clickable(url, TextLinkStyles(SpanStyle(color = c.accent)), { onLink(url) })) { content() }

/** Fast character scan to skip the 14-group [inlineRegex] on plain text with no markdown or URL syntax. */
internal fun hasInlineSyntax(text: String): Boolean {
    val len = text.length
    for (i in 0 until len) {
        when (text[i]) {
            '`', '[', '*', '_', '~', '\\', '<' -> return true
            ':' -> if (i + 2 < len && text[i + 1] == '/' && text[i + 2] == '/') {
                if ((i >= 4 && text.regionMatches(i - 4, "http", 0, 4, ignoreCase = true)) ||
                    (i >= 5 && text.regionMatches(i - 5, "https", 0, 5, ignoreCase = true))
                ) {
                    return true
                }
            }
        }
    }
    return false
}

/** Plain text (no markdown) with bare URLs made tappable. */
@Composable
internal fun rememberLinkified(text: String): AnnotatedString {
    if (!text.contains("://")) return remember(text) { AnnotatedString(text) }
    val c = Tf.colors
    val uri = LocalUriHandler.current
    return remember(text, c, uri) {
        buildAnnotatedString {
            var cursor = 0
            bareUrlRanges(text).forEach { r ->
                append(text.substring(cursor, r.first))
                val url = text.substring(r)
                appendLink(url, c, { runCatching { uri.openUri(it) } }) { append(url) }
                cursor = r.last + 1
            }
            append(text.substring(cursor))
        }
    }
}

internal fun isSafeLink(url: String) = url.startsWith("http://", true) || url.startsWith("https://", true)

private val fileExtensionPattern = Regex(
    """(?i)^(?:[.~]?/)?(?:[\w.\-@]+/)*[\w.\-@]+\.(?:kt|kts|java|go|ts|tsx|js|jsx|mjs|cjs|py|rs|rb|c|cc|cpp|h|hpp|cs|swift|m|php|sh|zsh|bash|sql|json|jsonl|yaml|yml|toml|xml|html|htm|css|scss|less|md|txt|gradle|properties|env|conf|cfg|ini|lock|apk|zip|tar|gz|png|jpg|jpeg|webp|svg|pdf|proto|graphql)(?::\d+(?:-\d+|:\d+)?)?$"""
)
private val pathLikePattern = Regex("""^(?:[.~]?/[\w.\-@/]+|[\w.\-]+/[\w.\-@/]+)(?::\d+(?:-\d+|:\d+)?)?$""")
private val dottedSymbolPattern = Regex("""^[a-zA-Z_][\w$]*(?:\.[a-zA-Z_][\w$]*)+(?:\(\))?$""")
private val functionCallPattern = Regex("""^[a-zA-Z_][\w$]*\([^)\n]{0,32}\)$""")
private val badgeCodePattern = Regex("""^(?:[A-Z]{1,5}-\d{1,6}|P[0-4]|CVE-\d{4}-\d+|[A-Z][A-Z0-9_]{2,})$""")
private val queryOrFlagPattern = Regex("""^(?:\?[a-zA-Z0-9_=&-]+|--?[a-zA-Z0-9][\w-]*|/[a-zA-Z0-9._:/-]+)$""")
private val pascalTypePattern = Regex("""^[A-Z][a-z0-9]+(?:[A-Z][a-zA-Z0-9]*)+$""")

internal const val INLINE_CODE_PILL_TAG = "tf_inline_code_pill"

private data class InlineCodeStyleSpec(
    val spanStyle: SpanStyle,
    val pillBackground: Color,
)

private data class InlineCodePillRange(
    val start: Int,
    val end: Int,
    val background: Color,
)

private fun inlineCodePillBgColor(
    darkArgb: Long,
    lightArgb: Long,
    c: TrefoilColors,
    defaultBg: Color,
): Color = if (defaultBg == Color.Transparent) Color.Transparent else Color(if (c.isDark) darkArgb else lightArgb)

/**
 * Semantic styling for inline code spans (inspired by T3 Code & GitHub/Shiki restrained palettes):
 * - File names / paths -> sky blue
 * - Dotted RPC / method / function calls -> soft violet
 * - Issue/ticket IDs & UPPER_CONSTANTS -> warm amber
 * - Query params / CLI flags / routes -> mint green
 * - PascalCase types -> soft teal
 * - Other identifiers -> subtle tinted neutral
 *
 * Returns [SpanStyle] with [Color.Transparent] background plus the semantic pill background color so
 * [Modifier.drawInlineCodePills] draws smooth rounded pills instead of sharp-cornered span rects.
 */
private fun inlineCodeStyleSpec(
    token: String,
    c: TrefoilColors,
    codeSize: TextUnit,
    defaultBg: Color,
    codeFont: FontFamily = TrefoilType.codeFontFamily,
): InlineCodeStyleSpec {
    val t = token.trim()
    fun bg(dark: Long, light: Long): Color = inlineCodePillBgColor(dark, light, c, defaultBg)
    fun fg(dark: Long, light: Long): Color = Color(if (c.isDark) dark else light)
    if (t.isEmpty()) {
        return InlineCodeStyleSpec(
            spanStyle = SpanStyle(
                fontFamily = codeFont,
                fontSize = codeSize,
                color = fg(0xFFE6C8A8, 0xFF334155),
                background = Color.Transparent,
            ),
            pillBackground = defaultBg,
        )
    }
    var hasDot = false
    var hasSlash = false
    var hasOpenParen = false
    for (i in t.indices) {
        when (t[i]) {
            '.' -> hasDot = true
            '/' -> hasSlash = true
            '(' -> hasOpenParen = true
        }
    }
    val first = t[0]
    val isIdentStart = first in 'a'..'z' || first in 'A'..'Z' || first == '_'
    val isUpperStart = first in 'A'..'Z'
    return when {
        (hasDot && fileExtensionPattern.matches(t)) || (hasSlash && pathLikePattern.matches(t)) -> InlineCodeStyleSpec(
            spanStyle = SpanStyle(
                fontFamily = codeFont,
                fontSize = codeSize,
                fontWeight = FontWeight.Medium,
                color = fg(0xFF7DD3FC, 0xFF0369A1),
                background = Color.Transparent,
            ),
            pillBackground = bg(0xFF152534, 0xFFE5F2FA),
        )
        (hasDot && isIdentStart && dottedSymbolPattern.matches(t)) ||
            (hasOpenParen && isIdentStart && functionCallPattern.matches(t)) -> InlineCodeStyleSpec(
            spanStyle = SpanStyle(
                fontFamily = codeFont,
                fontSize = codeSize,
                color = fg(0xFFC4B5FD, 0xFF6D28D9),
                background = Color.Transparent,
            ),
            pillBackground = bg(0xFF221D33, 0xFFF0EBFA),
        )
        isUpperStart && t.length >= 2 && badgeCodePattern.matches(t) -> InlineCodeStyleSpec(
            spanStyle = SpanStyle(
                fontFamily = codeFont,
                fontSize = codeSize,
                fontWeight = FontWeight.Medium,
                color = fg(0xFFF5C26B, 0xFFB45309),
                background = Color.Transparent,
            ),
            pillBackground = bg(0xFF2B2214, 0xFFFAF0DE),
        )
        (first == '?' || first == '-' || first == '/') && queryOrFlagPattern.matches(t) -> InlineCodeStyleSpec(
            spanStyle = SpanStyle(
                fontFamily = codeFont,
                fontSize = codeSize,
                color = fg(0xFF7AD8A8, 0xFF047857),
                background = Color.Transparent,
            ),
            pillBackground = bg(0xFF152820, 0xFFE3F4EC),
        )
        isUpperStart && t.length >= 3 && pascalTypePattern.matches(t) -> InlineCodeStyleSpec(
            spanStyle = SpanStyle(
                fontFamily = codeFont,
                fontSize = codeSize,
                color = fg(0xFF7DD8D8, 0xFF0E7490),
                background = Color.Transparent,
            ),
            pillBackground = defaultBg,
        )
        else -> InlineCodeStyleSpec(
            spanStyle = SpanStyle(
                fontFamily = codeFont,
                fontSize = codeSize,
                color = fg(0xFFE6C8A8, 0xFF334155),
                background = Color.Transparent,
            ),
            pillBackground = defaultBg,
        )
    }
}

private val codeHighlightKeywords = setOf(
    "fun", "val", "var", "class", "object", "interface", "enum", "sealed", "data", "override", "suspend",
    "private", "public", "internal", "protected", "return", "if", "else", "when", "for", "while", "do",
    "try", "catch", "finally", "throw", "import", "package", "func", "type", "struct", "map", "chan",
    "go", "defer", "select", "case", "default", "switch", "break", "continue", "const", "let", "function",
    "async", "await", "export", "from", "new", "typeof", "readonly", "def", "lambda", "with", "as",
    "in", "not", "and", "or", "is", "pass", "yield", "raise", "fn", "pub", "mut", "impl", "trait",
    "match", "use", "mod", "SELECT", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE", "JOIN", "CREATE",
    "TABLE", "ORDER", "GROUP", "BY", "LIMIT",
)
private val codeHighlightLiterals = setOf("true", "false", "null", "nil", "None", "True", "False", "undefined", "this", "self", "super")
private val codeTokenRegex = Regex(
    """(//[^\n]*|/\*[\s\S]*?\*/|#[^\n]*)|("(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|`(?:\\.|[^`\\\n])*`)|(@[A-Za-z_]\w*)|(\b\d+(?:\.\d+)?(?:[uUlLfF]*)\b)|(\b[A-Za-z_]\w*\b)"""
)
private val codeTokenNoHashCommentRegex = Regex(
    """(//[^\n]*|/\*[\s\S]*?\*/)|("(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|`(?:\\.|[^`\\\n])*`)|(@[A-Za-z_]\w*|#[ \t]*[A-Za-z_]\w*)|(\b\d+(?:\.\d+)?(?:[uUlLfF]*)\b)|(\b[A-Za-z_]\w*\b)"""
)

private val hashCommentLanguages = setOf(
    "py", "python", "sh", "bash", "zsh", "shell", "yaml", "yml", "toml", "ruby", "rb", "dockerfile", "makefile", "",
)

internal fun highlightCodeBlock(code: String, language: String, c: TrefoilColors): AnnotatedString {
    if (code.length > 24_000) return AnnotatedString(code)
    val commentStyle = SpanStyle(color = c.muted.copy(alpha = 0.82f), fontStyle = FontStyle.Italic)
    val stringStyle = SpanStyle(color = Color(if (c.isDark) 0xFF7AD8A8 else 0xFF047857))
    val annotationStyle = SpanStyle(color = Color(if (c.isDark) 0xFFF4B55B else 0xFF955700))
    val numberStyle = SpanStyle(color = Color(if (c.isDark) 0xFFF5C26B else 0xFFB45309))
    val keywordStyle = SpanStyle(color = Color(if (c.isDark) 0xFFC4B5FD else 0xFF6D28D9), fontWeight = FontWeight.Medium)
    val literalStyle = SpanStyle(color = Color(if (c.isDark) 0xFFF5C26B else 0xFFB45309))
    val typeStyle = SpanStyle(color = Color(if (c.isDark) 0xFF7DD3FC else 0xFF0369A1))
    val hashIsComment = language.lowercase(java.util.Locale.ROOT) in hashCommentLanguages
    val tokenRegex = if (hashIsComment) codeTokenRegex else codeTokenNoHashCommentRegex
    return buildAnnotatedString {
        var cursor = 0
        tokenRegex.findAll(code).forEach { m ->
            val raw = m.value
            if (m.range.first > cursor) append(code.substring(cursor, m.range.first))
            val style = when {
                m.groups[1] != null -> commentStyle
                m.groups[2] != null -> stringStyle
                m.groups[3] != null -> annotationStyle
                m.groups[4] != null -> numberStyle
                m.groups[5] != null -> when {
                    raw in codeHighlightKeywords -> keywordStyle
                    raw in codeHighlightLiterals -> literalStyle
                    raw.first().isUpperCase() && raw.any { it.isLowerCase() } -> typeStyle
                    else -> null
                }
                else -> null
            }
            if (style != null) withStyle(style) { append(raw) } else append(raw)
            cursor = m.range.last + 1
        }
        if (cursor < code.length) append(code.substring(cursor))
    }
}

private const val INLINE_ANNOTATED_CACHE_CAPACITY = 1024
private const val INLINE_ANNOTATED_CACHE_MAX_LENGTH = 2_000

/**
 * Bounded thread-safe LRU cache for parsed inline markdown templates.
 * Cached entries never retain [LinkAnnotation] listeners or `UriHandler` / `Context` instances;
 * link ranges are stored as plain offsets and re-bound to the caller's live handler on lookup.
 */
internal object InlineAnnotatedCache {
    internal data class Key(
        val text: String,
        val paletteHash: Int,
        val codeSizeSp: Float,
        val codeBgArgb: Int,
        val codeFontHash: Int,
        val mutedTone: Boolean,
        val fontWeightOffset: Int = 0,
    )

    internal data class LinkSpan(
        val start: Int,
        val end: Int,
        val url: String,
        val isSafe: Boolean = true,
        val fallbackCodeLabel: String? = null,
        val fallbackLabelHasSyntax: Boolean = false,
    )

    internal class Template(
        val annotated: AnnotatedString,
        val links: List<LinkSpan>,
    )

    private val lock = Any()
    private val map = object : LinkedHashMap<Key, Template>(INLINE_ANNOTATED_CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Template>?): Boolean =
            size > INLINE_ANNOTATED_CACHE_CAPACITY
    }

    fun get(key: Key): AnnotatedString? =
        synchronized(lock) { map[key]?.takeIf { it.links.isEmpty() }?.annotated }

    fun put(key: Key, value: AnnotatedString) {
        if (key.text.length > INLINE_ANNOTATED_CACHE_MAX_LENGTH) return
        synchronized(lock) { map[key] = Template(value, emptyList()) }
    }

    internal fun getTemplate(key: Key): Template? = synchronized(lock) { map[key] }

    internal fun putTemplate(key: Key, value: Template) {
        if (key.text.length > INLINE_ANNOTATED_CACHE_MAX_LENGTH) return
        synchronized(lock) { map[key] = value }
    }

    fun clearForTest() {
        synchronized(lock) { map.clear() }
    }
}

private fun tonedInlineCodeStyleSpec(
    raw: String,
    c: TrefoilColors,
    codeSize: TextUnit,
    codeBg: Color,
    codeFont: FontFamily,
    mutedTone: Boolean,
): InlineCodeStyleSpec {
    val base = inlineCodeStyleSpec(raw, c, codeSize, codeBg, codeFont)
    return if (!mutedTone) base else InlineCodeStyleSpec(
        spanStyle = base.spanStyle.copy(color = base.spanStyle.color.copy(alpha = base.spanStyle.color.alpha * 0.78f)),
        pillBackground = if (base.pillBackground != Color.Transparent) {
            base.pillBackground.copy(alpha = base.pillBackground.alpha * 0.72f)
        } else {
            Color.Transparent
        },
    )
}

private fun attachInlineLinks(
    template: InlineAnnotatedCache.Template,
    c: TrefoilColors,
    codeSize: TextUnit,
    codeBg: Color,
    codeFont: FontFamily,
    mutedTone: Boolean,
    files: FileLinks?,
    onLink: (String) -> Unit,
): AnnotatedString? {
    if (template.links.isEmpty()) return template.annotated
    val linkStyle = TextLinkStyles(SpanStyle(color = c.accent))
    val builder = AnnotatedString.Builder(template.annotated)
    for (link in template.links) {
        if (link.isSafe) {
            builder.addLink(
                LinkAnnotation.Clickable(link.url, linkStyle) { onLink(link.url) },
                start = link.start,
                end = link.end,
            )
        } else {
            val file = files?.actionFor?.invoke(link.url)
            // A file link opens in the app; it never reaches [onLink], which hands links to the platform.
            if (file != null) {
                builder.addLink(
                    LinkAnnotation.Clickable(link.url, linkStyle) { file() },
                    start = link.start,
                    end = link.end,
                )
            } else if (link.fallbackCodeLabel != null) {
                if (link.fallbackLabelHasSyntax) return null
                val spec = tonedInlineCodeStyleSpec(link.fallbackCodeLabel, c, codeSize, codeBg, codeFont, mutedTone)
                builder.addStyle(
                    spec.spanStyle,
                    start = link.start,
                    end = link.end,
                )
                if (link.end > link.start && spec.pillBackground != Color.Transparent) {
                    builder.addStringAnnotation(
                        tag = INLINE_CODE_PILL_TAG,
                        annotation = spec.pillBackground.toArgb().toString(),
                        start = link.start,
                        end = link.end,
                    )
                }
            }
        }
    }
    return builder.toAnnotatedString()
}

private fun AnnotatedString.Builder.appendInline(
    text: String,
    c: TrefoilColors,
    codeSize: TextUnit,
    codeBg: Color,
    codeFont: FontFamily = TrefoilType.codeFontFamily,
    mutedTone: Boolean = false,
    linkRanges: MutableList<InlineAnnotatedCache.LinkSpan>? = null,
    files: FileLinks? = null,
    onLink: (String) -> Unit,
) {
    if (!hasInlineSyntax(text)) {
        append(text)
        return
    }
    fun appendCodeToken(raw: String) {
        val spec = tonedInlineCodeStyleSpec(raw, c, codeSize, codeBg, codeFont, mutedTone)
        val start = length
        withStyle(spec.spanStyle) { append(raw) }
        val end = length
        if (end > start && spec.pillBackground != Color.Transparent) {
            addStringAnnotation(
                tag = INLINE_CODE_PILL_TAG,
                annotation = spec.pillBackground.toArgb().toString(),
                start = start,
                end = end,
            )
        }
    }
    fun recordOrAppendLink(url: String, content: AnnotatedString.Builder.() -> Unit) {
        if (linkRanges != null) {
            val start = length
            content()
            val end = length
            if (end > start) {
                linkRanges.add(InlineAnnotatedCache.LinkSpan(start, end, url))
            }
        } else {
            appendLink(url, c, onLink, content)
        }
    }
    var cursor = 0
    inlineRegex.findAll(text).forEach { m ->
        append(text.substring(cursor, m.range.first))
        val g = m.groups
        fun inner(s: String) = appendInline(s, c, codeSize, codeBg, codeFont, mutedTone, linkRanges, files, onLink)
        when {
            g[1] != null -> append(g[1]!!.value)
            g[2] != null -> appendCodeToken(g[2]!!.value)
            g[3] != null -> {
                val label = g[3]!!.value
                val url = unwrapLinkDestination((g[4] ?: g[5])!!.value)
                if (isSafeLink(url)) {
                    recordOrAppendLink(url) { inner(label) }
                } else if (linkRanges != null) {
                    // Defer file-link resolution to materialize() so every paragraph reuses the parsed cache template.
                    val fallbackAsCode = url.startsWith("/") || url.startsWith("file://", true) || (label.contains('.') && fileExtensionPattern.matches(label.trim()))
                    val start = length
                    inner(label)
                    val end = length
                    if (end > start) {
                        linkRanges.add(
                            InlineAnnotatedCache.LinkSpan(
                                start = start,
                                end = end,
                                url = url,
                                isSafe = false,
                                fallbackCodeLabel = if (fallbackAsCode) label else null,
                                fallbackLabelHasSyntax = fallbackAsCode && hasInlineSyntax(label),
                            ),
                        )
                    }
                } else {
                    val file = files?.actionFor?.invoke(url)
                    // A file link opens in the app; it never reaches [onLink], which hands links to the platform.
                    if (file != null) {
                        appendLink(url, c, { file() }) { inner(label) }
                    } else if (url.startsWith("/") || url.startsWith("file://", true) || (label.contains('.') && fileExtensionPattern.matches(label.trim()))) {
                        appendCodeToken(label)
                    } else {
                        inner(label)
                    }
                }
            }
            g[6] != null -> g[6]!!.value.let { url ->
                recordOrAppendLink(url) { append(url) }
            }
            g[7] != null -> {
                // Trimmed punctuation and markers go back to the scanner, so `**https://x**` still closes its bold.
                val url = trimBareUrl(g[7]!!.value)
                if (url.substringAfter("://").isEmpty()) append(url) else {
                    recordOrAppendLink(url) { append(url) }
                }
                cursor = m.range.first + url.length
                return@forEach
            }
            g[8] != null -> withStyle(SpanStyle(fontWeight = adjustFontWeight(FontWeight.SemiBold, TrefoilType.fontWeightOffset), fontStyle = FontStyle.Italic)) { inner(g[8]!!.value) }
            g[9] != null || g[10] != null -> withStyle(SpanStyle(fontWeight = adjustFontWeight(FontWeight.SemiBold, TrefoilType.fontWeightOffset))) { inner((g[9] ?: g[10])!!.value) }
            g[11] != null -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { inner(g[11]!!.value) }
            // Lists, quotes, headings and cells name an image instead of drawing it.
            g[INLINE_IMAGE_ALT] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = c.muted)) { append(imageLabel(g[INLINE_IMAGE_ALT]!!.value, markdownDestination(m))) }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { inner((g[12] ?: g[13])!!.value) }
        }
        cursor = m.range.last + 1
    }
    append(text.substring(cursor))
}

/** What a markdown fragment shows as text, without styling or links: the exact characters [appendInline] puts on screen. */
internal fun inlinePlainText(text: String): String =
    if (!hasInlineSyntax(text)) text else buildAnnotatedString { appendInline(text, TrefoilLight, 13.sp, Color.Transparent) {} }.text

@Composable
internal fun rememberInline(
    text: String,
    codeSize: TextUnit = LocalCodeFontSizeSp.current.sp,
    codeBg: Color = Tf.colors.s2,
    mutedTone: Boolean = false,
): AnnotatedString {
    if (!hasInlineSyntax(text)) {
        return remember(text) { AnnotatedString(text) }
    }
    val c = Tf.colors
    val codeFont = LocalCodeFontFamily.current
    val weightOffset = LocalFontWeightOffset.current
    val currentUri by rememberUpdatedState(LocalUriHandler.current)
    val files = LocalFileLinks.current
    val paletteHash = remember(c) { c.hashCode() }
    val codeSizeSp = codeSize.value
    val codeBgArgb = codeBg.toArgb()
    val codeFontHash = remember(codeFont) { codeFont.hashCode() }
    return remember(text, paletteHash, codeSizeSp, codeBgArgb, codeFontHash, mutedTone, weightOffset, files) {
        val openLink: (String) -> Unit = { url -> runCatching { currentUri.openUri(url) } }
        val cacheKey = if (text.length <= INLINE_ANNOTATED_CACHE_MAX_LENGTH) {
            InlineAnnotatedCache.Key(
                text = text,
                paletteHash = paletteHash,
                codeSizeSp = codeSizeSp,
                codeBgArgb = codeBgArgb,
                codeFontHash = codeFontHash,
                mutedTone = mutedTone,
                fontWeightOffset = weightOffset,
            )
        } else {
            null
        }
        if (cacheKey != null) {
            val template = InlineAnnotatedCache.getTemplate(cacheKey) ?: run {
                val links = mutableListOf<InlineAnnotatedCache.LinkSpan>()
                val base = buildAnnotatedString {
                    appendInline(
                        text = text,
                        c = c,
                        codeSize = codeSize,
                        codeBg = codeBg,
                        codeFont = codeFont,
                        mutedTone = mutedTone,
                        linkRanges = links,
                        onLink = {},
                    )
                }
                InlineAnnotatedCache.Template(
                    annotated = base,
                    links = if (links.isEmpty()) emptyList() else links,
                ).also { InlineAnnotatedCache.putTemplate(cacheKey, it) }
            }
            attachInlineLinks(template, c, codeSize, codeBg, codeFont, mutedTone, files, openLink)?.let {
                return@remember it
            }
        }
        buildAnnotatedString {
            appendInline(
                text = text,
                c = c,
                codeSize = codeSize,
                codeBg = codeBg,
                codeFont = codeFont,
                mutedTone = mutedTone,
                files = files,
                onLink = openLink,
            )
        }
    }
}

private const val MAX_MARKDOWN_CODE_RENDER_DEPTH = 2
private val markdownCodeLanguages = setOf("md", "markdown", "gfm")

/** Matches fenced code blocks declaring Markdown content (`md`, `markdown`, `gfm`, case-insensitive). */
internal fun isMarkdownCodeLanguage(lang: String?): Boolean {
    val token = lang?.trim()?.substringBefore(' ')?.substringBefore(':')?.lowercase(java.util.Locale.ROOT).orEmpty()
    return token in markdownCodeLanguages
}

private class InlineTextLayoutHolder {
    var result: TextLayoutResult? = null
}

private class RevealTrackLatch {
    var everTracked: Boolean = false
}

private fun extractInlineCodePills(text: AnnotatedString): List<InlineCodePillRange> {
    if (text.isEmpty()) return emptyList()
    val annotations = text.getStringAnnotations(INLINE_CODE_PILL_TAG, 0, text.length)
    if (annotations.isEmpty()) return emptyList()
    return annotations.mapNotNull { ann ->
        if (ann.end <= ann.start) return@mapNotNull null
        val argb = ann.item.toIntOrNull() ?: return@mapNotNull null
        InlineCodePillRange(start = ann.start, end = ann.end, background = Color(argb))
    }
}

/**
 * Draws soft rounded capsule pills behind annotated inline code spans (`INLINE_CODE_PILL_TAG`)
 * using the laid-out character bounding boxes. Handles single-line, multi-line wrapped spans,
 * and mixed CJK/Latin runs cleanly; returns `this` unchanged when [pills] is empty.
 */
private fun Modifier.drawInlineCodePills(
    pills: List<InlineCodePillRange>,
    borderColor: Color,
    layoutResultProvider: () -> TextLayoutResult?,
): Modifier {
    if (pills.isEmpty()) return this
    return this.drawBehind {
        val layout = layoutResultProvider() ?: return@drawBehind
        val rawText = layout.layoutInput.text.text
        val textLen = rawText.length
        if (textLen == 0 || layout.lineCount == 0) return@drawBehind

        val widePadPx = 2.5.dp.toPx()
        val tightPadPx = 1.8.dp.toPx()
        val maxVInsetPx = 1.5.dp.toPx()
        val cornerRadiusPx = 6.dp.toPx()
        val strokeWidthPx = 0.75.dp.toPx()
        val halfStroke = strokeWidthPx * 0.5f
        val borderStroke = if (borderColor != Color.Transparent) Stroke(width = strokeWidthPx) else null

        for (pill in pills) {
            val start = pill.start.coerceIn(0, textLen)
            val end = pill.end.coerceIn(start, textLen)
            if (start >= end) continue

            val startLine = layout.getLineForOffset(start)
            val endLine = layout.getLineForOffset(end - 1)
            val padLeftFull = if (start > 0 && rawText[start - 1].isWhitespace()) widePadPx else tightPadPx
            val padRightFull = if (end < textLen && rawText[end].isWhitespace()) widePadPx else tightPadPx

            for (line in startLine..endLine) {
                val lineStart = layout.getLineStart(line)
                val lineEnd = layout.getLineEnd(line, visibleEnd = true).coerceAtMost(textLen)
                val segStart = maxOf(start, lineStart)
                val segEnd = minOf(end, lineEnd)
                if (segStart >= segEnd) continue

                var minLeft = Float.POSITIVE_INFINITY
                var maxRight = Float.NEGATIVE_INFINITY
                for (idx in segStart until segEnd) {
                    val ch = rawText[idx]
                    if (ch == '\n' || ch == '\r' || ch.isLowSurrogate()) continue
                    val box = layout.getBoundingBox(idx)
                    if (box.left < minLeft) minLeft = box.left
                    if (box.right > maxRight) maxRight = box.right
                }
                if (!minLeft.isFinite() || !maxRight.isFinite() || maxRight <= minLeft) continue

                val leftPad = if (segStart == start) padLeftFull else tightPadPx
                val rightPad = if (segEnd == end) padRightFull else tightPadPx
                val left = (minLeft - leftPad).coerceAtLeast(0f)
                val right = (maxRight + rightPad).coerceAtMost(size.width)
                val width = right - left
                if (width <= 0.5f) continue

                val lineTop = layout.getLineTop(line)
                val lineBottom = layout.getLineBottom(line)
                val lineHeight = (lineBottom - lineTop).coerceAtLeast(1f)
                val vInset = minOf(maxVInsetPx, lineHeight * 0.12f)
                val top = lineTop + vInset
                val bottom = (lineBottom - vInset).coerceAtLeast(top + 1f)
                val height = bottom - top
                val radius = minOf(cornerRadiusPx, height * 0.46f)
                val cr = CornerRadius(radius, radius)

                drawRoundRect(
                    color = pill.background,
                    topLeft = Offset(left, top),
                    size = Size(width, height),
                    cornerRadius = cr,
                )
                if (borderStroke != null && width > strokeWidthPx && height > strokeWidthPx) {
                    val innerR = (radius - halfStroke).coerceAtLeast(0f)
                    drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(left + halfStroke, top + halfStroke),
                        size = Size(width - strokeWidthPx, height - strokeWidthPx),
                        cornerRadius = CornerRadius(innerR, innerR),
                        style = borderStroke,
                    )
                }
            }
        }
    }
}

/**
 * Unified Markdown rich-text renderer combining:
 * - Rounded inline code capsule backgrounds via [Modifier.drawInlineCodePills].
 * - Zero-relayout, zero-recomposition Draw-layer streaming feather reveal via [Modifier.drawStreamingFeather],
 *   with monotonic catch-up completion when a block/list item stops being the active tail.
 */
@Composable
internal fun InlineMarkdownText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    mutedTone: Boolean = false,
    trackTail: Boolean = false,
    tailFadeActive: Boolean = false,
    revealFromStart: Boolean = false,
    reducedMotion: Boolean = false,
    softWrap: Boolean = true,
) {
    val c = Tf.colors
    val pills = remember(text) { extractInlineCodePills(text) }
    val layoutHolder = remember { InlineTextLayoutHolder() }

    val shouldTrackReveal = !reducedMotion && (trackTail || tailFadeActive || revealFromStart)
    val latch = remember { RevealTrackLatch() }
    val keepRevealAlive = shouldTrackReveal || latch.everTracked
    SideEffect {
        if (shouldTrackReveal) latch.everTracked = true
    }

    val revealState = if (keepRevealAlive) {
        rememberStreamingRevealState(
            text = text.text,
            active = tailFadeActive,
            revealFromStartOnMount = revealFromStart,
            reducedMotion = reducedMotion,
        )
    } else {
        null
    }
    val overlayActive = revealState?.isOverlayActive(
        text = text.text,
        active = tailFadeActive,
        reducedMotion = reducedMotion,
    ) == true

    val pillBorderColor = if (pills.isEmpty()) {
        Color.Transparent
    } else {
        val baseAlpha = if (c.isDark) 0.42f else 0.52f
        c.line.copy(alpha = if (mutedTone) baseAlpha * 0.72f else baseAlpha)
    }

    Text(
        text = text,
        modifier = modifier
            .drawStreamingFeather(
                revealState = revealState,
                overlayActive = overlayActive,
                layoutResultProvider = { layoutHolder.result },
            )
            .drawInlineCodePills(
                pills = pills,
                borderColor = pillBorderColor,
                layoutResultProvider = { layoutHolder.result },
            ),
        style = style,
        color = color,
        softWrap = softWrap,
        onTextLayout = { layoutHolder.result = it },
    )
}

private const val FRESH_FIRST_CHUNK_MAX_CHARS = 48

@Composable
internal fun MarkdownContent(
    text: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    streamingId: String? = null,
    renderDepth: Int = 0,
    textColor: Color = Color.Unspecified,
    baseTextStyle: androidx.compose.ui.text.TextStyle? = null,
    freshEntrance: Boolean = false,
) {
    val reducedMotion = rememberAnimationsOff()
    val textAtMount = remember(streamingId) { text }
    val remounted = remember(streamingId) { streamingId != null && ShownStreamingIds.has(streamingId) }
    val entranceArmedProvider = LocalConversationEntranceArmed.current
    val liveArmedAtMount = remember(streamingId) { entranceArmedProvider?.invoke() != false }

    val nodes = rememberStreamingMarkdownNodes(text = text, streaming = streaming)
    // Only treat a mount as a "from-char-0 first chunk" when the initial payload is still a tiny single block
    // (user is already inside the thread watching token 0 arrive). Entering a thread from Home after paragraphs
    // have already been generated must render all pre-existing text immediately and only animate newly appended tail tokens.
    val isFirstChunkMount = remember(streamingId) {
        textAtMount.length <= FRESH_FIRST_CHUNK_MAX_CHARS && nodes.size <= 1
    }
    val freshLiveMount = remember(streamingId) {
        !reducedMotion && !remounted && liveArmedAtMount && isFirstChunkMount &&
            (streaming || (freshEntrance && textAtMount.isNotEmpty()))
    }
    if ((streaming || freshLiveMount) && streamingId != null) {
        LaunchedEffect(streamingId) { ShownStreamingIds.mark(streamingId) }
    }

    val initialNodeCount = remember(streamingId) {
        if (textAtMount.isEmpty() || freshLiveMount) 0 else nodes.size
    }
    val streamingAnimActive = shouldAnimateStreaming(
        streaming = streaming,
        reducedMotion = reducedMotion,
        remounted = remounted,
        text = text,
        textAtMount = textAtMount,
    ) || freshLiveMount

    val body: @Composable (Modifier) -> Unit = { colModifier ->
        Column(
            modifier = colModifier,
            verticalArrangement = Arrangement.spacedBy(if (textColor != Color.Unspecified) 8.dp else 10.dp),
        ) {
            nodes.forEachIndexed { index, node ->
                key(index) {
                    val isNewBlock = index >= initialNodeCount
                    val isLastBlock = index == nodes.lastIndex
                    // Never animate non-bottom historical blocks simultaneously; only the active bottom-most block reveals live tokens.
                    val animateTail = streamingAnimActive && isLastBlock
                    StreamingBlockReveal(animate = streamingAnimActive && isNewBlock && isLastBlock) {
                        MdNodeView(
                            node = node,
                            streaming = streaming,
                            trackTail = (streaming && isLastBlock) || animateTail,
                            tailFadeActive = animateTail,
                            revealFromStart = isNewBlock && isLastBlock && animateTail,
                            reducedMotion = reducedMotion,
                            renderDepth = renderDepth,
                            textColor = textColor,
                            baseTextStyle = baseTextStyle,
                        )
                    }
                }
            }
        }
    }
    if (renderDepth == 0) {
        LazySelectionContainer(modifier) {
            body(Modifier)
        }
    } else {
        body(modifier)
    }
}

@Composable
private fun MdNodeView(
    node: MdNode,
    streaming: Boolean = false,
    trackTail: Boolean = false,
    tailFadeActive: Boolean = false,
    revealFromStart: Boolean = false,
    reducedMotion: Boolean = false,
    renderDepth: Int = 0,
    textColor: Color = Color.Unspecified,
    baseTextStyle: androidx.compose.ui.text.TextStyle? = null,
) {
    val c = Tf.colors
    val mutedTone = textColor != Color.Unspecified
    val bodyColor = if (mutedTone) textColor else c.text
    val bodyStyle = baseTextStyle ?: TrefoilType.message
    val quoteColor = if (mutedTone) bodyColor.copy(alpha = 0.84f) else c.muted
    val codeSizeSp = if (mutedTone) (LocalCodeFontSizeSp.current.toFloat() - 1f).coerceAtLeast(11f) else LocalCodeFontSizeSp.current.toFloat()
    // Wide column: prose-like nodes read at prose width, start-aligned; code and tables keep the whole column (same start edge).
    val layout = LocalConversationLayout.current
    val prose = Modifier.proseWidth(layout)
    when (node) {
        is MdNode.Code -> when {
            isMermaidLanguage(node.language) -> MermaidBlockCard(
                code = node.text,
                closed = node.closed,
                streaming = streaming,
            )
            isMarkdownCodeLanguage(node.language) && renderDepth < MAX_MARKDOWN_CODE_RENDER_DEPTH && node.text.isNotBlank() ->
                MarkdownCodeBlockCard(
                    code = node.text,
                    closed = node.closed,
                    streaming = streaming,
                    renderDepth = renderDepth,
                    trackTail = trackTail,
                    tailFadeActive = tailFadeActive,
                )
            else -> CodeBlockCard(
                code = node.text,
                rawLanguage = node.language,
                closed = node.closed,
                streaming = streaming,
                trackTail = trackTail,
                tailFadeActive = tailFadeActive,
            )
        }
        is MdNode.Heading -> {
            val size = if (mutedTone) {
                when (node.level) { 1 -> 16; 2 -> 15; 3 -> 14; else -> 14 }
            } else {
                when (node.level) { 1 -> 21; 2 -> 19; 3 -> 17; else -> 15 }
            }
            val headingText = rememberInline(node.text, (size - 2).sp, mutedTone = mutedTone)
            val headingWeight = adjustFontWeight(FontWeight.SemiBold, LocalFontWeightOffset.current)
            InlineMarkdownText(
                text = headingText,
                modifier = prose,
                style = bodyStyle.copy(fontSize = size.sp, lineHeight = (size + 7).sp, fontWeight = headingWeight),
                color = bodyColor,
                mutedTone = mutedTone,
                trackTail = trackTail,
                tailFadeActive = tailFadeActive,
                revealFromStart = revealFromStart,
                reducedMotion = reducedMotion,
            )
        }
        is MdNode.Paragraph -> InlineMarkdownText(
            text = rememberInline(node.text, codeSize = codeSizeSp.sp, mutedTone = mutedTone),
            modifier = prose,
            style = bodyStyle,
            color = bodyColor,
            mutedTone = mutedTone,
            trackTail = trackTail,
            tailFadeActive = tailFadeActive,
            revealFromStart = revealFromStart,
            reducedMotion = reducedMotion,
        )
        is MdNode.Image -> MdImage(node, prose)
        MdNode.Rule -> Box(prose.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(c.line))
        is MdNode.Quote -> {
            val barColor = c.line
            InlineMarkdownText(
                text = rememberInline(node.text, codeSize = codeSizeSp.sp, mutedTone = mutedTone),
                modifier = prose
                    .drawBehind {
                        val barWidth = 3.dp.toPx()
                        val radius = 2.dp.toPx()
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset.Zero,
                            size = Size(barWidth, size.height),
                            cornerRadius = CornerRadius(radius, radius),
                        )
                    }
                    .padding(start = 15.dp),
                style = bodyStyle,
                color = quoteColor,
                mutedTone = mutedTone,
                trackTail = trackTail,
                tailFadeActive = tailFadeActive,
                revealFromStart = revealFromStart,
                reducedMotion = reducedMotion,
            )
        }
        is MdNode.ListBlock -> {
            val initialItemCount = remember {
                if (revealFromStart && node.items.size <= 1) 0 else node.items.size
            }
            Column(prose, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                node.items.forEachIndexed { itemIndex, item ->
                    val isNewItem = itemIndex >= initialItemCount
                    val isLastItem = itemIndex == node.items.lastIndex
                    val itemAnimateTail = tailFadeActive && isLastItem
                    key(itemIndex) {
                        MdListItemRow(
                            item = item,
                            bodyStyle = bodyStyle,
                            bodyColor = bodyColor,
                            quoteColor = quoteColor,
                            codeSizeSp = codeSizeSp,
                            mutedTone = mutedTone,
                            trackTail = trackTail && isLastItem,
                            tailFadeActive = itemAnimateTail,
                            revealFromStart = isNewItem && isLastItem && itemAnimateTail,
                            reducedMotion = reducedMotion,
                        )
                    }
                }
            }
        }
        is MdNode.Table -> MdTable(node, cellTextColor = bodyColor, mutedTone = mutedTone, streaming = streaming)
    }
}

private val ListCheckboxShape = RoundedCornerShape(4.dp)

@Composable
private fun MdListItemRow(
    item: MdListItem,
    bodyStyle: androidx.compose.ui.text.TextStyle,
    bodyColor: Color,
    quoteColor: Color,
    codeSizeSp: Float,
    mutedTone: Boolean,
    trackTail: Boolean,
    tailFadeActive: Boolean,
    revealFromStart: Boolean = false,
    reducedMotion: Boolean = false,
) {
    val c = Tf.colors
    Row(Modifier.padding(start = (item.depth * 20).dp), verticalAlignment = Alignment.Top) {
        if (item.checked != null) {
            Box(
                Modifier
                    .padding(top = 4.dp, end = 8.dp)
                    .size(16.dp)
                    .clip(ListCheckboxShape)
                    .background(if (item.checked) c.accent else Color.Transparent)
                    .border(1.5.dp, if (item.checked) c.accent else c.muted, ListCheckboxShape),
                contentAlignment = Alignment.Center,
            ) {
                if (item.checked) Icon(Icons.Default.Check, null, Modifier.size(12.dp), tint = c.onAccent)
            }
        } else {
            Text(item.marker, Modifier.widthIn(min = 20.dp).padding(end = 4.dp), style = bodyStyle, color = quoteColor)
        }
        val itemColor = if (item.checked == true) quoteColor else bodyColor
        val itemText = rememberInline(item.text, codeSize = codeSizeSp.sp, mutedTone = mutedTone)
        InlineMarkdownText(
            text = itemText,
            modifier = Modifier.weight(1f),
            style = bodyStyle,
            color = itemColor,
            mutedTone = mutedTone,
            trackTail = trackTail,
            tailFadeActive = tailFadeActive,
            revealFromStart = revealFromStart,
            reducedMotion = reducedMotion,
        )
    }
}

private val MaxInlineImage = 480.dp

/** A host image loads inline through the authenticated loader; anything else (a URL, a relative path, no loader) is a label line. */
@Composable
private fun MdImage(node: MdNode.Image, modifier: Modifier) {
    val c = Tf.colors
    val ui = LocalFileDownloadUi.current
    val inlineImageRef = remember(node.destination) {
        markdownImageHostPath(node.destination)
            ?.let { path -> RemoteFileReference(path = path, fileName = path.substringAfterLast('/')) }
            ?.takeIf { it.isInlineImage() }
    }
    if (ui.imageLoader != null && inlineImageRef != null) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            InlineOrCard(inlineImageRef, Modifier.widthIn(max = MaxInlineImage))
            if (node.alt.isNotBlank()) Text(node.alt, Modifier.widthIn(max = MaxInlineImage), style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.muted)
        }
    } else {
        val uri = LocalUriHandler.current
        val prefix = tr("Image: ", "图片：")
        val label = remember(node, c, prefix) {
            val url = node.destination.trim().removeSurrounding("<", ">")
            buildAnnotatedString {
                append(prefix)
                val text = imageLabel(node.alt, node.destination)
                if (isSafeLink(url)) appendLink(url, c, { runCatching { uri.openUri(it) } }) { append(text) } else append(text)
            }
        }
        Text(label, modifier, style = TrefoilType.message.copy(fontStyle = FontStyle.Italic), color = c.muted)
    }
}

private val TableMinColumn = 64.dp
private val TableMaxColumn = 280.dp
private val TableMaxColumnWide = 520.dp
private const val TableMaxColumnWideFraction = .65f

/**
 * Widest a single table column may get, in px. Phone panes keep [TableMaxColumn]; a wide pane lets one column grow to
 * min([TableMaxColumnWide], 65% of the width the table has) so a long unbroken token is not split mid-word.
 * Many columns still shrink or scroll through [tableColumnWidths]; only this per-column cap moves.
 */
internal fun tableMaxColumnPx(wide: Boolean, availablePx: Int, density: Float): Int {
    val narrow = (TableMaxColumn.value * density).roundToInt()
    if (!wide || availablePx == Constraints.Infinity) return narrow
    return minOf((TableMaxColumnWide.value * density).roundToInt(), (availablePx * TableMaxColumnWideFraction).toInt())
}

/**
 * Draws a [width]-wide fade to [color] at each end of the scrolling viewport that can still scroll towards that end.
 * Apply it OUTSIDE the scrolling modifier so the fade sits on the viewport edge, not on the scrolled content.
 */
internal fun Modifier.scrollEdgeFades(state: ScrollState, color: Color, width: Dp): Modifier = drawWithCache {
    val w = width.toPx().coerceAtMost(size.width / 2f)
    if (w <= 0f) {
        return@drawWithCache onDrawWithContent { drawContent() }
    }
    val leftBrush = Brush.horizontalGradient(listOf(color, Color.Transparent), startX = 0f, endX = w)
    val rightBrush = Brush.horizontalGradient(listOf(Color.Transparent, color), startX = size.width - w, endX = size.width)
    val fadeSize = Size(w, size.height)
    val rightTopLeft = Offset(size.width - w, 0f)
    onDrawWithContent {
        drawContent()
        if (state.canScrollBackward) drawRect(leftBrush, size = fadeSize)
        if (state.canScrollForward) drawRect(rightBrush, topLeft = rightTopLeft, size = fadeSize)
    }
}

@Composable
private fun MarkdownCodeBlockCard(
    code: String,
    closed: Boolean,
    streaming: Boolean,
    renderDepth: Int,
    trackTail: Boolean,
    tailFadeActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val clipboard = LocalClipboardManager.current
    val plan = rememberCodeCollapsePlan(code, streaming = streaming)
    val canPreview = !streaming || closed
    val isDesktop = LocalDesktopWindowChrome.current != null
    var previewMode by if (isDesktop) remember { mutableStateOf(false) } else rememberSaveable { mutableStateOf(false) }
    var sourceExpanded by if (isDesktop) remember { mutableStateOf(false) } else rememberSaveable { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    val showPreview = canPreview && previewMode

    if (copied) {
        LaunchedEffect(Unit) {
            delay(1_500L)
            copied = false
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.s2.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "MARKDOWN",
                        style = TrefoilType.mono.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        color = c.blue,
                        maxLines = 1,
                        modifier = Modifier
                            .background(c.s2, RoundedCornerShape(6.dp))
                            .border(1.dp, c.line, RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                    val lineLabel = if (plan.totalLines == 1) tr("1 line", "1 行") else tr("${plan.totalLines} lines", "${plan.totalLines} 行")
                    Text(
                        text = lineLabel,
                        style = TrefoilType.mono.copy(fontSize = 11.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                MarkdownCodeModeToggle(
                    showPreview = showPreview,
                    previewEnabled = canPreview,
                    onSelectSource = { previewMode = false },
                    onSelectPreview = { if (canPreview) previewMode = true },
                )

                CodeHeaderActionButton(
                    icon = if (copied) TfIcons.Check else Icons.Default.ContentCopy,
                    label = if (copied) tr("Copied", "已复制") else tr("Copy", "复制"),
                    selected = copied,
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    },
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            AnimatedContent(
                targetState = showPreview,
                transitionSpec = {
                    if (animationsOff) {
                        EnterTransition.None togetherWith ExitTransition.None using null
                    } else {
                        fadeIn(tween(180, easing = ComposerEmphasizedDecelerate)) togetherWith
                            fadeOut(tween(120))
                    }
                },
                label = "markdown-code-preview-mode",
            ) { preview ->
                if (preview) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                        MarkdownContent(
                            text = code,
                            streaming = false,
                            renderDepth = renderDepth + 1,
                        )
                    }
                } else {
                    Column(Modifier.fillMaxWidth()) {
                        CodeBlockBody(
                            code = code,
                            language = "markdown",
                            plan = plan,
                            expanded = sourceExpanded,
                            onToggleExpanded = { sourceExpanded = !sourceExpanded },
                            wrapLines = false,
                            highlightEnabled = shouldHighlightCodeBlock(streaming = streaming, closed = closed),
                            trackTail = trackTail,
                            tailFadeActive = tailFadeActive,
                            animateExpand = !streaming,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownCodeModeToggle(
    showPreview: Boolean,
    previewEnabled: Boolean,
    onSelectSource: () -> Unit,
    onSelectPreview: () -> Unit,
) {
    val c = Tf.colors
    val outerShape = RoundedCornerShape(7.dp)
    Row(
        modifier = Modifier
            .clip(outerShape)
            .background(c.s2)
            .border(1.dp, c.line, outerShape)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarkdownSegmentItem(
            label = tr("Source", "源码"),
            selected = !showPreview,
            enabled = true,
            onClick = onSelectSource,
        )
        MarkdownSegmentItem(
            label = tr("Preview", "预览"),
            selected = showPreview,
            enabled = previewEnabled,
            onClick = onSelectPreview,
        )
    }
}

@Composable
private fun MarkdownSegmentItem(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val shape = RoundedCornerShape(5.dp)
    val targetBg = if (selected) c.s3 else Color.Transparent
    val targetFg = when {
        !enabled -> c.muted.copy(alpha = 0.45f)
        selected -> c.text
        else -> c.muted
    }
    val stateLatch = remember { object { var prevSelected = selected; var prevEnabled = enabled; var changed = false } }
    if (stateLatch.prevSelected != selected || stateLatch.prevEnabled != enabled) {
        stateLatch.changed = true
        stateLatch.prevSelected = selected
        stateLatch.prevEnabled = enabled
    }
    val bg: Color
    val fg: Color
    if (!animationsOff && stateLatch.changed) {
        val colorSpec = tween<Color>(durationMillis = 160, easing = ComposerEmphasizedDecelerate)
        bg = animateColorAsState(
            targetValue = targetBg,
            animationSpec = colorSpec,
            label = "md-segment-bg",
        ).value
        fg = animateColorAsState(
            targetValue = targetFg,
            animationSpec = colorSpec,
            label = "md-segment-fg",
        ).value
    } else {
        bg = targetBg
        fg = targetFg
    }
    Text(
        text = label,
        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal),
        color = fg,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .then(if (enabled) Modifier.handPointer().clickable(role = Role.Tab, onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private const val TABLE_SKIP_MIN_INTRINSIC_CELLS = 60
private const val TABLE_COLLAPSE_THRESHOLD = 14
private const val TABLE_COLLAPSED_ROWS = 12
private const val TABLE_BATCH_EXPAND_THRESHOLD = 60
private const val TABLE_BATCH_EXPAND_STEP = 50
private val TableOuterShape = RoundedCornerShape(10.dp)

private class TableAvailableWidthHolder {
    var available: Int = Constraints.Infinity
}

private class TableMeasureCache {
    var lastAvailable: Int = -1
    var naturalWidths: IntArray? = null
    var widths: IntArray? = null
    var heights: IntArray? = null
    var rowCount: Int = 0
    var lastRows: List<List<String>> = emptyList()
    var measuredStreaming: Boolean = false
}

@Composable
private fun MdTableCell(
    raw: String,
    header: Boolean,
    stripedRow: Boolean,
    align: MdAlign,
    lastCol: Boolean,
    lastRow: Boolean,
    cellStyle: androidx.compose.ui.text.TextStyle,
    resolvedCellColor: Color,
    mutedTone: Boolean,
) {
    val c = Tf.colors
    val rowBorderColor = c.line.copy(alpha = 0.72f)
    val colBorderColor = c.line.copy(alpha = 0.45f)
    val cellBg = when {
        header -> c.s2.copy(alpha = 0.85f)
        stripedRow -> c.s2.copy(alpha = 0.24f)
        else -> Color.Transparent
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(cellBg)
            .drawWithCache {
                val t = 0.75.dp.toPx().coerceAtLeast(1f)
                val rightOffset = Offset(size.width - t, 0f)
                val rightSize = Size(t, size.height)
                val bottomOffset = Offset(0f, size.height - t)
                val bottomSize = Size(size.width, t)
                onDrawBehind {
                    if (!lastCol) drawRect(colBorderColor, rightOffset, rightSize)
                    if (!lastRow) drawRect(rowBorderColor, bottomOffset, bottomSize)
                }
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        InlineMarkdownText(
            text = rememberInline(raw, 12.5.sp, if (header) c.s3 else c.s2, mutedTone = mutedTone),
            modifier = Modifier.fillMaxWidth(),
            style = cellStyle.copy(
                fontWeight = if (header) adjustFontWeight(FontWeight.SemiBold, LocalFontWeightOffset.current) else cellStyle.fontWeight,
                textAlign = when (align) {
                    MdAlign.Start -> TextAlign.Start
                    MdAlign.Center -> TextAlign.Center
                    MdAlign.End -> TextAlign.End
                },
            ),
            color = resolvedCellColor,
            mutedTone = mutedTone,
        )
    }
}

@Composable
private fun MdTable(
    table: MdNode.Table,
    cellTextColor: Color = Color.Unspecified,
    mutedTone: Boolean = false,
    streaming: Boolean = false,
) {
    val c = Tf.colors
    val resolvedCellColor = if (cellTextColor != Color.Unspecified) cellTextColor else c.text
    val clipboard = LocalClipboardManager.current
    val cols = table.header.size
    if (cols == 0) return
    val shape = TableOuterShape
    val cellStyle = TrefoilType.message.copy(fontSize = 13.5.sp, lineHeight = 19.sp)
    val firstRow = table.rows.firstOrNull()
    val firstRowDigest = remember(firstRow) { firstRow?.joinToString("\u0000").orEmpty() }
    // Exclude table.rows.size so streaming new rows never resets the user's expanded state or column cache.
    val tableKey = remember(table.header, cols, firstRowDigest) {
        "${table.header.joinToString("\u0000")}:$cols:${firstRowDigest.hashCode()}"
    }
    // While streaming, lock height smoothly at TABLE_COLLAPSED_ROWS starting on row 13 instead of
    // growing to 14 rows and collapsing back to 12 on row 15 (zero ~70dp height snap-back).
    var collapsedDuringStream by rememberSaveable(tableKey) { mutableStateOf(false) }
    SideEffect {
        if (streaming && table.rows.size > TABLE_COLLAPSED_ROWS && !collapsedDuringStream) {
            collapsedDuringStream = true
        }
    }
    val shouldCollapse = if (streaming || collapsedDuringStream) {
        table.rows.size > TABLE_COLLAPSED_ROWS
    } else {
        table.rows.size > TABLE_COLLAPSE_THRESHOLD
    }
    var visibleRowLimit by rememberSaveable(tableKey) { mutableIntStateOf(TABLE_COLLAPSED_ROWS) }
    val visibleDataRowCount = if (!shouldCollapse) {
        table.rows.size
    } else {
        minOf(table.rows.size, visibleRowLimit)
    }
    val hiddenRowCount = (table.rows.size - visibleDataRowCount).coerceAtLeast(0)
    val isPartiallyOrFullyExpanded = shouldCollapse && visibleDataRowCount > TABLE_COLLAPSED_ROWS
    val isFullyExpanded = shouldCollapse && hiddenRowCount == 0
    val isCollapsed = shouldCollapse && hiddenRowCount > 0
    val rowCount = visibleDataRowCount + 1
    val wide = LocalConversationLayout.current.wide
    val animationsOff = rememberAnimationsOff()
    var copiedKind by remember(tableKey) { mutableStateOf<String?>(null) }

    if (copiedKind != null) {
        LaunchedEffect(copiedKind) {
            delay(1_500L)
            copiedKind = null
        }
    }

    val compactHeader = !wide && platformScreenWidthDp() < 360
    val currentDensity = LocalDensity.current
    val codeFont = LocalCodeFontFamily.current
    val codeFontSizeSp = LocalCodeFontSizeSp.current
    val widthHolder = remember { TableAvailableWidthHolder() }
    // Stable key across streaming -> settled prevents discarding measured column widths on turn end.
    val measureCache = remember(tableKey, cols, wide, currentDensity, codeFont, codeFontSizeSp) { TableMeasureCache() }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.s1.copy(alpha = 0.32f))
            .border(1.dp, c.line, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.s2.copy(alpha = 0.58f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = tr("Table", "表格"),
                    style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = c.text,
                    maxLines = 1,
                )
                Text(
                    text = tr("${table.rows.size}×$cols", "${table.rows.size}行×${cols}列"),
                    style = TrefoilType.mono.copy(fontSize = 11.sp),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CodeHeaderActionButton(
                icon = if (copiedKind == "aligned") TfIcons.Check else Icons.Default.ContentCopy,
                label = if (compactHeader) tr("Text", "文本") else tr("Aligned", "对齐文本"),
                selected = copiedKind == "aligned",
                onClick = {
                    clipboard.setText(AnnotatedString(formatMarkdownTableAsAlignedText(table)))
                    copiedKind = "aligned"
                },
            )
            CodeHeaderActionButton(
                icon = if (copiedKind == "gfm") TfIcons.Check else Icons.Default.ContentCopy,
                label = if (compactHeader) "MD" else "Markdown",
                selected = copiedKind == "gfm",
                onClick = {
                    clipboard.setText(AnnotatedString(formatMarkdownTableAsGfm(table)))
                    copiedKind = "gfm"
                },
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        // Capture available pixel width before horizontalScroll replaces maxWidth with Constraints.Infinity.
        Box(
            Modifier
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    widthHolder.available = constraints.maxWidth
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) {
                        placeable.placeRelative(0, 0)
                    }
                }
                .horizontalScroll(rememberScrollState()),
        ) {
            Layout(content = {
                for (r in 0 until rowCount) key(r) {
                    for (col in 0 until cols) {
                        val header = r == 0
                        val raw = if (header) table.header[col] else table.rows[r - 1][col]
                        val align = table.align.getOrElse(col) { MdAlign.Start }
                        MdTableCell(
                            raw = raw,
                            header = header,
                            stripedRow = !header && r % 2 == 0,
                            align = align,
                            lastCol = col == cols - 1,
                            lastRow = r == rowCount - 1,
                            cellStyle = cellStyle,
                            resolvedCellColor = resolvedCellColor,
                            mutedTone = mutedTone,
                        )
                    }
                }
            }) { measurables, layoutConstraints ->
                val available = if (layoutConstraints.hasBoundedWidth) layoutConstraints.maxWidth else widthHolder.available
                val availableChanged = measureCache.lastAvailable != available
                val prevNatural = measureCache.naturalWidths
                val prevWidths = measureCache.widths
                val prevHeights = measureCache.heights
                val prevRowCount = measureCache.rowCount
                val prevRows = measureCache.lastRows
                val canIncremental = streaming &&
                    !availableChanged &&
                    measureCache.measuredStreaming &&
                    prevNatural != null &&
                    prevWidths != null &&
                    prevHeights != null &&
                    prevNatural.size == cols &&
                    prevWidths.size == cols &&
                    prevRowCount > 0 &&
                    rowCount >= prevRowCount

                val widths: IntArray
                val heights: IntArray
                if (canIncremental) {
                    var dirtyStartRow = prevRowCount
                    val checkCount = minOf(prevRows.size, visibleDataRowCount)
                    for (i in 0 until checkCount) {
                        if (prevRows[i] !== table.rows[i] && prevRows[i] != table.rows[i]) {
                            dirtyStartRow = i + 1
                            break
                        }
                    }
                    if (dirtyStartRow >= rowCount && prevRowCount == rowCount) {
                        widths = prevWidths!!
                        heights = prevHeights!!
                    } else {
                        val minW = TableMinColumn.roundToPx()
                        val maxW = tableMaxColumnPx(wide, available, density).coerceAtLeast(minW)
                        val updatedNatural = prevNatural!!.copyOf()
                        var naturalChanged = false
                        for (col in 0 until cols) {
                            var colMax = updatedNatural[col]
                            for (r in dirtyStartRow until rowCount) {
                                val w = measurables[r * cols + col].maxIntrinsicWidth(Int.MAX_VALUE).coerceIn(minW, maxW)
                                if (w > colMax) colMax = w
                            }
                            if (colMax > updatedNatural[col]) {
                                updatedNatural[col] = colMax
                                naturalChanged = true
                            }
                        }
                        val fitted = if (!naturalChanged) {
                            prevWidths!!
                        } else if (available == Constraints.Infinity || updatedNatural.sum() <= available) {
                            expandTableColumnWidthsToFill(updatedNatural, available)
                        } else {
                            // Streaming tables always skip expensive per-cell minIntrinsicWidth scans.
                            val tightest = IntArray(cols) { col -> minW.coerceAtMost(updatedNatural[col]) }
                            tableColumnWidths(updatedNatural, tightest, available)
                        }
                        val widthsChanged = naturalChanged && !fitted.contentEquals(prevWidths!!)
                        val updatedHeights = if (!widthsChanged && prevHeights!!.size >= dirtyStartRow) {
                            IntArray(rowCount) { r ->
                                if (r < dirtyStartRow) prevHeights[r]
                                else (0 until cols).maxOf { col -> measurables[r * cols + col].maxIntrinsicHeight(fitted[col]) }
                            }
                        } else if (widthsChanged) {
                            IntArray(rowCount) { r ->
                                (0 until cols).maxOf { col -> measurables[r * cols + col].maxIntrinsicHeight(fitted[col]) }
                            }
                        } else {
                            IntArray(rowCount) { r ->
                                if (r < prevHeights!!.size) prevHeights[r]
                                else (0 until cols).maxOf { col -> measurables[r * cols + col].maxIntrinsicHeight(fitted[col]) }
                            }
                        }
                        measureCache.lastAvailable = available
                        measureCache.naturalWidths = updatedNatural
                        measureCache.widths = fitted
                        measureCache.heights = updatedHeights
                        measureCache.rowCount = rowCount
                        measureCache.lastRows = if (isCollapsed) table.rows.take(visibleDataRowCount) else table.rows
                        measureCache.measuredStreaming = true
                        widths = fitted
                        heights = updatedHeights
                    }
                } else if (!streaming && !availableChanged && prevWidths != null && prevHeights != null && prevWidths.size == cols && prevRowCount == rowCount &&
                    prevRows.size == visibleDataRowCount &&
                    (0 until visibleDataRowCount).all { i -> prevRows[i] === table.rows[i] || prevRows[i] == table.rows[i] }
                ) {
                    // Reuse cached streaming column widths & row heights when streaming settles with identical rows.
                    measureCache.measuredStreaming = false
                    widths = prevWidths
                    heights = prevHeights
                } else {
                    val minW = TableMinColumn.roundToPx()
                    val maxW = tableMaxColumnPx(wide, available, density).coerceAtLeast(minW)
                    val natural = IntArray(cols) { col ->
                        (0 until rowCount).maxOf { r -> measurables[r * cols + col].maxIntrinsicWidth(Int.MAX_VALUE) }.coerceIn(minW, maxW)
                    }
                    val fitted = if (available == Constraints.Infinity || natural.sum() <= available) {
                        expandTableColumnWidthsToFill(natural, available)
                    } else {
                        // Streaming tables always skip minIntrinsicWidth scans; large settled tables skip past threshold.
                        val tightest = if (streaming || rowCount * cols > TABLE_SKIP_MIN_INTRINSIC_CELLS) {
                            IntArray(cols) { col -> minW.coerceAtMost(natural[col]) }
                        } else {
                            IntArray(cols) { col ->
                                (0 until rowCount).maxOf { r -> measurables[r * cols + col].minIntrinsicWidth(Int.MAX_VALUE) }.coerceIn(minW, natural[col])
                            }
                        }
                        tableColumnWidths(natural, tightest, available)
                    }
                    val measuredHeights = IntArray(rowCount) { r ->
                        (0 until cols).maxOf { col -> measurables[r * cols + col].maxIntrinsicHeight(fitted[col]) }
                    }
                    measureCache.lastAvailable = available
                    measureCache.naturalWidths = natural
                    measureCache.widths = fitted
                    measureCache.heights = measuredHeights
                    measureCache.rowCount = rowCount
                    measureCache.lastRows = if (isCollapsed) table.rows.take(visibleDataRowCount) else table.rows
                    measureCache.measuredStreaming = streaming
                    widths = fitted
                    heights = measuredHeights
                }
                val placeables = measurables.mapIndexed { index, m -> m.measure(Constraints.fixed(widths[index % cols], heights[index / cols])) }
                layout(widths.sum(), heights.sum()) {
                    var y = 0
                    for (r in 0 until rowCount) {
                        var x = 0
                        for (col in 0 until cols) { placeables[r * cols + col].placeRelative(x, y); x += widths[col] }
                        y += heights[r]
                    }
                }
            }
        }
        if (shouldCollapse) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            val chevronRotation = animateFloatAsState(
                targetValue = if (isFullyExpanded) 180f else 0f,
                animationSpec = tween(durationMillis = if (animationsOff) 0 else 180, easing = ComposerEmphasizedDecelerate),
                label = "table-collapse-chevron",
            )
            val useBatchExpand = table.rows.size > TABLE_BATCH_EXPAND_THRESHOLD && hiddenRowCount > TABLE_BATCH_EXPAND_STEP
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
                    .background(c.s2.copy(alpha = 0.4f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .handPointer()
                        .clickable(role = Role.Button) {
                            visibleRowLimit = when {
                                isFullyExpanded -> TABLE_COLLAPSED_ROWS
                                useBatchExpand -> visibleDataRowCount + TABLE_BATCH_EXPAND_STEP
                                else -> Int.MAX_VALUE
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val toggleText = when {
                        isFullyExpanded -> tr("Collapse table", "收起表格")
                        useBatchExpand -> tr("Show $TABLE_BATCH_EXPAND_STEP more ($hiddenRowCount left)", "再展开 $TABLE_BATCH_EXPAND_STEP 行（剩余 $hiddenRowCount 行）")
                        else -> tr("Show $hiddenRowCount more rows", "展开剩余 $hiddenRowCount 行")
                    }
                    Text(toggleText, style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.accent)
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = TfIcons.ChevronDown,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp).graphicsLayer { rotationZ = chevronRotation.value },
                        tint = c.accent,
                    )
                }
                if (useBatchExpand) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr("Show all", "展开全部"),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .handPointer()
                            .clickable(role = Role.Button) { visibleRowLimit = Int.MAX_VALUE }
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                if (isPartiallyOrFullyExpanded && !isFullyExpanded) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = tr("Collapse", "收起"),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .handPointer()
                            .clickable(role = Role.Button) { visibleRowLimit = TABLE_COLLAPSED_ROWS }
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

/**
 * Expands [widths] proportionally to fill [available] when a table is narrower than its card,
 * eliminating dead right-hand void while keeping wider text columns roomy and compact columns tidy.
 */
internal fun expandTableColumnWidthsToFill(widths: IntArray, available: Int): IntArray {
    if (widths.isEmpty() || available <= 0 || available == Constraints.Infinity) return widths
    val total = widths.sum()
    if (total <= 0 || total >= available) return widths
    val extra = available - total
    val expanded = IntArray(widths.size) { col ->
        widths[col] + ((extra.toLong() * widths[col]) / total).toInt()
    }
    val remainder = available - expanded.sum()
    if (remainder != 0) {
        val widest = widths.indices.maxBy { widths[it] }
        expanded[widest] += remainder
    }
    return expanded
}

/**
 * Auto table layout: natural widths when they fit; otherwise columns give up their slack in proportion,
 * wrapping text, down to their longest word. Only a table that can't fit even then scrolls sideways.
 */
internal fun tableColumnWidths(natural: IntArray, tightest: IntArray, available: Int): IntArray {
    val naturalSum = natural.sum(); val tightSum = tightest.sum()
    if (available == Constraints.Infinity || naturalSum <= available) return natural
    if (tightSum >= available) return tightest
    val ratio = (available - tightSum).toDouble() / (naturalSum - tightSum)
    val widths = IntArray(natural.size) { tightest[it] + ((natural[it] - tightest[it]) * ratio).toInt() }
    widths[widths.indices.maxBy { natural[it] - tightest[it] }] += available - widths.sum()
    return widths
}
