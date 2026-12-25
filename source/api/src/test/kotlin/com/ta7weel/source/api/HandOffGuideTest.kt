package com.ta7weel.source.api

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The guides that are in the app. Whether they are still right is a question for a phone. */
@RunWith(AndroidJUnit4::class)
class HandOffGuideTest {
    private val classifier = LinkClassifier.load(ApplicationProvider.getApplicationContext<Context>())

    /** One address of each. A platform without a guide could not even be loaded. */
    private val platforms = mapOf(
        "youtube" to "youtu.be",
        "tiktok" to "vm.tiktok.com",
        "instagram" to "instagram.com",
        "threads" to "threads.com",
        "facebook" to "fb.watch",
        "snapchat" to "snapchat.com",
        "x" to "x.com",
        "soundcloud" to "on.soundcloud.com",
        "reddit" to "redd.it",
        "telegram" to "t.me",
        "whatsapp" to "wa.me"
    ).mapValues { (_, host) ->
        val link = checkNotNull(Link.parse("https://$host/a"))
        when (val route = classifier.classify(link)) {
            is LinkRoute.HandOff -> route.platform

            // For its profiles and channels, and for posts that Ta7weel does not get.
            is LinkRoute.Open -> route.platform

            else -> error("$host is not known")
        }
    }

    @Test
    fun everyPlatformWithAnAppHasAGuideInBothLanguages() = platforms.forEach { (id, platform) ->
        assertEquals(id, platform.id)
        val guide = checkNotNull(platform.guide) { id }
        val english = guide.steps("en")
        val arabic = guide.steps("ar")
        assertEquals("$id says the same in both", english.size, arabic.size)
        assertTrue(id, english.size in 2..4)
        assertTrue("$id ends in Ta7weel", english.last().contains("Ta7weel") && arabic.last().contains("تحويل"))
        (english + guide.note("en")).forEach { assertFalse(it, arabicLetter.containsMatchIn(it)) }
        (arabic + guide.note("ar")).forEach { assertTrue(it, arabicLetter.containsMatchIn(it)) }
        assertTrue(id, guide.apps.isNotEmpty())
        assertTrue(id, guide.checkedOn >= LocalDate.of(2026, 12, 23))
    }

    @Test
    fun noGuideSendsAnyoneToAnotherDownloader() = platforms.values.forEach { platform ->
        val guide = checkNotNull(platform.guide)
        val words = (guide.steps("en") + guide.note("en")).joinToString(" ")
        val names = Regex("[a-z0-9.]+\\.(com|net|org|io|app)").findAll(words).map { it.value }.toSet()
        assertTrue("${platform.id} $names", names.all { it == "studio.youtube.com" })
    }

    private val arabicLetter = Regex("\\p{InArabic}")
}
