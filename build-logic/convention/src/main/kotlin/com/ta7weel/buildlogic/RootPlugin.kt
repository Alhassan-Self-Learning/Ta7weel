package com.ta7weel.buildlogic

/** Applied to the root project only. Running `ciCheck` from the root also checks build-logic itself. */
class RootPlugin :
    ConventionPlugin({
        configureQuality().configure {
            dependsOn(gradle.includedBuild("build-logic").task(":convention:$CI_CHECK"))
        }
    })
