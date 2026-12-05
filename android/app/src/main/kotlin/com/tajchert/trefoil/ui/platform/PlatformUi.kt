package com.tajchert.trefoil.ui.platform

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Window dimensions provided on Desktop; Android reads LocalConfiguration instead. */
@Immutable
data class DesktopWindowMetrics(val widthDp: Int = 1280, val heightDp: Int = 820)

internal val LocalDesktopWindowMetrics = staticCompositionLocalOf { DesktopWindowMetrics() }

/** Pure-Kotlin thread-safe byte-weighted LRU cache (replaces android.util.LruCache across Android & Desktop). */
internal class PlatformLruCache<K : Any, V : Any>(
    private val maxSize: Int,
    private val sizeOfValue: (K, V) -> Int = { _, _ -> 1 },
) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var currentSize = 0

    @Synchronized
    fun get(key: K): V? = map[key]

    @Synchronized
    fun put(key: K, value: V): V? {
        val addedSize = sizeOfValue(key, value).coerceAtLeast(1)
        val previous = map.put(key, value)
        currentSize += addedSize
        if (previous != null) {
            currentSize -= sizeOfValue(key, previous).coerceAtLeast(1)
        }
        trimToSize()
        return previous
    }

    @Synchronized
    fun clear() {
        map.clear()
        currentSize = 0
    }

    private fun trimToSize() {
        val iterator = map.entries.iterator()
        while (currentSize > maxSize && iterator.hasNext()) {
            val eldest = iterator.next()
            currentSize -= sizeOfValue(eldest.key, eldest.value).coerceAtLeast(1)
            iterator.remove()
        }
    }
}

/** Pure-Kotlin `#RRGGBB` / `#AARRGGBB` color parser (replaces android.graphics.Color.parseColor). */
internal fun parsePlatformHexColor(hex: String): Color? {
    val clean = hex.trim().removePrefix("#")
    val argb = when (clean.length) {
        6 -> (0xFF000000L or (clean.toLongOrNull(16) ?: return null))
        8 -> clean.toLongOrNull(16) ?: return null
        else -> return null
    }
    return Color(argb.toInt())
}
