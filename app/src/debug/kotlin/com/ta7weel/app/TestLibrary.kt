package com.ta7weel.app

import android.content.Context
import com.ta7weel.core.database.HistoryDatabase
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first

/** Makes the library large, to see how it scrolls on a phone. Every extra entry shows a photo that is there already. */
internal class TestLibrary(context: Context) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Access {
        val history: HistoryDatabase
    }

    private val outputs = EntryPointAccessors.fromApplication(context, Access::class.java).history.outputs()

    /** Returns false when there is no photo in the library to repeat. */
    suspend fun fill(): Boolean {
        empty()
        val photos = outputs.observeAll().first().filter { it.mimeType.startsWith("image/") && !it.missing }
        if (photos.isEmpty()) return false
        val extra = List(EXTRA) {
            val photo = photos[it % photos.size]
            photo.copy(id = "$START$it", jobId = null, createdAt = photo.createdAt - it * HOUR_MILLIS)
        }
        outputs.insertAll(extra)
        return true
    }

    /** Only the entries go. The photos stay. */
    suspend fun empty() = outputs.deleteAll(outputs.observeAll().first().map { it.id }.filter { it.startsWith(START) })

    suspend fun forgetAll() = outputs.deleteAll(outputs.observeAll().first().map { it.id })

    private companion object {
        const val START = "extra-"
        const val EXTRA = 5_000
        const val HOUR_MILLIS = 3_600_000L
    }
}
