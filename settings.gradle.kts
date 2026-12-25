pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google\\.testing.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google\\.testing.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        // LibreOffice, as our own workflow built it from the official source. See libreoffice/README.md.
        exclusiveContent {
            forRepository {
                ivy("https://github.com/Alhassan-Self-Learning/Ta7weel/releases/download") {
                    patternLayout {
                        artifact("[module]-[revision]/[module]-[revision]-[classifier].[ext]")
                        ivy("[module]-[revision]/[module]-[revision].ivy.xml")
                    }
                    metadataSources { ivyDescriptor() }
                }
            }
            filter { includeModule("com.ta7weel.libreoffice", "libreoffice") }
        }
        // Our own builds of FFmpeg and Python, from the releases of this repository. See their folders.
        for (own in listOf("ffmpeg", "python")) {
            exclusiveContent {
                forRepository {
                    ivy("https://github.com/Alhassan-Self-Learning/Ta7weel/releases/download") {
                        patternLayout {
                            ivy("$own-[revision]/$own-[revision].ivy.xml")
                            artifact("$own-[revision]/$own-[revision].[ext]")
                        }
                        metadataSources { ivyDescriptor() }
                    }
                }
                filter { includeModule("com.ta7weel", own) }
            }
        }
        // The official releases of yt-dlp. The file has no ending there.
        exclusiveContent {
            forRepository {
                ivy("https://github.com/yt-dlp/yt-dlp/releases/download") {
                    patternLayout { artifact("[revision]/yt-dlp") }
                    metadataSources { artifact() }
                }
            }
            filter { includeModule("yt-dlp", "yt-dlp") }
        }
    }
}

rootProject.name = "Ta7weel"

// Every module here must also be listed in build-logic's ModuleRules, or ciCheck fails.
include(":app")
include(":benchmark")
include(":core:database")
include(":core:designsystem")
include(":core:files")
include(":core:jobs")
include(":core:model")
include(":core:network")
include(":core:settings")
include(":engine:api")
include(":engine:document")
include(":engine:download")
include(":engine:ffmpeg")
include(":engine:image")
include(":engine:media")
include(":engine:office")
include(":feature:activity")
include(":feature:convert")
include(":feature:intake")
include(":feature:library")
include(":feature:settings")
include(":source:api")
include(":source:direct")
include(":source:open")
include(":source:social")
include(":testing")
