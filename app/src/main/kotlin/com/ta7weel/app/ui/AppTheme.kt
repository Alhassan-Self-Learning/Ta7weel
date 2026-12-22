package com.ta7weel.app.ui

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.settings.Appearance
import com.ta7weel.core.settings.ThemeMode

/** The theme the user chose, for every activity of the app. */
@Composable
fun AppTheme(appearance: Appearance, content: @Composable () -> Unit) {
    val dark = when (appearance.theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val activity = LocalActivity.current as? ComponentActivity
    // The icons in the status bar follow the theme of the app, which can differ from the phone's.
    DisposableEffect(activity, dark) {
        val clear = Color.Transparent.toArgb()
        val bars = SystemBarStyle.auto(clear, clear) { dark }
        activity?.enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        onDispose {}
    }
    Ta7weelTheme(darkTheme = dark, wallpaperColors = appearance.wallpaperColors, content = content)
}
