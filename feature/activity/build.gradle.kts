plugins {
    alias(libs.plugins.ta7weel.android.feature)
}

dependencies {
    api(project(":core:jobs"))
    implementation(project(":core:designsystem"))
    implementation(project(":engine:api"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(project(":testing"))
}
