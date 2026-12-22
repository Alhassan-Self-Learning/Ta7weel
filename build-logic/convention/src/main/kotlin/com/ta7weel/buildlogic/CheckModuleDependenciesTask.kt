package com.ta7weel.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

/** Fails when a module depends on something the module map does not allow. */
@CacheableTask
abstract class CheckModuleDependenciesTask : DefaultTask() {
    @get:Input
    abstract val modulePath: Property<String>

    /** Each entry is `configuration target`, for example `implementation :core:model`. */
    @get:Input
    abstract val edges: SetProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val parsed = edges.get().map { ModuleEdge(it.substringBefore(' '), it.substringAfter(' ')) }
        val violations = ModuleRules.violations(modulePath.get(), parsed)
        if (violations.isNotEmpty()) {
            throw GradleException(
                violations.joinToString("\n", prefix = "Module map broken:\n", postfix = "\nSee docs/blueprint.md.")
            )
        }
        report.get().asFile.writeText("ok\n")
    }
}
