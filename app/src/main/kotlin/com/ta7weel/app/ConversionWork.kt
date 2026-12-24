package com.ta7weel.app

import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.jobs.JobTask
import com.ta7weel.core.jobs.JobWork
import com.ta7weel.core.jobs.ProducedFile
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConversionPlanner
import com.ta7weel.engine.api.ConvertRequest
import com.ta7weel.engine.api.Converter
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef
import java.io.File

/** Runs a conversion job with the engines that the planner picks, one after the other until one knows the file. */
class ConversionWork(private val planner: ConversionPlanner) : JobWork {
    override fun handles(job: JobEntity) = ConversionOptions.fromJson(job.options) != null

    override suspend fun run(task: JobTask): List<ProducedFile> {
        val options = checkNotNull(ConversionOptions.fromJson(task.job.options))
        val target = checkNotNull(task.job.targetFormat)
        // Files that are joined can have different formats. Each copy then has its own in its name.
        val inputs = task.inputs.map { uri ->
            val format = task.job.sourceFormat ?: uri.lastPathSegment?.let(FileFormat::fromName)
            InputRef(uri, format ?: throw FileProblem(ErrorCode.UnsupportedFormat, "The format is not known"))
        }
        val input = inputs.firstOrNull() ?: throw FileProblem(ErrorCode.InputUnreadable, "The job has no input")
        // An update of Android can take a format away while a job waits.
        val converters = planner.convertersFor(input.format, target, joined = inputs.size > 1)
        if (converters.isEmpty()) {
            throw FileProblem(ErrorCode.UnsupportedFormat, "No engine makes $target from ${input.format}")
        }
        var output: File? = null
        val end = converters.convertInTurn(onPercent = { task.report(bytesDone = 0, percent = it) }) {
            // Nothing can be added to half a file, so a job that was interrupted starts over, and so does a second try.
            task.folder.clearResults()
            val file = task.folder.newFile(target).also { output = it }
            ConvertRequest(input, target, options, file, inputs.drop(1)) { task.folder.newFile(target) }
        }
        return filesOf(end, checkNotNull(output), target)
    }

    private fun filesOf(result: EngineEvent.Output, output: File, target: FileFormat): List<ProducedFile> {
        // Zeros in front keep the pages in order wherever files are sorted by name.
        val digits = result.parts.size.toString().length
        if (result.parts.isNotEmpty()) {
            return result.parts.mapIndexed { index, part ->
                val number = "${index + 1}".padStart(digits, '0')
                ProducedFile(part, target, preset = "$number ${result.partNames.getOrNull(index).orEmpty()}".trim())
            }
        }
        return listOf(
            ProducedFile(
                output,
                target,
                width = result.width,
                height = result.height,
                durationMs = result.durationMs,
                note = result.note
            )
        )
    }
}

/** A file can hold things that one engine does not know, or does not even see, and another one does. */
private val worthAnotherTry = setOf(ErrorCode.UnsupportedFormat, ErrorCode.DamagedFile, ErrorCode.NoSound)

/** Asks one engine after the other until one knows the file. Each try gets a new request from [newRequest]. */
internal suspend fun List<Converter>.convertInTurn(
    onPercent: (Int) -> Unit,
    newRequest: () -> ConvertRequest
): EngineEvent.Output {
    var problem: EngineEvent.Failed? = null
    for (converter in this) {
        var end: EngineEvent? = null
        converter.convert(newRequest()).collect { event ->
            if (event is EngineEvent.Progress) onPercent(event.percent) else end = event
        }
        val failed = when (val last = checkNotNull(end) { "The engine ended without a result" }) {
            is EngineEvent.Output -> return last
            else -> last as EngineEvent.Failed
        }
        // What the engine for this format says is the better reason, unless it only did not know the file.
        if (problem == null || problem.code == ErrorCode.UnsupportedFormat) problem = failed
        if (failed.code !in worthAnotherTry) break
    }
    throw checkNotNull(problem).run { FileProblem(code, message) }
}
