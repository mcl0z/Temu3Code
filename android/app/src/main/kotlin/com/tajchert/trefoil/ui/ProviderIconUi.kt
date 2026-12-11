/* Provider marks and account stack adapted from T3 Code mobile (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.ui.platform.parsePlatformHexColor
import com.tajchert.trefoil.ui.platform.platformProviderColorPainter
import com.tajchert.trefoil.ui.platform.platformProviderMonoPainter

private val hexAccentColorRegex = Regex("#[0-9a-fA-F]{6}")

@Composable
internal fun ProviderMark(driver: String, description: String?, modifier: Modifier = Modifier) {
    val color = platformProviderColorPainter(driver)
    if (color != null) {
        Image(color, description, modifier)
        return
    }
    val mono = platformProviderMonoPainter(driver)
    if (mono != null) {
        Icon(
            mono,
            description,
            modifier,
            tint = if (driver == "claudeAgent") Color(0xFFD97757) else MaterialTheme.colorScheme.onSurface,
        )
    } else {
        Icon(Icons.Default.SmartToy, description, modifier, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val providerBadgeDriverPrefixRegex = Regex("^[\\s\\-_:()\\[\\]/]+|[\\s\\-_:()\\[\\]/]+$")

/** Two-character short tag distinguishing multiple accounts/instances under the same provider driver (e.g. "TO", "工作"). */
internal fun providerAccountBadgeText(provider: ProviderInstance): String {
    val display = providerDisplayName(provider).trim()
    val driverBase = when (provider.driver) {
        "codex" -> "Codex"
        "claudeAgent" -> "Claude"
        "opencode" -> "OpenCode"
        "cursor" -> "Grok Build"
        "antigravity" -> "Antigravity"
        "gemini" -> "Gemini"
        else -> provider.driver
    }
    val strippedDisplay = if (display.startsWith(driverBase, ignoreCase = true) && display.length > driverBase.length) {
        display.substring(driverBase.length).replace(providerBadgeDriverPrefixRegex, "").trim()
    } else {
        display
    }
    val candidate = strippedDisplay.takeIf { it.isNotEmpty() }
        ?: provider.authLabel?.trim()?.substringBefore('@')?.takeIf { it.isNotEmpty() }
        ?: provider.instanceId.removePrefix(provider.driver).replace(providerBadgeDriverPrefixRegex, "").takeIf { it.isNotEmpty() }
        ?: display
    val hasCjk = candidate.any { ch -> Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN }
    if (hasCjk) {
        return candidate.filter { !it.isWhitespace() && it !in "()[]-_:·" }.take(2).ifEmpty { providerInitials(candidate) }
    }
    return providerInitials(candidate).ifEmpty { candidate.take(2).uppercase(java.util.Locale.ROOT) }
}

internal fun shouldShowProviderAccountBadge(provider: ProviderInstance?, catalog: List<ProviderInstance>): Boolean {
    if (provider == null) return false
    val hasAccent = provider.accentColor?.trim()?.let { hexAccentColorRegex.matches(it) } == true
    return hasAccent || catalog.count { it.driver == provider.driver && (!provider.enabled || it.enabled) } > 1
}

/**
 * Provider icon with an optional bottom-end 2-char account badge (aligned with T3 Code's compact composer mark)
 * whenever the same provider driver has multiple configured accounts/instances or a custom accent color.
 */
@Composable
internal fun ProviderAccountMark(
    driver: String,
    provider: ProviderInstance?,
    catalog: List<ProviderInstance>,
    iconSize: Dp = 18.dp,
    badgeBorderColor: Color = Tf.colors.s1,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val showBadge = shouldShowProviderAccountBadge(provider, catalog)
    if (!showBadge || provider == null) {
        ProviderMark(driver, null, modifier.size(iconSize))
        return
    }
    val accent = provider.accentColor?.trim()?.takeIf { hexAccentColorRegex.matches(it) }?.let(::parsePlatformHexColor)
    val badgeBg = accent ?: c.s3
    val badgeFg = if (accent != null) {
        if (badgeBg.luminance() > 0.179f) Color.Black else Color.White
    } else {
        c.text
    }
    val tag = providerAccountBadgeText(provider)
    val density = LocalDensity.current
    val badgeFontSize = with(density) { minOf(7.5.sp.toDp(), 9.dp).toSp() }
    val badgeLineHeight = with(density) { minOf(9.sp.toDp(), 10.5.dp).toSp() }
    val slotW = iconSize + 6.dp
    val slotH = iconSize + 2.dp
    Box(modifier.widthIn(min = slotW).heightIn(min = slotH)) {
        ProviderMark(driver, null, Modifier.size(iconSize).align(Alignment.CenterStart))
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .background(badgeBg, RoundedCornerShape(999.dp))
                .border(BorderStroke(1.dp, badgeBorderColor), RoundedCornerShape(999.dp))
                .padding(horizontal = 3.dp, vertical = 0.5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = tag,
                fontSize = badgeFontSize,
                lineHeight = badgeLineHeight,
                fontWeight = FontWeight.Bold,
                color = badgeFg,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun ThreadProviderStack(stack: List<ProviderInstance>, catalog: List<ProviderInstance>) {
    if (stack.isEmpty()) return
    val current = stack.last()
    val displayName = providerDisplayName(current)
    val accent = current.accentColor?.trim()?.takeIf { hexAccentColorRegex.matches(it) }?.let(::parsePlatformHexColor)
    val showBadge = accent != null || catalog.count { it.driver == current.driver && (!current.enabled || it.enabled) } > 1
    Row(Modifier.semantics { contentDescription = "Agent: $displayName" }, verticalAlignment = Alignment.CenterVertically) {
        stack.dropLast(1).forEach { provider -> ProviderMark(provider.driver, null, Modifier.size(14.dp).alpha(.3f)) }
        // Fixed slot so the current agent mark lands in the same spot on every row, badge or not.
        Box(Modifier.size(24.dp)) {
            ProviderMark(current.driver, null, Modifier.size(20.dp).alpha(.85f).align(Alignment.Center))
            if (showBadge) {
                val background = accent ?: MaterialTheme.colorScheme.surfaceContainerHigh
                val foreground = if (background.luminance() > .179f) Color.Black else Color.White
                Text(providerInitials(displayName), Modifier.align(Alignment.BottomEnd).background(background, CircleShape).padding(horizontal = 2.dp),
                    fontSize = 7.sp, lineHeight = 9.sp, color = foreground)
            }
        }
    }
}
