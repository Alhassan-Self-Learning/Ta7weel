# 0002: Library versions confirmed for Stage 0

Every library in the blueprint's stack table was looked up in Google's Maven repository or Maven Central on 2026-12-22. All of them were then resolved together in one build that compiles against API 37.1, with no conflict. FFmpegKitNext is not on that list, because Stage 7 builds it from source.

**Different from the blueprint**

| Item | Blueprint | Used | Why |
| --- | --- | --- | --- |
| Android Gradle Plugin | 9.5.0 | 9.5.3 | Patch releases |
| Media3 | 1.11.1 | 1.11.2 | Patch release |
| Compile API | 37 | 37.1 | Compose 1.13.1 requires at least 37.1. The target stays at API 37, so the app behaves the same |

WorkManager 2.12.0 came from a third party's project in the blueprint. Google's repository confirms it as the latest stable release.

**Added, because the blueprint's libraries need them:** AndroidX Test (core 1.7.0, runner 1.7.0, ext-junit 1.3.0) and coroutines 1.11.0.

**Workaround to remove later:** Hilt 2.61 reads Kotlin metadata only up to version 2.4, so the build fails with Kotlin 2.5.0. `AndroidHiltPlugin` replaces its reader, `kotlin-metadata-jvm`, with the 2.5.0 release. It runs only while building and is not in the app. Delete those lines when a Hilt release supports Kotlin 2.5.

**Checksums:** `gradle/verification-metadata.xml` holds a SHA-256 for every downloaded file, including the Android jar that Robolectric uses. A file that does not match fails the build. The checksums were recorded on first download, so they catch later tampering, not a file that was already bad.
