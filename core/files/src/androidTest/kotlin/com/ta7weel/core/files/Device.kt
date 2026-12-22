package com.ta7weel.core.files

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal val context: Context get() = ApplicationProvider.getApplicationContext()

/** Runs a command the way `adb shell` does. The shell counts as another app. */
internal fun shell(command: String): String {
    val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
    return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes().decodeToString() }
}

/** What an app sees that has no special rights: no pending files. */
internal fun visibleFiles(folder: String): Map<String, Uri> = buildMap {
    val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val columns = arrayOf(MediaColumns._ID, MediaColumns.DISPLAY_NAME)
    context.contentResolver.query(files, columns, "${MediaColumns.RELATIVE_PATH} = ?", arrayOf(folder), null)?.use {
        while (it.moveToNext()) put(it.getString(1), ContentUris.withAppendedId(files, it.getLong(0)))
    }
}

/** What is really on the storage, hidden files included. */
internal fun filesOnDisk(folder: String): List<String> =
    shell("ls -A /storage/emulated/0/$folder").lines().filter { it.isNotBlank() }

internal fun deleteEverything(folder: String) {
    visibleFiles(folder).values.forEach { context.contentResolver.delete(it, null, null) }
}

internal fun finishedFile(content: ByteArray): File =
    File.createTempFile("finished", null, context.cacheDir).apply { writeBytes(content) }
