package com.ta7weel.core.jobs

import android.net.Uri
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.files.FinishedFile
import com.ta7weel.core.files.PublishedFile
import com.ta7weel.core.model.JobKind
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Saves results where the user finds them, and remembers each one. */
internal class ResultStore(
    private val store: JobStore,
    private val publish: suspend (FinishedFile, Uri?, (Long) -> Unit) -> PublishedFile,
    private val remove: suspend (Uri) -> Unit,
    private val now: () -> Long
) {
    suspend fun save(job: JobEntity, produced: ProducedFile, folder: Uri?): OutputEntity {
        val worker = currentCoroutineContext()
        val finished = FinishedFile(produced.file, produced.name ?: job.inputName, produced.format, produced.preset)
        // Cancelling still works between two parts of the copy. After the last part the file is there, and has to
        // be written down before anything else happens, or nobody could find or remove it.
        return withContext(NonCancellable) {
            val published = publish(finished, folder) { worker.ensureActive() }
            OutputEntity(
                id = UUID.randomUUID().toString(),
                jobId = job.id,
                uri = published.uri.toString(),
                name = published.name,
                mimeType = produced.format.mimeType,
                size = published.size,
                width = produced.width,
                height = produced.height,
                durationMs = produced.durationMs,
                createdAt = now(),
                folder = published.folder,
                folderProblem = published.folderProblem,
                sourceFormat = job.sourceFormat.takeIf { job.kind == JobKind.Conversion },
                note = produced.note
            ).also { store.addOutput(it) }
        }
    }

    /** Removes the files of a job that did not finish. */
    suspend fun discard(jobId: String) = store.outputs(jobId).forEach {
        remove(Uri.parse(it.uri))
        store.removeOutput(it.id)
    }
}
