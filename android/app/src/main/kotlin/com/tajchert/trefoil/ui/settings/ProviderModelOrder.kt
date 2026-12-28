package com.tajchert.trefoil.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.tr

/** Keep temporarily unavailable models at their previous rank when moving available ones. */
internal fun mergeModelOrder(saved: List<String>, ordered: List<String>): List<String> {
    val visible = ordered.toSet()
    val moves = ordered.iterator()
    return buildList {
        for (slug in saved.distinct()) add(if (slug in visible) moves.next() else slug)
        addAll(moves.asSequence())
    }
}

@Composable
internal fun ProviderModelOrder(
    instanceId: String,
    models: List<ModelOption>,
    saved: List<String>,
    actions: SettingsActions,
) {
    val catalog = remember(models) { models.associateBy { it.model } }
    if (catalog.size < 2 && saved.isEmpty()) return
    var editing by remember(instanceId, saved, catalog) { mutableStateOf(false) }
    TextButton(onClick = { editing = true }) { Text(tr("Model order", "模型排序")) }
    if (!editing) return
    val initial = remember(catalog, saved) { (saved.filter { it in catalog } + catalog.keys).distinct() }
    var order by remember(initial) { mutableStateOf(initial) }
    fun save(slugs: List<String>) {
        editing = false
        actions.onUpdateServerSettings(mapOf("setProviderModelOrder" to mapOf("provider" to instanceId, "modelOrder" to slugs)))
    }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text(tr("Model order", "模型排序")) },
        text = {
            Column {
                Text(tr("Sets the model family order in the picker. Versions stay grouped.",
                    "调整选择器中的模型系列顺序，同系列的版本仍会分组。"))
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    itemsIndexed(order, key = { _, slug -> slug }) { index, slug ->
                        fun move(by: Int) {
                            val from = order.indexOf(slug)
                            if (from >= 0 && from + by in order.indices) {
                                order = order.toMutableList().apply { add(from + by, removeAt(from)) }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(slug, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            TfIconButton(TfIcons.ArrowUp, tr("Move up $slug", "上移 $slug"), { move(-1) },
                                enabled = index > 0, iconSize = 18.dp)
                            TfIconButton(TfIcons.ArrowDown, tr("Move down $slug", "下移 $slug"), { move(1) },
                                enabled = index < order.lastIndex, iconSize = 18.dp)
                        }
                    }
                }
                if (saved.isNotEmpty()) TextButton(onClick = { save(emptyList()) }) {
                    Text(tr("Restore default order", "恢复默认顺序"))
                }
            }
        },
        dismissButton = { TextButton(onClick = { editing = false }) { Text(tr("Cancel", "取消")) } },
        confirmButton = {
            TextButton(enabled = order != initial, onClick = { save(mergeModelOrder(saved, order)) }) { Text(tr("Save", "保存")) }
        },
    )
}
