plugins {
    alias(libs.plugins.ta7weel.android.library)
    alias(libs.plugins.ta7weel.android.robolectric)
}

dependencies {
    api(project(":source:api"))
    api(project(":core:network"))

    testImplementation(project(":testing")) { isTransitive = false }
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

// These tests ask the real platforms, so they would fail a build that nobody changed. A scheduled job runs them.
val live = providers.gradleProperty("livePlatforms").isPresent
tasks.withType<Test>().configureEach {
    filter { if (live) includeTestsMatching("*LivePlatformsTest") else excludeTestsMatching("*LivePlatformsTest") }
}
