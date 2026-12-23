package com.ta7weel.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.component.SwitchRow
import com.ta7weel.core.designsystem.format.ValueFormatter
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.settings.AppLanguage
import com.ta7weel.core.settings.AppSettings
import com.ta7weel.core.settings.LinkHistory
import com.ta7weel.core.settings.ThemeMode

@Immutable
data class SettingsUiState(
    val language: AppLanguage,
    val theme: ThemeMode,
    val wallpaperColors: Boolean,
    /** Wallpaper colours need Android 12. The switch is hidden on older phones. */
    val wallpaperColorsAvailable: Boolean,
    val downloads: DownloadSettings,
    val version: String
)

@Immutable
data class DownloadSettings(val wifiOnly: Boolean, val parallel: Int, val linkHistory: LinkHistory)

/** Every change shows at once. [onOpenGallery] and [onOpenTestJobs] are null in release builds. */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onLanguage: (AppLanguage) -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onWallpaperColors: (Boolean) -> Unit,
    onDownloads: (DownloadSettings) -> Unit,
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
                Choices(AppLanguage.entries, state.language, { stringResource(it.label) }, onLanguage)
            }
            Group(R.string.settings_theme) {
                Choices(ThemeMode.entries, state.theme, { stringResource(it.label) }, onTheme)
                if (state.wallpaperColorsAvailable) {
                    SwitchRow(
                        stringResource(R.string.settings_wallpaper),
                        stringResource(R.string.settings_wallpaper_body),
                        state.wallpaperColors,
                        onWallpaperColors
                    )
                }
            }
            Group(R.string.settings_downloads) { Downloads(state.downloads, onDownloads) }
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
private fun <T> Choices(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        options.forEach { OptionChip(label(it), it == selected, { onSelect(it) }) }
    }
}

@Composable
private fun ColumnScope.Downloads(downloads: DownloadSettings, onChange: (DownloadSettings) -> Unit) {
    val format = rememberValueFormatter()
    SwitchRow(
        stringResource(R.string.settings_wifi_only),
        stringResource(R.string.settings_wifi_only_body),
        downloads.wifiOnly,
        { onChange(downloads.copy(wifiOnly = it)) }
    )
    Label(R.string.settings_parallel, body = null)
    Choices(
        AppSettings.PARALLEL_DOWNLOADS.toList(),
        downloads.parallel,
        { format.count(it) },
        { onChange(downloads.copy(parallel = it)) }
    )
    Label(R.string.settings_links, R.string.settings_links_body)
    Choices(
        LinkHistory.entries,
        downloads.linkHistory,
        { label(it, format) },
        { onChange(downloads.copy(linkHistory = it)) }
    )
}

@Composable
private fun Label(@StringRes title: Int, @StringRes body: Int?) {
    Column(Modifier.padding(top = Spacing.s)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        if (body != null) {
            Text(
                stringResource(body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WallpaperSwitch(checked: Boolean, onChange: (Boolean) -> Unit) = SwitchRow(
    stringResource(R.string.settings_wallpaper),
    stringResource(R.string.settings_wallpaper_body),
    checked,
    onChange
)

@Composable
private fun label(history: LinkHistory, format: ValueFormatter): String {
    val days = history.days
    return when (days) {
        null -> stringResource(R.string.settings_links_forever)
        0 -> stringResource(R.string.settings_links_off)
        else -> pluralStringResource(R.plurals.settings_links_days, days, format.count(days))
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
