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
import com.ta7weel.source.api.Link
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
    private val check = FindCheck(web)
    private val current = MutableStateFlow<Offer?>(null)

    /** Null while the site is asked what is there. */
    val offer: StateFlow<Offer?> = current.asStateFlow()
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
        work = viewModelScope.launch { current.value = check.check(page.finds) }
    }

    /** [sides] is the quality that was chosen for some of the streams. */
    fun start(title: String?, videos: List<PageFind.Media>, isPrivate: Boolean, sides: Map<Link, Int> = emptyMap()) {
        val first = videos.firstOrNull() ?: return
        starter.start(viewModelScope, nameOf(title, first)) {
            videos.mapIndexed { index, video ->
                NewJob(
                    kind = JobKind.Download,
                    inputName = nameOf(title, video, number = index + 1),
                    sourceLink = video.link.address,
                    // Picked, so the site is not asked for the name again.
                    options = DownloadOptions(
                        allowHttp = !video.link.isSecure,
                        picked = PickedFile(),
                        referer = video.referer,
                        side = sides[video.link]
                    ).toJson(),
                    isPrivate = isPrivate
                )
            }
        }
    }

    fun seen() = starter.seen()

    companion object {
        /** The title of the page. The names of the files themselves are often only numbers. */
        fun nameOf(title: String?, video: PageFind.Media, number: Int = 1): String {
            val own = LinkNames.of(video.link)
            val format = FileFormat.fromName(own)?.takeIf { it.kind != MediaKind.Document }
            val words = title?.trim().orEmpty()
            if (words.isEmpty()) return SafeName.clean(own)
            // A file behind a link brings its name as the title.
            if (FileFormat.fromName(words) != null) return SafeName.clean(words)
            val ending = format?.let { ".${it.extension}" }.orEmpty()
            return SafeName.clean(words + (if (number > 1) " $number" else "") + ending)
        }
    }
}
