package com.ta7weel.core.designsystem.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font as PlatformFont
import android.graphics.fonts.FontFamily as PlatformFontFamily
import android.graphics.fonts.FontStyle as PlatformFontStyle
import androidx.annotation.FontRes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import com.ta7weel.core.designsystem.R

/**
 * One weight of IBM Plex Sans that falls back to the same weight of IBM Plex Sans Arabic.
 *
 * A normal Compose font family would send Arabic letters in an English screen, such as a file name,
 * to the phone's own font. Pairing the two here keeps both scripts in one design everywhere.
 */
private class PlexFont(@param:FontRes val latin: Int, @param:FontRes val arabic: Int, override val weight: FontWeight) :
    AndroidFont(FontLoadingStrategy.Blocking, PlexLoader, FontVariation.Settings()) {
    override val style: FontStyle = FontStyle.Normal
}

private object PlexLoader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont): Typeface {
        val plex = font as PlexFont
        return pairedTypeface(context, plex.latin, plex.arabic, plex.weight.weight)
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface = loadBlocking(context, font)
}

internal fun pairedTypeface(context: Context, @FontRes latin: Int, @FontRes arabic: Int, weight: Int): Typeface {
    fun family(@FontRes id: Int) =
        PlatformFontFamily.Builder(PlatformFont.Builder(context.resources, id).build()).build()
    return Typeface.CustomFallbackBuilder(family(latin))
        .addCustomFallback(family(arabic))
        .setStyle(PlatformFontStyle(weight, PlatformFontStyle.FONT_SLANT_UPRIGHT))
        .setSystemFallback("sans-serif")
        .build()
}

private val Plex = FontFamily(
    PlexFont(R.font.plex_sans_regular, R.font.plex_sans_arabic_regular, FontWeight.Normal),
    PlexFont(R.font.plex_sans_medium, R.font.plex_sans_arabic_medium, FontWeight.Medium),
    PlexFont(R.font.plex_sans_semibold, R.font.plex_sans_arabic_semibold, FontWeight.SemiBold)
)

/** Line heights leave room for Arabic, which reaches further above and below the line. Never add letter spacing. */
private fun style(size: Int, line: Int, weight: FontWeight) = TextStyle(
    fontFamily = Plex,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = 0.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
)

internal val PlexTypography = Typography(
    displayLarge = style(44, 60, FontWeight.SemiBold),
    displayMedium = style(38, 54, FontWeight.SemiBold),
    displaySmall = style(34, 48, FontWeight.SemiBold),
    headlineLarge = style(30, 44, FontWeight.SemiBold),
    headlineMedium = style(26, 38, FontWeight.SemiBold),
    headlineSmall = style(22, 32, FontWeight.SemiBold),
    titleLarge = style(20, 30, FontWeight.SemiBold),
    titleMedium = style(16, 24, FontWeight.Medium),
    titleSmall = style(14, 22, FontWeight.Medium),
    bodyLarge = style(16, 26, FontWeight.Normal),
    bodyMedium = style(14, 22, FontWeight.Normal),
    bodySmall = style(13, 20, FontWeight.Normal),
    labelLarge = style(15, 22, FontWeight.Medium),
    labelMedium = style(13, 20, FontWeight.Medium),
    labelSmall = style(12, 18, FontWeight.Medium)
)
