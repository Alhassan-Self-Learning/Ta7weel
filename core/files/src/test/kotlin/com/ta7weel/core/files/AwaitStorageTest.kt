package com.ta7weel.core.files

import android.content.Context
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.testing.MediaStorage
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowEnvironment

@RunWith(AndroidJUnit4::class)
class AwaitStorageTest {
    private val publisher = Publisher(ApplicationProvider.getApplicationContext<Context>())
    private lateinit var media: MediaStorage

    @Before
    fun setUp() {
        media = MediaStorage.install()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
    }

    private fun assertWaitsFor(come: () -> Unit) = runBlocking {
        val waiting = async { publisher.awaitStorage(10.seconds) }
        delay(600)
        assertFalse(waiting.isCompleted)
        come()
        assertTrue(waiting.await())
    }

    @Test
    fun goesOnAtOnceWhenTheStorageIsThere() = runBlocking {
        assertTrue(publisher.awaitStorage(100.milliseconds))
    }

    @Test
    fun waitsUntilAndroidKnowsTheStorage() {
        media.isKnown = false
        assertWaitsFor { media.isKnown = true }
    }

    @Test
    fun waitsUntilTheStorageIsChecked() {
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_CHECKING)
        assertWaitsFor { ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED) }
    }

    @Test
    fun givesUpOnAStorageThatNeverComes() = runBlocking {
        media.isKnown = false
        assertFalse(publisher.awaitStorage(300.milliseconds))
    }
}
