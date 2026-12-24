package com.ta7weel.engine.office.pages

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.AssetManager
import android.net.Uri
import com.ta7weel.core.files.FileProblem
import com.ta7weel.core.model.ErrorCode
import java.io.File
import java.util.TimeZone
import org.libreoffice.kit.LibreOfficeKit
import org.libreoffice.kit.Office

/**
 * The library itself. It lives in [OfficePageService] only, because it can crash, needs a lot of memory and can be
 * started once in the life of a process.
 */
internal class LibreOffice private constructor(private val office: Office) {
    @Volatile
    private var openUrl = ""

    @Volatile
    private var isLocked = false

    fun makePdf(input: File, output: File) {
        val url = Uri.fromFile(input).toString()
        openUrl = url
        isLocked = false
        val document = office.load(url) ?: throw if (isLocked) {
            FileProblem(ErrorCode.PasswordNeeded, "The file is locked")
        } else {
            FileProblem(ErrorCode.DamagedFile, "LibreOffice does not open it: ${office.error.replace(url, "it")}")
        }
        // The answer of saveAs says little, so the file itself is the proof.
        document.saveAs(Uri.fromFile(output).toString(), "pdf", PDF_OPTIONS)
        val start = ByteArray(PDF.length)
        val read = if (output.isFile) output.inputStream().use { it.read(start) } else -1
        if (read != start.size || start.decodeToString() != PDF) {
            throw FileProblem(ErrorCode.Unknown, "LibreOffice wrote no PDF")
        }
    }

    private fun onSignal(signal: Int) {
        if (signal == Office.SIGNAL_PASSWORD || signal == Office.SIGNAL_PASSWORD_TO_CHANGE) {
            // A document that may be read but not changed goes on without its password.
            if (signal == Office.SIGNAL_PASSWORD) isLocked = true
            office.setDocumentPassword(openUrl, null)
        }
    }

    companion object {
        private const val PDF = "%PDF-"

        /** Headings become bookmarks. Comments stay out, because their marks cover the text beside them. */
        private const val PDF_OPTIONS =
            """{"ExportBookmarks":{"type":"boolean","value":"true"},"ExportNotes":{"type":"boolean","value":"false"}}"""
        private const val MAIN_LIBRARY = "lo-native-code"

        /** The other libraries that the main one needs, each after those that it needs itself. */
        private val libraries = listOf(
            "nspr4", "plds4", "plc4", "nssutil3", "freebl3", "sqlite3", "softokn3", "nss3", "nssckbi", "nssdbm3",
            "smime3", "ssl3", "c++_shared", MAIN_LIBRARY
        )

        /** LibreOffice keeps using them from its own code, so they must not be cleaned up. */
        @SuppressLint("StaticFieldLeak")
        private var assets: AssetManager? = null

        /** The library is made for the processors of new phones, and an old one gets the app without it. */
        fun isIn(context: Context): Boolean =
            (context.classLoader as? dalvik.system.BaseDexClassLoader)?.findLibrary(MAIN_LIBRARY) != null

        /** Takes a second or more. Works once in a process. */
        @SuppressLint("UnsafeDynamicallyLoadedCode")
        fun start(context: Context, folder: LibreOfficeFolder): LibreOffice {
            check(assets == null) { "LibreOffice runs already" }
            libraries.forEach(System::loadLibrary)
            assets = context.assets
            LibreOfficeKit.putenv("TZ=${TimeZone.getDefault().id}")
            check(
                LibreOfficeKit.initializeNative(
                    folder.files.path,
                    folder.temporary.path,
                    context.packageResourcePath,
                    context.assets
                )
            ) { "LibreOffice does not start" }
            lateinit var result: LibreOffice
            val office = Office(checkNotNull(LibreOfficeKit.getLibreOfficeKitHandle())) { result.onSignal(it) }
            result = LibreOffice(office)
            office.setOptionalFeatures(Office.ASKS_FOR_PASSWORDS)
            return result
        }
    }
}
