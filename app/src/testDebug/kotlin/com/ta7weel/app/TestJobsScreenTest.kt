package com.ta7weel.app

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.github.takahirom.roborazzi.captureRoboImage
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.model.JobKind
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.whenDrawn
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class TestJobsScreenTest(private val variant: ScreenVariant) {
    private val started = mutableListOf<TestJobs>()

    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        compose.setContent { Ta7weelTheme { TestJobsScreen(onBack = {}, onStart = {}) } }
        compose.onRoot().whenDrawn().captureRoboImage("src/test/screenshots/test_jobs_${variant.suffix}.png")
        compose.assertAccessible()
    }

    @Test
    fun startsWhatWasChosen() {
        assumeTrue("The words are looked up in English", variant == ScreenVariant.English)
        compose.setContent { Ta7weelTheme { TestJobsScreen(onBack = {}, onStart = { started += it }) } }
        compose.onNodeWithText("A download").performClick()
        compose.onNodeWithText("Minutes").performTextReplacement("45")
        compose.onNodeWithText("3").performScrollTo().performClick()
        compose.onNodeWithText("Fails halfway").performScrollTo().performClick()
        compose.onNodeWithText("Start").performScrollTo().performClick()
        compose.onNodeWithText("Minutes").performTextReplacement("0")
        compose.onNodeWithText("Start").performClick()
        assertEquals(listOf(TestJobs(JobKind.Download, 45 * 60, 3, TestJobs.Ending.Fails)), started)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun parameters() = ScreenVariant.entries
    }
}
