package com.ta7weel.app

import android.content.Intent
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.feature.intake.usableTypes
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.WindowSize
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Moves through the real app on a phone, the way a person would. */
@RunWith(AndroidJUnit4::class)
class PhoneNavigationTest {
    @get:Rule(order = 0)
    val setUp = VariantRule(ScreenVariant.English)

    @get:Rule(order = 1)
    val history = HistoryRule()

    @get:Rule(order = 2)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun choosingFilesThenConvertingEndsInActivity() {
        SharingApp.install()
        compose.onNodeWithText("Choose files").performClick()
        val asked = compose.runOnUiThread { compose.activity.answerPicker(SharingApp.photos) }
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, asked.action)
        assertEquals(usableTypes, asked.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList())
        compose.awaitText("3 photos").assertIsDisplayed()
        compose.awaitText("WebP").performClick().assertIsSelected()
        compose.onNodeWithContentDescription("HEIC to WebP").assertIsDisplayed()
        compose.onAllNodesWithText("Convert").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.awaitText("In progress").assertIsDisplayed()
        compose.awaitText("IMG_3.heic")
        compose.onNodeWithText("3 photos").assertDoesNotExist()
    }

    @Test
    fun photosHaveAPickerOfTheirOwn() {
        SharingApp.install()
        compose.onNodeWithText("Photos and videos").performClick()
        val asked = compose.runOnUiThread { compose.activity.answerPicker(SharingApp.files("a.heic")) }
        assertEquals(MediaStore.ACTION_PICK_IMAGES, asked.action)
        compose.awaitText("1 photo").assertIsDisplayed()
        back()
        compose.onNodeWithText("Choose files").assertIsDisplayed()
    }

    /** Asks for photos, and not for any file, because every preset is for photos so far. */
    @Test
    fun aPresetAsksForPhotosAndSetsTheChoices() {
        SharingApp.install()
        compose.awaitText("Small photos for messages").performClick()
        val asked = compose.runOnUiThread { compose.activity.answerPicker(SharingApp.photos) }
        assertEquals(MediaStore.ACTION_PICK_IMAGES, asked.action)
        compose.awaitText("2,048 px").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Balanced").assertIsSelected()
        back()
        // The next files start without it.
        compose.onNodeWithText("Choose files").performClick()
        compose.runOnUiThread { compose.activity.answerPicker(SharingApp.photos) }
        compose.awaitText("Convert to")
        compose.onNodeWithText("High").assertIsSelected()
    }

    @Test
    fun aPastedLinkOpensTheSheet() {
        compose.onNode(hasSetTextAction()).performTextInput("https://youtu.be/abc")
        compose.onNodeWithText("Go").performClick()
        compose.awaitText("Save it in YouTube first").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Save it in YouTube first").assertDoesNotExist()
    }

    /** The page needs the room of the bar. Only the emulator tests have real pages. */
    @Test
    fun theBrowserOpensWithoutTheBarAndClosesAgain() {
        compose.onNodeWithText("Browse for videos").performScrollTo().performClick()
        compose.awaitText("Find a video").assertIsDisplayed()
        compose.onNodeWithText("Library").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close the browser").performClick()
        compose.awaitText("Choose files").assertIsDisplayed()
        compose.onNodeWithText("Library").assertIsDisplayed()
    }

    /** Android ends the permission for picked files together with the app. An empty sheet would help nobody. */
    @Test
    fun theSheetIsGoneWhenItsFilesAre() {
        SharingApp.install()
        compose.onNodeWithText("Choose files").performClick()
        compose.runOnUiThread { compose.activity.answerPicker(SharingApp.photos) }
        compose.awaitText("3 photos")
        compose.activityRule.scenario.recreate()
        compose.awaitText("3 photos").assertIsDisplayed()
        compose.runOnUiThread { compose.activity.viewModelStore.clear() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("3 photos").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Choose files").assertIsDisplayed()
    }

    @Test
    fun detailOpensAndSystemBackReturns() {
        compose.onNodeWithText("Library").performClick()
        compose.awaitText("IMG_2041.jpg").performClick()
        compose.awaitText("Convert again").assertIsDisplayed()
        back()
        compose.onNodeWithText("Today").assertIsDisplayed()
        back()
        compose.onNodeWithText("Choose files").assertIsDisplayed()
    }

    /** The one thing nobody may fear when clearing the list. */
    @Test
    fun clearingTheHistoryLeavesTheFilesInTheLibrary() {
        compose.onNodeWithText("Activity").performClick()
        compose.awaitText("IMG_2041.HEIC")
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Clear history").performClick()
        compose.onNodeWithText("Your files are not deleted.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Clear history").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("IMG_2041.HEIC").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Lecture 4.mkv").assertIsDisplayed()
        compose.onNodeWithText("Library").performClick()
        compose.awaitText("IMG_2041.jpg")
    }

    @Test
    fun aFinishedJobIsDeletedFromItsDetailsAndItsFileStays() {
        compose.onNodeWithText("Activity").performClick()
        compose.awaitText("IMG_2041.HEIC").performClick()
        compose.awaitText("Delete from list").performClick()
        compose.onNodeWithText("Delete 1 task from the list?").assertIsDisplayed()
        compose.onNodeWithText("Your files are not deleted.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("New size").assertIsDisplayed()
        compose.onNodeWithText("Delete from list").performClick()
        confirmDeleting()
        // Back in the list, where only this one is gone.
        compose.awaitText("scan-0007.tiff").assertIsDisplayed()
        compose.onNodeWithText("IMG_2041.HEIC").assertDoesNotExist()
        compose.onNodeWithText("Library").performClick()
        compose.awaitText("IMG_2041.jpg")
    }

    @Test
    fun severalFinishedJobsAreChosenAndDeleted() {
        compose.onNodeWithText("Activity").performClick()
        compose.awaitText("IMG_2041.HEIC").performTouchInput { longClick() }
        compose.awaitText("1 task").assertIsDisplayed()
        compose.onNodeWithText("Voice note.ogg").performScrollTo().performClick()
        compose.awaitText("2 tasks").assertIsDisplayed()
        // Back only ends the choosing.
        back()
        compose.onNodeWithText("2 tasks").assertDoesNotExist()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Choose several").performClick()
        compose.onNodeWithContentDescription("Delete from list").assertDoesNotExist()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Choose all finished").performClick()
        compose.awaitText("3 tasks").assertIsDisplayed()
        compose.onNodeWithText("IMG_2041.HEIC").performScrollTo().performClick()
        compose.awaitText("2 tasks")
        compose.onNodeWithContentDescription("Delete from list").performClick()
        confirmDeleting()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("scan-0007.tiff").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Voice note.ogg").assertDoesNotExist()
        compose.onNodeWithText("IMG_2041.HEIC").assertExists()
        compose.onNodeWithText("Lecture 4.mkv").assertExists()
        compose.onNodeWithText("2 tasks").assertDoesNotExist()
    }

    /** The button of the question has the same words as the one that asked it. */
    private fun confirmDeleting() =
        compose.onNode(hasText("Delete from list") and hasAnyAncestor(isDialog())).performClick()

    @Test
    fun placeIsKeptWhenAndroidRecreatesTheScreen() {
        compose.onNodeWithText("Activity").performClick()
        compose.awaitText("IMG_2041.HEIC").performClick()
        compose.activityRule.scenario.recreate()
        compose.awaitText("New size").assertIsDisplayed()
    }

    @Test
    fun themeChangesAtOnce() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Dark").performClick()
        compose.onNodeWithText("Dark").assertIsSelected()
    }

    @Test
    fun aNotificationOpensTheListOfJobs() {
        val intent = MainActivity.showJobs(compose.activity)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(compose.activity, intent)
        }
        compose.awaitText("In progress").assertIsDisplayed()
    }

    @Test
    fun settingsLeadToTheHelpForBackgroundWork() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Keep tasks running").performScrollTo().performClick()
        compose.onNodeWithText("Allow battery use").assertIsDisplayed()
        back()
        compose.onNodeWithText("Theme").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun cancellingFromTheListStopsTheJob() {
        compose.onNodeWithText("Activity").performClick()
        compose.awaitText("In progress")
        compose.onAllNodesWithContentDescription("Cancel").onFirst().performClick()
        compose.awaitText("Cancelled")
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
    val history = HistoryRule()

    @get:Rule(order = 2)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun listAndDetailAreSideBySide() {
        compose.onNodeWithText("Activity").performClick()
        compose.onNodeWithText("No task chosen").assertIsDisplayed()
        compose.awaitText("IMG_2041.HEIC").performClick()
        compose.onNodeWithText("New size").assertIsDisplayed()
        compose.onNodeWithText("episode-12.mp3").assertIsDisplayed().performClick()
        compose.onNodeWithText("New size").assertDoesNotExist()
        compose.onNodeWithText("In progress").assertIsDisplayed()
    }

    @Test
    fun deletingTheOpenJobEmptiesTheSecondPane() {
        compose.onNodeWithText("Activity").performClick()
        compose.awaitText("IMG_2041.HEIC").performClick()
        compose.onNodeWithText("Delete from list").performClick()
        compose.onNode(hasText("Delete from list") and hasAnyAncestor(isDialog())).performClick()
        compose.awaitText("No task chosen").assertIsDisplayed()
        compose.onNodeWithText("IMG_2041.HEIC").assertDoesNotExist()
    }

    @Test
    fun convertOptionsOpenBesideTheHomeScreen() {
        SharingApp.install()
        compose.onNodeWithText("Choose files").performClick()
        compose.runOnUiThread { compose.activity.answerPicker(SharingApp.photos) }
        compose.awaitText("3 photos").assertIsDisplayed()
        compose.onNodeWithText("Choose files").assertIsDisplayed()
    }
}
