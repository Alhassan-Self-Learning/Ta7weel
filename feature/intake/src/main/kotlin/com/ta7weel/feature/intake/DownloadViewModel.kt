package com.ta7weel.feature.intake

import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.JobKind
import com.ta7weel.engine.api.DownloadOptions
import com.ta7weel.source.api.Link
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Hands a link to the job system. The site is first contacted when the job runs. */
@HiltViewModel
internal class DownloadViewModel @Inject constructor(
    private val jobs: JobSystem,
    @ApplicationContext context: Context
) : ViewModel() {
    // In a file that is never backed up, because the answer belongs to this phone.
    private val preferences = context.getSharedPreferences("notices", Context.MODE_PRIVATE)

    /** True until the first download has been started. */
    val showsRights: Boolean = !preferences.getBoolean(RIGHTS_SEEN, false)
    private val current = MutableStateFlow<String?>(null)

    /** The title of the download, as soon as the job system has it. */
    val started: StateFlow<String?> = current.asStateFlow()
    private var isBusy = false

    /** Starting is the user's answer to every note on the screen. A second tap does nothing. */
    fun start(link: Link, name: String, isPrivate: Boolean) {
        if (isBusy) return
        isBusy = true
        preferences.edit { putBoolean(RIGHTS_SEEN, true) }
        viewModelScope.launch {
            val job = NewJob(
                kind = JobKind.Download,
                inputName = name,
                sourceLink = link.address,
                options = DownloadOptions(allowHttp = !link.isSecure).toJson(),
                isPrivate = isPrivate
            )
            jobs.submit(name, listOf(job))
            current.value = name
        }
    }

    /** Call when the screen has reacted, so that the next link can be started. */
    fun seen() {
        current.value = null
        isBusy = false
    }

    private companion object {
        const val RIGHTS_SEEN = "download_rights_seen"
    }
}
