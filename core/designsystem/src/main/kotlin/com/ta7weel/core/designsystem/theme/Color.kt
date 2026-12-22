package com.ta7weel.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Copper turns green as it changes: copper marks what a file is, verdigris marks what it becomes.
 *
 * These stay the same when the user picks wallpaper colours, because here colour carries meaning.
 */
@Immutable
data class FormatColors(
    val sourceContainer: Color,
    val onSourceContainer: Color,
    val targetContainer: Color,
    val onTargetContainer: Color,
    val target: Color,
    val onTarget: Color
)

internal val LightFormatColors = FormatColors(
    sourceContainer = Color(0xFFF6DECF),
    onSourceContainer = Color(0xFF6E3213),
    targetContainer = Color(0xFFC9EADF),
    onTargetContainer = Color(0xFF0B4A3E),
    target = Color(0xFF196B5B),
    onTarget = Color(0xFFFFFFFF)
)

internal val DarkFormatColors = FormatColors(
    sourceContainer = Color(0xFF5E2E14),
    onSourceContainer = Color(0xFFFFD3BA),
    targetContainer = Color(0xFF0E4F43),
    onTargetContainer = Color(0xFFB4EFDF),
    target = Color(0xFF6FD0B8),
    onTarget = Color(0xFF00382E)
)

internal val LocalFormatColors = staticCompositionLocalOf { LightFormatColors }

internal val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF196B5B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC9EADF),
    onPrimaryContainer = Color(0xFF0B4A3E),
    inversePrimary = Color(0xFF6FD0B8),
    secondary = Color(0xFF46595F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD3DFE2),
    onSecondaryContainer = Color(0xFF16262C),
    tertiary = Color(0xFFA4542A),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF6DECF),
    onTertiaryContainer = Color(0xFF6E3213),
    background = Color(0xFFEDF1F2),
    onBackground = Color(0xFF12191C),
    surface = Color(0xFFEDF1F2),
    onSurface = Color(0xFF12191C),
    surfaceVariant = Color(0xFFDCE3E6),
    onSurfaceVariant = Color(0xFF45535A),
    surfaceTint = Color(0xFF196B5B),
    inverseSurface = Color(0xFF263236),
    inverseOnSurface = Color(0xFFEDF1F2),
    error = Color(0xFFB3202C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFBDDDE),
    onErrorContainer = Color(0xFF7A0F1B),
    outline = Color(0xFF6B797F),
    outlineVariant = Color(0xFFC3CED2),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD3DCDF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F9FA),
    surfaceContainer = Color(0xFFE4EAEC),
    surfaceContainerHigh = Color(0xFFDCE3E6),
    surfaceContainerHighest = Color(0xFFD3DCDF)
)

internal val DarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF6FD0B8),
    onPrimary = Color(0xFF00382E),
    primaryContainer = Color(0xFF0E4F43),
    onPrimaryContainer = Color(0xFFB4EFDF),
    inversePrimary = Color(0xFF196B5B),
    secondary = Color(0xFFB3C6CC),
    onSecondary = Color(0xFF1C2C32),
    secondaryContainer = Color(0xFF33444A),
    onSecondaryContainer = Color(0xFFD3E2E7),
    tertiary = Color(0xFFF2B48F),
    onTertiary = Color(0xFF4A2008),
    tertiaryContainer = Color(0xFF5E2E14),
    onTertiaryContainer = Color(0xFFFFD3BA),
    background = Color(0xFF0F1618),
    onBackground = Color(0xFFE3EAEC),
    surface = Color(0xFF0F1618),
    onSurface = Color(0xFFE3EAEC),
    surfaceVariant = Color(0xFF263236),
    onSurfaceVariant = Color(0xFFA9B7BC),
    surfaceTint = Color(0xFF6FD0B8),
    inverseSurface = Color(0xFFE3EAEC),
    inverseOnSurface = Color(0xFF1A2326),
    error = Color(0xFFFFB3B4),
    onError = Color(0xFF5F0713),
    errorContainer = Color(0xFF7A1A24),
    onErrorContainer = Color(0xFFFFDADA),
    outline = Color(0xFF7E8D93),
    outlineVariant = Color(0xFF3A484D),
    surfaceBright = Color(0xFF222E32),
    surfaceDim = Color(0xFF0F1618),
    surfaceContainerLowest = Color(0xFF0A1012),
    surfaceContainerLow = Color(0xFF172023),
    surfaceContainer = Color(0xFF1B2529),
    surfaceContainerHigh = Color(0xFF243034),
    surfaceContainerHighest = Color(0xFF2E3B40)
)
