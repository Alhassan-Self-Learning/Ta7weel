package com.ta7weel.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.ta7weel.core.designsystem.theme.DarkColors
import com.ta7weel.core.designsystem.theme.DarkFormatColors
import com.ta7weel.core.designsystem.theme.FormatColors
import com.ta7weel.core.designsystem.theme.LightColors
import com.ta7weel.core.designsystem.theme.LightFormatColors
import com.ta7weel.testing.MIN_TEXT_CONTRAST
import com.ta7weel.testing.contrastRatio
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the colours themselves, so a pair that no screenshot happens to show is still safe to use. */
class ColorContrastTest {
    @Test
    fun light() = check(LightColors, LightFormatColors)

    @Test
    fun dark() = check(DarkColors, DarkFormatColors)

    private fun check(colors: ColorScheme, formats: FormatColors) {
        val text = with(colors) {
            listOf(
                "primary" to (onPrimary to primary),
                "primaryContainer" to (onPrimaryContainer to primaryContainer),
                "secondary" to (onSecondary to secondary),
                "secondaryContainer" to (onSecondaryContainer to secondaryContainer),
                "muted on secondaryContainer" to (onSurfaceVariant to secondaryContainer),
                "error on secondaryContainer" to (error to secondaryContainer),
                "tertiary" to (onTertiary to tertiary),
                "tertiaryContainer" to (onTertiaryContainer to tertiaryContainer),
                "error" to (onError to error),
                "errorContainer" to (onErrorContainer to errorContainer),
                "inverseSurface" to (inverseOnSurface to inverseSurface),
                "inversePrimary" to (inversePrimary to inverseSurface),
                "source" to (formats.onSourceContainer to formats.sourceContainer),
                "target" to (formats.onTargetContainer to formats.targetContainer),
                "finished target" to (formats.onTarget to formats.target)
            ) + listOf(background, surfaceBright, surfaceContainer, surfaceContainerHigh).flatMap { surface ->
                listOf(onSurface, onSurfaceVariant, primary, error).map { "text on $surface" to (it to surface) }
            }
        }
        text.forEach { (name, pair) -> assertContrast(name, pair, MIN_TEXT_CONTRAST) }

        // Shapes that carry meaning need less contrast than text.
        assertContrast("progress on its track", formats.target to formats.sourceContainer, MIN_SHAPE_CONTRAST)
        assertContrast("chip outline", colors.outline to colors.background, MIN_SHAPE_CONTRAST)
    }

    private fun assertContrast(name: String, pair: Pair<Color, Color>, minimum: Double) {
        val contrast = contrastRatio(pair.first.toArgb(), pair.second.toArgb())
        assertTrue("$name: contrast is ${"%.2f".format(contrast)}, needs $minimum", contrast >= minimum)
    }

    private companion object {
        const val MIN_SHAPE_CONTRAST = 3.0
    }
}
