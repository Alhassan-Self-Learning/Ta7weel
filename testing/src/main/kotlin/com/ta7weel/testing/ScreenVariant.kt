package com.ta7weel.testing

import org.junit.rules.ExternalResource
import org.robolectric.RuntimeEnvironment

/** Every combination a screen is checked in: both languages, both themes, and text at twice the size. */
enum class ScreenVariant(val language: String, val dark: Boolean, val fontScale: Float) {
    English("en", dark = false, fontScale = 1f),
    EnglishDark("en", dark = true, fontScale = 1f),
    EnglishLargeText("en", dark = false, fontScale = 2f),
    Arabic("ar", dark = false, fontScale = 1f),
    ArabicDark("ar", dark = true, fontScale = 1f),
    ArabicLargeText("ar", dark = false, fontScale = 2f);

    val isRtl: Boolean get() = language == "ar"

    /** Ends a screenshot's name, such as `ar_dark`. */
    val suffix: String
        get() = language + (if (dark) "_dark" else "") + (if (fontScale > 1f) "_large" else "")

    companion object {
        val oneTheme = listOf(English, Arabic)
    }
}

enum class WindowSize(val qualifiers: String) {
    /** Tall enough to show every state of a component at twice the text size. */
    Component("w411dp-h3200dp"),

    /** A common phone held upright. */
    Phone("w411dp-h914dp"),

    /** The inside of an unfolded phone. */
    Foldable("w673dp-h841dp"),

    /** A tablet held sideways. */
    Tablet("w1280dp-h800dp-land")
}

/** Sets the language, theme, text size and window before the activity starts. Give it a lower order than the Compose rule. */
class VariantRule(private val variant: ScreenVariant, private val window: WindowSize = WindowSize.Phone) :
    ExternalResource() {
    override fun before() {
        val direction = if (variant.isRtl) "ldrtl" else "ldltr"
        val night = if (variant.dark) "night" else "notnight"
        RuntimeEnvironment.setQualifiers("+${variant.language}-$direction-${window.qualifiers}-$night")
        RuntimeEnvironment.setFontScale(variant.fontScale)
    }
}
