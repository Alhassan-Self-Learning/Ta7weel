package com.ta7weel.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Fails when the merged manifest and `approved-permissions.txt` differ. */
@CacheableTask
abstract class CheckPermissionsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val approvedList: RegularFileProperty

    @get:Input
    abstract val applicationId: Property<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val requested = PermissionRules.requested(mergedManifest.get().asFile)
        val approved = PermissionRules.approved(approvedList.get().asFile.readLines(), applicationId.get())
        val violations = PermissionRules.violations(requested, approved)
        if (violations.isNotEmpty()) {
            throw GradleException(
                violations.joinToString(
                    "\n",
                    prefix = "Permissions differ from ${approvedList.get().asFile.name}:\n",
                    postfix = "\nA new permission needs a change to docs/blueprint.md first."
                )
            )
        }
        report.get().asFile.writeText(requested.joinToString("\n", postfix = "\n"))
    }
}
