package com.ta7weel.buildlogic

import org.junit.Assert.assertEquals
import org.junit.Test

class LicenceRulesTest {
    private val covered = LicenceRules.covered(
        listOf(
            "# A | B | c | not.read",
            "",
            "One | MIT | mit | androidx.*, org.one",
            "Font | OFL | ofl |",
            "X | Y | z | a:b:1"
        )
    )

    @Test
    fun `a line can name several parts, or none`() {
        assertEquals(setOf("a:b:1", "androidx.*", "org.one"), covered)
    }

    @Test
    fun `everything in the app needs a licence, and nothing else`() {
        val complete = setOf("androidx.core:core:1", "org.one:two:3", "a:b:1")
        assertEquals(emptyList<String>(), LicenceRules.violations(complete, covered))
        assertEquals(
            listOf("org.ones:two:3 is in the app without its licence.", "org.one is on the list and not in the app."),
            LicenceRules.violations(complete - "org.one:two:3" + "org.ones:two:3", covered)
        )
        assertEquals(
            "Another version has its source somewhere else",
            listOf("a:b:2 is in the app without its licence.", "a:b:1 is on the list and not in the app."),
            LicenceRules.violations(complete - "a:b:1" + "a:b:2", covered)
        )
    }
}
