package com.ta7weel.feature.settings

import androidx.compose.runtime.Immutable
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.core.settings.AppLanguage
import com.ta7weel.core.settings.LinkHistory
import com.ta7weel.core.settings.ThemeMode

/** What the app itself takes care of, because it has to know it before the first screen. */
@Immutable
data class LookSettings(
    val language: AppLanguage,
    val theme: ThemeMode,
    val wallpaperColors: Boolean,
    /** Wallpaper colours need Android 12. The switch is hidden on older phones. */
    val wallpaperColorsAvailable: Boolean,
    val version: String
)

/** [onOpenGallery] and [onOpenTestJobs] are null in release builds. */
class LookActions(
    val onLanguage: (AppLanguage) -> Unit = {},
    val onTheme: (ThemeMode) -> Unit = {},
    val onWallpaperColors: (Boolean) -> Unit = {},
    val onOpenGallery: (() -> Unit)? = null,
    val onOpenTestJobs: (() -> Unit)? = null
)

@Immutable
internal data class SettingsUiState(
    /** Null while files go to the shared folders. */
    val folder: ChosenFolder? = null,
    /** Why the folder that was picked last could not be taken. */
    val refused: FolderProblem? = null,
    val keepLocation: Boolean = false,
    val downloads: DownloadSettings,
    val files: Int = 0,
    val fileBytes: Long = 0,
    val unfinishedBytes: Long = 0,
    val hasCrashReport: Boolean = false
)

@Immutable
internal data class ChosenFolder(
    /** Null when its storage does not say. */
    val name: String?,
    val problem: FolderProblem? = null
)

@Immutable
internal data class DownloadSettings(
    val wifiOnly: Boolean,
    val parallel: Int,
    val linkHistory: LinkHistory,
    val updateDownloader: Boolean = true
)

internal class SettingsActions(
    val onChooseFolder: () -> Unit = {},
    val onSharedFolders: () -> Unit = {},
    val onKeepLocation: (Boolean) -> Unit = {},
    val onDownloads: (DownloadSettings) -> Unit = {},
    val onBackgroundHelp: () -> Unit = {},
    val onLicences: () -> Unit = {},
    val onPrivacy: () -> Unit = {},
    val onReportProblem: () -> Unit = {},
    val onCrashReport: () -> Unit = {}
)
