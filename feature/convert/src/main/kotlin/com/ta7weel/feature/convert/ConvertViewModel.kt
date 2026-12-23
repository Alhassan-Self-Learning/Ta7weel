package com.ta7weel.feature.convert

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConversionPlanner
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.Offer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the start of a conversion is. */
internal sealed interface Starting {
    data object NotYet : Starting

    /** The files are being opened. The screen has to stay until that is done. */
    data object Busy : Starting

    /** The job system has everything it needs, and the screen may close. */
    data class Done(val title: String) : Starting
}

@HiltViewModel
internal class ConvertViewModel @Inject constructor(
    private val jobs: JobSystem,
    private val planner: ConversionPlanner,
    private val presets: PresetStore,
    private val settings: SettingsStore
) : ViewModel() {
    private val current = MutableStateFlow<Starting>(Starting.NotYet)
    val starting: StateFlow<Starting> = current.asStateFlow()

    private val offered = MutableStateFlow<Choices>(Choices.Loading)
    val choices: StateFlow<Choices> = offered.asStateFlow()

    private var files: List<InputFile>? = null
    private var look: Job? = null

    /** Finds out what [files] can become. The same files again change nothing, as after turning the phone. */
    fun look(files: List<InputFile>, presetId: String?) {
        if (files == this.files) return
        this.files = files
        look?.cancel()
        offered.value = Choices.Loading
        look = viewModelScope.launch {
            val choices = choicesFor(files.mapNotNull { it.format }.distinct(), presetId)
            offered.value = choices
            if (choices is Choices.Ready && anyMoves(files)) changeReady { it.copy(moving = true) }
        }
    }

    private suspend fun choicesFor(sources: List<FileFormat>, presetId: String?): Choices {
        val kind = sources.map { it.kind }.distinct().singleOrNull() ?: return Choices.Mixed
        return when (val offer = planner.offer(sources)) {
            Offer.NothingInCommon -> Choices.Mixed

            is Offer.Unreadable -> Choices.Unsupported(offer.formats)

            is Offer.Targets -> {
                val targets = offer.formats.sortedBy { order.indexOf(it) }
                val preset = presetId?.let { presets.find(it) }?.takeIf { it.selection.target in targets }
                val selection = preset?.selection ?: startWith(targets, sources, presets.lastChoice(kind))
                Choices.Ready(targets, selection, sources, preset)
            }
        }
    }

    /** The last choice, unless the files have that format already. Then something new is the better guess. */
    private suspend fun startWith(targets: List<FileFormat>, sources: List<FileFormat>, last: Selection?): Selection {
        val new = targets.filterNot { target -> sources.all { it == target } }
        val target = last?.target?.takeIf { it in new } ?: new.firstOrNull() ?: targets.first()
        val options = last?.options ?: ConversionOptions()
        return Selection(target, options.copy(keepLocation = settings.settings.first().keepLocation))
    }

    /** A look at a few files is enough. The note is about all of them. */
    private suspend fun anyMoves(files: List<InputFile>): Boolean = files
        .filter { it.format in canMove }
        .take(MOST_LOOKS)
        .any { file -> file.format?.let { planner.probe(InputRef(file.uri, it)) }?.moving == true }

    fun choose(selection: Selection) = changeReady {
        it.copy(selection = selection, preset = it.preset?.takeIf { preset -> preset.selection == selection })
    }

    fun savePreset(name: String) = withReady { ready ->
        val preset = presets.save(name.trim(), ready.selection)
        changeReady { if (it.selection == preset.selection) it.copy(preset = preset) else it }
    }

    fun deletePreset() = withReady { ready ->
        ready.preset?.let { presets.delete(it) }
        changeReady { it.copy(preset = null) }
    }

    /** A second tap while the first is being handled does nothing. */
    fun start(title: String, files: List<InputFile>) = withReady { ready ->
        if (current.value != Starting.NotYet) return@withReady
        current.value = Starting.Busy
        jobs.submit(
            title,
            files.map {
                NewJob(
                    kind = JobKind.Conversion,
                    inputName = it.name,
                    inputSize = it.size,
                    sourceFormat = it.format,
                    targetFormat = ready.selection.target,
                    options = ready.selection.options.toJson(),
                    copyOf = it
                )
            }
        )
        current.value = Starting.Done(title)
        // The screen closes now, and this model with it.
        withContext(NonCancellable) {
            ready.preset?.let { presets.markUsed(it) }
            presets.rememberChoice(ready.sources.first().kind, ready.selection)
        }
    }

    /** Call when the screen has reacted, so that the next files can be started. */
    fun seen() {
        current.value = Starting.NotYet
    }

    private fun changeReady(change: (Choices.Ready) -> Choices) =
        offered.update { if (it is Choices.Ready) change(it) else it }

    private fun withReady(block: suspend (Choices.Ready) -> Unit) {
        val ready = offered.value as? Choices.Ready ?: return
        viewModelScope.launch { block(ready) }
    }

    private companion object {
        const val MOST_LOOKS = 10

        /** What opens everywhere comes first. */
        val order = listOf(FileFormat.Jpeg, FileFormat.WebP, FileFormat.Png, FileFormat.Heic, FileFormat.Avif)
        val canMove = setOf(FileFormat.Gif, FileFormat.WebP, FileFormat.Avif)
    }
}
