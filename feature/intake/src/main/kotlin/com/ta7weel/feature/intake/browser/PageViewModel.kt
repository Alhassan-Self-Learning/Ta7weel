package com.ta7weel.feature.intake.browser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.files.SafeName
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.MediaKind
import com.ta7weel.core.network.WebClient
import com.ta7weel.engine.api.DownloadOptions
import com.ta7weel.engine.api.PickedFile
import com.ta7weel.feature.intake.DownloadStarter
import com.ta7weel.feature.intake.IntakeState
import com.ta7weel.source.api.LinkNames
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Tidies what the browser found on a page, and hands over what the user picks. */
@HiltViewModel
internal class PageViewModel @Inject constructor(private val starter: DownloadStarter, web: WebClient) : ViewModel() {
    private val lists = StreamLists(web)
    private val current = MutableStateFlow<List<PageFind>?>(null)

    /** Null while the lists of the streams are compared. */
    val finds: StateFlow<List<PageFind>?> = current.asStateFlow()
    val showsRights: Boolean get() = starter.showsRights
    val started: StateFlow<String?> = starter.started
    private var page: IntakeState.Page? = null
    private var work: Job? = null

    /** Looks once at each page, however often the screen is created again. */
    fun open(page: IntakeState.Page) {
        if (page === this.page) return
        this.page = page
        work?.cancel()
        current.value = null
        work = viewModelScope.launch { current.value = lists.withoutVersions(page.finds) }
    }

    fun start(title: String?, videos: List<PageFind.Video>, isPrivate: Boolean) {
        val first = videos.firstOrNull() ?: return
        starter.start(viewModelScope, nameOf(title, first)) {
            videos.mapIndexed { index, video ->
                NewJob(
                    kind = JobKind.Download,
                    inputName = nameOf(title, video, number = index + 1),
                    sourceLink = video.link.address,
                    // Picked, so the site is not asked for the name again.
                    options = DownloadOptions(!video.link.isSecure, PickedFile(), video.referer).toJson(),
                    isPrivate = isPrivate
                )
            }
        }
    }

    fun seen() = starter.seen()

    companion object {
        /** The title of the page. The names of the files themselves are often only numbers. */
        fun nameOf(title: String?, video: PageFind.Video, number: Int = 1): String {
            val own = LinkNames.of(video.link)
            val format = FileFormat.fromName(own)?.takeIf { it.kind == MediaKind.Video }
            val words = title?.trim().orEmpty()
            if (words.isEmpty()) return SafeName.clean(own)
            // A file behind a link brings its name as the title.
            if (FileFormat.fromName(words) != null) return SafeName.clean(words)
            val ending = format?.let { ".${it.extension}" }.orEmpty()
            return SafeName.clean(words + (if (number > 1) " $number" else "") + ending)
        }
    }
}
