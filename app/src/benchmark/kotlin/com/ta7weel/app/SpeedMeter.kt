package com.ta7weel.app

import android.app.Activity
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.MotionEvent
import android.view.Window
import androidx.activity.ComponentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The frames drawn while a finger moved, and shortly after. */
data class Frames(val all: Int = 0, val late: Int = 0, val worstMillis: Long = 0)

/**
 * Measures from inside of the app what the user waits for, so that a phone needs no computer for it.
 *
 * Macrobenchmark in `:benchmark` measures the same from outside. It also counts the moment that Android needs before
 * the app exists, about 50 ms.
 */
class SpeedMeter : ContentProvider() {
    override fun onCreate(): Boolean {
        (checkNotNull(context).applicationContext as Application).registerActivityLifecycleCallbacks(Watcher())
        return true
    }

    private class Watcher : Application.ActivityLifecycleCallbacks {
        private var isFirst = true

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            val now = SystemClock.uptimeMillis()
            // Android can start the app for a job long before anyone opens it.
            val isCold = isFirst && now - Process.getStartUptimeMillis() < LONGEST_START
            isFirst = false
            val since = if (isCold) Process.getStartUptimeMillis() else now
            if (activity is MainActivity) {
                if (isCold) waitForFirstFrame(activity.window, since)
                watchScrolling(activity.window)
            }
            if (activity is ShareActivity) {
                (activity as ComponentActivity).fullyDrawnReporter.addOnReportDrawnListener {
                    save(if (isCold) SHARE_COLD else SHARE_WARM, SystemClock.uptimeMillis() - since)
                }
            }
        }

        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    override fun query(uri: Uri, columns: Array<String>?, where: String?, values: Array<String>?, order: String?) =
        null as Cursor?
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, where: String?, values: Array<String>?) = 0
    override fun update(uri: Uri, content: ContentValues?, where: String?, values: Array<String>?) = 0

    companion object {
        const val COLD_START = "Cold start"
        const val SHARE_COLD = "Share sheet, app closed"
        const val SHARE_WARM = "Share sheet, app open"
        private const val LONGEST_START = 10_000
        private const val NANOS = 1_000_000L
        private const val FRAME_NANOS = 16_666_667L

        /** The list goes on moving after the finger is gone. */
        private const val FLING_MILLIS = 1_500
        private val main = Handler(Looper.getMainLooper())
        private val startTimes = MutableStateFlow(emptyMap<String, Long>())
        private val scrolled = MutableStateFlow(Frames())

        /** The last time of each kind, in milliseconds. */
        val times: StateFlow<Map<String, Long>> = startTimes.asStateFlow()
        val frames: StateFlow<Frames> = scrolled.asStateFlow()

        fun forgetFrames() {
            scrolled.value = Frames()
        }

        private fun save(what: String, millis: Long) {
            Log.i("Ta7weelSpeed", "$what: $millis ms")
            startTimes.update { it + (what to millis) }
        }

        private fun waitForFirstFrame(window: Window, since: Long) {
            val listener = object : Window.OnFrameMetricsAvailableListener {
                override fun onFrameMetricsAvailable(window: Window, metrics: FrameMetrics, lost: Int) {
                    if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) != 1L) return
                    window.removeOnFrameMetricsAvailableListener(this)
                    save(COLD_START, metrics.endMillis() - since)
                }
            }
            window.addOnFrameMetricsAvailableListener(listener, main)
        }

        private fun watchScrolling(window: Window) {
            var movedAt = 0L
            val original = window.callback
            window.callback = object : Window.Callback by original {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    if (event.actionMasked == MotionEvent.ACTION_MOVE) movedAt = event.eventTime
                    return original.dispatchTouchEvent(event)
                }
            }
            window.addOnFrameMetricsAvailableListener({ _, metrics, _ ->
                val end = metrics.endMillis()
                if (end - movedAt > FLING_MILLIS) return@addOnFrameMetricsAvailableListener
                val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
                // Phones with faster screens draw several frames side by side, and say themselves when one is late.
                val limit =
                    if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE) else FRAME_NANOS
                scrolled.update {
                    Frames(
                        it.all + 1,
                        if (total > limit) it.late + 1 else it.late,
                        maxOf(it.worstMillis, total / NANOS)
                    )
                }
            }, main)
        }

        private fun FrameMetrics.endMillis() =
            (getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) + getMetric(FrameMetrics.TOTAL_DURATION)) / NANOS
    }
}
