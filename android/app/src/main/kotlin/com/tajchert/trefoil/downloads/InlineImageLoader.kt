package com.tajchert.trefoil.downloads

import androidx.compose.ui.graphics.ImageBitmap
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.core.model.TrefoilClient
import com.tajchert.trefoil.ui.platform.PlatformLruCache
import com.tajchert.trefoil.ui.platform.platformDecodeImageBitmap
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val imageExtensions = setOf("png", "jpg", "jpeg", "gif", "webp", "heic")

/** Any image mime type except SVG, or a raster extension when the mime is missing or generic. */
fun RemoteFileReference.isInlineImage(): Boolean {
    val mime = mimeType?.substringBefore(';')?.trim()?.lowercase()
    val extension = fileName.substringAfterLast('.', "").lowercase()
    if (extension == "svg" || mime?.startsWith("image/svg") == true) return false
    if (mime != null && mime.startsWith("image/")) return true
    if (mime.isNullOrEmpty() || mime == "application/octet-stream") return extension in imageExtensions
    return false
}

/** Detailed result of fetching an inline image; distinguishes oversized files that can be force-loaded. */
sealed interface InlineImageFetch {
    class Ready(val bitmap: ImageBitmap) : InlineImageFetch
    data class TooLarge(val bytes: Long, val allowForce: Boolean) : InlineImageFetch
    data object Failed : InlineImageFetch
}

/**
 * Fetches image bytes through the authenticated client into memory only (never MediaStore) and decodes a
 * downsampled bitmap. A null result from [load] means "use the normal download card". Nothing here logs paths or content.
 */
class InlineImageLoader(
    private val client: TrefoilClient,
    private val maxSourceBytes: Long = MAX_SOURCE_BYTES,
    private val maxEdgePx: Int = MAX_EDGE_PX,
    cacheBytes: Int = 32 * 1024 * 1024,
    private val maxOversizedBytes: Long = MAX_OVERSIZED_IMAGE_BYTES,
) {
    private data class Key(val environmentId: String, val threadId: String, val referenceId: String)
    private val cache = PlatformLruCache<Key, ImageBitmap>(cacheBytes) { _, value ->
        (value.width.toLong() * value.height.toLong() * 4L).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }

    private fun isCurrent(environmentId: String, threadId: String): Boolean = client.state.value.let {
        // Not canRead: that blinks off on every thread event until the projection refetch lands.
        it.connection == ConnectionStatus.Connected && it.environment?.id == environmentId && it.selectedThreadId == threadId
    }

    /** Cached bitmap, if any. */
    fun cached(reference: RemoteFileReference, environmentId: String, threadId: String): ImageBitmap? =
        cache.get(Key(environmentId, threadId, reference.identity))

    /** Seeds the cache with an already decoded bitmap; previews and tests use it to render without a transfer. */
    internal fun prime(reference: RemoteFileReference, environmentId: String, threadId: String, bitmap: ImageBitmap) {
        cache.put(Key(environmentId, threadId, reference.identity), bitmap)
    }

    suspend fun load(
        reference: RemoteFileReference,
        environmentId: String,
        threadId: String,
        allowOversized: Boolean = false,
    ): ImageBitmap? = (loadResult(reference, environmentId, threadId, allowOversized) as? InlineImageFetch.Ready)?.bitmap

    suspend fun loadResult(
        reference: RemoteFileReference,
        environmentId: String,
        threadId: String,
        allowOversized: Boolean = false,
    ): InlineImageFetch {
        cached(reference, environmentId, threadId)?.let { return InlineImageFetch.Ready(it) }
        if (!reference.isInlineImage()) return InlineImageFetch.Failed
        val effectiveOversizedCap = maxOversizedBytes.coerceAtLeast(maxSourceBytes)
        val knownSize = reference.sizeBytes
        if (knownSize != null) {
            if (knownSize > effectiveOversizedCap) return InlineImageFetch.TooLarge(knownSize, allowForce = false)
            if (!allowOversized && knownSize > maxSourceBytes) return InlineImageFetch.TooLarge(knownSize, allowForce = true)
        }
        if (!isCurrent(environmentId, threadId)) return InlineImageFetch.Failed
        val limit = if (allowOversized) effectiveOversizedCap else maxSourceBytes
        val sink = LimitedSink(limit) { isCurrent(environmentId, threadId) }
        try {
            client.downloadFile(reference, sink, environmentId, threadId)
            currentCoroutineContext().ensureActive()
            if (!isCurrent(environmentId, threadId)) return InlineImageFetch.Failed
            val bytes = sink.bytes()
            val bitmap = withContext(Dispatchers.Default) { platformDecodeImageBitmap(bytes, maxEdgePx) } ?: return InlineImageFetch.Failed
            cache.put(Key(environmentId, threadId, reference.identity), bitmap)
            return InlineImageFetch.Ready(bitmap)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return if (sink.overflowed) {
                InlineImageFetch.TooLarge(bytes = knownSize ?: sink.bytesWritten, allowForce = !allowOversized)
            } else {
                InlineImageFetch.Failed
            }
        }
    }

    private class LimitedSink(private val limit: Long, private val stillCurrent: () -> Boolean) : OutputStream() {
        private val buffer = ByteArrayOutputStream()
        @Volatile var overflowed = false
        @Volatile var bytesWritten = 0L
        override fun write(b: Int) { guard(1); buffer.write(b); bytesWritten++ }
        override fun write(b: ByteArray, off: Int, len: Int) { guard(len); buffer.write(b, off, len); bytesWritten += len }
        private fun guard(extra: Int) {
            if (buffer.size() + extra.toLong() > limit) {
                bytesWritten = buffer.size() + extra.toLong()
                overflowed = true
                throw IOException("Image too large")
            }
            if (!stillCurrent()) throw CancellationException("Context changed")
        }
        fun bytes(): ByteArray = buffer.toByteArray()
    }

    companion object {
        const val MAX_SOURCE_BYTES = 20L * 1024 * 1024
        const val MAX_OVERSIZED_IMAGE_BYTES = 60L * 1024 * 1024
        const val MAX_EDGE_PX = 1600
    }
}
