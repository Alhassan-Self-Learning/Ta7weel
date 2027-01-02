package com.ta7weel.feature.intake.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Platform
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.assertLooksLike
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** The browser around the page, which Robolectric cannot draw, and the sheet with what was found. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class BrowserScreenshotTest(private val case: Case, private val variant: ScreenVariant) {
    enum class Case(val fileName: String, val content: @Composable () -> Unit) {
        Start("start", { Screen(BrowserState()) }),
        Loading("loading", { Screen(BrowserState(SEARCH, progress = 40)) }),
        Found("found", {
            Screen(BrowserState("https://www.example.org/nizwa", "Nizwa", null, true, true, listOf(film)))
        }),
        Insecure("insecure", { Screen(BrowserState("http://example.org/", canGoBack = true)) }),
        Refused("refused", { Screen(BrowserState(SEARCH, message = BrowserMessage.Refused)) }),
        NoWebView("missing", { Screen(BrowserState(message = BrowserMessage.NoWebView)) }),
        Crashed("crashed", { Screen(BrowserState(message = BrowserMessage.Crashed)) }),
        Sheet("sheet", { Sheet("Nizwa fort from above", listOf(film, stream, post), showsRights = true) }),
        OneInsecure("sheet_http", { Sheet(null, listOf(insecure)) }),
        OnlyPosts("sheet_posts", { Sheet("قلعة نزوى", listOf(post, post)) }),
        Incomplete("sheet_incomplete", { Sheet("Nizwa fort from above", listOf(film), isIncomplete = true) }),
        Nothing("sheet_none", { Sheet("Nizwa fort from above", emptyList(), isIncomplete = true) })
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        compose.setContent { Ta7weelTheme { Surface { case.content() } } }
        compose.assertLooksLike("browser_${case.fileName}_${variant.suffix}")
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = Case.entries.flatMap { case -> ScreenVariant.entries.map { arrayOf(case, it) } }
    }
}

private const val SEARCH = "https://duckduckgo.com/?q=nizwa"
private val film = PageFind.Video(link("https://cdn.example.org/films/nizwa.mp4"), false, 1280, 720)
private val stream = PageFind.Video(link("https://video.example.net/fort/master.m3u8"), true)
private val insecure = PageFind.Video(link("http://files.example.org/old.mp4"), false)
private val post = PageFind.Post(link("https://www.youtube.com/embed/1"), Platform("youtube", "YouTube", "يوتيوب"))

private fun link(address: String) = checkNotNull(Link.parse(address))

private object NoActions : BrowserActions {
    override fun go(text: String) = Unit
    override fun back() = Unit
    override fun forward() = Unit
    override fun reload() = Unit
    override fun stop() = Unit
    override fun download() = Unit
    override fun explain() = Unit
}

@Composable
private fun Screen(state: BrowserState) = BrowserScreen(state, NoActions, onClose = {}) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
}

@Composable
private fun Sheet(title: String?, finds: List<PageFind>, showsRights: Boolean = false, isIncomplete: Boolean = false) =
    PageSheet(title, finds, showsRights, onStart = { _, _ -> }, onPost = {}, isIncomplete = isIncomplete)
