package com.ta7weel.app

import android.Manifest
import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.feature.convert.R as ConvertR
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * The pictures for the stores, in `fastlane/`. They are the real screens, so they can't show what the app does not do,
 * and this test fails when a screen changes and its store picture does not. After recording new ones, run
 * `store_check.py --flatten`, because Google Play refuses pictures that could be transparent.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class StorePicturesTest(private val language: String) {
    private val arabic = language == "ar"

    @get:Rule(order = 0)
    val phone = object : ExternalResource() {
        override fun before() {
            // 1080 by 2160. A store refuses pictures that are more than twice as high as wide.
            val direction = if (arabic) "ldrtl" else "ldltr"
            RuntimeEnvironment.setQualifiers("+$language-$direction-w432dp-h864dp-notnight-400dpi")
            shadowOf(ApplicationProvider.getApplicationContext<Application>())
                .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @get:Rule(order = 1)
    val history = HistoryRule(arabic)

    @get:Rule(order = 2)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun convert() {
        awaitPresets()
        capture("1")
    }

    @Test
    fun choices() {
        SharingApp.install()
        awaitPresets()
        click(ConvertR.string.convert_choose_title)
        compose.runOnUiThread { compose.activity.answerPicker(SharingApp.photos) }
        compose.awaitText(compose.activity.getString(ConvertR.string.convert_to))
        capture("2")
    }

    @Test
    fun activity() {
        click(R.string.nav_activity)
        compose.awaitText("IMG_2041.HEIC")
        capture("3")
    }

    @Test
    fun library() {
        click(R.string.nav_library)
        compose.awaitText("trip-to-nizwa.mp4")
        capture("4")
    }

    private fun awaitPresets() = compose.awaitText(compose.activity.getString(ConvertR.string.convert_preset_jpeg))

    private fun click(text: Int) =
        compose.onNodeWithText(compose.activity.getString(text)).performSemanticsAction(SemanticsActions.OnClick)

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("${folderOf(language)}/phoneScreenshots/$name.png")
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun parameters() = listOf("en", "ar")
    }
}

/** The icon and the wide picture at the top of a store page. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class StoreGraphicsTest(private val language: String) {
    private val arabic = language == "ar"

    @Test
    fun icon() {
        show(512, 512)
        captureRoboImage("${folderOf(language)}/icon.png") {
            Box(Modifier.fillMaxSize().background(colorResource(R.color.ic_launcher_background)), Alignment.Center) {
                Mark(512.dp)
            }
        }
    }

    @Test
    fun wide() {
        show(1024, 500)
        captureRoboImage("${folderOf(language)}/featureGraphic.png") {
            Ta7weelTheme(darkTheme = true) { Wide() }
        }
    }

    @Composable
    private fun Wide() = Row(
        Modifier.fillMaxSize().background(colorResource(R.color.ic_launcher_background)),
        horizontalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.requiredSize(320.dp, 180.dp), Alignment.Center) { Mark(400.dp) }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                if (arabic) "تحويل" else "Ta7weel",
                color = Color.White,
                style = MaterialTheme.typography.displayLarge
            )
            Text(
                if (arabic) "حوّل ملفاتك على هاتفك" else "Convert files on your phone",
                color = Ta7weelTheme.formatColors.target,
                style = MaterialTheme.typography.headlineMedium
            )
        }
    }

    /** A launcher shows the middle 72 of the 108 units of an icon. */
    @Composable
    private fun Mark(size: Dp) =
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(size * 1.5f))

    private fun show(width: Int, height: Int) {
        val direction = if (arabic) "ldrtl" else "ldltr"
        val long = if (width > height) "-land" else ""
        RuntimeEnvironment.setQualifiers("+$language-$direction-w${width}dp-h${height}dp$long-notnight-mdpi")
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun parameters() = listOf("en", "ar")
    }
}

private fun folderOf(language: String) =
    "../fastlane/metadata/android/${if (language == "en") "en-US" else language}/images"
