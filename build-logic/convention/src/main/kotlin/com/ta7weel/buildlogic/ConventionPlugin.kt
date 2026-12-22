package com.ta7weel.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project

abstract class ConventionPlugin(private val setUp: Project.() -> Unit) : Plugin<Project> {
    override fun apply(target: Project) = target.setUp()
}
