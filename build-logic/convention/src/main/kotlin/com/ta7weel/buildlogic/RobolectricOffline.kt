package com.ta7weel.buildlogic

import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.Classpath
import org.gradle.process.CommandLineArgumentProvider

/** Points Robolectric at the Android jar Gradle has already downloaded and verified. */
class RobolectricOffline(@get:Classpath val androidJar: FileCollection) : CommandLineArgumentProvider {
    override fun asArguments() = listOf(
        "-Drobolectric.offline=true",
        "-Drobolectric.dependency.dir=${androidJar.singleFile.parent}"
    )
}
