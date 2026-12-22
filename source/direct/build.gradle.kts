plugins {
    alias(libs.plugins.ta7weel.android.library)
}

dependencies {
    api(project(":source:api"))
    implementation(project(":core:network"))
}
