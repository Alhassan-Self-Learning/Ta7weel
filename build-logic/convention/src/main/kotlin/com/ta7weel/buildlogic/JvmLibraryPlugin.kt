package com.ta7weel.buildlogic

import com.android.build.api.dsl.Lint
import org.gradle.api.JavaVersion
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

class JvmLibraryPlugin :
    ConventionPlugin({
        pluginManager.apply("org.jetbrains.kotlin.jvm")
        pluginManager.apply("com.android.lint")
        extensions.configure<Lint> { configureLint(this) }
        configureModule().configure { dependsOn("test") }
        val java = libs.version("java")
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.toVersion(java)
            targetCompatibility = JavaVersion.toVersion(java)
        }
        extensions.configure<KotlinJvmProjectExtension> {
            compilerOptions.jvmTarget.set(JvmTarget.fromTarget(java))
        }
        dependencies.add("testImplementation", libs.library("junit"))
    })
