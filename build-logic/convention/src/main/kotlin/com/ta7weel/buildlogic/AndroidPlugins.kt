package com.ta7weel.buildlogic

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.dsl.TestExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import com.google.devtools.ksp.gradle.KspExtension
import io.github.takahirom.roborazzi.RoborazziExtension
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType

class AndroidApplicationPlugin :
    ConventionPlugin({
        pluginManager.apply("com.android.application")
        val ciCheck = configureModule()
        ciCheck.configure { dependsOn("testDebugUnitTest", "lintDebug") }

        extensions.configure<ApplicationExtension> {
            configureAndroid(this)
            defaultConfig.targetSdk = libs.version("targetSdk").toInt()
            // Lints every module the app is built from, in one pass.
            lint.checkDependencies = true
        }

        dependencies.add("testImplementation", libs.library("junit"))

        extensions.configure<ApplicationAndroidComponentsExtension> {
            onVariants { variant ->
                val name = variant.name.replaceFirstChar(Char::uppercase)
                val checkPermissions = tasks.register<CheckPermissionsTask>("check${name}Permissions") {
                    group = "verification"
                    description = "Compares the ${variant.name} manifest with the approved permissions."
                    mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                    approvedList.set(layout.projectDirectory.file("approved-permissions.txt"))
                    applicationId.set(variant.applicationId)
                    report.set(layout.buildDirectory.file("reports/permissions-${variant.name}.txt"))
                }
                ciCheck.configure { dependsOn(checkPermissions) }
            }
            // The debug app has tools for developers as well, which nobody else gets.
            onVariants(selector().withBuildType("release")) { variant ->
                val root = variant.runtimeConfiguration.incoming.resolutionResult.rootComponent
                val checkLicences = tasks.register<CheckLicencesTask>("checkReleaseLicences") {
                    group = "verification"
                    description = "Compares the libraries in the app with the licences it shows."
                    libraries.set(root.map(::librariesIn))
                    list.set(rootProject.layout.projectDirectory.file(LICENCE_LIST))
                    report.set(layout.buildDirectory.file("reports/licences.txt"))
                }
                ciCheck.configure { dependsOn(checkLicences) }
            }
        }
    })

private const val LICENCE_LIST = "feature/settings/src/main/assets/licenses/libraries.txt"

/** Everything from outside that [root] needs, as `group:module:version`. Lists of versions hold no code. */
private fun librariesIn(root: ResolvedComponentResult): Set<String> {
    val seen = mutableSetOf<ResolvedComponentResult>()
    val open = ArrayDeque(listOf(root))
    while (open.isNotEmpty()) {
        val component = open.removeLast()
        if (!seen.add(component)) continue
        component.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { open += it.selected }
    }
    return seen.mapNotNull { it.id as? ModuleComponentIdentifier }
        .filterNot { it.module.endsWith("-bom") }
        .map { "${it.group}:${it.module}:${it.version}" }
        .toSortedSet()
}

class AndroidLibraryPlugin :
    ConventionPlugin({
        pluginManager.apply("com.android.library")
        configureModule().configure { dependsOn("testDebugUnitTest") }
        extensions.configure<LibraryExtension> {
            configureAndroid(this)
            val targetSdk = libs.version("targetSdk").toInt()
            lint.targetSdk = targetSdk
            testOptions.targetSdk = targetSdk
        }
        // Without this, connectedCheck installs an empty test app for every module, and runs every test twice.
        val hasDeviceTests = layout.projectDirectory.dir("src/androidTest").asFile.exists()
        extensions.configure<LibraryAndroidComponentsExtension> {
            beforeVariants { it.androidTest.enable = hasDeviceTests && it.buildType == "debug" }
        }
        dependencies.add("testImplementation", libs.library("junit"))
    })

class AndroidFeaturePlugin :
    ConventionPlugin({
        pluginManager.apply("ta7weel.android.library")
        pluginManager.apply("ta7weel.android.compose")
        pluginManager.apply("ta7weel.android.hilt")
        pluginManager.apply("ta7weel.android.screenshots")
    })

class AndroidComposePlugin :
    ConventionPlugin({
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
        with(dependencies) {
            add("implementation", platform(libs.library("androidx-compose-bom")))
            add("implementation", libs.library("androidx-compose-ui"))
            add("implementation", libs.library("androidx-compose-foundation"))
            add("implementation", libs.library("androidx-compose-material3"))
            add("implementation", libs.library("androidx-compose-ui-tooling-preview"))
            add("debugImplementation", libs.library("androidx-compose-ui-tooling"))
        }
    })

class AndroidHiltPlugin :
    ConventionPlugin({
        pluginManager.apply("com.google.devtools.ksp")
        pluginManager.apply("com.google.dagger.hilt.android")
        with(dependencies) {
            add("implementation", libs.library("hilt-android"))
            add("ksp", libs.library("hilt-compiler"))
        }
        // Hilt 2.61's metadata reader stops at Kotlin 2.4. Remove when Hilt reads 2.5. See docs/decisions/0002.
        val metadataReader = "org.jetbrains.kotlin:kotlin-metadata-jvm:${libs.version("kotlin")}"
        configurations.configureEach { resolutionStrategy.force(metadataReader) }
    })

/** Tests that need Android itself but no device. */
class AndroidRobolectricPlugin :
    ConventionPlugin({
        with(dependencies) {
            add("testImplementation", libs.library("androidx-test-ext-junit"))
            add("testImplementation", libs.library("robolectric"))
        }
        // Robolectric would download Android itself, outside Gradle and its checksums. This hands it a verified copy.
        val androidJar = configurations.create("robolectricSdk") { isTransitive = false }
        dependencies.add(androidJar.name, libs.library("robolectric-sdk37"))
        tasks.withType<Test>().configureEach {
            jvmArgumentProviders.add(RobolectricOffline(androidJar))
            // Some machines have no language set, and then Java cannot create files with Arabic names.
            environment("LC_ALL", "C.UTF-8")
            // How many random inputs to try, and from which number on. See RandomInputs in :testing.
            for (name in listOf("randomInputs", "randomStart")) {
                providers.gradleProperty(name).orNull?.let { systemProperty(name, it) }
            }
        }
    })

/** Room, with every version of a database exported to `schemas/`. Those files are committed and tests read them. */
class AndroidRoomPlugin :
    ConventionPlugin({
        pluginManager.apply("com.google.devtools.ksp")
        val schemas = layout.projectDirectory.dir("schemas")
        extensions.configure<KspExtension> { arg(RoomSchemas(schemas.asFile)) }
        extensions.configure<LibraryExtension> {
            sourceSets.getByName("test").assets.directories.add("schemas")
        }
        with(dependencies) {
            // The databases themselves are Room types, so whoever opens one needs Room too.
            add("api", libs.library("androidx-room3-runtime"))
            add("ksp", libs.library("androidx-room3-compiler"))
            add("testImplementation", libs.library("androidx-room3-testing"))
        }
        // Without this, the tests would miss the schema of a new version the first time it is built.
        tasks.named { it == "mergeDebugUnitTestAssets" }.configureEach { dependsOn("kspDebugKotlin") }
    })

/** Screenshot tests on the desktop, with Robolectric and Roborazzi. Needs the Compose plugin. */
class AndroidScreenshotsPlugin :
    ConventionPlugin({
        pluginManager.apply("ta7weel.android.robolectric")
        pluginManager.apply("io.github.takahirom.roborazzi")
        extensions.configure<RoborazziExtension> {
            outputDir.set(layout.projectDirectory.dir("src/test/screenshots"))
        }
        with(dependencies) {
            add("testImplementation", platform(libs.library("androidx-compose-bom")))
            add("testImplementation", libs.library("androidx-compose-ui-test-junit4"))
            add("testImplementation", libs.library("roborazzi"))
            add("testImplementation", libs.library("roborazzi-compose"))
            add("debugImplementation", libs.library("androidx-compose-ui-test-manifest"))
        }
        tasks.named(CI_CHECK).configure { dependsOn("verifyRoborazziDebug") }
    })

class AndroidBenchmarkPlugin :
    ConventionPlugin({
        pluginManager.apply("com.android.test")
        val ciCheck = configureModule()
        extensions.configure<TestExtension> {
            configureAndroid(this)
            targetProjectPath = ":app"
            // It stops and starts the app, so it cannot live in the app's own process.
            experimentalProperties["android.experimental.self-instrumenting"] = true
            // An emulator says little about a phone, but it shows what got slower.
            defaultConfig.testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
            buildTypes.create("benchmark") {
                isDebuggable = true
                signingConfig = signingConfigs.getByName("debug")
                matchingFallbacks += "release"
            }
        }
        // Android test modules have no lint task, so compiling is the check.
        ciCheck.configure { dependsOn("assembleDebug") }
        // It measures and takes long, so `connectedCheck` leaves it out. speed.yml calls connectedBenchmarkAndroidTest.
        afterEvaluate { tasks.named("connectedCheck") { setDependsOn(emptyList<Any>()) } }
    })
