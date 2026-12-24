package com.ta7weel.feature.settings

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** `:app:checkReleaseLicences` compares the list with the libraries of the app. */
@RunWith(RobolectricTestRunner::class)
class LicencesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val licences = Licences(ApplicationProvider.getApplicationContext<Context>().assets)

    @Test
    fun `every library has a licence to read`() {
        val libraries = licences.libraries()
        assertTrue("${libraries.size}", libraries.size > 10)
        for (library in libraries) {
            for (text in library.texts) {
                val length = licences.paragraphs(listOf(text)).sumOf { it.length }
                assertTrue("$text of ${library.name} has $length letters", length > 500)
            }
        }
        assertTrue("GNU GENERAL PUBLIC LICENSE" in licences.paragraphs(listOf(Licences.OWN)).first())
    }

    @Test
    fun `the source of FFmpeg is that of the version in the app`() {
        val version = ApplicationProvider.getApplicationContext<Context>().assets.open("licenses/libraries.txt")
            .bufferedReader().use { it.readText() }.substringAfter("com.ta7weel:ffmpeg:").substringBefore('\n').trim()
        assertTrue(version, licences.paragraphs(listOf("ffmpeg")).any { it.endsWith("releases/tag/ffmpeg-$version") })
    }

    @Test
    fun `the way to the source of FFmpeg is on the screen`() {
        compose.setContent { Ta7weelTheme { LicencesRoute(onBack = {}) } }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("FFmpeg and FFmpegKitNext")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("FFmpeg and FFmpegKitNext").performClick()
        val source = hasText("releases/tag/ffmpeg-", substring = true)
        compose.waitUntil(5_000) { compose.onAllNodes(source).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(source).assertIsDisplayed()
        compose.activity.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("LAME").assertExists()
    }
}
