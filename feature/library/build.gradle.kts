plugins {
    alias(libs.plugins.ta7weel.android.feature)
}

android {
    // Stands for the media storage of Android.
    sourceSets.getByName("test").kotlin.directories += "../../core/files/src/sharedTest/kotlin"
}

dependencies {
    implementation(project(":core:database"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:files"))
    implementation(project(":core:model"))
    implementation(project(":engine:api"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(project(":testing"))
    testImplementation(libs.kotlinx.coroutines.test)
}
