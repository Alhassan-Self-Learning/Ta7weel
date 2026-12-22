package com.ta7weel.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.WindowSize
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Moves through the real app on a phone, the way a person would. */
@RunWith(AndroidJUnit4::class)
class PhoneNavigationTest {
    @get:Rule(order = 0)
    val setUp = VariantRule(ScreenVariant.English)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun choosingFilesThenConvertingEndsInActivity() {
        compose.onNodeWithText("Choose files").performClick()
        compose.onNodeWithText("3 photos").assertIsDisplayed()
        compose.onNode(hasText("PDF") and hasClickAction() and !hasText("Photos to one PDF")).performClick()
        compose.onNode(hasText("PDF") and hasClickAction() and !hasText("Photos to one PDF")).assertIsSelected()
        compose.onNodeWithContentDescription("HEIC to PDF").assertIsDisplayed()
        compose.onAllNodesWithText("Convert").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.onNodeWithText("In progress").assertIsDisplayed()
        compose.onNodeWithText("3 photos").assertDoesNotExist()
    }

    @Test
    fun detailOpensAndSystemBackReturns() {
        compose.onNodeWithText("Library").performClick()
        compose.onNodeWithText("trip-to-nizwa.mp4").performClick()
        compose.onNodeWithText("Convert again").assertIsDisplayed()
        back()
        compose.onNodeWithText("Today").assertIsDisplayed()
        back()
        compose.onNodeWithText("Choose files").assertIsDisplayed()
    }

    @Test
    fun placeIsKeptWhenAndroidRecreatesTheScreen() {
        compose.onNodeWithText("Activity").performClick()
        compose.onNodeWithText("IMG_2041.HEIC").performClick()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("New size").assertIsDisplayed()
    }

    @Test
    fun themeChangesAtOnce() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Dark").performClick()
        compose.onNodeWithText("Dark").assertIsSelected()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }
}

/** On a wide screen the list stays while its details change. */
@RunWith(AndroidJUnit4::class)
class TwoPaneNavigationTest {
    @get:Rule(order = 0)
    val setUp = VariantRule(ScreenVariant.English, WindowSize.Foldable)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun listAndDetailAreSideBySide() {
        compose.onNodeWithText("Activity").performClick()
        compose.onNodeWithText("No task chosen").assertIsDisplayed()
        compose.onNodeWithText("IMG_2041.HEIC").performClick()
        compose.onNodeWithText("New size").assertIsDisplayed()
        compose.onNodeWithText("episode-12.mp3").assertIsDisplayed().performClick()
        compose.onNodeWithText("New size").assertDoesNotExist()
        compose.onNodeWithText("In progress").assertIsDisplayed()
    }

    @Test
    fun convertOptionsOpenBesideTheHomeScreen() {
        compose.onNodeWithText("Choose files").performClick()
        compose.onNodeWithText("3 photos").assertIsDisplayed()
        compose.onNodeWithText("Choose files").assertIsDisplayed()
    }
}
