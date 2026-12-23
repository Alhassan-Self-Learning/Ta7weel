package com.ta7weel.engine.office.pages

import android.content.Context
import android.content.res.AssetManager
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** The folder of LibreOffice in the private files of the app: lists of its parts, fonts and its settings. */
internal class LibreOfficeFolder(private val context: Context) {
    val files = File(context.noBackupFilesDir, "libreoffice")
    val temporary = File(context.cacheDir, "libreoffice")
    private val marker = File(files, "version")

    /** Copies what LibreOffice cannot read from inside the APK. That happens once after each update of the app. */
    fun prepare() {
        temporary.deleteRecursively()
        val version = "${context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime}"
        if (!marker.isFile || marker.readText() != version) {
            files.deleteRecursively()
            copy(context.assets, UNPACKED, files)
            val fonts = File(files, "etc/fonts/fonts.conf")
            fonts.writeText(fonts.readText().replace("@FOLDER@", files.path))
            marker.writeText(version)
        }
        // No document may leave a setting behind for the next one.
        File(files, "user").listFiles().orEmpty().filter { it.name != "fonts" }.forEach { it.deleteRecursively() }
        if (!temporary.isDirectory && !temporary.mkdirs()) throw IOException("There is no room to work")
    }

    private fun copy(assets: AssetManager, from: String, to: File) {
        val children = assets.list(from).orEmpty()
        if (children.isNotEmpty()) {
            if (!to.isDirectory && !to.mkdirs()) throw IOException("There is no room to work")
            children.forEach { copy(assets, "$from/$it", File(to, it)) }
        } else {
            try {
                assets.open(from).use { input -> to.outputStream().use(input::copyTo) }
            } catch (e: FileNotFoundException) {
                throw IOException("A part of LibreOffice is missing", e)
            }
        }
    }

    private companion object {
        const val UNPACKED = "unpack"
    }
}
