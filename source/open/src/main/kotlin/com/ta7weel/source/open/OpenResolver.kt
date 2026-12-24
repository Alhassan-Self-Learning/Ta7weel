package com.ta7weel.source.open

import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.network.WebProblem
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.OpenSource
import com.ta7weel.source.api.PostProblem
import com.ta7weel.source.api.RemoteItem
import com.ta7weel.source.api.Resolution
import java.util.concurrent.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONException

/** What the resolvers have in common: how they say no. */
internal abstract class OpenResolver(final override val id: String) : OpenSource {
    protected abstract suspend fun ask(link: Link, allowHttp: Boolean): Resolution

    final override suspend fun resolve(link: Link, allowHttp: Boolean): Resolution = try {
        when (val answer = ask(link, allowHttp)) {
            is Resolution.Items if answer.items.isEmpty() -> Resolution.Refused(PostProblem.NoMedia)
            else -> answer
        }
    } catch (e: Refusal) {
        Resolution.Refused(e.problem, e.wait)
    } catch (e: CancellationException) {
        throw e
    } catch (e: JSONException) {
        throw nonsense(e)
    } catch (e: RuntimeException) {
        // Anyone can run such a server, and no answer may close the app.
        throw nonsense(e)
    } catch (e: StackOverflowError) {
        throw nonsense(e)
    } catch (e: OutOfMemoryError) {
        throw nonsense(e)
    }

    private fun nonsense(cause: Throwable) =
        WebProblem(ErrorCode.ServerProblem, "Not the documented answer", cause = cause)
}

internal val Link.url: HttpUrl? get() = address.toHttpUrlOrNull()

/** The part between the host and the question mark, as it was written. */
internal val Link.path: String get() = url?.encodedPath.orEmpty()

internal fun HttpUrl.toLink(): Link? = Link.parse(toString())

/** The longest list that is shown. Nobody looks through more on a phone. */
internal const val MAX_ITEMS = 300

/** With a single item there is nothing to choose. In a long list the user has to say what they want. */
internal fun List<RemoteItem>.withoutSuggestions(): List<RemoteItem> =
    if (size == 1) this else map { it.copy(isSuggested = false) }
