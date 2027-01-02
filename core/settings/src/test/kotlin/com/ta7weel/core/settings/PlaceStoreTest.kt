package com.ta7weel.core.settings

import android.content.Context
import androidx.datastore.dataStoreFile
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaceStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val castle = Place("https://example.org/nizwa", "قلعة نزوى")
    private val beach = Place("https://example.org/beach", "Beach")

    /** Opens the store as a fresh start of the app would. */
    private fun <T> withStore(block: suspend (PlaceStore) -> T): T = runBlocking {
        val job = Job()
        try {
            block(PlaceStore.bookmarks(context, CoroutineScope(Dispatchers.IO + job)))
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun list() = withStore { it.places.first() }

    @Test
    fun theNewestComesFirstAlsoAfterARestart() {
        withStore {
            it.add(castle)
            it.add(beach)
        }
        assertEquals(listOf(beach, castle), list())
    }

    @Test
    fun anAddressIsThereOnceWithItsLastTitle() {
        withStore {
            it.add(castle)
            it.add(beach)
            it.add(castle.copy(title = "Nizwa"))
        }
        assertEquals(listOf(castle.copy(title = "Nizwa"), beach), list())
    }

    @Test
    fun oneOrAllCanBeRemoved() {
        withStore {
            it.add(castle)
            it.add(beach)
            it.remove(castle.address)
        }
        assertEquals(listOf(beach), list())
        withStore { it.clear() }
        assertEquals(emptyList<Place>(), list())
    }

    @Test
    fun theOldestGoWhenThereAreTooMany() {
        withStore { store -> repeat(PlaceStore.MOST + 5) { store.add(Place("https://example.org/$it", "$it")) } }
        val kept = list()
        assertEquals(PlaceStore.MOST, kept.size)
        assertEquals("${PlaceStore.MOST + 4}", kept.first().title)
    }

    @Test
    fun aDamagedFileIsAnEmptyList() {
        context.dataStoreFile(PlaceStore.BOOKMARKS).run {
            parentFile?.mkdirs()
            writeText("[{\"address\":")
        }
        assertEquals(emptyList<Place>(), list())
        withStore { it.add(castle) }
        assertEquals(listOf(castle), list())
    }

    @Test
    fun bookmarksAndVisitedPagesAreKeptApart() {
        withStore { it.add(castle) }
        runBlocking {
            val job = Job()
            PlaceStore.visited(context, CoroutineScope(Dispatchers.IO + job)).let {
                assertEquals(emptyList<Place>(), it.places.first())
                it.add(beach)
            }
            job.cancelAndJoin()
        }
        assertFalse(beach in list())
    }
}
