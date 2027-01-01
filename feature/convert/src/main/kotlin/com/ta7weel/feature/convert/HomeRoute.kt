package com.ta7weel.feature.convert

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.model.MediaKind
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** Null in the list means that it could not be read. */
@HiltViewModel
internal class HomeViewModel @Inject constructor(store: PresetStore) : ViewModel() {
    data class State(val loading: Boolean, val presets: List<Preset>?)

    private val attempts = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<State> = attempts
        .flatMapLatest {
            store.presets.map { State(loading = false, it) }.catch { emit(State(loading = false, null)) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STAY_MILLIS), State(loading = true, null))

    fun reload() = attempts.update { it + 1 }

    private companion object {
        const val STAY_MILLIS = 5_000L
    }
}

/**
 * The home screen with the presets of this phone. [onPreset] gets the id of the one that was tapped, and whether its
 * files can be something that the photo picker does not show.
 */
@Composable
fun HomeRoute(
    offline: Boolean,
    onChooseFiles: () -> Unit,
    onChoosePhotos: () -> Unit,
    onLink: (String) -> Unit,
    onBrowse: () -> Unit,
    onPreset: (id: String, anyFile: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val model: HomeViewModel = hiltViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val presets = state.presets
    ConvertScreen(
        state = when {
            state.loading -> ConvertUiState.Loading
            presets == null -> ConvertUiState.Failed
            else -> ConvertUiState.Ready(presets.map { it.toUi() })
        },
        offline = offline,
        onChooseFiles = onChooseFiles,
        onChoosePhotos = onChoosePhotos,
        onLink = onLink,
        onBrowse = onBrowse,
        onPreset = { tapped -> onPreset(tapped.id, presets?.find { it.id == tapped.id }?.needsFilePicker == true) },
        onRetry = model::reload,
        modifier = modifier,
        actions = actions
    )
}

@Composable
internal fun Preset.toUi() = PresetUi(
    id = id,
    name = title(),
    source = stringResource(
        when {
            id == PresetStore.SOUND_OF_VIDEOS || id == PresetStore.VIDEOS_AS_GIF -> R.string.convert_preset_videos
            selection.target.kind == MediaKind.Video -> R.string.convert_preset_videos
            selection.target.kind == MediaKind.Audio -> R.string.convert_preset_sounds
            else -> R.string.convert_preset_photos
        }
    ),
    target = selection.target.label
)

/** The photo picker of Android shows no sounds. */
internal val Preset.needsFilePicker get() =
    selection.target.kind == MediaKind.Audio && id != PresetStore.SOUND_OF_VIDEOS

@Composable
internal fun Preset.title(): String {
    val limit = rememberValueFormatter().fileSize(selection.options.maxBytes ?: 0)
    return name ?: stringResource(checkNotNull(builtInName), limit)
}
