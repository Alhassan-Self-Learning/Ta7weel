package com.ta7weel.feature.intake

import android.content.Context
import androidx.core.content.edit
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.jobs.NewJob
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Hands downloads to the job system, once for every screen that asks. */
internal class DownloadStarter(context: Context, private val submit: suspend (String, List<NewJob>) -> Unit) {
    @Inject
    constructor(jobs: JobSystem, @ApplicationContext context: Context) :
        this(context, { title, downloads -> jobs.submit(title, downloads) })

    // In a file that is never backed up, because the answer belongs to this phone.
    private val preferences = context.getSharedPreferences("notices", Context.MODE_PRIVATE)

    /** True until the first download has been started. */
    val showsRights: Boolean = !preferences.getBoolean(RIGHTS_SEEN, false)
    private val current = MutableStateFlow<String?>(null)

    /** The title of the download, as soon as the job system has it. */
    val started: StateFlow<String?> = current.asStateFlow()
    private var isBusy = false

    /** Starting is the user's answer to every note on the screen. A second tap does nothing. */
    fun start(scope: CoroutineScope, title: String, downloads: suspend () -> List<NewJob>) {
        if (isBusy) return
        isBusy = true
        preferences.edit { putBoolean(RIGHTS_SEEN, true) }
        scope.launch {
            submit(title, downloads())
            current.value = title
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
