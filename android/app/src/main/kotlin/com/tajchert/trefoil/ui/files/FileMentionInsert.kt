package com.tajchert.trefoil.ui.files

import com.tajchert.trefoil.ui.joinComposerText
import com.tajchert.trefoil.ui.splitComposerText

/**
 * 文件浏览器请求向输入框草稿插入的引用，绑定到特定机器的特定对话。
 * 输入框只在该对话处于当前展示状态时消费一次，避免串入其他对话草稿。
 */
internal data class FileMentionInsert(val environmentId: String, val threadId: String, val mention: String)

/**
 * 在 [text] 的正文末尾追加 [mention]（`@"path"`，见 `workspaceFileMention`），若已存在则不重复添加；
 * 超出 [maxLength] 时返回 null。
 */
internal fun addFileMention(text: String, mention: String, maxLength: Int): String? {
    val parts = splitComposerText(text)
    val words = parts.words
    if (hasMentionToken(words, mention)) return text
    val glue = if (words.isEmpty() || words.last().isWhitespace()) "" else " "
    val next = joinComposerText(words + glue + mention + " ", parts.citations, parts.references)
    return if (next.length > maxLength) null else next
}

/** 判断 [mention] 是否已作为独立的空白分隔 token 出现在 [words] 中。 */
private fun hasMentionToken(words: String, mention: String): Boolean {
    var from = 0
    while (true) {
        val at = words.indexOf(mention, from)
        if (at < 0) return false
        val before = at == 0 || words[at - 1].isWhitespace()
        val end = at + mention.length
        val after = end == words.length || words[end].isWhitespace()
        if (before && after) return true
        from = at + 1
    }
}
