package com.ta7weel.core.settings

import android.content.Context
import androidx.datastore.dataStoreFile
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file: File = context.dataStoreFile(SettingsStore.FILE_NAME)

    /** Opens the store as a fresh start of the app would. */
    private fun <T> withStore(block: suspend (SettingsStore) -> T): T = runBlocking {
        val job = Job()
        try {
            block(SettingsStore(context, CoroutineScope(Dispatchers.IO + job)))
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun readFile(content: String): AppSettings {
        file.parentFile?.mkdirs()
        file.writeText(content)
        return withStore { it.settings.first() }
    }

    @Test
    fun startsWithTheDefaults() {
        val defaults = withStore { it.settings.first() }
        assertEquals(AppSettings(), defaults)
        assertEquals(null, defaults.saveFolder)
        assertEquals(false, defaults.wifiOnly)
        assertEquals(2, defaults.parallelDownloads)
        assertEquals(false, defaults.keepLocation)
        assertEquals(LinkHistory.ThirtyDays, defaults.linkHistory)
        assertEquals(true, defaults.updateDownloader)
        assertEquals(true, defaults.blockAds)
        assertEquals(false, defaults.keepVisited)
    }

    @Test
    fun everySettingSurvivesARestart() {
        val changed = AppSettings(
            saveFolder = "content://folder/tree/primary%3Aملفات",
            wifiOnly = true,
            parallelDownloads = 4,
            keepLocation = true,
            linkHistory = LinkHistory.Off,
            updateDownloader = false,
            blockAds = false,
            keepVisited = true
        )
        withStore { store -> store.update { changed } }
        assertEquals(changed, withStore { it.settings.first() })
        withStore { store -> store.update { it.copy(saveFolder = null) } }
        assertEquals(changed.copy(saveFolder = null), withStore { it.settings.first() })
    }

    @Test
    fun aDamagedFileGivesTheDefaultsAndCanBeWrittenAgain() {
        assertEquals(AppSettings(), readFile("{\"wifi_only\": tr"))
        withStore { store -> store.update { it.copy(wifiOnly = true) } }
        assertEquals(AppSettings(wifiOnly = true), withStore { it.settings.first() })
    }

    @Test
    fun oneBadValueDoesNotLoseTheOthers() = assertEquals(
        AppSettings(wifiOnly = true),
        readFile("""{"wifi_only":true,"parallel_downloads":99,"link_history":"Never","keep_location":"?","new":1}""")
    )

    @Test
    fun refusesMoreDownloadsThanAllowed() {
        assertThrows(IllegalArgumentException::class.java) { AppSettings(parallelDownloads = 5) }
        assertThrows(IllegalArgumentException::class.java) { AppSettings(parallelDownloads = 0) }
    }
}
