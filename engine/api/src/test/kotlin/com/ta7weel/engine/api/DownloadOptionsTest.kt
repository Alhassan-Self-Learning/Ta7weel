package com.ta7weel.engine.api

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadOptionsTest {
    @Test
    fun comesBackAsItWasStored() = listOf(true, false).map(::DownloadOptions).forEach {
        assertEquals(it, DownloadOptions.fromJson(it.toJson()))
    }

    @Test
    fun remembersWhoMadeAPickedFile() {
        listOf(
            PickedFile("Ann \"A\"", "CC BY-SA 4.0"),
            PickedFile("آن", null),
            PickedFile(choice = "0/1080"),
            PickedFile()
        ).forEach {
            val options = DownloadOptions(picked = it)
            assertEquals(options, DownloadOptions.fromJson(options.toJson()))
        }
        assertNull(DownloadOptions.fromJson(DownloadOptions(true).toJson())?.picked)
    }

    @Test
    fun remembersTheSiteThatShowedTheFile() {
        val options = DownloadOptions(picked = PickedFile(), referer = "https://example.org/")
        assertEquals(options, DownloadOptions.fromJson(options.toJson()))
        assertNull(DownloadOptions.fromJson(DownloadOptions(true).toJson())?.referer)
    }

    @Test
    fun remembersTheQuality() {
        val options = DownloadOptions(side = 480)
        assertEquals(options, DownloadOptions.fromJson(options.toJson()))
        assertNull(DownloadOptions.fromJson("""{"download":1,"side":-5}""")?.side)
    }

    /** Consent has to be there in so many words. */
    @Test
    fun withoutConsentThereIsNone() {
        assertEquals(DownloadOptions(allowHttp = false), DownloadOptions.fromJson("""{"download":1}"""))
        listOf("", "{}", "[]", """{"conversion":1}""").forEach { assertNull(it, DownloadOptions.fromJson(it)) }
    }
}
