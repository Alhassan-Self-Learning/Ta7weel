plugins {
    alias(libs.plugins.ta7weel.android.feature)
}

dependencies {
    api(project(":core:files"))
    api(project(":source:api"))
    implementation(project(":core:designsystem"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(project(":testing"))
    testImplementation(libs.kotlinx.coroutines.test)
}
