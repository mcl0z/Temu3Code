package com.tajchert.trefoil.ui

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.tajchert.trefoil.core.model.MAX_FILE_ATTACHMENT_BYTES
import com.tajchert.trefoil.core.model.sanitizeAttachmentFileName
import com.tajchert.trefoil.core.model.validateAttachmentUploadSpec
import java.util.UUID

/** Reads display name, MIME type and exact byte size from [resolver] and validates against T3's upload limits. */
internal fun readDocumentAttachment(resolver: ContentResolver, uri: Uri): Result<PendingComposerAttachment> {
    var displayName: String? = null
    var reportedSize: Long? = null
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) displayName = cursor.getString(nameIndex)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) reportedSize = cursor.getLong(sizeIndex)
            }
        }
    }
    val rawName = displayName?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "attachment"
    val mimeType = runCatching { resolver.getType(uri) }.getOrNull()
    val sizeBytes = reportedSize?.takeIf { it > 0L } ?: run {
        val measured = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                val maxProbe = MAX_FILE_ATTACHMENT_BYTES + 1L
                while (total < maxProbe) {
                    val read = stream.read(buffer)
                    if (read == -1) break
                    total += read
                }
                total
            }
        }.getOrNull() ?: run {
            val safeName = sanitizeAttachmentFileName(rawName)
            return Result.failure(IllegalStateException(l10n("Could not read $safeName.", "无法读取 $safeName。")))
        }
        measured
    }
    return validateAttachmentUploadSpec(rawName, mimeType, sizeBytes).map { spec ->
        PendingComposerAttachment(UUID.randomUUID().toString(), uri.toString(), spec)
    }
}
