package com.ta7weel.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.database.HistoryDatabase
import com.ta7weel.testing.SampleFiles
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The large library for the phone check. It must not touch the real entries. */
@RunWith(AndroidJUnit4::class)
class TestLibraryTest {
    private val application = ApplicationProvider.getApplicationContext<Ta7weelApplication>()

    private suspend fun saved() = HistoryDatabase.open(application).let { database ->
        database.outputs().observeAll().first().also { database.close() }
    }

    @Test
    fun theExtraEntriesComeAndGoAndTheOthersStay() = runBlocking {
        SampleFiles().save(application)
        val before = saved()
        assertTrue(TestLibrary(application).fill())
        assertTrue(TestLibrary(application).fill())
        assertEquals(before.size + 5_000, saved().size)
        TestLibrary(application).empty()
        assertEquals(before, saved())
    }

    @Test
    fun withoutAPhotoNothingIsAdded() = runBlocking {
        assertFalse(TestLibrary(application).fill())
        assertEquals(0, saved().size)
    }
}
