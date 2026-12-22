package com.ta7weel.core.settings

import android.app.UiModeManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The theme, kept in a small preferences file.
 *
 * It is needed before the first frame, and DataStore can only answer later, which would flash the wrong
 * theme. See docs/decisions/0006.
 */
class AppearanceSettings(private val context: Context) {
    private val preferences = appearancePreferences(context)
    private val state = MutableStateFlow(read())

    val appearance: StateFlow<Appearance> = state.asStateFlow()

    fun setTheme(theme: ThemeMode) {
        preferences.edit().putString(KEY_THEME, theme.name).apply()
        state.value = state.value.copy(theme = theme)
        tellAndroid(theme)
    }

    fun setWallpaperColors(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_WALLPAPER, enabled).apply()
        state.value = state.value.copy(wallpaperColors = enabled)
    }

    /** From Android 12 the system draws the launch screen, so it has to know the choice as well. */
    private fun tellAndroid(theme: ThemeMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        context.getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (theme) {
                ThemeMode.System -> UiModeManager.MODE_NIGHT_AUTO
                ThemeMode.Light -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.Dark -> UiModeManager.MODE_NIGHT_YES
            }
        )
    }

    private fun read() = Appearance(
        theme = ThemeMode.entries.find { it.name == preferences.getString(KEY_THEME, null) } ?: ThemeMode.System,
        wallpaperColors = preferences.getBoolean(KEY_WALLPAPER, false)
    )

    private companion object {
        const val KEY_THEME = "theme"
        const val KEY_WALLPAPER = "wallpaper_colors"
    }
}

internal fun appearancePreferences(context: Context): SharedPreferences =
    context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
