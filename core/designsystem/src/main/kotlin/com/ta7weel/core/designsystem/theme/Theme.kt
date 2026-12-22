package com.ta7weel.core.designsystem.theme

import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext

object Ta7weelTheme {
    val formatColors: FormatColors
        @Composable @ReadOnlyComposable
        get() = LocalFormatColors.current

    /** Android offers colours from the wallpaper since version 12. */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
    val supportsWallpaperColors: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
}

@Composable
fun Ta7weelTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    wallpaperColors: Boolean = false,
    content: @Composable () -> Unit
) {
    val colors = when {
        wallpaperColors && Ta7weelTheme.supportsWallpaperColors -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColors

        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, shapes = Ta7weelShapes, typography = PlexTypography) {
        CompositionLocalProvider(
            LocalFormatColors provides if (darkTheme) DarkFormatColors else LightFormatColors,
            LocalContentColor provides colors.onBackground,
            content = content
        )
    }
}
