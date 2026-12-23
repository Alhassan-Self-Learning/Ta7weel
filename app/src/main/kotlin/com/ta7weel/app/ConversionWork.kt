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
import com.ta7weel.engine.api.EngineEvent
import com.ta7weel.engine.api.InputRef

/** Runs a conversion job with the engine that the planner picks. */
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
        val converter = planner.converterFor(input.format, target)
            ?: throw FileProblem(ErrorCode.UnsupportedFormat, "No engine makes $target from ${input.format}")
        // Nothing can be added to half a file, so a job that was interrupted starts over.
        task.folder.clearResults()
        val output = task.folder.newFile(target)
        val request = ConvertRequest(input, target, options, output, inputs.drop(1)) { task.folder.newFile(target) }
        var end: EngineEvent.Output? = null
        converter.convert(request).collect { event ->
            when (event) {
                is EngineEvent.Progress -> task.report(bytesDone = 0, percent = event.percent)
                is EngineEvent.Failed -> throw FileProblem(event.code, event.message)
                is EngineEvent.Output -> end = event
            }
        }
        val result = checkNotNull(end) { "The engine ended without a result" }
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
