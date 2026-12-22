plugins {
    alias(libs.plugins.ta7weel.android.feature)
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:settings"))

    testImplementation(project(":testing"))
}
