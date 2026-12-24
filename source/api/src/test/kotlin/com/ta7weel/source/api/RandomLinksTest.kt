package com.ta7weel.source.api

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.testing.RandomInputs
import com.ta7weel.testing.RandomLinks
import java.net.URI
import java.net.URISyntaxException
import kotlin.random.Random
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/** Whatever is shared, nothing crashes, and no link gets past the list of platforms. */
@RunWith(AndroidJUnit4::class)
class RandomLinksTest {
    private val json = ApplicationProvider.getApplicationContext<Context>().assets.open("platforms.json")
        .use { it.readBytes().decodeToString() }
    private val classifier = LinkClassifier.parse(json)
    private val guard = LinkGuard { classifier }

    /** Every host in the list, with the route that stands beside it. Read again here, without the code under test. */
    private val routes = JSONObject(json).getJSONArray("platforms").let { all ->
        (0 until all.length()).map(all::getJSONObject).flatMap { entry ->
            val hosts = entry.getJSONArray("hosts")
            (0 until hosts.length()).map { hosts.getString(it) to entry.getString("route") }
        }
    }

    @Test
    fun noTextCrashesOrGetsPastTheList() = RandomInputs.tryAll("Shared texts", usual = 20_000) {
        val links = RandomLinks(routes.map { it.first })
        val check = { random: Random ->
            val text = links.text(random)
            guard.refuse(text)
            Link.parse(text)?.let(::check)
            (LinkFinder.find(text) as? LinkFinder.Result.Found)?.let { check(it.link) }
            Unit
        }
        check
    }

    private fun check(link: Link) {
        val address = link.address
        assertEquals("Read again", link, Link.parse(address))
        assertEquals("The host as OkHttp contacts it", link.host, address.toHttpUrl().host.removeSuffix("."))
        assertEquals("The host as other apps read it", link.host, Uri.parse(address).host?.removeSuffix("."))
        assertEquals("The scheme", link.isSecure, address.toHttpUrl().isHttps)
        try {
            // Java refuses much that others allow, but must not read another host.
            URI(address).host?.let { assertEquals("The host as Java reads it", link.host, it.removeSuffix(".")) }
        } catch (_: URISyntaxException) {
            assertNotNull(address)
        }
        val route = classifier.classify(link)
        val listed = routes.filter { (host, _) -> link.host == host || link.host.endsWith(".$host") }
        if (listed.any { it.second == "handoff" } && !listed.any { it.second != "handoff" }) {
            assertEquals(address, LinkRoute.HandOff::class, route::class)
            assertEquals(address, ErrorCode.RestrictedPlatform, guard.refuse(address))
        }
        if (listed.isEmpty()) assertNotEquals(address, LinkRoute.HandOff::class, route::class)
        LinkNames.of(link)
    }
}
