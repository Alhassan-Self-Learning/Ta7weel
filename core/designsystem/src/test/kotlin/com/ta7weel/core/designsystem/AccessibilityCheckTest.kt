package com.ta7weel.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.testing.accessibilityProblems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Proves that the accessibility check used on every screen really catches each kind of problem. */
@RunWith(AndroidJUnit4::class)
class AccessibilityCheckTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun findsSmallUnnamedAndFaintThings() {
        compose.setContent {
            Column(Modifier.background(Color.White)) {
                Text("Fine", color = Color.Black)
                Text("Faint", color = Color(0xFF9A9A9A))
                Box(Modifier.size(30.dp).clickable {}) { Text("Tiny", color = Color.Black) }
                Box(Modifier.size(60.dp).clickable {})
            }
        }
        val problems = compose.accessibilityProblems()
        assertEquals(problems.joinToString("\n"), 3, problems.size)
        assertTrue(problems.any { "Tiny is 30 x 30 dp" in it })
        assertTrue(problems.any { "has no name" in it })
        assertTrue(problems.any { "\"Faint\" has a contrast of 2.8" in it })
    }
}
