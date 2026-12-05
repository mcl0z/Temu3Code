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

/**
 * Fetches image bytes through the authenticated client into memory only (never MediaStore) and decodes a
 * downsampled bitmap. A null result means "use the normal download card". Nothing here logs paths or content.
 */
class InlineImageLoader(
    private val client: TrefoilClient,
    private val maxSourceBytes: Long = MAX_SOURCE_BYTES,
    private val maxEdgePx: Int = MAX_EDGE_PX,
    cacheBytes: Int = 32 * 1024 * 1024,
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

    suspend fun load(reference: RemoteFileReference, environmentId: String, threadId: String): ImageBitmap? {
        cached(reference, environmentId, threadId)?.let { return it }
        if (!reference.isInlineImage() || (reference.sizeBytes ?: 0) > maxSourceBytes) return null
        if (!isCurrent(environmentId, threadId)) return null
        val sink = LimitedSink(maxSourceBytes) { isCurrent(environmentId, threadId) }
        try {
            client.downloadFile(reference, sink, environmentId, threadId)
            currentCoroutineContext().ensureActive()
            if (!isCurrent(environmentId, threadId)) return null
            val bytes = sink.bytes()
            val bitmap = withContext(Dispatchers.Default) { platformDecodeImageBitmap(bytes, maxEdgePx) } ?: return null
            cache.put(Key(environmentId, threadId, reference.identity), bitmap)
            return bitmap
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
    }

    private class LimitedSink(private val limit: Long, private val stillCurrent: () -> Boolean) : OutputStream() {
        private val buffer = ByteArrayOutputStream()
        override fun write(b: Int) { guard(1); buffer.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { guard(len); buffer.write(b, off, len) }
        private fun guard(extra: Int) {
            if (buffer.size() + extra.toLong() > limit) throw IOException("Image too large")
            if (!stillCurrent()) throw CancellationException("Context changed")
        }
        fun bytes(): ByteArray = buffer.toByteArray()
    }

    companion object {
        const val MAX_SOURCE_BYTES = 20L * 1024 * 1024
        const val MAX_EDGE_PX = 1600
    }
}
