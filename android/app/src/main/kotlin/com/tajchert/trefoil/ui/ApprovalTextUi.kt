/* Approval text safety adapted from T3 Code's PendingApprovalCard (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ApprovalTextPart
import com.tajchert.trefoil.core.model.approvalTextParts

/** The note between the two ends of an approval text too long to show whole. */
internal fun approvalHiddenNote(hidden: Int): String =
    "… %,d character%s in the middle %s not shown. The text ends with:".format(hidden, if (hidden == 1) "" else "s", if (hidden == 1) "is" else "are")

/**
 * An approval's command or detail with every character a screen would not draw named in amber (`U+202E`, `\r`), so a
 * hidden control or bidi character cannot disguise what is being approved. Text past the limit shows its beginning, a note,
 * and its end, each in its own scrolling box; the end opens on its last line.
 */
@Composable
internal fun ApprovalDetailText(detail: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val c = Tf.colors
    val scan = remember(detail) { approvalTextParts(detail) }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ApprovalTextBox(scan.parts, style, color, modifier, fromEnd = false)
            if (scan.hiddenLength > 0) {
                Text(approvalHiddenNote(scan.hiddenLength), style = MaterialTheme.typography.bodySmall, color = c.amber)
                ApprovalTextBox(scan.tail, style, color, modifier, fromEnd = true)
            }
        }
    }
}

@Composable
private fun ApprovalTextBox(parts: List<ApprovalTextPart>, style: TextStyle, color: Color, modifier: Modifier, fromEnd: Boolean) {
    val c = Tf.colors
    val text = remember(parts, c.amber) {
        buildAnnotatedString {
            parts.forEach { part ->
                if (part.named) withStyle(SpanStyle(color = c.amber, background = c.amber.copy(alpha = .14f))) { append(part.text) } else append(part.text)
            }
        }
    }
    val scroll = rememberScrollState()
    if (fromEnd) LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Box(modifier.heightIn(max = 160.dp).verticalScroll(scroll)) { Text(text, style = style, color = color) }
}
