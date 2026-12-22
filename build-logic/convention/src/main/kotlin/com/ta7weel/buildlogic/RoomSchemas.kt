package com.ta7weel.buildlogic

import java.io.File
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider

/** Tells Room where the exported schemas are, by a path relative to the project so that builds can be cached. */
class RoomSchemas(
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val folder: File
) : CommandLineArgumentProvider {
    override fun asArguments() = listOf("room.schemaLocation=${folder.path}")
}
