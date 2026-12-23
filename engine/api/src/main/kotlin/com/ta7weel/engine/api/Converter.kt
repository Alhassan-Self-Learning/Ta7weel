package com.ta7weel.engine.api

import android.net.Uri
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import java.io.File
import kotlinx.coroutines.flow.Flow

/** The database stores these names with what each engine can do on this phone. */
enum class EngineId { Image, Document, Office }

/**
 * Turns a file into another format. Some targets take several files at once, and some become several: see [joins].
 *
 * An engine writes only to the file it is given. It never touches shared storage, notifications or the state of
 * a job, and it stops within two seconds of being cancelled.
 */
interface Converter {
    val id: EngineId

    /** Finds out what works on this phone. That can take seconds, so [ConversionPlanner] remembers the answer. */
    suspend fun capabilities(): Set<Capability>

    /** Reads only the start of the file. Null when that is not enough to know, or the file is damaged. */
    suspend fun probe(input: InputRef): MediaInfo?

    /** Ends with [EngineEvent.Output] or [EngineEvent.Failed], and with nothing after it. */
    fun convert(request: ConvertRequest): Flow<EngineEvent>
}

/** A file to read. A content resolver opens [uri]. */
data class InputRef(val uri: Uri, val format: FileFormat)

/** What a file holds, as it is meant to be seen. A photo that was taken upright is higher than wide. */
data class MediaInfo(val width: Int, val height: Int, val moving: Boolean = false)

/** One format that an engine can write on this phone, and what it can make it from. */
data class Capability(
    val engine: EngineId,
    val target: FileFormat,
    val sources: Set<FileFormat>,
    val route: Route = Route.PhoneCodec
)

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
        /** All results in their order, when there are several. The request's own output is then not used. */
        val parts: List<File> = emptyList(),
        /** What each of the [parts] is called in the input, such as the sheets of a table. Empty when they have no names. */
        val partNames: List<String> = emptyList()
    ) : EngineEvent

    /** [message] is for the log and must not hold the name of a file. */
    data class Failed(val code: ErrorCode, val message: String) : EngineEvent
}
