package com.tajchert.trefoil.ui.files

import com.tajchert.trefoil.core.model.WorkspaceFileKind

/** 超过该字符数禁用复制，避免剪贴板事务过大导致异常（`TransactionTooLargeException`）。 */
internal const val FILES_COPY_MAX_CHARS = 150_000

/** 超过该字符数的 Markdown 强制以源码展示，避免主线程一次性排版卡顿。 */
internal const val FILES_MARKDOWN_MAX_CHARS = 200_000

/** 单行源码超过该长度时切片为多行展示，防止压缩后的单行文件生成超大 Text 节点。 */
internal const val FILES_LINE_MAX_CHARS = 4_000

internal fun canCopyContents(contents: String): Boolean = contents.length <= FILES_COPY_MAX_CHARS

/** 判断 [kind] 是否因体积过大而只能以源码形式展示。 */
internal fun forcedSource(kind: WorkspaceFileKind, contents: String): Boolean =
    kind == WorkspaceFileKind.Markdown && contents.length > FILES_MARKDOWN_MAX_CHARS

/** 一行展示的源码：[number] 为从 1 开始的源行号，被切片的续行为 null。 */
internal data class CodeRow(val number: Int?, val text: String)

/** 将 [contents] 拆分为展示行；超长行按 [FILES_LINE_MAX_CHARS] 切分到不带行号的续行。 */
internal fun codeRows(contents: String): List<CodeRow> {
    val rows = ArrayList<CodeRow>()
    var number = 0
    var start = 0
    while (start <= contents.length) {
        val end = contents.indexOf('\n', start).let { if (it < 0) contents.length else it }
        number++
        var from = start
        var first = true
        do {
            val to = minOf(end, from + FILES_LINE_MAX_CHARS)
            rows += CodeRow(if (first) number else null, contents.substring(from, to))
            first = false
            from = to
        } while (from < end)
        start = end + 1
    }
    return rows
}
