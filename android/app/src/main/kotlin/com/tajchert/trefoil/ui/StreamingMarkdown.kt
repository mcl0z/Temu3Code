package com.tajchert.trefoil.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val StreamingEaseOut = CubicBezierEasing(0f, 0f, 0.2f, 1f)
private val STREAMING_BLOCK_OFFSET_Y_DP = 26.dp
private const val STREAMING_BLOCK_REVEAL_MS = 280
private const val STREAMING_TAIL_FADE_MS = 160
private const val STREAMING_TAIL_FADE_STEPS = 4
private const val STREAMING_MAX_TAIL_FADE_BASE_LENGTH = 600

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
                        animationSpec = tween(durationMillis = STREAMING_BLOCK_REVEAL_MS, easing = StreamingEaseOut),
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

private const val SETTLED_MARKDOWN_CACHE_LIMIT = 96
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
 * Softly fades in newly appended tail characters of the active trailing block while preserving
 * all existing inline spans and link annotations on [base].
 */
@Composable
internal fun rememberStreamingAnnotatedString(
    base: AnnotatedString,
    active: Boolean,
    textColor: Color = Tf.colors.text,
): AnnotatedString {
    val currentText = base.text
    var settledText by remember { mutableStateOf(currentText) }
    var animatingText by remember { mutableStateOf(currentText) }
    val tailAlpha = remember { Animatable(1f) }
    val latestTextState = rememberUpdatedState(currentText)

    // 仅以 active 为 key：高频 delta 不再取消正在执行的淡入动画，而是在本批完成后自动合并下一批，
    // 既保证 settledText 持续向前落盘，又避免尾部文字反复被打回透明。
    LaunchedEffect(active) {
        if (!active) {
            val latest = latestTextState.value
            settledText = latest
            animatingText = latest
            if (tailAlpha.value != 1f) tailAlpha.snapTo(1f)
            return@LaunchedEffect
        }
        while (true) {
            val target = latestTextState.value
            if (target == animatingText) {
                snapshotFlow { latestTextState.value }.first { it != animatingText }
                continue
            }
            if (streamingAppendedRange(animatingText, target) != null) {
                settledText = animatingText
                animatingText = target
                tailAlpha.snapTo(0f)
                tailAlpha.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = STREAMING_TAIL_FADE_MS, easing = StreamingEaseOut),
                )
                settledText = target
            } else {
                settledText = target
                animatingText = target
                if (tailAlpha.value != 1f) tailAlpha.snapTo(1f)
            }
        }
    }

    if (!active || base.length > STREAMING_MAX_TAIL_FADE_BASE_LENGTH) return base
    if (currentText != animatingText && !currentText.startsWith(animatingText)) return base

    val animatingRange = streamingAppendedRange(settledText, animatingText)
    val pendingRange = if (currentText != animatingText) {
        streamingAppendedRange(animatingText, currentText)
    } else {
        null
    }

    if (animatingRange == null && pendingRange == null) return base

    // 将透明度量化到有限阶梯，大幅降低 60/120Hz 动画期间 AnnotatedString 重建与 TextLayout 重排次数
    val quantizedAlpha by remember {
        derivedStateOf {
            val raw = tailAlpha.value.coerceIn(0f, 1f)
            if (raw >= 0.99f) 1f
            else ((raw * STREAMING_TAIL_FADE_STEPS).toInt() / STREAMING_TAIL_FADE_STEPS.toFloat()).coerceIn(0f, 0.9f)
        }
    }

    if (quantizedAlpha >= 1f && pendingRange == null) return base

    return remember(base, animatingRange, pendingRange, quantizedAlpha, textColor) {
        AnnotatedString.Builder(base).apply {
            if (animatingRange != null && animatingRange.first >= 0 && animatingRange.last < base.length && quantizedAlpha < 1f) {
                addStyle(
                    style = SpanStyle(color = textColor.copy(alpha = quantizedAlpha)),
                    start = animatingRange.first,
                    end = animatingRange.last + 1,
                )
            }
            if (pendingRange != null && pendingRange.first >= 0 && pendingRange.last < base.length) {
                addStyle(
                    style = SpanStyle(color = textColor.copy(alpha = 0f)),
                    start = pendingRange.first,
                    end = pendingRange.last + 1,
                )
            }
        }.toAnnotatedString()
    }
}
