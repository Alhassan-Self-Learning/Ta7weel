plugins {
    `kotlin-dsl`
    alias(libs.plugins.spotless)
}

dependencies {
    implementation(libs.gradle.android)
    implementation(libs.gradle.compose.compiler)
    implementation(libs.gradle.hilt)
    implementation(libs.gradle.kotlin)
    implementation(libs.gradle.ksp)
    implementation(libs.gradle.roborazzi)
    implementation(libs.gradle.spotless)

    testImplementation(libs.junit)
}

spotless {
    kotlin {
        target("src/**/*.kt")
        ktlint(libs.versions.ktlint.get())
    }
    kotlinGradle {
        target("*.kts", "../*.kts")
        ktlint(libs.versions.ktlint.get())
    }
}

tasks.register("ciCheck") {
    group = "verification"
    description = "Checks the shared build conventions."
    dependsOn("spotlessCheck", "test", "validatePlugins")
}

gradlePlugin {
    plugins {
        fun convention(id: String, className: String) {
            register(id) {
                this.id = "ta7weel.$id"
                implementationClass = "com.ta7weel.buildlogic.$className"
            }
        }
        convention("android.application", "AndroidApplicationPlugin")
        convention("android.benchmark", "AndroidBenchmarkPlugin")
        convention("android.compose", "AndroidComposePlugin")
        convention("android.feature", "AndroidFeaturePlugin")
        convention("android.hilt", "AndroidHiltPlugin")
        convention("android.library", "AndroidLibraryPlugin")
        convention("android.libreoffice", "AndroidLibreOfficePlugin")
        convention("android.robolectric", "AndroidRobolectricPlugin")
        convention("android.room", "AndroidRoomPlugin")
        convention("android.screenshots", "AndroidScreenshotsPlugin")
        convention("android.ytdlp", "AndroidYtDlpPlugin")
        convention("jvm.library", "JvmLibraryPlugin")
        convention("root", "RootPlugin")
    }
}
