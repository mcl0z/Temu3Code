package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.htmlrender.MERMAID_PLATFORM_IS_DESKTOP
import com.tajchert.trefoil.ui.htmlrender.MermaidPlatformSurface
import com.tajchert.trefoil.ui.htmlrender.platformOpenMermaidExternal
import kotlinx.coroutines.delay
import java.util.UUID

internal const val MERMAID_MIN_INLINE_HEIGHT_DP = 180f
internal const val MERMAID_MAX_INLINE_HEIGHT_DP = 520f

private val mermaidWhitespaceRegex = Regex("\\s+")

/** Returns true when a fenced code block language declares a Mermaid diagram. */
internal fun isMermaidLanguage(rawInfo: String): Boolean {
    val first = rawInfo.trim().split(mermaidWhitespaceRegex).firstOrNull().orEmpty().substringBefore(':')
    return first.equals("mermaid", ignoreCase = true)
}

@Immutable
internal data class MermaidSummary(
    val diagramType: String,
    val lineCount: Int,
)

private val knownMermaidDirectives = listOf(
    "flowchart" to "flowchart",
    "graph" to "flowchart",
    "sequencediagram" to "sequenceDiagram",
    "classdiagram" to "classDiagram",
    "statediagram-v2" to "stateDiagram",
    "statediagram" to "stateDiagram",
    "erdiagram" to "erDiagram",
    "gantt" to "gantt",
    "pie" to "pie",
    "journey" to "journey",
    "gitgraph" to "gitGraph",
    "mindmap" to "mindmap",
    "timeline" to "timeline",
    "quadrantchart" to "quadrantChart",
    "sankey-beta" to "sankey",
    "xychart-beta" to "xychart",
    "block-beta" to "block",
    "architecture-beta" to "architecture",
    "c4context" to "C4Context",
)

internal fun summarizeMermaid(source: String): MermaidSummary {
    val lines = source.lines()
    val firstDirective = lines
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() && !it.startsWith("%%") }
        .orEmpty()
        .split(mermaidWhitespaceRegex)
        .firstOrNull()
        .orEmpty()
        .lowercase()
    val diagramType = knownMermaidDirectives.firstOrNull { (prefix, _) -> firstDirective == prefix }?.second ?: "diagram"
    return MermaidSummary(diagramType = diagramType, lineCount = countCodeLines(source))
}

/**
 * Enforces the performance budget of at most 1 active Mermaid diagram renderer at a time across the app.
 * Activating a new Mermaid card automatically switches any previously active card back to Source view so
 * its WebView is immediately released.
 */
internal object ActiveMermaidSlot {
    var activeId by mutableStateOf<String?>(null)
        private set

    fun activate(id: String) {
        activeId = id
    }

    fun deactivate(id: String) {
        if (activeId == id) activeId = null
    }

    fun isActive(id: String): Boolean = activeId == id

    fun clearForTest() {
        activeId = null
    }
}

private fun Color.toCssHex(): String = String.format("#%06x", toArgb() and 0xFFFFFF)

/** Encodes a string as a JSON string literal safe for embedding inside a `<script type="application/json">` tag. */
internal fun escapeJsonScriptString(value: String): String = buildString(value.length + 16) {
    append('"')
    for (ch in value) {
        when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '<' -> append("\\u003c")
            '>' -> append("\\u003e")
            '&' -> append("\\u0026")
            '\u2028' -> append("\\u2028")
            '\u2029' -> append("\\u2029")
            else -> if (ch.code < 0x20) append(String.format("\\u%04x", ch.code)) else append(ch)
        }
    }
    append('"')
}

/**
 * Builds an offline self-contained HTML page that renders [source] with local `mermaid.min.js`.
 * Follows light/dark app theme initially and reacts to live `ui/notifications/host-context-changed` messages.
 */
internal fun buildMermaidHtml(
    source: String,
    dark: Boolean,
    colors: TrefoilColors,
    scriptSrc: String,
): String {
    val bgHex = colors.bg.toCssHex()
    val surfaceHex = colors.s1.toCssHex()
    val borderHex = colors.line.toCssHex()
    val textHex = colors.text.toCssHex()
    val mutedHex = colors.muted.toCssHex()
    val accentHex = colors.accent.toCssHex()
    val errHex = colors.red.toCssHex()
    val encodedSource = escapeJsonScriptString(source)
    val initialTheme = if (dark) "dark" else "default"

    return """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0" />
<title>Mermaid Diagram</title>
<style>
  :root {
    color-scheme: ${if (dark) "dark" else "light"};
    --bg: $bgHex;
    --surface: $surfaceHex;
    --border: $borderHex;
    --text: $textHex;
    --muted: $mutedHex;
    --accent: $accentHex;
    --error: $errHex;
  }
  * { box-sizing: border-box; }
  html, body {
    margin: 0;
    padding: 0;
    background: var(--bg);
    color: var(--text);
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", system-ui, sans-serif;
  }
  #wrap {
    padding: 16px;
    display: flex;
    justify-content: center;
    align-items: flex-start;
    min-height: 120px;
    overflow-x: auto;
  }
  #diagram svg {
    max-width: 100%;
    height: auto;
    display: block;
  }
  #error {
    display: none;
    margin: 12px;
    padding: 12px 14px;
    border-radius: 10px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--error);
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 12px;
    white-space: pre-wrap;
    word-break: break-word;
  }
</style>
<script id="mermaid-source" type="application/json">$encodedSource</script>
<script src="$scriptSrc"></script>
</head>
<body>
<div id="wrap"><div id="diagram"></div></div>
<pre id="error"></pre>
<script>
(function() {
  var srcEl = document.getElementById('mermaid-source');
  var source = '';
  try { source = JSON.parse(srcEl ? srcEl.textContent : '""'); } catch (e) { source = ''; }
  var renderSeq = 0;
  var currentDark = ${if (dark) "true" else "false"};

  function notifyHeight() {
    var bridge = window.TrefoilHtmlRender;
    if (!bridge || !bridge.postMessage) return;
    var r = document.documentElement;
    var h = Math.ceil(Math.max(r.scrollHeight, document.body ? document.body.scrollHeight : 0, 120));
    bridge.postMessage(String(h));
  }

  function showError(msg) {
    var err = document.getElementById('error');
    var diag = document.getElementById('diagram');
    if (diag) diag.innerHTML = '';
    if (err) {
      err.textContent = String(msg || 'Mermaid syntax error');
      err.style.display = 'block';
    }
    notifyHeight();
  }

  async function renderDiagram(isDark) {
    currentDark = !!isDark;
    if (!window.mermaid) {
      showError('Mermaid renderer script is unavailable.');
      return;
    }
    var seq = ++renderSeq;
    var err = document.getElementById('error');
    var diag = document.getElementById('diagram');
    if (err) err.style.display = 'none';
    try {
      window.mermaid.initialize({
        startOnLoad: false,
        securityLevel: 'strict',
        theme: currentDark ? 'dark' : 'default',
        fontFamily: '-apple-system, BlinkMacSystemFont, "Segoe UI", system-ui, sans-serif'
      });
      var out = await window.mermaid.render('mermaid-svg-' + seq, source);
      if (seq !== renderSeq) return;
      if (diag) {
        diag.innerHTML = out.svg || '';
        if (typeof out.bindFunctions === 'function') out.bindFunctions(diag);
      }
      requestAnimationFrame(notifyHeight);
    } catch (e) {
      if (seq !== renderSeq) return;
      showError(e && (e.str || e.message) ? (e.str || e.message) : String(e));
    }
  }

  window.addEventListener('message', function(ev) {
    var data = ev && ev.data;
    if (!data || data.method !== 'ui/notifications/host-context-changed' || !data.params) return;
    var p = data.params;
    var vars = p.styles && p.styles.variables;
    if (vars) {
      var root = document.documentElement.style;
      if (vars['--background']) root.setProperty('--bg', vars['--background']);
      if (vars['--card']) root.setProperty('--surface', vars['--card']);
      if (vars['--border']) root.setProperty('--border', vars['--border']);
      if (vars['--foreground']) root.setProperty('--text', vars['--foreground']);
      if (vars['--muted-foreground']) root.setProperty('--muted', vars['--muted-foreground']);
      if (vars['--accent']) root.setProperty('--accent', vars['--accent']);
      if (vars['--destructive']) root.setProperty('--error', vars['--destructive']);
    }
    var nextDark = p.theme === 'dark';
    document.documentElement.style.colorScheme = nextDark ? 'dark' : 'light';
    if (nextDark !== currentDark) {
      renderDiagram(nextDark);
    }
  });

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', function() { renderDiagram(${if (initialTheme == "dark") "true" else "false"}); });
  } else {
    renderDiagram(${if (initialTheme == "dark") "true" else "false"});
  }
})();
</script>
</body>
</html>"""
}

@Composable
internal fun MermaidBlockCard(
    code: String,
    closed: Boolean,
    streaming: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val slotId = rememberSaveable { UUID.randomUUID().toString() }
    val summary = remember(code) { summarizeMermaid(code) }
    val plan = rememberCodeCollapsePlan(code, streaming = streaming)
    var sourceExpanded by rememberSaveable { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    var inlineHeightDp by remember(code) { mutableFloatStateOf(240f) }
    var failed by remember(code) { mutableStateOf(false) }

    val canRenderDiagram = !streaming || closed
    val showDiagram by remember(slotId, canRenderDiagram) {
        derivedStateOf { canRenderDiagram && ActiveMermaidSlot.isActive(slotId) }
    }

    DisposableEffect(slotId) {
        onDispose { ActiveMermaidSlot.deactivate(slotId) }
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column(Modifier.fillMaxWidth()) {
            // Header: mermaid badge + diagram type & lines | [Source | Diagram] + action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.s2.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "mermaid",
                        style = TrefoilType.mono.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        color = c.blue,
                        maxLines = 1,
                        modifier = Modifier
                            .background(c.s2, RoundedCornerShape(6.dp))
                            .border(1.dp, c.line, RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                    val lineLabel = if (summary.lineCount == 1) tr("1 line", "1 行") else tr("${summary.lineCount} lines", "${summary.lineCount} 行")
                    Text(
                        text = "${summary.diagramType} · $lineLabel",
                        style = TrefoilType.mono.copy(fontSize = 11.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                MermaidModeToggle(
                    showDiagram = showDiagram,
                    diagramEnabled = canRenderDiagram,
                    onSelectSource = { ActiveMermaidSlot.deactivate(slotId) },
                    onSelectDiagram = {
                        if (canRenderDiagram) {
                            failed = false
                            ActiveMermaidSlot.activate(slotId)
                        }
                    },
                )

                if (showDiagram) {
                    CodeHeaderActionButton(
                        icon = CodeBlockIcons.FullScreen,
                        label = if (MERMAID_PLATFORM_IS_DESKTOP) tr("Browser", "浏览器") else tr("Full", "全屏"),
                        selected = false,
                        onClick = {
                            if (MERMAID_PLATFORM_IS_DESKTOP) {
                                platformOpenMermaidExternal(code, c.isDark, c)
                            } else {
                                fullScreen = true
                            }
                        },
                    )
                } else {
                    CodeHeaderActionButton(
                        icon = if (copied) TfIcons.Check else Icons.Default.ContentCopy,
                        label = if (copied) tr("Copied", "已复制") else tr("Copy", "复制"),
                        selected = copied,
                        onClick = {
                            clipboard.setText(AnnotatedString(code))
                            copied = true
                        },
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))

            if (!showDiagram) {
                CodeBlockBody(
                    code = code,
                    language = "mermaid",
                    plan = plan,
                    expanded = sourceExpanded,
                    onToggleExpanded = { sourceExpanded = !sourceExpanded },
                    wrapLines = false,
                    highlightEnabled = shouldHighlightCodeBlock(streaming = streaming, closed = closed),
                )
            } else if (failed) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 110.dp)
                        .background(c.bg)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tr("Unable to render this Mermaid diagram. Switch back to Source to inspect it.", "无法渲染该 Mermaid 图表，请切回源码查看。"),
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                }
            } else {
                val clampedHeight = inlineHeightDp.coerceIn(MERMAID_MIN_INLINE_HEIGHT_DP, MERMAID_MAX_INLINE_HEIGHT_DP)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(clampedHeight.dp)
                        .background(c.bg),
                ) {
                    MermaidPlatformSurface(
                        source = code,
                        dark = c.isDark,
                        colors = c,
                        fullScreen = false,
                        onContentHeight = { h -> inlineHeightDp = h },
                        onFailure = { failed = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    if (fullScreen && !MERMAID_PLATFORM_IS_DESKTOP) {
        MermaidFullScreenDialog(
            source = code,
            summary = summary,
            onDismiss = { fullScreen = false },
        )
    }
}

@Composable
private fun MermaidModeToggle(
    showDiagram: Boolean,
    diagramEnabled: Boolean,
    onSelectSource: () -> Unit,
    onSelectDiagram: () -> Unit,
) {
    val c = Tf.colors
    val outerShape = RoundedCornerShape(7.dp)
    Row(
        modifier = Modifier
            .clip(outerShape)
            .background(c.s2)
            .border(1.dp, c.line, outerShape)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MermaidSegmentItem(
            label = tr("Source", "源码"),
            selected = !showDiagram,
            enabled = true,
            onClick = onSelectSource,
        )
        MermaidSegmentItem(
            label = tr("Diagram", "图表"),
            selected = showDiagram,
            enabled = diagramEnabled,
            onClick = onSelectDiagram,
        )
    }
}

@Composable
private fun MermaidSegmentItem(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(5.dp)
    val bg = if (selected) c.s3 else Color.Transparent
    val fg = when {
        !enabled -> c.muted.copy(alpha = 0.45f)
        selected -> c.text
        else -> c.muted
    }
    Text(
        text = label,
        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal),
        color = fg,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .then(if (enabled) Modifier.handPointer().clickable(role = Role.Tab, onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun MermaidFullScreenDialog(
    source: String,
    summary: MermaidSummary,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val c = Tf.colors
        var failed by remember { mutableStateOf(false) }
        Surface(Modifier.fillMaxSize(), color = c.bg, contentColor = c.text) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .background(c.s1)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TfIconButton(Icons.Default.Close, tr("Close", "关闭"), onDismiss, tint = c.text)
                    Text(
                        text = "Mermaid · ${summary.diagramType}",
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                        style = TrefoilType.rowTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(color = c.line)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (failed) {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = tr("Unable to render this Mermaid diagram.", "无法渲染该 Mermaid 图表。"),
                                style = TrefoilType.meta,
                                color = c.muted,
                            )
                        }
                    } else {
                        MermaidPlatformSurface(
                            source = source,
                            dark = c.isDark,
                            colors = c,
                            fullScreen = true,
                            onContentHeight = {},
                            onFailure = { failed = true },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}
