package com.ta7weel.engine.download

import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.FormatDetector
import com.ta7weel.core.files.NotEnoughSpace
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.UnsafeFiles
import com.ta7weel.core.network.WebAnswer
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Request
import okhttp3.Response
import okio.BufferedSource

/**
 * Downloads one file over one connection, and continues where an earlier run stopped.
 *
 * The length of the unfinished file is the truth about how far it got. It only continues when the server can prove
 * that the file is still the same. Problems are a [WebProblem] or a [FileProblem].
 */
class FileTransfer(private val web: WebClient) {
    suspend fun run(request: DownloadRequest, memory: ResumeMemory, listener: DownloadListener): Downloaded =
        Run(request, memory, listener).run()

    /** True when an earlier run left something to continue. */
    fun hasBegun(folder: File): Boolean = File(folder, PART).length() > 0

    private inner class Run(
        private val request: DownloadRequest,
        private val memory: ResumeMemory,
        private val listener: DownloadListener
    ) {
        private val part = File(request.folder, PART)

        suspend fun run(): Downloaded {
            val point = memory.load()
            val proof = point?.proof
            return (if (part.length() > 0 && proof != null) resume(point, proof) else null) ?: startAgain()
        }

        private fun ask(address: String) = Request.Builder().url(address)
            // Bytes are counted, so they have to arrive as they are in the file.
            .header("Accept-Encoding", "identity")
            .apply { request.referer?.let { header("Referer", it) } }

        private suspend fun startAgain(): Downloaded = web.open(ask(request.address).build(), request.allowHttp) {
            WebAnswer.problem(it)?.let { problem -> throw problem }
            receiveFromStart(it)
        }

        /** Null when the file has to be started again with a new request. */
        private suspend fun resume(point: ResumePoint, proof: String): Downloaded? {
            // A mirror that was chosen once has the rest of the same file. Its address can have run out, though.
            val addresses = listOf(point.address, request.address).distinct()
            addresses.forEachIndexed { index, address ->
                val ask = ask(address).header("Range", "bytes=${part.length()}-").header("If-Range", proof).build()
                try {
                    return web.open(ask, request.allowHttp) { continueWith(it, point) }
                } catch (e: IOException) {
                    val problem = whileResuming(e)
                    if (problem !is WebProblem || problem.canRetry || index == addresses.lastIndex) throw problem
                }
            }
            return null
        }

        /**
         * The Wi-Fi of a hotel answers for every site until the user has signed in there. The site itself was fine
         * before, so what is loaded already must survive that.
         */
        private fun whileResuming(problem: IOException): IOException = when {
            problem is FileProblem && (problem.code == ErrorCode.NotAFile || problem.code == ErrorCode.SignInNeeded) ->
                WebProblem(problem.code, "A page instead of the rest", canRetry = true, cause = problem)

            problem is WebProblem && (
                problem.code == ErrorCode.InsecureLink || problem.code == ErrorCode.PrivateAddress
                ) ->
                WebProblem(problem.code, problem.message.orEmpty(), canRetry = true, cause = problem)

            else -> problem
        }

        private suspend fun continueWith(response: Response, point: ResumePoint): Downloaded? {
            val have = part.length()
            val range = WebAnswer.contentRange(response)
            return when (response.code) {
                PART_OF_FILE -> if (range?.first == have && !isAnotherFile(response, point)) {
                    append(response, have, range.total)
                } else {
                    // Some servers ignore the condition and send the end of a different file.
                    listener.onChanged()
                    null
                }

                // Nothing is missing. The app was killed just before it could say so.
                RANGE_NOT_POSSIBLE ->
                    if (range?.total == have && !isAnotherFile(response, point)) finish(null) else null

                else -> {
                    WebAnswer.problem(response)?.let { throw it }
                    // The whole file. Either it changed, or this server cannot send parts.
                    if (isAnotherFile(response, point)) listener.onChanged()
                    receiveFromStart(response)
                }
            }
        }

        private fun isAnotherFile(response: Response, point: ResumePoint): Boolean {
            val now = pointOf(response)
            return if (now.eTag != null && point.eTag != null) {
                now.eTag != point.eTag
            } else {
                now.lastModified != null && point.lastModified != null && now.lastModified != point.lastModified
            }
        }

        private fun pointOf(response: Response) = ResumePoint(
            eTag = response.header("ETag"),
            lastModified = response.header("Last-Modified"),
            address = response.request.url.toString()
        )

        private suspend fun receiveFromStart(response: Response): Downloaded {
            val type = response.header("Content-Type")?.substringBefore(';')?.trim()
            val total = response.body.contentLength().takeIf { it >= 0 }
            val source = response.body.source()
            val head = reading { source.start(HEAD_BYTES) }
            streamKind(head)?.let { return Downloaded.AStream(it) }
            val format = judge(head, type, response) { reading { source.start(PAGE_BYTES) } }
            part.delete()
            // Before the first byte is on the phone, so that no part is ever without its proof.
            memory.save(pointOf(response))
            listener.onFound(total, format)
            requireRoom(total, have = 0)
            write(source, have = 0, total)
            return finish(type)
        }

        private suspend fun append(response: Response, have: Long, total: Long?): Downloaded {
            requireRoom(total, have)
            write(response.body.source(), have, total)
            return finish(null)
        }

        /** Decides from the first bytes, before anything else is fetched. Null when only the whole file can tell. */
        private fun judge(head: ByteArray, type: String?, response: Response, page: () -> ByteArray): FileFormat? {
            if (head.isEmpty()) throw FileProblem(ErrorCode.DamagedFile, "The file is empty")
            if (UnsafeFiles.isUnsafe(head) || UnsafeFiles.isUnsafe(request.name, type)) {
                throw FileProblem(ErrorCode.UnsafeFile, "A program")
            }
            val format = FormatDetector.detect(request.name, type) { head.inputStream() }
            val claimed = FileFormat.fromName(request.name)
            return when {
                format == FileFormat.Html && !WebAnswer.isAttachment(response) -> throw FileProblem(
                    if (WebPage.asksToSignIn(page(), response)) ErrorCode.SignInNeeded else ErrorCode.NotAFile,
                    "A web page"
                )

                format != null -> format

                // The names of the parts of an Office file can come later.
                isArchive(head) && (claimed == null || claimed.extension in officeArchives) -> null

                // It says that it is a video, but it is a message from the server.
                claimed != null && isText(head) ->
                    throw FileProblem(ErrorCode.NotAFile, "A text and not ${claimed.label}")

                else -> throw FileProblem(ErrorCode.UnsupportedFormat, "Not a known format")
            }
        }

        private fun isArchive(head: ByteArray) =
            head.size > 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2] == 3.toByte()

        private fun isText(head: ByteArray) = head.none { it in 0..8 || it in 14..26 }

        private fun requireRoom(total: Long?, have: Long) {
            if (total == null) return
            val needed = total - have + if (request.isCopiedLater) total else 0
            val free = request.freeBytes()
            if (needed > free) throw NotEnoughSpace(needed, free)
        }

        private suspend fun write(source: BufferedSource, have: Long, total: Long?) {
            var done = have
            var checkedAt = have
            val buffer = ByteArray(BUFFER_BYTES)
            listener.onProgress(done, total)
            FileOutputStream(part, true).use { output ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = reading { source.read(buffer) }
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    if (done - checkedAt >= CHECK_EVERY_BYTES) {
                        checkedAt = done
                        if (request.freeBytes() == 0L) throw NotEnoughSpace(done, 0)
                    }
                    listener.onProgress(done, total)
                }
            }
            if (total != null && done != total) {
                // More than was promised is not the same file, and nothing can be added to it.
                if (done > total) part.delete()
                throw WebProblem(
                    ErrorCode.ServerProblem,
                    "Got $done of $total bytes",
                    canRetry = true,
                    isPassing = done < total
                )
            }
        }

        private fun finish(type: String?): Downloaded {
            FormatDetector.detect(request.name, type) { part.inputStream() }?.let { return Downloaded.AFile(part, it) }
            val isApp = isApp()
            // It is complete and useless, so there is nothing to continue.
            part.delete()
            throw if (isApp) {
                FileProblem(ErrorCode.UnsafeFile, "An app")
            } else {
                FileProblem(ErrorCode.UnsupportedFormat, "Not a known format")
            }
        }

        private fun isApp(): Boolean = try {
            ZipFile(part).use { zip -> UnsafeFiles.archiveParts.any { zip.getEntry(it) != null } }
        } catch (_: IOException) {
            false
        }
    }

    /** Looks ahead. The same bytes are read again afterwards. */
    private fun BufferedSource.start(limit: Long): ByteArray {
        request(limit)
        val ahead = peek()
        ahead.request(limit)
        return ahead.readByteArray(minOf(limit, ahead.buffer.size))
    }

    /** Tells a broken connection from a full phone. Both are only an [IOException]. */
    private inline fun <T> reading(read: () -> T): T = try {
        read()
    } catch (e: IOException) {
        throw WebClient.explain(e)
    }

    internal companion object {
        /** In the staging folder of the job. */
        const val PART = "download.part"
        private const val PART_OF_FILE = 206
        private const val RANGE_NOT_POSSIBLE = 416
        private const val HEAD_BYTES = 8L * 1024
        private const val PAGE_BYTES = 128L * 1024
        private const val BUFFER_BYTES = 64 * 1024
        private const val CHECK_EVERY_BYTES = 4L * 1024 * 1024
        private val officeArchives = setOf("docx", "pptx", "xlsx", "odt", "ods")

        /** Null for everything that is not the list of parts of a stream. */
        fun streamKind(head: ByteArray): StreamKind? {
            val start = head.decodeToString().trimStart('\uFEFF', ' ', '\r', '\n', '\t')
            val isMarkup = listOf("<?xml", "<MPD", "<!--").any(start::startsWith)
            return when {
                start.startsWith("#EXTM3U") && "#EXT-X-" in start -> StreamKind.Hls
                isMarkup && "<MPD" in start -> StreamKind.Dash
                else -> null
            }
        }
    }
}

/** Looks at a page that came instead of a file. */
internal object WebPage {
    private val passwordField = Regex("type\\s*=\\s*[\"']?password", RegexOption.IGNORE_CASE)
    private val signInPath =
        Regex("(^|[/._-])(log-?in|sign-?in|sso|oauth2?|authorize|accounts?)([/._?-]|$)", RegexOption.IGNORE_CASE)

    /** Many forms are only drawn by a script, so the address counts as well. */
    fun asksToSignIn(page: ByteArray, response: Response): Boolean =
        passwordField.containsMatchIn(page.decodeToString()) ||
            signInPath.containsMatchIn(response.request.url.encodedPath)
}
