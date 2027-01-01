package com.ta7weel.source.social

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.source.api.Link
import com.ta7weel.source.api.LinkClassifier
import com.ta7weel.source.api.LinkRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SocialPlatformTest {
    private val classifier = LinkClassifier.load(ApplicationProvider.getApplicationContext<Context>())

    private val posts = mapOf(
        SocialPlatform.YouTube to listOf(
            "https://www.youtube.com/watch?v=jNQXAC9IVRw",
            "https://m.youtube.com/watch?app=desktop&v=jNQXAC9IVRw&t=3s",
            "https://music.youtube.com/watch?v=jNQXAC9IVRw&list=RDAMVM",
            "https://youtu.be/jNQXAC9IVRw?si=abc",
            "https://youtube.com/shorts/jNQXAC9IVRw?feature=share",
            "https://www.youtube.com/live/jNQXAC9IVRw",
            "https://www.youtube.com/clip/UgkxVQeZzTXbXj1zNbZ-3NfPD"
        ),
        SocialPlatform.TikTok to listOf(
            "https://www.tiktok.com/@some.one_1/video/7106594312292453675?is_from_webapp=1",
            "https://www.tiktok.com/@/video/7106594312292453675",
            "https://vm.tiktok.com/ZMabc123/",
            "https://vt.tiktok.com/ZSabc123",
            "https://www.tiktok.com/t/ZTabc123/"
        ),
        SocialPlatform.Instagram to listOf(
            "https://www.instagram.com/reel/Chunk8-jurw/?igsh=abc",
            "https://www.instagram.com/reels/Chunk8-jurw/",
            "https://www.instagram.com/p/BQ0eAlwhDrw/",
            "https://instagram.com/tv/aye83DjauH",
            "https://www.instagram.com/some.one/reel/Chunk8-jurw/",
            "https://www.instagram.com/share/reel/BAabc123_x"
        ),
        SocialPlatform.X to listOf(
            "https://x.com/captainamerica/status/719944021058060289?s=46",
            "https://twitter.com/captainamerica/status/719944021058060289/video/1",
            "https://mobile.twitter.com/i/web/status/719944021058060289",
            "https://x.com/i/status/719944021058060289",
            "https://x.com/i/broadcasts/1OwGWwnoleRGQ",
            "https://t.co/abcDEF123"
        ),
        SocialPlatform.SoundCloud to listOf(
            "https://soundcloud.com/some-one_1/a-song",
            "https://soundcloud.com/some-one/a-song?in=some-one/sets/album&si=abc",
            "https://www.soundcloud.com/some-one/sets-of-waves/",
            "https://m.soundcloud.com/you-and-i/tracks-2",
            "https://on.soundcloud.com/AbC123xyz"
        )
    )

    private val others = listOf(
        "https://www.youtube.com/",
        "https://www.youtube.com/@channel",
        "https://www.youtube.com/playlist?list=PL123",
        "https://www.youtube.com/watch?v=short",
        "https://www.youtube.com/watch",
        "https://youtu.be/",
        "https://www.tiktok.com/@some.one",
        "https://www.tiktok.com/@some.one/photo/7106594312292453675",
        "https://www.instagram.com/some.one/",
        "https://www.instagram.com/stories/some.one/123456789/",
        "https://www.instagram.com/accounts/login/",
        "https://x.com/captainamerica",
        "https://x.com/i/flow/login",
        "https://notyoutube.com/watch?v=jNQXAC9IVRw",
        "https://youtube.com.example.org/watch?v=jNQXAC9IVRw",
        "https://example.org/watch?v=jNQXAC9IVRw",
        "https://www.facebook.com/watch?v=1234567890",
        "https://soundcloud.com/some-one",
        "https://soundcloud.com/some-one/tracks",
        "https://soundcloud.com/some-one/likes/",
        "https://soundcloud.com/some-one/sets/album",
        "https://soundcloud.com/some-one/a-song/s-Secret1",
        "https://soundcloud.com/discover/song",
        "https://soundcloud.com/you/library",
        "https://api.soundcloud.com/tracks/123",
        "https://on.soundcloud.com/"
    )

    private fun link(address: String) = checkNotNull(Link.parse(address)) { address }

    @Test
    fun postsAreKnownByTheirAddress() {
        for ((platform, addresses) in posts) {
            for (address in addresses) assertEquals(address, platform, SocialPlatform.of(link(address)))
        }
    }

    @Test
    fun everythingElseIsLeftAlone() {
        for (address in others) assertNull(address, SocialPlatform.of(link(address)))
    }

    @Test
    fun theListOfPlatformsHasThemUnderTheSameNames() {
        for ((platform, addresses) in posts) {
            assertNotNull(platform.id, classifier.openPlatform(platform.id))
            for (address in addresses) {
                assertEquals(address, platform.id, (classifier.classify(link(address)) as LinkRoute.Open).platform.id)
            }
        }
    }
}
