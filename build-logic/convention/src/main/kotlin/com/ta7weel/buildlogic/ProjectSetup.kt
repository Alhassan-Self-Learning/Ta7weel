package com.ta7weel.buildlogic

import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.Lint
import com.diffplug.gradle.spotless.SpotlessExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

internal const val CI_CHECK = "ciCheck"

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun VersionCatalog.version(alias: String): String = findVersion(alias).get().requiredVersion

internal fun VersionCatalog.library(alias: String) = findLibrary(alias).get()

/** Registers `ciCheck` with formatting. Every project in the build gets this. */
internal fun Project.configureQuality(): TaskProvider<Task> {
    pluginManager.apply("com.diffplug.spotless")
    val ktlintVersion = libs.version("ktlint")
    extensions.configure<SpotlessExtension> {
        kotlin {
            target("src/**/*.kt")
            ktlint(ktlintVersion)
        }
        kotlinGradle {
            target("*.kts")
            ktlint(ktlintVersion)
        }
    }
    return tasks.register(CI_CHECK) {
        group = "verification"
        description = "Runs every check that CI runs without a device."
        dependsOn("spotlessCheck")
    }
}

/** Formatting plus the module map check. Every module gets this. */
internal fun Project.configureModule(): TaskProvider<Task> {
    val ciCheck = configureQuality()
    val module = path
    val declared = provider {
        configurations
            .filter { it.isCanBeDeclared }
            .flatMap { configuration ->
                configuration.dependencies.withType<ProjectDependency>().map { "${configuration.name} ${it.path}" }
            }
            .toSet()
    }
    val checkModuleDependencies = tasks.register<CheckModuleDependenciesTask>("checkModuleDependencies") {
        group = "verification"
        description = "Checks this module's dependencies against the module map."
        modulePath.set(module)
        edges.set(declared)
        report.set(layout.buildDirectory.file("reports/module-map.txt"))
    }
    ciCheck.configure { dependsOn(checkModuleDependencies) }

    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions.allWarningsAsErrors.set(true)
    }
    // Hilt and Roborazzi generate test classes even in a module that has no tests yet.
    val hasTests = layout.projectDirectory.dir("src/test/kotlin").asFile.exists()
    tasks.withType<Test>().configureEach { failOnNoDiscoveredTests.set(hasTests) }
    return ciCheck
}

internal fun Project.configureAndroid(android: CommonExtension) {
    val java = JavaVersion.toVersion(libs.version("java"))
    android.apply {
        // :core:files becomes com.ta7weel.core.files
        namespace = "com.ta7weel" + path.replace(':', '.')
        compileSdk {
            version = release(libs.version("compileSdk").toInt()) {
                minorApiLevel = libs.version("compileSdkMinor").toInt()
            }
        }
        defaultConfig.minSdk = libs.version("minSdk").toInt()
        defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        compileOptions.sourceCompatibility = java
        compileOptions.targetCompatibility = java
        testOptions.unitTests.isIncludeAndroidResources = true
        configureLint(lint)
    }
}

internal fun configureLint(lint: Lint) {
    lint.apply {
        abortOnError = true
        warningsAsErrors = true
        // These depend on what was released today, so they would fail a build nobody changed.
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
    }
}
