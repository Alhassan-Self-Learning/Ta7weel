plugins {
    alias(libs.plugins.ta7weel.android.library)
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:database"))
    implementation(project(":core:files"))
    implementation(project(":engine:api"))
}
