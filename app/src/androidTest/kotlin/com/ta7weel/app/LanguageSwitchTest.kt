package com.ta7weel.app

import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ta7weel.core.settings.AppLanguage
import com.ta7weel.core.settings.LanguageSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Android 13 and later switch the language themselves, older versions need the app's own way. CI runs both. */
@RunWith(AndroidJUnit4::class)
class LanguageSwitchTest {
    @After
    fun followThePhoneAgain() = ActivityScenario.launch(MainActivity::class.java).use {
        switchTo(it, AppLanguage.System)
    }

    @Test
    fun arabicTakesEffectWithoutARestartAndIsRemembered() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            switchTo(scenario, AppLanguage.Arabic)
            waitUntilShown(scenario, "المكتبة", View.LAYOUT_DIRECTION_RTL)
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitUntilShown(scenario, "المكتبة", View.LAYOUT_DIRECTION_RTL)
            switchTo(scenario, AppLanguage.English)
            waitUntilShown(scenario, "Library", View.LAYOUT_DIRECTION_LTR)
        }
    }

    private fun switchTo(scenario: ActivityScenario<MainActivity>, language: AppLanguage) {
        scenario.onActivity { LanguageSettings.set(it, language) }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        scenario.onActivity { assertEquals(language, LanguageSettings.current(it)) }
    }

    /** Android 13 and later apply the change a moment after they are asked. */
    private fun waitUntilShown(scenario: ActivityScenario<MainActivity>, library: String, direction: Int) {
        var shown: Pair<String, Int>? = null
        repeat(50) {
            scenario.onActivity {
                shown = it.getString(R.string.nav_library) to it.resources.configuration.layoutDirection
            }
            if (shown == library to direction) return
            Thread.sleep(100)
        }
        assertEquals(library to direction, shown)
    }
}
