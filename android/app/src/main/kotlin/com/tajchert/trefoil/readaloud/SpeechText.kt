package com.tajchert.trefoil.readaloud

import java.util.Locale

/**
 * Turns an assistant message's markdown into plain text a speech engine can read, and splits it into chunks the engine accepts.
 * Independent of the on-screen markdown parser on purpose: speech needs a different cut (code is skipped, links read as their
 * label, URLs never spelled out). Pure Kotlin and allocation-light; the text never leaves the device.
 */
object SpeechText {
    /** Spoken once in place of a fenced code block; code read aloud is noise. */
    const val CODE_BLOCK_NOTICE = "Code block omitted."
    const val CODE_BLOCK_NOTICE_ZH = "已省略代码块。"

    private val fence = Regex("^\\s{0,3}(`{3,}|~{3,})")
    private val heading = Regex("^\\s{0,3}#{1,6}\\s+(.*?)\\s*#*\\s*$")
    private val listMarker = Regex("^\\s*(?:[-*+]|\\d{1,9}[.)])\\s+(?:\\[[ xX]]\\s+)?")
    private val quote = Regex("^\\s*(?:>\\s?)+")
    private val rule = Regex("^\\s{0,3}([-*_])(\\s*\\1){2,}\\s*$")
    private val tableSeparator = Regex("^\\s*\\|?\\s*:?-{1,}:?\\s*(\\|\\s*:?-{1,}:?\\s*)*\\|?\\s*$")
    private val image = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val link = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val refLink = Regex("\\[([^\\]]+)]\\[[^\\]]*]")
    private val autolink = Regex("<(https?://[^>\\s]+)>")
    private val bareUrl = Regex("https?://[^\\s)>\\]]+")
    private val htmlTag = Regex("</?[A-Za-z][^>]*>")
    private val inlineCode = Regex("`+([^`]+)`+")
    private val bold = Regex("(\\*\\*|__)(?=\\S)(.+?)(?<=\\S)\\1")
    private val italicStar = Regex("\\*(?=\\S)([^*]+?)(?<=\\S)\\*")
    // Avoid `(?U)`: Android ICU regex does not support the Java UNICODE_CHARACTER_CLASS flag.
    private val italicUnderscore = Regex("(?<![\\p{L}\\p{N}_])_(?=\\S)([^_]+?)(?<=\\S)_(?![\\p{L}\\p{N}_])")
    private val strike = Regex("~~(?=\\S)(.+?)(?<=\\S)~~")
    private val spaces = Regex("[ \\t]+")
    // Latin sentence endings require trailing whitespace so abbreviations/decimals stay intact;
    // CJK sentence endings can break directly even without spaces.
    private val sentenceEnd = Regex("(?:(?<=[.!?…])\\s+|(?<=[。！？；])\\s*)")

    /** True when CJK Unified Ideographs make up a meaningful share of letters/digits in [text]. */
    fun isPrimarilyChinese(text: String): Boolean {
        var cjk = 0
        var other = 0
        for (ch in text) {
            when {
                isCjkIdeograph(ch) -> cjk++
                ch.isLetterOrDigit() -> other++
            }
        }
        return cjk > 0 && cjk * 3 >= (cjk + other)
    }

    private fun isCjkIdeograph(ch: Char): Boolean {
        val code = ch.code
        return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xF900..0xFAFF
    }

    fun defaultCodeBlockNotice(locale: Locale = Locale.getDefault()): String =
        if (locale.language.equals("zh", ignoreCase = true)) CODE_BLOCK_NOTICE_ZH else CODE_BLOCK_NOTICE

    /** Plain speakable text; paragraphs are separated by a blank line. Empty when nothing speakable remains. */
    fun toSpeech(markdown: String, codeBlockNotice: String? = null): String {
        val chineseText = isPrimarilyChinese(markdown)
        val notice = codeBlockNotice ?: if (chineseText) CODE_BLOCK_NOTICE_ZH else CODE_BLOCK_NOTICE
        val linkWord = if (chineseText) "链接" else "link"
        val paragraphs = ArrayList<String>()
        val current = ArrayList<String>()
        fun flush() { if (current.isNotEmpty()) { paragraphs += current.joinToString(" "); current.clear() } }
        var fenceMarker: String? = null
        for (raw in markdown.lineSequence()) {
            val open = fenceMarker
            if (open != null) {
                // The block ends at a fence of the same kind that is at least as long.
                val close = fence.find(raw)?.groupValues?.get(1)
                if (close != null && close[0] == open[0] && close.length >= open.length && raw.trim().length == close.length) fenceMarker = null
                continue
            }
            val opening = fence.find(raw)?.groupValues?.get(1)
            if (opening != null) { flush(); paragraphs += notice; fenceMarker = opening; continue }
            if (raw.isBlank()) { flush(); continue }
            if (rule.matches(raw) || tableSeparator.matches(raw) && raw.contains('-') && raw.contains('|')) { flush(); continue }
            var line = raw
            val head = heading.find(line)
            var closeSentence = false
            if (head != null) { line = head.groupValues[1]; closeSentence = true }
            else {
                line = line.replace(quote, "")
                if (listMarker.containsMatchIn(line)) { line = line.replace(listMarker, ""); closeSentence = true }
                if (line.trimStart().startsWith("|")) { line = tableRow(line); closeSentence = true }
            }
            line = inline(line, linkWord).trim()
            if (line.isEmpty()) continue
            if (closeSentence) { flush(); line = endSentence(line, chineseText) }
            current += line
            if (closeSentence) flush()
        }
        flush()
        return paragraphs.joinToString("\n\n") { it.replace(spaces, " ").trim() }.trim()
    }

    private fun tableRow(line: String): String =
        line.trim().trim('|').split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")

    private fun inline(text: String, linkWord: String): String {
        var s = text
        s = image.replace(s) { it.groupValues[1] }
        s = link.replace(s) { it.groupValues[1] }
        s = refLink.replace(s) { it.groupValues[1] }
        s = autolink.replace(s, linkWord)
        s = bareUrl.replace(s, linkWord)
        s = htmlTag.replace(s, "")
        s = inlineCode.replace(s) { it.groupValues[1] }
        s = bold.replace(s) { it.groupValues[2] }
        s = italicStar.replace(s) { it.groupValues[1] }
        s = italicUnderscore.replace(s) { it.groupValues[1] }
        s = strike.replace(s) { it.groupValues[1] }
        return s.replace("\\", "")
    }

    private fun endSentence(line: String, chinese: Boolean): String {
        val last = line.last()
        if (last in ".!?…:;,。！？；：，、") return line
        return if (chinese) "$line。" else "$line."
    }

    /**
     * Splits [speech] into pieces of at most [maxChars] (the engine's `getMaxSpeechInputLength`), at paragraph, then sentence, then
     * word/clause boundaries, so a long answer is spoken as a queue instead of being refused whole.
     */
    fun chunks(speech: String, maxChars: Int): List<String> {
        val limit = maxChars.coerceAtLeast(40)
        val out = ArrayList<String>()
        val buffer = StringBuilder()
        fun flush() { if (buffer.isNotBlank()) out += buffer.toString().trim(); buffer.setLength(0) }
        fun add(piece: String) {
            if (buffer.isNotEmpty() && buffer.length + 1 + piece.length > limit) flush()
            if (buffer.isNotEmpty()) buffer.append(' ')
            buffer.append(piece)
        }
        for (paragraph in speech.split("\n\n")) {
            val trimmed = paragraph.trim()
            if (trimmed.isEmpty()) continue
            for (sentence in trimmed.split(sentenceEnd)) {
                if (sentence.isBlank()) continue
                if (sentence.length <= limit) { add(sentence); continue }
                flush()
                var rest = sentence.trim()
                while (rest.length > limit) {
                    val cut = findBreakIndex(rest, limit)
                    out += rest.substring(0, cut).trim()
                    rest = rest.substring(cut).trim()
                }
                if (rest.isNotEmpty()) add(rest)
            }
            // A paragraph break is a longer pause: end the chunk there when it is already sizeable.
            if (buffer.length > limit / 2) flush()
        }
        flush()
        return out.filter { it.isNotBlank() }
    }

    private fun findBreakIndex(text: String, limit: Int): Int {
        val minCut = limit / 2
        for (i in limit downTo minCut + 1) {
            val ch = text[i - 1]
            if (ch == ' ') return i - 1
            if (ch == '，' || ch == '、' || ch == '；' || ch == '：' || ch == ',') return i
        }
        return limit
    }
}
