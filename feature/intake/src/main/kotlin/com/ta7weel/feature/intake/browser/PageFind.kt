package com.ta7weel.feature.intake.browser

import androidx.compose.runtime.Immutable
import com.ta7weel.core.model.MediaKind
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.Platform

/** Something on a page of the browser that Ta7weel may be able to download. */
@Immutable
sealed interface PageFind {
    val link: Link

    /** A video, a sound or a picture. */
    data class Media(
        override val link: Link,
        /** The link leads to the list of the parts, as most players want it. */
        val isStream: Boolean,
        /** As large as the page shows it, when that is known. */
        val width: Int? = null,
        val height: Int? = null,
        /** The site that has the video on its page, as `https://example.org/`. Many servers send nothing without it. */
        val referer: String? = null,
        val kind: MediaKind = MediaKind.Video,
        /** The shorter sides of the qualities that a stream offers, the sharpest first. Empty when there is no choice. */
        val qualities: List<Int> = emptyList()
    ) : PageFind

    /** A post of a platform that has its own way in Ta7weel, such as a YouTube video inside an article. */
    data class Post(override val link: Link, val platform: Platform) : PageFind
}
