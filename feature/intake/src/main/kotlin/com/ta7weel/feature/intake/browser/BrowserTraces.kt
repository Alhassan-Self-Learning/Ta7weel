package com.ta7weel.feature.intake.browser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebViewDatabase
import androidx.core.content.edit

/**
 * What pages leave on the phone: cookies and their own stores. All of it goes when the browser is closed.
 *
 * Android can end the app while the browser is open. So it is written down that there is something to remove, and the
 * next start of the app does it.
 */
internal class BrowserTraces(private val context: Context) {
    // Never backed up, like the other notes about this phone.
    private val preferences = context.getSharedPreferences("notices", Context.MODE_PRIVATE)

    private var beginnings = 0

    /** True from the first page until everything is removed. */
    val exist: Boolean get() = preferences.getBoolean(OPENED, false)

    /** Written at once, because what comes next can be the end of the app. */
    fun begin() {
        beginnings++
        preferences.edit(commit = true) { putBoolean(OPENED, true) }
    }

    /** Only on the main thread. */
    fun remove() {
        if (!exist) return
        val before = beginnings
        WebStorage.getInstance().deleteAllData()
        WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            // Somebody can have opened the browser again in the meantime.
            if (before == beginnings) preferences.edit { putBoolean(OPENED, false) }
        }
    }

    private companion object {
        const val OPENED = "browser_was_open"
    }
}
