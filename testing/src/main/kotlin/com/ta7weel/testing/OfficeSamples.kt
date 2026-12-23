package com.ta7weel.testing

import android.content.Context
import java.io.File

/** The files made by `testing/samples/make_office.py`. [context] is the one of the tests, not of the app. */
class OfficeSamples(private val context: Context) {
    fun bytes(name: String): ByteArray = context.assets.open("$FOLDER/$name").use { it.readBytes() }

    fun copyTo(folder: File, name: String): File = File(folder, name).apply { writeBytes(bytes(name)) }

    private companion object {
        const val FOLDER = "office"
    }
}
