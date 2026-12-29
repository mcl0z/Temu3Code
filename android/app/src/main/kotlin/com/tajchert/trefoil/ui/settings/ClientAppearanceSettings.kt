package com.tajchert.trefoil.ui.settings

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

enum class AppThemeMode(val wire: String) {
    System("system"),
    Dark("dark"),
    Light("light");

    companion object {
        fun fromWire(value: String?): AppThemeMode =
            entries.firstOrNull { it.wire == value } ?: System
    }
}

enum class AppColorPalette(val wire: String) {
    Trefoil("trefoil"),
    WallpaperMonet("wallpaper_monet"),
    Ocean("ocean"),
    Violet("violet"),
    Amber("amber"),
    Rose("rose"),
    Oled("oled"),
    Nord("nord"),
    Catppuccin("catppuccin"),
    TokyoNight("tokyo_night"),
    Gruvbox("gruvbox"),
    Dracula("dracula"),
    Matcha("matcha"),
    Teal("teal"),
    Sunset("sunset"),
    Crimson("crimson"),
    Slate("slate");

    companion object {
        fun fromWire(value: String?): AppColorPalette =
            entries.firstOrNull { it.wire == value } ?: Trefoil
    }
}

enum class AppBackgroundTone(val wire: String) {
    ThemeDefault("theme"),
    SoftCharcoal("charcoal"),
    Graphite("graphite"),
    WarmStone("warm_stone"),
    MidnightSlate("midnight_slate"),
    CustomGray("custom_gray");

    companion object {
        fun fromWire(value: String?): AppBackgroundTone =
            entries.firstOrNull { it.wire == value } ?: ThemeDefault
    }
}

enum class AppLanguageMode(val wire: String) {
    System("system"),
    Chinese("zh"),
    English("en");

    companion object {
        fun fromWire(value: String?): AppLanguageMode =
            entries.firstOrNull { it.wire == value } ?: System
    }
}

enum class AppUiFont(val wire: String) {
    Inter("inter"),
    SystemSans("system"),
    Serif("serif"),
    Monospace("mono"),
    ComicSans("comic_sans"),
    ComicSansBold("comic_sans_bold"),
    Huninn("huninn"),
    NeoXiHei("neo_xihei"),
    Custom("custom");

    companion object {
        fun fromWire(value: String?): AppUiFont =
            entries.firstOrNull { it.wire == value } ?: Inter
    }
}

enum class AppCodeFont(val wire: String) {
    JetBrainsMono("jetbrains"),
    SystemDefault("system_default"),
    SystemMono("system"),
    ComicSans("comic_sans"),
    ComicSansBold("comic_sans_bold"),
    Huninn("huninn"),
    NeoXiHei("neo_xihei");

    companion object {
        fun fromWire(value: String?): AppCodeFont =
            entries.firstOrNull { it.wire == value } ?: JetBrainsMono
    }
}

enum class ChatWidthMode(val wire: String) {
    Comfortable("comfortable"),
    Wide("wide"),
    Full("full");

    companion object {
        fun fromWire(value: String?): ChatWidthMode =
            entries.firstOrNull { it.wire == value } ?: Comfortable
    }
}

enum class TimestampFormatMode(val wire: String) {
    System("system"),
    H24("24h"),
    H12("12h");

    companion object {
        fun fromWire(value: String?): TimestampFormatMode =
            entries.firstOrNull { it.wire == value } ?: System
    }
}

enum class SideThreadOpenMode(val wire: String) {
    Auto("auto"),
    Panel("panel"),
    Main("main");

    companion object {
        fun fromWire(value: String?): SideThreadOpenMode =
            entries.firstOrNull { it.wire == value } ?: Auto
    }
}

internal const val MIN_UI_FONT_SCALE = 0.85f
internal const val MAX_UI_FONT_SCALE = 1.30f
internal const val MIN_UI_ZOOM = 0.75f
internal const val MAX_UI_ZOOM = 1.40f
internal const val UI_ZOOM_STEP = 0.05f
internal const val MIN_CODE_FONT_SIZE_SP = 10
internal const val MAX_CODE_FONT_SIZE_SP = 18
internal const val BASE_BODY_FONT_WEIGHT = 400
internal const val MIN_FONT_WEIGHT_OFFSET = -100
internal const val MAX_FONT_WEIGHT_OFFSET = 200
internal const val FONT_WEIGHT_OFFSET_STEP = 50

internal const val MIN_BG_GRAY_LEVEL = 0.06f
internal const val MAX_BG_GRAY_LEVEL = 0.34f
internal const val DEFAULT_BG_GRAY_LEVEL = 0.14f
internal const val MIN_BG_BLUR_DP = 0f
internal const val MAX_BG_BLUR_DP = 32f
internal const val DEFAULT_BG_BLUR_DP = 16f
internal const val MIN_BG_FROST_GRAY = 0f
internal const val MAX_BG_FROST_GRAY = 1f
internal const val DEFAULT_BG_FROST_GRAY = 0.45f
internal const val MIN_BG_FROST_OPACITY = 0f
internal const val MAX_BG_FROST_OPACITY = 0.92f
internal const val DEFAULT_BG_FROST_OPACITY = 0.62f

internal fun normalizeUiZoom(raw: Float): Float {
    val safe = if (raw.isFinite()) raw else 1.0f
    val clamped = safe.coerceIn(MIN_UI_ZOOM, MAX_UI_ZOOM)
    val snapped = kotlin.math.round(clamped / UI_ZOOM_STEP) * UI_ZOOM_STEP
    return snapped.coerceIn(MIN_UI_ZOOM, MAX_UI_ZOOM)
}

internal fun normalizeFontWeightOffset(raw: Int): Int {
    val clamped = raw.coerceIn(MIN_FONT_WEIGHT_OFFSET, MAX_FONT_WEIGHT_OFFSET)
    val snapped = kotlin.math.round(clamped.toDouble() / FONT_WEIGHT_OFFSET_STEP).toInt() * FONT_WEIGHT_OFFSET_STEP
    return snapped.coerceIn(MIN_FONT_WEIGHT_OFFSET, MAX_FONT_WEIGHT_OFFSET)
}

enum class WatchUiMode(val wire: String) {
    Auto("auto"),
    Watch("watch"),
    Standard("standard");

    companion object {
        fun fromWire(value: String?): WatchUiMode =
            entries.firstOrNull { it.wire == value } ?: Auto
    }
}

@Immutable
data class ClientAppearanceSettings(
    val themeMode: AppThemeMode = AppThemeMode.System,
    val colorPalette: AppColorPalette = AppColorPalette.Trefoil,
    val language: AppLanguageMode = AppLanguageMode.System,
    val uiFont: AppUiFont = AppUiFont.Inter,
    val codeFont: AppCodeFont = AppCodeFont.JetBrainsMono,
    val fontScale: Float = 1.0f,
    val uiZoom: Float = 1.0f,
    val fontWeightOffset: Int = 0,
    val codeFontSizeSp: Int = 13,
    val chatWidth: ChatWidthMode = ChatWidthMode.Comfortable,
    val timestampFormat: TimestampFormatMode = TimestampFormatMode.System,
    val sideThreadOpenMode: SideThreadOpenMode = SideThreadOpenMode.Auto,
    val todoBarTucked: Boolean = false,
    /** Until this device makes a choice, preserve any tint supplied by an older server. */
    val sidebarThreadGroupTint: Boolean? = null,
    val watchUiMode: WatchUiMode = WatchUiMode.Auto,
    val customUiFontName: String = "",
    val backgroundTone: AppBackgroundTone = AppBackgroundTone.ThemeDefault,
    val backgroundGrayLevel: Float = DEFAULT_BG_GRAY_LEVEL,
    val customBackgroundImageEnabled: Boolean = false,
    val customBackgroundImageName: String = "",
    val customBackgroundImageRevision: Long = 0L,
    val backgroundBlurDp: Float = DEFAULT_BG_BLUR_DP,
    val backgroundFrostGray: Float = DEFAULT_BG_FROST_GRAY,
    val backgroundFrostOpacity: Float = DEFAULT_BG_FROST_OPACITY,
) {
    fun toWireMap(): Map<String, String> = mapOf(
        KEY_THEME_MODE to themeMode.wire,
        KEY_COLOR_PALETTE to colorPalette.wire,
        KEY_LANGUAGE to language.wire,
        KEY_UI_FONT to uiFont.wire,
        KEY_CODE_FONT to codeFont.wire,
        KEY_FONT_SCALE to String.format(Locale.ROOT, "%.2f", fontScale.coerceIn(MIN_UI_FONT_SCALE, MAX_UI_FONT_SCALE)),
        KEY_UI_ZOOM to String.format(Locale.ROOT, "%.2f", normalizeUiZoom(uiZoom)),
        KEY_FONT_WEIGHT_OFFSET to normalizeFontWeightOffset(fontWeightOffset).toString(),
        KEY_CODE_FONT_SIZE_SP to codeFontSizeSp.coerceIn(MIN_CODE_FONT_SIZE_SP, MAX_CODE_FONT_SIZE_SP).toString(),
        KEY_CHAT_WIDTH to chatWidth.wire,
        KEY_TIMESTAMP_FORMAT to timestampFormat.wire,
        KEY_SIDE_THREAD_OPEN_MODE to sideThreadOpenMode.wire,
        KEY_TODO_BAR_TUCKED to todoBarTucked.toString(),
        KEY_GROUP_TINT to sidebarThreadGroupTint?.toString().orEmpty(),
        KEY_WATCH_UI_MODE to watchUiMode.wire,
        KEY_CUSTOM_UI_FONT_NAME to customUiFontName,
        KEY_BACKGROUND_TONE to backgroundTone.wire,
        KEY_BACKGROUND_GRAY_LEVEL to String.format(Locale.ROOT, "%.3f", backgroundGrayLevel.coerceIn(MIN_BG_GRAY_LEVEL, MAX_BG_GRAY_LEVEL)),
        KEY_CUSTOM_BG_IMAGE_ENABLED to customBackgroundImageEnabled.toString(),
        KEY_CUSTOM_BG_IMAGE_NAME to customBackgroundImageName,
        KEY_CUSTOM_BG_IMAGE_REVISION to customBackgroundImageRevision.coerceAtLeast(0L).toString(),
        KEY_BACKGROUND_BLUR_DP to String.format(Locale.ROOT, "%.1f", backgroundBlurDp.coerceIn(MIN_BG_BLUR_DP, MAX_BG_BLUR_DP)),
        KEY_BACKGROUND_FROST_GRAY to String.format(Locale.ROOT, "%.3f", backgroundFrostGray.coerceIn(MIN_BG_FROST_GRAY, MAX_BG_FROST_GRAY)),
        KEY_BACKGROUND_FROST_OPACITY to String.format(Locale.ROOT, "%.3f", backgroundFrostOpacity.coerceIn(MIN_BG_FROST_OPACITY, MAX_BG_FROST_OPACITY)),
    )

    companion object {
        private const val KEY_THEME_MODE = "themeMode"
        private const val KEY_COLOR_PALETTE = "colorPalette"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_UI_FONT = "uiFont"
        private const val KEY_CODE_FONT = "codeFont"
        private const val KEY_FONT_SCALE = "fontScale"
        private const val KEY_UI_ZOOM = "uiZoom"
        private const val KEY_FONT_WEIGHT_OFFSET = "fontWeightOffset"
        private const val KEY_CODE_FONT_SIZE_SP = "codeFontSizeSp"
        private const val KEY_CHAT_WIDTH = "chatWidth"
        private const val KEY_TIMESTAMP_FORMAT = "timestampFormat"
        private const val KEY_SIDE_THREAD_OPEN_MODE = "sideThreadOpenMode"
        private const val KEY_GROUP_TINT = "sidebarThreadGroupTint"
        private const val KEY_TODO_BAR_TUCKED = "todoBarTucked"
        private const val KEY_WATCH_UI_MODE = "watchUiMode"
        private const val KEY_CUSTOM_UI_FONT_NAME = "customUiFontName"
        private const val KEY_BACKGROUND_TONE = "backgroundTone"
        private const val KEY_BACKGROUND_GRAY_LEVEL = "backgroundGrayLevel"
        private const val KEY_CUSTOM_BG_IMAGE_ENABLED = "customBackgroundImageEnabled"
        private const val KEY_CUSTOM_BG_IMAGE_NAME = "customBackgroundImageName"
        private const val KEY_CUSTOM_BG_IMAGE_REVISION = "customBackgroundImageRevision"
        private const val KEY_BACKGROUND_BLUR_DP = "backgroundBlurDp"
        private const val KEY_BACKGROUND_FROST_GRAY = "backgroundFrostGray"
        private const val KEY_BACKGROUND_FROST_OPACITY = "backgroundFrostOpacity"

        fun fromWireMap(map: Map<String, String>): ClientAppearanceSettings {
            val defaults = ClientAppearanceSettings()
            return ClientAppearanceSettings(
                themeMode = AppThemeMode.fromWire(map[KEY_THEME_MODE]),
                colorPalette = AppColorPalette.fromWire(map[KEY_COLOR_PALETTE]),
                language = AppLanguageMode.fromWire(map[KEY_LANGUAGE]),
                uiFont = AppUiFont.fromWire(map[KEY_UI_FONT]),
                codeFont = AppCodeFont.fromWire(map[KEY_CODE_FONT]),
                fontScale = map[KEY_FONT_SCALE]?.toFloatOrNull()
                    ?.takeIf { it.isFinite() }
                    ?.coerceIn(MIN_UI_FONT_SCALE, MAX_UI_FONT_SCALE)
                    ?: defaults.fontScale,
                uiZoom = map[KEY_UI_ZOOM]?.toFloatOrNull()
                    ?.takeIf { it.isFinite() }
                    ?.let(::normalizeUiZoom)
                    ?: defaults.uiZoom,
                fontWeightOffset = map[KEY_FONT_WEIGHT_OFFSET]?.toIntOrNull()
                    ?.let(::normalizeFontWeightOffset)
                    ?: defaults.fontWeightOffset,
                codeFontSizeSp = map[KEY_CODE_FONT_SIZE_SP]?.toIntOrNull()
                    ?.coerceIn(MIN_CODE_FONT_SIZE_SP, MAX_CODE_FONT_SIZE_SP)
                    ?: defaults.codeFontSizeSp,
                chatWidth = ChatWidthMode.fromWire(map[KEY_CHAT_WIDTH]),
                timestampFormat = TimestampFormatMode.fromWire(map[KEY_TIMESTAMP_FORMAT]),
                sideThreadOpenMode = SideThreadOpenMode.fromWire(map[KEY_SIDE_THREAD_OPEN_MODE]),
                sidebarThreadGroupTint = map[KEY_GROUP_TINT]?.toBooleanStrictOrNull(),
                todoBarTucked = map[KEY_TODO_BAR_TUCKED]?.toBooleanStrictOrNull() ?: defaults.todoBarTucked,
                watchUiMode = WatchUiMode.fromWire(map[KEY_WATCH_UI_MODE]),
                customUiFontName = map[KEY_CUSTOM_UI_FONT_NAME]?.trim().orEmpty().take(64),
                backgroundTone = AppBackgroundTone.fromWire(map[KEY_BACKGROUND_TONE]),
                backgroundGrayLevel = map[KEY_BACKGROUND_GRAY_LEVEL]?.toFloatOrNull()
                    ?.takeIf { it.isFinite() }
                    ?.coerceIn(MIN_BG_GRAY_LEVEL, MAX_BG_GRAY_LEVEL)
                    ?: defaults.backgroundGrayLevel,
                customBackgroundImageEnabled = map[KEY_CUSTOM_BG_IMAGE_ENABLED]?.toBooleanStrictOrNull()
                    ?: defaults.customBackgroundImageEnabled,
                customBackgroundImageName = map[KEY_CUSTOM_BG_IMAGE_NAME]?.trim().orEmpty().take(64),
                customBackgroundImageRevision = map[KEY_CUSTOM_BG_IMAGE_REVISION]?.toLongOrNull()
                    ?.coerceAtLeast(0L)
                    ?: defaults.customBackgroundImageRevision,
                backgroundBlurDp = map[KEY_BACKGROUND_BLUR_DP]?.toFloatOrNull()
                    ?.takeIf { it.isFinite() }
                    ?.coerceIn(MIN_BG_BLUR_DP, MAX_BG_BLUR_DP)
                    ?: defaults.backgroundBlurDp,
                backgroundFrostGray = map[KEY_BACKGROUND_FROST_GRAY]?.toFloatOrNull()
                    ?.takeIf { it.isFinite() }
                    ?.coerceIn(MIN_BG_FROST_GRAY, MAX_BG_FROST_GRAY)
                    ?: defaults.backgroundFrostGray,
                backgroundFrostOpacity = map[KEY_BACKGROUND_FROST_OPACITY]?.toFloatOrNull()
                    ?.takeIf { it.isFinite() }
                    ?.coerceIn(MIN_BG_FROST_OPACITY, MAX_BG_FROST_OPACITY)
                    ?: defaults.backgroundFrostOpacity,
            )
        }
    }
}

val LocalClientAppearance = staticCompositionLocalOf { ClientAppearanceSettings() }
