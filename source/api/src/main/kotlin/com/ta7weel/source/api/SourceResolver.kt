package com.ta7weel.source.api

import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import kotlin.time.Duration

/** Finds the files behind a link. There is one for each kind of source. */
interface SourceResolver {
    /** Decides from the address alone, and contacts nothing. */
    fun matches(link: Link): Boolean

    /**
     * Asks the site. A request that fails is a [com.ta7weel.core.network.WebProblem].
     *
     * [allowHttp] is true when the user accepted a connection without encryption for this link.
     */
    suspend fun resolve(link: Link, allowHttp: Boolean = false): Resolution
}

/** A platform that Ta7weel can ask what is in a post. */
interface OpenSource : SourceResolver {
    /** The same as in `platforms.json`, where it can be switched off. */
    val id: String
}

sealed interface Resolution {
    /** [items] is never empty. */
    data class Items(
        val items: List<RemoteItem>,
        /** Null for a file that belongs to no post. */
        val post: Post? = null,
        /** The items are versions of the same thing, so one of them is enough. */
        val onlyOne: Boolean = false
    ) : Resolution

    /** The link leads to a site that does not allow downloads. */
    data class NeedsHandOff(val platform: Platform) : Resolution

    data class Unsupported(val reason: ErrorCode) : Resolution

    /** The platform has answered, and there is nothing that may be downloaded. */
    data class Refused(
        val problem: PostProblem,
        /** How long the platform wants to be left alone. Only for [PostProblem.Busy]. */
        val wait: Duration? = null
    ) : Resolution

    /** The address only looks like one of this platform. It can still lead to a file. */
    data object NotHere : Resolution
}

/** What is known about the place the items come from. All of it was written by others, and is plain text. */
data class Post(
    val title: String?,
    val author: String?,
    /** Null when the platform names none. Then nobody may assume that there is one. */
    val licence: String?,
    /** There are more items than Ta7weel shows. */
    val hasMore: Boolean = false
)

/** What the platform or the author says about a post. */
enum class PostProblem {
    /** Deleted, or it never was there. */
    Gone,

    /** Only for some people, or only with a sign-in. */
    Private,

    /** The author has turned downloads off. */
    DownloadsOff,

    /** Neither a picture nor a video nor sound that Ta7weel can use. */
    NoMedia,

    /** Too many requests. */
    Busy,

    /** A broadcast that has not ended. */
    Live,

    /** A file out of a player. Only the page of the video says whether it may be downloaded. */
    NeedsPage,

    /** With copy protection. */
    Protected,

    /** Only for people in some countries. */
    OtherCountry,

    /** The platform has changed something, and this version cannot read its answer. */
    NotUnderstood,

    /** What reads this platform does not run on the processor of this phone. */
    OtherPhone
}

/** A file on the internet, as the server describes it. The content decides later whether that is true. */
data class RemoteItem(
    val link: Link,
    /** Not cleaned yet. */
    val name: String?,
    val size: Long?,
    val mimeType: String?,
    /** What to call it in a list, such as its description or its quality. Null when the name says it best. */
    val label: String? = null,
    /** A small picture of it. */
    val preview: Link? = null,
    /** Chosen already when the list opens. */
    val isSuggested: Boolean = true,
    /** Set when [link] leads to the post and not to a file. The source then knows from this what to load from it. */
    val choice: String? = null,
    /** Set when the site does not have the format that people want. The file is then converted after the download. */
    val savedAs: FileFormat? = null
)
