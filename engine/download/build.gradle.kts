plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.robolectric)
}

dependencies {
    api(project(":engine:api"))
    api(project(":core:files"))
    api(project(":core:network"))
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(project(":testing")) { isTransitive = false }
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
