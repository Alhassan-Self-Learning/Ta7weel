package com.ta7weel.feature.intake

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.files.InputReader
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkFinder
import com.ta7weel.source.api.LinkRoute
import com.ta7weel.source.api.OpenSources
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Finds out what was shared, picked or pasted. It works offline, and never contacts the site of a link. */
@HiltViewModel
class IntakeViewModel @Inject constructor(
    private val inputs: InputReader,
    private val classifier: Lazy<LinkClassifier>,
    private val sources: Lazy<OpenSources>
) : ViewModel() {
    private val current = MutableStateFlow<IntakeState>(IntakeState.Empty)
    val state: StateFlow<IntakeState> = current.asStateFlow()
    private var work: Job? = null

    /** Replaces whatever was there before. */
    fun open(incoming: Incoming) {
        work?.cancel()
        current.value = IntakeState.Reading((incoming as? Incoming.Files)?.addresses?.size)
        work = viewModelScope.launch { current.value = lookAt(incoming) }
    }

    /** For a screen that Android can create again with the same intent. */
    fun openOnce(incoming: () -> Incoming) {
        if (current.value == IntakeState.Empty) open(incoming())
    }

    private suspend fun lookAt(incoming: Incoming): IntakeState = when (incoming) {
        is Incoming.Files -> readFiles(incoming)
        is Incoming.Text -> withContext(Dispatchers.IO) { readText(incoming.text) }
        is Incoming.Page -> IntakeState.Page(incoming.title, incoming.finds)
        Incoming.Nothing -> IntakeState.Refused(IntakeProblem.NothingReceived)
    }

    private suspend fun readFiles(incoming: Incoming.Files): IntakeState = coroutineScope {
        val slots = Semaphore(PARALLEL_READS)
        val results = incoming.addresses.map { address ->
            async {
                slots.withPermit {
                    try {
                        inputs.read(address)
                    } catch (_: FileProblem) {
                        null
                    }
                }
            }
        }.awaitAll()
        val usable: List<InputFile> = results.filterNotNull().filter { it.format != null }
        when {
            usable.isNotEmpty() -> IntakeState.Files(usable, leftOut = results.size - usable.size)
            results.all { it == null } -> IntakeState.Refused(IntakeProblem.UnreadableFiles, results.size)
            else -> IntakeState.Refused(IntakeProblem.UnsupportedFiles, results.size)
        }
    }

    private fun readText(text: String): IntakeState = when (val found = LinkFinder.find(text)) {
        LinkFinder.Result.None -> IntakeState.Refused(IntakeProblem.NoLink)

        LinkFinder.Result.Broken -> IntakeState.Refused(IntakeProblem.BrokenLink)

        is LinkFinder.Result.Found -> when (val route = classifier.get().classify(found.link)) {
            is LinkRoute.HandOff -> IntakeState.HandOff(route.platform, found.link)

            LinkRoute.PrivateNetwork -> IntakeState.Refused(IntakeProblem.PrivateNetwork)

            is LinkRoute.Open, LinkRoute.Direct -> when (val match = sources.get().find(found.link)) {
                is OpenSources.Match.On -> IntakeState.Download(found.link, match.platform)

                is OpenSources.Match.Off -> IntakeState.SwitchedOff(match.platform)

                null -> {
                    // A channel or a page of settings, on a platform where only posts can be read.
                    val platform = (route as? LinkRoute.Open)?.platform?.takeIf { it.guide != null }
                    if (platform == null) {
                        IntakeState.Download(found.link, null)
                    } else {
                        IntakeState.HandOff(platform, found.link, HandOffReason.NotAPost)
                    }
                }
            }
        }
    }

    private companion object {
        const val PARALLEL_READS = 4
    }
}
