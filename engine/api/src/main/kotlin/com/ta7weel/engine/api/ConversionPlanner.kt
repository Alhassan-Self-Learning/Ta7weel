package com.ta7weel.engine.api

import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import kotlinx.coroutines.CancellationException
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

/** True when files of this kind can go into one [target] together, such as photos into a PDF. */
fun FileFormat.joins(target: FileFormat): Boolean = when (target) {
    FileFormat.Pdf -> this == FileFormat.Pdf || kind == MediaKind.Image
    FileFormat.Gif, FileFormat.WebP -> kind == MediaKind.Image
    else -> false
}

/** A GIF is made to move, and one picture alone does not. */
private fun FileFormat.isTooFewFor(target: FileFormat) = kind == MediaKind.Image && target == FileFormat.Gif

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

    /** [files] counts, because some results need more than one: several files can have the same format. */
    suspend fun offer(sources: Collection<FileFormat>, files: Int = sources.size): Offer {
        val capabilities = capabilities()
        val targets = sources.distinct().associateWith { source ->
            capabilities.filter { source in it.sources && (files > 1 || !source.isTooFewFor(it.target)) }
                .map { it.target }.toSet()
        }
        val unreadable = targets.filterValues { it.isEmpty() }.keys
        val shared = targets.values.reduceOrNull { common, more -> common intersect more }.orEmpty()
        return when {
            unreadable.isNotEmpty() -> Offer.Unreadable(unreadable.toList())
            shared.isEmpty() -> Offer.NothingInCommon
            else -> Offer.Targets(shared.sorted())
        }
    }

    /** The best one first: for a song the one that keeps its title, and for the rest the one with the cheapest route. */
    private suspend fun ways(source: FileFormat, target: FileFormat): List<Capability> = capabilities()
        .filter { it.target == target && source in it.sources }
        .sortedWith(
            compareByDescending<Capability> { if (source.kind == MediaKind.Audio) it.kept else Kept.Nothing }
                .thenBy { it.route }
        )

    /**
     * The engines that can do it, the best one first. Another one is worth a try when the first finds something in the
     * file that it does not know. [joined] when several files become one.
     */
    suspend fun convertersFor(source: FileFormat, target: FileFormat, joined: Boolean = false): List<Converter> =
        ways(source, target).mapNotNull { converters[it.engine] }.filter { !joined || it.joins(target) }

    /** What sounds in all of [sources] still know about themselves in [target]. */
    suspend fun kept(sources: Collection<FileFormat>, target: FileFormat): Kept =
        sources.minOfOrNull { ways(it, target).firstOrNull()?.kept ?: Kept.Nothing } ?: Kept.Nothing

    /** The first of [convertersFor], or null when this phone cannot do it. */
    suspend fun converterFor(source: FileFormat, target: FileFormat): Converter? =
        convertersFor(source, target).firstOrNull()

    /** What a video in one of [sources] can be stored as in [target], on this phone. */
    suspend fun videoCodecs(sources: Collection<FileFormat>, target: FileFormat): List<VideoCodec> = sources
        .map { source ->
            ways(source, target).flatMap { it.videoCodecs }.toSet()
        }
        .reduceOrNull { common, more -> common intersect more }.orEmpty().sorted()

    /** Null when nobody can tell before it is done. */
    suspend fun estimate(input: InputRef, target: FileFormat, options: ConversionOptions): Estimate? =
        convertersFor(input.format, target).firstNotNullOfOrNull { asking { it.estimate(input, target, options) } }

    /** This runs beside a screen and not in a job, so a file that an engine stumbles over must not close the app. */
    private suspend fun <T> asking(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: RuntimeException) {
        null
    } catch (_: StackOverflowError) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    /** Null when no engine can look into the file. A video without a picture is worth a look by another engine. */
    suspend fun probe(input: InputRef): MediaInfo? {
        val engines = capabilities().filter { input.format in it.sources }.sortedBy { it.route }.map { it.engine }
        var first: MediaInfo? = null
        for (engine in engines.distinct()) {
            val info = asking { converters[engine]?.probe(input) } ?: continue
            if (input.format.kind != MediaKind.Video || info.hasPicture) return info
            if (first == null) first = info
        }
        return first
    }
}
