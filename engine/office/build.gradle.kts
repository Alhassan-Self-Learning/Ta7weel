plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.libreoffice)
    alias(libs.plugins.ta7weel.android.robolectric)
}

android.defaultConfig.consumerProguardFiles("consumer-rules.pro")

// The same approved files count on a phone.
android.sourceSets.getByName("androidTest").assets.directories.add("src/test/expected")

dependencies {
    api(project(":engine:api"))
    implementation(project(":core:files"))
    implementation(libs.kotlinx.coroutines.android)

    // Only its samples. The libraries it brings are for tests of screens.
    testImplementation(project(":testing")) { isTransitive = false }

    androidTestImplementation(project(":testing")) { isTransitive = false }
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
