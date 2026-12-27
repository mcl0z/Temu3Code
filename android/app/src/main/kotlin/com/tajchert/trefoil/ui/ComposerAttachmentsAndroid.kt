package com.tajchert.trefoil.ui

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.tajchert.trefoil.core.model.MAX_FILE_ATTACHMENT_BYTES
import com.tajchert.trefoil.core.model.OutgoingAttachmentKind
import com.tajchert.trefoil.core.model.SUPPORTED_IMAGE_ATTACHMENT_MIME_TYPES
import com.tajchert.trefoil.core.model.sanitizeAttachmentFileName
import com.tajchert.trefoil.core.model.validateAttachmentUploadSpec
import com.tajchert.trefoil.share.heicAwareMime
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Image MIME types that Android can decode and transcode to JPEG before uploading as an image attachment. */
private val CONVERTIBLE_SHARED_IMAGE_MIME_TYPES = setOf("image/heic", "image/heif", "image/avif", "image/bmp")
private const val SHARED_IMAGE_MAX_EDGE_PX = 4096
private const val SHARED_IMAGE_JPEG_QUALITY = 90
private const val SHARED_IMAGE_MAX_AGE_MS = 24L * 60L * 60L * 1000L
private const val SHARED_IMAGE_MAX_FILES = 32
private val sharedImagesCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

private fun pruneSharedImagesCacheAsync(dir: File, keepName: String) {
    sharedImagesCleanupScope.launch {
        runCatching {
            val now = System.currentTimeMillis()
            val files = dir.listFiles()?.filter { it.isFile && it.name != keepName } ?: return@runCatching
            val kept = ArrayList<File>(files.size)
            for (file in files) {
                val age = now - file.lastModified()
                if (age > SHARED_IMAGE_MAX_AGE_MS || age < 0L) {
                    file.delete()
                } else {
                    kept += file
                }
            }
            val maxOthers = (SHARED_IMAGE_MAX_FILES - 1).coerceAtLeast(0)
            if (kept.size > maxOthers) {
                kept.sortByDescending { it.lastModified() }
                for (i in maxOthers until kept.size) {
                    kept[i].delete()
                }
            }
        }
    }
}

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
    val mimeType = heicAwareMime(runCatching { resolver.getType(uri) }.getOrNull()) { rawName }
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

/**
 * Validates and prepares an image URI shared from another app.
 *
 * URIs whose MIME type is already in [SUPPORTED_IMAGE_ATTACHMENT_MIME_TYPES] are validated directly via
 * [readDocumentAttachment] and rejected if they do not resolve as an [OutgoingAttachmentKind.Image].
 * Convertible image formats (HEIC/HEIF/AVIF/BMP) are decoded safely and transcoded to JPEG in the app cache.
 * Non-image or unreadable URIs are always rejected rather than uploaded as generic files.
 */
private fun queryAttachmentDisplayName(resolver: ContentResolver, uri: Uri): String? = runCatching {
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
        } else null
    }
}.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')

internal fun readSharedImageAttachment(context: Context, uri: Uri): Result<PendingComposerAttachment> {
    val resolver = context.contentResolver
    val rawMime = heicAwareMime(runCatching { resolver.getType(uri) }.getOrNull()) {
        queryAttachmentDisplayName(resolver, uri)
    }
        ?.lowercase()
        ?.substringBefore(';')
        ?.trim()
    if (rawMime != null && rawMime in SUPPORTED_IMAGE_ATTACHMENT_MIME_TYPES) {
        return readDocumentAttachment(resolver, uri).fold(
            onSuccess = { item ->
                if (item.spec.kind == OutgoingAttachmentKind.Image) Result.success(item)
                else Result.failure(IllegalStateException(l10n("Shared item is not a supported image.", "分享的内容不是受支持的图片格式。")))
            },
            onFailure = { Result.failure(it) },
        )
    }
    if (rawMime != null && rawMime in CONVERTIBLE_SHARED_IMAGE_MIME_TYPES) {
        return transcodeSharedImageToJpeg(context, resolver, uri)
    }
    // Some providers return null or application/octet-stream: try decoding as a real image and transcode to JPEG.
    if (rawMime == null || rawMime == "application/octet-stream") {
        return transcodeSharedImageToJpeg(context, resolver, uri)
    }
    return Result.failure(IllegalStateException(l10n("Unsupported shared image format.", "不支持的分享图片格式。")))
}

private fun transcodeSharedImageToJpeg(
    context: Context,
    resolver: ContentResolver,
    uri: Uri,
): Result<PendingComposerAttachment> = runCatching {
    val rawName = queryAttachmentDisplayName(resolver, uri) ?: "shared-image"
    val stem = sanitizeAttachmentFileName(rawName).substringBeforeLast('.', rawName).ifBlank { "shared-image" }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        ?: throw IllegalStateException(l10n("Could not read $stem.", "无法读取 $stem。"))
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        throw IllegalStateException(l10n("Shared item is not a valid image.", "分享的内容不是有效图片。"))
    }
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > SHARED_IMAGE_MAX_EDGE_PX ||
        bounds.outHeight / sampleSize > SHARED_IMAGE_MAX_EDGE_PX
    ) {
        sampleSize *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        ?: throw IllegalStateException(l10n("Could not decode shared image.", "无法解码分享的图片。"))
    val dir = File(context.cacheDir, "shared_images").apply { mkdirs() }
    val outFile = File(dir, "${UUID.randomUUID()}.jpg")
    try {
        FileOutputStream(outFile).use { out ->
            check(decoded.compress(Bitmap.CompressFormat.JPEG, SHARED_IMAGE_JPEG_QUALITY, out)) {
                l10n("Could not convert shared image.", "无法转换分享的图片。")
            }
        }
    } catch (error: Throwable) {
        runCatching { outFile.delete() }
        throw error
    } finally {
        if (!decoded.isRecycled) decoded.recycle()
    }
    val spec = validateAttachmentUploadSpec("$stem.jpg", "image/jpeg", outFile.length()).getOrElse { error ->
        runCatching { outFile.delete() }
        throw error
    }
    pruneSharedImagesCacheAsync(dir, outFile.name)
    PendingComposerAttachment(UUID.randomUUID().toString(), outFile.absolutePath, spec)
}
