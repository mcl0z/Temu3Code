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
import androidx.compose.runtime.remember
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

private val ProviderBadgePillShape = RoundedCornerShape(999.dp)

private fun isValidHexAccentColor(value: String): Boolean {
    if (value.length != 7 || value[0] != '#') return false
    for (i in 1..6) {
        val ch = value[i]
        val isHex = (ch in '0'..'9') || (ch in 'a'..'f') || (ch in 'A'..'F')
        if (!isHex) return false
    }
    return true
}

private fun parseValidHexAccentColor(raw: String?): Color? {
    val trimmed = raw?.trim() ?: return null
    if (!isValidHexAccentColor(trimmed)) return null
    return parsePlatformHexColor(trimmed)
}

private val KNOWN_PROVIDER_MARK_DRIVERS = setOf(
    "codex", "claudeAgent", "cursor", "grok", "xai",
    "opencode", "antigravity", "fx", "kiro", "muse", "pi", "acpRegistry",
)

/** Drivers that have a dedicated provider mark icon across Android and Desktop. */
internal fun hasKnownProviderMark(driver: String): Boolean = driver in KNOWN_PROVIDER_MARK_DRIVERS

/**
 * Strips volatile probe, status, update, and usage-limit fields from [providers], keeping only
 * identity and visual chrome fields so list rows, composer pills, and model catalogs ignore
 * periodic background `checkedAt`/`usageLimits` churn.
 */
internal fun stableProvidersForChrome(providers: List<ProviderInstance>): List<ProviderInstance> {
    if (providers.isEmpty()) return emptyList()
    return providers.map { p ->
        ProviderInstance(
            instanceId = p.instanceId,
            driver = p.driver,
            displayName = p.displayName,
            accentColor = p.accentColor,
            enabled = p.enabled,
            authLabel = p.authLabel,
        )
    }
}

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
    val hasAccent = provider.accentColor?.trim()?.let(::isValidHexAccentColor) == true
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
    val accent = remember(provider?.accentColor) { parseValidHexAccentColor(provider?.accentColor) }
    val showBadge = remember(provider, catalog, accent) {
        provider != null && (accent != null || catalog.count { it.driver == provider.driver && (!provider.enabled || it.enabled) } > 1)
    }
    if (!showBadge || provider == null) {
        ProviderMark(driver, null, modifier.size(iconSize))
        return
    }
    val badgeBg = accent ?: c.s3
    val badgeFg = remember(accent, badgeBg, c.text) {
        if (accent != null) {
            if (badgeBg.luminance() > 0.179f) Color.Black else Color.White
        } else {
            c.text
        }
    }
    val tag = remember(provider) { providerAccountBadgeText(provider) }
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
                .background(badgeBg, ProviderBadgePillShape)
                .border(BorderStroke(1.dp, badgeBorderColor), ProviderBadgePillShape)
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
internal fun ThreadProviderStack(
    stack: List<ProviderInstance>,
    catalog: List<ProviderInstance>,
    compactSingle: Boolean = false,
) {
    if (stack.isEmpty()) return
    val current = stack.last()
    val displayName = remember(current) { providerDisplayName(current) }
    val accent = remember(current.accentColor) { parseValidHexAccentColor(current.accentColor) }
    val hasMultipleDriverInstances = remember(current.driver, current.enabled, catalog) {
        catalog.count { it.driver == current.driver && (!current.enabled || it.enabled) } > 1
    }
    val showBadge = accent != null || hasMultipleDriverInstances
    val badgeInitials = remember(displayName, showBadge) {
        if (showBadge) providerInitials(displayName) else ""
    }
    if (compactSingle) {
        Box(
            Modifier
                .size(20.dp)
                .semantics { contentDescription = "Agent: $displayName" },
        ) {
            ProviderMark(current.driver, null, Modifier.size(16.dp).alpha(.88f).align(Alignment.Center))
            if (showBadge) {
                val background = accent ?: MaterialTheme.colorScheme.surfaceContainerHigh
                val foreground = remember(background) { if (background.luminance() > .179f) Color.Black else Color.White }
                Text(
                    badgeInitials,
                    Modifier.align(Alignment.BottomEnd).background(background, CircleShape).padding(horizontal = 2.dp),
                    fontSize = 6.5.sp,
                    lineHeight = 8.sp,
                    color = foreground,
                )
            }
        }
        return
    }
    Row(Modifier.semantics { contentDescription = "Agent: $displayName" }, verticalAlignment = Alignment.CenterVertically) {
        stack.dropLast(1).forEach { provider -> ProviderMark(provider.driver, null, Modifier.size(14.dp).alpha(.3f)) }
        // Fixed slot so the current agent mark lands in the same spot on every row, badge or not.
        Box(Modifier.size(24.dp)) {
            ProviderMark(current.driver, null, Modifier.size(20.dp).alpha(.85f).align(Alignment.Center))
            if (showBadge) {
                val background = accent ?: MaterialTheme.colorScheme.surfaceContainerHigh
                val foreground = remember(background) { if (background.luminance() > .179f) Color.Black else Color.White }
                Text(badgeInitials, Modifier.align(Alignment.BottomEnd).background(background, CircleShape).padding(horizontal = 2.dp),
                    fontSize = 7.sp, lineHeight = 9.sp, color = foreground)
            }
        }
    }
}
