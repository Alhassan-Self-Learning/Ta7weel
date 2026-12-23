package com.ta7weel.feature.intake

import androidx.compose.runtime.Immutable
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.source.api.Post
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.RemoteItem
import kotlin.time.Duration

/** What an open platform has said about a post. */
@Immutable
internal sealed interface PostState {
    data object Looking : PostState

    data class Found(
        val post: Post?,
        val items: List<RemoteItem>,
        val onlyOne: Boolean,
        /** The places of the picked items in the list. */
        val picked: Set<Int>
    ) : PostState {
        val chosen: List<RemoteItem> get() = items.filterIndexed { index, _ -> index in picked }
    }

    /** The platform says no. */
    data class Refused(val problem: PostProblem, val wait: Duration?) : PostState

    /** Nobody answered, or not with anything useful. */
    data class NoAnswer(val reason: ErrorCode) : PostState

    /** The address has no encryption, and nothing was sent to it yet. */
    data object AsksForHttp : PostState

    /** Not a post after all. The address can still lead to a file. */
    data object NotHere : PostState
}
