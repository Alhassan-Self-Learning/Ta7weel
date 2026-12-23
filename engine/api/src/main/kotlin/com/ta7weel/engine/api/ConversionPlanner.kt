package com.ta7weel.engine.api

import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Remembers what the phone can do, because finding out takes a while. Android can change it with an update. */
interface CapabilityCache {
    /** Null when the phone has to be checked, for the first time or again. */
    suspend fun load(): Set<Capability>?

    suspend fun save(capabilities: Set<Capability>)
}

/** What a group of files can become. All of them get the same format. */
sealed interface Offer {
    /** Every file can become each of these. Never empty. */
    data class Targets(val formats: List<FileFormat>) : Offer

    /** No engine on this phone reads [formats]. */
    data class Unreadable(val formats: List<FileFormat>) : Offer

    /** Each file can become something, but they have no format in common. */
    data object NothingInCommon : Offer
}

/** True when files of this kind go into one [target] together, such as photos into a PDF. */
fun FileFormat.joins(target: FileFormat): Boolean =
    target == FileFormat.Pdf && (this == FileFormat.Pdf || kind == MediaKind.Image)

/** Knows the engines, and picks one for each conversion. Create one for the whole app. */
class ConversionPlanner(converters: Collection<Converter>, private val cache: CapabilityCache) {
    private val converters = converters.associateBy { it.id }
    private val turn = Mutex()
    private var known: Set<Capability>? = null

    /** The first call on a phone checks what it can do. Make it early, so that nobody has to wait for it. */
    suspend fun capabilities(): Set<Capability> = turn.withLock {
        known ?: (cache.load() ?: check()).also { known = it }
    }

    private suspend fun check(): Set<Capability> =
        converters.values.flatMap { it.capabilities() }.toSet().also { cache.save(it) }

    suspend fun offer(sources: Collection<FileFormat>): Offer {
        val capabilities = capabilities()
        val targets = sources.distinct().associateWith { source ->
            capabilities.filter { source in it.sources }.map { it.target }.toSet()
        }
        val unreadable = targets.filterValues { it.isEmpty() }.keys
        val shared = targets.values.reduceOrNull { common, more -> common intersect more }.orEmpty()
        return when {
            unreadable.isNotEmpty() -> Offer.Unreadable(unreadable.toList())
            shared.isEmpty() -> Offer.NothingInCommon
            else -> Offer.Targets(shared.sorted())
        }
    }

    /** The engine with the cheapest route, or null when this phone cannot do it. */
    suspend fun converterFor(source: FileFormat, target: FileFormat): Converter? = capabilities()
        .filter { it.target == target && source in it.sources }
        .minByOrNull { it.route }
        ?.let { converters[it.engine] }

    /** What a video can be stored as in [target], on this phone. */
    suspend fun videoCodecs(target: FileFormat): List<VideoCodec> =
        capabilities().filter { it.target == target }.flatMap { it.videoCodecs }.distinct().sorted()

    /** Null when nobody can tell before it is done. */
    suspend fun estimate(input: InputRef, target: FileFormat, options: ConversionOptions): Estimate? =
        converterFor(input.format, target)?.estimate(input, target, options)

    /** Null when no engine can look into the file. */
    suspend fun probe(input: InputRef): MediaInfo? = capabilities()
        .filter { input.format in it.sources }
        .map { it.engine }
        .distinct()
        .firstNotNullOfOrNull { converters[it]?.probe(input) }
}
