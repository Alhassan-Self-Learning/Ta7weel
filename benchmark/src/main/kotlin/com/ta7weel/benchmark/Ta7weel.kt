package com.ta7weel.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until

internal const val APP = "com.ta7weel.app.benchmark"

private const val PATIENCE = 20_000L

/** The words are English, because the emulators are. */
internal fun MacrobenchmarkScope.tap(text: String) {
    // A button that is only a picture has its name as a description.
    val found = device.wait(Until.findObject(By.text(text)), PATIENCE / 5) ?: device.findObject(By.desc(text))
    checkNotNull(found) { "$text is not on the screen" }.click()
    device.waitForIdle()
}

internal fun MacrobenchmarkScope.waitFor(text: String) =
    check(device.wait(Until.hasObject(By.text(text)), PATIENCE)) { "$text is not on the screen" }

/** Up and down through the list that is open. */
internal fun MacrobenchmarkScope.scroll(times: Int) {
    repeat(times) { round ->
        val list = checkNotNull(device.wait(Until.findObject(By.scrollable(true)), PATIENCE)) { "Nothing scrolls" }
        // Not from the edge, where a swipe means "back".
        list.setGestureMargin(device.displayWidth / 5)
        list.fling(if (round % 4 == 3) Direction.UP else Direction.DOWN)
        device.waitForIdle()
    }
}

/** What another app does when the user shares a link. This one gets the hand-off, which needs no network. */
internal fun MacrobenchmarkScope.shareLink() {
    device.executeShellCommand(
        "am start -W -a android.intent.action.SEND -t text/plain -n $APP/com.ta7weel.app.ShareActivity " +
            "--es android.intent.extra.TEXT https://youtu.be/aaaaaaaaaaa"
    )
    waitFor("Close")
}

/** The build that is measured fills its library by itself. */
internal fun MacrobenchmarkScope.fillLibrary() {
    device.executeShellCommand("logcat -c")
    device.executeShellCommand("am start -W -n $APP/com.ta7weel.app.SpeedTestActivity --es do fill")
    val end = System.currentTimeMillis() + 10 * PATIENCE
    while ("The library is full" !in device.executeShellCommand("logcat -d -s Ta7weelSpeed")) {
        check(System.currentTimeMillis() < end) { "The library was not filled" }
        Thread.sleep(500)
    }
}
