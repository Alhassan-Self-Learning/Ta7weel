package com.ta7weel.buildlogic

import com.android.build.api.variant.LibraryAndroidComponentsExtension
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register
import org.gradle.work.DisableCachingByDefault

/** Puts the official release of yt-dlp into a module. Gradle fetches it and checks it like any other library. */
class AndroidYtDlpPlugin :
    ConventionPlugin({
        val program = configurations.create("ytDlp") { isTransitive = false }
        val module = libs.library("ytdlp").get()
        dependencies.add(program.name, "$module@zip")
        val pack = tasks.register<PackYtDlpTask>("packYtDlp") {
            description = "Puts yt-dlp beside the other files of the app."
            zip.from(program)
            version.set(module.version)
            assets.set(layout.buildDirectory.dir("ytdlp/assets"))
        }
        extensions.configure<LibraryAndroidComponentsExtension> {
            onVariants { it.sources.assets?.addGeneratedSourceDirectory(pack, PackYtDlpTask::assets) }
        }
    })

@DisableCachingByDefault(because = "It copies one file")
abstract class PackYtDlpTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val zip: ConfigurableFileCollection

    @get:Input
    abstract val version: Property<String>

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @TaskAction
    fun pack() {
        val folder = File(assets.get().asFile, "downloader")
        folder.deleteRecursively()
        folder.mkdirs()
        zip.singleFile.copyTo(File(folder, "yt-dlp"))
        // The app compares it with the one it has loaded since.
        File(folder, "yt-dlp-version").writeText(version.get())
    }
}
