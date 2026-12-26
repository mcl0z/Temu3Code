package com.tajchert.trefoil.ui.ports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.adaptive.LocalCompactHeight
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.platform.platformOpenExternalUrl
import com.tajchert.trefoil.ui.tr
import java.net.URI
import kotlinx.coroutines.delay

/** What the in-app browser does with a navigation request. */
internal sealed interface TunnelNavigation {
    data object Allow : TunnelNavigation
    data class External(val url: String) : TunnelNavigation
    data object Block : TunnelNavigation
}

internal fun tunnelNavigation(boundUrl: String, target: String, hasGesture: Boolean): TunnelNavigation {
    val bound = runCatching { URI(boundUrl) }.getOrNull() ?: return TunnelNavigation.Block
    val uri = runCatching { URI(target) }.getOrNull() ?: return TunnelNavigation.Block
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return TunnelNavigation.Block
    if (uri.rawUserInfo != null) return TunnelNavigation.Block
    val host = uri.host?.lowercase()?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return TunnelNavigation.Block
    if (isLoopbackName(host)) {
        val port = if (uri.port != -1) uri.port else if (scheme == "https") 443 else 80
        val boundPort = if (bound.port != -1) bound.port else 80
        val boundHost = bound.host?.lowercase()?.trimEnd('.')
        val allowedHost = host == "127.0.0.1" || (host == "localhost" && boundHost == "localhost")
        return if (scheme == "http" && allowedHost && port == boundPort) TunnelNavigation.Allow else TunnelNavigation.Block
    }
    return if (hasGesture) TunnelNavigation.External(target) else TunnelNavigation.Block
}

private fun isLoopbackName(host: String): Boolean {
    val bare = host.removePrefix("[").removeSuffix("]")
    if (bare == "localhost" || bare.endsWith(".localhost")) return true
    if (':' in bare) return bare == "::1" || bare == "::" || bare.startsWith("::ffff:127.") || bare == "0:0:0:0:0:0:0:1"
    val octets = bare.split('.')
    if (octets.size == 4 && octets.all { it.isNotEmpty() && it.all(Char::isDigit) }) {
        return octets[0] == "127" || octets.all { it == "0" }
    }
    return false
}

/**
 * Desktop replacement for the Android WebView tunnel browser.
 * Shows the forwarded local URL with explicit controls to open in the system browser, go back,
 * or stop the forward (when [onStop] is provided), without auto-launching duplicate browser tabs on revisit.
 */
@Composable
fun TunnelBrowserScreen(
    url: String,
    title: String,
    onBack: () -> Unit,
    onOpenExternal: () -> Unit,
    modifier: Modifier = Modifier,
    singleToolbar: Boolean = false,
    browserActions: (@Composable RowScope.() -> Unit)? = null,
    panelToolbar: Boolean = false,
    onStop: (() -> Unit)? = null,
) {
    val c = Tf.colors
    val compactHeight = LocalCompactHeight.current
    val clipboard = LocalClipboardManager.current
    val resolvedTitle = title.ifBlank { tr("Forwarded server", "已转发服务") }
    val addressLabel = tr("Address", "地址")
    var opened by remember(url) { mutableStateOf<Boolean?>(null) }
    var copied by remember(url) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    PlatformBackHandler(enabled = true, onBack = onBack)

    val openBrowser: () -> Unit = {
        opened = platformOpenExternalUrl(url)
    }
    val copyUrl: () -> Unit = {
        clipboard.setText(AnnotatedString(url))
        copied = true
    }

    Column(modifier.fillMaxSize().background(c.screenBg)) {
        if (singleToolbar) {
            Row(
                Modifier.fillMaxWidth().height(if (compactHeight) 48.dp else 52.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(Modifier.weight(1f).padding(horizontal = 8.dp), shape = RoundedCornerShape(18.dp), color = c.s2) {
                    Row(
                        Modifier.heightIn(min = 36.dp).padding(horizontal = 12.dp).semantics { contentDescription = "$addressLabel $url" },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(TfIcons.Globe, null, Modifier.size(14.dp), tint = c.muted)
                        Text(url, Modifier.weight(1f), style = TrefoilType.mono, color = c.text, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    }
                }
                browserActions?.invoke(this)
                TfIconButton(Icons.AutoMirrored.Filled.OpenInNew, tr("Open in browser", "在浏览器中打开"), openBrowser, tint = c.text, iconSize = 22.dp)
                TfIconButton(TfIcons.Close, tr("Close", "关闭"), onBack, tint = c.text, iconSize = 22.dp)
            }
        } else if (panelToolbar) {
            Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TfIconButton(Icons.AutoMirrored.Filled.ArrowBack, tr("Back", "返回"), onBack, tint = c.text, iconSize = 22.dp)
                Surface(Modifier.weight(1f).padding(horizontal = 4.dp), shape = RoundedCornerShape(18.dp), color = c.s2) {
                    Row(
                        Modifier.heightIn(min = 36.dp).padding(horizontal = 12.dp).semantics { contentDescription = "$addressLabel $url" },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(TfIcons.Globe, null, Modifier.size(14.dp), tint = c.muted)
                        Text(url, Modifier.weight(1f), style = TrefoilType.mono, color = c.text, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    }
                }
                browserActions?.invoke(this)
                TfIconButton(Icons.AutoMirrored.Filled.OpenInNew, tr("Open in browser", "在浏览器中打开"), openBrowser, tint = c.text, iconSize = 22.dp)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (compactHeight) 48.dp else 56.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TfIconButton(TfIcons.Close, tr("Close", "关闭"), onBack, tint = c.text, iconSize = 22.dp)
                Text(resolvedTitle, Modifier.weight(1f).padding(start = 4.dp), style = TrefoilType.rowTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                browserActions?.invoke(this)
                TfIconButton(Icons.AutoMirrored.Filled.OpenInNew, tr("Open in browser", "在浏览器中打开"), openBrowser, tint = c.text, iconSize = 22.dp)
            }
        }
        HorizontalDivider(color = c.line)
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = c.s1,
                contentColor = c.text,
                border = BorderStroke(1.dp, c.line),
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(40.dp).background(c.s2, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(TfIcons.Globe, null, Modifier.size(20.dp), tint = c.accent)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(resolvedTitle, style = TrefoilType.rowTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val statusText = when (opened) {
                                true -> tr("Opened in your system browser", "已在系统默认浏览器中打开")
                                false -> tr("Tunnel ready · Unable to launch browser", "隧道已就绪 · 未能拉起系统浏览器")
                                null -> tr("Tunnel ready · Click below to open in browser", "隧道已就绪 · 点击下方按钮在浏览器中打开")
                            }
                            Text(
                                text = statusText,
                                style = TrefoilType.meta,
                                color = if (opened == false) c.amber else c.green,
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = c.s2,
                        border = BorderStroke(1.dp, c.line),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SelectionContainer(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = url,
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    style = TrefoilType.mono,
                                    color = c.text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TfIconButton(
                                icon = if (copied) TfIcons.Check else Icons.Default.ContentCopy,
                                label = if (copied) tr("Copied", "已复制") else tr("Copy URL", "复制链接"),
                                onClick = copyUrl,
                                tint = if (copied) c.green else c.muted,
                                iconSize = 18.dp,
                                tooltip = if (copied) tr("Copied", "已复制") else tr("Copy URL", "复制链接"),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(onClick = onBack) {
                            Text(tr("Back", "返回"))
                        }
                        OutlinedButton(onClick = copyUrl) {
                            Icon(
                                imageVector = if (copied) TfIcons.Check else Icons.Default.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (copied) c.green else c.text,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (copied) tr("Copied", "已复制") else tr("Copy URL", "复制链接"),
                                color = if (copied) c.green else c.text,
                            )
                        }
                        if (onStop != null) {
                            OutlinedButton(
                                onClick = onStop,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = c.red),
                                border = BorderStroke(1.dp, c.red.copy(alpha = 0.5f)),
                            ) {
                                Text(tr("Stop forward", "停止转发"))
                            }
                        }
                        Button(
                            onClick = openBrowser,
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Open in Browser", "在浏览器中打开"))
                        }
                    }
                }
            }
        }
    }
}
