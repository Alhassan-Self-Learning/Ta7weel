package com.ta7weel.buildlogic

import com.android.build.api.variant.LibraryAndroidComponentsExtension
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.CopySpec
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RelativePath
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register
import org.gradle.work.DisableCachingByDefault

/** The kind of processor to pack LibreOffice for. It is far too large to pack it for all of them. */
private const val PROCESSOR = "libreOfficeProcessor"
private const val PHONES = "arm64-v8a"

/** Puts our own build of LibreOffice into a module. Gradle fetches it and checks it like any other library. */
class AndroidLibreOfficePlugin :
    ConventionPlugin({
        val processor = providers.gradleProperty(PROCESSOR).getOrElse(PHONES)
        val packed = configurations.create("libreOffice") { isTransitive = false }
        dependencies.add(packed.name, "${libs.library("libreoffice").get()}:$processor@zip")
        val unpack = tasks.register<UnpackLibreOfficeTask>("unpackLibreOffice") {
            description = "Unpacks LibreOffice for $processor."
            zip.from(packed)
            nativeLibraries.set(layout.buildDirectory.dir("libreoffice/jni"))
            assets.set(layout.buildDirectory.dir("libreoffice/assets"))
        }
        extensions.configure<LibraryAndroidComponentsExtension> {
            onVariants { variant ->
                variant.sources.jniLibs?.addGeneratedSourceDirectory(unpack, UnpackLibreOfficeTask::nativeLibraries)
                variant.sources.assets?.addGeneratedSourceDirectory(unpack, UnpackLibreOfficeTask::assets)
            }
        }
    })

@DisableCachingByDefault(because = "Unpacking is as fast as copying from a cache")
abstract class UnpackLibreOfficeTask
@Inject
constructor(
    private val archives: ArchiveOperations,
    private val files: FileSystemOperations
) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val zip: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val nativeLibraries: DirectoryProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @TaskAction
    fun unpack() {
        val content = archives.zipTree(zip.singleFile)
        files.sync {
            from(content) { inside("jni") }
            into(nativeLibraries)
        }
        files.sync {
            from(content) {
                inside("assets")
                exclude("assets/share/registry/ta7weel.xcd")
            }
            // Its licence asks for these in every copy.
            from(content) {
                include("LICENSE", "NOTICE", "SOURCE.txt")
                into("licences/libreoffice")
            }
            into(assets)
        }
    }

    private fun CopySpec.inside(folder: String) {
        include("$folder/**")
        eachFile { relativePath = RelativePath(!isDirectory, *relativePath.segments.drop(1).toTypedArray()) }
        includeEmptyDirs = false
    }
}
