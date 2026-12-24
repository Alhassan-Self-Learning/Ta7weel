package com.ta7weel.buildlogic

/** Compares what goes into the app with the list that the licences screen shows. */
object LicenceRules {
    /** The parts of the build that the lines of `libraries.txt` name after the third bar. */
    fun covered(lines: List<String>): Set<String> = lines
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .flatMap { it.split('|').getOrElse(3) { "" }.split(',') }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSortedSet()

    /** [libraries] are written as `group:module:version`. */
    fun violations(libraries: Set<String>, covered: Set<String>): List<String> =
        libraries.filter { library -> covered.none { library.isPartOf(it) } }
            .map { "$it is in the app without its licence." } +
            covered.filter { entry -> libraries.none { it.isPartOf(entry) } }
                .map { "$it is on the list and not in the app." }

    private fun String.isPartOf(entry: String) =
        if (entry.endsWith(".*")) startsWith(entry.dropLast(1)) else this == entry || startsWith("$entry:")
}
