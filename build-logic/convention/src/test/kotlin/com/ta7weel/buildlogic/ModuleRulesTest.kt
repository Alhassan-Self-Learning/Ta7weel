package com.ta7weel.buildlogic

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleRulesTest {
    private fun violations(module: String, target: String, configuration: String = "implementation") =
        ModuleRules.violations(module, listOf(ModuleEdge(configuration, target)))

    @Test
    fun `dependencies in the module map are accepted`() {
        assertEquals(emptyList<String>(), violations(":feature:convert", ":core:jobs"))
        assertEquals(emptyList<String>(), violations(":feature:convert", ":engine:api"))
        assertEquals(emptyList<String>(), violations(":engine:ffmpeg", ":core:files"))
        assertEquals(emptyList<String>(), violations(":app", ":engine:ffmpeg"))
    }

    @Test
    fun `a feature cannot reach an engine or another feature`() {
        assertEquals(
            listOf(":feature:convert must not depend on :engine:ffmpeg (declared in 'implementation')."),
            violations(":feature:convert", ":engine:ffmpeg")
        )
        assertEquals(1, violations(":feature:convert", ":feature:library").size)
    }

    @Test
    fun `only the intake can classify links, and it cannot open them`() {
        assertEquals(emptyList<String>(), violations(":feature:intake", ":source:api"))
        assertEquals(1, violations(":feature:intake", ":source:direct").size)
        assertEquals(1, violations(":feature:intake", ":engine:download").size)
        assertEquals(1, violations(":feature:convert", ":source:api").size)
    }

    @Test
    fun `core never depends on a layer above it`() {
        assertEquals(1, violations(":core:model", ":core:files").size)
        assertEquals(1, violations(":core:files", ":core:jobs").size)
        assertEquals(1, violations(":core:jobs", ":engine:media").size)
        assertEquals(1, violations(":core:designsystem", ":core:model").size)
    }

    @Test
    fun `engines never reach storage or network they are not given`() {
        assertEquals(1, violations(":engine:image", ":core:network").size)
        assertEquals(1, violations(":engine:image", ":core:database").size)
    }

    @Test
    fun `testing helpers are allowed in tests only`() {
        assertEquals(emptyList<String>(), violations(":core:jobs", ":testing", "testImplementation"))
        assertEquals(emptyList<String>(), violations(":core:jobs", ":testing", "androidTestImplementation"))
        assertEquals(1, violations(":core:jobs", ":testing", "implementation").size)
        assertEquals(1, violations(":app", ":testing", "debugImplementation").size)
    }

    @Test
    fun `a module missing from the map is rejected even with no dependencies`() {
        assertEquals(1, ModuleRules.violations(":feature:extra", emptyList()).size)
    }

    @Test
    fun `the map and settings gradle list the same modules`() {
        val settings = File("../../settings.gradle.kts").readText()
        val included = Regex("""include\("([^"]+)"\)""").findAll(settings).map { it.groupValues[1] }.toSet()
        assertTrue(included.isNotEmpty())
        assertEquals(ModuleRules.allowed.keys, included)
    }
}
