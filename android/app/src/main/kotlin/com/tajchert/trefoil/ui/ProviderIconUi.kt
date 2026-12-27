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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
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
    "githubCopilot", "github_copilot", "copilot",
)

private val GitHubCopilotMark: ImageVector by lazy {
    ImageVector.Builder("github_copilot", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(
            pathData = PathParser().parsePathString(
                "M23.922 16.992c-.861 1.495-5.859 5.023-11.922 5.023-6.063 0-11.061-3.528-11.922-5.023A.641.641 0 0 1 0 16.736v-2.869a.841.841 0 0 1 .053-.22c.372-.935 1.347-2.292 2.605-2.656.167-.429.414-1.055.644-1.517a10.195 10.195 0 0 1-.052-1.086c0-1.331.282-2.499 1.132-3.368.397-.406.89-.717 1.474-.952 1.399-1.136 3.392-2.093 6.122-2.093 2.731 0 4.767.957 6.166 2.093.584.235 1.077.546 1.474.952.85.869 1.132 2.037 1.132 3.368 0 .368-.014.733-.052 1.086.23.462.477 1.088.644 1.517 1.258.364 2.233 1.721 2.605 2.656a.832.832 0 0 1 .053.22v2.869a.641.641 0 0 1-.078.256ZM12.172 11h-.344a4.323 4.323 0 0 1-.355.508C10.703 12.455 9.555 13 7.965 13c-1.725 0-2.989-.359-3.782-1.259a2.005 2.005 0 0 1-.085-.104L4 11.741v6.585c1.435.779 4.514 2.179 8 2.179 3.486 0 6.565-1.4 8-2.179v-6.585l-.098-.104s-.033.045-.085.104c-.793.9-2.057 1.259-3.782 1.259-1.59 0-2.738-.545-3.508-1.492a4.323 4.323 0 0 1-.355-.508h-.016.016Zm.641-2.935c.136 1.057.403 1.913.878 2.497.442.544 1.134.938 2.344.938 1.573 0 2.292-.337 2.657-.751.384-.435.558-1.15.558-2.361 0-1.14-.243-1.847-.705-2.319-.477-.488-1.319-.862-2.824-1.025-1.487-.161-2.192.138-2.533.529-.269.307-.437.808-.438 1.578v.021c0 .265.021.562.063.893Zm-1.626 0c.042-.331.063-.628.063-.894v-.02c-.001-.77-.169-1.271-.438-1.578-.341-.391-1.046-.69-2.533-.529-1.505.163-2.347.537-2.824 1.025-.462.472-.705 1.179-.705 2.319 0 1.211.175 1.926.558 2.361.365.414 1.084.751 2.657.751 1.21 0 1.902-.394 2.344-.938.475-.584.742-1.44.878-2.497Z",
            ).toNodes(),
            fill = SolidColor(Color.White),
        )
        addPath(
            pathData = PathParser().parsePathString(
                "M14.5 14.25a1 1 0 0 1 1 1v2a1 1 0 0 1-2 0v-2a1 1 0 0 1 1-1Zm-5 0a1 1 0 0 1 1 1v2a1 1 0 0 1-2 0v-2a1 1 0 0 1 1-1Z",
            ).toNodes(),
            fill = SolidColor(Color.White),
        )
    }.build()
}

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
    } else if (driver == "githubCopilot" || driver == "github_copilot" || driver == "copilot") {
        Icon(
            GitHubCopilotMark,
            description,
            modifier,
            tint = MaterialTheme.colorScheme.onSurface,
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
