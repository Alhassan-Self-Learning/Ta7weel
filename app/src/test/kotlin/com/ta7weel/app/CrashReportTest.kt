package com.ta7weel.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.files.CrashReports
import com.ta7weel.feature.convert.R as ConvertR
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.assertScreenLooksLike
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.Shadows.shadowOf

/** The app opens again after a crash. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class CrashReportTest(private val variant: ScreenVariant) {
    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val crash = object : ExternalResource() {
        override fun before() {
            val handler = checkNotNull(Thread.getDefaultUncaughtExceptionHandler())
            assertTrue("$handler", handler.javaClass.name.startsWith(CrashReports::class.java.name))
            // Without the handler of Android behind it, which would end the test as well.
            Thread.setDefaultUncaughtExceptionHandler(null)
            reports.install()
            Thread.getDefaultUncaughtExceptionHandler()!!
                .uncaughtException(Thread.currentThread(), IllegalStateException("secret.pdf"))
        }
    }

    @get:Rule(order = 2)
    val compose = createAndroidComposeRule<MainActivity>()

    private val reports get() = CrashReports(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun theQuestionLooksRightAndIsAccessible() {
        val title = if (variant.isRtl) "توقف تحويل في المرة السابقة" else "Ta7weel stopped last time"
        compose.awaitText(title)
        // The page behind the question is in the picture too, and gets its presets from the database.
        compose.awaitText(compose.activity.getString(ConvertR.string.convert_preset_jpeg))
        compose.waitForIdle()
        compose.assertScreenLooksLike("crash_question_${variant.suffix}")
        compose.assertAccessible()
    }

    @Test
    fun theUserReadsSharesAndDeletesTheReport() {
        assumeTrue(variant == ScreenVariant.English)
        compose.awaitText("Read the report").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("IllegalStateException", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(compose.onAllNodes(hasText("secret", substring = true)).fetchSemanticsNodes().isEmpty())

        compose.onNodeWithText("Share").performClick()
        val chooser = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION") // The new way needs Android 13.
        val share = checkNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
        assertEquals(checkNotNull(reports.read()).text, share.getStringExtra(Intent.EXTRA_TEXT))

        compose.onNodeWithText("Delete").performClick()
        compose.awaitText("No crash report").assertIsDisplayed()
        assertNull(reports.read())
    }

    @Test
    fun itAsksOnceAndTheReportStaysInTheSettings() {
        assumeTrue(variant == ScreenVariant.English)
        compose.awaitText("Not now").performClick()
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Not now").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Crash report").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Crash report").performScrollTo().performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("IllegalStateException", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun parameters() = ScreenVariant.entries.toList()
    }
}
