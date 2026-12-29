package com.tajchert.trefoil.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.adaptive.zoomedWindowSizeDp
import kotlinx.coroutines.flow.first

// Read the animated inset in measurement. Rows keep their composition, and the list
// can reuse its measurement whenever the keyboard leaves at least 250 dp available.
@Composable
internal fun Modifier.composerMenuHeight(
    windowHeight: Dp = zoomedWindowSizeDp().height,
    ime: WindowInsets = WindowInsets.ime,
): Modifier = layout { measurable, constraints ->
    val available = windowHeight - ime.getBottom(this).toDp() - 150.dp
    val height = available.coerceIn(96.dp, 250.dp).roundToPx()
        .coerceIn(constraints.minHeight, constraints.maxHeight)
    val child = measurable.measure(constraints.copy(maxHeight = height))
    layout(child.width, child.height) { child.placeRelative(0, 0) }
}

@Composable
internal fun KeepMenuSelectionVisible(list: LazyListState, selected: Int, rowCount: Int) {
    LaunchedEffect(list, selected, rowCount) {
        if (selected !in 0 until rowCount) return@LaunchedEffect
        // A new result set can arrive before its rows are measured. Do not start a
        // scroll against an empty layout or move a visible selection past its header.
        val info = snapshotFlow { list.layoutInfo }.first {
            it.totalItemsCount == rowCount && it.visibleItemsInfo.isNotEmpty()
        }
        val visible = info.visibleItemsInfo.any {
            it.index == selected && it.offset >= info.viewportStartOffset &&
                it.offset + it.size <= info.viewportEndOffset
        }
        if (!visible) list.animateScrollToItem(selected)
    }
}
