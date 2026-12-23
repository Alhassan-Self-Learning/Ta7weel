plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.robolectric)
}

dependencies {
    api(project(":engine:api"))
    implementation(project(":core:files"))
    implementation(libs.androidx.media3.inspector)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.kotlinx.coroutines.android)

    // Only its samples. The libraries it brings are for tests of screens.
    testImplementation(project(":testing")) { isTransitive = false }
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(project(":testing")) { isTransitive = false }
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
