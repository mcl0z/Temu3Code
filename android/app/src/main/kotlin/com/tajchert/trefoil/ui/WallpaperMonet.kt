package com.tajchert.trefoil.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Dominant Monet seed extracted from the user's custom wallpaper image.
 * Works identically on Android (all API levels) and Compose Desktop without platform-specific APIs.
 */
@Immutable
data class WallpaperMonetSeed(
    val seedColor: Color,
    val hue: Float,
    val saturation: Float,
    val achromatic: Boolean = false,
)

private const val MONET_HUE_BUCKETS = 36
private const val MONET_SAMPLE_TARGET_GRID = 48

private data class MonetCacheKey(val bitmapIdentity: Int, val width: Int, val height: Int, val revision: Long)

private object WallpaperMonetCache {
    private val lock = Any()
    private var cachedKey: MonetCacheKey? = null
    private var cachedSeed: WallpaperMonetSeed? = null

    fun getOrExtract(bitmap: ImageBitmap, revision: Long): WallpaperMonetSeed? {
        val key = MonetCacheKey(System.identityHashCode(bitmap), bitmap.width, bitmap.height, revision)
        synchronized(lock) {
            if (cachedKey == key) return cachedSeed
        }
        val extracted = extractWallpaperMonetSeed(bitmap)
        synchronized(lock) {
            cachedKey = key
            cachedSeed = extracted
        }
        return extracted
    }
}

/** Extracts and caches a Monet seed color from [bitmap], keyed by image identity and [revision]. */
@Composable
internal fun rememberWallpaperMonetSeed(
    bitmap: ImageBitmap?,
    revision: Long,
): WallpaperMonetSeed? = remember(bitmap, revision) {
    bitmap?.let { WallpaperMonetCache.getOrExtract(it, revision) }
}

/**
 * Samples up to ~48×48 evenly spaced pixels from [bitmap] using Compose's cross-platform
 * `ImageBitmap.readPixels` row-by-row (peak buffer = 1 scanline) and extracts a Monet seed color.
 */
internal fun extractWallpaperMonetSeed(bitmap: ImageBitmap): WallpaperMonetSeed? {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null
    val stepX = max(1, w / MONET_SAMPLE_TARGET_GRID)
    val stepY = max(1, h / MONET_SAMPLE_TARGET_GRID)
    val cols = (w + stepX - 1) / stepX
    val rows = (h + stepY - 1) / stepY
    val sampled = IntArray(cols * rows)
    val rowBuf = IntArray(w)
    var out = 0
    return runCatching {
        var y = 0
        while (y < h && out < sampled.size) {
            bitmap.readPixels(
                buffer = rowBuf,
                startX = 0,
                startY = y,
                width = w,
                height = 1,
                bufferOffset = 0,
                stride = w,
            )
            var x = 0
            while (x < w && out < sampled.size) {
                sampled[out++] = rowBuf[x]
                x += stepX
            }
            y += stepY
        }
        val effective = if (out == sampled.size) sampled else sampled.copyOf(out)
        extractWallpaperMonetSeedFromArgb(effective)
    }.getOrNull()
}

/**
 * Pure Monet-style dominant seed extractor operating on ARGB pixel samples:
 * - Quantizes chromatic pixels into 36 hue buckets (10° each) weighted by perceived chroma and a
 *   mid-lightness bell curve (avoiding dark shadows and blown-out highlights).
 * - Smooths bucket scores across a 30° neighborhood (mirroring Material You's `Score` window).
 * - Falls back cleanly to a refined neutral slate seed when the wallpaper is purely monochrome.
 */
internal fun extractWallpaperMonetSeedFromArgb(pixels: IntArray): WallpaperMonetSeed {
    if (pixels.isEmpty()) {
        return WallpaperMonetSeed(seedColor = TrefoilDark.accent, hue = 132f, saturation = 0.50f, achromatic = false)
    }
    val bucketWeight = FloatArray(MONET_HUE_BUCKETS)
    val bucketSinSum = FloatArray(MONET_HUE_BUCKETS)
    val bucketCosSum = FloatArray(MONET_HUE_BUCKETS)
    val bucketSatSum = FloatArray(MONET_HUE_BUCKETS)
    val bucketLightSum = FloatArray(MONET_HUE_BUCKETS)
    val hsl = FloatArray(3)
    var totalChromaticWeight = 0f

    for (argb in pixels) {
        val alpha = (argb ushr 24) and 0xFF
        if (alpha < 128) continue
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        rgbToHsl(r, g, b, hsl)
        val h = hsl[0]
        val s = hsl[1]
        val l = hsl[2]
        if (s < 0.11f || l < 0.08f || l > 0.94f) continue

        // Prefer expressive mid-lightness chromatic hues while still honoring dominant muted tones.
        val lightnessBell = (1f - abs(l - 0.50f) * 1.45f).coerceIn(0.18f, 1f)
        val chromaScore = (0.25f + s * s * 2.4f) * lightnessBell
        val bucket = ((h / 10f).toInt() % MONET_HUE_BUCKETS + MONET_HUE_BUCKETS) % MONET_HUE_BUCKETS
        val rad = h * (Math.PI / 180.0)
        bucketWeight[bucket] += chromaScore
        bucketSinSum[bucket] += (kotlin.math.sin(rad) * chromaScore).toFloat()
        bucketCosSum[bucket] += (kotlin.math.cos(rad) * chromaScore).toFloat()
        bucketSatSum[bucket] += s * chromaScore
        bucketLightSum[bucket] += l * chromaScore
        totalChromaticWeight += chromaScore
    }

    if (totalChromaticWeight < 0.001f) {
        return WallpaperMonetSeed(
            seedColor = Color(0xFF9AA7B8),
            hue = 214f,
            saturation = 0.14f,
            achromatic = true,
        )
    }

    // 30° smoothed neighborhood score to pick the most cohesive dominant hue family.
    var bestBucket = 0
    var bestScore = -1f
    for (i in 0 until MONET_HUE_BUCKETS) {
        val prev = (i - 1 + MONET_HUE_BUCKETS) % MONET_HUE_BUCKETS
        val next = (i + 1) % MONET_HUE_BUCKETS
        val score = bucketWeight[i] + 0.55f * (bucketWeight[prev] + bucketWeight[next])
        if (score > bestScore) {
            bestScore = score
            bestBucket = i
        }
    }

    val prev = (bestBucket - 1 + MONET_HUE_BUCKETS) % MONET_HUE_BUCKETS
    val next = (bestBucket + 1) % MONET_HUE_BUCKETS
    val w0 = bucketWeight[bestBucket]
    val wPrev = bucketWeight[prev] * 0.5f
    val wNext = bucketWeight[next] * 0.5f
    val wTotal = (w0 + wPrev + wNext).coerceAtLeast(0.0001f)

    val sinAvg = (bucketSinSum[bestBucket] + bucketSinSum[prev] * 0.5f + bucketSinSum[next] * 0.5f) / wTotal
    val cosAvg = (bucketCosSum[bestBucket] + bucketCosSum[prev] * 0.5f + bucketCosSum[next] * 0.5f) / wTotal
    var meanHue = (kotlin.math.atan2(sinAvg.toDouble(), cosAvg.toDouble()) * 180.0 / Math.PI).toFloat()
    if (meanHue < 0f) meanHue += 360f
    val meanSat = ((bucketSatSum[bestBucket] + bucketSatSum[prev] * 0.5f + bucketSatSum[next] * 0.5f) / wTotal).coerceIn(0.18f, 0.92f)
    val meanLight = ((bucketLightSum[bestBucket] + bucketLightSum[prev] * 0.5f + bucketLightSum[next] * 0.5f) / wTotal).coerceIn(0.32f, 0.68f)

    return WallpaperMonetSeed(
        seedColor = hslToColor(meanHue, meanSat, meanLight),
        hue = meanHue,
        saturation = meanSat,
        achromatic = false,
    )
}

/**
 * Generates a cohesive dark or light [TrefoilColors] palette from [seed] with WCAG-safe contrast
 * across surfaces, hairlines, primary accent, soft containers, and text tokens.
 */
internal fun generateWallpaperMonetColors(
    seed: WallpaperMonetSeed?,
    dark: Boolean,
): TrefoilColors {
    if (seed == null) return if (dark) TrefoilDark else TrefoilLight
    val h = seed.hue
    val chroma = if (seed.achromatic) 0.14f else seed.saturation.coerceIn(0.30f, 0.86f)
    val neutralSat = if (seed.achromatic) 0.08f else (chroma * 0.28f).coerceIn(0.10f, 0.24f)

    return if (dark) {
        val accentSat = if (seed.achromatic) 0.16f else chroma.coerceIn(0.50f, 0.80f)
        val accentLight = if (seed.achromatic) 0.78f else 0.72f
        val accent = hslToColor(h, accentSat, accentLight)
        val onAccent = if (accent.luminance() > 0.36f) hslToColor(h, accentSat * 0.75f, 0.10f) else Color.White
        TrefoilDark.copy(
            bg = hslToColor(h, neutralSat, 0.066f),
            s1 = hslToColor(h, neutralSat * 1.05f, 0.100f),
            s2 = hslToColor(h, neutralSat * 1.12f, 0.146f),
            s3 = hslToColor(h, neutralSat * 1.18f, 0.198f),
            line = hslToColor(h, neutralSat * 1.10f, 0.212f),
            text = hslToColor(h, if (seed.achromatic) 0.04f else 0.12f, 0.94f),
            muted = hslToColor(h, if (seed.achromatic) 0.06f else 0.16f, 0.65f),
            accent = accent,
            accentSoft = hslToColor(h, if (seed.achromatic) 0.12f else chroma.coerceIn(0.38f, 0.64f), 0.20f),
            onAccent = onAccent,
            sheet = hslToColor(h, neutralSat * 1.06f, 0.114f),
            rail = hslToColor(h, neutralSat, 0.050f),
        )
    } else {
        val accentSat = if (seed.achromatic) 0.18f else chroma.coerceIn(0.52f, 0.82f)
        val accentLight = if (seed.achromatic) 0.38f else 0.40f
        val accent = hslToColor(h, accentSat, accentLight)
        val onAccent = if (accent.luminance() > 0.46f) hslToColor(h, accentSat * 0.75f, 0.10f) else Color.White
        TrefoilLight.copy(
            bg = hslToColor(h, neutralSat * 1.15f, 0.968f),
            s1 = Color.White,
            s2 = hslToColor(h, neutralSat * 1.30f, 0.922f),
            s3 = hslToColor(h, neutralSat * 1.35f, 0.876f),
            line = hslToColor(h, neutralSat * 1.20f, 0.842f),
            text = hslToColor(h, if (seed.achromatic) 0.06f else 0.24f, 0.10f),
            muted = hslToColor(h, if (seed.achromatic) 0.08f else 0.18f, 0.38f),
            accent = accent,
            accentSoft = hslToColor(h, if (seed.achromatic) 0.16f else chroma.coerceIn(0.42f, 0.74f), 0.89f),
            onAccent = onAccent,
            sheet = Color.White,
            rail = hslToColor(h, neutralSat * 1.25f, 0.934f),
        )
    }
}

private fun rgbToHsl(r: Float, g: Float, b: Float, out: FloatArray) {
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val d = maxC - minC
    val l = (maxC + minC) * 0.5f
    val s: Float
    var h: Float
    if (d < 1e-5f) {
        h = 0f
        s = 0f
    } else {
        s = if (l > 0.5f) d / (2f - maxC - minC) else d / (maxC + minC)
        h = when (maxC) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f)) * 60f
            g -> ((b - r) / d + 2f) * 60f
            else -> ((r - g) / d + 4f) * 60f
        }
        if (h < 0f) h += 360f
    }
    out[0] = h
    out[1] = s.coerceIn(0f, 1f)
    out[2] = l.coerceIn(0f, 1f)
}

private fun hslToColor(h: Float, s: Float, l: Float): Color {
    val hue = ((h % 360f) + 360f) % 360f
    val sat = s.coerceIn(0f, 1f)
    val light = l.coerceIn(0f, 1f)
    val c = (1f - abs(2f * light - 1f)) * sat
    val x = c * (1f - abs((hue / 60f) % 2f - 1f))
    val m = light - c * 0.5f
    val (r1, g1, b1) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = 1f,
    )
}
