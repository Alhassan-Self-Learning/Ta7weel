package com.ta7weel.engine.download

import com.ta7weel.core.model.FileFormat
import java.io.File

/** What to download, and where to put it. */
class DownloadRequest(
    val address: String,
    /** The user accepted a connection without encryption for this link. */
    val allowHttp: Boolean,
    /** Known so far. The content decides what the file is, and the name only helps where the content cannot. */
    val name: String,
    /** The only place that is written to. It still holds what an earlier run has left. */
    val folder: File,
    /** What may still be written. Asked again and again, because other apps write too. */
    val freeBytes: () -> Long,
    /** The finished file will be copied once more on the same storage. */
    val isCopiedLater: Boolean = true,
    /** The site that showed the file in the browser. Many servers give their videos only to their own pages. */
    val referer: String? = null,
    /** Of a stream with several qualities, the sharpest one whose shorter side is not longer than this. */
    val side: Int? = null
)

/** What has to be remembered to continue a download. It survives the app. */
data class ResumePoint(
    val eTag: String?,
    /** Exactly as the server sent it. */
    val lastModified: String?,
    /** Where the last redirect led. */
    val address: String
) {
    /** What proves that the file is still the same one. Null when the server gave nothing that could. */
    val proof: String? get() = eTag?.takeIf { it.startsWith('"') } ?: lastModified
}

interface ResumeMemory {
    suspend fun load(): ResumePoint?

    suspend fun save(point: ResumePoint)
}

interface DownloadListener {
    /** Cheap, and called for every buffer. */
    fun onProgress(bytesDone: Long, bytesTotal: Long?, percent: Int? = null)

    /** The beginning of the file has arrived, so it is clear what it is. */
    suspend fun onFound(size: Long?, format: FileFormat?)

    /** The file on the server is not the one that was begun, so it starts again. */
    suspend fun onChanged()
}

/** What came out of a link. */
sealed interface Downloaded {
    data class AFile(val file: File, val format: FileFormat, val durationMs: Long? = null) : Downloaded

    /** The link leads to the list of parts of a stream. [StreamDownload] can fetch those. */
    data class AStream(val kind: StreamKind) : Downloaded
}

enum class StreamKind { Hls, Dash }
