plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.compose)
    alias(libs.plugins.ta7weel.android.screenshots)
}

dependencies {
    testImplementation(project(":testing"))
}
