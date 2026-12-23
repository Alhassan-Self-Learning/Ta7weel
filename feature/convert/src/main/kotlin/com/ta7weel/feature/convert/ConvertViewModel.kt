package com.ta7weel.feature.convert

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.MediaKind
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConversionPlanner
import com.ta7weel.engine.api.Estimate
import com.ta7weel.engine.api.InputRef
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.Offer
import com.ta7weel.engine.api.PagePick
import com.ta7weel.engine.api.PageViewer
import com.ta7weel.engine.api.Passwords
import com.ta7weel.engine.api.joins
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
    private val settings: SettingsStore,
    private val viewer: PageViewer,
    private val passwords: Passwords
) : ViewModel() {
    private val current = MutableStateFlow<Starting>(Starting.NotYet)
    val starting: StateFlow<Starting> = current.asStateFlow()

    private val offered = MutableStateFlow<Choices>(Choices.Loading)
    val choices: StateFlow<Choices> = offered.asStateFlow()

    private var files: List<InputFile>? = null
    private var look: Job? = null
    private var estimating: Job? = null
    private var open: OpenFiles? = null

    /** Finds out what [files] can become. The same files again change nothing, as after turning the phone. */
    fun look(files: List<InputFile>, presetId: String?) {
        if (files == this.files) return
        this.files = files
        look?.cancel()
        open?.close()
        open = null
        offered.value = Choices.Loading
        look = viewModelScope.launch {
            val sources = files.mapNotNull { it.format }.distinct()
            val isMedia = sources.any { it.kind == MediaKind.Video || it.kind == MediaKind.Audio }
            val infos = if (isMedia) lookInto(files) else emptyList()
            val moves = !isMedia && anyMoves(files)
            val media = infos.singleOrNull()?.takeIf { files.size == 1 }
            val choices = choicesFor(files, sources, presetId, media, moves)
            offered.value = choices
            if (choices !is Choices.Ready) return@launch
            if (choices.document != null) launch { openAll(files) }
            if (isMedia) {
                changeReady { it.copy(hdr = infos.any(MediaInfo::hdr)) }
                estimate()
            }
        }
    }

    /** A few files are enough. What it finds is only advice for all of them. */
    private suspend fun lookInto(files: List<InputFile>): List<MediaInfo> =
        files.take(MOST_LOOKS).mapNotNull { file -> file.format?.let { planner.probe(InputRef(file.uri, it)) } }

    /** Only for a few files. Nobody waits for a hundred videos to be opened, and a wrong number helps nobody. */
    private fun estimate() {
        estimating?.cancel()
        val files = files?.takeIf { it.size <= MOST_LOOKS } ?: return
        val ready = offered.value as? Choices.Ready ?: return
        if (ready.sources.first().kind !in setOf(MediaKind.Video, MediaKind.Audio)) return
        estimating = viewModelScope.launch {
            val (target, options) = ready.relevant()
            val each = files.map { file ->
                file.format?.let { planner.estimate(InputRef(file.uri, it), target, options) }
            }
            val sum = Estimate(each.sumOf { it?.bytes ?: 0 }, each.any { it?.losesQuality == true })
            changeReady {
                if (it.selection ==
                    ready.selection
                ) {
                    it.copy(estimate = sum.takeIf { null !in each })
                } else {
                    it
                }
            }
        }
    }

    private suspend fun openAll(files: List<InputFile>) {
        val opened = OpenFiles(files, viewer, passwords).also { open = it }
        files.indices.forEach { settle(it, opened.open(it)) }
    }

    private fun settle(file: Int, state: FileState) = changeReady { it.copy(document = it.document?.with(file, state)) }

    fun unlock(question: PasswordQuestion, password: String) {
        val opened = open ?: return
        viewModelScope.launch {
            val before = (offered.value as? Choices.Ready)?.document?.files?.getOrNull(question.file)?.state
            settle(question.file, FileState.Opening)
            var state = opened.open(question.file, password)
            // The password for reading opens the file as well, but the question was about the one for changing.
            if (question.forRights && state is FileState.Open && !(state.mayChange && state.mayCopy)) {
                state = state.copy(wrong = true)
            }
            // Without a password this file still opens, only with fewer rights.
            if (state is FileState.Locked && before is FileState.Open) state = before.copy(wrong = true)
            settle(question.file, state)
        }
    }

    fun arrange(change: (PageList) -> PageList) = changeReady { ready ->
        ready.copy(document = ready.document?.let { it.copy(pages = change(it.pages)) })
    }

    suspend fun picture(pick: PagePick, width: Int): Bitmap? = open?.picture(pick.file, pick.page, width)

    private suspend fun choicesFor(
        files: List<InputFile>,
        sources: List<FileFormat>,
        presetId: String?,
        media: MediaInfo?,
        moves: Boolean
    ): Choices {
        val kind = kindOf(sources)
        val join = sources.all { it.joins(FileFormat.Pdf) }
        if (kind == null && !join) return Choices.Mixed
        return when (val offer = planner.offer(sources)) {
            Offer.NothingInCommon -> Choices.Mixed

            is Offer.Unreadable -> Choices.Unsupported(offer.formats)

            is Offer.Targets -> {
                val targets = offer.formats.filter {
                    (kind != null || it == FileFormat.Pdf) && (media == null || media.canBecome(it)) &&
                        (kind != MediaKind.Image || makesSense(it, files.size, moves))
                }.sortedBy { (if (kind == MediaKind.Image) order else mediaOrder).indexOf(it) }
                if (targets.isEmpty()) return if (kind == null) Choices.Mixed else Choices.Unsupported(sources)
                val preset = presetId?.let { presets.find(it) }?.takeIf { it.selection.target in targets }
                val selection =
                    preset?.selection
                        // A GIF that moves is mostly wanted as a video. As a picture it would stop moving.
                        ?: startWith(
                            if (moves) targets.sortedByDescending { it == FileFormat.Mp4 } else targets,
                            sources,
                            kind?.takeIf { !moves }?.let { presets.lastChoice(it) },
                            files.size
                        )
                val document = DocumentState(files.map { SourceFile(it.name, checkNotNull(it.format)) })
                Choices.Ready(
                    targets,
                    selection,
                    sources,
                    preset,
                    moving = moves,
                    media = media,
                    videoCodecs = planner.videoCodecs(sources, FileFormat.Mp4),
                    document = document.takeIf { join && FileFormat.Pdf in targets && files.all { it.format != null } },
                    files = files.size,
                    canMove = kind == MediaKind.Image && files.size > 1 &&
                        sources.all { planner.convertersFor(it, FileFormat.Gif, joined = true).isNotEmpty() },
                    kept = targets.associateWith { planner.kept(sources, it) }
                )
            }
        }
    }

    /** There is no sound to take out of a silent video, and no picture in a video file that only has sound. */
    private fun MediaInfo.canBecome(target: FileFormat) = when (target.kind) {
        MediaKind.Audio -> hasSound
        MediaKind.Video -> hasPicture
        else -> true
    }

    /** One photo alone cannot become a GIF, and only a picture that moves can become a video. */
    private fun makesSense(target: FileFormat, files: Int, moves: Boolean) = when (target) {
        FileFormat.Gif -> files > 1
        FileFormat.Mp4 -> moves
        else -> true
    }

    /** The last choice, unless the files have that format already. Then something new is the better guess. */
    private suspend fun startWith(
        targets: List<FileFormat>,
        sources: List<FileFormat>,
        last: Selection?,
        files: Int
    ): Selection {
        // Several PDFs are mostly there to be joined.
        val new = targets.filterNot { target ->
            sources.all { it == target } && !(files > 1 && target == FileFormat.Pdf)
        }
            .sortedByDescending { files > 1 && it in sources && it == FileFormat.Pdf }
        val target =
            last?.target?.takeIf { it in new && new.first() != FileFormat.Pdf } ?: new.firstOrNull() ?: targets.first()
        val options = last?.options ?: ConversionOptions()
        return Selection(target, options.copy(keepLocation = settings.settings.first().keepLocation))
    }

    /** A look at a few files is enough. The note is about all of them. */
    private suspend fun anyMoves(files: List<InputFile>): Boolean = files
        .filter { it.format in canMove }
        .take(MOST_LOOKS)
        .any { file -> file.format?.let { planner.probe(InputRef(file.uri, it)) }?.moving == true }

    fun choose(selection: Selection) {
        changeReady {
            it.copy(
                selection = selection,
                preset = it.preset?.takeIf { preset -> preset.selection == selection.forAnyFile() },
                estimate = null
            )
        }
        estimate()
    }

    fun savePreset(name: String) = withReady { ready ->
        val preset = presets.save(name.trim(), ready.selection.forAnyFile())
        changeReady { if (it.selection.forAnyFile() == preset.selection) it.copy(preset = preset) else it }
    }

    fun deletePreset() = withReady { ready ->
        ready.preset?.let { presets.delete(it) }
        changeReady { it.copy(preset = null) }
    }

    /**
     * A second tap while the first is being handled does nothing.
     *
     * [joinedName] makes the name of a file that several others go into, out of the name of the first one.
     */
    fun start(title: String, files: List<InputFile>, joinedName: (String) -> String = { it }) = withReady { ready ->
        if (current.value != Starting.NotYet || !ready.canStart) return@withReady
        current.value = Starting.Busy
        jobs.submit(title, newJobs(ready, files, joinedName))
        current.value = Starting.Done(title)
        // The screen closes now, and this model with it.
        withContext(NonCancellable) {
            ready.preset?.let { presets.markUsed(it) }
            kindOf(ready.sources)?.let { presets.rememberChoice(it, ready.selection) }
        }
    }

    internal fun newJobs(ready: Choices.Ready, files: List<InputFile>, joinedName: (String) -> String): List<NewJob> {
        val document = ready.document
        if (ready.joinsMoving) return listOf(newJob(ready, files, files.indices.toList(), null, files.first().name))
        // A damaged file was named on the screen, and the others go on without it.
        val used = files.indices.filter { document?.files?.get(it)?.state !is FileState.Failed }
        if (document != null && ready.joinsAll && used.size > 1) {
            val picks = document.pages.takeIf {
                it.isChanged
            }?.items?.map { it.pick.copy(file = used.indexOf(it.pick.file)) }
            val name = document.pages.items.firstOrNull()?.pick?.file ?: used.first()
            return listOf(newJob(ready, used.map(files::get), used, picks, joinedName(files[name].name)))
        }
        return used.map { index ->
            // Only a single file has been arranged. With several the pages belong to the joined file.
            val picks = document?.pages?.takeIf {
                it.isChanged && used.size == 1 && ready.showsPages
            }?.items?.map { it.pick.copy(file = 0) }
            newJob(ready, listOf(files[index]), listOf(index), picks, files[index].name)
        }
    }

    private fun newJob(
        ready: Choices.Ready,
        inputs: List<InputFile>,
        places: List<Int>,
        picks: List<PagePick>?,
        name: String
    ): NewJob {
        val selection = ready.relevant()
        val keys = places.map { open?.passwordKeys?.getOrNull(it) }.takeIf { all -> all.any { it != null } }.orEmpty()
        val options = selection.options.run { copy(document = document.copy(pages = picks, passwordKeys = keys)) }
        return NewJob(
            kind = JobKind.Conversion,
            inputName = name,
            inputSize = inputs.map { it.size }.takeIf { null !in it }?.sumOf { it ?: 0 },
            sourceFormat = inputs.map { it.format }.distinct().singleOrNull(),
            targetFormat = selection.target,
            options = options.toJson(),
            copyOf = inputs.first(),
            joined = inputs.drop(1)
        )
    }

    override fun onCleared() {
        open?.close()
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
        val order = listOf(
            FileFormat.Jpeg,
            FileFormat.WebP,
            FileFormat.Png,
            FileFormat.Heic,
            FileFormat.Avif,
            FileFormat.Gif,
            FileFormat.Mp4,
            FileFormat.Txt,
            FileFormat.Pdf
        )

        /** For videos and sounds. */
        val mediaOrder = listOf(
            FileFormat.Mp4,
            FileFormat.Mp3,
            FileFormat.M4a,
            FileFormat.Gif,
            FileFormat.WebP,
            FileFormat.Wav,
            FileFormat.Flac,
            FileFormat.Opus,
            FileFormat.Ogg,
            FileFormat.Txt,
            FileFormat.Html,
            FileFormat.Csv,
            FileFormat.Pdf
        )

        fun kindOf(formats: List<FileFormat>) = formats.map { it.kind }.distinct().singleOrNull()
        val canMove = setOf(FileFormat.Gif, FileFormat.WebP, FileFormat.Avif)
    }
}
