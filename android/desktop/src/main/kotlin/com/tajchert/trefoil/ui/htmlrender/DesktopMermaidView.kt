package com.tajchert.trefoil.ui.htmlrender

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.tajchert.trefoil.ui.TrefoilColors
import com.tajchert.trefoil.ui.buildMermaidHtml
import java.awt.Desktop
import java.io.File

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
    val html = remember(source, dark, colors) {
        buildMermaidHtml(source, dark, colors, "mermaid.min.js")
    }
    DesktopPageSurface(
        html, "mermaid", htmlRenderTheme(colors), HtmlRenderNetworkAccess.Offline, fullScreen,
        onContentHeight, modifier, mermaid = true,
    ) { platformOpenMermaidExternal(source, dark, colors) }
}
