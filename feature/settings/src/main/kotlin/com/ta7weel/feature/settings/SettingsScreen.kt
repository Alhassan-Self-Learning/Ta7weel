package com.ta7weel.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.settings.AppLanguage
import com.ta7weel.core.settings.ThemeMode

@Immutable
data class SettingsUiState(
    val language: AppLanguage,
    val theme: ThemeMode,
    val wallpaperColors: Boolean,
    /** Wallpaper colours need Android 12. The switch is hidden on older phones. */
    val wallpaperColorsAvailable: Boolean,
    val version: String
)

/** Every change shows at once. [onOpenGallery] and [onOpenTestJobs] are null in release builds. */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onLanguage: (AppLanguage) -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onWallpaperColors: (Boolean) -> Unit,
    onBackgroundHelp: () -> Unit,
    onOpenGallery: (() -> Unit)?,
    onOpenTestJobs: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    ScreenLayout(stringResource(R.string.settings_title), modifier, onBack = onBack) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = Sizes.readableWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.screen)
                .padding(top = Spacing.s, bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl)
        ) {
            Group(R.string.settings_language) {
                Choices(AppLanguage.entries, state.language, { it.label }, onLanguage)
            }
            Group(R.string.settings_theme) {
                Choices(ThemeMode.entries, state.theme, { it.label }, onTheme)
                if (state.wallpaperColorsAvailable) WallpaperSwitch(state.wallpaperColors, onWallpaperColors)
            }
            Group(R.string.settings_background) {
                QuietButton(stringResource(R.string.settings_background_help), onBackgroundHelp)
            }
            Group(R.string.settings_about) {
                Text(
                    stringResource(R.string.settings_version, state.version),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    stringResource(R.string.settings_preview),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (onOpenGallery != null) QuietButton(stringResource(R.string.settings_gallery), onOpenGallery)
                if (onOpenTestJobs != null) QuietButton(stringResource(R.string.settings_test_jobs), onOpenTestJobs)
            }
        }
    }
}

@Composable
private fun Group(@StringRes title: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SectionTitle(stringResource(title))
        content()
    }
}

@Composable
private fun <T> Choices(options: List<T>, selected: T, label: (T) -> Int, onSelect: (T) -> Unit) {
    FlowRow(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        options.forEach { OptionChip(stringResource(label(it)), it == selected, { onSelect(it) }) }
    }
}

@Composable
private fun WallpaperSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceBright) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(checked, role = Role.Switch, onValueChange = onChange)
                .heightIn(min = Sizes.mainButton)
                .padding(horizontal = Spacing.l, vertical = Spacing.m),
            horizontalArrangement = Arrangement.spacedBy(Spacing.l),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_wallpaper), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.settings_wallpaper_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = checked, onCheckedChange = null)
        }
    }
}

private val AppLanguage.label: Int
    get() = when (this) {
        AppLanguage.System -> R.string.settings_language_system
        AppLanguage.English -> R.string.settings_language_english
        AppLanguage.Arabic -> R.string.settings_language_arabic
    }

private val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.System -> R.string.settings_theme_system
        ThemeMode.Light -> R.string.settings_theme_light
        ThemeMode.Dark -> R.string.settings_theme_dark
    }
