plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.compose)
}

dependencies {
    api(project(":core:model"))
    api(project(":core:database"))
    api(project(":core:jobs"))

    api(libs.androidx.compose.ui.test.junit4)
    api(libs.junit)
    api(libs.robolectric)
    api(libs.roborazzi)
}
