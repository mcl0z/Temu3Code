package com.tajchert.trefoil.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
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

private const val STREAMING_FINISH_CATCHUP_BOOST = 2.4f

/** `easeOutCubic` opacity curve across the feather window `[0, 1]`. */
private fun easeFeatherAlpha(t: Float): Float {
    val clamped = t.coerceIn(0f, 1f)
    val inv = 1f - clamped
    return (1f - inv * inv * inv).coerceIn(0f, 1f)
}

/**
 * Pure monotonic wavefront tracker guaranteeing that every character's visible alpha is strictly
 * non-decreasing across frames, even when a new streaming chunk arrives while the previous chunk
 * is still mid-feather or has already settled:
 * - `[0, committedFloor)` is permanently locked at `alpha = 1f` (never flashes backward).
 * - `[committedFloor, prevTailEnd)` continues advancing via `prevTailHead` to completion.
 * - `[prevTailEnd, textLen)` advances smoothly via `revealHead`.
 */
internal class MonotonicWavefront(
    initialText: String,
    startFromZero: Boolean,
) {
    var lastText: String = if (startFromZero) "" else initialText
    var committedFloor: Int = if (startFromZero) 0 else initialText.length
    var prevTailEnd: Int = committedFloor
    var prevTailHead: Float = committedFloor.toFloat() + STREAMING_FEATHER_CHARS
    var revealHead: Float = if (startFromZero) 0f else initialText.length.toFloat() + STREAMING_FEATHER_CHARS

    fun snapToSettled(text: String) {
        val len = text.length
        val finish = len.toFloat() + STREAMING_FEATHER_CHARS
        lastText = text
        committedFloor = len
        prevTailEnd = len
        prevTailHead = finish
        revealHead = finish
    }

    fun onTextUpdate(target: String) {
        if (target == lastText) return
        val prev = lastText
        val prevLen = prev.length
        val targetLen = target.length
        if (targetLen > prevLen && fastStartsWithPrefix(target, prev)) {
            val prevFinish = prevLen.toFloat() + STREAMING_FEATHER_CHARS
            if (revealHead >= prevFinish - 0.05f) {
                // Previous text is already 100% opaque; lock it into committedFloor so newly
                // appended characters glide in from alpha 0 without darkening earlier text.
                committedFloor = maxOf(committedFloor, prevLen)
                prevTailEnd = committedFloor
                prevTailHead = committedFloor.toFloat() + STREAMING_FEATHER_CHARS
                revealHead = prevLen.toFloat()
            } else if (revealHead > prevLen.toFloat()) {
                // Previous tail is mid-feather; hand it off to prevTailHead so it continues rising
                // monotonically to 1f while revealHead starts the newly appended suffix at prevLen.
                val nextPrevHead = if (prevTailEnd > committedFloor) maxOf(prevTailHead, revealHead) else revealHead
                prevTailEnd = prevLen
                prevTailHead = nextPrevHead
                revealHead = prevLen.toFloat()
            }
            // If revealHead <= prevLen, the wavefront has not reached the old end yet: keep going seamlessly.
            lastText = target
        } else {
            snapToSettled(target)
        }
    }

    fun isSettled(targetLen: Int): Boolean {
        val finish = targetLen.toFloat() + STREAMING_FEATHER_CHARS
        return revealHead >= finish - 0.05f && prevTailEnd <= committedFloor
    }

    fun advance(dt: Float, targetLen: Int, finishBoost: Float = 1f): Boolean {
        val finishNow = targetLen.toFloat() + STREAMING_FEATHER_CHARS
        val textBacklog = (targetLen.toFloat() - revealHead).coerceAtLeast(0f)
        val speed = ((STREAMING_BASE_CHARS_PER_SEC + textBacklog * STREAMING_CATCHUP_GAIN) * finishBoost)
            .coerceAtMost(STREAMING_MAX_CHARS_PER_SEC * finishBoost)
        val delta = speed * dt
        revealHead = (revealHead + delta).coerceAtMost(finishNow)

        if (prevTailEnd > committedFloor) {
            val prevFinish = prevTailEnd.toFloat() + STREAMING_FEATHER_CHARS
            prevTailHead = (prevTailHead + delta).coerceAtMost(prevFinish)
            if (prevTailHead >= prevFinish - 0.05f) {
                committedFloor = maxOf(committedFloor, prevTailEnd)
                prevTailEnd = committedFloor
            }
        }
        if (prevTailEnd <= committedFloor) {
            val fullyRevealed = (revealHead - STREAMING_FEATHER_CHARS).toInt().coerceIn(0, targetLen)
            if (fullyRevealed > committedFloor) {
                committedFloor = fullyRevealed
                prevTailEnd = committedFloor
            }
        }
        if (isSettled(targetLen)) {
            committedFloor = targetLen
            prevTailEnd = targetLen
            prevTailHead = finishNow
            revealHead = finishNow
            return true
        }
        return false
    }
}

/**
 * Draw-phase streaming reveal state. Frame-by-frame wavefront states are read only inside
 * [Modifier.drawStreamingFeather], keeping streaming updates at 0 recompositions and 0 text relayouts.
 */
@Stable
internal class StreamingRevealState internal constructor(
    initialText: String,
    startFromZero: Boolean,
) {
    internal val wavefront = MonotonicWavefront(initialText, startFromZero)
    internal var revealHead: Float by mutableFloatStateOf(wavefront.revealHead)
    internal var committedFloor: Int by mutableIntStateOf(wavefront.committedFloor)
    internal var prevTailEnd: Int by mutableIntStateOf(wavefront.prevTailEnd)
    internal var prevTailHead: Float by mutableFloatStateOf(wavefront.prevTailHead)
    internal var isAnimating: Boolean by mutableStateOf(startFromZero && initialText.isNotEmpty())
    internal var lastSyncedText: String = wavefront.lastText

    internal fun publishFromWavefront(animating: Boolean) {
        revealHead = wavefront.revealHead
        committedFloor = wavefront.committedFloor
        prevTailEnd = wavefront.prevTailEnd
        prevTailHead = wavefront.prevTailHead
        lastSyncedText = wavefront.lastText
        if (isAnimating != animating) {
            isAnimating = animating
        }
    }

    internal fun isOverlayActive(text: String, active: Boolean, reducedMotion: Boolean): Boolean {
        if (reducedMotion || text.isEmpty() || text.length > STREAMING_MAX_TAIL_FADE_BASE_LENGTH) return false
        if (isAnimating) return true
        if (!active) return false
        val synced = lastSyncedText
        return text.length > synced.length && fastStartsWithPrefix(text, synced)
    }
}

/**
 * Creates a Draw-layer streaming feather reveal controller for [MarkdownContent] text nodes.
 * - Never triggers parent recompositions during 120Hz frame pacing.
 * - Preserves inline code rounded pills and colored spans untouched (feathers via Offscreen DstOut).
 * - When [active] turns `false` mid-feather (e.g. a paragraph stops being the last block), gracefully
 *   catches up to full opacity over a few frames instead of snapping half-transparent text to 100%.
 */
@Composable
internal fun rememberStreamingRevealState(
    text: String,
    active: Boolean,
    revealFromStartOnMount: Boolean = false,
    reducedMotion: Boolean = false,
): StreamingRevealState {
    val startFromZero = remember {
        !reducedMotion &&
            revealFromStartOnMount &&
            active &&
            text.isNotEmpty() &&
            text.length <= STREAMING_MAX_TAIL_FADE_BASE_LENGTH
    }
    val state = remember { StreamingRevealState(text, startFromZero) }
    val latestTextState = rememberUpdatedState(text)
    val latestActiveState = rememberUpdatedState(active)
    val latestReducedMotionState = rememberUpdatedState(reducedMotion)

    LaunchedEffect(state) {
        while (true) {
            if (latestReducedMotionState.value) {
                val latest = latestTextState.value
                state.wavefront.snapToSettled(latest)
                state.publishFromWavefront(animating = false)
                snapshotFlow { latestReducedMotionState.value }.first { !it }
                continue
            }

            val latest = latestTextState.value
            val isActive = latestActiveState.value
            if (latest.isEmpty() || latest.length > STREAMING_MAX_TAIL_FADE_BASE_LENGTH) {
                state.wavefront.snapToSettled(latest)
                state.publishFromWavefront(animating = false)
                snapshotFlow { latestTextState.value to latestActiveState.value }
                    .first { (t, a) -> t != latest || a != isActive }
                continue
            }

            if (isActive) {
                state.wavefront.onTextUpdate(latest)
            } else if (!state.isAnimating) {
                state.wavefront.snapToSettled(latest)
                state.publishFromWavefront(animating = false)
                snapshotFlow { latestActiveState.value to latestTextState.value }
                    .first { (a, t) -> a || t != latest }
                continue
            }

            if (state.wavefront.isSettled(latest.length)) {
                state.wavefront.snapToSettled(latest)
                state.publishFromWavefront(animating = false)
                snapshotFlow { latestTextState.value to latestActiveState.value }
                    .first { (t, a) -> t != latest || (a && !isActive) }
                continue
            }

            state.publishFromWavefront(animating = true)
            var prevFrameNanos = 0L
            while (true) {
                val frameNanos = withFrameNanos { it }
                if (latestReducedMotionState.value) {
                    state.wavefront.snapToSettled(latestTextState.value)
                    state.publishFromWavefront(animating = false)
                    break
                }
                val targetNow = latestTextState.value
                val activeNow = latestActiveState.value
                if (targetNow.isEmpty() || targetNow.length > STREAMING_MAX_TAIL_FADE_BASE_LENGTH) {
                    state.wavefront.snapToSettled(targetNow)
                    state.publishFromWavefront(animating = false)
                    break
                }
                if (activeNow) {
                    state.wavefront.onTextUpdate(targetNow)
                } else if (targetNow != state.wavefront.lastText) {
                    // Text still grew while finishing: honor monotonic update so it finishes cleanly.
                    state.wavefront.onTextUpdate(targetNow)
                }
                val dt = if (prevFrameNanos == 0L) {
                    0.016f
                } else {
                    ((frameNanos - prevFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                }
                prevFrameNanos = frameNanos
                val finishBoost = if (activeNow) 1f else STREAMING_FINISH_CATCHUP_BOOST
                val done = state.wavefront.advance(dt = dt, targetLen = targetNow.length, finishBoost = finishBoost)
                state.publishFromWavefront(animating = !done)
                if (done) break
            }
        }
    }

    return state
}

/**
 * Draw-layer streaming feather reveal modifier:
 * - Zero overhead (`Modifier` no-op) whenever [revealState] is null or [overlayActive] is false.
 * - While animating, composites the text + inline code pills into an Offscreen buffer and applies
 *   a smooth horizontal `BlendMode.DstOut` wavefront mask so colored links and rounded inline code
 *   pills fade in organically without any relayout or recomposition.
 */
internal fun Modifier.drawStreamingFeather(
    revealState: StreamingRevealState?,
    overlayActive: Boolean,
    layoutResultProvider: () -> TextLayoutResult?,
): Modifier {
    if (revealState == null || !overlayActive) return this
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val layout = layoutResultProvider() ?: return@drawWithContent
            drawStreamingFeatherMask(revealState, layout)
        }
}

private fun DrawScope.drawStreamingFeatherMask(
    state: StreamingRevealState,
    layout: TextLayoutResult,
) {
    val layoutText = layout.layoutInput.text.text
    val len = layoutText.length
    if (len == 0 || layout.lineCount == 0) return

    var effCommitted = state.committedFloor
    var effPrevEnd = state.prevTailEnd
    var effPrevHead = state.prevTailHead
    var effHead = state.revealHead

    // Guard the very first draw frame after a newly appended chunk before LaunchedEffect ticks.
    val syncedText = state.lastSyncedText
    val syncedLen = syncedText.length
    if (len > syncedLen && fastStartsWithPrefix(layoutText, syncedText)) {
        val syncedFinish = syncedLen.toFloat() + STREAMING_FEATHER_CHARS
        if (effHead >= syncedFinish - 0.05f) {
            effCommitted = maxOf(effCommitted, syncedLen)
            effPrevEnd = effCommitted
            effHead = syncedLen.toFloat()
        } else if (effHead > syncedLen.toFloat()) {
            effPrevHead = if (effPrevEnd > effCommitted) maxOf(effPrevHead, effHead) else effHead
            effPrevEnd = syncedLen
            effHead = syncedLen.toFloat()
        }
    }

    val clampedCommitted = effCommitted.coerceIn(0, len)
    val clampedPrevEnd = effPrevEnd.coerceIn(clampedCommitted, len)

    // 1. Previous tail finishing window [clampedCommitted, clampedPrevEnd).
    if (clampedPrevEnd > clampedCommitted) {
        val prevStart = maxOf(
            clampedCommitted,
            (effPrevHead - STREAMING_FEATHER_CHARS).toInt().coerceIn(0, clampedPrevEnd),
        )
        if (prevStart < clampedPrevEnd) {
            eraseFeatherCharRange(layout, layoutText, prevStart, clampedPrevEnd, effPrevHead)
        }
    }

    // 2. Active primary feather window [mainFeatherStart, mainFeatherEnd).
    val mainFeatherStart = maxOf(
        clampedPrevEnd,
        (effHead - STREAMING_FEATHER_CHARS).toInt().coerceIn(0, len),
    )
    val mainFeatherEnd = ceil(effHead).toInt().coerceIn(mainFeatherStart, len)
    if (mainFeatherStart < mainFeatherEnd) {
        eraseFeatherCharRange(layout, layoutText, mainFeatherStart, mainFeatherEnd, effHead)
    }

    // 3. Fully unrevealed suffix [mainFeatherEnd, len).
    if (mainFeatherEnd < len) {
        val firstHiddenLine = layout.getLineForOffset(mainFeatherEnd)
        val lineStart = layout.getLineStart(firstHiddenLine)
        val lineTop = (layout.getLineTop(firstHiddenLine) - 1f).coerceAtLeast(0f)
        val lineBottom = (layout.getLineBottom(firstHiddenLine) + 1f).coerceAtMost(size.height)
        val lineHeight = (lineBottom - lineTop).coerceAtLeast(0f)
        if (lineHeight > 0f) {
            if (mainFeatherEnd <= lineStart) {
                drawRect(
                    color = Color.Black,
                    topLeft = Offset(0f, lineTop),
                    size = Size(size.width, lineHeight),
                    blendMode = BlendMode.DstOut,
                )
            } else {
                val isRtl = layout.getParagraphDirection(firstHiddenLine) == ResolvedTextDirection.Rtl
                val lineEnd = layout.getLineEnd(firstHiddenLine, visibleEnd = true).coerceAtMost(len)
                var minLeft = Float.POSITIVE_INFINITY
                var maxRight = Float.NEGATIVE_INFINITY
                for (idx in mainFeatherEnd until lineEnd) {
                    val ch = layoutText[idx]
                    if (ch == '\n' || ch == '\r' || ch.isLowSurrogate()) continue
                    val box = layout.getBoundingBox(idx)
                    if (box.left < minLeft) minLeft = box.left
                    if (box.right > maxRight) maxRight = box.right
                }
                if (minLeft.isFinite() && maxRight.isFinite()) {
                    if (isRtl) {
                        val right = maxRight.coerceIn(0f, size.width)
                        if (right > 0f) {
                            drawRect(
                                color = Color.Black,
                                topLeft = Offset(0f, lineTop),
                                size = Size(right, lineHeight),
                                blendMode = BlendMode.DstOut,
                            )
                        }
                    } else {
                        val left = minLeft.coerceIn(0f, size.width)
                        val w = (size.width - left).coerceAtLeast(0f)
                        if (w > 0f) {
                            drawRect(
                                color = Color.Black,
                                topLeft = Offset(left, lineTop),
                                size = Size(w, lineHeight),
                                blendMode = BlendMode.DstOut,
                            )
                        }
                    }
                }
            }
        }
        val nextLine = firstHiddenLine + 1
        if (nextLine < layout.lineCount) {
            val nextTop = (layout.getLineTop(nextLine) - 1f).coerceAtLeast(0f)
            val remainingH = (size.height - nextTop).coerceAtLeast(0f)
            if (remainingH > 0f) {
                drawRect(
                    color = Color.Black,
                    topLeft = Offset(0f, nextTop),
                    size = Size(size.width, remainingH),
                    blendMode = BlendMode.DstOut,
                )
            }
        }
    }
}

private fun DrawScope.eraseFeatherCharRange(
    layout: TextLayoutResult,
    rawText: String,
    rangeStart: Int,
    rangeEnd: Int,
    headPos: Float,
) {
    val len = rawText.length
    val safeStart = rangeStart.coerceIn(0, len)
    val safeEnd = rangeEnd.coerceIn(safeStart, len)
    if (safeStart >= safeEnd) return

    val startLine = layout.getLineForOffset(safeStart)
    val endLine = layout.getLineForOffset(safeEnd - 1)
    val pillPadPx = 3.dp.toPx()

    for (line in startLine..endLine) {
        val lineStart = layout.getLineStart(line)
        val lineEnd = layout.getLineEnd(line, visibleEnd = true).coerceAtMost(len)
        val segStart = maxOf(safeStart, lineStart)
        val segEnd = minOf(safeEnd, lineEnd)
        if (segStart >= segEnd) continue

        var minLeft = Float.POSITIVE_INFINITY
        var maxRight = Float.NEGATIVE_INFINITY
        for (idx in segStart until segEnd) {
            val ch = rawText[idx]
            if (ch == '\n' || ch == '\r' || ch.isLowSurrogate()) continue
            val box = layout.getBoundingBox(idx)
            if (box.left < minLeft) minLeft = box.left
            if (box.right > maxRight) maxRight = box.right
        }
        if (!minLeft.isFinite() || !maxRight.isFinite()) continue

        val isRtl = layout.getParagraphDirection(line) == ResolvedTextDirection.Rtl
        val left = if (segStart == lineStart && !isRtl) 0f else minLeft.coerceAtLeast(0f)
        val right = if (segEnd >= lineEnd && !isRtl) {
            (maxRight + pillPadPx).coerceAtMost(size.width)
        } else {
            maxRight.coerceAtMost(size.width)
        }
        val segWidth = right - left
        if (segWidth < 0.5f) continue

        val top = (layout.getLineTop(line) - 1f).coerceAtLeast(0f)
        val bottom = (layout.getLineBottom(line) + 1f).coerceAtMost(size.height)
        val segHeight = bottom - top
        if (segHeight <= 0f) continue

        val span = (segEnd - segStart).toFloat()
        val e0 = 1f - easeFeatherAlpha((headPos - segStart) / STREAMING_FEATHER_CHARS)
        val e1 = 1f - easeFeatherAlpha((headPos - (segStart + span * 0.33f)) / STREAMING_FEATHER_CHARS)
        val e2 = 1f - easeFeatherAlpha((headPos - (segStart + span * 0.67f)) / STREAMING_FEATHER_CHARS)
        val e3 = 1f - easeFeatherAlpha((headPos - segEnd) / STREAMING_FEATHER_CHARS)
        if (e0 <= 0.004f && e1 <= 0.004f && e2 <= 0.004f && e3 <= 0.004f) continue

        val brush = Brush.horizontalGradient(
            0.00f to Color.Black.copy(alpha = e0),
            0.33f to Color.Black.copy(alpha = e1),
            0.67f to Color.Black.copy(alpha = e2),
            1.00f to Color.Black.copy(alpha = e3),
            startX = if (isRtl) right else left,
            endX = if (isRtl) left else right,
        )
        drawRect(
            brush = brush,
            topLeft = Offset(left, top),
            size = Size(segWidth, segHeight),
            blendMode = BlendMode.DstOut,
        )
    }
}

/**
 * Liquid-ink streaming text reveal: decouples bursty network token chunks from display frames using a
 * 120Hz `withFrameNanos` continuous cursor with proportional catch-up pacing and a monotonic
 * `easeOutCubic` feathered opacity wavefront. Preserves all existing inline spans and link annotations
 * on [base] with zero layout shift and zero backward flash when new chunks arrive.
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
    val startFromZero = remember {
        revealFromStartOnMount && active && currentText.isNotEmpty() && currentText.length <= STREAMING_MAX_TAIL_FADE_BASE_LENGTH
    }
    val wavefront = remember { MonotonicWavefront(currentText, startFromZero) }
    var revealHead by remember { mutableFloatStateOf(wavefront.revealHead) }
    var committedFloor by remember { mutableIntStateOf(wavefront.committedFloor) }
    var prevTailEnd by remember { mutableIntStateOf(wavefront.prevTailEnd) }
    var prevTailHead by remember { mutableFloatStateOf(wavefront.prevTailHead) }

    LaunchedEffect(active) {
        if (!active) {
            val latest = latestTextState.value
            wavefront.snapToSettled(latest)
            revealHead = wavefront.revealHead
            committedFloor = wavefront.committedFloor
            prevTailEnd = wavefront.prevTailEnd
            prevTailHead = wavefront.prevTailHead
            return@LaunchedEffect
        }
        while (true) {
            val latest = latestTextState.value
            wavefront.onTextUpdate(latest)
            revealHead = wavefront.revealHead
            committedFloor = wavefront.committedFloor
            prevTailEnd = wavefront.prevTailEnd
            prevTailHead = wavefront.prevTailHead
            if (wavefront.isSettled(latest.length)) {
                wavefront.snapToSettled(latest)
                revealHead = wavefront.revealHead
                committedFloor = wavefront.committedFloor
                prevTailEnd = wavefront.prevTailEnd
                prevTailHead = wavefront.prevTailHead
                snapshotFlow { latestTextState.value }.first { it != latest }
                continue
            }
            var prevFrameNanos = 0L
            while (true) {
                val frameNanos = withFrameNanos { it }
                val targetNow = latestTextState.value
                wavefront.onTextUpdate(targetNow)
                val dt = if (prevFrameNanos == 0L) {
                    0.016f
                } else {
                    ((frameNanos - prevFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                }
                prevFrameNanos = frameNanos
                val done = wavefront.advance(dt = dt, targetLen = targetNow.length)
                revealHead = wavefront.revealHead
                committedFloor = wavefront.committedFloor
                prevTailEnd = wavefront.prevTailEnd
                prevTailHead = wavefront.prevTailHead
                if (done) break
            }
        }
    }

    val len = base.length
    if (!active || len == 0 || len > STREAMING_MAX_TAIL_FADE_BASE_LENGTH) return base

    var effCommitted = committedFloor
    var effPrevEnd = prevTailEnd
    var effPrevHead = prevTailHead
    var effHead = revealHead

    val prevTracked = wavefront.lastText
    val prevLen = prevTracked.length
    if (len > prevLen && fastStartsWithPrefix(currentText, prevTracked)) {
        // Clamp monotonically on the first composition frame before LaunchedEffect wakes up,
        // preventing both a 1-frame opaque flash of new characters and backward flash of old text.
        val prevFinish = prevLen.toFloat() + STREAMING_FEATHER_CHARS
        if (effHead >= prevFinish - 0.05f) {
            effCommitted = maxOf(effCommitted, prevLen)
            effPrevEnd = effCommitted
            effHead = prevLen.toFloat()
        } else if (effHead > prevLen.toFloat()) {
            effPrevHead = if (effPrevEnd > effCommitted) maxOf(effPrevHead, effHead) else effHead
            effPrevEnd = prevLen
            effHead = prevLen.toFloat()
        }
    }

    val finishHead = len.toFloat() + STREAMING_FEATHER_CHARS
    val hasActivePrevTail = effPrevEnd > effCommitted && effPrevHead < effPrevEnd.toFloat() + STREAMING_FEATHER_CHARS - 0.05f
    if (!hasActivePrevTail && effHead >= finishHead - 0.05f) return base

    val quantizedHead = if (effHead >= finishHead - 0.25f) finishHead else (effHead * 4f).toInt() / 4f
    val quantizedPrevHead = if (!hasActivePrevTail) {
        effPrevEnd.toFloat() + STREAMING_FEATHER_CHARS
    } else {
        (effPrevHead * 4f).toInt() / 4f
    }
    if (!hasActivePrevTail && quantizedHead >= finishHead - 0.05f) return base

    val clampedCommitted = effCommitted.coerceIn(0, len)
    val clampedPrevEnd = effPrevEnd.coerceIn(clampedCommitted, len)
    val baseText = base.text

    val alphaStyles = remember(textColor) {
        Array(33) { step -> SpanStyle(color = textColor.copy(alpha = step / 32f)) }
    }

    return remember(base, clampedCommitted, clampedPrevEnd, quantizedPrevHead, quantizedHead, alphaStyles) {
        AnnotatedString.Builder(base).apply {
            fun applyFeatherRange(startRaw: Int, endRaw: Int, headPos: Float) {
                val startAligned = alignSurrogateStart(baseText, startRaw.coerceIn(0, len))
                val endAligned = alignSurrogateEnd(baseText, endRaw.coerceIn(startAligned, len)).coerceIn(startAligned, len)
                var i = startAligned
                while (i < endAligned) {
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
                    val eased = easeFeatherAlpha((headPos - center) / STREAMING_FEATHER_CHARS)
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
            }

            if (hasActivePrevTail) {
                val prevStart = maxOf(clampedCommitted, (quantizedPrevHead - STREAMING_FEATHER_CHARS).toInt().coerceIn(0, clampedPrevEnd))
                if (prevStart < clampedPrevEnd) {
                    applyFeatherRange(prevStart, clampedPrevEnd, quantizedPrevHead)
                }
            }

            val rawMainStart = maxOf(clampedPrevEnd, (quantizedHead - STREAMING_FEATHER_CHARS).toInt().coerceIn(0, len))
            val rawMainEnd = ceil(quantizedHead).toInt().coerceIn(rawMainStart, len)
            val alignedMainEnd = alignSurrogateEnd(baseText, rawMainEnd).coerceIn(rawMainStart, len)
            if (rawMainStart < alignedMainEnd) {
                applyFeatherRange(rawMainStart, alignedMainEnd, quantizedHead)
            }
            if (alignedMainEnd < len) {
                addStyle(
                    style = alphaStyles[0],
                    start = alignedMainEnd,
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
