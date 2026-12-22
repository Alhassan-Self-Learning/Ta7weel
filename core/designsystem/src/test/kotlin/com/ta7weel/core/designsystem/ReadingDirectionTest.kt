package com.ta7weel.core.designsystem

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import com.ta7weel.core.designsystem.component.ConversionProgress
import com.ta7weel.core.designsystem.component.FormatCapsule
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** The arrow points the way the language is read: right in English, left in Arabic. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ReadingDirectionTest(private val variant: ScreenVariant) {
    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun capsuleStartsWithTheSourceAndPointsForward() {
        compose.setContent { Ta7weelTheme { FormatCapsule("HEIC", "JPEG") } }
        val description = if (variant.isRtl) "من HEIC إلى JPEG" else "HEIC to JPEG"
        val image = compose.onNodeWithContentDescription(description).drawToBitmap()

        assertTrue("The source is copper", image.isCopper(image.fromStart(6), image.height / 2))
        assertTrue("The target is green", !image.isCopper(image.fromStart(image.width - 6), image.height / 2))
        val middle = image.copperLength(image.height / 2)
        val top = image.copperLength(3)
        assertTrue("The point ($middle) reaches past the corner ($top)", middle > top + 4)
    }

    @Test
    fun progressGrowsFromTheStart() {
        compose.setContent { Ta7weelTheme { ConversionProgress(50) } }
        val image = compose.onRoot().drawToBitmap()
        assertTrue("Finished part is green", !image.isCopper(image.fromStart(image.width / 4), 10))
        assertTrue("Remaining part is copper", image.isCopper(image.fromStart(image.width * 3 / 4), 10))
    }

    private fun Bitmap.fromStart(x: Int) = if (variant.isRtl) width - 1 - x else x

    private fun Bitmap.isCopper(x: Int, y: Int) = getPixel(x, y).let { Color.red(it) > Color.green(it) }

    /** How far copper reaches from the start on row [y]. Letters are copper too, so gaps cannot end it early. */
    private fun Bitmap.copperLength(y: Int) =
        (0 until width).last { Color.alpha(getPixel(fromStart(it), y)) > 0 && isCopper(fromStart(it), y) }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun parameters() = ScreenVariant.oneTheme.map { arrayOf<Any>(it) }
    }
}

/**
 * What the component draws. `captureToImage` copies the window, which another thread draws, and on a busy
 * computer it can copy the window while that is still empty.
 */
private fun SemanticsNodeInteraction.drawToBitmap(): Bitmap {
    val node = fetchSemanticsNode()
    val view = (node.root as ViewRootForTest).view
    val bounds = node.boundsInRoot
    val image = Bitmap.createBitmap(bounds.width.toInt(), bounds.height.toInt(), Bitmap.Config.ARGB_8888)
    view.draw(Canvas(image).apply { translate(-bounds.left, -bounds.top) })
    return image
}
