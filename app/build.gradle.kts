plugins {
    alias(libs.plugins.ta7weel.android.application)
    alias(libs.plugins.ta7weel.android.compose)
    alias(libs.plugins.ta7weel.android.hilt)
    alias(libs.plugins.ta7weel.android.screenshots)
}

android {
    defaultConfig {
        applicationId = "com.ta7weel.app"
        versionCode = 131
        versionName = "1.4.1"
    }

    // Stands for the media storage of Android.
    sourceSets.getByName("test").kotlin.directories += "../core/files/src/sharedTest/kotlin"

    androidResources {
        localeFilters += listOf("en", "ar")
        // Lists both languages under Ta7weel in the phone's own settings, on Android 13 and later.
        generateLocaleConfig = true
    }

    signingConfigs {
        // Shared on purpose, so an APK from CI installs over the previous one. See docs/decisions/0005.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    // LibreOffice is 190 MB large. Packed, the download is half as big, and Android unpacks it when it installs the app.
    packaging.jniLibs.useLegacyPackaging = true

    // The small streams that the tests of the engine use as well.
    sourceSets.getByName("androidTest").assets.srcDir("../engine/download/src/test/resources/streams")

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // No signature. sign_release.sh adds it, so that no part of the build ever sees the key.
        }
        // The release build with the tools of the failure drills inside, so that the drills test the code as R8 leaves
        // it. The real release is tested from outside, by release_check.py.
        create("rehearsal") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".rehearsal"
            signingConfig = signingConfigs.getByName("debug")
        }
        // The release build with a speed test inside, and open to the tools that measure it.
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".benchmark"
            signingConfig = signingConfigs.getByName("debug")
            isProfileable = true
            // A baseline profile needs the real names of the code. See :benchmark.
            if (providers.gradleProperty("realNames").isPresent) {
                isMinifyEnabled = false
                isShrinkResources = false
            }
        }
    }
    // What these two have in common, because neither has the tools for developers.
    for (type in listOf("release", "benchmark")) {
        sourceSets.getByName(type).kotlin.directories += "src/shipped/kotlin"
    }
    // The test jobs, for the failure drills. The gallery is only in the debug build.
    for (type in listOf("debug", "rehearsal")) {
        sourceSets.getByName(type) {
            kotlin.directories += "src/tools/kotlin"
            res.directories += "src/tools/res"
        }
    }
    // The made-up job is in the debug build of its module, which the rehearsal does not use.
    sourceSets.getByName("rehearsal").kotlin.directories += "../core/jobs/src/debug/kotlin"
    sourceSets.getByName("benchmark").assets.directories += "../testing/src/main/assets"
}

dependencies {
    implementation(project(":core:database"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:files"))
    implementation(project(":core:jobs"))
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(project(":core:settings"))
    implementation(project(":engine:api"))
    implementation(project(":engine:document"))
    implementation(project(":engine:download"))
    implementation(project(":engine:ffmpeg"))
    implementation(project(":engine:image"))
    implementation(project(":engine:media"))
    implementation(project(":engine:office"))
    implementation(project(":feature:activity"))
    implementation(project(":feature:convert"))
    implementation(project(":feature:intake"))
    implementation(project(":feature:library"))
    implementation(project(":feature:settings"))
    implementation(project(":source:api"))
    implementation(project(":source:direct"))
    implementation(project(":source:open"))
    implementation(project(":source:social"))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)

    testImplementation(project(":testing"))
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.kotlinx.coroutines.test)

    // Only its samples. The libraries it brings are for tests of screens.
    androidTestImplementation(project(":testing")) { isTransitive = false }
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.okhttp.mockwebserver)
}
