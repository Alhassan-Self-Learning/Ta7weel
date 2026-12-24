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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.Fact
import com.ta7weel.core.designsystem.component.FactList
import com.ta7weel.core.designsystem.component.Notice
import com.ta7weel.core.designsystem.component.OptionChip
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.ScreenLayout
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.component.SwitchRow
import com.ta7weel.core.designsystem.format.ValueFormatter
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Sizes
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.core.settings.AppLanguage
import com.ta7weel.core.settings.AppSettings
import com.ta7weel.core.settings.LinkHistory
import com.ta7weel.core.settings.ThemeMode

/** Every change shows at once. */
@Composable
internal fun SettingsScreen(
    look: LookSettings,
    state: SettingsUiState,
    onBack: () -> Unit,
    lookActions: LookActions,
    actions: SettingsActions,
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
                Choices(AppLanguage.entries, look.language, { stringResource(it.label) }, lookActions.onLanguage)
            }
            Group(R.string.settings_theme) {
                Choices(ThemeMode.entries, look.theme, { stringResource(it.label) }, lookActions.onTheme)
                if (look.wallpaperColorsAvailable) {
                    SwitchRow(
                        stringResource(R.string.settings_wallpaper),
                        stringResource(R.string.settings_wallpaper_body),
                        look.wallpaperColors,
                        lookActions.onWallpaperColors
                    )
                }
            }
            Group(R.string.settings_saving) { Saving(state, actions) }
            Group(R.string.settings_downloads) { Downloads(state.downloads, actions.onDownloads) }
            Group(R.string.settings_background) {
                QuietButton(stringResource(R.string.settings_background_help), actions.onBackgroundHelp)
            }
            Group(R.string.settings_storage) { Storage(state) }
            Group(R.string.settings_problems) {
                Text(
                    stringResource(R.string.settings_problems_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                QuietButton(stringResource(R.string.settings_problems_report), actions.onReportProblem)
                if (state.hasCrashReport) QuietButton(stringResource(R.string.settings_crash), actions.onCrashReport)
            }
            Group(R.string.settings_about) {
                Text(
                    stringResource(R.string.settings_version, look.version),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    stringResource(R.string.settings_about_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                QuietButton(stringResource(R.string.settings_privacy), actions.onPrivacy)
                QuietButton(stringResource(R.string.settings_licences), actions.onLicences)
                lookActions.onOpenGallery?.let { QuietButton(stringResource(R.string.settings_gallery), it) }
                lookActions.onOpenTestJobs?.let { QuietButton(stringResource(R.string.settings_test_jobs), it) }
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
private fun ColumnScope.Saving(state: SettingsUiState, actions: SettingsActions) {
    val folder = state.folder
    Column {
        Text(stringResource(R.string.settings_folder), style = MaterialTheme.typography.titleMedium)
        Text(
            when {
                folder == null -> stringResource(R.string.settings_folder_shared)
                folder.name == null -> stringResource(R.string.settings_folder_chosen)
                else -> "\u2068${folder.name}\u2069"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    folder?.problem?.let { Notice(stringResource(it.savedElsewhere), DesignR.drawable.ic_info) }
    state.refused?.let { Notice(stringResource(it.cannotBeUsed), DesignR.drawable.ic_info) }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        QuietButton(stringResource(R.string.settings_folder_choose), actions.onChooseFolder)
        if (folder != null) QuietButton(stringResource(R.string.settings_folder_back), actions.onSharedFolders)
    }
    SwitchRow(
        stringResource(R.string.settings_location),
        stringResource(R.string.settings_location_body),
        state.keepLocation,
        actions.onKeepLocation
    )
}

/** Why the chosen folder is not used at the moment. */
private val FolderProblem.savedElsewhere: Int
    get() = when (this) {
        FolderProblem.AccessLost -> R.string.settings_folder_access
        FolderProblem.NotFound -> R.string.settings_folder_missing
        FolderProblem.ReadOnly, FolderProblem.Full, FolderProblem.CannotWrite -> R.string.settings_folder_read_only
    }

/** Why a folder that was just picked is not taken. */
private val FolderProblem.cannotBeUsed: Int
    get() = when (this) {
        FolderProblem.ReadOnly -> R.string.settings_folder_refused_read_only

        FolderProblem.AccessLost, FolderProblem.NotFound, FolderProblem.Full, FolderProblem.CannotWrite ->
            R.string.settings_folder_refused
    }

@Composable
private fun Storage(state: SettingsUiState) {
    val format = rememberValueFormatter()
    val files = pluralStringResource(R.plurals.settings_files, state.files, format.count(state.files))
    FactList(
        listOf(
            Fact(
                stringResource(R.string.settings_storage_files),
                stringResource(R.string.settings_storage_value, files, format.fileSize(state.fileBytes))
            ),
            Fact(stringResource(R.string.settings_storage_unfinished), format.fileSize(state.unfinishedBytes))
        )
    )
    Text(
        stringResource(R.string.settings_storage_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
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
    SwitchRow(
        stringResource(R.string.settings_updates),
        stringResource(R.string.settings_updates_body),
        downloads.updateDownloader,
        { onChange(downloads.copy(updateDownloader = it)) }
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
