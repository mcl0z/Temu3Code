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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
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
import com.tajchert.trefoil.ui.platform.platformCustomBackgroundImage
import com.tajchert.trefoil.ui.platform.platformCustomUiFontFamily
import com.tajchert.trefoil.ui.platform.platformHuninnFontFamily
import com.tajchert.trefoil.ui.platform.platformInterFontFamily
import com.tajchert.trefoil.ui.platform.platformMonoFontFamily
import com.tajchert.trefoil.ui.platform.platformNeoXiHeiFontFamily
import com.tajchert.trefoil.ui.platform.platformSystemSansFontFamily
import com.tajchert.trefoil.ui.platform.rememberPlatformEnsureCustomBackgroundLoaded
import com.tajchert.trefoil.ui.platform.rememberPlatformEnsureCustomFontLoaded
import com.tajchert.trefoil.ui.settings.AppBackgroundTone
import com.tajchert.trefoil.ui.settings.AppCodeFont
import com.tajchert.trefoil.ui.settings.AppColorPalette
import com.tajchert.trefoil.ui.settings.AppThemeMode
import com.tajchert.trefoil.ui.settings.AppUiFont
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.LocalClientAppearance
import com.tajchert.trefoil.ui.settings.MAX_BG_GRAY_LEVEL
import com.tajchert.trefoil.ui.settings.MAX_CODE_FONT_SIZE_SP
import com.tajchert.trefoil.ui.settings.MAX_UI_FONT_SCALE
import com.tajchert.trefoil.ui.settings.MIN_BG_GRAY_LEVEL
import com.tajchert.trefoil.ui.settings.MIN_CODE_FONT_SIZE_SP
import com.tajchert.trefoil.ui.settings.MIN_UI_FONT_SCALE
import com.tajchert.trefoil.ui.settings.TimestampFormatMode
import com.tajchert.trefoil.ui.settings.normalizeFontWeightOffset
import com.tajchert.trefoil.ui.settings.normalizeUiZoom
import java.io.File
import java.io.RandomAccessFile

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
    val hasBackdrop: Boolean = false,
    val screenBg: Color = bg,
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

val OceanDark = TrefoilDark.copy(
    bg = Color(0xFF0C1118), s1 = Color(0xFF121923), s2 = Color(0xFF1A2433), s3 = Color(0xFF233044), line = Color(0xFF223045),
    text = Color(0xFFEBF2FA), muted = Color(0xFF93A5BC),
    accent = Color(0xFF66B2FF), accentSoft = Color(0xFF162C46), onAccent = Color(0xFF061B33),
    sheet = Color(0xFF141C27), rail = Color(0xFF090D13),
)

val OceanLight = TrefoilLight.copy(
    bg = Color(0xFFF4F7FB), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFE8EFF7), s3 = Color(0xFFDCE6F2), line = Color(0xFFD5E0EC),
    text = Color(0xFF0F1722), muted = Color(0xFF526278),
    accent = Color(0xFF1766C2), accentSoft = Color(0xFFD9EAFC), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFEAF0F7),
)

val VioletDark = TrefoilDark.copy(
    bg = Color(0xFF100E16), s1 = Color(0xFF171420), s2 = Color(0xFF211D2D), s3 = Color(0xFF2D273D), line = Color(0xFF2B253A),
    text = Color(0xFFF0EDF7), muted = Color(0xFFA29AB5),
    accent = Color(0xFFB69DF8), accentSoft = Color(0xFF2A2145), onAccent = Color(0xFF1D1038),
    sheet = Color(0xFF191623), rail = Color(0xFF0C0A11),
)

val VioletLight = TrefoilLight.copy(
    bg = Color(0xFFF7F5FB), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFEEEAF6), s3 = Color(0xFFE3DDF0), line = Color(0xFFDDD6EB),
    text = Color(0xFF181424), muted = Color(0xFF605975),
    accent = Color(0xFF6A48C8), accentSoft = Color(0xFFE9E1FC), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFEFECF6),
)

val AmberDark = TrefoilDark.copy(
    bg = Color(0xFF13110E), s1 = Color(0xFF1B1814), s2 = Color(0xFF25211B), s3 = Color(0xFF322C24), line = Color(0xFF302A22),
    text = Color(0xFFF4EFE8), muted = Color(0xFFABA091),
    accent = Color(0xFFF5B85C), accentSoft = Color(0xFF392912), onAccent = Color(0xFF291A04),
    sheet = Color(0xFF1E1A15), rail = Color(0xFF0E0C0A),
)

val AmberLight = TrefoilLight.copy(
    bg = Color(0xFFFAF7F2), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFF1EAE0), s3 = Color(0xFFE7DDD0), line = Color(0xFFE2D8CA),
    text = Color(0xFF1D1811), muted = Color(0xFF6B5F50),
    accent = Color(0xFF9C5400), accentSoft = Color(0xFFFCEBD2), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFF3ECE2),
)

val RoseDark = TrefoilDark.copy(
    bg = Color(0xFF140F12), s1 = Color(0xFF1C1519), s2 = Color(0xFF271E23), s3 = Color(0xFF35282F), line = Color(0xFF33262D),
    text = Color(0xFFF6EEF2), muted = Color(0xFFB09AA5),
    accent = Color(0xFFF291B4), accentSoft = Color(0xFF3E1E2B), onAccent = Color(0xFF300B19),
    sheet = Color(0xFF1F171B), rail = Color(0xFF0F0B0D),
)

val RoseLight = TrefoilLight.copy(
    bg = Color(0xFFFBF6F8), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFF3E9EE), s3 = Color(0xFFEADCE3), line = Color(0xFFE5D5DD),
    text = Color(0xFF201319), muted = Color(0xFF705864),
    accent = Color(0xFFB9386B), accentSoft = Color(0xFFFCE1EB), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFF5EBF0),
)

val OledDark = TrefoilDark.copy(
    bg = Color(0xFF000000), s1 = Color(0xFF0E1010), s2 = Color(0xFF171A1A), s3 = Color(0xFF232727), line = Color(0xFF1F2323),
    text = Color(0xFFF4F6F5), muted = Color(0xFF969F9D),
    accent = Color(0xFF8EDB9B), accentSoft = Color(0xFF162B1C), onAccent = Color(0xFF071E0D),
    sheet = Color(0xFF101212), rail = Color(0xFF000000),
)

val OledLight = TrefoilLight.copy(
    bg = Color(0xFFFFFFFF), s1 = Color(0xFFFAFAFA), s2 = Color(0xFFF0F1F1), s3 = Color(0xFFE4E6E6), line = Color(0xFFE2E4E4),
    text = Color(0xFF0D0F0F), muted = Color(0xFF5A6260),
    accent = Color(0xFF181B1A), accentSoft = Color(0xFFE6E9E8), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFF5F6F6),
)

val NordDark = TrefoilDark.copy(
    bg = Color(0xFF1C212B), s1 = Color(0xFF242A36), s2 = Color(0xFF2E3544), s3 = Color(0xFF394254), line = Color(0xFF353E4F),
    text = Color(0xFFECEFF4), muted = Color(0xFFA0AEC0),
    accent = Color(0xFF88C0D0), accentSoft = Color(0xFF223742), onAccent = Color(0xFF0B1F26),
    sheet = Color(0xFF262D3A), rail = Color(0xFF171B24),
)

val NordLight = TrefoilLight.copy(
    bg = Color(0xFFF2F5F9), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFE5ECF3), s3 = Color(0xFFD8E2EC), line = Color(0xFFD3DDE7),
    text = Color(0xFF242933), muted = Color(0xFF5C6A7E),
    accent = Color(0xFF3B7A9E), accentSoft = Color(0xFFD8ECF5), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFE8EEF5),
)

val CatppuccinDark = TrefoilDark.copy(
    bg = Color(0xFF181825), s1 = Color(0xFF1E1E2E), s2 = Color(0xFF28283C), s3 = Color(0xFF34344D), line = Color(0xFF313244),
    text = Color(0xFFCDD6F4), muted = Color(0xFFA6ADC8),
    accent = Color(0xFFCBA6F7), accentSoft = Color(0xFF312647), onAccent = Color(0xFF1E1233),
    amber = Color(0xFFF9E2AF), amberSoft = Color(0xFF3A3222),
    blue = Color(0xFF89B4FA), blueSoft = Color(0xFF1E2B44),
    green = Color(0xFFA6E3A1), red = Color(0xFFF38BA8),
    sheet = Color(0xFF212133), rail = Color(0xFF141420),
)

val CatppuccinLight = TrefoilLight.copy(
    bg = Color(0xFFEFF1F5), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFE6E9EF), s3 = Color(0xFFDCE0E8), line = Color(0xFFD5DAE4),
    text = Color(0xFF4C4F69), muted = Color(0xFF6C6F85),
    accent = Color(0xFF8839EF), accentSoft = Color(0xFFEAE0FB), onAccent = Color(0xFFFFFFFF),
    amber = Color(0xFFA66200), amberSoft = Color(0xFFFAECD6),
    blue = Color(0xFF1E66F5), blueSoft = Color(0xFFDCE7FC),
    green = Color(0xFF2B7A1B), red = Color(0xFFD20F39),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFE6E9EF),
)

val TokyoNightDark = TrefoilDark.copy(
    bg = Color(0xFF16161E), s1 = Color(0xFF1A1B26), s2 = Color(0xFF24283B), s3 = Color(0xFF2F354D), line = Color(0xFF2F3549),
    text = Color(0xFFC0CAF5), muted = Color(0xFF8A94B8),
    accent = Color(0xFF7AA2F7), accentSoft = Color(0xFF202C4B), onAccent = Color(0xFF0B152B),
    amber = Color(0xFFE0AF68), amberSoft = Color(0xFF382C18),
    blue = Color(0xFF7DCFFF), blueSoft = Color(0xFF183042),
    green = Color(0xFF9ECE6A), red = Color(0xFFF7768E),
    sheet = Color(0xFF1D202F), rail = Color(0xFF13131A),
)

val TokyoNightLight = TrefoilLight.copy(
    bg = Color(0xFFE8EBF5), s1 = Color(0xFFF8F9FD), s2 = Color(0xFFDCE0EE), s3 = Color(0xFFCFD5E8), line = Color(0xFFC8D0E4),
    text = Color(0xFF262C42), muted = Color(0xFF58617E),
    accent = Color(0xFF34548A), accentSoft = Color(0xFFD6E1F5), onAccent = Color(0xFFFFFFFF),
    amber = Color(0xFF8F5E15), amberSoft = Color(0xFFF7E9CE),
    blue = Color(0xFF166775), blueSoft = Color(0xFFD4EEF2),
    green = Color(0xFF485E30), red = Color(0xFF8C4351),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFDFE3F0),
)

val GruvboxDark = TrefoilDark.copy(
    bg = Color(0xFF1D2021), s1 = Color(0xFF282828), s2 = Color(0xFF32302F), s3 = Color(0xFF3C3836), line = Color(0xFF443E3B),
    text = Color(0xFFEBDBB2), muted = Color(0xFFA89984),
    accent = Color(0xFFFE8019), accentSoft = Color(0xFF3F2813), onAccent = Color(0xFF241103),
    amber = Color(0xFFFABD2F), amberSoft = Color(0xFF3D3014),
    blue = Color(0xFF83A598), blueSoft = Color(0xFF22302C),
    green = Color(0xFFB8BB26), red = Color(0xFFFB4934),
    sheet = Color(0xFF2A2827), rail = Color(0xFF17191A),
)

val GruvboxLight = TrefoilLight.copy(
    bg = Color(0xFFF9F5D7), s1 = Color(0xFFFFFDF2), s2 = Color(0xFFEFE9C8), s3 = Color(0xFFE4DCBA), line = Color(0xFFDCD3B0),
    text = Color(0xFF3C3836), muted = Color(0xFF665C54),
    accent = Color(0xFFAF3A03), accentSoft = Color(0xFFF9DFCA), onAccent = Color(0xFFFFFFFF),
    amber = Color(0xFFB57614), amberSoft = Color(0xFFF8E8C2),
    blue = Color(0xFF076678), blueSoft = Color(0xFFD4ECEF),
    green = Color(0xFF79740E), red = Color(0xFF9D0006),
    sheet = Color(0xFFFFFDF5), rail = Color(0xFFF2ECCD),
)

val DraculaDark = TrefoilDark.copy(
    bg = Color(0xFF1E1F29), s1 = Color(0xFF282A36), s2 = Color(0xFF323544), s3 = Color(0xFF3E4154), line = Color(0xFF404459),
    text = Color(0xFFF8F8F2), muted = Color(0xFF9EA6C4),
    accent = Color(0xFFBD93F9), accentSoft = Color(0xFF33274D), onAccent = Color(0xFF1B0F33),
    amber = Color(0xFFFFB86C), amberSoft = Color(0xFF3F2E1A),
    blue = Color(0xFF8BE9FD), blueSoft = Color(0xFF1A343E),
    green = Color(0xFF50FA7B), red = Color(0xFFFF5555),
    sheet = Color(0xFF2A2C39), rail = Color(0xFF191A23),
)

val DraculaLight = TrefoilLight.copy(
    bg = Color(0xFFF5F3FA), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFEAE5F5), s3 = Color(0xFFDFD8EE), line = Color(0xFFD7CEE9),
    text = Color(0xFF262235), muted = Color(0xFF645C7C),
    accent = Color(0xFF7C4DFF), accentSoft = Color(0xFFEAE0FF), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFEDE8F7),
)

val MatchaDark = TrefoilDark.copy(
    bg = Color(0xFF151A16), s1 = Color(0xFF1C231D), s2 = Color(0xFF252E26), s3 = Color(0xFF303B31), line = Color(0xFF2E392F),
    text = Color(0xFFEAEFE9), muted = Color(0xFF98A699),
    accent = Color(0xFFA3D977), accentSoft = Color(0xFF24361C), onAccent = Color(0xFF102407),
    sheet = Color(0xFF1F2620), rail = Color(0xFF111512),
)

val MatchaLight = TrefoilLight.copy(
    bg = Color(0xFFF3F7F0), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFE6EFE0), s3 = Color(0xFFDAE6D2), line = Color(0xFFD2DFC9),
    text = Color(0xFF1B241A), muted = Color(0xFF556653),
    accent = Color(0xFF4B7F2C), accentSoft = Color(0xFFDFF0D3), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFE9F0E4),
)

val TealDark = TrefoilDark.copy(
    bg = Color(0xFF0E1718), s1 = Color(0xFF142123), s2 = Color(0xFF1C2D30), s3 = Color(0xFF253A3E), line = Color(0xFF23383C),
    text = Color(0xFFE6F4F4), muted = Color(0xFF8FAEB0),
    accent = Color(0xFF4FD1C5), accentSoft = Color(0xFF133635), onAccent = Color(0xFF052221),
    sheet = Color(0xFF162426), rail = Color(0xFF0B1213),
)

val TealLight = TrefoilLight.copy(
    bg = Color(0xFFF1F8F8), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFE2F0F0), s3 = Color(0xFFD4E6E6), line = Color(0xFFCBE0E0),
    text = Color(0xFF102426), muted = Color(0xFF4E6B6E),
    accent = Color(0xFF0E7C7B), accentSoft = Color(0xFFD4F1EF), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFE5F2F2),
)

val SunsetDark = TrefoilDark.copy(
    bg = Color(0xFF181211), s1 = Color(0xFF221A18), s2 = Color(0xFF2D221F), s3 = Color(0xFF3A2C28), line = Color(0xFF3A2C27),
    text = Color(0xFFF7EDE9), muted = Color(0xFFB49B92),
    accent = Color(0xFFFF8A65), accentSoft = Color(0xFF42241A), onAccent = Color(0xFF2D0D04),
    sheet = Color(0xFF251C19), rail = Color(0xFF130E0D),
)

val SunsetLight = TrefoilLight.copy(
    bg = Color(0xFFFCF5F2), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFF5E7E1), s3 = Color(0xFFECDAD2), line = Color(0xFFE7D2C9),
    text = Color(0xFF261713), muted = Color(0xFF73574D),
    accent = Color(0xFFC94A29), accentSoft = Color(0xFFFDE1D7), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFF7EBE6),
)

val CrimsonDark = TrefoilDark.copy(
    bg = Color(0xFF171113), s1 = Color(0xFF21181B), s2 = Color(0xFF2C2024), s3 = Color(0xFF3A2A30), line = Color(0xFF38282D),
    text = Color(0xFFF6ECEF), muted = Color(0xFFB098A0),
    accent = Color(0xFFF46B7D), accentSoft = Color(0xFF401B23), onAccent = Color(0xFF2D070F),
    sheet = Color(0xFF241A1D), rail = Color(0xFF120D0F),
)

val CrimsonLight = TrefoilLight.copy(
    bg = Color(0xFFFBF4F6), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFF3E5E9), s3 = Color(0xFFEBD8DE), line = Color(0xFFE5CFD6),
    text = Color(0xFF241318), muted = Color(0xFF6E545C),
    accent = Color(0xFFB82644), accentSoft = Color(0xFFFCDCE3), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFF6E9ED),
)

val SlateDark = TrefoilDark.copy(
    bg = Color(0xFF1C1F24), s1 = Color(0xFF242830), s2 = Color(0xFF2E333D), s3 = Color(0xFF39404C), line = Color(0xFF383F4B),
    text = Color(0xFFECEFF4), muted = Color(0xFF9BA3B2),
    accent = Color(0xFF90B4CE), accentSoft = Color(0xFF263544), onAccent = Color(0xFF0B1926),
    sheet = Color(0xFF262B33), rail = Color(0xFF171A1F),
)

val SlateLight = TrefoilLight.copy(
    bg = Color(0xFFEFF1F4), s1 = Color(0xFFFAFBFD), s2 = Color(0xFFE4E7EC), s3 = Color(0xFFD8DCE3), line = Color(0xFFCFD5DE),
    text = Color(0xFF1E232B), muted = Color(0xFF5D6675),
    accent = Color(0xFF476282), accentSoft = Color(0xFFDCE6F2), onAccent = Color(0xFFFFFFFF),
    sheet = Color(0xFFFFFFFF), rail = Color(0xFFE7EAEE),
)

fun resolveTrefoilColors(
    palette: AppColorPalette,
    dark: Boolean,
    wallpaperSeed: WallpaperMonetSeed? = null,
): TrefoilColors = when (palette) {
    AppColorPalette.Trefoil -> if (dark) TrefoilDark else TrefoilLight
    AppColorPalette.WallpaperMonet -> generateWallpaperMonetColors(wallpaperSeed, dark)
    AppColorPalette.Ocean -> if (dark) OceanDark else OceanLight
    AppColorPalette.Violet -> if (dark) VioletDark else VioletLight
    AppColorPalette.Amber -> if (dark) AmberDark else AmberLight
    AppColorPalette.Rose -> if (dark) RoseDark else RoseLight
    AppColorPalette.Oled -> if (dark) OledDark else OledLight
    AppColorPalette.Nord -> if (dark) NordDark else NordLight
    AppColorPalette.Catppuccin -> if (dark) CatppuccinDark else CatppuccinLight
    AppColorPalette.TokyoNight -> if (dark) TokyoNightDark else TokyoNightLight
    AppColorPalette.Gruvbox -> if (dark) GruvboxDark else GruvboxLight
    AppColorPalette.Dracula -> if (dark) DraculaDark else DraculaLight
    AppColorPalette.Matcha -> if (dark) MatchaDark else MatchaLight
    AppColorPalette.Teal -> if (dark) TealDark else TealLight
    AppColorPalette.Sunset -> if (dark) SunsetDark else SunsetLight
    AppColorPalette.Crimson -> if (dark) CrimsonDark else CrimsonLight
    AppColorPalette.Slate -> if (dark) SlateDark else SlateLight
}

fun appColorPaletteLabel(palette: AppColorPalette): String = when (palette) {
    AppColorPalette.Trefoil -> l10n("Mint (Default)", "薄荷绿（默认）")
    AppColorPalette.WallpaperMonet -> l10n("Wallpaper Monet", "壁纸莫奈")
    AppColorPalette.Ocean -> l10n("Ocean Blue", "深海蓝")
    AppColorPalette.Violet -> l10n("Aurora Violet", "极光紫")
    AppColorPalette.Amber -> l10n("Warm Amber", "琥珀金")
    AppColorPalette.Rose -> l10n("Sakura Rose", "绯樱粉")
    AppColorPalette.Oled -> l10n("Pure Black OLED", "纯黑极简")
    AppColorPalette.Nord -> l10n("Nord Frost", "北欧青岚")
    AppColorPalette.Catppuccin -> l10n("Catppuccin", "摩卡紫韵")
    AppColorPalette.TokyoNight -> l10n("Tokyo Night", "东京之夜")
    AppColorPalette.Gruvbox -> l10n("Gruvbox Warm", "复古暖木")
    AppColorPalette.Dracula -> l10n("Dracula", "德古拉暗夜")
    AppColorPalette.Matcha -> l10n("Matcha Forest", "抹茶森韵")
    AppColorPalette.Teal -> l10n("Emerald Teal", "翡翠松石")
    AppColorPalette.Sunset -> l10n("Sunset Coral", "落日橘霞")
    AppColorPalette.Crimson -> l10n("Crimson Obsidian", "绯红曜石")
    AppColorPalette.Slate -> l10n("Slate Graphite", "石墨银灰")
}

fun appBackgroundToneLabel(tone: AppBackgroundTone): String = when (tone) {
    AppBackgroundTone.ThemeDefault -> l10n("Theme Default", "跟随主题")
    AppBackgroundTone.SoftCharcoal -> l10n("Soft Charcoal", "柔炭灰")
    AppBackgroundTone.Graphite -> l10n("Graphite Gray", "深石墨灰")
    AppBackgroundTone.WarmStone -> l10n("Warm Stone", "暖岩灰")
    AppBackgroundTone.MidnightSlate -> l10n("Midnight Slate", "深蓝岩灰")
    AppBackgroundTone.CustomGray -> l10n("Custom Gray", "自定义灰阶")
}

internal fun resolveBackgroundBaseColor(
    tone: AppBackgroundTone,
    grayLevel: Float,
    isDark: Boolean,
    themeBg: Color,
): Color {
    val level = grayLevel.coerceIn(MIN_BG_GRAY_LEVEL, MAX_BG_GRAY_LEVEL)
    return when (tone) {
        AppBackgroundTone.ThemeDefault -> themeBg
        AppBackgroundTone.SoftCharcoal -> if (isDark) Color(0xFF181A1E) else Color(0xFFF3F5F7)
        AppBackgroundTone.Graphite -> if (isDark) Color(0xFF22252B) else Color(0xFFECEFF3)
        AppBackgroundTone.WarmStone -> if (isDark) Color(0xFF211F1D) else Color(0xFFF4F1EB)
        AppBackgroundTone.MidnightSlate -> if (isDark) Color(0xFF1A202B) else Color(0xFFECF1F8)
        AppBackgroundTone.CustomGray -> if (isDark) {
            Color(red = level, green = level, blue = level, alpha = 1f)
        } else {
            val light = (1f - level * 0.45f).coerceIn(0.82f, 0.97f)
            Color(red = light, green = light, blue = light, alpha = 1f)
        }
    }
}

private fun shiftRgb(color: Color, delta: Float, minChannel: Float = 0f, maxChannel: Float = 1f): Color = Color(
    red = (color.red + delta).coerceIn(minChannel, maxChannel),
    green = (color.green + delta).coerceIn(minChannel, maxChannel),
    blue = (color.blue + delta).coerceIn(minChannel, maxChannel),
    alpha = color.alpha,
)

/**
 * Applies user-selected non-pure-black background tones and, when a custom backdrop image is
 * active, turns raised surfaces into translucent frosted cards while keeping `bg` opaque for
 * foreground contrast tokens (`onError`, `inverseOnSurface`, etc.) and setting `screenBg` transparent.
 */
internal fun applyBackgroundAppearance(
    base: TrefoilColors,
    appearance: ClientAppearanceSettings,
    hasBackdropImage: Boolean,
): TrefoilColors {
    val toned = if (appearance.backgroundTone == AppBackgroundTone.ThemeDefault) {
        base
    } else {
        val bg = resolveBackgroundBaseColor(
            tone = appearance.backgroundTone,
            grayLevel = appearance.backgroundGrayLevel,
            isDark = base.isDark,
            themeBg = base.bg,
        )
        if (base.isDark) {
            val adjustedMuted = if (appearance.backgroundTone == AppBackgroundTone.CustomGray) {
                val lum = bg.luminance()
                if (lum > 0.08f) {
                    val lift = ((lum - 0.08f) * 0.9f).coerceIn(0f, 0.28f)
                    lerp(base.muted, Color.White, lift)
                } else {
                    base.muted
                }
            } else {
                base.muted
            }
            base.copy(
                bg = bg,
                s1 = shiftRgb(bg, +0.045f, minChannel = 0.08f, maxChannel = 0.45f),
                s2 = shiftRgb(bg, +0.092f, minChannel = 0.11f, maxChannel = 0.52f),
                s3 = shiftRgb(bg, +0.145f, minChannel = 0.15f, maxChannel = 0.58f),
                line = shiftRgb(bg, +0.135f, minChannel = 0.14f, maxChannel = 0.56f),
                muted = adjustedMuted,
                sheet = shiftRgb(bg, +0.058f, minChannel = 0.09f, maxChannel = 0.48f),
                rail = shiftRgb(bg, -0.022f, minChannel = 0.045f, maxChannel = 0.36f),
                screenBg = bg,
            )
        } else {
            val s1 = shiftRgb(bg, +0.045f, minChannel = 0.86f, maxChannel = 1f)
            base.copy(
                bg = bg,
                s1 = s1,
                s2 = shiftRgb(bg, -0.042f, minChannel = 0.72f, maxChannel = 0.96f),
                s3 = shiftRgb(bg, -0.085f, minChannel = 0.66f, maxChannel = 0.92f),
                line = shiftRgb(bg, -0.105f, minChannel = 0.62f, maxChannel = 0.89f),
                sheet = s1,
                rail = shiftRgb(bg, -0.028f, minChannel = 0.74f, maxChannel = 0.97f),
                screenBg = bg,
            )
        }
    }
    if (!hasBackdropImage) return toned.copy(hasBackdrop = false, screenBg = toned.bg)
    val cardAlpha = if (toned.isDark) 0.72f else 0.78f
    val raisedAlpha = if (toned.isDark) 0.82f else 0.88f
    val railAlpha = if (toned.isDark) 0.76f else 0.82f
    val sheetAlpha = if (toned.isDark) 0.92f else 0.95f
    val lineColor = if (toned.isDark) {
        lerp(toned.line, Color.White, 0.16f).copy(alpha = 0.62f)
    } else {
        lerp(toned.line, Color.Black, 0.10f).copy(alpha = 0.54f)
    }
    return toned.copy(
        s1 = toned.s1.copy(alpha = cardAlpha),
        s2 = toned.s2.copy(alpha = raisedAlpha),
        s3 = toned.s3.copy(alpha = (raisedAlpha + 0.05f).coerceAtMost(0.94f)),
        line = lineColor,
        sheet = toned.sheet.copy(alpha = sheetAlpha),
        rail = toned.rail.copy(alpha = railAlpha),
        hasBackdrop = true,
        screenBg = Color.Transparent,
    )
}

fun resolveTrefoilColors(
    appearance: ClientAppearanceSettings,
    dark: Boolean,
    hasBackdropImage: Boolean = false,
    wallpaperSeed: WallpaperMonetSeed? = null,
): TrefoilColors = applyBackgroundAppearance(
    base = resolveTrefoilColors(appearance.colorPalette, dark, wallpaperSeed = wallpaperSeed),
    appearance = appearance,
    hasBackdropImage = hasBackdropImage,
)

val LocalTrefoilColors = staticCompositionLocalOf { TrefoilDark }

/** Inter for UI copy, JetBrains Mono for branches, paths, commands and code, Comic Neue for playful Comic Sans. All bundled (OFL). */
val SystemSansFamily: FontFamily by lazy(LazyThreadSafetyMode.NONE) { platformSystemSansFontFamily() }
val InterFamily: FontFamily by lazy(LazyThreadSafetyMode.NONE) { platformInterFontFamily() }
val MonoFamily: FontFamily by lazy(LazyThreadSafetyMode.NONE) { platformMonoFontFamily() }
val ComicFamily: FontFamily by lazy(LazyThreadSafetyMode.NONE) { platformComicFontFamily() }
val ComicBoldFamily: FontFamily by lazy(LazyThreadSafetyMode.NONE) { platformComicBoldFontFamily() }
val HuninnFamily: FontFamily by lazy(LazyThreadSafetyMode.NONE) { platformHuninnFontFamily() }
val NeoXiHeiFamily: FontFamily by lazy(LazyThreadSafetyMode.NONE) { platformNeoXiHeiFontFamily() }

internal const val CUSTOM_FONT_MAX_BYTES: Long = 48L * 1024L * 1024L
internal const val CUSTOM_BG_IMAGE_MAX_BYTES: Long = 32L * 1024L * 1024L
internal const val CUSTOM_BG_IMAGE_MAX_EDGE_PX: Int = 1920

internal val VARIABLE_FONT_WEIGHT_STOPS: IntArray = intArrayOf(
    300, 350, 400, 450, 500, 550, 600, 650, 700, 750, 800, 900,
)

/** Shifts [base] by user's relative [offset] while preserving hierarchy and clamping to legal CSS/Compose 100..900 bounds. */
internal fun adjustFontWeight(base: FontWeight?, offset: Int): FontWeight =
    FontWeight(((base ?: FontWeight.Normal).weight + normalizeFontWeightOffset(offset)).coerceIn(100, 900))

/** Checks whether an SFNT (.ttf/.otf/.ttc) file declares an `fvar` variable-font axis table. */
internal fun hasSfntFvarTable(file: File): Boolean = runCatching {
    if (!file.isFile || file.length() < 16L) return@runCatching false
    RandomAccessFile(file, "r").use { raf ->
        val tag = ByteArray(4)
        raf.readFully(tag)
        val tableOffset = if (String(tag, Charsets.US_ASCII) == "ttcf") {
            raf.skipBytes(4) // major/minor version
            val numFonts = raf.readInt()
            if (numFonts <= 0) return@use false
            raf.readInt().toLong() and 0xFFFF_FFFFL
        } else {
            0L
        }
        if (tableOffset + 12L > raf.length()) return@use false
        raf.seek(tableOffset + 4L)
        val numTables = raf.readUnsignedShort().coerceAtMost(256)
        raf.skipBytes(6) // searchRange, entrySelector, rangeShift
        for (i in 0 until numTables) {
            if (raf.filePointer + 16L > raf.length()) break
            raf.readFully(tag)
            if (tag[0] == 'f'.code.toByte() && tag[1] == 'v'.code.toByte() && tag[2] == 'a'.code.toByte() && tag[3] == 'r'.code.toByte()) {
                return@use true
            }
            raf.skipBytes(12)
        }
        false
    }
}.getOrDefault(false)

/** Validates standard SFNT / OpenType / TrueType Collection font file headers. */
internal fun isSupportedFontMagic(header: ByteArray): Boolean {
    if (header.size < 4) return false
    val b0 = header[0].toInt() and 0xFF
    val b1 = header[1].toInt() and 0xFF
    val b2 = header[2].toInt() and 0xFF
    val b3 = header[3].toInt() and 0xFF
    if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) return true // TrueType (.ttf)
    val tag = String(byteArrayOf(header[0], header[1], header[2], header[3]), Charsets.US_ASCII)
    return tag == "OTTO" || tag == "true" || tag == "typ1" || tag == "ttcf"
}

private val FONT_EXTENSION_REGEX = Regex("(?i)\\.(ttf|otf|ttc)$")
private val BG_IMAGE_EXTENSION_REGEX = Regex("(?i)\\.(jpg|jpeg|png|webp|bmp|gif|heic|heif)$")

internal fun formatImportedFontDisplayName(rawFileName: String?): String {
    val base = rawFileName?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
    val stripped = base.replace(FONT_EXTENSION_REGEX, "").trim()
    return stripped.ifBlank { l10n("Custom font", "自定义字体") }.take(40)
}

internal fun formatImportedBackgroundDisplayName(rawFileName: String?): String {
    val base = rawFileName?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
    val stripped = base.replace(BG_IMAGE_EXTENSION_REGEX, "").trim()
    return stripped.ifBlank { l10n("Custom wallpaper", "自定义背景图") }.take(40)
}

internal val LocalUnscaledDensity = staticCompositionLocalOf<Density?> { null }
val LocalCodeFontFamily = staticCompositionLocalOf { MonoFamily }
val LocalCodeFontSizeSp = staticCompositionLocalOf { 13 }
val LocalFontWeightOffset = staticCompositionLocalOf { 0 }
val LocalTimestampFormat = compositionLocalOf { TimestampFormatMode.System }

private var activeUiFontFamily by mutableStateOf(InterFamily)
private var activeCodeFontFamily by mutableStateOf(MonoFamily)
private var activeCodeFontSizeSp by mutableIntStateOf(13)
private var activeFontWeightOffset by mutableIntStateOf(0)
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
    internal val baseDisplay = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.02).em)

    private var cachedSection by mutableStateOf(baseSection)
    private var cachedMono by mutableStateOf(baseMono)
    private var cachedCode by mutableStateOf(baseCode)
    private var cachedRowTitle by mutableStateOf(baseRowTitle)
    private var cachedPreview by mutableStateOf(basePreview)
    private var cachedMeta by mutableStateOf(baseMeta)
    private var cachedMessage by mutableStateOf(baseMessage)
    private var cachedDisplay by mutableStateOf(baseDisplay)

    internal fun sync(
        uiFontFamily: FontFamily,
        codeFontFamily: FontFamily,
        codeFontSizeSp: Int,
        fontWeightOffset: Int,
        textLocaleList: LocaleList?,
    ) {
        val normalizedOffset = normalizeFontWeightOffset(fontWeightOffset)
        // Read active* outside snapshot tracking so TrefoilTheme does not subscribe to its own writes.
        val changedMask = Snapshot.withoutReadObservation {
            var mask = 0
            if (activeUiFontFamily != uiFontFamily) mask = mask or 1
            if (activeCodeFontFamily != codeFontFamily) mask = mask or 2
            if (activeCodeFontSizeSp != codeFontSizeSp) mask = mask or 4
            if (activeTextLocaleList != textLocaleList) mask = mask or 8
            if (activeFontWeightOffset != normalizedOffset) mask = mask or 16
            mask
        }
        if (changedMask == 0) return
        val uiChanged = (changedMask and 1) != 0
        val codeFontChanged = (changedMask and 2) != 0
        val codeSizeChanged = (changedMask and 4) != 0
        val localeChanged = (changedMask and 8) != 0
        val weightChanged = (changedMask and 16) != 0
        if (uiChanged) activeUiFontFamily = uiFontFamily
        if (codeFontChanged) activeCodeFontFamily = codeFontFamily
        if (codeSizeChanged) activeCodeFontSizeSp = codeFontSizeSp
        if (localeChanged) activeTextLocaleList = textLocaleList
        if (weightChanged) activeFontWeightOffset = normalizedOffset

        if (uiChanged || localeChanged || weightChanged) {
            cachedSection = baseSection.copy(
                fontFamily = uiFontFamily,
                fontWeight = adjustFontWeight(baseSection.fontWeight, normalizedOffset),
                localeList = textLocaleList,
            )
            cachedRowTitle = baseRowTitle.copy(
                fontFamily = uiFontFamily,
                fontWeight = adjustFontWeight(baseRowTitle.fontWeight, normalizedOffset),
                localeList = textLocaleList,
            )
            cachedPreview = basePreview.copy(
                fontFamily = uiFontFamily,
                fontWeight = adjustFontWeight(basePreview.fontWeight, normalizedOffset),
                localeList = textLocaleList,
            )
            cachedMeta = baseMeta.copy(
                fontFamily = uiFontFamily,
                fontWeight = adjustFontWeight(baseMeta.fontWeight, normalizedOffset),
                localeList = textLocaleList,
            )
            cachedMessage = baseMessage.copy(
                fontFamily = uiFontFamily,
                fontWeight = adjustFontWeight(baseMessage.fontWeight, normalizedOffset),
                localeList = textLocaleList,
            )
            cachedDisplay = baseDisplay.copy(
                fontFamily = uiFontFamily,
                fontWeight = adjustFontWeight(baseDisplay.fontWeight, normalizedOffset),
                localeList = textLocaleList,
            )
        }
        if (codeFontChanged || localeChanged || weightChanged) {
            cachedMono = baseMono.copy(
                fontFamily = codeFontFamily,
                fontWeight = adjustFontWeight(baseMono.fontWeight, normalizedOffset),
                localeList = textLocaleList,
            )
        }
        if (codeFontChanged || codeSizeChanged || localeChanged || weightChanged) {
            cachedCode = baseCode.copy(
                fontFamily = codeFontFamily,
                fontWeight = adjustFontWeight(baseCode.fontWeight, normalizedOffset),
                fontSize = codeFontSizeSp.sp,
                lineHeight = (codeFontSizeSp + 6).sp,
                localeList = textLocaleList,
            )
        }
    }

    /** Active UI font family following user appearance preference. */
    val uiFontFamily: FontFamily get() = activeUiFontFamily
    /** Active code/mono font family following user appearance preference. */
    val codeFontFamily: FontFamily get() = activeCodeFontFamily
    /** Active relative font-weight offset (-100..+200 in 50-unit steps). */
    val fontWeightOffset: Int get() = activeFontWeightOffset
    /** Uppercase section label, e.g. NEEDS YOU / WORKING / SAVED. Uppercase the string yourself. */
    val section: TextStyle get() = cachedSection
    /** Branch names, paths, commands: 12sp monospace medium. */
    val mono: TextStyle get() = cachedMono
    /** Code blocks and inline code inside messages. */
    val code: TextStyle get() = cachedCode
    /** Row title: 16/22 semibold. */
    val rowTitle: TextStyle get() = cachedRowTitle
    /** Row preview: 14/20 regular, muted. */
    val preview: TextStyle get() = cachedPreview
    /** Row meta line and timestamps: 13/18 medium, muted. */
    val meta: TextStyle get() = cachedMeta
    /** Assistant message body: 15/23. */
    val message: TextStyle get() = cachedMessage
    /** Big screen title such as "Machines": 32/38 bold, tight tracking. */
    val display: TextStyle get() = cachedDisplay
}

private val TrefoilShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun trefoilTypography(uiFontFamily: FontFamily, localeList: LocaleList?, fontWeightOffset: Int): Typography {
    val base = Typography()
    fun w(weight: FontWeight) = adjustFontWeight(weight, fontWeightOffset)
    fun TextStyle.withUiFont(weight: FontWeight? = null) = copy(fontFamily = uiFontFamily, fontWeight = w(weight ?: fontWeight ?: FontWeight.Normal), localeList = localeList)
    return Typography(
        displayLarge = base.displayLarge.withUiFont(FontWeight.Bold), displayMedium = base.displayMedium.withUiFont(FontWeight.Bold), displaySmall = base.displaySmall.withUiFont(FontWeight.Bold),
        headlineLarge = TrefoilType.baseDisplay.copy(fontFamily = uiFontFamily, fontWeight = w(FontWeight.Bold), localeList = localeList),
        headlineMedium = base.headlineMedium.withUiFont(FontWeight.Bold).copy(letterSpacing = (-0.02).em),
        headlineSmall = TextStyle(fontFamily = uiFontFamily, fontWeight = w(FontWeight.Bold), fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.01).em, localeList = localeList),
        titleLarge = TextStyle(fontFamily = uiFontFamily, fontWeight = w(FontWeight.Bold), fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.01).em, localeList = localeList),
        titleMedium = TextStyle(fontFamily = uiFontFamily, fontWeight = w(FontWeight.SemiBold), fontSize = 16.sp, lineHeight = 22.sp, localeList = localeList),
        titleSmall = TextStyle(fontFamily = uiFontFamily, fontWeight = w(FontWeight.SemiBold), fontSize = 14.sp, lineHeight = 20.sp, localeList = localeList),
        bodyLarge = TextStyle(fontFamily = uiFontFamily, fontWeight = w(FontWeight.Normal), fontSize = 16.sp, lineHeight = 22.sp, localeList = localeList),
        bodyMedium = TextStyle(fontFamily = uiFontFamily, fontWeight = w(FontWeight.Normal), fontSize = 15.sp, lineHeight = 22.sp, localeList = localeList),
        bodySmall = TextStyle(fontFamily = uiFontFamily, fontWeight = w(FontWeight.Normal), fontSize = 13.sp, lineHeight = 18.sp, localeList = localeList),
        labelLarge = TextStyle(fontFamily = uiFontFamily, fontWeight = w(FontWeight.SemiBold), fontSize = 14.sp, lineHeight = 20.sp, localeList = localeList),
        labelMedium = TextStyle(fontFamily = uiFontFamily, fontWeight = w(FontWeight.Medium), fontSize = 13.sp, lineHeight = 18.sp, localeList = localeList),
        labelSmall = TextStyle(fontFamily = uiFontFamily, fontWeight = w(FontWeight.Medium), fontSize = 12.sp, lineHeight = 16.sp, localeList = localeList),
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
    AppUiFont.NeoXiHei -> NeoXiHeiFamily
    AppUiFont.Custom -> platformCustomUiFontFamily() ?: NeoXiHeiFamily
}

internal fun resolveCodeFontFamily(codeFont: AppCodeFont): FontFamily = when (codeFont) {
    AppCodeFont.JetBrainsMono -> MonoFamily
    AppCodeFont.SystemDefault -> FontFamily.Default
    AppCodeFont.SystemMono -> FontFamily.Monospace
    AppCodeFont.ComicSans -> ComicFamily
    AppCodeFont.ComicSansBold -> ComicBoldFamily
    AppCodeFont.Huninn -> HuninnFamily
    AppCodeFont.NeoXiHei -> NeoXiHeiFamily
}

@Composable
fun TrefoilTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    appearance: ClientAppearanceSettings = ClientAppearanceSettings(),
    allowCustomBackdrop: Boolean = true,
    minFontScale: Float = MIN_UI_FONT_SCALE,
    content: @Composable () -> Unit,
) {
    if (appearance.uiFont == AppUiFont.Custom) {
        rememberPlatformEnsureCustomFontLoaded()
    }
    if (allowCustomBackdrop && (appearance.customBackgroundImageEnabled || appearance.colorPalette == AppColorPalette.WallpaperMonet)) {
        rememberPlatformEnsureCustomBackgroundLoaded()
    }
    if (appLanguageOverride != appearance.language) {
        appLanguageOverride = appearance.language
    }
    val useDark = when (appearance.themeMode) {
        AppThemeMode.Dark -> true
        AppThemeMode.Light -> false
        AppThemeMode.System -> darkTheme
    }
    val rawBackdrop = if (allowCustomBackdrop) platformCustomBackgroundImage() else null
    val hasBackdropImage = allowCustomBackdrop &&
        appearance.customBackgroundImageEnabled &&
        rawBackdrop != null
    val wallpaperSeed = if (appearance.colorPalette == AppColorPalette.WallpaperMonet) {
        rememberWallpaperMonetSeed(rawBackdrop, appearance.customBackgroundImageRevision)
    } else {
        null
    }
    val tokens = resolveTrefoilColors(
        appearance = appearance,
        dark = useDark,
        hasBackdropImage = hasBackdropImage,
        wallpaperSeed = wallpaperSeed,
    )
    val uiFontFamily = resolveUiFontFamily(appearance.uiFont)
    val codeFontFamily = resolveCodeFontFamily(appearance.codeFont)
    val codeFontSize = appearance.codeFontSizeSp.coerceIn(MIN_CODE_FONT_SIZE_SP, MAX_CODE_FONT_SIZE_SP)
    val fontWeightOffset = normalizeFontWeightOffset(appearance.fontWeightOffset)
    val textLocaleList = if (isChineseLocale()) LocaleList("zh-CN") else null
    TrefoilType.sync(
        uiFontFamily = uiFontFamily,
        codeFontFamily = codeFontFamily,
        codeFontSizeSp = codeFontSize,
        fontWeightOffset = fontWeightOffset,
        textLocaleList = textLocaleList,
    )
    val uiScale = appearance.fontScale.coerceIn(minFontScale, MAX_UI_FONT_SCALE)
    val uiZoom = normalizeUiZoom(appearance.uiZoom)
    val baseDensity = LocalUnscaledDensity.current ?: LocalDensity.current
    val scaledDensity = remember(baseDensity.density, baseDensity.fontScale, uiScale, uiZoom) {
        Density(density = baseDensity.density * uiZoom, fontScale = baseDensity.fontScale * uiScale)
    }
    val colorScheme = remember(tokens) { tokens.toMaterial() }
    val typography = remember(uiFontFamily, textLocaleList, fontWeightOffset) { trefoilTypography(uiFontFamily, textLocaleList, fontWeightOffset) }

    CompositionLocalProvider(
        LocalTrefoilColors provides tokens,
        LocalClientAppearance provides appearance,
        LocalCodeFontFamily provides codeFontFamily,
        LocalCodeFontSizeSp provides codeFontSize,
        LocalFontWeightOffset provides fontWeightOffset,
        LocalTimestampFormat provides appearance.timestampFormat,
        LocalUnscaledDensity provides baseDensity,
        LocalDensity provides scaledDensity,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = TrefoilShapes,
            content = content,
        )
    }
}

/** Shortcut: `Tf.colors.amber`. */
object Tf {
    val colors: TrefoilColors @Composable @ReadOnlyComposable get() = LocalTrefoilColors.current
}
