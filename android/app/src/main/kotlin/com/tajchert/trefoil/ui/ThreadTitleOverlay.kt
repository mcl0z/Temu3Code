package com.tajchert.trefoil.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.unit.toSize

// SharedTransitionLayout puts every descendant in lookahead, including recycled rows of
// the chat timeline. Keep both lists in normal layout and move just the two title layers.
@Composable
internal fun ThreadTitleHost(singlePane: Boolean, content: @Composable (ThreadTitleOverlay?) -> Unit) {
    if (!singlePane) return content(null)
    val overlay = remember { ThreadTitleOverlay() }
    Box(Modifier.drawWithContent {
        drawContent()
        overlay.draw(this)
    }) { content(overlay) }
}

internal val LocalThreadTitleLinks = compositionLocalOf<ThreadTitleLinks?> { null }

internal class ThreadTitleLinks(
    val overlay: ThreadTitleOverlay,
    val key: ConversationRouteKey,
    val chat: Boolean,
    val visibility: State<Float>,
) {
    var page by mutableStateOf<LayoutCoordinates?>(null)
    val trackPage = Modifier.onGloballyPositioned { page = it }
}

internal class ThreadTitleAnchor(val links: ThreadTitleLinks, val layer: GraphicsLayer) {
    var title by mutableStateOf<LayoutCoordinates?>(null)

    // The pages fill the same viewport. Work inside each page so its slide and depth
    // transforms are not applied a second time to the shared title.
    fun bounds(): Rect? {
        val parent = links.page ?: return null
        val child = title ?: return null
        if (!parent.isAttached || !child.isAttached || child.size.width == 0 || child.size.height == 0) return null
        return Rect(parent.localPositionOf(child, Offset.Zero), child.size.toSize())
    }
}

internal class ThreadTitleOverlay {
    private var row by mutableStateOf<ThreadTitleAnchor?>(null)
    private var header by mutableStateOf<ThreadTitleAnchor?>(null)

    fun attach(anchor: ThreadTitleAnchor) {
        if (anchor.links.chat) header = anchor else row = anchor
    }

    fun detach(anchor: ThreadTitleAnchor) {
        if (header === anchor) header = null
        if (row === anchor) row = null
    }

    val isTransitionActive: Boolean get() {
        val from = row ?: return false
        val to = header ?: return false
        return from.links.key == to.links.key && from.bounds() != null && to.bounds() != null
    }

    fun draws(anchor: ThreadTitleAnchor): Boolean = (anchor === row || anchor === header) && isTransitionActive

    fun draw(scope: DrawScope) {
        val from = row ?: return
        val to = header ?: return
        if (from.links.key != to.links.key) return
        val start = from.bounds() ?: return
        val end = to.bounds() ?: return
        val progress = to.links.visibility.value.coerceIn(0f, 1f)
        val bounds = lerp(start, end, progress)
        val fade = ((progress - 0.35f) / 0.3f).coerceIn(0f, 1f)
        fun paint(layer: GraphicsLayer, source: Rect, alpha: Float) {
            if (alpha <= 0f) return
            val scale = minOf(bounds.width / source.width, bounds.height / source.height)
            layer.alpha = alpha
            scope.withTransform({
                translate(bounds.left, bounds.center.y - source.height * scale / 2f)
                scale(scale, scale, Offset.Zero)
            }) { drawLayer(layer) }
        }
        paint(from.layer, start, 1f - fade)
        paint(to.layer, end, fade)
    }
}

internal fun Modifier.travelWithThread(environmentId: String?, threadId: String?): Modifier {
    if (threadId == null || environmentId == null) return this
    return wrapContentWidth(Alignment.Start).then(ThreadTitleElement(environmentId, threadId))
}

private data class ThreadTitleElement(val environmentId: String, val threadId: String) :
    ModifierNodeElement<ThreadTitleNode>() {
    override fun create() = ThreadTitleNode(this)
    override fun update(node: ThreadTitleNode) = node.update(this)
}

// Observe route changes here instead of subscribing every visible row to navigation.
// Only the selected title acquires a layer, and a recycled row releases it on detach.
private class ThreadTitleNode(private var key: ThreadTitleElement) : Modifier.Node(),
    CompositionLocalConsumerModifierNode, ObserverModifierNode, LayoutAwareModifierNode, DrawModifierNode {
    private var coordinates: LayoutCoordinates? = null
    private var anchor: ThreadTitleAnchor? = null

    override fun onAttach() = observeRoute()
    override fun onObservedReadsChanged() = observeRoute()

    fun update(value: ThreadTitleElement) {
        key = value
        if (isAttached) observeRoute()
    }

    private fun observeRoute() {
        var route: ThreadTitleLinks? = null
        observeReads { route = currentValueOf(LocalThreadTitleLinks) }
        val links = route?.takeIf { it.key.threadId == key.threadId && it.key.environmentId == key.environmentId }
        if (links === anchor?.links) return
        releaseAnchor()
        if (links != null) {
            val next = ThreadTitleAnchor(links, requireGraphicsContext().createGraphicsLayer())
            next.title = coordinates
            anchor = next
            links.overlay.attach(next)
        }
        invalidateDraw()
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        anchor?.title = coordinates
    }

    override fun onDetach() {
        releaseAnchor()
        coordinates = null
    }

    private fun releaseAnchor() {
        val old = anchor ?: return
        old.links.overlay.detach(old)
        requireGraphicsContext().releaseGraphicsLayer(old.layer)
        anchor = null
    }

    override fun ContentDrawScope.draw() {
        val current = anchor
        if (current != null && current.links.overlay.draws(current)) {
            current.layer.record { this@draw.drawContent() }
        } else {
            drawContent()
        }
    }
}
