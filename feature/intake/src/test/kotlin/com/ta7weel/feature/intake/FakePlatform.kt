package com.ta7weel.feature.intake

import android.content.Context
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.OpenSource
import com.ta7weel.source.api.OpenSources
import com.ta7weel.source.api.Resolution

/** Stands in for Bluesky. The real resolvers are tested in :source:open, which this module may not know. */
internal class FakePlatform(
    override val id: String = "bluesky",
    var answer: suspend (allowHttp: Boolean) -> Resolution = { Resolution.NotHere }
) : OpenSource {

    /** Whether each question allowed a connection without encryption. */
    val questions = mutableListOf<Boolean>()

    override fun matches(link: Link) = "/post/" in link.address

    override suspend fun resolve(link: Link, allowHttp: Boolean): Resolution {
        questions += allowHttp
        return answer(allowHttp)
    }

    fun sources(context: Context, isOff: Boolean = false): OpenSources {
        val list = context.assets.open("platforms.json").use { it.readBytes().decodeToString() }
        val entry = Regex("\"id\": \"$id\".*?\"route\": \"open\"", RegexOption.DOT_MATCHES_ALL)
        val classifier = LinkClassifier.parse(
            if (isOff) entry.replace(list) { it.value.replace("\"open\"", "\"off\"") } else list
        )
        return OpenSources({ classifier }, listOf(this))
    }
}
