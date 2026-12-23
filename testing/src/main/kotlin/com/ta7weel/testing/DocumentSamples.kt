package com.ta7weel.testing

import android.content.Context
import java.io.File

/** The files made by `testing/samples/make_documents.py`. [context] is the one of the tests, not of the app. */
class DocumentSamples(private val context: Context) {
    fun bytes(name: String): ByteArray = context.assets.open("$FOLDER/$name").use { it.readBytes() }

    fun text(name: String): String = bytes(name).decodeToString()

    fun copyTo(folder: File, name: String): File = File(folder, name).apply { writeBytes(bytes(name)) }

    companion object {
        private const val FOLDER = "documents"
        const val PASSWORD = "open-me"
        const val OWNER_PASSWORD = "owner-only"

        /** Each page of a sample has one of these, and no other page has it. */
        val WORDS = listOf("apple", "banana", "cherry", "date", "elder")
    }
}
