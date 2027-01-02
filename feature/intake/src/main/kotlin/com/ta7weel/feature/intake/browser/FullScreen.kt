package com.ta7weel.feature.intake.browser

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * A video over the whole screen, above the rest of the app. The page makes the picture, and this only gives it the
 * room. It moves to the new activity when the phone is turned.
 */
internal class FullScreen(private val onChanged: (isOn: Boolean) -> Unit) {
    private class Shown(val video: View, val callback: WebChromeClient.CustomViewCallback, var isUpright: Boolean)

    private var shown: Shown? = null
    private var activity: Activity? = null

    fun show(video: View, callback: WebChromeClient.CustomViewCallback) {
        end()
        video.setBackgroundColor(Color.BLACK)
        shown = Shown(video, callback, isUpright = true)
        place()
        onChanged(true)
    }

    /** Most videos are wider than the phone, and then the screen turns with them. */
    fun turn(isUpright: Boolean) {
        shown?.isUpright = isUpright
        place()
    }

    fun attach(to: Activity) {
        activity = to
        place()
    }

    /** With [isTurning], a new activity takes over in a moment. */
    fun detach(from: Activity, isTurning: Boolean) {
        if (activity != from) return
        if (!isTurning) end()
        shown?.let(::remove)
        activity = null
    }

    /** Also called when the page has ended it by itself. */
    fun end() {
        val before = shown ?: return
        shown = null
        remove(before)
        activity?.run {
            bars(this).show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        before.callback.onCustomViewHidden()
        onChanged(false)
    }

    private fun place() {
        val now = shown ?: return
        val to = activity ?: return
        if (now.video.rootView != to.window.decorView) {
            remove(now)
            (to.window.decorView as ViewGroup).addView(
                now.video,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        }
        bars(to).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        if (!now.isUpright) to.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun remove(from: Shown) = (from.video.parent as? ViewGroup)?.removeView(from.video) ?: Unit

    private fun bars(of: Activity) = WindowCompat.getInsetsController(of.window, of.window.decorView)
}
