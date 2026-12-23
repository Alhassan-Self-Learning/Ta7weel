plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.robolectric)
}

android.defaultConfig { consumerProguardFiles("consumer-rules.pro") }

// The tests write with the letters that the app brings along, which are not part of this module.
android.sourceSets {
    val fonts = rootDir.resolve("core/designsystem/src/main/res/font").path
    named("test") { assets.directories.add(fonts) }
    named("androidTest") { assets.directories.addAll(listOf(fonts, "src/test/pages")) }
}

dependencies {
    api(project(":engine:api"))
    implementation(project(":core:files"))
    implementation(libs.commonmark)
    implementation(libs.kotlinx.coroutines.android)
    // PdfBox needs Bouncy Castle only for PDFs that are locked with a certificate, which Ta7weel does not open.
    implementation(libs.pdfbox.android) { exclude(group = "org.bouncycastle") }

    // Only its samples. The libraries it brings are for tests of screens.
    testImplementation(project(":testing")) { isTransitive = false }
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(project(":testing")) { isTransitive = false }
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
