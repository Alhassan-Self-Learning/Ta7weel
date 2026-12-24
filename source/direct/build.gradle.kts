plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.robolectric)
}

dependencies {
    api(project(":source:api"))
    api(project(":core:network"))

    testImplementation(project(":testing")) { isTransitive = false }
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
