package com.ta7weel.benchmark

import android.os.Build
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Notes which code the app needs for its most used screens, so that Android compiles it when the app is installed.
 *
 * The result goes into `app/src/main/baseline-prof.txt` by hand. It needs a build with `-PrealNames`.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileMaker {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun makeProfile() {
        assumeTrue("Android can write profiles from version 13 on", Build.VERSION.SDK_INT >= 33)
        var isFull = false
        rule.collect(packageName = APP, includeInStartupProfile = true) {
            if (!isFull) fillLibrary()
            isFull = true
            killProcess()
            pressHome()
            startActivityAndWait()
            tap("Library")
            waitFor("speed 0.jpg")
            scroll(times = 3)
            tap("Activity")
            tap("Convert")
            killProcess()
            pressHome()
            shareLink()
        }
    }
}
