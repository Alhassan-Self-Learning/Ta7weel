package com.ta7weel.feature.intake

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IncomingTest {
    private val first = Uri.parse("content://org.example/1")
    private val second = Uri.parse("content://org.example/2")

    private fun send(action: String = Intent.ACTION_SEND, change: Intent.() -> Unit) =
        Incoming.from(Intent(action).apply(change))

    @Test
    fun readsOneFileAndMany() {
        assertEquals(Incoming.Files(listOf(first)), send { putExtra(Intent.EXTRA_STREAM, first) })
        assertEquals(
            Incoming.Files(listOf(first, second)),
            send(Intent.ACTION_SEND_MULTIPLE) {
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(first, second, first))
            }
        )
        assertEquals(Incoming.Files(listOf(first)), send(Intent.ACTION_VIEW) { data = first })
    }

    @Test
    fun readsATextAndPrefersTheFileOverItsCaption() {
        assertEquals(Incoming.Text("Look"), send { putExtra(Intent.EXTRA_TEXT, "Look") })
        assertEquals(
            Incoming.Files(listOf(first)),
            send {
                putExtra(Intent.EXTRA_STREAM, first)
                putExtra(Intent.EXTRA_TEXT, "A photo")
            }
        )
    }

    @Test
    fun findsWhatIsOnlyInTheClip() {
        val files = ClipData.newRawUri(null, first).apply { addItem(ClipData.Item(second)) }
        assertEquals(Incoming.Files(listOf(first, second)), send { clipData = files })
        assertEquals(Incoming.Text("Look"), send { clipData = ClipData.newPlainText(null, "Look") })
    }

    @Test
    fun whatAnotherAppMadeUpCountsAsNothing() {
        assertEquals(Incoming.Nothing, send {})
        assertEquals(Incoming.Nothing, send("org.example.OTHER") { putExtra(Intent.EXTRA_STREAM, first) })
        assertEquals(Incoming.Nothing, send(Intent.ACTION_VIEW) {})
        assertEquals(Incoming.Nothing, send { putExtra(Intent.EXTRA_STREAM, "not an address") })
        assertEquals(Incoming.Nothing, send { putExtra(Intent.EXTRA_STREAM, Bundle()) })
        assertEquals(Incoming.Nothing, send { putExtra(Intent.EXTRA_TEXT, 5) })
        assertEquals(
            Incoming.Nothing,
            send(Intent.ACTION_SEND_MULTIPLE) { putExtra(Intent.EXTRA_STREAM, arrayListOf<Uri?>(null)) }
        )
        assertEquals(
            Incoming.Nothing,
            send(Intent.ACTION_SEND_MULTIPLE) { putStringArrayListExtra(Intent.EXTRA_STREAM, arrayListOf("a", "b")) }
        )
    }
}
