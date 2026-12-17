package com.tajchert.trefoil.ui.ports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.DiscoveredLocalServer
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.tr
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.TfTooltip

/**
 * Thread-header entry point for the ports screen: the globe and ":5173", or the globe and the count for several.
 * The full wording ("2 dev servers") is the content description and the tooltip.
 * [servers] are the ones owned by this thread; the chip draws nothing when there are none.
 */
@Composable
fun ThreadPortsChip(servers: List<DiscoveredLocalServer>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ports = chipPorts(servers)
    if (ports.isEmpty()) return
    val c = Tf.colors
    val label = if (ports.size == 1) ":${ports[0]}" else "${ports.size}"
    val description = if (ports.size == 1) tr("Dev server on port ${ports[0]}. Show dev servers.", "端口 ${ports[0]} 上的开发服务，查看开发服务。") else tr("${ports.size} dev servers running. Show dev servers.", "运行中的 ${ports.size} 个开发服务，查看开发服务。")
    TfTooltip(description) {
        Surface(
            onClick = onClick, shape = RoundedCornerShape(16.dp), color = c.s2, contentColor = c.text,
            modifier = modifier.padding(end = 2.dp).focusRing(RoundedCornerShape(16.dp)).handPointer().semantics { contentDescription = description; role = Role.Button },
        ) {
            Row(Modifier.height(32.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(TfIcons.Globe, null, Modifier.size(16.dp))
                RollingNumericText(label, style = TrefoilType.meta, color = c.text)
            }
        }
    }
}
