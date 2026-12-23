package com.ta7weel.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.ta7weel.feature.activity.R as ActivityR
import com.ta7weel.feature.convert.R as ConvertR
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.WindowSize
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.whenDrawn
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** The assembled app: navigation bar or rail, bottom sheet and two panes. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class AppScreenshotTest(private val window: WindowSize, private val variant: ScreenVariant) {
    @get:Rule(order = 0)
    val setUp = VariantRule(variant, window)

    @get:Rule(order = 1)
    val history = HistoryRule(arabic = variant.isRtl)

    @get:Rule(order = 2)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun home() {
        awaitPresets()
        capture("home")
    }

    @Test
    fun convertSheet() {
        SharingApp.install()
        awaitPresets()
        click(ConvertR.string.convert_choose_title)
        compose.runOnUiThread { compose.activity.answerPicker(SharingApp.photos) }
        compose.awaitText(compose.activity.getString(ConvertR.string.convert_to))
        capture("sheet")
    }

    @Test
    fun activity() {
        click(R.string.nav_activity)
        // The notice comes last, from the state of the phone and the list together.
        compose.awaitText(compose.activity.getString(ActivityR.string.activity_ask_notifications))
        if (window != WindowSize.Phone) compose.awaitText("IMG_2041.HEIC").choose()
        capture("activity")
    }

    @Test
    fun library() {
        click(R.string.nav_library)
        if (window != WindowSize.Phone) compose.onNodeWithText("IMG_2041.jpg").choose()
        capture("library")
    }

    @Test
    fun settings() {
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.nav_settings)).choose()
        capture("settings")
    }

    /** They come from the database, and stay in sight beside or behind the sheet. */
    private fun awaitPresets() = compose.awaitText(compose.activity.getString(ConvertR.string.convert_preset_jpeg))

    private fun click(text: Int) = compose.onNodeWithText(compose.activity.getString(text)).choose()

    /** Activates it without a touch, which would leave its ripple in the picture. */
    private fun SemanticsNodeInteraction.choose() = performSemanticsAction(SemanticsActions.OnClick)

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String) {
        compose.waitForIdle()
        val file = "${name}_${window.name.lowercase()}_${variant.suffix}.png"
        compose.whenDrawn()
        captureScreenRoboImage("src/test/screenshots/$file")
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = ScreenVariant.entries.map { arrayOf(WindowSize.Phone, it) } +
            listOf(WindowSize.Foldable, WindowSize.Tablet).flatMap { window ->
                ScreenVariant.oneTheme.map { arrayOf(window, it) }
            }
    }
}
