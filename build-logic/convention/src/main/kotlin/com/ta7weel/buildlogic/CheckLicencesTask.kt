package com.ta7weel.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Fails when the licences screen leaves out a library of the app, or names one that is gone. */
@CacheableTask
abstract class CheckLicencesTask : DefaultTask() {
    /** As `group:module:version`. */
    @get:Input
    abstract val libraries: SetProperty<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val list: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val violations = LicenceRules.violations(libraries.get(), LicenceRules.covered(list.get().asFile.readLines()))
        if (violations.isNotEmpty()) {
            throw GradleException(violations.joinToString("\n", prefix = "Change ${list.get().asFile}:\n"))
        }
        report.get().asFile.writeText(libraries.get().sorted().joinToString("\n", postfix = "\n"))
    }
}
