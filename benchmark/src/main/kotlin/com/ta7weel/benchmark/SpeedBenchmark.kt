package com.ta7weel.benchmark

import android.content.ComponentName
import android.content.Intent
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The goals of the blueprint for what the user waits for: the start, the share sheet and the library.
 *
 * On an emulator the numbers only show whether a change made something slower. A phone decides whether a goal is met.
 */
@RunWith(AndroidJUnit4::class)
class SpeedBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    /** As on a phone that has just installed the app, without the profile. */
    @Test
    fun coldStartWithoutProfile() = coldStart(CompilationMode.None())

    @Test
    fun coldStart() = coldStart(CompilationMode.Partial(BaselineProfileMode.Require))

    private fun coldStart(mode: CompilationMode) = rule.measureRepeated(
        packageName = APP,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = mode,
        startupMode = StartupMode.COLD,
        iterations = STARTS,
        setupBlock = { pressHome() }
    ) {
        startActivityAndWait()
        waitFor("Convert")
    }

    @Test
    fun shareSheetWhileTheAppIsClosed() = shareSheet(StartupMode.COLD)

    @Test
    fun shareSheetWhileTheAppIsOpen() = shareSheet(StartupMode.WARM)

    /** The time until the sheet is up is the "full display", because the app says so itself. */
    private fun shareSheet(mode: StartupMode) = rule.measureRepeated(
        packageName = APP,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
        startupMode = mode,
        iterations = STARTS,
        setupBlock = { pressHome() }
    ) {
        startActivityAndWait(
            Intent(Intent.ACTION_SEND)
                .setComponent(ComponentName(APP, "com.ta7weel.app.ShareActivity"))
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "https://youtu.be/aaaaaaaaaaa")
        )
        waitFor("Close")
    }

    @Test
    fun libraryWithFiveThousandFiles() {
        var isFull = false
        rule.measureRepeated(
            packageName = APP,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
            iterations = SCROLLS,
            setupBlock = {
                if (!isFull) fillLibrary()
                isFull = true
                killProcess()
                startActivityAndWait()
                tap("Library")
                waitFor("speed 0.jpg")
            }
        ) {
            scroll(times = 8)
        }
    }

    /** A list of nothing but words. What is late here is the device, and not the pictures of the library. */
    @Test
    fun aListOfWords() = rule.measureRepeated(
        packageName = APP,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
        iterations = SCROLLS,
        setupBlock = {
            killProcess()
            startActivityAndWait()
            tap("Settings")
            scroll(times = 2)
            tap("Licenses")
            waitFor("Work by others")
        }
    ) {
        scroll(times = 8)
    }

    private companion object {
        const val STARTS = 10
        const val SCROLLS = 5
    }
}
