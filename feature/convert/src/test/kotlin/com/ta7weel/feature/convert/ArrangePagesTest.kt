package com.ta7weel.feature.convert

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.engine.api.PagePick
import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class ArrangePagesTest {
    @get:Rule
    val compose = createComposeRule()

    private var pages by mutableStateOf(PageList())
    private val loaded = ConcurrentHashMap.newKeySet<Int>()

    private fun show(count: Int, direction: LayoutDirection = LayoutDirection.Ltr) {
        pages = PageList.of(List(count) { PagePick(0, it) })
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Ta7weelTheme {
                    ArrangePages(
                        pages,
                        canStartFiles = true,
                        onChange = { pages = it(pages) },
                        picture = { pick, _ ->
                            loaded += pick.page
                            null
                        },
                        onDone = {}
                    )
                }
            }
        }
    }

    private val order get() = pages.items.map { it.pick.page }

    /** Holds the page with the number [from] and lets go where the page [to] is. */
    private fun drag(from: Int, to: Int) {
        val target = compose.onNodeWithContentDescription("Page $to").fetchSemanticsNode().boundsInRoot.center
        compose.onNodeWithContentDescription("Page $from").performTouchInput {
            down(center)
            advanceEventTime(1_000)
            val here = compose.onNodeWithContentDescription("Page $from").fetchSemanticsNode().boundsInRoot.center
            repeat(20) { moveBy((target - here) / 20f) }
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun aHeldPageGoesWhereTheFingerGoes() {
        show(9)
        drag(from = 1, to = 6)
        assertEquals(listOf(1, 2, 3, 4, 5, 0, 6, 7, 8), order)
    }

    @Test
    fun aHeldPageGoesToTheFrontAsWell() {
        show(9)
        drag(from = 6, to = 1)
        assertEquals(listOf(5, 0, 1, 2, 3, 4, 6, 7, 8), order)
    }

    @Test
    fun inArabicTheFirstPageIsOnTheRight() {
        show(9, LayoutDirection.Rtl)
        val first = compose.onNodeWithContentDescription("Page 1").fetchSemanticsNode().boundsInRoot
        val second = compose.onNodeWithContentDescription("Page 2").fetchSemanticsNode().boundsInRoot
        assertTrue(first.left > second.left)
        drag(from = 1, to = 3)
        assertEquals(listOf(1, 2, 0, 3, 4, 5, 6, 7, 8), order)
    }

    @Test
    fun theButtonsDoEverythingThatDraggingCan() {
        show(4)
        compose.onNodeWithContentDescription("Page 3").performClick().assertIsOn()
        compose.onNodeWithText("Earlier").performClick()
        assertEquals(listOf(0, 2, 1, 3), order)
        compose.onNodeWithText("Start a new PDF here").performScrollTo().performClick()
        compose.onNode(hasContentDescription("Page 2, New PDF")).assertExists()
        compose.onNodeWithText("Remove").performScrollTo().performClick()
        assertEquals(listOf(0, 1, 3), order)
        compose.onNodeWithText("Undo all changes").performScrollTo().performClick()
        assertEquals(listOf(0, 1, 2, 3), order)
    }

    @Test
    fun onlyPagesOnTheScreenAreDrawn() {
        show(1_000)
        compose.waitForIdle()
        assertTrue("$loaded", loaded.size in 6..60)
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(900)
        compose.waitForIdle()
        assertTrue("$loaded", 900 in loaded && 500 !in loaded)
    }
}
