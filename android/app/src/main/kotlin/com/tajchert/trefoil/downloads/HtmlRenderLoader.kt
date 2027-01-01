package com.tajchert.trefoil.downloads

import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.HtmlRenderReference
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.core.model.TrefoilClient
import com.tajchert.trefoil.ui.htmlrender.HtmlRenderNetworkAccess
import com.tajchert.trefoil.ui.htmlrender.HtmlRenderSubresourceFetcher
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Result of fetching an `html_render` page. Never carries a URL, title, or attachment id in `toString`. */
sealed interface HtmlRenderFetch {
    class Ready(val html: String) : HtmlRenderFetch {
        override fun toString() = "Ready(content=***)"
    }
    /** Not connected, or the environment/thread is no longer the selected one; nothing was cached. */
    data object NotCurrent : HtmlRenderFetch
    /** Exceeded the default preview limit, but can be explicitly force-loaded up to [HtmlRenderLoader.MAX_OVERSIZED_HTML_BYTES]. */
    data object TooLarge : HtmlRenderFetch
    /** Exceeded the absolute force-load cap ([HtmlRenderLoader.MAX_OVERSIZED_HTML_BYTES]) and cannot be previewed. */
    data object TooLargeUnforceable : HtmlRenderFetch
    data object Failed : HtmlRenderFetch
}

/**
 * Fetches `html_render` pages through the authenticated client into memory only: never disk, never
 * MediaStore. The WebView receives the decoded document, so it never sees the bearer, the signed URL, or a
 * tunnel port. Nothing here logs content, titles, ids, or URLs. Page subresources go through
 * [subresources] (never the T3 client) and only while [isCurrent].
 */
class HtmlRenderLoader internal constructor(
    private val client: TrefoilClient,
    private val maxSourceBytes: Long,
    private val cacheBytes: Int,
    private val subresources: HtmlRenderSubresourceFetcher?,
    private val decodeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val maxOversizedBytes: Long = MAX_OVERSIZED_HTML_BYTES,
) {
    constructor(
        client: TrefoilClient,
        maxSourceBytes: Long = MAX_SOURCE_BYTES,
        cacheBytes: Int = CACHE_BYTES,
        maxOversizedBytes: Long = MAX_OVERSIZED_HTML_BYTES,
    ) : this(client, maxSourceBytes, cacheBytes, null, Dispatchers.Default, maxOversizedBytes)

    private data class Key(val environmentId: String, val threadId: String, val referenceId: String)
    private data class InFlightKey(val key: Key, val allowOversized: Boolean)
    private class InFlightEntry(
        val deferred: Deferred<HtmlRenderFetch>,
        var waiters: Int = 0,
    )
    /** [bytes] is the in-memory size of the decoded string (UTF-16), not the download size. */
    private class Page(val html: String, val bytes: Int)
    private class PageCache(private val maxBytes: Int) {
        private val map = LinkedHashMap<Key, Page>(16, 0.75f, true)
        private var currentBytes = 0

        @Synchronized
        fun get(key: Key): Page? = map[key]

        @Synchronized
        fun put(key: Key, value: Page) {
            val added = value.bytes.coerceAtLeast(1)
            val previous = map.put(key, value)
            currentBytes += added
            if (previous != null) currentBytes -= previous.bytes.coerceAtLeast(1)
            val iterator = map.entries.iterator()
            while (currentBytes > maxBytes && iterator.hasNext()) {
                val eldest = iterator.next()
                currentBytes -= eldest.value.bytes.coerceAtLeast(1)
                iterator.remove()
            }
        }

        @Synchronized
        fun evictEnvironment(environmentId: String) {
            val iterator = map.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key.environmentId == environmentId) {
                    currentBytes -= entry.value.bytes.coerceAtLeast(1)
                    iterator.remove()
                }
            }
        }
    }
    private val cache = PageCache(cacheBytes)
    private val loaderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loadSemaphore = Semaphore(MAX_CONCURRENT_LOADS)
    private val inFlightLock = Any()
    private val inFlight = HashMap<InFlightKey, InFlightEntry>()

    /** Connected, and [environmentId]/[threadId] are still the selection. Safe to call from any thread. */
    fun isCurrent(environmentId: String, threadId: String): Boolean = isCurrent(client.state.value, environmentId, threadId)

    private fun isCurrent(state: ClientState, environmentId: String, threadId: String): Boolean =
        // Same rule as InlineImageLoader: not canRead, which blinks off on every thread event.
        state.connection == ConnectionStatus.Connected && state.environment?.id == environmentId && state.selectedThreadId == threadId

    private fun key(reference: HtmlRenderReference, environmentId: String, threadId: String) =
        Key(environmentId, threadId, reference.file.identity)

    /** Cached page, if any; works offline. */
    fun cached(reference: HtmlRenderReference, environmentId: String, threadId: String): String? =
        cache.get(key(reference, environmentId, threadId))?.html

    /** Drops every cached page of [environmentId], e.g. when that machine is forgotten. */
    fun evictEnvironment(environmentId: String) {
        cache.evictEnvironment(environmentId)
    }

    suspend fun load(
        reference: HtmlRenderReference,
        environmentId: String,
        threadId: String,
        allowOversized: Boolean = false,
    ): HtmlRenderFetch = loadFile(reference.file, environmentId, threadId, allowOversized)

    /** A file preview uses the original asset kind and selection guards. A path may change between opens. */
    internal suspend fun loadFile(
        reference: RemoteFileReference,
        environmentId: String,
        threadId: String,
        allowOversized: Boolean = false,
    ): HtmlRenderFetch {
        val cacheKey = Key(environmentId, threadId, if (reference.workspaceFile) "workspace:${reference.identity}" else reference.identity)
        cache.get(cacheKey)?.let { return HtmlRenderFetch.Ready(it.html) }
        if (!isCurrent(environmentId, threadId)) return HtmlRenderFetch.NotCurrent
        val effectiveOversizedCap = maxOversizedBytes.coerceAtLeast(maxSourceBytes)
        val knownSize = reference.sizeBytes
        if (knownSize != null) {
            if (knownSize > effectiveOversizedCap) return HtmlRenderFetch.TooLargeUnforceable
            if (!allowOversized && knownSize > maxSourceBytes) return HtmlRenderFetch.TooLarge
        }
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
                currentCoroutineContext().ensureActive()
                if (!isCurrent(environmentId, threadId)) return HtmlRenderFetch.NotCurrent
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
                cache.get(cacheKey)?.let { return@async HtmlRenderFetch.Ready(it.html) }
                loadSemaphore.withPermit {
                    cache.get(cacheKey)?.let { return@withPermit HtmlRenderFetch.Ready(it.html) }
                    if (!isCurrent(environmentId, threadId)) return@withPermit HtmlRenderFetch.NotCurrent
                    val limit = if (allowOversized) effectiveOversizedCap else maxSourceBytes
                    val initialCapacity = knownSize?.takeIf { it in 1L..limit }?.coerceAtMost(MAX_INITIAL_BUFFER_BYTES.toLong())?.toInt() ?: INITIAL_BUFFER_BYTES
                    val sink = LimitedSink(limit, initialCapacity) { isCurrent(environmentId, threadId) }
                    try {
                        client.downloadFile(reference, sink, environmentId, threadId)
                        currentCoroutineContext().ensureActive()
                        if (!isCurrent(environmentId, threadId)) return@withPermit HtmlRenderFetch.NotCurrent
                        // Decoding up to 10-50 MiB directly from the sink buffer (without toByteArray copy) must stay off the main thread.
                        val html = withContext(decodeDispatcher) { sink.toUtf8StringAndRelease() }
                        if (!isCurrent(environmentId, threadId)) return@withPermit HtmlRenderFetch.NotCurrent
                        val cost = html.length.toLong() * 2
                        // A page over the cap is shown but not cached: LruCache would evict everything else to make room.
                        if (reference.attachmentId != null && cost <= cacheBytes) cache.put(cacheKey, Page(html, cost.toInt()))
                        HtmlRenderFetch.Ready(html)
                    } catch (cancelled: CancellationException) {
                        if (sink.contextChanged || !isCurrent(environmentId, threadId)) return@withPermit HtmlRenderFetch.NotCurrent
                        throw cancelled
                    } catch (_: Exception) {
                        when {
                            sink.overflowed -> if (allowOversized) HtmlRenderFetch.TooLargeUnforceable else HtmlRenderFetch.TooLarge
                            sink.contextChanged || !isCurrent(environmentId, threadId) -> HtmlRenderFetch.NotCurrent
                            else -> HtmlRenderFetch.Failed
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

    /**
     * Lowercase hosts the environment is reached through (paired address, learned routes, active route).
     * Page subresources to these hosts are refused even when they look public.
     */
    fun environmentHosts(environmentId: String): Set<String> {
        val state = client.state.value
        val environment = state.environment?.takeIf { it.id == environmentId } ?: return emptySet()
        return (listOf(environment.baseUrl) + environment.routes.map { it.baseUrl } + listOfNotNull(state.activeRoute?.baseUrl))
            .mapNotNull { runCatching { URI(it.trim()).host }.getOrNull()?.lowercase()?.removePrefix("[")?.removeSuffix("]")?.trimEnd('.') }
            .filter { it.isNotBlank() }
            .toSet()
    }

    /** Live network rules for a page shown in this environment and thread; every call reads current state. */
    internal fun networkAccess(environmentId: String, threadId: String) = HtmlRenderNetworkAccess(
        environmentHosts = { environmentHosts(environmentId) },
        isCurrent = { isCurrent(environmentId, threadId) },
        fetcher = subresources ?: HtmlRenderSubresourceFetcher.shared,
        currentChanges = client.state.map { isCurrent(it, environmentId, threadId) }.distinctUntilChanged(),
    )

    private class DirectByteArrayOutputStream(initialSize: Int) : ByteArrayOutputStream(initialSize) {
        @Synchronized
        fun toUtf8StringAndRelease(): String {
            val text = String(buf, 0, count, Charsets.UTF_8)
            release()
            return text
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
        @Volatile var contextChanged = false
        override fun write(b: Int) { guard(1); buffer.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { guard(len); buffer.write(b, off, len) }
        private fun guard(extra: Int) {
            if (buffer.size() + extra.toLong() > limit) { overflowed = true; throw IOException("Page too large") }
            if (!stillCurrent()) { contextChanged = true; throw CancellationException("Context changed") }
        }
        fun toUtf8StringAndRelease(): String = buffer.toUtf8StringAndRelease()
        fun release() { buffer.release() }
    }

    companion object {
        const val MAX_SOURCE_BYTES = 10L * 1024 * 1024
        const val MAX_OVERSIZED_HTML_BYTES = 50L * 1024 * 1024
        const val CACHE_BYTES = 8 * 1024 * 1024
        private const val MAX_CONCURRENT_LOADS = 4
        private const val INITIAL_BUFFER_BYTES = 8 * 1024
        private const val MAX_INITIAL_BUFFER_BYTES = 256 * 1024
        private val EMPTY_BYTES = ByteArray(0)
    }
}
