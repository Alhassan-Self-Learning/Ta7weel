package com.ta7weel.feature.intake

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.IntentCompat
import com.ta7weel.feature.intake.browser.PageFind

/** What another app, a picker or the paste field handed over. Nothing in it has been looked at yet. */
sealed interface Incoming {
    data class Files(val addresses: List<Uri>) : Incoming

    data class Text(val text: String) : Incoming

    /** What the browser found on a page. [title] was written by the site. */
    data class Page(val title: String?, val finds: List<PageFind>) : Incoming

    /** The other app sent neither a file nor a text. */
    data object Nothing : Incoming

    companion object {
        /** Any app can send any intent here, so whatever is not as expected counts as nothing. */
        fun from(intent: Intent): Incoming = try {
            read(intent)
        } catch (e: RuntimeException) {
            // Android throws many kinds while it unpacks what another app made up.
            Log.w("Ta7weelIntake", "An intent could not be read: ${e.javaClass.name}")
            Nothing
        }

        private fun read(intent: Intent): Incoming {
            val files = when (intent.action) {
                Intent.ACTION_SEND ->
                    listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))

                Intent.ACTION_SEND_MULTIPLE ->
                    IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                        // The list was made by another app, and can hold gaps and things that are no addresses.
                        ?.let { list -> (list as List<*>).filterIsInstance<Uri>() }
                        .orEmpty()

                Intent.ACTION_VIEW -> return intent.data?.let { Files(listOf(it)) } ?: Nothing

                else -> return Nothing
            }.ifEmpty { intent.clips { it.uri } }
            // A photo can come with a caption. The photo is what was shared.
            if (files.isNotEmpty()) return Files(files.distinct())
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: intent.clips { it.text }.firstOrNull()
            return text?.let { Text(it.toString()) } ?: Nothing
        }

        private fun <T : Any> Intent.clips(part: (ClipData.Item) -> T?): List<T> =
            clipData?.let { clip -> (0 until clip.itemCount).mapNotNull { part(clip.getItemAt(it)) } }.orEmpty()
    }
}
