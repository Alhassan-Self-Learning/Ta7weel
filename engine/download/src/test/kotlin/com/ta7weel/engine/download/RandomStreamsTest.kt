package com.ta7weel.engine.download

import android.net.Uri
import androidx.media3.common.util.UriUtil
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ta7weel.testing.RandomInputs
import com.ta7weel.testing.RandomTexts
import com.ta7weel.testing.RandomTexts.oneIn
import com.ta7weel.testing.RandomTexts.pick
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Lists of streams as anyone could write them. An encrypted one is never taken for an open one. */
@RunWith(AndroidJUnit4::class)
class RandomStreamsTest {
    private val names = listOf("hls/index", "hls/big", "hls/sound", "ts/index").map { "$it.m3u8" } + "dash/index.mpd"
    private val lists = names.associateWith {
        checkNotNull(javaClass.getResourceAsStream("/streams/$it")) {
            it
        }.use { file -> file.readBytes().decodeToString() }
    }
    private val lines = listOf(
        "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"", "#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"a,METHOD=NONE,b\"",
        "\u0001#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"", "#EXT-X-KEY:METHOD=NONE", "#EXT-X-ENDLIST",
        "#EXT-X-DISCONTINUITY",
        "#EXT-X-BYTERANGE:9@9", "#EXT-X-MAP:URI=\"a\"", "#EXTINF:1e99,", "#EXTINF:-1,",
        "#EXT-X-TARGETDURATION:99999999999",
        "#EXT-X-DEFINE:NAME=\"a\",VALUE=\"{\$a}\"", "{\$a}", "#EXT-X-STREAM-INF:BANDWIDTH=1", "file:///data/a",
        "\n\n\n",
        "<Period>", "</Period>", "<ContentProtection schemeIdUri=\"a\"/>", "<SegmentTemplate duration=\"0\"/>"
    )

    private fun changed(text: String, random: Random): String {
        val all = text.split('\n').toMutableList()
        repeat(random.nextInt(4)) { all.add(random.nextInt(all.size + 1), random.pick(lines)) }
        val result = all.joinToString("\n")
        return if (random.oneIn(2)) RandomTexts.changed(result, random, 5) else result
    }

    private val ends = ConcurrentHashMap<String, Int>()

    @Test
    fun everyListIsUnderstoodOrRefused() {
        RandomInputs.tryAll("Lists of streams", usual = 1_000, share = 20) {
            val check = { random: Random ->
                val start = random.pick(names)
                val kind = if (start.endsWith("mpd")) StreamKind.Dash else StreamKind.Hls
                val seen = mutableListOf<StreamList>()
                val planner = StreamPlanner { address ->
                    val text =
                        lists[address.path.orEmpty().removePrefix("/")] ?: throw IOException("There is no such list")
                    StreamList(address, if (random.oneIn(3)) text else changed(text, random)).also(seen::add)
                }
                val end = try {
                    planner.plan(kind, Uri.parse("https://example.org/$start"))
                    if (kind == StreamKind.Hls) seen.forEach(::assertOpen)
                    "Understood"
                } catch (e: IOException) {
                    e.javaClass.simpleName
                }
                ends.merge(end, 1, Int::plus)
                Unit
            }
            check
        }
        println("How they ended: $ends")
        assertTrue(ends.getValue("Understood") > 0)
    }

    private fun assertOpen(list: StreamList) {
        val playlist = HlsPlaylistParser().parse(list.address, list.stream()) as? HlsMediaPlaylist ?: return
        assertNull("${list.text}\n", playlist.protectionSchemes)
        playlist.segments.forEach { segment ->
            assertNull(
                "${UriUtil.resolve("", segment.url)} is encrypted: ${list.text}",
                segment.fullSegmentEncryptionKeyUri
            )
        }
    }
}
