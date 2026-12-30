package com.ta7weel.feature.activity

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import com.ta7weel.core.database.JobEntity
import com.ta7weel.core.designsystem.theme.Ta7weelTheme
import com.ta7weel.core.jobs.JobSnapshot
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import com.ta7weel.core.model.ResultNote
import com.ta7weel.engine.api.DownloadOptions
import com.ta7weel.engine.api.PickedFile
import com.ta7weel.testing.SampleJobs
import com.ta7weel.testing.SampleJobs.Companion.change
import com.ta7weel.testing.SampleJobs.Companion.done
import com.ta7weel.testing.SampleJobs.Companion.job
import com.ta7weel.testing.SampleJobs.Companion.running
import com.ta7weel.testing.ScreenVariant
import com.ta7weel.testing.VariantRule
import com.ta7weel.testing.assertAccessible
import com.ta7weel.testing.assertLooksLike
import com.ta7weel.testing.assertScreenLooksLike
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** Draws the screen in each of its states and variants, and checks that each one is accessible. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ActivityScreenshotTest(private val case: Case, private val variant: ScreenVariant) {
    enum class Case(
        val fileName: String,
        val content: @Composable () -> Unit,
        /** Menus and dialogs are windows of their own. */
        val hasWindow: Boolean = false
    ) {
        Ready("activity", { Screen(rememberSamples()) }),
        Offline("activity_offline", { Screen(rememberSamples(), ActivityNotice.Offline) }),
        Notices("activity_notices", {
            Screen(rememberSamples(), ActivityNotice.AskForNotifications, ActivityNotice.StoppedByPhone)
        }),
        OtherStates("activity_other_states", { Screen(rememberJobTexts().list(otherStates)) }),
        Batch("activity_batch", { Screen(rememberJobTexts().list(batch)) }),
        Empty("activity_empty", { Screen(ActivityUiState.Ready(emptyList(), emptyList())) }),
        Loading("activity_loading", { Screen(ActivityUiState.Loading) }),
        Failed("activity_error", { Screen(ActivityUiState.Failed) }),
        Linked("activity_linked", { Screen(rememberJobTexts().list(linked)) }),
        Filtered("activity_filtered", { Screen(rememberSamples(HistoryView(HistoryFilter.Failed))) }),
        Search("activity_search", { Screen(rememberSamples(HistoryView(search = "epi"))) }),
        NotFound("activity_not_found", { Screen(rememberSamples(HistoryView(search = "xyz"))) }),
        Menu("activity_menu", { Screen(rememberSamples()) }, hasWindow = true),
        Clear("activity_clear", { ClearHistoryDialog({}, {}) }, hasWindow = true),
        Choosing("activity_choosing", { Screen(rememberSamples().copy(ticked = setOf("photos", "scan"))) }),
        Delete("activity_delete", { DeleteJobsDialog(3, {}, {}) }, hasWindow = true),
        OriginalOnly("job_original_only", { Detail("original", linked) }),
        Running("job_running", { Detail("lecture") }),
        Finished("job_finished", { Detail("photos") }),
        Stopped("job_stopped", { Detail("stopped", otherStates) }),
        OtherFolder("job_other_folder", { Detail("folder", otherStates) }),
        OtherCodec("job_other_codec", { Detail("codec", listOf(otherCodec)) }),
        Downloads("activity_downloads", { Screen(rememberJobTexts().list(downloads)) }),
        FromAPost("job_from_post", { Detail("post", listOf(fromAPost)) }),
        Restarted("job_restarted", { Detail("restarted", downloads) }),
        HelpXiaomi("help_xiaomi", { Help(PhoneMaker.Xiaomi, offerStrongest = true) }),
        HelpSamsung("help_samsung", { Help(PhoneMaker.Samsung) }),
        HelpOther("help_other", { Help(PhoneMaker.Other) })
    }

    @get:Rule(order = 0)
    val setUp = VariantRule(variant)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun looksRightAndIsAccessible() {
        compose.setContent { Ta7weelTheme { Surface { case.content() } } }
        val name = "${case.fileName}_${variant.suffix}"
        if (case == Case.Menu) {
            val more = compose.onNodeWithContentDescription(if (variant.isRtl) "خيارات أخرى" else "More options")
            // Without a touch, which would leave its ripple in the picture.
            more.performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }
        if (case.hasWindow) compose.assertScreenLooksLike(name) else compose.assertLooksLike(name)
        compose.assertAccessible()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun parameters() = Case.entries.flatMap { case -> ScreenVariant.entries.map { arrayOf(case, it) } }
    }
}

private val otherStates = listOf(
    job("queued", "holiday.mov", FileFormat.Mov, FileFormat.Mp4, 1_200_000_000)
        .change { copy(state = JobState.Queued) },
    job("verifying", "talk.wav", FileFormat.Wav, FileFormat.Mp3, 90_000_000)
        .change { copy(state = JobState.Verifying) },
    job("hot", "concert.mkv", FileFormat.Mkv, FileFormat.WebM, 2_000_000_000)
        .change { copy(state = JobState.Waiting, errorCode = ErrorCode.TooHot) },
    job("stopped", "interview.avi", FileFormat.Avi, FileFormat.Mp4, 3_000_000_000)
        .running(percent = 40, speed = null)
        .change { copy(state = JobState.Paused, errorCode = ErrorCode.StoppedByPhone) },
    job("paused", "podcast.flac", FileFormat.Flac, FileFormat.Opus, 210_000_000)
        .running(percent = 25, speed = null)
        .change { copy(state = JobState.Paused) },
    job("cancelled", "draft.bmp", FileFormat.Bmp, FileFormat.Png, 8_000_000)
        .change { copy(state = JobState.Cancelled) },
    job("folder", "plan.png", FileFormat.Png, FileFormat.WebP, 5_000_000)
        .done("plan.webp", 1_000_000, "Pictures/Ta7weel")
        .run { copy(outputs = outputs.map { it.copy(folderProblem = FolderProblem.AccessLost) }) }
)

private val otherCodec = job("codec", "VID_2041.MOV", FileFormat.Mov, FileFormat.Mp4, 412_000_000)
    .done("VID_2041.mp4", 96_000_000, "Movies/Ta7weel")
    .run { copy(outputs = outputs.map { it.copy(note = ResultNote.SavedAsH264) }) }

private fun download(id: String, name: String, size: Long, change: JobEntity.() -> JobEntity) =
    job(id, name, null, checkNotNull(FileFormat.fromName(name)), size, JobKind.Download)
        .change { copy(sourceLink = "https://files.example.org/$name") }
        .change(change)

private val downloads = listOf(
    download("restarted", "lecture-07.mp4", 734_000_000) { copy(restarted = true) }
        .running(percent = 31, speed = 9_000_000),
    download("offline", "interview.mp3", 52_000_000) {
        copy(state = JobState.Waiting, errorCode = ErrorCode.NoConnection)
    },
    download("again", "trailer.mp4", 64_000_000) {
        copy(state = JobState.Waiting, errorCode = ErrorCode.ServerProblem, attempt = 6, retryAt = createdAt)
    },
    download("busy", "archive.pdf", 90_000_000) { this }
        .running(percent = 64, speed = null)
        .change { copy(state = JobState.Paused, errorCode = ErrorCode.ServerProblem) },
    download("expired", "song.flac", 31_000_000) {
        copy(state = JobState.Failed, errorCode = ErrorCode.LinkExpired)
    },
    download("sign-in", "contract.pdf", 1_000_000) {
        copy(state = JobState.Failed, errorCode = ErrorCode.SignInNeeded)
    },
    download("stream", "concert.mp4", 1_000_000) {
        copy(state = JobState.Failed, errorCode = ErrorCode.ProtectedStream)
    },
    download("done", "photo.jpg", 3_400_000) { this }.done("photo.jpg", 3_400_000, "Pictures/Ta7weel")
)

private fun linked(id: String, name: String, download: JobSnapshot.() -> JobSnapshot, next: JobSnapshot): JobSnapshot =
    download(id, name, 4_700_000) { this }.download().copy(next = next.change { copy(follows = id) })

private fun photo(id: String, name: String) = job("$id-next", name, FileFormat.Heic, FileFormat.Jpeg, 4_700_000)

private val linked = listOf(
    linked("loading", "beach.heic", { running(percent = 40, speed = 200_000) }, photo("loading", "beach.heic")),
    linked(
        "converting",
        "market.heic",
        { change { copy(state = JobState.Done) } },
        photo("converting", "market.heic").running(percent = 70, speed = null)
    ),
    linked(
        "converted",
        "fort.heic",
        { change { copy(state = JobState.Done) } },
        photo("converted", "fort.heic").done("fort.jpg", 1_840_000, "Pictures/Ta7weel")
    ),
    linked(
        "original",
        "wadi.heic",
        { done("wadi.heic", 4_700_000, "Pictures/Ta7weel") },
        photo("original", "wadi.heic").change { copy(state = JobState.Failed, errorCode = ErrorCode.DamagedFile) }
    )
)

private val fromAPost = download("post", "Nizwa Fort.jpg", 5_400_000) {
    copy(
        sourceLink = "https://upload.wikimedia.org/a.jpg",
        options = DownloadOptions(picked = PickedFile("Salma Al-Harthy", "CC BY-SA 4.0")).toJson()
    )
}.done("Nizwa Fort.jpg", 5_400_000, "Pictures/Ta7weel")

private val batch = List(3) {
    job("photo-$it", "IMG_204$it.HEIC", FileFormat.Heic, FileFormat.Jpeg, 4_700_000)
        .done("IMG_204$it.jpg", 1_840_000, "Pictures/Ta7weel")
        .change { copy(batchId = "batch", finishedAt = 3L - it) }
}

@Composable
private fun rememberSamples(view: HistoryView = HistoryView()) = rememberJobTexts().list(
    SampleJobs(arabic = LocalConfiguration.current.locales[0].language == "ar").all,
    view
)

@Composable
private fun Screen(state: ActivityUiState, vararg notices: ActivityNotice) = ActivityScreen(
    state,
    notices.toList(),
    NoticeActions(),
    onJob = {},
    onAction = { _, _ -> },
    onChooseFiles = {},
    onRetry = {}
)

@Composable
private fun Detail(id: String, jobs: List<JobSnapshot>? = null) {
    val state = jobs?.let { rememberJobTexts().list(it) } ?: rememberSamples()
    JobDetailScreen(checkNotNull(state.job(id)), onBack = {}, onAction = {})
}

@Composable
private fun Help(maker: PhoneMaker, offerStrongest: Boolean = false) =
    BackgroundHelpScreen(maker, offerStrongest, onBack = {}, onOpen = {})
