package com.ta7weel.source.api

import com.ta7weel.core.model.ErrorCode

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

sealed interface Resolution {
    /** Never empty. */
    data class Items(val items: List<RemoteItem>) : Resolution

    /** The link leads to a site that does not allow downloads. */
    data class NeedsHandOff(val platform: Platform) : Resolution

    data class Unsupported(val reason: ErrorCode) : Resolution
}

/** A file on the internet, as the server describes it. The content decides later whether that is true. */
data class RemoteItem(
    val link: Link,
    /** Not cleaned yet. */
    val name: String?,
    val size: Long?,
    val mimeType: String?
)
