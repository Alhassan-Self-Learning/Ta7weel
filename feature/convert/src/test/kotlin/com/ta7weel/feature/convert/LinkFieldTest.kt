package com.ta7weel.feature.convert

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LinkFieldTest {
    @get:Rule
    val compose = createComposeRule()

    private val clipboard = ApplicationProvider.getApplicationContext<Context>()
        .getSystemService(ClipboardManager::class.java)
    private val links = mutableListOf<String>()

    @Before
    fun open() = compose.setContent {
        Ta7weelTheme {
            ConvertScreen(
                ConvertUiState.Ready(emptyList()),
                offline = false,
                onChooseFiles = {},
                onChoosePhotos = {},
                onLink = { links += it },
                onBrowse = {},
                onPreset = {},
                onRetry = {}
            )
        }
    }

    private fun paste(clip: ClipData) {
        clipboard.setPrimaryClip(clip)
        compose.waitForIdle()
        assertEquals("Nothing is read before the tap", emptyList<String>(), links)
        compose.onNodeWithText("Paste").performClick()
        compose.waitForIdle()
    }

    @Test
    fun pasteOpensTheCopiedTextAtOnce() {
        paste(ClipData.newPlainText(null, " https://example.org/a.mp4\n"))
        assertEquals(listOf("https://example.org/a.mp4"), links)
    }

    /** Asking the clip for text would open the file, and any app can copy an address of anything. */
    @Test
    fun aCopiedFileIsNotReadAsText() {
        paste(ClipData.newRawUri(null, Uri.parse("content://org.example/1")))
        assertEquals(listOf(""), links)
    }

    @Test
    fun aTypedLinkOpensWithTheButtonOrTheKeyboard() {
        val field = compose.onNode(hasSetTextAction())
        field.performTextInput("example.org/a.mp4")
        compose.onNodeWithText("Go").performClick()
        field.performImeAction()
        assertEquals(List(2) { "example.org/a.mp4" }, links)
    }
}
