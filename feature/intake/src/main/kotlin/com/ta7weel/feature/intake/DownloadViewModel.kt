package com.ta7weel.feature.intake

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.JobKind
import com.ta7weel.engine.api.DownloadOptions
import com.ta7weel.source.api.Link
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** Hands a link to the job system. The site is first contacted when the job runs. */
@HiltViewModel
internal class DownloadViewModel @Inject constructor(private val starter: DownloadStarter) : ViewModel() {
    val showsRights: Boolean = starter.showsRights
    val started: StateFlow<String?> = starter.started

    fun start(link: Link, name: String, isPrivate: Boolean) {
        val job = NewJob(
            kind = JobKind.Download,
            inputName = name,
            sourceLink = link.address,
            options = DownloadOptions(allowHttp = !link.isSecure).toJson(),
            isPrivate = isPrivate
        )
        starter.start(viewModelScope, name, listOf(job))
    }

    fun seen() = starter.seen()
}
