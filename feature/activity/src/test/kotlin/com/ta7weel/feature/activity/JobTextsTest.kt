package com.ta7weel.feature.activity

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.ta7weel.core.designsystem.component.JobRowStatus
import com.ta7weel.core.designsystem.format.ValueFormatter
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import com.ta7weel.core.model.ResultNote
import com.ta7weel.engine.api.DownloadOptions
import com.ta7weel.engine.api.PickedFile
import com.ta7weel.testing.SampleJobs.Companion.change
import com.ta7weel.testing.SampleJobs.Companion.done
import com.ta7weel.testing.SampleJobs.Companion.job
import com.ta7weel.testing.SampleJobs.Companion.running
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class JobTextsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val texts = texts("en")

    private fun texts(language: String): JobTexts {
        val locale = Locale.forLanguageTag(language)
        val configuration = Configuration(context.resources.configuration).apply { setLocale(locale) }
        return JobTexts(context.createConfigurationContext(configuration).resources, ValueFormatter(locale))
    }

    private fun video(size: Long? = 1_000_000_000) = job("a", "a.mkv", FileFormat.Mkv, FileFormat.Mp4, size)

    private fun JobTexts.status(job: JobSnapshot) = job(job).status

    @Test
    fun everyProblemHasWordsOfItsOwnInBothLanguages() {
        val arabic = texts("ar")
        ErrorCode.entries.forEach { assertNotEquals("$it", texts.problem(it), arabic.problem(it)) }
        assertEquals(ErrorCode.entries.size, ErrorCode.entries.map(texts::problem).distinct().size)
        ResultNote.entries.forEach { assertNotEquals("$it", texts.resultNote(it), arabic.resultNote(it)) }
        assertEquals(ResultNote.entries.size, ResultNote.entries.map(texts::resultNote).distinct().size)
    }

    @Test
    fun anOfficeFileIsNotCalledAPdf() {
        for (language in listOf("en", "ar")) {
            ErrorCode.entries.forEach { code ->
                val words = texts(language).problem(code, FileFormat.Docx)
                assertTrue(words, "PDF" !in words || code == ErrorCode.NotAllowed)
            }
        }
        val locked = video().change {
            copy(sourceFormat = FileFormat.Xlsx, state = JobState.Failed, errorCode = ErrorCode.PasswordNeeded)
        }
        assertEquals(
            JobRowStatus.Failed(texts.problem(ErrorCode.PasswordNeeded, FileFormat.Xlsx)),
            texts.status(locked)
        )
    }

    @Test
    fun theTimeLeftIsRoundedUpAndNeverSilly() {
        fun left(percent: Int, speed: Long?) =
            (texts.status(video().running(percent, speed)) as JobRowStatus.Running).detail
        assertEquals("Less than a minute left", left(99, 1_000_000))
        assertEquals("About 9 min left", left(50, 1_000_000))
        assertEquals("About 1 min left", left(94, 1_000_000))
        assertEquals("About 14 hours left", left(50, 10_000))
        assertEquals("Working", left(50, 1_000))
        assertEquals("Working", left(50, 0))
        assertEquals("Working", left(50, null))
    }

    @Test
    fun onlyASmallerResultIsCalledSmaller() {
        fun done(after: Long, before: Long? = 1_000) =
            (texts.status(video(before).done("a.mp4", after, "Movies/Ta7weel")) as JobRowStatus.Done).detail
        assertEquals("Done, 60% smaller", done(400))
        assertEquals("Done", done(2_000))
        assertEquals("Done", done(400, before = null))
        assertEquals("Done", done(400, before = 0))
    }

    @Test
    fun eachStateOffersWhatHelps() {
        fun first(state: JobState, error: ErrorCode? = null) =
            texts.job(video().change { copy(state = state, errorCode = error) }).actions.firstOrNull()
        assertEquals(JobAction.Cancel, first(JobState.Queued))
        assertEquals(JobAction.Cancel, first(JobState.Running))
        assertEquals(JobAction.UseMobileData, first(JobState.Waiting, ErrorCode.WaitingForWifi))
        assertEquals(JobAction.Cancel, first(JobState.Waiting, ErrorCode.TooHot))
        assertEquals(JobAction.Resume, first(JobState.Paused, ErrorCode.StoppedByPhone))
        assertEquals(JobAction.Retry, first(JobState.Failed, ErrorCode.NotEnoughSpace))
        assertEquals(
            "Another try gives the same answer",
            JobAction.Delete,
            first(JobState.Failed, ErrorCode.UnsupportedFormat)
        )
        assertEquals("The size has to change first", JobAction.Delete, first(JobState.Failed, ErrorCode.TooLarge))
        assertEquals(JobAction.Retry, first(JobState.Cancelled))
    }

    @Test
    fun whoDoesNotWantToWaitForTheNextTryDoesNotHaveTo() {
        fun after(tries: Int) = texts.job(
            video().change {
                copy(state = JobState.Waiting, errorCode = ErrorCode.ServerProblem, attempt = tries, retryAt = 1)
            }
        )
        assertEquals(listOf(JobAction.TryNow, JobAction.Pause, JobAction.Cancel), after(1).actions)
        assertEquals(JobRowStatus.Waiting("Trying again soon"), after(1).status)
        assertEquals(JobRowStatus.Waiting("No answer yet. Ta7weel keeps trying."), after(5).status)
        // It has failed before, but now there is no network to try it with.
        val offline = video().change { copy(state = JobState.Waiting, errorCode = ErrorCode.NoConnection, retryAt = 1) }
        assertEquals(listOf(JobAction.Cancel, JobAction.Pause), texts.job(offline).actions)
    }

    @Test
    fun aResultCanBeSharedOpenedAndConvertedAgain() {
        val photo = job("a", "a.heic", FileFormat.Heic, FileFormat.Jpeg, 2).done("a.jpg", 1, "Pictures/Ta7weel")
        assertEquals(
            listOf(JobAction.Share, JobAction.Open, JobAction.ConvertAgain, JobAction.Delete),
            texts.job(photo).actions
        )
        val film = video().done("a.mp4", 1, "Movies/Ta7weel")
        assertEquals(
            listOf(JobAction.Share, JobAction.Open, JobAction.ConvertAgain, JobAction.Delete),
            texts.job(film).actions
        )
        val document = job("a", "a.txt", FileFormat.Txt, FileFormat.Pdf, 2).done("a.pdf", 1, "Documents/Ta7weel")
        assertEquals(
            listOf(JobAction.Share, JobAction.Open, JobAction.ConvertAgain, JobAction.Delete),
            texts.job(document).actions
        )
        val text = job("a", "a.pdf", FileFormat.Pdf, FileFormat.Txt, 2).done("a.txt", 1, "Documents/Ta7weel")
        assertEquals(listOf(JobAction.Share, JobAction.Open, JobAction.Delete), texts.job(text).actions)
    }

    @Test
    fun theLastBatchCanBeSharedAsAWhole() {
        fun member(id: String, batch: String?, finished: Long) = job(id, id, null, FileFormat.Jpeg, 2)
            .done("$id.jpg", 1, "Pictures/Ta7weel")
            .change { copy(batchId = batch, finishedAt = finished) }
        val old = listOf(member("a", "old", 1), member("b", "old", 2))
        val new = listOf(member("c", "new", 3), member("d", "new", 4))
        val damaged = member("e", "new", 5).copy(outputs = emptyList())
            .change { copy(state = JobState.Failed, errorCode = ErrorCode.DamagedFile) }
        assertEquals(ReadyFiles("new", "2 files are ready"), texts.list(old + new + damaged).ready)
        assertEquals(listOf("c-output", "d-output"), resultsOf(old + new + damaged, "new").map { it.id })
        val running = member("f", "new", 0).change { copy(state = JobState.Running, finishedAt = null) }
        assertEquals("Not all of it is there", null, texts.list(old + new + running).ready)
        assertEquals("One file has its own button", null, texts.list(old + member("g", null, 9)).ready)
        assertEquals(null, texts.list(emptyList()).ready)
    }

    @Test
    fun whatRunsIsFirstAndWhatFinishedLastIsOnTop() {
        fun at(id: String, state: JobState, created: Long, finished: Long? = null) =
            job(id, id, null, FileFormat.Mp3, 1)
                .change { copy(state = state, createdAt = created, finishedAt = finished) }
        val list = texts.list(
            listOf(
                at("second", JobState.Queued, 3),
                at("first", JobState.Queued, 2),
                at("running", JobState.Running, 4),
                at("early", JobState.Done, 0, finished = 5),
                at("late", JobState.Failed, 0, finished = 9)
            )
        )
        assertEquals(listOf("running", "first", "second"), list.live.map { it.id })
        assertEquals(listOf("late", "early"), list.finished.map { it.id })
    }

    private fun download() = job("a", "a.mp3", null, FileFormat.Mp3, 1_000, JobKind.Download)
        .change { copy(sourceLink = "https://files.example.org/a.mp3?key=secret") }

    @Test
    fun aFileFromAPostNamesItsAuthorAndLicence() {
        fun facts(picked: PickedFile) = texts.job(
            download().change { copy(options = DownloadOptions(picked = picked).toJson()) }
        ).facts.associate { it.label to it.value.trim('\u2068', '\u2069') }
        val both = facts(PickedFile("Ann", "CC BY-SA 4.0"))
        assertEquals("Ann" to "CC BY-SA 4.0", both["Author"] to both["Licence"])
        assertEquals(setOf("Site", "Size"), facts(PickedFile()).keys)
    }

    @Test
    fun aDownloadComesFromALinkAndHasOneSize() {
        fun facts(job: JobSnapshot) = texts.job(job).facts.map { it.label }
        assertEquals("Link", texts.job(download()).source)
        assertEquals("files.example.org", texts.job(download()).facts.first().value)
        assertEquals(listOf("Site", "Size"), facts(download()))
        val done = download().done("a.mp3", 900, "Music/Ta7weel")
        assertEquals(listOf("Site", "Size", "Folder"), facts(done))
        assertEquals("Done", (texts.status(done) as JobRowStatus.Done).detail)
    }

    @Test
    fun withoutItsLinkADownloadCannotStartAgain() {
        fun retry(state: JobState, link: String?) =
            texts.job(download().change { copy(state = state, sourceLink = link) }).actions
        listOf(JobState.Failed, JobState.Cancelled).forEach { state ->
            assertEquals(listOf(JobAction.Retry, JobAction.Delete), retry(state, "https://a.example/b"))
            assertEquals(listOf(JobAction.Delete), retry(state, null))
        }
    }

    /** A download with the conversion that follows it. */
    private fun linked(
        download: JobSnapshot.() -> JobSnapshot = { this },
        conversion: JobSnapshot.() -> JobSnapshot = { this }
    ): JobSnapshot {
        val first = job("a", "a.heic", null, FileFormat.Heic, 4_000, JobKind.Download)
            .change { copy(sourceLink = "https://files.example.org/a.heic") }
        val second = job("b", "a.heic", FileFormat.Heic, FileFormat.Jpeg, 4_000).change { copy(follows = "a") }
        return first.download().copy(next = second.conversion())
    }

    private fun JobSnapshot.inState(state: JobState, error: ErrorCode? = null) =
        change { copy(state = state, errorCode = error) }

    @Test
    fun aLinkedJobIsOneEntryInTwoSteps() {
        val loading = texts.job(linked({ running(50, 1_000_000) }))
        assertEquals(listOf("a", "Link", "JPEG"), listOf(loading.id, loading.source, loading.target))
        assertEquals(JobRowStatus.Running(50, "Step 1 of 2. Less than a minute left"), loading.status)
        assertEquals(listOf("Site", "Size"), loading.facts.map { it.label })
        val converting = texts.job(linked({ inState(JobState.Done) }, { running(25, null) }))
        assertEquals(JobRowStatus.Running(25, "Step 2 of 2. Working"), converting.status)
        assertEquals(listOf(JobAction.Cancel, JobAction.Pause), converting.actions)
        val done = texts.job(linked({ inState(JobState.Done) }, { done("a.jpg", 1_000, "Pictures/Ta7weel") }))
        assertEquals(JobRowStatus.Done("Done, 75% smaller"), done.status)
        assertEquals(listOf("Site", "Original size", "New size", "Folder"), done.facts.map { it.label })
        assertEquals(listOf(JobAction.Share, JobAction.Open, JobAction.ConvertAgain, JobAction.Delete), done.actions)
        assertEquals(null, done.note)
    }

    @Test
    fun aConversionThatFailedAfterItsDownloadOffersTheOriginal() {
        val failed = linked(
            { done("a.heic", 4_000, "Pictures/Ta7weel") },
            { inState(JobState.Failed, ErrorCode.UnsupportedFormat) }
        )
        val job = texts.job(failed)
        assertTrue(job.status is JobRowStatus.Failed)
        assertEquals("The conversion did not work, so Ta7weel saved the original file.", job.note)
        assertEquals(
            "Another try gives the same answer",
            listOf(JobAction.Share, JobAction.Open, JobAction.Delete),
            job.actions
        )
        assertEquals(listOf("a.heic"), failed.results.map { it.name })
        assertEquals(listOf("a"), texts.list(listOf(failed), HistoryView(HistoryFilter.Failed)).finished.map { it.id })
    }

    @Test
    fun aFilterAndASearchShowPartOfTheHistory() {
        val all = listOf(
            linked({ inState(JobState.Done) }, { inState(JobState.Running) }),
            job("c", "إجازة.png", FileFormat.Png, FileFormat.Jpeg, 1).done("holiday.jpg", 1, "Pictures/Ta7weel"),
            download().inState(JobState.Failed, ErrorCode.LinkExpired).change { copy(id = "d") }
        )
        fun shown(view: HistoryView) = texts.list(all, view).run { (live + finished).map { it.id } }
        assertEquals(listOf("a", "c", "d"), shown(HistoryView()))
        assertEquals(listOf("a", "c"), shown(HistoryView(HistoryFilter.Conversions)))
        assertEquals(listOf("a", "d"), shown(HistoryView(HistoryFilter.Downloads)))
        assertEquals(listOf("d"), shown(HistoryView(HistoryFilter.Failed)))
        assertEquals("Another spelling", listOf("c"), shown(HistoryView(search = "اجازه")))
        assertEquals("The name of the result", listOf("c"), shown(HistoryView(search = "HOLIDAY")))
        assertEquals(emptyList<String>(), shown(HistoryView(HistoryFilter.Failed, "holiday")))
        val nothing = texts.list(all, HistoryView(search = "xyz"))
        assertEquals("The menu is about everything", true to true, nothing.canRetryAll to nothing.canClear)
        assertEquals(false to false, texts.list(emptyList()).run { canRetryAll to canClear })
    }

    @Test
    fun onlyWhatHasEndedCanBeDeleted() {
        val over = setOf(JobState.Done, JobState.Failed, JobState.Cancelled)
        JobState.entries.forEach { state ->
            val actions = texts.job(video().inState(state)).actions
            assertEquals("$state", state in over, JobAction.Delete in actions)
        }
    }

    /** Nobody may delete what a filter hides. */
    @Test
    fun aTickCountsOnlyWhileItsJobIsShown() {
        val all = listOf(
            video().done("a.mp4", 1, "Movies/Ta7weel").change { copy(id = "film") },
            download().inState(JobState.Failed, ErrorCode.LinkExpired).change { copy(id = "failed") }
        )
        fun ticked(view: HistoryView) = texts.list(all, view).copy(ticked = setOf("film", "failed", "gone")).tickedJobs
        assertEquals(setOf("film", "failed"), ticked(HistoryView()))
        assertEquals(setOf("failed"), ticked(HistoryView(HistoryFilter.Failed)))
        assertEquals(emptySet<String>(), texts.list(all).tickedJobs)
    }

    @Test
    fun sharingGivesReadAccessToExactlyTheResult() {
        val outputs = video().done("a.mp4", 1, "Movies/Ta7weel").outputs
        val single = shareIntent(outputs)
        assertEquals(Intent.ACTION_SEND to "video/mp4", single.action to single.type)
        assertEquals(Uri.parse(outputs.single().uri), single.clipData?.getItemAt(0)?.uri)
        assertTrue(single.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val two = shareIntent(outputs + outputs.map { it.copy(uri = "content://x/2") })
        assertEquals(Intent.ACTION_SEND_MULTIPLE to 2, two.action to two.clipData?.itemCount)
    }

    @Test
    fun everyPhoneSettingEndsWithAPageThatAlwaysExists() {
        PhoneSetting.entries.forEach { setting ->
            val intents = setting.intents("com.ta7weel.app", "Ta7weel")
            assertEquals(
                listOf(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Settings.ACTION_SETTINGS),
                intents.takeLast(2).map { it.action }
            )
            assertEquals("package:com.ta7weel.app", intents[intents.lastIndex - 1].dataString)
        }
        assertEquals(PhoneMaker.Xiaomi, PhoneMaker.of("Xiaomi"))
        assertEquals(PhoneMaker.Xiaomi, PhoneMaker.of("POCO"))
        assertEquals(PhoneMaker.Samsung, PhoneMaker.of("samsung"))
        assertEquals(PhoneMaker.Other, PhoneMaker.of("Google"))
    }
}
