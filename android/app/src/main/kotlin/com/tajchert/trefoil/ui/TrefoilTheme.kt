/* Adapted from Flocket's Material theme and shape scale.
 * Copyright Flocket contributors. Licensed under the Apache License, Version 2.0.
 * https://www.apache.org/licenses/LICENSE-2.0
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.ui.platform.platformComicBoldFontFamily
import com.tajchert.trefoil.ui.platform.platformComicFontFamily
import com.tajchert.trefoil.ui.platform.platformHuninnFontFamily
import com.tajchert.trefoil.ui.platform.platformInterFontFamily
import com.tajchert.trefoil.ui.platform.platformMonoFontFamily
import com.tajchert.trefoil.ui.platform.platformSystemSansFontFamily
import com.tajchert.trefoil.ui.settings.AppCodeFont
import com.tajchert.trefoil.ui.settings.AppThemeMode
import com.tajchert.trefoil.ui.settings.AppUiFont
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.LocalClientAppearance
import com.tajchert.trefoil.ui.settings.MAX_CODE_FONT_SIZE_SP
import com.tajchert.trefoil.ui.settings.MAX_UI_FONT_SCALE
import com.tajchert.trefoil.ui.settings.MIN_CODE_FONT_SIZE_SP
import com.tajchert.trefoil.ui.settings.MIN_UI_FONT_SCALE

/**
 * Trefoil design tokens. Names follow the design canvas: `bg` ground, `s1`–`s3` raised surfaces,
 * `line` hairlines, `text`/`muted` copy, `accent` leaf green, and status hues for needs-you
 * (amber), working (blue), done (green) and errors (red).
 */
@Immutable
data class TrefoilColors(
    val isDark: Boolean,
    val bg: Color, val s1: Color, val s2: Color, val s3: Color, val line: Color,
    val text: Color, val muted: Color,
    val accent: Color, val accentSoft: Color, val onAccent: Color,
    val amber: Color, val amberSoft: Color,
    val blue: Color, val blueSoft: Color,
    val green: Color, val red: Color,
    val sheet: Color, val rail: Color, val scrim: Color,
)

val TrefoilDark = TrefoilColors(
    isDark = true,
    bg = Color(0xFF0F1111), s1 = Color(0xFF161919), s2 = Color(0xFF1F2323), s3 = Color(0xFF2A2F2F), line = Color(0xFF272C2C),
    text = Color(0xFFECEFEE), muted = Color(0xFF9CA4A2),
    accent = Color(0xFF8EDB9B), accentSoft = Color(0xFF1B3222), onAccent = Color(0xFF08200F),
    amber = Color(0xFFF4B55B), amberSoft = Color(0xFF35280F),
    blue = Color(0xFF82BCFF), blueSoft = Color(0xFF15243A),
    green = Color(0xFF74D08F), red = Color(0xFFF28B82),
    sheet = Color(0xFF181B1B), rail = Color(0xFF0B0D0D), scrim = Color(0x9E000000),
)

val TrefoilLight = TrefoilColors(
    isDark = false,
    bg = Color(0xFFF6F7F6), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFECEFED), s3 = Color(0xFFE1E6E3), line = Color(0xFFDDE2DF),
    text = Color(0xFF111514), muted = Color(0xFF56605D),
    accent = Color(0xFF1E7A3A), accentSoft = Color(0xFFDCF0E0), onAccent = Color(0xFFFFFFFF),
    amber = Color(0xFF955700), amberSoft = Color(0xFFFBEACB),
    blue = Color(0xFF1C5DB5), blueSoft = Color(0xFFDCE8FA),
    green = Color(0xFF1E7A3A), red = Color(0xFFB3261E),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFEDF0EE), scrim = Color(0x61111514),
)

val LocalTrefoilColors = staticCompositionLocalOf { TrefoilDark }

/** Inter for UI copy, JetBrains Mono for branches, paths, commands and code, Comic Neue for playful Comic Sans. All bundled (OFL). */
val SystemSansFamily: FontFamily = platformSystemSansFontFamily()
val InterFamily: FontFamily = platformInterFontFamily()
val MonoFamily: FontFamily = platformMonoFontFamily()
val ComicFamily: FontFamily = platformComicFontFamily()
val ComicBoldFamily: FontFamily = platformComicBoldFontFamily()
val HuninnFamily: FontFamily = platformHuninnFontFamily()

val LocalCodeFontFamily = staticCompositionLocalOf { MonoFamily }
val LocalCodeFontSizeSp = staticCompositionLocalOf { 13 }

private var activeUiFontFamily by mutableStateOf(InterFamily)
private var activeCodeFontFamily by mutableStateOf(MonoFamily)
private var activeCodeFontSizeSp by mutableIntStateOf(13)
private var activeTextLocaleList by mutableStateOf<LocaleList?>(null)

/** Extra text roles from the design that Material's scale doesn't name. Dynamically follow user typography preferences. */
object TrefoilType {
    private val baseSection = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.06.em)
    private val baseMono = TextStyle(fontFamily = MonoFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
    private val baseCode = TextStyle(fontFamily = MonoFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp)
    private val baseRowTitle = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp)
    private val basePreview = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
    private val baseMeta = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
    private val baseMessage = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 23.sp)
    private val baseDisplay = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.02).em)

    /** Active UI font family following user appearance preference. */
    val uiFontFamily: FontFamily get() = activeUiFontFamily
    /** Active code/mono font family following user appearance preference. */
    val codeFontFamily: FontFamily get() = activeCodeFontFamily
    /** Uppercase section label, e.g. NEEDS YOU / WORKING / SAVED. Uppercase the string yourself. */
    val section: TextStyle get() = baseSection.copy(fontFamily = activeUiFontFamily, localeList = activeTextLocaleList)
    /** Branch names, paths, commands: 12sp monospace medium. */
    val mono: TextStyle get() = baseMono.copy(fontFamily = activeCodeFontFamily, localeList = activeTextLocaleList)
    /** Code blocks and inline code inside messages. */
    val code: TextStyle get() = baseCode.copy(fontFamily = activeCodeFontFamily, fontSize = activeCodeFontSizeSp.sp, lineHeight = (activeCodeFontSizeSp + 6).sp, localeList = activeTextLocaleList)
    /** Row title: 16/22 semibold. */
    val rowTitle: TextStyle get() = baseRowTitle.copy(fontFamily = activeUiFontFamily, localeList = activeTextLocaleList)
    /** Row preview: 14/20 regular, muted. */
    val preview: TextStyle get() = basePreview.copy(fontFamily = activeUiFontFamily, localeList = activeTextLocaleList)
    /** Row meta line and timestamps: 13/18 medium, muted. */
    val meta: TextStyle get() = baseMeta.copy(fontFamily = activeUiFontFamily, localeList = activeTextLocaleList)
    /** Assistant message body: 15/23. */
    val message: TextStyle get() = baseMessage.copy(fontFamily = activeUiFontFamily, localeList = activeTextLocaleList)
    /** Big screen title such as "Machines": 32/38 bold, tight tracking. */
    val display: TextStyle get() = baseDisplay.copy(fontFamily = activeUiFontFamily, localeList = activeTextLocaleList)
}

private fun trefoilTypography(uiFontFamily: FontFamily, localeList: LocaleList?): Typography {
    val base = Typography()
    fun TextStyle.withUiFont(weight: FontWeight? = null) = copy(fontFamily = uiFontFamily, fontWeight = weight ?: fontWeight, localeList = localeList)
    return Typography(
        displayLarge = base.displayLarge.withUiFont(FontWeight.Bold), displayMedium = base.displayMedium.withUiFont(FontWeight.Bold), displaySmall = base.displaySmall.withUiFont(FontWeight.Bold),
        headlineLarge = TrefoilType.display.copy(fontFamily = uiFontFamily, localeList = localeList),
        headlineMedium = base.headlineMedium.withUiFont(FontWeight.Bold).copy(letterSpacing = (-0.02).em),
        headlineSmall = TextStyle(fontFamily = uiFontFamily, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.01).em, localeList = localeList),
        titleLarge = TextStyle(fontFamily = uiFontFamily, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.01).em, localeList = localeList),
        titleMedium = TextStyle(fontFamily = uiFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, localeList = localeList),
        titleSmall = TextStyle(fontFamily = uiFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, localeList = localeList),
        bodyLarge = TextStyle(fontFamily = uiFontFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp, localeList = localeList),
        bodyMedium = TextStyle(fontFamily = uiFontFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp, localeList = localeList),
        bodySmall = TextStyle(fontFamily = uiFontFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp, localeList = localeList),
        labelLarge = TextStyle(fontFamily = uiFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, localeList = localeList),
        labelMedium = TextStyle(fontFamily = uiFontFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, localeList = localeList),
        labelSmall = TextStyle(fontFamily = uiFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, localeList = localeList),
    )
}

private fun TrefoilColors.toMaterial(): ColorScheme {
    val scheme = if (isDark) darkColorScheme() else lightColorScheme()
    return scheme.copy(
        primary = accent, onPrimary = onAccent, primaryContainer = accentSoft, onPrimaryContainer = text,
        inversePrimary = accent,
        secondary = muted, onSecondary = bg, secondaryContainer = s2, onSecondaryContainer = text,
        tertiary = blue, onTertiary = bg, tertiaryContainer = blueSoft, onTertiaryContainer = text,
        background = bg, onBackground = text,
        surface = bg, onSurface = text, surfaceVariant = s2, onSurfaceVariant = muted,
        surfaceTint = Color.Transparent,
        inverseSurface = text, inverseOnSurface = bg,
        error = red, onError = bg, errorContainer = if (isDark) Color(0xFF3A1A18) else Color(0xFFFADEDC), onErrorContainer = text,
        outline = if (isDark) Color(0xFF3A4040) else Color(0xFFC3CAC6), outlineVariant = line,
        scrim = Color.Black,
        surfaceBright = s2, surfaceDim = bg,
        surfaceContainerLowest = bg, surfaceContainerLow = s1, surfaceContainer = s1,
        surfaceContainerHigh = sheet, surfaceContainerHighest = s2,
    )
}

internal fun resolveUiFontFamily(uiFont: AppUiFont): FontFamily = when (uiFont) {
    AppUiFont.Inter -> InterFamily
    AppUiFont.SystemSans -> SystemSansFamily
    AppUiFont.Serif -> FontFamily.Serif
    AppUiFont.Monospace -> MonoFamily
    AppUiFont.ComicSans -> ComicFamily
    AppUiFont.ComicSansBold -> ComicBoldFamily
    AppUiFont.Huninn -> HuninnFamily
}

internal fun resolveCodeFontFamily(codeFont: AppCodeFont): FontFamily = when (codeFont) {
    AppCodeFont.JetBrainsMono -> MonoFamily
    AppCodeFont.SystemMono -> FontFamily.Monospace
    AppCodeFont.ComicSans -> ComicFamily
    AppCodeFont.ComicSansBold -> ComicBoldFamily
    AppCodeFont.Huninn -> HuninnFamily
}

@Composable
fun TrefoilTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    appearance: ClientAppearanceSettings = ClientAppearanceSettings(),
    content: @Composable () -> Unit,
) {
    if (appLanguageOverride != appearance.language) {
        appLanguageOverride = appearance.language
    }
    val useDark = when (appearance.themeMode) {
        AppThemeMode.Dark -> true
        AppThemeMode.Light -> false
        AppThemeMode.System -> darkTheme
    }
    val tokens = if (useDark) TrefoilDark else TrefoilLight
    val uiFontFamily = resolveUiFontFamily(appearance.uiFont)
    val codeFontFamily = resolveCodeFontFamily(appearance.codeFont)
    val codeFontSize = appearance.codeFontSizeSp.coerceIn(MIN_CODE_FONT_SIZE_SP, MAX_CODE_FONT_SIZE_SP)
    val textLocaleList = if (isChineseLocale()) LocaleList("zh-CN") else null
    if (activeUiFontFamily != uiFontFamily) activeUiFontFamily = uiFontFamily
    if (activeCodeFontFamily != codeFontFamily) activeCodeFontFamily = codeFontFamily
    if (activeCodeFontSizeSp != codeFontSize) activeCodeFontSizeSp = codeFontSize
    if (activeTextLocaleList != textLocaleList) activeTextLocaleList = textLocaleList
    val uiScale = appearance.fontScale.coerceIn(MIN_UI_FONT_SCALE, MAX_UI_FONT_SCALE)
    val baseDensity = LocalDensity.current
    val scaledDensity = Density(density = baseDensity.density, fontScale = baseDensity.fontScale * uiScale)

    CompositionLocalProvider(
        LocalTrefoilColors provides tokens,
        LocalClientAppearance provides appearance,
        LocalCodeFontFamily provides codeFontFamily,
        LocalCodeFontSizeSp provides codeFontSize,
        LocalDensity provides scaledDensity,
    ) {
        MaterialTheme(
            colorScheme = tokens.toMaterial(),
            typography = trefoilTypography(uiFontFamily, textLocaleList),
            shapes = Shapes(
                extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp),
                medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp),
                extraLarge = RoundedCornerShape(28.dp),
            ),
            content = content,
        )
    }
}

/** Shortcut: `Tf.colors.amber`. */
object Tf {
    val colors: TrefoilColors @Composable @ReadOnlyComposable get() = LocalTrefoilColors.current
}
