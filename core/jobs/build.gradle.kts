plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.robolectric)
}

dependencies {
    api(project(":core:model"))
    api(project(":core:database"))
    api(project(":core:files"))
    // Its Configuration is part of what the application implements.
    api(libs.androidx.work.runtime)
    implementation(project(":engine:api"))
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.kotlinx.coroutines.test)
}
