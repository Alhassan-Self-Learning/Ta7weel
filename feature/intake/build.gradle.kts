plugins {
    alias(libs.plugins.ta7weel.android.feature)
}

dependencies {
    api(project(":core:files"))
    api(project(":core:jobs"))
    api(project(":source:api"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:network"))
    implementation(project(":core:settings"))
    implementation(project(":engine:api"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(project(":testing"))
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.kotlinx.coroutines.test)
}
