package com.ta7weel.feature.intake

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageAndVideo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** Android's own pickers. They need no permission, and Ta7weel sees only what the user chose. */
class FilePickers(val chooseFiles: () -> Unit, val choosePhotos: () -> Unit)

/** [onMissing] is called on a phone without a picker. Closing a picker without choosing calls nothing. */
@Composable
fun rememberFilePickers(onPicked: (Incoming) -> Unit, onMissing: () -> Unit): FilePickers {
    val picked by rememberUpdatedState(onPicked)
    val missing by rememberUpdatedState(onMissing)
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) {
        if (it.isNotEmpty()) picked(Incoming.Files(it.distinct()))
    }
    val photos = rememberLauncherForActivityResult(PickMultipleVisualMedia()) {
        if (it.isNotEmpty()) picked(Incoming.Files(it.distinct()))
    }
    return remember(files, photos) {
        fun open(launch: () -> Unit) = try {
            launch()
        } catch (_: ActivityNotFoundException) {
            missing()
        }
        FilePickers(
            chooseFiles = { open { files.launch(usableTypes.toTypedArray()) } },
            choosePhotos = { open { photos.launch(PickVisualMediaRequest(ImageAndVideo)) } }
        )
    }
}
