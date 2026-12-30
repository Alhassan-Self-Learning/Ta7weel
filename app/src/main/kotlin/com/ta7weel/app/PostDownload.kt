package com.ta7weel.app

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.FormatDetector
import com.ta7weel.core.files.NotEnoughSpace
import com.ta7weel.core.files.StagingArea
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.network.WebProblem
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.engine.download.DownloadListener
import com.ta7weel.engine.download.Downloaded
import com.ta7weel.engine.download.PartsJoiner
import com.ta7weel.source.api.Link
import com.ta7weel.source.social.FetchedFile
import com.ta7weel.source.social.PostChoice
import com.ta7weel.source.social.SocialDownloads
import com.ta7weel.source.social.SocialPlatform
import com.ta7weel.source.social.SocialProblem
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Loads what the user has picked from a post whose files have no address of their own. */
internal class PostDownload(
    private val social: SocialDownloads,
    private val joiner: PartsJoiner,
    private val staging: StagingArea,
    private val settings: SettingsStore
) {
    /**
     * An earlier run in [folder] is continued.
     *
     * @throws WebProblem when the platform does not give the file.
     */
    suspend fun run(link: Link, choice: PostChoice, folder: File, listener: DownloadListener): Downloaded.AFile {
        val platform = SocialPlatform.of(link) ?: throw FileProblem(ErrorCode.LinkExpired, "Not a post any more")
        val files = try {
            social.fetch(platform, link.address, choice, folder) { done, total ->
                if (staging.freeBytes() == 0L) throw NotEnoughSpace(total ?: done, 0)
                listener.onProgress(done, total)
            }
        } catch (e: SocialProblem) {
            throw problemOf(e, hasBegun = folder.listFiles().orEmpty().any { it.length() > 0 })
        }
        return withContext(Dispatchers.IO) { finish(files, File(folder, JOINED)) }
    }

    private suspend fun finish(files: List<FetchedFile>, output: File): Downloaded.AFile {
        val single = files.singleOrNull()
        if (single != null && (single.isPlain || single.kind == FetchedFile.Kind.Photo)) {
            val format = FormatDetector.detect(single.file.name, null) { single.file.inputStream() }
                ?: throw FileProblem(ErrorCode.UnsupportedFormat, "Not a file that Ta7weel knows")
            return Downloaded.AFile(single.file, format)
        }
        // The parts, the finished file and its copy are all on the phone for a moment.
        val copies = if (settings.settings.first().saveFolder == null) 2 else 1
        val needed = files.sumOf { it.file.length() } * copies
        val free = staging.freeBytes()
        if (needed > free) throw NotEnoughSpace(needed, free)
        return joiner.join(files.map { it.file }, output, onlySound = single?.kind == FetchedFile.Kind.Sound)
    }

    private companion object {
        const val JOINED = "joined.mp4"
    }
}

/** What a [problem] of a platform means for the job. */
internal fun problemOf(problem: SocialProblem, hasBegun: Boolean): WebProblem {
    val isPassing = problem.kind == SocialProblem.Kind.Connection || problem.kind == SocialProblem.Kind.Busy
    val canRetry = when (problem.kind) {
        SocialProblem.Kind.Ended -> true

        // It worked a moment ago, and giving up would throw away what is loaded already.
        SocialProblem.Kind.Broken -> hasBegun

        else -> isPassing
    }
    return WebProblem(problem.code, problem.message.orEmpty(), canRetry, isPassing, cause = problem)
}
