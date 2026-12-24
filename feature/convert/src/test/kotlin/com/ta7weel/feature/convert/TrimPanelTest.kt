package com.ta7weel.feature.convert

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.Trim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The cutting bar for people who hear the screen. */
@RunWith(AndroidJUnit4::class)
class TrimPanelTest {
    @get:Rule
    val compose = createComposeRule()

    private var trim by mutableStateOf<Trim?>(null)

    @Before
    fun open() = compose.setContent {
        Ta7weelTheme {
            TrimPanel(MediaInfo(width = 0, height = 0, durationMs = 60_000), trim, FakePlayback(), {
                trim =
                    it
            })
        }
    }

    private fun moveTo(handle: String, ms: Float) {
        compose.onNodeWithContentDescription(handle).performSemanticsAction(SemanticsActions.SetProgress) {
            assertTrue(it(ms))
        }
        compose.waitForIdle()
    }

    private fun assertSays(handle: String, time: String) {
        compose.onNodeWithContentDescription(handle)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, time))
    }

    @Test
    fun theHandlesSayTheirTimeAndMove() {
        assertSays("Start of the part", "0:00.0")
        assertSays("End of the part", "1:00.0")
        moveTo("Start of the part", 12_300f)
        moveTo("End of the part", 45_000f)
        assertEquals(Trim(12_300, 45_000), trim)
        assertSays("Start of the part", "0:12.3")
        assertSays("End of the part", "0:45.0")
    }

    @Test
    fun theHandlesCannotCrossOrLeaveTheFile() {
        moveTo("End of the part", 20_000f)
        moveTo("Start of the part", 30_000f)
        assertEquals("The start stays before the end", Trim(0, 20_000), trim)
        moveTo("End of the part", 90_000f)
        assertEquals("The whole file again", null, trim)
    }
}
