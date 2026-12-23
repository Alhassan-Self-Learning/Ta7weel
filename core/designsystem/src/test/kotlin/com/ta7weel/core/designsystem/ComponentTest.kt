package com.ta7weel.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.ta7weel.core.designsystem.gallery.Specimen
import com.ta7weel.core.designsystem.gallery.specimens
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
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

/** Draws every component in the gallery in every variant, and checks that each one is accessible. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ComponentTest(private val specimen: Specimen, private val variant: ScreenVariant) {
    @get:Rule(order = 0)
    val setUp = VariantRule(variant, WindowSize.Component)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        compose.setContent {
            Ta7weelTheme {
                Surface { Box(Modifier.padding(16.dp)) { specimen.content() } }
            }
        }
        compose.onRoot().whenDrawn().captureRoboImage("src/test/screenshots/${specimen.name}_${variant.suffix}.png")
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = specimens.flatMap { specimen ->
            ScreenVariant.entries.map { arrayOf(specimen, it) }
        }
    }
}
