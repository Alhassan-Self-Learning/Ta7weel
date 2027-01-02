package com.ta7weel.engine.download

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DefaultDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.offline.DashDownloader
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.offline.HlsDownloader
import androidx.media3.exoplayer.offline.DownloadException
import androidx.media3.exoplayer.source.MediaSource
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.files.FormatDetector
import com.ta7weel.core.files.NotEnoughSpace
import com.ta7weel.core.files.isStorageFull
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.network.WebAnswer
import com.ta7weel.core.network.WebClient
import com.ta7weel.core.network.WebProblem
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedDeque
import kotlin.math.abs
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request

/**
 * Downloads an HLS or DASH stream that is not encrypted, and makes one file of it.
 *
 * Media3 fetches the parts and keeps them in the staging folder, so a run that was stopped continues with the
 * missing ones. The parts are then put together as they are, without encoding anything again.
 */
@OptIn(UnstableApi::class)
class StreamDownload(private val context: Context, private val web: WebClient) {
    /** The kind of stream an earlier run has begun in [folder]. */
    fun begun(folder: File): StreamKind? = StreamKind.entries.find { partsFolder(folder, it).exists() }

    suspend fun run(kind: StreamKind, request: DownloadRequest, listener: DownloadListener): Downloaded.AFile {
        val parts = partsFolder(request.folder, kind)
        val calls = EndableCalls(web.calls(request.allowHttp))
        val stream = withContext(Dispatchers.IO) {
            File(parts, CACHE).mkdirs()
            OpenStream(context, parts, kind, request, calls)
        }
        return stream.use {
            val plan = fetch(stream, calls, request, listener)
            // The parts, the finished file and its copy are all on the phone for a moment.
            val needed = stream.size * if (request.isCopiedLater) 2 else 1
            val free = request.freeBytes()
            if (needed > free) throw NotEnoughSpace(needed, free)
            val file = File(request.folder, JOINED)
            val joined = StreamJoiner(context).join(stream.offlineSource(), stream.item(plan), file)
            checkLength(joined.durationMs ?: 0, plan.durationMs)
            joined
        }
    }

    private suspend fun fetch(
        stream: OpenStream,
        calls: EndableCalls,
        request: DownloadRequest,
        listener: DownloadListener
    ): StreamPlan = coroutineScope {
        val ending = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                calls.end()
            }
        }
        try {
            withContext(Dispatchers.IO) {
                val plan = StreamPlanner(request.side, stream::read).plan(stream.kind, stream.address)
                listener.onFound(size = null, format = null)
                stream.download(plan) { bytes, total, percent ->
                    if (request.freeBytes() == 0L) throw NotEnoughSpace(bytes, 0)
                    listener.onProgress(bytes, total, percent)
                }
                stream.requireMedia()
                plan
            }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            throw explain(e)
        } catch (e: InterruptedException) {
            currentCoroutineContext().ensureActive()
            throw e
        } finally {
            ending.cancel()
        }
    }

    private fun explain(failure: IOException): IOException {
        val causes = generateSequence<Throwable>(failure) { it.cause }.take(MAX_CAUSES).toList()
        causes.firstNotNullOfOrNull { it as? FileProblem }?.let { return it }
        causes.firstNotNullOfOrNull { it as? WebProblem }?.let { return it }
        causes.firstNotNullOfOrNull { it as? HttpDataSource.InvalidResponseCodeException }?.let { answer ->
            val wait = answer.headerFields.entries.find { it.key.equals("Retry-After", ignoreCase = true) }
            return WebAnswer.problem(answer.responseCode, wait?.value?.firstOrNull())
        }
        return when {
            failure.isStorageFull() -> NotEnoughSpace(0, 0, failure)

            causes.any { it is ParserException || it is DownloadException } ->
                FileProblem(ErrorCode.UnsupportedFormat, "The stream cannot be read", failure)

            else -> WebClient.explain(failure)
        }
    }

    /** Servers round the lengths of the parts, so this is not exact. A missing part is longer than that. */
    private fun checkLength(actual: Long, expected: Long) {
        if (expected == C.TIME_UNSET || expected <= 0) return
        if (abs(actual - expected) > maxOf(expected / 50, LENGTH_TOLERANCE_MS)) {
            throw FileProblem(ErrorCode.DamagedFile, "$actual ms instead of $expected ms")
        }
    }

    private companion object {
        const val CACHE = "cache"
        const val JOINED = "joined.mp4"
        const val MAX_CAUSES = 10
        const val LENGTH_TOLERANCE_MS = 2_000L

        fun partsFolder(folder: File, kind: StreamKind) = File(folder, "stream-${kind.name.lowercase()}")
    }

    /** The parts of one stream on the phone, and the way to get more. */
    private class OpenStream(
        context: Context,
        parts: File,
        val kind: StreamKind,
        request: DownloadRequest,
        calls: Call.Factory
    ) : AutoCloseable {
        val address: Uri = Uri.parse(request.address)
        private val index = IndexDatabase(context, File(parts, "index.db"))
        private val cache = SimpleCache(File(parts, CACHE), NoOpCacheEvictor(), DefaultDatabaseProvider(index))
        private val source = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(
                OkHttpDataSource.Factory(calls)
                    .setDefaultRequestProperties(request.referer?.let { mapOf("Referer" to it) }.orEmpty())
            )

        val size: Long get() = cache.cacheSpace

        /** Reads a list, and keeps it. The downloader then gets the same text, and not a newer one. */
        fun read(address: Uri): StreamList {
            val data = source.createDataSourceForDownloading()
            try {
                data.open(DataSpec.Builder().setUri(address).setFlags(DataSpec.FLAG_ALLOW_GZIP).build())
                val text = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = data.read(buffer, 0, buffer.size)
                    if (read == C.RESULT_END_OF_INPUT) break
                    text.write(buffer, 0, read)
                    if (text.size() > MAX_LIST_BYTES) throw FileProblem(ErrorCode.UnsupportedFormat, "Too long a list")
                }
                return StreamList(data.uri ?: address, text.toByteArray().decodeToString())
            } finally {
                data.close()
            }
        }

        fun item(plan: StreamPlan): MediaItem = MediaItem.Builder().setUri(address).setStreamKeys(plan.keys).build()

        fun download(plan: StreamPlan, onProgress: (Long, Long?, Int?) -> Unit) {
            val downloader = when (kind) {
                StreamKind.Hls -> HlsDownloader.Factory(source).create(item(plan))
                StreamKind.Dash -> DashDownloader.Factory(source).create(item(plan))
            }
            downloader.download { length, bytes, percent ->
                onProgress(bytes, length.takeIf { it > 0 }, percent.takeIf { it >= 0 }?.toInt())
            }
        }

        /** Some servers say sorry in a page and call it a success. The joined file would only have a hole there. */
        fun requireMedia() {
            val page = cache.keys.find { key ->
                val start = cache.getCachedSpans(key).find { it.position == 0L }?.file
                start != null && FormatDetector.detect("", null) { start.inputStream() } == FileFormat.Html
            } ?: return
            cache.removeResource(page)
            throw WebProblem(ErrorCode.ServerProblem, "A page instead of a part", canRetry = true)
        }

        /** Never connects. A part that is missing is an error. */
        fun offlineSource(): MediaSource.Factory {
            val parts = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(null)
            return when (kind) {
                StreamKind.Hls -> HlsMediaSource.Factory(parts)
                StreamKind.Dash -> DashMediaSource.Factory(parts)
            }
        }

        override fun close() {
            cache.release()
            index.close()
        }

        private companion object {
            const val MAX_LIST_BYTES = 32 * 1024 * 1024
        }
    }

    /** Beside the parts, so that both disappear together. */
    private class IndexDatabase(context: Context, file: File) : SQLiteOpenHelper(context, file.path, null, 1) {
        override fun onCreate(db: SQLiteDatabase) = Unit

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    /** Ends every connection of a download at once. Media3 would wait until the server says something. */
    private class EndableCalls(private val calls: Call.Factory) : Call.Factory {
        /** The parts come one after the other, so older calls than these have ended. */
        private val latest = ConcurrentLinkedDeque<Call>()

        @Volatile
        private var ended = false

        override fun newCall(request: Request): Call = calls.newCall(request).also {
            latest += it
            if (latest.size > REMEMBERED) latest.poll()
            if (ended) it.cancel()
        }

        fun end() {
            ended = true
            latest.forEach(Call::cancel)
        }

        private companion object {
            const val REMEMBERED = 8
        }
    }
}
