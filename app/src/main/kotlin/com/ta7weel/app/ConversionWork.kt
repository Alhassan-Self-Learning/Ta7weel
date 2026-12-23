package com.ta7weel.app

import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.jobs.JobTask
import com.ta7weel.core.jobs.JobWork
import com.ta7weel.core.jobs.ProducedFile
import com.ta7weel.core.model.ErrorCode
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
        val input = task.input ?: throw FileProblem(ErrorCode.InputUnreadable, "The job has no input")
        // An update of Android can take a format away while a job waits.
        val converter = task.job.sourceFormat?.let { planner.converterFor(it, target) }
            ?: throw FileProblem(ErrorCode.UnsupportedFormat, "No engine makes $target from ${task.job.sourceFormat}")
        val source = InputRef(input, checkNotNull(task.job.sourceFormat))
        // Nothing can be added to half a video, so a job that was interrupted starts over.
        task.folder.clearResults()
        val output = task.folder.newFile(target)
        var end: EngineEvent.Output? = null
        converter.convert(ConvertRequest(source, target, options, output)).collect { event ->
            when (event) {
                is EngineEvent.Progress -> task.report(bytesDone = 0, percent = event.percent)
                is EngineEvent.Failed -> throw FileProblem(event.code, event.message)
                is EngineEvent.Output -> end = event
            }
        }
        val result = checkNotNull(end) { "The engine ended without a result" }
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
