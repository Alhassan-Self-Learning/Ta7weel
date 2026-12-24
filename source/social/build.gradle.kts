plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.robolectric)
    alias(libs.plugins.ta7weel.android.ytdlp)
}

// Android only starts a program that it has unpacked. The app does the same, this is for the tests of this module.
android.packaging.jniLibs.useLegacyPackaging = true

dependencies {
    api(project(":source:api"))
    api(project(":core:network"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.python)

    testImplementation(project(":testing")) { isTransitive = false }
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.okhttp.mockwebserver)
}
