package com.ta7weel.feature.convert

import androidx.annotation.StringRes
import com.ta7weel.core.database.PresetDatabase
import com.ta7weel.core.database.PresetEntity
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.MediaKind
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.Quality
import com.ta7weel.engine.api.Turn
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** What the files become, and how. */
data class Selection(val target: FileFormat, val options: ConversionOptions) {
    /** Without the part of one video that was cut out. It would make no sense for the next one. */
    internal fun forAnyFile() = copy(options = options.copy(trim = null))
}

/** A saved [Selection]. The built-in ones have a name in every language, and the user's own one that they typed. */
data class Preset(val id: String, val name: String?, @param:StringRes val builtInName: Int?, val selection: Selection)

/**
 * The user's presets, the ones that come with Ta7weel, and the last choice for each kind of file.
 *
 * Built-in presets are written into the database once they are used, which only keeps when that was.
 */
class PresetStore @Inject constructor(database: PresetDatabase) {
    private val dao = database.presets()

    /** The most recently used first, and then those never used. */
    val presets: Flow<List<Preset>> = dao.observeAll().map { rows ->
        val stored = rows.mapNotNull { row ->
            if (row.builtIn) builtIn.find { it.id == row.id } else row.toPreset()
        }
        stored + builtIn.filter { it !in stored }
    }

    suspend fun find(id: String): Preset? = presets.first().find { it.id == id }

    suspend fun save(name: String, selection: Selection): Preset {
        val preset = Preset(UUID.randomUUID().toString(), name, null, selection)
        dao.save(preset.toRow(name, lastUsedAt = System.currentTimeMillis()))
        return preset
    }

    suspend fun delete(preset: Preset) = dao.delete(preset.id)

    suspend fun markUsed(preset: Preset) {
        val now = System.currentTimeMillis()
        if (preset.name == null) dao.save(preset.toRow("", now)) else dao.markUsed(preset.id, now)
    }

    suspend fun lastChoice(kind: MediaKind): Selection? =
        dao.observeAll().first().find { it.id == lastId(kind) }?.toPreset()?.selection

    /** Leaves out what belongs to one picture or video, and the place, which nobody should share without a new decision. */
    suspend fun rememberChoice(kind: MediaKind, selection: Selection) {
        val options = selection.options.copy(turn = Turn.None, mute = false, trim = null, keepLocation = false)
        dao.save(Preset(lastId(kind), null, null, selection.copy(options = options)).toRow("", lastUsedAt = null))
    }

    private fun lastId(kind: MediaKind) = "last-${kind.name}"

    private fun PresetEntity.toPreset(): Preset? =
        ConversionOptions.fromJson(options)?.let { Preset(id, name, null, Selection(targetFormat, it)) }

    private fun Preset.toRow(name: String, lastUsedAt: Long?) = PresetEntity(
        id = id,
        name = name,
        targetFormat = selection.target,
        options = selection.options.toJson(),
        builtIn = this.name == null,
        lastUsedAt = lastUsedAt
    )

    companion object {
        internal const val SOUND_OF_VIDEOS = "videos-sound"
        internal const val VIDEOS_AS_GIF = "videos-gif"

        /** The ids are stored. A changed one is a new preset. */
        val builtIn = listOf(
            Preset(
                "photos-jpeg",
                null,
                R.string.convert_preset_jpeg,
                Selection(FileFormat.Jpeg, ConversionOptions(quality = Quality.High))
            ),
            Preset(
                "photos-messages",
                null,
                R.string.convert_preset_messages,
                Selection(FileFormat.Jpeg, ConversionOptions(quality = Quality.Balanced, longestSide = 2048))
            ),
            Preset(
                "photos-1mb",
                null,
                R.string.convert_preset_1mb,
                Selection(FileFormat.Jpeg, ConversionOptions(maxBytes = 1_000_000))
            ),
            Preset(
                "videos-messages",
                null,
                R.string.convert_preset_video_messages,
                Selection(FileFormat.Mp4, ConversionOptions(shortestSide = 720, maxBytes = 16_000_000))
            ),
            Preset(
                "videos-1080p",
                null,
                R.string.convert_preset_video_1080,
                Selection(FileFormat.Mp4, ConversionOptions(shortestSide = 1080))
            ),
            Preset(
                "videos-720p",
                null,
                R.string.convert_preset_video_720,
                Selection(FileFormat.Mp4, ConversionOptions(shortestSide = 720))
            ),
            Preset(
                SOUND_OF_VIDEOS,
                null,
                R.string.convert_preset_video_sound,
                Selection(FileFormat.M4a, ConversionOptions())
            ),
            Preset(
                "sounds-mp3",
                null,
                R.string.convert_preset_mp3,
                Selection(FileFormat.Mp3, ConversionOptions())
            ),
            Preset(
                VIDEOS_AS_GIF,
                null,
                R.string.convert_preset_gif,
                Selection(FileFormat.Gif, ConversionOptions())
            )
        )
    }
}
