package com.ta7weel.core.settings

enum class ThemeMode { System, Light, Dark }

/** [tag] is empty when the app follows the language of the phone. */
enum class AppLanguage(val tag: String) {
    System(""),
    English("en"),
    Arabic("ar")
    ;

    companion object {
        /** Matches on the language alone, so `ar-OM` is Arabic too. */
        fun fromTag(tag: String?): AppLanguage {
            val language = tag.orEmpty().substringBefore('-')
            return entries.find { it.tag == language } ?: System
        }
    }
}

data class Appearance(val theme: ThemeMode = ThemeMode.System, val wallpaperColors: Boolean = false)
