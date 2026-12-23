plugins {
    alias(libs.plugins.ta7weel.android.feature)
}

dependencies {
    api(project(":core:files"))
    api(project(":core:jobs"))
    api(project(":engine:api"))
    implementation(project(":core:database"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:settings"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(project(":testing"))
    testImplementation(libs.kotlinx.coroutines.test)
}
