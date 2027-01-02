package com.ta7weel.feature.intake

import androidx.compose.runtime.Immutable
import com.ta7weel.core.files.InputFile
import com.ta7weel.feature.intake.browser.PageFind
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Platform

/** What Ta7weel has made of the things it was given. */
@Immutable
sealed interface IntakeState {
    /** Nothing was given yet. */
    data object Empty : IntakeState

    /** [files] is null while a link is looked at. */
    data class Reading(val files: Int?) : IntakeState

    /** At least one file can be used. [leftOut] cannot. */
    data class Files(val files: List<InputFile>, val leftOut: Int) : IntakeState

    /** A link that may be downloaded. It has not been contacted. [platform] can be asked what is behind it. */
    data class Download(val link: Link, val platform: Platform?) : IntakeState

    /** What the browser found on a page. */
    data class Page(val title: String?, val finds: List<PageFind>) : IntakeState

    /** Nothing is sent to the site. [reason] says why its own app is the way. */
    data class HandOff(
        val platform: Platform,
        val link: Link,
        val reason: HandOffReason = HandOffReason.NeverContacted
    ) : IntakeState

    /** This version of Ta7weel leaves the platform alone, although it allows downloads. */
    data class SwitchedOff(val platform: Platform) : IntakeState

    /** Nothing can be done with it, and [problem] says why. */
    data class Refused(val problem: IntakeProblem, val files: Int = 1) : IntakeState
}

enum class HandOffReason {
    /** Ta7weel downloads nothing from this site. */
    NeverContacted,

    /** Ta7weel can load single posts from it, and this is a channel, a profile or a page. */
    NotAPost,

    /** The post was looked at, and Ta7weel does not get it. */
    PostRefused
}

enum class IntakeProblem {
    /** The permission has ended, or the file is gone. */
    UnreadableFiles,
    UnsupportedFiles,
    BrokenLink,
    NoLink,
    PrivateNetwork,
    NothingReceived
}
