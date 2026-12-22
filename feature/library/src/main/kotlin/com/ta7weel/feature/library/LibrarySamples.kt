package com.ta7weel.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ta7weel.core.designsystem.component.Fact
import com.ta7weel.core.designsystem.component.FileKind
import com.ta7weel.core.designsystem.format.rememberValueFormatter

/** Made-up files that show the design. Stage 11 replaces them with the user's own. */
object LibrarySamples {
    @Composable
    fun ready(): LibraryUiState.Ready {
        val format = rememberValueFormatter()

        @Composable
        fun file(
            id: String,
            name: String,
            source: String,
            target: String,
            kind: FileKind,
            bytes: Long,
            folder: String,
            seconds: Long? = null,
            missing: Boolean = false
        ): FileUi {
            val size = format.fileSize(bytes)
            val length = seconds?.let(format::duration)
            return FileUi(
                id = id,
                name = name,
                source = source,
                format = target,
                detail = if (length == null) size else stringResource(R.string.library_size_length, size, length),
                kind = kind,
                facts = listOfNotNull(
                    Fact(stringResource(R.string.library_fact_size), size),
                    length?.let { Fact(stringResource(R.string.library_fact_length), it) },
                    Fact(stringResource(R.string.library_fact_folder), folder)
                ),
                missing = missing
            )
        }

        return LibraryUiState.Ready(
            listOf(
                FileGroup(
                    stringResource(R.string.library_today),
                    listOf(
                        file(
                            "photo",
                            "IMG_2041.jpg",
                            "HEIC",
                            "JPEG",
                            FileKind.Image,
                            1_840_000,
                            "Pictures/Ta7weel"
                        ),
                        file(
                            "contract",
                            stringResource(R.string.library_sample_contract),
                            "JPEG",
                            "PDF",
                            FileKind.Document,
                            412_000,
                            "Download/Ta7weel"
                        ),
                        file(
                            "voice",
                            stringResource(R.string.library_sample_voice),
                            "OGG",
                            "MP3",
                            FileKind.Audio,
                            930_000,
                            "Music/Ta7weel",
                            seconds = 47
                        ),
                        file(
                            "trip",
                            "trip-to-nizwa.mp4",
                            "MOV",
                            "MP4",
                            FileKind.Video,
                            38_600_000,
                            "Movies/Ta7weel",
                            seconds = 185
                        )
                    )
                ),
                FileGroup(
                    stringResource(R.string.library_this_week),
                    listOf(
                        file("logo", "logo.webp", "PNG", "WebP", FileKind.Image, 64_000, "Pictures/Ta7weel"),
                        file(
                            "clip",
                            "clip.gif",
                            "MP4",
                            "GIF",
                            FileKind.Image,
                            5_200_000,
                            "Pictures/Ta7weel",
                            missing = true
                        )
                    )
                )
            )
        )
    }
}
