plugins {
    alias(libs.plugins.ta7weel.android.feature)
}

dependencies {
    implementation(project(":core:designsystem"))

    testImplementation(project(":testing"))
}
