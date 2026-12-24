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
        // Our own build of FFmpeg, from the releases of this repository. See ffmpeg/README.md.
        ivy("https://github.com/Alhassan-Self-Learning/Ta7weel/releases/download") {
            patternLayout {
                ivy("ffmpeg-[revision]/ffmpeg-[revision].ivy.xml")
                artifact("ffmpeg-[revision]/ffmpeg-[revision].[ext]")
            }
            metadataSources { ivyDescriptor() }
            content { includeModule("com.ta7weel", "ffmpeg") }
        }
        // Our own build of Python, from the same place. See python/README.md.
        ivy("https://github.com/Alhassan-Self-Learning/Ta7weel/releases/download") {
            patternLayout {
                ivy("python-[revision]/python-[revision].ivy.xml")
                artifact("python-[revision]/python-[revision].[ext]")
            }
            metadataSources { ivyDescriptor() }
            content { includeModule("com.ta7weel", "python") }
        }
        // The official releases of yt-dlp. The file has no ending there.
        ivy("https://github.com/yt-dlp/yt-dlp/releases/download") {
            patternLayout { artifact("[revision]/yt-dlp") }
            metadataSources { artifact() }
            content { includeModule("yt-dlp", "yt-dlp") }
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
