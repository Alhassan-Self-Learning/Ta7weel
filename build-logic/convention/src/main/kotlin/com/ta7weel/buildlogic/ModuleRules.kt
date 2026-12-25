package com.ta7weel.buildlogic

/** A dependency one module declares on another. [configuration] is where it was declared, such as `implementation`. */
data class ModuleEdge(val configuration: String, val target: String)

/**
 * The module map from docs/blueprint.md, as code.
 *
 * Change this only together with the blueprint and an entry in docs/decisions/.
 */
object ModuleRules {
    private const val TESTING = ":testing"

    private val storageAndNetwork = setOf(":core:database", ":core:settings", ":core:files", ":core:network")
    private val core = storageAndNetwork + setOf(":core:model", ":core:jobs", ":core:designsystem")
    private val engines =
        setOf(":engine:image", ":engine:media", ":engine:ffmpeg", ":engine:document", ":engine:office")
    private val features =
        setOf(":feature:intake", ":feature:convert", ":feature:activity", ":feature:library", ":feature:settings")
    private val sources = setOf(":source:direct", ":source:open", ":source:social")

    val allowed: Map<String, Set<String>> = buildMap {
        put(
            ":app",
            core + engines + features + sources + setOf(":engine:api", ":engine:download", ":source:api")
        )
        features.forEach { put(it, core + ":engine:api") }
        // Classifies links before anything else sees them. The resolvers stay out of reach.
        put(":feature:intake", core + setOf(":engine:api", ":source:api"))

        put(":core:model", emptySet())
        put(":core:designsystem", emptySet())
        storageAndNetwork.forEach { put(it, setOf(":core:model")) }
        put(":core:jobs", setOf(":core:model", ":core:database", ":core:files", ":engine:api"))

        put(":engine:api", setOf(":core:model"))
        engines.forEach { put(it, setOf(":engine:api", ":core:files")) }
        put(":engine:download", setOf(":engine:api", ":core:files", ":core:network"))

        put(":source:api", setOf(":core:network", ":core:model"))
        sources.forEach { put(it, setOf(":source:api", ":core:network", ":core:model")) }

        put(TESTING, core + setOf(":engine:api", ":source:api"))
        put(":benchmark", setOf(":app"))
    }

    /** Returns one readable message per broken rule, or an empty list when [module] follows the map. */
    fun violations(module: String, edges: Collection<ModuleEdge>): List<String> {
        val permitted = allowed[module]
            ?: return listOf("$module is not in the module map. Add it to docs/blueprint.md and ModuleRules first.")
        return edges
            .filter { it.target != module }
            .filterNot { it.target in permitted }
            .filterNot { it.target == TESTING && isTestConfiguration(it.configuration) }
            .map { "$module must not depend on ${it.target} (declared in '${it.configuration}')." }
            .distinct()
            .sorted()
    }

    fun isTestConfiguration(name: String): Boolean =
        name.startsWith("test") || name.startsWith("androidTest") || "UnitTest" in name || "AndroidTest" in name
}
