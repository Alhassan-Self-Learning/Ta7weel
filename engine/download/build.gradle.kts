plugins {
    alias(libs.plugins.ta7weel.android.library)
}

dependencies {
    api(project(":engine:api"))
    implementation(project(":core:files"))
    implementation(project(":core:network"))
}
