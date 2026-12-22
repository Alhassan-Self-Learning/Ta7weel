package com.ta7weel.app

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class MainActivityScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun light() {
        compose.onRoot().captureRoboImage("src/test/screenshots/blank_light.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun dark() {
        compose.onRoot().captureRoboImage("src/test/screenshots/blank_dark.png")
    }
}
