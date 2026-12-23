package com.ta7weel.testing

import android.content.Context
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.model.FileFormat
import kotlin.math.absoluteValue

/** A library with every kind of file, for screenshots and for tests that need some files. */
class SampleFiles(arabic: Boolean = false, now: Long = System.currentTimeMillis()) {
    private val own = listOf(
        file("contract", if (arabic) "العقد النهائي.pdf" else "Contract merged.pdf", FileFormat.Jpeg, 412_000, now),
        file("trip", "trip-to-nizwa.mp4", FileFormat.Mov, 38_600_000, now)
            .copy(durationMs = 185_000, width = 1920, height = 1080),
        file("logo", "logo.webp", FileFormat.Png, 64_000, LAST_YEAR).copy(width = 512, height = 512),
        file("clip", "clip.gif", FileFormat.Mp4, 5_200_000, LAST_YEAR).copy(missing = true),
        file("episode", "episode-11.mp3", null, 47_900_000, LAST_YEAR).copy(durationMs = 2_950_000)
    )

    /** With the results of [SampleJobs], the newest first. */
    val all: List<OutputEntity> =
        (own + SampleJobs(arabic).all.flatMap { it.outputs }).sortedByDescending { it.createdAt }

    /** Writes them into the app's own database, without the results of [SampleJobs]. */
    suspend fun save(context: Context) {
        val database = HistoryDatabase.open(context)
        own.forEach { database.outputs().insert(it) }
        database.close()
    }

    companion object {
        /** In November 2024. */
        private const val LAST_YEAR = 1_731_500_000_000

        /** [source] is null for a download. */
        fun file(id: String, name: String, source: FileFormat?, size: Long, savedAt: Long): OutputEntity {
            val format = checkNotNull(FileFormat.fromName(name))
            return OutputEntity(
                id = id,
                jobId = null,
                uri = "content://media/external/file/${id.hashCode().absoluteValue}",
                name = name,
                mimeType = format.mimeType,
                size = size,
                createdAt = savedAt,
                folder = "Download/Ta7weel",
                sourceFormat = source
            )
        }
    }
}
