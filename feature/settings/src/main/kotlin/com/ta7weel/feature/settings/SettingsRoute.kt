package com.ta7weel.feature.settings

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun SettingsRoute(
    look: LookSettings,
    lookActions: LookActions,
    onBack: () -> Unit,
    onBackgroundHelp: () -> Unit,
    onLicences: () -> Unit,
    modifier: Modifier = Modifier
) {
    val model: SettingsViewModel = hiltViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleStartEffect(model) {
        model.look()
        onStopOrDispose {}
    }
    val picker = rememberLauncherForActivityResult(OpenDocumentTree()) { folder ->
        if (folder != null) model.saveTo(folder)
    }
    SettingsScreen(
        look = look,
        state = state,
        onBack = onBack,
        lookActions = lookActions,
        actions = SettingsActions(
            onChooseFolder = {
                try {
                    picker.launch(null)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.settings_folder_no_picker, Toast.LENGTH_LONG).show()
                }
            },
            onSharedFolders = { model.saveTo(null) },
            onKeepLocation = model::keepLocation,
            onDownloads = model::change,
            onBackgroundHelp = onBackgroundHelp,
            onLicences = onLicences
        ),
        modifier = modifier
    )
}
