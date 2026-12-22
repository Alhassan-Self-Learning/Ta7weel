package com.ta7weel.core.jobs

import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import java.io.File
import java.io.RandomAccessFile
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import org.json.JSONException
import org.json.JSONObject

/** How a made-up job behaves. */
data class CountingOptions(
    val seconds: Int,
    /** Ends the job with this problem, halfway. */
    val failWith: ErrorCode? = null,
    /** The first tries end with "no connection", halfway, and are repeated. */
    val failingTries: Int = 0
) {
    fun toJson(): String = JSONObject()
        .put(VERSION, 1)
        .put(SECONDS, seconds)
        .put(FAIL_WITH, failWith?.name)
        .put(FAILING_TRIES, failingTries)
        .toString()

    companion object {
        private const val VERSION = "counting"
        private const val SECONDS = "seconds"
        private const val FAIL_WITH = "fail_with"
        private const val FAILING_TRIES = "failing_tries"

        fun fromJson(text: String): CountingOptions? = try {
            JSONObject(text).takeIf { it.has(VERSION) }?.run {
                CountingOptions(
                    getInt(SECONDS),
                    optString(FAIL_WITH).ifEmpty { null }?.let(ErrorCode::valueOf),
                    optInt(FAILING_TRIES)
                )
            }
        } catch (_: JSONException) {
            null
        }
    }
}

/** A job that only counts, for debug builds and tests. */
fun countingJob(
    kind: JobKind,
    name: String,
    options: CountingOptions,
    sourceFormat: FileFormat? = FileFormat.fromName(name)
) = NewJob(
    kind = kind,
    inputName = name,
    inputSize = options.seconds * CountingWork.BYTES_PER_SECOND,
    sourceFormat = sourceFormat,
    targetFormat = FileFormat.Txt,
    options = options.toJson()
)

/**
 * Writes one numbered line every tenth of a second, and nothing else.
 *
 * The result shows whether the job system did its work: a line that is missing or there twice means that a job
 * was not continued where it stopped.
 */
class CountingWork(private val stepMillis: Long = 1000L / STEPS_PER_SECOND) : JobWork {
    override fun handles(job: JobEntity) = CountingOptions.fromJson(job.options) != null

    override suspend fun run(task: JobTask): List<ProducedFile> {
        val options = checkNotNull(CountingOptions.fromJson(task.job.options))
        val steps = options.seconds * STEPS_PER_SECOND
        val file = File(task.folder.directory, "count.txt")
        RandomAccessFile(file, "rw").use { output ->
            // What is in the file is the truth about how far it got. Half a line does not count.
            val done = (output.length() / LINE_BYTES).toInt()
            output.setLength(done * LINE_BYTES)
            output.seek(output.length())
            for (step in done + 1..steps) {
                delay(stepMillis.milliseconds)
                if (step * 2 >= steps) failIfAsked(options, task.job)
                output.write(line(step).encodeToByteArray())
                task.report(step * LINE_BYTES, steps * LINE_BYTES)
            }
        }
        return listOf(ProducedFile(file, FileFormat.Txt))
    }

    private fun failIfAsked(options: CountingOptions, job: JobEntity) {
        options.failWith?.let { throw FileProblem(it, "Asked to fail") }
        if (job.attempt < options.failingTries) throw RetryLater(ErrorCode.NoConnection, "Asked to try again")
    }

    companion object {
        private const val STEPS_PER_SECOND = 10
        private const val LINE_BYTES = 9L
        const val BYTES_PER_SECOND = STEPS_PER_SECOND * LINE_BYTES

        private fun line(step: Int) = step.toString().padStart(LINE_BYTES.toInt() - 1, '0') + "\n"

        /** What a finished job of this length must have written. */
        fun expected(seconds: Int): String = (1..seconds * STEPS_PER_SECOND).joinToString("", transform = ::line)
    }
}
