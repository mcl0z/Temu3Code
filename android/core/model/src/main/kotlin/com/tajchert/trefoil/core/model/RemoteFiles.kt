/* File-link position and candidate rules adapted from T3 Code shared/markdownLinks.ts (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

/** Host paths are resolved only by the authenticated environment's asset service. */
data class RemoteFileReference(
    val path: String? = null,
    val attachmentId: String? = null,
    val fileName: String,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    val toolOutputItemId: String? = null,
    val toolOutputIndex: Int? = null,
    val revision: String? = null,
    /** Origin of an inherited tool item; selection guards still use the visible thread. */
    val sourceThreadId: String? = null,
    /** [path] is a file of the thread's workspace (asset `workspace-file`, path up to 4096) rather than a `media-file` (up to 1024). */
    val workspaceFile: Boolean = false,
) {
    val identity: String get() = when {
        toolOutputItemId != null -> "tool-output:${identityPart(sourceThreadId)}:${identityPart(toolOutputItemId)}:$toolOutputIndex:${identityPart(revision)}"
        attachmentId != null -> "attachment:$attachmentId"
        sourceThreadId != null || revision != null -> "path:${identityPart(sourceThreadId)}:${identityPart(path)}:${identityPart(revision)}"
        else -> "path:$path"
    }
    override fun toString() = "RemoteFileReference(content=***)"
}
private fun identityPart(value: String?): String = "${value.orEmpty().length}:${value.orEmpty()}"
data class FileDownloadProgress(val bytesDownloaded: Long, val totalBytes: Long?)
data class DownloadedFile(val fileName: String, val mimeType: String, val sizeBytes: Long)

/** Conservative file-shaped absolute paths: directories and shortened or executable expressions fail. */
internal fun absoluteFile(value: String): String? {
    val path = value.trim().replace(trailingLineColRegex, "")
    if (path.length !in 2..1024 || !path.startsWith('/') || path.startsWith("//") || path.endsWith('/')) return null
    if (path.any { it.isISOControl() || it in "`$*?<>|;{}\\\"" }) return null
    if (path.split('/').any { it in ambiguousPathSegments }) return null
    val name = path.substringAfterLast('/')
    if (!fileExtensionRegex.matches(name) && name !in extensionlessFiles) return null
    return path
}
private val trailingLineColRegex = Regex(":\\d+(?::\\d+)?$")
private val ambiguousPathSegments = setOf("..", ".", "...", "…")
private val fileExtensionRegex = Regex(".+\\.[\\p{L}\\p{N}_-]+")
private val markdownLinkRegex = Regex("!?\\[[^\\]\\n]{0,1024}]$MARKDOWN_DESTINATION")
private val inlineCodeRegex = Regex("`+[^`\\n]*`+")
private val plainPathRegex = Regex("(?<![^\\s(\\[])\\/[^\\s`<>\\\"']+")
private val extensionlessFiles = setOf("Makefile", "Dockerfile", "Containerfile", "Justfile", "Rakefile", "Gemfile", "Procfile", "Brewfile", "Caddyfile", "Vagrantfile", "Jenkinsfile", "Podfile", "Fastfile", "BUILD", "WORKSPACE", "LICENSE", "LICENCE", "COPYING", "NOTICE", "AUTHORS", "CONTRIBUTORS", "CHANGELOG", "README", "CODEOWNERS")
private val commandLine = Regex("^(?:[$>]\\s*|(?:adb|cat|ls|cp|mv|rm|chmod|chown|curl|wget|sh|bash|zsh|sudo|find|stat|open|install|echo|printf|cd|export|python\\d*|node|java|git|gradle|\\./gradlew)\\s)")

/** Only assistant prose supplies inferred references. Structured attachments retain their metadata. */
fun ConversationMessage.remoteFiles(): List<RemoteFileReference> {
    if (role != "assistant") return attachments.distinctBy { it.identity }
    val candidates = mutableListOf<Pair<Int, String>>()
    // Keep offsets while masking code fences, inline code and destinations from the plain-text pass.
    val visible = maskedProse(text)
    fun mask(start: Int, end: Int) { for (i in start until end) if (visible[i] != '\n') visible[i] = ' ' }
    var snapshot = String(visible)
    var dirty = false
    markdownLinkRegex.findAll(snapshot).forEach { match ->
        markdownImageHostPath(markdownDestination(match))?.let { candidates += match.range.first to it }
        mask(match.range.first, match.range.last + 1)
        dirty = true
    }
    if (dirty) {
        snapshot = String(visible)
        dirty = false
    }
    inlineCodeRegex.findAll(snapshot).forEach { match ->
        absoluteFile(match.value.trim('`'))?.let { candidates += match.range.first to it }
        mask(match.range.first, match.range.last + 1)
        dirty = true
    }
    if (dirty) snapshot = String(visible)
    plainPathRegex.findAll(snapshot).forEach { match ->
        absoluteFile(match.value.trimEnd('.', ',', '!', ')', ']'))?.let { candidates += match.range.first to it }
    }
    return (attachments + candidates.sortedBy { it.first }.map { (_, path) -> RemoteFileReference(path = path, fileName = path.substringAfterLast('/')) }).distinctBy { it.identity }
}

/** Prose with fenced code, indented code and command lines blanked out; offsets match [text]. */
private fun maskedProse(text: String): CharArray {
    val len = minOf(text.length, 256_000)
    val visible = CharArray(len)
    text.toCharArray(visible, 0, 0, len)
    var fenceChar = '\u0000'
    var fenceLen = 0
    var lineStart = 0
    while (lineStart < len) {
        var lineEnd = text.indexOf('\n', lineStart)
        if (lineEnd < 0 || lineEnd > len) lineEnd = len
        var trimStart = lineStart
        while (trimStart < lineEnd && visible[trimStart].isWhitespace()) trimStart++
        var markerChar = '\u0000'
        var markerLen = 0
        if (trimStart < lineEnd) {
            val ch = visible[trimStart]
            if (ch == '`' || ch == '~') {
                var pos = trimStart + 1
                while (pos < lineEnd && visible[pos] == ch) pos++
                val run = pos - trimStart
                if (run >= 3) {
                    markerChar = ch
                    markerLen = run
                }
            }
        }
        if (fenceLen > 0 || markerLen > 0) {
            // A closer is the fence run alone on its line, as markdownBlocks reads it.
            if (fenceLen == 0) {
                fenceChar = markerChar
                fenceLen = markerLen
            } else if (markerLen > 0 && markerChar == fenceChar && markerLen >= fenceLen) {
                var rest = trimStart + markerLen
                while (rest < lineEnd && visible[rest].isWhitespace()) rest++
                if (rest == lineEnd) {
                    fenceChar = '\u0000'
                    fenceLen = 0
                }
            }
            visible.fill(' ', lineStart, lineEnd)
        } else {
            val indented = (lineStart < lineEnd && visible[lineStart] == '\t') ||
                (lineEnd - lineStart >= 4 &&
                    visible[lineStart] == ' ' &&
                    visible[lineStart + 1] == ' ' &&
                    visible[lineStart + 2] == ' ' &&
                    visible[lineStart + 3] == ' ')
            if (indented || (trimStart < lineEnd && commandLine.containsMatchIn(java.nio.CharBuffer.wrap(visible, trimStart, lineEnd - trimStart)))) {
                visible.fill(' ', lineStart, lineEnd)
            }
        }
        lineStart = lineEnd + 1
    }
    return visible
}
