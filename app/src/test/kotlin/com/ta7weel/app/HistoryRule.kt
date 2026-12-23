package com.ta7weel.app

import android.content.ContentUris
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.testing.MediaStorage
import com.ta7weel.testing.SampleFiles
import com.ta7weel.testing.SampleJobs
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource

/** Fills the history and the library before the app opens. Give it a lower order than the Compose rule. */
class HistoryRule(private val arabic: Boolean = false) : ExternalResource() {
    override fun before() = runBlocking {
        val application = ApplicationProvider.getApplicationContext<Ta7weelApplication>()
        // Returns when the job system has started. It would take a running job for one that was cut off.
        application.jobSystem.pause("no such job")
        SampleJobs(arabic).save(application)
        val files = SampleFiles(arabic)
        files.save(application)
        val media = MediaStorage.install()
        files.all.filterNot { it.missing }.forEach {
            val content = File(application.cacheDir, it.id).apply { writeText("Not a picture") }
            media.entries[ContentUris.parseId(it.uri.toUri())] = MediaStorage.Entry(it.name, content)
        }
    }
}

/** Waits for something that is read from the database first. */
fun ComposeTestRule.awaitText(text: String): SemanticsNodeInteraction {
    waitUntil(10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    return onNodeWithText(text)
}
