package com.ta7weel.feature.intake

import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.files.SafeName
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.DownloadOptions
import com.ta7weel.engine.api.PickedFile
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkNames
import com.ta7weel.source.api.OpenSources
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Asks a platform what is in a post, and hands over what the user picks from it. */
@HiltViewModel
internal class PostViewModel @Inject constructor(
    private val sources: Lazy<OpenSources>,
    private val starter: DownloadStarter,
    web: WebClient
) : ViewModel(),
    PostActions {
    private val previews = Previews(web)
    private val current = MutableStateFlow<PostState>(PostState.Looking)
    val state: StateFlow<PostState> = current.asStateFlow()
    override val showsRights: Boolean = starter.showsRights
    val started: StateFlow<String?> = starter.started
    private var asked: Link? = null
    private var allowsHttp = false
    private var work: Job? = null

    /** Asks once for each link, however often the screen is created again. */
    fun open(link: Link) {
        if (link == asked) return
        asked = link
        allowsHttp = false
        ask(link)
    }

    override fun tryAgain() {
        asked?.let(::ask)
    }

    /** The user has seen what it means that the address is not encrypted. */
    override fun acceptHttp() {
        allowsHttp = true
        tryAgain()
    }

    private fun ask(link: Link) {
        work?.cancel()
        current.value = PostState.Looking
        work = viewModelScope.launch { current.value = withContext(Dispatchers.Default) { answer(link) } }
    }

    private suspend fun answer(link: Link): PostState {
        val match = sources.get().find(link) as? OpenSources.Match.On ?: return PostState.NotHere
        val answer = try {
            match.source.resolve(link, allowsHttp)
        } catch (e: WebProblem) {
            val asksForHttp = e.code == ErrorCode.InsecureLink && !link.isSecure && !allowsHttp
            return if (asksForHttp) PostState.AsksForHttp else PostState.NoAnswer(e.code)
        }
        return when (answer) {
            is Resolution.Items -> PostState.Found(answer.post, answer.items, answer.onlyOne, suggested(answer))
            is Resolution.Refused -> PostState.Refused(answer.problem, answer.wait)
            Resolution.NotHere -> PostState.NotHere
            is Resolution.NeedsHandOff -> PostState.NoAnswer(ErrorCode.RestrictedPlatform)
            is Resolution.Unsupported -> PostState.NoAnswer(answer.reason)
        }
    }

    private fun suggested(answer: Resolution.Items): Set<Int> {
        val all = answer.items.indices.filter { answer.items[it].isSuggested }
        return (if (answer.onlyOne) all.take(1) else all).toSet()
    }

    override fun pick(index: Int, isPicked: Boolean) = change { found ->
        when {
            found.onlyOne -> setOf(index)
            isPicked -> found.picked + index
            else -> found.picked - index
        }
    }

    override fun pickAll() = change { it.items.indices.toSet() }

    override fun pickNone() = change { emptySet() }

    private fun change(picked: (PostState.Found) -> Set<Int>) {
        val found = current.value as? PostState.Found ?: return
        current.value = found.copy(picked = picked(found))
    }

    override suspend fun preview(link: Link): ImageBitmap? = previews.load(link)

    override fun start(isPrivate: Boolean) {
        val found = current.value as? PostState.Found ?: return
        val downloads = found.chosen.map { download(it, found, isPrivate) }
        val first = downloads.firstOrNull() ?: return
        val title = found.post?.title?.takeIf { downloads.size > 1 } ?: first.inputName
        starter.start(viewModelScope, title) { downloads }
    }

    private fun download(item: RemoteItem, found: PostState.Found, isPrivate: Boolean): NewJob {
        val name = SafeName.clean(item.name ?: LinkNames.of(item.link))
        val conversion = item.savedAs?.let {
            NewJob(
                kind = JobKind.Conversion,
                inputName = name,
                options = ConversionOptions().toJson(),
                sourceFormat = FileFormat.fromName(name),
                targetFormat = it,
                isPrivate = isPrivate
            )
        }
        return NewJob(
            kind = JobKind.Download,
            inputName = name,
            inputSize = item.size,
            // Of the file where it has one. Forgetting the links then forgets everything.
            sourceLink = item.link.address,
            targetFormat = FileFormat.fromName(name),
            options = DownloadOptions(
                allowHttp = !item.link.isSecure,
                picked = PickedFile(found.post?.author, found.post?.licence, item.choice)
            ).toJson(),
            isPrivate = isPrivate,
            then = conversion
        )
    }

    fun seen() = starter.seen()
}
