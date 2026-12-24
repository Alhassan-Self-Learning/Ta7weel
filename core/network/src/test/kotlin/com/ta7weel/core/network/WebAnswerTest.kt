package com.ta7weel.core.network

import com.ta7weel.core.model.ErrorCode
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebAnswerTest {
    private fun answer(status: Int = 200, vararg headers: Pair<String, String>) = Response.Builder()
        .request(Request.Builder().url("https://files.example.org/").build())
        .protocol(Protocol.HTTP_1_1)
        .code(status)
        .message("")
        .apply { headers.forEach { (name, value) -> addHeader(name, value) } }
        .build()

    private fun name(header: String) = WebAnswer.fileName(answer(200, "Content-Disposition" to header))

    @Test
    fun readsTheNamesThatServersWrite() {
        assertEquals("film.mp4", name("attachment; filename=film.mp4"))
        assertEquals("my film; 1.mp4", name("attachment; filename=\"my film; 1.mp4\"; size=3"))
        assertEquals("a \"b\".mp4", name("attachment; filename=\"a \\\"b\\\".mp4\""))
        assertEquals(
            "فيلم.mp4",
            name("attachment; filename=\"film.mp4\"; filename*=UTF-8''%D9%81%D9%8A%D9%84%D9%85.mp4")
        )
        assertEquals("a+b.mp4", name("inline; filename*=utf-8'en'a+b.mp4"))
        assertEquals("a b.mp4", name("attachment; filename=\"a%20b.mp4\""))
        assertEquals("100%.mp4", name("attachment; filename=\"100%.mp4\""))
        assertEquals("film.mp4", name("attachment; filename=film.mp4; filename*=nothing''%FF%zz"))
        assertNull(name("attachment"))
        assertNull(name("attachment; filename=\"\""))
        assertNull(WebAnswer.fileName(answer()))
    }

    @Test
    fun knowsWhatIsMeantToBeSaved() {
        assertTrue(WebAnswer.isAttachment(answer(200, "Content-Disposition" to "Attachment; filename=a.html")))
        assertFalse(WebAnswer.isAttachment(answer(200, "Content-Disposition" to "inline; filename=a.html")))
        assertFalse(WebAnswer.isAttachment(answer()))
    }

    @Test
    fun readsANameOfAnyLength() {
        assertEquals("a\"b", name("attachment; filename=\"a\\\"b\""))
        assertEquals(100_000, name("attachment; filename=\"${"a".repeat(100_000)}\"")?.length)
        assertNull(name("attachment; filename=\"${"\\a".repeat(50_000)}"))
    }

    @Test
    fun readsRanges() {
        fun range(text: String) = WebAnswer.contentRange(answer(206, "Content-Range" to text))
        assertEquals(ContentRange(100, 500), range("bytes 100-499/500"))
        assertEquals(ContentRange(0, null), range("bytes 0-0/*"))
        assertEquals(ContentRange(null, 500), range("bytes */500"))
        assertNull(range("lines 1-2/3"))
        assertNull(range("bytes 1-2/99999999999999999999999").let { it?.total })
        assertNull(WebAnswer.contentRange(answer(206)))
    }

    @Test
    fun saysWhatAStatusMeans() {
        assertNull(WebAnswer.problem(answer(206)))
        mapOf(
            401 to ErrorCode.SignInNeeded,
            403 to ErrorCode.LinkExpired,
            404 to ErrorCode.LinkExpired,
            410 to ErrorCode.LinkExpired
        ).forEach { (status, code) ->
            val problem = checkNotNull(WebAnswer.problem(answer(status)))
            assertEquals("$status", code to false, problem.code to problem.canRetry)
        }
        listOf(408, 429, 500, 502, 503, 504).forEach { status ->
            val problem = checkNotNull(WebAnswer.problem(answer(status)))
            assertEquals("$status", ErrorCode.ServerProblem to true, problem.code to problem.canRetry)
        }
    }

    @Test
    fun waitsAsLongAsTheServerAsks() {
        val now = 1_445_412_480_000 // Wed, 21 Oct 2015 07:28:00 GMT
        fun wait(text: String) = WebAnswer.readWait(text, now)
        assertEquals(120.seconds, wait("120"))
        assertEquals(30.seconds, wait("Wed, 21 Oct 2015 07:28:30 GMT"))
        assertEquals(Duration.ZERO, wait("Wed, 21 Oct 2015 07:00:00 GMT"))
        assertEquals(Duration.ZERO, wait("-5"))
        assertEquals(1.days, wait("99999999"))
        assertNull(wait("soon"))
        assertEquals(7.seconds, WebAnswer.problem(answer(503, "Retry-After" to "7"))?.retryAfter)
    }
}
