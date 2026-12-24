package com.ta7weel.feature.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PrivacyPageTest {
    private val assets = ApplicationProvider.getApplicationContext<Context>().assets
    private val english = PrivacyPage.read(assets, "en")
    private val arabic = PrivacyPage.read(assets, "ar")

    @Test
    fun `both languages have the same parts`() {
        assertTrue("${english.size}", english.size > 20)
        assertEquals(english.map { it.kind }, arabic.map { it.kind })
        val address = english.last().text
        assertEquals("$SOURCE/issues", address)
        assertEquals(address, arabic.last().text)
    }

    @Test
    fun `no mark of Markdown is left on the screen`() {
        (english + arabic).map { PrivacyPage.styled(it.text).text }.forEach { text ->
            listOf("**", "#", "](", "`").forEach { assertFalse(text, it in text) }
        }
    }

    @Test
    fun `other languages get the English page`() = assertEquals(english, PrivacyPage.read(assets, "fr"))
}
