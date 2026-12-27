package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.ui.platform.platformCustomBackgroundImage
import com.tajchert.trefoil.ui.platform.platformSupportsNativeBlur
import com.tajchert.trefoil.ui.platform.rememberPlatformBlurredBackgroundImage
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import com.tajchert.trefoil.ui.settings.MAX_BG_BLUR_DP
import com.tajchert.trefoil.ui.settings.MAX_BG_FROST_GRAY
import com.tajchert.trefoil.ui.settings.MAX_BG_FROST_OPACITY
import com.tajchert.trefoil.ui.settings.MIN_BG_BLUR_DP
import com.tajchert.trefoil.ui.settings.MIN_BG_FROST_GRAY
import com.tajchert.trefoil.ui.settings.MIN_BG_FROST_OPACITY
import java.util.Locale

/** Neutral frosted-glass gray targets tuned for crisp legibility in dark and light themes. */
private val DarkFrostGrayTarget = Color(0xFF454952)
private val LightFrostGrayTarget = Color(0xFFC2C7D0)

/**
 * Computes the frosted-glass tint overlay layered over a custom wallpaper.
 *
 * - `grayFactor = 0f` keeps the overlay faithful to the active theme / custom non-pure-black ground.
 * - Increasing `grayFactor` toward `1f` shifts the glass toward a neutral frosted gray tone.
 * - `opacity` controls how strongly the frosted veil diffuses the wallpaper underneath.
 */
internal fun computeFrostOverlayColor(
    baseBg: Color,
    isDark: Boolean,
    grayFactor: Float,
    opacity: Float,
): Color {
    val g = grayFactor.coerceIn(MIN_BG_FROST_GRAY, MAX_BG_FROST_GRAY)
    val a = opacity.coerceIn(MIN_BG_FROST_OPACITY, MAX_BG_FROST_OPACITY)
    val targetGray = if (isDark) DarkFrostGrayTarget else LightFrostGrayTarget
    return lerp(baseBg.copy(alpha = 1f), targetGray, g).copy(alpha = a)
}

/** Formats an opaque Compose [Color] as `#RRGGBB`. */
internal fun formatColorHex(color: Color): String {
    val r = (color.red * 255f).toInt().coerceIn(0, 255)
    val g = (color.green * 255f).toInt().coerceIn(0, 255)
    val b = (color.blue * 255f).toInt().coerceIn(0, 255)
    return String.format(Locale.ROOT, "#%02X%02X%02X", r, g, b)
}

/**
 * Full-bleed root backdrop rendered once behind [TrefoilApp]'s navigation shell.
 * When custom image mode is active and a bitmap is loaded, draws the wallpaper with GPU blur
 * (or fast off-thread box blur on Android < 12) topped by a configurable frosted-glass veil.
 */
@Composable
internal fun AppBackgroundBackdrop(
    appearance: ClientAppearanceSettings,
    modifier: Modifier = Modifier,
    imageOverride: ImageBitmap? = null,
) {
    val c = Tf.colors
    val rawBitmap = imageOverride ?: platformCustomBackgroundImage()
    val showImage = appearance.customBackgroundImageEnabled && rawBitmap != null
    val blurDp = appearance.backgroundBlurDp.coerceIn(MIN_BG_BLUR_DP, MAX_BG_BLUR_DP)
    val frostOpacity = appearance.backgroundFrostOpacity.coerceIn(0f, 1f)
    val frostColor = remember(c.bg, c.isDark, appearance.backgroundFrostGray, appearance.backgroundFrostOpacity) {
        computeFrostOverlayColor(
            baseBg = c.bg,
            isDark = c.isDark,
            grayFactor = appearance.backgroundFrostGray,
            opacity = appearance.backgroundFrostOpacity,
        )
    }
    val sheenBrush = remember(c.isDark, frostOpacity) {
        val sheenTop = Color.White.copy(
            alpha = (if (c.isDark) 0.055f else 0.14f) * (0.35f + 0.65f * frostOpacity),
        )
        Brush.verticalGradient(colors = listOf(sheenTop, Color.Transparent))
    }

    val renderBitmap = if (showImage) {
        rememberPlatformBlurredBackgroundImage(
            base = rawBitmap,
            blurDp = blurDp,
            revision = appearance.customBackgroundImageRevision,
        )
    } else {
        null
    }
    val overlayModifier = if (showImage) {
        Modifier.drawWithContent {
            drawContent()
            // Primary frosted-glass veil carrying user-selected gray factor & opacity.
            if (frostColor.alpha > 0.001f) {
                drawRect(color = frostColor)
            }
            // Subtle top-down glass sheen so frosted images feel dimensional rather than flat tint.
            drawRect(brush = sheenBrush)
        }
    } else {
        Modifier
    }
    // Keep GPU blur for platforms that return the unblurred base (Desktop); Android pre-blurs off-thread.
    val useNativeBlur = platformSupportsNativeBlur() && blurDp > 0.25f

    if (renderBitmap != null && !useNativeBlur) {
        Image(
            bitmap = renderBitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.fillMaxSize().clipToBounds().then(overlayModifier),
        )
    } else {
        Box(
            modifier
                .fillMaxSize()
                .then(if (renderBitmap == null) Modifier.background(c.bg) else Modifier)
                .clipToBounds()
                .then(overlayModifier),
        ) {
            if (renderBitmap != null) {
                Image(
                    bitmap = renderBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(radius = blurDp.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded),
                )
            }
        }
    }
}

/**
 * Compact live preview card inside Appearance settings demonstrating the current non-pure-black
 * ground tone, custom wallpaper blur, frosted-glass gray coefficient, and chat bubble legibility.
 */
@Composable
internal fun BackgroundLivePreviewCard(
    appearance: ClientAppearanceSettings,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(16.dp)
    val rawBackdrop = platformCustomBackgroundImage()
    val wallpaperSeed = if (appearance.colorPalette == com.tajchert.trefoil.ui.settings.AppColorPalette.WallpaperMonet) {
        rememberWallpaperMonetSeed(rawBackdrop, appearance.customBackgroundImageRevision)
    } else {
        null
    }
    val previewColors = resolveTrefoilColors(
        appearance = appearance,
        dark = c.isDark,
        hasBackdropImage = appearance.customBackgroundImageEnabled && rawBackdrop != null,
        wallpaperSeed = wallpaperSeed,
    )
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 136.dp)
            .clip(shape)
            .border(BorderStroke(1.dp, c.line), shape),
    ) {
        CompositionLocalProvider(LocalTrefoilColors provides previewColors) {
            AppBackgroundBackdrop(
                appearance = appearance,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(
            Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(previewColors.accent))
                    Text(
                        tr("Live preview", "实时效果预览"),
                        style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = previewColors.text,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = previewColors.s2,
                    border = BorderStroke(1.dp, previewColors.line),
                ) {
                    Text(
                        formatColorHex(previewColors.bg),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = TrefoilType.mono.copy(fontSize = 11.sp),
                        color = previewColors.muted,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = previewColors.s1,
                    border = BorderStroke(1.dp, previewColors.line),
                ) {
                    Text(
                        tr("Frosted glass keeps code & chat crisp over any wallpaper.", "磨砂玻璃层让任意壁纸上的对话与代码依然清晰易读。"),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = previewColors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = previewColors.accentSoft,
                        border = BorderStroke(1.dp, previewColors.accent.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Spacer(Modifier.width(2.dp))
                            Text(
                                tr("Sounds great!", "效果很通透！"),
                                style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                color = previewColors.text,
                            )
                        }
                    }
                }
            }
        }
    }
}
