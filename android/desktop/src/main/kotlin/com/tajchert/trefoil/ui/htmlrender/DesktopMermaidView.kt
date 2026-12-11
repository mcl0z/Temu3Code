package com.tajchert.trefoil.ui.htmlrender

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TrefoilColors
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.buildMermaidHtml
import com.tajchert.trefoil.ui.tr
import java.awt.Desktop
import java.io.File

internal const val MERMAID_PLATFORM_IS_DESKTOP = true

private const val MERMAID_RESOURCE_PATH = "mermaid/mermaid.min.js"

private val mermaidTempDirLock = Any()

private fun ensureDesktopMermaidBundle(dir: File): File? = synchronized(mermaidTempDirLock) {
    if (!dir.exists() && !dir.mkdirs()) return null
    val jsFile = File(dir, "mermaid.min.js")
    if (jsFile.isFile && jsFile.length() > 0L) return jsFile
    val stream = Thread.currentThread().contextClassLoader?.getResourceAsStream(MERMAID_RESOURCE_PATH)
        ?: object {}.javaClass.classLoader?.getResourceAsStream(MERMAID_RESOURCE_PATH)
        ?: ClassLoader.getSystemResourceAsStream(MERMAID_RESOURCE_PATH)
        ?: return null
    return runCatching {
        val tmp = File(dir, "mermaid.min.js.part")
        stream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        if (!tmp.renameTo(jsFile)) {
            tmp.copyTo(jsFile, overwrite = true)
            tmp.delete()
        }
        jsFile.takeIf { it.isFile && it.length() > 0L }
    }.getOrNull()
}

/**
 * Writes an offline HTML page referencing the bundled local `mermaid.min.js` into a temp directory
 * and opens it in the system browser.
 */
internal fun platformOpenMermaidExternal(
    source: String,
    dark: Boolean,
    colors: TrefoilColors,
): Boolean = runCatching {
    val dir = File(System.getProperty("java.io.tmpdir"), "temu3code-mermaid")
    val jsFile = ensureDesktopMermaidBundle(dir) ?: return@runCatching false
    val html = buildMermaidHtml(
        source = source,
        dark = dark,
        colors = colors,
        scriptSrc = jsFile.name,
    )
    val htmlFile = File.createTempFile("mermaid-", ".html", dir).apply { deleteOnExit() }
    htmlFile.writeText(html, Charsets.UTF_8)
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(htmlFile.toURI())
        true
    } else {
        false
    }
}.getOrDefault(false)

/**
 * Desktop diagram surface: shows a themed inline preview card and opens the offline Mermaid HTML
 * in the system browser only when the user explicitly clicks "Open in Browser".
 */
@Composable
internal fun MermaidPlatformSurface(
    source: String,
    dark: Boolean,
    colors: TrefoilColors,
    fullScreen: Boolean,
    onContentHeight: (Float) -> Unit,
    onFailure: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val heightCallback by rememberUpdatedState(onContentHeight)
    var opened by remember(source) { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(source, fullScreen) {
        heightCallback(if (fullScreen) 240f else 180f)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = when (opened) {
                        true -> tr("Mermaid diagram opened in your system browser", "已在系统浏览器中打开 Mermaid 图表")
                        false -> tr("Could not open the system browser for this diagram", "无法调用系统浏览器打开该 Mermaid 图表")
                        null -> tr("Mermaid diagram ready · Open in browser to view", "Mermaid 图表已就绪 · 点击在浏览器中查看")
                    },
                    style = TrefoilType.rowTitle,
                    color = if (opened == false) c.red else c.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tr(
                        "Rendered offline with bundled Mermaid v11 · Theme: ${if (dark) "Dark" else "Light"}",
                        "使用本地内置 Mermaid v11 离线渲染 · 主题：${if (dark) "深色" else "浅色"}",
                    ),
                    style = TrefoilType.meta,
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(
                        onClick = { opened = platformOpenMermaidExternal(source, dark, colors) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.accent,
                            contentColor = c.onAccent,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Open in Browser", "在浏览器中打开"))
                    }
                }
            }
        }
    }
}
