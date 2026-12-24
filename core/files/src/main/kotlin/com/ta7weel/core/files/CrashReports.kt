package com.ta7weel.core.files

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

/** [text] is exactly what the user sees and may share. */
data class CrashReport(val text: String, val savedAt: Long)

/**
 * Keeps a report of the last crash in the private folder of the app. Nothing sends it anywhere.
 *
 * It says where in the code the app stopped, and on which phone. What an exception says about itself is left out,
 * because that can hold the name of a file, a link or a piece of a document.
 */
class CrashReports(private val context: Context) {
    private val file = File(context.filesDir, "crash-report.txt")

    /** Exists from the moment the user was asked about the report until the next crash. */
    private val asked = File(context.filesDir, "crash-report.asked")

    /** From now on, a crash of this process leaves a report. Android still ends the app as it always does. */
    fun install() {
        val current = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(Keeper(this, if (current is Keeper) current.next else current))
    }

    fun exists(): Boolean = file.isFile

    fun read(): CrashReport? = if (exists()) CrashReport(file.readText(), file.lastModified()) else null

    /** True once for each report. */
    fun shouldAsk(): Boolean = exists() && asked.createNewFile()

    fun delete() {
        file.delete()
        asked.delete()
    }

    internal fun save(problem: Throwable) {
        file.writeText(describe(problem))
        asked.delete()
    }

    private fun describe(problem: Throwable) = buildString {
        @Suppress("DEPRECATION") // The new name needs Android 13.
        val app = context.packageManager.getPackageInfo(context.packageName, 0)
        appendLine("Ta7weel ${app.versionName} (${app.longVersionCode}), ${context.packageName}")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS.first()}")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine(Instant.now().truncatedTo(ChronoUnit.SECONDS))
        appendLine()
        // The form of Java, because the tools that give the code its real names back read only that.
        generateSequence(problem) { it.cause }.take(MOST_CAUSES).forEachIndexed { index, cause ->
            appendLine(if (index == 0) cause.javaClass.name else "Caused by: ${cause.javaClass.name}")
            val steps = cause.stackTrace
            steps.take(MOST_STEPS).forEach { appendLine("\tat $it") }
            if (steps.size > MOST_STEPS) appendLine("\t... ${steps.size - MOST_STEPS} more")
        }
    }

    private class Keeper(private val reports: CrashReports, val next: Thread.UncaughtExceptionHandler?) :
        Thread.UncaughtExceptionHandler {
        @Suppress("TooGenericExceptionCaught") // Whatever goes wrong here must not hide the crash itself.
        override fun uncaughtException(thread: Thread, problem: Throwable) {
            try {
                reports.save(problem)
            } catch (e: Throwable) {
                Log.w("Ta7weelCrash", "No report could be saved: ${e.javaClass.name}")
            }
            next?.uncaughtException(thread, problem)
        }
    }

    private companion object {
        /** Exceptions can name each other as their cause. */
        const val MOST_CAUSES = 8

        /** Enough for every real path. Code that calls itself without an end has a thousand. */
        const val MOST_STEPS = 120
    }
}
