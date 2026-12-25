package com.tajchert.trefoil.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val STREAMING_BLOCK_OFFSET_Y_DP = 5.dp
private const val STREAMING_FEATHER_CHARS = 16f
private const val STREAMING_BASE_CHARS_PER_SEC = 52f
private const val STREAMING_CATCHUP_GAIN = 9.0f
private const val STREAMING_MAX_CHARS_PER_SEC = 960f
private const val STREAMING_MAX_TAIL_FADE_BASE_LENGTH = 4_000

/**
 * Tracks streaming reply IDs that have already mounted, so remounting after scroll recycling
 * or thread switches does not replay the entrance fade unless new text keeps arriving.
 * Mirrors T3 Code `ChatMarkdown.tsx` `shownStreamingIds` with a bounded LRU-like cap.
 */
internal object ShownStreamingIds {
    private const val MAX_ENTRIES = 256
    private val lock = Any()
    private val ids = LinkedHashSet<String>()

    fun has(id: String): Boolean = synchronized(lock) { id in ids }

    fun mark(id: String) {
        synchronized(lock) {
            if (id in ids) {
                ids.remove(id)
            } else if (ids.size >= MAX_ENTRIES) {
                val oldest = ids.iterator().next()
                ids.remove(oldest)
            }
            ids.add(id)
        }
    }

    fun clearForTest() {
        synchronized(lock) { ids.clear() }
    }
}

/**
 * Mirrors `ChatMarkdown.tsx` `data-streaming` activation:
 * `streaming && !reducedMotion && (!remounted || text != textAtMount)`.
 */
internal fun shouldAnimateStreaming(
    streaming: Boolean,
    reducedMotion: Boolean,
    remounted: Boolean,
    text: String,
    textAtMount: String,
): Boolean = streaming && !reducedMotion && (!remounted || text != textAtMount)

/**
 * Returns the newly appended suffix range `[previous.length, current.length)` when [current]
 * strictly grows by appending to [previous], or `null` on equal, shorter, or non-prefix changes.
 */
internal fun streamingAppendedRange(previous: String, current: String): IntRange? =
    if (current.length > previous.length && current.startsWith(previous)) {
        previous.length until current.length
    } else {
        null
    }

/**
 * One-shot bottom-up slide + fade-in block entrance reveal for freshly streamed prose/code blocks.
 * Reads animation progress only inside `graphicsLayer` to avoid recomposition or relayout.
 */
@Composable
internal fun StreamingBlockReveal(
    animate: Boolean,
    content: @Composable () -> Unit,
) {
    val shouldAnimate = remember { animate }
    if (!shouldAnimate) {
        content()
        return
    }
    val progress = remember { Animatable(0f) }
    val alpha = remember { Animatable(0f) }
    val offsetPx = with(LocalDensity.current) { STREAMING_BLOCK_OFFSET_Y_DP.toPx() }

    LaunchedEffect(animate) {
        if (!animate) {
            if (progress.value != 1f) progress.snapTo(1f)
            if (alpha.value != 1f) alpha.snapTo(1f)
        } else if (progress.value < 1f || alpha.value < 1f) {
            coroutineScope {
                launch {
                    progress.animateTo(
                        targetValue = 1f,
                        animationSpec = TfMotion.RevealSpring,
                    )
                }
                launch {
                    alpha.animateTo(
                        targetValue = 1f,
                        animationSpec = TfMotion.EffectsDefaultSpring,
                    )
                }
            }
        }
    }

    Box(
        Modifier.graphicsLayer {
            translationY = (1f - progress.value) * offsetPx
            this.alpha = alpha.value
        },
    ) {
        content()
    }
}

/**
 * Fast prefix check for streaming append paths:
 * - For prefixes up to 256 chars, performs an exact `startsWith`.
 * - For longer prefixes, validates length and compares anchored head (64), middle (32), and tail (64)
 *   regions in O(1) to avoid O(N^2) scanning on every streaming delta while still catching edits/switches.
 */
internal fun fastStartsWithPrefix(text: String, prefix: String): Boolean {
    val prefixLen = prefix.length
    if (text.length < prefixLen) return false
    if (prefixLen <= 256) return text.startsWith(prefix)
    val midStart = (prefixLen - 32) / 2
    val tailStart = prefixLen - 64
    return text.regionMatches(0, prefix, 0, 64) &&
        text.regionMatches(midStart, prefix, midStart, 32) &&
        text.regionMatches(tailStart, prefix, tailStart, 64)
}

/**
 * 针对流式 Markdown 的前缀记忆化增量解析器：
 * 仅重解析尾部尚未闭合的活跃段落，已稳定前缀段落直接复用缓存的 [MdNode] 列表，
 * 避免每收到几个增量字符就从头扫描与构建全文 AST。
 */
private class IncrementalMarkdownParser {
    private var lastText: String = ""
    private var lastNodes: List<MdNode> = emptyList()
    private var stablePrefixText: String = ""
    private var stablePrefixLength: Int = 0
    private var stableNodes: List<MdNode> = emptyList()

    fun parse(text: String, streaming: Boolean): List<MdNode> {
        if (text == lastText) return lastNodes
        if (text.isEmpty()) {
            reset()
            return emptyList()
        }

        val canUseIncremental = stablePrefixLength > 0 &&
            text.length >= stablePrefixLength &&
            fastStartsWithPrefix(text, stablePrefixText)

        if (!canUseIncremental) {
            val slices = markdownBlocksWithOffsets(text)
            if (streaming && slices.size >= 2) {
                val stableCount = slices.size - 1
                val newStableEnd = slices[stableCount - 1].nextOffset
                val accStable = ArrayList<MdNode>(stableCount * 2)
                for (i in 0 until stableCount) {
                    accStable.addAll(MarkdownParseCache.nodes(slices[i].block, last = false))
                }
                val tailNodes = slices.last().block.toMdNodes()
                stablePrefixLength = newStableEnd
                stablePrefixText = text.substring(0, newStableEnd)
                stableNodes = accStable
                lastText = text
                lastNodes = ArrayList<MdNode>(accStable.size + tailNodes.size).apply {
                    addAll(accStable)
                    addAll(tailNodes)
                }
                return lastNodes
            }
            val parsed = slices.flatMapIndexed { index, slice ->
                if (index < slices.lastIndex) MarkdownParseCache.nodes(slice.block, last = false)
                else slice.block.toMdNodes()
            }
            stablePrefixLength = 0
            stablePrefixText = ""
            stableNodes = emptyList()
            lastText = text
            lastNodes = parsed
            return parsed
        }

        val tail = text.substring(stablePrefixLength)
        val tailSlices = markdownBlocksWithOffsets(tail)
        if (tailSlices.size >= 2) {
            val newStableCount = tailSlices.size - 1
            val relStableEnd = tailSlices[newStableCount - 1].nextOffset
            val updatedStable = ArrayList<MdNode>(stableNodes.size + newStableCount * 2).apply {
                addAll(stableNodes)
                for (i in 0 until newStableCount) {
                    addAll(MarkdownParseCache.nodes(tailSlices[i].block, last = false))
                }
            }
            val tailNodes = tailSlices.last().block.toMdNodes()
            stablePrefixLength += relStableEnd
            stablePrefixText = text.substring(0, stablePrefixLength)
            stableNodes = updatedStable
            lastText = text
            lastNodes = ArrayList<MdNode>(updatedStable.size + tailNodes.size).apply {
                addAll(updatedStable)
                addAll(tailNodes)
            }
            return lastNodes
        }

        val tailNodes = if (tailSlices.isEmpty()) emptyList() else tailSlices[0].block.toMdNodes()
        lastText = text
        lastNodes = if (tailNodes.isEmpty()) {
            stableNodes
        } else {
            ArrayList<MdNode>(stableNodes.size + tailNodes.size).apply {
                addAll(stableNodes)
                addAll(tailNodes)
            }
        }
        return lastNodes
    }

    private fun reset() {
        lastText = ""
        lastNodes = emptyList()
        stablePrefixText = ""
        stablePrefixLength = 0
        stableNodes = emptyList()
    }
}

private const val SETTLED_MARKDOWN_CACHE_LIMIT = 192
private const val SETTLED_MARKDOWN_CACHE_MAX_CHARS = 65_536

private object SettledMarkdownCache {
    private val lock = Any()
    private val entries = object : LinkedHashMap<String, List<MdNode>>(SETTLED_MARKDOWN_CACHE_LIMIT, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MdNode>>?): Boolean =
            size > SETTLED_MARKDOWN_CACHE_LIMIT
    }

    fun get(text: String): List<MdNode>? = synchronized(lock) { entries[text] }

    fun put(text: String, nodes: List<MdNode>) {
        if (text.isEmpty() || text.length > SETTLED_MARKDOWN_CACHE_MAX_CHARS) return
        synchronized(lock) { entries[text] = nodes }
    }
}

private const val STREAMING_MARKDOWN_CACHE_LIMIT = 2

private object StreamingMarkdownCache {
    private val lock = Any()
    private val entries = object : LinkedHashMap<String, List<MdNode>>(STREAMING_MARKDOWN_CACHE_LIMIT, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MdNode>>?): Boolean =
            size > STREAMING_MARKDOWN_CACHE_LIMIT
    }

    fun get(text: String): List<MdNode>? = synchronized(lock) { entries[text] }

    fun put(text: String, nodes: List<MdNode>) {
        if (text.isEmpty() || text.length > SETTLED_MARKDOWN_CACHE_MAX_CHARS) return
        synchronized(lock) { entries[text] = nodes }
    }
}

@Composable
internal fun rememberStreamingMarkdownNodes(text: String, streaming: Boolean): List<MdNode> {
    val parser = remember { IncrementalMarkdownParser() }
    return remember(text, streaming) {
        if (streaming) {
            StreamingMarkdownCache.get(text)?.let { return@remember it }
            val parsed = parser.parse(text, streaming = true)
            StreamingMarkdownCache.put(text, parsed)
            return@remember parsed
        }
        SettledMarkdownCache.get(text)?.let { return@remember it }
        val parsed = parser.parse(text, streaming = false)
        SettledMarkdownCache.put(text, parsed)
        parsed
    }
}

/**
 * Liquid-ink streaming text reveal: decouples bursty network token chunks from display frames using a
 * 120Hz `withFrameNanos` continuous cursor with proportional catch-up pacing and a 10-character
 * `easeOutCubic` feathered opacity wavefront. Preserves all existing inline spans and link annotations
 * on [base] with zero layout shift and zero per-frame allocations once settled.
 */
@Composable
internal fun rememberStreamingAnnotatedString(
    base: AnnotatedString,
    active: Boolean,
    textColor: Color = Tf.colors.text,
    revealFromStartOnMount: Boolean = false,
): AnnotatedString {
    val currentText = base.text
    val latestTextState = rememberUpdatedState(currentText)
    val startFromZero = remember { revealFromStartOnMount && active && currentText.isNotEmpty() && currentText.length <= STREAMING_MAX_TAIL_FADE_BASE_LENGTH }
    var revealHead by remember {
        mutableFloatStateOf(if (startFromZero) 0f else currentText.length.toFloat() + STREAMING_FEATHER_CHARS)
    }
    val tracking = remember {
        object {
            var lastText: String = if (startFromZero) "" else currentText
        }
    }

    LaunchedEffect(active) {
        if (!active) {
            val latest = latestTextState.value
            tracking.lastText = latest
            revealHead = latest.length.toFloat() + STREAMING_FEATHER_CHARS
            return@LaunchedEffect
        }
        while (true) {
            val latest = latestTextState.value
            val prev = tracking.lastText
            if (latest != prev) {
                if (latest.length > prev.length && fastStartsWithPrefix(latest, prev)) {
                    // When waking from rest, anchor the wavefront at the start of the newly appended
                    // characters so they glide in through the full feather gradient rather than snapping.
                    if (revealHead > prev.length.toFloat()) {
                        revealHead = prev.length.toFloat()
                    }
                } else {
                    revealHead = latest.length.toFloat() + STREAMING_FEATHER_CHARS
                }
                tracking.lastText = latest
            }
            val finishHead = latest.length.toFloat() + STREAMING_FEATHER_CHARS
            if (revealHead >= finishHead - 0.05f) {
                if (revealHead != finishHead) revealHead = finishHead
                snapshotFlow { latestTextState.value }.first { it != latest }
                continue
            }
            var prevFrameNanos = 0L
            while (true) {
                val frameNanos = withFrameNanos { it }
                val targetNow = latestTextState.value
                val prevTracked = tracking.lastText
                if (targetNow != prevTracked) {
                    if (targetNow.length > prevTracked.length && fastStartsWithPrefix(targetNow, prevTracked)) {
                        if (revealHead > prevTracked.length.toFloat()) {
                            revealHead = prevTracked.length.toFloat()
                        }
                    } else {
                        revealHead = targetNow.length.toFloat() + STREAMING_FEATHER_CHARS
                        tracking.lastText = targetNow
                        break
                    }
                    tracking.lastText = targetNow
                }
                val finishNow = targetNow.length.toFloat() + STREAMING_FEATHER_CHARS
                val remaining = finishNow - revealHead
                if (remaining <= 0.05f) {
                    revealHead = finishNow
                    break
                }
                val dt = if (prevFrameNanos == 0L) {
                    0.016f
                } else {
                    ((frameNanos - prevFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                }
                prevFrameNanos = frameNanos
                val textBacklog = (targetNow.length.toFloat() - revealHead).coerceAtLeast(0f)
                val speed = (STREAMING_BASE_CHARS_PER_SEC + textBacklog * STREAMING_CATCHUP_GAIN)
                    .coerceAtMost(STREAMING_MAX_CHARS_PER_SEC)
                revealHead = (revealHead + speed * dt).coerceAtMost(finishNow)
            }
        }
    }

    val len = base.length
    if (!active || len == 0 || len > STREAMING_MAX_TAIL_FADE_BASE_LENGTH) return base
    val prevTracked = tracking.lastText
    val rawHead = if (len > prevTracked.length && fastStartsWithPrefix(currentText, prevTracked)) {
        // Clamp immediately on the first composition frame before LaunchedEffect wakes up,
        // preventing a 1-frame opaque flash of newly appended characters.
        minOf(revealHead, prevTracked.length.toFloat())
    } else {
        revealHead
    }
    val finishHead = len.toFloat() + STREAMING_FEATHER_CHARS
    if (rawHead >= finishHead - 0.05f) return base
    val quantizedHead = if (rawHead >= finishHead - 0.25f) {
        finishHead
    } else {
        (rawHead * 4f).toInt() / 4f
    }
    if (quantizedHead >= finishHead - 0.05f) return base

    val rawFeatherStart = (quantizedHead - STREAMING_FEATHER_CHARS).toInt().coerceIn(0, len)
    val rawFeatherEnd = ceil(quantizedHead).toInt().coerceIn(rawFeatherStart, len)
    val baseText = base.text
    // Align feather boundaries to full UTF-16 code points so surrogate pairs (emoji) are never split.
    val featherStart = alignSurrogateStart(baseText, rawFeatherStart)
    val featherEnd = alignSurrogateEnd(baseText, rawFeatherEnd).coerceIn(featherStart, len)
    if (featherStart >= len) return base

    val alphaStyles = remember(textColor) {
        Array(33) { step -> SpanStyle(color = textColor.copy(alpha = step / 32f)) }
    }

    return remember(base, quantizedHead, alphaStyles) {
        AnnotatedString.Builder(base).apply {
            var i = featherStart
            while (i < featherEnd) {
                val end = if (
                    baseText[i].isHighSurrogate() &&
                    i + 1 < len &&
                    baseText[i + 1].isLowSurrogate()
                ) {
                    i + 2
                } else {
                    i + 1
                }
                val center = (i + end) * 0.5f
                val t = ((quantizedHead - center) / STREAMING_FEATHER_CHARS).coerceIn(0f, 1f)
                val inv = 1f - t
                val eased = (1f - inv * inv * inv).coerceIn(0f, 1f)
                if (eased < 0.995f) {
                    val step = (eased * 32f).roundToInt().coerceIn(0, 32)
                    if (step < 32) {
                        addStyle(
                            style = alphaStyles[step],
                            start = i,
                            end = end,
                        )
                    }
                }
                i = end
            }
            if (featherEnd < len) {
                addStyle(
                    style = alphaStyles[0],
                    start = featherEnd,
                    end = len,
                )
            }
        }.toAnnotatedString()
    }
}

private fun alignSurrogateStart(text: String, index: Int): Int =
    if (index in 1 until text.length && text[index].isLowSurrogate() && text[index - 1].isHighSurrogate()) {
        index - 1
    } else {
        index
    }

private fun alignSurrogateEnd(text: String, index: Int): Int =
    if (index in 1 until text.length && text[index].isLowSurrogate() && text[index - 1].isHighSurrogate()) {
        index + 1
    } else {
        index
    }
