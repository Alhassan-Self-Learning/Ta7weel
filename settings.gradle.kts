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
include(":testing")
