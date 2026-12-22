package com.ta7weel.core.settings

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * The language of the app, which can differ from the language of the phone.
 *
 * Android 13 and later keep this choice themselves and also show it in the phone's settings.
 * On Android 10 to 12 the app keeps it, and every activity has to pass its context through [wrap].
 */
object LanguageSettings {
    private const val KEY_LANGUAGE = "language"

    fun current(context: Context): AppLanguage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
        AppLanguage.fromTag(if (locales.isEmpty) null else locales[0].toLanguageTag())
    } else {
        AppLanguage.fromTag(appearancePreferences(context).getString(KEY_LANGUAGE, null))
    }

    /** Changes the language at once. Android recreates [activity], which keeps its place. */
    fun set(activity: Activity, language: AppLanguage) {
        if (language == current(activity)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                LocaleList.forLanguageTags(language.tag)
        } else {
            appearancePreferences(activity).edit().putString(KEY_LANGUAGE, language.tag).apply()
            activity.recreate()
        }
    }

    /** Call from `attachBaseContext`. Does nothing where Android applies the language itself. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val language = current(base)
        if (language == AppLanguage.System) return base
        val configuration = Configuration().apply { setLocale(Locale.forLanguageTag(language.tag)) }
        return base.createConfigurationContext(configuration)
    }
}
