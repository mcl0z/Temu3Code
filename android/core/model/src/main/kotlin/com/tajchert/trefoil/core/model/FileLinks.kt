/* Chat file links adapted from T3 Code `packages/shared/src/markdownLinks.ts`, `fileLinks.ts`,
 * `client-runtime/src/state/threadCheckpoints.ts` and `workspaceBasenameLookup.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

private val POSITION_SUFFIX = Regex(":\\d+(?::\\d+|-\\d+)?$")
private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")
private val DRIVE = Regex("^[A-Za-z]:/")
private val EXTENSION = Regex("\\.[A-Za-z0-9_-]+$")
private val HOSTNAME_TLDS = setOf(
    "com", "net", "org", "io", "dev", "app", "ai", "co", "edu", "gov", "mil", "info", "biz", "xyz", "me", "tv", "gg", "chat",
    "cloud", "site", "online", "tech", "store", "link",
)
private val EXTENSIONLESS_FILES = setOf(
    "Makefile", "makefile", "GNUmakefile", "Dockerfile", "Containerfile", "Justfile", "justfile", "Rakefile", "Gemfile",
    "Procfile", "Brewfile", "Caddyfile", "Vagrantfile", "Jenkinsfile", "Podfile", "Fastfile", "BUILD", "WORKSPACE",
    "LICENSE", "LICENCE", "COPYING", "NOTICE", "AUTHORS", "CONTRIBUTORS", "CHANGELOG", "README", "CODEOWNERS",
)

/** A markdown destination without its `<…>` wrapper, if it has a matching one. */
fun unwrapLinkDestination(destination: String): String {
    val value = destination.trim()
    return if (value.length >= 2 && value.startsWith('<') && value.endsWith('>')) value.substring(1, value.length - 1).trim() else value
}

/**
 * The file a markdown link names, as a `/`-separated path below the workspace root [cwd]; null for anything else.
 * The destination is untrusted: only a plain path (or a local `file:` URL) that stays inside [cwd] resolves. Every
 * other scheme, network and home paths, and `..` that leaves the root (also percent-encoded) do not. The server
 * enforces the workspace root again on every read.
 */
fun workspaceFileLinkPath(href: String, cwd: String?): String? {
    val trimmedRoot = cwd?.trim()?.replace('\\', '/') ?: return null
    if (trimmedRoot.isEmpty()) return null
    val root = if (trimmedRoot.all { it == '/' }) "/" else trimmedRoot.trimEnd('/')
    val target = fileLinkDestination(href) ?: return null
    val drive = DRIVE.containsMatchIn(target)
    if (!drive && SCHEME.containsMatchIn(target)) return null
    val absolute = drive || target.startsWith("/")
    if (!absolute && !looksLikeRelativeFile(target)) return null
    val rootSegments = collapse(root) ?: return null
    val segments = collapse(if (absolute) target else "$root/$target") ?: return null
    if (segments.size <= rootSegments.size) return null
    // Windows paths ignore case; a POSIX root does not.
    val ignoreCase = DRIVE.containsMatchIn("$root/")
    if (rootSegments.indices.any { !segments[it].equals(rootSegments[it], ignoreCase) }) return null
    return segments.drop(rootSegments.size).joinToString("/")
}

private fun fileLinkDestination(href: String): String? {
    var target = unwrapLinkDestination(href)
    if ('<' in target || '>' in target) return null
    target = target.substringBefore('#').substringBefore('?')
    val isFileUrl = target.startsWith("file:", ignoreCase = true)
    if (isFileUrl) {
        target = target.substring(5)
        if (!target.startsWith("//")) return null
        target = target.substring(2)
        val authority = target.substringBefore('/')
        if (authority.isNotEmpty() && !authority.equals("localhost", ignoreCase = true)) return null
        target = target.substring(authority.length)
    }
    target = decodePercents(target).replace('\\', '/').replace(POSITION_SUFFIX, "")
    if (isFileUrl && target.length > 2 && target[0] == '/' && DRIVE.containsMatchIn(target.substring(1))) target = target.substring(1)
    if (target.isEmpty() || target.any { it.isISOControl() }) return null
    if (target.startsWith("//") || target == "~" || target.startsWith("~/") || target.endsWith("/")) return null
    return target
}

/**
 * Only explicit absolute host paths qualify for a user-confirmed signed asset preview.
 * Never resolve relative traversal, home aliases, network shares or device URIs on the client.
 */
fun hostFileLinkPath(href: String): String? {
    val path = fileLinkDestination(href) ?: return null
    if (path.length > 1024 || path.any { it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }) return null
    val rest = when {
        path.startsWith('/') -> path.drop(1)
        DRIVE.containsMatchIn(path) -> path.drop(3)
        else -> return null
    }
    if (':' in rest || rest.split('/').any { it.isBlank() || it == "." || it == ".." }) return null
    return path
}

/** A bare word or a hostname (`example.com`) is not a file; a relative path needs a folder, an extension or a known name. */
private fun looksLikeRelativeFile(path: String): Boolean {
    val segments = path.split('/')
    val first = segments.first()
    if (!first.startsWith(".") && first.substringAfterLast('.', "").lowercase() in HOSTNAME_TLDS) return false
    if (segments.size > 1) return true
    return first in EXTENSIONLESS_FILES || (EXTENSION.containsMatchIn(first) && first.any { it != '.' })
}

/** The path's segments with `.` and `..` resolved; null when `..` climbs above the top. */
private fun collapse(path: String): List<String>? {
    val out = ArrayList<String>()
    for (segment in path.split('/')) {
        when (segment) {
            "", "." -> Unit
            ".." -> out.removeLastOrNull() ?: return null
            else -> out += segment
        }
    }
    return out
}

/** Decodes `%XX` runs as UTF-8, once; a lone `%` stays. */
private fun decodePercents(value: String): String {
    if ('%' !in value) return value
    val out = StringBuilder(value.length)
    var buf: ByteArray? = null
    var i = 0
    while (i < value.length) {
        if (value[i] == '%' && i + 2 < value.length) {
            val hi = hexDigit(value[i + 1])
            val lo = hexDigit(value[i + 2])
            if (hi >= 0 && lo >= 0) {
                var count = 0
                var pos = i
                while (pos + 2 < value.length && value[pos] == '%') {
                    val h = hexDigit(value[pos + 1])
                    val l = hexDigit(value[pos + 2])
                    if (h < 0 || l < 0) break
                    var bytes = buf
                    if (bytes == null) {
                        bytes = ByteArray(16)
                        buf = bytes
                    } else if (count == bytes.size) {
                        bytes = bytes.copyOf(bytes.size * 2)
                        buf = bytes
                    }
                    bytes[count++] = ((h shl 4) or l).toByte()
                    pos += 3
                }
                out.append(buf!!.decodeToString(0, count))
                i = pos
                continue
            }
        }
        out.append(value[i])
        i++
    }
    return out.toString()
}

private fun hexDigit(ch: Char): Int = when (ch) {
    in '0'..'9' -> ch - '0'
    in 'a'..'f' -> ch - 'a' + 10
    in 'A'..'F' -> ch - 'A' + 10
    else -> -1
}

/** The turn to open for a file link, and the file's path in that turn's diff. */
data class TurnFile(val turnCount: Int, val path: String)

/**
 * The latest turn that changed [writtenPath]. A bare name (`user.ts`) counts when exactly one changed file ends with
 * it; a path must match exactly. Never falls back to an older turn past an ambiguous or incomplete (truncated) one.
 */
fun findLatestTurnChangingFile(checkpoints: List<ThreadCheckpoint>, writtenPath: String): TurnFile? {
    var linkPath = writtenPath
    while (linkPath.startsWith("./")) linkPath = linkPath.substring(2)
    for (turn in checkpoints.sortedByDescending { it.turnCount }) {
        if (turn.status == CheckpointStatus.Stale) continue
        val paths = turn.files.mapTo(LinkedHashSet()) { it.path }
        val found = when {
            linkPath in paths -> listOf(linkPath)
            '/' !in linkPath -> paths.filter { it.endsWith("/$linkPath") }
            else -> emptyList()
        }
        val truncated = turn.filesTotal != null
        val path = found.singleOrNull()
        if (path != null && (path == linkPath || !truncated)) return TurnFile(turn.turnCount, path)
        if (found.isNotEmpty() || truncated) return null
    }
    return null
}

/** The workspace file a bare name means: an exact name, else the only one that differs in case (T3 `pickWorkspaceBasenameMatch`). */
fun pickWorkspaceBasenameMatch(basename: String, entries: List<WorkspaceEntry>): String? {
    val files = entries.filter { !it.isDirectory }
    return (files.firstOrNull { it.name == basename } ?: files.filter { it.name.equals(basename, ignoreCase = true) }.singleOrNull())?.path
}
