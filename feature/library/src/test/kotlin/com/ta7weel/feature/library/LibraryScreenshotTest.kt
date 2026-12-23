package com.ta7weel.feature.library

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.ta7weel.core.database.OutputEntity
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.model.FileFormat
import com.ta7weel.testing.SampleFiles
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.assertLooksLike
import com.ta7weel.testing.assertScreenLooksLike
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** Draws the screen in each of its states and variants, and checks that each one is accessible. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class LibraryScreenshotTest(private val case: Case, private val variant: ScreenVariant) {
    enum class Case(
        val fileName: String,
        /** Menus and dialogs are windows of their own. */
        val hasWindow: Boolean = false,
        val content: @Composable () -> Unit
    ) {
        Ready("library", content = { Screen(rememberSamples()) }),
        Search("library_search", content = {
            Screen(rememberSamples(LibraryView(search = "log")) { "log" in it.name })
        }),
        NotFound("library_not_found", content = { Screen(rememberSamples(LibraryView(search = "xyz")) { false }) }),
        NoneOfType("library_none", content = { Screen(rememberSamples(LibraryView(LibraryFilter.Videos)) { false }) }),
        Ticked("library_ticked", content = { Screen(rememberSamples().copy(ticked = setOf("trip", "logo"))) }),
        Moving("library_moving", content = { Screen(rememberSamples(), moving = 2 to 5) }),
        Menu("library_menu", hasWindow = true, content = { Screen(rememberSamples()) }),
        Empty("library_empty", content = { Screen(LibraryUiState.Ready(LibraryView(), emptyList())) }),
        Loading("library_loading", content = { Screen(LibraryUiState.Loading) }),
        Failed("library_error", content = { Screen(LibraryUiState.Failed) }),
        File("file", content = { Detail("trip") }),
        FileMissing("file_missing", content = { Detail("clip") }),
        Delete("library_delete", hasWindow = true, content = { DeleteDialog(3, {}, {}) }),
        Refused("library_refused", hasWindow = true, content = { RemoveAnywayDialog(1, {}, {}) }),
        Rename("library_rename", hasWindow = true, content = { RenameDialog("trip-to-nizwa.mp4", {}, {}) })
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        compose.setContent { Ta7weelTheme { Surface { case.content() } } }
        val name = "${case.fileName}_${variant.suffix}"
        if (case == Case.Menu) {
            val more = compose.onNodeWithContentDescription(if (variant.isRtl) "خيارات أخرى" else "More options")
            // Without a touch, which would leave its ripple in the picture.
            more.performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }
        if (case.hasWindow) compose.assertScreenLooksLike(name) else compose.assertLooksLike(name)
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = Case.entries.flatMap { case -> ScreenVariant.entries.map { arrayOf(case, it) } }
    }
}

/** A Monday in the middle of the day. */
private val now = ZonedDateTime.of(2025, 11, 24, 12, 0, 0, 0, ZoneId.systemDefault())

@Composable
private fun samples() = SampleFiles(
    arabic = LocalConfiguration.current.locales[0].language == "ar",
    now = now.toInstant().toEpochMilli()
).all

@Composable
private fun rememberSamples(view: LibraryView = LibraryView(), matches: (OutputEntity) -> Boolean = { true }) =
    LibraryUiState.Ready(
        view,
        libraryItems(samples().filter(matches), view, now, DayOfWeek.SUNDAY),
        readable = readable
    )

private val readable = setOf(FileFormat.WebP, FileFormat.Jpeg, FileFormat.Mp4)

@Composable
private fun Screen(state: LibraryUiState, moving: Pair<Int, Int>? = null) = LibraryScreen(
    state,
    onView = {},
    onTick = {},
    onFile = {},
    onAction = { _, _ -> },
    onChooseFiles = {},
    onRetry = {},
    moving = moving,
    thumbnail = { if (it.id == "trip" || it.id == "logo") picture else null }
)

@Composable
private fun Detail(id: String) {
    val file = samples().single { it.id == id }
    FileDetailScreen(file, actionsFor(listOf(file), readable), {}, {}, picture = picture.takeUnless { file.missing })
}

/** Stands for what Android draws from a photo or a film. */
private val picture: ImageBitmap by lazy {
    ImageBitmap(320, 240).also {
        val sky = Brush.verticalGradient(listOf(Color(0xFF9CC4E4), Color(0xFFF2D7B0)))
        val canvas = Canvas(it)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(320f, 240f)) {
            drawRect(sky)
            drawCircle(Color(0xFFB5763F), radius = 190f, center = Offset(90f, 330f))
            drawCircle(Color(0xFF8E5A2E), radius = 210f, center = Offset(260f, 370f))
        }
    }
}
