package com.ta7weel.buildlogic

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.dsl.TestExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import io.github.takahirom.roborazzi.RoborazziExtension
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
        }
    })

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
        // Without this, connectedCheck installs and starts an empty test app for every module.
        val hasDeviceTests = layout.projectDirectory.dir("src/androidTest").asFile.exists()
        extensions.configure<LibraryAndroidComponentsExtension> {
            beforeVariants { it.androidTest.enable = hasDeviceTests }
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

/** Screenshot tests on the desktop, with Robolectric and Roborazzi. Needs the Compose plugin. */
class AndroidScreenshotsPlugin :
    ConventionPlugin({
        pluginManager.apply("io.github.takahirom.roborazzi")
        extensions.configure<RoborazziExtension> {
            outputDir.set(layout.projectDirectory.dir("src/test/screenshots"))
        }
        with(dependencies) {
            add("testImplementation", platform(libs.library("androidx-compose-bom")))
            add("testImplementation", libs.library("androidx-compose-ui-test-junit4"))
            add("testImplementation", libs.library("androidx-test-ext-junit"))
            add("testImplementation", libs.library("robolectric"))
            add("testImplementation", libs.library("roborazzi"))
            add("testImplementation", libs.library("roborazzi-compose"))
            add("debugImplementation", libs.library("androidx-compose-ui-test-manifest"))
        }
        // Robolectric would download Android itself, outside Gradle and its checksums. This hands it a verified copy.
        val androidJar = configurations.create("robolectricSdk") { isTransitive = false }
        dependencies.add(androidJar.name, libs.library("robolectric-sdk37"))
        tasks.withType<Test>().configureEach {
            jvmArgumentProviders.add(RobolectricOffline(androidJar))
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
        }
        // Android test modules have no lint task, so compiling is the check.
        ciCheck.configure { dependsOn("assembleDebug") }
    })
