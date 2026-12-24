plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.robolectric)
}

dependencies {
    api(project(":core:model"))
    // Requests and answers are OkHttp's own types.
    api(libs.okhttp)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(project(":testing")) { isTransitive = false }
    testImplementation(libs.okhttp.mockwebserver)
}
