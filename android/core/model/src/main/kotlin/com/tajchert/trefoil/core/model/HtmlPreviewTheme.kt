/* HTML preview theme contract adapted from T3 Code contracts/preview.ts (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

/**
 * T3 `HtmlPreviewTheme`, the payload of `subscribeHtmlPreviewTheme`: the viewer's appearance plus the CSS color variables
 * the server uses when it renders an agent's `html_render` page itself (screenshots and measurements), so the page
 * looks the way it does on this device. Build it with [htmlPreviewTheme]; the server rejects values outside the schema.
 */
data class HtmlPreviewTheme(val appearance: String, val colors: Map<String, String>)

private val PREVIEW_COLOR_NAME = Regex("^--[a-z0-9-]{1,40}$")
// Hex, a bare keyword, or a color function over a restricted character set (T3 `HtmlPreviewColor`).
private val PREVIEW_COLOR_VALUE = Regex("""^(?:#[\da-f]{3,8}|[a-z]+|(?:rgba?|hsla?|oklch|oklab|lch|lab|hwb|color)\([a-z\d.,%+ /-]+\))$""", RegexOption.IGNORE_CASE)
private const val PREVIEW_COLOR_MAX_LENGTH = 96
private const val PREVIEW_COLORS_MAX = 48

/**
 * Port of T3 `previewEnvironment.htmlPreviewTheme`'s filter: keeps only the render theme [variables] whose name and value
 * satisfy the schema (lengths, patterns and at most 48 entries), so lengths, radii and font stacks never reach the wire.
 */
fun htmlPreviewTheme(dark: Boolean, variables: Map<String, String>): HtmlPreviewTheme = HtmlPreviewTheme(
    appearance = if (dark) "dark" else "light",
    colors = variables.filter { (name, value) ->
        PREVIEW_COLOR_NAME.matches(name) && value.length <= PREVIEW_COLOR_MAX_LENGTH && PREVIEW_COLOR_VALUE.matches(value)
    }.entries.take(PREVIEW_COLORS_MAX).associate { it.key to it.value },
)
