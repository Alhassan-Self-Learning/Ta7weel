package com.ta7weel.app

import android.content.Context
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.jobs.JobTask
import com.ta7weel.core.jobs.JobWork
import com.ta7weel.core.jobs.ProducedFile
import com.ta7weel.core.model.FileFormat
import com.ta7weel.feature.convert.ConversionOptions
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * Stands in for the engines until Stage 5 brings the first one.
 *
 * It reads the whole input and saves how long it is and its checksum. That shows that a shared file can still be
 * read, complete, after the app it came from has taken its permission back.
 */
class SampleConversion(private val context: Context) : JobWork {
    override fun handles(job: JobEntity) = ConversionOptions.fromJson(job.options) != null

    override suspend fun run(task: JobTask): List<ProducedFile> {
        val digest = MessageDigest.getInstance("SHA-256")
        val opened = checkNotNull(context.contentResolver.openInputStream(checkNotNull(task.input)))
        val size = DigestInputStream(opened, digest).use { stream ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
            }
            total
        }
        // Long enough to be seen in the list.
        for (step in 1..STEPS) {
            delay(STEP_MILLIS.milliseconds)
            task.report(size * step / STEPS, size)
        }
        val checksum = digest.digest().joinToString("") { "%02x".format(it) }
        val file = task.folder.newFile(FileFormat.Txt).apply { writeText(describe(size, checksum)) }
        return listOf(ProducedFile(file, FileFormat.Txt))
    }

    companion object {
        private const val STEPS = 10
        private const val STEP_MILLIS = 100L

        fun describe(size: Long, checksum: String) =
            "Ta7weel read $size bytes. This is a test and not a conversion.\nSHA-256: $checksum\n"
    }
}
