package com.ta7weel.feature.activity

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ta7weel.core.designsystem.component.Fact
import com.ta7weel.core.designsystem.component.JobRowStatus
import com.ta7weel.core.designsystem.format.rememberValueFormatter

/** Made-up jobs that show the design. Stage 3 replaces them with the real queue. */
object ActivitySamples {
    @Composable
    fun ready(): ActivityUiState.Ready {
        val format = rememberValueFormatter()
        val link = stringResource(R.string.activity_sample_link)

        @Composable
        fun facts(before: Long, after: Long?, folder: String) = listOfNotNull(
            Fact(stringResource(R.string.activity_fact_original), format.fileSize(before)),
            after?.let { Fact(stringResource(R.string.activity_fact_result), format.fileSize(it)) },
            Fact(stringResource(R.string.activity_fact_folder), folder)
        )
        return ActivityUiState.Ready(
            live = listOf(
                JobUi(
                    id = "lecture",
                    title = stringResource(R.string.activity_sample_lecture),
                    source = "MKV",
                    target = "MP4",
                    status = JobRowStatus.Running(62, stringResource(R.string.activity_sample_time_left)),
                    action = JobAction.Cancel,
                    facts = facts(734_000_000, null, "Movies/Ta7weel")
                ),
                JobUi(
                    id = "episode",
                    title = "episode-12.mp3",
                    source = link,
                    target = "MP3",
                    status = JobRowStatus.Waiting(stringResource(R.string.activity_waiting_wifi)),
                    action = JobAction.UseMobileData,
                    facts = facts(48_300_000, null, "Music/Ta7weel")
                )
            ),
            finished = listOf(
                JobUi(
                    id = "photos",
                    title = "IMG_2041.HEIC",
                    source = "HEIC",
                    target = "JPEG",
                    status = JobRowStatus.Done(
                        stringResource(R.string.activity_done_smaller, format.percent(61))
                    ),
                    action = JobAction.Share,
                    facts = facts(4_700_000, 1_840_000, "Pictures/Ta7weel")
                ),
                JobUi(
                    id = "scan",
                    title = "scan-0007.tiff",
                    source = "TIFF",
                    target = "PDF",
                    status = JobRowStatus.Failed(stringResource(R.string.activity_failed_damaged)),
                    action = JobAction.Retry,
                    facts = facts(22_100_000, null, "Download/Ta7weel")
                ),
                JobUi(
                    id = "voice",
                    title = stringResource(R.string.activity_sample_voice),
                    source = "OGG",
                    target = "MP3",
                    status = JobRowStatus.Done(stringResource(R.string.activity_done)),
                    action = JobAction.Share,
                    facts = facts(610_000, 930_000, "Music/Ta7weel")
                )
            )
        )
    }
}
