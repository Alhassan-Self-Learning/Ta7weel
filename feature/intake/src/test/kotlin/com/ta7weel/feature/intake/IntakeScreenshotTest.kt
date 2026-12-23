package com.ta7weel.feature.intake

import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Platform
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.whenDrawn
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** Every message of the sheet. The choices for files are drawn in :feature:convert. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class IntakeScreenshotTest(private val case: Case, private val variant: ScreenVariant) {
    enum class Case(val fileName: String, val state: IntakeState) {
        Reading("reading", IntakeState.Reading(50)),
        HandOff("handoff", IntakeState.HandOff(Platform("youtube", "YouTube", "يوتيوب"))),
        ALink("link", IntakeState.Download(checkNotNull(Link.parse("https://files.example.org/a.mp4")), null)),
        Unreadable("unreadable", IntakeState.Refused(IntakeProblem.UnreadableFiles, 1)),
        Unsupported("unsupported", IntakeState.Refused(IntakeProblem.UnsupportedFiles, 3)),
        Broken("broken_link", IntakeState.Refused(IntakeProblem.BrokenLink)),
        NoLink("no_link", IntakeState.Refused(IntakeProblem.NoLink)),
        Private("private_network", IntakeState.Refused(IntakeProblem.PrivateNetwork)),
        Nothing("nothing", IntakeState.Refused(IntakeProblem.NothingReceived))
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        compose.setContent {
            Ta7weelTheme { Surface { IntakeSheet(case.state, onClose = {}) { _, _ -> error("No files here") } } }
        }
        compose.onRoot().whenDrawn().captureRoboImage(
            "src/test/screenshots/intake_${case.fileName}_${variant.suffix}.png"
        )
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = Case.entries.flatMap { case -> ScreenVariant.entries.map { arrayOf(case, it) } }
    }
}
