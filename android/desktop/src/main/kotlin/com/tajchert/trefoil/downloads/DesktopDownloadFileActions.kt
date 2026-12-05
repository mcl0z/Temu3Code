package com.tajchert.trefoil.downloads

import com.tajchert.trefoil.core.model.DownloadedFile
import com.tajchert.trefoil.core.model.RemoteFileReference
import java.awt.Desktop
import java.io.File
import java.io.OutputStream
import java.net.URI
import java.net.URLConnection
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class DownloadKey(val environmentId: String, val threadId: String, val referenceId: String) {
    companion object {
        fun referenceId(reference: RemoteFileReference): String = reference.identity
    }

    override fun toString() = "DownloadKey(***)"
}

enum class DownloadStatus { Downloading, Complete, Failed, Cancelled }

data class CompletedDownload(
    val file: File,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
) {
    val uri: URI get() = file.toURI()
    val isApk: Boolean get() = displayName.endsWith(".apk", ignoreCase = true) || mimeType == DownloadFileActions.APK_MIME

    override fun toString() = "CompletedDownload(sizeBytes=$sizeBytes)"
}

data class FileDownloadState(
    val reference: RemoteFileReference,
    val status: DownloadStatus,
    val bytesDownloaded: Long = 0,
    val totalBytes: Long? = null,
    val completed: CompletedDownload? = null,
    val error: String? = null,
    internal val attempt: Long = 0,
) {
    override fun toString() = "FileDownloadState(status=$status, bytesDownloaded=$bytesDownloaded)"
}

interface DownloadStore {
    suspend fun cleanupPendingDownloads() {}
    suspend fun save(
        reference: RemoteFileReference,
        canComplete: () -> Boolean,
        transfer: suspend (OutputStream) -> DownloadedFile,
    ): CompletedDownload
}

/** Saves downloaded files directly into the user's `~/Downloads` directory with atomic rename and collision avoidance. */
class DesktopDownloadStore(
    private val downloadDir: File = defaultDesktopDownloadsDir(),
) : DownloadStore {
    private val initMutex = Mutex()
    private val writeLock = Any()
    private var cleaned = false

    override suspend fun cleanupPendingDownloads() = withContext(Dispatchers.IO) {
        initMutex.withLock {
            if (cleaned) return@withLock
            runCatching {
                downloadDir.listFiles()?.forEach { candidate ->
                    if (candidate.isFile && candidate.name.startsWith(".trefoil-") && candidate.name.endsWith(".part")) {
                        candidate.delete()
                    }
                }
            }
            cleaned = true
        }
    }

    override suspend fun save(
        reference: RemoteFileReference,
        canComplete: () -> Boolean,
        transfer: suspend (OutputStream) -> DownloadedFile,
    ): CompletedDownload = withContext(Dispatchers.IO) {
        cleanupPendingDownloads()
        currentCoroutineContext().ensureActive()
        check(canComplete()) { "Download context changed" }

        downloadDir.mkdirs()
        val tempFile = Files.createTempFile(downloadDir.toPath(), ".trefoil-", ".part").toFile()
        var completed = false
        try {
            val downloaded = tempFile.outputStream().buffered().use { output ->
                transfer(output)
            }
            currentCoroutineContext().ensureActive()
            check(canComplete()) { "Download context changed" }

            val finalName = safeDownloadName(downloaded.fileName.ifBlank { reference.fileName })
            val mime = downloadMimeType(finalName, downloaded.mimeType)
            val destination = synchronized(writeLock) {
                val target = resolveUniqueTarget(downloadDir, finalName)
                moveAtomically(tempFile, target)
                target
            }
            completed = true
            CompletedDownload(destination, destination.name, mime, downloaded.sizeBytes)
        } finally {
            if (!completed) runCatching { tempFile.delete() }
        }
    }

    private fun resolveUniqueTarget(dir: File, fileName: String): File {
        val initial = File(dir, fileName)
        if (!initial.exists()) return initial
        val dotIndex = fileName.lastIndexOf('.')
        val stem = if (dotIndex > 0) fileName.substring(0, dotIndex) else fileName
        val ext = if (dotIndex > 0) fileName.substring(dotIndex) else ""
        var index = 1
        while (true) {
            val candidate = File(dir, "$stem ($index)$ext")
            if (!candidate.exists()) return candidate
            index++
        }
    }

    private fun moveAtomically(source: File, target: File) {
        runCatching {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        }.onFailure {
            Files.move(source.toPath(), target.toPath())
        }
    }
}

fun defaultDesktopDownloadsDir(): File {
    val home = System.getProperty("user.home").orEmpty().ifBlank { "." }
    return File(home, "Downloads")
}

/** Desktop file opener actions using `java.awt.Desktop` for opening downloaded files or revealing their folder. */
class DownloadFileActions {
    fun openFile(file: CompletedDownload): Boolean = open(file.file)

    fun openDirectory(file: CompletedDownload): Boolean = openContainingDirectory(file.file)

    fun open(file: File): Boolean = runCatching {
        if (!file.exists() || !Desktop.isDesktopSupported()) return false
        val desktop = Desktop.getDesktop()
        if (desktop.isSupported(Desktop.Action.OPEN)) {
            desktop.open(file)
            true
        } else if (desktop.isSupported(Desktop.Action.BROWSE)) {
            desktop.browse(file.toURI())
            true
        } else {
            false
        }
    }.getOrDefault(false)

    fun openContainingDirectory(file: File): Boolean = runCatching {
        if (!Desktop.isDesktopSupported()) return false
        val desktop = Desktop.getDesktop()
        if (desktop.isSupported(Desktop.Action.BROWSE_FILE_DIR) && file.exists()) {
            desktop.browseFileDirectory(file)
            true
        } else {
            val dir = if (file.isDirectory) file else file.parentFile
            if (dir != null && dir.isDirectory && desktop.isSupported(Desktop.Action.OPEN)) {
                desktop.open(dir)
                true
            } else {
                false
            }
        }
    }.getOrDefault(false)

    companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
    }
}

/** A display name only: never used to resolve an arbitrary path outside the downloads folder. */
internal fun safeDownloadName(value: String): String {
    val leaf = value.substringAfterLast('/').substringAfterLast('\\')
    val clean = leaf.map { character ->
        if (character.isISOControl() || Character.getType(character) == Character.FORMAT.toInt() || character in ":*?\"<>|") '_' else character
    }.joinToString("").trim(' ', '.')
    if (clean.isEmpty()) return "download"
    if (clean.length <= 160) return clean
    val suffix = clean.substringAfterLast('.', "").takeIf { it.length in 1..16 }?.let { ".$it" }.orEmpty()
    return clean.take(160 - suffix.length).trimEnd(' ', '.') + suffix
}

internal fun downloadMimeType(fileName: String, supplied: String?): String {
    if (fileName.endsWith(".apk", ignoreCase = true)) return DownloadFileActions.APK_MIME
    val normalized = supplied?.substringBefore(';')?.trim()?.lowercase()
    if (normalized != null && normalized.matches(Regex("[a-z0-9!#$&^_.+\\-]+/[a-z0-9!#$&^_.+\\-]+")) && normalized != "application/octet-stream") {
        return normalized
    }
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return EXTENSION_MIME_TYPES[ext]
        ?: URLConnection.guessContentTypeFromName(fileName)
        ?: "application/octet-stream"
}

private val EXTENSION_MIME_TYPES = mapOf(
    "txt" to "text/plain",
    "md" to "text/markdown",
    "json" to "application/json",
    "csv" to "text/csv",
    "html" to "text/html",
    "htm" to "text/html",
    "xml" to "application/xml",
    "pdf" to "application/pdf",
    "zip" to "application/zip",
    "tar" to "application/x-tar",
    "gz" to "application/gzip",
    "png" to "image/png",
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "gif" to "image/gif",
    "webp" to "image/webp",
    "svg" to "image/svg+xml",
    "mp4" to "video/mp4",
    "mp3" to "audio/mpeg",
    "wav" to "audio/wav",
)
