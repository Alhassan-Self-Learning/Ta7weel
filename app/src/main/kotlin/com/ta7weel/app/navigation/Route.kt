package com.ta7weel.app.navigation

/** The three places in the bottom bar. Convert is home. */
enum class Destination { Convert, Activity, Library }

/** Every place in the app. */
sealed interface Route {
    data object Convert : Route

    /** The sheet for whatever was picked or pasted. */
    data class Intake(
        /** The id of the preset to start with, when the user came from one. */
        val preset: String? = null
    ) : Route

    data object Browser : Route

    data object Activity : Route

    data class JobDetail(val id: String) : Route

    data object Library : Route

    data class FileDetail(val id: String) : Route

    data object Settings : Route

    data object BackgroundHelp : Route

    data object Licences : Route

    data object Privacy : Route

    data object CrashReport : Route

    /** Written into the saved state when Android closes the app in the background. */
    fun encode(): String = when (this) {
        Convert -> "convert"
        is Intake -> if (preset == null) "intake" else "intake/$preset"
        Browser -> "browser"
        Activity -> "activity"
        is JobDetail -> "job/$id"
        Library -> "library"
        is FileDetail -> "file/$id"
        Settings -> "settings"
        BackgroundHelp -> "background_help"
        Licences -> "licences"
        Privacy -> "privacy"
        CrashReport -> "crash_report"
    }

    companion object {
        fun decode(text: String): Route = when (text.substringBefore('/')) {
            "convert" -> Convert
            "intake" -> Intake(text.substringAfter('/', "").ifEmpty { null })
            "browser" -> Browser
            "activity" -> Activity
            "job" -> JobDetail(text.substringAfter('/'))
            "library" -> Library
            "file" -> FileDetail(text.substringAfter('/'))
            "settings" -> Settings
            "background_help" -> BackgroundHelp
            "licences" -> Licences
            "privacy" -> Privacy
            "crash_report" -> CrashReport
            else -> error("Unknown route: $text")
        }
    }
}

val Destination.start: Route
    get() = when (this) {
        Destination.Convert -> Route.Convert
        Destination.Activity -> Route.Activity
        Destination.Library -> Route.Library
    }
