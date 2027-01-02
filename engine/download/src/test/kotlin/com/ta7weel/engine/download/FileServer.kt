package com.ta7weel.engine.download

import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.network.WebClient
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer

/** A server with one file, which can be told to misbehave. */
class FileServer {
    val server = MockWebServer()
    val requests = CopyOnWriteArrayList<RecordedRequest>()

    @Volatile
    var content = video(size = 300_000)
    var eTag: String? = "\"one\""
    var lastModified: String? = "Wed, 21 Oct 2015 07:28:00 GMT"
    var type = "video/mp4"
    var sendsParts = true

    /** Sends the wrong part instead of the whole file when the condition is not met, as some servers do. */
    var ignoresCondition = false

    /** The connection breaks after about this many bytes. */
    @Volatile
    var breaksAfter: Int? = null

    /** Answers before anything else is looked at. */
    var special: (RecordedRequest) -> MockResponse? = { null }

    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return special(request) ?: serve(request)
            }
        }
        server.start()
    }

    fun address(path: String) = "http://files.example.org:${server.port}$path"

    private fun serve(request: RecordedRequest): MockResponse {
        val response = MockResponse.Builder().setHeader("Content-Type", type)
        eTag?.let { response.setHeader("ETag", it) }
        lastModified?.let { response.setHeader("Last-Modified", it) }
        val from = request.headers["Range"]?.takeIf {
            sendsParts
        }?.removePrefix("bytes=")?.substringBefore('-')?.toInt()
        val condition = request.headers["If-Range"]
        val isSame = condition == null || condition == eTag || condition == lastModified || ignoresCondition
        val body = if (from != null && isSame) {
            if (from >= content.size) {
                return response.code(416).setHeader("Content-Range", "bytes */${content.size}").build()
            }
            response.code(206).setHeader("Content-Range", "bytes $from-${content.size - 1}/${content.size}")
            content.copyOfRange(from, content.size)
        } else {
            content
        }
        val limit = breaksAfter
        if (limit != null && limit < body.size) {
            // Promises everything and sends only the first part.
            response.body(Buffer().write(body, 0, limit)).setHeader("Content-Length", body.size)
                .onResponseEnd(SocketEffect.ShutdownConnection)
        } else {
            response.body(Buffer().write(body))
        }
        return response.build()
    }

    companion object {
        /** Starts like an MP4 file, and is noise after that. */
        fun video(size: Int, seed: Int = 1): ByteArray {
            val start = byteArrayOf(0, 0, 0, 16) + "ftypisom".encodeToByteArray() + ByteArray(4)
            return start + Random(seed).nextBytes(size - start.size)
        }

        fun checksum(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toList()
    }
}

/** What the phone and the job system do around a download. */
class Around(private val root: File, private val server: FileServer) :
    ResumeMemory,
    DownloadListener {
    val folder = File(root, "job").apply { mkdirs() }

    @Volatile
    var freeBytes = Long.MAX_VALUE / 4
    var patience: Duration = 2_000.milliseconds
    var refused: (String) -> ErrorCode? = { null }
    private var point: ResumePoint? = null
    val progress = CopyOnWriteArrayList<Pair<Long, Long?>>()
    val percents = CopyOnWriteArrayList<Int?>()
    var found: Pair<Long?, FileFormat?>? = null
    var changes = 0

    /** Called for every buffer. */
    var onBytes: (Long) -> Unit = {}

    val web by lazy {
        WebClient(
            guard = { refused(it) },
            version = "1",
            lookUp = { listOf(InetAddress.getByName("127.0.0.1")) },
            isAllowed = { true },
            patience = patience
        )
    }

    /** The site a file was found on, for files that were found while browsing. */
    var referer: String? = null
    var side: Int? = null

    fun request(path: String, name: String = path.substringAfterLast('/')) = DownloadRequest(
        server.address(path),
        allowHttp = true,
        name = name,
        folder = folder,
        freeBytes = { freeBytes },
        referer = referer,
        side = side
    )

    val part get() = File(folder, FileTransfer.PART)

    override suspend fun load() = point

    override suspend fun save(point: ResumePoint) {
        this.point = point
    }

    override fun onProgress(bytesDone: Long, bytesTotal: Long?, percent: Int?) {
        progress += bytesDone to bytesTotal
        percents += percent
        onBytes(bytesDone)
    }

    override suspend fun onFound(size: Long?, format: FileFormat?) {
        found = size to format
    }

    override suspend fun onChanged() {
        changes++
    }
}
