package com.ta7weel.core.jobs

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.Configuration
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import kotlin.time.Duration
import kotlinx.coroutines.flow.Flow

/** The settings that change how jobs run. */
data class JobSettings(
    /** Null means the shared media folders. */
    val saveFolder: Uri? = null,
    val wifiOnly: Boolean = false,
    val parallelDownloads: Int = 2,
    /** How long the link of a finished download stays in the history. Null means for ever. */
    val keepLinksFor: Duration? = null
)

/** What the job system needs from the rest of the app. The module map keeps it from asking directly. */
interface JobEnvironment {
    val settings: Flow<JobSettings>

    /** A context in the language of the app, for the texts of notifications. */
    fun localizedContext(): Context

    /** Numbers as the rest of the app writes them. */
    fun formatCount(value: Int): String

    fun formatPercent(value: Int): String

    /** Opens the list of jobs. */
    fun openActivity(): Intent
}

/**
 * The application implements this, because Android creates services and workers by itself.
 *
 * It also lets WorkManager start when it is first needed, instead of at every start of the app.
 */
interface JobSystemOwner : Configuration.Provider {
    val jobSystem: JobSystem

    // Without a range, WorkManager could give one of its jobs the number of the transfer job.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setJobSchedulerJobIdRange(FIRST_WORK_ID, LAST_WORK_ID).build()

    private companion object {
        const val FIRST_WORK_ID = 10_000
        const val LAST_WORK_ID = 99_999
    }
}

internal val Context.jobSystem: JobSystem get() = (applicationContext as JobSystemOwner).jobSystem

/** One conversion or download to be done. */
data class NewJob(
    val kind: JobKind,
    val inputName: String,
    val inputUri: Uri? = null,
    val inputSize: Long? = null,
    val sourceLink: String? = null,
    val sourceFormat: FileFormat? = null,
    val targetFormat: FileFormat? = null,
    /** JSON with its own version number, for the [JobWork] that runs the job. */
    val options: String,
    /** A higher number runs first. */
    val priority: Int = 0,
    /**
     * Copied before the job runs, because permission for a shared file ends with the screen that received it.
     * Leave it out for a file that Ta7weel can always read, such as one of its own results.
     */
    val copyOf: InputFile? = null,
    /** What goes into the same result after [copyOf]. These are always copied. */
    val joined: List<InputFile> = emptyList(),
    /** Leaves nothing in the history or the library. */
    val isPrivate: Boolean = false,
    /** Only for a download: the conversion that gets the file. Then only what that one makes is saved. */
    val then: NewJob? = null
)
