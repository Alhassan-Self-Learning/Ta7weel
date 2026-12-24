plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.robolectric)
}

dependencies {
    api(project(":core:model"))
    // Its guard asks the list of platforms before anything is contacted.
    api(project(":core:network"))

    testImplementation(project(":testing")) { isTransitive = false }
}
