package com.ta7weel.engine.api

import android.net.Uri
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.ResultNote
import java.io.File
import kotlinx.coroutines.flow.Flow

/** The database stores these names with what each engine can do on this phone. */
enum class EngineId { Image, Media, Document, Office, Ffmpeg }

/**
 * Turns a file into another format. Some targets take several files at once, and some become several: see [joins].
 *
 * An engine writes only to the file it is given. It never touches shared storage, notifications or the state of
 * a job, and it stops within two seconds of being cancelled.
 */
interface Converter {
    val id: EngineId

    /** True when several files can go into one [target] together. */
    fun joins(target: FileFormat): Boolean = false

    /** Finds out what works on this phone. That can take seconds, so [ConversionPlanner] remembers the answer. */
    suspend fun capabilities(): Set<Capability>

    /** Reads only the start of the file. Null when that is not enough to know, or the file is damaged. */
    suspend fun probe(input: InputRef): MediaInfo?

    /** What [convert] would make of the file. Null when there is no good guess. */
    suspend fun estimate(input: InputRef, target: FileFormat, options: ConversionOptions): Estimate? = null

    /** Ends with [EngineEvent.Output] or [EngineEvent.Failed], and with nothing after it. */
    fun convert(request: ConvertRequest): Flow<EngineEvent>
}

/** Reads a kind of picture that Android does not know, for the engine that writes pictures. */
interface PictureOpener {
    val format: FileFormat

    /** False when this phone cannot run it. */
    suspend fun isPossible(): Boolean

    /**
     * Writes the picture to [result] as a PNG, the way up it is meant to be seen. Without pixels of its own it is
     * drawn so that its longer side has [longestSide], and nobody else needs that number.
     */
    suspend fun open(uri: Uri, longestSide: Int?, result: File)
}

/** A file to read. A content resolver opens [uri]. */
data class InputRef(val uri: Uri, val format: FileFormat)

/** What a file holds, as it is meant to be seen. A photo that was taken upright is higher than wide. */
data class MediaInfo(
    /** Both are zero when there is only sound. */
    val width: Int,
    val height: Int,
    /** A picture that moves, such as a GIF. */
    val moving: Boolean = false,
    /** Of a video or sound. Null when only playing it to the end would tell. */
    val durationMs: Long? = null,
    /** A part can be taken out of it. */
    val canTrim: Boolean = false,
    val hasSound: Boolean = false,
    /** A video with more brightness and colours than most screens show. */
    val hdr: Boolean = false
) {
    val hasPicture get() = width > 0 && height > 0
}

data class Estimate(
    val bytes: Long,
    /** Something is encoded again and gets a little worse. */
    val losesQuality: Boolean
)

/** One format that an engine can write on this phone, and what it can make it from. */
data class Capability(
    val engine: EngineId,
    val target: FileFormat,
    val sources: Set<FileFormat>,
    val route: Route = Route.PhoneCodec,
    /** What a video can be stored as. Empty for everything else. */
    val videoCodecs: Set<VideoCodec> = emptySet(),
    /** What a sound that is made from another sound still knows about itself. */
    val kept: Kept = Kept.Nothing
)

/** In the order of how much it is. */
enum class Kept { Nothing, Title, TitleAndCover }

/** How a result is made, the cheapest first. */
enum class Route {
    /** Nothing is encoded again. */
    Copy,

    /** With the codecs that are part of Android. */
    PhoneCodec,

    /** With codecs that come with Ta7weel. */
    OwnCodec
}

class ConvertRequest(
    val input: InputRef,
    val target: FileFormat,
    val options: ConversionOptions,
    /** An empty file in staging. Files beside it with other names are the engine's own, until the job ends. */
    val output: File,
    /** What goes into the same result after [input], in this order. Only for a target that [joins]. */
    val others: List<InputRef> = emptyList(),
    /** Makes one more empty file in staging, for a file that becomes several. */
    val newFile: () -> File = { error("This request allows only one result") }
) {
    val inputs: List<InputRef> get() = listOf(input) + others
}

sealed interface EngineEvent {
    /** Only for a real percentage. An engine that does not know one reports nothing. */
    data class Progress(val percent: Int) : EngineEvent

    /** The file is complete, and the engine has opened it again to be sure. */
    data class Output(
        val width: Int? = null,
        val height: Int? = null,
        val durationMs: Long? = null,
        val note: ResultNote? = null,
        /** All results in their order, when there are several. The request's own output is then not used. */
        val parts: List<File> = emptyList(),
        /** What each of the [parts] is called in the input, such as the sheets of a table. Empty when they have no names. */
        val partNames: List<String> = emptyList()
    ) : EngineEvent

    /** [message] is for the log and must not hold the name of a file. */
    data class Failed(val code: ErrorCode, val message: String) : EngineEvent
}
