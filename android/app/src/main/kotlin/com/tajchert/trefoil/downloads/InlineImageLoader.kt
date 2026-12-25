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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    private data class InFlightKey(val key: Key, val allowOversized: Boolean)
    private class InFlightEntry(
        val deferred: Deferred<InlineImageFetch>,
        var waiters: Int = 0,
    )
    private val cache = PlatformLruCache<Key, ImageBitmap>(cacheBytes) { _, value ->
        (value.width.toLong() * value.height.toLong() * 4L).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }
    private val loaderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val decodeSemaphore = Semaphore(MAX_CONCURRENT_LOADS)
    private val inFlightLock = Any()
    private val inFlight = HashMap<InFlightKey, InFlightEntry>()

    private fun isCurrent(environmentId: String, threadId: String): Boolean = client.state.value.let {
        // Not canRead: that blinks off on every thread event until the projection refetch lands.
        it.connection == ConnectionStatus.Connected && it.environment?.id == environmentId && it.selectedThreadId == threadId
    }

    /** Cached bitmap, if any. */
    fun cached(reference: RemoteFileReference, environmentId: String, threadId: String): ImageBitmap? =
        cache.get(Key(environmentId, threadId, reference.identity))

    /** Clears all cached bitmaps from memory without disturbing in-flight loads. */
    fun clearCache() {
        cache.clear()
    }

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
        val cacheKey = Key(environmentId, threadId, reference.identity)
        val inFlightKey = InFlightKey(cacheKey, allowOversized)
        while (true) {
            currentCoroutineContext().ensureActive()
            val entry = synchronized(inFlightLock) {
                val existing = inFlight[inFlightKey]?.takeIf { !it.deferred.isCancelled }
                val target = existing ?: launchSingleFlight(
                    reference = reference,
                    environmentId = environmentId,
                    threadId = threadId,
                    allowOversized = allowOversized,
                    effectiveOversizedCap = effectiveOversizedCap,
                    knownSize = knownSize,
                    cacheKey = cacheKey,
                    inFlightKey = inFlightKey,
                ).also { inFlight[inFlightKey] = it }
                target.waiters++
                target
            }
            try {
                return entry.deferred.await()
            } catch (cancelled: CancellationException) {
                // If this caller was cancelled, rethrow; if only a stale shared entry was cancelled
                // when its previous waiter left right as we joined, loop cleanly to start a fresh load.
                currentCoroutineContext().ensureActive()
                if (!isCurrent(environmentId, threadId)) return InlineImageFetch.Failed
            } finally {
                val cancelEntry = synchronized(inFlightLock) {
                    entry.waiters--
                    if (entry.waiters <= 0 && !entry.deferred.isCompleted) {
                        if (inFlight[inFlightKey] === entry) inFlight.remove(inFlightKey)
                        true
                    } else {
                        false
                    }
                }
                if (cancelEntry) entry.deferred.cancel()
            }
        }
    }

    private fun launchSingleFlight(
        reference: RemoteFileReference,
        environmentId: String,
        threadId: String,
        allowOversized: Boolean,
        effectiveOversizedCap: Long,
        knownSize: Long?,
        cacheKey: Key,
        inFlightKey: InFlightKey,
    ): InFlightEntry {
        lateinit var entry: InFlightEntry
        val deferred = loaderScope.async(start = CoroutineStart.LAZY) {
            try {
                cached(reference, environmentId, threadId)?.let { return@async InlineImageFetch.Ready(it) }
                decodeSemaphore.withPermit {
                    cached(reference, environmentId, threadId)?.let { return@withPermit InlineImageFetch.Ready(it) }
                    if (!isCurrent(environmentId, threadId)) return@withPermit InlineImageFetch.Failed
                    val limit = if (allowOversized) effectiveOversizedCap else maxSourceBytes
                    val initialCapacity = knownSize?.takeIf { it in 1L..limit }?.coerceAtMost(MAX_INITIAL_BUFFER_BYTES.toLong())?.toInt() ?: INITIAL_BUFFER_BYTES
                    val sink = LimitedSink(limit, initialCapacity) { isCurrent(environmentId, threadId) }
                    try {
                        client.downloadFile(reference, sink, environmentId, threadId)
                        currentCoroutineContext().ensureActive()
                        if (!isCurrent(environmentId, threadId)) return@withPermit InlineImageFetch.Failed
                        val bytes = sink.takeBytes()
                        val bitmap = withContext(Dispatchers.Default) { platformDecodeImageBitmap(bytes, maxEdgePx) }
                            ?: return@withPermit InlineImageFetch.Failed
                        cache.put(cacheKey, bitmap)
                        InlineImageFetch.Ready(bitmap)
                    } catch (cancelled: CancellationException) {
                        if (!isCurrent(environmentId, threadId)) return@withPermit InlineImageFetch.Failed
                        throw cancelled
                    } catch (_: Exception) {
                        if (sink.overflowed) {
                            InlineImageFetch.TooLarge(bytes = knownSize ?: sink.bytesWritten, allowForce = !allowOversized)
                        } else {
                            InlineImageFetch.Failed
                        }
                    } finally {
                        sink.release()
                    }
                }
            } finally {
                synchronized(inFlightLock) {
                    if (inFlight[inFlightKey] === entry) inFlight.remove(inFlightKey)
                }
            }
        }
        entry = InFlightEntry(deferred)
        deferred.start()
        return entry
    }

    private class DirectByteArrayOutputStream(initialSize: Int) : ByteArrayOutputStream(initialSize) {
        @Synchronized
        fun takeBytes(): ByteArray {
            val out = if (count == buf.size) buf else buf.copyOf(count)
            release()
            return out
        }

        @Synchronized
        fun release() {
            buf = EMPTY_BYTES
            count = 0
        }
    }

    private class LimitedSink(
        private val limit: Long,
        initialSize: Int,
        private val stillCurrent: () -> Boolean,
    ) : OutputStream() {
        private val buffer = DirectByteArrayOutputStream(initialSize)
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
        fun takeBytes(): ByteArray = buffer.takeBytes()
        fun release() { buffer.release() }
    }

    companion object {
        const val MAX_SOURCE_BYTES = 20L * 1024 * 1024
        const val MAX_OVERSIZED_IMAGE_BYTES = 60L * 1024 * 1024
        const val MAX_EDGE_PX = 1600
        private const val MAX_CONCURRENT_LOADS = 3
        private const val INITIAL_BUFFER_BYTES = 8 * 1024
        private const val MAX_INITIAL_BUFFER_BYTES = 256 * 1024
        private val EMPTY_BYTES = ByteArray(0)
    }
}
