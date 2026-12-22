plugins {
    alias(libs.plugins.ta7weel.android.library)
}

dependencies {
    api(project(":core:model"))
    api(libs.kotlinx.coroutines.core)
}
